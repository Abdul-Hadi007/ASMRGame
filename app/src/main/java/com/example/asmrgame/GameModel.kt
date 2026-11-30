package com.example.asmrgame

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF

enum class GameScreen {
    HOME,
    LEVEL_SELECT,
    GAMEPLAY,
    SETTINGS
}

enum class GameLevel(
    val levelNumber: Int,
    val codeLabel: String,
    val title: String,
    val subtitle: String
) {
    LEVEL_1(
        levelNumber = 1,
        codeLabel = "LEVEL 01",
        title = "Muddy Toes",
        subtitle = "Wipe mud, pluck splinters, grind nails & peel mask"
    ),
    LEVEL_2(
        levelNumber = 2,
        codeLabel = "LEVEL 02",
        title = "Rough Edges",
        subtitle = "Clean, shape, and buff the nail."
    ),
    LEVEL_3(
        levelNumber = 3,
        codeLabel = "LEVEL 03",
        title = "Sole Rescue",
        subtitle = "Clean the sole, remove debris, and patch the scrape."
    ),
    LEVEL_4(
        levelNumber = 4,
        codeLabel = "LEVEL 04",
        title = "Heel Repair",
        subtitle = "Scrape, buff, and moisturize the heel."
    )
}

data class LevelProgressState(
    val level1Completed: Boolean = false,
    val level1Stars: Int = 0,
    val level2Completed: Boolean = false,
    val level2Stars: Int = 0,
    val level3Completed: Boolean = false,
    val level3Stars: Int = 0,
    val level4Completed: Boolean = false,
    val level4Stars: Int = 0
) {
    val isLevel2Unlocked: Boolean
        get() = level1Completed || level1Stars > 0
    val isLevel3Unlocked: Boolean
        get() = level2Completed || level2Stars > 0
    val isLevel4Unlocked: Boolean
        get() = level3Completed || level3Stars > 0
}

object LevelProgressStorage {
    const val PREFS_NAME = "fix_the_toes_progress"
    private const val KEY_LEVEL_1_COMPLETED = "level_1_completed"
    private const val KEY_LEVEL_1_STARS = "level_1_stars"
    private const val KEY_LEVEL_2_COMPLETED = "level_2_completed"
    private const val KEY_LEVEL_2_STARS = "level_2_stars"
    private const val KEY_LEVEL_3_COMPLETED = "level_3_completed"
    private const val KEY_LEVEL_3_STARS = "level_3_stars"
    private const val KEY_LEVEL_4_COMPLETED = "level_4_completed"
    private const val KEY_LEVEL_4_STARS = "level_4_stars"
    private const val KEY_HIGHEST_UNLOCKED = "highest_unlocked_level"

    fun load(context: Context): LevelProgressState {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val l1Stars = prefs.getInt(KEY_LEVEL_1_STARS, 0).coerceIn(0, 3)
        val highestUnlocked = prefs.getInt(KEY_HIGHEST_UNLOCKED, 1)
        val l2Stars = prefs.getInt(KEY_LEVEL_2_STARS, 0).coerceIn(0, 3)
        val l3Stars = prefs.getInt(KEY_LEVEL_3_STARS, 0).coerceIn(0, 3)
        val l4Stars = prefs.getInt(KEY_LEVEL_4_STARS, 0).coerceIn(0, 3)

        val l4Completed = prefs.getBoolean(KEY_LEVEL_4_COMPLETED, false) || l4Stars > 0 || highestUnlocked >= 5
        val l3Completed = prefs.getBoolean(KEY_LEVEL_3_COMPLETED, false) || l3Stars > 0 || highestUnlocked >= 4 || l4Completed
        val l2Completed = prefs.getBoolean(KEY_LEVEL_2_COMPLETED, false) || l2Stars > 0 || highestUnlocked >= 3 || l3Completed
        val l1Completed = prefs.getBoolean(KEY_LEVEL_1_COMPLETED, false) ||
            l1Stars > 0 ||
            highestUnlocked >= 2 ||
            l2Completed

        return LevelProgressState(
            level1Completed = l1Completed,
            level1Stars = if (l1Completed && l1Stars == 0) 3 else l1Stars,
            level2Completed = l2Completed,
            level2Stars = if (l2Completed && l2Stars == 0) 3 else l2Stars,
            level3Completed = l3Completed,
            level3Stars = if (l3Completed && l3Stars == 0) 3 else l3Stars,
            level4Completed = l4Completed,
            level4Stars = if (l4Completed && l4Stars == 0) 3 else l4Stars
        )
    }

