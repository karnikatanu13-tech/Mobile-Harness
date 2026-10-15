package com.jarves.mh.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.jarves.mh.capture.CaptureRecord
import com.jarves.mh.capture.ScreenSpoofAccessibilityService
import com.jarves.mh.capture.ShellRunner
import com.jarves.mh.cursor.CursorEngine
import com.jarves.mh.cursor.CursorOverlayManager
import java.io.File

data class ExtractedUiTarget(
    val kind: String,
    val label: String,
    val x: Int,
    val y: Int
)

/**
 * Extracts interactive `(x, y)` targets from a ScreenSpoof CLI wireframe text.
 */
internal fun extractInteractiveTargets(cliText: String): List<ExtractedUiTarget> {
    val regex = Regex("""^\[(BUTTON|INPUT|TOGGLE|TEXT|OCR)\]\s*"([^"]+)"\s*.*?center=\((\d+),\s*(\d+)\)""")
    val results = mutableListOf<ExtractedUiTarget>()
    for (rawLine in cliText.lineSequence()) {
        val line = rawLine.trim()
        val match = regex.find(line) ?: continue
        val kind = match.groupValues[1]
        val label = match.groupValues[2].trim().take(28)
        val x = match.groupValues[3].toIntOrNull() ?: continue
        val y = match.groupValues[4].toIntOrNull() ?: continue
        if (label.isNotBlank()) {
            results.add(ExtractedUiTarget(kind, label, x, y))
        }
        if (results.size >= 30) break
    }
    return results
}

@Composable
fun CliViewerDialog(
    record: CaptureRecord,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val fullText by remember(record) {
        mutableStateOf(
            try {
                record.file.readText(Charsets.UTF_8)
            } catch (e: Exception) {
                "Error reading file: ${e.message}"
            }
        )
    }
    val interactiveTargets = remember(fullText) { extractInteractiveTargets(fullText) }
    var query by remember { mutableStateOf("") }
    var tapInput by remember { mutableStateOf("") }

    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    fun triggerVirtualTap(x: Float, y: Float, label: String = "") {
        CursorOverlayManager.onTap(x, y)
        if (ScreenSpoofAccessibilityService.isConnected()) {
            CursorEngine.tap(x, y, 50) { ok ->
                val msg = if (ok) {
                    if (label.isNotBlank()) "Tapped '$label' ($x, $y)" else "Tapped ($x, $y)"
                } else {
                    "Tap failed"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        } else {
            val ok = ShellRunner.tap(x, y)
            Toast.makeText(
                context,
                if (ok) "Tapped ($x, $y) via root shell" else "Enable ScreenSpoof Accessibility for rootless tap",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF070B14),
            border = BorderStroke(1.dp, Color(0xFF1E293B)),
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = record.title,
                            color = Color(0xFF00F0FF),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "${record.formattedDate} • ${record.elementCount} elements • ${(record.sizeBytes / 1024).coerceAtLeast(1)} KB",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFFCBD5E1))
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Action Bar: Copy CLI & Share
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("CLI Spoof", fullText))
                            Toast.makeText(context, "Copied full CLI wireframe to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy CLI", color = Color(0xFF38BDF8), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }

                    Button(
                        onClick = { shareCaptureFile(context, record.file) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share .txt", color = Color(0xFF34D399), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Interactive Quick-Tap Chips (extracted from wireframe)
                if (interactiveTargets.isNotEmpty()) {
                    Text(
                        text = "DETECTED INTERACTIVE TARGETS (TAP TO TRIGGER)",
                        color = Color(0xFF64748B),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(Modifier.height(4.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(interactiveTargets) { target ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF0F172A),
                                border = BorderStroke(1.dp, Color(0xFF0284C7).copy(alpha = 0.6f)),
                                modifier = Modifier.clickable {
                                    tapInput = "${target.x}, ${target.y}"
                                    triggerVirtualTap(target.x.toFloat(), target.y.toFloat(), target.label)
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.TouchApp,
                                        contentDescription = null,
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "${target.label} (${target.x},${target.y})",
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                // Search Filter
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            "Filter elements, text, or coordinates...",
                            color = Color(0xFF64748B),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = Color(0xFF64748B),
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFFF1F5F9),
                        unfocusedTextColor = Color(0xFFCBD5E1),
                        focusedBorderColor = Color(0xFF0EA5E9),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedContainerColor = Color(0xFF0F172A),
                        unfocusedContainerColor = Color(0xFF0F172A)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                // Virtual Tap Simulator
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F172A), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Virtual Tap (x, y):",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    OutlinedTextField(
                        value = tapInput,
                        onValueChange = { tapInput = it },
                        placeholder = { Text("540, 1200", color = Color(0xFF475569), fontSize = 11.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF38BDF8),
                            unfocusedTextColor = Color(0xFF38BDF8),
                            focusedBorderColor = Color(0xFF0EA5E9),
                            unfocusedBorderColor = Color(0xFF334155)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val parts = tapInput.split(",", " ").filter { it.isNotBlank() }
                            if (parts.size >= 2) {
                                val x = parts[0].toFloatOrNull()
                                val y = parts[1].toFloatOrNull()
                                if (x != null && y != null) {
                                    triggerVirtualTap(x, y)
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("⚡ Tap", color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Filtered Monospace Viewer
                val displayText = remember(fullText, query) {
                    if (query.isBlank()) {
                        fullText
                    } else {
                        val lines = fullText.lines()
                        val matches = lines.filter { it.contains(query, ignoreCase = true) }
                        "=== FILTERED RESULTS (${matches.size} lines matching '$query') ===\n\n" + matches.joinToString("\n")
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF020617))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(10.dp))
                        .padding(12.dp)
                        .verticalScroll(verticalScroll)
                        .horizontalScroll(horizontalScroll)
                ) {
                    SelectionContainer {
                        Text(
                            text = displayText,
                            color = Color(0xFF38BDF8),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

private fun shareCaptureFile(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.files",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share CLI Screen Spoof"))
    } catch (e: Exception) {
        Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}
