package app.absentmotion.audio

import app.absentmotion.model.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSceneUpdatesTest {
    private val first = Scene.parse("""<scene title="First" fps="30"/>""")
    private val second = Scene.parse("""<scene title="Second" fps="30"/>""")

    @Test fun dragBurstsQueueOnlyOneRebuildAndOlderResultsAreDiscarded() {
        val queue = AudioSceneUpdates()
        assertTrue(queue.offer(first))
        val obsolete = queue.take(worker = true)!!
        assertTrue(queue.offer(first))
        repeat(50) { assertFalse(queue.offer(second)) }
        assertFalse(queue.publish(obsolete) { error("stale publication") })
        val newest = queue.take(worker = true)!!
        assertEquals(second, newest.scene)
        assertTrue(queue.publish(newest) {})
        assertNull(queue.take(worker = false))
    }

    @Test fun startingPlaybackBeforeTheWorkerRunsDoesNotLoseTheNextUpdate() {
        val queue = AudioSceneUpdates()
        assertTrue(queue.offer(first))
        val playback = queue.take(worker = false)!!
        assertTrue(queue.publish(playback) {})
        assertFalse(queue.offer(second))
        val worker = queue.take(worker = true)!!
        assertEquals(second, worker.scene)
        assertTrue(queue.publish(worker) {})
        assertFalse(queue.publish(worker) { error("duplicate publication") })
        assertTrue(queue.offer(second))
        val retry = queue.take(worker = true)!!
        queue.clear()
        assertFalse(queue.publish(retry) { error("published after close") })
        assertNull(queue.latest)
    }

    @Test fun onlyAudibleLayersAndVideoWithAnAudioTrackAreIncluded() {
        val scene = Scene.parse("""<scene fps="30">
            <media uri="silent" audio="none"/>
            <shape id="1" startTime="0" endTime="500" fillType="media" fillVideo="video"/>
            <shape id="2" startTime="0" endTime="500" fillType="media" fillVideo="silent"/>
            <audio id="3" src="quiet" startTime="0" endTime="500"><gain value="0"/></audio>
            <audio id="4" src="sound" startTime="0" endTime="500"/>
        </scene>""")
        assertEquals(listOf("video", "sound"), AudioClip.of(scene).map { it.uri })
    }
}
