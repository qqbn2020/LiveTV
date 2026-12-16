package com.livetv.parser

import com.livetv.model.Channel
import com.livetv.model.Group
import com.livetv.model.Playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯 JVM 单测：分组/频道模型与去重、复制语义。 */
class ModelTest {

    @Test
    fun group_reusesSameNamedGroup() {
        val playlist = Playlist()
        val a = playlist.group("央视")
        val b = playlist.group("央视")
        assertSame(a, b)
        assertEquals(1, playlist.groups.size)
    }

    @Test
    fun findOrCreate_returnsSameChannelForDuplicateName() {
        val group = Group("央视")
        val c1 = group.findOrCreate("CCTV1")
        val c2 = group.findOrCreate("CCTV1")
        assertSame(c1, c2)
        assertEquals(1, group.channels.size)
    }

    @Test
    fun findOrCreate_setsGroupName() {
        val group = Group("央视")
        val channel = group.findOrCreate("CCTV1")
        assertEquals("央视", channel.group)
    }

    @Test
    fun addUrl_deduplicatesAndTrims() {
        val channel = Channel("x")
        channel.addUrl("  http://a  ")
        channel.addUrl("http://a")
        channel.addUrl("")
        assertEquals(1, channel.urls.size)
        assertEquals("http://a", channel.urls[0])
    }

    @Test
    fun channelUrl_fallsBackWhenIndexOutOfRange() {
        val channel = Channel("x")
        channel.addUrl("http://a")
        channel.addUrl("http://b")
        channel.lineIndex = 99
        assertEquals("http://a", channel.url())
    }

    @Test
    fun channelCopy_isIndependent() {
        val channel = Channel("x")
        channel.addUrl("http://a")
        channel.headers["Referer"] = "http://r"
        val copy = channel.copy("新分组")
        assertNotSame(channel, copy)
        assertEquals("新分组", copy.group)
        assertEquals(channel.urls, copy.urls)
        assertEquals(channel.headers, copy.headers)
        copy.addUrl("http://b")
        assertEquals(1, channel.urls.size)
    }

    @Test
    fun playlistEmpty_andCount() {
        val playlist = Playlist()
        assertTrue(playlist.isEmpty())
        val group = playlist.group("g")
        group.findOrCreate("ch")
        assertFalse(playlist.isEmpty())
        assertEquals(1, playlist.channelCount())
        assertEquals(1, playlist.allChannels().size)
    }
}
