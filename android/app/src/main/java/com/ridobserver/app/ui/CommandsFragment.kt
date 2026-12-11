package com.ridobserver.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.ridobserver.app.R
import com.ridobserver.app.data.Store
import com.ridobserver.app.sim.DemoFleet
import com.ridobserver.app.util.Fmt
import org.json.JSONArray
import org.json.JSONObject

/** Device settings / board commands — the Kotlin twin of the PWA commands tab. */
class CommandsFragment : Fragment() {
    private lateinit var devSpin: Spinner
    private lateinit var fUas: EditText
    private lateinit var fOp: EditText
    private lateinit var fIdType: Spinner
    private lateinit var fUaType: Spinner
    private lateinit var fOpLoc: Spinner
    private lateinit var fOpLat: EditText
    private lateinit var fOpLon: EditText
    private lateinit var fRidInt: EditText
    private lateinit var fBleInt: EditText
    private lateinit var fBleAdv: EditText
    private lateinit var fBoard: EditText
    private lateinit var boardAvail: TextView
    private lateinit var reply: TextView

    private val storeListener = {
        view?.let { v -> renderDevicePicker(); renderPending() }
        Unit
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View =
        i.inflate(R.layout.fragment_commands, c, false)

    override fun onViewCreated(v: View, s: Bundle?) {
        devSpin = v.findViewById(R.id.cmdDevice)
        fUas = v.findViewById(R.id.fUasId)
        fOp = v.findViewById(R.id.fOpId)
        fIdType = v.findViewById(R.id.fIdType)
        fUaType = v.findViewById(R.id.fUaType)
        fOpLoc = v.findViewById(R.id.fOpLocType)
        fOpLat = v.findViewById(R.id.fOpLat)
        fOpLon = v.findViewById(R.id.fOpLon)
        fRidInt = v.findViewById(R.id.fRidInt)
        fBleInt = v.findViewById(R.id.fBleInt)
        fBleAdv = v.findViewById(R.id.fBleAdv)
        fBoard = v.findViewById(R.id.fBoard)
        boardAvail = v.findViewById(R.id.boardAvail)
        reply = v.findViewById(R.id.cmdReply)

        fIdType.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item,
            listOf(getString(R.string.id_type_none), getString(R.string.id_type_serial), getString(R.string.id_type_caa),
                getString(R.string.id_type_utm), getString(R.string.id_type_session)))
        val uaNames = listOf(
            getString(R.string.ua_type_none), getString(R.string.ua_type_aeroplane), getString(R.string.ua_type_heli),
            getString(R.string.ua_type_gyro), getString(R.string.ua_type_vtol), getString(R.string.ua_type_ornithopter),
            getString(R.string.ua_type_glider), getString(R.string.ua_type_kite), getString(R.string.ua_type_freeballoon),
            getString(R.string.ua_type_captive), getString(R.string.ua_type_airship), getString(R.string.ua_type_parachute),
            getString(R.string.ua_type_rocket), getString(R.string.ua_type_tethered), getString(R.string.ua_type_obstacle),
            getString(R.string.ua_type_other))
        fUaType.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, uaNames)

