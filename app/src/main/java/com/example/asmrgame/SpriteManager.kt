package com.example.asmrgame

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs

/**
 * Loads the transparent PNG game assets from res/drawable-nodpi and registers
 * all foot states, damaged nails, separated mud overlay, and tools into a shared coordinate space.
 */
object SpriteManager {

    var isLoaded = false
        private set

    // Playfield & Foot sprites (all cropped to exact visible foot silhouette bounds)
    var treatmentMat: Bitmap? = null
        private set
    var cleanFoot: Bitmap? = null
        private set
    var dirtyFoot: Bitmap? = null
        private set
    var dirtOnlyFoot: Bitmap? = null
        private set
    var creamApplyFull: Bitmap? = null
        private set
    var creamFullFoot: Bitmap? = null
        private set
    var peelFrame1: Bitmap? = null
        private set
    var peelFrame2: Bitmap? = null
        private set
    var peelFrame3: Bitmap? = null
        private set
    var cleanHappyFoot: Bitmap? = null
        private set

    // 5 individual damaged nails extracted directly from foot_dirty at FootAnchors.NAILS
    val damagedNails = mutableListOf<Bitmap?>()

    // Tray tool icons (306x360)
    var toolTrayGrinder: Bitmap? = null
        private set
    var toolTrayWipes: Bitmap? = null
        private set
    var toolTrayTweezers: Bitmap? = null
        private set
    var toolTrayCream: Bitmap? = null
        private set

    // In-use draggable 3D tools (1024x1024)
    var toolUseGrinder: Bitmap? = null
        private set
    var toolUseWipes: Bitmap? = null
        private set
    var toolUseTweezers: Bitmap? = null
        private set
    var toolUseCreamOpen: Bitmap? = null
        private set
    var toolUseCreamApplying: Bitmap? = null
        private set

    // Effects & Reactions
    var fxCreamSparkle: Bitmap? = null
        private set
    var fxGoldenSparkle: Bitmap? = null
        private set
    var fxSoapBubble: Bitmap? = null
        private set
    var fxHappyReaction: Bitmap? = null
        private set
    var fxCreamFilmPeelOff: Bitmap? = null
        private set

    // Level 2 — Rough Edges close-up toe & nail sprites (all 808x1000 aligned 1:1)
    var l2ToeRoughNail: Bitmap? = null
        private set
    var l2ToeFiledNail: Bitmap? = null
        private set
    var l2ToePolishedNail: Bitmap? = null
        private set

    // Level 2 — 3D tools
    var l2ToolTweezers: Bitmap? = null
        private set
    var l2ToolNailBrush: Bitmap? = null
        private set
    var l2ToolNailFile: Bitmap? = null
        private set
    var l2ToolBuffer: Bitmap? = null
        private set

    // Level 2 — Flake sprites (Step 1)
    var l2FlakeCrescent: Bitmap? = null
        private set
    var l2FlakeShard: Bitmap? = null
        private set
    var l2FlakeSliver: Bitmap? = null
        private set

    // Level 2 — Nail edge dust sprites (Step 2)
    val l2DustSprites = mutableListOf<Bitmap?>()

    // Level 2 — Nail filing particle sprites (Step 3)
    val l2FilingParticles = mutableListOf<Bitmap?>()

    // Level 2 — Buffing polish effects (Step 4)
    var l2BuffGlint: Bitmap? = null
        private set
    var l2BuffShineStreak: Bitmap? = null
        private set
    var l2BuffSparkle: Bitmap? = null
        private set

    // Level 3 — Sole Rescue sprites
    var srSoleClean: Bitmap? = null
        private set
    var srDirtSmear: Bitmap? = null
        private set
    var srFoamBubbles: Bitmap? = null
        private set
    var srFlatHeadNail: Bitmap? = null
        private set
    var srGlassShard: Bitmap? = null
        private set
    var srGelDab: Bitmap? = null
        private set
    var srRaisedSpot: Bitmap? = null
        private set
    var srHeelScrapes: Bitmap? = null
        private set
    var srToolSponge: Bitmap? = null
        private set
    var srToolPliers: Bitmap? = null
        private set
    var srToolPimplePopper: Bitmap? = null
        private set
    var srToolSpotGel: Bitmap? = null
        private set
    var srToolBandage: Bitmap? = null
        private set
    var srPimpleReady: Bitmap? = null
        private set
    var srPimpleSqueeze: Bitmap? = null
        private set
    var srPimplePop: Bitmap? = null
        private set
    var srPimpleAfterPop: Bitmap? = null
        private set

