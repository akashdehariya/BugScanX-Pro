package com.bugscanx.pro.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.bugscanx.pro.MainActivity
import com.bugscanx.pro.data.ActiveScanType
import com.bugscanx.pro.data.AppPreferences
import com.bugscanx.pro.data.HostScanResult
import com.bugscanx.pro.data.PortScanResult
import com.bugscanx.pro.data.ScanProgressState
import com.bugscanx.pro.data.SubdomainResult
import com.bugscanx.pro.engine.NativeEngine
import com.bugscanx.pro.engine.ScanCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.Locale

object ScanRepository {
    private val _progress = MutableStateFlow(ScanProgressState())
    val progress: StateFlow<ScanProgressState> = _progress.asStateFlow()

    private val _hostResults = MutableStateFlow<List<HostScanResult>>(emptyList())
    val hostResults: StateFlow<List<HostScanResult>> = _hostResults.asStateFlow()

    private val _portResults = MutableStateFlow<List<PortScanResult>>(emptyList())
    val portResults: StateFlow<List<PortScanResult>> = _portResults.asStateFlow()

    private val _subdomainResults = MutableStateFlow<List<SubdomainResult>>(emptyList())
    val subdomainResults: StateFlow<List<SubdomainResult>> = _subdomainResults.asStateFlow()

    // Draft host input to allow 1-tap "Send to Scanner" from Subdomains / Reverse IP / Toolkit
    private val _pendingScannerHosts = MutableStateFlow<String?>(null)
    val pendingScannerHosts: StateFlow<String?> = _pendingScannerHosts.asStateFlow()

    private val hostBuffer = Collections.synchronizedList(mutableListOf<HostScanResult>())
    private val portBuffer = Collections.synchronizedList(mutableListOf<PortScanResult>())
    private val subBuffer = Collections.synchronizedList(mutableListOf<SubdomainResult>())

    @Volatile
    var lastScanStartMs: Long = 0L

    fun sendHostsToScanner(hosts: List<String>) {
        if (hosts.isNotEmpty()) {
            _pendingScannerHosts.value = hosts.joinToString("\n")
        }
    }

    fun consumePendingScannerHosts() {
        _pendingScannerHosts.value = null
    }

    fun clearHostResults() {
        hostBuffer.clear()
        _hostResults.value = emptyList()
    }

    fun clearPortResults() {
        portBuffer.clear()
        _portResults.value = emptyList()
    }

    fun clearSubdomainResults() {
        subBuffer.clear()
        _subdomainResults.value = emptyList()
    }

    fun addHostResult(r: HostScanResult) {
        if (hostBuffer.size < 10000) hostBuffer.add(r)
    }

    fun addPortResult(r: PortScanResult) {
        if (portBuffer.size < 5000) portBuffer.add(r)
    }

    fun addSubdomainResult(r: SubdomainResult) {
        if (subBuffer.size < 10000) subBuffer.add(r)
    }

    fun flushBuffers(type: ActiveScanType) {
        when (type) {
            ActiveScanType.HOST -> {
                synchronized(hostBuffer) {
                    _hostResults.value = hostBuffer.toList()
                }
            }
            ActiveScanType.PORT -> {
                synchronized(portBuffer) {
                    _portResults.value = portBuffer.sortedBy { it.port }
                }
            }
            ActiveScanType.SUBDOMAIN -> {
                synchronized(subBuffer) {
                    _subdomainResults.value = subBuffer.toList()
                }
            }
            ActiveScanType.NONE -> Unit
        }
    }

    fun updateProgress(transform: (ScanProgressState) -> ScanProgressState) {
        _progress.update(transform)
    }
}

