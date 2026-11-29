/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.symbol

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.view.View
import android.widget.ImageView
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.core.AutoScaleTextView
import com.osfans.trime.ime.keyboard.GestureFrame
import com.osfans.trime.ime.keyboard.isIconFont
import com.osfans.trime.ime.keyboard.toIconName
import com.osfans.trime.util.GradientTintDrawable
import com.osfans.trime.util.IisuIcons
import com.osfans.trime.util.IisuPalette
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.centerInParent
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.view
import splitties.views.dsl.core.wrapContent
import splitties.views.setPaddingDp

class LiquidItemUi(
    override val ctx: Context,
    private val scope: ThemeScope,
    /** 底部工具栏借用主键盘的键帽样式，图标同样跟随彩色方案。 */
    private val barStyle: Boolean = false,
) : Ui {
    private val theme: Theme get() = scope.theme

    private val colored: Boolean
        get() = barStyle && ColorManager.isColorfulIcons

    private val labelColor: Int
        get() = scope.colors.keyTextColor.toInt()

    private val iconSizeDp: Int
        get() = if (barStyle) BAR_ICON_SIZE else theme.style.keyTextSize.toInt()

    private val cornerRadiusDp: Float
        get() = if (barStyle) BAR_CORNER else theme.style.roundCorner

    val mainText = view(::AutoScaleTextView) {
        isClickable = false
        isFocusable = false
        background = null
        textSize = theme.style.keyTextSize
        typeface = theme.fonts.key
        setPaddingDp(4, 2, 4, 2)
        setTextColor(labelColor)
    }

    val mainIcon = view(::ImageView) {
        isClickable = false
        isFocusable = false
        visibility = View.GONE
        setPaddingDp(6, 6, 6, 6)
    }

    private fun buildBackground() = scope.decorDrawable(
        "key_back_color",
        "key_border_color",
        ctx.dp(theme.style.keyBorder),
        ctx.dp(cornerRadiusDp),
    )

    private val content = constraintLayout {
        background = buildBackground()
        add(
            mainText,
            lParams(wrapContent, wrapContent) {
                centerInParent()
            },
        )
        add(
            mainIcon,
            lParams(wrapContent, wrapContent) {
                centerInParent()
            },
        )
    }

    override val root = view(::GestureFrame) {
        add(content, lParams(matchParent, matchParent))
    }

    /** 液体键盘的图标键（ic@ 开头）用 Iconics 绘制，其余走文本。 */
    fun setLabel(text: String) {
        if (text.isIconFont) {
            showIcon(text)
        } else {
            mainText.text = text
            mainText.visibility = View.VISIBLE
            mainIcon.visibility = View.GONE
        }
    }

    private var lastIconLabel: String? = null

    private fun showIcon(label: String) {
        lastIconLabel = label
        val cmdName = label.toIconName()
        // 彩色方案与主键盘芯片一致：轮廓字形 + 命中色族时刷对角渐变
        val glyphName = if (colored) IisuIcons.glyphName(cmdName) else cmdName
        val icon =
            IconicsDrawable(ctx, glyphName).apply {
                sizeDp = iconSizeDp
            }
        val family = if (colored) IisuPalette.familyForToolbarKey(cmdName) else null
        mainIcon.setImageDrawable(
            if (family != null) {
                GradientTintDrawable(icon, family.gradientFrom, family.gradientTo)
            } else {
                icon.apply {
                    colorFilter = PorterDuffColorFilter(labelColor, PorterDuff.Mode.SRC_IN)
                }
            },
        )
        mainIcon.visibility = View.VISIBLE
        mainText.visibility = View.GONE
    }

    /** Restyles the item after a scheme switch. */
    fun refreshColors() {
        mainText.setTextColor(labelColor)
        lastIconLabel?.let { showIcon(it) }
        content.background = buildBackground()
    }

    private companion object {
        const val BAR_ICON_SIZE = 20
        const val BAR_CORNER = 10f
    }
}
