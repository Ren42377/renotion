package app.absentmotion.mcp

import app.absentmotion.export.*
import org.json.JSONObject
import app.absentmotion.model.*
import app.absentmotion.audio.OfflineMix
import app.absentmotion.ai.AiSmooth
import app.absentmotion.R
import app.absentmotion.platform.bundleStore
import kotlinx.coroutines.*

internal fun exportOptions(kinds: List<ExportKind>) = json(
    "kinds" to kinds.map { it.name },
    "containers" to Container.entries.associate { it.name to videoCodecsFor(it).map { codec -> codec.name } },
    "alpha" to listOf("Mov ProRes", "WebM Vp9"), "shortSides" to VideoResolutions.map { it.shortSide },
    "audioCodecs" to Container.entries.associate { it.name to audioCodecsFor(it).map { codec -> codec.name } },
    "sampleRates" to AudioSampleRates, "audioKbps" to AudioBitratesKbps, "levels" to SmoothLevel.entries.map { it.name },
    "fps" to VideoFrameRates, "gifFps" to GifFrameRates,
    "image" to ImageKind.entries.map { it.name }, "audioFormat" to AudioFormat.entries.map { it.name },
    "motionBlur" to MotionBlur.entries.map { it.name }, "interpolation" to FrameInterpolation.entries.map { it.name })

internal fun ExportSettings.summary() = json("shortSide" to shortSide, "fps" to fps, "codec" to codec.name,
    "container" to container.name, "transparent" to transparent, "quality" to quality, "bitrate" to bitrate,
    "audioFormat" to audioFormat.name, "image" to image.name, "motionBlur" to motionBlur.name,
    "interpolation" to interpolation.name, "level" to interpolationLevel.name, "imageQuality" to imageQuality,
    "audioCodec" to audio.codec.name, "sampleRate" to audio.effectiveRate, "channels" to audio.channels,
    "audioKbps" to audio.bitrateKbps)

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
    val sound = if (a.has("audioCodec")) AudioCodec.valueOf(a.getString("audioCodec")).also { require(it in audioCodecs) }
        else audio.codec.takeIf { it in audioCodecs } ?: audioCodecs.first()
    return copy(shortSide = side, fps = rate, container = format, codec = enc, transparent = clear,
        audio = audio.copy(codec = sound, channels = if (a.has("channels")) a.int("channels",1..2) else audio.channels,
            sampleRate = a.optInt("sampleRate",audio.sampleRate).also { require(it in AudioSampleRates) },
            bitrateKbps = a.optInt("audioKbps",audio.bitrateKbps).also { require(it in AudioBitratesKbps) }),
        interpolationLevel = SmoothLevel.valueOf(a.optString("level",interpolationLevel.name)),
        imageQuality = if (a.has("imageQuality")) a.int("imageQuality",0..100) else imageQuality,
        background = if (a.has("background")) a.color("background") else background,
        bitrate = if (a.has("bitrate")) a.int("bitrate", 0..1000000000) else bitrate,
        quality = if (a.has("quality")) a.number("quality", 0f..1f) else quality,
        image = ImageKind.valueOf(a.optString("image", image.name)),
        audioFormat = AudioFormat.valueOf(a.optString("audioFormat", audioFormat.name)),
        motionBlur = MotionBlur.valueOf(a.optString("motionBlur", motionBlur.name)),
        interpolation = FrameInterpolation.valueOf(a.optString("interpolation", interpolation.name)))
}

internal class RemoteExport(private val commands: Commands) {
    private val workspace get() = commands.app
    private var owner: String? = null
    private var path = emptyList<Long>()
    private var kind = ExportKind.Video
    private var settings: ExportSettings? = null
    private var name = ""
    private var task: Task? = null
    private var estimate = 0L

    fun clear() { task = null; owner = null; settings = null; path = emptyList() }
    fun status(): JSONObject? {
        val s = settings ?: return null
        val current = task
        return json("phase" to (current?.phase ?: "idle"), "projectId" to owner,
            "jobId" to current?.id, "kind" to kind.name, "name" to name, "settings" to s.summary(),
            "progress" to current?.progress, "estimatedBytes" to estimate, "saved" to (current?.phase == "done"),
            "failure" to current?.error, "note" to current?.note, "confirmation" to (current?.error == "manual_confirmation_required"),
            "blocked" to current?.error?.takeIf { it.startsWith("manual_") },
            "where" to (current?.result as? JSONObject)?.optString("where"),
            "uris" to (current?.result as? JSONObject)?.optJSONArray("uris"))
    }

