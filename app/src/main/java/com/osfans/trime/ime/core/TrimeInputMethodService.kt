/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.RectF
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.KeyCharacterMap
import com.osfans.trime.BuildConfig
import java.io.File
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.FrameLayout
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.core.KeyModifiers
import com.osfans.trime.core.KeyValue
import com.osfans.trime.core.RimeApi
import com.osfans.trime.core.RimeKeyMapping
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.daemon.RimeSession
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.data.prefs.PreferenceDelegateProvider
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.data.theme.ThemeScope
import com.osfans.trime.ime.composition.CandidatesView
import com.osfans.trime.ime.dialog.ImePickerDialog
import com.osfans.trime.ime.keyboard.InputFeedbackManager
import com.osfans.trime.receiver.RimeIntentReceiver
import com.osfans.trime.util.any
import com.osfans.trime.util.findSectionFrom
import com.osfans.trime.util.forceShowSelf
import com.osfans.trime.util.isNightMode
import com.osfans.trime.util.monitorCursorAnchor
import com.osfans.trime.util.styledFloat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.launch
import splitties.systemservices.clipboardManager
import splitties.systemservices.inputMethodManager
import timber.log.Timber

/** [輸入法][InputMethodService]主程序  */

open class TrimeInputMethodService : LifecycleInputMethodService() {
    private lateinit var rime: RimeSession
    private val jobs = Channel<Job>(capacity = Channel.UNLIMITED)

    private val prefs = AppPrefs.defaultInstance()
    private lateinit var decorView: View
    private lateinit var contentView: FrameLayout
    private lateinit var lastKnownConfig: Configuration
    private var inputView: InputView? = null
    private var candidatesView: CandidatesView? = null
    private val navBarManager = NavigationBarManager()
    private var presentation: KeyboardPresentation? = null
    private var presentationRetry = 0

    /** 键盘是否渲染在副屏 Presentation 里（否则是单屏普通 IME 窗口）。 */
    val isKeyboardOnSecondaryDisplay: Boolean
        get() = presentation != null
    private var forceNormalMode = false
    private var modeSwitchedAt = 0L
    private var lastEditorInfo: EditorInfo? = null

    /**
     * 系统是否真的要弹键盘：onShowInputRequested / onWindowShown / onStartInputView
     * 只在系统决定展示输入视图时触发；单纯的输入框聚焦（showSoftInputOnFocus=false、
     * 隐藏输入框等）不会。用它避免副屏 Presentation 在无输入需求时自己弹出。
     */
    private var inputShowRequested = false

    /** 输入会话代数：收起键盘时递增，让尚未执行完的延迟重试放弃过期的展示。 */
    private var inputSession = 0
    private val inputDeviceManager = InputDeviceManager { useVirtualKeyboard, useCandidatesView ->
        postRimeJob {
            setCandidatePagingMode(useCandidatesView)
        }
        currentInputConnection?.monitorCursorAnchor(useCandidatesView)
        val scope = themeScope ?: return@InputDeviceManager
        window.window?.let {
            navBarManager.evaluate(it, useVirtualKeyboard, scope.colors)
        }
    }
    private val rimeIntentReceiver = RimeIntentReceiver()
    private var debugReceiver: BroadcastReceiver? = null

    private var lastCommittedText: String = ""

    private var composingText: String = ""

    private var cursorUpdateIndex = 0

    private val recreateInputViewPrefs: Array<PreferenceDelegate<*>> = arrayOf(
        prefs.keyboard.expandKeypressArea,
        prefs.keyboard.hideKeySymbol,
        prefs.keyboard.hideKeyHint,
        prefs.keyboard.longPressSymbols,
        prefs.keyboard.numberRow,
        prefs.keyboard.hideInputBar,
        prefs.advanced.ignoreSystemGestureInsets,
    )

    private val themeScope: ThemeScope?
        get() = ColorManager.currentScope()

    @Keep
    private val recreateInputViewListener =
        PreferenceDelegate.OnChangeListener<Any> { _, _ ->
            themeScope?.let { replaceInputView(it) }
        }

    @Keep
    private val recreateCandidatesViewListener =
        PreferenceDelegateProvider.OnChangeListener {
            themeScope?.let { replaceCandidateView(it) }
        }

    @Keep
    private val onThemeChangeListener =
        ThemeManager.OnThemeChangeListener {
            themeScope?.let { replaceInputViews(it) }
        }

    @Keep
    private val onColorChangeListener =
        ColorManager.OnColorChangeListener {
            ContextCompat.getMainExecutor(this).execute {
                // A scheme-only change restyles the tree in place; theme
                // switches rebuild it through onThemeChangeListener.
                val scope = themeScope ?: return@execute
                inputView?.refreshColors()
                candidatesView?.refreshColors()
                window.window?.let {
                    navBarManager.evaluate(it, inputDeviceManager.useVirtualKeyboard, scope.colors)
                }
            }
        }

    private fun postJob(
        scope: CoroutineScope,
        block: suspend () -> Unit,
    ): Job {
        val job = scope.launch(start = CoroutineStart.LAZY) { block() }
        jobs.trySend(job)
        return job
    }

    /**
     * Post a rime operation to [jobs] to be executed
     *
     * Unlike `rime.runOnReady` or `rime.launchOnReady` where
     * subsequent operations can start if the prior operation is not finished (suspended),
     * [postRimeJob] ensures that operations are executed sequentially.
     */
    fun postRimeJob(block: suspend RimeApi.() -> Unit) = postJob(rime.lifecycleScope) { rime.runOnReady(block) }

    private suspend fun updateRimeOption(api: RimeApi) {
        try {
            api.setRuntimeOption("soft_cursor", prefs.keyboard.useSoftCursor.getValue()) // 軟光標
        } catch (e: Exception) {
            Timber.e(e)
        }
    }

