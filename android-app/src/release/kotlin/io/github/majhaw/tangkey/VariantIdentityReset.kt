// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.compose.runtime.Composable
import io.github.majhaw.tangkey.security.IdentityPanelActions
import io.github.majhaw.tangkey.security.IdentityState

@Composable
internal fun VariantIdentityReset(ready: IdentityState.Ready?, enabled: Boolean,
                                  actions: IdentityPanelActions, dispatch: (() -> IdentityState) -> Unit) = Unit
