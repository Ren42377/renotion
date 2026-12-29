package app.absentmotion

import app.absentmotion.model.Scene
import app.absentmotion.model.XmlNode
import app.absentmotion.model.fontNames
import app.absentmotion.model.imageUris
import app.absentmotion.model.modelUris
import app.absentmotion.model.walkForEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class EngineWalkTest {
    @Test fun cachedSubtreesFollowLayerReplacementWithoutHidingOtherResources() {
        val drawing = XmlNode.parse("""<shape id="1" outlineShape="s"><transform><rotation><kf t="0" v="1"/></rotation></transform></shape>""")
        val sprite = XmlNode.parse("""<shape id="2"><spriteFrame uri="sprite.png"/></shape>""")
        val original = XmlNode("scene", children = listOf(drawing, sprite))
        assertEquals(false, drawing.hasEngineInputs())
        assertEquals(setOf("sprite.png"), original.walkForEngine().images)
        val changed = original.copy(children = listOf(drawing.with("fillImage", "new.png"), sprite))
        assertEquals(setOf("new.png", "sprite.png"), changed.walkForEngine().images)
        assertEquals(setOf("sprite.png"), original.walkForEngine().images)
        assertEquals(false, changed.hasText())
        assertEquals(true, changed.withChild("text", XmlNode("text")).hasText())
    }

    private val scene = Scene.parse("""<scene width="100" height="100" fps="30">
        <media uri="m1" duration="1000"/>
        <text id="1" font="googlefonts:Roboto:400:false"/><text id="2"/>
        <shape id="3" fillType="media" fillImage="img1"/>
        <shape id="4" fillImage="img2"/>
        <shape id="5" fillType="color" fillImage="nope"/>
        <model id="6" src="model.glb" pose="p"/>
        <embedScene id="7"><scene><text id="8" font="f2"/><shape id="9" fillImage="img3"/>
            <effect id="absent.facetrack"><facepath uri="face"/></effect></scene></embedScene>
        </scene>""")

    @Test fun theSingleScanMatchesTheIndividualWalks() {
        val scan = scene.node.walkForEngine()
        assertEquals(scene.fontNames(), scan.fonts)
        assertEquals(scene.node.imageUris(), scan.images)
        assertEquals(scene.node.modelUris(), scan.models)
        assertEquals(scene.media.map { it.uri }, scan.media.map { it.uri })
    }
}
