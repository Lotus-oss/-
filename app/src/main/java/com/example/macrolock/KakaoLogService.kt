package com.example.macrolock

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.io.File
import java.security.MessageDigest

private class Msg(val text: String, val time: Long, val sender: String, val bundle: Bundle?)

class KakaoLogService : NotificationListenerService() {
    private val kakao = "com.kakao.talk"
    private val deleted = "삭제된 메시지"

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName != kakao) return
        try { handle(sbn) } catch (_: Throwable) {}
    }

    private fun key(room: String, sender: String, t: Long, text: String): String =
        MessageDigest.getInstance("SHA-1").digest("$room|$sender|$t|$text".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun handle(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras ?: return
        fun str(k: String) = ex.getCharSequence(k)?.toString()?.trim() ?: ""

        val title = str(Notification.EXTRA_TITLE)
        val conv = str(Notification.EXTRA_CONVERSATION_TITLE)
        val subRaw = str(Notification.EXTRA_SUB_TEXT)
        val sub = if (subRaw != title && subRaw != "카카오톡" && subRaw != "KakaoTalk") subRaw else ""
        val groupFlag = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

        // 방 이름: 단체방은 방 제목(대화 제목 → 서브텍스트), 1:1은 상대 이름
        val groupName = if (conv.isNotEmpty()) conv else sub
        val isGroup = groupName.isNotEmpty() || groupFlag
        val room = (if (groupName.isNotEmpty()) groupName else title).ifEmpty { "(알 수 없음)" }
        val db = KakaoDb.get(this)

        val msgs = ArrayList<Msg>()
        @Suppress("DEPRECATION")
        val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (arr != null && arr.isNotEmpty()) {
            for (p in arr) {
                val b = p as? Bundle ?: continue
                val t = b.getCharSequence("text")?.toString()?.trim() ?: continue
                if (t.isEmpty()) continue
                val snd = b.getCharSequence("sender")?.toString()?.trim() ?: ""
                msgs.add(Msg(t, b.getLong("time", 0L), snd.ifEmpty { title.ifEmpty { room } }, b))
            }
        } else {
            var t = str(Notification.EXTRA_TEXT)
            if (t.isEmpty()) return
            var snd = title.ifEmpty { room }
            if (isGroup && t.contains(" : ")) {
                snd = t.substringBefore(" : ").trim().ifEmpty { snd }
                t = t.substringAfter(" : ").trim()
            }
            msgs.add(Msg(t, 0L, snd, null))
        }

        dump(room, isGroup, title, subRaw, conv, groupFlag, msgs.size, ex)

        val doneAvatar = HashSet<String>()
        for ((i, m) in msgs.withIndex()) {
            val last = i == msgs.size - 1
            val ts = if (m.time > 0) m.time else sbn.postTime
            val bucket = if (m.time > 0) ts else ts / 60000

            if (m.text.startsWith(deleted)) {
                // 새로 들어온 삭제 알림일 때만 처리 (같은 알림이 다시 올라와도 한 번만)
                val k = key(room, m.sender, bucket, deleted)
                if (db.insertHidden(k, room, m.sender, ts)) {
                    val hit = m.time > 0 && db.markDeletedAt(room, m.sender, m.time)
                    if (!hit) db.markLatestDeleted(room, m.sender)
                }
                continue
            }

            grabAvatar(db, n, room, m, last, isGroup, doneAvatar)

            val k = key(room, m.sender, bucket, m.text)
            if (db.exists(k)) continue
            val img = grabImage(ex, m.bundle, last, k)
            db.insert(k, room, m.sender, m.text, ts, img, isGroup)
        }
    }

    /** 방 이름을 어디서 가져왔는지 확인할 수 있게 최근 알림 구조를 남김 (메시지 내용은 저장 안 함) */
    private fun dump(room: String, isGroup: Boolean, title: String, sub: String, conv: String,
                     flag: Boolean, count: Int, ex: Bundle) {
        try {
            val sb = StringBuilder()
            sb.append("방=").append(room).append("  그룹=").append(isGroup).append('\n')
            sb.append("title=").append(title).append('\n')
            sb.append("subText=").append(sub).append('\n')
            sb.append("대화제목=").append(conv).append('\n')
            sb.append("그룹플래그=").append(flag).append("  메시지수=").append(count).append('\n')
            sb.append("항목=").append(ex.keySet().joinToString(",") { it.removePrefix("android.") })
            val p = getSharedPreferences("lock", Context.MODE_PRIVATE)
            val old = p.getString("kdump", "") ?: ""
            p.edit().putString("kdump", (sb.toString() + "\n──────\n" + old).take(2400)).apply()
        } catch (_: Throwable) {}
    }

    // ---------- 프로필 사진 (알림에 들어 있을 때만) ----------
    private fun grabAvatar(db: KakaoDb, n: Notification, room: String, m: Msg,
                           last: Boolean, grp: Boolean, done: HashSet<String>) {
        if (!done.add(m.sender)) return
        val f = db.avatarFile(room, m.sender)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 12L * 3600 * 1000) return
        var d: Drawable? = null
        val b = m.bundle
        if (b != null && Build.VERSION.SDK_INT >= 28) {
            try {
                @Suppress("DEPRECATION")
                val person = b.get("sender_person") as? android.app.Person
                d = person?.icon?.loadDrawable(this)
            } catch (_: Throwable) {}
        }
        if (d == null && last && !grp) {
            try { d = n.getLargeIcon()?.loadDrawable(this) } catch (_: Throwable) {}
        }
        val bmp = d?.let { drawableBmp(it) } ?: return
        saveSquare(bmp, f)
    }

    private fun saveSquare(src: Bitmap, f: File) {
        try {
            val s = minOf(src.width, src.height)
            if (s <= 0) return
            val sq = Bitmap.createBitmap(src, (src.width - s) / 2, (src.height - s) / 2, s, s)
            val out = Bitmap.createScaledBitmap(sq, 160, 160, true)
            f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        } catch (_: Throwable) {}
    }

    // ---------- 사진 (알림에 들어 있을 때만) ----------
    private fun grabImage(ex: Bundle, b: Bundle?, isLast: Boolean, k: String): String? {
        var bmp: Bitmap? = null
        if (b != null) bmp = fromUri(b)
        if (bmp == null && isLast) bmp = fromExtras(ex)
        return bmp?.let { save(it, k) }
    }

    @Suppress("DEPRECATION")
    private fun fromUri(b: Bundle): Bitmap? {
        val raw = b.get("uri")
        val u: Uri = when (raw) {
            is Uri -> raw
            is String -> Uri.parse(raw)
            else -> return null
        }
        val type = b.getString("type") ?: ""
        if (type.isNotEmpty() && !type.startsWith("image")) return null
        return try {
            contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) }
        } catch (_: Throwable) { null }
    }

    @Suppress("DEPRECATION")
    private fun fromExtras(ex: Bundle): Bitmap? {
        val p = ex.get(Notification.EXTRA_PICTURE)
        if (p is Bitmap) return soft(p)
        if (Build.VERSION.SDK_INT >= 31) {
            val ic = ex.get("android.pictureIcon")
            if (ic is Icon) {
                val d = try { ic.loadDrawable(this) } catch (_: Throwable) { null } ?: return null
                return drawableBmp(d)
            }
        }
        return null
    }

    private fun soft(b: Bitmap): Bitmap? =
        if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b

    private fun drawableBmp(d: Drawable): Bitmap? {
        if (d is BitmapDrawable && d.bitmap != null) return soft(d.bitmap)
        val w = d.intrinsicWidth
        val h = d.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(bmp))
        return bmp
    }

    private fun save(src: Bitmap, k: String): String? = try {
        val dir = KakaoDb.get(this).imgDir()
        val f = File(dir, "$k.jpg")
        val scale = 1280f / maxOf(src.width, src.height)
        val b = if (scale < 1f)
            Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true)
        else src
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        f.name
    } catch (_: Throwable) { null }
}
