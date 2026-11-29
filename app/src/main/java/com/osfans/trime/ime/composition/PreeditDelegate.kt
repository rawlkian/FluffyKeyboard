/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.composition

import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewOutlineProvider
import com.osfans.trime.core.CompositionProto
import com.osfans.trime.daemon.RimeSession
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.broadcast.InputBroadcastReceiver
import com.osfans.trime.ime.core.TouchEventReceiverWindow
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.util.GlassSurfaceDrawable
import org.kodein.di.DI
import org.kodein.di.DIAware
import org.kodein.di.instance
import splitties.dimensions.dp
import splitties.views.horizontalPadding
import splitties.views.verticalPadding

class PreeditDelegate(override val di: DI) :
    DIAware,
    InputBroadcastReceiver {

    private val context: ContextThemeWrapper by instance()
    private val scope: ThemeScope by instance()
    private val rime: RimeSession by instance()
    private val service: TrimeInputMethodService by instance()

    private val theme: Theme
        get() = scope.theme

    /**
     * 键盘与输入框同屏时不显示气泡：编辑器已内联显示编码，
     * 气泡会额外吃掉窗口高度，把应用可视区挤到几乎没有。
     */
    private val showBubble: Boolean
        get() = service.isKeyboardOnSecondaryDisplay

    /** Applies the text-background styling; re-applied on scheme refreshes. */
    private fun setupPreeditBackground(view: View) {
        val radius = view.dp(maxOf(theme.preedit.topStartRadius, theme.preedit.topEndRadius))
        val fill = scope.colors.textBackColor
        val bubble = GlassSurfaceDrawable(
            fillTop = fill,
            fillBottom = fill,
            borderColor = scope.colors.candidateBorderColor,
            radius = radius,
            shadowRadius = view.dp(6f),
            glossAlpha = 0,
        )
        view.background = bubble
        view.outlineProvider = ViewOutlineProvider.BACKGROUND
        view.clipToOutline = false
    }

    val ui =
        PreeditUi(
            context,
            scope,
            setupPreeditView = {
                setupPreeditBackground(this)
                horizontalPadding = dp(theme.preedit.horizontalPadding + 8)
                verticalPadding = dp(7)
                gravity = android.view.Gravity.CENTER
            },
            onMoveCursor = { pos -> rime.launchOnReady { it.moveCursorPos(pos) } },
        ).apply {
            root.alpha = theme.preedit.alpha
            // INVISIBLE 仍占位；初始必须 GONE，否则空闲时窗口多出一条预编辑高度
            root.visibility = View.GONE
        }

    /** 单屏模式没有气泡，编码以浮在候选栏上方左侧的小标签呈现。 */
    val tagUi = PreeditTagUi(context, scope)

    private var lastComposition: CompositionProto? = null

    /** Restyles the text and its background after a scheme switch. */
    fun refreshColors() {
        ui.refreshColors()
        setupPreeditBackground(ui.preedit)
        tagUi.refreshColors()
    }

    private val touchEventReceiverWindow = TouchEventReceiverWindow(ui.root)

    /** 单屏/副屏切换后按当前模式重新决定气泡或小标签是否显示。 */
    fun refreshVisibility() {
        ui.root.visibility = if (ui.visible && showBubble) View.VISIBLE else View.GONE
        tagUi.update(if (showBubble) null else lastComposition?.preedit)
    }

    override fun onCompositionUpdate(data: CompositionProto) {
        lastComposition = data
        ui.update(data)
        refreshVisibility()
        if (data.length > 0 && showBubble) {
            touchEventReceiverWindow.show()
        } else {
            touchEventReceiverWindow.dismiss()
        }
    }
}
