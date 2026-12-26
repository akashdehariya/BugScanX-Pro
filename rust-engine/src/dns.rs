use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::{
    atomic::{AtomicUsize, Ordering},
    Mutex, OnceLock,
};
use std::time::{Duration, Instant};
use tokio::net::UdpSocket;
use tokio::time::timeout;

#[derive(Clone)]
struct CacheEntry {
    ips: Vec<IpAddr>,
    expires_at: Instant,
}

static DNS_SERVERS: OnceLock<Mutex<Vec<SocketAddr>>> = OnceLock::new();
static DNS_CACHE: OnceLock<Mutex<HashMap<String, CacheEntry>>> = OnceLock::new();
static RR_INDEX: AtomicUsize = AtomicUsize::new(0);

fn servers_store() -> &'static Mutex<Vec<SocketAddr>> {
    DNS_SERVERS.get_or_init(|| {
        Mutex::new(vec![
            "1.1.1.1:53".parse().unwrap(),
            "8.8.8.8:53".parse().unwrap(),
            "9.9.9.9:53".parse().unwrap(),
        ])
    })
}

fn cache_store() -> &'static Mutex<HashMap<String, CacheEntry>> {
    DNS_CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn set_dns_servers(list: Vec<String>) {
    let mut parsed = Vec::new();
    for s in list {
        let trimmed = s.trim();
        if trimmed.is_empty() {
            continue;
        }
        if let Ok(addr) = trimmed.parse::<SocketAddr>() {
            parsed.push(addr);
        } else if let Ok(ip) = trimmed.parse::<IpAddr>() {
            parsed.push(SocketAddr::new(ip, 53));
        }
    }
    if parsed.is_empty() {
        parsed.push("1.1.1.1:53".parse().unwrap());
        parsed.push("8.8.8.8:53".parse().unwrap());
    }
    if let Ok(mut guard) = servers_store().lock() {
        *guard = parsed;
    }
    if let Ok(mut cache) = cache_store().lock() {
        cache.clear();
    }
}

pub fn get_dns_servers() -> Vec<SocketAddr> {
    servers_store()
        .lock()
        .map(|g| g.clone())
        .unwrap_or_else(|_| vec!["1.1.1.1:53".parse().unwrap(), "8.8.8.8:53".parse().unwrap()])
}

pub fn clear_cache() {
    if let Ok(mut cache) = cache_store().lock() {
        cache.clear();
    }
}

/// DNS query types
pub const QTYPE_A: u16 = 1;
pub const QTYPE_NS: u16 = 2;
pub const QTYPE_CNAME: u16 = 5;
pub const QTYPE_PTR: u16 = 12;
pub const QTYPE_MX: u16 = 15;
pub const QTYPE_TXT: u16 = 16;
pub const QTYPE_AAAA: u16 = 28;

fn build_query(domain: &str, qtype: u16, tx_id: u16) -> Vec<u8> {
    let mut pkt = Vec::with_capacity(64);
    pkt.extend_from_slice(&tx_id.to_be_bytes());
    pkt.extend_from_slice(&0x0100u16.to_be_bytes()); // standard recursive query
    pkt.extend_from_slice(&1u16.to_be_bytes()); // QDCOUNT
    pkt.extend_from_slice(&0u16.to_be_bytes()); // ANCOUNT
    pkt.extend_from_slice(&0u16.to_be_bytes()); // NSCOUNT
    pkt.extend_from_slice(&0u16.to_be_bytes()); // ARCOUNT

    for label in domain.trim_end_matches('.').split('.') {
        if label.is_empty() || label.len() > 63 {
            continue;
        }
        pkt.push(label.len() as u8);
        pkt.extend_from_slice(label.as_bytes());
    }
    pkt.push(0); // root label
    pkt.extend_from_slice(&qtype.to_be_bytes());
    pkt.extend_from_slice(&1u16.to_be_bytes()); // IN class
    pkt
}

