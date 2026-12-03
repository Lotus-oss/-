package com.example.macrolock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

enum class KI { BACK, SEARCH, IMAGE, TRASH, DOWN, HELP, GEAR, CHAT, HASH, AT, MORE }

/** 선으로 그린 아이콘 */
class KIcon(ctx: Context, private val type: KI, private var tint: Int = Color.WHITE) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        style = Paint.Style.FILL
    }

    fun setTintColor(c: Int) { tint = c; invalidate() }

    private fun glyph(c: Canvas, s: String, size: Float) {
        tp.color = tint
        tp.textSize = size
        val fm = tp.fontMetrics
        c.drawText(s, width / 2f, height / 2f - (fm.ascent + fm.descent) / 2f, tp)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.color = tint
        p.style = Paint.Style.STROKE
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
            KI.HELP -> {
                c.drawCircle(w * 0.5f, h * 0.5f, w * 0.36f, p)
                glyph(c, "?", w * 0.5f)
            }
            KI.GEAR -> {
                val cx = w * 0.5f
                val cy = h * 0.5f
                c.drawCircle(cx, cy, w * 0.2f, p)
                c.drawCircle(cx, cy, w * 0.08f, p)
                val old = p.strokeWidth
                p.strokeWidth = w * 0.11f
                for (i in 0 until 8) {
                    val a = Math.PI * 2 * i / 8
                    c.drawLine(
                        cx + (Math.cos(a) * w * 0.27f).toFloat(), cy + (Math.sin(a) * w * 0.27f).toFloat(),
                        cx + (Math.cos(a) * w * 0.36f).toFloat(), cy + (Math.sin(a) * w * 0.36f).toFloat(), p)
                }
                p.strokeWidth = old
            }
            KI.CHAT -> {
                c.drawRoundRect(RectF(w * 0.14f, h * 0.2f, w * 0.86f, h * 0.68f), w * 0.2f, w * 0.2f, p)
                c.drawPath(Path().apply {
                    moveTo(w * 0.34f, h * 0.66f); lineTo(w * 0.3f, h * 0.84f); lineTo(w * 0.52f, h * 0.67f)
                }, p)
            }
            KI.HASH -> {
                c.drawLine(w * 0.42f, h * 0.2f, w * 0.34f, h * 0.8f, p)
                c.drawLine(w * 0.68f, h * 0.2f, w * 0.6f, h * 0.8f, p)
                c.drawLine(w * 0.2f, h * 0.4f, w * 0.8f, h * 0.4f, p)
                c.drawLine(w * 0.2f, h * 0.62f, w * 0.8f, h * 0.62f, p)
            }
            KI.AT -> glyph(c, "@", h * 0.85f)
            KI.MORE -> {
                p.style = Paint.Style.FILL
                for (i in 0 until 3) c.drawCircle(w * (0.25f + 0.25f * i), h * 0.5f, w * 0.06f, p)
            }
        }
    }
}

/** 사진을 둥근 네모로 잘라 그림. 사진이 없으면 민트색 기본 프로필 */
fun drawAvatar(c: Canvas, p: Paint, x: Float, y: Float, w: Float, h: Float, bmp: Bitmap?, rad: Float) {
    val rect = RectF(x, y, x + w, y + h)
    val clip = Path().apply { addRoundRect(rect, rad, rad, Path.Direction.CW) }
    c.save()
    c.clipPath(clip)
    p.shader = null
    p.style = Paint.Style.FILL
    if (bmp != null && bmp.width > 0 && bmp.height > 0) {
        val sc = maxOf(w / bmp.width, h / bmp.height)
        val sw = bmp.width * sc
        val sh = bmp.height * sc
        c.drawBitmap(bmp, null, RectF(x + (w - sw) / 2, y + (h - sh) / 2, x + (w + sw) / 2, y + (h + sh) / 2), p)
    } else {
        p.color = 0xFF6FD3C5.toInt()
        c.drawRect(rect, p)
        p.color = Color.WHITE
        c.drawCircle(x + w * 0.5f, y + h * 0.38f, w * 0.17f, p)
        c.drawOval(RectF(x + w * 0.2f, y + h * 0.62f, x + w * 0.8f, y + h * 1.2f), p)
    }
    c.restore()
}

/** 프로필 한 장 */
class AvatarView(ctx: Context, private val round: Boolean = false) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    var bmp: Bitmap? = null
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        drawAvatar(c, p, 0f, 0f, w, h, bmp, if (round) w / 2 else w * 0.36f)
    }
}

/** 그룹방 프로필: 최대 4장을 2x2로 */
class CollageView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    var bmps: List<Bitmap?> = emptyList()
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val n = bmps.size
        if (n <= 1) {
            drawAvatar(c, p, 0f, 0f, w, height.toFloat(), bmps.firstOrNull(), w * 0.36f)
            return
        }
        val t = w * 0.47f
        val g = w * 0.06f
        val pos = listOf(0f to 0f, (t + g) to 0f, 0f to (t + g), (t + g) to (t + g))
        val order = if (n == 2) listOf(0, 3) else (0 until minOf(n, 4)).toList()
        for ((i, idx) in order.withIndex()) {
            drawAvatar(c, p, pos[idx].first, pos[idx].second, t, t, bmps[i], t * 0.4f)
        }
    }
}

/** 왼쪽 위 노란 말풍선 로고 */
class LogoView(ctx: Context, private val label: String) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.style = Paint.Style.FILL
        p.color = 0xFFFEE500.toInt()
        c.drawRoundRect(RectF(0f, 0f, w, h * 0.82f), h * 0.36f, h * 0.36f, p)
        c.drawPath(Path().apply {
            moveTo(w * 0.22f, h * 0.7f); lineTo(w * 0.16f, h); lineTo(w * 0.42f, h * 0.78f); close()
        }, p)
        p.color = 0xFF3C1E1E.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = h * 0.32f
        val fm = p.fontMetrics
        c.drawText(label, w / 2f, h * 0.41f - (fm.ascent + fm.descent) / 2f, p)
    }
}

/** 안내 카드 오른쪽의 말풍선 그림 */
class BubbleArt(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.style = Paint.Style.FILL
        p.color = 0xFFB9C7F2.toInt()
        c.drawRoundRect(RectF(w * 0.4f, h * 0.45f, w * 0.98f, h * 0.9f), h * 0.22f, h * 0.22f, p)
        c.drawPath(Path().apply {
            moveTo(w * 0.8f, h * 0.85f); lineTo(w * 0.86f, h); lineTo(w * 0.68f, h * 0.88f); close()
        }, p)
        p.color = 0xFFFEE500.toInt()
        c.drawRoundRect(RectF(w * 0.02f, h * 0.06f, w * 0.78f, h * 0.7f), h * 0.3f, h * 0.3f, p)
        c.drawPath(Path().apply {
            moveTo(w * 0.2f, h * 0.64f); lineTo(w * 0.14f, h * 0.84f); lineTo(w * 0.38f, h * 0.68f); close()
        }, p)
        c.drawCircle(w * 0.92f, h * 0.12f, h * 0.05f, p)
        p.color = 0xFF3C1E1E.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = h * 0.22f
        val fm = p.fontMetrics
        c.drawText("보관함", w * 0.4f, h * 0.38f - (fm.ascent + fm.descent) / 2f, p)
    }
}
