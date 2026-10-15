package com.jarves.mh.bridge

import android.app.ActivityManager
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.widget.Toast
import com.jarves.mh.capture.ScreenSpoofAccessibilityService
import com.jarves.mh.capture.ShellRunner
import com.jarves.mh.commander.DesktopCommanderManager
import com.jarves.mh.cursor.CursorServer
import com.jarves.mh.termux.TermuxBridge
import com.jarves.mh.termux.TermuxStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.regex.Pattern

data class JarvisMemoryItem(
    val key: String,
    val value: String,
    val topic: String = "general",
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("value", value)
        put("topic", topic)
        put("updated_at_ms", updatedAtMs)
    }
}

data class JarvisNoteItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val body: String,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("body", body)
        put("updated_at_ms", updatedAtMs)
    }
}

data class JarvisPinItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val value: String,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("value", value)
        put("created_at_ms", createdAtMs)
    }
}

data class JarvisReminderItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val dueEpochMs: Long,
    val done: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("due_epoch_ms", dueEpochMs)
        put("done", done)
        put("created_at_ms", createdAtMs)
    }
}

data class JarvisMiniApp(
    val appId: String,
    val title: String,
    val file: File,
    val sizeBytes: Long,
    val updatedAtMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("app_id", appId)
        put("title", title)
        put("path", file.absolutePath)
        put("size_bytes", sizeBytes)
        put("updated_at_ms", updatedAtMs)
    }
}

data class DiagnosticCheck(
    val id: String,
    val label: String,
    val healthy: Boolean,
    val statusText: String,
    val detail: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("healthy", healthy)
        put("status", statusText)
        put("detail", detail)
    }
}

/**
 * Unified Jarvis State & Capability Engine for Mobile-Harness.
 *
 * Bridges the full Jarvis capability matrix (persistent memory, notes, pins, reminders,
 * local HTML5 mini-app engine, hardware/media/system controls, natural-language fast path,
 * and 10-point system diagnostics) into Mobile-Harness.
 */
object JarvisStateStore {

    private val lock = Any()

    @Volatile
    private var torchEnabled: Boolean = false

    @Volatile
    private var ttsInstance: TextToSpeech? = null

    @Volatile
    private var ttsReady: Boolean = false

    private val _memoriesFlow = MutableStateFlow<List<JarvisMemoryItem>>(emptyList())
    val memoriesFlow: StateFlow<List<JarvisMemoryItem>> = _memoriesFlow.asStateFlow()

    private val _notesFlow = MutableStateFlow<List<JarvisNoteItem>>(emptyList())
    val notesFlow: StateFlow<List<JarvisNoteItem>> = _notesFlow.asStateFlow()

    private val _pinsFlow = MutableStateFlow<List<JarvisPinItem>>(emptyList())
    val pinsFlow: StateFlow<List<JarvisPinItem>> = _pinsFlow.asStateFlow()

    private val _remindersFlow = MutableStateFlow<List<JarvisReminderItem>>(emptyList())
    val remindersFlow: StateFlow<List<JarvisReminderItem>> = _remindersFlow.asStateFlow()

    private val _miniAppsFlow = MutableStateFlow<List<JarvisMiniApp>>(emptyList())
    val miniAppsFlow: StateFlow<List<JarvisMiniApp>> = _miniAppsFlow.asStateFlow()

