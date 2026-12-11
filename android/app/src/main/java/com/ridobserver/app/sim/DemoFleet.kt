package com.ridobserver.app.sim

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.ridobserver.app.R
import android.widget.Toast
import com.ridobserver.app.data.Store
import org.json.JSONArray
import org.json.JSONObject

/**
 * Demo fleet — a faithful port of the PWA simulator: 4 aircraft around the
 * same base point, broadcast 1 s, sensors 5 s, status/position 30 s.
 */
object DemoFleet {
    private val BASE = listOf(31.822077, 117.115362)
    val BOARDS = listOf("euaa", "euaa_flash_touch", "euab_lc79hal", "euab_lc79hal_mag")

    private class Sim {
        var id: String; var uas: String?; var status: Int; var fix: Boolean
        var bat: Int; var vbat: Int; var csq: Int; var queue: Int; var dropped: Int
        var rad: Double; var ph: Double; var mag: Boolean; var alt: Int
        var board: String; var gnssRx: Int; var t0: Long
        var lastPub: DoubleArray? = null; var lastPubT: Long = 0
        var settings: JSONObject
        constructor(id: String, uas: String?, status: Int, fix: Boolean, bat: Int, vbat: Int, csq: Int,
                    rad: Double, ph: Double, mag: Boolean, alt: Int) {
            this.id = id; this.uas = uas; this.status = status; this.fix = fix
            this.bat = bat; this.vbat = vbat; this.csq = csq; this.queue = 0; this.dropped = 0
            this.rad = rad; this.ph = ph; this.mag = mag; this.alt = alt
            this.board = "euaa_flash_touch"; this.gnssRx = 15000; this.t0 = System.currentTimeMillis()
            this.settings = JSONObject().apply {
                put("uas_id", uas ?: ""); put("id_type", 1); put("ua_type", 2); put("operator_id", "")
                put("status", status); put("status_source", "motion"); put("operator_location_type", 0)
                put("operator_lat", JSONObject.NULL); put("operator_lon", JSONObject.NULL)
                put("operator_alt_m", JSONObject.NULL); put("ble_interval_ms", 200)
                put("ble_adv_interval_ms", 100); put("rid_mqtt_interval_s", 1)
            }
        }
    }

    private val FLEET = listOf(
        Sim("mock-001-1", "1581F5BMD2A0B0C0D0E6", 2, true, 14, 3452, 24, 0.004, 0.0, true, 34),
        Sim("mock-001-2", "1581F5BMD2A0B0C0D0E7", 2, true, 77, 3810, 21, 0.007, 2.3, false, 52),
        Sim("mock-001-3", "1581F5BMD2A0B0C0D0E8", 1, true, 55, 3660, 25, 0.0, 0.0, false, 12),
        Sim("mock-001-nofix", null, 0, false, 41, 3590, 19, 0.0, 0.0, false, 0)
    )

    private val main = Handler(Looper.getMainLooper())
    private var running = false

    fun ready(): Boolean = running

    fun start(context: Context) {
        if (running) return
        running = true
        val appCtx = context.applicationContext
        Toast.makeText(appCtx, appCtx.getString(R.string.toast_demo_on), Toast.LENGTH_SHORT).show()
        FLEET.forEach { d ->
            Store.onMessage("rid/${d.id}/ack", JSONObject().apply {
                put("id", d.id); put("event", "online"); put("settings", JSONObject(d.settings.toString()))
            }.toString(), "demo")
        }
        status(FLEET[0]); status(FLEET[3])
        FLEET.forEach { position(it) }
        loop()
    }

    private var tick = 0L
    private fun loop() {
        if (!running) return
        FLEET.forEach { broadcast(it) }
        tick++
        if (tick % 5 == 0L) FLEET.forEach { sensors(it) }
        if (tick % 30 == 0L) { FLEET.forEach { status(it) }; FLEET.forEach { position(it) } }
        main.postDelayed({ loop() }, 1000)
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacksAndMessages(null)
    }

    /* ---------- pack encoders (same wire format as the PWA) ---------- */
    private fun w16(m: ByteArray, i: Int, v: Int) { m[i] = (v and 0xFF).toByte(); m[i + 1] = ((v shr 8) and 0xFF).toByte() }
    private fun w32(m: ByteArray, i: Int, v: Long) {
        m[i] = (v and 0xFF).toByte(); m[i + 1] = ((v shr 8) and 0xFF).toByte()
        m[i + 2] = ((v shr 16) and 0xFF).toByte(); m[i + 3] = ((v shr 24) and 0xFF).toByte()
    }
    private fun hex(b: ByteArray) = b.joinToString("") { String.format("%02x", it) }

