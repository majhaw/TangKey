// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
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
    private var queuedCredential: CharArray? = null
    @Synchronized fun restart(): Long {
        queuedCredential?.fill('\u0000')
        queuedCredential = null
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

    /** Transfer ownership of the authenticated credential to this foreground epoch.
     * A stale worker cannot leave characters captured by a queued UI callback.
     */
    @Synchronized fun queueCredential(token: Long, chars: CharArray): Boolean {
        if (token != epoch || queuedCredential != null ||
            current?.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) {
            chars.fill('\u0000')
            return false
        }
        queuedCredential = chars
        return true
    }

    @Synchronized fun takeCredential(token: Long): CharArray? {
        if (token != epoch) return null
        val chars = queuedCredential
        queuedCredential = null
        if (current?.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) {
            chars?.fill('\u0000')
            return null
        }
        return chars
    }
}

internal enum class BackupExportMethod { CLIPBOARD, FILE }

/** Preserve the RC3 system picker contract, including provider-native naming and replacement. */
internal fun exportDocumentIntent(archive: Boolean): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = if (archive) "application/octet-stream" else "text/plain"
        putExtra(Intent.EXTRA_TITLE,
            if (archive) "TangKey-identity.tkb" else "TangKey-recovery-credential.txt")
    }

internal sealed interface ExportDestinations {
    data class NeedCredential(val archive: Uri) : ExportDestinations
    data class Ready(val archive: Uri, val credential: Uri?) : ExportDestinations
    data class Rejected(val message: String) : ExportDestinations
}

/** A file export never becomes Ready until both final, distinct content destinations
 * have been returned. The system picker may have created empty documents already.
 */
internal fun resolveExportDestinations(method: BackupExportMethod?, archive: Uri?,
    credential: Uri? = null, credentialReturned: Boolean = false): ExportDestinations {
    if (method == null) return ExportDestinations.Rejected("Export selection expired. No export data was written.")
    if (archive?.scheme != "content" || archive.authority.isNullOrBlank())
        return ExportDestinations.Rejected("Archive selection cancelled or invalid. No export data was written.")
    if (method == BackupExportMethod.CLIPBOARD) {
        if (credentialReturned) return ExportDestinations.Rejected("Unexpected credential destination. No export data was written.")
        return ExportDestinations.Ready(archive, null)
    }
    if (!credentialReturned) return ExportDestinations.NeedCredential(archive)
    if (credential == null)
        return ExportDestinations.Rejected("Credential file selection cancelled. No export data was written. An empty archive document may remain.")
    if (!CredentialTransfer.distinctDocuments(archive, credential))
        return ExportDestinations.Rejected("The recovery credential file must be different from the encrypted archive. No export data was written. Empty documents may remain.")
    return ExportDestinations.Ready(archive, credential)
}

/** Validate the provider-returned names, never the suggested name or URI path.
 * Only export is restricted; older backup names remain importable/verifiable.
 * Names are not proof of distinct physical backing storage.
 */
internal fun exportDestinationError(archive: Uri, credential: Uri?, name: (Uri) -> String?): String? {
    if (credential != null && !CredentialTransfer.distinctDocuments(archive, credential))
        return "The recovery credential file must be different from the encrypted archive. No export data was written."
    if (!CredentialTransfer.hasExportExtension(name(archive), ".tkb"))
        return "The encrypted archive file name must end in .tkb. No export data was written."
    if (credential != null && !CredentialTransfer.hasExportExtension(name(credential), ".txt"))
        return "The recovery credential file name must end in .txt. No export data was written."
    return null
}

/** Local export. RC3 archive picker precedes the credential transfer choice;
 * no secret crosses a picker and no export data is written before all destinations are selected.
 */
