package app.absentmotion.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import app.absentmotion.editor.EditorState
import app.absentmotion.mcp.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OpenversePanel(state: EditorState, audio: Boolean, close: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val account by OvAuth.account.collectAsState()
    val scope = rememberCoroutineScope()
    var checked by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf<Pair<String,String>?>(null) }
    var existing by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                task()
                checked = true
                field = ""
                secret = ""
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = when {
                    e.message == OV_LOGIN -> "Kredensial tidak valid. Masuk kembali."
                    e is OvLimit || e is IllegalArgumentException -> e.message
                    e is IllegalStateException && e.message?.startsWith("Periksa email") == true -> e.message
                    else -> "Tidak dapat terhubung ke Openverse. Periksa koneksi dan coba lagi."
                }
            } finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { submit { OvAuth.session(ctx) } }
    if (checked && !leaving && account.state == "ready") {
        key(account.scope,audio) {
            OpenverseBrowser(state, audio, account, close) { leaving = true }
        }
        return
    }
    Dialog({ if (!busy) close() }, DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Openverse",style = MaterialTheme.typography.headlineSmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (leaving) {
                    Text("Keluar akan menghapus kredensial dan cache Openverse di perangkat ini. Simpan kredensial sebelum keluar karena Openverse tidak bisa menampilkannya lagi.")
                    val keys = backup
                    if (keys == null) TextButton({ submit { backup = OvAuth.backupForOwner(ctx) } }) { Text("Lihat kredensial saya") }
                    else {
                        OutlinedTextField(keys.first,{},readOnly=true,label = { Text("Client ID") })
                        OutlinedTextField(keys.second,{},readOnly=true,label = { Text("Client Secret") })
                    }
                    Button({ submit { OvAuth.logout(ctx); leaving = false; backup = null; existing = true } }) { Text("Hapus dan keluar") }
                    TextButton({ leaving = false; backup = null }) { Text("Batal") }
                }
                else if (account.state == "unverified") {
                    Text("Buka tautan verifikasi di email dari Openverse, lalu periksa kembali di sini.")
                    Button({ submit { OvAuth.session(ctx,checkEmail = true) } }) { Text("Saya sudah verifikasi") }
                    TextButton({ leaving = true }) { Text("Ganti akun") }
                } else {
                    Text(if (existing) "Masukkan kredensial API Openverse pribadi."
                        else "Daftar untuk mencari gambar dan audio. Email, nama aplikasi unik dan deskripsi penggunaan akan dikirim ke Openverse.")
                    OutlinedTextField(field,{ field = it.take(254) },Modifier.fillMaxWidth(),singleLine = true,
                        label = { Text(if (existing) "Client ID" else "Email") })
                    if (existing) OutlinedTextField(secret,{ secret = it.take(512) },Modifier.fillMaxWidth(),singleLine = true,
                        label = { Text("Client Secret") }, visualTransformation = PasswordVisualTransformation())
                    Button(onClick = {
                        submit { OvAuth.login(ctx,field.trim(),secret.trim(),if (existing) null else field.trim()) }
                    }, enabled = field.isNotBlank() && (!existing || secret.isNotBlank())) {
                        Text(if (existing) "Masuk" else "Daftar gratis")
                    }
                    TextButton({ existing = !existing; field = ""; secret = ""; error = null }) {
                        Text(if (existing) "Daftar dengan email" else "Masuk dengan API Key")
                    }
                }
                error?.let {
                    Text(it,color = MaterialTheme.colorScheme.error)
                    TextButton({ submit { OvAuth.session(ctx,checkEmail = true) } }) { Text("Periksa sesi") }
                }
                TextButton(close,enabled = !busy) { Text("Kembali") }
            }
        }
    }
}
