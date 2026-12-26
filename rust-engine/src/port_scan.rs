use crate::dns;
use serde::{Deserialize, Serialize};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
use tokio::time::timeout;

#[derive(Debug, Clone, Deserialize)]
pub struct PortScanConfig {
    pub target: String,
    pub ports: Vec<u16>,
    pub concurrency: usize,
    pub timeout_ms: u64,
    pub grab_banner: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct PortResult {
    pub port: u16,
    pub open: bool,
    pub service: String,
    pub banner: String,
    pub latency_ms: u64,
    pub ip: String,
}

fn service_name(port: u16) -> &'static str {
    match port {
        21 => "FTP",
        22 => "SSH",
        23 => "Telnet",
        25 => "SMTP",
        53 => "DNS",
        80 => "HTTP",
        110 => "POP3",
        143 => "IMAP",
        443 => "HTTPS",
        465 => "SMTPS",
        587 => "Submission",
        993 => "IMAPS",
        995 => "POP3S",
        1080 => "SOCKS",
        1194 => "OpenVPN",
        2052 => "CF-HTTP",
        2053 => "CF-HTTPS",
        2082 => "CF-HTTP",
        2083 => "CF-HTTPS",
        2086 => "CF-HTTP",
        2087 => "CF-HTTPS",
        2095 => "CF-HTTP",
        2096 => "CF-HTTPS",
        3128 => "Squid/Proxy",
        3306 => "MySQL",
        3389 => "RDP",
        5432 => "PostgreSQL",
        6379 => "Redis",
        8000 => "HTTP-Alt",
        8080 => "HTTP-Proxy",
        8443 => "HTTPS-Alt",
        8880 => "CF-HTTP",
        8888 => "HTTP-Alt",
        9000 => "HTTP/FastCGI",
        9443 => "HTTPS-Alt",
        _ => "TCP",
    }
}

pub async fn run_port_scan<FResult, FProgress>(
    cfg: PortScanConfig,
    cancel: Arc<AtomicBool>,
    mut on_result: FResult,
    mut on_progress: FProgress,
) where
    FResult: FnMut(&PortResult) + Send,
    FProgress: FnMut(usize, usize, usize, f64) + Send,
{
    let total = cfg.ports.len();
    if total == 0 {
        on_progress(0, 0, 0, 0.0);
        return;
    }

    let Some(ip) = dns::resolve_ip(cfg.target.trim(), cfg.timeout_ms.max(2000)).await else {
        on_progress(0, total, 0, 0.0);
        return;
    };
    let ip_str = ip.to_string();

    let dur = Duration::from_millis(cfg.timeout_ms.clamp(300, 10000));
    let sem = Arc::new(Semaphore::new(cfg.concurrency.clamp(1, 500)));
    let done = Arc::new(AtomicUsize::new(0));
    let open_count = Arc::new(AtomicUsize::new(0));
    let start = Instant::now();
    let grab = cfg.grab_banner;
    let target_host = cfg.target.trim().to_string();

    let mut set = JoinSet::new();
    let mut last_progress = Instant::now();

    for port in cfg.ports {
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        let permit = match sem.clone().acquire_owned().await {
            Ok(p) => p,
            Err(_) => break,
        };
        let ip_s = ip_str.clone();
        let host_s = target_host.clone();
        let c_cancel = cancel.clone();
        set.spawn(async move {
            let _permit = permit;
            if c_cancel.load(Ordering::Relaxed) {
                return None;
            }
            let addr = SocketAddr::new(ip, port);
            let t0 = Instant::now();
            match timeout(dur, TcpStream::connect(addr)).await {
                Ok(Ok(mut stream)) => {
                    let lat = t0.elapsed().as_millis() as u64;
                    let mut banner = String::new();
                    if grab {
                        let _ = stream.set_nodelay(true);
                        let mut buf = [0u8; 256];
                        if let Ok(Ok(n)) =
                            timeout(Duration::from_millis(450), stream.read(&mut buf)).await
                        {
                            if n > 0 {
                                banner = String::from_utf8_lossy(&buf[..n])
                                    .lines()
                                    .next()
                                    .unwrap_or("")
                                    .trim()
                                    .chars()
                                    .take(80)
                                    .collect();
                            }
                        } else if matches!(port, 80 | 8080 | 8000 | 8880 | 8888 | 2052 | 2082 | 2086 | 2095 | 3128) {
                            let req = format!("HEAD / HTTP/1.0\r\nHost: {host_s}\r\n\r\n");
                            let _ = stream.write_all(req.as_bytes()).await;
                            if let Ok(Ok(n)) =
                                timeout(Duration::from_millis(600), stream.read(&mut buf)).await
                            {
                                if n > 0 {
                                    banner = String::from_utf8_lossy(&buf[..n])
                                        .lines()
                                        .next()
                                        .unwrap_or("")
                                        .trim()
                                        .chars()
                                        .take(80)
                                        .collect();
                                }
                            }
                        }
                    }
                    Some(PortResult {
                        port,
                        open: true,
                        service: service_name(port).to_string(),
                        banner,
                        latency_ms: lat,
                        ip: ip_s,
                    })
                }
                _ => Some(PortResult {
                    port,
                    open: false,
                    service: service_name(port).to_string(),
                    banner: String::new(),
                    latency_ms: t0.elapsed().as_millis() as u64,
                    ip: ip_s,
                }),
            }
        });

        while let Some(joined) = set.try_join_next() {
            if let Ok(Some(res)) = joined {
                let d = done.fetch_add(1, Ordering::Relaxed) + 1;
                if res.open {
                    open_count.fetch_add(1, Ordering::Relaxed);
                    on_result(&res);
                }
                if last_progress.elapsed() >= Duration::from_millis(120) || d == total {
                    let secs = start.elapsed().as_secs_f64().max(0.001);
                    on_progress(d, total, open_count.load(Ordering::Relaxed), d as f64 / secs);
                    last_progress = Instant::now();
                }
            }
        }
    }

    while let Some(joined) = set.join_next().await {
        if let Ok(Some(res)) = joined {
            let d = done.fetch_add(1, Ordering::Relaxed) + 1;
            if res.open {
                open_count.fetch_add(1, Ordering::Relaxed);
                on_result(&res);
            }
            if last_progress.elapsed() >= Duration::from_millis(100) || d == total {
                let secs = start.elapsed().as_secs_f64().max(0.001);
                on_progress(d, total, open_count.load(Ordering::Relaxed), d as f64 / secs);
                last_progress = Instant::now();
            }
        }
    }

    let final_d = done.load(Ordering::Relaxed);
    let final_o = open_count.load(Ordering::Relaxed);
    let secs = start.elapsed().as_secs_f64().max(0.001);
    on_progress(final_d, total, final_o, final_d as f64 / secs);
}
