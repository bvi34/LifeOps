package com.operations.vaultkit

/**
 * The second half of a two-step sign-in: the password went in on one screen, and the next one asks
 * for the code.
 *
 * Most sites with a second factor ask for it on a separate page, so filling the password is only
 * half the job, and the half that needs the vault opened again. What :secrets does about that (see
 * `TwoFactorFollowUp`) is remember, for a few minutes, which item it just filled and where, and
 * offer that item's code on the next form that wants one. This object is the rule for "is this the
 * next form": pure, so it can be tested without a phone.
 *
 * ## The rule
 *
 *  - **Recent.** Within [WINDOW_MILLIS] of the fill. A code screen comes straight after the
 *    password; an hour later it is a different sign-in.
 *  - **Same site, for a web page.** Same registrable domain, not the same host, because the code
 *    page is very often on a sibling (`login.example.com` → `mfa.example.com`). Matching the
 *    browser's package alone would offer the bank's code on any page in the browser.
 *  - **Same app, for an app.** An app has no domain; its package is its identity.
 *
 * It never crosses between the two: a web sign-in followed by an app's form is not one sign-in.
 */
object CodeFollowUp {

    /** Five minutes: long enough for a slow SMS-or-app chooser page, short enough to mean "just now". */
    const val WINDOW_MILLIS = 5 * 60_000L

    /** What was just filled, and where. Holds an id, never a secret. */
    data class Pending(
        val itemId: String,
        val packageName: String?,
        val webDomain: String?,
        val filledAt: Long
    )

    /** Does [pending] belong to a form in [packageName] / [webDomain], seen at [now]? */
    fun applies(pending: Pending, packageName: String?, webDomain: String?, now: Long): Boolean {
        val age = now - pending.filledAt
        if (age < 0 || age > WINDOW_MILLIS) return false

        val thenSite = siteOf(pending.webDomain)
        val nowSite = siteOf(webDomain)
        if (thenSite != null || nowSite != null) return thenSite != null && thenSite == nowSite

        val thenApp = pending.packageName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val nowApp = packageName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return thenApp != null && thenApp == nowApp
    }

    /**
     * The registrable domain, near enough: the last two labels, or three where the second-to-last
     * looks like a country's own second level (`co.uk`, `com.au`). Not the public suffix list —
     * this module has no network and no data file — and the cost of the approximation is bounded:
     * at worst two sites under one unusual suffix are taken as one, for five minutes, and what is
     * offered is a row the person still has to tap.
     */
    fun siteOf(domain: String?): String? {
        val host = AutofillMatch.hostOf(domain) ?: return null
        if (host.all { it.isDigit() || it == '.' } || ':' in host) return host
        val labels = host.split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return labels.joinToString(".")
        val tld = labels.last()
        val second = labels[labels.size - 2]
        val take = if (tld.length == 2 && second in COUNTRY_SECOND_LEVELS) 3 else 2
        return labels.takeLast(take).joinToString(".")
    }

    private val COUNTRY_SECOND_LEVELS = setOf("co", "com", "net", "org", "gov", "ac", "edu", "ne", "or")
}
