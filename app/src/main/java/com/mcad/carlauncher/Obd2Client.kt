package com.mcad.carlauncher

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread

/** Lectura estructurada de PIDs OBD-II estándar (no inventa valores: si no hay respuesta deja el campo a null). */
data class ObdReading(
    val rpm: Int? = null,
    val coolantC: Int? = null,
    val speedKmh: Int? = null,
    val fuelPercent: Int? = null,
    val volts: Double? = null,
    val rawText: String = ""
)

/** Cliente ELM327 por Bluetooth clásico (SPP). */
class Obd2Client(
    private val profile: CanBusProfile,
    private val onStatus: (String) -> Unit,
    private val onData: (ObdReading) -> Unit
) {
    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    @Volatile private var running = false
    @Volatile var connected = false
        private set
    @Volatile private var socket: BluetoothSocket? = null

    fun connect(device: BluetoothDevice) {
        disconnect()
        running = true
        thread(name = "MCadCarLauncher-OBD2") {
            try {
                val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
                socket = s
                s.connect()
                connected = true
                onStatus("OBD2 conectado: ${device.name ?: device.address}")
                listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH${if (profile.txHeader.isBlank()) 0 else 1}", profileProtocolCommand()).forEach { command(it) }
                if (profile.txHeader.isNotBlank()) command("ATSH${profile.txHeader.trim().replace(" ", "").uppercase()}")
                if (profile.rxFilter.isNotBlank()) command("ATCRA${profile.rxFilter.trim().replace(" ", "").uppercase()}")
                while (running && s.isConnected) {
                    val rpm = pid("010C", "410C")?.let { bytes ->
                        if (bytes.size >= 2) ((bytes[0] * 256 + bytes[1]) / 4) else null
                    }
                    val coolant = pid("0105", "4105")?.firstOrNull()?.let { it - 40 }
                    val speed = pid("010D", "410D")?.firstOrNull()
                    val fuel = pid("012F", "412F")?.firstOrNull()?.let { (it * 100 / 255) }
                    val volts = Regex("([0-9]{1,2}(?:\\.[0-9]+)?)\\s*V").find(command("ATRV").uppercase())?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    val reading = ObdReading(
                        rpm = rpm, coolantC = coolant, speedKmh = speed, fuelPercent = fuel, volts = volts,
                        rawText = listOf(
                            "RPM: ${rpm ?: "sin respuesta"}",
                            "Refrigerante: ${coolant?.let { "$it °C" } ?: "sin respuesta"}",
                            "Velocidad OBD: ${speed?.let { "$it km/h" } ?: "sin respuesta"}",
                            "Combustible: ${fuel?.let { "$it %" } ?: "sin respuesta"}",
                            "Tensión: ${volts?.let { "%.1f V".format(it) } ?: "sin respuesta"}"
                        ).joinToString("\n")
                    )
                    onData(reading)
                    Thread.sleep(1500)
                }
            } catch (e: Exception) {
                if (running) onStatus("Error OBD2: ${e.localizedMessage ?: "conexión fallida"}")
            } finally {
                val wasConnected = connected
                connected = false
                running = false
                try { socket?.close() } catch (_: Exception) {}
                socket = null
                if (wasConnected) onStatus("OBD2 desconectado")
            }
        }
    }

    private fun profileProtocolCommand(): String = "ATSP${profile.protocolCode}"

    /** Devuelve los bytes del payload que siguen al marcador de respuesta (p. ej. 410C ...). */
    private fun pid(command: String, marker: String): List<Int>? {
        val response = command(command).uppercase().replace(Regex("\\s"), "")
        val index = response.indexOf(marker)
        if (index < 0) return null
        val payload = response.substring(index + marker.length).take(4)
        if (payload.length < 2) return null
        return try {
            payload.chunked(2).map { it.toInt(16) }
        } catch (_: Exception) { null }
    }

    @Synchronized
    private fun command(value: String): String {
        val s = socket ?: return ""
        return try {
            s.outputStream.write((value + "\r").toByteArray(Charsets.US_ASCII))
            s.outputStream.flush()
            val out = StringBuilder()
            val input = s.inputStream
            val deadline = System.currentTimeMillis() + 1800L
            // BluetoothSocket no ofrece soTimeout: consultamos available() para no bloquear.
            while (System.currentTimeMillis() < deadline) {
                val available = try { input.available() } catch (_: IOException) { break }
                if (available > 0) {
                    for (i in 0 until available) {
                        val b = try { input.read() } catch (_: IOException) { -1 }
                        if (b < 0) break
                        if (b.toChar() == '>') return out.toString()
                        out.append(b.toChar())
                    }
                } else {
                    try { Thread.sleep(20) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
            }
            out.toString()
        } catch (_: Exception) { "" }
    }

    fun disconnect() {
        running = false
        connected = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }
}
