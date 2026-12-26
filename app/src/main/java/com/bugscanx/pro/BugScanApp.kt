package com.bugscanx.pro

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import com.bugscanx.pro.data.AppPreferences
import com.bugscanx.pro.engine.NativeEngine
import org.json.JSONArray

class BugScanApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = AppPreferences(this)
        applyDns(this, prefs.dnsServers)
    }

    companion object {
        const val WEBSITE_URL = "https://akashdehariya.github.io/Akash-Dehariya/"

        fun applyDns(context: Context, configured: List<String>) {
            val dnsList = mutableListOf<String>()
            try {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val active = cm?.activeNetwork
                val props = active?.let { cm.getLinkProperties(it) }
                props?.dnsServers?.forEach { addr ->
                    val ip = addr.hostAddress
                    if (!ip.isNullOrBlank() && ip !in dnsList && !ip.contains('%')) {
                        dnsList.add(ip)
                    }
                }
            } catch (_: Exception) {
            }
            configured.forEach { d ->
                val clean = d.trim()
                if (clean.isNotEmpty() && clean !in dnsList) {
                    dnsList.add(clean)
                }
            }
            if (dnsList.isEmpty()) {
                dnsList.addAll(listOf("1.1.1.1", "8.8.8.8", "9.9.9.9"))
            }
            val arr = JSONArray()
            dnsList.forEach { arr.put(it) }
            NativeEngine.setDns(arr.toString())
        }
    }
}
