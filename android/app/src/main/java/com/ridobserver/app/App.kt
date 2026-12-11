package com.ridobserver.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.ridobserver.app.data.Store
import com.ridobserver.app.net.MqttEngine
import org.osmdroid.config.Configuration
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Store.publisher = MqttEngine
        initChannels(this)
        // osmdroid: cache + user agent (required by OSM tile usage policy)
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = packageName
        cfg.osmdroidBasePath = File(cacheDir, "osmdroid")
        cfg.osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        // restore chosen language (fa / en)
        val lang = Store.cfgStr("lang")
        if (lang.isNotEmpty()) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
    }

    companion object {
        fun initChannels(ctx: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel("conn") == null)
                    nm.createNotificationChannel(NotificationChannel("conn", ctx.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
                if (nm.getNotificationChannel("alerts") == null)
                    nm.createNotificationChannel(NotificationChannel("alerts", ctx.getString(R.string.notif_alert_channel), NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
    }
}