    fun markLevelCompleted(context: Context, level: GameLevel, stars: Int = 3): LevelProgressState {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = load(context)
        val clampedStars = stars.coerceIn(1, 3)
        val editor = prefs.edit()
        when (level) {
            GameLevel.LEVEL_1 -> {
                editor.putBoolean(KEY_LEVEL_1_COMPLETED, true)
                editor.putInt(KEY_LEVEL_1_STARS, maxOf(current.level1Stars, clampedStars))
                editor.putInt(KEY_HIGHEST_UNLOCKED, maxOf(2, prefs.getInt(KEY_HIGHEST_UNLOCKED, 1)))
            }
            GameLevel.LEVEL_2 -> {
                editor.putBoolean(KEY_LEVEL_1_COMPLETED, true)
                editor.putBoolean(KEY_LEVEL_2_COMPLETED, true)
                editor.putInt(KEY_LEVEL_2_STARS, maxOf(current.level2Stars, clampedStars))
                editor.putInt(KEY_HIGHEST_UNLOCKED, maxOf(3, prefs.getInt(KEY_HIGHEST_UNLOCKED, 1)))
            }
            GameLevel.LEVEL_3 -> {
                editor.putBoolean(KEY_LEVEL_1_COMPLETED, true)
                editor.putBoolean(KEY_LEVEL_2_COMPLETED, true)
                editor.putBoolean(KEY_LEVEL_3_COMPLETED, true)
                editor.putInt(KEY_LEVEL_3_STARS, maxOf(current.level3Stars, clampedStars))
                editor.putInt(KEY_HIGHEST_UNLOCKED, maxOf(4, prefs.getInt(KEY_HIGHEST_UNLOCKED, 1)))
            }
            GameLevel.LEVEL_4 -> {
                editor.putBoolean(KEY_LEVEL_1_COMPLETED, true)
                editor.putBoolean(KEY_LEVEL_2_COMPLETED, true)
                editor.putBoolean(KEY_LEVEL_3_COMPLETED, true)
                editor.putBoolean(KEY_LEVEL_4_COMPLETED, true)
                editor.putInt(KEY_LEVEL_4_STARS, maxOf(current.level4Stars, clampedStars))
                editor.putInt(KEY_HIGHEST_UNLOCKED, maxOf(5, prefs.getInt(KEY_HIGHEST_UNLOCKED, 1)))
            }
        }
        editor.commit()
        return load(context)
    }

    fun clearAll(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }
}

enum class ToolType(val displayName: String) {
    NAIL_GRINDER("Nail Grinder"),
    WET_WIPE("Wet Wipe"),
    TWEEZERS("Tweezers"),
    CREAM_TUBE("Cream Tube")
}

enum class GameStep(
    val stepNumber: Int,
    val title: String,
    val subtitle: String,
    val recommendedTool: ToolType
) {
    CLEAN_DIRT(
        stepNumber = 1,
        title = "Wipe off the mud",
        subtitle = "Drag the wet wipe over each muddy spot.",
        recommendedTool = ToolType.WET_WIPE
    ),
    PLUCK_SPLINTERS(
        stepNumber = 2,
        title = "Pluck the splinters",
        subtitle = "Drag the tweezers to pinch and pull out each splinter.",
        recommendedTool = ToolType.TWEEZERS
    ),
    TRIM_NAILS(
        stepNumber = 3,
        title = "Buff damaged nails",
        subtitle = "Drag the nail grinder across every overgrown nail.",
        recommendedTool = ToolType.NAIL_GRINDER
    ),
    APPLY_CREAM(
        stepNumber = 4,
        title = "Apply & peel mask",
        subtitle = "Spread cream over the foot, let dry, then peel off!",
        recommendedTool = ToolType.CREAM_TUBE
    ),
    COMPLETED(
        stepNumber = 4,
        title = "Toes are restored!",
        subtitle = "All cleaned, manicured and glowing!",
        recommendedTool = ToolType.CREAM_TUBE
    )
}

/**
 * Shared normalized foot coordinate definitions verified against the 500x899 visible
 * bounds of foot_clean.png / foot_dirty.png (cropped from 516x915 at [8,8,508,907])
 * and aligned 1:1 with the 475x850 visible foot bounds of the cream/peel 1024x1024 frames
 * (cropped at [274,87,749,937]).
 */
object FootAnchors {

    data class NailAnchor(
        val index: Int,
        val name: String,
        val normLeft: Float,
        val normTop: Float,
        val normRight: Float,
        val normBottom: Float,
        val normCenterX: Float,
        val normCenterY: Float,
        val rotationDeg: Float
    )

    data class MudAnchor(
        val id: Int,
        val name: String,
        val normX: Float,
        val normY: Float,
        val radiusRatio: Float
    )

    data class SplinterAnchor(
        val id: Int,
        val normX: Float,
        val normY: Float,
        val angleDeg: Float,
        val lengthRatio: Float
    )

    // 5 Nails ordered Pinky (left) -> Big (right), toes pointing downward
    val NAILS = listOf(
        NailAnchor(0, "Pinky Toe", 0.0540f, 0.8142f, 0.1420f, 0.8732f, 0.0980f, 0.8437f, -8f),
        NailAnchor(1, "Ring Toe", 0.1760f, 0.8665f, 0.2720f, 0.9344f, 0.2240f, 0.9004f, -4f),
        NailAnchor(2, "Middle Toe", 0.3240f, 0.8977f, 0.4420f, 0.9722f, 0.3830f, 0.9349f, 0f),
        NailAnchor(3, "Index Toe", 0.5040f, 0.9199f, 0.6320f, 0.9956f, 0.5680f, 0.9577f, 3f),
        NailAnchor(4, "Big Toe", 0.6740f, 0.8865f, 0.9120f, 0.9900f, 0.7930f, 0.9383f, 6f)
    )

