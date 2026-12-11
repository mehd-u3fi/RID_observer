package com.ridobserver.app.ble

import org.json.JSONArray
import org.json.JSONObject

/**
 * ASTM F3411-22a Remote ID decoders — byte-exact port of the PWA parse25 /
 * parseVendor (brief §4.1 pack, §7.1-7.5).
 */
object RidParser {
    val UUID0FFFA = java.util.UUID.fromString("0000faff-0000-1000-8000-00805f9b34fb")
    const val VENDOR_COMPANY_ID = 0xFFFF

    private val ACC = arrayOf(
        "≥18.5 km", "3 km", "930 m", "370 m", "185 m", "93 m", "30 m", "10 m", "3 m", "1 m", "<1 m"
    )

    private fun u(b: Byte) = b.toInt() and 0xFF
    private fun u16le(m: ByteArray, i: Int) = u(m[i]) or (u(m[i + 1]) shl 8)
    private fun i32le(m: ByteArray, i: Int): Int =
        u(m[i]) or (u(m[i + 1]) shl 8) or (u(m[i + 2]) shl 16) or (u(m[i + 3]) shl 24)

    private fun ascii(arr: ByteArray, from: Int, to: Int): String {
        val sb = StringBuilder()
        for (i in from until to) {
            val c = u(arr[i])
            if (c == 0) break
            sb.append(c.toChar())
        }
        return sb.toString().trimEnd()
    }

    /** Decode one 25-byte ASTM message. */
    fun parse25(m: ByteArray): JSONObject {
        val out = JSONObject()
        val b0 = u(m[0])
        val type = b0 shr 4
        val ver = b0 and 0x0F
        out.put("type", type); out.put("ver", ver)
        when (type) {
            0 -> { // Basic ID
                out.put("id_type", (u(m[1]) shr 4) and 0xF)
                out.put("ua_type", u(m[1]) and 0x0F)
                out.put("uas_id", ascii(m, 2, 22))
            }
            1 -> { // Location/Vector
                val f = u(m[1])
                out.put("status", (f shr 4) and 0x0F)
                out.put("spd_mult", f and 1)
                out.put("height_type", (f shr 2) and 1)
                val ew = (f shr 1) and 1 == 1
                if (u(m[2]) == 0xFF) out.put("dirDeg", JSONObject.NULL)
                else out.put("dirDeg", u(m[2]) + if (ew) 180 else 0)
                if (u(m[3]) == 0xFF) out.put("speed", JSONObject.NULL)
                else out.put("speed", if (f and 1 == 1) 63.75 + u(m[3]) * 0.75 else u(m[3]) * 0.25)
                if (m[4] == 0x80.toByte()) out.put("vspeed", JSONObject.NULL)
                else out.put("vspeed", m[4] * 0.5)
                val la = i32le(m, 5); val lo = i32le(m, 9)
                out.put("lat", if (la == Int.MIN_VALUE) JSONObject.NULL else la / 1e7)
                out.put("lon", if (lo == Int.MIN_VALUE) JSONObject.NULL else lo / 1e7)
                val ab = u16le(m, 13); val ag = u16le(m, 15); val hh = u16le(m, 17)
                out.put("alt_baro", if (ab == 0xFFFF) JSONObject.NULL else ab * 0.5 - 1000)
                out.put("alt_geo", if (ag == 0xFFFF) JSONObject.NULL else ag * 0.5 - 1000)
                out.put("height", if (hh == 0xFFFF) JSONObject.NULL else hh * 0.5 - 1000)
                val ha = ACC[u(m[19]) and 0xF]; val va = ACC[(u(m[19]) shr 4) and 0xF]
                out.put("h_acc", ha ?: JSONObject.NULL); out.put("v_acc", va ?: JSONObject.NULL)
                val ts10 = u16le(m, 21)
                out.put("ts", if (ts10 >= 36000) JSONObject.NULL else ts10 / 10.0)
                out.put("ts_acc", u(m[23]))
            }
            4 -> { // System
                val f = u(m[1])
                out.put("op_loc_type", f and 0x3)
                out.put("classification", (f shr 2) and 0x7)
                val la = i32le(m, 2); val lo = i32le(m, 6)
                out.put("op_lat", if (la == Int.MIN_VALUE) JSONObject.NULL else la / 1e7)
                out.put("op_lon", if (lo == Int.MIN_VALUE) JSONObject.NULL else lo / 1e7)
                out.put("area_count", u16le(m, 10))
                out.put("area_radius", u(m[12]) * 10)
                val ce = u16le(m, 13); val fl = u16le(m, 15); val oa = u16le(m, 18)
                out.put("area_ceiling", if (ce == 0xFFFF) JSONObject.NULL else ce * 0.5 - 1000)
                out.put("area_floor", if (fl == 0xFFFF) JSONObject.NULL else fl * 0.5 - 1000)
                out.put("eu_class", u(m[17]) and 0xF)
                out.put("eu_category", (u(m[17]) shr 4) and 0xF)
                out.put("op_alt", if (oa == 0xFFFF) JSONObject.NULL else oa * 0.5 - 1000)
                val tsx = (u16le(m, 20).toLong() or (u16le(m, 22).toLong() shl 16)) and 0xFFFFFFFFL
                out.put("epoch2019", if (tsx != 0L) java.time.Instant.ofEpochMilli(1546300800000L + tsx * 1000).toString() else JSONObject.NULL)
            }
            3 -> out.put("text", ascii(m, 1, 25))
            5 -> out.put("text", ascii(m, 1, 21))
            else -> {
                val sb = StringBuilder()
                for (i in 1 until m.size) sb.append(String.format("%02x", u(m[i])))
                out.put("raw", sb.toString())
            }
        }
        return out
    }

