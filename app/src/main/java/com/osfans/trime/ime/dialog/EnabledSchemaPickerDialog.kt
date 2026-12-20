// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.dialog

import android.app.Dialog
import android.content.Context
import androidx.lifecycle.LifecycleCoroutineScope
import com.osfans.trime.R
import com.osfans.trime.core.RimeApi
import com.osfans.trime.util.AppUtils
import kotlinx.coroutines.launch
import splitties.systemservices.inputMethodManager

object EnabledSchemaPickerDialog {
    suspend fun build(
        rime: RimeApi,
        scope: LifecycleCoroutineScope,
        context: Context,
        onOtherIme: () -> Unit = { inputMethodManager.showInputMethodPicker() },
    ): Dialog {
        val selecteds = rime.selectedSchemata()
        val selectedSchemaId = rime.selectedSchemaId()
        val selectedIndex = selecteds.indexOfFirst { it.id == selectedSchemaId }

        return SingleChoice3dsDialog.build(
            context = context,
            title = context.getString(R.string.select_current_schema),
            items = selecteds.map { it.name },
            selectedIndex = selectedIndex,
            emptyText = context.getString(R.string.no_schema_to_select),
            primaryText = context.getString(R.string.enable_schemata),
            onPrimary = { AppUtils.launchMainToSchemaList(context) },
            secondaryText = context.getString(R.string.other_ime),
            onSecondary = onOtherIme,
            onPick = { dialog, which ->
                scope.launch {
                    rime.selectSchema(selecteds[which].id)
                    dialog.dismiss()
                }
            },
        )
    }
}
