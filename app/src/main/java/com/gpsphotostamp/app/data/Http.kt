package com.gpsphotostamp.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * A small HTTPS client. Every answer has a size limit, redirects are only followed where the caller
 * allows it, and cancelling the coroutine closes the connection at once instead of waiting for a timeout.
 */
class Http(private val userAgent: String) {
    private val io = Dispatchers.IO.asExecutor()

    suspend fun get(url: String, maxBytes: Int, accept: String = "*/*"): ByteArray = request { holder ->
        val conn = open(url, accept, holder)
        conn.expectOk()
        conn.inputStream.use { it.readAtMost(maxBytes) }
    }

    /**
     * Saves a file and returns its SHA-256 sum. Fails when the size is not exactly [size].
     * [mayFollow] decides about the first address and about every redirect.
     */
    suspend fun download(
        url: String,
        target: File,
        size: Long,
        mayFollow: (String) -> Boolean,
        onProgress: (Int) -> Unit,
    ): String = request { holder ->
        val conn = follow(url, mayFollow, holder)
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        var percent = -1
        conn.inputStream.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    done += n
                    if (done > size) throw IOException("More data than announced")
                    digest.update(buffer, 0, n)
                    output.write(buffer, 0, n)
                    val now = (done * 100 / size).toInt()
                    if (now != percent) {
                        percent = now
                        onProgress(now)
                    }
                }
                output.fd.sync()
            }
        }
        if (done != size) throw IOException("Download incomplete")
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun follow(first: String, mayFollow: (String) -> Boolean, holder: Holder): HttpURLConnection {
        var url = first
        repeat(MAX_REDIRECTS) {
            if (!mayFollow(url)) throw IOException("Address not allowed")
            val conn = open(url, "application/octet-stream", holder)
            if (conn.responseCode !in 300..399) {
                conn.expectOk()
                return conn
            }
            val next = conn.getHeaderField("Location") ?: throw IOException("Redirect without address")
            conn.disconnect()
            url = URL(URL(url), next).toString()
        }
        throw IOException("Too many redirects")
    }

    private fun open(url: String, accept: String, holder: Holder): HttpURLConnection {
        require(url.startsWith("https://")) { "HTTPS only" }
        val conn = URL(url).openConnection() as HttpURLConnection
        holder.set(conn)
        conn.connectTimeout = CONNECT_MS
        conn.readTimeout = READ_MS
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("User-Agent", userAgent)
        conn.setRequestProperty("Accept", accept)
        return conn
    }

    private fun HttpURLConnection.expectOk() {
        val code = responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            errorStream?.close()
            throw HttpStatusException(code)
        }
    }

    /** Runs blocking network code so that cancelling the caller also ends a read that is stuck. */
    private suspend fun <T> request(block: (Holder) -> T): T = suspendCancellableCoroutine { cont ->
        val holder = Holder()
        cont.invokeOnCancellation { io.execute { holder.get()?.disconnect() } }
        io.execute {
            if (!cont.isActive) return@execute
            try {
                cont.resume(block(holder))
            } catch (e: Exception) {
                holder.get()?.disconnect()
                cont.resumeWithException(e as? IOException ?: IOException(e))
            }
        }
    }

    private fun InputStream.readAtMost(limit: Int): ByteArray {
        val out = ByteArrayOutputStream(16 * 1024)
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) throw IOException("Answer too large")
            out.write(buffer, 0, n)
        }
    }

    private class Holder : AtomicReference<HttpURLConnection>()

    private companion object {
        const val CONNECT_MS = 5_000
        const val READ_MS = 10_000
        const val MAX_REDIRECTS = 5
    }
}