        devSpin.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v2: View?, pos: Int, id: Long) = loadSettings()
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }

        v.findViewById<TextView>(R.id.cmdGet).setOnClickListener { send(getPayload()) }
        v.findViewById<TextView>(R.id.cmdSend).setOnClickListener {
            val errors = validate()
            if (errors.isNotEmpty()) { reply.text = errors.joinToString("\n"); return@setOnClickListener }
            send(setPayload())
        }
        v.findViewById<TextView>(R.id.cmdClear).setOnClickListener { send(JSONObject().put("cmd", "clear")) }
        v.findViewById<TextView>(R.id.cmdBoardQuery).setOnClickListener { send(JSONObject().put("cmd", "board")) }
        v.findViewById<TextView>(R.id.cmdBoardApply).setOnClickListener {
            val b = fBoard.text.toString().trim()
            if (b.isEmpty()) { boardAvail.text = getString(R.string.cmd_boardph); return@setOnClickListener }
            send(JSONObject().put("cmd", "board").put("board", b))
        }
        renderDevicePicker()
        loadSettings()
        renderPending()
    }

    override fun onResume() { super.onResume(); Store.addListener(storeListener); renderPending() }
    override fun onPause() { Store.removeListener(storeListener); super.onPause() }

    private fun currentId(): String? {
        val ids = Store.devices.keys.toList()
        return if (ids.isEmpty()) null else ids[devSpin.selectedItemPosition.coerceIn(0, ids.size - 1)]
    }

    private fun renderDevicePicker() {
        val ids = Store.devices.keys.toList()
        val sel = devSpin.selectedItemPosition
        devSpin.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, ids)
        if (sel in 0 until ids.size) devSpin.setSelection(sel)
    }

    private fun loadSettings() {
        val r = currentId()?.let { Store.devices[it] } ?: return
        val s = r.settings ?: return
        fUas.setText(s.optString("uas_id", ""))
        fOp.setText(s.optString("operator_id", ""))
        fIdType.setSelection(s.optInt("id_type", 1).coerceIn(0, 4))
        fUaType.setSelection(s.optInt("ua_type", 2).coerceIn(0, 15))
        fOpLoc.setSelection(s.optInt("operator_location_type", 0).coerceIn(0, 2))
        fOpLat.setText(if (s.isNull("operator_lat")) "" else s.optDouble("operator_lat").toString())
        fOpLon.setText(if (s.isNull("operator_lon")) "" else s.optDouble("operator_lon").toString())
        fRidInt.setText(if (s.isNull("rid_mqtt_interval_s")) "1" else s.optInt("rid_mqtt_interval_s", 1).toString())
        fBleInt.setText(if (s.isNull("ble_interval_ms")) "200" else s.optInt("ble_interval_ms", 200).toString())
        fBleAdv.setText(if (s.isNull("ble_adv_interval_ms")) "100" else s.optInt("ble_adv_interval_ms", 100).toString())
    }

    private fun validate(): List<String> {
        val errors = ArrayList<String>()
        listOf(fUas, fOp).forEach { e -> }
        if (fUas.text.toString().length > 20) errors.add(getString(R.string.err_uas))
        fun intOf(e: EditText): Int? = e.text.toString().trim().toIntOrNull()
        listOf(fRidInt, fBleInt, fBleAdv).forEach { e -> if (intOf(e) == null) errors.add(getString(R.string.err_int)) }
        val rid = intOf(fRidInt)
        if (rid != null && (rid < 1 || rid > 60)) errors.add(getString(R.string.err_rid))
        val ble = intOf(fBleInt)
        if (ble != null && (ble < 100 || ble > 2000)) errors.add(getString(R.string.err_ble))
        val adv = intOf(fBleAdv)
        if (adv != null && (adv < 100 || adv > 2000)) errors.add(getString(R.string.err_bleadv))
        return errors
    }

    private fun getPayload(): JSONObject = JSONObject().put("cmd", "get")

    private fun setPayload(): JSONObject {
        val s = JSONObject()
        s.put("uas_id", fUas.text.toString().trim())
        s.put("operator_id", fOp.text.toString().trim())
        s.put("id_type", fIdType.selectedItemPosition)
        s.put("ua_type", fUaType.selectedItemPosition)
        s.put("operator_location_type", fOpLoc.selectedItemPosition)
        val lat = fOpLat.text.toString().trim().toDoubleOrNull()
        val lon = fOpLon.text.toString().trim().toDoubleOrNull()
        if (lat != null) s.put("operator_lat", lat) else s.put("operator_lat", JSONObject.NULL)
        if (lon != null) s.put("operator_lon", lon) else s.put("operator_lon", JSONObject.NULL)
        s.put("rid_mqtt_interval_s", fRidInt.text.toString().trim().toIntOrNull() ?: 1)
        s.put("ble_interval_ms", fBleInt.text.toString().trim().toIntOrNull() ?: 200)
        s.put("ble_adv_interval_ms", fBleAdv.text.toString().trim().toIntOrNull() ?: 100)
        return JSONObject().put("cmd", "set").put("settings", s)
    }

    private fun send(obj: JSONObject) {
        val id = currentId()
        if (id == null) { reply.text = getString(R.string.dev_none); return }
        val sent = Store.sendCommand(id, obj)
        if (sent) Toast.makeText(requireContext(), getString(R.string.toast_cmdsent) + " " + id, Toast.LENGTH_SHORT).show()
        renderPending()
        // demo devices answer locally through the simulator
        if (!sent && Store.cfgBool("demo") && DemoFleet.ready()) DemoFleet.ackCommand(id, obj, requireContext())
    }

    private fun renderPending() {
        val id = currentId() ?: return
        val r = Store.devices[id] ?: return
        if (r.pendingCmd != null) {
            reply.text = getString(R.string.cmd_inflight)
            return
        }
        val ack = r.feeds["ack"] ?: return
        val d = ack.data
        val sb = StringBuilder()
        sb.append(ack.src).append(" · ").append(Fmt.agoShort(ack.ts)).append('\n')
        if (d.has("ok")) sb.append("ok: ").append(d.optBoolean("ok")).append('\n')
        val applied = d.optJSONArray("applied")
        if (applied != null) sb.append(getString(R.string.cmd_applied, jArr(applied))).append('\n')
        val errs = d.optJSONArray("errors")
        if (errs != null && errs.length() > 0) sb.append(getString(R.string.cmd_errors, jArr(errs))).append('\n')
        if (d.has("board")) sb.append("board: ").append(d.optString("board")).append('\n')
        if (d.has("available")) sb.append("available: ").append(jArr(d.optJSONArray("available"))).append('\n')
        if (d.optBoolean("restart")) sb.append("restart: true\n")
        d.optJSONObject("settings")?.let { sb.append(it.toString().take(400)) }
        reply.text = sb.toString().trim().ifEmpty { d.toString().take(400) }
    }

    private fun jArr(a: JSONArray?): String {
        if (a == null) return "—"
        val out = ArrayList<String>()
        for (i in 0 until a.length()) out.add(a.optString(i))
        return out.joinToString(", ")
    }
}
