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

internal class SceneMerge {
    private val lastAI = hashSetOf<String>()
    val conflicts = linkedSetOf<String>()

    fun record(old: XmlNode, next: XmlNode, ai: Boolean, path: String = "scene") {
        if (old === next) return
        fun mark(key: String) {
            if (ai) lastAI.add(key) else lastAI.remove(key)
        }
        for (attr in old.attrs.keys + next.attrs.keys)
            if (old[attr] != next[attr]) mark("$path@$attr")
        if (old.text != next.text) mark("$path#text")
        if (old.children === next.children) return
        val before = old.indexed()
        val after = next.indexed()
        if (before.keys.filter(after::containsKey) != after.keys.filter(before::containsKey)) mark("$path#order")
        for (key in before.keys.intersect(after.keys)) record(before.getValue(key), after.getValue(key), ai, "$path/$key")
    }

    fun merge(base: Scene, user: Scene, ai: Scene): Scene {
        conflicts.clear()
        return Scene(combine(base.node, user.node, ai.node, "scene"))
    }

    private fun combine(b: XmlNode, u: XmlNode, a: XmlNode, path: String): XmlNode {
        if (b == a || u == a) return u
        if (b == u) return a
        fun chosen(key: String, old: String?, mine: String?, theirs: String?) = when {
            old == theirs || mine == theirs -> mine
            old == mine || key in lastAI -> theirs
            else -> mine
        }
        val attrs = (b.attrs.keys + u.attrs.keys + a.attrs.keys).mapNotNull { key ->
            chosen("$path@$key", b[key], u[key], a[key])?.let { key to it }
        }.toMap()
        val base = b.indexed()
        val left = u.indexed()
        val right = a.indexed()
        val common = base.keys.intersect(left.keys).intersect(right.keys)
        val prior = base.keys.filter { it in common }
        val aiOrder = right.keys.filter { it in common } != prior &&
            (left.keys.filter { it in common } == prior || "$path#order" in lastAI)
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
            when {
                mine == theirs || original == theirs -> mine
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
        return u.copy(attrs = attrs, text = chosen("$path#text", b.text, u.text, a.text).orEmpty(), children = children)
    }
}
