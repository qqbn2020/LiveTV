package com.livetv.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

object Fmt {

    private val HOST = Pattern.compile("^(?:https?|rtmp|rtsp)://([^/]+)")

    fun time(millis: Long): String {
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
    }

    fun clock(millis: Long): String {
        return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(millis))
    }

    fun date(millis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(millis))
    }

    fun range(start: Long, end: Long): String {
        if (start <= 0) return ""
        return time(start) + "-" + time(end)
    }

    fun number(number: Int): String {
        return String.format(Locale.US, "%03d", number)
    }

    fun duration(millis: Long): String {
        val total = (if (millis < 0) 0L else millis) / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        if (hours > 0) return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    fun host(url: String?): String {
        if (url == null) return ""
        val matcher = HOST.matcher(url)
        return if (matcher.find()) matcher.group(1) else url
    }

    fun dayStart(millis: Long): Long {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = millis
        calendar[Calendar.HOUR_OF_DAY] = 0
        calendar[Calendar.MINUTE] = 0
        calendar[Calendar.SECOND] = 0
        calendar[Calendar.MILLISECOND] = 0
        return calendar.timeInMillis
    }

    fun dayAdd(millis: Long, days: Int): Long {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = millis
        calendar.add(Calendar.DAY_OF_YEAR, days)
        return calendar.timeInMillis
    }
}
