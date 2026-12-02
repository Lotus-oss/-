package com.example.macrolock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.widget.FrameLayout

/** 위아래 가는 선과 가운데 홈이 있는 게임 자막 띠 */
class AiFrame(ctx: Context) : FrameLayout(ctx) {
    private val bg = Paint().apply { color = 0xE6000000.toInt() }
    private val line = Paint().apply { color = 0xFFD0D0D0.toInt() }
    private fun dpf(v: Float) = v * resources.displayMetrics.density

    init { setWillNotDraw(false) }

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        val w = width.toFloat()
        val h = height.toFloat()
        val t = dpf(1.5f)
        c.drawRect(0f, 0f, w, t, line)
        c.drawRect(0f, h - t, w, h, line)
        val nw = dpf(30f)
        val nh = dpf(4f)
        val cx = w / 2f
        c.drawRect(cx - nw / 2, 0f, cx + nw / 2, nh, line)
        c.drawRect(cx - nw / 2, h - nh, cx + nw / 2, h, line)
        val e = dpf(9f)
        c.drawRect(0f, 0f, t, e, line)
        c.drawRect(0f, h - e, t, h, line)
        c.drawRect(w - t, 0f, w, e, line)
        c.drawRect(w - t, h - e, w, h, line)
    }
}

/** 노이즈가 낀 검은 해 모양 초상 (직접 그린 그림) */
class PortraitView(ctx: Context) : View(ctx) {
    private var bmp: Bitmap? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        bmp = if (w > 0 && h > 0) make(w, h) else null
    }

    private fun make(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val wf = w.toFloat()
        val hf = h.toFloat()
        p.shader = LinearGradient(0f, 0f, 0f, hf, 0xFF8C846B.toInt(), 0xFF2A2823.toInt(), Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL
        c.drawRect(0f, 0f, wf, hf, p)
        p.shader = null

        val cx = wf * 0.5f
        val cy = hf * 0.36f
        // 빛줄기
        p.style = Paint.Style.STROKE
        p.strokeWidth = maxOf(1f, wf / 70f)
        p.color = 0x55F2E6BF
        for (i in 0 until 36) {
            val a = Math.PI * 2 * i / 36
            c.drawLine(cx, cy, cx + (Math.cos(a) * wf).toFloat(), cy + (Math.sin(a) * wf).toFloat(), p)
        }
        // 산
        p.style = Paint.Style.FILL
        p.color = 0xCC1A1813.toInt()
        c.drawPath(Path().apply {
            moveTo(-wf * 0.1f, hf); lineTo(cx, hf * 0.52f); lineTo(wf * 1.1f, hf); close()
        }, p)
        // 후광과 검은 해
        p.shader = RadialGradient(cx, cy, wf * 0.34f, 0x88FFE9A8.toInt(), 0x00FFE9A8, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, wf * 0.34f, p)
        p.shader = null
        p.color = 0xFF0B0A08.toInt()
        c.drawCircle(cx, cy, wf * 0.13f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = maxOf(1f, wf / 90f)
        p.color = 0xAAFFE9A8.toInt()
        c.drawCircle(cx, cy, wf * 0.13f, p)
        // 노이즈
        val rnd = java.util.Random(11)
        p.style = Paint.Style.FILL
        val n = (w * h) / 5
        for (i in 0 until n) {
            val x = rnd.nextInt(w).toFloat()
            val y = rnd.nextInt(h).toFloat()
            val v = 120 + rnd.nextInt(135)
            p.color = Color.argb(28 + rnd.nextInt(40), v, v, (v * 0.9f).toInt())
            c.drawRect(x, y, x + 1f, y + 1f, p)
        }
        // 주사선
        p.color = 0x22000000
        var y = 0f
        while (y < hf) { c.drawRect(0f, y, wf, y + 1f, p); y += 3f }
        return b
    }

    override fun onDraw(c: Canvas) {
        bmp?.let { c.drawBitmap(it, 0f, 0f, null) }
        val w = width.toFloat()
        val h = height.toFloat()
        border.strokeWidth = w * 0.035f
        border.color = 0xFFC9C9C9.toInt()
        val s = border.strokeWidth / 2
        c.drawRect(s, s, w - s, h - s, border)
        border.strokeWidth = 1f
        border.color = 0xFF3A3A3A.toInt()
        c.drawRect(w * 0.05f, h * 0.05f, w * 0.95f, h * 0.95f, border)
    }
}
