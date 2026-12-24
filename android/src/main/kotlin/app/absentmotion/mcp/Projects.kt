package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.library.*
import app.absentmotion.model.*
import app.absentmotion.ui.theme.Palette
import app.absentmotion.ui.theme.Themes
import org.json.JSONObject

internal fun JSONObject.color(key: String): Int {
    val raw = getString(key)
    require(raw.matches(Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})"))) { "Use #RRGGBB or #AARRGGBB" }
    return android.graphics.Color.parseColor(raw)
}

private fun JSONObject.title() = getString("title").trim().also { require(it.length in 1..256) }

internal fun Commands.projectActions() {
    val store = app.store
    suspend fun known(a: JSONObject): String {
        atHome()
        val id = a.getString("id")
        require(disk { store.list(true).any { it.id == id } }) { "Unknown project" }
        atHome()
        return id
    }
    action("project.list", "All local projects and elements including damaged entries") {
        disk { store.list(true).map { p ->
            json("id" to p.id, "title" to p.title, "durationMs" to p.durationMs, "fps" to p.fps,
                "width" to p.width, "height" to p.height, "element" to p.isElement, "damaged" to p.damaged)
        } }
    }
    action("project.create", "Home. title, optional width, height (16..8192), fps (1..120), background #AARRGGBB, element, open (default true)") { a ->
        atHome()
        val scene = Scene.create(a.title(), if (a.has("width")) a.int("width", 16..8192) else 1080,
            if (a.has("height")) a.int("height", 16..8192) else 1920, if (a.has("fps")) a.int("fps", 1..120) else 30,
            if (a.has("background")) a.color("background") else 0)
        val id = disk { if (a.optBoolean("element")) store.createElement(Scene(scene.node.with("type", "element").with("retime", "off"))) else store.create(scene) }
        app.projectsChanged++
        if (a.optBoolean("open", true) && app.canControlHome) app.open(id)
        json("id" to id)
    }
    action("project.open", "Home. id from project.list. Poll ren_status until editor is ready") { app.open(known(it)) }
    action("project.duplicate", "Home. id") {
        val id = known(it)
        val copy = checkNotNull(disk { store.duplicate(id) })
        app.projectsChanged++
        json("id" to copy)
    }
    action("project.delete", "Home. Permanently delete id and unused media") {
        val id = known(it)
        check(app.user?.projectId != id && app.ai?.projectId != id) { "Project in use" }
        disk { store.delete(id, app.getExternalFilesDir(null)?.resolve("ai")) }
        app.projectsChanged++
    }
    action("project.versions", "Home. id") {
        val id = known(it)
        disk { store.versions.list(id).map { v -> v.time } }
    }
    action("project.restore", "Home. id, time from project.versions") { a ->
        val id = known(a)
        val version = disk { store.versions.list(id).single { it.time == a.getLong("time") } }
        atHome()
        app.ui.restoreVersion(id, version)
    }
    action("project.collectMedia", "Home. Copy media for project id") { app.ui.collectMedia(known(it)) }
    action("project.save", "Flush current editor changes") {
        if (!app.live) return@action app.sync()
        val saver = editor().saver
        disk { saver.flush().get() }
        check(!saver.failing) { "Save failed" }
    }
    action("project.close", "Save and close current project. Poll ren_status for Home or a save error") {
        editor(false).playing = false
        if (app.live) app.ui.closeEditor() else app.sync(close = true)
    }
    action("project.update", "Current scene. Optional title, width, height, fps, background #AARRGGBB") { a ->
        val s = editor()
        val p = s.scene
        val w = if (a.has("width")) a.int("width", 16..8192) else p.width
        val h = if (a.has("height")) a.int("height", 16..8192) else p.height
        val fps = if (a.has("fps")) a.int("fps", 1..120) else p.fps
        val bg = if (a.has("background")) a.color("background") else p.bgColor
        val title = if (a.has("title")) a.title() else p.title
        s.oneStep {
            if (w != p.width || h != p.height || fps != p.fps || bg != p.bgColor) s.changeSettings(w, h, fps, bg)
            if (title != p.title) s.rename(title)
        }
    }
    action("template.list", "Saved templates") { disk { app.templates.list().map { t -> json("id" to t.id, "title" to t.title) } } }
    action("template.save", "Save current scene as template") {
        val s = editor()
        val id = app.templates.add(s.scene, s.sampleMs, app.engine)
        app.projectsChanged++
        json("id" to id)
    }
    action("template.createProject", "Home. Create project from template id") { a ->
        atHome()
        val id = disk { app.templates.createProject(app.templates.list().single { it.id == a.getString("id") }.scene, store) }
        app.projectsChanged++
        json("id" to id)
    }
    action("preset.list", "Saved layer presets") { disk { PresetStore(app).list().map { p -> json("id" to p.id, "title" to p.title) } } }
    action("preset.save", "Save selected layer as preset") { json("id" to checkNotNull(editor().savePreset(PresetStore(app))).id) }
    action("preset.apply", "Apply preset id to selected layer") { a ->
        val preset = disk { PresetStore(app).list().single { it.id == a.getString("id") } }
        editor().applyPreset(preset)
    }
    fun switchesFor(p: AppSettings) = listOf(p::askMobileData, p::computerLayout, p::lighterPreview, p::loopingPlay,
        p::timelineAutoScroll, p::overwriteRecording, p::basicTransform, p::rotate3d, p::rotateFree,
        p::moveXyzRotation, p::legacyRotationDial, p::openGl, p::ffamp, p::vibration, p::timelineSnap,
        p::scrubSnap, p::transitionInPreview, p::dragPastEdge, p::packsInCategories, p::previewCopies,
        p::useProxies, p::fullMotionBlur, p::backgroundPreview, p::highDetailModels, p::keepMediaCopies,
        p::scrimCloses, p::allowLandscape, p::xmlUpload, p::demoMode).associateBy { it.name }
    val themes = Palette.BuiltIn.map { it.first } + Themes.SYSTEM
    fun settings(): JSONObject {
        val p = app.settings
        val switches = switchesFor(p)
        return json("booleans" to switches.mapValues { it.value.get() }, "theme" to p.theme,
        "themes" to themes, "previewQuality" to p.previewQuality.name, "qualities" to PreviewQuality.entries.map { it.name },
        "accent" to p.accent?.let(::formatColor), "defaultLayerDuration" to p.defaultLayerDuration,
        "playbackSpeed" to p.playbackSpeed, "countIn" to p.countIn, "homePictureOpacity" to p.homePictureOpacity)
    }
    action("settings.get", "Read available app settings and choices") { settings() }
    action("settings.set", "key, value. One boolean from settings.get, theme, previewQuality, accent (#AARRGGBB or null), defaultLayerDuration (seconds), playbackSpeed (1,2,4), countIn (0..3), homePictureOpacity (0..100)") { a ->
        val p = app.settings
        val switches = switchesFor(p)
        check(app.canControlHome || app.mcpScreen == "editor")
        when (val key = a.getString("key")) {
            "theme" -> p.theme = a.getString("value").also { require(it in themes) }
            "previewQuality" -> p.previewQuality = PreviewQuality.valueOf(a.getString("value"))
            "accent" -> p.accent = if (a.get("value") == JSONObject.NULL) null else a.color("value")
            "defaultLayerDuration" -> p.defaultLayerDuration = a.int("value", 1..60)
            "playbackSpeed" -> p.playbackSpeed = a.int("value", 1..4).also { require(it != 3) }
            "countIn" -> p.countIn = a.int("value", 0..3)
            "homePictureOpacity" -> p.homePictureOpacity = a.int("value", 0..100)
            else -> switches.getValue(key).set(a.getBoolean("value"))
        }
        settings()
    }
}
