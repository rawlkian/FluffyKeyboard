/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.soundeffect

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import com.osfans.trime.core.data.DataManager
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.ime.keyboard.InputFeedbackManager
import com.osfans.trime.util.FileUtils
import kotlinx.serialization.decodeFromString
import timber.log.Timber
import java.io.File

object SoundEffectManager {

    /** 随包音效目录（assets 同步到 shared），内置音效放这里。 */
    private val sharedDir: File
        get() = File(DataManager.sharedDataDir, "soundeffect")

    private val userDir: File
        get() {
            val dest = File(DataManager.userDataDir, "soundeffect")
            val old = File(DataManager.userDataDir, "sound")
            return FileUtils.rename(old, dest.name).getOrDefault(dest.also { it.mkdirs() })
        }

    /**
     * Descriptors are standalone files with their own key spelling (`inOrder`,
     * `keyset`), so unlike [com.osfans.trime.data.theme.ThemeYaml] no naming
     * strategy applies and unknown keys are ignored.
     */
    private val yaml = Yaml(
        configuration = YamlConfiguration(
            strictMode = false,
        ),
    )

    private data class LocatedEffect(val dir: File, val effect: SoundEffect)

    private fun listSounds(dir: File): List<LocatedEffect> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith("sound.yaml") }
        return files
            ?.mapNotNull decode@{ f ->
                val effect = try {
                    val result = yaml.decodeFromString<SoundEffect>(f.bufferedReader().readText())
                    if (result.name.isEmpty()) {
                        result.copy(name = f.name.substringBefore("."))
                    } else {
                        result
                    }
                } catch (e: Exception) {
                    Timber.w(e, "Failed to decode sound effect descriptor '${f.absolutePath}'")
                    null
                }
                return@decode effect?.let { LocatedEffect(dir, it) }
            }?.toList() ?: emptyList()
    }

    /** 随包音效在前；用户目录里的同名音效覆盖随包版本。 */
    private fun locateEffects(): List<LocatedEffect> {
        val merged = LinkedHashMap<String, LocatedEffect>()
        listSounds(sharedDir).forEach { merged[it.effect.name] = it }
        listSounds(userDir).forEach { merged[it.effect.name] = it }
        return merged.values.toList()
    }

    private var active: LocatedEffect? = null

    private var soundEffectPref by AppPrefs.defaultInstance().keyboard.customSoundEffect

    fun switchEffect(name: String) {
        val effect = locateEffects().find { it.effect.name == name }
        if (effect == null) {
            Timber.w("Unknown sound effect '$name'")
            return
        }
        active = effect
        soundEffectPref = name
        InputFeedbackManager.reloadSoundEffects()
    }

    fun init() {
        val located = locateEffects()
        // 名字为空或音效已被删除时回落到第一个可用音效；选中项写回偏好，
        // 设置页的摘要和选择对话框才能显示当前音效
        val effect = located.find { it.effect.name == soundEffectPref } ?: located.firstOrNull()
        active = effect
        if (effect != null) {
            soundEffectPref = effect.effect.name
        }
    }

    val activeSoundEffect: SoundEffect?
        get() = active?.effect

    val activeAudioPaths: List<String>
        get() {
            return active?.let { located ->
                val subPath = located.effect.folder
                val base = located.dir.resolve(subPath)
                located.effect.sound.map { base.resolve(it).path }
            } ?: listOf()
        }

    fun getAllSoundEffects(): List<SoundEffect> = locateEffects().map { it.effect }
}
