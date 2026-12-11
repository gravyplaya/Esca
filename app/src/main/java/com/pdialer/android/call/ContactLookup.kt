package com.pdialer.android.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.LruCache
import androidx.core.content.ContextCompat
import com.pdialer.android.core.Numbers

/** Resolves contact names for caller numbers. Cached because screening must answer within milliseconds. */
object ContactLookup {
    private const val NOT_FOUND = "\u0000none"
    private val cache = LruCache<String, String>(256)

    fun displayName(context: Context, rawNumber: String?): String? {
        val key = Numbers.normalize(rawNumber) ?: return null
        cache.get(key)?.let { return if (it == NOT_FOUND) null else it }

        var name: String? = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            try {
                val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon().appendPath(rawNumber).build()
                context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) name = c.getString(0)
                }
            } catch (e: Exception) {
                // Lookup is best effort; never let it break call handling.
            }
        }
        cache.put(key, name ?: NOT_FOUND)
        return name
    }

    fun isContact(context: Context, rawNumber: String?): Boolean = displayName(context, rawNumber) != null
}
