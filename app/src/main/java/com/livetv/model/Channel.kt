package com.livetv.model

import java.util.concurrent.CopyOnWriteArrayList

class Channel {

    var name: String = ""
    var number: String = ""
    var tvgId: String = ""
    var tvgName: String = ""
    var logo: String = ""
    var danmaku: String = ""
    var ua: String = ""
    var group: String = ""
    var catchupType: String = ""
    var catchupSource: String = ""
    var catchupReplace: String = ""
    val urls: MutableList<String> = ArrayList()
    val headers: MutableMap<String, String> = HashMap()

    // EPG 在子线程写入、UI 线程读取，采用写时复制避免遍历时 ConcurrentModificationException
    val programs: MutableList<EpgProgram> = CopyOnWriteArrayList()
    var lineIndex: Int = 0

    constructor()

    constructor(name: String) {
        this.name = name
    }

    fun key(): String {
        return "$group|$name"
    }

    fun isEmpty(): Boolean {
        return name.trim().isEmpty()
    }

    fun hasCatchup(): Boolean {
        return catchupSource.trim().isNotEmpty()
    }

    fun url(): String {
        if (urls.isEmpty()) return ""
        var index = lineIndex
        if (index < 0 || index >= urls.size) index = 0
        return urls[index]
    }

    fun addUrl(url: String?) {
        if (url == null) return
        val value = url.trim()
        if (value.isEmpty() || urls.contains(value)) return
        urls.add(value)
    }

    fun now(): EpgProgram? {
        val now = System.currentTimeMillis()
        for (program in programs) {
            if (program.startTime <= now && program.endTime > now) return program
        }
        return null
    }

    fun next(): EpgProgram? {
        val now = System.currentTimeMillis()
        for (program in programs) {
            if (program.startTime > now) return program
        }
        return null
    }

    fun progress(): Int {
        val program = now() ?: return 0
        val total = program.endTime - program.startTime
        if (total <= 0) return 0
        val offset = System.currentTimeMillis() - program.startTime
        return (offset * 100 / total).coerceIn(0L, 100L).toInt()
    }

    fun copy(groupName: String): Channel {
        val channel = Channel()
        channel.name = name
        channel.number = number
        channel.tvgId = tvgId
        channel.tvgName = tvgName
        channel.logo = logo
        channel.danmaku = danmaku
        channel.ua = ua
        channel.group = groupName
        channel.catchupType = catchupType
        channel.catchupSource = catchupSource
        channel.catchupReplace = catchupReplace
        channel.urls.addAll(urls)
        channel.headers.putAll(headers)
        return channel
    }

    override fun toString(): String {
        return "$name (${urls.size})"
    }
}
