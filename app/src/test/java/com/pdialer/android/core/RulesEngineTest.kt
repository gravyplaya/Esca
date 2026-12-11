package com.pdialer.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the pure rules engine: normalisation, wildcard patterns and decisions. */
class RulesEngineTest {

    // ---- number normalisation -------------------------------------------------

    @Test
    fun `normalises nanp numbers to ten digits`() {
        assertEquals("6165551234", Numbers.normalize("+16165551234"))
        assertEquals("6165551234", Numbers.normalize("1 (616) 555-1234"))
        assertEquals("6165551234", Numbers.normalize("616-555-1234"))
    }

    @Test
    fun `keeps international numbers as bare digits`() {
        assertEquals("442079460958", Numbers.normalize("+44 20 7946 0958"))
    }

    @Test
    fun `returns null when there are no digits`() {
        assertNull(Numbers.normalize(null))
        assertNull(Numbers.normalize(""))
        assertNull(Numbers.normalize("Unknown caller"))
    }

    @Test
    fun `never strips a lone country code into nothing`() {
        assertEquals("1", Numbers.normalize("+1"))
        assertEquals("011", Numbers.normalize("011"))
    }

    // ---- patterns ------------------------------------------------------------

    @Test
    fun `area code is a prefix match`() {
        assertTrue(Patterns.matches("616", "6165551234"))
        assertFalse(Patterns.matches("616", "5175551234"))
    }

    @Test
    fun `question mark matches exactly one digit`() {
        assertTrue(Patterns.matches("616???1234", "6165551234"))
        assertFalse(Patterns.matches("616???1234", "61655512345"))
    }

    @Test
    fun `a pattern that pins a whole number matches exactly`() {
        assertTrue(Patterns.matches("6165551234", "6165551234"))
        assertFalse(Patterns.matches("6165551234", "61655512345"))
        // A short pattern is still a prefix match.
        assertTrue(Patterns.matches("616", "61655512345"))
        assertTrue(Patterns.matches("800*", "8005551234"))
    }

    @Test
    fun `star matches any run of digits`() {
        assertTrue(Patterns.matches("800*", "8005551234"))
        assertFalse(Patterns.matches("800*", "8665551234"))
    }

    @Test
    fun `leading star matches the end of the number`() {
        assertTrue(Patterns.matches("*1234", "6165551234"))
        assertFalse(Patterns.matches("*1234", "61655512345"))
        assertFalse(Patterns.matches("*1234", "6165550000"))
    }

    @Test
    fun `sanitising a pattern strips formatting and country code`() {
        assertEquals("6165551234", Patterns.sanitize("+1 (616) 555-1234"))
        assertEquals("616", Patterns.sanitize(" 616 "))
    }

    @Test
    fun `patterns without a real digit are rejected`() {
        assertNull(Patterns.sanitize("*"))
        assertNull(Patterns.sanitize("???"))
        assertNull(Patterns.sanitize("abc"))
        assertNull(Patterns.sanitize(""))
        assertNull(Patterns.sanitize(null))
        assertNull(Patterns.sanitize("616#12"))
    }

    @Test
    fun `same pattern written two ways matches identically`() {
        assertTrue(Patterns.matches("616???1234", "6165551234"))
        assertEquals(Patterns.sanitize("6165551234"), Patterns.sanitize("+1-616.555.1234"))
    }

    // ---- decisions -----------------------------------------------------------

    private val settings = SpamSettings()
    private val contact = CallInput("6165551234", presentationAllowed = true, isContact = true, verification = Verification.PASSED)
    private val stranger = CallInput("6165551234", presentationAllowed = true, isContact = false, verification = Verification.NOT_VERIFIED)
    private val spamRule = Rule(1, RuleList.BLOCK, "616", CallAction.HANG_UP, "Spam area code", enabled = true)

    @Test
    fun `protection off allows everything`() {
        val off = settings.copy(protectionEnabled = false)
        assertEquals(CallAction.ALLOW, CallJudge.decide(stranger, off, listOf(spamRule)).action)
    }

    @Test
    fun `block rule hangs up a matching stranger`() {
        val d = CallJudge.decide(stranger, settings, listOf(spamRule))
        assertEquals(CallAction.HANG_UP, d.action)
        assertEquals(1L, d.ruleId)
    }

    @Test
    fun `rule action can be decline instead of hang up`() {
        val reject = spamRule.copy(action = CallAction.REJECT)
        assertEquals(CallAction.REJECT, CallJudge.decide(stranger, settings, listOf(reject)).action)
    }

