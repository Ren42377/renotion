package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import android.content.ContextWrapper
import androidx.lifecycle.Lifecycle
import app.absentmotion.MainActivity
import app.absentmotion.library.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex

// One coordinator for the phone editor and all authenticated MCP editors.
// Methods that inspect documents are confined to the main dispatcher.
internal class Collaboration(initial: MainActivity) : ContextWrapper(initial.applicationContext) {
    var activity: MainActivity? = initial
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val visible get() = activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
    val store = initial.store
    val ioGate = Mutex()
    val heavy = Mutex()
    val outputs = OutputRegistry()
    private val peers = linkedSetOf<Workspace>()
    private val rooms = mutableMapOf<String, Room>()
    private class Room(val saver: ProjectSaver, var scene: Scene)
    val user get() = activity?.editor
    val hasOpenProjects get() = user != null || peers.any { it.ai != null || it.openingId != null }
    val jobs get() = peers.count { it.working }
    val operation get() = peers.firstNotNullOfOrNull { it.operation?.takeUnless { op -> op=="status" || op=="list" } }
    fun join(peer: Workspace) { peers.add(peer) }
    fun leave(peer: Workspace) { peers.remove(peer); prune() }
    fun inUse(id: String) = user?.projectId == id || peers.any { it.ai?.projectId == id || it.openingId == id }
    fun count(id: String) = peers.count { it.ai?.projectId == id }
    fun current(id: String): Scene? = user?.takeIf { it.projectId == id && !it.gestureOpen && it.typing == null }?.project
        ?: rooms[id]?.scene
    private var delivering = false
    fun userEdit(id: String,next: Scene) {
        if (delivering) return
        rooms[id]?.scene = next
        peers.forEach { it.userEdit(id,next) }
    }
    fun attached(state: EditorState) = userEdit(state.projectId,state.project)
    fun published(by: Workspace,id: String,next: Scene, source: SceneMerge, save: Boolean, target: EditorState? = null) {
        if (target != null) {
            check(target === user && target.projectId == id)
            delivering = true
            try { target.receiveSharedScene(next,::reconcileHistory) }
            finally { delivering = false }
        }
        if (save) {
            val room = rooms.getOrPut(id) { Room(ProjectSaver(id,store,Recovery(java.io.File(filesDir,"recovery")),failed={}),next) }
            room.scene = next
            room.saver.commit(next)
        } else rooms[id]?.scene = next
        peers.forEach { if (it !== by) it.userEdit(id,next,source) }
    }
    suspend fun flush(id: String) {
        val writer = rooms[id]?.saver ?: return
        val done = writer.flush()
        disk { done.get() }
        check(!writer.failing) { "Shared project save failed" }
    }
    fun failing(id: String?) = rooms[id]?.saver?.failing == true
    fun prune() {
        val stale = rooms.filterKeys { id -> peers.none { it.ai?.projectId == id || it.openingId == id } }
        for ((id,room) in stale) {
            room.saver.flush()
            rooms.remove(id)
        }
    }
}
