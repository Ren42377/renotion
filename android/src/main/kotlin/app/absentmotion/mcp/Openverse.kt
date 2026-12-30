package app.absentmotion.mcp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import app.absentmotion.audio.audioDeclaration
import app.absentmotion.editor.*
import app.absentmotion.media.imageDeclaration
import app.absentmotion.model.*
import app.absentmotion.tools.custom.allowedHost
import app.absentmotion.tools.custom.publicAddress
import app.absentmotion.ui.editor.addPicked
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal data class OvAsset(val source: JSONObject, val audio: Boolean) {
    fun field(key: String): String {
        val value = if (source.isNull(key)) "" else source.optString(key).trim()
        // Some indexed Freesound previews still use the old HTTP scheme.
        if (key == "url" && value.startsWith("http://cdn.freesound.org/previews/"))
            return "https://" + value.removePrefix("http://")
        return value
    }
    val id = field("id").also { UUID.fromString(it) }
    val title = field("title").ifEmpty { "Openverse" }.take(160)
    val author = field("creator")
    val license = field("license").lowercase()
    val page = field("foreign_landing_url")
    private val category = field("category").lowercase()
    val type = field("filetype").lowercase().substringAfterLast('/').substringBefore('+').substringBefore(';')
        .removePrefix(".").ifEmpty {
            field("url").substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "")
                .lowercase().takeIf { it in setOf("svg","png","jpg","jpeg","webp","gif","mp3","wav","ogg") }.orEmpty()
        }
    val music = audio && category == "music"
    fun soundEffect(): Boolean {
        if (!audio || category !in setOf("", "sound", "sound_effect")) return false
        val tags = source.optJSONArray("tags")
        val labels = List(tags?.length() ?: 0) { i ->
            tags?.optJSONObject(i)?.optString("name") ?: tags?.optString(i).orEmpty()
        }
        val description = (labels + title).joinToString(" ").lowercase().replace('_',' ').replace('-',' ')
        if (musicHint.containsMatchIn(description)) return false
        if (category == "sound_effect") return true
        // Freesound records often have tags but no category. Do not infer an
        // effect from the user's query, a file extension or the license alone.
        return field("source") == "freesound" && soundHint.containsMatchIn(description)
    }
    private companion object {
        val musicHint = Regex("""\b(music|musical|song|soundtrack|melody|vocals?|instrumental|guitar|piano|chords?|beats?|drums?|bpm|remix|synth|jingle|band|orchestra|singing)\b""")
        val soundHint = Regex("""\b(sfx|fx|foley|sound effects?|ambience|ambiance|field recording|soundscape|room tone|rain|rainfall|thunder|wind|water|waves|forest|birds?|footsteps?|doors?|traffic|whoosh|swoosh|click|explosion|impacts?|applause|typing|nature|fire|machine|thud|rustle|turning pages|paper|spray|walking)\b""")
    }
    val credit = listOf(title, author, page, license.uppercase() + " " + field("license_version"),
        field("license_url"), field("attribution")).filter(String::isNotBlank).distinct().joinToString(" · ")
    val dimensions get() = if (audio) (source.optLong("duration", 0L) / 1000).let { "%d:%02d".format(it / 60, it % 60) }
        else listOf(field("width"), field("height")).filter(String::isNotEmpty).joinToString(" × ")
    fun summary() = json("id" to id, "title" to title, "creator" to author, "license" to license, "format" to type,
        "source" to page, "size" to dimensions, "credit" to credit, "mediaType" to if (audio) "audio" else "image")
}

internal object Openverse {
    private const val API = OV_API
    val images = listOf("Semua", "Foto", "Ilustrasi", "Seni", "SVG", "PNG", "Vector", "Elements",
        "Background", "Texture", "Pattern", "Overlay", "Sticker", "Icon", "Ornament", "Frame", "Abstract", "Landscape", "Paper", "Grunge")
    val sounds = listOf("SFX", "Ambience", "Musik")
    val lengths = listOf("shortest", "short", "medium", "long")
    private val licenses = setOf("cc0", "pdm", "by")
    private val requests = Mutex()
    private val metadata by lazy { android.util.LruCache<String, Pair<Long,String>>(60) }
    private val providers = mutableMapOf<Boolean, List<String>>()
    private val downloads = Array(12) { Mutex() }
    private val thumbs = kotlinx.coroutines.sync.Semaphore(4)
    private val photoTypes = setOf("png", "jpeg", "jpg", "webp", "gif", "svg")
    private fun endpoint(audio: Boolean) = API + if (audio) "audio/" else "images/"

