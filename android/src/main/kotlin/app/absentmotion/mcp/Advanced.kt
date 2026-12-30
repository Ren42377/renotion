package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import app.absentmotion.ui.editor.PrecomposeOptions
import app.absentmotion.ui.editor.RetimingOptions
import app.absentmotion.effects.EffectCatalog
import app.absentmotion.ui.editor.effects.blockedCategory
import app.absentmotion.ui.editor.effects.usable
import kotlin.math.abs

internal fun Scene.inspect(): JSONObject = json("title" to title, "width" to width, "height" to height, "fps" to fps,
    "durationMs" to totalTime,"background" to formatColor(bgColor),"bookmarks" to bookmarks,
    "mediaCount" to media.size,"layers" to layers.map { l -> json("id" to l.id.toString(),"label" to l.label,
        "kind" to l.kind,"parent" to l.node["parent"], "startMs" to l.startTime,"endMs" to l.endTime,
        "hidden" to l.hidden,"lock" to l.node["lock"],"effects" to l.effects.map { it["id"] },
        "group" to l.nested?.inspect()) })

internal fun Layer.trackFor(a: JSONObject): ExpressionTrack =
    expressionTracks().firstOrNull { it.path == a.getString("property") } ?: error("See property.list for this layer")

internal fun Layer.changedValue(a: JSONObject): Layer {
    val track = trackFor(a)
    val v = a.get("value")
    val old = track.read(timeOf(t)/1000.0)
    if (old is List<*> && track.kind != "path") require(v is JSONArray && v.length() == old.size)
    if (old is Number) require(v is Number)
    return if (track.ref != null && track.keys.isNotEmpty()) withValue(track.ref,track.encode(v)) else track.apply(this,v)
}

internal fun Scene.batch(a: JSONObject, at: Int, effects: EffectCatalog): Scene {
    val ops = a.getJSONArray("operations")
    require(ops.length() in 1..500)
    var next = this
    for (i in 0 until ops.length()) {
        val op = ops.getJSONObject(i)
        val args = op.getJSONObject("args")
        val name = op.getString("action")
        if (name == "layer.add") {
            next = next.add(next.generated(args,at,at+args.optInt("durationMs",2000).also { require(it in 1..86400000) }))
            continue
        }
        val id = args.id()
        val l = checkNotNull(next.layerAt(id,at))
        require(!l.locked)
        next = when (name) {
            "layer.update" -> next.update(id,at) { it.patch(args) }
            "style.update" -> next.update(id,at) { it.styled(args) }
            "property.set" -> next.update(id,at) { it.changedValue(args) }
            "layer.reorder" -> next.reorder(id,args.int("index",next.layers.indices))
            "vector.update" -> next.update(id,at) { require(it.node.child("path") != null); it.withContoursAt(args.getString("d").contoursChecked()) }
            "effect.remove" -> next.update(id) { it.removeEffect(args.int("index",l.effects.indices)) }
            "effect.add" -> {
                val def = requireNotNull(effects.find(args.getString("effectId")))
                require(l.takesEffects && def.usable(blockedCategory(l),l.kind))
                val preset = if (args.has("preset")) def.presets.single { it.slug == args.getString("preset") } else null
                var fx = def.instance(preset,l.endTime-l.startTime)
                args.optJSONObject("values")?.let { v ->
                    for (param in v.keysList()) {
                        val p = def.params.single { it.id == param }
                        fx = fx.withEffectProperty(param,p.type,def.formatParameter(l,fx,param,v.get(param)),l.t,l.snap)
                    }
                }
                next.update(id) { it.addEffect(fx) }
            }
            else -> error("Unsupported batch operation $name")
        }
    }
    return next
}