    private fun encBasic(idType: Int, uaType: Int, uasId: String?): ByteArray {
        val m = ByteArray(25); m[0] = 0x02; m[1] = (((idType and 0xF) shl 4) or (uaType and 0xF)).toByte()
        val s = (uasId ?: "").take(20); s.forEachIndexed { i, c -> m[2 + i] = c.code.toByte() }
        return m
    }
    private fun encLoc(status: Int, dir: Double, spdH: Double, spdV: Double, lat: Double, lon: Double,
                       altBaro: Double?, altGeo: Double?, height: Double?): ByteArray {
        val m = ByteArray(25); m[0] = 0x12
        val ew = dir >= 180
        m[1] = (((status and 0xF) shl 4) or (if (ew) 2 else 0)).toByte()
        m[2] = (Math.round(if (ew) dir - 180 else dir).toInt() and 0xFF).toByte()
        m[3] = (if (spdH > 63.75) ((spdH - 63.75) / 0.75).toInt() else (spdH / 0.25).toInt()).coerceAtMost(255).toByte()
        m[4] = Math.round(spdV * 2).toInt().coerceIn(-128, 127).toByte()
        w32(m, 5, Math.round(lat * 1e7).toLong()); w32(m, 9, Math.round(lon * 1e7).toLong())
        fun sc(a: Double?): Int = if (a == null) 0xFFFF else (Math.round((a + 1000) * 2).toInt()).coerceIn(0, 65534)
        w16(m, 13, sc(altBaro)); w16(m, 15, sc(altGeo)); w16(m, 17, sc(height))
        m[19] = 0xAA.toByte(); m[20] = 0x33.toByte()
        w16(m, 21, (Math.floor((System.currentTimeMillis() % 3600000) / 100).toInt()).coerceAtMost(35999))
        m[23] = 0x0A
        return m
    }
    private fun encSys(opLoc: Int, opLat: Double?, opLon: Double?): ByteArray {
        val m = ByteArray(25); m[0] = 0x42; m[1] = (opLoc and 0x3).toByte()
        w32(m, 2, Math.round((opLat ?: 0.0) * 1e7)); w32(m, 6, Math.round((opLon ?: 0.0) * 1e7))
        w16(m, 10, 1); m[12] = 0; w16(m, 13, 0xFFFF); w16(m, 15, 0xFFFF); m[17] = 0; w16(m, 18, 0xFFFF)
        w32(m, 20, Math.max(0, Math.floor((System.currentTimeMillis() - 1546300800000L) / 1000)))
        return m
    }
    private fun encOp(opId: String?): ByteArray {
        val m = ByteArray(25); m[0] = 0x52; m[1] = 0
        val s = (opId ?: "").take(20); s.forEachIndexed { i, c -> m[2 + i] = c.code.toByte() }
        return m
    }

