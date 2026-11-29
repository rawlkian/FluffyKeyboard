/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

/**
 * 彩色方案下把实心图标替换成同款轮廓字形，让渐变描边透出键帽底色。
 * KeyView（画布绘制）与 LiquidItemUi（ImageView 绘制）共用同一张表。
 */
object IisuIcons {
    private val outlineGlyphs = mapOf(
        "cmd_emoticon_happy" to "cmd_emoticon_happy_outline",
        "cmd_arrow_up_bold" to "cmd_arrow_up_bold_outline",
        "cmd_arrow_left_bold" to "cmd_arrow_left_bold_outline",
        "cmd_arrow_right_bold" to "cmd_arrow_right_bold_outline",
        "cmd_arrow_down_bold" to "cmd_arrow_down_bold_outline",
    )

    fun glyphName(cmdName: String): String = outlineGlyphs[cmdName] ?: cmdName
}
