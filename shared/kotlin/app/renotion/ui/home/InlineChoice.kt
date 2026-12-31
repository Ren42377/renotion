package app.renotion.ui.home

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.renotion.i18n.text
import app.renotion.ui.theme.menuItemReveal
import app.renotion.R
import app.renotion.library.AppSettings

@Composable
internal fun ThemeSelector(settings: AppSettings, showTitle: Boolean = true) {
    val modes = settings.themes
    val colors = MaterialTheme.colorScheme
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
    val light = !app.renotion.platform.PlatformFeatures.desktop && app.renotion.ui.theme.Am.homeIsLight
    val menuColor = if (light) c.surfaceContainerLow else c.surface
    val optionColor = if (light) c.surface else c.surfaceContainer
    val inline = LocalOpenChoice.current != null
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(200, easing = Snappy), label = "chevron")
    val shape = RoundedCornerShape(if (inline) 6.dp else 16.dp)
    // A 320dp menu fits up to six 48dp rows. Open long lists at the
    // current value, with the stagger starting at the first visible row.
    val first = (selected - 2).coerceIn(0, (labels.size - 6).coerceAtLeast(0))
    val rowOffset = with(androidx.compose.ui.platform.LocalDensity.current) { (52.dp * first).roundToPx() }
    val scroll = rememberScrollState(rowOffset)
    LaunchedEffect(expanded) { if (expanded) scroll.scrollTo(rowOffset) }
    val options: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().padding(8.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.forEachIndexed { i, label ->
                val chosen = i == selected
                val color = if (chosen) c.primary else optionColor
                val ink = if (chosen) c.onPrimary else c.onSurface
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).menuItemReveal(i - first)
                    .clip(RoundedCornerShape(14.dp)).background(color)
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
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val triggerWidth = maxWidth
        val stacked = title.isNotEmpty() && (maxWidth < 300.dp ||
            androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f)
        val surface = if (inline) Modifier.background(panelBrush()) else Modifier.background(c.surface)
        Column(Modifier.fillMaxWidth().clip(shape).then(surface)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .clickable(enabled = enabled, role = Role.Button) { active.value = if (expanded) null else id }
                .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = c.onSurface)
                val titleText: @Composable () -> Unit = {
                    Text(title, style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
                }
                val chosenText: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (selected in labels.indices) decoration?.invoke(selected)
                        Text(value ?: labels.getOrNull(selected) ?: stringResource(R.string.settings_choose_option),
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                }
                if (stacked) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    titleText()
                    chosenText()
                } else {
                    if (title.isNotEmpty()) Box(Modifier.weight(1f)) { titleText() }
                    Box(Modifier.weight(if (title.isEmpty()) 1f else .9f),
                        contentAlignment = if (title.isEmpty()) Alignment.CenterStart else Alignment.CenterEnd) { chosenText() }
                }
                if (enabled) Icon(HomeIcons.ChevronDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = rotation }, tint = c.onSurface)
            }
            if (inline) AnimatedVisibility(expanded,
                enter = expandVertically(tween(240, easing = Snappy), expandFrom = Alignment.Top) + fadeIn(tween(140, 70, Snappy)),
                exit = shrinkVertically(tween(180, easing = Snappy), shrinkTowards = Alignment.Top) + fadeOut(tween(100))) {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(scroll), content = options)
            }
        }
        if (!inline) RefMenu(expanded, { active.value = null }, menuColor, shape,
            Modifier.width(triggerWidth), maxHeight = 320.dp, scroll = scroll, content = options)
    }
}
