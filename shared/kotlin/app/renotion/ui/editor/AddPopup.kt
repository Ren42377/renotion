package app.renotion.ui.editor

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import app.renotion.ui.home.GlassSegmentedSelector

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture

import app.renotion.platform.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import app.renotion.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.renotion.library.SavedTemplate
import app.renotion.library.TemplateStore
import app.renotion.ui.home.EmbedRequest
import app.renotion.ui.home.rememberFileBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import app.renotion.editor.EditorState
import app.renotion.editor.addShape
import app.renotion.editor.addText
import app.renotion.editor.startFreehand
import app.renotion.editor.startVectorDrawing
import app.renotion.model.ShapeCatalog
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.softShadow
import app.renotion.ui.theme.animatedColor
import app.renotion.ui.editor.panels.buttonLabel
import app.renotion.ui.theme.Motion
import app.renotion.ui.theme.Swap
import app.renotion.ui.theme.TilePress
import app.renotion.ui.home.PanelScrub
import app.renotion.ui.home.ScrubPages
import app.renotion.ui.theme.pressScale
import app.renotion.ui.tutorial.tutorialTarget
import app.renotion.ui.tutorial.tutorialGuard
import androidx.compose.foundation.LocalIndication
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import app.renotion.R
import app.renotion.ui.HoldName

internal val AddTilePadding = PaddingValues(8.dp)
internal val AddTileSpacing = 6.dp

