package app.absentmotion.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.IdentityHashMap

internal typealias ExpressionSampler = (Scene,Layer,Int,Double,Double,Double,Double,Boolean) -> List<Double>

internal object ExpressionNative {
    init { System.loadLibrary("amexpr") }
    external fun rewrite(script: ByteArray): ByteArray?
    external fun render(reader: ExpressionProgram, input: ByteArray, times: ByteArray): ByteArray?
}

internal data class ExpressionFrame(val document: Scene, val results: List<JSONObject>)

// One immutable binding table per scene revision. A rendered copy never enters undo or project XML.
internal class ExpressionProgram(private val source: Scene) {
    private val tracks = mutableListOf<ExpressionTrack>()
    private val owners = IdentityHashMap<XmlNode,Scene>()
    private var sampler: ExpressionSampler? = null
    private var readsPixels = false
    private val clocks = mutableListOf<Pair<Layer?,Int>>()
    private val compositions = JSONArray()
    private val input: ByteArray
    private var last: Pair<Int,ExpressionFrame>? = null
    private val scripts = HashMap<String,String?>()

    init {
        composition(source,null,0)
        input = compositions.toString().toByteArray()
        require(input.size <= 8 * 1024 * 1024) { "Expression metadata limit" }
    }

    private fun description(t: ExpressionTrack): JSONObject {
        val index = tracks.size
        tracks += t
        val data = JSONObject().put("path",t.path).put("index",index).put("kind",t.kind)
            .put("uid",(t.layer.id.toString() + ":" + t.path).hashCode())
            .put("times",JSONArray(t.keys.map { (t.layer.startTime + it.t * (t.layer.endTime - t.layer.startTime)) / 1000.0 }))
            .put("keys",JSONArray(t.keys.map { t.decode(it.v) }))
        if (t.keys.isEmpty() && t.kind != "path" && t.path !in setOf("timeRemap","frame"))
            data.put("base",JSONObject.wrap(t.read(0.0)))
        val expr = t.expression?.takeUnless { it["enabled"] == "false" } ?: return data
        val code = expr["source"].orEmpty()
        val js = scripts.getOrPut(code) {
            if (code.isBlank() || code.length > 16384 || scripts.size >= 512) null
            else ExpressionNative.rewrite(code.toByteArray())?.decodeToString()
        }
        if (js.isNullOrEmpty()) data.put("error","Expression source is empty or exceeds limits")
        else data.put("script",js)
        return data.put("refs",JSONArray(expr.children.filter { it.name == "ref" }.map { listOf(it["name"],it["layer"]) }))
    }

    private fun markers(node: XmlNode) = JSONArray(node.children.filter { it.name == "bookmark" || it.name == "marker" }
        .map { listOf((it["t"]?.toIntOrNull() ?: 0) / 1000.0, it["label"] ?: it["name"].orEmpty()) })

    private fun composition(scene: Scene, parent: Layer?, parentIndex: Int): Int {
        val index = clocks.size
        clocks.add(parent to parentIndex)
        val layers = JSONArray()
        compositions.put(JSONObject().put("name",scene.title).put("fps",scene.fps)
            .put("w",scene.width).put("h",scene.height).put("bg",JSONArray(rgba(scene.bgColor)))
            .put("duration",scene.totalTime / 1000.0).put("markers",markers(scene.node)).put("layers",layers))
        for (layer in scene.layers.asReversed()) {
            owners[layer.node] = scene
            val tx = layer.expressionTracks()
            val size = layer.prop("size")
            val info = JSONObject().put("id",layer.id.toString()).put("name",layer.label)
                .put("type",layer.kind).put("start",layer.startTime/1000.0).put("end",layer.endTime/1000.0)
                .put("parent",layer.node["parent"]).put("hidden",layer.hidden)
                .put("markers",markers(layer.node)).put("size",layer.textSize)
                .put("w",layer.nested?.width ?: size?.getOrNull(0)?.times(2) ?: scene.width)
                .put("h",layer.nested?.height ?: size?.getOrNull(1)?.times(2) ?: scene.height)
                .put("effects",JSONArray(layer.effects.map { it["label"] ?: it["id"].orEmpty() }))
                .put("tracks",JSONArray(tx.map(::description)))
            layer.nested?.let { info.put("nested",composition(it,layer,index)) }
            layers.put(info)
        }
        return index
    }

