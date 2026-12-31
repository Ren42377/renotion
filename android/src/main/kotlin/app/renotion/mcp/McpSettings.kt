package app.renotion.mcp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.renotion.ui.home.DialogPill
import app.renotion.ui.home.GlassSwitch
import app.renotion.ui.home.HomeIcons

@Composable
internal fun AccessIndicator(ready: Boolean) {
    val session = LocalMcp.current ?: return
    if (ready && session.showSettings) McpDialog(session)
}

internal const val OPEN_MCP_SETTINGS = "app.renotion.mcp.SETTINGS"

@Composable
private fun McpDialog(session: McpSession) {
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { if (it) session.activate() else session.denied() }
    val network = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { session.enableLan(it) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var copied by remember(session.address) { mutableStateOf(false) }
    Dialog(onDismissRequest = session::dismiss) {
        Surface(Modifier.widthIn(max = 360.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Server MCP", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Detail(session.notice)
                    }
                    IconButton(onClick = session::dismiss) { Icon(HomeIcons.Close, "Tutup", Modifier.size(20.dp)) }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    ConnectionRow("Lokal · HP ini", session.local, session::enableLocal)
                    ConnectionRow("Wi-Fi · jaringan yang sama", session.lan) { on ->
                        if (on && !canUseLan(ctx)) network.launch(LAN_PERMISSION) else session.enableLan(on)
                    }
                    if (session.lan && session.enabled) {
                        val address = session.address
                        if (address == null) Detail("Menunggu Wi-Fi lokal tanpa VPN")
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(address, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = {
                                ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                                    android.content.ClipData.newPlainText("MCP", address))
                                copied = true
                            }) { Text(if (copied) "Disalin" else "Salin") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    when {
                        !session.enabled -> DialogPill("Aktifkan server", Modifier.fillMaxWidth()) {
                            if (android.os.Build.VERSION.SDK_INT >= 33 && !session.notificationsAllowed())
                                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            else session.activate()
                        }
                        session.accepting -> Pairing(session)
                        else -> DialogPill("Pasangkan perangkat", Modifier.fillMaxWidth(), onClick = session::beginPair)
                    }
                    if (session.devices.isNotEmpty()) {
                        Disclosure("Perangkat terpasang · ${session.devices.size}") { Devices(session) }
                    }
                    if (session.recent.isNotEmpty()) {
                        Disclosure("Aktivitas terakhir") { session.recent.forEach { Detail(it) } }
                    }
                    if (session.enabled) {
                        TextButton(onClick = { session.stop() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Matikan server")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ConnectionRow(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        GlassSwitch(checked, change)
    }
}

@Composable
private fun Disclosure(title: String, content: @Composable () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 4.dp)) {
        Text(title, Modifier.weight(1f))
        Icon(if (expanded) HomeIcons.ChevronUp else HomeIcons.ChevronDown, null, Modifier.size(18.dp))
    }
    if (expanded) content()
}

@Composable
private fun Pairing(session: McpSession) {
    val candidate = session.candidate
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Detail("Perangkat yang diizinkan bisa membaca media, mengedit, dan menghapus proyek.")
        if (candidate == null) {
            Detail("Gunakan ren_pair untuk perangkat baru atau ren_repair jika sertifikat berubah.")
        } else {
            Text("${candidate.device.label} · ${candidate.client} · ${candidate.from}", style = MaterialTheme.typography.bodyMedium)
            Detail("Izinkan hanya jika kode di kedua perangkat sama.")
            Text(candidate.code, Modifier.align(Alignment.CenterHorizontally),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            DialogPill("Kode sama, izinkan perangkat", Modifier.fillMaxWidth(), onClick = session::confirm)
        }
        TextButton(onClick = session::reject, modifier = Modifier.fillMaxWidth()) {
            Text(if (candidate == null) "Batalkan pemasangan" else "Tolak")
        }
    }
}

@Composable
private fun Devices(session: McpSession) {
    var reset by remember(session.devices) { mutableStateOf(false) }
    Detail("Setiap klien punya editor sendiri. Perubahan proyek disinkronkan otomatis.")
    for (device in session.devices) {
        val clients = session.online[device.digest].orEmpty()
        val ago = if (device.seen == 0L) "Belum aktif" else android.text.format.DateUtils.getRelativeTimeSpanString(device.seen).toString()
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(device.label + if (device.localOnly) " · lokal" else " · Wi-Fi", style = MaterialTheme.typography.titleSmall)
        Detail(if (clients.isEmpty()) ago else "Aktif · " + clients.joinToString())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (session.enabled) {
                val paused = device.digest in session.paused
                TextButton(onClick = {
                    if (paused) session.allow(device.digest) else session.disconnect(device.digest, false)
                }, modifier = Modifier.weight(1f)) { Text(if (paused) "Izinkan kembali" else "Putuskan") }
            }
            TextButton(onClick = { session.disconnect(device.digest, true) }, modifier = Modifier.weight(1f)) {
                Text("Cabut akses", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (reset) {
        Detail("Semua perangkat harus dipasangkan lagi.")
        DialogPill("Ya, cabut semua akses", Modifier.fillMaxWidth()) { session.reset() }
        TextButton(onClick = { reset = false }, modifier = Modifier.fillMaxWidth()) { Text("Batal") }
    } else {
        TextButton(onClick = { reset = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Reset semua pasangan", color = MaterialTheme.colorScheme.error)
        }
    }
}
