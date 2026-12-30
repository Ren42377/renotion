package app.absentmotion.mcp

import app.absentmotion.effects.*
import app.absentmotion.audio.TextBlips
import app.absentmotion.library.PaletteLibrary
import app.absentmotion.model.*
import app.absentmotion.i18n.LanguagePacks
import app.absentmotion.ui.editor.effects.blockedCategory
import app.absentmotion.ui.editor.effects.usable
import org.json.JSONArray
import org.json.JSONObject

private fun EffectDefinition.parameter(layer: Layer, effect: XmlNode, param: EffectParam) =
    bounded(param, (layer.endTime - layer.startTime) / 1000f) { other ->
        effect.effectProperty(other.id)?.valueAt(layer.t)?.toFloatOrNull() ?: other.default.toFloatOrNull() ?: 0f
    }

internal fun EffectDefinition.formatParameter(layer: Layer, effect: XmlNode, name: String, raw: Any): String {
    val param = parameter(layer, effect, params.firstOrNull { it.id == name } ?: error("Unknown parameter $name"))
    when (param.kind) {
        "choice", "float", "angle" -> {
            val number = (raw as Number).toFloat()
            require(number.isFinite() && number in param.min..param.max) { "$name outside bounds" }
            if (param.kind == "choice") require(number == number.toInt().toFloat())
        }
        "switch" -> require(raw is Boolean)
        "point", "wheel" -> {
            require(raw is JSONArray && raw.length() == if (param.kind == "point") 2 else 3)
            require((0 until raw.length()).all { raw.getDouble(it).toFloat().isFinite() })
        }
    }
    return param.format(raw)
}

internal fun EffectDefinition.details(layer: Layer? = null, instance: XmlNode? = null) = json(
    "id" to id, "name" to name, "description" to description, "category" to category, "available" to available,
    "plugin" to isAdded, "author" to addedAuthor, "version" to addedVersion,
    "shortcuts" to shortcuts.map { json("key" to it.key,"name" to it.name) },
    "aliases" to aliases, "alsoIn" to alsoIn,
    "presets" to presets.map { json("slug" to it.slug, "name" to it.name) },
    "params" to params.map { p ->
        val v = if (instance != null && layer != null) parameter(layer, instance, p) else p
        json("id" to v.id, "label" to v.label, "type" to v.kind, "default" to v.default,
            "min" to v.min, "max" to v.max, "step" to v.step, "unit" to v.unit, "options" to v.options,
            "percent" to v.percent, "pixels" to v.pixels, "layerTime" to v.layerTime, "after" to v.after,
            "palette" to v.palette, "section" to v.section, "when" to v.showWhen, "visible" to (layer == null || instance == null || shown(v, instance, layer.t)),
            "value" to instance?.effectProperty(v.id)?.valueAt(layer?.t ?: 0f))
    })