    // Exact visible foot bounding boxes verified against the PNG assets
    private val FOOT_VISIBLE_516X915 = Rect(8, 8, 508, 907)
    private val CREAM_APPLY_VISIBLE_512X724 = Rect(57, 11, 452, 702)
    private val PEEL_FOOT_VISIBLE_1024 = Rect(274, 87, 749, 937)
    private val SR_SOLE_VISIBLE_790X1770 = Rect(10, 10, 780, 1760)

    fun load(context: Context) {
        if (isLoaded) return

        try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }

            fun decode(resId: Int): Bitmap? = try {
                BitmapFactory.decodeResource(context.resources, resId, opts)
            } catch (_: Exception) {
                null
            }

            treatmentMat = decode(R.drawable.play_treatment_mat)

            // Crop clean & dirty feet to exact visible foot bounds [8,8,508,907] (500x899)
            cleanFoot = decode(R.drawable.foot_clean)?.let { cropSafe(it, FOOT_VISIBLE_516X915) }
            dirtyFoot = decode(R.drawable.foot_dirty)?.let { cropSafe(it, FOOT_VISIBLE_516X915) }

            // Crop cream & all 3 peel frames + happy foot to exact [274,87,749,937] (475x850)
            // so the foot stays completely motionless across every cream & peel transition
            creamApplyFull = decode(R.drawable.cream_apply_07_full_coverage)?.let { cropSafe(it, CREAM_APPLY_VISIBLE_512X724) }
            creamFullFoot = decode(R.drawable.foot_cream_full)?.let { cropSafe(it, PEEL_FOOT_VISIBLE_1024) }
            peelFrame1 = decode(R.drawable.foot_peel_01)?.let { cropSafe(it, PEEL_FOOT_VISIBLE_1024) }
            peelFrame2 = decode(R.drawable.foot_peel_02)?.let { cropSafe(it, PEEL_FOOT_VISIBLE_1024) }
            peelFrame3 = decode(R.drawable.foot_peel_03)?.let { cropSafe(it, PEEL_FOOT_VISIBLE_1024) }
            cleanHappyFoot = decode(R.drawable.foot_clean_happy)?.let { cropSafe(it, PEEL_FOOT_VISIBLE_1024) }

            // Extract separated mud-only overlay (by diffing dirty vs clean) and 5 damaged nail overlays
            val clean = cleanFoot
            val dirty = dirtyFoot
            if (dirty != null) {
                extractDirtAndNailLayers(clean, dirty)
            }

            // Tray tools
            toolTrayGrinder = decode(R.drawable.tool_tray_nail_grinder)
            toolTrayWipes = decode(R.drawable.tool_tray_wet_wipe)
            toolTrayTweezers = decode(R.drawable.tool_tray_tweezers)
            toolTrayCream = decode(R.drawable.tool_tray_cream_tube)

            // In-use draggable tools
            toolUseGrinder = decode(R.drawable.tool_use_nail_grinder)
            toolUseWipes = decode(R.drawable.tool_use_wet_wipe)
            toolUseTweezers = decode(R.drawable.tool_use_tweezers)
            toolUseCreamOpen = decode(R.drawable.tool_use_cream_open)
            toolUseCreamApplying = decode(R.drawable.tool_use_cream_applying)

            // Effects
            fxCreamSparkle = decode(R.drawable.fx_cream_sparkle)
            fxGoldenSparkle = decode(R.drawable.fx_golden_sparkle)
            fxSoapBubble = decode(R.drawable.fx_soap_bubble)
            fxHappyReaction = decode(R.drawable.fx_happy_reaction)
            fxCreamFilmPeelOff = decode(R.drawable.fx_cream_film_peel_off)

