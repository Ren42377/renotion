package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.Matrix
import app.absentmotion.brushes.BrushLibrary
import kotlinx.coroutines.*

internal fun JSONObject.pt(key: String) = vector(key,2).let { Pt(it[0],it[1]) }
internal fun Pt.xy() = listOf(x,y)

internal fun JSONArray.strokePoints(): List<StrokePoint> {
    require(length() in 1..12000)
    return List(length()) { i ->
        val p = getJSONArray(i)
        fun f(j: Int) = p.getDouble(j).toFloat().also { require(it in -100000f..100000f) }
        StrokePoint(f(0),f(1),if (p.length() == 3) f(2).also { require(it in 0f..1f) } else 1f)
    }
}

internal fun Layer.pointEdit(op: String,a: JSONObject): Layer {
    require(node.child("path") != null)
    val ci = a.optInt("contour",0)
    fun changed(list: List<Contour>): List<Contour> {
        val path = list[ci]
        val index = a.optInt("index",path.knots.lastIndex)
        val next = when (op) {
            "addPoint" -> if (a.has("at")) path.withPointAppended(a.pt("at")) else path.withPointInserted(index,a.number("t",0f..1f))
            "deletePoint" -> { require(path.knots.size > 2 && index in path.knots.indices); path.withPointRemoved(index) }
            "toggleCurve" -> path.withPointCurveToggled(index)
            "close" -> path.copy(closed=a.optBoolean("closed",true),exclude=a.optBoolean("exclude",path.exclude))
            "updatePoint" -> path.withPointMoved(index,a.pt("at")-path.knots[index].p)
            "setHandles" -> {
                require(index in path.knots.indices)
                fun handle(k: String,old: Pt?) = if (!a.has(k)) old else if (a.isNull(k)) null else a.pt(k)
                path.copy(knots=path.knots.mapIndexed { j,k ->
                    if (j == index) k.copy(inHandle=handle("in",k.inHandle),outHandle=handle("out",k.outHandle)) else k
                })
            }
            else -> error("Unsupported path edit")
        }
        require(next.knots.size <= 8192)
        return list.mapIndexed { i,c -> if (i == ci) next else c }
    }
    return if (op in setOf("addPoint","deletePoint","close")) withEveryShape(::changed)
        else withContoursAt(changed(checkNotNull(contours)))
}

