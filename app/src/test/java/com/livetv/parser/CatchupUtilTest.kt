package com.livetv.parser

import com.livetv.model.Channel
import com.livetv.model.EpgProgram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

import java.util.TimeZone

/**
 * CatchupUtil 纯 JVM 单测：覆盖模板替换、时区与 catchup-replace 的 $ 转义。
 */
class CatchupUtilTest {

    private fun channel(type: String, source: String, replace: String): Channel {
        val channel = Channel("测试频道")
        channel.addUrl("http://example.com/live.m3u8")
        channel.catchupType = type
        channel.catchupSource = source
        channel.catchupReplace = replace
        return channel
    }

    @Test
    fun defaultMode_returnsSourceWithTemplateResolved() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val channel = channel("default", "http://x/{date}/{utc}.ts", "")
            val result = CatchupUtil.build(channel, EpgProgram("p", START, END))
            assertEquals("http://x/20231114/20231114221320.ts", result)
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test
    fun dollarPrefixedToken_isResolved() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val channel = channel("default", "http://x/${'$'}{utc}.ts", "")
            val result = CatchupUtil.build(channel, EpgProgram("p", START, END))
            assertEquals("http://x/20231114221320.ts", result)
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test
    fun timestampToken_isUnixSeconds() {
        val channel = channel("default", "http://x/?t={timestamp}", "")
        val result = CatchupUtil.build(channel, EpgProgram("p", START, END))
        assertEquals("http://x/?t=" + (START / 1000), result)
    }

    @Test
    fun appendMode_appendsSourceToUrl() {
        val channel = channel("append", "?start={timestamp}", "")
        val result = CatchupUtil.build(channel, EpgProgram("p", START, END))
        assertTrue(result.startsWith("http://example.com/live.m3u8?start="))
    }

    @Test
    fun appendMode_usesAmpersandWhenUrlHasQuery() {
        val channel = channel("append", "?start=1", "")
        channel.urls.clear()
        channel.addUrl("http://example.com/live.m3u8?token=abc")
        val result = CatchupUtil.build(channel, EpgProgram("p", START, END))
        assertEquals("http://example.com/live.m3u8?token=abc&start=1", result)
    }

    @Test
    fun replaceWithDollar_doesNotThrowAndIsLiteral() {
        // 替换串含 $ 时必须按字面处理，不能被当作正则分组引用
        val channel = channel("append", "?start=1", "live\\.m3u8,new${'$'}file.m3u8")
        val result = CatchupUtil.build(channel, EpgProgram("p", START, END))
        assertTrue(result.contains("new${'$'}file.m3u8"))
    }

    @Test
    fun noCatchup_returnsEmpty() {
        val channel = Channel("no")
        assertEquals("", CatchupUtil.build(channel, EpgProgram("p", START, END)))
    }

    @Test
    fun endTokens_resolveToEndTime() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val channel = channel("default", "http://x/{enddate}/{utcend}.ts", "")
            val result = CatchupUtil.build(channel, EpgProgram("p", START, END))
            assertEquals("http://x/20231114/20231114231320.ts", result)
        } finally {
            TimeZone.setDefault(before)
        }
    }

    companion object {

        private const val START = 1700000000000L // 2023-11-14 22:13:20 UTC
        private const val END = START + 3600_000L
    }
}
