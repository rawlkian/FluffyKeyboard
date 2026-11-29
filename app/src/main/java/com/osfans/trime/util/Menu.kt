/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import android.content.res.ColorStateList
import android.os.Build
import android.view.Menu
import android.view.MenuItem
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.osfans.trime.R
import com.osfans.trime.data.theme.ColorManager
import splitties.resources.drawable

fun MenuItem.setup(
    @DrawableRes icon: Int,
    @ColorInt iconTint: Int,
    showAsAction: Boolean,
    onClick: Function0<Any?>?,
): MenuItem {
    if (icon != 0) {
        // 彩色方案下按 iiSU 色族刷渐变描边；否则浅色工具栏默认用 3DS 深灰，避免白图标看不见
        val family = if (ColorManager.isColorfulIcons) IisuPalette.familyForResource(appContext, icon) else null
        val base = ContextCompat.getDrawable(appContext, icon)
        if (family != null && base != null) {
            setIcon(GradientTintDrawable(base.mutate(), family.gradientFrom, family.gradientTo))
        } else {
            val tint = iconTint.takeIf { it != 0 }
                ?: ContextCompat.getColor(appContext, R.color.fk_text)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                iconTintList = ColorStateList.valueOf(tint)
                setIcon(icon)
            } else {
                val drawable = appContext.drawable(icon)
                drawable?.setTint(tint)
                setIcon(drawable)
            }
        }
    }
    if (showAsAction) {
        setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
    }
    if (onClick != null) {
        setOnMenuItemClickListener {
            // return false only when the actual callback returns false
            onClick.invoke() != false
        }
    }
    return this
}

fun Menu.item(
    @StringRes title: Int,
    @DrawableRes icon: Int = 0,
    @ColorInt iconTint: Int = 0,
    showAsAction: Boolean = false,
    onClick: Function0<Any?>? = null,
): MenuItem {
    val item = add(title).setup(icon, iconTint, showAsAction, onClick)
    return item
}

fun Menu.item(
    title: CharSequence,
    @DrawableRes icon: Int = 0,
    @ColorInt iconTint: Int = 0,
    showAsAction: Boolean = false,
    onClick: Function0<Any?>? = null,
): MenuItem {
    val item = add(title).setup(icon, iconTint, showAsAction, onClick)
    return item
}
