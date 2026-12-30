package app.absentmotion.mcp

import org.json.JSONArray
import org.json.JSONObject

internal data class TrustedDevice(val digest: String, val label: String, val seen: Long, val localOnly: Boolean = false)
internal data class Candidate(val device: TrustedDevice, val code: String, val client: String, val from: String, val expires: Long)

internal fun deviceLabel(raw: String) = raw.filter { it.isLetterOrDigit() || it in " ._()-" }.take(48).trim().ifEmpty { "MCP" }

internal fun decodeDevices(raw: String?, legacy: String?): List<TrustedDevice> {
    val valid = Regex("[0-9a-f]{64}")
    if (raw == null) return if (legacy != null && valid.matches(legacy))
        listOf(TrustedDevice(legacy,"Perangkat lokal",0,true)) else emptyList()
    return runCatching {
        val array = JSONArray(raw)
        List(array.length()) { i ->
            val row = array.getJSONObject(i)
            TrustedDevice(row.getString("digest"),deviceLabel(row.getString("label")),row.optLong("seen"),row.optBoolean("localOnly"))
        }.filter { valid.matches(it.digest) }.distinctBy { it.digest }
    }.getOrDefault(emptyList())
}
internal fun encodeDevices(devices: List<TrustedDevice>) = JSONArray().apply {
    devices.forEach { put(JSONObject().put("label",it.label).put("digest",it.digest).put("seen",it.seen).put("localOnly",it.localOnly)) }
}.toString()

internal class PairWindow {
    var until = 0L
        private set
    var pending: Candidate? = null
        private set
    fun start(now: Long) { pending = null; until = now+120000 }
    fun offer(request: Candidate, now: Long) {
        check(now < until && now < request.expires) { "Buka Pasangkan perangkat di HP" }
        check(pending == null || pending?.device?.digest == request.device.digest) { "Permintaan lain sedang menunggu" }
        pending = request
    }
    fun take(now: Long): TrustedDevice? {
        val device = pending?.takeIf { now < until && now < it.expires }?.device
        clear()
        return device
    }
    fun clear() { pending=null; until=0 }
}
