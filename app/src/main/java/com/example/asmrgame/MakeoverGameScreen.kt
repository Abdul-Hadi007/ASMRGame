package com.example.asmrgame

import android.graphics.PointF
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun MakeoverGameScreen(
    onBackPressed: () -> Unit,
    initialScreen: GameScreen = GameScreen.HOME,
    initialLevel: GameLevel = GameLevel.LEVEL_1,
    debugShowAnchors: Boolean = false,
    previewPeelStage: Int? = null,
    previewToolAtAnchor: Pair<ToolType, PointF>? = null,
    soundManager: SoundManager? = null
) {
    val context = LocalContext.current
    remember {
        SpriteManager.load(context)
        true
    }

    val appAudio = remember(soundManager) { soundManager ?: SoundManager(context) }

    var currentScreen by remember { mutableStateOf(initialScreen) }
    var currentLevel by remember { mutableStateOf(initialLevel) }
    var progressState by remember { mutableStateOf(LevelProgressStorage.load(context)) }
    var soundEnabled by remember { mutableStateOf(true) }
    var musicEnabled by remember { mutableStateOf(true) }
    var vibrationEnabled by remember { mutableStateOf(true) }
    var isGameplayModalBlockingMusic by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(soundEnabled) {
        appAudio.isSoundEnabled = soundEnabled
    }
    LaunchedEffect(musicEnabled) {
        appAudio.isMusicEnabled = musicEnabled
    }
    LaunchedEffect(vibrationEnabled) {
        appAudio.isVibrationEnabled = vibrationEnabled
    }

    // Switch seamlessly between looping menu music and looping gameplay music without restarting on sub-navigation or tool swaps
    LaunchedEffect(currentScreen) {
        if (currentScreen == GameScreen.GAMEPLAY) {
            isGameplayModalBlockingMusic = false
            appAudio.playGameplayMusic()
        } else {
            isGameplayModalBlockingMusic = false
            appAudio.playMenuMusic()
        }
    }

    DisposableEffect(lifecycleOwner, appAudio) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    appAudio.stopAllSounds()
                    appAudio.pauseMusic()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!isGameplayModalBlockingMusic) {
                        appAudio.resumeMusic()
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (soundManager == null) {
                appAudio.release()
            } else {
                appAudio.stopAllSounds()
                appAudio.stopMusic()
            }
        }
    }

    BackHandler {
        when (currentScreen) {
            GameScreen.HOME -> onBackPressed()
            GameScreen.LEVEL_SELECT, GameScreen.SETTINGS -> {
                appAudio.playButtonClick()
                currentScreen = GameScreen.HOME
            }
            GameScreen.GAMEPLAY -> {
                appAudio.playButtonClick()
                currentScreen = GameScreen.HOME
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Shared aqua waves background across all screens
        Image(
            painter = painterResource(id = R.drawable.bg_aqua_waves),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        when (currentScreen) {
            GameScreen.HOME -> HomeScreen(
                onPlayClick = {
                    appAudio.playButtonClick()
                    progressState = LevelProgressStorage.load(context)
                    currentLevel = when {
                        !progressState.isLevel2Unlocked -> GameLevel.LEVEL_1
                        !progressState.isLevel3Unlocked -> GameLevel.LEVEL_2
                        !progressState.isLevel4Unlocked -> GameLevel.LEVEL_3
                        else -> GameLevel.LEVEL_4
                    }
                    currentScreen = GameScreen.GAMEPLAY
                },
                onLevelsClick = {
                    appAudio.playButtonClick()
                    progressState = LevelProgressStorage.load(context)
                    currentScreen = GameScreen.LEVEL_SELECT
                },
                onSettingsClick = {
                    appAudio.playButtonClick()
                    currentScreen = GameScreen.SETTINGS
                }
            )
            GameScreen.LEVEL_SELECT -> LevelSelectScreen(
                progressState = progressState,
                onBack = {
                    appAudio.playButtonClick()
                    currentScreen = GameScreen.HOME
                },
                onPlayLevel1 = {
                    appAudio.playButtonClick()
                    currentLevel = GameLevel.LEVEL_1
                    currentScreen = GameScreen.GAMEPLAY
                },
                onPlayLevel2 = {
                    if (progressState.isLevel2Unlocked) {
                        appAudio.playButtonClick()
                        currentLevel = GameLevel.LEVEL_2
                        currentScreen = GameScreen.GAMEPLAY
                    }
                },
                onPlayLevel3 = {
                    if (progressState.isLevel3Unlocked) {
                        appAudio.playButtonClick()
                        currentLevel = GameLevel.LEVEL_3
                        currentScreen = GameScreen.GAMEPLAY
                    }
                },
                onPlayLevel4 = {
                    if (progressState.isLevel4Unlocked) {
                        appAudio.playButtonClick()
                        currentLevel = GameLevel.LEVEL_4
                        currentScreen = GameScreen.GAMEPLAY
                    }
                }
            )
            GameScreen.SETTINGS -> SettingsScreen(
                soundEnabled = soundEnabled,
                musicEnabled = musicEnabled,
                vibrationEnabled = vibrationEnabled,
                onToggleSound = {
                    val next = !soundEnabled
                    soundEnabled = next
                    appAudio.isSoundEnabled = next
                    if (next) appAudio.playButtonClick()
                },
                onToggleMusic = {
                    appAudio.playButtonClick()
                    musicEnabled = !musicEnabled
                },
                onToggleVibration = {
                    appAudio.playButtonClick()
                    vibrationEnabled = !vibrationEnabled
                },
                onDone = {
                    appAudio.playButtonClick()
                    currentScreen = GameScreen.HOME
                }
            )
            GameScreen.GAMEPLAY -> key(currentLevel) {
                GameplayScreen(
                    level = currentLevel,
                    appAudio = appAudio,
                    soundEnabled = soundEnabled,
                    vibrationEnabled = vibrationEnabled,
                    onToggleSound = {
                        val next = !soundEnabled
                        soundEnabled = next
                        appAudio.isSoundEnabled = next
                        if (next) appAudio.playButtonClick()
                    },
                    onModalMusicBlockChanged = { blocked ->
                        isGameplayModalBlockingMusic = blocked
                    },
                    onLevelCompleted = { completedLevel ->
                        progressState = LevelProgressStorage.markLevelCompleted(
                            context = context,
                            level = completedLevel,
                            stars = 3
                        )
                    },
                    onAdvanceToNextLevel = { nextLevel ->
                        currentLevel = nextLevel
                    },
                    onNavigateHome = {
                        progressState = LevelProgressStorage.load(context)
                        currentScreen = GameScreen.HOME
                    },
                    onNavigateLevels = {
                        progressState = LevelProgressStorage.load(context)
                        currentScreen = GameScreen.LEVEL_SELECT
                    },
                    debugShowAnchors = debugShowAnchors,
                    previewPeelStage = previewPeelStage,
                    previewToolAtAnchor = previewToolAtAnchor
                )
            }
        }
    }
}

// =============================================================
// 1. HOME / TITLE SCREEN (01_home.png)
// =============================================================

@Composable
fun HomeScreen(
    onPlayClick: () -> Unit,
    onLevelsClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Settings button top-right
        Image(
            painter = painterResource(id = R.drawable.btn_nav_settings),
            contentDescription = "Settings",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(56.dp)
                .clickable { onSettingsClick() }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Hanging wooden signboard
            Image(
                painter = painterResource(id = R.drawable.sign_home_logo_with_cords),
                contentDescription = "Fix the Toes",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth(0.90f)
                    .weight(0.28f, fill = false)
            )

            // Central circular hero preview
            Box(
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.play_home_hero_disc),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(0.88f)
                )
                Image(
                    painter = painterResource(id = R.drawable.foot_dirty),
                    contentDescription = "Foot Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxHeight(0.86f)
                )
                Image(
                    painter = painterResource(id = R.drawable.tool_tray_wet_wipe),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = 24.dp, y = (-36).dp)
                        .size(72.dp)
                )
                Image(
                    painter = painterResource(id = R.drawable.tool_tray_nail_grinder),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .offset(x = (-24).dp, y = 12.dp)
                        .size(72.dp)
                )
                Image(
                    painter = painterResource(id = R.drawable.fx_soap_bubble),
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = 26.dp, y = 40.dp)
                        .size(34.dp)
                )
                Image(
                    painter = painterResource(id = R.drawable.fx_golden_sparkle),
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-32).dp, y = 26.dp)
                        .size(32.dp)
                )
            }

            // Play & Levels CTA Buttons
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.btn_play),
                    contentDescription = "Play",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(68.dp)
                        .clickable { onPlayClick() }
                )
                Spacer(modifier = Modifier.height(14.dp))
                Image(
                    painter = painterResource(id = R.drawable.btn_levels),
                    contentDescription = "Levels",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(0.54f)
                        .height(54.dp)
                        .clickable { onLevelsClick() }
                )
            }
        }
    }
}