    // 6 Mud Spots verified against foot_dirty.png - foot_clean.png difference clusters
    val MUD_SPOTS = listOf(
        MudAnchor(1, "Heel Main", 0.4820f, 0.1891f, 0.140f),
        MudAnchor(2, "Midfoot Large", 0.4340f, 0.4461f, 0.180f),
        MudAnchor(3, "Outer Arch", 0.6900f, 0.4449f, 0.095f),
        MudAnchor(4, "Right Ball", 0.6900f, 0.6185f, 0.130f),
        MudAnchor(5, "Center Toe Base", 0.5020f, 0.6796f, 0.105f),
        MudAnchor(6, "Big Toe Mud", 0.7080f, 0.6941f, 0.105f)
    )

    // 3 Splinters positioned cleanly on skin in shared foot space
    val SPLINTERS = listOf(
        SplinterAnchor(1, 0.41f, 0.27f, 35f, 0.055f),
        SplinterAnchor(2, 0.58f, 0.51f, -40f, 0.052f),
        SplinterAnchor(3, 0.33f, 0.59f, 60f, 0.055f)
    )

    const val TWEEZER_HANDLE_NORM_X = 0.24f
    const val TWEEZER_HANDLE_NORM_Y = 0.20f
    const val TWEEZER_JAWS_NORM_X = 0.845f
    const val TWEEZER_JAWS_NORM_Y = 0.90f
    const val TWEEZER_DEFAULT_REST_ANGLE_DEG = -90f

    val TWEEZER_NATURAL_ANGLE_DEG: Float = Math.toDegrees(
        kotlin.math.atan2(
            (TWEEZER_JAWS_NORM_Y - TWEEZER_HANDLE_NORM_Y).toDouble(),
            (TWEEZER_JAWS_NORM_X - TWEEZER_HANDLE_NORM_X).toDouble()
        )
    ).toFloat()

    val TWEEZER_SHAFT_NORM_LENGTH: Float = kotlin.math.hypot(
        TWEEZER_JAWS_NORM_X - TWEEZER_HANDLE_NORM_X,
        TWEEZER_JAWS_NORM_Y - TWEEZER_HANDLE_NORM_Y
    )

    /**
     * Exact working contact center inside each 1024x1024 in-use tool bitmap (normalized 0..1).
     */
    fun getToolWorkingCenterNormalized(tool: ToolType): Pair<Float, Float> = when (tool) {
        ToolType.WET_WIPE -> 0.50f to 0.50f        // Center of visible unfolded wipe cleaning head
        ToolType.TWEEZERS -> TWEEZER_JAWS_NORM_X to TWEEZER_JAWS_NORM_Y // Visible pinching jaws
        ToolType.NAIL_GRINDER -> 0.75f to 0.90f    // Spinning grinder bit tip at bottom-right
        ToolType.CREAM_TUBE -> 0.40f to 0.85f      // Visible nozzle / dollop contact tip below tube body
    }

    /**
     * Finger grip anchor inside each 1024x1024 in-use tool bitmap (normalized 0..1).
     * For Wet Wipe, Tweezers, and Cream Tube, the finger holds the handle/body so the working head/nozzle stays visible.
     */
    fun getToolFingerAnchorNormalized(tool: ToolType): Pair<Float, Float> = when (tool) {
        ToolType.WET_WIPE -> 0.50f to 0.62f        // Finger holds lower half of cloth so head (0.50, 0.50) stays visible
        ToolType.TWEEZERS -> TWEEZER_HANDLE_NORM_X to TWEEZER_HANDLE_NORM_Y // Finger holds handle
        ToolType.NAIL_GRINDER -> 0.75f to 0.90f
        ToolType.CREAM_TUBE -> 0.49f to 0.42f      // Finger holds tube body so nozzle (0.40, 0.85) stays visible
    }

    /**
     * Backward-compatible alias returning the working contact center inside each tool bitmap.
     */
    fun getToolContactNormalized(tool: ToolType): Pair<Float, Float> =
        getToolWorkingCenterNormalized(tool)

    fun computeToolSize(matWidth: Float, tool: ToolType): Float {
        val baseScale = if (tool == ToolType.WET_WIPE) 0.25f else 0.34f
        return (matWidth * baseScale).coerceIn(160f, 340f)
    }

    /**
     * Maps a finger position (touchX, touchY) to the tool's visible working contact point.
     */
    fun computeWorkingPoint(
        tool: ToolType,
        fingerX: Float,
        fingerY: Float,
        matWidth: Float,
        tweezerAngleDeg: Float = TWEEZER_DEFAULT_REST_ANGLE_DEG
    ): Pair<Float, Float> {
        val toolSize = computeToolSize(matWidth, tool)
        return if (tool == ToolType.TWEEZERS) {
            val shaftLen = toolSize * TWEEZER_SHAFT_NORM_LENGTH
            val rad = Math.toRadians(tweezerAngleDeg.toDouble())
            val jawX = fingerX + (shaftLen * kotlin.math.cos(rad)).toFloat()
            val jawY = fingerY + (shaftLen * kotlin.math.sin(rad)).toFloat()
            jawX to jawY
        } else {
            val (anchorX, anchorY) = getToolFingerAnchorNormalized(tool)
            val (workX, workY) = getToolWorkingCenterNormalized(tool)
            val wx = fingerX + (workX - anchorX) * toolSize
            val wy = fingerY + (workY - anchorY) * toolSize
            wx to wy
        }
    }

