package app.renotion.mcp

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.renotion.MainActivity
import app.renotion.R
import app.renotion.i18n.inAppLanguage
import app.absentmotion.mcp.McpWidget as InstalledMcpWidget
import java.text.DateFormat
import java.util.Date

private const val CHECK = "app.renotion.mcp.widget.CHECK"
private const val END = "app.renotion.mcp.widget.END"
private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

open class McpWidget : AppWidgetProvider() {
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
    val night: Boolean = false,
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
            ?: return WidgetState(0L, R.string.mw_off, context.getString(R.string.mw_off_info), context.getColor(R.color.mw_muted))
        val amber = context.getColor(R.color.mw_waiting)
        if (!session.listening) return WidgetState(session.startedAt, R.string.mw_starting, context.getString(R.string.mw_preparing), amber)
        if (!session.paired) return WidgetState(session.startedAt, R.string.mw_pair, context.getString(R.string.mw_pair_info), amber)
        val app = session.app
        // Keep project names, pairing codes and command parameters off the home screen.
        val detail = context.getString(R.string.mw_scene,session.online.size,app.jobs)
        return WidgetState(session.startedAt, R.string.mw_on, detail, context.getColor(R.color.mw_live))
    }

    // Reuse the notification monitor. The launcher runs the clock, so idle time
    // never causes binder updates or an additional service.
    fun refresh(base: Context, force: Boolean = false) {
        if (!force && present == false) return
        runCatching {
            val localized = base.inAppLanguage()
            val config = Configuration(localized.resources.configuration)
            if (Build.VERSION.SDK_INT >= 31) {
                val mode = when (base.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("monoTheme", null)) {
                    "Dark" -> Configuration.UI_MODE_NIGHT_YES
                    "Renotion" -> Configuration.UI_MODE_NIGHT_NO
                    else -> config.uiMode and Configuration.UI_MODE_NIGHT_MASK
                }
                config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            }
            val context = localized.createConfigurationContext(config)
            val state = state(context).copy(night = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)
            if (!force && state == last) return
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, InstalledMcpWidget::class.java))
            if (ids.isEmpty()) return disabled()
            present = true
            if (Build.VERSION.SDK_INT >= 31) {
                val sizes = listOf(110f, 230f, 292f).flatMap { width ->
                    listOf(118f, 154f, 192f).map { height -> SizeF(width, height) }
                }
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
        val roomy = width >= 292f
        val details = wide && height >= (if (largeFont || !roomy) 192f else 154f)
        val compactLabel = !wide && height >= 154f
        val clock = wide && active && !largeFont && (roomy || height >= 154f)
        fun open(action: String) = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java)
            .setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS)
        val editor = open(Intent.ACTION_MAIN)
        val settings = open(OPEN_MCP_SETTINGS)
        val check = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, InstalledMcpWidget::class.java).setAction(CHECK), FLAGS)
        val stop = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, InstalledMcpWidget::class.java).setAction(END)
            .setData(android.net.Uri.parse("renotion:/" + state.since)), FLAGS)
        return RemoteViews(ctx.packageName, R.layout.mcp_widget).apply {
            fun show(id: Int, visible: Boolean) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
            val ink = ctx.getColor(R.color.mw_ink)
            val muted = ctx.getColor(R.color.mw_muted)
            val surface = ctx.getColor(R.color.mw_surface)
            if (Build.VERSION.SDK_INT >= 31) {
                fun background(id: Int, color: Int) = setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color))
                background(android.R.id.background, surface)
                background(R.id.mw_open, ctx.getColor(R.color.mw_chip))
                background(R.id.mw_status, surface)
                background(R.id.mw_primary, ink)
                background(R.id.mw_secondary, ctx.getColor(R.color.mw_chip))
                for (id in listOf(R.id.mw_open, R.id.mw_refresh)) {
                    setColorStateList(id, "setImageTintList", ColorStateList.valueOf(ink))
                }
            }
            setTextColor(R.id.mw_primary, surface)
            setTextColor(R.id.mw_state, ink)
            setTextColor(R.id.mw_compact, ink)
            for (id in listOf(R.id.mw_detail, R.id.mw_name, R.id.mw_clock)) setTextColor(id, muted)
            setTextColor(R.id.mw_status, state.tint)
            show(R.id.mw_status, !wide)
            show(R.id.mw_name, wide && !largeFont && (roomy || !active))
            setContentDescription(R.id.mw_open, ctx.getString(R.string.mw_open) + ". " + ctx.getString(state.title))
            show(R.id.mw_info, wide)
            show(R.id.mw_compact, compactLabel)
            setTextViewText(R.id.mw_compact, ctx.getString(state.title))
            setContentDescription(R.id.mw_compact, ctx.getString(state.title) + ". " + state.detail)
            show(R.id.mw_secondary, wide)
            show(R.id.mw_detail, details)
            show(R.id.mw_clock, clock)
            setChronometer(R.id.mw_clock, state.since, null, clock)
            setTextColor(R.id.mw_dot, state.tint)
            setTextViewText(R.id.mw_state, ctx.getString(state.title))
            setTextViewTextSize(R.id.mw_state, TypedValue.COMPLEX_UNIT_SP, if (largeFont || !roomy) 13f else 17f)
            setTextViewText(R.id.mw_detail, state.detail)
            setContentDescription(R.id.mw_info, ctx.getString(state.title) + ". " + state.detail)
            val primary = when {
                !wide && active -> R.string.mw_end_short
                largeFont || !roomy -> R.string.mw_short
                active -> R.string.mw_manage
                else -> R.string.mw_setup
            }
            setTextViewText(R.id.mw_primary, ctx.getString(primary))
            setContentDescription(R.id.mw_primary, ctx.getString(when {
                !wide && active -> R.string.mw_end
                active -> R.string.mw_manage
                else -> R.string.mw_setup
            }))
            setTextViewText(R.id.mw_secondary, ctx.getString(if (!active) R.string.mw_editor else if (largeFont || !roomy) R.string.mw_end_short else R.string.mw_end))
            setTextColor(R.id.mw_secondary, ctx.getColor(if (active) R.color.mw_danger else R.color.mw_ink))
            setOnClickPendingIntent(R.id.mw_open, editor)
            setOnClickPendingIntent(R.id.mw_info, settings)
            setOnClickPendingIntent(R.id.mw_compact, settings)
            setOnClickPendingIntent(R.id.mw_detail, settings)
            setOnClickPendingIntent(R.id.mw_refresh, check)
            setOnClickPendingIntent(R.id.mw_primary, if (!wide && active) stop else settings)
            setOnClickPendingIntent(R.id.mw_secondary, if (active) stop else editor)
        }
    }
}
