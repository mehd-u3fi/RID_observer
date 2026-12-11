package com.ridobserver.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.ridobserver.app.data.Store
import com.ridobserver.app.model.SeriesPoint

/**
 * Line chart with bucket averaging + gradient fill + touch tooltip — the
 * Kotlin twin of the PWA `Hist.drawChart` SVG renderer.
 */
class ChartView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {

    private var pts: List<SeriesPoint> = emptyList()
    private var metric = "bat"
    private var rangeS: Long = 3600000L
    private var touchX = -1f

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1F7896BE.toInt(); strokeWidth = 1f }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7F93AD.toInt(); textSize = 22f }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF71B2839.toInt(); textSize = 24f
        style = Paint.Style.FILL
    }
    private val tipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEAF1FB.toInt(); textSize = 22f }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8EA2BD.toInt(); textSize = 26f; textAlign = Paint.Align.CENTER }

    val metrics = listOf(
        Triple("bat", 0xFF2EE58A.toInt(), "%"),
        Triple("csq", 0xFFFFC44D.toInt(), ""),
        Triple("satU", 0xFF4CC2FF.toInt(), ""),
        Triple("satV", 0xFFB49DFF.toInt(), ""),
        Triple("spd", 0xFFFF9D5C.toInt(), " m/s"),
        Triple("alt", 0xFF5CE0D8.toInt(), " m"),
        Triple("hdop", 0xFFFF7B9D.toInt(), ""),
        Triple("q", 0xFFE0C65C.toInt(), "")
    )

    fun setMetric(m: String) { metric = m; invalidate() }
    fun setRange(range: Long) { rangeS = range; invalidate() }

    fun update(list: List<SeriesPoint>) {
        pts = filterRange(list)
        invalidate()
    }

    private fun filterRange(list: List<SeriesPoint>): List<SeriesPoint> {
        if (rangeS <= 0L) return list
        val cut = System.currentTimeMillis() - rangeS
        var i = list.size - 1
        while (i >= 0 && list[i].t >= cut) i--
        return list.drop(i + 1)
    }

    private fun acc(p: SeriesPoint): Double? = when (metric) {
        "bat" -> p.bat; "csq" -> p.csq; "satU" -> p.satU; "satV" -> p.satV
        "spd" -> p.spd; "alt" -> p.alt; "hdop" -> p.hdop; "q" -> p.q
        else -> null
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val W = width.toFloat(); val H = height.toFloat()
        c.drawColor(0xFF080D15.toInt())
        if (pts.size < 2 || pts.none { acc(it) != null }) {
            c.drawText(context.getString(com.ridobserver.app.R.string.hist_nodata), W / 2, H / 2, emptyPaint)
            return
        }
        val vals = pts.mapNotNull { acc(it) }
        var mn = vals.min(); var mx = vals.max()
        if (mx - mn < 1e-9) { mn -= 1; mx += 1 }
        val pad = (mx - mn) * 0.14; mn -= pad; mx += pad
        val pl = 46f; val pr = 10f; val pt = 14f; val pb = 26f
        val w = W - pl - pr; val h = H - pt - pb
        val t0 = pts.first().t; val t1 = pts.last().t
        fun X(ts: Long) = pl + (ts - t0).toFloat() / (t1 - t0).coerceAtLeast(1).toFloat() * w
        fun Y(v: Double) = (pt + (1 - (v - mn) / (mx - mn)).toFloat() * h).coerceAtLeast(pt).coerceAtMost(pt + h)

        // bucket by pixel x, average — same trick as the SVG renderer
        val buckets = LinkedHashMap<Int, DoubleArray>() // x -> [sum, n, t]
        pts.forEach { p ->
            val v = acc(p) ?: return@forEach
            val x = X(p.t).toInt().coerceIn(pl.toInt(), (W - pr).toInt())
            val b0 = buckets[x]
            if (b0 == null) {
                buckets[x] = doubleArrayOf(v, 1.0, p.t.toDouble())
            } else {
                b0[0] += v; b0[1] = b0[1] + 1.0; b0[2] = p.t.toDouble()
            }
        }
        val segs = buckets.entries.sortedBy { it.key }.map { Triple(it.key.toFloat(), it.value[0] / it.value[1], it.value[2].toLong()) }

        // grid + y labels
        ticks(mn, mx).forEach { v ->
            val y = Y(v)
            c.drawLine(pl, y, W - pr, y, gridPaint)
            c.drawText(fmtV(v), 6f, y + 8f, axisPaint)
        }
        // x labels: start / mid / end
        val mid = pts[pts.size / 2]
        listOf(t0, mid.t, t1).forEach { ts ->
            c.drawText(fmtT(ts), X(ts) - 26f, H - 6f, axisPaint)
        }

        // area + line
        val color = metrics.firstOrNull { it.first == metric }?.second ?: 0xFF4CC2FF.toInt()
        linePaint.color = color
        val path = Path()
        segs.forEachIndexed { i, s -> if (i == 0) path.moveTo(s.first, Y(s.second)) else path.lineTo(s.first, Y(s.second)) }
        if (segs.size > 1) {
            val area = Path(path)
            area.lineTo(segs.last().first, pt + h); area.lineTo(segs.first().first, pt + h); area.close()
            fillPaint.shader = LinearGradient(0f, pt, 0f, pt + h,
                (color and 0x00FFFFFF) or 0x42000000.toInt(), color and 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawPath(area, fillPaint)
        }
        c.drawPath(path, linePaint)

        // last point marker
        val last = segs.last()
        dotPaint.color = color
        c.drawCircle(last.first, Y(last.second), 5f, dotPaint)
        dotPaint.alpha = 60
        c.drawCircle(last.first, Y(last.second), 11f, dotPaint)
        dotPaint.alpha = 255

        // tooltip near the touch point
        if (touchX >= 0) {
            var best: Triple<Float, Double, Long>? = null
            var bd = Float.MAX_VALUE
            segs.forEach { s -> val d = Math.abs(s.first - touchX); if (d < bd) { bd = d; best = s } }
            best?.let { b ->
                val txt = fmtV(b.second) + (metrics.firstOrNull { it.first == metric }?.third ?: "") + " · " + fmtT(b.third)
                val bw = tipTextPaint.measureText(txt) + 20f
                val bx = (b.first - bw / 2).coerceIn(4f, W - bw - 4f)
                c.drawRoundRect(bx, 6f, bx + bw, 42f, 8f, 8f, tipPaint)
                c.drawText(txt, bx + 10f, 32f, tipTextPaint)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> { touchX = e.x; invalidate(); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { touchX = -1f; invalidate(); performClick() }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean { return super.performClick() }

    private fun ticks(mn: Double, mx: Double): List<Double> {
        val span = (mx - mn).coerceAtLeast(1e-9)
        val step0 = span / 3.5
        val mag = Math.pow(10.0, Math.floor(Math.log10(step0)))
        val nrm = step0 / mag
        val step = (if (nrm >= 5) 5.0 else if (nrm >= 2) 2.0 else 1.0) * mag
        val out = ArrayList<Double>()
        var v = Math.ceil(mn / step) * step
        while (v <= mx + step * 1e-6) { out.add(v); v += step }
        return out
    }

    private fun fmtV(v: Double): String {
        val a = Math.abs(v)
        return when {
            a >= 100000 -> String.format("%.0fk", v / 1000)
            a >= 1000 -> String.format("%.1fk", v / 1000)
            a >= 100 -> String.format("%.0f", v)
            a >= 10 -> String.format("%.1f", v)
            else -> String.format("%.2f", v)
        }
    }

    private fun fmtT(ts: Long): String {
        val d = java.util.Date(ts)
        val p = { x: Int -> String.format("%02d", x) }
        val hm = p(d.hours) + ":" + p(d.minutes)
        return if (rangeS > 86400000L * 1.5) "" + (d.month + 1) + "/" + d.date + " " + hm
        else if (rangeS > 600000L) hm
        else hm + ":" + p(d.seconds)
    }
}
