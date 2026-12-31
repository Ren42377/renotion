package app.renotion.ui.editor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.renotion.audio.DeviceAudio
import app.renotion.audio.SoundGroup
import app.renotion.audio.SoundShelf
import app.renotion.audio.SoundSort
import app.renotion.audio.SoundView
import app.renotion.audio.shelves
import app.renotion.audio.showsShelfGrid
import app.renotion.audio.sortedSounds
import app.renotion.editor.EditorState
import app.renotion.platform.BackHandler
import app.renotion.ui.export.ExportIcons
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.Presence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.ui.res.stringResource
import app.renotion.R
import app.renotion.ui.HoldName

internal val TilePalettes = listOf(
    0xFF85A776 to 0xFF8C7968, 0xFFE9B96A to 0xFF895060, 0xFFD26E72 to 0xFF772F54, 0xFFB1BD93 to 0xFF4F8F7A,
)

object MusicLibrary {
    var open: (() -> Unit)? = null
}

internal val AudioPermission get() = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
internal fun AudioTab(state: EditorState, modifier: Modifier, library: AddLibrary, active: Boolean) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var openverse by remember { mutableStateOf(false) }
    if (openverse) OpenversePanel(state, true) { openverse = false }
    val scope = LocalEditorScope.current
    var browsing by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var view by remember { mutableStateOf(state.settings.soundView) }
    val query = debounced(search)
    val sorted by produceState(emptyList<DeviceAudio>(), library.audio, view.sort, view.descending) {
        value = withContext(Dispatchers.Default) { library.audio.sortedSounds(view) }
    }
    val shown by produceState(emptyList<DeviceAudio>(), sorted, query) {
        value = withContext(Dispatchers.Default) { sorted.matchSounds(query) }
    }
    val prefs = remember { context.getSharedPreferences("media", Context.MODE_PRIVATE) }
    fun granted() = context.checkSelfPermission(AudioPermission) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var answers by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = granted() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (!ok) prefs.edit().putBoolean("audioRefused", true).apply()
        answers++
        library.audioRevision++
    }
    val blocked = remember(answers, allowed) { !allowed && prefs.getBoolean("audioRefused", false) && activity?.shouldShowRequestPermissionRationale(AudioPermission) != true }
    fun ask() {
        if (blocked) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } else permission.launch(AudioPermission)
    }
    fun add(uris: List<Uri>) {
        if (uris.isEmpty() || state.addingMedia) return
        scope.launch { state.addSounds(context, uris) }
    }
    fun fromFiles() = MediaPicks.openSounds()
    androidx.compose.runtime.LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        library.audioRevision++
        if (!allowed && !prefs.getBoolean("askedAudio", false)) {
            prefs.edit().putBoolean("askedAudio", true).apply()
            permission.launch(AudioPermission)
        }
    }
    val preview = remember { SoundPreview(context) }
    DisposableEffect(Unit) { onDispose { preview.stop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.stop() }

    val tall = LocalSideLibrary.current
    val cell = if (tall) Modifier.fillMaxWidth().height(84.dp) else Modifier.width(88.dp).fillMaxHeight()
    val thumbShape = MaterialTheme.shapes.medium
    Column(modifier) {
        SearchField(search, { search = it }, Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp).fillMaxWidth().height(32.dp), hint = stringResource(R.string.audiotab_search_hint))
        val cells: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit = {
            item(key = "viewAll") { AddActionTile(stringResource(R.string.view_all), ChromeIcons.TemplateTab, cell) { browsing = true } }
            item(key = "files") { AddActionTile(stringResource(R.string.sounds_from_files), TextIcons.Import, cell, onClick = ::fromFiles) }
            item(key = "openverse") {
                AddActionTile("Openverse", app.renotion.ui.home.HomeIcons.Link, cell) { preview.stop(); openverse = true }
            }
            MusicLibrary.open?.let { open ->
                item(key = "music") {
                    AddActionTile(stringResource(R.string.sounds_tab_songs), ChromeIcons.AudioTab, cell) { preview.stop(); open() }
                }
            }
            if (app.renotion.platform.PlatformFeatures.linkFolders) item(key = "folder") {
                AddActionTile(app.renotion.platform.linkFolderLabel(), app.renotion.ui.home.HomeIcons.Folder, cell) {
                    app.renotion.platform.linkMediaFolder()
                }
            }
            item(key = "record") {
                AddActionTile(stringResource(R.string.audio_record), PanelIcons.Mic, cell) { preview.stop(); state.recordOpen = true }
            }
            if (!allowed) item(key = "access", span = { GridItemSpan(maxLineSpan) }) {
                AccessNotice((if (tall) Modifier.fillMaxWidth().height(120.dp) else Modifier.width(168.dp).fillMaxHeight()), blocked, ::ask)
            }
            if (shown.isEmpty() && query.isNotBlank()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                NoMatches(query, R.string.search_no_sounds, if (tall) Modifier.fillMaxWidth().height(84.dp) else Modifier.width(200.dp).fillMaxHeight())
            }
            items(shown, key = { it.uri }) { file ->
                val (top, bottom) = TilePalettes[file.title.hashCode().mod(TilePalettes.size)]
                val playing = preview.uri == file.uri
                Box(
                    cell.clip(thumbShape).background(Brush.verticalGradient(listOf(Color(top), Color(bottom))))
                        .then(if (playing) Modifier.border(2.dp, Am.Accent, thumbShape) else Modifier)
                        .clickable { preview.toggle(file.uri) },
                ) {
                    WaveformArt(file.title.hashCode(), Modifier.align(Alignment.Center).fillMaxWidth().height(24.dp))
                    Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.66f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        Text(file.title, color = Color.White, fontSize = 11.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text(duration(file.durationMs), color = Color.White, fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1)
                    }
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).background(Color.Black.copy(alpha = 0.66f))
                            .clickable(enabled = !state.addingMedia) { add(listOf(Uri.parse(file.uri))) },
                        Alignment.Center,
                    ) {
                        val label = stringResource(R.string.audiotab_add)
                        Icon(ChromeIcons.Plus, label, Modifier.size(16.dp), tint = Color.White)
                        HoldName(label)
                    }
                }
            }
        }
        val grid = Modifier.fillMaxWidth().weight(1f).clipToBounds()
        if (tall) androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            androidx.compose.foundation.lazy.grid.GridCells.Adaptive(84.dp), grid, contentPadding = AddTilePadding,
            horizontalArrangement = Arrangement.spacedBy(AddTileSpacing), verticalArrangement = Arrangement.spacedBy(AddTileSpacing), content = cells,
        ) else LazyHorizontalGrid(
            AtLeastTwo(76.dp), grid, contentPadding = AddTilePadding,
            horizontalArrangement = Arrangement.spacedBy(AddTileSpacing), verticalArrangement = Arrangement.spacedBy(AddTileSpacing), content = cells,
        )
    }
    if (browsing) SoundLibrary(
        library.audio, view, allowed, blocked, preview, state.addingMedia,
        onView = { view = it; state.settings.soundView = it }, onAsk = ::ask, onFiles = ::fromFiles,
        onAdd = { add(listOf(Uri.parse(it.uri))) },
    ) { preview.stop(); browsing = false }
}

