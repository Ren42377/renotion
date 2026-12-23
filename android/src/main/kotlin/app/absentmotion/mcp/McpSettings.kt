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
internal fun AccessIndicator() {
    val session = LocalMcp.current ?: return
    session.review?.let { item ->
        app.absentmotion.ui.home.ToolReviewDialog(item) { session.review = null }
    }
    if (session.enabled) Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Text("MCP · Putus", color = Am.OnAccent, modifier = Modifier.background(Am.Accent, RoundedCornerShape(16.dp))
            .clickable { session.stop() }.padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

@Composable
internal fun McpSettings() {
    val session = LocalMcp.current ?: return
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(Am.Card, RoundedCornerShape(16.dp)).clickable { open = true }.padding(18.dp)) {
        Text("MCP", Modifier.weight(1f), color = Am.Navy, fontWeight = FontWeight.Bold)
        Text(if (session.enabled) "Aktif" else "Termux", color = Am.Accent)
    }
    if (open) Dialog(onDismissRequest = { open = false }) {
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
            DialogPill(if (session.enabled) "Putuskan" else "Aktifkan akses penuh", Modifier.fillMaxWidth()) {
                if (session.enabled) session.stop() else session.start()
            }
            if (session.paired) DialogPill("Cabut pasangan", Modifier.fillMaxWidth()) { session.stop(revoke = true) }
            session.recent.forEach { Text(it, color = Am.HomeDim) }
            DialogPill("Tutup", Modifier.fillMaxWidth()) { open = false }
        }
    }
}