fn read_name(buf: &[u8], mut offset: usize) -> Option<(String, usize)> {
    let mut labels = Vec::new();
    let mut jumped = false;
    let mut end_offset = offset;
    let mut hops = 0;

    while offset < buf.len() && hops < 64 {
        hops += 1;
        let len = buf[offset] as usize;
        if len == 0 {
            if !jumped {
                end_offset = offset + 1;
            }
            break;
        }
        if (len & 0xC0) == 0xC0 {
            if offset + 1 >= buf.len() {
                return None;
            }
            let ptr = ((len & 0x3F) << 8) | (buf[offset + 1] as usize);
            if !jumped {
                end_offset = offset + 2;
                jumped = true;
            }
            offset = ptr;
        } else {
            offset += 1;
            if offset + len > buf.len() {
                return None;
            }
            let s = String::from_utf8_lossy(&buf[offset..offset + len]).into_owned();
            labels.push(s);
            offset += len;
        }
    }
    Some((labels.join("."), end_offset))
}

#[derive(Debug, Clone)]
pub struct DnsAnswer {
    pub rtype: u16,
    pub ttl: u32,
    pub data: String,
}

fn parse_response(buf: &[u8]) -> Vec<DnsAnswer> {
    let mut out = Vec::new();
    if buf.len() < 12 {
        return out;
    }
    let qdcount = u16::from_be_bytes([buf[4], buf[5]]) as usize;
    let ancount = u16::from_be_bytes([buf[6], buf[7]]) as usize;
    let mut off = 12;

    for _ in 0..qdcount {
        match read_name(buf, off) {
            Some((_, next)) => off = next + 4,
            None => return out,
        }
        if off > buf.len() {
            return out;
        }
    }

    for _ in 0..ancount {
        let (_, next) = match read_name(buf, off) {
            Some(v) => v,
            None => break,
        };
        off = next;
        if off + 10 > buf.len() {
            break;
        }
        let rtype = u16::from_be_bytes([buf[off], buf[off + 1]]);
        let _rclass = u16::from_be_bytes([buf[off + 2], buf[off + 3]]);
        let ttl = u32::from_be_bytes([buf[off + 4], buf[off + 5], buf[off + 6], buf[off + 7]]);
        let rdlen = u16::from_be_bytes([buf[off + 8], buf[off + 9]]) as usize;
        off += 10;
        if off + rdlen > buf.len() {
            break;
        }
        let rdata = &buf[off..off + rdlen];

        let parsed = match rtype {
            QTYPE_A if rdlen == 4 => {
                Some(Ipv4Addr::new(rdata[0], rdata[1], rdata[2], rdata[3]).to_string())
            }
            QTYPE_AAAA if rdlen == 16 => {
                let mut octets = [0u8; 16];
                octets.copy_from_slice(rdata);
                Some(Ipv6Addr::from(octets).to_string())
            }
            QTYPE_CNAME | QTYPE_NS | QTYPE_PTR => read_name(buf, off).map(|(n, _)| n),
            QTYPE_MX if rdlen > 2 => {
                let pref = u16::from_be_bytes([rdata[0], rdata[1]]);
                read_name(buf, off + 2).map(|(n, _)| format!("{pref} {n}"))
            }
            QTYPE_TXT => {
                let mut pos = 0;
                let mut parts = Vec::new();
                while pos < rdata.len() {
                    let l = rdata[pos] as usize;
                    pos += 1;
                    if pos + l > rdata.len() {
                        break;
                    }
                    parts.push(String::from_utf8_lossy(&rdata[pos..pos + l]).into_owned());
                    pos += l;
                }
                Some(parts.join(""))
            }
            _ => None,
        };

        if let Some(data) = parsed {
            out.push(DnsAnswer { rtype, ttl, data });
        }
        off += rdlen;
    }

    out
}