class ScanForegroundService : Service() {
    companion object {
        const val CHANNEL_ID = "bugscanx_scan_channel"
        const val NOTIF_ID = 1001

        const val ACTION_START_HOST = "com.bugscanx.pro.START_HOST"
        const val ACTION_START_PORT = "com.bugscanx.pro.START_PORT"
        const val ACTION_START_SUBDOMAIN = "com.bugscanx.pro.START_SUBDOMAIN"
        const val ACTION_TOGGLE_PAUSE = "com.bugscanx.pro.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.bugscanx.pro.STOP"
        const val ACTION_TOGGLE_WAKELOCK = "com.bugscanx.pro.TOGGLE_WAKELOCK"
        const val EXTRA_CONFIG_JSON = "config_json"

        fun startScan(context: Context, action: String, configJson: String) {
            val intent = Intent(context, ScanForegroundService::class.java).apply {
                this.action = action
                putExtra(EXTRA_CONFIG_JSON, configJson)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, ScanForegroundService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var uiTickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var currentType: ActiveScanType = ActiveScanType.NONE
    private var lastNotifMs = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_HOST -> {
                val json = intent.getStringExtra(EXTRA_CONFIG_JSON) ?: return START_NOT_STICKY
                beginScan(ActiveScanType.HOST, json)
            }
            ACTION_START_PORT -> {
                val json = intent.getStringExtra(EXTRA_CONFIG_JSON) ?: return START_NOT_STICKY
                beginScan(ActiveScanType.PORT, json)
            }
            ACTION_START_SUBDOMAIN -> {
                val json = intent.getStringExtra(EXTRA_CONFIG_JSON) ?: return START_NOT_STICKY
                beginScan(ActiveScanType.SUBDOMAIN, json)
            }
            ACTION_TOGGLE_PAUSE -> {
                val currentlyPaused = ScanRepository.progress.value.isPaused
                val next = !currentlyPaused
                NativeEngine.setPaused(next)
                ScanRepository.updateProgress {
                    it.copy(
                        isPaused = next,
                        statusMessage = if (next) "Paused" else "Scanning..."
                    )
                }
                updateNotification(force = true)
            }
            ACTION_TOGGLE_WAKELOCK -> {
                if (wakeLock?.isHeld == true) releaseLocks() else acquireLocks()
                updateNotification(force = true)
            }
            ACTION_STOP -> {
                NativeEngine.stop()
                ScanRepository.updateProgress {
                    it.copy(isPaused = false, statusMessage = "Stopping...")
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun beginScan(type: ActiveScanType, configJson: String) {
        NativeEngine.stop()
        currentType = type
        when (type) {
            ActiveScanType.HOST -> ScanRepository.clearHostResults()
            ActiveScanType.PORT -> ScanRepository.clearPortResults()
            ActiveScanType.SUBDOMAIN -> ScanRepository.clearSubdomainResults()
            ActiveScanType.NONE -> Unit
        }

        val prefs = AppPreferences(this)
        if (prefs.autoWakeLock) {
            acquireLocks()
        } else {
            releaseLocks()
        }

        ScanRepository.lastScanStartMs = System.currentTimeMillis()
        ScanRepository.updateProgress {
            ScanProgressState(
                activeType = type,
                isRunning = true,
                isPaused = false,
                wakeLockHeld = wakeLock?.isHeld == true,
                wifiLockHeld = wifiLock?.isHeld == true,
                done = 0,
                total = 0,
                working = 0,
                speedPerSec = 0.0,
                elapsedSec = 0,
                statusMessage = "Running ${type.title}..."
            )
        }

        val notif = buildNotification(ScanRepository.progress.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        startUiTicker(type)

        val callback = object : ScanCallback {
            override fun onResult(json: String) {
                when (type) {
                    ActiveScanType.HOST -> HostScanResult.fromJson(json)?.let(ScanRepository::addHostResult)
                    ActiveScanType.PORT -> PortScanResult.fromJson(json)?.let(ScanRepository::addPortResult)
                    ActiveScanType.SUBDOMAIN -> SubdomainResult.fromJson(json)?.let(ScanRepository::addSubdomainResult)
                    ActiveScanType.NONE -> Unit
                }
            }

            override fun onProgress(done: Int, total: Int, working: Int, speed: Double) {
                val elapsed = ((System.currentTimeMillis() - ScanRepository.lastScanStartMs) / 1000L).coerceAtLeast(0L)
                ScanRepository.updateProgress {
                    it.copy(
                        done = done,
                        total = total,
                        working = working,
                        speedPerSec = speed,
                        elapsedSec = elapsed
                    )
                }
                updateNotification(force = false)
            }

            override fun onDone(status: String) {
                uiTickerJob?.cancel()
                ScanRepository.flushBuffers(type)
                val elapsed = ((System.currentTimeMillis() - ScanRepository.lastScanStartMs) / 1000L).coerceAtLeast(0L)
                val label = when (status) {
                    "completed" -> "Completed (${elapsed}s)"
                    "stopped" -> "Stopped"
                    "native_unavailable" -> "Native engine missing"
                    else -> status
                }
                ScanRepository.updateProgress {
                    it.copy(
                        isRunning = false,
                        isPaused = false,
                        elapsedSec = elapsed,
                        statusMessage = label
                    )
                }
                releaseLocks()
                showFinishedNotification(type, label, ScanRepository.progress.value.working)
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }

        when (type) {
            ActiveScanType.HOST -> NativeEngine.startHostScan(configJson, callback)
            ActiveScanType.PORT -> NativeEngine.startPortScan(configJson, callback)
            ActiveScanType.SUBDOMAIN -> NativeEngine.startSubdomainScan(configJson, callback)
            ActiveScanType.NONE -> Unit
        }
    }

    private fun startUiTicker(type: ActiveScanType) {
        uiTickerJob?.cancel()
        uiTickerJob = scope.launch {
            while (isActive) {
                delay(220)
                ScanRepository.flushBuffers(type)
                val elapsed = ((System.currentTimeMillis() - ScanRepository.lastScanStartMs) / 1000L).coerceAtLeast(0L)
                ScanRepository.updateProgress {
                    if (it.isRunning) it.copy(elapsedSec = elapsed) else it
                }
            }
        }
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BugScanXPro::ScanWakeLock")
                    .apply { setReferenceCounted(false) }
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L) // up to 4 hours safety timeout
            }
        } catch (_: Exception) {
        }

        try {
            val prefs = AppPreferences(this)
            if (prefs.wifiLockEnabled) {
                if (wifiLock == null) {
                    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wifiLock = wm.createWifiLock(mode, "BugScanXPro::WifiLock")
                        .apply { setReferenceCounted(false) }
                }
                if (wifiLock?.isHeld != true) {
                    wifiLock?.acquire()
                }
            }
        } catch (_: Exception) {
        }

        ScanRepository.updateProgress {
            it.copy(
                wakeLockHeld = wakeLock?.isHeld == true,
                wifiLockHeld = wifiLock?.isHeld == true
            )
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
        ScanRepository.updateProgress {
            it.copy(wakeLockHeld = false, wifiLockHeld = false)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "BugScanX Background Scanner",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps scans alive in background with WakeLock"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: ScanProgressState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPending = PendingIntent.getService(
            this, 1,
            Intent(this, ScanForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pausePending = PendingIntent.getService(
            this, 2,
            Intent(this, ScanForegroundService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val lockTag = if (state.wakeLockHeld) "🔒 WakeLock ON" else "WakeLock OFF"
        val speedStr = String.format(Locale.US, "%.0f/s", state.speedPerSec)
        val title = "${state.activeType.title} • ${if (state.isPaused) "Paused" else "Active"} ($lockTag)"
        val text = "${state.done}/${state.total}  •  Found: ${state.working}  •  $speedStr  •  ${state.elapsedSec}s"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, "Stop", stopPending)

        if (state.activeType == ActiveScanType.HOST) {
            builder.addAction(0, if (state.isPaused) "Resume" else "Pause", pausePending)
        }

        if (state.total > 0) {
            builder.setProgress(state.total, state.done.coerceAtMost(state.total), false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    private fun updateNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotifMs < 450) return
        lastNotifMs = now
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(ScanRepository.progress.value))
    }

    private fun showFinishedNotification(type: ActiveScanType, label: String, found: Int) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("${type.title} — $label")
            .setContentText("Working / Found: $found • Tap to view results")
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setSilent(true)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, notif)
    }

    override fun onDestroy() {
        uiTickerJob?.cancel()
        releaseLocks()
        scope.cancel()
        super.onDestroy()
    }
}
