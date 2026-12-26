package app.absentmotion.mcp

import app.absentmotion.editor.EditHistory
import app.absentmotion.effects.EffectCatalog
import app.absentmotion.model.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CoverageMcpTest {
    private val base = Scene(XmlNode("scene", mapOf("title" to "Test"), listOf(
        XmlNode("shape", mapOf("id" to "12","label" to "Original","endTime" to "2000"))
    )))

    @Test fun everyBundledEffectIsDescribedAndRoundTripsWithItsControls() {
        val assets = File("../shared/assets/effects")
        val index = JSONArray(File(assets,"index.json").readText())
        val catalog = EffectCatalog.parse { File(assets,it).inputStream() }
        val ids = List(index.length()) { "absent." + index.getString(it) }.toSet()
        assertTrue(ids.size >= 253)
        assertEquals(ids,catalog.definitions.map { it.id }.toSet())
        for (def in catalog.definitions) {
            val fx = def.instance()
            val layer = base.layers.single().addEffect(fx)
            val schema = def.details(layer,fx)
            assertEquals(def.id,schema.getString("id"))
            val params = schema.getJSONArray("params")
            assertEquals(def.params.size,params.length())
            for (i in def.params.indices) {
                val p = def.params[i]
                assertEquals(p.id,params.getJSONObject(i).getString("id"))
                assertEquals(p.default,fx.effectProperty(p.id)?.get("value"))
            }
            val saved = base.update(12) { layer }.node.toXml()
            val restored = Scene(XmlNode.parse(saved)).layers.single().effects.single()
            assertEquals(def.id,restored["id"])
            for (preset in def.presets) assertEquals(def.id,def.instance(preset,2000)["id"])
        }
    }

    @Test fun registryExposesEveryPlannedOperationWithoutAttachingAnActivity() {
        val commands = Commands { error("Discovery cannot access a device, renderer or project") }
        val actual = commands.names
        val required = editorCoverage.values.flatMap { it.split(" ") }.toSet()
        assertEquals(emptySet<String>(),required - actual)
        assertEquals(emptySet<String>(),actual.intersect(setOf("screen","ui.back","ui.gesture","settings.set","tool.open",
            "plugin.remove","workspace.mode","home.navigate","timeline.play")))
        assertTrue(independentShortcuts.all { name -> app.absentmotion.desk.Shortcut.entries.any { it.name == name } })
        println("Independent MCP actions=${actual.size} shortcuts=${independentShortcuts.size} groups=${editorCoverage.size}")
    }

    @Test fun auditDetectsMissingHandlersInsteadOfAssumingAvailability() {
        val report = coverageReport(setOf("puppet.add"),EffectCatalog(),"rig")
        val row = report.getJSONArray("features").getJSONObject(0)
        assertEquals("Missing",row.getString("status"))
        assertTrue(row.getJSONArray("missing").toString().contains("puppet.move"))
        assertFalse(row.getJSONArray("missing").toString().contains("puppet.add"))
        assertTrue(manualFeatures.contains("global settings"))
    }

    @Test fun localUndoAndRedoPreservePeerChangesAcrossSeveralEdits() {
        var current = base
        val history = EditHistory({current}) { updated,_ -> current = updated }
        history.edit(null, current.update(12) { it.withLabel("first") })
        history.edit(null, current.update(12) { it.withLabel("second") })
        history.receiveSharedScene(current.update(12) { it.withHidden(true) },::reconcileHistory)
        assertEquals("first",history.undo()!!.layers.single().label)
        assertTrue(current.layers.single().hidden)
        assertEquals("Original",history.undo()!!.layers.single().label)
        assertTrue(current.layers.single().hidden)
        history.receiveSharedScene(current.withTitle("renamed"),::reconcileHistory)
        assertEquals("first",history.redo()!!.layers.single().label)
        assertEquals("second",history.redo()!!.layers.single().label)
        assertEquals("renamed",current.title)
        assertTrue(current.layers.single().hidden)
    }

    @Test fun anOverlappingEditIsNeverRolledBackByTheOtherEditorsUndo() {
        val prior = base.update(12) { it.withLabel("user") }
        val now = prior.update(12) { it.withLabel("AI") }
        assertEquals("AI",reconcileHistory(prior,base,now).layers.single().label)
        assertTrue(reconcileHistory(prior,base,prior.remove(12)).layers.isEmpty())
    }

    @Test fun keyframeAndPathValuesPersistWithoutUsingScreenState() {
        val path = "M0 0 L10 0 L10 10 Z".contoursChecked()
        val l = base.layers.single().withContours(path).withShapeKeys(listOf(ShapeKey(0f,path),ShapeKey(1f,path)))
        val edited = l.copy(t=0.5f).pointEdit("updatePoint",json("at" to listOf(3,4),"index" to 0))
        assertEquals(3,edited.shapeKeys.size)
        assertEquals(Pt(3f,4f),edited.shapeKeys[1].contours.first().knots.first().p)
        assertEquals(Pt(0f,0f),edited.shapeKeys.last().contours.first().knots.first().p)
    }
}
