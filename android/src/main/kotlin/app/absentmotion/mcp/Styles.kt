package app.absentmotion.mcp

import app.absentmotion.audio.*
import app.absentmotion.editor.*
import app.absentmotion.i18n.AppText
import app.absentmotion.model.*
import app.absentmotion.ui.editor.panels.blendModeIds
import org.json.JSONObject

internal fun Layer.styled(a: JSONObject): Layer {
    var result = this
    fun set(ref: String, value: String) {
        result = result.withValue(PropRef(PropRef.Kind.Child, ref), value)
    }
    if (a.has("blend")) result = result.withBlend(a.getString("blend").also { require(it in blendModeIds) })
    a.optJSONObject("gradient")?.let { g ->
        val type = g.optString("type", "linear")
        require(type in setOf("linear", "radial", "sweep"))
        val start = if (g.has("start")) g.vector("start", 2) else floatArrayOf(0f, 0f)
        val end = if (g.has("end")) g.vector("end", 2) else floatArrayOf(1f, 1f)
        result = result.withFill("gradient").withGradient(GradientStyle(type, g.color("startColor"), g.color("endColor"), start[0], start[1], end[0], end[1]))
    }
    a.optJSONObject("shadow")?.let { v ->
        result = result.withShadowEnabled(v.optBoolean("enabled", true))
        if (v.has("color")) set("shadow/color", formatColor(v.color("color")))
        if (v.has("size")) set("shadow/size", formatNumber(v.number("size", 0f..4096f)))
        if (v.has("opacity")) set("shadow/opacity", formatNumber(v.number("opacity", 0f..1f)))
        if (v.has("offset")) set("shadow/offset", formatFloats(v.vector("offset", 2)))
    }
    a.optJSONObject("stroke")?.let { v ->
        result = result.withStrokeEnabled(v.optBoolean("enabled", true))
        if (v.has("color")) set("path-stroke/color", formatColor(v.color("color")))
        if (v.has("endSize")) result = result.withStrokeAttr("end-size",formatNumber(v.number("endSize",0.01f..100f)))
        for (key in listOf("cap","join","start","end")) if (v.has(key)) {
            val choice = v.getString(key)
            require(choice.matches(Regex("[a-zA-Z0-9_-]{1,36}")))
            result = result.withStrokeAttr(key,choice)
        }
        if (v.has("width")) set("path-stroke/size", formatNumber(v.number("width", 0f..4096f)))
    }
    a.optJSONObject("border")?.let { b ->
        val i = if (b.has("index")) b.int("index", result.borders.indices) else {
            require(!b.optBoolean("remove"))
            result = result.withBorderAdded()
            result.borders.lastIndex
        }
        if (b.optBoolean("remove")) result = result.withBorderRemoved(i)
        else {
            if (b.has("color")) set("border[$i]/color", formatColor(b.color("color")))
            if (b.has("size")) set("border[$i]/size", formatNumber(b.number("size", 0f..4096f)))
            if (b.has("to")) result = result.withBorderMoved(i,b.int("to",result.borders.indices))
            if (b.has("direction")) result = result.withBorderDirection(i, b.getString("direction").also { require(it in setOf("inside", "outside", "center")) })
        }
    }
    return result
}

private fun AudioFx.change(a: JSONObject): AudioFx {
    var result = this
    if (a.has("mix")) result = result.withMix(a.number("mix", 0f..1f))
    if (a.has("bypass")) result = result.withBypass(a.getBoolean("bypass"))
    if (a.has("values")) {
        val values = a.getJSONObject("values")
        for (key in values.keysList()) {
            val p = checkNotNull(kind).params.single { it.key == key }
            result = result.with(p, values.number(key, p.min..p.max))
        }
    }
    return result
}

