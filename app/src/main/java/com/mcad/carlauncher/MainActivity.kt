package com.mcad.carlauncher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

data class Track(val title: String, val artist: String, val uri: Uri)

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_VOICE = "com.mcad.carlauncher.action.VOICE"
    }

    data class MediaStatus(val title: String, val artist: String, val playing: Boolean)
    data class BatteryStatus(val level: Int, val charging: Boolean)

    // ------------------------------------------------------------------ estado compartido con las vistas

    val prefs: SharedPreferences by lazy { getSharedPreferences(LauncherThemes.PREFS, MODE_PRIVATE) }
    var theme: LauncherTheme = LauncherThemes.all().first()
    var desktopIndex: Int = 0
    var editMode: Boolean = false
    var wallpaperBitmap: Bitmap? = null
    var obdReading: ObdReading = ObdReading()
    var obdConnected: Boolean = false
    var radioCanBusSnapshot: RadioCanBusSnapshot = RadioCanBusSnapshot(null, 0L, 0L, "Sin tramas recibidas")
    var hiworldSnapshot: HiworldSnapshot = HiworldSnapshot(0L, "Esperando mensajes Hiworld", emptyMap())
    var continuousListening: Boolean = false

    val telemetry: TelemetryRepository by lazy { TelemetryRepository(this) { onTelemetryChange() } }
    val weather: WeatherRepository by lazy { WeatherRepository(this) { runOnUiThread { homeCanvas?.refreshDynamic() } } }
    private val externalMedia by lazy { ExternalMediaController(this) }
    private val roadAlerts by lazy { RoadAlertStore(this) }

    // ------------------------------------------------------------------ vistas y estado interno

    private var themeIndex = 0
    private var page = 0
    private var statusText = ""
    private var statusView: TextView? = null
    private var headerClock: TextView? = null
    private var body: LinearLayout? = null
    private var homeCanvas: HomeCanvasView? = null
    private var mapView: OfflineMapView? = null
    private var navInfoView: TextView? = null
    private var obdDetailView: TextView? = null
    private var lastWeatherRequestAt = 0L
    private var lastRoadAlert = ""
    private var locationPermissionPending = false

    private val mainHandler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            headerClock?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            homeCanvas?.refreshDynamic()
            mainHandler.postDelayed(this, 1000L)
        }
    }

    // ------------------------------------------------------------------ voz y multimedia

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private var speech: SpeechRecognizer? = null
    private var voiceListening = false
    private var player: MediaPlayer? = null
    private val tracks = mutableListOf<Track>()
    private var currentTrack = -1

    // ------------------------------------------------------------------ vehículo / CANBUS

    private var radioInfo: RadioCanBusInfo? = null
    private var obd2Client: Obd2Client? = null

    private val radioCanBusMonitor = RadioCanBusMonitor { snapshot ->
        radioCanBusSnapshot = snapshot
        homeCanvas?.refreshDynamic()
    }

    private val hiworldMonitor = HiworldCanBusMonitor { snap ->
        hiworldSnapshot = snap
        homeCanvas?.refreshDynamic()
    }

    private val voiceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                VoskWakeService.ACTION_COMMAND ->
                    intent.getStringExtra(VoskWakeService.EXTRA_COMMAND)?.let { handleCommand(it) }
                VoskWakeService.ACTION_STATUS -> {
                    val message = intent.getStringExtra(VoskWakeService.EXTRA_STATUS) ?: return
                    if (message.startsWith("Escuchando")) {
                        if (!continuousListening) { continuousListening = true; homeCanvas?.reloadWidgets() }
                    } else if (message.contains("detenido")) {
                        if (continuousListening) { continuousListening = false; homeCanvas?.reloadWidgets() }
                    }
                    statusOrToast(message)
                }
            }
        }
    }

    // ------------------------------------------------------------------ ciclo de vida

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeIndex = prefs.getInt("theme", 0).coerceIn(0, 5)
        theme = LauncherThemes.themeFor(prefs, themeIndex)
        desktopIndex = prefs.getInt("desktop_index", 0).coerceIn(0, 2)
        page = prefs.getInt("page", 0).coerceIn(0, 5)
        tts = TextToSpeech(this, this)
        radioInfo = RadioCanBusDetector.detect(this)
        registerVoiceAndCanReceivers()
        roadAlerts.load()
        loadWallpaperBitmap()
        render()
        mainHandler.postDelayed({ if (!locationPermissionPending) setupFloatingBubble() }, 900L)
        if (intent?.action == ACTION_VOICE) mainHandler.postDelayed({ startVoice() }, 550L)
        ensureBundledVoskModel()
        mainHandler.post(ticker)
        requestLocationIfNeeded()
    }

    private fun registerVoiceAndCanReceivers() {
        val voiceFilter = IntentFilter().apply {
            addAction(VoskWakeService.ACTION_COMMAND)
            addAction(VoskWakeService.ACTION_STATUS)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(voiceReceiver, voiceFilter, Context.RECEIVER_NOT_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(voiceReceiver, voiceFilter) }

        val canFilter = IntentFilter().apply {
            addAction(RadioCanBusMonitor.ACTION_CONNECTION)
            addAction(RadioCanBusMonitor.ACTION_RX)
            addAction(RadioCanBusMonitor.ACTION_TX)
            addAction(RadioCanBusMonitor.ACTION_SECONDARY)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(radioCanBusMonitor, canFilter, Context.RECEIVER_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(radioCanBusMonitor, canFilter) }

        val hiworldFilter = IntentFilter().apply { HiworldCanBusMonitor.ACTIONS.forEach { addAction(it) } }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(hiworldMonitor, hiworldFilter, Context.RECEIVER_EXPORTED)
        else { @Suppress("DEPRECATION") registerReceiver(hiworldMonitor, hiworldFilter) }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        when (intent?.action) {
            ACTION_VOICE -> mainHandler.post { startVoice() }
            VoskWakeService.ACTION_COMMAND ->
                intent.getStringExtra(VoskWakeService.EXTRA_COMMAND)?.let { handleCommand(it) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("floating_bubble_enabled", true) && Settings.canDrawOverlays(this)) {
            FloatingBubbleService.start(this)
        }
    }

    private fun setupFloatingBubble() {
        if (!prefs.getBoolean("floating_bubble_enabled", true)) return
        if (Settings.canDrawOverlays(this)) {
            FloatingBubbleService.start(this)
            return
        }
        if (!prefs.getBoolean("floating_bubble_prompted", false)) {
            prefs.edit().putBoolean("floating_bubble_prompted", true).apply()
            requestOverlayPermission()
        }
    }

    private fun requestOverlayPermission() {
        AlertDialog.Builder(this)
            .setTitle("Burbuja de voz flotante")
            .setMessage("Para que la burbuja esté siempre disponible sobre el mapa, la música o cualquier otra app, permite a MCadCarLauncher mostrar ventanas sobre otras aplicaciones.\n\nLa burbuja se activará automáticamente al iniciar el launcher y al reiniciar el equipo.")
            .setPositiveButton("Abrir ajustes") { _, _ ->
                runCatching {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }.onFailure {
                    statusOrToast("Abre Ajustes > Aplicaciones > MCadCarLauncher > Mostrar sobre otras apps")
                }
            }
            .setNegativeButton("Ahora no", null)
            .show()
    }

    private fun enableFloatingBubble(enabled: Boolean) {
        prefs.edit().putBoolean("floating_bubble_enabled", enabled).apply()
        if (!enabled) {
            FloatingBubbleService.stop(this)
            statusOrToast("Burbuja flotante desactivada")
            return
        }
        if (Settings.canDrawOverlays(this)) {
            FloatingBubbleService.start(this)
            statusOrToast("Burbuja flotante activada")
        } else {
            prefs.edit().putBoolean("floating_bubble_prompted", true).apply()
            requestOverlayPermission()
        }
    }

    private fun requestLocationIfNeeded() {
        if (telemetry.hasPermission()) {
            telemetry.start()
            onTelemetryChange()
        } else if (!prefs.getBoolean("location_prompted", false)) {
            prefs.edit().putBoolean("location_prompted", true).apply()
            locationPermissionPending = true
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                710
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    @Suppress("DEPRECATION")
    private fun applyImmersive() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    override fun onInit(code: Int) {
        if (code == TextToSpeech.SUCCESS) {
            ttsReady = true
            val result = tts?.setLanguage(Locale("es", "ES"))
            applyPreferredTtsVoice()
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED)
                statusOrToast("El motor TTS no tiene español instalado")
            pendingSpeech?.let { text ->
                pendingSpeech = null
                runCatching { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mcad-pending") }
            }
        } else {
            ttsReady = false
            statusOrToast("El motor de voz del dispositivo no está disponible")
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(ticker)
        runCatching { unregisterReceiver(voiceReceiver) }
        runCatching { unregisterReceiver(radioCanBusMonitor) }
        runCatching { unregisterReceiver(hiworldMonitor) }
        telemetry.stop()
        speech?.destroy(); speech = null
        runCatching { player?.release() }; player = null
        obd2Client?.disconnect(); obd2Client = null
        ttsReady = false
        pendingSpeech = null
        tts?.stop(); tts?.shutdown(); tts = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ render principal

    private fun desktopName(index: Int): String = when (index) {
        0 -> "Principal"
        1 -> "Multimedia"
        else -> "Vehículo"
    }

    private fun applyThemeToRoot() {
        theme = LauncherThemes.themeFor(prefs, themeIndex)
        loadWallpaperBitmap()
    }

    private fun render() {
        theme = LauncherThemes.themeFor(prefs, themeIndex)
        homeCanvas = null
        mapView = null
        navInfoView = null
        obdDetailView = null
        body = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(theme.bg)
        }

        // Cabecera
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(6), dp(14), dp(4))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "MCAD CARLAUNCHER"
            setTextSizePx(dpF(15f))
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        })
        brand.addView(TextView(this).apply {
            text = "${theme.name.uppercase(Locale("es", "ES"))} · ${desktopName(desktopIndex).uppercase(Locale("es", "ES"))}"
            setTextSizePx(dpF(9f))
            letterSpacing = 0.18f
            setTextColor(theme.accentSoft)
        })
        topRow.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topRow.addView(headerIcon("✎", editMode) { applyEditMode(!editMode) },
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(6) })
        topRow.addView(headerIcon("◉", false) { startVoice() },
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
        headerClock = TextView(this).apply {
            text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            setTextSizePx(dpF(22f))
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }
        topRow.addView(headerClock)
        header.addView(topRow)
        if (statusText.isBlank())
            statusText = "MCAD CARLAUNCHER · ANDROID ${Build.VERSION.RELEASE} · ${theme.name.uppercase(Locale("es", "ES"))}"
        statusView = TextView(this).apply {
            text = statusText
            setTextSizePx(dpF(9.5f))
            letterSpacing = 0.06f
            setTextColor(theme.muted)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, dp(3))
        }
        header.addView(statusView)
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Contenido
        val content = FrameLayout(this)
        if (page == 0) {
            buildHomeContent(content)
        } else {
            val scroll = ScrollView(this).apply { isFillViewport = true }
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(4), dp(14), dp(14))
            }
            body = b
            scroll.addView(b, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            content.addView(scroll, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            when (page) {
                1 -> navigationPage()
                2 -> musicPage()
                3 -> toolsPage()
                4 -> assistantPage()
                else -> settingsPage()
            }
        }
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Navegación inferior
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), dp(4))
            setBackgroundColor(theme.panel)
        }
        val navItems = listOf("⌂\nINICIO", "➤\nMAPA", "♫\nMÚSICA", "◈\nCOCHE", "◉\nVOZ", "⚙\nAJUSTES")
        navItems.forEachIndexed { i, label ->
            val selected = page == i
            val item = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSizePx(dpF(10f))
                setTextColor(if (selected) theme.accent else theme.muted)
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = if (selected) roundedDrawable(
                    Color.argb(42, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)),
                    dpF(10f), dp(1), theme.accent
                ) else null
                setOnClickListener { openPage(i) }
            }
            nav.addView(item, LinearLayout.LayoutParams(0, dp(50), 1f).apply { if (i > 0) marginStart = dp(4) })
        }
        root.addView(nav, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))

        setContentView(root)
        applyImmersive()
        if (page == 1) updateNavInfo()
    }

    private fun headerIcon(symbol: String, active: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = symbol
            gravity = Gravity.CENTER
            setTextSizePx(dpF(17f))
            setTextColor(if (active) theme.onAccent else theme.text)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedDrawable(
                if (active) theme.accent else Color.argb(50, 255, 255, 255),
                dpF(12f), dp(1),
                Color.argb(90, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
            )
            setOnClickListener { onClick() }
        }

    private fun editChip(label: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSizePx(dpF(11f))
            setTextColor(if (selected) theme.onAccent else theme.text)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedDrawable(
                if (selected) theme.accent else Color.argb(70, 255, 255, 255), dpF(10f)
            )
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener { onClick() }
        }

    private fun buildHomeContent(content: FrameLayout) {
        val canvas = HomeCanvasView(this)
        homeCanvas = canvas
        content.addView(canvas, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (!editMode) return
        val bar = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            background = roundedDrawable(
                Color.argb(225, Color.red(theme.panel), Color.green(theme.panel), Color.blue(theme.panel)),
                dpF(16f), dp(1), theme.accent
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        (0..2).forEach { i ->
            row.addView(editChip(desktopName(i), desktopIndex == i) { switchDesktop(i) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(6) })
        }
        row.addView(editChip("＋ Widgets", false) { configureDesktopWidgets() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(6) })
        row.addView(editChip("Fondo", false) { chooseWallpaper() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(6) })
        row.addView(editChip("Apps", false) { chooseFavoriteApps() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(6) })
        row.addView(editChip("Restablecer", false) {
            homeCanvas?.resetDesktopLayout()
            setStatus("Escritorio ${desktopName(desktopIndex)} restablecido")
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginEnd = dp(6) })
        row.addView(editChip("Listo ✓", true) { applyEditMode(false) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        bar.addView(row)
        content.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
        })
    }

    private fun applyEditMode(enabled: Boolean) {
        if (editMode == enabled && (enabled || page == 0)) return
        if (!enabled) homeCanvas?.saveLayout()
        editMode = enabled
        if (page != 0) {
            page = 0
            prefs.edit().putInt("page", 0).apply()
        }
        render()
        setStatus(
            if (enabled) "Modo edición: arrastra o pellizca los widgets; mantén pulsado para más opciones"
            else "Escritorio ${desktopName(desktopIndex)} guardado"
        )
    }

    // ------------------------------------------------------------------ estado

    fun setStatus(text: String) {
        statusText = text
        statusView?.text = text
    }

    private fun statusOrToast(text: String) {
        statusText = text
        val view = statusView
        if (view != null) view.text = text else Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    fun switchDesktop(i: Int) {
        val next = ((i % 3) + 3) % 3
        desktopIndex = next
        page = 0
        prefs.edit().putInt("desktop_index", next).putInt("page", 0).apply()
        mainHandler.post { if (!isFinishing && !isDestroyed) render() }
    }

    fun openPage(n: Int) {
        page = n.coerceIn(0, 5)
        prefs.edit().putInt("page", page).apply()
        mainHandler.post { if (!isFinishing && !isDestroyed) render() }
    }

    // ------------------------------------------------------------------ API usada por HomeCanvasView

    fun openMaps() {
        val launch = packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
        if (launch != null) {
            runCatching { startActivity(launch) }.onFailure { statusOrToast("No se pudo abrir Google Maps") }
        } else {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))
            }.onFailure { statusOrToast("No hay aplicación de mapas instalada") }
        }
    }

    fun openWaze() {
        val launch = packageManager.getLaunchIntentForPackage("com.waze")
        if (launch != null) runCatching { startActivity(launch) }
            .onFailure { statusOrToast("No se pudo abrir Waze") }
        else statusOrToast("Waze no está instalado")
    }

    fun openVehicle() = openPage(3)
    fun openMusic() = openPage(2)

    fun startVoice() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            say("El reconocimiento de voz de Android no está disponible en este dispositivo")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 501)
            return
        }
        if (voiceListening) {
            setStatus("Ya estoy escuchando…")
            return
        }
        try {
            val recognizer = speech ?: SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(createRecognitionListener())
                speech = it
            }
            voiceListening = true
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // Reducen la espera de silencio al terminar de hablar (los reconoce Google).
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 650L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 650L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 700L)
            }
            recognizer.startListening(i)
            setStatus("Escuchando…")
        } catch (e: Exception) {
            voiceListening = false
            discardSpeechRecognizer()
            setStatus("Error de voz: ${e.localizedMessage}")
        }
    }

    private fun createRecognitionListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) { setStatus("Escuchando…") }
        override fun onBeginningOfSpeech() { setStatus("Te escucho") }
        override fun onRmsChanged(r: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() { setStatus("Procesando…") }
        override fun onError(e: Int) {
            voiceListening = false
            when (e) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    setStatus("No te he oído. Pulsa el botón de voz para repetir.")
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    runCatching { speech?.cancel() }
                    setStatus("El reconocedor está ocupado; inténtalo otra vez.")
                }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    setStatus("Sin conexión para reconocer la voz. Revisa la red o usa la escucha offline.")
                else -> {
                    discardSpeechRecognizer()
                    setStatus("No se ha entendido (código $e). Pulsa el botón de voz para repetir.")
                }
            }
        }
        override fun onResults(b: Bundle?) {
            voiceListening = false
            val s = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (s != null) handleCommand(s) else setStatus("Sin resultado de voz")
        }
        override fun onPartialResults(b: Bundle?) {
            val partial = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!partial.isNullOrBlank()) setStatus(partial)
        }
        override fun onEvent(t: Int, b: Bundle?) {}
    }

    private fun discardSpeechRecognizer() {
        voiceListening = false
        val current = speech
        speech = null
        runCatching { current?.destroy() }
    }

    fun showApps() {
        val apps = AppsRepository.availableApps(this)
        if (apps.isEmpty()) { statusOrToast("No se encontraron aplicaciones instaladas"); return }
        val names = apps.map { it.label }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Aplicaciones instaladas").setItems(names) { _, n ->
            launchApp(apps[n])
        }.setNegativeButton("Cerrar", null).show()
    }

    private fun configureDesktopWidgets() {
        val canvas = homeCanvas ?: return
        val specs = HomeCanvasView.WIDGETS
        val present = canvas.currentLayouts().map { it.id }.toSet()
        val checked = BooleanArray(specs.size) { specs[it].id in present }
        AlertDialog.Builder(this)
            .setTitle("Widgets · ${desktopName(desktopIndex)}")
            .setMultiChoiceItems(specs.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Listo") { _, _ ->
                specs.forEachIndexed { index, spec ->
                    val has = canvas.currentLayouts().any { it.id == spec.id }
                    if (checked[index] && !has) canvas.addWidget(spec.id)
                    else if (!checked[index] && has) canvas.removeWidget(spec.id)
                }
                canvas.reloadWidgets()
                setStatus("Widgets actualizados en ${desktopName(desktopIndex)}")
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    fun chooseFavoriteApps() {
        val apps = AppsRepository.availableApps(this)
        if (apps.isEmpty()) { statusOrToast("No hay aplicaciones disponibles"); return }
        val favorites = AppsRepository.favorites(this).map { it.pkg + "/" + it.activity }.toSet()
        val checked = BooleanArray(apps.size) { (apps[it].pkg + "/" + apps[it].activity) in favorites }
        AlertDialog.Builder(this)
            .setTitle("Apps favoritas (máximo 8)")
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Guardar") { _, _ ->
                val chosen = apps.filterIndexed { index, _ -> checked[index] }
                val limited = chosen.take(8)
                AppsRepository.saveFavorites(this, limited)
                homeCanvas?.reloadWidgets()
                if (chosen.size > 8) statusOrToast("Guardadas 8 apps favoritas (el máximo)")
                else if (limited.isEmpty()) statusOrToast("Apps favoritas vacías")
                else statusOrToast("${limited.size} apps favoritas guardadas")
            }
            .setNeutralButton("Restablecer") { _, _ ->
                prefs.edit().remove("apps_favorites_json").apply()
                homeCanvas?.reloadWidgets()
                statusOrToast("Apps favoritas restablecidas")
            }
            .setNegativeButton("Cancelar", null).show()
    }

    fun favoriteApps(): List<AppEntry> = AppsRepository.favorites(this)

    fun launchApp(entry: AppEntry) {
        if (!AppsRepository.launch(this, entry)) statusOrToast("No se pudo abrir ${entry.label}")
    }

    fun openGaugeSettings() {
        val options = listOf(120, 160, 200, 240, 280, 320)
        val labels = options.map { "$it km/h" }.toTypedArray()
        val current = prefs.getInt("gauge_max", 240)
        AlertDialog.Builder(this).setTitle("Escala del velocímetro")
            .setSingleChoiceItems(labels, options.indexOf(current).coerceAtLeast(0)) { d, which ->
                prefs.edit().putInt("gauge_max", options[which]).apply()
                d.dismiss()
                homeCanvas?.reloadWidgets()
                setStatus("Escala del velocímetro: ${options[which]} km/h")
            }
            .setNegativeButton("Cerrar", null).show()
    }

    fun openWeatherSettings() {
        val cities = weather.cities
        val labels = (listOf("GPS · mi ubicación") + cities.map { it.name }).toTypedArray()
        var selected = if (weather.useGps()) 0 else cities.indexOfFirst { it.name == weather.placeName() } + 1
        if (selected !in labels.indices) selected = 1
        AlertDialog.Builder(this).setTitle("Tiempo y temperatura")
            .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
            .setPositiveButton("Aplicar") { _, _ ->
                if (selected == 0) {
                    weather.configure(true, "Mi ubicación", 0.0, 0.0)
                    lastWeatherRequestAt = System.currentTimeMillis()
                    weather.refreshIfNeeded(telemetry.latitude, telemetry.longitude)
                    statusOrToast("Clima configurado por GPS")
                } else {
                    val city = cities[(selected - 1).coerceIn(0, cities.lastIndex)]
                    weather.configure(false, city.name, city.latitude, city.longitude)
                    lastWeatherRequestAt = System.currentTimeMillis()
                    statusOrToast("Clima configurado: ${city.name}")
                }
                homeCanvas?.refreshDynamic()
            }
            .setNeutralButton("Actualizar") { _, _ ->
                lastWeatherRequestAt = System.currentTimeMillis()
                weather.refreshIfNeeded(telemetry.latitude, telemetry.longitude, force = true)
                homeCanvas?.refreshDynamic()
                statusOrToast("Actualizando el tiempo…")
            }
            .setNegativeButton("Cerrar", null).show()
    }

    fun showWidgetMenu(id: String) {
        val spec = HomeCanvasView.widgetSpec(id)
        val options = arrayOf(
            "Configurar", "Mover / redimensionar", "Aumentar tamaño", "Reducir tamaño",
            "Más ancho", "Más estrecho", "Más alto", "Más bajo", "Quitar widget"
        )
        AlertDialog.Builder(this).setTitle(spec.label).setItems(options) { _, which ->
            when (which) {
                0 -> configureWidget(id)
                1 -> applyEditMode(true)
                2 -> homeCanvas?.scaleWidget(id, 1.12f)
                3 -> homeCanvas?.scaleWidget(id, 0.89f)
                4 -> homeCanvas?.resizeWidget(id, 0.05f, 0f)
                5 -> homeCanvas?.resizeWidget(id, -0.05f, 0f)
                6 -> homeCanvas?.resizeWidget(id, 0f, 0.05f)
                7 -> homeCanvas?.resizeWidget(id, 0f, -0.05f)
                8 -> {
                    homeCanvas?.removeWidget(id)
                    setStatus("Widget eliminado: ${spec.label}")
                }
            }
        }.setNegativeButton("Cerrar", null).show()
    }

    private fun configureWidget(id: String) {
        when (id) {
            "speedometer" -> openGaugeSettings()
            "weather" -> openWeatherSettings()
            "apps" -> chooseFavoriteApps()
            "media" -> openMusic()
            "vehicle" -> openVehicle()
            "maintenance" -> openMaintenance()
            "nav", "compass" -> openMaps()
            "satellites" -> openPage(1)
            "battery", "clock", "shortcuts" -> openPage(5)
            "voice" -> startVoice()
            else -> applyEditMode(true)
        }
    }

    fun speedAndSource(): Pair<Float?, String> {
        val gps = telemetry.speedKmh
        if (telemetry.hasRecentFix && gps != null) return gps to "GPS"
        val obd = obdReading.speedKmh
        if (obdConnected && obd != null) return obd.toFloat() to "OBD"
        return null to "GPS"
    }

    fun mediaStatus(): MediaStatus {
        val idx = currentTrack
        if (idx in tracks.indices && player != null) {
            val t = tracks[idx]
            return MediaStatus(t.title, t.artist, player?.isPlaying == true)
        }
        val now = externalMedia.nowPlaying()
        if (now != null) return MediaStatus(now.title, now.artist, now.playing)
        return MediaStatus("Sin reproducción", "Toca para abrir Música", false)
    }

    fun mediaToggle() {
        val p = player
        if (p != null) {
            if (p.isPlaying) { p.pause(); setStatus("Pausa") } else { p.start(); setStatus("Reproduciendo") }
        } else {
            val ext = externalMedia.nowPlaying()
            if (ext != null) statusOrToast(externalMedia.control("toggle"))
            else if (tracks.isNotEmpty()) playAt(0)
            else openPage(2)
        }
        homeCanvas?.refreshDynamic()
    }

    fun mediaNext() {
        val p = player
        if (p != null && tracks.isNotEmpty()) {
            playAt((currentTrack + 1).coerceAtMost(tracks.lastIndex))
            return
        }
        val ext = externalMedia.nowPlaying()
        if (ext != null) statusOrToast(externalMedia.control("next"))
        else if (tracks.isNotEmpty()) playAt(0)
        else openPage(2)
        homeCanvas?.refreshDynamic()
    }

    fun mediaPrev() {
        val p = player
        if (p != null && tracks.isNotEmpty()) {
            playAt((currentTrack - 1).coerceAtLeast(0))
            return
        }
        val ext = externalMedia.nowPlaying()
        if (ext != null) statusOrToast(externalMedia.control("previous"))
        else if (tracks.isNotEmpty()) playAt(0)
        else openPage(2)
        homeCanvas?.refreshDynamic()
    }

    private fun mediaPause() {
        val p = player
        if (p != null) {
            if (p.isPlaying) { p.pause(); setStatus("Pausa") }
        } else {
            val ext = externalMedia.nowPlaying()
            if (ext != null) statusOrToast(externalMedia.control("pause")) else setStatus("Sin reproducción")
        }
        homeCanvas?.refreshDynamic()
    }

    private fun mediaResume() {
        val p = player
        if (p != null) {
            if (!p.isPlaying) p.start()
            setStatus("Reproduciendo")
        } else {
            val ext = externalMedia.nowPlaying()
            if (ext != null) statusOrToast(externalMedia.control("play"))
            else if (tracks.isNotEmpty()) playAt(0)
            else openPage(2)
        }
        homeCanvas?.refreshDynamic()
    }

    fun batteryStatus(): BatteryStatus {
        val battery: Intent? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (battery == null) return BatteryStatus(-1, false)
        val level = battery.getIntExtra("level", -1)
        val scale = battery.getIntExtra("scale", 100).coerceAtLeast(1)
        val percent = if (level >= 0) (level * 100) / scale else -1
        val status = battery.getIntExtra("status", -1)
        val plugged = battery.getIntExtra("plugged", 0)
        val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
            status == android.os.BatteryManager.BATTERY_STATUS_FULL || plugged != 0
        return BatteryStatus(percent, charging)
    }

    fun maintenanceSummary(): Triple<String, String, String> {
        val items = MaintenanceStore.load(this)
        if (items.isEmpty()) return Triple("Sin revisiones", "Añade aceite, filtros, ITV…", "Toca para configurar")
        val km = prefs.getString("vehicle_odometer", null)?.toLongOrNull()
        val overdue = items.firstOrNull { it.dueKm != null && km != null && km >= it.dueKm }
        if (overdue != null) return Triple(overdue.name, "VENCIDO", "Km actual: $km")
        val next = items.filter { it.dueKm != null && km != null }.minByOrNull { it.dueKm ?: Long.MAX_VALUE }
        if (next != null) {
            val remaining = (next.dueKm ?: 0L) - (km ?: 0L)
            return Triple(next.name, "Faltan $remaining km", "Km actual: $km")
        }
        val latest = items.last()
        val due = latest.dueDate?.takeIf { it.isNotBlank() } ?: latest.dueKm?.let { "$it km" } ?: "sin programar"
        val last = latest.lastKm?.let { "Última: $it km" } ?: "Última: ${latest.lastDate.ifBlank { "sin fecha" }}"
        return Triple(latest.name, "Próxima: $due", last)
    }

    fun cardinal(deg: Float): String {
        val normalized = ((deg % 360f) + 360f) % 360f
        val dirs = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        return dirs[((normalized + 22.5f) / 45f).toInt() % 8]
    }

    // ------------------------------------------------------------------ telemetría, clima y avisos

    private fun onTelemetryChange() {
        homeCanvas?.refreshDynamic()
        updateNavInfo()
        val lat = telemetry.latitude
        val lon = telemetry.longitude
        if (lat == null || lon == null) return
        mapView?.setLocation(lat, lon)
        val now = System.currentTimeMillis()
        val interval = if (weather.data == null) 60_000L else 10 * 60_000L
        if (now - lastWeatherRequestAt > interval) {
            lastWeatherRequestAt = now
            weather.refreshIfNeeded(lat, lon)
        }
        val nearest = roadAlerts.nearest(lat, lon, 500.0)
        if (nearest == null) {
            lastRoadAlert = ""
        } else {
            val (alert, meters) = nearest
            val key = "${alert.name}:${alert.latitude}:${alert.longitude}"
            if (key != lastRoadAlert) {
                lastRoadAlert = key
                val category = when {
                    "bump" in alert.type || "baden" in alert.type || "resalto" in alert.type -> "Resalto"
                    "speed" in alert.type || "radar" in alert.type -> "Aviso de velocidad"
                    else -> "Peligro en carretera"
                }
                say("$category a ${meters.toInt()} metros. ${alert.name}")
            }
        }
    }

    private fun satelliteSummary(): String {
        val t = telemetry
        return when {
            !t.hasPermission() -> "Sin permiso de ubicación"
            !t.gpsEnabled -> "GPS desactivado en el sistema"
            t.hasRecentFix -> {
                val acc = t.accuracyM?.let { String.format(Locale.getDefault(), "±%.0f m", it) } ?: "precisión —"
                val kmh = t.speedKmh?.let { String.format(Locale.getDefault(), "%.0f km/h", it) } ?: "velocidad —"
                val hd = t.headingDeg?.let { "${cardinal(it)} ${it.roundToInt()}°" } ?: "rumbo —"
                val lat = t.latitude ?: 0.0
                val lon = t.longitude ?: 0.0
                "Satélites en uso/visibles: ${t.satellitesUsed}/${t.satellitesInView}\n" +
                    "Fix hace ${t.fixAgeSeconds().coerceAtLeast(0)} s · $acc · $kmh · $hd\n" +
                    String.format(Locale.getDefault(), "%.5f, %.5f", lat, lon)
            }
            else -> "Satélites en uso/visibles: ${t.satellitesUsed}/${t.satellitesInView}\nBuscando señal GPS…"
        }
    }

    private fun updateNavInfo() {
        navInfoView?.text = satelliteSummary()
    }

    // ------------------------------------------------------------------ páginas

    private fun section(title: String, subtitle: String? = null) {
        val b = body ?: return
        b.addView(TextView(this).apply {
            text = title.uppercase(Locale("es", "ES"))
            textSize = 11f
            letterSpacing = 0.13f
            setTextColor(theme.accentSoft)
            setPadding(dp(2), dp(14), 0, dp(4))
            typeface = Typeface.DEFAULT_BOLD
        })
        if (subtitle != null) b.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(theme.muted)
            setPadding(dp(2), 0, 0, dp(8))
        })
    }

    private fun card(title: String, detail: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = cardBackground(theme, prefs.getInt("panel_opacity", 92))
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(theme.text)
            typeface = Typeface.DEFAULT_BOLD
        })
        box.addView(TextView(this).apply {
            text = detail
            textSize = 11f
            setTextColor(theme.muted)
            setPadding(0, dp(5), 0, 0)
        })
        return box
    }

    private fun addCard(title: String, detail: String): LinearLayout {
        val c = card(title, detail)
        body?.addView(c, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })
        return c
    }

    private fun styledButton(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 11f
            setTextColor(theme.onAccent)
            backgroundTintList = ColorStateList.valueOf(theme.accent)
            setOnClickListener { onClick() }
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), 0, dp(10), 0)
        }

    private fun addButton(text: String, onClick: () -> Unit) {
        body?.addView(styledButton(text, onClick), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
        ).apply { bottomMargin = dp(7) })
    }

    private fun addRow(vararg items: Pair<String, () -> Unit>) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        items.forEachIndexed { i, (label, action) ->
            row.addView(styledButton(label, action), LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                if (i > 0) marginStart = dp(6)
            })
        }
        body?.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(7) })
    }

    private fun navigationPage() {
        section("Navegación", "Mapa offline MBTiles, GPS, satélites y avisos locales de carretera")
        addCard("Mapa sin conexión", "Importa un archivo raster MBTiles descargado previamente. El mapa se dibuja desde el almacenamiento local y no necesita datos móviles.")
        val map = OfflineMapView(this).apply {
            setBackgroundColor(Color.rgb(28, 38, 42))
            val savedMap = File(filesDir, "offline-map.mbtiles")
            if (savedMap.exists()) openMbTiles(savedMap.absolutePath)
        }
        mapView = map
        val lat = telemetry.latitude
        val lon = telemetry.longitude
        if (lat != null && lon != null) map.setLocation(lat, lon)
        body?.addView(map, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(240)
        ).apply { bottomMargin = dp(8) })
        addRow("IMPORTAR MBTILES" to { pickMbTiles() }, "CENTRAR GPS" to { startMapGps() })
        addRow("− ZOOM" to { mapView?.zoomBy(-1) }, "+ ZOOM" to { mapView?.zoomBy(1) })

        section("Satélites GPS", "Señal GNSS real del dispositivo; no se simulan datos")
        val satCard = addCard("GPS · Satélites", satelliteSummary())
        navInfoView = satCard.getChildAt(1) as? TextView

        section("Avisos de carretera", "Avisos locales de proximidad (radio de 500 m)")
        addCard("Avisos importados", "${roadAlerts.count()} puntos importados. Admite GeoJSON con geometrías Point y propiedades name/type o category.")
        addButton("IMPORTAR AVISOS GEOJSON") { pickRoadAlerts() }
        addRow("ABRIR GOOGLE MAPS" to { openMaps(); say("Abriendo navegación") }, "ABRIR WAZE" to { openWaze() })
        addCard("Alcance de esta versión", "Visor offline de cartografía raster y avisos de proximidad mediante GPS. No calcula rutas giro a giro sin conexión ni incluye mapas comerciales precargados.")
    }

    private fun musicPage() {
        section("Centro multimedia", "Biblioteca local, archivos USB y control de reproducción")
        val st = mediaStatus()
        addCard("REPRODUCIENDO AHORA", "${st.title}\n${st.artist}")
        addRow("⟲ ESCANEAR" to { requestMusic() }, "USB / ARCHIVOS" to { pickAudioFiles() })
        addRow("◀ ANTERIOR" to { mediaPrev() }, "▶ / ❚❚" to { mediaToggle() }, "▶▶ SIGUIENTE" to { mediaNext() })
        section("Biblioteca", "${tracks.size} pistas disponibles")
        if (tracks.isEmpty()) {
            addCard("Biblioteca vacía", "Escanea el almacenamiento o selecciona archivos de una unidad USB para empezar.")
        } else {
            tracks.take(80).forEachIndexed { i, t ->
                val rowTrack = card(t.title, t.artist)
                rowTrack.setOnClickListener { playAt(i) }
                body?.addView(rowTrack, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) })
            }
            if (tracks.size > 80) addCard("Biblioteca extensa", "Se muestran las primeras 80 pistas; usa los controles para avanzar por el resto.")
        }
        section("Control de aplicaciones externas", externalMedia.description())
        addRow(
            "ANTERIOR" to { statusOrToast(externalMedia.control("previous")); homeCanvas?.refreshDynamic(); if (page == 2) render() },
            "PLAY" to { statusOrToast(externalMedia.control("play")); homeCanvas?.refreshDynamic(); if (page == 2) render() },
            "PAUSA" to { statusOrToast(externalMedia.control("pause")); homeCanvas?.refreshDynamic(); if (page == 2) render() },
            "SIGUIENTE" to { statusOrToast(externalMedia.control("next")); homeCanvas?.refreshDynamic(); if (page == 2) render() }
        )
        addButton("AUTORIZAR CONTROL MULTIMEDIA") { requestMediaSessionAccess() }
        addCard("Compatibilidad", "Controla apps que publiquen una MediaSession Android (por ejemplo Spotify o reproductores compatibles). No puede controlar una app que no exponga sesión multimedia.")
    }

    private fun obdCurrentText(): String {
        if (!obdConnected) return "Sin conexión. Empareja un adaptador ELM327 Bluetooth para consultar parámetros reales del vehículo."
        val r = obdReading
        return "Conectado. RPM ${r.rpm ?: "—"} · Refrigerante ${r.coolantC?.let { "$it °C" } ?: "—"} · Velocidad ${r.speedKmh?.let { "$it km/h" } ?: "—"} · Combustible ${r.fuelPercent?.let { "$it %" } ?: "—"} · ${r.volts?.let { String.format(Locale.getDefault(), "%.1f V", it) } ?: "—"}"
    }

    private fun updateObdDetail() {
        obdDetailView?.text = obdCurrentText()
    }

    private fun toolsPage() {
        val active = CanBusProfiles.load(this)
        val protocol = CanBusProfiles.protocols.firstOrNull { it.code == active.protocolCode }?.label ?: "Protocolo ${active.protocolCode}"
        section("Centro del vehículo", "Diagnóstico, telemetría OBD2 y mantenimiento")
        addCard("PERFIL OBD2 / ELM327 ACTIVO", "${active.name}\n${active.make} ${active.model} ${active.year}\n$protocol")
        val obdCard = addCard("OBD2 EXTERNO · ELM327", obdCurrentText())
        obdDetailView = obdCard.getChildAt(1) as? TextView
        addButton("CONECTAR / DIAGNOSTICAR OBD2") { diagnostic() }

        section("CANBUS integrado de la radio", "Detección pasiva de la plataforma y del decodificador CANBUS")
        addCard("CANBUS DE LA RADIO", (radioInfo ?: RadioCanBusDetector.detect(this)).summary() + "\n\n" + radioCanBusSnapshot.describe())
        addCard("HIWORLD · ESCUCHA PASIVA", hiworldSnapshot.summary() + "\n\nLas acciones recibidas se muestran con sus extras originales. Los nombres de acciones candidatas deben confirmarse en este firmware.")
        addRow(
            "ACTUALIZAR HIWORLD" to { statusOrToast(hiworldSnapshot.summary()) },
            "REDETECTAR CANBUS" to { radioInfo = RadioCanBusDetector.detect(this@MainActivity); detectRadioCanBus() }
        )
        addButton("ABRIR CONFIGURACIÓN CANBUS DE FÁBRICA") { openFactoryCanBusSettings() }
        addRow("MONITOR CAN ON" to { setCanBusTrace(true) }, "MONITOR CAN OFF" to { setCanBusTrace(false) })
        addRow("CONFIGURAR PERFIL" to { canbusSettings() }, "PERFILES" to { selectCanbusProfile() })
        addRow("IMPORTAR PERFIL" to { importCanbusProfile() }, "EXPORTAR PERFIL" to { exportCanbusProfile() })
        addButton("MANTENIMIENTO Y REVISIONES") { openMaintenance() }
        addCard("Compatibilidad", "Los perfiles ELM327 configuran únicamente OBD-II externo. La lectura Hiworld es pasiva: se muestran los broadcasts recibidos y sus campos originales. Las acciones candidatas y los nombres de señales no se dan por confirmados hasta recibir datos reales de tu firmware.")
    }

    private fun assistantPage() {
        section("Asistente de voz", "Control manos libres · Español")
        val orb = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(22), dp(16), dp(22))
            background = roundedDrawable(Color.argb(200, Color.red(theme.panel), Color.green(theme.panel), Color.blue(theme.panel)),
                dpF(22f), dp(2), theme.accent)
            setOnClickListener { startVoice() }
        }
        orb.addView(TextView(this).apply {
            text = "◉"
            textSize = 58f
            gravity = Gravity.CENTER
            setTextColor(theme.accent)
        })
        orb.addView(TextView(this).apply {
            text = "HOLA, COCHE"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(theme.text)
            typeface = Typeface.DEFAULT_BOLD
        })
        orb.addView(TextView(this).apply {
            text = "Pulsa para hablar"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(theme.muted)
        })
        body?.addView(orb, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })
        addButton("🎙  HABLAR AHORA") { startVoice() }

        val modelPath = getSharedPreferences(VoskWakeService.PREFS_VOICE, MODE_PRIVATE).getString("model_path", null)
        val modelReady = modelPath != null && File(modelPath, "conf/model.conf").exists() && File(modelPath, "am/final.mdl").exists()
        addCard("Reconocimiento offline propio", if (modelReady)
            "Modelo español Vosk instalado. La escucha continua usa un servicio en primer plano y muestra una notificación persistente."
        else
            "El modelo español se está copiando al almacenamiento privado. Espera a que aparezca el aviso de instalación antes de activar la escucha.")
        val voiceCount = tts?.voices?.count { it.locale.language == "es" } ?: 0
        addCard("Voces de salida en español", "$voiceCount voces españolas detectadas en el motor TTS del dispositivo. La selección masculina/femenina solo aparece si el motor identifica una voz de ese tipo; no se simula una voz que no esté instalada.")
        addButton("REINSTALAR / IMPORTAR MODELO ESPAÑOL OFFLINE") { importVoskModel() }
        addCard("Modelo incluido", "El modelo Vosk small-es-0.42 se copia automáticamente al almacenamiento privado en el primer inicio. La primera copia puede tardar y requiere espacio libre.")
        addRow(
            "ESCUCHA CONTINUA ON" to { startVoskWake(); setStatus("Iniciando escucha continua offline…") },
            "ESCUCHA CONTINUA OFF" to { stopVoskWake() }
        )
        section("Comandos disponibles")
        addCard("Navegación", "«Abre navegación» · «Abre Waze» · «Mapa offline» · «Satélites»")
        addCard("Multimedia", "«Abre música» · «Pausa» · «Reanuda» · «Siguiente» · «Anterior» · «Sube el volumen»")
        addCard("Vehículo", "«Diagnóstico» · «Mantenimiento» · «Configurar CANBUS» · «Clima» · «Velocímetro»")
        addCard("Apariencia", "«Tema Simpsons» · «Tema montaña» · «Tema ciudad» · «Tema piezas» · «Tema femenino» · «Tema personalizable» · «Cambia tema» · «Cambiar fondo»")
        addCard("Escritorios", "«Escritorio uno» · «Escritorio dos» · «Escritorio tres» · «Editar escritorio» · «Siguiente escritorio»")
        addCard("Aplicaciones y sistema", "«Abre seguido del nombre de una app» · «Aplicaciones» · «Batería» · «Hora» · «Subir brillo» · «Ayuda»")
        addCard("Configuración de voz", "Asistente: ${prefs.getString("assistant_name", "Coche")} · Activación: ${prefs.getString("wake_phrase", "Hola, coche")} · Voz: ${prefs.getString("voice_gender", "Automática")} · Estilo: ${prefs.getString("voice_style", "Neutra")}")
        addButton("PERSONALIZAR ASISTENTE Y COMANDOS") { voiceSettings() }
    }

    private fun settingsPage() {
        section("Personalización", "Configura el aspecto y el comportamiento del launcher")
        addCard("Apariencia actual", "${theme.name} · ${theme.tagline}")
        addRow("TEMA" to { chooseTheme() }, "COLOR DE ACENTO" to { chooseCustomAccent() })
        addRow("FONDO / FOTO" to { chooseWallpaper() }, "ESCALA VELOCÍMETRO" to { openGaugeSettings() })
        addRow("OPACIDAD PANELES" to { openOpacitySettings() }, "CLIMA" to { openWeatherSettings() })
        addRow(
            "APPS FAVORITAS" to { chooseFavoriteApps() },
            "ESCRITORIOS Y WIDGETS" to {
                page = 0
                editMode = true
                prefs.edit().putInt("page", 0).apply()
                render()
                setStatus("Modo edición activado")
            }
        )
        addButton("RESTABLECER LOS 3 ESCRITORIOS") {
            prefs.edit().remove(HomeCanvasView.layoutKey(0)).remove(HomeCanvasView.layoutKey(1))
                .remove(HomeCanvasView.layoutKey(2)).apply()
            homeCanvas?.reloadWidgets()
            statusOrToast("Los tres escritorios han vuelto a su diseño original")
        }

        section("Sistema")
        addCard("CANBUS DE FÁBRICA", (radioInfo ?: RadioCanBusDetector.detect(this)).summary() + "\n\n" + radioCanBusSnapshot.describe())
        addButton("DETECTAR CANBUS DE LA RADIO") { radioInfo = RadioCanBusDetector.detect(this@MainActivity); detectRadioCanBus() }
        addButton("ABRIR CONFIGURACIÓN CANBUS ORIGINAL") { openFactoryCanBusSettings() }
        addRow("MONITOR CAN ON" to { setCanBusTrace(true) }, "MONITOR CAN OFF" to { setCanBusTrace(false) })
        addRow("PERFILES OBD2" to { canbusSettings() }, "APLICACIONES" to { showApps() })
        addRow(
            "BURBUJA FLOTANTE ON" to { enableFloatingBubble(true) },
            "BURBUJA FLOTANTE OFF" to { enableFloatingBubble(false) }
        )
        addButton("PERMISO PARA MOSTRAR SOBRE OTRAS APPS") { requestOverlayPermission() }
        addCard("Burbuja flotante", "Se inicia automáticamente con el launcher y tras reiniciar el equipo. Toca la burbuja para hablar; mantén pulsada para abrir MCadCarLauncher. Requiere el permiso «Mostrar sobre otras aplicaciones».")
        addButton("AJUSTES ANDROID") {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                .onFailure { statusOrToast("No se pudo abrir Ajustes de Android") }
        }
        addCard("Información de la aplicación", "MCadCarLauncher 1.0.2 · MCad · Android 8.0 o superior\nDiseño adaptado a pantallas de radio Android. Launcher alternativo (HOME) con escritorio libre, temas, voz offline, GPS y OBD2.")
    }

    private fun openOpacitySettings() {
        val options = listOf(60, 75, 85, 92, 100)
        val labels = options.map { "$it %" }.toTypedArray()
        val current = prefs.getInt("panel_opacity", 92)
        AlertDialog.Builder(this).setTitle("Opacidad de los paneles")
            .setSingleChoiceItems(labels, options.indexOf(current).coerceAtLeast(0)) { d, which ->
                prefs.edit().putInt("panel_opacity", options[which]).apply()
                d.dismiss()
                homeCanvas?.reloadWidgets()
                setStatus("Opacidad de paneles: ${options[which]} %")
            }
            .setNegativeButton("Cerrar", null).show()
    }

    // ------------------------------------------------------------------ mapas offline y avisos

    private fun pickMbTiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        startActivityForResult(intent, 708)
    }

    private fun pickRoadAlerts() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        startActivityForResult(intent, 709)
    }

    private fun importMbTiles(uri: Uri) {
        try {
            val file = File(filesDir, "offline-map.mbtiles")
            contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
            val opened = mapView?.openMbTiles(file.absolutePath) == true
            if (opened) statusOrToast("MBTiles raster importado (${file.length() / 1024 / 1024} MB)")
            else statusOrToast("Archivo no compatible: se requiere MBTiles raster con tabla tiles y teselas PNG/JPEG/WebP")
            mapView?.invalidate()
        } catch (e: Exception) {
            statusOrToast("No se pudo importar MBTiles: ${e.localizedMessage}")
        }
    }

    private fun importRoadAlerts(uri: Uri) {
        try {
            val raw = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val count = roadAlerts.importGeoJson(raw)
            statusOrToast("$count avisos de carretera importados")
            if (page == 1) render()
        } catch (e: Exception) {
            statusOrToast("GeoJSON no válido: ${e.localizedMessage}")
        }
    }

    private fun startMapGps() {
        if (!telemetry.hasPermission()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                710
            )
            return
        }
        telemetry.start()
        onTelemetryChange()
        statusOrToast("GPS activo para mapa, clima y avisos de proximidad")
    }

    // ------------------------------------------------------------------ música local

    private fun requestMusic() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(permission), 701)
        } else {
            scanMusic()
        }
    }

    private fun scanMusic() {
        tracks.clear()
        try {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST
            )
            contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                "${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val uri = Uri.withAppendedPath(collection, id.toString())
                    tracks.add(Track(c.getString(titleCol) ?: "Sin título", c.getString(artistCol) ?: "Artista desconocido", uri))
                }
            }
            statusOrToast("${tracks.size} pistas encontradas")
            if (page == 2) render()
        } catch (e: Exception) {
            statusOrToast("No se pudo leer la biblioteca: ${e.localizedMessage}")
        }
    }

    private fun pickAudioFiles() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(i, 702)
    }

    private fun playAt(index: Int) {
        if (index !in tracks.indices) { statusOrToast("No hay pista seleccionada"); return }
        try {
            player?.release()
            currentTrack = index
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, tracks[index].uri)
                setOnCompletionListener {
                    if (currentTrack < tracks.lastIndex) playAt(currentTrack + 1)
                    else setStatus("Fin de la biblioteca")
                    homeCanvas?.refreshDynamic()
                }
                prepare()
                start()
            }
            setStatus("Reproduciendo: ${tracks[index].title}")
            say("Reproduciendo ${tracks[index].title}")
            homeCanvas?.refreshDynamic()
            if (page == 2) render()
        } catch (e: Exception) {
            statusOrToast("No se pudo reproducir: ${e.localizedMessage}")
        }
    }

    private fun togglePlayback() {
        val p = player
        if (p == null) {
            if (tracks.isNotEmpty()) playAt(0) else statusOrToast("Carga primero la biblioteca")
            return
        }
        if (p.isPlaying) { p.pause(); setStatus("Pausa") } else { p.start(); setStatus("Reproduciendo") }
        homeCanvas?.refreshDynamic()
        if (page == 2) render()
    }

    // ------------------------------------------------------------------ temas y fondo

    private fun chooseTheme() {
        val themes = LauncherThemes.all()
        AlertDialog.Builder(this).setTitle("Seleccionar tema")
            .setSingleChoiceItems(themes.map { "${it.name} · ${it.tagline}" }.toTypedArray(), themeIndex) { d, n ->
                d.dismiss()
                applyTheme(n)
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun cycleTheme() {
        applyTheme((themeIndex + 1) % 6)
    }

    private fun applyTheme(n: Int) {
        themeIndex = n.coerceIn(0, 5)
        prefs.edit().putInt("theme", themeIndex).apply()
        theme = LauncherThemes.themeFor(prefs, themeIndex)
        loadWallpaperBitmap()
        say("Tema ${theme.name} activado")
        render()
    }

    private fun chooseCustomAccent() {
        val colors = LauncherThemes.colorOptions()
        AlertDialog.Builder(this).setTitle("Color de acento")
            .setItems(colors.keys.toTypedArray()) { _, which ->
                prefs.edit().putInt("custom_accent", colors.values.elementAt(which)).apply()
                applyTheme(if (themeIndex == 5) 5 else themeIndex)
                statusOrToast("Color de acento actualizado")
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun chooseWallpaper() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }
        startActivityForResult(i, 601)
    }

    private fun loadWallpaperBitmap() {
        wallpaperBitmap = null
        val value = prefs.getString("wallpaper_uri_${theme.id}", null)
            ?: prefs.getString("wallpaper_uri", null) ?: return
        try {
            val uri = Uri.parse(value)
            val dm = resources.displayMetrics
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            val targetW = maxOf(dm.widthPixels, 1280)
            val targetH = maxOf(dm.heightPixels, 720)
            while (bounds.outWidth / sample > targetW * 2 || bounds.outHeight / sample > targetH * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            wallpaperBitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: Exception) {
            wallpaperBitmap = null
        }
    }

    // ------------------------------------------------------------------ voz offline (Vosk)

    private fun voicePrefs(): SharedPreferences = getSharedPreferences(VoskWakeService.PREFS_VOICE, MODE_PRIVATE)

    private fun ensureBundledVoskModel() {
        val vp = voicePrefs()
        val target = File(filesDir, "vosk-model-small-es-0.42")
        if (File(target, "conf/model.conf").exists() && File(target, "am/final.mdl").exists()) {
            vp.edit().putString("model_path", target.absolutePath).apply()
            return
        }
        Thread {
            try {
                copyAssetDirectory("vosk-model-small-es-0.42", target)
                require(File(target, "conf/model.conf").exists() && File(target, "am/final.mdl").exists()) {
                    "El modelo Vosk incluido está incompleto"
                }
                vp.edit().putString("model_path", target.absolutePath).apply()
                runOnUiThread {
                    statusOrToast("Modelo español Vosk instalado y listo para uso offline")
                    if (page == 4) render()
                }
            } catch (e: Exception) {
                runOnUiThread { statusOrToast("No se pudo instalar el modelo Vosk incluido: ${e.localizedMessage}") }
            }
        }.start()
    }

    private fun copyAssetDirectory(assetPath: String, destination: File) {
        val children = assets.list(assetPath) ?: emptyArray()
        if (children.isEmpty()) {
            // Los archivos grandes del modelo se guardan comprimidos (.gz) en assets y se
            // descomprimen al copiarlos al almacenamiento privado para reducir el tamaño del APK.
            val gzipped = assetPath.endsWith(".gz")
            val target = if (gzipped) File(destination.parentFile, destination.name.removeSuffix(".gz")) else destination
            target.parentFile?.mkdirs()
            assets.open(assetPath).use { raw ->
                val source: java.io.InputStream = if (gzipped) java.util.zip.GZIPInputStream(raw) else raw
                source.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        } else {
            destination.mkdirs()
            children.forEach { child -> copyAssetDirectory("$assetPath/$child", File(destination, child)) }
        }
    }

    private fun importVoskModel() {
        stopVoskWake()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "application/zip" }
        startActivityForResult(intent, 706)
    }

    private fun extractVoskModel(uri: Uri) {
        try {
            val target = File(filesDir, "vosk-es-model")
            if (target.exists()) target.deleteRecursively()
            target.mkdirs()
            var entries = 0
            var totalBytes = 0L
            contentResolver.openInputStream(uri)!!.use { input ->
                ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/')
                        require(!name.startsWith("/") && !name.split('/').contains("..")) { "Ruta no válida en ZIP" }
                        val out = File(target, name)
                        if (entry.isDirectory) out.mkdirs() else {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { output ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read < 0) break
                                    totalBytes += read
                                    require(totalBytes <= 300L * 1024L * 1024L) { "El modelo supera el límite de 300 MB" }
                                    output.write(buffer, 0, read)
                                }
                            }
                            entries++
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            val modelRoot = if (File(target, "conf").exists()) target
                else target.listFiles()?.firstOrNull { it.isDirectory && File(it, "conf").exists() }
                    ?: error("No se encuentra la carpeta conf del modelo Vosk")
            require(File(modelRoot, "am").exists() || File(modelRoot, "graph").exists()) { "El ZIP no parece un modelo Vosk válido" }
            voicePrefs().edit().putString("model_path", modelRoot.absolutePath).apply()
            statusOrToast("Modelo offline importado ($entries archivos)")
            if (page == 4) render()
        } catch (e: Exception) {
            statusOrToast("No se pudo importar el modelo: ${e.localizedMessage}")
        }
    }

    private fun startVoskWake() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 707)
            return
        }
        val model = voicePrefs().getString("model_path", null)
        if (model.isNullOrBlank() || !File(model, "conf").exists()) {
            statusOrToast("El modelo Vosk español aún se está instalando o falta; espera o impórtalo desde Voz")
            return
        }
        val intent = Intent(this, VoskWakeService::class.java)
            .putExtra(VoskWakeService.EXTRA_WAKE, prefs.getString("wake_phrase", "Hola, coche"))
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            statusOrToast("Iniciando escucha offline…")
        } catch (e: Exception) {
            statusOrToast("Android ha bloqueado el micrófono: ${e.localizedMessage}")
        }
    }

    private fun stopVoskWake() {
        stopService(Intent(this, VoskWakeService::class.java))
        if (continuousListening) {
            continuousListening = false
            homeCanvas?.reloadWidgets()
        }
        statusOrToast("Escucha continua detenida")
    }

    // ------------------------------------------------------------------ ajustes de voz

    private fun voiceSettings() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(4)) }
        fun field(hintText: String, key: String, default: String) = EditText(this).apply {
            hint = hintText; setText(prefs.getString(key, default)); textSize = 14f
        }
        val assistantName = field("Nombre del asistente", "assistant_name", "Coche")
        val wake = field("Frase de activación", "wake_phrase", "Hola, coche")
        val genderOptions = listOf("Automática", "Femenina", "Masculina")
        val gender = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, genderOptions)
            setSelection(genderOptions.indexOf(prefs.getString("voice_gender", "Automática")).coerceAtLeast(0))
        }
        val styleOptions = listOf("Neutra", "Cercana", "Seria", "Deportiva", "Divertida")
        val style = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, styleOptions)
            setSelection(styleOptions.indexOf(prefs.getString("voice_style", "Neutra")).coerceAtLeast(0))
        }
        val commands = EditText(this).apply {
            hint = "frase = acción\nEjemplo: pon música = música\nUna regla por línea"
            setText(prefs.getString("voice_custom_commands", "")); minLines = 4; textSize = 12f
        }
        val spanishVoices = (tts?.voices ?: emptySet()).filter { it.locale.language == "es" }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
        val voiceLabels = if (spanishVoices.isEmpty()) listOf("No hay voces españolas instaladas en el motor TTS")
        else spanishVoices.map { "${it.name} (${it.locale.displayName})" }
        val voicePicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, voiceLabels)
            val saved = prefs.getString("voice_name", null)
            val index = spanishVoices.indexOfFirst { it.name == saved }
            if (index >= 0) setSelection(index)
        }
        panel.addView(TextView(this).apply { text = "NOMBRE"; setTextColor(Color.LTGRAY) }); panel.addView(assistantName)
        panel.addView(TextView(this).apply { text = "FRASE DE ACTIVACIÓN"; setTextColor(Color.LTGRAY) }); panel.addView(wake)
        panel.addView(TextView(this).apply { text = "VOZ ESPAÑOLA DISPONIBLE EN EL MOTOR TTS"; setTextColor(Color.LTGRAY) }); panel.addView(gender)
        panel.addView(TextView(this).apply { text = "VOZ TTS ESPAÑOLA INSTALADA"; setTextColor(Color.LTGRAY) }); panel.addView(voicePicker)
        panel.addView(TextView(this).apply { text = "PERSONALIDAD"; setTextColor(Color.LTGRAY) }); panel.addView(style)
        panel.addView(TextView(this).apply { text = "COMANDOS PERSONALIZADOS"; setTextColor(Color.LTGRAY) }); panel.addView(commands)
        AlertDialog.Builder(this).setTitle("Configurar asistente propio")
            .setView(ScrollView(this).apply { addView(panel) })
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putString("assistant_name", assistantName.text.toString().ifBlank { "Coche" })
                    .putString("wake_phrase", wake.text.toString().ifBlank { "Hola, coche" })
                    .putString("voice_gender", gender.selectedItem.toString())
                    .putString("voice_style", style.selectedItem.toString())
                    .putString("voice_name",
                        if (gender.selectedItem.toString() == "Automática")
                            spanishVoices.getOrNull(voicePicker.selectedItemPosition)?.name ?: ""
                        else "")
                    .putString("voice_custom_commands", commands.text.toString()).apply()
                applyPreferredTtsVoice()
                homeCanvas?.reloadWidgets()
                if (page == 4) render()
                statusOrToast("Asistente actualizado")
            }.setNeutralButton("Probar voz") { _, _ ->
                val selectedVoice = if (gender.selectedItem.toString() == "Automática") {
                    spanishVoices.getOrNull(voicePicker.selectedItemPosition)
                } else {
                    val wanted = gender.selectedItem.toString()
                    spanishVoices.firstOrNull {
                        val n = it.name.lowercase(Locale.ROOT)
                        if (wanted == "Femenina") n.contains("female") || n.contains("woman") || n.contains("fem")
                        else (n.contains("male") && !n.contains("female")) ||
                            (n.contains("man") && !n.contains("woman")) || n.contains("masc")
                    }
                }
                if (gender.selectedItem.toString() != "Automática" && selectedVoice == null) {
                    Toast.makeText(this, "No hay una voz ${gender.selectedItem.toString().lowercase(Locale.ROOT)} identificable en el motor TTS instalado. Instala otra voz española en Android.", Toast.LENGTH_LONG).show()
                } else {
                    selectedVoice?.let { tts?.voice = it }
                    say("Hola, soy ${assistantName.text}. Estoy preparada.")
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun applyPreferredTtsVoice() {
        val engine = tts ?: return
        val voices = engine.voices?.filter { it.locale.language == "es" } ?: emptyList()
        val savedName = prefs.getString("voice_name", "") ?: ""
        val exact = voices.firstOrNull { it.name == savedName }
        val wanted = prefs.getString("voice_gender", "Automática") ?: "Automática"
        val genderMatch = when (wanted) {
            "Femenina" -> voices.firstOrNull { it.name.contains("female", true) || it.name.contains("woman", true) || it.name.contains("fem", true) }
            "Masculina" -> voices.firstOrNull {
                val n = it.name.lowercase(Locale.ROOT)
                (n.contains("male") && !n.contains("female")) ||
                    (n.contains("man") && !n.contains("woman")) || n.contains("masc")
            }
            else -> null
        }
        val selected = exact ?: genderMatch ?: if (wanted == "Automática") voices.firstOrNull() else null
        if (selected != null) {
            engine.voice = selected
            prefs.edit().putString("voice_name", selected.name).apply()
        } else if (voices.isEmpty()) {
            statusOrToast("El motor TTS no ofrece voces españolas instaladas. Instala datos de voz es-ES en Android.")
        } else {
            statusOrToast("No se ha encontrado una voz ${wanted.lowercase(Locale.ROOT)}. Elige Automática o instala otra voz española.")
        }
    }

    // ------------------------------------------------------------------ CANBUS / OBD2

    private fun detectRadioCanBus() {
        radioInfo = RadioCanBusDetector.detect(this)
        val report = radioInfo!!.summary()
        AlertDialog.Builder(this).setTitle("Identificación del CANBUS integrado")
            .setMessage(report + "\n\nLa detección de plataforma y del paquete no lee las tramas del vehículo. Para eso se necesita la interfaz propietaria del decodificador/MCU de este firmware.")
            .setPositiveButton("Aceptar", null).show()
    }

    private fun setCanBusTrace(enabled: Boolean) {
        val receivers = listOf("com.xygala.canbus", "com.kyhero.car.myhost", "com.kyhero.car.myhost2")
        runCatching {
            receivers.forEach { pkg ->
                sendBroadcast(Intent("com.xygala.canbus.printdata").setPackage(pkg).putExtra("isStart", enabled))
            }
        }.onSuccess {
            statusOrToast(if (enabled) "Solicitud de monitor CAN enviada a los componentes XY-AUTO visibles" else "Solicitud de parada del monitor CAN enviada")
        }.onFailure { statusOrToast("No se pudo solicitar el monitor CAN: ${it.localizedMessage}") }
    }

    private fun openFactoryCanBusSettings() {
        val launch = packageManager.getLaunchIntentForPackage("com.xygala.canbus")
            ?: packageManager.getLaunchIntentForPackage("com.kyhero.car.myhost")
            ?: packageManager.getLaunchIntentForPackage("com.kyhero.car.myhost2")
            ?: packageManager.getLaunchIntentForPackage("com.xyauto.Settings")
        if (launch != null) runCatching { startActivity(launch) }
            .onFailure { statusOrToast("No se pudo abrir CANBUS de fábrica: ${it.localizedMessage}") }
        else statusOrToast("Android no encuentra la aplicación CANBUS de fábrica. Puede estar integrada en Ajustes del fabricante.")
    }

    private fun requestMediaSessionAccess() {
        val component = ComponentName(this, CarMediaNotificationListener::class.java)
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val granted = Build.VERSION.SDK_INT >= 27 && manager.isNotificationListenerAccessGranted(component)
        if (granted) {
            statusOrToast("Acceso multimedia ya autorizado")
        } else {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                .onFailure { statusOrToast("No se pudo abrir el ajuste de acceso multimedia") }
        }
    }

    fun diagnostic() {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            AlertDialog.Builder(this).setTitle("Diagnóstico OBD2")
                .setMessage("Esta radio no dispone de Bluetooth clásico accesible desde Android.")
                .setPositiveButton("Aceptar", null).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 703)
            setStatus("Concede permiso Bluetooth y vuelve a abrir Diagnóstico OBD2")
            return
        }
        val paired = try {
            adapter.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList()
        } catch (_: SecurityException) { emptyList() }
        if (paired.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Diagnóstico OBD2")
                .setMessage("No hay adaptadores Bluetooth emparejados. Empareja un ELM327 desde Ajustes Android y vuelve aquí. No se muestran datos simulados.")
                .setPositiveButton("Aceptar", null).show()
            return
        }
        val labels = paired.map { "${it.name ?: "Dispositivo Bluetooth"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Seleccionar adaptador ELM327")
            .setItems(labels) { _, index -> connectObd2(paired[index]) }
            .setNeutralButton("Desconectar") { _, _ ->
                obd2Client?.disconnect()
                obdConnected = false
                obdReading = ObdReading()
                homeCanvas?.reloadWidgets()
                updateObdDetail()
                setStatus("OBD2 desconectado")
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun connectObd2(device: BluetoothDevice) {
        obd2Client?.disconnect()
        setStatus("Conectando con ${device.name ?: device.address}…")
        val client = Obd2Client(
            profile = CanBusProfiles.load(this),
            onStatus = { message ->
                runOnUiThread {
                    statusOrToast(message)
                    when {
                        message.startsWith("OBD2 conectado") -> {
                            obdConnected = true
                            homeCanvas?.reloadWidgets()
                        }
                        message.startsWith("OBD2 desconectado") || message.startsWith("Error OBD2") -> {
                            obdConnected = false
                            obdReading = ObdReading()
                            homeCanvas?.reloadWidgets()
                        }
                    }
                    updateObdDetail()
                }
            },
            onData = { values ->
                runOnUiThread {
                    obdReading = values
                    obdConnected = true
                    homeCanvas?.refreshDynamic()
                    updateObdDetail()
                }
            }
        )
        obd2Client = client
        client.connect(device)
    }

    private fun selectCanbusProfile() {
        val profiles = CanBusProfiles.all(this)
        val labels = profiles.map { p ->
            "${p.name} · ${p.make} ${p.model} ${p.year} · ${CanBusProfiles.protocols.firstOrNull { it.code == p.protocolCode }?.label ?: "Protocolo ${p.protocolCode}"}"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Perfiles OBD2 / ELM327 guardados")
            .setItems(labels) { _, index ->
                CanBusProfiles.activate(this, profiles[index])
                statusOrToast("Perfil activo: ${profiles[index].name}. Reconecta el adaptador para aplicarlo.")
            }
            .setPositiveButton("Crear perfil") { _, _ -> canbusSettings() }
            .setNeutralButton("Exportar activo") { _, _ -> exportCanbusProfile() }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun exportCanbusProfile() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "${CanBusProfiles.load(this@MainActivity).name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.canbus.json")
        }
        startActivityForResult(intent, 704)
    }

    private fun importCanbusProfile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
        }
        startActivityForResult(intent, 705)
    }

    private fun canbusSettings() {
        val saved = CanBusProfiles.load(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        fun field(hintText: String, value: String = "", inputType: Int = InputType.TYPE_CLASS_TEXT): EditText {
            return EditText(this).apply { hint = hintText; setText(value); this.inputType = inputType; textSize = 15f }
        }
        val profileName = field("Nombre del perfil", saved.name)
        val makes = arrayOf("SEAT", "Volkswagen", "Audi", "Škoda", "Ford", "BMW", "Mercedes-Benz", "Opel", "Renault", "Peugeot / Citroën", "Toyota", "Hyundai / Kia", "Otras marcas")
        val makeSpinner = Spinner(this)
        makeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, makes)
        makeSpinner.setSelection(makes.indexOf(saved.make).let { if (it >= 0) it else makes.lastIndex })
        val model = field("Modelo (ej. Altea XL)", saved.model)
        val year = field("Año", saved.year, InputType.TYPE_CLASS_NUMBER)
        val engine = field("Motor / código de motor", saved.engine)
        val protocolSpinner = Spinner(this)
        protocolSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, CanBusProfiles.protocols.map { "${it.label} — ${it.detail}" })
        protocolSpinner.setSelection(CanBusProfiles.protocols.indexOfFirst { it.code == saved.protocolCode }.coerceAtLeast(0))
        val header = field("Cabecera CAN TX opcional (11 o 29 bits, hexadecimal)", saved.txHeader)
        val filter = field("Filtro de respuesta RX opcional (hexadecimal)", saved.rxFilter)
        panel.addView(TextView(this).apply { text = "PERFIL DEL VEHÍCULO"; textSize = 13f; setTextColor(Color.LTGRAY) })
        panel.addView(profileName); panel.addView(makeSpinner); panel.addView(model); panel.addView(year); panel.addView(engine)
        panel.addView(TextView(this).apply { text = "PROTOCOLO DE COMUNICACIÓN"; textSize = 13f; setTextColor(Color.LTGRAY); setPadding(0, dp(12), 0, dp(4)) })
        panel.addView(protocolSpinner)
        panel.addView(TextView(this).apply { text = "AJUSTES AVANZADOS ELM327"; textSize = 13f; setTextColor(Color.LTGRAY); setPadding(0, dp(12), 0, dp(4)) })
        panel.addView(header); panel.addView(filter)
        panel.addView(TextView(this).apply {
            text = "La cabecera y el filtro son opcionales. Déjalos vacíos salvo que dispongas de documentación fiable para tu ECU. Esta configuración selecciona protocolos OBD-II/ELM327; no incorpora por sí sola decodificadores propietarios de puertas, climatización o módulos de confort."
            textSize = 12f; setTextColor(Color.LTGRAY); setPadding(0, dp(8), 0, dp(8))
        })
        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this).setTitle("Configuración OBD2 / ELM327")
            .setView(scroll)
            .setPositiveButton("Guardar perfil") { _, _ ->
                val h = header.text.toString().trim().replace(" ", "").uppercase()
                val f = filter.text.toString().trim().replace(" ", "").uppercase()
                val selectedProtocol = CanBusProfiles.protocols[protocolSpinner.selectedItemPosition].code
                if (!CanBusProfiles.validHeaderFilter(selectedProtocol, h, f)) {
                    Toast.makeText(this, "Ajustes avanzados no válidos: usa cabecera de 3/8 dígitos y filtro de 2/6 dígitos según CAN estándar/extendido. En protocolos no CAN, déjalos vacíos.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val profile = CanBusProfile(
                    name = profileName.text.toString().ifBlank { "Perfil personalizado" },
                    make = makes[makeSpinner.selectedItemPosition],
                    model = model.text.toString(), year = year.text.toString(), engine = engine.text.toString(),
                    protocolCode = selectedProtocol,
                    txHeader = h, rxFilter = f
                )
                CanBusProfiles.save(this, profile)
                statusOrToast("Perfil OBD2 guardado: ${profile.name}. Reconecta el ELM327 para aplicar los cambios.")
            }
            .setNeutralButton("Restablecer") { _, _ ->
                CanBusProfiles.save(this, CanBusProfile())
                statusOrToast("Perfil genérico restablecido")
            }
            .setNegativeButton("Cerrar", null).show()
    }

    // ------------------------------------------------------------------ mantenimiento

    fun openMaintenance() {
        val records = MaintenanceStore.load(this).toMutableList()
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val kmNow = EditText(this).apply {
            hint = "Kilometraje actual del vehículo"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.getString("vehicle_odometer", ""))
        }
        panel.addView(TextView(this).apply {
            text = "Registra revisiones y calcula avisos por fecha o kilometraje. El kilometraje debe introducirse manualmente mientras no haya una fuente OBD2 fiable."
            textSize = 12f; setTextColor(Color.LTGRAY)
        })
        panel.addView(kmNow)
        val list = android.widget.ListView(this)
        fun refresh() {
            val currentKm = kmNow.text.toString().toLongOrNull()
            val labels = records.map { item ->
                val dueKm = item.dueKm?.let { if (currentKm != null) " · ${if (currentKm >= it) "VENCIDO" else "faltan ${it - currentKm} km"}" else " · próximo a ${it} km" } ?: ""
                val dueDate = item.dueDate?.let { " · fecha: $it" } ?: ""
                "${item.name}  |  última: ${item.lastDate.ifBlank { "sin fecha" }}${dueKm}${dueDate}"
            }
            list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels.ifEmpty { listOf("No hay revisiones registradas") })
        }
        refresh()
        panel.addView(list, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(220)))
        list.setOnItemClickListener { _, _, index, _ ->
            if (index in records.indices) {
                val item = records[index]
                AlertDialog.Builder(this).setTitle(item.name)
                    .setItems(arrayOf("Editar", "Eliminar")) { _, action ->
                        if (action == 0) editMaintenance(item) {
                            records[index] = it
                            MaintenanceStore.save(this, records)
                            refresh()
                            homeCanvas?.refreshDynamic()
                        } else {
                            AlertDialog.Builder(this).setMessage("¿Eliminar ${item.name}?")
                                .setPositiveButton("Eliminar") { _, _ ->
                                    records.removeAt(index)
                                    MaintenanceStore.save(this, records)
                                    refresh()
                                    homeCanvas?.refreshDynamic()
                                }.setNegativeButton("Cancelar", null).show()
                        }
                    }.setNegativeButton("Cerrar", null).show()
            }
        }
        AlertDialog.Builder(this).setTitle("Mantenimiento del vehículo").setView(panel)
            .setPositiveButton("Añadir revisión") { _, _ ->
                editMaintenance(null) {
                    records.add(it)
                    MaintenanceStore.save(this, records)
                    homeCanvas?.refreshDynamic()
                    openMaintenance()
                }
            }
            .setNeutralButton("Guardar km") { _, _ ->
                val value = kmNow.text.toString().toLongOrNull()
                if (value == null) Toast.makeText(this, "Introduce un kilometraje válido", Toast.LENGTH_LONG).show()
                else {
                    prefs.edit().putString("vehicle_odometer", value.toString()).apply()
                    homeCanvas?.refreshDynamic()
                    statusOrToast("Kilometraje guardado: $value km")
                }
            }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun editMaintenance(existing: MaintenanceItem?, onSave: (MaintenanceItem) -> Unit) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(4)) }
        fun field(hintText: String, value: String = "", numeric: Boolean = false) = EditText(this).apply {
            hint = hintText; setText(value)
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
        }
        val name = field("Elemento: aceite, filtros, distribución, ITV…", existing?.name.orEmpty())
        val lastDate = field("Fecha de última revisión (dd/mm/aaaa)", existing?.lastDate.orEmpty())
        val lastKm = field("Kilometraje de última revisión", existing?.lastKm?.toString().orEmpty(), true)
        val dueDate = field("Próxima fecha (dd/mm/aaaa), opcional", existing?.dueDate.orEmpty())
        val dueKm = field("Próximo kilometraje, opcional", existing?.dueKm?.toString().orEmpty(), true)
        listOf(name, lastDate, lastKm, dueDate, dueKm).forEach { form.addView(it) }
        AlertDialog.Builder(this).setTitle(if (existing == null) "Añadir mantenimiento" else "Editar mantenimiento")
            .setView(form).setPositiveButton("Guardar") { _, _ ->
                val label = name.text.toString().trim()
                val kmLast = lastKm.text.toString().toLongOrNull()
                val kmDue = dueKm.text.toString().toLongOrNull()
                if (label.isBlank() || (lastKm.text.isNotBlank() && kmLast == null) || (dueKm.text.isNotBlank() && kmDue == null)) {
                    Toast.makeText(this, "Revisa el elemento y los kilometrajes", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                onSave(MaintenanceItem(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = label, lastDate = lastDate.text.toString().trim(),
                    lastKm = kmLast, dueDate = dueDate.text.toString().trim().ifBlank { null },
                    dueKm = kmDue
                ))
                statusOrToast("Mantenimiento guardado")
            }.setNegativeButton("Cancelar", null).show()
    }

    // ------------------------------------------------------------------ comandos de voz

    private fun normalizeForMatch(value: String): String {
        val plain = Normalizer.normalize(value.lowercase(Locale("es", "ES")), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return plain.replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private fun openAppByName(command: String) {
        var query = command
        for (prefix in listOf(
            "abre la aplicacion ", "abre la app ", "abrir la aplicacion ", "abrir la app ",
            "abre aplicacion ", "abrir aplicacion ", "abre app ", "abre ", "abrir ", "lanza "
        )) {
            if (query.startsWith(prefix)) { query = query.removePrefix(prefix).trim(); break }
        }
        if (query.isBlank()) { showApps(); return }
        val apps = AppsRepository.availableApps(this)
        val match = apps.firstOrNull { normalizeForMatch(it.label) == query }
            ?: apps.firstOrNull {
                val label = normalizeForMatch(it.label)
                label.isNotBlank() && (label.contains(query) || query.contains(label))
            }
        if (match != null) {
            launchApp(match)
            say("Abriendo ${match.label}")
        } else {
            say("No encuentro la aplicación $query")
        }
    }

    private fun handleCommand(raw: String) {
        var c = normalizeForMatch(raw)
        val wake = normalizeForMatch(prefs.getString("wake_phrase", "Hola, coche") ?: "Hola, coche")
        if (wake.isNotBlank() && c.contains(wake)) c = c.replace(wake, "").trim()
        for (line in prefs.getString("voice_custom_commands", "").orEmpty().lines()) {
            val parts = line.split("=", limit = 2)
            if (parts.size == 2 && parts[0].trim().isNotEmpty()) {
                val key = normalizeForMatch(parts[0])
                if (key.isNotBlank() && c.contains(key)) {
                    c = normalizeForMatch(parts[1])
                    break
                }
            }
        }
        if (c.isBlank()) { say("Dime qué quieres hacer"); return }
        when {
            c.contains("detener escucha") || c.contains("deja de escuchar") || c.contains("para de escuchar") -> stopVoskWake()
            c.contains("escucha continua") || c.contains("escuchar siempre") -> { startVoskWake(); say("Escucha continua activada") }
            c.contains("siguiente escritorio") || c.contains("escritorio siguiente") -> { switchDesktop(desktopIndex + 1); say("Escritorio ${desktopName(((desktopIndex % 3) + 3) % 3)}") }
            c.contains("anterior escritorio") || c.contains("escritorio anterior") -> { switchDesktop(desktopIndex - 1); say("Escritorio ${desktopName(((desktopIndex % 3) + 3) % 3)}") }
            c.contains("escritorio 1") || c.contains("escritorio uno") -> { switchDesktop(0); say("Escritorio principal") }
            c.contains("escritorio 2") || c.contains("escritorio dos") -> { switchDesktop(1); say("Escritorio multimedia") }
            c.contains("escritorio 3") || c.contains("escritorio tres") -> { switchDesktop(2); say("Escritorio vehículo") }
            c.contains("editar escritorio") || c.contains("personalizar widgets") || c.contains("mover widgets") || c == "widgets" -> {
                page = 0
                editMode = true
                prefs.edit().putInt("page", 0).apply()
                render()
                say("Modo edición activado. Arrastra o pellizca los widgets")
            }
            c.contains("configurar canbus") || c.contains("perfil obd") || c.contains("configurar obd") -> canbusSettings()
            c.contains("cambiar fondo") || c.contains("cambia el fondo") || c.contains("foto de fondo") || c.contains("elegir foto") || c.contains("wallpaper") -> chooseWallpaper()
            c.contains("cambia tema") || c.contains("cambiar tema") || c.contains("siguiente tema") || c.contains("otro tema") -> cycleTheme()
            c.contains("simpson") || c.contains("amarillo") || c.contains("cartoon") -> applyTheme(0)
            c.contains("montana") || c.contains("alpino") -> applyTheme(1)
            c.contains("ciudad") || c.contains("neon") || c.contains("urbano") -> applyTheme(2)
            c.contains("piezas") || c.contains("taller") || c.contains("motor") || c.contains("mecanic") -> applyTheme(3)
            c.contains("femenino") || c.contains("rosa") || c.contains("femine") -> applyTheme(4)
            c.contains("personalizable") || c.contains("mi foto") || c.contains("personalizado") -> applyTheme(5)
            c.contains("waze") -> { openWaze(); say("Abriendo Waze") }
            c.contains("mapa offline") || c.contains("mapa sin conexion") || c.contains("mapas offline") -> { openPage(1); say("Mapa sin conexión") }
            c.contains("naveg") || c.contains("mapa") || c.contains("maps") -> { openMaps(); say("Abriendo navegación") }
            c.contains("musica") || c.contains("reproductor") || c.contains("spotify") -> { openMusic(); say("Abriendo música") }
            c.contains("pausa") || c.contains("pausar") -> mediaPause()
            c.contains("reanuda") || c.contains("continuar") || c.contains("reproduce") || c == "play" -> mediaResume()
            c.contains("siguiente") || c.contains("saltar") -> mediaNext()
            c.contains("anterior") -> mediaPrev()
            c.contains("subir volumen") || c.contains("mas volumen") || c.contains("volumen arriba") || c.contains("sube el volumen") -> {
                adjustVolume(1); say("Volumen al ${volumePercent()} por ciento")
            }
            c.contains("bajar volumen") || c.contains("menos volumen") || c.contains("volumen abajo") || c.contains("baja el volumen") -> {
                adjustVolume(-1); say("Volumen al ${volumePercent()} por ciento")
            }
            c.contains("silencio") || c.contains("silenciar") -> { muteAudio(); say("Silencio") }
            c.contains("mas brillo") || c.contains("subir brillo") || c.contains("brillo arriba") || c.contains("sube el brillo") -> {
                adjustBrightness(0.15f); say("Más brillo")
            }
            c.contains("menos brillo") || c.contains("bajar brillo") || c.contains("brillo abajo") || c.contains("baja el brillo") -> {
                adjustBrightness(-0.15f); say("Menos brillo")
            }
            c.contains("diagnostico") || c.contains("obd") -> diagnostic()
            c.contains("mantenimiento") || c.contains("revision") -> openMaintenance()
            c.contains("temperatura") || c.contains("clima") || c.contains("tiempo") -> openWeatherSettings()
            c.contains("satelites") || c == "gps" || c.contains("posicion") -> { openPage(1); say("Satélites GPS") }
            c.contains("velocimetro") || c.contains("escala") -> openGaugeSettings()
            c.contains("bateria") -> {
                val b = batteryStatus()
                say(if (b.level >= 0) "Batería al ${b.level} por ciento" else "Batería no disponible")
            }
            c.contains("hora") -> say("Son las " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
            c.contains("configuracion") || c.contains("ajustes") -> { openPage(5); say("Ajustes") }
            c.contains("telefono") || c.contains("llamar") -> openDialer()
            c.contains("inicio") || c.contains("principal") -> { openPage(0); say("Inicio") }
            c.contains("multimedia") -> { switchDesktop(1); say("Escritorio multimedia") }
            c.contains("vehiculo") || c == "coche" -> { openVehicle(); say("Centro del vehículo") }
            c.contains("aplicaciones") || c.contains("apps") || c.contains("aplicacion") -> showApps()
            c.contains("asistente") || c.contains("hablar") -> { openPage(4); startVoice() }
            c.startsWith("abre ") || c.startsWith("abrir ") || c.startsWith("lanza ") -> openAppByName(c)
            c.contains("ayuda") || c.contains("comandos") -> say("Puedes decir: navegación, waze, música, pausa, siguiente, tema montaña, tema ciudad, tema femenino, escritorio dos, diagnóstico, mantenimiento, clima, satélites, subir volumen, o abre seguido del nombre de una aplicación.")
            else -> say("No reconozco el comando. Di ayuda para escuchar ejemplos.")
        }
    }

    private fun adjustVolume(direction: Int) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val target = (current + direction * maxOf(1, max / 10)).coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        }
    }

    private fun volumePercent(): Int {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    private fun muteAudio() {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
        }
    }

    private fun adjustBrightness(delta: Float) {
        runCatching {
            val attrs = window.attributes
            val current = if (attrs.screenBrightness < 0f) 0.6f else attrs.screenBrightness
            attrs.screenBrightness = (current + delta).coerceIn(0.05f, 1f)
            window.attributes = attrs
        }
    }

    private fun openDialer() {
        runCatching { startActivity(Intent(Intent.ACTION_DIAL)) }
            .onFailure { say("No hay teléfono disponible") }
    }

    private fun say(text: String) {
        setStatus(text)
        val spoken = when (prefs.getString("voice_style", "Neutra")) {
            "Cercana" -> "De acuerdo. $text"
            "Seria" -> text
            "Deportiva" -> "En marcha. $text"
            "Divertida" -> "¡Vamos allá! $text"
            else -> text
        }
        val engine = tts
        if (engine == null || !ttsReady) {
            pendingSpeech = spoken
            return
        }
        runCatching { engine.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "mcad-${System.currentTimeMillis()}") }
    }

    // ------------------------------------------------------------------ resultados de activities y permisos

    @Deprecated("Compatibility callback")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK || data == null) return
        when (req) {
            601 -> if (data.data != null) {
                val uri = data.data!!
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                prefs.edit().putString("wallpaper_uri_${theme.id}", uri.toString())
                    .putString("wallpaper_uri", uri.toString()).apply()
                loadWallpaperBitmap()
                render()
                statusOrToast(if (wallpaperBitmap != null) "Fondo aplicado a ${theme.name}" else "No se pudo leer la imagen seleccionada")
            }
            702 -> {
                val picked = mutableListOf<Uri>()
                data.data?.let { picked.add(it) }
                data.clipData?.let { clip -> for (i in 0 until clip.itemCount) picked.add(clip.getItemAt(i).uri) }
                picked.forEach { uri ->
                    try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                    tracks.add(Track(uri.lastPathSegment?.substringAfterLast('/') ?: "Audio USB", "Archivo seleccionado", uri))
                }
                page = 2
                prefs.edit().putInt("page", 2).apply()
                render()
                statusOrToast("${picked.size} archivos de audio añadidos")
            }
            704 -> if (data.data != null) {
                try {
                    val profile = CanBusProfiles.load(this)
                    contentResolver.openOutputStream(data.data!!)?.use { it.write(CanBusProfiles.toJson(profile).toByteArray(Charsets.UTF_8)) }
                    statusOrToast("Perfil OBD2 exportado")
                } catch (e: Exception) { statusOrToast("No se pudo exportar: ${e.localizedMessage}") }
            }
            705 -> if (data.data != null) {
                try {
                    val raw = contentResolver.openInputStream(data.data!!)?.bufferedReader()?.use { it.readText() } ?: error("Archivo vacío")
                    val profile = CanBusProfiles.fromJson(raw)
                    CanBusProfiles.save(this, profile)
                    statusOrToast("Perfil importado y activado: ${profile.name}")
                } catch (e: Exception) { statusOrToast("No se pudo importar el perfil: ${e.localizedMessage}") }
            }
            706 -> if (data.data != null) extractVoskModel(data.data!!)
            708 -> if (data.data != null) importMbTiles(data.data!!)
            709 -> if (data.data != null) importRoadAlerts(data.data!!)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            501 -> if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoice()
            701 -> if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) scanMusic()
                else statusOrToast("Sin permiso de audio no se puede escanear la música local")
            703 -> if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) diagnostic()
            707 -> if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoskWake()
                else statusOrToast("Sin permiso de micrófono no se puede usar la escucha continua")
            710 -> {
                locationPermissionPending = false
                if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
                    telemetry.start()
                    onTelemetryChange()
                    statusOrToast("Ubicación concedida: GPS, clima y satélites activos")
                } else {
                    statusOrToast("Sin permiso de ubicación: GPS, clima por GPS y satélites no disponibles")
                }
                mainHandler.postDelayed({ setupFloatingBubble() }, 350L)
            }
        }
    }
}
