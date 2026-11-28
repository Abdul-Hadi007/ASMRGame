package com.example.asmrgame

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class NailMakeoverView private constructor(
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

    val soundManager: SoundManager = externalSoundManager ?: SoundManager(context)

    var currentStep: NailGameStep = NailGameStep.REMOVE_FLAKES
        private set
    var activeTool: NailToolType? = null

    var onStepProgressChanged: ((NailGameStep, Float) -> Unit)? = null
    var onStepCompletedListener: ((NailGameStep) -> Unit)? = null
    var onLevelCompletedListener: (() -> Unit)? = null
    var onToolDeselectRequested: (() -> Unit)? = null
    var onWrongToolFeedback: (() -> Unit)? = null

    var wrongToolFeedbackCount: Int = 0
        private set
    var currentTweezerAngleDeg: Float = NailLevelAnchors.TWEEZER_NATURAL_ANGLE_DEG
        private set
    var tweezerPinchAmount: Float = 0f
        private set
    var completedFilingStrokes: Int = 0
        private set

    private val matBounds = RectF()
    private val matCardClipRect = RectF()
    private val matCardClipPath = Path()
    private val toeBounds = RectF()

    private val flakes = mutableListOf<DryFlake>()
    private val dustSpots = mutableListOf<NailDust>()
    private val roughEdgePoints = mutableListOf<PointF>()
    private val buffSamplePoints = mutableListOf<PointF>()
    private val buffedIndices = mutableSetOf<Int>()
    private val particles = mutableListOf<NailSpriteParticle>()

    private var activeFlake: DryFlake? = null
    private var hoveredFlake: DryFlake? = null

    private var filingDistanceAccum = 0f
    private var filingProgress = 0f
    private var buffCoverage = 0f
    private var isCompletingBuff = false
    private var polishAnimProgress = 0f
    private var polishAnimator: ValueAnimator? = null

    private var touchX = -100f
    private var touchY = -100f
    private var lastTouchX = -100f
    private var lastTouchY = -100f
    private var isTouching = false
    private var wrongToolTriggeredThisDrag = false
    private var lastWorkEventTimeMs = 0L

    private var isHintActive = false
    private var hintProgress = 0f
    private var hintAnimator: ValueAnimator? = null

    private val layerAlphaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toolShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(55, 0, 0, 0)
    }
    private val gripHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.argb(210, 38, 166, 154)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val particleFallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val shineTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E65100")
        textSize = 34f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        setShadowLayer(12f, 0f, 3f, Color.argb(200, 255, 249, 196))
    }

    private var frameTickScheduled = false
    private val frameRunnable = object : Runnable {
        override fun run() {
            frameTickScheduled = false
            val changed = updateFrame()
            if (changed) {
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
        buildCoordinateSpace(w.toFloat(), h.toFloat())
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
        polishAnimator?.cancel()
        hintAnimator?.cancel()
        cancelActiveTouchAndStopSounds()
        super.onDetachedFromWindow()
    }

    private fun buildCoordinateSpace(w: Float, h: Float) {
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

        // Match inner gridded card area inside play_treatment_mat.png
        matCardClipRect.set(
            matBounds.left + matW * 0.056f,
            matBounds.top + matH * 0.044f,
            matBounds.right - matW * 0.056f,
            matBounds.bottom - matH * 0.044f
        )
        val corner = matW * 0.055f
        matCardClipPath.reset()
        matCardClipPath.addRoundRect(matCardClipRect, corner, corner, Path.Direction.CW)

        // Close-up toe PNG aspect is 808 / 1000; fill the card width/height just like the mockups
        val toeAspect = 808f / 1000f
        val cardW = matCardClipRect.width()
        val cardH = matCardClipRect.height()
        val toeW: Float
        val toeH: Float
        if (cardW / cardH > toeAspect) {
            toeW = cardW
            toeH = cardW / toeAspect
        } else {
            toeH = cardH
            toeW = cardH * toeAspect
        }
        val toeLeft = matCardClipRect.centerX() - toeW * 0.5f
        val toeTop = matCardClipRect.centerY() - toeH * 0.5f
        toeBounds.set(toeLeft, toeTop, toeLeft + toeW, toeTop + toeH)

        shineTextPaint.textSize = (w * 0.042f).coerceIn(24f, 42f)

        flakes.clear()
        for (a in NailLevelAnchors.FLAKES) {
            flakes.add(
                DryFlake(
                    id = a.id,
                    x = toeBounds.left + a.normX * toeW,
                    y = toeBounds.top + a.normY * toeH,
                    size = a.sizeRatio * toeW,
                    rotationDeg = a.rotationDeg,
                    variant = a.variant
                )
            )
        }

        dustSpots.clear()
        for (d in NailLevelAnchors.DUST_SPOTS) {
            dustSpots.add(
                NailDust(
                    id = d.id,
                    x = toeBounds.left + d.normX * toeW,
                    y = toeBounds.top + d.normY * toeH,
                    size = d.sizeRatio * toeW,
                    rotationDeg = d.rotationDeg,
                    variant = d.variant
                )
            )
        }

        roughEdgePoints.clear()
        for ((nx, ny) in NailLevelAnchors.ROUGH_EDGE_POINTS) {
            roughEdgePoints.add(PointF(toeBounds.left + nx * toeW, toeBounds.top + ny * toeH))
        }

        buffSamplePoints.clear()
        val ncx = toeBounds.left + NailLevelAnchors.NAIL_CENTER_X * toeW
        val ncy = toeBounds.top + NailLevelAnchors.NAIL_CENTER_Y * toeH
        val nrx = NailLevelAnchors.NAIL_RADIUS_X * toeW
        val nry = NailLevelAnchors.NAIL_RADIUS_Y * toeH
        val stepX = nrx * 0.28f
        val stepY = nry * 0.28f
        var sx = ncx - nrx
        while (sx <= ncx + nrx) {
            var sy = ncy - nry
            while (sy <= ncy + nry) {
                val dx = (sx - ncx) / nrx
                val dy = (sy - ncy) / nry
                if (dx * dx + dy * dy <= 0.92f) {
                    buffSamplePoints.add(PointF(sx, sy))
                }
                sy += stepY
            }
            sx += stepX
        }
        buffedIndices.clear()
    }

    private fun updateFrame(): Boolean {
        var changed = false
        if (isTouching && soundManager.isToolSoundPlaying) {
            if (System.currentTimeMillis() - lastWorkEventTimeMs > 150L) {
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

    // --- Tool Working Point & Tweezers Kinematics ---

    fun getWorkingContactPoint(tool: NailToolType, fingerX: Float, fingerY: Float): PointF {
        val (wx, wy) = NailLevelAnchors.computeWorkingPoint(
            tool = tool,
            fingerX = fingerX,
            fingerY = fingerY,
            matWidth = matBounds.width().coerceAtLeast(320f),
            tweezerAngleDeg = currentTweezerAngleDeg
        )
        return PointF(wx, wy)
    }

    private fun getTweezerShaftLengthPx(): Float {
        val toolSize = NailLevelAnchors.computeToolSize(matBounds.width().coerceAtLeast(320f), NailToolType.TWEEZERS)
        return toolSize * NailLevelAnchors.TWEEZER_SHAFT_NORM_LENGTH
    }

    private fun updateTweezerOrientation(fingerX: Float, fingerY: Float, snap: Boolean) {
        val locked = activeFlake
        if (locked != null && !locked.isRemoved) {
            val targetAngle = computeTweezerAngleTowardPoint(fingerX, fingerY, locked.x + locked.liftOffsetX, locked.y + locked.liftOffsetY)
            currentTweezerAngleDeg = if (snap) targetAngle else lerpAngleDeg(currentTweezerAngleDeg, targetAngle, 0.55f)
            tweezerPinchAmount = 1f
            return
        }

        val currTips = getWorkingContactPoint(NailToolType.TWEEZERS, fingerX, fingerY)
        val restAngle = NailLevelAnchors.TWEEZER_NATURAL_ANGLE_DEG
        val restRad = Math.toRadians(restAngle.toDouble())
        val shaftLen = getTweezerShaftLengthPx()
        val restTipX = fingerX + (shaftLen * cos(restRad)).toFloat()
        val restTipY = fingerY + (shaftLen * sin(restRad)).toFloat()

        var bestFlake: DryFlake? = null
        var bestDist = Float.MAX_VALUE
        for (flake in flakes) {
            if (flake.isRemoved) continue
            val d = minOf(hypot(currTips.x - flake.x, currTips.y - flake.y), hypot(restTipX - flake.x, restTipY - flake.y))
            if (d < bestDist) {
                bestDist = d
                bestFlake = flake
            }
        }

        val prev = hoveredFlake
        val chosen = if (prev != null && !prev.isRemoved && bestFlake != null && prev !== bestFlake) {
            val pd = minOf(hypot(currTips.x - prev.x, currTips.y - prev.y), hypot(restTipX - prev.x, restTipY - prev.y))
            if (pd <= bestDist + 22f) prev else bestFlake
        } else {
            bestFlake
        }

        val maxSearch = maxOf(toeBounds.width() * 0.48f, 220f)
        if (chosen != null && bestDist <= maxSearch) {
            hoveredFlake = chosen
            // Gently align toward the target flake within a natural wrist cone around restAngle (135 deg)
            val aimAngle = computeTweezerAngleTowardPoint(fingerX, fingerY, chosen.x, chosen.y)
            val targetAngle = clampAngleDelta(restAngle, aimAngle, 32f)
            currentTweezerAngleDeg = if (snap) targetAngle else lerpAngleDeg(currentTweezerAngleDeg, targetAngle, 0.38f)

            val updatedTips = getWorkingContactPoint(NailToolType.TWEEZERS, fingerX, fingerY)
            val distToFlake = hypot(updatedTips.x - chosen.x, updatedTips.y - chosen.y)
            tweezerPinchAmount = if (distToFlake < 65f) {
                ((65f - distToFlake) / 65f * 0.55f).coerceIn(0f, 0.55f)
            } else {
                0f
            }
        } else {
            hoveredFlake = null
            currentTweezerAngleDeg = if (snap) restAngle else lerpAngleDeg(currentTweezerAngleDeg, restAngle, 0.25f)
            tweezerPinchAmount = 0f
        }
    }

    private fun computeTweezerAngleTowardPoint(fx: Float, fy: Float, tx: Float, ty: Float): Float {
        val dx = tx - fx
        val dy = ty - fy
        if (hypot(dx, dy) < 12f) return NailLevelAnchors.TWEEZER_NATURAL_ANGLE_DEG
        return Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    }

    private fun clampAngleDelta(baseDeg: Float, targetDeg: Float, maxDelta: Float): Float {
        var delta = ((targetDeg - baseDeg + 540f) % 360f) - 180f
        if (delta < -180f) delta += 360f
        return baseDeg + delta.coerceIn(-maxDelta, maxDelta)
    }

    private fun lerpAngleDeg(current: Float, target: Float, factor: Float): Float {
        var delta = ((target - current + 540f) % 360f) - 180f
        if (delta < -180f) delta += 360f
        return current + delta * factor
    }

    // --- Rendering ---

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 0. Treatment Mat Card Frame
        SpriteManager.treatmentMat?.let { mat ->
            canvas.drawBitmap(mat, null, matBounds, null)
        }

        // Clipped inner card layers for close-up toe & nail overlays
        val saveId = canvas.save()
        canvas.clipPath(matCardClipPath)

        // 1. Base Toe Layer (transitions smoothly Rough -> Filed -> Polished)
        drawToeBaseLayers(canvas)

        // 2. Step 1 Flake PNGs
        drawFlakesLayer(canvas)

        // 3. Step 2 Dust PNGs
        drawDustLayer(canvas)

        // 4. Step 4 Polish Sparkle & Shine Effects on completion
        if (polishAnimProgress > 0f || currentStep == NailGameStep.COMPLETED) {
            drawPolishEffects(canvas)
        }

        // 5. Flying Particle PNGs
        drawParticles(canvas)

        canvas.restoreToCount(saveId)

        // 6. Hint Ring (if active)
        if (isHintActive) {
            drawHintGuidance(canvas)
        }

        // 7. Victory Text during polish celebration
        if (polishAnimProgress in 0.1f..0.95f) {
            val alpha = if (polishAnimProgress < 0.4f) {
                ((polishAnimProgress - 0.1f) / 0.3f * 255).toInt()
            } else {
                ((0.95f - polishAnimProgress) / 0.55f * 255).toInt()
            }.coerceIn(0, 255)
            shineTextPaint.alpha = alpha
            canvas.drawText("✨ SMOOTH & POLISHED! ✨", matBounds.centerX(), matCardClipRect.top + 56f, shineTextPaint)
        }

        // 8. Active 3D Tool
        if (isTouching) {
            activeTool?.let { tool ->
                drawActiveTool(canvas, tool, touchX, touchY)
            }
        }
    }

    private fun drawToeBaseLayers(canvas: Canvas) {
        val rough = SpriteManager.l2ToeRoughNail
        val filed = SpriteManager.l2ToeFiledNail
        val polished = SpriteManager.l2ToePolishedNail

        when (currentStep) {
            NailGameStep.REMOVE_FLAKES,
            NailGameStep.CLEAN_EDGES -> {
                rough?.let { canvas.drawBitmap(it, null, toeBounds, null) }
            }
            NailGameStep.SHAPE_NAIL -> {
                rough?.let { canvas.drawBitmap(it, null, toeBounds, null) }
                if (filed != null && filingProgress > 0f) {
                    layerAlphaPaint.alpha = (filingProgress * 255).toInt().coerceIn(0, 255)
                    canvas.drawBitmap(filed, null, toeBounds, layerAlphaPaint)
                }
            }
            NailGameStep.BUFF_NAIL -> {
                (filed ?: rough)?.let { canvas.drawBitmap(it, null, toeBounds, null) }
                if (polished != null && (buffCoverage > 0f || isCompletingBuff)) {
                    val alpha = if (isCompletingBuff) 255 else (buffCoverage * 255).toInt().coerceIn(0, 255)
                    layerAlphaPaint.alpha = alpha
                    canvas.drawBitmap(polished, null, toeBounds, layerAlphaPaint)
                }
            }
            NailGameStep.COMPLETED -> {
                (polished ?: filed ?: rough)?.let { canvas.drawBitmap(it, null, toeBounds, null) }
            }
        }
    }

    private fun drawFlakesLayer(canvas: Canvas) {
        for (flake in flakes) {
            if (flake.isRemoved) continue
            val bmp = when (flake.variant) {
                0 -> SpriteManager.l2FlakeCrescent
                1 -> SpriteManager.l2FlakeShard
                else -> SpriteManager.l2FlakeSliver
            } ?: continue

            val fx = flake.x + flake.liftOffsetX
            val fy = flake.y + flake.liftOffsetY
            val half = flake.size * 0.5f * (1f + 0.14f * flake.liftProgress)

            canvas.save()
            canvas.translate(fx, fy)
            canvas.rotate(flake.rotationDeg - flake.liftProgress * 18f)
            layerAlphaPaint.alpha = ((1f - flake.liftProgress * 0.25f) * 255).toInt().coerceIn(0, 255)
            canvas.drawBitmap(bmp, null, RectF(-half, -half, half, half), layerAlphaPaint)
            canvas.restore()
        }
    }

    private fun drawDustLayer(canvas: Canvas) {
        val dustList = SpriteManager.l2DustSprites
        if (dustList.isEmpty()) return
        for (dust in dustSpots) {
            if (dust.isRemoved) continue
            val bmp = dustList.getOrNull(dust.variant % dustList.size) ?: continue
            val half = dust.size * 0.5f
            canvas.save()
            canvas.translate(dust.x, dust.y)
            canvas.rotate(dust.rotationDeg)
            layerAlphaPaint.alpha = 245
            canvas.drawBitmap(bmp, null, RectF(-half, -half, half, half), layerAlphaPaint)
            canvas.restore()
        }
    }

    private fun drawPolishEffects(canvas: Canvas) {
        val ncx = toeBounds.left + NailLevelAnchors.NAIL_CENTER_X * toeBounds.width()
        val ncy = toeBounds.top + NailLevelAnchors.NAIL_CENTER_Y * toeBounds.height()
        val p = if (currentStep == NailGameStep.COMPLETED) 1f else polishAnimProgress
        val fade = if (currentStep == NailGameStep.COMPLETED) 0.9f else sin(p * Math.PI).toFloat().coerceIn(0f, 1f)
        val alpha = (fade * 255).toInt().coerceIn(0, 255)

        SpriteManager.l2BuffShineStreak?.let { streak ->
            val sw = toeBounds.width() * 0.34f
            val sh = sw * (streak.height.toFloat() / streak.width.coerceAtLeast(1))
            val sweep = (p - 0.5f) * toeBounds.width() * 0.16f
            layerAlphaPaint.alpha = alpha
            canvas.save()
            canvas.translate(ncx + sweep, ncy - toeBounds.height() * 0.03f)
            canvas.rotate(-18f)
            canvas.drawBitmap(streak, null, RectF(-sw * 0.5f, -sh * 0.5f, sw * 0.5f, sh * 0.5f), layerAlphaPaint)
            canvas.restore()
        }

        SpriteManager.l2BuffSparkle?.let { sparkle ->
            val sSize = toeBounds.width() * (0.20f + 0.06f * sin(p * Math.PI).toFloat())
            layerAlphaPaint.alpha = alpha
            canvas.save()
            canvas.translate(ncx - toeBounds.width() * 0.05f, ncy - toeBounds.height() * 0.08f)
            canvas.rotate(p * 35f)
            canvas.drawBitmap(sparkle, null, RectF(-sSize * 0.5f, -sSize * 0.5f, sSize * 0.5f, sSize * 0.5f), layerAlphaPaint)
            canvas.restore()
        }

        SpriteManager.l2BuffGlint?.let { glint ->
            val gSize = toeBounds.width() * 0.13f
            layerAlphaPaint.alpha = alpha
            canvas.drawBitmap(
                glint,
                null,
                RectF(
                    ncx + toeBounds.width() * 0.09f - gSize * 0.5f,
                    ncy + toeBounds.height() * 0.05f - gSize * 0.5f,
                    ncx + toeBounds.width() * 0.09f + gSize * 0.5f,
                    ncy + toeBounds.height() * 0.05f + gSize * 0.5f
                ),
                layerAlphaPaint
            )
        }
    }

    private fun drawParticles(canvas: Canvas) {
        for (p in particles) {
            val alpha = p.life.coerceIn(0f, 1f)
            val bmp = p.bitmap
            if (bmp != null) {
                val half = p.size * 0.5f
                layerAlphaPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
                canvas.save()
                canvas.translate(p.x, p.y)
                canvas.rotate(p.rotation)
                canvas.drawBitmap(bmp, null, RectF(-half, -half, half, half), layerAlphaPaint)
                canvas.restore()
            } else {
                particleFallbackPaint.color = p.fallbackColor
                particleFallbackPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(p.x, p.y, p.size * 0.35f, particleFallbackPaint)
            }
        }
    }

    private fun drawHintGuidance(canvas: Canvas) {
        val target = getHintTargetPoint() ?: return
        val pulseRadius = 32f + 22f * hintProgress
        ringPaint.strokeWidth = 6f
        ringPaint.color = Color.parseColor("#FFCA28")
        ringPaint.alpha = ((1f - hintProgress) * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(target.x, target.y, pulseRadius, ringPaint)
    }

    private fun getHintTargetPoint(): PointF? {
        return when (currentStep) {
            NailGameStep.REMOVE_FLAKES -> flakes.firstOrNull { !it.isRemoved }?.let { PointF(it.x, it.y) }
            NailGameStep.CLEAN_EDGES -> dustSpots.firstOrNull { !it.isRemoved }?.let { PointF(it.x, it.y) }
            NailGameStep.SHAPE_NAIL -> roughEdgePoints.getOrNull(roughEdgePoints.size / 2)
            NailGameStep.BUFF_NAIL -> {
                val idx = buffSamplePoints.indices.firstOrNull { !buffedIndices.contains(it) }
                if (idx != null) buffSamplePoints[idx] else PointF(
                    toeBounds.left + NailLevelAnchors.NAIL_CENTER_X * toeBounds.width(),
                    toeBounds.top + NailLevelAnchors.NAIL_CENTER_Y * toeBounds.height()
                )
            }
            NailGameStep.COMPLETED -> null
        }
    }

    private fun drawActiveTool(canvas: Canvas, tool: NailToolType, fingerX: Float, fingerY: Float) {
        val sprite = when (tool) {
            NailToolType.TWEEZERS -> SpriteManager.l2ToolTweezers
            NailToolType.NAIL_BRUSH -> SpriteManager.l2ToolNailBrush
            NailToolType.NAIL_FILE -> SpriteManager.l2ToolNailFile
            NailToolType.BUFFER -> SpriteManager.l2ToolBuffer
        } ?: return

        val toolSize = NailLevelAnchors.computeToolSize(matBounds.width().coerceAtLeast(320f), tool)
        val aspect = sprite.height.toFloat() / sprite.width.coerceAtLeast(1)
        val drawW = toolSize
        val drawH = toolSize * aspect

        if (tool == NailToolType.TWEEZERS) {
            val hx = NailLevelAnchors.TWEEZER_HANDLE_NORM_X
            val hy = NailLevelAnchors.TWEEZER_HANDLE_NORM_Y
            val localRect = RectF(
                -hx * drawW,
                -hy * drawH,
                (1f - hx) * drawW,
                (1f - hy) * drawH
            )
            val pinchScale = 1f - 0.22f * tweezerPinchAmount

            canvas.save()
            canvas.translate(fingerX + 8f, fingerY + 12f)
            canvas.rotate(currentTweezerAngleDeg)
            canvas.scale(1f, pinchScale)
            canvas.rotate(-NailLevelAnchors.TWEEZER_NATURAL_ANGLE_DEG)
            canvas.drawBitmap(sprite, null, localRect, toolShadowPaint)
            canvas.restore()

            canvas.save()
            canvas.translate(fingerX, fingerY)
            canvas.rotate(currentTweezerAngleDeg)
            canvas.scale(1f, pinchScale)
            canvas.rotate(-NailLevelAnchors.TWEEZER_NATURAL_ANGLE_DEG)
            canvas.drawBitmap(sprite, null, localRect, null)
            canvas.restore()

            if (activeFlake != null || tweezerPinchAmount > 0.45f) {
                val tipPt = getWorkingContactPoint(NailToolType.TWEEZERS, fingerX, fingerY)
                gripHaloPaint.alpha = (tweezerPinchAmount * 210).toInt().coerceIn(0, 210)
                canvas.drawCircle(tipPt.x, tipPt.y, 12f, gripHaloPaint)
            }
            return
        }

        val (ax, ay) = NailLevelAnchors.getToolFingerAnchorNormalized(tool)
        val left = fingerX - ax * drawW
        val top = fingerY - ay * drawH
        val destRect = RectF(left, top, left + drawW, top + drawH)
        val shadowRect = RectF(destRect).apply { offset(8f, 12f) }
        canvas.drawBitmap(sprite, null, shadowRect, toolShadowPaint)
        canvas.drawBitmap(sprite, null, destRect, null)
    }

    // --- Touch Handling ---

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

    private fun isCurrentToolValidForStep(): Boolean {
        val tool = activeTool ?: return false
        return when (currentStep) {
            NailGameStep.REMOVE_FLAKES -> tool == NailToolType.TWEEZERS
            NailGameStep.CLEAN_EDGES -> tool == NailToolType.NAIL_BRUSH
            NailGameStep.SHAPE_NAIL -> tool == NailToolType.NAIL_FILE
            NailGameStep.BUFF_NAIL -> !isCompletingBuff && tool == NailToolType.BUFFER
            NailGameStep.COMPLETED -> false
        }
    }

    private fun isOverTreatmentTarget(wx: Float, wy: Float): Boolean {
        if (flakes.any { !it.isRemoved && hypot(wx - it.x, wy - it.y) <= 68f }) return true
        if (dustSpots.any { !it.isRemoved && hypot(wx - it.x, wy - it.y) <= 58f }) return true
        if (isPointNearRoughEdge(wx, wy, extraRadius = 18f)) return true
        if (isPointOnNailSurface(wx, wy)) return true
        return false
    }

    private fun checkWrongToolAt(fingerX: Float, fingerY: Float): Boolean {
        val tool = activeTool ?: return false
        if (currentStep == NailGameStep.COMPLETED || isCompletingBuff) return false
        if (isCurrentToolValidForStep()) return false

        if (tool == NailToolType.TWEEZERS) {
            updateTweezerOrientation(fingerX, fingerY, snap = true)
        }
        val wp = getWorkingContactPoint(tool, fingerX, fingerY)
        if (isOverTreatmentTarget(wp.x, wp.y)) {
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
        if (currentStep == NailGameStep.COMPLETED || isCompletingBuff) {
            soundManager.stopToolSound()
            return
        }

        val tool = activeTool ?: run {
            soundManager.stopToolSound()
            return
        }

        if (!isCurrentToolValidForStep()) {
            soundManager.stopToolSound()
            checkWrongToolAt(x, y)
            return
        }

        when (tool) {
            NailToolType.TWEEZERS -> {
                updateTweezerOrientation(x, y, snap = true)
                val tipPt = getWorkingContactPoint(NailToolType.TWEEZERS, x, y)
                tryGripFlakeAtTips(tipPt.x, tipPt.y, radius = 64f)
            }
            NailToolType.NAIL_BRUSH -> {
                val head = getWorkingContactPoint(NailToolType.NAIL_BRUSH, x, y)
                brushDustAlongSegment(head.x, head.y, head.x, head.y)
            }
            NailToolType.NAIL_FILE -> {
                val tip = getWorkingContactPoint(NailToolType.NAIL_FILE, x, y)
                fileEdgeAlongSegment(tip.x, tip.y, tip.x, tip.y)
            }
            NailToolType.BUFFER -> {
                val pad = getWorkingContactPoint(NailToolType.BUFFER, x, y)
                buffNailAlongSegment(pad.x, pad.y, pad.x, pad.y)
            }
        }
    }

    private fun handleTouchMove(prevX: Float, prevY: Float, currX: Float, currY: Float) {
        if (currentStep == NailGameStep.COMPLETED || isCompletingBuff) {
            soundManager.stopToolSound()
            return
        }

        val tool = activeTool ?: run {
            soundManager.stopToolSound()
            return
        }

        if (!isCurrentToolValidForStep()) {
            soundManager.stopToolSound()
            checkWrongToolAt(currX, currY)
            return
        }

        when (tool) {
            NailToolType.TWEEZERS -> {
                updateTweezerOrientation(currX, currY, snap = false)
                val tipPt = getWorkingContactPoint(NailToolType.TWEEZERS, currX, currY)
                val gripped = activeFlake
                if (gripped == null) {
                    tryGripFlakeAtTips(tipPt.x, tipPt.y, radius = 56f)
                } else {
                    val dx = tipPt.x - gripped.x
                    val dy = tipPt.y - gripped.y
                    val dist = hypot(dx, dy)
                    gripped.liftOffsetX = dx * 0.7f
                    gripped.liftOffsetY = dy * 0.7f
                    gripped.liftProgress = (dist / 54f).coerceIn(0f, 1f)
                    soundManager.vibrateTick(55)
                    if (dist >= 54f && !gripped.isRemoved) {
                        gripped.isRemoved = true
                        gripped.isGripped = false
                        activeFlake = null
                        hoveredFlake = null
                        tweezerPinchAmount = 0f
                        soundManager.playPluckSound()
                        soundManager.vibratePop()
                        spawnSparkleParticles(tipPt.x, tipPt.y, 10)
                        checkFlakesCompletion()
                    }
                }
            }
            NailToolType.NAIL_BRUSH -> {
                val prevHead = getWorkingContactPoint(NailToolType.NAIL_BRUSH, prevX, prevY)
                val currHead = getWorkingContactPoint(NailToolType.NAIL_BRUSH, currX, currY)
                brushDustAlongSegment(prevHead.x, prevHead.y, currHead.x, currHead.y)
            }
            NailToolType.NAIL_FILE -> {
                val prevTip = getWorkingContactPoint(NailToolType.NAIL_FILE, prevX, prevY)
                val currTip = getWorkingContactPoint(NailToolType.NAIL_FILE, currX, currY)
                fileEdgeAlongSegment(prevTip.x, prevTip.y, currTip.x, currTip.y)
            }
            NailToolType.BUFFER -> {
                val prevPad = getWorkingContactPoint(NailToolType.BUFFER, prevX, prevY)
                val currPad = getWorkingContactPoint(NailToolType.BUFFER, currX, currY)
                buffNailAlongSegment(prevPad.x, prevPad.y, currPad.x, currPad.y)
            }
        }
    }

    private fun handleTouchUp() {
        soundManager.stopToolSound()
        activeFlake?.let {
            it.isGripped = false
            it.liftOffsetX = 0f
            it.liftOffsetY = 0f
            it.liftProgress = 0f
            activeFlake = null
        }
        tweezerPinchAmount = 0f
    }

    // --- Step 1: Flakes ---

    private fun tryGripFlakeAtTips(tipX: Float, tipY: Float, radius: Float) {
        val target = flakes.firstOrNull { !it.isRemoved && hypot(tipX - it.x, tipY - it.y) <= radius }
        if (target != null) {
            activeFlake = target
            hoveredFlake = target
            target.isGripped = true
            tweezerPinchAmount = 1f
            soundManager.vibrateTick(90)
        }
    }

    private fun checkFlakesCompletion() {
        val removed = flakes.count { it.isRemoved }
        val progress = removed / flakes.size.toFloat().coerceAtLeast(1f)
        onStepProgressChanged?.invoke(NailGameStep.REMOVE_FLAKES, progress)
        if (removed == flakes.size && currentStep == NailGameStep.REMOVE_FLAKES) {
            soundManager.stopToolSound()
            soundManager.playChime()
            soundManager.vibrateSuccess()
            spawnSparkleParticles(toeBounds.centerX(), toeBounds.top + toeBounds.height() * 0.45f, 16)
            advanceStep(NailGameStep.CLEAN_EDGES)
        }
    }

    // --- Step 2: Nail Brush Dust Removal ---

    private fun brushDustAlongSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        val brushRadius = toeBounds.width() * 0.115f
        val dustNearHeadNow = dustSpots.any { !it.isRemoved && hypot(x1 - it.x, y1 - it.y) <= brushRadius * 1.15f }
        var clearedAny = false

        for (dust in dustSpots) {
            if (!dust.isRemoved && distPointToSegment(dust.x, dust.y, x0, y0, x1, y1) <= brushRadius) {
                dust.isRemoved = true
                clearedAny = true
                spawnDustParticles(dust.x, dust.y, 4)
            }
        }

        if ((clearedAny || dustNearHeadNow) && currentStep == NailGameStep.CLEAN_EDGES) {
            lastWorkEventTimeMs = System.currentTimeMillis()
            soundManager.startToolSound(ToolSoundType.WIPE)
            soundManager.vibrateTick(45)
        } else {
            soundManager.stopToolSound()
        }

        if (clearedAny) {
            val removed = dustSpots.count { it.isRemoved }
            val progress = removed / dustSpots.size.toFloat().coerceAtLeast(1f)
            onStepProgressChanged?.invoke(NailGameStep.CLEAN_EDGES, progress)
            if (removed == dustSpots.size && currentStep == NailGameStep.CLEAN_EDGES) {
                soundManager.stopToolSound()
                soundManager.playChime()
                soundManager.vibrateSuccess()
                spawnSparkleParticles(toeBounds.centerX(), toeBounds.top + toeBounds.height() * 0.50f, 16)
                advanceStep(NailGameStep.SHAPE_NAIL)
            }
        }
    }

    // --- Step 3: Shape the Nail ---

    private fun isPointNearRoughEdge(x: Float, y: Float, extraRadius: Float = 0f): Boolean {
        if (roughEdgePoints.size < 2) return false
        val band = toeBounds.width() * 0.095f + extraRadius
        for (i in 0 until roughEdgePoints.size - 1) {
            val p0 = roughEdgePoints[i]
            val p1 = roughEdgePoints[i + 1]
            if (distPointToSegment(x, y, p0.x, p0.y, p1.x, p1.y) <= band) return true
        }
        return false
    }

    private fun fileEdgeAlongSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        val tipOnEdge = isPointNearRoughEdge(x1, y1)
        val segOnEdge = tipOnEdge || isPointNearRoughEdge(x0, y0)
        val moveDist = hypot(x1 - x0, y1 - y0)

        if (!segOnEdge) {
            soundManager.stopToolSound()
            return
        }

        if (moveDist > 1.5f) {
            lastWorkEventTimeMs = System.currentTimeMillis()
            soundManager.startToolSound(ToolSoundType.FILE)
            soundManager.vibrateTick(40)

            val strokeUnit = (toeBounds.width() * 0.14f).coerceAtLeast(36f)
            val totalTargetDist = strokeUnit * TARGET_FILING_STROKES
            filingDistanceAccum = (filingDistanceAccum + moveDist).coerceAtMost(totalTargetDist)
            completedFilingStrokes = (filingDistanceAccum / strokeUnit).toInt().coerceIn(0, TARGET_FILING_STROKES)
            filingProgress = (filingDistanceAccum / totalTargetDist).coerceIn(0f, 1f)

            if (moveDist > 12f || Random.nextFloat() < 0.72f) {
                spawnFilingParticles(x1, y1, 2)
            }

            onStepProgressChanged?.invoke(NailGameStep.SHAPE_NAIL, filingProgress)

            if (filingProgress >= 1f && currentStep == NailGameStep.SHAPE_NAIL) {
                soundManager.stopToolSound()
                soundManager.playChime()
                soundManager.vibrateSuccess()
                val mid = roughEdgePoints[roughEdgePoints.size / 2]
                spawnSparkleParticles(mid.x, mid.y, 14)
                advanceStep(NailGameStep.BUFF_NAIL)
            }
        } else if (!tipOnEdge) {
            soundManager.stopToolSound()
        }
    }

    // --- Step 4: Buff the Nail ---

    private fun isPointOnNailSurface(x: Float, y: Float): Boolean {
        val ncx = toeBounds.left + NailLevelAnchors.NAIL_CENTER_X * toeBounds.width()
        val ncy = toeBounds.top + NailLevelAnchors.NAIL_CENTER_Y * toeBounds.height()
        val nrx = NailLevelAnchors.NAIL_RADIUS_X * toeBounds.width() + 22f
        val nry = NailLevelAnchors.NAIL_RADIUS_Y * toeBounds.height() + 22f
        if (nrx <= 1f || nry <= 1f) return false
        val dx = (x - ncx) / nrx
        val dy = (y - ncy) / nry
        return dx * dx + dy * dy <= 1.05f
    }

    private fun buffNailAlongSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (isCompletingBuff || currentStep != NailGameStep.BUFF_NAIL) {
            soundManager.stopToolSound()
            return
        }

        val onNailNow = isPointOnNailSurface(x1, y1)
        val segOnNail = onNailNow || isPointOnNailSurface(x0, y0)
        if (!segOnNail) {
            soundManager.stopToolSound()
            return
        }

        val buffRadius = toeBounds.width() * 0.14f
        var newlyBuffed = false
        for ((idx, pt) in buffSamplePoints.withIndex()) {
            if (!buffedIndices.contains(idx) && distPointToSegment(pt.x, pt.y, x0, y0, x1, y1) <= buffRadius) {
                buffedIndices.add(idx)
                newlyBuffed = true
            }
        }

        val moveDist = hypot(x1 - x0, y1 - y0)
        if (onNailNow && (moveDist > 1f || newlyBuffed)) {
            lastWorkEventTimeMs = System.currentTimeMillis()
            soundManager.startToolSound(ToolSoundType.BUFF)
            soundManager.vibrateTick(38)
            if (Random.nextFloat() < 0.35f) {
                spawnSparkleParticles(x1, y1, 1)
            }
        } else if (!onNailNow) {
            soundManager.stopToolSound()
        }

        val total = buffSamplePoints.size.toFloat().coerceAtLeast(1f)
        buffCoverage = (buffedIndices.size / total).coerceIn(0f, 1f)
        onStepProgressChanged?.invoke(NailGameStep.BUFF_NAIL, buffCoverage)

        if (buffCoverage >= 0.84f && !isCompletingBuff && currentStep == NailGameStep.BUFF_NAIL) {
            startPolishCelebration()
        }
    }

    private fun startPolishCelebration() {
        isCompletingBuff = true
        soundManager.stopToolSound()
        selectTool(null)
        onToolDeselectRequested?.invoke()
        soundManager.playVictory()
        soundManager.vibrateSuccess()

        val ncx = toeBounds.left + NailLevelAnchors.NAIL_CENTER_X * toeBounds.width()
        val ncy = toeBounds.top + NailLevelAnchors.NAIL_CENTER_Y * toeBounds.height()
        spawnSparkleParticles(ncx, ncy, 18)

        polishAnimator?.cancel()
        polishAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { va ->
                polishAnimProgress = va.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    advanceStep(NailGameStep.COMPLETED)
                    onLevelCompletedListener?.invoke()
                }
            })
        }
        polishAnimator?.start()
    }

    // --- Particle Spawners ---

    private fun spawnDustParticles(cx: Float, cy: Float, count: Int) {
        val list = SpriteManager.l2DustSprites
        for (i in 0 until count) {
            val ang = Random.nextFloat() * 6.28f
            val spd = 2f + Random.nextFloat() * 6f
            val bmp = list.getOrNull(Random.nextInt(list.size.coerceAtLeast(1)))
            particles.add(
                NailSpriteParticle(
                    x = cx,
                    y = cy,
                    vx = cos(ang) * spd,
                    vy = sin(ang) * spd - 1.5f,
                    size = toeBounds.width() * (0.028f + Random.nextFloat() * 0.025f),
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = (Random.nextFloat() - 0.5f) * 14f,
                    decay = 0.045f,
                    gravity = 0.25f,
                    bitmap = bmp,
                    fallbackColor = Color.parseColor("#D7B889")
                )
            )
        }
        ensureFrameTickRunning()
    }

    private fun spawnFilingParticles(cx: Float, cy: Float, count: Int) {
        val list = SpriteManager.l2FilingParticles
        for (i in 0 until count) {
            val ang = Random.nextFloat() * 6.28f
            val spd = 2.5f + Random.nextFloat() * 6.5f
            val bmp = list.getOrNull(Random.nextInt(list.size.coerceAtLeast(1)))
            particles.add(
                NailSpriteParticle(
                    x = cx + (Random.nextFloat() - 0.5f) * 14f,
                    y = cy + (Random.nextFloat() - 0.5f) * 10f,
                    vx = cos(ang) * spd,
                    vy = sin(ang) * spd - 2f,
                    size = toeBounds.width() * (0.032f + Random.nextFloat() * 0.032f),
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = (Random.nextFloat() - 0.5f) * 18f,
                    decay = 0.04f,
                    gravity = 0.34f,
                    bitmap = bmp,
                    fallbackColor = Color.parseColor("#FFE0B2")
                )
            )
        }
        ensureFrameTickRunning()
    }

    private fun spawnSparkleParticles(cx: Float, cy: Float, count: Int) {
        val choices = listOfNotNull(SpriteManager.l2BuffGlint, SpriteManager.l2BuffSparkle, SpriteManager.fxGoldenSparkle)
        for (i in 0 until count) {
            val ang = Random.nextFloat() * 6.28f
            val spd = 1.8f + Random.nextFloat() * 5.5f
            val bmp = choices.getOrNull(Random.nextInt(choices.size.coerceAtLeast(1)))
            particles.add(
                NailSpriteParticle(
                    x = cx + (Random.nextFloat() - 0.5f) * 28f,
                    y = cy + (Random.nextFloat() - 0.5f) * 28f,
                    vx = cos(ang) * spd,
                    vy = sin(ang) * spd - 1.5f,
                    size = toeBounds.width() * (0.045f + Random.nextFloat() * 0.045f),
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = 5f + Random.nextFloat() * 10f,
                    decay = 0.03f,
                    gravity = -0.05f,
                    bitmap = bmp,
                    fallbackColor = Color.parseColor("#FFD54F")
                )
            )
        }
        ensureFrameTickRunning()
    }

    private fun distPointToSegment(px: Float, py: Float, x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = x1 - x0
        val dy = y1 - y0
        val lenSq = dx * dx + dy * dy
        if (lenSq < 0.0001f) return hypot(px - x0, py - y0)
        val t = (((px - x0) * dx + (py - y0) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(px - (x0 + t * dx), py - (y0 + t * dy))
    }

    // --- Step Transitions & Controls ---

    private fun advanceStep(next: NailGameStep) {
        soundManager.stopToolSound()
        val prev = currentStep
        currentStep = next
        activeTool = null
        activeFlake = null
        hoveredFlake = null
        tweezerPinchAmount = 0f
        onToolDeselectRequested?.invoke()
        onStepCompletedListener?.invoke(prev)
    }

    fun selectTool(tool: NailToolType?) {
        soundManager.stopToolSound()
        activeTool = tool
        if (tool != NailToolType.TWEEZERS) {
            activeFlake?.let {
                it.isGripped = false
                it.liftOffsetX = 0f
                it.liftOffsetY = 0f
                it.liftProgress = 0f
                activeFlake = null
            }
            hoveredFlake = null
            tweezerPinchAmount = 0f
        } else {
            currentTweezerAngleDeg = NailLevelAnchors.TWEEZER_NATURAL_ANGLE_DEG
        }
        if (tool != null) {
            soundManager.vibrateTick(65)
        }
        invalidate()
    }

    fun cancelActiveTouchAndStopSounds() {
        isTouching = false
        wrongToolTriggeredThisDrag = false
        activeFlake?.let {
            it.isGripped = false
            it.liftOffsetX = 0f
            it.liftOffsetY = 0f
            it.liftProgress = 0f
            activeFlake = null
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
        polishAnimator?.cancel()
        cancelActiveTouchAndStopSounds()

        currentStep = NailGameStep.REMOVE_FLAKES
        activeTool = null
        wrongToolFeedbackCount = 0
        currentTweezerAngleDeg = NailLevelAnchors.TWEEZER_NATURAL_ANGLE_DEG
        hoveredFlake = null
        filingDistanceAccum = 0f
        filingProgress = 0f
        completedFilingStrokes = 0
        buffCoverage = 0f
        isCompletingBuff = false
        polishAnimProgress = 0f
        buffedIndices.clear()
        particles.clear()

        for (flake in flakes) {
            flake.isRemoved = false
            flake.isGripped = false
            flake.liftOffsetX = 0f
            flake.liftOffsetY = 0f
            flake.liftProgress = 0f
        }
        for (dust in dustSpots) {
            dust.isRemoved = false
        }
        invalidate()
    }

    // --- Test Inspection Accessors ---
    internal fun getMatBoundsForTest(): RectF = RectF(matBounds)
    internal fun getToeBoundsForTest(): RectF = RectF(toeBounds)
    internal fun getFlakesForTest(): List<DryFlake> = flakes
    internal fun getDustSpotsForTest(): List<NailDust> = dustSpots
    internal fun getRoughEdgePointsForTest(): List<PointF> = roughEdgePoints
    internal fun getBuffSamplePointsForTest(): List<PointF> = buffSamplePoints
    internal fun getActiveFlakeForTest(): DryFlake? = activeFlake
    internal fun getFilingProgressForTest(): Float = filingProgress
    internal fun getBuffCoverageForTest(): Float = buffCoverage
    internal fun getParticlesCountForTest(): Int = particles.size

    companion object {
        const val TARGET_FILING_STROKES = 8
    }
}
