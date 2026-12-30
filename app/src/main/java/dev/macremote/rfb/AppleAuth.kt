package dev.macremote.rfb

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * macOS account sign-in for Screen Sharing (RFB security type 30): Diffie-Hellman, then
 * AES-128-ECB over a 128-byte block. It does not prove the server's identity, which is why
 * the app only connects to private and Tailscale addresses.
 */
object AppleAuth {
    const val SECURITY_TYPE = 30
    private const val FIELD = 64

    class Response(val credentials: ByteArray, val publicKey: ByteArray)

    fun respond(
        generator: Int, prime: ByteArray, serverKey: ByteArray,
        user: String, password: String, random: SecureRandom = SecureRandom(),
    ): Response {
        val size = prime.size
        val p = BigInteger(1, prime)
        val peer = BigInteger(1, serverKey)
        if (p.bitLength() < 512 || peer <= BigInteger.ONE || peer >= p - BigInteger.ONE)
            throw RfbException("The Mac sent invalid sign-in data")
        val secret = BigInteger(1, ByteArray(size).also(random::nextBytes))
        val shared = fixed(peer.modPow(secret, p), size)

        val block = ByteArray(FIELD * 2).also(random::nextBytes)
        putField(block, 0, user, "user name")
        putField(block, FIELD, password, "password")
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(MessageDigest.getInstance("MD5").digest(shared), "AES"))
        val encrypted = cipher.doFinal(block)
        block.fill(0)
        return Response(encrypted, fixed(BigInteger.valueOf(generator.toLong()).modPow(secret, p), size))
    }

    private fun putField(block: ByteArray, at: Int, text: String, label: String) {
        val bytes = text.toByteArray()
        if (bytes.size >= FIELD) throw RfbException("The $label is too long for Screen Sharing")
        bytes.copyInto(block, at)
        block[at + bytes.size] = 0
    }

    /** Big-endian, left-padded to exactly [size] bytes. */
    fun fixed(n: BigInteger, size: Int): ByteArray {
        val raw = n.toByteArray().let { if (it.size > size) it.copyOfRange(it.size - size, it.size) else it }
        return ByteArray(size).also { raw.copyInto(it, size - raw.size) }
    }
}
