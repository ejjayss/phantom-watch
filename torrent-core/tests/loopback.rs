use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::mpsc::{Receiver, channel};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

struct ChildGuard(Child);

impl Drop for ChildGuard {
    fn drop(&mut self) {
        let _ = self.0.kill();
        let _ = self.0.wait();
    }
}

fn free_port() -> u16 {
    TcpListener::bind("127.0.0.1:0")
        .unwrap()
        .local_addr()
        .unwrap()
        .port()
}

fn line_reader(child: &mut Child) -> Receiver<String> {
    let mut out = child.stdout.take().expect("child stdout");
    let (tx, rx) = channel();
    std::thread::spawn(move || {
        let mut reader = BufReader::new(&mut out);
        let mut line = String::new();
        loop {
            line.clear();
            match reader.read_line(&mut line) {
                Ok(0) | Err(_) => break,
                Ok(_) => {
                    if tx.send(line.clone()).is_err() {
                        break;
                    }
                }
            }
        }
    });
    rx
}

fn wait_line(rx: &Receiver<String>, needle: &str, timeout: Duration) -> String {
    let deadline = Instant::now() + timeout;
    let mut seen = Vec::new();
    loop {
        let remain = deadline.saturating_duration_since(Instant::now());
        assert!(!remain.is_zero(), "timed out waiting for {needle:?}; saw {seen:?}");
        match rx.recv_timeout(remain) {
            Ok(line) => {
                if line.contains(needle) {
                    return line.trim().to_string();
                }
                seen.push(line.trim().to_string());
            }
            Err(e) => panic!("waiting for {needle:?} failed ({e}); saw {seen:?}"),
        }
    }
}

fn http(port: u16, path: &str, method: &str, range: Option<&str>) -> (u16, String, Vec<u8>) {
    let mut s = TcpStream::connect(("127.0.0.1", port)).expect("connect");
    s.set_read_timeout(Some(Duration::from_secs(30))).unwrap();
    let mut req = format!("{method} {path} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n");
    if let Some(r) = range {
        req.push_str(&format!("Range: {r}\r\n"));
    }
    req.push_str("\r\n");
    s.write_all(req.as_bytes()).unwrap();
    let mut raw = Vec::new();
    s.read_to_end(&mut raw).expect("read response");
    let split = raw
        .windows(4)
        .position(|w| w == b"\r\n\r\n")
        .expect("header/body split");
    let head = String::from_utf8_lossy(&raw[..split]).to_string();
    let status: u16 = head
        .split_whitespace()
        .nth(1)
        .and_then(|c| c.parse().ok())
        .expect("status code");
    (status, head, raw[split + 4..].to_vec())
}

fn url_parts(url: &str) -> (u16, String) {
    let rest = url.strip_prefix("http://127.0.0.1:").expect("loopback url");
    let (port, path) = rest.split_once('/').expect("url path");
    (port.parse().expect("port"), format!("/{path}"))
}

fn temp_root(tag: &str) -> PathBuf {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let root = std::env::temp_dir().join(format!("spike-{tag}-{}-{nanos}", std::process::id()));
    std::fs::create_dir_all(&root).unwrap();
    root
}

