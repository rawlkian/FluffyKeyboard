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
 * 简约键帽面：微渐变填充 + 细描边 + 四周淡淡的外扩阴影。
 * 阴影画在自身 bounds 内（主体向内让出阴影边距），避免被父布局裁剪。
 */
class SoftKeyDrawable(
    private val fillColor: Int,
    private val borderColor: Int,
    private val cornerRadius: Float,
    shadowRadius: Float = 0f,
    private val borderWidth: Float = 0f,
) : Drawable() {
    private val shadowRadius = shadowRadius.coerceAtLeast(0f)
    private val pad = maxOf(if (this.shadowRadius > 0f) this.shadowRadius * 1.25f else 0f, borderWidth / 2f)

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
    }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val left = b.left + pad
        val top = b.top + pad
        val right = b.right - pad
        val bottom = b.bottom - pad
        if (right <= left || bottom <= top) return

        if (shadowRadius > 0f) {
            val drop = shadowRadius * 0.2f
            val layers = floatArrayOf(0.34f, 0.67f, 1f)
            val alphas = intArrayOf(0x1A, 0x12, 0x0A)
            for (i in layers.indices) {
                val grow = shadowRadius * layers[i]
                shadowPaint.color = Color.argb(alphas[i], 0x3A, 0x5B, 0x78)
                rect.set(
                    left - grow,
                    top - grow + drop * layers[i],
                    right + grow,
                    bottom + grow + drop * layers[i],
                )
                canvas.drawRoundRect(rect, cornerRadius + grow, cornerRadius + grow, shadowPaint)
            }
        }

        bodyPaint.shader = LinearGradient(
            left,
            top,
            left,
            bottom,
            mixColor(fillColor, Color.WHITE, 0.24f),
            mixColor(fillColor, Color.BLACK, 0.03f),
            Shader.TileMode.CLAMP,
        )
        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bodyPaint)
        bodyPaint.shader = null

        if (borderWidth > 0f) {
            strokePaint.color = borderColor
            val half = borderWidth / 2f
            rect.set(left + half, top + half, right - half, bottom - half)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, strokePaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        // alpha 由颜色自带
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bodyPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: Outline) {
        val b = bounds
        outline.setRoundRect(
            (b.left + pad).toInt(),
            (b.top + pad).toInt(),
            (b.right - pad).toInt(),
            (b.bottom - pad).toInt(),
            cornerRadius,
        )
    }

    private fun mixColor(color: Int, other: Int, ratio: Float): Int {
        val r = (Color.red(color) + (Color.red(other) - Color.red(color)) * ratio).toInt()
        val g = (Color.green(color) + (Color.green(other) - Color.green(color)) * ratio).toInt()
        val bl = (Color.blue(color) + (Color.blue(other) - Color.blue(color)) * ratio).toInt()
        return Color.argb(Color.alpha(color), r, g, bl)
    }
}
