/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.cursor

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.util.GlassSurfaceDrawable
import com.osfans.trime.util.GradientTintDrawable
import com.osfans.trime.util.IisuIcons
import com.osfans.trime.util.IisuPalette
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui

/**
 * 副屏 Presentation 模式下键盘上方空白区的光标控制台：
 * 方向键扩选 + 选择 / 全选 / 复制 / 粘贴。
 * 单屏模式没有这块空白，不显示。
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

    override val root =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                ctx.dp(PANEL_PADDING),
                ctx.dp(PANEL_PADDING),
                ctx.dp(PANEL_PADDING),
                ctx.dp(PANEL_PADDING),
            )
            background = panelBackground()
            addView(buildRow(arrowChips))
            addView(
                buildRow(actionChips),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = ctx.dp(ROW_GAP)
                },
            )
        }

    private fun setSelectActive(active: Boolean) {
        selectChip.setActive(active)
    }

    /** Restyles after a scheme switch without rebuilding the view tree. */
    fun refreshColors() {
        root.background = panelBackground()
        (arrowChips + actionChips).forEach { it.style() }
    }

    private fun buildRow(chips: List<Chip>): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            chips.forEach { chip ->
                addView(
                    chip.view,
                    LinearLayout.LayoutParams(
                        0,
                        ctx.dp(CHIP_HEIGHT),
                        1f,
                    ).apply {
                        marginStart = ctx.dp(CHIP_GAP)
                        marginEnd = ctx.dp(CHIP_GAP)
                    },
                )
            }
        }

    private fun panelBackground(): Drawable =
        GlassSurfaceDrawable(
            fillTop = PANEL_FILL_TOP,
            fillBottom = PANEL_FILL_BOTTOM,
            borderColor = scope.colors.candidateBorderColor,
            radius = ctx.dp(PANEL_CORNER).toFloat(),
            shadowRadius = ctx.dp(PANEL_SHADOW).toFloat(),
            glossAlpha = 0x2E,
        )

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
                    scope.decorDrawable(
                        if (active) "hilited_key_back_color" else "key_back_color",
                        if (active) "hilited_key_border_color" else "key_border_color",
                        ctx.dp(theme.style.keyBorder),
                        ctx.dp(CHIP_CORNER),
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
        const val PANEL_PADDING = 7
        const val PANEL_CORNER = 18
        const val PANEL_SHADOW = 7
        const val PANEL_FILL_TOP = 0xC4FFFFFF.toInt()
        const val PANEL_FILL_BOTTOM = 0xA6EFF5FA.toInt()
        const val ROW_GAP = 6
        const val CHIP_HEIGHT = 38
        const val CHIP_GAP = 3
        const val CHIP_CORNER = 10f
        const val CHIP_ICON_SIZE = 20
        const val ICON_BOX = 32
        const val RIPPLE_COLOR = 0x334A8FD9
    }
}
