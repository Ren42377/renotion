package app.absentmotion.model

val Layer.effects: List<XmlNode> get() = node.effectCache ?: node.children.filter { it.name == "effect" }.also { node.effectCache = it }

fun Layer.withEffect(index: Int, change: (XmlNode) -> XmlNode): Layer {
    var current = -1
    return copy(node = node.copy(children = node.children.map {
        if (it.name == "effect" && ++current == index) change(it) else it
    }))
}

fun Layer.addEffect(effect: XmlNode) = copy(node = node.copy(children = node.children + effect.with("gen", null)))

val Layer.takesEffects: Boolean get() = kind != "audio" && kind != "light"

fun Scene.effectTargets(ids: Set<Long>): List<Layer> = layers.filter { it.id in ids && it.takesEffects }

fun Scene.withEffectsPasted(ids: Set<Long>, effects: List<XmlNode>): Scene =
    effectTargets(ids).fold(this) { scene, target ->
        scene.update(target.id) { layer -> effects.fold(layer) { next, effect -> next.addEffect(effect) } }
    }

// Expression targets use the same zero-based effect ordering as the editor.
private fun Layer.effectBindings(remap: (Int) -> List<Int>): Layer {
    if (node.child("expression") == null) return this
    return copy(node = node.copy(children = node.children.flatMap { child ->
        val path = child["property"].orEmpty()
        val index = if (child.name == "expression" && path.startsWith("effect."))
            path.substringAfter('.').substringBefore('.').toIntOrNull() else null
        if (index == null) listOf(child) else remap(index).map { next ->
            child.with("property","effect.$next." + path.substringAfter("effect.$index."))
        }
    }))
}

fun Layer.removeEffect(index: Int): Layer {
    if (index !in effects.indices) return this
    effects.getOrNull(index)?.let { app.absentmotion.library.CrashLogs.note("removed effect ${it["id"]}") }
    var current = -1
    return copy(node = node.copy(children = node.children.filterNot { it.name == "effect" && ++current == index }))
        .effectBindings { when { it == index -> emptyList(); it > index -> listOf(it-1); else -> listOf(it) } }
}

fun Layer.duplicateEffect(index: Int): Layer {
    if (index !in effects.indices) return this
    var current = -1
    return copy(node = node.copy(children = node.children.flatMap { if (it.name == "effect" && ++current == index) listOf(it, it.with("gen", null)) else listOf(it) }))
        .effectBindings { when { it == index -> listOf(it,it+1); it > index -> listOf(it+1); else -> listOf(it) } }
}

fun Layer.moveEffect(from: Int, to: Int): Layer {
    val ordered = effects.toMutableList()
    if (from !in ordered.indices || to !in ordered.indices) return this
    ordered.add(to, ordered.removeAt(from))
    var current = 0
    return copy(node = node.copy(children = node.children.map { if (it.name == "effect") ordered[current++] else it }))
        .effectBindings { listOf(when { it == from -> to; it in (from+1)..to -> it-1; it >= to && it < from -> it+1; else -> it }) }
}

fun XmlNode.effectProperty(name: String): XmlNode? = children.firstOrNull { it.name == "property" && it["name"] == name }

fun XmlNode.withEffectProperty(name: String, type: String, value: String, t: Float, snap: ClosedFloatingPointRange<Float>): XmlNode {
    val old = effectProperty(name)
    val property = (old ?: XmlNode("property", mapOf("name" to name, "type" to type))).withValueAt(t, value, snap)
    return copy(children = if (old == null) children + property else children.map { if (it === old) property else it })
}

val XmlNode.appliesToChildren: Boolean get() = this["applyToChildren"] == "true"

fun XmlNode.applyingToChildren(on: Boolean): XmlNode = with("applyToChildren", if (on) "true" else null)

fun Scene.hasChildren(layer: Layer): Boolean = layers.any { it.id != layer.id && it.node["parent"]?.toLongOrNull() == layer.id }
