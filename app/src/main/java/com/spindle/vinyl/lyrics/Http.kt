package com.spindle.vinyl.lyrics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** The server answered with a status we don't treat as "not found". */
internal class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 *  Minimal GET / form POST over [HttpURLConnection]: 5 s connect / 8 s read timeouts, 1 MB response cap,
 *  transparent gzip (the platform adds Accept-Encoding and unzips), no retries.
 *
 *  The blocking call runs detached, in [calls]: when the calling coroutine is cancelled the
 *  connection is torn down and the caller returns at once, without waiting for a call that may be
 *  stuck where closing the socket can't reach it (a DNS lookup). That call ends on its own later.
 */
internal object Http {
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val MAX_BYTES = 1 shl 20

    private val calls = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /** The body of a 2xx response; null for 404; [HttpStatusException] for anything else. */
    suspend fun get(url: String, headers: Map<String, String>): String? = call(url, headers, null)

    /** POSTs [form] (already URL-encoded) as application/x-www-form-urlencoded; answers like [get]. */
    suspend fun post(url: String, form: String, headers: Map<String, String>): String? =
        call(url, mapOf("Content-Type" to "application/x-www-form-urlencoded;charset=UTF-8") + headers, form.toByteArray(Charsets.UTF_8))

    private suspend fun call(url: String, headers: Map<String, String>, body: ByteArray?): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        val call = calls.async {
            try {
                request(conn, headers, body)
            } finally {
                conn.disconnect()
            }
        }
        try {
            return call.await()
        } catch (e: CancellationException) {
            call.cancel()
            //Off the caller's thread: closing a TLS socket may write
            calls.launch { conn.disconnect() }
            throw e
        }
    }

    private fun request(conn: HttpURLConnection, headers: Map<String, String>, body: ByteArray?): String? {
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.instanceFollowRedirects = true
        conn.useCaches = false
        conn.setRequestProperty("Accept", "application/json")
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        if (body != null) {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
        }
        val code = conn.responseCode
        return when {
            code == HttpURLConnection.HTTP_NOT_FOUND -> null
            code !in 200..299 -> throw HttpStatusException(code)
            else -> {
                if (conn.contentLengthLong > MAX_BYTES) throw IOException("Response too large")
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_BYTES) throw IOException("Response too large")
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** The failure looks like no connectivity rather than a server problem. */
    fun isOffline(e: Throwable): Boolean = when (e) {
        is UnknownHostException, is ConnectException, is NoRouteToHostException -> true
        is SocketTimeoutException -> e.message?.contains("connect", ignoreCase = true) == true
        is SSLException -> false
        is InterruptedIOException -> false
        else -> e.cause?.let(::isOffline) ?: false
    }
}
