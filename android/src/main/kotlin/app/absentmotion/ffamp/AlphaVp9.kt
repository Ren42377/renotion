package app.absentmotion.ffamp

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import app.absentmotion.media.DesktopFrameInput
import app.absentmotion.media.StopReading
import app.absentmotion.media.Yuv
import app.absentmotion.media.openDecoder
import app.absentmotion.media.videoColorStandard
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

/** WebM carries the VP9 matte in BlockAdditional, invisible to MediaExtractor. */
internal class AlphaVp9(private val file: FfampSource, private val track: Int) : DesktopFrameInput {
    private val table = Table(file, track)
    private val format = file.format(track)
    private val w = format.getInteger(MediaFormat.KEY_WIDTH)
    private val h = format.getInteger(MediaFormat.KEY_HEIGHT)
    private val cw = (w + 1) / 2
    private val ch = (h + 1) / 2
    override val timestamps = table.pts.sortedArray()
    override val colorStandard = if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD))
        videoColorStandard(format.getInteger(MediaFormat.KEY_COLOR_STANDARD)) else 0
    override val fullRange = file.info(track)[13] != 0L
    init { require(w > 0 && h > 0 && w.toLong() * h <= 4096L * 4096) }
    private val y = ByteBuffer.allocateDirect(w * h)
    private val u = ByteBuffer.allocateDirect(cw * ch)
    private val v = ByteBuffer.allocateDirect(cw * ch)
    private val a = ByteBuffer.allocateDirect(w * h)
    private val colour = Lane(false)
    private val matte = try { Lane(true) } catch (t: Throwable) { colour.close(); throw t }
    private var last = Long.MIN_VALUE

    private inner class Lane(private val mask: Boolean) {
        private val decoder = openDecoder(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_VP9, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(w * h, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)))
        }, null)
        private val info = MediaCodec.BufferInfo()
        private var next = 0
        private var drained = false

        fun seek(index: Int) {
            if (next != 0 || drained) decoder.flush()
            next = index
            drained = false
        }

        suspend fun take(time: Long): Long? {
            var deadline = System.nanoTime() + 10_000_000_000L
            while (true) {
                coroutineContext.ensureActive()
                if (coroutineContext[StopReading]?.now?.invoke() == true) return null
                if (System.nanoTime() > deadline) throw IOException("VP9 decoder stalled")
                val input = if (drained) -1 else decoder.dequeueInputBuffer(1000)
                if (input >= 0) {
                    if (next >= table.count) {
                        decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        drained = true
                    } else {
                        val bytes = checkNotNull(decoder.getInputBuffer(input))
                        bytes.clear()
                        val n = if (mask) FfampNative.readAlpha(file.handle, track, next, bytes)
                            else FfampNative.read(file.handle, track, next, bytes, 0)
                        if (n <= 0) throw IOException("Invalid VP9 colour/alpha packet at " + table.pts[next])
                        decoder.queueInputBuffer(input, 0, n, table.pts[next++], 0)
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, 3000)
                if (index < 0) continue
                deadline = System.nanoTime() + 10_000_000_000L
                try {
                    if (info.size > 0 && info.presentationTimeUs >= time) {
                        val image = decoder.getOutputImage(index) ?: throw IOException("No VP9 image")
                        image.use {
                            val rect = it.cropRect
                            require(rect.width() == w && rect.height() == h)
                            copy(it.planes[0], rect.left, rect.top, w, h, if (mask) a else y)
                            if (!mask) {
                                copy(it.planes[1], rect.left / 2, rect.top / 2, cw, ch, u)
                                copy(it.planes[2], rect.left / 2, rect.top / 2, cw, ch, v)
                            }
                        }
                        return info.presentationTimeUs
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return null
                } finally { decoder.releaseOutputBuffer(index, false) }
            }
        }

        fun close() { runCatching { decoder.release() } }
    }

    private fun copy(plane: Image.Plane, x: Int, y: Int, width: Int, height: Int, out: ByteBuffer) {
        val input = plane.buffer.duplicate()
        out.clear()
        for (row in 0 until height) {
            val pos = (row + y) * plane.rowStride + x * plane.pixelStride
            if (plane.pixelStride == 1) {
                input.limit(input.capacity()).position(pos).limit(pos + width)
                out.put(input)
            } else for (col in 0 until width) out.put(input.get(pos + col * plane.pixelStride))
        }
        out.flip()
    }

    override suspend fun read(wanted: List<Long>, consume: suspend (Long, Yuv) -> Unit): Int {
        var i = 0
        while (i < wanted.size) {
            val time = wanted[i]
            if (last == Long.MIN_VALUE || time <= last || time - last > 2_000_000) {
                val key = table.syncBefore(time)
                colour.seek(key)
                matte.seek(key)
            }
            last = Long.MIN_VALUE // cancellation invalidates both decoder positions
            val pts = colour.take(time) ?: break
            val maskPts = matte.take(time) ?: break
            if (pts != maskPts) throw IOException("VP9 alpha out of sync")
            last = pts
            val image = Yuv(y, w, 1, u, v, cw, 1, 0, 0, w, h, a)
            while (i < wanted.size && wanted[i] <= pts) consume(wanted[i++], image)
        }
        return i
    }

    override fun close() { colour.close(); matte.close(); file.close() }
}
