package com.livetv.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup

import com.livetv.Store
import com.livetv.model.Channel
import com.livetv.model.EpgProgram
import com.livetv.parser.CatchupUtil

/** 播放器门面：对外 API 保持不变，内部按需切换 ExoPlayer / IJK / mpv 内核。 */
class PlayerController(
    context: Context,
    private val container: ViewGroup,
    private val listener: Listener
) {

    interface Listener {
        fun onPlayingChanged(isPlaying: Boolean)

        fun onError(message: String?)
    }

    private val appContext: Context = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())

    private var engine: PlayerEngine
    private var engineType: Int
    private var channel: Channel? = null
    private var index = 0
    private var retry = 0
    private var released = false
    private var currentUrl = ""
    private var dvr: HlsDvr? = null
    private var generation = 0
    private var aspect = 0
    private var speed = 1f
    private var volume = 1f

    private val engineCallback = object : PlayerEngine.Callback {
        override fun onPrepared() {
        }

        override fun onPlayingChanged(playing: Boolean) {
            if (!released) listener.onPlayingChanged(playing)
        }

        override fun onError(message: String?) {
            if (!released) handleError(message)
        }
    }

    private val retryRunnable = Runnable { start() }

    init {
        engineType = Store.playerEngine(appContext)
        engine = buildEngine(engineType)
        container.removeAllViews()
        val view = engine.view()
        container.addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        applyAspect(Store.aspect(appContext))
    }

    private fun createEngine() {
        engineType = Store.playerEngine(appContext)
        engine = buildEngine(engineType)
        container.removeAllViews()
        val view = engine.view()
        container.addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        if (speed != 1f) engine.setSpeed(speed)
        if (volume != 1f) engine.setVolume(volume)
    }

    private fun buildEngine(type: Int): PlayerEngine {
        return when (type) {
            1 -> IjkEngine(appContext, engineCallback)
            2 -> MpvEngine(appContext, engineCallback)
            else -> ExoEngine(appContext, engineCallback)
        }
    }

    /** 切换内核：重建引擎、清空播放状态，由调用方重新 play。 */
    fun switchEngine(type: Int) {
        if (released || engineType == type) return
        handler.removeCallbacks(retryRunnable)
        generation++
        closeDvr()
        try {
            engine.stop()
        } catch (_: Exception) {
        }
        engine.release()
        createEngine()
        currentUrl = ""
    }

    fun engineType(): Int {
        return engineType
    }

    fun channel(): Channel? {
        return channel
    }

    fun play(channel: Channel) {
        this.channel = channel
        this.index = channel.lineIndex
        this.retry = 0
        handler.removeCallbacks(retryRunnable)
        start()
    }

    fun playCatchup(channel: Channel, program: EpgProgram) {
        val url = CatchupUtil.build(channel, program)
        if (url.isEmpty()) {
            listener.onError("该频道不支持回看")
            return
        }
        this.channel = null
        this.retry = 0
        handler.removeCallbacks(retryRunnable)
        startUrl(url, channel.ua, channel.headers)
    }

    fun playUrl(url: String, channel: Channel?) {
        this.channel = null
        this.retry = 0
        handler.removeCallbacks(retryRunnable)
        startUrl(url, channel?.ua ?: "", channel?.headers)
    }

    private fun start() {
        if (released) return
        val channel = this.channel ?: return
        if (channel.urls.isEmpty()) {
            listener.onError("没有可用的线路")
            return
        }
        if (index < 0 || index >= channel.urls.size) index = 0
        channel.lineIndex = index
        startUrl(channel.urls[index], channel.ua, channel.headers)
    }

    private fun startUrl(url: String, ua: String?, headers: Map<String, String>?) {
        if (url.trim().isEmpty()) {
            listener.onError("地址为空")
            return
        }
        currentUrl = url
        val gen = ++generation
        closeDvr()
        // 本地 DVR 时移依赖 ExoPlayer 的 EVENT 播放列表，其它内核直接连源
        val dvrEnabled = engineType == 0 && channel != null && Store.timeshift(appContext) && isHls(url)
        if (dvrEnabled) {
            Log.i("LiveTV", "dvr start url=$url")
            HlsDvr.open(appContext, url, ua, headers, Store.timeshiftWindow(appContext), object : HlsDvr.Listener {
                override fun onReady(dvr: HlsDvr, playlistUrl: String) {
                    handler.post {
                        if (released || gen != generation) {
                            dvr.close()
                            return@post
                        }
                        this@PlayerController.dvr = dvr
                        Log.i("LiveTV", "dvr ready playlist=$playlistUrl")
                        playMedia(playlistUrl, "", null)
                    }
                }

                override fun onFallback(dvr: HlsDvr, reason: String) {
                    handler.post {
                        if (released || gen != generation) {
                            dvr.close()
                            return@post
                        }
                        Log.i("LiveTV", "dvr fallback $reason")
                        dvr.close()
                        playMedia(url, ua, headers)
                    }
                }
            })
            return
        }
        playMedia(url, ua, headers)
    }

    private fun isHls(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("http://") || lower.startsWith("https://")) &&
            (lower.contains(".m3u8") || lower.contains("m3u8?"))
    }

    private fun playMedia(url: String, ua: String?, headers: Map<String, String>?) {
        Log.i("LiveTV", "play engine=${engine.name()} url=$url")
        try {
            engine.prepare(url, ua, headers)
        } catch (e: Exception) {
            listener.onError(e.message ?: "播放失败")
        }
    }

    private fun handleError(message: String?) {
        val channel = this.channel
        if (channel == null) {
            listener.onError(message)
            return
        }
        handler.removeCallbacks(retryRunnable)
        if (index + 1 < channel.urls.size) {
            index++
            channel.lineIndex = index
            retry = 0
            handler.postDelayed(retryRunnable, 1000)
            return
        }
        if (retry < 1) {
            retry++
            handler.postDelayed(retryRunnable, 1500)
            return
        }
        listener.onError(message)
    }

    fun pause() {
        engine.setPlayWhenReady(false)
    }

    fun resume() {
        engine.setPlayWhenReady(true)
    }

    fun isPlaying(): Boolean {
        return engine.isPlaying()
    }

    fun isDvr(): Boolean {
        return dvr != null
    }

    fun isSeekable(): Boolean {
        return engine.isSeekable()
    }

    fun duration(): Long {
        return engine.duration()
    }

    fun position(): Long {
        return engine.position()
    }

    fun seekTo(positionMs: Long) {
        if (!isSeekable()) return
        engine.seekTo(maxOf(0L, minOf(duration(), positionMs)))
    }

    fun seekBack(deltaMs: Long) {
        if (!isSeekable()) return
        seekTo(position() - deltaMs)
    }

    fun seekForward(deltaMs: Long) {
        if (!isSeekable()) return
        seekTo(position() + deltaMs)
    }

    fun seekToLive() {
        if (dvr == null) return
        val duration = duration()
        if (duration > 0) engine.seekTo(maxOf(0L, duration))
    }

    /** 画面比例：0 适应 / 1 拉伸 / 2 裁剪。 */
    fun applyAspect(aspect: Int) {
        this.aspect = aspect
        engine.setAspect(aspect)
    }

    fun setSpeed(value: Float) {
        speed = maxOf(0.25f, minOf(4f, value))
        engine.setSpeed(speed)
    }

    fun speed(): Float {
        return speed
    }

    fun setVolume(value: Float) {
        volume = maxOf(0f, minOf(1f, value))
        engine.setVolume(volume)
    }

    fun volume(): Float {
        return volume
    }

    /** 停止播放但保留内核实例，用于加载失败时清场。 */
    fun stop() {
        handler.removeCallbacks(retryRunnable)
        generation++
        closeDvr()
        engine.stop()
    }

    private fun closeDvr() {
        dvr?.close()
        dvr = null
    }

    fun hasChannel(): Boolean {
        return channel != null
    }

    fun currentUrl(): String {
        return currentUrl
    }

    fun release() {
        released = true
        generation++
        closeDvr()
        handler.removeCallbacks(retryRunnable)
        engine.release()
        container.removeAllViews()
    }

    companion object {

        /** 内核可用性检测放在独立对象，便于在无 native 库环境下降级。 */
        @JvmStatic
        fun available(type: Int): Boolean {
            return when (type) {
                1 -> IjkAvailable.get()
                2 -> MpvAvailable.get()
                else -> true
            }
        }

        private object IjkAvailable {
            fun get(): Boolean {
                return try {
                    Class.forName("tv.danmaku.ijk.media.player.IjkMediaPlayer")
                    true
                } catch (_: Throwable) {
                    false
                }
            }
        }

        private object MpvAvailable {
            fun get(): Boolean {
                return try {
                    Class.forName("dev.jdtech.mpv.MPVLib")
                    true
                } catch (_: Throwable) {
                    false
                }
            }
        }
    }
}
