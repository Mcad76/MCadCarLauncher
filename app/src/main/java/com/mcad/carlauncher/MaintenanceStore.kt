package com.mcad.carlauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persistencia local de revisiones. No inventa intervalos ni kilometrajes del fabricante. */
data class MaintenanceItem(
    val id: String,
    val name: String,
    val lastDate: String = "",
    val lastKm: Long? = null,
    val dueDate: String? = null,
    val dueKm: Long? = null
)

object MaintenanceStore {
    private const val PREFS = "mcad_maintenance"
    private const val KEY = "records_v1"

    fun load(context: Context): List<MaintenanceItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                MaintenanceItem(
                    id = o.optString("id"), name = o.optString("name"),
                    lastDate = o.optString("lastDate"),
                    lastKm = if (o.isNull("lastKm")) null else o.optLong("lastKm"),
                    dueDate = if (o.isNull("dueDate")) null else o.optString("dueDate"),
                    dueKm = if (o.isNull("dueKm")) null else o.optLong("dueKm")
                )
            }
        } catch (_: Exception) { emptyList() }
    }

    fun save(context: Context, items: List<MaintenanceItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id); put("name", item.name); put("lastDate", item.lastDate)
                put("lastKm", item.lastKm ?: JSONObject.NULL)
                put("dueDate", item.dueDate ?: JSONObject.NULL)
                put("dueKm", item.dueKm ?: JSONObject.NULL)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, array.toString()).apply()
    }
}