    @Test
    fun `contacts always ring even if a block rule matches`() {
        assertEquals(CallAction.ALLOW, CallJudge.decide(contact, settings, listOf(spamRule)).action)
    }

    @Test
    fun `disabled rules are ignored`() {
        val d = CallJudge.decide(stranger, settings, listOf(spamRule.copy(enabled = false)))
        assertEquals(CallAction.ALLOW, d.action)
    }

    @Test
    fun `an allow rule wins over a block rule for the same number`() {
        val allow = Rule(2, RuleList.ALLOW, "6165551234", CallAction.ALLOW, "Known caller", enabled = true)
        assertEquals(CallAction.ALLOW, CallJudge.decide(stranger, settings, listOf(spamRule, allow)).action)
    }

    @Test
    fun `allowlist mode drops strangers that are not allowed`() {
        val on = settings.copy(allowlistMode = true)
        val d = CallJudge.decide(stranger, on, emptyList())
        assertEquals(CallAction.HANG_UP, d.action)
        assertEquals(DecisionSource.ALLOWLIST, d.source)
    }

    @Test
    fun `allowlist mode lets allowed strangers and contacts through`() {
        val on = settings.copy(allowlistMode = true)
        val allow = Rule(3, RuleList.ALLOW, "616", CallAction.ALLOW, "Home area code", enabled = true)
        assertEquals(CallAction.ALLOW, CallJudge.decide(stranger, on, listOf(allow)).action)
        assertEquals(CallAction.ALLOW, CallJudge.decide(contact, on, emptyList()).action)
    }

    @Test
    fun `private numbers are allowed unless the user opts in`() {
        val blocked = stranger.copy(number = null, presentationAllowed = false)
        assertEquals(CallAction.ALLOW, CallJudge.decide(blocked, settings, emptyList()).action)
        val d = CallJudge.decide(blocked, settings.copy(blockUnknown = true), emptyList())
        assertEquals(CallAction.HANG_UP, d.action)
        assertEquals(DecisionSource.UNKNOWN_NUMBER, d.source)
    }

    @Test
    fun `unverified strangers are dropped only when opted in`() {
        assertEquals(CallAction.ALLOW, CallJudge.decide(stranger, settings, emptyList()).action)
        val on = settings.copy(blockUnverified = true)
        assertEquals(CallAction.HANG_UP, CallJudge.decide(stranger, on, emptyList()).action)
        val passed = stranger.copy(verification = Verification.PASSED)
        assertEquals(CallAction.ALLOW, CallJudge.decide(passed, on, emptyList()).action)
        // Contacts with a bad verdict still ring.
        assertEquals(CallAction.ALLOW, CallJudge.decide(contact.copy(verification = Verification.FAILED), on, emptyList()).action)
    }

    @Test
    fun `a failed stir verdict is dropped when opted in`() {
        val on = settings.copy(blockUnverified = true)
        val failed = stranger.copy(verification = Verification.FAILED)
        val d = CallJudge.decide(failed, on, emptyList())
        assertEquals(CallAction.HANG_UP, d.action)
        assertEquals(DecisionSource.VERIFICATION, d.source)
    }

    @Test
    fun `default spam action applies to non rule blocks`() {
        val on = settings.copy(blockUnknown = true, spamAction = CallAction.REJECT)
        val blocked = stranger.copy(number = null, presentationAllowed = false)
        assertEquals(CallAction.REJECT, CallJudge.decide(blocked, on, emptyList()).action)
    }

    @Test
    fun `every decision carries a human readable reason for blocked calls`() {
        val blocked = stranger.copy(number = null, presentationAllowed = false)
        val decisions = listOf(
            CallJudge.decide(stranger, settings, listOf(spamRule)),
            CallJudge.decide(stranger, settings.copy(allowlistMode = true), emptyList()),
            CallJudge.decide(blocked, settings.copy(blockUnknown = true), emptyList()),
            CallJudge.decide(stranger, settings.copy(blockUnverified = true), emptyList()),
        )
        decisions.forEach {
            assertTrue(it.reason, it.reason.isNotBlank())
            assertTrue(it.reason, it.action != CallAction.ALLOW)
        }
    }

    @Test
    fun `allowed calls carry no misleading block reason`() {
        val d = CallJudge.decide(stranger, settings, emptyList())
        assertEquals(CallAction.ALLOW, d.action)
        assertEquals("", d.reason)
        assertEquals(null, d.ruleId)
    }
}
