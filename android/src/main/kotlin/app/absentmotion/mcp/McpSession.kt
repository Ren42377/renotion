package app.absentmotion.mcp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import app.absentmotion.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.*

internal val LocalMcp = staticCompositionLocalOf<McpSession?> { null }
private const val KEY = "RenMotionLocalControl"
private const val PORT = 39581
private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
// A routing label, not a credential. Never send the client token or stored digest via Intent.
internal fun wakeAction(digest: String): String =
    "app.absentmotion.mcp.WAKE_" + sha(("ren-motion:wake:v1:" + digest).toByteArray()).hex().take(32)

private data class Candidate(val digest: String, val code: String)

private fun endpoint(): Pair<SSLContext, ByteArray> {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    if (!store.containsAlias(KEY)) {
        val spec = KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
            .build()
        KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
    }
    val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, null) }
    val tls = SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, null) }
    return tls to store.getCertificate(KEY).encoded
}

internal class McpSession(activity: MainActivity) {
    val app = Workspace(activity)
    var showSettings by mutableStateOf(false)
    var startedAt = 0L
        private set
    val listening get() = enabled && server?.let { it.isBound && !it.isClosed } == true
    fun detach(activity: MainActivity) {
        if (app.activity === activity) {
            commands.screen.clear()
            commands.home = null
            commands.export = null
            showSettings = false
            app.activity = null
            app.live = false
        }
    }
    fun notificationsAllowed() = McpService.allowed(app)
    fun denied() { notice = "Izinkan notifikasi MCP di Pengaturan Android agar sesi bisa diputus." }
    fun activate() {
        if (!notificationsAllowed()) return denied()
        runCatching { androidx.core.content.ContextCompat.startForegroundService(app, android.content.Intent(app, McpService::class.java)) }
            .onFailure { notice = "Tidak dapat memulai MCP: " + it.javaClass.simpleName }
    }
    private val prefs = app.getSharedPreferences("mcp_pair", Context.MODE_PRIVATE)
    private var client by mutableStateOf(prefs.getString("digest", null))
    private var pending by mutableStateOf<Candidate?>(null)
    val code get() = pending?.code
    val paired get() = client != null
    var enabled by mutableStateOf(false)
        private set
    var notice by mutableStateOf("MCP nonaktif")
        private set
    var recent by mutableStateOf(emptyList<String>())
        private set
    private var job: Job? = null
    private val gate = Mutex()
    private val sockets = java.util.concurrent.ConcurrentHashMap.newKeySet<SSLSocket>()
    private var server: SSLServerSocket? = null
    private var generation = 0
    private var wakeReceiver: BroadcastReceiver? = null
    private var lastWake: Long? = null

