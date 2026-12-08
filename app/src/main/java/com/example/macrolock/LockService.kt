package com.example.macrolock

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import kotlin.math.abs

private class MaxScroll(ctx: Context, private val maxH: () -> Int) : ScrollView(ctx) {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(maxH(), View.MeasureSpec.AT_MOST))
    }
}

class LockService : Service() {
    private lateinit var wm: WindowManager
    private var lockWm: WindowManager? = null
    private val h = Handler(Looper.getMainLooper())
    private var alive = true

    private var root: FrameLayout? = null
    private var rootShown = false
    private var marker: View? = null
    private val lockViews = mutableListOf<View>()
    private var lockBg: View? = null
    private var lockBgLp: WindowManager.LayoutParams? = null
    private var lockPass = false
    private var padView: View? = null
    private lateinit var icon: TextView
    private lateinit var panel: LinearLayout
    private lateinit var rootLp: WindowManager.LayoutParams

    private var aiView: View? = null
    private var aiText: TextView? = null
    private lateinit var aiLp: WindowManager.LayoutParams

    private var clicking = false
    private var picking = false
    private var cx = 0f
    private var cy = 0f
    private var interval = 1000L
    private var taps = 0
    private var lastTap = 0L
    private lateinit var statusTv: TextView
    private lateinit var intervalTv: TextView
    private lateinit var clickBtn: Button
    private lateinit var posBtn: Button
    private lateinit var saverBtn: Button

    // 잠금 화면: 경과 시간 + 단계별 배경
    private var lockStartMs = 0L
    private var lockTimerTv: TextView? = null
    private var lockImg: ImageView? = null
    private var lockStage = -1
    private var lockSaver = false
    private var saverBox: View? = null
    private val STAGE_MS = 2L * 60 * 60 * 1000      // 2시간마다 배경 변경
    private val SCRIM = 0x73000000                    // 사진 어둡게 (값이 작을수록 밝아짐)

    // 비상 해제
    private val EMERGENCY_TAPS = 10                   // 몇 번 터치하면 비상 해제할지
    private val EMERGENCY_SECONDS = 60                // 비상 해제 유지 시간(초)
    private var eTaps = 0
    private var eLast = 0L
    private var emergencyView: View? = null
    private var emergencyTv: TextView? = null
    private var emergencyPass = false
    private var emergencyStart = 0L
    private var emergencyLeft = 0

    private val NF = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    private val NL = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    private val NT = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    private val WRAP = WindowManager.LayoutParams.WRAP_CONTENT
    private val MATCH = WindowManager.LayoutParams.MATCH_PARENT

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun prefs() = getSharedPreferences("lock", Context.MODE_PRIVATE)

    private fun wlp(w: Int, hh: Int, flags: Int, fmt: Int = PixelFormat.TRANSLUCENT) =
        WindowManager.LayoutParams(w, hh,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, fmt)

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> {
        val m = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return Pair(m.widthPixels, m.heightPixels)
    }

