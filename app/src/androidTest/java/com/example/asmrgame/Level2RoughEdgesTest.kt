package com.example.asmrgame

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.asmrgame.ui.theme.ASMRGameTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class Level2RoughEdgesTest {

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
    fun level2LockedOnFreshSaveAndRemainsLockedIfLevel1Incomplete() {
        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.LEVEL_SELECT
                )
            }
        }

        // Fresh save: Level 1 expanded, Level 2/3/4 locked in exact order
        composeRule.onNodeWithTag("playLevel1Button").assertIsDisplayed()
        composeRule.onNodeWithText("Muddy Toes").assertIsDisplayed()
        composeRule.onNodeWithText("Rough Edges").assertIsDisplayed()
        composeRule.onNodeWithText("Finish Level 1 to unlock.").assertIsDisplayed()
        composeRule.onNodeWithText("Sole Rescue").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Finish Level 2 to unlock.").assertIsDisplayed()
        composeRule.onNodeWithText("The Big Cleanup").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Finish Level 3 to unlock.").assertIsDisplayed()
        composeRule.onAllNodesWithTag("playLevel2Button").assertCountEquals(0)

        // Clicking locked row must not launch Level 2
        composeRule.onNodeWithTag("lockedLevel2Row").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("nailToolTile_TWEEZERS").assertCountEquals(0)

        // Start Level 1, complete ONLY Step 1 (Wet Wipe), then exit via Pause -> Level Select
        composeRule.onNodeWithTag("playLevel1Button").performScrollTo().performClick()
        val l1View = waitForView<MakeoverView>()
        val mat = l1View.getMatBoundsForTest()
        val wipeSize = FootAnchors.computeToolSize(mat.width(), ToolType.WET_WIPE)
        val wipeOffsetY = (0.62f - 0.50f) * wipeSize

        composeRule.onNodeWithTag("toolTile_WET_WIPE").performClick()
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val samples = l1View.getDirtSamplePointsForTest()
            val t0 = SystemClock.uptimeMillis()
            val first = samples.first()
            dispatchTouch(l1View, MotionEvent.ACTION_DOWN, first.x, first.y + wipeOffsetY, t0)
            for (pt in samples) {
                if (l1View.currentStep != GameStep.CLEAN_DIRT) break
                dispatchTouch(l1View, MotionEvent.ACTION_MOVE, pt.x, pt.y + wipeOffsetY, t0)
            }
            dispatchTouch(l1View, MotionEvent.ACTION_UP, first.x, first.y + wipeOffsetY, t0)
        }
        composeRule.waitForIdle()
        assertEquals(GameStep.PLUCK_SPLINTERS, l1View.currentStep)

        // Pause -> Level Select (incomplete Level 1)
        composeRule.onNodeWithContentDescription("Pause").performClick()
        composeRule.onNodeWithContentDescription("Level Select").performClick()
        composeRule.waitForIdle()

        // Level 2 MUST still be locked
        assertFalse(LevelProgressStorage.load(composeRule.activity).isLevel2Unlocked)
        composeRule.onNodeWithText("Finish Level 1 to unlock.").assertIsDisplayed()
        composeRule.onAllNodesWithTag("playLevel2Button").assertCountEquals(0)
    }

    @Test
    fun level1WinUnlocksLevel2WithReplayAndPersistsAcrossRestart() {
        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.GAMEPLAY,
                    initialLevel = GameLevel.LEVEL_1
                )
            }
        }

        val view = waitForView<MakeoverView>()
        val mat = view.getMatBoundsForTest()
        val foot = view.getFootBoundsForTest()
        val wipeSize = FootAnchors.computeToolSize(mat.width(), ToolType.WET_WIPE)
        val wipeOffsetY = (0.62f - 0.50f) * wipeSize

        // Step 1: Wet Wipe
        composeRule.onNodeWithTag("toolTile_WET_WIPE").performClick()
        composeRule.runOnUiThread {
            val samples = view.getDirtSamplePointsForTest()
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, samples.first().x, samples.first().y + wipeOffsetY, t0)
            for (pt in samples) {
                if (view.currentStep != GameStep.CLEAN_DIRT) break
                dispatchTouch(view, MotionEvent.ACTION_MOVE, pt.x, pt.y + wipeOffsetY, t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, samples.last().x, samples.last().y + wipeOffsetY, t0)
        }
        composeRule.waitForIdle()

        // Step 2: Tweezers
        composeRule.onNodeWithTag("toolTile_TWEEZERS").performClick()
        val tweezerSize = FootAnchors.computeToolSize(mat.width(), ToolType.TWEEZERS)
        val shaftLen = tweezerSize * FootAnchors.TWEEZER_SHAFT_NORM_LENGTH
        for (hair in view.getSplintersForTest()) {
            val rad = Math.toRadians((-90f + hair.angleDeg).toDouble())
            val fx = hair.x - (shaftLen * cos(rad)).toFloat()
            val fy = hair.y - (shaftLen * sin(rad)).toFloat()
            composeRule.runOnUiThread {
                val t0 = SystemClock.uptimeMillis()
                dispatchTouch(view, MotionEvent.ACTION_DOWN, fx, fy, t0)
                dispatchTouch(view, MotionEvent.ACTION_MOVE, fx + (80f * cos(rad)).toFloat(), fy + (80f * sin(rad)).toFloat(), t0)
                dispatchTouch(view, MotionEvent.ACTION_UP, fx + (80f * cos(rad)).toFloat(), fy + (80f * sin(rad)).toFloat(), t0)
            }
        }
        composeRule.waitForIdle()

        // Step 3: Nail Grinder
        composeRule.onNodeWithTag("toolTile_NAIL_GRINDER").performClick()
        composeRule.runOnUiThread {
            for (nail in view.getNailsForTest()) {
                val t0 = SystemClock.uptimeMillis()
                dispatchTouch(view, MotionEvent.ACTION_DOWN, nail.x, nail.y, t0)
                var guard = 0
                while (nail.trimProgress < 1f && guard < 35) {
                    dispatchTouch(view, MotionEvent.ACTION_MOVE, nail.x + (guard % 3), nail.y, t0)
                    guard++
                }
                dispatchTouch(view, MotionEvent.ACTION_UP, nail.x, nail.y, t0)
            }
        }
        composeRule.waitForIdle()

        // Step 4: Cream + Full Coverage + Dry + Peel
        composeRule.onNodeWithTag("toolTile_CREAM_TUBE").performClick()
        val creamSize = FootAnchors.computeToolSize(mat.width(), ToolType.CREAM_TUBE)
        val creamDx = (0.40f - 0.49f) * creamSize
        val creamDy = (0.85f - 0.42f) * creamSize
        composeRule.runOnUiThread {
            val samples = view.getCreamSamplePointsForTest()
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, samples.first().x - creamDx, samples.first().y - creamDy, t0)
            for (pt in samples) {
                if (view.maskState != MakeoverView.MaskState.APPLYING) break
                dispatchTouch(view, MotionEvent.ACTION_MOVE, pt.x - creamDx, pt.y - creamDy, t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, samples.last().x - creamDx, samples.last().y - creamDy, t0)
        }
        composeRule.waitUntil(timeoutMillis = 5000) { view.maskState == MakeoverView.MaskState.PEELABLE }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            val startY = foot.bottom - 90f
            dispatchTouch(view, MotionEvent.ACTION_DOWN, foot.centerX(), startY, t0)
            for (i in 1..12) {
                if (view.maskState != MakeoverView.MaskState.PEELABLE) break
                dispatchTouch(view, MotionEvent.ACTION_MOVE, foot.centerX(), startY - i * (foot.height() * 0.08f), t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, foot.centerX(), foot.top + 50f, t0)
        }
        composeRule.waitUntil(timeoutMillis = 5000) { view.currentStep == GameStep.COMPLETED }
        composeRule.onNodeWithContentDescription("Level Complete!").assertIsDisplayed()

        // Unlock is immediately persisted
        assertTrue(LevelProgressStorage.load(composeRule.activity).isLevel2Unlocked)

        // Go to Level Select -> verify unlocked Level 2 layout
        composeRule.onNodeWithContentDescription("Level Select").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("completedLevel1Row").assertIsDisplayed()
        composeRule.onNodeWithText("Completed").assertIsDisplayed()
        composeRule.onNodeWithTag("level1ReplayButton").assertIsDisplayed()
        composeRule.onNodeWithText("LEVEL 02").assertIsDisplayed()
        composeRule.onNodeWithText("Rough Edges").assertIsDisplayed()
        composeRule.onNodeWithText("Clean, shape, and buff the nail.").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Empty Star").assertCountEquals(3)
        composeRule.onNodeWithTag("playLevel2Button").assertIsDisplayed()

        // Test Replay Level 1
        composeRule.onNodeWithTag("level1ReplayButton").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Wipe off the mud").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Pause").performClick()
        composeRule.onNodeWithContentDescription("Level Select").performClick()
        composeRule.waitForIdle()

        // Simulate app restart (recreate activity) and verify unlock persists
        composeRule.activityRule.scenario.recreate()
        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.LEVEL_SELECT
                )
            }
        }
        composeRule.onNodeWithTag("completedLevel1Row").assertIsDisplayed()
        composeRule.onNodeWithTag("playLevel2Button").assertIsDisplayed()

        // Existing legacy save check: highest_unlocked_level=2 without boolean still unlocks Level 2
        LevelProgressStorage.clearAll(composeRule.activity)
        composeRule.activity.applicationContext
            .getSharedPreferences(LevelProgressStorage.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt("highest_unlocked_level", 2)
            .commit()
        assertTrue(LevelProgressStorage.load(composeRule.activity).isLevel2Unlocked)
    }

    @Test
    fun fullLevel2RoughEdgesGameplayAndWrongToolAudioInvariants() {
        LevelProgressStorage.markLevelCompleted(composeRule.activity, GameLevel.LEVEL_1, 3)

        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.LEVEL_SELECT
                )
            }
        }

        // Open Level 2 via Play Level 2 button
        composeRule.onNodeWithTag("playLevel2Button").performClick()
        val view = waitForView<NailMakeoverView>()
        val mat = view.getMatBoundsForTest()

        // Verify Step 1 starts with NO tool selected
        composeRule.onNodeWithText("Remove dry flakes").assertIsDisplayed()
        composeRule.onNodeWithText("Step 1 of 4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(0)
        assertNull(view.activeTool)

        // Wrong tool on a flake triggers single buzzer + ~200ms red flash
        composeRule.onNodeWithTag("nailToolTile_NAIL_BRUSH").performClick()
        composeRule.waitForIdle()
        assertEquals(0, view.wrongToolFeedbackCount)

        val firstFlake = view.getFlakesForTest().first()
        val (brushWrongFx, brushWrongFy) = NailLevelAnchors.computeFingerForWorkingPoint(
            NailToolType.NAIL_BRUSH, firstFlake.x, firstFlake.y, mat.width()
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, brushWrongFx, brushWrongFy, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, brushWrongFx + 12f, brushWrongFy + 10f, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, brushWrongFx + 12f, brushWrongFy + 10f, t0)
        }
        composeRule.mainClock.advanceTimeBy(40)
        assertEquals(1, view.wrongToolFeedbackCount)
        assertEquals(1, view.soundManager.buzzerPlayCount)
        assertFalse(firstFlake.isRemoved)
        composeRule.onNodeWithTag("wrongToolRedFlash").assertExists()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntil(timeoutMillis = 1500) {
            composeRule.onAllNodesWithTag("wrongToolRedFlash").fetchSemanticsNodes().isEmpty()
        }

        // ============================================================
        // STEP 1: REMOVE DRY FLAKES — TWEEZERS (handle-anchored, tip contact)
        // ============================================================
        composeRule.onNodeWithTag("nailToolTile_TWEEZERS").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(1)

        for (flake in view.getFlakesForTest()) {
            val (fx, fy) = NailLevelAnchors.computeFingerForWorkingPoint(
                NailToolType.TWEEZERS, flake.x, flake.y, mat.width()
            )
            assertTrue("Handle anchor must sit upper-right of flake so tips remain visible", fx > flake.x && fy < flake.y)
            composeRule.runOnUiThread {
                val t0 = SystemClock.uptimeMillis()
                dispatchTouch(view, MotionEvent.ACTION_DOWN, fx, fy, t0)
                assertNotNull("Tweezers tips must grip flake", view.getActiveFlakeForTest())
                dispatchTouch(view, MotionEvent.ACTION_MOVE, fx + 45f, fy - 55f, t0)
                dispatchTouch(view, MotionEvent.ACTION_UP, fx + 45f, fy - 55f, t0)
            }
            assertTrue("Flake ${flake.id} should be removed after lift", flake.isRemoved)
        }

        composeRule.waitForIdle()
        assertEquals(NailGameStep.CLEAN_EDGES, view.currentStep)
        assertNull("Step completion must clear active tool", view.activeTool)
        composeRule.onNodeWithText("Clean the nail edges").assertIsDisplayed()
        composeRule.onNodeWithText("Step 2 of 4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(0)

        // ============================================================
        // STEP 2: CLEAN THE NAIL EDGES — NAIL BRUSH
        // ============================================================
        composeRule.onNodeWithTag("nailToolTile_NAIL_BRUSH").performClick()
        composeRule.waitForIdle()

        val dustList = view.getDustSpotsForTest()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            val firstDust = dustList.first()
            val (fx0, fy0) = NailLevelAnchors.computeFingerForWorkingPoint(
                NailToolType.NAIL_BRUSH, firstDust.x, firstDust.y, mat.width()
            )
            dispatchTouch(view, MotionEvent.ACTION_DOWN, fx0, fy0, t0)
            // Drag off target onto corner -> sound stops immediately
            dispatchTouch(view, MotionEvent.ACTION_MOVE, mat.left + 8f, mat.top + 8f, t0)
            assertFalse("Brush sound must stop immediately when off dust target", view.soundManager.isToolSoundPlaying)

            // Sweep remaining dust spots with visible brush head
            for (dust in dustList) {
                if (view.currentStep != NailGameStep.CLEAN_EDGES) break
                val (fx, fy) = NailLevelAnchors.computeFingerForWorkingPoint(
                    NailToolType.NAIL_BRUSH, dust.x, dust.y, mat.width()
                )
                dispatchTouch(view, MotionEvent.ACTION_MOVE, fx, fy, t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, fx0, fy0, t0)
            assertFalse(view.soundManager.isToolSoundPlaying)
        }

        composeRule.waitForIdle()
        assertEquals(NailGameStep.SHAPE_NAIL, view.currentStep)
        assertNull(view.activeTool)
        composeRule.onNodeWithText("Shape the nail").assertIsDisplayed()
        composeRule.onNodeWithText("Step 3 of 4").assertIsDisplayed()

        // ============================================================
        // STEP 3: SHAPE THE NAIL — NAIL FILE
        // ============================================================
        composeRule.onNodeWithTag("nailToolTile_NAIL_FILE").performClick()
        composeRule.waitForIdle()

        val edgePts = view.getRoughEdgePointsForTest()
        val leftEdge = edgePts.first()
        val rightEdge = edgePts.last()
        val (lfx, lfy) = NailLevelAnchors.computeFingerForWorkingPoint(NailToolType.NAIL_FILE, leftEdge.x, leftEdge.y, mat.width())
        val (rfx, rfy) = NailLevelAnchors.computeFingerForWorkingPoint(NailToolType.NAIL_FILE, rightEdge.x, rightEdge.y, mat.width())

        var sawFilingParticles = false
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, lfx, lfy, t0)
            for (stroke in 0 until 12) {
                if (view.currentStep != NailGameStep.SHAPE_NAIL) break
                val targetX = if (stroke % 2 == 0) rfx else lfx
                val targetY = if (stroke % 2 == 0) rfy else lfy
                dispatchTouch(view, MotionEvent.ACTION_MOVE, targetX, targetY, t0)
                if (view.getParticlesCountForTest() > 0) {
                    sawFilingParticles = true
                }
                if (stroke == 0) {
                    assertTrue("Filing sound must play during active edge stroke", view.soundManager.isToolSoundPlaying)
                }
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, rfx, rfy, t0)
            assertFalse("Filing sound must stop immediately on lift", view.soundManager.isToolSoundPlaying)
        }
        assertTrue("Filing contact must spawn particle PNGs", sawFilingParticles)

        composeRule.waitForIdle()
        assertEquals(NailGameStep.BUFF_NAIL, view.currentStep)
        assertNull(view.activeTool)
        composeRule.onNodeWithText("Buff the nail").assertIsDisplayed()
        composeRule.onNodeWithText("Step 4 of 4").assertIsDisplayed()

        // ============================================================
        // STEP 4: BUFF THE NAIL — BUFFER -> RESULTS FLOW
        // ============================================================
        composeRule.onNodeWithTag("nailToolTile_BUFFER").performClick()
        composeRule.waitForIdle()

        val buffSamples = view.getBuffSamplePointsForTest()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            val (bx0, by0) = NailLevelAnchors.computeFingerForWorkingPoint(
                NailToolType.BUFFER, buffSamples.first().x, buffSamples.first().y, mat.width()
            )
            dispatchTouch(view, MotionEvent.ACTION_DOWN, bx0, by0, t0)
            for (pt in buffSamples) {
                if (view.getBuffCoverageForTest() >= 0.86f) break
                val (bx, by) = NailLevelAnchors.computeFingerForWorkingPoint(
                    NailToolType.BUFFER, pt.x, pt.y, mat.width()
                )
                dispatchTouch(view, MotionEvent.ACTION_MOVE, bx, by, t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, bx0, by0, t0)
        }

        assertFalse(view.soundManager.isToolSoundPlaying)
        composeRule.waitUntil(timeoutMillis = 5000) {
            view.currentStep == NailGameStep.COMPLETED
        }
        composeRule.onNodeWithContentDescription("Level Complete!").assertIsDisplayed()
        composeRule.onNodeWithText("Rough Edges").assertIsDisplayed()
        composeRule.onNodeWithText("4 of 4 steps complete").assertIsDisplayed()

        // Saved progress reflects Level 2 completion (3 stars)
        val saved = LevelProgressStorage.load(composeRule.activity)
        assertTrue(saved.level2Completed)
        assertEquals(3, saved.level2Stars)

        // Return to Level Select -> Level 2 collapses to Completed + Replay, and Level 3 (Sole Rescue) is now unlocked & expanded
        composeRule.onNodeWithContentDescription("Level Select").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("completedLevel2Row").assertIsDisplayed()
        composeRule.onNodeWithTag("level2ReplayButton").assertIsDisplayed()
        composeRule.onNodeWithText("LEVEL 03").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Sole Rescue").assertIsDisplayed()
        composeRule.onNodeWithTag("playLevel3Button").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Empty Star").assertCountEquals(3)
    }
}
