use anyhow::{Context, Result};
use librqbit::{
    AddTorrent, AddTorrentOptions, CreateTorrentOptions, DhtSessionConfig, ListenerMode,
    ListenerOptions, ManagedTorrent, Session, SessionOptions,
};
use std::io::Write as IoWrite;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::io::{AsyncReadExt, AsyncSeekExt, AsyncWriteExt};

static LOG_PATH: OnceLock<Mutex<Option<PathBuf>>> = OnceLock::new();
static LOG_ONCE: std::sync::Once = std::sync::Once::new();

pub fn init_logging(log_path: Option<PathBuf>) {
    if let Some(p) = &log_path {
        let cell = LOG_PATH.get_or_init(|| Mutex::new(None));
        if let Ok(mut g) = cell.lock() {
            *g = Some(p.clone());
        }
        if let Some(parent) = p.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
    }
    LOG_ONCE.call_once(|| {
        #[derive(Clone)]
        struct FileWriter(std::sync::Arc<Mutex<std::fs::File>>);
        impl std::io::Write for FileWriter {
            fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
                if let Ok(mut f) = self.0.lock() {
                    let _ = f.write_all(buf);
                }
                Ok(buf.len())
            }
            fn flush(&mut self) -> std::io::Result<()> {
                Ok(())
            }
        }
        let path = log_path.clone().unwrap_or_else(|| PathBuf::from("/dev/null"));
        let file = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(&path)
            .unwrap_or_else(|_| std::fs::File::create("/dev/null").unwrap());
        let writer = FileWriter(Arc::new(Mutex::new(file)));
        let _ = tracing_subscriber::fmt()
            .with_writer(move || writer.clone())
            .with_ansi(false)
            .with_max_level(tracing::Level::DEBUG)
            .try_init();
    });
}

pub fn log_line(msg: &str) {
    let ts = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let line = format!("[spike {ts}] {msg}");
    eprintln!("{line}");
    if let Some(cell) = LOG_PATH.get() {
        if let Ok(g) = cell.lock() {
            if let Some(p) = &*g {
                if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open(p) {
                    let _ = writeln!(f, "{line}");
                }
            }
        }
    }
}

type SubFiles = Arc<Vec<(usize, String, u64)>>;

pub struct EngineInner {
    pub session: Arc<Session>,
    pub torrent: Arc<ManagedTorrent>,
    pub file_id: usize,
    pub file_len: u64,
    pub file_name: String,
    pub http_addr: SocketAddr,
    pub served_bytes: Arc<AtomicU64>,
    pub subs: SubFiles,
    http_task: tokio::task::AbortHandle,
}

pub struct Engine {
    pub rt: tokio::runtime::Runtime,
    pub inner: Mutex<Option<EngineInner>>,
}

static ENGINE: OnceLock<Engine> = OnceLock::new();

static SESSION_SLOT: OnceLock<Mutex<Option<Arc<Session>>>> = OnceLock::new();

fn session_slot() -> &'static Mutex<Option<Arc<Session>>> {
    SESSION_SLOT.get_or_init(|| Mutex::new(None))
}

pub fn runtime() -> &'static tokio::runtime::Runtime {
    let e = ENGINE.get_or_init(|| Engine {
        rt: tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .thread_name("spike-rt")
            .build()
            .expect("build tokio runtime"),
        inner: Mutex::new(None),
    });
    &e.rt
}

fn engine_slot() -> &'static Mutex<Option<EngineInner>> {
    let e = ENGINE.get_or_init(|| Engine {
        rt: tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .thread_name("spike-rt")
            .build()
            .expect("build tokio runtime"),
        inner: Mutex::new(None),
    });
    &e.inner
}

#[derive(Clone, Debug, Default)]
pub struct StartOpts {
    pub bt_listen_port: Option<u16>,
    pub initial_peer: Option<String>,
    pub file_index: Option<usize>,
    pub disable_dht: bool,
    pub overwrite: bool,
    pub download_bps: Option<u32>,
    pub season: u32,
    pub episode: u32,
}

fn mime_for(name: &str) -> &'static str {
    let lower = name.to_ascii_lowercase();
    if lower.ends_with(".mp4") || lower.ends_with(".m4v") || lower.ends_with(".mov") {
        "video/mp4"
    } else if lower.ends_with(".mkv") {
        "video/x-matroska"
    } else if lower.ends_with(".webm") {
        "video/webm"
    } else if lower.ends_with(".ts") {
        "video/mp2t"
    } else {
        "application/octet-stream"
    }
}

fn parse_range(h: &str, len: u64) -> std::result::Result<(u64, u64), ()> {
    let spec = h.trim().strip_prefix("bytes=").ok_or(())?;
    let spec = spec.split(',').next().ok_or(())?.trim();
    let (a, b) = spec.split_once('-').ok_or(())?;
    if a.is_empty() {
        let suffix: u64 = b.trim_end_matches('-').trim().parse().map_err(|_| ())?;
        if suffix == 0 || len == 0 {
            return Err(());
        }
        let start = len.saturating_sub(suffix);
        Ok((start, len - 1))
    } else {
        let start: u64 = a.parse().map_err(|_| ())?;
        if start >= len {
            return Err(());
        }
        let end: u64 = if b.is_empty() {
            len - 1
        } else {
            b.parse().map_err(|_| ())?
        };
        if end < start {
            return Err(());
        }
        Ok((start, end.min(len - 1)))
    }
}

