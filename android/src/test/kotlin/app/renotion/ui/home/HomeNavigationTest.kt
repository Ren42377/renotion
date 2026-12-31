package app.renotion.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeNavigationTest {
    @Test fun menuOverlapsItsAnchorAndStaysInsideWindow() {
        val window = androidx.compose.ui.unit.IntSize(360, 800)
        val panel = androidx.compose.ui.unit.IntSize(220, 310)
        fun at(top: Int) = app.renotion.ui.theme.menuPosition(
            androidx.compose.ui.unit.IntRect(184, top, 348, top + 56),
            window, panel, androidx.compose.ui.unit.IntOffset(128, top + 56))
        assertEquals(androidx.compose.ui.unit.IntOffset(128, 128), at(128))
        assertEquals(androidx.compose.ui.unit.IntOffset(128, 446), at(700))
    }

    @Test fun panelPreviewDoesNotChangeTheCommittedSelection() {
        val scrub = PanelScrub()
        var position = 0.3f
        scrub.bind { position }
        assertEquals(0, scrub.nearest(0, 3))
        position = 1.7f
        assertEquals(2, scrub.nearest(0, 3))
        scrub.bind(null)
        assertEquals(0, scrub.nearest(0, 3))
    }

    @Test fun pressedLensDoesNotRetainTheIdlePill() {
        assertEquals(1f, pillFillAlpha(0f), 0f)
        assertEquals(.5f, pillFillAlpha(.3f), .001f)
        assertEquals(0f, pillFillAlpha(.6f), 0f)
        assertEquals(0f, pillFillAlpha(1f), 0f)
    }

    @Test fun liquidChoiceRespectsDirectionBoundsAndCancellation() {
        assertEquals(0, selectorIndex(10f, 90f, 3, false))
        assertEquals(2, selectorIndex(10f, 90f, 3, true))
        assertEquals(0, selectorIndex(280f, 90f, 3, true))
        assertEquals(2, selectorStop(0, 2, .1f, false, false, 2))
        assertEquals(1, selectorStop(0, 2, 1.4f, true, false, 2))
        assertEquals(2, selectorStop(0, 1, 3f, true, false, 2))
        assertEquals(0, selectorStop(0, 1, 1.8f, true, true, 2))
    }

    @Test fun addCategoryMotionStartsBelowAndSettlesInPlace() {
        assertEquals(12f, app.renotion.ui.editor.categoryTranslation(0f, false), 0f)
        assertEquals(28f, app.renotion.ui.editor.categoryTranslation(0f, true), 0f)
        assertEquals(0f, app.renotion.ui.editor.categoryTranslation(1f, true), 0f)
        assertEquals(100, app.renotion.ui.editor.CategoryExitMs)
        assertEquals(240, app.renotion.ui.editor.CategoryEnterMs)
    }

    @Test fun glassTracksTheSamePageInBothDirections() {
        fun pill(position: Float, rtl: Boolean, speed: Float = 0f) =
            pillBounds(410f, 64f, 5f, 4, position, rtl, 0f, 0f, speed)
        assertEquals(410f, pill(.75f, false).center.x + pill(.75f, true).center.x, .001f)
        assertEquals(true, pill(1f, false, 1f).width > pill(1f, false).width)
        assertEquals(true, pill(-1f, false, 1f).left >= 0f)
        assertEquals(true, pill(5f, false, 1f).right <= 410f)
    }

    @Test fun morphSeparatesSourceAndDestinationFades() {
        val start = Rect(272f, 610f, 328f, 666f)
        val end = Rect(8f, 120f, 352f, 720f)
        fun frame(ms: Int) = app.renotion.ui.theme.morphFrame(start, end, 24f, 28f, ms / 500f)
        assertEquals(start, frame(0).bounds)
        assertEquals(1f, frame(0).outgoing, .001f)
        assertEquals(0f, frame(200).outgoing, .001f)
        assertEquals(0f, frame(200).incoming, .001f)
        assertEquals(end, frame(500).bounds)
        assertEquals(28f, frame(500).radius, .001f)
        assertEquals(1f, frame(500).incoming, .001f)
    }

    @Test fun settingsIsTheFourthTabAndOnlyCreationPagesShowPlus() {
        assertEquals(4, homeDestinationCount)
        assertEquals(3, settingsDestination)
        assertEquals(HomeAction.Create, homeAction(0))
        assertEquals(HomeAction.Create, homeAction(1))
        assertEquals(HomeAction.Customize, homeAction(2))
        assertEquals(HomeAction.None, homeAction(settingsDestination))
        assertEquals(3, homeReleasePage(2.3f, 4f, settingsDestination))
        assertEquals(3f, homeDragPosition(2f, -90f, 90f, rtl = true, last = settingsDestination), 0.001f)
    }

    @Test fun releaseUsesFlickDirectionAndRespectsEnds() {
        assertEquals(0, homeReleasePage(0.32f, 0f, 2))
        assertEquals(1, homeReleasePage(0.32f, 4f, 2))
        assertEquals(0, homeReleasePage(0.68f, -4f, 2))
        assertEquals(2, homeReleasePage(2f, 12f, 2))
        assertEquals(0, homeReleasePage(0f, -12f, 2))
    }

    @Test fun navigationUsesTheAvailableWindow() {
        assertEquals(HomeNavigation.BottomVertical, homeNavigation(599.dp, 900.dp))
        assertEquals(HomeNavigation.BottomHorizontal, homeNavigation(600.dp, 900.dp))
        assertEquals(HomeNavigation.BottomHorizontal, homeNavigation(839.dp, 900.dp))
        assertEquals(HomeNavigation.BottomHorizontal, homeNavigation(840.dp, 479.dp))
        assertEquals(HomeNavigation.Rail, homeNavigation(840.dp, 480.dp))
    }

    @Test fun slideUsesMeasuredTargetsInBothDirections() {
        val leading = Rect(12f, 8f, 82f, 64f)
        val trailing = Rect(94f, 8f, 184f, 64f)
        val targets = listOf(leading, trailing)
        assertEquals(0, homeNavTarget(targets, Offset(50f, 25f)))
        assertEquals(1, homeNavTarget(targets, Offset(140f, 25f)))
        assertNull(homeNavTarget(targets, Offset(88f, 25f)))
        assertNull(homeNavTarget(targets, Offset(50f, 70f)))
        assertEquals(1, homeNavTarget(targets.reversed(), Offset(50f, 25f)))
        assertNull(homeNavTarget(listOf(leading, null), Offset(140f, 25f)))
    }

    @Test fun pillDragTracksFractionalPagesAndStopsAtTheEnds() {
        assertEquals(0.25f, homeDragPosition(0f, 24f, 96f, rtl = false, last = 2), 0.001f)
        assertEquals(1.25f, homeDragPosition(1f, -24f, 96f, rtl = true, last = 2), 0.001f)
        assertEquals(0f, homeDragPosition(0.5f, -96f, 96f, rtl = false, last = 2), 0.001f)
        assertEquals(2f, homeDragPosition(1.5f, 96f, 96f, rtl = false, last = 2), 0.001f)
    }
}
