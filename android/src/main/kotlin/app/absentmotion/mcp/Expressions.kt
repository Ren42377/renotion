package app.absentmotion.mcp

import app.absentmotion.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val functions = listOf(
    "time","value","thisComp","thisLayer","thisProperty","comp","layerById","controller","effect","pin",
    "position","rotation","scale","opacity","anchorPoint","parent","toComp","fromComp","toWorld","fromWorld",
    "toCompVec","fromCompVec","toWorldVec","fromWorldVec","sourceRectAtTime","sampleImage","marker",
    "add","sub","mul","div","clamp","dot","cross","normalize","length","lookAt","degreesToRadians","radiansToDegrees",
    "linear","ease","easeIn","easeOut","bezier","seedRandom","random","gaussRandom","noise","wiggle","temporalWiggle",
    "smooth","posterizeTime","framesToTime","timeToFrames","timeToTimecode","timeToFeetAndFrames","timeToCurrentFormat",
    "rgbToHsl","hslToRgb","hexToRgb","createPath","key","nearestKey","numKeys","valueAtTime","velocityAtTime",
    "speedAtTime","loopOut","loopIn","loopOutDuration","loopInDuration","velocity","speed","content","mask"
)

private fun JSONObject.owner() = id(if (has("layerId")) "layerId" else "id")
private fun JSONObject.path() = when (val p = getString("property")) {
    "transform.location" -> "transform.position"
    "transform.pivot" -> "transform.anchorPoint"
    else -> p
}
private fun Scene.owner(a: JSONObject, write: Boolean = false) =
    checkNotNull(layer(a.owner())) { "Unknown layerId in current composition" }.also {
        if (write) check(!it.locked) { "Layer locked" }
    }
private fun Layer.track(path: String) = checkNotNull(expressionTracks().find { it.path == path }) {
    "Unknown property $path. Use expression.capabilities with layerId."
}
private fun Layer.describe(e: XmlNode) = json("layerId" to id.toString(),"property" to e["property"],
    "enabled" to (e["enabled"] != "false"),"expression" to e["source"],
    "references" to e.children.map { json("name" to it["name"],"layerId" to it["layer"]) })
private val reference = Regex("""(?:\blayerById|\.layer)\s*\(\s*(['"])([^'"]+)\1\s*\)""")

internal fun Scene.attachExpression(a: JSONObject): Scene {
    val l = owner(a,true)
    val path = l.track(a.path()).path
    val script = a.getString("expression")
    require(script.isNotBlank() && script.toByteArray().size <= 16384) { "Expected 1..16384 bytes of JavaScript" }
    val refs = reference.findAll(script).map { it.groupValues[2] }.distinct().mapNotNull { name ->
        val source = layers.asReversed().firstOrNull { it.id.toString() == name || it.label == name } ?: return@mapNotNull null
        XmlNode("ref",mapOf("name" to name,"layer" to source.id.toString()))
    }.toList()
    val expr = XmlNode("expression",mapOf("version" to "1","property" to path,"source" to script,
        "enabled" to "true"),refs)
    return update(l.id) { it.withExpression(path,expr) }
}
private fun ExpressionFrame.resultFor(l: Layer, path: String): JSONObject =
    results.firstOrNull { it.optString("property") == path && it.optString("layerId") == l.id.toString() }
        ?: json("property" to path, "layerId" to l.id.toString(), "error" to "Missing or disabled expression")

private suspend fun Scene.bake(engine: app.absentmotion.engine.EngineThread, l: Layer, t: ExpressionTrack, start: Int, end: Int, step: Int): Scene {
    val ref = requireNotNull(t.ref) { "Property has no keyframe track" }
    require(t.kind !in setOf("path","string") && t.expression?.get("enabled") != "false" && t.expression != null)
    require(start in l.startTime..l.endTime && end in start..l.endTime && l.endTime > l.startTime)
    val times = (start..end step step).take(1801).toMutableList()
    if (times.last() != end) times += end
    require(times.size <= 1800) { "Too many samples. Increase stepMs." }
    val keys = t.keys.filter { l.timeOf(it.t) !in start..end } + times.map { ms ->
        val row = engine.evaluateExpressions(this,ms).resultFor(l,t.path)
        check(!row.has("error")) { row.optString("error") }
        Keyframe((ms - l.startTime).toFloat() / (l.endTime - l.startTime),t.encode(row.get("value")))
    }
    val elem = (t.raw ?: XmlNode(ref.name)).withKeyframes(keys)
    return update(l.id) { it.withElement(ref,elem).withExpression(t.path,null) }
}

