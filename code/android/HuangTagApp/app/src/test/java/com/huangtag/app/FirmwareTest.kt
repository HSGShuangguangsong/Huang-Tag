package com.huangtag.app

import com.huangtag.app.ble.OtaTransfer
import com.huangtag.app.data.FirmwareBundle
import com.huangtag.app.data.FirmwareEndpoint
import com.huangtag.app.data.TagProtocol
import com.huangtag.app.update.FirmwareDownload
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

class FirmwareTest {
    private val fw = File("../../../firmware/ch592f_tag").canonicalFile
    private val manifestFile = fw.resolve("dist/ota/firmware.json")
    private val manifest by lazy { JSONObject(manifestFile.readText()) }
    private val bytes by lazy { checkNotNull(manifestFile.parentFile).resolve(manifest.getString("url")).readBytes() }
    private val key by lazy { File("src/main/res/raw/huang_tag_signer.der").readBytes() }
    private fun bundle() = FirmwareBundle.verify(bytes, key)

    @Test fun checksBothSignaturesDigestVersionAndLimits() {
        val pkg = bundle()
        assertArrayEquals(fw.resolve("signer.der").readBytes(), key)
        assertEquals(manifest.getString("versionName"), pkg.version)
        assertEquals(manifest.getString("sha256"), pkg.sha256)
        assertEquals(manifest.getInt("versionCode"), pkg.versionCode)
        assertEquals(manifest.getInt("size"), pkg.bytes)
        pkg.checkUpgrade("1.0", 2800)
        listOf("0", "1.-1", "1.0.0", "bad", pkg.version, "255.255").forEach {
            assertThrows(Exception::class.java) { pkg.checkUpgrade(it, 3100) }
        }
        assertThrows(Exception::class.java) { pkg.checkUpgrade("1.0", 2799) }
        assertThrows(Exception::class.java) { pkg.checkUpgrade("1.0", 3601) }
        val second = 128 + pkg.forTarget(0x1000).data.size
        for (idx in listOf(0, 4, 8, 12, 16, 20, 24, 32, 68, 128, second, second+64, bytes.lastIndex)) {
            val bad = bytes.copyOf()
            bad[idx] = (bad[idx].toInt() xor 1).toByte()
            assertThrows(Exception::class.java) { FirmwareBundle.verify(bad, key) }
        }
        assertThrows(Exception::class.java) { FirmwareBundle.verify(bytes + 0.toByte(), key) }
        assertThrows(Exception::class.java) { FirmwareBundle.verify(bytes.dropLast(1).toByteArray(), key) }
        assertThrows(Exception::class.java) { FirmwareBundle.readBounded(bytes.inputStream(), bytes.size - 1) }
        assertArrayEquals(bytes, FirmwareBundle.readBounded(bytes.inputStream(), bytes.size))
    }

    @Test fun privateWifiOrHttpsOnlyAndNoOtherFilePaths() {
        val url = FirmwareEndpoint.checked("http://192.168.1.22:8080/firmware.json")
        assertEquals("http://192.168.1.22:8080/file.bin", FirmwareEndpoint.file(url, "file.bin").toString())
        FirmwareEndpoint.checked("https://example.org/ota/firmware.json")
        FirmwareEndpoint.checked("http://172.31.0.1/firmware.json")
        for (bad in listOf("http://example.org", "http://172.32.0.1", "http://010.1.2.3",
            "http://192.168.0.1.example.org", "https://user:pass@example.org", "file://local")) {
            assertThrows(Exception::class.java) { FirmwareEndpoint.checked("$bad/firmware.json") }
        }
        for (bad in listOf("../file.bin", "http://a/file.bin", "x.bin?q", "app.apk", "%2f.bin", ".secret.bin")) {
            assertThrows(Exception::class.java) { FirmwareEndpoint.file(url, bad) }
        }
    }

