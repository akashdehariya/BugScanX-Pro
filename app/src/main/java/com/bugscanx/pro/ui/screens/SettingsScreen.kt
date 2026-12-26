package com.bugscanx.pro.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bugscanx.pro.BugScanApp
import com.bugscanx.pro.BuildConfig
import com.bugscanx.pro.data.AppPreferences
import com.bugscanx.pro.engine.NativeEngine
import com.bugscanx.pro.ui.components.GlassCard
import com.bugscanx.pro.ui.components.GradientActionButton
import com.bugscanx.pro.ui.components.openUrl
import com.bugscanx.pro.ui.theme.BorderGlow
import com.bugscanx.pro.ui.theme.NeonAmber
import com.bugscanx.pro.ui.theme.NeonCyan
import com.bugscanx.pro.ui.theme.NeonGreen
import com.bugscanx.pro.ui.theme.NeonPurple
import com.bugscanx.pro.ui.theme.TextPrimary
import com.bugscanx.pro.ui.theme.TextSecondary

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPreferences(context) }

    var autoWakeLock by remember { mutableStateOf(prefs.autoWakeLock) }
    var wifiLock by remember { mutableStateOf(prefs.wifiLockEnabled) }
    var dnsInput by remember { mutableStateOf(prefs.dnsServersRaw) }
    var userAgent by remember { mutableStateOf(prefs.userAgent) }

    val pm = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var ignoringBattery by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                pm.isIgnoringBatteryOptimizations(context.packageName)
            } else {
                true
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Developer Website Card (prominently linked)
        item {
            GlassCard(
                borderColor = NeonCyan,
                modifier = Modifier.clickable { openUrl(context, BugScanApp.WEBSITE_URL) }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "DEVELOPER WEBSITE",
                                    color = NeonCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    "Akash Dehariya",
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Icon(Icons.Rounded.OpenInNew, contentDescription = "Open website", tint = NeonGreen)
                    }
                    Text(
                        BugScanApp.WEBSITE_URL,
                        color = NeonGreen,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    GradientActionButton(
                        text = "VISIT WEBSITE",
                        icon = Icons.Rounded.Language,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        openUrl(context, BugScanApp.WEBSITE_URL)
                    }
                }
            }
        }

        // WakeLock & Background Persistence Card
        item {
            GlassCard(borderColor = NeonGreen) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "WAKELOCK & BACKGROUND ENGINE",
                        color = NeonGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        "बैक दबाने या स्क्रीन बंद होने पर भी स्कैनिंग बंद नहीं होगी (Foreground Service + Partial WakeLock + WifiLock).",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto CPU WakeLock", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("Keeps CPU awake during active scans", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = autoWakeLock,
                            onCheckedChange = {
                                autoWakeLock = it
                                prefs.autoWakeLock = it
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = NeonGreen)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Low-Latency WifiLock", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text("Prevents Wi-Fi sleep while scanning", color = TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = wifiLock,
                            onCheckedChange = {
                                wifiLock = it
                                prefs.wifiLockEnabled = it
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = NeonCyan)
                        )
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        if (ignoringBattery) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Battery Optimization Disabled (Best!)", color = NeonGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                onClick = {
                                    try {
                                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                        context.startActivity(intent)
                                        ignoringBattery = pm.isIgnoringBatteryOptimizations(context.packageName)
                                    } catch (_: Exception) {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonAmber, contentColor = Color(0xFF1A1000))
                            ) {
                                Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Allow Unrestricted Background", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // DNS & HTTP defaults
        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "FAST DNS & HTTP DEFAULTS",
                        color = NeonPurple,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    OutlinedTextField(
                        value = dnsInput,
                        onValueChange = { dnsInput = it },
                        label = { Text("DNS Servers (comma-separated)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkFieldColors()
                    )
                    OutlinedTextField(
                        value = userAgent,
                        onValueChange = { userAgent = it },
                        label = { Text("Default User-Agent", fontSize = 11.sp) },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkFieldColors()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                prefs.dnsServersRaw = dnsInput
                                prefs.userAgent = userAgent
                                BugScanApp.applyDns(context, prefs.dnsServers)
                                Toast.makeText(context, "Saved & applied DNS!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NeonCyan)
                        ) { Text("Save Settings", color = NeonCyan, fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = {
                                NativeEngine.clearDnsCache()
                                Toast.makeText(context, "DNS cache cleared", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BorderGlow)
                        ) { Text("Clear DNS Cache", color = TextPrimary) }
                    }
                }
            }
        }

        // Engine Info
        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Memory, contentDescription = null, tint = NeonCyan)
                        Spacer(Modifier.width(6.dp))
                        Text("ENGINE INFO", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Text("App: BugScanX Pro v${BuildConfig.VERSION_NAME}", color = TextPrimary, fontSize = 12.sp)
                    Text("Core: ${NativeEngine.version()}", color = NeonGreen, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text(
                        "Native Loaded: ${if (NativeEngine.isLoaded) "YES (Zero-GC Async I/O)" else "NO"}",
                        color = if (NativeEngine.isLoaded) NeonGreen else NeonAmber,
                        fontSize = 12.sp
                    )
                    Text("Notice: Only scan networks and hosts you own or have permission to test.", color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}