    private fun registerReceiver() {
        val intentFilter =
            IntentFilter().apply {
                addAction(RimeIntentReceiver.ACTION_DEPLOY)
                addAction(RimeIntentReceiver.ACTION_SYNC_USER_DATA)
            }
        ContextCompat.registerReceiver(
            this,
            rimeIntentReceiver,
            intentFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (BuildConfig.DEBUG) {
            val snapshotAction = "${BuildConfig.APPLICATION_ID}.SNAPSHOT"
            val selectSchemaAction = "${BuildConfig.APPLICATION_ID}.SELECT_SCHEMA"
            val filter = IntentFilter(snapshotAction)
            filter.addAction(selectSchemaAction)
            val receiver =
                object : android.content.BroadcastReceiver() {
                    override fun onReceive(
                        context: android.content.Context,
                        intent: android.content.Intent,
                    ) {
                        when (intent.action) {
                            snapshotAction -> {
                                val file = presentation?.saveSnapshot()
                                    ?: inputView?.takeIf { it.width > 0 && it.height > 0 }?.let { v ->
                                        Timber.i(
                                            "InputView snapshot ${v.width}x${v.height} " +
                                                "keyboardView=${(v as? InputView)?.keyboardView?.height} " +
                                                "window=${v.parent?.let { (it as? View)?.height }}",
                                        )
                                        val bmp =
                                            android.graphics.Bitmap.createBitmap(
                                                v.width,
                                                v.height,
                                                android.graphics.Bitmap.Config.ARGB_8888,
                                            )
                                        v.draw(android.graphics.Canvas(bmp))
                                        val out = File(cacheDir, "inputview_snapshot.png")
                                        out.outputStream().use {
                                            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                                        }
                                        out
                                    }
                                Timber.i("Presentation snapshot saved: $file")
                                // 对话框是独立窗口，单独渲染一份便于检查
                                showingDialog?.window?.decorView?.let { deco ->
                                    if (deco.width > 0 && deco.height > 0) {
                                        val bmp =
                                            android.graphics.Bitmap.createBitmap(
                                                deco.width,
                                                deco.height,
                                                android.graphics.Bitmap.Config.ARGB_8888,
                                            )
                                        deco.draw(android.graphics.Canvas(bmp))
                                        val out = File(cacheDir, "dialog_snapshot.png")
                                        out.outputStream().use {
                                            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                                        }
                                        Timber.i("Dialog snapshot saved: $out")
                                    }
                                }
                            }

                            selectSchemaAction -> {
                                val id = intent.getStringExtra("id") ?: return
                                postRimeJob {
                                    Timber.i("Debug select schema '$id' -> ${selectSchema(id)}")
                                }
                            }
                        }
                    }
                }
            debugReceiver = receiver
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    override fun onCreate() {
        rime = RimeDaemon.createSession(javaClass.name)
        lifecycleScope.launch {
            jobs.consumeEach { it.join() }
        }
        lifecycleScope.launch {
            rime.run { messageFlow }.collect {
                handleRimeMessage(it)
            }
        }
        recreateInputViewPrefs.forEach {
            it.registerOnChangeListener(recreateInputViewListener)
        }
        prefs.candidates.registerOnChangeListener(recreateCandidatesViewListener)
        // ensure theme and color managers are initialized after rime is ready
        lifecycleScope.launch {
            rime.runOnReady {
                ThemeManager.init(resources.configuration)
                ThemeManager.addOnChangedListener(onThemeChangeListener)
                ColorManager.addOnChangedListener(onColorChangeListener)
                // 冷启动时 onStartInput 可能早于主题就绪，就绪后补建副屏键盘
                if (presentation == null && hasEditableInput() && shouldUseSecondaryPresentation()) {
                    ensureSecondaryPresentation(startInput = true)
                }
            }
        }
        InputFeedbackManager.init(this)
        registerReceiver()
        super.onCreate()
        Timber.d("onCreate")
        decorView = window.window!!.decorView
        contentView = decorView.findViewById(android.R.id.content)
        lastKnownConfig = Configuration(resources.configuration)
    }

    private fun handleRimeMessage(it: RimeMessage<*>) {
        when (it) {
            is RimeMessage.CommitTextMessage -> {
                if (!it.data.text.isNullOrEmpty()) {
                    commitText(it.data.text)
                }
            }

            is RimeMessage.InlinePreeditMessage -> {
                updateComposingText(resolveInlinePreedit(it.data))
            }

            is RimeMessage.KeyMessage ->
                it.data.let msg@{
                    if (it.isVirtual) {
                        when (it.value.value) {
                            RimeKeyMapping.RimeKey_Return ->
                                if (it.modifiers.isReturnChord()) {
                                    sendDownUpKeyEvent(
                                        it.value.keyCode,
                                        it.modifiers.metaState or meta(
                                            alt = it.modifiers.alt,
                                            shift = it.modifiers.shift,
                                            ctrl = it.modifiers.ctrl,
                                            meta = it.modifiers.meta,
                                        ),
                                    )
                                } else {
                                    handleReturnKey()
                                }

                            else -> {
                                val keyCode = it.value.keyCode
                                if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                                    // recognized keyCode
                                    sendDownUpKeyEvent(
                                        keyCode,
                                        it.modifiers.metaState or meta(
                                            alt = it.modifiers.alt,
                                            shift = it.modifiers.shift,
                                            ctrl = it.modifiers.ctrl,
                                            meta = it.modifiers.meta,
                                        ),
                                    )
                                    if (it.modifiers.ctrl && keyCode == KeyEvent.KEYCODE_C) clearTextSelection()
                                } else {
                                    if (it.value.value > 0) {
                                        runCatching {
                                            commitText(Character.toString(it.value.value))
                                        }.getOrElse { t -> Timber.w(t, "Unhandled Virtual KeyEvent: $it") }
                                    } else {
                                        Timber.w("Unhandled Virtual KeyEvent: $it")
                                    }
                                }
                            }
                        }
                    } else {
                        val keyCode = it.value.keyCode
                        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                            // recognized keyCode
                            val eventTime = SystemClock.uptimeMillis()
                            if (it.modifiers.release) {
                                sendUpKeyEvent(eventTime, keyCode, it.modifiers.metaState)
                            } else {
                                sendDownKeyEvent(eventTime, keyCode, it.modifiers.metaState)
                            }
                        } else {
                            if (!it.modifiers.release && it.value.value > 0) {
                                runCatching {
                                    commitText(Character.toString(it.value.value))
                                }.getOrElse { t -> Timber.w(t, "Unhandled Rime KeyEvent: $it") }
                            } else {
                                Timber.w("Unhandled Rime KeyEvent: $it")
                            }
                        }
                    }
                }

            is RimeMessage.DeployMessage -> {
                if (it.data == RimeMessage.DeployMessage.State.Success) {
                    // The deployment may have refreshed the current theme's artifact.
                    val themeId = ThemeManager.prefs.selectedTheme.getValue()
                    lifecycleScope.launch { ThemeManager.selectTheme(themeId) }
                }
            }

            else -> {}
        }
    }

    private fun replaceInputView(scope: ThemeScope): InputView {
        val newInputView = InputView(this, rime, scope)
        val target = presentation
        if (target != null) {
            target.setKeyboardView(newInputView)
        } else {
            setInputView(newInputView)
        }
        inputDeviceManager.setInputView(newInputView)
        inputView = newInputView
        return newInputView
    }

    private fun hasEditableInput(): Boolean {
        val info = lastEditorInfo ?: currentInputEditorInfo ?: return false
        return info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_NULL
    }

    /**
     * 焦点输入框所在显示器。系统没有公开 API：
     * API 34+ 反射 getImeDisplayId()，更早版本反射隐藏的 getCurTokenDisplayId()；
     * 都失败时按主屏处理（保持旧的 Presentation 行为）。
     */
    @SuppressLint("PrivateApi")
    private fun editorDisplayId(): Int {
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching {
                return InputMethodService::class.java
                    .getMethod("getImeDisplayId")
                    .invoke(this) as Int
            }.onFailure { Timber.w("getImeDisplayId unavailable: $it") }
        }
        runCatching {
            val result = InputMethodService::class.java
                .getDeclaredMethod("getCurTokenDisplayId")
                .invoke(this) as Int
            Timber.d("getCurTokenDisplayId -> $result")
            return result
        }.onFailure { Timber.w("getCurTokenDisplayId unavailable: $it") }
        return android.view.Display.DEFAULT_DISPLAY
    }

