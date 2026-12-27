package app.absentmotion.mcp

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.absentmotion.MainActivity
import app.absentmotion.R
import kotlinx.coroutines.*

class McpService : Service() {
    companion object {
        private const val CHANNEL = "mcp-control"
        private const val ID = 39581
        internal var session: McpSession? = null
            private set
        internal fun attach(activity: MainActivity): McpSession =
            (session ?: McpSession(activity).also { session = it }).also { it.app.activity = activity }

        internal fun allowed(context: Context): Boolean {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "AbsentMotion MCP", NotificationManager.IMPORTANCE_LOW))
            return manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }

    private var monitor: Job? = null
    private fun notification(message: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop = PendingIntent.getService(this, ID, Intent(this, McpService::class.java).setAction("disconnect"), flags)
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("AbsentMotion MCP").setContentText(message).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(false).setDeleteIntent(stop)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Buka", open).addAction(0, "Putuskan", stop).build()
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val link = session
        if (intent?.action == "disconnect" || link == null || !allowed(this)) {
            link?.stop(fromService = true)
            stopSelf()
            return START_NOT_STICKY
        }
        runCatching {
            startForeground(ID, notification("Menyiapkan akses lokal…"))
            link.start()
            monitor?.cancel()
            monitor = link.app.scope.launch {
                var last = ""
                while (link.enabled) {
                    if (!allowed(this@McpService)) { link.stop(); break }
                    link.refresh()
                    val summary = "${link.online.size} perangkat · ${link.app.jobs} tugas"
                    val action = when (link.app.operation) {
                        null, "status", "list" -> link.notice
                        "preview" -> "Merender preview"
                        "project.save", "workspace.sync" -> "Menyimpan"
                        else -> "Mengedit"
                    }
                    val message = listOf(action, summary).joinToString(" · ")
                    McpWidgetUpdates.refresh(this@McpService)
                    if (message != last) {
                        getSystemService(NotificationManager::class.java)?.notify(ID, notification(message))
                        last = message
                    }
                    delay(1000)
                }
            }
        }.onFailure { link.stop(); link.denied() }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        monitor?.cancel()
        session?.stop(fromService = true)
        McpWidgetUpdates.refresh(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