    // Some Android builds suspend the whole UID while a foreground service is still
    // running. A package-scoped broadcast can let Android schedule the pending socket.
    // This receiver cannot start the service, pair a client, or run any editor action.
    private fun listenForWake() {
        val digest = client ?: return
        if (!enabled || wakeReceiver != null) return
        val action = wakeAction(digest)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (enabled && intent.action == action && intent.`package` == app.packageName) {
                    lastWake = SystemClock.elapsedRealtime()
                }
            }
        }
        try {
            ContextCompat.registerReceiver(app.applicationContext, receiver, IntentFilter(action), ContextCompat.RECEIVER_EXPORTED)
            wakeReceiver = receiver
        } catch (_: RuntimeException) {
            // The paired socket can still serve requests on devices without this facility.
        }
    }

    fun wakeStatus() = json("registered" to (wakeReceiver != null),
        "lastSignalMsAgo" to lastWake?.let { SystemClock.elapsedRealtime() - it })

    var review by mutableStateOf<app.absentmotion.tools.custom.Review?>(null)
    val commands = Commands(app)
    fun confirm() {
        val choice = pending ?: return
        client = choice.digest
        prefs.edit().putString("digest", choice.digest).apply()
        listenForWake()
        pending = null
        notice = "Termux terhubung"
    }

    fun stop(revoke: Boolean = false, fromService: Boolean = false) {
        generation++
        enabled = false
        startedAt = 0L
        wakeReceiver?.let { runCatching { app.applicationContext.unregisterReceiver(it) } }
        wakeReceiver = null
        lastWake = null
        pending = null
        job?.cancel()
        job = null
        runCatching { server?.close() }
        server = null
        sockets.forEach { runCatching { it.close() } }
        review?.discard()
        review = null
        commands.clear()
        app.shutdown()
        if (!fromService) app.stopService(android.content.Intent(app, McpService::class.java))
        if (revoke) {
            client = null
            prefs.edit().clear().apply()
        }
        notice = "MCP nonaktif"
    }

    fun start() {
        if (enabled) return
        val epoch = ++generation
        startedAt = SystemClock.elapsedRealtime()
        enabled = true
        listenForWake()
        notice = "Menyiapkan koneksi…"
        job = app.scope.launch {
            try {
                val (context, cert) = withContext(Dispatchers.IO) { endpoint() }
                val listener = (context.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
                    enabledProtocols = arrayOf("TLSv1.3")
                    reuseAddress = true
                }
                server = listener
                withContext(Dispatchers.IO) { listener.bind(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 4) }
                notice = if (paired) "Akses penuh aktif" else "Jalankan ren_pair di Codex"
                withContext(Dispatchers.IO) {
                    while (isActive) {
                        val socket = listener.accept() as SSLSocket
                        if (!isActive || sockets.size >= 6) { socket.close(); continue }
                        sockets.add(socket)
                        launch {
                            try { socket.use { serve(it, cert, epoch) } }
                            catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { /* Invalid frames and disconnected clients end this connection. */ }
                            finally { sockets.remove(socket) }
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                if (generation == epoch) {
                    stop()
                    notice = "Koneksi gagal · " + e.javaClass.simpleName
                }
            }
        }
    }

    private suspend fun serve(socket: SSLSocket, cert: ByteArray, epoch: Int) {
        socket.soTimeout = 8000
        socket.startHandshake()
        val input = DataInputStream(socket.inputStream)
        val size = input.readInt()
        require(size in 1..1_500_000)
        val payload = ByteArray(size)
        input.readFully(payload)
        val req = JSONObject(String(payload, Charsets.UTF_8))
        val token = req.getString("token")
        require(token.matches(Regex("[0-9a-f]{64}")))
        val digest = sha(token.toByteArray()).hex()
        val action = req.getString("action")
        val response = try {
            withContext(Dispatchers.Main.immediate) {
                check(epoch == generation && enabled)
                if (action == "pair") {
                    require(app.visible) { "needs_foreground" }
                    require(!paired) { "Sudah dipasangkan. Cabut akses lama di aplikasi untuk memasangkan ulang." }
                    val candidate = Candidate(digest, sha(cert + token.toByteArray()).hex().take(10))
                    require(pending == null || pending == candidate) { "Tolak permintaan lama di aplikasi" }
                    pending = candidate
                    json("pending" to true)
                } else {
                    require(client == digest) { "Pasangkan lewat Pengaturan MCP dan ren_pair" }
                    gate.withLock {
                        ensureActive()
                        check(epoch == generation && enabled)
                        if (action !in listOf("status", "list", "upload.chunk")) {
                            recent = (listOf(action.take(60)) + recent).take(5)
                        }
                        check(notificationsAllowed()) { "Notifications disabled" }
                        app.operation = action
                        try {
                            commands.call(action, req.optJSONObject("args") ?: JSONObject()).also {
                                if (action == "status") it.put("backgroundWake", wakeStatus())
                            }
                        }
                        finally { app.operation = null }
                    }
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
          catch (e: Exception) { json("error" to (e.message ?: e.javaClass.simpleName).take(512)) }
        val bytes = response.toString().toByteArray()
        DataOutputStream(socket.outputStream).apply { writeInt(bytes.size); write(bytes); flush() }
    }
}
