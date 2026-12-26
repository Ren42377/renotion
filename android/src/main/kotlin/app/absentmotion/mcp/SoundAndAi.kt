package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import app.absentmotion.ai.*
import app.absentmotion.audio.*
import app.absentmotion.export.FrameInterpolation
import app.absentmotion.export.SmoothLevel
import app.absentmotion.export.Smoothing
import app.absentmotion.platform.Speech
import app.absentmotion.platform.captionTextHeight
import app.absentmotion.ai.Stroke as RemovalStroke
import kotlinx.coroutines.*

private fun JSONObject.taps(key: String): List<Pair<Float,Float>> {
    val arr = optJSONArray(key) ?: return emptyList()
    require(arr.length() <= 5000)
    return List(arr.length()) { i ->
        val point = arr.getJSONArray(i)
        fun coord(j: Int) = point.getDouble(j).toFloat().also { require(it in 0f..1f) }
        coord(0) to coord(1)
    }
}

internal fun Commands.soundAndAiActions() {
    action("ai.models","Available models and download bytes. Caption model IDs captions and captionsPrecise.") {
        disk {
            json("models" to AiModel.entries.map { m -> json("name" to m.name, "installed" to m.installed(app),
                "bundled" to BundledModels.has(app,m), "bytes" to m.bytes) } + listOf(false,true).map { high ->
                json("name" to if (high) "captionsPrecise" else "captions", "installed" to CaptionModel.installed(app,high),
                    "bytes" to CaptionModel.bytes(high),"fits" to (!high || CaptionModel.preciseFits(app))) },
                "enhanceModes" to EnhanceMode.entries.map { it.name }, "languages" to CAPTION_LANGUAGES.map { it.first })
        }
    }
    action("ai.download","After explicit approval only. name from ai.models and approved=true") { a ->
        require(a.optBoolean("approved")) { "manual_download_approval_required" }
        val name = a.getString("name")
        jobs.launch("ai.download",true) {
            if (name in setOf("captions","captionsPrecise")) {
                val high = name == "captionsPrecise"
                require(!high || CaptionModel.preciseFits(app))
                CaptionModel.download(app,high) { progress = it }
            } else {
                val m = AiModel.valueOf(name)
                if (!disk { BundledModels.install(app,m) }) m.download(app) { progress = it }
                disk { m.verify(app) }
            }
            json("model" to name)
        }.report()
    }
    for (op in listOf("status","cancel")) action("ai.$op","jobId from AI operation") { a ->
        val t = jobs.lookup(a)
        require(t.action.startsWith("ai."))
        if (op == "cancel") t.worker?.cancel()
        t.report()
    }
    action("ai.revert","Layer id and kind from ai.marks. Restore original media.") { a ->
        val s = editor()
        val l = s.target(a)
        val kind = AiKind.entries.first { it.xml == a.getString("kind") }
        val mark = l.aiMarks.first { it.kind == kind }
        s.edit { scene ->
            when {
                kind == AiKind.Reverse -> scene.unreversed(l.id)
                kind == AiKind.Video -> {
                    val mask = checkNotNull(l.cutoutMatte)
                    val inner = checkNotNull(l.nested)
                    val plain = scene.update(l.id) { layer ->
                        val noMask = inner.remove(mask.id)
                        layer.withoutAiMark(kind).withBlend("normal").let { it.copy(node=it.node.withChild("scene",noMask.node)) }
                    }
                    plain.ungrouped(l.id) ?: plain
                }
                mark.restorable -> scene.withoutAiMark(l.id,kind)
                else -> error("Source unavailable")
            }
        }
    }
    action("ai.edge","Video matte group id, optional softness 0..10 and grow -10..10") { a ->
        val current = checkNotNull(editor().target(a,false).cutoutEdge)
        val next = MatteEdge(if (a.has("softness")) a.int("softness",0..10) else current.softness,
            if (a.has("grow")) a.int("grow",-10..10) else current.grow)
        if (current != next) change(a) { it.withCutoutEdge(next) }
        json("softness" to next.softness,"grow" to next.grow)
    }
    action("ai.marks","id. Prior AI processing") { a -> editor().target(a,false).aiMarks.map { it.kind?.xml } }
    action("ai.autoCaptions","Optional layerId/ids for source clips. language auto or ISO code, highPrecision, maxWords, font, color, outlineColor, outline, outlineThickness, position Top/Middle/Bottom, sizePercent") { a ->
        val s = editor()
        val source = s.scene
        val ids = a.optJSONArray("ids")?.let { row -> List(row.length()) { row.getString(it).toLong() } }
            ?: if (a.has("layerId")) listOf(a.id("layerId")) else emptyList()
        val style = CaptionStyle(font=a.optString("font",CaptionStyle().font),language=a.optString("language","auto"),
            highPrecision=a.optBoolean("highPrecision"),maxWords=a.optInt("maxWords",4).coerceIn(1,30),
            sizePercent=a.optInt("sizePercent",100).coerceIn(10,400),color=if(a.has("color")) a.color("color") else -1,
            outline=a.optBoolean("outline",true),outlineThickness=a.optInt("outlineThickness",6).coerceIn(0,50),
            outlineColor=if(a.has("outlineColor")) a.color("outlineColor") else CaptionStyle().outlineColor,
            position=CaptionPosition.valueOf(a.optString("position","Bottom")))
        require(CAPTION_LANGUAGES.any { it.first == style.language })
        require(CaptionModel.installed(app,style.highPrecision)) { "model_required: " + if (style.highPrecision) "captionsPrecise" else "captions" }
        jobs.launch("ai.autoCaptions",true) {
            val chunks = recogniseCaptions(app,source,ids,style) { f,text -> progress=f; note=text }
            val fonts = checkNotNull(s.engine.fonts)
            val layers = source.captionLayers(chunks,style) { text,size -> captionTextHeight(fonts,text,style.font,size,captionWrap(source.width)) }
            checkInput(app).addCueGroup(layers)
        }.report()
    }
    val operations = mapOf("removeBackground" to AiAction.Background,"removeVideoBackground" to AiAction.Video,
        "removeObject" to AiAction.Remove,"enhanceVideo" to AiAction.Enhance,"enhanceImage" to AiAction.Enhance,
        "reduceNoise" to AiAction.Noise,"smooth" to AiAction.Smooth,"splitLayers" to AiAction.Split,"reverse" to AiAction.Reverse)
    for ((op,kind) in operations) {
        val command = if (op=="reverse") "video.reverse" else "ai.$op"
        action(command,"id. Optional normalized points [[u,v]], strokes [{points,size}], grow, softness, quality (Light/Strong or Standard/Best), side 360/540/720, mode Upscale2/Upscale4/Sharpen/Faces, cartoon/grain/quick, source Voice/Wind/Mixed, amount 0..100, method Flow/Ai/Blend, level Low/Medium/High.") { a ->
            val s = editor()
            val l = s.target(a)
            require(kind.unavailable(l)==null) { "Not available for this layer" }
            if (kind==AiAction.Enhance) require(l.mediaFill?.video == (op == "enhanceVideo"))
            val marks = a.taps("points")
            val brushes = a.optJSONArray("strokes")?.let { list -> List(list.length()) { i ->
                val row = list.getJSONObject(i)
                RemovalStroke(row.taps("points").also { require(it.isNotEmpty()) },row.number("size",0.001f..1f))
            } }.orEmpty()
            jobs.launch(command,true) {
                if (kind == AiAction.Split) {
                    val model = SplitLayers.model
                    require(disk { model.installed(app) || BundledModels.install(app,model) }) { "model_required: ${model.name}" }
                    val result = SplitLayers.run(app,checkNotNull(l.mediaFill).uri,0) { progress=it }
                    try {
                        checkInput(app).addSplitParts(app,l.id,l.label,0,result.parts.map { it.name to it.file })
                        check(s.scene.node !== input?.node)
                        json("groupId" to s.selectedId?.toString(),"parts" to result.parts.size)
                    } finally { result.discard() }
                } else coroutineScope {
                    val task = this@launch
                    val tools = AiTools(app,s,this)
                    tools.subject = marks
                    tools.edge = MatteEdge(a.optInt("softness",0).coerceIn(0,10),a.optInt("grow",0).coerceIn(-10,10))
                    tools.videoSide = a.optInt("side",540).also { require(it in MatteSides) }
                    val needs = when (kind) {
                        AiAction.Remove -> {
                            tools.removeQuality = RemoveQuality.valueOf(a.optString("quality","Strong"))
                            tools.removal = RemoveSelection(marks,brushes,a.optInt("grow",2).coerceIn(0,32))
                            require(!tools.removal.empty)
                            listOf(tools.removeQuality.model)
                        }
                        AiAction.Enhance -> {
                            tools.enhance = EnhanceOptions(EnhanceMode.valueOf(a.optString("mode","Upscale2")),a.optBoolean("cartoon"),
                                a.optBoolean("grain"),a.optBoolean("quick"))
                            tools.enhance.models
                        }
                        AiAction.Smooth -> {
                            tools.smoothing = Smoothing(FrameInterpolation.valueOf(a.optString("method","Flow")),SmoothLevel.valueOf(a.optString("level","Medium")))
                            if (tools.smoothing.method == FrameInterpolation.Ai) listOf(tools.smoothing.level.model) else emptyList()
                        }
                        AiAction.Background -> {
                            tools.cutoutSetup = l
                            tools.cutoutQuality = CutoutQuality.valueOf(a.optString("quality","Standard"))
                            if (tools.cutoutQuality == CutoutQuality.Best) listOf(AiModel.Cutout) else emptyList()
                        }
                        AiAction.Noise -> {
                            tools.noiseSource = NoiseSource.valueOf(a.optString("source","Voice"))
                            tools.noiseAmount = a.optInt("amount",100).coerceIn(0,100)
                            tools.noiseFast = a.optBoolean("fast")
                            listOf(AiModel.Noise)
                        }
                        else -> emptyList()
                    }
                    for (m in needs) require(disk { m.installed(app) || BundledModels.install(app,m) }) { "model_required: ${m.name}" }
                    task.checkInput(app)
                    tools.apply(kind,confirmed=true,target=l.id)
                    check(tools.risk == null) { "manual_confirmation_required" }
                    while (tools.running != null) { task.progress = tools.progress; task.note = tools.message; delay(100) }
                    currentCoroutineContext().ensureActive()
                    check(s.scene.node !== task.input?.node) { tools.message.ifBlank { "Processing yielded no change" } }
                    json("layerId" to l.id.toString(),"selectedId" to s.selectedId?.toString(),"note" to tools.message)
                }
            }.report()
        }
    }
    action("tts.voices","Installed offline voices") {
        val engine = Speech(app)
        try { engine.voices().map { json("id" to it.id,"name" to it.name,"language" to it.language) } } finally { engine.close() }
    }
    action("tts.generate","text, voice ID, optional speed and pitch multipliers 0.5..2") { a ->
        editor()
        val text = a.getString("text").trim().also { require(it.length in 1..Speech.MAX_CHARS) }
        jobs.launch("tts.generate",true) {
            val engine = Speech(app)
            try {
                val voice = engine.voices().single { it.id == a.getString("voice") }
                val uri = engine.toFile(text,voice,a.optDouble("speed",1.0).toFloat().coerceIn(0.5f,2f),a.optDouble("pitch",1.0).toFloat().coerceIn(0.5f,2f))
                val media = checkNotNull(audioDeclaration(app,uri))
                val s = checkInput(app)
                s.addAudio(MediaDeclaration(media.node.with("title",text.take(40))))
                json("layerId" to s.selectedId?.toString())
            } finally { engine.close() }
        }.report()
    }
    for (op in listOf("analyze","markers","link")) action("beat.$op","Audio/video id, band All/Bass/Mid/High, mode Beats/Hits, sensitivity, shiftMs, tempo 0.5/1/2. link requires targetId, property Scale/Position/Rotation/Opacity, strength and optional markers") { a ->
        val s = editor()
        val l = s.target(a,op!="analyze")
        val doc = s.scene
        val band = BeatBand.valueOf(a.optString("band","All"))
        val mode = BeatMode.valueOf(a.optString("mode","Beats"))
        val sensitivity = a.fraction("sensitivity",0.5f)
        jobs.launch("beat.$op",true) {
            val analysis = analyzeLayerBeats(app,doc,l)
            val raw = analysis.pick(band,mode,sensitivity)
            val timed = when(a.optDouble("tempo",1.0)) {
                0.5 -> raw.filterIndexed { i,_ -> i%2 == 0 }
                2.0 -> raw.zipWithNext().flatMap { (x,y) -> listOf(x, BeatHit((x.atMs+y.atMs)/2,(x.strength+y.strength)/2)) } + raw.takeLast(1)
                else -> raw
            }
            val hits = timed.map { it.copy(atMs=it.atMs+a.optInt("shiftMs",0)) }.filter { it.atMs >= 0 && it.atMs < l.endTime-l.startTime }
            val state = checkInput(app)
            val count = when(op) {
                "markers" -> state.applyBeatMarkers(l,hits,a.optBoolean("replace",true))
                "link" -> {
                    val target = a.id("targetId")
                    require(doc.layer(target)?.locked==false && target!=l.id)
                    state.applyBeatLinkHits(l.id,target,hits,band,mode,sensitivity,BeatProperty.valueOf(a.getString("property")),a.fraction("strength",0.5f),a.optBoolean("markers"))
                }
                else -> hits.size
            }
            val wave = analysis.waveform
            val step = maxOf(1,wave.size/1024)
            json("bpm" to analysis.bpm.takeIf { it.isFinite() },"count" to count,"hits" to hits.take(5000).map { listOf(it.atMs,it.strength) },
                "waveform" to (wave.indices step step).map { wave[it] })
        }.report()
    }
    action("beat.clear","id, optional links=true to unlink all linked layers, otherwise clear marks") { a ->
        val s = editor()
        val l = s.target(a)
        if (a.optBoolean("links")) s.unlinkAllBeatLinks(l.id) else s.clearClipBookmarks(l)
    }
}
