/*
 * SPDX-FileCopyrightText: 2026 FluffyKeyboard
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.app.Presentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.lifecycle.setViewTreeLifecycleOwner
import timber.log.Timber
import java.io.File

/**
 * 3DS 风格：真正的键盘渲染在副屏（Thor 下屏）的 Presentation 里。
 * 不抢焦点，避免焦点屏的输入连接被系统断开。
 */
class KeyboardPresentation(
    private val host: TrimeInputMethodService,
    display: Display,
) : Presentation(host, display) {
    private var container: FrameLayout? = null
    private var pendingView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.apply {
            setFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            )
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
            )
            setGravity(Gravity.BOTTOM)
        }
        val root =
            FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
                setViewTreeLifecycleOwner(host)
            }
        container = root
        setContentView(root)
        pendingView?.let {
            pendingView = null
            setKeyboardView(it)
        }
    }

    val hasKeyboardView: Boolean
        get() = (container?.childCount ?: 0) > 0

    fun setKeyboardView(view: View) {
        val root = container
        if (root == null) {
            pendingView = view
            return
        }
        root.removeAllViews()
        root.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.BOTTOM,
            ),
        )
        view.postDelayed({
            val style = com.osfans.trime.data.theme.ThemeManager.activeTheme.style
            val kids = (view as? android.view.ViewGroup)?.let { group ->
                (0 until group.childCount).joinToString(",") {
                    val child = group.getChildAt(it)
                    "${child.javaClass.simpleName}=${child.height}"
                }
            }
            Timber.i(
                "Presentation tree: container=${root.width}x${root.height} shown=${root.isShown} " +
                    "view=${view.width}x${view.height} shown=${view.isShown} " +
                    "children=${(view as? android.view.ViewGroup)?.childCount} [$kids] " +
                    "theme=${com.osfans.trime.data.theme.ThemeManager.prefs.selectedTheme.getValue()} " +
                    "kbH=${style.keyboardHeight} kbHLand=${style.keyboardHeightLand} " +
                    "density=${root.resources.displayMetrics.density}",
            )
        }, 1500)
    }

    /** 供对话框挂靠：对话框必须以本 Presentation 的窗口为父，才能出现在副屏。 */
    val windowToken: android.os.IBinder?
        get() = window?.decorView?.windowToken

    /** Debug helper: render the presentation tree to a PNG for off-device inspection. */
    fun saveSnapshot(): File? {
        val root = container ?: return null
        if (root.width <= 0 || root.height <= 0) return null
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File(host.cacheDir, "presentation_snapshot.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }
}
