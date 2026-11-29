// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.osfans.trime.ime.symbol

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView

class SpacesItemDecoration(
    private val space: Int,
) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State,
    ) = outRect.run {
        // 顶部不留间距：首行紧贴标签栏下沿，保证标签栏上下留白对称；
        // 行间距由上一行的 bottom 承担，整体网格节奏不变
        left = space
        top = 0
        right = space
        bottom = space * 2
    }
}
