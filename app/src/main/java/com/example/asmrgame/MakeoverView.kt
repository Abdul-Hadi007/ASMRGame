package com.example.asmrgame

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class MakeoverView private constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    externalSoundManager: SoundManager? = null
) : View(context, attrs, defStyleAttr) {

    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0
    ) : this(context, attrs, defStyleAttr, null)

    constructor(context: Context, externalSoundManager: SoundManager) :
        this(context, null, 0, externalSoundManager)

    // --- Sound and Haptics ---
    val soundManager: SoundManager = externalSoundManager ?: SoundManager(context)

    // --- Game State (Always starts with NO tool selected) ---
    var currentStep: GameStep = GameStep.CLEAN_DIRT
        private set
    var activeTool: ToolType? = null

    // Listeners for UI updates
    var onStepProgressChanged: ((GameStep, Float) -> Unit)? = null
    var onStepCompletedListener: ((GameStep) -> Unit)? = null
    var onLevelCompletedListener: (() -> Unit)? = null
    var onToolDeselectRequested: (() -> Unit)? = null
    var onWrongToolFeedback: (() -> Unit)? = null

    // Observable state for verification & testing
    var wrongToolFeedbackCount: Int = 0
        private set
    var currentTweezerAngleDeg: Float = FootAnchors.TWEEZER_DEFAULT_REST_ANGLE_DEG
        private set
    var tweezerPinchAmount: Float = 0f
        private set

    // Preview / Debug inspection flags
    var showAnchorOverlay: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    var previewPeelStage: Int? = null // null = normal gameplay, 0=full cream, 1=peel1, 2=peel2, 3=peel3
        set(value) {
            field = value
            invalidate()
        }
    var previewToolAtAnchor: Pair<ToolType, PointF>? = null
        set(value) {
            field = value
            invalidate()
        }

    // --- Shared Coordinate Space ---
    private val matBounds = RectF()
    private val footBounds = RectF()

    // --- Layers ---
    private var dirtBitmap: Bitmap? = null
    private var dirtCanvas: Canvas? = null
    private var dirtFadeAlpha: Float = 1f
    private var isDirtFadeStarted: Boolean = false

    private var creamBitmap: Bitmap? = null
    private var creamCanvas: Canvas? = null
    private var creamFadeAlpha: Float = 1f
    private var footAlphaMask: Bitmap? = null

    // Peel-off mask state
    enum class MaskState {
        APPLYING,
        FULL_COVERAGE,
        DRYING,
        PEELABLE,
        PEELED
    }
    var maskState = MaskState.APPLYING
        private set
    private var maskDryProgress = 0f
    private var maskPeelProgress = 0f
    private var creamTransitionAnimator: ValueAnimator? = null

    // Cool finishing animation state
    private var finishAnimProgress = 0f
    private var isFinishing = false

    // Interactive targets mapped in shared foot space
    private val mudSpots = mutableListOf<MudSpot>()
    private val nails = mutableListOf<ToeNail>()
    private val splinters = mutableListOf<Splinter>()
    private val dirtSamplePoints = mutableListOf<PointF>()
    private val cleanedSampleIndices = mutableSetOf<Int>()

    private val creamSamplePoints = mutableListOf<PointF>()
    private val coveredCreamIndices = mutableSetOf<Int>()

    // Particles
    private val particles = mutableListOf<Particle>()

    // Touch & Tool Tracking
    private var touchX = -100f
    private var touchY = -100f
    private var lastTouchX = -100f
    private var lastTouchY = -100f
    private var isTouching = false
    private var grinderJitterPhase = 0f
    private var wrongToolTriggeredThisDrag = false
    private var lastWorkEventTimeMs = 0L
    private var isDispensingCream = false

    private var activeSplinter: Splinter? = null
    private var hoveredSplinter: Splinter? = null

    // Hint Tracking
    private var isHintActive = false
    private var hintProgress = 0f
    private var hintAnimator: ValueAnimator? = null

    // --- Pre-allocated Paints ---
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.STROKE
        strokeWidth = 90f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var creamGlossOffsetPx = 10f
    private val creamEdgeShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 92f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(135, 198, 165, 132)
    }
    private val creamBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 82f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(242, 239, 214, 187)
    }
    private val creamInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 52f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(220, 249, 237, 222)
    }
    private val creamGlossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 18f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(215, 255, 253, 249)
    }
    private val creamDabShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(135, 198, 165, 132)
    }
    private val creamDabBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(244, 239, 214, 187)
    }
    private val creamDabInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(225, 249, 237, 222)
    }
    private val creamDabGlossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(225, 255, 253, 249)
    }
    private val maskClipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val promptPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E65100")
        textSize = 32f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        setShadowLayer(8f, 0f, 3f, Color.argb(170, 255, 255, 255))
    }
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#3E2723")
    }
    private val hairRootPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#6D4C41")
    }
    private val splinterHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(120, 229, 115, 115)
    }
    private val pinchGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.argb(210, 38, 166, 154)
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val toolShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(55, 0, 0, 0)
    }
    private val layerAlphaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val victoryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E65100")
        textSize = 36f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    // Debug Anchor Overlay Paints
    private val debugNailBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#E91E63")
    }
    private val debugNailFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(45, 233, 30, 99)
    }
    private val debugMudCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        color = Color.parseColor("#0288D1")
    }
    private val debugMudFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(40, 2, 136, 209)
    }
    private val debugCrosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.WHITE
    }
    private val debugLabelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(210, 38, 50, 56)
    }
    private val debugLabelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private var frameTickScheduled = false
    private val frameRunnable = object : Runnable {
        override fun run() {
            frameTickScheduled = false
            val needsUpdate = updateFrame()
            if (needsUpdate) {
                invalidate()
            }
            if (!isInEditMode && (isTouching || particles.isNotEmpty() || soundManager.isToolSoundPlaying)) {
                frameTickScheduled = true
                postDelayed(this, 16)
            }
        }
    }

    private fun ensureFrameTickRunning() {
        if (!isInEditMode && !frameTickScheduled) {
            frameTickScheduled = true
            postDelayed(frameRunnable, 16)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        SpriteManager.load(context)
        buildSharedCoordinateSpace(w.toFloat(), h.toFloat())
        initDirtLayer(w, h)
        initCreamLayer(w, h)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            cancelActiveTouchAndStopSounds()
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameRunnable)
        frameTickScheduled = false
        cancelActiveTouchAndStopSounds()
        super.onDetachedFromWindow()
    }

    /**
     * Computes matBounds and footBounds using the exact aspect ratios of treatment_mat (996x1272)
     * and the visible foot artwork (500x899), ensuring identical alignment across all screen sizes.
     */
    private fun buildSharedCoordinateSpace(w: Float, h: Float) {
        val padX = w * 0.03f
        val padY = h * 0.015f
        val availW = (w - padX * 2f).coerceAtLeast(1f)
        val availH = (h - padY * 2f).coerceAtLeast(1f)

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

        val matLeft = (w - matW) * 0.5f
        val matTop = (h - matH) * 0.5f
        matBounds.set(matLeft, matTop, matLeft + matW, matTop + matH)

        // Foot visible aspect = 500 / 899 = 0.55617
        val footAspect = 500f / 899f
        var footH = matH * 0.875f
        var footW = footH * footAspect
        if (footW > matW * 0.72f) {
            footW = matW * 0.72f
            footH = footW / footAspect
        }
        val footLeft = matBounds.centerX() - footW * 0.5f
        val footTop = matBounds.top + (matH - footH) * 0.44f
        footBounds.set(footLeft, footTop, footLeft + footW, footTop + footH)

        // Dynamically scale interactive brush strokes and text
        erasePaint.strokeWidth = footW * 0.22f
        creamEdgeShadowPaint.strokeWidth = footW * 0.215f
        creamBodyPaint.strokeWidth = footW * 0.19f
        creamInnerPaint.strokeWidth = footW * 0.12f
        creamGlossPaint.strokeWidth = footW * 0.042f
        creamGlossOffsetPx = footW * 0.024f
        promptPaint.textSize = (w * 0.036f).coerceIn(22f, 40f)
        victoryTextPaint.textSize = (w * 0.045f).coerceIn(26f, 46f)
        debugLabelTextPaint.textSize = (footW * 0.042f).coerceIn(14f, 26f)

        // Build FootAlphaMask for keeping cream application & foot hit checks strictly inside foot contour
        SpriteManager.cleanFoot?.let { cleanBmp ->
            val mask = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val mc = Canvas(mask)
            mc.drawBitmap(cleanBmp, null, footBounds, null)
            footAlphaMask = mask
        }

        // 1. Map the 5 Nails from shared normalized coordinates
        nails.clear()
        for (a in FootAnchors.NAILS) {
            val rect = RectF(
                footBounds.left + a.normLeft * footW,
                footBounds.top + a.normTop * footH,
                footBounds.left + a.normRight * footW,
                footBounds.top + a.normBottom * footH
            )
            nails.add(
                ToeNail(
                    index = a.index,
                    name = a.name,
                    x = footBounds.left + a.normCenterX * footW,
                    y = footBounds.top + a.normCenterY * footH,
                    bounds = rect,
                    radiusX = rect.width() * 0.5f,
                    radiusY = rect.height() * 0.5f,
                    rotationDeg = a.rotationDeg,
                    trimProgress = 0f
                )
            )
        }

        // 2. Map the 6 Mud Spots from shared normalized coordinates
        mudSpots.clear()
        for (m in FootAnchors.MUD_SPOTS) {
            mudSpots.add(
                MudSpot(
                    id = m.id,
                    name = m.name,
                    x = footBounds.left + m.normX * footW,
                    y = footBounds.top + m.normY * footH,
                    radius = m.radiusRatio * footW,
                    cleanProgress = 0f
                )
            )
        }

        // 3. Map the 3 Angled Hairs/Splinters from shared normalized coordinates
        splinters.clear()
        for (s in FootAnchors.SPLINTERS) {
            splinters.add(
                Splinter(
                    id = s.id,
                    x = footBounds.left + s.normX * footW,
                    y = footBounds.top + s.normY * footH,
                    angleDeg = s.angleDeg,
                    length = s.lengthRatio * footH
                )
            )
        }

        // 4. Sample grid inside the real foot silhouette for overall cream coverage
        creamSamplePoints.clear()
        val gridStep = footW * 0.075f
        val mask = footAlphaMask
        var sx = footBounds.left + footW * 0.12f
        while (sx <= footBounds.right - footW * 0.12f) {
            var sy = footBounds.top + footH * 0.06f
            while (sy <= footBounds.top + footH * 0.78f) {
                val insideFoot = if (mask != null && sx >= 0f && sy >= 0f && sx < mask.width && sy < mask.height) {
                    Color.alpha(mask.getPixel(sx.toInt(), sy.toInt())) > 25
                } else {
                    val dx = (sx - footBounds.centerX()) / (footW * 0.42f)
                    val dy = (sy - (footBounds.top + footH * 0.44f)) / (footH * 0.42f)
                    dx * dx + dy * dy <= 1.0f
                }
                if (insideFoot) {
                    creamSamplePoints.add(PointF(sx, sy))
                }
                sy += gridStep
            }
            sx += gridStep
        }
        coveredCreamIndices.clear()
    }

    private fun initDirtLayer(w: Int, h: Int) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cvs = Canvas(bmp)

        SpriteManager.dirtOnlyFoot?.let { dirtBmp ->
            cvs.drawBitmap(dirtBmp, null, footBounds, null)
        }

        dirtBitmap = bmp
        dirtCanvas = cvs
        dirtFadeAlpha = 1f
        isDirtFadeStarted = false

        // Build mud sample points directly from the rendered mud pixels so rendering and progress share one source of truth
        dirtSamplePoints.clear()
        cleanedSampleIndices.clear()
        if (SpriteManager.dirtOnlyFoot != null && footBounds.width() > 0f && footBounds.height() > 0f) {
            val step = maxOf(6, (footBounds.width() * 0.03f).toInt())
            val startX = footBounds.left.toInt().coerceIn(0, w - 1)
            val endX = footBounds.right.toInt().coerceIn(0, w - 1)
            val startY = footBounds.top.toInt().coerceIn(0, h - 1)
            val endY = footBounds.bottom.toInt().coerceIn(0, h - 1)
            var py = startY
            while (py <= endY) {
                var px = startX
                while (px <= endX) {
                    if (Color.alpha(bmp.getPixel(px, py)) > 45) {
                        dirtSamplePoints.add(PointF(px.toFloat(), py.toFloat()))
                    }
                    px += step
                }
                py += step
            }
        }
        if (dirtSamplePoints.isEmpty()) {
            for (spot in mudSpots) {
                dirtSamplePoints.add(PointF(spot.x, spot.y))
            }
        }
    }

    private fun initCreamLayer(w: Int, h: Int) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        creamBitmap = bmp
        creamCanvas = Canvas(bmp)
        creamFadeAlpha = 1f
    }

    private fun updateFrame(): Boolean {
        var changed = false
        if (activeTool == ToolType.NAIL_GRINDER && isTouching && currentStep == GameStep.TRIM_NAILS) {
            grinderJitterPhase += 0.65f
            val tip = getWorkingContactPoint(ToolType.NAIL_GRINDER, touchX, touchY)
            grindNailAt(tip.x, tip.y, fromContinuousTick = true)
            changed = true
        } else if (isTouching &&
            soundManager.isToolSoundPlaying &&
            soundManager.activeToolSound != ToolSoundType.CREAM
        ) {
            // Stop continuous drag sound promptly if player pauses movement without lifting finger
            if (System.currentTimeMillis() - lastWorkEventTimeMs > 140L) {
                soundManager.stopToolSound()
            }
        }

        val iter = particles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            if (!p.update()) {
                iter.remove()
            }
            changed = true
        }
        return changed
    }

    // --- Working Contact Point & Tweezers Kinematics ---

    fun getWorkingContactPoint(tool: ToolType, fingerX: Float, fingerY: Float): PointF {
        val (wx, wy) = FootAnchors.computeWorkingPoint(
            tool = tool,
            fingerX = fingerX,
            fingerY = fingerY,
            matWidth = matBounds.width().coerceAtLeast(320f),
            tweezerAngleDeg = currentTweezerAngleDeg
        )
        return PointF(wx, wy)
    }

    private fun getTweezerShaftLengthPx(): Float {
        val toolSize = FootAnchors.computeToolSize(matBounds.width().coerceAtLeast(320f), ToolType.TWEEZERS)
        return toolSize * FootAnchors.TWEEZER_SHAFT_NORM_LENGTH
    }

    private fun updateTweezerOrientation(fingerX: Float, fingerY: Float, snap: Boolean) {
        val locked = activeSplinter
        if (locked != null && !locked.isRemoved) {
            val targetAngle = FootAnchors.computeTweezerTargetAngleDeg(locked.angleDeg)
            currentTweezerAngleDeg = if (snap) targetAngle else lerpAngleDeg(currentTweezerAngleDeg, targetAngle, 0.5f)
            tweezerPinchAmount = 1f
            return
        }

        val shaftLen = getTweezerShaftLengthPx()
        val currJaw = getWorkingContactPoint(ToolType.TWEEZERS, fingerX, fingerY)
        val neutralJawX = fingerX
        val neutralJawY = fingerY - shaftLen
        val maxSearchRadius = maxOf(footBounds.width() * 0.65f, 260f)

        var bestSplinter: Splinter? = null
        var bestDist = Float.MAX_VALUE
        for (s in splinters) {
            if (s.isRemoved) continue
            val dCurr = hypot(currJaw.x - s.x, currJaw.y - s.y)
            val dNeutral = hypot(neutralJawX - s.x, neutralJawY - s.y)
            val d = minOf(dCurr, dNeutral)
            if (d < bestDist) {
                bestDist = d
                bestSplinter = s
            }
        }

        // Hysteresis so hovering between two hairs never oscillates
        val prevHover = hoveredSplinter
        val chosen = if (prevHover != null && !prevHover.isRemoved && bestSplinter != null && prevHover !== bestSplinter) {
            val prevDist = minOf(
                hypot(currJaw.x - prevHover.x, currJaw.y - prevHover.y),
                hypot(neutralJawX - prevHover.x, neutralJawY - prevHover.y)
            )
            if (prevDist <= bestDist + 24f && prevDist <= maxSearchRadius) prevHover else bestSplinter
        } else {
            bestSplinter
        }

        if (chosen != null && minOf(
                hypot(currJaw.x - chosen.x, currJaw.y - chosen.y),
                hypot(neutralJawX - chosen.x, neutralJawY - chosen.y)
            ) <= maxSearchRadius
        ) {
            hoveredSplinter = chosen
            val targetAngle = FootAnchors.computeTweezerTargetAngleDeg(chosen.angleDeg)
            currentTweezerAngleDeg = if (snap) {
                targetAngle
            } else {
                lerpAngleDeg(currentTweezerAngleDeg, targetAngle, 0.40f)
            }
            val updatedJaw = getWorkingContactPoint(ToolType.TWEEZERS, fingerX, fingerY)
            val distToRoot = hypot(updatedJaw.x - chosen.x, updatedJaw.y - chosen.y)
            tweezerPinchAmount = if (distToRoot < 55f) {
                ((55f - distToRoot) / 55f * 0.55f).coerceIn(0f, 0.55f)
            } else {
                0f
            }
        } else {
            hoveredSplinter = null
            val restAngle = FootAnchors.TWEEZER_DEFAULT_REST_ANGLE_DEG
            currentTweezerAngleDeg = if (snap) restAngle else lerpAngleDeg(currentTweezerAngleDeg, restAngle, 0.25f)
            tweezerPinchAmount = 0f
        }
    }

    private fun lerpAngleDeg(current: Float, target: Float, factor: Float): Float {
        var delta = ((target - current + 540f) % 360f) - 180f
        if (delta < -180f) delta += 360f
        return current + delta * factor
    }

    // --- Main Rendering ---

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 0. Draw Treatment Mat Background
        SpriteManager.treatmentMat?.let { mat ->
            canvas.drawBitmap(mat, null, matBounds, null)
        }

        // Handle explicit Preview Stage inspection (for verifying stationary foot across peel frames)
        val peelStage = previewPeelStage
        if (peelStage != null) {
            val frameBmp = when (peelStage) {
                0 -> SpriteManager.creamFullFoot
                1 -> SpriteManager.peelFrame1
                2 -> SpriteManager.peelFrame2
                3 -> SpriteManager.peelFrame3
                else -> SpriteManager.cleanHappyFoot ?: SpriteManager.cleanFoot
            }
            if (frameBmp != null) {
                canvas.drawBitmap(frameBmp, null, footBounds, null)
            }
            if (showAnchorOverlay) {
                drawAnchorDebugOverlay(canvas)
            }
            return
        }

        // 1. Draw Clean Base Foot
        SpriteManager.cleanFoot?.let { cleanBmp ->
            canvas.drawBitmap(cleanBmp, null, footBounds, null)
        }

        // 2. Draw Mud/Dirt Layer (PorterDuff.Mode.CLEAR holes reveal clean skin beneath)
        dirtBitmap?.let { bmp ->
            if (dirtFadeAlpha > 0f) {
                layerAlphaPaint.alpha = (dirtFadeAlpha * 255).toInt().coerceIn(0, 255)
                layerAlphaPaint.colorFilter = null
                canvas.drawBitmap(bmp, 0f, 0f, layerAlphaPaint)
            }
        }

        // 3. Draw 5 Damaged Overgrown Nails aligned 1:1 on their toes
        drawDamagedNails(canvas)

        // 4. Draw Angled Hairs / Splinters (Tweezers target)
        drawSplinters(canvas)

        // 5. Draw Cream / Peel-off Animation Layer
        drawCreamAndPeelLayer(canvas)

        // 6. Draw Hint Pulse (if active)
        if (isHintActive) {
            drawHintGuidance(canvas)
        }

        // 7. Draw Debug Anchor Overlay (if enabled in Preview)
        if (showAnchorOverlay) {
            drawAnchorDebugOverlay(canvas)
        }

        // 8. Draw Particles
        drawParticles(canvas)

        // 9. Peel prompt & Finishing Victory Banner
        val cx = footBounds.centerX()
        if (maskState == MaskState.PEELABLE && currentStep == GameStep.APPLY_CREAM) {
            canvas.drawText("✨ Mask is dry! Drag upward to peel! ✨", cx, footBounds.bottom + 36f, promptPaint)
        }

        if (finishAnimProgress > 0f) {
            drawFinishingCelebration(canvas, cx, footBounds.centerY())
        }

        // 10. Draw Active Tool
        val previewTool = previewToolAtAnchor
        if (previewTool != null) {
            if (previewTool.first == ToolType.TWEEZERS) {
                updateTweezerOrientation(previewTool.second.x, previewTool.second.y, snap = true)
            }
            drawActiveTool(canvas, previewTool.first, previewTool.second.x, previewTool.second.y)
        } else if (isTouching) {
            activeTool?.let { tool ->
                drawActiveTool(canvas, tool, touchX, touchY)
            }
        }
    }

    private fun drawDamagedNails(canvas: Canvas) {
        val nailSprites = SpriteManager.damagedNails
        for ((idx, nail) in nails.withIndex()) {
            val remain = 1f - nail.trimProgress
            if (remain <= 0.01f) continue

            val sprite = nailSprites.getOrNull(idx) ?: continue
            layerAlphaPaint.alpha = (remain * 255).toInt().coerceIn(0, 255)
            layerAlphaPaint.colorFilter = null
            canvas.drawBitmap(sprite, null, nail.bounds, layerAlphaPaint)
        }
    }

    private fun drawSplinters(canvas: Canvas) {
        for (splinter in splinters) {
            if (splinter.isRemoved) continue

            canvas.save()
            canvas.translate(splinter.x, splinter.y)
            canvas.rotate(splinter.angleDeg)

            val haloRadius = 15f * (1f - (splinter.pullDistance / 80f)).coerceAtLeast(0.35f)
            canvas.drawCircle(0f, 0f, haloRadius, splinterHaloPaint)

            val currentOffset = -splinter.pullDistance
            // Hair follicle root dot
            canvas.drawCircle(0f, currentOffset, 4.2f, hairRootPaint)

            // Tapered angled hair shaft rooted at (0, currentOffset) extending to (0, currentOffset - length)
            val path = Path().apply {
                moveTo(-2.6f, currentOffset)
                lineTo(2.6f, currentOffset)
                quadTo(1.8f, currentOffset - splinter.length * 0.55f, 0f, currentOffset - splinter.length)
                quadTo(-1.2f, currentOffset - splinter.length * 0.55f, -2.6f, currentOffset)
                close()
            }
            canvas.drawPath(path, hairPaint)
            canvas.restore()
        }
    }

    private fun drawCreamAndPeelLayer(canvas: Canvas) {
        when (maskState) {
            MaskState.APPLYING -> {
                creamBitmap?.let { bmp ->
                    val saveId = canvas.saveLayer(footBounds, null)
                    canvas.drawBitmap(bmp, 0f, 0f, null)
                    footAlphaMask?.let { mask ->
                        canvas.drawBitmap(mask, 0f, 0f, maskClipPaint)
                    }
                    canvas.restoreToCount(saveId)
                }
            }
            MaskState.FULL_COVERAGE -> {
                val fullApply = SpriteManager.creamApplyFull ?: SpriteManager.creamFullFoot
                if (fullApply != null) {
                    layerAlphaPaint.alpha = 255
                    layerAlphaPaint.colorFilter = null
                    canvas.drawBitmap(fullApply, null, footBounds, layerAlphaPaint)
                } else {
                    creamBitmap?.let { bmp ->
                        val saveId = canvas.saveLayer(footBounds, null)
                        canvas.drawBitmap(bmp, 0f, 0f, null)
                        footAlphaMask?.let { mask ->
                            canvas.drawBitmap(mask, 0f, 0f, maskClipPaint)
                        }
                        canvas.restoreToCount(saveId)
                    }
                }
            }
            MaskState.DRYING -> {
                val preDryBmp = SpriteManager.creamApplyFull
                if (preDryBmp != null) {
                    layerAlphaPaint.alpha = ((1f - maskDryProgress) * 255).toInt().coerceIn(0, 255)
                    layerAlphaPaint.colorFilter = null
                    canvas.drawBitmap(preDryBmp, null, footBounds, layerAlphaPaint)
                } else {
                    creamBitmap?.let { bmp ->
                        layerAlphaPaint.alpha = ((1f - maskDryProgress) * 255).toInt().coerceIn(0, 255)
                        layerAlphaPaint.colorFilter = null
                        val saveId = canvas.saveLayer(footBounds, null)
                        canvas.drawBitmap(bmp, 0f, 0f, layerAlphaPaint)
                        footAlphaMask?.let { mask ->
                            canvas.drawBitmap(mask, 0f, 0f, maskClipPaint)
                        }
                        canvas.restoreToCount(saveId)
                    }
                }
                SpriteManager.creamFullFoot?.let { fullBmp ->
                    layerAlphaPaint.alpha = (maskDryProgress * 255).toInt().coerceIn(0, 255)
                    val dryTint = Color.argb((maskDryProgress * 45).toInt(), 191, 54, 12)
                    layerAlphaPaint.colorFilter = PorterDuffColorFilter(dryTint, PorterDuff.Mode.SRC_ATOP)
                    canvas.drawBitmap(fullBmp, null, footBounds, layerAlphaPaint)
                    layerAlphaPaint.colorFilter = null
                }
            }
            MaskState.PEELABLE -> {
                val frameBmp = when {
                    maskPeelProgress < 0.18f -> SpriteManager.creamFullFoot
                    maskPeelProgress < 0.45f -> SpriteManager.peelFrame1
                    maskPeelProgress < 0.72f -> SpriteManager.peelFrame2
                    else -> SpriteManager.peelFrame3
                }
                frameBmp?.let { bmp ->
                    layerAlphaPaint.alpha = 255
                    layerAlphaPaint.colorFilter = null
                    canvas.drawBitmap(bmp, null, footBounds, layerAlphaPaint)
                }
            }
            MaskState.PEELED -> {
                val happyFoot = SpriteManager.cleanHappyFoot ?: SpriteManager.cleanFoot
                happyFoot?.let { bmp ->
                    layerAlphaPaint.alpha = 255
                    layerAlphaPaint.colorFilter = null
                    canvas.drawBitmap(bmp, null, footBounds, layerAlphaPaint)
                }
                SpriteManager.fxHappyReaction?.let { badge ->
                    val badgeSize = footBounds.width() * 0.28f
                    val badgeRect = RectF(
                        footBounds.right - badgeSize * 0.35f,
                        footBounds.top + footBounds.height() * 0.10f,
                        footBounds.right + badgeSize * 0.65f,
                        footBounds.top + footBounds.height() * 0.10f + badgeSize
                    )
                    canvas.drawBitmap(badge, null, badgeRect, null)
                }
            }
        }
    }

    private fun drawFinishingCelebration(canvas: Canvas, cx: Float, cy: Float) {
        val maxR = hypot(width.toFloat(), height.toFloat()) * 0.55f
        for (ring in 0..2) {
            val ringProg = (finishAnimProgress * 1.4f - ring * 0.22f).coerceIn(0f, 1f)
            if (ringProg > 0f && ringProg < 1f) {
                val ringRadius = maxR * ringProg
                val ringAlpha = ((1f - ringProg) * 200).toInt()
                ringPaint.strokeWidth = 14f * (1f - ringProg)
                ringPaint.color = Color.argb(ringAlpha, 255, 215, 0)
                canvas.drawCircle(cx, cy, ringRadius, ringPaint)
            }
        }

        if (finishAnimProgress in 0.15f..0.95f) {
            val bannerAlpha = if (finishAnimProgress < 0.45f) {
                ((finishAnimProgress - 0.15f) / 0.3f * 255).toInt()
            } else {
                ((0.95f - finishAnimProgress) / 0.5f * 255).toInt()
            }.coerceIn(0, 255)

            victoryTextPaint.alpha = bannerAlpha
            victoryTextPaint.setShadowLayer(14f, 0f, 4f, Color.argb(bannerAlpha, 255, 238, 88))
            canvas.drawText("✨ PERFECT RESTORATION! ✨", cx, footBounds.centerY(), victoryTextPaint)
        }
    }

    private fun drawAnchorDebugOverlay(canvas: Canvas) {
        for (spot in mudSpots) {
            canvas.drawCircle(spot.x, spot.y, spot.radius, debugMudFillPaint)
            canvas.drawCircle(spot.x, spot.y, spot.radius, debugMudCirclePaint)
            canvas.drawLine(spot.x - 10f, spot.y, spot.x + 10f, spot.y, debugCrosshairPaint)
            canvas.drawLine(spot.x, spot.y - 10f, spot.x, spot.y + 10f, debugCrosshairPaint)

            val label = "M${spot.id}"
            val tw = debugLabelTextPaint.measureText(label)
            val pill = RectF(spot.x - tw * 0.65f, spot.y - 28f, spot.x + tw * 0.65f, spot.y - 4f)
            canvas.drawRoundRect(pill, 6f, 6f, debugLabelBgPaint)
            canvas.drawText(label, spot.x, spot.y - 9f, debugLabelTextPaint)
        }

        for ((idx, nail) in nails.withIndex()) {
            canvas.drawRect(nail.bounds, debugNailFillPaint)
            canvas.drawRect(nail.bounds, debugNailBoxPaint)
            canvas.drawLine(nail.x - 8f, nail.y, nail.x + 8f, nail.y, debugCrosshairPaint)
            canvas.drawLine(nail.x, nail.y - 8f, nail.x, nail.y + 8f, debugCrosshairPaint)

            val label = "N${idx + 1}"
            val tw = debugLabelTextPaint.measureText(label)
            val ly = nail.bounds.bottom + 24f
            val pill = RectF(nail.x - tw * 0.65f, ly - 20f, nail.x + tw * 0.65f, ly + 4f)
            canvas.drawRoundRect(pill, 6f, 6f, debugLabelBgPaint)
            canvas.drawText(label, nail.x, ly - 1f, debugLabelTextPaint)
        }
    }

    // --- Active Tool Rendering ---

    private fun drawActiveTool(
        canvas: Canvas,
        tool: ToolType,
        fingerX: Float,
        fingerY: Float
    ) {
        val sprite = when (tool) {
            ToolType.NAIL_GRINDER -> SpriteManager.toolUseGrinder
            ToolType.WET_WIPE -> SpriteManager.toolUseWipes
            ToolType.TWEEZERS -> SpriteManager.toolUseTweezers
            ToolType.CREAM_TUBE -> {
                if (isDispensingCream) {
                    SpriteManager.toolUseCreamApplying ?: SpriteManager.toolUseCreamOpen
                } else {
                    SpriteManager.toolUseCreamOpen ?: SpriteManager.toolUseCreamApplying
                }
            }
        } ?: return

        val toolSize = FootAnchors.computeToolSize(matBounds.width().coerceAtLeast(320f), tool)

        if (tool == ToolType.TWEEZERS) {
            val hx = FootAnchors.TWEEZER_HANDLE_NORM_X
            val hy = FootAnchors.TWEEZER_HANDLE_NORM_Y
            val localRect = RectF(
                -hx * toolSize,
                -hy * toolSize,
                (1f - hx) * toolSize,
                (1f - hy) * toolSize
            )
            // Squeeze perpendicular to shaft so jaws visibly close on the hair root while handle stays anchored
            val jawScaleY = 1f - 0.24f * tweezerPinchAmount

            // Shadow
            canvas.save()
            canvas.translate(fingerX + 8f, fingerY + 12f)
            canvas.rotate(currentTweezerAngleDeg)
            canvas.scale(1f, jawScaleY)
            canvas.rotate(-FootAnchors.TWEEZER_NATURAL_ANGLE_DEG)
            canvas.drawBitmap(sprite, null, localRect, toolShadowPaint)
            canvas.restore()

            // Crisp rotated tweezers anchored by bottom handle at (fingerX, fingerY)
            canvas.save()
            canvas.translate(fingerX, fingerY)
            canvas.rotate(currentTweezerAngleDeg)
            canvas.scale(1f, jawScaleY)
            canvas.rotate(-FootAnchors.TWEEZER_NATURAL_ANGLE_DEG)
            canvas.drawBitmap(sprite, null, localRect, null)
            canvas.restore()

            // Subtle grip indicator right at visible jaws when pinching a hair
            if (activeSplinter != null || tweezerPinchAmount > 0.45f) {
                val jawPt = getWorkingContactPoint(ToolType.TWEEZERS, fingerX, fingerY)
                pinchGlowPaint.alpha = (tweezerPinchAmount * 220).toInt().coerceIn(0, 220)
                canvas.drawCircle(jawPt.x, jawPt.y, 12f * (1.2f - 0.35f * tweezerPinchAmount), pinchGlowPaint)
            }
            return
        }

        val (anchorXRatio, anchorYRatio) = FootAnchors.getToolFingerAnchorNormalized(tool)
        val jitterX = if (tool == ToolType.NAIL_GRINDER && isTouching) cos(grinderJitterPhase) * 2.5f else 0f
        val jitterY = if (tool == ToolType.NAIL_GRINDER && isTouching) sin(grinderJitterPhase * 1.3f) * 2.5f else 0f

        val left = fingerX - anchorXRatio * toolSize + jitterX
        val top = fingerY - anchorYRatio * toolSize + jitterY
        val destRect = RectF(left, top, left + toolSize, top + toolSize)

        val shadowRect = RectF(destRect).apply { offset(8f, 12f) }
        canvas.drawBitmap(sprite, null, shadowRect, toolShadowPaint)
        canvas.drawBitmap(sprite, null, destRect, null)
    }

    // --- Particles & Hint ---

    private fun drawParticles(canvas: Canvas) {
        val goldSparkle = SpriteManager.fxGoldenSparkle
        val creamSparkle = SpriteManager.fxCreamSparkle

        for (p in particles) {
            particlePaint.color = p.color
            particlePaint.alpha = (p.alpha * 255).toInt().coerceIn(0, 255)

            when (p.type) {
                ParticleType.SPARKLE -> {
                    val bmp = if (p.color == Color.parseColor("#FFE082")) creamSparkle else goldSparkle
                    if (bmp != null) {
                        canvas.save()
                        canvas.rotate(p.rotation, p.x, p.y)
                        val r = p.size * 1.4f
                        layerAlphaPaint.alpha = (p.alpha * 255).toInt().coerceIn(0, 255)
                        canvas.drawBitmap(bmp, null, RectF(p.x - r, p.y - r, p.x + r, p.y + r), layerAlphaPaint)
                        canvas.restore()
                    } else {
                        drawStar(canvas, p.x, p.y, p.size, p.rotation, particlePaint)
                    }
                }
                ParticleType.CONFETTI -> {
                    canvas.save()
                    canvas.translate(p.x, p.y)
                    canvas.rotate(p.rotation)
                    canvas.drawRect(-p.size, -p.size * 0.5f, p.size, p.size * 0.5f, particlePaint)
                    canvas.restore()
                }
                else -> {
                    canvas.drawCircle(p.x, p.y, p.size, particlePaint)
                }
            }
        }
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, radius: Float, rot: Float, paint: Paint) {
        val path = Path()
        val numPoints = 4
        val innerRadius = radius * 0.35f
        for (i in 0 until numPoints * 2) {
            val r = if (i % 2 == 0) radius else innerRadius
            val angle = rot + (i * Math.PI / numPoints).toFloat()
            val px = cx + cos(angle) * r
            val py = cy + sin(angle) * r
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawHintGuidance(canvas: Canvas) {
        val target = getHintTargetPoint() ?: return
        val pulseRadius = 32f + 22f * hintProgress
        ringPaint.strokeWidth = 6f
        ringPaint.color = Color.parseColor("#FFCA28")
        ringPaint.alpha = ((1f - hintProgress) * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(target.x, target.y, pulseRadius, ringPaint)

        particlePaint.color = Color.parseColor("#FFA000")
        particlePaint.alpha = 255
        drawStar(canvas, target.x, target.y - 42f + 10f * hintProgress, 18f, hintProgress * 180f, particlePaint)
    }

    private fun getHintTargetPoint(): PointF? {
        return when (currentStep) {
            GameStep.CLEAN_DIRT -> {
                val bmp = dirtBitmap
                if (bmp != null) {
                    dirtSamplePoints.firstOrNull { pt ->
                        val px = pt.x.toInt().coerceIn(0, bmp.width - 1)
                        val py = pt.y.toInt().coerceIn(0, bmp.height - 1)
                        Color.alpha(bmp.getPixel(px, py)) > 25
                    } ?: mudSpots.firstOrNull { it.cleanProgress < 1f }?.let { PointF(it.x, it.y) }
                    ?: PointF(footBounds.centerX(), footBounds.centerY())
                } else {
                    mudSpots.firstOrNull { it.cleanProgress < 1f }?.let { PointF(it.x, it.y) }
                        ?: PointF(footBounds.centerX(), footBounds.centerY())
                }
            }
            GameStep.PLUCK_SPLINTERS -> {
                splinters.firstOrNull { !it.isRemoved }?.let { PointF(it.x, it.y) }
            }
            GameStep.TRIM_NAILS -> {
                nails.firstOrNull { it.trimProgress < 1f }?.let { PointF(it.x, it.y) }
            }
            GameStep.APPLY_CREAM -> {
                creamSamplePoints.firstOrNull { !coveredCreamIndices.contains(creamSamplePoints.indexOf(it)) }
                    ?: PointF(footBounds.centerX(), footBounds.centerY())
            }
            GameStep.COMPLETED -> null
        }
    }

    // --- Touch Interaction ---

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        touchX = event.x
        touchY = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTouching = true
                wrongToolTriggeredThisDrag = false
                lastTouchX = touchX
                lastTouchY = touchY
                handleTouchDown(touchX, touchY)
                ensureFrameTickRunning()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                isTouching = true
                handleTouchMove(lastTouchX, lastTouchY, touchX, touchY)
                lastTouchX = touchX
                lastTouchY = touchY
                ensureFrameTickRunning()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTouching = false
                wrongToolTriggeredThisDrag = false
                handleTouchUp()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun isCurrentToolValidForState(): Boolean {
        val tool = activeTool ?: return false
        return when (currentStep) {
            GameStep.CLEAN_DIRT -> tool == ToolType.WET_WIPE
            GameStep.PLUCK_SPLINTERS -> tool == ToolType.TWEEZERS
            GameStep.TRIM_NAILS -> tool == ToolType.NAIL_GRINDER
            GameStep.APPLY_CREAM -> maskState == MaskState.APPLYING && tool == ToolType.CREAM_TUBE
            GameStep.COMPLETED -> false
        }
    }

    private fun isPointOnFoot(x: Float, y: Float): Boolean {
        val mask = footAlphaMask
        if (mask != null && x >= 0f && y >= 0f && x < mask.width && y < mask.height) {
            val px = x.toInt().coerceIn(0, mask.width - 1)
            val py = y.toInt().coerceIn(0, mask.height - 1)
            if (Color.alpha(mask.getPixel(px, py)) > 20) return true
            // Slight tolerance around foot boundary
            val r = 12
            val offsets = arrayOf(-r to 0, r to 0, 0 to -r, 0 to r)
            for ((ox, oy) in offsets) {
                val sx = (px + ox).coerceIn(0, mask.width - 1)
                val sy = (py + oy).coerceIn(0, mask.height - 1)
                if (Color.alpha(mask.getPixel(sx, sy)) > 20) return true
            }
            return false
        }
        return footBounds.contains(x, y)
    }

    private fun isOverTreatmentTarget(wx: Float, wy: Float): Boolean {
        if (currentStep == GameStep.CLEAN_DIRT && hasRemainingDirtAt(wx, wy)) return true
        if (mudSpots.any { it.cleanProgress < 1f && hypot(wx - it.x, wy - it.y) <= it.radius + 20f }) return true
        if (splinters.any { !it.isRemoved && hypot(wx - it.x, wy - it.y) <= 68f }) return true
        if (nails.any {
                it.trimProgress < 1f &&
                    hypot(wx - it.x, wy - it.y) <= maxOf(it.radiusX, it.radiusY) * 1.45f + 24f
            }
        ) return true
        if (currentStep == GameStep.APPLY_CREAM &&
            (maskState == MaskState.APPLYING || maskState == MaskState.PEELABLE) &&
            isPointOnFoot(wx, wy)
        ) return true
        return false
    }

    private fun checkWrongToolAt(fingerX: Float, fingerY: Float): Boolean {
        val tool = activeTool ?: return false
        if (currentStep == GameStep.COMPLETED ||
            maskState == MaskState.FULL_COVERAGE ||
            maskState == MaskState.DRYING ||
            maskState == MaskState.PEELED
        ) {
            return false
        }
        if (isCurrentToolValidForState()) return false

        if (tool == ToolType.TWEEZERS) {
            updateTweezerOrientation(fingerX, fingerY, snap = true)
        }
        val workPt = getWorkingContactPoint(tool, fingerX, fingerY)
        if (isOverTreatmentTarget(workPt.x, workPt.y)) {
            if (!wrongToolTriggeredThisDrag) {
                wrongToolTriggeredThisDrag = true
                wrongToolFeedbackCount++
                soundManager.playBuzzerSound()
                soundManager.vibrateError()
                onWrongToolFeedback?.invoke()
            }
            return true
        }
        return false
    }

    private fun handleTouchDown(x: Float, y: Float) {
        if (isHintActive) dismissHint()

        if (currentStep == GameStep.COMPLETED ||
            maskState == MaskState.FULL_COVERAGE ||
            maskState == MaskState.DRYING ||
            maskState == MaskState.PEELED
        ) {
            isDispensingCream = false
            soundManager.stopToolSound()
            return
        }

        // Bare finger peeling in Step 4 when mask has dried
        if (maskState == MaskState.PEELABLE && currentStep == GameStep.APPLY_CREAM) {
            isDispensingCream = false
            if (activeTool != null) {
                checkWrongToolAt(x, y)
            } else {
                soundManager.stopToolSound()
            }
            return
        }

        val tool = activeTool ?: run {
            isDispensingCream = false
            soundManager.stopToolSound()
            return
        }

        if (!isCurrentToolValidForState()) {
            isDispensingCream = false
            soundManager.stopToolSound()
            checkWrongToolAt(x, y)
            return
        }

        when (tool) {
            ToolType.WET_WIPE -> {
                val head = getWorkingContactPoint(ToolType.WET_WIPE, x, y)
                eraseDirtAt(head.x, head.y, head.x, head.y)
            }
            ToolType.TWEEZERS -> {
                updateTweezerOrientation(x, y, snap = true)
                val jawPt = getWorkingContactPoint(ToolType.TWEEZERS, x, y)
                tryAcquireSplinterAtJaws(jawPt.x, jawPt.y, radius = 62f)
            }
            ToolType.NAIL_GRINDER -> {
                val tip = getWorkingContactPoint(ToolType.NAIL_GRINDER, x, y)
                grindNailAt(tip.x, tip.y, fromContinuousTick = false)
            }
            ToolType.CREAM_TUBE -> {
                val nozzle = getWorkingContactPoint(ToolType.CREAM_TUBE, x, y)
                applyCreamAt(nozzle.x, nozzle.y, nozzle.x, nozzle.y, isFirstContact = true)
            }
        }
    }

    private fun handleTouchMove(prevX: Float, prevY: Float, currX: Float, currY: Float) {
        if (currentStep == GameStep.COMPLETED ||
            maskState == MaskState.FULL_COVERAGE ||
            maskState == MaskState.DRYING ||
            maskState == MaskState.PEELED
        ) {
            isDispensingCream = false
            soundManager.stopToolSound()
            return
        }

        if (maskState == MaskState.PEELABLE && currentStep == GameStep.APPLY_CREAM) {
            isDispensingCream = false
            if (activeTool != null) {
                soundManager.stopToolSound()
                checkWrongToolAt(currX, currY)
                return
            }
            if (!isPointOnFoot(currX, currY) && !isPointOnFoot(prevX, prevY)) {
                soundManager.stopToolSound()
                return
            }
            val dragDist = lastTouchY - currY
            val anyDrag = hypot(currX - prevX, currY - prevY)
            val progressDelta = if (dragDist > 0f) {
                dragDist / (footBounds.height() * 0.65f)
            } else {
                anyDrag / (footBounds.height() * 1.4f)
            }
            if (progressDelta > 0.0005f) {
                maskPeelProgress = (maskPeelProgress + progressDelta).coerceIn(0f, 1f)
                onStepProgressChanged?.invoke(GameStep.APPLY_CREAM, 0.7f + maskPeelProgress * 0.3f)
                lastWorkEventTimeMs = System.currentTimeMillis()
                soundManager.startToolSound(ToolSoundType.PEEL)
                soundManager.vibrateTick(45)

                if (Random.nextFloat() < 0.45f) {
                    spawnSparkles(currX, currY, 2, Color.parseColor("#FFE082"))
                }

                if (maskPeelProgress >= 0.88f && maskState == MaskState.PEELABLE) {
                    soundManager.stopToolSound()
                    maskState = MaskState.PEELED
                    absorbCreamIntoSparkles()
                }
            } else {
                soundManager.stopToolSound()
            }
            return
        }

        val tool = activeTool ?: run {
            isDispensingCream = false
            soundManager.stopToolSound()
            return
        }

        if (!isCurrentToolValidForState()) {
            isDispensingCream = false
            soundManager.stopToolSound()
            checkWrongToolAt(currX, currY)
            return
        }

        when (tool) {
            ToolType.WET_WIPE -> {
                val prevHead = getWorkingContactPoint(ToolType.WET_WIPE, prevX, prevY)
                val currHead = getWorkingContactPoint(ToolType.WET_WIPE, currX, currY)
                eraseDirtAt(prevHead.x, prevHead.y, currHead.x, currHead.y)
            }
            ToolType.TWEEZERS -> {
                updateTweezerOrientation(currX, currY, snap = false)
                val jawPt = getWorkingContactPoint(ToolType.TWEEZERS, currX, currY)
                val pinched = activeSplinter
                if (pinched == null) {
                    tryAcquireSplinterAtJaws(jawPt.x, jawPt.y, radius = 48f)
                } else {
                    val dist = hypot(jawPt.x - pinched.x, jawPt.y - pinched.y)
                    pinched.pullDistance = dist
                    soundManager.vibrateTick(60)
                    if (dist > 56f && !pinched.isRemoved) {
                        pinched.isRemoved = true
                        activeSplinter = null
                        hoveredSplinter = null
                        tweezerPinchAmount = 0f
                        soundManager.playPluckSound()
                        soundManager.vibratePop()
                        spawnSparkles(jawPt.x, jawPt.y, 14, Color.parseColor("#81C784"))
                        spawnSparkles(jawPt.x, jawPt.y, 8, Color.parseColor("#FFD54F"))
                        checkSplintersCompletion()
                    }
                }
            }
            ToolType.NAIL_GRINDER -> {
                val tip = getWorkingContactPoint(ToolType.NAIL_GRINDER, currX, currY)
                grindNailAt(tip.x, tip.y, fromContinuousTick = false)
            }
            ToolType.CREAM_TUBE -> {
                val prevNozzle = getWorkingContactPoint(ToolType.CREAM_TUBE, prevX, prevY)
                val currNozzle = getWorkingContactPoint(ToolType.CREAM_TUBE, currX, currY)
                applyCreamAt(prevNozzle.x, prevNozzle.y, currNozzle.x, currNozzle.y, isFirstContact = false)
            }
        }
    }

    private fun tryAcquireSplinterAtJaws(jawX: Float, jawY: Float, radius: Float) {
        val target = splinters.firstOrNull { splinter ->
            !splinter.isRemoved && hypot(jawX - splinter.x, jawY - splinter.y) <= radius
        }
        if (target != null) {
            activeSplinter = target
            hoveredSplinter = target
            target.isPinching = true
            currentTweezerAngleDeg = FootAnchors.computeTweezerTargetAngleDeg(target.angleDeg)
            tweezerPinchAmount = 1f
            soundManager.vibrateTick(100)
        }
    }

    private fun handleTouchUp() {
        isDispensingCream = false
        soundManager.stopToolSound()
        activeSplinter?.let {
            it.isPinching = false
            it.pullDistance = 0f
            activeSplinter = null
        }
        tweezerPinchAmount = 0f
    }

    // --- Step 1: Wipe off mud (strictly centered on visible cleaning head) ---

    private fun hasRemainingDirtAt(x: Float, y: Float): Boolean {
        val r = erasePaint.strokeWidth * 0.55f
        val bmp = dirtBitmap
        if (bmp != null && SpriteManager.dirtOnlyFoot != null) {
            if (x + r < 0f || y + r < 0f || x - r >= bmp.width || y - r >= bmp.height) {
                return false
            }
            val checks = arrayOf(
                0f to 0f,
                -r * 0.5f to 0f, r * 0.5f to 0f, 0f to -r * 0.5f, 0f to r * 0.5f,
                -r * 0.35f to -r * 0.35f, r * 0.35f to -r * 0.35f,
                -r * 0.35f to r * 0.35f, r * 0.35f to r * 0.35f
            )
            for ((dx, dy) in checks) {
                val px = (x + dx).toInt()
                val py = (y + dy).toInt()
                if (px in 0 until bmp.width && py in 0 until bmp.height) {
                    if (Color.alpha(bmp.getPixel(px, py)) > 20) return true
                }
            }
            return false
        }
        return mudSpots.any { it.cleanProgress < 1f && hypot(x - it.x, y - it.y) <= it.radius + r * 0.4f }
    }

    private fun eraseDirtAt(x0: Float, y0: Float, x1: Float, y1: Float) {
        val cvs = dirtCanvas ?: return
        val touchedDirtAtHead = hasRemainingDirtAt(x1, y1)

        cvs.drawLine(x0, y0, x1, y1, erasePaint)
        cvs.drawCircle(x1, y1, erasePaint.strokeWidth * 0.5f, erasePaint)

        if (touchedDirtAtHead && currentStep == GameStep.CLEAN_DIRT) {
            lastWorkEventTimeMs = System.currentTimeMillis()
            soundManager.startToolSound(ToolSoundType.WIPE)
            soundManager.vibrateTick(45)

            if (Random.nextFloat() < 0.45f) {
                particles.add(
                    Particle(
                        x = x1 + (Random.nextFloat() - 0.5f) * 36f,
                        y = y1 + (Random.nextFloat() - 0.5f) * 36f,
                        vx = (Random.nextFloat() - 0.5f) * 2f,
                        vy = -Random.nextFloat() * 1.5f,
                        size = 5f + Random.nextFloat() * 8f,
                        color = Color.argb(165, 225, 245, 254),
                        type = ParticleType.MOISTURE,
                        decay = 0.05f
                    )
                )
            }
        } else {
            soundManager.stopToolSound()
        }

        if (currentStep == GameStep.CLEAN_DIRT) {
            calculateDirtCleaned(x0, y0, x1, y1)
        }
    }

    private fun distPointToSegment(px: Float, py: Float, x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = x1 - x0
        val dy = y1 - y0
        val lenSq = dx * dx + dy * dy
        if (lenSq < 0.0001f) return hypot(px - x0, py - y0)
        val t = (((px - x0) * dx + (py - y0) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(px - (x0 + t * dx), py - (y0 + t * dy))
    }

    private fun calculateDirtCleaned(x0: Float, y0: Float, x1: Float, y1: Float) {
        val bmp = dirtBitmap
        if (bmp != null && SpriteManager.dirtOnlyFoot != null) {
            for ((idx, pt) in dirtSamplePoints.withIndex()) {
                if (!cleanedSampleIndices.contains(idx)) {
                    val px = pt.x.toInt().coerceIn(0, bmp.width - 1)
                    val py = pt.y.toInt().coerceIn(0, bmp.height - 1)
                    if (Color.alpha(bmp.getPixel(px, py)) <= 25) {
                        cleanedSampleIndices.add(idx)
                    }
                }
            }
            for (spot in mudSpots) {
                if (spot.cleanProgress < 1f && !hasRemainingDirtAt(spot.x, spot.y)) {
                    spot.cleanProgress = 1f
                }
            }
        } else {
            val eraseRadius = erasePaint.strokeWidth * 0.58f
            for (spot in mudSpots) {
                if (spot.cleanProgress < 1f &&
                    distPointToSegment(spot.x, spot.y, x0, y0, x1, y1) <= spot.radius + eraseRadius * 0.4f
                ) {
                    spot.cleanProgress = 1f
                }
            }
            for ((idx, pt) in dirtSamplePoints.withIndex()) {
                if (!cleanedSampleIndices.contains(idx) &&
                    distPointToSegment(pt.x, pt.y, x0, y0, x1, y1) <= eraseRadius
                ) {
                    cleanedSampleIndices.add(idx)
                }
            }
        }

        val total = dirtSamplePoints.size.toFloat().coerceAtLeast(1f)
        val cleanedPercent = cleanedSampleIndices.size / total
        onStepProgressChanged?.invoke(GameStep.CLEAN_DIRT, cleanedPercent)

        if (cleanedPercent >= 0.90f && !isDirtFadeStarted && currentStep == GameStep.CLEAN_DIRT) {
            triggerDirtFadeOut()
        }
    }

    private fun triggerDirtFadeOut() {
        if (isDirtFadeStarted || currentStep != GameStep.CLEAN_DIRT) return
        isDirtFadeStarted = true
        soundManager.stopToolSound()
        soundManager.playChime()
        soundManager.vibrateSuccess()
        spawnSparkles(footBounds.centerX(), footBounds.centerY(), 25, Color.parseColor("#4FC3F7"))

        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 550
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { va ->
                dirtFadeAlpha = va.animatedValue as Float
                invalidate()
            }
        }.start()

        advanceStep(GameStep.PLUCK_SPLINTERS)
    }

    // --- Step 2: Pluck Hairs / Splinters ---

    private fun checkSplintersCompletion() {
        val remaining = splinters.count { !it.isRemoved }
        val progress = (splinters.size - remaining) / splinters.size.toFloat()
        onStepProgressChanged?.invoke(GameStep.PLUCK_SPLINTERS, progress)

        if (remaining == 0 && currentStep == GameStep.PLUCK_SPLINTERS) {
            soundManager.stopToolSound()
            soundManager.playChime()
            soundManager.vibrateSuccess()
            spawnSparkles(footBounds.centerX(), footBounds.centerY(), 30, Color.parseColor("#81C784"))
            advanceStep(GameStep.TRIM_NAILS)
        }
    }

    // --- Step 3: Nail Grinding ---

    private fun grindNailAt(x: Float, y: Float, fromContinuousTick: Boolean) {
        val targetNail = nails.firstOrNull { nail ->
            nail.trimProgress < 1f &&
                hypot(x - nail.x, y - nail.y) <= maxOf(nail.radiusX, nail.radiusY) * 1.45f + 24f
        }

        if (targetNail == null) {
            soundManager.stopToolSound()
            return
        }

        val delta = if (fromContinuousTick) 0.018f else 0.042f
        targetNail.trimProgress = (targetNail.trimProgress + delta).coerceAtMost(1f)
        lastWorkEventTimeMs = System.currentTimeMillis()

        if (Random.nextFloat() < (if (fromContinuousTick) 0.45f else 1f)) {
            for (k in 0..1) {
                particles.add(
                    Particle(
                        x = x + (Random.nextFloat() - 0.5f) * 12f,
                        y = y + (Random.nextFloat() - 0.5f) * 12f,
                        vx = (Random.nextFloat() - 0.5f) * 7f,
                        vy = (Random.nextFloat() - 0.8f) * 6f,
                        size = 3f + Random.nextFloat() * 4f,
                        color = if (Random.nextBoolean()) Color.parseColor("#FFE082") else Color.parseColor("#ECEFF1"),
                        type = ParticleType.DUST,
                        decay = 0.06f
                    )
                )
            }
        }

        if (targetNail.trimProgress >= 1f) {
            // Stop grinder sound if no other untrimmed nail sits at current tip
            val anotherRemainingHere = nails.any { nail ->
                nail.trimProgress < 1f &&
                    hypot(x - nail.x, y - nail.y) <= maxOf(nail.radiusX, nail.radiusY) * 1.45f + 24f
            }
            if (!anotherRemainingHere) {
                soundManager.stopToolSound()
            }
            soundManager.playChime()
            spawnSparkles(targetNail.x, targetNail.y, 12, Color.parseColor("#FFD54F"))
            checkNailsCompletion()
        } else {
            soundManager.startToolSound(ToolSoundType.GRIND)
            soundManager.vibrateGrind()
            checkNailsCompletion()
        }
    }

    private fun checkNailsCompletion() {
        val totalProgress = nails.map { it.trimProgress }.average().toFloat()
        onStepProgressChanged?.invoke(GameStep.TRIM_NAILS, totalProgress)

        if (nails.all { it.trimProgress >= 1f } && currentStep == GameStep.TRIM_NAILS) {
            soundManager.stopToolSound()
            soundManager.playChime()
            soundManager.vibrateSuccess()
            spawnSparkles(footBounds.centerX(), footBounds.bottom - footBounds.height() * 0.1f, 32, Color.parseColor("#FFD54F"))
            advanceStep(GameStep.APPLY_CREAM)
        }
    }

    // --- Step 4: Cream & Stationary Peel-Off ---

    private fun drawCreamDab(cvs: Canvas, x: Float, y: Float, radius: Float) {
        cvs.drawCircle(x + radius * 0.06f, y + radius * 0.08f, radius * 1.10f, creamDabShadowPaint)
        cvs.drawCircle(x, y, radius, creamDabBodyPaint)
        cvs.drawCircle(x - radius * 0.08f, y - radius * 0.08f, radius * 0.64f, creamDabInnerPaint)
        cvs.drawCircle(x - radius * 0.28f, y - radius * 0.28f, radius * 0.24f, creamDabGlossPaint)
    }

    private fun drawGlossyCreamStroke(cvs: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) {
        val off = creamGlossOffsetPx
        cvs.drawLine(x0 + off * 0.35f, y0 + off * 0.45f, x1 + off * 0.35f, y1 + off * 0.45f, creamEdgeShadowPaint)
        cvs.drawLine(x0, y0, x1, y1, creamBodyPaint)
        cvs.drawLine(x0 - off * 0.2f, y0 - off * 0.2f, x1 - off * 0.2f, y1 - off * 0.2f, creamInnerPaint)
        cvs.drawLine(x0 - off, y0 - off, x1 - off, y1 - off, creamGlossPaint)
    }

    private fun applyCreamAt(x0: Float, y0: Float, x1: Float, y1: Float, isFirstContact: Boolean) {
        if (maskState != MaskState.APPLYING) {
            isDispensingCream = false
            soundManager.stopToolSound()
            return
        }

        val currOnFoot = isPointOnFoot(x1, y1)
        val prevOnFoot = isPointOnFoot(x0, y0)
        if (!currOnFoot && !prevOnFoot) {
            if (isDispensingCream) {
                isDispensingCream = false
                soundManager.stopToolSound()
            }
            return
        }

        val cvs = creamCanvas ?: return

        if (isFirstContact || !isDispensingCream) {
            if (currOnFoot) {
                drawCreamDab(cvs, x1, y1, creamBodyPaint.strokeWidth * 0.44f)
            } else {
                drawCreamDab(cvs, x0, y0, creamBodyPaint.strokeWidth * 0.44f)
            }
        }

        if (!isFirstContact) {
            drawGlossyCreamStroke(cvs, x0, y0, x1, y1)
        }

        if (currOnFoot) {
            if (!isDispensingCream) {
                isDispensingCream = true
                soundManager.startCreamDispenseSound()
            }
            lastWorkEventTimeMs = System.currentTimeMillis()
            soundManager.vibrateTick(45)
        } else {
            isDispensingCream = false
            soundManager.stopToolSound()
        }

        val applyRadius = if (isFirstContact) {
            creamBodyPaint.strokeWidth * 0.44f
        } else {
            creamBodyPaint.strokeWidth * 0.50f
        }
        var newlyCovered = 0
        for ((idx, pt) in creamSamplePoints.withIndex()) {
            if (!coveredCreamIndices.contains(idx) &&
                distPointToSegment(pt.x, pt.y, x0, y0, x1, y1) <= applyRadius
            ) {
                coveredCreamIndices.add(idx)
                newlyCovered++
            }
        }

        if (newlyCovered > 0) {
            val total = creamSamplePoints.size.toFloat().coerceAtLeast(1f)
            val coverage = coveredCreamIndices.size / total
            onStepProgressChanged?.invoke(GameStep.APPLY_CREAM, coverage * 0.65f)

            if (coverage >= 0.80f && maskState == MaskState.APPLYING && currentStep == GameStep.APPLY_CREAM) {
                showFullCoverageThenDry()
            }
        }
    }

    private fun showFullCoverageThenDry() {
        isDispensingCream = false
        soundManager.stopToolSound()
        maskState = MaskState.FULL_COVERAGE
        selectTool(null)
        onToolDeselectRequested?.invoke()
        onStepProgressChanged?.invoke(GameStep.APPLY_CREAM, 0.65f)
        soundManager.playChime()
        soundManager.vibrateTick(100)
        spawnSparkles(footBounds.centerX(), footBounds.centerY(), 18, Color.parseColor("#FFF8E1"))
        invalidate()

        creamTransitionAnimator?.cancel()
        creamTransitionAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (maskState == MaskState.FULL_COVERAGE && currentStep == GameStep.APPLY_CREAM) {
                        startMaskDrying()
                    }
                }
            })
            start()
        }
    }

    private fun startMaskDrying() {
        isDispensingCream = false
        soundManager.stopToolSound()
        maskState = MaskState.DRYING
        selectTool(null)
        onToolDeselectRequested?.invoke()
        soundManager.vibrateTick(120)

        creamTransitionAnimator?.cancel()
        creamTransitionAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { va ->
                maskDryProgress = va.animatedValue as Float
                if (Random.nextFloat() < 0.4f) {
                    val rx = footBounds.left + Random.nextFloat() * footBounds.width()
                    val ry = footBounds.top + Random.nextFloat() * footBounds.height()
                    spawnSparkles(rx, ry, 1, Color.parseColor("#FFE082"))
                }
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (maskState == MaskState.DRYING && currentStep == GameStep.APPLY_CREAM) {
                        maskState = MaskState.PEELABLE
                        selectTool(null)
                        onToolDeselectRequested?.invoke()
                        soundManager.playChime()
                        soundManager.vibrateSuccess()
                        onStepProgressChanged?.invoke(GameStep.APPLY_CREAM, 0.7f)
                        invalidate()
                    }
                }
            })
            start()
        }
    }

    private fun absorbCreamIntoSparkles() {
        soundManager.stopToolSound()
        isFinishing = true
        soundManager.playVictory()
        soundManager.vibrateSuccess()

        spawnConfetti()
        for (nail in nails) {
            spawnSparkles(nail.x, nail.y, 10, Color.parseColor("#FFD700"))
        }

        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1800
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { va ->
                finishAnimProgress = va.animatedValue as Float
                if (Random.nextFloat() < 0.7f) {
                    val rx = footBounds.left + Random.nextFloat() * footBounds.width()
                    val ry = footBounds.top + Random.nextFloat() * footBounds.height()
                    spawnSparkles(rx, ry, 3, Color.parseColor("#FFF9C4"))
                }
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    advanceStep(GameStep.COMPLETED)
                    onLevelCompletedListener?.invoke()
                }
            })
        }.start()
    }

    // --- Particle Spawners ---

    private fun spawnSparkles(cx: Float, cy: Float, count: Int, color: Int) {
        for (i in 0 until count) {
            val ang = Random.nextFloat() * 6.28f
            val spd = 2f + Random.nextFloat() * 7f
            particles.add(
                Particle(
                    x = cx,
                    y = cy,
                    vx = cos(ang) * spd,
                    vy = sin(ang) * spd,
                    size = 10f + Random.nextFloat() * 12f,
                    color = color,
                    type = ParticleType.SPARKLE,
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = 6f + Random.nextFloat() * 12f,
                    decay = 0.025f
                )
            )
        }
        ensureFrameTickRunning()
    }

    private fun spawnConfetti() {
        val confettiColors = intArrayOf(
            Color.parseColor("#FF4081"),
            Color.parseColor("#7C4DFF"),
            Color.parseColor("#536DFE"),
            Color.parseColor("#00E676"),
            Color.parseColor("#FFD700"),
            Color.parseColor("#FF6D00")
        )
        for (i in 0..74) {
            particles.add(
                Particle(
                    x = footBounds.left + Random.nextFloat() * footBounds.width(),
                    y = footBounds.top - 40f + Random.nextFloat() * 140f,
                    vx = (Random.nextFloat() - 0.5f) * 10f,
                    vy = -2f - Random.nextFloat() * 8f,
                    size = 12f + Random.nextFloat() * 10f,
                    color = confettiColors[Random.nextInt(confettiColors.size)],
                    type = ParticleType.CONFETTI,
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = 8f + Random.nextFloat() * 15f,
                    decay = 0.015f
                )
            )
        }
        ensureFrameTickRunning()
    }

    // --- Step Flow Management (Never auto-equips a tool) ---

    private fun advanceStep(next: GameStep) {
        soundManager.stopToolSound()
        val prev = currentStep
        currentStep = next
        activeTool = null
        activeSplinter = null
        hoveredSplinter = null
        tweezerPinchAmount = 0f
        onToolDeselectRequested?.invoke()
        onStepCompletedListener?.invoke(prev)
    }

    fun selectTool(tool: ToolType?) {
        isDispensingCream = false
        soundManager.stopToolSound()
        activeTool = tool
        if (tool != ToolType.TWEEZERS) {
            activeSplinter?.let {
                it.isPinching = false
                it.pullDistance = 0f
                activeSplinter = null
            }
            hoveredSplinter = null
            tweezerPinchAmount = 0f
        } else {
            currentTweezerAngleDeg = FootAnchors.TWEEZER_DEFAULT_REST_ANGLE_DEG
        }
        if (tool != null) {
            soundManager.vibrateTick(70)
        }
        invalidate()
    }

    fun cancelActiveTouchAndStopSounds() {
        isTouching = false
        isDispensingCream = false
        wrongToolTriggeredThisDrag = false
        activeSplinter?.let {
            it.isPinching = false
            it.pullDistance = 0f
            activeSplinter = null
        }
        tweezerPinchAmount = 0f
        soundManager.stopAllSounds()
        invalidate()
    }

    fun showHint() {
        isHintActive = true
        hintAnimator?.cancel()
        hintAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = 3
            addUpdateListener { va ->
                hintProgress = va.animatedValue as Float
                invalidate()
            }
        }
        hintAnimator?.start()
        soundManager.playChime()
        soundManager.vibrateTick(120)
    }

    private fun dismissHint() {
        isHintActive = false
        hintAnimator?.cancel()
        hintAnimator = null
    }

    fun resetLevel() {
        dismissHint()
        creamTransitionAnimator?.cancel()
        creamTransitionAnimator = null
        cancelActiveTouchAndStopSounds()
        currentStep = GameStep.CLEAN_DIRT
        activeTool = null
        wrongToolFeedbackCount = 0
        currentTweezerAngleDeg = FootAnchors.TWEEZER_DEFAULT_REST_ANGLE_DEG
        hoveredSplinter = null
        cleanedSampleIndices.clear()
        coveredCreamIndices.clear()
        particles.clear()
        isDirtFadeStarted = false

        maskState = MaskState.APPLYING
        maskDryProgress = 0f
        maskPeelProgress = 0f
        finishAnimProgress = 0f
        isFinishing = false

        for (spot in mudSpots) spot.cleanProgress = 0f
        for (nail in nails) nail.trimProgress = 0f
        for (splinter in splinters) {
            splinter.isRemoved = false
            splinter.pullDistance = 0f
            splinter.isPinching = false
        }

        if (width > 0 && height > 0) {
            initDirtLayer(width, height)
            initCreamLayer(width, height)
        }
        invalidate()
    }

    // --- Test Inspection Accessors ---
    internal fun getFootBoundsForTest(): RectF = RectF(footBounds)
    internal fun getMatBoundsForTest(): RectF = RectF(matBounds)
    internal fun getMudSpotsForTest(): List<MudSpot> = mudSpots
    internal fun getSplintersForTest(): List<Splinter> = splinters
    internal fun getNailsForTest(): List<ToeNail> = nails
    internal fun getDirtSamplePointsForTest(): List<PointF> = dirtSamplePoints
    internal fun getCreamSamplePointsForTest(): List<PointF> = creamSamplePoints
    internal fun getCleanedSampleCountForTest(): Int = cleanedSampleIndices.size
    internal fun getCreamCoverageCountForTest(): Int = coveredCreamIndices.size
    internal fun getCreamBitmapAlphaAtForTest(x: Float, y: Float): Int {
        val bmp = creamBitmap ?: return 0
        val px = x.toInt().coerceIn(0, bmp.width - 1)
        val py = y.toInt().coerceIn(0, bmp.height - 1)
        return Color.alpha(bmp.getPixel(px, py))
    }
    internal fun isDispensingCreamForTest(): Boolean = isDispensingCream
    internal fun getDirtBitmapAlphaAtForTest(x: Float, y: Float): Int {
        val bmp = dirtBitmap ?: return 0
        val px = x.toInt().coerceIn(0, bmp.width - 1)
        val py = y.toInt().coerceIn(0, bmp.height - 1)
        return Color.alpha(bmp.getPixel(px, py))
    }
    internal fun isDirtPresentAtForTest(x: Float, y: Float): Boolean = hasRemainingDirtAt(x, y)
    internal fun getActiveSplinterForTest(): Splinter? = activeSplinter
}
