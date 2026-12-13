package com.prep.app.data

import android.content.Context
import android.content.SharedPreferences
import com.operations.backupkit.AppId
import com.operations.securestore.SecureStore
import com.operations.vaultkit.ManagedSecrets
import com.operations.vaultkit.SecretRef

/**
 * The household's Google Pollen API key, kept the way Finance keeps its bank tokens: a working copy
 * in Prep's own device-bound store (read on every fetch, whether or not anybody has unlocked
 * anything), mirrored into the Secrets vault so a restore onto a new phone brings it back. The
 * archive never holds it readable — the device store is excluded, and the vault is sealed.
 */
class PollenKey(private val context: Context) {

    private val prefs: SharedPreferences by lazy { SecureStore.open(context, STORE_NAME) }

    /** The key, from the device store or — after a restore — the vault. Null when neither has it. */
    fun read(): String? = ManagedSecrets.readThrough(
        REF,
        local = { prefs.getString(KEY, null)?.takeIf { it.isNotBlank() } },
        rehydrate = { prefs.edit().putString(KEY, it).apply() }
    )

    fun save(value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) {
            clear()
            return
        }
        prefs.edit().putString(KEY, clean).apply()
        ManagedSecrets.remember(REF, clean, ManagedSecrets.label(AppId.PREP, "Google Pollen API key"), AppId.PREP)
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
        ManagedSecrets.forget(REF)
    }

    companion object {
        /** Excluded from the archive by name — see BackupCoverageTest's EXCLUDED list. */
        const val STORE_NAME = "secure_prep_access"
        private const val KEY = "google_pollen_key"
        val REF = SecretRef(AppId.PREP.key, "google-pollen", "api-key")
    }
}
