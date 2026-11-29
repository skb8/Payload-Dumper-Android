package com.rajmani7584.payloaddumper.model

import java.io.DataInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

internal fun OtaMetadataReader.read(url: URL, checkCancellation: () -> Unit): OtaMetadata? {
    checkCancellation()
    val connection = openRange(url, "bytes=-$WINDOW_SIZE")
    try {
        return when (connection.responseCode) {
            HttpURLConnection.HTTP_OK -> read(connection.inputStream, checkCancellation)
            HttpURLConnection.HTTP_PARTIAL -> {
                val tail = connection.readRange()
                if (tail.start + tail.bytes.size != tail.length) {
                    throw IOException("Server did not return the end of the ZIP")
                }
                val validator = connection.getHeaderField("ETag")
                    ?.takeUnless { it.startsWith("W/") }
                    ?: connection.getHeaderField("Last-Modified")
                read(HttpRangeChannel(connection.url, tail, validator, checkCancellation))
            }
            else -> throw IOException("Unexpected HTTP status ${connection.responseCode}")
        }
    } finally {
        connection.disconnect()
    }
}

private class HttpRangeChannel(
    private val url: URL,
    initialWindow: RangeWindow,
    private val validator: String?,
    private val checkCancellation: () -> Unit
) : SeekableByteChannel {
    private val length = initialWindow.length
    private var window = initialWindow
    private var offset = 0L
    private var open = true

    override fun read(dst: ByteBuffer): Int {
        if (!open) throw ClosedChannelException()
        if (!dst.hasRemaining()) return 0
        if (offset >= length) return -1
        checkCancellation()
        if (offset < window.start || offset - window.start >= window.bytes.size) {
            val end = offset + minOf(WINDOW_SIZE.toLong(), length - offset) - 1
            val connection = openRange(url, "bytes=$offset-$end", validator)
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_PARTIAL) {
                    throw IOException("Server did not return the requested ZIP range")
                }
                window = connection.readRange()
                if (window.length != length || window.start != offset ||
                    window.bytes.size > end - offset + 1
                ) {
                    throw IOException("Unexpected ZIP range")
                }
            } finally {
                connection.disconnect()
            }
        }

        val index = (offset - window.start).toInt()
        val count = minOf(dst.remaining(), window.bytes.size - index)
        dst.put(window.bytes, index, count)
        offset += count
        return count
    }

    override fun position(): Long = offset

    override fun position(newPosition: Long): SeekableByteChannel {
        if (!open) throw ClosedChannelException()
        require(newPosition >= 0)
        offset = newPosition
        return this
    }

    override fun size(): Long = length
    override fun isOpen(): Boolean = open
    override fun close() { open = false }
    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()
    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()
}

private data class RangeWindow(val start: Long, val length: Long, val bytes: ByteArray)

private fun openRange(url: URL, range: String, validator: String? = null): HttpURLConnection =
    (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 15_000
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Range", range)
        validator?.let { setRequestProperty("If-Range", it) }
    }

private fun HttpURLConnection.readRange(): RangeWindow {
    val range = getHeaderField("Content-Range")?.let(CONTENT_RANGE::matchEntire)
        ?: throw IOException("Missing or invalid Content-Range")
    val (first, last, total) = range.destructured
    val start = first.toLongOrNull()
    val end = last.toLongOrNull()
    val length = total.toLongOrNull()
    if (start == null || end == null || length == null || start > end || end >= length ||
        end - start >= WINDOW_SIZE
    ) {
        throw IOException("Invalid Content-Range bounds")
    }
    val bytes = ByteArray((end - start + 1).toInt())
    DataInputStream(inputStream).use { it.readFully(bytes) }
    return RangeWindow(start, length, bytes)
}

private const val WINDOW_SIZE = 128 * 1024
private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""")