internal fun Commands.artActions() {
    action("layer.outline","Convert selected text or shape to editable outlines") { editor().convertToOutline() }
    action("path.get","id. Layer-local contours, control points, handles and shape keyframes") { a ->
        val l = editor().target(a,false)
        json("contours" to l.contours.orEmpty().map { c -> json("closed" to c.closed, "exclude" to c.exclude,
            "knots" to c.knots.map { json("at" to it.p.xy(), "in" to it.inHandle?.xy(), "out" to it.outHandle?.xy()) }) },
            "keys" to l.shapeKeys.map { k -> json("t" to k.t,"ease" to k.e,"d" to k.contours.joinToString(" ") { it.toSvg() }) })
    }
    for (op in listOf("addPoint","deletePoint","updatePoint","setHandles","toggleCurve","close"))
        action("path.$op","id, contour (default 0), index, at [x,y] or t for insert; handles in/out absolute or null, closed/exclude flags") { a ->
            change(a) { it.pointEdit(op,a) }
        }
    action("path.setKeyframes","id, keys [{t,d,ease?}] SVG paths with matching topology, normalized layer time") { a ->
        val ks = a.getJSONArray("keys")
        require(ks.length() in 1..500)
        val keys = List(ks.length()) { k -> ks.getJSONObject(k).let {
            ShapeKey(it.number("t",0f..1f),it.getString("d").contoursChecked(),it.optString("ease").ifBlank { null })
        } }
        val template = keys.first().contours.map { it.knots.size to it.closed }
        require(keys.zipWithNext().all { it.second.t-it.first.t >= 1e-6f } &&
            keys.all { k -> k.contours.map { it.knots.size to it.closed } == template })
        change(a) { require(it.node.child("path") != null); it.withShapeKeys(keys) }
    }
    action("drawing.create","Empty drawing at playhead. Optional label, durationMs and patch") { a ->
        val s = editor()
        val l = s.scene.generated(json("kind" to "null","label" to a.optString("label","Drawing")),
            s.timeMs,s.timeMs+a.optInt("durationMs",2000).also { require(it in 1..86400000) })
        val drawing = l.copy(node=l.node.copy(name="drawing").with("fillType","none")).patch(a.optJSONObject("patch") ?: JSONObject())
        s.edit { it.add(drawing) }
        json("id" to drawing.id.toString())
    }
    action("brush.presets","Built-in brush names. Use brush.list for imported IDs.") { BrushPreset.entries.map { it.name } }
    action("drawing.get","id, target Drawing/Paint/Mask. Optional index to include points.") { a ->
        val l = editor().target(a,false)
        val target = StrokeTarget.valueOf(a.optString("target",if(l.kind == "drawing") "Drawing" else "Paint"))
        json("maskEnabled" to l.brushMaskOn, "inverted" to l.brushMaskInverted,
            "strokes" to l.strokesIn(target).mapIndexed { i,s -> json("index" to i,"color" to formatColor(s.color),
                "width" to s.width,"tool" to s.tool.name,"count" to s.points.size,
                "points" to if (i == a.optInt("index",-1)) s.points.map { listOf(it.x,it.y,it.pressure) } else null) })
    }
    for (op in listOf("drawing.stroke","drawing.fill","drawing.erase","mask.paint","mask.erase","drawing.smart"))
        action(op,"id, points [[x,y,pressure?]] local, width, color, brush (brush.presets), brushId, hardness, flow, grain, spacing, smoothing, wholeStrokes. Optional target Drawing/Paint/Mask.") { a ->
            val s = editor()
            val l = s.target(a)
            val target = if (op.startsWith("mask.")) StrokeTarget.Mask else
                StrokeTarget.valueOf(a.optString("target",if (l.kind == "drawing") "Drawing" else "Paint"))
            require(when(target) {
                StrokeTarget.Drawing -> l.kind == "drawing"
                StrokeTarget.Mask -> l.maskable
                StrokeTarget.Paint -> l.paintable
            })
            val raw = a.getJSONArray("points").strokePoints()
            val points = if (!a.has("smoothing")) raw else ArrayList<StrokePoint>().also { it.smoothTo(raw,a.number("smoothing",0f..1f)) }
            val erase = op.endsWith("erase")
            val width = if (a.has("width")) a.number("width",0.1f..4096f) else 10f
            val preset = BrushPreset.valueOf(a.optString("brush","Classic"))
            val custom = if (a.has("brushId")) disk { BrushLibrary(app).installed().single { it.id == a.getString("brushId") } } else null
            val look = custom?.look ?: preset.look ?: BrushLook("classic")
            val picked = look.copy(flow=a.fraction("flow",look.flow),grain=a.fraction("grain",look.grain),
                spacing=a.fraction("spacing",look.spacing),minSize=a.fraction("minSize",look.minSize))
            val hardness = a.fraction("hardness",custom?.hardness ?: preset.hardness)
            val color = if (a.has("color")) a.color("color") else -1
            val tool = when {
                erase -> DrawTool.Eraser
                op == "drawing.fill" || op == "drawing.smart" -> DrawTool.Fill
                a.optBoolean("pen") -> DrawTool.Pen
                else -> DrawTool.Brush
            }
            val paths = if (op == "drawing.smart") coroutineScope {
                val matrix = checkNotNull(s.scene.worldMatrix(l.id,s.sampleMs))
                val smart = SmartStroke(this,async { s.edgePicture(l.id,s.sampleMs) },matrix,width/2,false,Matrix(),color,width,hardness)
                points.forEach { smart.add(it.x,it.y) }
                checkNotNull(smart.finish()).also { require(it.isNotEmpty()) }
            } else listOf(points)
            val out = if (erase && a.optBoolean("wholeStrokes"))
                l.withoutStrokes(l.strokesIn(target).touchedBy(points,width/2),target)
            else paths.fold(l.withBrushImages(custom?.images.orEmpty(),target)) { current,path ->
                current.withStroke(Stroke(path,color,tool,width,hardness,picked.takeIf { tool == DrawTool.Brush }),target)
            }
            s.edit { it.update(l.id) { out } }
            json("id" to l.id.toString(),"target" to target.name,"count" to out.strokesIn(target).size)
        }
    action("drawing.remove","id, index, target Drawing/Paint/Mask") { a ->
        change(a) { l ->
            val t = StrokeTarget.valueOf(a.getString("target"))
            l.withoutStrokes(setOf(a.int("index",l.strokesIn(t).indices)),t)
        }
    }
    action("mask.invert","id, optional enabled, invert (defaults to toggle)") { a ->
        change(a) { require(it.hasBrushMask); it.withBrushMask(a.optBoolean("enabled",it.brushMaskOn),a.optBoolean("invert",if (a.has("enabled")) it.brushMaskInverted else !it.brushMaskInverted)) }
    }
    action("mask.cut","id. Separate a painted mask into two layers") { a ->
        val s = editor()
        val l = s.target(a)
        require(l.hasBrushMask)
        s.cutBrushMask(l.id)
        json("id" to s.selectedId?.toString())
    }
    action("text.axes","Text layer id, optional values by four-character axis (wght, wdth, slnt, ital, opsz)") { a ->
        val s = editor()
        val layer = s.target(a,false)
        require(layer.kind == "text")
        val axes = a.optJSONObject("values")
        if (axes != null) change(a) { l -> axes.keysList().fold(l) { current,key ->
            require(key.matches(Regex("[A-Za-z0-9]{4}")))
            current.withFontAxis(key,axes.number(key))
        } }
        s.target(a,false).fontAxes
    }
}
internal fun JSONObject.fraction(key: String, fallback: Float) = if (has(key)) number(key,0f..1f) else fallback
