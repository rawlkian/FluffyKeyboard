// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.symbol

import android.annotation.SuppressLint
import android.content.Context
import android.widget.FrameLayout
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.setPadding
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.data.theme.model.LiquidKeyboard
import com.osfans.trime.ime.keyboard.CommonKeyboardActionListener
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.above
import splitties.views.dsl.constraintlayout.after
import splitties.views.dsl.constraintlayout.before
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.bottomToTopOf
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.endToStartOf
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.matchConstraints
import splitties.views.dsl.constraintlayout.startOfParent
import splitties.views.dsl.constraintlayout.startToEndOf
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.constraintlayout.topToBottomOf
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.view
import splitties.views.dsl.core.wrapContent
import splitties.views.dsl.recyclerview.recyclerView

@SuppressLint("ViewConstructor")
class LiquidLayout(
    context: Context,
    private val scope: ThemeScope,
    commonKeyboardActionListener: CommonKeyboardActionListener,
) : ConstraintLayout(context) {
    private val theme: Theme get() = scope.theme

    // TODO: 继承一个键盘视图嵌入到这里，而不是自定义一个视图
    // The fixed-key items, kept so their colors can be refreshed on scheme switches.
    private val fixedKeyItems = mutableListOf<LiquidItemUi>()

    private val fixedKeyBar =
        constraintLayout {
            val fixedKeys =
                theme.liquidKeyboard.fixedKeyBar.keys
            if (fixedKeys.isNotEmpty()) {
                val btns =
                    Array(fixedKeys.size) { index ->
                        val presetKeyName = fixedKeys[index]
                        val presetKey = theme.presetKeys[presetKeyName]
                        val ui = LiquidItemUi(context, scope, barStyle = true)
                        fixedKeyItems += ui
                        ui.setLabel(presetKey?.label ?: "")
                        ui.root.apply {
                            isRepeatable = presetKey?.repeatable ?: false
                            onClick = {
                                commonKeyboardActionListener.listener.onAction(
                                    theme.resolveAction(presetKeyName),
                                )
                            }
                        }
                        return@Array ui.root
                    }
                val marginX = theme.liquidKeyboard.marginX
                when (theme.liquidKeyboard.fixedKeyBar.position) {
                    LiquidKeyboard.KeyBar.Position.LEFT,
                    LiquidKeyboard.KeyBar.Position.RIGHT,
                    -> {
                        btns.forEachIndexed { i, btn ->
                            add(
                                btn,
                                lParams(wrapContent, matchConstraints) {
                                    if (i == 0) {
                                        topOfParent()
                                    } else {
                                        topMargin = dp(marginX).toInt()
                                        below(btns[i - 1])
                                    }
                                    if (i == btns.size - 1) {
                                        bottomOfParent()
                                    } else {
                                        bottomMargin = dp(marginX).toInt()
                                        above(btns[i + 1])
                                    }
                                },
                            )
                        }
                    }

                    LiquidKeyboard.KeyBar.Position.TOP,
                    LiquidKeyboard.KeyBar.Position.BOTTOM,
                    -> {
                        btns.forEachIndexed { i, btn ->
                            add(
                                btn,
                                lParams(0, dp(theme.liquidKeyboard.keyHeight)) {
                                    if (i == 0) {
                                        startOfParent()
                                    } else {
                                        leftMargin = dp(marginX).toInt()
                                        after(btns[i - 1])
                                    }
                                    if (i == btns.size - 1) {
                                        endOfParent()
                                    } else {
                                        rightMargin = dp(marginX).toInt()
                                        before(btns[i + 1])
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

    val recyclerView =
        recyclerView {
            // 主题界面不出现原生滚动条/过卷光效
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            val space = dp(theme.liquidKeyboard.marginX.toInt())
            addItemDecoration(SpacesItemDecoration(space))
            // 上下不留 padding，首行间距交给标签栏、末行间距交给 ItemDecoration
            setPadding(space, 0, space, 0)
        }

    val root = view(::FrameLayout) {
        add(recyclerView, lParams(matchParent, matchParent))
    }

    val tabsUi = LiquidTabsUi(context, scope)

    init {
        when (theme.liquidKeyboard.fixedKeyBar.position) {
            LiquidKeyboard.KeyBar.Position.TOP -> {
                add(
                    root,
                    lParams {
                        topToBottomOf(fixedKeyBar)
                        bottomOfParent()
                        startOfParent()
                        endOfParent()
                    },
                )
                add(
                    fixedKeyBar,
                    // Wrap width collapses because the inner chain is 0-width; pin to parent edges.
                    lParams(matchConstraints, wrapContent) {
                        topOfParent()
                        bottomToTopOf(root)
                        startOfParent()
                        endOfParent()
                    },
                )
            }

            LiquidKeyboard.KeyBar.Position.BOTTOM -> {
                add(
                    root,
                    lParams {
                        topOfParent()
                        bottomToTopOf(fixedKeyBar)
                        startOfParent()
                        endOfParent()
                    },
                )
                add(
                    fixedKeyBar,
                    lParams(matchConstraints, wrapContent) {
                        topToBottomOf(root)
                        bottomOfParent()
                        startOfParent()
                        endOfParent()
                    },
                )
            }

            LiquidKeyboard.KeyBar.Position.LEFT -> {
                add(
                    root,
                    lParams {
                        startToEndOf(fixedKeyBar)
                        endOfParent()
                        topOfParent()
                        bottomOfParent()
                    },
                )
                add(
                    fixedKeyBar,
                    lParams(wrapContent, matchConstraints) {
                        startOfParent()
                        endToStartOf(root)
                        topOfParent()
                        bottomOfParent()
                    },
                )
            }

            LiquidKeyboard.KeyBar.Position.RIGHT -> {
                add(
                    root,
                    lParams {
                        startOfParent()
                        endToStartOf(fixedKeyBar)
                        topOfParent()
                        bottomOfParent()
                    },
                )
                add(
                    fixedKeyBar,
                    lParams(wrapContent, matchConstraints) {
                        startToEndOf(root)
                        endOfParent()
                        topOfParent()
                        bottomOfParent()
                    },
                )
            }
        }
    }

    fun refreshColors() {
        fixedKeyItems.forEach { it.refreshColors() }
        tabsUi.refreshColors()
        recyclerView.adapter?.notifyDataSetChanged()
    }
}