    @Test fun downloadSignedPackageAndRejectTamperOversizeAndRedirect() {
        val server = ServerSocket().apply { bind(InetSocketAddress("127.0.0.1", 0)) }
        val mode = AtomicInteger(0)
        fun respond(x: java.net.Socket) {
            x.soTimeout = 2000
            val br = x.getInputStream().bufferedReader()
            val path = br.readLine().split(' ')[1]
            while (!br.readLine().isNullOrEmpty()) { /* drain headers */ }
            val m = mode.get()
            val data = when (path) {
                "/firmware.json" -> when (m) {
                    1 -> JSONObject(manifest.toString()).put("board", "wrong").toString().toByteArray()
                    2 -> JSONObject(manifest.toString()).put("sha256", "00").toString().toByteArray()
                    3 -> ByteArray(8193)
                    else -> manifestFile.readBytes()
                }
                "/" + manifest.getString("url") -> when (m) {
                    4 -> bytes.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
                    5 -> bytes + 0.toByte()
                    else -> bytes
                }
                else -> byteArrayOf()
            }
            val status = if (m == 6) "302 Found\r\nLocation: /firmware.json" else "200 OK"
            val header = "HTTP/1.1 $status\r\nContent-Length: " + data.size + "\r\nConnection: close\r\n\r\n"
            x.getOutputStream().use { out -> out.write(header.toByteArray()); out.write(data) }
        }
        val service = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { socket.use { respond(it) } }
            }
        }
        try {
            val addr = "http://127.0.0.1:" + server.localPort + "/firmware.json"
            val source = FirmwareDownload(key)
            // tests/test_kit.py can provide a live loopback server from the extracted release kit.
            System.getenv("HT_TEST_MANIFEST_URL")?.let { location ->
                require(location.startsWith("http://127.0.0.1:"))
                val retrieved = source.download(location) {}
                assertEquals(manifest.getString("sha256"), retrieved.sha256)
                println("Verified live kit through Android download code: " + retrieved.version)
            }
            val logs = mutableListOf<String>()
            assertEquals(bundle().sha256, source.download(addr) { logs += it }.sha256)
            assertEquals(2, logs.size)
            for (i in 1..6) {
                mode.set(i)
                assertThrows(Exception::class.java) { source.download(addr) {} }
            }
        } finally { server.close(); service.join(3000) }
    }

    @Test fun matchesSpecificRebootingTag() {
        val mac = "84:C2:E4:23:0B:0A"
        val id = byteArrayOf(0x48, 0x4f, 10, 11, 0x23, 0xe4.toByte())
        val alt = "86:C2:E4:23:0B:0A"
        assertEquals(alt, OtaTransfer.maintenanceAddress(mac))
        assertTrue(OtaTransfer.isTarget(mac, alt, id))
        assertFalse(OtaTransfer.isTarget(mac, mac, id))
        assertFalse(OtaTransfer.isTarget(mac, alt, id.copyOf(5)))
        assertFalse(OtaTransfer.isTarget(mac, alt, null))
        id[4] = 0
        assertFalse(OtaTransfer.isTarget(mac, alt, id))
    }

    private class Link(
        override val mtu: Int, val slot: Int, val fault: String? = null
    ) : OtaTransfer.Link {
        val frames = mutableListOf<ByteArray>()
        var reads = 0
        var busy = true
        override suspend fun write(packet: ByteArray) {
            assertTrue(packet.size <= mtu-3)
            frames += packet
        }
        override suspend fun read(): ByteArray {
            reads++
            val request = frames.last()
            val code = when {
                fault == "reject" -> 4
                request[0] == TagProtocol.CMD_IAP_ERASE && busy -> { busy = false; 1 }
                else -> 0
            }
            val ack = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
                .put(code.toByte()).put(request[0]).put(request[2]).put(request[3]).put("HT11".toByteArray())
                .putInt(if (fault == "slot" && reads > 1) 0 else slot)
                .putInt(if (fault == "downgrade") 0xffff else 256)
                .putShort(if (fault == "battery") 2700 else 3100).put(128.toByte()).put(1).array()
            if (fault == "echo") ack[2]++
            if (fault == "short") return ack.copyOf(19)
            return ack
        }
    }

    @Test fun packetContentsOnBothSlotsAndAllMtuSizes() = runTest {
        val pkg = bundle()
        for (slot in listOf(0x1000, 0x40000)) for (mtu in listOf(23, 39, 71, 135, 147, 517)) {
            val link = Link(mtu, slot)
            var sent = 0f
            OtaTransfer(link).flash(pkg) { _, p -> assertTrue(p >= sent); sent = p }
            assertEquals(0.94f, sent, 1e-5f)
            assertArrayEquals(TagProtocol.buildOtaInfoCmd(), link.frames.first())
            assertArrayEquals(TagProtocol.buildOtaEndCmd(), link.frames.last())
            assertEquals(link.frames.size+1, link.reads)
            fun payload(cmd: Byte) = link.frames.filter { it[0] == cmd }
                .flatMap { it.drop(4) }.toByteArray()
            assertArrayEquals(pkg.forTarget(slot).header, payload(TagProtocol.CMD_IAP_AUTH))
            assertArrayEquals(pkg.forTarget(slot).data, payload(TagProtocol.CMD_IAP_PROM))
            assertArrayEquals(pkg.forTarget(slot).data, payload(TagProtocol.CMD_IAP_VERIFY))
        }
    }

    @Test fun failuresBeforeEraseNeverWrite() = runTest {
        for (fault in listOf("echo", "short", "slot", "downgrade", "battery", "reject")) {
            val link = Link(147, 0x40000, fault)
            val pkg = bundle()
            assertTrue(runCatching { OtaTransfer(link).flash(pkg) { _, _ -> } }.isFailure)
            assertTrue(link.frames.none { it[0] in setOf(TagProtocol.CMD_IAP_ERASE, TagProtocol.CMD_IAP_PROM, TagProtocol.CMD_IAP_END) })
        }
    }

    @Test fun androidToCompiledBootloader() = runTest {
        val host = fw.resolve(".build/bridge" + if (File.separatorChar == '\\') ".exe" else "")
        val fixtures = listOf("test.flash", "test-b.flash").map { fw.resolve(".build/" + it) }
        val ready = host.isFile && fixtures.all { it.isFile }
        val live = System.getenv("HT_TEST_MANIFEST_URL")
        val pkg = if (live == null) {
            assumeTrue("Run firmware tests/run.py for C interoperability tests", ready)
            bundle()
        } else {
            check(ready) { "Run firmware tests/run.py before testing the complete release kit" }
            require(live.startsWith("http://127.0.0.1:"))
            FirmwareDownload(key).download(live) {}.also {
                assertEquals(manifest.getString("sha256"), it.sha256)
            }
        }
        for (fixture in fixtures) for (size in listOf(23, 147)) {
            val proc = ProcessBuilder(host.path, fixture.path).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            try {
                val sink = proc.outputStream.bufferedWriter()
                val src = proc.inputStream.bufferedReader()
                val lut = Array(256) { it.toString(16).padStart(2,'0') }
                val transport = object : OtaTransfer.Link {
                    override val mtu = size
                    override suspend fun write(packet: ByteArray) {
                        sink.write(packet.joinToString("") { lut[it.toInt() and 255] } + "\n")
                        sink.flush()
                    }
                    override suspend fun read(): ByteArray {
                        sink.write("?\n")
                        sink.flush()
                        return checkNotNull(src.readLine()).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                    }
                }
                OtaTransfer(transport).flash(pkg) { _, _ -> }
                sink.write("!\n")
                sink.flush()
                assertTrue(proc.waitFor(10, TimeUnit.SECONDS))
                assertEquals(0, proc.exitValue())
                assertEquals("OK " + pkg.versionCode, src.readLine())
                if (live != null) println("Kit " + pkg.version + " confirmed by C bootloader: " + fixture.name + ", MTU " + size)
            } finally { proc.destroyForcibly() }
        }
    }
}
