package dev.macremote

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.macremote.rfb.Keys
import dev.macremote.rfb.PixelSink
import dev.macremote.rfb.RfbClient

/** The live connection plus the state the screens show. Public members are main-thread only. */
class MacSession : ViewModel() {
    enum class Phase { Idle, Connecting, Connected }

    var phase by mutableStateOf(Phase.Idle); private set
    var error by mutableStateOf<String?>(null)
    var macName by mutableStateOf(""); private set
    var screen by mutableStateOf<Bitmap?>(null); private set
    var frame by mutableIntStateOf(0); private set
    var cursorX by mutableFloatStateOf(0f); private set
    var cursorY by mutableFloatStateOf(0f); private set
    /** Modifier keys currently latched on the on-screen keyboard. */
    var modifiers by mutableStateOf(emptySet<Int>()); private set

    private val main = Handler(Looper.getMainLooper())
    private var client: RfbClient? = null
    private var buttons = 0

    private class BitmapSink : PixelSink {
        @Volatile lateinit var bitmap: Bitmap
        override fun resize(width: Int, height: Int) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff000000.toInt()); setHasAlpha(false) }
        }
        override fun setPixels(pixels: IntArray, stride: Int, x: Int, y: Int, w: Int, h: Int) {
            if (w > 0 && h > 0) bitmap.setPixels(pixels, 0, stride, x, y, w, h)
        }
        override fun copyRect(srcX: Int, srcY: Int, x: Int, y: Int, w: Int, h: Int) {
            if (w <= 0 || h <= 0) return
            val px = IntArray(w * h)
            bitmap.getPixels(px, 0, w, srcX, srcY, w, h)
            bitmap.setPixels(px, 0, w, x, y, w, h)
        }
    }

    fun connect(address: String, user: String, password: String) {
        disconnect()
        val (host, port) = parseAddress(address) ?: run { error = "That address doesn't look right."; return }
        error = null
        phase = Phase.Connecting
        val sink = BitmapSink()
        lateinit var mine: RfbClient
        fun ui(block: () -> Unit) { main.post { if (client === mine) block() } }
        mine = RfbClient(sink, object : RfbClient.Listener {
            override fun onConnected(name: String, width: Int, height: Int) {
                val b = sink.bitmap
                ui {
                    screen = b; macName = name; phase = Phase.Connected
                    cursorX = width / 2f; cursorY = height / 2f
                    // A small nudge wakes a sleeping display without clicking anything.
                    movePointer(1f, 0f)
                }
            }
            override fun onResized(width: Int, height: Int) { val b = sink.bitmap; ui { screen = b; movePointer(0f, 0f) } }
            override fun onFrame() = ui { frame++ }
            override fun onClosed(error: String?) = ui { this@MacSession.error = error; reset() }
        })
        client = mine
        mine.start(host, port, user, password)
    }

    fun disconnect() {
        releaseAll()
        client?.close()
        reset()
    }

    private fun reset() {
        client = null; phase = Phase.Idle; screen = null; buttons = 0; modifiers = emptySet()
    }

    override fun onCleared() = disconnect()

    // Pointer ---------------------------------------------------------------------------------

    fun movePointer(dx: Float, dy: Float) = pointTo(cursorX + dx, cursorY + dy)

    fun pointTo(x: Float, y: Float) {
        val s = screen ?: return
        cursorX = x.coerceIn(0f, s.width - 1f); cursorY = y.coerceIn(0f, s.height - 1f)
        sendPointer()
    }

    fun button(mask: Int, down: Boolean) {
        buttons = if (down) buttons or mask else buttons and mask.inv()
        sendPointer()
    }

    fun click(mask: Int = LEFT) { button(mask, true); button(mask, false) }

    /** Positive [steps] scroll towards the top (or left when [horizontal]). */
    fun scroll(steps: Int, horizontal: Boolean) {
        val mask = if (horizontal) (if (steps > 0) 32 else 64) else (if (steps > 0) 8 else 16)
        repeat(minOf(kotlin.math.abs(steps), 10)) { click(mask) }
    }

    private fun sendPointer() { client?.pointer(cursorX.toInt(), cursorY.toInt(), buttons) }

    // Keyboard --------------------------------------------------------------------------------

    fun toggleModifier(key: Int) { modifiers = if (key in modifiers) modifiers - key else modifiers + key }

    /** Presses [key] with the latched modifiers, then releases them. */
    fun press(key: Int) { chord(key, *modifiers.toIntArray()); modifiers = emptySet() }

    fun pressChar(c: Char) = press(Keys.forCodePoint((if (Keys.SHIFT in modifiers) Keys.shifted(c) else c).code))

    fun chord(key: Int, vararg mods: Int) {
        val c = client ?: return
        mods.forEach { c.key(it, true) }
        c.key(key, true); c.key(key, false)
        mods.reversed().forEach { c.key(it, false) }
    }

    fun type(text: String) {
        val c = client ?: return
        text.codePoints().forEach { cp ->
            if (cp < 128 && Keys.needsShift(cp.toChar())) chord(Keys.forCodePoint(cp), Keys.SHIFT) else chord(Keys.forCodePoint(cp))
            c.pause(12)
        }
    }

    fun typePassword(password: String) { type(password); chord(Keys.RETURN) }

    fun openApp(name: String) {
        val c = client ?: return
        chord(' '.code, Keys.COMMAND); c.pause(500)
        type(name); c.pause(500)
        chord(Keys.RETURN)
    }

    private fun releaseAll() { if (buttons != 0) { buttons = 0; sendPointer() } }

    companion object {
        const val LEFT = 1
        const val RIGHT = 4

        /** "host", "host:port", "[v6]:port" or a bare IPv6 address. */
        fun parseAddress(text: String): Pair<String, Int>? {
            val t = text.trim().removePrefix("vnc://").trimEnd('/')
            if (t.isEmpty() || t.any { it.isWhitespace() }) return null
            if (t.count { it == ':' } > 1 && !t.startsWith("[")) return t to 5900
            val end = if (t.startsWith("[")) t.indexOf(']') + 1 else t.indexOf(':').let { if (it < 0) t.length else it }
            val host = t.substring(0, end).trim('[', ']')
            val rest = t.substring(end)
            val port = if (rest.isEmpty()) 5900 else rest.removePrefix(":").toIntOrNull() ?: return null
            return if (host.isEmpty() || port !in 1..65535) null else host to port
        }
    }
}
