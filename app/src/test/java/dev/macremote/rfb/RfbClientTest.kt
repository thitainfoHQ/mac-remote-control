package dev.macremote.rfb

import dev.macremote.MacSession
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS

class RfbClientTest {
    private class Screen : PixelSink {
        var w = 0; var px = IntArray(0)
        override fun resize(width: Int, height: Int) { w = width; px = IntArray(width * height) }
        override fun setPixels(pixels: IntArray, stride: Int, x: Int, y: Int, w: Int, h: Int) { for (r in 0 until h) pixels.copyInto(px, (y + r) * this.w + x, r * stride, r * stride + w) }
        override fun copyRect(srcX: Int, srcY: Int, x: Int, y: Int, w: Int, h: Int) = Unit
    }

    private class Events : RfbClient.Listener {
        val frame = CountDownLatch(1); val closed = CountDownLatch(1); var error: String? = null
        override fun onConnected(name: String, width: Int, height: Int) = assertEquals("Fake Mac", name)
        override fun onResized(width: Int, height: Int) = Unit
        override fun onFrame() = frame.countDown()
        override fun onClosed(error: String?) { this.error = error; closed.countDown() }
    }

    @Test fun signsInDecodesTheScreenAndSendsInput() = FakeMac().start().use { mac ->
        val screen = Screen(); val events = Events(); val client = RfbClient(screen, events)
        client.start("127.0.0.1", mac.port, mac.user, mac.password)
        assertTrue("no frame: ${events.error}", events.frame.await(10, SECONDS))
        for (y in 0 until mac.h) for (x in 0 until mac.w) assertEquals("pixel $x,$y", mac.color(x, y), screen.px[y * mac.w + x])
        client.pointer(12, 34, 1); client.key(Keys.COMMAND, true)
        assertEquals("mouse 1 12,34", mac.events.poll(5, SECONDS))
        assertEquals("key down ffed", mac.events.poll(5, SECONDS))
        client.close()
        assertTrue(events.closed.await(5, SECONDS)); assertNull(events.error)
    }

    @Test fun reportsAWrongPassword() = FakeMac().start().use { mac ->
        val events = Events()
        RfbClient(Screen(), events).start("127.0.0.1", mac.port, mac.user, "nope")
        assertTrue(events.closed.await(10, SECONDS))
        assertTrue(events.error!!.startsWith("Sign-in failed"))
    }

    @Test fun onlyAllowsPrivateAddresses() {
        fun ok(ip: String) = RfbClient.isPrivateAddress(InetAddress.getByName(ip))
        listOf("192.168.1.5", "10.0.0.2", "127.0.0.1", "100.64.0.1", "100.127.9.9", "fd7a:115c:a1e0::1").forEach { assertTrue(it, ok(it)) }
        listOf("8.8.8.8", "100.63.0.1", "100.128.0.1", "2606:4700::1111").forEach { assertFalse(it, ok(it)) }
    }

    @Test fun parsesAddresses() {
        assertEquals("my-mac" to 5900, MacSession.parseAddress(" my-mac "))
        assertEquals("10.0.2.2" to 5999, MacSession.parseAddress("10.0.2.2:5999"))
        assertEquals("fd7a::1" to 5900, MacSession.parseAddress("fd7a::1"))
        assertEquals("fd7a::1" to 5901, MacSession.parseAddress("[fd7a::1]:5901"))
        assertNull(MacSession.parseAddress("mac:abc")); assertNull(MacSession.parseAddress(""))
    }

    /** Not a test: FAKE_MAC_PORT=5999 ./gradlew test --tests '*runFakeMac' gives an emulator something to connect to. */
    @Test fun runFakeMac() {
        val port = System.getenv("FAKE_MAC_PORT")?.toIntOrNull()
        assumeTrue(port != null)
        FakeMac(port!!, w = 1512, h = 982).start().use { mac ->
            val log = java.io.File(System.getenv("FAKE_MAC_LOG") ?: "/dev/null")
            val end = System.currentTimeMillis() + 15 * 60_000
            while (System.currentTimeMillis() < end) mac.events.poll(1, SECONDS)?.let { log.appendText(it + "\n") }
        }
    }
}
