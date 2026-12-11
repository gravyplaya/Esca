package com.pdialer.android.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import android.view.LayoutInflater
import android.widget.RadioButton
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pdialer.android.R
import com.pdialer.android.databinding.DialogSimBinding
import com.pdialer.android.core.Numbers
import com.pdialer.android.data.AppPrefs

/**
 * Places outgoing calls on the chosen SIM. With two SIMs, the keypad has a dropdown for the
 * choice and Settings can change it; the same choice is used for every call the app places.
 */
object Dialing {
    private fun telecom(context: Context) = context.getSystemService(TelecomManager::class.java)

    /** SIMs (phone accounts) that can place ordinary calls. */
    fun accounts(context: Context): List<PhoneAccountHandle> = try {
        telecom(context)?.callCapablePhoneAccounts ?: emptyList()
    } catch (e: SecurityException) {
        emptyList()
    }

    fun key(handle: PhoneAccountHandle): String =
        "${handle.componentName.flattenToShortString()}|${handle.id}"

    /**
     * The SIM calls go out on when the phone has more than one: the one chosen in the keypad
     * dropdown or in Settings, else the phone's own default for calls, else the first SIM.
     * Null with one SIM or none, when the system decides.
     */
    fun preferred(context: Context): PhoneAccountHandle? {
        val accounts = accounts(context)
        if (accounts.size <= 1) return null
        val saved = AppPrefs(context).simChoice?.takeIf { it.isNotBlank() }
        accounts.firstOrNull { key(it) == saved }?.let { return it }
        val default: PhoneAccountHandle? =
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                try { telecom(context)?.getDefaultOutgoingPhoneAccount("tel") } catch (e: Exception) { null }
            } else null
        return default?.takeIf { it in accounts } ?: accounts.first()
    }

    /** Makes [handle] the SIM for calls. */
    fun select(context: Context, handle: PhoneAccountHandle) {
        AppPrefs(context).simChoice = key(handle)
    }

    /** "SIM 1 · T-Mobile" style label for a SIM. Never throws: a label is only decoration. */
    fun label(context: Context, handle: PhoneAccountHandle): String = try {
        labelOrBlank(context, handle).ifBlank {
            "SIM ${(accounts(context).indexOf(handle) + 1).coerceAtLeast(1)}"
        }
    } catch (e: Throwable) {
        Log.w("PDialerDialing", "Could not name a SIM", e)
        "SIM"
    }

    @android.annotation.SuppressLint("MissingPermission") // Each read is guarded inside.
    private fun labelOrBlank(context: Context, handle: PhoneAccountHandle): String {
        val account = try { telecom(context)?.getPhoneAccount(handle) } catch (e: Throwable) { null }
        var carrier = ""
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            carrier = try {
                val subId = context.getSystemService(TelephonyManager::class.java)?.getSubscriptionId(handle)
                if (subId != null && subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    val info = SubscriptionManager.from(context).getActiveSubscriptionInfo(subId)
                    // People know their lines by their numbers, so the number is the name when
                    // it can be read. The SIM's number is only handed to apps that hold
                    // READ_PHONE_NUMBERS (or are the default SMS app), so ask several places.
                    val number = lineNumber(context, subId) ?: info?.number?.takeIf { it.isNotBlank() }
                    if (number != null) return Numbers.formatForDisplay(number)
                    listOfNotNull(
                        info?.simSlotIndex?.takeIf { it >= 0 }?.let { "SIM ${it + 1}" },
                        info?.carrierName?.toString()?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                } else ""
            } catch (e: Throwable) {
                ""
            }
        }
        return carrier.ifBlank { account?.label?.toString()?.takeIf { it.isNotBlank() } ?: "" }
    }

    /** The phone number of a SIM, or null when the system keeps it to itself. */
    @android.annotation.SuppressLint("MissingPermission") // Called only with READ_PHONE_STATE granted.
    private fun lineNumber(context: Context, subId: Int): String? {
        val sources = listOf(
            { context.getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(subId)?.line1Number },
            { SubscriptionManager.from(context).getPhoneNumber(subId) },
        )
        for (source in sources) {
            val value = try { source() } catch (e: Throwable) { null }
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    /** What the Settings screen shows as the current SIM choice. */
    fun currentLabel(context: Context): String = try {
        val chosen = preferred(context) ?: return context.getString(R.string.sim_single)
        label(context, chosen)
    } catch (e: Throwable) {
        Log.w("PDialerDialing", "Could not read the SIM choice", e)
        context.getString(R.string.sim_single)
    }

    fun placeCall(context: Context, number: String, handle: PhoneAccountHandle?): Boolean {
        // Calling needs CALL_PHONE; the default phone app is exempt from that requirement.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            if (!Roles.isDefaultDialer(context)) return false
            return placeCallUnchecked(context, number, handle)
        }
        return placeCallUnchecked(context, number, handle)
    }

    @android.annotation.SuppressLint("MissingPermission") // Permission checked by placeCall.
    private fun placeCallUnchecked(context: Context, number: String, handle: PhoneAccountHandle?): Boolean {
        return try {
            val extras = Bundle()
            if (handle != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            telecom(context)?.placeCall(Uri.fromParts("tel", number, null), extras)
            true
        } catch (e: SecurityException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    /** Starts a call on the chosen SIM. */
    fun call(fragment: Fragment, number: String) {
        val context = fragment.requireContext()
        if (!placeCall(context, number, preferred(context))) failed(fragment)
    }

    /** Lets the user change the SIM for calls. Only meaningful with two SIMs. */
    fun showSimPicker(fragment: Fragment) {
        val context = fragment.requireContext()
        val accounts = accounts(context)
        val v = DialogSimBinding.inflate(LayoutInflater.from(context))
        v.prompt.text = context.getString(R.string.sim_pick_default)
        v.always.visibility = android.view.View.GONE

        val keys = ArrayList<String>()
        val saved = AppPrefs(context).simChoice
        for (handle in accounts) {
            val rb = RadioButton(context).apply { text = label(context, handle) }
            rb.id = android.view.View.generateViewId()
            v.sims.addView(rb)
            keys += key(handle)
            rb.isChecked = key(handle) == saved
        }
        if (!keys.contains(saved)) v.sims.getChildAt(accounts.indexOf(preferred(context)).coerceAtLeast(0))?.let {
            (it as RadioButton).isChecked = true
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.sim_title)
            .setView(v.root)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val checked = v.sims.checkedRadioButtonId
                val index = v.sims.indexOfChild(v.sims.findViewById(checked))
                val chosenKey = keys.getOrNull(index)
                if (chosenKey != null) AppPrefs(context).simChoice = chosenKey
                dialog.dismiss()
                (fragment as? com.pdialer.android.ui.SettingsFragment)?.refresh()
            }
        }
        dialog.show()
    }

    private fun failed(fragment: Fragment) {
        com.google.android.material.snackbar.Snackbar.make(fragment.requireView(), R.string.setup_dialer_sub, com.google.android.material.snackbar.Snackbar.LENGTH_LONG).show()
    }
}
