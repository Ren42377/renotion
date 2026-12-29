package app.absentmotion.ui.home

import org.junit.Assert.*
import org.junit.Test

class ReportLinksTest {
    @Test
    fun scrubRemovesHomeFolderAndAddresses() {
        val text = "at /srv/people/someone/Movies/My Film.mp4 and /home/other/x and C:\\Users\\Name\\Videos mail me@example.com in /data/user/0/app.absentmotion/files/p.xml"
        val out = scrubReport(text, "/srv/people/someone")
        assertFalse(out.contains("someone"))
        assertFalse(out.contains("other"))
        assertFalse(out.contains("Name"))
        assertFalse(out.contains("me@example.com"))
        assertTrue(out.contains("~/Movies"))
        assertTrue(out.contains("[email]"))
        assertFalse(out.contains("p.xml") && out.contains("files/p"))
    }

    @Test
    fun scrubKeepsPlainText() {
        assertEquals("Export failed at frame 12", scrubReport("Export failed at frame 12", "/"))
    }
}
