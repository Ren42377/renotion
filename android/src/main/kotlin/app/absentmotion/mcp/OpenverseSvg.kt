package app.absentmotion.mcp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import app.absentmotion.model.*
import kotlin.math.roundToInt

// Ignore the conventional SVG declaration, but never accept an entity subset,
// script, embedded document or external reference from a remote file.
internal fun checkedSvg(source: String): String {
    val text = source.replaceFirst(Regex("""(?is)<!DOCTYPE\s+svg\s+(?:PUBLIC|SYSTEM)\s+[^<>\[\]]*>"""), "")
    require(!Regex("""(?i)<!DOCTYPE|<!ENTITY|<(?:\w+:)?(?:script|foreignObject)\b|(?:href|src)\s*=\s*["'](?!#)""")
        .containsMatchIn(text)) { "SVG berisi referensi eksternal atau konten aktif" }
    return text
}

internal fun renderOpenverseSvg(text: String, side: Int): Bitmap {
    require(side in 1..1024)
    val root = svgPreviewItems(checkedSvg(text), side)
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val path = Path()
    val paint = Paint()
    fun draw(item: SvgItem, parent: Float) {
        if (item is SvgGroup) {
            val alpha = parent * item.opacity
            item.children.forEach { draw(it, alpha) }
            return
        }
        item as SvgShape
        path.rewind()
        path.fillType = if (item.evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
        for (c in item.contours) {
            val first = c.knots.firstOrNull() ?: continue
            path.moveTo(first.p.x, first.p.y)
            var from = first
            for (i in 1 until (c.knots.size + if (c.closed) 1 else 0)) {
                val to = c.knots.getOrNull(i) ?: first
                val a = from.outHandle ?: from.p
                val b = to.inHandle ?: to.p
                if (from.outHandle == null && to.inHandle == null) path.lineTo(to.p.x, to.p.y)
                else path.cubicTo(a.x, a.y, b.x, b.y, to.p.x, to.p.y)
                from = to
            }
            if (c.closed) path.close()
        }
        fun render() {
            paint.isAntiAlias = true
            paint.alpha = (paint.alpha * parent * item.opacity).roundToInt().coerceIn(0, 255)
            canvas.drawPath(path, paint)
        }
        item.fill?.let { fill ->
            paint.reset()
            when (fill) {
                is SolidFill -> paint.color = fill.argb
                is GradientFill -> {
                    val a = fill.p0
                    val b = fill.p1
                    val radius = a.distanceTo(b)
                    if (radius <= 0f || !radius.isFinite()) paint.color = fill.start
                    else paint.shader = if (fill.radial)
                        RadialGradient(a.x, a.y, radius, fill.start, fill.end, Shader.TileMode.CLAMP)
                    else LinearGradient(a.x, a.y, b.x, b.y, fill.start, fill.end, Shader.TileMode.CLAMP)
                }
            }
            render()
        }
        item.stroke?.let { stroke ->
            paint.reset()
            paint.style = Paint.Style.STROKE
            paint.color = stroke.argb
            paint.strokeWidth = stroke.width
            paint.strokeCap = when (stroke.cap) {
                "round" -> Paint.Cap.ROUND
                "square" -> Paint.Cap.SQUARE
                else -> Paint.Cap.BUTT
            }
            paint.strokeJoin = when (stroke.join) {
                "round" -> Paint.Join.ROUND
                "bevel" -> Paint.Join.BEVEL
                else -> Paint.Join.MITER
            }
            render()
        }
    }
    draw(root, 1f)
    return bitmap
}
