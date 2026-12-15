package com.mcad.carlauncher

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

data class NowPlaying(val title: String, val artist: String, val playing: Boolean, val packageName: String)

/** Controla reproductores externos (Spotify, radio FM, etc.) que publiquen una MediaSession. */
class ExternalMediaController(private val context: Context) {
    fun sessions(): List<MediaController> = try {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        manager.getActiveSessions(ComponentName(context, CarMediaNotificationListener::class.java))
    } catch (_: SecurityException) { emptyList() } catch (_: Exception) { emptyList() }

    private fun active(): MediaController? {
        val all = sessions()
        return all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull()
    }

    fun nowPlaying(): NowPlaying? {
        val session = active() ?: return null
        val title = session.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Sin título"
        val artist = session.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: session.packageName
        val playing = session.playbackState?.state == PlaybackState.STATE_PLAYING
        return NowPlaying(title, artist, playing, session.packageName)
    }

    fun control(action: String): String {
        val session = active() ?: return "No hay sesión multimedia externa activa"
        val controls = session.transportControls
        val playing = session.playbackState?.state == PlaybackState.STATE_PLAYING
        when (action) {
            "play" -> controls.play()
            "pause" -> controls.pause()
            "toggle" -> if (playing) controls.pause() else controls.play()
            "next" -> controls.skipToNext()
            "previous" -> controls.skipToPrevious()
        }
        return "${session.packageName}: ${session.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "reproductor externo"}"
    }

    fun description(): String = sessions().joinToString("\n") { c ->
        val title = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Sin título"
        val artist = c.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: c.packageName
        val state = when (c.playbackState?.state) {
            PlaybackState.STATE_PLAYING -> "Reproduciendo"
            PlaybackState.STATE_PAUSED -> "Pausado"
            else -> "Disponible"
        }
        "$state · $title · $artist"
    }.ifBlank { "No se ha autorizado el acceso a sesiones multimedia o no hay sesiones activas" }
}
