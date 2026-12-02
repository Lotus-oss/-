package com.example.macrolock

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 간단한 오늘의 할 일 체크리스트 */
class TodoActivity : Activity() {
    private lateinit var list: LinearLayout

    private fun prefs() = getSharedPreferences("lock", Context.MODE_PRIVATE)
    private fun d(v: Int) = Ui.d(this, v)

    private fun load(): JSONArray = try {
        JSONArray(prefs().getString("todo", "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun save(a: JSONArray) = prefs().edit().putString("todo", a.toString()).apply()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Ui.BG_TOP
        window.navigationBarColor = Ui.BG_BOT

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(16), d(16), d(16), d(16))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Ui.BG_TOP, Ui.BG_MID, Ui.BG_BOT))
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(Ui.chip(this, "← 뒤로") { finish() })
        head.addView(Ui.label(this, "  📅 오늘의 할 일", 20f, Color.WHITE, true))
        root.addView(head)

        val date = SimpleDateFormat("M월 d일 (E)", Locale.KOREA).format(Date())
        root.addView(Ui.label(this, date, 13f, Ui.SUB).apply { setPadding(d(4), d(8), 0, d(8)) })

        val input = Ui.field(this, "할 일을 입력하세요", InputType.TYPE_CLASS_TEXT)
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addRow.addView(input, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        addRow.addView(Ui.chip(this, "추가") {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) {
                val a = load()
                a.put(JSONObject().put("t", t).put("x", false))
                save(a)
                input.setText("")
                render()
            }
        }.apply {
            (layoutParams as? LinearLayout.LayoutParams)?.leftMargin = d(8)
        })
        root.addView(addRow)

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, d(12), 0, d(12))
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))

        root.addView(Ui.outlineBtn(this, "완료한 항목 지우기") {
            val a = load()
            val keep = JSONArray()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                if (!o.optBoolean("x", false)) keep.put(o)
            }
            save(keep)
            render()
        })
        setContentView(root)
        render()
    }

    private fun render() {
        list.removeAllViews()
        val a = load()
        if (a.length() == 0) {
            list.addView(Ui.label(this, "할 일이 없어요. 위에서 추가해보세요 ✨", 14f, Ui.SUB))
            return
        }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val done = o.optBoolean("x", false)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(14), d(10), d(10), d(10))
                background = Ui.shape(context, 0x4D2A1F5C, 16, 0x44B79BFF)
                layoutParams = LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { bottomMargin = d(8) }
            }
            row.addView(Ui.label(this, if (done) "☑" else "☐", 24f, Ui.LAVENDER).apply {
                setPadding(0, 0, d(12), 0)
                setOnClickListener { o.put("x", !done); save(a); render() }
            })
            row.addView(Ui.label(this, o.optString("t"), 16f, if (done) Ui.SUB else Color.WHITE).apply {
                if (done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.addView(Ui.label(this, "✕", 18f, Ui.SUB).apply {
                setPadding(d(12), d(4), d(8), d(4))
                setOnClickListener { a.remove(i); save(a); render() }
            })
            list.addView(row)
        }
    }
}
