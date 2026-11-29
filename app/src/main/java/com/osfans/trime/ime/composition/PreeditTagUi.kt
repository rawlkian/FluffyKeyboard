/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.composition

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.textView
import splitties.views.setPaddingDp

/** 单屏模式浮在候选栏上方左侧的编码小标签。 */
class PreeditTagUi(
    override val ctx: Context,
    private val scope: ThemeScope,
) : Ui {
    private val theme: Theme get() = scope.theme

    override val root =
        textView {
            textSize = 12f
            typeface = theme.fonts.candidate
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(scope.colors.candidateTextColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(200)
            setPaddingDp(0, 2, 0, 2)
            visibility = View.GONE
        }

    /** Rime 在编码串里用 U+2038 标记光标位置，小标签只显示编码本身。 */
    fun update(text: String?) {
        val plain = text?.replace("\u2038", "")
        val show = !plain.isNullOrEmpty()
        root.text = if (show) plain else ""
        root.visibility = if (show) View.VISIBLE else View.GONE
    }

    fun refreshColors() {
        root.setTextColor(scope.colors.candidateTextColor)
    }
}
