package com.bugscanx.pro.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bugscanx.pro.BugScanApp
import com.bugscanx.pro.data.AppPreferences
import com.bugscanx.pro.data.FileToolkit
import com.bugscanx.pro.data.HostScanResult
import com.bugscanx.pro.data.ScanMode
import com.bugscanx.pro.service.ScanForegroundService
import com.bugscanx.pro.service.ScanRepository
import com.bugscanx.pro.ui.components.GlassCard
import com.bugscanx.pro.ui.components.GradientActionButton
import com.bugscanx.pro.ui.components.LiveProgressCard
import com.bugscanx.pro.ui.components.MiniIconAction
import com.bugscanx.pro.ui.components.StatusBadge
import com.bugscanx.pro.ui.components.copyToClipboard
import com.bugscanx.pro.ui.theme.BgCardAlt
import com.bugscanx.pro.ui.theme.BorderGlow
import com.bugscanx.pro.ui.theme.NeonAmber
import com.bugscanx.pro.ui.theme.NeonCyan
import com.bugscanx.pro.ui.theme.NeonGreen
import com.bugscanx.pro.ui.theme.NeonPurple
import com.bugscanx.pro.ui.theme.NeonRed
import com.bugscanx.pro.ui.theme.TextMuted
import com.bugscanx.pro.ui.theme.TextPrimary
import com.bugscanx.pro.ui.theme.TextSecondary
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun ScannerScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences(context) }
    val progress by ScanRepository.progress.collectAsState()
    val results by ScanRepository.hostResults.collectAsState()
    val pendingHosts by ScanRepository.pendingScannerHosts.collectAsState()

    var hostsInput by rememberSaveable { mutableStateOf("") }
    var selectedMode by rememberSaveable { mutableStateOf(ScanMode.DIRECT_NON_302) }
    var selectedMethod by rememberSaveable { mutableStateOf("HEAD") }
    var portsInput by rememberSaveable { mutableStateOf("80,443") }
    var concurrency by rememberSaveable { mutableFloatStateOf(prefs.defaultConcurrency.toFloat()) }
    var timeoutMs by rememberSaveable { mutableFloatStateOf(prefs.defaultTimeoutMs.toFloat()) }
    var onlyWorking by rememberSaveable { mutableStateOf(true) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var customSni by rememberSaveable { mutableStateOf("") }
    var proxyHost by rememberSaveable { mutableStateOf("") }
    var proxyPort by rememberSaveable { mutableStateOf("") }
    var customPayload by rememberSaveable {
        mutableStateOf("GET / HTTP/1.1[crlf]Host: [host][crlf]Connection: Upgrade[crlf]Upgrade: websocket[crlf][crlf]")
    }
    var resultFilter by rememberSaveable { mutableStateOf("ALL") }

    LaunchedEffect(pendingHosts) {
        val incoming = pendingHosts
        if (!incoming.isNullOrBlank()) {
            hostsInput = incoming
            ScanRepository.consumePendingScannerHosts()
            Toast.makeText(context, "Hosts loaded into Scanner", Toast.LENGTH_SHORT).show()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                hostsInput = text
                val lines = text.lines().count { it.isNotBlank() }
                Toast.makeText(context, "Loaded $lines lines", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(context, "Failed to read file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val filteredResults = remember(results, resultFilter) {
        when (resultFilter) {
            "WORKING" -> results.filter { it.working }
            "200" -> results.filter { it.statusCode in 200..299 }
            "101" -> results.filter { it.statusCode == 101 }
            "3XX" -> results.filter { it.statusCode in 300..399 }
            "4XX" -> results.filter { it.statusCode in 400..499 }
            "ERR" -> results.filter { !it.working }
            else -> results
        }
    }

    val methods = listOf("HEAD", "GET", "POST", "OPTIONS", "PUT", "DELETE")
    val hostCount = remember(hostsInput) { hostsInput.lines().count { it.isNotBlank() } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live progress & WakeLock card
        item {
            LiveProgressCard(
                progress = progress,
                onPauseToggle = {
                    ScanForegroundService.sendAction(context, ScanForegroundService.ACTION_TOGGLE_PAUSE)
                },
                onStop = {
                    ScanForegroundService.sendAction(context, ScanForegroundService.ACTION_STOP)
                },
                onWakeLockToggle = {
                    ScanForegroundService.sendAction(context, ScanForegroundService.ACTION_TOGGLE_WAKELOCK)
                }
            )
        }

        // Hosts input card
        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "TARGET HOSTS / CIDR",
                                color = NeonCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                "$hostCount hosts ready (supports CIDR like 104.16.0.0/24)",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniIconAction(Icons.Rounded.FileOpen, "Load .txt", NeonCyan) {
                                filePicker.launch(arrayOf("text/plain", "*/*"))
                            }
                            MiniIconAction(Icons.Rounded.DeleteSweep, "Clear", NeonRed) {
                                hostsInput = ""
                            }
                        }
                    }

                    OutlinedTextField(
                        value = hostsInput,
                        onValueChange = { hostsInput = it },
                        placeholder = {
                            Text(
                                "example.com\ncdn.example.com\n104.16.0.0/28",
                                color = TextMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = TextPrimary
                        ),
                        colors = darkFieldColors()
                    )

                    // Scan modes horizontal strip
                    Text(
                        "SCAN MODE",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScanMode.entries.forEach { mode ->
                            val selected = selectedMode == mode
                            FilterChip(
                                selected = selected,
                                onClick = { selectedMode = mode },
                                label = {
                                    Text(
                                        mode.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = NeonCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = NeonCyan,
                                    containerColor = BgCardAlt,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = BorderGlow,
                                    selectedBorderColor = NeonCyan
                                )
                            )
                        }
                    }

                    // Ports + Method row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = portsInput,
                            onValueChange = { portsInput = it },
                            label = { Text("Ports", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = TextPrimary
                            ),
                            colors = darkFieldColors()
                        )
                        Row(
                            modifier = Modifier
                                .weight(1.3f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            methods.forEach { m ->
                                val active = selectedMethod == m
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) NeonGreen.copy(alpha = 0.2f) else BgCardAlt,
                                    border = BorderStroke(
                                        1.dp,
                                        if (active) NeonGreen else BorderGlow
                                    ),
                                    modifier = Modifier.clickable { selectedMethod = m }
                                ) {
                                    Text(
                                        m,
                                        color = if (active) NeonGreen else TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Speed & Timeout sliders
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Concurrency (Rust Tasks)", color = TextSecondary, fontSize = 11.sp)
                            Text(
                                "${concurrency.toInt()} parallel",
                                color = NeonCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Slider(
                            value = concurrency,
                            onValueChange = { concurrency = it },
                            valueRange = 10f..400f,
                            colors = SliderDefaults.colors(
                                thumbColor = NeonCyan,
                                activeTrackColor = NeonCyan,
                                inactiveTrackColor = BgCardAlt
                            )
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Timeout", color = TextSecondary, fontSize = 11.sp)
                            Text(
                                "${timeoutMs.toInt()} ms",
                                color = NeonAmber,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Slider(
                            value = timeoutMs,
                            onValueChange = { timeoutMs = it },
                            valueRange = 500f..10000f,
                            colors = SliderDefaults.colors(
                                thumbColor = NeonAmber,
                                activeTrackColor = NeonAmber,
                                inactiveTrackColor = BgCardAlt
                            )
                        )
                    }

                    // Toggles row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = onlyWorking,
                                onCheckedChange = { onlyWorking = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = NeonGreen,
                                    checkedTrackColor = NeonGreen.copy(alpha = 0.35f)
                                )
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Only Working", color = TextPrimary, fontSize = 12.sp)
                        }
                        TextButton(onClick = { showAdvanced = !showAdvanced }) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp), tint = NeonPurple)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (showAdvanced) "Hide Advanced" else "SNI / Proxy / Payload",
                                color = NeonPurple,
                                fontSize = 12.sp
                            )
                        }
                    }

                    if (showAdvanced || selectedMode == ScanMode.CUSTOM_PAYLOAD) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customSni,
                                onValueChange = { customSni = it },
                                label = { Text("Custom SNI (optional)", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = darkFieldColors()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = proxyHost,
                                    onValueChange = { proxyHost = it },
                                    label = { Text("Target/Proxy IP", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(2f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = darkFieldColors()
                                )
                                OutlinedTextField(
                                    value = proxyPort,
                                    onValueChange = { proxyPort = it },
                                    label = { Text("Port", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = darkFieldColors()
                                )
                            }
                            if (selectedMode == ScanMode.CUSTOM_PAYLOAD) {
                                OutlinedTextField(
                                    value = customPayload,
                                    onValueChange = { customPayload = it },
                                    label = { Text("Payload ([host] [crlf] [method] [ua])", fontSize = 11.sp) },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    textStyle = androidx.compose.ui.text.TextStyle(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = TextPrimary
                                    ),
                                    colors = darkFieldColors()
                                )
                            }
                        }
                    }

                    GradientActionButton(
                        text = if (progress.isRunning) "SCAN IN PROGRESS..." else "START ULTRA-FAST SCAN",
                        icon = Icons.Rounded.Bolt,
                        enabled = !progress.isRunning && hostCount > 0,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val hosts = hostsInput.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        val ports = FileToolkit.parsePorts(portsInput).ifEmpty { listOf(80, 443) }
                        BugScanApp.applyDns(context, prefs.dnsServers)
                        val cfg = JSONObject().apply {
                            put("hosts", JSONArray(hosts))
                            put("mode", selectedMode.id)
                            put("method", selectedMethod)
                            put("ports", JSONArray(ports))
                            put("concurrency", concurrency.toInt())
                            put("timeout_ms", timeoutMs.toInt())
                            put("custom_sni", customSni.trim().ifEmpty { JSONObject.NULL })
                            put("proxy_host", proxyHost.trim().ifEmpty { JSONObject.NULL })
                            put("proxy_port", proxyPort.trim().toIntOrNull() ?: JSONObject.NULL)
                            put("custom_payload", customPayload.ifEmpty { JSONObject.NULL })
                            put("user_agent", prefs.userAgent)
                            put("only_working", onlyWorking)
                        }
                        ScanForegroundService.startScan(
                            context,
                            ScanForegroundService.ACTION_START_HOST,
                            cfg.toString()
                        )
                    }
                }
            }
        }

        // Results header & filters
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "RESULTS (${filteredResults.size})",
                        color = NeonGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniIconAction(Icons.Rounded.ContentCopy, "Copy Hosts", NeonCyan) {
                            val text = filteredResults.map { it.host }.distinct().joinToString("\n")
                            if (text.isNotEmpty()) copyToClipboard(context, "hosts", text)
                        }
                        MiniIconAction(Icons.Rounded.Share, "Export TXT", NeonGreen) {
                            val content = filteredResults.joinToString("\n") { it.toExportLine() }
                            if (content.isNotEmpty()) FileToolkit.saveAndShare(context, content, "host_scan")
                        }
                        MiniIconAction(Icons.Rounded.DeleteSweep, "Clear", NeonRed) {
                            ScanRepository.clearHostResults()
                        }
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL", "WORKING", "200", "101", "3XX", "4XX", "ERR").forEach { tag ->
                        val active = resultFilter == tag
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (active) NeonCyan.copy(alpha = 0.2f) else BgCardAlt,
                            border = BorderStroke(1.dp, if (active) NeonCyan else BorderGlow),
                            modifier = Modifier.clickable { resultFilter = tag }
                        ) {
                            Text(
                                tag,
                                color = if (active) NeonCyan else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        if (filteredResults.isEmpty()) {
            item {
                GlassCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (progress.isRunning) "Scanning in Rust native engine..." else "No results yet. Paste hosts and tap START.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            itemsIndexed(
                filteredResults.take(500),
                key = { idx, it -> "${idx}_${it.host}:${it.port}:${it.statusCode}" }
            ) { _, item ->
                HostResultRow(item) {
                    copyToClipboard(context, "host", item.toExportLine())
                }
            }
        }
    }
}

@Composable
private fun HostResultRow(item: HostScanResult, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = BgCardAlt,
        border = BorderStroke(
            1.dp,
            if (item.working) NeonGreen.copy(alpha = 0.35f) else BorderGlow.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${item.host}:${item.port}",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${item.latencyMs}ms",
                    color = if (item.latencyMs < 250) NeonGreen else NeonAmber,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(6.dp))
                StatusBadge(item.statusCode, item.working)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.ip.isNotBlank()) {
                    Text(item.ip, color = NeonCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
                if (item.server.isNotBlank()) {
                    Text(
                        item.server,
                        color = NeonPurple,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (item.tlsVersion.isNotBlank()) {
                    Text(item.tlsVersion, color = NeonGreen, fontSize = 10.sp)
                }
            }
            if (item.certCn.isNotBlank() || item.location.isNotBlank() || item.note.isNotBlank()) {
                Text(
                    text = buildString {
                        if (item.certCn.isNotBlank()) append("CN: ${item.certCn}  ")
                        if (item.location.isNotBlank()) append("→ ${item.location}  ")
                        if (item.note.isNotBlank()) append(item.note)
                    }.trim(),
                    color = TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun darkFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = BorderGlow,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedLabelColor = NeonCyan,
    unfocusedLabelColor = TextSecondary,
    cursorColor = NeonCyan
)