@Composable
internal fun AccessNotice(modifier: Modifier, blocked: Boolean, onAsk: () -> Unit, body: Int = R.string.sounds_permission_body, allow: Int = R.string.sounds_permission_allow) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clip(MaterialTheme.shapes.large).background(colors.secondaryContainer).padding(8.dp)) {
        Text(stringResource(body), Modifier.weight(1f), color = colors.onSecondaryContainer,
            style = MaterialTheme.typography.bodySmall, overflow = TextOverflow.Ellipsis)
        Button(onClick = onAsk, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(if (blocked) R.string.camera_open_settings else allow), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SoundLibrary(
    all: List<DeviceAudio>, view: SoundView, allowed: Boolean, blocked: Boolean, preview: SoundPreview, busy: Boolean,
    onView: (SoundView) -> Unit, onAsk: () -> Unit, onFiles: () -> Unit, onAdd: (DeviceAudio) -> Unit, onClose: () -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var shelfKey by remember { mutableStateOf<String?>(null) }
    var sortOpen by remember { mutableStateOf(false) }
    val query = debounced(search)
    val found by soundSearchResults(all, view, query)
    val shelf = found?.second?.firstOrNull { it.key == shelfKey }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler { if (shelfKey != null) shelfKey = null else onClose() }
        Column(Modifier.fillMaxSize().background(Am.Panel).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clickable { if (shelfKey != null) shelfKey = null else onClose() }, Alignment.Center) {
                    Icon(ExportIcons.Back, stringResource(R.string.action_close), Modifier.size(24.dp), tint = Am.OnDark)
                    HoldName(stringResource(R.string.action_close))
                }
                Text(shelf?.let { shelfLabel(it, view.group) } ?: stringResource(R.string.sounds_title), Modifier.weight(1f), color = Am.OnDark, fontSize = 18.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    Row(Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(Am.Field).clickable { sortOpen = true }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(SortLabels.getValue(view.sort)) + " · " + stringResource(orderLabel(view.sort, view.descending)),
                            color = Am.OnDark, fontSize = 13.sp, maxLines = 1)
                        Icon(ExportIcons.ChevronDown, stringResource(R.string.sounds_sort), Modifier.padding(start = 4.dp).size(16.dp), tint = Am.OnDark)
                    }
                    SoundSortMenu(sortOpen, view, onView) { sortOpen = false }
                }
                Box(Modifier.width(8.dp))
            }
            SearchField(search, { search = it }, Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(38.dp), hint = stringResource(R.string.audiotab_search_hint))
            Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 6.dp)) {
                SoundGroup.entries.forEach { group ->
                    val active = group == view.group
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { shelfKey = null; onView(view.copy(group = group)) }, Alignment.Center) {
                        Text(stringResource(GroupLabels.getValue(group)), color = if (active) Am.Accent else Am.OnDarkDim, fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.6f).height(2.dp).background(if (active) Am.Accent else Color.Transparent))
                    }
                }
            }
            val gridState = key(view.group) { rememberLazyGridState() }
            val access: @Composable () -> Unit = {
                AccessNotice(Modifier.fillMaxWidth().height(116.dp).padding(horizontal = 10.dp, vertical = 6.dp), blocked, onAsk)
            }
            val result = found
            val empty = result != null && result.first.isEmpty() && result.second.isEmpty() && (query.isNotBlank() || allowed)
            if (view.group.showsShelfGrid(shelfOpen = shelf != null)) {
                SoundShelfGrid(result?.second.orEmpty(), view.group, Modifier.fillMaxWidth().weight(1f), gridState, header = {
                    if (shelfKey == null) {
                        item(key = "files", span = { GridItemSpan(maxLineSpan) }) { FilesRow(onFiles) }
                        if (!allowed) item(key = "access", span = { GridItemSpan(maxLineSpan) }) { access() }
                    }
                    if (empty) item(key = "none", span = { GridItemSpan(maxLineSpan) }) { SoundLibraryEmpty(query) }
                }) { shelfKey = it.key }
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    if (shelfKey == null) {
                        item(key = "files") { FilesRow(onFiles) }
                        if (!allowed) item(key = "access") { access() }
                    }
                    items(shelf?.sounds ?: result?.first.orEmpty(), key = { it.uri }) { SoundRow(it, preview, busy, onAdd) }
                    if (empty) item(key = "none") { SoundLibraryEmpty(query) }
                }
            }
        }
    }
}

