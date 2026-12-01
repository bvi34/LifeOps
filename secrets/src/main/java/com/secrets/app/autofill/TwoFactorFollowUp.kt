package com.secrets.app.autofill

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.operations.suite.ui.SuiteNotifications
import com.operations.vaultkit.CodeFollowUp
import com.operations.vaultkit.Totp
import com.operations.vaultkit.VaultItem
import com.operations.vaultkit.VaultState
import com.secrets.app.R
import com.secrets.app.SecretsApp
import com.secrets.app.ui.common.SecretClipboard

/**
 * What happens after a password with a second factor is filled: the code, ready for the next screen.
 *
 * Three ways it is ready, and each covers a case the others miss:
 *
 *  - **On the clipboard** (as 1Password does), the moment the password goes in — for the code box
 *    that autofill cannot see, which is most of them inside apps.
 *  - **In the code box's own autofill list** — "Two-factor code" at the top, when the next form on
 *    the same site asks (see [CodeFollowUp] for "same"). Computed when it is tapped, so it is never
 *    the code from thirty seconds ago.
 *  - **In a notification** with a Copy button — for when the clipboard has been overwritten in the
 *    meantime, or the code is wanted on a screen nothing recognised.
 *
 * ## What it keeps, and what it does not
 *
 * The pending sign-in is held in memory, in this process, and is an item id plus where it was
 * filled — never a code and never a seed. It dies with the process, which is the right lifetime:
 * a code screen comes seconds after a password, not after a restart. The notification carries no
 * digits either. A code on a lock screen is readable by anybody holding the phone, and a code
 * printed at posting time is wrong half a minute later; Copy works the current one out when it is
 * pressed, from the vault, which therefore has to be open.
 *
 * No network, no push service: this is the vault noticing its own fill, not a server pushing a
 * prompt. See `docs/SECRETS.md` for why real push approval is not something a third-party app can
 * receive.
 */
object TwoFactorFollowUp {

    @Volatile
    private var pending: CodeFollowUp.Pending? = null

    /** The password for [item] was just filled into [form]. */
    fun started(context: Context, item: VaultItem, form: AutofillForm.Parsed) {
        val config = item.totp ?: return
        val now = System.currentTimeMillis()
        pending = CodeFollowUp.Pending(
            itemId = item.id,
            packageName = form.packageName,
            webDomain = form.webDomain,
            filledAt = now
        )

        val app = SecretsApp.get(context)
        if (app.prefs.codeAutoCopy) {
            Totp.code(config, now)?.let { code ->
                SecretClipboard.copy(context, "Code", code.digits, app.prefs.clipboardClearSeconds)
            }
        }
        if (app.prefs.codeNotification) {
            notify(context, item, copied = app.prefs.codeAutoCopy)
        }
    }

    /** The item whose code the form in [packageName] / [webDomain] is probably asking for, if any. */
    fun pendingFor(packageName: String?, webDomain: String?): String? {
        val current = pending ?: return null
        return current.itemId.takeIf {
            CodeFollowUp.applies(current, packageName, webDomain, System.currentTimeMillis())
        }
    }

    /** The code went in: the sign-in is finished, and so is the notification. */
    fun finished(context: Context, itemId: String) {
        if (pending?.itemId == itemId) pending = null
        manager(context)?.cancel(notificationId(itemId))
    }

    // --- The notification -------------------------------------------------------------------------

    private const val CHANNEL = "secrets_codes"
    private const val ACTION_COPY = "com.secrets.app.action.COPY_CODE"
    private const val EXTRA_ITEM = "item_id"

    private fun notify(context: Context, item: VaultItem, copied: Boolean) {
        if (!SuiteNotifications.granted(context)) return
        val manager = manager(context) ?: return
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                // High, so it shows over the browser as a heads-up rather than waiting in the shade;
                // silent, because it answers something the person just did.
                NotificationChannel(CHANNEL, "Two-factor codes", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Offered after Secrets fills a password that has a code."
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }

        val copy = PendingIntent.getBroadcast(
            context,
            notificationId(item.id),
            Intent(context, CodeCopyReceiver::class.java)
                .setAction(ACTION_COPY)
                .putExtra(EXTRA_ITEM, item.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = item.title.ifBlank { "this sign-in" }
        val body = if (copied) {
            "The code is on the clipboard. Copy it again here if it has run out."
        } else {
            "Copy the current code, or pick it from the code box."
        }

        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_code)
            .setContentTitle("Code for $title")
            .setContentText(body)
            .setContentIntent(copy)
            .addAction(Notification.Action.Builder(null, "Copy code", copy).build())
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notify_code)
                    .setContentTitle("Two-factor code ready")
                    .build()
            )
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(CodeFollowUp.WINDOW_MILLIS)
            .build()

        runCatching { manager.notify(notificationId(item.id), notification) }
    }

    /** Copy pressed: work out the code now, from the vault, if the vault is open. */
    internal fun copyNow(context: Context, itemId: String) {
        val app = SecretsApp.get(context)
        val config = app.vault.document.value?.item(itemId)?.totp
        if (app.vault.state.value != VaultState.UNLOCKED || config == null) {
            Toast.makeText(context, "Unlock Secrets to copy the code.", Toast.LENGTH_SHORT).show()
            return
        }
        val code = Totp.code(config, System.currentTimeMillis()) ?: return
        // An expired code is no use and no secret, so it leaves the clipboard when it stops working
        // — unless the household asked for the clipboard never to be cleared.
        val clearIn = if (app.prefs.clipboardClearSeconds == 0) 0 else code.secondsRemaining
        SecretClipboard.copy(context, "Code", code.digits, clearIn)
        Toast.makeText(context, "Code copied — ${code.secondsRemaining}s left", Toast.LENGTH_SHORT).show()
    }

    private fun manager(context: Context) =
        context.getSystemService(NotificationManager::class.java)

    private fun notificationId(itemId: String) = 0x2FA0000 + (itemId.hashCode() and 0xFFFF)

    internal fun itemOf(intent: Intent): String? =
        intent.takeIf { it.action == ACTION_COPY }?.getStringExtra(EXTRA_ITEM)
}

/** The notification's Copy button. Not exported: reached only through this app's own PendingIntent. */
class CodeCopyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val itemId = TwoFactorFollowUp.itemOf(intent) ?: return
        TwoFactorFollowUp.copyNow(context, itemId)
    }
}
