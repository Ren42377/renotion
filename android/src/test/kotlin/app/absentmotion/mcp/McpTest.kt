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

    @Test fun wakeRouteIsPairSpecificAndDoesNotExposeTheStoredDigest() {
        val digest = "ab".repeat(32)
        val action = wakeAction(digest)
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest("ren-motion:wake:v1:$digest".toByteArray())
        val suffix = hash.take(16).joinToString("") { "%02x".format(it) }
        assertEquals("app.absentmotion.mcp.WAKE_$suffix", action)
        assertNotEquals(wakeAction("cd".repeat(32)), action)
        assertFalse(action.contains(digest))
    }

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

    @Test fun concurrentInsertionsKeepBothEndsAndIgnoreDraftTimestamps() {
        val base = Scene(XmlNode("scene", mapOf("totalTime" to "0", "modifiedTime" to "100")))
        val newer = Scene(base.node.with("modifiedTime", "200"))
        assertTrue(base.sameDocument(newer))
        val left = base.add(layer)
        val right = newer.add(Layer(XmlNode("shape", mapOf("id" to "8", "endTime" to "750"))))
        assertFalse(left.sameDocument(right))
        val merge = SceneMerge()
        merge.record(base.node, left.node, false)
        merge.record(base.node, right.node, true)
        val merged = merge.merge(base, left, right)
        assertEquals(2000, merged.totalTime)
        assertEquals(2, merged.layers.size)
        assertTrue(merge.conflicts.isEmpty())
    }

    @Test fun keyframeAxesAndUndoAreMergedInWriteOrder() {
        fun scene(v: String) = Scene(XmlNode("scene", children = listOf(
            XmlNode("location", children = listOf(XmlNode("kf", mapOf("t" to "0.2", "v" to v)))))))
        val base = scene("1,2,0")
        val ai = scene("3,2,0")
        val manual = scene("1,6,0")
        val merge = SceneMerge()
        merge.record(base.node, ai.node, true)
        merge.record(base.node, manual.node, false)
        assertEquals(scene("3,6,0"), merge.merge(base, manual, ai))
        val move = scene("5,6,0")
        merge.record(manual.node, move.node, false)
        merge.record(move.node, manual.node, false)
        assertEquals(manual, merge.merge(base, manual, ai))
        merge.record(ai.node, scene("9,2,0").node, true)
        assertEquals(scene("9,6,0"), merge.merge(base, manual, scene("9,2,0")))
    }

    @Test fun openverseFiltersKeepSoundAndMusicSeparate() {
        val fx = Openverse.query(true, json("category" to "Ambience", "query" to "rain & wind", "length" to "long"))
        assertTrue(fx.contains("category=sound_effect") && fx.contains("q=ambience+rain+%26+wind"))
        val music = Openverse.query(true, json("category" to "Musik"))
        assertTrue(music.contains("category=music") && !music.contains("by"))
        assertThrows(IllegalArgumentException::class.java) {
            Openverse.query(true, json("category" to "Musik", "license" to "by"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Openverse.query(true, json("length" to "longest"))
        }
        assertTrue(Openverse.query(false, json("category" to "Vector")).contains("extension=svg"))
        assertTrue(Openverse.query(false, json("category" to "Texture", "query" to "ink")).contains("q=texture+ink"))
        val data = json("id" to "12345678-1234-1234-1234-123456789abc", "category" to "sound_effect",
            "url" to "https://example.org/fx.wav", "license" to "by")
        assertTrue(Openverse.valid(OvAsset(data, true)))
        assertFalse(Openverse.valid(OvAsset(data.put("category", "music"), true)))
        assertFalse(Openverse.valid(OvAsset(data.put("category", "unknown"), true)))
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
