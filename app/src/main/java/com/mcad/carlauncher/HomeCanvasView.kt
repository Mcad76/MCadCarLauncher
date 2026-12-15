package com.mcad.carlauncher

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.*

/**
 * Escritorio libre del launcher: fondo artístico del tema + widgets internos colocados con
 * coordenadas normalizadas (0..1) y tamaño libre. Se puede cambiar de escritorio deslizando,
 * mantener pulsado un widget para opciones y entrar en modo edición para arrastrar y pellizcar.
 */
class HomeCanvasView(private val host: MainActivity) : FrameLayout(host) {

    data class WidgetLayout(val id: String, var x: Float, var y: Float, var w: Float, var h: Float)
    data class WidgetSpec(val id: String, val label: String, val description: String, val minW: Float, val minH: Float, val defW: Float, val defH: Float)
    private data class Binding(val view: View, val update: () -> Unit)

    companion object {
        val WIDGETS = listOf(
            WidgetSpec("speedometer", "Velocímetro", "Aguja, velocidad GPS/OBD2 y satélites", 0.13f, 0.34f, 0.235f, 0.60f),
            WidgetSpec("clock", "Reloj y fecha", "Hora, día de la semana y fecha", 0.10f, 0.14f, 0.22f, 0.30f),
            WidgetSpec("media", "Música", "Título, artista y controles de reproducción", 0.18f, 0.15f, 0.34f, 0.30f),
            WidgetSpec("weather", "Tiempo", "Temperatura, cielo, viento y humedad", 0.11f, 0.16f, 0.20f, 0.30f),
            WidgetSpec("nav", "Navegación", "Brújula, rumbo, coordenadas, Maps y Waze", 0.14f, 0.16f, 0.25f, 0.30f),
            WidgetSpec("apps", "Apps favoritas", "Lanzador de hasta 8 aplicaciones", 0.13f, 0.16f, 0.24f, 0.30f),
            WidgetSpec("vehicle", "Vehículo OBD2", "RPM, refrigerante, combustible y batería", 0.15f, 0.18f, 0.26f, 0.30f),
            WidgetSpec("satellites", "Satélites GPS", "Satélites en uso/visibles, fix y precisión", 0.11f, 0.14f, 0.16f, 0.30f),
            WidgetSpec("compass", "Brújula", "Rumbo del vehículo según GPS", 0.10f, 0.18f, 0.16f, 0.30f),
            WidgetSpec("battery", "Batería", "Nivel de batería del equipo", 0.09f, 0.12f, 0.13f, 0.30f),
            WidgetSpec("shortcuts", "Accesos rápidos", "Navegar, música, voz, apps, coche, ajustes", 0.16f, 0.16f, 0.30f, 0.30f),
            WidgetSpec("voice", "Asistente de voz", "Botón grande para hablar", 0.10f, 0.14f, 0.16f, 0.30f),
            WidgetSpec("maintenance", "Mantenimiento", "Próxima revisión y kilometraje", 0.11f, 0.14f, 0.20f, 0.28f)
        )

        fun widgetSpec(id: String): WidgetSpec = WIDGETS.firstOrNull { it.id == id } ?: WIDGETS.first()
        fun layoutKey(desktop: Int): String = "canvas_layout_v1_$desktop"

        fun defaultLayout(desktop: Int): MutableList<WidgetLayout> = when (desktop) {
            1 -> mutableListOf(
                WidgetLayout("media", 0.015f, 0.03f, 0.42f, 0.94f),
                WidgetLayout("apps", 0.445f, 0.03f, 0.32f, 0.94f),
                WidgetLayout("clock", 0.775f, 0.03f, 0.21f, 0.31f),
                WidgetLayout("weather", 0.775f, 0.355f, 0.21f, 0.28f),
                WidgetLayout("voice", 0.775f, 0.65f, 0.21f, 0.32f)
            )
            2 -> mutableListOf(
                WidgetLayout("speedometer", 0.015f, 0.03f, 0.28f, 0.94f),
                WidgetLayout("vehicle", 0.305f, 0.03f, 0.33f, 0.46f),
                WidgetLayout("maintenance", 0.305f, 0.51f, 0.33f, 0.46f),
                WidgetLayout("satellites", 0.645f, 0.03f, 0.17f, 0.46f),
                WidgetLayout("compass", 0.825f, 0.03f, 0.16f, 0.46f),
                WidgetLayout("shortcuts", 0.645f, 0.51f, 0.33f, 0.46f)
            )
            else -> mutableListOf(
                WidgetLayout("speedometer", 0.008f, 0.02f, 0.235f, 0.96f),
                WidgetLayout("clock", 0.25f, 0.02f, 0.228f, 0.30f),
                WidgetLayout("weather", 0.485f, 0.02f, 0.20f, 0.30f),
                WidgetLayout("satellites", 0.692f, 0.02f, 0.14f, 0.30f),
                WidgetLayout("battery", 0.839f, 0.02f, 0.152f, 0.30f),
                WidgetLayout("media", 0.25f, 0.345f, 0.445f, 0.315f),
                WidgetLayout("nav", 0.702f, 0.345f, 0.29f, 0.315f),
                WidgetLayout("shortcuts", 0.25f, 0.675f, 0.36f, 0.305f),
                WidgetLayout("voice", 0.617f, 0.675f, 0.17f, 0.305f),
                WidgetLayout("apps", 0.794f, 0.675f, 0.197f, 0.305f)
            )
        }
    }

