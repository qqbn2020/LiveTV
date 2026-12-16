package com.livetv.player

import android.content.Context
import android.util.Log

import com.livetv.net.Http
import com.livetv.net.ProxyServer

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.HashSet
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * HLS 直播本地时移（DVR）：
 * 轮询上游直播列表 -> 把切片落到本地 -> 生成可回拖的 EVENT 播放列表给 ExoPlayer。
 * 只处理明文 HLS；AES-128 加密或纯点播列表会回退到直连播放。
 */
class HlsDvr private constructor(
    context: Context,
    private val sourceUrl: String,
    ua: String?,
    headers: Map<String, String>?,
    windowMs: Long
) {

    interface Listener {
        fun onReady(dvr: HlsDvr, playlistUrl: String)

        fun onFallback(dvr: HlsDvr, reason: String)
    }

    private class Seg(
        val seq: Long,
        val duration: Double,
        val url: String,
        val discontinuity: Boolean,
        val mapUrl: String?
    ) {
        var file: File? = null

        @Volatile
        var ready = false

        @Volatile
        var failed = false
    }

    var token: String = ""

    val ua: String = ua ?: ""
    val headers: Map<String, String> = if (headers == null) HashMap() else HashMap(headers)

    private val appContext: Context = context.applicationContext
    private val windowMs: Long = maxOf(60000L, windowMs)
    private val dir: File = File(appContext.cacheDir, "dvr_" + System.currentTimeMillis())
    private val segments: MutableList<Seg> = ArrayList()
    private val seen: MutableSet<String> = HashSet()
    private val downloads = Executors.newFixedThreadPool(4)
    private val worker = Executors.newSingleThreadExecutor()
    private val closed = AtomicBoolean(false)

    @Volatile
    private var ready = false

    @Volatile
    private var fallback = false

    @Volatile
    private var playlistUrl: String? = null

    @Volatile
    private var mediaUrl: String? = null

    private var mapUrl: String? = null
    private var targetDuration = 6
    private var lastSeq = -1L
    private var firstSeq = -1L
    private var discoveredAt = 0L

    init {
        dir.mkdirs()
    }

    private fun start(listener: Listener) {
        playlistUrl = ProxyServer.get(appContext).registerDvr(this)
        worker.execute {
            try {
                init()
                if (fallback) {
                    listener.onFallback(this, "not-live")
                    return@execute
                }
                ready = true
                listener.onReady(this, playlistUrl ?: "")
                loop()
            } catch (e: Exception) {
                Log.w(TAG, "dvr init failed: ${e.message}")
                fallback = true
                listener.onFallback(this, e.message ?: "init-failed")
            }
        }
    }

    @Throws(Exception::class)
    private fun init() {
        var text = Http.string(appContext, sourceUrl, ua, headers)
        var depth = 0
        while (depth < 3 && text.contains("#EXT-X-STREAM-INF")) {
            val variant = pickVariant(text, mediaUrl ?: sourceUrl) ?: throw IOException("no variant")
            mediaUrl = variant
            text = Http.string(appContext, variant, ua, headers)
            depth++
        }
        if (mediaUrl == null) mediaUrl = sourceUrl
        if (text.contains("#EXT-X-ENDLIST")) {
            fallback = true
            return
        }
        if (text.contains("METHOD=AES-128") || text.contains("METHOD=SAMPLE-AES")) {
            fallback = true
            return
        }
        applyPlaylist(text, true)
        if (segments.isEmpty()) throw IOException("empty playlist")
        for (seg in segments.toList()) download(seg)
        val deadline = System.currentTimeMillis() + 12000
        while (!closed.get() && System.currentTimeMillis() < deadline) {
            if (segments.isEmpty()) break
            val first = segments[0]
            if (first.ready) break
            if (first.failed) throw IOException("first segment failed")
            sleep(100)
        }
        if (segments.isEmpty() || !segments[0].ready) throw IOException("segment timeout")
    }

    private fun pickVariant(text: String, base: String): String? {
        var best: String? = null
        var bestBandwidth = -1L
        var bandwidth = -1L
        for (line0 in text.split(Regex("\\r?\\n"))) {
            val line = line0.trim()
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                bandwidth = parseLong(attribute(line, "BANDWIDTH"), -1L)
            } else if (line.isNotEmpty() && !line.startsWith("#") && bandwidth >= 0) {
                val url = resolve(base, line)
                if (bandwidth > bestBandwidth) {
                    bestBandwidth = bandwidth
                    best = url
                }
                bandwidth = -1
            }
        }
        if (best == null) {
            for (line0 in text.split(Regex("\\r?\\n"))) {
                val line = line0.trim()
                if (line.isNotEmpty() && !line.startsWith("#")) return resolve(base, line)
            }
        }
        return best
    }

    private fun loop() {
        while (!closed.get() && !fallback) {
            try {
                Thread.sleep(minOf(3000L, maxOf(1500L, targetDuration * 1000L / 2)))
                val text = Http.string(appContext, mediaUrl ?: sourceUrl, ua, headers)
                if (text.contains("#EXT-X-ENDLIST")) {
                    // 直播结束：保留现有窗口，继续提供已缓存内容，不再追加。
                    continue
                }
                applyPlaylist(text, false)
                prune()
            } catch (e: Exception) {
                if (!closed.get()) Log.w(TAG, "poll failed: ${e.message}")
                try {
                    Thread.sleep(2000)
                } catch (_: InterruptedException) {
                }
            }
        }
    }

    @Synchronized
    @Throws(IOException::class)
    private fun applyPlaylist(text: String, initial: Boolean) {
        var baseSeq = -1L
        var duration = -1.0
        var discontinuity = false
        var currentMap = mapUrl
        var position = 0
        for (raw in text.split(Regex("\\r?\\n"))) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                baseSeq = parseLong(line.substring(line.indexOf(':') + 1).trim(), 0L)
                continue
            }
            if (line.startsWith("#EXT-X-TARGETDURATION:")) {
                targetDuration = maxOf(1L, parseLong(line.substring(line.indexOf(':') + 1).trim(), 6L)).toInt()
                continue
            }
            if (line.startsWith("#EXT-X-MAP:")) {
                val uri = attribute(line, "URI")
                if (!uri.isNullOrEmpty()) {
                    currentMap = resolve(mediaUrl ?: sourceUrl, uri)
                    mapUrl = currentMap
                }
                continue
            }
            if (line.startsWith("#EXT-X-DISCONTINUITY") && !line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE")) {
                discontinuity = true
                continue
            }
            if (line.startsWith("#EXTINF:")) {
                var value = line.substring(8)
                val comma = value.indexOf(',')
                if (comma >= 0) value = value.substring(0, comma)
                duration = parseDouble(value.trim(), targetDuration.toDouble())
                continue
            }
            if (line.startsWith("#")) continue
            if (duration < 0) continue
            val seq = if (baseSeq < 0) position.toLong() else baseSeq + position
            position++
            val url = resolve(mediaUrl ?: sourceUrl, line)
            if (seq <= lastSeq) continue
            if (!seen.add(url)) continue
            val seg = Seg(seq, duration, url, discontinuity, currentMap)
            seg.file = File(dir, "seg_$seq")
            segments.add(seg)
            lastSeq = seq
            if (firstSeq < 0) firstSeq = seq
            if (initial) discoveredAt = System.currentTimeMillis()
            download(seg)
            duration = -1.0
            discontinuity = false
        }
    }

    private fun download(seg: Seg) {
        downloads.execute {
            if (closed.get() || seg.ready) return@execute
            val target = seg.file ?: return@execute
            val part = File(target.absolutePath + ".part")
            var connection: HttpURLConnection? = null
            var input: InputStream? = null
            var output: BufferedOutputStream? = null
            try {
                connection = URL(seg.url).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 25000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", if (ua.isEmpty()) Http.DEFAULT_UA else ua)
                connection.setRequestProperty("Accept-Encoding", "identity")
                for ((key, value) in headers) {
                    connection.setRequestProperty(key, value)
                }
                val code = connection.responseCode
                if (code >= 400) throw IOException("HTTP $code")
                val stream: InputStream = connection.inputStream
                input = stream
                val out = BufferedOutputStream(FileOutputStream(part))
                output = out
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val length = stream.read(buffer)
                    if (length == -1) break
                    if (closed.get()) throw IOException("dvr closed")
                    out.write(buffer, 0, length)
                }
                out.flush()
                if (!part.renameTo(target)) throw IOException("rename failed")
                seg.ready = true
            } catch (e: Exception) {
                seg.failed = true
                Log.w(TAG, "segment ${seg.seq} failed: ${e.message}")
            } finally {
                try {
                    output?.close()
                } catch (_: Exception) {
                }
                try {
                    input?.close()
                } catch (_: Exception) {
                }
                connection?.disconnect()
                if (!seg.ready) part.delete()
            }
        }
    }

    @Synchronized
    private fun prune() {
        if (segments.size <= 3) return
        var total = 0L
        var bytes = 0L
        for (seg in segments) {
            total += (seg.duration * 1000).toLong()
            val file = seg.file
            if (file != null && file.exists()) bytes += file.length()
        }
        var remove = 0
        while (remove < segments.size - 3 && (total > windowMs || bytes > MAX_CACHE_BYTES)) {
            val seg = segments[remove]
            total -= (seg.duration * 1000).toLong()
            val file = seg.file
            if (file != null) {
                bytes -= file.length()
                file.delete()
            }
            seen.remove(seg.url)
            remove++
        }
        if (remove > 0) segments.subList(0, remove).clear()
    }

    /** 生成给播放器的播放列表。只输出从队首开始的连续已下载片段，避免播放器看到缺口。 */
    @Synchronized
    fun playlist(): String {
        if (segments.isEmpty()) return "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:$targetDuration\n"
        var start = 0
        while (start < segments.size && !segments[start].ready) start++
        if (start >= segments.size) start = 0
        var hasMap = mapUrl != null
        for (i in start until segments.size) {
            if (segments[i].mapUrl != null) {
                hasMap = true
                break
            }
        }
        val builder = StringBuilder()
        builder.append("#EXTM3U\n")
        builder.append("#EXT-X-VERSION:").append(if (hasMap) 7 else 3).append('\n')
        builder.append("#EXT-X-TARGETDURATION:").append(targetDuration).append('\n')
        builder.append("#EXT-X-MEDIA-SEQUENCE:").append(segments[start].seq).append('\n')
        builder.append("#EXT-X-PLAYLIST-TYPE:EVENT\n")
        var lastMap: String? = null
        for (i in start until segments.size) {
            val seg = segments[i]
            if (!seg.ready) break
            if (seg.discontinuity) builder.append("#EXT-X-DISCONTINUITY\n")
            // 每个切片带自己的 MAP，避免 DISCONTINUITY 后 init segment 错配
            val segMap = seg.mapUrl
            if (segMap != null && segMap != lastMap) {
                builder.append("#EXT-X-MAP:URI=\"").append(rawUrl(segMap)).append("\"\n")
                lastMap = segMap
            }
            builder.append("#EXTINF:").append(String.format(Locale.US, "%.3f", seg.duration)).append(",\n")
            builder.append("/d/").append(token).append("/seg/").append(seg.seq).append('\n')
        }
        return builder.toString()
    }

    private fun rawUrl(url: String): String {
        return try {
            "/d/$token/raw?u=" + URLEncoder.encode(url, "UTF-8")
        } catch (_: Exception) {
            url
        }
    }

    @Synchronized
    fun segmentFile(seq: Long): File? {
        for (seg in segments) {
            if (seg.seq == seq) return if (seg.ready) seg.file else null
        }
        return null
    }

    fun isReady(): Boolean {
        return ready
    }

    /** 供本地代理校验 raw 请求，禁止借 DVR 的 UA/Header 访问任意主机。 */
    fun host(): String {
        return try {
            URL(mediaUrl ?: sourceUrl).host
        } catch (_: Exception) {
            ""
        }
    }

    fun startWallTime(): Long {
        return discoveredAt
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        ProxyServer.get(appContext).unregisterDvr(token)
        worker.shutdownNow()
        downloads.shutdownNow()
        delete(dir)
    }

    companion object {

        private const val TAG = "LiveTVDvr"
        private const val MAX_CACHE_BYTES = 200L * 1024 * 1024

        @JvmStatic
        fun open(
            context: Context,
            url: String,
            ua: String?,
            headers: Map<String, String>?,
            windowMs: Long,
            listener: Listener
        ) {
            val dvr = HlsDvr(context, url, ua, headers, windowMs)
            dvr.start(listener)
        }

        private fun delete(file: File?) {
            if (file == null || !file.exists()) return
            if (file.isDirectory) {
                val children = file.listFiles()
                if (children != null) for (child in children) delete(child)
            }
            file.delete()
        }

        private fun attribute(line: String, key: String): String? {
            var prefix = "$key="
            var start = line.indexOf(prefix)
            if (start < 0) {
                prefix = key.lowercase(Locale.US) + "="
                start = line.lowercase(Locale.US).indexOf(prefix)
                if (start < 0) return null
            }
            start += prefix.length
            if (start >= line.length) return null
            val quote = line[start]
            if (quote == '"') {
                val end = line.indexOf('"', start + 1)
                return if (end < 0) null else line.substring(start + 1, end)
            }
            val end = line.indexOf(',', start)
            return if (end < 0) line.substring(start) else line.substring(start, end)
        }

        private fun resolve(base: String, relative: String): String {
            return try {
                URL(URL(base), relative).toString()
            } catch (_: Exception) {
                relative
            }
        }

        private fun parseLong(value: String?, fallback: Long): Long {
            return try {
                value!!.trim().toLong()
            } catch (_: Exception) {
                fallback
            }
        }

        private fun parseDouble(value: String, fallback: Double): Double {
            return try {
                value.trim().toDouble()
            } catch (_: Exception) {
                fallback
            }
        }

        private fun sleep(ms: Long) {
            try {
                Thread.sleep(ms)
            } catch (_: InterruptedException) {
            }
        }
    }
}