@Composable
internal fun AddActionTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    toolLabel: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = animatedColor(if (active) colors.onSecondaryContainer else colors.onSurface)
    val container = animatedColor(if (active) colors.secondaryContainer else colors.surfaceContainerHigh)
    val press = remember { MutableInteractionSource() }
    Column(
        modifier.tutorialGuard().pressScale(press, TilePress).clip(MaterialTheme.shapes.medium)
            .background(container).clickable(press, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else DimAlpha).padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        if (toolLabel && !app.renotion.platform.PlatformFeatures.desktop) {
            Text(label, color = tint, style = MaterialTheme.typography.labelMedium, lineHeight = 1.2.em,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(8.sp, 12.sp, .5.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        } else Text(label, color = tint, style = MaterialTheme.typography.labelMedium, maxLines = 3,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

internal val AddPopupHeight = 244.dp

private val PopupBar get() = Am.Button
private val TabShadow = Color.Black.copy(alpha = 0.55f)
private val DotIdle get() = Am.Caption
private val Disc get() = Am.Panel

@Composable
fun AddButton(state: EditorState, modifier: Modifier = Modifier) {
    if (!app.renotion.platform.PlatformFeatures.desktop) {
        val colors = androidx.compose.material3.MaterialTheme.colorScheme
        Box(modifier.size(73.dp).tutorialGuard(), contentAlignment = Alignment.Center) {
            androidx.compose.material3.FloatingActionButton(
                onClick = { state.addOpen = true },
                modifier = Modifier.softShadow(5.dp, androidx.compose.material3.MaterialTheme.shapes.large),
                elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                shape = androidx.compose.material3.MaterialTheme.shapes.large,
                containerColor = if (Am.editorIsLight) colors.primary else Am.DarkFab,
                contentColor = if (Am.editorIsLight) colors.onPrimary else Color.White,
            ) {
                val label = stringResource(R.string.add_layer)
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.symbol_add), label)
                    HoldName(label)
                }
            }
        }
        return
    }
    val press = remember { MutableInteractionSource() }
    Box(modifier.size(73.dp).tutorialGuard().clickable(interactionSource = press, indication = null) { state.addOpen = true }, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(47.dp).pressScale(press).shadow(4.dp, CircleShape).background(Disc, CircleShape).border(1.8.dp, Am.Accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(ChromeIcons.Plus, stringResource(R.string.add_layer), Modifier.size(24.dp), tint = Am.Accent)
        }
        HoldName(stringResource(R.string.add_layer))
    }
}

private class Tab(@StringRes val label: Int, val icon: ImageVector)

private val Tabs = listOf(
    Tab(R.string.add_tab_shape, ChromeIcons.ShapeTab), Tab(R.string.add_tab_media, ChromeIcons.MediaTab), Tab(R.string.add_tab_audio, ChromeIcons.AudioTab),
    Tab(R.string.add_tab_object_asset, ChromeIcons.ObjectTab), Tab(R.string.add_tab_template, ChromeIcons.TemplateTab),
    Tab(R.string.add_tab_tools, app.renotion.ui.home.HomeIcons.ToolsTab),
)

@Composable
internal fun AddPopup(state: EditorState, modifier: Modifier = Modifier, library: AddLibrary, side: (@Composable (content: @Composable () -> Unit, rail: @Composable () -> Unit) -> Unit)? = null) {
    var selectedTab by remember { mutableIntStateOf(0) }
    BackHandler(side == null && state.addOpen && state.toolOpen == 0) { state.addOpen = false }
    if (side != null) {
        side({
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(42.dp).background(PopupBar), Alignment.Center) {
                    Text(stringResource(Tabs[selectedTab].label), color = Am.OnDark, fontSize = 15.sp, maxLines = 1)
                    if (selectedTab == 1) MediaPickBar(state, library)
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalSideLibrary provides true) {
                    AddCategoryContent(selectedTab, state, library, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(PopupBar)) {
                val railScroll = androidx.compose.foundation.rememberScrollState()
                Column(Modifier.fillMaxSize().scrollShade(railScroll.canScrollBackward, railScroll.canScrollForward).verticalScroll(railScroll)) {
                    Column(Modifier.fillMaxWidth().heightIn(min = this@BoxWithConstraints.maxHeight), Arrangement.SpaceBetween) {
                        val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                        Column(Modifier.padding(top = 4.dp).railSlide(Tabs.size, 58.dp) { i ->
                            if (i != selectedTab) {
                                selectedTab = i
                                if (state.settings.vibration) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick)
                            }
                        }) {
                            Tabs.forEachIndexed { i, tab -> TabButton(tab, active = i == selectedTab, enabled = true, Modifier.fillMaxWidth().height(48.dp), rail = true) { selectedTab = i } }
                        }
                        QuickBar(state, Modifier.fillMaxWidth(), close = false)
                    }
                }
            }
        }
        return
    }
    val phone = !app.renotion.platform.PlatformFeatures.desktop
    val colors = MaterialTheme.colorScheme
    val scrub = remember { PanelScrub() }
    Row(modifier.clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(if (phone) colors.surface else PopupBar)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(if (phone) 62.dp else 48.dp)) {
                val tabWidth = ((maxWidth - 12.dp) / Tabs.size).coerceAtLeast(48.dp)
                val scroll = androidx.compose.foundation.rememberScrollState()
                if (phone) {
                    GlassSegmentedSelector(
                        Tabs.map { stringResource(it.label) }, selectedTab, { selectedTab = it },
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp).tutorialGuard(),
                        icons = Tabs.map { androidx.compose.ui.graphics.vector.rememberVectorPainter(it.icon) },
                        onScrub = scrub::bind, iconOnly = true,
                    )
                } else Row(Modifier.fillMaxHeight().scrollShade(scroll.canScrollBackward, scroll.canScrollForward, vertical = false, depth = 36.dp).horizontalScroll(scroll).padding(start = 6.dp)) {
                    Tabs.forEachIndexed { i, tab -> TabButton(tab, active = i == selectedTab, enabled = true, Modifier.width(tabWidth).tutorialTarget(if (i == 1) "add_tab_media" else if (i == 2) "add_tab_audio" else null)) { selectedTab = i } }
                }
                if (selectedTab == 1) MediaPickBar(state, library)
            }
            val body = Modifier.weight(1f).fillMaxWidth()
                .then(if (phone) Modifier.padding(start = 6.dp, bottom = 5.dp).clip(RoundedCornerShape(14.dp)) else Modifier)
                .background(if (phone) colors.surfaceContainer else Am.Panel)
            AddCategoryContent(selectedTab, state, library, body, scrub)
        }
        QuickBar(state, Modifier.width(64.dp).fillMaxHeight().then(
            if (phone) Modifier.padding(4.dp).clip(RoundedCornerShape(16.dp)).background(Am.Button) else Modifier
        ))
    }
}

internal const val CategoryExitMs = 100
internal const val CategoryEnterMs = 240

internal fun categoryTranslation(progress: Float, entering: Boolean) =
    (if (entering) 28f else 12f) * (1f - progress.coerceIn(0f, 1f))

