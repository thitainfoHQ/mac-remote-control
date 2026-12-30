package dev.macremote.rfb

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Client for the Screen Sharing server built into macOS (RFB 3.8, account sign-in, ZRLE). */
class RfbClient(private val sink: PixelSink, private val listener: Listener) {
    /** All callbacks arrive on background threads. */
    interface Listener {
        fun onConnected(name: String, width: Int, height: Int)
        fun onResized(width: Int, height: Int)
        fun onFrame()
        /** [error] is null when [close] was called. */
        fun onClosed(error: String?)
    }

    private val socket = Socket()
    private val sender = Executors.newSingleThreadExecutor()
    private lateinit var input: DataInputStream
    private lateinit var output: DataOutputStream
    @Volatile private var closed = false
    private var width = 0
    private var height = 0

    fun start(host: String, port: Int, user: String, password: String) {
        Thread({
            var error: String? = null
            try {
                open(host, port)
                handshake(user, password)
                readLoop()
            } catch (e: RfbException) { error = e.message
            } catch (e: java.net.UnknownHostException) { error = "Can't find \"$host\". Check the address, and that Tailscale is on."
            } catch (e: java.net.ConnectException) { error = "The Mac refused the connection. Is Screen Sharing turned on?"
            } catch (e: java.net.SocketTimeoutException) { error = "The Mac didn't answer. It may be asleep, off, or on another network."
            } catch (e: java.io.EOFException) { error = "The Mac closed the connection."
            } catch (e: Exception) { error = "Connection lost (${e.message ?: e.javaClass.simpleName})" }
            val byUser = closed
            shutdown()
            listener.onClosed(if (byUser) null else error)
        }, "rfb-reader").start()
    }

    fun close() { closed = true; shutdown() }

    private fun shutdown() {
        runCatching { socket.close() }
        sender.shutdownNow()
    }

    private fun open(host: String, port: Int) {
        val address = InetAddress.getAllByName(host).firstOrNull(::isPrivateAddress)
            ?: throw RfbException("Blocked: \"$host\" is a public internet address. Use the Mac's Tailscale or home Wi-Fi address.")
        socket.tcpNoDelay = true
        socket.keepAlive = true
        socket.connect(InetSocketAddress(address, port), 10_000)
        socket.soTimeout = 15_000
        input = DataInputStream(BufferedInputStream(socket.getInputStream(), 1 shl 16))
        output = DataOutputStream(socket.getOutputStream())
    }

    private fun handshake(user: String, password: String) {
        val banner = ByteArray(12).also(input::readFully).toString(Charsets.US_ASCII)
        if (!banner.startsWith("RFB ")) throw RfbException("That address isn't a Mac with Screen Sharing.")
        output.write("RFB 003.008\n".toByteArray())

        val count = input.readUnsignedByte()
        if (count == 0) throw RfbException(reason())
        val types = List(count) { input.readUnsignedByte() }
        if (AppleAuth.SECURITY_TYPE !in types)
            throw RfbException("This Mac doesn't offer account sign-in for Screen Sharing (offers $types).")
        output.writeByte(AppleAuth.SECURITY_TYPE)

        val generator = input.readUnsignedShort()
        val size = input.readUnsignedShort()
        if (size !in 64..1024) throw RfbException("The Mac sent invalid sign-in data")
        val prime = ByteArray(size).also(input::readFully)
        val serverKey = ByteArray(size).also(input::readFully)
        val answer = AppleAuth.respond(generator, prime, serverKey, user, password)
        output.write(answer.credentials + answer.publicKey)
        if (input.readInt() != 0)
            throw RfbException("Sign-in failed. Check the user name and password, and that this user is allowed in Screen Sharing settings.")

        output.writeByte(1) // share the screen, don't disconnect other viewers
        val w = input.readUnsignedShort(); val h = input.readUnsignedShort()
        input.skipFully(16)
        val name = readBytes(input.readInt(), 4096).toString(Charsets.UTF_8)
        resize(w, h)
        output.write(message {
            writeByte(0); write(ByteArray(3))
            writeByte(32); writeByte(24); writeByte(0); writeByte(1)
            repeat(3) { writeShort(255) }
            writeByte(16); writeByte(8); writeByte(0); write(ByteArray(3))
        })
        val encodings = intArrayOf(ENC_ZRLE, ENC_COPY, ENC_RAW, ENC_DESKTOP_SIZE)
        output.write(message { writeByte(2); writeByte(0); writeShort(encodings.size); encodings.forEach(::writeInt) })
        socket.soTimeout = 0
        listener.onConnected(name, w, h)
        requestFrame(incremental = false)
    }

