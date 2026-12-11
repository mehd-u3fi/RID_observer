package com.ridobserver.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.ridobserver.app.model.*
import com.ridobserver.app.sim.DemoFleet
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/**
 * App-wide state singleton: devices, BLE beacons, config prefs, topic routing,
 * alerts, track buffers and per-device history — a port of the PWA logic.
 */
object Store {
    val devices = LinkedHashMap<String, DeviceRec>()
    val beacons = LinkedHashMap<String, Beacon>()
    val lastAlerts = ArrayList<Alert>()
    var mqttState: String = "off"        // off | busy | on
    var mqttErr: String? = null
    var bleScanning: Boolean = false

    private val series = HashMap<String, MutableList<SeriesPoint>>()
    private val seriesLoaded = HashSet<String>()
    private val dedupe = HashMap<String, String>()
    private var db: Db? = null
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var saveScheduled = false

    const val STALE_BROADCAST = 3000L
    const val STALE_SENSORS = 15000L
    const val STALE_STATUS = 75000L
    const val STALE_POSITION = 1200000L

    class Alert(val sev: String, val devId: String, val key: String, val extra: String? = null)

    /* ---------- config ---------- */
    private lateinit var prefs: SharedPreferences
    fun init(context: Context) {
        if (this::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("rid_cfg", Context.MODE_PRIVATE)
        db = Db.get(context)
    }
    fun cfgStr(k: String): String = prefs.getString(k, "") ?: ""
    fun cfgBool(k: String): Boolean = prefs.getBoolean(k, false)
    fun setCfg(k: String, v: Any?) {
        prefs.edit().apply {
            when (v) {
                null -> remove(k)
                is String -> putString(k, v)
                is Boolean -> putBoolean(k, v)
                is Int -> putInt(k, v)
                is Long -> putLong(k, v)
            }
        }.apply()
        notifyChange()
    }

    /* ---------- change notification ---------- */
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun notifyChange() {
        if (Looper.myLooper() == Looper.getMainLooper()) listeners.forEach { it() }
        else main.post { listeners.forEach { it() } }
    }

    /* ---------- helpers ---------- */
    fun num(o: JSONObject, k: String): Double? =
        if (o.has(k) && !o.isNull(k)) o.optDouble(k).takeIf { !it.isNaN() } else null

    fun rec(id: String): DeviceRec = devices.getOrPut(id) { DeviceRec(id) }

    fun lastSeen(r: DeviceRec): Long {
        var ts = r.firstSeen
        r.feeds.forEach { (_, f) -> if (f.ts > ts) ts = f.ts }
        r.ble?.let { if (it.last > ts) ts = it.last }
        return ts
    }

    /* ---------- feed state / device status ---------- */
    fun feedState(r: DeviceRec, f: String): String {
        val e = r.feeds[f] ?: return "never"
        var th = when (f) {
            "broadcast" -> STALE_BROADCAST
            "sensors" -> STALE_SENSORS
            "status" -> STALE_STATUS
            "position" -> STALE_POSITION
            else -> 60000L
        }
        val ri = r.settings?.let { num(it, "rid_mqtt_interval_s") }
        if (f == "broadcast" && ri != null && ri > 1) th = maxOf(th, (ri * 3000).toLong())
        val st = r.feeds["status"]?.data
        if (st != null && st.optBoolean("power_save", false)) th *= 3
        return if (System.currentTimeMillis() - e.ts <= th) "fresh" else "stale"
    }

    fun devStatus(r: DeviceRec): Int {
        r.feeds["broadcast"]?.data?.let { b ->
            num(b, "status")?.let { s -> return s.toInt().coerceIn(0, 4) }
        }
        r.ble?.msgs?.get(1)?.first?.let { m ->
            if (m.has("status")) return m.optInt("status", 0).coerceIn(0, 4)
        }
        r.feeds["status"]?.data?.let { st ->
            num(st, "status")?.let { s -> return s.toInt().coerceIn(0, 4) }
        }
        return 0
    }

    /* ---------- topic routing (port of Route.onMessage) ---------- */
    fun onMessage(topic: String, text: String, src: String) {
        val data = try { JSONObject(text) } catch (_: Exception) { return }
        val p = topic.split('/')
        if (p.isEmpty() || p[0].isEmpty() || p[0] == "RID") return
        if (p.size < 3) return
        val kind = p[0]; val id = p[1]; val tail = p[2]
        if (id.isEmpty()) return
        // dedupe on utc / uptime key, like the PWA
        val dk = when {
            data.has("utc") && !data.isNull("utc") -> "z" + data.optString("utc")
            data.has("uptime_s") -> "u" + data.optDouble("uptime_s").toString()
            else -> null
        }
        if (dk != null) {
            if (dedupe[topic] == dk) return
            dedupe[topic] = dk
            if (dedupe.size > 500) dedupe.clear()
        }
        db?.addMsg(System.currentTimeMillis(), src, topic, id, text)
        when {
            kind == "rid" && tail == "broadcast" -> { onBroadcast(id, data, src); sample(id, data) }
            kind == "telemetry" && tail == "sensors" -> { rec(id).feeds["sensors"] = Feed(data, System.currentTimeMillis(), src); sample(id, data) }
            kind == "telemetry" && tail == "status" -> { onStatus(id, data, src); sample(id, data) }
            kind == "tracker" && tail == "position" -> { onPosition(id, data, src); sample(id, data) }
            kind == "rid" && tail == "ack" -> onAck(id, data, src)
            else -> return
        }
        notifyChange()
    }

    private fun onBroadcast(id: String, data: JSONObject, src: String) {
        val r = rec(id)
        r.feeds["broadcast"] = Feed(data, System.currentTimeMillis(), src)
        val uas = data.optString("uas_id", "")
        if (uas.isNotEmpty()) {
            r.uasId = uas
            BleJoin.joinByUas(r)
        }
        val lat = num(data, "lat"); val lon = num(data, "lon")
        if (lat != null && Math.abs(lat) <= 90 && lon != null && Math.abs(lon) <= 180)
            pushTrack(r, lat, lon, "hae", trackHeading(data), "broadcast")
    }

    private fun onStatus(id: String, data: JSONObject, src: String) {
        val r = rec(id)
        r.feeds["status"] = Feed(data, System.currentTimeMillis(), src)
        val q = num(data, "queue")
        if (q != null && r.alertMemoQueue != null && q > r.alertMemoQueue!!) r.queueGrow = true
        if (q != null) r.alertMemoQueue = q
        val h = data.optJSONObject("history")?.let { num(it, "dropped") }
        if (h != null && r.alertMemoDropped != null && h > r.alertMemoDropped!!) r.droppedGrow = true
        if (h != null) r.alertMemoDropped = h
    }

    private fun onPosition(id: String, data: JSONObject, src: String) {
        val r = rec(id)
        r.feeds["position"] = Feed(data, System.currentTimeMillis(), src)
        val lat = num(data, "lat"); val lon = num(data, "lon")
        if (lat != null && Math.abs(lat) <= 90 && lon != null && Math.abs(lon) <= 180)
            pushTrack(r, lat, lon, "msl", trackHeading(data), "position")
    }

    private fun onAck(id: String, data: JSONObject, src: String) {
        val r = rec(id)
        r.feeds["ack"] = Feed(data, System.currentTimeMillis(), src)
        if (data.optString("event") == "online") {
            val st = data.optJSONObject("settings")
            if (st != null) {
                val nu = if (st.has("uas_id") && !st.isNull("uas_id")) st.optString("uas_id") else null
                if (r.settingsUasSeen != null && nu != null && nu != r.settingsUasSeen) r.identityChanged = true
                if (nu != null) r.settingsUasSeen = nu
                r.settings = st
            }
        } else {
            r.pendingCmd = null
            r.pendingCmdSince = 0
        }
    }

    private fun trackHeading(data: JSONObject): Double? = num(data, "course_deg") ?: num(data, "heading_deg")

    fun pushTrack(r: DeviceRec, lat: Double, lon: Double, srcType: String, heading: Double?, src: String) {
        if (srcType == "hae" && r.trackSrc != "hae") { r.track.clear(); r.trackSrc = "hae" }
        else if (r.trackSrc == null) r.trackSrc = srcType
        else if (r.trackSrc != srcType) return
        synchronized(r.track) { r.track.add(TrackPt(lat, lon, System.currentTimeMillis(), heading, src)) }
        if (r.track.size > 500) { synchronized(r.track) { r.track.removeAt(0) } }
    }

    /* ---------- history series (port of Hist.sample + persistence) ---------- */
    fun sample(id: String, d: JSONObject) {
        val pts = ensureSeries(id)
        synchronized(pts) {
            val last = pts.lastOrNull()
            if (last != null && System.currentTimeMillis() - last.t < 2500) {
                // merge into the last point (same merge window as the PWA)
                val tmp = SeriesPoint(last.t)
                Json.sampleInto(tmp, d)
                mergePt(last, tmp)
            } else {
                val p = SeriesPoint(System.currentTimeMillis())
                Json.sampleInto(p, d)
                pts.add(p)
                if (pts.size > 3000) { repeat(pts.size - 3000) { pts.removeAt(0) } }
            }
        }
        scheduleSave()
    }

    private fun mergePt(dst: SeriesPoint, src: SeriesPoint) {
        if (src.bat != null) dst.bat = src.bat
        if (src.mv != null) dst.mv = src.mv
        if (src.csq != null) dst.csq = src.csq
        if (src.satU != null) dst.satU = src.satU
        if (src.satV != null) dst.satV = src.satV
        if (src.spd != null) dst.spd = src.spd
        if (src.alt != null) dst.alt = src.alt
        if (src.hdop != null) dst.hdop = src.hdop
        if (src.q != null) dst.q = src.q
        if (src.lat != null) { dst.lat = src.lat; dst.lon = src.lon }
    }

    fun getSeries(id: String): MutableList<SeriesPoint> = ensureSeries(id)

    private fun ensureSeries(id: String): MutableList<SeriesPoint> {
        var pts = series[id]
        if (pts == null) {
            pts = ArrayList()
            series[id] = pts
        }
        if (!seriesLoaded.contains(id)) {
            seriesLoaded.add(id)
            val stored = db?.loadSeries(id) ?: emptyList()
            synchronized(pts) {
                val have = pts.map { it.t }.toHashSet()
                stored.forEach { if (it.t !in have) pts.add(it) }
                pts.sortBy { it.t }
                if (pts.size > 3000) { repeat(pts.size - 3000) { pts.removeAt(0) } }
            }
        }
        return pts
    }

    private fun scheduleSave() {
        if (saveScheduled) return
        saveScheduled = true
        main.postDelayed({
            saveScheduled = false
            synchronized(series) {
                series.forEach { (id, pts) ->
                    val copy = synchronized(pts) { ArrayList(pts) }
                    db?.saveSeries(id, copy)
                }
            }
        }, 15000)
    }

    fun flushSave() {
        synchronized(series) {
            series.forEach { (id, pts) ->
                val copy = synchronized(pts) { ArrayList(pts) }
                db?.saveSeries(id, copy)
            }
        }
    }

    fun clearSeriesAll() {
        synchronized(series) { series.clear() }
        seriesLoaded.clear()
        db?.clearSeries()
    }

    fun clearDeviceSeries(id: String) {
        series[id] = ArrayList()
        seriesLoaded.add(id)
        db?.saveSeries(id, emptyList())
    }

    /* ---------- alerts (port of computeAlerts) ---------- */
    fun computeAlerts(): List<Alert> {
        val out = ArrayList<Alert>()
        val byUas = HashMap<String, MutableList<String>>()
        devices.values.forEach { r ->
            val st = r.feeds["status"]?.data
            if (st != null && st.optBoolean("online", true) == false) out.add(Alert("bad", r.id, "alert_offline"))
            val bs = feedState(r, "broadcast")
            if (st != null && st.optBoolean("fix", true) == false && bs == "never") out.add(Alert("warn", r.id, "alert_nofix"))
            else if (bs == "stale") out.add(Alert("warn", r.id, "alert_staleb"))
            val pct = st?.let { num(it, "vbat_pct") }
            if (pct != null && pct <= 20) out.add(Alert("bad", r.id, "alert_batt"))
            if (r.queueGrow) out.add(Alert("warn", r.id, "alert_queue"))
            if (r.droppedGrow) out.add(Alert("warn", r.id, "alert_dropped"))
            if (r.identityChanged) out.add(Alert("warn", r.id, "alert_ident"))
            if (r.feeds.containsKey("sensors") && feedState(r, "sensors") == "stale" &&
                r.feeds.containsKey("status") && feedState(r, "status") == "stale") out.add(Alert("warn", r.id, "alert_stalelink"))
            r.uasId?.let { u -> byUas.getOrPut(u) { mutableListOf() }.add(r.id) }
        }
        byUas.forEach { (u, ids) -> if (ids.size > 1) ids.forEach { out.add(Alert("bad", it, "alert_dup", u)) } }
        return out
    }

    fun refreshAlerts() {
        lastAlerts.clear()
        lastAlerts.addAll(computeAlerts())
    }

    /* ---------- commands (port of sendCommand) ---------- */
    interface Publisher { fun publish(topic: String, payload: JSONObject): Boolean }
    var publisher: Publisher? = null

    fun sendCommand(id: String, obj: JSONObject): Boolean {
        val r = rec(id)
        if (r.pendingCmd != null) return false
        val topic = "rid/$id/cmd"
        val sent = publisher?.publish(topic, obj) ?: false
        if (!sent && !(cfgBool("demo") && DemoFleet.ready())) return false
        db?.addMsg(System.currentTimeMillis(), "app", topic, id, obj.toString())
        r.pendingCmd = obj
        r.pendingCmdSince = System.currentTimeMillis()
        main.postDelayed({
            if (r.pendingCmd === obj) {
                r.pendingCmd = null
                notifyChange()
            }
        }, 6000)
        notifyChange()
        return sent
    }

    /* ---------- raw log ---------- */
    fun rawMsgs(limit: Int = 40): List<MsgRec> = db?.lastMsgs(limit) ?: emptyList()
    fun clearMsgs() { db?.clearMsgs() }
    fun dbCounts(): Pair<Int, Int> = db?.counts() ?: (0 to 0)

    fun demoAck(id: String, reply: JSONObject) {
        onMessage("rid/$id/ack", reply.toString(), "demo")
    }
}

/** Join BLE beacons to MQTT devices by UAS ID (port of BLE.joinByUas/joinExisting). */
object BleJoin {
    fun link(b: Beacon, r: DeviceRec) {
        b.mqttId = r.id
        r.ble = b
        b.msgs[1]?.first?.let { loc ->
            val lat = loc.optDouble("lat"); val lon = loc.optDouble("lon")
            if (!loc.isNull("lat") && !loc.isNull("lon"))
                Store.pushTrack(r, lat, lon, "hae", loc.optDouble("dirDeg").takeIf { !it.isNaN() }, "ble")
        }
        Store.notifyChange()
    }

    fun joinByUas(r: DeviceRec) {
        val u = r.uasId ?: return
        Store.beacons.values.forEach { b -> if (b.uasId == u && b.mqttId == null) link(b, r) }
    }

    fun joinExisting(b: Beacon) {
        val u = b.uasId ?: return
        Store.devices.values.firstOrNull { it.uasId == u }?.let { link(b, it) }
    }
}
