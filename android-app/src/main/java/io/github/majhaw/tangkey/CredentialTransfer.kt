// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import java.io.InputStream
import java.io.OutputStream
import android.provider.DocumentsContract
import android.provider.OpenableColumns

/** Explicit user-directed transfer. Platform clipboard/IME copies cannot be wiped here. */
internal object CredentialTransfer {
    fun parse(text: CharSequence): CharArray? {
        if (text.length != 64 || text.any { it !in "0123456789abcdef" }) return null
        return CharArray(64) { text[it] }
    }

    fun sensitiveClip(chars: CharArray): ClipData {
        require(chars.size == 64 && chars.all { it in "0123456789abcdef" })
        return ClipData.newPlainText("TangKey recovery credential", String(chars)).apply {
            description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
    }

    fun paste(context: Context): CharArray? = try {
        val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
        if (clip?.itemCount == 1) clip.getItemAt(0).text?.let(::parse) else null
    } catch (_: Exception) { null }

    /** Explicit single publication plus exact immediate readback, not durable storage proof.
     * Caller wipes the returned characters. Never silently retry or clear the clipboard.
     */
    fun copyVerified(chars: CharArray, write: (ClipData) -> Unit, read: () -> CharArray?): CharArray? {
        var checked: CharArray? = null
        try {
            write(sensitiveClip(chars))
            val actual = read() ?: return null
            checked = actual
            if (!actual.contentEquals(chars)) return null
            checked = null
            return actual
        } catch (_: Exception) { return null }
        finally { checked?.fill('\u0000') }
    }

    fun copyVerified(context: Context, chars: CharArray): CharArray? {
        val manager = context.getSystemService(ClipboardManager::class.java) ?: return null
        return copyVerified(chars, { manager.setPrimaryClip(it) }, { paste(context) })
    }

    /** ASCII hex, optionally one LF or CRLF at EOF. Bounded even for hostile streams. */
    fun read(open: () -> InputStream): CharArray {
        val bytes = ByteArray(67)
        try {
            var size = 0
            open().use { input ->
                while (size < bytes.size) {
                    val count = input.read(bytes, size, bytes.size - size)
                    if (count < 0) break
                    check(count > 0)
                    size += count
                }
            }
            require(size == 64 || (size == 65 && bytes[64] == 10.toByte()) ||
                (size == 66 && bytes[64] == 13.toByte() && bytes[65] == 10.toByte()))
            for (i in 0 until 64) require(bytes[i].toInt().toChar() in "0123456789abcdef")
            return CharArray(64) { bytes[it].toInt().toChar() }
        } finally { bytes.fill(0) }
    }

    fun readDocument(resolver: ContentResolver, uri: Uri): CharArray {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        return read { requireNotNull(resolver.openInputStream(uri)) }
    }

    /** Provider-returned display name only; no fallback to URI path or guessed title. */
    fun documentName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column < 0 || !cursor.moveToFirst() || cursor.isNull(column)) null
            else cursor.getString(column)
        }
    } catch (_: Exception) { null }

    fun hasExportExtension(name: String?, extension: String): Boolean =
        name != null && name.length > extension.length &&
            name.endsWith(extension, ignoreCase = true) &&
            name.dropLast(extension.length).isNotBlank()

    /** Different URI/ID values and display names are not proof of physical
     * separation for arbitrary providers. Retain the final authenticated readback.
     */
    fun distinctDocuments(first: Uri, second: Uri): Boolean {
        if (first.scheme != ContentResolver.SCHEME_CONTENT ||
            second.scheme != ContentResolver.SCHEME_CONTENT || first.authority.isNullOrBlank() ||
            second.authority.isNullOrBlank() || first == second) return false
        if (first.authority == second.authority) {
            val a = try { DocumentsContract.getDocumentId(first) } catch (_: Exception) { return false }
            val b = try { DocumentsContract.getDocumentId(second) } catch (_: Exception) { return false }
            if (a == b) return false
        }
        return true
    }

    /** Return a verified, independently read credential. Caller wipes it.
     * No write on invalid input. No silent retry or deletion of provider data.
     */
    fun writeVerified(chars: CharArray, output: () -> OutputStream, input: () -> InputStream): CharArray? {
        if (chars.size != 64 || chars.any { it !in "0123456789abcdef" }) return null
        val bytes = ByteArray(64) { chars[it].code.toByte() }
        var readback: CharArray? = null
        try {
            output().use { stream ->
                stream.write(bytes)
                stream.flush()
            }
            val checked = read(input)
            readback = checked
            if (!checked.contentEquals(chars)) return null
            readback = null
            return checked
        } catch (_: Exception) { return null }
        finally { bytes.fill(0); readback?.fill('\u0000') }
    }

    fun writeDocument(resolver: ContentResolver, uri: Uri, chars: CharArray): CharArray? {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        return writeVerified(chars,
            { requireNotNull(resolver.openOutputStream(uri, "wt")) },
            { requireNotNull(resolver.openInputStream(uri)) })
    }

    fun field(context: Context): EditText = EditText(context).apply {
        hint = "Recovery credential"
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_DONE
        filters = arrayOf(InputFilter.LengthFilter(128))
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        if (Build.VERSION.SDK_INT >= 30) {
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO
        }
        filterTouchesWhenObscured = true
    }

    fun pasteInto(field: EditText): Boolean {
        val chars = paste(field.context) ?: return false
        try {
            field.text.replace(0, field.text.length, String(chars))
            field.setSelection(field.text.length)
            return true
        } finally { chars.fill('\u0000') }
    }
}
