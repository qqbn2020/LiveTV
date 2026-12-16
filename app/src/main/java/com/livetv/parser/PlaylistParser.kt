package com.livetv.parser

import android.util.Xml

import com.livetv.model.Channel
import com.livetv.model.Group
import com.livetv.model.LiveSource
import com.livetv.model.Playlist
import com.livetv.util.Fmt

import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

import java.io.StringReader
import java.util.HashMap
import java.util.Locale
import java.util.regex.Pattern

object PlaylistParser {

    private val URL_PATTERN = Pattern.compile("(\\w+)://")
    private const val DEFAULT_GROUP = "默认"

    @Throws(Exception::class)
    fun parse(text: String?, sourceUrl: String): Playlist {
        val playlist = Playlist()
        val trimmed = (text ?: "").trim()
        if (trimmed.isEmpty()) return playlist
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) json(playlist, trimmed)
        else if (trimmed.startsWith("<")) xml(playlist, trimmed)
        else if (trimmed.contains("#EXTM3U")) m3u(playlist, trimmed)
        else txt(playlist, trimmed)
        normalize(playlist)
        return playlist
    }

    // ------------------------------------------------------------------ normalize

    private fun normalize(playlist: Playlist) {
        var number = 0
        val empty = ArrayList<Group>()
        for (group in playlist.groups) {
            if (group.isEmpty()) {
                empty.add(group)
                continue
            }
            for (channel in group.channels) {
                channel.group = group.name
                number++
                if (channel.number.trim().isEmpty()) channel.number = Fmt.number(number)
            }
        }
        playlist.groups.removeAll(empty)
    }

    // ------------------------------------------------------------------ m3u

    private fun m3u(playlist: Playlist, text: String) {
        val pending = Pending()
        var globalSource = ""
        var globalType = ""
        var globalReplace = ""
        var channel: Channel? = null

        val lines = text.replace("\r", "").split("\n")
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTM3U")) {
                globalType = attr(line, "catchup")
                globalSource = attr(line, "catchup-source")
                globalReplace = attr(line, "catchup-replace")
                if (playlist.epgUrl.isEmpty()) {
                    var epg = attr(line, "tvg-url")
                    if (epg.isEmpty()) epg = attr(line, "url-tvg")
                    if (epg.isEmpty()) epg = attr(line, "x-tvg-url")
                    playlist.epgUrl = epg
                }
                continue
            }
            if (line.startsWith("#EXTINF:")) {
                val name = nameOf(line)
                if (name.isEmpty()) {
                    channel = null
                    continue
                }
                val groupName = attr(line, "group-title")
                val group = playlist.group(if (groupName.isEmpty()) DEFAULT_GROUP else groupName)
                val current = group.findOrCreate(name)
                channel = current
                val ua = attr(line, "http-user-agent")
                if (ua.isNotEmpty()) current.ua = ua
                val tvgId = attr(line, "tvg-id")
                if (tvgId.isNotEmpty()) current.tvgId = tvgId
                val tvgName = attr(line, "tvg-name")
                if (tvgName.isNotEmpty()) current.tvgName = tvgName
                val logo = attr(line, "tvg-logo")
                if (logo.isNotEmpty()) current.logo = logo
                var danmaku = attr(line, "danmaku")
                if (danmaku.isEmpty()) danmaku = attr(line, "danmaku-url")
                if (danmaku.isNotEmpty()) current.danmaku = danmaku
                val chno = attr(line, "tvg-chno")
                if (chno.isNotEmpty()) current.number = chno
                val channelCatchup = attr(line, "catchup")
                if (channelCatchup.isNotEmpty()) current.catchupType = channelCatchup
                val channelSource = attr(line, "catchup-source")
                if (channelSource.isNotEmpty()) current.catchupSource = channelSource
                val channelReplace = attr(line, "catchup-replace")
                if (channelReplace.isNotEmpty()) current.catchupReplace = channelReplace
                continue
            }
            if (line.startsWith("#EXTVLCOPT:") || line.startsWith("#EXTHTTP:") || line.startsWith("#KODIPROP:")) {
                pending.apply(line)
                continue
            }
            if (line.startsWith("#")) continue
            val target = channel
            if (target == null || !URL_PATTERN.matcher(line).find()) continue

            val parts = line.split("|", limit = 2)
            if (parts.size > 1) pending.parseHeaders(parts[1])
            target.addUrl(parts[0])
            applySettings(target, pending, globalType, globalSource, globalReplace)
            pending.reset()
        }
    }

    private fun applySettings(channel: Channel, pending: Pending, type: String, source: String, replace: String) {
        pending.ua?.let { channel.ua = it }
        pending.referer?.let { channel.headers["Referer"] = it }
        pending.cookie?.let { channel.headers["Cookie"] = it }
        channel.headers.putAll(pending.headers)
        if (channel.catchupSource.isEmpty() && source.isNotEmpty()) channel.catchupSource = source
        if (channel.catchupType.isEmpty() && type.isNotEmpty()) channel.catchupType = type
        if (channel.catchupReplace.isEmpty() && replace.isNotEmpty()) channel.catchupReplace = replace
    }

    // ------------------------------------------------------------------ txt

    private fun txt(playlist: Playlist, text: String) {
        val pending = Pending()
        var group: Group? = null

        val lines = text.replace("\r", "").split("\n")
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("//")) continue
            if (line.contains("#genre#")) {
                val name = line.split(",", limit = 2)[0].trim()
                group = playlist.group(if (name.isEmpty()) DEFAULT_GROUP else name)
                continue
            }
            if (pending.find(line)) {
                pending.apply(line)
                continue
            }
            if (line.startsWith("#")) continue
            val parts = line.split(",", limit = 2)
            if (parts.size < 2) continue
            val name = parts[0].trim()
            val value = parts[1].trim()
            if (name.isEmpty() || !URL_PATTERN.matcher(value).find()) continue
            val currentGroup = group ?: playlist.group(DEFAULT_GROUP).also { group = it }
            val channel = currentGroup.findOrCreate(name)
            for (item in value.split("#")) {
                if (item.trim().isEmpty()) continue
                val splits = item.split("|", limit = 2)
                if (splits.size > 1) pending.parseHeaders(splits[1])
                if (URL_PATTERN.matcher(splits[0]).find()) channel.addUrl(splits[0].trim())
            }
            applySettings(channel, pending, "", "", "")
            pending.reset()
        }
    }

    // ------------------------------------------------------------------ xml

    @Throws(Exception::class)
    private fun xml(playlist: Playlist, text: String) {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(text))

        var group: Group? = null
        var channel: Channel? = null
        var inUrls = false
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            val event = parser.eventType
            if (event == XmlPullParser.START_TAG) {
                val tag = parser.name
                if ("group".equals(tag, ignoreCase = true)) {
                    var name = value(parser, "title")
                    if (name.isEmpty()) name = value(parser, "name")
                    group = playlist.group(if (name.isEmpty()) DEFAULT_GROUP else name)
                } else if ("channel".equals(tag, ignoreCase = true)) {
                    val name = value(parser, "name")
                    val id = value(parser, "id")
                    val currentGroup = group ?: playlist.group(DEFAULT_GROUP).also { group = it }
                    if (name.isNotEmpty()) {
                        val current = currentGroup.findOrCreate(name)
                        channel = current
                        if (id.isNotEmpty()) current.tvgId = id
                        val logo = value(parser, "logo")
                        if (logo.isNotEmpty()) current.logo = logo
                        val ua = value(parser, "ua")
                        if (ua.isNotEmpty()) current.ua = ua
                        val number = value(parser, "number")
                        if (number.isNotEmpty()) current.number = number
                        val catchupSource = value(parser, "catchup")
                        if (catchupSource.isNotEmpty()) {
                            current.catchupSource = catchupSource
                            current.catchupType = "default"
                        }
                    }
                } else if ("urls".equals(tag, ignoreCase = true)) {
                    // 容器节点：不要调用 nextText()，否则会吞掉/抛错 <url> 子节点
                    inUrls = true
                } else if ("url".equals(tag, ignoreCase = true) && channel != null) {
                    channel?.addUrl(parser.nextText().trim())
                }
            } else if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
                // 兼容 <urls>http://a http://b</urls> 这种纯文本写法
                val current = channel
                if (inUrls && current != null) {
                    val value = parser.text?.trim() ?: ""
                    if (value.isNotEmpty()) {
                        for (url in value.split(Regex("\\s+"))) current.addUrl(url)
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                val tag = parser.name
                if ("urls".equals(tag, ignoreCase = true)) inUrls = false
                else if ("channel".equals(tag, ignoreCase = true)) channel = null
            }
        }
    }

    private fun value(parser: XmlPullParser, name: String): String {
        val value = parser.getAttributeValue(null, name)
        return value?.trim() ?: ""
    }

    /** catchup 既可能是对象，也可能是 JSON 字符串（FongMi 源常见写法）。 */
    private fun catchupOf(obj: JSONObject): JSONObject? {
        val catchup = obj.optJSONObject("catchup")
        if (catchup != null) return catchup
        val text = obj.optString("catchup", "").trim()
        if (text.startsWith("{")) {
            try {
                return JSONObject(text)
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun firstNonEmpty(vararg values: String): String {
        for (value in values) if (value.trim().isNotEmpty()) return value.trim()
        return ""
    }

    // ------------------------------------------------------------------ json

    @Throws(Exception::class)
    private fun json(playlist: Playlist, text: String) {
        val trimmed = text.trim()
        if (trimmed.startsWith("[")) {
            parseGroups(playlist, JSONArray(trimmed))
            return
        }
        val root = JSONObject(trimmed)
        val lives = root.optJSONArray("lives")
        if (lives != null) {
            for (i in 0 until lives.length()) {
                val item = lives.optJSONObject(i) ?: continue
                val name = item.optString("name", "线路" + (i + 1))
                val url = item.optString("url", "")
                val api = item.optString("api", "")
                val jar = item.optString("jar", "")
                val js = item.optString("js", "")
                val py = item.optString("py", "")
                val ext = item.optString("ext", "")
                val epg = item.optString("epg", "")
                val plugin = firstNonEmpty(jar, js, py, api)

                val itemGroups = item.optJSONArray("groups")
                if (itemGroups != null) {
                    val temp = Playlist()
                    temp.epgUrl = epg
                    parseGroups(temp, itemGroups)
                    applyLiveDefaults(temp, item)
                    mergeGroups(playlist, temp)
                }

                val itemUrls = item.optJSONArray("urls")
                if (itemUrls != null && url.isEmpty()) {
                    addUrlSources(playlist, itemUrls, item)
                }

                val httpApi = api.startsWith("http://") || api.startsWith("https://")
                if (url.isNotEmpty()) {
                    val source = LiveSource(name, url)
                    source.epg = epg
                    source.ua = item.optString("ua", "")
                    playlist.children.add(source)
                    if (playlist.epgUrl.isEmpty()) playlist.epgUrl = source.epg
                    if (plugin.isNotEmpty()) playlist.warnings.add("$name 是插件源，已按直链尝试")
                } else if (httpApi) {
                    val source = LiveSource(name, api)
                    source.epg = epg
                    source.ua = item.optString("ua", "")
                    playlist.children.add(source)
                    if (playlist.epgUrl.isEmpty()) playlist.epgUrl = source.epg
                } else if (plugin.isNotEmpty()) {
                    playlist.warnings.add("$name 需要插件运行（$plugin），本版本未支持")
                } else if (itemGroups == null && itemUrls == null) {
                    // ext 是 FongMi 源上常见的附加参数，至少要在警告里保留可诊断信息
                    playlist.warnings.add("$name 没有可用地址" + (if (ext.isEmpty()) "" else "（ext=$ext）"))
                }
            }
        }
        val urls = root.optJSONArray("urls")
        if (urls != null) addUrlSources(playlist, urls, root)
        val groups = root.optJSONArray("groups")
        if (groups != null) parseGroups(playlist, groups)
        val channels = root.optJSONArray("channels") ?: root.optJSONArray("channel")
        if (channels != null) {
            val name = root.optString("name", root.optString("group", DEFAULT_GROUP))
            parseChannelArray(playlist.group(if (name.isEmpty()) DEFAULT_GROUP else name), channels)
        }
    }

    /** TVBox/FongMi 的源列表：[{name,url}] 或 [{group,channels}]。 */
    private fun addUrlSources(playlist: Playlist, array: JSONArray, parent: JSONObject) {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i)
            if (item == null) {
                val url = array.optString(i, "")
                if (url.isNotEmpty()) playlist.children.add(LiveSource("线路" + (i + 1), url))
                continue
            }
            val name = item.optString("name", "线路" + (i + 1))
            val url = item.optString("url", "")
            val channels = item.optJSONArray("channels")
            if (url.isNotEmpty()) {
                val source = LiveSource(name, url)
                source.epg = item.optString("epg", parent.optString("epg", ""))
                source.ua = item.optString("ua", parent.optString("ua", ""))
                playlist.children.add(source)
                if (playlist.epgUrl.isEmpty()) playlist.epgUrl = source.epg
            } else if (channels != null) {
                parseChannelArray(playlist.group(if (name.isEmpty()) DEFAULT_GROUP else name), channels)
            }
        }
    }

    /** 把 FongMi live 级别的 ua/origin/referer/header/catchup 应用到所属频道。 */
    private fun applyLiveDefaults(playlist: Playlist, live: JSONObject) {
        val ua = live.optString("ua", "")
        val origin = live.optString("origin", "")
        val referer = live.optString("referer", "")
        val header = live.optJSONObject("header")
        val catchup = catchupOf(live)
        for (group in playlist.groups) {
            for (channel in group.channels) {
                if (channel.ua.isEmpty() && ua.isNotEmpty()) channel.ua = ua
                if (origin.isNotEmpty() && !channel.headers.containsKey("Origin")) channel.headers["Origin"] = origin
                if (referer.isNotEmpty() && !channel.headers.containsKey("Referer")) channel.headers["Referer"] = referer
                if (header != null) {
                    val keys = header.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (!channel.headers.containsKey(key)) channel.headers[key] = header.optString(key, "")
                    }
                }
                if (channel.catchupSource.isEmpty() && catchup != null) {
                    channel.catchupType = catchup.optString("type", "")
                    channel.catchupSource = catchup.optString("source", "")
                    channel.catchupReplace = catchup.optString("replace", "")
                }
            }
        }
    }

    private fun mergeGroups(target: Playlist, source: Playlist) {
        for (group in source.groups) {
            val merged = target.group(group.name)
            for (channel in group.channels) {
                val exist = merged.find(channel.name)
                if (exist == null) {
                    merged.channels.add(channel)
                } else {
                    for (url in channel.urls) exist.addUrl(url)
                    if (exist.ua.isEmpty()) exist.ua = channel.ua
                    if (exist.logo.isEmpty()) exist.logo = channel.logo
                    if (exist.danmaku.isEmpty()) exist.danmaku = channel.danmaku
                }
            }
        }
    }

    private fun parseGroups(playlist: Playlist, array: JSONArray) {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name", obj.optString("group", DEFAULT_GROUP))
            val channels = obj.optJSONArray("channels") ?: obj.optJSONArray("channel") ?: continue
            parseChannelArray(playlist.group(if (name.isEmpty()) DEFAULT_GROUP else name), channels)
        }
    }

    private fun parseChannelArray(group: Group, array: JSONArray) {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name", "")
            if (name.isEmpty()) continue
            val channel = group.findOrCreate(name)
            val tvgId = obj.optString("tvgId", obj.optString("tvg-id", obj.optString("id", "")))
            if (tvgId.isNotEmpty()) channel.tvgId = tvgId
            val tvgName = obj.optString("tvgName", obj.optString("tvg-name", ""))
            if (tvgName.isNotEmpty()) channel.tvgName = tvgName
            val logo = obj.optString("logo", "")
            if (logo.isNotEmpty()) channel.logo = logo
            val danmaku = obj.optString("danmaku", obj.optString("danmakuUrl", ""))
            if (danmaku.isNotEmpty()) channel.danmaku = danmaku
            val ua = obj.optString("ua", "")
            if (ua.isNotEmpty()) channel.ua = ua
            val number = obj.optString("number", "")
            if (number.isNotEmpty()) channel.number = number
            val header = obj.optJSONObject("header")
            if (header != null) {
                val keys = header.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    channel.headers[key] = header.optString(key, "")
                }
            }
            val catchup = catchupOf(obj)
            if (catchup != null) {
                channel.catchupType = catchup.optString("type", "")
                channel.catchupSource = catchup.optString("source", "")
                channel.catchupReplace = catchup.optString("replace", "")
            } else {
                val catchupSource = obj.optString("catchup", "")
                if (catchupSource.isNotEmpty() && catchupSource.contains("{")) {
                    channel.catchupSource = catchupSource
                    channel.catchupType = "default"
                }
            }
            addUrls(channel, obj)
        }
    }

    private fun addUrls(channel: Channel, obj: JSONObject) {
        val array = obj.optJSONArray("urls")
        if (array != null) {
            for (i in 0 until array.length()) {
                val url = array.optString(i, "").trim()
                if (url.isNotEmpty()) channel.addUrl(url)
            }
            return
        }
        val urls = obj.optString("urls", obj.optString("url", ""))
        if (urls.isEmpty()) return
        for (url in urls.split("#")) if (URL_PATTERN.matcher(url).find()) channel.addUrl(url.trim())
    }

    // ------------------------------------------------------------------ helpers

    private fun attr(line: String, key: String): String {
        val matcher = Pattern.compile("$key=\"([^\"]*)\"").matcher(line)
        return if (matcher.find()) matcher.group(1)?.trim() ?: "" else ""
    }

    private fun nameOf(line: String): String {
        val index = line.lastIndexOf(',')
        return if (index < 0) "" else line.substring(index + 1).trim()
    }

    private fun parseHeaderText(text: String?): MutableMap<String, String> {
        val headers = HashMap<String, String>()
        if (text == null) return headers
        for (item in text.split("&")) {
            val index = item.indexOf('=')
            if (index <= 0) continue
            headers[item.substring(0, index).trim()] = item.substring(index + 1).trim()
        }
        return headers
    }

    private class Pending {

        var ua: String? = null
        var referer: String? = null
        var cookie: String? = null
        val headers: MutableMap<String, String> = HashMap()

        fun find(line: String): Boolean {
            return line.startsWith("ua") || line.startsWith("user-agent") || line.startsWith("referer") ||
                line.startsWith("origin") || line.startsWith("header") || line.startsWith("#EXTVLCOPT") ||
                line.startsWith("#EXTHTTP") || line.uppercase(Locale.US).startsWith("#KODIPROP")
        }

        fun apply(line: String) {
            try {
                val lower = line.lowercase()
                if (lower.startsWith("#extvlcopt:http-user-agent") || lower.startsWith("ua=") || lower.startsWith("ua:")) {
                    ua = after(line, "=")
                } else if (lower.startsWith("user-agent") || lower.startsWith("useragent")) {
                    var value = after(line, ":")
                    if (value.isEmpty()) value = after(line, "=")
                    ua = value
                } else if (lower.startsWith("#extvlcopt:http-referrer") || lower.startsWith("#extvlcopt:http-referer") ||
                    lower.startsWith("referer")
                ) {
                    var value = after(line, "=")
                    if (value.isEmpty()) value = after(line, ":")
                    referer = value
                } else if (lower.startsWith("#extvlcopt:http-cookie")) {
                    cookie = after(line, "=")
                } else if (lower.startsWith("#exthttp:")) {
                    val json = line.substring(line.indexOf(':') + 1).trim()
                    val obj = JSONObject(json)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        headers[key] = obj.optString(key, "")
                    }
                } else if (lower.startsWith("#kodiprop:")) {
                    val value = line.substring(line.indexOf(':') + 1).trim()
                    val eq = value.indexOf('=')
                    if (eq > 0) {
                        val key = value.substring(0, eq).trim()
                        val headerValue = value.substring(eq + 1).trim()
                        if ("http-user-agent".equals(key, ignoreCase = true)) ua = headerValue
                        else if ("http-referrer".equals(key, ignoreCase = true) || "http-referer".equals(key, ignoreCase = true)) {
                            referer = headerValue
                        } else if ("http-cookie".equals(key, ignoreCase = true)) cookie = headerValue
                        else if (key.isNotEmpty()) headers[key] = headerValue
                    }
                } else if (lower.startsWith("header")) {
                    val value = line.substring(line.indexOf(' ')).trim()
                    if (value.startsWith("{")) {
                        val obj = JSONObject(value)
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            headers[key] = obj.optString(key, "")
                        }
                    } else {
                        headers.putAll(parseHeaderText(value))
                    }
                }
            } catch (_: Exception) {
            }
        }

        fun parseHeaders(text: String) {
            headers.putAll(parseHeaderText(text))
        }

        fun reset() {
            ua = null
            referer = null
            cookie = null
            headers.clear()
        }

        companion object {

            private fun after(line: String, separator: String): String {
                val index = line.indexOf(separator)
                return if (index < 0) "" else line.substring(index + separator.length).trim().replace("\"", "")
            }
        }
    }
}
