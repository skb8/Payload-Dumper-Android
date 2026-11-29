package com.rajmani7584.payloaddumper.model

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OtaMetadataReaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val reader = OtaMetadataReader {
        File("src/main/res/raw/ota_metadata_descriptor.pb").inputStream()
    }

    @Test
    fun readsTextMetadataFromSeekableOtaZip() {
        val text = "ota-type=AB\npre-device=example\npost-sdk-level=37\n"
        val zip = zipOf(
            "payload.bin" to ByteArray(40_000),
            "META-INF/com/android/metadata.pb" to byteArrayOf(0x08, 0x01),
            "META-INF/com/android/metadata" to text.encodeToByteArray()
        )

        assertEquals(
            OtaMetadata("META-INF/com/android/metadata", text),
            zip.inputStream().use { reader.read(it.channel) }
        )
    }

    @Test
    fun decodesProtobufMetadataFromStreamingZip() {
        // OtaMetadata { type: AB, postcondition: { sdk_level: "37" } }
        val protobuf = byteArrayOf(0x08, 0x01, 0x32, 0x04, 0x2a, 0x02, 0x33, 0x37)
        val zip = zipOf(
            "payload.bin" to ByteArray(40_000),
            "META-INF/com/android/metadata.pb" to protobuf
        )

        assertEquals(
            OtaMetadata(
                "META-INF/com/android/metadata.pb",
                "type: AB\npostcondition {\n  sdk_level: \"37\"\n}\n"
            ),
            zip.inputStream().use { reader.read(it) {} }
        )
    }

    @Test
    fun reportsMissingMetadata() {
        val zip = zipOf("payload.bin" to byteArrayOf(1))

        assertNull(zip.inputStream().use { reader.read(it.channel) })
    }

    @Test
    fun stopsReadingOversizedMetadataWithUnknownEntrySize() {
        val zip = zipOf("META-INF/com/android/metadata" to ByteArray(256 * 1024 + 1))

        assertThrows(OtaMetadataTooLargeException::class.java) {
            zip.inputStream().use { reader.read(it) {} }
        }
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): File {
        val file = temp.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }
}
