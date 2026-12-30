package app.absentmotion.mcp

import app.absentmotion.ai.srtText
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import app.absentmotion.library.Importer
import app.absentmotion.editor.EditorState
import app.absentmotion.brushes.BrushLibrary
import app.absentmotion.effects.readAddedEffects
import app.absentmotion.fonts.FontLibrary
import app.absentmotion.tools.custom.*
import app.absentmotion.ui.editor.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal class Uploads(private val app: Workspace) {
    private data class Item(val id: String, val file: File, val size: Long, val kind: String,
        val project: EditorState?)
    private var current: Item? = null
    fun status() = json("transferId" to current?.id,"direction" to "upload","name" to current?.file?.name,"kind" to current?.kind,"offset" to current?.file?.length(),"size" to current?.size)
    fun clear() {
        current?.file?.parentFile?.deleteRecursively()
        current = null
    }

    suspend fun begin(a: JSONObject): JSONObject {
        val name = a.getString("name")
        val size = a.getLong("size")
        val kind = a.getString("kind")
        require(kind in setOf("project", "media", "font", "brush", "srt", "model", "palette", "backup", "preset", "qr"))
        if (kind == "srt") require(size in 1..8388608L && name.endsWith(".srt", true))
        require(name.length in 1..240 && name == File(name).name && !name.startsWith(".") && name.none { it.isISOControl() })
        val id = UUID.randomUUID().toString()
        val root = File(checkNotNull(app.getExternalFilesDir(null)), "mcp/${app.slot}")
        check(current == null) { "Another upload is pending" }
        val item = Item(id, File(File(root, id), name), size, kind, app.editor)
        current = item
        try {
            disk {
                root.listFiles()?.filter { it.isDirectory && it.name != id }?.forEach { it.deleteRecursively() }
                check(item.file.parentFile!!.mkdirs())
                require(size in 1..(root.usableSpace / 2)) { "Insufficient space" }
                check(item.file.createNewFile())
            }
        } catch (e: Exception) {
            if (current === item) clear()
            throw e
        }
        return json("id" to id)
    }

    private fun item(a: JSONObject) = checkNotNull(current?.takeIf { it.id == a.getString("id") }) { "Unknown upload" }
    fun abort(a: JSONObject): JSONObject {
        item(a)
        clear()
        return json("aborted" to true)
    }
    suspend fun chunk(a: JSONObject): JSONObject {
        val item = item(a)
        return disk {
            val bytes = Base64.decode(a.getString("data"), Base64.NO_WRAP)
            val offset = item.file.length()
            require(offset == a.getLong("offset") && bytes.isNotEmpty() && offset + bytes.size <= item.size)
            item.file.appendBytes(bytes)
            json("offset" to (offset + bytes.size))
        }
    }
    suspend fun finish(a: JSONObject, commands: Commands): JSONObject {
        val item = item(a)
        val file = item.file
        try {
            check(file.length() == item.size)
            if (a.has("sha256")) {
                val expected=a.getString("sha256")
                check(disk { file.inputStream().use { it.contentDigest().second } } == expected) { "Upload checksum mismatch" }
            }
            check(item.project === app.editor) { "Workspace changed during upload" }
            val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
            return when (item.kind) {
                "srt" -> {
                    val state = commands.editor()
                    val text = disk { srtText(file.readBytes()) }
                    check(commands.editor() === state)
                    state.importSubtitles(text, a.optJSONObject("options") ?: JSONObject())
                }
                "media" -> {
                    commands.addMedia(uri)
                }
                "project" -> {
                    commands.atHome()
                    val result = disk {
                        Importer.forApp(app.applicationContext, app.store).import { file.inputStream() }
                    }.also { app.projectsChanged++ }
                    check(result.isNotEmpty()) { "Project import failed" }
                    json("projects" to result.map { json("id" to it.id, "title" to it.title, "warnings" to it.sections.size, "bundledEffects" to it.bundledEffects.size) })
                }
                "font" -> FontLibrary(app).importAll(uri).let { result ->
                    require(result.fonts.isNotEmpty()) { "No valid fonts" }
                    json("font" to result.fonts.first().xml,"fonts" to result.fonts.map { it.xml },"failed" to result.failures.size)
                }
                "brush" -> {
                    val result = BrushLibrary(app).import(uri)
                    json("brushes" to result.brushes.map { it.id }, "failed" to result.failures.map { it.first })
                }
                "model","palette","backup","preset","qr" -> commands.libraryImport(item.kind, uri, file, a.optJSONObject("options") ?: JSONObject())
                else -> error("Invalid file kind")
            }
        } finally {
            if (current === item) clear()
        }
    }
}

