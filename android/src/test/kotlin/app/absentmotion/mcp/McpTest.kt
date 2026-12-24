package app.absentmotion.mcp

import app.absentmotion.effects.EffectDefinition
import app.absentmotion.effects.EffectParam
import app.absentmotion.export.*
import app.absentmotion.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class McpTest {
    private val layer = Layer(XmlNode("shape", mapOf("id" to "9007199254740993", "endTime" to "2000")))

    @Test fun independentEditsMergeByLayerPropertyAndLogicalTime() {
        fun scene(x: String, color: String) = Scene(XmlNode("scene", children = listOf(
            XmlNode("shape", mapOf("id" to "1", "x" to x, "color" to color)))))
        val base = scene("1", "red")
        val manual = scene("2", "red")
        val ai = scene("3", "blue")
        val merge = SceneMerge()
        merge.record(base.node, manual.node, false)
        merge.record(base.node, ai.node, true)
        assertEquals(ai, merge.merge(base, manual, ai))
        merge.record(manual.node, scene("4", "red").node, false)
        assertEquals(scene("4", "blue"), merge.merge(base, scene("4", "red"), ai))
        merge.merge(base, Scene(XmlNode("scene")), ai)
        assertTrue(merge.conflicts.isNotEmpty())
    }

    @Test fun jsonPreservesLongIdsAsStringsAndNestedArrays() {
        val fields = json("id" to layer.id.toString(), "names" to listOf("A", "B"), "optional" to null)
        val decoded = JSONObject(fields.toString())
        assertEquals(layer.id, decoded.id())
        assertEquals("B", decoded.getJSONArray("names").getString(1))
        assertTrue(decoded.isNull("optional"))
    }

    @Test fun patchUsesEditorRotationAndScaleAndChecksBeforeCommit() {
        val change = json("location" to listOf(10, 20, 30), "rotation" to 90, "opacity" to 0.5, "scale" to listOf(2, 3))
        val next = layer.patch(change)
        assertEquals(90f, next.rotation, 0f)
        assertEquals(0.5f, next.opacity, 0f)
        assertArrayEquals(floatArrayOf(2f, 3f), next.scale, 0f)
        assertArrayEquals(floatArrayOf(10f, 20f, 30f), next.location, 0f)
        assertThrows(IllegalArgumentException::class.java) { layer.patch(change.put("opacity", 5)) }
        assertThrows(IllegalArgumentException::class.java) { layer.patch(json("scale" to listOf(1))) }
        assertEquals(1f, layer.opacity, 0f)
    }

    @Test fun liveEffectBoundsRespectLayerTimeAndOtherParameters() {
        val def = EffectDefinition("sample", "sample", "Sample", null, "", listOf(
            EffectParam("from", "From", "float", "1", 0f, 10f),
            EffectParam("to", "To", "float", "2", 0f, 10f, layerTime = true, after = "from")))
        val instance = def.instance()
        assertEquals(1.5f, def.formatParameter(layer, instance, "to", 1.5).toFloat(), 0f)
        for (bad in listOf(0.5, 2.5)) assertThrows(IllegalArgumentException::class.java) {
            def.formatParameter(layer, instance, "to", bad)
        }
    }

    @Test fun transparentExportCannotSilentlyFlattenAlpha() {
        val defaults = ExportSettings(720, 30)
        fun configure(container: String, codec: String) = defaults.configured(
            json("container" to container, "codec" to codec, "transparent" to true), ExportKind.Video, 30)
        assertTrue(configure("Mov", "ProRes").clear)
        val vp9 = configure("WebM", "Vp9")
        assertTrue(vp9.clear)
        assertEquals(AudioCodec.Opus, vp9.audio.codec)
        assertThrows(IllegalArgumentException::class.java) { configure("Mp4", "H264") }
        assertThrows(IllegalArgumentException::class.java) { configure("WebM", "ProRes") }
    }
}