async fn handle_conn(
    mut sock: tokio::net::TcpStream,
    torrent: Arc<ManagedTorrent>,
    file_id: usize,
    file_len: u64,
    file_name: String,
    served: Arc<AtomicU64>,
    subs: SubFiles,
) {
    // read headers up to blank line, max 64KiB
    let mut buf: Vec<u8> = Vec::with_capacity(4096);
    let mut chunk = [0u8; 2048];
    let header_end = loop {
        if let Some(pos) = find_double_crlf(&buf) {
            break pos;
        }
        if buf.len() > 65536 {
            return;
        }
        match tokio::time::timeout(std::time::Duration::from_secs(30), sock.read(&mut chunk)).await {
            Ok(Ok(0)) => return,
            Ok(Ok(n)) => buf.extend_from_slice(&chunk[..n]),
            _ => return,
        }
    };
    let head = String::from_utf8_lossy(&buf[..header_end]).to_string();
    let mut lines = head.lines();
    let req_line = lines.next().unwrap_or("");
    let mut parts = req_line.split_whitespace();
    let method = parts.next().unwrap_or("");
    let path = parts.next().unwrap_or("");
    let mut range_hdr: Option<String> = None;
    for line in lines {
        if let Some(v) = line.to_ascii_lowercase().strip_prefix("range:") {
            range_hdr = Some(v.trim().to_string());
        }
    }
    let path_only = path.split('?').next().unwrap_or(path);
    log_line(&format!("http {method} {path_only} range={range_hdr:?}"));

    if path_only == "/status" || path_only == "/health" {
        let body = if path_only == "/health" {
            "{\"ok\":true}".to_string()
        } else {
            status_json(&torrent, file_id, file_len, &file_name, &served, &subs)
        };
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            body.len(),
            body
        );
        let _ = sock.write_all(resp.as_bytes()).await;
        return;
    }

    if path_only.starts_with("/subs/") {
        let rest = path_only.trim_start_matches("/subs/");
        let idx: usize = rest
            .chars()
            .take_while(|c| c.is_ascii_digit())
            .collect::<String>()
            .parse()
            .unwrap_or(usize::MAX);
        let Some((sub_fid, sub_name, sub_len)) = subs.get(idx).cloned() else {
            let body = "not found\n";
            let resp = format!(
                "HTTP/1.1 404 Not Found\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                body.len(),
                body
            );
            let _ = sock.write_all(resp.as_bytes()).await;
            return;
        };
        let lower = sub_name.to_ascii_lowercase();
        let ctype = if lower.ends_with(".ass") || lower.ends_with(".ssa") {
            "text/x-ass"
        } else {
            "text/plain; charset=utf-8"
        };
        let content_len = sub_len.min(16 * 1024 * 1024);
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Type: {}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
            ctype, content_len
        );
        if sock.write_all(resp.as_bytes()).await.is_err() {
            return;
        }
        if method.eq_ignore_ascii_case("HEAD") || content_len == 0 {
            return;
        }
        if let Ok(mut stream) = torrent.clone().stream(sub_fid).await {
            let mut remaining = content_len;
            let mut cbuf = [0u8; 16384];
            while remaining > 0 {
                let to_read = (remaining.min(cbuf.len() as u64)) as usize;
                match stream.read(&mut cbuf[..to_read]).await {
                    Ok(0) => break,
                    Ok(n) => {
                        if sock.write_all(&cbuf[..n]).await.is_err() {
                            break;
                        }
                        remaining -= n as u64;
                    }
                    Err(_) => break,
                }
            }
        }
        return;
    }

    if !(path_only.starts_with("/stream") || path_only == "/file" || path_only == "/") {
        let body = "not found\n";
        let resp = format!(
            "HTTP/1.1 404 Not Found\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            body.len(),
            body
        );
        let _ = sock.write_all(resp.as_bytes()).await;
        return;
    }

    let (status_line, hdr_range, start, end_incl) = match &range_hdr {
        None => (200u16, None, 0u64, file_len.saturating_sub(1)),
        Some(r) => match parse_range(r, file_len) {
            Ok((s, e)) => (206u16, Some((s, e)), s, e),
            Err(()) => {
                let resp = format!(
                    "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */{}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                    file_len
                );
                let _ = sock.write_all(resp.as_bytes()).await;
                return;
            }
        },
    };
    let content_len: u64 = if file_len == 0 { 0 } else { end_incl + 1 - start };
    let reason = if status_line == 206 { "Partial Content" } else { "OK" };
    let mut resp = format!(
        "HTTP/1.1 {status_line} {reason}\r\nContent-Type: {}\r\nAccept-Ranges: bytes\r\nContent-Length: {}\r\nConnection: close\r\n",
        mime_for(&file_name),
        content_len
    );
    if let Some((s, e)) = hdr_range {
        resp.push_str(&format!("Content-Range: bytes {}-{}/{}\r\n", s, e, file_len));
    }
    resp.push_str("\r\n");
    if sock.write_all(resp.as_bytes()).await.is_err() {
        return;
    }
    if method.eq_ignore_ascii_case("HEAD") || content_len == 0 {
        return;
    }

    let mut stream = match torrent.clone().stream(file_id).await {
        Ok(s) => s,
        Err(e) => {
            log_line(&format!("http stream() error: {e:#}"));
            return;
        }
    };
    if start > 0 {
        if let Err(e) = stream.seek(std::io::SeekFrom::Start(start)).await {
            log_line(&format!("http seek error: {e:#}"));
            return;
        }
    }
    let mut remaining = content_len;
    let mut cbuf = [0u8; 65536];
    while remaining > 0 {
        let to_read = (remaining.min(cbuf.len() as u64)) as usize;
        match stream.read(&mut cbuf[..to_read]).await {
            Ok(0) => break,
            Ok(n) => {
                if sock.write_all(&cbuf[..n]).await.is_err() {
                    break;
                }
                served.fetch_add(n as u64, Ordering::Relaxed);
                remaining -= n as u64;
            }
            Err(e) => {
                log_line(&format!("http read error: {e:#}"));
                break;
            }
        }
    }
}

