// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.text.Selection
import android.text.Spannable
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipboardManager as ComposeClipboardManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import java.lang.ref.WeakReference

/** The grant is checked at publication, not just at UI rendering. */
internal fun publishInterfaceText(value: String, publish: (String) -> Unit): Boolean {
    if (!ScreenshotPolicy.allowed.value) return false
    return try { publish(value); true } catch (_: Exception) { false }
}

internal fun copyInterfaceText(context: Context, value: String, label: String = "TangKey interface text"): Boolean =
    publishInterfaceText(value) { check(publishClipboardText(context, it, label)) }

/** Explicit user-selected report export, separate from generic interface selection.
 * Only call from purpose-built report buttons, not arbitrary selectable text.
 */
internal fun copyExplicitReport(context: Context, value: String, label: String): Boolean =
    publishClipboardText(context, value, label)

private fun publishClipboardText(context: Context, value: String, label: String): Boolean = try {
    val clip = ClipData.newPlainText(label, value).apply {
        description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    }
    requireNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
    true
} catch (_: Exception) { false }

private val LocalPrivacySelectionScope = staticCompositionLocalOf { false }

/** The selection manager receives gated clipboard interfaces; the children get
 * the original interfaces back, so editable fields and purpose-built exports
 * do not inherit generic read-only clipboard restrictions.
 */
@Suppress("DEPRECATION")
@Composable
private fun GatedSelectionContainer(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val clipboard = LocalClipboard.current
    val legacy = LocalClipboardManager.current
    val gated = remember(clipboard) {
        object : Clipboard by clipboard {
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                if (ScreenshotPolicy.allowed.value && clipEntry != null) clipboard.setClipEntry(clipEntry)
            }
        }
    }
    val gatedLegacy = remember(legacy) {
        object : ComposeClipboardManager by legacy {
            override fun setText(annotatedString: AnnotatedString) {
                if (ScreenshotPolicy.allowed.value) legacy.setText(annotatedString)
            }
            override fun setClip(clipEntry: ClipEntry?) {
                if (ScreenshotPolicy.allowed.value && clipEntry != null) legacy.setClip(clipEntry)
            }
        }
    }
    CompositionLocalProvider(LocalClipboard provides gated, LocalClipboardManager provides gatedLegacy) {
        SelectionContainer(modifier = modifier) {
            CompositionLocalProvider(LocalClipboard provides clipboard, LocalClipboardManager provides legacy,
                LocalPrivacySelectionScope provides true) { content() }
        }
    }
}

/** A common selectable area, not one selection manager per paragraph. Moving
 * the content retains its remembered UI state while revocation destroys the
 * manager, handles and toolbar. The live clipboard gate also rejects stale copy.
 */
@Composable
internal fun PrivacySelectionScope(content: @Composable () -> Unit) {
    val allowed by ScreenshotPolicy.allowed.collectAsState()
    val latest = rememberUpdatedState(content)
    val retained = remember { movableContentOf { latest.value() } }
    if (allowed) GatedSelectionContainer { retained() }
    else DisableSelection {
        CompositionLocalProvider(LocalPrivacySelectionScope provides false) { retained() }
    }
}

/** Dialogs live in a different window: never register their text in the parent
 * screen's selection manager. Multi-paragraph dialog bodies have their own scope.
 */
@Composable
internal fun PrivacyDialogBoundary(content: @Composable () -> Unit) {
    DisableSelection {
        CompositionLocalProvider(LocalPrivacySelectionScope provides false) { content() }
    }
}

@Composable
internal fun PrivacyText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current
) {
    val allowed by ScreenshotPolicy.allowed.collectAsState()
    if (!allowed || LocalPrivacySelectionScope.current) {
        Text(text, modifier = modifier, color = color, style = style)
    } else {
        GatedSelectionContainer(modifier) { Text(text, color = color, style = style) }
    }
}

/** Native read-only text. Never use for a credential EditText. The platform
 * selection menu permits Copy/Select all only, not external text-processing or
 * sharing actions. Revocation terminates any open action mode.
 */
internal class NativePrivacyText(context: Context) : TextView(context) {
    private var activeMode: WeakReference<ActionMode>? = null
    internal var mergeableParagraph = false
    init {
        customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                if (!ScreenshotPolicy.allowed.value) return false
                activeMode = WeakReference(mode)
                return true
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                if (!ScreenshotPolicy.allowed.value) { mode.finish(); return false }
                for (i in menu.size() - 1 downTo 0) {
                    val id = menu.getItem(i).itemId
                    if (id != android.R.id.copy && id != android.R.id.selectAll) menu.removeItem(id)
                }
                return true
            }
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (!ScreenshotPolicy.allowed.value) { mode.finish(); return true }
                return item.itemId != android.R.id.copy && item.itemId != android.R.id.selectAll
            }
            override fun onDestroyActionMode(mode: ActionMode) { activeMode = null }
        }
    }
    private fun dismissPrivacySelection() {
        activeMode?.get()?.finish()
        activeMode = null
        (text as? Spannable)?.let { Selection.removeSelection(it) }
    }
    fun dismissSelectionOutside(event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_DOWN || activeMode?.get() == null) return
        val location = IntArray(2)
        getLocationOnScreen(location)
        if (!isShown || event.rawX < location[0] || event.rawX >= location[0] + width ||
            event.rawY < location[1] || event.rawY >= location[1] + height) dismissPrivacySelection()
    }
    fun applyPrivacy(allow: Boolean) {
        if (!allow) dismissPrivacySelection()
        setTextIsSelectable(allow)
    }
    override fun onTextContextMenuItem(id: Int): Boolean {
        if (!ScreenshotPolicy.allowed.value) return true
        if (id == android.R.id.copy) {
            val start = selectionStart
            val end = selectionEnd
            if (start in 0..text.length && end in 0..text.length && start != end) {
                copyInterfaceText(context, text.subSequence(minOf(start, end), maxOf(start, end)).toString())
                dismissPrivacySelection()
            }
            return true
        }
        if (id == android.R.id.selectAll) return super.onTextContextMenuItem(id)
        return true
    }
}

/** Adjacent static paragraphs share one native selection surface. Dynamic
 * status/warning views remain separate, so callers can safely update or hide them.
 */
internal fun appendNativePrivacyLine(body: LinearLayout, value: String, padding: Int,
                                     standalone: Boolean = false): TextView {
    val previous = if (body.childCount > 0) body.getChildAt(body.childCount - 1) as? NativePrivacyText else null
    if (!standalone && value.isNotEmpty() && previous?.mergeableParagraph == true) {
        previous.text = previous.text.toString() + "\n\n" + value
        return previous
    }
    return NativePrivacyText(body.context).apply {
        text = value
        textSize = 16f
        setPadding(0, padding, 0, padding)
        mergeableParagraph = !standalone && value.isNotEmpty()
        ScreenshotPolicy.registerText(this)
        body.addView(this)
    }
}

/** Do not turn a Button/CheckBox/RadioButton into selectable text, which would
 * interfere with its action. A permitted long press copies its current label.
 */
internal fun applyControlCopy(view: TextView, allow: Boolean) {
    if (!allow) {
        view.setOnLongClickListener(null)
        view.isLongClickable = false
        return
    }
    view.setOnLongClickListener {
        val copied = copyInterfaceText(view.context, view.text.toString())
        Toast.makeText(view.context, if (copied) "Text copied." else "Text could not be copied.",
            Toast.LENGTH_SHORT).show()
        true
    }
    view.isLongClickable = true
}
