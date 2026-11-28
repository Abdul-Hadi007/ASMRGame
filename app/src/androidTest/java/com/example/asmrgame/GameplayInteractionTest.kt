package com.example.asmrgame

import android.os.SystemClock
import android.view.InputDevice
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
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.asmrgame.ui.theme.ASMRGameTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class GameplayInteractionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun findMakeoverView(root: View): MakeoverView? {
        if (root is MakeoverView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findMakeoverView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun getMakeoverView(): MakeoverView {
        var found: MakeoverView? = null
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.runOnUiThread {
                found = findMakeoverView(composeRule.activity.window.decorView)
            }
            found != null && found!!.width > 0 && found!!.height > 0
        }
        return found!!
    }

    private fun dispatchTouch(
        view: MakeoverView,
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        source: Int = InputDevice.SOURCE_TOUCHSCREEN
    ) {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(downTime, now, action, x, y, 0)
        ev.source = source
        view.onTouchEvent(ev)
        ev.recycle()
    }

    @Test
    fun wetWipeFastSwipeMouseAndPartialCleanInvariants() {
        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.GAMEPLAY
                )
            }
        }

        val view = getMakeoverView()
        val mat = view.getMatBoundsForTest()
        val foot = view.getFootBoundsForTest()
        val wipeSize = FootAnchors.computeToolSize(mat.width(), ToolType.WET_WIPE)
        val wipeOffsetY = (0.62f - 0.50f) * wipeSize

        // Verify mud overlay is truly separated (clean border pixel inside foot has ~0 mud alpha, mud spot has high alpha)
        val mudPts = view.getDirtSamplePointsForTest()
        assertTrue("Separated mud overlay must have real mud points", mudPts.size > 50)
        val sampleMudPt = mudPts[mudPts.size / 2]
        assertTrue("Sample mud point must have visible alpha", view.getDirtBitmapAlphaAtForTest(sampleMudPt.x, sampleMudPt.y) > 40)

        // Select Wet Wipe
        composeRule.onNodeWithTag("toolTile_WET_WIPE").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolType.WET_WIPE, view.activeTool)

        // 1. Test mouse drag directly on a mud patch -> clears bitmap AND updates progress
        val spot2 = view.getMudSpotsForTest()[1] // Midfoot Large
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, spot2.x, spot2.y + wipeOffsetY, t0, InputDevice.SOURCE_MOUSE)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, spot2.x + 16f, spot2.y + wipeOffsetY, t0, InputDevice.SOURCE_MOUSE)
            dispatchTouch(view, MotionEvent.ACTION_UP, spot2.x + 16f, spot2.y + wipeOffsetY, t0, InputDevice.SOURCE_MOUSE)
        }
        assertEquals("Midfoot spot pixel must be cleared to alpha 0", 0, view.getDirtBitmapAlphaAtForTest(spot2.x, spot2.y))
        assertTrue("Cleaning one spot must increment progress", view.getCleanedSampleCountForTest() > 0)
        // Partly cleaned foot MUST stay on Step 1
        assertEquals(GameStep.CLEAN_DIRT, view.currentStep)

        // 2. Test single fast swipe across the foot -> clears mud between drag endpoints AND updates progress
        val topSpot = view.getMudSpotsForTest()[0]
        val bottomSpot = view.getMudSpotsForTest()[4]
        val cleanedBeforeFastSwipe = view.getCleanedSampleCountForTest()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            // Single fast jump from above topSpot straight to below bottomSpot
            dispatchTouch(view, MotionEvent.ACTION_DOWN, topSpot.x, topSpot.y - 30f + wipeOffsetY, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, bottomSpot.x, bottomSpot.y + 30f + wipeOffsetY, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, bottomSpot.x, bottomSpot.y + 30f + wipeOffsetY, t0)
        }
        assertEquals("Fast swipe must clear mud along entire segment", 0, view.getDirtBitmapAlphaAtForTest(foot.centerX(), foot.centerY()))
        assertTrue("Fast swipe must update mission progress for intermediate points", view.getCleanedSampleCountForTest() > cleanedBeforeFastSwipe)
        assertEquals("Partly cleaned foot stays on Step 1", GameStep.CLEAN_DIRT, view.currentStep)

        // 3. Slow sweep remaining mud points -> advances to Step 2 exactly once and clears activeTool
        var stepCompletedCount = 0
        val prevListener = view.onStepCompletedListener
        view.onStepCompletedListener = { step ->
            if (step == GameStep.CLEAN_DIRT) stepCompletedCount++
            prevListener?.invoke(step)
        }

        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            val first = mudPts.first()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, first.x, first.y + wipeOffsetY, t0)
            for (pt in mudPts) {
                if (view.getDirtBitmapAlphaAtForTest(pt.x, pt.y) > 25) {
                    dispatchTouch(view, MotionEvent.ACTION_MOVE, pt.x, pt.y + wipeOffsetY, t0)
                }
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, mudPts.last().x, mudPts.last().y + wipeOffsetY, t0)
        }

        composeRule.waitForIdle()
        assertEquals("Step 1 must complete exactly once", 1, stepCompletedCount)
        assertEquals(GameStep.PLUCK_SPLINTERS, view.currentStep)
        assertNull(view.activeTool)

        // 4. Confirm Step 2 is immediately playable once Tweezers is tapped
        composeRule.onNodeWithTag("toolTile_TWEEZERS").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolType.TWEEZERS, view.activeTool)
        val firstHair = view.getSplintersForTest()[0]
        val tweezerSize = FootAnchors.computeToolSize(mat.width(), ToolType.TWEEZERS)
        val shaftLen = tweezerSize * FootAnchors.TWEEZER_SHAFT_NORM_LENGTH
        val rad = Math.toRadians((-90f + firstHair.angleDeg).toDouble())
        val hfx = firstHair.x - (shaftLen * cos(rad)).toFloat()
        val hfy = firstHair.y - (shaftLen * sin(rad)).toFloat()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, hfx, hfy, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, hfx + (80f * cos(rad)).toFloat(), hfy + (80f * sin(rad)).toFloat(), t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, hfx + (80f * cos(rad)).toFloat(), hfy + (80f * sin(rad)).toFloat(), t0)
        }
        assertTrue("Step 2 must be playable after Step 1 completes", firstHair.isRemoved)
    }

    @Test
    fun fullFourStepGameplayAndAllInteractionFixes() {
        composeRule.setContent {
            ASMRGameTheme {
                MakeoverGameScreen(
                    onBackPressed = {},
                    initialScreen = GameScreen.GAMEPLAY
                )
            }
        }

        val view = getMakeoverView()

        // ============================================================
        // 1. MANUAL TOOL SELECTION AT LEVEL START
        // ============================================================
        composeRule.onNodeWithText("Wipe off the mud").assertIsDisplayed()
        composeRule.onNodeWithText("Step 1 of 4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(0)
        assertNull("Level must start with no tool selected", view.activeTool)

        // Dragging on foot with no tool selected should do nothing and not trigger buzzer
        val spot1 = view.getMudSpotsForTest()[1]
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, spot1.x, spot1.y, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, spot1.x + 15f, spot1.y + 15f, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, spot1.x + 15f, spot1.y + 15f, t0)
        }
        assertEquals(0, view.wrongToolFeedbackCount)
        assertEquals(0, view.soundManager.buzzerPlayCount)
        assertEquals(0, view.getCleanedSampleCountForTest())

        // ============================================================
        // 2. WRONG-TOOL FEEDBACK: ONCE PER DRAG, NO EMPTY/TOOLBAR BUZZER, 200ms RED FLASH
        // ============================================================
        composeRule.onNodeWithTag("toolTile_NAIL_GRINDER").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolType.NAIL_GRINDER, view.activeTool)
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(1)
        // Tapping toolbar must NOT trigger buzzer
        assertEquals(0, view.wrongToolFeedbackCount)
        assertEquals(0, view.soundManager.buzzerPlayCount)

        // Dragging over empty mat space must NOT trigger buzzer
        val mat = view.getMatBoundsForTest()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, mat.left + 12f, mat.top + 12f, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, mat.left + 25f, mat.top + 20f, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, mat.left + 25f, mat.top + 20f, t0)
        }
        assertEquals(0, view.wrongToolFeedbackCount)
        assertEquals(0, view.soundManager.buzzerPlayCount)

        // Pause Compose animation clock so we can observe the 200ms red flash overlay deterministically
        composeRule.mainClock.autoAdvance = false
        val spot2 = view.getMudSpotsForTest()[2]
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, spot1.x, spot1.y, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, spot1.x + 10f, spot1.y + 10f, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, spot2.x, spot2.y, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, spot2.x, spot2.y, t0)
        }
        composeRule.mainClock.advanceTimeBy(40)
        assertEquals(1, view.wrongToolFeedbackCount)
        assertEquals(1, view.soundManager.buzzerPlayCount)
        assertEquals(0f, spot1.cleanProgress, 0.001f)
        assertEquals(0, view.getCleanedSampleCountForTest())
        assertFalse(view.soundManager.isToolSoundPlaying)

        // Red flash overlay appears at ~40ms and fades out after 200ms
        composeRule.onNodeWithTag("wrongToolRedFlash").assertExists()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntil(timeoutMillis = 1500) {
            composeRule.onAllNodesWithTag("wrongToolRedFlash").fetchSemanticsNodes().isEmpty()
        }

        // A second separate wrong-tool drag attempt triggers once more
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, spot1.x, spot1.y, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, spot1.x, spot1.y, t0)
        }
        assertEquals(2, view.wrongToolFeedbackCount)
        assertEquals(2, view.soundManager.buzzerPlayCount)

        // ============================================================
        // 3. STEP 1: CLEANER OFFSET, SOUND GATING, & NO AUTO-EQUIP ON FINISH
        // ============================================================
        composeRule.onNodeWithTag("toolTile_WET_WIPE").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolType.WET_WIPE, view.activeTool)

        val wipeSize = FootAnchors.computeToolSize(mat.width(), ToolType.WET_WIPE)
        val wipeOffsetY = (0.62f - 0.50f) * wipeSize
        assertTrue("Wet wipe working head should be offset above finger", wipeOffsetY > 15f)

        val fingerOnSpot1X = spot1.x
        val fingerOnSpot1Y = spot1.y + wipeOffsetY
        val headCheck = view.getWorkingContactPoint(ToolType.WET_WIPE, fingerOnSpot1X, fingerOnSpot1Y)
        assertEquals(spot1.x, headCheck.x, 0.5f)
        assertEquals(spot1.y, headCheck.y, 0.5f)

        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, fingerOnSpot1X, fingerOnSpot1Y, t0)
            assertTrue("Wipe sound must start when visible head hits mud", view.soundManager.isToolSoundPlaying)
            assertEquals(ToolSoundType.WIPE, view.soundManager.activeToolSound)
            val startCountBefore = view.soundManager.toolSoundStartCount

            // Consecutive moves on dirt must NOT overlap/restart the active sound
            dispatchTouch(view, MotionEvent.ACTION_MOVE, fingerOnSpot1X + 8f, fingerOnSpot1Y + 4f, t0)
            assertEquals(startCountBefore, view.soundManager.toolSoundStartCount)
            assertEquals(1f, spot1.cleanProgress, 0.001f)

            // Dragging away from foot onto empty mat must stop sound immediately!
            dispatchTouch(view, MotionEvent.ACTION_MOVE, mat.left + 12f, mat.top + 12f, t0)
            assertFalse("Sound must stop immediately when dragged off target", view.soundManager.isToolSoundPlaying)

            // Drag back onto mud spot 0 -> starts again; lift finger -> stops immediately!
            val spot0 = view.getMudSpotsForTest()[0]
            dispatchTouch(view, MotionEvent.ACTION_MOVE, spot0.x, spot0.y + wipeOffsetY, t0)
            assertTrue(view.soundManager.isToolSoundPlaying)
            dispatchTouch(view, MotionEvent.ACTION_UP, spot0.x, spot0.y + wipeOffsetY, t0)
            assertFalse("Releasing tool must stop sound immediately", view.soundManager.isToolSoundPlaying)
        }

        // Complete Step 1 by wiping across remaining mud sample points using the visible cleaning head offset
        composeRule.runOnUiThread {
            val samples = view.getDirtSamplePointsForTest()
            val t0 = SystemClock.uptimeMillis()
            val first = samples.first()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, first.x, first.y + wipeOffsetY, t0)
            for (pt in samples) {
                if (view.currentStep != GameStep.CLEAN_DIRT) break
                dispatchTouch(view, MotionEvent.ACTION_MOVE, pt.x, pt.y + wipeOffsetY, t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, first.x, first.y + wipeOffsetY, t0)
        }

        composeRule.waitForIdle()
        assertFalse(view.soundManager.isToolSoundPlaying)
        assertEquals(GameStep.PLUCK_SPLINTERS, view.currentStep)
        assertNull("Step completion must clear active tool and never auto-equip", view.activeTool)
        composeRule.onNodeWithText("Pluck the splinters").assertIsDisplayed()
        composeRule.onNodeWithText("Step 2 of 4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(0)

        // ============================================================
        // 4. STEP 2: TWEEZERS ORIENTATION, BOTTOM HANDLE, VISIBLE-JAW CONTACT
        // ============================================================
        composeRule.onNodeWithTag("toolTile_TWEEZERS").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolType.TWEEZERS, view.activeTool)

        val tweezerSize = FootAnchors.computeToolSize(mat.width(), ToolType.TWEEZERS)
        val shaftLen = tweezerSize * FootAnchors.TWEEZER_SHAFT_NORM_LENGTH
        val splinters = view.getSplintersForTest()
        assertEquals(3, splinters.size)

        val observedAngles = mutableListOf<Float>()
        for (hair in splinters) {
            val expectedAngle = -90f + hair.angleDeg
            val rad = Math.toRadians(expectedAngle.toDouble())
            val handleFingerX = hair.x - (shaftLen * cos(rad)).toFloat()
            val handleFingerY = hair.y - (shaftLen * sin(rad)).toFloat()
            assertTrue("Finger holds bottom handle below hair root", handleFingerY > hair.y)

            composeRule.runOnUiThread {
                val t0 = SystemClock.uptimeMillis()
                dispatchTouch(view, MotionEvent.ACTION_DOWN, handleFingerX, handleFingerY, t0)

                assertEquals(expectedAngle, view.currentTweezerAngleDeg, 0.5f)
                observedAngles.add(view.currentTweezerAngleDeg)
                val jawPt = view.getWorkingContactPoint(ToolType.TWEEZERS, handleFingerX, handleFingerY)
                assertEquals(hair.x, jawPt.x, 1.0f)
                assertEquals(hair.y, jawPt.y, 1.0f)
                assertNotNull("Visible jaws must detect hair root contact", view.getActiveSplinterForTest())
                assertEquals(1f, view.tweezerPinchAmount, 0.01f)

                val pullX = handleFingerX + (80f * cos(rad)).toFloat()
                val pullY = handleFingerY + (80f * sin(rad)).toFloat()
                dispatchTouch(view, MotionEvent.ACTION_MOVE, pullX, pullY, t0)
                dispatchTouch(view, MotionEvent.ACTION_UP, pullX, pullY, t0)
            }
            assertTrue("Hair ${hair.id} should be removed", hair.isRemoved)
        }
        assertEquals(3, observedAngles.distinct().size)

        composeRule.waitForIdle()
        assertFalse(view.soundManager.isToolSoundPlaying)
        assertEquals(GameStep.TRIM_NAILS, view.currentStep)
        assertNull("Step 2 completion must clear tool selection", view.activeTool)
        composeRule.onNodeWithText("Buff damaged nails").assertIsDisplayed()
        composeRule.onNodeWithText("Step 3 of 4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(0)

        // ============================================================
        // 5. STEP 3: NAIL GRINDER SOUND GATING & COMPLETION
        // ============================================================
        composeRule.onNodeWithTag("toolTile_NAIL_GRINDER").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolType.NAIL_GRINDER, view.activeTool)

        val nails = view.getNailsForTest()
        assertEquals(5, nails.size)

        composeRule.runOnUiThread {
            val nail0 = nails[0]
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, nail0.x, nail0.y, t0)
            assertTrue(view.soundManager.isToolSoundPlaying)
            assertEquals(ToolSoundType.GRIND, view.soundManager.activeToolSound)

            dispatchTouch(view, MotionEvent.ACTION_MOVE, mat.left + 12f, mat.top + 12f, t0)
            assertFalse(view.soundManager.isToolSoundPlaying)
            dispatchTouch(view, MotionEvent.ACTION_UP, mat.left + 12f, mat.top + 12f, t0)
        }

        composeRule.runOnUiThread {
            for (nail in nails) {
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
        assertFalse(view.soundManager.isToolSoundPlaying)
        assertEquals(GameStep.APPLY_CREAM, view.currentStep)
        assertNull("Step 3 completion must clear tool selection", view.activeTool)
        composeRule.onNodeWithText("Apply & peel mask").assertIsDisplayed()
        composeRule.onNodeWithText("Step 4 of 4").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Selected").assertCountEquals(0)

        // ============================================================
        // 6. STEP 4: CREAM NOZZLE CONTACT, DAB, NON-OVERLAP SOUND, FULL COVERAGE -> DRY -> PEEL
        // ============================================================
        composeRule.onNodeWithTag("toolTile_CREAM_TUBE").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolType.CREAM_TUBE, view.activeTool)

        val foot = view.getFootBoundsForTest()
        val creamSize = FootAnchors.computeToolSize(mat.width(), ToolType.CREAM_TUBE)
        val creamDx = (0.40f - 0.49f) * creamSize
        val creamDy = (0.85f - 0.42f) * creamSize
        assertTrue("Nozzle offset must keep finger on tube body above nozzle", creamDy > 40f)

        val dabNozzleX = foot.centerX()
        val dabNozzleY = foot.centerY()
        val dabFingerX = dabNozzleX - creamDx
        val dabFingerY = dabNozzleY - creamDy

        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            val dispenseBefore = view.soundManager.creamDispensePlayCount

            // First contact places a dab and starts tube_paste_pop.wav once
            dispatchTouch(view, MotionEvent.ACTION_DOWN, dabFingerX, dabFingerY, t0)
            assertTrue("Dab must be painted on first nozzle contact", view.getCreamBitmapAlphaAtForTest(dabNozzleX, dabNozzleY) > 0)
            assertTrue("Cream dispense sound must start when nozzle contacts foot", view.soundManager.isToolSoundPlaying)
            assertEquals(ToolSoundType.CREAM, view.soundManager.activeToolSound)
            assertEquals(dispenseBefore + 1, view.soundManager.creamDispensePlayCount)
            assertTrue(view.isDispensingCreamForTest())

            val coverageAfterDab = view.getCreamCoverageCountForTest()
            assertTrue("First contact dab must cover at least one sample point", coverageAfterDab > 0)

            // Drag a short stroke and verify re-dragging over the already-covered stroke does not add progress or retrigger sound
            dispatchTouch(view, MotionEvent.ACTION_MOVE, dabFingerX + 18f, dabFingerY, t0)
            val coverageAfterStroke = view.getCreamCoverageCountForTest()
            assertTrue(coverageAfterStroke >= coverageAfterDab)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, dabFingerX, dabFingerY, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, dabFingerX + 18f, dabFingerY, t0)
            assertEquals(dispenseBefore + 1, view.soundManager.creamDispensePlayCount)
            assertEquals("Re-dragging covered area must not add duplicate progress", coverageAfterStroke, view.getCreamCoverageCountForTest())

            // Dragging nozzle OFF the foot stops sound immediately; dab stays in place
            val offFootFingerX = (mat.left + 8f) - creamDx
            val offFootFingerY = (mat.top + 8f) - creamDy
            dispatchTouch(view, MotionEvent.ACTION_MOVE, offFootFingerX, offFootFingerY, t0)
            assertFalse("Sound must stop immediately when nozzle leaves foot", view.soundManager.isToolSoundPlaying)
            assertFalse(view.isDispensingCreamForTest())
            dispatchTouch(view, MotionEvent.ACTION_UP, offFootFingerX, offFootFingerY, t0)
            assertTrue("Cream dab must remain in place after finger release", view.getCreamBitmapAlphaAtForTest(dabNozzleX, dabNozzleY) > 0)

            // Touch down on foot again -> plays sound once; then test Pause stops it immediately
            dispatchTouch(view, MotionEvent.ACTION_DOWN, dabFingerX, dabFingerY, t0)
            assertTrue(view.soundManager.isToolSoundPlaying)
            assertEquals(ToolSoundType.CREAM, view.soundManager.activeToolSound)
        }

        composeRule.onNodeWithContentDescription("Pause").performClick()
        composeRule.waitForIdle()
        assertFalse("Pausing must stop active cream dispense sound immediately", view.soundManager.isToolSoundPlaying)
        composeRule.onNodeWithContentDescription("Resume").performClick()
        composeRule.waitForIdle()

        var sawFullCoverageState = false
        composeRule.runOnUiThread {
            val samples = view.getCreamSamplePointsForTest()
            val t0 = SystemClock.uptimeMillis()
            val first = samples.first()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, first.x - creamDx, first.y - creamDy, t0)
            for (pt in samples) {
                if (view.maskState != MakeoverView.MaskState.APPLYING) break
                dispatchTouch(view, MotionEvent.ACTION_MOVE, pt.x - creamDx, pt.y - creamDy, t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, first.x - creamDx, first.y - creamDy, t0)
            sawFullCoverageState = view.maskState == MakeoverView.MaskState.FULL_COVERAGE
        }
        assertTrue("Reaching required coverage must enter FULL_COVERAGE state", sawFullCoverageState)
        assertFalse("Dispense sound must stop on reaching full coverage", view.soundManager.isToolSoundPlaying)

        composeRule.waitUntil(timeoutMillis = 5000) {
            view.maskState == MakeoverView.MaskState.PEELABLE
        }
        composeRule.waitForIdle()
        assertNull(view.activeTool)

        val buzzBeforePeel = view.wrongToolFeedbackCount
        composeRule.onNodeWithTag("toolTile_CREAM_TUBE").performClick()
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            dispatchTouch(view, MotionEvent.ACTION_DOWN, foot.centerX(), foot.bottom - 80f, t0)
            dispatchTouch(view, MotionEvent.ACTION_MOVE, foot.centerX(), foot.top + 80f, t0)
            dispatchTouch(view, MotionEvent.ACTION_UP, foot.centerX(), foot.top + 80f, t0)
        }
        assertEquals(buzzBeforePeel + 1, view.wrongToolFeedbackCount)
        assertEquals(MakeoverView.MaskState.PEELABLE, view.maskState)

        composeRule.onNodeWithTag("toolTile_CREAM_TUBE").performClick()
        composeRule.waitForIdle()
        assertNull(view.activeTool)

        composeRule.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            val startY = foot.bottom - 90f
            dispatchTouch(view, MotionEvent.ACTION_DOWN, foot.centerX(), startY, t0)
            for (stepIdx in 1..12) {
                if (view.maskState != MakeoverView.MaskState.PEELABLE) break
                val y = startY - stepIdx * (foot.height() * 0.08f)
                dispatchTouch(view, MotionEvent.ACTION_MOVE, foot.centerX(), y, t0)
            }
            dispatchTouch(view, MotionEvent.ACTION_UP, foot.centerX(), foot.top + 50f, t0)
        }

        assertEquals(MakeoverView.MaskState.PEELED, view.maskState)
        assertFalse(view.soundManager.isToolSoundPlaying)

        composeRule.waitUntil(timeoutMillis = 5000) {
            view.currentStep == GameStep.COMPLETED
        }
        composeRule.onNodeWithContentDescription("Level Complete!").assertIsDisplayed()
    }
}
