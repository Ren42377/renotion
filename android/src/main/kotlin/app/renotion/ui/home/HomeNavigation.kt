package app.renotion.ui.home

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationItemIconPosition
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarArrangement
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.renotion.R
import app.renotion.ui.HoldName

internal enum class HomeNavigation { BottomVertical, BottomHorizontal, Rail }

internal fun homeNavigation(width: Dp, height: Dp): HomeNavigation = when {
    width >= 840.dp && height >= 480.dp -> HomeNavigation.Rail
    width >= 600.dp -> HomeNavigation.BottomHorizontal
    else -> HomeNavigation.BottomVertical
}

private data class Destination(val label: Int, val icon: Int, val selectedIcon: Int)

private val destinations = listOf(
    Destination(R.string.home_tab_projects, R.drawable.symbol_folder, R.drawable.symbol_folder_selected),
    Destination(R.string.home_tab_templates, R.drawable.symbol_dashboard, R.drawable.symbol_dashboard_selected),
    Destination(R.string.home_tab_tools, R.drawable.symbol_build, R.drawable.symbol_build_selected),
)

internal fun homeNavTarget(bounds: List<Rect?>, position: Offset): Int? =
    bounds.indexOfFirst { it?.contains(position) == true }.takeIf { it >= 0 }

@Composable
internal fun NewProjectAction(onNew: () -> Unit, modifier: Modifier = Modifier, expanded: Boolean = false) {
    val label = stringResource(R.string.home_new_project)
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    if (expanded) {
        ExtendedFloatingActionButton(
            text = { Text(label) },
            icon = { Icon(painterResource(R.drawable.symbol_add), null) },
            onClick = onNew,
            modifier = modifier,
            shape = shape,
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
        )
    } else {
        FloatingActionButton(onClick = onNew, modifier = modifier, shape = shape,
            containerColor = colors.primary, contentColor = colors.onPrimary,
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.symbol_add), label)
                HoldName(label)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeDestinations(
    page: Int,
    onPage: (Int) -> Unit,
    layout: HomeNavigation,
    vibrate: Boolean,
    modifier: Modifier = Modifier,
) {
    val entries = if (app.renotion.platform.PlatformFeatures.tools) destinations else destinations.take(2)
    val bounds = remember(layout, entries.size) { MutableList<Rect?>(entries.size) { null } }
    val origin = remember(layout) { arrayOf(Offset.Zero) }
    val haptics = LocalHapticFeedback.current
    val currentPage by rememberUpdatedState(page)
    val navigate by rememberUpdatedState(onPage)
    val feedback by rememberUpdatedState(vibrate)
    val drag = modifier.onGloballyPositioned { origin[0] = it.positionInRoot() }.pointerInput(layout, haptics) {
        var last = currentPage
        fun pick(position: Offset) {
            val target = homeNavTarget(bounds, origin[0] + position) ?: return
            if (target == last) return
            last = target
            navigate(target)
            if (feedback) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        detectDragGesturesAfterLongPress(
            onDragStart = {
                last = currentPage
                if (feedback) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                pick(it)
            },
            onDrag = { change, _ -> pick(change.position) },
        )
    }
    val horizontal = layout == HomeNavigation.BottomHorizontal
    val items: @Composable (Boolean) -> Unit = { rail ->
        entries.forEachIndexed { index, destination ->
            val selected = index == page
            val icon: @Composable () -> Unit = {
                Icon(painterResource(if (selected) destination.selectedIcon else destination.icon), null, Modifier.size(24.dp))
            }
            val label: @Composable () -> Unit = {
                Text(stringResource(destination.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val position = Modifier.onGloballyPositioned { bounds[index] = it.boundsInRoot() }
            if (rail) {
                WideNavigationRailItem(selected, { onPage(index) }, icon, label, railExpanded = false, modifier = position)
            } else {
                ShortNavigationBarItem(
                    selected = selected, onClick = { onPage(index) }, icon = icon, label = label, modifier = position,
                    iconPosition = if (horizontal) NavigationItemIconPosition.Start else NavigationItemIconPosition.Top,
                )
            }
        }
    }
    if (layout == HomeNavigation.Rail) {
        WideNavigationRail(modifier = drag) { items(true) }
    } else {
        ShortNavigationBar(
            modifier = drag,
            arrangement = if (horizontal) ShortNavigationBarArrangement.Centered else ShortNavigationBarArrangement.EqualWeight,
        ) { items(false) }
    }
}
