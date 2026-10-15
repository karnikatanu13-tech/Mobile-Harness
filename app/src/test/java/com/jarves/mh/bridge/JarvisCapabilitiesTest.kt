package com.jarves.mh.bridge

import com.jarves.mh.ui.extractInteractiveTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class JarvisCapabilitiesTest {

    @Test
    fun persistentMemoryNotesPinsRemindersAndMiniAppsRoundTrip() {
        val tempDir = Files.createTempDirectory("jarvis-store-test").toFile()
        try {
            // 1. Memory
            val mem = JarvisStateStore.rememberMemory(tempDir, "home", "Bengaluru, India", "locations")
            assertEquals("home", mem.key)
            val recalled = JarvisStateStore.recallMemory(tempDir, "home")
            assertEquals(1, recalled.size)
            assertEquals("Bengaluru, India", recalled.first().value)
            assertTrue(JarvisStateStore.forgetMemory(tempDir, "home"))
            assertTrue(JarvisStateStore.recallMemory(tempDir, "home").isEmpty())

            // 2. Notes
            val note = JarvisStateStore.saveNote(tempDir, "Release Plan", "Ship Jarvis v2 inside Mobile-Harness")
            assertEquals(1, JarvisStateStore.listNotes(tempDir, "Jarvis").size)
            assertTrue(JarvisStateStore.deleteNote(tempDir, note.id))
            assertTrue(JarvisStateStore.listNotes(tempDir).isEmpty())

            // 3. Pins
            val pin = JarvisStateStore.createPin(tempDir, "Repo", "https://github.com/techjarves/Mobile-Harness")
            assertEquals(1, JarvisStateStore.listPins(tempDir).size)
            assertTrue(JarvisStateStore.dismissPin(tempDir, pin.id))
            assertTrue(JarvisStateStore.listPins(tempDir).isEmpty())

            // 4. Reminders
            val rem = JarvisStateStore.createReminder(tempDir, "Run regression suite", 1_800_000_000_000L)
            assertEquals(1, JarvisStateStore.listReminders(tempDir).size)
            assertTrue(JarvisStateStore.completeReminder(tempDir, rem.id))
            assertTrue(JarvisStateStore.listReminders(tempDir, includeCompleted = false).isEmpty())
            assertEquals(1, JarvisStateStore.listReminders(tempDir, includeCompleted = true).size)

            // 5. JarvisBrowser Mini-App
            val app = JarvisStateStore.renderMiniApp(
                dir = tempDir,
                appId = "sys-monitor",
                title = "System Monitor",
                html = "<h1>Hello Jarvis</h1>"
            )
            assertTrue(app.file.exists())
            assertTrue(app.file.readText().contains("ANDROID_BRIDGE_URL"))
            assertEquals(1, JarvisStateStore.listMiniAppsInDir(tempDir).size)
            assertTrue(JarvisStateStore.deleteMiniApp(tempDir, "sys-monitor"))
            assertTrue(JarvisStateStore.listMiniAppsInDir(tempDir).isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun naturalCommandParserRecognizesCoreJarvisIntents() {
        val torchOn = JarvisStateStore.parseNaturalCommand("Turn on the flashlight")
        assertTrue(torchOn is JarvisStateStore.ParsedIntent.Torch && torchOn.enable)

        val torchOff = JarvisStateStore.parseNaturalCommand("torch off")
        assertTrue(torchOff is JarvisStateStore.ParsedIntent.Torch && !torchOff.enable)

        val timer = JarvisStateStore.parseNaturalCommand("set a timer for 5 minutes")
        assertTrue(timer is JarvisStateStore.ParsedIntent.Timer && timer.seconds == 300)

        val alarm = JarvisStateStore.parseNaturalCommand("set alarm for 7:30 pm")
        assertTrue(alarm is JarvisStateStore.ParsedIntent.Alarm && alarm.hour == 19 && alarm.minute == 30)

        val remember = JarvisStateStore.parseNaturalCommand("remember stack is Kotlin Compose")
        assertTrue(
            remember is JarvisStateStore.ParsedIntent.Remember &&
                remember.key == "stack" &&
                remember.value == "Kotlin Compose"
        )

        val math = JarvisStateStore.parseNaturalCommand("what is 25% of 480")
        assertTrue(math is JarvisStateStore.ParsedIntent.MathPercent && math.result == 120.0)

        val nav = JarvisStateStore.parseNaturalCommand("navigate to Indiranagar")
        assertTrue(nav is JarvisStateStore.ParsedIntent.Navigate && nav.destination == "Indiranagar")
    }

    @Test
    fun cliViewerExtractsInteractiveTargetsFromWireframe() {
        val sampleWireframe = """
            === SCREEN SPOOF WIREFRAME ===
            [BUTTON] "Connect to ChatGPT" center=(540, 1180) bounds=[80,1120][1000,1240]
            [INPUT] "Search model" center=(420, 340) bounds=[40,300][800,380]
            [OCR] "ONLINE" center=(920, 120) bounds=[880,100][960,140]
        """.trimIndent()

        val targets = extractInteractiveTargets(sampleWireframe)
        assertEquals(3, targets.size)
        assertEquals("Connect to ChatGPT", targets[0].label)
        assertEquals(540, targets[0].x)
        assertEquals(1180, targets[0].y)
    }
}
