use crate::dns;
use crate::tls_common::{insecure_connector, make_server_name};
use serde::Serialize;
use std::net::SocketAddr;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use tokio::net::TcpStream;
use tokio::time::timeout;
use x509_parser::extensions::GeneralName;
use x509_parser::parse_x509_certificate;

#[derive(Debug, Clone, Serialize)]
pub struct InspectResult {
    pub host: String,
    pub port: u16,
    pub ip: String,
    pub ptr: String,
    pub tls_ok: bool,
    pub tls_version: String,
    pub cipher_suite: String,
    pub alpn: String,
    pub subject_cn: String,
    pub issuer: String,
    pub not_before: String,
    pub not_after: String,
    pub days_remaining: i64,
    pub sans: Vec<String>,
    pub a_records: Vec<String>,
    pub aaaa_records: Vec<String>,
    pub cname_records: Vec<String>,
    pub mx_records: Vec<String>,
    pub ns_records: Vec<String>,
    pub txt_records: Vec<String>,
    pub latency_ms: u64,
    pub error: String,
}

pub async fn inspect_host(raw_host: &str, port: u16, timeout_ms: u64) -> InspectResult {
    let host = raw_host
        .trim()
        .trim_start_matches("https://")
        .trim_start_matches("http://")
        .split('/')
        .next()
        .unwrap_or("")
        .trim()
        .to_string();

    let mut res = InspectResult {
        host: host.clone(),
        port,
        ip: String::new(),
        ptr: String::new(),
        tls_ok: false,
        tls_version: String::new(),
        cipher_suite: String::new(),
        alpn: String::new(),
        subject_cn: String::new(),
        issuer: String::new(),
        not_before: String::new(),
        not_after: String::new(),
        days_remaining: 0,
        sans: Vec::new(),
        a_records: Vec::new(),
        aaaa_records: Vec::new(),
        cname_records: Vec::new(),
        mx_records: Vec::new(),
        ns_records: Vec::new(),
        txt_records: Vec::new(),
        latency_ms: 0,
        error: String::new(),
    };

    if host.is_empty() {
        res.error = "Empty host".to_string();
        return res;
    }

    let tmo = timeout_ms.clamp(1500, 12000);
    let (a, aaaa, cname, mx, ns, txt) = tokio::join!(
        dns::query_records(&host, dns::QTYPE_A, tmo),
        dns::query_records(&host, dns::QTYPE_AAAA, tmo),
        dns::query_records(&host, dns::QTYPE_CNAME, tmo),
        dns::query_records(&host, dns::QTYPE_MX, tmo),
        dns::query_records(&host, dns::QTYPE_NS, tmo),
        dns::query_records(&host, dns::QTYPE_TXT, tmo),
    );
    res.a_records = a.into_iter().map(|r| r.data).collect();
    res.aaaa_records = aaaa.into_iter().map(|r| r.data).collect();
    res.cname_records = cname.into_iter().map(|r| r.data).collect();
    res.mx_records = mx.into_iter().map(|r| r.data).collect();
    res.ns_records = ns.into_iter().map(|r| r.data).collect();
    res.txt_records = txt.into_iter().map(|r| r.data).collect();

    let ip = if let Ok(parsed) = host.parse() {
        Some(parsed)
    } else if let Some(first_a) = res.a_records.first().and_then(|s| s.parse().ok()) {
        Some(first_a)
    } else {
        dns::resolve_ip(&host, tmo).await
    };

    let Some(ip_addr) = ip else {
        res.error = "DNS resolution failed".to_string();
        return res;
    };
    res.ip = ip_addr.to_string();
    res.ptr = dns::reverse_ptr(&res.ip, tmo).await.unwrap_or_default();

    let dur = Duration::from_millis(tmo);
    let t0 = Instant::now();
    let tcp = match timeout(dur, TcpStream::connect(SocketAddr::new(ip_addr, port))).await {
        Ok(Ok(s)) => s,
        Ok(Err(e)) => {
            res.error = format!("TCP connect failed: {e}");
            return res;
        }
        Err(_) => {
            res.error = "TCP connect timeout".to_string();
            return res;
        }
    };
    let _ = tcp.set_nodelay(true);

    let sni = match make_server_name(&host) {
        Ok(sn) => sn,
        Err(e) => {
            res.error = e;
            return res;
        }
    };

    match timeout(dur, insecure_connector().connect(sni, tcp)).await {
        Ok(Ok(tls)) => {
            res.tls_ok = true;
            res.latency_ms = t0.elapsed().as_millis() as u64;
            let conn = tls.get_ref().1;
            if let Some(v) = conn.protocol_version() {
                res.tls_version = format!("{v:?}");
            }
            if let Some(cs) = conn.negotiated_cipher_suite() {
                res.cipher_suite = format!("{:?}", cs.suite());
            }
            if let Some(alpn) = conn.alpn_protocol() {
                res.alpn = String::from_utf8_lossy(alpn).into_owned();
            }
            if let Some(leaf) = conn.peer_certificates().and_then(|c| c.first()) {
                if let Ok((_, cert)) = parse_x509_certificate(leaf.as_ref()) {
                    res.subject_cn = cert
                        .subject()
                        .iter_common_name()
                        .next()
                        .and_then(|a| a.as_str().ok())
                        .unwrap_or("")
                        .to_string();
                    res.issuer = cert
                        .issuer()
                        .iter_common_name()
                        .next()
                        .and_then(|a| a.as_str().ok())
                        .unwrap_or("")
                        .to_string();
                    let nb = cert.validity().not_before;
                    let na = cert.validity().not_after;
                    res.not_before = nb.to_rfc2822().unwrap_or_else(|_| nb.to_string());
                    res.not_after = na.to_rfc2822().unwrap_or_else(|_| na.to_string());
                    let now_secs = SystemTime::now()
                        .duration_since(UNIX_EPOCH)
                        .map(|d| d.as_secs() as i64)
                        .unwrap_or(0);
                    res.days_remaining = (na.timestamp() - now_secs) / 86400;
                    if let Ok(Some(san)) = cert.subject_alternative_name() {
                        for gn in &san.value.general_names {
                            match gn {
                                GeneralName::DNSName(d) => res.sans.push((*d).to_string()),
                                GeneralName::IPAddress(b) if b.len() == 4 => {
                                    res.sans.push(format!("{}.{}.{}.{}", b[0], b[1], b[2], b[3]));
                                }
                                _ => {}
                            }
                        }
                    }
                }
            }
        }
        Ok(Err(e)) => {
            res.latency_ms = t0.elapsed().as_millis() as u64;
            res.error = format!("TLS handshake failed: {e}");
        }
        Err(_) => {
            res.latency_ms = t0.elapsed().as_millis() as u64;
            res.error = "TLS handshake timeout".to_string();
        }
    }

    res
}
