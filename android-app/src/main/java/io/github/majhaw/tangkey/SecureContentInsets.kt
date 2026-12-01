// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.graphics.Insets
import android.os.Build
import android.view.WindowInsets
import android.widget.ScrollView

/** Outer system/keyboard padding is independent of inner content padding. */
internal fun secureContentPadding(bars: Insets, cutout: Insets, ime: Insets): Insets =
    Insets.of(maxOf(bars.left, cutout.left, ime.left),
        maxOf(bars.top, cutout.top, ime.top),
        maxOf(bars.right, cutout.right, ime.right),
        maxOf(bars.bottom, cutout.bottom, ime.bottom))

/** API 29 retains platform decor fitting and adjustResize.
 * Newer targets explicitly accommodate enforced edge-to-edge.
 * Does not change secure-window, content-capture or touch controls.
 */
internal fun Activity.installSecureContent(scroll: ScrollView) {
    if (Build.VERSION.SDK_INT >= 30) {
        window.setDecorFitsSystemWindows(false)
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            val padding = secureContentPadding(
                insets.getInsets(WindowInsets.Type.systemBars()),
                insets.getInsets(WindowInsets.Type.displayCutout()),
                insets.getInsets(WindowInsets.Type.ime()))
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }
    }
    setContentView(scroll)
    if (Build.VERSION.SDK_INT >= 30) scroll.post { scroll.requestApplyInsets() }
}
