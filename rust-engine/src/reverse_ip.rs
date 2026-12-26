use crate::dns;
use crate::tls_common::https_get;
use serde::Serialize;
use std::collections::HashSet;

#[derive(Debug, Clone, Serialize)]
pub struct ReverseIpResult {
    pub target: String,
    pub resolved_ip: String,
    pub ptr: String,
    pub domains: Vec<String>,
    pub error: String,
}

pub async fn lookup(raw_target: &str, timeout_ms: u64) -> ReverseIpResult {
    let target = raw_target.trim().to_string();
    let mut res = ReverseIpResult {
        target: target.clone(),
        resolved_ip: String::new(),
        ptr: String::new(),
        domains: Vec::new(),
        error: String::new(),
    };

    if target.is_empty() {
        res.error = "Empty target".to_string();
        return res;
    }

    let Some(ip) = dns::resolve_ip(&target, timeout_ms.max(3000)).await else {
        res.error = "Could not resolve target IP".to_string();
        return res;
    };
    res.resolved_ip = ip.to_string();
    let ip_s = res.resolved_ip.clone();

    let rev_path = format!("/reverseiplookup/?q={ip_s}");
    let (ptr_res, ht_res) = tokio::join!(
        dns::reverse_ptr(&ip_s, timeout_ms.max(3000)),
        https_get(
            "api.hackertarget.com",
            &rev_path,
            timeout_ms.max(7000)
        ),
    );

    let mut seen = HashSet::new();
    if let Some(ptr) = ptr_res {
        res.ptr = ptr.clone();
        if !ptr.is_empty() && seen.insert(ptr.to_ascii_lowercase()) {
            res.domains.push(ptr);
        }
    }

    match ht_res {
        Ok(body) => {
            let trimmed = body.trim();
            if trimmed.starts_with("error") || trimmed.starts_with("API count exceeded") || trimmed.starts_with("No DNS A records") {
                if res.domains.is_empty() {
                    res.error = trimmed.to_string();
                }
            } else {
                for line in trimmed.lines() {
                    let d = line.trim();
                    if !d.is_empty() && d.contains('.') && !d.contains(' ') && seen.insert(d.to_ascii_lowercase()) {
                        res.domains.push(d.to_string());
                    }
                }
            }
        }
        Err(e) => {
            if res.domains.is_empty() {
                res.error = format!("API error: {e}");
            }
        }
    }

    res
}
