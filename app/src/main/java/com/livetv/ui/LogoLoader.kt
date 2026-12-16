package com.livetv.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.widget.ImageView

import com.livetv.net.Http

import java.util.concurrent.Executors

/** 频道台标异步加载，带内存缓存与按目标尺寸降采样。 */
object LogoLoader {

    private val CACHE = LruCache<String, Bitmap>(40)
    private val POOL = Executors.newFixedThreadPool(3)
    private val MAIN = Handler(Looper.getMainLooper())

    fun load(view: ImageView, url: String?, ua: String?) {
        view.tag = url ?: ""
        if (url.isNullOrBlank()) {
            view.setImageDrawable(null)
            view.visibility = View.GONE
            return
        }
        val cached = CACHE.get(url)
        if (cached != null) {
            view.setImageBitmap(cached)
            view.visibility = View.VISIBLE
            return
        }
        view.setImageDrawable(null)
        view.visibility = View.VISIBLE
        val key = url
        POOL.execute {
            try {
                val data = Http.bytes(view.context.applicationContext, key, ua, null)
                val bitmap = decode(data, 96) ?: return@execute
                CACHE.put(key, bitmap)
                MAIN.post {
                    if (key == view.tag) {
                        view.setImageBitmap(bitmap)
                        view.visibility = View.VISIBLE
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun decode(data: ByteArray, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > target * 2 && bounds.outHeight / sample > target * 2) sample *= 2
        val options = BitmapFactory.Options()
        options.inSampleSize = sample
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }
}