fn find_double_crlf(buf: &[u8]) -> Option<usize> {
    buf.windows(4).position(|w| w == b"\r\n\r\n").map(|p| p + 4)
}

pub fn status_json(
    torrent: &ManagedTorrent,
    file_id: usize,
    file_len: u64,
    file_name: &str,
    served: &AtomicU64,
    subs: &[(usize, String, u64)],
) -> String {
    let stats = torrent.stats();
    let mut base = serde_json::to_value(&stats).unwrap_or(serde_json::json!({}));
    if let Some(obj) = base.as_object_mut() {
        obj.insert("file_id".into(), serde_json::json!(file_id));
        obj.insert("file_len".into(), serde_json::json!(file_len));
        obj.insert("file_name".into(), serde_json::json!(file_name));
        obj.insert("served_bytes".into(), serde_json::json!(served.load(Ordering::Relaxed)));
        // buffered-ahead approx: bytes of this file we already have
        let have = stats.file_progress.get(file_id).copied().unwrap_or(0);
        obj.insert("file_have_bytes".into(), serde_json::json!(have));
        let subs_json: Vec<serde_json::Value> = subs
            .iter()
            .map(|(fid, name, len)| serde_json::json!({"file_id": fid, "name": name, "len": len}))
            .collect();
        obj.insert("subs".into(), serde_json::Value::Array(subs_json));
    }
    base.to_string()
}

pub fn status_string_sync() -> String {
    let slot = engine_slot();
    let guard = match slot.lock() {
        Ok(g) => g,
        Err(_) => return "{\"error\":\"lock\"}".into(),
    };
    match &*guard {
        None => "{\"error\":\"not started\"}".into(),
        Some(inner) => {
            let mut s = status_json(
                &inner.torrent,
                inner.file_id,
                inner.file_len,
                &inner.file_name,
                &inner.served_bytes,
                &inner.subs,
            );
            s = format!(
                "{{\"http_addr\":\"{}\",\"url\":\"http://{}\",{}}}",
                inner.http_addr,
                inner.http_addr,
                &s[1..s.len() - 1]
            );
            s
        }
    }
}

fn is_sub_file(name: &str) -> bool {
    let l = name.to_ascii_lowercase();
    if l.contains("sample") {
        return false;
    }
    [".srt", ".ass", ".ssa", ".vtt", ".sub"].iter().any(|e| l.ends_with(e))
}

fn sxx_exx(name: &str) -> Option<(u32, u32)> {
    let b = name.as_bytes();
    let mut i = 0;
    while i < b.len() {
        if (b[i] == b'S' || b[i] == b's') && i + 1 < b.len() && b[i + 1].is_ascii_digit() {
            let mut j = i + 1;
            let mut s = 0u32;
            while j < b.len() && b[j].is_ascii_digit() && j - i <= 3 {
                s = s * 10 + (b[j] - b'0') as u32;
                j += 1;
            }
            if j < b.len() && (b[j] == b'E' || b[j] == b'e') && j + 1 < b.len() && b[j + 1].is_ascii_digit() {
                let mut k = j + 1;
                let mut e = 0u32;
                while k < b.len() && b[k].is_ascii_digit() && k - j <= 5 {
                    e = e * 10 + (b[k] - b'0') as u32;
                    k += 1;
                }
                return Some((s, e));
            }
        }
        i += 1;
    }
    None
}

