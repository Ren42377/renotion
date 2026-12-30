package app.absentmotion.audio

import app.absentmotion.model.Layer
import app.absentmotion.model.Scene
import app.absentmotion.model.resolvedAt
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// Render automation on a worker ahead of playback. The mixer only reads prepared
// frame samples. Offline export evaluates missing samples synchronously.
internal class ExpressionAudio(private val scene: Scene, private val id: Long, private val offline: Boolean) {
    private val frames = ConcurrentHashMap<Int,Layer>()
    @Volatile private var wanted = -1
    private fun prepare(frame: Int): Layer? {
        val time = scene.frameTime(frame)
        val result = scene.resolvedAt(time).layer(id) ?: return null
        frames[frame] = result
        if (frames.size > 72) frames.keys.removeIf { it < frame - 40 || it > frame + 40 }
        return result
    }

    fun at(ms: Double): Layer? {
        val frame = scene.frameAt(ms.roundToInt().coerceAtLeast(0))
        if (offline) return frames[frame] ?: prepare(frame)
        if (frame != wanted) {
            wanted = frame
            worker.execute {
                for (i in frame..frame+8) {
                    if (wanted !in frame..frame+8) break
                    if (!frames.containsKey(i)) prepare(i)
                }
            }
        }
        return frames[frame] ?: frames[frame-1]
    }
    companion object {
        private val worker = ThreadPoolExecutor(1,1,10,TimeUnit.SECONDS,ArrayBlockingQueue(32),
            { r -> Thread(r,"Expression audio").apply { isDaemon = true } },ThreadPoolExecutor.DiscardOldestPolicy())
    }
}
