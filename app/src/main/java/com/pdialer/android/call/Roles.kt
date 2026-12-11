package com.pdialer.android.call

import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.telecom.TelecomManager

/** Whether this app holds the two Android roles it needs. */
object Roles {
    fun isDefaultDialer(context: Context): Boolean {
        val tm = context.getSystemService(TelecomManager::class.java) ?: return false
        return tm.defaultDialerPackage == context.packageName
    }

    fun isCallScreener(context: Context): Boolean {
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
    }

    fun requestIntent(context: Context, role: String): android.content.Intent? {
        val rm = context.getSystemService(RoleManager::class.java) ?: return null
        if (!rm.isRoleAvailable(role) || rm.isRoleHeld(role)) return null
        return rm.createRequestRoleIntent(role)
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        return androidx.core.app.NotificationManagerCompat.from(context).canUseFullScreenIntent()
    }
}