    private val editMode: Boolean get() = host.editMode
    private val prefs get() = host.prefs
    private val theme: LauncherTheme get() = host.theme
    private val opacity: Int get() = prefs.getInt("panel_opacity", 92)

    private val bgView = ThemeArtView(host)
    private val dots = DesktopDotsView(host)
    private val views = LinkedHashMap<String, View>()
    private val bindings = LinkedHashMap<String, Binding>()
    private var layouts = mutableListOf<WidgetLayout>()
    private var desktop = 0

    // Gestión de gestos
    private val touchSlop by lazy { ViewConfiguration.get(host).scaledTouchSlop }
    private var activeView: View? = null
    private var activeLayout: WidgetLayout? = null
    private var dragBase: WidgetLayout? = null
    private var scaleBase: WidgetLayout? = null
    private var scaleCum = 1f
    private var dragging = false
    private var pinching = false
    private var suppressDrag = false
    private var activeDirty = false
    private var downRawX = 0f
    private var downRawY = 0f

    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchDownAt = 0L
    private var touchMoved = false
    private var lastFlingAt = 0L

    private val scaleDetector = ScaleGestureDetector(host, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            val l = activeLayout ?: return false
            scaleBase = l.copy()
            scaleCum = 1f
            pinching = true
            suppressDrag = true
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val l = activeLayout ?: return true
            val base = scaleBase ?: return true
            val v = activeView ?: return true
            scaleCum *= detector.scaleFactor
            val spec = widgetSpec(l.id)
            l.w = (base.w * scaleCum).coerceAtLeast(spec.minW).coerceAtMost(1f - l.x)
            l.h = (base.h * scaleCum).coerceAtLeast(spec.minH).coerceAtMost(1f - l.y)
            activeDirty = true
            applyLayoutParams(v, l)
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            pinching = false
            activeDirty = true
        }
    })

    private val gestureDetector = GestureDetector(host, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (editMode || e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (abs(dx) > host.dpF(64f) && abs(dx) > abs(dy) * 1.3f && abs(velocityX) > host.dpF(120f)) {
                lastFlingAt = SystemClock.uptimeMillis()
                host.switchDesktop(if (dx < 0f) host.desktopIndex + 1 else host.desktopIndex - 1)
                return true
            }
            return false
        }
    })

    init {
        clipChildren = true
        bgView.theme = theme
        bgView.photo = host.wallpaperBitmap
        addView(bgView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        dots.isClickable = false
        addView(dots, FrameLayout.LayoutParams(host.dp(86), host.dp(22)).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = host.dp(1)
        })
        desktop = host.desktopIndex.coerceIn(0, 2)
        layouts = loadLayout(desktop)
    }

    // ------------------------------------------------------------------ ciclo de vida y persistencia

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) reloadWidgets()
    }

    private fun loadLayout(desktopIndex: Int): MutableList<WidgetLayout> {
        val raw = prefs.getString(layoutKey(desktopIndex), null) ?: return defaultLayout(desktopIndex)
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<WidgetLayout>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (WIDGETS.none { it.id == id } || result.any { it.id == id }) continue
                val l = WidgetLayout(id, o.optDouble("x", 0.1).toFloat(), o.optDouble("y", 0.1).toFloat(),
                    o.optDouble("w", 0.25).toFloat(), o.optDouble("h", 0.3).toFloat())
                clampLayout(l, bounds = false)
                result.add(l)
            }
            result.ifEmpty { defaultLayout(desktopIndex) }
        } catch (_: Exception) { defaultLayout(desktopIndex) }
    }

    fun saveLayout() {
        val array = JSONArray()
        layouts.forEach { l ->
            array.put(JSONObject().apply {
                put("id", l.id)
                put("x", l.x.toDouble()); put("y", l.y.toDouble())
                put("w", l.w.toDouble()); put("h", l.h.toDouble())
            })
        }
        prefs.edit().putString(layoutKey(desktop), array.toString()).apply()
    }

    private fun clampLayout(l: WidgetLayout, bounds: Boolean = true) {
        val spec = widgetSpec(l.id)
        l.w = l.w.coerceIn(spec.minW, 1f)
        l.h = l.h.coerceIn(spec.minH, 1f)
        l.x = l.x.coerceIn(0f, (1f - l.w).coerceAtLeast(0f))
        l.y = l.y.coerceIn(0f, (1f - l.h).coerceAtLeast(0f))
        if (!bounds) { l.x = l.x.coerceIn(0f, 0.99f); l.y = l.y.coerceIn(0f, 0.99f) }
    }

    fun currentLayouts(): List<WidgetLayout> = layouts

    fun resetDesktopLayout() {
        prefs.edit().remove(layoutKey(desktop)).apply()
        layouts = defaultLayout(desktop)
        reloadWidgets()
    }

    fun addWidget(id: String) {
        if (layouts.any { it.id == id }) return
        val spec = widgetSpec(id)
        val n = layouts.size
        val x = ((0.5f - spec.defW / 2f) + (n % 4) * 0.035f).coerceIn(0f, 1f - spec.defW)
        val y = ((0.5f - spec.defH / 2f) + (n % 4) * 0.035f).coerceIn(0f, 1f - spec.defH)
        layouts.add(WidgetLayout(id, x, y, spec.defW, spec.defH))
        saveLayout()
        reloadWidgets()
    }

    fun removeWidget(id: String) {
        layouts.removeAll { it.id == id }
        saveLayout()
        reloadWidgets()
    }

    fun resizeWidget(id: String, deltaW: Float, deltaH: Float) {
        val l = layouts.firstOrNull { it.id == id } ?: return
        val spec = widgetSpec(id)
        l.w = (l.w + deltaW).coerceIn(spec.minW, 1f - l.x)
        l.h = (l.h + deltaH).coerceIn(spec.minH, 1f - l.y)
        saveLayout()
        reloadWidgets()
    }

    fun scaleWidget(id: String, factor: Float) {
        val l = layouts.firstOrNull { it.id == id } ?: return
        val spec = widgetSpec(id)
        l.w = (l.w * factor).coerceIn(spec.minW, 1f - l.x)
        l.h = (l.h * factor).coerceIn(spec.minH, 1f - l.y)
        saveLayout()
        reloadWidgets()
    }

    fun refreshDynamic() {
        bindings.values.forEach { binding -> runCatching { binding.update() } }
    }

    // ------------------------------------------------------------------ construcción de widgets

    fun reloadWidgets() {
        if (width <= 0 || height <= 0) return
        activeView = null
        activeLayout = null
        views.keys.toList().forEach { id -> views[id]?.let { removeView(it) } }
        views.clear()
        bindings.clear()
        for (l in layouts) {
            val w = (l.w * width).toInt().coerceAtLeast(host.dp(64))
            val h = (l.h * height).toInt().coerceAtLeast(host.dp(48))
            val binding = createWidget(l, w, h)
            val v = binding.view
            val lp = FrameLayout.LayoutParams(w, h).apply {
                leftMargin = (l.x * width).toInt()
                topMargin = (l.y * height).toInt()
            }
            v.layoutParams = lp
            if (!editMode) installNormalTouch(v, l.id)
            v.setOnLongClickListener {
                if (!editMode) { host.showWidgetMenu(l.id); true } else false
            }
            addView(v, lp)
            views[l.id] = v
            bindings[l.id] = binding
        }
        dots.active = desktop
        dots.visibility = if (editMode) View.GONE else View.VISIBLE
        dots.bringToFront()
        refreshDynamic()
    }

    private fun createWidget(l: WidgetLayout, w: Int, h: Int): Binding {
        val binding = when (l.id) {
            "clock" -> buildClock(w, h)
            "speedometer" -> buildSpeedometer(w, h)
            "media" -> buildMedia(w, h)
            "weather" -> buildWeather(w, h)
            "nav" -> buildNav(w, h)
            "apps" -> buildApps(w, h)
            "vehicle" -> buildVehicle(w, h)
            "satellites" -> buildSatellites(w, h)
            "compass" -> buildCompass(w, h)
            "battery" -> buildBattery(w, h)
            "shortcuts" -> buildShortcuts(w, h)
            "voice" -> buildVoice(w, h)
            "maintenance" -> buildMaintenance(w, h)
            else -> {
                val root = widgetRoot(w, h) { }
                Binding(root) { }
            }
        }
        return binding
    }

    private fun widgetRoot(w: Int, h: Int, onClick: () -> Unit): LinearLayout {
        val padX = max(host.dp(8), (w * 0.055f).toInt()).coerceAtMost(w / 6)
        val padY = max(host.dp(6), (h * 0.05f).toInt()).coerceAtMost(h / 6)
        return LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padX, padY, padX, padY)
            background = host.cardBackground(theme, opacity, editMode)
            clipChildren = true
            setOnClickListener { onClick() }
        }
    }

    private fun labelView(text: String, sizePx: Float, color: Int, bold: Boolean = false,
                          gravity: Int = Gravity.START, maxLines: Int = 1): TextView =
        TextView(host).apply {
            this.text = text
            setTextColor(color)
            setTextSizePx(sizePx)
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            this.gravity = gravity
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }

    private fun headerTitleSize(h: Int): Float = (h * 0.075f).coerceIn(host.dpF(9f), host.dpF(13f))

    private fun headerRow(root: LinearLayout, title: String, h: Int, trailing: View? = null) {
        val row = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tv = labelView(title.uppercase(Locale("es", "ES")), headerTitleSize(h), theme.accentSoft, bold = true)
        tv.letterSpacing = 0.08f
        if (trailing != null) {
            row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(trailing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            row.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun pillButton(text: String, sizePx: Float, filled: Boolean, onClick: () -> Unit): TextView =
        TextView(host).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(if (filled) theme.onAccent else theme.accentSoft)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextSizePx(sizePx)
            maxLines = 1
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = host.dpF(9f)
                setColor(if (filled) theme.accent else Color.argb(40, 255, 255, 255))
            }
            setPadding(host.dp(6), host.dp(4), host.dp(6), host.dp(4))
            setOnClickListener { onClick() }
        }

    private fun roundMediaButton(symbol: String, sizePx: Int, filled: Boolean, onClick: () -> Unit): TextView =
        TextView(host).apply {
            text = symbol
            gravity = Gravity.CENTER
            setTextColor(if (filled) theme.onAccent else theme.text)
            setTextSizePx(sizePx * 0.44f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (filled) theme.accent else Color.argb(46, 255, 255, 255))
            }
            setOnClickListener { onClick() }
        }

    // ------------------------------------------------------------------ reloj

    private fun buildClock(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.setStatus("Reloj del sistema") }
        headerRow(root, "Reloj", h)
        val timeView = labelView("", min(h * 0.36f, w * 0.27f).coerceAtLeast(host.dpF(14f)), theme.text, bold = true, gravity = Gravity.CENTER)
        val dateView = labelView("", min(h * 0.10f, w * 0.085f).coerceIn(host.dpF(9f), host.dpF(20f)), theme.accentSoft, gravity = Gravity.CENTER)
        root.addView(timeView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(dateView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Binding(root) {
            val now = java.util.Date()
            timeView.text = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
            val rawDate = java.text.SimpleDateFormat("EEE d MMM", Locale("es", "ES")).format(now)
            dateView.text = rawDate.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale("es", "ES")) else it.toString() }
        }
    }

    // ------------------------------------------------------------------ velocímetro

    private fun buildSpeedometer(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openGaugeSettings() }
        headerRow(root, "Velocímetro", h)
        val gauge = SpeedGaugeView(host).apply {
            accent = theme.accent
            accentSoft = theme.accentSoft
            muted = theme.muted
            textColor = theme.text
            maxSpeed = prefs.getInt("gauge_max", 240).toFloat()
        }
        root.addView(gauge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return Binding(root) {
            gauge.updateMaxSpeed(prefs.getInt("gauge_max", 240).toFloat())
            val (speed, source) = host.speedAndSource()
            gauge.update(speed, host.telemetry.satellitesUsed, source)
        }
    }

    // ------------------------------------------------------------------ música

    private fun buildMedia(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openPage(2) }
        headerRow(root, "Música", h)
        val titleView = labelView("", min(h * 0.165f, w * 0.085f).coerceIn(host.dpF(12f), host.dpF(30f)), theme.text, bold = true, maxLines = 2)
        titleView.gravity = Gravity.CENTER_VERTICAL
        val artistView = labelView("", min(h * 0.10f, w * 0.055f).coerceIn(host.dpF(9f), host.dpF(16f)), theme.muted, maxLines = 1)
        root.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(artistView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val size = min(h * 0.30f, w * 0.16f).coerceIn(host.dpF(26f), host.dpF(56f)).toInt()
        val controls = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val prev = roundMediaButton("⏮", size, false) { host.mediaPrev() }
        val play = roundMediaButton("▶", size, true) { host.mediaToggle() }
        val next = roundMediaButton("⏭", size, false) { host.mediaNext() }
        controls.addView(prev, LinearLayout.LayoutParams(size, size).apply { marginEnd = host.dp(8) })
        controls.addView(play, LinearLayout.LayoutParams((size * 1.18f).toInt(), (size * 1.18f).toInt()).apply { marginEnd = host.dp(8) })
        controls.addView(next, LinearLayout.LayoutParams(size, size))
        root.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = host.dp(3) })

        return Binding(root) {
            val st = host.mediaStatus()
            if (titleView.text != st.title) titleView.text = st.title
            if (artistView.text != st.artist) artistView.text = st.artist
            val icon = if (st.playing) "⏸" else "▶"
            if (play.text != icon) play.text = icon
        }
    }

    // ------------------------------------------------------------------ tiempo / temperatura ambiente

    private fun buildWeather(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openWeatherSettings() }
        val header = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = labelView("TIEMPO", headerTitleSize(h), theme.accentSoft, bold = true)
        title.letterSpacing = 0.08f
        val placeView = labelView("", (h * 0.068f).coerceIn(host.dpF(8f), host.dpF(11f)), theme.muted, gravity = Gravity.END)
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(placeView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val body = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconView = labelView("☁", (h * 0.30f).coerceIn(host.dpF(18f), host.dpF(64f)), theme.accent, gravity = Gravity.CENTER)
        val tempView = labelView("--°", min(h * 0.33f, w * 0.25f).coerceIn(host.dpF(16f), host.dpF(64f)), theme.text, bold = true, gravity = Gravity.CENTER)
        body.addView(iconView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.38f))
        body.addView(tempView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.62f))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val descView = labelView("", (h * 0.095f).coerceIn(host.dpF(9f), host.dpF(16f)), theme.accentSoft, bold = true, gravity = Gravity.CENTER)
        root.addView(descView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val detailView = labelView("", host.dpF(9f), theme.muted, gravity = Gravity.CENTER, maxLines = 2)
        root.addView(detailView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        return Binding(root) {
            val data = host.weather.data
            val loc = Locale.getDefault()
            if (data == null) {
                placeView.text = if (host.weather.useGps()) "GPS" else host.weather.placeName()
                iconView.text = "☁"
                tempView.text = "--°"
                descView.text = host.weather.lastError ?: if (host.weather.useGps()) "Esperando GPS" else "Toca para configurar"
                detailView.text = if (host.weather.fetching) "Consultando tiempo…" else "Open-Meteo · sin conexión"
            } else {
                placeView.text = data.place
                iconView.text = data.icon
                tempView.text = String.format(loc, "%.0f°", data.tempC)
                descView.text = data.description
                detailView.text = String.format(loc, "Sens. %.0f° · Hum. %d%% · Viento %.0f km/h", data.feelsC, data.humidity, data.windKmh)
            }
        }
    }

    // ------------------------------------------------------------------ navegación

    private fun buildNav(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openMaps() }
        headerRow(root, "Navegación", h)
        val body = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val compass = CompassView(host).apply {
            accent = theme.accent; muted = theme.muted; textColor = theme.text
        }
        val info = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headingView = labelView("—", min(h * 0.13f, w * 0.10f).coerceIn(host.dpF(11f), host.dpF(22f)), theme.text, bold = true, gravity = Gravity.CENTER_VERTICAL)
        val coordsView = labelView("", (h * 0.075f).coerceIn(host.dpF(8f), host.dpF(12f)), theme.muted, maxLines = 2)
        info.addView(headingView)
        info.addView(coordsView)
        body.addView(compass, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.36f))
        body.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.64f).apply { marginStart = host.dp(4) })
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val btnSize = (h * 0.085f).coerceIn(host.dpF(9f), host.dpF(13f))
        val buttons = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        val maps = pillButton("MAPS", btnSize, true) { host.openMaps() }
        val waze = pillButton("WAZE", btnSize, true) { host.openWaze() }
        val offline = pillButton("MAPA", btnSize, false) { host.openPage(1) }
        buttons.addView(maps, LinearLayout.LayoutParams(0, host.dp(28), 1f).apply { marginEnd = host.dp(4) })
        buttons.addView(waze, LinearLayout.LayoutParams(0, host.dp(28), 1f).apply { marginEnd = host.dp(4) })
        buttons.addView(offline, LinearLayout.LayoutParams(0, host.dp(28), 1f))
        root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = host.dp(2) })

        return Binding(root) {
            val hd = host.telemetry.headingDeg
            compass.update(hd)
            headingView.text = hd?.let { "${host.cardinal(it)} ${((it % 360f + 360f) % 360f).roundToInt()}°" } ?: "Rumbo —"
            val lat = host.telemetry.latitude
            val lon = host.telemetry.longitude
            coordsView.text = if (lat != null && lon != null)
                String.format(Locale.getDefault(), "%.4f, %.4f", lat, lon) else "Buscando GPS…"
        }
    }

    // ------------------------------------------------------------------ apps favoritas

    private fun buildApps(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.chooseFavoriteApps() }
        val plus = labelView("＋", host.dpF(16f), theme.accentSoft, bold = true, gravity = Gravity.CENTER).apply {
            setPadding(host.dp(8), host.dp(2), host.dp(4), host.dp(2))
            setOnClickListener { host.chooseFavoriteApps() }
        }
        headerRow(root, "Aplicaciones", h, trailing = plus)
        val favorites = host.favoriteApps()
        if (favorites.isEmpty()) {
            val msg = labelView("Añade tus apps favoritas para lanzarlas desde aquí", (h * 0.10f).coerceIn(host.dpF(9f), host.dpF(14f)), theme.muted, gravity = Gravity.CENTER, maxLines = 3)
            root.addView(msg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            val choose = pillButton("ELEGIR APPS", (h * 0.09f).coerceIn(host.dpF(9f), host.dpF(14f)), true) { host.chooseFavoriteApps() }
            root.addView(choose, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, host.dp(32)))
        } else {
            val padX = max(host.dp(8), (w * 0.055f).toInt())
            val padY = max(host.dp(6), (h * 0.05f).toInt())
            val innerW = (w - 2 * padX).toFloat()
            val innerH = (h - 2 * padY).toFloat()
            val cols = if (innerW < host.dpF(225f)) 3 else 4
            val gap = host.dpF(3f)
            val cellW = (innerW - gap * (cols - 1)) / cols
            val iconSize = cellW * 0.56f
            val labelSize = (cellW * 0.17f).coerceIn(host.dpF(8f), host.dpF(12f))
            val cellH = iconSize + labelSize * 1.55f + host.dpF(4f)
            val headerH = (h * 0.075f).coerceIn(host.dpF(9f), host.dpF(13f)) + host.dpF(4f)
            val rows = ((innerH - headerH + gap) / (cellH + gap)).toInt().coerceIn(1, 2)
            val capacity = (cols * rows).coerceAtMost(favorites.size)
            val grid = GridLayout(host).apply {
                columnCount = cols
                alignmentMode = GridLayout.ALIGN_BOUNDS
                useDefaultMargins = false
            }
            favorites.take(capacity).forEach { entry ->
                val cell = LinearLayout(host).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setOnClickListener { host.launchApp(entry) }
                }
                val icon = ImageView(host).apply {
                    setImageDrawable(AppsRepository.icon(host, entry))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                cell.addView(icon, LinearLayout.LayoutParams(iconSize.toInt().coerceAtLeast(1), iconSize.toInt().coerceAtLeast(1)).apply { gravity = Gravity.CENTER_HORIZONTAL })
                val name = labelView(entry.label, labelSize, theme.text, gravity = Gravity.CENTER)
                cell.addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    height = cellH.toInt().coerceAtLeast(host.dp(24))
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins((gap / 2f).toInt(), 0, (gap / 2f).toInt(), 0)
                }
                grid.addView(cell, lp)
            }
            root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = host.dp(2) })
        }
        return Binding(root) { }
    }

    // ------------------------------------------------------------------ vehículo OBD2

    private fun buildVehicle(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openVehicle() }
        val obd = host.obdConnected
        headerRow(root, if (obd) "Vehículo · OBD2" else "Vehículo", h)
        if (!obd) {
            val body = labelView("", (h * 0.10f).coerceIn(host.dpF(9f), host.dpF(15f)), theme.muted, maxLines = 4)
            body.gravity = Gravity.CENTER_VERTICAL
            root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            val connect = pillButton("CONECTAR OBD2", (h * 0.085f).coerceIn(host.dpF(9f), host.dpF(14f)), true) { host.diagnostic() }
            root.addView(connect, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, host.dp(34)))
            return Binding(root) {
                val snap = host.radioCanBusSnapshot
                val can = when (snap.connected) { true -> "conectado"; false -> "sin conexión"; null -> "sin estado" }
                body.text = "CANBUS radio: $can · ${snap.rxFrames} RX\nHiworld: ${host.hiworldSnapshot.messages} mensajes\nOBD2: sin adaptador ELM327"
            }
        }
        val grid = GridLayout(host).apply {
            columnCount = 2
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
        }
        val valueSize = min(h * 0.125f, w * 0.105f).coerceIn(host.dpF(11f), host.dpF(26f))
        val names = listOf("RPM", "REFRIGERANTE", "VELOCIDAD OBD", "COMBUSTIBLE", "BATERÍA", "CAN RADIO")
        val valueViews = mutableListOf<TextView>()
        for (i in names.indices) {
            val cell = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(host.dp(4), 0, host.dp(4), 0)
            }
            val name = labelView(names[i], (h * 0.058f).coerceIn(host.dpF(7f), host.dpF(10f)), theme.muted, bold = true)
            val value = labelView("—", valueSize, theme.text, bold = true)
            cell.addView(name)
            cell.addView(value)
            valueViews.add(value)
            val lp = GridLayout.LayoutParams().apply {
                width = 0; height = 0
                columnSpec = GridLayout.spec(i % 2, 1f)
                rowSpec = GridLayout.spec(i / 2, 1f)
                setMargins(0, host.dp(2), 0, host.dp(2))
            }
            grid.addView(cell, lp)
        }
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = host.dp(4) })
        return Binding(root) {
            val r = host.obdReading
            valueViews[0].text = r.rpm?.let { "$it" } ?: "—"
            valueViews[1].text = r.coolantC?.let { "$it °C" } ?: "—"
            valueViews[2].text = r.speedKmh?.let { "$it km/h" } ?: "—"
            valueViews[3].text = r.fuelPercent?.let { "$it %" } ?: "—"
            valueViews[4].text = r.volts?.let { String.format(Locale.getDefault(), "%.1f V", it) } ?: "—"
            val snap = host.radioCanBusSnapshot
            valueViews[5].text = when (snap.connected) { true -> "ON · ${snap.rxFrames} RX"; false -> "OFF"; null -> "${snap.rxFrames} RX" }
        }
    }

    // ------------------------------------------------------------------ satélites GPS

    private fun buildSatellites(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openPage(1) }
        headerRow(root, "GPS · Satélites", h)
        val big = labelView("0/0", min(h * 0.20f, w * 0.19f).coerceIn(host.dpF(15f), host.dpF(38f)), theme.text, bold = true, gravity = Gravity.CENTER)
        root.addView(big, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val sub = labelView("EN USO / VISIBLES", (h * 0.065f).coerceIn(host.dpF(7f), host.dpF(10f)), theme.muted, bold = true, gravity = Gravity.CENTER)
        root.addView(sub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val fix = labelView("SIN SEÑAL", (h * 0.085f).coerceIn(host.dpF(9f), host.dpF(13f)), theme.muted, bold = true, gravity = Gravity.CENTER)
        root.addView(fix, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = host.dp(2) })
        val detail = labelView("", host.dpF(8.5f), theme.muted, gravity = Gravity.CENTER, maxLines = 2)
        root.addView(detail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Binding(root) {
            val t = host.telemetry
            big.text = "${t.satellitesUsed}/${t.satellitesInView}"
            when {
                !t.hasPermission() -> { fix.text = "SIN PERMISO"; fix.setTextColor(theme.accentSoft); detail.text = "Concede ubicación" }
                !t.gpsEnabled -> { fix.text = "GPS DESACTIVADO"; fix.setTextColor(theme.accentSoft); detail.text = "Activa la ubicación" }
                t.hasRecentFix -> {
                    fix.text = "FIX GPS"
                    fix.setTextColor(theme.accent)
                    val acc = t.accuracyM?.let { String.format(Locale.getDefault(), "±%.0f m", it) } ?: "precisión —"
                    detail.text = "$acc · hace ${t.fixAgeSeconds().coerceAtLeast(0)} s"
                }
                else -> { fix.text = "BUSCANDO SEÑAL"; fix.setTextColor(theme.muted); detail.text = "Satélites ${t.satellitesUsed} en uso" }
            }
        }
    }

    // ------------------------------------------------------------------ brújula

    private fun buildCompass(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openMaps() }
        headerRow(root, "Brújula", h)
        val compass = CompassView(host).apply { accent = theme.accent; muted = theme.muted; textColor = theme.text }
        root.addView(compass, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val dir = labelView("Rumbo —", (h * 0.10f).coerceIn(host.dpF(9f), host.dpF(16f)), theme.text, bold = true, gravity = Gravity.CENTER)
        root.addView(dir, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Binding(root) {
            val hd = host.telemetry.headingDeg
            compass.update(hd)
            dir.text = hd?.let { "${host.cardinal(it)} ${((it % 360f + 360f) % 360f).roundToInt()}°" } ?: "Rumbo —"
        }
    }

    // ------------------------------------------------------------------ batería

    private fun buildBattery(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openPage(5) }
        headerRow(root, "Batería", h)
        val pct = labelView("—", min(h * 0.17f, w * 0.21f).coerceIn(host.dpF(15f), host.dpF(34f)), theme.text, bold = true, gravity = Gravity.CENTER)
        root.addView(pct, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val sub = labelView("", (h * 0.075f).coerceIn(host.dpF(8f), host.dpF(12f)), theme.muted, gravity = Gravity.CENTER, maxLines = 2)
        root.addView(sub, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Binding(root) {
            val b = host.batteryStatus()
            pct.text = if (b.level >= 0) "${b.level}%" else "—"
            pct.setTextColor(if (b.level in 0..15) Color.rgb(255, 110, 110) else theme.text)
            val extra = host.obdReading.volts?.let { String.format(Locale.getDefault(), "%.1f V · ", it) } ?: ""
            sub.text = extra + if (b.charging) "Cargando" else "En uso"
        }
    }

    // ------------------------------------------------------------------ accesos rápidos

    private fun buildShortcuts(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.setStatus("Accesos rápidos: elige un icono") }
        headerRow(root, "Accesos", h)
        val grid = GridLayout(host).apply {
            columnCount = 3
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
        }
        val items = listOf(
            Triple("➤", "Navegar") { host.openMaps() },
            Triple("♫", "Música") { host.openPage(2) },
            Triple("◉", "Voz") { host.startVoice() },
            Triple("▦", "Apps") { host.showApps() },
            Triple("◈", "Coche") { host.openPage(3) },
            Triple("⚙", "Ajustes") { host.openPage(5) }
        )
        val padX = max(host.dp(8), (w * 0.055f).toInt())
        val padY = max(host.dp(6), (h * 0.05f).toInt())
        val innerW = w - 2 * padX
        val innerH = h - 2 * padY - host.dp(10)
        val cellW = innerW / 3f
        val cellH = innerH / 2f
        val iconSize = min(cellH * 0.46f, cellW * 0.30f).coerceIn(host.dpF(11f), host.dpF(26f))
        val textSize = (cellH * 0.20f).coerceIn(host.dpF(8f), host.dpF(12f))
        items.forEachIndexed { index, (symbol, name, action) ->
            val cell = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = host.dpF(min(theme.cornerDp.toFloat(), 10f))
                    setColor(Color.argb(34, 255, 255, 255))
                }
                setOnClickListener { action() }
            }
            val icon = labelView(symbol, iconSize, theme.accent, gravity = Gravity.CENTER)
            val text = labelView(name, textSize, theme.text, bold = true, gravity = Gravity.CENTER)
            cell.addView(icon)
            cell.addView(text)
            val lp = GridLayout.LayoutParams().apply {
                width = 0; height = 0
                columnSpec = GridLayout.spec(index % 3, 1f)
                rowSpec = GridLayout.spec(index / 3, 1f)
                setMargins(host.dp(2), host.dp(2), host.dp(2), host.dp(2))
            }
            grid.addView(cell, lp)
        }
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = host.dp(2) })
        return Binding(root) { }
    }

    // ------------------------------------------------------------------ asistente de voz

    private fun buildVoice(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.startVoice() }
        headerRow(root, if (host.continuousListening) "Escucha continua" else "Asistente", h)
        val padX = max(host.dp(8), (w * 0.055f).toInt())
        val padY = max(host.dp(6), (h * 0.05f).toInt())
        val circleSize = min((w - 2 * padX).toFloat(), (h - 2 * padY) * 0.64f).coerceAtLeast(host.dpF(24f)).toInt()
        val circle = TextView(host).apply {
            text = "◉"
            gravity = Gravity.CENTER
            setTextColor(theme.onAccent)
            setTextSizePx(circleSize * 0.44f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(theme.accent) }
            setOnClickListener { host.startVoice() }
        }
        root.addView(circle, LinearLayout.LayoutParams(circleSize, circleSize).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = host.dp(2)
        })
        root.addView(View(host), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val wake = prefs.getString("wake_phrase", "Hola, coche") ?: "Hola, coche"
        val caption = labelView(if (host.continuousListening) "DI «${wake.uppercase(Locale("es", "ES"))}»" else "TOCA Y HABLA",
            (h * 0.075f).coerceIn(host.dpF(8f), host.dpF(12f)), theme.accentSoft, bold = true, gravity = Gravity.CENTER, maxLines = 2)
        root.addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Binding(root) { }
    }

    // ------------------------------------------------------------------ mantenimiento

    private fun buildMaintenance(w: Int, h: Int): Binding {
        val root = widgetRoot(w, h) { host.openMaintenance() }
        headerRow(root, "Mantenimiento", h)
        val title = labelView("", min(h * 0.135f, w * 0.105f).coerceIn(host.dpF(11f), host.dpF(22f)), theme.text, bold = true, gravity = Gravity.CENTER_VERTICAL, maxLines = 1)
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val line1 = labelView("", (h * 0.095f).coerceIn(host.dpF(9f), host.dpF(15f)), theme.accentSoft, bold = true, gravity = Gravity.CENTER, maxLines = 1)
        val line2 = labelView("", (h * 0.075f).coerceIn(host.dpF(8f), host.dpF(12f)), theme.muted, gravity = Gravity.CENTER, maxLines = 1)
        root.addView(line1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(line2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return Binding(root) {
            val s = host.maintenanceSummary()
            title.text = s.first; line1.text = s.second; line2.text = s.third
        }
    }

    // ------------------------------------------------------------------ posicionamiento y edición

    private fun applyLayoutParams(v: View, l: WidgetLayout) {
        val lp = v.layoutParams as FrameLayout.LayoutParams
        val w = (l.w * width).toInt().coerceAtLeast(host.dp(64))
        val h = (l.h * height).toInt().coerceAtLeast(host.dp(48))
        lp.width = w
        lp.height = h
        lp.leftMargin = (l.x * width).toInt().coerceAtMost((width - w).coerceAtLeast(0))
        lp.topMargin = (l.y * height).toInt().coerceAtMost((height - h).coerceAtLeast(0))
        v.layoutParams = lp
    }

    private fun findWidgetAt(x: Float, y: Float): Pair<WidgetLayout, View>? {
        for (i in layouts.indices.reversed()) {
            val l = layouts[i]
            val v = views[l.id] ?: continue
            if (x >= v.left && x <= v.right && y >= v.top && y <= v.bottom) return l to v
        }
        return null
    }

    private fun installNormalTouch(view: View, id: String) {
        view.setOnTouchListener { v, e ->
            gestureDetector.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownX = e.rawX; touchDownY = e.rawY
                    touchDownAt = SystemClock.uptimeMillis(); touchMoved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (hypot((e.rawX - touchDownX).toDouble(), (e.rawY - touchDownY).toDouble()) > touchSlop) touchMoved = true
                }
                MotionEvent.ACTION_UP -> {
                    val quick = SystemClock.uptimeMillis() - touchDownAt < 500L
                    if (!touchMoved && quick && SystemClock.uptimeMillis() - lastFlingAt > 250L) v.performClick()
                }
                else -> {}
            }
            true
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = editMode || super.onInterceptTouchEvent(ev)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editMode) return handleEditTouch(event)
        gestureDetector.onTouchEvent(event)
        return true
    }

    private fun handleEditTouch(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = findWidgetAt(event.x, event.y)
                activeView = hit?.second
                activeLayout = hit?.first
                dragBase = hit?.first?.copy()
                scaleBase = null
                scaleCum = 1f
                dragging = false
                pinching = false
                suppressDrag = false
                activeDirty = false
                downRawX = event.rawX
                downRawY = event.rawY
            }
            MotionEvent.ACTION_POINTER_DOWN -> { suppressDrag = true }
            MotionEvent.ACTION_MOVE -> {
                val l = activeLayout ?: return true
                val v = activeView ?: return true
                if (event.pointerCount >= 2 || pinching || suppressDrag) return true
                val base = dragBase ?: return true
                if (dragging) {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    val nx = (base.x + dx / width).coerceIn(0f, (1f - l.w).coerceAtLeast(0f))
                    val ny = (base.y + dy / height).coerceIn(0f, (1f - l.h).coerceAtLeast(0f))
                    if (nx != l.x || ny != l.y) {
                        l.x = nx; l.y = ny
                        applyLayoutParams(v, l)
                        activeDirty = true
                    }
                } else if (hypot((event.rawX - downRawX).toDouble(), (event.rawY - downRawY).toDouble()) > touchSlop) {
                    dragging = true
                    dragBase = l.copy()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    v.bringToFront()
                    v.alpha = 0.90f
                }
            }
            MotionEvent.ACTION_POINTER_UP -> { }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val l = activeLayout
                val v = activeView
                if (activeDirty && l != null && v != null) {
                    clampLayout(l)
                    saveLayout()
                    rebuildWidgetView(v, l)
                }
                activeView?.alpha = 1f
                activeView = null
                activeLayout = null
                dragBase = null
                scaleBase = null
                activeDirty = false
                dragging = false
                pinching = false
                suppressDrag = false
                dots.bringToFront()
            }
        }
        return true
    }

    private fun rebuildWidgetView(old: View, layout: WidgetLayout) {
        val w = (layout.w * width).toInt().coerceAtLeast(host.dp(64))
        val h = (layout.h * height).toInt().coerceAtLeast(host.dp(48))
        val index = indexOfChild(old)
        if (index < 0) return
        val binding = createWidget(layout, w, h)
        val nv = binding.view
        val lp = FrameLayout.LayoutParams(w, h).apply {
            leftMargin = (layout.x * width).toInt()
            topMargin = (layout.y * height).toInt()
        }
        removeView(old)
        nv.setOnLongClickListener { if (!editMode) { host.showWidgetMenu(layout.id); true } else false }
        addView(nv, index, lp)
        if (!editMode) installNormalTouch(nv, layout.id)
        views[layout.id] = nv
        bindings[layout.id] = binding
        binding.update()
    }

    // ------------------------------------------------------------------ indicador de escritorio

    private class DesktopDotsView(context: android.content.Context) : View(context) {
        var active: Int = 0
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(110, 0, 0, 0)
            canvas.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, paint)
            val cy = h / 2f
            val spacing = w * 0.24f
            for (i in 0 until 3) {
                val cx = w / 2f + (i - 1) * spacing
                paint.color = if (i == active) Color.WHITE else Color.argb(120, 255, 255, 255)
                val r = if (i == active) h * 0.17f else h * 0.11f
                canvas.drawCircle(cx, cy, r, paint)
            }
        }
    }
}
