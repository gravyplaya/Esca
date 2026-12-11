package com.pdialer.android.call

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One saved call recording, as the Settings screen lists it. */
data class Recording(
    val id: Long,
    /** The number that was called, or "call" when it was not known. */
    val who: String,
    val date: Long,
    val durationMs: Long,
    val source: String,
)

/** Saved call recordings. They live in the phone's shared audio store under Recordings/PDialer. */
object Recordings {
    private const val FOLDER = "Recordings/PDialer"

    fun uri(id: Long): Uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.toString())

    /** Newest first. */
    fun list(context: Context): List<Recording> {
        val out = mutableListOf<Recording>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.IS_PENDING} = 0",
                arrayOf("$FOLDER/"),
                "${MediaStore.Audio.Media.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1) ?: continue
                    val date = c.getLong(2) * 1000
                    // File names read "PDialer <number> <yyyyMMdd_HHmmss> <source>.m4a".
                    val parts = name.removeSuffix(".m4a").split(" ")
                    out += Recording(
                        id = id,
                        who = parts.getOrNull(1) ?: "call",
                        date = date,
                        durationMs = duration(context, uri(id)),
                        source = parts.lastOrNull()?.takeIf { it != parts.getOrNull(1) } ?: "microphone",
                    )
                }
            }
        } catch (e: Throwable) {
            android.util.Log.w("Recordings", "Could not list recordings", e)
        }
        return out
    }

    private fun duration(context: Context, item: Uri): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, item)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Throwable) {
            0L
        } finally {
            runCatching { r.release() }
        }
    }

    fun delete(context: Context, id: Long) {
        runCatching { context.contentResolver.delete(uri(id), null, null) }
    }

    fun dateLabel(context: Context, date: Long): String =
        SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date(date))

    fun clock(ms: Long): String {
        val s = ms / 1000
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}
