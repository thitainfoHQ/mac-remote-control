package dev.macremote.rfb

import java.util.zip.DataFormatException
import java.util.zip.Inflater

class RfbException(message: String) : Exception(message)

/** Where decoded pixels go. Kept free of Android types so the protocol runs in JVM tests. */
interface PixelSink {
    fun resize(width: Int, height: Int)
    fun setPixels(pixels: IntArray, stride: Int, x: Int, y: Int, w: Int, h: Int)
    fun copyRect(srcX: Int, srcY: Int, x: Int, y: Int, w: Int, h: Int)
}

/** One zlib stream that lives as long as the connection, as ZRLE and Zlib require. */
class ZlibStream {
    private val inflater = Inflater()
    private val buf = ByteArray(65536)
    private var pos = 0
    private var limit = 0

    fun feed(data: ByteArray) {
        pos = 0; limit = 0
        inflater.setInput(data)
    }

    fun u8(): Int {
        if (pos == limit) fill()
        return buf[pos++].toInt() and 0xff
    }

    private fun fill() {
        pos = 0
        limit = try { inflater.inflate(buf) } catch (e: DataFormatException) {
            throw RfbException("Corrupt screen data")
        }
        if (limit <= 0) throw RfbException("Truncated screen data")
    }

    /** Three bytes, blue first: matches the pixel format the client asks for. */
    fun cpixel(): Int { val b = u8(); val g = u8(); val r = u8(); return rgb(r, g, b) }

    fun close() = inflater.end()
}

fun rgb(r: Int, g: Int, b: Int) = (0xff shl 24) or (r shl 16) or (g shl 8) or b

class ZrleDecoder {
    private val zlib = ZlibStream()
    private val tile = IntArray(64 * 64)
    private val palette = IntArray(128)

    fun decode(data: ByteArray, x: Int, y: Int, w: Int, h: Int, out: PixelSink) {
        zlib.feed(data)
        for (ty in 0 until h step 64) for (tx in 0 until w step 64) {
            val tw = minOf(64, w - tx); val th = minOf(64, h - ty)
            decodeTile(tw, th)
            out.setPixels(tile, tw, x + tx, y + ty, tw, th)
        }
    }

    private fun decodeTile(tw: Int, th: Int) {
        val n = tw * th
        val sub = zlib.u8()
        when {
            sub == 0 -> for (i in 0 until n) tile[i] = zlib.cpixel()
            sub == 1 -> tile.fill(zlib.cpixel(), 0, n)
            sub <= 16 -> {
                for (i in 0 until sub) palette[i] = zlib.cpixel()
                val bits = if (sub == 2) 1 else if (sub <= 4) 2 else 4
                val mask = (1 shl bits) - 1
                var i = 0
                repeat(th) {
                    var left = 0; var byte = 0
                    repeat(tw) {
                        if (left == 0) { byte = zlib.u8(); left = 8 }
                        left -= bits
                        tile[i++] = palette[(byte shr left) and mask]
                    }
                }
            }
            sub == 128 -> {
                var i = 0
                while (i < n) { val c = zlib.cpixel(); i = run(c, i, n) }
            }
            sub >= 130 -> {
                for (i in 0 until sub - 128) palette[i] = zlib.cpixel()
                var i = 0
                while (i < n) {
                    val b = zlib.u8()
                    val c = palette[b and 0x7f]
                    if (b and 0x80 != 0) i = run(c, i, n) else tile[i++] = c
                }
            }
            else -> throw RfbException("Unknown screen tile type $sub")
        }
    }

    private fun run(color: Int, from: Int, n: Int): Int {
        var len = 1
        do { val b = zlib.u8(); len += b } while (b == 255 && len <= n)
        if (from + len > n) throw RfbException("Corrupt screen tile")
        tile.fill(color, from, from + len)
        return from + len
    }

    fun close() = zlib.close()
}
