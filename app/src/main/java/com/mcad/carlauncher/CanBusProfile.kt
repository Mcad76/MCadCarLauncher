package com.mcad.carlauncher

import android.content.Context

/** Configuración editable del acceso OBD-II a través de adaptadores ELM327 compatibles. */
data class CanBusProfile(
    val name: String = "Mi vehículo",
    val make: String = "SEAT",
    val model: String = "Altea XL",
    val year: String = "2008",
    val engine: String = "",
    val protocolCode: String = "0",
    val txHeader: String = "",
    val rxFilter: String = ""
)

data class CanBusProtocol(val code: String, val label: String, val detail: String) {
    fun elmCommand(): String = "ATSP$code"
}

object CanBusProfiles {
    const val PREFS = "mcad_canbus"
    val protocols = listOf(
        CanBusProtocol("0", "Automático", "El ELM327 detecta el protocolo"),
        CanBusProtocol("1", "SAE J1850 PWM", "41,6 kbit/s · Ford y otros"),
        CanBusProtocol("2", "SAE J1850 VPW", "10,4 kbit/s · GM y otros"),
        CanBusProtocol("3", "ISO 9141-2", "K-line · 10,4 kbit/s"),
        CanBusProtocol("4", "ISO 14230-4 KWP · 5 baud", "K-line · inicialización lenta"),
        CanBusProtocol("5", "ISO 14230-4 KWP · Fast Init", "K-line · inicialización rápida"),
        CanBusProtocol("6", "ISO 15765-4 CAN · 11 bit / 500 kbit/s", "CAN estándar"),
        CanBusProtocol("7", "ISO 15765-4 CAN · 29 bit / 500 kbit/s", "CAN extendido"),
        CanBusProtocol("8", "ISO 15765-4 CAN · 11 bit / 250 kbit/s", "CAN estándar"),
        CanBusProtocol("9", "ISO 15765-4 CAN · 29 bit / 250 kbit/s", "CAN extendido"),
        CanBusProtocol("A", "SAE J1939 CAN · 29 bit / 250 kbit/s", "Vehículos pesados; depende del adaptador")
    )

    private const val PROFILES_KEY = "profiles_json"
    private const val ACTIVE_KEY = "active_profile"

    fun all(context: Context): List<CanBusProfile> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(PROFILES_KEY, null) ?: return listOf(CanBusProfile())
        return try {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                CanBusProfile(
                    name = o.optString("name", "Perfil personalizado"),
                    make = o.optString("make", "Otras marcas"),
                    model = o.optString("model"), year = o.optString("year"),
                    engine = o.optString("engine"), protocolCode = o.optString("protocol", "0"),
                    txHeader = o.optString("header"), rxFilter = o.optString("filter")
                )
            }.ifEmpty { listOf(CanBusProfile()) }
        } catch (_: Exception) { listOf(CanBusProfile()) }
    }

    fun load(context: Context): CanBusProfile {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val active = prefs.getString(ACTIVE_KEY, "Mi vehículo")
        return all(context).firstOrNull { it.name == active } ?: all(context).first()
    }

    fun save(context: Context, profile: CanBusProfile) {
        val profiles = all(context).filterNot { it.name.equals(profile.name, ignoreCase = true) }.toMutableList()
        profiles.add(profile)
        val array = org.json.JSONArray()
        profiles.forEach { p ->
            array.put(org.json.JSONObject().apply {
                put("name", p.name); put("make", p.make); put("model", p.model)
                put("year", p.year); put("engine", p.engine); put("protocol", p.protocolCode)
                put("header", p.txHeader); put("filter", p.rxFilter)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PROFILES_KEY, array.toString()).putString(ACTIVE_KEY, profile.name).apply()
    }

    fun activate(context: Context, profile: CanBusProfile) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(ACTIVE_KEY, profile.name).apply()
    }

    fun toJson(profile: CanBusProfile): String = org.json.JSONObject().apply {
        put("name", profile.name); put("make", profile.make); put("model", profile.model)
        put("year", profile.year); put("engine", profile.engine); put("protocol", profile.protocolCode)
        put("header", profile.txHeader); put("filter", profile.rxFilter)
        put("format", FORMAT)
    }.toString(2)

    private const val FORMAT = "MCadCarLauncher-CANBUS-1"
    private const val LEGACY_FORMAT = "CarLauncherPro-CANBUS-1"

    fun fromJson(raw: String): CanBusProfile {
        val o = org.json.JSONObject(raw)
        val format = o.optString("format")
        require(format == FORMAT || format == LEGACY_FORMAT) { "Formato de perfil no reconocido" }
        val code = o.optString("protocol", "0").uppercase()
        require(protocols.any { it.code == code }) { "Protocolo no compatible" }
        val header = o.optString("header").replace(" ", "").uppercase()
        val filter = o.optString("filter").replace(" ", "").uppercase()
        require(validHeaderFilter(code, header, filter)) { "Cabecera/filtro no válidos para el protocolo seleccionado" }
        return CanBusProfile(
            name = o.optString("name", "Perfil importado"), make = o.optString("make", "Otras marcas"),
            model = o.optString("model"), year = o.optString("year"), engine = o.optString("engine"),
            protocolCode = code, txHeader = header, rxFilter = filter
        )
    }

    fun validHeaderFilter(protocolCode: String, header: String, filter: String): Boolean {
        val canProtocol = protocolCode in listOf("6", "7", "8", "9", "A")
        if (!canProtocol) return header.isBlank() && filter.isBlank()
        val extended = protocolCode in listOf("7", "9", "A")
        val headerLength = if (extended) 8 else 3
        val filterLength = if (extended) 6 else 2
        return (header.isBlank() || validateHex(header, headerLength..headerLength)) &&
            (filter.isBlank() || validateHex(filter, filterLength..filterLength))
    }

    fun validateHex(value: String, lengths: IntRange): Boolean {
        if (value.isBlank()) return true
        val v = value.trim().replace(" ", "")
        return v.length in lengths && v.all { it in "0123456789ABCDEFabcdef" }
    }
}
