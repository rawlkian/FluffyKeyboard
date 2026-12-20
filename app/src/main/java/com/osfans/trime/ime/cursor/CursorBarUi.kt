/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.cursor

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.util.GradientTintDrawable
import com.osfans.trime.util.IisuIcons
import com.osfans.trime.util.IisuPalette
import com.osfans.trime.util.SoftKeyDrawable
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui

/**
 * 副屏 Presentation 模式贴在下屏顶部的全宽编辑栏：
 * 8 个按钮（方向键扩选 + 选择 / 全选 / 复制 / 粘贴）单排铺开，无外层卡片。
 * 单屏模式没有副屏，不显示。
 */
class CursorBarUi(
    override val ctx: Context,
    private val scope: ThemeScope,
    private val onArrow: (keyCode: Int, extendSelection: Boolean) -> Unit,
    private val onSelectAll: () -> Unit,
    private val onCopy: () -> Unit,
    private val onPaste: () -> Unit,
) : Ui {
    private val theme: Theme get() = scope.theme

    private val colored: Boolean
        get() = ColorManager.isColorfulIcons

    private val labelColor: Int get() = scope.colors.keyTextColor

    private val arrowChips =
        listOf(
            chip(icon = "cmd_arrow_left_bold", family = IisuPalette.Family.BLUE) {
                onArrow(KeyEvent.KEYCODE_DPAD_LEFT, selectChip.active)
            },
            chip(icon = "cmd_arrow_up_bold", family = IisuPalette.Family.BLUE) {
                onArrow(KeyEvent.KEYCODE_DPAD_UP, selectChip.active)
            },
            chip(icon = "cmd_arrow_down_bold", family = IisuPalette.Family.BLUE) {
                onArrow(KeyEvent.KEYCODE_DPAD_DOWN, selectChip.active)
            },
            chip(icon = "cmd_arrow_right_bold", family = IisuPalette.Family.BLUE) {
                onArrow(KeyEvent.KEYCODE_DPAD_RIGHT, selectChip.active)
            },
        )

    private val selectChip: Chip =
        chip(label = "选择", family = IisuPalette.Family.PURPLE) {
            setSelectActive(!selectChip.active)
        }

    private val actionChips =
        listOf(
            selectChip,
            chip(label = "全选", family = IisuPalette.Family.BLUE) { onSelectAll() },
            chip(label = "复制", family = IisuPalette.Family.GOLD) { onCopy() },
            chip(label = "粘贴", family = IisuPalette.Family.TEAL) { onPaste() },
        )

    private val allChips: List<Chip>
        get() = arrowChips + actionChips

    override val root =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                ctx.dp(BAR_PADDING_H),
                ctx.dp(BAR_PADDING_V),
                ctx.dp(BAR_PADDING_H),
                ctx.dp(BAR_PADDING_V),
            )
            background = barBackground()
            allChips.forEachIndexed { index, chip ->
                addView(
                    chip.view,
                    LinearLayout.LayoutParams(
                        0,
                        ctx.dp(CHIP_HEIGHT),
                        1f,
                    ).apply {
                        if (index > 0) marginStart = ctx.dp(CHIP_GAP)
                    },
                )
            }
        }

    private fun setSelectActive(active: Boolean) {
        selectChip.setActive(active)
    }

    /** Restyles after a scheme switch without rebuilding the view tree. */
    fun refreshColors() {
        root.background = barBackground()
        allChips.forEach { it.style() }
    }

    /** 全宽半透明条 + 底部一根发丝分隔线，让编辑栏从壁纸上轻轻浮起。 */
    private fun barBackground(): Drawable {
        val fill = ColorDrawable(ColorUtils.setAlphaComponent(scope.colors.candidateBackground, BAR_FILL_ALPHA))
        val line = ColorDrawable(scope.colors.candidateBorderColor)
        return LayerDrawable(arrayOf(line, fill)).apply {
            setLayerInset(1, 0, 0, 0, maxOf(1, ctx.dp(HAIRLINE)))
        }
    }

    private fun chip(
        icon: String? = null,
        label: String? = null,
        family: IisuPalette.Family?,
        onClick: () -> Unit,
    ) = Chip(icon, label, family, onClick)

    private inner class Chip(
        private val iconCmd: String?,
        private val label: String?,
        private val family: IisuPalette.Family?,
        private val onClick: () -> Unit,
    ) {
        var active = false
            private set

        private val iconView =
            ImageView(ctx).apply {
                visibility = View.GONE
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            }

        private val labelView =
            TextView(ctx).apply {
                visibility = View.GONE
                typeface = theme.fonts.key
                includeFontPadding = false
                gravity = Gravity.CENTER
                textSize = theme.style.keyLongTextSize
            }

        val view =
            FrameLayout(ctx).apply {
                addView(
                    iconView,
                    FrameLayout.LayoutParams(ctx.dp(ICON_BOX), ctx.dp(ICON_BOX), Gravity.CENTER),
                )
                addView(
                    labelView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER,
                    ),
                )
                setOnClickListener { onClick() }
            }

        init {
            label?.let {
                labelView.text = it
                labelView.visibility = View.VISIBLE
            }
            style()
        }

        fun setActive(value: Boolean) {
            if (active == value) return
            active = value
            style()
        }

        fun style() {
            view.background =
                RippleDrawable(
                    ColorStateList.valueOf(RIPPLE_COLOR),
                    SoftKeyDrawable(
                        fillColor = if (active) scope.colors.hilitedKeyBackColor else scope.colors.keyBackColor,
                        borderColor = if (active) scope.colors.hilitedKeyBorderColor else scope.colors.keyBorderColor,
                        cornerRadius = ctx.dp(CHIP_CORNER),
                        shadowRadius = ctx.dp(CHIP_SHADOW),
                        borderWidth = ctx.dp(theme.style.keyBorder.coerceAtLeast(1).toFloat()).toFloat(),
                    ),
                    null,
                )
            val tintColor =
                when {
                    active -> scope.colors.hilitedKeyTextColor
                    colored && family != null -> family.color
                    else -> labelColor
                }
            labelView.setTextColor(tintColor)
            iconCmd ?: return
            val glyphName = if (colored) IisuIcons.glyphName(iconCmd) else iconCmd
            val icon = IconicsDrawable(ctx, glyphName).apply { sizeDp = CHIP_ICON_SIZE }
            iconView.setImageDrawable(
                if (colored && family != null) {
                    GradientTintDrawable(icon, family.gradientFrom, family.gradientTo)
                } else {
                    icon.apply {
                        colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
                    }
                },
            )
            iconView.visibility = View.VISIBLE
        }
    }

    private companion object {
        const val BAR_PADDING_H = 8
        const val BAR_PADDING_V = 6
        const val HAIRLINE = 1
        const val CHIP_HEIGHT = 38
        const val CHIP_GAP = 4
        const val CHIP_CORNER = 10f
        const val CHIP_SHADOW = 1.5f
        const val BAR_FILL_ALPHA = 0xE6
        const val CHIP_ICON_SIZE = 20
        const val ICON_BOX = 32
        const val RIPPLE_COLOR = 0x334A8FD9
    }
}
