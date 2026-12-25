package app.smallthingz.bettermail.mcp

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.BidiFormatter
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import app.smallthingz.bettermail.MailSheet
import app.smallthingz.bettermail.mailSettings
import com.google.android.material.color.DynamicColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import smallthingz.ui.common.ControlTheme
import smallthingz.ui.components.NativeDialogEdge
import smallthingz.ui.components.NativePermissionAppIdentity
import smallthingz.ui.components.NativePermissionDialog
import smallthingz.ui.components.createNativeAppAccessPermissionDialog

class PairActivity : AppCompatActivity() {
    private var picker: MailSheet? = null
    private var consent: NativePermissionDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = mailSettings.nightMode
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        val nonce = intent.action ?: return finish()
        val ticket = Pairing.review(nonce) ?: return finish()
        lifecycleScope.launch {
            val accounts = withContext(Dispatchers.IO) {
                runCatching { McpTools.accounts(applicationContext).toList() }.getOrDefault(emptyList())
            }
            if (isFinishing || Pairing.review(nonce) !== ticket) return@launch finish()
            if (accounts.isEmpty()) {
                picker = MailSheet(this@PairActivity).setMessage("Sign in to BetterMail before connecting.")
                    .setPositiveButton("OK", null).setOnDismissListener { finish() }.show()
                return@launch
            }
            if (accounts.size == 1) confirm(nonce, ticket, accounts.single())
            else picker = MailSheet(this@PairActivity)
                .setTitle("Choose an account")
                .setItems(accounts.map { it.second }.toTypedArray()) { _, index -> confirm(nonce, ticket, accounts[index]) }
                .setNegativeButton("Cancel") { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show().also { it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
    }

    private fun confirm(nonce: String, ticket: Ticket, account: Pair<String, String>) {
        if (isFinishing || isDestroyed || Pairing.review(nonce) !== ticket) return finish()
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        fun identity(pkg: String, label: String) = NativePermissionAppIdentity(
            runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull(), label.ifBlank { pkg }, pkg)
        val caller = ticket.caller
        val bidi = BidiFormatter.getInstance()
        val name = bidi.unicodeWrap(caller.label.ifBlank { caller.packageName })
        val address = bidi.unicodeWrap(account.second)
        val app = packageManager.getApplicationLabel(applicationInfo).toString()
        lateinit var dialog: NativePermissionDialog
        dialog = createNativeAppAccessPermissionDialog(
            activity = this,
            theme = ControlTheme.resolve(this, dark),
            requester = identity(caller.packageName, caller.label),
            recipient = identity(packageName, app),
            summary = "Allow $name to read cached mail, folders, attachments and display settings for $address, " +
                "open messages, start drafts and sync in $app? It cannot send or delete mail.",
            denyLabel = "Deny",
            allowLabel = "Connect",
            onDeny = { finish() },
            onCancel = { finish() },
            onAllow = {
                dialog.setBusy(true)
                dialog.setProgress("Connecting…")
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            McpTools.accounts(applicationContext)[account.first] == account.second &&
                                Pairing.approve(applicationContext, nonce, account.first)
                        }.getOrDefault(false)
                    }
                    if (ok) {
                        setResult(RESULT_OK)
                        finish()
                    } else {
                        dialog.setAllowEnabled(false)
                        dialog.setProgress(null)
                        dialog.setBusy(false)
                        dialog.setError("Request expired. Try again.")
                    }
                }
            },
        )
        consent = dialog
        dialog.showAtEdge(NativeDialogEdge.BOTTOM)
        lifecycleScope.launch {
            delay((ticket.expires - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if (!isFinishing) {
                dialog.setAllowEnabled(false)
                dialog.setError("Request expired. Try again.")
            }
        }
    }

    override fun onDestroy() {
        consent?.dismiss()
        picker?.dismiss()
        if (isFinishing) intent.action?.let(Pairing::deny)
        super.onDestroy()
    }
}
