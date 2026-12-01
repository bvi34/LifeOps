package com.secrets.app.ui.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.operations.suite.ui.fields.SuiteNoteField
import com.operations.suite.ui.fields.SuiteTextField
import com.operations.vaultkit.PasswordGenerator
import com.operations.vaultkit.PasswordRecipe
import com.operations.vaultkit.Totp
import com.operations.vaultkit.TotpConfig
import com.operations.vaultkit.VaultField
import com.operations.vaultkit.VaultItem
import com.operations.vaultkit.VaultItemKind
import com.operations.vaultkit.VaultPasskey
import com.secrets.app.data.SecretsPrefs
import com.secrets.app.data.VaultStore
import com.secrets.app.ui.common.SecretClipboard
import com.secrets.app.ui.common.SecretValue
import com.secrets.app.ui.common.StrengthBar
import com.secrets.app.ui.common.ownerLabel
import com.secrets.app.ui.scan.SecureCaptureActivity
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One item, read and written on the same screen.
 *
 * There is no separate "view" mode. A vault whose items are read-only until you press a pencil is a
 * vault where changing a password is four taps, and the read-only mode was protecting nothing —
 * anybody who has the screen open already has the passwords. What *is* protected is the value
 * itself, which stays masked until it is revealed, one field at a time (see
 * [com.secrets.app.ui.common.SecretValue]).
 *
 * Changes are saved when Save is pressed, not as they are typed. A save re-seals and rewrites the
 * whole file, so saving per keystroke would be wasteful — but the real reason is that a
 * half-typed password written to the vault is a password that no longer opens anything, and an
 * editor that autosaves gives nobody the chance to change their mind. Leaving without saving keeps
 * what was there before, which is the behaviour a text field in a vault should have.
 */
