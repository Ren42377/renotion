package app.renotion.ui.home

import app.renotion.ui.theme.enterFade

import androidx.annotation.StringRes
import app.renotion.ui.AppDialog
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.renotion.R
import app.renotion.i18n.currentLanguage
import app.renotion.i18n.text
import app.renotion.library.AppSettings
import app.renotion.platform.BackHandler
import app.renotion.platform.LocalContext
import app.renotion.ui.theme.Am

private val iconPaths = mapOf(
    "palette" to "M12.5,6.5a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0 M16.5,10.5a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0 M7.5,7.5a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0 M5.5,12.5a1.0,1.0 0 1,0 2.0,0a1.0,1.0 0 1,0 -2.0,0 M12 2a10 10 0 0 0 0 20c1.1 0 2-.9 2-2 0-.5-.2-1-.5-1.3-.3-.4-.5-.8-.5-1.3 0-1.1.9-2 2-2h2.4a4.6 4.6 0 0 0 4.6-4.6C22 6 17.5 2 12 2z",
    "editor" to "M3.0,6.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0 M3.0,18.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0 M20 4 8.1 15.9M14.5 14.5 20 20M8.1 8.1 12 12",
    "play" to "M7 4l13 8-13 8z",
    "folder" to "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
    "ai" to "M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9zM19 16l.8 2.2L22 19l-2.2.8L19 22l-.8-2.2L16 19l2.2-.8z",
    "tools" to "M4.5,3.0h4.0a1.5,1.5 0 0 1 1.5,1.5v4.0a1.5,1.5 0 0 1 -1.5,1.5h-4.0a1.5,1.5 0 0 1 -1.5,-1.5v-4.0a1.5,1.5 0 0 1 1.5,-1.5z M15.5,3.0h4.0a1.5,1.5 0 0 1 1.5,1.5v4.0a1.5,1.5 0 0 1 -1.5,1.5h-4.0a1.5,1.5 0 0 1 -1.5,-1.5v-4.0a1.5,1.5 0 0 1 1.5,-1.5z M4.5,14.0h4.0a1.5,1.5 0 0 1 1.5,1.5v4.0a1.5,1.5 0 0 1 -1.5,1.5h-4.0a1.5,1.5 0 0 1 -1.5,-1.5v-4.0a1.5,1.5 0 0 1 1.5,-1.5z M15.5,14.0h4.0a1.5,1.5 0 0 1 1.5,1.5v4.0a1.5,1.5 0 0 1 -1.5,1.5h-4.0a1.5,1.5 0 0 1 -1.5,-1.5v-4.0a1.5,1.5 0 0 1 1.5,-1.5z",
    "backup" to "M20 16.5A4.5 4.5 0 0 0 17.5 8H16A6 6 0 1 0 4 14.3 M12 12v8M9 15l3-3 3 3",
    "globe" to "M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0 M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18",
    "help" to "M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0 M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.4-1 1-1 1.7M12 17h.01",
    "info" to "M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0 M12 11v6M12 7.5h.01",
    "chev" to "M9 6l6 6-6 6",
    "back" to "M19 12H5M11 6l-6 6 6 6",
    "alert" to "M12 8v5M12 16h.01 M10.3 3.9L2.4 18a2 2 0 0 0 1.7 3h15.8a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z",
    "bulb" to "M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z",
    "chat" to "M21 12a8 8 0 0 1-11.6 7.1L4 20l1-4.6A8 8 0 1 1 21 12z",
    "flag" to "M5 21V4M5 4h11l-2 4 2 4H5",
)

private val icons = HashMap<String, ImageVector>()

private fun icon(name: String): ImageVector = icons.getOrPut(name) {
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = name == "chev" || name == "back").addPath(
        pathData = addPathNodes(iconPaths.getValue(name)), fill = null, stroke = SolidColor(Color.White),
        strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
}