// =============================================================
// 2. LEVEL SELECT SCREEN (Locked, Level 2 & Level 3 Unlocked States)
// =============================================================

@Composable
fun LevelSelectScreen(
    progressState: LevelProgressState,
    onBack: () -> Unit,
    onPlayLevel1: () -> Unit,
    onPlayLevel2: () -> Unit,
    onPlayLevel3: () -> Unit = {},
    onPlayLevel4: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.btn_nav_back),
                contentDescription = "Back",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(52.dp)
                    .clickable { onBack() }
            )
            Image(
                painter = painterResource(id = R.drawable.sign_levels_title),
                contentDescription = "Select Level",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .height(54.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                !progressState.isLevel2Unlocked -> {
                    // BEFORE LEVEL 1 IS COMPLETED:
                    ExpandedLevelCard(
                        codeLabel = GameLevel.LEVEL_1.codeLabel,
                        title = GameLevel.LEVEL_1.title,
                        subtitle = GameLevel.LEVEL_1.subtitle,
                        earnedStars = progressState.level1Stars,
                        previewLeftOfText = true,
                        previewContent = {
                            Image(
                                painter = painterResource(id = R.drawable.foot_dirty),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(0.82f)
                            )
                        },
                        buttonContent = {
                            Image(
                                painter = painterResource(id = R.drawable.btn_play_level_1),
                                contentDescription = "Play Level 1",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("playLevel1Button")
                                    .clickable { onPlayLevel1() }
                            )
                        }
                    )

                    LockedLevelRow(
                        levelNum = "02",
                        title = GameLevel.LEVEL_2.title,
                        req = "Finish Level 1 to unlock.",
                        rowTag = "lockedLevel2Row"
                    )
                    LockedLevelRow(
                        levelNum = "03",
                        title = GameLevel.LEVEL_3.title,
                        req = "Finish Level 2 to unlock.",
                        rowTag = "lockedLevel3Row"
                    )
                    LockedLevelRow(
                        levelNum = "04",
                        title = GameLevel.LEVEL_4.title,
                        req = "Finish Level 3 to unlock.",
                        rowTag = "lockedLevel4Row"
                    )
                }

                !progressState.isLevel3Unlocked -> {
                    // LEVEL 1 COMPLETED, LEVEL 2 EXPANDED, LEVEL 3 LOCKED:
                    CompletedLevelRow(
                        levelNum = "01",
                        title = GameLevel.LEVEL_1.title,
                        rowTag = "completedLevel1Row",
                        replayTag = "level1ReplayButton",
                        onReplay = onPlayLevel1
                    )

                    ExpandedLevelCard(
                        codeLabel = GameLevel.LEVEL_2.codeLabel,
                        title = GameLevel.LEVEL_2.title,
                        subtitle = GameLevel.LEVEL_2.subtitle,
                        earnedStars = progressState.level2Stars,
                        previewLeftOfText = false,
                        previewContent = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.88f)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.l2_toe_rough_nail),
                                    contentDescription = "Rough Nail Preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.l2_flake_crescent),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = (-22).dp, y = 26.dp)
                                        .size(22.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.l2_tool_tweezers),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 6.dp, y = (-4).dp)
                                        .size(56.dp)
                                )
                            }
                        },
                        buttonContent = {
                            PlayLevelButton(
                                label = "Play Level 2",
                                testTagName = "playLevel2Button",
                                onClick = onPlayLevel2
                            )
                        }
                    )

                    LockedLevelRow(
                        levelNum = "03",
                        title = GameLevel.LEVEL_3.title,
                        req = "Finish Level 2 to unlock.",
                        rowTag = "lockedLevel3Row"
                    )
                    LockedLevelRow(
                        levelNum = "04",
                        title = GameLevel.LEVEL_4.title,
                        req = "Finish Level 3 to unlock.",
                        rowTag = "lockedLevel4Row"
                    )
                }

                !progressState.isLevel4Unlocked -> {
                    // LEVEL 1 & LEVEL 2 COMPLETED, LEVEL 3 — SOLE RESCUE EXPANDED, LEVEL 4 LOCKED:
                    CompletedLevelRow(
                        levelNum = "01",
                        title = GameLevel.LEVEL_1.title,
                        rowTag = "completedLevel1Row",
                        replayTag = "level1ReplayButton",
                        onReplay = onPlayLevel1
                    )
                    CompletedLevelRow(
                        levelNum = "02",
                        title = GameLevel.LEVEL_2.title,
                        rowTag = "completedLevel2Row",
                        replayTag = "level2ReplayButton",
                        onReplay = onPlayLevel2
                    )

                    ExpandedLevelCard(
                        codeLabel = GameLevel.LEVEL_3.codeLabel,
                        title = GameLevel.LEVEL_3.title,
                        subtitle = GameLevel.LEVEL_3.subtitle,
                        earnedStars = progressState.level3Stars,
                        previewLeftOfText = false,
                        previewContent = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.88f)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.sr_sole_clean),
                                    contentDescription = "Sole Rescue Preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxHeight(0.92f)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.sr_flat_head_nail),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = (-14).dp, y = 24.dp)
                                        .size(28.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.sr_pimple_01_ready),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(26.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.sr_glass_shard),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(x = (-10).dp, y = (-26).dp)
                                        .size(22.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.sr_foam_bubbles),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .offset(x = 18.dp, y = 22.dp)
                                        .size(30.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.sr_tool_sponge),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .offset(x = 4.dp, y = 30.dp)
                                        .size(40.dp)
                                )
                            }
                        },
                        buttonContent = {
                            PlayLevelButton(
                                label = "Play Level 3",
                                testTagName = "playLevel3Button",
                                onClick = onPlayLevel3
                            )
                        }
                    )

                    LockedLevelRow(
                        levelNum = "04",
                        title = GameLevel.LEVEL_4.title,
                        req = "Finish Level 3 to unlock.",
                        rowTag = "lockedLevel4Row"
                    )
                }

                else -> {
                    // LEVEL 1, 2, 3 COMPLETED, LEVEL 4 — HEEL REPAIR EXPANDED:
                    CompletedLevelRow(
                        levelNum = "01",
                        title = GameLevel.LEVEL_1.title,
                        rowTag = "completedLevel1Row",
                        replayTag = "level1ReplayButton",
                        onReplay = onPlayLevel1
                    )
                    CompletedLevelRow(
                        levelNum = "02",
                        title = GameLevel.LEVEL_2.title,
                        rowTag = "completedLevel2Row",
                        replayTag = "level2ReplayButton",
                        onReplay = onPlayLevel2
                    )
                    CompletedLevelRow(
                        levelNum = "03",
                        title = GameLevel.LEVEL_3.title,
                        rowTag = "completedLevel3Row",
                        replayTag = "level3ReplayButton",
                        onReplay = onPlayLevel3
                    )

                    ExpandedLevelCard(
                        codeLabel = GameLevel.LEVEL_4.codeLabel,
                        title = GameLevel.LEVEL_4.title,
                        subtitle = GameLevel.LEVEL_4.subtitle,
                        earnedStars = progressState.level4Stars,
                        previewLeftOfText = false,
                        previewContent = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.88f)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.l4_preview_heel),
                                    contentDescription = "Heel Repair Preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        },
                        buttonContent = {
                            PlayLevelButton(
                                label = "Play Level 4",
                                testTagName = "playLevel4Button",
                                onClick = onPlayLevel4
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayLevelButton(
    label: String,
    testTagName: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag(testTagName)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.btn_primary_blank),
            contentDescription = label,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Canvas(modifier = Modifier.size(14.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.15f, size.height * 0.08f)
                    lineTo(size.width * 0.92f, size.height * 0.50f)
                    lineTo(size.width * 0.15f, size.height * 0.92f)
                    close()
                }
                drawPath(path, color = Color(0xFF43301A))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF43301A)
            )
        }
    }
}

