package com.ridobserver.app.net

import android.content.Context
import android.content.Intent
import android.os.Build

/** Small helper so UI code can start/stop the foreground service cleanly. */
object MqttServiceStarter {
    fun start(ctx: Context) {
        val i = Intent(ctx, MqttService::class.java)
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, MqttService::class.java))
    }
}
