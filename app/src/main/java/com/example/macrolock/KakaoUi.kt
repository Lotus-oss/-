package com.example.macrolock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

enum class KI { BACK, SEARCH, IMAGE, TRASH, DOWN }

/** 선으로 그린 아이콘 */
class KIcon(ctx: Context, private val type: KI, private var tint: Int = Color.WHITE) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun setTintColor(c: Int) { tint = c; invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.color = tint
        p.strokeWidth = w * 0.075f
        when (type) {
            KI.BACK -> c.drawPath(Path().apply {
                moveTo(w * 0.62f, h * 0.2f); lineTo(w * 0.36f, h * 0.5f); lineTo(w * 0.62f, h * 0.8f)
            }, p)
            KI.DOWN -> c.drawPath(Path().apply {
                moveTo(w * 0.28f, h * 0.4f); lineTo(w * 0.5f, h * 0.62f); lineTo(w * 0.72f, h * 0.4f)
            }, p)
            KI.SEARCH -> {
                c.drawCircle(w * 0.44f, h * 0.44f, w * 0.23f, p)
                c.drawLine(w * 0.61f, h * 0.61f, w * 0.8f, h * 0.8f, p)
            }
            KI.IMAGE -> {
                c.drawRoundRect(RectF(w * 0.16f, h * 0.2f, w * 0.84f, h * 0.8f), w * 0.1f, w * 0.1f, p)
                c.drawCircle(w * 0.36f, h * 0.4f, w * 0.055f, p)
                c.drawPath(Path().apply {
                    moveTo(w * 0.16f, h * 0.72f); lineTo(w * 0.42f, h * 0.5f)
                    lineTo(w * 0.56f, h * 0.64f); lineTo(w * 0.66f, h * 0.55f)
                    lineTo(w * 0.84f, h * 0.7f)
                }, p)
            }
            KI.TRASH -> {
                c.drawLine(w * 0.24f, h * 0.3f, w * 0.76f, h * 0.3f, p)
                c.drawPath(Path().apply {
                    moveTo(w * 0.42f, h * 0.3f); lineTo(w * 0.42f, h * 0.2f)
                    lineTo(w * 0.58f, h * 0.2f); lineTo(w * 0.58f, h * 0.3f)
                }, p)
                c.drawPath(Path().apply {
                    moveTo(w * 0.3f, h * 0.3f); lineTo(w * 0.34f, h * 0.8f)
                    lineTo(w * 0.66f, h * 0.8f); lineTo(w * 0.7f, h * 0.3f)
                }, p)
                c.drawLine(w * 0.45f, h * 0.42f, w * 0.46f, h * 0.68f, p)
                c.drawLine(w * 0.55f, h * 0.42f, w * 0.54f, h * 0.68f, p)
            }
        }
    }
}

/** 민트색 기본 프로필 (사람 모양) */
class AvatarView(ctx: Context, private val round: Boolean = false) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val clip = Path()
        val r = if (round) w / 2 else w * 0.36f
        clip.addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW)
        p.style = Paint.Style.FILL
        p.color = 0xFF6FD3C5.toInt()
        c.drawPath(clip, p)
        c.save()
        c.clipPath(clip)
        p.color = Color.WHITE
        c.drawCircle(w * 0.5f, h * 0.38f, w * 0.17f, p)
        c.drawOval(RectF(w * 0.2f, h * 0.62f, w * 0.8f, h * 1.2f), p)
        c.restore()
    }
}
