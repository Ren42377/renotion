package app.absentmotion.ui.home

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.absentmotion.media.pictureSample

internal fun decodeCommunityThumb(bytes: ByteArray?, limit: Int = 512): ImageBitmap? {
    if (bytes == null || bytes.isEmpty()) return null
    return try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sampled = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = pictureSample(maxOf(bounds.outWidth, bounds.outHeight), limit)
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampled)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}