    fun computeTweezerTargetAngleDeg(splinterAngleDeg: Float?): Float {
        return if (splinterAngleDeg == null) {
            TWEEZER_DEFAULT_REST_ANGLE_DEG
        } else {
            TWEEZER_DEFAULT_REST_ANGLE_DEG + splinterAngleDeg
        }
    }
}

data class MudSpot(
    val id: Int,
    val name: String,
    var x: Float,
    var y: Float,
    var radius: Float,
    var cleanProgress: Float = 0f // 0f = muddy, 1f = wiped clean
)

data class Splinter(
    val id: Int,
    var x: Float,
    var y: Float,
    var angleDeg: Float,
    var length: Float = 42f,
    var isRemoved: Boolean = false,
    var pullDistance: Float = 0f,
    var isPinching: Boolean = false
)

data class ToeNail(
    val index: Int,
    val name: String,
    var x: Float,
    var y: Float,
    var bounds: RectF,
    var radiusX: Float,
    var radiusY: Float,
    var rotationDeg: Float,
    var trimProgress: Float = 0f // 0f = full damaged/overgrown, 1f = fully buffed
)

enum class ParticleType {
    SPARK,
    DUST,
    SPARKLE,
    CREAM_DROP,
    CONFETTI,
    MOISTURE
}

data class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var size: Float,
    var color: Int,
    var alpha: Float = 1f,
    var type: ParticleType = ParticleType.SPARKLE,
    var rotation: Float = 0f,
    var rotationSpeed: Float = 0f,
    var life: Float = 1f,
    val decay: Float = 0.03f
) {
    fun update(): Boolean {
        x += vx
        y += vy
        rotation += rotationSpeed
        life -= decay
        alpha = life.coerceIn(0f, 1f)
        if (type == ParticleType.DUST || type == ParticleType.CONFETTI) {
            vy += 0.35f // Gravity
        } else if (type == ParticleType.SPARKLE) {
            vy -= 0.15f // Float upward
            size *= 0.98f
        }
        return life > 0f
    }
}

// =============================================================
// LEVEL 2 — ROUGH EDGES MODEL & SHARED TOE ANCHORS
// =============================================================

enum class NailToolType(val displayName: String) {
    TWEEZERS("Tweezers"),
    NAIL_BRUSH("Nail Brush"),
    NAIL_FILE("Nail File"),
    BUFFER("Buffer")
}

enum class NailGameStep(
    val stepNumber: Int,
    val title: String,
    val subtitle: String,
    val recommendedTool: NailToolType
) {
    REMOVE_FLAKES(
        stepNumber = 1,
        title = "Remove dry flakes",
        subtitle = "Lift the loose flakes with tweezers.",
        recommendedTool = NailToolType.TWEEZERS
    ),
    CLEAN_EDGES(
        stepNumber = 2,
        title = "Clean the nail edges",
        subtitle = "Brush around the nail edges.",
        recommendedTool = NailToolType.NAIL_BRUSH
    ),
    SHAPE_NAIL(
        stepNumber = 3,
        title = "Shape the nail",
        subtitle = "File the rough edge smooth.",
        recommendedTool = NailToolType.NAIL_FILE
    ),
    BUFF_NAIL(
        stepNumber = 4,
        title = "Buff the nail",
        subtitle = "Glide the buffer over the nail.",
        recommendedTool = NailToolType.BUFFER
    ),
    COMPLETED(
        stepNumber = 4,
        title = "Nail is perfected!",
        subtitle = "Clean, shaped, and glowing!",
        recommendedTool = NailToolType.BUFFER
    )
}

/**
 * Shared normalized coordinate system for Level 2 close-up toe artwork
 * (808x1000 l2_toe_rough_nail / l2_toe_filed_nail / l2_toe_polished_nail).
 */
object NailLevelAnchors {

    data class FlakeAnchor(
        val id: Int,
        val normX: Float,
        val normY: Float,
        val sizeRatio: Float,
        val rotationDeg: Float,
        val variant: Int // 0=crescent, 1=shard, 2=sliver
    )

    data class DustAnchor(
        val id: Int,
        val normX: Float,
        val normY: Float,
        val sizeRatio: Float,
        val rotationDeg: Float,
        val variant: Int // 0..5
    )

    // 5 dry cuticle flakes positioned along the upper & lateral cuticle arch
    val FLAKES = listOf(
        FlakeAnchor(1, 0.215f, 0.425f, 0.085f, -24f, 1),
        FlakeAnchor(2, 0.295f, 0.375f, 0.088f, 14f, 2),
        FlakeAnchor(3, 0.440f, 0.368f, 0.095f, -8f, 0),
        FlakeAnchor(4, 0.575f, 0.440f, 0.112f, 34f, 0),
        FlakeAnchor(5, 0.635f, 0.545f, 0.090f, 68f, 2)
    )