@Composable
private fun ExpandedLevelCard(
    codeLabel: String,
    title: String,
    subtitle: String,
    earnedStars: Int,
    previewLeftOfText: Boolean,
    previewContent: @Composable () -> Unit,
    buttonContent: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(990f / 729f)
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_unlocked_level_card),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val previewDisc: @Composable () -> Unit = {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight(0.88f)
                            .aspectRatio(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.play_level_preview_disc),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        previewContent()
                    }
                }

                val infoColumn: @Composable () -> Unit = {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = codeLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF2B6F6D)
                        )
                        Text(
                            text = title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF23393D)
                        )
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = Color(0xFF5C7173),
                            lineHeight = 16.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (i in 0 until 3) {
                                val earned = i < earnedStars
                                Image(
                                    painter = painterResource(
                                        id = if (earned) R.drawable.status_star_earned else R.drawable.status_star_unearned
                                    ),
                                    contentDescription = if (earned) "Earned Star" else "Empty Star",
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                if (previewLeftOfText) {
                    previewDisc()
                    Spacer(modifier = Modifier.width(14.dp))
                    infoColumn()
                } else {
                    infoColumn()
                    Spacer(modifier = Modifier.width(12.dp))
                    previewDisc()
                }
            }

            buttonContent()
        }
    }
}

@Composable
private fun CompletedLevelRow(
    levelNum: String,
    title: String,
    rowTag: String = "completedLevel${levelNum}Row",
    replayTag: String = "level${levelNum}ReplayButton",
    onReplay: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(990f / 303f)
            .testTag(rowTag)
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_unlocked_level_card),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .background(Color(0xFFD2ECE7), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = levelNum,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF3E6364)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF23393D)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_step_completion_check),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Completed",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF4F6B6E)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .testTag(replayTag)
                    .clickable { onReplay() }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Canvas(modifier = Modifier.size(22.dp)) {
                    val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    val color = Color(0xFF3F6566)
                    drawArc(
                        color = color,
                        startAngle = -55f,
                        sweepAngle = 285f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.14f, size.height * 0.14f),
                        size = Size(size.width * 0.72f, size.height * 0.72f),
                        style = stroke
                    )
                    val arrow = Path().apply {
                        moveTo(size.width * 0.24f, size.height * 0.16f)
                        lineTo(size.width * 0.22f, size.height * 0.42f)
                        lineTo(size.width * 0.46f, size.height * 0.34f)
                        close()
                    }
                    drawPath(arrow, color = color)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Replay",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF3F6566)
                )
            }
        }
    }
}

@Composable
private fun LockedLevelRow(
    levelNum: String,
    title: String,
    req: String,
    rowTag: String = ""
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(990f / 303f)
            .let { if (rowTag.isNotEmpty()) it.testTag(rowTag) else it }
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_locked_level_card),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(58.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.frame_locked_level_number_tile),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                Text(
                    text = levelNum,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF7B8E90)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF42595B)
                )
                Text(
                    text = req,
                    fontSize = 12.sp,
                    color = Color(0xFF6B8183)
                )
            }
            Image(
                painter = painterResource(id = R.drawable.ic_lock),
                contentDescription = "Locked",
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

// =============================================================
// 3. SETTINGS SCREEN (07_settings.png)
// =============================================================

@Composable
fun SettingsScreen(
    soundEnabled: Boolean,
    musicEnabled: Boolean,
    vibrationEnabled: Boolean,
    onToggleSound: () -> Unit,
    onToggleMusic: () -> Unit,
    onToggleVibration: () -> Unit,
    onDone: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.btn_nav_back),
                contentDescription = "Back",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(52.dp)
                    .clickable { onDone() }
            )
            Image(
                painter = painterResource(id = R.drawable.sign_settings_title),
                contentDescription = "Settings",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .height(54.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Box(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .aspectRatio(990f / 645f)
        ) {
            Image(
                painter = painterResource(id = R.drawable.frame_settings_panel),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                SettingsToggleRow(label = "Sound Effects", isOn = soundEnabled, onToggle = onToggleSound)
                SettingsToggleRow(label = "Music", isOn = musicEnabled, onToggle = onToggleMusic)
                SettingsToggleRow(label = "Vibration", isOn = vibrationEnabled, onToggle = onToggleVibration)
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Image(
            painter = painterResource(id = R.drawable.btn_done),
            contentDescription = "Done",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth(0.68f)
                .height(60.dp)
                .clickable { onDone() }
        )

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun SettingsToggleRow(label: String, isOn: Boolean, onToggle: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable { onToggle() }
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_settings_row),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF284245)
            )
            Image(
                painter = painterResource(id = if (isOn) R.drawable.status_toggle_on else R.drawable.status_toggle_off),
                contentDescription = if (isOn) "On" else "Off",
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(34.dp)
            )
        }
    }
}

// =============================================================
// 4. GAMEPLAY SCREEN (03_gameplay.png)
// =============================================================

