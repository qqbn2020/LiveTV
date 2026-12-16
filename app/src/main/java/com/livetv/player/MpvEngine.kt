package com.livetv.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.View

import com.livetv.Store
import com.livetv.net.Http

import java.util.Locale

import dev.jdtech.mpv.MPVLib

/** 基于 libmpv 的内核（FFmpeg 软解 + libass 字幕，命令式 API）。 */
class MpvEngine(context: Context, private val callback: PlayerEngine.Callback) : PlayerEngine, MPVLib.EventObserver {

    private val appContext: Context = context.applicationContext
    private val textureView: TextureView
    private val handler = Handler(Looper.getMainLooper())

    private var surface: Surface? = null
    private var released = false
    private var prepared = false

    // time-pos/duration 在文件刚加载时可能是 unavailable，此时读取会让 mpv 每帧打印
    // "property unavailable" 错误。只有当 observeProperty 回调真正送值后才认为可读。
    private var timePosReady = false
    private var durationReady = false
    private var watchLaterMs = -1L
    private var aspect = 0

    init {
        textureView = TextureView(context)

        try {
            MPVLib.create(appContext)
            MPVLib.init()
            MPVLib.setOptionString("vo", "gpu")
            MPVLib.setOptionString("hwdec", if (Store.decodeMode(appContext) == 1) "no" else "mediacodec")
            MPVLib.setOptionString("audio", "auto")
            MPVLib.setOptionString("Keep-open", "no")
            MPVLib.setOptionString("network-timeout", "15")
            MPVLib.setOptionString("cache-secs", maxOf(2, Store.buffer(appContext)).toString())
            // 直播时保持画面干净：关闭 mpv 自带 OSD/屏幕控制器，不叠加文件名、进度、时间。
            MPVLib.setOptionString("osd-level", "0")
            MPVLib.setOptionString("osc", "no")
            MPVLib.setOptionString("osd-bar", "no")
            MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            MPVLib.addObserver(this)
        } catch (e: Throwable) {
            callback.onError("mpv 初始化失败：" + (e.message ?: "未知错误"))
        }

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                val created = Surface(texture)
                surface = created
                try {
                    MPVLib.attachSurface(created)
                } catch (_: Throwable) {
                }
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
            }

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                try {
                    MPVLib.detachSurface()
                } catch (_: Throwable) {
                }
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
            }
        }
    }

    override fun view(): View {
        return textureView
    }

    override fun prepare(url: String, ua: String?, headers: Map<String, String>?) {
        prepared = false
        timePosReady = false
        durationReady = false
        try {
            val userAgent = if (ua.isNullOrEmpty()) Http.DEFAULT_UA else ua
            MPVLib.setOptionString("user-agent", userAgent)
            MPVLib.setOptionString("http-header-fields", if (headers == null) "" else joinHeaders(headers))
            MPVLib.setOptionString("network-timeout", "15")
            MPVLib.command(arrayOf("loadfile", url, "replace"))
            handler.postDelayed({
                if (!released && !prepared) {
                    callback.onPrepared()
                    prepared = true
                }
            }, 400)
        } catch (e: Throwable) {
            callback.onError(e.message ?: "mpv 打开失败")
        }
    }

    private fun joinHeaders(headers: Map<String, String>): String {
        val sb = StringBuilder()
        for ((key, value) in headers) {
            if (sb.isNotEmpty()) sb.append(", ")
            sb.append(key).append(": ").append(value)
        }
        return sb.toString()
    }

    override fun setPlayWhenReady(play: Boolean) {
        try {
            MPVLib.command(arrayOf("set", "pause", if (play) "no" else "yes"))
            callback.onPlayingChanged(play)
        } catch (_: Throwable) {
        }
    }

    override fun stop() {
        try {
            MPVLib.command(arrayOf("stop"))
        } catch (_: Throwable) {
        }
    }

    override fun release() {
        released = true
        handler.removeCallbacksAndMessages(null)
        try {
            MPVLib.removeObserver(this)
            MPVLib.detachSurface()
            MPVLib.destroy()
        } catch (_: Throwable) {
        }
        surface?.release()
        surface = null
    }

    override fun isPlaying(): Boolean {
        if (!prepared) return false
        val paused = MPVLib.getPropertyBoolean("pause")
        return paused?.let { !it } ?: false
    }

    override fun isSeekable(): Boolean {
        return duration() > 0
    }

    override fun duration(): Long {
        if (!prepared || !durationReady) return 0
        val d = MPVLib.getPropertyDouble("duration")
        return if (d == null || d < 0) 0 else (d * 1000).toLong()
    }

    override fun position(): Long {
        if (!prepared || !timePosReady) return 0
        val p = MPVLib.getPropertyDouble("time-pos")
        return if (p == null || p < 0) 0 else (p * 1000).toLong()
    }

    override fun seekTo(positionMs: Long) {
        if (!isSeekable()) return
        try {
            val seconds = positionMs / 1000.0
            MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.3f", seconds), "absolute+exact"))
        } catch (_: Throwable) {
        }
    }

    override fun setAspect(aspect: Int) {
        this.aspect = aspect
        try {
            val value = if (aspect == 1 || aspect == 2) "16:9" else "auto"
            MPVLib.setOptionString("video-aspect-override", value)
        } catch (_: Throwable) {
        }
    }

    override fun setSpeed(speed: Float) {
        try {
            MPVLib.setPropertyDouble("speed", speed.toDouble())
        } catch (_: Throwable) {
        }
    }

    override fun setVolume(volume: Float) {
        try {
            MPVLib.setPropertyInt("volume", Math.round(maxOf(0f, minOf(1f, volume)) * 100))
        } catch (_: Throwable) {
        }
    }

    override fun name(): String {
        return "mpv"
    }

    override fun eventProperty(property: String) {
    }

    override fun eventProperty(property: String, value: Long) {
    }

    override fun eventProperty(property: String, value: Double) {
        // 属性真正送值时才标记可读，避免加载窗口期反复读取导致 mpv 刷 "property unavailable" 错误
        if ("time-pos" == property) timePosReady = true
        else if ("duration" == property) durationReady = true
    }

    override fun eventProperty(property: String, value: Boolean) {
        if ("pause" == property && !released) {
            handler.post {
                if (!released) callback.onPlayingChanged(!value)
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
    }

    override fun endFile(reason: Int, error: Int) {
        if (!released && reason == MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR) {
            handler.post {
                if (!released) callback.onError("mpv 播放失败")
            }
        }
    }

    override fun event(eventId: Int) {
        if (eventId == MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED && !released) {
            handler.post {
                if (released) return@post
                prepared = true
                callback.onPrepared()
                if (watchLaterMs > 0) {
                    val target = watchLaterMs
                    watchLaterMs = -1
                    seekTo(target)
                }
            }
        }
    }
}
