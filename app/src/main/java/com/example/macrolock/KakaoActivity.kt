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
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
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
    private val CARD = 0xFF2C2C2E.toInt()
    private val BUBBLE = 0xFF3A3A3C.toInt()
    private val BUBBLE_DEL = 0xFF4A3235.toInt()
    private val BAR = 0xFF3A3A3C.toInt()
    private val TIME = 0xFF8E8E93.toInt()
    private val NAME = 0xFFE6E6E6.toInt()
    private val DARK = 0xFF1E1E20.toInt()
    private val YELLOW = 0xFFFEE500.toInt()
    private val ORANGE = 0xFFF2674A.toInt()
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    // true면 이 페이지는 화면 캡처·최근 앱 미리보기에서 가려집니다. 캡처하고 싶으면 false
    private val SECURE_PAGE = false

    private var unlocked = false
    private var tab = 0            // 0 보관함, 1 키워드, 2 멘션
    private var cat = 0            // 0 전체, 1 1:1, 2 그룹, 3 삭제됨, 4 사진
    private var room: String? = null
    private var onlyDeleted = false
    private var onlyPhotos = false
    private var query = ""
    private var limit = 150
    private var sv: ScrollView? = null
    private val avCache = HashMap<String, Bitmap?>()

    private val timeFmt = SimpleDateFormat("a h:mm", Locale.KOREA)
    private val dateFmt = SimpleDateFormat("yyyy년 M월 d일 EEEE", Locale.KOREA)
    private val shortFmt = SimpleDateFormat("M월 d일", Locale.KOREA)

    private fun d(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun prefs() = getSharedPreferences("lock", Context.MODE_PRIVATE)

    private fun shape(color: Int, r: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = r.toFloat()
    }

    private fun tv(t: CharSequence, sp: Float = 16f, bold: Boolean = false, color: Int = Color.WHITE) =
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

    private fun lastRead(r: String) = prefs().getLong("kr:$r", 0L)
    private fun markRead(r: String) = prefs().edit().putLong("kr:$r", System.currentTimeMillis()).apply()

    private fun iconBtn(type: KI, tint: Int = Color.WHITE, size: Int = 44, onClick: () -> Unit): View =
        FrameLayout(this).apply {
            addView(KIcon(context, type, tint), FrameLayout.LayoutParams(d(26), d(26), Gravity.CENTER))
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(d(size), d(size))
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

    private fun stamp(ts: Long): String {
        val now = System.currentTimeMillis()
                val day = 24L * 3600 * 1000
        return when {
            sameDay(ts, now) -> timeFmt.format(Date(ts)).replace(' ', '\u00A0')
            sameDay(ts, now - day) -> "어제"
            else -> shortFmt.format(Date(ts)).replace(' ', '\u00A0')
        }
    }

    private fun badge(n: Int, color: Int = ORANGE): TextView =
        tv(if (n > 999) "999+" else "$n", 12f, true, Color.WHITE).apply {
            gravity = Gravity.CENTER
            minWidth = d(24)
            minHeight = d(24)
            setPadding(d(7), 0, d(7), 0)
            background = shape(color, d(12))
        }

    // ---------- 프로필 사진 ----------
    private fun avatarBmp(room: String, sender: String): Bitmap? {
        val k = "$room|$sender"
        if (avCache.containsKey(k)) return avCache[k]
        val f = KakaoDb.get(this).avatarFile(room, sender)
        val b = if (f.exists()) try { BitmapFactory.decodeFile(f.path) } catch (_: Throwable) { null } else null
        avCache[k] = b
        return b
    }

    private fun personBmp(room: String, sender: String, db: KakaoDb): Bitmap? =
        avatarBmp(room, sender) ?: avatarBmp(room, room)
            ?: db.senders(room, 1).firstOrNull()?.let { avatarBmp(room, it) }

    private fun roomAvatar(room: String, grp: Boolean, db: KakaoDb, round: Boolean = false): View =
        if (grp) CollageView(this).apply { bmps = db.senders(room, 4).map { avatarBmp(room, it) } }
        else AvatarView(this, round).apply { bmp = personBmp(room, room, db) }

    // ---------- 화면 수명 ----------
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
        avCache.clear()
        if (unlocked) render() else showPin()
    }

    override fun onStop() {
        super.onStop()
        unlocked = false
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            unlocked && room != null -> { room = null; render() }
            unlocked && tab != 0 -> { tab = 0; render() }
            else -> super.onBackPressed()
        }
    }

    private fun render() { if (room == null) showMain() else showRoom() }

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
        root.addView(LogoView(this, "보관함"), LinearLayout.LayoutParams(d(76), d(58)))
        val disp = tv("PIN 입력", 26f).apply {
            gravity = Gravity.CENTER; setPadding(0, d(14), 0, d(12))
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
                    text = k; textSize = 20f; gravity = Gravity.CENTER
                    setTextColor(if (k == "확인") DARK else Color.WHITE)
                    background = shape(if (k == "확인") YELLOW else BUBBLE, d(14))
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

    // ---------- 메뉴 · 도움말 ----------
    private fun help() {
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("사용법")
            .setMessage(
                "• 카톡 알림으로 도착한 메시지를 폰 안에 저장해요.\n" +
                    "• 채팅방을 열어둔 상태, 알림을 끈 방, 알림 미리보기를 숨긴 설정에서는 저장되지 않아요.\n" +
                    "• 상대가 지운 것으로 보이는 메시지는 붉게 표시돼요.\n" +
                    "• 사진은 카톡이 알림에 미리보기를 넣어줄 때만 저장돼요.\n" +
                    "• 안 읽음 숫자는 그 방을 마지막으로 연 뒤 새로 저장된 메시지 수예요.\n" +
                    "• 키워드·멘션 탭은 저장된 메시지 중에서 단어로 찾아 보여줘요.")
            .setPositiveButton("확인", null)
            .show()
    }

    private fun moreMenu() {
                val items = arrayOf("알림 접근 설정 열기", "모두 읽음 처리", "전체 지우기", "사용법", "알림 구조 보기", "설정 화면으로")
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setItems(items) { _, i ->
                when (i) {
                    0 -> startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    1 -> {
                        KakaoDb.get(this).rooms().forEach { markRead(it.room) }
                        toast("모두 읽음 처리했어요"); render()
                    }
                    2 -> confirm("저장된 모든 메시지와 사진을 지울까요?") { KakaoDb.get(this).removeAll(); render() }
                     3 -> help()
                    4 -> dumpDialog()
                    else -> finish()
                }
            }
            .show()
    }
    private fun dumpDialog() {
        val t = prefs().getString("kdump", "") ?: ""
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("최근 알림 구조")
            .setMessage(if (t.isEmpty()) "아직 저장된 알림이 없어요. 카톡을 받은 뒤 다시 열어보세요." else t)
            .setPositiveButton("확인", null)
            .setNeutralButton("복사") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("dump", t))
                toast("복사됨")
            }
            .show()
    }
    
    private fun editText(title: String, hint: String, key: String) {
        val et = EditText(this).apply {
            setText(prefs().getString(key, ""))
            this.hint = hint
            setTextColor(Color.WHITE); setHintTextColor(TIME)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val box = LinearLayout(this).apply {
            setPadding(d(20), d(8), d(20), 0)
            addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle(title).setView(box)
            .setPositiveButton("저장") { _, _ ->
                prefs().edit().putString(key, et.text.toString().trim()).apply()
                render()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ---------- 메인 (보관함 · 키워드 · 멘션) ----------
    private fun showMain() {
        val db = KakaoDb.get(this)
        val rooms = db.rooms()
        val unread = HashMap<String, Int>()
        for (r in rooms) unread[r.room] = db.countSince(r.room, lastRead(r.room))
        val total = unread.values.sum()
        val u1 = rooms.filter { !it.grp }.sumOf { unread[it.room] ?: 0 }
        val ug = rooms.filter { it.grp }.sumOf { unread[it.room] ?: 0 }
        val delN = db.countDeleted()
        val photoN = rooms.sumOf { it.photos }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        col.addView(mainHeader(delN))
        if (tab == 0) col.addView(chipsRow(intArrayOf(total, u1, ug, delN, photoN)))

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, d(12))
        }
        when (tab) {
            0 -> fillChats(list, db, rooms, unread)
            else -> fillFeed(list, db, tab == 1)
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        sv = scroll
        col.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        col.addView(bottomNav(total))
        setContentView(col)
    }

    private fun mainHeader(delN: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(16), d(10), d(10), d(8))
        }
        row.addView(LogoView(this, "보관함"), LinearLayout.LayoutParams(d(62), d(48)))
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(tv("🗑 삭제 $delN", 15f, true, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setPadding(d(16), d(10), d(16), d(10))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFFFF5E9A.toInt(), 0xFFFFA23A.toInt())).apply { cornerRadius = d(22).toFloat() }
            setOnClickListener { tab = 0; cat = 3; render() }
        })
        row.addView(iconBtn(KI.HELP, Color.WHITE, 48) { help() })
        row.addView(iconBtn(KI.GEAR, Color.WHITE, 48) { moreMenu() })
        return row
    }

    private fun chipsRow(counts: IntArray): View {
        val labels = listOf("전체", "1:1 채팅", "그룹채팅방", "삭제됨", "사진")
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(d(16), d(6), d(8), d(10))
        }
        labels.forEachIndexed { i, t ->
            val sel = i == cat
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val hasN = counts[i] > 0
                setPadding(d(16), d(9), if (hasN) d(9) else d(16), d(9))
                background = GradientDrawable().apply {
                    setColor(if (sel) YELLOW else 0x00000000)
                    cornerRadius = d(24).toFloat()
                    if (!sel) setStroke(d(1), 0xFF4A4A4D.toInt())
                }
                addView(tv(t, 15f, sel, if (sel) DARK else Color.WHITE))
                if (hasN) addView(badge(counts[i]).apply {
                    (layoutParams as? LinearLayout.LayoutParams)
                    setPadding(d(7), 0, d(7), 0)
                }, LinearLayout.LayoutParams(WRAP, d(24)).apply { leftMargin = d(8) })
                setOnClickListener { cat = i; render() }
                layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = d(8) }
            })
        }
        hs.addView(row)
        return hs
    }

    private fun bannerCard(db: KakaoDb, enabled: Boolean): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(22), d(18), d(14), d(18))
            background = shape(CARD, d(18))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
                setMargins(d(16), d(4), d(16), d(8))
            }
            setOnClickListener {
                if (!enabled) startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) else help()
            }
        }
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(tv(if (enabled) "카톡 알림을 저장하고 있어요" else "알림 접근이 꺼져 있어요", 19f, true))
        c.addView(tv(if (enabled) "저장 ${db.count()}개 · 삭제 ${db.countDeleted()}개" else "눌러서 알림 접근 켜기 ›",
            15f, false, TIME).apply { setPadding(0, d(4), 0, 0) })
        card.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f))
        card.addView(BubbleArt(this), LinearLayout.LayoutParams(d(84), d(64)))
        return card
    }

    private fun fillChats(list: LinearLayout, db: KakaoDb, rooms: List<KakaoDb.RoomRow>, unread: Map<String, Int>) {
        list.addView(bannerCard(db, notifEnabled()))
        val shown = rooms.filter {
            when (cat) {
                1 -> !it.grp
                2 -> it.grp
                3 -> it.deleted > 0
                4 -> it.photos > 0
                else -> true
            }
        }
        if (shown.isEmpty()) {
            list.addView(tv(
                if (rooms.isEmpty()) "저장된 메시지가 없어요.\n알림 접근을 켜고 카톡을 받으면 여기에 쌓여요." else "보여줄 채팅방이 없어요",
                15f, false, TIME).apply { gravity = Gravity.CENTER; setPadding(d(24), d(50), d(24), 0) })
        }
        for (r in shown) list.addView(roomRow(r, unread[r.room] ?: 0, db))
    }

    private fun roomRow(r: KakaoDb.RoomRow, un: Int, db: KakaoDb): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(16), d(13), d(16), d(13))
            setOnClickListener {
                room = r.room
                onlyDeleted = (cat == 3)
                onlyPhotos = (cat == 4)
                query = ""; limit = 150
                render()
            }
        }
        row.addView(roomAvatar(r.room, r.grp, db), LinearLayout.LayoutParams(d(58), d(58)))
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(14), 0, d(8), 0)
        }
        mid.addView(tv(r.room, 17f, true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        mid.addView(tv(if (r.lastImg) "📷 사진" else r.lastBody, 15f, false, TIME).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, d(4), 0, 0)
        })
        row.addView(mid, LinearLayout.LayoutParams(0, WRAP, 1f))
        val rt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
              rt.addView(tv(stamp(r.last), 13f, false, TIME).apply {
            isSingleLine = true
            minWidth = d(58)
            gravity = Gravity.END
        })
              
        if (cat == 3 && r.deleted > 0) {
            rt.addView(badge(r.deleted, 0xFFE0533D.toInt()), LinearLayout.LayoutParams(WRAP, d(24)).apply {
                topMargin = d(8); gravity = Gravity.END
            })
        } else if (un > 0) {
            rt.addView(badge(un), LinearLayout.LayoutParams(WRAP, d(24)).apply {
                topMargin = d(8); gravity = Gravity.END
            })
        }
        row.addView(rt)
        return row
    }

    // ---------- 키워드 · 멘션 ----------
    private fun highlight(s: String, terms: List<String>): CharSequence {
        val sp = SpannableString(s)
        for (t in terms) {
            if (t.isEmpty()) continue
            var i = s.indexOf(t, 0, true)
            while (i >= 0) {
                sp.setSpan(BackgroundColorSpan(0x66FEE500), i, i + t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                i = s.indexOf(t, i + t.length, true)
            }
        }
        return sp
    }

    private fun fillFeed(list: LinearLayout, db: KakaoDb, keyword: Boolean) {
        val terms: List<String> = if (keyword) {
            (prefs().getString("kwords", "") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            val me = (prefs().getString("kme", "") ?: "").trim()
            if (me.isEmpty()) listOf("@") else listOf("@", me)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(16), d(20), d(16))
            background = shape(CARD, d(18))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(d(16), d(4), d(16), d(8)) }
            setOnClickListener {
                if (keyword) editText("키워드", "쉼표로 구분 (예: 시험, 약속, 입금)", "kwords")
                else editText("내 이름·닉네임", "멘션으로 찾을 내 이름", "kme")
            }
        }
        card.addView(tv(if (keyword) "키워드 알림" else "멘션 알림", 19f, true))
        card.addView(tv(
            if (terms.isEmpty()) "눌러서 키워드를 등록하면 그 단어가 들어간 메시지만 모아 보여줘요 ›"
            else (if (keyword) "키워드: " else "찾는 말: ") + terms.joinToString(", ") + "   (눌러서 편집 ›)",
            14f, false, TIME).apply { setPadding(0, d(4), 0, 0) })
        list.addView(card)

        if (terms.isEmpty()) return
        val rows = db.matching(terms, 120)
        if (rows.isEmpty()) {
            list.addView(tv("해당하는 메시지가 없어요", 15f, false, TIME).apply {
                gravity = Gravity.CENTER; setPadding(0, d(50), 0, 0)
            })
        }
        for (m in rows) list.addView(feedRow(m, terms, db))
    }

    private fun feedRow(m: KakaoDb.Row, terms: List<String>, db: KakaoDb): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(d(16), d(12), d(16), d(12))
            setOnClickListener {
                room = m.room; onlyDeleted = false; onlyPhotos = false; query = ""; limit = 150
                render()
            }
        }
        row.addView(AvatarView(this).apply { bmp = personBmp(m.room, m.sender, db) },
            LinearLayout.LayoutParams(d(46), d(46)))
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(12), 0, 0, 0)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val who = if (m.sender == m.room) m.room else "${m.room} · ${m.sender}"
        head.addView(tv(who, 14f, true, NAME).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(tv(stamp(m.ts), 12f, false, TIME))
        c.addView(head)
        c.addView(tv(highlight(m.body, terms), 16f).apply {
            setPadding(0, d(4), 0, 0)
            maxLines = 4; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f))
        return row
    }

    // ---------- 아래 메뉴 ----------
    private fun bottomNav(total: Int): View {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        outer.addView(View(this).apply { setBackgroundColor(0xFF3A3A3C.toInt()) },
            LinearLayout.LayoutParams(MATCH, d(1)))
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val items = listOf(Triple("보관함", KI.CHAT, 0), Triple("키워드", KI.HASH, 1),
            Triple("멘션", KI.AT, 2), Triple("더보기", KI.MORE, 3))
        for ((label, ki, idx) in items) {
            val sel = idx == tab
            val tint = if (sel) Color.WHITE else TIME
            val item = FrameLayout(this).apply {
                setOnClickListener {
                    if (idx == 3) moreMenu() else { tab = idx; render() }
                }
                layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            }
            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, d(8), 0, d(8))
            }
            inner.addView(KIcon(this, ki, tint), LinearLayout.LayoutParams(d(30), d(30)))
            inner.addView(tv(label, 12f, sel, tint).apply {
                gravity = Gravity.CENTER; setPadding(0, d(2), 0, 0)
            })
            item.addView(inner, FrameLayout.LayoutParams(MATCH, WRAP))
            if (idx == 0 && total > 0) {
                item.addView(badge(total), FrameLayout.LayoutParams(WRAP, d(22),
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { leftMargin = d(40); topMargin = d(2) })
            }
            bar.addView(item)
        }
        outer.addView(bar)
        return outer
    }

    // ---------- 대화 화면 ----------
    private fun showRoom() {
        val db = KakaoDb.get(this)
        val name = room ?: return
        markRead(name)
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
        head.addView(roomAvatar(name, db.isGroup(name), db, true), LinearLayout.LayoutParams(d(40), d(40)))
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
                setColor(YELLOW)
            }
            addView(KIcon(context, KI.TRASH, if (onlyDeleted) 0xFFE0533D.toInt() else DARK),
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
                background = shape(CARD, d(16))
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
            content.addView(msgRow(m, name, newGroup, showTime, db))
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
            background = shape(CARD, d(14))
        })
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = d(14); bottomMargin = d(8)
        }
    }

    private fun msgRow(m: KakaoDb.Row, name: String, newGroup: Boolean, showTime: Boolean, db: KakaoDb): View {
        val sw = resources.displayMetrics.widthPixels
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = d(if (newGroup) 12 else 3) }
        }
        if (newGroup) {
            row.addView(AvatarView(this).apply { bmp = personBmp(name, m.sender, db) },
                LinearLayout.LayoutParams(d(44), d(44)))
        } else row.addView(View(this), LinearLayout.LayoutParams(d(44), 1))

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
