// SPDX-FileCopyrightText: 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ui.main.settings

import android.app.Dialog
import android.content.Context
import android.widget.Toast
import androidx.lifecycle.LifecycleCoroutineScope
import com.osfans.trime.R
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.ime.dialog.SingleChoice3dsDialog
import com.osfans.trime.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object ThemePickerDialog {
    suspend fun build(
        scope: LifecycleCoroutineScope,
        context: Context,
        afterConfirm: (suspend () -> Unit)? = null,
    ): Dialog {
        val allThemes =
            withContext(Dispatchers.IO) {
                ThemeManager.getSelectableThemes()
            }
        val selectedTheme by ThemeManager.prefs.selectedTheme
        val selectedIndex = allThemes.indexOfFirst { it.configId == selectedTheme }
        return SingleChoice3dsDialog.build(
            context = context,
            title = context.getString(R.string.selected_theme),
            items = allThemes.map { it.name },
            selectedIndex = selectedIndex,
            emptyText = context.getString(R.string.no_theme_to_select),
            primaryText = context.getString(android.R.string.cancel),
            onPrimary = {},
            secondaryText = null,
            onPick = { dialog, which ->
                scope.launch {
                    afterConfirm?.invoke()
                    val newItem = allThemes[which]
                    UserDataManager.sync()
                    val resolvedThemeId = ThemeManager.selectTheme(newItem.configId)
                    dialog.dismiss()
                    if (resolvedThemeId != newItem.configId) {
                        // Chosen theme unavailable: report the one actually in effect.
                        val fallbackName =
                            allThemes.firstOrNull { it.configId == resolvedThemeId }?.name
                                ?: resolvedThemeId
                        context.toast(
                            context.getString(
                                R.string.theme_unavailable_fallback,
                                newItem.name,
                                fallbackName,
                            ),
                            Toast.LENGTH_LONG,
                        )
                    }
                }
            },
        )
    }
}