fn file_episode_matches(name: &str, season: u32, episode: u32) -> bool {
    if season == 0 || episode == 0 {
        return false;
    }
    if let Some((s, e)) = sxx_exx(name) {
        return s == season && e == episode;
    }
    for tok in name.split(|c: char| !(c.is_ascii_alphanumeric())) {
        let t = tok.trim_start_matches(['E', 'e']);
        let t = if t.len() < tok.len() && t.starts_with('P') || t.starts_with('p') {
            &t[1..]
        } else {
            t
        };
        if !t.is_empty()
            && t.bytes().all(|b| b.is_ascii_digit())
            && !(1900..=2099).contains(&t.parse::<u32>().unwrap_or(0))
            && ![480u32, 720, 1080, 1440, 2160].contains(&t.parse::<u32>().unwrap_or(0))
        {
            if t.parse::<u32>().ok() == Some(episode) {
                return true;
            }
        }
    }
    false
}

fn sub_file_ids(names: &[String]) -> Vec<usize> {
    names.iter().enumerate().filter(|(_, n)| is_sub_file(n)).map(|(i, _)| i).collect()
}

const CACHE_CAP_BYTES: u64 = 4 * 1024 * 1024 * 1024;

fn dir_usage(path: &Path) -> u64 {
    #[cfg(target_os = "android")]
    use std::os::android::fs::MetadataExt;
    #[cfg(not(target_os = "android"))]
    use std::os::unix::fs::MetadataExt;
    let md = match std::fs::metadata(path) {
        Ok(m) => m,
        Err(_) => return 0,
    };
    if !md.is_dir() {
        let blocks = md.st_blocks() * 512;
        return if blocks > 0 { blocks } else { md.len() };
    }
    let mut total = 0u64;
    if let Ok(rd) = std::fs::read_dir(path) {
        for e in rd.flatten() {
            total += dir_usage(&e.path());
        }
    }
    total
}

fn evict_old_cache(root: &Path, keep: &std::collections::HashSet<String>, incoming_len: u64) {
    let rd = match std::fs::read_dir(root) {
        Ok(r) => r,
        Err(_) => return,
    };
    let mut entries: Vec<(PathBuf, SystemTime, u64)> = Vec::new();
    let mut total: u64 = 0;
    for e in rd.flatten() {
        let usage = dir_usage(&e.path());
        total += usage;
        let mtime = e
            .metadata()
            .and_then(|m| m.modified())
            .unwrap_or(SystemTime::UNIX_EPOCH);
        entries.push((e.path(), mtime, usage));
    }
    if total + incoming_len <= CACHE_CAP_BYTES {
        return;
    }
    entries.sort_by_key(|(_, t, _)| *t);
    for (path, _t, usage) in entries {
        if total + incoming_len <= CACHE_CAP_BYTES {
            break;
        }
        let name = path
            .file_name()
            .map(|s| s.to_string_lossy().to_string())
            .unwrap_or_default();
        if keep.contains(&name) {
            continue;
        }
        let removed = if path.is_dir() {
            std::fs::remove_dir_all(&path).is_ok()
        } else {
            std::fs::remove_file(&path).is_ok()
        };
        if removed {
            total -= usage;
            log_line(&format!("cache evict {} ({} bytes used)", path.display(), total));
        }
    }
}

fn install_tls_provider_once() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        let _ = rustls::crypto::ring::default_provider().install_default();
        log_line("tls: ring crypto provider installed");
    });
}

