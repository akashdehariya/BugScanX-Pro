package com.bugscanx.pro.data

import android.content.Context

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("bugscanx_prefs", Context.MODE_PRIVATE)

    var autoWakeLock: Boolean
        get() = prefs.getBoolean("auto_wake_lock", true)
        set(v) = prefs.edit().putBoolean("auto_wake_lock", v).apply()

    var wifiLockEnabled: Boolean
        get() = prefs.getBoolean("wifi_lock", true)
        set(v) = prefs.edit().putBoolean("wifi_lock", v).apply()

    var defaultConcurrency: Int
        get() = prefs.getInt("default_concurrency", 120)
        set(v) = prefs.edit().putInt("default_concurrency", v.coerceIn(10, 500)).apply()

    var defaultTimeoutMs: Int
        get() = prefs.getInt("default_timeout_ms", 2500)
        set(v) = prefs.edit().putInt("default_timeout_ms", v.coerceIn(500, 15000)).apply()

    var dnsServersRaw: String
        get() = prefs.getString("dns_servers", "1.1.1.1,8.8.8.8,9.9.9.9") ?: "1.1.1.1,8.8.8.8,9.9.9.9"
        set(v) = prefs.edit().putString("dns_servers", v).apply()

    val dnsServers: List<String>
        get() = dnsServersRaw.split(',', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    var userAgent: String
        get() = prefs.getString(
            "user_agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36"
        ) ?: ""
        set(v) = prefs.edit().putString("user_agent", v).apply()

    var hindiUi: Boolean
        get() = prefs.getBoolean("hindi_ui", true)
        set(v) = prefs.edit().putBoolean("hindi_ui", v).apply()
}
