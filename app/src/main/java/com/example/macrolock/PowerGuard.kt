package com.example.macrolock

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** 전원 끄기 메뉴가 뜨면 PIN을 요구합니다 */
class PowerGuard(private val svc: AccessibilityService) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val h = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var allowUntil = 0L
    private var lastScan = 0L

    private val offKeys = listOf("전원 끄기", "전원 종료", "Power off", "Shut down")
    private val restartKeys = listOf("다시 시작", "재시작", "Restart", "Reboot")

    private val autoHide = Runnable { hideOverlay() }

    private val poll = object : Runnable {
        override fun run() {
            try {
                if (overlay == null && enabled() && SystemClock.uptimeMillis() >= allowUntil) {
                    val pm = svc.getSystemService(Context.POWER_SERVICE) as PowerManager
                    if (pm.isInteractive && powerMenuShowing()) trigger()
                }
            } catch (_: Exception) {}
            h.postDelayed(this, 400)
        }
    }

    init { h.postDelayed(poll, 400) }

    private fun enabled() = Pw.isSet(svc) &&
        svc.getSharedPreferences("lock", Context.MODE_PRIVATE).getBoolean("pg_on", false)

    fun destroy() {
        h.removeCallbacksAndMessages(null)
        hideOverlay()
    }

    /** 창이 바뀔 때 호출. 창 상태 변경 이벤트면 e가 들어옴 */
    fun onWindowEvent(e: AccessibilityEvent?) {
        if (overlay != null || !enabled()) return
        val now = SystemClock.uptimeMillis()
        if (now < allowUntil) return

        if (e != null && e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = e.className?.toString() ?: ""
            val pkg = e.packageName?.toString() ?: ""
            val txt = e.text.joinToString(" ")
            val byClass = cls.contains("GlobalActions", true) ||
                cls.contains("PowerMenu", true) || cls.contains("Shutdown", true)
            val byText = offKeys.any { txt.contains(it, true) } &&
                pkg != svc.packageName && !pkg.contains("settings", true)
            if (byClass || byText) { trigger(); return }
        }

        if (now - lastScan < 150) return
        lastScan = now
        if (powerMenuShowing()) trigger()
    }

    private fun candidate(w: AccessibilityWindowInfo, pkg: String): Boolean {
        if (pkg.isEmpty() || pkg == svc.packageName || pkg.contains("settings", true)) return false
        return w.type == AccessibilityWindowInfo.TYPE_SYSTEM ||
            pkg == "com.android.systemui" || pkg.startsWith("com.samsung.android")
    }

    private fun powerMenuShowing(): Boolean {
        try {
            for (w in svc.windows) {
                val r = w.root ?: continue
                try {
                    val pkg = r.packageName?.toString() ?: ""
                    if (candidate(w, pkg) && hasPowerText(r)) return true
                } finally {
                    @Suppress("DEPRECATION") r.recycle()
                }
            }
        } catch (_: Exception) {}
        return false
    }

    /** '전원 끄기'와 '다시 시작'이 같은 창에 함께 있을 때만 전원 메뉴로 판단 */
    private fun hasPowerText(root: AccessibilityNodeInfo): Boolean {
        var off = false
        var restart = false
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var n = 0
        while (q.isNotEmpty() && n < 250) {
            val node = q.removeFirst()
            n++
            val t = "${node.text ?: ""}|${node.contentDescription ?: ""}"
            if (!off && offKeys.any { t.contains(it, true) }) off = true
            if (!restart && restartKeys.any { t.contains(it, true) }) restart = true
            if (off && restart) return true
            for (i in 0 until node.childCount) node.getChild(i)?.let { q.add(it) }
        }
        return false
    }

    // ---------- 진단 ----------
    fun scheduleDump(delayMs: Long) {
        h.postDelayed({ ClickService.lastDump = dump() }, delayMs)
    }

    private fun dump(): String {
        val sb = StringBuilder()
        try {
            val ws = svc.windows
            sb.append("창 ${ws.size}개 (PIN요구=${enabled()})\n")
            for (w in ws) {
                val r = w.root
                sb.append("• type=${w.type} layer=${w.layer} pkg=${r?.packageName} cls=${r?.className}\n")
                if (r != null) {
                    val q = ArrayDeque<AccessibilityNodeInfo>()
                    q.add(r)
                    var n = 0
                    val texts = ArrayList<String>()
                    while (q.isNotEmpty() && n < 120) {
                        val node = q.removeFirst()
                        n++
                        val t = node.text?.toString() ?: node.contentDescription?.toString()
                        if (!t.isNullOrBlank()) texts.add(t.take(20))
                        for (i in 0 until node.childCount) node.getChild(i)?.let { q.add(it) }
                    }
                    if (texts.isNotEmpty()) sb.append("   글자: ${texts.take(25).joinToString(" / ")}\n")
                }
            }
        } catch (ex: Exception) {
            sb.append("오류: ${ex.message}")
        }
        return sb.toString()
    }

    // ---------- 차단 ----------
    private fun trigger() {
        showOverlay()
        // 전원 메뉴를 닫음 (닫히지 않으면 홈으로)
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        h.postDelayed({
            if (overlay != null && powerMenuShowing())
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        }, 350)
    }

    private fun ok() {
        allowUntil = SystemClock.uptimeMillis() + 40_000L
        hideOverlay()
        h.postDelayed({
            if (!powerMenuShowing())
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
        }, 250)
    }

    private fun touch() {
        h.removeCallbacks(autoHide)
        h.postDelayed(autoHide, 45_000L)
    }

    private fun hideOverlay() {
        h.removeCallbacks(autoHide)
        overlay?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        overlay = null
    }

    private fun showOverlay() {
        if (overlay != null) return
        val dm = svc.resources.displayMetrics
        fun d(v: Int) = (v * dm.density).toInt()
        val land = dm.widthPixels > dm.heightPixels
        val pin = StringBuilder()

        val root = FrameLayout(svc).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
        }
        val title = TextView(svc).apply {
            text = "🔒 전원 끄기 확인"
            textSize = if (land) 18f else 20f
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }
        val sub = TextView(svc).apply {
            text = "PIN을 입력하면 전원 메뉴가 열립니다"
            textSize = 13f; setTextColor(0xFFC9BC9A.toInt()); gravity = Gravity.CENTER
            setPadding(0, d(2), 0, d(8))
        }
        val disp = TextView(svc).apply {
            textSize = if (land) 22f else 26f
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(0, 0, 0, d(6))
        }
        fun refresh() { disp.text = if (pin.isEmpty()) "PIN 입력" else "●".repeat(pin.length) }
        refresh()

        val keyH = if (land) ((dm.heightPixels - d(70)) / 4).coerceIn(d(36), d(56)) else d(60)
        fun key(t: String, a: () -> Unit) = Button(svc).apply {
            text = t
            textSize = if (land) 18f else 20f
            minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0
            setPadding(0, 0, 0, 0)
            setOnClickListener { touch(); a() }
            layoutParams = LinearLayout.LayoutParams(0, keyH, 1f)
        }

        val pad = LinearLayout(svc).apply { orientation = LinearLayout.VERTICAL }
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"),
            listOf("7", "8", "9"), listOf("지움", "0", "확인"))
        for (r in rows) {
            val lr = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in r) lr.addView(key(k) {
                when (k) {
                    "지움" -> { if (pin.isNotEmpty()) pin.deleteCharAt(pin.length - 1); refresh() }
                    "확인" -> {
                        if (Pw.check(svc, pin.toString())) ok()
                        else {
                            pin.clear(); refresh()
                            Toast.makeText(svc, "PIN이 틀렸습니다", Toast.LENGTH_SHORT).show()
                        }
                    }
                    else -> { if (pin.length < 12) pin.append(k); refresh() }
                }
            })
            pad.addView(lr)
        }
        val cancel = Button(svc).apply {
            text = "취소"
            if (land) { minHeight = 0; minimumHeight = d(40) }
            setOnClickListener { hideOverlay() }
        }

        if (land) {
            val box = LinearLayout(svc).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(16), d(12), d(16), d(12))
                setBackgroundColor(0xFF222222.toInt())
            }
            val left = LinearLayout(svc).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(d(8), 0, d(16), 0)
            }
            left.addView(title)
            left.addView(sub)
            left.addView(disp)
            left.addView(cancel, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            box.addView(left, LinearLayout.LayoutParams(d(210), LinearLayout.LayoutParams.WRAP_CONTENT))
            box.addView(pad, LinearLayout.LayoutParams(d(260), LinearLayout.LayoutParams.WRAP_CONTENT))
            root.addView(box, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER))
        } else {
            val box = LinearLayout(svc).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d(20), d(20), d(20), d(20))
                setBackgroundColor(0xFF222222.toInt())
            }
            box.addView(title)
            box.addView(sub)
            box.addView(disp)
            box.addView(pad)
            box.addView(cancel)
            root.addView(box, FrameLayout.LayoutParams(
                d(320), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.OPAQUE
        )
        if (Build.VERSION.SDK_INT >= 28)
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        try {
            wm.addView(root, lp)
            overlay = root
            touch()
        } catch (_: Exception) {}
    }
}
