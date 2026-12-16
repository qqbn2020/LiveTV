package com.livetv.data

import android.content.Context
import android.util.Log

import com.livetv.model.Channel
import com.livetv.model.EpgProgram
import com.livetv.net.Http
import com.livetv.parser.EpgParser
import com.livetv.util.Fmt

import java.io.IOException

object EpgRepository {

    private const val TTL = 60 * 60 * 1000L
    private const val MAX_CACHE_ENTRIES = 64

    private val CACHE = object : LinkedHashMap<String, Cache>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cache>): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    private class Cache(val result: EpgParser.Result) {
        val time: Long = System.currentTimeMillis()
    }

    fun load(context: Context, epgUrl: String?, channels: List<Channel>?): Boolean {
        if (epgUrl == null || epgUrl.trim().isEmpty() || channels == null || channels.isEmpty()) return false
        val merged = EpgParser.Result()
        var success = 0
        for (offset in -1..1) {
            val url = urlFor(epgUrl.trim(), offset)
            try {
                val result = fetch(context, url)
                merge(merged, result)
                success++
            } catch (e: Exception) {
                Log.w("LiveTV", "EPG fetch failed $url", e)
            }
        }
        Log.i("LiveTV", "EPG load success=$success channels=${merged.byChannel.size} names=${merged.names.size}")
        if (success == 0) return false
        bind(channels, merged)
        var bound = 0
        for (channel in channels) if (!channel.programs.isEmpty()) bound++
        Log.i("LiveTV", "EPG bound channels=$bound/${channels.size}")
        return true
    }

    @Throws(Exception::class)
    private fun fetch(context: Context, url: String): EpgParser.Result {
        // 整段加锁：避免并发刷新时重复下载同一 URL，也避免缓存对象被并发替换
        synchronized(CACHE) {
            val cache = CACHE[url]
            if (cache != null && System.currentTimeMillis() - cache.time < TTL) return cache.result
            val text = Http.string(context, url, null, null)
            val result = EpgParser.parse(text)
            if (result.byChannel.isEmpty() && result.names.isEmpty()) throw IOException("empty epg: $url")
            CACHE[url] = Cache(result)
            return result
        }
    }

    private fun urlFor(url: String, offset: Int): String {
        val day = Fmt.dayAdd(Fmt.dayStart(System.currentTimeMillis()), offset)
        return url.replace("{date}", Fmt.date(day))
    }

    private fun merge(target: EpgParser.Result, source: EpgParser.Result) {
        for ((key, value) in source.byChannel) {
            val list = target.byChannel.getOrPut(key) { ArrayList() }
            list.addAll(value)
        }
        for ((key, value) in source.names) {
            val list = target.names.getOrPut(key) { ArrayList() }
            for (name in value) if (!list.contains(name)) list.add(name)
        }
    }

    private fun bind(channels: List<Channel>, result: EpgParser.Result) {
        // 复制后再去重，避免 dedupe() 修改 CACHE 中的对象造成缓存污染
        val safe = EpgParser.Result()
        for ((key, value) in result.byChannel) {
            val copy = ArrayList<EpgProgram>()
            for (program in value) copy.add(program.copy())
            dedupe(copy)
            safe.byChannel[key] = copy
        }
        safe.names.putAll(result.names)
        for (channel in channels) {
            val programs = find(channel, safe, channels.size)
            channel.programs.clear()
            if (programs != null) channel.programs.addAll(programs)
        }
    }

    private fun find(channel: Channel, result: EpgParser.Result, channelCount: Int): List<EpgProgram>? {
        if (channel.tvgId.isNotEmpty()) {
            val list = result.byChannel[channel.tvgId]
            if (!list.isNullOrEmpty()) return list
        }
        var list = byName(result, channel.tvgName)
        if (list != null) return list
        list = byName(result, channel.name)
        if (list != null) return list
        if (channelCount == 1 && result.byChannel.size == 1 && result.names.size <= 1) {
            val only = result.byChannel.values.first()
            if (only.isNotEmpty()) return only
        }
        return null
    }

    private fun byName(result: EpgParser.Result, name: String?): List<EpgProgram>? {
        if (name == null || name.trim().isEmpty()) return null
        val normalized = EpgParser.normalizeName(name)
        for ((key, value) in result.names) {
            for (display in value) {
                if (EpgParser.normalizeName(display) == normalized) {
                    val list = result.byChannel[key]
                    if (!list.isNullOrEmpty()) return list
                }
            }
        }
        val direct = result.byChannel[name]
        if (!direct.isNullOrEmpty()) return direct
        return null
    }

    private fun dedupe(list: MutableList<EpgProgram>) {
        list.sortBy { it.startTime }
        val unique = ArrayList<EpgProgram>()
        for (program in list) {
            val last = if (unique.isEmpty()) null else unique[unique.size - 1]
            if (last != null && program.startTime == last.startTime && program.title == last.title) {
                if (program.endTime > last.endTime) last.endTime = program.endTime
                continue
            }
            unique.add(program)
        }
        list.clear()
        list.addAll(unique)
    }

    fun clear() {
        synchronized(CACHE) {
            CACHE.clear()
        }
    }
}