    private fun statusBarH(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun decodeRes(id: Int): Bitmap? = try {
        BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
    } catch (_: Throwable) { null }

    private val clickLoop = object : Runnable {
        override fun run() {
            if (!clicking) return
            doClick()
            h.postDelayed(this, interval)
        }
    }

    private fun setPassThrough(on: Boolean) {
        val v = lockBg ?: return
        val lp = lockBgLp ?: return
        lp.flags = if (on) lp.flags or NT else lp.flags and NT.inv()
        try { lockWm?.updateViewLayout(v, lp) } catch (_: Exception) {}
    }

    private fun doClick() {
        val svc = ClickService.instance ?: return
        if (lockBg == null || lockPass) { svc.click(cx, cy); return }
        setPassThrough(true)
        h.postDelayed({
            svc.click(cx, cy) { h.post { setPassThrough(false) } }
            h.postDelayed({ setPassThrough(false) }, 400)
        }, 40)
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val ch = "lock"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "잠금", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, ch)
            .setContentTitle("클릭 락 작동 중")
            .setSmallIcon(android.R.drawable.ic_lock_lock).build())
        if (root != null) return START_NOT_STICKY
        alive = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        cx = prefs().getFloat("cx", 0f)
        cy = prefs().getFloat("cy", 0f)
        interval = prefs().getLong("iv", 1000L)
        rootLp = wlp(WRAP, WRAP, NF or NL).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(8); y = dp(100)
        }
        buildRoot()
        wm.addView(root, rootLp)
        rootShown = true
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        h.postDelayed({
            if (!alive) return@postDelayed
            aiView?.let {
                val sw = screenSize().first
                aiLp.width = minOf((sw * 0.96).toInt(), dp(820))
                try { wm.updateViewLayout(it, aiLp) } catch (_: Exception) {}
                fixPosition(aiLp, it)
            }
            root?.let { if (rootShown) fixPosition(rootLp, it) }
        }, 300)
    }

    // ---------- 공통 UI ----------
    private fun btn(label: String, a: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f
        setOnClickListener { a() }
    }

    private fun smallBtn(label: String, a: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 14f
        minWidth = 0; minimumWidth = dp(48)
        minHeight = 0; minimumHeight = dp(44)
        setPadding(dp(6), 0, dp(6), 0)
        setOnClickListener { a() }
    }

    private fun row2(a: View, b: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(a, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(b, LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    private fun drag(
        handle: View, target: View, lp: WindowManager.LayoutParams,
        full: Boolean = false, onTap: (() -> Unit)? = null
    ) {
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        var offX = 0; var offY = 0; var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false
                    val loc = IntArray(2)
                    target.getLocationOnScreen(loc)
                    offX = loc[0] - lp.x; offY = loc[1] - lp.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - tx; val dy = e.rawY - ty
                    if (!moved && (abs(dx) > dp(8) || abs(dy) > dp(8))) moved = true
                    if (moved) {
                        val (sw, sh) = screenSize()
                        val keepX = if (full) target.width else dp(80)
                        val keepY = if (full) target.height else dp(100)
                        val minX = -offX
                        val maxX = maxOf(minX, sw - offX - keepX)
                        val minY = statusBarH() - offY
                        val maxY = maxOf(minY, sh - offY - keepY)
                        lp.x = (sx + dx.toInt()).coerceIn(minX, maxX)
                        lp.y = (sy + dy.toInt()).coerceIn(minY, maxY)
                        try { wm.updateViewLayout(target, lp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) onTap?.invoke()
            }
            true
        }
    }

    private fun fixPosition(lp: WindowManager.LayoutParams, v: View) {
        v.postDelayed({
            try {
                if (!alive || !v.isAttachedToWindow) return@postDelayed
                val loc = IntArray(2)
                v.getLocationOnScreen(loc)
                val offX = loc[0] - lp.x; val offY = loc[1] - lp.y
                val (sw, sh) = screenSize()
                val minX = -offX
                val maxX = maxOf(minX, sw - offX - v.width)
                val minY = statusBarH() - offY
                val maxY = maxOf(minY, sh - offY - v.height)
                val nx = lp.x.coerceIn(minX, maxX)
                val ny = lp.y.coerceIn(minY, maxY)
                if (nx != lp.x || ny != lp.y) {
                    lp.x = nx; lp.y = ny
                    wm.updateViewLayout(v, lp)
                }
            } catch (_: Exception) {}
        }, 150)
    }

    private fun refreshStatus() {
        statusTv.text = if (cx == 0f && cy == 0f) "클릭 위치: 미지정"
        else "클릭 위치: (${cx.toInt()}, ${cy.toInt()})"
        intervalTv.text = "간격 ${"%.1f".format(interval / 1000.0)}초"
    }

    private fun setInterval(v: Long) {
        interval = v.coerceIn(200L, 10000L)
        prefs().edit().putLong("iv", interval).apply()
        refreshStatus()
    }

    private fun step() = if (interval < 2000) 100L else 500L

    private fun setExpanded(open: Boolean) {
        icon.visibility = if (open) View.GONE else View.VISIBLE
        panel.visibility = if (open) View.VISIBLE else View.GONE
        try { wm.updateViewLayout(root, rootLp) } catch (_: Exception) {}
        root?.let { fixPosition(rootLp, it) }
    }

    private fun saverLabel() =
        if (prefs().getBoolean("saver", false)) "🔋 절전 잠금: 켜짐" else "🔋 절전 잠금: 꺼짐"

    private fun toggleSaver() {
        val on = !prefs().getBoolean("saver", false)
        prefs().edit().putBoolean("saver", on).apply()
        saverBtn.text = saverLabel()
        toast(if (on) "다음 잠금부터 시계와 잠금 시간만 보여요" else "절전 잠금을 껐어요")
    }

    private fun buildRoot() {
        val fr = FrameLayout(this)

        icon = TextView(this).apply {
            text = "🎯"; textSize = 22f; gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xEE0B1220.toInt()); setStroke(dp(2), 0xFFE8B84A.toInt())
            }
        }
        fr.addView(icon, FrameLayout.LayoutParams(dp(52), dp(52)))
        drag(icon, fr, rootLp) { setExpanded(true) }

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(0xEE0B1220.toInt()); cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0x66E8B84A)
            }
            visibility = View.GONE
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "☰ 여기를 잡고 이동"
            setTextColor(Color.WHITE); textSize = 14f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(52)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        header.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(smallBtn("▼") { setExpanded(false) })
        header.addView(smallBtn("✕") { stopSelf() })

        statusTv = TextView(this).apply {
            setTextColor(0xFFC9BC9A.toInt()); textSize = 12f
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        intervalTv = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
        }
        val ivRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        ivRow.addView(smallBtn("−") { setInterval(interval - step()) })
        ivRow.addView(intervalTv, LinearLayout.LayoutParams(0, WRAP, 1f))
        ivRow.addView(smallBtn("+") { setInterval(interval + step()) })

        clickBtn = btn("▶ 클릭 시작") { toggleClick() }
        posBtn = btn("⌖ 위치 지정") { togglePick() }
        saverBtn = btn(saverLabel()) { toggleSaver() }

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(statusTv)
        content.addView(ivRow)
        content.addView(row2(btn("🔍 검색") { askAi(true) }, btn("📝 풀이") { askAi(false) }))
        content.addView(row2(clickBtn, posBtn))
        content.addView(saverBtn)
        content.addView(row2(btn("🌙 암전 잠금") { lock(true) }, btn("🔒 완전 잠금") { lock(false) }))
        refreshStatus()

        val sc = MaxScroll(this) { (screenSize().second * 0.7).toInt() }.apply { addView(content) }
        panel.addView(header)
        panel.addView(sc)
        fr.addView(panel, FrameLayout.LayoutParams(dp(250), WRAP))

        drag(title, fr, rootLp)
        drag(panel, fr, rootLp)
        root = fr
    }

    // ---------- AI ----------
    private fun prompt(search: Boolean) = if (search)
        "이 화면에 보이는 내용을 한국어로 설명하고, 필요하면 웹 검색으로 정보를 찾아서 핵심만 간단히 정리해줘. 마크다운 서식 없이 일반 텍스트로 답해줘."
    else
        "이 화면에 있는 문제를 풀어줘. 한국어로 정답을 맨 위에 먼저 쓰고, 그 아래에 간단한 풀이 과정을 써줘. 객관식이면 정답 번호를 먼저 말해줘. 마크다운 서식 없이 일반 텍스트로 답해줘."

    private fun askAi(search: Boolean) {
        val key = prefs().getString("gkey", "") ?: ""
        if (key.isBlank()) { toast("앱 첫 화면에서 API 키를 저장하세요"); return }
        val svc = ClickService.instance
        if (svc == null) { toast("접근성 서비스를 먼저 켜세요 (앱 첫 화면)"); return }
        val model = prefs().getString("gmodel", "qwen/qwen3.8-27b") ?: "qwen/qwen3.8-27b"

        closeAi()
        setExpanded(false)
        root?.visibility = View.INVISIBLE
        h.postDelayed({
            svc.screenshot { bmp, err ->
                root?.visibility = View.VISIBLE
                if (bmp == null) {
                    showAi(err ?: "캡처에 실패했습니다")
                    return@screenshot
                }
                showAi("분석 중... ⏳")
                Thread {
                    val result = try {
                        Gemini.ask(bmp, prompt(search), key, model, search)
                    } catch (e: Exception) {
                        "오류: ${e.message}"
                    }
                    h.post { showAi(result) }
                }.start()
            }
        }, 250)
    }

    private fun showAi(msg: String) {
        if (!alive) return
        if (aiView == null) buildAi2()
        aiText?.text = styleAi(msg)
    }

    /** 게임 자막 스타일 AI 답변 박스 */
    private fun buildAi2() {
        val (sw, _) = screenSize()
        val w = minOf((sw * 0.96).toInt(), dp(820))
        val narrow = w < dp(520)
        val ps = if (narrow) dp(64) else dp(92)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val portrait = PortraitView(this)
        box.addView(portrait, LinearLayout.LayoutParams(ps, ps).apply { rightMargin = dp(8) })

        val frame = AiFrame(this)
        frame.minimumHeight = (ps * 0.78f).toInt()
        val tv = TextView(this).apply {
            setTextColor(0xFFC9C9C9.toInt())
            textSize = if (narrow) 14f else 17f
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setLineSpacing(0f, 1.15f)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val sc = MaxScroll(this) { (screenSize().second * 0.45).toInt() }.apply {
            isVerticalScrollBarEnabled = false
            addView(tv)
        }
        frame.addView(sc, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_VERTICAL))
        box.addView(frame, LinearLayout.LayoutParams(0, WRAP, 1f))

        fun pill(t: String, a: () -> Unit) = TextView(this).apply {
            text = t; textSize = 12f; setTextColor(0xFFD0D0D0.toInt()); gravity = Gravity.CENTER
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(0xCC101010.toInt()); cornerRadius = dp(10).toFloat()
                setStroke(dp(1), 0xFF8A8A8A.toInt())
            }
            setOnClickListener { a() }
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) }
        }

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(2), 0)
        }
        val q = FrameLayout(this)
        q.addView(TextView(this).apply {
            text = "?"; textSize = 18f; setTextColor(0xFFD0D0D0.toInt())
            gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE6101010.toInt()); setStroke(dp(2), 0xFFB5B5B5.toInt())
            }
        }, FrameLayout.LayoutParams(dp(38), dp(38)))
        q.addView(TextView(this).apply {
            text = "!"; textSize = 9f; setTextColor(Color.WHITE)
            gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE8672A.toInt()) }
        }, FrameLayout.LayoutParams(dp(15), dp(15), Gravity.TOP or Gravity.END))
        right.addView(q, LinearLayout.LayoutParams(dp(38), dp(38)))
        if (!narrow) {
            right.addView(TextView(this).apply {
                text = (prefs().getString("gmodel", "AI") ?: "AI").substringAfterLast('/')
                textSize = 11f; setTextColor(0xFFB5B5B5.toInt()); gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(4), 0, dp(2))
            })
        }
        right.addView(pill("복사") { copyAi() })
        right.addView(pill("닫기") { closeAi() })
        box.addView(right, LinearLayout.LayoutParams(WRAP, WRAP))

        aiLp = wlp(w, WRAP, NF or NL).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (sw - w) / 2
            y = (screenSize().second * 0.5).toInt()
        }
        drag(portrait, box, aiLp)
        drag(right, box, aiLp)
        wm.addView(box, aiLp)
        aiView = box
        aiText = tv
        fixPosition(aiLp, box)
    }

    /** 첫 줄(정답/요약)을 굵고 크게, 나머지(해설)는 작은 회색으로 */
    private fun styleAi(msg: String): CharSequence {
        val i = msg.indexOf('\n')
        if (i <= 0 || msg.startsWith("오류") || msg.startsWith("분석")) return msg
        val sb = android.text.SpannableStringBuilder(msg)
        val ex = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, i, ex)
        sb.setSpan(android.text.style.RelativeSizeSpan(1.3f), 0, i, ex)
        sb.setSpan(android.text.style.ForegroundColorSpan(Color.WHITE), 0, i, ex)
        sb.setSpan(android.text.style.ForegroundColorSpan(0xFFB5B5B5.toInt()), i + 1, msg.length, ex)
        return sb
    }

    private fun copyAi() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ai", aiText?.text ?: ""))
        toast("복사됨")
    }

    private fun closeAi() {
        aiView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        aiView = null
        aiText = null
    }

    // ---------- 클릭 ----------
    private fun toggleClick() {
        if (clicking) { stopClick(); return }
        if (ClickService.instance == null) { toast("접근성 서비스를 먼저 켜세요 (앱 첫 화면)"); return }
        if (cx == 0f && cy == 0f) { toast("먼저 클릭 위치를 지정하세요"); return }
        clicking = true
        clickBtn.text = "■ 클릭 정지"
        h.post(clickLoop)
    }

    private fun stopClick() {
        clicking = false
        h.removeCallbacks(clickLoop)
        if (::clickBtn.isInitialized) clickBtn.text = "▶ 클릭 시작"
    }

    private fun togglePick() {
        if (!picking) {
            stopClick()
            picking = true
            posBtn.text = "✔ 위치 확정"
            showMarker()
        } else {
            marker?.let { m ->
                val loc = IntArray(2)
                m.getLocationOnScreen(loc)
                cx = loc[0] + m.width / 2f
                cy = loc[1] + m.height / 2f
                prefs().edit().putFloat("cx", cx).putFloat("cy", cy).apply()
                try { wm.removeView(m) } catch (_: Exception) {}
            }
            marker = null
            picking = false
            posBtn.text = "⌖ 위치 지정"
            refreshStatus()
        }
    }

    private fun showMarker() {
        val size = dp(64)
        val m = TextView(this).apply {
            text = "＋"; textSize = 28f; gravity = Gravity.CENTER
            setTextColor(Color.RED)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x33FF0000); setStroke(dp(3), Color.RED)
            }
        }
        val (sw, sh) = screenSize()
        val lp = wlp(size, size, NF or NL).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (cx > 0f) (cx - size / 2).toInt() else sw / 2 - size / 2
            y = if (cy > 0f) (cy - size / 2).toInt() else sh / 2 - size / 2
        }
        drag(m, m, lp, full = true)
        wm.addView(m, lp)
        marker = m
    }

    // ---------- 잠금 ----------
    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    }

    private fun applyStageImage(stage: Int) {
        val iv = lockImg ?: return
        if (stage <= 0) { iv.setImageDrawable(null); return }
        val id = resources.getIdentifier("lock_bg$stage", "drawable", packageName)
        val bmp = if (id != 0) decodeRes(id) else null
        if (bmp != null) iv.setImageBitmap(bmp) else iv.setImageDrawable(null)
    }

    private val lockTick = object : Runnable {
        override fun run() {
            if (lockBg == null) return
            val el = SystemClock.elapsedRealtime() - lockStartMs

            if (lockSaver) {
                // 절전: 30초마다 한 번만 갱신, 글자 위치를 조금씩 옮겨 화면 잔상 방지
                val m = el / 60000
                lockTimerTv?.text = when {
                    m < 1 -> "방금 잠금"
                    m < 60 -> "잠금 ${m}분"
                    else -> "잠금 ${m / 60}시간 ${m % 60}분"
                }
                saverBox?.let {
                    val r = java.util.Random()
                    it.translationX = (r.nextInt(dp(48)) - dp(24)).toFloat()
                    it.translationY = (r.nextInt(dp(48)) - dp(24)).toFloat()
                }
                h.postDelayed(this, 30_000L)
                return
            }

            val stage = minOf((el / STAGE_MS).toInt(), 3)
            if (stage != lockStage) { lockStage = stage; applyStageImage(stage) }
            val next = if (stage < 3) "다음 배경까지 ${fmt((stage + 1) * STAGE_MS - el)}" else "마지막 배경"
            lockTimerTv?.text = "⏱ ${fmt(el)}\n$next"
            h.postDelayed(this, 1000)
        }
    }

    private fun lock(pass: Boolean) {
        if (!Pw.isSet(this)) { toast("앱 첫 화면에서 PIN을 먼저 저장하세요"); return }
        if (picking) togglePick()
        closeAi()
        if (rootShown) { try { wm.removeView(root) } catch (_: Exception) {}; rootShown = false }
        showLock(pass, 0L)
    }

    /** 잠금 화면 위에서 빠르게 N번 터치하면 비상 해제 */
    private fun countEmergencyTap() {
        val now = SystemClock.uptimeMillis()
        eTaps = if (now - eLast < 1500) eTaps + 1 else 1
        eLast = now
        if (eTaps >= EMERGENCY_TAPS) {
            eTaps = 0
            h.post { emergency() }
        }
    }

    private fun showLock(pass: Boolean, keepStart: Long) {
        val svc = ClickService.instance
        val mgr = if (svc != null) svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager else wm
        val type = if (svc != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        lockWm = mgr
        lockPass = pass
        val saverOn = prefs().getBoolean("saver", false)
        lockSaver = saverOn

        val base = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or NL or NF
        val dim = pass && svc == null

        val bg = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        var iv: ImageView? = null
        val tv = TextView(this).apply {
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
        }

        if (saverOn) {
            // 절전: 검은 화면 + 현재 시각 + 잠금 시간만
            tv.textSize = 15f
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                alpha = 0.5f
            }
            box.addView(InfoText(this, 40f, false, true))
            box.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
            bg.addView(box, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            saverBox = box
        } else {
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setColorFilter(SCRIM, PorterDuff.Mode.SRC_ATOP)
            }
            iv = img
            bg.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
            tv.textSize = 18f
            tv.alpha = 0.6f
            tv.setShadowLayer(6f, 0f, 1f, Color.BLACK)
            bg.addView(tv, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                .apply { topMargin = dp(48) })

            // 시계 + 날씨 + 시간별 예보
            val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val infoBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                alpha = 0.9f
            }
            infoBox.addView(InfoText(this, if (land) 18f else 36f, land))
            infoBox.addView(HourlyView(this).apply {
                background = GradientDrawable().apply {
                    setColor(0x66000000); cornerRadius = dp(16).toFloat()
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
            bg.addView(infoBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP)
                .apply { topMargin = dp(110); leftMargin = dp(12); rightMargin = dp(12) })
        }

        if (!pass) bg.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) countEmergencyTap()
            true
        }

        val bgLp = WindowManager.LayoutParams(
            MATCH, MATCH, type,
            if (pass) base or NT else base,
            if (dim) PixelFormat.TRANSLUCENT else PixelFormat.OPAQUE
        )
        if (dim) bgLp.alpha = 0.79f
        if (saverOn) bgLp.screenBrightness = 0.01f
        if (Build.VERSION.SDK_INT >= 28)
            bgLp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        mgr.addView(bg, bgLp)
        lockViews.add(bg)
        lockBg = bg
        lockBgLp = bgLp
        lockImg = iv
        lockTimerTv = tv
        lockStartMs = if (keepStart > 0L) keepStart else SystemClock.elapsedRealtime()
        lockStage = -1
        h.post(lockTick)

        val hint = TextView(this).apply {
            text = "🔒 3번 탭"; textSize = 20f
            setTextColor(Color.WHITE); alpha = 0.35f
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setOnClickListener {
                countEmergencyTap()
                val now = SystemClock.uptimeMillis()
                taps = if (now - lastTap < 2000) taps + 1 else 1
                lastTap = now
                if (taps >= 3) { taps = 0; showPad(mgr, type) }
            }
        }
        val hLp = WindowManager.LayoutParams(WRAP, WRAP, type, NF or NL, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.BOTTOM or Gravity.END; x = dp(48); y = dp(48) }
        mgr.addView(hint, hLp)
        lockViews.add(hint)
    }

    private fun showPad(mgr: WindowManager, type: Int) {
        if (padView != null) return
        val pad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            setBackgroundColor(0xFF222222.toInt())
        }
        val pin = StringBuilder()
        val disp = TextView(this).apply {
            textSize = 26f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            text = "PIN 입력"; setPadding(0, 0, 0, dp(12))
        }
        fun refresh() { disp.text = if (pin.isEmpty()) "PIN 입력" else "●".repeat(pin.length) }
        fun key(label: String, a: () -> Unit) = Button(this).apply {
            text = label; textSize = 20f; setOnClickListener { a() }
            layoutParams = LinearLayout.LayoutParams(0, dp(60), 1f)
        }
        pad.addView(InfoText(this, 18f), LinearLayout.LayoutParams(MATCH, WRAP))
        if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
            pad.addView(HourlyView(this, true), LinearLayout.LayoutParams(MATCH, WRAP))
        pad.addView(disp)
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"),
            listOf("7", "8", "9"), listOf("지움", "0", "확인"))
        for (r in rows) {
            val lr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) lr.addView(key(k) {
                when (k) {
                    "지움" -> { if (pin.isNotEmpty()) pin.deleteCharAt(pin.length - 1); refresh() }
                    "확인" -> {
                        if (Pw.check(this, pin.toString())) unlock()
                        else { pin.clear(); refresh(); toast("PIN이 틀렸습니다") }
                    }
                    else -> { if (pin.length < 12) pin.append(k); refresh() }
                }
            })
            pad.addView(lr)
        }
        pad.addView(Button(this).apply {
            text = "취소"
            setOnClickListener {
                try { lockWm?.removeView(pad) } catch (_: Exception) {}
                lockViews.remove(pad)
                padView = null
            }
        })
        val lp = WindowManager.LayoutParams(dp(320), WRAP, type, NF or NL, PixelFormat.TRANSLUCENT)
            .apply {
                gravity = Gravity.CENTER
                if (lockSaver) screenBrightness = 0.6f   // PIN 입력 중에는 화면을 밝게
            }
        mgr.addView(pad, lp)
        padView = pad
        lockViews.add(pad)
    }

    private fun removeLockViews() {
        h.removeCallbacks(lockTick)
        lockImg?.setImageDrawable(null)
        for (v in lockViews) try { lockWm?.removeView(v) } catch (_: Exception) {}
        lockViews.clear()
        lockBg = null; lockBgLp = null; padView = null
        lockImg = null; lockTimerTv = null; saverBox = null
    }

    private fun unlock() {
        removeLockViews()
        if (!rootShown && root != null) {
            wm.addView(root, rootLp)
            rootShown = true
            setExpanded(false)
        }
    }

    // ---------- 비상 해제 ----------
    private val emergencyTick = object : Runnable {
        override fun run() {
            if (emergencyView == null) return
            if (emergencyLeft <= 0) { endEmergency(true); return }
            emergencyTv?.text =
                "🔓 비상 해제 중 · ${emergencyLeft}초 뒤 다시 잠깁니다\n전원 메뉴에서 '다시 시작'을 누르세요"
            emergencyLeft--
            h.postDelayed(this, 1000)
        }
    }

    private fun emergency() {
        if (lockBg == null || emergencyView != null) return
        emergencyPass = lockPass
        emergencyStart = lockStartMs
        removeLockViews()
        ClickService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
        showEmergencyBanner()
    }

    private fun showEmergencyBanner() {
        emergencyLeft = EMERGENCY_SECONDS
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(0xF20B1220.toInt()); cornerRadius = dp(16).toFloat()
                setStroke(dp(1), 0xFFE8B84A.toInt())
            }
        }
        val tv = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
        }
        emergencyTv = tv
        box.addView(tv)
        box.addView(row2(btn("다시 잠금") { endEmergency(true) }, btn("잠금 끝내기") { endEmergency(false) }))
        val w = minOf(dp(340), screenSize().first - dp(24))
        val lp = wlp(w, WRAP, NF or NL).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarH() + dp(8)
        }
        try { wm.addView(box, lp) } catch (_: Exception) {}
        emergencyView = box
        h.post(emergencyTick)
    }

    private fun endEmergency(relock: Boolean) {
        h.removeCallbacks(emergencyTick)
        emergencyView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        emergencyView = null
        emergencyTv = null
        if (relock) showLock(emergencyPass, emergencyStart) else unlock()
    }

    override fun onDestroy() {
        alive = false
        clicking = false
        h.removeCallbacksAndMessages(null)
        marker?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        emergencyView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        emergencyView = null
        closeAi()
        removeLockViews()
        if (rootShown) { try { wm.removeView(root) } catch (_: Exception) {} }
        marker = null; rootShown = false
        super.onDestroy()
    }
}
