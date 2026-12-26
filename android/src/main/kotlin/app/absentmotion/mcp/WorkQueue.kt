package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.*
import java.util.UUID

internal class Task(val action: String, val owner: EditorState?, val input: Scene?) {
    val id = UUID.randomUUID().toString()
    var phase = "running"
    var worker: Job? = null
    @Volatile var progress = 0f
    @Volatile var note = ""
    var result: Any? = null
    var error: String? = null
    var retry: (suspend Task.() -> Any?)? = null
    fun report() = json("jobId" to id, "action" to action, "phase" to phase,
        "progress" to progress, "note" to note, "result" to result, "error" to error, "retryable" to (retry != null))
    fun checkInput(app: Workspace): EditorState {
        val s = checkNotNull(owner)
        check(app.ai === s && s.scene.node === input?.node && !s.gestureOpen) { "Source changed. Refresh and repeat." }
        return s
    }
}

// One costly operation per session. Jobs never hold the request mutex while decoding.
internal class WorkQueue(private val app: Workspace) {
    private val recent = linkedMapOf<String, Task>()
    val busy get() = recent.values.any { it.worker?.isCompleted == false }
    fun clear() {
        recent.values.forEach { it.worker?.cancel() }
        recent.clear()
    }
    fun launch(action: String, retryable: Boolean = false, block: suspend Task.() -> Any?): Task {
        check(!busy) { "job_running" }
        recent.values.forEach { it.retry = null }
        while (recent.size >= 6) recent.remove(recent.keys.first())
        val task = Task(action, app.ai, app.ai?.scene)
        recent[task.id] = task
        task.worker = app.scope.launch(start = CoroutineStart.LAZY) {
            try {
                task.result = task.block()
                task.progress = 1f
                task.phase = "done"
            } catch (e: CancellationException) {
                task.phase = "cancelled"
                throw e
            } catch (e: Exception) {
                task.phase = "failed"
                task.error = (e.message ?: e.javaClass.simpleName).take(400)
                if (retryable && app.ai === task.owner && app.ai?.scene?.node === task.input?.node) task.retry = block
            } finally { app.schedule() }
        }
        task.worker!!.start()
        return task
    }
    fun lookup(a: JSONObject): Task = checkNotNull(if (a.has("jobId")) recent[a.getString("jobId")] else recent.values.lastOrNull()) { "Unknown job" }
    fun register(c: Commands) = with(c) {
        action("job.list","Recent background work in this session") { recent.values.map { it.report() } }
        for (op in listOf("status","cancel","retry")) action("job.$op", "jobId, defaults to most recent job. Retry only if retryable.") {
            val task = lookup(it)
            when (op) {
                "cancel" -> task.worker?.cancel()
                "retry" -> {
                    check(task.owner === app.ai && task.input?.node === app.ai?.scene?.node)
                    return@action launch(task.action,true,checkNotNull(task.retry) { "Job not retryable" }).report()
                }
            }
            task.report()
        }
    }
}
