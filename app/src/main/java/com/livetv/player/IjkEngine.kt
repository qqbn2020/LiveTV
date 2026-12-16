package com.livetv.player

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.View

import com.livetv.Store
import com.livetv.net.Http

import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/** 基于 Bilibili IJKPlayer 的内核（FFmpeg 软解 / MediaCodec 硬解可切）。 */
class IjkEngine(context: Context, private val callback: PlayerEngine.Callback) : PlayerEngine {

    private val appContext: Context = context.applicationContext
    private val textureView: TextureView
    private val player: IjkMediaPlayer
    private val handler = Handler(Looper.getMainLooper())

    private var surface: Surface? = null
    private var videoWidth = 0
    private var videoHeight = 0
    private var aspect = 0
    private var released = false

    init {
        textureView = TextureView(context)
        player = IjkMediaPlayer()

        configureOptions()
        player.setOnPreparedListener(object : IMediaPlayer.OnPreparedListener {
            override fun onPrepared(mp: IMediaPlayer?) {
                if (!released) {
                    callback.onPrepared()
                    player.start()
                    callback.onPlayingChanged(true)
                }
            }
        })
        player.setOnErrorListener(object : IMediaPlayer.OnErrorListener {
            override fun onError(mp: IMediaPlayer?, what: Int, extra: Int): Boolean {
                if (!released) callback.onError("IJK 错误 $what/$extra")
                return true
            }
        })
        player.setOnCompletionListener(object : IMediaPlayer.OnCompletionListener {
            override fun onCompletion(mp: IMediaPlayer?) {
                if (!released) callback.onPlayingChanged(false)
            }
        })
        player.setOnVideoSizeChangedListener(object : IMediaPlayer.OnVideoSizeChangedListener {
            override fun onVideoSizeChanged(mp: IMediaPlayer?, width: Int, height: Int, sarNum: Int, sarDen: Int) {
                videoWidth = width
                videoHeight = height
                applyMatrix()
            }
        })
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                val created = Surface(texture)
                surface = created
                player.setSurface(created)
                applyMatrix()
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                applyMatrix()
            }

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                player.setSurface(null)
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
            }
        }
    }

    private fun configureOptions() {
        val soft = Store.decodeMode(appContext) == 1
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", if (soft) 0 else 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-auto-rotate", 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 1)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 0)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "infinite-buffer", 0)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "http-detect-range-support", 0)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "timeout", 15000L)
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "rtsp_flags", "prefer_tcp")
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter", 48)
        val seconds = maxOf(2, Store.buffer(appContext))
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "min pkt num", maxOf(4, seconds).toLong())
    }

    override fun view(): View {
        return textureView
    }

    override fun prepare(url: String, ua: String?, headers: Map<String, String>?) {
        val all = HashMap<String, String>()
        if (headers != null) all.putAll(headers)
        if (!all.containsKey("User-Agent")) {
            all["User-Agent"] = if (ua.isNullOrEmpty()) Http.DEFAULT_UA else ua
        }
        player.reset()
        try {
            player.setDataSource(url, all)
            player.prepareAsync()
        } catch (e: Exception) {
            callback.onError(e.message ?: "IJK 打开失败")
        }
    }

    override fun setPlayWhenReady(play: Boolean) {
        try {
            if (play) {
                if (!player.isPlaying) player.start()
            } else if (player.isPlaying) {
                player.pause()
                callback.onPlayingChanged(false)
            }
        } catch (_: Exception) {
        }
    }

    override fun stop() {
        try {
            player.stop()
        } catch (_: Exception) {
        }
    }

    override fun release() {
        released = true
        handler.removeCallbacksAndMessages(null)
        try {
            player.stop()
        } catch (_: Exception) {
        }
        player.release()
        surface?.release()
        surface = null
    }

    override fun isPlaying(): Boolean {
        return try {
            player.isPlaying
        } catch (_: Exception) {
            false
        }
    }

    override fun isSeekable(): Boolean {
        return duration() > 0
    }

    override fun duration(): Long {
        return try {
            val d = player.duration
            if (d < 0) 0 else d
        } catch (_: Exception) {
            0
        }
    }

    override fun position(): Long {
        return try {
            val p = player.currentPosition
            if (p < 0) 0 else p
        } catch (_: Exception) {
            0
        }
    }

    override fun seekTo(positionMs: Long) {
        if (!isSeekable()) return
        try {
            player.seekTo(maxOf(0L, minOf(duration(), positionMs)))
        } catch (_: Exception) {
        }
    }

    override fun setAspect(aspect: Int) {
        this.aspect = aspect
        applyMatrix()
    }

    private fun applyMatrix() {
        if (videoWidth <= 0 || videoHeight <= 0 || textureView.width <= 0 || textureView.height <= 0) return
        val matrix = Matrix()
        val sx = textureView.width.toFloat() / videoWidth
        val sy = textureView.height.toFloat() / videoHeight
        if (aspect == 1) {
            matrix.setScale(sx, sy)
        } else if (aspect == 2) {
            val scale = maxOf(sx, sy)
            matrix.setScale(scale, scale)
            matrix.postTranslate(
                (textureView.width - videoWidth * scale) / 2f,
                (textureView.height - videoHeight * scale) / 2f
            )
        } else {
            val scale = minOf(sx, sy)
            matrix.setScale(scale, scale)
            matrix.postTranslate(
                (textureView.width - videoWidth * scale) / 2f,
                (textureView.height - videoHeight * scale) / 2f
            )
        }
        textureView.setTransform(matrix)
    }

    override fun setSpeed(speed: Float) {
        try {
            player.setSpeed(speed)
        } catch (_: Exception) {
        }
    }

    override fun setVolume(volume: Float) {
        try {
            val v = maxOf(0f, minOf(1f, volume))
            player.setVolume(v, v)
        } catch (_: Exception) {
        }
    }

    override fun name(): String {
        return "IJKPlayer"
    }
}
