package app.absentmotion.mcp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.absentmotion.ui.home.DialogPill
import app.absentmotion.ui.theme.Am

@Composable
internal fun AccessIndicator(ready: Boolean) {
    val session = LocalMcp.current ?: return
    if (ready && session.showSettings) McpDialog(session)
}

@Composable
internal fun McpSettings() {
    val session = LocalMcp.current ?: return
    Row(Modifier.fillMaxWidth().background(Am.Card, RoundedCornerShape(16.dp)).clickable { session.showSettings = true }.padding(18.dp)) {
        Text("MCP", Modifier.weight(1f), color = Am.Navy, fontWeight = FontWeight.Bold)
        Text(if (session.enabled) "Aktif" else "Nonaktif", color = Am.Accent)
    }
}

internal const val OPEN_MCP_SETTINGS = "app.absentmotion.mcp.SETTINGS"

@Composable
private fun McpDialog(session: McpSession) {
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { if (it) session.activate() else session.denied() }
    val network = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { session.enableLan(it) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var reset by remember { mutableStateOf(false) }
    var copied by remember(session.address) { mutableStateOf(false) }
    Dialog(onDismissRequest = session::dismiss) {
        Column(Modifier.fillMaxWidth().background(Am.Card, RoundedCornerShape(20.dp))
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Server MCP", color = Am.Navy, fontWeight = FontWeight.Bold)
            Text(session.notice, color = Am.Accent)
            Text("Setiap klien punya editor sendiri. Perubahan proyek disinkronkan otomatis. Perangkat yang diizinkan bisa membaca media, mengedit, dan menghapus proyek.",color=Am.Navy)
            if (!session.enabled) DialogPill("Aktifkan server", Modifier.fillMaxWidth()) {
                if (android.os.Build.VERSION.SDK_INT >= 33 && !session.notificationsAllowed())
                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else session.activate()
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Lokal · HP ini",Modifier.weight(1f),color=Am.Navy)
                androidx.compose.material3.Switch(session.local,session::enableLocal)
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("Wi-Fi · jaringan yang sama",Modifier.weight(1f),color=Am.Navy)
                androidx.compose.material3.Switch(session.lan,{ on ->
                    if (on && !canUseLan(ctx)) network.launch(LAN_PERMISSION) else session.enableLan(on)
                })
            }
            if (session.lan) {
                val address = session.address
                if (address == null) Text(if (session.enabled) "Menunggu Wi-Fi lokal tanpa VPN" else "Aktifkan server untuk melihat alamat.",color=Am.Navy)
                else {
                    Text(address, color=Am.Accent,fontWeight=FontWeight.Bold)
                    DialogPill(if(copied) "Alamat disalin" else "Salin alamat",Modifier.fillMaxWidth()) {
                        ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                            android.content.ClipData.newPlainText("MCP",address))
                        copied=true
                    }
                }
            }
            if (session.accepting) {
                val c=session.candidate
                if (c!=null) {
                    Text(c.device.label+" · "+c.client+" · "+c.from,color=Am.Navy)
                    Text("Pastikan kode pada klien sama dengan kode berikut.",color=Am.Navy)
                    Text(c.code,color=Am.Accent,fontWeight=FontWeight.Bold)
                    DialogPill("Kode sama, izinkan perangkat",Modifier.fillMaxWidth(),onClick=session::confirm)
                }
                DialogPill(if(c==null) "Batalkan pemasangan" else "Tolak",Modifier.fillMaxWidth(),onClick=session::reject)
            } else DialogPill("Pasangkan perangkat",Modifier.fillMaxWidth(),onClick=session::beginPair)
            Text("Perangkat terpasang · ${session.devices.size}",color=Am.Navy,fontWeight=FontWeight.Bold)
            if (session.devices.isEmpty()) Text("Belum ada pasangan. Pilih Pasangkan perangkat lalu gunakan ren_pair. Jika sertifikat berubah, gunakan ren_repair.",color=Am.Navy)
            for (device in session.devices) {
                val clients=session.online[device.digest].orEmpty()
                val ago = if (device.seen==0L) "Belum aktif" else android.text.format.DateUtils.getRelativeTimeSpanString(device.seen).toString()
                Text(device.label + if(device.localOnly) " · lokal" else " · Wi-Fi",color=Am.Navy,fontWeight=FontWeight.Bold)
                Text(if(clients.isEmpty()) ago else "Aktif · "+clients.joinToString(),color=Am.HomeDim)
                if (session.enabled) {
                    if (device.digest in session.paused) DialogPill("Izinkan kembali",Modifier.fillMaxWidth()) { session.allow(device.digest) }
                    else DialogPill("Putuskan",Modifier.fillMaxWidth()) { session.disconnect(device.digest,false) }
                }
                DialogPill("Cabut akses",Modifier.fillMaxWidth()) { session.disconnect(device.digest,true) }
            }
            if (reset) {
                Text("Semua perangkat akan perlu dipasangkan lagi.",color=Am.Navy)
                DialogPill("Ya, cabut semua akses",Modifier.fillMaxWidth()) { session.reset(); reset=false }
                DialogPill("Batal",Modifier.fillMaxWidth()) { reset=false }
            } else DialogPill("Reset semua pasangan",Modifier.fillMaxWidth()) { reset=true }
            if (session.enabled) DialogPill("Matikan server",Modifier.fillMaxWidth()) { session.stop() }
            session.recent.forEach { Text(it,color=Am.HomeDim) }
            DialogPill("Tutup",Modifier.fillMaxWidth(),onClick=session::dismiss)
        }
    }
}
