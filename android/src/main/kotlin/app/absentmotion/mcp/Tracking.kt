package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import app.absentmotion.media.VideoProxies
import kotlinx.coroutines.*

private fun Layer.effectIndex(a: JSONObject, type: String): Int {
    val i = a.optInt("index",effects.indexOfFirst { it["id"] == type })
    require(effects.getOrNull(i)?.get("id") == type) { "Add effect $type to the video first" }
    return i
}

internal fun TrackMode.page(a: JSONObject): JSONObject {
    val start = a.optInt("offset",0).coerceAtLeast(0)
    return json("targetId" to apply?.targetId?.toString(), "lostFrame" to lostFrame, "message" to message,
        "count" to motion.size,"points" to points.map { it.xy() },
        "frames" to motion.entries.sortedBy { it.key }.drop(start).take(a.optInt("limit",100).coerceIn(1,1000)).map { (frame,m) ->
            json("frame" to frame,"a" to m.a,"b" to m.b,"tx" to m.tx,"ty" to m.ty)
        })
}

internal fun Commands.trackingActions() {
    var last: TrackMode? = null
    var source: String? = null
    var owner: String? = null
    var path = emptyList<Long>()
    for (op in listOf("run","resume","get")) action("tracking.$op",
        "Video id, points [[x,y]] in source pixels, one for translation or two for rotation/scale. range Forward/Backward/Whole, optional targetId else new null. get: offset and limit.") { a ->
        val s = editor()
        val l = s.target(a,false)
        val uri = checkNotNull(l.mediaFill?.takeIf { it.video }?.uri)
        val media = checkNotNull(s.scene.media(uri))
        val mode = if (op == "run") {
            require(s.sampleMs in l.startTime..l.endTime)
            TrackMode(l.id).apply {
                range = TrackRange.valueOf(a.optString("range","Forward"))
                target = if (a.has("targetId")) a.id("targetId").also { require(s.scene.trackTargets(l).any { layer -> layer.id == it && !layer.locked }) } else null
            }
        } else checkNotNull(last?.takeIf { it.layerId==l.id && s.projectId==owner && source==uri && path==s.groupPath }) { "Start tracking first" }
        if (op=="get") return@action mode.page(a)
        if (op=="resume") require(mode.lostFrame != null && mode.pending.isNotEmpty())
        val points = a.getJSONArray("points")
        require(points.length() in 1..2 && (op=="run" || points.length()==mode.points.size))
        val next = List(points.length()) { j ->
            val p = points.getJSONArray(j)
            Pt(p.getDouble(0).toFloat(),p.getDouble(1).toFloat()).also {
                require(it.x in 0f..media.width.toFloat() && it.y in 0f..media.height.toFloat())
            }
        }
        mode.points.clear()
        mode.points.addAll(next)
        last=mode; source=uri; owner=s.projectId; path=s.groupPath
        jobs.launch("tracking.$op") {
            val task = this
            coroutineScope {
                s.runTracking(app,mode,this,op=="resume")
                while (mode.running) { task.progress=mode.progress; delay(75) }
            }
            check(mode.motion.size > 1 || mode.lostFrame != null) { mode.message.ifBlank { "Tracking failed" } }
            mode.page(a)
        }.report()
    }
    action("face.detect","Video id. Find faces at AI playhead in source pixels.") { a ->
        val s = editor()
        val l = s.target(a,false)
        require(l.canTrack)
        val mode = FaceMode(l.id,0)
        s.lookForFaces(app,mode,s.frame)
        checkNotNull(mode.faces) { mode.message }.mapIndexed { i,f -> json("index" to i,"x" to f.x,"y" to f.y,"size" to f.size) }
    }
    for ((name,fx) in mapOf("face" to FACE_EFFECT,"object" to OBJECT_EFFECT,"stabilizer" to STABILIZER_EFFECT)) {
        action("$name.get","Video id with $fx. Optional index, offset, limit. Read tracking results by presentation time in microseconds.") { a ->
            val s = editor()
            val l = s.target(a,false)
            val node = l.effects[l.effectIndex(a,fx)]
            val offset = a.optInt("offset",0).coerceAtLeast(0)
            val limit = a.optInt("limit",100).coerceIn(1,1000)
            if (fx == STABILIZER_EFFECT) {
                val data = node.stabSource()?.samples.orEmpty()
                json("status" to s.scene.stabState(l,node).name,"count" to data.size,
                    "samples" to data.drop(offset).take(limit).map { listOf(it.first,it.second.toList()) })
            } else {
                val data = node.faceSource()?.samples.orEmpty()
                json("status" to s.scene.faceState(l,node).name,"count" to data.size,
                    "samples" to data.drop(offset).take(limit).map { (t,p) -> listOf(t,p.x,p.y,p.size) })
            }
        }
        val action = if (name=="stabilizer") "stabilizer.analyze" else "$name.track"
        action(action,"Video id, optional effect index of $fx. faceIndex for faces or box [left,top,width,height] in media pixels for objects. Seek AI before tracking.") { a ->
            val s = editor()
            val l = s.target(a)
            val i = l.effectIndex(a,fx)
            val doc = s.scene
            val media = checkNotNull(doc.media(checkNotNull(l.mediaFill?.takeIf { it.video }?.uri)))
            jobs.launch(action) {
                if (fx == STABILIZER_EFFECT) {
                    val shake = checkNotNull(doc.analyzeShake(app,l.id) { progress=it }) { "No usable frames" }
                    checkInput(app).edit { it.withStabSource(l.id,i,shake) }
                    json("samples" to shake.samples.size)
                } else {
                    val mode = FaceMode(l.id,i,fx==OBJECT_EFFECT)
                    val task = this
                    coroutineScope {
                        if (fx == FACE_EFFECT) {
                            s.lookForFaces(app,mode,s.frame)
                            val faces = checkNotNull(mode.faces) { mode.message }
                            val picked = checkNotNull(faces.getOrNull(a.optInt("faceIndex",0))) { "No matching face" }
                            task.checkInput(app).runFaceTracking(app,mode,FacePick(mode.facesPts,picked),this)
                        } else {
                            val (x,y,w,h) = a.vector("box",4)
                            require(x>=0 && y>=0 && w>0 && h>0 && x+w<=media.width && y+h<=media.height)
                            s.runObjectTracking(app,mode,ObjectPick(s.frame,x+w/2,y+h/2,w,h),this)
                        }
                        while (mode.running) { task.progress=mode.progress; delay(75) }
                    }
                    val result = checkNotNull(s.scene.layer(l.id)?.effects?.getOrNull(i)?.faceSource()) { mode.message }
                    check(mode.message.isBlank() || s.scene.node !== doc.node) { mode.message }
                    json("samples" to result.samples.size)
                }
            }.report()
        }
    }
    for (op in listOf("create","remove","status")) action("proxy.$op","Video layer id. Use proxy.status to check queued work.") { a ->
        val uri = checkNotNull(editor().target(a,false).mediaFill?.takeIf { it.video }?.uri)
        disk {
            when (op) {
                "create" -> { require(VideoProxies.makeable(app,uri)); VideoProxies.create(app,uri) }
                "remove" -> VideoProxies.remove(app,uri)
            }
            json("ready" to VideoProxies.has(app,uri),"busy" to VideoProxies.busy(uri),"shortSide" to VideoProxies.shortSide(app))
        }
    }
}