internal enum class SettingsSection(@StringRes val title: Int, val icon: String) {
    Customization(R.string.settings_section_customization, "palette"),
    Editor(R.string.settings_group_editor, "editor"),
    Playback(R.string.settings_group_playback, "play"),
    Projects(R.string.settings_group_projects, "folder"),
    Ai(R.string.settings_section_ai, "ai"),
    Backup(R.string.settings_group_backup, "backup"),
    Tools(R.string.home_tab_tools, "tools"),
    Language(R.string.settings_language, "globe"),
    Help(R.string.settings_help, "help"),
    Advanced(R.string.settings_section_advanced, "alert"),
}

private val Ease = tween<Float>(280, easing = FastOutSlowInEasing)

@Composable
internal fun SettingsPage(
    settings: AppSettings,
    onRestored: () -> Unit,
    active: Boolean,
    bottomPadding: Dp,
    onClose: () -> Unit,
) {
    var open by remember { mutableStateOf<SettingsSection?>(HomeChrome.settingsSection) }
    LaunchedEffect(HomeChrome.settingsSection) {
        HomeChrome.settingsSection?.let { open = it; HomeChrome.settingsSection = null }
    }
    var about by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var crashLogs by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(false) }
    var demoNote by remember { mutableStateOf(false) }
    var whatsNew by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    val mainScroll = rememberScrollState()
    BackHandler(active) { if (open != null) open = null else onClose() }
    fun choose(section: SettingsSection) {
        when (section) {
            SettingsSection.Tools -> tools = true
            SettingsSection.Language -> language = true
            else -> open = section
        }
    }
    Box(Modifier.fillMaxSize().background(Am.HomeBg)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            androidx.compose.runtime.CompositionLocalProvider(LocalSettingsBubble provides true) {
                Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                    AnimatedContent(open, transitionSpec = {
                        val forward = targetState != null
                        (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { if (forward) it / 5 else -it / 5 } + fadeIn(tween(240, 60))) togetherWith
                            (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { if (forward) -it / 5 else it / 5 } + fadeOut(tween(160)))
                    }, label = "settings") { page ->
                        if (page == null) Main(settings, mainScroll, ::choose, { whatsNew = true }, { about = true }, { crashLogs = true }, bottomPadding)
                        else Page(page, settings, onRestored, { help = true }, { demoNote = it }, bottomPadding) { open = null }
                    }
                }
            }
        }
        if (language) app.renotion.ui.editor.panels.NativeOverlayLayer { app.renotion.ui.onboarding.LanguageDialog { language = false } }
        if (tools) app.renotion.ui.editor.panels.NativeOverlayLayer { CustomizeToolsSheet(settings) { tools = false } }
        if (help) app.renotion.ui.editor.panels.NativeOverlayLayer { HelpScreen { help = false } }
        if (about) app.renotion.ui.editor.panels.NativeOverlayLayer { AboutScreen(settings) { about = false } }
        if (crashLogs) app.renotion.ui.editor.panels.NativeOverlayLayer { CrashLogsScreen { crashLogs = false } }
        if (whatsNew) CurrentWhatsNew(settings) { whatsNew = false }
        if (demoNote) AppDialog(
            onDismissRequest = { demoNote = false },
            title = { Text(stringResource(R.string.demo_mode_is_on), color = Am.Navy) },
            text = { Text(stringResource(R.string.the_media_picker_lists_only_albums), color = Am.Navy) },
            confirmButton = { DialogPill(stringResource(R.string.ok)) { demoNote = false } },
            containerColor = Am.Card,
        )
    }
}