    // 12 dust spots distributed along the cuticle arch & lateral/lower nail edges
    val DUST_SPOTS = listOf(
        DustAnchor(1, 0.185f, 0.485f, 0.048f, -18f, 0),
        DustAnchor(2, 0.235f, 0.415f, 0.044f, 22f, 1),
        DustAnchor(3, 0.320f, 0.378f, 0.052f, 5f, 2),
        DustAnchor(4, 0.425f, 0.372f, 0.046f, -12f, 3),
        DustAnchor(5, 0.535f, 0.410f, 0.054f, 30f, 0),
        DustAnchor(6, 0.605f, 0.475f, 0.056f, 55f, 4),
        DustAnchor(7, 0.635f, 0.555f, 0.054f, 75f, 5),
        DustAnchor(8, 0.618f, 0.635f, 0.052f, 102f, 1),
        DustAnchor(9, 0.568f, 0.708f, 0.048f, 128f, 2),
        DustAnchor(10, 0.185f, 0.575f, 0.044f, -80f, 3),
        DustAnchor(11, 0.205f, 0.655f, 0.046f, -110f, 4),
        DustAnchor(12, 0.592f, 0.515f, 0.042f, 48f, 5)
    )

    // Rough free-edge polyline points along the bottom edge of the nail plate
    val ROUGH_EDGE_POINTS = listOf(
        0.185f to 0.695f,
        0.275f to 0.742f,
        0.375f to 0.766f,
        0.475f to 0.772f,
        0.560f to 0.752f
    )

    // Nail plate center & radii (tilted gently as in close-up toe) for Step 4 buff coverage
    const val NAIL_CENTER_X = 0.395f
    const val NAIL_CENTER_Y = 0.575f
    const val NAIL_RADIUS_X = 0.220f
    const val NAIL_RADIUS_Y = 0.185f

    // Tool anchor & working tip coordinates inside each 3D tool PNG
    // l2_tool_tweezers.png: handle at upper-right (0.78, 0.22), pointed tips at bottom-left (0.07, 0.93)
    const val TWEEZER_HANDLE_NORM_X = 0.78f
    const val TWEEZER_HANDLE_NORM_Y = 0.22f
    const val TWEEZER_TIPS_NORM_X = 0.07f
    const val TWEEZER_TIPS_NORM_Y = 0.93f

    val TWEEZER_NATURAL_ANGLE_DEG: Float = Math.toDegrees(
        kotlin.math.atan2(
            (TWEEZER_TIPS_NORM_Y - TWEEZER_HANDLE_NORM_Y).toDouble(),
            (TWEEZER_TIPS_NORM_X - TWEEZER_HANDLE_NORM_X).toDouble()
        )
    ).toFloat()

    val TWEEZER_SHAFT_NORM_LENGTH: Float = kotlin.math.hypot(
        TWEEZER_TIPS_NORM_X - TWEEZER_HANDLE_NORM_X,
        TWEEZER_TIPS_NORM_Y - TWEEZER_HANDLE_NORM_Y
    )

    fun getToolFingerAnchorNormalized(tool: NailToolType): Pair<Float, Float> = when (tool) {
        NailToolType.TWEEZERS -> TWEEZER_HANDLE_NORM_X to TWEEZER_HANDLE_NORM_Y
        NailToolType.NAIL_BRUSH -> 0.68f to 0.28f  // Blue top knob handle
        NailToolType.NAIL_FILE -> 0.28f to 0.72f   // Lower-left handle body
        NailToolType.BUFFER -> 0.58f to 0.58f      // Slightly lower-right grip so front edge stays visible
    }

    fun getToolWorkingCenterNormalized(tool: NailToolType): Pair<Float, Float> = when (tool) {
        NailToolType.TWEEZERS -> TWEEZER_TIPS_NORM_X to TWEEZER_TIPS_NORM_Y
        NailToolType.NAIL_BRUSH -> 0.26f to 0.78f  // White brush bristles head
        NailToolType.NAIL_FILE -> 0.78f to 0.22f   // Upper-right rounded filing tip
        NailToolType.BUFFER -> 0.48f to 0.48f      // Active foam buffing pad
    }

    fun computeToolSize(matWidth: Float, tool: NailToolType): Float {
        val scale = when (tool) {
            NailToolType.TWEEZERS -> 0.40f
            NailToolType.NAIL_BRUSH -> 0.34f
            NailToolType.NAIL_FILE -> 0.38f
            NailToolType.BUFFER -> 0.34f
        }
        return (matWidth * scale).coerceIn(170f, 380f)
    }

