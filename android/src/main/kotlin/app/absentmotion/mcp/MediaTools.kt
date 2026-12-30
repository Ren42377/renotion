package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import android.net.Uri
import app.absentmotion.tools.*
import app.absentmotion.tools.extractAudio as extractFile
import app.absentmotion.export.MediaStoreExport
import app.absentmotion.export.MotionBlur
import app.absentmotion.Tier
import app.absentmotion.Feature
import app.absentmotion.ai.ClipSmooth
import app.absentmotion.ai.SlowmoModel
import app.absentmotion.ai.SlowmoOptions
import app.absentmotion.ai.SlowmoSpeeds
import app.absentmotion.ai.SlowmoFps
import app.absentmotion.library.openableUri
import app.absentmotion.platform.videoDownloader
import app.absentmotion.ui.editor.toolProject
import app.absentmotion.ui.editor.addToolResult
import java.io.File
import kotlinx.coroutines.*

internal val mediaTools = listOf("importer","compress","download","trim","extract","gif","enhance","send","convert","merge","split","slowmo","framegrab")
private fun Scene.input(index: Int): Uri = Uri.parse(openableUri(media[index].uri))
private fun Scene.range(a: JSONObject, source: CompressSource): TrimRange {
    val start = a.optLong("fromMs",0)
    val end = a.optLong("untilMs",source.durationUs/1000)
    require(start >= 0 && end in (start+100)..(source.durationUs/1000))
    return TrimRange(start*1000,end*1000)
}

