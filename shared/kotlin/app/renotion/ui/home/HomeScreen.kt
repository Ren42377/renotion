package app.renotion.ui.home

import androidx.compose.animation.togetherWith

import app.renotion.ui.theme.LaunchBounds
import app.renotion.ui.theme.measureLaunch
import app.renotion.ui.theme.menuItemReveal
import app.renotion.ui.theme.pressScale

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import app.renotion.ui.AppDialog
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.composed
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import app.renotion.export.formatBytes
import app.renotion.platform.BitmapFactory
import app.renotion.platform.LocalContext
import app.renotion.ui.editor.BoundedCache
import app.renotion.ui.editor.bitmapCacheBudget
import app.renotion.ui.editor.estimatedBytes
import app.renotion.platform.Uri
import app.renotion.platform.rememberLauncherForActivityResult
import app.renotion.platform.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.draw.alpha
import app.renotion.ui.theme.softShadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import app.renotion.platform.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.PopupPositionProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.renotion.ui.adaptive.AdaptiveWindow
import app.renotion.ui.adaptive.LocalAdaptiveSpace
import app.renotion.ui.adaptive.adaptiveWindowIsWide
import app.renotion.platform.sheetDialogProperties
import app.renotion.library.AppSettings
import app.renotion.library.CommunityInfo
import app.renotion.library.ImportReport
import app.renotion.library.ProjectInfo
import app.renotion.library.ProjectStore
import app.renotion.ui.editor.ChromeIcons
import app.renotion.ui.editor.NoMatches
import app.renotion.ui.editor.SearchField
import app.renotion.ui.editor.matchesSearch
import app.renotion.ui.theme.Am
import app.renotion.i18n.UiText
import app.renotion.ui.theme.animatedColor
import app.renotion.ui.theme.enterFade
import app.renotion.ui.theme.enterOnce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.renotion.R
import app.renotion.i18n.text
import app.renotion.ui.HoldName

private val Grey get() = Am.HomeDim
private val FactText get() = Am.HomeDim
internal fun newProjectIsAsset(page: Int, tab: Int) = page == 0 && tab == 1
internal fun dateHeader(locale: Locale): DateTimeFormatter =
    if (locale.language == "en") DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
    else DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(locale)

internal sealed interface ListRow {
    data class Date(val text: String) : ListRow
    data class Card(val info: ProjectInfo) : ListRow
    val key: String get() = when (this) {
        is Date -> "date-$text"
        is Card -> "p-${info.id}"
    }
}

@Composable
internal fun ProjectRow(row: ListRow, index: Int, modifier: Modifier, card: @Composable (ProjectInfo, Int, Modifier) -> Unit) {
    when (row) {
        is ListRow.Date -> DateLabel(row.text, first = index == 0, modifier)
        is ListRow.Card -> card(row.info, index, modifier)
    }
}


