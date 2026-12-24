package app.absentmotion.mcp

import android.content.ContextWrapper
import androidx.lifecycle.Lifecycle
import app.absentmotion.MainActivity
import app.absentmotion.editor.*
import app.absentmotion.engine.EngineThread
import app.absentmotion.library.*
import app.absentmotion.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

internal class Workspace(initial: MainActivity) : ContextWrapper(initial.applicationContext) {
    var activity: MainActivity? = initial
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var operation: String? = null
    val visible get() = activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
    val ui get() = checkNotNull(activity?.takeIf { visible && live }) { "needs_foreground: request live mode" }
    private val offlineSettings by lazy { AppSettings(applicationContext) }
    val settings get() = activity?.settings ?: offlineSettings
    val store = initial.store
    val templates = TemplateStore(applicationContext)
    val addedEffects get() = ui.addedEffects
    val mcp get() = ui.mcp
    var projectsChanged: Int
        get() = activity?.projectsChanged ?: 0
        set(value) { activity?.projectsChanged = value }
    private var render: EngineThread? = null
    private fun renderer() = render ?: EngineThread(0, applicationContext) { settings.openGl }.also { render = it }
    val engine get() = if (live) ui.engine else renderer()
    val catalog get() = (activity?.engine ?: render)?.effects?.value
    private var mirrored: app.absentmotion.effects.EffectCatalog? = null
    suspend fun refreshPlugins() {
        if (live) return
        val source = activity?.engine?.effects?.value ?: return
        if (source.message != null || source === mirrored) return
        renderer().mirrorPlugins(source)
        mirrored = source
    }
    val ioGate = Mutex()
    private val drafts = ProjectStore(File(filesDir, "mcp-drafts"))
    private val recovery = Recovery(File(filesDir, "mcp-recovery"))
    private var base: Scene? = null
    private var observed: Scene? = null
    private var tracking = SceneMerge()
    private var waiting: Job? = null
    private var failure: String? = null
    private var busy = false
    var live = false
    var ai: EditorState? = null
        private set
    val editor get() = if (live) activity?.editor else ai
    val user get() = activity?.editor
    val canControlHome get() = if (live) ui.canControlHome else ai == null && !busy
    val mcpScreen get() = when {
        live -> activity?.mcpScreen ?: "home"
        busy -> "opening"
        ai != null -> "editor"
        else -> "home"
    }
    private val dirty get() = ai != null && ai?.project != base
    private fun holding() = user?.projectId == ai?.projectId && user != null &&
        (activity?.touching == true || activity?.closingEditor == true || user?.let {
            it.typing != null || it.gestureOpen || it.addingMedia || it.playing || it.exportOpen || it.previewChange != null
        } == true)
    fun reason(): String? = editor?.let {
        when {
            it.typing != null -> "typing"
            it.gestureOpen || (live && activity?.touching == true) -> "gesture"
            it.addingMedia -> "adding_media"
            it.playing -> "playing"
            it.lookOnly -> "read_only"
            else -> null
        }
    }
    private fun describe(s: EditorState?) = s?.let {
        json("projectId" to it.projectId, "project" to it.project.title, "timeMs" to it.timeMs,
            "editing" to (it.gestureOpen || it.typing != null), "unsavedChanges" to (it === ai && dirty))
    }
    fun info() = json("mode" to if (live) "live" else "independent", "backgroundActive" to true,
        "userEditor" to describe(user), "aiEditor" to describe(ai), "sameProject" to (ai != null && user?.projectId == ai?.projectId),
        "busyReason" to reason(), "syncStatus" to when {
            waiting?.isActive == true -> "pending"
            tracking.conflicts.isNotEmpty() -> "conflict"
            failure != null -> "failed"
            dirty -> "modified"
            else -> "synced"
        }, "syncError" to failure, "conflicts" to tracking.conflicts.toList())

