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

internal class Workspace(val hub: Collaboration, val slot: String, val device: String) : ContextWrapper(hub.applicationContext) {
    init { hub.join(this) }
    val activity get() = hub.activity
    var working = false
    var openingId: String? = null
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var operation: String? = null
    val visible get() = activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
    private val offlineSettings by lazy { AppSettings(applicationContext) }
    val settings get() = activity?.settings ?: offlineSettings
    val store = hub.store
    val templates = TemplateStore(applicationContext)
    var projectsChanged: Int
        get() = activity?.projectsChanged ?: 0
        set(value) { activity?.projectsChanged = value }
    private var render: EngineThread? = null
    private fun renderer() = render ?: EngineThread(0, applicationContext) { settings.openGl }.also { render = it }
    val engine get() = renderer()
    val catalog get() = (activity?.engine ?: render)?.effects?.value
    private var mirrored: app.absentmotion.effects.EffectCatalog? = null
    suspend fun refreshPlugins() {
        val source = activity?.engine?.effects?.value ?: return
        if (source.message != null || source === mirrored) return
        renderer().mirrorPlugins(source)
        mirrored = source
    }
    val ioGate get() = hub.ioGate
    private val drafts = ProjectStore(File(filesDir, "mcp-drafts/$slot"))
    private val recovery = Recovery(File(filesDir, "mcp-recovery/$slot"))
    private var base: Scene? = null
    private var observed: Scene? = null
    private var tracking = SceneMerge()
    private var waiting: Job? = null
    private var failure: String? = null
    private var busy = false
    var ai: EditorState? = null
        private set
    val editor get() = ai
    val user get() = activity?.editor
    val canControlHome get() = ai == null && !busy
    val mcpScreen get() = when {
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
            it.gestureOpen -> "gesture"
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
    fun info() = json("mode" to "independent", "autoSync" to true, "protocol" to 2, "backgroundActive" to true,
        "editorsOnProject" to (ai?.let { hub.count(it.projectId) } ?: 0), "userEditor" to describe(user), "aiEditor" to describe(ai), "sameProject" to (ai != null && user?.projectId == ai?.projectId),
        "busyReason" to reason(), "syncStatus" to when {
            waiting?.isActive == true -> "pending"
            tracking.conflicts.isNotEmpty() -> "conflict"
            failure != null || hub.failing(ai?.projectId) || ai?.saver?.failing == true || (user?.projectId == ai?.projectId && user?.saver?.failing == true) -> "failed"
            delivery?.isActive == true -> "pending"
            dirty -> "modified"
            else -> "synced"
        }, "syncError" to failure, "conflicts" to tracking.conflicts.toList())

    // Never transfer playhead, selection, focus or the activity's clipboard.
    private var delivery: Job? = null
    private var merging = false
    private var commandDepth = 0
    var processingInput = false
    private var resync = false
    private val bases = mutableMapOf<String, SaveQueue<Scene>>()
    private fun baseQueue(id: String) = bases.getOrPut(id) {
        SaveQueue(DiskThread.executor, 450L, { drafts.save("base-$id", it) }, { failure = it.message })
    }
    fun userEdit(id: String, next: Scene, source: SceneMerge? = null) {
        if (!merging && id == ai?.projectId && next != observed) {
            observe(next,source)
            schedule()
        }
    }
    fun attached(state: EditorState) = userEdit(state.projectId, state.project)
    fun enterCommand() { commandDepth++ }
    fun leaveCommand() {
        commandDepth--
        if (resync) schedule()
    }
    fun schedule() {
        val independent = ai ?: return
        if (merging || (!resync && !dirty && observed == base)) return
        resync = true
        if (delivery?.isActive == true) return
        delivery = scope.launch {
            yield()
            while (ai === independent && resync && isActive) {
                val active = user?.takeIf { it.projectId == independent.projectId }
                if (commandDepth > 0 || processingInput || holding() || independent.gestureOpen || independent.addingMedia ||
                    waiting?.isActive == true || ioGate.isLocked) {
                    delay(40)
                    continue
                }
                resync = false
                val original = base ?: break
                val current = active?.project ?: hub.current(independent.projectId) ?: observed ?: original
                observe(current)
                val next = tracking.merge(original, current, independent.project)
                if (tracking.conflicts.isNotEmpty()) break
                merging = true
                try {
                    if (next != current) {
                        hub.published(this@Workspace,independent.projectId,next,tracking,active == null, active)
                    }
                    if (next != independent.project) independent.receiveSharedScene(next, ::reconcileHistory)
                    base = next
                    observed = next
                    tracking = SceneMerge()
                    baseQueue(independent.projectId).submit(next)
                } catch (e: Exception) {
                    failure = e.message ?: "Synchronization failed"
                    break
                } finally { merging = false }
            }
        }
    }
    suspend fun <T> unusedProject(id: String, work: () -> T): T = ioGate.withLock {
        check(!hub.inUse(id) && activity?.closingEditor != true) { "Project in use" }
        disk { work() }.also { projectsChanged++ }
    }
    private fun observe(current: Scene, source: SceneMerge? = null) {
        observed?.let { tracking.record(it.node, current.node, false, source) }
        observed = current
    }
    suspend fun open(id: String) {
        check(canControlHome)
        busy = true
        openingId = id
        try {
            val loaded = ioGate.withLock { withContext(DiskThread.dispatcher) {
                val saved = checkNotNull(store.load(id)) { "Project unavailable" }
                Triple(saved, drafts.load(id), drafts.load("base-$id"))
            } }
            val current = hub.current(id) ?: loaded.first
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
                    if (!merging) {
                        tracking.record(old.node, next.node, true)
                        schedule()
                    }
                }
            }
            failure = null
            if (restored == null) {
                hub.current(id)?.let { userEdit(id,it) }
                if (holding()) schedule()
            }
        } finally { busy = false; openingId = null }
    }
    suspend fun sync(close: Boolean = false): JSONObject {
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
        hub.flush(id)
        val saved = withContext(DiskThread.dispatcher) { checkNotNull(store.load(id)) { "Project removed" } }
        while (holding()) delay(50)
        ensureCurrent(state)
        val active = user?.takeIf { it.projectId == id }
        val current = active?.project ?: hub.current(id) ?: saved
        observe(current)
        val merged = tracking.merge(original, current, state.project)
        check(tracking.conflicts.isEmpty()) { "Structural conflict. See workspace.conflicts" }
        if (active != null) {
            merging = true
            try { if (merged != current) hub.published(this@Workspace,id,merged,tracking,false,active) } finally { merging = false }
            val flush = active.saver.flush()
            disk { flush.get() }
            check(!active.saver.failing) { "Save failed" }
        } else if (merged != current) withContext(DiskThread.dispatcher) {
            check(store.load(id) == saved) { "Project changed during save" }
            store.snapshot(id)
            store.save(id, merged)
        }
        ensureCurrent(state)
        if (active == null) hub.published(this@Workspace,id,merged,tracking,false)
        state.documentChanged = null
        if (merged != state.project) state.receiveSharedScene(merged, ::reconcileHistory)
        state.documentChanged = { old, next ->
            if (!merging) {
                tracking.record(old.node, next.node, true)
                schedule()
            }
        }
        base = merged
        observed = merged
        tracking = SceneMerge()
        failure = null
        state.saver.commit(merged)
        val flush = state.saver.flush()
        disk { flush.get() }
        check(!state.saver.failing) { "Workspace draft save failed" }
        baseQueue(id).submit(merged)
        val persisted = baseQueue(id).flush()
        disk { persisted.get() }
        check(!baseQueue(id).failing) { "Base save failed" }
        user?.takeIf { it.projectId == id && it.project != merged }?.let(::attached)
        projectsChanged++
        if (close) discard()
        json("saved" to true, "pending" to false)
    }
    private fun ensureCurrent(state: EditorState) = check(ai === state) { "Workspace closed" }
    suspend fun discard() {
        val state = ai ?: return
        state.documentChanged = null
        delivery?.cancel()
        bases.remove(state.projectId)?.cancel()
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
        processingInput = false
        delivery?.cancel()
        delivery = null
        resync = false
        ai?.documentChanged = null
        ai = null
        hub.prune()
        base = null
        observed = null
        tracking = SceneMerge()
        failure = null
        render?.close()
        render = null
        mirrored = null
    }
    private var clipboard: Scene? = null
    private var keys = emptyList<CopiedKey>()
    private var copiedEffects = emptyList<XmlNode>()
    private var style: StyleSnapshot? = null
    fun shortcut(s: EditorState, key: app.absentmotion.desk.Shortcut, args: JSONObject): Boolean = with(s) {
        require(key.name in independentShortcuts) { "Unsupported independent shortcut" }
        val ids = chosenLayers.mapTo(linkedSetOf()) { it.id }
        fun picked() = checkNotNull(selected) { "Select one layer" }
        fun remove() { if (layerSelection.active) deleteChosen() else deleteSelected() }
        when (key.name) {
            "Copy", "Cut" -> {
                val ids = chosenLayers.map { it.id }.toSet()
                require(ids.isNotEmpty())
                style = chosenLayers.firstOrNull()?.let { StyleSnapshot.capture(it, scene.media) }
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
            "Back10", "Forward10" -> stepTo((frame + if (key.name == "Back10") -10 else 10).coerceIn(0, scene.lastFrame))
            "GoStart" -> stepTo(0)
            "GoEnd" -> stepTo(scene.lastFrame)
            "SkipBack" -> skipBack()
            "SkipForward" -> skipForward()
            "NextKeyframe", "PreviousKeyframe" -> jumpAlong(picked(), key.name == "NextKeyframe")
            "PreviousBookmark", "NextBookmark" -> {
                val stops = scene.bookmarks.map { scene.frameAt(it) }
                val next = if (key.name == "NextBookmark") stops.filter { it > frame }.minOrNull()
                    else stops.filter { it < frame }.maxOrNull()
                stepTo(checkNotNull(next) { "No further bookmark" })
            }
            "ToggleBookmark" -> toggleBookmark()
            "AddBookmark" -> if (scene.bookmarks.none { scene.frameAt(it) == frame }) toggleBookmark()
            "SelectAll" -> selectAll()
            "Split" -> split()
            "TrimStart", "TrimEnd" -> trimChosen(key.name == "TrimStart")
            "FlipHorizontal", "FlipVertical" -> { picked(); flip(key.name == "FlipHorizontal") }
            "ResetTransform" -> resetTransform(listOf(0,1,2,3,4,5))
            "ToggleClippingMask" -> { require(canClip); toggleClippingMask() }
            "GroupLayers" -> { require(ids.size >= 2); groupLayers(ids) }
            "UngroupLayer" -> ungroupSelected()
            "ToggleHide", "ToggleLock" -> {
                require(ids.isNotEmpty())
                val hide = chosenLayers.any { !it.hidden }
                val lock = if (chosenLayers.any { !it.locked }) "all" else null
                edit { scene -> scene.updateAll(ids) { if (key.name == "ToggleHide") it.withHidden(hide) else it.withLock(lock) } }
            }
            "CopyKeyframes" -> keys = picked().keysAtPlayhead(null).also { require(it.isNotEmpty()) }
            "PasteKeyframes" -> {
                require(ids.isNotEmpty() && keys.isNotEmpty())
                edit { sc -> sc.updateAll(ids, sampleMs, drawn = true) { it.withKeysPasted(keys) } }
            }
            "CopyEffects" -> copiedEffects = picked().effects.also { require(it.isNotEmpty()) }
            "PasteEffects" -> {
                require(ids.isNotEmpty() && copiedEffects.isNotEmpty())
                edit { it.withEffectsPasted(ids, copiedEffects) }
            }
            "PasteStyle" -> {
                val snapshot = checkNotNull(style)
                val parts = args.optJSONArray("parts")?.let { p -> List(p.length()) { StylePart.valueOf(p.getString(it)) }.toSet() }
                    ?: snapshot.defaultSelection()
                require(ids.isNotEmpty())
                edit { snapshot.apply(it, ids.toList(), sampleMs, parts, engine.effects.value).scene }
            }
            else -> {
                val d = if (key.name.endsWith("10")) 10 else 1
                if (key.name.startsWith("Nudge")) {
                    val first = chosenLayers.first()
                    val offset = if (key.name.startsWith("NudgeEarlier")) -d else d
                    val dest = scene.firstShownFrame(first.startTime) + offset.coerceAtLeast(-chosenLayers.minOf { scene.firstShownFrame(it.startTime) })
                    edit { app.absentmotion.ui.editor.TimelineMath.movedClips(it, first, chosenLayers.drop(1), dest) }
                } else {
                    val delta = d.toFloat()
                    check(moveChosen(when { "Left" in key.name -> -delta; "Right" in key.name -> delta; else -> 0f },
                        when { "Up" in key.name -> -delta; "Down" in key.name -> delta; else -> 0f }))
                }
            }
        }
        true
    }
    fun changes(): List<String> {
        val old = base?.layers.orEmpty().associate { it.id to it.node }
        val now = ai?.project?.layers.orEmpty().associate { it.id to it.node }
        return (old.keys + now.keys).filter { old[it] != now[it] }.map { it.toString() }
    }
    fun shutdown() {
        waiting?.cancel()
        waiting = null
        clipboard = null
        keys = emptyList()
        copiedEffects = emptyList()
        style = null
        ai?.saver?.flush()
        bases.values.forEach { it.flush() }
        bases.clear()
        release()
        hub.leave(this)
        scope.cancel()
    }
    fun checkAvailable(action: String) {
        if (waiting?.isActive == true && action !in setOf("workspace.status","workspace.changes","workspace.conflicts"))
            error("sync_pending: check ren_status")
    }
}

