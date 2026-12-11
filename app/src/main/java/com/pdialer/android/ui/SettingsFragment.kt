package com.pdialer.android.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.fragment.app.Fragment
import com.google.android.material.tabs.TabLayout
import com.pdialer.android.R
import com.pdialer.android.call.CallRecorder
import com.pdialer.android.call.Roles
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.databinding.FragmentSettingsBinding
import com.pdialer.android.databinding.RowSettingBinding

/** The tabs of the Settings page. */
enum class SettingsTab(val page: Int) { SETTINGS(R.id.page_settings), RULES(R.id.page_rules), PERMISSIONS(R.id.page_permissions) }

class SettingsFragment : Fragment() {
    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!
    private var rules: RulesSection? = null
    private var recordings: RecordingsSection? = null
    private var tab: SettingsTab = SettingsTab.SETTINGS
    private var syncingTabs = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentSettingsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        tab = savedInstanceState?.getString(STATE_TAB)?.let { runCatching { SettingsTab.valueOf(it) }.getOrNull() }
            ?: SettingsTab.SETTINGS
        b.header.eyebrow.text = getString(R.string.app_name)
        b.header.title.setText(R.string.nav_settings)
        rules = RulesSection(this, b.rules).also { it.attach() }
        recordings = RecordingsSection(this, b.recordingsList, b.recordingsEmpty).also { it.attach() }
        CallRecorder.purgeAbandoned(requireContext())
        b.rowPopup.title.setText(R.string.popup_title)
        b.rowPopup.subtitle.setText(R.string.popup_sub)
        b.rowPopup.switchWidget.isChecked = AppPrefs(requireContext()).incomingPopup
        b.rowPopup.switchWidget.setOnCheckedChangeListener { _, on -> AppPrefs(requireContext()).incomingPopup = on }
        b.aboutText.text = HtmlCompat.fromHtml(getString(R.string.about_text), HtmlCompat.FROM_HTML_MODE_LEGACY)
        b.version.text = getString(
            R.string.about_version,
            runCatching { requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName }.getOrNull() ?: "?",
        )
        b.rowDialer.btnAction.setOnClickListener { (activity as? MainActivity)?.requestRole(android.app.role.RoleManager.ROLE_DIALER) }
        b.rowScreener.btnAction.setOnClickListener { (activity as? MainActivity)?.requestRole(android.app.role.RoleManager.ROLE_CALL_SCREENING) }
        val fix = View.OnClickListener { (activity as? MainActivity)?.requestPermissions() }
        b.rowPhone.btnAction.setOnClickListener(fix)
        b.rowNotifications.btnAction.setOnClickListener(fix)
        b.rowFullscreen.btnAction.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 34) {
                runCatching {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${requireContext().packageName}")))
                }
            }
        }
        b.rowSim.btnAction.text = getString(R.string.sim_change)
        b.rowSim.btnAction.setOnClickListener { com.pdialer.android.call.Dialing.showSimPicker(this) }

        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                if (!syncingTabs) showTab(SettingsTab.entries.getOrNull(t.position) ?: SettingsTab.SETTINGS)
            }

            override fun onTabUnselected(t: TabLayout.Tab) = Unit
            override fun onTabReselected(t: TabLayout.Tab) = Unit
        })
        showTab(tab)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // Tabs are switched by hiding and showing fragments, which does not call onResume.
        if (!hidden) refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.name)
    }

    override fun onDestroyView() {
        rules?.release()
        rules = null
        recordings?.releaseUi()
        recordings = null
        _b = null
        super.onDestroyView()
    }

    private fun showTab(selected: SettingsTab) {
        tab = selected
        for (value in SettingsTab.entries) b.root.findViewById<View>(value.page).visibility = if (value == selected) View.VISIBLE else View.GONE
        // TabLayout has no ids on its items, so the position stands for the tab.
        syncingTabs = true
        b.tabs.getTabAt(selected.ordinal)?.select()
        syncingTabs = false
    }

    fun refresh() {
        if (_b == null) return
        val ctx = context ?: return
        rules?.refresh()
        recordings?.refresh()
        val dialer = Roles.isDefaultDialer(ctx)
        configure(b.rowDialer, R.string.setup_dialer, R.string.setup_dialer_sub, dialer, R.string.setup_set)

        val screener = Roles.isCallScreener(ctx)
        configure(b.rowScreener, R.string.setup_screener, R.string.setup_screener_sub, screener, R.string.setup_set)

        val phoneOk = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE)
            .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
        configure(b.rowPhone, R.string.perm_phone, R.string.perm_phone_sub, phoneOk, R.string.perm_fix)

        val notifOk = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        configure(b.rowNotifications, R.string.perm_notifications, R.string.perm_notifications_sub, notifOk, R.string.perm_fix)

        val fullScreen = Roles.canUseFullScreenIntent(ctx)
        configure(b.rowFullscreen, R.string.fullscreen_title, R.string.fullscreen_sub, fullScreen, R.string.setup_set)

        b.rowSim.title.setText(R.string.sim_setting_title)
        b.rowSim.subtitle.setText(R.string.sim_setting_sub)
        b.rowSim.status.text = com.pdialer.android.call.Dialing.currentLabel(ctx)
        b.rowSim.status.setTextColor(ContextCompat.getColor(ctx, R.color.verified_green))
        // With one SIM there is nothing to choose, so the Change button is hidden.
        b.rowSim.btnAction.visibility =
            if (com.pdialer.android.call.Dialing.accounts(ctx).size > 1) View.VISIBLE else View.GONE
    }

    private fun configure(row: RowSettingBinding, title: Int, sub: Int, ok: Boolean, actionLabel: Int) {
        row.title.setText(title)
        row.subtitle.setText(sub)
        val ctx = row.root.context
        row.status.text = getString(if (ok) R.string.perm_granted else R.string.perm_missing)
        row.status.setTextColor(ContextCompat.getColor(ctx, if (ok) R.color.verified_green else R.color.spam_amber))
        row.btnAction.text = getString(actionLabel)
        row.btnAction.visibility = if (ok) View.GONE else View.VISIBLE
    }

    companion object {
        private const val STATE_TAB = "tab"
    }
}