    fun userEdit(id: String, next: Scene) {
        if (id == ai?.projectId) observe(next)
    }
    private fun observe(current: Scene) {
        observed?.let { tracking.record(it.node, current.node, false) }
        observed = current
    }
    suspend fun open(id: String) {
        if (live) { ui.open(id); return }
        check(canControlHome)
        busy = true
        try {
            val loaded = ioGate.withLock { withContext(DiskThread.dispatcher) {
                val saved = checkNotNull(store.load(id)) { "Project unavailable" }
                Triple(saved, drafts.load(id), drafts.load("base-$id"))
            } }
            val current = user?.takeIf { it.projectId == id }?.project ?: loaded.first
            val storedBase = loaded.third
            val restored = loaded.second?.takeIf {
                storedBase != null && !it.sameDocument(storedBase) && !it.sameDocument(current)
            }
            base = if (restored != null) storedBase else current
            observed = current
            val original = checkNotNull(base)
            if (restored != null) {
                tracking.record(original.node, restored.node, true)
                tracking.record(original.node, current.node, false)
            }
            withContext(DiskThread.dispatcher) {
                if (restored == null) drafts.sceneFile(id).delete()
                drafts.save("base-$id", original)
            }
            val saver = ProjectSaver(id, drafts, recovery, failed = { failure = it.message })
            val worker = renderer()
            worker.startProblem().await()?.let { error(it) }
            ai = EditorState(id, restored ?: current, store, worker, settings, saver, isolatedEditor = true).also { state ->
                state.documentChanged = { old, next ->
                    user?.takeIf { it.projectId == id }?.let { observe(it.project) }
                    tracking.record(old.node, next.node, true)
                }
            }
            failure = null
        } finally { busy = false }
    }
    suspend fun sync(close: Boolean = false): JSONObject {
        check(!live)
        val state = checkNotNull(ai) { "Open a project first" }
        if (holding()) {
            if (waiting?.isActive != true) waiting = scope.launch {
                while (isActive && holding()) delay(70)
                if (ai === state) runCatching { commit(state, close) }.onFailure { failure = it.message }
            }
            return json("pending" to true)
        }
        return commit(state, close)
    }
    private suspend fun commit(state: EditorState, close: Boolean): JSONObject = ioGate.withLock {
        check(ai === state)
        val id = state.projectId
        val original = checkNotNull(base)
        val saved = withContext(DiskThread.dispatcher) { checkNotNull(store.load(id)) { "Project removed" } }
        while (holding()) delay(50)
        ensureCurrent(state)
        val active = user?.takeIf { it.projectId == id }
        val current = active?.project ?: saved
        observe(current)
        val merged = tracking.merge(original, current, state.project)
        check(tracking.conflicts.isEmpty()) { "Structural conflict. See workspace.conflicts" }
        if (active != null) {
            if (merged != current) active.mergeDocument(merged)
            val flush = active.saver.flush()
            disk { flush.get() }
            check(!active.saver.failing) { "Save failed" }
        } else if (merged != current) withContext(DiskThread.dispatcher) {
            check(store.load(id) == saved) { "Project changed during save" }
            store.snapshot(id)
            store.save(id, merged)
        }
        ensureCurrent(state)
        state.documentChanged = null
        if (merged != state.project) state.rebaseWorkspace(merged)
        state.documentChanged = { old, next ->
            user?.takeIf { it.projectId == id }?.let { observe(it.project) }
            tracking.record(old.node, next.node, true)
        }
        base = merged
        observed = merged
        tracking = SceneMerge()
        failure = null
        state.saver.commit(merged)
        val flush = state.saver.flush()
        disk { flush.get() }
        check(!state.saver.failing) { "Workspace draft save failed" }
        withContext(DiskThread.dispatcher) { drafts.save("base-$id", merged) }
        projectsChanged++
        if (close) discard()
        json("saved" to true, "pending" to false)
    }
    private fun ensureCurrent(state: EditorState) = check(ai === state) { "Workspace closed" }
    suspend fun discard() {
        check(!live)
        val state = ai ?: return
        state.documentChanged = null
        state.saver.cancel()
        val id = state.projectId
        withContext(DiskThread.dispatcher) {
            drafts.sceneFile(id).delete()
            drafts.sceneFile("base-$id").delete()
            recovery.clear(id)
        }
        release()
    }
    private fun release() {
        ai?.documentChanged = null
        ai = null
        base = null
        observed = null
        tracking = SceneMerge()
        failure = null
        render?.close()
        render = null
        mirrored = null
    }
    private var clipboard: Scene? = null
    fun shortcut(s: EditorState, key: app.absentmotion.desk.Shortcut): Boolean = with(s) {
        fun remove() { if (layerSelection.active) deleteChosen() else deleteSelected() }
        when (key.name) {
            "Copy", "Cut" -> {
                val ids = chosenLayers.map { it.id }.toSet()
                require(ids.isNotEmpty())
                clipboard = Scene(scene.node.copy(children = scene.layersToCopy(ids).map { it.node } + scene.media.map { it.node }))
                if (key.name == "Cut") remove()
            }
            "Paste" -> {
                val copy = checkNotNull(clipboard) { "Empty AI clipboard" }
                val layers = scene.pastedCopies(copy.layers, copy.width to copy.height, timeMs)
                edit { host -> layers.fold(host) { acc, l -> acc.add(l, copy.media) } }
            }
            "Delete" -> remove()
            "Undo" -> undo()
            "Redo" -> redo()
            "Duplicate" -> duplicateChosen()
            "PreviousFrame" -> stepTo((frame - 1).coerceAtLeast(0))
            "NextFrame" -> stepTo((frame + 1).coerceAtMost(scene.lastFrame))
            else -> error("needs_live_mode")
        }
        true
    }
    fun changes(): List<String> {
        val old = base?.layers.orEmpty().associate { it.id to it.node }
        val now = ai?.project?.layers.orEmpty().associate { it.id to it.node }
        return (old.keys + now.keys).filter { old[it] != now[it] }.map { it.toString() }
    }
    fun shutdown() {
        clipboard = null
        waiting?.cancel()
        waiting = null
        live = false
        ai?.saver?.flush()
        release()
    }
    fun checkAvailable(action: String) {
        if (waiting?.isActive == true && action !in setOf("workspace.status","workspace.changes","workspace.conflicts"))
            error("sync_pending: check ren_status")
        if (live && !visible) live = false
        if (!live && (action in setOf("screen","home.navigate","settings.set","timeline.play","tool.open","tool.builtin",
                    "project.restore","project.collectMedia") || action.startsWith("plugin.") || action.startsWith("ui.") || action.startsWith("export.")))
            error("needs_live_mode")
    }
}

internal fun Commands.workspaceActions() {
    action("workspace.status", "Independent and screen editors, pending saves and conflicts") { app.info() }
    action("workspace.mode", "mode independent or live. Live requires visible app and explicit user request.") {
        val mode = it.getString("mode")
        require(mode in setOf("live", "independent"))
        if (mode == "live") foreground()
        app.live = mode == "live"
        screen.clear()
        app.info()
    }
    action("workspace.open", "Open a local id in the independent editor") {
        check(!app.live)
        val id = it.getString("id")
        require(disk { app.store.list().any { p -> p.id == id } })
        app.open(id)
    }
    action("workspace.sync", "Merge current changes. Poll status if pending.") { app.sync() }
    action("workspace.changes", "List changed top-level layer IDs") { app.changes() }
    action("workspace.conflicts", "Inspect structural conflicts") { app.info().get("conflicts") }
    action("workspace.discard", "Discard unsaved AI changes and close workspace") { app.discard() }
}
