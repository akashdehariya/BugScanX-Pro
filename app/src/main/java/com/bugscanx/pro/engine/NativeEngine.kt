package com.bugscanx.pro.engine

interface ScanCallback {
    fun onResult(json: String)
    fun onProgress(done: Int, total: Int, working: Int, speed: Double)
    fun onDone(status: String)
}

object NativeEngine {
    val isLoaded: Boolean

    init {
        isLoaded = try {
            System.loadLibrary("bugscan_engine")
            true
        } catch (t: Throwable) {
            false
        }
    }

    private external fun nativeVersion(): String
    private external fun nativeSetDns(dnsJson: String)
    private external fun nativeClearDnsCache()
    private external fun nativeStop()
    private external fun nativeSetPaused(paused: Boolean)
    private external fun nativeStartHostScan(configJson: String, callback: ScanCallback)
    private external fun nativeStartPortScan(configJson: String, callback: ScanCallback)
    private external fun nativeStartSubdomainScan(configJson: String, callback: ScanCallback)
    private external fun nativeInspectHost(host: String, port: Int, timeoutMs: Int): String
    private external fun nativeReverseIp(target: String, timeoutMs: Int): String
    private external fun nativeCidrInfo(cidr: String): String
    private external fun nativeExpandCidr(cidr: String, maxIps: Int): String
    private external fun nativeIsRunning(): Boolean

    fun version(): String = if (isLoaded) {
        try {
            nativeVersion()
        } catch (_: Throwable) {
            "Engine Error"
        }
    } else {
        "Native lib unavailable"
    }

    fun setDns(dnsJson: String) {
        if (isLoaded) nativeSetDns(dnsJson)
    }

    fun clearDnsCache() {
        if (isLoaded) nativeClearDnsCache()
    }

    fun stop() {
        if (isLoaded) nativeStop()
    }

    fun setPaused(paused: Boolean) {
        if (isLoaded) nativeSetPaused(paused)
    }

    fun startHostScan(configJson: String, callback: ScanCallback) {
        if (isLoaded) nativeStartHostScan(configJson, callback)
        else callback.onDone("native_unavailable")
    }

    fun startPortScan(configJson: String, callback: ScanCallback) {
        if (isLoaded) nativeStartPortScan(configJson, callback)
        else callback.onDone("native_unavailable")
    }

    fun startSubdomainScan(configJson: String, callback: ScanCallback) {
        if (isLoaded) nativeStartSubdomainScan(configJson, callback)
        else callback.onDone("native_unavailable")
    }

    fun inspectHost(host: String, port: Int, timeoutMs: Int): String =
        if (isLoaded) nativeInspectHost(host, port, timeoutMs) else "{\"error\":\"Native lib unavailable\"}"

    fun reverseIp(target: String, timeoutMs: Int): String =
        if (isLoaded) nativeReverseIp(target, timeoutMs) else "{\"error\":\"Native lib unavailable\"}"

    fun cidrInfo(cidr: String): String =
        if (isLoaded) nativeCidrInfo(cidr) else "{\"error\":\"Native lib unavailable\"}"

    fun expandCidr(cidr: String, maxIps: Int): String =
        if (isLoaded) nativeExpandCidr(cidr, maxIps) else "[]"
}
