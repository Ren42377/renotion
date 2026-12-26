package app.absentmotion.mcp

import app.absentmotion.model.*
import org.json.JSONObject

private val transforms = listOf(PropRef.Location, PropRef.Pivot, PropRef.Scale, PropRef.Tilt, PropRef.Skew,
    PropRef.Opacity, PropRef.Rotation, PropRef.FillColor).associateBy { it.name }

internal fun JSONObject.property(layer: Layer): PropRef {
    val name = getString("property")
    if (has("effectIndex")) {
        val i = int("effectIndex", layer.effects.indices)
        require(layer.effects[i].effectProperty(name) != null)
        return PropRef.effect(i, name)
    }
    layer.expressionTracks().firstOrNull { it.path == name }?.ref?.let { return it }
    return transforms[name] ?: PropRef.shape(name).also { require(layer.element(it) != null) { "Unknown property" } }
}

private fun JSONObject.component(layer: Layer) = NumberRef(property(layer), if (has("component")) int("component", 0..2) else 0)

private fun JSONObject.transformValue(ref: PropRef): String = when (ref) {
    PropRef.FillColor -> formatColor(color("value"))
    PropRef.Location, PropRef.Pivot -> formatFloats(vector("value", 3))
    PropRef.Scale, PropRef.Tilt -> formatFloats(vector("value", 2))
    PropRef.Skew -> formatFloats(vector("value", 2).map { Math.toRadians(it.toDouble()).toFloat() }.toFloatArray())
    PropRef.Rotation -> formatFloats(floatArrayOf(-number("value")))
    PropRef.Opacity -> formatFloats(floatArrayOf(number("value", 0f..1f)))
    else -> error("Unsupported transform")
}

internal fun Commands.animationActions() {
    action("animation.list", "Built-in animations and transitions") {
        json("inOut" to Animations.InOut.map { it.id }, "loops" to Animations.Loops.map { it.first },
            "transitions" to TransitionKind.entries.map { it.id })
    }
    action("animation.set", "id, slot In/Out/Loop, motion from animation.list or null to remove, durationMs") { a ->
        val s = editor()
        val l = s.target(a)
        val slot = MotionSlot.valueOf(a.getString("slot"))
        val motion = if (a.get("motion") == JSONObject.NULL) null else a.getString("motion")
        if (motion != null) require(if (slot == MotionSlot.Loop) Animations.Loops.any { it.first == motion } else Animations.find(motion) != null)
        s.edit { it.withAnimation(l.id, slot, motion, a.int("durationMs", 1..3600000)) }
    }
    action("transition.set", "id, nextId, transition from animation.list or null to remove, durationMs") { a ->
        val s = editor()
        val l = s.target(a)
        val next = a.id("nextId")
        require(l.id != next && s.scene.layer(next)?.timingLocked == false && !l.timingLocked)
        val kind = if (a.get("transition") == JSONObject.NULL) null else TransitionKind.entries.first { it.id == a.getString("transition") }
        val result = s.scene.withTransition(l.id, next, kind, a.int("durationMs", 1..3600000))
        check(result.scene.node !== s.scene.node) { "Transition not applicable" }
        s.edit { result.scene }
    }
    action("keyframes.get", "id, property, optional effectIndex. Values use internal units (negative rotation, skew in radians)") { a ->
        val l = editor().target(a, false)
        l.keyframes(a.property(l)).map { k -> json("t" to k.t, "atMs" to l.timeOf(k.t), "raw" to k.v, "ease" to k.e) }
    }
    action("keyframes.set", "id, property (location, scale, pivot, rotation, opacity, skew, tilt, fillColor, shape property or effect parameter with effectIndex), keys [{t:0..1,value,ease?}] in layer time. Use layer.update units. Replaces the track.") { a ->
        val s = editor()
        val l = s.target(a)
        val ref = a.property(l)
        val arr = a.getJSONArray("keys")
        require(arr.length() in 1..5000)
        val keys = List(arr.length()) { i ->
            val key = arr.getJSONObject(i)
            val value = when (ref.kind) {
                PropRef.Kind.Effect -> {
                    val effect = l.effects[ref.effectIndex]
                    val def = checkNotNull(app.engine.effects.value.find(effect["id"].orEmpty()))
                    def.formatParameter(l, effect, ref.name, key.get("value"))
                }
                PropRef.Kind.Property -> {
                    val p = ShapeCatalog.paramsFor(l).first { it.prop == ref.name }
                    when (p.kind.type) {
                        "vec2" -> formatFloats(key.vector("value", 2))
                        "bool" -> key.getBoolean("value").toString()
                        else -> formatFloats(floatArrayOf(p.bounded(key.number("value"))))
                    }
                }
                else -> key.transformValue(ref)
            }
            val ease = if (key.isNull("ease")) null else key.getString("ease").also { require(it.length <= 256) }
            Keyframe(key.number("t", 0f..1f), value, ease)
        }
        require(keys.zipWithNext().all { (a, b) -> b.t - a.t >= 0.000001f }) { "Keys must be strictly increasing" }
        val element = l.element(ref) ?: XmlNode(ref.name)
        s.edit { scene -> scene.update(l.id) { it.withElement(ref, element.withKeyframes(keys)) } }
    }
    action("keyframes.clear", "id, property, optional effectIndex. Keep value at playhead") { a ->
        val s = editor()
        val l = s.target(a)
        val ref = a.property(l)
        val old = checkNotNull(l.element(ref))
        val value = old.valueAt(l.t)
        s.edit { scene -> scene.update(l.id) { it.withElement(ref, old.withKeyframes(emptyList()).with("value", value)) } }
    }
    action("link.set", "id, property, component (0-based), optional effectIndex. source {id, property, component?, effectIndex?} or null. Optional multiply, add, delay, fallback") { a ->
        val s = editor()
        val l = s.target(a)
        val target = a.component(l)
        val source = if (a.get("source") == JSONObject.NULL) null else a.getJSONObject("source")
        val link = source?.let {
            val from = s.target(it, false)
            fun param(name: String, d: Float) = if (a.has(name)) a.number(name) else d
            ValueLink(from.id, it.component(from), param("multiply", 1f), param("add", 0f), param("delay", 0f), param("fallback", 0f))
        }
        require(link == null || s.scene.canLink(l.id, target, link))
        s.edit { it.withValueLink(l.id, target, link) }
    }
}
