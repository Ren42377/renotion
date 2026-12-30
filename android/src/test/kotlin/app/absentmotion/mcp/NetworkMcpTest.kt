package app.absentmotion.mcp

import org.junit.Assert.*
import org.junit.Test
import app.absentmotion.model.Scene
import app.absentmotion.model.XmlNode
import java.net.InetAddress

class NetworkMcpTest {
    private val first = "1".repeat(64)
    private val second = "2".repeat(64)

    @Test fun delayedClientPublicationCannotUndoALaterIndependentEdit() {
        fun scene(x: String, color: String) = Scene(XmlNode("scene",children=listOf(
            XmlNode("shape",mapOf("id" to "42","x" to x,"color" to color)))))
        val base = scene("1","red")
        val laptop = scene("2","blue")
        val phone = scene("3","red")
        val first = SceneMerge()
        val second = SceneMerge()
        first.record(base.node,laptop.node,true)
        second.record(base.node,phone.node,true)
        second.record(base.node,laptop.node,false,first)
        assertEquals(scene("3","blue"),second.merge(base,laptop,phone))
        first.record(base.node,phone.node,false,second)
        assertEquals(scene("3","blue"),first.merge(base,phone,laptop))
        val manual = scene("5","green")
        second.record(laptop.node,manual.node,false)
        assertEquals(manual,second.merge(base,manual,phone))
    }

    @Test fun lanRejectsNonWifiPeersAndDifferentSubnets() {
        fun accepted(ip: String, prefix: Int = 24) = samePrivateLink(InetAddress.getByName("192.168.1.33"), prefix, InetAddress.getByName(ip))
        assertTrue(accepted("192.168.1.72"))
        assertTrue(accepted("192.168.0.32",23))
        assertFalse(accepted("192.168.0.32"))
        assertFalse(accepted("192.168.1.140",25))
        assertFalse(accepted("127.0.0.1"))
        assertFalse(accepted("8.8.8.8"))
        assertFalse(accepted("192.168.1.1",0))
    }
    @Test fun legacyPairIsLocalAndEachDeviceCanBeRevokedIndependently() {
        val legacy = decodeDevices(null,first)
        assertTrue(legacy.single().localOnly)
        val laptop = TrustedDevice(second,"Laptop",100)
        val saved = encodeDevices(legacy + laptop)
        val restored = decodeDevices(saved,null)
        assertEquals(legacy + laptop,restored)
        assertEquals(listOf(laptop),decodeDevices(encodeDevices(restored.drop(1)),first))
        assertTrue(decodeDevices("[]",first).isEmpty())
    }
    @Test fun onlyAnApprovedCurrentRequestBecomesTrusted() {
        val p = PairWindow()
        val device = TrustedDevice(first,"One",1)
        val proposal = Candidate(device,"test","Client","local",100)
        assertThrows(IllegalStateException::class.java) { p.offer(proposal,2) }
        p.start(2)
        p.offer(proposal,3)
        assertThrows(IllegalStateException::class.java) { p.offer(proposal.copy(device=device.copy(digest=second)),4) }
        assertEquals(device,p.take(10))
        assertNull(p.take(11))
        p.start(20)
        p.offer(proposal,21)
        assertNull(p.take(101))
        p.start(40)
        p.offer(proposal,41)
        p.clear()
        assertNull(p.take(42))
    }
    @Test fun exportGrantsBelongToTheRequestingDevice() {
        val files=OutputRegistry()
        val id = files.register(first,"job",listOf("content://test/1")).single()
        assertEquals("job",files.resolve(first,id).job)
        assertTrue(files.forDevice(second).isEmpty())
        assertThrows(IllegalStateException::class.java) { files.resolve(second,id) }
        assertThrows(IllegalStateException::class.java) { files.resolve(first,"file:///unrelated") }
        files.revoke(first)
        assertTrue(files.forDevice(first).isEmpty())
        val source = "abc".byteInputStream().use { it.contentDigest() }
        assertEquals(3L,source.first)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",source.second)
    }
}
