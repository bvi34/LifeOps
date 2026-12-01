package com.operations.vaultkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeFollowUpTest {

    private fun web(domain: String, at: Long = 0) =
        CodeFollowUp.Pending("item", packageName = "com.android.chrome", webDomain = domain, filledAt = at)

    private fun app(pkg: String, at: Long = 0) =
        CodeFollowUp.Pending("item", packageName = pkg, webDomain = null, filledAt = at)

    @Test
    fun `a sibling host on the same site is the next step`() {
        assertTrue(CodeFollowUp.applies(web("login.example.com"), "com.android.chrome", "mfa.example.com", 1_000))
    }

    @Test
    fun `another site in the same browser is not`() {
        assertFalse(CodeFollowUp.applies(web("bank.example"), "com.android.chrome", "evil.example2", 1_000))
    }

    @Test
    fun `a country second level is not one site`() {
        assertFalse(CodeFollowUp.applies(web("bank.co.uk"), "com.android.chrome", "shop.co.uk", 1_000))
        assertTrue(CodeFollowUp.applies(web("www.bank.co.uk"), "com.android.chrome", "auth.bank.co.uk", 1_000))
    }

    @Test
    fun `an app matches only itself`() {
        assertTrue(CodeFollowUp.applies(app("com.bank.app"), "com.bank.app", null, 1_000))
        assertFalse(CodeFollowUp.applies(app("com.bank.app"), "com.other.app", null, 1_000))
    }

    @Test
    fun `web and app never mix`() {
        assertFalse(CodeFollowUp.applies(web("bank.example"), "com.android.chrome", null, 1_000))
        assertFalse(CodeFollowUp.applies(app("com.android.chrome"), "com.android.chrome", "bank.example", 1_000))
    }

    @Test
    fun `it expires`() {
        val pending = web("bank.example", at = 0)
        assertTrue(CodeFollowUp.applies(pending, null, "bank.example", CodeFollowUp.WINDOW_MILLIS))
        assertFalse(CodeFollowUp.applies(pending, null, "bank.example", CodeFollowUp.WINDOW_MILLIS + 1))
        assertFalse(CodeFollowUp.applies(pending, null, "bank.example", -1))
    }

    @Test
    fun `site is the registrable part`() {
        assertEquals("example.com", CodeFollowUp.siteOf("https://a.b.example.com/path"))
        assertEquals("bank.com.au", CodeFollowUp.siteOf("secure.bank.com.au"))
        assertEquals("10.0.0.1", CodeFollowUp.siteOf("10.0.0.1"))
    }
}
