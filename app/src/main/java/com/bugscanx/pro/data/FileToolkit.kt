package com.bugscanx.pro.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileToolkit {
    fun deduplicate(lines: List<String>): List<String> =
        lines.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }

    fun cleanHosts(lines: List<String>): List<String> =
        lines.mapNotNull { raw ->
            var s = raw.trim()
            if (s.isEmpty()) return@mapNotNull null
            s = s.removePrefix("https://").removePrefix("http://")
            s = s.substringBefore('/').substringBefore('?').substringBefore('#')
            s = s.substringBefore('|').substringBefore(' ').trim()
            if (!s.startsWith("[") && s.contains(':') && s.count { it == ':' } == 1) {
                s = s.substringBefore(':')
            }
            s.removePrefix("*.").trim().takeIf { it.isNotEmpty() && it.contains('.') }
        }.distinctBy { it.lowercase(Locale.US) }

    fun sortAlpha(lines: List<String>): List<String> =
        lines.map { it.trim() }.filter { it.isNotEmpty() }.sortedBy { it.lowercase(Locale.US) }

    fun filterLines(lines: List<String>, query: String, invert: Boolean = false): List<String> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return lines
        return lines.filter {
            val match = it.lowercase(Locale.US).contains(q)
            if (invert) !match else match
        }
    }

    fun splitLines(lines: List<String>, chunkSize: Int): List<List<String>> {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val size = chunkSize.coerceAtLeast(1)
        return clean.chunked(size)
    }

    fun parsePorts(spec: String): List<Int> {
        val out = linkedSetOf<Int>()
        spec.split(',', ' ', '\n').forEach { part ->
            val p = part.trim()
            if (p.isEmpty()) return@forEach
            if ('-' in p) {
                val bounds = p.split('-')
                val start = bounds.getOrNull(0)?.trim()?.toIntOrNull()
                val end = bounds.getOrNull(1)?.trim()?.toIntOrNull()
                if (start != null && end != null) {
                    val lo = start.coerceIn(1, 65535)
                    val hi = end.coerceIn(lo, (lo + 4096).coerceAtMost(65535))
                    for (port in lo..hi) out.add(port)
                }
            } else {
                p.toIntOrNull()?.takeIf { it in 1..65535 }?.let { out.add(it) }
            }
        }
        return out.toList()
    }

    fun saveAndShare(context: Context, content: String, prefix: String = "bugscanx"): File? {
        return try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "${prefix}_${stamp}.txt"
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, fileName)
            file.writeText(content)

            // Also best-effort copy to public Downloads/BugScanX
            try {
                val dl = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "BugScanX"
                ).apply { mkdirs() }
                File(dl, fileName).writeText(content)
            } catch (_: Exception) {
            }

            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share $fileName").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            file
        } catch (_: Exception) {
            null
        }
    }

    fun saveOnly(context: Context, content: String, prefix: String = "bugscanx"): String? {
        return try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "${prefix}_${stamp}.txt"
            val dl = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "BugScanX"
            ).apply { mkdirs() }
            val file = File(dl, fileName)
            file.writeText(content)
            file.absolutePath
        } catch (_: Exception) {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val fileName = "${prefix}_${stamp}.txt"
                val dir = File(context.filesDir, "exports").apply { mkdirs() }
                val file = File(dir, fileName)
                file.writeText(content)
                file.absolutePath
            } catch (_: Exception) {
                null
            }
        }
    }
}