class SecureBackupActivity : Activity() {
    private val gate = ExportScreenGate()
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var body: LinearLayout
    private var activityResumed = false
    private var firstExportReview = false
    private var pickerPending = false
    private var pickerRequest = 0
    private var archiveDestination: Uri? = null
    private var exportMethod: BackupExportMethod? = null
    private var clipboardToken: Long? = null
    private var writeInFlight = false
    private var interruptedExport = false
    private var completion: String? = null
    private val credentialDisplay = RecoveryCredentialDisplay(
        { task, delay -> handler.postDelayed(task, delay) },
        { task -> handler.removeCallbacks(task) }
    )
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
        interruptedExport = savedInstanceState?.getBoolean(INTERRUPTED_EXPORT, false) == true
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
        ScreenshotPolicy.dismissNativeSelectionOutside(this, event)
        return super.dispatchTouchEvent(event)
    }

    override fun onPostResume() {
        super.onPostResume()
        activityResumed = true
        if (completion != null) showCompletion(requireNotNull(completion))
        else if (interruptedExport)
            abort("Export interrupted. Selected documents may be empty or incomplete; do not rely on this export.")
        else if (pickerReturned) consumePicker()
        else if (!pickerPending) {
            if (firstExportReview) {
                firstExportReview = false
                review()
            } else showStart()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && activityResumed) clipboardToken?.let(::completeClipboard)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // Only a nonsecret warning hint survives recreation. No URI, snapshot,
        // credential, confirmation, or pending picker authorization is saved.
        outState.putBoolean(INTERRUPTED_EXPORT,
            interruptedExport || writeInFlight || pickerPending || pickerReturned || archiveDestination != null)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        activityResumed = false
        if (writeInFlight) interruptedExport = true
        clearSecrets()
        // The picker may preserve only the confirmed PUBLIC snapshot.
        if (!pickerPending && !pickerReturned) {
            expected = null
            selected = null
            archiveDestination = null
            exportMethod = null
        }
        body.removeAllViews()
        super.onPause()
    }

    override fun onDestroy() {
        clearSecrets()
        expected = null
        selected = null
        archiveDestination = null
        exportMethod = null
        executor.shutdownNow()
        ScreenshotPolicy.detach(this)
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun line(value: String, standalone: Boolean = false): TextView =
        appendNativePrivacyLine(body, value, dp(6), standalone)

    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        filterTouchesWhenObscured = true
        setOnClickListener { if (activityResumed) action() }
        ScreenshotPolicy.registerControlLabel(this)
        body.addView(this)
    }
    private fun clearSecrets() {
        credentialDisplay.clear()
        handler.removeCallbacks(expiry)
        clipboardToken = null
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
        exportMethod = null
        interruptedExport = false
        writeInFlight = false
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
        button("Export identity") { review() }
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
                            line(generationLabel(index))
                            line("Signing: ${identity.signingKid}\nExchange: ${identity.exchangeKid}")
                        }
                        line("Next, choose where to save the encrypted identity archive. The file name must end in .tkb. The Android file picker handles file names and replacement.")
                        button("Confirm identity and choose archive") {
                            expected = state
                            chooseDocument(PICK_ARCHIVE)
                        }
                        button("Cancel") { abort("Cancelled.") }
                    }
                }
            }
        }
    }
    private fun showExportMethod(message: String? = null) {
        body.removeAllViews()
        line("Recovery credential")
        line("Choose how to export the recovery credential. Keep it separately from the encrypted archive. An archive and its credential together can clone your identity.")
        line("Export to Clipboard saves the selected archive and copies the recovery credential automatically. Clipboard contents may be temporary.")
        line("Export to File opens the Android file picker to select a separate recovery credential file. The file name must end in .txt.")
        line("Never replace your only usable backup or credential.")
        message?.let { line(it) }
        button("Export to Clipboard") { selectMethod(BackupExportMethod.CLIPBOARD) }
        button("Export to File") { selectMethod(BackupExportMethod.FILE) }
        button("Cancel export") { abort("Cancelled. No export data was written. An empty archive document may remain.") }
    }

    private fun selectMethod(method: BackupExportMethod) {
        val snapshot = expected
        if (snapshot == null || pickerPending) return
        val destinations = resolveExportDestinations(method, archiveDestination)
        when (destinations) {
            is ExportDestinations.NeedCredential -> {
                exportMethod = method
                chooseDocument(PICK_CREDENTIAL)
            }
            is ExportDestinations.Ready -> beginWrite(destinations.archive, snapshot, destinations.credential)
            is ExportDestinations.Rejected -> abort(destinations.message)
        }
    }

    private fun chooseDocument(request: Int) {
        pickerPending = true
        pickerRequest = request
        body.removeAllViews()
        val archive = request == PICK_ARCHIVE
        line(if (archive) "Choose the encrypted archive document (.tkb)." else "Choose a separate recovery credential document (.txt).")
        try {
            startActivityForResult(exportDocumentIntent(archive), request)
        } catch (_: Exception) {
            if (archive) abort("Document picker unavailable. No export data was written.")
            else {
                pickerPending = false
                pickerRequest = 0
                exportMethod = null
                showExportMethod("Credential document picker unavailable.")
            }
        }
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
            abort("Export selection expired. No export data was written.")
            return
        }
        when (request) {
            PICK_ARCHIVE -> {
                if (uri?.scheme != "content" || uri.authority.isNullOrBlank()) {
                    abort("Archive selection cancelled or invalid. No export data was written.")
                    return
                }
                archiveDestination = uri
                showExportMethod()
            }
            PICK_CREDENTIAL -> {
                val destinations = resolveExportDestinations(exportMethod, archiveDestination, uri, true)
                exportMethod = null
                when (destinations) {
                    is ExportDestinations.Ready -> beginWrite(destinations.archive, snapshot, destinations.credential)
                    is ExportDestinations.Rejected -> showExportMethod(destinations.message)
                    is ExportDestinations.NeedCredential -> abort("Unexpected document selection. No export data was written.")
                }
            }
            else -> abort("Unknown document selection. No export data was written.")
        }
    }

    private fun canReadAndWrite(uri: Uri): Boolean = try {
        checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) { false }

    private fun beginWrite(uri: Uri, snapshot: IdentityState.Ready, credentialFile: Uri?) {
        // Fail before generating a credential or truncating either destination if
        // either actual transient grant is missing. A provider can still fail later.
        if (!canReadAndWrite(uri) || (credentialFile != null && !canReadAndWrite(credentialFile))) {
            abort("Read and write access is required for every selected document. No export data was written.")
            return
        }
        // Both pickers are finished before any credential can be generated.
        expected = null
        archiveDestination = null
        exportMethod = null
        selected = null
        val token = gate.restart()
        writeInFlight = true
        body.removeAllViews()
        line("Writing and verifying export. Keep TangKey open until completion.")
        executor.execute {
            if (!gate.isCurrent(token)) return@execute
            val error = exportDestinationError(uri, credentialFile) { CredentialTransfer.documentName(contentResolver, it) }
            if (error != null) {
                handler.post { if (activityResumed && gate.isCurrent(token)) abort(error) }
                return@execute
            }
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
                            // Recheck the returned names before opening the credential output.
                            if (exportDestinationError(uri, credentialFile) { CredentialTransfer.documentName(contentResolver, it) } == null &&
                                gate.isCurrent(token))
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
            } else if (verified && session != null) {
                var chars: CharArray? = null
                var queued = false
                try {
                    if (gate.isCurrent(token)) {
                        val candidate = session.credentialForDisplay()
                        chars = candidate
                        if (candidate != null && gate.isCurrent(token)) {
                            val archive = EncryptedArchiveIo.readDocument(contentResolver, uri)
                            if (java.security.MessageDigest.isEqual(requireNotNull(digest),
                                    java.security.MessageDigest.getInstance("SHA-256").digest(archive))) {
                                verifyCurrentArchive(archive, candidate.copyOf()) { snapshot }
                                queued = gate.queueCredential(token, candidate)
                            }
                        }
                    }
                } catch (_: Exception) { queued = false }
                catch (_: LinkageError) { queued = false }
                finally {
                    if (!queued) {
                        chars?.fill('\u0000')
                        session.close()
                    }
                }
                handler.post {
                    if (activityResumed && gate.isCurrent(token)) {
                        if (queued) completeClipboard(token)
                        else abort("Archive authentication failed or export expired. The archive may remain; do not rely on it.")
                    }
                }
            } else handler.post {
                if (activityResumed && gate.isCurrent(token))
                    abort("Export failed. The identity was not changed; an incomplete encrypted document may remain.")
            }
        }
    }

    /** The transfer was explicitly chosen before the final picker. Wait for actual
     * focus, never publish from a worker or a stale/background foreground epoch.
     */
    private fun completeClipboard(token: Long) {
        if (!activityResumed || !gate.isCurrent(token)) return
        if (!hasWindowFocus()) {
            clipboardToken = token
            return
        }
        clipboardToken = null
        val chars = gate.takeCredential(token)
        val session = gate.session()
        if (chars == null || session == null) {
            chars?.fill('\u0000')
            abort("Export expired. The encrypted archive may remain; do not rely on it.")
            return
        }
        var readback: CharArray? = null
        var display: CharArray? = null
        val success = try {
            if (session.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) false
            else {
                val checked = CredentialTransfer.copyVerified(this, chars)
                readback = checked
                val confirmed = checked != null && gate.isCurrent(token) && session.confirmCredential(checked)
                if (confirmed) display = chars.copyOf()
                confirmed
            }
        } catch (_: Exception) { false }
        finally {
            chars.fill('\u0000')
            readback?.fill('\u0000')
            session.close()
        }
        if (success)
            showCompletion("Encrypted archive saved, read back and authenticated. Recovery credential copied to the clipboard and checked. Save it separately now; clipboard contents may be temporary. Independent recovery has NOT been verified.", display)
        else {
            display?.fill('\u0000')
            abort("Clipboard transfer could not be verified. The archive or clipboard contents may remain; do not rely on this export.")
        }
    }

    private fun showCompletion(message: String, display: CharArray? = null) {
        writeInFlight = false
        interruptedExport = false
        completion = message
        clearSecrets()
        body.removeAllViews()
        line(message)
        if (display != null) {
            line("Recovery credential")
            val view = RecoveryCredentialView(this, display)
            body.addView(view, LinearLayout.LayoutParams(-1, dp(152)))
            credentialDisplay.show(view)
        }
        button("Close") { finish() }
    }

    companion object {
        internal const val EXPORT_REVIEW = "io.github.majhaw.tangkey.EXPORT_REVIEW"
        private const val PICK_ARCHIVE = 81
        private const val PICK_CREDENTIAL = 82
        private const val INTERRUPTED_EXPORT = "interrupted_export"
    }
}

