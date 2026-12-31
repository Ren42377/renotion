package app.renotion.ui.home

import app.renotion.ui.theme.menuItemReveal

import app.renotion.ui.theme.LocalLaunch
import app.renotion.ui.theme.LaunchBounds
import app.renotion.ui.theme.measureLaunch
import app.renotion.ui.theme.enterOnce

import app.renotion.platform.BitmapFactory
import app.renotion.ui.AppDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridIndexed
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import app.renotion.platform.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import app.renotion.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.renotion.library.PresetStore
import app.renotion.model.Scene
import app.renotion.library.SavedPreset
import app.renotion.library.SavedTemplate
import app.renotion.library.TemplateStore
import app.renotion.ui.editor.LocalTablet
import app.renotion.ui.editor.LocalWide
import app.renotion.ui.editor.NoMatches
import app.renotion.ui.editor.matchesSearch
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.Motion
import app.renotion.ui.theme.enterFade
import app.renotion.ui.theme.withUiFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import app.renotion.R
import app.renotion.ui.HoldName

private val Grey get() = Am.HomeDim
private val FactText get() = Am.HomeDim

@Composable
fun TemplatesTab(version: Int, onTemplate: (String) -> Unit, onProject: (Scene) -> Unit, modifier: Modifier = Modifier, query: String = "", engine: (() -> app.renotion.engine.EngineThread)? = null, presetsOnly: Boolean = false, bottomPadding: Dp = 0.dp, topPadding: Dp = 0.dp) {
    val context = LocalContext.current
    val templates = remember { TemplateStore(context) }
    val presets = remember { PresetStore(context) }
    val scope = rememberCoroutineScope()
    var sub by rememberSaveable { mutableIntStateOf(if (presetsOnly) 1 else 0) }
    var rev by remember { mutableIntStateOf(0) }
    val (savedTemplates, savedPresets, shownTemplates, shownPresets) = rememberTemplateLists(templates, presets, version, rev, query)
    var menu by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletingName by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<Int, () -> Unit>?>(null) }
    val seenCards = remember { mutableSetOf<Any>() }
    val wide = LocalWide.current || LocalTablet.current || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600

    val scrub = remember { PanelScrub() }
    val scrollTabs = app.renotion.platform.PlatformFeatures.desktop && topPadding > 0.dp && !presetsOnly &&
        (if (sub == 0) shownTemplates.isNotEmpty() else shownPresets.isNotEmpty())
    val tabs: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = if (scrollTabs) 0.dp else 16.dp)) {
            Spacer(Modifier.height(if (wide) 8.dp else 24.dp))
            if (!app.renotion.platform.PlatformFeatures.desktop) {
                GlassSegmentedSelector(listOf(stringResource(R.string.template_my_templates), stringResource(R.string.template_my_presets)),
                    sub, { sub = it; menu = null }, onScrub = scrub::bind)
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SubChip(stringResource(R.string.template_my_templates), sub == 0) { sub = 0; menu = null }
                SubChip(stringResource(R.string.template_my_presets), sub == 1) { sub = 1; menu = null }
            }
            Spacer(Modifier.height(13.dp))
        }
    }
    Column(modifier.fillMaxSize()) {
        if (presetsOnly) {
            Spacer(Modifier.height(8.dp))
            PresetTools(savedPresets.isNotEmpty()) { rev++ }
            Spacer(Modifier.height(13.dp))
        } else if (!scrollTabs) {
            Spacer(Modifier.height(topPadding))
            tabs()
        }
        ScrubPages(scrub, sub, 2, Modifier.weight(1f).fillMaxWidth()) { section ->
            if (section == 0) {
                if (savedTemplates.isEmpty()) EmptyText(stringResource(R.string.template_none), bottomPadding)
                else if (shownTemplates.isEmpty()) NoMatches(query, R.string.search_no_templates, Modifier.fillMaxWidth().padding(top = 120.dp), Am.Navy, 17.sp)
                val templateCard: @Composable (SavedTemplate, Modifier) -> Unit = { t, itemModifier ->
                    TemplateCard(
                        t, menu == t.id, { menu = if (it) t.id else null }, { onTemplate(t.id) },
                        onProject = { menu = null; onProject(t.scene) },
                        onRename = { menu = null; renaming = t.id to t.title },
                        onDelete = { menu = null; deletingName = t.title; confirm = R.string.template_delete_template to { scope.launch { withContext(Dispatchers.IO) { templates.delete(t.id) }; rev++ } } },
                        modifier = itemModifier,
                    )
                }
                LazyVerticalGrid(
                    if (wide) GridCells.Adaptive(312.dp) else GridCells.Fixed(1), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (scrollTabs) topPadding else 24.dp, bottom = 28.dp + bottomPadding),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (scrollTabs) item(span = { GridItemSpan(maxLineSpan) }) {
                        Column { tabs(); Spacer(Modifier.height(24.dp)) }
                    }
                    gridIndexed(shownTemplates, key = { _, t -> t.id }) { index, t -> templateCard(t, Modifier.enterOnce(seenCards, t.id, index).animateItem(fadeInSpec = Motion.fast(), placementSpec = Motion.enter(), fadeOutSpec = Motion.exit())) }
                }
            } else {
                if (savedPresets.isEmpty()) EmptyText(stringResource(R.string.template_no_presets), bottomPadding)
                else if (shownPresets.isEmpty()) NoMatches(query, R.string.search_no_presets, Modifier.fillMaxWidth().padding(top = 120.dp), Am.Navy, 17.sp)
                Column(Modifier.fillMaxSize()) {
                    val deletePresets: @Composable () -> Unit = {
                        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = if (scrollTabs) 0.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                stringResource(R.string.delete_all), Modifier.clickable { deletingName = null; confirm = R.string.template_delete_all_presets to { scope.launch { withContext(Dispatchers.IO) { presets.deleteAll() }; rev++ } } }.padding(vertical = 12.dp),
                                color = Am.Navy, fontSize = 15.sp,
                            )
                        }
                    }
                    if (!scrollTabs && savedPresets.isNotEmpty()) deletePresets()
                    val presetCard: @Composable (SavedPreset, Modifier) -> Unit = { p, itemModifier ->
                        Card(itemModifier.heightIn(min = 96.dp), onClick = null) {
                            Box(Modifier.padding(8.dp).size(80.dp).clip(RoundedCornerShape(8.dp)).checkerboard(5.dp)) {
                                rememberPresetPicture(p, engine, PresetPreview.media.takeIf { presetsOnly })?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                            }
                            Text(p.title, Modifier.weight(1f).padding(start = 8.dp), color = Am.Navy, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Menu(
                                menu == p.id, { menu = if (it) p.id else null },
                                stringResource(R.string.rename) to HomeIcons.Pencil to { menu = null; renaming = p.id to p.title },
                                stringResource(R.string.delete) to HomeIcons.Delete to { menu = null; deletingName = p.title; confirm = R.string.template_delete_preset to { scope.launch { withContext(Dispatchers.IO) { presets.delete(p.id) }; rev++ } } },
                                stringResource(R.string.export_title) to HomeIcons.Export to { menu = null; app.renotion.ui.export.PresetSharing.preset = p },
                            )
                        }
                    }
                    LazyVerticalGrid(
                        if (wide) GridCells.Adaptive(312.dp) else GridCells.Fixed(1), Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (scrollTabs) topPadding else 12.dp, bottom = 28.dp + bottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (scrollTabs) item(span = { GridItemSpan(maxLineSpan) }) {
                            Column { tabs(); deletePresets(); Spacer(Modifier.height(12.dp)) }
                        }
                        gridItems(shownPresets, key = { it.id }) { presetCard(it, Modifier.animateItem(fadeInSpec = Motion.fast(), placementSpec = Motion.enter(), fadeOutSpec = Motion.exit())) }
                    }
                }
            }
        }
    }
    renaming?.let { (id, title) ->
        RenameDialog(
            title, onDone = { name ->
                val template = sub == 0
                scope.launch {
                    val renamed = renameTemplateOrPreset(templates, presets, template, id, name)
                    if (!renamed) app.renotion.platform.Toast.makeText(context, context.getString(R.string.template_rename_failed), app.renotion.platform.Toast.LENGTH_SHORT).show()
                    rev++
                }
                renaming = null
            }, onDismiss = { renaming = null },
        )
    }
    confirm?.let { (title, action) ->
        AppDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(title), color = Am.Navy) },
            dismissButton = { DialogPill(stringResource(R.string.cancel), primary = false) { confirm = null } },
            destructive = true,
            text = { RemovalDetails(deletingName) },
            confirmButton = { DeleteButton(when (title) {
                R.string.template_delete_template -> R.string.confirm_remove_template
                R.string.template_delete_preset -> R.string.confirm_remove_preset
                else -> R.string.delete_all
            }) { confirm = null; action() } },
            containerColor = Am.Card,
        )
    }
}

