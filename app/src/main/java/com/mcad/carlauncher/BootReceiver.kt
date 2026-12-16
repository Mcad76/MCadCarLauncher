package com.mcad.carlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Vuelve a mostrar la burbuja flotante al reiniciar el equipo, si el usuario la tiene activada. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences(LauncherThemes.PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("floating_bubble_enabled", true)) return
        if (!Settings.canDrawOverlays(context)) return
        FloatingBubbleService.start(context)
    }
}
