package com.secrets.app.ui.items

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.text.format.DateUtils
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.operations.suite.ui.fields.SuiteTextField
import com.operations.vaultkit.VaultGroups
import com.operations.vaultkit.VaultItem
import com.operations.vaultkit.VaultItemKind
import com.operations.vaultkit.VaultSearch
import com.operations.vaultkit.VaultSort
import com.secrets.app.data.SecretsPrefs
import com.secrets.app.data.VaultStore
import com.secrets.app.ui.common.ownerLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Everything in the vault, in one list.
 *
 * No folders. A household vault has tens of items, not thousands, and a folder tree is a filing
 * system somebody has to maintain in order for search to work worse than it would have anyway. What
 * is here instead: a search box that never looks at a secret ([VaultSearch]), and one filter that
 * answers the only structural question this vault actually has — *did I put this here, or did one of
 * the apps?*
 */
class ItemsViewModel(
    private val store: VaultStore,
    private val prefs: SecretsPrefs
) : ViewModel() {

    /** Which slice of the vault is on screen. */
    enum class Filter(val label: String) { ALL("All"), MINE("Mine"), MANAGED("From apps") }

    data class State(
        val query: String = "",
        val filter: Filter = Filter.ALL,
        val sort: VaultSort = VaultSort.NAME,
        /**
         * What the list draws: one row per site, or per item where a site has only one.
         *
         * Flat while somebody is searching. A search is a different act from browsing — the answer
         * to "where did I put the council login" is that login, not a folder it might be in — and a
         * collapsed group would hide the thing that matched.
         */
        val rows: List<VaultGroups.Row> = emptyList(),
        /** Which sites are open, by host. Kept here so scrolling and redrawing do not close them. */
        val expanded: Set<String> = emptySet(),
        val total: Int = 0,
        val managedCount: Int = 0
    ) {

        /** Every item on screen, which is what "nothing matches" has to be decided from. */
        val items: List<VaultItem> get() = VaultGroups.flatten(rows)
    }

    private val _state = MutableStateFlow(
        State(
            filter = if (prefs.showManaged) Filter.ALL else Filter.MINE,
            sort = VaultSort.fromKey(prefs.sort)
        )
    )
    val state: StateFlow<State> = _state.asStateFlow()

    /** Recompute from the document. Called on every document change and on every keystroke. */
    fun refresh() {
        val document = store.document.value
        val live = document?.live.orEmpty()
        val filtered = when (_state.value.filter) {
            Filter.ALL -> live
            Filter.MINE -> live.filterNot { it.isManaged }
            Filter.MANAGED -> live.filter { it.isManaged }
        }
        val query = _state.value.query
        val sort = _state.value.sort
        val found = VaultSearch.search(filtered, query)
        val rows = if (query.isBlank()) {
            VaultGroups.group(found, sort)
        } else {
            // A search is ranked by how well each item matches — unless somebody has asked for a
            // date order, in which case "the bank login I used last" is the question being asked.
            val ordered = if (sort == VaultSort.NAME) found else found.sortedWith(sort.itemOrder)
            ordered.map { VaultGroups.Row(site = null, items = listOf(it)) }
        }
        _state.value = _state.value.copy(
            rows = rows,
            // A site that is no longer on screen is not an open folder waiting to be found again.
            expanded = _state.value.expanded.intersect(rows.mapNotNull { it.site }.toSet()),
            total = live.size,
            managedCount = live.count { it.isManaged }
        )
    }

    /** Open or close a site. */
    fun onToggleSite(site: String) {
        val expanded = _state.value.expanded
        _state.value = _state.value.copy(
            expanded = if (site in expanded) expanded - site else expanded + site
        )
    }

    fun onQuery(query: String) {
        _state.value = _state.value.copy(query = query)
        refresh()
    }

    fun onFilter(filter: Filter) {
        _state.value = _state.value.copy(filter = filter)
        prefs.showManaged = filter != Filter.MINE
        refresh()
    }

    fun onSort(sort: VaultSort) {
        _state.value = _state.value.copy(sort = sort)
        prefs.sort = sort.key
        refresh()
    }

    class Factory(
        private val store: VaultStore,
        private val prefs: SecretsPrefs
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ItemsViewModel(store, prefs) as T
    }
}

