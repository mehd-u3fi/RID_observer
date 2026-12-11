package com.ridobserver.app.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ridobserver.app.R
import com.ridobserver.app.data.Store
import com.ridobserver.app.model.DeviceRec
import com.ridobserver.app.util.Fmt

/** RecyclerView holder — declared top-level because Kotlin forbids nested classes inside inner classes. */
private class DevVH(val row: View) : RecyclerView.ViewHolder(row)

class DevicesFragment : Fragment() {
    private lateinit var tilesHost: LinearLayout
    private lateinit var alertCard: View
    private lateinit var alertList: LinearLayout
    private lateinit var empty: TextView
    private lateinit var list: RecyclerView
    private lateinit var adapter: DevAdapter
    private var filter = 0
    private var sort = 0

    private val storeListener = {
        view?.let { render() }
        Unit
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View =
        i.inflate(R.layout.fragment_devices, c, false)

    override fun onViewCreated(v: View, s: Bundle?) {
        tilesHost = v.findViewById(R.id.statTiles)
        alertCard = v.findViewById(R.id.alertCard)
        alertList = v.findViewById(R.id.alertList)
        empty = v.findViewById(R.id.devEmpty)
        list = v.findViewById(R.id.devList)
        adapter = DevAdapter()
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter

        val fSpin = v.findViewById<android.widget.Spinner>(R.id.devFilter)
        val sSpin = v.findViewById<android.widget.Spinner>(R.id.devSort)
        fSpin.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, arrayOf(
            getString(R.string.dev_filter_all), getString(R.string.dev_filter_air), getString(R.string.dev_filter_ground),
            getString(R.string.dev_filter_emerg), getString(R.string.dev_filter_live), getString(R.string.dev_filter_stale)))
        sSpin.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, arrayOf(
            getString(R.string.dev_sort_fresh), getString(R.string.dev_sort_name), getString(R.string.dev_sort_status), getString(R.string.dev_sort_batt)))
        fSpin.onItemSelectedListener = sel { filter = it; render() }
        sSpin.onItemSelectedListener = sel { sort = it; render() }
        render()
    }

    private fun sel(f: (Int) -> Unit) = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: android.widget.AdapterView<*>?, v2: View?, pos: Int, id: Long) = f(pos)
        override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
    }

    override fun onResume() { super.onResume(); Store.addListener(storeListener); render() }
    override fun onPause() { Store.removeListener(storeListener); super.onPause() }

    private fun render() {
        renderTiles()
        renderAlerts()
        var items = Store.devices.values.toList()
        items = when (filter) {
            1 -> items.filter { Store.devStatus(it) == 2 }
            2 -> items.filter { Store.devStatus(it) == 1 }
            3 -> items.filter { Store.devStatus(it) == 3 }
            4 -> items.filter { Store.feedState(it, "broadcast") == "fresh" }
            5 -> items.filter { Store.devices.containsKey(it.id) && listOf("broadcast", "sensors", "status", "position").any { f -> Store.feedState(it, f) == "stale" } }
            else -> items
        }
        items = when (sort) {
            1 -> items.sortedBy { it.id }
            2 -> items.sortedBy { Store.devStatus(it) }
            3 -> items.sortedBy { batteryOf(it) ?: 101.0 }
            else -> items.sortedByDescending { Store.lastSeen(it) }
        }
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        list.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        adapter.submit(items)
    }

    private fun batteryOf(r: DeviceRec): Double? = r.feeds["status"]?.data?.let { Store.num(it, "vbat_pct") }

    private fun renderTiles() {
        if (tilesHost.childCount > 0) return // built once; numbers are separate TextViews
        val row1 = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        val row2 = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        val defs = listOf(
            TileSpec("FLEET", R.string.stat_fleet, R.color.acc, R.drawable.bg_tile_acc, 0),
            TileSpec("AIR", R.string.stat_air, R.color.ok, R.drawable.bg_tile_ok, 1),
            TileSpec("ALERTS", R.string.stat_alerts, R.color.warn, R.drawable.bg_tile_warn, 2),
            TileSpec("BATT", R.string.stat_batt, R.color.acc2, R.drawable.bg_tile_acc2, 3)
        )
        defs.forEachIndexed { idx, spec ->
            val host = if (idx < 2) row1 else row2
            val cell = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(0, 0, if (idx % 2 == 0) 8 else 0, 8) }
                background = ContextCompat.getDrawable(requireContext(), spec.bg)
                setPadding(dp(12), dp(12), dp(12), dp(12))
            }
            val num = TextView(requireContext()).apply {
                id = View.generateViewId()
                textSize = 26f; setTextColor(ContextCompat.getColor(requireContext(), spec.color)); typeface = Typeface.DEFAULT_BOLD
            }
            val lbl = TextView(requireContext()).apply {
                textSize = 10.5f; setTextColor(ContextCompat.getColor(requireContext(), R.color.mut))
                text = getString(spec.label); letterSpacing = 0.06f
            }
            cell.addView(num); cell.addView(lbl)
            host.addView(cell)
            tileIds[idx] = num
        }
        tilesHost.addView(row1); tilesHost.addView(row2)
        renderTileValues()
    }

    private val tileIds = arrayOfNulls<TextView>(4)

    private fun renderTileValues() {
        val air = Store.devices.values.count { Store.devStatus(it) == 2 }
        val batts = Store.devices.values.mapNotNull { batteryOf(it) }
        val avg = if (batts.isEmpty()) null else batts.sum() / batts.size
        tileIds[0]?.text = Store.devices.size.toString()
        tileIds[1]?.text = air.toString()
        tileIds[2]?.text = Store.lastAlerts.size.let { if (it > 0) it.toString() else "0" }
        tileIds[3]?.text = avg?.let { String.format("%.0f%%", it) } ?: "—"
        tileIds[2]?.setTextColor(ContextCompat.getColor(requireContext(), if (Store.lastAlerts.any { it.sev == "bad" }) R.color.bad else R.color.warn))
    }

    private fun renderAlerts() {
        Store.refreshAlerts()
        alertCard.visibility = if (Store.lastAlerts.isEmpty()) View.GONE else View.VISIBLE
        alertList.removeAllViews()
        Store.lastAlerts.forEach { a ->
            val tv = TextView(requireContext()).apply {
                text = getString(R.string.alerts_h_name, getString(resIdOf(a.key)), a.devId + (a.extra?.let { " · $it" } ?: ""))
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(requireContext(), if (a.sev == "bad") R.color.bad else R.color.warn))
                background = ContextCompat.getDrawable(requireContext(), if (a.sev == "bad") R.drawable.bg_alert_bad else R.drawable.bg_alert_warn)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 0, dp(6)) }
            }
            alertList.addView(tv)
        }
        renderTileValues()
    }

    private fun resIdOf(key: String): Int = when (key) {
        "alert_offline" -> R.string.alert_offline
        "alert_nofix" -> R.string.alert_nofix
        "alert_staleb" -> R.string.alert_staleb
        "alert_batt" -> R.string.alert_batt
        "alert_queue" -> R.string.alert_queue
        "alert_dropped" -> R.string.alert_dropped
        "alert_ident" -> R.string.alert_ident
        "alert_stalelink" -> R.string.alert_stalelink
        else -> R.string.alert_dup
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private class TileSpec(val tag: String, val label: Int, val color: Int, val bg: Int, val idx: Int)

    /* ---------- device card list ---------- */
    private inner class DevAdapter : RecyclerView.Adapter<DevVH>() {
        private val items = ArrayList<DeviceRec>()
        fun submit(l: List<DeviceRec>) { items.clear(); items.addAll(l); notifyDataSetChanged() }

        override fun onCreateViewHolder(p: ViewGroup, vt: Int): DevVH =
            DevVH(layoutInflater.inflate(R.layout.item_device, p, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: DevVH, pos: Int) {
            val r = items[pos]
            val st = Store.devStatus(r)
            val name = h.row.findViewById<TextView>(R.id.devName)
            val idTv = h.row.findViewById<TextView>(R.id.devId)
            val pill = h.row.findViewById<TextView>(R.id.devStatus)
            val met = h.row.findViewById<TextView>(R.id.devMetrics)
            val feeds = h.row.findViewById<TextView>(R.id.devFeeds)
            val icon = h.row.findViewById<android.widget.ImageView>(R.id.devIcon)

            name.text = r.id
            idTv.text = r.uasId ?: "—"
            pill.text = getString(when (st) {
                1 -> R.string.st1; 2 -> R.string.st2; 3 -> R.string.st3; 4 -> R.string.st4; else -> R.string.st0
            })
            val (pillBg, bubbleColor) = when (st) {
                1 -> R.drawable.bg_pill_ok to R.color.ok
                2 -> R.drawable.bg_pill_air to R.color.acc
                3 -> R.drawable.bg_pill_bad to R.color.bad
                4, 0 -> R.drawable.bg_pill_grey to R.color.st0c
                else -> R.drawable.bg_pill_grey to R.color.st0c
            }
            pill.background = ContextCompat.getDrawable(requireContext(), pillBg)
            pill.setTextColor(ContextCompat.getColor(requireContext(), bubbleColor))
            icon.setColorFilter(ContextCompat.getColor(requireContext(), bubbleColor))

            val stD = r.feeds["status"]?.data
            val pct = stD?.let { Store.num(it, "vbat_pct") }
            val csq = stD?.let { Store.num(it, "csq") }
            val sats = stD?.let { Store.num(it, "sats") } ?: r.feeds["broadcast"]?.data?.let { Store.num(it, "sats") }
            val spd = r.feeds["broadcast"]?.data?.let { Store.num(it, "speed_mps") }
            val alt = r.feeds["broadcast"]?.data?.let { Store.num(it, "alt_geo_m") }
            val ago = Fmt.agoShort(Store.lastSeen(r))
            val bCol = when { pct == null -> R.color.text; pct <= 20 -> R.color.bad; pct <= 45 -> R.color.warn; else -> R.color.ok }
            met.text = "🔋 " + (pct?.let { String.format("%.0f%%", it) } ?: "—") +
                "  📶 " + (csq?.let { it.toInt().toString() } ?: "—") +
                "  🛰 " + (sats?.let { it.toInt().toString() } ?: "—") + " " + getString(R.string.sat_unit) +
                (spd?.let { "  ✈ " + String.format("%.0f ", it * 3.6) + getString(R.string.kmh) } ?: "") +
                (alt?.let { "  ↑ " + String.format("%.0f ", it) + getString(R.string.meters) } ?: "") +
                "  🕒 " + ago
            met.setTextColor(ContextCompat.getColor(requireContext(), R.color.mut))

            val dot = { f: String ->
                when (Store.feedState(r, f)) { "fresh" -> "●"; "stale" -> "◐"; else -> "○" }
            }
            feeds.text = dot("broadcast") + " " + getString(R.string.feed_broadcast) + "  " +
                dot("sensors") + " " + getString(R.string.feed_sensors) + "  " +
                dot("status") + " " + getString(R.string.feed_status) + "  " +
                dot("position") + " " + getString(R.string.feed_position) +
                (if (r.ble != null) "  ·  " + getString(R.string.det_prov) else "")
            h.row.setOnClickListener { DetailActivity.open(requireContext(), r.id) }
        }
    }
}
