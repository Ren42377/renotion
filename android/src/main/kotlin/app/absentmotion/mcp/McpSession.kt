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
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.*

internal val LocalMcp = staticCompositionLocalOf<McpSession?> { null }
private const val KEY = "RenMotionLocalControl"
private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
// A routing label, not a credential. Never send the client token or stored digest via Intent.
internal fun wakeAction(digest: String): String =
    "app.absentmotion.mcp.WAKE_" + sha(("ren-motion:wake:v1:" + digest).toByteArray()).hex().take(32)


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

private class ClientEditor(val workspace: Workspace, val name: String, val device: String, val lan: Boolean) {
    val commands = Commands(workspace)
    val gate = Mutex()
    var lastSeen = SystemClock.elapsedRealtime()
    fun close() {
        commands.clear()
        workspace.shutdown()
    }
}

internal class McpSession(activity: MainActivity) {
    val app = Collaboration(activity)
    private val prefs = app.getSharedPreferences("mcp_pair", Context.MODE_PRIVATE)
    private val editors = linkedMapOf<String,ClientEditor>()
    private val servers = mutableMapOf<Boolean,SSLServerSocket>()
    private val sockets = ConcurrentHashMap<SSLSocket,Boolean>()
    private val owners = ConcurrentHashMap<SSLSocket,String>()
    private val requests = ConcurrentHashMap<SSLSocket,Job>()
    private var tls: Pair<SSLContext,ByteArray>? = null
    private var generation = 0
    private var job: Job? = null
    private var wakeReceiver: BroadcastReceiver? = null
    private var lastWake: Long? = null
    private var wifi: WifiEndpoint? = null
    private val pairing = PairWindow()
    var devices by mutableStateOf(decodeDevices(prefs.getString("devices",null),prefs.getString("digest",null)))
        private set
    var candidate by mutableStateOf<Candidate?>(null)
        private set
    var accepting by mutableStateOf(false)
        private set
    var paused by mutableStateOf(emptySet<String>())
        private set
    var online by mutableStateOf(emptyMap<String,List<String>>())
        private set
    var showSettings by mutableStateOf(false)
    var enabled by mutableStateOf(false)
        private set
    var local by mutableStateOf(true)
        private set
    var lan by mutableStateOf(false)
        private set
    var address by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf("MCP nonaktif")
        private set
    var recent by mutableStateOf(emptyList<String>())
        private set
    var startedAt = 0L
        private set
    val paired get() = devices.isNotEmpty()
    val listening get() = enabled && servers.values.any { it.isBound && !it.isClosed }

    fun detach(activity: MainActivity) {
        if (app.activity === activity) {
            dismiss()
            app.activity = null
        }
    }
    fun notificationsAllowed() = McpService.allowed(app)
    fun denied() { notice = "Izinkan notifikasi MCP di Pengaturan Android agar sesi bisa diputus." }
    fun activate() {
        if (!notificationsAllowed()) return denied()
        runCatching { androidx.core.content.ContextCompat.startForegroundService(app, android.content.Intent(app, McpService::class.java)) }
            .onFailure { notice = "Tidak dapat memulai MCP: " + it.javaClass.simpleName }
    }