class ItemViewModel(
    private val store: VaultStore,
    private val itemId: String?
) : ViewModel() {

    data class State(
        val item: VaultItem,
        val isNew: Boolean,
        /** The item as it was opened (or last saved) — what "dirty" and "cancel" are measured from. */
        val original: VaultItem = item,
        val dirty: Boolean = false,
        val gone: Boolean = false,
        /**
         * Whether the password box is open.
         *
         * Shut by default on an item that already has a password: the screen shows that password
         * masked, with reveal and copy, and a box to type a replacement only appears behind *New
         * password*. A password that is always one stray keystroke from being overwritten is not
         * one anybody should be looking at in an editable field. Open from the start on a new item,
         * or one with no password yet, because there is nothing there to protect.
         */
        val editingSecret: Boolean = isNew || item.secret.isEmpty(),
        /** What has been typed into the box. Empty means "keep the old one", not "blank it". */
        val draftSecret: String = ""
    )

    private val _state = MutableStateFlow(
        (store.document.value?.item(itemId.orEmpty()) ?: blank()).let { item ->
            State(item = item, isNew = itemId == null || store.document.value?.item(itemId) == null)
        }
    )
    val state: StateFlow<State> = _state.asStateFlow()

    private fun blank(): VaultItem {
        val now = System.currentTimeMillis()
        return VaultItem(id = UUID.randomUUID().toString(), createdAt = now, updatedAt = now)
    }

    private fun edit(block: (VaultItem) -> VaultItem) {
        val current = _state.value
        val item = block(current.item)
        // Measured against what was opened, so opening "New password" and cancelling it — or typing
        // and deleting — does not leave a save behind that changes nothing but the timestamp.
        _state.value = current.copy(item = item, dirty = item != current.original)
    }

    fun setTitle(value: String) = edit { it.copy(title = value) }
    fun setUsername(value: String) = edit { it.copy(username = value) }
    /**
     * Type into the password box. An empty box keeps the password the item already had, so opening
     * *New password* and saving without typing anything does not wipe it.
     */
    fun setSecret(value: String) {
        _state.value = _state.value.copy(draftSecret = value)
        val original = _state.value.original.secret
        edit { it.copy(secret = value.ifEmpty { original }) }
    }

    /** Open the box for a replacement password. */
    fun startNewSecret() {
        _state.value = _state.value.copy(editingSecret = true, draftSecret = "")
    }

    /** Close the box and put the password back to what it was. */
    fun cancelNewSecret() {
        val original = _state.value.original.secret
        _state.value = _state.value.copy(editingSecret = false, draftSecret = "")
        edit { it.copy(secret = original) }
    }
    fun setUrl(value: String) = edit { it.copy(url = value) }
    fun setNote(value: String) = edit { it.copy(note = value) }
    fun setKind(kind: VaultItemKind) = edit { it.copy(kind = kind) }
    fun setFavourite(value: Boolean) = edit { it.copy(favourite = value) }

    fun setTags(raw: String) = edit { item ->
        item.copy(tags = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() })
    }

    fun addField() = edit { it.copy(fields = it.fields + VaultField(name = "", value = "")) }

    fun setField(index: Int, field: VaultField) = edit { item ->
        item.copy(fields = item.fields.mapIndexed { i, existing -> if (i == index) field else existing })
    }

    fun removeField(index: Int) = edit { item ->
        item.copy(fields = item.fields.filterIndexed { i, _ -> i != index })
    }

    fun generate() = setSecret(PasswordGenerator.password(PasswordRecipe.DEFAULT).value)

    /**
     * Note that something on this item was just used — copied off this screen.
     *
     * Written straight to the vault rather than waiting for Save, because it is not an edit: it is
     * true whether or not the edits on screen are kept. The save that may follow does not undo it
     * (see `VaultItem.keepingReplaced`).
     */
    fun markUsed() {
        if (_state.value.isNew) return
        val id = _state.value.item.id
        viewModelScope.launch { store.mutate { it.markUsed(id, System.currentTimeMillis()) } }
    }

    /**
     * Take a second-factor seed, in either shape a site hands one over.
     *
     * Returns false for anything that will not produce codes, so the screen can say so while it is
     * still fixable. Storing an unusable seed would mean an item that shows nothing, or worse shows
     * six confident and wrong digits, and finding that out at a sign-in page is finding it out at
     * the worst possible moment.
     */
    fun setTotp(raw: String): Boolean {
        val parsed = Totp.parse(raw) ?: return false
        edit { it.copy(totp = parsed) }
        return true
    }

    fun clearTotp() = edit { it.copy(totp = null) }

    /**
     * Throw away the passwords this item used to have.
     *
     * Like every other edit on this screen it takes effect on Save, which is the behaviour somebody
     * pressing a button labelled "forget" in a vault should get: a chance to leave without it having
     * happened.
     */
    fun clearHistory() = edit { it.copy(history = emptyList()) }

    /**
     * Write the item back, if anything changed and there is anything to write.
     *
     * An untouched new item is discarded rather than saved: opening "add", thinking better of it and
     * pressing back should not leave an untitled row in the vault.
     */
    fun save(onDone: () -> Unit = {}) {
        val current = _state.value
        if (!current.dirty) {
            onDone()
            return
        }
        val item = current.item
        // A second factor on its own is a real item — a seed with no password beside it is exactly
        // what somebody adds when the password lives in their head and the codes do not.
        if (item.title.isBlank() && item.secret.isBlank() && item.username.isBlank() && !item.hasTotp) {
            onDone()
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            store.mutate { it.upsert(item.copy(updatedAt = now), now) }
            // Re-read rather than keep the copy on screen: the save may have filed the old password
            // in the history, and the history is what the next look at this item should show.
            val saved = store.document.value?.item(item.id) ?: item
            _state.value = State(item = saved, isNew = false)
            onDone()
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            store.mutate { it.delete(_state.value.item.id, System.currentTimeMillis()) }
            _state.value = _state.value.copy(gone = true, dirty = false)
            onDone()
        }
    }

    class Factory(
        private val store: VaultStore,
        private val itemId: String?
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ItemViewModel(store, itemId) as T
    }
}