    fun computeWorkingPoint(
        tool: NailToolType,
        fingerX: Float,
        fingerY: Float,
        matWidth: Float,
        tweezerAngleDeg: Float = TWEEZER_NATURAL_ANGLE_DEG
    ): Pair<Float, Float> {
        val toolSize = computeToolSize(matWidth, tool)
        return if (tool == NailToolType.TWEEZERS) {
            val shaftLen = toolSize * TWEEZER_SHAFT_NORM_LENGTH
            val rad = Math.toRadians(tweezerAngleDeg.toDouble())
            val tipX = fingerX + (shaftLen * kotlin.math.cos(rad)).toFloat()
            val tipY = fingerY + (shaftLen * kotlin.math.sin(rad)).toFloat()
            tipX to tipY
        } else {
            val (ax, ay) = getToolFingerAnchorNormalized(tool)
            val (wx, wy) = getToolWorkingCenterNormalized(tool)
            (fingerX + (wx - ax) * toolSize) to (fingerY + (wy - ay) * toolSize)
        }
    }

    fun computeFingerForWorkingPoint(
        tool: NailToolType,
        workX: Float,
        workY: Float,
        matWidth: Float,
        tweezerAngleDeg: Float = TWEEZER_NATURAL_ANGLE_DEG
    ): Pair<Float, Float> {
        val toolSize = computeToolSize(matWidth, tool)
        return if (tool == NailToolType.TWEEZERS) {
            val shaftLen = toolSize * TWEEZER_SHAFT_NORM_LENGTH
            val rad = Math.toRadians(tweezerAngleDeg.toDouble())
            val fx = workX - (shaftLen * kotlin.math.cos(rad)).toFloat()
            val fy = workY - (shaftLen * kotlin.math.sin(rad)).toFloat()
            fx to fy
        } else {
            val (ax, ay) = getToolFingerAnchorNormalized(tool)
            val (wx, wy) = getToolWorkingCenterNormalized(tool)
            (workX - (wx - ax) * toolSize) to (workY - (wy - ay) * toolSize)
        }
    }
}

data class DryFlake(
    val id: Int,
    var x: Float,
    var y: Float,
    var size: Float,
    var rotationDeg: Float,
    val variant: Int,
    var isRemoved: Boolean = false,
    var isGripped: Boolean = false,
    var liftOffsetX: Float = 0f,
    var liftOffsetY: Float = 0f,
    var liftProgress: Float = 0f
)

data class NailDust(
    val id: Int,
    var x: Float,
    var y: Float,
    var size: Float,
    var rotationDeg: Float,
    val variant: Int,
    var isRemoved: Boolean = false
)

data class NailSpriteParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var size: Float,
    var rotation: Float = 0f,
    var rotationSpeed: Float = 0f,
    var life: Float = 1f,
    val decay: Float = 0.035f,
    val gravity: Float = 0.30f,
    val bitmap: Bitmap? = null,
    val fallbackColor: Int = -0x1f0b
) {
    fun update(): Boolean {
        x += vx
        y += vy
        vy += gravity
        rotation += rotationSpeed
        life -= decay
        return life > 0f
    }
}

// =============================================================
// LEVEL 3 — SOLE RESCUE MODEL & SHARED SOLE ANCHORS
// =============================================================

enum class SoleToolType(val displayName: String) {
    SPONGE("Sponge"),
    PLIERS("Pliers"),
    PIMPLE_POPPER("Pimple Popper"),
    SPOT_GEL("Spot Gel"),
    BANDAGE("Bandage")
}

enum class SoleGameStep(
    val stepNumber: Int,
    val title: String,
    val subtitle: String,
    val recommendedTool: SoleToolType
) {
    WASH_DIRT(
        stepNumber = 1,
        title = "Wash off the dirt",
        subtitle = "Drag the sponge over each patch.",
        recommendedTool = SoleToolType.SPONGE
    ),
    REMOVE_SHARP_OBJECTS(
        stepNumber = 2,
        title = "Remove sharp objects",
        subtitle = "Use pliers to pull out the nail and glass.",
        recommendedTool = SoleToolType.PLIERS
    ),
    TREAT_SPOTS(
        stepNumber = 3,
        title = "Treat the spots",
        subtitle = "Use the popper, then apply gel.",
        recommendedTool = SoleToolType.PIMPLE_POPPER
    ),
    COVER_SCRAPE(
        stepNumber = 4,
        title = "Cover the heel scrape",
        subtitle = "Drag the bandage onto the scrape.",
        recommendedTool = SoleToolType.BANDAGE
    ),
    COMPLETED(
        stepNumber = 4,
        title = "Sole is rescued!",
        subtitle = "Clean, smooth, and healed!",
        recommendedTool = SoleToolType.BANDAGE
    )
}

enum class SharpObjectKind {
    METAL_NAIL,
    GLASS_SHARD
}

enum class PimpleState {
    READY,      // Frame 1 (01_pimple_ready)
    SQUEEZING,  // Frame 2 (02_pimple_squeeze)
    POPPING,    // Frame 3 (03_pimple_pop)
    AFTER_POP,  // Frame 4 (04_after_pop)
    GELLED      // Frame 4 + gel_dab overlay
}

/**
 * Shared normalized coordinate system for Level 3 Sole Rescue (sr_sole_clean 790x1770)
 * derived directly from the four Sole Rescue screen mockups.
 */
object SoleLevelAnchors {

    data class DirtPatchAnchor(
        val id: Int,
        val normX: Float,
        val normY: Float,
        val widthRatio: Float,
        val heightRatio: Float,
        val rotationDeg: Float
    )

