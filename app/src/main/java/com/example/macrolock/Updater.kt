package com.example.macrolock

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL

/** GitHub 릴리스에서 새 APK를 받아 설치합니다 */
object Updater {
    class Info(val build: Int, val assetUrl: String, val size: Long)

    private val main = Handler(Looper.getMainLooper())
    private fun prefs(c: Context) = c.getSharedPreferences("lock", Context.MODE_PRIVATE)

    fun repo(c: Context) = prefs(c).getString("up_repo", "") ?: ""
    fun hasToken(c: Context) = !prefs(c).getString("up_tok", "").isNullOrBlank()

    fun save(c: Context, repo: String, token: String) {
        val e = prefs(c).edit().putString("up_repo", repo.trim().trim('/'))
        if (token.isNotBlank()) e.putString("up_tok", token.trim())
        e.apply()
    }

    @Suppress("DEPRECATION")
    fun installedBuild(c: Context): Long = try {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (_: Exception) { 0L }

    private fun open(u: String, tok: String?, accept: String): HttpURLConnection {
        val c = URL(u).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 15000
        c.readTimeout = 60000
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "MacroLockUpdater")
        if (tok != null) {
            c.setRequestProperty("Authorization", "Bearer $tok")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        return c
    }

    /** 최신 릴리스 확인 */
    fun check(ctx: Context, cb: (Info?, String) -> Unit) {
        val app = ctx.applicationContext
        val repo = repo(app)
        val tok = prefs(app).getString("up_tok", "") ?: ""
        if (repo.isEmpty() || tok.isEmpty()) { cb(null, "저장소와 토큰을 먼저 저장하세요"); return }
        Thread {
            var info: Info? = null
            var msg = ""
            try {
                val c = open("https://api.github.com/repos/$repo/releases/latest", tok,
                    "application/vnd.github+json")
                val code = c.responseCode
                val body = (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                c.disconnect()
                when {
                    code == 401 || code == 403 -> msg = "토큰이 올바르지 않거나 권한이 없습니다 ($code)"
                    code == 404 -> msg = "저장소 이름이 틀렸거나 릴리스가 아직 없습니다 (404)"
                    code !in 200..299 -> msg = "서버 오류 ($code)"
                    else -> {
                        val j = JSONObject(body)
                        val b = j.getString("tag_name").substringAfterLast('-').toIntOrNull() ?: 0
                        val assets = j.getJSONArray("assets")
                        var a: JSONObject? = null
                        for (i in 0 until assets.length()) {
                            val o = assets.getJSONObject(i)
                            if (o.getString("name").endsWith(".apk")) { a = o; break }
                        }
                        if (a == null) msg = "릴리스에 apk 파일이 없습니다"
                        else info = Info(b, a.getString("url"), a.optLong("size"))
                    }
                }
            } catch (e: Exception) {
                msg = "확인 실패: ${e.message}"
            }
            main.post { cb(info, msg) }
        }.start()
    }

    /** APK 다운로드 (GitHub가 알려준 임시 주소로는 토큰을 보내지 않음) */
    fun download(ctx: Context, info: Info, progress: (Int) -> Unit, cb: (File?, String) -> Unit) {
        val app = ctx.applicationContext
        val tok = prefs(app).getString("up_tok", "") ?: ""
        Thread {
            var file: File? = null
            var msg = ""
            try {
                var url = info.assetUrl
                var auth: String? = tok
                var conn: HttpURLConnection? = null
                for (hop in 0..5) {
                    val c = open(url, auth, "application/octet-stream")
                    val code = c.responseCode
                    if (code in 300..399) {
                        val loc = c.getHeaderField("Location")
                        c.disconnect()
                        if (loc == null) { msg = "다운로드 주소를 받지 못했습니다"; break }
                        url = loc
                        auth = null
                        continue
                    }
                    if (code !in 200..299) { c.disconnect(); msg = "다운로드 실패 ($code)"; break }
                    conn = c
                    break
                }
                val c = conn
                if (c != null) {
                    val total = if (c.contentLengthLong > 0) c.contentLengthLong else info.size
                    val f = File(app.cacheDir, "update.apk")
                    c.inputStream.use { ins ->
                        f.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var read = 0L
                            var last = -1
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                read += n
                                if (total > 0) {
                                    val p = (read * 100 / total).toInt()
                                    if (p != last) { last = p; main.post { progress(p) } }
                                }
                            }
                        }
                    }
                    c.disconnect()
                    file = f
                } else if (msg.isEmpty()) msg = "다운로드에 실패했습니다"
            } catch (e: Exception) {
                msg = "다운로드 오류: ${e.message}"
            }
            main.post { cb(file, msg) }
        }.start()
    }

    /** 설치 시작. 문제가 있으면 오류 문구, 성공하면 null (이후 시스템 설치 화면이 뜸) */
    fun install(ctx: Context, apk: File): String? {
        return try {
            val pi = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val id = pi.createSession(params)
            val s = pi.openSession(id)
            FileInputStream(apk).use { ins ->
                s.openWrite("app.apk", 0, apk.length()).use { out ->
                    ins.copyTo(out)
                    s.fsync(out)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pend = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags)
            s.commit(pend.intentSender)
            s.close()
            null
        } catch (e: Exception) {
            "설치 시작 실패: ${e.message}"
        }
    }
}

/** 설치 결과를 받아 확인 화면을 띄움 */
class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        when (st) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { c.startActivity(confirm) } catch (_: Exception) {}
                }
            }
            PackageInstaller.STATUS_SUCCESS ->
                Toast.makeText(c, "업데이트 완료", Toast.LENGTH_LONG).show()
            else -> Toast.makeText(c,
                "설치 실패: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: st.toString()),
                Toast.LENGTH_LONG).show()
        }
    }
}
