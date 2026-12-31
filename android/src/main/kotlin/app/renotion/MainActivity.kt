package app.renotion

import app.renotion.ui.theme.TemplateTransition

import app.renotion.ui.editor.editorDrop
import app.renotion.ui.AppDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.renotion.platform.SystemBars
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import app.renotion.media.dropThumbnails
import app.renotion.ui.editor.LocalWide
import app.renotion.ui.editor.dropShapeIcons
import app.renotion.ui.editor.dropVideoThumbnails
import app.renotion.ui.editor.distrustVideoThumbnails
import app.renotion.ui.editor.recheckVideoThumbnails
import app.renotion.ui.editor.isTablet
import app.renotion.ui.editor.tabletEditor
import app.renotion.ui.editor.LocalTablet
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.renotion.compat.EffectMigration
import app.renotion.compat.oldAlightImport
import app.renotion.compat.withReimportTipShown
import app.renotion.effects.readAddedEffectUri
import app.renotion.editor.EditorState
import app.renotion.editor.MultiSelect
import app.renotion.engine.EngineThread
import app.renotion.library.AppSettings
import app.renotion.library.DiskThread
import app.renotion.library.ProjectSaver
import app.renotion.library.ProjectVersions
import app.renotion.library.Recovery
import app.renotion.library.RecoveryHandler
import app.renotion.library.RecoveryOffer
import app.renotion.library.ImportFailed
import app.renotion.library.HomeImportBatch
import app.renotion.library.ProjectLinkImportFailure
import app.renotion.library.stoppableImport
import app.renotion.library.ImportReport
import app.renotion.library.Importer
import app.renotion.library.MediaKeeper
import app.renotion.library.MediaRelink
import app.renotion.library.ProjectStore
import app.renotion.library.TemplateStore
import app.renotion.model.Layer
import app.renotion.model.XmlNode
import app.renotion.model.formatFloats
import kotlinx.coroutines.job
import app.renotion.ui.home.EmbedRequest
import app.renotion.ui.home.TemplateEditor
import app.renotion.model.Scene
import app.renotion.model.withCopiedLayerIds
import app.renotion.model.ShapeCatalog
import app.renotion.ui.editor.effects.AddedEffectDialogs
import app.renotion.ui.editor.effects.AddedEffectImport
import app.renotion.ui.editor.EditorScreen
import app.renotion.ui.export.ExportScreen
import app.renotion.ui.home.HomeScreen
import app.renotion.ui.home.LowMemoryNotice
import app.renotion.i18n.Ltr
import app.renotion.i18n.UiText
import app.renotion.i18n.inAppLanguage
import app.renotion.ui.onboarding.FirstRun
import app.renotion.ui.onboarding.Onboarding
import app.renotion.ui.home.OpenFailedDialog
import app.renotion.ui.home.OpeningOverlay
import app.renotion.ui.home.ClosedDialog
import app.renotion.library.CrashEntry
import app.renotion.library.CrashLogs
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.renotion.ui.home.UnsupportedPhone
import app.renotion.ui.home.autoBackupIfDue
import app.renotion.ui.home.VersionHistory
import app.renotion.ui.theme.PressIndication
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import app.renotion.ui.editor.MediaPicks
import app.renotion.ui.theme.Am
import androidx.compose.ui.zIndex
import app.renotion.ui.home.DialogPill
import app.renotion.ui.home.HomeProjectFileTypes

