package com.example.macrolock

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.security.MessageDigest

class KakaoDb private constructor(private val appCtx: Context) :
    SQLiteOpenHelper(appCtx, "kakao.db", null, 2) {

    class Row(
        val id: Long, val room: String, val sender: String, val body: String,
        val ts: Long, val img: String?, val del: Boolean
    )

    class RoomRow(
        val room: String, val count: Int, val last: Long, val deleted: Int,
        val lastBody: String, val lastImg: Boolean, val grp: Boolean, val photos: Int
    )

    companion object {
        @Volatile private var inst: KakaoDb? = null
        fun get(c: Context): KakaoDb = inst ?: synchronized(this) {
            inst ?: KakaoDb(c.applicationContext).also { inst = it }
        }
    }

    fun imgDir(): File = File(appCtx.filesDir, "kakao_img").apply { mkdirs() }
    fun avatarDir(): File = File(appCtx.filesDir, "kakao_avatar").apply { mkdirs() }

    /** (방, 보낸 사람)별 프로필 사진 파일 */
    fun avatarFile(room: String, sender: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest("$room|$sender".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(avatarDir(), "$h.jpg")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE msgs(id INTEGER PRIMARY KEY AUTOINCREMENT, k TEXT UNIQUE, " +
            "room TEXT, sender TEXT, body TEXT, ts INTEGER, img TEXT, del INTEGER DEFAULT 0, " +
            "grp INTEGER DEFAULT 0)")
        db.execSQL("CREATE INDEX idx_ts ON msgs(ts)")
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        if (o < 2) db.execSQL("ALTER TABLE msgs ADD COLUMN grp INTEGER DEFAULT 0")
    }

    fun exists(k: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM msgs WHERE k=? LIMIT 1", arrayOf(k))
            .use { it.moveToFirst() }

    fun insert(k: String, room: String, sender: String, body: String, ts: Long, img: String?,
               grp: Boolean = false): Boolean {
        val v = ContentValues().apply {
            put("k", k); put("room", room); put("sender", sender)
            put("body", body); put("ts", ts); put("img", img); put("del", 0)
            put("grp", if (grp) 1 else 0)
        }
        return writableDatabase.insertWithOnConflict("msgs", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    /** "삭제된 메시지입니다" 알림을 한 번만 처리하기 위한 숨김 기록 */
    fun insertHidden(k: String, room: String, sender: String, ts: Long): Boolean {
        val v = ContentValues().apply {
            put("k", k); put("room", room); put("sender", sender)
            put("body", ""); put("ts", ts); put("del", 2)
        }
        return writableDatabase.insertWithOnConflict("msgs", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    fun markDeletedAt(room: String, sender: String, ts: Long): Boolean {
        val v = ContentValues().apply { put("del", 1) }
        return writableDatabase.update("msgs", v,
            "room=? AND sender=? AND del=0 AND ABS(ts - CAST(? AS INTEGER)) <= 2000",
            arrayOf(room, sender, ts.toString())) > 0
    }

    fun markLatestDeleted(room: String, sender: String) {
        val db = writableDatabase
        val since = (System.currentTimeMillis() - 25L * 3600 * 1000).toString()
        val id = db.rawQuery(
            "SELECT id FROM msgs WHERE room=? AND sender=? AND del=0 AND ts > CAST(? AS INTEGER) " +
                "ORDER BY ts DESC LIMIT 1", arrayOf(room, sender, since)
        ).use { if (it.moveToFirst()) it.getLong(0) else -1L }
        if (id > 0) db.update("msgs", ContentValues().apply { put("del", 1) }, "id=?", arrayOf(id.toString()))
    }

    private fun rowOf(c: Cursor) = Row(
        c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "",
        c.getString(3) ?: "", c.getLong(4), c.getString(5), c.getInt(6) == 1)

    fun query(onlyDeleted: Boolean, q: String, limit: Int): List<Row> {
        val sb = StringBuilder("SELECT id, room, sender, body, ts, img, del FROM msgs WHERE ")
        val args = ArrayList<String>()
        sb.append(if (onlyDeleted) "del=1" else "del<2")
        if (q.isNotEmpty()) {
            sb.append(" AND (body LIKE ? OR room LIKE ? OR sender LIKE ?)")
            val l = "%$q%"
            args.add(l); args.add(l); args.add(l)
        }
        sb.append(" ORDER BY ts DESC LIMIT $limit")
        val out = ArrayList<Row>()
        readableDatabase.rawQuery(sb.toString(), args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(rowOf(c))
        }
        return out
    }

    /** 키워드·멘션: 내용에 단어가 들어간 메시지를 최근 순으로 */
    fun matching(terms: List<String>, limit: Int): List<Row> {
        if (terms.isEmpty()) return emptyList()
        val sb = StringBuilder("SELECT id, room, sender, body, ts, img, del FROM msgs WHERE del<2 AND (")
        val args = ArrayList<String>()
        terms.forEachIndexed { i, t ->
            if (i > 0) sb.append(" OR ")
            sb.append("body LIKE ?")
            args.add("%$t%")
        }
        sb.append(") ORDER BY ts DESC LIMIT $limit")
        val out = ArrayList<Row>()
        readableDatabase.rawQuery(sb.toString(), args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(rowOf(c))
        }
        return out
    }

    /** 채팅방 목록 (최근 메시지 순) */
    fun rooms(): List<RoomRow> {
        val out = ArrayList<RoomRow>()
        readableDatabase.rawQuery(
            "SELECT room, COUNT(*), MAX(ts), SUM(CASE WHEN del=1 THEN 1 ELSE 0 END), " +
                "(SELECT body FROM msgs m2 WHERE m2.room=msgs.room AND m2.del<2 ORDER BY m2.ts DESC LIMIT 1), " +
                "(SELECT img FROM msgs m3 WHERE m3.room=msgs.room AND m3.del<2 ORDER BY m3.ts DESC LIMIT 1), " +
                "MAX(grp), SUM(CASE WHEN img IS NOT NULL THEN 1 ELSE 0 END) " +
                "FROM msgs WHERE del<2 GROUP BY room ORDER BY MAX(ts) DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(RoomRow(c.getString(0) ?: "", c.getInt(1), c.getLong(2), c.getInt(3),
                    c.getString(4) ?: "", !c.isNull(5), c.getInt(6) == 1, c.getInt(7)))
            }
        }
        return out
    }

    /** 이 시각 이후에 저장된 메시지 수 (안 읽음 표시용) */
    fun countSince(room: String, since: Long): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM msgs WHERE room=? AND del<2 AND ts > CAST(? AS INTEGER)",
            arrayOf(room, since.toString())
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** 최근에 말한 순서로 보낸 사람 이름 */
    fun senders(room: String, n: Int): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT sender FROM msgs WHERE room=? AND del<2 GROUP BY sender ORDER BY MAX(ts) DESC LIMIT $n",
            arrayOf(room)
        ).use { c -> while (c.moveToNext()) out.add(c.getString(0) ?: "") }
        return out
    }

    fun isGroup(room: String): Boolean =
        readableDatabase.rawQuery("SELECT MAX(grp) FROM msgs WHERE room=?", arrayOf(room))
            .use { it.moveToFirst() && it.getInt(0) == 1 }

    /** 한 채팅방의 메시지 (오래된 것부터 순서대로) */
    fun roomMessages(room: String, onlyDeleted: Boolean, onlyPhotos: Boolean, q: String, limit: Int): List<Row> {
        val sb = StringBuilder("SELECT id, room, sender, body, ts, img, del FROM msgs WHERE room=? AND ")
        val args = arrayListOf(room)
        sb.append(if (onlyDeleted) "del=1" else "del<2")
        if (onlyPhotos) sb.append(" AND img IS NOT NULL")
        if (q.isNotEmpty()) {
            sb.append(" AND (body LIKE ? OR sender LIKE ?)")
            val l = "%$q%"
            args.add(l); args.add(l)
        }
        sb.append(" ORDER BY ts DESC LIMIT $limit")
        val out = ArrayList<Row>()
        readableDatabase.rawQuery(sb.toString(), args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(rowOf(c))
        }
        out.reverse()
        return out
    }

    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM msgs WHERE del<2", null)
        .use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun countDeleted(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM msgs WHERE del=1", null)
        .use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** 지우기: 같은 알림이 다시 와도 되살아나지 않게 기록(키)은 남기고 내용만 비웁니다 */
    fun remove(id: Long) {
        val db = writableDatabase
        val img = db.rawQuery("SELECT img FROM msgs WHERE id=?", arrayOf(id.toString()))
            .use { if (it.moveToFirst()) it.getString(0) else null }
        if (img != null) File(imgDir(), img).delete()
        val v = ContentValues().apply { put("del", 2); put("body", ""); putNull("img") }
        db.update("msgs", v, "id=?", arrayOf(id.toString()))
    }

    fun removeAll() {
        imgDir().listFiles()?.forEach { it.delete() }
        avatarDir().listFiles()?.forEach { it.delete() }
        val v = ContentValues().apply { put("del", 2); put("body", ""); putNull("img") }
        writableDatabase.update("msgs", v, "del<2", null)
    }
    }
