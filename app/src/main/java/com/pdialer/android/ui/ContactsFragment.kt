package com.pdialer.android.ui

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.pdialer.android.R
import com.pdialer.android.call.Dialing
import com.pdialer.android.core.Numbers
import com.pdialer.android.databinding.FragmentContactsBinding

/** The three tabs of the Contacts page. */
enum class ContactTab { FAVORITES, RECENTS, ALL }

/**
 * The Contacts page. Favorites (contacts starred in the Contacts app), Recents (the last
 * seven days of calls, with filters) and All contacts are tabs at the top of the page.
 */
class ContactsFragment : Fragment() {
    private var _b: FragmentContactsBinding? = null
    private val b get() = _b!!
    private var tab: ContactTab = ContactTab.RECENTS
    private var filter: CallFilter = CallFilter.ALL
    private var lastData: Pair<List<ContactEntry>, List<CallRow>>? = null

    private val adapter = ContactAdapter(
        onCallContact = { call(it) },
        onCallRow = { CallActions.show(this, it) },
        onFilter = { filter = it; reload() },
    )

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { reload() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentContactsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        tab = savedInstanceState?.getString(STATE_TAB)?.let { name -> ContactTab.valueOf(name) } ?: ContactTab.RECENTS
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.list.itemAnimator = null
        b.btnGrant.setOnClickListener {
            permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG))
        }
        // The tab's tag remembers which list it shows.
        for (value in ContactTab.entries) b.tabs.getTabAt(value.ordinal)?.tag = value.name
        b.header.eyebrow.text = getString(R.string.app_name)
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                // Tabs carry no ids: TabLayout takes its TabItems apart when it builds tabs.
                tab = ContactTab.valueOf(t.tag as? String ?: ContactTab.RECENTS.name)
                b.header.title.text = t.text
                rebuild()
            }

            override fun onTabUnselected(t: TabLayout.Tab) = Unit
            override fun onTabReselected(t: TabLayout.Tab) = Unit
        })
        b.tabs.getTabAt(tab.ordinal)?.select()
        reload()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // Tabs are switched by hiding and showing fragments, which does not call onResume.
        if (!hidden) reload()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.name)
    }

    override fun onDestroyView() {
        _b = null
        super.onDestroyView()
    }

    private var loadToken = 0

    /** Reloads contacts and recent calls off the main thread, then redraws the current tab. */
    fun reload() {
        val token = ++loadToken
        val ctx = context?.applicationContext ?: return
        Thread {
            val contacts = ContactsRepo.load(ctx)
            val calls = CallLogRepo.load(ctx, filter)
            val contactsAllowed = ContactsRepo.hasPermission(ctx)
            val callsAllowed = CallLogRepo.hasPermission(ctx)
            activity?.runOnUiThread {
                if (_b == null || token != loadToken) return@runOnUiThread
                val permitted = contactsAllowed && callsAllowed
                b.permissionBanner.visibility = if (permitted) View.GONE else View.VISIBLE
                b.loading.visibility = View.GONE
                rebuild(contacts, calls, contactsAllowed, callsAllowed)
            }
        }.start()
    }

    private fun rebuild() {
        val (contacts, calls) = lastData ?: return
        val ctx = requireContext()
        rebuild(contacts, calls, ContactsRepo.hasPermission(ctx), CallLogRepo.hasPermission(ctx))
    }

    private fun rebuild(contacts: List<ContactEntry>, calls: List<CallRow>, contactsAllowed: Boolean, callsAllowed: Boolean) {
        lastData = contacts to calls
        val rows = ArrayList<ContactRow>()
        when (tab) {
            ContactTab.FAVORITES -> {
                val favorites = contacts.filter { it.starred }
                if (favorites.isEmpty()) rows += ContactRow.Message(getString(R.string.contacts_favorites_empty))
                favorites.forEach { rows += ContactRow.Person(it) }
            }
            ContactTab.RECENTS -> {
                rows += ContactRow.RecentsHeader
                if (!callsAllowed) {
                    rows += ContactRow.Message(getString(R.string.contacts_need_permission))
                } else if (calls.isEmpty()) {
                    rows += ContactRow.Message(
                        getString(if (filter == CallFilter.ALL) R.string.recents_empty else R.string.recents_empty_filter),
                    )
                } else {
                    calls.forEach { rows += ContactRow.Call(it) }
                }
            }
            ContactTab.ALL -> {
                if (contacts.isEmpty()) {
                    rows += ContactRow.Message(getString(if (contactsAllowed) R.string.contacts_empty else R.string.contacts_need_permission))
                }
                contacts.forEach { rows += ContactRow.Person(it) }
            }
        }
        adapter.submit(rows, filter)
    }

    /** Calls the person. With more than one number, asks which one to use. */
    private fun call(contact: ContactEntry) {
        val first = contact.numbers.firstOrNull() ?: return
        if (contact.numbers.size == 1) {
            Dialing.call(this, first)
            return
        }
        val labels = contact.numbers.map { Numbers.formatForDisplay(it) }.toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(contact.name)
            .setItems(labels) { _, which -> Dialing.call(this, contact.numbers[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val STATE_TAB = "tab"
    }
}