@Composable
fun HomeScreen(
    store: ProjectStore,
    settings: AppSettings,
    onOpen: (String) -> Unit,
    onExport: (String) -> Unit = {},
    imported: List<ImportReport> = emptyList(),
    onImportShown: () -> Unit = {},
    onImportFile: (Uri) -> Unit = {},
    onHomeImport: suspend (List<Uri>, Boolean) -> List<UiText> = { uris, _ -> uris.forEach(onImportFile); emptyList() },
    onTemplate: (String) -> Unit = {},
    onTemplateProject: (app.renotion.model.Scene) -> Unit = {},
    onHistory: (ProjectInfo) -> Unit = {},
    onCollect: (String) -> Unit = {},
    changes: Int = 0,
    engine: (() -> app.renotion.engine.EngineThread)? = null,
    onImportLink: (() -> Unit)? = null,
    dropEnabled: Boolean = true,
    onReady: () -> Unit = {},
) {
    var projects by remember { mutableStateOf<List<ProjectInfo>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(lastTab) }
    val pager = rememberPagerState(initialPage = lastPage.coerceIn(0, homeDestinationCount - 1)) { homeDestinationCount }
    val page = pager.settledPage
    LaunchedEffect(pager) {
        if (pager.currentPageOffsetFraction != 0f) pager.scrollToPage(pager.currentPage)
    }
    var customizingTools by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deletingMany by remember { mutableStateOf<List<ProjectInfo>?>(null) }
    var projectMenu by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(page, tab) {
        chosen = emptySet()
        projectMenu = null
    }
    DisposableEffect(pager) { onDispose { lastTab = tab; lastPage = pager.settledPage } }
    var creating by remember { mutableStateOf(false) }
    var opening by remember { mutableIntStateOf(0) }
    var initialElement by remember { mutableStateOf(false) }
    val newProject = { initialElement = newProjectIsAsset(page, tab); opening++; creating = true }
    var search by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(page) {
        if (page >= 2) search = null
        if (page != 2) customizingTools = false
    }
    val query = app.renotion.ui.editor.debounced(search.orEmpty())
    var returnPage by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(page) { if (page != settingsDestination) returnPage = page }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val replayed = remember { booleanArrayOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val projectStamp = remember(store) { longArrayOf(0L) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (replayed[0]) replayed[0] = false
        else if (loaded) scope.launch {
            val before = projectStamp[0]
            val now = withContext(Dispatchers.IO) { store.folderStamp() }
            if (projectStamp[0] == before && now != before) version++
        }
    }
    app.renotion.platform.BackHandler(search != null) { search = null }
    LaunchedEffect(store, version, changes) {
        val (items, stamp) = withContext(Dispatchers.IO) { store.list(includeDamaged = true) to store.folderStamp() }
        projects = items
        projectStamp[0] = stamp
        loaded = true
        onReady()
    }
    val shown = remember(projects, tab, query) { projects.filter { it.isElement == (tab == 1) && matchesSearch(query, it.title) } }
    LaunchedEffect(shown) {
        if (chosen.isNotEmpty()) chosen = chosen.intersect(shown.mapTo(HashSet()) { it.id })
    }
    app.renotion.platform.BackHandler(chosen.isNotEmpty()) { chosen = emptySet() }
    val duplicate = rememberProjectDuplicator(store) { version++ }
    fun delete(ids: Set<String>) {
        projects = projects.filter { it.id !in ids }
        scope.launch { withContext(Dispatchers.IO) { store.delete(ids, context.getExternalFilesDir(null)?.resolve("ai")) }; version++ }
    }
    val pills = remember { HomeImportPills() }
    var pickerAssets by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val assets = pickerAssets
        if (uris.isNotEmpty()) scope.launch { pills.receive(uris, assets, onHomeImport) }
    }
    val toReport = imported.filter { it.sections.isNotEmpty() || it.community != null }
    LaunchedEffect(imported) {
        if (imported.isEmpty()) return@LaunchedEffect
        tab = if (imported.all { it.element }) 1 else 0
        if (page != 2) pager.scrollToPage(if (imported.all { it.template }) 1 else 0)
        version++
        if (toReport.isEmpty()) onImportShown()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Am.HomeBg)) {
        val navigation = homeNavigation(maxWidth, maxHeight)
        val wide = maxWidth >= 600.dp
        val inRail = !HomeChrome.systemBar && navigation == HomeNavigation.Rail
        val bottomNavigation = !HomeChrome.systemBar && !inRail
        val backdrop = rememberGlassSource(bottomNavigation)
        var backdropOrigin by remember { mutableStateOf(Offset.Unspecified) }
        val density = LocalDensity.current
        var barHeight by remember(bottomNavigation) { mutableIntStateOf(0) }
        val bottom = when {
            HomeChrome.systemBar -> navInset + 72.dp
            inRail -> navInset
            else -> navInset + HomeNavBottomGap + if (barHeight > 0) with(density) { barHeight.toDp() } else HomeNavHeight
        }
        val goPage: (Int) -> Unit = { destination ->
            if (destination in 0 until pager.pageCount) scope.launch { pager.settleHomePage(destination) }
        }
        val covered = creating || chosen.isNotEmpty() || deletingMany != null || toReport.isNotEmpty() || customizingTools
        val chromeCovered = covered || projectMenu != null
        DisposableEffect(chromeCovered) { HomeChrome.covered = chromeCovered; onDispose { HomeChrome.covered = false } }
        LaunchedEffect(HomeChrome.newAsked) { if (HomeChrome.newAsked) { HomeChrome.newAsked = false; if (homeAction(page) == HomeAction.Create) newProject() } }
        LaunchedEffect(HomeChrome.settingsAsked) {
            if (HomeChrome.settingsAsked) {
                HomeChrome.settingsAsked = false
                creating = false
                goPage(settingsDestination)
            }
        }
        fun showFab(card: Int): Boolean {
            if (HomeChrome.systemBar || creating || toReport.isNotEmpty() || homeAction(card) == HomeAction.None) return false
            return when (card) {
                0 -> chosen.isEmpty() && deletingMany == null && projectMenu == null
                2 -> !customizingTools
                else -> true
            }
        }
        val contentBottom = bottom + if (HomeChrome.systemBar) 0.dp else 76.dp
        val cardShape = RoundedCornerShape(24.dp)
        val cardSurface = Am.HomeBg
        Row(Modifier.fillMaxSize().onGloballyPositioned { backdropOrigin = it.positionInRoot() }
            .recordGlassSource(backdrop).background(Am.HomeBg).toolBackdrop()) {
            if (inRail) HomeNavigationRail(page, goPage, settings.vibration)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val fill = Modifier.fillMaxSize()
                HorizontalPager(
                    pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = false,
                    key = { it },
                ) { card ->
                    Box(fill.graphicsLayer {
                        val distance = abs(pager.getOffsetDistanceInPages(card)).coerceIn(0f, 1f)
                        scaleX = 1f - distance * 0.075f
                        scaleY = scaleX
                        translationY = 13.dp.toPx() * distance
                        alpha = 1f - distance * 0.18f
                        clip = distance > 0f
                        shape = cardShape
                    }.drawBehind {
                        val distance = abs(pager.getOffsetDistanceInPages(card))
                        if (distance > 0f) drawRect(cardSurface, alpha = (distance * 4f).coerceIn(0f, 1f))
                    }) {
                        val selecting = chosen.isNotEmpty() && card == 0
                        val glass = rememberGlassSource(card != settingsDestination && !selecting)
                        var origin by remember { mutableStateOf(Offset.Unspecified) }
                        var inset by remember { mutableStateOf(64.dp) }
                        Box(fill.onGloballyPositioned { origin = it.positionInRoot() }.recordGlassSource(glass)) {
                            if (card == settingsDestination) {
                                SettingsPage(settings, onRestored = { version++ }, active = page == card,
                                    bottomPadding = bottom, onClose = { goPage(returnPage) })
                            } else if (card == 2) {
                                ToolsTab(fill, store, settings, page == card && customizingTools, { customizingTools = it },
                                    onImportLink = { onImportLink?.invoke() }, topPadding = inset, bottomPadding = contentBottom) { id -> version++; onOpen(id) }
                            } else if (card == 1) {
                                TemplatesTab(version + changes, onTemplate, onTemplateProject, fill, query, engine, bottomPadding = contentBottom, topPadding = inset)
                            } else {
                                val scrub = remember { PanelScrub() }
                                val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState(lastScroll[0], lastScroll[1])
                                DisposableEffect(grid) {
                                    onDispose {
                                        lastScroll[0] = grid.firstVisibleItemIndex
                                        lastScroll[1] = grid.firstVisibleItemScrollOffset
                                    }
                                }
                                val tabsTop = inset + if (wide) 8.dp else 24.dp
                                ScrubPages(scrub, tab, 3, fill) { section ->
                                    if (section == 2) {
                                        TemplatesTab(version + changes, onTemplate, onTemplateProject,
                                            fill.padding(top = tabsTop + 48.dp), query, engine,
                                            presetsOnly = true, bottomPadding = contentBottom)
                                    } else {
                                        val assets = section == 1
                                        val items = remember(section, projects, query) {
                                            projects.filter { it.isElement == assets && matchesSearch(query, it.title) }
                                        }
                                        val drop = homeFileDropArea(
                                            dropEnabled && section == tab && page == card && projectMenu == null && !creating && deletingMany == null && toReport.isEmpty(),
                                        ) { pills.receive(it, assets, onHomeImport) }
                                        ProjectsPane(
                                            fill.then(drop), items, loaded, section, if (section == tab) grid else androidx.compose.foundation.lazy.grid.rememberLazyGridState(), settings, version + changes, onOpen, onExport, query,
                                            onUpload = { pickerAssets = assets; picker.launch(HomeProjectFileTypes) },
                                            onImportLink = onImportLink,
                                            onDuplicate = { id -> duplicate(listOf(id)) },
                                            onDelete = { id -> delete(setOf(id)) },
                                            onHistory = onHistory,
                                            onCollect = onCollect,
                                            wide = wide,
                                            usedBy = store::linkedBy,
                                            chosen = chosen,
                                            onChosen = { chosen = it },
                                            menuId = projectMenu.takeIf { section == tab },
                                            onMenuChange = { projectMenu = it },
                                            topPadding = inset, bottomPadding = contentBottom,
                                        )
                                    }
                                }
                                ProjectSections(tab, Modifier.padding(horizontal = 16.dp).graphicsLayer {
                                    val offset = when {
                                        tab == 2 || shown.isEmpty() -> 0f
                                        grid.firstVisibleItemIndex > 0 -> tabsTop.toPx() + size.height
                                        else -> grid.firstVisibleItemScrollOffset.toFloat()
                                    }
                                    translationY = tabsTop.toPx() - offset
                                }, scrub) { tab = it }
                            }
                        }
                        if (card != settingsDestination) {
                            Box(Modifier.fillMaxWidth().onSizeChanged { inset = with(density) { it.height.toDp() } }
                                .pointerInput(Unit) {}) {
                                Box(Modifier.matchParentSize().fadingHeader(glass) { origin })
                                val picked = if (card == 0 && chosen.isNotEmpty()) shown.filter { it.id in chosen } else emptyList()
                                Box(Modifier.safeHeader()) {
                                if (selecting) SelectionBar(
                                    picked.size, picked.size == 1, picked.none { it.damaged },
                                    onClose = { chosen = emptySet() },
                                    onSelectAll = { chosen = shown.mapTo(LinkedHashSet()) { it.id } },
                                    onExport = { picked.singleOrNull()?.let { chosen = emptySet(); onExport(it.id) } },
                                    onDuplicate = { val ids = picked.map { it.id }; chosen = emptySet(); duplicate(ids) },
                                    onSend = { picked.singleOrNull()?.let { chosen = emptySet(); DeviceSend.scan(context, it) } },
                                    onDelete = { deletingMany = picked },
                                ) else TopBar(if (card == page) search else null, card) { search = it }
                                }
                            }
                            val action = homeAction(card)
                            app.renotion.ui.theme.FloatingActionVisibility(showFab(card), Modifier.align(Alignment.BottomEnd)) {
                                HomeFloatingAction(
                                    action = action,
                                    onClick = {
                                        if (card == pager.settledPage && !pager.isScrollInProgress) {
                                            if (action == HomeAction.Customize) customizingTools = true else newProject()
                                        }
                                    },
                                    modifier = Modifier.padding(end = 16.dp, bottom = bottom + 16.dp),
                                    expanded = wide,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (HomeChrome.systemBar) {
            LaunchedEffect(HomeChrome.page) { HomeChrome.page.takeIf { it >= 0 && it != page }?.let(goPage) }
            LaunchedEffect(page) { HomeChrome.onPage?.invoke(page) }
        } else if (bottomNavigation) {
            HomeBottomNavigation(
                pager, goPage, scope, backdrop, { backdropOrigin },
                Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = navInset + HomeNavBottomGap)
                    .widthIn(max = if (wide) 420.dp else 368.dp).fillMaxWidth()
                    .onSizeChanged { barHeight = it.height },
            )
        }
        HomeImportPillHost(pills, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + if (showFab(page)) 80.dp else 8.dp))
        deletingMany?.let { targets ->
            val elements = targets.all { it.isElement }
            val users by produceState(emptyList<String>(), targets) { value = withContext(Dispatchers.IO) { store.linkedBy(targets.filter { it.isElement }.map { it.id }).toList() } }
            AppDialog(
                onDismissRequest = { deletingMany = null },
                title = { Text(pluralStringResource(if (elements) R.plurals.home_delete_assets_title else R.plurals.home_delete_projects_title, targets.size, targets.size), color = Am.Navy) },
                destructive = true,
                text = { RemovalDetails(targets.joinToString(", ", limit = 3) { it.title }, !elements, users) },
                dismissButton = { DialogPill(stringResource(R.string.cancel), primary = false) { deletingMany = null } },
                confirmButton = { DeleteButton(if (elements) R.string.confirm_remove_assets else R.string.confirm_remove_projects) { deletingMany = null; chosen = emptySet(); delete(targets.mapTo(HashSet()) { it.id }) } },
                containerColor = Am.Card,
            )
        }
        if (toReport.isNotEmpty()) ImportDialog(toReport, onDismiss = onImportShown, onOpen = { onImportShown(); toReport.first().let { if (it.template) onTemplate(it.id) else onOpen(it.id) } })
        if (creating) {
            NewProjectSheet(
                store, settings, projects.map { it.title }, initialElement, opening, onClose = { creating = false },
                onOpen = { id -> lastScroll.fill(0); version++; onOpen(id) },
            )
        }
        app.renotion.ui.theme.ProjectReturn()
    }
}

internal fun Modifier.swipeOpens(enabled: Boolean, rtl: Boolean, anywhere: Boolean = false, onOpen: () -> Unit): Modifier = if (!enabled) this else pointerInput(rtl, anywhere) {
    val needed = 48.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (down.type == PointerType.Mouse || (!anywhere && (down.position.x < size.width / 2f) == rtl)) return@awaitEachGesture
        var moved = 0f
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
            if ((over > 0f) != rtl) { change.consume(); moved = over }
        } ?: return@awaitEachGesture
        var opened = false
        horizontalDrag(start.id) { change ->
            moved += change.positionChange().x
            change.consume()
            if (!opened && (if (rtl) -moved else moved) > needed) { opened = true; onOpen() }
        }
    }
}

private var lastTab = 0
private var lastPage = 0

object HomeChrome {
    var systemBar by mutableStateOf(false)
    var page by mutableIntStateOf(-1)
    var newAsked by mutableStateOf(false)
    var settingsAsked by mutableStateOf(false)
    internal var settingsSection by mutableStateOf<SettingsSection?>(null)
    var covered by mutableStateOf(false)
    var onPage: ((Int) -> Unit)? = null
}
private val lastScroll = intArrayOf(0, 0)

private const val SearchAnimMs = 200

@Composable
private fun TopBar(search: String?, page: Int, onSearch: (String?) -> Unit) {
    val searching = search != null
    var shownText by remember { mutableStateOf(search.orEmpty()) }
    if (search != null) shownText = search
    val focus = LocalFocusManager.current
    var wasSearching by remember { mutableStateOf(searching) }
    LaunchedEffect(searching) {
        if (wasSearching && !searching) focus.clearFocus()
        wasSearching = searching
    }
    val fade = remember { tween<Float>(SearchAnimMs, easing = FastOutSlowInEasing) }
    val size = remember { tween<IntSize>(SearchAnimMs, easing = FastOutSlowInEasing) }
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        AnimatedVisibility(
            !searching,
            Modifier.align(Alignment.Center).padding(horizontal = 56.dp),
            enter = fadeIn(fade),
            exit = fadeOut(fade),
        ) {
            val title = when (page) {
                1 -> stringResource(R.string.home_tab_templates)
                2 -> stringResource(R.string.home_tab_tools)
                else -> "Renotion"
            }
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.matchParentSize().padding(start = 16.dp, end = 56.dp), contentAlignment = Alignment.CenterEnd) {
            AnimatedVisibility(
                searching,
                enter = expandHorizontally(size, expandFrom = Alignment.End) + fadeIn(fade),
                exit = shrinkHorizontally(size, shrinkTowards = Alignment.End) + fadeOut(fade),
            ) {
                val ready = transition.currentState == EnterExitState.Visible && transition.targetState == EnterExitState.Visible
                HomeSearchField(shownText, page == 1, { if (searching) onSearch(it) }, Modifier.fillMaxWidth(), autoFocus = ready)
            }
        }
        if (page < 2) SearchButton(search, onSearch, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun SelectionBar(
    count: Int, single: Boolean, healthy: Boolean, onClose: () -> Unit, onSelectAll: () -> Unit,
    onExport: () -> Unit, onDuplicate: () -> Unit, onSend: () -> Unit, onDelete: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(57.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton(HomeIcons.Close, stringResource(R.string.action_close), Modifier.size(50.dp), onClick = onClose)
        androidx.compose.animation.AnimatedContent(count, modifier = Modifier.weight(1f),
            transitionSpec = {
                (androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(145)) { it } +
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(125))) togetherWith
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(85))
            }, label = "selection count") { n ->
            Text(pluralStringResource(R.plurals.home_selected, n, n), color = Am.Navy, fontWeight = FontWeight.Medium,
                maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(12.sp, 18.sp, 1.sp))
        }
        BarButton(app.renotion.ui.editor.ChromeIcons.SelectAll, stringResource(R.string.home_select_all), onClick = onSelectAll)
        BarButton(HomeIcons.Export, stringResource(R.string.export), enabled = single && healthy, onClick = onExport)
        BarButton(HomeIcons.Duplicate, stringResource(R.string.home_duplicate), enabled = healthy, onClick = onDuplicate)
        if (app.renotion.platform.PlatformFeatures.deviceSend) BarButton(HomeIcons.Devices, stringResource(R.string.send_to_device), enabled = single && healthy, onClick = onSend)
        BarButton(HomeIcons.Delete, stringResource(R.string.delete), onClick = onDelete)
        Spacer(Modifier.width(4.dp))
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, modifier: Modifier = Modifier.size(42.dp, 50.dp), enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.alpha(if (enabled) 1f else 0.35f).clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(24.dp), tint = Am.Navy)
        HoldName(label)
    }
}

