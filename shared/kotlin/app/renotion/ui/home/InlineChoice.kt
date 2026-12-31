package app.renotion.ui.home

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.renotion.i18n.text
import app.renotion.R
import app.renotion.library.AppSettings
import kotlin.math.roundToInt

@Composable
internal fun ThemeSelector(settings: AppSettings, showTitle: Boolean = true) {
    val modes = settings.themes
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val index = modes.indexOfFirst { it.first == settings.theme }.coerceAtLeast(0)
    var reader by remember { mutableStateOf<(() -> Float)?>(null) }
    LaunchedEffect(reader) {
        val read = reader
        if (read == null) settings.themeDrag = null
        else snapshotFlow { read() }.collect { settings.themeDrag = it }
    }
    DisposableEffect(settings) { onDispose { settings.themeDrag = null } }
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showTitle) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_theme), null, Modifier.size(20.dp), tint = colors.onSurface)
            Text(stringResource(R.string.theme_select), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        }
        GlassSegmentedSelector(modes.map { it.second.text() }, index, { settings.theme = modes[it].first },
            icons = listOf(R.drawable.ic_theme_system, R.drawable.ic_theme_light, R.drawable.ic_theme_dark).map { painterResource(it) },
            onScrub = { reader = it })
    }
}

private val LocalOpenChoice = compositionLocalOf<MutableState<Any?>?> { null }
private val Snappy = CubicBezierEasing(.16f, 1f, .3f, 1f)

@Composable
internal fun ChoiceGroup(content: @Composable () -> Unit) {
    val active = remember { mutableStateOf<Any?>(null) }
    CompositionLocalProvider(LocalOpenChoice provides active, content = content)
}

@Composable
internal fun InlineChoice(
    title: String, labels: List<String>, selected: Int,
    modifier: Modifier = Modifier, icon: ImageVector? = null,
    enabled: Boolean = true, value: String? = null,
    decoration: (@Composable (Int) -> Unit)? = null,
    onPick: (Int) -> Unit,
) {
    val id = remember { Any() }
    val active = LocalOpenChoice.current ?: remember { mutableStateOf<Any?>(null) }
    val expanded = enabled && active.value === id
    app.renotion.platform.BackHandler(expanded) { active.value = null }
    DisposableEffect(active) { onDispose { if (active.value === id) active.value = null } }
    val c = MaterialTheme.colorScheme
    val gap by animateDpAsState(if (expanded) 5.dp else 0.dp, tween(260, easing = Snappy), label = "gap")
    val radius by animateDpAsState(if (expanded) 22.dp else 6.dp, tween(260, easing = Snappy), label = "radius")
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(280, easing = Snappy), label = "chevron")
    val fill by animateColorAsState(if (expanded) c.surfaceContainerHigh else c.surface, tween(240, easing = Snappy), label = "surface")
    Column(modifier.fillMaxWidth().padding(vertical = gap).clip(RoundedCornerShape(radius)).background(fill)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button) { active.value = if (expanded) null else id }
            .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = c.onSurface)
            if (title.isNotEmpty()) Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
            if (selected in labels.indices) decoration?.invoke(selected)
            Text(value ?: labels.getOrNull(selected) ?: stringResource(R.string.settings_choose_option),
                if (title.isEmpty()) Modifier.weight(1f) else Modifier.weight(.85f),
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                textAlign = if (title.isEmpty()) TextAlign.Start else TextAlign.End)
            if (enabled) Icon(HomeIcons.ChevronDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = rotation }, tint = c.onSurface)
        }
        AnimatedVisibility(expanded,
            enter = expandVertically(tween(280, easing = Snappy), expandFrom = Alignment.Top) + fadeIn(tween(220, 40, Snappy)),
            exit = shrinkVertically(tween(220, easing = Snappy), shrinkTowards = Alignment.Top) + fadeOut(tween(140, easing = Snappy))) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp)
                .heightIn(max = 320.dp).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                androidx.compose.material3.HorizontalDivider(color = c.outlineVariant)
                labels.forEachIndexed { i, label ->
                    val chosen = i == selected
                    val color by animateColorAsState(if (chosen) c.primary else c.surface, tween(180, easing = Snappy), label = "option")
                    val ink = if (chosen) c.onPrimary else c.onSurface
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(color)
                        .selectable(chosen, role = Role.RadioButton) { active.value = null; onPick(i) }
                        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        decoration?.invoke(i)
                        Text(label, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.bodyLarge)
                        if (chosen) Icon(painterResource(R.drawable.symbol_check), null, Modifier.size(18.dp), tint = ink)
                    }
                }
            }
        }
    }
}