    private fun persist() {
        prefs.edit().remove("digest").putString("devices",encodeDevices(devices)).apply()
    }
    private fun listenForWake() {
        wakeReceiver?.let { runCatching { app.applicationContext.unregisterReceiver(it) } }
        wakeReceiver = null
        if (!enabled || !local || devices.isEmpty()) return
        val filter = IntentFilter()
        devices.filter { it.localOnly }.forEach { filter.addAction(wakeAction(it.digest)) }
        if (filter.countActions()==0) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (enabled && intent.action?.let(filter::hasAction) == true && intent.`package` == app.packageName) {
                    lastWake = SystemClock.elapsedRealtime()
                }
            }
        }
        try {
            ContextCompat.registerReceiver(app.applicationContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            wakeReceiver = receiver
        } catch (_: RuntimeException) {
            // The paired socket can still serve requests on devices without this facility.
        }
    }

    fun wakeStatus() = json("registered" to (wakeReceiver != null),
        "lastSignalMsAgo" to lastWake?.let { SystemClock.elapsedRealtime() - it })


    fun beginPair() {
        if (!listening) { notice="Aktifkan server terlebih dahulu"; return }
        pairing.start(SystemClock.elapsedRealtime())
        candidate = null
        accepting = true
        notice = "Panggil ren_pair atau ren_repair dalam 2 menit"
    }
    fun reject() {
        pairing.clear()
        accepting = false
        candidate = null
        if (enabled) notice="Server aktif"
    }
    fun dismiss() { reject(); showSettings=false }
    fun confirm() {
        if (!enabled || !showSettings || !app.visible) return
        val choice = pairing.take(SystemClock.elapsedRealtime())
        reject()
        if (choice == null) { notice="Permintaan kedaluwarsa"; return }
        devices = devices.filterNot { it.digest == choice.digest } + choice
        persist()
        listenForWake()
        notice = "Terpasang · " + choice.label
    }

    private fun drop(key: String) { editors.remove(key)?.close() }
    fun disconnect(id: String, revoke: Boolean) {
        paused = paused + id
        owners.filterValues { it == id }.keys.forEach { requests[it]?.cancel(); runCatching { it.close() } }
        editors.filterValues { it.device == id }.keys.toList().forEach(::drop)
        if (revoke) {
            app.outputs.revoke(id)
            devices = devices.filterNot { it.digest==id }
            paused = paused - id
            persist()
            listenForWake()
        }
        refresh()
    }
    fun allow(id: String) { paused = paused - id }
    fun reset() {
        reject()
        devices.toList().forEach { disconnect(it.digest,true) }
        persist()
        notice="Semua izin perangkat dicabut"
    }
    fun refresh() {
        val now = SystemClock.elapsedRealtime()
        if (accepting && now >= pairing.until) reject()
        if (lan && !canUseLan(app)) enableLan(false)
        editors.filterValues { !it.gate.isLocked && !it.workspace.working && now - it.lastSeen > 15*60_000L &&
            it.workspace.info().getString("syncStatus") == "synced" }
            .keys.toList().forEach(::drop)
        online = editors.values.filter { it.workspace.working || it.gate.isLocked || now-it.lastSeen < 90000L }
            .groupBy({ it.device },{ it.name })
    }
    fun enableLocal(on: Boolean) {
        local=on
        if (!on) closeListener(false) else if (enabled) listen(false,null)
        listenForWake()
    }
    fun enableLan(on: Boolean) {
        lan=on && canUseLan(app)
        if (!lan) {
            wifi?.close()
            wifi=null
            if (on) notice="Izinkan jaringan lokal untuk mengaktifkan Wi-Fi"
        } else if (enabled && tls != null) {
            val watcher = wifi ?: WifiEndpoint(app) { next ->
                closeListener(true)
                if (next!=null && lan && enabled) listen(true,next)
            }.also { wifi=it }
            runCatching { watcher.start() }.onFailure { notice="Wi-Fi tidak tersedia" }
        }
    }
    private fun closeListener(remote: Boolean) {
        if (remote) address=null
        servers.remove(remote)?.let { runCatching { it.close() } }
        sockets.filterValues { it==remote }.keys.forEach { requests[it]?.cancel(); runCatching { it.close() } }
        if (!(if (remote) lan else local))
            editors.filterValues { it.lan == remote }.keys.toList().forEach(::drop)
        if (candidate?.device?.localOnly == !remote) reject()
    }
    fun stop(revoke: Boolean = false, fromService: Boolean = false) {
        generation++
        enabled=false
        startedAt=0L
        local=true
        lan=false
        reject()
        wifi?.close()
        wifi=null
        listenForWake()
        lastWake=null
        job?.cancel()
        job=null
        tls=null
        closeListener(false)
        closeListener(true)
        editors.keys.toList().forEach(::drop)
        app.outputs.clear()
        online=emptyMap()
        paused=emptySet()
        if (!fromService) app.stopService(Intent(app,McpService::class.java))
        if (revoke) { devices=emptyList(); persist() }
        notice="MCP nonaktif"
    }

    fun start() {
        if (enabled) return
        val epoch = ++generation
        startedAt = SystemClock.elapsedRealtime()
        enabled=true
        listenForWake()
        notice="Menyiapkan koneksi…"
        job = app.scope.launch {
            try {
                val identity = withContext(Dispatchers.IO) { endpoint() }
                if (generation != epoch) return@launch
                tls=identity
                notice="Server aktif"
                if (local) listen(false,null)
                if (lan) enableLan(true)
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) {
                if (generation==epoch) { stop(); notice="Koneksi gagal · " + e.javaClass.simpleName }
            }
        }
    }

    private fun listen(remote: Boolean, network: WifiLink?) {
        val (context,cert) = tls ?: return
        if (servers.containsKey(remote)) return
        val epoch = generation
        val listener = context.serverSocketFactory.createServerSocket() as SSLServerSocket
        listener.enabledProtocols=arrayOf("TLSv1.3")
        listener.reuseAddress=true
        servers[remote]=listener
        app.scope.launch {
            try {
                val host = network?.ip ?: InetAddress.getByName("127.0.0.1")
                withContext(Dispatchers.IO) { listener.bind(InetSocketAddress(host,PORT),12) }
                if (servers[remote] !== listener || generation!=epoch) return@launch
                if (network != null) {
                    address = checkNotNull(host.hostAddress) { "Alamat Wi-Fi tidak tersedia" } + ":" + PORT
                    wifi?.advertise(network,sha(cert).hex())
                }
                while (isActive && !listener.isClosed) {
                    val socket = withContext(Dispatchers.IO) { listener.accept() as SSLSocket }
                    if (servers[remote] !== listener || generation!=epoch || sockets.size>=20 ||
                        network != null && (!canUseLan(app) || !samePrivateLink(network.ip,network.prefix,socket.inetAddress))) {
                        socket.close()
                        continue
                    }
                    sockets[socket]=remote
                    app.scope.launch(Dispatchers.IO) {
                        requests[socket]=currentCoroutineContext().job
                        try { socket.use { serve(it,cert,epoch,remote,listener) } }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { /* A failed or incomplete frame stays local to this connection. */ }
                        finally { requests.remove(socket); owners.remove(socket); sockets.remove(socket) }
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) {
                if (servers[remote] === listener) {
                    closeListener(remote)
                    notice = (if(remote) "Wi-Fi" else "Lokal") + " gagal · " + e.javaClass.simpleName
                }
            } finally { runCatching { listener.close() } }
        }
    }
    private fun authenticated(digest: String,remote: Boolean): TrustedDevice {
        val device = devices.singleOrNull { it.digest==digest && (it.localOnly != remote) }
            ?: error("pair_required: Pasangkan perangkat di HP")
        check(device.digest !in paused) { "device_paused: Izinkan kembali di HP" }
        return device
    }
    private suspend fun serve(socket: SSLSocket, cert: ByteArray, epoch: Int, remote: Boolean, listener: SSLServerSocket) {
        socket.soTimeout=8000
        socket.startHandshake()
        val input=DataInputStream(socket.inputStream)
        val size=input.readInt()
        require(size in 1..1_500_000)
        val req=JSONObject(String(ByteArray(size).also { input.readFully(it) }, Charsets.UTF_8))
        val token=req.getString("token")
        require(token.matches(Regex("[0-9a-f]{64}")))
        val digest=sha(token.toByteArray()).hex()
        owners[socket]=digest
        val action=req.getString("action")
        val agent=deviceLabel(req.optString("client","MCP"))
        val session=req.optString("session","legacy")
        require(session.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        val key=sha("$digest/$session".toByteArray()).hex()
        val response = try {
            withContext(Dispatchers.Main.immediate) {
                fun valid() {
                    ensureActive()
                    check(enabled && generation==epoch && servers[remote]===listener && (!remote || canUseLan(app)))
                    check(notificationsAllowed()) { "Notifications disabled" }
                }
                valid()
                if (action=="pair") {
                    check(app.visible && showSettings && accepting) { "Buka Pengaturan → MCP → Pasangkan perangkat di HP" }
                    val label=deviceLabel(req.optString("device",if(remote) "Laptop" else "HP"))
                    val choice=Candidate(TrustedDevice(digest,label,System.currentTimeMillis(),!remote),
                        sha(cert + token.toByteArray()).hex().take(10),agent,
                        socket.inetAddress.hostAddress.orEmpty(),pairing.until)
                    pairing.offer(choice,SystemClock.elapsedRealtime())
                    candidate=choice
                    return@withContext json("pending" to true,"pairProtocol" to 3)
                }
                if (action=="pair.check" && pairing.pending?.device?.digest==digest)
                    return@withContext json("pending" to true)
                val device=authenticated(digest,remote)
                if (action=="pair.check") return@withContext json("paired" to true)
                if (action=="session.close") {
                    editors[key]?.let { client ->
                        check(!client.gate.isLocked && !client.workspace.working) { "Client is busy. Wait for current operation." }
                        if (client.workspace.ai != null) {
                            check(client.workspace.info().getString("syncStatus") == "synced") { "Save the project and wait for sync before disconnecting" }
                            client.gate.withLock {
                                val saved = client.workspace.sync(close=true)
                                check(!saved.optBoolean("pending")) { "Sync pending. Check status." }
                            }
                        }
                    }
                    drop(key)
                    refresh()
                    return@withContext json("closed" to true)
                }
                val now=System.currentTimeMillis()
                if (now-device.seen>30000) {
                    devices=devices.map { if (it==device) it.copy(seen=now) else it }
                    persist()
                }
                val editor = editors.getOrPut(key) {
                    check(editors.size<16) { "Too many sessions. Disconnect an idle client." }
                    val workspace=Workspace(app,key,digest)
                    ClientEditor(workspace,agent,digest,remote)
                }
                editor.lastSeen=SystemClock.elapsedRealtime()
                refresh()
                editor.gate.withLock {
                    valid()
                    authenticated(digest,remote)
                    check(editors[key] === editor) { "session_closed" }
                    if (action !in setOf("status","list","upload.chunk","download.chunk","job.status")) {
                        recent=(listOf(agent+" · "+deviceLabel(action))+recent).take(5)
                    }
                    editor.workspace.operation=action
                    try {
                        editor.commands.call(action,req.optJSONObject("args") ?: JSONObject()).also {
                            if (action=="status") it.put("backgroundWake",wakeStatus()).put("connection",
                                json("transport" to if(remote) "wifi" else "local","client" to agent,
                                    "devices" to online.size,"sessions" to editors.size,"jobs" to app.jobs,"version" to 3))
                        }
                    } finally {
                        editor.workspace.operation=null
                        editor.lastSeen=SystemClock.elapsedRealtime()
                    }
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (e: Exception) { json("error" to (e.message ?: e.javaClass.simpleName).take(512)) }
        val bytes=response.toString().toByteArray()
        DataOutputStream(socket.outputStream).apply { writeInt(bytes.size); write(bytes); flush() }
    }
}
