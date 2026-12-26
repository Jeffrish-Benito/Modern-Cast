package com.moderncast.common

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** A small GET/HEAD server for commands and media files. */
class HttpServer(port: Int, private val handler: (Request, OutputStream) -> Unit) {
    class Request(val method: String, val path: String, val query: Map<String, String>, val ip: String, val range: String?) {
        fun text(key: String, default: String = "") = query[key] ?: default
        fun num(key: String, default: Int = 0) = query[key]?.toIntOrNull() ?: default
    }

    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
    private val pool = Executors.newCachedThreadPool()
    private val open = Collections.synchronizedSet(HashSet<Socket>())
    val port: Int get() = server.localPort

    init {
        thread {
            while (!server.isClosed) {
                try {
                    val socket = server.accept()
                    open.add(socket)
                    pool.execute { serve(socket) }
                } catch (e: IOException) {
                } catch (e: java.util.concurrent.RejectedExecutionException) {
                }
            }
        }
    }

    fun close() {
        runCatching { server.close() }
        synchronized(open) { open.forEach { runCatching { it.close() } } }
        pool.shutdown()
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = 15000
            val input = BufferedInputStream(socket.getInputStream())
            val first = line(input)?.split(" ") ?: return
            if (first.size < 2) return
            var range: String? = null
            var count = 0
            while (true) {
                val header = line(input)
                if (header.isNullOrEmpty()) break
                if (++count > 100) return
                if (header.startsWith("Range:", ignoreCase = true)) range = header.substring(6).trim()
            }
            val target = first[1]
            val query = target.substringAfter('?', "").split('&').filter { '=' in it }.associate {
                it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
            }
            val out = socket.getOutputStream()
            handler(Request(first[0], target.substringBefore('?'), query, socket.inetAddress.hostAddress ?: "", range), out)
            out.flush()
        } catch (e: IOException) {
            // players close connections when they seek
        } catch (e: RuntimeException) {
            // a malformed request, or a file that is no longer readable
        } finally {
            open.remove(socket)
            runCatching { socket.close() }
        }
    }

    private fun line(input: InputStream): String? {
        val text = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1) return if (text.isEmpty()) null else text.toString()
            if (c == '\n'.code) return text.toString()
            if (c != '\r'.code) text.append(c.toChar())
            if (text.length > 8192) return null
        }
    }

    companion object {
        private fun head(out: OutputStream, status: String, type: String, length: Long, extra: String = "") {
            out.write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
                "Connection: close\r\n$extra\r\n").toByteArray(Charsets.US_ASCII))
        }

        fun reply(out: OutputStream, status: String, body: String) {
            val bytes = body.toByteArray()
            head(out, status, "text/plain; charset=utf-8", bytes.size.toLong())
            out.write(bytes)
        }

        fun file(request: Request, out: OutputStream, length: Long, type: String, open: (Long) -> InputStream) {
            var start = 0L
            var end = length - 1
            var partial = false
            val range = request.range
            if (range != null && range.startsWith("bytes=")) {
                val from = range.substring(6).substringBefore('-').toLongOrNull()
                val to = range.substringAfter('-').toLongOrNull()
                if (from != null) { start = from; if (to != null) end = minOf(end, to); partial = true }
                else if (to != null) { start = maxOf(0L, length - to); partial = true }
            }
            if (partial && (start > end || start < 0)) {
                head(out, "416 Range Not Satisfiable", type, 0, "Content-Range: bytes */$length\r\n")
                return
            }
            var left = end - start + 1
            val extra = "Accept-Ranges: bytes\r\n" + if (partial) "Content-Range: bytes $start-$end/$length\r\n" else ""
            head(out, if (partial) "206 Partial Content" else "200 OK", type, left, extra)
            if (request.method == "HEAD") return
            open(start).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (left > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    left -= n
                }
            }
        }
    }
}