@Composable
internal fun HomeSearchField(search: String, templates: Boolean, onSearch: (String?) -> Unit, modifier: Modifier, autoFocus: Boolean = true) = SearchField(
    search, { onSearch(it) }, modifier.height(40.dp),
    hint = stringResource(if (templates) R.string.home_search_templates_hint else R.string.home_search_hint), background = Am.Card, content = Am.Navy, faint = Am.HomeDim, autoFocus = autoFocus,
)

@Composable
internal fun SearchButton(search: String?, onSearch: (String?) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(50.dp).clickable { onSearch(if (search == null) "" else null) }, contentAlignment = Alignment.Center) {
        Crossfade(
            search != null,
            animationSpec = tween(SearchAnimMs, easing = FastOutSlowInEasing),
            label = "searchIcon",
        ) { open ->
            Icon(painterResource(if (open) R.drawable.symbol_close else R.drawable.symbol_search), stringResource(if (!open) R.string.home_search else R.string.home_close_search), Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
        HoldName(stringResource(if (search == null) R.string.home_search else R.string.home_close_search))
    }
}

@Composable
private fun ProjectsPane(
    modifier: Modifier,
    shown: List<ProjectInfo>,
    loaded: Boolean,
    tab: Int,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    settings: AppSettings,
    version: Int,
    onOpen: (String) -> Unit,
    onExport: (String) -> Unit,
    query: String,
    onUpload: () -> Unit,
    onImportLink: (() -> Unit)?,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
    onHistory: (ProjectInfo) -> Unit,
    onCollect: (String) -> Unit,
    wide: Boolean = false,
    usedBy: (String) -> List<String> = { emptyList() },
    chosen: Set<String> = emptySet(),
    onChosen: (Set<String>) -> Unit = {},
    menuId: String?,
    onMenuChange: (String?) -> Unit,
    topPadding: Dp,
    bottomPadding: Dp,
) {
    val thumbs = remember { projectThumbCache(64) }
    val seen = remember { HashSet<Any>() }
    val context = LocalContext.current
    var deleting by remember { mutableStateOf<ProjectInfo?>(null) }
    val byName = settings.sortBy == "name"
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val rows = remember(shown, byName, locale) {
        if (gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0) gridState.requestScrollToItem(0)
        listRows(shown, byName, dateHeader(locale))
    }
    val card: @Composable (ProjectInfo, Int, Modifier) -> Unit = { info, i, itemModifier ->
        ProjectCard(
            info, version, thumbs, itemModifier.enterOnce(seen, info.id, i), menuOpen = menuId == info.id,
            onMenu = { onMenuChange(info.id) },
            onDismissMenu = { if (menuId == info.id) onMenuChange(null) },
            onOpen = { if (info.damaged) onHistory(info) else onOpen(info.id) },
            onExport = { onMenuChange(null); onExport(info.id) },
            onDuplicate = { onMenuChange(null); onDuplicate(info.id) },
            onDelete = { onMenuChange(null); deleting = info },
            onHistory = { onMenuChange(null); onHistory(info) },
            onCollect = { onMenuChange(null); onCollect(info.id) },
            onSend = { onMenuChange(null); DeviceSend.scan(context, info) },
            vibrate = settings.vibration,
            selecting = chosen.isNotEmpty(),
            selected = info.id in chosen,
            onChoose = { onMenuChange(null); onChosen(if (info.id in chosen) chosen - info.id else chosen + info.id) },
        )
    }

    Box(modifier.fillMaxWidth()) {
        val controls: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(top = topPadding)) {
                Spacer(Modifier.height(if (wide) 8.dp else 24.dp))
                val gutter = if (shown.isEmpty()) 16.dp else 0.dp
                Column(Modifier.padding(horizontal = gutter)) {
                    Spacer(Modifier.height(48.dp))
                    val importFile = onUpload.takeIf { settings.xmlUpload }
                    val importLink = onImportLink.takeIf { tab == 0 }
                    val hasImports = importFile != null || importLink != null
                    val sort: @Composable () -> Unit = {
                        SortControl(byName) { settings.sortBy = if (it) "name" else "date" }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        val count = listOfNotNull(importFile, importLink).size
                        val stacked = (maxWidth < (132 + 104 * count).dp || LocalDensity.current.fontScale > 1.15f)
                        if (stacked && hasImports) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HomeImportRow(tab == 1, importFile, Modifier.fillMaxWidth(), importLink)
                                if (shown.isNotEmpty()) Box(Modifier.align(Alignment.End)) { sort() }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (hasImports) HomeImportRow(tab == 1, importFile, Modifier.weight(1f), importLink)
                                else Spacer(Modifier.weight(1f))
                                if (shown.isNotEmpty()) sort()
                            }
                        }
                    }
                }
            }
        }
        if (shown.isNotEmpty()) ProjectGrid(rows, gridState, wide, bottomPadding, controls, card)
        else if (loaded && query.isNotBlank()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = bottomPadding)) {
                controls()
                NoMatches(query, if (tab == 1) R.string.search_no_assets else R.string.search_no_projects,
                    Modifier.fillMaxWidth().padding(top = 24.dp), Am.Navy, 17.sp)
            }
        } else {
            controls()
            if (loaded) EmptyState(element = tab == 1, Modifier.padding(top = topPadding, bottom = bottomPadding))
        }
    }
    deleting?.let { target ->
        val users by produceState(emptyList<String>(), target.id) { if (target.isElement) value = withContext(Dispatchers.IO) { usedBy(target.id) } }
        AppDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(if (target.isElement) R.string.home_delete_asset_title else R.string.home_delete_project_title), color = Am.Navy) },
            destructive = true,
            text = { RemovalDetails(target.title, !target.isElement, users) },
            dismissButton = { DialogPill(stringResource(R.string.cancel), primary = false) { deleting = null } },
            confirmButton = { DeleteButton(if (target.isElement) R.string.home_delete_asset else R.string.confirm_remove_project) { deleting = null; onDelete(target.id) } },
            containerColor = Am.Card,
        )
    }
}

