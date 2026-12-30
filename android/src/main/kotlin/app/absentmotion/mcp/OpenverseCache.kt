package app.absentmotion.mcp

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.UUID

internal class OvLimit(val until: Long, host: String) : IOException(
    "Batas $host tercapai. Coba lagi " +
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(until)) + "."
)

internal fun retryDelayMs(header: String?, body: String): Long {
    val seconds = header?.trim()?.toLongOrNull()
        ?: Regex("""(?i)available in\s+(\d+)\s+seconds?""").find(body)?.groupValues?.get(1)?.toLongOrNull()
        ?: 60L
    return seconds.coerceIn(1L, 86400L) * 1000L
}

internal data class OvResults(val items: List<OvAsset>, val more: Boolean, val note: String?)

// The search quota is shared by audio, images and MCP. Only search responses
// belong here. Do not reuse cached search data as proof of rights for music.
internal class OvSearchCache(private val root: File) {
    private val cooldown get() = File(root, "retry")
    private fun page(url: String) = File(root, UUID.nameUUIDFromBytes(url.toByteArray()).toString() + ".json")
    fun blockedUntil(): Long = runCatching { cooldown.readText().toLong() }.getOrDefault(0L)
    fun pause(until: Long) = write(cooldown, until.toString())
    fun find(url: String, now: Long, stale: Boolean = false): JSONObject? = runCatching {
        val f = page(url)
        val age = now - f.lastModified()
        val ttl = if (stale) 7 * DAY else DAY
        if (!f.isFile || age !in 0L..ttl || f.length() > 2L * 1024 * 1024) return null
        JSONObject(f.readText()).also { it.getJSONArray("results") }
    }.getOrNull()

    fun save(url: String, response: JSONObject) {
        if (response.optJSONArray("results") == null) return
        write(page(url), response.toString())
        runCatching {
            root.listFiles()?.filter { it.extension == "json" }?.sortedByDescending { it.lastModified() }
                ?.drop(64)?.forEach { it.delete() }
        }
    }

    private fun write(file: File, body: String) {
        runCatching {
            root.mkdirs()
            val tmp = File.createTempFile("search-", ".part", root)
            try { tmp.writeText(body); tmp.renameTo(file) } finally { tmp.delete() }
        }
    }

    private companion object { const val DAY = 86_400_000L }
}
