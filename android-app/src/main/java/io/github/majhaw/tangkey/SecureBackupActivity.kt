// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.content.Intent
import android.content.ClipboardManager
import android.widget.EditText
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.majhaw.tangkey.security.*
import java.util.concurrent.Executors

/** One foreground epoch owns at most one export session. Late workers cannot publish. */
internal class ExportScreenGate {
    private var epoch = 0L
    private var current: BackupExportSession? = null
    @Synchronized fun restart(): Long {
        current?.close()
        current = null
        return ++epoch
    }
    @Synchronized fun isCurrent(token: Long) = token == epoch
    @Synchronized fun attach(token: Long, session: BackupExportSession): Boolean {
        if (token != epoch || current != null) {
            session.close()
            return false
        }
        current = session
        return true
    }
    @Synchronized fun session(): BackupExportSession? = current
}

/** Local export. Dedicated window; no persistent secret state. Select both file destinations before generating the credential. */
class SecureBackupActivity : Activity() {
    private val gate = ExportScreenGate()
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var credentialInput: EditText? = null
    private lateinit var body: LinearLayout
    private var secretView: CredentialView? = null
    private var activityResumed = false
    private var firstExportReview = false
    private var pickerPending = false
    private var pickerRequest = 0
    private var archiveDestination: Uri? = null
    private var completion: String? = null
    private var expected: IdentityState.Ready? = null
    private var selected: Uri? = null
    private var pickerReturned = false
    private val workflow by lazy { BackupWorkflow.forContext(applicationContext) }
    private val expiry = object : Runnable {
        override fun run() {
            val session = gate.session() ?: return
            if (!activityResumed || session.state() == BackupExportSession.State.ABORTED) {
                abort("Export expired or cancelled. The encrypted document may remain; do not rely on it.")
            } else handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppearancePreferences.applyPlatformTheme(this)
        super.onCreate(savedInstanceState)
        ScreenshotPolicy.attach(this)
        firstExportReview = savedInstanceState == null && intent.getBooleanExtra(EXPORT_REVIEW, false)
        // API 29 has activity-level capture control but no public View setter.
        if (Build.VERSION.SDK_INT < 30) {
            getSystemService(ContentCaptureManager::class.java)?.setContentCaptureEnabled(false)
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val scroll = ScrollView(this).apply {
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            if (Build.VERSION.SDK_INT >= 30) {
                importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            }
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            isSaveEnabled = false
            filterTouchesWhenObscured = true
        }
        scroll.addView(body)
        installSecureContent(scroll)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or
                MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0) {
            if (activityResumed) abort("Obscured touch rejected. Export cancelled.")
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onPostResume() {
        super.onPostResume()
        activityResumed = true
        if (completion != null) showCompletion(requireNotNull(completion))
        else if (pickerReturned) consumePicker()
        else if (!pickerPending) {
            if (firstExportReview) {
                firstExportReview = false
                review()
            } else showStart()
        }
    }

    override fun onPause() {
        activityResumed = false
        clearSecrets()
        // The picker may preserve only the confirmed PUBLIC snapshot.
        if (!pickerPending && !pickerReturned) {
            expected = null
            selected = null
            archiveDestination = null
        }
        body.removeAllViews()
        super.onPause()
    }

    override fun onDestroy() {
        clearSecrets()
        expected = null
        selected = null
        archiveDestination = null
        executor.shutdownNow()
        ScreenshotPolicy.detach(this)
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun line(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 16f
        setPadding(0, dp(6), 0, dp(6))
        body.addView(this)
    }
    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        filterTouchesWhenObscured = true
        setOnClickListener { if (activityResumed) action() }
        body.addView(this)
    }
    private fun clearDisplay() {
        secretView?.wipe()
        secretView = null
        credentialInput?.text?.clear()
        credentialInput = null
    }
    private fun clearSecrets() {
        handler.removeCallbacks(expiry)
        clearDisplay()
        gate.restart()
    }
    private fun abort(message: String) {
        clearSecrets()
        pickerPending = false
        pickerRequest = 0
        pickerReturned = false
        selected = null
        expected = null
        archiveDestination = null
        completion = null
        body.removeAllViews()
        line(message)
        button("Start again") { showStart() }
        button("Close") { finish() }
    }
    private fun showStart() {
        clearSecrets()
        body.removeAllViews()
        line("Encrypted identity backup")
        line("Do not use this test identity with a real disk. Keep the encrypted archive and recovery credential separately. Together they can clone this identity. Keep a separate tested LUKS passphrase.")
        button("Review identity for export") { review() }
        button("Verify current identity backup") {
            startActivity(Intent(this, SecureRestoreActivity::class.java)
                .putExtra(SecureRestoreActivity.VERIFY_ONLY, true))
        }
        line("For identity changes, return to Settings > Advanced key management.")
        button("Close") { finish() }
    }
    private fun review() {
        val token = gate.restart()
        body.removeAllViews()
        line("Checking identity...")
        button("Cancel") { abort("Cancelled.") }
        executor.execute {
            val state = try { AndroidIdentityStore(applicationContext).state() }
                catch (_: Exception) { IdentityState.Unavailable }
                catch (_: LinkageError) { IdentityState.Unavailable }
            handler.post {
                if (activityResumed && gate.isCurrent(token)) {
                    body.removeAllViews()
                    if (state !is IdentityState.Ready) {
                        abort("Identity is not available for export. Nothing was changed.")
                    } else {
                        line("Confirm every generation to export:")
                        (listOf(state.identity) + state.retained).forEachIndexed { index, identity ->
                            line(if (index == 0) "Active generation" else "Retained generation ${index}")
                            line("Signing: ${identity.signingKid}\nExchange: ${identity.exchangeKid}")
                        }
                        button("Confirm identity and choose archive") { choose(state) }
                        button("Cancel") { abort("Cancelled.") }
                    }
                }
            }
        }
    }
    private fun choose(state: IdentityState.Ready) {
        expected = state
        pickerPending = true
        pickerRequest = PICK_ARCHIVE
        body.removeAllViews()
        line("Choose a new encrypted archive document.")
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_TITLE, "TangKey-identity.tkb")
            }, PICK_ARCHIVE)
        } catch (_: Exception) { abort("Document picker unavailable.") }
    }

    @Deprecated("Uses the platform document picker without persisting URI grants")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickerRequest || !pickerPending) return
        pickerPending = false
        pickerReturned = true
        selected = if (resultCode == RESULT_OK) data?.data else null
        if (activityResumed) consumePicker()
    }
    private fun consumePicker() {
        pickerReturned = false
        val request = pickerRequest
        pickerRequest = 0
        val uri = selected
        selected = null
        val snapshot = expected
        if (snapshot == null) {
            abort("Export selection expired. No recovery credential was generated.")
            return
        }
        if (request == PICK_ARCHIVE) {
            if (uri?.scheme != "content") {
                abort("No archive selected. No recovery credential was generated.")
                return
            }
            archiveDestination = uri
            showExportMethod()
        } else if (request == PICK_CREDENTIAL) {
            val archive = archiveDestination
            if (uri == null) {
                showExportMethod("Credential file selection cancelled. Choose an export method.")
            } else if (archive == null || !CredentialTransfer.distinctDocuments(archive, uri)) {
                showExportMethod("Choose a credential file distinct from the encrypted archive.")
            } else beginWrite(archive, snapshot, uri)
        } else abort("Unknown document selection.")
    }

    private fun showExportMethod(message: String? = null) {
        body.removeAllViews()
        line("Recovery credential")
        line("Choose how to export the recovery credential. Keep it separately from the encrypted archive. An archive and its credential together can clone your identity.")
        message?.let { line(it) }
        button("Export to Clipboard") {
            val archive = archiveDestination
            val snapshot = expected
            if (archive == null || snapshot == null) abort("Export selection expired.")
            else beginWrite(archive, snapshot, null)
        }
        button("Export to File") {
            pickerPending = true
            pickerRequest = PICK_CREDENTIAL
            body.removeAllViews()
            line("Choose a new, separate recovery credential document.")
            try {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TITLE, "TangKey-recovery-credential.txt")
                }, PICK_CREDENTIAL)
            } catch (_: Exception) {
                pickerPending = false
                pickerRequest = 0
                showExportMethod("Credential document picker unavailable.")
            }
        }
        button("Cancel export") { abort("Cancelled. An empty archive document may remain. Do not rely on it.") }
    }

    private fun beginWrite(uri: Uri, snapshot: IdentityState.Ready, credentialFile: Uri?) {
        // Both pickers are finished before any credential can be generated.
        expected = null
        archiveDestination = null
        selected = null
        val token = gate.restart()
        body.removeAllViews()
        line("Writing and verifying encrypted archive...")
        button("Cancel") { abort("Cancelled. An incomplete document may remain.") }
        executor.execute {
            if (!gate.isCurrent(token)) return@execute
            val session = workflow.beginExport(true, snapshot)
            var digest: ByteArray? = null
            val verified = if (session != null && gate.attach(token, session)) {
                handler.post {
                    if (activityResumed && gate.isCurrent(token)) handler.post(expiry)
                }
                session.writeArchive {
                    digest = java.security.MessageDigest.getInstance("SHA-256").digest(it)
                    EncryptedArchiveIo.writeDocument(contentResolver, uri, it)
                }
            } else false
            if (verified && session != null && credentialFile != null) {
                var credential: CharArray? = null
                var readback: CharArray? = null
                val success = try {
                    if (!gate.isCurrent(token)) false
                    else {
                        credential = session.credentialForDisplay()
                        val chars = credential
                        if (chars == null || !gate.isCurrent(token) ||
                            session.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) false
                        else {
                            readback = CredentialTransfer.writeDocument(contentResolver, credentialFile, chars)
                            val checked = readback
                            if (checked == null || !gate.isCurrent(token) ||
                                session.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) false
                            else {
                                val archive = EncryptedArchiveIo.readDocument(contentResolver, uri)
                                if (!java.security.MessageDigest.isEqual(requireNotNull(digest),
                                        java.security.MessageDigest.getInstance("SHA-256").digest(archive))) false
                                else {
                                    // Authenticate the actual read-back archive using the actual
                                    // read-back credential and compare every exported generation.
                                    verifyCurrentArchive(archive, checked.copyOf()) { snapshot }
                                    gate.isCurrent(token) && session.confirmCredential(checked)
                                }
                            }
                        }
                    }
                } catch (_: Exception) { false }
                catch (_: LinkageError) { false }
                finally {
                    credential?.fill('\u0000')
                    readback?.fill('\u0000')
                    session.close()
                }
                handler.post {
                    if (activityResumed && gate.isCurrent(token)) {
                        if (success) showCompletion("Encrypted archive and recovery credential file saved, read back and authenticated. Keep the two files separately. Independent recovery has NOT been verified.")
                        else abort("Credential file export or readback authentication failed. One or both documents may remain; do not rely on this export.")
                    }
                }
            } else handler.post {
                if (activityResumed && gate.isCurrent(token)) {
                    if (verified && session != null) {
                        val chars = session.credentialForDisplay()
                        if (chars == null) abort("Export expired.") else showCredential(chars)
                    } else abort("Export failed. The identity was not changed; an incomplete encrypted document may remain.")
                }
            }
        }
    }

    private fun showCompletion(message: String) {
        completion = message
        clearSecrets()
        body.removeAllViews()
        line(message)
        button("Close") { finish() }
    }

    private fun showCredential(chars: CharArray) {
        body.removeAllViews()
        line("Archive readback verified. Export the recovery credential to the clipboard, save it separately and paste it to confirm. Clipboard contents may be temporary.")
        val view = CredentialView(chars)
        secretView = view
        body.addView(view, LinearLayout.LayoutParams(-1, dp(152)))
        val status = line("")
        button("Export to Clipboard") {
            if (gate.session()?.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) {
                abort("Export expired or cancelled.")
            } else {
                val copied = try {
                    requireNotNull(getSystemService(ClipboardManager::class.java))
                        .setPrimaryClip(CredentialTransfer.sensitiveClip(chars))
                    true
                } catch (_: Exception) { false }
                status.text = if (copied) "Credential copied." else "Copy failed. Try again."
            }
        }
        button("Continue to confirmation") {
            clearDisplay()
            showEntry()
        }
        button("Cancel export") { abort("Cancelled. Do not rely on this archive.") }
    }
    private fun showEntry() {
        body.removeAllViews()
        line("Paste the recovery credential or enter it with the Android keyboard.")
        val field = CredentialTransfer.field(this)
        credentialInput = field
        body.addView(field)
        val status = line("")
        button("Paste recovery credential") {
            status.text = if (CredentialTransfer.pasteInto(field)) "" else
                "Clipboard does not contain a valid recovery credential."
        }
        button("Confirm recovery credential") {
            val input = CredentialTransfer.parse(field.text)
            if (input == null) {
                status.text = "Enter exactly 64 lowercase hexadecimal characters."
            } else {
                field.text.clear()
                val success = try { gate.session()?.confirmCredential(input) == true }
                    finally { input.fill('\u0000') }
                if (success) {
                    showCompletion("Archive readback and credential confirmation completed. Keep the recovery credential separately. Independent recovery has NOT been verified.")
                } else if (gate.session()?.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) {
                    abort("Export expired or cancelled.")
                } else {
                    status.text = "Credential did not match. Paste it again or cancel."
                }
            }
        }
        button("Cancel export") { abort("Cancelled. Do not rely on this archive.") }
    }

    private inner class CredentialView(private val chars: CharArray) : View(this@SecureBackupActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            color = android.graphics.Color.BLACK
        }
        init {
            setBackgroundColor(android.graphics.Color.WHITE)
            isSaveEnabled = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
            if (Build.VERSION.SDK_INT >= 30) {
                importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO
            }
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.textSize = minOf(dp(20).toFloat(), width / 17f)
            for (i in 0..3) canvas.drawText(chars, i * 16, 16, dp(4).toFloat(), dp(30 + i * 32).toFloat(), paint)
        }
        fun wipe() { chars.fill('\u0000'); visibility = INVISIBLE; invalidate() }
    }

    companion object {
        internal const val EXPORT_REVIEW = "io.github.majhaw.tangkey.EXPORT_REVIEW"
        private const val PICK_ARCHIVE = 81
        private const val PICK_CREDENTIAL = 82
    }
}
