package app.absentmotion.mcp

import app.absentmotion.effects.EffectCatalog
import app.absentmotion.export.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class IndependentMcpTest {
    private val shape = Layer(XmlNode("shape",mapOf("id" to "7","startTime" to "0","endTime" to "2000")))
    private val scene = Scene(XmlNode("scene",mapOf("width" to "720","height" to "1280"),listOf(shape.node)))

    @Test fun batchIsAtomicAndUsesExplicitIds() {
        val edit = json("action" to "layer.update","args" to json("id" to "7","label" to "edited"))
        val operations = JSONArray().put(edit).put(json("action" to "style.update","args" to json("id" to "7","blend" to "multiply")))
        val args = json("operations" to operations)
        val next = scene.batch(args,0,EffectCatalog())
        assertEquals("edited",next.layer(7)!!.label)
        assertEquals("multiply",next.layer(7)!!.blend)
        operations.put(json("action" to "layer.update","args" to json("id" to "8","hidden" to true)))
        assertThrows(IllegalStateException::class.java) { scene.batch(args,0,EffectCatalog()) }
        assertNotEquals("edited",scene.layer(7)!!.label)
    }

    @Test fun pinChangesRoundTripAndPreserveOtherPins() {
        val puppet = shape.addEffect(XmlNode("effect",mapOf("id" to "absent.puppet")))
        fun pin(l: Layer, op: String, values: String) = l.pinEdit(op,org.json.JSONObject(values),0)
        val a = pin(puppet,"add","{at:[0,0]}")
        val b = pin(a,"add","{at:[120,10]}")
        val c = pin(b,"move","{pin:1,at:[8,9]}")
        val d = pin(c,"keyframes","{pin:1,keys:[{t:0,value:[8,9]},{t:1,value:[10,20]}]}")
        val pins = d.effects.single().puppetPins(1f)
        assertEquals(Pt(10f,20f),pins.first().at)
        assertEquals(Pt(120f,10f),pins.last().at)
        assertEquals(1,pin(d,"remove","{pin:1}").effects.single().puppetPins(0f).size)
        assertThrows(NoSuchElementException::class.java) { pin(a,"remove","{pin:8}") }
    }

    @Test fun typedValuesKeepAnimatedTracks() {
        val keys = listOf(Keyframe(0f,"0"),Keyframe(1f,"-90"))
        val l = shape.withElement(PropRef.Rotation,XmlNode("rotation").withKeyframes(keys)).at(1000,30)
        val changed = l.changedValue(json("property" to "transform.rotation","value" to 30))
        assertEquals(3,changed.keyframes(PropRef.Rotation).size)
        assertEquals(0f,changed.keyframes(PropRef.Rotation).first().t,0f)
        assertEquals(0.5f,changed.keyframes(PropRef.Rotation)[1].t,0f)
        assertEquals("-90",changed.keyframes(PropRef.Rotation).last().v)
    }

    @Test fun vectorsAndBrushInputValidateGeometry() {
        val l = shape.withContours("M0 0 L30 30 L60 0 Z".contoursChecked())
        val updated = l.pointEdit("updatePoint",json("index" to 1,"at" to listOf(4,6)))
        assertEquals(Pt(4f,6f),updated.contours!!.first().knots[1].p)
        assertEquals(0.25f,JSONArray("[[10,20,0.25]]").strokePoints().single().pressure)
        assertThrows(IllegalArgumentException::class.java) { JSONArray("[[1,2,2]]").strokePoints() }
    }

    @Test fun shortcutsExcludeScreenNavigationAndExportChecksAudio() {
        assertTrue(independentShortcuts.containsAll(listOf("Split","TrimStart","CopyEffects","PasteKeyframes","ToggleClippingMask")))
        assertFalse(independentShortcuts.any { it in setOf("Export","Settings","PlayPause","Quit","CloseProject") })
        val base = ExportSettings(720,30)
        val options = base.configured(json("audioKbps" to 192,"sampleRate" to 48000,"channels" to 1), ExportKind.Video,30)
        assertEquals(48000, options.audio.sampleRate)
        assertThrows(IllegalArgumentException::class.java) { base.configured(json("sampleRate" to 100),ExportKind.Video,30) }
    }
}