@Composable
private fun EmptyText(text: String, bottomPadding: Dp) {
    Box(Modifier.fillMaxSize().padding(bottom = bottomPadding).enterFade()) {
        Text(text, Modifier.align(Alignment.TopCenter).padding(top = 180.dp), color = Am.Navy, fontSize = 24.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SubChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(text) }, modifier = Modifier.heightIn(min = 48.dp),
        leadingIcon = if (selected) ({ Icon(painterResource(R.drawable.symbol_check), null, Modifier.size(18.dp)) }) else null,
    )
}

@Composable
private fun Card(modifier: Modifier, onClick: (() -> Unit)?, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        modifier.padding(bottom = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

@Composable
private fun TemplateCard(
    t: SavedTemplate, menuOpen: Boolean, onMenu: (Boolean) -> Unit, onOpen: () -> Unit,
    onProject: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier,
) {
    val scene = t.scene
    val ratio = aspectName(scene.width, scene.height)
    val launch = LocalLaunch.current
    val source = remember { LaunchBounds() }
    Card(modifier.heightIn(min = 96.dp).measureLaunch(source), { launch.capture(source); onOpen() }) {
        Box(Modifier.padding(8.dp).size(80.dp).clip(RoundedCornerShape(8.dp)).checkerboard(5.dp)) {
            val limit = with(LocalDensity.current) { 80.dp.roundToPx().coerceAtLeast(1) }
            rememberFileBitmap(t.thumbnail, t.modified, limit)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            DurationBadge(scene.totalTime)
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
            Text(t.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row {
                Fact(if (ratio != null) HomeIcons.Aspect else HomeIcons.Resolution, ratio ?: "${scene.width}x${scene.height}")
                if (ratio != null) Fact(HomeIcons.Resolution, "${minOf(scene.width, scene.height)}p")
            }
            Spacer(Modifier.height(4.dp))
            Row { Fact(HomeIcons.FrameRate, "${scene.fps}fps") }
        }
        Menu(
            menuOpen, onMenu,
            stringResource(R.string.template_open_as_project) to HomeIcons.Select to onProject,
            stringResource(R.string.rename) to HomeIcons.Pencil to onRename,
            stringResource(R.string.delete) to HomeIcons.Delete to onDelete,
        )
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(Modifier.widthIn(min = 85.dp).heightIn(min = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = Grey)
        Spacer(Modifier.width(6.dp))
        Text(text, color = FactText, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun Menu(open: Boolean, onOpen: (Boolean) -> Unit, vararg rows: Pair<Pair<String, ImageVector>, () -> Unit>) {
    Box {
        Box(Modifier.size(48.dp).clickable { onOpen(true) }, contentAlignment = Alignment.Center) {
            Icon(HomeIcons.More, stringResource(R.string.home_more), Modifier.size(24.dp), tint = Grey)
            HoldName(stringResource(R.string.home_more))
        }
        Box(Modifier.matchParentSize()) {
            RefMenu(open, { onOpen(false) }, Am.Card, RoundedCornerShape(14.dp), Modifier.width(246.dp)) {
                for ((label, action) in rows) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).menuItemReveal().clickable(onClick = action).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label.first, Modifier.weight(1f), color = Am.HomeInk, fontSize = 16.sp)
                        Icon(label.second, null, Modifier.size(24.dp), tint = Am.HomeInk)
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberPresetPicture(preset: SavedPreset, engine: (() -> app.renotion.engine.EngineThread)?, on: app.renotion.model.MediaDeclaration? = null): ImageBitmap? {
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, preset, engine != null, on) {
        value = engine?.let { make ->
            try {
                withContext(Dispatchers.IO) { decodeCommunityThumb(app.renotion.library.presetCardPicture(context, preset, make(), on)) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        }
    }
    return picture
}

@Composable
internal fun rememberFileBitmap(file: File?, key: Any?, limit: Int = 512): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(null, file, key, limit) {
        value = file?.let { withContext(Dispatchers.IO) { decodeThumbnail(it, limit) } }
    }
    return bitmap
}

internal fun decodeThumbnail(file: File, limit: Int = 512): ImageBitmap? = try {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
    else BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = app.renotion.media.pictureSample(maxOf(bounds.outWidth, bounds.outHeight), limit) })?.asImageBitmap()
} catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

@Composable
private fun RenameDialog(title: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(title) }
    AppDialog(
        onDismissRequest = onDismiss, title = { Text(stringResource(R.string.rename), color = Am.Navy) },
        text = {
            BasicTextField(
                text, { text = it }, Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Am.HomeBg).padding(12.dp),
                textStyle = TextStyle(color = Am.Navy, fontSize = 16.sp).withUiFont(), singleLine = true, cursorBrush = SolidColor(Am.Navy),
            )
        },
        confirmButton = { DialogPill(stringResource(R.string.done)) { onDone(text.ifBlank { title }) } },
        dismissButton = { DialogPill(stringResource(R.string.cancel), primary = false, onClick = onDismiss) },
        containerColor = Am.Card,
    )
}

internal data class TemplateLists(
    val templates: List<SavedTemplate>,
    val presets: List<SavedPreset>,
    val shownTemplates: List<SavedTemplate>,
    val shownPresets: List<SavedPreset>,
)

@Composable
internal fun rememberTemplateLists(templates: TemplateStore, presets: PresetStore, version: Int, rev: Int, query: String): TemplateLists {
    val savedTemplates by produceState(emptyList<SavedTemplate>(), version, rev) { value = withContext(Dispatchers.IO) { templates.list() } }
    val savedPresets by produceState(emptyList<SavedPreset>(), version, rev, app.renotion.ui.export.PresetSharing.revision) { value = withContext(Dispatchers.IO) { presets.list() } }
    val shownTemplates = remember(savedTemplates, query) { savedTemplates.filter { matchesSearch(query, it.title) } }
    val shownPresets = remember(savedPresets, query) { savedPresets.filter { matchesSearch(query, it.title) } }
    return TemplateLists(savedTemplates, savedPresets, shownTemplates, shownPresets)
}

internal suspend fun renameTemplateOrPreset(templates: TemplateStore, presets: PresetStore, template: Boolean, id: String, name: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching { if (template) templates.rename(id, name) else presets.rename(id, name) }.isSuccess
    }
