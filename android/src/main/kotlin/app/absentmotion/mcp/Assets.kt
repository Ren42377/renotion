package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import app.absentmotion.library.*
import app.absentmotion.fonts.*
import app.absentmotion.export.*
import app.absentmotion.brushes.BrushLibrary
import app.absentmotion.effects.Palettes
import app.absentmotion.ui.editor.panels.readPalette
import app.absentmotion.ui.editor.toolProject
import java.io.File
import kotlinx.coroutines.*

internal fun qrLinks(file: File): JSONObject {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path,bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    val options = BitmapFactory.Options()
    while (maxOf(bounds.outWidth,bounds.outHeight)/options.inSampleSize.coerceAtLeast(1) > ProjectQrMaxSide)
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1)*2
    val bitmap = checkNotNull(BitmapFactory.decodeFile(file.path,options))
    return try {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w*h)
        bitmap.getPixels(pixels,0,w,0,0,w,h)
        json("links" to projectQrLinks(pixels,w,h))
    } finally { bitmap.recycle() }
}

private suspend fun Commands.importArchive(file: File): JSONObject {
    atHome()
    val imported = disk { Importer.forApp(app.applicationContext,app.store).import { file.inputStream() } }
    check(imported.isNotEmpty())
    app.projectsChanged++
    return json("projects" to imported.map { json("id" to it.id,"title" to it.title,"warnings" to it.sections.size,"bundledEffects" to it.bundledEffects.size) })
}

private fun CommunityItem.details() = json("name" to name,"kind" to kind.id,"title" to title,"creator" to creator,
    "description" to description.take(1000),"tags" to tags,"bytes" to bytes,"credit" to credit,"added" to added,
    "manual" to (kind in listOf(CommunityKind.Tool,CommunityKind.Effect,CommunityKind.Theme)))

