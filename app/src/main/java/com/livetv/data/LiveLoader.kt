package com.livetv.data

import android.content.Context

import com.livetv.model.Channel
import com.livetv.model.Group
import com.livetv.model.LiveSource
import com.livetv.model.Playlist
import com.livetv.net.Http
import com.livetv.parser.PlaylistParser

object LiveLoader {

    private const val MAX_DEPTH = 2

    @Throws(Exception::class)
    fun load(context: Context, source: LiveSource): Playlist {
        return load(context, source, 0)
    }

    @Throws(Exception::class)
    private fun load(context: Context, source: LiveSource, depth: Int): Playlist {
        if (source.url.trim().isEmpty()) throw Exception("empty source")
        val text = Http.string(context, source.url.trim(), source.ua, null)
        val playlist = PlaylistParser.parse(text, source.url)
        if (source.epg.trim().isNotEmpty()) playlist.epgUrl = source.epg.trim()
        if (playlist.children.isEmpty() || depth >= MAX_DEPTH) return playlist

        for (child in playlist.children) {
            try {
                val parsed = load(context, child, depth + 1)
                merge(playlist, parsed)
                for (warning in parsed.warnings) {
                    if (!playlist.warnings.contains(warning)) playlist.warnings.add(warning)
                }
                if (playlist.epgUrl.isEmpty()) playlist.epgUrl = parsed.epgUrl
            } catch (e: Exception) {
                playlist.warnings.add("子源加载失败：" + child.name)
            }
        }
        playlist.children.clear()
        return playlist
    }

    fun merge(target: Playlist, source: Playlist) {
        for (group in source.groups) {
            val merged = target.group(group.name)
            for (channel in group.channels) {
                val exist = merged.find(channel.name)
                if (exist == null) {
                    merged.channels.add(channel)
                } else {
                    for (url in channel.urls) exist.addUrl(url)
                    if (exist.tvgId.isEmpty()) exist.tvgId = channel.tvgId
                    if (exist.tvgName.isEmpty()) exist.tvgName = channel.tvgName
                    if (exist.ua.isEmpty()) exist.ua = channel.ua
                    if (exist.logo.isEmpty()) exist.logo = channel.logo
                    if (exist.danmaku.isEmpty()) exist.danmaku = channel.danmaku
                    if (exist.catchupSource.isEmpty()) {
                        exist.catchupSource = channel.catchupSource
                        exist.catchupType = channel.catchupType
                        exist.catchupReplace = channel.catchupReplace
                    }
                }
            }
        }
    }
}