pub async fn query_records(domain: &str, qtype: u16, timeout_ms: u64) -> Vec<DnsAnswer> {
    let servers = get_dns_servers();
    if servers.is_empty() {
        return Vec::new();
    }
    let start_idx = RR_INDEX.fetch_add(1, Ordering::Relaxed);
    let tx_id = (start_idx as u16).wrapping_mul(0x9E37).wrapping_add(0x1337);
    let pkt = build_query(domain, qtype, tx_id);
    let tries = servers.len().min(3);
    let per_try = Duration::from_millis((timeout_ms / tries as u64).max(800));

    for i in 0..tries {
        let server = servers[(start_idx + i) % servers.len()];
        let bind_addr = if server.is_ipv6() { "[::]:0" } else { "0.0.0.0:0" };
        let Ok(sock) = UdpSocket::bind(bind_addr).await else {
            continue;
        };
        if sock.send_to(&pkt, server).await.is_err() {
            continue;
        }
        let mut buf = [0u8; 2048];
        if let Ok(Ok((n, _))) = timeout(per_try, sock.recv_from(&mut buf)).await {
            let answers = parse_response(&buf[..n]);
            if !answers.is_empty() {
                return answers;
            }
            // Got a valid DNS response (even empty / NXDOMAIN) from server
            if n >= 12 {
                let rcode = buf[3] & 0x0F;
                if rcode == 3 {
                    return Vec::new();
                }
            }
        }
    }
    Vec::new()
}

pub async fn resolve_ip(host: &str, timeout_ms: u64) -> Option<IpAddr> {
    let trimmed = host.trim();
    if let Ok(ip) = trimmed.parse::<IpAddr>() {
        return Some(ip);
    }
    let key = trimmed.to_lowercase();
    if let Ok(cache) = cache_store().lock() {
        if let Some(entry) = cache.get(&key) {
            if Instant::now() < entry.expires_at {
                return entry.ips.first().copied();
            }
        }
    }

    let answers = query_records(trimmed, QTYPE_A, timeout_ms).await;
    let mut ips: Vec<IpAddr> = answers
        .iter()
        .filter(|a| a.rtype == QTYPE_A)
        .filter_map(|a| a.data.parse::<IpAddr>().ok())
        .collect();

    let min_ttl = answers.iter().map(|a| a.ttl).min().unwrap_or(120).clamp(30, 600);

    if ips.is_empty() {
        // Fallback to OS resolver
        let target = format!("{trimmed}:443");
        if let Ok(Ok(mut addrs)) =
            timeout(Duration::from_millis(timeout_ms.min(2500)), tokio::net::lookup_host(target))
                .await
        {
            if let Some(first) = addrs.next() {
                ips.push(first.ip());
            }
        }
    }

    if !ips.is_empty() {
        if let Ok(mut cache) = cache_store().lock() {
            if cache.len() > 8192 {
                cache.clear();
            }
            cache.insert(
                key,
                CacheEntry {
                    ips: ips.clone(),
                    expires_at: Instant::now() + Duration::from_secs(min_ttl as u64),
                },
            );
        }
    }

    ips.first().copied()
}

pub async fn reverse_ptr(ip: &str, timeout_ms: u64) -> Option<String> {
    let addr: IpAddr = ip.trim().parse().ok()?;
    let ptr_name = match addr {
        IpAddr::V4(v4) => {
            let o = v4.octets();
            format!("{}.{}.{}.{}.in-addr.arpa", o[3], o[2], o[1], o[0])
        }
        IpAddr::V6(v6) => {
            let mut nibbles = Vec::with_capacity(32);
            for byte in v6.octets().iter().rev() {
                nibbles.push(format!("{:x}", byte & 0x0F));
                nibbles.push(format!("{:x}", (byte >> 4) & 0x0F));
            }
            format!("{}.ip6.arpa", nibbles.join("."))
        }
    };
    query_records(&ptr_name, QTYPE_PTR, timeout_ms)
        .await
        .into_iter()
        .find(|a| a.rtype == QTYPE_PTR)
        .map(|a| a.data)
}