class MainActivity : ComponentActivity() {
    private val visualPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) MediaPicks.addPictures(listOf(uri))
    }
    private val filePicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { MediaPicks.addPictures(it) }
    private val soundPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { MediaPicks.addSounds(it) }
    private val treePicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) app.renotion.platform.LinkedMediaTrees.picked(applicationContext, uri)
    }
    private val projectPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) importUris(it) }
    internal lateinit var store: ProjectStore
    internal lateinit var settings: AppSettings
    internal val mcp by lazy { if (BuildConfig.MCP_ENABLED) app.renotion.mcp.McpService.attach(this) else null }
    internal lateinit var templates: TemplateStore
    internal val engine by lazy { EngineThread(background = Am.PreviewBg.toArgb(), context = applicationContext) { settings.openGl } }
    internal val addedEffects by lazy { AddedEffectImport(applicationContext) { engine } }
    private var addedEffectsOnHome by mutableStateOf(false)
    internal var editor by mutableStateOf<EditorState?>(null)
    private var crashSaver: RecoveryHandler? = null
        private set
    private val crashProject = { editor?.project }
    private val sendChanged: () -> Unit = { projectsChanged++ }
    private val sendImporter: suspend (java.io.File) -> List<ImportReport> = { file -> importProjectFiles(listOf(Uri.fromFile(file)), quiet = true) }
    private val sendOpener: (String) -> Unit = ::open
    internal var closingEditor by mutableStateOf(false)
    internal val canControlHome get() = editor == null && startupChecked && firstRun == null && !opening && !openingProject &&
        !closingEditor && editingTemplate == null && exportingFromList == null && !recovering && recovered == null
    internal val mcpScreen get() = when {
        opening || openingProject -> "opening"
        closingEditor -> "closing"
        saveFailed -> "saveFailed"
        editingTemplate != null -> "template"
        recovered != null -> "recovery"
        exportingFromList != null || editor?.exportOpen == true -> "export"
        editor != null -> "editor"
        else -> "home"
    }
    private var returningHome by mutableStateOf<kotlinx.coroutines.CompletableDeferred<Unit>?>(null)
    private var exportingFromList by mutableStateOf<Scene?>(null)
    private var imported by mutableStateOf<List<ImportReport>>(emptyList())
    private var sharedMedia by mutableStateOf<List<SharedMedia>>(emptyList())
    private var editingTemplate by mutableStateOf<String?>(null)
    private var firstRun by mutableStateOf<FirstRun?>(null)
    private var startupChecked by mutableStateOf(false)
    private var recovering by mutableStateOf(false)
    private var chooseLinkApp by mutableStateOf<java.net.URI?>(null)
    private var openAlightJob: kotlinx.coroutines.Job? = null
    private var projectLinkInput by mutableStateOf<String?>(null)
    private var opening by mutableStateOf(false)
    private var openingProject by mutableStateOf(false)
    private var openFailed by mutableStateOf<String?>(null)
    private var openJob: kotlinx.coroutines.Job? = null
    private var closeAnyway = false
    private var saveFailed by mutableStateOf(false)
    private var historyFor by mutableStateOf<Triple<String, String, Boolean>?>(null)
    internal var projectsChanged by mutableIntStateOf(0)
    private lateinit var recovery: Recovery
    private var recovered by mutableStateOf<RecoveryOffer?>(null)
    private var crashed by mutableStateOf<CrashEntry?>(null)
    private var importFailed by mutableStateOf<String?>(null)
    private var engineProblem by mutableStateOf<String?>(null)
    private var problemShown by mutableStateOf(false)
    private var elementNav: ((String) -> Unit)? = null
    private var effectLanguage = ""
    internal var memoryLow: () -> Boolean = { false }
    private var deskNewTick by mutableIntStateOf(0)
    private var deskSheet by mutableStateOf<DeskSheet?>(null)
    private val deskMenu = object : app.renotion.desk.DeskMenuHost {
        override val context: Context get() = this@MainActivity
        override val editor: EditorState? get() = this@MainActivity.editor
        override val canStartProject: Boolean get() = editor == null && editingTemplate == null && exportingFromList == null && deskSheet == null && app.renotion.ui.home.DeskModals.open == 0
        override val canImportLink: Boolean get() = canStartProject && !opening && !openingProject && projectLinkInput == null
        override val linkedFolders: List<Pair<String, () -> Unit>> get() = app.renotion.platform.LinkedMediaTrees.saved(this@MainActivity).map { raw ->
            val tree = Uri.parse(raw)
            (app.renotion.platform.LinkedMediaTrees.folderName(tree) ?: raw) to { app.renotion.platform.LinkedMediaTrees.unlinkFor(tree) }
        }
        override fun newProject() { deskNewTick++ }
        override fun openSettings() { deskSheet = DeskSheet.Settings }
        override fun importMedia() = MediaPicks.openFiles()
        override fun importProjects() = projectPicker.launch(HomeProjectFileTypes)
        override fun importLink() { projectLinkInput = "" }
        override fun closeProject() = closeEditor()
        override fun openHelp() { deskSheet = DeskSheet.Help }
        override fun openShortcuts() { deskSheet = DeskSheet.Shortcuts }
        override fun openAbout() { deskSheet = DeskSheet.About }
        override fun openCrashLogs() { deskSheet = DeskSheet.CrashLogs }
    }
    private val deskBurger: @androidx.compose.runtime.Composable () -> Unit = {
        app.renotion.desk.DeskBurger(Am.TopBar.luminance() > 0.5f) { app.renotion.desk.deskMenus(deskMenu) }
    }
    internal var afterImport: () -> Unit = {}

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(newBase.inAppLanguage())

    override fun onCreate(savedInstanceState: Bundle?) {
        val started = SystemClock.elapsedRealtime()
        SystemBars.screen(this, !app.renotion.platform.systemDark(this))
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT < 28) window.setSoftInputMode(window.attributes.softInputMode or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        app.renotion.i18n.keepLegacyLanguage(this)
        app.renotion.i18n.AppText.install(this)
        app.renotion.platform.MobileData.install(this)
        app.renotion.desk.ShortcutPlatform.prefs = getSharedPreferences("desk", MODE_PRIVATE)
        app.renotion.desk.DeskShortcuts.reload()
        app.renotion.media.MediaBackend.ffampReaders = app.renotion.ffamp.FfampMedia
        android.util.Log.i("AMMedia", "Media reader: ${if (app.renotion.media.MediaReader.ffamp(this)) "FFamp" else "Standard"}")
        effectLanguage = app.renotion.i18n.currentLanguage(this).tag
        app.renotion.platform.Peripherals.refresh(this)
        getSystemService(android.hardware.input.InputManager::class.java)?.registerInputDeviceListener(devices, null)
        store = ProjectStore(this)
        app.renotion.ui.theme.Themes.device = app.renotion.ui.theme.Themes.deviceFor(false, resources.configuration.smallestScreenWidthDp)
        app.renotion.ui.editor.panels.NativeSwitch.draw = { checked, enabled, _, modifier, change ->
            app.renotion.ui.home.GlassSwitch(checked, change, modifier, enabled)
            true
        }
        settings = AppSettings(this, mono = ::monochromePalette)
        followScreenSize(resources.configuration)
        if (BuildConfig.DEBUG) app.renotion.platform.DeskDetect.forced = intent.getBooleanExtra("desklayout", false)
        app.renotion.platform.DeskDetect.refresh(this)
        templates = TemplateStore(this)
        recovery = Recovery(File(filesDir, "recovery"))
        CrashLogs.install(this)
        CrashLogs.graphicsMb = { android.os.Debug.MemoryInfo().also(android.os.Debug::getMemoryInfo).getMemoryStat("summary.graphics")?.toLongOrNull()?.div(1024) ?: -1L }
        app.renotion.library.StallWatch.start(this)
        crashSaver = RecoveryHandler.install(recovery) { editor?.let { it.projectId to it.project } }
        val reopen = savedInstanceState?.getString(OPEN_PROJECT)
        lifecycleScope.launch {
            try {
                val (offer, crash) = withContext(DiskThread.dispatcher) { runCatching { recovery.pending(store) }.getOrNull() to runCatching { CrashLogs.collect(applicationContext) }.getOrNull() }
                crashed = crash
                recovered = offer
                if (reopen != null && offer?.id != reopen && editor == null && !opening && !openingProject) {
                    openingProject = true
                    openJob = lifecycleScope.launch {
                        try {
                            val state = openNow(reopen) ?: return@launch
                            state.frame = savedInstanceState.getInt(OPEN_FRAME).coerceIn(0, state.scene.lastFrame)
                            if (savedInstanceState.containsKey(OPEN_LAYER)) state.selectedId = savedInstanceState.getLong(OPEN_LAYER)
                            if (state.selected == null) state.selectedId = null
                        } finally { openingProject = false }
                    }
                }
            } finally { startupChecked = true }
        }
        lifecycleScope.launch {
            kotlinx.coroutines.delay(15_000)
            while (editor != null || opening || editingTemplate != null || exportingFromList != null || firstRun != null || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) kotlinx.coroutines.delay(30_000)
            autoBackupIfDue(applicationContext, settings)
            app.renotion.library.sweepStorageDaily(applicationContext)
        }
        lifecycleScope.launch(Dispatchers.IO) { ShapeCatalog.load(applicationContext) }
        lifecycleScope.launch(Dispatchers.IO) { app.renotion.ai.AiDevice.recover(applicationContext) }
        val openElement: (String) -> Unit = { id ->
            editor?.let { it.playing = false; it.commitTyping(); it.endGesture(); it.saver.snapshot(it.project) }
            MultiSelect.clear()
            open(id)
        }
        elementNav = openElement
        ownSharedHooks()
        app.renotion.media.MediaLibrarySource.linkedMedia = app.renotion.platform.LinkedMediaTrees::listVisual
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { editor }.collectLatest { state ->
                if (state == null) return@collectLatest
                while (true) {
                    androidx.compose.runtime.snapshotFlow { MediaPicks.waitingFor(state.projectId) }.first { it > 0 }
                    MediaPicks.deliver(state, applicationContext)
                }
            }
        }
        watchMemory()
        TestHooks.start(this)
        lifecycleScope.launch { androidx.compose.runtime.snapshotFlow { settings.openGl }.drop(1).collect { engine.restart() } }
        lifecycleScope.launch { engineWorks() }
        firstRun = FirstRun.of(settings, TestHooks.onboarding(intent).takeIf { savedInstanceState == null })
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 &&
            intent.action == app.renotion.mcp.OPEN_MCP_SETTINGS) mcp?.showSettings = true
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Am.HomeBg.toArgb()))
        importShared()
        if (savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) receiveAlightLink(intent)
        setContent {
            app.renotion.ui.theme.ThemeFadeHost {
            ObserveAppearance(settings)
            LaunchedEffect(settings.theme, LocalConfiguration.current.uiMode) {
                app.renotion.mcp.McpWidgetUpdates.refresh(applicationContext)
            }
            val open = editor
            val editorTheme = (open != null && open.toolOpen == 0) || editingTemplate != null
            RenotionTheme(editorTheme) { app.renotion.ui.theme.UiFontTheme(GoogleSans) {
            val light = if (editorTheme) Am.editorIsLight else Am.homeIsLight
            val homeBg = Am.HomeBg
            LaunchedEffect(homeBg) { window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(homeBg.toArgb())) }
            LaunchedEffect(light) { SystemBars.screen(this@MainActivity, light) }
            LaunchedEffect(settings.allowLandscape) { followScreenSize(resources.configuration) }
            val density = LocalDensity.current.density
            val fontScale = LocalDensity.current.fontScale
            val dense = remember(density, fontScale) { Density(density, fontScale.coerceAtMost(EDITOR_FONT_LIMIT)) }
            val softPress = isTablet(androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp)
            val editorPress = remember(Am.PressEditor, softPress) { PressIndication(Am.PressEditor, soft = softPress) }
            val homePress = remember(Am.PressHome, softPress) { PressIndication(Am.PressHome, soft = softPress) }
            val systemHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
            val haptics = remember(systemHaptics) { app.renotion.platform.AppHaptics(applicationContext, systemHaptics) { settings.vibration } }
            val origin = remember { app.renotion.ui.theme.LaunchBounds() }
            val tool = remember { app.renotion.ui.theme.LaunchBounds() }
            CompositionLocalProvider(app.renotion.ui.theme.LocalLaunch provides origin,
                app.renotion.ui.theme.LocalToolLaunch provides tool,
                app.renotion.mcp.LocalMcp provides mcp, androidx.compose.ui.platform.LocalHapticFeedback provides haptics, LocalIndication provides if (open == null) homePress else editorPress, LocalDensity provides remember(density, fontScale) { Density(density, fontScale.coerceAtMost(UI_FONT_LIMIT)) }) {
                val first = firstRun
                val screen = when {
                    open != null -> "editing a project"
                    first != null -> "first start"
                    editingTemplate != null -> "editing a template"
                    else -> "home"
                }
                LaunchedEffect(screen) { CrashLogs.onScreen(screen) }
                // The SurfaceView must be laid out and attached before the engine can
                // present a frame. Keep the outgoing screen opaque above it until then.
                val homeAlpha = remember { androidx.compose.animation.core.Animatable(if (open == null) 1f else 0f) }
                val homeVisible by remember { androidx.compose.runtime.derivedStateOf { homeAlpha.value > 0f } }
                val returning = returningHome
                var homeLoaded by remember(returning) { mutableStateOf(false) }
                // Keep an existing progress indicator through the handoff from
                // loading to rendering, then fade it out with the previous screen.
                val enteringEditor = open != null && returning == null && homeVisible
                LaunchedEffect(open, returning) {
                    when {
                        open == null -> homeAlpha.snapTo(1f)
                        returning != null -> {
                            kotlinx.coroutines.withTimeoutOrNull(800) { androidx.compose.runtime.snapshotFlow { homeLoaded }.first { it } }
                            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                            homeAlpha.animateTo(1f, androidx.compose.animation.core.tween(210))
                            returning.complete(Unit)
                        }
                        homeAlpha.value > 0f -> {
                            kotlinx.coroutines.withTimeoutOrNull(1800) {
                                open.engine.presented.first { surface ->
                                    surface != null && surface === (open.previewSurface as? android.view.SurfaceView)?.holder?.surface
                                }
                            }
                            androidx.compose.runtime.withFrameNanos { }
                            homeAlpha.animateTo(0f, androidx.compose.animation.core.tween(250))
                        }
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    if (open == null && first != null) {
                        Onboarding(settings, first, { engine }) {
                            firstRun = null
                        }
                    } else if (open == null || returning != null || homeVisible) {
                        Box(Modifier.fillMaxSize().zIndex(1f).graphicsLayer {
                            alpha = homeAlpha.value
                            scaleX = .982f + .018f * alpha
                            scaleY = scaleX
                        }.background(Am.HomeBg)) {
                            val config = LocalConfiguration.current
                            CompositionLocalProvider(LocalWide provides tabletEditor(config.smallestScreenWidthDp, config.screenWidthDp), LocalTablet provides isTablet(config.smallestScreenWidthDp)) {
                                if (app.renotion.ui.adaptive.deskLayout) androidx.compose.runtime.SideEffect { homeLoaded = true }
                                if (app.renotion.ui.adaptive.deskLayout) Column(Modifier.fillMaxSize().background(Am.HomeBg).windowInsetsPadding(WindowInsets.safeDrawing)) {
                                    DeskMenuRow(Am.HomeBg) { app.renotion.desk.DeskBurger(Am.HomeBg.luminance() > 0.5f) { app.renotion.desk.deskMenus(deskMenu) } }
                                    Box(Modifier.fillMaxWidth().weight(1f)) {
                                        app.renotion.desk.DeskTyping.Track {
                                            app.renotion.ui.home.DeskHome(
                                                store, settings, onOpen = ::open, onExport = ::exportFromList,
                                                imported = if (projectLinkInput == null) imported else emptyList(), onImportShown = { imported = emptyList() },
                                                onImportFiles = { importUris(it) }, onHomeImport = ::importHomeFiles,
                                                onTemplate = ::openTemplate, onTemplateProject = ::projectFromTemplate,
                                                onHistory = { historyFor = Triple(it.id, it.title, it.damaged) }, onSettings = deskMenu::openSettings, changes = projectsChanged,
                                                newTick = deskNewTick, onCollect = ::collectMedia, engine = { engine },
                                                onImportLink = { if (!opening && !openingProject) projectLinkInput = "" },
                                                dropEnabled = projectLinkInput == null && editingTemplate == null && exportingFromList == null && !opening && deskSheet == null,
                                            )
                                        }
                                    }
                                } else HomeScreen(
                                    store, settings, onOpen = ::open, onExport = ::exportFromList,
                                    onReady = { homeLoaded = true },
                                    imported = if (projectLinkInput == null) imported else emptyList(), onImportShown = { imported = emptyList() },
                                    onImportFile = { importUris(listOf(it)) }, onHomeImport = ::importHomeFiles,
                                    onTemplate = ::openTemplate, onTemplateProject = ::projectFromTemplate,
                                    onHistory = { historyFor = Triple(it.id, it.title, it.damaged) }, onCollect = ::collectMedia, changes = projectsChanged, engine = { engine },
                                    onImportLink = { if (!opening && !openingProject) projectLinkInput = "" },
                                    dropEnabled = projectLinkInput == null && editingTemplate == null && exportingFromList == null && !opening,
                                )
                            }
                            editingTemplate?.let { id ->
                                TemplateTransition(origin, { editingTemplate = null }) { close ->
                                    CompositionLocalProvider(LocalDensity provides dense) { TemplateEditor(id, engine, settings, onClose = close, onContinue = ::projectFromTemplate) }
                                }
                            }
                            exportingFromList?.let { ExportScreen(it, 0, engine, settings, fromProjectList = true) { exportingFromList = null } }
                            app.renotion.ui.export.PresetSharing.preset?.let { app.renotion.ui.export.PresetShareScreen(it, engine, settings) { app.renotion.ui.export.PresetSharing.preset = null } }
                            LowMemoryNotice()
                        }
                    }
                    if (open != null) {
                        Box(Modifier.fillMaxSize().editorDrop(open)) {
                            val embed = EmbedRequest.templateId
                            if (embed != null) CompositionLocalProvider(LocalDensity provides dense) { TemplateEditor(embed, engine, settings, onClose = { endEmbed(open) }) { scene -> embedTemplate(open, scene) } }
                            else {
                                val screen = LocalConfiguration.current
                                CompositionLocalProvider(LocalWide provides tabletEditor(screen.smallestScreenWidthDp, screen.screenWidthDp), LocalTablet provides isTablet(screen.smallestScreenWidthDp), app.renotion.ui.editor.panels.LocalVibration provides settings.vibration, LocalDensity provides dense) {
                                    key(open) { Ltr { app.renotion.desk.DeskTyping.Track { CompositionLocalProvider(app.renotion.ui.home.LocalImportLink provides { if (!opening && !openingProject) projectLinkInput = "" }, app.renotion.desk.LocalDeskMenu provides deskBurger) { EditorScreen(open, onExit = ::closeEditor) } } } }
                                }
                            }
                            if (open.exportOpen) ExportScreen(open.exportScene, open.exportFrame, engine, settings, fromProjectList = false, group = open.inGroup) { open.exportOpen = false }
                        }
                    }
                    if (open != null && (closingEditor || homeVisible)) {
                        Box(Modifier.fillMaxSize().zIndex(2f).pointerInput(Unit) { awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        } })
                    }
                }
                app.renotion.mcp.AccessIndicator(ready = first == null && startupChecked)
                if ((opening || openingProject || enteringEditor) && !addedEffects.handlingProject) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        alpha = if (enteringEditor) homeAlpha.value else 1f
                    }) {
                        OpeningOverlay(fading = { enteringEditor && homeAlpha.value < 1f }) { openJob?.cancel() }
                    }
                }
                AddedEffectDialogs(addedEffects, showImport = first == null && (!addedEffectsOnHome || open == null))
                chooseLinkApp?.let { link ->
                    AppDialog(
                        onDismissRequest = { chooseLinkApp = null },
                        title = { Text(stringResource(R.string.project_link_open_with), color = Am.Navy) },
                        text = {
                            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                                DialogPill(applicationInfo.loadLabel(packageManager).toString(), Modifier.fillMaxWidth()) { chooseLinkApp = null; projectLinkInput = link.toString() }
                                DialogPill("Alight Motion", Modifier.fillMaxWidth()) { chooseLinkApp = null; openInAlight(link) }
                            }
                        },
                        confirmButton = { DialogPill(stringResource(R.string.cancel), primary = false) { chooseLinkApp = null } },
                        containerColor = Am.Card,
                    )
                }
                projectLinkInput?.let { input ->
                    androidx.compose.runtime.key(input) {
                        app.renotion.ui.home.ProjectLinkDialog(
                            onDismiss = { projectLinkInput = null },
                            initialValue = input,
                            onOpen = { id, template ->
                                editor?.let { it.playing = false; it.commitTyping(); it.endGesture(); it.saver.snapshot(it.project) }
                                if (template) openTemplate(id) else open(id)
                            },
                        ) { uri, alightShare ->
                            importProjectFiles(listOf(uri), asProjects = alightShare, fromLink = true).firstOrNull()?.id
                        }
                    }
                }
                app.renotion.ui.home.MobileDataDialog()
                app.renotion.ui.home.DeviceSendHost()
                app.renotion.ui.home.ToolHost()
                LaunchedEffect(editor) { if (editor != null) deskSheet = null }
                deskSheet?.let { sheet -> DeskSheetHost(sheet) { deskSheet = null } }
                engineProblem?.takeIf { problemShown }?.let { UnsupportedPhone(it) { problemShown = false } }
                openFailed?.let { id -> OpenFailedDialog({ openFailed = null; historyFor = Triple(id, "", false) }) { openFailed = null } }
                importFailed?.let { reason ->
                    AppDialog(
                        onDismissRequest = { importFailed = null },
                        text = {
                            Column {
                                Text(stringResource(R.string.home_import_failed, reason), color = Am.Navy)
                            }
                        },
                        confirmButton = { DialogPill(stringResource(R.string.ok)) { importFailed = null } },
                        containerColor = Am.Card,
                    )
                }
                if (saveFailed && open != null) AppDialog(
                    onDismissRequest = { saveFailed = false },
                    text = { Text(stringResource(R.string.home_close_save_failed)) },
                    confirmButton = { DialogPill(stringResource(R.string.home_save_failed_retry)) { saveFailed = false; closeEditor() } },
                    dismissButton = { DialogPill(stringResource(R.string.home_save_failed_leave), primary = false, editor = true) { saveFailed = false; closeAnyway = true; closeEditor() } },
                    containerColor = Am.Field, textContentColor = Am.OnDark,
                )
                if (open?.historyOpen == true) VersionHistory(store, open.projectId, open.project.title, engine, onRestore = { restoreVersion(open.projectId, it) }, editor = true) { open.historyOpen = false }
                historyFor?.let { (id, title, damaged) ->
                    VersionHistory(store, id, title, engine, onRestore = { restoreVersion(id, it) }, onDelete = if (damaged) { { deleteDamaged(id) } } else null) { historyFor = null }
                }
                val offer = recovered
                val homeFree = open == null && first == null && startupChecked && !opening && !openingProject && !recovering && editingTemplate == null && exportingFromList == null && app.renotion.ui.export.PresetSharing.preset == null && offer == null && crashed == null && !problemShown && imported.isEmpty()
                if (problemShown) Unit
                else if (open == null && !opening && (offer != null || crashed != null)) ClosedDialog(
                    crashed, offer?.title,
                    onRestore = { seenCrash(); offer?.let { answerRecovery(it, true) } },
                    onDiscard = { seenCrash(); offer?.let { answerRecovery(it, false) } },
                    onClose = { seenCrash() },
                ) else if (homeFree && openFailed == null && importFailed == null && historyFor == null && sharedMedia.isNotEmpty()) {
                    SharedMediaDialog(sharedMedia, store, projectsChanged, { openShared(null) }, ::openShared) { sharedMedia = emptyList() }
                }
            }
        } } }
        }
        Log.i("AMStart", "onCreate took ${SystemClock.elapsedRealtime() - started} ms")
        androidx.core.view.OneShotPreDrawListener.add(window.decorView) {
            Log.i("AMStart", "first frame after ${SystemClock.elapsedRealtime() - started} ms")
            window.decorView.post {
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching { app.renotion.export.MediaStoreExport(applicationContext).discardAbandoned() }
                    runCatching { app.renotion.platform.keepFolderGrants(applicationContext) }
                    runCatching { app.renotion.library.sweepStaleTemps(filesDir, cacheDir) }
                    runCatching { app.renotion.ai.AiModel.dropReplaced(applicationContext) }
                }
            }
        }
    }



    internal fun openTemplate(id: String) {
        if (opening || openingProject) return
        openingProject = true
        openJob = lifecycleScope.launch { try { if (engineWorks()) editingTemplate = id } finally { openingProject = false } }
    }

    @androidx.compose.runtime.Composable
    private fun DeskSheetHost(sheet: DeskSheet, onClose: () -> Unit) {
        when (sheet) {
            DeskSheet.Settings -> app.renotion.ui.home.SettingsPage(settings, onRestored = { projectsChanged++ }, active = true, bottomPadding = 0.dp, onClose = onClose)
            DeskSheet.Help -> app.renotion.ui.home.HelpScreen(onClose = onClose)
            DeskSheet.Shortcuts -> app.renotion.ui.home.HelpScreen("keyboard-shortcuts.html", onClose = onClose)
            DeskSheet.About -> app.renotion.ui.home.AboutScreen(settings, onClose)
            DeskSheet.CrashLogs -> app.renotion.ui.home.CrashLogsScreen(onClose)
        }
    }

    private fun ownSharedHooks() {
        CrashLogs.project = crashProject
        app.renotion.editor.ElementNav.open = elementNav
        MediaPicks.install(
            this,
            { visualPicker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            { filePicker.launch(arrayOf("image/*", "video/*", "audio/*")) },
            { soundPicker.launch(arrayOf("audio/*", "application/ogg", "application/x-flac")) },
        ) { editor?.projectId }
        app.renotion.platform.LinkedMediaTrees.install(this, applicationContext) { treePicker.launch(null) }
        app.renotion.ui.home.DeviceSend.importer = sendImporter
        app.renotion.ui.home.DeviceSend.opener = sendOpener
        app.renotion.ui.home.DeviceSend.changed = sendChanged
    }

    private fun networkOnline(): Boolean? = runCatching {
        val connectivity = getSystemService(android.net.ConnectivityManager::class.java)
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrNull()

    private fun receiveAlightLink(intent: Intent) {
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull()
            else -> null
        } ?: return
        val link = app.renotion.library.externalAlightLink(text) ?: return
        openAlightJob?.cancel()
        val offerChoice = intent.action == Intent.ACTION_VIEW &&
            runCatching { packageManager.getApplicationInfo(AlightPackage, 0).enabled }.getOrDefault(false)
        if (offerChoice) {
            projectLinkInput = null
            chooseLinkApp = link
        } else {
            chooseLinkApp = null
            projectLinkInput = link.toString()
        }
    }

    private fun openInAlight(link: java.net.URI) {
        openAlightJob = lifecycleScope.launch {
            val http = app.renotion.library.projectFileHttp(link)
            try {
                val share = kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
                    app.renotion.library.resolveAlightPage(link, http)
                }
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(share.toString())).setPackage(AlightPackage))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: app.renotion.platform.MobileDataRefused) {
                importFailed = getString(R.string.mobile_data_refused)
            } catch (_: Exception) {
                importFailed = getString(R.string.project_link_alight)
            } finally {
                http.abort()
            }
        }
    }

    private fun importShared() {
        val fromHandOff = ImportHandOff.take()
        val uris = if (fromHandOff.isNotEmpty()) {
            intent?.putExtra(ImportHandOff.EXTRA_CONSUMED, true)
            fromHandOff.map(Uri::parse)
        } else if (intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 && !intent.getBooleanExtra(ImportHandOff.EXTRA_CONSUMED, false)) {
            intent.putExtra(ImportHandOff.EXTRA_CONSUMED, true)
            val fromClip = intent.clipData?.let { clip -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } }.orEmpty()
            fromClip.ifEmpty { intent.getStringArrayListExtra(ImportHandOff.EXTRA_URIS).orEmpty().map(Uri::parse) }
        } else {
            emptyList()
        }
        if (uris.isEmpty()) return
        val target = editor?.takeUnless { closingEditor }
        lifecycleScope.launch {
            val (effects, remaining) = withContext(Dispatchers.IO) {
                uris.map { uri -> uri to readAddedEffectUri(applicationContext, uri) }.partition { it.second != null }
            }
            if (effects.isNotEmpty()) {
                if (editor != null) {
                    addedEffectsOnHome = true
                    closeEditor()
                }
                addedEffects.present(effects.mapNotNull { it.second })
            }
            val classified = withContext(Dispatchers.IO) { remaining.map { (uri, _) -> uri to readSharedMedia(uri) } }
            val projects = classified.filter { it.second == null }.map { it.first }
            if (projects.isNotEmpty()) importUris(projects, classifyEffects = false)
            val media = classified.mapNotNull { it.second }
            if (media.isEmpty()) return@launch
            if (target != null && editor === target && !closingEditor) queueSharedMedia(target.projectId, media)
            else sharedMedia += media
        }
    }

    private fun openShared(id: String?) {
        val media = sharedMedia
        if (media.isEmpty() || editor != null || opening || openingProject) return
        openingProject = true
        openJob = lifecycleScope.launch {
            try {
                val project = id ?: try { createSharedProject(applicationContext, store, settings, media) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.w("AMImport", "cannot create a project from shared media", e); null }
                if (project == null) {
                    Toast.makeText(this@MainActivity, getString(R.string.home_create_project_failed), Toast.LENGTH_LONG).show()
                    return@launch
                }
                val state = openNow(project) ?: return@launch
                sharedMedia = sharedMedia.drop(media.size)
                queueSharedMedia(state.projectId, media)
            } finally { openingProject = false }
        }
    }

    private fun importUris(uris: List<Uri>, classifyEffects: Boolean = true) {
        lifecycleScope.launch {
            val projects = if (classifyEffects) {
                val (effects, remaining) = withContext(Dispatchers.IO) {
                    uris.map { uri -> uri to readAddedEffectUri(applicationContext, uri) }.partition { it.second != null }
                }
                addedEffects.present(effects.mapNotNull { it.second })
                remaining.map { it.first }
            } else uris
            if (projects.isNotEmpty()) importProjectFiles(projects)
        }
    }

    private suspend fun importHomeFiles(uris: List<Uri>, assets: Boolean): List<UiText> {
        val batch = HomeImportBatch(assets, this)
        importProjectFiles(uris, homeBatch = batch)
        return batch.messages()
    }

    internal suspend fun importProjectFiles(
        uris: List<Uri>, asProjects: Boolean = false, fromLink: Boolean = false, quiet: Boolean = false, homeBatch: HomeImportBatch? = null,
    ): List<ImportReport> =
        kotlinx.coroutines.coroutineScope {
            val progress = coroutineContext[app.renotion.library.LinkProgressReporter]
            val reports = ArrayList<ImportReport>()
            var failure: String? = null
            var presetsAdded = 0
            val overlay = !opening && !quiet && !fromLink && homeBatch == null
            if (overlay) { opening = true; openJob = coroutineContext.job }
            val importJob = coroutineContext.job
            app.renotion.export.ImportRun.begin(this@MainActivity, R.string.import_notify_title) { importJob.cancel() }
            try {
                CrashLogs.during("importing") { withContext(Dispatchers.IO) {
                    val job = coroutineContext.job
                    val importer = Importer.forApp(applicationContext, store, asElement = homeBatch?.assets)
                    val presets = app.renotion.library.PresetStore(applicationContext)
                    for (uri in uris) try {
                        val items = importer.import(
                            onProgress = { fraction ->
                                app.renotion.export.ImportRun.progress = fraction.coerceIn(0f, 1f)
                                progress?.report(app.renotion.library.LinkImportUpdate(fraction = fraction * 0.88f))
                            },
                        ) { contentResolver.openInputStream(uri)?.stoppableImport(job) }
                        withContext(Dispatchers.Main) { addedEffects.confirmImported(items, store) }
                        reports += items.map { it.copy(bundledEffects = emptyMap()) }.mapNotNull {
                            afterImport()
                            if (homeBatch != null) it
                            else if (it.community?.preset == true && presets.adopt(store, it.id, templates::localize) != null) null.also { presetsAdded++ }
                            else if (!it.template) it else if (asProjects) it.copy(template = false) else templates.adopt(store, it.id, engine)?.let { id -> it.copy(id = id) } ?: it.copy(template = false)
                        }
                        if (fromLink) {
                            reports.lastOrNull()?.let { report ->
                                progress?.report(
                                    app.renotion.library.LinkImportUpdate(
                                        fraction = 0.92f,
                                        title = report.title,
                                        detail = report.community?.creator?.takeIf { it.isNotBlank() },
                                        template = report.template,
                                    ),
                                )
                            }
                        }
                        homeBatch?.success(uri)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: OutOfMemoryError) {
                        Log.w("AMImport", "no memory left to import $uri", e)
                        val reason = getString(R.string.crash_reason_memory)
                        if (homeBatch != null) homeBatch.failure(uri, reason) else failure = failure ?: reason
                    } catch (e: Exception) {
                        Log.w("AMImport", "cannot import $uri", e)
                        val reason = (e as? ImportFailed)?.text?.resolve(this@MainActivity) ?: getString(R.string.backup_open_failed).takeIf { e is SecurityException } ?: e.message ?: getString(R.string.library_err_unsupported_type)
                        if (homeBatch != null) homeBatch.failure(uri, reason) else failure = failure ?: reason
                    }
                } }
            } finally {
                if (overlay) opening = false
                projectsChanged++
                app.renotion.export.ImportRun.end(if (importJob.isCancelled) null else failure == null)
            }
            if (!fromLink && !quiet) failure?.let { importFailed = it }
            if (presetsAdded > 0) Toast.makeText(this@MainActivity, getString(R.string.community_added_preset), Toast.LENGTH_SHORT).show()
            if (reports.isNotEmpty() && !fromLink && !quiet && homeBatch == null) imported = reports
            var drawn = false
            for (report in reports) if (!report.template) {
                val scene = withContext(Dispatchers.IO) { store.load(report.id)?.also { engine.fonts?.fetchMissing(it) } } ?: continue
                if (fromLink) {
                    val sizeBytes = withContext(Dispatchers.IO) { uris.firstOrNull()?.path?.let { java.io.File(it).length() } ?: 0L }
                    progress?.report(
                        app.renotion.library.LinkImportUpdate(
                            fraction = 0.95f,
                            title = scene.title,
                            detail = app.renotion.ui.home.linkSceneDetails(scene, sizeBytes, report.community?.creator),
                        ),
                    )
                }
                drawn = saveThumbnail(scene, scene.totalTime / 2, report.id) || drawn
                if (fromLink) {
                    progress?.report(
                        app.renotion.library.LinkImportUpdate(
                            fraction = 0.99f,
                            thumbnail = store.thumbnailFile(report.id).takeIf { it.exists() },
                        ),
                    )
                }
            } else if (fromLink) {
                val scene = withContext(Dispatchers.IO) { templates.load(report.id) }
                if (scene != null) {
                    val sizeBytes = withContext(Dispatchers.IO) { uris.firstOrNull()?.path?.let { java.io.File(it).length() } ?: 0L }
                    progress?.report(
                        app.renotion.library.LinkImportUpdate(
                            fraction = 0.96f,
                            title = scene.title,
                            detail = app.renotion.ui.home.linkSceneDetails(scene, sizeBytes, report.community?.creator),
                            thumbnail = withContext(Dispatchers.IO) { templates.list().firstOrNull { it.id == report.id }?.thumbnail },
                        ),
                    )
                }
            }
            if (drawn) projectsChanged++
            if (fromLink || quiet) failure?.let { throw ProjectLinkImportFailure(it) }
            reports
        }

    private fun installFonts(state: EditorState) {
        val library = engine.fonts ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            library.fetchMissing(state.project) {
                kotlinx.coroutines.delay(30_000)
                while (editor === state && networkOnline() == false) kotlinx.coroutines.delay(5_000)
                editor === state
            }
        }
    }

    private suspend fun saveThumbnail(scene: Scene, timeMs: Int, id: String, file: java.io.File = store.thumbnailFile(id)): Boolean {
        val longSide = maxOf(scene.width, scene.height, 1)
        return engine.stillPng(scene, timeMs, (256 * scene.width / longSide).coerceAtLeast(1), (256 * scene.height / longSide).coerceAtLeast(1), file)
    }

    private fun projectFromTemplate(scene: Scene) {
        if (opening) return
        opening = true
        openJob = lifecycleScope.launch {
            val project = try { withContext(Dispatchers.IO) { templates.createProject(scene, store) } }
            catch (e: java.io.IOException) {
                Toast.makeText(this@MainActivity, getString(R.string.home_create_project_failed), Toast.LENGTH_LONG).show()
                return@launch
            } finally { opening = false }
            editingTemplate = null
            open(project)
        }
    }

    private fun endEmbed(state: EditorState) {
        EmbedRequest.templateId = null
        engine.setScene(state.scene)
    }

    private fun embedTemplate(state: EditorState, template: Scene) {
        if (opening) return
        opening = true
        openJob = lifecycleScope.launch {
            val local = try { withContext(Dispatchers.IO) { templates.localize(template, store.mediaDir(state.projectId)) } }
            catch (e: java.io.IOException) {
                Toast.makeText(this@MainActivity, getString(R.string.template_add_failed), Toast.LENGTH_LONG).show()
                return@launch
            } finally { opening = false }
            val start = state.scene.frameStart(state.frame)
            val id = Layer.newId()
            val copied = local.withCopiedLayerIds().node
            val inner = copied.copy(children = copied.children.filterNot { it.name == "media" })
            val layer = Layer(XmlNode("embedScene", linkedMapOf("id" to "$id", "label" to local.title.ifBlank { getString(R.string.template) }, "startTime" to "$start", "endTime" to "${start + local.totalTime}"),
                listOf(XmlNode("transform", children = listOf(XmlNode("location", mapOf("value" to formatFloats(floatArrayOf(state.scene.width / 2f, state.scene.height / 2f, 0f)))))), inner)))
            state.edit { it.add(layer, local.media) }
            state.selectedId = id
            endEmbed(state)
        }
    }

    internal val migration by lazy { EffectMigration.read(applicationContext) }

    private suspend fun loadInBackground(id: String): Scene? {
        opening = true
        val started = SystemClock.elapsedRealtime()
        var tip = false
        val scene = try {
            val loaded = CrashLogs.during("opening a project") {
                withContext(DiskThread.dispatcher) {
                    runCatching { store.snapshot(id) }
                    store.load(id)
                }
            }
            loaded?.let { scene ->
                withContext(Dispatchers.IO) {
                    ShapeCatalog.load(applicationContext)
                    migration.migrate(MediaRelink.relink(this@MainActivity, scene)).scene
                        .let { if (it.oldAlightImport()) it.withReimportTipShown().also { tip = true } else it }.also {
                        if (it != scene) try { store.save(id, it) } catch (e: java.io.IOException) { Log.e("AMStore", "cannot save the updated project $id", e) }
                    }
                }
            }.also { Log.i("AMStart", "project $id loaded in ${SystemClock.elapsedRealtime() - started} ms") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e("AMStore", "cannot open project $id", e)
            null
        } finally {
            opening = false
        }
        if (scene == null) openFailed = id
        if (tip) Toast.makeText(this, getString(R.string.alight_reimport_tip), Toast.LENGTH_LONG).show()
        return scene
    }

    private fun exportFromList(id: String) {
        if (opening || openingProject) return
        openingProject = true
        openJob = lifecycleScope.launch { try { if (engineWorks()) exportingFromList = loadInBackground(id) } finally { openingProject = false } }
    }

    internal fun open(id: String) {
        if (opening || openingProject || closingEditor) return
        openingProject = true
        openJob = lifecycleScope.launch { try { openNow(id) } finally { openingProject = false } }
    }

    private suspend fun engineWorks(): Boolean {
        val problem = (kotlinx.coroutines.withTimeoutOrNull(30_000) { engine.startProblem().await() ?: "" } ?: "engine start timed out").ifEmpty { return true }
        engineProblem = problem
        problemShown = true
        return false
    }

    internal suspend fun openNow(id: String): EditorState? {
        if (!engineWorks()) return null
        val gate = mcp?.app?.ioGate
        gate?.lock()
        val scene = try { mcp?.app?.flush(id); loadInBackground(id) } finally { gate?.unlock() } ?: return null
        addedEffects.confirmMissing(scene, id)
        return prepareOpenedProject(id, scene, emptyList()).also { editor = it; mcp?.app?.attached(it) }
    }

    private fun prepareOpenedProject(id: String, scene: Scene, path: List<Long>): EditorState {
        val saver = ProjectSaver(id, store, recovery, failed = { runOnUiThread { Toast.makeText(this, getString(R.string.home_save_project_failed), Toast.LENGTH_LONG).show() } })
        return EditorState(id, scene, store, engine, settings, saver).also { next ->
            mcp?.app?.let { workspace -> next.documentCommitted = { workspace.userEdit(id, it) } }
            path.forEach(next::enterGroup)
            installFonts(next)
            CrashLogs.opened(scene)
        }
    }

    internal fun collectMedia(id: String) {
        if (opening) return
        opening = true
        openJob = lifecycleScope.launch {
            val result = try { withContext(Dispatchers.IO) {
                runCatching {
                    store.load(id)?.let { scene ->
                        MediaKeeper(store, { uri -> contentResolver.openInputStream(Uri.parse(uri)) }).collect(id, MediaRelink.relink(this@MainActivity, scene)).also {
                            if (it.copied > 0) {
                                store.snapshot(id)
                                store.save(id, it.scene)
                            }
                        }
                    }
                }.onFailure { Log.e("AMStore", "cannot collect the media of $id", it) }.getOrNull()
            } } finally { opening = false }
            projectsChanged++
            val message = when {
                result == null -> getString(R.string.home_collect_unreadable_project)
                result.copied == 0 && result.unreadable == 0 && !result.noSpace && result.scene.media.any { result.scene.isMissing(it.uri) } -> getString(R.string.home_collect_missing)
                result.copied == 0 && result.unreadable == 0 && !result.noSpace -> getString(R.string.home_collect_already_kept)
                else -> listOfNotNull(
                    result.copied.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.home_collect_copied, it, it.toString()) },
                    result.unreadable.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.home_collect_could_not_read, it, it.toString()) },
                    getString(R.string.home_collect_storage_full).takeIf { result.noSpace },
                ).joinToString(" ")
            }
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun seenCrash() {
        crashed?.let { CrashLogs.markShown(applicationContext, it.time) }
        crashed = null
    }

    private fun answerRecovery(offer: RecoveryOffer, restore: Boolean) {
        recovering = true
        recovered = null
        lifecycleScope.launch {
            try {
                val done = withContext(DiskThread.dispatcher) {
                    runCatching { if (restore) recovery.restore(store, offer) else recovery.discard(store, offer) }
                        .onFailure { Log.e("AMStore", "cannot answer the recovery of ${offer.id}", it) }.isSuccess
                }
                projectsChanged++
                when {
                    !done -> Toast.makeText(this@MainActivity, getString(R.string.home_restore_edits_failed), Toast.LENGTH_LONG).show()
                    restore -> open(offer.id)
                    else -> recovered = withContext(DiskThread.dispatcher) { runCatching { recovery.pending(store) }.getOrNull() }
                }
            } finally { recovering = false }
        }
    }

    private fun deleteDamaged(id: String) {
        historyFor = null
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { store.delete(id, getExternalFilesDir(null)?.resolve("ai")) }
            projectsChanged++
        }
    }

    internal fun restoreVersion(id: String, version: ProjectVersions.Version) {
        val state = editor?.takeIf { it.projectId == id }
        state?.let { it.playing = false; it.commitTyping(); it.endGesture(); it.historyOpen = false }
        opening = true
        historyFor = null
        openJob = lifecycleScope.launch {
            val failure = try {
                if (state != null) {
                    val flushed = withContext(Dispatchers.IO) {
                        try {
                            state.saver.flush().get()
                            !state.saver.failing
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e("AMStore", "cannot save edits before restoring $id", e)
                            false
                        }
                    }
                    if (!flushed) {
                        Toast.makeText(this@MainActivity, getString(R.string.home_restore_version_failed), Toast.LENGTH_LONG).show()
                        return@launch
                    }
                }
                withContext(DiskThread.dispatcher) {
                    runCatching { store.restore(id, version) }.onFailure { Log.e("AMStore", "cannot restore a version of $id", it) }.exceptionOrNull()
                }
            } finally { opening = false }
            projectsChanged++
            when {
                failure != null -> Toast.makeText(this@MainActivity, getString(if (failure is ProjectStore.DamagedVersion) R.string.home_restore_version_damaged else R.string.home_restore_version_failed), Toast.LENGTH_LONG).show()
                state != null && editor === state -> openNow(id)
                else -> Toast.makeText(this@MainActivity, getString(R.string.home_version_restored), Toast.LENGTH_SHORT).show()
            }
        }
    }

    internal fun closeEditor() {
        val closing = editor ?: return
        if (closingEditor) return
        closingEditor = true
        closing.playing = false
        app.renotion.editor.PreviewCache.remove()
        closing.commitTyping()
        closing.endGesture()
        closing.leaveGroups()
        val scene = closing.scene
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { closing.saver.flush().get() } }
            if (closing.saver.failing && !closeAnyway) {
                closingEditor = false
                saveFailed = true
                return@launch
            }
            closeAnyway = false
            CrashLogs.closed(scene)
            closing.saver.snapshot(scene)
            engine.audio?.release()
            MultiSelect.clear()
            try {
                val id = closing.projectId
                val thumbnail = store.thumbnailFile(id)
                val temp = java.io.File(thumbnail.parentFile, thumbnail.name + ".tmp")
                val saved = withContext(Dispatchers.IO) { store.revision(id) }
                val drawn = kotlinx.coroutines.withTimeoutOrNull(1200) { saveThumbnail(scene, closing.timeMs, id, temp) } == true
                if (withContext(Dispatchers.IO) { (drawn && saved != null && store.revision(id)?.let {
                    it.fileKey() == saved.fileKey() && it.lastModifiedTime() == saved.lastModifiedTime() && it.size() == saved.size()
                } == true && temp.renameTo(thumbnail)).also { temp.delete() } }) projectsChanged++
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                Log.w("AMStore", "Could not refresh thumbnail", failure)
            }
            if (editor === closing) {
                val ready = kotlinx.coroutines.CompletableDeferred<Unit>()
                returningHome = ready
                // The activity's composition can be paused while the app is in the background.
                kotlinx.coroutines.withTimeoutOrNull(1400) { ready.await() }
                editor = null
                returningHome = null
                engine.still = null
            }
            closingEditor = false
            addedEffectsOnHome = false
            if (editor == null) {
                withContext(kotlinx.coroutines.NonCancellable) { runCatching { engine.forgetMedia() } }
                freeMemory(TRIM_RUNNING_LOW)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        settings.refreshSystemAppearance()
        app.renotion.i18n.AppText.install(this)
        val language = app.renotion.i18n.currentLanguage(this).tag
        if (effectLanguage.isNotEmpty() && language != effectLanguage) engine.relabelEffects(this)
        effectLanguage = language
        followScreenSize(newConfig)
        app.renotion.platform.DeskDetect.refresh(this)
    }

    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val state = editor
        val side = event.keyCode == android.view.KeyEvent.KEYCODE_BACK || event.keyCode == android.view.KeyEvent.KEYCODE_FORWARD
        val slide = app.renotion.ui.editor.DeskTimelineControls.slide
        if (state != null && side && slide != null && event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) slide(event.keyCode == android.view.KeyEvent.KEYCODE_FORWARD)
            return true
        }
        if (state != null && (event.action == android.view.KeyEvent.ACTION_DOWN || event.action == android.view.KeyEvent.ACTION_UP) && app.renotion.platform.DeskKeys.handle(state, androidx.compose.ui.input.key.KeyEvent(event), ::closeEditor)) return true
        if (firstRun == null && app.renotion.platform.DeskKeys.global(androidx.compose.ui.input.key.KeyEvent(event), deskMenu)) return true
        if (state != null && event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE && (app.renotion.ui.adaptive.deskLayout || app.renotion.platform.Peripherals.keyboard)) {
            val taken = super.dispatchKeyEvent(event)
            if (event.action == android.view.KeyEvent.ACTION_DOWN) escapeTaken = taken
            else if (event.action == android.view.KeyEvent.ACTION_UP && !taken && !escapeTaken && !event.isCanceled && onBackPressedDispatcher.hasEnabledCallbacks()) {
                app.renotion.ui.adaptive.DeskLayout.escaping = true
                try { onBackPressedDispatcher.onBackPressed() } finally { app.renotion.ui.adaptive.DeskLayout.escaping = false }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private var escapeTaken = false

    private val devices = object : android.hardware.input.InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = peripheralsChanged()
        override fun onInputDeviceRemoved(deviceId: Int) = peripheralsChanged()
        override fun onInputDeviceChanged(deviceId: Int) = peripheralsChanged()
    }

    private fun peripheralsChanged() {
        app.renotion.platform.Peripherals.refresh(this)
        app.renotion.platform.DeskDetect.refresh(this)
    }

    private fun followScreenSize(config: Configuration) {
        val tablet = isTablet(config.smallestScreenWidthDp)
        val free = app.renotion.platform.Peripherals.landscapeFree(isInMultiWindowMode, tablet, settings.allowLandscape)
        val wanted = if (free) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (requestedOrientation != wanted) requestedOrientation = wanted
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == app.renotion.mcp.OPEN_MCP_SETTINGS) mcp?.showSettings = true
        if (BuildConfig.DEBUG && intent.hasExtra("desklayout")) {
            app.renotion.platform.DeskDetect.forced = intent.getBooleanExtra("desklayout", false)
            app.renotion.platform.DeskDetect.refresh(this)
        }
        importShared()
        receiveAlightLink(intent)
        TestHooks.newIntent(this, intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        editor?.let { state ->
            outState.putString(OPEN_PROJECT, state.projectId)
            outState.putInt(OPEN_FRAME, state.frame)
            state.selectedId?.let { outState.putLong(OPEN_LAYER, it) }
        }
    }

    internal var touching = false
        private set
    private var touchEpoch = 0
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            touching = true
            touchEpoch++
        }
        return try { super.dispatchTouchEvent(event) } finally {
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                touching = false
                val epoch = touchEpoch
                val target = editor
                if (target != null) window.decorView.postDelayed({
                    if (epoch == touchEpoch && !touching && editor === target && target.gestureOpen &&
                        !app.renotion.editor.Glide.running && !target.playing && target.typing == null && !target.addingMedia) target.endGesture()
                }, 220)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        distrustVideoThumbnails()
        touching = false
        editor?.let { if (it.gestureOpen && it.typing == null && !it.addingMedia) it.endGesture() }
        editor?.saver?.flush()
        app.renotion.export.ExportRun.resumeService(this)
        app.renotion.export.DownloadRun.resumeService(this)
    }

    override fun onStart() {
        super.onStart()
        app.renotion.export.ImportRun.visible = true
    }

    override fun onStop() {
        super.onStop()
        app.renotion.export.ImportRun.visible = false
        editor?.let { it.playing = false; engine.audio?.stop() }
    }

    override fun onDestroy() {
        mcp?.detach(this)
        super.onDestroy()
        getSystemService(android.hardware.input.InputManager::class.java)?.unregisterInputDeviceListener(devices)
        if (app.renotion.editor.ElementNav.open === elementNav) app.renotion.editor.ElementNav.open = null
        elementNav = null
        MediaPicks.release(this)
        app.renotion.platform.LinkedMediaTrees.release(this)
        crashSaver?.current = { null }
        if (CrashLogs.project === crashProject) CrashLogs.project = { null }
        if (app.renotion.ui.home.DeviceSend.importer === sendImporter) app.renotion.ui.home.DeviceSend.importer = null
        if (app.renotion.ui.home.DeviceSend.opener === sendOpener) app.renotion.ui.home.DeviceSend.opener = null
        if (app.renotion.ui.home.DeviceSend.changed === sendChanged) app.renotion.ui.home.DeviceSend.changed = {}
        app.renotion.export.ExportEngine.release(engine)
    }

    private fun watchMemory() {
        if (android.os.Build.VERSION.SDK_INT < 34) return
        val manager = getSystemService(android.app.ActivityManager::class.java) ?: return
        val info = android.app.ActivityManager.MemoryInfo()
        memoryLow = {
            manager.getMemoryInfo(info)
            val rt = Runtime.getRuntime()
            val heapUsed = rt.totalMemory() - rt.freeMemory()
            val heapHot = rt.maxMemory() > 0L && heapUsed * 100L >= rt.maxMemory() * 82L
            val minAvail = maxOf(info.threshold * 2L, minOf(info.totalMem / 6L, 768L shl 20))
            info.lowMemory || info.availMem <= minAvail || heapHot
        }
        lifecycleScope.launch {
            var low = false
            var trimmed = -MEMORY_REST_MS
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                while (true) {
                    val now = memoryLow()
                    if (now && !low && SystemClock.elapsedRealtime() - trimmed >= MEMORY_REST_MS) {
                        trimmed = SystemClock.elapsedRealtime()
                        Log.i("AMStart", "the phone is low on memory")
                        freeMemory(TRIM_RUNNING_LOW)
                    }
                    low = now
                    kotlinx.coroutines.delay(MEMORY_CHECK_MS)
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        freeMemory(level)
    }

    private fun freeMemory(level: Int) {
        CrashLogs.memoryWarning(level)
        app.renotion.editor.PreviewCache.trim(level)
        if (level < TRIM_RUNNING_LOW) return
        dropThumbnails()
        dropVideoThumbnails()
        dropShapeIcons()
        app.renotion.ui.editor.dropBrushPreviews()
        app.renotion.fonts.clearTextLayoutCache()
        engine.trimMemory()
        app.renotion.ai.BackgroundRemoval.release()
    }

    override fun onResume() {
        super.onResume()
        settings.refreshSystemAppearance()
        ownSharedHooks()
        engine.refreshMedia()
        lifecycleScope.launch { recheckVideoThumbnails(applicationContext) }
    }

    private enum class DeskSheet { Settings, Help, Shortcuts, About, CrashLogs }

    private companion object {
        const val AlightPackage = "com.alightcreative.motion"
        const val OPEN_PROJECT = "openProject"
        const val OPEN_FRAME = "openFrame"
        const val OPEN_LAYER = "openLayer"
        const val UI_FONT_LIMIT = 2f
        const val EDITOR_FONT_LIMIT = 1.3f
        const val TRIM_RUNNING_LOW = 10
        const val MEMORY_CHECK_MS = 5_000L
        const val MEMORY_REST_MS = 60_000L
    }
}

@androidx.compose.runtime.Composable
private fun DeskMenuRow(color: Color, menu: @androidx.compose.runtime.Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(44.dp).background(color)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            menu()
            Text("Renotion", Modifier.padding(start = 8.dp), color = if (color.luminance() > 0.5f) Am.Navy else Am.OnDark, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        if (app.renotion.ui.home.DeskModals.open > 0) Box(
            Modifier.matchParentSize().background(Color.Black.copy(alpha = app.renotion.ui.home.DeskModals.ScrimAlpha * app.renotion.ui.home.DeskModals.fade))
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        )
    }
}