    fun stateDir(context: Context): File {
        val dir = File(context.filesDir, "jarvis_state")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun refreshFlows(context: Context) {
        val dir = stateDir(context)
        refreshFlowsFromDir(dir)
    }

    fun refreshFlowsFromDir(dir: File) {
        _memoriesFlow.value = loadMemories(dir)
        _notesFlow.value = loadNotes(dir)
        _pinsFlow.value = loadPins(dir)
        _remindersFlow.value = loadReminders(dir, includeCompleted = true)
        _miniAppsFlow.value = listMiniAppsInDir(dir)
    }

    // ── 1. Persistent Memory (Remember / Recall / Forget) ─────────────────────

    fun rememberMemory(
        dir: File,
        key: String,
        value: String,
        topic: String = "general"
    ): JarvisMemoryItem = synchronized(lock) {
        val cleanKey = key.trim()
        require(cleanKey.isNotEmpty()) { "Memory key cannot be blank" }
        val current = loadMemories(dir).toMutableList()
        val item = JarvisMemoryItem(
            key = cleanKey,
            value = value.trim(),
            topic = topic.trim().ifEmpty { "general" },
            updatedAtMs = System.currentTimeMillis()
        )
        val existingIdx = current.indexOfFirst { it.key.equals(cleanKey, ignoreCase = true) }
        if (existingIdx >= 0) {
            current[existingIdx] = item
        } else {
            current.add(0, item)
        }
        saveMemories(dir, current)
        _memoriesFlow.value = current
        item
    }

    fun recallMemory(
        dir: File,
        query: String = "",
        topic: String = ""
    ): List<JarvisMemoryItem> = synchronized(lock) {
        val all = loadMemories(dir)
        val q = query.trim().lowercase(Locale.US)
        val t = topic.trim().lowercase(Locale.US)
        all.filter { item ->
            val matchesQuery = q.isEmpty() ||
                item.key.lowercase(Locale.US).contains(q) ||
                item.value.lowercase(Locale.US).contains(q) ||
                item.topic.lowercase(Locale.US).contains(q)
            val matchesTopic = t.isEmpty() || item.topic.lowercase(Locale.US) == t
            matchesQuery && matchesTopic
        }
    }

    fun forgetMemory(dir: File, key: String): Boolean = synchronized(lock) {
        val cleanKey = key.trim()
        val current = loadMemories(dir).toMutableList()
        val removed = current.removeAll { it.key.equals(cleanKey, ignoreCase = true) }
        if (removed) {
            saveMemories(dir, current)
            _memoriesFlow.value = current
        }
        removed
    }

    private fun loadMemories(dir: File): List<JarvisMemoryItem> {
        val file = File(dir, "memories.json")
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        JarvisMemoryItem(
                            key = o.optString("key"),
                            value = o.optString("value"),
                            topic = o.optString("topic", "general"),
                            updatedAtMs = o.optLong("updated_at_ms", System.currentTimeMillis())
                        )
                    )
                }
            }.sortedByDescending { it.updatedAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveMemories(dir: File, items: List<JarvisMemoryItem>) {
        if (!dir.exists()) dir.mkdirs()
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        File(dir, "memories.json").writeText(arr.toString(2), Charsets.UTF_8)
    }

    // ── 2. Persistent Notes ──────────────────────────────────────────────────

    fun saveNote(
        dir: File,
        title: String,
        body: String,
        id: String? = null
    ): JarvisNoteItem = synchronized(lock) {
        val cleanTitle = title.trim().ifEmpty { "Untitled Note" }
        val current = loadNotes(dir).toMutableList()
        val existingIdx = current.indexOfFirst {
            (id != null && it.id == id) || it.title.equals(cleanTitle, ignoreCase = true)
        }
        val item = if (existingIdx >= 0) {
            current[existingIdx].copy(
                title = cleanTitle,
                body = body,
                updatedAtMs = System.currentTimeMillis()
            ).also { current[existingIdx] = it }
        } else {
            JarvisNoteItem(
                id = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().take(8),
                title = cleanTitle,
                body = body,
                updatedAtMs = System.currentTimeMillis()
            ).also { current.add(0, it) }
        }
        writeNotes(dir, current)
        _notesFlow.value = current
        item
    }

    fun listNotes(dir: File, query: String = ""): List<JarvisNoteItem> = synchronized(lock) {
        val q = query.trim().lowercase(Locale.US)
        loadNotes(dir).filter {
            q.isEmpty() ||
                it.title.lowercase(Locale.US).contains(q) ||
                it.body.lowercase(Locale.US).contains(q)
        }
    }

    fun deleteNote(dir: File, idOrTitle: String): Boolean = synchronized(lock) {
        val target = idOrTitle.trim()
        val current = loadNotes(dir).toMutableList()
        val removed = current.removeAll {
            it.id == target || it.title.equals(target, ignoreCase = true)
        }
        if (removed) {
            writeNotes(dir, current)
            _notesFlow.value = current
        }
        removed
    }

    private fun loadNotes(dir: File): List<JarvisNoteItem> {
        val file = File(dir, "notes.json")
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        JarvisNoteItem(
                            id = o.optString("id", UUID.randomUUID().toString().take(8)),
                            title = o.optString("title"),
                            body = o.optString("body"),
                            updatedAtMs = o.optLong("updated_at_ms", System.currentTimeMillis())
                        )
                    )
                }
            }.sortedByDescending { it.updatedAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeNotes(dir: File, items: List<JarvisNoteItem>) {
        if (!dir.exists()) dir.mkdirs()
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        File(dir, "notes.json").writeText(arr.toString(2), Charsets.UTF_8)
    }

    // ── 3. Sticky Pins ───────────────────────────────────────────────────────

    fun createPin(dir: File, title: String, value: String): JarvisPinItem = synchronized(lock) {
        val current = loadPins(dir).toMutableList()
        val pin = JarvisPinItem(
            id = UUID.randomUUID().toString().take(8),
            title = title.trim().ifEmpty { "Pinned Item" },
            value = value.trim(),
            createdAtMs = System.currentTimeMillis()
        )
        current.add(0, pin)
        writePins(dir, current)
        _pinsFlow.value = current
        pin
    }

    fun listPins(dir: File): List<JarvisPinItem> = synchronized(lock) {
        loadPins(dir)
    }

    fun dismissPin(dir: File, idOrTitle: String): Boolean = synchronized(lock) {
        val target = idOrTitle.trim()
        val current = loadPins(dir).toMutableList()
        val removed = current.removeAll {
            it.id == target || it.title.equals(target, ignoreCase = true)
        }
        if (removed) {
            writePins(dir, current)
            _pinsFlow.value = current
        }
        removed
    }

    private fun loadPins(dir: File): List<JarvisPinItem> {
        val file = File(dir, "pins.json")
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        JarvisPinItem(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            value = o.optString("value"),
                            createdAtMs = o.optLong("created_at_ms", System.currentTimeMillis())
                        )
                    )
                }
            }.sortedByDescending { it.createdAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writePins(dir: File, items: List<JarvisPinItem>) {
        if (!dir.exists()) dir.mkdirs()
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        File(dir, "pins.json").writeText(arr.toString(2), Charsets.UTF_8)
    }

    // ── 4. Reminders ─────────────────────────────────────────────────────────

    fun createReminder(
        dir: File,
        title: String,
        dueEpochMs: Long = System.currentTimeMillis() + 3_600_000L
    ): JarvisReminderItem = synchronized(lock) {
        val current = loadReminders(dir, includeCompleted = true).toMutableList()
        val reminder = JarvisReminderItem(
            id = UUID.randomUUID().toString().take(8),
            title = title.trim().ifEmpty { "Reminder" },
            dueEpochMs = dueEpochMs,
            done = false,
            createdAtMs = System.currentTimeMillis()
        )
        current.add(reminder)
        current.sortBy { it.dueEpochMs }
        writeReminders(dir, current)
        _remindersFlow.value = current
        reminder
    }

    fun listReminders(dir: File, includeCompleted: Boolean = false): List<JarvisReminderItem> =
        synchronized(lock) {
            loadReminders(dir, includeCompleted)
        }

    fun completeReminder(dir: File, idOrTitle: String): Boolean = synchronized(lock) {
        val target = idOrTitle.trim()
        val current = loadReminders(dir, includeCompleted = true).toMutableList()
        val idx = current.indexOfFirst {
            it.id == target || it.title.equals(target, ignoreCase = true)
        }
        if (idx < 0) return false
        current[idx] = current[idx].copy(done = true)
        writeReminders(dir, current)
        _remindersFlow.value = current
        true
    }

    fun deleteReminder(dir: File, idOrTitle: String): Boolean = synchronized(lock) {
        val target = idOrTitle.trim()
        val current = loadReminders(dir, includeCompleted = true).toMutableList()
        val removed = current.removeAll {
            it.id == target || it.title.equals(target, ignoreCase = true)
        }
        if (removed) {
            writeReminders(dir, current)
            _remindersFlow.value = current
        }
        removed
    }

    private fun loadReminders(dir: File, includeCompleted: Boolean): List<JarvisReminderItem> {
        val file = File(dir, "reminders.json")
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val item = JarvisReminderItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        dueEpochMs = o.optLong("due_epoch_ms", System.currentTimeMillis()),
                        done = o.optBoolean("done", false),
                        createdAtMs = o.optLong("created_at_ms", System.currentTimeMillis())
                    )
                    if (includeCompleted || !item.done) add(item)
                }
            }.sortedBy { it.dueEpochMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeReminders(dir: File, items: List<JarvisReminderItem>) {
        if (!dir.exists()) dir.mkdirs()
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        File(dir, "reminders.json").writeText(arr.toString(2), Charsets.UTF_8)
    }

    // ── 5. JarvisBrowser HTML5 Mini-App Engine ───────────────────────────────

    fun renderMiniApp(
        dir: File,
        appId: String,
        title: String = appId,
        html: String,
        css: String = "",
        js: String = ""
    ): JarvisMiniApp = synchronized(lock) {
        val cleanId = appId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "-").trim('-').take(64)
            .ifEmpty { "mini-app-${System.currentTimeMillis() % 10000}" }
        val cleanTitle = title.trim().ifEmpty { cleanId }
        val appsRoot = File(dir, "miniapps/$cleanId")
        appsRoot.mkdirs()

        val fullHtml = if (Regex("<html[ >]", RegexOption.IGNORE_CASE).containsMatchIn(html)) {
            html
        } else {
            """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$cleanTitle</title>
              <style>
                body { margin: 0; font-family: system-ui, -apple-system, sans-serif; background: #070B14; color: #F1F5F9; }
                $css
              </style>
            </head>
            <body>
              $html
              <script>
                window.ANDROID_BRIDGE_URL = "http://127.0.0.1:${AndroidApiBridgeServer.PORT}";
                $js
              </script>
            </body>
            </html>
            """.trimIndent()
        }

        val indexFile = File(appsRoot, "index.html")
        indexFile.writeText(fullHtml, Charsets.UTF_8)
        File(appsRoot, "meta.json").writeText(
            JSONObject().apply {
                put("app_id", cleanId)
                put("title", cleanTitle)
                put("updated_at_ms", System.currentTimeMillis())
            }.toString(2),
            Charsets.UTF_8
        )

        val app = JarvisMiniApp(
            appId = cleanId,
            title = cleanTitle,
            file = indexFile,
            sizeBytes = indexFile.length(),
            updatedAtMs = indexFile.lastModified()
        )
        _miniAppsFlow.value = listMiniAppsInDir(dir)
        app
    }

    fun listMiniAppsInDir(dir: File): List<JarvisMiniApp> = synchronized(lock) {
        val base = File(dir, "miniapps")
        if (!base.exists()) return emptyList()
        val subdirs = base.listFiles { f -> f.isDirectory } ?: emptyArray()
        subdirs.mapNotNull { folder ->
            val indexFile = File(folder, "index.html")
            if (!indexFile.exists()) return@mapNotNull null
            val metaFile = File(folder, "meta.json")
            val meta = if (metaFile.exists()) {
                runCatching { JSONObject(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
            } else null
            JarvisMiniApp(
                appId = meta?.optString("app_id")?.takeIf { it.isNotBlank() } ?: folder.name,
                title = meta?.optString("title")?.takeIf { it.isNotBlank() } ?: folder.name,
                file = indexFile,
                sizeBytes = indexFile.length(),
                updatedAtMs = meta?.optLong("updated_at_ms") ?: indexFile.lastModified()
            )
        }.sortedByDescending { it.updatedAtMs }
    }

    fun deleteMiniApp(dir: File, appId: String): Boolean = synchronized(lock) {
        val cleanId = appId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "-")
        val folder = File(dir, "miniapps/$cleanId")
        if (!folder.exists()) return false
        val deleted = folder.deleteRecursively()
        _miniAppsFlow.value = listMiniAppsInDir(dir)
        deleted
    }

    // ── 6. Hardware & System Controls ────────────────────────────────────────

    fun isTorchOn(): Boolean = torchEnabled

    fun setTorch(context: Context, enable: Boolean): JSONObject {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: cm.cameraIdList.firstOrNull()

            if (cameraId != null) {
                cm.setTorchMode(cameraId, enable)
                torchEnabled = enable
                JSONObject().apply {
                    put("success", true)
                    put("state", enable)
                    put("method", "camera2")
                    put("message", if (enable) "Flashlight turned ON" else "Flashlight turned OFF")
                }
            } else {
                JSONObject().apply {
                    put("success", false)
                    put("error", "No camera with flash unit found on device")
                }
            }
        } catch (e: Exception) {
            JSONObject().apply {
                put("success", false)
                put("error", "Torch control failed: ${e.message}")
            }
        }
    }

    fun vibrate(context: Context, durationMs: Long = 250L): JSONObject {
        val clamped = durationMs.coerceIn(10L, 10_000L)
        return try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(clamped)
            }
            JSONObject().apply {
                put("success", true)
                put("duration_ms", clamped)
            }
        } catch (e: Exception) {
            JSONObject().apply {
                put("success", false)
                put("error", "Vibrate failed: ${e.message}")
            }
        }
    }

    fun getVolumes(context: Context): JSONObject {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fun streamObj(streamType: Int): JSONObject {
            val cur = am.getStreamVolume(streamType)
            val max = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
            return JSONObject().apply {
                put("current", cur)
                put("max", max)
                put("percent", (cur * 100) / max)
            }
        }
        return JSONObject().apply {
            put("success", true)
            put("music", streamObj(AudioManager.STREAM_MUSIC))
            put("ring", streamObj(AudioManager.STREAM_RING))
            put("alarm", streamObj(AudioManager.STREAM_ALARM))
            put("notification", streamObj(AudioManager.STREAM_NOTIFICATION))
            put("system", streamObj(AudioManager.STREAM_SYSTEM))
        }
    }

    fun setOrAdjustVolume(
        context: Context,
        streamName: String = "music",
        level: Int? = null,
        action: String? = null
    ): JSONObject {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (streamName.lowercase(Locale.US)) {
            "ring", "ringtone" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification", "notif" -> AudioManager.STREAM_NOTIFICATION
            "system" -> AudioManager.STREAM_SYSTEM
            else -> AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        when {
            level != null -> {
                val target = if (level > max) ((level.coerceIn(0, 100) * max) / 100) else level.coerceIn(0, max)
                am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
            }
            action != null -> {
                when (action.lowercase(Locale.US)) {
                    "up", "raise", "increase" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    "down", "lower", "decrease" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    "mute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    "unmute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                }
            }
        }
        val updated = am.getStreamVolume(stream)
        return JSONObject().apply {
            put("success", true)
            put("stream", streamName)
            put("current", updated)
            put("max", max)
            put("percent", (updated * 100) / max)
        }
    }

    fun getBrightness(context: Context): JSONObject {
        val cur = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(-1)
        return JSONObject().apply {
            put("success", cur >= 0)
            put("brightness", cur)
            put("percent", if (cur >= 0) (cur * 100) / 255 else -1)
        }
    }

    fun setBrightness(context: Context, level: Int): JSONObject {
        val clamped = level.coerceIn(0, 255)
        val wroteSettings = runCatching {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, clamped)
                true
            } else false
        }.getOrDefault(false)

        if (!wroteSettings) {
            runCatching {
                ProcessBuilder("/system/bin/sh", "-c", "settings put system screen_brightness $clamped")
                    .start().waitFor()
            }
        }
        return JSONObject().apply {
            put("success", true)
            put("brightness", clamped)
            put("percent", (clamped * 100) / 255)
        }
    }

    fun showToast(context: Context, text: String): JSONObject {
        if (text.isBlank()) {
            return JSONObject().put("success", false).put("error", "Missing 'text'")
        }
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show()
        }
        return JSONObject().apply {
            put("success", true)
            put("text", text)
        }
    }

    fun speak(context: Context, text: String): JSONObject {
        if (text.isBlank()) {
            return JSONObject().put("success", false).put("error", "Missing 'text'")
        }
        val appCtx = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            val currentTts = ttsInstance
            if (currentTts != null && ttsReady) {
                currentTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-tts-${System.currentTimeMillis()}")
            } else {
                var newTts: TextToSpeech? = null
                newTts = TextToSpeech(appCtx) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = true
                        newTts?.language = Locale.US
                        newTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis-tts-${System.currentTimeMillis()}")
                    }
                }
                ttsInstance = newTts
            }
        }
        return JSONObject().apply {
            put("success", true)
            put("spoken", text)
        }
    }

    fun controlMedia(context: Context, action: String, query: String = ""): JSONObject {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fun dispatchMediaKey(keyCode: Int) {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        return when (action.lowercase(Locale.US)) {
            "play" -> {
                if (query.isNotBlank()) {
                    runCatching {
                        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                            putExtra(SearchManager.QUERY, query)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                } else {
                    dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                }
                JSONObject().put("success", true).put("action", "play").put("query", query)
            }
            "pause" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
                JSONObject().put("success", true).put("action", "pause")
            }
            "toggle", "play_pause" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                JSONObject().put("success", true).put("action", "play_pause")
            }
            "next", "skip" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                JSONObject().put("success", true).put("action", "next")
            }
            "previous", "prev" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                JSONObject().put("success", true).put("action", "previous")
            }
            "stop" -> {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_STOP)
                JSONObject().put("success", true).put("action", "stop")
            }
            else -> JSONObject().put("success", false).put("error", "Unknown media action: $action")
        }
    }

    fun setTimer(context: Context, seconds: Int, label: String = "Jarvis Timer"): JSONObject {
        val effectiveSec = seconds.coerceAtLeast(1)
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, effectiveSec)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            JSONObject().apply {
                put("success", true)
                put("seconds", effectiveSec)
                put("label", label)
            }
        } catch (e: Exception) {
            JSONObject().put("success", false).put("error", "Timer failed: ${e.message}")
        }
    }

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String = "Jarvis Alarm"): JSONObject {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, h)
                putExtra(AlarmClock.EXTRA_MINUTES, m)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            JSONObject().apply {
                put("success", true)
                put("hour", h)
                put("minute", m)
                put("label", label)
            }
        } catch (e: Exception) {
            JSONObject().put("success", false).put("error", "Alarm failed: ${e.message}")
        }
    }

    fun navigateTo(context: Context, destination: String): JSONObject {
        val raw = destination.trim()
        if (raw.isEmpty()) return JSONObject().put("success", false).put("error", "Destination required")
        // Resolve saved memory alias (e.g. "home", "work", "office")
        val resolved = recallMemory(stateDir(context), query = raw)
            .firstOrNull { it.key.equals(raw, ignoreCase = true) }?.value ?: raw

        return try {
            val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(resolved)}")).apply {
                setPackage("com.google.android.apps.maps")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(navIntent)
            } catch (_: Exception) {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(resolved)}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(webIntent)
            }
            JSONObject().apply {
                put("success", true)
                put("destination", resolved)
                put("resolved_from_memory", resolved != raw)
            }
        } catch (e: Exception) {
            JSONObject().put("success", false).put("error", "Navigation failed: ${e.message}")
        }
    }

    fun openWhatsApp(context: Context, number: String, text: String = ""): JSONObject {
        val cleanNum = number.filter { it.isDigit() || it == '+' }.trimStart('+')
        if (cleanNum.isEmpty()) {
            return JSONObject().put("success", false).put("error", "Valid phone number required")
        }
        val uriBuilder = StringBuilder("https://wa.me/$cleanNum")
        if (text.isNotBlank()) {
            uriBuilder.append("?text=").append(Uri.encode(text))
        }
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriBuilder.toString())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            JSONObject().apply {
                put("success", true)
                put("number", cleanNum)
                put("text", text)
            }
        } catch (e: Exception) {
            JSONObject().put("success", false).put("error", "WhatsApp open failed: ${e.message}")
        }
    }

    fun placeCall(context: Context, number: String): JSONObject {
        val clean = number.trim()
        if (clean.isEmpty()) return JSONObject().put("success", false).put("error", "Phone number required")
        return try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(clean)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            JSONObject().apply {
                put("success", true)
                put("number", clean)
                put("action", "DIALER_OPENED")
            }
        } catch (e: Exception) {
            JSONObject().put("success", false).put("error", "Call failed: ${e.message}")
        }
    }

    fun sendSms(context: Context, number: String, text: String): JSONObject {
        val clean = number.trim()
        if (clean.isEmpty()) return JSONObject().put("success", false).put("error", "Recipient required")
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(clean)}")).apply {
                putExtra("sms_body", text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            JSONObject().apply {
                put("success", true)
                put("number", clean)
                put("text", text)
                put("action", "SMS_COMPOSER_OPENED")
            }
        } catch (e: Exception) {
            JSONObject().put("success", false).put("error", "SMS failed: ${e.message}")
        }
    }

    // ── 7. 10-Point System & Service Diagnostics ─────────────────────────────

    fun runDiagnostics(context: Context): List<DiagnosticCheck> {
        val dir = stateDir(context)
        val bridgeRunning = AndroidApiBridgeServer.isRunning.value
        val cursorRunning = CursorServer.isRunningState.value
        val a11yConnected = ScreenSpoofAccessibilityService.isConnected()
        val overlayGranted = Settings.canDrawOverlays(context)
        val termuxStatus = TermuxBridge.checkStatus(context)
        val commanderState = DesktopCommanderManager.state.value
        val rootAvailable = ShellRunner.isRootAvailable()

        val statFs = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val freeGb = statFs?.let { (it.availableBytes / (1024.0 * 1024.0 * 1024.0)) } ?: 0.0
        val totalGb = statFs?.let { (it.totalBytes / (1024.0 * 1024.0 * 1024.0)) } ?: 0.0

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val availRamMb = memInfo.availMem / (1024 * 1024)
        val totalRamMb = memInfo.totalMem / (1024 * 1024)

        val memCount = loadMemories(dir).size
        val noteCount = loadNotes(dir).size
        val pinCount = loadPins(dir).size
        val miniAppCount = listMiniAppsInDir(dir).size

        return listOf(
            DiagnosticCheck(
                id = "android_api_bridge",
                label = "Android API Bridge (:9898)",
                healthy = bridgeRunning,
                statusText = if (bridgeRunning) "ONLINE" else "OFFLINE",
                detail = if (bridgeRunning) "Listening on 127.0.0.1:9898 with Jarvis capability suite" else "Tap Start Bridge to enable"
            ),
            DiagnosticCheck(
                id = "cursor_ai_server",
                label = "Cursor AI Server (:8899)",
                healthy = cursorRunning,
                statusText = if (cursorRunning) "ONLINE" else "OFFLINE",
                detail = if (cursorRunning) "Sub-250ms gesture & screen-spoof engine ready" else "Cursor HTTP server stopped"
            ),
            DiagnosticCheck(
                id = "accessibility_service",
                label = "ScreenSpoof Accessibility",
                healthy = a11yConnected,
                statusText = if (a11yConnected) "CONNECTED" else "DISABLED",
                detail = if (a11yConnected) "UI hierarchy reader & root-free touch injector active" else "Enable ScreenSpoof in Android Accessibility Settings"
            ),
            DiagnosticCheck(
                id = "overlay_permission",
                label = "Floating HUD & Cursor Overlay",
                healthy = overlayGranted,
                statusText = if (overlayGranted) "GRANTED" else "NEEDED",
                detail = if (overlayGranted) "Display over other apps permission active" else "Grant 'Display over other apps' for floating orb & cursor"
            ),
            DiagnosticCheck(
                id = "termux_bridge",
                label = "Termux Native Bridge",
                healthy = termuxStatus == TermuxStatus.READY,
                statusText = termuxStatus.label,
                detail = termuxStatus.description
            ),
            DiagnosticCheck(
                id = "mcp_remote_daemon",
                label = "MCP Remote Daemon",
                healthy = commanderState == com.jarves.mh.commander.CommanderState.CONNECTED,
                statusText = commanderState.name,
                detail = "Desktop Commander remote tunnel status: ${commanderState.name}"
            ),
            DiagnosticCheck(
                id = "root_access",
                label = "Root Shell (/su)",
                healthy = rootAvailable,
                statusText = if (rootAvailable) "ROOTED" else "NON-ROOT",
                detail = if (rootAvailable) "Unrestricted su shell available" else "Using rootless Accessibility & PRoot bridges"
            ),
            DiagnosticCheck(
                id = "storage_health",
                label = "Internal Storage",
                healthy = freeGb >= 1.5,
                statusText = String.format(Locale.US, "%.1f GB Free", freeGb),
                detail = String.format(Locale.US, "%.1f GB free of %.1f GB total", freeGb, totalGb)
            ),
            DiagnosticCheck(
                id = "memory_ram",
                label = "System RAM",
                healthy = !memInfo.lowMemory,
                statusText = "${availRamMb} MB Free",
                detail = "${availRamMb} MB available of ${totalRamMb} MB total"
            ),
            DiagnosticCheck(
                id = "jarvis_store",
                label = "Jarvis Local Knowledge Store",
                healthy = true,
                statusText = "${memCount + noteCount + pinCount + miniAppCount} Items",
                detail = "$memCount memories • $noteCount notes • $pinCount pins • $miniAppCount mini-apps"
            )
        )
    }

    fun diagnosticsJson(context: Context): JSONObject {
        val checks = runDiagnostics(context)
        val arr = JSONArray()
        checks.forEach { arr.put(it.toJson()) }
        val healthyCount = checks.count { it.healthy }
        return JSONObject().apply {
            put("success", true)
            put("healthy_count", healthyCount)
            put("total_checks", checks.size)
            put("checks", arr)
        }
    }

    // ── 8. Natural-Language Instant Command Parser & Executor ────────────────

    sealed interface ParsedIntent {
        data class Torch(val enable: Boolean) : ParsedIntent
        data object Battery : ParsedIntent
        data class Volume(val action: String, val level: Int? = null) : ParsedIntent
        data class Brightness(val level: Int) : ParsedIntent
        data class Timer(val seconds: Int, val label: String) : ParsedIntent
        data class Alarm(val hour: Int, val minute: Int) : ParsedIntent
        data class Media(val action: String, val query: String = "") : ParsedIntent
        data class Navigate(val destination: String) : ParsedIntent
        data class Remember(val key: String, val value: String) : ParsedIntent
        data class Recall(val query: String) : ParsedIntent
        data class Note(val title: String, val body: String) : ParsedIntent
        data class Pin(val title: String, val value: String) : ParsedIntent
        data class Speak(val text: String) : ParsedIntent
        data class MathPercent(val percent: Double, val total: Double, val result: Double) : ParsedIntent
        data object Diagnostics : ParsedIntent
        data class Unknown(val raw: String) : ParsedIntent
    }

    /**
     * Pure, unit-testable natural language parser for instant Jarvis commands.
     */
    fun parseNaturalCommand(input: String): ParsedIntent {
        val raw = input.trim()
        val q = raw.lowercase(Locale.US)

        // 1. Flashlight / Torch
        if (q.contains("flashlight") || q.contains("torch")) {
            val on = !q.contains("off") && !q.contains("disable") && !q.contains("stop")
            return ParsedIntent.Torch(on)
        }

        // 2. Battery
        if (q == "battery" || q.contains("battery") || q.contains("charge level")) {
            return ParsedIntent.Battery
        }

        // 3. Volume
        val volSet = Pattern.compile("(?:set )?volume (?:to )?(\\d+)%?", Pattern.CASE_INSENSITIVE).matcher(raw)
        if (volSet.find()) {
            val lvl = volSet.group(1)?.toIntOrNull() ?: 50
            return ParsedIntent.Volume("set", lvl)
        }
        if (q.contains("volume up") || q.contains("raise volume") || q.contains("louder")) {
            return ParsedIntent.Volume("up")
        }
        if (q.contains("volume down") || q.contains("lower volume") || q.contains("quieter")) {
            return ParsedIntent.Volume("down")
        }
        if (q == "mute" || q == "mute volume") return ParsedIntent.Volume("mute")
        if (q == "unmute" || q == "unmute volume") return ParsedIntent.Volume("unmute")

        // 4. Brightness
        val brightMatch = Pattern.compile("brightness (?:to )?(\\d+)%?", Pattern.CASE_INSENSITIVE).matcher(raw)
        if (brightMatch.find()) {
            val pct = (brightMatch.group(1)?.toIntOrNull() ?: 50).coerceIn(0, 255)
            val level = if (pct <= 100 && raw.contains("%")) (pct * 255) / 100 else pct
            return ParsedIntent.Brightness(level)
        }

        // 5. Timer
        val timerMatch = Pattern.compile(
            "timer (?:for )?(\\d+)\\s*(min(?:ute)?s?|sec(?:ond)?s?|hours?|hrs?)",
            Pattern.CASE_INSENSITIVE
        ).matcher(raw)
        if (timerMatch.find()) {
            val num = timerMatch.group(1)?.toIntOrNull() ?: 1
            val unit = timerMatch.group(2)?.lowercase(Locale.US) ?: "minutes"
            val secs = when {
                unit.startsWith("sec") -> num
                unit.startsWith("hour") || unit.startsWith("hr") -> num * 3600
                else -> num * 60
            }
            return ParsedIntent.Timer(secs, "$num $unit")
        }

        // 6. Alarm
        val alarmMatch = Pattern.compile(
            "alarm (?:for )?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?",
            Pattern.CASE_INSENSITIVE
        ).matcher(raw)
        if (alarmMatch.find()) {
            var hour = alarmMatch.group(1)?.toIntOrNull() ?: 7
            val min = alarmMatch.group(2)?.toIntOrNull() ?: 0
            val ampm = alarmMatch.group(3)?.lowercase(Locale.US)
            if (ampm == "pm" && hour < 12) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            return ParsedIntent.Alarm(hour, min)
        }

        // 7. Memory: "remember key is value" or "remember key: value"
        if (q.startsWith("remember ")) {
            val rest = raw.substring(9).trim()
            val split = rest.split(Regex("\\s+(?:is|=|:)\\s+|:"), limit = 2)
            return if (split.size == 2) {
                ParsedIntent.Remember(split[0].trim(), split[1].trim())
            } else {
                ParsedIntent.Remember(rest.take(32), rest)
            }
        }
        if (q.startsWith("recall") || q.startsWith("what do you remember")) {
            val query = raw.replace(Regex("^(?i)(recall|what do you remember about|what do you remember)\\s*"), "").trim()
            return ParsedIntent.Recall(query)
        }

        // 8. Notes & Pins
        if (q.startsWith("note ") || q.startsWith("add note ")) {
            val body = raw.replace(Regex("^(?i)(add )?note\\s*:?\\s*"), "").trim()
            val title = body.take(32).ifEmpty { "Quick Note" }
            return ParsedIntent.Note(title, body)
        }
        if (q.startsWith("pin ")) {
            val v = raw.substring(4).trim()
            return ParsedIntent.Pin(v.take(32).ifEmpty { "Pinned" }, v)
        }

        // 9. Speak / TTS
        if (q.startsWith("say ") || q.startsWith("speak ")) {
            val text = raw.replace(Regex("^(?i)(say|speak)\\s+"), "").trim()
            return ParsedIntent.Speak(text)
        }

        // 10. Navigation
        if (q == "take me home") return ParsedIntent.Navigate("Home")
        if (q.startsWith("navigate to ")) {
            return ParsedIntent.Navigate(raw.substring(12).trim())
        }

        // 11. Media
        if (q == "pause" || q == "pause music" || q == "stop music") return ParsedIntent.Media("pause")
        if (q == "next" || q == "next song" || q == "skip") return ParsedIntent.Media("next")
        if (q == "previous" || q == "previous song") return ParsedIntent.Media("previous")
        if (q == "play" || q == "play music") return ParsedIntent.Media("play")
        if (q.startsWith("play ")) return ParsedIntent.Media("play", raw.substring(5).trim())

        // 12. Quick Math Percent
        val pctMatch = Pattern.compile("(?:what(?:'s| is) )?(\\d+(?:\\.\\d+)?)% of (\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE).matcher(raw)
        if (pctMatch.find()) {
            val pct = pctMatch.group(1)?.toDoubleOrNull() ?: 0.0
            val total = pctMatch.group(2)?.toDoubleOrNull() ?: 0.0
            return ParsedIntent.MathPercent(pct, total, (pct / 100.0) * total)
        }

        // 13. Diagnostics
        if (q == "diagnostics" || q == "health" || q == "status" || q == "doctor") {
            return ParsedIntent.Diagnostics
        }

        return ParsedIntent.Unknown(raw)
    }

    fun executeNaturalCommand(context: Context, input: String): JSONObject {
        val dir = stateDir(context)
        return when (val intent = parseNaturalCommand(input)) {
            is ParsedIntent.Torch -> {
                val res = setTorch(context, intent.enable)
                res.put("reply", if (intent.enable) "🔦 Flashlight turned ON." else "🔦 Flashlight turned OFF.")
            }
            is ParsedIntent.Battery -> {
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
                val pct = bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                JSONObject().apply {
                    put("success", true)
                    put("percentage", pct)
                    put("reply", "🔋 Battery is at $pct%.")
                }
            }
            is ParsedIntent.Volume -> {
                val res = setOrAdjustVolume(context, "music", intent.level, intent.action)
                res.put("reply", "🔊 Music volume ${intent.action} (${res.optInt("percent")}%).")
            }
            is ParsedIntent.Brightness -> {
                val res = setBrightness(context, intent.level)
                res.put("reply", "☀️ Screen brightness set to ${res.optInt("percent")}%.")
            }
            is ParsedIntent.Timer -> {
                val res = setTimer(context, intent.seconds, "Jarvis Timer")
                res.put("reply", "⏳ Timer set for ${intent.label}.")
            }
            is ParsedIntent.Alarm -> {
                val res = setAlarm(context, intent.hour, intent.minute)
                res.put("reply", String.format(Locale.US, "⏰ Alarm set for %02d:%02d.", intent.hour, intent.minute))
            }
            is ParsedIntent.Media -> {
                val res = controlMedia(context, intent.action, intent.query)
                val desc = if (intent.query.isNotBlank()) "Playing '${intent.query}'" else "Media: ${intent.action}"
                res.put("reply", "🎵 $desc")
            }
            is ParsedIntent.Navigate -> {
                val res = navigateTo(context, intent.destination)
                res.put("reply", "🧭 Navigating to ${res.optString("destination", intent.destination)}...")
            }
            is ParsedIntent.Remember -> {
                val item = rememberMemory(dir, intent.key, intent.value)
                JSONObject().apply {
                    put("success", true)
                    put("memory", item.toJson())
                    put("reply", "🧠 Remembered: ${item.key} = ${item.value}")
                }
            }
            is ParsedIntent.Recall -> {
                val items = recallMemory(dir, intent.query)
                val summary = if (items.isEmpty()) "No matching memories found."
                else items.take(5).joinToString(" • ") { "${it.key}: ${it.value}" }
                JSONObject().apply {
                    put("success", true)
                    put("count", items.size)
                    put("reply", "🧠 $summary")
                }
            }
            is ParsedIntent.Note -> {
                val item = saveNote(dir, intent.title, intent.body)
                JSONObject().apply {
                    put("success", true)
                    put("note", item.toJson())
                    put("reply", "📝 Saved note: ${item.title}")
                }
            }
            is ParsedIntent.Pin -> {
                val item = createPin(dir, intent.title, intent.value)
                JSONObject().apply {
                    put("success", true)
                    put("pin", item.toJson())
                    put("reply", "📌 Pinned: ${item.value}")
                }
            }
            is ParsedIntent.Speak -> {
                val res = speak(context, intent.text)
                res.put("reply", "🗣️ Speaking: \"${intent.text}\"")
            }
            is ParsedIntent.MathPercent -> {
                JSONObject().apply {
                    put("success", true)
                    put("value", intent.result)
                    put("reply", "🔢 ${intent.percent}% of ${intent.total} = ${intent.result}")
                }
            }
            is ParsedIntent.Diagnostics -> {
                val diag = diagnosticsJson(context)
                diag.put("reply", "🛡️ System Health: ${diag.optInt("healthy_count")}/${diag.optInt("total_checks")} checks online.")
            }
            is ParsedIntent.Unknown -> {
                JSONObject().apply {
                    put("success", false)
                    put("reply", "Unrecognized instant command '${intent.raw}'. Try: 'flashlight on', 'battery', 'volume up', 'timer for 5 min', 'remember key is value', or 'diagnostics'.")
                }
            }
        }
    }
}
