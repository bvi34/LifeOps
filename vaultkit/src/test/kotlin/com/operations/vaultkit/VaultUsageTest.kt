package com.operations.vaultkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * "Last used", and the two list orders it and the creation date feed.
 *
 * The tests that matter are about what a use is *not*: not an edit (no timestamp moved, no history
 * written, no merge decided by it), and not something a save made from an older copy can undo.
 */
class VaultUsageTest {

    private fun item(id: String, title: String = id, created: Long = 1, used: Long? = null, secret: String = "pw") =
        VaultItem(id = id, title = title, secret = secret, createdAt = created, updatedAt = created, lastUsedAt = used)

    @Test
    fun `marking used stamps the time and nothing else`() {
        val doc = VaultDocument(items = listOf(item("a")))
        val used = doc.markUsed("a", 500).item("a")!!
        assertEquals(500L, used.lastUsedAt)
        assertEquals(1L, used.updatedAt)
        assertEquals(emptyList<VaultSecretVersion>(), used.history)
    }

    @Test
    fun `marking a missing or deleted item changes nothing`() {
        val doc = VaultDocument(items = listOf(item("a"))).delete("a", 10)
        assertSame(doc, doc.markUsed("a", 20))
        assertSame(doc, doc.markUsed("nope", 20))
    }

    @Test
    fun `an older use never replaces a newer one`() {
        val doc = VaultDocument(items = listOf(item("a", used = 900)))
        assertSame(doc, doc.markUsed("a", 500))
    }

    @Test
    fun `saving a copy read before the use keeps the use`() {
        val stale = item("a")
        val doc = VaultDocument(items = listOf(stale)).markUsed("a", 500)
        val saved = doc.upsert(stale.copy(title = "Renamed", updatedAt = 600), 600).item("a")!!
        assertEquals("Renamed", saved.title)
        assertEquals(500L, saved.lastUsedAt)
    }

    @Test
    fun `a new password still files the old one alongside a kept use`() {
        val stale = item("a", secret = "old")
        val doc = VaultDocument(items = listOf(stale)).markUsed("a", 500)
        val saved = doc.upsert(stale.copy(secret = "new", updatedAt = 600), 600).item("a")!!
        assertEquals(listOf(VaultSecretVersion("old", 600)), saved.history)
        assertEquals(500L, saved.lastUsedAt)
    }

    @Test
    fun `deleting forgets when it was used`() {
        val doc = VaultDocument(items = listOf(item("a", used = 5))).delete("a", 10)
        assertNull(doc.items.single().lastUsedAt)
    }

    @Test
    fun `a merge keeps the later use whichever copy wins`() {
        val ours = VaultDocument(items = listOf(item("a", used = 900)))
        val theirs = VaultDocument(items = listOf(item("a", title = "Edited", used = 100).copy(updatedAt = 50)))
        val merged = VaultMerge.merge(ours, theirs, 1_000).document.item("a")!!
        assertEquals("Edited", merged.title)
        assertEquals(900L, merged.lastUsedAt)
    }

    @Test
    fun `sorting by created is newest first and ignores favourites`() {
        val rows = VaultGroups.group(
            listOf(item("old", created = 1).copy(favourite = true), item("new", created = 9)),
            VaultSort.CREATED
        )
        assertEquals(listOf("new", "old"), rows.map { it.lead.id })
    }

    @Test
    fun `sorting by last used puts never-used at the bottom`() {
        val rows = VaultGroups.group(
            listOf(item("never", title = "A"), item("recent", title = "Z", used = 9), item("older", title = "M", used = 3)),
            VaultSort.LAST_USED
        )
        assertEquals(listOf("recent", "older", "never"), rows.map { it.lead.id })
    }

    @Test
    fun `a group sorts by its most recently used login`() {
        val rows = VaultGroups.group(
            listOf(
                item("solo", title = "Solo", used = 5),
                item("b1", title = "Bank", used = 1).copy(url = "https://bank.example"),
                item("b2", title = "Bank", used = 8).copy(url = "https://bank.example")
            ),
            VaultSort.LAST_USED
        )
        assertEquals(listOf("b2", "solo"), rows.map { it.lead.id })
        assertEquals(listOf("b2", "b1"), rows.first().items.map { it.id })
    }

    @Test
    fun `an unknown sort key falls back to name`() {
        assertEquals(VaultSort.NAME, VaultSort.fromKey("bogus"))
        assertEquals(VaultSort.LAST_USED, VaultSort.fromKey("last-used"))
    }
}
