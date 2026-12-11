package com.pdialer.android.call

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pdialer.android.R
import java.util.Date

/**
 * Keeps the reason of the last crash. The next time the app opens, it offers that reason
 * with a Copy button, so a crash on a phone that is not attached to a computer can still
 * be reported in full.
 */
object CrashLog {
    private const val FILE = "crash_log"
    private const val KEY = "last"

    fun install(context: Context) {
        if (Thread.getDefaultUncaughtExceptionHandler() is Handler) return
        val app = context.applicationContext
        Thread.setDefaultUncaughtExceptionHandler(Handler(app))
    }

    private class Handler(private val app: Context) : Thread.UncaughtExceptionHandler {
        private val previous = Thread.getDefaultUncaughtExceptionHandler()

        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching {
                val text = "${Date()}\nPDialer ${version(app)}\nDevice ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}\n\n" +
                    Log.getStackTraceString(e)
                app.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, text).commit()
            }
            previous?.uncaughtException(t, e)
        }
    }

    /** Shows the previous crash once, if there was one. */
    fun showIfAny(activity: Activity) {
        val prefs = activity.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val text = prefs.getString(KEY, null) ?: return
        prefs.edit().remove(KEY).apply()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.crash_title)
            .setMessage(text)
            .setPositiveButton(R.string.crash_copy) { _, _ ->
                val cm = activity.getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("PDialer crash", text))
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    private fun version(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
}