@Composable
private fun AddCategoryContent(requested: Int, state: EditorState, library: AddLibrary, modifier: Modifier, scrub: PanelScrub = remember { PanelScrub() }) {
    if (app.renotion.platform.PlatformFeatures.desktop) {
        Swap(requested, modifier, rise = 0.dp) { TabPage(requested, state, library) }
        return
    }
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var visible by remember { mutableIntStateOf(requested) }
    val opacity = remember { Animatable(1f) }
    val offset = remember { Animatable(0f) }
    val dragging = scrub.reader != null
    LaunchedEffect(requested, dragging) {
        if (dragging) {
            visible = requested
            opacity.snapTo(1f)
            offset.snapTo(0f)
            return@LaunchedEffect
        }
        // Cancelling either phase keeps the current position and opacity for the next request.
        if (requested != visible) {
            val exit = tween<Float>((CategoryExitMs * opacity.value).toInt())
            coroutineScope {
                launch { offset.animateTo(offset.value + categoryTranslation(0f, false), exit) }
                opacity.animateTo(0f, exit)
            }
            offset.snapTo(categoryTranslation(0f, true))
            visible = requested
        }
        val enter = tween<Float>((CategoryEnterMs * (1f - opacity.value)).toInt(), easing = Motion.EaseOut)
        launch { offset.animateTo(0f, enter) }
        opacity.animateTo(1f, enter)
    }
    ScrubPages(scrub, visible, Tabs.size, modifier) { page ->
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = opacity.value
            translationY = offset.value.dp.toPx()
        }.tutorialTarget(when (visible) { 1 -> "add_media"; 2 -> "add_audio"; else -> null })
            .pointerInput(requested, visible) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (scrub.reader != null || requested != visible || opacity.value < .9f) e.changes.forEach { it.consume() }
                    }
                }
            }) {
            saved.SaveableStateProvider(page) { TabPage(page, state, library, active = !dragging && page == requested) }
        }
    }
}

internal val SideRailWidth = 64.dp
internal val LocalSideLibrary = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun TabPage(tab: Int, state: EditorState, library: AddLibrary, active: Boolean = true) {
    when (tab) {
        0 -> ShapePages(state, Modifier.fillMaxSize())
        1 -> MediaTab(state, Modifier.fillMaxSize(), library, active)
        2 -> AudioTab(state, Modifier.fillMaxSize(), library, active)
        3 -> ObjectPage(state, Modifier.fillMaxSize())
        4 -> TemplatePage(state, Modifier.fillMaxSize())
        5 -> ProjectToolsGrid(state, Modifier.fillMaxSize())
    }
}

internal fun Modifier.railSlide(count: Int, step: androidx.compose.ui.unit.Dp, pick: (Int) -> Unit): Modifier = pointerInput(count, step) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
        var released = false
        val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val change = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    released = true
                    return@withTimeoutOrNull Unit
                }
            }
        } == null && !released
        if (!held) return@awaitEachGesture
        val size = step.toPx()
        pick((down.position.y / size).toInt().coerceIn(0, count - 1))
        while (true) {
            val change = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            change.consume()
            if (!change.pressed) break
            pick((change.position.y / size).toInt().coerceIn(0, count - 1))
        }
    }
}

@Composable
private fun TabButton(tab: Tab, active: Boolean, enabled: Boolean, modifier: Modifier, rail: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val target = if (active) colors.onSecondaryContainer else Am.OnDark
    val faded by androidx.compose.animation.animateColorAsState(target, Motion.fast(), label = "tab tint")
    val tint = faded
    val press = remember { MutableInteractionSource() }
    if (!rail) {
        val label = stringResource(tab.label)
        Box(modifier.tutorialGuard().fillMaxHeight().pressScale(press, TilePress)
            .clip(CircleShape).background(animatedColor(if (active) colors.secondaryContainer else Color.Transparent))
            .selectable(active, press, LocalIndication.current, enabled, Role.Tab, onClick),
            contentAlignment = Alignment.Center) {
            Icon(tab.icon, label, Modifier.size(24.dp), tint = faded)
            HoldName(label)
        }
        return
    }
    val tap = Modifier.clickable(press, null, enabled = enabled, onClick = onClick).pressScale(press, TilePress)
    Column(
        modifier.tutorialGuard().fillMaxHeight().alpha(if (enabled) 1f else DimAlpha)
            .clip(MaterialTheme.shapes.medium)
            .background(if (active) colors.secondaryContainer else Color.Transparent)
            .then(tap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(4.dp))
        Icon(tab.icon, null, Modifier.size(22.dp), tint = tint)
        Spacer(Modifier.height(3.dp))
        Text(
            stringResource(tab.label), Modifier.fillMaxWidth().padding(horizontal = 2.dp), color = tint,
            fontSize = 9.sp, lineHeight = 10.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2,
        )
    }
}