internal fun Commands.advancedActions() {
    libraryActions()
    artActions()
    rigActions()
    soundAndAiActions()
    trackingActions()
    mediaToolActions()
    assetActions()
    action("project.inspect","Read current project, groups, layer IDs, dependencies, timing") { editor().project.inspect() }
    action("scene.inspect","Read active composition recursively") { editor().scene.inspect() }
    action("batch.execute","operations [{action,args}] up to 500, one undo. layer.add (batch kinds), layer.update/reorder, style.update, property.set, vector.update, effect.add/remove") { a ->
        val s = editor()
        app.refreshPlugins()
        app.engine.awaitEffects()
        val next = s.scene.batch(a,s.sampleMs,app.engine.effects.value)
        s.edit { next }
        json("layers" to next.layers.map { it.id.toString() })
    }
    action("property.list","id. Typed tracks. Expression units: degrees, percentages, RGBA 0..1, time in seconds") { a ->
        val s = editor()
        s.target(a,false).expressionTracks().map { p ->
            json("property" to p.path,"type" to p.kind,"keys" to p.keys.size,"expression" to (p.expression != null),
                "value" to p.read(s.sampleMs/1000.0,s.scene.fps))
        }
    }
    action("property.get","id, property from property.list, optional atMs. Base track before expressions.") { a ->
        val s = editor()
        val p = s.target(a,false).trackFor(a)
        json("value" to p.read(a.optInt("atMs",s.sampleMs)/1000.0,s.scene.fps),"type" to p.kind,
            "keys" to p.keys.map { json("t" to it.t, "value" to p.decode(it.v),"ease" to it.e) })
    }
    action("property.set","id, property from property.list, value in expression units. Edits animated tracks at playhead.") { a ->
        change(a) { it.changedValue(a) }
    }
    action("timeline.clearMarkers","Clear bookmarks on this composition") { editor().removeAllBookmarks() }
    action("timeline.align","Selected clips, mode 0 align start, 1 distribute starts, 2 align ends") { editor().alignClipTimes(it.int("mode",0..2)) }
    action("timeline.stretch","Selected layers, percent 1..10000") { a ->
        val s = editor()
        val ids = s.chosenLayers.map { it.id }.toSet()
        require(ids.isNotEmpty())
        s.edit { it.stretchedTiming(ids,a.int("percent",1..10000)) }
    }
    action("layer.fit","Selected layer, mode fit/fill/stretch") { editor().compositionArea(it.getString("mode").also { m -> require(m in listOf("fit","fill","stretch")) }) }
    action("layer.flags","id, optional threeD, ignoreCamera, keepPitch, clippingMask booleans") { a ->
        change(a) { l -> l.copy(node=listOf("threeD","ignoreCamera","keepPitch","clippingMask").fold(l.node) { n,k ->
            if (a.has(k)) n.with(k, "true".takeIf { a.getBoolean(k) }) else n
        }) }
    }
    action("group.mask","Multi selection, exclude boolean. false creates mask") { a ->
        val s = editor()
        val ids = s.chosenLayers.map { it.id }.toSet()
        require(ids.size >= 2)
        s.groupLayersCentred(ids,if (a.optBoolean("exclude")) "exclude" else "mask")
    }
    action("group.frame","id and frame of nested composition") { a ->
        change(a) { l -> l.withPickedFrame(a.int("frame",0..checkNotNull(l.nested).lastFrame)) }
    }
    action("element.options","Current group or element. Optional precompose/retime, mark introEnd/outroStart at playhead. Returns choices.") { a ->
        val s = editor()
        val pre = PrecomposeOptions.map { it.first }
        val times = RetimingOptions.map { it.first } + "off"
        if (a.has("precompose")) s.setElementOption("precompose", a.getString("precompose").also { require(it in pre) })
        if (a.has("retime")) s.setElementOption("retime",a.getString("retime").also { require(it in times) })
        if (a.optBoolean("introEnd")) s.markIntroEnd()
        if (a.optBoolean("outroStart")) s.markOutroStart()
        json("resolutions" to pre, "retiming" to times,"retime" to s.scene.node["retime"],"precompose" to s.scene.node["precompose"])
    }
    action("animation.batch","Selected layers. slot In/Out/Loop, motion and durationMs") { a ->
        val s = editor()
        val ids = s.chosenLayers.map { it.id }.toSet()
        val slot = MotionSlot.valueOf(a.getString("slot"))
        val name = if (a.isNull("motion")) null else a.getString("motion")
        require(name == null || (if (slot == MotionSlot.Loop) Animations.Loops.any { it.first == name } else Animations.find(name) != null))
        s.edit { it.animateLayers(ids,slot,name,a.int("durationMs",1..3600000)) }
    }
    action("transition.batch","Selected clips. transition, durationMs") { a ->
        val s = editor()
        val cuts = s.scene.selectedCuts(s.chosenLayers.map { it.id }.toSet())
        require(cuts.isNotEmpty())
        val kind = if (a.isNull("transition")) null else TransitionKind.entries.single { it.id == a.getString("transition") }
        s.edit { it.transitionCuts(cuts,kind,a.int("durationMs",1..3600000)) }
    }
    action("video.remap","Selected clip. operation on/off/reverse/set. set keys [{t:0..1,seconds,ease?}]") { a ->
        val s = editor()
        require(s.selected?.mediaFill?.video == true && s.selected?.timingLocked == false)
        when (a.getString("operation")) {
            "on" -> s.turnOnRemap()
            "off" -> s.turnOffRemap()
            "reverse" -> s.reverseRemap()
            "set" -> {
                val arr = a.getJSONArray("keys")
                require(arr.length() in 2..5000)
                s.setRemapKeys(List(arr.length()) { arr.getJSONObject(it).let { k ->
                    Keyframe(k.number("t",0f..1f),formatNumber(k.number("seconds",0f..86400f)),k.optString("ease").ifBlank { null })
                } }.also { list -> require(list.zipWithNext().all { it.first.t < it.second.t }) })
            }
            else -> error("Unknown operation")
        }
    }
    action("crop.get","id. Returns effect crop insets and media crop") { a ->
        val l = editor().target(a,false)
        json("index" to l.cropIndex,"box" to List(4) { l.cropBox().side(it) },"media" to l.mediaCrop?.toXml())
    }
    action("crop.set","id, box [left,top,right,bottom] as normalized insets, keyframe boolean, real boolean for media crop, reset boolean") { a ->
        val s = editor()
        val l = s.target(a)
        require(l.canCrop)
        val box = if (a.optBoolean("reset")) CropBox() else a.vector("box",4).let { CropBox(it[0],it[1],it[2],it[3]).clamped() }
        if (a.optBoolean("real")) {
            require(l.canRealCrop)
            s.edit { if (a.optBoolean("reset")) it.withoutRealCrop(l.id,s.sampleMs) else it.withRealCrop(l.id,box,s.sampleMs) }
        } else {
            s.engine.awaitEffects()
            val def = checkNotNull(s.engine.effects.value.find(CROP_ID))
            change(a) { source ->
                if (a.optBoolean("reset")) return@change if (source.cropIndex < 0) source else source.removeEffect(source.cropIndex)
                val c = if (source.cropIndex < 0) source.withNewCrop(def.instance()) else source
                val i = c.cropIndex
                val layer = if (a.optBoolean("keyframe") && !c.onCropKeyframe(i)) c.withCropKeyframes(i) else c
                layer.withCropBox(i,box)
            }
        }
    }
    action("easing.list","Built-in easing curves") { EasingCatalog.families.map { f -> f.map { it.easing.toString() } } }
    action("keyframes.record","id, property path in property.list, samples [{frame,value}], optional tolerance and overwrite. Expression units.") { a ->
        val doc = editor().scene
        change(a) { layer ->
            val track = layer.trackFor(a)
            val ref = checkNotNull(track.ref)
            require(track.kind !in listOf("path","string"))
            val samples = a.getJSONArray("samples")
            require(samples.length() in 1..5000)
            val frames = List(samples.length()) { index ->
                val sample = samples.getJSONObject(index)
                val frame = sample.int("frame",doc.firstShownFrame(layer.startTime)..doc.lastShownFrame(layer.endTime))
                val here = layer.at(doc.frameTime(frame),doc.fps)
                RecordedSample(frame,here.t,track.encode(sample.get("value")),here.snap.start,here.snap.endInclusive)
            }
            require(frames.zipWithNext().all { it.first.frame < it.second.frame })
            val keys = mergeRecording(track.keys,frames,a.optBoolean("overwrite",false),a.optDouble("tolerance",-1.0).toFloat())
            layer.withElement(ref,(track.raw ?: XmlNode(ref.name)).withKeyframes(keys))
        }
    }
    action("style.media","id, mediaIndex for image/video from media.list, mode fill/fit/stretch, or none=true") { a ->
        val media = editor().scene.media
        change(a) { l ->
            require(l.kind in setOf("shape","text"))
            if (a.optBoolean("none")) return@change l.withFill("none")
            val m = media[a.int("mediaIndex",media.indices)]
            val video = m.type.startsWith("video/")
            require(video || m.type.startsWith("image/"))
            val mode = MediaFillMode.entries.single { it.xml == a.optString("mode","fill") }
            l.copy(node=l.node.with("fillImage",m.uri.takeUnless { video }).with("fillVideo",m.uri.takeIf { video })
                .with("mediaFillMode",mode.xml)).withFill("media")
        }
    }
    action("keyframes.loop","id, property, optional effectIndex, mode Repeat/PingPong/off, pauseMs, optional bake=true and repeats") { a ->
        change(a) { l ->
            val ref = a.property(l)
            val mode = a.getString("mode")
            val pause = a.optInt("pauseMs",0).also { require(it in 0..86400000) }
            checkNotNull(when {
                mode == "off" -> l.withoutRuntimeLoop(ref)
                a.optBoolean("bake") -> l.withCycleLoop(ref,CycleSettings(CycleMode.valueOf(mode),a.int("repeats",1..1000),pause))
                else -> l.withRuntimeLoop(ref,CycleMode.valueOf(mode),pause)
            }) { "Track requires keyframes" }
        }
    }
    action("keyframes.edit","id, property, optional effectIndex. operation upsert/move/delete/ease/reverseEase; t, to, value in property.list units, ease, all") { a ->
        change(a) { l ->
            val ref = a.property(l)
            val raw = l.element(ref) ?: XmlNode(ref.name)
            val t = a.number("t",0f..1f)
            val keys = raw.keyframes.toMutableList()
            val index = keys.indexOfFirst { abs(it.t-t)<1e-6f }
            val op = a.getString("operation")
            if (op == "upsert") {
                val track = checkNotNull(l.expressionTracks().firstOrNull { it.ref == ref }) { "Use keyframes.set" }
                val next = Keyframe(t,track.encode(a.get("value")),if (a.has("ease")) a.getString("ease") else keys.getOrNull(index)?.e)
                if (index < 0) keys.add(next) else keys[index] = next
            } else {
                require(index >= 0)
                when (op) {
                    "move" -> keys[index] = keys[index].copy(t=a.number("to",0f..1f))
                    "delete" -> keys.removeAt(index)
                    "ease", "reverseEase" -> for (i in keys.indices) if (index == i || a.optBoolean("all")) {
                        val next = if (op == "ease") a.getString("ease") else Easing.parse(keys[i].e).reversed()?.toString()
                        keys[i] = keys[i].copy(e=next)
                    }
                    else -> error("Unknown operation")
                }
            }
            keys.sortBy { it.t }
            require(keys.size <= 20000 && keys.zipWithNext().all { it.second.t - it.first.t >= 1e-6f })
            val out = raw.withKeyframes(keys)
            l.withElement(ref, if (keys.isEmpty()) out.with("value",raw.valueAt(l.t)) else out)
        }
    }
}

internal fun Commands.change(a: JSONObject, patch: (Layer) -> Layer) {
    val s = editor()
    val l = s.target(a)
    val next = patch(l)
    s.edit { it.update(l.id) { next } }
}
