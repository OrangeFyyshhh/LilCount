package com.orangefish.lilcount.ui

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import org.json.JSONObject

/**
 * 账本页音效 / 震动（0.40 audio.key/coin/thud + haptic）。
 * 开关来自数据快照的 prefs（sound / haptic，Boolean 或 "true"/"false"，缺省 true）。
 */
object LedgerFx {
    @Volatile private var sound = true
    @Volatile private var haptic = true
    private var generator: ToneGenerator? = null
    private val main = Handler(Looper.getMainLooper())

    fun updatePrefs(prefsJson: String?) {
        if (prefsJson.isNullOrBlank()) return
        val o = try {
            JSONObject(prefsJson)
        } catch (_: Throwable) {
            null
        } ?: return
        sound = readBool(o, "sound")
        haptic = readBool(o, "haptic")
    }

    /** 清空数据 / 测试复位：回到默认全开。 */
    fun resetPrefs() {
        sound = true
        haptic = true
    }

    private fun readBool(o: JSONObject, key: String): Boolean {
        if (!o.has(key) || o.isNull(key)) return true
        return when (val v = o.opt(key)) {
            is Boolean -> v
            is String -> when {
                v.equals("false", ignoreCase = true) || v == "0" -> false
                v.equals("true", ignoreCase = true) || v == "1" -> true
                else -> true
            }
            is Number -> v.toDouble() != 0.0
            else -> true
        }
    }

    private fun tone(type: Int, ms: Int): Boolean {
        val tg = try {
            generator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 30).also { generator = it }
        } catch (_: Throwable) {
            null
        } ?: return false
        return try {
            tg.startTone(type, ms)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun key() {
        if (!sound) return
        try {
            tone(ToneGenerator.TONE_PROP_BEEP, 50)
        } catch (_: Throwable) {
        }
    }

    fun coin() {
        if (!sound) return
        try {
            if (!tone(ToneGenerator.TONE_PROP_BEEP, 60)) return
            main.postDelayed({
                if (!sound) return@postDelayed
                try {
                    tone(ToneGenerator.TONE_PROP_BEEP2, 60)
                } catch (_: Throwable) {
                }
            }, 80L)
        } catch (_: Throwable) {
        }
    }

    fun thud() {
        if (!sound) return
        try {
            tone(ToneGenerator.TONE_PROP_NACK, 120)
        } catch (_: Throwable) {
        }
    }

    fun haptic(view: View, level: Int) {
        if (!haptic) return
        val feedback = when (level) {
            5 -> HapticFeedbackConstants.CLOCK_TICK
            6 -> HapticFeedbackConstants.KEYBOARD_TAP
            8 -> HapticFeedbackConstants.CONTEXT_CLICK
            12, 14 -> HapticFeedbackConstants.LONG_PRESS
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        try {
            view.performHapticFeedback(feedback)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        try {
            generator?.stopTone()
            generator?.release()
        } catch (_: Throwable) {
        }
        generator = null
    }
}
