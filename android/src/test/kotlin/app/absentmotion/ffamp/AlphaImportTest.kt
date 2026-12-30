package app.absentmotion.ffamp

import app.absentmotion.ai.argb
import app.absentmotion.media.Yuv
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Test

class AlphaImportTest {
    @Test fun recogniseProResWithoutClaimingOtherPrivateStreams() {
        for (tag in listOf("ap4h", "ap4x", "apcn", "apcs", "apco", "apch")) {
            assertEquals("video/prores", videoMime("video/x-ffamp-" + tag))
        }
        for (mime in listOf("video/avc", "video/x-ffamp-unkn", "audio/x-ffamp-ap4h"))
            assertEquals(mime, videoMime(mime))
    }

    @Test fun thumbnailsKeepTheMatte() {
        val channel = ByteBuffer.wrap(byteArrayOf(16, 127, 235.toByte(), 16))
        val uv = ByteBuffer.wrap(byteArrayOf(128.toByte()))
        val mask = ByteBuffer.wrap(byteArrayOf(0, 64, 128.toByte(), 255.toByte()))
        val frame = Yuv(channel, 2, 1, uv, uv, 1, 1, 0, 0, 2, 2, mask)
        assertEquals(listOf(0, 64, 128, 255), frame.argb(2, 2).map { it ushr 24 })
        assertEquals(255, Yuv(channel, 2, 1, uv, uv, 1, 1, 0, 0, 2, 2).argb(1, 1)[0] ushr 24)
    }
}
