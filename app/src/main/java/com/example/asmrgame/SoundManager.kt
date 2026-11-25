package com.example.asmrgame

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

enum class ToolSoundType {
    WIPE,
    GRIND,
    CREAM,
    PEEL,
    FILE,
    BUFF,
    SPONGE
}

enum class MusicTrackType {
    NONE,
    MENU,
    GAMEPLAY
}

/**
 * Procedural + WAV-backed ASMR sound, background music, and haptic generator.
 * Tracks active tool playback so sounds play strictly while working on a valid target,
 * never overlap, and stop immediately on finger lift, off-target drag, completion, pause, or exit.
 * Background music loops seamlessly with only one track playing at a time and respects Music toggle.
 */
class SoundManager(context: Context) {

    private val appContext = context.applicationContext
    private val toolExecutor = Executors.newSingleThreadExecutor()
    private val sfxExecutor = Executors.newSingleThreadExecutor()
    private val reactionExecutor = Executors.newSingleThreadExecutor()
    private val clickExecutor = Executors.newSingleThreadExecutor()
    private val musicExecutor = Executors.newSingleThreadExecutor()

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
            if (!value) {
                stopAllSounds()
            }
        }

    var isMusicEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                stopMusicTrackOnly()
            } else if (currentMusicTrack != MusicTrackType.NONE && !isMusicPaused) {
                startOrSwitchMusic(currentMusicTrack, forceRestartIfStopped = true)
            }
        }

    var isVibrationEnabled: Boolean = true

    private var lastVibeTime = 0L

    private val trackLock = Any()
    private val musicLock = Any()
    private val toolGen = AtomicInteger(0)
    private val sfxGen = AtomicInteger(0)
    private val reactionGen = AtomicInteger(0)
    private val clickGen = AtomicInteger(0)
    private val musicGen = AtomicInteger(0)

    private var activeToolTrack: AudioTrack? = null
    private var activeSfxTrack: AudioTrack? = null
    private var activeReactionTrack: AudioTrack? = null
    private var activeClickTrack: AudioTrack? = null
    private var activeMusicTrack: AudioTrack? = null

    @Volatile
    var activeToolSound: ToolSoundType? = null
        private set

    val isToolSoundPlaying: Boolean
        get() = activeToolSound != null

    // Music observable state for deterministic verification
    @Volatile
    var currentMusicTrack: MusicTrackType = MusicTrackType.NONE
        private set

    @Volatile
    var isMusicPlaying: Boolean = false
        private set

    @Volatile
    var isMusicPaused: Boolean = false
        private set

    @Volatile
    var isMusicLooping: Boolean = false
        private set

    val musicVolume: Float = 0.24f

    var musicStartCount: Int = 0
        private set
    var musicSwitchCount: Int = 0
        private set

    // Observable counters for deterministic testing of sound start/stop/overlap/buzzer behavior
    var toolSoundStartCount: Int = 0
        private set
    var toolSoundStopCount: Int = 0
        private set
    var buzzerPlayCount: Int = 0
        private set
    var pluckPlayCount: Int = 0
        private set
    var creamDispensePlayCount: Int = 0
        private set
    var buttonClickPlayCount: Int = 0
        private set
    var nailPullPlayCount: Int = 0
        private set
    var glassPullPlayCount: Int = 0
        private set
    var popperPinchPlayCount: Int = 0
        private set
    var pimplePopPlayCount: Int = 0
        private set
    var femaleReactionPlayCount: Int = 0
        private set
    var spotGelPlayCount: Int = 0
        private set
    var bandagePressPlayCount: Int = 0
        private set

    // Pre-rendered seamless loopable buffers (~0.36s at 22050 Hz)
    private val wipeLoopBuffer: ShortArray by lazy { generateSeamlessWipeLoop(0.36f, 22050, 0.28f) }
    private val grindLoopBuffer: ShortArray by lazy { generateSeamlessGrinderLoop(0.35f, 22050) }
    private val creamLoopBuffer: ShortArray by lazy { generateSeamlessCreamLoop(0.36f, 22050) }
    private val peelLoopBuffer: ShortArray by lazy { generateSeamlessPeelLoop(0.36f, 22050) }
    private val fileLoopBuffer: ShortArray by lazy { generateSeamlessFileLoop(0.36f, 22050) }
    private val buffLoopBuffer: ShortArray by lazy { generateSeamlessBuffLoop(0.36f, 22050) }

    // One-shot cream dispense WAV (tube_paste_pop.wav, 44100 Hz PCM16)
    private val creamDispenseAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.tube_paste_pop) ?: (22050 to creamLoopBuffer)
    }

    // Sole Rescue WAVs
    private val spongeScrubAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_sponge_wet_scrub) ?: (22050 to wipeLoopBuffer)
    }
    private val buttonClickAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_button_click) ?: (22050 to pluckBuffer)
    }
    private val nailPullAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_nail_pull_and_ah) ?: (22050 to pluckBuffer)
    }
    private val glassPullAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_glass_pull_and_ah) ?: (22050 to pluckBuffer)
    }
    private val popperPinchAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_popper_pinch) ?: (22050 to pluckBuffer)
    }
    private val pimpleWetPopAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_pimple_wet_pop) ?: (22050 to pluckBuffer)
    }
    private val femalePinchAhAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_female_pinch_ah) ?: (22050 to ShortArray(0))
    }
    private val spotGelAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_spot_gel_dab) ?: (22050 to pluckBuffer)
    }
    private val bandagePressAudio: Pair<Int, ShortArray> by lazy {
        loadWavPcm16(R.raw.sr_sfx_bandage_soft_press) ?: (22050 to pluckBuffer)
    }

    private data class StereoWavData(
        val sampleRate: Int,
        val channels: Int,
        val samples: ShortArray
    )

    private val menuMusicAudio: StereoWavData? by lazy {
        loadWavStereoPcm16(R.raw.sr_music_menu_loop)
    }
    private val gameplayMusicAudio: StereoWavData? by lazy {
        loadWavStereoPcm16(R.raw.sr_music_gameplay_loop)
    }

    // One-shot SFX buffers
    private val pluckBuffer: ShortArray by lazy { generatePluckTone(22050) }
    private val buzzerBuffer: ShortArray by lazy { generateBuzzerTone(22050) }
    private val chimeBuffer: ShortArray by lazy { generateChimeArpeggio(22050) }
    private val victoryBuffer: ShortArray by lazy { generateVictoryFanfare(22050) }

    // --- Controlled Tool Sound Playback (Single Instance, Immediate Stop) ---

    fun startCreamDispenseSound() {
        if (!isSoundEnabled) return
        if (activeToolSound == ToolSoundType.CREAM) return

        stopToolSoundInternal(countStop = activeToolSound != null)

        val gen = toolGen.incrementAndGet()
        activeToolSound = ToolSoundType.CREAM
        toolSoundStartCount++
        creamDispensePlayCount++

        try {
            toolExecutor.execute {
                if (toolGen.get() != gen || !isSoundEnabled || activeToolSound != ToolSoundType.CREAM) {
                    return@execute
                }
                var track: AudioTrack? = null
                try {
                    val (sampleRate, buffer) = creamDispenseAudio
                    val minSize = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    val bufferSize = maxOf(buffer.size * 2, minSize)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    track.write(buffer, 0, buffer.size)

                    var shouldStart = false
                    synchronized(trackLock) {
                        if (toolGen.get() == gen && isSoundEnabled && activeToolSound == ToolSoundType.CREAM) {
                            activeToolTrack?.let { prev -> releaseTrackSafely(prev) }
                            activeToolTrack = track
                            shouldStart = true
                        }
                    }

                    if (!shouldStart) {
                        releaseTrackSafely(track)
                        return@execute
                    }

                    track.play()
                    val durationMs = (buffer.size * 1000L) / sampleRate.coerceAtLeast(1)
                    val deadline = System.currentTimeMillis() + durationMs + 30L
                    while (System.currentTimeMillis() < deadline) {
                        if (toolGen.get() != gen || !isSoundEnabled || activeToolSound != ToolSoundType.CREAM) {
                            break
                        }
                        Thread.sleep(15)
                    }

                    var shouldReleaseHere = false
                    synchronized(trackLock) {
                        if (activeToolTrack === track) {
                            activeToolTrack = null
                            shouldReleaseHere = true
                        }
                        if (toolGen.get() == gen && activeToolSound == ToolSoundType.CREAM) {
                            activeToolSound = null
                        }
                    }
                    if (shouldReleaseHere) {
                        releaseTrackSafely(track)
                    }
                } catch (_: Throwable) {
                    track?.let { releaseTrackSafely(it) }
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun startToolSound(type: ToolSoundType) {
        if (type == ToolSoundType.CREAM) {
            startCreamDispenseSound()
            return
        }
        if (!isSoundEnabled) return
        // Prevent overlapping or restarting the same active sound
        if (activeToolSound == type) return

        stopToolSoundInternal(countStop = activeToolSound != null)

        val gen = toolGen.incrementAndGet()
        activeToolSound = type
        toolSoundStartCount++

        val (sampleRate, buffer) = when (type) {
            ToolSoundType.WIPE -> 22050 to wipeLoopBuffer
            ToolSoundType.GRIND -> 22050 to grindLoopBuffer
            ToolSoundType.CREAM -> 22050 to creamLoopBuffer
            ToolSoundType.PEEL -> 22050 to peelLoopBuffer
            ToolSoundType.FILE -> 22050 to fileLoopBuffer
            ToolSoundType.BUFF -> 22050 to buffLoopBuffer
            ToolSoundType.SPONGE -> spongeScrubAudio
        }

        try {
            toolExecutor.execute {
                if (toolGen.get() != gen || !isSoundEnabled || activeToolSound != type) return@execute
                var track: AudioTrack? = null
                try {
                    val minSize = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    val bufferSize = maxOf(buffer.size * 2, minSize)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    track.write(buffer, 0, buffer.size)
                    track.setLoopPoints(0, buffer.size, -1)

                    var shouldStart = false
                    synchronized(trackLock) {
                        if (toolGen.get() == gen && isSoundEnabled && activeToolSound == type) {
                            activeToolTrack?.let { prev -> releaseTrackSafely(prev) }
                            activeToolTrack = track
                            shouldStart = true
                        }
                    }

                    if (shouldStart) {
                        track.play()
                    } else {
                        releaseTrackSafely(track)
                    }
                } catch (_: Throwable) {
                    track?.let { releaseTrackSafely(it) }
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun stopToolSound() {
        stopToolSoundInternal(countStop = activeToolSound != null)
    }

    private fun stopToolSoundInternal(countStop: Boolean) {
        toolGen.incrementAndGet()
        if (activeToolSound != null) {
            activeToolSound = null
            if (countStop) {
                toolSoundStopCount++
            }
        }
        val toStop: AudioTrack?
        synchronized(trackLock) {
            toStop = activeToolTrack
            activeToolTrack = null
        }
        toStop?.let { releaseTrackSafely(it) }
    }

    fun stopAllSounds() {
        stopToolSound()
        sfxGen.incrementAndGet()
        reactionGen.incrementAndGet()
        val sfxToStop: AudioTrack?
        val reactToStop: AudioTrack?
        synchronized(trackLock) {
            sfxToStop = activeSfxTrack
            activeSfxTrack = null
            reactToStop = activeReactionTrack
            activeReactionTrack = null
        }
        sfxToStop?.let { releaseTrackSafely(it) }
        reactToStop?.let { releaseTrackSafely(it) }
    }

    // --- Background Music Loop Engine (Single Active Track, Quiet Mix) ---

    fun playMenuMusic() {
        startOrSwitchMusic(MusicTrackType.MENU)
    }

    fun playGameplayMusic() {
        startOrSwitchMusic(MusicTrackType.GAMEPLAY)
    }

    private fun startOrSwitchMusic(target: MusicTrackType, forceRestartIfStopped: Boolean = false) {
        if (target == MusicTrackType.NONE) {
            stopMusic()
            return
        }
        val prevTrack = currentMusicTrack
        if (prevTrack == target && !forceRestartIfStopped) {
            if (!isMusicPaused && (isMusicPlaying || !isMusicEnabled)) {
                return
            }
        }

        if (prevTrack != MusicTrackType.NONE && prevTrack != target) {
            musicSwitchCount++
        }

        stopMusicTrackOnly()
        currentMusicTrack = target
        isMusicPaused = false
        isMusicLooping = true

        if (!isMusicEnabled) {
            isMusicPlaying = false
            return
        }

        val gen = musicGen.incrementAndGet()
        musicStartCount++
        isMusicPlaying = true

        try {
            musicExecutor.execute {
                if (musicGen.get() != gen || !isMusicEnabled || isMusicPaused || currentMusicTrack != target) {
                    return@execute
                }
                val wav = when (target) {
                    MusicTrackType.MENU -> menuMusicAudio
                    MusicTrackType.GAMEPLAY -> gameplayMusicAudio
                    MusicTrackType.NONE -> null
                } ?: return@execute

                var track: AudioTrack? = null
                try {
                    val channelMask = if (wav.channels >= 2) {
                        AudioFormat.CHANNEL_OUT_STEREO
                    } else {
                        AudioFormat.CHANNEL_OUT_MONO
                    }
                    val frameCount = wav.samples.size / wav.channels.coerceAtLeast(1)
                    val minSize = AudioTrack.getMinBufferSize(
                        wav.sampleRate,
                        channelMask,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    val bufferSize = maxOf(wav.samples.size * 2, minSize)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(wav.sampleRate)
                                .setChannelMask(channelMask)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    track.write(wav.samples, 0, wav.samples.size)
                    track.setLoopPoints(0, frameCount, -1)
                    track.setVolume(musicVolume)

                    var shouldStart = false
                    synchronized(musicLock) {
                        if (musicGen.get() == gen &&
                            isMusicEnabled &&
                            !isMusicPaused &&
                            currentMusicTrack == target
                        ) {
                            activeMusicTrack?.let { prev -> releaseTrackSafely(prev) }
                            activeMusicTrack = track
                            shouldStart = true
                        }
                    }

                    if (shouldStart) {
                        track.play()
                    } else {
                        releaseTrackSafely(track)
                    }
                } catch (_: Throwable) {
                    track?.let { releaseTrackSafely(it) }
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun pauseMusic() {
        if (currentMusicTrack == MusicTrackType.NONE) return
        isMusicPaused = true
        isMusicPlaying = false
        synchronized(musicLock) {
            activeMusicTrack?.let { track ->
                try {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun resumeMusic() {
        val target = currentMusicTrack
        if (target == MusicTrackType.NONE) return
        isMusicPaused = false
        if (!isMusicEnabled) {
            isMusicPlaying = false
            return
        }
        var resumedExisting = false
        synchronized(musicLock) {
            val track = activeMusicTrack
            if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                try {
                    track.setVolume(musicVolume)
                    track.play()
                    isMusicPlaying = true
                    resumedExisting = true
                } catch (_: Throwable) {
                }
            }
        }
        if (!resumedExisting) {
            startOrSwitchMusic(target, forceRestartIfStopped = true)
        }
    }

    fun stopMusic() {
        currentMusicTrack = MusicTrackType.NONE
        isMusicPaused = false
        isMusicLooping = false
        stopMusicTrackOnly()
    }

    private fun stopMusicTrackOnly() {
        musicGen.incrementAndGet()
        isMusicPlaying = false
        val toStop: AudioTrack?
        synchronized(musicLock) {
            toStop = activeMusicTrack
            activeMusicTrack = null
        }
        toStop?.let { releaseTrackSafely(it) }
    }

    // --- One-Shot SFX & UI Button Clicks ---

    fun playButtonClick() {
        if (!isSoundEnabled) return
        buttonClickPlayCount++
        val gen = clickGen.incrementAndGet()
        val prevClick: AudioTrack?
        synchronized(trackLock) {
            prevClick = activeClickTrack
            activeClickTrack = null
        }
        prevClick?.let { releaseTrackSafely(it) }

        try {
            clickExecutor.execute {
                if (clickGen.get() != gen || !isSoundEnabled) return@execute
                var track: AudioTrack? = null
                try {
                    val (sampleRate, buffer) = buttonClickAudio
                    val minSize = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    val bufferSize = maxOf(buffer.size * 2, minSize)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    track.write(buffer, 0, buffer.size)

                    var started = false
                    synchronized(trackLock) {
                        if (clickGen.get() == gen && isSoundEnabled) {
                            activeClickTrack = track
                            started = true
                        }
                    }

                    if (!started) {
                        releaseTrackSafely(track)
                        return@execute
                    }

                    track.play()
                    val durationMs = (buffer.size * 1000L) / sampleRate.coerceAtLeast(1)
                    val deadline = System.currentTimeMillis() + durationMs + 30L
                    while (System.currentTimeMillis() < deadline) {
                        if (clickGen.get() != gen || !isSoundEnabled) break
                        Thread.sleep(12)
                    }

                    var shouldReleaseHere = false
                    synchronized(trackLock) {
                        if (activeClickTrack === track) {
                            activeClickTrack = null
                            shouldReleaseHere = true
                        }
                    }
                    if (shouldReleaseHere) {
                        releaseTrackSafely(track)
                    }
                } catch (_: Throwable) {
                    track?.let { releaseTrackSafely(it) }
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun playNailPullSound() {
        if (!isSoundEnabled) return
        nailPullPlayCount++
        val (sr, buf) = nailPullAudio
        playOneShot(buf, sr)
    }

    fun playGlassPullSound() {
        if (!isSoundEnabled) return
        glassPullPlayCount++
        val (sr, buf) = glassPullAudio
        playOneShot(buf, sr)
    }

    fun playPopperPinchSound() {
        if (!isSoundEnabled) return
        popperPinchPlayCount++
        val (sr, buf) = popperPinchAudio
        playOneShot(buf, sr)
    }

    fun playPimplePopAndReaction() {
        if (!isSoundEnabled) return
        pimplePopPlayCount++
        femaleReactionPlayCount++
        val (popSr, popBuf) = pimpleWetPopAudio
        playOneShot(popBuf, popSr)

        val (reactSr, reactBuf) = femalePinchAhAudio
        if (reactBuf.isNotEmpty()) {
            playReactionOneShot(reactBuf, reactSr)
        }
    }

    fun playSpotGelSound() {
        if (!isSoundEnabled) return
        spotGelPlayCount++
        val (sr, buf) = spotGelAudio
        playOneShot(buf, sr)
    }

    fun playBandagePressSound() {
        if (!isSoundEnabled) return
        bandagePressPlayCount++
        val (sr, buf) = bandagePressAudio
        playOneShot(buf, sr)
    }

    fun playPluckSound() {
        pluckPlayCount++
        playOneShot(pluckBuffer, 22050)
    }

    fun playBuzzerSound() {
        stopToolSound()
        buzzerPlayCount++
        playOneShot(buzzerBuffer, 22050)
    }

    fun playChime() {
        playOneShot(chimeBuffer, 22050)
    }

    fun playVictory() {
        stopToolSound()
        playOneShot(victoryBuffer, 22050)
    }

    private fun playReactionOneShot(buffer: ShortArray, sampleRate: Int) {
        if (!isSoundEnabled) return
        val gen = reactionGen.incrementAndGet()
        val prevReact: AudioTrack?
        synchronized(trackLock) {
            prevReact = activeReactionTrack
            activeReactionTrack = null
        }
        prevReact?.let { releaseTrackSafely(it) }

        try {
            reactionExecutor.execute {
                if (reactionGen.get() != gen || !isSoundEnabled) return@execute
                var track: AudioTrack? = null
                try {
                    val minSize = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    val bufferSize = maxOf(buffer.size * 2, minSize)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    track.write(buffer, 0, buffer.size)

                    var started = false
                    synchronized(trackLock) {
                        if (reactionGen.get() == gen && isSoundEnabled) {
                            activeReactionTrack = track
                            started = true
                        }
                    }

                    if (!started) {
                        releaseTrackSafely(track)
                        return@execute
                    }

                    track.play()
                    val durationMs = (buffer.size * 1000L) / sampleRate.coerceAtLeast(1)
                    val deadline = System.currentTimeMillis() + durationMs + 30L
                    while (System.currentTimeMillis() < deadline) {
                        if (reactionGen.get() != gen || !isSoundEnabled) break
                        Thread.sleep(15)
                    }

                    var shouldReleaseHere = false
                    synchronized(trackLock) {
                        if (activeReactionTrack === track) {
                            activeReactionTrack = null
                            shouldReleaseHere = true
                        }
                    }
                    if (shouldReleaseHere) {
                        releaseTrackSafely(track)
                    }
                } catch (_: Throwable) {
                    track?.let { releaseTrackSafely(it) }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun playOneShot(buffer: ShortArray, sampleRate: Int) {
        if (!isSoundEnabled) return
        val gen = sfxGen.incrementAndGet()

        val prevSfx: AudioTrack?
        synchronized(trackLock) {
            prevSfx = activeSfxTrack
            activeSfxTrack = null
        }
        prevSfx?.let { releaseTrackSafely(it) }

        try {
            sfxExecutor.execute {
                if (sfxGen.get() != gen || !isSoundEnabled) return@execute
                var track: AudioTrack? = null
                try {
                    val minSize = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    val bufferSize = maxOf(buffer.size * 2, minSize)
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    track.write(buffer, 0, buffer.size)

                    var started = false
                    synchronized(trackLock) {
                        if (sfxGen.get() == gen && isSoundEnabled) {
                            activeSfxTrack = track
                            started = true
                        }
                    }

                    if (!started) {
                        releaseTrackSafely(track)
                        return@execute
                    }

                    track.play()
                    val durationMs = (buffer.size * 1000L) / sampleRate
                    val deadline = System.currentTimeMillis() + durationMs + 30
                    while (System.currentTimeMillis() < deadline) {
                        if (sfxGen.get() != gen || !isSoundEnabled) break
                        Thread.sleep(15)
                    }

                    var shouldReleaseHere = false
                    synchronized(trackLock) {
                        if (activeSfxTrack === track) {
                            activeSfxTrack = null
                            shouldReleaseHere = true
                        }
                    }
                    if (shouldReleaseHere) {
                        releaseTrackSafely(track)
                    }
                } catch (_: Throwable) {
                    track?.let { releaseTrackSafely(it) }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseTrackSafely(track: AudioTrack) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.stop()
        } catch (_: Throwable) {
        }
        try {
            track.release()
        } catch (_: Throwable) {
        }
    }

    // --- Haptic Feedback ---

    fun vibrateTick(intensity: Int = 80) {
        val now = System.currentTimeMillis()
        if (now - lastVibeTime < 55) return
        lastVibeTime = now
        vibrate(20, intensity)
    }

    fun vibrateGrind() {
        val now = System.currentTimeMillis()
        if (now - lastVibeTime < 40) return
        lastVibeTime = now
        vibrate(30, 180)
    }

    fun vibratePop() {
        vibrate(45, 255)
    }

    fun vibrateError() {
        vibrate(75, 220)
    }

    fun vibrateSuccess() {
        vibrate(100, 200)
    }

    private fun vibrate(durationMs: Long, amplitude: Int) {
        if (!isVibrationEnabled) return
        try {
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val clampedAmp = amplitude.coerceIn(1, 255)
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(durationMs, clampedAmp)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(durationMs)
                }
            }
        } catch (_: Throwable) {
        }
    }

    // --- Audio Generators ---

    private fun crossfadeLoopEnds(buffer: ShortArray, fadeSamples: Int = 256): ShortArray {
        val n = buffer.size
        val k = fadeSamples.coerceAtMost(n / 4)
        for (i in 0 until k) {
            val t = i.toFloat() / k
            val startVal = buffer[i].toFloat()
            val endVal = buffer[n - k + i].toFloat()
            val blended = (startVal * t + endVal * (1f - t)).toInt().coerceIn(-32768, 32767).toShort()
            buffer[i] = blended
        }
        return buffer
    }

    private fun generateSeamlessWipeLoop(durationSec: Float, sampleRate: Int, volume: Float): ShortArray {
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        var last = 0f
        for (i in 0 until totalSamples) {
            val white = (Random.nextFloat() * 2f - 1f)
            last += 0.18f * (white - last)
            val mod = 0.85f + 0.15f * sin(2.0 * PI * 4.0 * i / sampleRate).toFloat()
            val sample = (last * mod * volume * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return crossfadeLoopEnds(buffer)
    }

    private fun generateSeamlessGrinderLoop(durationSec: Float, sampleRate: Int): ShortArray {
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val base = sin(2.0 * PI * 240.0 * t)
            val harm = 0.5 * sin(2.0 * PI * 480.0 * t)
            val noise = 0.18 * (Random.nextFloat() * 2f - 1f)
            val sample = ((base + harm + noise) * 0.30 * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return crossfadeLoopEnds(buffer)
    }

    private fun generateSeamlessCreamLoop(durationSec: Float, sampleRate: Int): ShortArray {
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val freq = 500.0 + sin(t * 25.0) * 50.0
            val sample = (sin(2.0 * PI * freq * t) * 0.22 * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return crossfadeLoopEnds(buffer)
    }

    private fun generateSeamlessFileLoop(durationSec: Float, sampleRate: Int): ShortArray {
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        var last = 0f
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val grit = (Random.nextFloat() * 2f - 1f)
            val hp = grit - last * 0.6f
            last = grit
            val strokeMod = 0.7f + 0.3f * sin(2.0 * PI * 6.5 * t).toFloat()
            val sample = (hp * strokeMod * 0.24f * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return crossfadeLoopEnds(buffer)
    }

    private fun generateSeamlessBuffLoop(durationSec: Float, sampleRate: Int): ShortArray {
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        var lp = 0f
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val white = (Random.nextFloat() * 2f - 1f)
            lp += 0.12f * (white - lp)
            val sheen = sin(2.0 * PI * 360.0 * t) * 0.12
            val mod = 0.8f + 0.2f * sin(2.0 * PI * 5.0 * t).toFloat()
            val sample = ((lp * 0.24f + sheen) * mod * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return crossfadeLoopEnds(buffer)
    }

    private fun generateSeamlessPeelLoop(durationSec: Float, sampleRate: Int): ShortArray {
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        var lp = 0f
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val crackle = if (Random.nextFloat() < 0.26f) (Random.nextFloat() * 2f - 1f) * 0.8f else 0f
            val baseNoise = (Random.nextFloat() * 2f - 1f) * 0.22f
            lp += 0.35f * ((crackle + baseNoise) - lp)
            val resonance = sin(2.0 * PI * 520.0 * t) * 0.16
            val sample = ((lp + resonance) * 0.40 * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return crossfadeLoopEnds(buffer)
    }

    private fun generatePluckTone(sampleRate: Int): ShortArray {
        val durationSec = 0.12f
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val progress = i.toFloat() / totalSamples
            val env = (1f - progress) * (1f - progress)
            val freq = 300.0 + 550.0 * (1.0 - progress)
            val angle = 2.0 * PI * freq * (i.toDouble() / sampleRate)
            val sample = (sin(angle) * env * 0.7 * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return buffer
    }

    private fun generateBuzzerTone(sampleRate: Int): ShortArray {
        val durationSec = 0.16f
        val totalSamples = (durationSec * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val progress = i.toFloat() / totalSamples
            val attack = (progress / 0.08f).coerceAtMost(1f)
            val decay = (1f - progress)
            val env = attack * decay
            // Distinct low harsh-buzz harmonics (155Hz + 215Hz + 310Hz)
            val s1 = sin(2.0 * PI * 155.0 * t)
            val s2 = 0.65 * sin(2.0 * PI * 215.0 * t)
            val s3 = 0.45 * sin(2.0 * PI * 310.0 * t)
            val sample = ((s1 + s2 + s3) * 0.25 * env * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return buffer
    }

    private fun generateChimeArpeggio(sampleRate: Int): ShortArray {
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        val noteDuration = 0.08
        val totalDuration = noteDuration * notes.size + 0.2
        val totalSamples = (totalDuration * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var sum = 0.0
            for ((idx, freq) in notes.withIndex()) {
                val noteStart = idx * noteDuration
                if (t >= noteStart) {
                    val noteT = t - noteStart
                    val env = exp(-noteT * 7.0)
                    sum += sin(2.0 * PI * freq * noteT) * env
                }
            }
            val sample = (sum * 0.3 * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return buffer
    }

    private fun generateVictoryFanfare(sampleRate: Int): ShortArray {
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50, 1318.51)
        val noteDur = 0.11
        val totalDuration = noteDur * notes.size + 0.35
        val totalSamples = (totalDuration * sampleRate).toInt()
        val buffer = ShortArray(totalSamples)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            var sum = 0.0
            for ((idx, freq) in notes.withIndex()) {
                val start = idx * noteDur
                if (t >= start) {
                    val dt = t - start
                    val env = exp(-dt * 5.0)
                    sum += (sin(2.0 * PI * freq * dt) + 0.3 * sin(4.0 * PI * freq * dt)) * env
                }
            }
            val sample = (sum * 0.28 * 32767).toInt().coerceIn(-32768, 32767)
            buffer[i] = sample.toShort()
        }
        return buffer
    }

    private fun loadWavPcm16(resId: Int): Pair<Int, ShortArray>? {
        val stereo = loadWavStereoPcm16(resId) ?: return null
        if (stereo.channels <= 1) {
            return stereo.sampleRate to stereo.samples
        }
        val monoCount = stereo.samples.size / stereo.channels
        val out = ShortArray(monoCount)
        for (i in 0 until monoCount) {
            var sum = 0
            for (ch in 0 until stereo.channels) {
                sum += stereo.samples[i * stereo.channels + ch].toInt()
            }
            out[i] = (sum / stereo.channels).coerceIn(-32768, 32767).toShort()
        }
        return stereo.sampleRate to out
    }

    private fun loadWavStereoPcm16(resId: Int): StereoWavData? {
        return try {
            val bytes = appContext.resources.openRawResource(resId).use { it.readBytes() }
            if (bytes.size < 44) return null
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE"
            ) {
                return null
            }
            var pos = 12
            var sampleRate = 44100
            var channels = 1
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4, Charsets.US_ASCII)
                val chunkSize = (bytes[pos + 4].toInt() and 0xFF) or
                    ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                    ((bytes[pos + 6].toInt() and 0xFF) shl 16) or
                    ((bytes[pos + 7].toInt() and 0xFF) shl 24)
                val contentStart = pos + 8
                if (id == "fmt " && contentStart + 16 <= bytes.size) {
                    channels = (bytes[contentStart + 2].toInt() and 0xFF) or
                        ((bytes[contentStart + 3].toInt() and 0xFF) shl 8)
                    sampleRate = (bytes[contentStart + 4].toInt() and 0xFF) or
                        ((bytes[contentStart + 5].toInt() and 0xFF) shl 8) or
                        ((bytes[contentStart + 6].toInt() and 0xFF) shl 16) or
                        ((bytes[contentStart + 7].toInt() and 0xFF) shl 24)
                    bitsPerSample = (bytes[contentStart + 14].toInt() and 0xFF) or
                        ((bytes[contentStart + 15].toInt() and 0xFF) shl 8)
                } else if (id == "data") {
                    dataOffset = contentStart
                    dataSize = chunkSize.coerceIn(0, bytes.size - contentStart)
                    break
                }
                if (chunkSize < 0) break
                pos = contentStart + chunkSize + (chunkSize and 1)
            }
            if (dataOffset < 0 || bitsPerSample != 16 || sampleRate <= 0 || channels <= 0) return null
            val totalSamples = dataSize / 2
            if (totalSamples <= 0) return null
            val out = ShortArray(totalSamples)
            for (i in 0 until totalSamples) {
                val idx = dataOffset + i * 2
                val lo = bytes[idx].toInt() and 0xFF
                val hi = bytes[idx + 1].toInt()
                out[i] = ((hi shl 8) or lo).toShort()
            }
            StereoWavData(sampleRate, channels, out)
        } catch (_: Throwable) {
            null
        }
    }

    fun release() {
        stopAllSounds()
        stopMusic()
        clickGen.incrementAndGet()
        val clickToStop: AudioTrack?
        synchronized(trackLock) {
            clickToStop = activeClickTrack
            activeClickTrack = null
        }
        clickToStop?.let { releaseTrackSafely(it) }
        toolExecutor.shutdownNow()
        sfxExecutor.shutdownNow()
        reactionExecutor.shutdownNow()
        clickExecutor.shutdownNow()
        musicExecutor.shutdownNow()
    }
}