@Composable
fun ItemScreen(
    vm: ItemViewModel,
    prefs: SecretsPrefs,
    onDone: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val item = state.item
    var confirmDelete by remember { mutableStateOf(false) }
    var kindMenu by remember { mutableStateOf(false) }

    var showHistory by remember { mutableStateOf(false) }

    fun copy(label: String, value: String) {
        SecretClipboard.copy(context, label, value, prefs.clipboardClearSeconds)
    }

    /** A copy of something that signs in — which is what "last used" means for this item. */
    fun copyToUse(label: String, value: String) {
        copy(label, value)
        vm.markUsed()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (item.isManaged) {
            ManagedBanner(item)
        }

        SuiteTextField(
            label = "Name",
            value = item.title,
            onValueChange = vm::setTitle,
            placeholder = "What is this for?"
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { kindMenu = true }) { Text(item.kind.label) }
            DropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }) {
                VaultItemKind.entries.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(kind.label) },
                        onClick = {
                            vm.setKind(kind)
                            kindMenu = false
                        }
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Favourite", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = item.favourite, onCheckedChange = vm::setFavourite)
        }

        if (item.kind != VaultItemKind.NOTE) {
            SuiteTextField(
                label = "Username",
                value = item.username,
                onValueChange = vm::setUsername,
                capitalise = KeyboardCapitalization.None,
                trailing = {
                    if (item.username.isNotBlank()) {
                        IconButton(onClick = { copyToUse("Username", item.username) }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy username")
                        }
                    }
                }
            )
        }

        item.passkey?.let { PasskeyCard(it) }

        // A passkey is the credential; there is no password beside it to set, and a "Set key" box
        // under one would invite somebody to type over a private key.
        if (!item.hasPasskey) {
            SecretCard(
                state = state,
                onCopy = { copyToUse(item.kind.secretLabel, state.original.secret) },
                onHistory = { showHistory = true },
                onNew = vm::startNewSecret,
                onType = vm::setSecret,
                onGenerate = vm::generate,
                onCancel = vm::cancelNewSecret
            )
        }

        // Offered for anything a person owns. A mirrored credential is read back by the app that
        // filed it and by nothing else, so a second factor on one would be a seed nobody ever asks
        // for — though one that somehow exists is still shown rather than hidden. A second factor
        // beside a passkey is a belt beside a belt: the passkey already is one.
        if ((!item.isManaged && !item.hasPasskey) || item.hasTotp) {
            TotpSection(
                config = item.totp,
                clipboardClearSeconds = prefs.clipboardClearSeconds,
                onCopied = vm::markUsed,
                onSet = vm::setTotp,
                onClear = vm::clearTotp
            )
        }

        if (item.kind == VaultItemKind.LOGIN) {
            SuiteTextField(
                label = "Address",
                value = item.url,
                onValueChange = vm::setUrl,
                capitalise = KeyboardCapitalization.None,
                placeholder = "https://"
            )
        }

        item.fields.forEachIndexed { index, field ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SuiteTextField(
                            label = "Field",
                            value = field.name,
                            onValueChange = { vm.setField(index, field.copy(name = it)) },
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.removeField(index) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove field")
                        }
                    }
                    SuiteTextField(
                        label = "Value",
                        value = field.value,
                        onValueChange = { vm.setField(index, field.copy(value = it)) },
                        capitalise = KeyboardCapitalization.None
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = field.secret,
                            onClick = { vm.setField(index, field.copy(secret = !field.secret)) },
                            label = { Text(if (field.secret) "Hidden" else "Shown") }
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { copy(field.name.ifBlank { "Field" }, field.value) }) {
                            Text("Copy")
                        }
                    }
                }
            }
        }

        OutlinedButton(onClick = vm::addField) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add a field")
        }

        SuiteTextField(
            label = "Tags",
            value = item.tags.joinToString(", "),
            onValueChange = vm::setTags,
            supporting = "Comma separated. Tags are how this vault is organised; there are no folders."
        )

        SuiteNoteField(
            label = "Note",
            value = item.note,
            onValueChange = vm::setNote
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { vm.save(onDone) }) { Text(if (state.isNew) "Add" else "Save") }
            if (!state.isNew) {
                OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete") }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    if (showHistory) {
        HistoryDialog(
            item = item,
            current = state.original,
            onCopy = { value -> copy("Previous ${item.kind.secretLabel.lowercase()}", value) },
            onForget = vm::clearHistory,
            onDismiss = { showHistory = false }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this item?") },
            text = {
                Text(
                    if (item.isManaged) {
                        "This credential belongs to ${ownerLabel(item) ?: "another app"}. Deleting it " +
                            "here does not disconnect anything — but it does mean this credential will " +
                            "not come back after a restore."
                    } else {
                        "This cannot be undone. The item is removed from the vault and from every " +
                            "backup taken after now."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete(onDone)
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
            }
        )
    }
}

/**
 * The banner over a credential another app filed here.
 *
 * It says who owns it and what editing it means, because the answer is not obvious and is not
 * "nothing": the owning app reads this value back through the broker, so changing it here changes
 * what Finance sends to a bank. That is occasionally exactly what somebody wants — pasting in a
 * freshly rotated API token without walking through the app's own set-up screen — and it is
 * otherwise a good way to break a connection, so it is said plainly rather than left to be
 * discovered.
 */
@Composable
private fun ManagedBanner(item: VaultItem) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "Filed here by ${ownerLabel(item) ?: "another app"}",
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = "That app reads this value back from the vault, so what you type here is what " +
                    "it will use. It is also why this credential survives a restore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            item.ref?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/**
 * The second factor: the seed if there is one, the offer to add one if there is not.
 *
 * ## Why a password manager holds these at all
 *
 * The usual objection is that keeping both factors in one place collapses two factors into one, and
 * it is a real objection — but it is an argument about *where the vault is*, not about what is in
 * it. This vault is on a phone, behind a passphrase that is not on the phone, in an app that cannot
 * reach the network. The thing two-factor authentication defends against is somebody who has the
 * password and is not here: a leaked database, a reused password, a phishing page. None of those
 * gets them this file, and somebody who *does* have this file and its passphrase has the password
 * anyway.
 *
 * What the household actually had before this existed was a separate authenticator app whose seeds
 * live in its own store, die with the phone, and are the one credential that cannot be reissued
 * without a support line. That is the comparison this replaces, and it is not close.
 */
@Composable
private fun TotpSection(
    config: TotpConfig?,
    clipboardClearSeconds: Int,
    onCopied: () -> Unit,
    onSet: (String) -> Boolean,
    onClear: () -> Unit
) {
    if (config == null) {
        AddTotpCard(onSet = onSet)
    } else {
        TotpCard(
            config = config,
            clipboardClearSeconds = clipboardClearSeconds,
            onCopied = onCopied,
            onClear = onClear
        )
    }
}

/**
 * Six digits and the seconds they have left.
 *
 * The code is **not masked**, unlike every other secret on this screen, and that is the right way
 * round rather than an oversight: it exists to be read off the screen and typed into something else
 * within half a minute, it is worthless the moment it expires, and a reveal button in front of it
 * would be a tap between somebody and the only thing they came here for. What stays masked is the
 * seed, which is never shown at all — there is no button here that puts it on screen, because the
 * only reason to look at it is to move it to another authenticator, and that is what the QR code
 * the site still has is for.
 */
@Composable
private fun TotpCard(
    config: TotpConfig,
    clipboardClearSeconds: Int,
    onCopied: () -> Unit,
    onClear: () -> Unit
) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    // Twice a second rather than once: at one tick per second the countdown visibly skips a number
    // whenever the tick and the clock's second drift apart, which they do within a minute.
    LaunchedEffect(config) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }

    val code = Totp.code(config, now)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shield, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Second factor", style = MaterialTheme.typography.titleSmall)
                    val subtitle = listOfNotNull(
                        config.label.takeIf { it.isNotBlank() },
                        config.unusualSettings
                    ).joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove the second factor")
                }
            }

            if (code == null) {
                // A seed that will not decode: hand-edited, or merged out of an odd archive. Saying
                // so is the only useful thing left — silently showing nothing would look like a bug
                // in the app rather than a problem with the seed.
                Text(
                    text = "This seed will not produce codes. Remove it and add the key again from " +
                        "the site's own two-factor page.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = code.grouped,
                        // Monospace and large: this is a number somebody reads off a screen while
                        // looking at a different device, which is the worst possible reading
                        // condition and the one every other choice on this row is made for.
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${code.secondsRemaining}s",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(onClick = {
                        // An expired code is neither a secret nor any use, so it leaves the
                        // clipboard when it stops working rather than on the vault's general
                        // timer — unless the household asked for the clipboard never to be cleared,
                        // which is a setting rather than an oversight.
                        val clearIn = if (clipboardClearSeconds == 0) 0 else code.secondsRemaining
                        SecretClipboard.copy(context, "Code", code.digits, clearIn)
                        onCopied()
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy the code")
                    }
                }
                LinearProgressIndicator(
                    progress = { code.fractionRemaining },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "From this phone's clock. If codes are refused, check the time is set " +
                        "automatically — nothing here can ask a time server.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

/**
 * The offer to add one, folded away until it is wanted.
 *
 * Collapsed because most items have no second factor and never will, and a permanently open text
 * field asking for a key is a field on every screen that most people have to read past to reach the
 * address box.
 *
 * Two ways in, and both matter. **Scanning** is what a site expects — it puts a QR code on screen
 * and assumes an authenticator is pointed at it — and it is the only one that does not involve
 * somebody transcribing thirty-two characters of Base32 without a typo. **Typing** is the one that
 * still works when the camera is declined, when the code is on the same screen as the scanner, or
 * when the seed arrived in an email; every site that shows a QR code also offers the same key as
 * text behind a "can't scan it?" link. Neither is a fallback for the other.
 *
 * The scanner is this module's only use of the camera, it opens only on a tap, nothing is recorded,
 * and it runs behind `FLAG_SECURE` because what is in front of the lens is a picture of a seed (see
 * [SecureCaptureActivity]). The decode is zxing's plain-Java one, in this process — a QR code is
 * never uploaded anywhere to be read.
 */
@Composable
private fun AddTotpCard(onSet: (String) -> Boolean) {
    var open by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf("") }
    var rejected by remember { mutableStateOf(false) }
    var scanRejected by remember { mutableStateOf(false) }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        // A null payload is a cancelled scan — somebody backed out of the camera, or declined the
        // permission, and neither is an error worth a message.
        val contents = result.contents ?: return@rememberLauncherForActivityResult
        if (onSet(contents)) {
            open = false
            raw = ""
            rejected = false
            scanRejected = false
        } else {
            // A QR code that scanned perfectly and is not a seed — a wifi code, a URL, somebody
            // else's pairing code. Saying which of the two went wrong is the difference between
            // "try again" and "you are pointing at the wrong thing".
            open = true
            scanRejected = true
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shield, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Add a second factor", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Scan the site's QR code, or type the key it shows beside it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = {
                    scanRejected = false
                    scanner.launch(
                        ScanOptions()
                            .setCaptureActivity(SecureCaptureActivity::class.java)
                            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Point the camera at the site's two-factor QR code")
                            .setBeepEnabled(false)
                            .setOrientationLocked(false)
                    )
                }) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Scan")
                }
                TextButton(onClick = { open = !open }) {
                    Text(if (open) "Hide the key box" else "Type it instead")
                }
            }

            if (scanRejected) {
                Text(
                    text = "That code scanned, but it is not a two-factor setup key. Make sure it " +
                        "is the one on the site's two-factor page.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (open) {
                SuiteTextField(
                    label = "Setup key",
                    value = raw,
                    onValueChange = {
                        raw = it
                        rejected = false
                    },
                    capitalise = KeyboardCapitalization.None,
                    isError = rejected,
                    supporting = if (rejected) {
                        "That is not a setup key. Look for “can't scan the code?” on the site's " +
                            "two-factor page — it shows the same key as text."
                    } else {
                        "The key the site shows beside its QR code, or the whole otpauth:// link."
                    }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            if (onSet(raw)) {
                                raw = ""
                                open = false
                                rejected = false
                            } else {
                                rejected = true
                            }
                        },
                        enabled = raw.isNotBlank()
                    ) { Text("Add") }
                    TextButton(onClick = {
                        open = false
                        raw = ""
                        rejected = false
                    }) { Text("Cancel") }
                }
            }
        }
    }
}

