package com.livetv.model

class EpgProgram {

    var title: String = ""
    var desc: String = ""
    var startTime: Long = 0
    var endTime: Long = 0

    constructor()

    constructor(title: String, startTime: Long, endTime: Long) {
        this.title = title
        this.startTime = startTime
        this.endTime = endTime
    }

    fun isPlaying(): Boolean {
        val now = System.currentTimeMillis()
        return startTime <= now && endTime > now
    }

    fun copy(): EpgProgram {
        val copy = EpgProgram(title, startTime, endTime)
        copy.desc = desc
        return copy
    }

    fun isPast(): Boolean {
        return endTime <= System.currentTimeMillis()
    }

    fun isFuture(): Boolean {
        return startTime > System.currentTimeMillis()
    }
}
