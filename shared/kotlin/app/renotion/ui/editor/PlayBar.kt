package app.renotion.ui.editor

import app.renotion.ui.theme.pressScale
import app.renotion.ui.theme.measureLaunch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import app.renotion.ui.home.MorphDropdown as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FlexibleBottomAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.renotion.R
import app.renotion.editor.EditorState
import app.renotion.editor.skipBack
import app.renotion.editor.skipForward
import app.renotion.ui.HoldName
import app.renotion.ui.theme.Presence
import app.renotion.ui.tutorial.tutorialTarget

internal val PlaybackBarHeight = 56.dp
internal val EditorHeaderHeight = 48.dp

@Composable
fun PlayBar(state: EditorState, modifier: Modifier = Modifier, transportOnly: Boolean = false, previewAnchor: app.renotion.ui.theme.LaunchBounds? = null) {
    var copied by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(copied) {
        if (copied) { kotlinx.coroutines.delay(900); copied = false }
    }
    var clipboard by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val inlineHistory = !transportOnly && maxWidth >= 328.dp
        val inlineTools = transportOnly || maxWidth >= 384.dp
        FlexibleBottomAppBar(
            modifier = Modifier.fillMaxWidth(),
            containerColor = app.renotion.ui.theme.Am.TimelineBg,
            expandedHeight = PlaybackBarHeight,
            contentPadding = PaddingValues(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            if (inlineHistory) {
                TransportButton(R.drawable.symbol_undo, R.string.play_undo, Modifier.tutorialTarget("undo"), state.canUndo) { state.undo() }
                TransportButton(R.drawable.symbol_redo, R.string.play_redo, Modifier.tutorialTarget("redo"), state.canRedo) { state.redo() }
            }
            TransportButton(R.drawable.symbol_skip_previous, R.string.play_skip_back, Modifier.tutorialTarget("skip_back")) { state.skipBack() }
            PlaybackControl(state, Modifier.size(width = 60.dp, height = 48.dp).tutorialTarget("play"), prominent = true)
            TransportButton(R.drawable.symbol_skip_next, R.string.play_skip_forward, Modifier.tutorialTarget("skip_forward")) { state.skipForward() }
            if (inlineTools) {
                TransportSurface(onClick = { clipboard = true }, modifier = Modifier.size(48.dp)) {
                    val label = stringResource(R.string.play_copy_paste)
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        app.renotion.ui.theme.IconSwap(copied) {
                            Icon(if (it) PanelIcons.Check else ChromeIcons.CopyPaste, label, Modifier.size(24.dp))
                        }
                        HoldName(label)
                    }
                }
                if (!transportOnly) TransportSurface(onClick = { state.previewPanelOpen = !state.previewPanelOpen }, modifier = Modifier.size(48.dp).then(if (previewAnchor != null) Modifier.measureLaunch(previewAnchor) else Modifier)) {
                    val label = stringResource(R.string.play_preview_mode)
                    val icon = when {
                        state.previewPanelOpen -> ChromeIcons.PreviewModeOpen
                        state.cameraMode -> ChromeIcons.PreviewCamera
                        else -> ChromeIcons.PreviewMode
                    }
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        app.renotion.ui.theme.IconSwap(icon) { Icon(it, label, Modifier.size(24.dp)) }
                        HoldName(label)
                    }
                }
            } else {
                Box {
                    TransportSurface(onClick = { more = true }, modifier = Modifier.size(48.dp).then(if (previewAnchor != null) Modifier.measureLaunch(previewAnchor) else Modifier)) {
                        Icon(painterResource(R.drawable.symbol_more_vert), stringResource(R.string.home_more))
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }, containerColor = androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer) {
                        if (!inlineHistory) {
                            DropdownMenuItem({ Text(stringResource(R.string.play_undo)) },
                                { more = false; state.undo() }, enabled = state.canUndo)
                            DropdownMenuItem({ Text(stringResource(R.string.play_redo)) },
                                { more = false; state.redo() }, enabled = state.canRedo)
                        }
                        DropdownMenuItem({ Text(stringResource(R.string.play_copy_paste)) },
                            { more = false; clipboard = true })
                        DropdownMenuItem({ Text(stringResource(R.string.play_preview_mode)) },
                            { more = false; state.previewPanelOpen = !state.previewPanelOpen })
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd)) {
            Presence(clipboard) { CopyPasteMenu(state, onCopied = { copied = true }) { clipboard = false } }
        }
    }
}

@Composable
private fun TransportButton(icon: Int, text: Int, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TransportSurface(onClick = onClick, modifier = modifier.size(48.dp), enabled = enabled) {
        val label = stringResource(text)
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), label)
            HoldName(label)
        }
    }
}

@Composable
private fun TransportSurface(
    onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    FilledTonalIconButton(onClick = onClick, modifier = modifier.pressScale(press, 0.94f),
        enabled = enabled, interactionSource = press, content = content)
}
