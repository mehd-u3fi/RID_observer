package com.ridobserver.app

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.LocaleListCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.ridobserver.app.data.Store
import com.ridobserver.app.net.MqttServiceStarter
import com.ridobserver.app.ui.CommandsFragment
import com.ridobserver.app.ui.DevicesFragment
import com.ridobserver.app.ui.MapFragment
import com.ridobserver.app.ui.RidFragment
import com.ridobserver.app.ui.ScanFragment
import com.ridobserver.app.ui.SettingsFragment

/** Single-activity shell with bottom navigation — mirrors the PWA tab bar. */
class MainActivity : AppCompatActivity() {
    private lateinit var chipAlerts: TextView

    private val storeListener = {
        runOnUiThread { refreshChip() }
        Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Store.init(this)
        Store.addListener(storeListener)

        chipAlerts = findViewById(R.id.chipAlerts)
        val nav = findViewById<BottomNavigationView>(R.id.bottomNav)
        nav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_devices -> show(DevicesFragment(), R.string.tab_devices)
                R.id.nav_map -> show(MapFragment(), R.string.tab_map)
                R.id.nav_rid -> show(RidFragment(), R.string.tab_rid)
                R.id.nav_scan -> show(ScanFragment(), R.string.tab_scan)
                R.id.nav_commands -> show(CommandsFragment(), R.string.tab_commands)
                R.id.nav_settings -> show(SettingsFragment(), R.string.tab_settings)
            }
            true
        }
        if (savedInstanceState == null) nav.selectedItemId = R.id.nav_devices
        refreshChip()
        // keep the background service alive if the user asked for it
        if (Store.cfgBool("keepService")) MqttServiceStarter.start(this)
    }

    private fun show(f: Fragment, titleRes: Int) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.container, f)
            .commitAllowingStateLoss()
        findViewById<TextView>(R.id.topTitle).setText(titleRes)
    }

    private fun refreshChip() {
        Store.refreshAlerts()
        chipAlerts.visibility = if (Store.lastAlerts.isEmpty()) View.GONE else View.VISIBLE
        chipAlerts.text = Store.lastAlerts.size.toString()
    }

    override fun onDestroy() {
        Store.removeListener(storeListener)
        super.onDestroy()
    }
}
