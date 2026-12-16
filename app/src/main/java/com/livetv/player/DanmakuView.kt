package com.livetv.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** 轻量滚动弹幕层：按播放位置把弹幕从右向左滚动，不依赖第三方库。 */
class DanmakuView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val items: MutableList<DanmakuItem> = ArrayList()
    private var first = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private var positionMs = 0L
    private var active = false

    init {
        val density = context.resources.displayMetrics.density
        paint.textSize = 15 * density
        paint.color = Color.WHITE
        stroke.textSize = 15 * density
        stroke.color = 0xCC000000.toInt()
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = 2 * density
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun setItems(list: List<DanmakuItem>?) {
        items.clear()
        first = 0
        if (list != null) items.addAll(list)
        invalidate()
    }

    fun clear() {
        items.clear()
        first = 0
        active = false
        invalidate()
    }

    fun setPosition(positionMs: Long) {
        this.positionMs = positionMs
        while (first < items.size && positionMs - items[first].timeMs > LIFE_MS) first++
        if (first > 0 && first == items.size) {
            items.clear()
            first = 0
        } else if (first > 64) {
            items.subList(0, first).clear()
            first = 0
        }
        if (active && items.isNotEmpty()) invalidate()
    }

    fun setActive(active: Boolean) {
        this.active = active
        if (!active) items.clear()
        invalidate()
    }

    fun hasItems(): Boolean {
        return items.isNotEmpty()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!active || items.isEmpty()) return
        val width = width.toFloat()
        val density = resources.displayMetrics.density
        val top = 96 * density
        var drawing = false
        var row = 0
        for (i in first until items.size) {
            val item = items[i]
            val age = positionMs - item.timeMs
            if (age < 0) break
            if (age > LIFE_MS) continue
            val textWidth = paint.measureText(item.text)
            val travel = width + textWidth
            val x = width - travel * age / LIFE_MS
            if (x > width) continue
            val y = top + (row++ % ROWS) * 32 * density
            var alpha = 255
            if (age > LIFE_MS - 400) alpha = (255 * (LIFE_MS - age) / 400).toInt()
            paint.alpha = alpha
            stroke.alpha = alpha
            canvas.drawText(item.text, x, y, stroke)
            canvas.drawText(item.text, x, y, paint)
            drawing = true
        }
        if (drawing) postInvalidateDelayed(50)
    }

    companion object {

        private const val LIFE_MS = 7000L
        private const val ROWS = 8
    }
}
