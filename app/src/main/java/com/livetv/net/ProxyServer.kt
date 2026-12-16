package com.livetv.net

import android.content.Context
import android.util.Log

import com.livetv.player.HlsDvr

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.HashMap
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 极简本地 HTTP 服务：给播放器提供带请求头的透传代理，以及 DVR 时移的播放列表/切片。
 * 只监听 127.0.0.1，随机端口，随进程存活。
 */
class ProxyServer private constructor() {

    private val pool: ExecutorService = Executors.newCachedThreadPool()
    private val dvrs = ConcurrentHashMap<String, HlsDvr>()

    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    private var port = 0

    fun port(): Int {
        return port
    }

    private fun start() {
        try {
            val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            socket.reuseAddress = true
            serverSocket = socket
            port = socket.localPort
            running = true
            val thread = Thread({ acceptLoop() }, "livetv-proxy")
            thread.isDaemon = true
            thread.start()
            Log.i(TAG, "proxy started on $port")
        } catch (e: IOException) {
            Log.e(TAG, "proxy start failed", e)
            running = false
        }
    }

    fun registerDvr(dvr: HlsDvr): String {
        val token = UUID.randomUUID().toString().replace("-", "")
        dvr.token = token
        dvrs[token] = dvr
        return "http://127.0.0.1:$port/d/$token/index.m3u8"
    }

    fun unregisterDvr(token: String?) {
        if (token != null) dvrs.remove(token)
    }

    private fun acceptLoop() {
        while (running) {
            try {
                val socket = serverSocket?.accept() ?: break
                socket.soTimeout = 15000
                pool.execute(RequestHandler(socket))
            } catch (e: IOException) {
                if (running) Log.w(TAG, "accept failed", e)
            }
        }
    }