@Composable
internal fun ImportDialog(reports: List<ImportReport>, onDismiss: () -> Unit, onOpen: () -> Unit) {
    if (adaptiveWindowIsWide()) {
        Dialog(onDismiss, sheetDialogProperties()) {
            AdaptiveWindow(1000.dp, 620.dp, onDismiss = onDismiss) {
                Column(Modifier.fillMaxSize().background(Am.Card).padding(24.dp)) {
                    Text(stringResource(R.string.import_complete), color = Am.Navy, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                        ImportReports(reports)
                    }
                    ImportButtons(onDismiss, onOpen)
                }
            }
        }
        return
    }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_complete), color = Am.Navy) },
        text = {
            Column {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    ImportReports(reports)
                }
                ImportButtons(onDismiss, onOpen)
            }
        },
        confirmButton = {},
        containerColor = Am.Card,
    )
}

@Composable
private fun ImportButtons(onDismiss: () -> Unit, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BigButton(stringResource(R.string.ok), Modifier.weight(1f).fillMaxHeight(), primary = false, onClick = onDismiss)
        BigButton(stringResource(R.string.open), Modifier.weight(1f).fillMaxHeight(), onClick = onOpen)
    }
}

@Composable
private fun ImportReports(reports: List<ImportReport>) {
    for (report in reports) {
        report.community?.let { CommunityCard(it) }
        if (reports.size > 1 && report.community == null) Text(report.title, Modifier.padding(top = 8.dp), color = Am.Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        for ((heading, lines) in report.sections) {
            Text(heading.text(), Modifier.padding(top = 8.dp), color = Am.Navy, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            for (line in lines) Text("\u2022 ${line.text()}", color = Am.Navy, fontSize = 14.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
internal fun CommunityCard(info: CommunityInfo) {
    val picture = remember(info) {
        info.thumbnail?.let { bytes ->
            runCatching {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sampled = android.graphics.BitmapFactory.Options().apply { inSampleSize = app.renotion.media.pictureSample(maxOf(bounds.outWidth, bounds.outHeight), 1024) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampled)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val details: @Composable () -> Unit = {
        Text(info.title, Modifier.padding(top = 4.dp), color = Am.Navy, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (info.creator.isNotEmpty()) Text(stringResource(R.string.community_by, info.creator), color = Am.Navy.copy(alpha = 0.7f), fontSize = 14.sp)
        if (info.description.isNotEmpty()) Text(info.description, color = Am.Navy, fontSize = 14.sp, lineHeight = 19.sp)
        if (info.tags.isNotEmpty()) Text(info.tags.joinToString("  \u00B7  "), color = Am.Navy.copy(alpha = 0.7f), fontSize = 13.sp)
    }
    if (LocalAdaptiveSpace.current?.wide == true && picture != null) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Image(picture, null, Modifier.weight(0.4f).heightIn(max = 300.dp).aspectRatio((picture.width.toFloat() / picture.height).coerceIn(0.2f, 5f)).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit)
            Column(Modifier.weight(0.6f), verticalArrangement = Arrangement.spacedBy(4.dp)) { details() }
        }
    } else Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        picture?.let { Image(it, null, Modifier.fillMaxWidth().aspectRatio((it.width.toFloat() / it.height).coerceIn(0.2f, 5f)).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit) }
        details()
    }
}

@Composable
internal fun DateLabel(text: String, first: Boolean, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = if (first) 0.dp else 12.dp, bottom = 12.dp), color = Am.Navy, fontSize = 15.sp, lineHeight = 19.sp)
}

internal fun listRows(list: List<ProjectInfo>, byName: Boolean, dates: DateTimeFormatter): List<ListRow> =
    if (byName) {
        list.sortedWith(compareBy(java.text.Collator.getInstance(dates.locale)) { it.title }).map { ListRow.Card(it) }
    } else {
        list.sortedByDescending { it.modified }
            .groupBy { Instant.ofEpochMilli(it.modified).atZone(ZoneId.systemDefault()).format(dates) }
            .flatMap { (date, items) -> listOf<ListRow>(ListRow.Date(date)) + items.map { ListRow.Card(it) } }
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProjectSections(tab: Int, modifier: Modifier, scrub: PanelScrub, onTab: (Int) -> Unit) {
    val titles = listOf(R.string.home_tab_projects, R.string.home_tab_assets, R.string.presets)
    GlassSegmentedSelector(titles.map { stringResource(it) }, tab, onTab, modifier, onScrub = scrub::bind)
}

@Composable
private fun SortControl(byName: Boolean, onSort: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val sortDescription = stringResource(if (byName) R.string.home_sort_by_name else R.string.home_sort_by_date)
    Box {
        Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Am.PanelInset)
            .semantics { contentDescription = sortDescription }
            .clickable { open = true }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.mw_sort_order), null, Modifier.size(20.dp), tint = Am.Navy)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(if (byName) R.string.home_sort_name else R.string.home_sort_date), color = Am.Navy, fontSize = 15.sp)
            Icon(HomeIcons.ChevronDown, null, Modifier.size(24.dp), tint = Am.Navy)
        }
        RefMenu(open, { open = false }, Am.PanelInset, RoundedCornerShape(14.dp), Modifier.width(211.dp)) {
            SortRow(stringResource(R.string.home_sort_name), byName) { open = false; onSort(true) }
            SortRow(stringResource(R.string.home_sort_date), !byName, 1) { open = false; onSort(false) }
        }
    }
}

@Composable
private fun SortRow(label: String, selected: Boolean, index: Int = 0, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).menuItemReveal(index).clickable(onClick = onClick).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Am.HomeInk, fontSize = 16.sp)
        RadioButton(
            selected, onClick,
            colors = RadioButtonDefaults.colors(selectedColor = Am.Navy, unselectedColor = Am.HomeDim),
        )
    }
}

