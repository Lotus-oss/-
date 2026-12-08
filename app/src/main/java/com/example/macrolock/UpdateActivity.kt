package com.example.macrolock

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.content.Intent
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class UpdateActivity : Activity() {
    private lateinit var status: TextView

    private fun d(v: Int) = Ui.d(this, v)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Ui.BG_TOP
        window.navigationBarColor = Ui.BG_BOT

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(16), d(16), d(16), d(24))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(Ui.chip(this, "← 뒤로") { finish() })
        head.addView(Ui.label(this, "  ⬆ 앱 업데이트", 20f, Color.WHITE, true))
        root.addView(head)

        val card = Ui.card(this)
        (card.layoutParams as LinearLayout.LayoutParams).topMargin = d(14)
        card.addView(Ui.label(this, "현재 설치된 빌드: ${Updater.installedBuild(this)}", 15f, Color.WHITE))

        val repo = Ui.field(this, "저장소 (예: 아이디/저장소이름)", InputType.TYPE_CLASS_TEXT)
        repo.setText(Updater.repo(this))
        val tok = Ui.field(this,
            if (Updater.hasToken(this)) "토큰 저장됨 (바꿀 때만 입력)" else "GitHub 토큰 (읽기 전용)",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        card.addView(repo)
        card.addView(tok)
        card.addView(Ui.outlineBtn(this, "저장") {
            Updater.save(this, repo.text.toString(), tok.text.toString())
            toast("저장됨")
        })
        card.addView(Ui.primaryBtn(this, "업데이트 확인") {
            Updater.save(this, repo.text.toString(), tok.text.toString())
            check()
        })
        status = Ui.label(this, "", 14f, Ui.SUB).apply { setPadding(0, d(10), 0, 0) }
        card.addView(status)
        root.addView(card)

        root.addView(Ui.label(this,
            "설치할 때 '이 출처의 앱 설치 허용'이 뜨면 허용해 주세요.\n" +
                "설치하면 앱이 잠시 꺼졌다 켜지고, PIN과 저장된 기록은 그대로 남아요.",
            12.5f, Ui.SUB))

        setContentView(ScrollView(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Ui.BG_TOP, Ui.BG_MID, Ui.BG_BOT))
            addView(root)
        })
    }

    private fun check() {
        status.text = "확인 중..."
        Updater.check(this) { info, msg ->
            if (info == null) {
                status.text = msg
                return@check
            }
            val cur = Updater.installedBuild(this)
            if (info.build <= cur) {
                status.text = "이미 최신입니다 (빌드 $cur)"
            } else {
                status.text = "새 빌드 ${info.build} 사용 가능 (${info.size / 1024 / 1024}MB)"
                Ui.dlg(this).setTitle("업데이트")
                    .setMessage("빌드 ${info.build}를 설치할까요?\n설치 중에 앱이 잠시 종료돼요.")
                    .setPositiveButton("설치") { _, _ -> startUpdate(info) }
                    .setNegativeButton("취소", null)
                    .show()
            }
        }
    }

    private fun startUpdate(info: Updater.Info) {
        if (!packageManager.canRequestPackageInstalls()) {
            toast("이 앱의 '앱 설치 허용'을 켜고 다시 눌러주세요")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")))
            return
        }
        status.text = "다운로드 중... 0%"
        Updater.download(this, info, { p -> status.text = "다운로드 중... $p%" }) { f, msg ->
            if (f == null) {
                status.text = msg
            } else {
                status.text = "설치 화면을 여는 중..."
                val err = Updater.install(this, f)
                if (err != null) status.text = err
            }
        }
    }
}
