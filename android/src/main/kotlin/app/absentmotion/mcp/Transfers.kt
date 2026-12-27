package app.absentmotion.mcp

import app.absentmotion.editor.*
import app.absentmotion.model.*
import org.json.JSONArray
import org.json.JSONObject
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.security.MessageDigest
import java.io.InputStream
import java.util.UUID

internal fun InputStream.contentDigest(): Pair<Long,String> {
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(128*1024)
    var total = 0L
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        digest.update(buf,0,n)
    }
    return total to digest.digest().joinToString("") { "%02x".format(it) }
}

internal data class OutputFile(val id: String, val uri: String, val job: String, val device: String)

internal class OutputRegistry {
    private val outputs = linkedMapOf<String,OutputFile>()
    fun register(device: String, job: String, uris: List<String>): List<String> = uris.map { uri ->
        val id = UUID.randomUUID().toString()
        outputs[id] = OutputFile(id,uri,job,device)
        id
    }
    fun forDevice(device: String) = outputs.values.filter { it.device == device }
    fun resolve(device: String,id: String) = checkNotNull(outputs[id]?.takeIf { it.device==device }) { "Unknown export" }
    fun revoke(device: String) { outputs.entries.removeAll { it.value.device == device } }
    fun clear() { outputs.clear() }
}

internal class Downloads(private val controller: Commands) {
    private val workspace get() = controller.app
    private var transfer: String? = null
    private var source: OutputFile? = null
    private var bytes = 0L
    private var size = 0L
    private var checksum = ""
    fun clear() { transfer=null; source=null; bytes=0; size=0; checksum="" }
    fun status() = json("transferId" to transfer,"direction" to "download","fileId" to source?.id,
        "offset" to bytes,"size" to size,"sha256" to checksum)
    private fun requireActive(id: String): OutputFile {
        check(transfer == id)
        return workspace.hub.outputs.resolve(workspace.device,checkNotNull(source).id)
    }
    private fun nameOf(file: OutputFile): String {
        val uri=Uri.parse(file.uri)
        return runCatching {
            workspace.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Export"
    }
    fun register(commands: Commands) = with(commands) {
        action("export.files","Results made by this device in this server session. Optional jobId, offset and limit.") { a ->
            val files = app.hub.outputs.forDevice(app.device).filter { !a.has("jobId") || it.job==a.getString("jobId") }
            val page = files.asReversed().drop(a.optInt("offset",0)).take(a.optInt("limit",50).coerceIn(1,200))
            disk { json("total" to files.size,"files" to page.map { json("fileId" to it.id,"jobId" to it.job,"name" to nameOf(it)) }) }
        }
        action("download.begin","Use ren_download with a fileId from export.files") { a ->
            val file = app.hub.outputs.resolve(app.device,a.getString("fileId"))
            val (length,hash) = disk { checkNotNull(app.contentResolver.openInputStream(Uri.parse(file.uri))).use { it.contentDigest() } }
            check(length>0)
            source=file; size=length; checksum=hash; bytes=0; transfer=UUID.randomUUID().toString()
            status().put("name",disk { nameOf(file) })
        }
        action("download.chunk","Internal to ren_download") { a ->
            val file = requireActive(a.getString("transferId"))
            val offset=a.getLong("offset")
            require(offset==bytes && offset in 0 until size)
            val data = disk {
                val result=ByteArray(minOf(768L*1024,size-offset).toInt())
                val descriptor=checkNotNull(app.contentResolver.openAssetFileDescriptor(Uri.parse(file.uri),"r"))
                descriptor.use { afd ->
                    afd.createInputStream().use { input ->
                        if (offset>0) {
                            val position=afd.startOffset+offset
                            if (runCatching { input.channel.position(position) }.isFailure) {
                                var left=offset
                                while (left>0) left-=input.skip(left).also { require(it>0) { "Cannot seek output" } }
                            }
                        }
                        java.io.DataInputStream(input).readFully(result)
                    }
                }
                Base64.encodeToString(result,Base64.NO_WRAP)
            }
            bytes=minOf(size,offset+768L*1024)
            json("offset" to offset,"data" to data,"next" to bytes)
        }
        action("transfer.status","Optional direction upload or download") { a ->
            if (a.optString("direction")=="upload") uploads.status() else status()
        }
        action("transfer.cancel","transferId, optional direction upload") { a ->
            if (a.optString("direction")=="upload") uploads.abort(json("id" to a.getString("transferId")))
            else { requireActive(a.getString("transferId")); clear(); true }
        }
        action("transfer.resume","transferId, offset in bytes. Upload returns the existing server offset.") { a ->
            if (a.optString("direction")=="upload") uploads.status().also { require(it.getString("transferId")==a.getString("transferId")) }
            else {
                requireActive(a.getString("transferId"))
                bytes=a.getLong("offset").also { require(it in 0..size) }
                status()
            }
        }
    }
}
