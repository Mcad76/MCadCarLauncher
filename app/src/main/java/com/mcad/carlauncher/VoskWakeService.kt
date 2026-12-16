package com.mcad.carlauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.Locale
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicBoolean

/** Escucha offline con Vosk. Usa el modelo español incluido en assets (se copia al almacenamiento privado). */
class VoskWakeService : Service() {
    private var recorder: AudioRecord? = null
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var wakePhrase = "hola coche"
    private var armed = false
    private var armedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        wakePhrase = normalizeSpeech(intent?.getStringExtra(EXTRA_WAKE) ?: getSharedPreferences(PREFS_MAIN, MODE_PRIVATE).getString("wake_phrase", "Hola, coche") ?: "Hola, coche")
        val modelPath = getSharedPreferences(PREFS_VOICE, MODE_PRIVATE).getString("model_path", null)
        if (modelPath.isNullOrBlank() || !File(modelPath, "conf").exists()) {
            sendStatus("Falta el modelo Vosk español. Impórtalo desde Voz.")
            stopSelf(); return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification("Asistente offline activo · $wakePhrase"))
        if (running.compareAndSet(false, true)) worker = Thread { listen(modelPath) }.also { it.start() }
        return START_STICKY
    }

    private fun listen(path: String) {
        try {
            sendStatus("Cargando modelo de voz offline…")
            model = Model(path)
            recognizer = Recognizer(model!!, 16000.0f)
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) throw IllegalStateException("El micrófono no admite captura PCM a 16 kHz")
            recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 4096))
            if (recorder?.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("No se pudo abrir el micrófono")
            recorder?.startRecording()
            sendStatus("Escuchando frase de activación: $wakePhrase")
            val buffer = ByteArray(4096)
            while (running.get()) {
                val count = recorder?.read(buffer, 0, buffer.size) ?: -1
                if (count > 0) {
                    val ended = recognizer?.acceptWaveForm(buffer, count) == true
                    if (ended) {
                        val text = normalizeSpeech(JSONObject(recognizer?.result ?: "{}").optString("text"))
                        consumeFinal(text)
                    } else {
                        val partial = normalizeSpeech(JSONObject(recognizer?.partialResult ?: "{}").optString("partial"))
                        consumePartial(partial)
                    }
                    if (armed && SystemClock.uptimeMillis() - armedAt > ARM_TIMEOUT_MS) {
                        armed = false
                        sendStatus("Tiempo de espera agotado. Di la frase de activación para empezar.")
                    }
                }
            }
        } catch (e: Exception) {
            sendStatus("Asistente offline detenido: ${e.localizedMessage ?: "error de audio/modelo"}")
        } finally {
            running.set(false)
            runCatching { recorder?.stop() }; recorder?.release(); recorder = null
            recognizer?.close(); recognizer = null; model?.close(); model = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun normalizeSpeech(value: String): String {
        val plain = Normalizer.normalize(value.lowercase(Locale("es", "ES")), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return plain.replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    /** Detecta la frase de activación en los resultados parciales: arma el asistente sin esperar al silencio. */
    @Synchronized
    private fun consumePartial(text: String) {
        if (text.isBlank() || armed || wakePhrase.isBlank()) return
        if (text.contains(wakePhrase)) {
            armed = true
            armedAt = SystemClock.uptimeMillis()
            sendStatus("Activación detectada. Di el comando.")
        }
    }

    @Synchronized
    private fun consumeFinal(text: String) {
        if (text.isBlank()) {
            if (armed) sendStatus("No te he entendido. Di el comando.")
            return
        }
        if (!armed) {
            if (wakePhrase.isNotBlank() && text.contains(wakePhrase)) {
                val commandInSameUtterance = text.substringAfter(wakePhrase).trim()
                if (commandInSameUtterance.isNotBlank()) {
                    sendCommand(commandInSameUtterance)
                } else {
                    armed = true
                    armedAt = SystemClock.uptimeMillis()
                    sendStatus("Activación detectada. Di el comando.")
                }
            }
            return
        }
        // Ya estábamos armados (normalmente por un resultado parcial): el texto puede contener
        // solo la frase de activación o la frase seguida del comando en la misma locución.
        val command = if (wakePhrase.isNotBlank() && text.contains(wakePhrase)) {
            text.substringAfter(wakePhrase).trim()
        } else {
            text
        }
        if (command.isBlank()) {
            armedAt = SystemClock.uptimeMillis()
            sendStatus("Te escucho. Di el comando.")
            return
        }
        armed = false
        sendCommand(command)
    }

    private fun sendCommand(command: String) {
        val launch = Intent(this, MainActivity::class.java).setAction(ACTION_COMMAND)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_COMMAND, command)
        runCatching { startActivity(launch) }.onFailure { sendStatus("Comando reconocido, pero Android no permitió abrir MCadCarLauncher") }
    }

    private fun sendStatus(message: String) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, message))
    }

    private fun notification(message: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Asistente de voz", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MCadCarLauncher")
            .setContentText(message)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running.set(false)
        runCatching { recorder?.stop() }
        super.onDestroy()
    }

    companion object {
        const val PREFS_MAIN = "mcad_launcher"
        const val PREFS_VOICE = "mcad_voice"
        const val ACTION_START = "com.mcad.carlauncher.voice.START"
        const val ACTION_STOP = "com.mcad.carlauncher.voice.STOP"
        const val ACTION_COMMAND = "com.mcad.carlauncher.voice.COMMAND"
        const val ACTION_STATUS = "com.mcad.carlauncher.voice.STATUS"
        const val EXTRA_WAKE = "wake_phrase"
        const val EXTRA_COMMAND = "command"
        const val EXTRA_STATUS = "status"
        private const val CHANNEL = "mcad_carlauncher_voice"
        private const val NOTIFICATION_ID = 4401
        private const val ARM_TIMEOUT_MS = 9000L
    }
}