    internal fun query(audio: Boolean, filters: JSONObject): String {
        val category = filters.optString("category", if (audio) "SFX" else "Semua")
        require(category in if (audio) sounds else images)
        val parameters = mutableListOf<String>()
        fun param(k: String, v: String) {
            if (v.isNotBlank()) parameters += k + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }
        var q = filters.optString("query").trim().replace(Regex("""\s+"""), " ")
        val music = audio && category == "Musik"
        if (audio) {
            if (music) param("category", "music")
            if (category == "Ambience") q = "ambience $q"
            if (!music && q.isBlank()) q = "foley"
            val length = filters.optString("length")
            require(length.isBlank() || length in lengths)
            param("length", length)
        } else {
            val native = mapOf("Foto" to "photograph", "Ilustrasi" to "illustration", "Seni" to "digitized_artwork")
            if (category in native) param("category", native.getValue(category))
            else if (category !in listOf("Semua","PNG","SVG","Vector")) q = category.lowercase() + " " + q
            param("extension", when (category) { "PNG" -> "png"; "SVG","Vector" -> "svg"; else -> filters.optString("format") })
            param("aspect_ratio", filters.optString("ratio"))
            param("size", filters.optString("size"))
        }
        val allowed = if (music) setOf("cc0","pdm") else licenses
        val requested = filters.optString("license")
        require(requested.isEmpty() || requested in allowed)
        param("license", requested.ifEmpty { allowed.joinToString(",") })
        val source = filters.optString("source")
        require(!music || source.isBlank() || source == "wikimedia_audio") { "Musik memerlukan verifikasi Wikimedia Commons" }
        param("source", when {
            music -> "wikimedia_audio"
            audio -> source.ifBlank { "freesound" }
            else -> source
        })
        val creator = filters.optString("creator").trim()
        if (creator.isEmpty()) param("q", q.trim().take(200)) else param("creator", creator.take(200))
        param("page_size", "20")
        val page = filters.optInt("page", 1)
        require(page in 1..12) { "Batas halaman Openverse" }
        param("page", page.toString())
        return endpoint(audio) + "?" + parameters.joinToString("&")
    }

