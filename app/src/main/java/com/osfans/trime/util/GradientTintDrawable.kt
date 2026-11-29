/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt

/**
 * 给单色描边图标刷对角渐变：先画原图，再在图标范围内以 SRC_IN 铺渐变，
 * 只有线条有像素的地方着色，图标内部与键帽白底保持一致。
 */
class GradientTintDrawable(
    base: Drawable,
    @ColorInt private val from: Int,
    @ColorInt private val to: Int,
) : Drawable() {
    private val baseDrawable: Drawable = base
    private var alphaValue = 255

    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }

    init {
        baseDrawable.alpha = alphaValue
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        baseDrawable.setBounds(b)
        val layer =
            canvas.saveLayer(
                b.left.toFloat(),
                b.top.toFloat(),
                b.right.toFloat(),
                b.bottom.toFloat(),
                null,
            )
        baseDrawable.draw(canvas)
        paint.shader =
            LinearGradient(
                b.left.toFloat(),
                b.top.toFloat(),
                b.right.toFloat(),
                b.bottom.toFloat(),
                from,
                to,
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(b, paint)
        canvas.restoreToCount(layer)
    }

    override fun getIntrinsicWidth(): Int = baseDrawable.intrinsicWidth

    override fun getIntrinsicHeight(): Int = baseDrawable.intrinsicHeight

    override fun setAlpha(alpha: Int) {
        if (alphaValue == alpha) return
        alphaValue = alpha
        baseDrawable.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        // 渐变即着色本身，忽略容器的平铺色过滤，避免把线条染回单色
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
