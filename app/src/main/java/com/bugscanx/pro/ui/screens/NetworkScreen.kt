package com.bugscanx.pro.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bugscanx.pro.BugScanApp
import com.bugscanx.pro.data.AppPreferences
import com.bugscanx.pro.data.CidrInfoResult
import com.bugscanx.pro.data.FileToolkit
import com.bugscanx.pro.data.InspectResult
import com.bugscanx.pro.data.ReverseIpResult
import com.bugscanx.pro.engine.NativeEngine
import com.bugscanx.pro.service.ScanForegroundService
import com.bugscanx.pro.service.ScanRepository
import com.bugscanx.pro.ui.components.GlassCard
import com.bugscanx.pro.ui.components.GradientActionButton
import com.bugscanx.pro.ui.components.LiveProgressCard
import com.bugscanx.pro.ui.components.MiniIconAction
import com.bugscanx.pro.ui.components.copyToClipboard
import com.bugscanx.pro.ui.theme.BgCardAlt
import com.bugscanx.pro.ui.theme.BorderGlow
import com.bugscanx.pro.ui.theme.NeonAmber
import com.bugscanx.pro.ui.theme.NeonCyan
import com.bugscanx.pro.ui.theme.NeonGreen
import com.bugscanx.pro.ui.theme.NeonPurple
import com.bugscanx.pro.ui.theme.NeonRed
import com.bugscanx.pro.ui.theme.TextPrimary
import com.bugscanx.pro.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun NetworkScreen(onOpenScanner: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Port Scan", "SSL & DNS", "Rev IP / CIDR")

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEachIndexed { idx, label ->
                val selected = tab == idx
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { tab = idx },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) NeonCyan.copy(alpha = 0.18f) else BgCardAlt,
                    border = BorderStroke(1.dp, if (selected) NeonCyan else BorderGlow)
                ) {
                    Text(
                        text = label,
                        color = if (selected) NeonCyan else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 10.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }

        when (tab) {
            0 -> PortScanPane()
            1 -> SslDnsPane()
            else -> ReverseIpCidrPane(onOpenScanner)
        }
    }
}

