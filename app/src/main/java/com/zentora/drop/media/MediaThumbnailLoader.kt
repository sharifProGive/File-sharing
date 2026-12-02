package com.zentora.drop.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaThumbnailLoader(private val context: Context) {

    private val cache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun loadAppIcon(packageName: String, sizePx: Int = 128): Bitmap? {
        val cacheKey = "app:$packageName"
        cache.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bitmap = runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                if (drawable is BitmapDrawable && drawable.bitmap != null) {
                    Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
                } else {
                    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                    bmp
                }
            }.getOrNull()
            if (bitmap != null) cache.put(cacheKey, bitmap)
            bitmap
        }
    }

    suspend fun loadPhotoThumbnail(uriString: String, sizePx: Int = 280): Bitmap? {
        val cacheKey = "img:$uriString"
        cache.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
            val bitmap = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
                    runCatching {
                        context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
                    }.getOrNull()
                } else {
                    null
                } ?: decodeDownsampledBitmap(uri, sizePx)
            }.getOrNull()
            if (bitmap != null) cache.put(cacheKey, bitmap)
            bitmap
        }
    }

    suspend fun loadVideoThumbnail(uriString: String, widthPx: Int = 320, heightPx: Int = 180): Bitmap? {
        val cacheKey = "vid:$uriString"
        cache.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
            val bitmap = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
                    runCatching {
                        context.contentResolver.loadThumbnail(uri, Size(widthPx, heightPx), null)
                    }.getOrNull()
                } else {
                    null
                } ?: extractVideoFrame(uri, widthPx, heightPx)
            }.getOrNull()
            if (bitmap != null) cache.put(cacheKey, bitmap)
            bitmap
        }
    }

    private fun decodeDownsampledBitmap(uri: Uri, targetPx: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null
        var sample = 1
        while (rawW / (sample * 2) >= targetPx && rawH / (sample * 2) >= targetPx) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        }
    }

    private fun extractVideoFrame(uri: Uri, widthPx: Int, heightPx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, widthPx, heightPx)
            } else {
                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            frame
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    companion object {
        private const val MAX_CACHE_KB = 16 * 1024 // 16 MB bitmap cache
    }
}
