package com.ridobserver.app.util

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.ridobserver.app.R
import java.util.Locale

/** Small formatting helpers shared by fragments. */
object Fmt {
    fun agoShort(ts: Long): String {
        val d = Math.max(0, System.currentTimeMillis() - ts)
        val s = d / 1000
        return when {
            d < 10000 -> "now"
            d < 60000 -> "${s}s"
            d < 3600000 -> "${s / 60}m"
            d < 86400000 -> "${s / 3600}h"
            else -> "${s / 86400}d"
        }
    }

    fun num2(v: Double): String = if (Math.abs(v) >= 100) String.format(Locale.US, "%.0f", v)
    else String.format(Locale.US, "%.2f", v)

    /** Inflate a label:value row for the detail "kv" cards. */
    fun kv(inflater: LayoutInflater, host: ViewGroup, label: String, value: String): View {
        val row = inflater.inflate(R.layout.item_kv, host, false)
        row.findViewById<TextView>(R.id.kvLabel).text = label
        row.findViewById<TextView>(R.id.kvValue).text = value
        host.addView(row)
        return row
    }
}
