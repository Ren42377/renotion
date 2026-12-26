package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import app.absentmotion.library.modelFolder
import app.absentmotion.media.boneProperty
import app.absentmotion.media.copyModelPicture
import app.absentmotion.media.modelFiles
import app.absentmotion.media.parseModel
import android.net.Uri
import java.util.UUID

internal fun Layer.puppetIndex(a: JSONObject): Int {
    val i = a.optInt("index",effects.indexOfFirst { it["id"] == "absent.puppet" })
    require(effects.getOrNull(i)?.get("id") == "absent.puppet") { "Add absent.puppet first" }
    return i
}

internal fun Layer.pinEdit(op: String, a: JSONObject, ms: Int): Layer {
    val i = puppetIndex(a)
    val layer = this
    return withEffect(i) { original ->
        var fx = original
        fun set(name: String, type: String, value: String) {
            fx = fx.withEffectProperty(name,type,value,layer.t,layer.snap)
        }
        fun put(name: String,p: Pt) = set(name,"vec2",formatFloats(floatArrayOf(p.x,p.y)))
        if (op == "add") {
            require(fx.allPuppetPins(t).size < MAX_PINS) { "Max 32 pins" }
            val at = a.pt("at")
            val existing = fx.renderPuppetPins(t,ms)
            val mesh = fx.puppetNumber("density",t,0f,0f,48f) > 0 ||
                fx.puppetNumber("expansion",t,0f,0f,500f) > 0 || existing.any { it.mode != 0 }
            val rest = if (a.has("rest")) a.pt("rest") else if (mesh) puppetMeshSource(existing,fx.puppetFalloff(t),at)
                else PuppetBend(existing,fx.puppetFalloff(t)).source(at)
            fx = fx.withPuppetPin(at,rest)
            val added = fx.puppetPins(t).last()
            put(added.name,at - fx.puppetOffset(added,t,ms))
        }
        if (op == "sway") {
            set("sway","bool",a.optBoolean("enabled",true).toString())
            for ((key,limit) in mapOf("swayAmount" to 500f,"swaySpeed" to 10f,"swayAngle" to 3600f))
                if (a.has(key)) set(key,"float",formatNumber(a.number(key,(if (key=="swayAngle") -limit else 0f)..limit)))
            a.optJSONArray("pins")?.let { pins ->
                val selected = List(pins.length()) { pins.getInt(it) }.toSet()
                set("swayPins","float",if (selected.isEmpty()) "0" else "1")
                for (p in fx.puppetPins(t)) set("swayPin${p.number}","float",if (p.number in selected) "1" else "0")
            }
            return@withEffect fx
        }
        val pin = if (op=="add") fx.puppetPins(t).last() else fx.puppetPins(t).single { it.number == a.getInt("pin") }
        val n = pin.number
        when (op) {
            "remove" -> return@withEffect fx.withoutPuppetPin(n)
            "reset" -> { put(pin.name,pin.rest); set("pinRotation$n","float","0"); set("pinScale$n","float","1") }
            "keyframes" -> {
                val field = when(a.optString("field","at")) {
                    "at" -> pin.name
                    "rotation" -> "pinRotation$n"
                    "scale" -> "pinScale$n"
                    else -> error("field: at, rotation or scale")
                }
                val keys = a.getJSONArray("keys")
                require(keys.length() in 1..5000)
                val point = field == pin.name
                val list = List(keys.length()) { k ->
                    val key = keys.getJSONObject(k)
                    val value = if (point) formatFloats(key.vector("value",2)) else
                        formatNumber(key.number("value",if(field.startsWith("pinScale")) 0.05f..10f else -3600f..3600f))
                    Keyframe(key.number("t",0f..1f),value,key.optString("ease").ifBlank { null })
                }
                require(list.zipWithNext().all { it.second.t>it.first.t })
                if (fx.effectProperty(field)==null) set(field, if (point) "vec2" else "float",list.first().v)
                fx = fx.copy(children=fx.children.map { if (it.name=="property" && it["name"]==field) it.withKeyframes(list) else it })
            }
            else -> {
                if (op=="move" || (op!="add" && a.has("at"))) put(pin.name,a.pt("at"))
                if (a.has("rest")) put(pin.restName,a.pt("rest"))
                if (a.has("rotation")) set("pinRotation$n","float",formatNumber(a.number("rotation",-3600f..3600f)))
                if (a.has("scale")) set("pinScale$n","float",formatNumber(a.number("scale",0.05f..10f)))
                if (a.has("mode")) set("pinMode$n","float",a.int("mode",0..2).toString())
            }
        }
        fx
    }
}

