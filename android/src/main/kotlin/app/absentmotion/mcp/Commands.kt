package app.absentmotion.mcp

import androidx.lifecycle.Lifecycle
import app.absentmotion.BuildConfig
import app.absentmotion.MainActivity
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.MultiSelect
import app.absentmotion.tools.custom.ToolsChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

internal fun json(vararg fields: Pair<String, Any?>) = JSONObject().apply {
    for ((name, value) in fields) put(name, JSONObject.wrap(value))
}

internal fun JSONObject.number(key: String, range: ClosedFloatingPointRange<Float> = -1000000f..1000000f): Float =
    getDouble(key).toFloat().also { require(it in range) { "Invalid $key" } }

internal fun JSONObject.int(key: String, range: IntRange): Int =
    getInt(key).also { require(it in range && it.toDouble() == getDouble(key)) { "Invalid $key" } }

internal fun JSONObject.id(key: String = "id"): Long = getString(key).toLong()
internal fun JSONObject.keysList() = keys().asSequence().toList()
internal suspend fun <T> disk(block: () -> T) = withContext(Dispatchers.IO) { block() }

internal class Commands(val app: Workspace) {
    private val descriptions = linkedMapOf<String, String>()
    private val handlers = mutableMapOf<String, suspend (JSONObject) -> Any?>()
    private val session = UUID.randomUUID().toString()
    private var counter = 0L
    private var root: Any? = null
    private var focus = emptyList<Long>()
    private var selected: Long? = null
    private var selectionVersion = 0L
    private var frame: Int? = null
    private var catalog: Any? = null
    private var catalogCounter = 0L
    var export: ((String, JSONObject) -> JSONObject)? = null
    var home: ((JSONObject) -> JSONObject)? = null
    val uploads = Uploads(app)
    val screen = Screen(this)
    val visible get() = app.visible

    fun foreground() = check(visible) { "needs_foreground" }
    fun atHome() = check(app.canControlHome) { "Home required. Check status first." }
    fun editor(paused: Boolean = true): EditorState {
        val s = checkNotNull(app.editor) { "Open a project first" }
        check(!(app.live && app.activity?.touching == true) && app.mcpScreen == "editor" && !s.lookOnly && !s.addingMedia && !s.gestureOpen && s.typing == null) {
            "Editor busy. Finish the active edit or close the overlay first."
        }
        if (paused) check(!s.playing && s.countInRemaining == 0) { "Pause playback first" }
        return s
    }

    fun action(name: String, help: String, run: suspend (JSONObject) -> Any?) {
        check(handlers.put(name, run) == null)
        descriptions[name] = help
    }

    init {
        openverseActions()
        expressionActions()
        workspaceActions()
        subtitleActions()
        elementActions()
        screenActions()
        projectActions()
        editorActions()
        styleActions()
        effectActions()
        fileActions()
        action("home.navigate", "Home only. page 0 projects, 1 templates, 2 tools, 3 community. tab 0 projects, 1 elements, 2 presets. settings boolean.") {
            atHome()
            checkNotNull(home) { "Home not ready" }(it)
        }
        action("export.open", "Open the visible export screen for the current scene or group") {
            foreground()
            editor().exportOpen = true
        }
        for ((key, help) in mapOf(
            "status" to "Progress, prompts, settings and output",
            "options" to "Available formats and codecs",
            "configure" to "Optional kind, name, shortSide, fps, codec, container, transparent, bitrate, quality, image, audioFormat, motionBlur",
            "start" to "Start from the visible screen after configuring. User resolves any prompts.",
            "cancel" to "Cancel running export",
            "save" to "Save a staged result",
            "close" to "Close an idle or finished screen"
        )) action("export.$key", help) {
            if (key !in setOf("status", "options", "cancel")) foreground()
            checkNotNull(export) { "Export screen not ready" }(key, it)
        }
    }

    fun clear() {
        screen.clear()
        uploads.clear()
        root = null
        catalog = null
    }

    private fun revisions(): Pair<String, String> {
        val s = app.editor
        val node = s?.project?.node
        val path = s?.groupPath.orEmpty()
        if (root !== node || focus != path || s?.selectedId != selected || (s?.layerSelection?.revision ?: 0L) != selectionVersion || frame != s?.frame) {
            selected = s?.selectedId
            selectionVersion = (s?.layerSelection?.revision ?: 0L)
            frame = s?.frame
            root = node
            focus = path
            counter++
        }
        val effects = app.catalog
        if (catalog !== effects) {
            catalog = effects
            catalogCounter++
        }
        return "$session/$counter" to "$session/$catalogCounter/" + ToolsChanged.revision
    }

    private fun status(): JSONObject {
        val (revision, catalogRevision) = revisions()
        val s = app.editor
        return json(
            "version" to BuildConfig.VERSION_NAME, "screen" to app.mcpScreen,
            "foreground" to visible, "homeReady" to app.canControlHome,
            "home" to if (app.live) home?.invoke(JSONObject()) else null, "export" to if (app.live) export?.invoke("status", JSONObject()) else null,
            "projectId" to s?.projectId, "revision" to revision, "catalogRevision" to catalogRevision,
            "scene" to s?.let {
                json("title" to it.scene.title, "width" to it.scene.width, "height" to it.scene.height,
                    "fps" to it.scene.fps, "durationMs" to it.scene.totalTime, "layers" to it.scene.layers.size,
                    "groups" to it.groupPath.map(Long::toString), "frame" to it.frame, "timeMs" to it.timeMs,
                    "selectedId" to it.selectedId?.toString(), "selection" to it.layerSelection.ids.map(Long::toString),
                    "playing" to it.playing, "panel" to it.panel.name, "undo" to it.canUndo, "redo" to it.canRedo,
                    "missingMedia" to it.missingMedia.size, "saveFailed" to it.saver.failing,
                    "busy" to (app.reason() != null))
            }).apply {
            val meta = app.info()
            for (key in meta.keysList()) put(key, meta.get(key))
        }
    }

    suspend fun call(action: String, args: JSONObject): JSONObject {
        if (action == "status") return status()
        if (action == "list") {
            val q = args.optString("query")
            return json("actions" to descriptions.filter { (k, v) -> k.contains(q, true) || v.contains(q, true) })
        }
        app.checkAvailable(action)
        val (revision, catalogRevision) = revisions()
        if (args.has("projectId")) check(app.editor?.projectId == args.getString("projectId")) { "Project changed" }
        if (args.has("revision")) check(revision == args.getString("revision")) { "Scene changed. Refresh status." }
        if (args.has("catalogRevision")) check(catalogRevision == args.getString("catalogRevision")) { "Catalog changed. Refresh effects and tools." }
        val handler = handlers[action] ?: error("Unknown action. Use ren_actions.")
        if (action == "preview" || action.startsWith("effect.") || action.startsWith("expression.") || action.startsWith("keyframes.") ||
            action == "template.save") app.refreshPlugins()
        if (action.startsWith("openverse.") && action !in setOf("openverse.authStatus", "openverse.credits"))
            OvAuth.requireSession(app)
        val result = handler(args)
        if (action == "export.close") app.live = false
        if (action.startsWith("upload.") || action == "preview" || action == "openverse.preview" || action == "screen") return result as JSONObject
        return json("result" to (if (result is Unit) true else result), "state" to status())
    }
}
