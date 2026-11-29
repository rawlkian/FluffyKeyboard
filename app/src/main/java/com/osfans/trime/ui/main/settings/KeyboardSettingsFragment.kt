/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main.settings

import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegateFragment
import kotlinx.coroutines.launch

class KeyboardSettingsFragment : PreferenceDelegateFragment(AppPrefs.defaultInstance().keyboard) {

    // 双屏固定横屏设备不需要横屏/分格空格、朗读和按键挂钩这类选项
    override fun hiddenPreferenceKeys() = setOf(
        AppPrefs.Keyboard.LANDSCAPE_MODE,
        AppPrefs.Keyboard.SPLIT_SPACE_PERCENT,
        AppPrefs.Keyboard.SPEAK_ON_KEYPRESS,
        AppPrefs.Keyboard.SPEAK_ON_COMMIT,
        AppPrefs.Keyboard.HOOK_CTRL_A,
        AppPrefs.Keyboard.HOOK_CTRL_CV,
        AppPrefs.Keyboard.HOOK_CTRL_LR,
        AppPrefs.Keyboard.HOOK_CTRL_ZY,
        AppPrefs.Keyboard.HOOK_SHIFT_SPACE,
        AppPrefs.Keyboard.HOOK_SHIFT_NUM,
        AppPrefs.Keyboard.HOOK_SHIFT_SYMBOL,
        AppPrefs.Keyboard.HOOK_SHIFT_ARROW,
    )

    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        screen.findPreference<Preference>("custom_sound_effect_name")?.apply {
            summary = AppPrefs.defaultInstance().keyboard.customSoundEffect.getValue()
            setOnPreferenceClickListener {
                lifecycleScope.launch {
                    SoundEffectPickerDialog.build(lifecycleScope, requireContext())
                        .apply {
                            setOnDismissListener {
                                summary = AppPrefs.defaultInstance().keyboard.customSoundEffect.getValue()
                            }
                        }
                        .show()
                }
                true
            }
        }
    }
}
