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
        assertTrue(fx.contains("source=freesound") && !fx.contains("category=") && fx.contains("q=ambience+rain+%26+wind") && fx.contains("length=long"))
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

    @Test fun openverseSoundEffectsAlsoUseTaggedFreesoundResultsWithoutCategory() {
        val search = Openverse.query(true, json("category" to "SFX"))
        assertTrue(search.contains("source=freesound"))
        assertTrue(search.contains("q=foley"))
        assertFalse(search.contains("category=sound_effect"))
        fun audio(id: Int, tag: String) = json("id" to "12345678-1234-1234-1234-123456789ab$id",
            "url" to "https://example.org/effect.mp3", "source" to "freesound", "license" to "cc0",
            "tags" to listOf(json("name" to tag)))
        val response = json("page_count" to 24, "results" to listOf(
            audio(1,"rain"), audio(2,"field-recording"), audio(3,"music"), audio(4,"other"),
            audio(5,"sfx").put("category","music"), audio(6,"ambience").put("mature",true),
            audio(7,"sfx").put("license","by-nc"), audio(8,"sfx").put("title","Guitar melody"),
            audio(9,"sfx").put("source","unclassified")))
        val result = Openverse.results(response, true, json("category" to "SFX"))
        assertEquals(listOf('1','2'), result.items.map { it.id.last() })
        assertTrue(result.more)
        assertFalse(Openverse.results(response, true, json("page" to 12)).more)
        assertThrows(IllegalArgumentException::class.java) { Openverse.query(true, json("page" to 13)) }
    }

    @Test fun soundPicksUseLicensedOpenverseIdsAndOnlyFetchHttps() {
        val effects = openversePicks("SFX")
        val ambience = openversePicks("Ambience")
        assertEquals(3, effects.size)
        assertEquals(3, ambience.size)
        assertTrue(openversePicks("Musik").isEmpty())
        assertEquals(6, (effects + ambience).distinctBy { it.id }.size)
        for (asset in effects + ambience) {
            assertTrue(asset.audio && !asset.music && asset.license == "cc0")
            assertTrue(asset.credit.contains(asset.page))
            assertTrue(asset.field("url").startsWith("https://cdn.freesound.org/previews/"))
        }
        val legacy = JSONObject(effects.first().source.toString())
            .put("url","http://cdn.freesound.org/previews/398/398026_7586736-hq.mp3")
        assertEquals(effects.first().field("url"), OvAsset(legacy, true).field("url"))
        assertFalse(Openverse.valid(OvAsset(legacy.put("url","http://example.org/sample.mp3"), true)))
    }

    @Test fun svgPreviewUsesOriginalGeometryWithNoThumbnailOrExternalLoad() {
        val image = OvAsset(json("id" to "12345678-1234-1234-1234-123456789abc",
            "url" to "https://example.org/ICON.SVG?width=400", "license" to "by"), false)
        assertTrue(Openverse.valid(image))
        assertEquals("svg",image.type)
        val input = """<!DOCTYPE svg SYSTEM "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd">
            <svg viewBox="0 0 10 10"><path d="M0 0L10 10" fill="none" stroke="blue"/></svg>"""
        val shapes = svgPreviewItems(checkedSvg(input), 100).children
        val line = shapes.single() as SvgShape
        assertEquals(10f, line.contours.single().knots.first().p.x, 0.1f)
        assertEquals(90f, line.contours.single().knots.last().p.x, 0.1f)
        assertNotNull(line.stroke)
        for (bad in listOf("""<svg><image href="https://invalid/image"/></svg>""",
            "<svg><script/></svg>", """<!DOCTYPE svg [<!ENTITY x "hello">]><svg/>""")) {
            assertThrows(IllegalArgumentException::class.java) { checkedSvg(bad) }
        }
    }

    @Test fun expressionFrameKeepsKeysAndResolvesLinkedLayersAfterReload() {
        fun script(path: String, code: String) = XmlNode("expression",mapOf("source" to code,"property" to path))
        val x = "transform.position"
        val key = XmlNode("location").withKeyframes(listOf(Keyframe(0f,"10,0,0"),Keyframe(1f,"110,0,0")))
        val moving = layer.withLabel("Leader").withElement(PropRef.Location,key)
            .withExpression(x,script(x,"value + [time*20,5,0]"))
        val other = layer.withId(42).withExpression(x,script(x,"thisComp.layer('Leader').position + [2,3,0]"))
            .withExpression("transform.scale",script("transform.scale","[50,125]"))
        val source = Scene(XmlNode("scene",mapOf("totalTime" to "2000"),listOf(moving.node,other.node)))
        val restored = Scene(XmlNode.parse(source.node.toXml()))
        val result = restored.expressionFrame(1000)
        assertEquals(result.results.toString(),3,result.results.count { !it.has("error") })
        assertArrayEquals(floatArrayOf(82f,8f,0f),result.document.layer(42)!!.location,0.01f)
        assertArrayEquals(floatArrayOf(0.5f,1.25f),result.document.layer(42)!!.scale,0.01f)
        assertEquals(2,restored.layer(layer.id)!!.keyframes(PropRef.Location).size)
        assertTrue(restored.layer(42)!!.keyframes(PropRef.Location).isEmpty())
        val disabled = restored.update(42) { it.withExpression(x,it.expression(x)!!.with("enabled","false")) }
        assertArrayEquals(floatArrayOf(0f,0f,0f),disabled.resolvedAt(1000).layer(42)!!.location,0f)
    }

    @Test fun expressionMcpUsesDurableReferencesAndInvisibleControls() {
        val position = "transform.position"
        val leader = layer.withLabel("Follower target").withTransform("location",20f,50f,0f)
        val control = XmlNode("exprControl",mapOf("name" to "offset","type" to "slider","value" to "12"))
        val follower = layer.withId(12).copy(node=layer.withId(12).node.withChild("exprControl",control))
        val scene = Scene(XmlNode("scene",children=listOf(leader.node,follower.node))).attachExpression(json(
            "layerId" to "12","property" to position,"expression" to "thisComp.layer('Follower target').position + [controller('offset'),0,0]"))
        val renamed = scene.update(leader.id) { it.withLabel("Renamed") }
        val resolved = renamed.expressionFrame(500)
        assertEquals(resolved.results.toString(),32f,resolved.document.layer(12)!!.location[0],0.01f)
        val copies = copyLayers(renamed.layers)
        assertEquals(copies.first().id.toString(),copies.last().expression(position)!!.children.single()["layer"])
        assertTrue(copies.last().keyframes(PropRef.Location).isEmpty())
        val duplicateScene = Scene(XmlNode("scene",children = listOf(
            copies.first().withTransform("location",80f,50f,0f).node,copies.last().node)))
        val frame = duplicateScene.expressionFrame(500)
        assertEquals(frame.results.toString(),92f,frame.document.layer(copies.last().id)!!.location[0],0.01f)
    }

    @Test fun expressionFollowsPuppetInCompositionSpace() {
        val point = Pt(10f,20f)
        val puppet = XmlNode("effect",mapOf("id" to "puppet")).withPuppetPin(point,point)
        val source = layer.withId(2).withTransform("location",100f,200f,0f)
            .withTransform("scale",2f,2f).withRotation(90f).addEffect(puppet)
        val scene = Scene(XmlNode("scene",children=listOf(source.node,layer.withId(3).node)))
            .attachExpression(json("layerId" to "3","property" to "transform.position",
                "expression" to "var head=layerById('2'); head.toComp(pin(head,'pin1',1))"))
        val result = scene.expressionFrame(1000)
        assertArrayEquals(result.results.toString(),floatArrayOf(140f,180f,0f),result.document.layer(3)!!.location,0.01f)
    }

    @Test fun expressionAnimateTextEffectsAndAudio() {
        val fx = XmlNode("effect",mapOf("id" to "puppet"),listOf(XmlNode("property",mapOf("name" to "pin1","type" to "point","value" to "1,2"))))
        val text = layer.withId(10).let { Layer(it.node.copy(name="text")).withContent("abc").addEffect(fx) }
        val scene = Scene(XmlNode("scene",children=listOf(text.node)))
        fun Scene.apply(path: String,code: String) = attachExpression(json("layerId" to "10","property" to path,"expression" to code))
        val scripted = scene.apply("text.sourceText","value + ' ' + timeToFrames(time, 30)")
            .apply("effect.0.pin1","value + [10,20]").apply("audio.gain","time*0.5")
        val result = scripted.expressionFrame(1000)
        val actual = result.document.layer(10)!!
        assertEquals(result.results.toString(),"abc 30",actual.content)
        assertEquals(11f,actual.effects[0].effectProperty("pin1")!!["value"]!!.substringBefore(',').toFloat(),0.01f)
        assertEquals(0.5f,actual.node.child("gain")!!["value"]!!.toFloat(),0.001f)
        assertEquals("abc",scripted.layer(10)!!.content)
    }

    @Test fun expressionsFollowEffectsAndSurviveNestedComposition() {
        val field = XmlNode("property",mapOf("name" to "amount","value" to "10"))
        val effect = XmlNode("effect",mapOf("id" to "test"),listOf(field))
        val l = layer.addEffect(effect).addEffect(effect.with("id","other"))
        val s = Scene(XmlNode("scene",mapOf("totalTime" to "2000"),listOf(l.node)))
            .attachExpression(json("id" to l.id.toString(),"property" to "effect.0.amount","expression" to "value+time"))
        val moved = s.layer(l.id)!!.moveEffect(0,1)
        assertEquals("value+time",moved.expression("effect.1.amount")!!["source"])
        assertEquals(2,moved.duplicateEffect(1).expressions.size)
        val group = XmlNode("embedScene",mapOf("id" to "123","startTime" to "500","endTime" to "2500"),listOf(s.node))
        val parent = Scene(XmlNode("scene",children=listOf(group)))
        val frame = parent.expressionFrame(1000)
        assertEquals(frame.results.toString(),10.5,frame.results.single().getDouble("value"),0.05)
        val frozen = parent.attachExpression(json("id" to "123","property" to "frame","expression" to "30"))
        val result = frozen.expressionFrame(1000)
        val inner = result.results.single { it.getString("property") == "effect.0.amount" }
        assertEquals(result.results.toString(),11.016,inner.getDouble("value"),0.001)
    }

    @Test fun expressionsRespectTrimmedVideoAndBrushMaskDefaults() {
        val video = layer.withBrushMask().let {
            it.copy(node=it.node.with("fillType","media").with("fillVideo","clip").with("inTime","2000").with("speed","2"))
        }
        val scene = Scene(XmlNode("scene",children=listOf(video.node)))
            .attachExpression(json("id" to video.id.toString(),"property" to "timeRemap","expression" to "value + 0.5"))
            .attachExpression(json("id" to video.id.toString(),"property" to "masks.brush.invert","expression" to "time > 0.25"))
        val frame = scene.expressionFrame(500)
        val result = frame.document.layer(video.id)!!
        assertEquals(frame.results.toString(),3500.0,result.videoTiming.mediaMs(500.0 - result.startTime),0.1)
        assertTrue(frame.results.toString(),result.brushMaskInverted)
        assertFalse(video.brushMaskInverted)
    }

    @Test fun expressionsHandleCyclesAndKeepOriginalValues() {
        val a = layer.withId(1).withLabel("A").withRotation(30f)
        val b = layer.withId(2).withLabel("B")
        fun linked(l: Layer, target: String) = l.withExpression("transform.rotation", XmlNode("expression",
            mapOf("property" to "transform.rotation","source" to "thisComp.layer('$target').rotation + 10")))
        val scene = Scene(XmlNode("scene",children=listOf(linked(a,"B").node,linked(b,"A").node)))
        val frame = scene.expressionFrame(200)
        assertEquals(2,frame.results.count { it.has("error") })
        assertEquals(30f,frame.document.layer(1)!!.rotation,0f)
    }

    @Test fun openverseUsesJsonForRegistrationAndFormForTokenAndRequiresVerification() {
        val email = "user+edit@example.org"
        val (reg,body) = ovAuthBody("auth_tokens/register/",mapOf("email" to email,"name" to "Editor"))
        assertEquals("application/json",reg)
        assertEquals(email,JSONObject(body.decodeToString()).getString("email"))
        val (token,form) = ovAuthBody("auth_tokens/token/",mapOf("grant_type" to "client_credentials","client_secret" to "test+&="))
        assertEquals("application/x-www-form-urlencoded",token)
        assertEquals("grant_type=client_credentials&client_secret=test%2B%26%3D",form.decodeToString())
        val info = json("rate_limit_model" to "enhanced")
        assertEquals("unverified",ovAccount("scope",info).state)
        assertEquals("unverified",ovAccount("scope",info.put("verified",false)).state)
        assertEquals(OvAccount("ready","scope","enhanced"),ovAccount("scope",info.put("verified",true)))
    }

    @Test fun openverseKeepsBearerAndLocalCredentialsPrivate() {
        assertTrue(ovApi(java.net.URL("https://api.openverse.org/v1/images/")))
        for (url in listOf("http://api.openverse.org/v1/images/", "https://api.openverse.org.example.com/v1/",
                "https://api.openverse.org:8080/v1/", "https://api.openverse.org@evil.example/v1/",
                "https://cdn.freesound.org/previews/x","https://api.openverse.org/admin/")) {
            assertFalse(url,ovApi(java.net.URL(url)))
        }
        val status = OvAccount("ready","private-local-scope","standard", 19,"10000/day").publicInfo()
        assertTrue(status.getBoolean("verified"))
        assertFalse(status.toString().contains("private-local-scope"))
        assertFalse(OvAccount("unverified").publicInfo().getBoolean("verified"))
    }

    @Test fun openverseHonorsRetryAfterAndReusesOnlyMatchingPagesAcrossSessions() {
        assertEquals(42000L, retryDelayMs("42", ""))
        assertEquals(82199000L, retryDelayMs(null, "Expected available in 82199 seconds."))
        val dir = java.nio.file.Files.createTempDirectory("ov-cache").toFile()
        try {
            val one = Openverse.query(false, json("category" to "SVG"))
            val two = Openverse.query(false, json("category" to "Vector", "page" to 2))
            val cache = OvSearchCache(dir)
            cache.save(one, JSONObject("""{"results":[],"page_count":1}"""))
            cache.pause(123456L)
            val again = OvSearchCache(dir)
            val now = System.currentTimeMillis()
            assertEquals(123456L, again.blockedUntil())
            assertNotNull(again.find(one, now))
            assertNull(again.find(two, now))
            assertNull(again.find(one, now + 90000000L))
            assertNotNull(again.find(one, now + 90000000L, stale = true))
            assertNull(again.find(one, now + 700000000L, stale = true))
        } finally { dir.deleteRecursively() }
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
