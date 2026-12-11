package com.ridobserver.app.ble

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ridobserver.app.R
import com.ridobserver.app.data.BleJoin
import com.ridobserver.app.data.Store
import com.ridobserver.app.model.Beacon

/**
 * BLE LE scan for Remote ID — the Kotlin twin of the PWA `BLE` module.
 * Filters on service data UUID 0xFFFA (the RID beacon) and decodes
 * ASTM messages + the vendor sensor frame (company 0xFFFF).
 */
object RidScanEngine {
    private var scanning = false

    fun hasBlePermissions(ctx: Context): Boolean {
        val scan = ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        val conn = ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val loc = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 31) scan && conn else loc
    }

    fun blePermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION)
    else
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun start(ctx: Context) {
        if (scanning) return
        if (!hasBlePermissions(ctx)) {
            Toast.makeText(ctx, ctx.getString(R.string.toast_ble_needs_perm), Toast.LENGTH_LONG).show()
            return
        }
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bm.adapter
        if (adapter == null || !adapter.isEnabled) {
            Toast.makeText(ctx, ctx.getString(R.string.toast_ble_off), Toast.LENGTH_LONG).show()
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: return
        val filter = android.bluetooth.le.ScanFilter.Builder()
            .setServiceData(ParcelUuid(RidParser.UUID0FFFA), ByteArray(0), ByteArray(0))
            .build()
        val settings = android.bluetooth.le.ScanSettings.Builder()
            .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(listOf(filter), settings, callback)
            scanning = true
            Store.bleScanning = true
            Toast.makeText(ctx, ctx.getString(R.string.toast_scan_on), Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(ctx, ctx.getString(R.string.toast_ble_needs_perm), Toast.LENGTH_LONG).show()
        }
        Store.notifyChange()
    }

    fun stop(ctx: Context) {
        if (!scanning) { Store.bleScanning = false; Store.notifyChange(); return }
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        try { bm.adapter?.bluetoothLeScanner?.stopScan(callback) } catch (_: Exception) {}
        scanning = false
        Store.bleScanning = false
        Toast.makeText(ctx, ctx.getString(R.string.toast_scan_off), Toast.LENGTH_SHORT).show()
        Store.notifyChange()
    }

    fun isScanning(): Boolean = scanning

    private val callback = object : android.bluetooth.le.ScanCallback() {
        override fun onScanResult(callbackType: Int, result: android.bluetooth.le.ScanResult) {
            val bid = result.device?.address ?: return
            val b = Store.beacons.getOrPut(bid) { Beacon(bid) }
            b.last = System.currentTimeMillis()
            b.rssi = result.rssi
            try { result.device.name?.let { b.name = it } } catch (_: SecurityException) {}

            // service data 0xFFFA: [0x0D][counter][25-byte ASTM message]
            val sd = result.scanRecord?.serviceData
            val bytes = sd?.get(ParcelUuid(RidParser.UUID0FFFA))
            if (bytes != null && bytes.isNotEmpty() && u(bytes[0]) == 0x0D && bytes.size >= 26) {
                val counter = if (bytes.size >= 27) u(bytes[1]) else null
                val msg = if (bytes.size >= 27) bytes.copyOfRange(2, 27) else bytes.copyOfRange(1, 26)
                val type = (u(msg[0]) shr 4)
                if (type <= 6 || type == 15) {
                    if (counter != null && b.counters[type] != null) {
                        val d = (counter - b.counters[type]!! + 256) % 256
                        if (d > 1) b.lost += d - 1
                    }
                    if (counter != null) b.counters[type] = counter
                    val dec = RidParser.parse25(msg)
                    b.msgs[type] = Triple(dec, System.currentTimeMillis(), counter)
                    if (type == 0 && dec.has("uas_id") && !dec.isNull("uas_id") && b.uasId == null) {
                        b.uasId = dec.optString("uas_id")
                        BleJoin.joinExisting(b)
                    }
                    if (type == 1) {
                        val mqttId = b.mqttId
                        if (mqttId != null && !dec.isNull("lat") && !dec.isNull("lon")) {
                            Store.devices[mqttId]?.let { r ->
                                Store.pushTrack(r, dec.optDouble("lat"), dec.optDouble("lon"), "hae",
                                    if (dec.isNull("dirDeg")) null else dec.optDouble("dirDeg"), "ble")
                            }
                        }
                    }
                }
            }

            // vendor sensor frame
            val md = result.scanRecord?.manufacturerSpecificData
            val vend = md?.get(RidParser.VENDOR_COMPANY_ID)
            if (vend != null && vend.isNotEmpty()) {
                b.vendor = RidParser.parseVendor(vend) to System.currentTimeMillis()
            }
            Store.notifyChange()
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            Store.bleScanning = false
            Store.notifyChange()
        }
    }

    private fun u(b: Byte): Int = b.toInt() and 0xFF
}
