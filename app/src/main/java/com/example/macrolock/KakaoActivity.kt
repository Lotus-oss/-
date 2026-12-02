package com.example.macrolock

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class KakaoActivity : Activity() {
    private val BG = 0xFF1E1E20.toInt()
    private val BUBBLE = 0xFF3A3A3C.toInt()
    private val BUBBLE_DEL = 0xFF4A3235.toInt()
    private val BAR = 0xFF3A3A3C.toInt()
    private val TIME = 0xFF8E8E93.toInt()
    private val NAME = 0xFFE6E6E6.toInt()
    private val YELLOW = 0xFFFEE500.toInt()
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    // true면 이 페이지는 화면 캡처·최근 앱 미리보기에서 가려집니다. 캡처하고 싶으면 false
    private val SECURE_PAGE = true

    private var unlocked = false
    private var room: String? = null
    private var onlyDeleted = false
    private var onlyPhotos = false
    private var query = ""
    private var limit = 150
    private var sv: ScrollView? = null

    private val timeFmt = SimpleDateFormat("a h:mm", Locale.KOREA)
    private val dateFmt = SimpleDateFormat("yyyy년 M월 d일 EEEE", Locale.KOREA)
    private val shortFmt = SimpleDateFormat("M월 d일", Locale.KOREA)

    private fun d(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun shape(color: Int, r: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = r.toFloat()
    }

    private fun tv(t: String, sp: Float = 16f, bold: Boolean = false, color: Int = Color.WHITE) =
        TextView(this).apply {
            text = t; textSize = sp; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun notifEnabled() =
        (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "")
            .contains(packageName)

    private fun confirm(msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setMessage(msg)
            .setPositiveButton("지우기") { _, _ -> ok() }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun iconBtn(type: KI, tint: Int = Color.WHITE, onClick: () -> Unit): View =
        FrameLayout(this).apply {
            addView(KIcon(context, type, tint), FrameLayout.LayoutParams(d(26), d(26), Gravity.CENTER))
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(d(44), d(44))
        }

    private fun rounded(r: Int) = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) {
            o.setRoundRect(0, 0, v.width, v.height, r.toFloat())
        }
    }

    private fun sameDay(a: Long, b: Long): Boolean {
        val x = Calendar.getInstance().apply { timeInMillis = a }
        val y = Calendar.getInstance().apply { timeInMillis = b }
        return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) &&
            x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (SECURE_PAGE) window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onResume() {
        super.onResume()
        if (unlocked) render() else showPin()
    }

    override fun onStop() {
        super.onStop()
        unlocked = false
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (unlocked && room != null) { room = null; render() }
        else super.onBackPressed()
    }

    private fun render() { if (room == null) showList() else showRoom() }

    // ---------- PIN ----------
    private fun showPin() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(d(24), d(24), d(24), d(24))
            setBackgroundColor(BG)
        }
        if (!Pw.isSet(this)) {
            root.addView(tv("PIN이 아직 없습니다.\n설정에서 먼저 PIN을 저장하세요.", 18f).apply {
                gravity = Gravity.CENTER; setPadding(0, 0, 0, d(16))
            })
            root.addView(Button(this).apply { text = "← 돌아가기"; setOnClickListener { finish() } })
            setContentView(root)
            return
        }
        root.addView(tv("🔒 카톡 보관함", 24f, true).apply { gravity = Gravity.CENTER })
        val disp = tv("PIN 입력", 26f).apply {
            gravity = Gravity.CENTER; setPadding(0, d(12), 0, d(12))
        }
        root.addView(disp)
        val pin = StringBuilder()
        fun refresh() { disp.text = if (pin.isEmpty()) "PIN 입력" else "●".repeat(pin.length) }
        val pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"),
            listOf("7", "8", "9"), listOf("지움", "0", "확인"))
        for (r in rows) {
            val lr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) {
                lr.addView(TextView(this).apply {
                    text = k; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                    background = shape(if (k == "확인") YELLOW else BUBBLE, 14)
                    if (k == "확인") setTextColor(0xFF1E1E20.toInt())
                    setOnClickListener {
                        when (k) {
                            "지움" -> { if (pin.isNotEmpty()) pin.deleteCharAt(pin.length - 1); refresh() }
                            "확인" -> {
                                if (Pw.check(this@KakaoActivity, pin.toString())) { unlocked = true; render() }
                                else { pin.clear(); refresh(); toast("PIN이 틀렸습니다") }
                            }
                            else -> { if (pin.length < 12) pin.append(k); refresh() }
                        }
                    }
                    layoutParams = LinearLayout.LayoutParams(0, d(58), 1f).apply {
                        setMargins(d(4), d(4), d(4), d(4))
                    }
                })
            }
            pad.addView(lr)
        }
        root.addView(pad, LinearLayout.LayoutParams(d(300), WRAP))
        root.addView(tv("← 설정으로", 15f, false, TIME).apply {
            setPadding(d(16), d(14), d(16), d(14))
            setOnClickListener { finish() }
        })
        setContentView(root)
    }

    // ---------- 채팅방 목록 ----------
    private fun showList() {
        val db = KakaoDb.get(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(8), d(8), d(8), d(8))
        }
        head.addView(iconBtn(KI.BACK) { finish() })
        head.addView(tv("카톡 보관함", 22f, true).apply { setPadding(d(4), 0, 0, 0) },
            LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(iconBtn(KI.TRASH) {
            confirm("저장된 모든 메시지와 사진을 지울까요?") { db.removeAll(); render() }
        })
        col.addView(head)

        if (!notifEnabled()) {
            col.addView(tv("알림 접근이 꺼져 있어 새 메시지가 저장되지 않아요  ›", 13.5f, true, 0xFF1E1E20.toInt()).apply {
                setPadding(d(16), d(12), d(16), d(12))
                background = shape(YELLOW, 0)
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            })
        }

        val rooms = db.rooms()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (rooms.isEmpty()) {
            list.addView(tv("저장된 메시지가 없어요.\n알림 접근을 켜고 카톡을 받으면 여기에 쌓여요.", 15f, false, TIME).apply {
                setPadding(d(24), d(40), d(24), d(24)); gravity = Gravity.CENTER
            })
        }
        for (r in rooms) list.addView(roomRow(r))
        col.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(col)
    }

    private fun roomRow(r: KakaoDb.RoomRow): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(16), d(12), d(16), d(12))
            setOnClickListener {
                room = r.room; onlyDeleted = false; onlyPhotos = false; query = ""; limit = 150
                render()
            }
        }
        row.addView(AvatarView(this), LinearLayout.LayoutParams(d(52), d(52)))
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(12), 0, d(8), 0)
        }
        mid.addView(tv(r.room, 16f, true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        mid.addView(tv(if (r.lastImg) "📷 사진" else r.lastBody, 14f, false, TIME).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, d(3), 0, 0)
        })
        row.addView(mid, LinearLayout.LayoutParams(0, WRAP, 1f))
        val rt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        val now = System.currentTimeMillis()
        rt.addView(tv(if (sameDay(r.last, now)) timeFmt.format(Date(r.last)) else shortFmt.format(Date(r.last)),
            12f, false, TIME))
        if (r.deleted > 0) {
            rt.addView(tv("🗑 ${r.deleted}", 11f, true, Color.WHITE).apply {
                setPadding(d(8), d(2), d(8), d(2))
                background = shape(0xFFE0533D.toInt(), 10)
                layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = d(6) }
            })
        } else {
            rt.addView(tv("${r.count}", 12f, false, TIME).apply {
                layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = d(6) }
            })
        }
        row.addView(rt)
        return row
    }

    // ---------- 대화 화면 ----------
    private fun showRoom() {
        val db = KakaoDb.get(this)
        val name = room ?: return
        val rows = db.roomMessages(name, onlyDeleted, onlyPhotos, query, limit)

        val et = EditText(this).apply {
            hint = "저장된 메시지 검색"
            setText(query)
            setTextColor(Color.WHITE); setHintTextColor(0xFF8E8E93.toInt())
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            isSingleLine = true
            setBackgroundColor(BAR)
            setPadding(d(16), 0, d(16), 0)
        }
        fun applySearch() { query = et.text.toString().trim(); render() }
        et.setOnEditorActionListener { _, a, _ ->
            if (a == EditorInfo.IME_ACTION_SEARCH) { applySearch(); true } else false
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(8), d(8), d(8), d(8))
            setBackgroundColor(BG)
        }
        head.addView(iconBtn(KI.BACK) { room = null; render() })
        head.addView(AvatarView(this, true), LinearLayout.LayoutParams(d(40), d(40)))
        head.addView(tv(name, 20f, true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(d(10), 0, d(6), 0)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(iconBtn(KI.SEARCH) {
            et.requestFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
        })
        head.addView(iconBtn(KI.IMAGE, if (onlyPhotos) YELLOW else Color.WHITE) {
            onlyPhotos = !onlyPhotos; render()
        })
        head.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (onlyDeleted) YELLOW else BUBBLE)
            }
            addView(KIcon(context, KI.TRASH, if (onlyDeleted) 0xFF1E1E20.toInt() else YELLOW),
                FrameLayout.LayoutParams(d(24), d(24), Gravity.CENTER))
            setOnClickListener { onlyDeleted = !onlyDeleted; render() }
            layoutParams = LinearLayout.LayoutParams(d(38), d(38)).apply { leftMargin = d(4) }
        })

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(12), d(4), d(12), d(12))
        }
        if (rows.size >= limit) {
            content.addView(tv("이전 메시지 더 보기", 13f, false, 0xFFBDBDC2.toInt()).apply {
                gravity = Gravity.CENTER
                setPadding(d(14), d(8), d(14), d(8))
                background = shape(0xFF2C2C2E.toInt(), 16)
                setOnClickListener {
                    val s = sv
                    val h0 = s?.getChildAt(0)?.height ?: 0
                    val y0 = s?.scrollY ?: 0
                    limit += 150
                    render()
                    sv?.post {
                        val h1 = sv?.getChildAt(0)?.height ?: 0
                        sv?.scrollTo(0, y0 + (h1 - h0))
                    }
                }
                layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = d(8)
                }
            })
        }
        if (rows.isEmpty()) {
            content.addView(tv("보여줄 메시지가 없어요", 14f, false, TIME).apply {
                gravity = Gravity.CENTER; setPadding(0, d(60), 0, 0)
            })
        }
        var prev: KakaoDb.Row? = null
        for ((i, m) in rows.withIndex()) {
            val next = rows.getOrNull(i + 1)
            val dayChanged = prev == null || !sameDay(prev.ts, m.ts)
            if (dayChanged) content.addView(dateChip(m.ts))
            val newGroup = dayChanged || prev == null || prev.sender != m.sender || m.ts - prev.ts > 5 * 60_000L
            val nextGroup = next == null || !sameDay(m.ts, next.ts) || next.sender != m.sender ||
                next.ts - m.ts > 5 * 60_000L
            val showTime = next == null || nextGroup || next.ts / 60_000L != m.ts / 60_000L
            content.addView(msgRow(m, newGroup, showTime, db))
            prev = m
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(BG)
            addView(content)
        }
        sv = scroll

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(BAR)
        }
        bar.addView(et, LinearLayout.LayoutParams(0, d(56), 1f))
        bar.addView(FrameLayout(this).apply {
            setBackgroundColor(0xFF48484A.toInt())
            addView(KIcon(context, KI.SEARCH, 0xFFBDBDC2.toInt()),
                FrameLayout.LayoutParams(d(26), d(26), Gravity.CENTER))
            setOnClickListener { applySearch() }
        }, LinearLayout.LayoutParams(d(64), d(56)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(head)
        col.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        col.addView(bar)

        val root = FrameLayout(this).apply { setBackgroundColor(BG) }
        root.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        val fab = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF4B5160.toInt()) }
            addView(KIcon(context, KI.DOWN, Color.WHITE), FrameLayout.LayoutParams(d(28), d(28), Gravity.CENTER))
            visibility = View.GONE
            setOnClickListener { scroll.smoothScrollTo(0, content.height) }
        }
        root.addView(fab, FrameLayout.LayoutParams(d(48), d(48), Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = d(72); rightMargin = d(16)
        })
        scroll.viewTreeObserver.addOnScrollChangedListener {
            val far = content.height - scroll.scrollY - scroll.height > d(160)
            fab.visibility = if (far) View.VISIBLE else View.GONE
        }
        setContentView(root)
        scroll.post { scroll.scrollTo(0, content.height) }
    }

    private fun dateChip(ts: Long): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        addView(tv(dateFmt.format(Date(ts)), 12f, false, TIME).apply {
            setPadding(d(14), d(5), d(14), d(5))
            background = shape(0xFF2C2C2E.toInt(), 14)
        })
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = d(14); bottomMargin = d(8)
        }
    }

    private fun msgRow(m: KakaoDb.Row, newGroup: Boolean, showTime: Boolean, db: KakaoDb): View {
        val sw = resources.displayMetrics.widthPixels
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = d(if (newGroup) 12 else 3) }
        }
        if (newGroup) row.addView(AvatarView(this), LinearLayout.LayoutParams(d(44), d(44)))
        else row.addView(View(this), LinearLayout.LayoutParams(d(44), 1))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(8), 0, 0, 0)
        }
        if (newGroup) col.addView(tv(m.sender, 13.5f, false, NAME).apply { setPadding(d(2), 0, 0, d(4)) })

        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val bubbleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bmp = m.img?.let { loadImg(it, 720) }
        val photoNote = bmp != null && m.body.contains("사진") && m.body.length < 24
        if (bmp != null) {
            bubbleCol.addView(ImageView(this).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                maxWidth = (sw * 0.62).toInt()
                maxHeight = d(300)
                setImageBitmap(bmp)
                outlineProvider = rounded(d(14))
                clipToOutline = true
                setOnClickListener { m.img?.let { showImage(it) } }
                setOnLongClickListener { msgMenu(m, db); true }
            })
        }
        if (bmp == null || !photoNote) {
            val r = d(16).toFloat()
            val a = if (newGroup) d(3).toFloat() else r
            bubbleCol.addView(tv(m.body, 16f).apply {
                maxWidth = (sw * 0.66).toInt()
                setPadding(d(12), d(9), d(12), d(9))
                background = GradientDrawable().apply {
                    setColor(if (m.del) BUBBLE_DEL else BUBBLE)
                    cornerRadii = floatArrayOf(a, a, r, r, r, r, r, r)
                }
                setOnLongClickListener { msgMenu(m, db); true }
                if (bmp != null) (layoutParams as? LinearLayout.LayoutParams)?.topMargin = d(4)
            })
        }
        line.addView(bubbleCol)

        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(d(6), 0, 0, 0)
        }
        if (m.del) side.addView(tv("🗑 삭제됨", 11f, true, 0xFFFF8A80.toInt()))
        if (showTime) side.addView(tv(timeFmt.format(Date(m.ts)), 11.5f, false, TIME))
        line.addView(side)
        col.addView(line)
        row.addView(col)
        return row
    }

    private fun msgMenu(m: KakaoDb.Row, db: KakaoDb) {
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setItems(arrayOf("복사", "이 메시지 지우기")) { _, i ->
                if (i == 0) {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("msg", m.body))
                    toast("복사됨")
                } else {
                    confirm("이 메시지를 지울까요?") { db.remove(m.id); render() }
                }
            }
            .show()
    }

    // ---------- 사진 ----------
    private fun loadImg(name: String, maxSide: Int): Bitmap? {
        val f = File(KakaoDb.get(this).imgDir(), name)
        if (!f.exists()) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (o.outWidth / s > maxSide * 2 || o.outHeight / s > maxSide * 2) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun showImage(name: String) {
        val bmp = loadImg(name, 2048) ?: return
        val iv = ImageView(this).apply {
            adjustViewBounds = true
            setImageBitmap(bmp)
        }
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setView(iv)
            .setPositiveButton("닫기", null)
            .show()
    }
}
