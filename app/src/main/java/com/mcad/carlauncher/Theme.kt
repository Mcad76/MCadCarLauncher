package com.mcad.carlauncher

import android.content.SharedPreferences
import android.graphics.Color

data class LauncherTheme(
    val id: String,
    val name: String,
    val tagline: String,
    val kicker: String,
    val heading: String,
    val bg: Int,
    val panel: Int,
    val panelAlpha: Int,
    val accent: Int,
    val accentSoft: Int,
    val onAccent: Int,
    val text: Int,
    val muted: Int,
    val cornerDp: Int,
    val strokeDp: Int
)

object LauncherThemes {
    const val PREFS = "mcad_launcher"
    val DEFAULT_ACCENT: Int = Color.rgb(46, 196, 182)

    fun isLight(color: Int): Boolean =
        (Color.red(color) * 0.299f + Color.green(color) * 0.587f + Color.blue(color) * 0.114f) > 165f

    fun all(customAccent: Int = DEFAULT_ACCENT): List<LauncherTheme> = listOf(
        LauncherTheme(
            id = "simpsons", name = "Simpsons", tagline = "Cartoon amarillo · ilustración original",
            kicker = "COMIC DRIVE", heading = "¡Hola, conductor!",
            bg = Color.rgb(43, 35, 13), panel = Color.rgb(62, 49, 16), panelAlpha = 238,
            accent = Color.rgb(255, 207, 48), accentSoft = Color.rgb(255, 230, 109), onAccent = Color.rgb(43, 32, 6),
            text = Color.WHITE, muted = Color.rgb(241, 223, 166), cornerDp = 10, strokeDp = 2
        ),
        LauncherTheme(
            id = "mountain", name = "Montaña", tagline = "Amanecer alpino · aire libre",
            kicker = "ALPINE DRIVE", heading = "Buen viaje",
            bg = Color.rgb(9, 25, 40), panel = Color.rgb(13, 38, 56), panelAlpha = 230,
            accent = Color.rgb(95, 208, 192), accentSoft = Color.rgb(159, 231, 220), onAccent = Color.rgb(5, 35, 31),
            text = Color.WHITE, muted = Color.rgb(184, 212, 227), cornerDp = 16, strokeDp = 1
        ),
        LauncherTheme(
            id = "city", name = "Ciudad", tagline = "Noche urbana · neón",
            kicker = "NIGHT CITY", heading = "Ruta urbana",
            bg = Color.rgb(8, 11, 28), panel = Color.rgb(17, 22, 46), panelAlpha = 232,
            accent = Color.rgb(56, 217, 255), accentSoft = Color.rgb(255, 120, 186), onAccent = Color.rgb(4, 32, 43),
            text = Color.WHITE, muted = Color.rgb(169, 180, 214), cornerDp = 12, strokeDp = 1
        ),
        LauncherTheme(
            id = "parts", name = "Piezas de coche", tagline = "Taller · acero y aceite",
            kicker = "ENGINE LAB", heading = "Taller de a bordo",
            bg = Color.rgb(18, 20, 23), panel = Color.rgb(34, 38, 42), panelAlpha = 236,
            accent = Color.rgb(255, 138, 42), accentSoft = Color.rgb(255, 176, 103), onAccent = Color.rgb(42, 20, 2),
            text = Color.rgb(245, 245, 245), muted = Color.rgb(184, 190, 196), cornerDp = 8, strokeDp = 1
        ),
        LauncherTheme(
            id = "femine", name = "Femenino", tagline = "Rosa suave · flores y corazones",
            kicker = "SOFT DRIVE", heading = "Conduce a tu manera",
            bg = Color.rgb(51, 23, 47), panel = Color.rgb(76, 38, 71), panelAlpha = 232,
            accent = Color.rgb(255, 125, 184), accentSoft = Color.rgb(255, 194, 220), onAccent = Color.rgb(58, 10, 36),
            text = Color.WHITE, muted = Color.rgb(242, 207, 226), cornerDp = 24, strokeDp = 1
        ),
        LauncherTheme(
            id = "custom", name = "Personalizable", tagline = "Tu foto · tus colores",
            kicker = "MY DRIVE", heading = "Tu espacio personal",
            bg = Color.rgb(15, 34, 38), panel = Color.rgb(20, 52, 58), panelAlpha = 230,
            accent = customAccent, accentSoft = Color.rgb(127, 227, 216), onAccent = Color.rgb(5, 32, 30),
            text = Color.WHITE, muted = Color.rgb(169, 214, 210), cornerDp = 18, strokeDp = 1
        )
    )

    fun colorOptions(): LinkedHashMap<String, Int> = linkedMapOf(
        "Turquesa" to Color.rgb(46, 196, 182),
        "Azul" to Color.rgb(70, 160, 240),
        "Violeta" to Color.rgb(164, 125, 245),
        "Ámbar" to Color.rgb(244, 183, 60),
        "Rosa" to Color.rgb(238, 128, 184),
        "Rojo" to Color.rgb(230, 65, 75),
        "Verde" to Color.rgb(90, 200, 110),
        "Blanco" to Color.rgb(235, 240, 240)
    )

    fun themeFor(prefs: SharedPreferences, index: Int): LauncherTheme {
        val customAccent = prefs.getInt("custom_accent", DEFAULT_ACCENT)
        val list = all(customAccent)
        val base = list[index.coerceIn(0, list.lastIndex)]
        if (base.id != "custom") return base
        val onAccent = if (isLight(customAccent)) Color.rgb(8, 30, 30) else Color.WHITE
        return base.copy(onAccent = onAccent)
    }
}
