package com.pdialer.android.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * Plays the ringtone and vibrate pattern for allowed incoming calls.
 * The app declares IN_CALL_SERVICE_RINGING, so Android leaves ringing to us. That is what
 * lets spam calls be answered and dropped in complete silence.
 *
 * Every tone started here is kept in [playing] until [stop] is called. A tone must never be
 * started without being recorded: a ringtone this object loses track of cannot be silenced
 * and plays until the phone restarts.
 *
 * Ringtone.isPlaying() is deliberately not used. Android plays a ringtone the app cannot read
 * itself, such as a music file chosen as the ringtone, through the system's own player, and
 * that reports its state on its own schedule.
 */
object Ringer {
    private const val TAG = "PDialerRinger"

    private val handler = Handler(Looper.getMainLooper())
    private val playing = ArrayList<Ringtone>()

    fun start(context: Context) {
        handler.removeCallbacksAndMessages(null)
        val audio = context.getSystemService(AudioManager::class.java)
        val mode = audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (mode == AudioManager.RINGER_MODE_SILENT) return
        vibrate(context)
        if (mode == AudioManager.RINGER_MODE_VIBRATE) return
        // Already ringing: a second request must not start a second copy of the tone.
        if (playing.isNotEmpty()) return

        val preferred = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val tone = open(context, preferred, "ringtone")
        // No usable ringtone: fall back to a system sound so a call is never silent.
            ?: open(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), "alarm")
            ?: open(context, RingtoneManager.getValidRingtoneUri(context), "system")
        if (tone != null) playing.add(tone)
    }

    /** Starts one tone and returns it, or null when it could not be started. */
    private fun open(context: Context, uri: android.net.Uri?, source: String): Ringtone? {
        if (uri == null) return null
        val tone = try {
            RingtoneManager.getRingtone(context, uri)
        } catch (e: Exception) {
            Log.w(TAG, "Could not load the $source tone", e)
            null
        } ?: return null
        try {
            tone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            tone.isLooping = true
            tone.play()
        } catch (e: Exception) {
            // A tone that failed to start is stopped so it cannot start later on its own.
            runCatching { tone.stop() }
            Log.w(TAG, "Could not play the $source tone", e)
            return null
        }
        Log.i(TAG, "Playing $source tone $uri")
        return tone
    }

    private fun vibrate(context: Context) {
        val pattern = VibrationEffect.createWaveform(longArrayOf(0, 1000, 1000), 0)
        vibrator(context)?.vibrate(pattern)
    }

    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    fun stop(context: Context) {
        handler.removeCallbacksAndMessages(null)
        // Copy first: stopping a tone can call back into this object.
        val tones = playing.toList()
        playing.clear()
        if (tones.isNotEmpty()) Log.i(TAG, "Stopping ${tones.size} tone(s)")
        tones.forEach { tone ->
            try {
                tone.stop()
            } catch (e: Exception) {
                Log.w(TAG, "Could not stop a tone", e)
            }
        }
        runCatching { vibrator(context)?.cancel() }
    }
}