@Composable
fun GameplayScreen(
    level: GameLevel = GameLevel.LEVEL_1,
    appAudio: SoundManager? = null,
    soundEnabled: Boolean,
    vibrationEnabled: Boolean,
    onToggleSound: () -> Unit,
    onModalMusicBlockChanged: (Boolean) -> Unit = {},
    onLevelCompleted: (GameLevel) -> Unit = {},
    onAdvanceToNextLevel: (GameLevel) -> Unit = {},
    onNavigateHome: () -> Unit,
    onNavigateLevels: () -> Unit,
    debugShowAnchors: Boolean = false,
    previewPeelStage: Int? = null,
    previewToolAtAnchor: Pair<ToolType, PointF>? = null
) {
    val context = LocalContext.current
    val effectiveAudio = remember(appAudio) { appAudio ?: SoundManager(context) }

    var makeoverViewRef by remember { mutableStateOf<MakeoverView?>(null) }
    var nailViewRef by remember { mutableStateOf<NailMakeoverView?>(null) }
    var soleViewRef by remember { mutableStateOf<SoleMakeoverView?>(null) }
    var heelViewRef by remember { mutableStateOf<HeelRepairSurfaceView?>(null) }

    var currentStep by remember { mutableStateOf(GameStep.CLEAN_DIRT) }
    var activeTool by remember { mutableStateOf<ToolType?>(null) }

    var currentNailStep by remember { mutableStateOf(NailGameStep.REMOVE_FLAKES) }
    var activeNailTool by remember { mutableStateOf<NailToolType?>(null) }

    var currentSoleStep by remember { mutableStateOf(SoleGameStep.WASH_DIRT) }
    var activeSoleTool by remember { mutableStateOf<SoleToolType?>(null) }

    var currentHeelStep by remember { mutableStateOf(HeelGameStep.SCRAPE_DRY_SKIN) }
    var activeHeelTool by remember { mutableStateOf<HeelToolType?>(null) }

    var stepProgress by remember { mutableFloatStateOf(0f) }

    var secondsLeft by remember(level) { mutableIntStateOf(if (level == GameLevel.LEVEL_4) 180 else 201) }
    var isPaused by remember { mutableStateOf(false) }
    var showAddTimeAnim by remember { mutableStateOf(false) }
    var isHintActive by remember { mutableStateOf(false) }
    var isLevelComplete by remember { mutableStateOf(false) }
    var isTimesUp by remember { mutableStateOf(false) }
    var wrongToolFlashTrigger by remember { mutableIntStateOf(0) }
    val redFlashAlpha = remember { Animatable(0f) }

    fun stopAllLevelSounds() {
        makeoverViewRef?.cancelActiveTouchAndStopSounds()
        nailViewRef?.cancelActiveTouchAndStopSounds()
        soleViewRef?.cancelActiveTouchAndStopSounds()
        heelViewRef?.audioManager?.stopActiveToolSound()
    }

    LaunchedEffect(soundEnabled, vibrationEnabled, makeoverViewRef, nailViewRef, soleViewRef, heelViewRef) {
        effectiveAudio.isSoundEnabled = soundEnabled
        effectiveAudio.isVibrationEnabled = vibrationEnabled
        makeoverViewRef?.soundManager?.isSoundEnabled = soundEnabled
        makeoverViewRef?.soundManager?.isVibrationEnabled = vibrationEnabled
        nailViewRef?.soundManager?.isSoundEnabled = soundEnabled
        nailViewRef?.soundManager?.isVibrationEnabled = vibrationEnabled
        soleViewRef?.soundManager?.isSoundEnabled = soundEnabled
        soleViewRef?.soundManager?.isVibrationEnabled = vibrationEnabled
        heelViewRef?.audioManager?.isSoundEnabled = soundEnabled
        heelViewRef?.audioManager?.isVibrationEnabled = vibrationEnabled
    }

    LaunchedEffect(isPaused, isTimesUp, isLevelComplete) {
        val modalOpen = isPaused || isTimesUp || isLevelComplete
        onModalMusicBlockChanged(modalOpen)
        if (modalOpen) {
            stopAllLevelSounds()
            effectiveAudio.pauseMusic()
        } else {
            effectiveAudio.resumeMusic()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onModalMusicBlockChanged(false)
            stopAllLevelSounds()
        }
    }

    LaunchedEffect(wrongToolFlashTrigger) {
        if (wrongToolFlashTrigger > 0) {
            redFlashAlpha.snapTo(0.36f)
            redFlashAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 200)
            )
        }
    }

    LaunchedEffect(isPaused, isLevelComplete, isTimesUp) {
        while (!isPaused && !isLevelComplete && !isTimesUp && secondsLeft > 0) {
            delay(1000L)
            secondsLeft--
            if (secondsLeft == 0) {
                isTimesUp = true
            }
        }
    }

    LaunchedEffect(isHintActive) {
        if (isHintActive) {
            delay(4000L)
            isHintActive = false
        }
    }

    LaunchedEffect(showAddTimeAnim) {
        if (showAddTimeAnim) {
            delay(1200L)
            showAddTimeAnim = false
        }
    }

    val minutes = secondsLeft / 60
    val secs = secondsLeft % 60
    val formattedTime = String.format(Locale.US, "%02d:%02d", minutes, secs)

    val hintScale = if (isHintActive) {
        val infiniteTransition = rememberInfiniteTransition(label = "hintPulse")
        val animatedScale by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(450, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "hintScale"
        )
        animatedScale
    } else {
        1f
    }

    val bannerTitle = when (level) {
        GameLevel.LEVEL_1 -> currentStep.title
        GameLevel.LEVEL_2 -> currentNailStep.title
        GameLevel.LEVEL_3 -> currentSoleStep.title
        GameLevel.LEVEL_4 -> currentHeelStep.title
    }
    val bannerSubtitle = when (level) {
        GameLevel.LEVEL_1 -> currentStep.subtitle
        GameLevel.LEVEL_2 -> currentNailStep.subtitle
        GameLevel.LEVEL_3 -> currentSoleStep.subtitle
        GameLevel.LEVEL_4 -> currentHeelStep.subtitle
    }
    val bannerStepNumber = when (level) {
        GameLevel.LEVEL_1 -> currentStep.stepNumber
        GameLevel.LEVEL_2 -> currentNailStep.stepNumber
        GameLevel.LEVEL_3 -> currentSoleStep.stepNumber
        GameLevel.LEVEL_4 -> currentHeelStep.stepNumber
    }
    val bannerCompleted = when (level) {
        GameLevel.LEVEL_1 -> currentStep == GameStep.COMPLETED
        GameLevel.LEVEL_2 -> currentNailStep == NailGameStep.COMPLETED
        GameLevel.LEVEL_3 -> currentSoleStep == SoleGameStep.COMPLETED
        GameLevel.LEVEL_4 -> currentHeelStep == HeelGameStep.COMPLETED
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compactMode = maxHeight < 700.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = if (compactMode) 4.dp else 8.dp, bottom = if (compactMode) 6.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- Top Navigation Bar: Back, Wooden Sign, Pause ---
            Row(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.btn_nav_back),
                    contentDescription = "Back",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(if (compactMode) 42.dp else 48.dp)
                        .clickable {
                            effectiveAudio.playButtonClick()
                            isPaused = true
                        }
                )

                when (level) {
                    GameLevel.LEVEL_3 -> {
                        WoodenLevelTitlePlaque(
                            title = "Sole Rescue",
                            compact = compactMode
                        )
                    }
                    GameLevel.LEVEL_4 -> {
                        WoodenLevelTitlePlaque(
                            title = "Heel Repair",
                            compact = compactMode
                        )
                    }
                    else -> {
                        Image(
                            painter = painterResource(id = R.drawable.sign_gameplay_title),
                            contentDescription = "Fix the Toes",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.height(if (compactMode) 42.dp else 48.dp)
                        )
                    }
                }

                Image(
                    painter = painterResource(id = R.drawable.btn_nav_pause),
                    contentDescription = "Pause",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(if (compactMode) 42.dp else 48.dp)
                        .clickable {
                            effectiveAudio.playButtonClick()
                            isPaused = true
                        }
                )
            }

            Spacer(modifier = Modifier.height(if (compactMode) 4.dp else 6.dp))

            // --- Step Task Banner Card ---
            GameplayTaskBanner(
                title = bannerTitle,
                subtitle = bannerSubtitle,
                stepNumber = bannerStepNumber,
                isStepCompleted = bannerCompleted,
                stepProgress = stepProgress,
                timeString = formattedTime,
                isLowTime = secondsLeft < 30,
                showAddTimeAnim = showAddTimeAnim,
                compact = compactMode
            )

            // --- Center Treatment Mat & Interactive Canvas ---
            Box(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
            ) {
                when (level) {
                    GameLevel.LEVEL_1 -> {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                MakeoverView(ctx, effectiveAudio).apply {
                                    this.showAnchorOverlay = debugShowAnchors
                                    this.previewPeelStage = previewPeelStage
                                    this.previewToolAtAnchor = previewToolAtAnchor
                                    this.soundManager.isSoundEnabled = soundEnabled
                                    this.soundManager.isVibrationEnabled = vibrationEnabled
                                    onStepProgressChanged = { step, prog ->
                                        currentStep = step
                                        stepProgress = prog
                                    }
                                    onStepCompletedListener = {
                                        currentStep = this.currentStep
                                        activeTool = null
                                        stepProgress = 0f
                                    }
                                    onToolDeselectRequested = {
                                        activeTool = null
                                    }
                                    onWrongToolFeedback = {
                                        wrongToolFlashTrigger++
                                    }
                                    onLevelCompletedListener = {
                                        onLevelCompleted(GameLevel.LEVEL_1)
                                        isLevelComplete = true
                                    }
                                    makeoverViewRef = this
                                }
                            },
                            update = { view ->
                                view.showAnchorOverlay = debugShowAnchors
                                view.previewPeelStage = previewPeelStage
                                view.previewToolAtAnchor = previewToolAtAnchor
                                makeoverViewRef = view
                            }
                        )
                    }
                    GameLevel.LEVEL_2 -> {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                NailMakeoverView(ctx, effectiveAudio).apply {
                                    this.soundManager.isSoundEnabled = soundEnabled
                                    this.soundManager.isVibrationEnabled = vibrationEnabled
                                    onStepProgressChanged = { step, prog ->
                                        currentNailStep = step
                                        stepProgress = prog
                                    }
                                    onStepCompletedListener = {
                                        currentNailStep = this.currentStep
                                        activeNailTool = null
                                        stepProgress = 0f
                                    }
                                    onToolDeselectRequested = {
                                        activeNailTool = null
                                    }
                                    onWrongToolFeedback = {
                                        wrongToolFlashTrigger++
                                    }
                                    onLevelCompletedListener = {
                                        onLevelCompleted(GameLevel.LEVEL_2)
                                        isLevelComplete = true
                                    }
                                    nailViewRef = this
                                }
                            },
                            update = { view ->
                                nailViewRef = view
                            }
                        )
                    }
                    GameLevel.LEVEL_3 -> {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                SoleMakeoverView(ctx, effectiveAudio).apply {
                                    this.soundManager.isSoundEnabled = soundEnabled
                                    this.soundManager.isVibrationEnabled = vibrationEnabled
                                    onStepProgressChanged = { step, prog ->
                                        currentSoleStep = step
                                        stepProgress = prog
                                    }
                                    onStepCompletedListener = {
                                        currentSoleStep = this.currentStep
                                        activeSoleTool = null
                                        stepProgress = 0f
                                    }
                                    onToolDeselectRequested = {
                                        activeSoleTool = null
                                    }
                                    onWrongToolFeedback = {
                                        wrongToolFlashTrigger++
                                    }
                                    onLevelCompletedListener = {
                                        onLevelCompleted(GameLevel.LEVEL_3)
                                        isLevelComplete = true
                                    }
                                    soleViewRef = this
                                }
                            },
                            update = { view ->
                                soleViewRef = view
                            }
                        )
                    }
                    GameLevel.LEVEL_4 -> {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                HeelRepairSurfaceView(ctx).apply {
                                    this.audioManager.isSoundEnabled = soundEnabled
                                    this.audioManager.isVibrationEnabled = vibrationEnabled
                                    onStepProgressChanged = { step, prog ->
                                        currentHeelStep = step
                                        stepProgress = prog
                                    }
                                    onStepCompletedListener = {
                                        currentHeelStep = this.currentStep
                                        activeHeelTool = null
                                        stepProgress = 0f
                                    }
                                    onLevelCompletedListener = {
                                        onLevelCompleted(GameLevel.LEVEL_4)
                                        isLevelComplete = true
                                    }
                                    heelViewRef = this
                                }
                            },
                            update = { view ->
                                heelViewRef = view
                            },
                            onRelease = { view ->
                                view.release()
                            }
                        )
                    }
                }
            }

            // --- Bottom Tool Tray ---
            when (level) {
                GameLevel.LEVEL_1 -> {
                    GameplayToolTray(
                        selectedTool = activeTool,
                        recommendedTool = currentStep.recommendedTool,
                        isHintActive = isHintActive,
                        hintScale = hintScale,
                        compact = compactMode,
                        onSelectTool = { tool ->
                            effectiveAudio.playButtonClick()
                            if (activeTool == tool) {
                                activeTool = null
                                makeoverViewRef?.selectTool(null)
                            } else {
                                activeTool = tool
                                makeoverViewRef?.selectTool(tool)
                            }
                            if (isHintActive) isHintActive = false
                        }
                    )
                }
                GameLevel.LEVEL_2 -> {
                    NailGameplayToolTray(
                        selectedTool = activeNailTool,
                        recommendedTool = currentNailStep.recommendedTool,
                        isHintActive = isHintActive,
                        hintScale = hintScale,
                        compact = compactMode,
                        onSelectTool = { tool ->
                            effectiveAudio.playButtonClick()
                            if (activeNailTool == tool) {
                                activeNailTool = null
                                nailViewRef?.selectTool(null)
                            } else {
                                activeNailTool = tool
                                nailViewRef?.selectTool(tool)
                            }
                            if (isHintActive) isHintActive = false
                        }
                    )
                }
                GameLevel.LEVEL_3 -> {
                    SoleGameplayToolTray(
                        selectedTool = activeSoleTool,
                        recommendedTool = currentSoleStep.recommendedTool,
                        isHintActive = isHintActive,
                        hintScale = hintScale,
                        compact = compactMode,
                        onArrowClicked = { effectiveAudio.playButtonClick() },
                        onSelectTool = { tool ->
                            effectiveAudio.playButtonClick()
                            if (activeSoleTool == tool) {
                                activeSoleTool = null
                                soleViewRef?.selectTool(null)
                            } else {
                                activeSoleTool = tool
                                soleViewRef?.selectTool(tool)
                            }
                            if (isHintActive) isHintActive = false
                        }
                    )
                }
                GameLevel.LEVEL_4 -> {
                    HeelGameplayToolTray(
                        selectedTool = activeHeelTool,
                        recommendedTool = currentHeelStep.recommendedTool,
                        currentStep = currentHeelStep,
                        isHintActive = isHintActive,
                        hintScale = hintScale,
                        compact = compactMode,
                        onSelectTool = { tool ->
                            effectiveAudio.playButtonClick()
                            if (activeHeelTool == tool) {
                                activeHeelTool = null
                                heelViewRef?.activeTool = null
                            } else {
                                activeHeelTool = tool
                                heelViewRef?.activeTool = tool
                            }
                            if (isHintActive) isHintActive = false
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (compactMode) 6.dp else 8.dp))

            // --- Bottom Action Buttons: Hint & + Time ---
            Row(
                modifier = Modifier
                    .widthIn(max = 540.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.btn_hint),
                    contentDescription = "Hint",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .weight(1f)
                        .height(if (compactMode) 44.dp else 52.dp)
                        .clickable {
                            effectiveAudio.playButtonClick()
                            isHintActive = true
                            when (level) {
                                GameLevel.LEVEL_1 -> makeoverViewRef?.showHint()
                                GameLevel.LEVEL_2 -> nailViewRef?.showHint()
                                GameLevel.LEVEL_3 -> soleViewRef?.showHint()
                                GameLevel.LEVEL_4 -> heelViewRef?.showHint()
                            }
                        }
                )
                Image(
                    painter = painterResource(id = R.drawable.btn_add_time),
                    contentDescription = "+ Time",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .weight(1f)
                        .height(if (compactMode) 44.dp else 52.dp)
                        .clickable {
                            effectiveAudio.playButtonClick()
                            secondsLeft += 30
                            showAddTimeAnim = true
                            effectiveAudio.playChime()
                        }
                )
            }
        }

        // --- Modals ---
        if (isPaused) {
            PauseDialog(
                levelLabel = "Level ${level.levelNumber} · ${level.title}",
                soundEnabled = soundEnabled,
                onToggleSound = onToggleSound,
                onResume = {
                    effectiveAudio.playButtonClick()
                    isPaused = false
                },
                onRestart = {
                    effectiveAudio.playButtonClick()
                    isPaused = false
                    secondsLeft = if (level == GameLevel.LEVEL_4) 180 else 201
                    stepProgress = 0f
                    when (level) {
                        GameLevel.LEVEL_1 -> {
                            currentStep = GameStep.CLEAN_DIRT
                            activeTool = null
                            makeoverViewRef?.resetLevel()
                        }
                        GameLevel.LEVEL_2 -> {
                            currentNailStep = NailGameStep.REMOVE_FLAKES
                            activeNailTool = null
                            nailViewRef?.resetLevel()
                        }
                        GameLevel.LEVEL_3 -> {
                            currentSoleStep = SoleGameStep.WASH_DIRT
                            activeSoleTool = null
                            soleViewRef?.resetLevel()
                        }
                        GameLevel.LEVEL_4 -> {
                            currentHeelStep = HeelGameStep.SCRAPE_DRY_SKIN
                            activeHeelTool = null
                            heelViewRef?.resetLevel()
                        }
                    }
                },
                onLevelSelect = {
                    effectiveAudio.playButtonClick()
                    isPaused = false
                    stopAllLevelSounds()
                    onNavigateLevels()
                },
                onExitHome = {
                    effectiveAudio.playButtonClick()
                    isPaused = false
                    stopAllLevelSounds()
                    onNavigateHome()
                }
            )
        }

        if (isTimesUp) {
            TimesUpDialog(
                onAdd30s = {
                    effectiveAudio.playButtonClick()
                    secondsLeft = 30
                    isTimesUp = false
                    effectiveAudio.playChime()
                },
                onTryAgain = {
                    effectiveAudio.playButtonClick()
                    isTimesUp = false
                    secondsLeft = if (level == GameLevel.LEVEL_4) 180 else 201
                    stepProgress = 0f
                    when (level) {
                        GameLevel.LEVEL_1 -> {
                            currentStep = GameStep.CLEAN_DIRT
                            activeTool = null
                            makeoverViewRef?.resetLevel()
                        }
                        GameLevel.LEVEL_2 -> {
                            currentNailStep = NailGameStep.REMOVE_FLAKES
                            activeNailTool = null
                            nailViewRef?.resetLevel()
                        }
                        GameLevel.LEVEL_3 -> {
                            currentSoleStep = SoleGameStep.WASH_DIRT
                            activeSoleTool = null
                            soleViewRef?.resetLevel()
                        }
                        GameLevel.LEVEL_4 -> {
                            currentHeelStep = HeelGameStep.SCRAPE_DRY_SKIN
                            activeHeelTool = null
                            heelViewRef?.resetLevel()
                        }
                    }
                },
                onLevelSelect = {
                    effectiveAudio.playButtonClick()
                    isTimesUp = false
                    stopAllLevelSounds()
                    onNavigateLevels()
                }
            )
        }

        if (isLevelComplete) {
            LevelCompleteModal(
                level = level,
                onNextLevel = {
                    effectiveAudio.playButtonClick()
                    isLevelComplete = false
                    stopAllLevelSounds()
                    when (level) {
                        GameLevel.LEVEL_1 -> onAdvanceToNextLevel(GameLevel.LEVEL_2)
                        GameLevel.LEVEL_2 -> onAdvanceToNextLevel(GameLevel.LEVEL_3)
                        GameLevel.LEVEL_3 -> onAdvanceToNextLevel(GameLevel.LEVEL_4)
                        GameLevel.LEVEL_4 -> onNavigateLevels()
                    }
                },
                onLevelSelect = {
                    effectiveAudio.playButtonClick()
                    isLevelComplete = false
                    stopAllLevelSounds()
                    onNavigateLevels()
                }
            )
        }

        // --- Wrong-Tool 200ms Red Screen Tint Overlay ---
        if (redFlashAlpha.value > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("wrongToolRedFlash")
                    .background(Color.Red.copy(alpha = redFlashAlpha.value))
            )
        }
    }
}

