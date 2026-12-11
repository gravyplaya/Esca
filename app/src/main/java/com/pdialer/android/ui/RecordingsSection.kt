package com.pdialer.android.ui

import android.content.Context
import android.media.MediaPlayer
import android.view.LayoutInflater
import android.widget.Toast
import androidx.core.view.doOnNextLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pdialer.android.R
import com.pdialer.android.call.CallRecorder
import com.pdialer.android.call.Recordings
import com.pdialer.android.databinding.RowRecordingBinding

/** Plays one recording at a time; lives outside the screen so playback survives navigation. */
object RecordingPlayer {
    private var player: MediaPlayer? = null

    /** The recording playing now, or null. */
    var playingId: Long? = null
        private set

    /** Told when playback starts or stops. */
    var onChange: (() -> Unit)? = null

    fun toggle(context: Context, id: Long) {
        if (playingId == id) {
            stop()
            return
        }
        stop()
        val p = MediaPlayer()
        try {
            p.setDataSource(context, Recordings.uri(id))
            p.setOnCompletionListener { stop() }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepare()
            p.start()
        } catch (e: Throwable) {
            runCatching { p.release() }
            Toast.makeText(context, R.string.recordings_cannot_play, Toast.LENGTH_SHORT).show()
            onChange?.invoke()
            return
        }
        player = p
        playingId = id
        onChange?.invoke()
    }

    fun stop() {
        val had = playingId != null
        player?.let { runCatching { it.stop() }; runCatching { it.release() } }
        player = null
        playingId = null
        if (had) onChange?.invoke()
    }
}

/** The "Call recordings" card on the Settings page. */
class RecordingsSection(
    private val fragment: androidx.fragment.app.Fragment,
    private val list: android.widget.LinearLayout,
    private val empty: android.widget.TextView,
) {
    private var release: (() -> Unit)? = null

    fun attach() {
        val listener = { refresh() }
        RecordingPlayer.onChange = listener
        release = { if (RecordingPlayer.onChange === listener) { RecordingPlayer.stop(); RecordingPlayer.onChange = null } }
    }

    fun releaseUi() {
        release?.invoke()
        release = null
    }

    fun refresh() {
        val ctx = list.context ?: return
        val items = Recordings.list(ctx)
        list.removeAllViews()
        empty.visibility = if (items.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        for (item in items) {
            val row = RowRecordingBinding.inflate(LayoutInflater.from(ctx), list, false)
            row.title.text = if (item.who == "call") ctx.getString(R.string.recordings_unknown_caller) else item.who
            row.subtitle.text = ctx.getString(
                R.string.recordings_row,
                Recordings.dateLabel(ctx, item.date),
                Recordings.clock(item.durationMs),
                CallRecorder.sourceLabel(ctx, item.source),
            )
            val playing = RecordingPlayer.playingId == item.id
            row.btnPlay.text = ctx.getString(if (playing) R.string.recordings_stop else R.string.recordings_play)
            row.btnPlay.setOnClickListener { RecordingPlayer.toggle(ctx, item.id) }
            row.btnDelete.setOnClickListener {
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.recordings_delete_title)
                    .setMessage(ctx.getString(R.string.recordings_delete_text, row.title.text))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.recordings_delete) { _, _ ->
                        if (RecordingPlayer.playingId == item.id) RecordingPlayer.stop()
                        Recordings.delete(ctx, item.id)
                        refresh()
                    }
                    .show()
            }
            list.addView(row.root)
        }
        if (items.isNotEmpty()) list.doOnNextLayout { it.requestRectangleOnScreen(android.graphics.Rect(0, 0, it.width, 1), false) }
    }
}
