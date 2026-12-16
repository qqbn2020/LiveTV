package com.livetv.net

import com.livetv.model.Channel

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 局域网播放服务：电视端开启后，手机/电脑浏览器访问 http://电视IP:8899 即可看到频道列表并播放，
 * 也可把 http://电视IP:8899/playlist.m3u 作为直播源导入其他播放器。
 */
class LanServer private constructor() {

    private var server: ServerSocket? = null

    @Volatile
    private var running = false

    @Volatile
    private var channels: List<Channel> = ArrayList()

    @Volatile
    private var epgUrl = ""

    // 有界线程池，避免恶意并发连接把 cachedThreadPool 撑爆
    private val pool: ExecutorService = ThreadPoolExecutor(
        2, MAX_CONNECTIONS, 30, TimeUnit.SECONDS,
        ArrayBlockingQueue(MAX_CONNECTIONS * 2),
        ThreadPoolExecutor.AbortPolicy()
    )

    @Synchronized
    fun isRunning(): Boolean {
        return running
    }

    @Synchronized
    fun start(list: List<Channel>?) {
        update(list)
        if (running) return
        val socketServer: ServerSocket
        try {
            socketServer = ServerSocket(PORT, SERVER_BACKLOG)
            server = socketServer
            running = true
        } catch (_: IOException) {
            running = false
            return
        }
        Thread({
            while (running) {
                try {
                    val socket = socketServer.accept()
                    socket.soTimeout = 8000
                    try {
                        pool.execute { handle(socket) }
                    } catch (_: RuntimeException) {
                        // 并发已满，直接关闭该连接，不影响 accept 循环继续服务
                        try {
                            socket.close()
                        } catch (_: IOException) {
                        }
                    }
                } catch (_: IOException) {
                    break
                }
            }
        }, "lan-accept").start()
    }

    fun update(list: List<Channel>?) {
        channels = if (list == null) ArrayList() else ArrayList(list)
    }

    fun setEpgUrl(url: String?) {
        epgUrl = url?.trim() ?: ""
    }

    @Synchronized
    fun stop() {
        running = false
        val socketServer = server
        if (socketServer != null) {
            try {
                socketServer.close()
            } catch (_: IOException) {
            }
            server = null
        }
    }

