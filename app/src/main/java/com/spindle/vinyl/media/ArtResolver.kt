package com.spindle.vinyl.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.palette.graphics.Palette
import com.spindle.vinyl.core.ArtPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 *  Turns whatever a player offers as artwork into our own downscaled, immutable bitmap plus its
 *  palette. Thread-safe; all heavy work happens on [Dispatchers.IO].
 *
 *  Two caches keep this cheap when players re-send the same image:
 *  - [arts]: art key → resolved art (small, byte-bounded LRU). The art key is a fingerprint of the
 *    final bitmap (size + sampled pixels), so it changes exactly when the image changes, and the
 *    same image always comes back as the same [Bitmap] object.
 *  - [sources]: source signature → art key ("" = this source failed for good: an HTTP error, data
 *    that doesn't decode, no permission). A source signature is a fingerprint of an incoming
 *    bitmap, or a URI scoped to the track, so a re-sent bitmap or URI is recognised without
 *    decoding or downloading it again.
 *  A URI that failed for a passing reason (network error, timeout, low memory) is only skipped for
 *  [TRANSIENT_RETRY_MS], see [failedAt].
 */
internal class ArtResolver(private val context: Context) {

    class Art(val key: String, val bitmap: Bitmap, val palette: ArtPalette?)

    enum class Source { METADATA, ICON }

    class Result(val art: Art, val source: Source)

    /**
     *  @param trackKey scopes URI lookups: some players reuse one fixed URI for "current cover".
     *  @param icon fetches the notification large icon lazily, so it is as fresh as possible by
     *  the time the metadata sources have been tried.
     */
    class Request(
        val trackKey: String,
        val bitmaps: List<Bitmap>,
        val uris: List<Uri>,
        val icon: suspend () -> Icon?,
    )

    private val arts = object : LruCache<String, Art>(ART_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Art) = value.bitmap.allocationByteCount
    }
    private val sources = LruCache<String, String>(64)

    /** Source signature → elapsedRealtime of its last transient failure. */
    private val failedAt = LruCache<String, Long>(16)

    /**
     *  Lets go of the resolved art (up to [ART_CACHE_BYTES]) while the app is out of sight. The art
     *  on screen stays: the player state still holds its bitmap. [sources] keeps the art keys, so a
     *  re-sent image is decoded again under the same key and reads as unchanged.
     */
    fun trimMemory() {
        arts.evictAll()
    }

    /** Null when no source yields an image. */
    suspend fun resolve(req: Request): Result? {
        withContext(Dispatchers.IO) { fromMetadata(req) }?.let { return Result(it, Source.METADATA) }
        val icon = req.icon() ?: return null
        return withContext(Dispatchers.IO) { fromIcon(icon) }?.let { Result(it, Source.ICON) }
    }

    private suspend fun fromMetadata(req: Request): Art? {
        for (b in req.bitmaps) {
            coroutineContext.ensureActive()
            fromBitmap("bmp", b)?.let { return it }
        }
        // Scope by song: the key is "pkg|title|artist" (no duration), so two songs of one title by
        // different artists don't share a reused "current cover" URI's art
        val scope = req.trackKey
        for (u in req.uris) {
            coroutineContext.ensureActive()
            fromUri(u, scope)?.let { return it }
        }
        return null
    }

    private fun fromBitmap(kind: String, b: Bitmap): Art? = guard {
        if (b.isRecycled || b.width <= 0 || b.height <= 0) return@guard null
        // Hardware bitmaps can't be sampled; they simply skip the source cache
        val sig = if (b.config != Bitmap.Config.HARDWARE) "$kind:${fingerprint(b)}" else null
        sig?.let { sources.get(it) }?.let { arts.get(it) }?.let { return@guard it }
        ownCopy(b)?.let { remember(it, sig) }
    }

    private suspend fun fromUri(uri: Uri, scope: String): Art? {
        val sig = "uri:$uri|$scope"
        sources.get(sig)?.let { key -> if (key.isEmpty()) return null else arts.get(key)?.let { return it } }
        failedAt.get(sig)?.let { if (SystemClock.elapsedRealtime() - it < TRANSIENT_RETRY_MS) return null }
        val bitmap = try {
            decodeUri(uri)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // A cancelled download fails with an IOException too; that says nothing about the source
            coroutineContext.ensureActive()
            if (e is IOException && e !is ImageDecoder.DecodeException) failedAt.put(sig, SystemClock.elapsedRealtime())
            else sources.put(sig, "")
            return null
        } catch (_: OutOfMemoryError) {
            failedAt.put(sig, SystemClock.elapsedRealtime())
            return null
        }
        if (bitmap == null) {
            sources.put(sig, "")
            return null
        }
        failedAt.remove(sig)
        // Keep a finished download even if this job was cancelled meanwhile: the next one finds it
        val art = guard { remember(bitmap, sig) }
        coroutineContext.ensureActive()
        return art
    }

    private fun fromIcon(icon: Icon): Art? = guard {
        val d = icon.loadDrawable(context) ?: return@guard null
        if (d is BitmapDrawable) return@guard d.bitmap?.let { fromBitmap("icon", it) }
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: FALLBACK_DRAW_SIZE
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: FALLBACK_DRAW_SIZE
        val f = scaleFor(w, h)
        val out = createBitmap((w * f).roundToInt().coerceAtLeast(1), (h * f).roundToInt().coerceAtLeast(1))
        d.setBounds(0, 0, out.width, out.height)
        d.draw(Canvas(out))
        remember(out, null)
    }

    /** Registers a freshly made bitmap; returns the cached twin if the same image is already known. */
    private fun remember(own: Bitmap, sig: String?): Art {
        val key = fingerprint(own)
        sig?.let { sources.put(it, key) }
        arts.get(key)?.let { return it }
        return Art(key, own, paletteOf(own)).also { arts.put(key, it) }
    }

    /**
     *  Null for an HTTP error, an oversized download or an unsupported scheme; throws on I/O or decode errors.
     *
     *  The URI comes from another app's metadata, so it is not trusted. file: is refused: scoped
     *  storage leaves us no access to other apps' files, so the only files such a URI could open
     *  are our own. Hosts are not filtered: players of a home media server, or with a local proxy,
     *  legitimately hand out LAN and loopback addresses, and an app that can reach the network
     *  could ask those hosts itself; all we do with the answer is try to decode it as an image.
     */
    private suspend fun decodeUri(uri: Uri): Bitmap? = when (uri.scheme?.lowercase()) {
        "http", "https" -> download(uri)?.let { decode(ImageDecoder.createSource(ByteBuffer.wrap(it))) }
        "content", "android.resource" -> decode(ImageDecoder.createSource(context.contentResolver, uri))
        else -> null
    }

    /** Decodes straight to the target size (no full-size intermediate) into a software bitmap. */
    private fun decode(src: ImageDecoder.Source): Bitmap =
        ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val f = scaleFor(info.size.width, info.size.height)
            if (f < 1f) {
                decoder.setTargetSize(
                    (info.size.width * f).roundToInt().coerceAtLeast(1),
                    (info.size.height * f).roundToInt().coerceAtLeast(1),
                )
            }
        }

    /**
     *  The body of an http(s) URI; null for a non-2xx response or a body over [MAX_DOWNLOAD_BYTES].
     *  Blocking, but cancelling the caller disconnects, which makes the pending read fail at once.
     */
    private suspend fun download(uri: Uri): ByteArray? = coroutineScope {
        val conn = URL(uri.toString()).openConnection() as HttpURLConnection
        val disconnect = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                conn.disconnect()
            }
        }
        try {
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            if (conn.responseCode !in 200..299 || conn.contentLengthLong > MAX_DOWNLOAD_BYTES) return@coroutineScope null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_DOWNLOAD_BYTES) return@coroutineScope null
                }
                out.toByteArray()
            }
        } finally {
            disconnect.cancel()
        }
    }

    /**
     *  Our own immutable copy, downscaled to [MAX_EDGE]. Never keep the player's bitmap itself:
     *  it may be recycled, mutated or be a hardware bitmap that can't be sampled.
     */
    private fun ownCopy(src: Bitmap): Bitmap? {
        val soft = when (src.config) {
            Bitmap.Config.ARGB_8888, Bitmap.Config.RGB_565 -> src
            else -> src.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        }
        val f = scaleFor(soft.width, soft.height)
        return if (f < 1f) {
            Bitmap.createScaledBitmap(
                soft,
                (soft.width * f).roundToInt().coerceAtLeast(1),
                (soft.height * f).roundToInt().coerceAtLeast(1),
                true,
            )
        } else if (soft !== src) {
            soft
        } else {
            soft.copy(soft.config ?: Bitmap.Config.ARGB_8888, false)
        }
    }

    private fun paletteOf(b: Bitmap): ArtPalette? = try {
        val p = Palette.from(b).generate()
        val dominant = p.getDominantColor(DEFAULT_COLOR)
        val vibrant = (p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.darkVibrantSwatch)?.rgb ?: dominant
        val muted = (p.mutedSwatch ?: p.darkMutedSwatch ?: p.lightMutedSwatch)?.rgb ?: dominant
        val darkMuted = (p.darkMutedSwatch ?: p.darkVibrantSwatch)?.rgb ?: ColorUtils.blendARGB(muted, Color.BLACK, 0.5f)
        val lightVibrant = (p.lightVibrantSwatch ?: p.lightMutedSwatch)?.rgb ?: ColorUtils.blendARGB(vibrant, Color.WHITE, 0.5f)
        val onDominant =
            if (ColorUtils.calculateContrast(Color.WHITE, dominant) >= ColorUtils.calculateContrast(Color.BLACK, dominant)) Color.WHITE
            else Color.BLACK
        ArtPalette(dominant, vibrant, muted, darkMuted, lightVibrant, onDominant)
    } catch (_: Exception) {
        null
    }

    /** Size plus a 16×16 grid of sampled pixels: cheap, and distinct for any two real covers. */
    private fun fingerprint(b: Bitmap): String {
        val w = b.width
        val h = b.height
        var hash = -0x340d631b7bdddcdbL // FNV-1a offset basis
        for (gy in 0 until GRID) {
            val y = gy * (h - 1) / (GRID - 1)
            for (gx in 0 until GRID) {
                hash = (hash xor b.getPixel(gx * (w - 1) / (GRID - 1), y).toLong()) * 0x100000001b3L
            }
        }
        return "${w}x$h-${java.lang.Long.toHexString(hash)}"
    }

    private fun scaleFor(w: Int, h: Int): Float = MAX_EDGE.toFloat() / max(max(w, h), 1)

    /** Art is best-effort: any failure (permissions, bad data, recycled bitmap, OOM) just means "no art". */
    private inline fun <T> guard(block: () -> T?): T? = try {
        block()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private companion object {
        const val MAX_EDGE = 1024
        const val GRID = 16
        const val FALLBACK_DRAW_SIZE = 512
        const val ART_CACHE_BYTES = 16 * 1024 * 1024
        const val MAX_DOWNLOAD_BYTES = 10 * 1024 * 1024
        const val CONNECT_TIMEOUT_MS = 4_000
        const val READ_TIMEOUT_MS = 6_000
        const val TRANSIENT_RETRY_MS = 30_000L
        const val DEFAULT_COLOR = 0xFF424242.toInt()
    }
}
