package app.absentmotion.mcp

import androidx.lifecycle.Lifecycle
import app.absentmotion.BuildConfig
import app.absentmotion.MainActivity
import app.absentmotion.editor.EditorState
import app.absentmotion.model.expressionTracks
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

// Command discovery is independent of Android lifecycle and renderer setup.
internal class Commands(workspace: () -> Workspace) {
    constructor(app: Workspace) : this({ app })
    val app by lazy(workspace)
    internal val names: Set<String> get() = handlers.keys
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
    val uploads by lazy { Uploads(app) }
    val downloads = Downloads(this)
    val jobs = WorkQueue(this)
    val exports = RemoteExport(this)
    fun atHome() = check(app.canControlHome) { "Home required. Check status first." }
    fun editor(paused: Boolean = true): EditorState {
        val s = checkNotNull(app.editor) { "Open a project first" }
        check(app.mcpScreen == "editor" && !s.lookOnly && !s.addingMedia && !s.gestureOpen && s.typing == null) {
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
        projectActions()
        editorActions()
        styleActions()
        effectActions()
        fileActions()
        downloads.register(this)
        jobs.register(this)
        exports.register()
        advancedActions()
        action("capabilities.audit","Compare registered actions with feature groups and device catalogs, optional query") { a ->
            app.refreshPlugins()
            app.engine.awaitEffects()
            coverageReport(descriptions.keys,app.engine.effects.value,a.optString("query"))
        }
        action("capabilities.list", "Features and callable operations. Optional query.") { a ->
            val match = a.optString("query")
            json("protocol" to 2, "independent" to true, "autoSync" to true,
                "actions" to descriptions.keys.filter { it.contains(match, true) }.groupBy { it.substringBefore('.') },
                "manual" to manualFeatures,
                "conditional" to listOf("model availability", "media access", "device codecs", "network", "layer type"))
        }
        action("action.describe", "name of action, optional layer id for available properties") { a ->
            val name = a.getString("name")
            json("name" to name, "arguments" to descriptions.getValue(name),
                "guards" to listOf("projectId","revision","catalogRevision"),
                "units" to "string IDs, milliseconds, project pixels, normalized layer key time 0..1, #AARRGGBB",
                "properties" to if (a.has("id")) editor().target(a, false).expressionTracks().map {
                    json("name" to it.path, "type" to it.kind) } else null)
        }
    }

    internal suspend fun invokeRegistered(name: String,a: JSONObject): Any? =
        handlers.getValue(name)(a)

    fun clear() {
        jobs.clear()
        exports.clear()
        uploads.clear()
        downloads.clear()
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
            "foreground" to app.visible, "homeReady" to app.canControlHome,
            "home" to null, "export" to exports.status(),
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
        if (jobs.busy && action !in setOf("job.list","job.status","job.cancel","workspace.status","workspace.conflicts",
                "ai.status","ai.cancel","export.status","export.cancel","action.describe","capabilities.list"))
            error("job_running: use job.status")
        app.enterCommand()
        val result = try { handler(args) } finally { app.leaveCommand() }
        if (action.startsWith("upload.") || action.startsWith("download.") || action == "preview" || action in setOf("openverse.preview","template.preview","preset.preview","element.preview")) return result as JSONObject
        return json("result" to (if (result is Unit) true else result), "state" to status())
    }
}