    fun register() = with(commands) {
        action("export.open","Prepare independent export of AI scene or group. Does not navigate.") {
            val s = editor()
            require(task?.phase != "running")
            clear()
            owner = s.projectId
            path = s.groupPath.toList()
            kind = ExportKind.Video
            settings = defaultSettings(kind,s.scene)
            name = s.exportScene.title
            estimate = 0L
            status()
        }
        action("export.options","Formats, codecs and valid settings") { exportOptions(ExportKind.entries) }
        action("export.status","Independent export status. Successful output is saved automatically.") { status() }
        action("export.configure","kind, name, shortSide, fps, codec, container, transparent, bitrate, quality, image, imageQuality, background, audioFormat, audioCodec, audioKbps, channels, sampleRate, motionBlur, interpolation, level") { a ->
            val scene = editor().exportScene
            val next = ExportKind.valueOf(a.optString("kind",kind.name))
            val old = checkNotNull(settings) { "Call export.open" }
            val updated = (if (kind == next) old else defaultSettings(next,scene)).configured(a,next,scene.fps)
            task = null
            kind = next
            settings = updated
            name = ExportName(scene.title).apply { value = a.optString("name",name) }.next(kind)
            estimate = estimateBytes(kind,scene,updated,true)
            status()
        }
        action("export.start","Render snapshot to configured output folder, optional includeAddedEffects. Poll export.status.") { a ->
            val state = editor()
            require(state.projectId == owner && state.groupPath == path) { "Reopen export for current project and group" }
            require(task == null) { "Already started. Check export.status" }
            val output = kind
            val snapshot = state.exportScene
            val frame = state.frame
            val config = checkNotNull(settings)
            val label = ExportName(snapshot.title).apply { value = name }.next(output)
            val include = a.optBoolean("includeAddedEffects",true)
            val w = workspace
            val engine = w.engine
            require(!ExportRun.running) { "Export busy" }
            require(snapshot.layers.isNotEmpty() || output in setOf(ExportKind.Package, ExportKind.Xml))
            w.refreshPlugins()
            task = jobs.launch("export.start") {
                val hasAudio = if (output == ExportKind.Video || output == ExportKind.Audio)
                    withContext(Dispatchers.IO) { OfflineMix.audible(w,snapshot).isNotEmpty() } else false
                val caps = DeviceCapabilities.of(w)
                if (output in setOf(ExportKind.Audio, ExportKind.Video)) caps.load()
                val support = if (output == ExportKind.Video) caps.check(config,snapshot,hasAudio) else Support.Supported
                require(exportRisks(output,config,support).isEmpty()) { "manual_confirmation_required" }
                require(support !is Support.Unsupported) { "Unsupported codec, size or frame rate" }
                if (output == ExportKind.Audio) require(hasAudio && caps.checkAudioOnly(config) == null) { "No sound or unsupported format" }
                if (output in SmoothedKinds && config.interpolation == FrameInterpolation.Ai)
                    require(AiSmooth.installed(w,config.interpolationLevel)) { "manual_model_download_required" }
                if (output != ExportKind.Xml) disk {
                    for (uri in snapshot.node.mediaUris()) check(runCatching {
                        w.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(uri), "r")?.use { true }
                    }.getOrNull() == true) { "Missing media. Relink before export." }
                }
                val prefs = w.settings
                val exporter = Exporter(w, engine, MediaStoreExport(w), bundles = bundleStore(w,prefs.bundlesFolder),
                    videos = bundleStore(w,prefs.videoFolder), sounds = bundleStore(w,prefs.soundFolder))
                val bytes = estimateBytes(output,snapshot,config,hasAudio)
                estimate = bytes
                val free = disk { exporter.storage(output,config).availableBytes }
                require(free == null || free >= bytesNeeded(bytes)) { "Insufficient storage" }
                currentCoroutineContext().ensureActive()
                check(!ExportRun.running) { "Export busy" }
                val running = currentCoroutineContext().job
                ExportRun.begin(w,R.string.export_running) { running.cancel(CancellationException("Android blocked background export or export cancelled")) }
                var outcome: Boolean? = null
                try {
                    currentCoroutineContext().ensureActive()
                    val saved = exporter.export(output,snapshot,config,frame,label,includeAddedEffects = include) { progress = it }
                    outcome = true
                    json("where" to saved.where, "uris" to saved.uris.map { it.toString() }, "mime" to saved.mime)
                } catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) { outcome = false; throw e }
                finally { ExportRun.end(outcome) }
            }
            status()
        }
        action("export.cancel","Cancel only the independent export") { task?.worker?.cancel(); status() }
        action("export.save","Return already saved output without writing a duplicate") { check(task?.phase == "done"); status() }
        action("export.close","Release independent export state") { require(task?.phase != "running"); clear(); true }
    }
}
