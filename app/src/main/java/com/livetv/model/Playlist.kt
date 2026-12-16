package com.livetv.model

class Playlist {

    val groups: MutableList<Group> = ArrayList()
    val children: MutableList<LiveSource> = ArrayList()
    val warnings: MutableList<String> = ArrayList()
    var epgUrl: String = ""

    fun group(name: String): Group {
        for (group in groups) {
            if (group.name == name) return group
        }
        val created = Group(name)
        groups.add(created)
        return created
    }

    fun isEmpty(): Boolean {
        for (group in groups) if (!group.isEmpty()) return false
        return true
    }

    fun channelCount(): Int {
        var count = 0
        for (group in groups) count += group.channels.size
        return count
    }

    fun allChannels(): List<Channel> {
        val channels = ArrayList<Channel>()
        for (group in groups) channels.addAll(group.channels)
        return channels
    }
}
