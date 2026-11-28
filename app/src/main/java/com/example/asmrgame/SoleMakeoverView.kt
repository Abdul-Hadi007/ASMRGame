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
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class SoleMakeoverView private constructor(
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

    var currentStep: SoleGameStep = SoleGameStep.WASH_DIRT
        private set
    var activeTool: SoleToolType? = null

    var onStepProgressChanged: ((SoleGameStep, Float) -> Unit)? = null
    var onStepCompletedListener: ((SoleGameStep) -> Unit)? = null
    var onLevelCompletedListener: (() -> Unit)? = null
    var onToolDeselectRequested: (() -> Unit)? = null
    var onWrongToolFeedback: (() -> Unit)? = null

    var wrongToolFeedbackCount: Int = 0
        private set

    // --- Coordinate Space ---
    private val matBounds = RectF()
    private val soleBounds = RectF()

    // --- Step 1: Dirt Overlay & Sponge Foam ---
    private var soleAlphaMask: Bitmap? = null
    private var dirtBitmap: Bitmap? = null
    private var dirtCanvas: Canvas? = null
    private var dirtFadeAlpha: Float = 1f
    private var isDirtFadeStarted: Boolean = false
    private val dirtSamplePoints = mutableListOf<PointF>()
    private val cleanedSampleIndices = mutableSetOf<Int>()
    private val foamBubbles = mutableListOf<FoamBubbleSprite>()

    // --- Step 2: Embedded Nail & Glass ---
    private val sharpObjects = mutableListOf<SharpObject>()
    private var activeSharpObject: SharpObject? = null
    private var gripStartTipX = 0f
    private var gripStartTipY = 0f

    // --- Step 3: 7 Pimples + Spot Gel ---
    private val pimples = mutableListOf<SolePimple>()
    private var activePimple: SolePimple? = null
    private var squeezeStartUptimeMs = 0L
    private val poppingStartUptimeMs = mutableMapOf<Int, Long>()

    // --- Step 4: Heel Scrape & Bandage ---
    private var scrapeCenterX = 0f
    private var scrapeCenterY = 0f
    private var scrapeWidth = 0f
    private var scrapeHeight = 0f
    private var isBandageSnapped = false
    private var isCompletingBandage = false
    private var finishAnimProgress = 0f
    private var finishAnimator: ValueAnimator? = null
    private var dirtFadeAnimator: ValueAnimator? = null

    // --- Particles & Hint ---
    private val particles = mutableListOf<Particle>()
    private var isHintActive = false
    private var hintProgress = 0f
    private var hintAnimator: ValueAnimator? = null

    // --- Touch Tracking ---
    private var touchX = -100f
    private var touchY = -100f
    private var lastTouchX = -100f
    private var lastTouchY = -100f
    private var isTouching = false
    private var wrongToolTriggeredThisDrag = false
    private var lastWorkEventTimeMs = 0L

    // --- Paints ---
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.STROKE
        strokeWidth = 84f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val eraseCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL
    }
    private val maskClipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val layerAlphaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val soleGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toolShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(55, 0, 0, 0)
    }
    private val slitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f
        color = Color.argb(170, 183, 28, 28)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val victoryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E65100")
        textSize = 34f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private var frameTickScheduled = false
    private val frameRunnable = object : Runnable {
        override fun run() {
            frameTickScheduled = false
            val changed = updateFrame()
            if (changed) {
                invalidate()
            }
            if (!isInEditMode && (
                    isTouching ||
                        foamBubbles.isNotEmpty() ||
                        particles.isNotEmpty() ||
                        poppingStartUptimeMs.isNotEmpty() ||
                        soundManager.isToolSoundPlaying
                    )
            ) {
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
        initDirtLayer(w, h)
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
        finishAnimator?.cancel()
        dirtFadeAnimator?.cancel()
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

        // Cropped sr_sole_clean is 770x1750 (aspect 0.44)
        val soleAspect = 770f / 1750f
        var soleH = matH * 0.885f
        var soleW = soleH * soleAspect
        if (soleW > matW * 0.72f) {
            soleW = matW * 0.72f
            soleH = soleW / soleAspect
        }
        val soleLeft = matBounds.centerX() - soleW * 0.5f
        val soleTop = matBounds.top + (matH - soleH) * 0.48f
        soleBounds.set(soleLeft, soleTop, soleLeft + soleW, soleTop + soleH)

        erasePaint.strokeWidth = (soleW * 0.21f).coerceIn(58f, 118f)
        victoryTextPaint.textSize = (w * 0.042f).coerceIn(24f, 40f)

        // Subtle soft mint ambient halo behind the sole
        soleGlowPaint.shader = RadialGradient(
            soleBounds.centerX(),
            soleBounds.centerY(),
            soleH * 0.54f,
            intArrayOf(
                Color.argb(95, 77, 182, 172),
                Color.argb(40, 128, 203, 196),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        // Step 2: Sharp objects
        sharpObjects.clear()
        for (a in SoleLevelAnchors.SHARP_OBJECTS) {
            sharpObjects.add(
                SharpObject(
                    kind = a.kind,
                    x = soleBounds.left + a.normX * soleW,
                    y = soleBounds.top + a.normY * soleH,
                    width = a.widthRatio * soleW,
                    height = a.heightRatio * soleH,
                    pullAngleDeg = a.pullAngleDeg
                )
            )
        }

        // Step 3: 7 Pimples
        pimples.clear()
        for (p in SoleLevelAnchors.PIMPLES) {
            pimples.add(
                SolePimple(
                    id = p.id,
                    x = soleBounds.left + p.normX * soleW,
                    y = soleBounds.top + p.normY * soleH,
                    size = p.sizeRatio * soleW
                )
            )
        }

        // Step 4: Heel Scrape
        scrapeCenterX = soleBounds.left + SoleLevelAnchors.SCRAPE_NORM_X * soleW
        scrapeCenterY = soleBounds.top + SoleLevelAnchors.SCRAPE_NORM_Y * soleH
        scrapeWidth = SoleLevelAnchors.SCRAPE_WIDTH_RATIO * soleW
        scrapeHeight = SoleLevelAnchors.SCRAPE_HEIGHT_RATIO * soleH
    }

    private fun initDirtLayer(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return

        soleAlphaMask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            SpriteManager.srSoleClean?.let { clean ->
                c.drawBitmap(clean, null, soleBounds, null)
            }
        }

        dirtBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        dirtCanvas = Canvas(dirtBitmap!!).apply {
            val smear = SpriteManager.srDirtSmear
            if (smear != null) {
                for (patch in SoleLevelAnchors.DIRT_PATCHES) {
                    val cx = soleBounds.left + patch.normX * soleBounds.width()
                    val cy = soleBounds.top + patch.normY * soleBounds.height()
                    val pw = patch.widthRatio * soleBounds.width()
                    val ph = patch.heightRatio * soleBounds.height()
                    save()
                    translate(cx, cy)
                    rotate(patch.rotationDeg)
                    drawBitmap(smear, null, RectF(-pw * 0.5f, -ph * 0.5f, pw * 0.5f, ph * 0.5f), null)
                    restore()
                }
            } else {
                val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(200, 109, 76, 65)
                }
                for (patch in SoleLevelAnchors.DIRT_PATCHES) {
                    val cx = soleBounds.left + patch.normX * soleBounds.width()
                    val cy = soleBounds.top + patch.normY * soleBounds.height()
                    drawOval(
                        RectF(
                            cx - patch.widthRatio * soleBounds.width() * 0.5f,
                            cy - patch.heightRatio * soleBounds.height() * 0.5f,
                            cx + patch.widthRatio * soleBounds.width() * 0.5f,
                            cy + patch.heightRatio * soleBounds.height() * 0.5f
                        ),
                        fallbackPaint
                    )
                }
            }
            // Clip dirt strictly to the sole silhouette
            soleAlphaMask?.let { mask ->
                drawBitmap(mask, 0f, 0f, maskClipPaint)
            }
        }

        dirtFadeAlpha = 1f
        isDirtFadeStarted = false

        dirtSamplePoints.clear()
        cleanedSampleIndices.clear()

        val bmp = dirtBitmap ?: return
        val step = maxOf((soleBounds.width() * 0.032f).toInt(), 12)
        val xStart = soleBounds.left.toInt().coerceIn(0, w - 1)
        val xEnd = soleBounds.right.toInt().coerceIn(0, w - 1)
        val yStart = soleBounds.top.toInt().coerceIn(0, h - 1)
        val yEnd = soleBounds.bottom.toInt().coerceIn(0, h - 1)

        var y = yStart
        while (y <= yEnd) {
            var x = xStart
            while (x <= xEnd) {
                if (Color.alpha(bmp.getPixel(x, y)) > 35) {
                    dirtSamplePoints.add(PointF(x.toFloat(), y.toFloat()))
                }
                x += step
            }
            y += step
        }
    }

    private fun updateFrame(): Boolean {
        var changed = false
        val now = SystemClock.uptimeMillis()

        // Timeout tool sound if pointer stopped moving
        if (isTouching && soundManager.isToolSoundPlaying && System.currentTimeMillis() - lastWorkEventTimeMs > 150L) {
            soundManager.stopToolSound()
        }

        // Advance active pimple squeeze hold -> pop transition
        val squeezing = activePimple
        if (squeezing != null && squeezing.state == PimpleState.SQUEEZING) {
            val elapsed = (now - squeezeStartUptimeMs).coerceAtLeast(0L)
            squeezing.squeezeElapsedMs = elapsed
            if (elapsed >= PIMPLE_SQUEEZE_HOLD_MS) {
                completePimplePop(squeezing, now)
            }
            changed = true
        }

        // Advance popping Frame 3 -> after-pop Frame 4
        if (poppingStartUptimeMs.isNotEmpty()) {
            val doneIds = mutableListOf<Int>()
            for ((id, startMs) in poppingStartUptimeMs) {
                val p = pimples.firstOrNull { it.id == id }
                if (p == null || p.state != PimpleState.POPPING) {
                    doneIds.add(id)
                } else {
                    val elapsed = (now - startMs).coerceAtLeast(0L)
                    p.popElapsedMs = elapsed
                    if (elapsed >= PIMPLE_POP_FRAME_MS) {
                        p.state = PimpleState.AFTER_POP
                        doneIds.add(id)
                        changed = true
                    }
                }
            }
            for (id in doneIds) {
                poppingStartUptimeMs.remove(id)
            }
        }

        // Update sponge foam bubbles
        val foamIter = foamBubbles.iterator()
        while (foamIter.hasNext()) {
            if (!foamIter.next().update()) {
                foamIter.remove()
            }
            changed = true
        }

        // Update particles
        val pIter = particles.iterator()
        while (pIter.hasNext()) {
            if (!pIter.next().update()) {
                pIter.remove()
            }
            changed = true
        }

        return changed
    }

    // --- Working Contact Point ---

    fun getWorkingContactPoint(tool: SoleToolType, fingerX: Float, fingerY: Float): PointF {
        val (wx, wy) = SoleLevelAnchors.computeWorkingPoint(
            tool = tool,
            fingerX = fingerX,
            fingerY = fingerY,
            matWidth = matBounds.width().coerceAtLeast(320f)
        )
        return PointF(wx, wy)
    }

    // --- Rendering ---

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 0. Treatment Mat
        SpriteManager.treatmentMat?.let { mat ->
            canvas.drawBitmap(mat, null, matBounds, null)
        }

        // Soft mint halo around sole
        canvas.drawOval(
            RectF(
                soleBounds.left - soleBounds.width() * 0.08f,
                soleBounds.top - soleBounds.height() * 0.02f,
                soleBounds.right + soleBounds.width() * 0.08f,
                soleBounds.bottom + soleBounds.height() * 0.02f
            ),
            soleGlowPaint
        )

        // 1. Clean Sole Base
        SpriteManager.srSoleClean?.let { sole ->
            canvas.drawBitmap(sole, null, soleBounds, null)
        }

        // 2. Heel Scrape (behind bandage once snapped)
        drawHeelScrape(canvas)

        // 3. 7 Pimples (4-frame state machine + gel dab)
        drawPimples(canvas)

        // 4. Embedded Nail & Glass Shard
        drawSharpObjects(canvas)

        // 5. Wipeable Dirt Layer (Step 1)
        dirtBitmap?.let { bmp ->
            if (dirtFadeAlpha > 0.01f) {
                layerAlphaPaint.alpha = (dirtFadeAlpha * 255).toInt().coerceIn(0, 255)
                canvas.drawBitmap(bmp, 0f, 0f, layerAlphaPaint)
            }
        }

        // 6. Sponge Foam Bubbles
        drawFoamBubbles(canvas)

        // 7. Snapped Bandage (Step 4 completed state)
        if (isBandageSnapped) {
            drawSnappedBandage(canvas)
        }

        // 8. Sparkles & Confetti
        drawParticles(canvas)

        // 9. Hint Ring
        if (isHintActive) {
            drawHintGuidance(canvas)
        }

        // 10. Celebration Overlay
        if (isCompletingBandage || currentStep == SoleGameStep.COMPLETED) {
            drawCelebration(canvas)
        }

        // 11. Active Tool held at finger anchor
        if (isTouching) {
            activeTool?.let { tool ->
                if (!(tool == SoleToolType.BANDAGE && isBandageSnapped)) {
                    drawActiveTool(canvas, tool, touchX, touchY)
                }
            }
        }
    }

    private fun drawHeelScrape(canvas: Canvas) {
        val bmp = SpriteManager.srHeelScrapes ?: return
        val rect = RectF(
            scrapeCenterX - scrapeWidth * 0.5f,
            scrapeCenterY - scrapeHeight * 0.5f,
            scrapeCenterX + scrapeWidth * 0.5f,
            scrapeCenterY + scrapeHeight * 0.5f
        )
        canvas.drawBitmap(bmp, null, rect, null)
    }

    private fun drawPimples(canvas: Canvas) {
        for (p in pimples) {
            val bmp = when (p.state) {
                PimpleState.READY -> SpriteManager.srPimpleReady
                PimpleState.SQUEEZING -> SpriteManager.srPimpleSqueeze
                PimpleState.POPPING -> SpriteManager.srPimplePop
                PimpleState.AFTER_POP, PimpleState.GELLED -> SpriteManager.srPimpleAfterPop
            }
            val half = p.size * 0.5f
            val rect = RectF(p.x - half, p.y - half, p.x + half, p.y + half)
            if (bmp != null) {
                canvas.drawBitmap(bmp, null, rect, null)
            } else {
                SpriteManager.srRaisedSpot?.let { canvas.drawBitmap(it, null, rect, null) }
            }

            if (p.state == PimpleState.GELLED) {
                SpriteManager.srGelDab?.let { dab ->
                    val dabW = p.size * 0.44f
                    val dabH = dabW * (dab.height.toFloat() / dab.width.coerceAtLeast(1))
                    val dabRect = RectF(
                        p.x - dabW * 0.5f,
                        p.y - dabH * 0.5f,
                        p.x + dabW * 0.5f,
                        p.y + dabH * 0.5f
                    )
                    canvas.drawBitmap(dab, null, dabRect, null)
                }
            }
        }
    }

    private fun drawSharpObjects(canvas: Canvas) {
        for (obj in sharpObjects) {
            if (obj.isRemoved) {
                // Subtle healed entry mark
                slitPaint.alpha = 85
                canvas.drawLine(
                    obj.x - 10f,
                    obj.y - 4f,
                    obj.x + 10f,
                    obj.y + 4f,
                    slitPaint
                )
                continue
            }

            // Entry skin slit beneath object
            slitPaint.alpha = 180
            canvas.drawLine(
                obj.x - obj.width * 0.16f,
                obj.y - 4f,
                obj.x + obj.width * 0.16f,
                obj.y + 5f,
                slitPaint
            )

            val bmp = when (obj.kind) {
                SharpObjectKind.METAL_NAIL -> SpriteManager.srFlatHeadNail
                SharpObjectKind.GLASS_SHARD -> SpriteManager.srGlassShard
            } ?: continue

            val cx = obj.x + obj.pullOffsetX
            val cy = obj.y + obj.pullOffsetY
            val rect = RectF(
                cx - obj.width * 0.5f,
                cy - obj.height * 0.5f,
                cx + obj.width * 0.5f,
                cy + obj.height * 0.5f
            )
            canvas.drawBitmap(bmp, null, rect, null)
        }
    }

    private fun drawFoamBubbles(canvas: Canvas) {
        val foam = SpriteManager.srFoamBubbles ?: return
        for (b in foamBubbles) {
            val half = b.size * 0.5f
            layerAlphaPaint.alpha = (b.life * 225).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(b.x, b.y)
            canvas.rotate(b.rotation)
            canvas.drawBitmap(foam, null, RectF(-half, -half, half, half), layerAlphaPaint)
            canvas.restore()
        }
    }

    private fun drawSnappedBandage(canvas: Canvas) {
        val bandage = SpriteManager.srToolBandage ?: return
        val bw = SoleLevelAnchors.computeToolSize(matBounds.width().coerceAtLeast(320f), SoleToolType.BANDAGE)
        val bh = bw * SoleLevelAnchors.getToolAspectRatio(SoleToolType.BANDAGE)
        val rect = RectF(-bw * 0.5f, -bh * 0.5f, bw * 0.5f, bh * 0.5f)
        canvas.save()
        canvas.translate(scrapeCenterX, scrapeCenterY)
        canvas.rotate(-14f)
        canvas.drawBitmap(bandage, null, rect, null)
        canvas.restore()
    }

    private fun drawParticles(canvas: Canvas) {
        val goldSparkle = SpriteManager.fxGoldenSparkle
        for (p in particles) {
            if (goldSparkle != null) {
                val r = p.size * 1.4f
                layerAlphaPaint.alpha = (p.alpha * 255).toInt().coerceIn(0, 255)
                canvas.save()
                canvas.rotate(p.rotation, p.x, p.y)
                canvas.drawBitmap(goldSparkle, null, RectF(p.x - r, p.y - r, p.x + r, p.y + r), layerAlphaPaint)
                canvas.restore()
            } else {
                particlePaint.color = p.color
                particlePaint.alpha = (p.alpha * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(p.x, p.y, p.size, particlePaint)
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
            SoleGameStep.WASH_DIRT -> {
                val bmp = dirtBitmap
                if (bmp != null) {
                    dirtSamplePoints.firstOrNull { pt ->
                        val px = pt.x.toInt().coerceIn(0, bmp.width - 1)
                        val py = pt.y.toInt().coerceIn(0, bmp.height - 1)
                        Color.alpha(bmp.getPixel(px, py)) > 35
                    } ?: PointF(soleBounds.centerX(), soleBounds.centerY())
                } else {
                    PointF(soleBounds.centerX(), soleBounds.centerY())
                }
            }
            SoleGameStep.REMOVE_SHARP_OBJECTS -> {
                sharpObjects.firstOrNull { !it.isRemoved }?.let { PointF(it.x, it.y) }
            }
            SoleGameStep.TREAT_SPOTS -> {
                pimples.firstOrNull { it.state == PimpleState.AFTER_POP }?.let { PointF(it.x, it.y) }
                    ?: pimples.firstOrNull { it.state == PimpleState.READY }?.let { PointF(it.x, it.y) }
            }
            SoleGameStep.COVER_SCRAPE -> {
                PointF(scrapeCenterX, scrapeCenterY)
            }
            SoleGameStep.COMPLETED -> null
        }
    }

    private fun drawCelebration(canvas: Canvas) {
        val p = if (currentStep == SoleGameStep.COMPLETED) 1f else finishAnimProgress
        val maxR = hypot(width.toFloat(), height.toFloat()) * 0.50f
        for (ring in 0..2) {
            val rp = (p * 1.4f - ring * 0.22f).coerceIn(0f, 1f)
            if (rp > 0f && rp < 1f) {
                ringPaint.strokeWidth = 12f * (1f - rp)
                ringPaint.color = Color.argb(((1f - rp) * 190).toInt(), 255, 215, 0)
                canvas.drawCircle(scrapeCenterX, scrapeCenterY, maxR * rp, ringPaint)
            }
        }
        if (p in 0.1f..0.95f) {
            val alpha = if (p < 0.4f) {
                ((p - 0.1f) / 0.3f * 255).toInt()
            } else {
                ((0.95f - p) / 0.55f * 255).toInt()
            }.coerceIn(0, 255)
            victoryTextPaint.alpha = alpha
            victoryTextPaint.setShadowLayer(12f, 0f, 3f, Color.argb(alpha, 255, 241, 118))
            canvas.drawText("✨ SOLE RESCUED! ✨", matBounds.centerX(), matBounds.top + 88f, victoryTextPaint)
        }
    }

    private fun drawActiveTool(canvas: Canvas, tool: SoleToolType, fingerX: Float, fingerY: Float) {
        val sprite = when (tool) {
            SoleToolType.SPONGE -> SpriteManager.srToolSponge
            SoleToolType.PLIERS -> SpriteManager.srToolPliers
            SoleToolType.PIMPLE_POPPER -> SpriteManager.srToolPimplePopper
            SoleToolType.SPOT_GEL -> SpriteManager.srToolSpotGel
            SoleToolType.BANDAGE -> SpriteManager.srToolBandage
        } ?: return

        val matW = matBounds.width().coerceAtLeast(320f)
        val toolW = SoleLevelAnchors.computeToolSize(matW, tool)
        val toolH = toolW * SoleLevelAnchors.getToolAspectRatio(tool)

        if (tool == SoleToolType.PLIERS) {
            val (hx, hy) = SoleLevelAnchors.getPliersRawHandleNormalized()
            val localRect = RectF(-hx * toolW, -hy * toolH, (1f - hx) * toolW, (1f - hy) * toolH)

            canvas.save()
            canvas.translate(fingerX + 8f, fingerY + 12f)
            canvas.rotate(SoleLevelAnchors.PLIERS_RENDER_ROTATION_DEG)
            canvas.drawBitmap(sprite, null, localRect, toolShadowPaint)
            canvas.restore()

            canvas.save()
            canvas.translate(fingerX, fingerY)
            canvas.rotate(SoleLevelAnchors.PLIERS_RENDER_ROTATION_DEG)
            canvas.drawBitmap(sprite, null, localRect, null)
            canvas.restore()
            return
        }

        val (ax, ay) = SoleLevelAnchors.getToolFingerAnchorNormalized(tool)
        val left = fingerX - ax * toolW
        val top = fingerY - ay * toolH
        val destRect = RectF(left, top, left + toolW, top + toolH)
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
            SoleGameStep.WASH_DIRT -> tool == SoleToolType.SPONGE
            SoleGameStep.REMOVE_SHARP_OBJECTS -> tool == SoleToolType.PLIERS
            SoleGameStep.TREAT_SPOTS -> tool == SoleToolType.PIMPLE_POPPER || tool == SoleToolType.SPOT_GEL
            SoleGameStep.COVER_SCRAPE -> !isBandageSnapped && !isCompletingBandage && tool == SoleToolType.BANDAGE
            SoleGameStep.COMPLETED -> false
        }
    }

    private fun isOverAnyTreatmentTarget(wx: Float, wy: Float): Boolean {
        if (currentStep == SoleGameStep.WASH_DIRT && hasRemainingDirtNear(wx, wy, 48f)) return true
        if (sharpObjects.any { !it.isRemoved && hypot(wx - it.x, wy - it.y) <= maxOf(it.width, it.height) * 0.55f }) return true
        if (pimples.any {
                (it.state == PimpleState.READY || it.state == PimpleState.AFTER_POP) &&
                    hypot(wx - it.x, wy - it.y) <= maxOf(it.size * 0.48f, 44f)
            }
        ) return true
        if (currentStep == SoleGameStep.COVER_SCRAPE && !isBandageSnapped &&
            hypot(wx - scrapeCenterX, wy - scrapeCenterY) <= maxOf(scrapeWidth, scrapeHeight) * 0.58f
        ) return true
        return false
    }

    private fun triggerWrongToolOnce() {
        if (!wrongToolTriggeredThisDrag) {
            wrongToolTriggeredThisDrag = true
            wrongToolFeedbackCount++
            soundManager.playBuzzerSound()
            soundManager.vibrateError()
            onWrongToolFeedback?.invoke()
        }
    }

    private fun checkWrongToolAt(fingerX: Float, fingerY: Float): Boolean {
        val tool = activeTool ?: return false
        if (currentStep == SoleGameStep.COMPLETED || isCompletingBandage) return false
        val wp = getWorkingContactPoint(tool, fingerX, fingerY)

        if (!isCurrentToolValidForStep()) {
            if (isOverAnyTreatmentTarget(wp.x, wp.y)) {
                triggerWrongToolOnce()
                return true
            }
            return false
        }

        // Within TREAT_SPOTS, applying Spot Gel directly onto an unpopped READY pimple is invalid
        if (currentStep == SoleGameStep.TREAT_SPOTS && tool == SoleToolType.SPOT_GEL) {
            val hitsAfterPop = pimples.any {
                it.state == PimpleState.AFTER_POP &&
                    hypot(wp.x - it.x, wp.y - it.y) <= maxOf(it.size * 0.50f, 46f)
            }
            val hitsReady = pimples.any {
                it.state == PimpleState.READY &&
                    hypot(wp.x - it.x, wp.y - it.y) <= maxOf(it.size * 0.46f, 42f)
            }
            if (!hitsAfterPop && hitsReady) {
                triggerWrongToolOnce()
                return true
            }
        }
        return false
    }

    private fun handleTouchDown(x: Float, y: Float) {
        if (isHintActive) dismissHint()
        if (currentStep == SoleGameStep.COMPLETED || isCompletingBandage) {
            soundManager.stopToolSound()
            return
        }

        val tool = activeTool ?: run {
            soundManager.stopToolSound()
            return
        }

        if (checkWrongToolAt(x, y)) {
            soundManager.stopToolSound()
            return
        }

        val wp = getWorkingContactPoint(tool, x, y)
        when (tool) {
            SoleToolType.SPONGE -> scrubDirtAlongSegment(wp.x, wp.y, wp.x, wp.y)
            SoleToolType.PLIERS -> tryGripSharpObject(wp.x, wp.y)
            SoleToolType.PIMPLE_POPPER -> handlePopperAt(wp.x, wp.y)
            SoleToolType.SPOT_GEL -> handleSpotGelAt(wp.x, wp.y)
            SoleToolType.BANDAGE -> checkBandageSnap(wp.x, wp.y)
        }
    }

    private fun handleTouchMove(prevX: Float, prevY: Float, currX: Float, currY: Float) {
        if (currentStep == SoleGameStep.COMPLETED || isCompletingBandage) {
            soundManager.stopToolSound()
            return
        }

        val tool = activeTool ?: run {
            soundManager.stopToolSound()
            return
        }

        if (checkWrongToolAt(currX, currY)) {
            soundManager.stopToolSound()
            return
        }

        val prevWp = getWorkingContactPoint(tool, prevX, prevY)
        val currWp = getWorkingContactPoint(tool, currX, currY)

        when (tool) {
            SoleToolType.SPONGE -> scrubDirtAlongSegment(prevWp.x, prevWp.y, currWp.x, currWp.y)
            SoleToolType.PLIERS -> dragSharpObject(currWp.x, currWp.y)
            SoleToolType.PIMPLE_POPPER -> handlePopperAt(currWp.x, currWp.y)
            SoleToolType.SPOT_GEL -> handleSpotGelAt(currWp.x, currWp.y)
            SoleToolType.BANDAGE -> checkBandageSnap(currWp.x, currWp.y)
        }
    }

    private fun handleTouchUp() {
        soundManager.stopToolSound()
        activeSharpObject?.let {
            it.isGripped = false
            it.pullOffsetX = 0f
            it.pullOffsetY = 0f
            activeSharpObject = null
        }
        resetActiveSqueezingPimple()
    }

    // --- Step 1: Sponge Scrub ---

    private fun hasRemainingDirtNear(x: Float, y: Float, radius: Float): Boolean {
        val bmp = dirtBitmap ?: return false
        val cx = x.toInt()
        val cy = y.toInt()
        val r = radius.toInt()
        val step = (r / 3).coerceAtLeast(6)
        var dy = -r
        while (dy <= r) {
            var dx = -r
            while (dx <= r) {
                if (dx * dx + dy * dy <= r * r) {
                    val px = cx + dx
                    val py = cy + dy
                    if (px in 0 until bmp.width && py in 0 until bmp.height) {
                        if (Color.alpha(bmp.getPixel(px, py)) > 35) return true
                    }
                }
                dx += step
            }
            dy += step
        }
        return false
    }

    private fun scrubDirtAlongSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (currentStep != SoleGameStep.WASH_DIRT || isDirtFadeStarted) {
            soundManager.stopToolSound()
            return
        }

        val probeRadius = erasePaint.strokeWidth * 0.56f
        val hasDirtAtTip = hasRemainingDirtNear(x1, y1, probeRadius)

        dirtCanvas?.let { cvs ->
            if (hypot(x1 - x0, y1 - y0) < 2f) {
                cvs.drawCircle(x1, y1, erasePaint.strokeWidth * 0.5f, eraseCirclePaint)
            } else {
                cvs.drawLine(x0, y0, x1, y1, erasePaint)
            }
        }

        if (hasDirtAtTip) {
            lastWorkEventTimeMs = System.currentTimeMillis()
            soundManager.startToolSound(ToolSoundType.SPONGE)
            soundManager.vibrateTick(45)
            spawnFoamBubble(x1, y1)
        } else {
            soundManager.stopToolSound()
        }

        val bmp = dirtBitmap
        if (bmp != null) {
            for ((idx, pt) in dirtSamplePoints.withIndex()) {
                if (!cleanedSampleIndices.contains(idx)) {
                    val px = pt.x.toInt().coerceIn(0, bmp.width - 1)
                    val py = pt.y.toInt().coerceIn(0, bmp.height - 1)
                    if (Color.alpha(bmp.getPixel(px, py)) <= 35) {
                        cleanedSampleIndices.add(idx)
                    }
                }
            }
        }

        val total = dirtSamplePoints.size.toFloat().coerceAtLeast(1f)
        val cleanedPercent = (cleanedSampleIndices.size / total).coerceIn(0f, 1f)
        onStepProgressChanged?.invoke(SoleGameStep.WASH_DIRT, cleanedPercent)

        if (cleanedPercent >= 0.90f && !isDirtFadeStarted && currentStep == SoleGameStep.WASH_DIRT) {
            isDirtFadeStarted = true
            soundManager.stopToolSound()
            soundManager.playChime()
            soundManager.vibrateSuccess()
            spawnSparkles(soleBounds.centerX(), soleBounds.centerY(), 18)
            dirtFadeAnimator?.cancel()
            dirtFadeAnimator = ValueAnimator.ofFloat(dirtFadeAlpha, 0f).apply {
                duration = 450
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { va ->
                    dirtFadeAlpha = va.animatedValue as Float
                    invalidate()
                }
            }
            dirtFadeAnimator?.start()
            advanceStep(SoleGameStep.REMOVE_SHARP_OBJECTS)
        }
    }

    private fun spawnFoamBubble(cx: Float, cy: Float) {
        if (foamBubbles.size >= 24) {
            foamBubbles.removeAt(0)
        }
        foamBubbles.add(
            FoamBubbleSprite(
                x = cx + (Random.nextFloat() - 0.5f) * 44f,
                y = cy + (Random.nextFloat() - 0.5f) * 34f,
                size = soleBounds.width() * (0.16f + Random.nextFloat() * 0.12f),
                rotation = Random.nextFloat() * 360f,
                life = 1f,
                decay = 0.028f
            )
        )
        ensureFrameTickRunning()
    }

    // --- Step 2: Pliers (Nail & Glass Shard) ---

    private fun tryGripSharpObject(tipX: Float, tipY: Float) {
        if (currentStep != SoleGameStep.REMOVE_SHARP_OBJECTS) return
        val target = sharpObjects.firstOrNull { obj ->
            !obj.isRemoved &&
                hypot(tipX - obj.x, tipY - obj.y) <= maxOf(obj.width, obj.height) * 0.58f
        } ?: return

        activeSharpObject = target
        target.isGripped = true
        gripStartTipX = tipX
        gripStartTipY = tipY
        soundManager.vibrateTick(90)
    }

    private fun dragSharpObject(tipX: Float, tipY: Float) {
        if (currentStep != SoleGameStep.REMOVE_SHARP_OBJECTS) return
        val gripped = activeSharpObject
        if (gripped == null) {
            tryGripSharpObject(tipX, tipY)
            return
        }
        if (gripped.isRemoved) {
            activeSharpObject = null
            return
        }

        val dx = tipX - gripStartTipX
        val dy = tipY - gripStartTipY
        val pullDist = hypot(dx, dy)
        gripped.pullOffsetX = dx * 0.72f
        gripped.pullOffsetY = dy * 0.72f
        soundManager.vibrateTick(55)

        val pullThreshold = (soleBounds.width() * 0.13f).coerceIn(48f, 75f)
        if (pullDist >= pullThreshold) {
            gripped.isRemoved = true
            gripped.isGripped = false
            activeSharpObject = null

            when (gripped.kind) {
                SharpObjectKind.METAL_NAIL -> soundManager.playNailPullSound()
                SharpObjectKind.GLASS_SHARD -> soundManager.playGlassPullSound()
            }
            soundManager.vibratePop()
            spawnSparkles(gripped.x, gripped.y, 14)

            val removedCount = sharpObjects.count { it.isRemoved }
            val progress = removedCount / sharpObjects.size.toFloat().coerceAtLeast(1f)
            onStepProgressChanged?.invoke(SoleGameStep.REMOVE_SHARP_OBJECTS, progress)

            if (removedCount == sharpObjects.size && currentStep == SoleGameStep.REMOVE_SHARP_OBJECTS) {
                soundManager.playChime()
                soundManager.vibrateSuccess()
                advanceStep(SoleGameStep.TREAT_SPOTS)
            }
        }
    }

    // --- Step 3: Pimple Popper & Spot Gel ---

    private fun handlePopperAt(tipX: Float, tipY: Float) {
        if (currentStep != SoleGameStep.TREAT_SPOTS) return
        val now = SystemClock.uptimeMillis()

        val current = activePimple
        if (current != null && current.state == PimpleState.SQUEEZING) {
            val keepRadius = maxOf(current.size * 0.62f, 52f)
            if (hypot(tipX - current.x, tipY - current.y) <= keepRadius) {
                val elapsed = (now - squeezeStartUptimeMs).coerceAtLeast(0L)
                current.squeezeElapsedMs = elapsed
                if (elapsed >= PIMPLE_SQUEEZE_HOLD_MS) {
                    completePimplePop(current, now)
                }
                return
            } else {
                // Dragged off before pop completed -> reset to Frame 1 READY
                resetActiveSqueezingPimple()
            }
        }

        val target = pimples.firstOrNull { p ->
            p.state == PimpleState.READY &&
                hypot(tipX - p.x, tipY - p.y) <= maxOf(p.size * 0.50f, 46f)
        } ?: return

        activePimple = target
        target.state = PimpleState.SQUEEZING
        target.squeezeElapsedMs = 0L
        squeezeStartUptimeMs = now
        soundManager.playPopperPinchSound()
        soundManager.vibrateTick(70)
        ensureFrameTickRunning()
    }

    private fun resetActiveSqueezingPimple() {
        val current = activePimple ?: return
        if (current.state == PimpleState.SQUEEZING) {
            current.state = PimpleState.READY
            current.squeezeElapsedMs = 0L
        }
        activePimple = null
    }

    private fun completePimplePop(pimple: SolePimple, now: Long) {
        if (pimple.state != PimpleState.SQUEEZING) return
        pimple.state = PimpleState.POPPING
        pimple.popElapsedMs = 0L
        activePimple = null
        poppingStartUptimeMs[pimple.id] = now

        // Synchronized wet pop + female reaction ("ah!") on Frame 3
        soundManager.playPimplePopAndReaction()
        soundManager.vibratePop()
        spawnSparkles(pimple.x, pimple.y, 10)
        updateTreatSpotsProgress()
        ensureFrameTickRunning()
    }

    private fun handleSpotGelAt(tipX: Float, tipY: Float) {
        if (currentStep != SoleGameStep.TREAT_SPOTS) return
        val target = pimples.firstOrNull { p ->
            p.state == PimpleState.AFTER_POP &&
                hypot(tipX - p.x, tipY - p.y) <= maxOf(p.size * 0.52f, 48f)
        } ?: return

        target.state = PimpleState.GELLED
        soundManager.playSpotGelSound()
        soundManager.vibrateTick(80)
        spawnSparkles(target.x, target.y, 8)
        updateTreatSpotsProgress()

        if (pimples.all { it.state == PimpleState.GELLED } && currentStep == SoleGameStep.TREAT_SPOTS) {
            soundManager.playChime()
            soundManager.vibrateSuccess()
            advanceStep(SoleGameStep.COVER_SCRAPE)
        }
    }

    private fun updateTreatSpotsProgress() {
        val total = (pimples.size * 2).toFloat().coerceAtLeast(1f)
        var score = 0
        for (p in pimples) {
            when (p.state) {
                PimpleState.POPPING, PimpleState.AFTER_POP -> score += 1
                PimpleState.GELLED -> score += 2
                else -> {}
            }
        }
        onStepProgressChanged?.invoke(SoleGameStep.TREAT_SPOTS, (score / total).coerceIn(0f, 1f))
    }

    // --- Step 4: Bandage ---

    private fun checkBandageSnap(centerX: Float, centerY: Float) {
        if (currentStep != SoleGameStep.COVER_SCRAPE || isBandageSnapped || isCompletingBandage) return
        val snapRadius = (soleBounds.width() * 0.24f).coerceAtLeast(68f)
        if (hypot(centerX - scrapeCenterX, centerY - scrapeCenterY) <= snapRadius) {
            isBandageSnapped = true
            isCompletingBandage = true
            isTouching = false
            activeTool = null
            onToolDeselectRequested?.invoke()

            soundManager.playBandagePressSound()
            soundManager.vibrateSuccess()
            onStepProgressChanged?.invoke(SoleGameStep.COVER_SCRAPE, 1f)
            spawnSparkles(scrapeCenterX, scrapeCenterY, 20)

            finishAnimator?.cancel()
            finishAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 850
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { va ->
                    finishAnimProgress = va.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        isCompletingBandage = false
                        soundManager.playVictory()
                        advanceStep(SoleGameStep.COMPLETED)
                        onLevelCompletedListener?.invoke()
                    }
                })
            }
            finishAnimator?.start()
        }
    }

    private fun spawnSparkles(cx: Float, cy: Float, count: Int) {
        for (i in 0 until count) {
            val angle = Random.nextFloat() * 6.28f
            val speed = 2f + Random.nextFloat() * 5.5f
            particles.add(
                Particle(
                    x = cx + (Random.nextFloat() - 0.5f) * 28f,
                    y = cy + (Random.nextFloat() - 0.5f) * 28f,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed - 1.5f,
                    size = 10f + Random.nextFloat() * 12f,
                    color = Color.parseColor("#FFD54F"),
                    type = ParticleType.SPARKLE,
                    rotationSpeed = 4f + Random.nextFloat() * 8f,
                    decay = 0.032f
                )
            )
        }
        ensureFrameTickRunning()
    }

    // --- Step Transitions & Controls ---

    private fun advanceStep(next: SoleGameStep) {
        soundManager.stopToolSound()
        val prev = currentStep
        currentStep = next
        activeTool = null
        activeSharpObject = null
        resetActiveSqueezingPimple()
        onToolDeselectRequested?.invoke()
        onStepCompletedListener?.invoke(prev)
    }

    fun selectTool(tool: SoleToolType?) {
        soundManager.stopToolSound()
        activeTool = tool
        if (tool != SoleToolType.PLIERS) {
            activeSharpObject?.let {
                it.isGripped = false
                it.pullOffsetX = 0f
                it.pullOffsetY = 0f
                activeSharpObject = null
            }
        }
        if (tool != SoleToolType.PIMPLE_POPPER) {
            resetActiveSqueezingPimple()
        }
        if (tool != null) {
            soundManager.vibrateTick(65)
        }
        invalidate()
    }

    fun cancelActiveTouchAndStopSounds() {
        isTouching = false
        wrongToolTriggeredThisDrag = false
        handleTouchUp()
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
        finishAnimator?.cancel()
        dirtFadeAnimator?.cancel()
        cancelActiveTouchAndStopSounds()

        currentStep = SoleGameStep.WASH_DIRT
        activeTool = null
        wrongToolFeedbackCount = 0
        isBandageSnapped = false
        isCompletingBandage = false
        finishAnimProgress = 0f
        foamBubbles.clear()
        particles.clear()
        poppingStartUptimeMs.clear()

        for (obj in sharpObjects) {
            obj.isRemoved = false
            obj.isGripped = false
            obj.pullOffsetX = 0f
            obj.pullOffsetY = 0f
        }
        for (p in pimples) {
            p.state = PimpleState.READY
            p.squeezeElapsedMs = 0L
            p.popElapsedMs = 0L
        }
        if (width > 0 && height > 0) {
            initDirtLayer(width, height)
        }
        invalidate()
    }

    // --- Test Inspection Accessors ---
    internal fun getMatBoundsForTest(): RectF = RectF(matBounds)
    internal fun getSoleBoundsForTest(): RectF = RectF(soleBounds)
    internal fun getDirtSamplePointsForTest(): List<PointF> = dirtSamplePoints
    internal fun getDirtBitmapAlphaAtForTest(x: Float, y: Float): Int {
        val bmp = dirtBitmap ?: return 0
        val px = x.toInt().coerceIn(0, bmp.width - 1)
        val py = y.toInt().coerceIn(0, bmp.height - 1)
        return Color.alpha(bmp.getPixel(px, py))
    }
    internal fun getSharpObjectsForTest(): List<SharpObject> = sharpObjects
    internal fun getPimplesForTest(): List<SolePimple> = pimples
    internal fun getBandageSnappedForTest(): Boolean = isBandageSnapped
    internal fun getFoamCountForTest(): Int = foamBubbles.size
    internal fun getScrapeCenterForTest(): PointF = PointF(scrapeCenterX, scrapeCenterY)

    companion object {
        const val PIMPLE_SQUEEZE_HOLD_MS = 260L
        const val PIMPLE_POP_FRAME_MS = 260L
    }
}
