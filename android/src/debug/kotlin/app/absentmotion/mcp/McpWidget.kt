package app.absentmotion.mcp

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.absentmotion.MainActivity
import app.absentmotion.R
import app.absentmotion.i18n.inAppLanguage
import java.text.DateFormat
import java.util.Date

private const val CHECK = "app.absentmotion.mcp.widget.CHECK"
private const val END = "app.absentmotion.mcp.widget.END"
private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

class McpWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        McpWidgetUpdates.refresh(context, force = true)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        McpWidgetUpdates.refresh(context, force = true)

    override fun onDisabled(context: Context) = McpWidgetUpdates.disabled()

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CHECK -> {
                McpWidgetUpdates.refresh(context, force = true)
                val ctx = context.inAppLanguage()
                val time = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date())
                android.widget.Toast.makeText(ctx, ctx.getString(R.string.mw_updated, time), android.widget.Toast.LENGTH_SHORT).show()
            }
            END -> {
                // A cached launcher action must never end a newer session.
                val since = intent.data?.lastPathSegment?.toLongOrNull()
                McpService.session?.takeIf { it.enabled && it.startedAt == since }?.stop()
                McpWidgetUpdates.refresh(context, force = true)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> McpWidgetUpdates.refresh(context, force = true)
            else -> super.onReceive(context, intent)
        }
    }

}

private data class WidgetState(
    val since: Long,
    val title: Int,
    val detail: String,
    val tint: Int,
)

internal object McpWidgetUpdates {
    private var present: Boolean? = null
    private var last: WidgetState? = null

    fun disabled() {
        present = false
        last = null
    }

    private fun state(context: Context): WidgetState {
        val session = McpService.session?.takeIf { it.enabled }
            ?: return WidgetState(0L, R.string.mw_off, context.getString(R.string.mw_off_info), 0xffa6acb8.toInt())
        val amber = 0xffffb454.toInt()
        if (!session.listening) return WidgetState(session.startedAt, R.string.mw_starting, context.getString(R.string.mw_preparing), amber)
        if (!session.paired) return WidgetState(session.startedAt, R.string.mw_pair, context.getString(R.string.mw_pair_info), amber)
        val app = session.app
        // Keep project names, pairing codes and command parameters off the home screen.
        val detail = when (app.operation) {
            "preview" -> context.getString(R.string.mw_preview)
            "project.save", "workspace.sync" -> context.getString(R.string.mw_saving)
            null, "status", "list" -> if (app.live) context.getString(R.string.mw_screen)
                else app.ai?.scene?.let { context.getString(R.string.mw_scene, it.layers.size, it.fps) }
                    ?: context.getString(R.string.mw_ready)
            else -> context.getString(R.string.mw_busy)
        }
        return WidgetState(session.startedAt, R.string.mw_on, detail, 0xff65ddbb.toInt())
    }

    // Reuse the notification monitor. The launcher runs the clock, so idle time
    // never causes binder updates or an additional service.
    fun refresh(base: Context, force: Boolean = false) {
        if (!force && present == false) return
        runCatching {
            val context = base.inAppLanguage()
            val state = state(context)
            if (!force && state == last) return
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, McpWidget::class.java))
            if (ids.isEmpty()) return disabled()
            present = true
            if (Build.VERSION.SDK_INT >= 31) {
                val sizes = listOf(SizeF(110f, 118f), SizeF(110f, 142f), SizeF(230f, 118f), SizeF(230f, 142f))
                manager.updateAppWidget(ids, RemoteViews(sizes.associateWith { views(context, state, it.width, it.height) }))
            } else for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                manager.updateAppWidget(id, views(context, state,
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250).toFloat(),
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 118).toFloat()))
            }
            last = state
        }.onFailure { android.util.Log.w("McpWidget", "Widget unavailable", it) }
    }

    private fun views(ctx: Context, state: WidgetState, width: Float, height: Float): RemoteViews {
        val wide = width >= 230f
        val active = state.since > 0
        val largeFont = ctx.resources.configuration.fontScale > 1.18f
        val details = height >= 142f && !largeFont
        fun open(action: String) = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java)
            .setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS)
        val editor = open(Intent.ACTION_MAIN)
        val settings = open(OPEN_MCP_SETTINGS)
        val check = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, McpWidget::class.java).setAction(CHECK), FLAGS)
        val stop = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, McpWidget::class.java).setAction(END)
            .setData(android.net.Uri.parse("absentmotion:/" + state.since)), FLAGS)
        return RemoteViews(ctx.packageName, R.layout.mcp_widget).apply {
            fun show(id: Int, visible: Boolean) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
            show(R.id.mw_name, wide)
            show(R.id.mw_art, wide)
            show(R.id.mw_secondary, wide)
            show(R.id.mw_detail, details)
            show(R.id.mw_clock, wide && active && !largeFont)
            setChronometer(R.id.mw_clock, state.since, null, active && wide && !largeFont)
            setTextColor(R.id.mw_dot, state.tint)
            setTextViewText(R.id.mw_state, ctx.getString(state.title))
            setTextViewTextSize(R.id.mw_state, TypedValue.COMPLEX_UNIT_SP, if (wide) 19f else 13f)
            setTextViewText(R.id.mw_detail, state.detail)
            setContentDescription(R.id.mw_info, ctx.getString(state.title) + ". " + state.detail)
            val primary = when {
                !wide && active -> R.string.mw_end_short
                !wide && largeFont -> R.string.mw_short
                active -> R.string.mw_manage
                else -> R.string.mw_setup
            }
            setTextViewText(R.id.mw_primary, ctx.getString(primary))
            setTextViewText(R.id.mw_secondary, ctx.getString(if (active) R.string.mw_end else R.string.mw_editor))
            setTextColor(R.id.mw_secondary, if (active) 0xffffaaac.toInt() else 0xfff2f3f5.toInt())
            setOnClickPendingIntent(R.id.mw_open, editor)
            setOnClickPendingIntent(R.id.mw_info, settings)
            setOnClickPendingIntent(R.id.mw_refresh, check)
            setOnClickPendingIntent(R.id.mw_primary, if (!wide && active) stop else settings)
            setOnClickPendingIntent(R.id.mw_secondary, if (active) stop else editor)
        }
    }
}
