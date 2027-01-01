package com.tunelle.desktop

import java.awt.EventQueue
import java.awt.Frame
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * One Tunelle at a time: started again, from a shortcut or another app's button, it brings the
 * window already open to the front instead of opening a second player. The first one listens on a
 * port of this computer's own (never the network's), noted in ~/.tunelle; all it takes is "show".
 */
internal class SingleInstance(private val note: File) {
    private var server: ServerSocket? = null

    /** True when this is the only one running, which then answers later ones with [onShow]. */
    fun claim(onShow: () -> Unit): Boolean {
        if (askOther()) return false
        runCatching {
            val s = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
            server = s
            note.parentFile?.mkdirs()
            note.writeText(s.localPort.toString())
            Thread({
                while (!s.isClosed) runCatching {
                    s.accept().use { c ->
                        c.soTimeout = TIMEOUT_MS
                        if (c.getInputStream().readNBytes(ASK.length).decodeToString() == ASK) {
                            c.getOutputStream().apply { write(ANSWER.encodeToByteArray()); flush() }
                            onShow()
                        }
                    }
                }
            }, "single-instance").apply { isDaemon = true; start() }
        }.onFailure { System.err.println("Tunelle: can't watch for a second start: $it") }
        return true
    }

    /** Asks the one running, if the note leads to one, to show itself. */
    private fun askOther(): Boolean = runCatching {
        val port = note.readText().trim().toInt()
        Socket().use { s ->
            s.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), TIMEOUT_MS)
            s.soTimeout = TIMEOUT_MS
            // Windows lets only the program just started come to the front, unless it passes that on.
            WindowsFrame.api?.user?.AllowSetForegroundWindow(-1)
            s.getOutputStream().apply { write(ASK.encodeToByteArray()); flush() }
            s.getInputStream().readNBytes(ANSWER.length).decodeToString() == ANSWER
        }
    }.getOrDefault(false)

    fun close() { runCatching { server?.close() } }

    companion object {
        private const val ASK = "tunelle:show"
        private const val ANSWER = "tunelle:ok"
        private const val TIMEOUT_MS = 1_000

        /** Brings the window up, out of the taskbar if it's minimised. */
        fun showWindow() = EventQueue.invokeLater {
            val w = DesktopWindow.window ?: return@invokeLater
            w.extendedState = w.extendedState and Frame.ICONIFIED.inv()
            w.isVisible = true
            w.toFront()
            w.requestFocus()
            runCatching { WindowsFrame.api?.user?.SetForegroundWindow(com.sun.jna.Native.getWindowPointer(w)) }
        }
    }
}
