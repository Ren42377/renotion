package app.absentmotion.model

import app.absentmotion.audio.audioEffects
import app.absentmotion.audio.audioFxRef
import app.absentmotion.audio.updateAudioEffect
import org.json.JSONArray
import kotlin.math.roundToInt

internal val XmlNode.hasExpressions get() = editFlags() and EDIT_FLAG_EXPRESSION != 0
internal val Layer.expressions get() = node.children.filter { it.name == "expression" }
internal fun Layer.expression(path: String) = expressions.firstOrNull { it["property"] == path }
internal fun Layer.withExpression(path: String, script: XmlNode?): Layer =
    copy(node = node.copy(children = node.children.filterNot { it.name == "expression" && it["property"] == path } + listOfNotNull(script)))

internal fun rgba(argb: Int) = listOf(16,8,0,24).map { (argb ushr it and 255) / 255.0 }

private fun point(p: Pt) = listOf(p.x,p.y)
private fun pathValue(c: Contour) = listOf(c.knots.map { point(it.p) },
    c.knots.map { point((it.inHandle ?: it.p) - it.p) }, c.knots.map { point((it.outHandle ?: it.p) - it.p) }, c.closed)
private fun JSONArray.pointAt(i: Int): Pt {
    val pair = getJSONArray(i)
    fun part(j: Int) = pair.getDouble(j).toFloat().also { require(it.isFinite() && kotlin.math.abs(it) <= 1e7f) }
    return Pt(part(0),part(1))
}
private fun contour(data: JSONArray): Contour {
    val points = data.getJSONArray(0)
    require(points.length() in 1..4096)
    return Contour(List(points.length()) { i ->
        val p = points.pointAt(i)
        fun handle(slot: Int) = data.optJSONArray(slot)?.takeIf { it.length() > i }?.pointAt(i)
            ?.takeIf { it.length > 0f }?.plus(p)
        Knot(p,handle(1),handle(2))
    },data.getBoolean(3))
}

// Storage values stay in renderer units. Scripts see seconds, degrees, percentages and RGBA.
internal class ExpressionTrack(
    val layer: Layer, val path: String, val ref: PropRef?, val fallback: String,
    val kind: String = "number", private val factor: Double = 1.0,
    private val setter: ((Layer,String) -> Layer)? = null
) {
    val raw = ref?.let(layer::element)
    val expression = layer.expression(path)
    val keys get() = raw?.keyframes.orEmpty()
    fun decode(text: String): Any {
        if (kind == "string") return text
        if (kind == "color") return rgba(parseColor(text) ?: 0)
        if (kind == "bool") return if (text == "true" || text == "1") 1 else 0
        val v = floats(text,floats(fallback,FloatArray(0))).map { it * factor }
        return if (v.size > 1) v else v.firstOrNull() ?: 0.0
    }
    fun read(seconds: Double, hostFps: Int = 30): Any {
        val t = ((seconds * 1000 - layer.startTime) / (layer.endTime - layer.startTime).coerceAtLeast(1)).toFloat()
        if (kind == "path") return pathValue(layer.copy(t=t).contours?.firstOrNull() ?: Contour(emptyList(),false))
        if (path == "timeRemap" && raw == null) return layer.videoTiming.mediaMs(seconds * 1000 - layer.startTime) / 1000.0
        if (path == "frame" && raw == null) return layer.shownFrame(seconds * 1000,hostFps)
        return decode(raw?.valueAt(t) ?: fallback)
    }
    fun encode(v: Any): String {
        if (kind == "string") return (v as String).also { require(it.length <= 32768) }
        if (kind == "color") {
            val a = v as JSONArray
            fun channel(i: Int) = (a.getDouble(i).coerceIn(0.0,1.0) * 255).roundToInt()
            return formatColor((channel(3) shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2))
        }
        if (kind == "bool") return ((v as Number).toDouble() >= 0.5).toString()
        val numbers = if (v is JSONArray) List(v.length()) { v.getDouble(it) } else listOf((v as Number).toDouble())
        require(numbers.size in 1..32 && numbers.all { it.isFinite() && kotlin.math.abs(it) < 1e10 })
        return formatFloats(FloatArray(numbers.size) { (numbers[it] / factor).toFloat() })
    }
    fun apply(to: Layer, v: Any): Layer {
        if (kind == "path") return to.withContours(listOf(contour(v as JSONArray)) + to.contours.orEmpty().drop(1))
        val text = encode(v)
        setter?.let { return it(to,text) }
        val target = checkNotNull(ref)
        val node = to.element(target) ?: XmlNode(target.name)
        return to.withElement(target,node.withKeyframes(emptyList()).with("value",text))
    }
}