    /**
     * 输入框在下屏时，系统会把 IME 窗口直接摆到下屏，用普通键盘即可；
     * 只有输入框在上屏时才需要把键盘投到副屏的 Presentation 里。
     */
    private fun shouldUseSecondaryPresentation(): Boolean {
        if (forceNormalMode) return false
        val secondary = SecondaryDisplay.find(this) ?: return false
        // 本 ROM 没有可用的输入框显示器 API：若 IME 窗口已被系统摆到副屏，
        // 说明输入框就在下屏，用普通窗口即可，别再叠一层全屏 Presentation。
        if (imeWindowDisplayId() == secondary.displayId) return false
        // 显示器未知（-1）时按旧行为走 Presentation，避免上屏输入突然失去键盘
        return editorDisplayId() != secondary.displayId
    }

    private fun imeWindowDisplayId(): Int? =
        runCatching { decorView?.display?.displayId }.getOrNull()

    private var modeVerifyAttempts = 0
    private val uiHandler = Handler(Looper.getMainLooper())
    private val modeVerifyTask =
        object : Runnable {
            override fun run() {
                verifyKeyboardWindowDisplay()
                modeVerifyAttempts++
                if (modeVerifyAttempts < 12) uiHandler.postDelayed(this, 250)
            }
        }

    /**
     * 等 IME 窗口挂到屏幕后按实际落点校正模式。
     * 本 ROM 反射拿不到输入框所在显示器，窗口落点是最可靠的信号。
     */
    private fun scheduleModeVerification() {
        uiHandler.removeCallbacks(modeVerifyTask)
        modeVerifyAttempts = 0
        uiHandler.postDelayed(modeVerifyTask, 150)
    }

    /**
     * 兜底：按 IME 窗口实际落点纠正模式。
     * 反射拿不到 token 显示器时，如果窗口被系统摆到了副屏，
     * 说明输入框就在下屏，撤掉 Presentation 改走普通窗口；切回主屏时恢复。
     */
    private fun verifyKeyboardWindowDisplay() {
        val secondary = SecondaryDisplay.find(this) ?: return
        val winDisplay = imeWindowDisplayId() ?: return
        val onSecondary = winDisplay == secondary.displayId
        val now = SystemClock.uptimeMillis()
        if (onSecondary && !forceNormalMode) {
            forceNormalMode = true
            modeSwitchedAt = now
            Timber.i("IME window on display $winDisplay; fall back to normal keyboard mode")
            dismissPresentation()
            val scope = themeScope ?: return
            replaceInputViews(scope)
            currentInputEditorInfo?.let { inputView?.startInput(it, false) }
            if (inputShowRequested && runCatching { !isInputViewShown() }.getOrDefault(false)) {
                // 系统可能已经认为键盘收起（应用自带副屏窗口时常见），补一次展示
                requestShowSelf(0)
            }
        } else if (!onSecondary && forceNormalMode && now - modeSwitchedAt > 1500) {
            forceNormalMode = false
            modeSwitchedAt = now
            Timber.i("IME window back on display $winDisplay; restore presentation mode")
            ensureSecondaryPresentation(startInput = true)
        }
    }

    private fun dismissPresentation() {
        val target = presentation ?: return
        target.dismiss()
        presentation = null
        presentationRetry = 0
        // 旧 InputView 随 Presentation 一起被移除，普通窗口模式需要重建
        inputView = null
    }

