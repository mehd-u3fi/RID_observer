package com.ridobserver.app.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.ridobserver.app.App
import com.ridobserver.app.R
import com.ridobserver.app.data.Store
import com.ridobserver.app.sim.DemoFleet

/**
 * Foreground service keeping the MQTT connection alive in the background
 * ("Keep connection alive in background" setting) — dataSync type, sticky.
 */
class MqttService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var watcher: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, buildNotification())
        Store.init(this)
        App.initChannels(this)
        if (Store.cfgStr("mqttUrl").isNotEmpty() && !MqttEngine.connected()) main.post { MqttEngine.connect() }
        if (Store.cfgBool("demo")) main.post { DemoFleet.start(this) }
        // watchdog: reconnect if the connection silently dropped
        watcher?.let { main.removeCallbacks(it) }
        val w = object : Runnable {
            override fun run() {
                if (Store.cfgStr("mqttUrl").isNotEmpty() && !MqttEngine.connected() && Store.mqttState != "busy") {
                    MqttEngine.connect()
                }
                main.postDelayed(this, 30000)
            }
        }
        watcher = w
        main.postDelayed(w, 30000)
        return START_STICKY
    }

    override fun onDestroy() {
        watcher?.let { main.removeCallbacks(it) }
        DemoFleet.stop()
        MqttEngine.flush()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("conn") == null) {
            nm.createNotificationChannel(NotificationChannel("conn", getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val st = when (Store.mqttState) {
            "on" -> getString(R.string.set_state_connected)
            "busy" -> getString(R.string.set_state_connecting)
            else -> getString(R.string.set_state_disconnected)
        }
        return NotificationCompat.Builder(this, "conn")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text, st))
            .setOngoing(true)
            .build()
    }
}
