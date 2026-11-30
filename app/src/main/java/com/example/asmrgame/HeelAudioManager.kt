package com.example.asmrgame

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Modular SoundPool-based audio and haptics manager for Level 4 (Heel Repair).
 * Manages looping tool drag sounds and one-shot interaction effects.
 */
class HeelAudioManager(context: Context) {

    private val appContext = context.applicationContext

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    } catch (_: Throwable) {
        null
    }

    var isSoundEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) stopActiveToolSound()
        }

    var isVibrationEnabled: Boolean = true

    // Sound IDs
    private val sfxScraperId = loadSound(R.raw.sfx_foot_scraper)
    private val sfxPumiceId = loadSound(R.raw.sfx_pumice_stone)
    private val sfxMaskId = loadSound(R.raw.sfx_foot_mask)
    private val sfxLotionId = loadSound(R.raw.sfx_lotion)
    private val sfxToolSelectId = loadSound(R.raw.sfx_tool_select)
    private val sfxStepCompleteId = loadSound(R.raw.sfx_step_complete)

    // Active looping stream ID
    private var activeStreamId: Int = 0
    private var activeToolType: HeelToolType? = null

    private fun loadSound(resId: Int): Int {
        return try {
            soundPool.load(appContext, resId, 1)
        } catch (_: Throwable) {
            0
        }
    }

    fun playToolSelect() {
        if (!isSoundEnabled) return
        soundPool.play(sfxToolSelectId, 0.85f, 0.85f, 1, 0, 1.0f)
        vibrateLight(30)
    }

    fun playStepComplete() {
        stopActiveToolSound()
        if (!isSoundEnabled) return
        soundPool.play(sfxStepCompleteId, 0.95f, 0.95f, 2, 0, 1.0f)
        vibrateSuccess()
    }

    fun playMaskWrapSound() {
        if (!isSoundEnabled) return
        soundPool.play(sfxMaskId, 0.90f, 0.90f, 2, 0, 1.0f)
        vibrateMedium(50)
    }

    fun startToolSound(tool: HeelToolType) {
        if (!isSoundEnabled) return
        if (activeToolType == tool && activeStreamId != 0) return

        stopActiveToolSound()
        activeToolType = tool

        val soundId = when (tool) {
            HeelToolType.FOOT_SCRAPER -> sfxScraperId
            HeelToolType.PUMICE_STONE -> sfxPumiceId
            HeelToolType.LOTION -> sfxLotionId
            HeelToolType.FOOT_MASK -> return // One-shot handled by playMaskWrapSound
        }

        if (soundId != 0) {
            activeStreamId = soundPool.play(soundId, 0.80f, 0.80f, 1, -1, 1.0f)
        }
    }

    fun stopActiveToolSound() {
        if (activeStreamId != 0) {
            soundPool.stop(activeStreamId)
            activeStreamId = 0
        }
        activeToolType = null
    }

    fun triggerScrapeHaptic() {
        if (!isVibrationEnabled) return
        vibrateLight(20)
    }

    fun triggerPumiceHaptic() {
        if (!isVibrationEnabled) return
        vibrateLight(15)
    }

    private fun vibrateLight(durationMs: Long) {
        if (!isVibrationEnabled || vibrator == null || !vibrator.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, 70))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Throwable) {}
    }

    private fun vibrateMedium(durationMs: Long) {
        if (!isVibrationEnabled || vibrator == null || !vibrator.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, 140))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Throwable) {}
    }

    private fun vibrateSuccess() {
        if (!isVibrationEnabled || vibrator == null || !vibrator.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0, 40, 60, 80)
                val amplitudes = intArrayOf(0, 110, 0, 180)
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(120)
            }
        } catch (_: Throwable) {}
    }

    fun release() {
        stopActiveToolSound()
        soundPool.release()
    }
}
