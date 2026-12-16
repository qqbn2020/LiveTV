package com.livetv

import android.content.Context
import android.content.SharedPreferences

import com.livetv.model.Channel
import com.livetv.model.LiveSource

import org.json.JSONArray

import java.util.HashSet

object Store {

    private const val NAME = "livetv"
    private const val KEY_SOURCES = "sources"
    private const val KEY_ACTIVE = "active"
    private const val KEY_FAV = "fav"
    private const val KEY_ASPECT = "aspect"
    private const val KEY_BUFFER = "buffer"
    private const val KEY_CROSS = "cross"
    private const val KEY_AUTOSTART = "autostart"
    private const val KEY_TIMESHIFT = "timeshift"
    private const val KEY_TIMESHIFT_WINDOW = "timeshift_window"
    private const val KEY_DECODE = "decode_mode"
    private const val KEY_PLAYER_ENGINE = "player_engine"
    private const val KEY_HIDDEN_GROUPS = "hidden_groups"
    private const val KEY_SHOW_HIDDEN = "show_hidden"
    private const val KEY_LAN = "lan_server"
    private const val KEY_DANMAKU = "danmaku"
    private const val KEY_RELOAD = "reload_token"

    private var preferences: SharedPreferences? = null

    fun init(context: Context) {
        if (preferences == null) {
            preferences = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        }
    }

    private fun sp(context: Context): SharedPreferences {
        init(context)
        return preferences!!
    }

