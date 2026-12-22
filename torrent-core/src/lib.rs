use anyhow::{Context, Result};
use librqbit::{
    api::TorrentIdOrHash, dht::DhtPersistenceConfig, AddTorrent, AddTorrentOptions,
    AddTorrentResponse, ConnectionOptions, CreateTorrentOptions, DhtSessionConfig, ListOnlyResponse,
    ListenerMode, ListenerOptions, ManagedTorrent, PeerConnectionOptions, Session, SessionOptions,
    SessionPersistenceConfig,
};
use tokio_util::sync::CancellationToken;
use std::io::Write as IoWrite;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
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
    pub token: String,
    pub cancel: CancellationToken,
    http_task: tokio::task::AbortHandle,
}

pub struct Engine {
    pub rt: tokio::runtime::Runtime,
    pub inner: Mutex<Option<EngineInner>>,
}

static ENGINE: OnceLock<Engine> = OnceLock::new();

// one lifecycle at once: start holds this until session either
// stored in ENGINE.inner or fully stopped, stop signals cancel first
// (without lock) and only then waits for it
static LIFECYCLE: OnceLock<Mutex<()>> = OnceLock::new();
static ACTIVE_TOKEN: OnceLock<Mutex<Option<CancellationToken>>> = OnceLock::new();
// bumped by every stop request, start that began before request and
// only reached its token afterwards still sees it and cancels itself
static CANCEL_EPOCH: AtomicU64 = AtomicU64::new(0);

fn lifecycle_lock() -> std::sync::MutexGuard<'static, ()> {
    LIFECYCLE
        .get_or_init(|| Mutex::new(()))
        .lock()
        .unwrap_or_else(|e| e.into_inner())
}

fn active_token_slot() -> &'static Mutex<Option<CancellationToken>> {
    ACTIVE_TOKEN.get_or_init(|| Mutex::new(None))
}

fn set_active_token(token: CancellationToken) {
    if let Ok(mut g) = active_token_slot().lock() {
        *g = Some(token);
    }
}

fn clear_active_token() {
    if let Ok(mut g) = active_token_slot().lock() {
        *g = None;
    }
}

/// cancel in flight start (if any) and running engine, without
/// waiting for cleanup, safe to call from any thread, any number of times
/// cancel request from app counts as one generation and wakes running
/// engine, stop_engine_sync only cancels tokens, must not bump counter
/// or app generation numbers drift
pub fn signal_stop() {
    CANCEL_EPOCH.fetch_add(1, Ordering::SeqCst);
    cancel_running();
}

fn cancel_running() {
    let mut tokens = Vec::new();
    if let Ok(g) = active_token_slot().lock() {
        if let Some(t) = &*g {
            tokens.push(t.clone());
        }
    }
    if let Ok(g) = engine_slot().lock() {
        if let Some(inner) = &*g {
            tokens.push(inner.cancel.clone());
        }
    }
    for t in tokens {
        t.cancel();
    }
}

fn generate_token() -> String {
    let mut bytes = [0u8; 16];
    let filled = std::fs::File::open("/dev/urandom")
        .and_then(|mut f| std::io::Read::read_exact(&mut f, &mut bytes))
        .is_ok();
    if !filled {
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| (d.as_secs(), d.subsec_nanos()))
            .unwrap_or_default();
        let mut x = (nanos.0 ^ nanos.1 as u64) ^ (std::process::id() as u64) << 32;
        for b in bytes.iter_mut() {
            // xorshift64 fallback, only used where /dev/urandom is missing
            x ^= x << 13;
            x ^= x >> 7;
            x ^= x << 17;
            *b = (x & 0xff) as u8;
        }
    }
    bytes.iter().map(|b| format!("{b:02x}")).collect()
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

// session outlives single torrents so DHT routing and tracker state
// survive candidate switches, its token must never cancel on torrent stop
static SESSION_CACHE: OnceLock<Mutex<Option<(PathBuf, Arc<Session>)>>> = OnceLock::new();

fn session_cache() -> &'static Mutex<Option<(PathBuf, Arc<Session>)>> {
    SESSION_CACHE.get_or_init(|| Mutex::new(None))
}

#[derive(Clone, Debug, Default)]
pub struct StartOpts {
    pub bt_listen_port: Option<u16>,
    pub initial_peer: Option<String>,
    pub file_index: Option<usize>,
    pub disable_dht: bool,
    pub overwrite: bool,
    pub disable_utp: bool,
    pub download_bps: Option<u32>,
    pub upload_bps: Option<u32>,
    pub season: u32,
    pub episode: u32,
    pub title: String,
    pub year: String,
    pub start_ms: u64,
    pub duration_ms: u64,
    /// loopback http token, empty generates random one per start
    pub token: String,
    /// cancel generation caller had seen when it asked for start,
    /// newer generation means stop requested after it and start
    /// cancels itself instead of running until metadata timeout
    pub cancel_gen: Option<u64>,
}

pub const STATE_DIR_NAME: &str = ".rqbit-state";

const DEFAULT_UPLOAD_BPS: u32 = 1024 * 1024;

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

/// strip `/s/<token>/` off loopback path, remainder is what routing
/// sees (`stream.mkv`, `subs/0.srt`, `status`), anything else refused
pub fn authorized_path<'a>(path_only: &'a str, token: &str) -> Option<&'a str> {
    if token.is_empty() {
        return None;
    }
    path_only.strip_prefix(&format!("/s/{token}/"))
}

