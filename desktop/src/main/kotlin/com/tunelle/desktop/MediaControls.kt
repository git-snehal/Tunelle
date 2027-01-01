package com.tunelle.desktop

import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import com.tunelle.data.Http
import com.tunelle.data.model.Song
import com.tunelle.data.model.artworkAt
import com.tunelle.data.subsonic.Subsonic
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * What's playing, told to Windows' own media controls (System Media Transport Controls), so the
 * volume flyout, the lock screen, the keyboard's media keys and apps that show what's playing see
 * Tunelle's song and can pause, skip and seek it.
 *
 * It's a WinRT interface, called here through JNA by its place in each object's table of functions;
 * the numbers are the order the methods are declared in Windows' own headers. All calls are made
 * from one thread. Anything that fails leaves the player as it was, and off Windows none of it runs.
 */
internal object MediaControls {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "media-controls").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var controls: Pointer? = null
    private var controls2: Pointer? = null
    private var display: Pointer? = null
    private var timeline: Pointer? = null
    // Held for as long as the app runs: Windows calls into these, and JNA frees what's collected.
    private val held = mutableListOf<Any>()

    /** Whether Windows was last told the song is playing, which a press of play or pause is about. */
    @Volatile private var shownPlaying = false
    private var coverJob: Job? = null

    private data class Now(val song: Song?, val playing: Boolean)

    /** Starts telling Windows, for the window with this handle. False when Windows or JNA refuses. */
    suspend fun start(windowHandle: Long): Boolean {
        if (!WindowsFrame.isWindows || Native.POINTER_SIZE != 8 || windowHandle == 0L) return false
        if (!withContext(thread) { connect(windowHandle) }) return false
        scope.launch {
            combine(Player.queue, Player.index, Player.playing, Player.loading) { queue, index, playing, loading ->
                // A song still loading is on its way to playing: said so, or every skip would flash as a pause.
                Now(queue.getOrNull(index), playing || loading)
            }.distinctUntilChanged().collect { now -> withContext(thread) { attempt { show(now) } } }
        }
        scope.launch {
            while (true) {
                withContext(thread) { attempt { place() } }
                delay(1_000)
            }
        }
        return true
    }

    private inline fun attempt(block: () -> Unit) {
        runCatching(block).onFailure { System.err.println("Tunelle: Windows' media controls: $it") }
    }

    // ---- On the media-controls thread ------------------------------------------------

    internal fun connect(windowHandle: Long): Boolean = runCatching {
        if (controls != null) return@runCatching true
        // Already started on this thread, in whatever way, is as good.
        api.combase.RoInitialize(RO_INIT_MULTITHREADED)
        val c = use(factory("Windows.Media.SystemMediaTransportControls", "ddb0472d-c911-4a1f-86d9-dc3d71a95f5a")) {
            it.out(6, Pointer(windowHandle), guid(IID_CONTROLS))
        }
        val c2 = c.query("ea98d2f6-7f3c-4af2-a586-72889808efb1")
        // Which buttons work: play, pause, previous, next. The controls themselves wait for a song.
        for (put in intArrayOf(13, 17, 25, 27)) c.call(put, 1)
        c.call(32, handler("0557e996-7b23-5bae-aa81-ea0d671143a4") { args ->
            val button = Memory(4).also { args.call(6, it) }.getInt(0)
            scope.launch { press(button) }
        }, LongByReference())
        c2.call(13, handler("44e34f15-bdc0-50a7-ace4-39e91fb753f1") { args ->
            val at = LongByReference().also { args.call(6, it) }.value
            scope.launch { Player.seekTo((at / TICKS_PER_MS).coerceAtLeast(0)) }
        }, LongByReference())
        display = c.out(8).also { it.call(7, TYPE_MUSIC) }
        timeline = use(activate("Windows.Media.SystemMediaTransportControlsTimelineProperties")) { it.query("5125316a-c3a2-475b-8507-93534dc88f15") }
        controls2 = c2
        controls = c
        true
    }.onFailure { System.err.println("Tunelle: Windows' media controls unavailable: $it") }.getOrDefault(false)

    private fun press(button: Int) {
        when (button) {
            BUTTON_PLAY -> if (!shownPlaying) Player.toggle()
            BUTTON_PAUSE -> if (shownPlaying) Player.toggle()
            BUTTON_NEXT -> Player.next()
            BUTTON_PREVIOUS -> Player.previous()
        }
    }

    private var shownSong: Song? = null

    private fun show(now: Now) {
        val c = controls ?: return
        shownPlaying = now.playing
        if (now.song == null) {
            shownSong = null
            coverJob?.cancel()
            c.call(7, STATUS_CLOSED)
            c.call(11, 0)
            return
        }
        if (now.song.videoId != shownSong?.videoId) {
            shownSong = now.song
            describe(now.song, cover = null)
            c.call(11, 1)
            coverJob?.cancel()
            coverJob = scope.launch {
                val bytes = runCatching { download(now.song) }.getOrNull() ?: return@launch
                withContext(thread) { if (shownSong?.videoId == now.song.videoId) attempt { describe(now.song, bytes) } }
            }
        }
        c.call(7, if (now.playing) STATUS_PLAYING else STATUS_PAUSED)
        place()
    }

    /** The song's names and cover. */
    internal fun describe(song: Song, cover: ByteArray?) {
        val d = display ?: return
        use(d.out(12)) { music ->
            text(song.title) { music.call(7, it) }
            text(song.artist) { music.call(11, it) }
            use(music.query("00368462-97d3-44b9-b00f-008afcefaf18")) { more -> text(song.albumName.orEmpty()) { more.call(7, it) } }
        }
        if (cover == null) d.call(11, Pointer.NULL) else use(picture(cover)) { d.call(11, it) }
        d.call(17)
    }

    /** The title Windows holds, for the tests to read back. */
    internal fun titleHeld(): String? = display?.let { d ->
        use(d.out(12)) { music ->
            val s = music.out(6)
            api.combase.WindowsGetStringRawBuffer(s, null)?.getWideString(0).also { api.combase.WindowsDeleteString(s) }
        }
    }

    /** Where the song has got to. Windows counts on from here by itself until told again. */
    private fun place() {
        val song = shownSong ?: return
        val t = timeline ?: return
        val length = Player.durationMs().takeIf { it > 0 } ?: song.durationText?.let(Player::seconds)?.let { (it * 1000).toLong() } ?: 0L
        val at = Player.positionMs().coerceIn(0, length.coerceAtLeast(0))
        // Start, end, and how far back and forward it can be moved; then the place itself.
        t.call(7, 0L)
        t.call(9, length * TICKS_PER_MS)
        t.call(11, 0L)
        t.call(13, length * TICKS_PER_MS)
        t.call(15, at * TICKS_PER_MS)
        controls2?.call(12, t)
    }

    private fun download(song: Song): ByteArray? {
        val url = Subsonic.resolveCover(song.thumbnailUrl.artworkAt(COVER_PX)) ?: return null
        return Http.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.isSuccessful) r.body?.bytes()?.takeIf { it.isNotEmpty() } else null
        }
    }

    // ---- WinRT, by hand ------------------------------------------------------------------

    /** Calls the function at [index] in this object's table; a failure throws. */
    private fun Pointer.call(index: Int, vararg args: Any?) {
        val result = Function.getFunction(getPointer(0).getPointer(index * 8L)).invokeInt(arrayOf<Any?>(this, *args))
        check(result >= 0) { "call $index failed: ${Integer.toHexString(result)}" }
    }

    /** The same, for a function that hands an object back through its last argument. */
    private fun Pointer.out(index: Int, vararg args: Any?): Pointer {
        val r = PointerByReference()
        call(index, *args, r)
        return r.value ?: error("call $index gave nothing")
    }

    private fun Pointer.query(iid: String): Pointer = out(0, guid(iid))

    private inline fun <T> use(o: Pointer, block: (Pointer) -> T): T =
        try { block(o) } finally { Function.getFunction(o.getPointer(0).getPointer(2 * 8L)).invokeInt(arrayOf<Any?>(o)) }

    private inline fun <T> text(s: String, block: (Pointer?) -> T): T {
        val r = PointerByReference()
        check(api.combase.WindowsCreateString(WString(s), s.length, r) >= 0) { "no string" }
        // An empty string is a null handle, which is what Windows expects for one.
        return try { block(r.value) } finally { api.combase.WindowsDeleteString(r.value) }
    }

    private fun factory(name: String, iid: String): Pointer = text(name) { n ->
        val r = PointerByReference()
        val result = api.combase.RoGetActivationFactory(n, guid(iid), r)
        check(result >= 0) { "$name: ${Integer.toHexString(result)}" }
        r.value
    }

    private fun activate(name: String): Pointer = text(name) { n ->
        val r = PointerByReference()
        val result = api.combase.RoActivateInstance(n, r)
        check(result >= 0) { "$name: ${Integer.toHexString(result)}" }
        r.value
    }

    /** [bytes], a JPEG, PNG or WebP, as the stream reference a thumbnail is given as. */
    private fun picture(bytes: ByteArray): Pointer {
        val memory = api.shlwapi.SHCreateMemStream(bytes, bytes.size) ?: error("no stream")
        return use(memory) {
            val r = PointerByReference()
            val result = api.shcore.CreateRandomAccessStreamOverStream(memory, 0, guid("905a0fe1-bc53-11df-8c49-001e4fc686da"), r)
            check(result >= 0) { "cover stream: ${Integer.toHexString(result)}" }
            use(r.value) { stream ->
                use(factory("Windows.Storage.Streams.RandomAccessStreamReference", "857309dc-3fbf-4e7d-986f-ef3b1a07a964")) { it.out(8, stream) }
            }
        }
    }

    /** A GUID as it lies in memory: its first three parts little-endian, the rest as written. */
    internal fun guid(text: String): ByteArray {
        val id = UUID.fromString(text)
        val high = id.mostSignificantBits
        return ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putInt((high ushr 32).toInt()).putShort((high ushr 16).toShort()).putShort(high.toShort())
            .order(ByteOrder.BIG_ENDIAN).putLong(id.leastSignificantBits).array()
    }

    fun interface QueryInterface : Callback { fun callback(self: Pointer, iid: Pointer, out: Pointer): Int }
    fun interface CountReferences : Callback { fun callback(self: Pointer): Int }
    fun interface Invoke : Callback { fun callback(self: Pointer, sender: Pointer?, args: Pointer?): Int }

    /** An event handler Windows can call: an object of four functions, kept for the life of the app. */
    private fun handler(iid: String, onEvent: (Pointer) -> Unit): Pointer {
        val answers = listOf(iid, "00000000-0000-0000-c000-000000000046", "94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90").map(::guid)
        val query = QueryInterface { self, asked, out ->
            val known = asked.getByteArray(0, 16).let { a -> answers.any { it.contentEquals(a) } }
            out.setPointer(0, if (known) self else Pointer.NULL)
            if (known) 0 else E_NOINTERFACE
        }
        // Never freed, so there's nothing to count.
        val count = CountReferences { 2 }
        val invoke = Invoke { _, _, args ->
            if (args != null) attempt { onEvent(args) }
            0
        }
        val table = Memory(4 * 8L)
        listOf(query, count, count, invoke).forEachIndexed { i, f -> table.setPointer(i * 8L, CallbackReference.getFunctionPointer(f)) }
        val self = Memory(8).apply { setPointer(0, table) }
        held.addAll(listOf<Any>(query, count, invoke, table, self))
        return self
    }

    @Suppress("FunctionName")
    interface Combase : Library {
        fun RoInitialize(type: Int): Int
        fun RoGetActivationFactory(name: Pointer?, iid: ByteArray, out: PointerByReference): Int
        fun RoActivateInstance(name: Pointer?, out: PointerByReference): Int
        fun WindowsCreateString(text: WString, length: Int, out: PointerByReference): Int
        fun WindowsDeleteString(string: Pointer?): Int
        fun WindowsGetStringRawBuffer(string: Pointer?, length: Pointer?): Pointer?
    }

    @Suppress("FunctionName")
    interface Shlwapi : Library { fun SHCreateMemStream(bytes: ByteArray, size: Int): Pointer? }

    @Suppress("FunctionName")
    interface Shcore : Library { fun CreateRandomAccessStreamOverStream(stream: Pointer, options: Int, iid: ByteArray, out: PointerByReference): Int }

    private class Api(val combase: Combase, val shlwapi: Shlwapi, val shcore: Shcore)

    private val api by lazy {
        Api(Native.load("combase", Combase::class.java), Native.load("shlwapi", Shlwapi::class.java), Native.load("shcore", Shcore::class.java))
    }

    private const val IID_CONTROLS = "99fa3ff4-1742-42a6-902e-087d41f965ec"
    private const val RO_INIT_MULTITHREADED = 1
    private const val E_NOINTERFACE = 0x80004002.toInt()
    private const val TICKS_PER_MS = 10_000L
    private const val TYPE_MUSIC = 1
    private const val STATUS_CLOSED = 0
    private const val STATUS_PLAYING = 3
    private const val STATUS_PAUSED = 4
    private const val BUTTON_PLAY = 0
    private const val BUTTON_PAUSE = 1
    private const val BUTTON_NEXT = 6
    private const val BUTTON_PREVIOUS = 7
    private const val COVER_PX = 544
}