#[test]
fn loopback_seed_stream_and_cached_replay() {
    let root = temp_root("loopback");
    let seed_file = root.join("movie.bin");
    let content: Vec<u8> = (0..3 * 1024 * 1024).map(|i| (i % 251) as u8).collect();
    std::fs::write(&seed_file, &content).unwrap();
    let seed_dir = root.join("seed-cache");
    let client_cache = root.join("client-cache");
    let torrent_out = root.join("movie.torrent");
    let bt_port = free_port();

    let mut seed = ChildGuard(
        Command::new(env!("CARGO_BIN_EXE_spike-host"))
            .args([
                "seed",
                seed_file.to_str().unwrap(),
                "--cache",
                seed_dir.to_str().unwrap(),
                "--out-torrent",
                torrent_out.to_str().unwrap(),
                "--bt-port",
                &bt_port.to_string(),
            ])
            .stdout(Stdio::piped())
            .spawn()
            .expect("spawn seed"),
    );
    let seed_rx = line_reader(&mut seed.0);
    let ready = wait_line(&seed_rx, "MAGNET ", Duration::from_secs(60));
    let magnet = ready
        .split_whitespace()
        .nth(1)
        .expect("magnet value")
        .to_string();

    let spawn_stream = |input: &str, cache: &Path| {
        let mut child = ChildGuard(
            Command::new(env!("CARGO_BIN_EXE_spike-host"))
                .args([
                    "stream",
                    input,
                    "--cache",
                    cache.to_str().unwrap(),
                    "--no-dht",
                    "--peer",
                    &format!("127.0.0.1:{bt_port}"),
                    "--overwrite",
                    "--token",
                    "testtoken123",
                ])
                .stdin(Stdio::piped())
                .stdout(Stdio::piped())
                .spawn()
                .expect("spawn stream"),
        );
        let rx = line_reader(&mut child.0);
        let line = wait_line(&rx, "URL ", Duration::from_secs(60));
        let url = line
            .split_whitespace()
            .nth(1)
            .expect("stream url")
            .to_string();
        (child, url, rx)
    };

    let (mut stream1, url, rx1) = spawn_stream(&magnet, &client_cache);
    let (port, path) = url_parts(&url);
    assert!(path.contains("/s/testtoken123/"), "token in url: {path}");

    // no token, wrong token: refused before any file logic
    let (code, _, _) = http(port, path.trim_start_matches("/s/testtoken123"), "GET", None);
    assert_eq!(code, 404);
    let wrong = path.replace("testtoken123", "wrongtoken99");
    let (code, _, _) = http(port, &wrong, "GET", None);
    assert_eq!(code, 404);

    let (code, head, body) = http(port, &path, "GET", None);
    assert_eq!(code, 200, "{head}");
    assert_eq!(body, content);

    let (code, head, body) = http(port, &path, "GET", Some("bytes=100-199"));
    assert_eq!(code, 206, "{head}");
    assert!(head.to_lowercase().contains("content-range: bytes 100-199/"), "{head}");
    assert_eq!(body, content[100..200]);

    let (code, _, body) = http(port, &path, "GET", Some("bytes=-500"));
    assert_eq!(code, 206);
    assert_eq!(body, &content[content.len() - 500..]);

    let (code, _, _) = http(port, &path, "GET", Some("bytes=999999999-"));
    assert_eq!(code, 416);

    let (code, head, body) = http(port, &path, "HEAD", Some("bytes=0-99"));
    assert_eq!(code, 206, "{head}");
    assert!(head.to_lowercase().contains("content-length: 100"), "{head}");
    assert!(body.is_empty());

    let (code, _, body) = http(port, "/s/testtoken123/status", "GET", None);
    assert_eq!(code, 200);
    let text = String::from_utf8_lossy(&body);
    assert!(text.contains(&format!("\"file_len\":{}", content.len())), "{text}");
    assert!(text.contains("\"file_have_bytes\""), "{text}");

    // graceful stop flushes cached bitfield, SIGKILL would not
    stream1.0.stdin.take().expect("stdin").write_all(b"stop\n").unwrap();
    wait_line(&rx1, "STOPPED", Duration::from_secs(60));
    stream1.0.wait().unwrap();

    // fastresume state survived first session
    let state_dir = client_cache.join(".rqbit-state");
    let has_bitv = std::fs::read_dir(&state_dir)
        .map(|rd| rd.flatten().any(|e| e.path().extension().is_some_and(|x| x == "bitv")))
        .unwrap_or(false);
    assert!(has_bitv, "bitv in {}", state_dir.display());

    // seed dies first: replay that fetches again instead of reusing
    // cache has no peer left and cannot serve bytes
    let _ = seed.0.kill();
    let _ = seed.0.wait();

    // replay from local .torrent: metadata on disk, only pieces
    // can come from cache (seed gone, fetch again stalls)
    let (mut stream2, url2, _rx2) = spawn_stream(torrent_out.to_str().unwrap(), &client_cache);
    let (port2, path2) = url_parts(&url2);
    let (code, head, body) = http(port2, &path2, "GET", None);
    assert_eq!(code, 200, "{head}");
    assert_eq!(body, content);

    let _ = stream2.0.kill();
    let _ = stream2.0.wait();
    let _ = std::fs::remove_dir_all(&root);
}