private suspend fun Commands.addMedia(uri: Uri): JSONObject {
    val s = editor()
    val before = s.scene.layers.mapTo(hashSetOf()) { it.id }
    s.addingMedia = true
    try { s.addPicked(app, uri, alwaysCopy = true) } finally { s.addingMedia = false }
    val added = s.scene.layers.filterNot { it.id in before }
    check(added.isNotEmpty()) { "Media could not be imported" }
    return json("added" to added.map { it.id.toString() })
}

private fun collection(kind: String): Uri = when (kind) {
    "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    else -> error("Choose video, image or audio")
}

internal fun Commands.fileActions() {
    action("upload.begin", "Use ren_import to start a transfer") {
        when (it.getString("kind")) {
            "media", "srt" -> editor()
            "project" -> atHome()
        }
        uploads.begin(it)
    }
    action("upload.chunk", "Internal to ren_import") { uploads.chunk(it) }
    action("upload.abort", "Cancel unfinished transfer by id") { uploads.abort(it) }
    action("upload.finish", "Internal to ren_import") { uploads.finish(it, this) }
    action("gallery.list", "Authorized Android gallery. kind video, image or audio. Optional query, offset and limit") { a ->
        val uri = collection(a.getString("kind"))
        val limit = a.optInt("limit", 50).coerceIn(1, 200)
        val q = a.optString("query")
        disk {
            val fields = arrayOf("_id", "_display_name", "mime_type", "_size")
            val result = mutableListOf<JSONObject>()
            app.contentResolver.query(uri, fields, null, null, "date_added DESC")?.use { cursor ->
                var skip = a.optInt("offset", 0)
                while (result.size < limit && cursor.moveToNext()) {
                    val name = cursor.getString(1).orEmpty()
                    if (!name.contains(q, true) || skip-- > 0) continue
                    result += json("id" to cursor.getLong(0).toString(), "name" to name, "mime" to cursor.getString(2), "bytes" to cursor.getLong(3))
                }
            }
            result
        }
    }
    action("gallery.add", "kind and id from gallery.list, copy into current project") { a ->
        addMedia(ContentUris.withAppendedId(collection(a.getString("kind")), a.id().also { require(it > 0) }))
    }
    action("font.list", "Available imported fonts and optional device fonts with device=true") { a ->
        disk {
            val lib = FontLibrary(app)
            (lib.importedFonts() + if (a.optBoolean("device")) lib.deviceFonts() else emptyList()).map { it.xml }
        }
    }
    action("brush.list", "Installed custom brushes") { disk { BrushLibrary(app).installed().map { json("id" to it.id, "name" to it.name) } } }
    val tools by lazy { ToolStore(app) }
    suspend fun installed(a: JSONObject) = disk { tools.list().single { it.key == a.getString("key") } }
    action("tool.list", "Installed custom tools, versions, permissions and buttons") {
        disk { tools.list().map { t ->
            val m = t.manifest
            json("key" to t.key, "name" to m.name, "description" to m.description, "version" to m.version,
                "enabled" to t.enabled, "usable" to t.usable, "panel" to m.panel,
                "permissions" to m.perms.map { it.id }, "where" to m.where,
                "buttons" to m.buttons.map { json("id" to it.id, "label" to it.label, "kinds" to it.kinds) })
        } }
    }
    action("tool.describe", "key. Inspect live tool inputs and settings") { a ->
        val tool = installed(a)
        fun describe(p: ToolInput) = json("id" to p.id, "type" to p.type, "label" to p.label,
            "options" to p.options, "default" to p.default, "min" to p.min, "max" to p.max, "step" to p.step)
        json("inputs" to tool.manifest.inputs.map(::describe), "settings" to tool.manifest.settings.map(::describe),
            "values" to disk { ToolSettings.values(app, tool) })
    }
    action("tool.button", "key, buttonId. Invoke installed tool on selected layer") { a ->
        val t = installed(a)
        require(t.usable)
        val s = editor()
        val kind = checkNotNull(s.selected).publicKind()
        val button = t.manifest.buttons.first { it.id == a.getString("buttonId") && (it.kinds.isEmpty() || kind in it.kinds) }
        require(t.manifest.perms.none { it.id in setOf("theme", "clipboard", "haptics") }) { "manual_tool_required" }
        val event = toolEvent(s, app, t)
        when (val end = runToolEvent(app, t, "onButton", JSONArray().put(button.id).put(event), s.toolProject(app))) {
            is EventEnd.Failed -> error(end.message)
            EventEnd.Done -> json("message" to ToolEffects.takeToast(t.key))
        }
    }
}
