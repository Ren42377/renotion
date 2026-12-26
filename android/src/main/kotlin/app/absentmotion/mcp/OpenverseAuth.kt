package app.absentmotion.mcp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

internal const val OV_LOGIN = "OPENVERSE_LOGIN_REQUIRED"
internal const val OV_VERIFY = "OPENVERSE_EMAIL_VERIFICATION_REQUIRED"
internal const val OV_API = "https://api.openverse.org/v1/"

internal fun ovApi(url: URL) = url.protocol == "https" && url.host.equals("api.openverse.org", true) &&
    url.port in listOf(-1,443) && url.userInfo == null && url.path.startsWith("/v1/")

internal data class OvAccount(val state: String = "signedOut", val scope: String = "",
    val tier: String = "", val remaining: Int? = null, val limit: String? = null) {
    fun publicInfo() = json("state" to state, "verified" to (state == "ready"),
        "tier" to tier, "remaining" to remaining, "limit" to limit)
}

internal fun ovAuthBody(path: String, fields: Map<String,String>): Pair<String,ByteArray> = when (path) {
    "auth_tokens/register/" -> "application/json" to JSONObject(fields).toString().toByteArray()
    "auth_tokens/token/" -> "application/x-www-form-urlencoded" to fields.entries.joinToString("&") {
        it.key + "=" + URLEncoder.encode(it.value,"UTF-8")
    }.toByteArray()
    else -> error("Unknown Openverse login endpoint")
}

internal fun ovAccount(scope: String, info: JSONObject): OvAccount =
    if (info.optBoolean("verified",false)) OvAccount("ready",scope,info.optString("rate_limit_model","standard"))
    else OvAccount("unverified",scope)

// Only the Android login dialog ever accepts credentials. No shared secret in the APK.
private class OvVault(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "openverse-credentials"))
    private val alias = "absent.openverse.v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun write(data: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(data.toString().toByteArray())
        val out = file.startWrite()
        try { out.write(bytes); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
    fun read(): JSONObject? {
        val bytes = try { file.readFully() } catch (_: java.io.FileNotFoundException) { return null }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return JSONObject(String(cipher.doFinal(bytes,12,bytes.size - 12),Charsets.UTF_8))
    }
    fun delete() { file.delete() }
}

internal object OvAuth {
    val account = MutableStateFlow(OvAccount())
    private val gate = Mutex()
    private var access = ""
    private var expires = 0L
    private fun clear() { access = ""; expires = 0; account.value = OvAccount() }

    private fun request(path: String, fields: Map<String,String>? = null, token: String? = null): JSONObject {
        val conn = URL(OV_API + path).openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept","application/json")
            conn.setRequestProperty("User-Agent","AbsentMotion-Ren/1.0")
            if (token != null) conn.setRequestProperty("Authorization","Bearer $token")
            if (fields != null) {
                val (type,bytes) = ovAuthBody(path,fields)
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type",type)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            when (val code = conn.responseCode) {
                in 200..299 -> return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                400,401,403 -> if (path.endsWith("register/")) error("Periksa email dan nama aplikasi. Nama harus unik.")
                    else { clear(); error(OV_LOGIN) }
                429 -> throw OvLimit(System.currentTimeMillis() + retryDelayMs(conn.getHeaderField("Retry-After"),""),"Openverse")
                else -> throw IOException("Openverse gagal terhubung (HTTP $code)")
            }
        } finally { conn.disconnect() }
    }

    private fun connect(vault: OvVault, keys: JSONObject, save: Boolean) {
        val result = request("auth_tokens/token/", mapOf("grant_type" to "client_credentials",
            "client_id" to keys.getString("client_id"), "client_secret" to keys.getString("client_secret")))
        val token = result.getString("access_token")
        require(token.isNotBlank())
        if (save) vault.write(keys)
        val status = ovAccount(keys.getString("scope"),request("rate_limit/", token = token))
        if (status.state == "ready") {
            access = token
            expires = System.currentTimeMillis() + (result.optLong("expires_in",3600) - 60).coerceIn(1,86400) * 1000
        } else {
            access = ""
            expires = 0
        }
        account.value = status
    }

    suspend fun login(ctx: Context, id: String, secret: String, email: String? = null) = withContext(Dispatchers.IO) {
        gate.withLock {
            val vault = OvVault(ctx)
            val scope = UUID.randomUUID().toString()
            if (email != null) {
                require(android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) { "Email tidak valid" }
                val keys = request("auth_tokens/register/",mapOf("name" to "AbsentMotion-$scope",
                    "description" to "Find openly licensed images and sound effects for video editing in AbsentMotion.",
                    "email" to email))
                vault.write(json("client_id" to keys.getString("client_id"), "client_secret" to keys.getString("client_secret"), "scope" to scope))
                clear()
                account.value = OvAccount("unverified",scope)
            } else {
                require(id.isNotBlank() && secret.isNotBlank()) { "Lengkapi Client ID dan Client Secret." }
                connect(vault,json("client_id" to id,"client_secret" to secret,"scope" to scope),true)
            }
        }
    }
    // Shown only after an explicit tap inside the secure login window, never by MCP.
    suspend fun backupForOwner(ctx: Context): Pair<String,String> = withContext(Dispatchers.IO) {
        gate.withLock {
            val data = checkNotNull(OvVault(ctx).read())
            data.getString("client_id") to data.getString("client_secret")
        }
    }

    suspend fun logout(ctx: Context) = withContext(Dispatchers.IO) {
        gate.withLock {
            val scope = account.value.scope
            clear()
            OvVault(ctx).delete()
            if (scope.isNotBlank()) {
                File(ctx.cacheDir,"openverse-search/$scope").deleteRecursively()
                File(ctx.cacheDir,"openverse/$scope").deleteRecursively()
            }
        }
    }

    suspend fun session(ctx: Context, checkEmail: Boolean = false, rejected: String? = null): OvAccount = withContext(Dispatchers.IO) {
        gate.withLock {
            if (rejected != null && rejected == access) expires = 0
            if (account.value.state == "ready" && System.currentTimeMillis() < expires) return@withLock account.value
            if (account.value.state == "unverified" && !checkEmail) return@withLock account.value
            val vault = OvVault(ctx)
            val keys = vault.read() ?: return@withLock OvAccount()
            connect(vault,keys,false)
            account.value
        }
    }

    suspend fun requireSession(ctx: Context): OvAccount = session(ctx).also {
        check(it.state == "ready") { if (it.state == "unverified") OV_VERIFY else OV_LOGIN }
    }

    suspend fun bearer(ctx: Context, scope: String, rejected: String? = null): String {
        session(ctx,rejected = rejected)
        return gate.withLock {
            check(access.isNotEmpty() && account.value.scope == scope) { OV_LOGIN }
            access
        }
    }
    suspend fun reject(token: String, scope: String) = gate.withLock {
        if (access == token && account.value.scope == scope) clear()
    }

    suspend fun headers(conn: HttpsURLConnection, scope: String) {
        val name = "oauth2_client_credentials_sustained"
        for (key in listOf(name,"enhanced_$name")) {
            val left = conn.getHeaderField("X-RateLimit-Available-$key")?.toIntOrNull() ?: continue
            val limit = conn.getHeaderField("X-RateLimit-Limit-$key")
            gate.withLock {
                val current = account.value
                if (current.scope == scope && current.state == "ready") account.value = current.copy(remaining=left, limit=limit)
            }
        }
    }
}