    /**
     * 3DS 风格：把 InputView 放进副屏 Presentation。
     * 该 ROM 在切换输入法后可能仍认为键盘"已显示"，onStartInputView 不会触发，
     * 所以在 onStartInput 里也要保证面板已展示。
     */
    private fun ensureSecondaryPresentation(
        restarting: Boolean = false,
        startInput: Boolean = false,
    ) {
        if (!hasEditableInput()) {
            Timber.d("ensurePresentation: no editable input")
            return
        }
        if (!inputShowRequested) {
            // 系统没有要求展示（只是输入框获得焦点等），绝不自己弹出键盘
            Timber.d("ensurePresentation: input not requested, stay hidden")
            return
        }
        if (!shouldUseSecondaryPresentation()) {
            // 输入框在下屏：系统会在下屏直接展示 IME 窗口，撤掉 Presentation
            Timber.d("ensurePresentation: editor on secondary display, use normal IME window")
            dismissPresentation()
            return
        }
        val session = inputSession
        val scope = themeScope
        val display = SecondaryDisplay.find(this)
        if (scope == null || display == null) {
            // 冷启动竞态：主题/Rime/副屏尚未就绪，稍后重试直到面板建好
            if (presentationRetry < 25) {
                presentationRetry++
                Timber.d("ensurePresentation: retry $presentationRetry scope=$scope display=$display")
                decorView?.postDelayed({
                    if (session == inputSession) ensureSecondaryPresentation(restarting, startInput)
                }, 200)
            }
            return
        }
        var target = presentation
        if (target == null) {
            target = KeyboardPresentation(this, display)
            presentation = target
            Timber.i("Presentation for display ${display.displayId} created")
        }
        val active = target ?: return
        if (!active.isShowing) {
            val shown = runCatching { active.show() }.isSuccess
            if (!shown) {
                Timber.w("Failed to show keyboard presentation")
                presentation = null
                return
            }
            Timber.i("Keyboard presentation shown")
        }
        presentationRetry = 0
        if (!active.hasKeyboardView) {
            // 冷启动竞态：InputView 可能先挂到了焦点屏的窗口上，必须搬进 Presentation
            val existing = inputView
            if (existing != null) {
                active.setKeyboardView(existing)
                existing.refreshKeyboardForMode()
            } else {
                replaceInputViews(scope)
            }
        }
        if (startInput) {
            currentInputEditorInfo?.let { inputView?.startInput(it, restarting) }
        }
        // 窗口挂到屏幕之后再校正模式（多屏定位兜底）
        scheduleModeVerification()
    }

    override fun requestHideSelf(flags: Int) {
        // Presentation 是独立窗口，IMMS 收普通键盘时不会连它一起收，这里主动收掉
        clearInputSession()
        hideSecondaryPresentation()
        super.requestHideSelf(flags)
    }

    private fun clearInputSession() {
        inputShowRequested = false
        inputSession++
        uiHandler.removeCallbacks(modeVerifyTask)
    }

    private fun hideSecondaryPresentation() {
        val p = presentation ?: return
        // 收起键可能来自 Rime 工作线程（postRimeJob），碰 Presentation 视图必须回主线程
        if (Looper.myLooper() == Looper.getMainLooper()) {
            p.hide()
        } else {
            uiHandler.post {
                if (presentation === p) p.hide()
            }
        }
    }

    private fun replaceCandidateView(scope: ThemeScope): CandidatesView {
        val newCandidatesView = CandidatesView(this, rime, scope)
        contentView.removeView(candidatesView)
        contentView.addView(newCandidatesView)
        inputDeviceManager.setCandidatesView(newCandidatesView)
        candidatesView = newCandidatesView
        if (decorLocationUpdated) {
            candidatesView?.updateCursorAnchor(anchorPosition, contentSize)
        } else {
            candidatesView?.updateCursorAnchor(contentSize)
        }
        return newCandidatesView
    }

    private fun replaceInputViews(scope: ThemeScope) {
        navBarManager.evaluate(window.window!!, inputDeviceManager.useVirtualKeyboard, scope.colors)
        replaceInputView(scope)
        replaceCandidateView(scope)
        inputView?.updateEnterKeyLabel(currentInputEditorInfo)
    }

    override fun onDestroy() {
        presentation?.dismiss()
        presentation = null
        InputFeedbackManager.destroy()
        inputView = null
        recreateInputViewPrefs.forEach {
            it.unregisterOnChangeListener(recreateInputViewListener)
        }
        prefs.candidates.unregisterOnChangeListener(recreateCandidatesViewListener)
        ThemeManager.removeOnChangedListener(onThemeChangeListener)
        ColorManager.removeOnChangedListener(onColorChangeListener)
        super.onDestroy()
        unregisterReceiver(rimeIntentReceiver)
        debugReceiver?.let { unregisterReceiver(it) }
        debugReceiver = null
        RimeDaemon.destroySession(javaClass.name)
    }

