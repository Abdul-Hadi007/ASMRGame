package com.example.asmrgame

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.asmrgame.ui.theme.ASMRGameTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SoleRescueTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun clearProgressBeforeTest() {
        LevelProgressStorage.clearAll(composeRule.activity)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : View> findViewByClass(root: View, clazz: Class<T>): T? {
        if (clazz.isInstance(root)) return root as T
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findViewByClass(root.getChildAt(i), clazz)?.let { return it }
            }
        }
        return null
    }

    private inline fun <reified T : View> waitForView(): T {
        var found: T? = null
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.runOnUiThread {
                found = findViewByClass(composeRule.activity.window.decorView, T::class.java)
            }
            found != null && found!!.width > 0 && found!!.height > 0
        }
        return found!!
    }

    private fun dispatchTouch(view: View, action: Int, x: Float, y: Float, downTime: Long) {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(downTime, now, action, x, y, 0)
        view.onTouchEvent(ev)
        ev.recycle()
    }

    @Test
    fun level3LockedUntilLevel2CompletedAndPersistsAcrossRestart() {
        val audio = SoundManager(composeRule.activity)

        // Level 1 completed, Level 2 NOT completed -> Level 3 MUST stay locked
        LevelProgressStorage.markLevelCompleted(composeRule.activity, GameLevel.LEVEL_1, 3)

        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.LEVEL_SELECT,
                    soundManager = audio
                )
            }
        }

        composeRule.onNodeWithTag("completedLevel1Row").assertIsDisplayed()
        composeRule.onNodeWithTag("playLevel2Button").assertIsDisplayed()
        composeRule.onNodeWithTag("lockedLevel3Row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Sole Rescue").assertIsDisplayed()
        composeRule.onNodeWithText("Finish Level 2 to unlock.").assertIsDisplayed()
        composeRule.onNodeWithText("The Big Cleanup").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Finish Level 3 to unlock.").assertIsDisplayed()
        composeRule.onAllNodesWithTag("playLevel3Button").assertCountEquals(0)

        // Clicking locked Level 3 row must not launch gameplay and must NOT play a button click sound
        val clicksBeforeLockedTap = audio.buttonClickPlayCount
        composeRule.onNodeWithTag("lockedLevel3Row").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Locked row tap must not play click sound", clicksBeforeLockedTap, audio.buttonClickPlayCount)
        composeRule.onAllNodesWithTag("soleToolSlider").assertCountEquals(0)

        // Complete Level 2 -> Level 3 unlocks and persists
        LevelProgressStorage.markLevelCompleted(composeRule.activity, GameLevel.LEVEL_2, 3)
        composeRule.activityRule.scenario.recreate()
        val audio2 = SoundManager(composeRule.activity)
        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.LEVEL_SELECT,
                    soundManager = audio2
                )
            }
        }

        composeRule.onNodeWithTag("completedLevel1Row").assertIsDisplayed()
        composeRule.onNodeWithTag("completedLevel2Row").assertIsDisplayed()
        composeRule.onNodeWithTag("level2ReplayButton").assertIsDisplayed()
        composeRule.onNodeWithText("LEVEL 03").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Sole Rescue").assertIsDisplayed()
        composeRule.onNodeWithText("Clean the sole, remove debris, and patch the scrape.").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Empty Star").assertCountEquals(3)
        composeRule.onNodeWithTag("playLevel3Button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("lockedLevel4Row").performScrollTo().assertIsDisplayed()

        // Verify legacy highest_unlocked_level=3 also unlocks Level 3
        LevelProgressStorage.clearAll(composeRule.activity)
        composeRule.activity.applicationContext
            .getSharedPreferences(LevelProgressStorage.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt("highest_unlocked_level", 3)
            .commit()
        assertTrue(LevelProgressStorage.load(composeRule.activity).isLevel3Unlocked)

        audio.release()
        audio2.release()
    }

    @Test
    fun fullSoleRescueGameplaySliderAudioAndMusicInvariants() {
        val audio = SoundManager(composeRule.activity)
        LevelProgressStorage.markLevelCompleted(composeRule.activity, GameLevel.LEVEL_1, 3)
        LevelProgressStorage.markLevelCompleted(composeRule.activity, GameLevel.LEVEL_2, 3)

        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.HOME,
                    soundManager = audio
                )
            }
        }

        composeRule.waitForIdle()
        // Menu music starts looping cleanly on Home
        assertEquals(MusicTrackType.MENU, audio.currentMusicTrack)
        assertTrue(audio.isMusicPlaying)
        assertTrue(audio.isMusicLooping)
        assertTrue("Background music should be quieter than action sounds", audio.musicVolume <= 0.35f)
        val menuStartsOnHome = audio.musicStartCount

        // Navigate Home -> Levels -> Settings -> Home without restarting MENU music
        composeRule.onNodeWithContentDescription("Levels").performClick()
        composeRule.waitForIdle()
        assertEquals(1, audio.buttonClickPlayCount)
        assertEquals(MusicTrackType.MENU, audio.currentMusicTrack)
        assertEquals("Navigating within menus must not restart menu music", menuStartsOnHome, audio.musicStartCount)
        assertEquals(0, audio.musicSwitchCount)

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        assertEquals(2, audio.buttonClickPlayCount)

        // Verify independent Music & Sound toggles on Settings
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitForIdle()
        assertEquals(3, audio.buttonClickPlayCount)

        // Turn Music OFF -> music stops, Sound clicks still play
        composeRule.onNodeWithText("Music").performClick()
        composeRule.waitForIdle()
        assertFalse(audio.isMusicPlaying)
        val clicksBeforeMuteTest = audio.buttonClickPlayCount
        composeRule.onNodeWithContentDescription("Done").performClick()
        composeRule.waitForIdle()
        assertEquals(clicksBeforeMuteTest + 1, audio.buttonClickPlayCount)

        // Turn Music ON and Sound OFF -> music resumes, clicks stay silent
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Music").performClick()
        composeRule.waitForIdle()
        assertTrue(audio.isMusicPlaying)

        composeRule.onNodeWithText("Sound Effects").performClick()
        composeRule.waitForIdle()
        val clicksWhileSoundOff = audio.buttonClickPlayCount
        composeRule.onNodeWithContentDescription("Done").performClick()
        composeRule.waitForIdle()
        assertEquals("Sound OFF must silence UI clicks while Music stays ON", clicksWhileSoundOff, audio.buttonClickPlayCount)
        assertTrue(audio.isMusicPlaying)

        // Re-enable Sound Effects
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sound Effects").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Done").performClick()
        composeRule.waitForIdle()

        // Go to Level Select & launch Level 3 (Sole Rescue)
        composeRule.onNodeWithContentDescription("Levels").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playLevel3Button").performScrollTo().performClick()

        val view = waitForView<SoleMakeoverView>()
        val mat = view.getMatBoundsForTest()

        // Gameplay music switched cleanly from Menu music
        assertEquals(MusicTrackType.GAMEPLAY, audio.currentMusicTrack)
        assertTrue(audio.isMusicPlaying)
        assertFalse(audio.isMusicPaused)
        assertTrue(audio.musicSwitchCount >= 1)
        val gameplayMusicStartsBeforeTools = audio.musicStartCount

        // Top banner & initial step with NO tool selected
        composeRule.onNodeWithText("Sole Rescue").assertIsDisplayed()
        composeRule.onNodeWithText("Wash off the dirt").assertIsDisplayed()
        composeRule.onNodeWithText("Step 1 of 4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(0)
        assertNull(view.activeTool)

        // Slider navigation: gold right arrow reveals Bandage & plays 1 click; left arrow returns; swipe is silent
        val clicksBeforeSliderArrow = audio.buttonClickPlayCount
        composeRule.onNodeWithTag("sliderRightArrow").performClick()
        composeRule.waitForIdle()
        assertEquals(clicksBeforeSliderArrow + 1, audio.buttonClickPlayCount)
        composeRule.onNodeWithTag("soleToolTile_BANDAGE").assertIsDisplayed()

        composeRule.onNodeWithTag("sliderLeftArrow").performClick()
        composeRule.waitForIdle()
        assertEquals(clicksBeforeSliderArrow + 2, audio.buttonClickPlayCount)

        // Swipe horizontal slider left -> Bandage appears with ZERO button clicks
        composeRule.onNodeWithTag("soleToolSlider").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals("Slider swipe must NOT play button click", clicksBeforeSliderArrow + 2, audio.buttonClickPlayCount)
        composeRule.onNodeWithTag("soleToolTile_BANDAGE").assertIsDisplayed()
        composeRule.onNodeWithTag("soleToolSlider").performTouchInput { swipeRight() }
        composeRule.waitForIdle()

        // Test Pause / Resume pauses & resumes gameplay music cleanly
        composeRule.onNodeWithContentDescription("Pause").performClick()
        composeRule.waitForIdle()
        assertTrue("Pausing gameplay must pause gameplay music", audio.isMusicPaused)
        assertFalse(audio.isMusicPlaying)
        composeRule.onNodeWithContentDescription("Resume").performClick()
        composeRule.waitForIdle()
        assertFalse(audio.isMusicPaused)
        assertTrue(audio.isMusicPlaying)

        // Wrong tool on dirt target triggers 1 short buzzer + ~200ms red flash
        composeRule.onNodeWithTag("soleToolTile_PLIERS").performClick()
        composeRule.waitForIdle()
        val firstDirt = view.getDirtSamplePointsForTest().first()
        val (wrongPliersFx, wrongPliersFy) = SoleLevelAnchors.computeFingerForWorkingPoint(
            SoleToolType.PLIERS, firstDirt.x, firstDirt.y, mat.width()
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, wrongPliersFx, wrongPliersFy, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, wrongPliersFx + 10f, wrongPliersFy + 8f, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, wrongPliersFx + 10f, wrongPliersFy + 8f, t0)
        }
        composeRule.mainClock.advanceTimeBy(40)
        assertEquals(1, view.wrongToolFeedbackCount)
        assertEquals(1, audio.buzzerPlayCount)
        composeRule.onNodeWithTag("wrongToolRedFlash").assertExists()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntil(timeoutMillis = 1500) {
            composeRule.onAllNodesWithTag("wrongToolRedFlash").fetchSemanticsNodes().isEmpty()
        }

        // ============================================================
        // STEP 1: SPONGE — WASH DIRT + FOAM + WET SCRUB SOUND
        // ============================================================
        composeRule.onNodeWithTag("soleToolTile_SPONGE").performClick()
        composeRule.waitForIdle()
        assertEquals(
            "Tool selection must NOT restart gameplay music",
            gameplayMusicStartsBeforeTools,
            audio.musicStartCount
        )

        var sawFoam = false
        var sawSpongeSound = false
        val dirtSamples = view.getDirtSamplePointsForTest()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            val (fx0, fy0) = SoleLevelAnchors.computeFingerForWorkingPoint(
                SoleToolType.SPONGE, dirtSamples.first().x, dirtSamples.first().y, mat.width()
            )
            dispatchTouch(view, MotionEvent.ACTION_DOWN, fx0, fy0, t0)
            if (view.getFoamCountForTest() > 0) sawFoam = true
            if (audio.activeToolSound == ToolSoundType.SPONGE) sawSpongeSound = true

            // Dragging off dirt onto top-left corner stops sponge sound immediately
            dispatchTouch(view, MotionEvent.ACTION_MOVE, mat.left + 8f, mat.top + 8f, t0)
            assertFalse("Sponge sound must stop when off dirt", audio.isToolSoundPlaying)

            for (pt in dirtSamples) {
                if (view.currentStep != SoleGameStep.WASH_DIRT) break
                val (fx, fy) = SoleLevelAnchors.computeFingerForWorkingPoint(
                    SoleToolType.SPONGE, pt.x, pt.y, mat.width()
                )
                dispatchTouch(view, MotionEvent.ACTION_MOVE, fx, fy, t0)
                if (view.getFoamCountForTest() > 0) sawFoam = true
                if (audio.activeToolSound == ToolSoundType.SPONGE) sawSpongeSound = true
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, fx0, fy0, t0)
            assertFalse("Sponge sound must stop immediately on release", audio.isToolSoundPlaying)
        }
        assertTrue("Sponge must emit foam during valid dirt contact", sawFoam)
        assertTrue("Sponge scrub sound must play during valid dirt contact", sawSpongeSound)

        composeRule.waitForIdle()
        assertEquals(SoleGameStep.REMOVE_SHARP_OBJECTS, view.currentStep)
        assertNull("Step change must clear active tool", view.activeTool)
        composeRule.onNodeWithText("Remove sharp objects").assertIsDisplayed()
        composeRule.onNodeWithText("Step 2 of 4").assertIsDisplayed()

        // ============================================================
        // STEP 2: PLIERS — REMOVE METAL NAIL & GLASS SHARD
        // ============================================================
        composeRule.onNodeWithTag("soleToolTile_PLIERS").performClick()
        composeRule.waitForIdle()

        for (obj in view.getSharpObjectsForTest()) {
            val (fx, fy) = SoleLevelAnchors.computeFingerForWorkingPoint(
                SoleToolType.PLIERS, obj.x, obj.y, mat.width()
            )
            assertTrue("Pliers finger anchor must stay on handle right of jaws", fx > obj.x)
            composeRule.runOnUiThread {
                val t0 = SystemClock.uptimeMillis()
                dispatchTouch(view, MotionEvent.ACTION_DOWN, fx, fy, t0)
                dispatchTouch(view, MotionEvent.ACTION_MOVE, fx + 95f, fy - 55f, t0)
                dispatchTouch(view, MotionEvent.ACTION_UP, fx + 95f, fy - 55f, t0)
            }
            assertTrue("Sharp object ${obj.kind} must be removed", obj.isRemoved)
        }
        assertEquals(1, audio.nailPullPlayCount)
        assertEquals(1, audio.glassPullPlayCount)

        composeRule.waitForIdle()
        assertEquals(SoleGameStep.TREAT_SPOTS, view.currentStep)
        assertNull(view.activeTool)
        composeRule.onNodeWithText("Treat the spots").assertIsDisplayed()
        composeRule.onNodeWithText("Step 3 of 4").assertIsDisplayed()

        // ============================================================
        // STEP 3: PIMPLE POPPER & SPOT GEL (7 SPOTS, 4 FRAMES)
        // ============================================================
        composeRule.onNodeWithTag("soleToolTile_PIMPLE_POPPER").performClick()
        composeRule.waitForIdle()

        val pimples = view.getPimplesForTest()
        assertEquals(7, pimples.size)
        assertTrue(pimples.all { it.state == PimpleState.READY })

        // Test early release: enters SQUEEZING (Frame 2) + pinch SFX, then returns to READY on lift
        val p0 = pimples.first()
        val (p0Fx, p0Fy) = SoleLevelAnchors.computeFingerForWorkingPoint(
            SoleToolType.PIMPLE_POPPER, p0.x, p0.y, mat.width()
        )
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, p0Fx, p0Fy, t0)
            assertEquals(PimpleState.SQUEEZING, p0.state)
            assertEquals(1, audio.popperPinchPlayCount)
            dispatchTouch(view, MotionEvent.ACTION_UP, p0Fx, p0Fy, t0)
            assertEquals("Early release before pop must return pimple to READY", PimpleState.READY, p0.state)
        }

        // Pop all 7 pimples by holding >= PIMPLE_SQUEEZE_HOLD_MS
        for (p in pimples) {
            val (fx, fy) = SoleLevelAnchors.computeFingerForWorkingPoint(
                SoleToolType.PIMPLE_POPPER, p.x, p.y, mat.width()
            )
            composeRule.runOnUiThread {
                val t0 = SystemClock.uptimeMillis()
                dispatchTouch(view, MotionEvent.ACTION_DOWN, fx, fy, t0)
            }
            composeRule.waitUntil(timeoutMillis = 2000) {
                p.state == PimpleState.POPPING || p.state == PimpleState.AFTER_POP
            }
            composeRule.runOnUiThread {
                dispatchTouch(view, MotionEvent.ACTION_UP, fx, fy, SystemClock.uptimeMillis())
            }
            // Wait for Frame 3 -> Frame 4 transition
            composeRule.waitUntil(timeoutMillis = 2000) {
                p.state == PimpleState.AFTER_POP
            }
        }
        assertEquals(7, audio.pimplePopPlayCount)
        assertEquals(7, audio.femaleReactionPlayCount)

        // Touching already-popped pimple with popper must NOT pop again
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, p0Fx, p0Fy, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, p0Fx, p0Fy, t0)
        }
        assertEquals(PimpleState.AFTER_POP, p0.state)
        assertEquals(7, audio.pimplePopPlayCount)

        // Select Spot Gel & dab all 7 popped pimples -> advances to Step 4
        composeRule.onNodeWithTag("soleToolTile_SPOT_GEL").performClick()
        composeRule.waitForIdle()
        for (p in pimples) {
            val (fx, fy) = SoleLevelAnchors.computeFingerForWorkingPoint(
                SoleToolType.SPOT_GEL, p.x, p.y, mat.width()
            )
            composeRule.runOnUiThread {
                val t0 = SystemClock.uptimeMillis()
                dispatchTouch(view, MotionEvent.ACTION_DOWN, fx, fy, t0)
                dispatchTouch(view, MotionEvent.ACTION_UP, fx, fy, t0)
            }
        }
        assertEquals(7, audio.spotGelPlayCount)
        assertTrue(pimples.all { it.state == PimpleState.GELLED })

        composeRule.waitForIdle()
        assertEquals(SoleGameStep.COVER_SCRAPE, view.currentStep)
        assertNull(view.activeTool)
        composeRule.onNodeWithText("Cover the heel scrape").assertIsDisplayed()
        composeRule.onNodeWithText("Step 4 of 4").assertIsDisplayed()

        // ============================================================
        // STEP 4: BANDAGE — SCROLL SLIDER & PATCH HEEL SCRAPE -> RESULTS
        // ============================================================
        composeRule.onNodeWithTag("sliderRightArrow").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("soleToolTile_BANDAGE").performClick()
        composeRule.waitForIdle()

        val scrape = view.getScrapeCenterForTest()
        val (bandFx, bandFy) = SoleLevelAnchors.computeFingerForWorkingPoint(
            SoleToolType.BANDAGE, scrape.x, scrape.y, mat.width()
        )
        assertTrue("Finger anchor must hold bandage right wing so center stays visible", bandFx > scrape.x)
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, bandFx, bandFy, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, bandFx, bandFy, t0)
        }
        assertTrue(view.getBandageSnappedForTest())
        assertEquals(1, audio.bandagePressPlayCount)

        composeRule.waitUntil(timeoutMillis = 5000) {
            view.currentStep == SoleGameStep.COMPLETED
        }
        composeRule.onNodeWithContentDescription("Level Complete!").assertIsDisplayed()
        composeRule.onAllNodes(hasText("Sole Rescue")).assertCountEquals(2) // top wooden plaque + summary card
        composeRule.onNodeWithText("4 of 4 steps complete").assertIsDisplayed()

        // Progress saved persistently
        val saved = LevelProgressStorage.load(composeRule.activity)
        assertTrue(saved.level3Completed)
        assertEquals(3, saved.level3Stars)

        // Returning to Level Select switches music cleanly back to MENU & displays 3 Earned Stars
        composeRule.onNodeWithContentDescription("Level Select").performClick()
        composeRule.waitForIdle()
        assertEquals(MusicTrackType.MENU, audio.currentMusicTrack)
        assertTrue(audio.isMusicPlaying)
        composeRule.onAllNodesWithContentDescription("Earned Star").assertCountEquals(3)

        audio.release()
    }
}