internal fun Commands.workspaceActions() {
    action("workspace.status", "Independent editor, automatic merge, pending saves and conflicts") { app.info() }
    action("workspace.open", "Open a local id in the independent editor") {
        val id = it.getString("id")
        require(disk { app.store.list().any { p -> p.id == id } })
        app.open(id)
    }
    action("workspace.sync", "Merge current changes. Poll status if pending.") { app.sync() }
    action("workspace.changes", "List changed top-level layer IDs") { app.changes() }
    action("workspace.conflicts", "Inspect structural conflicts") { app.info().get("conflicts") }
    action("workspace.discard", "Discard unsaved AI changes and close workspace") { app.discard() }
}

internal val independentShortcuts = """
    Copy Cut Paste Delete Duplicate Undo Redo Split TrimStart TrimEnd ToggleBookmark AddBookmark SelectAll
    PreviousFrame NextFrame Back10 Forward10 GoStart GoEnd SkipBack SkipForward PreviousKeyframe NextKeyframe
    PreviousBookmark NextBookmark FlipHorizontal FlipVertical ResetTransform ToggleClippingMask GroupLayers UngroupLayer
    ToggleHide ToggleLock CopyKeyframes PasteKeyframes CopyEffects PasteEffects PasteStyle
    MoveLeft MoveRight MoveUp MoveDown MoveLeft10 MoveRight10 MoveUp10 MoveDown10
    NudgeEarlier NudgeLater NudgeEarlier10 NudgeLater10
""".trim().split(Regex("\\s+")).toSet()
