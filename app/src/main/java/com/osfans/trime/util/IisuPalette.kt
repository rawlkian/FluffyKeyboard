/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import android.content.Context
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes

/**
 * iiSU 彩色版调色板：参考图（白色玻璃胶囊 + 彩色描边图标）的紫/蓝/金/青四色。
 * 只在配色方案声明 `colorful_icons: 1` 时启用，黑白版仍用原方案色。
 * 每个色族带一组对角渐变，用于给描边图标刷"彩色线条"效果。
 */
object IisuPalette {
    enum class Family(
        @ColorInt val color: Int,
        @ColorInt val gradientFrom: Int,
        @ColorInt val gradientTo: Int,
    ) {
        PURPLE(0xFF7C5CFC.toInt(), 0xFFA97FFF.toInt(), 0xFF5B5BEE.toInt()),
        BLUE(0xFF2F80ED.toInt(), 0xFF63B8FF.toInt(), 0xFF2A5FD4.toInt()),
        GOLD(0xFFE7A41A.toInt(), 0xFFFFD964.toInt(), 0xFFEF8A00.toInt()),
        TEAL(0xFF16A98C.toInt(), 0xFF52E0C7.toInt(), 0xFF0C8FA8.toInt()),
    }

    @ColorInt
    val purple = Family.PURPLE.color

    /**
     * 按名字关键字选色族，同时服务图标字体（cmd_xxx）与矢量资源（ic_baseline_xxx）。
     * 返回 null 表示保持方案原色（空格、回车、隐藏键等）。
     */
    fun familyForKeyword(name: String): Family? {
        val key = name.lowercase()
        return when {
            key.contains("space") || key.contains("return") ||
                key.contains("keyboard_off") || key.contains("keyboard_hide") -> null

            key.contains("emoticon") || key.contains("book") || key.contains("edit") -> Family.GOLD
            key.contains("clipboard") -> Family.GOLD

            key.contains("code") || key.contains("brace") ||
                key.contains("color_lens") || key.contains("palette") ||
                key.contains("folder") || key.contains("more_horiz") ||
                key.contains("more_vert") || key.contains("view_dashboard") ||
                key.contains("arrow_up") || key.contains("dots") -> Family.PURPLE

            key.contains("globe") || key.contains("web") ||
                key.contains("language") || key.contains("tune") ||
                key.contains("keyboard") || key.contains("numeric") ||
                key.contains("alphabetical") -> Family.TEAL

            key.contains("refresh") || key.contains("view_list") ||
                key.contains("drop_down") || key.contains("chevron_down") ||
                key.contains("expand_more") -> Family.BLUE

            else -> null
        }
    }

    /** Resolves the palette color family for a drawable resource, if any. */
    fun familyForResource(context: Context, @DrawableRes resId: Int): Family? = runCatching {
        familyForKeyword(context.resources.getResourceEntryName(resId))
    }.getOrNull()

    /**
     * 液体键盘底部工具栏专用：空格/回车/退格/收起在主键盘保持中性色，
     * 工具栏里统一上色，避免整排一半灰一半彩。
     */
    fun familyForToolbarKey(name: String): Family? {
        val key = name.lowercase()
        return when {
            key.contains("keyboard_off") || key.contains("keyboard_hide") -> Family.BLUE
            // backspace 也含 "space"，必须先判断
            key.contains("backspace") -> Family.PURPLE
            key.contains("space") -> Family.TEAL
            key.contains("return") -> Family.BLUE
            else -> familyForKeyword(key)
        }
    }
}
