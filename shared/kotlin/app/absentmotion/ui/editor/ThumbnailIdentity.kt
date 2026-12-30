package app.absentmotion.ui.editor

import androidx.compose.ui.graphics.ImageBitmap

internal fun bitmapCacheBudget(maxMiB: Int, heap: Long = Runtime.getRuntime().maxMemory()): Long =
    minOf(maxMiB.toLong() shl 20, heap / 32)

internal fun ImageBitmap.estimatedBytes(): Long = width.toLong() * height * 4

internal class BoundedCache<K : Any, V : Any>(
    private val capacity: Int,
    private val byteLimit: Long = Long.MAX_VALUE,
    private val bytes: (V) -> Long = { 0L },
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var used = 0L

    @Synchronized operator fun get(key: K): V? = map[key]
    @Synchronized operator fun set(key: K, value: V) {
        val cost = bytes(value)
        map.remove(key)?.let { used -= bytes(it) }
        if (cost > byteLimit || capacity <= 0) return
        if (map.size >= capacity || used + cost > byteLimit) {
            val entries = map.entries.iterator()
            while (entries.hasNext() && (map.size >= capacity || used + cost > byteLimit)) {
                used -= bytes(entries.next().value)
                entries.remove()
            }
        }
        map[key] = value
        used += cost
    }
    @Synchronized fun remove(key: K) { map.remove(key)?.let { used -= bytes(it) } }
    @Synchronized fun clear() { map.clear(); used = 0L }
    @Synchronized fun size(): Int = map.size
}

internal data class Stamped<K : Any, V : Any>(val key: K, val value: V?)

internal fun <K : Any, V : Any> Stamped<K, V>?.of(key: K): V? = if (this != null && this.key == key) value else null

internal fun sourceIdentity(uris: Set<String>, installed: Map<String, String>): String? = when (uris.size) {
    0 -> ""
    1 -> installed[uris.first()]
    else -> uris.sorted().map { installed[it] ?: return null }.joinToString("|")
}

internal fun <V : Any> cachedTiles(tiles: List<Pair<Int, Long>>, lookup: (Long) -> V?): List<Pair<Int, V>> =
    tiles.mapNotNull { (projectTime, timeUs) -> lookup(timeUs)?.let { projectTime to it } }

internal data class SourceVersions(val trusted: Boolean = true, val versions: Map<String, String> = emptyMap()) {
    fun with(uri: String, version: String?, limit: Int = 64): SourceVersions {
        if (versions[uri] == version) return this
        if (version == null) return copy(versions = versions - uri)
        val next = versions - uri + (uri to version)
        return copy(versions = if (next.size <= limit) next else next.entries.drop(next.size - limit).associate { it.key to it.value })
    }

    fun seed(uri: String): String? = if (trusted) versions[uri] else null
}
