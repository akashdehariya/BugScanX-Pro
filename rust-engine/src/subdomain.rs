use crate::dns;
use crate::tls_common::https_get;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::sync::Semaphore;
use tokio::task::JoinSet;

#[derive(Debug, Clone, Deserialize)]
pub struct SubdomainConfig {
    pub domain: String,
    pub passive: bool,
    pub active: bool,
    pub resolve_ips: bool,
    pub concurrency: usize,
    pub timeout_ms: u64,
    pub custom_wordlist: Vec<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct SubdomainResult {
    pub subdomain: String,
    pub ip: String,
    pub source: String,
}

const DEFAULT_WORDS: &[&str] = &[
    "www", "api", "app", "m", "mobile", "web", "mail", "webmail", "smtp", "pop", "imap", "ftp",
    "ssh", "vpn", "ws", "wss", "cdn", "cdn1", "cdn2", "static", "assets", "media", "img", "images",
    "video", "stream", "live", "cloud", "storage", "files", "dl", "download", "upload", "dev",
    "stage", "staging", "test", "qa", "beta", "alpha", "demo", "sandbox", "admin", "panel",
    "cpanel", "whm", "portal", "dashboard", "auth", "login", "sso", "oauth", "account", "accounts",
    "my", "user", "users", "id", "billing", "pay", "payment", "shop", "store", "blog", "news",
    "docs", "help", "support", "status", "health", "monitor", "metrics", "logs", "git", "gitlab",
    "jenkins", "ci", "proxy", "gateway", "gw", "edge", "origin", "lb", "node", "node1", "node2",
    "srv", "srv1", "server", "server1", "host", "ns", "ns1", "ns2", "ns3", "dns", "mx", "mx1",
    "autodiscover", "autoconfig", "sip", "voip", "chat", "socket", "push", "notify", "events",
    "search", "data", "db", "sql", "redis", "cache", "backup", "internal", "intranet", "vpn1",
    "ssl", "secure", "s1", "s2", "s3", "v1", "v2", "v3", "go", "link", "links", "short", "url",
    "redirect", "track", "ads", "analytics", "crm", "erp", "hr", "lms", "edu", "meet", "video1",
    "tv", "radio", "music", "play", "game", "games", "forum", "community", "wiki", "feed", "rss",
    "graphql", "rest", "rpc", "grpc", "webhook", "hooks", "bot", "ai", "ml", "analytics", "report",
    "reports", "partner", "partners", "client", "clients", "vendor", "connect", "access", "remote",
    "rdp", "vnc", "tunnel", "sg", "us", "eu", "uk", "in", "jp", "de", "nl", "fr", "ca", "au",
    "ap", "asia", "zero", "free", "vip", "pro", "plus", "fast", "speed", "mirror", "alt", "new",
    "old", "legacy", "preview", "canary", "prod", "production", "core", "net", "network", "router",
    "firewall", "fw", "waf", "config", "update", "updates", "repo", "registry", "k8s", "docker",
    "grafana", "kibana", "elastic", "sentry", "jira", "confluence", "slack", "owa", "exchange",
];

fn normalize_domain(raw: &str) -> String {
    let mut d = raw.trim().to_ascii_lowercase();
    if let Some(rest) = d.strip_prefix("https://") {
        d = rest.to_string();
    } else if let Some(rest) = d.strip_prefix("http://") {
        d = rest.to_string();
    }
    if let Some((h, _)) = d.split_once('/') {
        d = h.to_string();
    }
    d = d.trim_start_matches("*.").trim_end_matches('.').to_string();
    d
}

fn is_valid_sub(candidate: &str, domain: &str) -> bool {
    let c = candidate.trim().to_ascii_lowercase();
    !c.is_empty()
        && !c.contains('*')
        && !c.contains(' ')
        && (c == domain || c.ends_with(&format!(".{domain}")))
        && c.chars()
            .all(|ch| ch.is_ascii_alphanumeric() || ch == '.' || ch == '-')
}

async fn fetch_crt_sh(domain: &str, timeout_ms: u64) -> Vec<String> {
    let path = format!("/?q=%25.{domain}&output=json");
    let Ok(body) = https_get("crt.sh", &path, timeout_ms.max(8000)).await else {
        return Vec::new();
    };
    let mut out = Vec::new();
    if let Ok(arr) = serde_json::from_str::<serde_json::Value>(&body) {
        if let Some(items) = arr.as_array() {
            for item in items {
                if let Some(nv) = item.get("name_value").and_then(|v| v.as_str()) {
                    for line in nv.lines() {
                        let clean = line.trim().trim_start_matches("*.").to_ascii_lowercase();
                        if is_valid_sub(&clean, domain) {
                            out.push(clean);
                        }
                    }
                }
            }
        }
    }
    out
}

async fn fetch_hackertarget(domain: &str, timeout_ms: u64) -> Vec<String> {
    let path = format!("/hostsearch/?q={domain}");
    let Ok(body) = https_get("api.hackertarget.com", &path, timeout_ms.max(6000)).await else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for line in body.lines() {
        if let Some((host, _ip)) = line.split_once(',') {
            let clean = host.trim().to_ascii_lowercase();
            if is_valid_sub(&clean, domain) {
                out.push(clean);
            }
        }
    }
    out
}

async fn fetch_otx(domain: &str, timeout_ms: u64) -> Vec<String> {
    let path = format!("/api/v1/indicators/domain/{domain}/passive_dns");
    let Ok(body) = https_get("otx.alienvault.com", &path, timeout_ms.max(7000)).await else {
        return Vec::new();
    };
    let mut out = Vec::new();
    if let Ok(val) = serde_json::from_str::<serde_json::Value>(&body) {
        if let Some(records) = val.get("passive_dns").and_then(|v| v.as_array()) {
            for r in records {
                if let Some(h) = r.get("hostname").and_then(|v| v.as_str()) {
                    let clean = h.trim().to_ascii_lowercase();
                    if is_valid_sub(&clean, domain) {
                        out.push(clean);
                    }
                }
            }
        }
    }
    out
}

pub async fn run_subdomain_scan<FResult, FProgress>(
    cfg: SubdomainConfig,
    cancel: Arc<AtomicBool>,
    mut on_result: FResult,
    mut on_progress: FProgress,
) where
    FResult: FnMut(&SubdomainResult) + Send,
    FProgress: FnMut(usize, usize, usize, f64) + Send,
{
    let domain = normalize_domain(&cfg.domain);
    if domain.is_empty() || !domain.contains('.') {
        on_progress(0, 0, 0, 0.0);
        return;
    }

    let start = Instant::now();
    let mut seen: HashSet<String> = HashSet::new();
    let mut found = 0usize;

    // 1. Passive enumeration (runs all 3 APIs concurrently!)
    if cfg.passive && !cancel.load(Ordering::Relaxed) {
        let d1 = domain.clone();
        let d2 = domain.clone();
        let d3 = domain.clone();
        let t = cfg.timeout_ms.clamp(4000, 12000);

        let (r1, r2, r3) = tokio::join!(
            fetch_crt_sh(&d1, t),
            fetch_hackertarget(&d2, t),
            fetch_otx(&d3, t)
        );

        let mut passive_candidates: Vec<(String, &'static str)> = Vec::new();
        for s in r1 {
            if seen.insert(s.clone()) {
                passive_candidates.push((s, "crt.sh"));
            }
        }
        for s in r2 {
            if seen.insert(s.clone()) {
                passive_candidates.push((s, "hackertarget"));
            }
        }
        for s in r3 {
            if seen.insert(s.clone()) {
                passive_candidates.push((s, "otx"));
            }
        }

        if cfg.resolve_ips {
            let sem = Arc::new(Semaphore::new(cfg.concurrency.clamp(10, 200)));
            let mut set = JoinSet::new();
            let total_p = passive_candidates.len();
            let mut done_p = 0usize;
            for (sub, src) in passive_candidates {
                if cancel.load(Ordering::Relaxed) {
                    break;
                }
                let Ok(permit) = sem.clone().acquire_owned().await else {
                    break;
                };
                let tmo = cfg.timeout_ms.clamp(800, 4000);
                set.spawn(async move {
                    let _permit = permit;
                    let ip = dns::resolve_ip(&sub, tmo)
                        .await
                        .map(|i| i.to_string())
                        .unwrap_or_default();
                    SubdomainResult {
                        subdomain: sub,
                        ip,
                        source: src.to_string(),
                    }
                });
                while let Some(Ok(res)) = set.try_join_next() {
                    done_p += 1;
                    found += 1;
                    on_result(&res);
                    let secs = start.elapsed().as_secs_f64().max(0.001);
                    on_progress(done_p, total_p.max(1), found, done_p as f64 / secs);
                }
            }
            while let Some(Ok(res)) = set.join_next().await {
                done_p += 1;
                found += 1;
                on_result(&res);
                let secs = start.elapsed().as_secs_f64().max(0.001);
                on_progress(done_p, total_p.max(1), found, done_p as f64 / secs);
            }
        } else {
            for (sub, src) in passive_candidates {
                found += 1;
                on_result(&SubdomainResult {
                    subdomain: sub,
                    ip: String::new(),
                    source: src.to_string(),
                });
            }
            let secs = start.elapsed().as_secs_f64().max(0.001);
            on_progress(found, found.max(1), found, found as f64 / secs);
        }
    }

    // 2. Active high-speed DNS brute force
    if cfg.active && !cancel.load(Ordering::Relaxed) {
        let mut words: Vec<String> = if cfg.custom_wordlist.is_empty() {
            DEFAULT_WORDS.iter().map(|s| (*s).to_string()).collect()
        } else {
            cfg.custom_wordlist
                .iter()
                .map(|s| s.trim().to_ascii_lowercase())
                .filter(|s| !s.is_empty())
                .collect()
        };
        words.sort();
        words.dedup();

        let total = words.len();
        let done = Arc::new(AtomicUsize::new(0));
        let sem = Arc::new(Semaphore::new(cfg.concurrency.clamp(10, 250)));
        let mut set = JoinSet::new();
        let mut last_progress = Instant::now();
        let tmo = cfg.timeout_ms.clamp(800, 4000);

        for word in words {
            if cancel.load(Ordering::Relaxed) {
                break;
            }
            let candidate = format!("{word}.{domain}");
            if seen.contains(&candidate) {
                let d = done.fetch_add(1, Ordering::Relaxed) + 1;
                if last_progress.elapsed() >= Duration::from_millis(120) || d == total {
                    let secs = start.elapsed().as_secs_f64().max(0.001);
                    on_progress(d, total, found, d as f64 / secs);
                    last_progress = Instant::now();
                }
                continue;
            }
            let Ok(permit) = sem.clone().acquire_owned().await else {
                break;
            };
            let c_cancel = cancel.clone();
            set.spawn(async move {
                let _permit = permit;
                if c_cancel.load(Ordering::Relaxed) {
                    return None;
                }
                let ip = dns::resolve_ip(&candidate, tmo).await?;
                Some(SubdomainResult {
                    subdomain: candidate,
                    ip: ip.to_string(),
                    source: "dns-brute".to_string(),
                })
            });

            while let Some(joined) = set.try_join_next() {
                let d = done.fetch_add(1, Ordering::Relaxed) + 1;
                if let Ok(Some(res)) = joined {
                    if seen.insert(res.subdomain.clone()) {
                        found += 1;
                        on_result(&res);
                    }
                }
                if last_progress.elapsed() >= Duration::from_millis(120) || d == total {
                    let secs = start.elapsed().as_secs_f64().max(0.001);
                    on_progress(d, total, found, d as f64 / secs);
                    last_progress = Instant::now();
                }
            }
        }

        while let Some(joined) = set.join_next().await {
            let d = done.fetch_add(1, Ordering::Relaxed) + 1;
            if let Ok(Some(res)) = joined {
                if seen.insert(res.subdomain.clone()) {
                    found += 1;
                    on_result(&res);
                }
            }
            if last_progress.elapsed() >= Duration::from_millis(100) || d == total {
                let secs = start.elapsed().as_secs_f64().max(0.001);
                on_progress(d, total, found, d as f64 / secs);
                last_progress = Instant::now();
            }
        }
    }

    let secs = start.elapsed().as_secs_f64().max(0.001);
    on_progress(found, found.max(1), found, found as f64 / secs);
}
