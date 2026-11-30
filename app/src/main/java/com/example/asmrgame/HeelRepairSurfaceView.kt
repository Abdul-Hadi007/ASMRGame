package com.example.asmrgame

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 60 FPS SurfaceView simulation loop for Level 4 (Heel Repair).
 * Manages multi-layer pixel manipulation, tool tracking, particle emission, and step progress.
 */
class HeelRepairSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback, Runnable {

    // Threading & State
    @Volatile
    private var isRunning = false
    private var renderThread: Thread? = null
    private val threadLock = Any()

    // Subsystems
    val audioManager = HeelAudioManager(context)
    val particleSystem = HeelParticleSystem(context)

    // Current Level Progress
    var currentStep: HeelGameStep = HeelGameStep.SCRAPE_DRY_SKIN
        private set
    var activeTool: HeelToolType? = null
        set(value) {
            field = value
            audioManager.stopActiveToolSound()
            if (value != null) {
                audioManager.playToolSelect()
            }
        }

    // Callbacks
    var onStepProgressChanged: ((HeelGameStep, Float) -> Unit)? = null
    var onStepCompletedListener: ((HeelGameStep) -> Unit)? = null
    var onLevelCompletedListener: (() -> Unit)? = null

    // Touch & Tool State
    private var isTouching = false
    private var fingerX = 0f
    private var fingerY = 0f
    private var prevWorkX = 0f
    private var prevWorkY = 0f
    private var hasWorkPoint = false
    private var lastScrapeHapticTime = 0L

    // Step 3 Mask Animation State
    private var isMaskSnapped = false
    private var maskSnapTimeMs = 0L
    private var maskAlpha = 1f
    private var maskHydrationProgress = 0f

    // Step 4 Lotion Rubbing State
    private var lotionRubCount = 0
    private var lotionCoveragePercent = 0f

    // Hint Mode
    var isHintActive: Boolean = false
    private var hintAnimPhase = 0f

    // Dimensions & Geometry
    private val canvasBounds = RectF()
    private val heelBounds = RectF()

    // Bitmaps (1408x1408 base textures)
    private var cleanBaseBmp: Bitmap? = null
    private var crackedOverlayBmp: Bitmap? = null
    private var crackedOverlayCanvas: Canvas? = null
    private var roughOverlayBmp: Bitmap? = null
    private var roughOverlayCanvas: Canvas? = null
    private var maskWrapBmp: Bitmap? = null
    private var lotionSwirlBmp: Bitmap? = null

    // Tool Bitmaps (512x512)
    private var toolScraperBmp: Bitmap? = null
    private var toolPumiceBmp: Bitmap? = null
    private var toolMaskBmp: Bitmap? = null
    private var toolLotionBmp: Bitmap? = null

