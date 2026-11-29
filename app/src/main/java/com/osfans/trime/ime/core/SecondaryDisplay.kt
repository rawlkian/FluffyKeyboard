/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * 选择键盘所在的屏幕：Thor 下屏（面积最小的非主屏），
 * 或在 SharedPreferences 中手动指定的 displayId。
 */
object SecondaryDisplay {
    private const val PREFS = "fluffy_keyboard"
    private const val KEY_TARGET = "target_display_id"
    const val AUTO = -1

    fun find(ctx: Context): Display? {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_TARGET, AUTO)
        if (saved != AUTO) {
            val target = dm.getDisplays().firstOrNull { it.displayId == saved }
            if (target != null) return target
        }
        return dm.getDisplays()
            .filter { it.displayId != Display.DEFAULT_DISPLAY }
            .minByOrNull { it.mode.physicalWidth.toLong() * it.mode.physicalHeight }
    }
}
