package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.library.Importer
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject

internal fun String.contoursChecked(): List<Contour> {
    require(length in 1..262144)
    val paths = parseSvgPath(this)
    require(paths.isNotEmpty() && paths.sumOf { it.knots.size } in 2..8192)
    require(paths.all { c -> c.knots.all { k -> listOfNotNull(k.p, k.inHandle, k.outHandle).all {
        it.x in -1000000f..1000000f && it.y in -1000000f..1000000f
    } } })
    return paths
}

internal fun Scene.generated(spec: JSONObject, start: Int, end: Int): Layer {
    val kind = spec.optString("kind", "vector")
    require(kind in setOf("text", "shape", "vector", "null"))
    val attrs = linkedMapOf("label" to spec.optString("label", kind), "id" to Layer.newId().toString(),
        "startTime" to start.toString(), "endTime" to end.toString(), "fillType" to "color")
    val children = mutableListOf(XmlNode("fillColor", mapOf("value" to "#FFFFFFFF")))
    if (kind == "shape") {
        val shape = ShapeCatalog.all[spec.int("index", ShapeCatalog.all.indices)]
        if (shape.id.isNotEmpty()) attrs["s"] = shape.id
        if (shape.outline.isNotEmpty()) attrs["outlineShape"] = shape.outline
        attrs["fillType"] = shape.fillType
        children.addAll(shape.children)
    }
    if (kind == "text") {
        attrs["size"] = "48"
        attrs["textMetrics"] = "pixel"
        children.add(XmlNode("content", text = spec.getString("text")))
    }
    val tag = when (kind) { "null" -> "nullobj"; "text" -> "text"; else -> "shape" }
    var layer = Layer(XmlNode(tag, attrs, children)).withTransform("location", width / 2f, height / 2f, 0f)
    if (kind == "vector") layer = layer.withContours(spec.getString("d").contoursChecked())
    return spec.optJSONObject("patch")?.let { layer.patch(it) } ?: layer
}

internal fun Commands.elementActions() {
    val store by lazy { app.store }
    action("element.list", "My Elements IDs and dimensions") {
        disk { store.list().filter { it.isElement }.map {
            json("id" to it.id, "title" to it.title, "width" to it.width, "height" to it.height)
        } }
    }
    action("element.create", "title, optional width/height/fps, optional layers as in layer.createBatch. Returns library id.") { a ->
        val scene = Scene.create(a.getString("title").take(256), a.optInt("width",1080).coerceIn(16,8192),
            a.optInt("height",1080).coerceIn(16,8192), a.optInt("fps",30).coerceIn(1,120), 0)
        val list = a.optJSONArray("layers") ?: JSONArray()
        require(list.length() <= 500)
        val id = disk {
            var doc = scene
            repeat(list.length()) { i -> doc = doc.add(scene.generated(list.getJSONObject(i), 0, 1999)) }
            store.createElement(Scene(doc.node.with("type", "element").with("retime", "off")))
        }
        app.projectsChanged++
        json("id" to id)
    }
    action("element.add", "id from element.list, link defaults true") { a ->
        val s = editor()
        val id = a.getString("id")
        require(disk { store.list().any { it.id == id && it.isElement } })
        check(editor() === s)
        val before = s.scene
        s.addElement(store, id, a.optBoolean("link", true))?.let { error(it) }
        check(s.scene != before)
        s.selectedId?.toString()
    }
    action("element.save", "Save selected layer or group to My Elements") {
        val id = checkNotNull(editor().saveElementId(store))
        app.projectsChanged++
        json("id" to id)
    }
    action("element.unlink", "Unlink selected element") { editor().unlinkElement() }
    action("vector.get", "id. Read editable SVG paths in local coordinates") { a ->
        val paths = editor().target(a, false).contours.orEmpty()
        json("d" to paths.joinToString(" ") { it.toSvg() }, "contours" to paths.map { it.toSvg() })
    }
    action("vector.update", "id and d (SVG path, layer-local coordinates) at current time") { a ->
        val s = editor()
        val l = s.target(a)
        require(l.node.child("path") != null)
        val next = l.withContoursAt(a.getString("d").contoursChecked())
        s.edit { it.update(l.id) { next } }
    }
    for (name in listOf("vector.create", "layer.createBatch", "element.import")) action(name, when (name) {
        "vector.create" -> "d (SVG path centered at local origin), optional label and patch (layer.update fields)"
        "layer.createBatch" -> "layers array (max 500): kind vector(d), shape(index), text(text), null. Optional label, patch."
        else -> "format svg/xml/json, data string (SVG, self-contained scene XML, or JSON array of batch layers), title optional"
    }) { a ->
        val state = editor()
        val host = state.scene
        val start = host.frameStart(state.frame)
        val end = host.endTimeFor(state.frame, state.settings.defaultLayerDuration * 1000)
        val notes = mutableListOf<String>()
        val layers = disk {
            val format = if (name == "element.import") a.getString("format") else "batch"
            val data = a.optString("data")
            when (format) {
                "svg" -> {
                    val result = importSvg(data, a.optString("title", "SVG"), host, start, end)
                    notes.addAll(result.skipped.map { it.resolve(app) })
                    listOf(checkNotNull(result.layer) { "No supported SVG shapes" })
                }
                "xml" -> {
                    val xml = XmlNode.parse(data, 30000)
                    require(Importer.checkScene(xml) == null && xml.storedMediaUris().isEmpty())
                    val scene = Scene(xml).withCopiedLayerIds()
                    require(scene.layers.size in 1..500)
                    listOf(Layer(host.groupNode(mapOf("id" to Layer.newId().toString(), "label" to scene.title,
                        "startTime" to start.toString(), "endTime" to (start + scene.totalTime).toString()),
                        emptyList(), scene.totalTime).withChild("scene", scene.node)))
                }
                "batch", "json" -> {
                    val items = when {
                        format == "json" -> JSONArray(data)
                        name == "vector.create" -> JSONArray().put(a)
                        else -> a.getJSONArray("layers")
                    }
                    require(items.length() in 1..500)
                    List(items.length()) { host.generated(items.getJSONObject(it), start, end) }
                }
                else -> error("Unsupported format")
            }
        }
        check(editor() === state && state.scene.node === host.node) { "Scene changed" }
        val next = layers.fold(host) { scene, layer -> scene.add(layer) }
        state.edit { next }
        check(state.scene.node !== host.node) { "Cannot insert layers" }
        json("ids" to state.scene.layers.takeLast(layers.size).map { it.id.toString() }, "skipped" to notes)
    }
}
