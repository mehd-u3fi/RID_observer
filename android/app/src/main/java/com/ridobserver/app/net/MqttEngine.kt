package com.ridobserver.app.net

import android.os.Handler
import android.os.Looper
import com.ridobserver.app.data.Store
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject

/**
 * MQTT over TCP/TLS/WebSocket with our own exponential backoff — the Kotlin
 * twin of the PWA `Mqtt` module (Paho Android service lib is unreliable on
 * modern SDKs, so the raw java client is driven directly).
 */
object MqttEngine : Store.Publisher {
    private var client: MqttAsyncClient? = null
    private var wanted = false
    private var backoff = 1000L
    private val main = Handler(Looper.getMainLooper())
    private var timer: Runnable? = null
    private val SUBS = listOf(
        "rid/+/broadcast", "telemetry/+/sensors", "telemetry/+/status",
        "rid/+/ack", "tracker/+/position"
    )

    private fun url(): String {
        var u = Store.cfgStr("mqttUrl").trim()
        if (Store.cfgBool("tls")) {
            u = u.replaceFirst(Regex("^ws://", RegexOption.IGNORE_CASE), "wss://")
            u = u.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        }
        return u
    }

    fun setState(v: String, err: String? = null) {
        Store.mqttState = v
        Store.mqttErr = err
        Store.notifyChange()
    }

    fun connect() {
        val u = url()
        if (!Regex("^wss?://|^ssl://|^tcp://", RegexOption.IGNORE_CASE).containsMatchIn(u)) {
            setState("off", "Broker URL must start with wss:// or ssl://")
            return
        }
        disconnect(silent = true)
        wanted = true
        setState("busy")
        try {
            val c = MqttAsyncClient(u, "rid-" + java.util.UUID.randomUUID().toString().take(8), MemoryPersistence())
            val o = MqttConnectOptions().apply {
                isCleanSession = true
                keepAliveInterval = 30
                connectionTimeout = 8
                isAutomaticReconnect = false
                val user = Store.cfgStr("mqttUser")
                val pass = Store.cfgStr("mqttPass")
                if (user.isNotEmpty()) userName = user
                if (pass.isNotEmpty()) password = pass.toCharArray()
            }
            c.setCallback(object : MqttCallbackExtended {
                override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                    backoff = 1000
                    SUBS.forEach { tp -> c.subscribe(tp, 1) }
                    setState("on")
                }
                override fun connectionLost(cause: Throwable?) {
                    setState(if (wanted) "busy" else "off", cause?.message)
                    if (wanted) scheduleReconnect()
                }
                override fun messageArrived(topic: String, message: MqttMessage) {
                    Store.onMessage(topic, String(message.payload), "mqtt")
                }
                override fun deliveryComplete(token: IMqttDeliveryToken?) {}
            })
            client = c
            c.connect(o)
        } catch (e: Exception) {
            setState("off", e.message ?: e.javaClass.simpleName)
            if (wanted) scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        timer?.let { main.removeCallbacks(it) }
        val r = Runnable {
            if (wanted) { backoff = (backoff * 2).coerceAtMost(30000); connect() }
        }
        timer = r
        main.postDelayed(r, backoff)
    }

    fun disconnect(silent: Boolean = false) {
        wanted = false
        timer?.let { main.removeCallbacks(it) }
        try { client?.disconnectForcibly(500) } catch (_: Exception) {}
        try { client?.close() } catch (_: Exception) {}
        client = null
        setState("off")
    }

    fun connected(): Boolean = client?.isConnected ?: false

    /** Flush pending history series before the service is torn down. */
    fun flush() { Store.flushSave() }

    override fun publish(topic: String, payload: JSONObject): Boolean {
        val c = client
        if (c != null && c.isConnected) {
            try {
                c.publish(topic, MqttMessage(payload.toString().toByteArray()).apply { qos = 1 })
                return true
            } catch (_: Exception) {}
        }
        setState(if (Store.mqttState == "on") "on" else Store.mqttState, "Publish failed — not connected.")
        return false
    }
}