@Composable
private fun ProjectCard(
    info: ProjectInfo,
    version: Int,
    thumbs: BoundedCache<String, Thumb>,
    modifier: Modifier,
    menuOpen: Boolean,
    onMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onHistory: () -> Unit,
    onCollect: () -> Unit,
    onSend: () -> Unit,
    vibrate: Boolean,
    selecting: Boolean = false,
    selected: Boolean = false,
    onChoose: () -> Unit = {},
) {
    val project = app.renotion.ui.theme.LocalProjectLaunch.current
    val thumbBounds = remember { LaunchBounds() }
    val contact = remember { MutableInteractionSource() }
    val pick = remember { HoldPick() }
    val dismiss by androidx.compose.runtime.rememberUpdatedState(onDismissMenu)
    DisposableEffect(info.id) { onDispose { dismiss() } }
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Box(
        modifier.padding(bottom = 8.dp).fillMaxWidth().heightIn(min = 84.dp).pressScale(contact, 0.985f)
            .clip(shape).background(animatedColor(if (selected) colors.secondaryContainer else colors.surfaceContainerLow))
            .border(1.dp, animatedColor(if (selected) colors.primary else colors.outlineVariant), shape)
            .semantics { if (selecting) this.selected = selected }
            .combinedClickable(interactionSource = contact, indication = androidx.compose.foundation.LocalIndication.current,
                onLongClick = onChoose, onClick = {
                    if (selecting) onChoose() else {
                        project?.apply {
                            id = info.id
                            source = thumbBounds.rect
                            image = thumbs[info.id]?.image
                        }
                        onOpen()
                    }
                }),
    ) {
        Thumbnail(info, version, thumbs, Modifier.align(Alignment.CenterStart).padding(8.dp).measureLaunch(thumbBounds))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 86.dp, top = 7.dp, end = 48.dp, bottom = 7.dp)) {
            Text(
                info.title, color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            if (info.damaged) Text(stringResource(R.string.damaged_restore_a_version), color = Am.Accent, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2)
            else remember(info.width, info.height, info.sizeBytes, info.fps) { facts(info) }.forEachIndexed { i, row ->
                if (i > 0) Spacer(Modifier.height(2.dp))
                FlowRow { row.forEach { (icon, text) -> Fact(icon, text) } }
            }
        }
        if (selecting) Box(Modifier.align(Alignment.CenterEnd).size(48.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(animatedColor(if (selected) Am.Accent else Color.Transparent))
                    .border(2.dp, animatedColor(if (selected) Am.Accent else Grey), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(app.renotion.ui.editor.PanelIcons.Check, null, Modifier.size(16.dp), tint = Am.OnAccent)
            }
        } else Box(Modifier.align(Alignment.CenterEnd)) {
            Box(
                Modifier.size(48.dp).clip(MaterialTheme.shapes.large)
                    .clickable(role = Role.Button, onClick = onMenu).holdToPick(pick, vibrate, onMenu),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.symbol_more_vert), stringResource(R.string.home_more), Modifier.size(24.dp), tint = colors.onSurfaceVariant)
            }
            RefMenu(
                menuOpen, onDismissMenu, colors.surfaceContainerHigh, MaterialTheme.shapes.large,
                Modifier.width(272.dp).padding(vertical = 6.dp), maxHeight = 348.dp,
            ) {
                if (!info.damaged) {
                    MenuRow(stringResource(R.string.export), HomeIcons.Export, onExport, pick)
                    MenuRow(stringResource(if (info.isElement) R.string.home_duplicate_asset else R.string.home_duplicate), HomeIcons.Duplicate, onDuplicate, pick)
                    MenuRow(stringResource(R.string.home_collect_media), HomeIcons.Folder, onCollect, pick)
                }
                MenuRow(stringResource(R.string.version_history), ChromeIcons.Undo, onHistory, pick)
                if (!info.damaged && app.renotion.platform.PlatformFeatures.deviceSend) MenuRow(stringResource(R.string.send_to_device), HomeIcons.Devices, onSend, pick)
                androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = colors.outlineVariant)
                MenuRow(stringResource(if (info.isElement) R.string.home_delete_asset else R.string.delete), HomeIcons.Delete, onDelete, pick, colors.error)
            }
        }
    }
}

