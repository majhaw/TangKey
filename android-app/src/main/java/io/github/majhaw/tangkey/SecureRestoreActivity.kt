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
import android.widget.RadioButton
import android.widget.RadioGroup
import io.github.majhaw.tangkey.core.PublicIdentity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.majhaw.tangkey.security.*
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Owns queued credentials independently of provider IO and worker lifetime. */
internal class RestoreCredentialGate {
    private var epoch = 0L
    private var pending: CharArray? = null

    @Synchronized fun start(input: CharArray? = null): Long {
        pending?.fill('\u0000')
        pending = input
        return ++epoch
    }
    @Synchronized fun isCurrent(token: Long): Boolean = epoch == token
    @Synchronized fun take(token: Long): CharArray? {
        if (epoch != token) return null
        return pending.also { pending = null }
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

/** Debug-only, pristine-target restoration. Pickers carry only URIs and public metadata.
 * Once explicitly dispatched, a repository transaction may finish after pause;
 * no stale result is displayed and no automatic retry is allowed.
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
    private var preview: BackupRestorePreview? = null
    private var rotationReview: BackupRotationReview? = null
    private var field: EditText? = null
    // Intent is explicit and this Activity is nonexported. Verification mode
    // never invokes preview/restore or holds a mutation capability in UI state.
    private val verifyOnly by lazy { intent.getBooleanExtra(VERIFY_ONLY, false) }
    private val retirementOnly by lazy { !verifyOnly && intent.getBooleanExtra(RETIREMENT_ONLY, false) }
    private val rotationOnly by lazy { !verifyOnly && !retirementOnly && intent.getBooleanExtra(ROTATION_ONLY, false) }
    private val keyChangeOnly get() = rotationOnly || retirementOnly
    private val retirement by lazy { RetirementActions.forContext(applicationContext) }
    private val rotation by lazy { RotationActions.forContext(applicationContext) }
    private val workflow by lazy { BackupWorkflow.forContext(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppearancePreferences.applyPlatformTheme(this)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // API 29 has activity-level capture control but no public View setter.
        if (Build.VERSION.SDK_INT < 30) {
            getSystemService(ContentCaptureManager::class.java)?.setContentCaptureEnabled(false)
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density + 0.5f).toInt()
            setPadding(padding, padding, padding, padding)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            if (Build.VERSION.SDK_INT >= 30) {
                importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            }
        }
        installSecureContent(ScrollView(this).apply { isSaveEnabled = false; addView(body) })
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or
                MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0) {
            if (activityResumed) reset("Obscured touch rejected. Operation cancelled.")
            return true
        }
        return super.dispatchTouchEvent(event)
    }
    override fun onPostResume() {
        super.onPostResume()
        activityResumed = true
        if (returned) {
            returned = false
            show()
        } else if (pending == 0) show()
    }
    override fun onPause() {
        activityResumed = false
        gate.cancel()
        clearInput()
        credentialFile.clear()
        if (pending == 0 && !returned) {
            archive = null
            credentialFile.clear()
            preview = null
            rotationReview = null
        }
        body.removeAllViews()
        super.onPause()
    }
    override fun onDestroy() {
        gate.cancel()
        clearInput()
        worker.shutdownNow()
        super.onDestroy()
    }
    private fun clearInput() {
        field?.text?.clear()
        field = null
    }
    private fun line(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setPadding(0, 8, 0, 8)
        body.addView(this)
    }
    private fun button(text: String, action: () -> Unit): Button {
        val view = Button(this).apply {
            this.text = text
            filterTouchesWhenObscured = true
            setOnClickListener { if (activityResumed) action() }
        }
        body.addView(view)
        return view
    }
    private fun reset(message: String? = null) {
        gate.cancel()
        clearInput()
        archive = null
        credentialFile.clear()
        preview = null
        rotationReview = null
        pending = 0
        returned = false
        show(message)
    }
    private fun pick(request: Int) {
        clearInput()
        credentialFile.clear()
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
            preview = null
            rotationReview = null
        } else credentialFile.select(uri)
        returned = true
        if (activityResumed) {
            returned = false
            show()
        }
    }
    private fun show(message: String? = null) {
        clearInput()
        body.removeAllViews()
        if (verifyOnly) {
            line("Verify backup of current experimental identity")
            line("Read and authenticate the external archive and compare all public generations to the current identity. No keys or settings will be changed. This is not an independent restore or proof of durable storage.")
        } else if (retirementOnly) {
            line("Retire one experimental retained generation")
            line("Retirement permanently removes one retained local pair, not the active pair. Stop recovery first. A verified full backup, independent recovery and migration of every dependent client are required. No real disk use.")
        } else if (rotationOnly) {
            line("Rotate experimental identity")
            line("Create a new active generation and retain every old recovery key. Select a complete current backup. Stop recovery first. Only use disposable debug identities.")
        } else {
            line("Restore encrypted experimental identity")
            line("Only a pristine identity store can be restored. An archive and its recovery credential can clone the original identity. Keep them separately. No real disk use.")
        }
        message?.let { line(it) }
        if (archive == null) {
            button("Choose encrypted archive") { pick(PICK_ARCHIVE) }
        } else {
            line("Encrypted archive selected.")
            val observed = preview
            val reviewed = rotationReview
            val generationsById = mutableMapOf<Int, PublicIdentity>()
            var selection: RadioGroup? = null
            val acknowledgement = if (keyChangeOnly && reviewed != null) {
                line("Current complete backup authenticated. Review the exact generations:")
                (listOf(reviewed.expected.identity) + reviewed.expected.retained).forEachIndexed { index, identity ->
                    line(if (index == 0) "Current active generation" else "Retained generation " + index)
                    line("Signing: " + identity.signingKid + "\nExchange: " + identity.exchangeKid)
                }
                if (retirementOnly) {
                    line("Choose exactly one retained generation to delete:")
                    selection = RadioGroup(this).apply {
                        orientation = RadioGroup.VERTICAL
                        isSaveEnabled = false
                        reviewed.expected.retained.forEachIndexed { index, identity ->
                            addView(RadioButton(this@SecureRestoreActivity).apply {
                                id = View.generateViewId()
                                text = "Retained " + (index + 1) + ": " + identity.exchangeKid
                                isSaveEnabled = false
                                filterTouchesWhenObscured = true
                                generationsById[id] = identity
                            })
                        }
                        body.addView(this)
                    }
                }
                line("A fresh credential is required. Create and test a new complete backup after the change.")
                CheckBox(this).apply {
                    text = if (retirementOnly)
                        "I have independently restored this complete backup, verified fallback recovery and migrated every client relying on the selected keys."
                    else "I have independently restored this complete backup and verified recovery; I retain a separate fallback if needed."
                    isSaveEnabled = false
                    filterTouchesWhenObscured = true
                    body.addView(this)
                }
            } else null
            val actionLabel = when {
                verifyOnly -> "Verify current backup"
                retirementOnly && reviewed == null -> "Authenticate backup for retirement"
                retirementOnly -> "Permanently retire selected keys"
                rotationOnly && reviewed == null -> "Authenticate backup for rotation"
                rotationOnly -> "Rotate and retain all old keys"
                observed == null -> "Authenticate and preview"
                else -> "Confirm restore"
            }
            fun selectedGeneration(): PublicIdentity? = selection?.checkedRadioButtonId?.let { generationsById[it] }
            fun enableConfirmation(view: Button) {
                acknowledgement?.let { check ->
                    fun update() {
                        view.isEnabled = check.isChecked &&
                            (!retirementOnly || selectedGeneration() != null)
                    }
                    check.setOnCheckedChangeListener { _, _ -> update() }
                    selection?.setOnCheckedChangeListener { _, _ -> update() }
                    update()
                }
            }
            if (observed != null) {
                line("Authenticated identity preview. Confirm only if all fingerprints are expected.")
                observed.generations.forEachIndexed { index, identity ->
                    line(if (index == 0) "Active generation" else "Retained generation ${index}")
                    line("Signing: ${identity.signingKid}\nExchange: ${identity.exchangeKid}")
                }
                line("Confirm restore with a fresh credential. No existing identity will be overwritten.")
            }
            if (credentialFile.selected == null) {
                val input = CredentialTransfer.field(this)
                field = input
                body.addView(input)
                val status = line("")
                button("Paste recovery credential") {
                    status.text = if (CredentialTransfer.pasteInto(input)) "" else "Invalid clipboard credential."
                }
                button("Import recovery credential file") { pick(PICK_KEY) }
                enableConfirmation(button(actionLabel) {
                    val selected = selectedGeneration()
                    if (acknowledgement?.isChecked == false || (retirementOnly && reviewed != null && selected == null)) return@button
                    val chars = CredentialTransfer.parse(input.text)
                    if (chars == null) status.text = "Enter exactly 64 lowercase hexadecimal characters."
                    else { clearInput(); run(observed, reviewed, selected, acknowledgement?.isChecked == true, chars, null) }
                })
            } else {
                line("Recovery credential file selected. It will be read only when you authenticate or confirm.")
                button("Use clipboard instead") { credentialFile.clear(); show() }
                button("Choose another credential file") { pick(PICK_KEY) }
                enableConfirmation(button(actionLabel) {
                    val selected = selectedGeneration()
                    if (acknowledgement?.isChecked == false || (retirementOnly && reviewed != null && selected == null)) return@button
                    run(observed, reviewed, selected, acknowledgement?.isChecked == true, null, credentialFile.take())
                })
            }
            button("Start again") { reset() }
        }
        button("Close") { finish() }
    }

    private fun run(observed: BackupRestorePreview?, reviewed: BackupRotationReview?,
                    selected: PublicIdentity?, acknowledged: Boolean, input: CharArray?, file: Uri?) {
        val uri = archive
        if (uri == null) { input?.fill('\u0000'); return }
        val token = gate.start(input)
        body.removeAllViews()
        line(when {
            verifyOnly -> "Verifying current backup..."
            retirementOnly && reviewed != null -> "Retiring selected keys..."
            rotationOnly && reviewed != null -> "Rotating identity..."
            observed != null -> "Restoring identity..."
            else -> "Authenticating archive..."
        })
        if (observed == null && reviewed == null) button("Cancel") { reset("Cancelled.") }
        try { worker.execute {
            var chars: CharArray? = null
            var next: BackupRestorePreview? = null
            var restored = false
            var verified = false
            var nextRotation: BackupRotationReview? = null
            var rotated = false
            try {
                if (gate.isCurrent(token)) {
                    val envelope = EncryptedArchiveIo.readDocument(contentResolver, uri)
                    if (gate.isCurrent(token)) {
                        chars = gate.take(token)
                        if (chars == null && file != null) chars = CredentialTransfer.readDocument(contentResolver, file)
                        val credential = chars
                        if (credential != null && gate.isCurrent(token)) {
                            if (verifyOnly) verified = workflow.verifyCurrentBackup(envelope, credential)
                            else if (keyChangeOnly) {
                                if (reviewed == null) nextRotation = if (retirementOnly)
                                    workflow.reviewRetirement(envelope, credential) else workflow.reviewRotation(envelope, credential)
                                else if (retirementOnly) rotated = selected != null &&
                                    retirement.retireReviewed(true, acknowledged, reviewed, selected, envelope, credential) != null
                                else rotated = rotation.rotateReviewed(true, acknowledged, reviewed, envelope, credential) != null
                            } else if (observed == null) next = workflow.preview(envelope, credential)
                            else restored = workflow.restoreConfirmed(true, observed, envelope, credential) != null
                        }
                    }
                }
            } catch (_: Exception) { }
            catch (_: LinkageError) { }
            finally {
                chars?.fill('\u0000')
                // Also discard a queued credential if archive IO failed before take.
                gate.take(token)?.fill('\u0000')
            }
            main.post {
                if (activityResumed && gate.isCurrent(token)) {
                    if (verifyOnly) {
                        if (verified) {
                            archive = null; credentialFile.clear(); preview = null
                            body.removeAllViews()
                            line("Backup authenticated and all generations match the current identity at verification time. No identity changed. Independent recovery is not established by this check. Clear the clipboard if used.")
                            button("Close") { finish() }
                        } else reset("Backup verification failed or identity changed. No keys changed.")
                    } else if (keyChangeOnly) {
                        when {
                            rotated -> {
                                archive = null; credentialFile.clear(); rotationReview = null
                                body.removeAllViews()
                                line(if (retirementOnly) "Selected retained generation retired. Active and all other generations unchanged. Create and independently test a NEW complete backup."
                                    else "Identity rotated. All old generations retained. Create and independently test a NEW complete backup. Clear the clipboard if used.")
                                button("Close") { finish() }
                            }
                            nextRotation != null -> {
                                rotationReview = nextRotation
                                show()
                            }
                            reviewed != null -> reset("Key change did not report success. Refresh identity status before another attempt. No automatic retry.")
                            else -> show("Key change review failed: backup mismatch, unavailable identity, no retained keys or capacity reached.")
                        }
                    } else if (restored) {
                        archive = null; credentialFile.clear(); preview = null
                        body.removeAllViews()
                        line("Identity restored. Refresh identity status on the main screen. Clear the clipboard if used.")
                        button("Close") { finish() }
                    } else if (next != null) {
                        preview = next
                        show()
                    } else if (observed != null) {
                        reset("Restore did not report success. Refresh identity status before any further attempt. No automatic repair.")
                    } else show("Authentication failed or identity store is not pristine.")
                }
            }
        } } catch (_: RejectedExecutionException) {
            gate.cancel()
            reset("Restore worker unavailable. Refresh identity status before retrying.")
        }
    }
    companion object {
        internal const val RETIREMENT_ONLY = "io.github.majhaw.tangkey.RETIREMENT_ONLY"
        internal const val ROTATION_ONLY = "io.github.majhaw.tangkey.ROTATION_ONLY"
        internal const val VERIFY_ONLY = "io.github.majhaw.tangkey.VERIFY_BACKUP_ONLY"
        private const val PICK_ARCHIVE = 91
        private const val PICK_KEY = 92
    }
}
