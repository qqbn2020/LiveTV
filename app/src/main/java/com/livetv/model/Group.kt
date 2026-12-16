package com.livetv.model

class Group(val name: String) {

    val channels: MutableList<Channel> = ArrayList()

    fun find(channelName: String): Channel? {
        for (i in channels.indices.reversed()) {
            val channel = channels[i]
            if (channel.name == channelName) return channel
        }
        return null
    }

    fun findOrCreate(channelName: String): Channel {
        val exist = find(channelName)
        if (exist != null) return exist
        val created = Channel(channelName)
        created.group = name
        channels.add(created)
        return created
    }

    fun isEmpty(): Boolean {
        return channels.isEmpty()
    }
}