@Composable
private fun PortScanPane() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences(context) }
    val progress by ScanRepository.progress.collectAsState()
    val results by ScanRepository.portResults.collectAsState()

    var target by rememberSaveable { mutableStateOf("") }
    var portsSpec by rememberSaveable {
        mutableStateOf("21,22,53,80,443,1080,1194,2052,2053,2082,2083,2086,2087,2095,2096,3128,8000,8080,8443,8880,8888,9000")
    }
    var grabBanner by rememberSaveable { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LiveProgressCard(
                progress = progress,
                onPauseToggle = null,
                onStop = { ScanForegroundService.sendAction(context, ScanForegroundService.ACTION_STOP) },
                onWakeLockToggle = { ScanForegroundService.sendAction(context, ScanForegroundService.ACTION_TOGGLE_WAKELOCK) }
            )
        }

        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "FAST PORT SCANNER",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    OutlinedTextField(
                        value = target,
                        onValueChange = { target = it },
                        label = { Text("Host or IP", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkFieldColors()
                    )
                    OutlinedTextField(
                        value = portsSpec,
                        onValueChange = { portsSpec = it },
                        label = { Text("Ports (comma or range e.g. 1-1024)", fontSize = 11.sp) },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextPrimary
                        ),
                        colors = darkFieldColors()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { portsSpec = "22,53,80,443,2052,2053,2082,2083,2086,2087,2095,2096,3128,8080,8443,8880" },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderGlow)
                        ) { Text("Tunneling", color = NeonCyan, fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = { portsSpec = "1-1024" },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderGlow)
                        ) { Text("Top 1024", color = NeonGreen, fontSize = 11.sp) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Banner Grabbing", color = TextPrimary, fontSize = 12.sp)
                        Switch(
                            checked = grabBanner,
                            onCheckedChange = { grabBanner = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = NeonGreen)
                        )
                    }
                    GradientActionButton(
                        text = if (progress.isRunning) "SCANNING..." else "SCAN PORTS",
                        icon = Icons.Rounded.Lan,
                        enabled = !progress.isRunning && target.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val ports = FileToolkit.parsePorts(portsSpec)
                        if (ports.isEmpty()) {
                            Toast.makeText(context, "Enter valid ports", Toast.LENGTH_SHORT).show()
                            return@GradientActionButton
                        }
                        BugScanApp.applyDns(context, prefs.dnsServers)
                        val cfg = JSONObject().apply {
                            put("target", target.trim())
                            put("ports", JSONArray(ports))
                            put("concurrency", prefs.defaultConcurrency.coerceIn(20, 350))
                            put("timeout_ms", prefs.defaultTimeoutMs.coerceIn(400, 5000))
                            put("grab_banner", grabBanner)
                        }
                        ScanForegroundService.startScan(
                            context,
                            ScanForegroundService.ACTION_START_PORT,
                            cfg.toString()
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "OPEN PORTS (${results.size})",
                    color = NeonGreen,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                MiniIconAction(Icons.Rounded.Share, "Share", NeonGreen) {
                    val txt = results.joinToString("\n") { "${it.ip}:${it.port} (${it.service}) ${it.latencyMs}ms ${it.banner}" }
                    if (txt.isNotEmpty()) FileToolkit.saveAndShare(context, txt, "open_ports")
                }
            }
        }

        items(results, key = { it.port }) { p ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = BgCardAlt,
                border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "PORT ${p.port}  •  ${p.service}",
                            color = NeonGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text("${p.latencyMs}ms", color = NeonAmber, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    if (p.banner.isNotBlank()) {
                        Text(p.banner, color = TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
private fun SslDnsPane() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences(context) }
    val scope = rememberCoroutineScope()

    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("443") }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<InspectResult?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "SSL / TLS & DNS INSPECTOR",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("Domain or IP", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(2.2f),
                            shape = RoundedCornerShape(12.dp),
                            colors = darkFieldColors()
                        )
                        OutlinedTextField(
                            value = port,
                            onValueChange = { port = it },
                            label = { Text("Port", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = darkFieldColors()
                        )
                    }
                    GradientActionButton(
                        text = if (loading) "INSPECTING..." else "INSPECT SSL & DNS",
                        icon = Icons.Rounded.Security,
                        enabled = !loading && host.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        loading = true
                        BugScanApp.applyDns(context, prefs.dnsServers)
                        scope.launch {
                            val json = withContext(Dispatchers.IO) {
                                NativeEngine.inspectHost(
                                    host.trim(),
                                    port.trim().toIntOrNull() ?: 443,
                                    5000
                                )
                            }
                            result = InspectResult.fromJson(json)
                            loading = false
                        }
                    }
                }
            }
        }

        if (loading) {
            item {
                GlassCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = NeonCyan, strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Querying DNS & TLS handshake...", color = TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }

        result?.let { r ->
            item {
                GlassCard(borderColor = if (r.tlsOk) NeonGreen else NeonAmber) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (r.tlsOk) "TLS HANDSHAKE OK (${r.latencyMs}ms)" else "TLS / INFO",
                            color = if (r.tlsOk) NeonGreen else NeonRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        InfoLine("IP", r.ip)
                        if (r.ptr.isNotBlank()) InfoLine("PTR", r.ptr)
                        if (r.tlsVersion.isNotBlank()) InfoLine("TLS Version", r.tlsVersion)
                        if (r.cipherSuite.isNotBlank()) InfoLine("Cipher", r.cipherSuite)
                        if (r.alpn.isNotBlank()) InfoLine("ALPN", r.alpn)
                        if (r.subjectCn.isNotBlank()) InfoLine("Subject CN", r.subjectCn)
                        if (r.issuer.isNotBlank()) InfoLine("Issuer", r.issuer)
                        if (r.notAfter.isNotBlank()) InfoLine("Expires", "${r.notAfter} (${r.daysRemaining}d)")
                        if (r.sans.isNotEmpty()) InfoLine("SANs (${r.sans.size})", r.sans.take(20).joinToString(", "))
                        if (r.error.isNotBlank()) InfoLine("Error", r.error, NeonRed)
                    }
                }
            }

            item {
                GlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Dns, contentDescription = null, tint = NeonPurple)
                            Spacer(Modifier.width(6.dp))
                            Text("DNS RECORDS", color = NeonPurple, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        if (r.aRecords.isNotEmpty()) InfoLine("A", r.aRecords.joinToString("\n"))
                        if (r.aaaaRecords.isNotEmpty()) InfoLine("AAAA", r.aaaaRecords.joinToString("\n"))
                        if (r.cnameRecords.isNotEmpty()) InfoLine("CNAME", r.cnameRecords.joinToString("\n"))
                        if (r.nsRecords.isNotEmpty()) InfoLine("NS", r.nsRecords.joinToString("\n"))
                        if (r.mxRecords.isNotEmpty()) InfoLine("MX", r.mxRecords.joinToString("\n"))
                        if (r.txtRecords.isNotEmpty()) InfoLine("TXT", r.txtRecords.joinToString("\n"))
                        if (r.aRecords.isEmpty() && r.aaaaRecords.isEmpty() && r.cnameRecords.isEmpty() &&
                            r.nsRecords.isEmpty() && r.mxRecords.isEmpty() && r.txtRecords.isEmpty()
                        ) {
                            Text("No DNS records returned.", color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReverseIpCidrPane(onOpenScanner: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { AppPreferences(context) }
    val scope = rememberCoroutineScope()

    var revTarget by rememberSaveable { mutableStateOf("") }
    var revLoading by remember { mutableStateOf(false) }
    var revResult by remember { mutableStateOf<ReverseIpResult?>(null) }

    var cidrInput by rememberSaveable { mutableStateOf("104.16.0.0/24") }
    var cidrInfo by remember { mutableStateOf<CidrInfoResult?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Reverse IP card
        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "REVERSE IP LOOKUP",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    OutlinedTextField(
                        value = revTarget,
                        onValueChange = { revTarget = it },
                        label = { Text("IP Address or Domain", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkFieldColors()
                    )
                    GradientActionButton(
                        text = if (revLoading) "LOOKING UP..." else "FIND DOMAINS ON IP",
                        icon = Icons.Rounded.Hub,
                        enabled = !revLoading && revTarget.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        revLoading = true
                        BugScanApp.applyDns(context, prefs.dnsServers)
                        scope.launch {
                            val json = withContext(Dispatchers.IO) {
                                NativeEngine.reverseIp(revTarget.trim(), 8000)
                            }
                            revResult = ReverseIpResult.fromJson(json)
                            revLoading = false
                        }
                    }

                    revResult?.let { r ->
                        if (r.resolvedIp.isNotBlank()) InfoLine("Resolved IP", r.resolvedIp)
                        if (r.ptr.isNotBlank()) InfoLine("PTR", r.ptr)
                        if (r.error.isNotBlank()) InfoLine("Notice", r.error, NeonAmber)
                        if (r.domains.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Domains (${r.domains.size})", color = NeonGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    MiniIconAction(Icons.Rounded.Send, "Send to Scanner", NeonGreen) {
                                        ScanRepository.sendHostsToScanner(r.domains)
                                        onOpenScanner()
                                    }
                                    MiniIconAction(Icons.Rounded.ContentCopy, "Copy", NeonCyan) {
                                        copyToClipboard(context, "domains", r.domains.joinToString("\n"))
                                    }
                                }
                            }
                            r.domains.take(100).forEach { d ->
                                Text(
                                    d,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { copyToClipboard(context, "domain", d) }
                                        .padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // CIDR calculator & expander
        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "CIDR CALCULATOR & EXPANDER",
                        color = NeonPurple,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    OutlinedTextField(
                        value = cidrInput,
                        onValueChange = { cidrInput = it },
                        label = { Text("CIDR Block (e.g. 104.16.0.0/24)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkFieldColors()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GradientActionButton(
                            text = "CALCULATE",
                            icon = Icons.Rounded.Calculate,
                            modifier = Modifier.weight(1f)
                        ) {
                            val json = NativeEngine.cidrInfo(cidrInput.trim())
                            cidrInfo = CidrInfoResult.fromJson(json)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val json = withContext(Dispatchers.IO) {
                                        NativeEngine.expandCidr(cidrInput.trim(), 4096)
                                    }
                                    try {
                                        val arr = JSONArray(json)
                                        val ips = List(arr.length()) { arr.optString(it) }
                                        if (ips.isNotEmpty()) {
                                            ScanRepository.sendHostsToScanner(ips)
                                            onOpenScanner()
                                        }
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "Invalid CIDR", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, NeonGreen)
                        ) {
                            Text("Expand → Scan", color = NeonGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    cidrInfo?.let { info ->
                        if (info.error.isNotBlank()) {
                            InfoLine("Error", info.error, NeonRed)
                        } else {
                            InfoLine("Network", info.network)
                            InfoLine("Broadcast", info.broadcast)
                            InfoLine("Netmask", info.netmask)
                            InfoLine("Range", "${info.firstHost} - ${info.lastHost}")
                            InfoLine("Total IPs", "${info.totalIps} (Usable: ${info.usableHosts})")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = TextPrimary
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(value, color = valueColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}
