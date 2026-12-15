package com.mcad.carlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Escucha pasiva de acciones Hiworld/TEYES candidatas; los nombres se validan en cada firmware. */
class HiworldCanBusMonitor(private val onUpdate: (HiworldSnapshot) -> Unit) : BroadcastReceiver() {
    private var count = 0L
    private var last = "Esperando mensajes Hiworld"
    private var latest = linkedMapOf<String, String>()

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val extras = intent.extras ?: Bundle.EMPTY
        val values = linkedMapOf<String, String>()
        for (key in extras.keySet()) {
            val value = runCatching { extras.get(key) }.getOrNull() ?: continue
            values[key] = when (value) {
                is ByteArray -> value.take(48).joinToString(" ") { "%02X".format(it) }
                is IntArray -> value.joinToString(",")
                is BooleanArray -> value.joinToString(",")
                else -> value.toString().take(180)
            }
        }
        count++
        latest = values
        last = buildString {
            append(action)
            if (values.isNotEmpty()) append("\n" + values.entries.joinToString("\n") { "${it.key}: ${it.value}" })
            else append("\nBroadcast sin extras")
        }.take(1400)
        onUpdate(snapshot())
    }

    fun snapshot() = HiworldSnapshot(count, last, latest.toMap())

    companion object {
        val ACTIONS = listOf(
            "com.teyes.canbus.DATA", "com.hiworld.canbus.DATA", "com.hiworld.teyes.CAN_DATA",
            "ru.teyes.can.ACTION_CAN_DATA", "com.teyes.canbus.CAN_INFO", "com.hiworld.canbus.intent.action.CAN_INFO",
            "com.android.teyes.canbus.ACTION", "com.roadrover.canbus.ACTION_DATA", "com.syu.ms.action.CANBUS",
            "com.hiworld.can.CAN_INFO", "com.hiworld.canbus.CAN_DATA", "com.hiworld.intent.action.CANBUS_DATA"
        )
    }
}

data class HiworldSnapshot(val messages: Long, val lastMessage: String, val values: Map<String, String>) {
    fun summary(): String = buildString {
        append("Mensajes recibidos: $messages")
        val aliases = mapOf(
            "rpm" to listOf("rpm", "engine_rpm", "engineSpeed", "engine_speed"),
            "Velocidad" to listOf("speed", "vehicle_speed", "car_speed", "vehicleSpeed"),
            "Marcha" to listOf("gear", "gear_position", "transmission"),
            "Puertas" to listOf("door", "doors", "door_status"),
            "Marcha atrás" to listOf("reverse", "backcar", "reverse_status")
        )
        val normalized = aliases.mapNotNull { (label, keys) ->
            values.entries.firstOrNull { entry -> keys.any { it.equals(entry.key, true) } }?.let { "$label: ${it.value}" }
        }
        if (normalized.isNotEmpty()) append("\nSeñales identificadas por nombre de campo:\n" + normalized.joinToString("\n"))
        append("\nÚltimo mensaje:\n$lastMessage")
    }
}