/// Start session + torrent + http server. Blocking (must be called off the
/// Android main thread / from a thread with no tokio runtime).
/// `input` is a magnet URL, an http(s) .torrent URL, or a local .torrent path.
/// Returns the loopback stream URL.
pub fn start_engine_sync(
    input: &str,
    cache_dir: &Path,
    log_path: Option<PathBuf>,
    opts: StartOpts,
) -> Result<String> {
    init_logging(log_path);
    install_tls_provider_once();
    std::fs::create_dir_all(cache_dir).context("create cache dir")?;
    let rt = runtime();
    let cache_dir_owned = cache_dir.to_path_buf();
    let input_owned = input.to_string();
    rt.block_on(async move {
        // stop previous
        stop_inner_async().await;

        let session_opts = SessionOptions {
            dht: if opts.disable_dht {
                None
            } else {
                Some(DhtSessionConfig {
                    bootstrap_addrs: None,
                    port: None,
                    persistence: None,
                })
            },
            listen: opts.bt_listen_port.map(|p| ListenerOptions {
                mode: ListenerMode::TcpOnly,
                listen_addr: ([127, 0, 0, 1], p).into(),
                ipv4_only: true,
                ..Default::default()
            }),
            ipv4_only: true,
            ratelimits: librqbit::limits::LimitsConfig {
                download_bps: opts.download_bps.and_then(std::num::NonZeroU32::new),
                upload_bps: None,
            },
            ..Default::default()
        };
        let session = Session::new_with_opts(cache_dir_owned.clone(), session_opts)
            .await
            .context("session new")?;
        if let Ok(mut g) = session_slot().lock() {
            *g = Some(session.clone());
        }
        log_line(&format!(
            "session bt listen={:?}",
            session.listen_addr()
        ));

        let add = if input_owned.starts_with("magnet:") || input_owned.starts_with("http") {
            AddTorrent::from_url(input_owned.clone())
        } else {
            AddTorrent::from_local_filename(&input_owned)
                .with_context(|| format!("read torrent file {input_owned}"))?
        };

        let mut add_opts = AddTorrentOptions {
            overwrite: opts.overwrite,
            ..Default::default()
        };
        if let Some(peer) = &opts.initial_peer {
            let addr: SocketAddr = peer.parse().context("parse initial peer")?;
            add_opts.initial_peers = Some(vec![addr]);
        }

        let resp = session
            .add_torrent(add, Some(add_opts))
            .await
            .context("add_torrent")?;
        let handle = resp
            .into_handle()
            .context("torrent already managed without handle / list only")?;
        log_line("added torrent, waiting initialized (metadata + file check)...");
        match tokio::time::timeout(
            std::time::Duration::from_secs(25),
            handle.wait_until_initialized(),
        )
        .await
        {
            Ok(r) => r.context("wait_until_initialized")?,
            Err(_) => {
                log_line("metadata timeout after 25s, stopping session");
                session.stop().await;
                if let Ok(mut g) = session_slot().lock() {
                    *g = None;
                }
                anyhow::bail!("metadata timeout");
            }
        }

        let (file_id, file_len, file_name, nfiles, keep_names, subs_info) = handle.with_metadata(|m| {
            let infos = &m.file_infos;
            let fid = opts.file_index.unwrap_or_else(|| {
                let is_video = |n: &str| {
                    let l = n.to_ascii_lowercase();
                    [".mp4", ".mkv", ".webm", ".mov", ".m4v", ".ts", ".mts", ".avi", ".wmv", ".mpg", ".mpeg", ".3gp"]
                        .iter()
                        .any(|e| l.ends_with(e))
                };
                let name_of = |f: &librqbit::file_info::FileInfo| {
                    f.relative_filename.to_string_lossy().to_string()
                };
                let videos: Vec<usize> = infos
                    .iter()
                    .enumerate()
                    .filter(|(_, f)| is_video(&name_of(f)))
                    .map(|(i, _)| i)
                    .collect();
                let pool = if videos.is_empty() {
                    (0..infos.len()).collect::<Vec<usize>>()
                } else {
                    videos
                };
                pool.iter()
                    .copied()
                    .filter(|&i| file_episode_matches(&name_of(&infos[i]), opts.season, opts.episode))
                    .max_by_key(|&i| infos[i].len)
                    .or_else(|| pool.iter().copied().max_by_key(|&i| infos[i].len))
                    .unwrap_or(0)
            });
            let fi = &infos[fid];
            let mut keep_names: std::collections::HashSet<String> = infos
                .iter()
                .filter_map(|f| {
                    f.relative_filename
                        .to_string_lossy()
                        .split('/')
                        .next()
                        .map(|s| s.to_string())
                })
                .collect();
            if let Some(n) = m.info.name() {
                keep_names.insert(n.to_string());
            }
            for f in infos {
                keep_names.insert(f.relative_filename.to_string_lossy().to_string());
            }
            let all_names: Vec<String> = infos
                .iter()
                .map(|f| f.relative_filename.to_string_lossy().to_string())
                .collect();
            let subs_info: Vec<(usize, String, u64)> = sub_file_ids(&all_names)
                .into_iter()
                .map(|i| (i, all_names[i].clone(), infos[i].len))
                .collect();
            (
                fid,
                fi.len,
                fi.relative_filename.to_string_lossy().to_string(),
                infos.len(),
                keep_names,
                subs_info,
            )
        })?;
        log_line(&format!(
            "metadata ready: {nfiles} files, picked id={file_id} name={file_name} len={file_len}"
        ));
        evict_old_cache(&cache_dir_owned, &keep_names, file_len);
        log_line(&format!("subs in torrent: {}", subs_info.len()));
        if nfiles > 1 || !subs_info.is_empty() {
            let mut only = std::collections::HashSet::new();
            only.insert(file_id);
            for (sid, _, _) in &subs_info {
                only.insert(*sid);
            }
            if let Err(e) = session.update_only_files(&handle, &only).await {
                log_line(&format!("update_only_files failed (continuing): {e:#}"));
            }
        }
        for (sid, _, _) in &subs_info {
            let t = handle.clone();
            let sid = *sid;
            tokio::spawn(async move {
                if let Ok(mut s) = t.stream(sid).await {
                    let mut buf = [0u8; 8192];
                    loop {
                        match s.read(&mut buf).await {
                            Ok(0) | Err(_) => break,
                            Ok(_) => continue,
                        }
                    }
                }
            });
        }

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .context("bind http 127.0.0.1:0")?;
        let http_addr = listener.local_addr()?;
        let served = Arc::new(AtomicU64::new(0));
        let served2 = served.clone();
        let torrent_c = handle.clone();
        let fname_c = file_name.clone();
        let subs_arc: SubFiles = Arc::new(subs_info.clone());
        let subs_c = subs_arc.clone();
        let http_task = tokio::spawn(async move {
            loop {
                match listener.accept().await {
                    Ok((sock, _peer)) => {
                        let t = torrent_c.clone();
                        let s = served2.clone();
                        let fnm = fname_c.clone();
                        let sb = subs_c.clone();
                        tokio::spawn(async move {
                            handle_conn(sock, t, file_id, file_len, fnm, s, sb).await;
                        });
                    }
                    Err(e) => {
                        log_line(&format!("http accept error: {e}"));
                        break;
                    }
                }
            }
        });

        let inner = EngineInner {
            session: session.clone(),
            torrent: handle,
            file_id,
            file_len,
            file_name: file_name.clone(),
            http_addr,
            served_bytes: served.clone(),
            subs: subs_arc,
            http_task: http_task.abort_handle(),
        };
        {
            let mut slot = engine_slot().lock().unwrap();
            *slot = Some(inner);
        }
        let ext = file_name
            .rsplit('.')
            .next()
            .map(|e| e.to_ascii_lowercase())
            .filter(|e| ["mp4", "mkv", "webm", "mov", "m4v", "ts"].contains(&e.as_str()))
            .unwrap_or_else(|| "bin".to_string());
        let url = format!("http://127.0.0.1:{}/stream.{}", http_addr.port(), ext);
        log_line(&format!("http ready {url}"));
        Ok(url)
    })
}