private fun List<DeviceAudio>.matchSounds(query: String) =
    if (query.isBlank()) this else filter { matchesSearch(query, it.title, it.artist, it.name, it.album) }

@Composable
internal fun soundSearchResults(all: List<DeviceAudio>, view: SoundView, query: String) = key(view.group) {
    produceState<Pair<List<DeviceAudio>, List<SoundShelf>>?>(null, all, view, query) {
        value = withContext(Dispatchers.Default) {
            val matching = all.matchSounds(query)
            if (view.group == SoundGroup.Songs) matching.sortedSounds(view) to emptyList()
            else emptyList<DeviceAudio>() to matching.shelves(view)
        }
    }
}

@Composable
internal fun SoundSortMenu(open: Boolean, view: SoundView, onView: (SoundView) -> Unit, onClose: () -> Unit) {
    Presence(open) {
        MenuPopup(DropOrRise, onClose) {
            SoundSort.entries.forEach { sort ->
                MenuRow(stringResource(SortLabels.getValue(sort)), trailing = if (sort == view.sort) PanelIcons.Check else null) {
                    onView(view.copy(sort = sort, descending = if (sort == view.sort) view.descending else sort != SoundSort.Name))
                    onClose()
                }
            }
            MenuRow(stringResource(orderLabel(view.sort, !view.descending)), divider = true) {
                onView(view.copy(descending = !view.descending))
                onClose()
            }
        }
    }
}

