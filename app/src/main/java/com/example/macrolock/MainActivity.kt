package com.example.macrolock

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.*
import java.security.MessageDigest

object Pw {
    private fun prefs(c: Context) = c.getSharedPreferences("lock", Context.MODE_PRIVATE)
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256")
        .digest("macrolock:$s".toByteArray()).joinToString("") { "%02x".format(it) }
    fun isSet(c: Context) = prefs(c).contains("h")
    fun save(c: Context, p: String) = prefs(c).edit().putString("h", hash(p)).apply()
    fun check(c: Context, p: String) = prefs(c).getString("h", null) == hash(p)
}

class MainActivity : Activity() {
    private var page = 0
    private var sv: ScrollView? = null
    private var resetScroll = false

    private val M = Ui.MATCH
    private val W = Ui.WRAP
    private val TXT = InputType.TYPE_CLASS_TEXT
    private val PASS = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun prefs() = getSharedPreferences("lock", Context.MODE_PRIVATE)
    private fun d(v: Int) = Ui.d(this, v)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun listenerOn() =
        (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "")
            .contains(packageName)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Ui.BG_TOP
        window.navigationBarColor = Ui.BG_BOT
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() { super.onResume(); build() }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 77 && res.any { it == PackageManager.PERMISSION_GRANTED }) useGps()
    }

    private fun go(p: Int) { page = p; resetScroll = true; build() }

    private fun decodeRes(id: Int): Bitmap? = try {
        BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
    } catch (_: Throwable) { null }

    private fun showMsg(msg: String) {
        Ui.dlg(this).setMessage(msg).setPositiveButton("확인", null).show()
    }

    // ================= 동작 =================
    private fun openPanel() {
        if (!Settings.canDrawOverlays(this)) {
            toast("오버레이 권한을 먼저 허용하세요")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
            return
        }
        startForegroundService(Intent(this, LockService::class.java))
        moveTaskToBack(true)
    }

    private fun kakaoAction() {
        if (listenerOn()) startActivity(Intent(this, KakaoActivity::class.java))
        else {
            toast("알림 접근을 켜주세요")
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun pinDialog() {
        val et = Ui.field(this, "새 PIN (숫자 4자리 이상)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(8), d(20), 0)
            addView(et)
        }
        Ui.dlg(this).setTitle(if (Pw.isSet(this)) "PIN 변경" else "PIN 설정").setView(box)
            .setPositiveButton("저장") { _, _ ->
                val s = et.text.toString()
                if (s.length < 4 || !s.all { it.isDigit() }) toast("숫자 4자리 이상 입력하세요")
                else { Pw.save(this, s); toast("저장됨"); build() }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun kmaDialog() {
        val et = Ui.field(this, "공공데이터포털 인증키", PASS)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(8), d(20), 0)
            addView(Ui.label(context,
                if (Weather.hasKey(context)) "저장된 키가 있습니다" else "저장된 키가 없습니다 (Open-Meteo 사용)",
                13f, Ui.SUB))
            addView(et)
        }
        Ui.dlg(this).setTitle("기상청 인증키").setView(box)
            .setPositiveButton("저장·테스트") { _, _ ->
                val k = et.text.toString().trim()
                if (k.isNotEmpty()) Weather.saveKey(this, k)
                toast("테스트 중...")
                Weather.test(this) { msg -> runOnUiThread { showMsg(msg); build() } }
            }
            .setNeutralButton("키 삭제") { _, _ ->
                Weather.saveKey(this, ""); toast("삭제됨"); build()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun locationDialog() {
        val et = Ui.field(this, "동네·주소 (예: 서울 강남구 역삼동)", TXT)
        val cur = prefs().getString("wfull", "") ?: ""
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(8), d(20), 0)
            addView(Ui.label(context, if (cur.isNotBlank()) cur else "위치가 설정되지 않았습니다", 13f, Ui.SUB))
            addView(et)
        }
        Ui.dlg(this).setTitle("날씨 위치").setView(box)
            .setPositiveButton("주소로 설정") { _, _ ->
                val q = et.text.toString().trim()
                if (q.isEmpty()) toast("동네나 주소를 입력하세요")
                else {
                    toast("찾는 중...")
                    Weather.setPlace(this, q) { res ->
                        runOnUiThread {
                            toast(if (res != null) "위치 저장됨" else "찾지 못했습니다. 시/구/동을 함께 적어보세요")
                            build()
                        }
                    }
                }
            }
            .setNeutralButton("📍 내 위치(GPS)") { _, _ -> useGps() }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun weatherDialog() {
        val head = Ui.label(this, "불러오는 중…", 16f, Color.WHITE, true)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(12), d(8), d(12), 0)
            addView(head)
            addView(HourlyView(context), LinearLayout.LayoutParams(M, W))
        }
        Weather.get(this) { r -> runOnUiThread { head.text = r?.current ?: "위치를 먼저 설정하세요" } }
        Ui.dlg(this).setTitle("날씨 정보").setView(box)
            .setPositiveButton("닫기", null)
            .setNeutralButton("위치 설정") { _, _ -> locationDialog() }
            .show()
    }

    private fun applyLoc(l: Location) {
        Weather.setByCoords(this, l.latitude, l.longitude) { res ->
            runOnUiThread { toast(if (res != null) "위치 저장됨" else "실패"); build() }
        }
    }

    private fun useGps() {
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
        if (checkSelfPermission(fine) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(coarse) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(fine, coarse), 77)
            return
        }
        toast("위치 확인 중...")
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        try {
            for (prov in lm.getProviders(true)) {
                val l = lm.getLastKnownLocation(prov)
                val cur = best
                if (l != null && (cur == null || l.time > cur.time)) best = l
            }
        } catch (_: SecurityException) {}
        val loc = best
        if (loc != null) { applyLoc(loc); return }
        if (Build.VERSION.SDK_INT >= 30) {
            val prov = if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                LocationManager.NETWORK_PROVIDER else LocationManager.GPS_PROVIDER
            try {
                lm.getCurrentLocation(prov, null, mainExecutor) { l ->
                    if (l != null) applyLoc(l) else toast("위치를 가져오지 못했습니다. 위치를 켜고 다시 시도하세요")
                }
            } catch (_: SecurityException) {}
        } else toast("위치를 가져오지 못했습니다. 위치를 켜고 다시 시도하세요")
    }

    private fun pickApps(sp: SharedPreferences) {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        if (apps.isEmpty()) { toast("앱 목록을 불러오지 못했습니다"); return }
        val sel = (sp.getStringSet("al_pkgs", emptySet()) ?: emptySet()).toMutableSet()
        val names = apps.map { it.second }.toTypedArray()
        val checked = BooleanArray(apps.size) { apps[it].first in sel }
        Ui.dlg(this).setTitle("잠글 앱 선택")
            .setMultiChoiceItems(names, checked) { _, i, c ->
                if (c) sel.add(apps[i].first) else sel.remove(apps[i].first)
            }
            .setPositiveButton("저장") { _, _ ->
                sp.edit().putStringSet("al_pkgs", HashSet(sel)).apply()
                build()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ================= 화면 뼈대 =================
    private fun build() {
        val y = if (resetScroll) 0 else (sv?.scrollY ?: 0)
        resetScroll = false

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(header())
        col.addView(topTabs())
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(14), d(4), d(14), d(16))
        }
        when (page) {
            0 -> homePage(body)
            1 -> featuresPage(body)
            2 -> infoPage(body)
            else -> settingsPage(body)
        }
        col.addView(body)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
        }
        sv = scroll
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Ui.BG_TOP, Ui.BG_MID, Ui.BG_BOT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(M, 0, 1f))
        root.addView(bottomNav())
        setContentView(root)
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun header(): View {
        val sp = prefs()
        val h = FrameLayout(this)
        val r = d(36)
        val bg = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, -r, v.width, v.height, r.toFloat())
                }
            }
            clipToOutline = true
            setBackgroundColor(0xFF2A1A5E.toInt())
        }
        val id = resources.getIdentifier("lock_bg1", "drawable", packageName)
        val bmp = if (id != 0) decodeRes(id) else null
        if (bmp != null) {
            bg.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(bmp)
                setColorFilter(0x66301A70, PorterDuff.Mode.SRC_ATOP)
            }, FrameLayout.LayoutParams(M, M))
        }
        bg.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00000000, 0xCC100B22.toInt()))
        }, FrameLayout.LayoutParams(M, M))
        h.addView(bg, FrameLayout.LayoutParams(M, d(200)))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(22), 0, d(22), d(22))
        }
        col.addView(Ui.label(this, "✦", 26f, Ui.LAVENDER))
        col.addView(Ui.label(this, sp.getString("ttl", "신의 안배") ?: "신의 안배", 32f, Color.WHITE, true)
            .apply { setShadowLayer(10f, 0f, 2f, Color.BLACK) })
        col.addView(Ui.label(this,
            sp.getString("quo", "“모든 것은, 결국 정해진 곳으로.”") ?: "", 13f, 0xFFE3DAFF.toInt()))
        h.addView(col, FrameLayout.LayoutParams(W, W, Gravity.BOTTOM or Gravity.START))

        h.addView(Ui.label(this, "⚙", 22f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            background = Ui.ripple(Ui.shape(context, 0x66241A4A, 24, 0x66B79BFF))
            setOnClickListener { go(3) }
        }, FrameLayout.LayoutParams(d(46), d(46), Gravity.TOP or Gravity.END)
            .apply { topMargin = d(16); rightMargin = d(16) })
        return h
    }

    private fun topTabs(): View {
        val names = listOf("🏠 홈", "🧩 기능", "ℹ️ 정보", "⚙️ 설정")
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(d(4), d(4), d(4), d(4))
            background = Ui.shape(context, 0x661C1340, 28, 0x55B79BFF)
            layoutParams = LinearLayout.LayoutParams(M, W).apply { setMargins(d(14), d(14), d(14), d(14)) }
        }
        names.forEachIndexed { i, n ->
            val sel = i == page
            bar.addView(Ui.label(this, n, 14f, if (sel) Color.WHITE else Ui.SUB, sel).apply {
                gravity = Gravity.CENTER
                setPadding(0, d(11), 0, d(11))
                if (sel) background = Ui.gradient(context, 24)
                setOnClickListener { go(i) }
            }, LinearLayout.LayoutParams(0, W, 1f))
        }
        return bar
    }

    private fun bottomNav(): View {
        val items = listOf(Triple("🏠", "홈", 0), Triple("🧩", "기능", 1),
            Triple("🔔", "알림", -1), Triple("👤", "정보", 2))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(d(8), d(8), d(8), d(10))
            background = GradientDrawable().apply {
                setColor(0xF01A1236.toInt())
                val r = d(26).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(d(1), 0x55B79BFF)
            }
        }
        items.forEach { (e, n, idx) ->
            val sel = idx == page
            bar.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, d(4), 0, d(4))
                addView(Ui.label(context, e, 22f).apply {
                    gravity = Gravity.CENTER
                    alpha = if (sel) 1f else 0.6f
                })
                addView(Ui.label(context, n, 11f, if (sel) Ui.LAVENDER else Ui.SUB, sel)
                    .apply { gravity = Gravity.CENTER })
                setOnClickListener {
                    if (idx >= 0) go(idx)
                    else this@MainActivity.startActivity(Intent(this@MainActivity, KakaoActivity::class.java))
                }
            }, LinearLayout.LayoutParams(0, W, 1f))
        }
        return bar
    }

    // ================= 홈 =================
    private val curRe = Regex("^(\\S+)\\s+(.+?)\\s+(-?\\d+)°C(?:\\s·\\s(.*))?$")

    private fun hourLabel(h: Int) =
        (if (h < 12) "오전 " else "오후 ") + (if (h % 12 == 0) 12 else h % 12) + "시"

    private fun homePage(b: LinearLayout) {
        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "주요 기능", "더보기") { go(1) })
            addView(Ui.grid2(context, listOf(
                Ui.tile(context, "📅", "오늘의 할 일") {
                    this@MainActivity.startActivity(Intent(this@MainActivity, TodoActivity::class.java))
                },
                Ui.tile(context, "📷", "자동 클릭 화면 캡처") { openPanel() },
                Ui.tile(context, "🔑", "PIN 설정") { pinDialog() },
                Ui.tile(context, "⛅", "날씨 정보") { weatherDialog() }
            )))
        })
        b.addView(weatherCard())
        b.addView(securityCard())
        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "더 많은 기능", "모두 보기") { go(1) })
            addView(Ui.row(context, listOf(
                Ui.miniTile(context, "☁️", "기상청\n인증키 설정") { kmaDialog() },
                Ui.miniTile(context, "📍", "내 위치로\n날씨 설정") { useGps() },
                Ui.miniTile(context, "💬", "카톡 메시지\n저장 (알림 접근)") { kakaoAction() },
                Ui.miniTile(context, "📱", "화면에 아이콘\n띄우기") { openPanel() }
            )))
        })
    }

    private fun hourCol(h: Weather.Hour): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(Ui.label(context, hourLabel(h.hour), 11f, Ui.SUB).apply { gravity = Gravity.CENTER })
        addView(Ui.label(context, h.emoji, 22f).apply {
            gravity = Gravity.CENTER
            setPadding(0, d(4), 0, d(2))
        })
        addView(Ui.label(context, "${h.temp}°", 16f, Color.WHITE, true).apply { gravity = Gravity.CENTER })
        addView(Ui.label(context, if (h.pop >= 0) "☂ ${h.pop}%" else "–", 11f, Ui.BLUE)
            .apply { gravity = Gravity.CENTER })
    }

    private fun weatherCard(): View {
        val place = prefs().getString("wname", "") ?: ""
        val c = Ui.card(this)
        val titleRow = Ui.cardTitle(this, "오늘의 날씨")
        titleRow.addView(Ui.chip(this, "📍 " + (if (place.isNotEmpty()) place else "동네·주소")) { locationDialog() })
        c.addView(titleRow)

        val big = Ui.label(this, "⏳", 46f)
        val tTemp = Ui.label(this, "--°", 34f, Color.WHITE, true)
        val tCond = Ui.label(this, "불러오는 중", 13f, Ui.SUB)
        val tcol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(8), 0, 0, 0)
            addView(tTemp)
            addView(tCond)
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, d(12), 0)
            addView(big)
            addView(tcol)
        }
        val hours = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(left)
            addView(View(context).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(d(1), d(80)))
            addView(hours, LinearLayout.LayoutParams(0, W, 1f))
        }
        c.addView(body)
        c.setOnClickListener { weatherDialog() }

        Weather.get(this) { r ->
            runOnUiThread {
                if (r == null) {
                    big.text = "📍"
                    tTemp.text = "위치 설정"
                    tTemp.textSize = 18f
                    tCond.text = "동네를 입력하면 날씨가 나와요"
                    return@runOnUiThread
                }
                val m = curRe.matchEntire(r.current)
                if (m != null) {
                    big.text = m.groupValues[1]
                    tTemp.text = m.groupValues[3] + "°"
                    tCond.text = m.groupValues[2]
                } else {
                    big.text = "⛅"
                    tTemp.text = "—"
                    tCond.text = r.current
                }
                hours.removeAllViews()
                r.hours.drop(1).take(4).forEach { h -> hours.addView(hourCol(h), LinearLayout.LayoutParams(0, W, 1f)) }
            }
        }
        return c
    }

    private fun securityCard(): View {
        val c = Ui.card(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(Ui.label(this, "🔒", 40f).apply {
            gravity = Gravity.CENTER
            background = Ui.shape(context, 0x553B2B8C, 38)
        }, LinearLayout.LayoutParams(d(76), d(76)))
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(12), 0, d(8), 0)
            addView(Ui.label(context, "🛡 보안 설정", 17f, Color.WHITE, true))
            addView(Ui.label(context, "소중한 정보를 안전하게 지켜요!", 12.5f, Ui.SUB))
        }
        row.addView(mid, LinearLayout.LayoutParams(0, W, 1f))
        row.addView(Ui.chip(this, (if (Pw.isSet(this)) "PIN 변경하기" else "PIN 설정하기") + " ›") { pinDialog() })
        c.addView(row)
        return c
    }

    // ================= 기능 =================
    private fun featureHeader(emoji: String, title: String, desc: String): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.label(context, emoji, 24f).apply {
                gravity = Gravity.CENTER
                background = Ui.shape(context, 0x663B2B8C, 14)
            }, LinearLayout.LayoutParams(d(46), d(46)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d(12), 0, 0, 0)
                addView(Ui.label(context, title, 16f, Color.WHITE, true))
                addView(Ui.label(context, desc, 12.5f, Ui.SUB))
            }, LinearLayout.LayoutParams(0, W, 1f))
        }

    private fun featuresPage(b: LinearLayout) {
        val sp = prefs()

        b.addView(Ui.card(this).apply {
            addView(featureHeader("🎯", "자동 클릭 · AI 패널", "화면 위 아이콘으로 자동 클릭, AI 검색·풀이, 화면 잠금"))
            addView(Ui.primaryBtn(context, "패널 열기") { openPanel() })
        })

        val n = (sp.getStringSet("al_pkgs", emptySet()) ?: emptySet()).size
        b.addView(Ui.card(this).apply {
            addView(featureHeader("🔒", "앱 잠금", "선택한 앱을 열 때 PIN을 요구해요"))
            addView(Ui.switchRow(context, "앱 잠금 사용", sp.getBoolean("al_on", false)) { on ->
                sp.edit().putBoolean("al_on", on).apply()
            })
            addView(Ui.outlineBtn(context, "잠글 앱 선택 (${n}개)") { pickApps(sp) })
        })

        b.addView(Ui.card(this).apply {
            addView(featureHeader("⏻", "전원 끄기 PIN", "전원 메뉴가 뜨면 PIN을 입력해야 꺼져요 (접근성 필요)"))
            addView(Ui.switchRow(context, "전원 끄기 시 PIN 요구", sp.getBoolean("pg_on", false)) { on ->
                sp.edit().putBoolean("pg_on", on).apply()
            })
        })

        val cnt = KakaoDb.get(this).count()
        b.addView(Ui.card(this).apply {
            addView(featureHeader("💬", "카톡 보관함", "알림으로 받은 메시지를 저장해요 · ${cnt}개 저장됨"))
            if (!listenerOn()) addView(Ui.outlineBtn(context, "알림 접근 켜기") {
                this@MainActivity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
            addView(Ui.primaryBtn(context, "보관함 열기") {
                this@MainActivity.startActivity(Intent(this@MainActivity, KakaoActivity::class.java))
            })
        })

        val full = sp.getString("wfull", "") ?: ""
        b.addView(Ui.card(this).apply {
            addView(featureHeader("⛅", "날씨", if (full.isNotBlank()) full else "위치를 설정하면 시계와 함께 날씨가 나와요"))
            addView(Ui.primaryBtn(context, "위치 설정") { locationDialog() })
            addView(Ui.outlineBtn(context, "📍 내 위치(GPS)로 설정") { useGps() })
            addView(Ui.outlineBtn(context,
                if (Weather.hasKey(context)) "기상청 인증키 (저장됨)" else "기상청 인증키 설정") { kmaDialog() })
        })

        b.addView(Ui.card(this).apply {
            addView(featureHeader("📅", "오늘의 할 일", "간단한 체크리스트"))
            addView(Ui.primaryBtn(context, "열기") {
                this@MainActivity.startActivity(Intent(this@MainActivity, TodoActivity::class.java))
            })
        })
    }

    // ================= 정보 / 설정 =================
    private fun statusRow(name: String, ok: Boolean, fix: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, d(8), 0, d(8))
        addView(Ui.label(context, name, 14.5f, Color.WHITE), LinearLayout.LayoutParams(0, W, 1f))
        addView(Ui.label(context, if (ok) "✅ 정상" else "❌ 설정하기 ›", 13f,
            if (ok) Ui.LAVENDER else 0xFFFF9AA2.toInt()))
        setOnClickListener { if (!ok) fix() }
    }

    private fun infoPage(b: LinearLayout) {
        val sp = prefs()
        val canDraw = Settings.canDrawOverlays(this)
        val acc = ClickService.instance != null

        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "상태 점검"))
            addView(statusRow("오버레이 권한", canDraw) {
                this@MainActivity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            })
            addView(statusRow("접근성 서비스", acc) {
                this@MainActivity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(statusRow("알림 접근 (카톡 저장)", listenerOn()) {
                this@MainActivity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
            addView(statusRow("PIN", Pw.isSet(context)) { pinDialog() })
            addView(statusRow("AI API 키", !sp.getString("gkey", "").isNullOrBlank()) { go(3) })
            addView(statusRow("날씨 위치", sp.getString("wlat", null) != null) { locationDialog() })
            addView(statusRow("기상청 인증키 (선택)", Weather.hasKey(context)) { kmaDialog() })
        })

        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "1.0" }
        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "사용 팁"))
            addView(Ui.label(context,
                "• 🎯 패널 아이콘을 누르면 자동 클릭, AI 검색·풀이, 잠금 메뉴가 열려요.\n" +
                    "• 잠금 화면에서 오른쪽 아래 🔒를 3번 누르면 PIN 입력창이 열려요.\n" +
                    "• PIN을 잊었다면 이 앱에서 새 PIN을 저장하면 돼요.\n" +
                    "• 접근성 토글이 회색이면 설정 → 앱 → 이 앱 → ⋮ → '제한된 설정 허용'을 먼저 하세요.",
                13.5f, Ui.SUB))
        })
        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "앱 정보"))
            addView(Ui.label(context, "버전 $ver", 14f, Color.WHITE))
                        addView(Ui.primaryBtn(context, "⬆ 앱 업데이트") {
                this@MainActivity.startActivity(Intent(this@MainActivity, UpdateActivity::class.java))
            })
            addView(Ui.label(context,
                "날씨: 기상청 / Open-Meteo.com\n주소 검색: © OpenStreetMap contributors", 12f, Ui.SUB)
                .apply { setPadding(0, d(6), 0, 0) })
        })
    }

    private fun settingsPage(b: LinearLayout) {
        val sp = prefs()
        val canDraw = Settings.canDrawOverlays(this)
        val acc = ClickService.instance != null

        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "권한"))
            addView(statusRow("오버레이 (다른 앱 위에 표시)", canDraw) {
                this@MainActivity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            })
            addView(statusRow("접근성 (자동 클릭·캡처·앱 잠금)", acc) {
                this@MainActivity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(statusRow("알림 접근 (카톡 저장)", listenerOn()) {
                this@MainActivity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
            addView(Ui.label(context,
                "※ 토글이 회색이면: 설정 → 앱 → 이 앱 → 오른쪽 위 ⋮ → '제한된 설정 허용' 후 다시 시도",
                12f, Ui.SUB))
        })

        val savedKey = sp.getString("gkey", "") ?: ""
        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "PIN · AI"))
            addView(Ui.outlineBtn(context, if (Pw.isSet(context)) "PIN 변경" else "PIN 설정") { pinDialog() })
            addView(Ui.label(context,
                "AI API 키: " + (if (savedKey.isNotBlank()) "저장됨 ✅ (끝 4자리 ${savedKey.takeLast(4)})" else "미설정 ❌"),
                14f, Color.WHITE).apply { setPadding(0, d(12), 0, 0) })
            val keyIn = Ui.field(context, "API 키 붙여넣기 (비우면 기존 키 유지)", PASS)
            val modelIn = Ui.field(context, "모델 이름", TXT).apply {
                setText(sp.getString("gmodel", "qwen/qwen3.8-27b"))
            }
            addView(keyIn)
            addView(modelIn)
            addView(Ui.primaryBtn(context, "AI 설정 저장") {
                val k = keyIn.text.toString().trim()
                val m = modelIn.text.toString().trim().ifEmpty { "qwen/qwen3.8-27b" }
                val e = sp.edit().putString("gmodel", m)
                if (k.isNotEmpty()) e.putString("gkey", k)
                e.apply()
                toast("저장됨")
                build()
            })
        })

        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "날씨"))
            val full = sp.getString("wfull", "") ?: ""
            addView(Ui.label(context, if (full.isNotBlank()) "📍 $full" else "위치가 설정되지 않았습니다", 13.5f, Ui.SUB))
            addView(Ui.primaryBtn(context, "위치 설정") { locationDialog() })
            addView(Ui.outlineBtn(context, "📍 내 위치(GPS)로 설정") { useGps() })
            addView(Ui.outlineBtn(context,
                if (Weather.hasKey(context)) "기상청 인증키 (저장됨)" else "기상청 인증키 설정") { kmaDialog() })
        })

        b.addView(Ui.card(this).apply {
            addView(Ui.cardTitle(context, "꾸미기"))
            val t = Ui.field(context, "배너 제목", TXT).apply { setText(sp.getString("ttl", "신의 안배")) }
            val q = Ui.field(context, "배너 문구", TXT).apply {
                setText(sp.getString("quo", "“모든 것은, 결국 정해진 곳으로.”"))
            }
            addView(t)
            addView(q)
            addView(Ui.primaryBtn(context, "저장") {
                sp.edit().putString("ttl", t.text.toString().trim().ifEmpty { "신의 안배" })
                    .putString("quo", q.text.toString().trim()).apply()
                toast("저장됨")
                build()
            })
        })
    }
}