internal fun Commands.styleActions() {
    action("style.get", "id. Inspect blend modes, shadows, strokes, borders and gradients") { a ->
        val l = editor().target(a, false)
        json("blend" to l.blend, "blendModes" to blendModeIds, "fillType" to l.fillType,
            "borders" to l.borders.map { json("index" to it.index, "size" to it.size, "direction" to it.direction, "color" to formatColor(it.color)) },
            "stroke" to l.stroke.let { json("enabled" to it.enabled, "width" to it.width, "cap" to it.cap, "join" to it.join, "start" to it.start, "end" to it.end, "endSize" to it.endSize, "color" to formatColor(it.color)) },
            "shadow" to l.shadow.let { json("enabled" to it.enabled, "opacity" to it.opacity, "size" to it.size, "color" to formatColor(it.color), "offset" to listOf(it.x, it.y)) },
            "gradient" to l.gradient.let { json("type" to it.type, "startColor" to formatColor(it.startColor), "endColor" to formatColor(it.endColor), "start" to listOf(it.x0, it.y0), "end" to listOf(it.x1, it.y1)) })
    }
    action("style.update", "id. Optional blend, gradient {type linear/radial/sweep,startColor,endColor,start?,end?}, stroke {enabled,width,color}, shadow {enabled,color,opacity,size,offset:[x,y]}, border {index? omit to add,remove?,size,color,direction}") { a ->
        val s = editor()
        val layer = s.target(a).styled(a)
        s.edit { it.update(layer.id) { layer } }
    }
    action("audio.effects", "Audio effect types, parameters, and available voice and rack presets") {
        json("effects" to FxKind.entries.map { fx ->
            json("kind" to fx.name, "label" to AppText.get(fx.label), "params" to fx.params.map { p ->
                json("key" to p.key, "min" to p.min, "max" to p.max, "default" to p.default, "unit" to p.unit, "label" to AppText.get(p.label))
            })
        }, "voices" to VoicePresets.map { AppText.get(it.name) }, "presets" to AudioPresets.map { AppText.get(it.name) })
    }
    action("audio.rack", "id. Optional operation add (kind), update/remove (index), move (index,to), preset/voice (index). Optional mix 0..1, bypass, values object for add/update") { a ->
        val s = editor()
        val l = s.target(a)
        require(l.soundUri != null)
        val rack = l.audioEffects.toMutableList()
        fun index() = a.int("index", rack.indices)
        val layer = when (a.optString("operation", "get")) {
            "get" -> l
            "add" -> {
                val kind = FxKind.valueOf(a.getString("kind"))
                require(rack.fits(kind))
                l.withAudioEffects(rack + AudioFx.of(kind).change(a))
            }
            "update" -> l.updateAudioEffect(index()) { it.change(a) }
            "remove" -> { rack.removeAt(index()); l.withAudioEffects(rack) }
            "move" -> l.moveAudioEffect(index(), a.int("to", rack.indices))
            "preset" -> l.withAudioEffects(AudioPresets[a.int("index", AudioPresets.indices)].effects)
            "voice" -> l.withVoicePreset(VoicePresets[a.int("index", VoicePresets.indices)])
            else -> error("Unknown rack operation")
        }
        if (l.node !== layer.node) s.edit { it.update(l.id) { layer } }
        layer.audioEffects.map { fx ->
            json("kind" to fx.kind?.name, "mix" to fx.mix, "bypass" to fx.bypass,
                "values" to fx.kind?.params?.associate { it.key to fx.at(it, l.t) })
        }
    }
    action("video.freeze", "Freeze selected video at playhead for seconds (0.1..30)") { a ->
        val s = editor()
        require(s.selected?.mediaFill?.video == true && s.selected?.timingLocked == false)
        s.freezeFrame(a.number("seconds", 0.1f..30f))
    }
    action("video.curve", "Selected clip. points [{u:0..1,speed:0.1..10}] from 0 to 1, up to 10 points, or null to reset") { a ->
        val s = editor()
        require(s.selected?.timingLocked == false)
        val curve = if (a.get("points") == JSONObject.NULL) null else a.getJSONArray("points").let { arr ->
            require(arr.length() in 2..CURVE_MOST_POINTS)
            List(arr.length()) { i ->
                val p = arr.getJSONObject(i)
                CurvePoint(p.number("u", 0f..1f), p.number("speed", CURVE_SLOWEST..CURVE_FASTEST))
            }.also { points ->
                require(points.first().u == 0f && points.last().u == 1f && points.zipWithNext().all { (p, q) -> q.u - p.u >= CURVE_GAP - 1e-6f })
            }
        }
        s.applySpeedCurve(curve)
    }
}
