package com.example.macrolock

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** 보라색 테마용 공용 부품 */
object Ui {
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    val BG_TOP = 0xFF100B22.toInt()
    val BG_MID = 0xFF1A1236.toInt()
    val BG_BOT = 0xFF120C28.toInt()
    val TEXT = Color.WHITE
    val SUB = 0xFFBDB2E6.toInt()
    val ACCENT = 0xFF7C5CFF.toInt()
    val LAVENDER = 0xFFC7B8FF.toInt()
    val BLUE = 0xFF9CC9FF.toInt()

    fun d(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun shape(c: Context, fill: Int, r: Int, stroke: Int = 0, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = d(c, r).toFloat()
            if (stroke != 0) setStroke(d(c, strokeDp), stroke)
        }

    fun gradient(c: Context, r: Int): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(0xFF6C4DF0.toInt(), 0xFF9B83FF.toInt())
    ).apply { cornerRadius = d(c, r).toFloat() }

    fun ripple(base: Drawable): Drawable =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), base, null)

    fun label(c: Context, t: String, sp: Float = 15f, color: Int = TEXT, bold: Boolean = false) =
        TextView(c).apply {
            text = t
            textSize = sp
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(d(c, 16), d(c, 14), d(c, 16), d(c, 16))
        background = shape(c, 0x661C1340, 24, 0x55B79BFF)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = d(c, 14) }
    }

    fun chip(c: Context, t: String, onClick: (() -> Unit)?): TextView =
        label(c, t, 13f, LAVENDER).apply {
            setPadding(d(c, 12), d(c, 6), d(c, 12), d(c, 6))
            background = ripple(shape(c, 0x22FFFFFF, 16, 0x66B79BFF))
            if (onClick != null) setOnClickListener { onClick() }
        }

    fun cardTitle(c: Context, t: String, more: String? = null, onMore: (() -> Unit)? = null): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label(c, "✦", 18f, LAVENDER).apply { setPadding(0, 0, d(c, 8), 0) })
            addView(label(c, t, 18f, TEXT, true), LinearLayout.LayoutParams(0, WRAP, 1f))
            if (more != null) addView(chip(c, "$more ›", onMore))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = d(c, 12) }
        }

    /** 아이콘 + 글자 + 화살표 (2열 격자용) */
    fun tile(c: Context, emoji: String, t: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = d(c, 64)
            setPadding(d(c, 10), d(c, 10), d(c, 10), d(c, 10))
            background = ripple(shape(c, 0x4D2A1F5C, 16, 0x44B79BFF))
            addView(label(c, emoji, 22f).apply {
                gravity = Gravity.CENTER
                background = shape(c, 0x663B2B8C, 12)
            }, LinearLayout.LayoutParams(d(c, 40), d(c, 40)))
            addView(label(c, t, 13.5f, TEXT, true).apply {
                maxLines = 2
                setPadding(d(c, 10), 0, d(c, 4), 0)
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(label(c, "›", 20f, SUB))
            setOnClickListener { onClick() }
        }

    /** 위 아이콘 + 아래 글자 (4열 가로줄용) */
    fun miniTile(c: Context, emoji: String, t: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = d(c, 92)
            setPadding(d(c, 4), d(c, 10), d(c, 4), d(c, 10))
            background = ripple(shape(c, 0x4D2A1F5C, 16, 0x44B79BFF))
            addView(label(c, emoji, 26f).apply { gravity = Gravity.CENTER })
            addView(label(c, t, 11f, TEXT).apply {
                gravity = Gravity.CENTER
                maxLines = 3
                setPadding(0, d(c, 6), 0, 0)
            })
            setOnClickListener { onClick() }
        }

    fun grid2(c: Context, items: List<View>): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0..1) {
                val v = items.getOrNull(i + j)
                val lp = LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                    setMargins(d(c, if (j == 0) 0 else 5), d(c, 5), d(c, if (j == 0) 5 else 0), d(c, 5))
                }
                if (v != null) row.addView(v, lp) else row.addView(View(c), lp)
            }
            addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            i += 2
        }
    }

    fun row(c: Context, items: List<View>): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        items.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                setMargins(if (i == 0) 0 else d(c, 4), 0, if (i == items.size - 1) 0 else d(c, 4), 0)
            })
        }
    }

    fun primaryBtn(c: Context, t: String, onClick: () -> Unit): TextView = TextView(c).apply {
        text = t
        textSize = 15f
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(d(c, 16), d(c, 12), d(c, 16), d(c, 12))
        background = ripple(gradient(c, 22))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = d(c, 8) }
    }

    fun outlineBtn(c: Context, t: String, onClick: () -> Unit): TextView = TextView(c).apply {
        text = t
        textSize = 14.5f
        setTextColor(LAVENDER)
        gravity = Gravity.CENTER
        setPadding(d(c, 16), d(c, 11), d(c, 16), d(c, 11))
        background = ripple(shape(c, 0x00000000, 22, LAVENDER))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = d(c, 8) }
    }

    fun field(c: Context, hintText: String, inputT: Int): EditText = EditText(c).apply {
        inputType = inputT
        hint = hintText
        setTextColor(Color.WHITE)
        setHintTextColor(0xFF8F86B5.toInt())
        setPadding(d(c, 12), d(c, 10), d(c, 12), d(c, 10))
        background = shape(c, 0x33FFFFFF, 12, 0x66B79BFF)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = d(c, 6) }
    }

    fun switchRow(c: Context, t: String, checked: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(c).apply {
            text = t
            textSize = 15f
            setTextColor(TEXT)
            isChecked = checked
            setPadding(0, d(c, 8), 0, d(c, 8))
            setOnCheckedChangeListener { _, on -> onChange(on) }
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        }

    fun dlg(c: Context): AlertDialog.Builder =
        AlertDialog.Builder(c, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
}
