package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import android.net.Uri
import android.util.Base64
import app.absentmotion.export.ExportKind
import app.absentmotion.export.Exporter
import app.absentmotion.export.ExportName
import app.absentmotion.export.defaultSettings
import app.absentmotion.library.*
import app.absentmotion.export.MediaStoreExport
import app.absentmotion.ui.editor.importModel
import app.absentmotion.ui.editor.panels.readPalette
import java.io.File
import kotlinx.coroutines.*

internal suspend fun Commands.libraryImport(kind: String, uri: Uri, file: File, options: JSONObject): JSONObject {
    return when (kind) {
        "qr" -> disk { qrLinks(file) }
        "model" -> {
            val state = editor()
            val (notice, count) = importModel(app,state,listOf(uri))
            check(count > 0) { notice ?: "Model import failed" }
            json("id" to state.selectedId?.toString(), "triangles" to count,"note" to notice)
        }
        "palette" -> {
            val colors = checkNotNull(disk { readPalette(app,uri) }) { "Cannot read palette" }
            json("id" to PaletteLibrary.at(app.filesDir).create(options.optString("name",file.nameWithoutExtension),colors).id)
        }
        "preset" -> disk {
            if (Backup.isBackup(file)) json("added" to Backup.restorePresets(app.store,app.filesDir,file))
            else json("id" to addPresetBundle(app,file))
        }
        "backup" -> {
            atHome()
            require(options.optBoolean("restore") && !app.hub.hasOpenProjects) { "Close projects and set options.restore=true" }
            val ext = app.getExternalFilesDir(null)
            val result = disk {
                require(Backup.isBackup(file))
                file.inputStream().use { Backup.restore(app.store,app.filesDir,it,MediaAccess.forPhone(app.filesDir,ext),ext?.resolve("ai")) }
            }
            app.projectsChanged++
            json("added" to result.added, "renamed" to result.renamed, "skipped" to result.skipped, "rejected" to result.rejected)
        }
        else -> error("Invalid asset kind")
    }
}

