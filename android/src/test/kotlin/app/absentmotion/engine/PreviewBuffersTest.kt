package app.absentmotion.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PreviewBuffersTest {
    private val buffers = PreviewBuffers()

    @Test fun soloMembershipIsSortedWithoutMutatingTheEditorsSelection() {
        val view = PreviewView(0, 1f, 0f, 0f, solo = 1, soloIds = listOf(9L, 2L, 4L))
        val ids = buffers.soloIds(view)
        assertArrayEquals(longArrayOf(2L, 4L, 9L), ids)
        assertEquals(listOf(9L, 2L, 4L), view.soloIds)
        assertSame(ids, buffers.soloIds(view.copy(timeMs = 100)))
        assertNull(buffers.soloIds(view.copy(solo = 0)))
        assertNotSame(ids, buffers.soloIds(view))
        assertNull(buffers.soloIds(view.copy(soloIds = emptyList())))
    }

    @Test fun snapGuidesOverwriteTheBufferAndLeaveNoTrailingGuides() {
        val one = SnapGuide(true, 12.5f, false)
        val two = SnapGuide(false, -4f, true)
        val packed = buffers.guides(listOf(one, two))
        assertArrayEquals(floatArrayOf(1f, 12.5f, 0f, 0f, -4f, 1f), packed, 0f)
        assertSame(packed, buffers.guides(listOf(two, one)))
        assertArrayEquals(floatArrayOf(0f, -4f, 1f, 1f, 12.5f, 0f), packed, 0f)
        assertArrayEquals(floatArrayOf(1f, 12.5f, 0f), buffers.guides(listOf(one)), 0f)
        assertNull(buffers.guides(emptyList()))
        buffers.clear()
        assertNotSame(packed, buffers.guides(listOf(one, two)))
    }
}