/**
 * The password, in the three parts a person actually wants from it.
 *
 *  - **The one that works**, masked, with reveal and copy — what somebody opening a login is there
 *    for nine times in ten.
 *  - **History** — the ones that used to work, and when each stopped. See [HistoryDialog].
 *  - **New password** — a box to type a replacement, with the generator beside it. Behind a button
 *    rather than always open, so the working password is never sitting in an editable field one
 *    stray keystroke from being lost. Cancel puts it back; nothing changes until Save, and when it
 *    does the old one goes into the history on its own.
 *
 * A new item, or one with no password yet, skips straight to the box: there is nothing to reveal,
 * copy or protect.
 */
@Composable
private fun SecretCard(
    state: ItemViewModel.State,
    onCopy: () -> Unit,
    onHistory: () -> Unit,
    onNew: () -> Unit,
    onType: (String) -> Unit,
    onGenerate: () -> Unit,
    onCancel: () -> Unit
) {
    val item = state.item
    val label = item.kind.secretLabel
    val hasCurrent = state.original.secret.isNotEmpty()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasCurrent) {
                SecretValue(
                    value = state.original.secret,
                    label = if (state.editingSecret) "Current ${label.lowercase()}" else label,
                    onCopy = onCopy
                )
            }

            if (state.editingSecret) {
                SuiteTextField(
                    label = if (hasCurrent) "New ${label.lowercase()}" else label,
                    value = state.draftSecret,
                    onValueChange = onType,
                    capitalise = KeyboardCapitalization.None,
                    supporting = if (hasCurrent) {
                        "Replaces the current one when you save. The old one is kept in the history."
                    } else {
                        null
                    },
                    trailing = {
                        IconButton(onClick = onGenerate) {
                            Icon(Icons.Filled.Casino, contentDescription = "Generate")
                        }
                    }
                )
                if (state.draftSecret.isNotEmpty()) {
                    StrengthBar(secret = state.draftSecret)
                }
            }

            if (hasCurrent) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // A mirrored credential is replaced by its app on a schedule and keeps no
                    // history (see VaultItem.history), so there is nothing behind this button.
                    if (!item.isManaged && !state.isNew) {
                        OutlinedButton(onClick = onHistory) {
                            Icon(Icons.Filled.History, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("History")
                        }
                    }
                    if (state.editingSecret) {
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    } else {
                        OutlinedButton(onClick = onNew) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("New ${label.lowercase()}")
                        }
                    }
                }
            }
        }
    }
}

