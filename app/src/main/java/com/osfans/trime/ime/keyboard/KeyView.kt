/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.KeyEvent
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.ime.core.TrimeInputMethodService
import com.osfans.trime.ime.popup.PopupAction
import com.osfans.trime.ime.popup.PopupDelegate
import com.osfans.trime.util.GradientTintDrawable
import com.osfans.trime.util.IisuIcons
import com.osfans.trime.util.IisuPalette
import com.osfans.trime.util.sp
import splitties.dimensions.dp
import timber.log.Timber

@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
class KeyView(
    context: Context,
    private val theme: Theme,
    private val key: Key,
    private val keyboard: Keyboard,
    private val keyboardView: KeyboardView,
    private val keyboardActionListener: KeyboardActionListener,
) : GestureFrame(context) {

    private val service: TrimeInputMethodService
        get() = keyboardView.service

    private val popup: PopupDelegate
        get() = keyboardView.popup

    private val deletedTextBuffer = ArrayDeque<String>()

    private var keyPressed = false
    override fun isPressed(): Boolean = keyPressed

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val symbolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private var cachedIcon: IconicsDrawable? = null
    private var cachedIconName: String? = null

    private val cachedLocation = intArrayOf(0, 0)
    private val cachedBounds = Rect()
    private var boundsValid = false

    val bounds: Rect
        get() = cachedBounds.also {
            if (!boundsValid) updateBounds()
        }

    fun updateBounds() {
        val (x, y) = cachedLocation.also { getLocationInWindow(it) }
        cachedBounds.set(x + key.extraWidthLeft, y, x + width - key.extraWidthRight, y + height)
        boundsValid = true
    }

    init {
        setWillNotDraw(false)
        isRepeatable = key.click?.isRepeatable ?: false
        isSlideCursor = key.click?.isSlideCursor ?: false
        isSlideDelete = key.click?.isSlideDelete ?: false
        hasLongPress = key.hasAction(KeyBehavior.LONG_CLICK)
        hasDouble = key.hasAction(KeyBehavior.DOUBLE_CLICK)
        hasLazyDouble = key.hasAction(KeyBehavior.LAZY_DOUBLE_CLICK)
        hasPopup = key.popup.isNotEmpty()

        onPress = {
            if (keyboard.firstPressedKeyIndex == -1) keyboard.firstPressedKeyIndex = id
            setPressedState(true)
            key.getCode(KeyBehavior.CLICK).let { keyboardActionListener.onPress(it) }
            showPopupPreview()
        }

        onRelease = { behavior, isFromLongPress ->
            Timber.d("KeyView release: label=${key.getLabel()}, behavior=$behavior, fromLongPress=$isFromLongPress")
            if (isFromLongPress) {
                if (hasPopup) {
                    val triggerAction = PopupAction.TriggerAction(id)
                    popup.listener.onPopupAction(triggerAction)
                    triggerAction.outAction?.let { action ->
                        keyboardActionListener.onAction(theme.resolveAction(action))
                        dismissPopupPreview()
                    }
                    setPressedState(false)
                } else if (isRepeatable) {
                    key.getAction(KeyBehavior.CLICK)?.let { processKeyAction(it, KeyBehavior.CLICK) }
                } else if (hasLongPress) {
                    key.getAction(KeyBehavior.LONG_CLICK)?.let { processKeyAction(it, KeyBehavior.LONG_CLICK) }
                    setPressedState(false)
                    dismissPopupPreview()
                }
            } else {
                when (behavior) {
                    KeyBehavior.CLICK -> {
                        val pressedIdx = keyboard.firstPressedKeyIndex
                        val actionBehavior = if (pressedIdx != -1 && pressedIdx != id) KeyBehavior.COMBO else behavior
                        key.getAction(actionBehavior)?.let { processKeyAction(it, actionBehavior) }
                    }

                    KeyBehavior.DOUBLE_CLICK, KeyBehavior.LAZY_DOUBLE_CLICK,
                    KeyBehavior.SWIPE_UP, KeyBehavior.SWIPE_DOWN, KeyBehavior.SWIPE_LEFT, KeyBehavior.SWIPE_RIGHT,
                    ->
                        key.getAction(behavior)?.let { processKeyAction(it, behavior) }

                    else -> {}
                }

                setPressedState(false)
                dismissPopupPreview()
            }
            if (keyboard.firstPressedKeyIndex == id) keyboard.firstPressedKeyIndex = -1
        }

        onSwipe = { direction ->
            setPressedState(true)
            showPopupPreview(direction)
        }

        onSlide = { delta, _, _ ->
            if (isSlideCursor) {
                when {
                    delta > 0 -> keyboardActionListener.onAction(theme.resolveAction("Right"))
                    delta < 0 -> keyboardActionListener.onAction(theme.resolveAction("Left"))
                }
            } else if (isSlideDelete) {
                val ic = service.currentInputConnection
                when {
                    delta < 0 -> {
                        val beforeText = ic.getTextBeforeCursor(1, 0) ?: ""
                        if (beforeText.isNotEmpty()) {
                            deletedTextBuffer.addFirst(beforeText.toString())
                            ic.deleteSurroundingText(1, 0)
                        }
                    }

                    delta > 0 -> {
                        if (deletedTextBuffer.isNotEmpty()) {
                            ic.commitText(deletedTextBuffer.removeFirst(), 1)
                        }
                    }
                }
            }
        }

        onLongClick = {
            if (key.popup.isNotEmpty()) {
                dismissPopupPreview()
                showPopupKeyboard()
            } else if (hasLongPress) {
                // 长按只弹出符号气泡，松开手指时再上屏
                showLongPressPreview()
            }
        }

        onMove = { x, y, isLongPress ->
            if (isLongPress && hasPopup) {
                popup.listener.onPopupAction(PopupAction.ChangeFocusAction(id, x, y))
            }
        }

        onCancel = {
            deletedTextBuffer.clear()
            setPressedState(false)
            dismissPopupPreview()
        }
    }

    fun setPressedState(pressed: Boolean) {
        if (keyPressed != pressed) {
            keyPressed = pressed
            if (pressed) {
                key.onPressed()
            } else {
                key.onReleased()
            }
            invalidate()
        }
    }

    private fun processKeyAction(action: KeyAction, behavior: KeyBehavior) {
        Timber.d("processKeyAction: label=${key.getLabel()}, code=${action.code}, type=$behavior")

        if (action.isModifierKey) {
            keyboard.clickModifierKey(
                action.isShiftLock xor (behavior == KeyBehavior.LONG_CLICK),
                action.modifierKeyOnMask,
            )
            keyboardView.invalidateAllKeys()
            return
        }

        keyboardActionListener.onAction(action)

        val hookArrow = if (keyboardView.hookShiftArrow) {
            when (action.code) {
                in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT -> true
                KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END -> true
                else -> false
            }
        } else {
            false
        }

        if (!hookArrow) {
            if (keyboard.refreshModifier()) {
                keyboardView.invalidateAllKeys()
            }
        }
    }

    private fun showPopupKeyboard() {
        val popupKeys = key.popup
        if (popupKeys.isEmpty()) return

        popup.listener.onPopupAction(
            PopupAction.ShowKeyboardAction(id, popupKeys, bounds),
        )
    }

    private fun showPopupPreview(behavior: KeyBehavior = KeyBehavior.CLICK) {
        if (!keyboardView.popupOnKeyPress) return
        showPreview(key.getPreviewText(behavior))
    }

    private fun showLongPressPreview() {
        showPreview(key.getPreviewText(KeyBehavior.LONG_CLICK))
    }

    private fun showPreview(previewText: String) {
        previewText.takeIf { it.isNotEmpty() }?.let {
            val context = if (it.isIconFont) {
                it
            } else {
                String(Character.toChars(it.codePointAt(0)))
            }
            popup.listener.onPopupAction(PopupAction.PreviewAction(id, context, bounds))
        }
    }

    private fun dismissPopupPreview() {
        popup.listener.onPopupAction(
            PopupAction.DismissAction(id),
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val totalWidth = key.width + key.extraWidthLeft + key.extraWidthRight
        val desiredWidth = totalWidth + paddingLeft + paddingRight
        val desiredHeight = key.height + paddingTop + paddingBottom

        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        boundsValid = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        drawBackground(canvas, key)

        val label = key.getLabel().let {
            if (it == "enter_labels") keyboardView.labelEnter else it
        }

        if (isLanguageSwitchKey() && drawLanguageBadge(canvas)) {
            // 徽标已画，跳过普通图标
        } else if (label.isNotEmpty()) {
            drawLabel(canvas, label)
        }
        val symbol = key.symbolLabel
        if (symbol.isNotEmpty()) {
            drawSymbol(canvas, symbol)
        }

        val hint = key.hint
        if (hint.isNotEmpty()) {
            drawSymbol(canvas, hint, isTop = false)
        }
    }

    private fun drawBackground(canvas: Canvas, k: Key) {
        val bg = k.getBackgroundDrawable() ?: return

        val use3ds =
            theme.style.keyCapStyle.equals("3ds", ignoreCase = true) &&
                bg is GradientDrawable &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
        val useSoft =
            theme.style.keyCapStyle.equals("soft", ignoreCase = true) &&
                bg is GradientDrawable
        val fill = if (use3ds || useSoft) (bg as GradientDrawable).color?.defaultColor else null
        if (use3ds && fill != null) {
            draw3dsKey(canvas, k, fill)
            return
        }
        if (useSoft && fill != null) {
            drawSoftKey(canvas, k, fill)
            return
        }

        if (bg is GradientDrawable) {
            k.roundCorner.takeIf { it > 0f }?.let { bg.cornerRadius = dp(it) }
            k.keyBorder.takeIf { it > 0 }?.let { bg.setStroke(dp(it), k.getBorderColor()) }
        }

        bg.setBounds(
            paddingLeft,
            paddingTop,
            width - paddingRight,
            height - paddingBottom,
        )
        bg.draw(canvas)
    }

    private val capFacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capWallPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val capGlossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val capRect = RectF()

    private fun mixColor(color: Int, other: Int, ratio: Float): Int {
        val r = (Color.red(color) + (Color.red(other) - Color.red(color)) * ratio).toInt()
        val g = (Color.green(color) + (Color.green(other) - Color.green(color)) * ratio).toInt()
        val b = (Color.blue(color) + (Color.blue(other) - Color.blue(color)) * ratio).toInt()
        return Color.argb(Color.alpha(color), r, g, b)
    }

    /** 简约键帽：微渐变键面 + 1dp 细边框 + 四周淡淡的柔和阴影，按下时阴影收起、键面轻微下沉。 */
    private fun draw3dsKey(canvas: Canvas, k: Key, fill: Int) {
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        val right = (width - paddingRight).toFloat()
        val bottom = (height - paddingBottom).toFloat()
        val radius = dp(k.roundCorner.coerceAtLeast(0f)).toFloat()
        val pressed = k.isPressed

        // 阴影收在按键内边距（键间距）里，避免被相邻键或视图边界裁掉
        val drop = dp(0.7f)
        val shadowSpread = (minOf(paddingLeft, paddingTop, paddingRight, paddingBottom).toFloat() - drop).coerceAtLeast(0f)
        if (!pressed && shadowSpread > 0f) {
            val layers = floatArrayOf(0.34f, 0.67f, 1f)
            val alphas = intArrayOf(0x1C, 0x13, 0x0A)
            for (i in layers.indices) {
                val grow = shadowSpread * layers[i]
                capWallPaint.color = Color.argb(alphas[i], 0x3A, 0x5B, 0x78)
                capRect.set(
                    left - grow,
                    top - grow + drop * layers[i],
                    right + grow,
                    bottom + grow + drop * layers[i],
                )
                canvas.drawRoundRect(capRect, radius + grow, radius + grow, capWallPaint)
            }
        }

        // 键面：上浅下略深的细微渐变
        val sink = if (pressed) dp(0.8f) else 0f
        capFacePaint.shader = LinearGradient(
            0f,
            top + sink,
            0f,
            bottom + sink,
            mixColor(fill, Color.WHITE, if (pressed) 0.10f else 0.24f),
            mixColor(fill, Color.BLACK, if (pressed) 0.10f else 0.03f),
            Shader.TileMode.CLAMP,
        )
        capRect.set(left, top + sink, right, bottom + sink)
        canvas.drawRoundRect(capRect, radius, radius, capFacePaint)
        capFacePaint.shader = null

        // 细边框
        capStrokePaint.color = k.getBorderColor()
        capStrokePaint.strokeWidth = dp(1f).toFloat()
        val half = capStrokePaint.strokeWidth / 2
        capRect.set(
            left + half,
            top + sink + half,
            right - half,
            bottom + sink - half,
        )
        canvas.drawRoundRect(capRect, radius, radius, capStrokePaint)
    }

    /**
     * 柔和键帽：底缘柔和投影 + 上亮下暗渐变面 + 顶部玻璃高光 + 细描边。
     * 按下时面下沉、高光减弱，保持扁平但有一点"浮起"的质感。
     */
    private fun drawSoftKey(canvas: Canvas, k: Key, fill: Int) {
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        val right = (width - paddingRight).toFloat()
        val bottom = (height - paddingBottom).toFloat()
        val radius = dp(k.roundCorner.coerceAtLeast(0f)).toFloat()
        val pressed = k.isPressed
        val sink = if (pressed) dp(1.5f) else 0f

        // 投影：两圈低透明度外扩阴影，营造浮起感（按下时几乎消失）
        if (!pressed) {
            capWallPaint.color = Color.argb(0x14, 0x2C, 0x5B, 0x7A)
            capRect.set(
                left + dp(1f),
                top + dp(3.5f),
                right - dp(1f),
                bottom + dp(1f),
            )
            canvas.drawRoundRect(capRect, radius, radius, capWallPaint)
            capWallPaint.color = Color.argb(0x0A, 0x2C, 0x5B, 0x7A)
            capRect.set(
                left + dp(2.5f),
                top + dp(6f),
                right - dp(2.5f),
                bottom + dp(3f),
            )
            canvas.drawRoundRect(capRect, radius, radius, capWallPaint)
        }

        // 键面：上亮下暗的柔和渐变
        capFacePaint.shader = LinearGradient(
            0f,
            top + sink,
            0f,
            bottom + sink,
            mixColor(fill, Color.WHITE, 0.32f),
            mixColor(fill, Color.BLACK, 0.05f),
            Shader.TileMode.CLAMP,
        )
        capRect.set(left, top + sink, right, bottom + sink)
        canvas.drawRoundRect(capRect, radius, radius, capFacePaint)
        capFacePaint.shader = null

        // 顶部玻璃高光：覆盖上半部分的白色渐隐
        capGlossPaint.style = Paint.Style.FILL
        val glossBottom = top + sink + (bottom - top) * 0.48f
        capGlossPaint.shader = LinearGradient(
            0f,
            top + sink + dp(1f),
            0f,
            glossBottom,
            Color.argb(if (pressed) 0x22 else 0x59, 0xFF, 0xFF, 0xFF),
            Color.argb(0x00, 0xFF, 0xFF, 0xFF),
            Shader.TileMode.CLAMP,
        )
        capRect.set(left + dp(1f), top + sink + dp(1f), right - dp(1f), bottom + sink - dp(1f))
        canvas.drawRoundRect(capRect, radius, radius, capGlossPaint)
        capGlossPaint.shader = null

        // 描边
        capStrokePaint.color = k.getBorderColor()
        capStrokePaint.strokeWidth = dp(1f).toFloat()
        val half = capStrokePaint.strokeWidth / 2
        capRect.set(
            left + half,
            top + sink + half,
            right - half,
            bottom + sink - half,
        )
        canvas.drawRoundRect(capRect, radius, radius, capStrokePaint)
    }

    /** 空格左侧那颗 send: SWITCH_CHARSET 的键。 */
    private fun isLanguageSwitchKey(): Boolean =
        runCatching { key.click?.code == KeyEvent.KEYCODE_SWITCH_CHARSET }.getOrDefault(false)

    /** 「中/英」徽标：当前语言字号更大，另一语言缩小弱化为对照。返回是否已绘制。 */
    private fun drawLanguageBadge(canvas: Canvas): Boolean {
        val status = RimeDaemon.getFirstSessionOrNull()?.run { statusCached } ?: return false
        if (status.schemaId.isEmpty() || status.schemaId == ".default") return false

        val base = if (status.schemaId.startsWith("japanese")) "日" else "中"
        val englishActive = status.isAsciiMode
        val baseSize = sp(if (englishActive) 12f else 19f)
        val englishSize = sp(if (englishActive) 19f else 12f)
        val slashSize = sp(10f)
        val gap = sp(3f)

        textPaint.typeface = theme.fonts.key
        textPaint.textAlign = Paint.Align.CENTER

        fun widthOf(text: String, size: Float): Float {
            textPaint.textSize = size
            return textPaint.measureText(text)
        }

        val total = widthOf(base, baseSize) + widthOf("/", slashSize) + widthOf("英", englishSize) + gap * 2
        var x = (width - paddingLeft - paddingRight) / 2f + paddingLeft - total / 2f
        val centerY = (height - paddingTop - paddingBottom) / 2f + paddingTop

        fun drawSegment(text: String, size: Float, color: Int) {
            textPaint.textSize = size
            textPaint.color = color
            val w = textPaint.measureText(text)
            val fm = textPaint.fontMetrics
            canvas.drawText(text, x + w / 2f, centerY - (fm.ascent + fm.descent) / 2f, textPaint)
            x += w
        }

        drawSegment(base, baseSize, if (englishActive) key.getSymbolColor() else key.getTextColor())
        x += gap
        drawSegment("/", slashSize, key.getSymbolColor())
        x += gap
        drawSegment("英", englishSize, if (englishActive) key.getTextColor() else key.getSymbolColor())
        return true
    }

    private fun drawLabel(canvas: Canvas, label: String) {
        val textColor = key.getTextColor()
        val textSize = sp(key.keyTextSize.takeIf { it > 0 } ?: if (label.length > 1 && !label.isIconFont) keyboardView.keyLongTextSize else keyboardView.keyTextSize)

        if (label.isIconFont) {
            drawIcon(canvas, label, textSize.toInt(), textColor, key.keyTextOffsetX, key.keyTextOffsetY)
        } else {
            textPaint.apply {
                color = textColor
                this.textSize = textSize
                typeface = theme.fonts.key
                clearShadowLayer()
            }

            val centerX = (width - paddingLeft - paddingRight) / 2f + paddingLeft
            val centerY = (height - paddingTop - paddingBottom) / 2f + paddingTop
            val fontMetrics = textPaint.fontMetrics
            val adjustmentY = -(fontMetrics.ascent + fontMetrics.descent) / 2f

            canvas.drawText(label, centerX + sp(key.keyTextOffsetX), centerY + adjustmentY + sp(key.keyTextOffsetY), textPaint)
        }
    }

    private fun drawIcon(
        canvas: Canvas,
        iconName: String,
        size: Int,
        color: Int,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        isTop: Boolean? = null,
    ) {
        val halfSize = size / 2

        val cmdName = iconName.toIconName()
        val colored = ColorManager.isColorfulIcons
        // 彩色方案换成轮廓字形：描边渐变、内部透白，与 iiSU 图标一致；黑白方案保持原字形
        val glyphName =
            if (colored) IisuIcons.glyphName(cmdName) else cmdName
        val icon = if (cachedIconName == glyphName) {
            cachedIcon!!
        } else {
            IconicsDrawable(context, glyphName).apply {
                sizeDp = size
            }.also {
                cachedIcon = it
                cachedIconName = glyphName
            }
        }

        val family = if (colored) IisuPalette.familyForKeyword(cmdName) else null

        val centerX = (width - paddingLeft - paddingRight) / 2f + paddingLeft + sp(offsetX)

        val centerY = when (isTop) {
            true -> paddingTop + halfSize + sp(offsetY)
            false -> height - paddingBottom - size + sp(offsetY)
            null -> (height - paddingTop - paddingBottom) / 2f + paddingTop + sp(offsetY)
        }

        val iconBounds = android.graphics.Rect(
            (centerX - halfSize).toInt(),
            (centerY - halfSize).toInt(),
            (centerX + halfSize).toInt(),
            (centerY + halfSize).toInt(),
        )
        if (family != null) {
            // iiSU 彩色版：描边走对角渐变，图标内部透出键帽白底
            icon.colorFilter = null
            GradientTintDrawable(icon, family.gradientFrom, family.gradientTo).apply {
                bounds = iconBounds
                draw(canvas)
            }
        } else {
            icon.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            icon.bounds = iconBounds
            icon.draw(canvas)
        }
    }

    private fun drawSymbol(canvas: Canvas, text: String, isTop: Boolean = true) {
        if (isTop && keyboardView.hideKeySymbol) return
        if (!isTop && keyboardView.hideKeyHint) return

        val textColor = key.getSymbolColor()
        val textSize = sp(key.symbolTextSize.takeIf { it > 0f } ?: keyboardView.symbolTextSize)
        val offsetX = if (isTop) key.keySymbolOffsetX else key.keyHintOffsetX
        val offsetY = if (isTop) key.keySymbolOffsetY else key.keyHintOffsetY

        if (text.isIconFont) {
            drawIcon(canvas, text, textSize.toInt(), textColor, offsetX, offsetY, isTop)
        } else {
            symbolPaint.apply {
                color = textColor
                this.textSize = textSize
                typeface = theme.fonts.symbol
            }

            val lines = text.split("\n")
            val fontMetrics = symbolPaint.fontMetrics
            val lineHeight = fontMetrics.descent - fontMetrics.ascent
            val totalHeight = lineHeight * lines.size

            val centerX = (width - paddingLeft - paddingRight) / 2f + paddingLeft + sp(offsetX)
            val startY = if (isTop) {
                paddingTop - fontMetrics.top + sp(offsetY) - (totalHeight - lineHeight) / 2
            } else {
                height - paddingBottom - fontMetrics.bottom + sp(offsetY) - (totalHeight - lineHeight) / 2
            }

            for (i in lines.indices) {
                val lineY = startY + lineHeight * i
                canvas.drawText(lines[i], centerX, lineY, symbolPaint)
            }
        }
    }
}