internal fun Commands.assetActions() {
    action("project.search","query, sort title/size/modified, optional element flag") { a ->
        val query = a.optString("query")
        disk {
            val result = app.store.list(true).filter { it.title.contains(query,true) && (!a.has("element") || it.isElement==a.getBoolean("element")) }
            val sorted = when (a.optString("sort")) {
                "title" -> result.sortedBy { it.title.lowercase() }
                "size" -> result.sortedByDescending { it.sizeBytes }
                else -> result.sortedByDescending { it.modified }
            }
            sorted.map { json("id" to it.id,"title" to it.title,"modified" to it.modified,"element" to it.isElement,
                "size" to it.sizeBytes,"damaged" to it.damaged,"durationMs" to it.durationMs) }
        }
    }
    action("project.duration","durationMs of composition, must include all layers") { a ->
        val s = editor()
        val length = a.int("durationMs",1..86400000)
        require(s.scene.layers.all { it.endTime <= length })
        s.edit { Scene(it.node.with("totalTime",length.toString())) }
    }
    action("project.importLink","Independent Home. Explicitly requested HTTPS project url, including selected link from ren_import qr.") { a ->
        atHome()
        val uri = alightHttps(checkNotNull(projectFileLink(a.getString("url"))))
        require(standardHttps(uri))
        jobs.launch("project.importLink") {
            withProjectLinkFile(uri,app.cacheDir,projectFileHttp(uri), { n,total ->
                if (total>0) progress=n.toFloat()/total
            }) { importArchive(it) }
        }.report()
    }
    action("transfer.prepare","Create a portable project bundle, never send automatically. Optional name, includeAddedEffects") { a ->
        val s = editor()
        val scene = s.project
        val engine = s.engine
        val label = ExportName(a.optString("name",scene.title)).next(ExportKind.Package)
        val config = defaultSettings(ExportKind.Package,scene)
        jobs.launch("transfer.prepare") {
            val result = Exporter(app,engine,MediaStoreExport(app)).export(ExportKind.Package,scene,config,0,label,
                includeAddedEffects=a.optBoolean("includeAddedEffects",true)) { progress=it }
            json("uris" to result.uris.map { it.toString() },"where" to result.where,"sent" to false,"next" to "manual device pairing and send")
        }.report()
    }
    action("device.capabilities","Available storage, video encoders, build and Android device limits") {
        val caps = DeviceCapabilities.of(app)
        caps.load()
        val doc = app.editor?.scene
        json("freeBytes" to app.filesDir.usableSpace, "sdk" to android.os.Build.VERSION.SDK_INT,
            "memoryLimitBytes" to Runtime.getRuntime().maxMemory(),"video" to Container.entries.flatMap { c ->
                videoCodecsFor(c).map { codec ->
                    val setting = ExportSettings(720,30,container=c,codec=codec,audio=AudioSettings(codec=audioCodecsFor(c).first()))
                    json("container" to c.name,"codec" to codec.name,"alpha" to canBeClear(c,codec),
                        "support720p30" to doc?.let { caps.check(setting,it,false).javaClass.simpleName })
                }
            })
    }
    action("community.search","Online catalog. Optional query, kind, tag, offset and limit.") { a ->
        val query = a.optString("query")
        val tag = a.optString("tag")
        val filter = a.optString("kind")
        val items = disk { CommunityClient(app.cacheDir).index().items }.filter { item ->
            (filter.isBlank() || item.kind.id == filter) && (tag.isBlank() || tag in item.tags) &&
                listOf(item.name,item.title,item.creator,item.description,item.tags.joinToString()).any { it.contains(query,true) }
        }
        json("total" to items.size, "items" to items.drop(a.optInt("offset",0)).take(a.optInt("limit",30).coerceIn(1,100)).map { it.details() })
    }
    for (op in listOf("preview","add")) action("community.$op","kind and name from community.search. Add imports a bundle, brush or preset. Other installation remains manual.") { a ->
        val client = CommunityClient(app.cacheDir)
        val item = disk { client.index().items.single { it.name == a.getString("name") && it.kind.id == a.getString("kind") } }
        if (op == "preview") {
            val bytes = disk { client.thumbnail(item) }
            return@action item.details().apply {
                if (bytes != null) put("thumbnail", Base64.encodeToString(bytes,Base64.NO_WRAP))
            }
        }
        require(item.kind in listOf(CommunityKind.Bundle,CommunityKind.Preset,CommunityKind.Brush)) { "manual_installation_required" }
        if (item.kind == CommunityKind.Bundle) atHome()
        jobs.launch("community.add") {
            val file = disk { client.download(item) }
            when (item.kind) {
                CommunityKind.Bundle -> importArchive(file)
                CommunityKind.Preset -> json("id" to disk { addCommunityPreset(file,PresetStore(app),MediaAccess.forApp(app)) })
                CommunityKind.Brush -> {
                    val result = BrushLibrary(app).import(Uri.fromFile(file))
                    json("brushes" to result.brushes.map { it.id },"failed" to result.failures.size)
                }
                else -> error("Manual installation required")
            }
        }.report()
    }
    action("font.search","query, source catalog/device/imported/google/dafont, optional page (1-based). Online sources are explicit.") { a ->
        val q = a.optString("query")
        val page = a.optInt("page",1).coerceIn(1,10000)
        val lib = FontLibrary(app)
        when (a.optString("source","catalog")) {
            "google" -> lib.googleFonts().filter { it.family.contains(q,true) }.drop((page-1)*60).take(60).map { f ->
                json("name" to f.family, "font" to f.nearest(400,false)?.xml,"weights" to f.weights.toList(),"italic" to f.italics.toList()) }
            "dafont" -> daFontSearch(q,page).items.map { json("name" to it.name,"author" to it.author,"license" to it.licence,"slug" to it.slug) }
            else -> disk {
                val fonts = when(a.optString("source")) {
                    "imported" -> lib.importedFonts()
                    "device" -> lib.deviceFonts()
                    else -> FontCatalog.entries.map { it.name }
                }
                fonts.filter { it.family.contains(q,true) }.drop((page-1)*60).take(60).map { json("name" to it.family,"font" to it.xml,"weight" to it.weight,"italic" to it.italic) }
            }
        }
    }
    action("font.axes","font XML ID. Available variable ranges and weight variants") { a ->
        val variants = disk { FontLibrary(app).choices(a.getString("font")) }
        json("weights" to variants.weights.mapKeys { it.key.toString() },"axes" to variants.axes.map { json("name" to it.name,"tag" to it.tag,
            "min" to it.min,"max" to it.max,"default" to it.default) })
    }
    action("font.fetch","Requested Google font XML ID or licensed DaFont slug, approved=true") { a ->
        require(a.optBoolean("approved"))
        val lib = FontLibrary(app)
        if (a.has("slug")) {
            val slug = a.getString("slug").also { require(it.matches(Regex("[a-zA-Z0-9_-]{1,160}"))) }
            val zip = daFontDownload(slug,File(app.cacheDir,"mcp-fonts"))
            try { lib.importAll(Uri.fromFile(zip)).fonts.map { it.xml } } finally { zip.delete() }
        } else {
            val id = FontName.parse(a.getString("font")).xml
            require(lib.resolve(id,download=true)!=null)
            id
        }
    }
    action("palette.extract","mediaIndex, optional name. Extract colors from project image") { a ->
        val doc = editor().scene
        val media = doc.media[a.int("mediaIndex",doc.media.indices)]
        val colors = checkNotNull(disk { readPalette(app,Uri.parse(openableUri(media.uri))) })
        val palette = PaletteLibrary.at(app.filesDir).create(a.optString("name",media.title),colors)
        json("id" to palette.id,"colors" to colors.map { formatColor(it or 0xff000000.toInt()) })
    }
    action("color.sample","x,y in composition pixels, optional layer id for isolated sampling, atMs") { a ->
        val s = editor()
        val scene = if (a.has("id")) Scene(s.scene.node.aloneWith(s.target(a,false).id)) else s.scene
        val temp = File.createTempFile("mcp-color-",".png",app.cacheDir)
        try {
            val scale = minOf(1f,2048f/maxOf(scene.width,scene.height))
            val w = maxOf(1,(scene.width*scale).toInt())
            val h = maxOf(1,(scene.height*scale).toInt())
            check(s.engine.stillPng(scene,a.optInt("atMs",s.timeMs),w,h,temp))
            disk {
                val picture = checkNotNull(BitmapFactory.decodeFile(temp.path))
                try {
                    val pixel = picture.getPixel((a.int("x",0 until scene.width)*scale).toInt().coerceAtMost(w-1),
                        (a.int("y",0 until scene.height)*scale).toInt().coerceAtMost(h-1))
                    json("color" to formatColor(pixel))
                } finally { picture.recycle() }
            }
        } finally { temp.delete() }
    }
    action("video.screenshot","Save selected video frame as picture and add it to project") {
        val s = editor()
        coroutineScope { check(s.screenshotFrame(app,this)) }
        json("id" to s.selectedId?.toString())
    }
}
