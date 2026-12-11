package com.ridobserver.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.fragment.app.Fragment
import com.ridobserver.app.R
import com.ridobserver.app.data.Store
import com.ridobserver.app.net.MqttEngine
import com.ridobserver.app.net.MqttServiceStarter
import com.ridobserver.app.sim.DemoFleet

/** Broker / service / language / demo / storage settings — Kotlin twin of the PWA settings tab. */
class SettingsFragment : Fragment() {
    private val storeListener = {
        view?.let { renderState() }
        Unit
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View =
        i.inflate(R.layout.fragment_settings, c, false)

    override fun onViewCreated(v: View, s: Bundle?) {
        val url = v.findViewById<EditText>(R.id.setUrl)
        val user = v.findViewById<EditText>(R.id.setUser)
        val pass = v.findViewById<EditText>(R.id.setPass)
        val tls = v.findViewById<CheckBox>(R.id.setTls)
        val service = v.findViewById<CheckBox>(R.id.setService)
        val demo = v.findViewById<CheckBox>(R.id.setDemo)
        val lang = v.findViewById<Spinner>(R.id.setLang)

        url.setText(Store.cfgStr("mqttUrl"))
        user.setText(Store.cfgStr("mqttUser"))
        pass.setText(Store.cfgStr("mqttPass"))
        tls.isChecked = Store.cfgBool("tls")
        service.isChecked = Store.cfgBool("keepService")
        demo.isChecked = Store.cfgBool("demo")

        v.findViewById<TextView>(R.id.setConnect).setOnClickListener {
            val u = url.text.toString().trim()
            if (!Regex("^wss?://|^ssl://|^tcp://", RegexOption.IGNORE_CASE).containsMatchIn(u)) {
                Toast.makeText(requireContext(), R.string.set_err_url, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Store.setCfg("mqttUrl", u)
            Store.setCfg("mqttUser", user.text.toString().trim())
            Store.setCfg("mqttPass", pass.text.toString())
            Store.setCfg("tls", tls.isChecked)
            MqttEngine.connect()
            if (service.isChecked) MqttServiceStarter.start(requireContext())
            renderState()
        }
        v.findViewById<TextView>(R.id.setDisconnect).setOnClickListener {
            MqttEngine.disconnect()
            MqttServiceStarter.stop(requireContext())
            renderState()
        }
        service.setOnCheckedChangeListener { _, checked ->
            Store.setCfg("keepService", checked)
            if (checked) MqttServiceStarter.start(requireContext()) else MqttServiceStarter.stop(requireContext())
        }
        demo.setOnCheckedChangeListener { _, checked ->
            Store.setCfg("demo", checked)
            if (checked) DemoFleet.start(requireContext()) else DemoFleet.stop()
        }
        // resume the fleet if the saved preference is still on
        if (demo.isChecked) DemoFleet.start(requireContext())
        lang.setSelection(if (Store.cfgStr("lang") == "fa") 1 else 0)
        lang.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v2: View?, pos: Int, id: Long) {
                val tag = if (pos == 1) "fa" else "en"
                if (Store.cfgStr("lang") != tag) {
                    Store.setCfg("lang", tag)
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                }
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        v.findViewById<TextView>(R.id.setClearMsgs).setOnClickListener {
            android.app.AlertDialog.Builder(requireContext())
                .setMessage(R.string.set_confirm_clear)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    Store.clearMsgs()
                    Store.clearSeriesAll()
                    toast(getString(R.string.set_cleared))
                    renderState()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        renderState()
    }

    override fun onResume() { super.onResume(); Store.addListener(storeListener); renderState() }
    override fun onPause() { Store.removeListener(storeListener); super.onPause() }

    private fun toast(m: String) = Toast.makeText(requireContext(), m, Toast.LENGTH_SHORT).show()

    private fun renderState() {
        val v = view ?: return
        val state = v.findViewById<TextView>(R.id.setState)
        val err = v.findViewById<TextView>(R.id.setMqttErr)
        state.text = getString(R.string.set_state) + ": " + getString(when (Store.mqttState) {
            "on" -> R.string.set_state_connected
            "busy" -> R.string.set_state_connecting
            else -> R.string.set_state_disconnected
        })
        if (Store.mqttErr != null) {
            err.visibility = View.VISIBLE
            err.text = Store.mqttErr
        } else err.visibility = View.GONE
        val counts = Store.dbCounts()
        v.findViewById<TextView>(R.id.setRows).text = getString(R.string.set_rows, counts.first, counts.second)
    }
}