    fun sources(context: Context): MutableList<LiveSource> {
        val items = ArrayList<LiveSource>()
        try {
            val array = JSONArray(sp(context).getString(KEY_SOURCES, "[]"))
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                if (obj != null) items.add(LiveSource.from(obj))
            }
        } catch (_: Exception) {
        }
        return items
    }

    fun saveSources(context: Context, items: List<LiveSource>) {
        val array = JSONArray()
        for (source in items) array.put(source.toJson())
        sp(context).edit().putString(KEY_SOURCES, array.toString()).apply()
    }

    fun activeIndex(context: Context): Int {
        val items = sources(context)
        if (items.isEmpty()) return -1
        var index = sp(context).getInt(KEY_ACTIVE, 0)
        if (index < 0 || index >= items.size) index = 0
        return index
    }

    fun setActive(context: Context, index: Int) {
        sp(context).edit().putInt(KEY_ACTIVE, index).apply()
    }

    fun activeSource(context: Context): LiveSource? {
        val items = sources(context)
        val index = activeIndex(context)
        return if (index < 0 || index >= items.size) null else items[index]
    }

    fun add(context: Context, source: LiveSource): Int {
        val items = sources(context)
        items.add(source)
        saveSources(context, items)
        if (items.size == 1) setActive(context, 0)
        return items.size - 1
    }

    fun update(context: Context, index: Int, source: LiveSource) {
        val items = sources(context)
        if (index < 0 || index >= items.size) return
        items[index] = source
        saveSources(context, items)
    }

    fun remove(context: Context, index: Int) {
        val items = sources(context)
        if (index < 0 || index >= items.size) return
        // 读取删除前的真实活动位置；不能调用 activeIndex()，它会把越界值钳到 0，
        // 导致无法判断删除项与活动项的相对位置，进而串台。
        val active = sp(context).getInt(KEY_ACTIVE, 0)
        items.removeAt(index)
        saveSources(context, items)
        if (items.isEmpty()) {
            setActive(context, -1)
        } else if (index < active) {
            // 删除项在活动项之前，活动项下标前移一位
            setActive(context, active - 1)
        } else if (index == active) {
            // 删除的正是活动项，顺延到同一位置的下一项（若已是末项则回到最后一项）
            setActive(context, minOf(active, items.size - 1))
        }
        // index > active 时活动项下标不变，无需写入
        bumpReload(context)
    }

    fun favorites(context: Context): MutableSet<String> {
        val stored = sp(context).getStringSet(KEY_FAV, HashSet()) ?: HashSet()
        return HashSet(stored)
    }

    fun isFavorite(context: Context, channel: Channel): Boolean {
        return favorites(context).contains(channel.key())
    }

    fun toggleFavorite(context: Context, channel: Channel) {
        val favorites = favorites(context)
        if (!favorites.remove(channel.key())) favorites.add(channel.key())
        sp(context).edit().putStringSet(KEY_FAV, favorites).apply()
    }

    private fun lastKey(source: LiveSource?): String {
        return "last_" + (source?.key() ?: "none")
    }

    fun lastChannel(context: Context, source: LiveSource?): String {
        return sp(context).getString(lastKey(source), "") ?: ""
    }

    fun saveLastChannel(context: Context, source: LiveSource?, channel: Channel?) {
        if (source == null || channel == null) return
        sp(context).edit().putString(lastKey(source), "${channel.group}|${channel.name}").apply()
    }

    fun aspect(context: Context): Int {
        return sp(context).getInt(KEY_ASPECT, 0)
    }

    fun setAspect(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_ASPECT, value).apply()
    }

    fun buffer(context: Context): Int {
        return sp(context).getInt(KEY_BUFFER, 8)
    }

    fun setBuffer(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_BUFFER, value).apply()
    }

    fun crossGroup(context: Context): Boolean {
        return sp(context).getBoolean(KEY_CROSS, true)
    }

    fun setCrossGroup(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_CROSS, value).apply()
    }

    fun autoStart(context: Context): Boolean {
        return sp(context).getBoolean(KEY_AUTOSTART, false)
    }

    fun setAutoStart(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_AUTOSTART, value).apply()
    }

    /** 直播时移：把 HLS 直播缓存到本地，支持暂停、回拖。 */
    fun timeshift(context: Context): Boolean {
        return sp(context).getBoolean(KEY_TIMESHIFT, true)
    }

    fun setTimeshift(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_TIMESHIFT, value).apply()
    }

    /** 时移窗口，单位分钟。 */
    fun timeshiftMinutes(context: Context): Int {
        return sp(context).getInt(KEY_TIMESHIFT_WINDOW, 10)
    }

    fun setTimeshiftMinutes(context: Context, minutes: Int) {
        sp(context).edit().putInt(KEY_TIMESHIFT_WINDOW, minutes).apply()
    }

    fun timeshiftWindow(context: Context): Long {
        return maxOf(1, timeshiftMinutes(context)) * 60000L
    }

    /** 解码方式：0 自动（硬解优先），1 优先软解。 */
    fun decodeMode(context: Context): Int {
        return sp(context).getInt(KEY_DECODE, 0)
    }

    fun setDecodeMode(context: Context, mode: Int) {
        sp(context).edit().putInt(KEY_DECODE, mode).apply()
    }

    /** 播放内核：0 ExoPlayer（默认），1 IJKPlayer，2 mpv。 */
    fun playerEngine(context: Context): Int {
        return sp(context).getInt(KEY_PLAYER_ENGINE, 0)
    }

    fun setPlayerEngine(context: Context, engine: Int) {
        sp(context).edit().putInt(KEY_PLAYER_ENGINE, engine).apply()
    }

    fun hiddenGroups(context: Context): MutableSet<String> {
        return HashSet(sp(context).getStringSet(KEY_HIDDEN_GROUPS, HashSet()) ?: HashSet())
    }

    fun setGroupHidden(context: Context, group: String, hidden: Boolean) {
        val groups = hiddenGroups(context)
        if (hidden) groups.add(group) else groups.remove(group)
        sp(context).edit().putStringSet(KEY_HIDDEN_GROUPS, groups).apply()
    }

    fun showHiddenGroups(context: Context): Boolean {
        return sp(context).getBoolean(KEY_SHOW_HIDDEN, false)
    }

    fun danmaku(context: Context): Boolean {
        return sp(context).getBoolean(KEY_DANMAKU, true)
    }

    fun setDanmaku(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_DANMAKU, value).apply()
    }

    fun lanServer(context: Context): Boolean {
        return sp(context).getBoolean(KEY_LAN, false)
    }

    fun setLanServer(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_LAN, value).apply()
    }

    fun setShowHiddenGroups(context: Context, value: Boolean) {
        sp(context).edit().putBoolean(KEY_SHOW_HIDDEN, value).apply()
    }

    fun bumpReload(context: Context) {
        sp(context).edit().putInt(KEY_RELOAD, reloadToken(context) + 1).apply()
    }

    fun reloadToken(context: Context): Int {
        return sp(context).getInt(KEY_RELOAD, 0)
    }
}
