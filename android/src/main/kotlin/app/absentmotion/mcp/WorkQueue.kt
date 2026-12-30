package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal class Task(val action: String, var owner: EditorState?, var input: Scene?) {
    val id = UUID.randomUUID().toString()
    var phase = "running"
    var worker: Job? = null
    @Volatile var progress = 0f
    @Volatile var note = ""
    var result: Any? = null
    var error: String? = null
    var retry: (suspend Task.() -> Any?)? = null
    fun release() { owner = null; input = null; retry = null }
    fun report() = json("jobId" to id, "action" to action, "phase" to phase,
        "progress" to progress, "note" to note, "result" to result, "error" to error, "retryable" to (retry != null))
    fun checkInput(app: Workspace): EditorState {
        val s = checkNotNull(owner)
        check(app.ai === s && s.scene.node === input?.node && !s.gestureOpen) { "Source changed. Refresh and repeat." }
        return s
    }
}

// One costly operation per session. Jobs never hold the request mutex while decoding.
internal class WorkQueue(private val commands: Commands) {
    private val app get() = commands.app
    private val recent = linkedMapOf<String, Task>()
    val busy get() = recent.values.any { it.worker?.isCompleted == false }
    fun clear() {
        recent.values.forEach { it.worker?.cancel() }
        recent.clear()
    }
    fun launch(action: String, retryable: Boolean = false, block: suspend Task.() -> Any?): Task {
        check(!busy) { "job_running" }
        recent.values.forEach { it.release() }
        while (recent.size >= 6) recent.remove(recent.keys.first())
        val task = Task(action, app.ai, app.ai?.scene)
        recent[task.id] = task
        app.working = true
        task.worker = app.scope.launch(start = CoroutineStart.LAZY) {
            // Keep async analysis on its starting scene while recording user
            // commits for the same three-way merge used by synchronous edits.
            val exclusive = action != "export.start" && action != "transfer.prepare"
            try {
                task.phase = "queued"
                task.result = app.hub.heavy.withLock {
                    task.phase = "running"
                    if (exclusive) {
                        if (task.owner != null) task.checkInput(app)
                        app.processingInput = true
                    }
                    task.block()
                }
                val result = task.result as? JSONObject
                if (result != null && (action in setOf("export.start","transfer.prepare","backup.create") ||
                        action.endsWith(".export") || action.startsWith("tool."))) {
                    currentCoroutineContext().ensureActive()
                    val files = result.optJSONArray("uris")?.let { items -> List(items.length()) { items.getString(it) } }
                        ?: listOfNotNull(result.optString("uri").takeIf { it.isNotBlank() })
                    if (files.isNotEmpty()) result.put("fileIds",JSONArray(app.hub.outputs.register(app.device,task.id,files)))
                }
                task.progress = 1f
                task.phase = "done"
            } catch (e: CancellationException) {
                task.phase = "cancelled"
                task.error = e.message?.take(240)
                throw e
            } catch (e: Exception) {
                task.phase = "failed"
                task.error = (e.message ?: e.javaClass.simpleName).take(400)
                if (retryable && app.ai === task.owner && app.ai?.scene?.node === task.input?.node) task.retry = block
            } catch (_: OutOfMemoryError) {
                task.phase = "failed"
                task.error = "Insufficient memory"
            } catch (_: LinkageError) {
                task.phase = "failed"
                task.error = "Native processor unavailable"
            } finally {
                if (task.retry == null) task.release()
                if (task.owner == null && task.retry == null) task.worker = null
                if (recent[task.id] === task) {
                    app.working = false
                    if (exclusive) app.processingInput = false
                    app.schedule()
                }
            }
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
