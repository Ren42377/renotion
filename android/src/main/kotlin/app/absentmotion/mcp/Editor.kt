package app.absentmotion.mcp

import android.util.Base64
import app.absentmotion.desk.DeskShortcuts
import app.absentmotion.desk.Shortcut
import app.absentmotion.editor.*
import app.absentmotion.model.*
import app.absentmotion.ui.editor.publicKind
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

internal fun EditorState.target(a: JSONObject, writable: Boolean = true): Layer {
    val id = if (a.has("id")) a.id() else checkNotNull(selectedId) { "Select a layer or specify id" }
    val l = checkNotNull(scene.layerAt(id, sampleMs)) { "Unknown layer id" }
    if (writable) check(!l.locked) { "Layer locked" }
    return l
}

private fun Layer.summary() = json(
    "id" to id.toString(), "kind" to kind, "mediaType" to publicKind(), "label" to label, "shape" to shape, "parent" to node["parent"],
    "startMs" to startTime, "endMs" to endTime, "hidden" to hidden, "lock" to node["lock"],
    "location" to location.toList(), "pivot" to pivot.toList(), "scale" to scale.toList(), "rotation" to rotation,
    "opacity" to opacity, "skew" to skew.toList(), "tilt" to tilt.toList(), "color" to formatColor(fillColor),
    "text" to node.child("content")?.text, "font" to node["font"], "textSize" to node["size"],
    "effects" to effects.map { it["id"] })

internal fun JSONObject.vector(key: String, size: Int): FloatArray {
    val v = getJSONArray(key)
    require(v.length() == size) { "$key needs $size numbers" }
    return FloatArray(size) { v.getDouble(it).toFloat().also { n -> require(n in -1000000f..1000000f) } }
}

internal fun Layer.patch(a: JSONObject): Layer {
    var l = this
    if (a.has("startMs") || a.has("endMs")) {
        check(!timingLocked)
        val start = if (a.has("startMs")) a.int("startMs", 0..86400000) else startTime
        val end = if (a.has("endMs")) a.int("endMs", start..86400000) else start + (endTime - startTime)
        l = l.withTimes(start, end)
    }
    for (key in a.keysList()) l = when (key) {
        "id", "startMs", "endMs", "revision", "projectId", "catalogRevision" -> l
        "label" -> l.withLabel(a.getString(key))
        "hidden" -> l.withHidden(a.getBoolean(key))
        "location", "pivot" -> l.withTransform(key, *a.vector(key, 3))
        "scale", "tilt" -> l.withTransform(key, *a.vector(key, 2))
        "skew" -> a.vector(key, 2).let { l.withSkew(it[0], it[1]) }
        "rotation" -> l.withRotation(a.number(key))
        "opacity" -> l.withTransform(key, a.number(key, 0f..1f))
        "color" -> l.withFill("color", a.color(key))
        "text" -> { require(kind == "text"); l.withContent(a.getString(key)) }
        "font" -> { require(kind == "text"); l.withFont(a.getString(key)) }
        "textSize" -> { require(kind == "text"); l.withTextSize(a.number(key, 1f..4096f)) }
        "align" -> { require(kind == "text"); l.withTextAlign(a.getString(key).also { require(it in listOf("left", "center", "right")) }) }
        "wrapWidth" -> { require(kind == "text"); l.withWrapWidth(a.int(key, 1..65536)) }
        "properties" -> {
            val values = a.getJSONObject(key)
            values.keysList().fold(l) { layer, name ->
                val p = ShapeCatalog.paramsFor(layer).first { it.prop == name }
                val value = when (p.kind.type) {
                    "vec2" -> formatFloats(values.vector(name, 2))
                    "bool" -> values.getBoolean(name).toString()
                    else -> formatFloats(floatArrayOf(p.bounded(values.number(name))))
                }
                layer.withProp(name, p.kind.type, value)
            }
        }
        else -> error("Unknown layer field $key")
    }
    return l
}

