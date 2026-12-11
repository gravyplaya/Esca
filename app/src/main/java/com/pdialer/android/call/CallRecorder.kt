package com.pdialer.android.call

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import com.pdialer.android.R
import com.pdialer.android.core.Numbers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records the current phone call. Recordings stay on the phone: they are saved as audio files
 * under Recordings/PDialer, where the Files app and music players can reach them.
 *
 * The system only opens the call's own audio (both sides) to the app that is the default
 * dialer. If the network or the phone does not hand it over, the recorder steps down to the
 * microphone, so a recording is made either way and the file name says which was used.
 */
object CallRecorder {
    /** Audio sources to try, best first, each with the words put in its file name. */
    private val LADDER = listOf(
        MediaRecorder.AudioSource.VOICE_CALL to "both-sides",
        MediaRecorder.AudioSource.VOICE_COMMUNICATION to "speaker",
        MediaRecorder.AudioSource.MIC to "microphone",
    )

    private const val FOLDER = "Recordings/PDialer"

    /** A source can open and still deliver nothing, so the file is checked after a moment. */
    private const val PROBE_DELAY_MS = 1000L
    private const val PROBE_MIN_BYTES = 600L
    private const val TAG = "CallRecorder"

    private val handler = Handler(Looper.getMainLooper())
    private var recorder: MediaRecorder? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var appContext: Context? = null
    private var currentNumber: String? = null
    private var ladderIndex = 0

    /** When the current recording began, or 0 when nothing is being recorded. */
    @Volatile
    var startedAt: Long = 0L
        private set

    /** Which audio source the current recording uses: "both-sides", "speaker" or "microphone". */
    @Volatile
    var source: String = ""
        private set

    /** True after a start() that found no working audio source; the screen shows it once. */
    @Volatile
    var lastError: Boolean = false

    /** Called on the main thread whenever recording starts, changes source or stops. */
    @Volatile
    var onChange: (() -> Unit)? = null

    val isRecording: Boolean get() = recorder != null

    /** Seconds recorded so far. */
    fun elapsedSeconds(): Long = if (startedAt == 0L) 0 else (System.currentTimeMillis() - startedAt) / 1000

    /** Starts recording. Returns false when no audio source could be opened. */
    fun start(context: Context, number: String?): Boolean {
        if (recorder != null) return true
        lastError = false
        appContext = context.applicationContext
        currentNumber = number
        ladderIndex = 0
        return openNext()
    }

    private fun openNext(): Boolean {
        val context = appContext ?: return false
        while (ladderIndex < LADDER.size) {
            val (audioSource, tag) = LADDER[ladderIndex++]
            if (open(context, audioSource, tag)) return true
        }
        startedAt = 0L
        source = ""
        lastError = true
        onChange?.invoke()
        return false
    }

    private fun open(context: Context, audioSource: Int, tag: String): Boolean {
        val resolver = context.contentResolver
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val who = currentNumber?.let { Numbers.formatForDisplay(it) }?.replace(Regex("[^0-9A-Za-z]"), "")?.takeIf { it.isNotBlank() } ?: "call"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "PDialer $who $stamp $tag.m4a")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER)
            // Hidden from other apps until the recording is complete.
            put(MediaStore.Audio.Media.IS_PENDING, 1)
            if (Build.VERSION.SDK_INT >= 31) put(MediaStore.Audio.Media.IS_RECORDING, 1)
        }
        val target = try {
            resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        } catch (e: Throwable) {
            null
        } ?: return false
        val fd = try {
            resolver.openFileDescriptor(target, "rw")
        } catch (e: Throwable) {
            null
        }
        if (fd == null) {
            runCatching { resolver.delete(target, null, null) }
            return false
        }
        val r = MediaRecorder(context)
        try {
            r.setAudioSource(audioSource)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setOutputFile(fd.fileDescriptor)
            r.prepare()
            r.start()
        } catch (e: Throwable) {
            Log.w(TAG, "Could not record from $tag", e)
            runCatching { r.release() }
            runCatching { fd.close() }
            runCatching { resolver.delete(target, null, null) }
            return false
        }
        recorder = r
        file = fd
        uri = target
        source = tag
        startedAt = System.currentTimeMillis()
        Log.i(TAG, "Recording from $tag")
        handler.postDelayed({ probe(r) }, PROBE_DELAY_MS)
        onChange?.invoke()
        return true
    }

    private fun probe(r: MediaRecorder) {
        if (recorder !== r) return
        val written = try { file?.statSize ?: 0L } catch (e: Throwable) { 0L }
        if (written >= PROBE_MIN_BYTES) return
        Log.w(TAG, "Source $source delivered no audio; trying the next one")
        if (discard()) openNext()
    }

    /** Stops recording and throws it away. Returns false when nothing was being recorded. */
    private fun discard(): Boolean {
        val r = recorder ?: return false
        handler.removeCallbacksAndMessages(null)
        recorder = null
        runCatching { r.stop() }
        runCatching { r.release() }
        runCatching { file?.close() }
        file = null
        uri?.let { runCatching { appContext?.contentResolver?.delete(it, null, null) } }
        uri = null
        startedAt = 0L
        return true
    }

    /** Stops recording and saves the file. Returns true when a recording was saved. */
    fun stop(context: Context): Boolean {
        val r = recorder ?: return false
        handler.removeCallbacksAndMessages(null)
        recorder = null
        var saved = false
        try {
            r.stop()
            saved = true
        } catch (e: Throwable) {
            Log.w(TAG, "Nothing was recorded", e)
        } finally {
            runCatching { r.release() }
            runCatching { file?.close() }
        }
        file = null
        val target = uri
        uri = null
        startedAt = 0L
        val ctx = context.applicationContext
        if (saved && target != null) {
            // Publish the finished file.
            runCatching {
                ctx.contentResolver.update(
                    target,
                    ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
                    null,
                    null,
                )
            }.onFailure { saved = false }
            if (saved) {
                Toast.makeText(ctx, ctx.getString(R.string.record_saved), Toast.LENGTH_SHORT).show()
            }
        }
        if (!saved) {
            target?.let { runCatching { ctx.contentResolver.delete(it, null, null) } }
            Toast.makeText(ctx, ctx.getString(R.string.record_empty), Toast.LENGTH_SHORT).show()
        }
        onChange?.invoke()
        return saved
    }

    /** Removes recordings that never finished because the app was killed while recording. */
    fun purgeAbandoned(context: Context) {
        runCatching {
            context.contentResolver.delete(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.IS_PENDING} = 1 AND ${MediaStore.Audio.Media.DATE_ADDED} < ?",
                arrayOf("$FOLDER/", ((System.currentTimeMillis() / 1000) - 3600).toString()),
            )
        }
    }

    /** Describes an audio source for the user. */
    fun sourceLabel(context: Context, tag: String): String = context.getString(
        when (tag) {
            "both-sides" -> R.string.record_source_both
            "speaker" -> R.string.record_source_speaker
            else -> R.string.record_source_microphone
        },
    )
}