@Composable
private fun WoodenLevelTitlePlaque(title: String, compact: Boolean) {
    Box(
        modifier = Modifier
            .height(if (compact) 40.dp else 46.dp)
            .widthIn(min = 164.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFFD59B5E), Color(0xFFB4733B), Color(0xFF995A27))
                )
            )
            .border(2.5.dp, Color(0xFF7B4318), RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(Color(0xFF6B3912), CircleShape)
            )
            Text(
                text = title,
                fontSize = if (compact) 17.sp else 19.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFFFFF6E5)
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(Color(0xFF6B3912), CircleShape)
            )
        }
    }
}

@Composable
private fun GameplayTaskBanner(
    title: String,
    subtitle: String,
    stepNumber: Int,
    isStepCompleted: Boolean,
    stepProgress: Float,
    timeString: String,
    isLowTime: Boolean,
    showAddTimeAnim: Boolean,
    compact: Boolean
) {
    Box(
        modifier = Modifier
            .widthIn(max = 540.dp)
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(if (compact) 84.dp else 94.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_task_panel),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = if (compact) 16.sp else 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF23393D),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        fontSize = if (compact) 11.sp else 12.sp,
                        color = Color(0xFF536B6E),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Timer pill
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier.height(if (compact) 30.dp else 34.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.status_timer_plate),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.matchParentSize()
                        )
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_clock),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = timeString,
                                fontSize = if (compact) 13.sp else 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isLowTime) Color(0xFFD32F2F) else Color(0xFF4B3723)
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showAddTimeAnim,
                        enter = fadeIn() + scaleIn(),
                        exit = fadeOut() + scaleOut(),
                        modifier = Modifier.offset(y = (-24).dp)
                    ) {
                        Text(
                            text = "+30s!",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF2E7D32)
                        )
                    }
                }
            }

            // Bottom step progress row: "Step X of 4" + 4 progress segments
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Step $stepNumber of 4",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF284245)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (seg in 1..4) {
                        val filled = seg < stepNumber ||
                            (seg == stepNumber && stepProgress > 0.1f) ||
                            isStepCompleted
                        Image(
                            painter = painterResource(
                                id = if (filled) R.drawable.status_progress_filled else R.drawable.status_progress_empty
                            ),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GameplayToolTray(
    selectedTool: ToolType?,
    recommendedTool: ToolType,
    isHintActive: Boolean,
    hintScale: Float,
    compact: Boolean,
    onSelectTool: (ToolType) -> Unit
) {
    Box(
        modifier = Modifier
            .widthIn(max = 540.dp)
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(if (compact) 86.dp else 98.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_tool_tray),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tools = listOf(
                ToolType.NAIL_GRINDER,
                ToolType.WET_WIPE,
                ToolType.TWEEZERS,
                ToolType.CREAM_TUBE
            )

            for (tool in tools) {
                val isSelected = (tool == selectedTool)
                val isRecommended = (tool == recommendedTool && isHintActive)

                val iconRes = when (tool) {
                    ToolType.NAIL_GRINDER -> R.drawable.tool_tray_nail_grinder
                    ToolType.WET_WIPE -> R.drawable.tool_tray_wet_wipe
                    ToolType.TWEEZERS -> R.drawable.tool_tray_tweezers
                    ToolType.CREAM_TUBE -> R.drawable.tool_tray_cream_tube
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("toolTile_${tool.name}")
                        .scale(if (isRecommended) hintScale else 1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectTool(tool) }
                ) {
                    Image(
                        painter = painterResource(
                            id = if (isSelected) R.drawable.frame_tool_tile_selected else R.drawable.frame_tool_tile_default
                        ),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isSelected) {
                        Image(
                            painter = painterResource(id = R.drawable.status_selected_check_badge),
                            contentDescription = "Selected",
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 3.dp, end = 3.dp)
                                .size(16.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Image(
                            painter = painterResource(id = iconRes),
                            contentDescription = tool.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(0.75f)
                        )
                        Text(
                            text = tool.displayName,
                            fontSize = if (compact) 9.sp else 10.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (isSelected) Color(0xFF1F6E6D) else Color(0xFF284245),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NailGameplayToolTray(
    selectedTool: NailToolType?,
    recommendedTool: NailToolType,
    isHintActive: Boolean,
    hintScale: Float,
    compact: Boolean,
    onSelectTool: (NailToolType) -> Unit
) {
    Box(
        modifier = Modifier
            .widthIn(max = 540.dp)
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(if (compact) 86.dp else 98.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_tool_tray),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tools = listOf(
                NailToolType.TWEEZERS,
                NailToolType.NAIL_BRUSH,
                NailToolType.NAIL_FILE,
                NailToolType.BUFFER
            )

            for (tool in tools) {
                val isSelected = (tool == selectedTool)
                val isRecommended = (tool == recommendedTool && isHintActive)

                val iconRes = when (tool) {
                    NailToolType.TWEEZERS -> R.drawable.l2_tool_tweezers
                    NailToolType.NAIL_BRUSH -> R.drawable.l2_tool_nail_brush
                    NailToolType.NAIL_FILE -> R.drawable.l2_tool_nail_file
                    NailToolType.BUFFER -> R.drawable.l2_tool_buffer
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("nailToolTile_${tool.name}")
                        .scale(if (isRecommended) hintScale else 1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectTool(tool) }
                ) {
                    Image(
                        painter = painterResource(
                            id = if (isSelected) R.drawable.frame_tool_tile_selected else R.drawable.frame_tool_tile_default
                        ),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isSelected) {
                        Image(
                            painter = painterResource(id = R.drawable.status_selected_check_badge),
                            contentDescription = "Selected",
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 3.dp, end = 3.dp)
                                .size(16.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Image(
                            painter = painterResource(id = iconRes),
                            contentDescription = tool.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(0.75f)
                        )
                        Text(
                            text = tool.displayName,
                            fontSize = if (compact) 9.sp else 10.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (isSelected) Color(0xFF1F6E6D) else Color(0xFF284245),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SoleGameplayToolTray(
    selectedTool: SoleToolType?,
    recommendedTool: SoleToolType,
    isHintActive: Boolean,
    hintScale: Float,
    compact: Boolean,
    onArrowClicked: () -> Unit,
    onSelectTool: (SoleToolType) -> Unit
) {
    val tools = remember {
        listOf(
            SoleToolType.SPONGE,
            SoleToolType.PLIERS,
            SoleToolType.PIMPLE_POPPER,
            SoleToolType.SPOT_GEL,
            SoleToolType.BANDAGE
        )
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .widthIn(max = 540.dp)
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(if (compact) 86.dp else 98.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_tool_tray),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SliderGoldArrowButton(
                directionLeft = true,
                enabled = listState.canScrollBackward,
                testTagName = "sliderLeftArrow",
                compact = compact,
                onClick = {
                    if (listState.canScrollBackward) {
                        onArrowClicked()
                        scope.launch {
                            val target = (listState.firstVisibleItemIndex - 1).coerceAtLeast(0)
                            listState.animateScrollToItem(target)
                        }
                    }
                }
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 4.dp)
            ) {
                val tileWidth = ((maxWidth - 12.dp) / 3.85f).coerceIn(66.dp, 98.dp)

                LazyRow(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("soleToolSlider"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(tools, key = { it.name }) { tool ->
                        val isSelected = (tool == selectedTool)
                        val isRecommended = (tool == recommendedTool && isHintActive)

                        val iconRes = when (tool) {
                            SoleToolType.SPONGE -> R.drawable.sr_tool_sponge
                            SoleToolType.PLIERS -> R.drawable.sr_tool_pliers
                            SoleToolType.PIMPLE_POPPER -> R.drawable.sr_tool_pimple_popper
                            SoleToolType.SPOT_GEL -> R.drawable.sr_tool_spot_gel
                            SoleToolType.BANDAGE -> R.drawable.sr_tool_bandage
                        }

                        Box(
                            modifier = Modifier
                                .width(tileWidth)
                                .fillMaxHeight()
                                .testTag("soleToolTile_${tool.name}")
                                .scale(if (isRecommended) hintScale else 1f)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { onSelectTool(tool) }
                        ) {
                            Image(
                                painter = painterResource(
                                    id = if (isSelected) R.drawable.frame_tool_tile_selected else R.drawable.frame_tool_tile_default
                                ),
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )

                            if (isSelected) {
                                Image(
                                    painter = painterResource(id = R.drawable.status_selected_check_badge),
                                    contentDescription = "Selected",
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 3.dp, end = 3.dp)
                                        .size(16.dp)
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 3.dp, vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Image(
                                    painter = painterResource(id = iconRes),
                                    contentDescription = tool.displayName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(0.82f)
                                )
                                Text(
                                    text = tool.displayName,
                                    fontSize = if (compact) 8.5.sp else 9.5.sp,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (isSelected) Color(0xFF1F6E6D) else Color(0xFF284245),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            SliderGoldArrowButton(
                directionLeft = false,
                enabled = listState.canScrollForward,
                testTagName = "sliderRightArrow",
                compact = compact,
                onClick = {
                    if (listState.canScrollForward) {
                        onArrowClicked()
                        scope.launch {
                            val target = (listState.firstVisibleItemIndex + 1).coerceAtMost(tools.lastIndex)
                            listState.animateScrollToItem(target)
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun SliderGoldArrowButton(
    directionLeft: Boolean,
    enabled: Boolean,
    testTagName: String,
    compact: Boolean,
    onClick: () -> Unit
) {
    val size = if (compact) 30.dp else 34.dp
    Box(
        modifier = Modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.40f)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFE07D), Color(0xFFF5B841))
                )
            )
            .border(2.dp, Color(0xFFB77B1D), CircleShape)
            .testTag(testTagName)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.44f)) {
            val stroke = Stroke(
                width = 2.6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
            val path = Path().apply {
                if (directionLeft) {
                    moveTo(this@Canvas.size.width * 0.72f, this@Canvas.size.height * 0.14f)
                    lineTo(this@Canvas.size.width * 0.24f, this@Canvas.size.height * 0.50f)
                    lineTo(this@Canvas.size.width * 0.72f, this@Canvas.size.height * 0.86f)
                } else {
                    moveTo(this@Canvas.size.width * 0.28f, this@Canvas.size.height * 0.14f)
                    lineTo(this@Canvas.size.width * 0.76f, this@Canvas.size.height * 0.50f)
                    lineTo(this@Canvas.size.width * 0.28f, this@Canvas.size.height * 0.86f)
                }
            }
            drawPath(path, color = Color(0xFF4A3114), style = stroke)
        }
    }
}

@Composable
private fun HeelGameplayToolTray(
    selectedTool: HeelToolType?,
    recommendedTool: HeelToolType,
    currentStep: HeelGameStep,
    isHintActive: Boolean,
    hintScale: Float,
    compact: Boolean,
    onSelectTool: (HeelToolType) -> Unit
) {
    Box(
        modifier = Modifier
            .widthIn(max = 540.dp)
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(if (compact) 86.dp else 98.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.frame_tool_tray),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tools = listOf(
                HeelToolType.FOOT_SCRAPER,
                HeelToolType.PUMICE_STONE,
                HeelToolType.FOOT_MASK,
                HeelToolType.LOTION
            )

            for (tool in tools) {
                val toolStep = when (tool) {
                    HeelToolType.FOOT_SCRAPER -> 1
                    HeelToolType.PUMICE_STONE -> 2
                    HeelToolType.FOOT_MASK -> 3
                    HeelToolType.LOTION -> 4
                }
                val isLocked = currentStep != HeelGameStep.COMPLETED && currentStep.stepNumber < toolStep
                val isSelected = (tool == selectedTool)
                val isRecommended = (!isLocked && tool == recommendedTool && isHintActive)

                val iconRes = when (tool) {
                    HeelToolType.FOOT_SCRAPER -> R.drawable.tool_foot_scraper
                    HeelToolType.PUMICE_STONE -> R.drawable.tool_pumice_stone
                    HeelToolType.FOOT_MASK -> R.drawable.tool_foot_mask
                    HeelToolType.LOTION -> R.drawable.tool_lotion
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("heelToolTile_${tool.name}")
                        .scale(if (isRecommended) hintScale else 1f)
                        .alpha(if (isLocked) 0.50f else 1f)
                        .clickable(
                            enabled = !isLocked,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectTool(tool) }
                ) {
                    Image(
                        painter = painterResource(
                            id = if (isSelected) R.drawable.frame_tool_tile_selected else R.drawable.frame_tool_tile_default
                        ),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isSelected) {
                        Image(
                            painter = painterResource(id = R.drawable.status_selected_check_badge),
                            contentDescription = "Selected",
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 3.dp, end = 3.dp)
                                .size(16.dp)
                        )
                    } else if (isLocked) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_lock),
                            contentDescription = "Locked",
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 4.dp)
                                .size(14.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Image(
                            painter = painterResource(id = iconRes),
                            contentDescription = tool.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(0.75f)
                        )
                        Text(
                            text = tool.displayName,
                            fontSize = if (compact) 9.sp else 10.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (isSelected) Color(0xFF1F6E6D) else Color(0xFF284245),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// =============================================================
// 5. PAUSE DIALOG (04_pause.png)
// =============================================================

@Composable
fun PauseDialog(
    levelLabel: String = "Level 1 · Muddy Toes",
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onLevelSelect: () -> Unit,
    onExitHome: () -> Unit
) {
    Dialog(
        onDismissRequest = onResume,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .fillMaxWidth(0.86f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.frame_pause_dialog),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .matchParentSize()
                        .padding(top = 26.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.sign_pause_title),
                        contentDescription = "Paused",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(58.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = levelLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF3E5A5E)
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    Image(
                        painter = painterResource(id = R.drawable.btn_resume),
                        contentDescription = "Resume",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clickable { onResume() }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Image(
                        painter = painterResource(id = R.drawable.btn_restart),
                        contentDescription = "Restart",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clickable { onRestart() }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Image(
                        painter = painterResource(id = R.drawable.btn_level_select_pause),
                        contentDescription = "Level Select",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clickable { onLevelSelect() }
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clickable { onToggleSound() }
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.frame_pause_sound_row),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_sound),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Sound",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF284245)
                                )
                            }
                            Image(
                                painter = painterResource(
                                    id = if (soundEnabled) R.drawable.status_toggle_on else R.drawable.status_toggle_off
                                ),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.height(30.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Main Menu",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF426265),
                        modifier = Modifier
                            .clickable { onExitHome() }
                            .padding(vertical = 4.dp)
                    )
                }
            }
        }
    }
}

// =============================================================
// 6. TIME'S UP DIALOG (06_times_up.png)
// =============================================================

@Composable
fun TimesUpDialog(
    onAdd30s: () -> Unit,
    onTryAgain: () -> Unit,
    onLevelSelect: () -> Unit
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .fillMaxWidth(0.86f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.frame_times_up_dialog),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .matchParentSize()
                        .padding(top = 26.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.sign_times_up_title),
                        contentDescription = "Time's Up",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(58.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Image(
                        painter = painterResource(id = R.drawable.status_timeout_clock_medallion),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(100.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Keep your cleaning progress",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF3A281A),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Watch an ad for 30 more seconds.",
                        fontSize = 13.sp,
                        color = Color(0xFF5D6D6F),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Image(
                        painter = painterResource(id = R.drawable.btn_add_30s),
                        contentDescription = "Add 30s",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clickable { onAdd30s() }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Image(
                        painter = painterResource(id = R.drawable.btn_try_again),
                        contentDescription = "Try Again",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clickable { onTryAgain() }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Level Select",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF284D4E),
                        modifier = Modifier.clickable { onLevelSelect() }
                    )
                }
            }
        }
    }
}

// =============================================================
// 7. LEVEL COMPLETE MODAL (05_level_complete.png)
// =============================================================

@Composable
fun LevelCompleteModal(
    level: GameLevel = GameLevel.LEVEL_1,
    onNextLevel: () -> Unit,
    onLevelSelect: () -> Unit
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.bg_aqua_waves),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 520.dp)
                    .align(Alignment.Center)
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Image(
                    painter = painterResource(id = R.drawable.sign_complete_title),
                    contentDescription = "Level Complete!",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.height(64.dp)
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.play_completion_hero_disc),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(0.84f)
                    )
                    when (level) {
                        GameLevel.LEVEL_1 -> {
                            Image(
                                painter = painterResource(id = R.drawable.foot_clean_happy),
                                contentDescription = "Happy Clean Foot",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxHeight(0.84f)
                            )
                        }
                        GameLevel.LEVEL_2 -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.76f)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.l2_toe_polished_nail),
                                    contentDescription = "Polished Nail",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.l2_buff_sparkle),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .offset(x = (-18).dp, y = (-16).dp)
                                        .size(56.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.l2_buff_glint),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .offset(x = (-32).dp, y = 14.dp)
                                        .size(36.dp)
                                )
                            }
                        }
                        GameLevel.LEVEL_3 -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.78f)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.sr_sole_clean),
                                    contentDescription = "Rescued Sole",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxHeight(0.92f)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.sr_tool_bandage),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(x = 12.dp, y = (-26).dp)
                                        .size(64.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.fx_golden_sparkle),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = (-24).dp, y = 24.dp)
                                        .size(44.dp)
                                )
                            }
                        }
                        GameLevel.LEVEL_4 -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize(0.78f)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.l4_preview_heel),
                                    contentDescription = "Heel Repaired",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.sparkle_star),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = (-20).dp, y = 20.dp)
                                        .size(48.dp)
                                )
                                Image(
                                    painter = painterResource(id = R.drawable.silky_shimmer),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .offset(x = 24.dp, y = (-24).dp)
                                        .size(42.dp)
                                )
                            }
                        }
                    }
                }

                Image(
                    painter = painterResource(id = R.drawable.status_three_star_reward),
                    contentDescription = "3 Stars",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.height(64.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(78.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.frame_completion_summary),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = level.title,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF23393D)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_step_completion_check),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "4 of 4 steps complete",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF4F6B6E)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                val hasNextLevel = (level == GameLevel.LEVEL_1 || level == GameLevel.LEVEL_2 || level == GameLevel.LEVEL_3)
                if (hasNextLevel) {
                    Image(
                        painter = painterResource(id = R.drawable.btn_next_level),
                        contentDescription = "Next Level",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth(0.82f)
                            .height(58.dp)
                            .clickable { onNextLevel() }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                }

                Image(
                    painter = painterResource(id = R.drawable.btn_level_select_complete),
                    contentDescription = "Level Select",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(if (hasNextLevel) 0.60f else 0.78f)
                        .height(if (hasNextLevel) 48.dp else 56.dp)
                        .clickable { onLevelSelect() }
                )
            }
        }
    }
}
