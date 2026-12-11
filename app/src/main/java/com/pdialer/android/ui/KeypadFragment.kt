package com.pdialer.android.ui

import android.content.ClipboardManager
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import androidx.fragment.app.Fragment
import com.google.android.material.snackbar.Snackbar
import com.pdialer.android.R
import com.pdialer.android.call.Dialing
import com.pdialer.android.call.Roles
import com.pdialer.android.databinding.FragmentKeypadBinding
import com.pdialer.android.databinding.ItemKeyBinding

class KeypadFragment : Fragment() {
    private var _b: FragmentKeypadBinding? = null
    private val b get() = _b!!
    private var number = ""
    private var simAccounts: List<PhoneAccountHandle> = emptyList()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentKeypadBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.header.eyebrow.text = getString(R.string.app_name)
        b.header.title.setText(R.string.nav_keypad)
        val digits = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')
        val letters = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")
        for (i in digits.indices) {
            val key = ItemKeyBinding.inflate(layoutInflater, b.keypad, false)
            key.digit.text = digits[i].toString()
            key.letters.text = letters[i]
            key.root.setOnClickListener { append(digits[i].toString()) }
            if (digits[i] == '0') {
                key.root.setOnLongClickListener { append("+"); true }
            }
            b.keypad.addView(
                key.root,
                GridLayout.LayoutParams().apply {
                    rowSpec = GridLayout.spec(i / 3, 1f)
                    columnSpec = GridLayout.spec(i % 3, 1f)
                    width = 0
                    height = 0
                },
            )
        }
        b.backspace.setOnClickListener { if (number.isNotEmpty()) { number = number.dropLast(1); render() } }
        b.backspace.setOnLongClickListener { number = ""; render(); true }
        b.paste.setOnClickListener { paste() }
        // Long-pressing the number itself also pastes, as in any text field.
        b.number.setOnLongClickListener { paste() }
        b.callButton.setOnClickListener { call() }
        arguments?.getString(ARG_NUMBER)?.let { setNumber(it) }
        render()
        setupSim()
    }

    /**
     * The SIM dropdown above the keypad. Shown when two SIMs are active: pick one and calls
     * from the keypad, the contacts list and favorites all use it. With one SIM there is
     * nothing to choose, so the dropdown stays hidden.
     */
    private fun setupSim() {
        val ctx = context ?: return
        // Naming the SIMs must never stop the keypad from opening.
        simAccounts = try { Dialing.accounts(ctx) } catch (e: Throwable) { emptyList() }
        if (simAccounts.size <= 1) {
            b.simLayout.visibility = View.GONE
            return
        }
        val labels = try { simAccounts.map { Dialing.label(ctx, it) }.toTypedArray() } catch (e: Throwable) { emptyArray() }
        if (labels.isEmpty()) {
            b.simLayout.visibility = View.GONE
            return
        }
        b.simDropdown.setAdapter(android.widget.ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, labels))
        // The field opens the list on tap; it is not a place to type.
        b.simDropdown.keyListener = null
        b.simDropdown.inputType = android.text.InputType.TYPE_NULL
        b.simDropdown.setOnItemClickListener { _, _, position, _ ->
            simAccounts.getOrNull(position)?.let { Dialing.select(ctx, it) }
        }
        val selected = Dialing.preferred(ctx) ?: simAccounts.first()
        b.simDropdown.setText(Dialing.label(ctx, selected), false)
        b.simLayout.visibility = View.VISIBLE
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // A SIM may have been removed or added while this tab was hidden.
        if (!hidden && _b != null) setupSim()
    }

    fun setNumber(value: String) {
        number = value.filter { it.isDigit() || it == '+' }
        render()
    }

    private fun append(s: String) {
        if (number.length < 32) { number += s; render() }
    }

    /**
     * Takes the phone number out of whatever is on the clipboard and adds it to the number
     * field. Letters, brackets and spaces are dropped, so "(616) 555-1234" pastes cleanly.
     * Returns false when the clipboard holds no digits.
     */
    private fun paste(): Boolean {
        val ctx = context ?: return false
        val clip = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
        val text = runCatching { clip?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull()
            ?: return false
        var digits = ""
        for (ch in text) {
            when {
                ch.isDigit() || ch == '*' || ch == '#' -> digits += ch
                ch == '+' && digits.isEmpty() && number.isEmpty() -> digits += ch
            }
        }
        if (digits.isEmpty()) {
            view?.let { Snackbar.make(it, R.string.keypad_paste_empty, Snackbar.LENGTH_SHORT).show() }
            return false
        }
        number = (number + digits).take(32)
        render()
        return true
    }

    private fun render() {
        b.number.text = number
        b.number.hint = if (number.isEmpty()) getString(R.string.keypad_hint) else ""
    }

    private fun call() {
        if (number.isBlank()) return
        MainActivity.dial(this, number)
    }

    override fun onDestroyView() {
        _b = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_NUMBER = "number"

        fun newInstance(number: String?): KeypadFragment = KeypadFragment().apply {
            if (!number.isNullOrBlank()) arguments = Bundle().apply { putString(ARG_NUMBER, number) }
        }
    }
}