@Composable
private fun SettingsList(
    title: String, scroll: ScrollState, bottomPadding: Dp, spacing: Dp,
    onBack: (() -> Unit)? = null, content: @Composable () -> Unit,
) {
    val source = rememberGlassSource(true)
    var offset by remember { mutableStateOf(Offset.Unspecified) }
    var headerHeight by remember { mutableStateOf(53.dp) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().onGloballyPositioned { offset = it.positionInRoot() }
                .recordGlassSource(source).background(Am.HomeBg).verticalScroll(scroll)
                .padding(horizontal = 16.dp).padding(top = headerHeight + 8.dp, bottom = bottomPadding + 20.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) { content() }
        Box(Modifier.fillMaxWidth().onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
            .clip(androidx.compose.ui.graphics.RectangleShape)
            .glassBackdrop(source, { offset }, Am.HomeBg, 0.78f, 14.dp).pointerInput(Unit) {}) {
            Header(title, scroll, onBack)
        }
    }
}

@Composable
private fun Header(title: String, scroll: ScrollState, onBack: (() -> Unit)?) {
    val pastHeader by remember(scroll) { derivedStateOf { scroll.value > 4 } }
    val lined by animateFloatAsState(if (pastHeader) 1f else 0f, Ease, label = "line")
    val colors = MaterialTheme.colorScheme
    Column {
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            if (onBack != null) Box(
                Modifier.align(Alignment.CenterStart).size(48.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).background(colors.surfaceContainerHigh.copy(alpha = 0.88f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon("back"), stringResource(R.string.home_back), Modifier.size(20.dp), tint = colors.onSurface)
                }
            }
            Text(title, Modifier.padding(horizontal = 52.dp, vertical = 8.dp).semantics { heading() },
                color = colors.onSurface, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).graphicsLayer { alpha = lined }.background(colors.outlineVariant.copy(alpha = 0.72f)))
    }
}

@Composable
private fun panelBrush(): Brush {
    val colors = MaterialTheme.colorScheme
    val surface = colors.surfaceContainerHigh
    return Brush.verticalGradient(listOf(
        lerp(surface, colors.primaryContainer, 0.14f).copy(alpha = 0.96f),
        surface.copy(alpha = 0.88f),
    ))
}

@Composable
private fun SettingsBubble(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(panelBrush())) { content() }
}

private data class SettingsLink(
    val title: String,
    val icon: ImageVector,
    val value: String? = null,
    val open: () -> Unit,
)

