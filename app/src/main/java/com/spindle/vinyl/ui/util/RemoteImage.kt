package com.spindle.vinyl.ui.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 *  Small cover images for lists (the player's queue, saved playlists): http(s), content: or
 *  android.resource: URIs, decoded down to [THUMB_EDGE] px and kept in a small memory cache.
 *  The URIs come from other apps and are not trusted: anything else (file:, …) is refused, a
 *  failed one is retried only after [RETRY_MS].
 */
object RemoteImages {
    private const val THUMB_EDGE = 192
    private const val MAX_BYTES = 4 shl 20
    private val cache = object : LruCache<String, Bitmap>(8 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private const val RETRY_MS = 5 * 60_000L
    private val failed = HashMap<String, Long>()
    private val loads = Semaphore(4)

    fun cached(uri: String): Bitmap? = cache.get(uri)

    suspend fun load(context: Context, uri: String): Bitmap? {
        cache.get(uri)?.let { return it }
        synchronized(failed) { failed[uri]?.let { if (SystemClock.elapsedRealtime() - it < RETRY_MS) return null } }
        val bitmap = loads.withPermit {
            withContext(Dispatchers.IO) {
                try {
                    decode(context, Uri.parse(uri))
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }
            }
        }
        if (bitmap == null) synchronized(failed) { failed[uri] = SystemClock.elapsedRealtime() } else cache.put(uri, bitmap)
        return bitmap
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        val src = when (uri.scheme?.lowercase()) {
            "http", "https" -> ImageDecoder.createSource(ByteBuffer.wrap(download(uri) ?: return null))
            "content", "android.resource" -> ImageDecoder.createSource(context.contentResolver, uri)
            else -> return null
        }
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val f = THUMB_EDGE.toFloat() / max(max(info.size.width, info.size.height), 1)
            if (f < 1f) decoder.setTargetSize((info.size.width * f).roundToInt().coerceAtLeast(1), (info.size.height * f).roundToInt().coerceAtLeast(1))
        }
    }

    private fun download(uri: Uri): ByteArray? {
        val conn = URL(uri.toString()).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5_000
            conn.readTimeout = 8_000
            conn.instanceFollowRedirects = true
            if (conn.responseCode !in 200..299 || conn.contentLengthLong > MAX_BYTES) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) return null
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}

/** [uri]'s image once loaded (null meanwhile, or when it can't be). */
@Composable
fun rememberRemoteImage(uri: String?): Bitmap? {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf(uri?.let(RemoteImages::cached)) }
    LaunchedEffect(uri) {
        if (uri != null && bitmap == null) bitmap = RemoteImages.load(context.applicationContext, uri)
    }
    return bitmap
}