    data class SharpAnchor(
        val kind: SharpObjectKind,
        val normX: Float,
        val normY: Float,
        val widthRatio: Float,
        val heightRatio: Float,
        val pullAngleDeg: Float
    )

    data class PimpleAnchor(
        val id: Int,
        val normX: Float,
        val normY: Float,
        val sizeRatio: Float
    )

    // Dirt smears mapped to toes, upper ball, outer arch, and heel as in 01_Sole_Rescue_Sponge.png
    val DIRT_PATCHES = listOf(
        DirtPatchAnchor(1, 0.34f, 0.11f, 0.56f, 0.16f, -12f),
        DirtPatchAnchor(2, 0.72f, 0.13f, 0.36f, 0.12f, 18f),
        DirtPatchAnchor(3, 0.44f, 0.25f, 0.54f, 0.18f, -16f),
        DirtPatchAnchor(4, 0.76f, 0.32f, 0.30f, 0.18f, 22f),
        DirtPatchAnchor(5, 0.79f, 0.58f, 0.26f, 0.28f, 8f),
        DirtPatchAnchor(6, 0.34f, 0.87f, 0.54f, 0.24f, -20f)
    )

    // Two sharp debris objects embedded in the sole
    val SHARP_OBJECTS = listOf(
        SharpAnchor(
            kind = SharpObjectKind.METAL_NAIL,
            normX = 0.79f,
            normY = 0.295f,
            widthRatio = 0.26f,
            heightRatio = 0.21f,
            pullAngleDeg = -45f
        ),
        SharpAnchor(
            kind = SharpObjectKind.GLASS_SHARD,
            normX = 0.34f,
            normY = 0.680f,
            widthRatio = 0.24f,
            heightRatio = 0.115f,
            pullAngleDeg = -115f
        )
    )

    // 7 pimples matching the mockup positions & relative sizes
    val PIMPLES = listOf(
        PimpleAnchor(1, 0.215f, 0.422f, 0.23f),
        PimpleAnchor(2, 0.528f, 0.404f, 0.15f),
        PimpleAnchor(3, 0.688f, 0.435f, 0.22f),
        PimpleAnchor(4, 0.298f, 0.488f, 0.16f),
        PimpleAnchor(5, 0.502f, 0.522f, 0.24f),
        PimpleAnchor(6, 0.688f, 0.548f, 0.17f),
        PimpleAnchor(7, 0.236f, 0.575f, 0.19f)
    )

    // Heel scrape position & dimensions
    const val SCRAPE_NORM_X = 0.605f
    const val SCRAPE_NORM_Y = 0.865f
    const val SCRAPE_WIDTH_RATIO = 0.36f
    const val SCRAPE_HEIGHT_RATIO = 0.13f

    // Pliers rendered rotated -90 deg so jaws point left toward objects and teal handles extend right
    const val PLIERS_RENDER_ROTATION_DEG = -90f
    private const val PLIERS_HANDLE_RAW_X = 0.50f
    private const val PLIERS_HANDLE_RAW_Y = 0.73f
    private const val PLIERS_JAWS_RAW_X = 0.50f
    private const val PLIERS_JAWS_RAW_Y = 0.27f

    fun getToolFingerAnchorNormalized(tool: SoleToolType): Pair<Float, Float> = when (tool) {
        SoleToolType.SPONGE -> 0.56f to 0.62f        // Hold bottom-right edge of sponge so scrub face stays visible
        SoleToolType.PLIERS -> 0.73f to 0.50f        // After -90 deg rotation, teal handles sit on right (0.73, 0.50)
        SoleToolType.PIMPLE_POPPER -> 0.31f to 0.71f // Purple ribbed handle at bottom-left
        SoleToolType.SPOT_GEL -> 0.59f to 0.37f      // Pink tube body at top-right
        SoleToolType.BANDAGE -> 0.74f to 0.50f       // Hold right wing of bandage so center pad stays visible
    }

    fun getToolWorkingCenterNormalized(tool: SoleToolType): Pair<Float, Float> = when (tool) {
        SoleToolType.SPONGE -> 0.42f to 0.42f        // Upper-left sponge scrub surface
        SoleToolType.PLIERS -> 0.27f to 0.50f        // After -90 deg rotation, jaws point left (0.27, 0.50)
        SoleToolType.PIMPLE_POPPER -> 0.75f to 0.19f // Silver wire loop tip at top-right
        SoleToolType.SPOT_GEL -> 0.28f to 0.72f      // Green nozzle tip at bottom-left
        SoleToolType.BANDAGE -> 0.50f to 0.50f       // Center gauze pad of the large bandage
    }

    fun getPliersRawHandleNormalized(): Pair<Float, Float> =
        PLIERS_HANDLE_RAW_X to PLIERS_HANDLE_RAW_Y

    fun getPliersRawJawsNormalized(): Pair<Float, Float> =
        PLIERS_JAWS_RAW_X to PLIERS_JAWS_RAW_Y

