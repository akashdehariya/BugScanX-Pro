package com.bugscanx.pro.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bugscanx.pro.data.FileToolkit
import com.bugscanx.pro.service.ScanRepository
import com.bugscanx.pro.ui.components.GlassCard
import com.bugscanx.pro.ui.components.MiniIconAction
import com.bugscanx.pro.ui.components.copyToClipboard
import com.bugscanx.pro.ui.theme.BorderGlow
import com.bugscanx.pro.ui.theme.NeonAmber
import com.bugscanx.pro.ui.theme.NeonCyan
import com.bugscanx.pro.ui.theme.NeonGreen
import com.bugscanx.pro.ui.theme.NeonPurple
import com.bugscanx.pro.ui.theme.NeonRed
import com.bugscanx.pro.ui.theme.TextPrimary
import com.bugscanx.pro.ui.theme.TextSecondary

@Composable
fun ToolkitScreen(onOpenScanner: () -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var splitSize by rememberSaveable { mutableStateOf("500") }
    var lastStatus by rememberSaveable { mutableStateOf("Load or paste host lists for instant cleanup.") }

    val lineCount = remember(text) { text.lines().count { it.isNotBlank() } }

    // Supports multi-file merge!
    val mergePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val sb = StringBuilder()
            if (text.isNotBlank()) sb.append(text.trimEnd()).append('\n')
            var added = 0
            uris.forEach { uri ->
                try {
                    val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    sb.append(content.trimEnd()).append('\n')
                    added += content.lines().count { it.isNotBlank() }
                } catch (_: Exception) {
                }
            }
            text = sb.toString().trimEnd()
            lastStatus = "Merged ${uris.size} file(s) (+$added lines)"
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                                "FILE & LIST TOOLKIT",
                                color = NeonCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                "$lineCount non-empty lines",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniIconAction(Icons.Rounded.FileOpen, "Load/Merge files", NeonCyan) {
                                mergePicker.launch(arrayOf("text/plain", "*/*"))
                            }
                            MiniIconAction(Icons.Rounded.Send, "Send to Scanner", NeonGreen) {
                                val list = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                                if (list.isNotEmpty()) {
                                    ScanRepository.sendHostsToScanner(list)
                                    onOpenScanner()
                                }
                            }
                            MiniIconAction(Icons.Rounded.ContentCopy, "Copy", NeonPurple) {
                                if (text.isNotBlank()) copyToClipboard(context, "toolkit", text)
                            }
                            MiniIconAction(Icons.Rounded.DeleteSweep, "Clear", NeonRed) {
                                text = ""
                                lastStatus = "Cleared."
                            }
                        }
                    }

                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = {
                            Text(
                                "Paste hosts, URLs, or tap folder icon to load & merge multiple .txt files...",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        },
                        minLines = 6,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextPrimary
                        ),
                        colors = darkFieldColors()
                    )

                    Text(lastStatus, color = NeonGreen, fontSize = 11.sp)
                }
            }
        }

        item {
            GlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("QUICK OPERATIONS", color = NeonAmber, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("Deduplicate", Modifier.weight(1f)) {
                            val out = FileToolkit.deduplicate(text.lines())
                            val removed = lineCount - out.size
                            text = out.joinToString("\n")
                            lastStatus = "Removed $removed duplicate(s). Remaining: ${out.size}"
                        }
                        ToolButton("Clean Hosts", Modifier.weight(1f)) {
                            val out = FileToolkit.cleanHosts(text.lines())
                            text = out.joinToString("\n")
                            lastStatus = "Extracted ${out.size} clean unique hosts"
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("Sort A–Z", Modifier.weight(1f)) {
                            val out = FileToolkit.sortAlpha(text.lines())
                            text = out.joinToString("\n")
                            lastStatus = "Sorted ${out.size} lines alphabetically"
                        }
                        ToolButton("Merge Files", Modifier.weight(1f)) {
                            mergePicker.launch(arrayOf("text/plain", "*/*"))
                        }
                    }

                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        label = { Text("Filter keyword (e.g. cloudflare, 200, .in)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = darkFieldColors()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("Keep Matches", Modifier.weight(1f)) {
                            val out = FileToolkit.filterLines(text.lines(), filterQuery, invert = false)
                            text = out.joinToString("\n")
                            lastStatus = "Kept ${out.size} matching lines"
                        }
                        ToolButton("Remove Matches", Modifier.weight(1f)) {
                            val out = FileToolkit.filterLines(text.lines(), filterQuery, invert = true)
                            text = out.joinToString("\n")
                            lastStatus = "Remaining: ${out.size} lines"
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = splitSize,
                            onValueChange = { splitSize = it },
                            label = { Text("Lines per chunk", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = darkFieldColors()
                        )
                        ToolButton("Split & Save", Modifier.weight(1f)) {
                            val size = splitSize.toIntOrNull() ?: 500
                            val chunks = FileToolkit.splitLines(text.lines(), size)
                            var saved = 0
                            chunks.forEachIndexed { idx, chunk ->
                                if (FileToolkit.saveOnly(context, chunk.joinToString("\n"), "split_part${idx + 1}") != null) {
                                    saved++
                                }
                            }
                            lastStatus = "Saved $saved split file(s) to Downloads/BugScanX"
                            Toast.makeText(context, lastStatus, Toast.LENGTH_SHORT).show()
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val path = FileToolkit.saveOnly(context, text, "bugscanx_list")
                                lastStatus = if (path != null) "Saved: $path" else "Save failed"
                                Toast.makeText(context, lastStatus, Toast.LENGTH_SHORT).show()
                            },
                            enabled = text.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NeonGreen)
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, tint = NeonGreen)
                            Spacer(Modifier.width(6.dp))
                            Text("Save TXT", color = NeonGreen, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                if (text.isNotBlank()) FileToolkit.saveAndShare(context, text, "bugscanx_list")
                            },
                            enabled = text.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NeonCyan)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, tint = NeonCyan)
                            Spacer(Modifier.width(6.dp))
                            Text("Share TXT", color = NeonCyan, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BorderGlow)
    ) {
        Text(label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
