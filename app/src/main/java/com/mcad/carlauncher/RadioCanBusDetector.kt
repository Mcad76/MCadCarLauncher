package com.mcad.carlauncher

import android.content.Context
import android.os.Build
import android.provider.Settings

/** Información del decodificador CANBUS que Android/firmware hacen visible. Nunca simula tramas. */
data class RadioCanBusInfo(
    val platform: String,
    val decoderPackage: String?,
    val decoderVersion: String?,
    val buildDisplay: String,
    val hardware: String,
    val selectedProfileId: Int?,
    val confidence: String,
    val details: List<String>
) {
    fun summary(): String = buildString {
        appendLine("PLATAFORMA: $platform")
        appendLine("DECODIFICADOR: ${decoderPackage ?: "No localizado por Android"}")
        if (decoderVersion != null) appendLine("VERSIÓN APP CAN: $decoderVersion")
        appendLine("FIRMWARE (Build.DISPLAY): $buildDisplay")
        appendLine("HARDWARE: $hardware")
        appendLine("ID CAN seleccionado en Android: ${selectedProfileId?.toString() ?: "no expuesto"}")
        appendLine("IDENTIFICACIÓN: $confidence")
        if (details.isNotEmpty()) append(details.joinToString("\n"))
    }
}

object RadioCanBusDetector {
    private val propertyKeys = listOf(
        "ro.build.display.id", "ro.build.version.incremental", "ro.product.device",
        "ro.product.board", "ro.hardware", "ro.boot.hardware", "ro.fyt.platform",
        "ro.vendor.fyt.platform", "persist.sys.canbus", "persist.vendor.canbus",
        "sys.fyt.canbus", "ro.product.firmware", "ro.build.description"
    )

    private val packageCandidates = listOf(
        "com.hiworld.canbus", "com.hiworld.car", "com.teyes.canbus",
        "com.xygala.canbus", "com.kyhero.car.myhost", "com.kyhero.car.myhost2"
    )

    fun detect(context: Context): RadioCanBusInfo {
        val props = linkedMapOf<String, String>()
        val sys = runCatching { Class.forName("android.os.SystemProperties") }.getOrNull()
        propertyKeys.forEach { key ->
            val value = runCatching { sys?.getMethod("get", String::class.java)?.invoke(null, key) as? String }.getOrNull()
            if (!value.isNullOrBlank()) props[key] = value
        }
        val installed = packageCandidates.mapNotNull { name ->
            runCatching { name to context.packageManager.getPackageInfo(name, 0).versionName }.getOrNull()
        }
        val pkg = installed.firstOrNull()?.first
        val version = installed.firstOrNull()?.second
        val selectedProfileId = runCatching { Settings.System.getInt(context.contentResolver, "Canset_User") }.getOrNull()
        val allText = (props.values + listOf(Build.HARDWARE, Build.BOARD, Build.DEVICE, Build.DISPLAY, Build.FINGERPRINT)).joinToString(" ").lowercase()
        val platform = when {
            "8227" in allText || "xyauto" in allText || "xygala" in allText || pkg?.contains("xygala") == true -> "XY-AUTO / 8227L (indicio de plataforma)"
            "fyt" in allText -> "FYT (indicio de plataforma)"
            installed.any { it.first.contains("hiworld", true) || it.first.contains("teyes", true) } -> "Host Hiworld/TEYES detectado por paquete instalado"
            else -> "Plataforma Android no identificada por propiedades públicas"
        }
        val details = props.map { (k, v) -> "$k: $v" }.toMutableList()
        if (selectedProfileId != null) details.add("Settings.System Canset_User: $selectedProfileId")
        val confidence = when {
            selectedProfileId != null -> "ID de perfil CAN leído desde Settings.System; hace falta la base de datos de esta versión para traducirlo a marca/modelo"
            pkg != null && (pkg.contains("hiworld", true) || pkg.contains("teyes", true)) -> "Host Hiworld/TEYES instalado; falta confirmar la API de mensajes de este firmware"
            pkg != null && ("8227" in allText || "xyauto" in allText || "xygala" in allText) -> "Alta para la familia de radio; protocolo CAN exacto no verificable desde Android"
            pkg != null -> "Aplicación/host CANBUS encontrado; fabricante/protocolo no confirmados"
            "8227" in allText || "xyauto" in allText || "xygala" in allText -> "Probable XY-AUTO; decodificador sin API pública confirmada"
            else -> "Sin identificación automática concluyente"
        }
        return RadioCanBusInfo(
            platform = platform,
            decoderPackage = pkg,
            decoderVersion = version,
            buildDisplay = Build.DISPLAY ?: "",
            hardware = "${Build.HARDWARE} · ${Build.BOARD}",
            selectedProfileId = selectedProfileId,
            confidence = confidence,
            details = details
        )
    }
}
