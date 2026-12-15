package com.mcad.carlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Escucha los avisos que algunas versiones XY-AUTO emiten para estado y tramas CAN. */
class RadioCanBusMonitor(private val onUpdate: (RadioCanBusSnapshot) -> Unit) : BroadcastReceiver() {
    private var connected: Boolean? = null
    private var rxFrames = 0L
    private var txFrames = 0L
    private var lastFrame = "Sin tramas recibidas"

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            ACTION_CONNECTION -> {
                connected = intent.getBooleanExtra(EXTRA_CONNECTION, false)
                onUpdate(snapshot())
            }
            ACTION_RX -> {
                val bytes = intent.getByteArrayExtra(EXTRA_RX)
                if (bytes != null) { rxFrames++; lastFrame = "RX ${bytes.toHex()}"; onUpdate(snapshot()) }
            }
            ACTION_TX -> {
                val bytes = intent.getByteArrayExtra(EXTRA_TX)
                if (bytes != null) { txFrames++; lastFrame = "TX ${bytes.toHex()}"; onUpdate(snapshot()) }
            }
            ACTION_SECONDARY -> {
                val bytes = intent.getByteArrayExtra(EXTRA_SECONDARY)
                if (bytes != null) { rxFrames++; lastFrame = "CAN auxiliar ${bytes.toHex()}"; onUpdate(snapshot()) }
            }
        }
    }

    fun snapshot() = RadioCanBusSnapshot(connected, rxFrames, txFrames, lastFrame)

    private fun ByteArray.toHex(): String = take(32).joinToString(" ") { "%02X".format(it) } + if (size > 32) " …" else ""

    companion object {
        const val ACTION_CONNECTION = "xy.auto.canbus.connectionsta"
        const val ACTION_RX = "xy.auto.canbus.rxpduses"
        const val ACTION_TX = "xy.auto.canbus.txpduses"
        const val ACTION_SECONDARY = "canbus.intent.action.msg.tx2.rx2"
        const val EXTRA_CONNECTION = "connectionsta"
        const val EXTRA_RX = "rxpduses"
        const val EXTRA_TX = "txpduses"
        const val EXTRA_SECONDARY = "canbus_data2"
    }
}

data class RadioCanBusSnapshot(
    val connected: Boolean?,
    val rxFrames: Long,
    val txFrames: Long,
    val lastFrame: String
) {
    fun describe(): String = buildString {
        appendLine("Enlace del decodificador: ${when (connected) { true -> "conectado"; false -> "sin conexión"; null -> "sin estado recibido" }}")
        appendLine("Tramas observadas por broadcast: RX $rxFrames · TX $txFrames")
        append("Último dato: $lastFrame")
    }
}