internal fun Commands.effectActions() {
    suspend fun catalog(): EffectCatalog {
        app.engine.awaitEffects()
        return app.engine.effects.value
    }
    suspend fun find(a: JSONObject) = checkNotNull(catalog().find(a.getString("effectId"))) { "Unknown effect. Refresh effect.list" }
    action("effect.list", "Live catalog. Optional query, category, pluginsOnly, offset, limit (default 80)") { a ->
        val q = a.optString("query")
        val list = catalog().definitions.filter { d ->
            (!a.optBoolean("pluginsOnly") || d.isAdded) && (!a.has("category") || d.category == a.getString("category")) &&
                (d.name.contains(q, true) || d.id.contains(q, true) || d.addedAuthor.contains(q, true) || d.aliases.any { it.contains(q,true) } || d.shortcuts.any { it.name.contains(q,true) })
        }
        json("total" to list.size, "effects" to list.drop(a.optInt("offset", 0)).take(a.optInt("limit", 80).coerceIn(1, 500)).map { d ->
            json("id" to d.id, "name" to d.name, "category" to d.category, "plugin" to d.isAdded, "available" to d.available)
        })
    }
    action("help.list", "Topics from the app's own help library") {
        disk { app.assets.list("help").orEmpty().filter { it.endsWith(".html") }.map { it.removeSuffix(".html") } }
    }
    action("help.read", "topic from help.list or effectId. Optional language id (default) or en, offset for long pages") { a ->
        val topic = if (a.has("effectId")) {
            val def = find(a)
            require(!def.isAdded && def.page.matches(Regex("[a-zA-Z0-9_.-]+"))) { "Use effect.describe for plugins" }
            "effects/" + def.page
        } else a.getString("topic").also { require(it.matches(Regex("[a-zA-Z0-9-]+"))) }
        val tag = a.optString("language", "id").also { require(it == "id" || it == "en") }
        disk {
            LanguagePacks.prepare(app, tag)
            val page = "help/" + (if (tag == "id") "id/" else "") + topic + ".html"
            val html = runCatching { LanguagePacks.open(app, tag, page) }
                .getOrElse { app.assets.open("help/$topic.html") }.bufferedReader().use { it.readText() }
            val main = html.substringAfter("<main").substringAfter(">").substringBefore("</main>")
                .replace(Regex("(?is)<(script|style|svg)\\b.*?</\\1>"), "")
            val text = android.text.Html.fromHtml(main, android.text.Html.FROM_HTML_MODE_COMPACT).toString()
            json("topic" to topic, "length" to text.length, "content" to text.drop(a.optInt("offset", 0)).take(10000))
        }
    }
    action("effect.describe", "effectId. Read current schema, bounds, options and presets") { find(it).details() }
    action("effect.get", "Layer id and index in layer effects. Read values and dynamic bounds at playhead") { a ->
        val l = editor().target(a, false)
        val instance = l.effects[a.int("index", l.effects.indices)]
        val def = checkNotNull(catalog().find(instance["id"].orEmpty()))
        def.details(l, instance).put("hidden", instance["hidden"] == "true")
    }
    fun modify(def: EffectDefinition, layer: Layer, original: XmlNode, a: JSONObject): XmlNode {
        var effect = original
        if (a.has("hidden")) effect = effect.with("hidden", a.getBoolean("hidden").toString())
        if (a.has("applyToChildren")) effect = effect.applyingToChildren(a.getBoolean("applyToChildren"))
        if (a.has("values")) {
            val params = a.getJSONObject("values")
            val byName = def.params.associateBy { it.id }
            require(params.keysList().all { it in byName }) { "Unknown parameter. Check effect.describe" }
            for (p in def.params.filter { params.has(it.id) }) {
                val value = def.formatParameter(layer, effect, p.id, params.get(p.id))
                effect = effect.withEffectProperty(p.id, p.type, value, layer.t, layer.snap)
            }
        }
        if (a.has("paletteId")) {
            val p = def.params.first { it.palette }
            val colors = checkNotNull(PaletteLibrary.at(app.filesDir)[a.getString("paletteId")]).colors
            effect = effect.withEffectProperty(p.id,p.type,Palettes.format(colors),layer.t,layer.snap)
        }
        if (a.has("soundIndex")) {
            require(def.key == "textblips")
            val media = editor().scene.media
            val sound = media[a.int("soundIndex", media.indices)]
            require(sound.type.startsWith("audio/"))
            effect = effect.with("src",sound.uri).withEffectProperty("voice","float",TextBlips.CUSTOM.toString(),layer.t,layer.snap)
        }
        return effect
    }
    action("effect.reset","id, index. Optional parameter to reset one value and its keys, or preset slug to replace stack entry.") { a ->
        val defs = catalog()
        change(a) { l ->
            val index = a.int("index",l.effects.indices)
            l.withEffect(index) { old ->
                val def = checkNotNull(defs.find(old["id"].orEmpty()))
                val preset = if (a.has("preset")) def.presets.single { it.slug == a.getString("preset") } else null
                val fresh = def.instance(preset,l.endTime-l.startTime)
                if (a.has("parameter")) {
                    val name = a.getString("parameter")
                    val p = checkNotNull(fresh.effectProperty(name))
                    old.copy(children=old.children.map { if (it.name=="property" && it["name"]==name) p else it })
                } else fresh.with("hidden",old["hidden"]).with("applyToChildren",old["applyToChildren"])
            }
        }
    }
    action("effect.applyMany","ids, effectId, optional preset, values, hidden, applyToChildren, paletteId or textblips soundIndex. One undo.") { a ->
        val def = find(a)
        val s = editor()
        val arr = a.getJSONArray("ids")
        require(arr.length() in 1..500)
        val ids = List(arr.length()) { arr.getString(it).toLong() }.toSet()
        val preset = if (a.has("preset")) def.presets.single { it.slug == a.getString("preset") } else null
        val changes = ids.associateWith { id ->
            val l = checkNotNull(s.scene.layerAt(id,s.sampleMs))
            require(!l.locked && l.takesEffects && def.usable(blockedCategory(l),l.kind))
            modify(def,l,def.instance(preset,l.endTime-l.startTime),a)
        }
        s.edit { doc -> doc.updateAll(ids) { it.addEffect(changes.getValue(it.id)) } }
        ids.size
    }
    action("effect.add", "Layer id, effectId, optional preset slug, values object by parameter id, hidden, applyToChildren") { a ->
        val def = find(a)
        val s = editor()
        val l = s.target(a)
        require(l.takesEffects && def.usable(blockedCategory(l), l.kind)) { "Effect unavailable on this layer" }
        val preset = if (a.has("preset")) def.presets.first { it.slug == a.getString("preset") } else null
        val effect = modify(def, l, def.instance(preset, l.endTime - l.startTime), a)
        s.edit { scene -> scene.update(l.id) { it.addEffect(effect) } }
        json("index" to l.effects.size)
    }
    action("effect.update", "Layer id, index. Optional values object keyed by parameter id, hidden, applyToChildren, paletteId, soundIndex for textblips") { a ->
        val defs = catalog()
        val s = editor()
        val l = s.target(a)
        val i = a.int("index", l.effects.indices)
        val def = checkNotNull(defs.find(l.effects[i]["id"].orEmpty()))
        val effect = modify(def, l, l.effects[i], a)
        s.edit { scene -> scene.update(l.id) { it.withEffect(i) { effect } } }
    }
    for (op in listOf("remove", "duplicate", "move")) action("effect.$op", "Layer id, index. Move requires to index") { a ->
        val s = editor()
        val l = s.target(a)
        val i = a.int("index", l.effects.indices)
        s.edit { scene -> scene.update(l.id) {
            when (op) {
                "remove" -> it.removeEffect(i)
                "duplicate" -> it.duplicateEffect(i)
                else -> it.moveEffect(i, a.int("to", l.effects.indices))
            }
        } }
    }
}