    private fun utcStr(ms: Long): String {
        val d = java.util.Date(ms)
        val f = java.text.SimpleDateFormat("ddMMyy HHmmss.SSS", java.util.Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return f.format(d)
    }

    private fun pos(d: Sim, ms: Long): Triple<Double, Double, Pair<Double, Double>>? {
        if (!d.fix) return null
        if (d.rad == 0.0) return Triple(BASE[0], BASE[1], 0.0 to 0.0)
        val ang = ms / 40000.0 + d.ph
        val lat = BASE[0] + d.rad * Math.sin(ang)
        val lon = BASE[1] + d.rad * 1.4 * Math.cos(ang)
        val spd = (5 + 2 * Math.sin(ms / 9000.0 + d.ph))
        val dir = ((ms / 40000.0) * 180 / Math.PI + 90) % 360
        return Triple(lat, lon, spd to dir)
    }

    private fun broadcast(d: Sim) {
        if (!d.fix) return
        val ms = System.currentTimeMillis()
        val p = pos(d, ms) ?: return
        val olt = d.settings.optInt("operator_location_type", 0)
        val opPos: Pair<Double, Double> = when {
            olt == 1 -> p.first to p.second
            olt == 2 && d.settings.optDouble("operator_lat") != null && !d.settings.isNull("operator_lat") ->
                d.settings.optDouble("operator_lat") to (d.settings.optDouble("operator_lon") ?: BASE[1])
            else -> BASE[0] to BASE[1]
        }
        val msgs = ArrayList<ByteArray>()
        msgs.add(encBasic(d.settings.optInt("id_type", 1), d.settings.optInt("ua_type", 2), d.uas))
        msgs.add(encLoc(d.status, p.third.second, p.third.first, 0.4, p.first, p.second, d.alt - 4.0, d.alt.toDouble(), d.alt - 30.0))
        msgs.add(encSys(olt, opPos.first, opPos.second))
        if (d.settings.optString("operator_id").isNotEmpty()) msgs.add(encOp(d.settings.optString("operator_id")))
        val pack = "F219" + String.format("%02x", msgs.size) + msgs.joinToString("") { hex(it) }
        val payload = JSONObject().apply {
            put("id", d.id); put("uas_id", d.uas); put("status", d.status); put("utc", utcStr(ms))
            put("lat", Math.round(p.first * 1e6) / 1e6); put("lon", Math.round(p.second * 1e6) / 1e6)
            put("alt_geo_m", d.alt); put("speed_mps", Math.round(p.third.first * 10) / 10.0)
            put("course_deg", Math.round(p.third.second * 10) / 10.0)
            put("sats", 9 + (0..2).random())
            put("pack", pack)
            if (d.mag) { put("heading_deg", Math.round(p.third.second * 10 + 15) / 10.0); put("mag_ut", JSONArray().put(20.1).put(-1.5).put(-40.2)) }
            put("activity_g", Math.round((0.008 + Math.abs(Math.sin(ms / 7000.0)) * 0.05) * 10000) / 10000.0)
        }
        Store.onMessage("rid/${d.id}/broadcast", payload.toString(), "demo")
    }

    private fun sensors(d: Sim) {
        val ms = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("id", d.id)
            put("accel_g", JSONArray().put(Math.round(0.006 * Math.sin(ms / 3000.0) * 10000) / 10000.0).put(-0.038).put(Math.round((1.064 + 0.01 * Math.sin(ms / 2100.0)) * 10000) / 10000.0))
            if (d.mag) put("mag_ut", JSONArray().put(20.1).put(-1.5).put(-40.2)) else put("mag_ut", JSONObject.NULL)
            put("magnitude_g", 1.065)
            if (d.mag) put("field_ut", 45.1) else put("field_ut", JSONObject.NULL)
            put("pitch_deg", -0.3); put("roll_deg", -2.0)
            if (d.mag) put("heading_deg", 47.2) else put("heading_deg", JSONObject.NULL)
            put("activity_g", Math.round((0.0043 + Math.abs(Math.sin(ms / 7000.0)) * 0.04) * 10000) / 10000.0)
            put("disturbed", false)
        }
        Store.onMessage("telemetry/${d.id}/sensors", payload.toString(), "demo")
    }

    private fun status(d: Sim) {
        if (d.id == "mock-001-1") { d.bat = Math.max(8, d.bat - 1); d.queue += 2; d.dropped += 1 }
        d.gnssRx += 140 + (0..59).random()
        val payload = JSONObject().apply {
            put("id", d.id); put("board", d.board); put("fw", "1.0.0")
            put("uptime_s", Math.floor((System.currentTimeMillis() - d.t0) / 1000))
            put("vbat_mv", d.vbat); put("vbat_pct", d.bat); put("csq", d.csq)
            put("online", true); put("fix", d.fix)
            put("sats", if (d.fix) 11 else 0)
            if (d.fix) put("hdop", 1.0) else put("hdop", JSONObject.NULL)
            put("gnss_rx", d.gnssRx); put("queue", d.queue); put("power_save", false); put("radio", true)
            put("history", JSONObject().apply {
                put("dir", "/usr/histdata"); put("records", 1200 + (d.gnssRx % 97)); put("dropped", d.dropped)
            })
        }
        Store.onMessage("telemetry/${d.id}/status", payload.toString(), "demo")
    }

