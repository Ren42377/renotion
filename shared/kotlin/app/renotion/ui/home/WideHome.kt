package app.renotion.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.renotion.ui.editor.scrollShade
import app.renotion.ui.theme.Am
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.renotion.library.ProjectInfo
import app.renotion.ui.theme.Motion

internal val WideCard = Modifier.widthIn(max = 420.dp)

@Composable
internal fun AccentPill(
    text: String, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = true,
    fill: Color = if (primary) Am.Accent else Am.Field, ink: Color = if (primary) Am.OnAccent else Am.OnDark, onClick: () -> Unit,
) {
    if (!app.renotion.platform.PlatformFeatures.desktop) {
        Button(
            onClick = onClick, modifier = modifier.heightIn(min = 48.dp), enabled = enabled,
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = fill, contentColor = ink,
                disabledContainerColor = fill.copy(alpha = 0.18f), disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.54f),
            ),
        ) {
            Text(text, textAlign = TextAlign.Center)
        }
        return
    }
    Box(
        modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (enabled) fill else fill.copy(alpha = 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DialogPill(text: String, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, editor: Boolean = false, onClick: () -> Unit) {
    val ink = when { primary -> Am.OnAccent; editor -> Am.OnDark; else -> Am.Navy }
    AccentPill(
        text, if (app.renotion.ui.LocalDialogButtonFill.current) Modifier.fillMaxWidth().then(modifier) else modifier, enabled, primary, fill = when { primary -> Am.Accent; editor -> Am.FieldHi; else -> Am.HomeLine },
        ink = if (enabled) ink else ink.copy(alpha = 0.5f), onClick = onClick,
    )
}

@Composable
internal fun ProjectGrid(rows: List<ListRow>, state: androidx.compose.foundation.lazy.grid.LazyGridState, wide: Boolean, bottomPadding: Dp, controls: @Composable () -> Unit, card: @Composable (ProjectInfo, Int, Modifier) -> Unit) {
    LazyVerticalGrid(
        if (wide) GridCells.Adaptive(312.dp) else GridCells.Fixed(1), Modifier.fillMaxSize().scrollShade(state.canScrollBackward, state.canScrollForward, depth = 36.dp, color = Am.HomeBg), state,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp + bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "project-controls", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.padding(bottom = 12.dp)) { controls() }
        }
        itemsIndexed(
            rows, key = { _, row -> row.key }, contentType = { _, row -> row is ListRow.Date },
            span = { _, r -> GridItemSpan(if (r is ListRow.Date) maxLineSpan else 1) },
        ) { i, row ->
            ProjectRow(row, i, Modifier.animateItem(fadeInSpec = Motion.fast(), placementSpec = Motion.enter(), fadeOutSpec = Motion.exit()), card)
        }
    }
}
