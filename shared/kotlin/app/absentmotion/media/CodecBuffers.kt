package app.absentmotion.media

import android.media.MediaCodec
import android.media.MediaFormat
import java.util.concurrent.TimeUnit

/** Returns true once the extractor's end-of-stream marker has been queued. */
internal fun MediaCodec.queueSample(index: Int, extractor: Demuxer, pastEnd: Boolean = false): Boolean {
    val size = if (pastEnd) -1 else extractor.readSampleData(getInputBuffer(index)!!, 0)
    if (size < 0) {
        queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        return true
    }
    queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
    extractor.advance()
    return false
}

internal inline fun MediaCodec.encoderInput(drain: () -> Unit, timeout: () -> String): Int {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
    while (System.nanoTime() < deadline) {
        val index = dequeueInputBuffer(5_000)
        if (index >= 0) return index
        drain()
    }
    error(timeout())
}

internal inline fun MediaCodec.drainEncoder(
    info: MediaCodec.BufferInfo, end: Boolean, timeout: () -> String,
    format: (MediaFormat) -> Unit, write: (Int) -> Unit,
) {
    val deadline = if (end) System.nanoTime() + TimeUnit.SECONDS.toNanos(10) else 0L
    while (true) {
        val index = dequeueOutputBuffer(info, if (end) 10_000 else 0)
        when {
            index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> format(outputFormat)
            index >= 0 -> {
                try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) write(index)
                } finally {
                    releaseOutputBuffer(index, false)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
            !end -> return
            System.nanoTime() > deadline -> error(timeout())
        }
    }
}