    private fun position(d: Sim) {
        if (!d.fix) return
        val p = pos(d, System.currentTimeMillis()) ?: return
        val moved = d.lastPub?.let { havM(it[0], it[1], p.first, p.second) } ?: 1e9
        if (moved < 20 && System.currentTimeMillis() - d.lastPubT < 600000) return
        val payload = JSONObject().apply {
            put("id", d.id); put("utc", utcStr(System.currentTimeMillis()))
            put("lat", Math.round(p.first * 1e6) / 1e6); put("lon", Math.round(p.second * 1e6) / 1e6)
            put("alt_m", Math.round((d.alt - 22.0) * 10) / 10.0)
            put("speed_kmh", Math.round((p.third.first ?: 0.0) * 3.6 * 10) / 10.0)
            put("course_deg", Math.round(p.third.second * 10) / 10.0)
            put("sats", 11); put("hdop", 1.0); put("fixq", 1); put("csq", d.csq)
        }
        d.lastPub = doubleArrayOf(p.first, p.second); d.lastPubT = System.currentTimeMillis()
        Store.onMessage("tracker/${d.id}/position", payload.toString(), "demo")
    }

    private fun havM(a: Double, b: Double, c: Double, e: Double): Double {
        val r = Math.PI / 180
        val dLa = (c - a) * r; val dLo = (e - b) * r
        val x = Math.sin(dLa / 2) * Math.sin(dLa / 2) + Math.cos(a * r) * Math.cos(c * r) * Math.sin(dLo / 2) * Math.sin(dLo / 2)
        return 2 * 6371000.0 * Math.asin(Math.sqrt(x))
    }

    /* ---------- command handler for demo devices (port of ackCommand) ---------- */
    fun ackCommand(id: String, obj: JSONObject, context: Context) {
        val d = FLEET.firstOrNull { it.id == id } ?: return
        val reply = JSONObject()
        when {
            obj.optString("cmd") == "get" -> reply.apply {
                put("ok", true); put("applied", JSONArray()); put("errors", JSONArray()); put("settings", JSONObject(d.settings.toString()))
            }
            obj.optString("cmd") == "set" -> {
                val st = obj.optJSONObject("settings")
                if (st != null) {
                    st.keys().forEach { k -> if (!st.isNull(k)) d.settings.put(k, st.opt(k)) }
                    val uasApplied = st.has("uas_id")
                    if (uasApplied) d.uas = d.settings.optString("uas_id").ifEmpty { null }
                }
                reply.apply { put("ok", true); put("applied", JSONArray(st?.keys()?.asSequence()?.toList() ?: emptyList())); put("errors", JSONArray()); put("settings", JSONObject(d.settings.toString())) }
            }
            obj.optString("cmd") == "clear" -> {
                d.settings = JSONObject().apply {
                    put("uas_id", d.uas ?: ""); put("id_type", 1); put("ua_type", 2); put("operator_id", "")
                    put("status", d.status); put("status_source", "motion"); put("operator_location_type", 0)
                    put("operator_lat", JSONObject.NULL); put("operator_lon", JSONObject.NULL); put("operator_alt_m", JSONObject.NULL)
                    put("ble_interval_ms", 200); put("ble_adv_interval_ms", 100); put("rid_mqtt_interval_s", 1)
                }
                reply.apply { put("ok", true); put("applied", JSONArray(listOf("uas_id", "id_type", "ua_type"))); put("errors", JSONArray()); put("settings", JSONObject(d.settings.toString())) }
            }
            obj.optString("cmd") == "board" -> {
                val b = obj.optString("board", "")
                if (b.isEmpty()) reply.apply { put("ok", true); put("applied", JSONArray()); put("errors", JSONArray()); put("board", d.board); put("available", JSONArray(BOARDS)); put("settings", JSONObject(d.settings.toString())) }
                else reply.apply {
                    put("ok", true); put("applied", JSONArray(listOf("board"))); put("errors", JSONArray())
                    put("board", b); put("available", JSONArray(BOARDS)); put("restart", true); put("settings", JSONObject(d.settings.toString()))
                    d.board = b; d.t0 = System.currentTimeMillis()
                    main.postDelayed({
                        Store.onMessage("rid/${d.id}/ack", JSONObject().apply {
                            put("id", d.id); put("event", "online"); put("settings", JSONObject(d.settings.toString()))
                        }.toString(), "demo")
                        status(d)
                    }, 1200)
                }
            }
            else -> reply.apply { put("ok", false); put("applied", JSONArray()); put("errors", JSONArray(listOf("unknown command"))); put("settings", JSONObject(d.settings.toString())) }
        }
        Store.demoAck(id, reply)
    }
}