    private fun readLoop() {
        val zrle = ZrleDecoder()
        try {
            while (!closed) when (val type = input.readUnsignedByte()) {
                0 -> { val resized = readUpdate(zrle); listener.onFrame(); requestFrame(!resized) }
                1 -> { input.skipFully(3); input.skipFully(input.readUnsignedShort() * 6) }
                2 -> Unit
                3 -> { input.skipFully(3); val n = input.readInt(); if (n < 0) throw RfbException("Unexpected clipboard data"); input.skipFully(n) }
                else -> throw RfbException("Unexpected message $type from the Mac")
            }
        } finally { zrle.close() }
    }

    private fun readUpdate(zrle: ZrleDecoder): Boolean {
        input.skipFully(1)
        var resized = false
        repeat(input.readUnsignedShort()) {
            val x = input.readUnsignedShort(); val y = input.readUnsignedShort()
            val w = input.readUnsignedShort(); val h = input.readUnsignedShort()
            val encoding = input.readInt()
            if (encoding == ENC_DESKTOP_SIZE) {
                resize(w, h); listener.onResized(w, h); resized = true
                return@repeat
            }
            if (x + w > width || y + h > height) throw RfbException("Screen update outside the screen")
            when (encoding) {
                ENC_RAW -> {
                    val row = ByteArray(w * 4); val px = IntArray(w)
                    for (line in 0 until h) {
                        input.readFully(row)
                        for (i in 0 until w) px[i] = rgb(row[i * 4 + 2].toInt() and 255, row[i * 4 + 1].toInt() and 255, row[i * 4].toInt() and 255)
                        sink.setPixels(px, w, x, y + line, w, 1)
                    }
                }
                ENC_COPY -> {
                    val sx = input.readUnsignedShort(); val sy = input.readUnsignedShort()
                    if (sx + w > width || sy + h > height) throw RfbException("Screen copy outside the screen")
                    sink.copyRect(sx, sy, x, y, w, h)
                }
                ENC_ZRLE -> zrle.decode(readBytes(input.readInt(), w * h * 4 + 65536), x, y, w, h, sink)
                else -> throw RfbException("Unsupported screen encoding $encoding")
            }
        }
        return resized
    }

    private fun resize(w: Int, h: Int) {
        if (w !in 1..16384 || h !in 1..16384 || w * h > 40_000_000) throw RfbException("Unsupported screen size ${w}x$h")
        width = w; height = h
        sink.resize(w, h)
    }

    private fun requestFrame(incremental: Boolean) {
        val w = width; val h = height
        send { writeByte(3); writeByte(if (incremental) 1 else 0); writeShort(0); writeShort(0); writeShort(w); writeShort(h) }
    }

    fun pointer(x: Int, y: Int, buttons: Int) = send { writeByte(5); writeByte(buttons); writeShort(x); writeShort(y) }

    fun key(keysym: Int, down: Boolean) = send { writeByte(4); writeByte(if (down) 1 else 0); writeShort(0); writeInt(keysym) }

    /** Spaces out scripted input, so the Mac doesn't drop keys or miss a window opening. */
    fun pause(ms: Long) = enqueue { Thread.sleep(ms) }

    private fun send(build: DataOutputStream.() -> Unit) { val bytes = message(build); enqueue { output.write(bytes) } }

    private fun enqueue(work: () -> Unit) {
        try {
            sender.execute { try { work() } catch (_: Exception) { runCatching { socket.close() } } }
        } catch (_: RejectedExecutionException) { /* already disconnected */ }
    }

    private fun message(build: DataOutputStream.() -> Unit) =
        ByteArrayOutputStream().also { DataOutputStream(it).build() }.toByteArray()

    private fun reason() = "The Mac refused: " + readBytes(input.readInt(), 4096).toString(Charsets.UTF_8)

    private fun readBytes(n: Int, max: Int): ByteArray {
        if (n !in 0..max) throw RfbException("Unexpected data size from the Mac")
        return ByteArray(n).also(input::readFully)
    }

    private fun DataInputStream.skipFully(n: Int) {
        var left = n
        while (left > 0) { val s = skipBytes(left); if (s > 0) left -= s else { readByte(); left-- } }
    }

    companion object {
        const val ENC_RAW = 0
        const val ENC_COPY = 1
        const val ENC_ZRLE = 16
        const val ENC_DESKTOP_SIZE = -223

        /** Home network, this device, or Tailscale (100.64.0.0/10 and fd00::/8). */
        fun isPrivateAddress(a: InetAddress): Boolean {
            if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress) return true
            val b = a.address
            return if (a is Inet6Address) b[0].toInt() and 0xfe == 0xfc
            else b[0].toInt() == 100 && b[1].toInt() and 0xc0 == 0x40
        }
    }
}
