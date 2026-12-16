package com.livetv.net

import android.content.Context
import android.net.Uri

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream

object Http {

    const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private const val TIMEOUT = 20000
    private const val MAX_BYTES = 32 * 1024 * 1024

    @Throws(IOException::class)
    fun string(context: Context, url: String, ua: String?, headers: Map<String, String>?): String {
        val data = bytes(context, url, ua, headers)
        var text = decode(data)
        // UTF-8 BOM 会让 trim()/startsWith("{") 判断失效，统一去掉
        if (text.isNotEmpty() && text[0] == '\uFEFF') text = text.substring(1)
        return text
    }

    private fun decode(data: ByteArray): String {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString()
        } catch (_: CharacterCodingException) {
        }
        try {
            return Charset.forName("GB18030").newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString()
        } catch (_: Exception) {
        }
        return String(data, StandardCharsets.UTF_8)
    }

    @Throws(IOException::class)
    fun bytes(context: Context, url: String?, ua: String?, headers: Map<String, String>?): ByteArray {
        if (url == null || url.trim().isEmpty()) throw IOException("empty url")
        val target = url.trim()
        if (target.startsWith("content://")) {
            val input = context.contentResolver.openInputStream(Uri.parse(target))
                ?: throw IOException("cannot open $target")
            try {
                return read(input)
            } finally {
                close(input)
            }
        }
        if (target.startsWith("file://")) {
            val path = Uri.parse(target).path ?: throw IOException("invalid file uri: $target")
            return read(FileInputStream(File(path)))
        }
        if (target.startsWith("/")) {
            return read(FileInputStream(File(target)))
        }
        return readNetwork(target, ua, headers)
    }

    @Throws(IOException::class)
    private fun readNetwork(url: String, ua: String?, headers: Map<String, String>?): ByteArray {
        var connection: HttpURLConnection? = null
        try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = TIMEOUT
            connection.readTimeout = TIMEOUT
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", if (ua.isNullOrEmpty()) DEFAULT_UA else ua)
            connection.setRequestProperty("Accept-Encoding", "gzip")
            if (headers != null) {
                for ((key, value) in headers) {
                    connection.setRequestProperty(key, value)
                }
            }
            val code = connection.responseCode
            if (code >= 400) throw IOException("HTTP $code $url")
            val input = connection.inputStream
            try {
                val data = read(input)
                return maybeGunzip(data)
            } finally {
                close(input)
            }
        } finally {
            connection?.disconnect()
        }
    }

    @Throws(IOException::class)
    private fun maybeGunzip(data: ByteArray): ByteArray {
        if (data.size < 2 || !(data[0] == 0x1F.toByte() && data[1] == 0x8B.toByte())) return data
        val gzip = GZIPInputStream(ByteArrayInputStream(data))
        try {
            return read(gzip, MAX_BYTES)
        } finally {
            close(gzip)
        }
    }

    @Throws(IOException::class)
    fun read(input: InputStream): ByteArray {
        return read(input, MAX_BYTES)
    }

    @Throws(IOException::class)
    private fun read(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val length = input.read(buffer)
            if (length == -1) break
            total += length
            if (total > maxBytes) throw IOException("content too large (> $maxBytes bytes)")
            output.write(buffer, 0, length)
        }
        return output.toByteArray()
    }

    private fun close(input: InputStream?) {
        try {
            input?.close()
        } catch (_: IOException) {
        }
    }
}
