package io.rebrowser

import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class NcmTest {
    // Independent fixture: encrypted key and music tags, 4-byte picture in a 9-byte frame.
    private val header = Base64.getDecoder().decode(
        "Q1RFTkZEQU0AACAAAAAsztXraer7FFUNRb9h3RcdsBYjVxsDEDnqglAW0i6MZ0IAAABSVVBDCAYaSycMDUQXQw4MBwoFGkpZLgFIEkwlKRIKVzIxASQkJVFbBAwGFBAIVQ5bVhogEVMgCQkpKjNWLi8PDF4AAAAAAAkAAAAEAAAAVEVTVAAAAAAA")
    private val payload = Base64.getDecoder().decode("pcqn3XKWj8dhZMws")

    @Test fun importsTagsCoverAndExactAudioSkippingPadding() {
        for (tags in listOf(false, true)) {
            val input = (header + payload).inputStream().buffered()
            val ncm = Ncm.open(input, tags)!!
            assertEquals(header.size.toLong(), ncm.headerBytes)
            assertEquals(if (tags) "{\"musicName\":\"Sample\"}" else null, ncm.metadata)
            assertEquals(if (tags) "TEST" else null, ncm.cover?.decodeToString())
            val bytes = input.readBytes()
            ncm.decode(bytes, bytes.size, 0)
            assertEquals("fLaC decoded", bytes.decodeToString())
        }
    }

    @Test fun arbitraryShortReadsPreserveMaskAcrossWrap() {
        val ncm = Ncm.open((header + payload).inputStream().buffered(), false)!!
        val mask = ByteArray(256)
        ncm.decode(mask, mask.size, 0)
        assertEquals("ff2e82c7ed1b0f4bd5b718a92a2598710c29decee21314f20fe58552f3c818ed",
            MessageDigest.getInstance("SHA-256").digest(mask).joinToString("") { "%02x".format(it) })
        val block = ByteArray(527)
        ncm.decode(block, 525, 65533L)
        assertArrayEquals(ByteArray(527) { if (it < 525) mask[(253 + it) % 256] else 0 }, block)
    }

    @Test fun plainAudioIsNotConsumed() {
        val bytes = "ID3 just an ordinary MP3".toByteArray()
        val input = bytes.inputStream().buffered()
        assertNull(Ncm.open(input, true))
        assertArrayEquals(bytes, input.readBytes())
    }

    @Test fun rejectsBrokenKeyOversizedHeaderAndTruncatedCover() {
        for (broken in listOf(header.copyOf().apply { this[16] = 0 }, header.copyOf().apply { this[13] = 127 },
                header.copyOf(20), header.copyOf(header.size - 2))) {
            assertThrows(IOException::class.java) { Ncm.open(broken.inputStream().buffered(), true) }
        }
    }
}
