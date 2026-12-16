package com.livetv.parser

import com.livetv.model.Channel
import com.livetv.model.EpgProgram

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Matcher
import java.util.regex.Pattern

object CatchupUtil {

    private val TOKEN = Pattern.compile("(\\$?\\{[^}]*\\})")
    private val TAG = Pattern.compile("\\{([^}]+)\\}")

    fun build(channel: Channel?, program: EpgProgram?): String {
        if (channel == null || program == null || !channel.hasCatchup()) return ""
        var source = channel.catchupSource
        var matcher = TOKEN.matcher(source)
        while (matcher.find()) {
            val token = matcher.group(1) ?: break
            val value = value(token, program)
            source = source.replace(token, value)
            matcher = TOKEN.matcher(source)
        }
        if ("default".equals(channel.catchupType, ignoreCase = true)) return source
        return append(channel, source)
    }

    private fun append(channel: Channel, source: String): String {
        var url = channel.url()
        val replace = channel.catchupReplace
        if (replace.contains(",")) {
            val splits = replace.split(",", limit = 2)
            try {
                // 替换串里的 $ 必须转义，否则会被当作正则分组引用导致替换静默失效
                url = Pattern.compile(splits[0]).matcher(url).replaceAll(Matcher.quoteReplacement(splits[1]))
            } catch (_: Exception) {
            }
        }
        var result = source
        if (url.contains("?") && result.startsWith("?")) result = "&" + result.substring(1)
        return url + result
    }

    private fun value(token: String, program: EpgProgram): String {
        val matcher = TAG.matcher(token)
        if (!matcher.find()) return ""
        val tag = matcher.group(1) ?: return ""
        val paren = tag.indexOf(')')
        if (tag.startsWith("(b") && paren >= 0) return format(program.startTime, tag.substring(paren + 1))
        if (tag.startsWith("(e") && paren >= 0) return format(program.endTime, tag.substring(paren + 1))
        if (tag == "utc") return format(program.startTime, "yyyyMMddHHmmss|UTC")
        if (tag == "utcend") return format(program.endTime, "yyyyMMddHHmmss|UTC")
        if (tag.startsWith("utcend:")) return (program.endTime / 1000).toString()
        if (tag.startsWith("utc:")) return (program.startTime / 1000).toString()
        if (tag == "timestamp") return (program.startTime / 1000).toString()
        if (tag == "date") return format(program.startTime, "yyyyMMdd")
        if (tag == "enddate") return format(program.endTime, "yyyyMMdd")
        return ""
    }

    private fun format(millis: Long, pattern: String): String {
        var format = pattern
        val utc = format.endsWith("|UTC")
        if (utc) format = format.substring(0, format.length - 4)
        try {
            val simple = SimpleDateFormat(format, Locale.US)
            if (utc) simple.timeZone = TimeZone.getTimeZone("UTC")
            return simple.format(Date(millis))
        } catch (_: Exception) {
            return ""
        }
    }
}