internal fun Commands.editorActions() {
    action("layer.list", "All layers at playhead in scene order. IDs are strings.") {
        val s = editor(false)
        s.scene.layers.map { it.at(s.sampleMs, s.scene.fps).summary() }
    }
    action("layer.get", "Optional id (defaults to selected). Includes shape properties and bounds.") { a ->
        val s = editor()
        val l = s.target(a, false)
        json("layer" to l.summary(), "bounds" to s.engine.layerBounds(l.id, s.sampleMs)?.toList(),
            "properties" to ShapeCatalog.paramsFor(l).map { p ->
                json("key" to p.prop, "kind" to p.kind.name, "min" to p.min, "max" to p.max, "value" to (l.propText(p.prop) ?: p.default))
            })
    }
    action("layer.hit", "Canvas x,y in pixels") { a ->
        val s = editor()
        s.engine.hitTest(a.number("x"), a.number("y"), s.sampleMs).toString()
    }
    action("shape.list", "Available shapes with index for layer.add") {
        ShapeCatalog.all.mapIndexed { i, d -> json("index" to i, "id" to d.id, "name" to d.name) }
    }
    action("layer.add", "kind text, shape (index from shape.list), null, camera, light or group. Optional text for text.") { a ->
        val s = editor()
        val kind = a.getString("kind")
        s.clearSelection()
        s.oneStep {
            when (kind) {
                "text" -> {
                    s.addText()
                    s.panel = EditorPanel.Tools
                    s.editSelected { it.withContent(a.optString("text", "")) }
                }
                "shape" -> s.addShape(ShapeCatalog.all[a.int("index", ShapeCatalog.all.indices)])
                "null" -> s.addNull()
                "camera" -> s.addCamera()
                "light" -> s.addLight()
                "group" -> s.addEmptyGroup()
                else -> error("Unknown layer kind")
            }
        }
        s.selectedId?.toString()
    }
    action("layer.update", "Optional id, label, hidden, location/pivot [x,y,z], scale/tilt/skew [x,y], rotation degrees, opacity 0..1, color #AARRGGBB, text, font, textSize, align, wrapWidth, startMs, endMs, properties object") { a ->
        val s = editor()
        val layer = s.target(a).patch(a)
        s.edit { it.update(layer.id) { layer } }
    }
    action("layer.batch", "edits array of layer.update objects. One undo step, all must be valid") { a ->
        val s = editor()
        val edits = a.getJSONArray("edits")
        require(edits.length() in 1..500)
        var next = s.scene
        for (i in 0 until edits.length()) {
            val edit = edits.getJSONObject(i)
            val id = s.target(edit).id
            next = next.update(id, s.sampleMs) { it.patch(edit) }
        }
        s.edit { next }
    }
    action("layer.lock", "id, lock all, timing or none") { a ->
        val lock = a.getString("lock").also { require(it in listOf("none", "all", "timing")) }
        val s = editor()
        s.setLock(s.target(a, false).id, lock.takeUnless { it == "none" })
    }
    action("layer.reorder", "id, index in layer.list") { a ->
        val s = editor()
        val l = s.target(a)
        s.edit { it.reorder(l.id, a.int("index", it.layers.indices)) }
    }
    action("layer.select", "id, ids array for multi-selection, all true, or empty to deselect") { a ->
        val s = editor()
        val ids = a.optJSONArray("ids")?.let { arr -> List(arr.length()) { arr.getString(it).toLong() } }
            ?: if (a.has("id")) listOf(a.id()) else emptyList()
        require(ids.all { s.scene.layer(it)?.locked == false })
        s.clearSelection()
        when {
            a.optBoolean("all") -> s.selectAll()
            ids.size == 1 -> s.switchLayer(ids.single())
            ids.isNotEmpty() -> { s.layerSelection.ids = ids.toSet(); s.layerSelection.active = true }
            else -> Unit
        }
    }
    action("layer.parent", "Parent selected layer to parentId or null") { a ->
        val s = editor()
        val parent = if (a.get("parentId") == JSONObject.NULL) null else a.id("parentId")
        require(parent == null || (parent != s.selectedId && s.scene.layer(parent) != null))
        s.setParent(parent)
    }
    action("group.create", "Group selected layers") { editor().run { groupLayers(layerSelection.ids.also { require(it.isNotEmpty()) }) } }
    action("group.enter", "id of nested scene") { a ->
        val s = editor()
        val layer = s.target(a)
        require(layer.nested != null)
        s.enterGroup(layer.id)
    }
    action("group.exit", "Return one level") { editor().also { require(it.inGroup) }.exitGroup() }
    action("group.ungroup", "Ungroup selected layer") { editor().ungroupSelected() }
    action("selection.align", "edge index 0..5") { editor().alignSelection(it.int("edge", 0..5)) }
    action("selection.distribute", "horizontal boolean") { editor().distributeSelection(it.getBoolean("horizontal")) }
    action("shortcut.list", "Editor actions including clipboard, trim, split, duplicate, delete and undo") { Shortcut.entries.map { it.name } }
    action("shortcut.run", "name from shortcut.list. Applies to current selection and editor context") { a ->
        val shortcut = Shortcut.valueOf(a.getString("name"))
        if (shortcut in listOf(Shortcut.PlayPause, Shortcut.Export)) foreground()
        val state = editor(shortcut != Shortcut.PlayPause)
        if (app.live) DeskShortcuts.run(state, shortcut, app.ui::closeEditor)
        else app.shortcut(state, shortcut)
    }
    action("timeline.seek", "frame or atMs") { a ->
        val s = editor(false)
        val frame = if (a.has("frame")) a.int("frame", 0..s.scene.lastFrame) else s.scene.frameAt(a.int("atMs", 0..s.scene.totalTime))
        s.playing = false
        s.stepTo(frame)
    }
    action("timeline.play", "Start playback with app visible") { foreground(); editor(false).playing = true }
    action("timeline.pause", "Pause playback") { editor(false).playing = false }
    action("timeline.markers", "List bookmarks. Optional toggle boolean at playhead") { a ->
        val s = editor()
        if (a.optBoolean("toggle")) s.edit { it.withBookmarkToggled(s.frame) }
        s.scene.bookmarks
    }
    action("history.undo", "Undo") { editor().also { check(it.canUndo) }.undo() }
    action("history.redo", "Redo") { editor().also { check(it.canRedo) }.redo() }
    action("audio.gain", "Adjust selected audio gain, value 0..4") { editor().setGain(it.number("value", 0f..4f)) }
    action("audio.extract", "Extract audio from selected video") { editor().extractAudio() }
    action("video.speed", "Set selected clip speed multiplier, value 0.1..10") { a ->
        val s = editor()
        val selected = checkNotNull(s.selected)
        require(!selected.timingLocked && !selected.remapped)
        s.oneStep { s.setVideoSpeed(a.number("value", 0.1f..10f), selected) }
    }
    action("preview", "Paused scene PNG at optional atMs") { a ->
        val s = editor()
        val scene = s.scene
        val ms = if (a.has("atMs")) a.int("atMs", 0..scene.totalTime) else s.sampleMs
        val ratio = minOf(1f, 960f / maxOf(scene.width, scene.height))
        val w = (scene.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (scene.height * ratio).roundToInt().coerceAtLeast(1)
        val file = File.createTempFile("canvas", ".png", app.cacheDir)
        try {
            check(s.engine.stillPng(scene, ms, w, h, file)) { "Preview render failed" }
            json("atMs" to ms, "width" to w, "height" to h, "png" to disk { Base64.encodeToString(file.readBytes(), Base64.NO_WRAP) })
        } finally { file.delete() }
    }
    animationActions()
}
