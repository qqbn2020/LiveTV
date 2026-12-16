package com.livetv.model

import org.json.JSONObject

class LiveSource {

    var name: String = ""
    var url: String = ""
    var epg: String = ""
    var ua: String = ""

    constructor()

    constructor(name: String, url: String) {
        this.name = name
        this.url = url
        this.epg = ""
        this.ua = ""
    }

    fun toJson(): JSONObject {
        val obj = JSONObject()
        try {
            obj.put("name", name)
            obj.put("url", url)
            obj.put("epg", epg)
            obj.put("ua", ua)
        } catch (_: Exception) {
        }
        return obj
    }

    fun displayName(): String {
        return if (name.trim().isEmpty()) url else name
    }

    fun key(): String {
        return url.hashCode().toString()
    }

    fun copy(): LiveSource {
        val source = LiveSource()
        source.name = name
        source.url = url
        source.epg = epg
        source.ua = ua
        return source
    }

    companion object {

        fun from(obj: JSONObject): LiveSource {
            val source = LiveSource()
            source.name = obj.optString("name", "")
            source.url = obj.optString("url", "")
            source.epg = obj.optString("epg", "")
            source.ua = obj.optString("ua", "")
            return source
        }
    }
}
