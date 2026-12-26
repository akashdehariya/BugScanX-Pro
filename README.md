# BugScanX Pro

Ultra-fast Android **SNI & HTTP Bug Host Scanner** powered by a native **Rust (Tokio + Rustls)** engine via JNI, paired with a modern **Kotlin + Jetpack Compose** dark UI and **WakeLock + Foreground Service** background scanning.

## Features
- **Host Scanner Pro** — `DirectNon302`, `SNI Handshake`, `Direct HTTP`, `WS Upgrade (101)`, `SSL + HTTP`, `Custom Payload`, inline CIDR expansion, up to 400 concurrent Rust async tasks, Pause/Resume/Stop, live filtering & TXT export.
- **WakeLock & Background Persistence** — `PARTIAL_WAKE_LOCK` + low-latency `WifiLock` + Foreground Service notification with live progress, speed (`h/s`), Pause/Resume/Stop. Pressing Back sends the app to the background without stopping your scan!
- **Subdomain Enumeration** — Concurrent passive discovery (`crt.sh`, `HackerTarget`, `AlienVault OTX`) + high-speed active DNS brute-force with custom wordlists and 1-tap Send to Scanner.
- **Network Tools** — Async Port Scanner (with banner grabbing & tunneling presets), SSL/TLS Certificate & DNS Inspector (A, AAAA, CNAME, NS, MX, TXT, PTR), Reverse IP Lookup, and CIDR Calculator/Expander.
- **File & List Toolkit** — Deduplicate, Clean Hosts, Sort A–Z, Merge multiple `.txt` files, Filter, Split & Save to `Downloads/BugScanX/`.

## Developer
- Website: [https://akashdehariya.github.io/Akash-Dehariya/](https://akashdehariya.github.io/Akash-Dehariya/)

> Only scan hosts and networks you own or have explicit authorization to test.