@Composable
internal fun MenuRow(label: String, icon: ImageVector, onClick: () -> Unit, pick: HoldPick? = null, tint: Color = Color.Unspecified) {
    val ink = if (tint == Color.Unspecified) Am.HomeInk else tint
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).menuItemReveal().then(pick?.row(label, onClick) ?: Modifier)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = ink)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.bodyLarge)
    }
}

internal class HoldPick {
    var hovered by mutableStateOf<String?>(null)
    private val rows = HashMap<String, Pair<LayoutCoordinates, () -> Unit>>()

    fun row(key: String, action: () -> Unit): Modifier = Modifier
        .onGloballyPositioned { rows[key] = it to action }
        .drawBehind { if (hovered == key) drawRect(Am.Navy.copy(alpha = 0.1f)) }

    fun at(screen: Offset): String? = rows.entries.firstOrNull { (_, row) ->
        row.first.isAttached && Rect(row.first.localToScreen(Offset.Zero), row.first.size.toSize()).contains(screen)
    }?.key

    fun run(key: String) = rows[key]?.second?.invoke()
}

private const val HoldMs = 300L

internal fun Modifier.holdToPick(pick: HoldPick, vibrate: Boolean, open: () -> Unit): Modifier = composed {
    val haptics = LocalHapticFeedback.current
    val buzz by androidx.compose.runtime.rememberUpdatedState(vibrate)
    val where = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { where[0] = it }.pointerInput(pick) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var ended = false
            withTimeoutOrNull(HoldMs) { waitForUpOrCancellation().also { ended = true } }
            if (ended) return@awaitEachGesture
            open()
            if (buzz) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                val screen = where[0]?.takeIf { it.isAttached }?.localToScreen(change.position)
                val over = screen?.let(pick::at)
                if (!change.pressed) {
                    pick.hovered = null
                    over?.let(pick::run)
                    break
                }
                if (buzz && over != null && over != pick.hovered) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                pick.hovered = over
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(Modifier.widthIn(min = 76.dp).heightIn(min = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = Grey)
        Spacer(Modifier.width(6.dp))
        Text(text, color = FactText, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
    }
}

internal fun facts(p: ProjectInfo): List<List<Pair<ImageVector, String>>> {
    val ratio = aspectName(p.width, p.height)
    val first = if (ratio != null) {
        listOf(HomeIcons.Aspect to ratio, HomeIcons.Resolution to "${minOf(p.width, p.height)}p")
    } else {
        listOf(HomeIcons.Resolution to "${p.width}x${p.height}")
    }
    return listOf(first, listOf(HomeIcons.Folder to formatBytes(p.sizeBytes), HomeIcons.FrameRate to "${p.fps}fps"))
}

internal fun duration(ms: Int): String {
    val s = (ms + 500) / 1000
    return String.format(Locale.ROOT, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
}

internal class Thumb(val stamp: Long, val limit: Int, val image: ImageBitmap)

internal fun projectThumbCache(capacity: Int) =
    BoundedCache<String, Thumb>(capacity, bitmapCacheBudget(16)) { it.image.estimatedBytes() }

@Composable
internal fun rememberProjectThumb(info: ProjectInfo, version: Int, cache: BoundedCache<String, Thumb>, limit: Int = 512): ImageBitmap? {
    return produceState<ImageBitmap?>(cache[info.id]?.image, info, version, limit) {
        val file = info.thumbnail
        if (file == null) {
            cache.remove(info.id)
            value = null
            return@produceState
        }
        val cached = cache[info.id]
        val next = withContext(Dispatchers.IO) {
            val stamp = file.lastModified()
            cached?.takeIf { it.stamp == stamp && it.limit == limit }
                ?: decodeThumbnail(file, limit)?.let { Thumb(stamp, limit, it) }
        }
        if (next == null) cache.remove(info.id) else cache[info.id] = next
        value = next?.image
    }.value
}

@Composable
private fun Thumbnail(info: ProjectInfo, version: Int, cache: BoundedCache<String, Thumb>, modifier: Modifier) {
    val limit = with(LocalDensity.current) { 80.dp.roundToPx() }.coerceAtLeast(1)
    val bitmap = rememberProjectThumb(info, version, cache, limit)
    Box(modifier.size(68.dp).clip(RoundedCornerShape(8.dp)).background(Am.HomePanel)) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        if (!info.damaged) DurationBadge(info.durationMs)
    }
}

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.DurationBadge(durationMs: Int) {
    Text(
        remember(durationMs) { duration(durationMs) },
        Modifier.align(Alignment.BottomStart).padding(4.dp).background(Am.Navy, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
        color = Am.OnNavy, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(8.sp, 13.sp),
    )
}

internal fun Modifier.checkerboard(cell: Dp, light: Boolean = true): Modifier = drawWithCache {
    val c = cell.toPx()
    val dark = Path()
    for (row in 0 until (size.height / c).toInt() + 1) {
        for (col in 0 until (size.width / c).toInt() + 1) {
            if ((row + col) % 2 == 0) dark.addRect(Rect(col * c, row * c, (col + 1) * c, (row + 1) * c))
        }
    }
    onDrawBehind {
        drawRect(if (light) Color(0xFFE5E5E5) else Color(0xFF2B2E36))
        drawPath(dark, if (light) Color(0xFFCCCCCC) else Color(0xFF20232A))
    }
}

@Composable
private fun EmptyState(element: Boolean, modifier: Modifier) {
    if (!element) {
        Box(modifier.fillMaxSize().enterFade().padding(top = 190.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyProjectsArt()
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.home_empty_projects), color = Am.Navy, fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(stringResource(R.string.home_empty_projects_body), Modifier.padding(top = 6.dp).widthIn(max = 320.dp), color = Am.HomeMid, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(22.dp))
                BigButton(stringResource(R.string.home_create_project), Modifier.widthIn(min = 220.dp), icon = HomeIcons.Plus) { HomeChrome.newAsked = true }
            }
        }
        return
    }
    Box(modifier.fillMaxSize().enterFade()) {
        Column(Modifier.fillMaxWidth().padding(top = 243.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(if (element) R.string.home_empty_assets else R.string.home_empty_projects),
                color = Am.Navy, fontSize = 24.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold,
            )
            if (element) {
                Spacer(Modifier.height(8.dp))
                Text(promptText(), color = Am.Navy, fontSize = 17.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
            }
        }
        Icon(HomeIcons.ArrowDown, null, Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).size(56.dp), tint = Am.HomeInk)
    }
}

@Composable
private fun promptText(): AnnotatedString {
    val first = stringResource(R.string.home_asset_prompt_first)
    val bold = stringResource(R.string.home_asset_prompt_bold)
    return buildAnnotatedString {
        append(first + "\n")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
    }
}

@Composable
internal fun AppDropdown(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    shape: Shape = MaterialTheme.shapes.medium,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (app.renotion.platform.PlatformFeatures.desktop) {
        androidx.compose.material3.DropdownMenu(expanded, onDismissRequest, modifier,
            containerColor = containerColor, shape = shape, content = content)
    } else RefMenu(expanded, onDismissRequest, containerColor, shape, modifier.width(248.dp), 360.dp, content = content)
}

@Composable
internal fun RefMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    color: Color,
    shape: Shape,
    modifier: Modifier = Modifier,
    maxHeight: Dp = Dp.Unspecified,
    scroll: androidx.compose.foundation.ScrollState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!app.renotion.platform.PlatformFeatures.desktop && !LocalSettingsBubble.current) {
        androidx.compose.material3.DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = modifier.heightIn(max = maxHeight),
            scrollState = scroll ?: rememberScrollState(),
            shape = shape,
            containerColor = color,
        ) {
            val menu = this
            app.renotion.ui.editor.panels.NativeOverlayLayer { content(menu) }
        }
        return
    }
    app.renotion.ui.theme.MorphPresence(expanded) {
        app.renotion.ui.theme.MorphPopup(MenuPosition, onDismiss) { pivot ->
            app.renotion.ui.editor.panels.NativeOverlayLayer {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides androidx.compose.material3.contentColorFor(color),
                ) {
                    app.renotion.ui.theme.MorphColumn(pivot, Modifier.padding(if (app.renotion.platform.PlatformFeatures.desktop) 0.dp else 12.dp).softShadow(8.dp, shape).clip(shape).background(color)
                        .then(modifier).heightIn(max = maxHeight).verticalScroll(scroll ?: rememberScrollState()), shape, content)
                }
            }
        }
    }
}

