package app.renotion.engine

data class RenderedView(val serial: Long, val timeMs: Int)

data class SnapGuide(val vertical: Boolean, val at: Float, val wide: Boolean)

data class PreviewView(
    val timeMs: Int, val scale: Float, val dx: Float, val dy: Float, val selectedId: Long = 0, val handles: Int = 8,
    val pixels: Boolean = false, val divisor: Int = 1, val gridSpacing: Float = 0f, val solo: Int = 0,
    val soloIds: List<Long> = emptyList(), val camera: Boolean = true, val guides: List<SnapGuide> = emptyList(),
    val refPx: Float = 0f, val accurateBlur: Boolean = false, val surfaceWidth: Int = 0,
    val backgroundArgb: Int? = null,
)

internal fun previewScaleFix(surfaceWidth: Int, divisor: Int, targetWidth: Int): Float {
    if (surfaceWidth <= 0 || targetWidth <= 0) return 1f
    val expected = (surfaceWidth / divisor.coerceAtLeast(1)).coerceAtLeast(1)
    return if (kotlin.math.abs(targetWidth - expected) > 1) targetWidth.toFloat() / expected else 1f
}

// One instance per render thread. JNI consumes the arrays synchronously.
internal class PreviewBuffers {
    private var selection: List<Long> = emptyList()
    private var sortedIds: LongArray? = null
    private var packed: FloatArray? = null

    fun soloIds(view: PreviewView): LongArray? {
        if (view.solo == 0 || view.soloIds.isEmpty()) {
            selection = emptyList()
            sortedIds = null
        } else if (view.soloIds != selection) {
            selection = view.soloIds
            sortedIds = selection.toLongArray().apply { sort() }
        }
        return sortedIds
    }

    fun guides(items: List<SnapGuide>): FloatArray? {
        if (items.isEmpty()) return null
        val length = items.size * 3
        val out = packed?.takeIf { it.size == length } ?: FloatArray(length).also { packed = it }
        var at = 0
        for (guide in items) {
            out[at++] = if (guide.vertical) 1f else 0f
            out[at++] = guide.at
            out[at++] = if (guide.wide) 1f else 0f
        }
        return out
    }

    fun clear() {
        selection = emptyList()
        sortedIds = null
        packed = null
    }
}