@Composable
private fun ShapePages(state: EditorState, modifier: Modifier) = androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
    val rows = ((maxHeight - 24.dp) / 52.dp).toInt().coerceAtLeast(1)
    val columns = ((maxWidth - 12.dp + 4.dp) / 49.dp).toInt().coerceAtLeast(1)
    val cell = ((maxWidth - 12.dp - 4.dp * (columns - 1)) / columns).coerceIn(1.dp, 52.dp)
    val pages = ShapeCatalog.all.chunked(rows * columns)
    val pager = rememberPagerState { pages.size }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, verticalAlignment = Alignment.Top) { page ->
            Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), Arrangement.spacedBy(4.dp)) {
                for (row in pages.getOrElse(page) { emptyList() }.chunked(columns)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (def in row) {
                            val press = remember { MutableInteractionSource() }
                            val label = stringResource(def.title)
                            Box(
                                Modifier.size(cell, 48.dp).tutorialGuard().pressScale(press, TilePress)
                                    .clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .buttonLabel(label).clickable(press, LocalIndication.current) {
                                    state.addShape(def)
                                    state.addOpen = false
                                },
                                contentAlignment = Alignment.Center,
                            ) {
                                ShapeThumbnail(def, state.engine, Modifier.size(38.dp))
                                HoldName(label)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(pages.size) { Box(Modifier.size(4.dp).background(if (it == pager.currentPage) Am.OnDark else DotIdle, CircleShape)) }
        }
    }
}

@Composable
internal fun Modifier.scrollShade(back: Boolean, forward: Boolean, vertical: Boolean = true, depth: Dp = 28.dp, color: Color = TabShadow): Modifier {
    val start by animateFloatAsState(if (back) 1f else 0f, Motion.fast(), label = "shadeStart")
    val end by animateFloatAsState(if (forward) 1f else 0f, Motion.fast(), label = "shadeEnd")
    val flip = !vertical && LocalLayoutDirection.current == LayoutDirection.Rtl
    return drawWithContent {
        drawContent()
        val d = depth.toPx()
        val first = if (flip) end else start
        val last = if (flip) start else end
        val along = if (vertical) size.height else size.width
        if (first > 0f) {
            val ramp = listOf(color.copy(alpha = color.alpha * first), Color.Transparent)
            drawRect(if (vertical) Brush.verticalGradient(ramp, 0f, d) else Brush.horizontalGradient(ramp, 0f, d),
                size = if (vertical) androidx.compose.ui.geometry.Size(size.width, d) else androidx.compose.ui.geometry.Size(d, size.height))
        }
        if (last > 0f) {
            val ramp = listOf(Color.Transparent, color.copy(alpha = color.alpha * last))
            drawRect(if (vertical) Brush.verticalGradient(ramp, along - d, along) else Brush.horizontalGradient(ramp, along - d, along),
                topLeft = if (vertical) androidx.compose.ui.geometry.Offset(0f, along - d) else androidx.compose.ui.geometry.Offset(along - d, 0f),
                size = if (vertical) androidx.compose.ui.geometry.Size(size.width, d) else androidx.compose.ui.geometry.Size(d, size.height))
        }
    }
}

@Composable
internal fun ProjectToolsGrid(state: EditorState, modifier: Modifier) {
    val importLink = app.renotion.ui.home.LocalImportLink.current
    val tools = app.renotion.ui.home.projectTools(state.settings, importLink != null)
    val userTools = app.renotion.ui.home.rememberUserTools().filter { "editor" in it.manifest.where && it.usable }
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LazyVerticalGrid(
        GridCells.Adaptive(80.dp), modifier.clipToBounds().scrollShade(grid.canScrollBackward, grid.canScrollForward), grid,
        contentPadding = AddTilePadding, horizontalArrangement = Arrangement.spacedBy(AddTileSpacing),
        verticalArrangement = Arrangement.spacedBy(AddTileSpacing),
    ) {
        items(tools, key = { it }) { id ->
            val tool = app.renotion.ui.home.toolInfo(id)
            AddActionTile(stringResource(tool.title), tool.icon,
                Modifier.testTag("project-grid-tool-$id").fillMaxWidth().heightIn(min = 84.dp), toolLabel = true) { state.openTool(id, importLink) }
        }
        items(userTools, key = { app.renotion.ui.home.UserToolPrefix + it.key }) { tool ->
            val icon = remember(tool.hash) { app.renotion.ui.home.toolLogo(tool) } ?: app.renotion.ui.home.HomeIcons.ToolsTab
            AddActionTile(tool.manifest.name, icon, Modifier.fillMaxWidth().heightIn(min = 84.dp), toolLabel = true) { state.openUserTool(tool.key, tool.manifest.panel) }
        }
    }
}

internal fun EditorState.openTool(id: String, importLink: (() -> Unit)?) {
    when (id) {
        "importer" -> importLink?.invoke()
        "send" -> { commitTyping(); endGesture(); toolOpen = 7 }
        else -> toolOpen = app.renotion.ui.home.toolInfo(id).open
    }
}

@Composable
private fun TemplatePage(state: EditorState, modifier: Modifier) {
    val context = LocalContext.current
    val saved by produceState(emptyList<SavedTemplate>()) { value = withContext(Dispatchers.IO) { TemplateStore(context).list() } }
    var all by remember { mutableStateOf(false) }
    fun open(t: SavedTemplate) { all = false; state.addOpen = false; EmbedRequest.templateId = t.id }
    LazyVerticalGrid(
        GridCells.Adaptive(80.dp), modifier.clipToBounds(), contentPadding = AddTilePadding,
        horizontalArrangement = Arrangement.spacedBy(AddTileSpacing), verticalArrangement = Arrangement.spacedBy(AddTileSpacing),
    ) {
        item(key = "all") {
            AddActionTile(stringResource(R.string.view_all), ChromeIcons.TemplateTab, Modifier.fillMaxWidth().height(84.dp)) { all = true }
        }
        items(saved, key = { it.id }) { t -> TemplateCell(t, Modifier.fillMaxWidth().height(84.dp)) { open(t) } }
    }
    if (all) Dialog({ all = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Am.Panel).systemBarsPadding().padding(8.dp)) {
            if (saved.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(stringResource(R.string.templates_nothing_here), color = Am.OnDark, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(stringResource(R.string.templates_nothing_here_hint), Modifier.padding(top = 8.dp), color = Am.OnDarkDim, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            } else LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.weight(1f), contentPadding = AddTilePadding,
                horizontalArrangement = Arrangement.spacedBy(AddTileSpacing), verticalArrangement = Arrangement.spacedBy(AddTileSpacing),
            ) {
                items(saved, key = { it.id }) { t -> TemplateCell(t, Modifier.fillMaxWidth().height(140.dp)) { open(t) } }
            }
            Box(Modifier.fillMaxWidth().height(48.dp).tutorialGuard().clickable { all = false }, Alignment.Center) { Text(stringResource(R.string.action_close), color = Am.Accent, fontSize = 18.sp) }
        }
    }
}

@Composable
private fun TemplateCell(template: SavedTemplate, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(modifier.tutorialGuard().pressScale(press, TilePress).clip(MaterialTheme.shapes.medium)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(press, LocalIndication.current, role = Role.Button, onClick = onClick),
    ) {
        rememberFileBitmap(template.thumbnail, template.modified)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Text(
            template.title, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 6.dp, vertical = 4.dp),
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickBar(state: EditorState, modifier: Modifier, close: Boolean = true) {
    Column(modifier) {
        QuickItem(R.string.add_quick_freehand_brush, ChromeIcons.Freehand, height = 50.dp, iconTop = 3.dp, labelTop = 29.dp, onClick = { state.startFreehand() })
        QuickItem(R.string.add_quick_pen_tool, ChromeIcons.VectorDrawing, height = 50.dp, iconTop = 3.dp, labelTop = 29.dp, onClick = { state.startVectorDrawing() })
        QuickItem(R.string.add_quick_text, ChromeIcons.TextTool, height = 48.dp, iconTop = 4.dp, labelTop = 31.dp, target = "add_text", onClick = { state.addText() })
        QuickItem(R.string.add_quick_captions, ChromeIcons.Captions, height = 48.dp, iconTop = 4.dp, labelTop = 31.dp, onClick = { state.addOpen = false; state.captionsOpen = true })
        if (close) BarButton(ChromeIcons.CloseThick, stringResource(R.string.action_close), Modifier.fillMaxWidth().weight(1f)) { state.addOpen = false }
    }
}

@Composable
private fun QuickItem(@StringRes label: Int, icon: ImageVector, height: Dp, iconTop: Dp, labelTop: Dp, target: String? = null, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    if (!app.renotion.platform.PlatformFeatures.desktop) {
        val description = stringResource(label)
        Box(Modifier.fillMaxWidth().height(if (height > 50.dp) height else 47.dp)
            .clip(MaterialTheme.shapes.medium).tutorialTarget(target).pressScale(press, TilePress)
            .clickable(press, LocalIndication.current, role = Role.Button, onClick = onClick), Alignment.Center) {
            Icon(icon, description, Modifier.size(23.dp), tint = Am.OnDark)
            HoldName(description)
        }
        return
    }
    Column(Modifier.fillMaxWidth().height(height).tutorialTarget(target).tutorialGuard().pressScale(press, TilePress).clickable(press, LocalIndication.current, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(iconTop))
        Icon(icon, null, Modifier.size(24.dp), tint = Am.OnDark)
        Spacer(Modifier.height(labelTop - iconTop - 24.dp))
        Text(
            stringResource(label), Modifier.fillMaxWidth().padding(horizontal = 2.dp), color = Am.OnDark,
            fontSize = 9.sp, lineHeight = 10.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
    }
}

internal class AtLeastTwo(private val cell: Dp) : GridCells {
    override fun androidx.compose.ui.unit.Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = maxOf(2, (availableSize + spacing) / (cell.roundToPx() + spacing).coerceAtLeast(1))
        val total = availableSize - spacing * (count - 1)
        return List(count) { total / count + if (it < total % count) 1 else 0 }
    }
}

@Composable
internal fun ProjectToolsPreview(modifier: Modifier = Modifier, grid: @Composable (columns: Int) -> Unit) {
    val label = stringResource(R.string.add_tab_tools)
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PopupBar)) {
        Column(Modifier.weight(1f)) {
            Box(Modifier.clearAndSetSemantics { contentDescription = label }) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).clipToBounds()) {
                    val tabWidth = (maxWidth - 12.dp) / Tabs.size
                    Row(Modifier.fillMaxHeight().horizontalScroll(androidx.compose.foundation.rememberScrollState(Int.MAX_VALUE), enabled = false).padding(start = 6.dp)) {
                        Tabs.forEachIndexed { i, tab -> TabButton(tab, active = i == Tabs.lastIndex, enabled = true, Modifier.width(tabWidth)) {} }
                    }
                }
                Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
            }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().background(Am.Panel).padding(bottom = 8.dp)) {
                grid(maxOf(1, (maxWidth / 80.dp).toInt()))
            }
        }
        Box(Modifier.width(SideRailWidth).clearAndSetSemantics {}) {
            Column {
                QuickItem(R.string.add_quick_freehand_brush, ChromeIcons.Freehand, height = 61.dp, iconTop = 7.dp, labelTop = 35.dp) {}
                QuickItem(R.string.add_quick_pen_tool, ChromeIcons.VectorDrawing, height = 61.dp, iconTop = 6.5.dp, labelTop = 35.dp) {}
                QuickItem(R.string.add_quick_text, ChromeIcons.TextTool, height = 48.dp, iconTop = 4.dp, labelTop = 31.dp) {}
                QuickItem(R.string.add_quick_captions, ChromeIcons.Captions, height = 48.dp, iconTop = 4.dp, labelTop = 31.dp) {}
            }
            Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
        }
    }
}