    // Drawing Paints
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val eraseCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL
    }
    private val softErasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.BLACK
        alpha = 135
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.argb(190, 246, 178, 60)
        strokeCap = Paint.Cap.ROUND
    }

    // Progress Sample Points
    private val crackedSamplePoints = ArrayList<PointF>()
    private val cleanedCrackedIndices = HashSet<Int>()
    private val roughSamplePoints = ArrayList<PointF>()
    private val cleanedRoughIndices = HashSet<Int>()

    init {
        holder.addCallback(this)
        isFocusable = true
        loadAssets()
    }

    private fun reloadOverlays() {
        val res = context.resources
        val opts = BitmapFactory.Options().apply { inScaled = false }
        try {
            crackedOverlayBmp?.recycle()
            val origCracked = BitmapFactory.decodeResource(res, R.drawable.heel_cracked_overlay, opts)
            origCracked?.let {
                crackedOverlayBmp = it.copy(Bitmap.Config.ARGB_8888, true)
                crackedOverlayCanvas = Canvas(crackedOverlayBmp!!)
            }

            roughOverlayBmp?.recycle()
            val origRough = BitmapFactory.decodeResource(res, R.drawable.heel_rough_overlay, opts)
            origRough?.let {
                roughOverlayBmp = it.copy(Bitmap.Config.ARGB_8888, true)
                roughOverlayCanvas = Canvas(roughOverlayBmp!!)
            }
        } catch (_: Throwable) {}
    }

    private fun loadAssets() {
        val res = context.resources
        val opts = BitmapFactory.Options().apply { inScaled = false }

        try {
            cleanBaseBmp = BitmapFactory.decodeResource(res, R.drawable.heel_clean_base, opts)
            reloadOverlays()

            maskWrapBmp = BitmapFactory.decodeResource(res, R.drawable.heel_mask_wrap, opts)
            lotionSwirlBmp = BitmapFactory.decodeResource(res, R.drawable.lotion_swirl, opts)

            toolScraperBmp = BitmapFactory.decodeResource(res, R.drawable.tool_foot_scraper, opts)
            toolPumiceBmp = BitmapFactory.decodeResource(res, R.drawable.tool_pumice_stone, opts)
            toolMaskBmp = BitmapFactory.decodeResource(res, R.drawable.tool_foot_mask, opts)
            toolLotionBmp = BitmapFactory.decodeResource(res, R.drawable.tool_lotion, opts)
        } catch (_: Throwable) {}
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        startRenderThread()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        canvasBounds.set(0f, 0f, width.toFloat(), height.toFloat())
        val bmpW = cleanBaseBmp?.width?.toFloat() ?: 1408f
        val bmpH = cleanBaseBmp?.height?.toFloat() ?: 1408f
        val scale = maxOf(width / bmpW, height / bmpH)
        val scaledW = bmpW * scale
        val scaledH = bmpH * scale
        val left = (width - scaledW) * 0.5f
        val top = (height - scaledH) * 0.5f
        heelBounds.set(left, top, left + scaledW, top + scaledH)

        initSamplePoints()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopRenderThread()
        audioManager.stopActiveToolSound()
    }

    private fun initSamplePoints() {
        crackedSamplePoints.clear()
        cleanedCrackedIndices.clear()
        roughSamplePoints.clear()
        cleanedRoughIndices.clear()

        val bmp = crackedOverlayBmp ?: return
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()

        // Generate ~80 sample points inside the cracked heel elliptical area
        val cx = 470f / 1408f * w
        val cy = 820f / 1408f * h
        val rx = 330f / 1408f * w
        val ry = 400f / 1408f * h

        for (ix in 0..14) {
            for (iy in 0..14) {
                val px = cx - rx + (ix / 14f) * (rx * 2f)
                val py = cy - ry + (iy / 14f) * (ry * 2f)
                val dx = (px - cx) / rx
                val dy = (py - cy) / ry
                if (dx * dx + dy * dy <= 0.88f) {
                    val ipx = px.toInt().coerceIn(0, bmp.width - 1)
                    val ipy = py.toInt().coerceIn(0, bmp.height - 1)
                    if (Color.alpha(bmp.getPixel(ipx, ipy)) > 40) {
                        crackedSamplePoints.add(PointF(px, py))
                        roughSamplePoints.add(PointF(px, py))
                    }
                }
            }
        }
    }

    private fun startRenderThread() {
        synchronized(threadLock) {
            if (isRunning) return
            isRunning = true
            renderThread = Thread(this, "HeelRepairRenderThread").apply { start() }
        }
    }

    private fun stopRenderThread() {
        synchronized(threadLock) {
            isRunning = false
        }
        var retry = true
        while (retry) {
            try {
                renderThread?.join(300)
                retry = false
            } catch (_: InterruptedException) {}
        }
        renderThread = null
    }

    override fun run() {
        val targetFrameTimeMs = 16L
        while (isRunning) {
            val startTime = SystemClock.uptimeMillis()
            var canvas: Canvas? = null

            try {
                canvas = holder.lockCanvas()
                if (canvas != null) {
                    synchronized(holder) {
                        updatePhysics()
                        drawScene(canvas)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                if (canvas != null) {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Throwable) {}
                }
            }

            val elapsed = SystemClock.uptimeMillis() - startTime
            val sleepTime = targetFrameTimeMs - elapsed
            if (sleepTime > 0) {
                try {
                    Thread.sleep(sleepTime)
                } catch (_: InterruptedException) {}
            }
        }
    }

    private fun updatePhysics() {
        particleSystem.update()
        hintAnimPhase = (hintAnimPhase + 0.045f) % (Math.PI.toFloat() * 2f)

        // Step 3: Mask Hydration Timeline (3 seconds)
        if (currentStep == HeelGameStep.APPLY_FOOT_MASK && isMaskSnapped) {
            val elapsed = SystemClock.uptimeMillis() - maskSnapTimeMs
            maskHydrationProgress = (elapsed / 3000f).coerceIn(0f, 1f)
            onStepProgressChanged?.invoke(HeelGameStep.APPLY_FOOT_MASK, maskHydrationProgress)

            // Spawn bubbling hydration particles while absorbing
            if (maskHydrationProgress < 0.85f && Math.random() < 0.28) {
                val bx = heelBounds.left + heelBounds.width() * (0.35f + (Math.random().toFloat() * 0.40f))
                val by = heelBounds.top + heelBounds.height() * (0.45f + (Math.random().toFloat() * 0.35f))
                particleSystem.spawnMaskBubbles(bx, by, 1)
            }

            if (maskHydrationProgress >= 1f) {
                maskAlpha -= 0.035f
                if (maskAlpha <= 0f) {
                    maskAlpha = 0f
                    advanceStep(HeelGameStep.MOISTURIZE_HEEL)
                }
            }
        }
    }

    private fun drawScene(canvas: Canvas) {
        // 1. Draw Clean Heel Base (contains grid background and healthy skin)
        cleanBaseBmp?.let { bmp ->
            canvas.drawBitmap(bmp, null, heelBounds, drawPaint)
        }

        // 2. Draw Cracked Dry-Skin Overlay (Step 1)
        if (currentStep == HeelGameStep.SCRAPE_DRY_SKIN) {
            crackedOverlayBmp?.let { bmp ->
                canvas.drawBitmap(bmp, null, heelBounds, drawPaint)
            }
        }

        // 3. Draw Rough Patch Overlay (Step 2)
        if (currentStep == HeelGameStep.BUFF_ROUGH_PATCHES) {
            roughOverlayBmp?.let { bmp ->
                canvas.drawBitmap(bmp, null, heelBounds, drawPaint)
            }
        }

        // 4. Draw Mask Wrap Overlay (Step 3)
        if (currentStep == HeelGameStep.APPLY_FOOT_MASK && isMaskSnapped && maskAlpha > 0f) {
            maskWrapBmp?.let { bmp ->
                drawPaint.alpha = (maskAlpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawBitmap(bmp, null, heelBounds, drawPaint)
                drawPaint.alpha = 255
            }
        }

        // 5. Draw Lotion Swirls / Absorbed Gloss (Step 4)
        if (currentStep == HeelGameStep.MOISTURIZE_HEEL && lotionRubCount > 0) {
            lotionSwirlBmp?.let { bmp ->
                val lotionAlpha = ((1f - (lotionCoveragePercent * 0.5f)) * 255f).toInt().coerceIn(40, 255)
                drawPaint.alpha = lotionAlpha
                val swirlW = heelBounds.width() * 0.32f
                val swirlH = swirlW
                val sx = heelBounds.left + heelBounds.width() * 0.48f - swirlW * 0.5f
                val sy = heelBounds.top + heelBounds.height() * 0.52f - swirlH * 0.5f
                canvas.drawBitmap(bmp, null, RectF(sx, sy, sx + swirlW, sy + swirlH), drawPaint)
                drawPaint.alpha = 255
            }
        }

        // 6. Draw Particle System
        particleSystem.draw(canvas)

        // 7. Draw Hint Guide if active
        if (isHintActive && !isTouching) {
            drawHintGuide(canvas)
        }

        // 8. Draw Active Draggable Tool
        drawActiveTool(canvas)
    }

    private fun drawHintGuide(canvas: Canvas) {
        val hx = heelBounds.left + heelBounds.width() * 0.42f
        val hy = heelBounds.top + heelBounds.height() * 0.58f
        val pulse = sin(hintAnimPhase) * 14f

        canvas.drawCircle(hx, hy + pulse, 34f, hintPaint)
        canvas.drawLine(hx, hy + pulse - 24f, hx, hy + pulse + 24f, hintPaint)
        canvas.drawLine(hx - 14f, hy + pulse + 10f, hx, hy + pulse + 24f, hintPaint)
        canvas.drawLine(hx + 14f, hy + pulse + 10f, hx, hy + pulse + 24f, hintPaint)
    }

    private fun drawActiveTool(canvas: Canvas) {
        if (!isTouching) return
        val tool = activeTool ?: return

        val bmp = when (tool) {
            HeelToolType.FOOT_SCRAPER -> toolScraperBmp
            HeelToolType.PUMICE_STONE -> toolPumiceBmp
            HeelToolType.FOOT_MASK -> toolMaskBmp
            HeelToolType.LOTION -> toolLotionBmp
        } ?: return

        val toolSize = heelBounds.width() * 0.38f
        val scale = toolSize / bmp.width.toFloat()

        // Finger anchor offsets so tool head remains visible
        val (anchorX, anchorY) = when (tool) {
            HeelToolType.FOOT_SCRAPER -> 0.78f to 0.82f // Finger holds teal handle
            HeelToolType.PUMICE_STONE -> 0.50f to 0.50f // Center grip
            HeelToolType.FOOT_MASK -> 0.50f to 0.50f    // Center drag
            HeelToolType.LOTION -> 0.75f to 0.28f       // Tube body grip
        }

        val drawX = fingerX - (bmp.width * scale * anchorX)
        val drawY = fingerY - (bmp.height * scale * anchorY)

        drawPaint.alpha = 255
        canvas.drawBitmap(
            bmp,
            null,
            RectF(drawX, drawY, drawX + bmp.width * scale, drawY + bmp.height * scale),
            drawPaint
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTouching = true
                fingerX = x
                fingerY = y
                val (wx, wy) = computeWorkingPoint(x, y)
                prevWorkX = wx
                prevWorkY = wy
                hasWorkPoint = true
                handleToolDrag(wx, wy, isDown = true)
            }
            MotionEvent.ACTION_MOVE -> {
                fingerX = x
                fingerY = y
                val (wx, wy) = computeWorkingPoint(x, y)
                if (hasWorkPoint) {
                    handleSegmentDrag(prevWorkX, prevWorkY, wx, wy)
                }
                prevWorkX = wx
                prevWorkY = wy
                hasWorkPoint = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTouching = false
                hasWorkPoint = false
                audioManager.stopActiveToolSound()
            }
        }
        return true
    }

    private fun computeWorkingPoint(fx: Float, fy: Float): Pair<Float, Float> {
        val tool = activeTool ?: return fx to fy
        val toolSize = heelBounds.width() * 0.38f

        val (anchorX, anchorY) = when (tool) {
            HeelToolType.FOOT_SCRAPER -> 0.78f to 0.82f
            HeelToolType.PUMICE_STONE -> 0.50f to 0.50f
            HeelToolType.FOOT_MASK -> 0.50f to 0.50f
            HeelToolType.LOTION -> 0.75f to 0.28f
        }

        val (workX, workY) = when (tool) {
            HeelToolType.FOOT_SCRAPER -> 0.22f to 0.22f // Metal blade contact
            HeelToolType.PUMICE_STONE -> 0.48f to 0.48f // Pumice stone face
            HeelToolType.FOOT_MASK -> 0.50f to 0.50f
            HeelToolType.LOTION -> 0.22f to 0.82f       // Nozzle dispensing tip
        }

        val wx = fx + (workX - anchorX) * toolSize
        val wy = fy + (workY - anchorY) * toolSize
        return wx to wy
    }

    private fun handleToolDrag(wx: Float, wy: Float, isDown: Boolean) {
        handleSegmentDrag(wx, wy, wx, wy)
    }

    private fun handleSegmentDrag(x0: Float, y0: Float, x1: Float, y1: Float) {
        val tool = activeTool ?: return

        when (currentStep) {
            HeelGameStep.SCRAPE_DRY_SKIN -> {
                if (tool == HeelToolType.FOOT_SCRAPER) {
                    scrapeDrySkin(x0, y0, x1, y1)
                }
            }
            HeelGameStep.BUFF_ROUGH_PATCHES -> {
                if (tool == HeelToolType.PUMICE_STONE) {
                    buffRoughPatches(x0, y0, x1, y1)
                }
            }
            HeelGameStep.APPLY_FOOT_MASK -> {
                if (tool == HeelToolType.FOOT_MASK) {
                    applyFootMask(x0, y0, x1, y1)
                }
            }
            HeelGameStep.MOISTURIZE_HEEL -> {
                if (tool == HeelToolType.LOTION) {
                    moisturizeHeel(x0, y0, x1, y1)
                }
            }
            HeelGameStep.COMPLETED -> {}
        }
    }

    // Step 1: Foot Scraper
    private fun scrapeDrySkin(x0: Float, y0: Float, x1: Float, y1: Float) {
        val bmp = crackedOverlayBmp ?: return
        val cvs = crackedOverlayCanvas ?: return

        val bx0 = (x0 - heelBounds.left) / heelBounds.width() * bmp.width
        val by0 = (y0 - heelBounds.top) / heelBounds.height() * bmp.height
        val bx1 = (x1 - heelBounds.left) / heelBounds.width() * bmp.width
        val by1 = (y1 - heelBounds.top) / heelBounds.height() * bmp.height

        erasePaint.strokeWidth = bmp.width * 0.082f
        if (hypot(bx1 - bx0, by1 - by0) < 2f) {
            cvs.drawCircle(bx1, by1, erasePaint.strokeWidth * 0.5f, eraseCirclePaint)
        } else {
            cvs.drawLine(bx0, by0, bx1, by1, erasePaint)
        }

        audioManager.startToolSound(HeelToolType.FOOT_SCRAPER)
        val now = SystemClock.uptimeMillis()
        if (now - lastScrapeHapticTime > 90) {
            audioManager.triggerScrapeHaptic()
            lastScrapeHapticTime = now
        }
        particleSystem.spawnScraperParticles(x1, y1, 2)

        // Evaluate cleared progress
        val radius = erasePaint.strokeWidth * 0.65f
        for ((idx, pt) in crackedSamplePoints.withIndex()) {
            if (!cleanedCrackedIndices.contains(idx)) {
                if (hypot(bx1 - pt.x, by1 - pt.y) <= radius) {
                    cleanedCrackedIndices.add(idx)
                }
            }
        }

        val total = crackedSamplePoints.size.toFloat().coerceAtLeast(1f)
        val progress = (cleanedCrackedIndices.size / total).coerceIn(0f, 1f)
        onStepProgressChanged?.invoke(HeelGameStep.SCRAPE_DRY_SKIN, progress)

        if (progress >= 0.85f && currentStep == HeelGameStep.SCRAPE_DRY_SKIN) {
            advanceStep(HeelGameStep.BUFF_ROUGH_PATCHES)
        }
    }

    // Step 2: Pumice Stone
    private fun buffRoughPatches(x0: Float, y0: Float, x1: Float, y1: Float) {
        val bmp = roughOverlayBmp ?: return
        val cvs = roughOverlayCanvas ?: return

        val bx0 = (x0 - heelBounds.left) / heelBounds.width() * bmp.width
        val by0 = (y0 - heelBounds.top) / heelBounds.height() * bmp.height
        val bx1 = (x1 - heelBounds.left) / heelBounds.width() * bmp.width
        val by1 = (y1 - heelBounds.top) / heelBounds.height() * bmp.height

        softErasePaint.strokeWidth = bmp.width * 0.11f
        cvs.drawLine(bx0, by0, bx1, by1, softErasePaint)

        audioManager.startToolSound(HeelToolType.PUMICE_STONE)
        val now = SystemClock.uptimeMillis()
        if (now - lastScrapeHapticTime > 75) {
            audioManager.triggerPumiceHaptic()
            lastScrapeHapticTime = now
        }
        particleSystem.spawnPumiceParticles(x1, y1, 2)

        val radius = softErasePaint.strokeWidth * 0.70f
        for ((idx, pt) in roughSamplePoints.withIndex()) {
            if (!cleanedRoughIndices.contains(idx)) {
                if (hypot(bx1 - pt.x, by1 - pt.y) <= radius) {
                    cleanedRoughIndices.add(idx)
                }
            }
        }

        val total = roughSamplePoints.size.toFloat().coerceAtLeast(1f)
        val progress = (cleanedRoughIndices.size / total).coerceIn(0f, 1f)
        onStepProgressChanged?.invoke(HeelGameStep.BUFF_ROUGH_PATCHES, progress)

        if (progress >= 0.85f && currentStep == HeelGameStep.BUFF_ROUGH_PATCHES) {
            advanceStep(HeelGameStep.APPLY_FOOT_MASK)
        }
    }

    // Step 3: Foot Mask Swiping/Painting
    private fun applyFootMask(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (!isMaskSnapped) {
            isMaskSnapped = true
            maskAlpha = 1f
            audioManager.playMaskWrapSound()
        }
        maskHydrationProgress = (maskHydrationProgress + 0.02f).coerceIn(0f, 1f)
        audioManager.startToolSound(HeelToolType.FOOT_MASK)
        particleSystem.spawnMaskBubbles(x1, y1, 3)

        onStepProgressChanged?.invoke(HeelGameStep.APPLY_FOOT_MASK, maskHydrationProgress)

        if (maskHydrationProgress >= 0.90f && currentStep == HeelGameStep.APPLY_FOOT_MASK) {
            audioManager.stopActiveToolSound()
            audioManager.playMaskWrapSound()
            advanceStep(HeelGameStep.MOISTURIZE_HEEL)
        }
    }

    // Step 4: Lotion Massage
    private fun moisturizeHeel(x0: Float, y0: Float, x1: Float, y1: Float) {
        lotionRubCount++
        audioManager.startToolSound(HeelToolType.LOTION)
        particleSystem.spawnLotionSparkles(x1, y1, 3)

        lotionCoveragePercent = (lotionRubCount / 50f).coerceIn(0f, 1f)
        onStepProgressChanged?.invoke(HeelGameStep.MOISTURIZE_HEEL, lotionCoveragePercent)

        if (lotionCoveragePercent >= 1.0f && currentStep == HeelGameStep.MOISTURIZE_HEEL) {
            advanceStep(HeelGameStep.COMPLETED)
        }
    }

    private fun advanceStep(next: HeelGameStep) {
        val finished = currentStep
        currentStep = next
        activeTool = null
        audioManager.stopActiveToolSound()
        audioManager.playStepComplete()

        val cx = heelBounds.centerX()
        val cy = heelBounds.centerY()
        particleSystem.spawnCompletionBurst(cx, cy)

        onStepCompletedListener?.invoke(finished)

        if (next == HeelGameStep.COMPLETED) {
            onLevelCompletedListener?.invoke()
        }
    }

    fun showHint() {
        isHintActive = true
    }

    fun resetLevel() {
        synchronized(threadLock) {
            currentStep = HeelGameStep.SCRAPE_DRY_SKIN
            activeTool = null
            isTouching = false
            hasWorkPoint = false
            isMaskSnapped = false
            maskAlpha = 1f
            maskHydrationProgress = 0f
            lotionRubCount = 0
            lotionCoveragePercent = 0f
            isHintActive = false
            cleanedCrackedIndices.clear()
            cleanedRoughIndices.clear()
            audioManager.stopActiveToolSound()
            particleSystem.clear()
            reloadOverlays()
        }
        onStepProgressChanged?.invoke(HeelGameStep.SCRAPE_DRY_SKIN, 0f)
    }

    fun release() {
        stopRenderThread()
        audioManager.release()
        particleSystem.clear()

        cleanBaseBmp?.recycle()
        cleanBaseBmp = null
        crackedOverlayBmp?.recycle()
        crackedOverlayBmp = null
        roughOverlayBmp?.recycle()
        roughOverlayBmp = null
        maskWrapBmp?.recycle()
        maskWrapBmp = null
        lotionSwirlBmp?.recycle()
        lotionSwirlBmp = null
        toolScraperBmp?.recycle()
        toolScraperBmp = null
        toolPumiceBmp?.recycle()
        toolPumiceBmp = null
        toolMaskBmp?.recycle()
        toolMaskBmp = null
        toolLotionBmp?.recycle()
        toolLotionBmp = null
    }
}
