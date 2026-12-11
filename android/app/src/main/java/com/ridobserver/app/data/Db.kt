package com.ridobserver.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ridobserver.app.model.MsgRec
import com.ridobserver.app.model.SeriesPoint

/**
 * Plain SQLite store (no annotation processors, so the CI build stays simple).
 * tables:
 *   msgs(id, ts, src, topic, devid, text)      — raw feed log, capped
 *   series(devid, pts)                          — per-device history, JSON array, one row per device
 */
class Db private constructor(context: Context) : SQLiteOpenHelper(context, "rid.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE msgs(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, src TEXT, topic TEXT, devid TEXT, text TEXT)")
        db.execSQL("CREATE TABLE series(devid TEXT PRIMARY KEY, pts TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) { /* v1 */ }

    fun addMsg(ts: Long, src: String, topic: String, devId: String, text: String) {
        val cv = ContentValues().apply {
            put("ts", ts); put("src", src); put("topic", topic)
            put("devid", devId); put("text", text.take(1200))
        }
        writableDatabase.insert("msgs", null, cv)
        // cap at 2000 rows, same spirit as the PWA
        writableDatabase.execSQL("DELETE FROM msgs WHERE id NOT IN (SELECT id FROM msgs ORDER BY id DESC LIMIT 2000)")
    }

    fun lastMsgs(limit: Int = 40): List<MsgRec> {
        val out = ArrayList<MsgRec>()
        readableDatabase.rawQuery("SELECT id, ts, src, topic, devid, text FROM msgs ORDER BY id DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) out.add(MsgRec(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5)))
        }
        return out
    }

    fun clearMsgs() { writableDatabase.execSQL("DELETE FROM msgs") }

    fun loadSeries(devId: String): MutableList<SeriesPoint> {
        val out = ArrayList<SeriesPoint>()
        readableDatabase.rawQuery("SELECT pts FROM series WHERE devid=?", arrayOf(devId)).use { c ->
            if (c.moveToFirst()) {
                try {
                    val arr = org.json.JSONArray(c.getString(0))
                    for (i in 0 until arr.length()) out.add(Json.seriesFrom(arr.getJSONObject(i)))
                } catch (_: Exception) {}
            }
        }
        return out
    }

    fun saveSeries(devId: String, pts: List<SeriesPoint>) {
        val arr = org.json.JSONArray()
        pts.takeLast(1500).forEach { arr.put(Json.seriesTo(it)) }
        val cv = ContentValues().apply { put("devid", devId); put("pts", arr.toString()) }
        writableDatabase.insertWithOnConflict("series", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearSeries() { writableDatabase.execSQL("DELETE FROM series") }

    fun counts(): Pair<Int, Int> {
        var m = 0; var p = 0
        readableDatabase.rawQuery("SELECT COUNT(*) FROM msgs", null).use { c -> if (c.moveToFirst()) m = c.getInt(0) }
        readableDatabase.rawQuery("SELECT SUM(LENGTH(pts) - LENGTH(REPLACE(pts, ',', ''))) FROM series", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) p = c.getInt(0)
        }
        return m to p
    }

    companion object {
        @Volatile private var inst: Db? = null
        fun get(context: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(context.applicationContext).also { inst = it }
        }
    }
}