            // Level 2 assets
            l2ToeRoughNail = decode(R.drawable.l2_toe_rough_nail)
            l2ToeFiledNail = decode(R.drawable.l2_toe_filed_nail)
            l2ToePolishedNail = decode(R.drawable.l2_toe_polished_nail)

            l2ToolTweezers = decode(R.drawable.l2_tool_tweezers)
            l2ToolNailBrush = decode(R.drawable.l2_tool_nail_brush)
            l2ToolNailFile = decode(R.drawable.l2_tool_nail_file)
            l2ToolBuffer = decode(R.drawable.l2_tool_buffer)

            l2FlakeCrescent = decode(R.drawable.l2_flake_crescent)
            l2FlakeShard = decode(R.drawable.l2_flake_shard)
            l2FlakeSliver = decode(R.drawable.l2_flake_sliver)

            l2DustSprites.clear()
            listOf(
                R.drawable.l2_dust_fleck,
                R.drawable.l2_dust_grain_01,
                R.drawable.l2_dust_grain_02,
                R.drawable.l2_dust_grain_03,
                R.drawable.l2_dust_grain_04,
                R.drawable.l2_dust_speck
            ).forEach { l2DustSprites.add(decode(it)) }

            l2FilingParticles.clear()
            listOf(
                R.drawable.l2_filing_grain_01,
                R.drawable.l2_filing_grain_02,
                R.drawable.l2_filing_grain_03,
                R.drawable.l2_nail_chip,
                R.drawable.l2_nail_shaving
            ).forEach { l2FilingParticles.add(decode(it)) }

            l2BuffGlint = decode(R.drawable.l2_buff_glint)
            l2BuffShineStreak = decode(R.drawable.l2_buff_shine_streak)
            l2BuffSparkle = decode(R.drawable.l2_buff_sparkle)

            // Level 3 — Sole Rescue assets
            srSoleClean = decode(R.drawable.sr_sole_clean)?.let { cropSafe(it, SR_SOLE_VISIBLE_790X1770) }
            srDirtSmear = decode(R.drawable.sr_dirt_smear)
            srFoamBubbles = decode(R.drawable.sr_foam_bubbles)
            srFlatHeadNail = decode(R.drawable.sr_flat_head_nail)
            srGlassShard = decode(R.drawable.sr_glass_shard)
            srGelDab = decode(R.drawable.sr_gel_dab)
            srRaisedSpot = decode(R.drawable.sr_raised_spot)
            srHeelScrapes = decode(R.drawable.sr_heel_scrapes)

            srToolSponge = decode(R.drawable.sr_tool_sponge)
            srToolPliers = decode(R.drawable.sr_tool_pliers)
            srToolPimplePopper = decode(R.drawable.sr_tool_pimple_popper)
            srToolSpotGel = decode(R.drawable.sr_tool_spot_gel)
            srToolBandage = decode(R.drawable.sr_tool_bandage)

            srPimpleReady = decode(R.drawable.sr_pimple_01_ready)
            srPimpleSqueeze = decode(R.drawable.sr_pimple_02_squeeze)
            srPimplePop = decode(R.drawable.sr_pimple_03_pop)
            srPimpleAfterPop = decode(R.drawable.sr_pimple_04_after_pop)

