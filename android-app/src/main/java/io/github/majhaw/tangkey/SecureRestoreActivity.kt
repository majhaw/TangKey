// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.contentcapture.ContentCaptureManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.majhaw.tangkey.security.*
import io.github.majhaw.tangkey.core.PublicIdentity
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Owns queued credentials independently of provider IO and worker lifetime. */
internal class RestoreCredentialGate {
    private var epoch = 0L
    private var pending: CharArray? = null
    private var pendingReview: IdentityImportSession? = null

    @Synchronized fun start(input: CharArray? = null): Long {
        pending?.fill('\u0000')
        pendingReview?.close()
        pendingReview = null
        pending = input
        return ++epoch
    }
    @Synchronized fun isCurrent(token: Long): Boolean = epoch == token
    @Synchronized fun take(token: Long): CharArray? {
        if (epoch != token) return null
        return pending.also { pending = null }
    }
    @Synchronized fun attachReview(token: Long, review: IdentityImportSession): Boolean {
        if (epoch != token) { review.close(); return false }
        pendingReview?.close()
        pendingReview = review
        return true
    }
    @Synchronized fun takeReview(token: Long): IdentityImportSession? {
        if (epoch != token) return null
        return pendingReview.also { pendingReview = null }
    }
    @Synchronized fun discardReview(token: Long) {
        if (epoch == token) { pendingReview?.close(); pendingReview = null }
    }
    @Synchronized fun cancel() { start() }
}

/** UI-thread-owned, one presentation per authentication attempt. No persistent URI grant. */
internal class CredentialFileSelection {
    var selected: Uri? = null
        private set
    fun select(uri: Uri?) { selected = uri }
    fun take(): Uri? = selected.also { selected = null }
    fun clear() { selected = null }
}

/** Protected archive authentication and import. The only retained credential
 * is owned by a bounded foreground single-use session; document pickers never
 * carry it. Existing target and archive snapshot are checked at commit.
 */
class SecureRestoreActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val gate = RestoreCredentialGate()
    private lateinit var body: LinearLayout
    private var activityResumed = false
    private var pending = 0
    private var returned = false
    private var archive: Uri? = null
    private val credentialFile = CredentialFileSelection()
    private var session: IdentityImportSession? = null
    private var queuedCommit: IdentityImportSession? = null
    private var field: EditText? = null
    private var mutation: Button? = null
    private var stop: Button? = null
    private var warning: TextView? = null
    private var acknowledgement: CheckBox? = null
    private var completed = false
    private var verifiedGenerations: List<PublicIdentity>? = null
    private var committing = false
    private var blockedReason: TextView? = null
    private val verifyOnly by lazy { intent.getBooleanExtra(VERIFY_ONLY, false) }
    private val store by lazy { AndroidIdentityStore(applicationContext) }
    private val tick = object : Runnable {
        override fun run() {
            if (!activityResumed) return
            if (session?.expired() == true) reset("Confirmation expired. Authenticate the archive again.")
            updateGate()
            main.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppearancePreferences.applyPlatformTheme(this)
        super.onCreate(savedInstanceState)
        ScreenshotPolicy.attach(this)
        if (Build.VERSION.SDK_INT < 30)
            getSystemService(ContentCaptureManager::class.java)?.setContentCaptureEnabled(false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density + 0.5f).toInt()
            setPadding(padding, padding, padding, padding)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            if (Build.VERSION.SDK_INT >= 30)
                importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        installSecureContent(ScrollView(this).apply { isSaveEnabled = false; addView(body) })
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or
                MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0) {
            if (activityResumed && !completed && !committing) reset("Obscured touch rejected. Operation cancelled.")
            return true
        }
        ScreenshotPolicy.dismissNativeSelectionOutside(this, event)
        return super.dispatchTouchEvent(event)
    }

    override fun onPostResume() {
        super.onPostResume()
        activityResumed = true
        if (committing) { body.removeAllViews(); line("Importing confirmed identity...") }
        else if (completed) showCompletion()
        else if (verifiedGenerations != null) showVerificationCompletion(requireNotNull(verifiedGenerations))
        else if (returned) { returned = false; show() }
        else if (pending == 0) show()
        main.removeCallbacks(tick)
        main.post(tick)
    }

    override fun onPause() {
        activityResumed = false
        main.removeCallbacks(tick)
        gate.cancel()
        clearInput()
        session?.close()
        session = null
        queuedCommit?.close()
        queuedCommit = null
        credentialFile.clear()
        if (pending == 0 && !returned) archive = null
        clearControls()
        body.removeAllViews()
        super.onPause()
    }

    override fun onDestroy() {
        gate.cancel()
        session?.close()
        session = null
        queuedCommit?.close()
        queuedCommit = null
        clearInput()
        main.removeCallbacks(tick)
        worker.shutdownNow()
        ScreenshotPolicy.detach(this)
        super.onDestroy()
    }

    private fun clearInput() { field?.text?.clear(); field = null }
    private fun clearControls() { mutation = null; stop = null; warning = null; acknowledgement = null; blockedReason = null }

    private fun line(text: String, standalone: Boolean = false): TextView =
        appendNativePrivacyLine(body, text, 8, standalone)

    private fun button(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        filterTouchesWhenObscured = true
        setOnClickListener { if (activityResumed) action() }
        ScreenshotPolicy.registerControlLabel(this)
        body.addView(this)
    }

    private fun updateGate() {
        if (verifyOnly) return
        val blocked = identityMutationBlocked()
        if (blocked) acknowledgement?.isChecked = false
        warning?.visibility = if (blocked) View.VISIBLE else View.GONE
        stop?.visibility = if (blocked) View.VISIBLE else View.GONE
        mutation?.isEnabled = !blocked && (acknowledgement?.isChecked ?: true)
        blockedReason?.visibility = if (acknowledgement?.isChecked == false) View.VISIBLE else View.GONE
    }

    private fun reset(message: String? = null) {
        gate.cancel()
        verifiedGenerations = null
        clearInput()
        session?.close()
        session = null
        queuedCommit?.close()
        queuedCommit = null
        archive = null
        credentialFile.clear()
        pending = 0
        returned = false
        show(message)
    }

    private fun pick(request: Int) {
        clearInput()
        credentialFile.clear()
        session?.close()
        session = null
        queuedCommit?.close()
        queuedCommit = null
        pending = request
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }, request)
        } catch (_: Exception) {
            pending = 0
            reset("Document picker unavailable.")
        }
    }

    @Deprecated("Uses temporary document URI grants")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pending || pending == 0) return
        pending = 0
        val uri = if (resultCode == RESULT_OK) data?.data?.takeIf { it.scheme == "content" } else null
        if (requestCode == PICK_ARCHIVE) {
            archive = uri
            credentialFile.clear()
        } else credentialFile.select(uri)
        returned = true
        if (activityResumed) { returned = false; show() }
    }

    private fun show(message: String? = null) {
        clearInput()
        clearControls()
        body.removeAllViews()
        if (verifyOnly) {
            line("Verify backup of current identity")
            line("Authenticate the external archive and compare all generations to the current identity. No keys or settings change. This is not an independent restore.")
        } else {
            line("Import encrypted identity")
            line("Authenticate the archive before reviewing all generations. Import replaces an existing readable identity only after explicit confirmation. Keep a separate verified backup and fallback. An archive and its recovery credential can clone the original identity.")
            warning = line("Stop Recovery before modifying the identity.", standalone = true)
            stop = button("Stop Recovery") { requestRecoveryStop(this) }
        }
        message?.let { line(it) }
        val prepared = session
        if (prepared != null) {
            val current = prepared.expected as? IdentityState.Ready
            if (current != null) {
                line("Current identity to be replaced:")
                (listOf(current.identity) + current.retained).forEachIndexed { index, id ->
                    line(generationLabel(index) +
                        "\nSigning: " + id.signingKid + "\nExchange: " + id.exchangeKid)
                }
                line("All current local generations will be replaced by the authenticated archive. Disks relying on removed keys may become inaccessible.")
            }
            line("Authenticated archive to import:")
            prepared.generations.forEachIndexed { index, id ->
                line(generationLabel(index) +
                    "\nSigning: " + id.signingKid + "\nExchange: " + id.exchangeKid)
            }
            acknowledgement = CheckBox(this).apply {
                text = "I have reviewed the exact fingerprints and understand the consequences."
                isSaveEnabled = false
                filterTouchesWhenObscured = true
                setOnCheckedChangeListener { _, _ -> updateGate() }
                ScreenshotPolicy.registerControlLabel(this)
                body.addView(this)
            }
            blockedReason = line("Acknowledge the reviewed fingerprints and consequences to continue.", standalone = true)
            mutation = button(if (current != null) "Replace identity" else "Import identity") {
                if (!identityMutationBlocked() && acknowledgement?.isChecked == true) commit(prepared)
            }
            button("Start again") { reset() }
        } else if (archive == null) {
            button("Choose encrypted archive") { pick(PICK_ARCHIVE) }
        } else {
            line("Encrypted archive selected.")
            val label = if (verifyOnly) "Verify current backup" else "Authenticate and preview"
            val actionButton: Button
            if (credentialFile.selected == null) {
                val input = CredentialTransfer.field(this)
                field = input
                body.addView(input)
                val status = line("", standalone = true)
                button("Paste recovery credential") {
                    status.text = if (CredentialTransfer.pasteInto(input)) "" else "Invalid clipboard credential."
                }
                button("Import recovery credential file") { pick(PICK_KEY) }
                actionButton = button(label) {
                    val chars = CredentialTransfer.parse(input.text)
                    if (chars == null) status.text = "Enter exactly 64 lowercase hexadecimal characters."
                    else { clearInput(); authenticate(chars, null) }
                }
            } else {
                line("Recovery credential file selected. It will be read only on authentication.")
                button("Use clipboard instead") { credentialFile.clear(); show() }
                button("Choose another credential file") { pick(PICK_KEY) }
                actionButton = button(label) { authenticate(null, credentialFile.take()) }
            }
            if (!verifyOnly) mutation = actionButton
            button("Start again") { reset() }
        }
        button("Close") { finish() }
        updateGate()
    }

    private fun authenticate(input: CharArray?, file: Uri?) {
        val uri = archive
        if (uri == null || (!verifyOnly && identityMutationBlocked())) { input?.fill('\u0000'); return }
        val token = gate.start(input)
        clearControls()
        body.removeAllViews()
        line(if (verifyOnly) "Verifying current backup..." else "Authenticating archive...")
        button("Cancel") { reset("Cancelled.") }
        try {
            worker.execute {
                var chars: CharArray? = null
                var prepared: IdentityImportSession? = null
                var verified: List<PublicIdentity>? = null
                var message = "Authentication cancelled."
                try {
                    if (gate.isCurrent(token)) {
                        val envelope = try { EncryptedArchiveIo.readDocument(contentResolver, uri) }
                        catch (_: IllegalArgumentException) {
                            throw IdentityUnavailableException(IdentityFailure.ARCHIVE_FORMAT)
                        }
                        if (gate.isCurrent(token)) {
                            chars = gate.take(token)
                            if (chars == null && file != null) {
                                chars = try { CredentialTransfer.readDocument(contentResolver, file) }
                                catch (_: IllegalArgumentException) {
                                    throw IdentityUnavailableException(IdentityFailure.CREDENTIAL_FORMAT)
                                }
                            }
                            val credential = chars
                            if (credential != null && gate.isCurrent(token)) {
                                if (verifyOnly) {
                                    verified = verifyCurrentArchive(envelope, credential, store::state)
                                    message = "Backup authenticated and all generations match the current identity. No keys changed. Independent recovery is not established by this check."
                                } else {
                                    val expected = store.state()
                                    prepared = IdentityImportSession.prepare(expected, envelope, credential)
                                    if (store.state() != expected) throw IdentityUnavailableException(IdentityFailure.STALE)
                                    message = "Archive authenticated. Review and explicitly confirm the import."
                                }
                            } else if (credential == null) message = "Recovery credential unavailable or invalid."
                        }
                    }
                } catch (e: Exception) {
                    prepared?.close(); prepared = null
                    message = identityFailureMessage(e)
                } catch (_: LinkageError) {
                    prepared?.close(); prepared = null
                    message = "Cryptographic provider unavailable."
                } finally {
                    chars?.fill('\u0000')
                    gate.take(token)?.fill('\u0000')
                }
                // The gate owns the prepared credential even while delivery to
                // the main thread is queued; pause/cancel wipes it immediately.
                prepared?.let { gate.attachReview(token, it) }
                if (!main.post {
                    if (activityResumed && gate.isCurrent(token)) {
                        session = gate.takeReview(token)
                        if (verifyOnly) { archive = null; credentialFile.clear() }
                        val generations = verified
                        if (generations != null) {
                            verifiedGenerations = generations
                            showVerificationCompletion(generations)
                        } else show(message)
                    } else gate.discardReview(token)
                }) gate.discardReview(token)
            }
        } catch (_: RejectedExecutionException) {
            gate.cancel()
            reset("Identity worker unavailable.")
        }
    }

    private fun showVerificationCompletion(generations: List<PublicIdentity>) {
        clearInput()
        clearControls()
        body.removeAllViews()
        line("Backup authenticated and all generations match the current identity. No keys changed. Independent recovery is not established by this check.")
        verificationResultLines(generations).forEach { line(it) }
        button("Close") { finish() }
    }

    private fun showCompletion() {
        clearInput()
        clearControls()
        body.removeAllViews()
        line("Identity imported successfully.")
        button("Close") { finish() }
    }

    private fun commit(prepared: IdentityImportSession) {
        if (committing || completed || session !== prepared) return
        committing = true
        val token = gate.start()
        session = null
        queuedCommit = prepared
        // The worker is responsible for closing a dispatched session. Pause
        // cancels before dispatch/ownership transfer but not an active write.
        clearControls()
        body.removeAllViews()
        line("Importing confirmed identity...")
        try {
            worker.execute {
                var success = false
                val message = try {
                    if (!gate.isCurrent(token)) throw IdentityUnavailableException(IdentityFailure.EXPIRED)
                    prepared.commit(true, store)
                    success = true
                    "Identity imported successfully."
                } catch (e: Exception) { identityFailureMessage(e) }
                catch (_: LinkageError) { "Cryptographic provider unavailable. Refresh identity status." }
                finally { prepared.close() }
                main.post {
                    committing = false
                    if (success) {
                        completed = true
                        queuedCommit = null
                        if (activityResumed && !isFinishing && !isDestroyed) showCompletion()
                    } else if (activityResumed && !isFinishing && !isDestroyed) {
                        queuedCommit = null
                        reset(message)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            committing = false
            prepared.close()
            reset("Identity worker unavailable.")
        }
    }

    companion object {
        internal const val VERIFY_ONLY = "io.github.majhaw.tangkey.VERIFY_BACKUP_ONLY"
        private const val PICK_ARCHIVE = 91
        private const val PICK_KEY = 92
    }
}

/** Only public authenticated metadata, never a secret or a stored backup grant. */
internal fun verificationResultLines(generations: List<PublicIdentity>): List<String> =
    listOf("Verified identity generations:") + generations.mapIndexed { index, id ->
        generationLabel(index) + "\nSigning: " + id.signingKid + "\nExchange: " + id.exchangeKid + "\nMatches current identity"
    }
