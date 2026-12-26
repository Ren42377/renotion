package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import app.absentmotion.ai.AiAction
import app.absentmotion.audio.FxKind
import app.absentmotion.effects.EffectCatalog
import app.absentmotion.export.ExportKind

// Map user operations to registered handlers. Keep conditions separate from
// completeness: a model can be missing even when its action is implemented.
internal val editorCoverage = mapOf(
    "projects" to "project.list project.create project.update project.versions project.restore project.collectMedia project.close project.save project.search project.importLink",
    "sync" to "workspace.open workspace.sync workspace.status workspace.conflicts history.undo history.redo",
    "library" to "template.save template.rename template.delete template.preview template.export preset.save preset.apply preset.applyMany preset.preview preset.export preset.duplicate preset.rename preset.delete element.create element.save element.add element.preview element.export element.unlink element.options element.import",
    "structure" to "layer.add layer.update layer.flags layer.fit layer.outline layer.lock layer.reorder layer.parent selection.align selection.distribute group.create group.mask group.enter group.exit group.ungroup group.frame",
    "timeline" to "timeline.seek timeline.markers timeline.clearMarkers timeline.align timeline.stretch shortcut.run",
    "video" to "media.list media.replace media.relink video.speed video.curve video.remap video.freeze video.reverse video.screenshot crop.get crop.set proxy.create proxy.status proxy.remove",
    "animation" to "animation.list animation.set animation.batch transition.set transition.batch keyframes.get keyframes.set keyframes.edit keyframes.record keyframes.loop easing.list link.set",
    "properties" to "property.get property.list property.set batch.execute expression.validate expression.set expression.batch expression.sample expression.bake controller.add",
    "style" to "style.get style.update style.media palette.list palette.create palette.extract color.sample",
    "drawing" to "drawing.create drawing.get drawing.stroke drawing.fill drawing.erase drawing.smart drawing.remove brush.list brush.presets mask.paint mask.erase mask.cut mask.invert",
    "paths" to "shape.list vector.create vector.get vector.update path.get path.setKeyframes path.setHandles path.addPoint path.updatePoint path.deletePoint path.close",
    "typography" to "font.list font.search font.axes font.fetch text.axes",
    "effects" to "effect.list effect.get effect.describe effect.update effect.reset effect.add effect.remove effect.duplicate effect.move effect.applyMany",
    "rig" to "puppet.list puppet.add puppet.move puppet.update puppet.remove puppet.sway puppet.keyframes model.inspect model.material bone.pose bone.dynamics sprite.list sprite.state sprite.steer physics.colliders",
    "3d" to "camera.depth camera.moves camera.move camera.update light.update model.update layer.coordinates",
    "tracking" to "tracking.get tracking.run tracking.resume face.detect face.track object.track stabilizer.analyze",
    "audio" to "audio.gain audio.effects audio.rack audio.extract beat.analyze beat.markers beat.link beat.clear tts.generate tts.voices",
    "captions" to "ai.autoCaptions subtitle.create subtitle.add subtitle.list subtitle.split subtitle.merge subtitle.delete subtitle.batch subtitle.offset subtitle.animate subtitle.style",
    "tools" to "tool.builtin tool.options tool.compress tool.extract tool.trim tool.merge tool.gif tool.convert tool.framegrab tool.slowmo ai.enhanceImage ai.splitLayers media.download transfer.prepare project.importLink",
    "assets" to "gallery.list gallery.add community.search community.preview community.add backup.create openverse.authStatus openverse.search openverse.add openverse.credits",
    "render" to "preview export.open export.configure export.options export.start export.status export.cancel export.save export.close",
    "jobs" to "job.list job.status job.cancel job.retry",
    "AI" to "ai.models ai.download ai.revert ai.autoCaptions ai.enhanceVideo ai.enhanceImage ai.removeBackground ai.removeVideoBackground ai.smooth ai.reduceNoise ai.removeObject ai.splitLayers"
)

internal val manualFeatures = listOf("screen control","app navigation","microphone capture","hardware camera",
    "Android permissions","endpoint login","device pairing and sending","plugin management","global settings","trust prompts")

internal fun coverageReport(names: Set<String>, catalog: EffectCatalog, query: String): JSONObject {
    val features = editorCoverage.map { (group, required) ->
        val missing = required.split(" ").filterNot { it in names }
        val conditional = group in setOf("AI","tracking","rig","tools","assets","render","audio","captions","video","typography")
        json("feature" to group,"status" to when {
            missing.isNotEmpty() -> "Missing"
            conditional -> "Conditional"
            else -> "Supported"
        },"missing" to missing)
    } + manualFeatures.map { json("feature" to it,"status" to "Manual") }
    val builtIns = catalog.definitions.filterNot { it.isAdded }
    return json("basis" to "registered commands and installed catalogs, not device execution",
        "actionCount" to names.size, "shortcuts" to independentShortcuts.sorted(),
        "features" to features.filter { it.getString("feature").contains(query,true) },
        "effects" to builtIns.size, "unavailableEffects" to builtIns.filterNot { it.available }.map { it.id },
        "shapes" to ShapeCatalog.all.size, "audio" to FxKind.entries.map { it.name },
        "animations" to Animations.InOut.size, "loops" to Animations.Loops.size, "transitions" to TransitionKind.entries.size,
        "exportKinds" to ExportKind.entries.map { it.name }, "ai" to AiAction.entries.map { it.name })
}
