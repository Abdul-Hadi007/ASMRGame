package com.example.asmrgame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class FootAlignmentTest {

    private data class RectBounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    private fun computeFootBounds(viewW: Float, viewH: Float): RectBounds {
        val padX = viewW * 0.03f
        val padY = viewH * 0.015f
        val availW = (viewW - padX * 2f).coerceAtLeast(1f)
        val availH = (viewH - padY * 2f).coerceAtLeast(1f)

        val matAspect = 996f / 1272f
        val matW: Float
        val matH: Float
        if (availW / availH <= matAspect) {
            matW = availW
            matH = availW / matAspect
        } else {
            matH = availH
            matW = availH * matAspect
        }

        val matLeft = (viewW - matW) * 0.5f
        val matTop = (viewH - matH) * 0.5f

        val footAspect = 500f / 899f
        var footH = matH * 0.875f
        var footW = footH * footAspect
        if (footW > matW * 0.72f) {
            footW = matW * 0.72f
            footH = footW / footAspect
        }
        val footLeft = (matLeft + matW * 0.5f) - footW * 0.5f
        val footTop = matTop + (matH - footH) * 0.44f
        return RectBounds(footLeft, footTop, footLeft + footW, footTop + footH)
    }

    @Test
    fun nailsAndMudAlignAcrossPhoneAndTablet() {
        val screenSizes = listOf(
            1024f to 1365f,
            1470f to 1837f
        )

        for ((w, h) in screenSizes) {
            val foot = computeFootBounds(w, h)
            assertEquals(5, FootAnchors.NAILS.size)
            assertEquals(6, FootAnchors.MUD_SPOTS.size)

            var prevNailX = -1f
            for (nail in FootAnchors.NAILS) {
                val nx = foot.left + nail.normCenterX * foot.width
                val ny = foot.top + nail.normCenterY * foot.height
                assertTrue("${nail.name} X must be inside foot bounds", nx in foot.left..foot.right)
                assertTrue("${nail.name} Y must be in toe region (>80%)", ny in (foot.top + foot.height * 0.80f)..foot.bottom)
                assertTrue("Toes must progress left-to-right Pinky->Big", nx > prevNailX)
                prevNailX = nx
            }

            for (mud in FootAnchors.MUD_SPOTS) {
                val mx = foot.left + mud.normX * foot.width
                val my = foot.top + mud.normY * foot.height
                assertTrue("${mud.name} X must be inside foot bounds", mx in foot.left..foot.right)
                assertTrue("${mud.name} Y must be above toe nails", my in foot.top..(foot.top + foot.height * 0.78f))
            }
        }
    }

    @Test
    fun wetWipeWorkingHeadIsOffsetAboveFinger() {
        val matWidths = listOf(950f, 1400f)
        val fingerX = 520f
        val fingerY = 980f

        for (matW in matWidths) {
            val toolSize = FootAnchors.computeToolSize(matW, ToolType.WET_WIPE)
            val (anchorX, anchorY) = FootAnchors.getToolFingerAnchorNormalized(ToolType.WET_WIPE)
            val (workX, workY) = FootAnchors.getToolWorkingCenterNormalized(ToolType.WET_WIPE)

            assertEquals(0.50f, anchorX, 0.001f)
            assertEquals(0.50f, workX, 0.001f)
            assertEquals(0.50f, workY, 0.001f)
            assertTrue("Finger anchor must sit slightly below the cleaning head center", anchorY > workY)

            val (headX, headY) = FootAnchors.computeWorkingPoint(
                tool = ToolType.WET_WIPE,
                fingerX = fingerX,
                fingerY = fingerY,
                matWidth = matW
            )
            assertEquals(fingerX, headX, 0.001f)
            assertEquals(fingerY - (anchorY - workY) * toolSize, headY, 0.01f)
            assertTrue("Visible cleaning head must stay above finger without overshooting touch", headY in (fingerY - 60f)..(fingerY - 15f))
        }
    }

    @Test
    fun tweezersRotateToMatchEachHairAndDetectAtVisibleJaws() {
        val matW = 980f
        val foot = computeFootBounds(1024f, 1365f)
        val toolSize = FootAnchors.computeToolSize(matW, ToolType.TWEEZERS)
        val shaftLen = toolSize * FootAnchors.TWEEZER_SHAFT_NORM_LENGTH

        for (hair in FootAnchors.SPLINTERS) {
            val rootX = foot.left + hair.normX * foot.width
            val rootY = foot.top + hair.normY * foot.height
            val targetAngle = FootAnchors.computeTweezerTargetAngleDeg(hair.angleDeg)
            assertEquals(-90f + hair.angleDeg, targetAngle, 0.001f)

            val rad = Math.toRadians(targetAngle.toDouble())
            val fingerX = rootX - (shaftLen * cos(rad)).toFloat()
            val fingerY = rootY - (shaftLen * sin(rad)).toFloat()

            // Handle sits below the jaws/hair root so finger holds the bottom handle
            assertTrue("Tweezers handle must sit below hair root", fingerY > rootY)

            val (jawX, jawY) = FootAnchors.computeWorkingPoint(
                tool = ToolType.TWEEZERS,
                fingerX = fingerX,
                fingerY = fingerY,
                matWidth = matW,
                tweezerAngleDeg = targetAngle
            )
            assertEquals(rootX, jawX, 0.05f)
            assertEquals(rootY, jawY, 0.05f)
            assertEquals(shaftLen, hypot(jawX - fingerX, jawY - fingerY), 0.1f)
        }
    }

    @Test
    fun grinderContactPointMatchesFinger() {
        val matWidths = listOf(950f, 1400f)
        val fingerX = 612.5f
        val fingerY = 1284.2f

        for (matW in matWidths) {
            val (cxRatio, cyRatio) = FootAnchors.getToolContactNormalized(ToolType.NAIL_GRINDER)
            val toolSize = FootAnchors.computeToolSize(matW, ToolType.NAIL_GRINDER)
            val left = fingerX - cxRatio * toolSize
            val top = fingerY - cyRatio * toolSize

            val renderedContactX = left + cxRatio * toolSize
            val renderedContactY = top + cyRatio * toolSize
            assertEquals(fingerX, renderedContactX, 0.001f)
            assertEquals(fingerY, renderedContactY, 0.001f)

            val (wx, wy) = FootAnchors.computeWorkingPoint(ToolType.NAIL_GRINDER, fingerX, fingerY, matW)
            assertEquals(fingerX, wx, 0.001f)
            assertEquals(fingerY, wy, 0.001f)
        }
    }

    @Test
    fun creamTubeHoldsBodyWithVisibleNozzleBelow() {
        val matWidths = listOf(950f, 1400f)
        val fingerX = 540f
        val fingerY = 760f

        for (matW in matWidths) {
            val toolSize = FootAnchors.computeToolSize(matW, ToolType.CREAM_TUBE)
            val (anchorX, anchorY) = FootAnchors.getToolFingerAnchorNormalized(ToolType.CREAM_TUBE)
            val (nozzleXNorm, nozzleYNorm) = FootAnchors.getToolWorkingCenterNormalized(ToolType.CREAM_TUBE)

            assertEquals(0.49f, anchorX, 0.001f)
            assertEquals(0.42f, anchorY, 0.001f)
            assertEquals(0.40f, nozzleXNorm, 0.001f)
            assertEquals(0.85f, nozzleYNorm, 0.001f)
            assertTrue("Tube body finger grip must sit above the visible nozzle tip", anchorY < nozzleYNorm)

            val (nozzleX, nozzleY) = FootAnchors.computeWorkingPoint(
                tool = ToolType.CREAM_TUBE,
                fingerX = fingerX,
                fingerY = fingerY,
                matWidth = matW
            )
            assertEquals(fingerX + (nozzleXNorm - anchorX) * toolSize, nozzleX, 0.01f)
            assertEquals(fingerY + (nozzleYNorm - anchorY) * toolSize, nozzleY, 0.01f)
            assertTrue("Nozzle contact must sit clearly below finger on tube body", nozzleY > fingerY + 40f)
        }
    }

    @Test
    fun level2NailAnchorsAndToolOffsetsStayAligned() {
        val matW = 960f
        assertEquals(5, NailLevelAnchors.FLAKES.size)
        assertEquals(12, NailLevelAnchors.DUST_SPOTS.size)
        assertTrue(NailLevelAnchors.ROUGH_EDGE_POINTS.size >= 4)

        for (flake in NailLevelAnchors.FLAKES) {
            assertTrue("Flake ${flake.id} X in toe bounds", flake.normX in 0.15f..0.72f)
            assertTrue("Flake ${flake.id} Y in cuticle arch", flake.normY in 0.30f..0.62f)
        }

        // Verify Tweezers handle anchor sits upper-right while visible tips reach down-left
        val targetTipX = 480f
        val targetTipY = 620f
        val (handleX, handleY) = NailLevelAnchors.computeFingerForWorkingPoint(
            tool = NailToolType.TWEEZERS,
            workX = targetTipX,
            workY = targetTipY,
            matWidth = matW
        )
        assertTrue("Tweezers handle must stay above-right of visible tips", handleX > targetTipX && handleY < targetTipY)
        val (recomputedTipX, recomputedTipY) = NailLevelAnchors.computeWorkingPoint(
            tool = NailToolType.TWEEZERS,
            fingerX = handleX,
            fingerY = handleY,
            matWidth = matW
        )
        assertEquals(targetTipX, recomputedTipX, 0.05f)
        assertEquals(targetTipY, recomputedTipY, 0.05f)

        // Verify Brush, File, and Buffer round-trip finger <-> working head
        for (tool in listOf(NailToolType.NAIL_BRUSH, NailToolType.NAIL_FILE, NailToolType.BUFFER)) {
            val (fx, fy) = NailLevelAnchors.computeFingerForWorkingPoint(tool, 420f, 700f, matW)
            val (wx, wy) = NailLevelAnchors.computeWorkingPoint(tool, fx, fy, matW)
            assertEquals(420f, wx, 0.05f)
            assertEquals(700f, wy, 0.05f)
        }
    }

    @Test
    fun level3SoleAnchorsAndToolWorkingPointsAlign() {
        val matW = 960f
        assertEquals(6, SoleLevelAnchors.DIRT_PATCHES.size)
        assertEquals(2, SoleLevelAnchors.SHARP_OBJECTS.size)
        assertEquals(7, SoleLevelAnchors.PIMPLES.size)

        for (p in SoleLevelAnchors.PIMPLES) {
            assertTrue("Pimple ${p.id} X in sole", p.normX in 0.15f..0.82f)
            assertTrue("Pimple ${p.id} Y in sole mid region", p.normY in 0.35f..0.65f)
        }
        assertTrue(SoleLevelAnchors.SCRAPE_NORM_X in 0.35f..0.75f)
        assertTrue(SoleLevelAnchors.SCRAPE_NORM_Y in 0.78f..0.92f)

        // Pliers rotated -90 deg: handle stays right of working jaws so jaws point cleanly to target
        val (pFx, pFy) = SoleLevelAnchors.computeFingerForWorkingPoint(SoleToolType.PLIERS, 500f, 750f, matW)
        assertTrue("Pliers handle anchor must stay to the right of visible jaws", pFx > 500f)
        assertEquals(750f, pFy, 0.01f)

        // Bandage held at right wing, center gauze pad stays left of finger
        val (bFx, bFy) = SoleLevelAnchors.computeFingerForWorkingPoint(SoleToolType.BANDAGE, 560f, 1100f, matW)
        assertTrue("Bandage finger grip must stay right of center gauze pad", bFx > 560f)
        assertEquals(1100f, bFy, 0.01f)

        // All 5 tools round-trip finger <-> working tip cleanly
        for (tool in SoleToolType.entries) {
            val (fx, fy) = SoleLevelAnchors.computeFingerForWorkingPoint(tool, 480f, 820f, matW)
            val (wx, wy) = SoleLevelAnchors.computeWorkingPoint(tool, fx, fy, matW)
            assertEquals("Round-trip X for $tool", 480f, wx, 0.05f)
            assertEquals("Round-trip Y for $tool", 820f, wy, 0.05f)
        }
    }
}
