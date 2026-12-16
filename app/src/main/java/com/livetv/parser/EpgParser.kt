package com.livetv.parser

import android.util.Log
import android.util.Xml

import com.livetv.model.EpgProgram

import org.xmlpull.v1.XmlPullParser

import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.HashMap
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern

object EpgParser {

    private val DIGITS = Pattern.compile("(\\d{10,14})")
    private val OFFSET = Pattern.compile("(Z|UTC|GMT|[+-]\\d{2}:?\\d{2})")

    class Result {
        val byChannel: MutableMap<String, MutableList<EpgProgram>> = HashMap()
        val names: MutableMap<String, MutableList<String>> = HashMap()
    }

    @Throws(Exception::class)
    fun parse(xml: String): Result {
        val result = Result()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var channelId: String? = null
        var inChannel = false
        var inProgramme = false
        var programmeChannel: String? = null
        var start = 0L
        var stop = 0L
        var title = ""
        var desc = ""

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            val event = parser.eventType
            if (event == XmlPullParser.START_TAG) {
                val tag = parser.name
                if ("channel".equals(tag, ignoreCase = true)) {
                    val id = attr(parser, "id")
                    channelId = id
                    inChannel = true
                    if (id.isNotEmpty()) result.names[id] = ArrayList()
                } else if ("display-name".equals(tag, ignoreCase = true) && inChannel) {
                    val id = channelId
                    val name = safeText(parser)
                    if (id != null && name.isNotEmpty()) result.names[id]?.add(name)
                } else if ("programme".equals(tag, ignoreCase = true)) {
                    programmeChannel = attr(parser, "channel")
                    start = parseTime(attr(parser, "start"))
                    stop = parseTime(attr(parser, "stop"))
                    title = ""
                    desc = ""
                    inProgramme = true
                } else if ("title".equals(tag, ignoreCase = true) && inProgramme) {
                    title = safeText(parser)
                } else if ("desc".equals(tag, ignoreCase = true) && inProgramme) {
                    desc = safeText(parser)
                }
            } else if (event == XmlPullParser.END_TAG) {
                val tag = parser.name
                if ("channel".equals(tag, ignoreCase = true)) {
                    inChannel = false
                    channelId = null
                } else if ("programme".equals(tag, ignoreCase = true)) {
                    val channel = programmeChannel
                    if (inProgramme && !channel.isNullOrEmpty() && start > 0 && title.isNotEmpty()) {
                        val program = EpgProgram(title, start, stop)
                        program.desc = desc
                        val list = result.byChannel.getOrPut(channel) { ArrayList() }
                        list.add(program)
                    }
                    inProgramme = false
                    programmeChannel = null
                }
            }
        }

        for (list in result.byChannel.values) {
            list.sortBy { it.startTime }
            fixEndTimes(list)
        }
        Log.i("LiveTV", "EPG parse channels=${result.names.size} programmeChannels=${result.byChannel.size}")
        return result
    }

    private fun fixEndTimes(list: MutableList<EpgProgram>) {
        for (i in list.indices) {
            val program = list[i]
            val next = if (i + 1 < list.size) list[i + 1].startTime else 0L
            if (program.endTime <= program.startTime) {
                program.endTime = if (next > program.startTime) next else program.startTime + 30 * 60 * 1000L
            }
        }
    }

    private fun attr(parser: XmlPullParser, name: String): String {
        val value = parser.getAttributeValue(null, name)
        return value?.trim() ?: ""
    }

    private fun safeText(parser: XmlPullParser): String {
        // 不用 nextText()：标题/描述里可能含 <sub> 等标记，nextText() 遇到子元素会抛异常并丢弃整档节目
        val text = StringBuilder()
        try {
            var depth = 1
            while (depth > 0) {
                val event = parser.next()
                if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
                    parser.text?.let { text.append(it) }
                } else if (event == XmlPullParser.START_TAG) {
                    depth++
                } else if (event == XmlPullParser.END_TAG) {
                    depth--
                } else if (event == XmlPullParser.END_DOCUMENT) {
                    break
                }
            }
        } catch (_: Exception) {
        }
        return text.toString().trim()
    }

    private fun parseTime(text: String?): Long {
        if (text == null) return 0
        val value0 = text.trim()
        if (value0.isEmpty()) return 0
        val digits = DIGITS.matcher(value0)
        if (!digits.find()) return 0
        val value = digits.group(1) ?: return 0
        try {
            if (value.length == 10) return value.toLong() * 1000L
            if (value.length != 14) return 0
            val offset = OFFSET.matcher(value0.substring(digits.end()))
            if (offset.find()) {
                var zone = offset.group(1) ?: "+0000"
                if ("Z" == zone || "UTC" == zone || "GMT" == zone) zone = "+0000"
                zone = zone.replace(":", "")
                val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
                format.timeZone = TimeZone.getTimeZone("UTC")
                val date: Date? = format.parse("$value $zone")
                return date?.time ?: 0
            }
            val format = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            val date: Date? = format.parse(value)
            return date?.time ?: 0
        } catch (_: Exception) {
            return 0
        }
    }

    fun normalizeName(name: String?): String {
        if (name == null) return ""
        return name.trim().lowercase(Locale.ROOT).replace(" ", "").replace("-", "")
    }
}