    fun getToolAspectRatio(tool: SoleToolType): Float = when (tool) {
        SoleToolType.SPONGE -> 333f / 356f
        SoleToolType.PLIERS -> 431f / 405f
        SoleToolType.PIMPLE_POPPER -> 394f / 302f
        SoleToolType.SPOT_GEL -> 400f / 335f
        SoleToolType.BANDAGE -> 207f / 472f
    }

    fun computeToolSize(matWidth: Float, tool: SoleToolType): Float {
        val scale = when (tool) {
            SoleToolType.SPONGE -> 0.28f
            SoleToolType.PLIERS -> 0.36f
            SoleToolType.PIMPLE_POPPER -> 0.34f
            SoleToolType.SPOT_GEL -> 0.34f
            SoleToolType.BANDAGE -> 0.46f
        }
        return (matWidth * scale).coerceIn(170f, 440f)
    }

    fun computeWorkingPoint(
        tool: SoleToolType,
        fingerX: Float,
        fingerY: Float,
        matWidth: Float
    ): Pair<Float, Float> {
        val toolW = computeToolSize(matWidth, tool)
        val toolH = toolW * getToolAspectRatio(tool)
        return if (tool == SoleToolType.PLIERS) {
            // Raw pliers sprite points straight up: jaws at y=0.27, handles at y=0.73.
            // Rotated -90 deg around handles, jaws extend horizontally left by (0.73 - 0.27) * toolH.
            val shaftLen = (PLIERS_HANDLE_RAW_Y - PLIERS_JAWS_RAW_Y) * toolH
            (fingerX - shaftLen) to fingerY
        } else {
            val (ax, ay) = getToolFingerAnchorNormalized(tool)
            val (wx, wy) = getToolWorkingCenterNormalized(tool)
            (fingerX + (wx - ax) * toolW) to (fingerY + (wy - ay) * toolH)
        }
    }

    fun computeFingerForWorkingPoint(
        tool: SoleToolType,
        workX: Float,
        workY: Float,
        matWidth: Float
    ): Pair<Float, Float> {
        val toolW = computeToolSize(matWidth, tool)
        val toolH = toolW * getToolAspectRatio(tool)
        return if (tool == SoleToolType.PLIERS) {
            val shaftLen = (PLIERS_HANDLE_RAW_Y - PLIERS_JAWS_RAW_Y) * toolH
            (workX + shaftLen) to workY
        } else {
            val (ax, ay) = getToolFingerAnchorNormalized(tool)
            val (wx, wy) = getToolWorkingCenterNormalized(tool)
            (workX - (wx - ax) * toolW) to (workY - (wy - ay) * toolH)
        }
    }
}

data class SharpObject(
    val kind: SharpObjectKind,
    var x: Float,
    var y: Float,
    var width: Float,
    var height: Float,
    val pullAngleDeg: Float,
    var isRemoved: Boolean = false,
    var isGripped: Boolean = false,
    var pullOffsetX: Float = 0f,
    var pullOffsetY: Float = 0f
)

data class SolePimple(
    val id: Int,
    var x: Float,
    var y: Float,
    var size: Float,
    var state: PimpleState = PimpleState.READY,
    var squeezeElapsedMs: Long = 0L,
    var popElapsedMs: Long = 0L
)

data class FoamBubbleSprite(
    var x: Float,
    var y: Float,
    var size: Float,
    var rotation: Float,
    var life: Float = 1f,
    val decay: Float = 0.025f
) {
    fun update(): Boolean {
        life -= decay
        y -= 0.35f
        return life > 0f
    }
}

// =============================================================
// LEVEL 4 — HEEL REPAIR MODEL & DATA STRUCTURES
// =============================================================

enum class HeelToolType(val displayName: String) {
    FOOT_SCRAPER("Foot Scraper"),
    PUMICE_STONE("Pumice Stone"),
    FOOT_MASK("Foot Mask"),
    LOTION("Lotion")
}

enum class HeelGameStep(
    val stepNumber: Int,
    val title: String,
    val subtitle: String,
    val recommendedTool: HeelToolType
) {
    SCRAPE_DRY_SKIN(
        stepNumber = 1,
        title = "Scrape dry skin",
        subtitle = "Gently remove cracked skin from the heel.",
        recommendedTool = HeelToolType.FOOT_SCRAPER
    ),
    BUFF_ROUGH_PATCHES(
        stepNumber = 2,
        title = "Buff rough patches",
        subtitle = "Rub the pumice stone to smooth the heel.",
        recommendedTool = HeelToolType.PUMICE_STONE
    ),
    APPLY_FOOT_MASK(
        stepNumber = 3,
        title = "Apply foot mask",
        subtitle = "Wrap the heel with the hydrating mask.",
        recommendedTool = HeelToolType.FOOT_MASK
    ),
    MOISTURIZE_HEEL(
        stepNumber = 4,
        title = "Moisturize the heel",
        subtitle = "Massage lotion in for a silky finish.",
        recommendedTool = HeelToolType.LOTION
    ),
    COMPLETED(
        stepNumber = 4,
        title = "Heel is restored!",
        subtitle = "Smooth, hydrated, and silky soft!",
        recommendedTool = HeelToolType.LOTION
    )
}