    // Called by JNI for keyframe evaluation. No general object access is exposed to scripts.
    @Suppress("unused")
    fun read(index: Int, seconds: Double): ByteArray {
        // Negative indices sample a child clock when an ancestor's frame was overridden.
        if (index < 0) {
            val (parent,c) = clocks[-index]
            val fps = compositions.getJSONObject(c).getInt("fps")
            val ms = checkNotNull(parent).nestedTime(seconds * 1000,fps).ms
            return (ms / 1000.0).toString().toByteArray()
        }
        val track = tracks[index]
        val value = track.read(seconds,checkNotNull(owners[track.layer.node]).fps)
        val encoded = JSONArray().put(JSONObject.wrap(value)).toString()
        return encoded.substring(1,encoded.length - 1).toByteArray()
    }

    @Suppress("unused")
    fun pixels(index: Int, seconds: Double, x: Double, y: Double, rx: Double, ry: Double, post: Boolean): ByteArray {
        readsPixels = true
        val layer = tracks[index].layer
        val color = checkNotNull(sampler)(checkNotNull(owners[layer.node]),layer,(seconds*1000).toInt(),x,y,rx,ry,post)
        return JSONArray(color).toString().toByteArray()
    }

    private fun times(ms: Int): ByteArray {
        val values = DoubleArray(clocks.size)
        values[0] = ms.toDouble()
        for (i in 1 until values.size) {
            val (parent,c) = clocks[i]
            values[i] = checkNotNull(parent).nestedTime(values[c],compositions.getJSONObject(c).getInt("fps")).ms
        }
        return JSONArray(values.map { it / 1000.0 }).toString().toByteArray()
    }

    @Synchronized fun frame(ms: Int, pixels: ExpressionSampler? = null): ExpressionFrame {
        last?.takeIf { it.first == ms }?.let { return it.second }
        sampler = pixels
        val bytes = try { ExpressionNative.render(this,input,times(ms)) } finally { sampler = null }
        val output = if (bytes == null) JSONArray() else JSONArray(bytes.decodeToString())
        val rows = (0 until output.length()).map { output.getJSONObject(it) }.associateBy { it.getInt("index") }
        val changes = IdentityHashMap<XmlNode,Layer>()
        val diagnostics = mutableListOf<JSONObject>()
        tracks.forEachIndexed { index,t ->
            val expr = t.expression ?: return@forEachIndexed
            if (expr["enabled"] == "false") return@forEachIndexed
            val row = rows[index] ?: JSONObject().put("error","Expression timed out or exceeded runtime limits")
            row.put("layerId",t.layer.id.toString()).put("property",t.path)
            diagnostics.add(row)
            if (!row.has("error")) {
                try {
                    val l = changes[t.layer.node] ?: t.layer
                    changes[t.layer.node] = t.apply(l,row.get("value"))
                } catch (_: Exception) { row.put("error","Invalid value for " + t.path) }
            }
        }
        fun resolve(scene: XmlNode): XmlNode {
            var changed = false
            val next = scene.children.map { original ->
                var n = changes[original]?.node ?: original
                if (n.name == "embedScene" && n.hasExpressions) n.child("scene")?.let {
                    val inner = resolve(it)
                    if (inner !== it) n = n.withChild("scene",inner)
                }
                if (n !== original) changed = true
                n
            }
            return if (changed) scene.copy(children=next) else scene
        }
        return ExpressionFrame(Scene(resolve(source.node)),diagnostics).also { if (!readsPixels) last = ms to it }
    }
}

internal fun Scene.expressionFrame(ms: Int, pixels: ExpressionSampler? = null): ExpressionFrame {
    if (!node.hasExpressions) return ExpressionFrame(this,emptyList())
    val cache = node.sceneCache()
    val program = cache.expressionProgram ?: synchronized(cache) {
        cache.expressionProgram ?: ExpressionProgram(this).also { cache.expressionProgram = it }
    }
    return program.frame(ms,pixels)
}

internal fun Scene.resolvedAt(ms: Int, pixels: ExpressionSampler? = null): Scene {
    if (!node.hasExpressions) return this
    return try { expressionFrame(ms,pixels).document } catch (_: Exception) { this }
}
