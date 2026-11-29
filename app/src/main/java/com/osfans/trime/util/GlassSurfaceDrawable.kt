// SPDX-FileCopyrightText: 2026 FluffyKeyboard
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.util

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * 磨砂玻璃面：柔和投影 + 上亮下暗渐变 + 顶部高光 + 细描边。
 * 纯 Canvas 绘制，避免硬件层对 Drawable 阴影的限制。
 */
class GlassSurfaceDrawable(
    fillTop: Int,
    fillBottom: Int,
    borderColor: Int,
    private val radius: Float,
    private val shadowRadius: Float,
    private val glossAlpha: Int = 0x4D,
) : Drawable() {

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private var fillTopColor = fillTop
    private var fillBottomColor = fillBottom
    private var borderColorValue = borderColor

    fun setColors(fillTop: Int, fillBottom: Int, border: Int) {
        fillTopColor = fillTop
        fillBottomColor = fillBottom
        borderColorValue = border
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val left = b.left.toFloat()
        val top = b.top.toFloat()
        val right = b.right.toFloat()
        val bottom = b.bottom.toFloat()
        val inset = borderStroke / 2f

        // 投影：多层低透明度圆角矩形向下偏移，模拟柔和阴影
        if (shadowRadius > 0f) {
            val shadowAlpha = (Color.alpha(fillTopColor) / 255f * 0.9f).coerceIn(0f, 1f)
            shadowPaint.color = Color.argb((0x26 * shadowAlpha).toInt(), 0x33, 0x6B, 0x99)
            for (i in 1..3) {
                val grow = shadowRadius * i / 3f
                rect.set(
                    left + inset + grow * 0.35f,
                    top + inset + shadowRadius * 0.55f + grow * 0.45f,
                    right - inset - grow * 0.35f,
                    bottom - inset + grow * 0.15f,
                )
                canvas.drawRoundRect(rect, radius + grow * 0.35f, radius + grow * 0.35f, shadowPaint)
            }
        }

        // 主体：上亮下略暗的磨砂渐变
        bodyPaint.shader = LinearGradient(
            left,
            top,
            left,
            bottom,
            fillTopColor,
            fillBottomColor,
            Shader.TileMode.CLAMP,
        )
        rect.set(left + inset, top + inset, right - inset, bottom - inset)
        canvas.drawRoundRect(rect, radius, radius, bodyPaint)
        bodyPaint.shader = null

        // 上半区高光，给玻璃面一点光泽
        val glossBottom = top + (bottom - top) * 0.52f
        glossPaint.shader = LinearGradient(
            left,
            top + inset,
            left,
            glossBottom,
            Color.argb(glossAlpha, 0xFF, 0xFF, 0xFF),
            Color.argb(0x00, 0xFF, 0xFF, 0xFF),
            Shader.TileMode.CLAMP,
        )
        rect.set(left + inset, top + inset, right - inset, bottom - inset)
        canvas.drawRoundRect(rect, radius, radius, glossPaint)
        glossPaint.shader = null

        // 描边
        strokePaint.color = borderColorValue
        strokePaint.strokeWidth = borderStroke
        rect.set(left + inset, top + inset, right - inset, bottom - inset)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
    }

    private val borderStroke: Float
        get() = if (shadowRadius > 0f) {
            (shadowRadius * 0.18f).coerceIn(1.5f, 2.6f)
        } else {
            2f
        }

    override fun setAlpha(alpha: Int) {
        // 透明度由颜色自带
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bodyPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
    }
}
