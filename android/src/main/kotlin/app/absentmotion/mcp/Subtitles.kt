package app.absentmotion.mcp

import app.absentmotion.ai.*
import app.absentmotion.editor.*
import app.absentmotion.model.*
import app.absentmotion.platform.captionTextHeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal suspend fun EditorState.importSubtitles(text: String, options: JSONObject): JSONObject {
    val host = scene
    val clip = if (options.has("layerId")) options.id("layerId").also { require(host.layer(it) != null) } else null
    val offset = if (options.has("offsetMs")) options.int("offsetMs", -86400000..86400000) else 0
    val opts = options.optJSONObject("style") ?: JSONObject()
    val style = CaptionStyle(
        font = opts.optString("font", CaptionStyle().font),
        sizePercent = opts.optInt("sizePercent", 100).coerceIn(10, 400),
        color = if (opts.has("color")) opts.color("color") else CaptionStyle().color,
        outline = opts.optBoolean("outline", true),
        position = CaptionPosition.valueOf(opts.optString("position", "Bottom")),
        outlineThickness = opts.optInt("outlineThickness", 6).coerceIn(0,50),
        outlineColor = if (opts.has("outlineColor")) opts.color("outlineColor") else CaptionStyle().outlineColor
    )
    val fonts = checkNotNull(engine.fonts)
    val (result, skipped) = withContext(Dispatchers.Default) {
        val cues = srtCues(text)
        require(cues.isNotEmpty() && cues.size <= 10000) { "Invalid SRT or too many cues" }
        val chunks = host.srtChunks(text, clip, offset)
        require(chunks.isNotEmpty()) { "No cues within timeline" }
        val layers = host.captionLayers(chunks, style) { body, size ->
            captionTextHeight(fonts, body, style.font, size, captionWrap(host.width))
        }
        val invalid = (text.lineSequence().count { "-->" in it } - cues.size).coerceAtLeast(0)
        layers to invalid
    }
    check(scene.node === host.node) { "Project changed" }
    return addCueGroup(result,skipped)
}

internal fun EditorState.addCueGroup(result: List<Layer>, skipped: Int = 0): JSONObject {
    require(result.isNotEmpty())
    val id = Layer.newId()
    val end = result.maxOf { it.endTime }
    val attrs = mapOf("id" to id.toString(), "label" to "Subtitle", "startTime" to "0", "endTime" to end.toString())
    edit { it.add(Layer(it.groupNode(attrs, result.map { l -> l.node }, end))) }
    return json("groupId" to id.toString(), "layers" to result.size, "invalidCues" to skipped)
}

internal fun Commands.subtitleActions() {
    fun group(s: EditorState, a: JSONObject) = s.target(a, false).also {
        require(it.nested?.layers?.all { child -> child.kind == "text" } == true) { "Specify subtitle group id" }
    }
    action("subtitle.list", "id of subtitle group. Times relative to group in ms.") { a ->
        val group = group(editor(), a)
        json("startMs" to group.startTime, "cues" to group.nested!!.layers.map {
            json("cueId" to it.id.toString(), "text" to it.content, "startMs" to it.startTime, "endMs" to it.endTime)
        })
    }
    action("subtitle.create","SRT string in data, optional layerId, offsetMs and style") { a -> editor().importSubtitles(a.getString("data"),a) }
    for (op in listOf("delete","split","merge","add","batch")) action("subtitle.$op",
        "id group; cueId; split atMs and optional first/second text; merge nextId; add text,startMs,endMs; batch edits [{cueId,patch}]") { a ->
        val s = editor()
        val group = group(s,a)
        require(!group.locked && !group.timingLocked)
        var next = checkNotNull(group.nested)
        fun cue(id: Long) = checkNotNull(next.layer(id)).also { require(!it.locked && !it.timingLocked) }
        when (op) {
            "batch" -> {
                val list = a.getJSONArray("edits")
                require(list.length() in 1..5000)
                for (i in 0 until list.length()) {
                    val row = list.getJSONObject(i)
                    val l = cue(row.id("cueId"))
                    next = next.update(l.id) { it.patch(row.getJSONObject("patch")) }
                }
            }
            "add" -> {
                val base = next.layers.first()
                val from = a.int("startMs",0..86399999)
                val to = a.int("endMs",from+1..86400000)
                next = next.add(base.copy(node=base.node.with("id",Layer.newId().toString())).withTimes(from,to).withContent(a.getString("text")))
            }
            else -> {
                val l = cue(a.id("cueId"))
                when (op) {
                    "delete" -> { require(next.layers.size > 1) { "Delete the last cue by deleting the group" }; next = next.remove(l.id) }
                    "merge" -> {
                        val other = cue(a.id("nextId"))
                        require(l.id != other.id && l.startTime <= other.startTime)
                        next = next.remove(other.id).update(l.id) { it.withTimes(it.startTime,maxOf(it.endTime,other.endTime)).withContent(l.content+" "+other.content) }
                    }
                    else -> {
                        val at = a.int("atMs",l.startTime+1 until l.endTime)
                        val split = l.content.lastIndexOf(' ',l.content.length/2).takeIf { it > 0 } ?: (l.content.length/2)
                        val right = l.copy(node=l.node.with("id",Layer.newId().toString())).withTimes(at,l.endTime).withContent(a.optString("second",l.content.drop(split).trim()))
                        next = next.update(l.id) { it.withTimes(l.startTime,at).withContent(a.optString("first",l.content.take(split).trim())) }.add(right)
                    }
                }
            }
        }
        val end = next.layers.maxOf { it.endTime }
        s.edit { doc -> doc.update(group.id) { it.copy(node=it.node.withChild("scene",next.node.with("totalTime",end.toString()))
            .with("endTime",(group.startTime+end).toString())) } }
        json("cueIds" to next.layers.map { it.id.toString() })
    }
    action("subtitle.offset", "id, offsetMs delta. Move entire subtitle group.") { a ->
        val s = editor()
        val g = group(s, a)
        val start = g.startTime + a.int("offsetMs", -86400000..86400000)
        require(!g.locked && !g.timingLocked && start >= 0)
        s.edit { it.update(g.id) { l -> l.movedTo(start) } }
    }
    for (name in listOf("style", "update", "animate")) action("subtitle.$name",
        "id group. update: cueId and patch with text/startMs/endMs relative to group. style: patch with layer.update fields. animate: motion, slot, durationMs.") { a ->
        val s = editor()
        val g = group(s, a)
        check(!g.locked)
        val inner = g.nested!!
        val targets = if (name == "update") listOf(checkNotNull(inner.layer(a.id("cueId")))) else inner.layers
        var next = inner
        for (l in targets) {
            check(!l.locked)
            next = if (name == "animate") {
                val slot = MotionSlot.valueOf(a.getString("slot"))
                val motion = a.getString("motion")
                require(if (slot == MotionSlot.Loop) Animations.Loops.any { it.first == motion } else Animations.InOut.any { it.id == motion })
                next.withAnimation(l.id, slot, motion, a.int("durationMs", 1..3600000))
            } else next.update(l.id) { it.patch(a.getJSONObject("patch")) }
        }
        val end = maxOf(inner.totalTime, next.layers.maxOf { it.endTime })
        val changed = g.node.withChild("scene", next.node.with("totalTime", end.toString()))
            .with("endTime", maxOf(g.endTime, g.startTime + end).toString())
        s.edit { it.update(g.id) { l -> l.copy(node = changed) } }
    }
}
