package app.renotion.ui.editor

import app.renotion.ui.theme.pressScale

import androidx.compose.foundation.background
import app.renotion.ui.tutorial.tutorialGuard
import app.renotion.ui.HoldName
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import app.renotion.ui.home.MorphDropdown as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.renotion.R
import app.renotion.editor.EditorState
import app.renotion.ui.theme.Am

@Composable
internal fun PlaybackControl(state: EditorState, modifier: Modifier = Modifier, desktop: Boolean = false, prominent: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val settings = state.settings
    val active = state.playing || state.countInRemaining > 0
    val secondary = if (desktop) Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type == PointerEventType.Press && (event.buttons.isSecondaryPressed || mac && event.keyboardModifiers.isCtrlPressed)) {
                    open = true
                    event.changes.forEach { it.consume() }
                }
            }
        }
    } else Modifier
    Box(modifier.then(secondary)) {
        val label = stringResource(if (active) R.string.play_pause else R.string.play_play)
        if (prominent || desktop && !app.renotion.platform.PlatformFeatures.desktop) {
            val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val radius by animateDpAsState(if (active) 14.dp else 26.dp, label = "playback shape")
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier.fillMaxSize()
                    .tutorialGuard().pressScale(press, 0.94f).clip(RoundedCornerShape(radius)).background(colors.primary)
                    .combinedClickable(interactionSource = press, indication = androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = { state.togglePlayback() }, onLongClick = { open = true }),
                contentAlignment = Alignment.Center,
            ) {
                app.renotion.ui.theme.IconSwap(if (active) 2 else if (settings.loopingPlay) 1 else 0) { mode ->
                    if (mode == 1) {
                        Icon(ChromeIcons.PlayRepeat, label, Modifier.size(24.dp), tint = colors.onPrimary)
                    } else {
                        Icon(painterResource(if (mode == 2) R.drawable.symbol_pause else R.drawable.symbol_play_arrow),
                            label, Modifier.size(24.dp), tint = colors.onPrimary)
                    }
                }
                HoldName(label)
            }
        } else {
            BarButton(
                if (active) ChromeIcons.Pause else if (settings.loopingPlay) ChromeIcons.PlayRepeat else ChromeIcons.Play,
                label, Modifier.fillMaxSize(), onLongClick = { open = true },
            ) { state.togglePlayback() }
        }
        if (settings.countIn != 0 || settings.playbackSpeed != 4) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(6.dp).background(Am.Accent, CircleShape))
        val inverted = prominent || desktop && !app.renotion.platform.PlatformFeatures.desktop
        val menuInk = if (inverted) Am.OnAccent else Am.OnDark
        val colors = MenuDefaults.itemColors(textColor = menuInk)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = if (inverted) Am.Accent else Am.Field) {
            DropdownMenuItem(text = { Text(stringResource(R.string.play_count_in), color = menuInk.copy(alpha = .75f), fontSize = 12.sp) }, onClick = {}, enabled = false)
            listOf(0 to R.string.play_count_off, 1 to R.string.play_count_one, 2 to R.string.play_count_two, 3 to R.string.play_count_three).forEach { (value, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) }, trailingIcon = { if (settings.countIn == value) Text("✓", color = menuInk) }, colors = colors, onClick = { settings.countIn = value; open = false })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.a11y_speed), color = menuInk.copy(alpha = .75f), fontSize = 12.sp) }, onClick = {}, enabled = false)
            listOf(1 to R.string.play_speed_quarter, 2 to R.string.play_speed_half, 4 to R.string.play_speed_normal).forEach { (value, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) }, trailingIcon = { if (settings.playbackSpeed == value) Text("✓", color = menuInk) }, colors = colors, onClick = { settings.playbackSpeed = value; open = false })
            }
            if (!desktop) DropdownMenuItem(text = { Text(stringResource(R.string.desk_loop)) }, trailingIcon = { if (settings.loopingPlay) Text("✓", color = menuInk) }, colors = colors, onClick = { settings.loopingPlay = !settings.loopingPlay; open = false })
            if (desktop && app.renotion.ui.adaptive.deskLayout) ShortcutItems(app.renotion.desk.Shortcut.PlayPause, divider = true) { open = false }
        }
    }
}