async fn stop_inner_async() {
    let mut taken = {
        let mut slot = engine_slot().lock().unwrap();
        slot.take()
    };
    if let Some(inner) = taken.take() {
        inner.http_task.abort();
        inner.session.stop().await;
        if let Ok(mut g) = session_slot().lock() {
            *g = None;
        }
        log_line("stopped");
        return;
    }
    let pending = {
        let mut slot = session_slot().lock().unwrap();
        slot.take()
    };
    if let Some(session) = pending {
        session.stop().await;
        log_line("stopped pending session");
    }
}

pub fn stop_engine_sync() {
    let rt = runtime();
    rt.block_on(async move {
        stop_inner_async().await;
    });
}

/// Seed mode (host tests): create a torrent from `path`, write .torrent
/// bytes to `out_torrent`, serve it from cache_dir (=seed folder output).
/// Returns (magnet, bt_listen_port).
pub fn seed_engine_sync(
    path: &Path,
    cache_dir: &Path,
    out_torrent: &Path,
    bt_port: u16,
    piece_length: Option<u32>,
) -> Result<(String, u16)> {
    init_logging(None);
    install_tls_provider_once();
    std::fs::create_dir_all(cache_dir)?;
    let rt = runtime();
    let path_b = path.to_path_buf();
    let cache_b = cache_dir.to_path_buf();
    let out_b = out_torrent.to_path_buf();
    rt.block_on(async move {
        stop_inner_async().await;
        let session_opts = SessionOptions {
            dht: None,
            listen: Some(ListenerOptions {
                mode: ListenerMode::TcpOnly,
                listen_addr: ([0, 0, 0, 0], bt_port).into(),
                ipv4_only: true,
                ..Default::default()
            }),
            ipv4_only: true,
            ..Default::default()
        };
        let session = Session::new_with_opts(cache_b.clone(), session_opts).await?;
        let (result, handle) = session
            .create_and_serve_torrent(
                &path_b,
                CreateTorrentOptions {
                    name: None,
                    trackers: vec![],
                    piece_length,
                },
            )
            .await
            .map_err(|e| anyhow::anyhow!("create_and_serve: {:?}", e))?;
        let bytes = result.as_bytes()?;
        std::fs::write(&out_b, &bytes)?;
        let magnet = format!(
            "magnet:?xt=urn:btih:{}",
            result.info_hash().as_string()
        );
        handle.wait_until_completed().await.ok();
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await?;
        let http_addr = listener.local_addr()?;
        let files = handle.with_metadata(|m| {
            m.file_infos
                .iter()
                .map(|f| (f.len, f.relative_filename.to_string_lossy().to_string()))
                .collect::<Vec<_>>()
        })?;
        let (file_len, file_name) = files.first().cloned().unwrap_or((0, String::new()));
        let served = Arc::new(AtomicU64::new(0));
        let served2 = served.clone();
        let torrent_c = handle.clone();
        let fname_c = file_name.clone();
        let http_task = tokio::spawn(async move {
            loop {
                match listener.accept().await {
                    Ok((sock, _)) => {
                        let t = torrent_c.clone();
                        let s = served2.clone();
                        let fnm = fname_c.clone();
                        tokio::spawn(async move {
                            handle_conn(sock, t, 0, file_len, fnm, s, Arc::new(Vec::new())).await;
                        });
                    }
                    Err(_) => break,
                }
            }
        });
        let inner = EngineInner {
            session: session.clone(),
            torrent: handle,
            file_id: 0,
            file_len,
            file_name,
            http_addr,
            served_bytes: served.clone(),
            subs: Arc::new(Vec::new()),
            http_task: http_task.abort_handle(),
        };
        {
            let mut slot = engine_slot().lock().unwrap();
            *slot = Some(inner);
        }
        log_line(&format!("seed ready magnet={magnet} bt_port={bt_port} http={http_addr}"));
        Ok((magnet, bt_port))
    })
}