internal fun Layer.expressionTracks(): List<ExpressionTrack> {
    val layer = this
    return buildList {
        fun addTrack(path: String, ref: PropRef?, default: String, kind: String = "number", factor: Double = 1.0,
                     setter: ((Layer,String) -> Layer)? = null) {
            add(ExpressionTrack(layer,path,ref,default,kind,factor,setter))
        }
        addTrack("transform.position",PropRef.Location,"0,0,0")
        addTrack("transform.anchorPoint",PropRef.Pivot,"0,0,0")
        addTrack("transform.scale",PropRef.Scale,"1,1",factor=100.0)
        addTrack("transform.rotation",PropRef.Rotation,"0",factor=-1.0)
        addTrack("transform.opacity",PropRef.Opacity,"1",factor=100.0)
        addTrack("transform.tilt",PropRef.Tilt,"0,0")
        addTrack("transform.skew",PropRef.Skew,"0,0",factor=180.0 / Math.PI)
        addTrack("fill.color",PropRef.FillColor,"#ffffffff","color")
        fun child(path: String,name: String,default: String) =
            addTrack(path,PropRef(PropRef.Kind.Child,name),default,if (default.startsWith('#')) "color" else "number")
        if (kind == "text") {
            addTrack("text.sourceText",null,content,"string") { l,v -> l.withContent(v) }
            addTrack("text.size",null,textSize.toString()) { l,v -> l.withTextSize(v.toFloat().coerceIn(1f,4096f)) }
        }
        if (kind == "camera") child("cameraOptions.fov","fov","60")
        if (nested != null) child("frame","frame","0")
        if (node["fillVideo"] != null || node.child("timeRemap") != null || kind == "video")
            child("timeRemap","timeRemap","0")
        child("audio.gain","gain","1")
        if (node.child("path") != null) addTrack("shape.path",null,"","path")
        if (node.child("brushMask") != null) {
            addTrack("masks.brush.enabled",null,brushMaskOn.toString(),"bool") { l,v -> l.withBrushMask(on=v.toBoolean()) }
            addTrack("masks.brush.invert",null,brushMaskInverted.toString(),"bool") { l,v -> l.withBrushMask(invert=v.toBoolean()) }
        }
        node.child("gradient")?.let { g ->
            for (name in listOf("startColor","endColor","start","end")) {
                val color = name.endsWith("Color")
                addTrack("gradient.$name",null,g[name] ?: if (color) "#ffffffff" else "0,0",if (color) "color" else "number") { l,v ->
                    l.copy(node=l.node.withChild("gradient",checkNotNull(l.node.child("gradient")).with(name,v)))
                }
            }
        }
        fun property(p: XmlNode, group: String, effect: Int? = null) {
            val name = p["name"] ?: return
            val type = p["type"].orEmpty()
            val default = p["value"] ?: p.keyframes.firstOrNull()?.v ?: "0"
            val k = when {
                type in setOf("string","text") -> "string"
                type == "color" || default.startsWith('#') -> "color"
                type == "bool" -> "bool"
                else -> "number"
            }
            addTrack("$group.$name",if (effect == null) PropRef.shape(name) else PropRef.effect(effect,name),default,k)
        }
        for (p in node.children) when (p.name) {
            "property" -> property(p,if (kind == "light") "lightOptions" else "shape")
            "exprControl" -> addTrack("control." + p["name"],null,p["value"] ?: "0",
                if (p["type"] == "color") "color" else "number") { l,v ->
                l.copy(node=l.node.copy(children=l.node.children.map { if (it === p) it.with("value",v) else it }))
            }
        }
        effects.forEachIndexed { i,effect ->
            effect.children.filter { it.name == "property" }.forEach { property(it,"effect.$i",i) }
        }
        audioEffects.forEachIndexed { i,fx ->
            fx.kind?.params?.forEach { p ->
                addTrack("audio.effect.$i." + p.key,audioFxRef(i,p),fx[p].toString()) { l,v ->
                    l.updateAudioEffect(i) { current ->
                        val updated = current.with(p,v.toFloat())
                        app.absentmotion.audio.AudioFx(updated.node.withChild(p.key,null))
                    }
                }
            }
        }
        // Existing animated style, camera, mask and text sub-properties use the same XML paths as keyframes.
        fun collect(root: XmlNode, prefix: String) {
            val counts = hashMapOf<String,Int>()
            for (part in root.children) {
                if (part.name in setOf("kf","expression","exprControl","scene","effect","property","transform","path","audioEffects","content","fillColor","gain","frame","timeRemap","fov")) continue
                val i = counts.getOrElse(part.name) { 0 }
                counts[part.name] = i+1
                val field = prefix + part.name + if (i == 0) "" else "[$i]"
                val default = part["value"] ?: part.keyframes.firstOrNull()?.v
                if (default != null && (default.startsWith('#') || default.substringBefore(',').finiteFloat() != null))
                    child(field.replace('/','.'),field,default)
                if (part.children.isNotEmpty()) collect(part,"$field/")
            }
        }
        collect(node,"")
    }.distinctBy { it.path }
}
