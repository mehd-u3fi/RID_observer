package com.ridobserver.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ridobserver.app.R
import com.ridobserver.app.data.Store
import com.ridobserver.app.util.Fmt
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/** Device detail: identity/RID/sensors/link cards + route map + history charts. */
class DetailActivity : AppCompatActivity() {
    private var devId: String = ""
    private lateinit var detMap: MapView
    private lateinit var histMap: MapView
    private lateinit var chart: ChartView
    private lateinit var histN: TextView
    private lateinit var slidLbl: TextView
    private lateinit var trackInfo: TextView
    private lateinit var slider: SeekBar
    private lateinit var play: Button
    private lateinit var detMapInfo: TextView
    private lateinit var detBody: LinearLayout
    private lateinit var histMetrics: LinearLayout
    private lateinit var histRanges: LinearLayout

    private var metric = "bat"
    private var rangeS = 3600000L
    private var playing = false
    private val main = Handler(Looper.getMainLooper())
    private var playRunnable: Runnable? = null

    private val storeListener = {
        runOnUiThread { render() }
        Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)
        devId = intent.getStringExtra(EXTRA) ?: ""
        detMap = findViewById(R.id.detMap)
        histMap = findViewById(R.id.histMap)
        chart = findViewById(R.id.detChart)
        histN = findViewById(R.id.histN)
        slidLbl = findViewById(R.id.histSlidLbl)
        trackInfo = findViewById(R.id.histTrackInfo)
        slider = findViewById(R.id.histSlider)
        play = findViewById(R.id.histPlay)
        detMapInfo = findViewById(R.id.detMapInfo)
        detBody = findViewById(R.id.detBody)
        histMetrics = findViewById(R.id.histMetrics)
        histRanges = findViewById(R.id.histRanges)

        mapInit(detMap)
        mapInit(histMap)
        findViewById<TextView>(R.id.detTitle).text = devId
        findViewById<Button>(R.id.detBack).setOnClickListener { finish() }

