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
    session.review?.let { item ->
        app.absentmotion.ui.home.ToolReviewDialog(item) { session.review = null }
    }
    if (ready && session.showSettings) McpDialog(session)
}

@Composable
internal fun McpSettings() {
    val session = LocalMcp.current ?: return
    Row(Modifier.fillMaxWidth().background(Am.Card, RoundedCornerShape(16.dp)).clickable { session.showSettings = true }.padding(18.dp)) {
        Text("MCP", Modifier.weight(1f), color = Am.Navy, fontWeight = FontWeight.Bold)
        Text(if (session.enabled) "Aktif" else "Termux", color = Am.Accent)
    }
}

internal const val OPEN_MCP_SETTINGS = "app.absentmotion.mcp.SETTINGS"

@Composable
private fun McpDialog(session: McpSession) {
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { if (it) session.activate() else session.denied() }
    Dialog(onDismissRequest = { session.showSettings = false }) {
        Column(Modifier.fillMaxWidth().background(Am.Card, RoundedCornerShape(20.dp))
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("MCP · Termux", color = Am.Navy, fontWeight = FontWeight.Bold)
            Text("Akses penuh selama sesi, termasuk menghapus proyek dan mengubah pengaturan. Hanya pasangkan Termux milikmu.", color = Am.Navy)
            Text(session.notice, color = Am.Accent)
            session.code?.let { code ->
                Text("Cocokkan kode ini dengan hasil ren_pair di Codex", color = Am.Navy)
                Text(code, fontWeight = FontWeight.Bold, color = Am.Navy)
                DialogPill("Kode sama, pasangkan", Modifier.fillMaxWidth()) { session.confirm() }
            }
            if (session.enabled) {
                Text("Sesi berlanjut di latar belakang. Putuskan lewat notifikasi AbsentMotion MCP.", color = Am.Navy)
            } else DialogPill("Aktifkan akses penuh", Modifier.fillMaxWidth()) {
                if (android.os.Build.VERSION.SDK_INT >= 33 && !session.notificationsAllowed())
                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else session.activate()
            }
            if (session.paired) DialogPill("Cabut pasangan", Modifier.fillMaxWidth()) { session.stop(revoke = true) }
            session.recent.forEach { Text(it, color = Am.HomeDim) }
            DialogPill("Tutup", Modifier.fillMaxWidth()) { session.showSettings = false }
        }
    }
}