internal val SortLabels = mapOf(SoundSort.Name to R.string.sounds_sort_name, SoundSort.Added to R.string.sounds_sort_added, SoundSort.Length to R.string.sounds_sort_length)

internal val GroupLabels = mapOf(
    SoundGroup.Songs to R.string.sounds_tab_songs, SoundGroup.Albums to R.string.sounds_tab_albums,
    SoundGroup.Artists to R.string.sounds_tab_artists, SoundGroup.Folders to R.string.sounds_tab_folders,
)

internal fun orderLabel(sort: SoundSort, descending: Boolean): Int = when (sort) {
    SoundSort.Name -> if (descending) R.string.sounds_order_za else R.string.sounds_order_az
    SoundSort.Added -> if (descending) R.string.sounds_order_newest else R.string.sounds_order_oldest
    SoundSort.Length -> if (descending) R.string.sounds_order_longest else R.string.sounds_order_shortest
}

@Composable
internal fun shelfLabel(shelf: SoundShelf, group: SoundGroup): String = shelf.label.ifEmpty {
    stringResource(when (group) { SoundGroup.Artists -> R.string.sounds_unknown_artist; SoundGroup.Folders -> R.string.sounds_unknown_folder; else -> R.string.sounds_unknown_album })
}

@Composable
private fun FilesRow(onFiles: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onFiles).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(TextIcons.Import, null, Modifier.size(22.dp), tint = Am.Accent)
        Text(stringResource(R.string.sounds_choose_files), Modifier.padding(start = 14.dp).weight(1f), color = Am.Accent, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SoundLibraryEmpty(query: String) {
    if (query.isNotBlank()) NoMatches(query, R.string.search_no_sounds, Modifier.fillMaxWidth().height(96.dp))
    else Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) {
        Text(stringResource(R.string.sounds_empty), Modifier.padding(horizontal = 16.dp), color = Am.OnDarkDim, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SoundRow(file: DeviceAudio, preview: SoundPreview, busy: Boolean, onAdd: (DeviceAudio) -> Unit) {
    val playing = preview.uri == file.uri
    Row(Modifier.fillMaxWidth().height(60.dp).clickable { preview.toggle(file.uri) }.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(if (playing) Am.Accent else Am.Well), Alignment.Center) {
            Icon(if (playing) ChromeIcons.Pause else ChromeIcons.Play, null, Modifier.size(18.dp), tint = if (playing) Am.OnAccent else Am.OnDark)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(file.title.ifBlank { file.name }, color = if (playing) Am.Accent else Am.OnDark, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(file.artist, duration(file.durationMs)).filter { it.isNotBlank() }.joinToString(" · "), color = Am.OnDarkDim, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(52.dp).clickable(enabled = !busy) { onAdd(file) }, Alignment.Center) {
            Icon(ChromeIcons.Plus, stringResource(R.string.audiotab_add), Modifier.size(20.dp), tint = Am.OnDark)
            HoldName(stringResource(R.string.audiotab_add))
        }
    }
}

internal fun duration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(java.util.Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(java.util.Locale.ROOT, s / 60, s % 60)
}

@Composable
internal fun WaveformArt(seed: Int, modifier: Modifier) {
    Canvas(modifier) {
        val gap = 3.dp.toPx()
        var x = gap
        var i = 0
        while (x < size.width - gap) {
            val h = size.height * (0.15f + 0.85f * abs(sin((i + seed % 7) * 0.45f) * sin(i * 0.17f + 1f)))
            drawLine(Color.White.copy(alpha = 0.55f), Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), 1.dp.toPx())
            x += gap; i++
        }
    }
}

internal class SoundPreview(private val context: Context) {
    private var player: MediaPlayer? = null
    var uri by mutableStateOf<String?>(null)
        private set

    fun toggle(next: String) {
        val same = uri == next
        stop()
        if (same) return
        try {
            val nextPlayer = MediaPlayer()
            player = nextPlayer
            nextPlayer.apply {
                setDataSource(context, Uri.parse(next))
                setOnPreparedListener { if (player === it) it.start() }
                setOnCompletionListener { if (player === it) stop() }
                setOnErrorListener { mp, _, _ -> if (player === mp) stop(); true }
                prepareAsync()
            }
            uri = next
        } catch (_: Exception) { stop() }
    }

    fun stop() {
        val current = player
        player = null
        uri = null
        current?.apply {
            setOnPreparedListener(null)
            setOnCompletionListener(null)
            setOnErrorListener(null)
            release()
        }
    }
}