    private fun handleReturnKey() {
        val info = currentInputEditorInfo
        val action = EditorEnterAction.resolve(info.inputType, info.imeOptions, info.actionId, info.actionLabel)
        if (action == null) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            currentInputConnection.performEditorAction(action)
        }
    }

    /**
     * https://github.com/fcitx5-android/fcitx5-android/blob/fe3a618c8fd18842305d2f8ec2880fcc67ec1679/app/src/main/java/org/fcitx/fcitx5/android/input/FcitxInputMethodService.kt#L523-#L547
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        val diff = lastKnownConfig.diff(newConfig)
        val nightOnly =
            diff == ActivityInfo.CONFIG_UI_MODE &&
            (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) !=
            (lastKnownConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        if (!nightOnly) {
            postRimeJob { clearComposition() }
        }
        ColorManager.onSystemNightModeChange(newConfig.isNightMode())
        val keyboardUiModeMask = ActivityInfo.CONFIG_KEYBOARD or
            ActivityInfo.CONFIG_KEYBOARD_HIDDEN or
            ActivityInfo.CONFIG_UI_MODE
        Timber.d("onConfigurationChanged diff=$diff")
        if (diff and keyboardUiModeMask != diff) {
            super.onConfigurationChanged(newConfig)
        }
        lastKnownConfig.setTo(newConfig)
    }

    private val contentSize = floatArrayOf(0f, 0f)
    private val decorLocation = floatArrayOf(0f, 0f)
    private val decorLocationInt = intArrayOf(0, 0)
    private var decorLocationUpdated = false

    private fun updateDecorLocation() {
        contentSize[0] = contentView.width.toFloat()
        contentSize[1] =
            if (inputDeviceManager.useVirtualKeyboard) {
                inputViewLocation[1].toFloat()
            } else {
                contentView.height.toFloat()
            }
        decorView.getLocationOnScreen(decorLocationInt)
        decorLocation[0] = decorLocationInt[0].toFloat()
        decorLocation[1] = decorLocationInt[1].toFloat()
        // contentSize and decorLocation can be completely wrong,
        // when measuring right after the very first onStartInputView() of an IMS' lifecycle
        if (contentSize[0] > 0 && contentSize[1] > 0) {
            decorLocationUpdated = true
        }
    }

    private val anchorPosition = RectF()

    override fun onUpdateCursorAnchorInfo(info: CursorAnchorInfo) {
        val bounds = info.getCharacterBounds(0)
        // update anchorPosition
        if (bounds == null) {
            // composing is disabled in target app or trime settings
            // use the position of the insertion marker instead
            anchorPosition.top = info.insertionMarkerTop
            anchorPosition.left = info.insertionMarkerHorizontal
            anchorPosition.bottom = info.insertionMarkerBottom
            anchorPosition.right = info.insertionMarkerHorizontal
        } else {
            // for different writing system (e.g. right to left languages),
            // we have to calculate the correct RectF
            val horizontal = if (candidatesView?.layoutDirection == View.LAYOUT_DIRECTION_RTL) bounds.right else bounds.left
            anchorPosition.top = bounds.top
            anchorPosition.left = horizontal
            anchorPosition.bottom = bounds.bottom
            anchorPosition.right = horizontal
        }
        if (!decorLocationUpdated) {
            updateDecorLocation()
        }
        if (anchorPosition.any(Float::isNaN)) {
            candidatesView?.updateCursorAnchor(contentSize)
            return
        }
        info.matrix.mapRect(anchorPosition)
        val (dX, dY) = decorLocation
        anchorPosition.offset(-dX, -dY)
        candidatesView?.updateCursorAnchor(anchorPosition, contentSize)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        cursorUpdateIndex += 1
        handleCursorUpdate(newSelStart, newSelEnd, candidatesStart, candidatesEnd, cursorUpdateIndex)
        inputView?.updateSelection(newSelStart, newSelEnd)
    }

    private fun handleCursorUpdate(
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
        updateIndex: Int,
    ) {
        if (newSelStart != newSelEnd) return
        if (candidatesStart == candidatesEnd) return
        if (newSelStart in candidatesStart..candidatesEnd) {
            val position = newSelStart - candidatesStart
            if (position != composingText.length) {
                postRimeJob {
                    if (updateIndex != cursorUpdateIndex) return@postRimeJob
                    Timber.d("handleCursorUpdate: move rime cursor to $position")
                    moveCursorPos(position)
                }
            }
        } else {
            Timber.d("handleCursorUpdate: clear composition")
            postRimeJob {
                clearComposition()
            }
        }
    }

    private val inputViewLocation = intArrayOf(0, 0)

    override fun onComputeInsets(outInsets: Insets) {
        if (presentation != null) {
            // 键盘在副屏，焦点屏完全不需要让位
            val h = decorView.height
            outInsets.apply {
                contentTopInsets = h
                visibleTopInsets = h
                touchableInsets = Insets.TOUCHABLE_INSETS_REGION
                touchableRegion.setEmpty()
            }
            return
        }
        if (inputDeviceManager.useVirtualKeyboard) {
            inputView?.keyboardView?.getLocationInWindow(inputViewLocation)
            outInsets.apply {
                contentTopInsets = inputViewLocation[1]
                visibleTopInsets = inputViewLocation[1]
                touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
            }
        } else {
            val n = decorView.findViewById<View>(android.R.id.navigationBarBackground)?.height ?: 0
            val h = decorView.height - n
            outInsets.apply {
                contentTopInsets = h
                visibleTopInsets = h
                touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
            }
        }
    }

    // always show InputView since we delegate CandidatesView's visibility to it
    @SuppressLint("MissingSuperCall")
    override fun onEvaluateInputViewShown() = true

    fun superEvaluateInputViewShown() = super.onEvaluateInputViewShown()

    override fun onCreateInputView(): View? {
        Timber.i("onCreateInputView: editorDisplay=${editorDisplayId()} usePresentation=${shouldUseSecondaryPresentation()}")
        val scope = themeScope
        if (scope == null) {
            Timber.w("ThemeScope is not ready yet; deferring input view creation")
            return null
        }
        if (shouldUseSecondaryPresentation()) {
            ensureSecondaryPresentation()
            if (presentation != null) {
                // 键盘在副屏，焦点屏只需要一个占位窗口
                return FrameLayout(this)
            }
        } else {
            dismissPresentation()
        }
        replaceInputViews(scope)
        // We will call `setInputView` by ourselves. This is fine.
        return null
    }

    override fun setInputView(view: View) {
        super.setInputView(view)
        if (presentation != null) {
            // 副屏模式下焦点屏的 IME 窗口保持零高，避免把应用内容顶起
            view.updateLayoutParams<ViewGroup.LayoutParams> {
                height = 0
            }
            return
        }
        val inputArea = contentView.findViewById<FrameLayout>(android.R.id.inputArea)
        // 下屏普通模式下窗口只占键盘高度，别把应用内容整屏盖住
        inputArea.updateLayoutParams<ViewGroup.LayoutParams> {
            height = ViewGroup.LayoutParams.WRAP_CONTENT
        }
        view.updateLayoutParams<ViewGroup.LayoutParams> {
            height = ViewGroup.LayoutParams.WRAP_CONTENT
        }
    }

    override fun onConfigureWindow(
        win: Window,
        isFullscreen: Boolean,
        isCandidatesOnly: Boolean,
    ) {
        // 部分 ROM 在横屏下强制全屏提取模式，这里始终压掉提取区并只留键盘高度，
        // 让焦点屏（无论上屏还是下屏）都能通过 insets 让位而不是被整屏覆盖
        win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setExtractViewShown(false)
    }

    override fun onUpdateExtractingVisibility(ei: EditorInfo?) {
        setExtractViewShown(false)
    }

    override fun onStartInput(
        attribute: EditorInfo,
        restarting: Boolean,
    ) {
        composingText = ""
        Timber.d("onStartInput: restarting=$restarting")
        lastEditorInfo = attribute
        val isNullType = attribute.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_NULL
        postRimeJob {
            if (restarting) {
                // when input restarts in the same editor, clear previous composition
                clearComposition()
            }
            setNullInputType(isNullType)
        }
        if (SecondaryDisplay.find(this) != null) {
            if (shouldUseSecondaryPresentation()) {
                ensureSecondaryPresentation(restarting, startInput = true)
            } else {
                // 输入框在下屏：撤掉 Presentation，普通 IME 窗口接管
                dismissPresentation()
                val scope = themeScope
                if (scope != null && inputView?.parent == null) {
                    replaceInputViews(scope)
                }
            }
            // 键盘没有真正展示时不需要做落屏校正
            if (inputShowRequested) scheduleModeVerification()
        }
    }

    private val inlineSuggestions by prefs.general.inlineSuggestions

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (!inlineSuggestions || !inputDeviceManager.useVirtualKeyboard) return null
        val colors = themeScope?.colors ?: return null
        return InlineSuggestions.createRequest(this, colors)
    }

    override fun onShowInputRequested(
        flags: Int,
        configChange: Boolean,
    ): Boolean {
        val shouldShow = super.onShowInputRequested(flags, configChange)
        if (shouldShow) inputShowRequested = true
        Timber.d("onShowInputRequested: flags=$flags shouldShow=$shouldShow")
        return shouldShow
    }

    override fun onWindowShown() {
        super.onWindowShown()
        inputShowRequested = true
    }

    @SuppressLint("NewApi")
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (!inputDeviceManager.useVirtualKeyboard) return false
        return inputView?.handleInlineSuggestions(response) == true
    }

    override fun onStartInputView(
        attribute: EditorInfo,
        restarting: Boolean,
    ) {
        Timber.d("onStartInputView: restarting=$restarting")
        inputShowRequested = true
        ColorManager.onSystemNightModeChange(resources.configuration.isNightMode())
        InputFeedbackManager.startInput()
        postRimeJob {
            updateRimeOption(this)
        }
        val (useVirtualKeyboard, useCandidatesView) =
            inputDeviceManager.evaluateOnStartInputView(attribute, this)
        val usePresentation = shouldUseSecondaryPresentation()
        setExtractViewShown(false)
        if (!usePresentation) {
            dismissPresentation()
        }
        if (!usePresentation && useVirtualKeyboard) {
            val scope = themeScope
            if (scope != null && inputView?.parent == null) {
                // 模式切换后 InputView 可能缺失（旧视图随 Presentation 销毁）
                replaceInputViews(scope)
            }
            inputView?.startInput(attribute, restarting)
        }
        if (usePresentation) {
            setExtractViewShown(false)
            ensureSecondaryPresentation(restarting, startInput = presentation == null)
        }
        // 窗口挂到屏幕上之后再校正一次模式（多屏定位兜底）
        scheduleModeVerification()
        if (useCandidatesView) {
            if (currentInputConnection?.monitorCursorAnchor() != true) {
                if (!decorLocationUpdated) {
                    updateDecorLocation()
                }
                // anchor CandidatesView to bottom-left corner in case InputConnection does not
                // support monitoring CursorAnchorInfo
                candidatesView?.updateCursorAnchor(contentSize)
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        Timber.d("onFinishInputView: finishingInput=$finishingInput")
        decorLocationUpdated = false
        inputView?.dismissCandidateActionMenu()
        candidatesView?.dismissCandidateActionMenu()
        inputDeviceManager.onFinishInputView()
        currentInputConnection?.apply {
            finishComposingText()
            monitorCursorAnchor(false)
        }
        composingText = ""
        postRimeJob {
            clearComposition()
        }
        InputFeedbackManager.finishInput()
        clearInputSession()
        hideSecondaryPresentation()
    }

    override fun onFinishInput() {
        clearInputSession()
        hideSecondaryPresentation()
        super.onFinishInput()
    }

    fun commitText(text: String) {
        val ic = currentInputConnection ?: return

        // when composing text equals commit content, finish composing text as-is
        if (composingText.isNotEmpty() && composingText == text) {
            ic.finishComposingText()
        } else {
            ic.commitText(text, 1)
        }
        lastCommittedText = text
        composingText = ""
        InputFeedbackManager.textCommitSpeak(text)
    }

    /**
     * Constructs a meta state integer flag which can be used for setting the `metaState` field when sending a KeyEvent
     * to the input connection. If this method is called without a meta modifier set to true, the default value `0` is
     * returned.
     *
     * @param ctrl Set to true to enable the CTRL meta modifier. Defaults to false.
     * @param alt Set to true to enable the ALT meta modifier. Defaults to false.
     * @param shift Set to true to enable the SHIFT meta modifier. Defaults to false.
     *
     * @return An integer containing all meta flags passed and formatted for use in a [KeyEvent].
     */
    fun meta(
        alt: Boolean = false,
        ctrl: Boolean = false,
        shift: Boolean = false,
        meta: Boolean = false,
        sym: Boolean = false,
    ): Int {
        var metaState = 0
        if (alt) metaState = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if (ctrl) metaState = metaState or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (shift) metaState = metaState or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (meta) metaState = metaState or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        if (sym) metaState = metaState or KeyEvent.META_SYM_ON
        return metaState
    }

    private fun sendDownKeyEvent(
        eventTime: Long,
        keyEventCode: Int,
        metaState: Int = 0,
    ): Boolean {
        val ic = currentInputConnection ?: return false
        return ic.sendKeyEvent(
            KeyEvent(
                eventTime,
                eventTime,
                KeyEvent.ACTION_DOWN,
                keyEventCode,
                0,
                metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
                InputDevice.SOURCE_KEYBOARD,
            ),
        )
    }

    private fun sendUpKeyEvent(
        eventTime: Long,
        keyEventCode: Int,
        metaState: Int = 0,
    ): Boolean {
        val ic = currentInputConnection ?: return false
        return ic.sendKeyEvent(
            KeyEvent(
                eventTime,
                SystemClock.uptimeMillis(),
                KeyEvent.ACTION_UP,
                keyEventCode,
                0,
                metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
                InputDevice.SOURCE_KEYBOARD,
            ),
        )
    }

    /**
     * Same as [InputMethodService.sendDownUpKeyEvents] but also allows to set meta state.
     *
     * @param keyEventCode The key code to send, use a key code defined in Android's [KeyEvent].
     * @param metaState Flags indicating which meta keys are currently pressed.
     *
     * @return True on success, false if an error occurred or the input connection is invalid.
     */
    fun sendDownUpKeyEvent(
        keyEventCode: Int,
        metaState: Int = meta(),
    ): Boolean {
        val eventTime = SystemClock.uptimeMillis()
        if (metaState and KeyEvent.META_ALT_ON != 0) {
            sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_ALT_LEFT)
        }
        if (metaState and KeyEvent.META_CTRL_ON != 0) {
            sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_CTRL_LEFT)
        }
        if (metaState and KeyEvent.META_SHIFT_ON != 0) {
            sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_SHIFT_LEFT)
        }
        if (metaState and KeyEvent.META_META_ON != 0) {
            sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_META_LEFT)
        }
        if (metaState and KeyEvent.META_SYM_ON != 0) {
            sendDownKeyEvent(eventTime, KeyEvent.KEYCODE_SYM)
        }
        sendDownKeyEvent(eventTime, keyEventCode, metaState)
        sendUpKeyEvent(eventTime, keyEventCode, metaState)
        if (metaState and KeyEvent.META_SYM_ON != 0) {
            sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_SYM)
        }
        if (metaState and KeyEvent.META_META_ON != 0) {
            sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_META_LEFT)
        }
        if (metaState and KeyEvent.META_SHIFT_ON != 0) {
            sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_SHIFT_LEFT)
        }
        if (metaState and KeyEvent.META_CTRL_ON != 0) {
            sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_CTRL_LEFT)
        }
        if (metaState and KeyEvent.META_ALT_ON != 0) {
            sendUpKeyEvent(eventTime, KeyEvent.KEYCODE_ALT_LEFT)
        }
        return true
    }

    private fun forwardKeyEvent(event: KeyEvent): Boolean {
        val keyVal = KeyValue.fromKeyEvent(event)
        if (keyVal.value != RimeKeyMapping.RimeKey_VoidSymbol) {
            val modifiers = KeyModifiers.fromKeyEvent(event)
            postRimeJob {
                processKey(keyVal, modifiers, isVirtual = false)
            }
            return true
        }
        Timber.d("Skipped KeyEvent: $event")
        return false
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (inputDeviceManager.evaluateOnKeyDown(event, this)) {
            decorLocationUpdated = false
            forceShowSelf()
        }
        return forwardKeyEvent(event) || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = forwardKeyEvent(event) || super.onKeyUp(keyCode, event)

    // Added in API level 14, deprecated in 29
    // it's needed because editors still use it even on API 36
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onViewClicked(focusChanged: Boolean) {
        super.onViewClicked(focusChanged)
        inputDeviceManager.evaluateOnViewClicked(this)
    }

    @RequiresApi(34)
    override fun onUpdateEditorToolType(toolType: Int) {
        super.onUpdateEditorToolType(toolType)
        inputDeviceManager.evaluateOnUpdateEditorToolType(toolType, this)
    }

    fun switchToPrevIme() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                switchToPreviousInputMethod()
            } else {
                @Suppress("DEPRECATION")
                inputMethodManager.switchToLastInputMethod(window.window!!.attributes.token)
            }
        } catch (e: Exception) {
            Timber.e(e, "Unable to switch to the previous IME.")
            showImePicker()
        }
    }

    fun switchToNextIme() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                switchToNextInputMethod(false)
            } else {
                @Suppress("DEPRECATION")
                inputMethodManager.switchToNextInputMethod(window.window!!.attributes.token, false)
            }
        } catch (e: Exception) {
            Timber.e(e, "Unable to switch to the next IME.")
            showImePicker()
        }
    }

    /**
     * 副屏 Presentation 模式下不用系统输入法选择弹框（它会弹到焦点屏），
     * 改为在下屏弹自绘列表；普通模式仍走系统弹框。
     */
    fun showImePicker() {
        if (presentation?.isShowing == true) {
            showDialog(ImePickerDialog.build(this) { id -> switchToInputMethod(id) })
            return
        }
        inputMethodManager.showInputMethodPicker()
    }

    private fun switchToInputMethod(id: String) {
        val target = inputMethodManager.enabledInputMethodList.firstOrNull { it.id == id } ?: return
        val own = ComponentName(this, TrimeInputMethodService::class.java)
        if (target.component == own) return
        Timber.i("switch IME to $id")
        clearInputSession()
        hideSecondaryPresentation()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                switchInputMethod(id)
            } else {
                @Suppress("DEPRECATION")
                inputMethodManager.setInputMethod(window.window!!.attributes.token, id)
            }
        } catch (e: Exception) {
            Timber.e(e, "Unable to switch IME to $id")
        }
    }

    fun shareText(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val ic = currentInputConnection ?: return false
            val cs = ic.getSelectedText(0)
            if (cs == null) ic.performContextMenuAction(android.R.id.selectAll)
            return ic.performContextMenuAction(android.R.id.shareText)
        }
        return false
    }

    /** 編輯操作 */
    fun hookKeyboard(
        code: Int,
        mask: Int,
    ): Boolean {
        val ic = currentInputConnection ?: return false
        // 没按下 Ctrl 键
        if (mask != KeyEvent.META_CTRL_ON) {
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (prefs.keyboard.hookCtrlZY.getValue()) {
                when (code) {
                    KeyEvent.KEYCODE_Y -> return ic.performContextMenuAction(android.R.id.redo)
                    KeyEvent.KEYCODE_Z -> return ic.performContextMenuAction(android.R.id.undo)
                }
            }
        }

        when (code) {
            KeyEvent.KEYCODE_A -> {
                // 全选
                return if (prefs.keyboard.hookCtrlA.getValue()) {
                    ic.performContextMenuAction(android.R.id.selectAll)
                } else {
                    false
                }
            }

            KeyEvent.KEYCODE_X -> {
                // 剪切
                if (prefs.keyboard.hookCtrlCV.getValue()) {
                    val etr = ExtractedTextRequest()
                    etr.token = 0
                    val et = ic.getExtractedText(etr, 0)
                    if (et != null) {
                        if (et.selectionStart != et.selectionEnd) return ic.performContextMenuAction(android.R.id.cut)
                    }
                }
                Timber.w("hookKeyboard cut fail")
                return false
            }

            KeyEvent.KEYCODE_C -> {
                // 复制
                if (prefs.keyboard.hookCtrlCV.getValue()) {
                    val etr = ExtractedTextRequest()
                    etr.token = 0
                    val et = ic.getExtractedText(etr, 0)
                    if (et != null) {
                        if (et.selectionStart != et.selectionEnd) {
                            ic.performContextMenuAction(android.R.id.copy).also { result ->
                                if (result) {
                                    clearTextSelection()
                                }
                                return result
                            }
                        }
                    }
                }
                Timber.w("hookKeyboard copy fail")
                return false
            }

            KeyEvent.KEYCODE_V -> {
                // 粘贴
                if (prefs.keyboard.hookCtrlCV.getValue()) {
                    val etr = ExtractedTextRequest()
                    etr.token = 0
                    val et = ic.getExtractedText(etr, 0)
                    if (et == null) {
                        Timber.d("hookKeyboard paste, et == null, try commitText")
                        val clipboardText = clipboardManager.primaryClip?.getItemAt(0)?.coerceToText(this)
                        if (ic.commitText(clipboardText, 1)) {
                            return true
                        }
                    } else if (ic.performContextMenuAction(android.R.id.paste)) {
                        return true
                    }
                    Timber.w("hookKeyboard paste fail")
                }
                return false
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (prefs.keyboard.hookCtrlLR.getValue()) {
                    val etr = ExtractedTextRequest()
                    etr.token = 0
                    val et = ic.getExtractedText(etr, 0)
                    if (et != null) {
                        val moveTo = et.text.findSectionFrom(et.startOffset + et.selectionEnd)
                        ic.setSelection(moveTo, moveTo)
                        return true
                    }
                }
            }

            KeyEvent.KEYCODE_DPAD_LEFT ->
                if (prefs.keyboard.hookCtrlLR.getValue()) {
                    val etr = ExtractedTextRequest()
                    etr.token = 0
                    val et = ic.getExtractedText(etr, 0)
                    if (et != null) {
                        val moveTo = et.text.findSectionFrom(et.startOffset + et.selectionStart, true)
                        ic.setSelection(moveTo, moveTo)
                        return true
                    }
                }
        }
        return false
    }

    fun clearTextSelection() {
        val ic = currentInputConnection ?: return
        val etr = ExtractedTextRequest().apply { token = 0 }
        val et = currentInputConnection.getExtractedText(etr, 0)
        et?.let {
            if (it.selectionStart != it.selectionEnd) {
                ic.setSelection(it.selectionEnd, it.selectionEnd)
            }
        }
    }

    /**
     * 提取式全屏编辑（横屏下系统会强制开启）时，屏幕上可见的输入框是输入法自己的
     * 提取框，只有写进输入连接的组合串才会显示出来。行内预编辑偏好为关闭时，
     * 用拼音串兜底，避免打字后框里迟迟没有反馈。
     */
    private fun resolveInlinePreedit(inline: String): String {
        if (inline.isNotEmpty()) return stripPreeditCaret(inline)
        // 本 ROM 横屏会强制全屏，但副屏模式已隐藏提取框，不应把组合串写进焦点屏输入框
        if (!isFullscreenMode || !isExtractViewShown) return ""
        val info = lastEditorInfo ?: return ""
        if (info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_NULL) return ""
        return stripPreeditCaret(rime.run { compositionCached.preedit } ?: "")
    }

    private fun stripPreeditCaret(text: String): String = text.replace("\u2038", "")

    internal fun updateComposingText(text: String) {
        val ic = currentInputConnection ?: return
        val cleanText = stripPreeditCaret(text)
        ic.beginBatchEdit()
        if (composingText.isNotEmpty() || cleanText.isNotEmpty()) {
            if (!ic.getSelectedText(0).isNullOrEmpty()) {
                ic.deleteSurroundingText(1, 0)
            }
            ic.setComposingText(cleanText, 1)
            if (cleanText.isEmpty()) {
                ic.finishComposingText()
            }
        }
        composingText = cleanText
        ic.endBatchEdit()
    }

    fun getActiveText(type: Int): String {
        val rimeComposition = rime.run { compositionCached }
        val selected = currentInputConnection?.getSelectedText(0)?.toString()
        val commitPreview = rimeComposition.commitTextPreview
        val preedit = rimeComposition.preedit.orEmpty().replace("\u2038", "")
        val beforeCursor = getTextAroundCursor(1024, before = true) ?: ""
        val afterCursor = getTextAroundCursor(before = false) ?: ""
        val lastCommitted = lastCommittedText

        return sequenceOf(
            when (type) {
                2 -> preedit
                3 -> selected
                4 -> beforeCursor
                1 -> lastCommitted
                else -> null
            },
            commitPreview,
            selected,
            lastCommitted,
            beforeCursor,
            afterCursor,
        )
            .firstOrNull { it?.isNotEmpty() == true } ?: ""
    }

    private fun getTextAroundCursor(
        initialStep: Int = 1024,
        before: Boolean,
    ): String? {
        val ic = currentInputConnection ?: return null
        var step = initialStep
        while (true) {
            val text = (if (before) ic.getTextBeforeCursor(step, 0) else ic.getTextAfterCursor(step, 0)) ?: return ""
            if (text.length < step) return text.toString()
            step *= 2
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    private var showingDialog: Dialog? = null

    fun showDialog(dialog: Dialog) {
        showingDialog?.dismiss()
        // 键盘在副屏 Presentation 里时，对话框必须挂到该窗口，否则 token 无效
        val targetToken =
            presentation?.takeIf { it.isShowing }?.windowToken
                ?: decorView.windowToken
        dialog.window?.also {
            it.attributes.apply {
                token = targetToken
                type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
            }
            it.addFlags(
                // 对话框在副屏抢焦点会让 IMMS 关闭输入会话，改为不可获焦、可触摸
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            )
            it.setDimAmount(styledFloat(android.R.attr.backgroundDimAmount))
        }
        dialog.setOnDismissListener {
            showingDialog = null
        }
        dialog.show()
        showingDialog = dialog
    }
}

/**
 * A virtual Return carrying shift, control, alt, or meta is a key chord and is
 * forwarded with the modifier keys. Caps Lock or Num Lock alone is not.
 */
internal fun KeyModifiers.isReturnChord(): Boolean = shift || ctrl || alt || meta
