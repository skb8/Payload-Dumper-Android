package com.rajmani7584.payloaddumper.model

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteOtaZipTest {
    private val metadata = OtaMetadata("META-INF/com/android/metadata", "ota-type=AB\n")
    private val reader = OtaMetadataReader { error("Expected text metadata") }

    @Test
    fun readsRemoteOtaWithoutDownloadingPayload() {
        val archive = archive()
        val bytesSent = AtomicInteger()
        withServer(archive, serveRanges = true, bytesSent) { url ->
            assertEquals(metadata, reader.read(url) {})
        }
        assertTrue(bytesSent.get() < archive.size / 2)
    }

    @Test
    fun readsHttpResponseWhenServerDoesNotSupportRanges() {
        withServer(archive(), serveRanges = false, AtomicInteger()) { url ->
            assertEquals(metadata, reader.read(url) {})
        }
    }

    private fun withServer(
        archive: ByteArray,
        serveRanges: Boolean,
        bytesSent: AtomicInteger,
        block: (URL) -> Unit
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ota.zip") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            val body = if (serveRanges && range != null) {
                val (first, last) = range.removePrefix("bytes=").split("-", limit = 2)
                val start = if (first.isEmpty()) maxOf(0, archive.size - last.toInt()) else first.toInt()
                val end = if (first.isEmpty()) archive.lastIndex else minOf(last.toInt(), archive.lastIndex)
                exchange.responseHeaders.set("Content-Range", "bytes $start-$end/${archive.size}")
                archive.copyOfRange(start, end + 1).also {
                    exchange.sendResponseHeaders(206, it.size.toLong())
                }
            } else {
                exchange.sendResponseHeaders(200, archive.size.toLong())
                archive
            }
            bytesSent.addAndGet(body.size)
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            block(URI("http://127.0.0.1:${server.address.port}/ota.zip").toURL())
        } finally {
            server.stop(0)
        }
    }

    private fun archive(): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry(metadata.entry))
            zip.write(metadata.text.encodeToByteArray())
            zip.closeEntry()

            val payload = ByteArray(1024 * 1024)
            val entry = ZipEntry("payload.bin").apply {
                method = ZipEntry.STORED
                size = payload.size.toLong()
                crc = CRC32().apply { update(payload) }.value
            }
            zip.putNextEntry(entry)
            zip.write(payload)
            zip.closeEntry()
        }
        return buffer.toByteArray()
    }
}
