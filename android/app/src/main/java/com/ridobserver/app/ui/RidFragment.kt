package com.ridobserver.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ridobserver.app.R
import com.ridobserver.app.ble.RidScanEngine
import com.ridobserver.app.data.Store
import com.ridobserver.app.model.Beacon
import com.ridobserver.app.util.Fmt

/** RecyclerView holder — declared top-level because Kotlin forbids nested classes inside inner classes. */
private class BeaconVH(val row: View) : RecyclerView.ViewHolder(row)

/** Remote ID BLE scanner tab — beacon list with counters, vendor frame and join status. */
class RidFragment : Fragment() {
    private lateinit var start: TextView
    private lateinit var stop: TextView
    private lateinit var state: TextView
    private lateinit var count: TextView
    private lateinit var empty: TextView
    private lateinit var list: RecyclerView
    private lateinit var adapter: BeaconAdapter

    private val storeListener = {
        view?.let { render() }
        Unit
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View =
        i.inflate(R.layout.fragment_rid, c, false)

    override fun onViewCreated(v: View, s: Bundle?) {
        start = v.findViewById(R.id.ridStart)
        stop = v.findViewById(R.id.ridStop)
        state = v.findViewById(R.id.ridState)
        count = v.findViewById(R.id.ridCount)
        empty = v.findViewById(R.id.ridEmpty)
        list = v.findViewById(R.id.ridList)
        adapter = BeaconAdapter()
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        start.setOnClickListener {
            RidScanEngine.start(requireContext())
            render()
        }
        stop.setOnClickListener {
            RidScanEngine.stop(requireContext())
            render()
        }
        render()
    }

    override fun onResume() { super.onResume(); Store.addListener(storeListener); render() }
    override fun onPause() { Store.removeListener(storeListener); super.onPause() }

    private fun render() {
        val scanning = RidScanEngine.isScanning()
        start.isEnabled = !scanning
        stop.isEnabled = scanning
        state.text = getString(if (scanning) R.string.rid_state_scanning else R.string.rid_state_off)
        val beacons = Store.beacons.values.sortedByDescending { it.last }
        count.text = getString(R.string.rid_beacons, beacons.size)
        empty.visibility = if (beacons.isEmpty()) View.VISIBLE else View.GONE
        adapter.submit(beacons)
    }

    private inner class BeaconAdapter : RecyclerView.Adapter<BeaconVH>() {
        private val items = ArrayList<Beacon>()
        fun submit(l: List<Beacon>) { items.clear(); items.addAll(l); notifyDataSetChanged() }
        override fun onCreateViewHolder(p: ViewGroup, vt: Int): BeaconVH =
            BeaconVH(layoutInflater.inflate(R.layout.item_beacon, p, false))
        override fun getItemCount() = items.size
        override fun onBindViewHolder(h: BeaconVH, pos: Int) {
            val b = items[pos]
            h.row.findViewById<TextView>(R.id.beaconName).text =
                (b.name ?: b.bid) + (b.mqttId?.let { "  " + getString(R.string.rid_join, it) } ?: "")
            h.row.findViewById<TextView>(R.id.beaconAddr).text = b.bid
            val total = b.msgs.size
            h.row.findViewById<TextView>(R.id.beaconStats).text =
                getString(R.string.rid_rssi, b.rssi ?: 0) + " · " +
                getString(R.string.rid_msgs, total) + " · " +
                getString(R.string.rid_lost, b.lost) + " · " +
                Fmt.agoShort(if (b.last > 0) b.last else b.first)
            h.row.findViewById<TextView>(R.id.beaconLast).text = describe(b)
            h.row.findViewById<TextView>(R.id.beaconVendor).text = describeVendor(b)
        }
    }

    private fun describe(b: Beacon): String {
        val order = listOf(0, 1, 4, 2, 3, 5)
        for (t in order) {
            val m = b.msgs[t] ?: continue
            val dec = m.first
            return when (t) {
                0 -> getString(R.string.rid_basic, dec.optString("uas_id", "—"), dec.optInt("id_type", 0), dec.optInt("ua_type", 0))
                1 -> {
                    val lat = if (dec.isNull("lat")) "—" else dec.optDouble("lat").toString()
                    val lon = if (dec.isNull("lon")) "—" else dec.optDouble("lon").toString()
                    val alt = if (dec.isNull("alt_geo")) "—" else dec.optDouble("alt_geo").toString()
                    val spd = if (dec.isNull("speed")) "—" else dec.optDouble("speed").toString()
                    val dir = if (dec.isNull("dirDeg")) "—" else dec.optDouble("dirDeg").toString()
                    getString(R.string.rid_loc, lat, lon, alt, spd, dir)
                }
                4 -> {
                    val op = if (dec.isNull("op_lat")) "—" else dec.optDouble("op_lat").toString() + "," + dec.optDouble("op_lon").toString()
                    getString(R.string.rid_system, op, "area " + dec.optInt("area_count", 0))
                }
                2, 3, 5 -> getString(R.string.rid_text, dec.optString("text"))
                else -> dec.toString().take(120)
            }
        }
        return getString(R.string.rid_lastmsg) + ": —"
    }

    private fun describeVendor(b: Beacon): String {
        val v = b.vendor ?: return ""
        val dec = v.first
        if (dec.optBoolean("unknown")) return getString(R.string.rid_vendor_unknown, dec.optInt("ver", 0))
        val accel = dec.optJSONArray("accel")
        val mag = dec.optJSONArray("mag")
        val heading = if (dec.has("heading") && !dec.isNull("heading")) dec.optInt("heading").toString() else "—"
        val fa = if (accel != null) String.format("%.3f/%.3f/%.3f", accel.optDouble(0), accel.optDouble(1), accel.optDouble(2)) else "—"
        val fm = if (mag != null) String.format("%.1f/%.1f/%.1f", mag.optDouble(0), mag.optDouble(1), mag.optDouble(2)) else "—"
        return getString(R.string.rid_vendor, fa, fm, heading,
            getString(if (dec.optBoolean("disturbed")) R.string.rid_disturbed else R.string.rid_steady))
    }
}
