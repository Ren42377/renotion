package app.renotion.ui.editor

import app.renotion.model.shownName
import app.renotion.ui.editor.panels.buttonLabel
import app.renotion.ui.adaptive.deskLayout
import app.renotion.ui.tutorial.tutorialTarget
import app.renotion.ui.tutorial.tutorialGuard
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.res.stringResource
import app.renotion.R
import app.renotion.editor.MultiSelect
import app.renotion.editor.EditorPanel
import app.renotion.editor.EditorState
import app.renotion.editor.deleteSelected
import app.renotion.editor.rename
import app.renotion.editor.renameLayer
import app.renotion.editor.stepBack
import app.renotion.model.addEffect
import app.renotion.model.effects
import app.renotion.ui.home.handCursor
import app.renotion.ui.home.hoverFill
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.pressScale
import app.renotion.ui.theme.Presence
import app.renotion.ui.theme.animatedBackground
import app.renotion.ui.theme.enterFade
import app.renotion.ui.theme.withUiFont
import app.renotion.ui.HoldName

private val Underline get() = Am.Caption

enum class BarPlace { Whole, Project, Layer }

@Composable
fun EditorTopBar(state: EditorState, onExit: () -> Unit, modifier: Modifier = Modifier, place: BarPlace = BarPlace.Whole) {
    if (place != BarPlace.Project) {
        (state.drawing as? app.renotion.editor.PointMode)?.let {
            PointTopBar(state, it, modifier)
            return
        }
        if (MultiSelect.active && state.sourcePick == null) {
            MultiTopBar(state, modifier)
            return
        }
    }
    val layer = if (place == BarPlace.Project) null else state.selectedId?.let { state.scene.layer(it) }
    if (place == BarPlace.Layer && layer == null) {
        Box(modifier.background(Am.Button))
        return
    }
    val inPanel = layer != null && state.panel != EditorPanel.Tools
    val railEffects = place == BarPlace.Layer && LocalRail.current && state.panel == EditorPanel.Effects && layer != null
    val focus = LocalFocusManager.current
    var settingsOpen by remember { mutableStateOf(false) }
    var layerMenuOpen by remember { mutableStateOf(false) }
    var parentMenuOpen by remember { mutableStateOf(false) }
    var effectsMenuOpen by remember { mutableStateOf(false) }
    var copyingEffects by remember { mutableStateOf(false) }
    val color = if (inPanel) Am.Field else Am.TopBar
    fun act(action: () -> Unit) {
        focus.clearFocus()
        action()
    }
    val cell = Modifier.width(if (app.renotion.platform.PlatformFeatures.desktop) 40.dp else 48.dp).fillMaxHeight()
    if (copyingEffects && layer != null) {
        val catalog by state.engine.effects.collectAsState()
        app.renotion.ui.editor.panels.CopyEffectsDialog(
            layer.effects.map { catalog.find(it["id"] ?: "")?.name ?: it["id"]?.substringAfterLast('.') ?: "" },
            { copyingEffects = false },
        ) { ticked ->
            app.renotion.editor.EffectClipboard.copy(layer.effects, ticked)
            copyingEffects = false
        }
    }
    Row(modifier.animatedBackground(color), verticalAlignment = Alignment.CenterVertically) {
        val crumbs = layer == null && state.inGroup
        if (railEffects) {
            Spacer(cell)
        } else if (place == BarPlace.Project && !crumbs) Spacer(Modifier.width(8.dp))
        else if (!crumbs) TopButton(
            if (layer == null) ChromeIcons.Exit else ChromeIcons.Back,
            stringResource(if (layer == null) R.string.topbar_exit_to_project_list else R.string.topbar_back), color, cell.tutorialTarget(if (layer == null) null else "back"),
        ) {
            act { if (layer == null) onExit() else state.stepBack() }
        }
        if (inPanel) {
            Text(
                stringResource(state.panel.title),
                Modifier.weight(1f).enterFade(),
                color = Am.OnDark,
                style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                textAlign = if (railEffects) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Left,
                maxLines = 1,
            )
            if (railEffects) {
                Box(cell) {
                    TopButton(ChromeIcons.More, stringResource(R.string.effects_more), color, Modifier.fillMaxSize()) { act { effectsMenuOpen = true } }
                    Presence(effectsMenuOpen) {
                        MenuPopup(RightEdge { it.bottom }, { effectsMenuOpen = false }) {
                            MenuRow(stringResource(R.string.effects_copy_effects), enabled = layer.effects.isNotEmpty()) { copyingEffects = true; effectsMenuOpen = false }
                            MenuRow(stringResource(if (app.renotion.editor.EffectClipboard.effects.size == 1) R.string.effects_paste_effect else R.string.effects_paste_effects), enabled = app.renotion.editor.EffectClipboard.effects.isNotEmpty(), divider = true) {
                                state.editSelected { app.renotion.editor.EffectClipboard.effects.fold(it) { next, effect -> next.addEffect(effect) } }
                                effectsMenuOpen = false
                            }
                        }
                    }
                }
                TopButton(ChromeIcons.Close, stringResource(R.string.action_close), color, cell.tutorialTarget("back")) { act { state.effectIndex = -1; state.panel = EditorPanel.Tools } }
            }
        } else if (crumbs) {
            Row(Modifier.weight(1f).padding(start = 8.dp).enterFade(), verticalAlignment = Alignment.CenterVertically) {
                GroupCrumbs(state, 15.sp) { act(it) }
            }
        } else {
            if (layer != null && state.inGroup) {
                Row(
                    Modifier.padding(start = 2.dp).widthIn(max = 104.dp).clip(RoundedCornerShape(6.dp)).background(Am.Field)
                        .clickable { act { state.exitGroup() } }.padding(horizontal = 6.dp, vertical = 4.dp).enterFade(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(SelectionIcons.Group, stringResource(R.string.group_leave), Modifier.size(16.dp), tint = Am.OnDark)
                    Spacer(Modifier.width(4.dp))
                    Text(state.groupNames.lastOrNull().orEmpty(), color = Am.OnDark, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            key(layer?.id) {
                val id = layer?.id
                NameField(state, layer?.shownName() ?: state.scene.title, Modifier.weight(1f).fillMaxHeight().enterFade(), clearable = layer?.label?.isNotBlank() == true, end = place == BarPlace.Project) { name ->
                    if (id == null) state.rename(name) else state.renameLayer(id, name)
                }
            }
        }
        if (layer == null) {
            ToolBadges()
            TopButton(ChromeIcons.Gear, stringResource(R.string.topbar_project_settings), color, cell.enterFade().tutorialTarget("gear")) { act { settingsOpen = true } }
            val exportLabel = stringResource(if (state.inGroup) R.string.export_group else R.string.topbar_export_share)
            val export = {
                act {
                    state.playing = false
                    state.exportOpen = true
                }
            }
            val splitBar = place == BarPlace.Project
            val prominent = splitBar || LocalWide.current
            val exportTarget = Modifier.enterFade().tutorialTarget("export")
            val wideCell = Modifier.width(52.dp).fillMaxHeight()
            val nativeCell = (if (prominent) wideCell else cell).then(exportTarget).tutorialGuard()
            if (NativeGlass.button?.invoke(ChromeIcons.Share.name, exportLabel, prominent, color, nativeCell, export) != true) {
                if (!app.renotion.platform.PlatformFeatures.desktop) {
                    val colors = androidx.compose.material3.MaterialTheme.colorScheme
                    androidx.compose.material3.IconButton(
                        onClick = export,
                        modifier = cell.then(exportTarget).tutorialGuard(),
                    ) {
                        Box(
                            Modifier.size(width = 34.dp, height = 32.dp).background(colors.primary, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(androidx.compose.ui.res.painterResource(R.drawable.symbol_download), exportLabel, Modifier.size(20.dp), tint = colors.onPrimary)
                            HoldName(exportLabel)
                        }
                    }
                } else if (splitBar) {
                    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Box(wideCell.then(exportTarget).tutorialGuard().clickable(press, null, onClick = export), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(40.dp, 28.dp).pressScale(press).background(Am.Accent, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                            Icon(ChromeIcons.Share, exportLabel, Modifier.size(18.dp), tint = Am.OnAccent)
                        }
                        HoldName(exportLabel)
                    }
                } else BarButton(ChromeIcons.Share, exportLabel, cell.then(exportTarget), onClick = export)
            }
        } else if (!inPanel) {
            Spacer(Modifier.width(5.dp))
            val parentLabel = stringResource(R.string.structure_link_parent)
            Box(cell.enterFade(), contentAlignment = Alignment.Center) {
                if (NativeGlass.button?.invoke("Parent", parentLabel, false, color, Modifier.fillMaxSize()) { act { parentMenuOpen = true } } != true) Box(Modifier.fillMaxSize().buttonLabel(parentLabel).clickable { act { parentMenuOpen = true } }, contentAlignment = Alignment.Center) { LayerParentIcon(ink = Am.OnDark) }
                HoldName(stringResource(R.string.structure_link_parent))
                Presence(parentMenuOpen) { ParentMenu(state) { parentMenuOpen = false } }
            }
            Spacer(Modifier.width(6.dp))
            TopButton(ChromeIcons.Trash, stringResource(R.string.topbar_delete_layer), color, cell.enterFade()) { act { state.deleteSelected() } }
            Spacer(Modifier.width(6.dp))
            TopButton(ChromeIcons.More, stringResource(R.string.topbar_layer_menu), color, cell.enterFade()) { act { layerMenuOpen = true } }
        }
        Presence(layer != null && !inPanel && layerMenuOpen) { LayerMenu(state) { layerMenuOpen = false } }
        Presence(settingsOpen) { ProjectSettingsPopup(state) { settingsOpen = false } }
    }
}

@Composable
internal fun RowScope.GroupCrumbs(state: EditorState, fontSize: TextUnit, act: (() -> Unit) -> Unit) {
    val names = state.groupNames
    Row(
        Modifier.weight(1f, fill = false).clip(RoundedCornerShape(6.dp)).background(Am.Field).crumbHover(6.dp).clickable { act { state.leaveGroups() } }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(SelectionIcons.ToProject, stringResource(R.string.group_leave), Modifier.size(16.dp), tint = Am.OnDark)
        Spacer(Modifier.width(4.dp))
        Text(state.project.title, color = Am.OnDark, fontSize = fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    names.forEachIndexed { i, name ->
        Icon(SelectionIcons.Previous, null, Modifier.padding(horizontal = 4.dp).size(16.dp), tint = Am.OnDarkDim)
        val last = i == names.lastIndex
        Text(name, (if (last) Modifier else Modifier.crumbHover(4.dp).clickable { act { state.exitTo(i + 1) } }).weight(1f, fill = false),
            color = if (last) Am.OnDark else Am.OnDarkDim, fontSize = fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Modifier.crumbHover(radius: androidx.compose.ui.unit.Dp): Modifier =
    if (deskLayout) clip(RoundedCornerShape(radius)).hoverFill(radius).handCursor() else this

internal fun typedName(typed: String, shown: String, clearable: Boolean = false): String? =
    if (clearable && typed.isBlank() && shown.isNotBlank()) "" else typed.trim().takeIf { typed != shown && it.isNotEmpty() && it != shown }

@Composable
private fun NameField(state: EditorState, value: String, modifier: Modifier, clearable: Boolean = false, end: Boolean = false, onCommit: (String) -> Unit) {
    val name = rememberEditableName(value, clearable, onCommit)
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box(
        modifier.drawBehind {
            if (end && !focused) return@drawBehind
            val inset = 4.dp.toPx()
            drawRect(Underline, Offset(inset, size.height - 8.dp.toPx()), Size(size.width - 2 * inset, 1.4.dp.toPx()))
        },
    ) {
        BasicTextField(
            name.text, { name.text = it; state.typing = name.commit },
            Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(horizontal = 4.dp)
                .onFocusChanged {
                    if (focused && !it.isFocused) name.commit()
                    focused = it.isFocused
                },
            textStyle = TextStyle(color = Am.OnDark, fontSize = 15.sp, textDirection = androidx.compose.ui.text.style.TextDirection.Content, textAlign = if (end) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Unspecified).withUiFont(),
            singleLine = true,
            cursorBrush = SolidColor(Am.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
    }
}

internal class EditableName(initial: String, private val clearable: Boolean, private val onCommit: (String) -> Unit) {
    var text by mutableStateOf(initial)
    private var shown = initial
    val commit: () -> Unit = {
        val next = typedName(text, shown, clearable)
        text = next ?: shown
        if (next != null) {
            shown = next
            onCommit(next)
        }
    }
}

@Composable
internal fun rememberEditableName(value: String, clearable: Boolean, onCommit: (String) -> Unit): EditableName {
    val latest by rememberUpdatedState(onCommit)
    val name = remember(value, clearable) { EditableName(value, clearable) { latest(it) } }
    val current by rememberUpdatedState(name)
    DisposableEffect(Unit) { onDispose { current.commit() } }
    return name
}