async fn handle_conn(
    mut sock: tokio::net::TcpStream,
    torrent: Arc<ManagedTorrent>,
    file_id: usize,
    file_len: u64,
    file_name: String,
    served: Arc<AtomicU64>,
    subs: SubFiles,
    token: String,
    cancel: CancellationToken,
) {
    let mut buf: Vec<u8> = Vec::with_capacity(4096);
    let mut chunk = [0u8; 2048];
    let header_end = loop {
        if let Some(pos) = find_double_crlf(&buf) {
            break pos;
        }
        if buf.len() > 65536 {
            return;
        }
        let read = tokio::select! {
            _ = cancel.cancelled() => return,
            r = tokio::time::timeout(std::time::Duration::from_secs(30), sock.read(&mut chunk)) => r,
        };
        match read {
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
    let shown = if token.is_empty() {
        path_only.to_string()
    } else {
        path_only.replace(&token, "***")
    };
    log_line(&format!("http {method} {shown} range={range_hdr:?}"));

    let Some(route) = authorized_path(path_only, &token) else {
        let body = "not found\n";
        let resp = format!(
            "HTTP/1.1 404 Not Found\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            body.len(),
            body
        );
        let _ = sock.write_all(resp.as_bytes()).await;
        return;
    };

    if route == "status" || route == "health" {
        let body = if route == "health" {
            "{\"ok\":true}".to_string()
        } else {
            status_json(&torrent, file_id, file_len, &file_name, &served, &subs)
        };
        let head_only = method.eq_ignore_ascii_case("HEAD");
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            body.len(),
            if head_only { "" } else { &body }
        );
        let _ = sock.write_all(resp.as_bytes()).await;
        return;
    }

    if let Some(rest) = route.strip_prefix("subs/") {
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
        let sub_stream = tokio::select! {
            _ = cancel.cancelled() => None,
            r = torrent.clone().stream(sub_fid) => r.ok(),
        };
        if let Some(mut stream) = sub_stream {
            let mut remaining = content_len;
            let mut cbuf = [0u8; 16384];
            while remaining > 0 {
                let to_read = (remaining.min(cbuf.len() as u64)) as usize;
                let read = tokio::select! {
                    _ = cancel.cancelled() => break,
                    r = stream.read(&mut cbuf[..to_read]) => r,
                };
                match read {
                    Ok(0) => break,
                    Ok(n) => {
                        let written = tokio::select! {
                            _ = cancel.cancelled() => false,
                            r = sock.write_all(&cbuf[..n]) => r.is_ok(),
                        };
                        if !written {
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

    if !(route.starts_with("stream") || route == "file" || route.is_empty()) {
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

    let stream_result = tokio::select! {
        _ = cancel.cancelled() => return,
        r = torrent.clone().stream(file_id) => r,
    };
    let mut stream = match stream_result {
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
        let read = tokio::select! {
            _ = cancel.cancelled() => break,
            r = stream.read(&mut cbuf[..to_read]) => r,
        };
        match read {
            Ok(0) => break,
            Ok(n) => {
                let written = tokio::select! {
                    _ = cancel.cancelled() => false,
                    r = sock.write_all(&cbuf[..n]) => r.is_ok(),
                };
                if !written {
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
    let live_json = base.get("live").cloned();
    if let Some(obj) = base.as_object_mut() {
        obj.insert("file_id".into(), serde_json::json!(file_id));
        obj.insert("file_len".into(), serde_json::json!(file_len));
        obj.insert("file_name".into(), serde_json::json!(file_name));
        obj.insert("served_bytes".into(), serde_json::json!(served.load(Ordering::Relaxed)));
        let have = stats.file_progress.get(file_id).copied().unwrap_or(0);
        obj.insert("file_have_bytes".into(), serde_json::json!(have));
        if file_len > 0 {
            obj.insert(
                "download_frac".into(),
                serde_json::json!(have as f64 / file_len as f64),
            );
        }
        if let Some(live) = &live_json {
            let mbps = live
                .get("download_speed")
                .and_then(|s| s.get("mbps"))
                .and_then(|v| v.as_f64())
                .unwrap_or(0.0);
            obj.insert(
                "download_speed_bps".into(),
                serde_json::json!((mbps * 1024.0 * 1024.0) as u64),
            );
            let peers = live
                .get("snapshot")
                .and_then(|s| s.get("peer_stats"))
                .map(|p| {
                    ["live_tcp", "live_utp", "live_socks"]
                        .iter()
                        .filter_map(|k| p.get(*k).and_then(|v| v.as_u64()))
                        .sum::<u64>()
                })
                .unwrap_or(0);
            obj.insert("peers".into(), serde_json::json!(peers));
        }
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
                "{{\"http_addr\":\"{}\",\"url\":\"http://{}/s/{}\",{}}}",
                inner.http_addr,
                inner.http_addr,
                inner.token,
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

fn word_season(s: &str) -> Option<u32> {
    Some(match s {
        "first" | "one" => 1,
        "second" | "two" => 2,
        "third" | "three" => 3,
        "fourth" | "four" => 4,
        "fifth" | "five" => 5,
        "sixth" | "six" => 6,
        "seventh" | "seven" => 7,
        "eighth" | "eight" => 8,
        "ninth" | "nine" => 9,
        "tenth" | "ten" => 10,
        _ => return None,
    })
}

fn token_spans(name: &str) -> Vec<(String, usize, usize)> {
    let mut out = Vec::new();
    let mut start: Option<usize> = None;
    for (i, ch) in name.char_indices() {
        if ch.is_ascii_alphanumeric() {
            if start.is_none() {
                start = Some(i);
            }
        } else if let Some(s) = start.take() {
            out.push((name[s..i].to_ascii_lowercase(), s, i));
        }
    }
    if let Some(s) = start {
        out.push((name[s..].to_ascii_lowercase(), s, name.len()));
    }
    out
}

fn tokens_of(name: &str) -> Vec<String> {
    token_spans(name).into_iter().map(|(t, _, _)| t).collect()
}

/// season claimed anywhere in path: `S02` (not `S02E03`), `Season 2`,
/// `2nd Season`, `second season`, bare `S02E03` settled by sxx_exx
fn season_marker(name: &str) -> Option<u32> {
    // "Season 2" / "Season: 2" only, "Season - 05" is episode dash
    let lower = name.to_ascii_lowercase();
    let mut from = 0;
    while let Some(rel) = lower[from..].find("season") {
        let after = &lower[from + rel + 6..];
        let after = after.trim_start_matches([' ', ':']);
        let digits: String = after.chars().take_while(|c| c.is_ascii_digit()).take(2).collect();
        if !digits.is_empty() && !after[digits.len()..].starts_with(|c: char| c.is_ascii_digit()) {
            if let Ok(n) = digits.parse::<u32>() {
                if (1..=99).contains(&n) {
                    return Some(n);
                }
            }
        }
        from += rel + 6;
    }
    let toks = tokens_of(name);
    for w in toks.windows(2) {
        if w[0] == "season" {
            if let Some(n) = word_season(&w[1]) {
                return Some(n);
            }
        }
        if w[1] == "season" {
            if let Some(n) = word_season(&w[0]) {
                return Some(n);
            }
            let ord = w[0]
                .strip_suffix("st")
                .or_else(|| w[0].strip_suffix("nd"))
                .or_else(|| w[0].strip_suffix("rd"))
                .or_else(|| w[0].strip_suffix("th"))
                .and_then(|d| d.parse::<u32>().ok());
            if let Some(n) = ord.filter(|n| *n >= 1 && *n <= 99) {
                return Some(n);
            }
        }
    }
    // pack style S02 with no following E digit pair
    let lower = name.to_ascii_lowercase();
    let b = lower.as_bytes();
    let mut i = 0;
    while i + 1 < b.len() {
        if b[i] == b's' && b[i + 1].is_ascii_digit() {
            let mut j = i + 1;
            let mut s = 0u32;
            while j < b.len() && b[j].is_ascii_digit() && j - i <= 3 {
                s = s * 10 + (b[j] - b'0') as u32;
                j += 1;
            }
            let next_is_e = j < b.len() && (b[j] == b'e');
            if !next_is_e && (1..=99).contains(&s) {
                return Some(s);
            }
            i = j.max(i + 1);
            continue;
        }
        i += 1;
    }
    None
}

fn is_date_token(name: &str, spans: &[(String, usize, usize)], i: usize) -> bool {
    let Some((tok, _, start)) = spans.get(i) else { return false };
    if tok.len() != 4 || !tok.bytes().all(|b| b.is_ascii_digit()) {
        return false;
    }
    let Ok(year) = tok.parse::<u32>() else { return false };
    if !(1900..=2099).contains(&year) {
        return false;
    }
    let Some((month, _, _)) = spans.get(i + 1) else { return false };
    let Some((day, day_start, _)) = spans.get(i + 2) else { return false };
    let Some((_, month_start, month_end)) = spans.get(i + 1) else { return false };
    if month.len() > 2 || day.len() > 2 || !month.bytes().all(|b| b.is_ascii_digit()) || !day.bytes().all(|b| b.is_ascii_digit()) {
        return false;
    }
    let sep_ok = |a: usize, b: usize| name[a..b].chars().all(|c| matches!(c, '-' | '.' | '_' | '/' | ' '));
    if !sep_ok(*start, *month_start) || !sep_ok(*month_end, *day_start) {
        return false;
    }
    let m = month.parse::<u32>().unwrap_or(0);
    let d = day.parse::<u32>().unwrap_or(0);
    (1..=12).contains(&m) && (1..=31).contains(&d)
}

fn is_decimal_token(name: &str, start: usize, end: usize) -> bool {
    let b = name.as_bytes();
    let after = end < b.len() && b[end] == b'.' && end + 1 < b.len() && b[end + 1].is_ascii_digit();
    let before = start > 1 && b[start - 1] == b'.' && b[start - 2].is_ascii_digit();
    after || before
}

fn bare_episode_numbers(name: &str) -> Vec<u32> {
    let spans = token_spans(name);
    let mut out = Vec::new();
    let mut i = 0;
    while i < spans.len() {
        let (tok, start, end) = &spans[i];
        if is_date_token(name, &spans, i) {
            i += 3;
            continue;
        }
        let t = tok
            .strip_prefix("ep")
            .or_else(|| tok.strip_prefix('e'))
            .unwrap_or(tok);
        if !t.is_empty() && t.bytes().all(|b| b.is_ascii_digit()) && !is_decimal_token(name, *start, *end) {
            // "Season 2" / "Season.2" number is season, "Season - 05" is episode
            if tok.bytes().all(|b| b.is_ascii_digit()) {
                if let Some((prev, _, prev_end)) = i.checked_sub(1).and_then(|p| spans.get(p)) {
                    if prev == "season" && !name[*prev_end..*start].contains('-') {
                        i += 1;
                        continue;
                    }
                }
            }
            if let Ok(n) = t.parse::<u32>() {
                if (1..=1899).contains(&n) && ![480u32, 720, 1080, 1440].contains(&n) {
                    out.push(n);
                }
            }
        }
        i += 1;
    }
    out
}

fn file_episode_matches(name: &str, season: u32, episode: u32) -> bool {
    if episode == 0 {
        return false;
    }
    if let Some((s, e)) = sxx_exx(name) {
        return s == season && e == episode;
    }
    // bare numbering only counts for season 1, or where season marker
    // in path agrees, S2 `- 05` never satisfies S1 request
    let allowed = match season_marker(name) {
        Some(m) => m == season,
        None => season == 1,
    };
    allowed && bare_episode_numbers(base_name(name)).contains(&episode)
}

fn is_extra_name(name: &str) -> bool {
    let l = name.to_ascii_lowercase();
    l.contains("sample") || l.contains("trailer") || l.contains("featurette")
}

fn is_video_name(name: &str) -> bool {
    let l = name.to_ascii_lowercase();
    [
        ".mp4", ".mkv", ".webm", ".mov", ".m4v", ".ts", ".mts", ".avi", ".wmv", ".mpg", ".mpeg",
        ".3gp",
    ]
    .iter()
    .any(|e| l.ends_with(e))
}

fn marker_conflicts(name: &str, season: u32, episode: u32) -> bool {
    if let Some((s, e)) = sxx_exx(name) {
        return s != season || e != episode;
    }
    if season_marker(name).is_some_and(|m| m != season) {
        return true;
    }
    let bare = bare_episode_numbers(base_name(name));
    !bare.is_empty() && !bare.contains(&episode)
}

fn movie_file_matches(name: &str, title: &str, year: &str) -> bool {
    let ftoks = tokens_of(base_name(name));
    let wanted: Vec<String> = tokens_of(title).into_iter().filter(|t| !t.is_empty()).collect();
    if wanted.is_empty() || !wanted.iter().all(|w| ftoks.contains(w)) {
        return false;
    }
    if let Ok(y) = year.trim().parse::<u32>() {
        let years: Vec<u32> = ftoks
            .iter()
            .filter_map(|t| t.parse::<u32>().ok())
            .filter(|n| (1900..=2099).contains(n))
            .collect();
        if !years.is_empty() && !years.contains(&y) {
            return false;
        }
    }
    true
}

#[cfg(test)]
fn pick_file(
    names: &[String],
    lens: &[u64],
    season: u32,
    episode: u32,
    file_index: Option<usize>,
) -> Result<usize, String> {
    pick_file_titled(names, lens, season, episode, file_index, "", "")
}

fn pick_file_titled(
    names: &[String],
    lens: &[u64],
    season: u32,
    episode: u32,
    file_index: Option<usize>,
    title: &str,
    year: &str,
) -> Result<usize, String> {
    if let Some(i) = file_index {
        return if i < names.len() {
            Ok(i)
        } else {
            Err(format!("file index {i} out of range"))
        };
    }
    let videos: Vec<usize> = names
        .iter()
        .enumerate()
        .filter(|(_, n)| is_video_name(n))
        .map(|(i, _)| i)
        .collect();
    let pool: Vec<usize> = videos
        .iter()
        .copied()
        .filter(|&i| !is_extra_name(&names[i]))
        .collect();
    let pool = if pool.is_empty() { &videos } else { &pool };
    if season > 0 && episode > 0 {
        let matches: Vec<usize> = pool
            .iter()
            .copied()
            .filter(|&i| file_episode_matches(&names[i], season, episode))
            .collect();
        if let Some(best) = matches.iter().copied().max_by_key(|&i| lens[i]) {
            return Ok(best);
        }
        // lone video is episode only when it claims no other season or
        // episode, picking largest of many unmatched files plays wrong one
        if pool.len() == 1 && !marker_conflicts(&names[pool[0]], season, episode) {
            return Ok(pool[0]);
        }
        return Err(format!(
            "no file for S{season}E{episode} in {} candidate files",
            pool.len()
        ));
    }
    if pool.len() > 1 && !title.trim().is_empty() {
        let matched: Vec<usize> = pool
            .iter()
            .copied()
            .filter(|&i| movie_file_matches(&names[i], title, year))
            .collect();
        if matched.is_empty() {
            return Err(format!("no file for movie {title} in {} candidate files", pool.len()));
        }
        return Ok(*matched.iter().max_by_key(|&&i| lens[i]).unwrap());
    }
    pool.iter()
        .copied()
        .max_by_key(|&i| lens[i])
        .or(if names.len() == 1 { Some(0) } else { None })
        .ok_or_else(|| "no playable file in torrent".to_string())
}

fn folder_of(name: &str) -> &str {
    match name.rfind('/') {
        Some(p) => &name[..p],
        None => "",
    }
}

fn base_name(name: &str) -> &str {
    match name.rfind('/') {
        Some(p) => &name[p + 1..],
        None => name,
    }
}

/// same folder tree: equal, nested either way, or either side at root
fn same_tree(a: &str, b: &str) -> bool {
    a == b
        || a.is_empty()
        || b.is_empty()
        || a.starts_with(&format!("{b}/"))
        || b.starts_with(&format!("{a}/"))
}

fn episode_of_file(name: &str) -> Option<(Option<u32>, u32)> {
    if let Some((s, e)) = sxx_exx(name) {
        return Some((Some(s), e));
    }
    bare_episode_numbers(base_name(name)).first().map(|e| (None, *e))
}

/// subtitles for selected file only: episode marked subs must agree,
/// unmarked subs must live in same folder tree (incl. Subs subfolder)
fn sub_file_ids_for(names: &[String], selected: usize) -> Vec<usize> {
    let Some(sel) = names.get(selected) else {
        return Vec::new();
    };
    let sel_folder = folder_of(sel);
    // episode numbers live in file name, folder path numbers (Season 2)
    // would pollute bare number scan
    let sel_ep = episode_of_file(base_name(sel));
    let sel_season = sxx_exx(sel).map(|(s, _)| s).or_else(|| season_marker(sel));
    names
        .iter()
        .enumerate()
        .filter(|(_, n)| is_sub_file(n))
        .filter(|(_, n)| {
            let folder = folder_of(n);
            if let Some((s, e)) = sxx_exx(n) {
                return match sel_ep {
                    // bare numbered selection takes its season from folder,
                    // SxxEyy sub in another season must not attach
                    Some((ss, se)) => e == se && ss.or(sel_season).map_or(true, |x| x == s),
                    None => false,
                };
            }
            if let Some(ms) = season_marker(n) {
                if let Some(ss) = sel_season {
                    if ms != ss {
                        return false;
                    }
                }
            }
            let bare = bare_episode_numbers(base_name(n));
            if !bare.is_empty() {
                return match sel_ep {
                    Some((_, se)) => bare.contains(&se),
                    None => false,
                };
            }
            // unnumbered subs in a multi-video pack belong to some other episode
            if sel_ep.is_some() && names.iter().filter(|x| is_video_name(x)).count() > 1 {
                return false;
            }
            same_tree(folder, sel_folder)
        })
        .map(|(i, _)| i)
        .collect()
}

#[cfg(test)]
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

fn latest_mtime(path: &Path) -> SystemTime {
    let mut latest = std::fs::metadata(path)
        .and_then(|m| m.modified())
        .unwrap_or(SystemTime::UNIX_EPOCH);
    if path.is_dir() {
        if let Ok(rd) = std::fs::read_dir(path) {
            for e in rd.flatten() {
                latest = latest.max(latest_mtime(&e.path()));
            }
        }
    }
    latest
}

/// evict oldest top level entries (by newest file inside them, long
/// download counts as recent) until incoming file fits cap,
/// returns top level names actually removed
fn evict_old_cache(
    root: &Path,
    keep: &std::collections::HashSet<String>,
    incoming_len: u64,
) -> Vec<String> {
    evict_old_cache_capped(root, keep, incoming_len, CACHE_CAP_BYTES)
}

fn evict_old_cache_capped(
    root: &Path,
    keep: &std::collections::HashSet<String>,
    incoming_len: u64,
    cap: u64,
) -> Vec<String> {
    let mut removed_names = Vec::new();
    let rd = match std::fs::read_dir(root) {
        Ok(r) => r,
        Err(_) => return removed_names,
    };
    let mut entries: Vec<(PathBuf, SystemTime, u64)> = Vec::new();
    let mut total: u64 = 0;
    for e in rd.flatten() {
        let name = e.file_name().to_string_lossy().to_string();
        if name == STATE_DIR_NAME {
            continue;
        }
        let usage = dir_usage(&e.path());
        total += usage;
        entries.push((e.path(), latest_mtime(&e.path()), usage));
    }
    let target = if incoming_len >= cap { cap } else { cap.saturating_sub(incoming_len) };
    if total <= target {
        return removed_names;
    }
    entries.sort_by_key(|(_, t, _)| *t);
    for (path, _t, usage) in entries {
        if total <= target {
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
            total = total.saturating_sub(usage);
            log_line(&format!("cache evict {} ({} bytes used)", path.display(), total));
            removed_names.push(name);
        } else {
            log_line(&format!("cache evict FAILED {}", path.display()));
        }
    }
    removed_names
}

const STATE_INDEX_FILE: &str = "state-index.json";

/// own hash -> top level cache entry index, rqbit session.json
/// rewritten every start (and has no file name for single file torrents),
/// pruning cannot rely on it alone
fn read_own_index(dir: &Path) -> Vec<(String, String)> {
    let Ok(text) = std::fs::read(dir.join(STATE_INDEX_FILE)) else {
        return Vec::new();
    };
    let Ok(v) = serde_json::from_slice::<serde_json::Value>(&text) else {
        return Vec::new();
    };
    let Some(map) = v.as_object() else {
        return Vec::new();
    };
    map.iter()
        .filter_map(|(h, t)| t.as_str().map(|t| (h.clone(), t.to_string())))
        .collect()
}

fn write_own_index(dir: &Path, entries: &[(String, String)]) {
    let map: serde_json::Map<String, serde_json::Value> =
        entries.iter().map(|(h, t)| (h.clone(), serde_json::json!(t))).collect();
    let Ok(text) = serde_json::to_vec(&serde_json::Value::Object(map)) else {
        return;
    };
    let path = dir.join(STATE_INDEX_FILE);
    let tmp = dir.join(format!("{STATE_INDEX_FILE}.tmp"));
    if std::fs::write(&tmp, text).is_ok() && std::fs::rename(&tmp, &path).is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
}

fn remember_state_entry(dir: &Path, hash: &str, top: &str) {
    if hash.is_empty() || top.is_empty() {
        return;
    }
    let mut entries = read_own_index(dir);
    entries.retain(|(h, _)| h != hash);
    entries.push((hash.to_string(), top.to_string()));
    write_own_index(dir, &entries);
}

/// (info_hash, output top level name) per torrent, own index first and
/// previous session json as fallback for torrents indexed before it
fn read_state_index(dir: &Path) -> Vec<(String, String)> {
    let mut out = read_own_index(dir);
    let Ok(text) = std::fs::read(dir.join("session.json")) else {
        return out;
    };
    let Ok(v) = serde_json::from_slice::<serde_json::Value>(&text) else {
        return out;
    };
    if let Some(map) = v.get("torrents").and_then(|t| t.as_object()) {
        for t in map.values() {
            let hash = t
                .get("info_hash")
                .and_then(|h| h.as_str())
                .unwrap_or_default()
                .to_string();
            if hash.is_empty() || out.iter().any(|(h, _)| *h == hash) {
                continue;
            }
            let top = t
                .get("output_folder")
                .and_then(|p| p.as_str())
                .map(|p| {
                    Path::new(p)
                        .iter()
                        .last()
                        .map(|c| c.to_string_lossy().to_string())
                        .unwrap_or_default()
                })
                .unwrap_or_default();
            out.push((hash, top));
        }
    }
    out
}

/// delete persisted bitfield/torrent files for torrents whose top level
/// output folder was just evicted, files from running torrent stay
fn prune_state_files(
    dir: &Path,
    index: &[(String, String)],
    removed_tops: &[String],
    keep_hashes: &[String],
) {
    if removed_tops.is_empty() {
        return;
    }
    let mut pruned: Vec<String> = Vec::new();
    for (hash, top) in index {
        if keep_hashes.iter().any(|k| k == hash) || !removed_tops.contains(top) {
            continue;
        }
        for ext in ["bitv", "torrent"] {
            let f = dir.join(format!("{hash}.{ext}"));
            if std::fs::remove_file(&f).is_ok() {
                log_line(&format!("pruned state {} for evicted {top}", f.display()));
            }
        }
        pruned.push(hash.clone());
    }
    if !pruned.is_empty() {
        let kept: Vec<(String, String)> = read_own_index(dir)
            .into_iter()
            .filter(|(h, _)| !pruned.contains(h))
            .collect();
        write_own_index(dir, &kept);
    }
}

fn install_tls_provider_once() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        let _ = rustls::crypto::ring::default_provider().install_default();
        log_line("tls: ring crypto provider installed");
    });
}

/// start session + torrent + http server, blocking (must be called off
/// android main thread / from thread with no tokio runtime),
/// `input` is magnet URL, http(s) .torrent URL, or local .torrent path,
/// returns loopback stream URL
pub fn start_engine_sync(
    input: &str,
    cache_dir: &Path,
    log_path: Option<PathBuf>,
    opts: StartOpts,
) -> Result<String> {
    start_engine_race_sync(input, cache_dir, log_path, opts).map(|(url, _)| url)
}

/// returns loopback stream URL and winning magnet when input held newline-separated magnets
pub fn start_engine_race_sync(
    input: &str,
    cache_dir: &Path,
    log_path: Option<PathBuf>,
    opts: StartOpts,
) -> Result<(String, Option<String>)> {
    init_logging(log_path);
    install_tls_provider_once();
    std::fs::create_dir_all(cache_dir).context("create cache dir")?;
    // read before lock: stop queued behind this call must still win
    let _guard = lifecycle_lock();
    let cancel = CancellationToken::new();
    set_active_token(cancel.clone());
    if opts.cancel_gen.is_some_and(|gen| gen != CANCEL_EPOCH.load(Ordering::SeqCst)) {
        cancel.cancel();
    }
    let cache_dir_owned = cache_dir.to_path_buf();
    let input_owned = input.to_string();
    let result = runtime().block_on(async move {
        start_inner(&input_owned, &cache_dir_owned, &opts, cancel).await
    });
    clear_active_token();
    result
}

async fn start_inner(
    input: &str,
    cache_dir: &Path,
    opts: &StartOpts,
    cancel: CancellationToken,
) -> Result<(String, Option<String>)> {
    // serialized by lifecycle lock in start_engine_sync
    stop_inner_async().await;

    let state_dir = cache_dir.join(STATE_DIR_NAME);
    std::fs::create_dir_all(&state_dir).context("create state dir")?;
    // persisted torrents must not auto resume on next session,
    // .bitv files stay on disk and picked up by info hash (fastresume)
    let old_index = read_state_index(&state_dir);

    let token = if opts.token.is_empty() {
        generate_token()
    } else {
        opts.token.clone()
    };

    let cached = {
        let cache = session_cache().lock().unwrap_or_else(|e| e.into_inner());
        match &*cache {
            Some((dir, session)) if dir.as_path() == cache_dir => Some(session.clone()),
            _ => None,
        }
    };
    let session = match cached {
        Some(session) => session,
        None => {
            let _ = std::fs::remove_file(state_dir.join("session.json"));
            let session_opts = SessionOptions {
                dht: if opts.disable_dht {
                    None
                } else {
                    Some(DhtSessionConfig {
                        bootstrap_addrs: None,
                        port: None,
                        persistence: Some(DhtPersistenceConfig {
                            dump_interval: Some(Duration::from_secs(30)),
                            config_filename: Some(state_dir.join("dht.json")),
                        }),
                    })
                },
                connect: Some(ConnectionOptions {
                    enable_tcp: true,
                    proxy_url: None,
                    peer_opts: Some(PeerConnectionOptions {
                        connect_timeout: Some(Duration::from_secs(15)),
                        ..Default::default()
                    }),
                }),
                // app streams outbound with uTP + listener, host tests keep loopback TCP
                listen: if opts.bt_listen_port.is_some() || opts.disable_dht {
                    opts.bt_listen_port.map(|p| ListenerOptions {
                        mode: ListenerMode::TcpOnly,
                        listen_addr: ([127, 0, 0, 1], p).into(),
                        ipv4_only: true,
                        ..Default::default()
                    })
                } else {
                    Some(ListenerOptions {
                        mode: if opts.disable_utp {
                            ListenerMode::TcpOnly
                        } else {
                            ListenerMode::TcpAndUtp
                        },
                        enable_upnp_port_forwarding: true,
                        ..Default::default()
                    })
                },
                // phones here have global ipv6, v4 only discards half the swarm
                ipv4_only: false,
                fastresume: true,
                persistence: Some(SessionPersistenceConfig::Json {
                    folder: Some(state_dir.clone()),
                }),
                // dht routing table survives app restarts in the state dir
                // separate token, torrent stops cancel only their own token
                cancellation_token: Some(CancellationToken::new()),
                ratelimits: librqbit::limits::LimitsConfig {
                    download_bps: opts.download_bps.and_then(std::num::NonZeroU32::new),
                    upload_bps: Some(
                        opts.upload_bps
                            .and_then(std::num::NonZeroU32::new)
                            .unwrap_or_else(|| std::num::NonZeroU32::new(DEFAULT_UPLOAD_BPS).unwrap()),
                    ),
                },
                ..Default::default()
            };
            let session = Session::new_with_opts(cache_dir.to_path_buf(), session_opts)
                .await
                .context("session new")?;
            log_line(&format!("session bt listen={:?}", session.listen_addr()));
            let old = {
                let mut cache = session_cache().lock().unwrap_or_else(|e| e.into_inner());
                cache.replace((cache_dir.to_path_buf(), session.clone()))
            };
            if let Some((_, old)) = old {
                old.stop().await;
            }
            session
        }
    };

    match start_with_session(&session, input, cache_dir, &state_dir, &old_index, opts, token, cancel.clone()).await {
        Ok(done) => Ok(done),
        Err(e) => {
            // a failed race cleans its own torrents; keep the cached session/DHT
            let has_torrents = session.with_torrents(|mut it| it.next().is_some());
            if has_torrents {
                // failed start can leave a partial-metadata torrent whose
                // delete() panics, only a full session stop is safe there
                {
                    let mut cache = session_cache().lock().unwrap_or_else(|e2| e2.into_inner());
                    let evict = matches!(&*cache, Some((_, s)) if Arc::ptr_eq(s, &session));
                    if evict {
                        *cache = None;
                    }
                }
                session.stop().await;
            }
            Err(e)
        }
    }
}

fn stop_requested(opts: &StartOpts, cancel: &CancellationToken) -> bool {
    cancel.is_cancelled()
        || opts.cancel_gen.is_some_and(|gen| gen != CANCEL_EPOCH.load(Ordering::SeqCst))
}

async fn race_metadata(
    session: &Arc<Session>,
    inputs: &[&str],
    opts: &StartOpts,
    deadline: tokio::time::Instant,
    cancel: &CancellationToken,
) -> Result<Vec<(String, ListOnlyResponse)>> {
    let batch: Vec<&str> = inputs.iter().take(3).copied().collect();
    log_line(&format!("racing metadata for {} magnets", batch.len()));
    let mut set = tokio::task::JoinSet::new();
    for (idx, magnet) in batch.iter().enumerate() {
        let s = session.clone();
        let m = magnet.to_string();
        let overwrite = opts.overwrite;
        set.spawn(async move {
            let add_opts = AddTorrentOptions {
                overwrite,
                list_only: true,
                ..Default::default()
            };
            let r = s.add_torrent(AddTorrent::from_url(m), Some(add_opts)).await;
            (idx, r)
        });
    }
    let mut found: Vec<(String, ListOnlyResponse)> = Vec::new();
    let mut hashes: std::collections::HashSet<String> = std::collections::HashSet::new();
    let mut first_at: Option<tokio::time::Instant> = None;
    loop {
        if set.is_empty() {
            break;
        }
        let grace_end = first_at.map(|t| t + std::time::Duration::from_millis(1200));
        if grace_end.is_some_and(|g| tokio::time::Instant::now() >= g) {
            set.abort_all();
            break;
        }
        let until = grace_end.map_or(deadline, |g| g.min(deadline));
        let joined = tokio::select! {
            _ = cancel.cancelled() => anyhow::bail!("cancelled"),
            _ = tokio::time::sleep_until(until) => None,
            j = set.join_next() => j,
        };
        let Some(j) = joined else {
            if first_at.is_some() {
                set.abort_all();
                break;
            }
            anyhow::bail!("metadata timeout");
        };
        match j {
            Ok((idx, Ok(AddTorrentResponse::ListOnly(lo)))) => {
                let names: Vec<String> = lo
                    .info
                    .iter_file_details()
                    .map(|fd| fd.filename.to_pathbuf().to_string_lossy().to_string())
                    .collect();
                let lens: Vec<u64> = lo.info.iter_file_details().map(|fd| fd.len).collect();
                if let Err(e) = pick_file_titled(
                    &names,
                    &lens,
                    opts.season,
                    opts.episode,
                    opts.file_index,
                    &opts.title,
                    &opts.year,
                ) {
                    log_line(&format!("race candidate {idx} skipped: {e}"));
                    continue;
                }
                if !hashes.insert(lo.info_hash.as_string()) {
                    continue;
                }
                found.push((batch[idx].to_string(), lo));
                if first_at.is_none() {
                    first_at = Some(tokio::time::Instant::now());
                }
                if found.len() >= 3 {
                    set.abort_all();
                    break;
                }
            }
            Ok((idx, Err(e))) => log_line(&format!("race candidate {idx} failed: {e:#}")),
            Ok((_, Ok(_))) => log_line("race candidate returned no metadata"),
            Err(e) => log_line(&format!("race task failed: {e}")),
        }
    }
    if found.is_empty() {
        anyhow::bail!("metadata race failed");
    }
    Ok(found)
}

async fn add_from_list_only(
    session: &Arc<Session>,
    input: &str,
    lo: ListOnlyResponse,
    opts: &StartOpts,
    cancel: &CancellationToken,
    output_folder: Option<&Path>,
) -> Result<Arc<ManagedTorrent>> {
    let mut add_opts = AddTorrentOptions {
        overwrite: opts.overwrite,
        ..Default::default()
    };
    if let Some(dir) = output_folder {
        add_opts.output_folder = Some(dir.to_string_lossy().to_string());
    }
    if let Some(peer) = &opts.initial_peer {
        let addr: SocketAddr = peer.parse().context("parse initial peer")?;
        add_opts.initial_peers = Some(vec![addr]);
    } else if !lo.seen_peers.is_empty() {
        add_opts.initial_peers = Some(lo.seen_peers.iter().take(64).copied().collect());
    }
    if let Ok(magnet) = librqbit::Magnet::parse(input) {
        if !magnet.trackers.is_empty() {
            add_opts.trackers = Some(magnet.trackers);
        }
    }
    let info_hash = lo.info_hash;
    let readd_deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(10);
    let resp = tokio::select! {
        _ = cancel.cancelled() => {
            let _ = session.delete(TorrentIdOrHash::Hash(info_hash), true).await;
            anyhow::bail!("cancelled")
        }
        r = tokio::time::timeout_at(
            readd_deadline,
            session.add_torrent(AddTorrent::from_bytes(lo.torrent_bytes), Some(add_opts)),
        ) => match r {
            Ok(r) => r.context("add race candidate")?,
            Err(_) => anyhow::bail!("metadata timeout"),
        },
    };
    resp.into_handle().context("race candidate without handle")
}

struct RaceEntry {
    input: String,
    handle: Arc<ManagedTorrent>,
    file_id: usize,
    offset: u64,
    target: u64,
    cleanup_folder: Option<PathBuf>,
}

const DATA_RACE_BYTES: u64 = 1024 * 1024;
const DATA_RACE_WAIT_SECS: u64 = 15;

async fn select_only_files(session: &Arc<Session>, handle: &Arc<ManagedTorrent>, file_id: usize) {
    let names = match handle.with_metadata(|m| {
        m.file_infos
            .iter()
            .map(|f| f.relative_filename.to_string_lossy().to_string())
            .collect::<Vec<_>>()
    }) {
        Ok(v) => v,
        Err(_) => return,
    };
    let subs = sub_file_ids_for(&names, file_id);
    if names.len() > 1 || !subs.is_empty() {
        let mut only = std::collections::HashSet::new();
        only.insert(file_id);
        for s in subs {
            only.insert(s);
        }
        if let Err(e) = session.update_only_files(handle, &only).await {
            log_line(&format!("update_only_files failed (continuing): {e:#}"));
        }
    }
}

async fn cleanup_entries(session: &Arc<Session>, entries: &mut Vec<RaceEntry>) {
    for e in entries.drain(..) {
        let delete_files = e.cleanup_folder.is_some();
        let _ = session
            .delete(TorrentIdOrHash::Id(e.handle.id()), delete_files)
            .await;
        if let Some(folder) = e.cleanup_folder {
            let _ = std::fs::remove_dir_all(folder);
        }
    }
}

fn cached_race_folder(cache_dir: &Path, old_index: &[(String, String)], hash: &str) -> Option<PathBuf> {
    old_index
        .iter()
        .find(|(h, top)| h == hash && top.starts_with("race-"))
        .map(|(_, top)| cache_dir.join(top))
        .filter(|p| p.is_dir())
}

fn race_output(cache_dir: &Path, old_index: &[(String, String)], hash: &str) -> (PathBuf, Option<PathBuf>) {
    let race_dir = cache_dir.join(format!("race-{hash}"));
    let cached_dir = old_index
        .iter()
        .find(|(h, _)| h == hash)
        .map(|(_, top)| cache_dir.join(top))
        .filter(|p| p.is_dir());
    match cached_dir {
        Some(dir) => (dir, None),
        None => (race_dir.clone(), Some(race_dir)),
    }
}

async fn race_data(
    session: &Arc<Session>,
    cands: Vec<(String, ListOnlyResponse)>,
    opts: &StartOpts,
    cancel: &CancellationToken,
    cache_dir: &Path,
    old_index: &[(String, String)],
) -> Result<(Arc<ManagedTorrent>, String)> {
    log_line(&format!("racing data for {} magnets", cands.len()));
    let init_deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(30);
    let mut entries: Vec<RaceEntry> = Vec::new();
    for (input, lo) in cands {
        if cancel.is_cancelled() {
            cleanup_entries(session, &mut entries).await;
            anyhow::bail!("cancelled");
        }
        let names: Vec<String> = lo
            .info
            .iter_file_details()
            .map(|fd| fd.filename.to_pathbuf().to_string_lossy().to_string())
            .collect();
        let lens: Vec<u64> = lo.info.iter_file_details().map(|fd| fd.len).collect();
        let file_id = match pick_file_titled(
            &names,
            &lens,
            opts.season,
            opts.episode,
            opts.file_index,
            &opts.title,
            &opts.year,
        ) {
            Ok(id) => id,
            Err(e) => {
                log_line(&format!("race data skip {input}: {e}"));
                continue;
            }
        };
        let hash = lo.info_hash.as_string();
        let (output, cleanup) = race_output(cache_dir, old_index, &hash);
        let delete_files = cleanup.is_some();
        let handle = match add_from_list_only(session, &input, lo, opts, cancel, Some(output.as_path())).await {
            Ok(h) => h,
            Err(e) => {
                log_line(&format!("race data add failed: {e:#}"));
                if let Some(f) = &cleanup {
                    let _ = std::fs::remove_dir_all(f);
                }
                if cancel.is_cancelled() {
                    cleanup_entries(session, &mut entries).await;
                    anyhow::bail!("cancelled");
                }
                continue;
            }
        };
        let init = tokio::select! {
            _ = cancel.cancelled() => {
                let _ = session.delete(TorrentIdOrHash::Id(handle.id()), delete_files).await;
                if let Some(f) = &cleanup {
                    let _ = std::fs::remove_dir_all(f);
                }
                cleanup_entries(session, &mut entries).await;
                anyhow::bail!("cancelled")
            }
            r = tokio::time::timeout_at(init_deadline, handle.wait_until_initialized()) => r,
        };
        match init {
            Ok(Ok(())) => {
                select_only_files(session, &handle, file_id).await;
                let file_len = lens.get(file_id).copied().unwrap_or(0);
                let offset = if opts.start_ms > 0 && opts.duration_ms > 0 && file_len > 0 {
                    let frac = (opts.start_ms as f64 / opts.duration_ms as f64).clamp(0.0, 1.0);
                    (file_len as f64 * frac) as u64
                } else {
                    0
                };
                let remaining = file_len.saturating_sub(offset).max(1);
                let target = remaining.min(DATA_RACE_BYTES).max(1);
                entries.push(RaceEntry {
                    input,
                    handle,
                    file_id,
                    offset,
                    target,
                    cleanup_folder: cleanup,
                });
            }
            Ok(Err(e)) => {
                log_line(&format!("race data init failed: {e:#}"));
                let _ = session.delete(TorrentIdOrHash::Id(handle.id()), delete_files).await;
                if let Some(f) = &cleanup {
                    let _ = std::fs::remove_dir_all(f);
                }
            }
            Err(_) => {
                log_line("race data init timeout");
                let _ = session.delete(TorrentIdOrHash::Id(handle.id()), delete_files).await;
                if let Some(f) = &cleanup {
                    let _ = std::fs::remove_dir_all(f);
                }
            }
        }
    }
    if entries.is_empty() {
        anyhow::bail!("no raced torrent initialized");
    }
    let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(DATA_RACE_WAIT_SECS);
    let mut jobs = tokio::task::JoinSet::new();
    for (i, e) in entries.iter().enumerate() {
        let h = e.handle.clone();
        let fid = e.file_id;
        let offset = e.offset;
        let need = e.target.max(1);
        jobs.spawn(async move {
            let mut stream = h.stream(fid).await?;
            if offset > 0 {
                stream.seek(std::io::SeekFrom::Start(offset)).await?;
            }
            let mut buf = [0u8; 32768];
            let mut got = 0u64;
            while got < need {
                let n = stream.read(&mut buf).await?;
                if n == 0 {
                    break;
                }
                got += n as u64;
            }
            if got < need {
                anyhow::bail!("stream short {got}/{need}");
            }
            Ok::<usize, anyhow::Error>(i)
        });
    }
    let winner_idx = loop {
        let next = tokio::select! {
            _ = cancel.cancelled() => Err("cancelled"),
            _ = tokio::time::sleep_until(deadline) => Err("no peer data in raced torrents"),
            j = jobs.join_next() => Ok(j),
        };
        let joined = match next {
            Ok(j) => j,
            Err(msg) => {
                jobs.abort_all();
                cleanup_entries(session, &mut entries).await;
                anyhow::bail!("{msg}");
            }
        };
        match joined {
            Some(Ok(Ok(i))) => break i,
            Some(Ok(Err(e))) => log_line(&format!("race data stream failed: {e:#}")),
            Some(Err(e)) => log_line(&format!("race data task failed: {e}")),
            None => {
                jobs.abort_all();
                cleanup_entries(session, &mut entries).await;
                anyhow::bail!("no peer data in raced torrents");
            }
        }
    };
    jobs.abort_all();
    let winner = entries.swap_remove(winner_idx);
    let RaceEntry {
        input: winner_input,
        handle: winner_handle,
        ..
    } = winner;
    cleanup_entries(session, &mut entries).await;
    log_line(&format!("data race winner {winner_input}"));
    Ok((winner_handle, winner_input))
}

#[allow(clippy::too_many_arguments)]
async fn start_with_session(
    session: &Arc<Session>,
    input: &str,
    cache_dir: &Path,
    state_dir: &Path,
    old_index: &[(String, String)],
    opts: &StartOpts,
    token: String,
    cancel: CancellationToken,
) -> Result<(String, Option<String>)> {
    // one budget for add+init: dead magnet must not sit in add_torrent forever
    let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(30);
    let inputs: Vec<&str> = input.lines().map(str::trim).filter(|l| !l.is_empty()).collect();
    let (handle, winner_input) = if inputs.len() > 1 {
        let race_deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(12);
        let cands = race_metadata(session, &inputs, opts, race_deadline, &cancel).await?;
        if cands.len() == 1 {
            let (input, lo) = cands.into_iter().next().unwrap();
            let out = cached_race_folder(cache_dir, old_index, &lo.info_hash.as_string());
            let h = add_from_list_only(session, &input, lo, opts, &cancel, out.as_deref()).await?;
            log_line(&format!("metadata race winner {input}"));
            (h, input)
        } else {
            race_data(session, cands, opts, &cancel, cache_dir, old_index).await?
        }
    } else {
        let add = if input.starts_with("magnet:") || input.starts_with("http") {
            AddTorrent::from_url(input.to_string())
        } else {
            AddTorrent::from_local_filename(input).with_context(|| format!("read torrent file {input}"))?
        };
        let mut add_opts = AddTorrentOptions {
            overwrite: opts.overwrite,
            ..Default::default()
        };
        if let Some(peer) = &opts.initial_peer {
            let addr: SocketAddr = peer.parse().context("parse initial peer")?;
            add_opts.initial_peers = Some(vec![addr]);
        }
        if let Ok(magnet) = librqbit::Magnet::parse(input) {
            let hash = magnet
                .as_id20()
                .map(|h| h.as_string())
                .or_else(|| magnet.as_id32().map(|h| h.as_string()));
            if let Some(dir) = hash.and_then(|h| cached_race_folder(cache_dir, old_index, &h)) {
                add_opts.output_folder = Some(dir.to_string_lossy().to_string());
            }
        }
        let resp = tokio::select! {
            _ = cancel.cancelled() => anyhow::bail!("cancelled"),
            r = tokio::time::timeout_at(deadline, session.add_torrent(add, Some(add_opts))) => match r {
                Ok(r) => r.context("add_torrent")?,
                Err(_) => anyhow::bail!("metadata timeout"),
            },
        };
        let handle = resp
            .into_handle()
            .context("torrent already managed without handle / list only")?;
        (handle, input.to_string())
    };
    log_line("added torrent, waiting initialized (metadata + file check)...");
    let init_deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(30);
    let init = tokio::select! {
        _ = cancel.cancelled() => anyhow::bail!("cancelled"),
        r = tokio::time::timeout_at(init_deadline, handle.wait_until_initialized()) => r,
    };
    match init {
        Ok(r) => r.context("wait_until_initialized")?,
        Err(_) => anyhow::bail!("metadata timeout"),
    }
    if stop_requested(opts, &cancel) {
        anyhow::bail!("cancelled");
    }

    let (file_id, file_len, file_name, nfiles, mut keep_names, subs_info) = handle.with_metadata(|m| -> Result<(_, _, _, _, _, _)> {
        let infos = &m.file_infos;
        let names: Vec<String> = infos
            .iter()
            .map(|f| f.relative_filename.to_string_lossy().to_string())
            .collect();
        let lens: Vec<u64> = infos.iter().map(|f| f.len).collect();
        let fid = pick_file_titled(
            &names,
            &lens,
            opts.season,
            opts.episode,
            opts.file_index,
            &opts.title,
            &opts.year,
        )
        .map_err(|e| anyhow::anyhow!(e))?;
        let fi = &infos[fid];
        let mut keep_names: std::collections::HashSet<String> = names
            .iter()
            .filter_map(|n| n.split('/').next().map(|s| s.to_string()))
            .collect();
        if let Some(n) = m.info.name() {
            keep_names.insert(n.to_string());
        }
        for n in &names {
            keep_names.insert(n.clone());
        }
        let subs_info: Vec<(usize, String, u64)> = sub_file_ids_for(&names, fid)
            .into_iter()
            .map(|i| (i, names[i].clone(), infos[i].len))
            .collect();
        Ok((
            fid,
            fi.len,
            fi.relative_filename.to_string_lossy().to_string(),
            infos.len(),
            keep_names,
            subs_info,
        ))
    })??;
    log_line(&format!(
        "metadata ready: {nfiles} files, picked id={file_id} name={file_name} len={file_len}"
    ));
    let out_folder = handle.output_folder().to_path_buf();
    let race_top = if out_folder != cache_dir {
        out_folder.file_name().map(|n| n.to_string_lossy().to_string())
    } else {
        None
    };
    if let Some(rt) = &race_top {
        keep_names.insert(rt.clone());
    }
    let top = race_top.unwrap_or_else(|| file_name.split('/').next().unwrap_or(&file_name).to_string());
    remember_state_entry(state_dir, &handle.info_hash().as_string(), &top);
    let removed = evict_old_cache(cache_dir, &keep_names, file_len);
    prune_state_files(
        state_dir,
        old_index,
        &removed,
        &[
            handle.info_hash().as_string(),
            format!("{:?}", handle.info_hash()),
        ],
    );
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
    if stop_requested(opts, &cancel) {
        anyhow::bail!("cancelled");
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
    let token_c = token.clone();
    let cancel_http = cancel.clone();
    let http_task = tokio::spawn(async move {
        loop {
            match listener.accept().await {
                Ok((sock, _peer)) => {
                    let t = torrent_c.clone();
                    let s = served2.clone();
                    let fnm = fname_c.clone();
                    let sb = subs_c.clone();
                    let tok = token_c.clone();
                    let can = cancel_http.clone();
                    tokio::spawn(async move {
                        handle_conn(sock, t, file_id, file_len, fnm, s, sb, tok, can).await;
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
        token: token.clone(),
        cancel: cancel.clone(),
        http_task: http_task.abort_handle(),
    };
    {
        let mut slot = engine_slot().lock().unwrap_or_else(|e| e.into_inner());
        if stop_requested(opts, &cancel) {
            drop(slot);
            http_task.abort();
            anyhow::bail!("cancelled");
        }
        *slot = Some(inner);
    }
    let ext = file_name
        .rsplit('.')
        .next()
        .map(|e| e.to_ascii_lowercase())
        .filter(|e| ["mp4", "mkv", "webm", "mov", "m4v", "ts"].contains(&e.as_str()))
        .unwrap_or_else(|| "bin".to_string());
    let url = format!(
        "http://127.0.0.1:{}/s/{}/stream.{}",
        http_addr.port(),
        token,
        ext
    );
    log_line(&format!("http ready {url}"));
    Ok((url, Some(winner_input)))
}

async fn stop_inner_async() {
    let taken = {
        let mut slot = engine_slot().lock().unwrap_or_else(|e| e.into_inner());
        slot.take()
    };
    if let Some(inner) = taken {
        inner.cancel.cancel();
        inner.http_task.abort();
        // torrent is initialized here so delete is safe, files stay for
        // fastresume and the cached session keeps DHT for the next start
        if let Err(e) = inner
            .session
            .delete(TorrentIdOrHash::Id(inner.torrent.id()), false)
            .await
        {
            log_line(&format!("session delete torrent failed: {e:#}"));
        }
        log_line("stopped");
    }
}

pub fn stop_engine_sync() {
    cancel_running();
    let _guard = lifecycle_lock();
    let rt = runtime();
    rt.block_on(async move {
        stop_inner_async().await;
    });
}

/// seed mode (host tests): create torrent from `path`, write .torrent
/// bytes to `out_torrent`, serve it from cache_dir (=seed folder output),
/// returns (magnet, bt_listen_port)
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
    let _guard = lifecycle_lock();
    let cancel = CancellationToken::new();
    set_active_token(cancel.clone());
    let path_b = path.to_path_buf();
    let cache_b = cache_dir.to_path_buf();
    let out_b = out_torrent.to_path_buf();
    let result = runtime().block_on(async move {
        seed_inner(&path_b, &cache_b, &out_b, bt_port, piece_length, cancel).await
    });
    clear_active_token();
    result
}

async fn seed_inner(
    path: &Path,
    cache_dir: &Path,
    out_torrent: &Path,
    bt_port: u16,
    piece_length: Option<u32>,
    cancel: CancellationToken,
) -> Result<(String, u16)> {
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
        cancellation_token: Some(cancel.clone()),
        ..Default::default()
    };
    let session = Session::new_with_opts(cache_dir.to_path_buf(), session_opts).await?;
    match seed_with_session(&session, path, cache_dir, out_torrent, bt_port, piece_length, cancel.clone()).await {
        Ok(v) => Ok(v),
        Err(e) => {
            session.stop().await;
            Err(e)
        }
    }
}

async fn seed_with_session(
    session: &Arc<Session>,
    path: &Path,
    cache_dir: &Path,
    out_torrent: &Path,
    bt_port: u16,
    piece_length: Option<u32>,
    cancel: CancellationToken,
) -> Result<(String, u16)> {
    let _ = cache_dir;
    let (result, handle) = session
        .create_and_serve_torrent(
            path,
            CreateTorrentOptions {
                name: None,
                trackers: vec![],
                piece_length,
            },
        )
        .await
        .map_err(|e| anyhow::anyhow!("create_and_serve: {:?}", e))?;
    let bytes = result.as_bytes()?;
    std::fs::write(out_torrent, &bytes)?;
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
    let token = generate_token();
    let token_c = token.clone();
    let cancel_http = cancel.clone();
    let http_task = tokio::spawn(async move {
        loop {
            match listener.accept().await {
                Ok((sock, _)) => {
                    let t = torrent_c.clone();
                    let s = served2.clone();
                    let fnm = fname_c.clone();
                    let tok = token_c.clone();
                    let can = cancel_http.clone();
                    tokio::spawn(async move {
                        handle_conn(sock, t, 0, file_len, fnm, s, Arc::new(Vec::new()), tok, can).await;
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
        token,
        cancel,
        http_task: http_task.abort_handle(),
    };
    {
        let mut slot = engine_slot().lock().unwrap_or_else(|e| e.into_inner());
        *slot = Some(inner);
    }
    log_line(&format!("seed ready magnet={magnet} bt_port={bt_port} http={http_addr}"));
    Ok((magnet, bt_port))
}

#[cfg(target_os = "android")]
mod jni_bridge_pw {
    use super::*;
    use jni::objects::{JClass, JObject, JString};
    use jni::sys::{jint, jlong, jstring};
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
            Outcome::Ok(v) => {
                crate::log_line(&format!("jni pw nativeInit platform verifier rc={v}"));
                v
            }
            _ => {
                crate::log_line("jni pw nativeInit platform verifier FAILED");
                -1
            }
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
        upload_bps: jint,
        season: jint,
        episode: jint,
        cancel_gen: jlong,
        title: JString<'local>,
        year: JString<'local>,
        start_ms: jlong,
        duration_ms: jlong,
    ) -> jstring {
        let extracted = unowned.with_env(|env| -> Result<(String, String, String, String, String, String), jni::errors::Error> {
            Ok((
                magnet.to_string(),
                cache_dir.to_string(),
                log_path.to_string(),
                peer.to_string(),
                title.to_string(),
                year.to_string(),
            ))
        });
        let (magnet_s, cache_s, log_s, peer_s, title_s, year_s) = match extracted.into_outcome() {
            Outcome::Ok(v) => v,
            _ => return std::ptr::null_mut(),
        };
        crate::log_line(&format!("jni pw start magnet={magnet_s} cache={cache_s}"));
        let log_p = if log_s.is_empty() { None } else { Some(PathBuf::from(log_s)) };
        let result = std::panic::catch_unwind(|| {
            crate::start_engine_race_sync(
                &magnet_s,
                Path::new(&cache_s),
                log_p,
                crate::StartOpts {
                    overwrite: true,
                    initial_peer: if peer_s.is_empty() { None } else { Some(peer_s.clone()) },
                    download_bps: if download_bps > 0 { Some(download_bps as u32) } else { None },
                    upload_bps: if upload_bps > 0 { Some(upload_bps as u32) } else { None },
                    season: season.max(0) as u32,
                    episode: episode.max(0) as u32,
                    title: title_s,
                    year: year_s,
                    start_ms: start_ms.max(0) as u64,
                    duration_ms: duration_ms.max(0) as u64,
                    cancel_gen: Some(cancel_gen.max(0) as u64),
                    ..Default::default()
                },
            )
        });
        let out = match result {
            Ok(Ok((url, winner))) => match winner {
                Some(w) => format!("{url}\n{w}"),
                None => url,
            },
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

    #[no_mangle]
    pub extern "system" fn Java_dev_phantomwatch_provider_TorrentEngine_nativeCancel<'local>(
        mut _unowned: EnvUnowned<'local>,
        _class: JClass<'local>,
    ) -> jint {
        crate::signal_stop();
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
        evict_old_cache(&root, &keep, CACHE_CAP_BYTES - 1000);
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
        // selected movie at root: root subs kept, Subs/ subfolder kept
        assert_eq!(sub_file_ids_for(&names, 0), vec![1, 2, 5]);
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
        // bare numbering must not cross seasons
        assert!(!file_episode_matches("Show - 05.mkv", 2, 5));
        assert!(file_episode_matches("Season 2/Show - 05.mkv", 2, 5));
        assert!(!file_episode_matches("Season 1/Show - 05.mkv", 2, 5));
        assert!(file_episode_matches("2nd Season/Show - 05.mkv", 2, 5));
        assert!(file_episode_matches("S02/Show - 05.mkv", 2, 5));
        assert!(!file_episode_matches("Show E05.mkv", 2, 5));
        assert_eq!(season_marker("Season 2/Show - 05.mkv"), Some(2));
        assert_eq!(season_marker("Show.S02E03.mkv"), None);
        assert_eq!(season_marker("Show Season - 05.mkv"), None);
        assert!(file_episode_matches("Show 2nd Season - 05.mkv", 2, 5));
        // season numbers in folders and filenames are not episode numbers
        assert!(!file_episode_matches("Season 2/Show - 05.mkv", 2, 2));
        assert!(!file_episode_matches("Show Season 2 - 05.mkv", 2, 2));
        assert!(file_episode_matches("Show Season 2 - 05.mkv", 2, 5));
        assert!(file_episode_matches("Show Season 2 05.mkv", 2, 5));
        assert!(!file_episode_matches("Show Season 2 05.mkv", 2, 2));
        assert!(file_episode_matches("Show Season 2 Episode 5.mkv", 2, 5));
        assert!(file_episode_matches("Show Season 2 Ep. 5.mkv", 2, 5));
        assert!(!file_episode_matches("Show Season 2 Ep. 5.mkv", 2, 2));
        assert_eq!(episode_of_file("Show Season 2 - 05.mkv"), Some((None, 5)));
        assert_eq!(episode_of_file("Show Season - 05.mkv"), Some((None, 5)));
    }

    #[test]
    fn date_and_decimal_numbers_are_not_episodes() {
        let dated = "(2026-08-01) [926] - Great Laughs, The Obtaining Bag.mkv";
        assert!(!file_episode_matches(dated, 1, 1));
        assert!(file_episode_matches(dated, 1, 926));
        assert_eq!(episode_of_file("Doraemon (1979) - 1396.ass"), Some((None, 1396)));
        assert!(!file_episode_matches("Show.2026.1080p.AAC5.1.x264.mkv", 1, 1));
    }

    #[test]
    fn unnumbered_sub_for_other_episode_is_not_attached() {
        let names = vec![
            "Doraemon (1979) - Early English With Doraemon - 1 [a-classic].avi".to_string(),
            "Doraemon (1979) - 1396.ass".to_string(),
            "Doraemon (1979) - 1026 - English subtitles [HINDI AUDIO].srt".to_string(),
            "Doraemon.en.srt".to_string(),
        ];
        assert_eq!(sub_file_ids_for(&names, 0), vec![3]);
        let pack = vec![
            "Doraemon (1979) - 001.mkv".to_string(),
            "Doraemon (1979) - 002.mkv".to_string(),
            "Gian's in love - English subtitles [HINDI AUDIO].srt".to_string(),
            "Doraemon (1979) - 001.en.srt".to_string(),
        ];
        assert_eq!(sub_file_ids_for(&pack, 0), vec![3]);
    }

    #[test]
    fn pick_file_refuses_wrong_episode_in_pack() {
        let names = vec![
            "Show.S01E01.1080p.mkv".to_string(),
            "Show.S01E02.1080p.mkv".to_string(),
        ];
        let lens = vec![900, 800];
        assert_eq!(pick_file(&names, &lens, 1, 2, None), Ok(1));
        assert!(pick_file(&names, &lens, 1, 9, None).is_err());
        assert!(pick_file(&names, &lens, 2, 1, None).is_err());
        // lone file claiming another season or episode is not answer
        assert!(pick_file(&names[..1], &lens[..1], 3, 7, None).is_err());
        assert_eq!(pick_file(&names[..1], &lens[..1], 1, 1, None), Ok(0));
        assert!(pick_file(&names[..1], &lens[..1], 2, 1, None).is_err());
        let unnumbered = vec!["Show.1080p.mkv".to_string()];
        assert_eq!(pick_file(&unnumbered, &lens[..1], 3, 7, None), Ok(0));
        let bare_wrong = vec!["Season 1/Show - 05.mkv".to_string()];
        assert!(pick_file(&bare_wrong, &lens[..1], 2, 6, None).is_err());
        assert!(pick_file(&bare_wrong, &lens[..1], 1, 6, None).is_err());
        assert_eq!(pick_file(&bare_wrong, &lens[..1], 1, 5, None), Ok(0));
        let same_season = vec![
            "Season 2/Show - 05.mkv".to_string(),
            "Season 2/Show - 06.mkv".to_string(),
        ];
        let same_lens = vec![900, 800];
        assert_eq!(pick_file(&same_season, &same_lens, 2, 6, None), Ok(1));
        assert!(pick_file(&same_season, &same_lens, 2, 2, None).is_err());
        let filename_season = vec!["Show Season 2 - 06.mkv".to_string()];
        assert!(pick_file(&filename_season, &lens[..1], 2, 5, None).is_err());
        // explicit index wins for host tests
        assert_eq!(pick_file(&names, &lens, 1, 9, Some(0)), Ok(0));
    }

    #[test]
    fn movie_pack_requires_requested_title_and_year() {
        let names = vec![
            "Marvel Collection/23 Avengers Endgame 2019 GOPI SAHI.mkv".to_string(),
            "Phase 3/Avengers Endgame (2019) 1080p BluRay x264.mkv".to_string(),
            "Phase 3/Avengers Infinity War (2018) 1080p BluRay x264.mkv".to_string(),
        ];
        let lens = vec![900, 8018, 6000];
        assert_eq!(
            pick_file_titled(&names, &lens, 0, 0, None, "Avengers: Infinity War", "2018"),
            Ok(2)
        );
        assert!(pick_file_titled(&names[..2], &lens[..2], 0, 0, None, "Avengers: Infinity War", "2018").is_err());
        assert_eq!(
            pick_file_titled(&names[2..], &lens[2..], 0, 0, None, "Some Other Release", "2020"),
            Ok(0)
        );
    }

    #[test]
    fn pick_file_movie_skips_extras() {
        let names = vec![
            "Movie.trailer.mkv".to_string(),
            "Movie.sample.mkv".to_string(),
            "Movie.2024.1080p.mkv".to_string(),
        ];
        let lens = vec![5000, 4000, 1000];
        assert_eq!(pick_file(&names, &lens, 0, 0, None), Ok(2));
    }

    #[test]
    fn pack_subs_scoped_to_selected_episode() {
        let names = vec![
            "Season 2/Show - 05.mkv".to_string(),
            "Season 2/Show - 05.en.srt".to_string(),
            "Season 2/Show - 06.en.srt".to_string(),
            "Season 2/Subs/notes.ass".to_string(),
            "Season 2/Subs/Show - 06.ass".to_string(),
            "Season 1/Show - 05.en.srt".to_string(),
        ];
        assert_eq!(sub_file_ids_for(&names, 0), vec![1, 3]);
        let names2 = vec![
            "Show.S02E05.mkv".to_string(),
            "Show.S02E05.en.srt".to_string(),
            "Show.S02E06.en.srt".to_string(),
            "Show.S01E05.en.srt".to_string(),
            "plain.srt".to_string(),
        ];
        assert_eq!(sub_file_ids_for(&names2, 0), vec![1, 4]);
        let names3 = vec![
            "Show Season 2 - 05.mkv".to_string(),
            "Show Season 2 - 05.en.srt".to_string(),
            "Show Season 2 - 06.en.srt".to_string(),
        ];
        assert_eq!(sub_file_ids_for(&names3, 0), vec![1]);
    }

    #[test]
    fn bare_numbered_selection_ignores_other_season_subs() {
        let names = vec![
            "Season 2/Show - 05.mkv".to_string(),
            "Show.S02E05.en.srt".to_string(),
            "Show.S01E05.en.srt".to_string(),
        ];
        assert_eq!(sub_file_ids_for(&names, 0), vec![1]);
    }

    #[test]
    fn range_parsing() {
        assert_eq!(parse_range("bytes=0-99", 1000), Ok((0, 99)));
        assert_eq!(parse_range("bytes=500-", 1000), Ok((500, 999)));
        assert_eq!(parse_range("bytes=-100", 1000), Ok((900, 999)));
        assert_eq!(parse_range("bytes=-99999", 1000), Ok((0, 999)));
        assert_eq!(parse_range("bytes=0-99999", 1000), Ok((0, 999)));
        assert!(parse_range("bytes=1000-", 1000).is_err());
        assert!(parse_range("bytes=10-5", 1000).is_err());
        assert!(parse_range("bytes=-0", 1000).is_err());
        assert!(parse_range("items=0-1", 1000).is_err());
        assert!(parse_range("bytes=abc-def", 1000).is_err());
    }

    #[test]
    fn token_path_auth() {
        assert_eq!(
            authorized_path("/s/abc123/stream.mkv", "abc123"),
            Some("stream.mkv")
        );
        assert_eq!(authorized_path("/s/abc123/subs/0.srt", "abc123"), Some("subs/0.srt"));
        assert_eq!(authorized_path("/s/abc123/status", "abc123"), Some("status"));
        assert_eq!(authorized_path("/stream.mkv", "abc123"), None);
        assert_eq!(authorized_path("/s/other/stream.mkv", "abc123"), None);
        assert_eq!(authorized_path("/s/abc1234/stream.mkv", "abc123"), None);
        assert_eq!(authorized_path("/s/abc123/stream.mkv", ""), None);
    }

    #[test]
    fn state_index_outlives_session_json() {
        let dir = std::env::temp_dir().join(format!("spike-index-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        remember_state_entry(&dir, "aa", "old.mkv");
        remember_state_entry(&dir, "bb", "new.mkv");
        remember_state_entry(&dir, "aa", "old.mkv");
        let mut index = read_state_index(&dir);
        index.sort();
        assert_eq!(
            index,
            vec![("aa".to_string(), "old.mkv".to_string()), ("bb".to_string(), "new.mkv".to_string())]
        );
        // next session deletes session.json, index must still prune
        assert!(!dir.join("session.json").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn prune_removes_evicted_single_file_state() {
        let dir = std::env::temp_dir().join(format!("spike-prune-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        remember_state_entry(&dir, "old", "movie.mkv");
        remember_state_entry(&dir, "live", "keepme.mkv");
        std::fs::write(dir.join("old.bitv"), b"x").unwrap();
        std::fs::write(dir.join("old.torrent"), b"x").unwrap();
        std::fs::write(dir.join("live.bitv"), b"x").unwrap();
        prune_state_files(&dir, &read_state_index(&dir), &["movie.mkv".to_string()], &[]);
        assert!(!dir.join("old.bitv").exists());
        assert!(!dir.join("old.torrent").exists());
        assert!(dir.join("live.bitv").exists());
        assert_eq!(read_state_index(&dir), vec![("live".to_string(), "keepme.mkv".to_string())]);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn evict_uses_latest_mtime_inside_entry() {
        let root = std::env::temp_dir().join(format!("spike-mtime-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        std::fs::create_dir_all(root.join("longwrite")).unwrap();
        std::fs::create_dir_all(root.join("stale")).unwrap();
        std::fs::write(root.join("longwrite/a.bin"), vec![0u8; 4000]).unwrap();
        std::fs::write(root.join("stale/b.bin"), vec![0u8; 4000]).unwrap();
        // longwrite dir mtime is old, newest file inside is freshest thing here
        std::thread::sleep(std::time::Duration::from_millis(20));
        std::fs::write(root.join("longwrite/a.bin"), vec![0u8; 4000]).unwrap();
        let keep: HashSet<String> = HashSet::new();
        let removed = evict_old_cache_capped(&root, &keep, 0, 5000);
        assert!(removed.contains(&"stale".to_string()));
        assert!(root.join("longwrite/a.bin").exists());
        std::thread::sleep(std::time::Duration::from_millis(20));
        std::fs::create_dir_all(root.join("newer")).unwrap();
        std::fs::write(root.join("newer/b.bin"), vec![0u8; 4000]).unwrap();
        let removed = evict_old_cache_capped(&root, &keep, 9000, 5000);
        assert_eq!(removed.len(), 1);
        assert!(dir_usage(&root) <= 5000);
        let _ = std::fs::remove_dir_all(&root);
    }

    #[test]
    fn race_output_reuses_only_cached_dirs() {
        let root = std::env::temp_dir().join(format!("spike-race-output-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        std::fs::create_dir_all(root.join("cached/season")).unwrap();
        std::fs::write(root.join("file-cache"), b"x").unwrap();
        let dir_index = vec![("h1".to_string(), "cached".to_string())];
        let (out, cleanup) = race_output(&root, &dir_index, "h1");
        assert_eq!(out, root.join("cached"));
        assert!(cleanup.is_none());
        let file_index = vec![("h2".to_string(), "file-cache".to_string())];
        let (out, cleanup) = race_output(&root, &file_index, "h2");
        assert_eq!(out, root.join("race-h2"));
        assert_eq!(cleanup, Some(root.join("race-h2")));
        let (out, cleanup) = race_output(&root, &[], "h3");
        assert_eq!(out, root.join("race-h3"));
        assert_eq!(cleanup, Some(root.join("race-h3")));
        std::fs::create_dir_all(root.join("normal")).unwrap();
        let mixed = vec![("h1".to_string(), "cached".to_string()), ("h4".to_string(), "normal".to_string())];
        assert_eq!(cached_race_folder(&root, &mixed, "h4"), None);
        let race_index = vec![("h5".to_string(), "race-h5".to_string())];
        std::fs::create_dir_all(root.join("race-h5")).unwrap();
        assert_eq!(cached_race_folder(&root, &race_index, "h5"), Some(root.join("race-h5")));
        let _ = std::fs::remove_dir_all(&root);
    }
}
