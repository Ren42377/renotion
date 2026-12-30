package app.renotion.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeNavigationTest {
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
