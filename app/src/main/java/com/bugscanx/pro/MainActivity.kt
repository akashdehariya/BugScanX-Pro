package com.bugscanx.pro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.bugscanx.pro.service.ScanForegroundService
import com.bugscanx.pro.service.ScanRepository
import com.bugscanx.pro.ui.components.MiniIconAction
import com.bugscanx.pro.ui.components.WakeLockPill
import com.bugscanx.pro.ui.components.openUrl
import com.bugscanx.pro.ui.screens.NetworkScreen
import com.bugscanx.pro.ui.screens.ScannerScreen
import com.bugscanx.pro.ui.screens.SettingsScreen
import com.bugscanx.pro.ui.screens.SubdomainScreen
import com.bugscanx.pro.ui.screens.ToolkitScreen
import com.bugscanx.pro.ui.theme.BgObsidian
import com.bugscanx.pro.ui.theme.BgSurface
import com.bugscanx.pro.ui.theme.BorderGlow
import com.bugscanx.pro.ui.theme.BugScanXTheme
import com.bugscanx.pro.ui.theme.NeonCyan
import com.bugscanx.pro.ui.theme.NeonGreen
import com.bugscanx.pro.ui.theme.TextPrimary
import com.bugscanx.pro.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {
    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            BugScanXTheme {
                BugScanXRoot(
                    onBackWhileScanning = {
                        // Move app to background instead of killing scan!
                        moveTaskToBack(true)
                        Toast.makeText(
                            this,
                            "Scan running in background (WakeLock active)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }
        }
    }
}

private data class NavTab(val label: String, val icon: ImageVector)

@Composable
private fun BugScanXRoot(onBackWhileScanning: () -> Unit) {
    val context = LocalContext.current
    val progress by ScanRepository.progress.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val tabs = listOf(
        NavTab("Scanner", Icons.Rounded.Bolt),
        NavTab("Subdomain", Icons.Rounded.Radar),
        NavTab("Network", Icons.Rounded.Hub),
        NavTab("Tools", Icons.Rounded.Build),
        NavTab("Settings", Icons.Rounded.Settings)
    )

    // Never kill active scan on Back press!
    BackHandler(enabled = progress.isRunning || selectedTab != 0) {
        if (selectedTab != 0) {
            selectedTab = 0
        } else {
            onBackWhileScanning()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgObsidian)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(
                                Brush.linearGradient(listOf(NeonCyan, NeonGreen)),
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = BgObsidian,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "BugScanX Pro",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            "RUST TOKIO ENGINE",
                            color = NeonCyan,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WakeLockPill(
                        active = progress.wakeLockHeld,
                        onClick = {
                            if (progress.isRunning) {
                                ScanForegroundService.sendAction(
                                    context,
                                    ScanForegroundService.ACTION_TOGGLE_WAKELOCK
                                )
                            } else {
                                Toast.makeText(
                                    context,
                                    "WakeLock auto-engages when a scan starts",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    )
                    MiniIconAction(
                        icon = Icons.Rounded.Language,
                        contentDescription = "Developer Website",
                        tint = NeonCyan
                    ) {
                        openUrl(context, BugScanApp.WEBSITE_URL)
                    }
                }
            }

            // Content area
            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    0 -> ScannerScreen()
                    1 -> SubdomainScreen(onOpenScanner = { selectedTab = 0 })
                    2 -> NetworkScreen(onOpenScanner = { selectedTab = 0 })
                    3 -> ToolkitScreen(onOpenScanner = { selectedTab = 0 })
                    else -> SettingsScreen()
                }
            }
        }

        // Floating pill bottom navigation bar
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = BgSurface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, BorderGlow.copy(alpha = 0.8f)),
            shadowElevation = 12.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val selected = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                color = if (selected) NeonCyan.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .clickable { selectedTab = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) NeonCyan else TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = tab.label,
                                color = if (selected) NeonCyan else TextSecondary,
                                fontSize = 9.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
