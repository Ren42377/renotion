package app.absentmotion.mcp

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.WindowManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.roundToInt

// Only the app's focused activity receives gestures. No global screen capture or input service.
internal class Screen(private val commands: Commands) {
    private val app get() = commands.app.ui
    private val decor get() = app.window.decorView
    private class Shot(val id: String, val page: String, val width: Int, val height: Int, val w: Int, val h: Int)
    private var last: Shot? = null

    private fun focused() {
        commands.foreground()
        check(app.hasWindowFocus() && decor.isAttachedToWindow && decor.width > 0 && decor.height > 0) {
            "Focus the main AbsentMotion window. Finish system dialogs manually."
        }
        check(app.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0)
    }

    fun clear() { last = null }

    suspend fun capture(): JSONObject {
        focused()
        val width = decor.width
        val height = decor.height
        val ratio = minOf(1f, 1280f / maxOf(width, height))
        val w = (width * ratio).roundToInt().coerceAtLeast(1)
        val h = (height * ratio).roundToInt().coerceAtLeast(1)
        val shot = Shot(UUID.randomUUID().toString(), app.mcpScreen, width, height, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val copied = CompletableDeferred<Int>()
        PixelCopy.request(app.window, bitmap, { copied.complete(it) }, Handler(Looper.getMainLooper()))
        check(withTimeout(5000) { copied.await() } == PixelCopy.SUCCESS) { "Window not ready" }
        val png = try {
            disk {
                val out = ByteArrayOutputStream()
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        } finally { bitmap.recycle() }
        focused()
        check(app.mcpScreen == shot.page && decor.width == width && decor.height == height) { "Screen changed" }
        last = shot
        return json("png" to png, "width" to w, "height" to h, "screenId" to shot.id, "page" to shot.page)
    }

    suspend fun gesture(a: JSONObject) {
        focused()
        val shot = checkNotNull(last) { "Call ren_screen first" }
        require(shot.id == a.getString("screenId") && app.mcpScreen == shot.page &&
            shot.width == decor.width && shot.height == decor.height) { "Refresh ren_screen" }
        fun x(key: String) = a.number(key, 0f..(shot.w - 1f)) * shot.width / shot.w
        fun y(key: String) = a.number(key, 0f..(shot.h - 1f)) * shot.height / shot.h
        val x0 = x("x")
        val y0 = y("y")
        val x1 = if (a.has("toX")) x("toX") else x0
        val y1 = if (a.has("toY")) y("toY") else y0
        val duration = if (a.has("durationMs")) a.int("durationMs", 16..5000) else if (x0 == x1 && y0 == y1) 64 else 360
        val down = SystemClock.uptimeMillis()
        fun dispatch(action: Int, t: Float): Boolean {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x0 + (x1-x0)*t, y0 + (y1-y0)*t, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            return try { app.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        clear()
        check(dispatch(MotionEvent.ACTION_DOWN, 0f)) { "No target at these coordinates" }
        try {
            do {
                delay(16)
                focused()
                check(shot.width == decor.width && shot.height == decor.height)
                val t = (SystemClock.uptimeMillis() - down).toFloat() / duration
                if (t >= 1f) break
                if (x0 != x1 || y0 != y1) dispatch(MotionEvent.ACTION_MOVE, t)
            } while (true)
            dispatch(MotionEvent.ACTION_UP, 1f)
        } catch (e: Exception) {
            dispatch(MotionEvent.ACTION_CANCEL, 0f)
            throw e
        }
    }
}

internal fun Commands.screenActions() {
    action("screen", "Capture the focused app window via ren_screen. Use ren_preview for canvas content.") { screen.capture() }
    action("ui.gesture", "One tap, hold or drag on the focused AbsentMotion window. screenId, x, y in ren_screen pixels. Optional toX, toY, durationMs. Refresh after each gesture.") { screen.gesture(it) }
    action("ui.back", "Navigate back within the foreground activity") {
        foreground()
        require(app.ui.hasWindowFocus() && app.ui.onBackPressedDispatcher.hasEnabledCallbacks())
        app.ui.onBackPressedDispatcher.onBackPressed()
    }
}
