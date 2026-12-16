package com.livetv.player

import android.view.View

/**
 * 播放内核抽象。ExoPlayer / IJK / mpv 各自实现，PlayerController 作为门面，
 * 负责线路降级、DVR 时移、生命周期等与内核无关的逻辑。
 */
interface PlayerEngine {

    interface Callback {
        fun onPrepared()

        fun onPlayingChanged(playing: Boolean)

        fun onError(message: String?)
    }

    /** 渲染视图，由控制器加入界面容器。 */
    fun view(): View

    /** 异步准备播放。ua / headers 用于带鉴权的直播源。 */
    fun prepare(url: String, ua: String?, headers: Map<String, String>?)

    fun setPlayWhenReady(play: Boolean)

    fun stop()

    fun release()

    fun isPlaying(): Boolean

    fun isSeekable(): Boolean

    fun duration(): Long

    fun position(): Long

    fun seekTo(positionMs: Long)

    fun setAspect(aspect: Int)

    fun setSpeed(speed: Float)

    fun setVolume(volume: Float)

    fun name(): String
}
