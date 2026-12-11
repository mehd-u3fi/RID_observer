package com.ridobserver.app.data

import com.ridobserver.app.model.SeriesPoint
import org.json.JSONArray
import org.json.JSONObject

/** JSON (de)serialisation helpers for history series. */
object Json {
    fun seriesTo(p: SeriesPoint): JSONObject {
        val o = JSONObject()
        o.put("t", p.t)
        p.bat?.let { o.put("bat", it) }
        p.mv?.let { o.put("mv", it) }
        p.csq?.let { o.put("csq", it) }
        p.satU?.let { o.put("satU", it) }
        p.satV?.let { o.put("satV", it) }
        p.spd?.let { o.put("spd", it) }
        p.alt?.let { o.put("alt", it) }
        p.hdop?.let { o.put("hdop", it) }
        p.q?.let { o.put("q", it) }
        p.lat?.let { o.put("lat", it) }
        p.lon?.let { o.put("lon", it) }
        return o
    }

    fun seriesFrom(o: JSONObject): SeriesPoint {
        val p = SeriesPoint(o.optLong("t"))
        fun g(k: String) = if (o.has(k) && !o.isNull(k)) o.optDouble(k) else null
        p.bat = g("bat"); p.mv = g("mv"); p.csq = g("csq")
        p.satU = g("satU"); p.satV = g("satV"); p.spd = g("spd")
        p.alt = g("alt"); p.hdop = g("hdop"); p.q = g("q")
        p.lat = g("lat"); p.lon = g("lon")
        return p
    }

    /** Field collector shared by Store.onMessage — mirrors the PWA Hist.sample(). */
    fun sampleInto(p: SeriesPoint, d: JSONObject) {
        fun num(k: String): Double? = if (d.has(k) && !d.isNull(k)) d.optDouble(k).takeIf { !it.isNaN() } else null
        p.bat = p.bat ?: num("vbat_pct")
        p.mv = p.mv ?: num("vbat_mv")
        p.csq = p.csq ?: num("csq")
        val sats = num("sats") ?: num("sats_used")
        if (sats != null && p.satU == null) p.satU = sats
        val view = num("sats_inview") ?: num("sats_in_view") ?: num("numsats") ?: num("num_sats_in_view")
        if (view != null && p.satV == null) p.satV = view
        val spd = num("speed_mps") ?: num("speed_kmh")?.div(3.6)
        if (spd != null && p.spd == null) p.spd = spd
        val alt = num("alt_geo_m") ?: num("alt_m")
        if (alt != null && p.alt == null) p.alt = alt
        p.hdop = p.hdop ?: num("hdop")
        p.q = p.q ?: num("queue")
        val lat = num("lat"); val lon = num("lon")
        if (lat != null && lon != null && Math.abs(lat) <= 90 && Math.abs(lon) <= 180) { p.lat = lat; p.lon = lon }
    }
}
