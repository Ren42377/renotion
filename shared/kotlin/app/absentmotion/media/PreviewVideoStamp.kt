package app.absentmotion.media

import app.absentmotion.model.LayerTrack
import app.absentmotion.model.Scene
import app.absentmotion.model.videoTracks
import app.absentmotion.model.resolvedAt

internal data class PreviewVideoStamp(val scene: Scene, val timeMs: Int, val playing: Boolean, val uri: String? = null) {
    fun matches(scene: Scene, timeMs: Int, playing: Boolean): Boolean =
        this.scene == scene && if (playing) this.playing || this.timeMs == timeMs else this.timeMs == timeMs
}

internal data class VideoSample(val track: LayerTrack, val timeMs: Double) {
    val layer get() = track.layer
    val scene get() = track.scene
}

private const val WARM_MS = 1000

internal fun List<LayerTrack>.activeVideoSamples(ms: Int): List<VideoSample> {
    var active: ArrayList<VideoSample>? = null
    for (track in this) {
        val time = track.timeAt(ms.toDouble(), activeOnly = true) ?: continue
        if (active == null) active = ArrayList()
        active.add(VideoSample(track, time.ms))
    }
    return active ?: emptyList()
}

internal fun Scene.activeVideoSamples(timeMs: Int) = resolvedAt(timeMs).videoTracks().activeVideoSamples(timeMs)

internal fun Scene.videoSamples(
    timeMs: Int, playing: Boolean, warm: Boolean,
    tracks: List<LayerTrack> = resolvedAt(timeMs).videoTracks(),
    now: List<VideoSample> = tracks.activeVideoSamples(timeMs),
): List<VideoSample> {
    if (!warm) return now
    if (now.size == tracks.size) return now
    val rest = tracks.filter { track ->
        track.endMs > timeMs - WARM_MS && track.startMs <= timeMs + WARM_MS && now.none { it.track === track }
    }
    if (rest.isEmpty()) return now
    val frame = frameAt(timeMs)
    fun nearest(step: Int): List<VideoSample> {
        for (i in 1..fps * WARM_MS / 1000) {
            val next = frame + step * i
            if (next < 0) break
            val samples = rest.activeVideoSamples(frameStart(next))
            if (samples.isNotEmpty()) return samples
        }
        return emptyList()
    }
    val forward = nearest(1)
    val near = if (playing) forward else forward + nearest(-1)
    if (near.isEmpty()) return now
    return now + near.distinctBy { it.layer.id }.filter { sample -> now.none { it.layer.id == sample.layer.id } }
}

internal enum class PreviewStatus { Ready, PreviousFrame, Waiting }

// Neighbouring clips can be warming in a decoder. Only visible clips can hold up presentation.
internal inline fun List<VideoSample>.previewStatus(
    scene: Scene, timeMs: Int, playing: Boolean, failed: (Long) -> Boolean, installed: (Long) -> PreviewVideoStamp?,
): PreviewStatus {
    var status = PreviewStatus.Ready
    for (sample in this) {
        val id = sample.layer.id
        if (failed(id)) continue
        val stamp = installed(id) ?: return PreviewStatus.Waiting
        if (stamp.matches(scene, timeMs, playing)) continue
        if (stamp.uri != sample.track.videoUri) return PreviewStatus.Waiting
        status = PreviewStatus.PreviousFrame
    }
    return status
}