    private suspend fun fetch(ctx: Context, link: String, max: Long, out: OutputStream, progress: (Float) -> Unit = {}) {
        val scope = OvAuth.requireSession(ctx).scope
        var url = URL(link)
        var authenticate = ovApi(url)
        var retried = false
        repeat(5) {
            currentCoroutineContext().ensureActive()
            require(url.protocol == "https" && url.userInfo == null && url.port in listOf(-1,443) &&
                allowedHost(url.host.lowercase(), false) != null && InetAddress.getAllByName(url.host).all(::publicAddress)) { "URL tidak didukung" }
            val conn = url.openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 10000
                conn.readTimeout = 15000
                conn.setRequestProperty("User-Agent","AbsentMotion-Ren/1.0 (+https://github.com/Ren42377/absentmotion-ren)")
                authenticate = authenticate && ovApi(url)
                val token = if (authenticate) OvAuth.bearer(ctx,scope) else null
                if (token != null) conn.setRequestProperty("Authorization","Bearer $token")
                val status = conn.responseCode
                if (authenticate) OvAuth.headers(conn,scope)
                when (val code = status) {
                    401 -> {
                        if (token == null) error("Aset memerlukan izin")
                        if (retried) {
                            OvAuth.reject(token,scope)
                            error(OV_LOGIN)
                        }
                        retried = true
                        OvAuth.bearer(ctx,scope,token)
                        return@repeat
                    }
                    in 301..303,307,308 -> {
                        url = URL(url, checkNotNull(conn.getHeaderField("Location")))
                        return@repeat
                    }
                    429 -> {
                        val body = runCatching {
                            conn.errorStream?.bufferedReader()?.use { reader ->
                                val buffer = CharArray(2048)
                                String(buffer, 0, reader.read(buffer).coerceAtLeast(0))
                            }
                        }.getOrNull().orEmpty()
                        val wait = retryDelayMs(conn.getHeaderField("Retry-After"), body)
                        throw OvLimit(System.currentTimeMillis() + wait, if (url.host == "api.openverse.org") "Openverse" else url.host)
                    }
                    200 -> Unit
                    else -> throw java.io.IOException("Sumber tidak tersedia (HTTP $code)")
                }
                val size = conn.contentLengthLong
                require(size <= max) { "File terlalu besar" }
                var count = 0L
                val buffer = ByteArray(65536)
                conn.inputStream.use { input ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        require(count <= max) { "File terlalu besar" }
                        out.write(buffer, 0, n)
                        if (size > 0) progress(count.toFloat() / size)
                    }
                }
                check(OvAuth.account.value.scope == scope) { OV_LOGIN }
                check(count > 0 && (size <= 0 || count == size)) { "Unduhan tidak lengkap" }
                return
            } finally { conn.disconnect() }
        }
        error("Terlalu banyak pengalihan")
    }

    private suspend fun api(ctx: Context, url: String): JSONObject {
        val cacheKey = OvAuth.requireSession(ctx).scope + url
        metadata.get(cacheKey)?.let { if (System.currentTimeMillis() - it.first < 180000) return JSONObject(it.second) }
        val output = ByteArrayOutputStream()
        fetch(ctx,url, 2048L * 1024, output)
        val body = output.toString("UTF-8")
        val data = JSONObject(body)
        metadata.put(cacheKey, System.currentTimeMillis() to body)
        return data
    }

    suspend fun sources(ctx: Context, audio: Boolean) = withContext(Dispatchers.IO) {
        OvAuth.requireSession(ctx)
        requests.withLock {
            providers[audio]?.let { return@withLock it }
            val out = ByteArrayOutputStream()
            fetch(ctx,endpoint(audio) + "stats/", 512000, out)
            val entries = org.json.JSONArray(out.toString("UTF-8"))
            List(entries.length()) { entries.getJSONObject(it).optString("source_name") }
                .filter { it.isNotBlank() }.sorted().also { providers[audio] = it }
        }
    }

    internal fun valid(asset: OvAsset): Boolean {
        if (asset.license !in licenses || asset.source.optBoolean("mature") || !asset.field("url").startsWith("https://")) return false
        if (!asset.audio) return asset.type.isBlank() || asset.type in photoTypes
        return if (asset.music) asset.license in setOf("cc0","pdm") &&
            asset.field("source") == "wikimedia_audio" else asset.soundEffect()
    }

    suspend fun search(context: Context, audio: Boolean, options: JSONObject, cacheOnly: Boolean = false) = withContext(Dispatchers.IO) {
        val url = query(audio, options)
        val scope = OvAuth.requireSession(context).scope
        val cache = OvSearchCache(File(context.cacheDir, "openverse-search/$scope"))
        var note: String? = null
        val response = requests.withLock {
            val now = System.currentTimeMillis()
            cache.find(url, now)?.let {
                note = "Hasil tersimpan · tanpa memakai kuota"
                return@withLock it
            }
            val until = cache.blockedUntil()
            if (cacheOnly && until <= now) return@withContext null
            try {
                if (until > now) throw OvLimit(until, "Openverse")
                api(context,url).also { cache.save(url, it) }
            } catch (e: java.io.IOException) {
                if (e is OvLimit && until <= now) cache.pause(e.until)
                note = "Hasil tersimpan · " + (e.message ?: "Koneksi gagal")
                cache.find(url, now, stale = true) ?: throw e
            }
        }
        results(response, audio, options, note)
    }

    internal fun results(response: JSONObject, audio: Boolean, options: JSONObject, note: String? = null): OvResults {
        val hits = response.getJSONArray("results")
        val page = options.optInt("page", 1)
        val music = options.optString("category") == "Musik"
        val items = (0 until hits.length()).mapNotNull { i ->
            runCatching { OvAsset(hits.getJSONObject(i), audio) }.getOrNull()
                ?.takeIf { valid(it) && (!audio || it.music == music) }
        }
        return OvResults(items, page < minOf(12, response.optInt("page_count", 1)), note)
    }

    suspend fun details(ctx: Context, audio: Boolean, id: String) = withContext(Dispatchers.IO) {
        val key = UUID.fromString(id)
        OvAsset(api(ctx,endpoint(audio) + "$key/"), audio).also { require(it.id == id && valid(it)) }
    }

    // Openverse metadata alone does not establish rights in a recording.
    private suspend fun verifyMusic(ctx: Context, asset: OvAsset) {
        val page = Uri.parse(asset.page)
        require(page.host == "commons.wikimedia.org" && page.path?.startsWith("/wiki/File:") == true &&
            Uri.parse(asset.field("url")).host == "upload.wikimedia.org") { "Rekaman belum terverifikasi" }
        val file = page.path!!.removePrefix("/wiki/")
        val result = api(ctx,"https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2&prop=imageinfo&iiprop=url%7Cextmetadata&titles=" + Uri.encode(file))
        val info = result.getJSONObject("query").getJSONArray("pages").getJSONObject(0).getJSONArray("imageinfo").getJSONObject(0)
        val fields = info.getJSONObject("extmetadata")
        val description = android.text.Html.fromHtml(fields.optJSONObject("Permission")?.optString("value").orEmpty(),
            android.text.Html.FROM_HTML_MODE_LEGACY).toString().lowercase()
        require(info.optString("url") == asset.field("url") &&
            fields.getJSONObject("Copyrighted").optString("value") == "False" &&
            listOf("composition", "recording").all { Regex(it + """\s*[:–-]\s*(public domain|cc0)\b""").containsMatchIn(description) }) {
            "Status domain publik karya dan rekaman belum terverifikasi"
        }
    }

    suspend fun file(ctx: Context, asset: OvAsset, thumb: Boolean = false, progress: (Float) -> Unit = {}): File = withContext(Dispatchers.IO) {
        check(valid(asset))
        require(!thumb || !asset.audio)
        val scope = OvAuth.requireSession(ctx).scope
        if (asset.music) verifyMusic(ctx,asset)
        val link = if (thumb) asset.field("thumbnail").replaceFirst(Regex("^http://"), "https://") else asset.field("url")
        require(link.isNotEmpty())
        val dir = File(ctx.cacheDir, "openverse/$scope").apply { mkdirs() }
        val ext = if (thumb) "thumb" else asset.type.takeIf { it.matches(Regex("[a-z0-9]{2,6}")) } ?: "bin"
        val dest = File(dir, asset.id + "." + ext)
        downloads[(dest.name.hashCode() and Int.MAX_VALUE) % downloads.size].withLock {
            if (!dest.isFile) {
                val tmp = File.createTempFile("ov-", ".part", dir)
                try {
                    val max = if (thumb) 3L else if (asset.audio) 100L else if (ext == "svg") 16L else 40L
                    tmp.outputStream().use { fetch(ctx,link, max * 1024 * 1024, it, progress) }
                    if (ext == "svg") {
                        val svg = tmp.readText()
                        val checked = checkedSvg(svg)
                        if (svg != checked) tmp.writeText(checked)
                    } else if (!asset.audio) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(tmp.path, bounds)
                        require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 100000000L) { "Gambar tidak didukung" }
                    }
                    check(tmp.renameTo(dest))
                } finally { tmp.delete() }
            }
            dest.setLastModified(System.currentTimeMillis())
            var used = 0L
            dir.listFiles()?.filterNot { it.extension == "part" }?.sortedByDescending { it.lastModified() }?.forEach {
                used += it.length()
                if (used > 192L * 1024 * 1024 && it != dest) it.delete()
            }
            dest
        }
    }

    suspend fun preview(context: Context, asset: OvAsset, side: Int): Bitmap = withContext(Dispatchers.IO) {
        require(!asset.audio)
        thumbs.acquire()
        try {
            if (asset.type == "svg") {
                try {
                    val source = file(context, asset)
                    return@withContext renderOpenverseSvg(source.readText(), side)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (asset.field("thumbnail").isBlank()) throw e
                }
            }
            val thumb = (side <= 256 && asset.field("thumbnail").isNotBlank()) || asset.type == "svg"
            val path = try { file(context,asset,thumb).path }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (e is OvLimit || asset.type == "svg" || asset.field("thumbnail").isBlank()) throw e
                file(context,asset,!thumb).path
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > side * 2)
                opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            opts.inJustDecodeBounds = false
            checkNotNull(BitmapFactory.decodeFile(path, opts))
        } finally { thumbs.release() }
    }
}

