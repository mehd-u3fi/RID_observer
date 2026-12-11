package com.ridobserver.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.ridobserver.app.R
import com.ridobserver.app.data.Store
import com.ridobserver.app.util.Fmt
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/** Live multi-device map — the Kotlin twin of the PWA MapMod. */
class MapFragment : Fragment() {
    private lateinit var map: MapView
    private lateinit var info: TextView
    private val markers = HashMap<String, Marker>()
    private val lines = HashMap<String, Polyline>()

    private val storeListener = {
        view?.let { redraw() }
        Unit
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View =
        i.inflate(R.layout.fragment_map, c, false)

    override fun onViewCreated(v: View, s: Bundle?) {
        map = v.findViewById(R.id.mapView)
        info = v.findViewById(R.id.mapInfo)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.controller.setZoom(13.0)
        map.controller.setCenter(org.osmdroid.util.GeoPoint(31.822077, 117.115362))
        v.findViewById<TextView>(R.id.btnFitAll).setOnClickListener { fitAll() }
        v.findViewById<TextView>(R.id.btnClearTracks).setOnClickListener {
            lines.values.forEach { map.overlays.remove(it) }
            lines.clear()
            Store.devices.values.forEach { it.track.clear() }
            redraw()
        }
        info.text = getString(R.string.map_notiles)
        redraw()
    }

    override fun onResume() { super.onResume(); map.onResume(); Store.addListener(storeListener); redraw() }
    override fun onPause() { Store.removeListener(storeListener); map.onPause(); super.onPause() }

    private fun colorOf(st: Int) = ContextCompat.getColor(requireContext(), when (st) {
        1 -> R.color.ok; 2 -> R.color.acc; 3 -> R.color.bad; 4 -> R.color.warn; else -> R.color.st0c
    })

    private fun redraw() {
        if (!this::map.isInitialized) return
        Store.devices.values.forEach { r ->
            val st = Store.devStatus(r)
            val col = colorOf(st)
            // track
            val pts = synchronized(r.track) { r.track.toList() }
            if (pts.isNotEmpty()) {
                var line = lines[r.id]
                if (line == null) {
                    line = Polyline(map)
                    line.outlinePaint.strokeWidth = 8f
                    line.outlinePaint.color = col
                    map.overlays.add(line)
                    lines[r.id] = line
                }
                line.outlinePaint.color = col
                line.setPoints(pts.map { org.osmdroid.util.GeoPoint(it.lat, it.lon) })
            }
            // marker at last known position
            val last = pts.lastOrNull()
            if (last != null) {
                var mk = markers[r.id]
                if (mk == null) {
                    mk = Marker(map)
                    mk.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    map.overlays.add(mk)
                    markers[r.id] = mk
                }
                mk.position = org.osmdroid.util.GeoPoint(last.lat, last.lon)
                mk.icon = pinDrawable(col)
                mk.title = r.id
            }
        }
        val withPos = Store.devices.values.count { it.track.isNotEmpty() }
        info.text = getString(R.string.set_rows_fmt, withPos, Store.devices.size)
        map.invalidate()
    }

    private fun fitAll() {
        val pts = Store.devices.values.flatMap { synchronized(it.track) { it.track.toList() } }
        if (pts.isEmpty()) return
        var n = -90.0; var s = 90.0; var e = -180.0; var w = 180.0
        pts.forEach { p ->
            if (p.lat > n) n = p.lat
            if (p.lat < s) s = p.lat
            if (p.lon > e) e = p.lon
            if (p.lon < w) w = p.lon
        }
        val bb = BoundingBox(n, e, s, w)
        map.zoomToBoundingBox(bb.increaseByScale(1.25f), false)
    }

    private fun pinDrawable(color: Int): android.graphics.drawable.Drawable {
        val d = ContextCompat.getDrawable(requireContext(), R.drawable.ic_map_pin)!!.mutate()
        d.setTint(color)
        return d
    }
}