internal fun Commands.expressionActions() {
    action("expression.functions","List supported expression helpers and globals") { functions }
    action("expression.capabilities","Optional layerId lists exact paths and types for this layer. Paths use zero-based effect indices.") { a ->
        val layer = if (a.has("layerId") || a.has("id")) editor(false).scene.owner(a) else null
        json("version" to 1,"engine" to "QuickJS / EffectCraft","units" to "seconds, degrees, scale & opacity in percent, RGBA 0..1",
            "layerIndex" to "1-based, front first. Use layerById(string) for durable references.",
            "limitations" to listOf("sampleImage reads the original layer in local coordinates, up to 8 samples per frame and 128x128 pixels per region","toComp uses orthographic projection","shape.path changes the first contour"),
            "tracks" to layer?.expressionTracks()?.map { json("property" to it.path,"type" to it.kind,
                "base" to it.read(layer.startTime/1000.0),"canBake" to (it.ref != null && it.kind !in setOf("path","string"))) })
    }
    action("expression.list","List expressions in the current composition, optional layerId") { a ->
        editor(false).scene.layers.filter { !a.has("layerId") || it.id == a.owner() }.flatMap { l -> l.expressions.map { l.describe(it) } }
    }
    action("expression.get","layerId, property. Return saved source and state") { a ->
        val l = editor(false).scene.owner(a)
        l.describe(checkNotNull(l.expression(a.path())) { "No expression" })
    }
    for (mode in listOf("validate","set","batch")) {
        val help = if (mode == "batch") "edits array of {layerId,property,expression}, one undo step"
            else "layerId, property, expression (JS), optional atMs. Example transform.position and wiggle(2,15)"
        action("expression.$mode",help) { a ->
            val s = editor()
            val original = s.scene
            val time = a.optInt("atMs",s.sampleMs)
            val edits = if (mode == "batch") a.getJSONArray("edits").let { arr ->
                require(arr.length() in 1..256)
                List(arr.length()) { arr.getJSONObject(it) }
            } else listOf(a)
            require(edits.map { it.owner() to it.path() }.distinct().size == edits.size) { "Duplicate property in batch" }
            val (next,rows) = withContext(Dispatchers.Default) {
                val next = edits.fold(original) { scene,edit -> scene.attachExpression(edit) }
                val frame = s.engine.evaluateExpressions(next,time)
                next to edits.map { frame.resultFor(next.owner(it),it.path()) }
            }
            val problem = rows.firstOrNull { it.has("error") }
            if (mode != "validate") {
                check(problem == null) { problem.toString() }
                check(editor() === s && s.scene.node === original.node) { "Scene changed. Refresh status." }
                s.edit { next }
            }
            json("valid" to (problem == null),"atMs" to time,"results" to rows)
        }
    }
    for (op in listOf("remove","enable")) action("expression.$op","layerId, property. For enable include enabled boolean") { a ->
        val s = editor()
        val l = s.scene.owner(a,true)
        val p = a.path()
        val saved = checkNotNull(l.expression(p)) { "No expression" }
        val next = if (op == "remove") null else saved.with("enabled",a.getBoolean("enabled").toString())
        s.edit { scene -> scene.update(l.id) { it.withExpression(p,next) } }
    }
    for (op in listOf("evaluate","sample","dependencies","errors")) {
        action("expression.$op","Optional layerId, property, atMs. For sample use timesMs array (1..240). Does not seek.") { a ->
            val s = editor(false)
            val scene = s.scene
            val times = if (op == "sample") a.getJSONArray("timesMs").let { arr ->
                require(arr.length() in 1..240)
                List(arr.length()) { arr.getInt(it) }
            } else listOf(a.optInt("atMs",s.sampleMs))
            withContext(Dispatchers.Default) {
                times.map { ms ->
                    ensureActive()
                    val results = s.engine.evaluateExpressions(scene,ms).results.filter {
                        (!a.has("layerId") || a.owner().toString() == it.optString("layerId")) &&
                        (!a.has("property") || a.path() == it.optString("property")) &&
                        (op != "errors" || it.has("error"))
                    }
                    json("atMs" to ms,"results" to results)
                }
            }
        }
    }
    action("expression.bake","Explicit conversion only. layerId, property, optional startMs,endMs,stepMs. Replaces expression with keyframes.") { a ->
        val s = editor()
        val scene = s.scene
        val l = scene.owner(a,true)
        val step = a.optInt("stepMs",maxOf(1,1000/scene.fps))
        require(step > 0)
        val next = withContext(Dispatchers.Default) {
            scene.bake(s.engine,l,l.track(a.path()),a.optInt("startMs",l.startTime),a.optInt("endMs",l.endTime),step)
        }
        check(editor() === s && s.scene.node === scene.node) { "Scene changed. Refresh status." }
        s.edit { next }
    }
    action("controller.add","layerId, name, type slider/angle/checkbox/point/point3D/color/dropdown, value. Hidden on the layer. Replace by name.") { a ->
        val s = editor()
        val l = s.scene.owner(a,true)
        val name = a.getString("name").trim()
        require(name.length in 1..80 && '.' !in name)
        val type = a.optString("type","slider")
        val v = when (type) {
            "point","point3D" -> formatFloats(a.vector("value",if (type == "point") 2 else 3))
            "slider","angle","dropdown" -> a.number("value").toString()
            "checkbox" -> if (a.getBoolean("value")) "1" else "0"
            "color" -> a.getString("value").also { require(parseColor(it) != null) }
            else -> error("Unsupported controller type")
        }
        val node = XmlNode("exprControl",mapOf("name" to name,"type" to type,"value" to v))
        s.edit { scene -> scene.update(l.id) { old ->
            old.copy(node=old.node.copy(children=old.node.children.filterNot { it.name == "exprControl" && it["name"] == name } + node))
        } }
        json("property" to "control.$name","type" to type)
    }
}