/** Main-thread owner of the displayed credential and its expiry callback.
 * Scheduler injection permits deterministic instrumentation without waiting five minutes.
 * A removed or stale callback cannot clear a later presentation.
 */
internal class RecoveryCredentialDisplay(
    private val schedule: (Runnable, Long) -> Boolean,
    private val cancel: (Runnable) -> Unit
) {
    private var view: RecoveryCredentialView? = null
    private var expiry: Runnable? = null

    fun show(next: RecoveryCredentialView) {
        clear()
        view = next
        val task = Runnable { if (view === next) clear() }
        expiry = task
        if (!schedule(task, 300_000L)) clear()
    }

    fun clear() {
        val task = expiry
        expiry = null
        val previous = view
        view = null
        previous?.wipe()
        if (task != null) cancel(task)
    }
}

// Same four-line Canvas presentation as RC3, with owned mutable characters.
// No TextView selection, accessibility text, autofill or saved view state.
internal class RecoveryCredentialView(context: android.content.Context, private val chars: CharArray) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        color = android.graphics.Color.BLACK
    }
    init {
        require(chars.size == 64)
        setBackgroundColor(android.graphics.Color.WHITE)
        isSaveEnabled = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        if (Build.VERSION.SDK_INT >= 30) importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO
    }
    private fun dp(value: Int) = value * resources.displayMetrics.density
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.textSize = minOf(dp(20), width / 17f)
        for (i in 0..3) canvas.drawText(chars, i * 16, 16, dp(4), dp(30 + i * 32), paint)
    }
    fun wipe() { chars.fill('\u0000'); visibility = INVISIBLE; invalidate() }
}