@Composable
fun ItemsScreen(vm: ItemsViewModel, store: VaultStore, onOpen: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val document by store.document.collectAsStateWithLifecycle()

    // The list is derived from the document, so it has to be recomputed when the document changes —
    // which happens on every save, including saves made by *another app* mirroring a credential
    // while this screen is open.
    androidx.compose.runtime.LaunchedEffect(document) { vm.refresh() }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        SuiteTextField(
            label = "Search",
            value = state.query,
            onValueChange = vm::onQuery,
            capitalise = KeyboardCapitalization.None,
            supporting = "Titles, usernames, addresses and notes — never the secrets themselves.",
            leading = { Icon(Icons.Filled.Search, contentDescription = null) }
        )

        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ItemsViewModel.Filter.entries.forEach { filter ->
                FilterChip(
                    selected = state.filter == filter,
                    onClick = { vm.onFilter(filter) },
                    label = { Text(filter.label) }
                )
            }
            Spacer(Modifier.weight(1f))
            SortMenu(sort = state.sort, onSort = vm::onSort)
        }

        Spacer(Modifier.height(8.dp))

        if (state.rows.isEmpty()) {
            EmptyList(query = state.query, total = state.total)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in state.rows) {
                    if (!row.isGroup) {
                        item(key = row.lead.id) {
                            ItemRow(item = row.lead, sort = state.sort, onOpen = { onOpen(row.lead.id) })
                        }
                        continue
                    }

                    val site = row.site.orEmpty()
                    val open = site in state.expanded
                    item(key = "site-$site") {
                        SiteRow(row = row, open = open, onToggle = { vm.onToggleSite(site) })
                    }
                    if (open) {
                        items(row.items, key = { it.id }) { item ->
                            ItemRow(
                                item = item,
                                sort = state.sort,
                                onOpen = { onOpen(item.id) },
                                inset = true
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}

/**
 * Everything filed at one address, as one line.
 *
 * Shut by default, which is the whole point: the household has one bank, not three, and a list that
 * says so is a list they can read. What it shows instead of a username is how many sign-ins are
 * behind it — because the question the row has to answer before it is opened is *is what I want in
 * here*, and a count answers that better than the first of three usernames would.
 */
@Composable
private fun SiteRow(row: VaultGroups.Row, open: Boolean, onToggle: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)) {
        Row(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(row.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = listOfNotNull(
                        "${row.items.size} sign-ins",
                        row.subtitle,
                        "passkey".takeIf { row.hasPasskey }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (row.favourite) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = "Favourite",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Icon(
                imageVector = if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (open) "Close ${row.label}" else "Open ${row.label}"
            )
        }
    }
}

@Composable
private fun ItemRow(item: VaultItem, sort: VaultSort, onOpen: () -> Unit, inset: Boolean = false) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (inset) 24.dp else 0.dp)
            .clickable(onClick = onOpen)
    ) {
        Row(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleSmall)
                val subtitle = subtitleFor(item)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Under a date order, the date the list is sorted by — otherwise the order looks
                // arbitrary to somebody who cannot see why the wifi password is above the bank.
                dateLineFor(item, sort)?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
            if (item.favourite) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = "Favourite",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * The one line under a title.
 *
 * For something you typed in, the username — which is what you were looking for when you opened the
 * list. For something an app mirrored, *which app*, because "Finance" answers the question a person
 * scrolling past a row called "USAA access token" is actually asking: do I own this, or does the
 * software?
 */
private fun subtitleFor(item: VaultItem): String? = when {
    item.isManaged -> ownerLabel(item)?.let { "$it · ${item.kind.label}" } ?: item.kind.label
    // A passkey is worth naming in the list rather than leaving to be discovered on the way in:
    // it is the row where "what is my password here" has the answer "you do not have one".
    item.hasPasskey -> listOf("Passkey", item.username).filter { it.isNotBlank() }.joinToString(" · ")
    item.username.isNotBlank() -> item.username
    item.kind != VaultItemKind.LOGIN -> item.kind.label
    else -> null
}

private fun dateLineFor(item: VaultItem, sort: VaultSort): String? = when (sort) {
    VaultSort.NAME -> null
    VaultSort.CREATED -> item.createdAt.takeIf { it > 0 }?.let { "Added ${relative(it)}" }
    VaultSort.LAST_USED -> item.lastUsedAt?.let { "Used ${relative(it)}" } ?: "Never used"
}

private fun relative(time: Long): String =
    DateUtils.getRelativeTimeSpanString(
        time,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE
    ).toString()

/** The order the list is drawn in, behind one button rather than three more chips. */
@Composable
private fun SortMenu(sort: VaultSort, onSort: (VaultSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        TextButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(sort.label)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            VaultSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        open = false
                        onSort(option)
                    },
                    trailingIcon = if (option == sort) {
                        { Icon(Icons.Filled.Check, contentDescription = "Selected") }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@Composable
private fun EmptyList(query: String, total: Int) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = when {
                query.isNotBlank() -> "Nothing matches “$query”."
                total == 0 -> "The vault is empty."
                else -> "Nothing here under this filter."
            },
            style = MaterialTheme.typography.bodyLarge
        )
        if (query.isBlank() && total == 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Add a login with the button below — or connect something in Finance or " +
                    "Citation, and the credential will be filed here on its own.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