private object MenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val preferredX = if (layoutDirection == LayoutDirection.Rtl) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val x = preferredX.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val above = anchorBounds.top - popupContentSize.height
        val y = when {
            anchorBounds.bottom <= maxY -> anchorBounds.bottom
            above >= 0 -> above
            else -> anchorBounds.bottom.coerceIn(0, maxY)
        }
        return IntOffset(x, y)
    }
}

@Composable
internal fun DeleteButton(label: Int, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AccentPill(stringResource(label), Modifier.fillMaxWidth(), enabled = true, primary = true,
        fill = colors.error, ink = colors.onError, onClick = action)
}

@Composable
internal fun RemovalDetails(name: String?, history: Boolean = false, users: List<String> = emptyList()) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (name != null) Text(stringResource(if (history) R.string.confirm_remove_history else R.string.confirm_remove_named, name))
        if (users.isNotEmpty()) Text(stringResource(R.string.home_delete_asset_used,
            users.take(6).joinToString(", ") + if (users.size > 6) ", …" else ""))
        Text(stringResource(R.string.confirm_remove_warning))
    }
}


// Keep the mask isolated from the title, search and status bar controls.
@Composable
internal fun Modifier.fadingHeader(source: androidx.compose.ui.graphics.layer.GraphicsLayer?, origin: () -> Offset): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val fade = Brush.verticalGradient(
                0f to Color.Black, .54f to Color.Black,
                .75f to Color.Black.copy(alpha = .82f),
                .9f to Color.Black.copy(alpha = .28f), 1f to Color.Transparent,
            )
            onDrawWithContent {
                drawContent()
                drawRect(fade, blendMode = BlendMode.DstIn)
            }
        }
        .glassBackdrop(source, origin, Am.HomeBg, .35f, 20.dp, underlay = Am.HomeBg)

@Composable
internal fun Modifier.safeHeader() = windowInsetsPadding(
    WindowInsets.statusBars.union(WindowInsets.captionBar).union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
)

@Composable
internal fun rememberProjectDuplicator(store: ProjectStore, onFinished: () -> Unit): (List<String>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    return duplicate@{ ids ->
        if (busy || ids.isEmpty()) return@duplicate
        busy = true
        app.renotion.platform.Toast.makeText(context, context.getString(R.string.home_duplicating), app.renotion.platform.Toast.LENGTH_SHORT).show()
        scope.launch {
            try {
                val failed = withContext(Dispatchers.IO) {
                    ids.count { id ->
                        runCatching { store.duplicate(id) }
                            .onFailure { app.renotion.platform.Log.w("AMStore", "cannot duplicate $id", it) }
                            .getOrNull() == null
                    }
                }
                if (failed > 0) {
                    app.renotion.platform.Toast.makeText(context, context.getString(R.string.home_create_project_failed), app.renotion.platform.Toast.LENGTH_LONG).show()
                }
                onFinished()
            } finally {
                busy = false
            }
        }
    }
}
