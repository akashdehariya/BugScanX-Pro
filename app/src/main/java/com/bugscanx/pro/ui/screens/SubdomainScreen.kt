package com.bugscanx.pro.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.bugscanx.pro.service.ScanForegroundService
import com.bugscanx.pro.service.ScanRepository
import com.bugscanx.pro.ui.components.GlassCard
import com.bugscanx.pro.ui.components.GradientActionButton
import com.bugscanx.pro.ui.components.LiveProgressCard
import com.bugscanx.pro.ui.components.MiniIconAction
import com.bugscanx.pro.ui.components.copyToClipboard
import com.bugscanx.pro.ui.theme.BgCardAlt
import com.bugscanx.pro.ui.theme.BorderGlow
import com.bugscanx.pro.ui.theme.NeonCyan
import com.bugscanx.pro.ui.theme.NeonGreen
import com.bugscanx.pro.ui.theme.NeonPurple
import com.bugscanx.pro.ui.theme.NeonRed
import com.bugscanx.pro.ui.theme.TextPrimary
import com.bugscanx.pro.ui.theme.TextSecondary
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun SubdomainScreen(onOpenScanner: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { AppPreferences(context) }
    val progress by ScanRepository.progress.collectAsState()
    val results by ScanRepository.subdomainResults.collectAsState()

    var domain by rememberSaveable { mutableStateOf("") }
    var passive by rememberSaveable { mutableStateOf(true) }
    var active by rememberSaveable { mutableStateOf(true) }
    var resolveIps by rememberSaveable { mutableStateOf(true) }
    var customWords by rememberSaveable { mutableStateOf("") }

    val wordlistPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                customWords = text
                val count = text.lines().count { it.isNotBlank() }
                Toast.makeText(context, "Loaded $count words", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(context, "Failed to read wordlist", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 100.dp),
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
                        "SUBDOMAIN ENUMERATION",
                        color = NeonCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        "Passive (crt.sh + HackerTarget + OTX) + Active Rust DNS brute-force",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )

                    OutlinedTextField(
                        value = domain,
                        onValueChange = { domain = it },
                        label = { Text("Root Domain (e.g. example.com)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkFieldColors()
                    )

                    ToggleRow("Passive Discovery (crt.sh, HT, OTX)", passive) { passive = it }
                    ToggleRow("Active DNS Brute-Force (Fast)", active) { active = it }
                    ToggleRow("Resolve IP Addresses", resolveIps) { resolveIps = it }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val wc = customWords.lines().count { it.isNotBlank() }
                        Text(
                            if (wc > 0) "Custom wordlist: $wc words" else "Using built-in high-value wordlist",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniIconAction(Icons.Rounded.FileOpen, "Load wordlist", NeonCyan) {
                                wordlistPicker.launch(arrayOf("text/plain", "*/*"))
                            }
                            if (wc > 0) {
                                MiniIconAction(Icons.Rounded.DeleteSweep, "Reset wordlist", NeonRed) {
                                    customWords = ""
                                }
                            }
                        }
                    }

                    GradientActionButton(
                        text = if (progress.isRunning) "ENUMERATING..." else "FIND SUBDOMAINS",
                        icon = Icons.Rounded.Radar,
                        enabled = !progress.isRunning && domain.trim().contains('.') && (passive || active),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        BugScanApp.applyDns(context, prefs.dnsServers)
                        val words = customWords.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        val cfg = JSONObject().apply {
                            put("domain", domain.trim())
                            put("passive", passive)
                            put("active", active)
                            put("resolve_ips", resolveIps)
                            put("concurrency", prefs.defaultConcurrency.coerceIn(20, 250))
                            put("timeout_ms", 4500)
                            put("custom_wordlist", JSONArray(words))
                        }
                        ScanForegroundService.startScan(
                            context,
                            ScanForegroundService.ACTION_START_SUBDOMAIN,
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
                    "FOUND (${results.size})",
                    color = NeonGreen,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniIconAction(Icons.Rounded.Send, "Send to Scanner", NeonGreen) {
                        val list = results.map { it.subdomain }.distinct()
                        if (list.isNotEmpty()) {
                            ScanRepository.sendHostsToScanner(list)
                            onOpenScanner()
                        }
                    }
                    MiniIconAction(Icons.Rounded.ContentCopy, "Copy all", NeonCyan) {
                        val text = results.map { it.subdomain }.distinct().joinToString("\n")
                        if (text.isNotEmpty()) copyToClipboard(context, "subdomains", text)
                    }
                    MiniIconAction(Icons.Rounded.Share, "Export TXT", NeonPurple) {
                        val text = results.joinToString("\n") {
                            if (it.ip.isNotBlank()) "${it.subdomain} | ${it.ip} | ${it.source}" else "${it.subdomain} | ${it.source}"
                        }
                        if (text.isNotEmpty()) FileToolkit.saveAndShare(context, text, "subdomains")
                    }
                }
            }
        }

        if (results.isEmpty()) {
            item {
                GlassCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (progress.isRunning) "Searching passive APIs & DNS..." else "Enter a domain to discover subdomains.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            itemsIndexed(results, key = { idx, it -> "${idx}_${it.subdomain}" }) { _, sub ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { copyToClipboard(context, "sub", sub.subdomain) },
                    shape = RoundedCornerShape(12.dp),
                    color = BgCardAlt,
                    border = BorderStroke(1.dp, BorderGlow.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                sub.subdomain,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (sub.ip.isNotBlank()) {
                                Text(
                                    sub.ip,
                                    color = NeonCyan,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = NeonPurple.copy(alpha = 0.16f)
                        ) {
                            Text(
                                sub.source,
                                color = NeonPurple,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = NeonGreen,
                checkedTrackColor = NeonGreen.copy(alpha = 0.35f)
            )
        )
    }
}