            isLoaded = true
        } catch (_: Exception) {
        }
    }

    private fun cropSafe(src: Bitmap, rect: Rect): Bitmap {
        val left = rect.left.coerceIn(0, src.width - 1)
        val top = rect.top.coerceIn(0, src.height - 1)
        val w = rect.width().coerceIn(1, src.width - left)
        val h = rect.height().coerceIn(1, src.height - top)
        return Bitmap.createBitmap(src, left, top, w, h)
    }

    /**
     * Separates the baked-in mud from foot_dirty into a transparent mud-only overlay (dirtOnlyFoot)
     * by diffing against foot_clean, and extracts the 5 damaged nail sprites independently.
     */
    private fun extractDirtAndNailLayers(clean: Bitmap?, dirty: Bitmap) {
        val w = dirty.width
        val h = dirty.height

        // 1. Separate mud/dirt pixels from clean skin so wiping reveals cleanFoot underneath
        val mudBmp = if (clean != null && clean.width == w && clean.height == h) {
            val cleanPx = IntArray(w * h)
            val dirtyPx = IntArray(w * h)
            val mudPx = IntArray(w * h)
            clean.getPixels(cleanPx, 0, w, 0, 0, w, h)
            dirty.getPixels(dirtyPx, 0, w, 0, 0, w, h)

            val fadeStartY = (h * 0.75f).toInt()
            val fadeEndY = (h * 0.80f).toInt()

            for (y in 0 until fadeEndY) {
                val yFactor = if (y <= fadeStartY) {
                    1f
                } else {
                    1f - (y - fadeStartY).toFloat() / (fadeEndY - fadeStartY).coerceAtLeast(1)
                }
                val rowOffset = y * w
                for (x in 0 until w) {
                    val i = rowOffset + x
                    val dp = dirtyPx[i]
                    val da = (dp ushr 24) and 0xFF
                    if (da < 160) continue

                    val cp = cleanPx[i]
                    val ca = (cp ushr 24) and 0xFF
                    if (ca < 160) continue

                    val dr = (dp ushr 16) and 0xFF
                    val dg = (dp ushr 8) and 0xFF
                    val db = dp and 0xFF

                    val cr = (cp ushr 16) and 0xFF
                    val cg = (cp ushr 8) and 0xFF
                    val cb = cp and 0xFF

                    val delta = abs(cr - dr) + abs(cg - dg) + abs(cb - db)
                    if (delta > 42) {
                        val rawAlpha = (((delta - 42) * 255) / 45).coerceIn(0, da)
                        val alpha = (rawAlpha * yFactor).toInt().coerceIn(0, da)
                        if (alpha > 0) {
                            mudPx[i] = (alpha shl 24) or (dp and 0x00FFFFFF)
                        }
                    }
                }
            }

            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(mudPx, 0, w, 0, 0, w, h)
            }
        } else {
            dirty.copy(Bitmap.Config.ARGB_8888, true)
        }

        // Punch soft feathered ovals out of the 5 nail regions so mud wiping never alters damaged nails
        val dirtCanvas = Canvas(mudBmp)
        val punchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }

        damagedNails.clear()

        for (anchor in FootAnchors.NAILS) {
            val l = anchor.normLeft * w
            val t = anchor.normTop * h
            val r = anchor.normRight * w
            val b = anchor.normBottom * h
            val cx = (l + r) * 0.5f
            val cy = (t + b) * 0.5f
            val rx = ((r - l) * 0.5f).coerceAtLeast(1f)
            val ry = ((b - t) * 0.5f).coerceAtLeast(1f)

            val grad = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            val m = Matrix()
            m.setScale(rx, ry)
            m.postTranslate(cx, cy)
            grad.setLocalMatrix(m)
            punchPaint.shader = grad
            dirtCanvas.drawOval(RectF(l, t, r, b), punchPaint)

            // 2. Extract the individual damaged nail sprite cropped strictly to [l, t, r, b]
            val ix = l.toInt().coerceIn(0, w - 1)
            val iy = t.toInt().coerceIn(0, h - 1)
            val iw = (r - l).toInt().coerceIn(1, w - ix)
            val ih = (b - t).toInt().coerceIn(1, h - iy)

            val nailCrop = Bitmap.createBitmap(dirty, ix, iy, iw, ih)
            val maskedNail = Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888)
            val nailCanvas = Canvas(maskedNail)

            val localMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val localGrad = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                floatArrayOf(0f, 0.74f, 1f),
                Shader.TileMode.CLAMP
            )
            val localM = Matrix()
            localM.setScale(iw * 0.5f, ih * 0.5f)
            localM.postTranslate(iw * 0.5f, ih * 0.5f)
            localGrad.setLocalMatrix(localM)
            localMaskPaint.shader = localGrad
            nailCanvas.drawOval(RectF(0f, 0f, iw.toFloat(), ih.toFloat()), localMaskPaint)

            val srcInPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            }
            nailCanvas.drawBitmap(nailCrop, 0f, 0f, srcInPaint)
            damagedNails.add(maskedNail)
        }

        dirtOnlyFoot = mudBmp
    }
}