internal fun Scene.ovCredits(): List<String> {
    val credits = linkedSetOf<String>()
    fun visit(n: XmlNode) {
        n["openverseCredit"]?.let { credits.add(it) }
        n.children.forEach(::visit)
    }
    visit(node)
    return credits.toList()
}

internal suspend fun EditorState.insertOpenverse(context: Context, item: OvAsset, mode: String, valid: () -> Boolean,
    progress: (Float) -> Unit = {}): JSONObject {
    val session = OvAuth.requireSession(context).scope
    val at = frame
    val host = scene
    val group = groupPath
    val file = Openverse.file(context, item, progress = progress)
    val source = Uri.fromFile(file)
    fun checkTarget() = check(session == OvAuth.account.value.scope && valid() && groupPath == group && !gestureOpen && typing == null) { "Editor berubah. Coba lagi." }
    checkTarget()
    val warnings = mutableListOf<String>()
    val background = mode == "background"
    val lib = mode == "element"
    require(!item.audio || mode == "add")
    val startFrame = if (background || lib) 0 else at
    val duration = settings.defaultLayerDuration
    val media = mutableListOf<MediaDeclaration>()
    val elementId = if (lib) store.newId() else projectId
    val created = when {
        item.type == "svg" -> {
            val start = host.frameStart(startFrame)
            val vector = withContext(Dispatchers.Default) {
                importSvg(file.readText(), item.title, host, start, host.endTimeFor(startFrame, duration * 1000))
            }
            warnings.addAll(vector.skipped.map { it.resolve(context) })
            checkNotNull(vector.layer) { "SVG tanpa bentuk yang didukung" }
        }
        item.type == "gif" && !lib && !background -> {
            val before = scene.layers.map { it.id }.toSet()
            oneStep {
                addPicked(context, source, alwaysCopy = true)
                val added = scene.layers.lastOrNull { it.id !in before } ?: error("GIF tidak didukung")
                edit { it.update(added.id) { l -> l.copy(node = l.node.with("openverseCredit", item.credit)) } }
            }
            return json("id" to selectedId.toString())
        }
        else -> {
            val original = checkNotNull(if (item.audio) audioDeclaration(context, source) else imageDeclaration(context, source)) { "Format tidak didukung" }
            val saved = keepCopy(context, settings, store, elementId, original, if (lib) null else host, always = true)
            check(store.inMediaFolder(saved.uri)) { "Gagal menyimpan media" }
            media += saved
            checkNotNull(if (item.audio) host.audioLayer(saved, startFrame) else host.imageLayer(saved, startFrame, duration))
        }
    }
    var layer = created.copy(node = created.node.with("label", item.title).with("openverseCredit", item.credit)
        .with("openverseId", item.id).with("openverseLicense",item.field("license_url")))
    checkTarget()
    if (lib) {
        val element = Scene.create(item.title, host.width, host.height, host.fps, 0).add(layer, media)
        disk { store.save(elementId, Scene(element.node.with("type","element").with("retime","off"))) }
        return json("id" to elementId, "warnings" to warnings)
    }
    if (background) {
        val image = media.firstOrNull()
        if (image != null) {
            val turned = image.orientation == 90 || image.orientation == 270
            val w = if (turned) image.height else image.width
            val h = if (turned) image.width else image.height
            val scale = maxOf(host.width.toFloat()/w, host.height.toFloat()/h) / minOf(host.width.toFloat()/w, host.height.toFloat()/h)
            layer = layer.withTransform("scale", scale, scale)
        }
        layer = layer.withTimes(0, maxOf(host.totalTime, layer.endTime.takeIf { host.totalTime == 0 } ?: 0))
    }
    edit { root -> root.add(layer, media).let { if (background) it.move(layer.id, 0) else it } }
    check(scene.layer(layer.id) != null)
    selectedId = layer.id
    return json("id" to layer.id.toString(), "warnings" to warnings)
}

