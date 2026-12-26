use crate::dns;
use crate::tls_common::{insecure_connector, make_server_name};
use serde::{Deserialize, Serialize};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::sync::{watch, Semaphore};
use tokio::task::JoinSet;
use tokio::time::timeout;
use x509_parser::extensions::GeneralName;
use x509_parser::parse_x509_certificate;

#[derive(Debug, Clone, Deserialize)]
pub struct ScanConfig {
    pub hosts: Vec<String>,
    pub mode: String, // DIRECT, DIRECT_NON_302, SNI, SSL_HTTP, WS_UPGRADE, CUSTOM_PAYLOAD
    pub method: String,
    pub ports: Vec<u16>,
    pub concurrency: usize,
    pub timeout_ms: u64,
    pub custom_sni: Option<String>,
    pub proxy_host: Option<String>,
    pub proxy_port: Option<u16>,
    pub custom_payload: Option<String>,
    pub user_agent: Option<String>,
    pub only_working: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct ScanResult {
    pub host: String,
    pub ip: String,
    pub port: u16,
    pub mode: String,
    pub working: bool,
    pub status_code: i32,
    pub status_text: String,
    pub server: String,
    pub location: String,
    pub content_length: String,
    pub tls_version: String,
    pub cert_cn: String,
    pub latency_ms: u64,
    pub note: String,
}

fn clean_host(raw: &str) -> String {
    let mut h = raw.trim();
    if let Some(rest) = h.strip_prefix("https://") {
        h = rest;
    } else if let Some(rest) = h.strip_prefix("http://") {
        h = rest;
    }
    if let Some((before_slash, _)) = h.split_once('/') {
        h = before_slash;
    }
    // Strip port unless IPv6 literal
    if !h.starts_with('[') {
        if let Some((host_only, _)) = h.rsplit_once(':') {
            if host_only.contains('.') || !host_only.contains(':') {
                h = host_only;
            }
        }
    }
    h.trim().to_string()
}

fn build_http_request(cfg: &ScanConfig, host: &str, mode: &str) -> String {
    let ua = cfg
        .user_agent
        .as_deref()
        .filter(|s| !s.trim().is_empty())
        .unwrap_or("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");
    let method = if cfg.method.trim().is_empty() {
        "HEAD"
    } else {
        cfg.method.trim()
    };

    if mode == "WS_UPGRADE" {
        return format!(
            "GET / HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\nUser-Agent: {ua}\r\n\r\n"
        );
    }

    if mode == "CUSTOM_PAYLOAD" {
        if let Some(tpl) = cfg.custom_payload.as_deref() {
            if !tpl.trim().is_empty() {
                let expanded = tpl
                    .replace("[host]", host)
                    .replace("[host_port]", host)
                    .replace("[method]", method)
                    .replace("[protocol]", "HTTP/1.1")
                    .replace("[ua]", ua)
                    .replace("[crlf]", "\r\n")
                    .replace("[cr]", "\r")
                    .replace("[lf]", "\n");
                return if expanded.ends_with("\r\n\r\n") {
                    expanded
                } else {
                    format!("{expanded}\r\n\r\n")
                };
            }
        }
    }

    format!(
        "{method} / HTTP/1.1\r\nHost: {host}\r\nUser-Agent: {ua}\r\nAccept: */*\r\nConnection: close\r\n\r\n"
    )
}

fn parse_http_headers(raw: &str) -> (i32, String, String, String, String) {
    let head = raw.split("\r\n\r\n").next().unwrap_or(raw);
    let mut lines = head.lines();
    let status_line = lines.next().unwrap_or("").trim();

    let mut status_code = 0i32;
    let mut status_text = String::new();
    if status_line.starts_with("HTTP/") {
        let mut parts = status_line.splitn(3, ' ');
        let _ver = parts.next();
        if let Some(code_str) = parts.next() {
            status_code = code_str.trim().parse::<i32>().unwrap_or(0);
        }
        if let Some(reason) = parts.next() {
            status_text = reason.trim().to_string();
        }
    } else if !status_line.is_empty() {
        status_text = status_line.chars().take(60).collect();
    }

    let mut server = String::new();
    let mut location = String::new();
    let mut content_length = String::new();
    for line in lines {
        if let Some((k, v)) = line.split_once(':') {
            let key = k.trim().to_ascii_lowercase();
            let val = v.trim();
            match key.as_str() {
                "server" if server.is_empty() => server = val.to_string(),
                "location" if location.is_empty() => location = val.to_string(),
                "content-length" if content_length.is_empty() => content_length = val.to_string(),
                _ => {}
            }
        }
    }
    (status_code, status_text, server, location, content_length)
}

fn extract_cert_cn(der: &[u8]) -> String {
    let Ok((_, cert)) = parse_x509_certificate(der) else {
        return String::new();
    };
    if let Some(cn) = cert.subject().iter_common_name().next() {
        if let Ok(s) = cn.as_str() {
            if !s.is_empty() {
                return s.to_string();
            }
        }
    }
    if let Ok(Some(san)) = cert.subject_alternative_name() {
        for gn in &san.value.general_names {
            if let GeneralName::DNSName(name) = gn {
                return (*name).to_string();
            }
        }
    }
    String::new()
}

fn is_tls_port(port: u16, mode: &str) -> bool {
    mode == "SNI" || mode == "SSL_HTTP" || port == 443 || port == 8443 || port == 2053 || port == 2083 || port == 2087 || port == 2096
}

async fn read_http_head<S: AsyncReadExt + Unpin>(stream: &mut S, dur: Duration) -> String {
    let mut buf = Vec::with_capacity(4096);
    let mut tmp = [0u8; 2048];
    let deadline = tokio::time::Instant::now() + dur;
    while buf.len() < 8192 {
        let rem = deadline.saturating_duration_since(tokio::time::Instant::now());
        if rem.is_zero() {
            break;
        }
        match timeout(rem, stream.read(&mut tmp)).await {
            Ok(Ok(0)) => break,
            Ok(Ok(n)) => {
                buf.extend_from_slice(&tmp[..n]);
                if buf.windows(4).any(|w| w == b"\r\n\r\n") {
                    break;
                }
            }
            _ => break,
        }
    }
    String::from_utf8_lossy(&buf).into_owned()
}

async fn scan_one(cfg: &ScanConfig, raw_host: &str, port: u16) -> ScanResult {
    let host = clean_host(raw_host);
    let mode = cfg.mode.to_ascii_uppercase();
    let dur = Duration::from_millis(cfg.timeout_ms.clamp(400, 15000));
    let start = Instant::now();

    let mut result = ScanResult {
        host: host.clone(),
        ip: String::new(),
        port,
        mode: mode.clone(),
        working: false,
        status_code: 0,
        status_text: String::new(),
        server: String::new(),
        location: String::new(),
        content_length: String::new(),
        tls_version: String::new(),
        cert_cn: String::new(),
        latency_ms: 0,
        note: String::new(),
    };

    if host.is_empty() {
        result.note = "Empty host".to_string();
        return result;
    }

    let connect_host = cfg
        .proxy_host
        .as_deref()
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .unwrap_or(&host);
    let connect_port = cfg.proxy_port.filter(|p| *p > 0).unwrap_or(port);

    let resolved_ip = match dns::resolve_ip(connect_host, cfg.timeout_ms.min(3000)).await {
        Some(ip) => ip,
        None => {
            result.latency_ms = start.elapsed().as_millis() as u64;
            result.note = "DNS failed".to_string();
            return result;
        }
    };
    result.ip = resolved_ip.to_string();
    let addr = SocketAddr::new(resolved_ip, connect_port);

    let tcp = match timeout(dur, TcpStream::connect(addr)).await {
        Ok(Ok(s)) => {
            let _ = s.set_nodelay(true);
            s
        }
        Ok(Err(e)) => {
            result.latency_ms = start.elapsed().as_millis() as u64;
            result.note = format!("TCP err: {}", short_err(&e.to_string()));
            return result;
        }
        Err(_) => {
            result.latency_ms = start.elapsed().as_millis() as u64;
            result.note = "TCP timeout".to_string();
            return result;
        }
    };

    let use_tls = is_tls_port(port, &mode);
    if use_tls {
        let sni_host = cfg
            .custom_sni
            .as_deref()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or(&host);
        let server_name = match make_server_name(sni_host) {
            Ok(sn) => sn,
            Err(e) => {
                result.latency_ms = start.elapsed().as_millis() as u64;
                result.note = e;
                return result;
            }
        };

        let mut tls_stream = match timeout(dur, insecure_connector().connect(server_name, tcp)).await
        {
            Ok(Ok(s)) => s,
            Ok(Err(e)) => {
                result.latency_ms = start.elapsed().as_millis() as u64;
                result.note = format!("TLS fail: {}", short_err(&e.to_string()));
                return result;
            }
            Err(_) => {
                result.latency_ms = start.elapsed().as_millis() as u64;
                result.note = "TLS timeout".to_string();
                return result;
            }
        };

        {
            let conn = tls_stream.get_ref().1;
            if let Some(ver) = conn.protocol_version() {
                result.tls_version = format!("{ver:?}");
            }
            if let Some(certs) = conn.peer_certificates() {
                if let Some(leaf) = certs.first() {
                    result.cert_cn = extract_cert_cn(leaf.as_ref());
                }
            }
        }

        if mode == "SNI" {
            result.working = true;
            result.status_code = 200;
            result.status_text = "TLS OK".to_string();
            result.latency_ms = start.elapsed().as_millis() as u64;
            result.note = if !result.cert_cn.is_empty() {
                format!("SNI OK ({})", result.cert_cn)
            } else {
                "SNI Handshake OK".to_string()
            };
            return result;
        }

        let req = build_http_request(cfg, &host, &mode);
        if timeout(dur, tls_stream.write_all(req.as_bytes())).await.is_ok() {
            let raw = read_http_head(&mut tls_stream, dur).await;
            let (code, text, server, location, cl) = parse_http_headers(&raw);
            result.status_code = code;
            result.status_text = text;
            result.server = server;
            result.location = location;
            result.content_length = cl;
        }
    } else {
        let mut tcp = tcp;
        let req = build_http_request(cfg, &host, &mode);
        if let Err(e) = timeout(dur, tcp.write_all(req.as_bytes())).await {
            result.latency_ms = start.elapsed().as_millis() as u64;
            result.note = format!("Write timeout: {e}");
            return result;
        }
        let raw = read_http_head(&mut tcp, dur).await;
        let (code, text, server, location, cl) = parse_http_headers(&raw);
        result.status_code = code;
        result.status_text = text;
        result.server = server;
        result.location = location;
        result.content_length = cl;
    }

    result.latency_ms = start.elapsed().as_millis() as u64;

    result.working = match mode.as_str() {
        "DIRECT_NON_302" => result.status_code > 0 && result.status_code != 302,
        "WS_UPGRADE" => result.status_code == 101 || (result.status_code > 0 && result.status_code < 400),
        _ => result.status_code > 0 && result.status_code < 500,
    };

    if result.note.is_empty() {
        result.note = if mode == "WS_UPGRADE" && result.status_code == 101 {
            "WebSocket 101!".to_string()
        } else if mode == "DIRECT_NON_302" && result.status_code == 302 {
            "Filtered (302)".to_string()
        } else if result.status_code > 0 {
            format!("HTTP {}", result.status_code)
        } else {
            "No HTTP response".to_string()
        };
    }

    result
}

fn short_err(s: &str) -> String {
    s.chars().take(48).collect()
}

pub async fn run_host_scan<FResult, FProgress>(
    cfg: ScanConfig,
    cancel: Arc<AtomicBool>,
    pause_rx: watch::Receiver<bool>,
    mut on_result: FResult,
    mut on_progress: FProgress,
) where
    FResult: FnMut(&ScanResult) + Send,
    FProgress: FnMut(usize, usize, usize, f64) + Send,
{
    let ports = if cfg.ports.is_empty() {
        vec![80, 443]
    } else {
        cfg.ports.clone()
    };

    let mut targets = Vec::with_capacity(cfg.hosts.len() * ports.len());
    for h in &cfg.hosts {
        let trimmed = h.trim();
        if trimmed.is_empty() {
            continue;
        }
        // Auto-expand CIDR entries inline
        if trimmed.contains('/') && trimmed.chars().next().map(|c| c.is_ascii_digit()).unwrap_or(false) {
            if let Ok(ips) = crate::cidr::expand_cidr(trimmed, 4096) {
                for ip in ips {
                    for &p in &ports {
                        targets.push((ip.clone(), p));
                    }
                }
                continue;
            }
        }
        for &p in &ports {
            targets.push((trimmed.to_string(), p));
        }
    }

    let total = targets.len();
    if total == 0 {
        on_progress(0, 0, 0, 0.0);
        return;
    }

    let concurrency = cfg.concurrency.clamp(1, 500);
    let sem = Arc::new(Semaphore::new(concurrency));
    let done = Arc::new(AtomicUsize::new(0));
    let working = Arc::new(AtomicUsize::new(0));
    let start = Instant::now();
    let cfg = Arc::new(cfg);

    let mut set = JoinSet::new();
    let mut last_progress = Instant::now();

    for (host, port) in targets {
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        // Wait while paused
        let mut prx = pause_rx.clone();
        while *prx.borrow() {
            if cancel.load(Ordering::Relaxed) {
                break;
            }
            if prx.changed().await.is_err() {
                break;
            }
        }
        if cancel.load(Ordering::Relaxed) {
            break;
        }

        let permit = match sem.clone().acquire_owned().await {
            Ok(p) => p,
            Err(_) => break,
        };
        let c_cfg = cfg.clone();
        let c_cancel = cancel.clone();
        set.spawn(async move {
            let _permit = permit;
            if c_cancel.load(Ordering::Relaxed) {
                return None;
            }
            Some(scan_one(&c_cfg, &host, port).await)
        });

        // Drain any finished tasks so UI streams live results at high speed!
        while let Some(joined) = set.try_join_next() {
            if let Ok(Some(res)) = joined {
                let d = done.fetch_add(1, Ordering::Relaxed) + 1;
                if res.working {
                    working.fetch_add(1, Ordering::Relaxed);
                }
                if !cfg.only_working || res.working {
                    on_result(&res);
                }
                if last_progress.elapsed() >= Duration::from_millis(120) || d == total {
                    let secs = start.elapsed().as_secs_f64().max(0.001);
                    on_progress(d, total, working.load(Ordering::Relaxed), d as f64 / secs);
                    last_progress = Instant::now();
                }
            }
        }
    }

    while let Some(joined) = set.join_next().await {
        if let Ok(Some(res)) = joined {
            let d = done.fetch_add(1, Ordering::Relaxed) + 1;
            if res.working {
                working.fetch_add(1, Ordering::Relaxed);
            }
            if !cfg.only_working || res.working {
                on_result(&res);
            }
            if last_progress.elapsed() >= Duration::from_millis(100) || d == total {
                let secs = start.elapsed().as_secs_f64().max(0.001);
                on_progress(d, total, working.load(Ordering::Relaxed), d as f64 / secs);
                last_progress = Instant::now();
            }
        }
    }

    let final_d = done.load(Ordering::Relaxed);
    let final_w = working.load(Ordering::Relaxed);
    let secs = start.elapsed().as_secs_f64().max(0.001);
    on_progress(final_d, total, final_w, final_d as f64 / secs);
}
