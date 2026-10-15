package com.jarves.mh.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.jarves.mh.bridge.AndroidApiBridgeServer
import com.jarves.mh.bridge.DiagnosticCheck
import com.jarves.mh.bridge.JarvisStateStore
import com.jarves.mh.capture.CaptureRecord
import com.jarves.mh.capture.StorageManager

/**
 * Spoof Archives view — lists all captured `.txt` CLI screen wireframes,
 * allowing search, one-tap CLI terminal inspection (`CliViewerDialog`), and cleanup.
 */
@Composable
fun SpoofArchivesSection(
    onSelectRecord: (CaptureRecord) -> Unit
) {
    val context = LocalContext.current
    val records by StorageManager.recordsFlow.collectAsState()
    var filterQuery by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        StorageManager.refresh(context)
    }

    val filteredRecords = remember(records, filterQuery) {
        if (filterQuery.isBlank()) records
        else records.filter {
            it.title.contains(filterQuery, ignoreCase = true) ||
                it.previewSnippet.contains(filterQuery, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "SPOOF ARCHIVES",
                    color = Color(0xFF00F0FF),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "${records.size} CLI wireframe captures saved",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = {
                    StorageManager.refresh(context)
                    Toast.makeText(context, "Archives refreshed", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Color(0xFF38BDF8))
                }

                if (records.isNotEmpty()) {
                    IconButton(onClick = {
                        val count = StorageManager.clearAll(context)
                        Toast.makeText(context, "Cleared $count captures", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear All", tint = Color(0xFFF87171))
                    }
                }
            }
        }

        if (records.isNotEmpty()) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = {
                    Text(
                        "Search capture archives...",
                        color = Color(0xFF64748B),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (filteredRecords.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("📄", fontSize = 40.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (records.isEmpty()) "No Screen Captures Yet" else "No Matching Captures",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Use the Floating Capture Orb or switch to the ScreenSpoof tab to capture a live CLI wireframe of any screen.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredRecords, key = { it.file.absolutePath }) { item ->
                    ArchiveRecordCard(
                        record = item,
                        onClick = { onSelectRecord(item) },
                        onDelete = {
                            StorageManager.delete(context, item.file)
                            Toast.makeText(context, "Deleted ${item.title}", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveRecordCard(
    record: CaptureRecord,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0C1322),
        border = BorderStroke(1.dp, Color(0xFF1E293B))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = record.title,
                    color = Color(0xFFF1F5F9),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color(0xFF0284C7).copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, Color(0xFF0284C7))
                ) {
                    Text(
                        text = "${record.elementCount} elements",
                        color = Color(0xFF38BDF8),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Text(
                text = "${record.formattedDate} • ${(record.sizeBytes / 1024).coerceAtLeast(1)} KB",
                color = Color(0xFF64748B),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = record.previewSnippet,
                color = Color(0xFF94A3B8),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Inspect CLI wireframe & interactive targets →",
                    color = Color(0xFF0EA5E9),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = Color(0xFF64748B),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Jarvis Hub — Unified control center for Jarvis native capabilities,
 * instant natural-language device commands, persistent on-device memory/notes/pins,
 * JarvisBrowser HTML5 mini-apps, and 10-point system diagnostics.
 */
@Composable
fun JarvisHubSection() {
    val context = LocalContext.current
    val stateDir = remember { JarvisStateStore.stateDir(context) }

    val memories by JarvisStateStore.memoriesFlow.collectAsState()
    val notes by JarvisStateStore.notesFlow.collectAsState()
    val pins by JarvisStateStore.pinsFlow.collectAsState()
    val miniApps by JarvisStateStore.miniAppsFlow.collectAsState()
    val isBridgeRunning by AndroidApiBridgeServer.isRunning.collectAsState()

    var naturalInput by remember { mutableStateOf("") }
    var lastReply by remember { mutableStateOf("Ready — try 'flashlight on', 'battery', 'volume up', 'timer for 5 min', or 'remember stack is Kotlin'") }
    var ttsText by remember { mutableStateOf("Jarvis bridge online and ready.") }
    var memKey by remember { mutableStateOf("") }
    var memVal by remember { mutableStateOf("") }
    var miniAppTitle by remember { mutableStateOf("") }
    var diagnostics by remember { mutableStateOf<List<DiagnosticCheck>>(emptyList()) }

    LaunchedEffect(Unit) {
        AndroidApiBridgeServer.start(context)
        JarvisStateStore.refreshFlows(context)
        diagnostics = JarvisStateStore.runDiagnostics(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ── 1. Instant Natural Language Command Console ──────────────────────
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0C1322)),
            shape = RoundedCornerShape(14.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF00F0FF).copy(alpha = 0.5f))
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "🧠 JARVIS INSTANT COMMANDER",
                            color = Color(0xFF00F0FF),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "Zero-latency local device execution & memory router",
                            color = Color(0xFF64748B),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isBridgeRunning) Color(0xFF065F46) else Color(0xFF7F1D1D))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isBridgeRunning) "BRIDGE :9898" else "OFFLINE",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = naturalInput,
                        onValueChange = { naturalInput = it },
                        placeholder = {
                            Text(
                                "e.g. flashlight on, 25% of 480, timer for 5m...",
                                fontSize = 11.sp,
                                color = Color(0xFF64748B)
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (naturalInput.isBlank()) return@Button
                            val res = JarvisStateStore.executeNaturalCommand(context, naturalInput)
                            lastReply = res.optString("reply", res.toString())
                            diagnostics = JarvisStateStore.runDiagnostics(context)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("RUN", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF020617))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = lastReply,
                        color = Color(0xFF38BDF8),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        // ── 2. Hardware, Audio & TTS Quick Deck ──────────────────────────────
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF090D18)),
            shape = RoundedCornerShape(14.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF1E293B))
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "HARDWARE, AUDIO & VOICE DECK",
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickDeckButton("🔦 Torch", Color(0xFF0284C7), Modifier.weight(1f)) {
                        val next = !JarvisStateStore.isTorchOn()
                        val r = JarvisStateStore.setTorch(context, next)
                        lastReply = r.optString("message", r.optString("error", "Torch toggled"))
                    }
                    QuickDeckButton("📳 Vibrate", Color(0xFF0369A1), Modifier.weight(1f)) {
                        JarvisStateStore.vibrate(context, 300L)
                        lastReply = "📳 Vibrated device (300ms)"
                    }
                    QuickDeckButton("🔉 Vol -", Color(0xFF1E293B), Modifier.weight(1f)) {
                        val r = JarvisStateStore.setOrAdjustVolume(context, "music", action = "down")
                        lastReply = "🔉 Music volume: ${r.optInt("percent")}%"
                    }
                    QuickDeckButton("🔊 Vol +", Color(0xFF1E293B), Modifier.weight(1f)) {
                        val r = JarvisStateStore.setOrAdjustVolume(context, "music", action = "up")
                        lastReply = "🔊 Music volume: ${r.optInt("percent")}%"
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickDeckButton("⏮ Prev", Color(0xFF334155), Modifier.weight(1f)) {
                        JarvisStateStore.controlMedia(context, "previous")
                        lastReply = "⏮ Media: Previous track"
                    }
                    QuickDeckButton("⏯ Play/Pause", Color(0xFF059669), Modifier.weight(1.3f)) {
                        JarvisStateStore.controlMedia(context, "play_pause")
                        lastReply = "⏯ Media: Play/Pause toggled"
                    }
                    QuickDeckButton("⏭ Next", Color(0xFF334155), Modifier.weight(1f)) {
                        JarvisStateStore.controlMedia(context, "next")
                        lastReply = "⏭ Media: Next track"
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = ttsText,
                        onValueChange = { ttsText = it },
                        label = { Text("Speak aloud (Android TTS)", fontSize = 10.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            JarvisStateStore.speak(context, ttsText)
                            lastReply = "🗣️ Speaking: \"$ttsText\""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("🗣 Speak", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            }
        }

        // ── 3. Persistent On-Device Memory & Notes Store ─────────────────────
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF090D18)),
            shape = RoundedCornerShape(14.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF1E293B))
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "ON-DEVICE MEMORY & PINS (${memories.size} memories • ${notes.size} notes • ${pins.size} pins)",
                    color = Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = memKey,
                        onValueChange = { memKey = it },
                        placeholder = { Text("Key (e.g. home)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = memVal,
                        onValueChange = { memVal = it },
                        placeholder = { Text("Value (e.g. Bengaluru)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    IconButton(
                        onClick = {
                            if (memKey.isNotBlank() && memVal.isNotBlank()) {
                                JarvisStateStore.rememberMemory(stateDir, memKey, memVal)
                                lastReply = "🧠 Saved memory: $memKey = $memVal"
                                memKey = ""
                                memVal = ""
                                diagnostics = JarvisStateStore.runDiagnostics(context)
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Save Memory", tint = Color(0xFF10B981))
                    }
                }

                memories.take(5).forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0F172A))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.key,
                                color = Color(0xFF00F0FF),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = item.value,
                                color = Color(0xFFE2E8F0),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        IconButton(
                            onClick = {
                                JarvisStateStore.forgetMemory(stateDir, item.key)
                                diagnostics = JarvisStateStore.runDiagnostics(context)
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFF64748B), modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }

        // ── 4. JarvisBrowser HTML5 Mini-App Studio ───────────────────────────
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF090D18)),
            shape = RoundedCornerShape(14.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF1E293B))
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "JARVISBROWSER HTML5 MINI-APPS (${miniApps.size})",
                    color = Color(0xFF38BDF8),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "AI agents can generate self-contained HTML5/JS tools via POST :9898/miniapp or `jarvis miniapp`.",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = miniAppTitle,
                        onValueChange = { miniAppTitle = it },
                        placeholder = { Text("Quick Mini-App Title (e.g. System Dashboard)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val title = miniAppTitle.trim().ifEmpty { "Jarvis Live Dashboard" }
                            val app = JarvisStateStore.renderMiniApp(
                                dir = stateDir,
                                appId = title.lowercase().replace(Regex("[^a-z0-9]+"), "-"),
                                title = title,
                                html = """
                                    <div style="padding:20px;max-width:600px;margin:0 auto;">
                                      <h2 style="color:#00F0FF;font-family:monospace;">⚡ $title</h2>
                                      <p style="color:#94A3B8;">Connected to Android API Bridge at <code>http://127.0.0.1:9898</code></p>
                                      <pre id="out" style="background:#020617;padding:12px;border-radius:8px;color:#38BDF8;overflow:auto;">Loading telemetry...</pre>
                                      <button onclick="loadDiag()" style="background:#0284C7;color:white;border:none;padding:10px 16px;border-radius:8px;font-family:monospace;font-weight:bold;">Refresh Telemetry</button>
                                    </div>
                                """.trimIndent(),
                                js = """
                                    async function loadDiag() {
                                      try {
                                        const res = await fetch(window.ANDROID_BRIDGE_URL + '/diagnostics');
                                        const data = await res.json();
                                        document.getElementById('out').textContent = JSON.stringify(data, null, 2);
                                      } catch (e) {
                                        document.getElementById('out').textContent = 'Bridge error: ' + e;
                                      }
                                    }
                                    loadDiag();
                                """.trimIndent()
                            )
                            miniAppTitle = ""
                            lastReply = "🚀 Created mini-app '${app.title}' (${app.appId})"
                            diagnostics = JarvisStateStore.runDiagnostics(context)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("+ Create", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }

                miniApps.forEach { app ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0F172A))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.title,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "${app.appId} • ${app.sizeBytes} B",
                                color = Color(0xFF64748B),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    try {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", app.file)
                                        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, "text/html")
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        })
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Launch error: ${e.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = "Launch", tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = {
                                    JarvisStateStore.deleteMiniApp(stateDir, app.appId)
                                    diagnostics = JarvisStateStore.runDiagnostics(context)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFF87171), modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }

        // ── 5. 10-Point System & Bridge Diagnostics Matrix ───────────────────
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF090D18)),
            shape = RoundedCornerShape(14.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF1E293B))
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val healthyCount = diagnostics.count { it.healthy }
                    Text(
                        text = "SYSTEM & BRIDGE DIAGNOSTICS ($healthyCount/${diagnostics.size} HEALTHY)",
                        color = Color(0xFF38BDF8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    IconButton(
                        onClick = { diagnostics = JarvisStateStore.runDiagnostics(context) },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Color(0xFF38BDF8), modifier = Modifier.size(15.dp))
                    }
                }

                diagnostics.forEach { check ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0F172A))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (check.healthy) Color(0xFF10B981) else Color(0xFFF59E0B))
                                )
                                Text(
                                    text = check.label,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Text(
                                text = check.detail,
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (check.healthy) Color(0xFF064E3B) else Color(0xFF451A03)
                        ) {
                            Text(
                                text = check.statusText,
                                color = if (check.healthy) Color(0xFF34D399) else Color(0xFFFBBF24),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun QuickDeckButton(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = color),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        modifier = modifier.height(38.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = Color.White,
            maxLines = 1
        )
    }
}
