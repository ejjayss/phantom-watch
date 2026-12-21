use std::path::PathBuf;
use torrent_spike::{log_line, seed_engine_sync, start_engine_sync, status_string_sync, stop_engine_sync, StartOpts};

fn arg(name: &str) -> Option<String> {
    let mut it = std::env::args().skip(1);
    while let Some(a) = it.next() {
        if a == name {
            return it.next();
        }
        if let Some(v) = a.strip_prefix(&format!("{name}=")) {
            return Some(v.to_string());
        }
    }
    None
}
fn has(name: &str) -> bool {
    std::env::args().any(|a| a == name)
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.len() < 2 || args.contains(&"--help".to_string()) {
        eprintln!(
            "usage:\n  spike-host stream <magnet|.torrent> --cache DIR [--file-index N] [--bt-port N] [--peer ip:port] [--no-dht] [--overwrite]\n    (stream mode stops cleanly on a \"stop\" line on stdin)\n  spike-host seed <file> --cache DIR --out-torrent FILE --bt-port N\n  spike-host status (reads? no - status is via http /status while running)\nEnv: SPIKE_PORT_HTTP ignored (ephemeral), RUST_LOG unused"
        );
        // still allow: first positional is mode
    }
    let mode = args.get(1).cloned().unwrap_or_default();
    let cache = arg("--cache").unwrap_or_else(|| "cache".into());
    let log_path = arg("--log").map(PathBuf::from);

    match mode.as_str() {
        "seed" => {
            let file = args.get(2).cloned().expect("seed <file>");
            let out_torrent = arg("--out-torrent").expect("--out-torrent FILE");
            let bt_port: u16 = arg("--bt-port").and_then(|v| v.parse().ok()).unwrap_or(6881);
            let piece: Option<u32> = arg("--piece-length").and_then(|v| v.parse().ok());
            torrent_spike::init_logging(log_path);
            let (magnet, port) = seed_engine_sync(
                &PathBuf::from(&file),
                &PathBuf::from(&cache),
                &PathBuf::from(&out_torrent),
                bt_port,
                piece,
            )
            .expect("seed failed");
            println!("MAGNET {magnet}");
            println!("SEED_BT_PORT {port}");
            println!("TORRENT {out_torrent}");
            println!("READY seed serving, ctrl-c to stop");
            loop {
                std::thread::sleep(std::time::Duration::from_secs(3600));
            }
        }
        "stream" => {
            let input = args.get(2).cloned().expect("stream <magnet|.torrent>");
            let opts = StartOpts {
                bt_listen_port: arg("--bt-port").and_then(|v| v.parse().ok()),
                initial_peer: arg("--peer"),
                file_index: arg("--file-index").and_then(|v| v.parse().ok()),
                disable_dht: has("--no-dht"),
                overwrite: has("--overwrite"),
                disable_utp: has("--tcp-only"),
                start_ms: arg("--start-ms").and_then(|v| v.parse().ok()).unwrap_or(0),
                duration_ms: arg("--duration-ms").and_then(|v| v.parse().ok()).unwrap_or(0),
                download_bps: arg("--download-bps").and_then(|v| v.parse().ok()),
                upload_bps: arg("--upload-bps").and_then(|v| v.parse().ok()),
                season: arg("--season").and_then(|v| v.parse().ok()).unwrap_or(0),
                episode: arg("--episode").and_then(|v| v.parse().ok()).unwrap_or(0),
                token: arg("--token").unwrap_or_default(),
                ..Default::default()
            };
            match start_engine_sync(&input, &PathBuf::from(&cache), log_path, opts) {
                Ok(url) => {
                    println!("URL {url}");
                    println!("READY http://127.0.0.1/stream  status at /status");
                    println!("STATUS {}", status_string_sync());
                    // "stop" on stdin shuts down cleanly, cached bitfield flushed before process goes away
                    std::thread::spawn(|| {
                        use std::io::BufRead;
                        let mut line = String::new();
                        let mut stdin = std::io::stdin();
                        while stdin.read_line(&mut line).unwrap_or(0) > 0 {
                            if line.trim() == "stop" {
                                stop_engine_sync();
                                println!("STOPPED");
                                std::process::exit(0);
                            }
                            line.clear();
                        }
                    });
                    loop {
                        std::thread::sleep(std::time::Duration::from_secs(3600));
                    }
                }
                Err(e) => {
                    eprintln!("ERROR {e:#}");
                    log_line(&format!("fatal {e:#}"));
                    std::process::exit(1);
                }
            }
        }
        _ => {
            stop_engine_sync();
            eprintln!("unknown mode {mode:?} (expected seed|stream)");
            std::process::exit(2);
        }
    }
}
