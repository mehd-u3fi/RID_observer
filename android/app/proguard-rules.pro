# Paho MQTT (java client uses reflection-free public API; keep it intact)
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**

# ZXing
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# osmdroid
-dontwarn org.osmdroid.**

# Models serialized to JSON by hand
-keep class com.ridobserver.app.model.** { *; }
