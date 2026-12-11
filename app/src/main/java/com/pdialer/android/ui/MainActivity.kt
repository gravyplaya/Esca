package com.pdialer.android.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.pdialer.android.R
import com.pdialer.android.call.CrashLog
import com.pdialer.android.call.CallController
import com.pdialer.android.call.Roles
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity(), CallController.Listener {
    private lateinit var b: ActivityMainBinding

    /** True while the bottom bar is being moved to a tab opened from code. */
    private var syncingNav = false

    /** While a call is going, Back returns to the call instead of leaving the app. */
    private val backToCall = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = openInCall()
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshSettings() }

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshSettings() }

    val requiredPermissions = arrayOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_PHONE_NUMBERS,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        CrashLog.install(this)
        CrashLog.showIfAny(this)
        onBackPressedDispatcher.addCallback(this, backToCall)
        b.callBar.setOnClickListener { openInCall() }
        b.callBarAction.setOnClickListener { openInCall() }

        // On edge-to-edge Android the app draws behind the status and navigation bars,
        // so the root view pads itself to keep content clear of them.
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            // The root has made room already; the bottom bar must not add the same inset again.
            insets.inset(bars.left, bars.top, bars.right, bars.bottom)
        }

        b.bottomNav.setOnItemSelectedListener { item ->
            if (!syncingNav) showFragment(item.itemId)
            true
        }
        if (savedInstanceState == null) {
            showFragment(R.id.nav_contacts)
            handleIntent(intent)
            if (!AppPrefs(this).setupShown) {
                AppPrefs(this).setupShown = true
                requestPermissions()
            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED) {
                // Added after the first setup: without it the SIM's phone number stays hidden.
                permissionLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_NUMBERS))
            }
        }
    }

    override fun onStart() {
        super.onStart()
        CallController.addListener(this)
        onCallsChanged()
    }

    override fun onStop() {
        CallController.removeListener(this)
        super.onStop()
    }

    override fun onCallsChanged() {
        val call = CallController.primary() ?: CallController.snapshots().firstOrNull { it.state != android.telecom.Call.STATE_DISCONNECTED }
        backToCall.isEnabled = call != null
        if (call == null) {
            b.callBar.visibility = android.view.View.GONE
            return
        }
        val who = call.name?.takeIf { it.isNotBlank() }
            ?: call.number?.let { com.pdialer.android.core.Numbers.formatForDisplay(it) }
            ?: getString(R.string.incall_unknown)
        b.callBarText.text = getString(R.string.call_bar_ongoing, who)
        b.callBar.visibility = android.view.View.VISIBLE
    }

    private fun openInCall() {
        startActivity(
            Intent(this, com.pdialer.android.incall.InCallActivity::class.java)
                // Reorder: the call screen may already exist underneath this page.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Shows the keypad when asked to (the in-call screen's Add call button), then handles
     *  tel: links: opening one anywhere on the phone lands here with the number filled in. */
    private fun handleIntent(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_SHOW_KEYPAD, false)) {
            intent.removeExtra(EXTRA_SHOW_KEYPAD)
            showFragment(R.id.nav_keypad)
            return
        }
        if (intent.action != Intent.ACTION_DIAL && intent.action != Intent.ACTION_VIEW) return
        val number = intent.data?.schemeSpecificPart ?: return
        showFragment(R.id.nav_keypad, number)
        intent.data = null
    }

    fun requestPermissions() {
        permissionLauncher.launch(requiredPermissions)
    }

    fun requestRole(role: String) {
        Roles.requestIntent(this, role)?.let { roleLauncher.launch(it) }
    }

    fun refreshSettings() {
        supportFragmentManager.findFragmentByTag("f${R.id.nav_settings}")?.let {
            if (it.isAdded) (it as? SettingsFragment)?.refresh()
        }
        supportFragmentManager.findFragmentByTag("f${R.id.nav_contacts}")?.let {
            if (it.isAdded && it.isVisible) (it as? ContactsFragment)?.reload()
        }
    }

    fun showFragment(itemId: Int, number: String? = null) {
        val fm = supportFragmentManager
        val tag = "f$itemId"
        var target = fm.findFragmentByTag(tag)
        if (target == null) {
            target = when (itemId) {
                R.id.nav_keypad -> KeypadFragment.newInstance(number)
                R.id.nav_settings -> SettingsFragment()
                else -> ContactsFragment()
            }
            fm.beginTransaction().add(R.id.container, target, tag).commit()
        } else if (target is KeypadFragment && number != null) {
            target.setNumber(number)
        }
        val tx = fm.beginTransaction()
        for (f in fm.fragments) if (f != target) tx.hide(f)
        tx.show(target).commit()
        // Keep the bottom bar's selected tab in step when a tab opens from code. The bar
        // reports the change before its state is updated, so ignore the echo.
        if (b.bottomNav.selectedItemId != itemId) {
            syncingNav = true
            b.bottomNav.selectedItemId = itemId
            syncingNav = false
        }
    }

    companion object {
        /** Intent extra: open the app on the keypad. */
        const val EXTRA_SHOW_KEYPAD = "show_keypad"

        fun dial(fragment: Fragment, number: String): Boolean {
            com.pdialer.android.call.Dialing.call(fragment, number)
            return true
        }
    }
}
