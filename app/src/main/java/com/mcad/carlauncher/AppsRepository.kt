package com.mcad.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class AppEntry(val pkg: String, val activity: String, val label: String)

/** Catálogo de apps instaladas y apps favoritas del escritorio (persistidas como JSON). */
object AppsRepository {
    private const val KEY = "apps_favorites_json"
    private const val PREFS = "mcad_launcher"

    private val preferred = listOf(
        "com.google.android.apps.maps",
        "com.waze",
        "com.spotify.music",
        "com.google.android.youtube",
        "com.android.chrome",
        "com.android.vending"
    )

    fun installed(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved: List<ResolveInfo> = try { pm.queryIntentActivities(intent, 0) } catch (_: Exception) { emptyList() }
        val seen = mutableSetOf<String>()
        return resolved.mapNotNull { ri ->
            val ai = ri.activityInfo ?: return@mapNotNull null
            val key = "${ai.packageName}/${ai.name}"
            if (!seen.add(key)) return@mapNotNull null
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(ai.packageName)
            AppEntry(ai.packageName, ai.name, label)
        }.sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    fun availableApps(context: Context): List<AppEntry> =
        installed(context).filter { it.pkg != context.packageName }

    fun favorites(context: Context): List<AppEntry> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null) ?: return defaultFavorites(context)
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val pkg = o.optString("pkg"); val activity = o.optString("activity"); val label = o.optString("label")
                if (pkg.isBlank() || activity.isBlank()) null else AppEntry(pkg, activity, label.ifBlank { pkg })
            }
        } catch (_: Exception) { emptyList() }
    }

    fun saveFavorites(context: Context, apps: List<AppEntry>) {
        val array = JSONArray()
        apps.take(8).forEach { a ->
            array.put(JSONObject().apply { put("pkg", a.pkg); put("activity", a.activity); put("label", a.label) })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }

    private fun defaultFavorites(context: Context): List<AppEntry> {
        val apps = availableApps(context)
        return preferred.mapNotNull { pkg -> apps.firstOrNull { it.pkg == pkg } }.take(6)
    }

    fun launch(context: Context, entry: AppEntry): Boolean {
        val explicit = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(entry.pkg, entry.activity)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val ok = runCatching { context.startActivity(explicit); true }.getOrDefault(false)
        if (ok) return true
        return runCatching {
            val fallback = context.packageManager.getLaunchIntentForPackage(entry.pkg)
            if (fallback != null) {
                context.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
            } else false
        }.getOrDefault(false)
    }

    fun icon(context: Context, entry: AppEntry): android.graphics.drawable.Drawable? {
        val pm = context.packageManager
        return runCatching {
            pm.getActivityIcon(ComponentName(entry.pkg, entry.activity))
        }.getOrElse {
            runCatching {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(entry.pkg, entry.activity)
                pm.resolveActivity(intent, 0)?.loadIcon(pm)
            }.getOrNull()
        }
    }
}
