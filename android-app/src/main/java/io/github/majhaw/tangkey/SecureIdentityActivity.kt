// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.contentcapture.ContentCaptureManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.core.PublicIdentity
import io.github.majhaw.tangkey.security.*
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

internal fun identityMutationBlocked(): Boolean {
    val state = TangRecoveryService.state.value
    return RecoveryServiceInterlock.reserved.value ||
        (state != TangRecoveryService.State.STOPPED && state != TangRecoveryService.State.FAILED)
}

/** Protected public generation review and explicit mutation. No credentials,
 * archive prerequisite or persisted selection. Storage independently interlocks
 * every mutation and compares the full confirmed identity snapshot.
 */
class SecureIdentityActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val store by lazy { AndroidIdentityStore(applicationContext) }
    private lateinit var body: LinearLayout
    private var resumed = false
    private var epoch = 0L
    private var observed: IdentityState? = null
    private var selected: PublicIdentity? = null
    private var replacement: PublicIdentity? = null
    private var confirm: Button? = null
    private var acknowledgement: CheckBox? = null
    private var stop: Button? = null
    private var warning: TextView? = null
    private var eligible = false
    private var completion: String? = null
    private var applying = false
    private var blockedReason: TextView? = null
    private var ineligibleReason = "Review the operation before continuing."
    private val action by lazy {
        KeyManagementAction.entries.firstOrNull { it.name == intent.getStringExtra(ACTION) }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!resumed) return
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

    override fun onPostResume() {
        super.onPostResume()
        resumed = true
        if (applying) { body.removeAllViews(); line("Applying confirmed identity change...") }
        else completion?.let { showCompletion(it) } ?: refresh()
        main.removeCallbacks(tick)
        main.post(tick)
    }

    override fun onPause() {
        resumed = false
        epoch++
        main.removeCallbacks(tick)
        observed = null
        selected = null
        replacement = null
        clearControls()
        body.removeAllViews()
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        worker.shutdownNow()
        ScreenshotPolicy.detach(this)
        super.onDestroy()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or
                MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0) {
            if (resumed) refresh("Obscured touch rejected. Review cancelled.")
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    private fun clearControls() {
        confirm = null; acknowledgement = null; stop = null; warning = null; eligible = false; blockedReason = null
    }

    private fun line(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 16f
        setPadding(0, 8, 0, 8)
        body.addView(this)
    }

    private fun button(label: String, perform: () -> Unit): Button = Button(this).apply {
        text = label
        filterTouchesWhenObscured = true
        setOnClickListener { if (resumed) perform() }
        body.addView(this)
    }

    private fun updateGate() {
        val blocked = identityMutationBlocked()
        if (blocked) acknowledgement?.isChecked = false
        warning?.visibility = if (blocked) View.VISIBLE else View.GONE
        stop?.visibility = if (blocked) View.VISIBLE else View.GONE
        confirm?.isEnabled = !blocked && eligible && acknowledgement?.isChecked == true
        blockedReason?.text = when {
            blocked -> "Stop Recovery before continuing."
            !eligible -> ineligibleReason
            acknowledgement?.isChecked != true -> "Acknowledge the consequences to continue."
            else -> ""
        }
        blockedReason?.visibility = if (confirm?.isEnabled == true) View.GONE else View.VISIBLE
    }

    private fun refresh(message: String? = null) {
        if (applying || completion != null) return
        val token = ++epoch
        clearControls()
        selected = null; replacement = null; observed = null
        body.removeAllViews()
        line("Checking identity...")
        try {
            worker.execute {
                val state = try { store.state() }
                catch (_: LinkageError) { IdentityState.Unavailable }
                main.post {
                    if (resumed && epoch == token) {
                        observed = state
                        show(message)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            line("Identity worker unavailable.")
            button("Close") { finish() }
        }
    }

    private fun choices(values: List<PublicIdentity>, current: PublicIdentity?,
                        ready: IdentityState.Ready, onSelect: (PublicIdentity) -> Unit) {
        val ids = mutableMapOf<Int, PublicIdentity>()
        val group = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
            values.forEach { identity ->
                val item = RadioButton(this@SecureIdentityActivity).apply {
                    id = View.generateViewId()
                    text = (if (identity == ready.identity) "Active generation" else "Retained generation ${ready.retained.indexOf(identity) + 1}") +
                        "\nSigning: " + identity.signingKid + "\nExchange: " + identity.exchangeKid
                    isSaveEnabled = false
                    filterTouchesWhenObscured = true
                }
                ids[item.id] = identity
                addView(item)
                if (identity == current) check(item.id)
            }
        }
        body.addView(group)
        group.setOnCheckedChangeListener { _, id ->
            if (resumed) ids[id]?.let(onSelect)
        }
    }

    private fun show(message: String? = null) {
        clearControls()
        body.removeAllViews()
        line(action?.label ?: "Advanced key management")
        message?.let { line(it) }
        warning = line("Stop Recovery before modifying the identity.")
        stop = button("Stop Recovery") { requestRecoveryStop(this) }
        val state = observed
        val ready = state as? IdentityState.Ready
        val all = ready?.let { listOf(it.identity) + it.retained }.orEmpty()
        if (ready != null) {
            line("Key generations: ${all.size}/${IdentityKeyring.MAX_GENERATIONS}")
            all.forEachIndexed { index, id ->
                line(if (index == 0) "Active generation" else "Retained generation $index")
                line("Signing: " + id.signingKid + "\nExchange: " + id.exchangeKid)
            }
        } else line(if (state == IdentityState.Unavailable) "Identity unavailable; no automatic repair."
            else "No identity initialized.")
        var label = "Confirm"
        val warningText = when (action) {
            KeyManagementAction.ROTATE -> {
                eligible = ready != null && all.size < IdentityKeyring.MAX_GENERATIONS
                ineligibleReason = if (ready != null) "Maximum number of key generations reached. Delete an existing generation before creating a new one." else "A readable identity is required before rotation."
                label = "Rotate and retain all keys"
                "A new active generation will be generated. All existing keys will be retained. Create a verified independent backup."
            }
            KeyManagementAction.PROMOTE -> {
                if (ready != null) choices(ready.retained, selected, ready) { selected = it; show() }
                eligible = selected != null && all.drop(1).any { it == selected }
                ineligibleReason = if (ready?.retained.isNullOrEmpty()) "No retained generation is available to activate." else "Select a retained generation to activate."
                label = "Make active"
                "The selected generation becomes active; all other keys remain retained. No new keys are generated."
            }
            KeyManagementAction.RETIRE -> {
                if (ready != null) choices(all, selected, ready) { selected = it; replacement = null; show() }
                if (ready != null && selected == ready.identity && all.size > 1) {
                    line("You are about to delete the active generation. Select a replacement active generation before proceeding.")
                    line("Choose the replacement active generation:")
                    choices(ready.retained, replacement, ready) { replacement = it; show() }
                }
                eligible = selected != null && all.any { it == selected } &&
                    (selected != ready?.identity || all.size == 1 || all.drop(1).any { it == replacement })
                ineligibleReason = when {
                    ready == null -> "A readable identity is required."
                    selected == null -> "Select a generation to delete."
                    selected == ready.identity && all.size > 1 -> "Select the replacement active generation."
                    else -> "Review the selected generation."
                }
                label = "Delete selected generation permanently"
                "The selected private keys will be permanently removed. Dependent disks may become inaccessible. Deleting the last generation removes the entire identity. Keep a verified backup and independent fallback."
            }
            KeyManagementAction.DELETE_IDENTITY -> {
                eligible = state == IdentityState.Unavailable || ready != null
                ineligibleReason = "No local identity is available to delete."
                label = "Delete entire identity permanently"
                "All local identity keys will be removed; application settings and external archives remain. Dependent disks may become inaccessible. No identity is generated automatically."
            }
            else -> "Choose an operation from Advanced key management."
        }
        line(warningText)
        acknowledgement = CheckBox(this).apply {
            text = "I have reviewed the selected operation and understand its consequences."
            isSaveEnabled = false
            filterTouchesWhenObscured = true
            setOnCheckedChangeListener { _, _ -> updateGate() }
            body.addView(this)
        }
        blockedReason = line("")
        confirm = button(label) { perform() }
        button("Close") { finish() }
        updateGate()
    }

    private fun showCompletion(message: String) {
        clearControls()
        body.removeAllViews()
        line(message)
        line("Review the updated identity in Advanced key management.")
        button("Close") { finish() }
    }

    private fun perform() {
        val expected = observed ?: return
        val ready = expected as? IdentityState.Ready
        val generation = selected
        val successor = replacement
        if (applying || !eligible || acknowledgement?.isChecked != true || identityMutationBlocked()) return
        applying = true
        ++epoch
        clearControls()
        body.removeAllViews()
        line("Applying confirmed identity change...")
        try {
            worker.execute {
                var success = false
                val message = try {
                    when (action) {
                        KeyManagementAction.ROTATE -> store.rotateConfirmed(true, requireNotNull(ready))
                        KeyManagementAction.PROMOTE -> store.makeActive(true, requireNotNull(ready), requireNotNull(generation))
                        KeyManagementAction.RETIRE -> {
                            val current = requireNotNull(ready)
                            if (current.retained.isEmpty()) store.deleteIdentity(true, current)
                            else store.removeGeneration(true, current, requireNotNull(generation), successor)
                        }
                        KeyManagementAction.DELETE_IDENTITY -> store.deleteIdentity(true, expected)
                        else -> error("Invalid identity action")
                    }
                    success = true
                    when (action) {
                        KeyManagementAction.ROTATE -> "Identity rotated. Existing generations retained."
                        KeyManagementAction.PROMOTE -> "Active generation updated"
                        KeyManagementAction.RETIRE -> if (ready?.retained.isNullOrEmpty()) "Identity deleted" else "Selected generation deleted"
                        else -> "Identity deleted"
                    }
                } catch (e: Exception) { identityFailureMessage(e) }
                catch (_: LinkageError) { "Cryptographic provider unavailable. Refresh identity status." }
                main.post {
                    applying = false
                    if (success) {
                        completion = message
                        if (resumed && !isFinishing && !isDestroyed) showCompletion(message)
                    } else if (resumed && !isFinishing && !isDestroyed) refresh(message)
                }
            }
        } catch (_: RejectedExecutionException) { applying = false; refresh("Identity worker unavailable.") }
    }

    companion object { internal const val ACTION = "io.github.majhaw.tangkey.IDENTITY_ACTION" }
}