        buildChips()
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) { drawHistTrack() }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        play.setOnClickListener { if (playing) stopPlay() else startPlay() }
        findViewById<Button>(R.id.histCsv).setOnClickListener { exportCsv() }
        findViewById<Button>(R.id.histClear).setOnClickListener {
            Store.clearDeviceSeries(devId)
            slider.max = 0
            chart.update(listOf())
            drawHistTrack()
            toast(getString(R.string.hist_cleared))
        }
    }

    private fun toast(m: String) = android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show()

    private fun mapInit(m: MapView) {
        m.setTileSource(org.osmdroid.tileprovider.tilesource.TileSourceFactory.MAPNIK)
        m.setMultiTouchControls(true)
        m.controller.setZoom(14.0)
        m.controller.setCenter(GeoPoint(31.822077, 117.115362))
    }

    override fun onResume() { super.onResume(); Store.addListener(storeListener); detMap.onResume(); histMap.onResume(); render() }
    override fun onPause() { Store.removeListener(storeListener); stopPlay(); detMap.onPause(); histMap.onPause(); Store.flushSave(); super.onPause() }

    /* ---------- cards ---------- */
    private fun card(titleRes: Int): LinearLayout {
        val host = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(12)) }
            background = ContextCompat.getDrawable(this@DetailActivity, R.drawable.bg_card)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val t = TextView(this).apply {
            text = getString(titleRes)
            textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@DetailActivity, R.color.mut))
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(10)) }
        }
        host.addView(t)
        detBody.addView(host)
        return host
    }

    private fun kvRows(host: LinearLayout, pairs: List<Pair<String, String>>) {
        pairs.forEach { (k, v) -> Fmt.kv(layoutInflater, host, k, v) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /* ---------- render ---------- */
    private fun render() {
        val r = Store.devices[devId] ?: return
        detBody.removeAllViews()
        val st = Store.devStatus(r)

        // identity
        kvRows(card(R.string.det_h_identity), listOf(
            getString(R.string.cmd_device) to r.id,
            getString(R.string.f_uas_id) to (r.uasId ?: "—"),
            getString(R.string.st0) to getString(when (st) {
                1 -> R.string.st1; 2 -> R.string.st2; 3 -> R.string.st3; 4 -> R.string.st4; else -> R.string.st0
            })
        ))

        // remote id
        val ridCard = card(R.string.det_h_rid)
        val ridData = lastRid(r)
        if (ridData == null) {
            val stD = r.feeds["status"]?.data
            if (stD != null && stD.optBoolean("fix", true) == false) {
                TextView(this).apply {
                    text = getString(R.string.det_nofix)
                    textSize = 12.5f
                    setTextColor(ContextCompat.getColor(this@DetailActivity, R.color.warn))
                }.also { ridCard.addView(it) }
            } else {
                TextView(this).apply {
                    text = getString(R.string.det_norid)
                    textSize = 12.5f
                    setTextColor(ContextCompat.getColor(this@DetailActivity, R.color.mut))
                }.also { ridCard.addView(it) }
            }
        } else {
            ridData.optJSONObject("location")?.let { loc ->
                kvRows(ridCard, listOf(
                    "lat / lon" to "${loc.optDouble("lat")} / ${loc.optDouble("lon")}",
                    "alt_geo" to "${loc.optDouble("alt_geo")} m",
                    "speed / dir" to "${loc.optDouble("speed")} m/s · ${loc.optDouble("dirDeg")}°",
                    "height" to "${if (loc.isNull("height")) "—" else loc.optDouble("height").toString()} m"
                ))
            }
            ridData.optString("basic")?.let { kvRows(ridCard, listOf("basic id" to it)) }
            ridData.optString("system")?.let { kvRows(ridCard, listOf("system" to it)) }
        }

        // sensors (5 s)
        val sCard = card(R.string.det_h_sensors)
        r.feeds["sensors"]?.data?.let { sen ->
            val accel = sen.optJSONArray("accel_g")
            val mag = sen.optJSONArray("mag_ut")
            kvRows(sCard, listOf(
                "accel_g" to (accel?.let { "${fmt2(it.optDouble(0))} / ${fmt2(it.optDouble(1))} / ${fmt2(it.optDouble(2))}" } ?: "—"),
                "mag_ut" to (mag?.let { "${fmt2(it.optDouble(0))} / ${fmt2(it.optDouble(1))} / ${fmt2(it.optDouble(2))}" } ?: "—"),
                "pitch / roll" to "${sen.optDouble("pitch_deg")} / ${sen.optDouble("roll_deg")}°",
                "activity_g" to fmt2(sen.optDouble("activity_g")),
                "disturbed" to sen.optBoolean("disturbed").toString()
            ))
        } ?: TextView(this).apply { text = getString(R.string.det_norid); textSize = 12.5f; setTextColor(ContextCompat.getColor(this@DetailActivity, R.color.mut)) }.also { sCard.addView(it) }

        // link & power
        val lCard = card(R.string.det_h_link)
        r.feeds["status"]?.data?.let { stD ->
            kvRows(lCard, listOf(
                "vbat" to (if (stD.isNull("vbat_pct")) "—" else "${stD.optDouble("vbat_pct").toInt()}% · ${stD.optInt("vbat_mv")} mV"),
                "csq" to (if (stD.isNull("csq")) "—" else stD.optDouble("csq").toInt().toString()),
                "fix" to (if (stD.isNull("fix")) "—" else stD.optBoolean("fix").toString()),
                "sats" to stD.optInt("sats", 0).toString(),
                "hdop" to (if (stD.isNull("hdop")) "—" else stD.optDouble("hdop").toString()),
                "gnss_rx" to stD.optInt("gnss_rx", 0).toString(),
                "queue" to stD.optInt("queue", 0).toString(),
                "board / fw" to "${stD.optString("board", "—")} · ${stD.optString("fw", "—")}",
                "uptime" to "${stD.optLong("uptime_s", 0)} s",
                getString(R.string.det_lastheard) to Fmt.agoShort(Store.lastSeen(r))
            ))
        } ?: TextView(this).apply { text = getString(R.string.dev_none); textSize = 12.5f; setTextColor(ContextCompat.getColor(this@DetailActivity, R.color.mut)) }.also { lCard.addView(it) }

        // raw last message per topic
        val rawCard = card(R.string.det_h_raw)
        Store.rawMsgs(40).filter { it.devId == devId }
            .groupBy { it.topic }
            .forEach { (topic, rows) ->
                val row = rows.first()
                TextView(this).apply {
                    text = topic + " · " + Fmt.agoShort(row.ts) + "\n" + row.text.take(280)
                    textSize = 11f
                    setTextColor(ContextCompat.getColor(this@DetailActivity, R.color.mut))
                    typeface = Typeface.MONOSPACE
                    setPadding(0, dp(6), 0, dp(2))
                }.also { rawCard.addView(it) }
            }

        drawRoute(r, st)
        updateHistory()
    }

    private fun lastRid(r: com.ridobserver.app.model.DeviceRec): org.json.JSONObject? {
        val bc = r.feeds["broadcast"]?.data ?: return null
        val out = org.json.JSONObject()
        com.ridobserver.app.ble.RidParser.decodePack(bc.optString("pack"))?.let { pack ->
            for (i in 0 until pack.length()) {
                val m = pack.optJSONObject(i) ?: continue
                when (m.optInt("type")) {
                    0 -> out.put("basic", "type " + m.optInt("id_type") + " / UA " + m.optInt("ua_type") + " — " + m.optString("uas_id"))
                    1 -> out.put("location", org.json.JSONObject().apply {
                        put("lat", m.optDouble("lat")); put("lon", m.optDouble("lon"))
                        put("alt_geo", if (m.isNull("alt_geo")) org.json.JSONObject.NULL else m.optDouble("alt_geo"))
                        put("speed", if (m.isNull("speed")) org.json.JSONObject.NULL else m.optDouble("speed"))
                        put("dirDeg", if (m.isNull("dirDeg")) org.json.JSONObject.NULL else m.optDouble("dirDeg"))
                        put("height", if (m.isNull("height")) org.json.JSONObject.NULL else m.optDouble("height"))
                    })
                    4 -> out.put("system", "op " + (if (m.isNull("op_lat")) "—" else m.optDouble("op_lat").toString()) + "," +
                        (if (m.isNull("op_lon")) "—" else m.optDouble("op_lon").toString()))
                }
            }
        }
        if (out.length() == 0) return null
        return out
    }

    private fun fmt2(v: Double) = String.format("%.2f", v)

    /* ---------- route map ---------- */
    private var routeLine: Polyline? = null
    private var routePin: Marker? = null

    private fun drawRoute(r: com.ridobserver.app.model.DeviceRec, st: Int) {
        val pts = synchronized(r.track) { r.track.toList() }
        val col = ContextCompat.getColor(this, when (st) {
            1 -> R.color.ok; 2 -> R.color.acc; 3 -> R.color.bad; 4 -> R.color.warn; else -> R.color.st0c
        })
        if (pts.isNotEmpty()) {
            if (routeLine == null) {
                routeLine = Polyline(detMap)
                routeLine!!.outlinePaint.strokeWidth = 8f
                detMap.overlays.add(routeLine!!)
            }
            routeLine!!.outlinePaint.color = col
            routeLine!!.setPoints(pts.map { GeoPoint(it.lat, it.lon) })
            if (routePin == null) {
                routePin = Marker(detMap)
                routePin!!.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                detMap.overlays.add(routePin!!)
            }
            routePin!!.position = GeoPoint(pts.last().lat, pts.last().lon)
            routePin!!.icon = ContextCompat.getDrawable(this, R.drawable.ic_map_pin)!!.mutate().apply { setTint(col) }
            val bb = bbOf(pts.map { GeoPoint(it.lat, it.lon) })
            detMap.zoomToBoundingBox(bb.increaseByScale(1.25f), false)
            detMapInfo.text = getString(
                if (r.trackSrc == "hae") R.string.det_track_hae else R.string.det_track_msl) +
                " · " + getString(R.string.set_rows_fmt, 1, pts.size)
        } else detMapInfo.text = ""
        detMap.invalidate()
    }

    /* ---------- history ---------- */
    private fun buildChips() {
        val defs = listOf(
            "bat" to R.string.hist_m_bat, "csq" to R.string.hist_m_csq, "satU" to R.string.hist_m_satU,
            "satV" to R.string.hist_m_satV, "spd" to R.string.hist_m_spd, "alt" to R.string.hist_m_alt,
            "hdop" to R.string.hist_m_hdop, "q" to R.string.hist_m_q
        )
        defs.forEach { (key, res) ->
            val chip = chipView(getString(res))
            chip.setOnClickListener {
                if (chip.alpha == 1f) { metric = key; refreshChips(); updateHistory() }
            }
            histMetrics.addView(chip)
        }
        val ranges = listOf(
            900000L to R.string.hist_r_15m, 3600000L to R.string.hist_r_1h, 21600000L to R.string.hist_r_6h,
            86400000L to R.string.hist_r_24h, 604800000L to R.string.hist_r_7d, 0L to R.string.hist_r_all
        )
        ranges.forEach { (secs, res) ->
            val chip = chipView(getString(res))
            chip.setOnClickListener { rangeS = secs; refreshChips(); updateHistory(); drawHistTrack() }
            histRanges.addView(chip)
        }
        refreshChips()
    }

    private fun chipView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(ContextCompat.getColor(this@DetailActivity, R.color.mut))
        background = ContextCompat.getDrawable(this@DetailActivity, R.drawable.bg_input)
        setPadding(dp(10), dp(5), dp(10), dp(5))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, dp(6), dp(4)) }
    }

    private fun refreshChips() {
        (0 until histMetrics.childCount).forEach { i ->
            val chip = histMetrics.getChildAt(i) as TextView
            val key = listOf("bat", "csq", "satU", "satV", "spd", "alt", "hdop", "q")[i]
            val n = Store.getSeries(devId).count { acc(it, key) != null }
            chip.alpha = if (n >= 2) 1f else 0.38f
            chip.setTextColor(ContextCompat.getColor(this,
                if (key == metric) R.color.acc else R.color.mut))
        }
        val rangeVals = listOf(900000L, 3600000L, 21600000L, 86400000L, 604800000L, 0L)
        (0 until histRanges.childCount).forEach { i ->
            val chip = histRanges.getChildAt(i) as TextView
            chip.setTextColor(ContextCompat.getColor(this, if (rangeVals[i] == rangeS) R.color.acc else R.color.mut))
        }
    }

    private fun acc(p: com.ridobserver.app.model.SeriesPoint, key: String): Double? = when (key) {
        "bat" -> p.bat; "csq" -> p.csq; "satU" -> p.satU; "satV" -> p.satV
        "spd" -> p.spd; "alt" -> p.alt; "hdop" -> p.hdop; "q" -> p.q
        else -> null
    }

    private var lastUpdate = 0L

    private fun updateHistory() {
        val tn = System.currentTimeMillis()
        if (tn - lastUpdate < 1200) return
        lastUpdate = tn
        refreshChips()
        chart.setMetric(metric)
        chart.setRange(rangeS)
        chart.update(Store.getSeries(devId))
        val n = Store.getSeries(devId).size
        histN.text = if (n > 0) getString(R.string.hist_samples, n) else ""
        drawHistTrack()
    }

    private var histLine: Polyline? = null
    private var histStart: Marker? = null
    private var histCut: Marker? = null
    private var histPin: Marker? = null
    private var fittedFor = ""

    /** osmdroid 6.1.x has no BoundingBox.Builder — compute N/E/S/W bounds directly. */
    private fun bbOf(points: List<GeoPoint>): BoundingBox {
        var n = -90.0; var s = 90.0; var e = -180.0; var w = 180.0
        points.forEach { p ->
            if (p.latitude > n) n = p.latitude
            if (p.latitude < s) s = p.latitude
            if (p.longitude > e) e = p.longitude
            if (p.longitude < w) w = p.longitude
        }
        return BoundingBox(n, e, s, w)
    }

    private fun rangePts(): List<com.ridobserver.app.model.SeriesPoint> {
        val pts = Store.getSeries(devId)
        if (rangeS <= 0L) return pts
        val cut = System.currentTimeMillis() - rangeS
        var i = pts.size - 1
        while (i >= 0 && pts[i].t >= cut) i--
        return pts.drop(i + 1)
    }

    private fun drawHistTrack() {
        val pts = rangePts().filter { it.lat != null && it.lon != null }
        val max = (pts.size - 1).coerceAtLeast(0)
        if (slider.max != max) slider.max = max
        if (slider.progress > max) slider.progress = max
        val idx = slider.progress
        val shown = pts.take(idx + 1)
        trackInfo.text = if (pts.size >= 2) {
            var dist = 0.0
            for (i in 1 until pts.size) dist += havM(pts[i - 1].lat!!, pts[i - 1].lon!!, pts[i].lat!!, pts[i].lon!!)
            val mins = Math.round((pts.last().t - pts.first().t) / 60000.0)
            getString(R.string.hist_dist,
                if (dist >= 1000) String.format("%.2f km", dist / 1000) else "${Math.round(dist)} m",
                pts.size,
                if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "$mins m")
        } else ""
        slidLbl.text = if (shown.isNotEmpty()) fmtT(shown.last().t) + " · " + (idx + 1) + "/" + pts.size else ""

        if (shown.isEmpty()) {
            histLine?.let { histMap.overlays.remove(it) }; histLine = null
            histStart?.let { histMap.overlays.remove(it) }; histStart = null
            histCut?.let { histMap.overlays.remove(it) }; histCut = null
            histPin?.let { histMap.overlays.remove(it) }; histPin = null
            histMap.invalidate()
            return
        }
        val col = ContextCompat.getColor(this, R.color.acc)
        if (histLine == null) {
            histLine = Polyline(histMap)
            histLine!!.outlinePaint.strokeWidth = 8f
            histMap.overlays.add(histLine!!)
        }
        histLine!!.outlinePaint.color = col
        histLine!!.setPoints(shown.map { GeoPoint(it.lat!!, it.lon!!) })
        if (histStart == null) {
            histStart = Marker(histMap)
            histStart!!.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            histStart!!.icon = ContextCompat.getDrawable(this, R.drawable.ic_dot_green)
            histMap.overlays.add(histStart!!)
        }
        histStart!!.position = GeoPoint(shown.first().lat!!, shown.first().lon!!)
        if (idx < max) {
            val cp = pts[idx + 1]
            if (histCut == null) {
                histCut = Marker(histMap)
                histCut!!.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                histCut!!.icon = ContextCompat.getDrawable(this, R.drawable.ic_dot_yellow)
                histMap.overlays.add(histCut!!)
            }
            histCut!!.position = GeoPoint(cp.lat!!, cp.lon!!)
        } else if (histCut != null) {
            histMap.overlays.remove(histCut!!)
            histCut = null
        }
        if (histPin == null) {
            histPin = Marker(histMap)
            histPin!!.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            histMap.overlays.add(histPin!!)
        }
        histPin!!.position = GeoPoint(shown.last().lat!!, shown.last().lon!!)
        histPin!!.icon = ContextCompat.getDrawable(this, R.drawable.ic_map_pin)!!.mutate().apply { setTint(col) }
        val key = devId + ":" + rangeS
        if (fittedFor != key) {
            fittedFor = key
            val bb = bbOf(shown.map { GeoPoint(it.lat!!, it.lon!!) })
            histMap.zoomToBoundingBox(bb.increaseByScale(1.25f), false)
        }
        histMap.invalidate()
    }

    private fun havM(a: Double, b: Double, c: Double, e: Double): Double {
        val r = Math.PI / 180
        val dLa = (c - a) * r; val dLo = (e - b) * r
        val x = Math.sin(dLa / 2) * Math.sin(dLa / 2) + Math.cos(a * r) * Math.cos(c * r) * Math.sin(dLo / 2) * Math.sin(dLo / 2)
        return 2 * 6371000.0 * Math.asin(Math.sqrt(x))
    }

    private fun fmtT(ts: Long): String {
        val d = java.util.Date(ts)
        val p = { x: Int -> String.format("%02d", x) }
        return p(d.hours) + ":" + p(d.minutes) + ":" + p(d.seconds)
    }

    private fun startPlay() {
        if (slider.max <= 0) return
        playing = true
        play.text = getString(R.string.hist_pause)
        playRunnable = object : Runnable {
            override fun run() {
                if (!playing) return
                val v = if (slider.progress >= slider.max) 0 else slider.progress + 1
                slider.progress = v
                drawHistTrack()
                main.postDelayed(this, 250)
            }
        }
        main.postDelayed(playRunnable!!, 250)
    }

    private fun stopPlay() {
        playing = false
        playRunnable?.let { main.removeCallbacks(it) }
        play.text = getString(R.string.hist_play)
    }

    private fun exportCsv() {
        val pts = Store.getSeries(devId)
        val sb = StringBuilder("time,battery_pct,vbat_mv,csq,sats_used,sats_inview,speed_mps,alt_m,hdop,queue,lat,lon\n")
        pts.forEach { p ->
            sb.append(java.time.Instant.ofEpochMilli(p.t)).append(',')
                .append(p.bat ?: "").append(',')
                .append(p.mv ?: "").append(',')
                .append(p.csq ?: "").append(',')
                .append(p.satU ?: "").append(',')
                .append(p.satV ?: "").append(',')
                .append(p.spd ?: "").append(',')
                .append(p.alt ?: "").append(',')
                .append(p.hdop ?: "").append(',')
                .append(p.q ?: "").append(',')
                .append(p.lat ?: "").append(',')
                .append(p.lon ?: "").append('\n')
        }
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/csv"
        i.putExtra(Intent.EXTRA_SUBJECT, "rid-history-$devId.csv")
        i.putExtra(Intent.EXTRA_TEXT, sb.toString())
        startActivity(Intent.createChooser(i, getString(R.string.hist_excsv)))
    }

    companion object {
        const val EXTRA = "devId"
        fun open(ctx: Context, id: String) {
            ctx.startActivity(Intent(ctx, DetailActivity::class.java).putExtra(EXTRA, id))
        }
    }
}
