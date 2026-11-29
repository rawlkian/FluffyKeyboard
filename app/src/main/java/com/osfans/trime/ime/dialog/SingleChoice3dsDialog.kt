// SPDX-FileCopyrightText: 2015 - 2025 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.dialog

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.osfans.trime.R
import splitties.dimensions.dp

/** 3DS 风格单选弹窗：白面板、蓝色选中胶囊、浅蓝按压反馈。 */
object SingleChoice3dsDialog {
    fun build(
        context: Context,
        title: CharSequence,
        items: List<CharSequence>,
        selectedIndex: Int,
        emptyText: CharSequence,
        primaryText: CharSequence,
        onPrimary: () -> Unit,
        secondaryText: CharSequence? = null,
        onSecondary: () -> Unit = {},
        onPick: (Dialog, Int) -> Unit,
    ): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_3ds_schema_picker, null)
        view.findViewById<TextView>(R.id.schema_picker_title).text = title
        val list = view.findViewById<LinearLayout>(R.id.schema_option_list)

        val dialog = Dialog(context, R.style.Theme_Trime_Dialog3DS)
        dialog.setContentView(view)

        if (items.isEmpty()) {
            list.addView(
                TextView(context).apply {
                    text = emptyText
                    setTextColor(ContextCompat.getColor(context, R.color.fk_text_secondary))
                    textSize = 15f
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        } else {
            items.forEachIndexed { index, name ->
                val selected = index == selectedIndex
                val row = TextView(context).apply {
                    text = name
                    textSize = 15f
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(context.dp(14), 0, context.dp(14), 0)
                    isSelected = selected
                    setBackgroundResource(R.drawable.schema_option_3ds_bg)
                    setTextColor(
                        ContextCompat.getColor(
                            context,
                            if (selected) android.R.color.white else R.color.fk_text,
                        ),
                    )
                    setOnClickListener { onPick(dialog, index) }
                }
                list.addView(
                    row,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        context.dp(44),
                    ).apply { bottomMargin = context.dp(4) },
                )
            }
        }

        view.findViewById<TextView>(R.id.schema_picker_enable).apply {
            text = primaryText
            setOnClickListener {
                dialog.dismiss()
                onPrimary()
            }
        }
        view.findViewById<TextView>(R.id.schema_picker_other_ime).apply {
            if (secondaryText.isNullOrEmpty()) {
                visibility = View.GONE
            } else {
                text = secondaryText
                setOnClickListener {
                    dialog.dismiss()
                    onSecondary()
                }
            }
        }

        return dialog
    }
}