internal fun Commands.openverseActions() {
    fun JSONObject.audio(): Boolean {
        val type = optString("mediaType", "image")
        require(type in setOf("image","audio"))
        return type == "audio"
    }
    action("openverse.authStatus", "Verified Openverse session state only. Sign in on the device.") {
        OvAuth.session(app).publicInfo()
    }
    action("openverse.quota", "Last observed Openverse request allowance") { OvAuth.requireSession(app).publicInfo() }
    action("openverse.categories", "Optional mediaType image or audio") { if (it.audio()) Openverse.sounds else Openverse.images }
    action("openverse.sources", "Optional mediaType image or audio") { Openverse.sources(app,it.audio()) }
    action("openverse.search", "mediaType image/audio, query, category, source, creator, format, size, ratio, license, length and page") {
        val (items, more, note) = checkNotNull(Openverse.search(app,it.audio(), it))
        json("results" to items.map { item -> item.summary() }, "more" to more, "note" to note)
    }
    action("openverse.details", "mediaType, id from search") { Openverse.details(app,it.audio(), it.getString("id")).summary() }
    action("openverse.credits", "Attribution for current project") { editor(false).project.ovCredits() }
    action("openverse.preview", "Preview image by id. Sound playback requires a user tap.") {
        val item = Openverse.details(app,false,it.getString("id"))
        val bitmap = Openverse.preview(app,item,600)
        val out = ByteArrayOutputStream()
        disk { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        json("png" to Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP), "asset" to item.summary())
    }
    for (mode in listOf("add","background","saveElement")) action("openverse.$mode", "mediaType, id. Only add requested assets.") {
        val s = editor()
        val item = Openverse.details(app,it.audio(),it.getString("id"))
        check(s === editor())
        s.insertOpenverse(app,item,if (mode == "saveElement") "element" else mode,{ app.editor === s }).also {
            if (mode == "saveElement") app.projectsChanged++
        }
    }
}
