package app.absentmotion.mcp

import app.absentmotion.export.*
import org.json.JSONObject

internal fun exportOptions(kinds: List<ExportKind>) = json(
    "kinds" to kinds.map { it.name },
    "containers" to Container.entries.associate { it.name to videoCodecsFor(it).map { codec -> codec.name } },
    "alpha" to listOf("Mov ProRes", "WebM Vp9"), "shortSides" to VideoResolutions.map { it.shortSide },
    "fps" to VideoFrameRates, "gifFps" to GifFrameRates,
    "image" to ImageKind.entries.map { it.name }, "audioFormat" to AudioFormat.entries.map { it.name },
    "motionBlur" to MotionBlur.entries.map { it.name }, "interpolation" to FrameInterpolation.entries.map { it.name })

internal fun ExportSettings.summary() = json("shortSide" to shortSide, "fps" to fps, "codec" to codec.name,
    "container" to container.name, "transparent" to transparent, "quality" to quality, "bitrate" to bitrate,
    "audioFormat" to audioFormat.name, "image" to image.name, "motionBlur" to motionBlur.name,
    "interpolation" to interpolation.name)

internal fun ExportSettings.configured(a: JSONObject, kind: ExportKind, projectFps: Int): ExportSettings {
    val format = Container.valueOf(a.optString("container", container.name))
    val enc = Codec.valueOf(a.optString("codec", codec.name))
    val clear = a.optBoolean("transparent", transparent)
    val side = if (a.has("shortSide")) a.int("shortSide", 1..2160) else shortSide
    val rate = if (a.has("fps")) a.int("fps", 1..120) else fps
    val gif = kind == ExportKind.Gif
    if (a.has("shortSide")) require((if (gif) GifResolutions else VideoResolutions).any { it.shortSide == side })
    if (a.has("fps")) require(if (gif) rate in GifFrameRates else rate in VideoFrameRates || rate == projectFps)
    require(enc in videoCodecsFor(format)) { "Unsupported codec and container combination" }
    require(!clear || canBeClear(format, enc)) { "Use Mov ProRes or WebM Vp9 for transparency" }
    val audioCodecs = audioCodecsFor(format)
    return copy(shortSide = side, fps = rate, container = format, codec = enc, transparent = clear,
        audio = if (audio.codec in audioCodecs) audio else audio.copy(codec = audioCodecs.first()),
        bitrate = if (a.has("bitrate")) a.int("bitrate", 0..1000000000) else bitrate,
        quality = if (a.has("quality")) a.number("quality", 0f..1f) else quality,
        image = ImageKind.valueOf(a.optString("image", image.name)),
        audioFormat = AudioFormat.valueOf(a.optString("audioFormat", audioFormat.name)),
        motionBlur = MotionBlur.valueOf(a.optString("motionBlur", motionBlur.name)),
        interpolation = FrameInterpolation.valueOf(a.optString("interpolation", interpolation.name)))
}
