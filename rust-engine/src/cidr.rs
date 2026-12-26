use serde::Serialize;
use std::net::Ipv4Addr;

#[derive(Debug, Clone, Serialize)]
pub struct CidrInfo {
    pub input: String,
    pub network: String,
    pub broadcast: String,
    pub netmask: String,
    pub first_host: String,
    pub last_host: String,
    pub total_ips: u64,
    pub usable_hosts: u64,
    pub prefix: u8,
}

pub fn parse_cidr(input: &str) -> Result<(u32, u8), String> {
    let trimmed = input.trim();
    if let Some((ip_str, prefix_str)) = trimmed.split_once('/') {
        let ip: Ipv4Addr = ip_str
            .trim()
            .parse()
            .map_err(|_| format!("Invalid IPv4: {ip_str}"))?;
        let prefix: u8 = prefix_str
            .trim()
            .parse()
            .map_err(|_| format!("Invalid prefix: {prefix_str}"))?;
        if prefix > 32 {
            return Err("Prefix must be 0..=32".to_string());
        }
        Ok((u32::from(ip), prefix))
    } else {
        let ip: Ipv4Addr = trimmed
            .parse()
            .map_err(|_| format!("Invalid IPv4/CIDR: {trimmed}"))?;
        Ok((u32::from(ip), 32))
    }
}

pub fn cidr_info(input: &str) -> Result<CidrInfo, String> {
    let (ip, prefix) = parse_cidr(input)?;
    let mask: u32 = if prefix == 0 {
        0
    } else {
        u32::MAX << (32 - prefix)
    };
    let network = ip & mask;
    let broadcast = network | !mask;
    let total_ips = 1u64 << (32 - prefix);
    let (first_host, last_host, usable_hosts) = if prefix >= 31 {
        (network, broadcast, total_ips)
    } else {
        (network + 1, broadcast - 1, total_ips - 2)
    };

    Ok(CidrInfo {
        input: input.trim().to_string(),
        network: Ipv4Addr::from(network).to_string(),
        broadcast: Ipv4Addr::from(broadcast).to_string(),
        netmask: Ipv4Addr::from(mask).to_string(),
        first_host: Ipv4Addr::from(first_host).to_string(),
        last_host: Ipv4Addr::from(last_host).to_string(),
        total_ips,
        usable_hosts,
        prefix,
    })
}

pub fn expand_cidr(input: &str, max_ips: usize) -> Result<Vec<String>, String> {
    let (ip, prefix) = parse_cidr(input)?;
    let mask: u32 = if prefix == 0 {
        0
    } else {
        u32::MAX << (32 - prefix)
    };
    let network = ip & mask;
    let total = 1u64 << (32 - prefix);
    let count = total.min(max_ips as u64) as u32;
    let mut out = Vec::with_capacity(count as usize);
    for i in 0..count {
        out.push(Ipv4Addr::from(network.wrapping_add(i)).to_string());
    }
    Ok(out)
}
