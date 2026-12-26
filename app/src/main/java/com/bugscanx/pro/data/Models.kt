package com.bugscanx.pro.data

import org.json.JSONArray
import org.json.JSONObject

enum class ScanMode(val id: String, val label: String, val shortHint: String) {
    DIRECT_NON_302("DIRECT_NON_302", "DirectNon302", "Skips 302 redirects"),
    SNI("SNI", "SNI Handshake", "Fast TLS SNI check"),
    DIRECT("DIRECT", "Direct HTTP", "Standard HTTP/HTTPS"),
    WS_UPGRADE("WS_UPGRADE", "WS Upgrade", "Detects 101 WebSocket"),
    SSL_HTTP("SSL_HTTP", "SSL + HTTP", "TLS + HTTP request"),
    CUSTOM_PAYLOAD("CUSTOM_PAYLOAD", "Custom Payload", "Raw template probe")
}

data class HostScanResult(
    val host: String,
    val ip: String,
    val port: Int,
    val mode: String,
    val working: Boolean,
    val statusCode: Int,
    val statusText: String,
    val server: String,
    val location: String,
    val contentLength: String,
    val tlsVersion: String,
    val certCn: String,
    val latencyMs: Long,
    val note: String
) {
    companion object {
        fun fromJson(json: String): HostScanResult? = try {
            val o = JSONObject(json)
            HostScanResult(
                host = o.optString("host"),
                ip = o.optString("ip"),
                port = o.optInt("port"),
                mode = o.optString("mode"),
                working = o.optBoolean("working"),
                statusCode = o.optInt("status_code"),
                statusText = o.optString("status_text"),
                server = o.optString("server"),
                location = o.optString("location"),
                contentLength = o.optString("content_length"),
                tlsVersion = o.optString("tls_version"),
                certCn = o.optString("cert_cn"),
                latencyMs = o.optLong("latency_ms"),
                note = o.optString("note")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun toExportLine(): String {
        val status = if (statusCode > 0) statusCode.toString() else "ERR"
        return buildString {
            append("$host:$port | $status")
            if (ip.isNotBlank()) append(" | IP:$ip")
            if (server.isNotBlank()) append(" | $server")
            if (certCn.isNotBlank()) append(" | CN:$certCn")
            append(" | ${latencyMs}ms")
            if (note.isNotBlank()) append(" | $note")
        }
    }
}

data class PortScanResult(
    val port: Int,
    val open: Boolean,
    val service: String,
    val banner: String,
    val latencyMs: Long,
    val ip: String
) {
    companion object {
        fun fromJson(json: String): PortScanResult? = try {
            val o = JSONObject(json)
            PortScanResult(
                port = o.optInt("port"),
                open = o.optBoolean("open"),
                service = o.optString("service"),
                banner = o.optString("banner"),
                latencyMs = o.optLong("latency_ms"),
                ip = o.optString("ip")
            )
        } catch (_: Exception) {
            null
        }
    }
}

data class SubdomainResult(
    val subdomain: String,
    val ip: String,
    val source: String
) {
    companion object {
        fun fromJson(json: String): SubdomainResult? = try {
            val o = JSONObject(json)
            SubdomainResult(
                subdomain = o.optString("subdomain"),
                ip = o.optString("ip"),
                source = o.optString("source")
            )
        } catch (_: Exception) {
            null
        }
    }
}

data class InspectResult(
    val host: String = "",
    val port: Int = 443,
    val ip: String = "",
    val ptr: String = "",
    val tlsOk: Boolean = false,
    val tlsVersion: String = "",
    val cipherSuite: String = "",
    val alpn: String = "",
    val subjectCn: String = "",
    val issuer: String = "",
    val notBefore: String = "",
    val notAfter: String = "",
    val daysRemaining: Long = 0,
    val sans: List<String> = emptyList(),
    val aRecords: List<String> = emptyList(),
    val aaaaRecords: List<String> = emptyList(),
    val cnameRecords: List<String> = emptyList(),
    val mxRecords: List<String> = emptyList(),
    val nsRecords: List<String> = emptyList(),
    val txtRecords: List<String> = emptyList(),
    val latencyMs: Long = 0,
    val error: String = ""
) {
    companion object {
        private fun JSONArray?.toList(): List<String> {
            if (this == null) return emptyList()
            return List(length()) { optString(it) }.filter { it.isNotBlank() }
        }

        fun fromJson(json: String): InspectResult = try {
            val o = JSONObject(json)
            InspectResult(
                host = o.optString("host"),
                port = o.optInt("port", 443),
                ip = o.optString("ip"),
                ptr = o.optString("ptr"),
                tlsOk = o.optBoolean("tls_ok"),
                tlsVersion = o.optString("tls_version"),
                cipherSuite = o.optString("cipher_suite"),
                alpn = o.optString("alpn"),
                subjectCn = o.optString("subject_cn"),
                issuer = o.optString("issuer"),
                notBefore = o.optString("not_before"),
                notAfter = o.optString("not_after"),
                daysRemaining = o.optLong("days_remaining"),
                sans = o.optJSONArray("sans").toList(),
                aRecords = o.optJSONArray("a_records").toList(),
                aaaaRecords = o.optJSONArray("aaaa_records").toList(),
                cnameRecords = o.optJSONArray("cname_records").toList(),
                mxRecords = o.optJSONArray("mx_records").toList(),
                nsRecords = o.optJSONArray("ns_records").toList(),
                txtRecords = o.optJSONArray("txt_records").toList(),
                latencyMs = o.optLong("latency_ms"),
                error = o.optString("error")
            )
        } catch (e: Exception) {
            InspectResult(error = e.message ?: "Parse error")
        }
    }
}

data class ReverseIpResult(
    val target: String = "",
    val resolvedIp: String = "",
    val ptr: String = "",
    val domains: List<String> = emptyList(),
    val error: String = ""
) {
    companion object {
        fun fromJson(json: String): ReverseIpResult = try {
            val o = JSONObject(json)
            val arr = o.optJSONArray("domains")
            val domains = if (arr != null) List(arr.length()) { arr.optString(it) } else emptyList()
            ReverseIpResult(
                target = o.optString("target"),
                resolvedIp = o.optString("resolved_ip"),
                ptr = o.optString("ptr"),
                domains = domains,
                error = o.optString("error")
            )
        } catch (e: Exception) {
            ReverseIpResult(error = e.message ?: "Parse error")
        }
    }
}

data class CidrInfoResult(
    val input: String = "",
    val network: String = "",
    val broadcast: String = "",
    val netmask: String = "",
    val firstHost: String = "",
    val lastHost: String = "",
    val totalIps: Long = 0,
    val usableHosts: Long = 0,
    val prefix: Int = 0,
    val error: String = ""
) {
    companion object {
        fun fromJson(json: String): CidrInfoResult = try {
            val o = JSONObject(json)
            CidrInfoResult(
                input = o.optString("input"),
                network = o.optString("network"),
                broadcast = o.optString("broadcast"),
                netmask = o.optString("netmask"),
                firstHost = o.optString("first_host"),
                lastHost = o.optString("last_host"),
                totalIps = o.optLong("total_ips"),
                usableHosts = o.optLong("usable_hosts"),
                prefix = o.optInt("prefix"),
                error = o.optString("error")
            )
        } catch (e: Exception) {
            CidrInfoResult(error = e.message ?: "Parse error")
        }
    }
}

enum class ActiveScanType(val title: String) {
    NONE("Idle"),
    HOST("Host Scan"),
    PORT("Port Scan"),
    SUBDOMAIN("Subdomain Scan")
}

data class ScanProgressState(
    val activeType: ActiveScanType = ActiveScanType.NONE,
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val wakeLockHeld: Boolean = false,
    val wifiLockHeld: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val working: Int = 0,
    val speedPerSec: Double = 0.0,
    val elapsedSec: Long = 0,
    val statusMessage: String = "Ready"
)