/**
 * The passwords this item used to have, and when each was changed.
 *
 * ## Why this is in a password manager and not an oversight in one
 *
 * The most common way to lose an account is not forgetting a password, it is *changing* one. The
 * form said it saved and stored something else; the change never committed; the tablet in the
 * kitchen is still signed in on the old one and will ask for it the next time somebody opens it.
 * Each of those is ten seconds' work for a person who can see what the password was this morning,
 * and an account-recovery phone call for a person who cannot.
 *
 * ## And why it is behind a button
 *
 * Because it is reference material, not the item. Each is masked like any other secret and revealed
 * one at a time, so a screenshot of this open is not a screenshot of five passwords.
 */
@Composable
private fun HistoryDialog(
    item: VaultItem,
    current: VaultItem,
    onCopy: (String) -> Unit,
    onForget: () -> Unit,
    onDismiss: () -> Unit
) {
    val label = item.kind.secretLabel.lowercase()
    val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    val history = item.history
    // The current password was set when the newest one in the history was replaced — or, with no
    // history, when the item was made.
    val currentSince = current.history.firstOrNull()?.replacedAt ?: current.createdAt.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.History, contentDescription = null) },
        title = { Text("${item.kind.secretLabel} history") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (currentSince != null) {
                        "Current $label set ${format.format(Date(currentSince))}."
                    } else {
                        "Current $label: no date recorded."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (history.isEmpty()) {
                    Text(
                        text = if (current.history.isNotEmpty()) {
                            "Previous ${label}s will be forgotten when you save."
                        } else {
                            "No previous ${label}s yet. When you replace this one, the old one is kept " +
                                "here so a change that did not take can be undone."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    history.forEach { version ->
                        SecretValue(
                            value = version.secret,
                            label = "Changed ${format.format(Date(version.replacedAt))}",
                            onCopy = { onCopy(version.secret) }
                        )
                    }
                    Text(
                        text = "Keeps the last ${VaultItem.HISTORY_LIMIT}. Forgetting takes effect when you save.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = if (history.isNotEmpty()) {
            { TextButton(onClick = onForget) { Text("Forget these") } }
        } else {
            null
        }
    )
}

/**
 * A passkey, shown and not editable.
 *
 * Every other secret on this screen is a text box, because every other secret is something a person
 * typed and may need to retype. A passkey is a key pair a site and this app agreed on: the private
 * half is not a value anybody transcribes, retyping it is not a thing that can succeed, and the only
 * meaningful edits are the two already on this screen — rename it, or delete it.
 *
 * So there is no reveal and no copy. Not out of caution about the person holding the phone, who has
 * the vault open anyway, but because there is nowhere to paste it: a passkey is used by signing a
 * challenge, which is what the system's own dialog asks this app to do. Putting the key on screen
 * would be offering a value that cannot be used and can only leak.
 *
 * What is shown instead is what somebody actually needs to recognise it by — which site, which
 * account, and when it was made — and the one fact that is genuinely load-bearing: deleting it here
 * ends the ability to sign in with it, and unlike a password there is no copy anywhere to fall back
 * on.
 */
@Composable
private fun PasskeyCard(passkey: VaultPasskey) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Key, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Passkey", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = passkey.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = "Signs you in without a password. The private half never leaves the vault — " +
                    "it is used by signing what the site asks, not by being typed anywhere, which " +
                    "is why there is nothing here to reveal or copy.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (passkey.createdAt > 0) {
                Text(
                    text = "Made ${DateFormat.getDateInstance().format(Date(passkey.createdAt))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Text(
                text = "Because it rides the vault into your backup, it survives a new phone — " +
                    "which a passkey kept in the phone itself does not. Deleting it here is the end " +
                    "of it: a passkey has no forgotten-password link behind it, so getting back in " +
                    "would mean that site\'s account recovery.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}