internal fun Commands.mediaToolActions() {
    action("tool.options","Independent media operations and available encoder settings") {
        json("tools" to mediaTools,"levels" to CompressLevel.entries.map { it.name },
            "gifSides" to GifSides,"gifFps" to GifRates,"formats" to PictureFormat.entries.map { it.name },
            "speeds" to SlowmoSpeeds,"slowFps" to SlowmoFps,"videoSides" to CustomVideoSides,
            "pictureSides" to CustomPictureSides,"downloaderInstalled" to videoDownloader().installed(app))
    }

    suspend fun process(op: String,a: JSONObject): JSONObject {
        val s = editor()
        val doc = s.scene
        val time = a.optInt("atMs",s.timeMs)
        require(time in 0..maxOf(doc.totalTime,0))
        val name = "tool.$op"
        return jobs.launch(name) {
            val report: (Float)->Unit = { progress = it }
            val out = when(op) {
                "merge" -> {
                    val indices = a.getJSONArray("mediaIndices")
                    require(indices.length() in 2..64)
                    val clips = List(indices.length()) { checkNotNull(readMergeClip(app,doc.input(indices.getInt(it)),doc.media[indices.getInt(it)].type)) }
                    mergeVideos(app,clips,planMerge(clips.map { it.facts }),report)
                }
                "framegrab" -> {
                    val file = File.createTempFile("ren-frame-",".png",app.cacheDir)
                    try {
                        check(s.toolProject(app).frame(time,file))
                        Compressed(file,"image/png",false)
                    } catch (e: Throwable) { file.delete(); throw e }
                }
                else -> {
                    val index = a.int("mediaIndex",doc.media.indices)
                    val uri = doc.input(index)
                    val media = doc.media[index]
                    val picked = checkNotNull(readPicked(app,uri,media.type)) { "Unsupported media" }
                    val src = picked.source
                    when(op) {
                        "compress" -> {
                            val level = CompressLevel.valueOf(a.optString("level","Medium"))
                            val custom = CustomChoice(size=a.optInt("size",0).also { require(it in (if (src.video) CustomVideoSides else CustomPictureSides)) },
                                quality=a.optInt("quality",1).also { require(it in 0..3) },
                                bySize=a.has("targetMb"),targetMb=a.optInt("targetMb",10).coerceIn(1,10000),
                                fps=a.optInt("fps",0).also { require(it in CustomFrameRates) },
                                sound=a.optBoolean("sound",true),soundKbps=a.optInt("soundKbps",128).also { require(it in SoundKbps) },
                                webp=a.optBoolean("webp"))
                            if (src.video) compressVideo(app,picked,planVideo(src,level,custom).also { require(it.fits) }) { f,_ -> report(f) }
                            else compressPicture(app,picked,planPicture(level,custom))
                        }
                        "convert" -> convertPicture(app,picked,PictureFormat.valueOf(a.optString("format","Png")),report)
                        "extract" -> extractFile(app,picked,planAudio(src,ExtractChoice(a.optBoolean("mp3"),a.optInt("kbps",128).coerceIn(64,320))),report)
                        "trim" -> {
                            val fast = a.optBoolean("fast")
                            trimVideo(app,picked,planTrim(doc.range(a,src),if (fast) keyframeTimes(app,uri) else longArrayOf(),fast),report)
                        }
                        "gif" -> {
                            val choice = GifChoice(a.optInt("side",480).also { require(it in GifSides) },a.optInt("fps",15).also { require(it in GifRates) },a.optBoolean("loop",true))
                            val range = doc.range(a,src)
                            require(range.lengthUs <= MAX_GIF_US)
                            val job = planGif(src,picked.rotation,choice,range)
                            require(job.frames in 1..MAX_GIF_FRAMES)
                            makeGif(app,picked,job,report)
                        }
                        "slowmo" -> {
                            val range = doc.range(a,src)
                            val options = SlowmoOptions(a.optDouble("speed",0.5).toFloat().also { require(it in SlowmoSpeeds) },
                                a.optInt("fps",60).also { require(it in SlowmoFps) }, SlowmoModel.valueOf(a.optString("model","Fast")),
                                MotionBlur.valueOf(a.optString("blur","Off")))
                            require(Tier.has(Feature.AiSmooth)) { "manual_confirmation_required" }
                            require(options.model.aiModel.installed(app)) { "model_required: ${options.model.aiModel.name}" }
                            val output = ClipSmooth.slowmo(app,s.engine,media.uri,media,(range.startUs/1000).toInt(),
                                (range.lengthUs/1000).toInt(),options,true) { f,t -> progress=f; note=t }
                            Compressed(output.file,"video/mp4",true)
                        }
                        else -> error("Use tool.options")
                    }
                }
            }
            try {
                currentCoroutineContext().ensureActive()
                require(out.file.isFile && out.file.length() > 0)
                val uri = disk {
                    MediaStoreExport(app).save(null,out.file.name,out.mime) { stream -> out.file.inputStream().use { it.copyTo(stream) } }
                }
                val added = if (a.optBoolean("add")) {
                    val state = checkInput(app)
                    val ids = state.scene.layers.map { it.id }.toSet()
                    state.addToolResult(app,Uri.fromFile(out.file))
                    state.scene.layers.filterNot { it.id in ids }.map { it.id.toString() }
                } else emptyList()
                json("uri" to uri.toString(),"bytes" to out.file.length(),"mime" to out.mime,"layers" to added)
            } finally { out.file.delete() }
        }.report()
    }
    for (name in listOf("compress","trim","extract","gif","convert","merge","slowmo","framegrab")) {
        action("tool.$name","mediaIndex from media.list (merge: mediaIndices, framegrab: atMs), optional add, fromMs, untilMs. compress: level/size/quality/targetMb, trim: fast, extract: mp3/kbps, gif: side/fps/loop, convert: format, slowmo: model/speed/fps/blur. Returns jobId.") { process(name,it) }
    }
    action("tool.builtin","index 0..12 from tool.options. Supply arguments of corresponding action. Send prepares a package only.") { a ->
        val name = mediaTools[a.int("index",mediaTools.indices)]
        val target = when(name) {
            "importer" -> "project.importLink"
            "download" -> "media.download"
            "enhance" -> "ai.enhanceImage"
            "split" -> "ai.splitLayers"
            "send" -> "transfer.prepare"
            else -> "tool.$name"
        }
        invokeRegistered(target,a)
    }
    for (op in listOf("info","download")) action("media.$op","User-authorized media URL from supported site. Download requires approved=true, mode Both/VideoOnly/AudioOnly and choice. No login or engine installation.") { a ->
        val fetcher = videoDownloader()
        require(fetcher.available && fetcher.installed(app)) { "manual_downloader_setup_required" }
        val url = checkNotNull(mediaLink(a.getString("url"))).url
        val mode = SaveMode.valueOf(a.optString("mode","Both"))
        require(op=="info" || a.optBoolean("approved"))
        jobs.launch("media.$op") {
            val info = fetcher.check(app,url)
            val choices = info.first?.let { qualities(it,mode,fetcher.av1Hardware) }.orEmpty()
            if (op=="info") json("title" to info.title,"items" to info.items.size,"choices" to choices.mapIndexed { i,q ->
                json("choice" to i,"side" to q.side,"fps" to q.fps,"kbps" to q.kbps) })
            else {
                require(info.items.size == 1) { "Choose one media item" }
                val choice = if (info.pictures) 0 else a.int("choice",choices.indices)
                fetcher.download(app,url,info,mode,choice) { progress = it }.map { json("uri" to it.uri.toString(),"mime" to it.mime) }
            }
        }.report()
    }
}
