package com.livetv.player

import android.content.Context

import com.livetv.net.Http

import org.json.JSONArray
import org.json.JSONObject

import java.util.regex.Pattern

/**
 * 弹幕数据加载：支持 B 站风格 XML（<d p="秒,...">文本</d>）以及
 * JSON（[{"time":秒,"text":"..."}] / B 站 {"elems":[{"progress":毫秒,"content":"..."}]}）。
 */
object DanmakuRepository {

    private val XML_ITEM = Pattern.compile("<d\\s+p=\"([^\"]*)\"[^>]*>(.*?)</d>", Pattern.DOTALL)

    @Throws(Exception::class)
    fun load(context: Context, url: String, ua: String?, headers: Map<String, String>?): List<DanmakuItem> {
        val text = Http.string(context, url, ua, headers)
        val items = ArrayList<DanmakuItem>()
        if (text.trim().startsWith("<")) xml(text, items) else json(text, items)
        items.sortBy { it.timeMs }
        return items
    }

    private fun xml(text: String, items: MutableList<DanmakuItem>) {
        val matcher = XML_ITEM.matcher(text)
        while (matcher.find()) {
            val p = matcher.group(1) ?: ""
            val content = unescape((matcher.group(2) ?: "").replace(Regex("<[^>]+>"), ""))
            var seconds = 0.0
            try {
                seconds = p.split(",")[0].toDouble()
            } catch (_: Exception) {
            }
            if (content.trim().isNotEmpty()) items.add(DanmakuItem((seconds * 1000).toLong(), content.trim()))
        }
    }

    private fun json(text: String, items: MutableList<DanmakuItem>) {
        try {
            val trimmed = text.trim()
            val array = if (trimmed.startsWith("[")) JSONArray(trimmed) else null
            if (array != null) {
                for (i in 0 until array.length()) addJson(items, array.optJSONObject(i))
                return
            }
            val root = JSONObject(trimmed)
            val elems = root.optJSONArray("elems")
            if (elems != null) {
                for (i in 0 until elems.length()) addJson(items, elems.optJSONObject(i))
                return
            }
            val list = root.optJSONArray("danmaku")
            if (list != null) for (i in 0 until list.length()) addJson(items, list.optJSONObject(i))
        } catch (_: Exception) {
        }
    }

    private fun addJson(items: MutableList<DanmakuItem>, obj: JSONObject?) {
        if (obj == null) return
        val time = if (obj.has("progress")) obj.optLong("progress") else (obj.optDouble("time", 0.0) * 1000).toLong()
        val text = obj.optString("content", obj.optString("text", obj.optString("m", "")))
        if (text.trim().isNotEmpty()) items.add(DanmakuItem(maxOf(0L, time), text.trim()))
    }

    private fun unescape(text: String): String {
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&amp;", "&")
    }
}
