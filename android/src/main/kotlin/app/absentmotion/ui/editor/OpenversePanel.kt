package app.absentmotion.ui.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.absentmotion.editor.EditorState
import app.absentmotion.mcp.*
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.TilePress
import app.absentmotion.ui.theme.pressScale
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
private fun Choice(label: String, active: Boolean = false, enabled: Boolean = true, tap: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Text(label, modifier = Modifier.pressScale(press, TilePress).clip(RoundedCornerShape(9.dp))
        .background(if (active) Am.Accent else Am.Well)
        .clickable(press, LocalIndication.current, enabled = enabled, onClick = tap)
        .padding(horizontal = 12.dp, vertical = 11.dp),
        fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        color = if (!enabled) Am.OnDarkDim else if (active) Am.OnAccent else Am.OnDark)
}

@Composable
private fun FilterButton(name: String, values: List<String>, value: String, choose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Choice(value.ifEmpty { name } + " ▾", value.isNotEmpty()) { open = true }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 300.dp), containerColor = Am.Panel) {
            (listOf("") + values).forEach { item ->
                DropdownMenuItem(text = { Text(item.ifEmpty { "Semua" },color = Am.OnDark) },
                    onClick = { open = false; choose(item) })
            }
        }
    }
}

@Composable
private fun PreviewPicture(asset: OvAsset, large: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    var failure by remember(asset.id,large) { mutableStateOf<String?>(null) }
    var attempt by remember(asset.id,large) { mutableIntStateOf(0) }
    val bitmap by produceState<Bitmap?>(null,asset.id,large,attempt) {
        value = null
        failure = null
        try { value = Openverse.preview(context,asset,if (large) 960 else 180) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { failure = e.message ?: "Preview tidak tersedia" }
    }
    var scale by remember(asset.id) { mutableFloatStateOf(1f) }
    var offset by remember(asset.id) { mutableStateOf(Offset.Zero) }
    Box(modifier.clipToBounds().background(Am.Well), Alignment.Center) {
        val image = bitmap
        if (image == null) {
            if (failure != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (large) failure.orEmpty() else "Preview tidak tersedia",color = Am.OnDarkDim,fontSize = 12.sp, maxLines = 3)
                Choice("Ulangi") { attempt++ }
            }
            else CircularProgressIndicator(Modifier.size(20.dp),color = Am.Accent, strokeWidth = 2.dp)
        } else {
            if ((large || asset.type == "svg") && image.hasAlpha()) Canvas(Modifier.fillMaxSize()) {
                val step = 14.dp.toPx()
                for (x in 0..(size.width / step).toInt()) for (y in 0..(size.height / step).toInt())
                    drawRect(if ((x+y)%2 == 0) Color(0xFF85888E) else Color(0xFFA3A6AD),
                        Offset(x*step,y*step),Size(step,step))
            }
            val view = if (!large) Modifier.fillMaxSize() else Modifier.fillMaxSize().pointerInput(asset.id) {
                detectTransformGestures { _,pan,zoom,_ ->
                    scale = (scale * zoom).coerceIn(1f,8f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
            Image(image.asImageBitmap(),asset.title,view,contentScale = if (large || asset.type == "svg") ContentScale.Fit else ContentScale.Crop)
        }
    }
}

private class AudioSample {
    var active by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
    var position by mutableIntStateOf(0)
    var length by mutableIntStateOf(0)
    private var player: MediaPlayer? = null
    private var pending: Job? = null
    fun release() {
        pending?.cancel()
        player?.release()
        player = null
        active = null
        playing = false
        position = 0
        length = 0
    }
    fun seek(ms: Int) { if (length > 0) { player?.seekTo(ms); position = ms } }
    fun tick() { if (playing) position = player?.currentPosition ?: 0 }
    fun toggle(context: Context, scope: CoroutineScope, asset: OvAsset, error: (String) -> Unit) {
        if (asset.id == active) {
            if (length == 0) return release()
            if (playing) player?.pause() else player?.start()
            playing = !playing
            return
        }
        release()
        active = asset.id
        pending = scope.launch {
            try {
                val file = Openverse.file(context,asset)
                val next = MediaPlayer()
                player = next
                next.setOnPreparedListener {
                    if (it === player) { length = it.duration.coerceAtLeast(1); it.start(); playing = true }
                }
                next.setOnCompletionListener { if (it === player) release() }
                next.setOnErrorListener { mp,_,_ ->
                    if (mp === player) { release(); error("Preview tidak tersedia") }
                    true
                }
                next.setDataSource(file.path)
                next.prepareAsync()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { release(); error(e.message ?: "Preview tidak tersedia") }
        }
    }
}

@Composable
internal fun OpenverseBrowser(state: EditorState, audio: Boolean, account: OvAccount, close: () -> Unit, logout: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sample = remember { AudioSample() }
    DisposableEffect(Unit) { onDispose { sample.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { sample.release() }
    LaunchedEffect(sample.playing) { while (sample.playing) { sample.tick(); delay(200) } }
    val choices = if (audio) Openverse.sounds else Openverse.images
    var category by remember { mutableStateOf(choices.first()) }
    var text by remember { mutableStateOf("") }
    var creator by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf(emptyList<String>()) }
    var filters by remember { mutableStateOf(emptyMap<String,String>()) }
    var detail by remember { mutableStateOf<OvAsset?>(null) }
    var credits by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    val grid = rememberLazyGridState()
    val query = text.trim()
    val current = detail
    val criteria = remember(query, creator, category, filters) {
        JSONObject().apply {
            put(if (creator) "creator" else "query", query)
            put("category",category)
            filters.forEach { (key,value) -> put(key,value) }
        }.toString()
    }
    val picks = remember(criteria, audio) {
        if (audio && query.isEmpty() && !creator && filters.isEmpty()) openversePicks(category) else emptyList()
    }
    var list by remember(criteria) { mutableStateOf(picks) }
    var page by remember(criteria) { mutableIntStateOf(1) }
    var more by remember(criteria) { mutableStateOf(false) }
    var loading by remember(criteria) { mutableStateOf(false) }
    var retry by remember(criteria) { mutableIntStateOf(0) }
    var searched by remember(criteria) { mutableStateOf(false) }
    var sourceError by remember { mutableStateOf<String?>(null) }
    var note by remember(criteria) {
        mutableStateOf(if (picks.isNotEmpty()) "Pilihan CC0" else null)
    }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun search() {
        if (loading) return
        focus.clearFocus()
        page = 1
        retry++
    }
    LaunchedEffect(filter) {
        if (filter && sources.isEmpty()) try { sourceError = null; sources = Openverse.sources(context,audio) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { sourceError = e.message ?: "Sumber tidak tersedia" }
    }
    LaunchedEffect(criteria) {
        sample.release()
        grid.scrollToItem(0)
    }
    LaunchedEffect(criteria,page,retry) {
        more = false
        error = null
        if (retry == 0 && page == 1 && query.isNotBlank()) delay(600)
        loading = true
        try {
            val found = Openverse.search(context, audio, JSONObject(criteria).put("page",page), cacheOnly = false)
                ?: return@LaunchedEffect
            ensureActive()
            list = (if (page == 1) found.items else list + found.items).distinctBy { it.id }
            more = found.more
            note = found.note
            searched = true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Pencarian gagal" }
        finally { loading = false }
    }
    fun back() {
        when {
            job != null -> job?.cancel()
            credits -> credits = false
            detail != null -> { sample.release(); detail = null; error = null }
            else -> close()
        }
    }
    fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Openverse",value))
        android.widget.Toast.makeText(context,"Kredit disalin",android.widget.Toast.LENGTH_SHORT).show()
    }
    fun add(asset: OvAsset, mode: String) {
        if (job != null || state.addingMedia) return
        sample.release()
        error = null
        progress = 0f
        job = scope.launch {
            state.addingMedia = true
            try {
                val result = state.insertOpenverse(context, asset, mode, { isActive }) { progress = it }
                val warning = result.optJSONArray("warnings")?.let { lines ->
                    (0 until lines.length()).joinToString(", ") { lines.getString(it) }
                }.orEmpty()
                if (warning.isNotEmpty() || mode == "element") android.widget.Toast.makeText(context,
                    warning.ifEmpty { "Disimpan ke My Elements" }, android.widget.Toast.LENGTH_LONG).show()
                if (mode != "element") { state.panel = app.absentmotion.editor.EditorPanel.Tools; state.addOpen = false }
                close()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Gagal menambahkan media" }
            finally { state.addingMedia = false; job = null }
        }
    }
    fun play(asset: OvAsset) {
        state.playing = false
        error = null
        sample.toggle(context,scope,asset) { error = it }
    }
    @Composable fun player(asset: OvAsset) {
        val on = sample.active == asset.id
        Choice(if (!on) "▶ Play" else if (sample.playing) "Ⅱ Jeda" else if (sample.length == 0) "Batal" else "▶ Lanjut",
            on, job == null) { play(asset) }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Am.Panel).systemBarsPadding().imePadding().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("‹ Kembali") { back() }
                Text(if (credits) "Kredit" else "Openverse",Modifier.weight(1f),color = Am.OnDark, fontSize = 19.sp,fontWeight = FontWeight.Bold)
                if (current == null && !credits) {
                    Choice("Filter", filter || filters.isNotEmpty()) { filter = !filter }
                    Choice("Kredit") { credits = true; sample.release() }
                }
            }
            error?.let { message ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message,Modifier.weight(1f), color = Am.OnDark, fontSize = 13.sp, maxLines = 3)
                    if (current == null) Choice("Ulangi") { retry++ }
                }
            }
            when {
                credits -> {
                    val all = remember(state.project) { state.project.ovCredits().joinToString("\n\n") }
                    if (all.isNotEmpty()) Choice("Salin kredit",true) { copy(all) }
                    Text(all.ifEmpty { "Belum ada aset Openverse." },Modifier.verticalScroll(rememberScrollState()),color = Am.OnDark)
                }
                current != null -> {
                    val browser = LocalUriHandler.current
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!audio) PreviewPicture(current,true,Modifier.fillMaxWidth().heightIn(min = 160.dp,max = 400.dp).aspectRatio(1.3f))
                        Text(current.title,color = Am.OnDark, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text(listOf(current.author,current.type.uppercase(),current.dimensions,current.license.uppercase(),
                            current.field("filesize").takeIf { it.isNotEmpty() }?.plus(" B").orEmpty()).filter { it.isNotBlank() }.joinToString(" · "), color = Am.OnDarkDim)
                        if (audio) {
                            player(current)
                            if (sample.active == current.id && sample.length > 0) {
                                val position = sample.position.toFloat()
                                val slider = remember(current.id, sample.length) {
                                    SliderState(value = position, trackRange = 0f..sample.length.toFloat())
                                }
                                SideEffect { slider.value = position }
                                Slider(state = slider, onValueChange = {
                                    slider.value = it
                                    sample.seek(it.toInt())
                                })
                                Text(duration(sample.position.toLong()) + " / " + duration(sample.length.toLong()),color = Am.OnDark)
                            }
                        }
                        Text("Periksa lisensi pada sumber asli. Sertakan kredit untuk CC BY.",color = Am.OnDarkDim, fontSize = 13.sp)
                        if (current.music) Text("Hanya karya dan rekaman domain publik terverifikasi.",color = Am.OnDarkDim)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (current.page.startsWith("https://")) Choice("Sumber") { runCatching { browser.openUri(current.page) } }
                            Choice("Salin kredit") { copy(current.credit) }
                        }
                        if (job != null) {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),color = Am.Accent)
                            Choice("Batalkan") { job?.cancel() }
                        } else {
                            Choice("＋ Tambahkan ke timeline", true) { add(current,"add") }
                            if (!audio) {
                                Choice("Simpan ke My Elements") { add(current,"element") }
                                Choice("Gunakan sebagai background") { add(current,"background") }
                            }
                        }
                    }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchField(text,{ text = it },Modifier.weight(1f).height(40.dp),
                            hint = if (creator) "Nama kreator" else if (audio) "Cari suara…" else "Cari gambar dan elemen…",
                            onSearch = ::search)
                        Choice("Cari", true, !loading) { search() }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        choices.forEach { name ->
                            Choice(name,category == name) {
                                category = name
                                filters = filters - "license" - "format"
                                if (name == "Musik") filters = filters - "source"
                            }
                        }
                    }
                    if (filter) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        fun choose(k: String,v: String) { filters = if (v.isEmpty()) filters - k else filters + (k to v) }
                        Choice("Kreator", creator) { creator = !creator }
                        val available = if (category == "Musik") listOf("cc0","pdm") else listOf("cc0","pdm","by")
                        FilterButton("Lisensi",available,filters["license"].orEmpty()) { choose("license",it) }
                        if (audio) FilterButton("Durasi",Openverse.lengths,filters["length"].orEmpty()) { choose("length",it) }
                        else {
                            if (category !in setOf("PNG","Vector","SVG"))
                                FilterButton("Format",listOf("jpg","jpeg","png","webp","svg","gif"),filters["format"].orEmpty()) { choose("format",it) }
                            FilterButton("Ukuran",listOf("small","medium","large"),filters["size"].orEmpty()) { choose("size",it) }
                            FilterButton("Rasio",listOf("square","tall","wide"),filters["ratio"].orEmpty()) { choose("ratio",it) }
                        }
                        if (category != "Musik") FilterButton("Sumber", sources,filters["source"].orEmpty()) { choose("source",it) }
                        Choice("Reset") { filters = emptyMap(); creator = false }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val quota = account.remaining?.let { " · Sisa $it / " + account.limit.orEmpty() }.orEmpty()
                        Text("Terverifikasi$quota",Modifier.weight(1f),color = Am.OnDarkDim,fontSize = 12.sp)
                        Choice("Keluar", enabled = job == null) { sample.release(); logout() }
                    }
                    if (filter) sourceError?.let { Text(it,color = Am.OnDarkDim,fontSize = 12.sp) }
                    note?.let { Text(it, color = Am.OnDarkDim, fontSize = 12.sp) }
                    if (!loading && list.isEmpty() && error == null) Text(when {
                        !searched -> "Menyiapkan hasil…"
                        audio -> "Belum ada audio yang cocok dengan filter dan lisensi ini."
                        else -> "Tidak ada hasil."
                    }, color = Am.OnDarkDim)
                    LazyVerticalGrid(if (audio) GridCells.Fixed(1) else GridCells.Adaptive(106.dp),Modifier.weight(1f),state = grid,
                        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(list,key = { it.id }) { asset ->
                            val press = remember { MutableInteractionSource() }
                            val tile = Modifier.pressScale(press,TilePress).clip(RoundedCornerShape(8.dp)).background(Am.Well)
                                .clickable(press,LocalIndication.current) { if (sample.active != asset.id) sample.release(); detail = asset }
                            if (audio) Row(tile.padding(6.dp),verticalAlignment = Alignment.CenterVertically) {
                                player(asset)
                                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                    Text(asset.title,color = Am.OnDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOf(asset.author,asset.dimensions,asset.license.uppercase()).joinToString(" · "),
                                        color = Am.OnDarkDim,fontSize = 12.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                                }
                                Choice("＋",true) { detail = asset }
                            } else Column(tile) {
                                PreviewPicture(asset,false,Modifier.fillMaxWidth().aspectRatio(1f))
                                Text(asset.type.uppercase() + " · " + asset.license.uppercase(),Modifier.padding(6.dp),color = Am.OnDarkDim,fontSize = 11.sp,maxLines = 1)
                            }
                        }
                        if (more) item(span = { GridItemSpan(maxLineSpan) }) { Choice("Muat lagi") { more = false; page++ } }
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color = Am.Accent)
                }
            }
        }
    }
}