#[cfg(target_os = "android")]
mod jni_bridge_pw {
    use super::*;
    use jni::objects::{JClass, JObject, JString};
    use jni::sys::{jint, jstring};
    use jni::{EnvUnowned, Outcome};
    use std::path::PathBuf;

    fn to_jstring(env: &mut jni::Env, out: String) -> jstring {
        match env.new_string(out) {
            Ok(s) => s.into_raw(),
            Err(_) => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_phantomwatch_provider_TorrentEngine_nativeInit<'local>(
        mut unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
        context: JObject<'local>,
    ) -> jint {
        let rc = unowned.with_env(|env| -> Result<jint, jni::errors::Error> {
            let loader = env.get_object_class(&context)?.get_class_loader(env)?;
            rustls_platform_verifier::android::init_with_refs(
                env.get_java_vm()?,
                env.new_global_ref(context)?,
                env.new_global_ref(loader)?,
            );
            Ok(0)
        });
        match rc.into_outcome() {
            Outcome::Ok(v) => v,
            _ => -1,
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_phantomwatch_provider_TorrentEngine_nativeStart<'local>(
        mut unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
        magnet: JString<'local>,
        cache_dir: JString<'local>,
        log_path: JString<'local>,
        peer: JString<'local>,
        download_bps: jint,
        season: jint,
        episode: jint,
    ) -> jstring {
        let extracted = unowned.with_env(|env| -> Result<(String, String, String, String), jni::errors::Error> {
            Ok((
                magnet.to_string(),
                cache_dir.to_string(),
                log_path.to_string(),
                peer.to_string(),
            ))
        });
        let (magnet_s, cache_s, log_s, peer_s) = match extracted.into_outcome() {
            Outcome::Ok(v) => v,
            _ => return std::ptr::null_mut(),
        };
        crate::log_line(&format!("jni pw start magnet={magnet_s} cache={cache_s}"));
        let log_p = if log_s.is_empty() { None } else { Some(PathBuf::from(log_s)) };
        let result = std::panic::catch_unwind(|| {
            crate::start_engine_sync(
                &magnet_s,
                Path::new(&cache_s),
                log_p,
                crate::StartOpts {
                    overwrite: true,
                    initial_peer: if peer_s.is_empty() { None } else { Some(peer_s.clone()) },
                    download_bps: if download_bps > 0 { Some(download_bps as u32) } else { None },
                    season: season.max(0) as u32,
                    episode: episode.max(0) as u32,
                    ..Default::default()
                },
            )
        });
        let out = match result {
            Ok(Ok(url)) => url,
            Ok(Err(e)) => {
                crate::log_line(&format!("jni pw start error: {e:#}"));
                format!("ERROR:{e:#}")
            }
            Err(_) => "ERROR:panic in start".to_string(),
        };
        match unowned.with_env(|env| Ok::<_, jni::errors::Error>(to_jstring(env, out.clone()))).into_outcome() {
            Outcome::Ok(v) => v,
            _ => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_phantomwatch_provider_TorrentEngine_nativeStatus<'local>(
        mut unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
    ) -> jstring {
        let out = crate::status_string_sync();
        match unowned.with_env(|env| Ok::<_, jni::errors::Error>(to_jstring(env, out.clone()))).into_outcome() {
            Outcome::Ok(v) => v,
            _ => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_phantomwatch_provider_TorrentEngine_nativeStop<'local>(
        mut _unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
    ) -> jint {
        crate::stop_engine_sync();
        0
    }
}

#[cfg(target_os = "android")]
mod jni_bridge {
    use super::*;
    use jni::objects::{JClass, JObject, JString};
    use jni::sys::{jint, jstring};
    use jni::{EnvUnowned, Outcome};
    use std::path::PathBuf;

    fn to_jstring(env: &mut jni::Env, out: String) -> jstring {
        match env.new_string(out) {
            Ok(s) => s.into_raw(),
            Err(_) => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_torrentwatch_MainActivity_nativeInit<'local>(
        mut unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
        context: JObject<'local>,
    ) -> jint {
        let rc = unowned.with_env(|env| -> Result<jint, jni::errors::Error> {
            let loader = env.get_object_class(&context)?.get_class_loader(env)?;
            rustls_platform_verifier::android::init_with_refs(
                env.get_java_vm()?,
                env.new_global_ref(context)?,
                env.new_global_ref(loader)?,
            );
            Ok(0)
        });
        match rc.into_outcome() {
            Outcome::Ok(v) => {
                crate::log_line(&format!("jni nativeInit platform verifier rc={v}"));
                v
            }
            _ => {
                crate::log_line("jni nativeInit platform verifier FAILED");
                -1
            }
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_torrentwatch_MainActivity_nativeStart<'local>(
        mut unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
        magnet: JString<'local>,
        cache_dir: JString<'local>,
        log_path: JString<'local>,
        peer: JString<'local>,
        download_bps: jint,
        season: jint,
        episode: jint,
    ) -> jstring {
        let extracted = unowned.with_env(|env| -> Result<(String, String, String, String), jni::errors::Error> {
            Ok((
                magnet.to_string(),
                cache_dir.to_string(),
                log_path.to_string(),
                peer.to_string(),
            ))
        });
        let (magnet_s, cache_s, log_s, peer_s) = match extracted.into_outcome() {
            Outcome::Ok(v) => v,
            _ => return std::ptr::null_mut(),
        };
        crate::log_line(&format!("jni start magnet={magnet_s} cache={cache_s}"));
        let log_p = if log_s.is_empty() { None } else { Some(PathBuf::from(log_s)) };
        let result = std::panic::catch_unwind(|| {
            crate::start_engine_sync(
                &magnet_s,
                Path::new(&cache_s),
                log_p,
                crate::StartOpts {
                    overwrite: true,
                    initial_peer: if peer_s.is_empty() { None } else { Some(peer_s.clone()) },
                    download_bps: if download_bps > 0 { Some(download_bps as u32) } else { None },
                    season: season.max(0) as u32,
                    episode: episode.max(0) as u32,
                    ..Default::default()
                },
            )
        });
        let out = match result {
            Ok(Ok(url)) => url,
            Ok(Err(e)) => {
                crate::log_line(&format!("jni start error: {e:#}"));
                format!("ERROR:{e:#}")
            }
            Err(_) => "ERROR:panic in start".to_string(),
        };
        match unowned.with_env(|env| Ok::<_, jni::errors::Error>(to_jstring(env, out.clone()))).into_outcome() {
            Outcome::Ok(v) => v,
            _ => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_torrentwatch_MainActivity_nativeStatus<'local>(
        mut unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
    ) -> jstring {
        let out = crate::status_string_sync();
        match unowned.with_env(|env| Ok::<_, jni::errors::Error>(to_jstring(env, out.clone()))).into_outcome() {
            Outcome::Ok(v) => v,
            _ => std::ptr::null_mut(),
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_dev_torrentwatch_MainActivity_nativeStop<'local>(
        mut _unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
    ) -> jint {
        crate::stop_engine_sync();
        0
    }
}

#[cfg(test)]
mod cache_tests {
    use super::*;
    use std::collections::HashSet;

    #[test]
    fn evict_keeps_current_and_removes_oldest() {
        let root = std::env::temp_dir().join(format!("spike-cache-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        std::fs::create_dir_all(root.join("old")).unwrap();
        std::fs::create_dir_all(root.join("keepme")).unwrap();
        std::fs::write(root.join("old/a.bin"), vec![0u8; 3000]).unwrap();
        std::fs::write(root.join("keepme/b.bin"), vec![0u8; 3000]).unwrap();
        std::fs::write(root.join("new.bin"), vec![0u8; 1000]).unwrap();
        assert!(dir_usage(&root) > 0);
        let keep: HashSet<String> = ["keepme".to_string(), "new.bin".to_string()].into_iter().collect();
        evict_old_cache(&root, &keep, u64::MAX / 2);
        assert!(root.join("keepme/b.bin").exists());
        assert!(root.join("new.bin").exists());
        assert!(!root.join("old").exists());
        let _ = std::fs::remove_dir_all(&root);
    }

    #[test]
    fn sub_file_detection() {
        let names = vec![
            "Movie.2024.1080p.mkv".to_string(),
            "Movie.2024.en.srt".to_string(),
            "Subs/movie.ass".to_string(),
            "Sample/sample.mkv".to_string(),
            "notes.txt".to_string(),
            "Movie.vtt".to_string(),
        ];
        assert_eq!(sub_file_ids(&names), vec![1, 2, 5]);
        assert!(is_sub_file("FILM.SSA"));
        assert!(!is_sub_file("trailer.srt.sample"));
    }

    #[test]
    fn episode_file_matching() {
        assert!(file_episode_matches("[Group] Frieren - 01 [1080p].mkv", 1, 1));
        assert!(!file_episode_matches("[Group] Frieren - 01 [1080p].mkv", 1, 2));
        assert!(file_episode_matches("Show.S02E03.1080p.mkv", 2, 3));
        assert!(!file_episode_matches("Show.S02E03.1080p.mkv", 2, 4));
        assert!(file_episode_matches("Show E12.mkv", 1, 12));
        assert!(!file_episode_matches("Movie 2021 1080p.mkv", 1, 1));
        assert!(!file_episode_matches("Show - 01.mkv", 0, 0));
    }
}
