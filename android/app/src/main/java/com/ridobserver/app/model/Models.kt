package com.ridobserver.app.model

import org.json.JSONObject

/** One feed delivery: parsed payload + arrival time + source ("mqtt" / "demo"). */
class Feed(val data: JSONObject, val ts: Long, val src: String)

/** Track point (max 500 per device, same policy as the PWA). */
class TrackPt(val lat: Double, val lon: Double, val ts: Long, val heading: Double?, val src: String)

/** History sample drawn from every feed that touches the device. */
class SeriesPoint(val t: Long) {
    var bat: Double? = null; var mv: Double? = null; var csq: Double? = null
    var satU: Double? = null; var satV: Double? = null; var spd: Double? = null
    var alt: Double? = null; var hdop: Double? = null; var q: Double? = null
    var lat: Double? = null; var lon: Double? = null
}

/** BLE Remote ID beacon seen by the scanner. */
class Beacon(val bid: String) {
    var name: String? = null
    var first: Long = System.currentTimeMillis()
    var last: Long = 0
    var rssi: Int? = null
    var uasId: String? = null
    var mqttId: String? = null
    var lost: Int = 0
    val counters = HashMap<Int, Int>()
    /** message type -> (decoded json, ts, counter) */
    val msgs = HashMap<Int, Triple<JSONObject, Long, Int?>>()
    var vendor: Pair<JSONObject, Long>? = null
}

/** MQTT device aggregate — the Kotlin twin of the PWA `rec(id)`. */
class DeviceRec(val id: String) {
    var firstSeen: Long = System.currentTimeMillis()
    val feeds = HashMap<String, Feed>()
    var uasId: String? = null
    var settings: JSONObject? = null
    var settingsUasSeen: String? = null
    var identityChanged: Boolean = false
    var alertMemoQueue: Double? = null
    var alertMemoDropped: Double? = null
    var queueGrow: Boolean = false
    var droppedGrow: Boolean = false
    val track = ArrayList<TrackPt>()
    var trackSrc: String? = null
    var ble: Beacon? = null
    var pendingCmd: JSONObject? = null
    var pendingCmdSince: Long = 0
}

/** Raw log row (capped, same cap style as the PWA). */
class MsgRec(val id: Long, val ts: Long, val src: String, val topic: String, val devId: String, val text: String)
