/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import com.mikepenz.iconics.IconicsDrawable
import com.mikepenz.iconics.utils.sizeDp
import com.osfans.trime.data.theme.ColorManager
import splitties.resources.drawable
import splitties.resources.styledColor

fun PreferenceScreen.addCategory(title: String, block: PreferenceCategory.() -> Unit) {
    val category = PreferenceCategory(context).apply {
        setTitle(title)
    }
    addPreference(category)
    block.invoke(category)
}

fun PreferenceScreen.addCategory(@StringRes title: Int, block: PreferenceCategory.() -> Unit) {
    addCategory(context.getString(title), block)
}

fun Preference.setup(
    title: String,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    fontIcon: String? = null,
    onClick: (() -> Unit)? = null,
) {
    isSingleLineTitle = false
    setTitle(title)
    setSummary(summary)
    when {
        fontIcon != null -> {
            val family = if (ColorManager.isColorfulIcons) IisuPalette.familyForKeyword(fontIcon) else null
            val drawable = IconicsDrawable(context, fontIcon).apply { sizeDp = 24 }
            setIcon(
                if (family != null) {
                    GradientTintDrawable(drawable, family.gradientFrom, family.gradientTo)
                } else {
                    drawable.apply { colorFilter = PorterDuffColorFilter(context.styledColor(android.R.attr.colorControlNormal), PorterDuff.Mode.SRC_IN) }
                },
            )
        }

        icon == null -> isIconSpaceReserved = false

        else -> {
            val family = if (ColorManager.isColorfulIcons) IisuPalette.familyForResource(context, icon) else null
            val base = context.drawable(icon)?.mutate()
            setIcon(
                if (family != null && base != null) {
                    GradientTintDrawable(base, family.gradientFrom, family.gradientTo)
                } else {
                    base?.apply { setTint(context.styledColor(android.R.attr.colorControlNormal)) }
                },
            )
        }
    }
    onClick?.also {
        setOnPreferenceClickListener { _ ->
            it.invoke()
            true
        }
    }
}

fun PreferenceGroup.addPreference(
    title: String,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    addPreference(Preference(context).apply { setup(title, summary, icon, onClick = onClick) })
}

/** 用图标字体的轮廓字形建条目，彩色方案下自动刷 iiSU 渐变描边。 */
fun PreferenceGroup.addFontIconPreference(
    @StringRes title: Int,
    fontIcon: String,
    onClick: (() -> Unit)? = null,
) {
    addPreference(
        Preference(context).apply {
            setup(context.getString(title), fontIcon = fontIcon, onClick = onClick)
        },
    )
}

fun PreferenceGroup.addPreference(
    @StringRes title: Int,
    summary: String,
    @DrawableRes icon: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    addPreference(context.getString(title), summary, icon, onClick)
}

fun PreferenceGroup.addPreference(
    @StringRes title: Int,
    @StringRes summary: Int? = null,
    @DrawableRes icon: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    addPreference(context.getString(title), summary?.let(context::getString), icon, onClick)
}

class LongClickPreference(context: Context) : Preference(context) {
    private var onLongClick: (() -> Unit)? = null

    fun setOnPreferenceLongClickListener(callback: (() -> Unit)? = null) {
        onLongClick = callback
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.itemView.setOnLongClickListener {
            onLongClick?.invoke()
            true
        }
    }
}

fun PreferenceGroup.addPreference(
    @StringRes title: Int,
    @StringRes summary: Int? = null,
    @DrawableRes icon: Int? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    addPreference(
        LongClickPreference(context).apply {
            setup(context.getString(title), summary?.let { context.getString(it) }, icon, onClick = onClick)
            setOnPreferenceLongClickListener(onLongClick)
        },
    )
}
