package com.ridobserver.app

import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Boot smoke test — launches the real Application + MainActivity under Robolectric,
 * opens every tab, and asserts real views are on screen. Catches startup crashes
 * (theme, inflation, init-order, null ids) before the APK ever reaches a device.
 *
 * LEGACY graphics mode: this test exercises boot + navigation, not rendering, and
 * keeps the JVM setup free of the native graphics runtime.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class BootSmokeTest {

    private fun idleMain() = shadowOf(android.os.Looper.getMainLooper()).idle()

    @Test fun appLaunchesAndEveryTabRenders() {
        val act = Robolectric.buildActivity(MainActivity::class.java)
            .create().start().resume().visible().get()
        idleMain()

        val nav = act.findViewById<BottomNavigationView>(R.id.bottomNav)
        checkNotNull(nav) { "bottomNav is missing — activity_main.xml changed?" }
        val container = act.findViewById<ViewGroup>(R.id.container)
        checkNotNull(container) { "container is missing — activity_main.xml changed?" }
        check(container.childCount > 0) { "no fragment content shown on first launch" }

        val tabs = intArrayOf(
            R.id.nav_map, R.id.nav_rid, R.id.nav_scan,
            R.id.nav_commands, R.id.nav_settings, R.id.nav_devices)
        for (tab in tabs) {
            nav.selectedItemId = tab
            idleMain()
            check(container.childCount > 0) { "tab $tab rendered an empty container" }
        }

        val title = act.findViewById<TextView>(R.id.topTitle)
        checkNotNull(title) { "topTitle is missing" }
        check(title.text.isNotEmpty()) { "topTitle should carry the tab name" }
    }
}
