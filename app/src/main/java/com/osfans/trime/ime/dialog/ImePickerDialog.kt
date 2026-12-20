/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.dialog

import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.view.inputmethod.InputMethodManager
import com.osfans.trime.R
import com.osfans.trime.ime.core.TrimeInputMethodService

/**
 * 副屏键盘模式下替代系统输入法选择弹框的自绘版本：
 * 系统弹框会弹到主屏（焦点屏），这里直接挂到副屏 Presentation 上。
 */
object ImePickerDialog {
    fun build(
        context: Context,
        onPick: (String) -> Unit,
    ): Dialog {
        val imm = context.getSystemService(InputMethodManager::class.java)
        val imes = imm.enabledInputMethodList
        val ownComponent = ComponentName(context, TrimeInputMethodService::class.java)
        val selectedIndex = imes.indexOfFirst { it.component == ownComponent }
        return SingleChoice3dsDialog.build(
            context = context,
            title = context.getString(R.string.select_input_method),
            items = imes.map { it.loadLabel(context.packageManager).toString() },
            selectedIndex = selectedIndex,
            emptyText = context.getString(R.string.no_input_method_to_select),
            primaryText = context.getString(R.string.cancel),
            onPrimary = {},
            onPick = { dialog, which ->
                dialog.dismiss()
                imes.getOrNull(which)?.let { onPick(it.id) }
            },
        )
    }
}
