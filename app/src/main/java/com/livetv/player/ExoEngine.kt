package com.livetv.player

import android.content.Context
import android.net.Uri
import android.view.View

import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.rtmp.RtmpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

import com.livetv.Store
import com.livetv.net.Http

/** 基于 Media3 ExoPlayer 的内核。 */
class ExoEngine(context: Context, private val callback: PlayerEngine.Callback) : PlayerEngine {

    private val appContext: Context = context.applicationContext
    private val player: ExoPlayer
    private val playerView: PlayerView

    init {
        val seconds = maxOf(2, Store.buffer(context))
        val min = maxOf(4000, seconds * 1000 / 2)
        val max = minOf(60000, maxOf(min + 6000, seconds * 1000 * 3))
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(min, max, minOf(2000, min), minOf(3000, min))
            .build()
        val renderers = DefaultRenderersFactory(appContext).setEnableDecoderFallback(true)
        if (Store.decodeMode(appContext) == 1) renderers.setMediaCodecSelector(PREFER_SOFTWARE)
        player = ExoPlayer.Builder(appContext)
            .setRenderersFactory(renderers)
            .setLoadControl(loadControl)
            .build()
        playerView = PlayerView(context)
        playerView.useController = false
        // 不显示 Media3 自带缓冲圈，播放界面只保留视频画面。
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        playerView.player = player
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                callback.onPlayingChanged(isPlaying)
            }

            override fun onPlayerError(error: PlaybackException) {
                callback.onError(error.errorCodeName)
            }
        })
    }

    override fun view(): View {
        return playerView
    }

    override fun prepare(url: String, ua: String?, headers: Map<String, String>?) {
        val item = MediaItem.Builder().setUri(Uri.parse(url))
        val lower = url.lowercase()
        if (lower.contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        else if (lower.contains(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD)
        player.setMediaSource(buildSource(item.build(), url, ua, headers))
        player.prepare()
        player.playWhenReady = true
        callback.onPrepared()
    }

    private fun buildSource(item: MediaItem, url: String, ua: String?, headers: Map<String, String>?): MediaSource {
        if (url.startsWith("rtmp")) {
            return ProgressiveMediaSource.Factory(RtmpDataSource.Factory()).createMediaSource(item)
        }
        if (url.startsWith("rtsp")) {
            return RtspMediaSource.Factory().createMediaSource(item)
        }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(if (ua.isNullOrEmpty()) Http.DEFAULT_UA else ua)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)
            .setAllowCrossProtocolRedirects(true)
        if (!headers.isNullOrEmpty()) http.setDefaultRequestProperties(headers)
        val dataSource = DefaultDataSource.Factory(appContext, http)
        return DefaultMediaSourceFactory(appContext).setDataSourceFactory(dataSource).createMediaSource(item)
    }

    override fun setPlayWhenReady(play: Boolean) {
        player.playWhenReady = play
    }

    override fun stop() {
        player.stop()
    }

    override fun release() {
        playerView.player = null
        player.release()
    }

    override fun isPlaying(): Boolean {
        return player.isPlaying
    }

    override fun isSeekable(): Boolean {
        return player.isCurrentMediaItemSeekable && player.duration > 0
    }

    override fun duration(): Long {
        val duration = player.duration
        return if (duration < 0) 0 else duration
    }

    override fun position(): Long {
        val position = player.currentPosition
        return if (position < 0) 0 else position
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(maxOf(0L, minOf(duration(), positionMs)))
    }

    override fun setAspect(aspect: Int) {
        if (aspect == 1) playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
        else if (aspect == 2) playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    override fun setSpeed(speed: Float) {
        player.playbackParameters = PlaybackParameters(speed)
    }

    override fun setVolume(volume: Float) {
        player.volume = maxOf(0f, minOf(1f, volume))
    }

    override fun name(): String {
        return "ExoPlayer"
    }

    companion object {

        private val PREFER_SOFTWARE = object : MediaCodecSelector {
            @Throws(MediaCodecUtil.DecoderQueryException::class)
            override fun getDecoderInfos(
                mimeType: String,
                requiresSecureDecoder: Boolean,
                requiresTunnelingDecoder: Boolean
            ): List<MediaCodecInfo> {
                val infos = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                if (!mimeType.startsWith("video/")) return infos
                return infos.sortedWith(compareBy { !it.softwareOnly })
            }
        }
    }
}