    private fun handle(socket: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val request = reader.readLine() ?: return
            val parts = request.split(" ")
            var path = if (parts.size > 1) parts[1] else "/"
            // 仅允许 GET；只解析路径，丢弃 fragment
            val hash = path.indexOf('#')
            if (hash >= 0) path = path.substring(0, hash)
            if (path.startsWith("/playlist.m3u")) {
                send(socket, 200, "audio/x-mpegurl; charset=utf-8", m3u().toByteArray(Charsets.UTF_8))
                return
            }
            if (path.startsWith("/play")) {
                val index = indexOf(path)
                val channel = channelAt(index)
                if (channel == null || channel.url().isEmpty()) {
                    send(socket, 404, "text/plain; charset=utf-8", "频道不存在".toByteArray(Charsets.UTF_8))
                } else {
                    send(socket, 302, "text/plain; charset=utf-8", ByteArray(0), channel.url())
                }
                return
            }
            val html = page()
            send(socket, 200, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: IOException) {
            }
        }
    }

    /** 只解析 query 中名为 i 的参数，避免在整条路径里误匹配 'i='。 */
    private fun indexOf(path: String): Int {
        val q = path.indexOf('?')
        if (q < 0) return -1
        val query = path.substring(q + 1)
        for (pair in query.split("&")) {
            val eq = pair.indexOf('=')
            if (eq < 0) continue
            val key: String
            try {
                key = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
            } catch (_: Exception) {
                continue
            }
            if (key != "i") continue
            try {
                return URLDecoder.decode(pair.substring(eq + 1), "UTF-8").toInt()
            } catch (_: Exception) {
                return -1
            }
        }
        return -1
    }

    private fun channelAt(index: Int): Channel? {
        val list = channels
        if (index < 0 || index >= list.size) return null
        return list[index]
    }

    private fun m3u(): String {
        val sb = StringBuilder("#EXTM3U")
        if (epgUrl.isNotEmpty()) sb.append(" x-tvg-url=\"").append(escape(epgUrl)).append('"')
        sb.append('\n')
        for (channel in channels) {
            if (channel.url().isEmpty()) continue
            sb.append("#EXTINF:-1 tvg-name=\"").append(escape(if (channel.tvgName.isEmpty()) channel.name else channel.tvgName))
                .append("\" tvg-logo=\"").append(escape(channel.logo))
                .append("\" group-title=\"").append(escape(channel.group)).append("\",")
                .append(channel.name).append('\n').append(channel.url()).append('\n')
        }
        return sb.toString()
    }

    private fun page(): String {
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset=\"utf-8\">")
            .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            .append("<title>LiveTV 频道列表</title><style>")
            .append("body{margin:0;background:#101318;color:#e8ecf1;font:15px/1.6 -apple-system,'PingFang SC','Microsoft YaHei',sans-serif}")
            .append("header{padding:18px 16px;background:#171c24;position:sticky;top:0}")
            .append("h1{margin:0;font-size:19px}small{color:#8a94a3}")
            .append(".g{padding:14px 16px 4px;color:#6fa8ff;font-size:13px}")
            .append("a{display:flex;align-items:center;gap:12px;padding:12px 16px;color:#e8ecf1;text-decoration:none;border-bottom:1px solid #1d232c}")
            .append("a:active{background:#1b2230}.n{color:#6b7686;font-size:12px;width:34px}")
            .append(".t{flex:1}.tip{padding:16px;color:#8a94a3;font-size:12px}")
            .append("img{width:30px;height:30px;object-fit:contain}</style></head><body>")
            .append("<header><h1>LiveTV 频道列表</h1><small>共 ").append(channels.size)
            .append(" 个频道 · 点击即可播放</small></header>")
        var group: String? = null
        var index = 0
        for (channel in channels) {
            val i = index++
            if (channel.url().isEmpty()) continue
            if (channel.group != group) {
                group = channel.group
                sb.append("<div class=\"g\">").append(escape(group)).append("</div>")
            }
            sb.append("<a href=\"/play?i=").append(i).append("\">")
                .append(if (channel.number.isEmpty()) "" else "<span class=\"n\">" + escape(channel.number) + "</span>")
                .append("<span class=\"t\">").append(escape(channel.name)).append("</span></a>")
        }
        sb.append("<div class=\"tip\">外部播放器可导入：http://").append(lanIp()).append(':').append(PORT)
            .append("/playlist.m3u</div></body></html>")
        return sb.toString()
    }

    private fun send(socket: Socket, code: Int, type: String, body: ByteArray, location: String? = null) {
        try {
            val out = socket.getOutputStream()
            val head = StringBuilder()
            head.append("HTTP/1.1 ").append(code).append(' ')
                .append(if (code == 200) "OK" else if (code == 302) "Found" else "Not Found").append("\r\n")
            head.append("Content-Type: ").append(type).append("\r\n")
            head.append("Content-Length: ").append(body.size).append("\r\n")
            head.append("Cache-Control: no-store\r\n")
            if (location != null) head.append("Location: ").append(sanitizeHeader(location)).append("\r\n")
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.UTF_8))
            if (body.isNotEmpty()) out.write(body)
            out.flush()
        } catch (_: IOException) {
        }
    }

    companion object {

        const val PORT = 8899

        private const val MAX_CONNECTIONS = 24
        private const val SERVER_BACKLOG = 32

        private var instance: LanServer? = null

        @JvmStatic
        @Synchronized
        fun get(): LanServer {
            if (instance == null) instance = LanServer()
            return instance!!
        }

        @JvmStatic
        fun address(): String? {
            val ip = lanIp() ?: return null
            return "http://$ip:$PORT"
        }

        private fun lanIp(): String? {
            try {
                for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (!nif.isUp || nif.isLoopback) continue
                    for (address in Collections.list(nif.inetAddresses)) {
                        if (address is Inet4Address && !address.isLoopbackAddress) {
                            return address.hostAddress
                        }
                    }
                }
            } catch (_: Exception) {
            }
            return null
        }

        private fun escape(value: String?): String {
            if (value == null) return ""
            return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        }

        /** 去掉 CR/LF，阻止恶意直播源地址注入任意响应头。 */
        private fun sanitizeHeader(value: String?): String {
            if (value == null) return ""
            return value.replace("\r", "").replace("\n", "")
        }
    }
}
