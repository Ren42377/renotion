package app.absentmotion.mcp

import android.content.Context
import android.content.pm.PackageManager
import android.net.*
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.InetAddress

internal const val LAN_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
internal const val SERVICE_TYPE = "_renmotion._tcp."
internal const val PORT = 39581

internal fun canUseLan(ctx: Context) = Build.VERSION.SDK_INT < 37 ||
    ContextCompat.checkSelfPermission(ctx,LAN_PERMISSION) == PackageManager.PERMISSION_GRANTED

internal fun samePrivateLink(local: InetAddress, prefix: Int, remote: InetAddress): Boolean {
    if (local !is Inet4Address || remote !is Inet4Address || !local.isSiteLocalAddress ||
        !remote.isSiteLocalAddress || prefix !in 1..32) return false
    val a = local.address
    val b = remote.address
    return (0 until prefix).all { bit ->
        ((a[bit/8].toInt() xor b[bit/8].toInt()) and (128 shr (bit%8))) == 0
    }
}

internal data class WifiLink(val network: Network, val ip: Inet4Address, val prefix: Int)

// Advertise only the selected Wi-Fi network, even if the phone also has cellular or VPN routes.
@Suppress("DEPRECATION")
internal class WifiEndpoint(private val ctx: Context, private val changed: (WifiLink?) -> Unit) {
    private val cm = checkNotNull(ctx.getSystemService(ConnectivityManager::class.java))
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    private var registration: NsdManager.RegistrationListener? = null
    private var watching = false
    private var current: WifiLink? = null
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = refresh()
    }

    private fun refresh() {
        if (!watching) return
        val next = runCatching {
            if (!canUseLan(ctx)) return@runCatching null
            val net = cm.activeNetwork ?: return@runCatching null
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return@runCatching null
            val addr = cm.getLinkProperties(net)?.linkAddresses?.firstOrNull {
                it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 1..32
            } ?: return@runCatching null
            WifiLink(net,addr.address as Inet4Address,addr.prefixLength)
        }.getOrNull()
        if (next == current) return
        unregister()
        current = next
        changed(next)
    }

    fun start() {
        if (!watching) {
            cm.registerDefaultNetworkCallback(callback,android.os.Handler(android.os.Looper.getMainLooper()))
            watching = true
        }
        refresh()
    }

    fun advertise(link: WifiLink, identity: String) {
        if (link != current || Build.VERSION.SDK_INT < 33) return
        val manager = nsd ?: return
        unregister()
        val info = NsdServiceInfo().apply {
            serviceName = "AbsentMotion-" + identity.take(12)
            serviceType = SERVICE_TYPE
            port = PORT
            network = link.network
            setAttribute("id",identity)
            setAttribute("version","3")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
        }
        runCatching {
            manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,listener)
            registration = listener
        }
    }
    private fun unregister() {
        registration?.let { runCatching { nsd?.unregisterService(it) } }
        registration = null
    }
    fun close() {
        unregister()
        if (watching) runCatching { cm.unregisterNetworkCallback(callback) }
        watching = false
        current = null
        changed(null)
    }
}
