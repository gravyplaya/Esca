package com.pdialer.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.pdialer.android.core.Numbers

/** One person in the Contacts tab, with every phone number Android has for them. */
data class ContactEntry(
    val id: Long,
    val name: String,
    val starred: Boolean,
    val numbers: List<String>,
)

/** Reads contacts on the caller's thread; call it off the main thread. */
object ContactsRepo {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun load(context: Context): List<ContactEntry> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val resolver = context.contentResolver

        // One pass over all phone numbers, grouped by contact.
        val numbers = HashMap<Long, ArrayList<String>>()
        try {
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null,
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val numCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext()) {
                    val raw = c.getString(numCol)?.let { Numbers.normalize(it) } ?: continue
                    val list = numbers.getOrPut(c.getLong(idCol)) { ArrayList() }
                    if (raw !in list) list.add(raw)
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }
        if (numbers.isEmpty()) return emptyList()

        val out = ArrayList<ContactEntry>()
        try {
            resolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.Contacts.STARRED),
                "${ContactsContract.Contacts.HAS_PHONE_NUMBER}=1", null,
                "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val list = numbers[id] ?: continue
                    out.add(ContactEntry(id, c.getString(1)?.trim().orEmpty(), c.getInt(2) == 1, list))
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }
        return out
    }
}
