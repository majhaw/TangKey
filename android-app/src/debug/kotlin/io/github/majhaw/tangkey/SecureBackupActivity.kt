// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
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

/** No IME, editable String, paste, saved state or autofill. Caller owns taken input. */
internal class HexEntry {
    private val chars = CharArray(64)
    var length = 0
        private set
    fun add(char: Char) {
        if (length < chars.size && char in "0123456789abcdef") chars[length++] = char
    }
    fun erase() {
        if (length > 0) chars[--length] = '\u0000'
    }
    fun clear() {
        chars.fill('\u0000')
        length = 0
    }
    fun take(): CharArray? {
        if (length != chars.size) return null
        return chars.copyOf().also { clear() }
    }
}

/** Debug-only local export. Dedicated secure window; no secret in view text/state. */
class SecureBackupActivity : Activity() {
    private val gate = ExportScreenGate()
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val entry = HexEntry()
    private lateinit var body: LinearLayout
    private var secretView: CredentialView? = null
    private var foreground = false
    private var pickerPending = false
    private var expected: IdentityState.Ready? = null
    private var selected: Uri? = null
    private var pickerReturned = false
    private val workflow by lazy { BackupWorkflow.forContext(applicationContext) }
    private val expiry = object : Runnable {
        override fun run() {
            val session = gate.session() ?: return
            if (!foreground || session.state() == BackupExportSession.State.ABORTED) {
                abort("Export expired or cancelled. The encrypted document may remain; do not rely on it.")
            } else handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        val scroll = ScrollView(this).apply {
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            isSaveEnabled = false
            filterTouchesWhenObscured = true
        }
        scroll.addView(body)
        setContentView(scroll)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or
                MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0) {
            if (foreground) abort("Obscured touch rejected. Export cancelled.")
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onPostResume() {
        super.onPostResume()
        foreground = true
        if (pickerReturned) consumePicker()
        else if (!pickerPending) showStart()
    }

    override fun onPause() {
        foreground = false
        clearSecrets()
        // The picker may preserve only the confirmed PUBLIC snapshot.
        if (!pickerPending && !pickerReturned) {
            expected = null
            selected = null
        }
        body.removeAllViews()
        super.onPause()
    }

    override fun onDestroy() {
        clearSecrets()
        expected = null
        selected = null
        executor.shutdownNow()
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
        setOnClickListener { if (foreground) action() }
        body.addView(this)
    }
    private fun clearDisplay() {
        secretView?.wipe()
        secretView = null
        entry.clear()
    }
    private fun clearSecrets() {
        handler.removeCallbacks(expiry)
        clearDisplay()
        gate.restart()
    }
    private fun abort(message: String) {
        clearSecrets()
        pickerPending = false
        pickerReturned = false
        selected = null
        expected = null
        body.removeAllViews()
        line(message)
        button("Start again") { showStart() }
        button("Close") { finish() }
    }
    private fun showStart() {
        clearSecrets()
        body.removeAllViews()
        line("Experimental encrypted identity backup")
        line("Do not use this debug identity with a real disk. Keep the encrypted archive and recovery credential separately. Together they can clone this identity. Keep a separate tested LUKS passphrase.")
        button("Review identity for export") { review() }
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
                if (foreground && gate.isCurrent(token)) {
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
        if (requestCode != PICK_ARCHIVE || !pickerPending) return
        pickerPending = false
        pickerReturned = true
        selected = if (resultCode == RESULT_OK) data?.data else null
        if (foreground) consumePicker()
    }
    private fun consumePicker() {
        pickerReturned = false
        val uri = selected
        val snapshot = expected
        selected = null
        expected = null
        if (uri?.scheme != "content" || snapshot == null) {
            abort("No archive selected. No recovery credential was generated.")
            return
        }
        // Picker is finished; only now may a credential be generated.
        val token = gate.restart()
        body.removeAllViews()
        line("Writing and verifying encrypted archive...")
        button("Cancel") { abort("Cancelled. An incomplete encrypted document may remain.") }
        executor.execute {
            if (!gate.isCurrent(token)) return@execute
            val session = workflow.beginExport(true, snapshot)
            val verified = if (session != null && gate.attach(token, session)) {
                handler.post {
                    if (foreground && gate.isCurrent(token)) handler.post(expiry)
                }
                session.writeArchive { EncryptedArchiveIo.writeDocument(contentResolver, uri, it) }
            } else false
            handler.post {
                if (foreground && gate.isCurrent(token)) {
                    if (verified && session != null) {
                        val chars = session.credentialForDisplay()
                        if (chars == null) abort("Export expired.") else showCredential(chars)
                    } else abort("Export failed. The identity was not changed; an incomplete encrypted document may remain.")
                }
            }
        }
    }

    private fun showCredential(chars: CharArray) {
        body.removeAllViews()
        line("Archive readback verified. Record this recovery credential separately, offline. It will not be displayed again in this session.")
        val view = CredentialView(chars)
        secretView = view
        body.addView(view, LinearLayout.LayoutParams(-1, dp(152)))
        button("I recorded the credential — hide and confirm") {
            clearDisplay()
            showEntry()
        }
        button("Cancel export") { abort("Cancelled. Do not rely on this archive.") }
    }
    private fun showEntry() {
        body.removeAllViews()
        line("Re-enter all 64 lowercase hexadecimal characters. The credential is hidden.")
        val progress = line("0 / 64")
        val confirm = Button(this).apply {
            text = "Confirm recovery credential"
            isEnabled = false
            filterTouchesWhenObscured = true
        }
        fun update() {
            progress.text = "${entry.length} / 64"
            confirm.isEnabled = entry.length == 64
        }
        for (row in "0123456789abcdef".chunked(4)) {
            val keys = LinearLayout(this)
            for (char in row) keys.addView(Button(this).apply {
                text = char.toString()
                filterTouchesWhenObscured = true
                setOnClickListener { if (foreground) { entry.add(char); update() } }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            body.addView(keys)
        }
        button("Delete last character") { entry.erase(); update() }
        button("Clear entry") { entry.clear(); update() }
        body.addView(confirm)
        confirm.setOnClickListener {
            if (foreground) {
                val input = entry.take() ?: return@setOnClickListener
                val success = try { gate.session()?.confirmCredential(input) == true }
                    finally { input.fill('\u0000') }
                if (success) {
                    clearSecrets()
                    body.removeAllViews()
                    line("Archive readback and credential confirmation completed. Independent recovery has NOT been verified.")
                    button("Close") { finish() }
                } else if (gate.session()?.state() != BackupExportSession.State.CREDENTIAL_PRESENTED) {
                    abort("Export expired or cancelled.")
                } else {
                    update()
                    line("Credential did not match. Re-enter it or cancel.")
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
            importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.textSize = minOf(dp(20).toFloat(), width / 17f)
            for (i in 0..3) canvas.drawText(chars, i * 16, 16, dp(4).toFloat(), dp(30 + i * 32).toFloat(), paint)
        }
        fun wipe() { chars.fill('\u0000'); visibility = INVISIBLE; invalidate() }
    }

    private companion object { const val PICK_ARCHIVE = 81 }
}
