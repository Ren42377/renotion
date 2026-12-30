package app.absentmotion.mcp

import app.absentmotion.model.Scene
import app.absentmotion.model.XmlNode

// Paths include layer IDs, property names, effect occurrences and normalized key times.
private fun XmlNode.indexed(): Map<String, XmlNode> {
    val counts = hashMapOf<String, Int>()
    return children.associateBy { child ->
        val identity = when (child.name) {
            "kf" -> child["t"]?.toDoubleOrNull()?.toString()
            "media" -> child["uri"]
            else -> child["id"] ?: child["name"] ?: child["property"]
        }.orEmpty()
        val key = child.name + ":" + identity.length + ":" + identity
        val n = counts[key] ?: 0
        counts[key] = n + 1
        "$key#$n"
    }
}

// Scene.writeXml stamps each file independently, including the two draft files.
internal fun Scene.sameDocument(other: Scene) = node === other.node ||
    node.with("modifiedTime", null) == other.node.with("modifiedTime", null)

internal class SceneMerge {
    // Delivery can be delayed by an active gesture or background job. Compare
    // when each property was actually changed, not when a peer could display it.
    private val lastWriter = hashMapOf<String, Boolean>()
    private val versions = hashMapOf<String,Long>()
    private companion object { val sequence = java.util.concurrent.atomic.AtomicLong() }
    private val changed = hashSetOf<String>()

    private fun coordinates(attr: String, value: String?): List<String>? {
        if (attr !in setOf("value", "v") || value == null || value.length > 160 || ',' !in value) return null
        return value.split(',').takeIf { it.size in 2..4 && it.all { part -> part.toDoubleOrNull()?.isFinite() == true } }
    }

    val conflicts = linkedSetOf<String>()

    fun record(old: XmlNode, next: XmlNode, ai: Boolean, source: SceneMerge? = null) {
        if (old != next) recordAt(old,next,ai,"scene",sequence.incrementAndGet(),source)
    }

    private fun recordAt(old: XmlNode, next: XmlNode, ai: Boolean, path: String, order: Long, source: SceneMerge?) {
        if (old == next) return
        changed.add(path)
        fun mark(key: String) {
            val version = source?.versions?.get(key) ?: order
            if (version >= (versions[key] ?: 0)) {
                versions[key] = version
                lastWriter[key] = ai
            }
        }
        mark(path)
        for (attr in old.attrs.keys + next.attrs.keys) {
            if (old[attr] == next[attr] || attr == "modifiedTime") continue
            val key = "$path@$attr"
            mark(key)
            val prev = coordinates(attr, old[attr]) ?: continue
            val now = coordinates(attr, next[attr]) ?: continue
            if (prev.size == now.size) for (i in prev.indices)
                if (prev[i].toDouble() != now[i].toDouble()) mark("$key/$i")
        }
        if (old.text != next.text) mark("$path#text")
        if (old.children === next.children) return
        val before = old.indexed()
        val after = next.indexed()
        if (before.keys.filter(after::containsKey) != after.keys.filter(before::containsKey)) mark("$path#order")
        for (key in before.keys + after.keys) {
            val prior = before[key]
            val current = after[key]
            if (prior == null || current == null) mark("$path/$key")
            else recordAt(prior, current, ai, "$path/$key",order,source)
        }
    }

    fun merge(base: Scene, user: Scene, ai: Scene): Scene {
        conflicts.clear()
        return Scene(combine(base.node, user.node, ai.node, "scene"))
    }

    private fun combine(b: XmlNode, u: XmlNode, a: XmlNode, path: String): XmlNode {
        if (u == a) return u
        if (path !in changed) {
            if (b == a) return u
            if (b == u) return a
        }
        fun chosen(key: String, old: String?, mine: String?, theirs: String?) = when (lastWriter[key]) {
            true -> theirs
            false -> mine
            null -> if (old == mine) theirs else mine
        }
        val attrs = (b.attrs.keys + u.attrs.keys + a.attrs.keys).mapNotNull { key ->
            if (key == "modifiedTime") return@mapNotNull u[key]?.let { key to it }
            val field = "$path@$key"
            val old = coordinates(key, b[key])
            val mine = coordinates(key, u[key])
            val theirs = coordinates(key, a[key])
            val result = if (old != null && mine != null && theirs != null &&
                old.size == mine.size && old.size == theirs.size) {
                old.indices.joinToString(",") { i ->
                    chosen("$field/$i", old[i], mine[i], theirs[i]) ?: mine[i]
                }
            } else chosen(field, b[key], u[key], a[key])
            result?.let { key to it }
        }.toMap()
        val base = b.indexed()
        val left = u.indexed()
        val right = a.indexed()
        val common = base.keys.intersect(left.keys).intersect(right.keys)
        val prior = base.keys.filter { it in common }
        val aiOrder = right.keys.filter { it in common } != prior &&
            (left.keys.filter { it in common } == prior || lastWriter["$path#order"] == true)
        val order = (if (aiOrder) right else left).keys.toMutableList()
        val other = if (aiOrder) left else right
        var prev: String? = null
        for (key in other.keys) {
            if (key !in (if (aiOrder) right else left)) {
                val at = prev?.let { order.indexOf(it) + 1 } ?: 0
                order.add(at, key)
            }
            prev = key
        }
        val children = order.mapNotNull { key ->
            val original = base[key]
            val mine = left[key]
            val theirs = right[key]
            val child = "$path/$key"
            when {
                mine == theirs -> mine
                original != null && mine != null && theirs != null && child in changed ->
                    combine(original, mine, theirs, child)
                original == null && mine != null && theirs != null && mine.name in setOf(
                    "kf", "location", "pivot", "rotation", "opacity", "scale", "tilt", "skew", "fillColor", "property"
                ) -> if (lastWriter[child] == true) theirs else mine
                original == null && mine != null && theirs != null && mine.name == "transform" ->
                    combine(XmlNode("transform"), mine, theirs, child)
                original == theirs -> mine
                original == mine -> theirs
                original == null || mine == null || theirs == null -> {
                    conflicts.add("$path/$key")
                    mine
                }
                else -> combine(original, mine, theirs, "$path/$key")
            }
        }.toMutableList()
        val keys = children.indices.filter { children[it].name == "kf" }
        if (keys.size > 1) {
            val sorted = keys.map { children[it] }.sortedBy { it["t"]?.toDoubleOrNull() ?: 0.0 }
            keys.forEachIndexed { i, index -> children[index] = sorted[i] }
        }
        val result = u.copy(attrs = attrs, text = chosen("$path#text", b.text, u.text, a.text).orEmpty(), children = children)
        if (result.name != "scene" || result["totalTime"] == null) return result
        // Concurrent insertions may lengthen the timeline by different amounts.
        fun end(node: XmlNode) = node.children.asSequence().filter { it.name in Scene.LAYER_TAGS }
            .maxOfOrNull { it["endTime"]?.toIntOrNull() ?: 0 } ?: 0
        val duration = end(result)
        return if (duration > Scene(result).totalTime ||
            (end(u) == Scene(u).totalTime && end(a) == Scene(a).totalTime)) {
            result.with("totalTime", duration.toString())
        } else result
    }
}

// Apply a local undo or redo while retaining later edits made by the other editor.
// If the original structure no longer exists, keep the current document intact.
internal fun reconcileHistory(before: Scene, local: Scene, now: Scene): Scene {
    val diff = SceneMerge()
    diff.record(before.node, local.node, false)
    diff.record(before.node, now.node, true)
    val next = diff.merge(before, local, now)
    return if (diff.conflicts.isEmpty()) next else now
}
