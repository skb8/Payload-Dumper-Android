package com.rajmani7584.payloaddumper.model

import com.google.protobuf.DescriptorProtos.FileDescriptorSet
import com.google.protobuf.Descriptors
import com.google.protobuf.DynamicMessage
import com.google.protobuf.TextFormat
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.channels.SeekableByteChannel
import java.util.zip.ZipInputStream
import org.apache.commons.compress.archivers.zip.ZipFile

internal class OtaMetadataReader(private val openDescriptor: () -> InputStream) {
    fun read(channel: SeekableByteChannel): OtaMetadata? =
        ZipFile.builder()
            .setSeekableByteChannel(channel)
            .setIgnoreLocalFileHeader(true)
            .get().use { zip ->
                val entry = zip.getEntry(TEXT_ENTRY) ?: zip.getEntry(PROTO_ENTRY) ?: return null
                if (entry.size > MAX_METADATA_BYTES) throw OtaMetadataTooLargeException()
                zip.getInputStream(entry).use { decode(entry.name, it) }
            }

    fun read(stream: InputStream, checkCancellation: () -> Unit): OtaMetadata? =
        ZipInputStream(stream.buffered()).use { zip ->
            val buffer = ByteArray(32 * 1024)
            checkCancellation()
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == TEXT_ENTRY || entry.name == PROTO_ENTRY) {
                    if (entry.size > MAX_METADATA_BYTES) throw OtaMetadataTooLargeException()
                    return decode(entry.name, zip)
                }
                while (zip.read(buffer) != -1) {
                    checkCancellation()
                }
                entry = zip.nextEntry
            }
            null
        }

    private fun decode(entry: String, input: InputStream): OtaMetadata {
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            if (output.size() + count > MAX_METADATA_BYTES) throw OtaMetadataTooLargeException()
            output.write(buffer, 0, count)
        }
        val bytes = output.toByteArray()
        val text = if (entry == PROTO_ENTRY) {
            // Descriptor generated from AOSP tools/releasetools/ota_metadata.proto
            // at 045a3d6a3e359633a14853a5a5e1e4f2a11cbdae using protoc --descriptor_set_out.
            val fileProto = openDescriptor().use { FileDescriptorSet.parseFrom(it).getFile(0) }
            val descriptor = Descriptors.FileDescriptor.buildFrom(fileProto, emptyArray())
                .findMessageTypeByName("OtaMetadata")
            val message = DynamicMessage.parseFrom(descriptor, bytes)
            TextFormat.printer().escapingNonAscii(false).printToString(message)
        } else {
            bytes.decodeToString(throwOnInvalidSequence = true)
        }
        if (text.isBlank()) throw IOException("Empty OTA metadata")
        if (text.length > MAX_METADATA_BYTES) throw OtaMetadataTooLargeException()
        return OtaMetadata(entry, text)
    }

    private companion object {
        const val TEXT_ENTRY = "META-INF/com/android/metadata"
        const val PROTO_ENTRY = "META-INF/com/android/metadata.pb"
        const val MAX_METADATA_BYTES = 256 * 1024
    }
}

internal data class OtaMetadata(val entry: String, val text: String)

internal class OtaMetadataTooLargeException : IOException()
