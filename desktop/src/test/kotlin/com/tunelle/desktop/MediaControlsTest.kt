package com.tunelle.desktop

import androidx.compose.ui.awt.ComposeWindow
import com.tunelle.data.model.Song
import java.awt.GraphicsEnvironment
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class MediaControlsTest {
    @Test fun guidsLieAsWindowsReadsThem() {
        val expected = intArrayOf(0xf4, 0x3f, 0xfa, 0x99, 0x42, 0x17, 0xa6, 0x42, 0x90, 0x2e, 0x08, 0x7d, 0x41, 0xf9, 0x65, 0xec)
        assertArrayEquals(ByteArray(16) { expected[it].toByte() }, MediaControls.guid("99fa3ff4-1742-42a6-902e-087d41f965ec"))
    }

    /** Windows takes a song, its cover included, and holds its title. On Windows with a display only. */
    @Test fun windowsTakesTheSong() {
        assumeTrue(WindowsFrame.isWindows && !GraphicsEnvironment.isHeadless())
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait { window = ComposeWindow().apply { setBounds(50, 50, 300, 200); isVisible = true } }
        try {
            var failure: Throwable? = null
            Thread {
                failure = runCatching {
                    assertTrue("Windows' media controls connect", MediaControls.connect(window.windowHandle))
                    val cover = javaClass.classLoader.getResourceAsStream("logo/app.svg")!!.readBytes()
                    MediaControls.describe(Song("4NRXx6U8ABQ", "Blinding Lights é 東", "The Weeknd", null, albumName = "After Hours"), cover)
                    assertEquals("Blinding Lights é 東", MediaControls.titleHeld())
                    MediaControls.describe(Song("XXYlFuWEuKI", "Save Your Tears", "", null), null)
                    assertEquals("Save Your Tears", MediaControls.titleHeld())
                }.exceptionOrNull()
            }.apply { start(); join(30_000) }
            failure?.let { throw it }
        } finally {
            SwingUtilities.invokeAndWait { window.dispose() }
        }
    }

    @Test fun aSecondStartShowsTheFirst() {
        val note = Files.createTempDirectory("instance").resolve("instance").toFile()
        val shown = CountDownLatch(1)
        val first = SingleInstance(note)
        assertTrue("the first runs", first.claim { shown.countDown() })
        assertFalse("the second doesn't", SingleInstance(note).claim { })
        assertTrue("the first is shown", shown.await(5, TimeUnit.SECONDS))
        // Once the first has gone, the note it left leads nowhere and the next one runs.
        first.close()
        val next = SingleInstance(note)
        assertTrue("the next runs", next.claim { })
        next.close()
    }
}
