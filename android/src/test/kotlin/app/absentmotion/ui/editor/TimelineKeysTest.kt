package app.absentmotion.ui.editor

import app.absentmotion.model.KeyScope
import app.absentmotion.model.PropRef
import app.absentmotion.model.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineKeysTest {
    @Test fun duplicateFramesKeepTheFirstKeyTimeWithinEachScope() {
        val scene = Scene.parse("""<scene fps="30">
            <shape id="1" startTime="0" endTime="1000">
                <transform>
                    <rotation><kf t="0.001" v="0"/><kf t="0.025" v="1"/><kf t="0.1" v="2"/></rotation>
                    <scale><kf t="0.02" v="1,1"/><kf t="0.5" v="2,2"/></scale>
                </transform>
            </shape>
        </scene>""")
        val layer = scene.layers.single()
        val all = TimelineKeys(layer, scene, null)
        assertEquals(listOf(0, 3, 15), all.frames)
        assertEquals(1, all.timeAt(0))
        assertEquals(null, all.timeAt(1))
        val scale = TimelineKeys(layer, scene, KeyScope(PropRef.Scale))
        assertEquals(listOf(0, 15), scale.frames)
        assertEquals(20, scale.timeAt(0))
    }

    @Test fun drawingIncludesBothEdgesAndSkipsDistantKeys() {
        val frames = (0..100_000).toList()
        var visited = 0
        val shown = ArrayList<Int>()
        frames.visibleTimelineItems(-2f, 4f, { visited++; (it - 50_000) * 2f }) { frame, _ -> shown.add(frame) }
        assertEquals(listOf(49_999, 50_000, 50_001, 50_002), shown)
        assertTrue(visited < 32)
    }

    @Test fun narrowAndEmptyRangesMatchAFullScan() {
        for (count in listOf(0, 1, 3, 8, 9, 1000)) {
            val keys = List(count) { it * 3 }
            for (offset in listOf(-3, 0, 1, 204, 4000)) {
                val draw = ArrayList<Int>()
                keys.visibleTimelineItems(-1f, 5f, { (it - offset).toFloat() }) { frame, _ -> draw.add(frame) }
                assertEquals(keys.filter { it - offset in -1..5 }, draw)
                val x = offset + 1.5f
                assertEquals(keys.minByOrNull { kotlin.math.abs(it - x) }, keys.nearestTimelineKey(x) { it.toFloat() })
            }
        }
    }

    @Test fun videoStripSearchUsesTheLastTileAtOrBeforeTheRequestedTime() {
        val times = listOf(0, 0, 100, 130, 400, 410)
        for (time in listOf(-1, 0, 1, 99, 109, 130, 410, 420)) {
            assertEquals(times.indexOfLast { it <= time }, times.timelineLowerBound { it > time } - 1)
        }
    }

    @Test fun timecodeKeepsWideMinutesAndHighFrameRates() {
        assertEquals("00:00:00", TimelineMath.timecode(0, 30))
        assertEquals("01:04:09", TimelineMath.timecode(1929, 30))
        assertEquals("100:00:119", TimelineMath.timecode(100 * 60 * 120 + 119, 120))
    }
}