internal fun Commands.libraryActions() {
    action("preset.applyMany","id from preset.list and layerIds string array. Apply in one edit.") { a ->
        val s = editor()
        val preset = disk { PresetStore(app).list().single { it.id == a.getString("id") } }
        val array = a.getJSONArray("layerIds")
        val targets = List(array.length()) { array.getString(it).toLong() }.toSet()
        require(targets.isNotEmpty() && targets.all { s.scene.layer(it)?.locked == false })
        s.edit { it.applyPresetToLayers(targets,preset) }
    }
    for (type in listOf("preset","template","element")) {
        suspend fun sceneFor(id: String): Scene = disk {
            when (type) {
                "preset" -> PresetStore(app).list().single { it.id==id }.scene
                "template" -> app.templates.list().single { it.id==id }.scene
                else -> checkNotNull(app.store.load(app.store.list().single { it.id==id && it.isElement }.id))
            }
        }
        action("$type.preview","Library id, optional atMs. Render without navigating.") { a ->
            val id = a.getString("id")
            val bytes = if (type == "preset") {
                val preset = disk { PresetStore(app).list().single { it.id==id } }
                checkNotNull(presetCardPicture(app,preset,app.engine))
            } else {
                val doc = sceneFor(id)
                val scale = minOf(1f,960f/maxOf(doc.width,doc.height))
                val file = File.createTempFile("ren-library-",".png",app.cacheDir)
                try {
                    check(app.engine.stillPng(doc,a.optInt("atMs",0).coerceIn(0,doc.totalTime),
                        maxOf(1,(doc.width*scale).toInt()),maxOf(1,(doc.height*scale).toInt()),file))
                    disk { file.readBytes() }
                } finally { file.delete() }
            }
            json("id" to id,"png" to Base64.encodeToString(bytes,Base64.NO_WRAP))
        }
        action("$type.export","Library id, optional name. Save portable project bundle.") { a ->
            val doc = sceneFor(a.getString("id"))
            val name = ExportName(a.optString("name",doc.title)).next(ExportKind.Package)
            val writer = Exporter(app,app.engine,MediaStoreExport(app))
            jobs.launch("$type.export") {
                val result = writer.export(ExportKind.Package,doc,defaultSettings(ExportKind.Package,doc),0,name) { progress=it }
                json("where" to result.where,"uris" to result.uris.map { it.toString() })
            }.report()
        }
    }
    action("backup.create","Local backup. Optional presetsOnly=true or includeMedia=false. Restore using ren_import backup and options.restore=true.") { a ->
        atHome()
        require(!app.hub.hasOpenProjects) { "Close projects first" }
        jobs.launch("backup.create") {
            val presets = a.optBoolean("presetsOnly")
            withContext(Dispatchers.IO) {
                val worker = currentCoroutineContext()
                val name = "AbsentMotion-${System.currentTimeMillis()}.${Backup.EXTENSION}"
                val uri = MediaStoreExport(app).save(null,name,"application/octet-stream") { stream ->
                    if (presets) Backup.writePresets(app.filesDir,stream)
                    else Backup.write(app.filesDir, stream, a.optBoolean("includeMedia",true),app.getExternalFilesDir(null)?.resolve("ai")) { n,total ->
                        worker.ensureActive()
                        progress = n.toFloat()/total.coerceAtLeast(1)
                    }
                }
                json("uri" to uri.toString(),"name" to name)
            }
        }.report()
    }
    for (op in listOf("rename","delete","duplicate","inspect")) {
        action("template.$op","id from template.list. Rename requires title.") { a ->
            val entry = disk { app.templates.list().single { it.id == a.getString("id") } }
            val result: Any = when (op) {
                "inspect" -> entry.scene.inspect()
                "duplicate" -> json("id" to app.templates.add(entry.scene,0,app.engine))
                "rename" -> disk { app.templates.rename(entry.id,a.getString("title").trim().also { require(it.length in 1..256) }); true }
                else -> disk { app.templates.delete(entry.id); true }
            }
            if (op != "inspect") app.projectsChanged++
            result
        }
        action("preset.$op","id from preset.list. Rename requires title.") { a ->
            disk {
                val store = PresetStore(app)
                val preset = store.list().single { it.id == a.getString("id") }
                when (op) {
                    "inspect" -> preset.scene.inspect()
                    "duplicate" -> json("id" to store.save(preset.scene))
                    "rename" -> { store.rename(preset.id,a.getString("title").trim().also { require(it.length in 1..256) }); true }
                    else -> store.delete(preset.id)
                }
            }
        }
    }
    action("media.list","Project media with dimensions, names and missing status") {
        val scene = editor().scene
        scene.media.mapIndexed { i,m -> json("index" to i,"name" to m.filename,"type" to m.type,"size" to m.size,
            "width" to m.width,"height" to m.height,"fps" to m.fps, "durationMs" to m.duration,
            "missing" to scene.isMissing(m.uri), "layers" to scene.layers.filter { m.uri in it.node.mediaUris() }.map { it.id.toString() }) }
    }
    action("media.replace","Replace project media references by index and withIndex from media.list. Import the new file first.") {
        val s = editor()
        val source = s.scene.media[it.int("index",s.scene.media.indices)]
        val target = s.scene.media[it.int("withIndex",s.scene.media.indices)]
        require(source.uri != target.uri && source.type == target.type)
        s.edit { scene -> scene.replaceMedia(source.uri,target,dropMarks=true) }
    }
    action("media.relink","Locate and restore missing media using authorized folders") {
        val s = editor()
        val scene = s.scene
        val repaired = disk { MediaRelink.relink(app,scene) }
        check(scene.node === s.scene.node)
        s.edit { repaired }
    }
    fun palette(p: ColourPalette) = json("id" to p.id, "name" to p.name, "locked" to p.locked, "builtIn" to p.builtIn,
        "colors" to p.colors.map { formatColor(it or 0xff000000.toInt()) })
    action("palette.list","Built-in and user palettes") { PaletteLibrary.at(app.filesDir).all.map(::palette) }
    for (op in listOf("create","update","delete")) action("palette.$op","id for existing palette, name and colors array of hex strings") { a ->
        val store = PaletteLibrary.at(app.filesDir)
        val old = if (op == "create") null else checkNotNull(store[a.getString("id")]).also { require(it.open) }
        val colors = a.optJSONArray("colors")?.let { list ->
            require(list.length() in 1..256)
            List(list.length()) { json("c" to list.getString(it)).color("c") and 0xffffff }
        } ?: old?.colors ?: error("Missing colors")
        val name = a.optString("name",old?.name ?: "Palette").take(80)
        when {
            old == null -> palette(store.create(name,colors))
            op == "delete" -> store.remove(old.id)
            else -> palette(old.copy(colors=colors).renamed(name).also { check(store.put(it)) })
        }
    }
}
