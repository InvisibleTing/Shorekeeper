package io.github.invisibleting.shorekeeper

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer

/**
 * El sonido de la entrada (res/raw/capullo.ogg, sintetizado con tools/prototipos/fondo/boom.py): el capullo cruje,
 * estalla y la mariposa aletea. Empieza en el segundo [AT] de la animación. No suena si el teléfono está en
 * silencio o vibración, ni si ya hay música u otra voz sonando.
 */
class IntroSound(private val ctx: Context) {
    private var player: MediaPlayer? = null
    private var started = false

    fun prepare() {
        if (!Prefs.introSound) return
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL || am.isMusicActive || Speech.playing) return
            player = MediaPlayer.create(ctx, R.raw.capullo, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(), am.generateAudioSessionId())?.apply { setVolume(0.85f, 0.85f) }
        } catch (e: Exception) { ErrorLog.note("Sonido de entrada", e.message ?: "") }
    }

    /** Se llama en cada cuadro con el tiempo de la animación; si el teléfono va lento, entra en el punto justo. */
    fun at(t: Float) {
        val p = player ?: return
        if (started || t < AT) return
        started = true
        try { val late = ((t - AT) * 1000).toInt(); if (late > 60) p.seekTo(late.toLong(), MediaPlayer.SEEK_CLOSEST); p.start() } catch (_: Exception) { }
    }

    fun release() { try { player?.release() } catch (_: Exception) { }; player = null }

    companion object { const val AT = 0.62f }
}
