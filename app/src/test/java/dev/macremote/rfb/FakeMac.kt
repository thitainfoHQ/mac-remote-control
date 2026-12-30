package dev.macremote.rfb

import java.io.*
import java.math.BigInteger
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Stands in for macOS Screen Sharing: account sign-in, ZRLE frames, and a record of input. */
class FakeMac(port: Int = 0, val user: String = "me", val password: String = "Secret 1!", val w: Int = 200, val h: Int = 130) : Closeable {
    private val server = ServerSocket(port)
    val port get() = server.localPort
    val events = LinkedBlockingQueue<String>()
    private val prime = BigInteger("FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7EDEE386BFB5A899FA5AE9F24117C4B1FE649286651ECE65381FFFFFFFFFFFFFFFF", 16)

    fun color(x: Int, y: Int) = when {
        y < h / 10 -> rgb(230, 230, 235)
        x / 64 % 2 == 0 -> rgb(40, 90, 200)
        else -> rgb(x * 255 / w, y * 255 / h, 120)
    }

    fun start() = apply { Thread { while (!server.isClosed) try { server.accept().use { serve(DataInputStream(it.getInputStream()), DataOutputStream(it.getOutputStream())) } } catch (_: IOException) {} }.apply { isDaemon = true }.start() }

    private fun serve(i: DataInputStream, o: DataOutputStream) {
        o.write("RFB 003.889\n".toByteArray()); i.readFully(ByteArray(12))
        o.write(byteArrayOf(3, 30, 33, 35)); check(i.readUnsignedByte() == 30)
        val secret = BigInteger(1000, java.util.Random(1))
        o.writeShort(2); o.writeShort(128)
        o.write(AppleAuth.fixed(prime, 128)); o.write(AppleAuth.fixed(BigInteger.TWO.modPow(secret, prime), 128))
        val sealed = ByteArray(128).also(i::readFully); val peer = BigInteger(1, ByteArray(128).also(i::readFully))
        val key = MessageDigest.getInstance("MD5").digest(AppleAuth.fixed(peer.modPow(secret, prime), 128))
        val plain = Cipher.getInstance("AES/ECB/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES")); doFinal(sealed) }
        fun field(at: Int) = plain.copyOfRange(at, at + 64).takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.UTF_8)
        if (field(0) != user || field(64) != password) { o.writeInt(1); o.writeInt(3); o.write("bad".toByteArray()); return }
        o.writeInt(0); i.readByte()
        o.writeShort(w); o.writeShort(h); o.write(ByteArray(16)); o.writeInt(8); o.write("Fake Mac".toByteArray())
        val zipped = ByteArrayOutputStream(); val zip = DeflaterOutputStream(zipped, Deflater(), true)
        while (true) when (i.readUnsignedByte()) {
            0 -> i.readFully(ByteArray(19))
            2 -> { i.readByte(); i.readFully(ByteArray(4 * i.readUnsignedShort())) }
            3 -> {
                val incremental = i.readUnsignedByte() == 1; i.readFully(ByteArray(8))
                if (!incremental) {
                    o.writeByte(0); o.writeByte(0); o.writeShort(1)
                    o.writeShort(0); o.writeShort(0); o.writeShort(w); o.writeShort(h); o.writeInt(16)
                    zipped.reset(); tiles(DataOutputStream(zip)); zip.flush()
                    o.writeInt(zipped.size()); zipped.writeTo(o); o.flush()
                }
            }
            4 -> { val d = i.readUnsignedByte(); i.readShort(); events += "key ${if (d == 1) "down" else "up"} ${i.readInt().toString(16)}" }
            5 -> { val b = i.readUnsignedByte(); events += "mouse $b ${i.readUnsignedShort()},${i.readUnsignedShort()}" }
            else -> error("unexpected client message")
        }
    }

    /** Cycles through every ZRLE tile type a tile's colours allow. */
    private fun tiles(o: DataOutputStream) {
        fun px(c: Int) { o.writeByte(c); o.writeByte(c shr 8); o.writeByte(c shr 16) }
        fun len(n: Int) { var l = n - 1; while (l >= 255) { o.writeByte(255); l -= 255 }; o.writeByte(l) }
        var k = 0
        for (ty in 0 until h step 64) for (tx in 0 until w step 64) {
            val tw = minOf(64, w - tx); val th = minOf(64, h - ty)
            val p = List(tw * th) { color(tx + it % tw, ty + it / tw) }
            val runs = mutableListOf<Pair<Int, Int>>()
            p.forEach { c -> if (runs.lastOrNull()?.first == c) runs[runs.size - 1] = c to runs.last().second + 1 else runs += c to 1 }
            val pal = p.distinct()
            when {
                pal.size == 1 -> { o.writeByte(1); px(pal[0]) }
                pal.size <= 16 && k++ % 2 == 0 -> {
                    o.writeByte(pal.size); pal.forEach(::px)
                    val bits = if (pal.size == 2) 1 else if (pal.size <= 4) 2 else 4
                    p.chunked(tw).forEach { row -> row.chunked(8 / bits).forEach { g -> var b = 0; g.forEachIndexed { n, c -> b = b or (pal.indexOf(c) shl (8 - bits * (n + 1))) }; o.writeByte(b) } }
                }
                pal.size <= 127 -> {
                    o.writeByte(128 + pal.size); pal.forEach(::px)
                    runs.forEach { (c, n) -> if (n == 1) o.writeByte(pal.indexOf(c)) else { o.writeByte(pal.indexOf(c) or 128); len(n) } }
                }
                k++ % 2 == 0 -> { o.writeByte(128); runs.forEach { (c, n) -> px(c); len(n) } }
                else -> { o.writeByte(0); p.forEach(::px) }
            }
        }
    }

    override fun close() = server.close()
}