internal fun Commands.rigActions() {
    action("layer.coordinates","id, point [x,y] and to local or scene. Uses current world transform.") { a ->
        val s = editor()
        val matrix = checkNotNull(s.scene.worldMatrix(s.target(a,false).id,s.sampleMs))
        val p = a.pt("point")
        (if (a.optString("to","scene")=="local") matrix.inverseMap(p) else matrix.map(p)).xy()
    }
    for (op in listOf("list","get","add","remove","reset","move","update","keyframes","sway")) {
        action("puppet.$op","Layer id, optional effect index. pin number, at/rest [local x,y], mode 0..2, rotation degrees, scale. keyframes: field at/rotation/scale and keys [{t,value,ease?}]. sway: enabled, pins, swayAmount, swaySpeed.") { a ->
            val s = editor()
            if (op !in setOf("get","list")) change(a) { it.pinEdit(op,a,s.sampleMs) }
            val l = s.target(a,false)
            val fx = l.effects[l.puppetIndex(a)]
            fx.puppetPins(l.t).filter { op != "get" || it.number == a.getInt("pin") }.map { p ->
                json("pin" to p.number,"at" to p.at.xy(),"rest" to p.rest.xy(),"mode" to p.mode,
                    "rotation" to p.rotation,"scale" to p.scale,"rendered" to (p.at + fx.puppetOffset(p,l.t,s.sampleMs)).xy(),
                    "keys" to fx.effectProperty(p.name)?.keyframes?.map { json("t" to it.t,"raw" to it.v,"ease" to it.e) })
            }
        }
    }
    action("camera.moves","List camera motion IDs") { CameraMove.entries.map { it.id } }
    action("camera.move","id, move, durationMs 500..10000, optional fromMs") { a ->
        val s = editor()
        val l = s.target(a)
        require(l.kind == "camera" && !l.timingLocked)
        val move = CameraMove.entries.single { it.id == a.getString("move") }
        s.edit { it.withCameraMove(l.id,move,a.optInt("fromMs",s.sampleMs),a.int("durationMs",CAMERA_MOVE_MIN_MS..CAMERA_MOVE_MAX_MS)) }
    }
    action("camera.depth","Optional enabled and pieces boolean. With layer id, mix toggles depth mixing.") { a ->
        val s = editor()
        val id = if (a.has("mix")) s.target(a).id else null
        s.edit { doc ->
            var updated = doc
            if (a.has("enabled")) updated = updated.withDepthOrder(a.getBoolean("enabled"))
            if (a.has("pieces")) updated = updated.withPieceOrder(a.getBoolean("pieces"))
            if (id != null) updated = updated.withMixing(id,a.getBoolean("mix"))
            updated
        }
        json("enabled" to s.scene.depthOrder,"pieces" to s.scene.pieceOrder)
    }
    action("camera.update","id. type perspective/orthographic, fov, zoom, focus, distance, depth, blur, fog, near, far, fogColor") { a ->
        val doc = editor().scene
        change(a) { l ->
            require(l.kind == "camera")
            var out = l
            if (a.has("type")) out = out.copy(node=out.node.with("type",a.getString("type").also { require(it in listOf("perspective","orthographic")) }))
            if (a.has("fov")) out = out.withCameraFov(a.number("fov",CAMERA_FOV_MIN..CAMERA_FOV_MAX))
            if (a.has("zoom")) out = out.withCameraFov(cameraFovOf(a.number("zoom",0.01f..1e7f),maxOf(doc.width,doc.height)))
            for ((flag,name) in mapOf("focus" to "focus-blur","fog" to "fog")) if (a.has(flag)) {
                val node = out.node.child(name) ?: XmlNode(name)
                out = out.copy(node=out.node.withChild(name,node.with("enabled",a.getBoolean(flag).toString())))
            }
            for ((key,path) in mapOf("distance" to "focus-blur/distance","depth" to "focus-blur/depth-of-field",
                    "blur" to "focus-blur/strength","near" to "fog/near-z","far" to "fog/far-z","fogColor" to "fog/color"))
                if (a.has(key)) out = out.withValue(PropRef(PropRef.Kind.Child,path),if (key=="fogColor") formatColor(a.color(key)) else formatNumber(a.number(key)))
            out
        }
    }
    for (kind in listOf("light","model")) action("$kind.update",if(kind=="light") "id, type ambient/point/directional, color, intensity, falloff"
        else "id, size, lightAngle, ambient, intensity, spin") { a ->
        change(a) { l ->
            require(l.kind == kind)
            var out = l
            if (kind == "light") {
                if (a.has("type")) out = out.copy(node=l.node.with("type",a.getString("type").also { require(it in setOf("ambient","point","directional")) }))
                if (a.has("color")) out = out.withProp("color","color",formatColor(a.color("color")))
            }
            val keys = if (kind=="light") listOf("intensity","falloff") else listOf("size","lightAngle","ambient","intensity","spin")
            for (p in keys) if (a.has(p)) out = out.withProp(p,"float",formatNumber(a.number(p)))
            out
        }
    }
    action("model.inspect","Model id. Read bones, pose, materials, faces and textures.") { a ->
        val l = editor().target(a,false)
        require(l.kind == "model")
        val src = checkNotNull(l.node["src"])
        disk {
            val (bytes,open) = modelFiles(app.contentResolver,src)
            val mesh = parseModel(src.substringAfterLast('/'),bytes,open,skin=true)
            json("triangles" to mesh.triangleCount,
                "bones" to mesh.skin?.bones.orEmpty().map { b -> json("node" to b.node,"name" to b.name,"parent" to b.parent,
                    "angles" to List(3) { l.propText(boneProperty(b.node,it))?.toFloatOrNull() ?: 0f }) },
                "materials" to mesh.materials.map { m -> json("index" to m.index,"name" to m.name,"tint" to formatColor(l.materialTint(m.index)),
                    "picture" to (l.material(m.index)?.get("picture") ?: m.picture),"found" to m.found) })
        }
    }
    action("model.material","Model id, index and optional color, mediaIndex of texture or null to clear") { a ->
        val s = editor()
        val l = s.target(a)
        require(l.kind == "model")
        val index = a.int("index",0..65535)
        val picture = if (!a.isNull("mediaIndex")) {
            val media = s.scene.media[a.int("mediaIndex",s.scene.media.indices)]
            val dir = checkNotNull(modelFolder(checkNotNull(l.node["src"])))
            checkNotNull(disk { copyModelPicture(app.contentResolver,dir,Uri.parse(media.uri),media.filename) })
        } else null
        change(a) { layer ->
            var out = layer
            if (a.has("color")) out = out.withMaterialTint(index,a.color("color"))
            if (a.has("mediaIndex")) out = out.withMaterialPicture(index,picture)
            out
        }
    }
    action("bone.pose","Model id, node, xyz [x,y,z] in degrees. Or reset=true clears pose.") { a ->
        change(a) { l ->
            require(l.kind == "model")
            if (a.optBoolean("reset")) l.withoutPose() else {
                val angles = a.vector("xyz",3)
                (0..2).fold(l) { layer,i -> layer.withProp(boneProperty(a.int("node",0..1000000),i),"float",formatNumber(angles[i])) }
            }
        }
    }
    action("bone.dynamics","Model id, mode runtime/off/bake, stiffness 5..300, damping 1..40, delayMs 0..500. Bake requires node, axis 0..2.") { a ->
        change(a) { l ->
            require(l.kind == "model")
            val opt = BoneDynamicsSettings(a.optDouble("stiffness",80.0).toFloat().coerceIn(5f,300f),a.optDouble("damping",8.0).toFloat().coerceIn(1f,40f),a.optInt("delayMs",80).coerceIn(0,500))
            when(a.getString("mode")) {
                "off" -> l.withoutLiveBoneDynamics()
                "runtime" -> l.withLiveBoneDynamics(opt)
                "bake" -> checkNotNull(l.withBoneDynamics(PropRef.shape(boneProperty(a.int("node",0..1000000),a.int("axis",0..2))),opt)) { "Requires two bone keys" }
                else -> error("Invalid dynamics mode")
            }
        }
    }
    action("sprite.list","id. States, triggers, frames and overrides") { a ->
        val s = editor()
        val l = s.target(a,false)
        json("triggers" to SpriteTrigger.entries.map { it.xml },"override" to l.spriteOverrideAt(s.sampleMs.toDouble()),
            "states" to l.spriteStates.mapIndexed { i,st -> json("index" to i,"id" to st.id,"name" to st.name,"loop" to st.loop,
                "fps" to st.fps,"flipX" to st.flipX,"trigger" to st.trigger.xml,
                "frames" to st.frames.map { f -> json("mediaIndex" to s.scene.media.indexOfFirst { it.uri == f.uri },"crop" to f.crop?.toAttr()) }) })
    }
    action("sprite.state","Layer id with spritecontroller. Omit index to add. name, fps, loop, flipX, trigger, mediaIndices or sheet media index with rows, cols. remove=true deletes index.") { a ->
        val doc = editor().scene
        change(a) { l ->
            require(l.spriteEffectIndex >= 0)
            val states = l.spriteStates.toMutableList()
            val i = if (a.has("index")) a.int("index",states.indices) else states.size
            if (a.optBoolean("remove")) { require(i in states.indices); return@change l.withoutSpriteState(i) }
            val st = states.getOrNull(i) ?: SpriteState(UUID.randomUUID().toString(),"State ${i+1}")
            val frames = when {
                a.has("sheet") -> {
                    val cols = a.int("cols",1..128)
                    val rows = a.int("rows",1..128)
                    require(cols*rows <= 4096)
                    sheetFrames(doc.media[a.int("sheet",doc.media.indices)].uri,cols,rows,List(cols*rows) { it%cols to it/cols })
                }
                a.has("mediaIndices") -> a.getJSONArray("mediaIndices").let { arr -> List(arr.length()) { SpriteFrame(doc.media[arr.getInt(it)].uri) } }
                else -> st.frames
            }
            val item = st.copy(name=a.optString("name",st.name),fps=if(a.has("fps")) a.number("fps",0.25f..120f) else st.fps,
                trigger=SpriteTrigger.entries.single { it.xml == a.optString("trigger",st.trigger.xml) },
                loop=a.optBoolean("loop",st.loop),flipX=a.optBoolean("flipX",st.flipX),frames=frames)
            if (i == states.size) states.add(item) else states[i] = item
            l.withSpriteStates(states)
        }
    }
    action("sprite.override","id, state number (0 auto, 1-based otherwise)") { a -> change(a) { it.withSpriteOverride(a.int("state",0..it.spriteStates.size)) } }
    action("sprite.steer","id, points [{frame,x,y}] in project coordinates, optional tolerance") { a ->
        val doc = editor().scene
        val arr = a.getJSONArray("points")
        require(arr.length() in 2..10000)
        val path = List(arr.length()) { i -> arr.getJSONObject(i).let { SteerPoint(it.int("frame",0..doc.lastFrame),it.number("x"),it.number("y")) } }
        require(path.zipWithNext().all { it.first.frame < it.second.frame })
        change(a) { it.withSteeredPath(path,doc,a.optDouble("tolerance",0.5).toFloat()) }
    }
    action("physics.colliders","Optional atMs. Current collision geometry") { a ->
        val s = editor()
        s.scene.colliders(a.optInt("atMs",s.sampleMs),Long.MIN_VALUE).map { it.toList() }
    }
}