    /** Decode a broadcast.pack hex header F2 19 <count> + count × 25-byte messages. */
    fun decodePack(hexStr: String?): JSONArray? {
        val h = (hexStr ?: "").replace(Regex("[^0-9a-fA-F]"), "")
        if (h.length < 6) return null
        if (h[0].lowercaseChar() != 'f' || h[1] != '2' || h[2] != '1' || h[3] != '9') return null
        var count = h.substring(4, 6).toInt(16)
        count = count.coerceAtMost(16)
        val out = JSONArray()
        var i = 0
        while (i < count) {
            val off = 6 + i * 50
            if (off + 50 > h.length) break
            val b = ByteArray(25)
            for (j in 0 until 25) b[j] = h.substring(off + j * 2, off + j * 2 + 2).toInt(16).toByte()
            val t = (u(b[0]) shr 4)
            if (t > 6 && t != 15) { i++; continue }
            out.put(parse25(b))
            i++
        }
        return out
    }

    /** Vendor sensor frame (company 0xFFFF): ver, flags, ax ay az, mx my mz, heading. */
    fun parseVendor(b: ByteArray): JSONObject {
        if (b.size < 3) {
            val o = JSONObject(); o.put("unknown", true); return o
        }
        val ver = u(b[0]); val flags = u(b[1])
        if (ver != 0x01) {
            val o = JSONObject()
            o.put("ver", ver); o.put("unknown", true)
            val sb = StringBuilder()
            for (i in b.indices) sb.append(String.format("%02x", u(b[i])))
            o.put("raw", sb.toString())
            return o
        }
        fun rd16(i: Int): Int {
            val v = u(b[i]) or (u(b[i + 1]) shl 8)
            return if (v and 0x8000 != 0) v - 0x10000 else v
        }
        val dec = JSONObject()
        dec.put("ver", ver); dec.put("flags", flags)
        dec.put("disturbed", flags and 8 != 0)
        if (flags and 1 != 0 && b.size >= 8) {
            dec.put("accel", JSONArray().put(rd16(2) / 1000.0).put(rd16(4) / 1000.0).put(rd16(6) / 1000.0))
        }
        if (flags and 2 != 0 && b.size >= 14) {
            dec.put("mag", JSONArray().put(rd16(8) / 10.0).put(rd16(10) / 10.0).put(rd16(12) / 10.0))
        }
        if (flags and 4 != 0 && b.size > 14) dec.put("heading", u(b[14]))
        return dec
    }
}