@Composable
private fun SettingsGroup(@StringRes title: Int, links: List<SettingsLink>) {
    val colors = MaterialTheme.colorScheme
    val brush = panelBrush()
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            stringResource(title), Modifier.padding(start = 12.dp, bottom = 4.dp).semantics { heading() },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge,
        )
        links.forEachIndexed { index, link ->
            val top = if (index == 0) 22.dp else 6.dp
            val bottom = if (index == links.lastIndex) 22.dp else 6.dp
            val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).enterFade(5.dp, 30 * index.coerceAtMost(4)).clip(shape).background(brush)
                    .clickable(role = Role.Button, onClick = link.open).padding(horizontal = 16.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(link.icon, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                Text(link.title, Modifier.weight(1f), color = colors.onSurface, style = MaterialTheme.typography.bodyLarge)
                link.value?.takeIf(String::isNotBlank)?.let {
                    Text(it, Modifier.widthIn(max = 108.dp), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(icon("chev"), null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun sectionLink(section: SettingsSection, value: String? = null, onOpen: (SettingsSection) -> Unit) =
    SettingsLink(stringResource(section.title), icon(section.icon), value) { onOpen(section) }

@Composable
private fun Main(
    settings: AppSettings, scroll: ScrollState, onOpen: (SettingsSection) -> Unit, onWhatsNew: () -> Unit,
    onAbout: () -> Unit, onCrashLogs: () -> Unit, bottomPadding: Dp,
) {
    val context = LocalContext.current
    val notes = remember(context) { WhatsNewNotes.currentName(context) != null }
    val connector = app.renotion.mcp.LocalMcp.current
    val general = listOf(
        sectionLink(SettingsSection.Customization, settings.themeLabel.text(), onOpen),
        sectionLink(SettingsSection.Language, currentLanguage(context).nativeName, onOpen),
        sectionLink(SettingsSection.Advanced, onOpen = onOpen),
    )
    val connectorLink = connector?.let {
        SettingsLink("MCP", HomeIcons.Link, if (it.enabled) "Aktif" else "Nonaktif") { it.showSettings = true }
    }
    val work = listOf(
        sectionLink(SettingsSection.Editor, onOpen = onOpen),
        sectionLink(SettingsSection.Playback, onOpen = onOpen),
        sectionLink(SettingsSection.Projects, onOpen = onOpen),
        sectionLink(SettingsSection.Backup, onOpen = onOpen),
        sectionLink(SettingsSection.Tools, onOpen = onOpen),
        sectionLink(SettingsSection.Ai, onOpen = onOpen),
    )
    val help = listOfNotNull(
        sectionLink(SettingsSection.Help, onOpen = onOpen),
        if (notes) SettingsLink(stringResource(R.string.settings_whats_new), HomeIcons.Notes, open = onWhatsNew) else null,
        SettingsLink(stringResource(R.string.crash_logs), icon("alert"), open = onCrashLogs),
        SettingsLink(stringResource(R.string.settings_about), icon("info"), app.renotion.platform.appVersion().trim().keptLeftToRight(), onAbout),
    )
    SettingsList(stringResource(R.string.settings), scroll, bottomPadding, 16.dp) {
        SettingsGroup(R.string.settings_group_general, general + listOfNotNull(connectorLink))
        SettingsGroup(R.string.settings_group_workspace, work)
        SettingsGroup(R.string.settings_section_support, help)
    }
}

@Composable
private fun Page(
    section: SettingsSection, settings: AppSettings, onRestored: () -> Unit, onHelp: () -> Unit, onDemoMode: (Boolean) -> Unit, bottomPadding: Dp, onBack: () -> Unit,
) {
    val scroll = rememberScrollState()
    SettingsList(stringResource(section.title), scroll, bottomPadding, 10.dp, onBack) {
        when (section) {
            SettingsSection.Customization -> {
                SettingsBubble { CustomizationAppearanceRows(settings) }
                SettingsBubble { CustomizationBehaviorRows(settings) }
            }
            SettingsSection.Editor -> {
                SettingsBubble { EditorBehaviorRows(settings) }
                SettingsBubble { EditorEmojiRow(settings) }
            }
            SettingsSection.Playback -> {
                SettingsBubble { PreviewRows(settings) }
                SettingsBubble { PreviewCopyRows(settings) }
            }
            SettingsSection.Projects -> {
                SettingsBubble { ProjectFileRows(settings) }
                if (app.renotion.platform.PlatformFeatures.exportFolders) SettingsBubble { ExportFolderRows(settings) }
                if (!app.renotion.ui.adaptive.deskLayout) SettingsBubble { MobileDataRow(settings) }
            }
            SettingsSection.Ai -> SettingsBubble { AiRows() }
            SettingsSection.Backup -> SettingsBubble { BackupRows(settings, onRestored) }
            SettingsSection.Help -> SettingsBubble {
                ActionRow(stringResource(R.string.settings_help), chevron = true, onClick = onHelp)
                Divider(16.dp)
                app.renotion.ui.tutorial.TutorialRows(settings)
            }
            SettingsSection.Advanced -> {
                SettingsBubble { PlaybackAdvancedRows(settings) }
                if (settings.demoModeShown || app.renotion.Tier.has(app.renotion.Feature.AiSmooth) || app.renotion.Tier.has(app.renotion.Feature.AiEnhance)) {
                    SettingsBubble {
                        DemoModeRow(settings, onDemoMode)
                        if (settings.demoModeShown) Divider(16.dp)
                        AiGpuRow()
                    }
                }
            }
            SettingsSection.Tools, SettingsSection.Language -> Unit
        }
    }
}

@Composable
internal fun String.keptLeftToRight(): String =
    if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) "\u2066$this\u2069" else this