    private inner class RequestHandler(private val socket: Socket) : Runnable {

        override fun run() {
            try {
                val raw = BufferedInputStream(socket.getInputStream())
                val requestLine = readLine(raw) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val target = parts[1]
                val requestHeaders = HashMap<String, String>()
                while (true) {
                    val line = readLine(raw) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        requestHeaders[line.substring(0, colon).trim().lowercase(Locale.US)] = line.substring(colon + 1).trim()
                    }
                }
                var path = target
                var query = ""
                val q = target.indexOf('?')
                if (q >= 0) {
                    path = target.substring(0, q)
                    query = target.substring(q + 1)
                }
                if (path.startsWith("/d/")) {
                    serveDvr(socket, method, path.substring(3), query, requestHeaders)
                } else {
                    sendError(socket, 404, "Not Found")
                }
            } catch (e: Exception) {
                Log.w(TAG, "request failed: ${e.message}")
            } finally {
                close(socket)
            }
        }
    }

    @Throws(IOException::class)
    private fun serveDvr(
        socket: Socket,
        method: String,
        path: String,
        query: String,
        requestHeaders: Map<String, String>
    ) {
        var token = path
        var action = ""
        val slash = path.indexOf('/')
        if (slash >= 0) {
            token = path.substring(0, slash)
            action = path.substring(slash + 1)
        }
        val dvr = dvrs[token]
        if (dvr == null) {
            sendError(socket, 404, "No dvr session")
            return
        }
        if (action.startsWith("index.m3u8")) {
            val body = dvr.playlist().toByteArray(Charsets.UTF_8)
            sendBytes(socket, 200, "application/vnd.apple.mpegurl", body, method)
        } else if (action.startsWith("seg/")) {
            val seq: Long
            try {
                seq = action.substring(4).toLong()
            } catch (_: Exception) {
                sendError(socket, 400, "Bad segment")
                return
            }
            val file = dvr.segmentFile(seq)
            if (file == null || !file.exists()) {
                sendError(socket, 404, "Segment not ready")
                return
            }
            sendFile(socket, file, method)
        } else if (action.startsWith("raw")) {
            val url = param(query, "u")
            if (url == null) {
                sendError(socket, 400, "Missing url")
                return
            }
            // 仅允许 http/https，避免把本地代理当作 file/任意协议的 SSRF 跳板
            val lower = url.lowercase(Locale.US)
            if (!(lower.startsWith("http://") || lower.startsWith("https://"))) {
                sendError(socket, 400, "Unsupported url scheme")
                return
            }
            var connection: HttpURLConnection? = null
            try {
                connection = URL(url).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", if (dvr.ua.isEmpty()) Http.DEFAULT_UA else dvr.ua)
                connection.setRequestProperty("Accept-Encoding", "identity")
                for ((key, value) in dvr.headers) {
                    connection.setRequestProperty(key, value)
                }
                val range = requestHeaders["range"]
                if (range != null) connection.setRequestProperty("Range", range)
                val code = connection.responseCode
                val input: InputStream? = if (code >= 400) connection.errorStream else connection.inputStream
                val body = ByteArrayOutputStream()
                if (input != null) {
                    copy(input, body)
                    input.close()
                }
                sendBytes(socket, if (code >= 400) code else 200, connection.contentType, body.toByteArray(), method)
            } finally {
                connection?.disconnect()
            }
        } else {
            sendError(socket, 404, "Not Found")
        }
    }

    private fun param(query: String?, name: String): String? {
        if (query.isNullOrEmpty()) return null
        for (pair in query.split("&")) {
            val eq = pair.indexOf('=')
            if (eq < 0) continue
            if (name == pair.substring(0, eq)) {
                try {
                    return URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                } catch (_: Exception) {
                    return null
                }
            }
        }
        return null
    }

    @Throws(IOException::class)
    private fun sendFile(socket: Socket, file: File, method: String) {
        val length = file.length()
        val out: OutputStream = BufferedOutputStream(socket.getOutputStream())
        val head = "HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: $length" +
            "\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        if (!"HEAD".equals(method, ignoreCase = true)) {
            val input = FileInputStream(file)
            try {
                copy(input, out)
            } finally {
                input.close()
            }
        }
        out.flush()
    }

    @Throws(IOException::class)
    private fun sendBytes(socket: Socket, code: Int, type: String?, body: ByteArray, method: String) {
        val out: OutputStream = BufferedOutputStream(socket.getOutputStream())
        val head = StringBuilder()
        head.append("HTTP/1.1 ").append(code).append(" OK\r\n")
        head.append("Content-Type: ").append(sanitizeHeader(type ?: "application/octet-stream")).append("\r\n")
        head.append("Content-Length: ").append(body.size).append("\r\n")
        // 不再对浏览器开放 CORS 通配，避免本机页面/DNS rebinding 跨域读取代理内容
        head.append("Connection: close\r\n\r\n")
        out.write(head.toString().toByteArray(Charsets.UTF_8))
        if (!"HEAD".equals(method, ignoreCase = true)) out.write(body)
        out.flush()
    }

    @Throws(IOException::class)
    private fun sendError(socket: Socket, code: Int, message: String) {
        sendBytes(socket, code, "text/plain; charset=utf-8", message.toByteArray(Charsets.UTF_8), "GET")
    }

    companion object {

        private const val TAG = "LiveTVProxy"

        private var instance: ProxyServer? = null

        /** 去掉 CR/LF，阻止上游 Content-Type 等响应头注入。 */
        private fun sanitizeHeader(value: String?): String {
            if (value == null) return ""
            return value.replace("\r", "").replace("\n", "")
        }

        @Throws(IOException::class)
        private fun readLine(input: InputStream): String? {
            val buffer = ByteArrayOutputStream()
            var b: Int
            while (true) {
                b = input.read()
                if (b == -1) break
                if (b == '\n'.code) break
                if (b != '\r'.code) buffer.write(b)
                if (buffer.size() > 8192) break
            }
            if (b == -1 && buffer.size() == 0) return null
            return buffer.toString("UTF-8")
        }

        @Throws(IOException::class)
        private fun copy(input: InputStream, output: OutputStream) {
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val length = input.read(buffer)
                if (length == -1) break
                output.write(buffer, 0, length)
            }
        }

        private fun close(socket: Socket) {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }

        @JvmStatic
        @Synchronized
        fun get(context: Context): ProxyServer {
            if (instance == null) {
                val server = ProxyServer()
                server.start()
                instance = server
            }
            return instance!!
        }
    }
}
