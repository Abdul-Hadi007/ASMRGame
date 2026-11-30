package com.example.asmrgame

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.random.Random

/**
 * High-performance 2D particle simulation system for Level 4 (Heel Repair).
 * Supports physics-driven skin flakes, pumice dust, serum bubbles, and sparkle shimmers.
 */
class HeelParticleSystem(context: Context) {

    data class Particle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var rotation: Float,
        var rotationSpeed: Float,
        var size: Float,
        var alpha: Float = 1f,
        var life: Float = 1f,
        val decay: Float,
        val gravity: Float,
        val bitmap: Bitmap?
    ) {
        fun update(): Boolean {
            x += vx
            y += vy
            vy += gravity
            rotation += rotationSpeed
            life -= decay
            alpha = life.coerceIn(0f, 1f)
            return life > 0f
        }
    }

    private val particles = ArrayList<Particle>(120)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val transformMatrix = Matrix()

    // Step 1: Foot Scraper particles
    private val flake1Bmp = loadBitmap(context, R.drawable.skin_flake_01)
    private val flake2Bmp = loadBitmap(context, R.drawable.skin_flake_02)
    private val curlBmp = loadBitmap(context, R.drawable.skin_peel_curl)
    private val crumbsBmp = loadBitmap(context, R.drawable.scrape_crumbs)
    private val scraperBmps = listOfNotNull(flake1Bmp, flake2Bmp, curlBmp, crumbsBmp)

    // Step 2: Pumice Stone particles
    private val dustBmp = loadBitmap(context, R.drawable.pumice_dust_01)
    private val grainsBmp = loadBitmap(context, R.drawable.exfoliation_grains)
    private val mistBmp = loadBitmap(context, R.drawable.buff_mist_cloud)
    private val pumiceBmps = listOfNotNull(dustBmp, grainsBmp, mistBmp)

    // Step 3: Foot Mask particles
    private val drop1Bmp = loadBitmap(context, R.drawable.water_droplet_01)
    private val drop2Bmp = loadBitmap(context, R.drawable.water_droplet_02)
    private val bubbleBmp = loadBitmap(context, R.drawable.hydrating_bubble)
    private val serumBmp = loadBitmap(context, R.drawable.serum_glow)
    private val maskBmps = listOfNotNull(drop1Bmp, drop2Bmp, bubbleBmp, serumBmp)

    // Step 4: Lotion particles
    private val sparkleBmp = loadBitmap(context, R.drawable.sparkle_star)
    private val shimmerBmp = loadBitmap(context, R.drawable.silky_shimmer)
    private val lotionBmps = listOfNotNull(sparkleBmp, shimmerBmp)

    private fun loadBitmap(context: Context, resId: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            BitmapFactory.decodeResource(context.resources, resId, opts)
        } catch (_: Throwable) {
            null
        }
    }

    fun spawnScraperParticles(x: Float, y: Float, count: Int = 3) {
        if (scraperBmps.isEmpty()) return
        for (i in 0 until count) {
            if (particles.size >= 90) particles.removeAt(0)
            val bmp = scraperBmps.random()
            particles.add(
                Particle(
                    x = x + Random.nextFloat() * 24f - 12f,
                    y = y + Random.nextFloat() * 18f - 9f,
                    vx = (Random.nextFloat() - 0.5f) * 3.5f,
                    vy = Random.nextFloat() * 2.2f + 1.2f,
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = (Random.nextFloat() - 0.5f) * 8f,
                    size = Random.nextFloat() * 28f + 24f,
                    decay = Random.nextFloat() * 0.024f + 0.016f,
                    gravity = 0.38f,
                    bitmap = bmp
                )
            )
        }
    }

    fun spawnPumiceParticles(x: Float, y: Float, count: Int = 3) {
        if (pumiceBmps.isEmpty()) return
        for (i in 0 until count) {
            if (particles.size >= 90) particles.removeAt(0)
            val bmp = pumiceBmps.random()
            particles.add(
                Particle(
                    x = x + Random.nextFloat() * 28f - 14f,
                    y = y + Random.nextFloat() * 28f - 14f,
                    vx = (Random.nextFloat() - 0.5f) * 4.2f,
                    vy = (Random.nextFloat() - 0.5f) * 3.8f,
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = (Random.nextFloat() - 0.5f) * 5f,
                    size = Random.nextFloat() * 34f + 26f,
                    decay = Random.nextFloat() * 0.028f + 0.020f,
                    gravity = 0.06f,
                    bitmap = bmp
                )
            )
        }
    }

    fun spawnMaskBubbles(x: Float, y: Float, count: Int = 2) {
        if (maskBmps.isEmpty()) return
        for (i in 0 until count) {
            if (particles.size >= 90) particles.removeAt(0)
            val bmp = maskBmps.random()
            particles.add(
                Particle(
                    x = x + Random.nextFloat() * 60f - 30f,
                    y = y + Random.nextFloat() * 40f - 20f,
                    vx = (Random.nextFloat() - 0.5f) * 1.8f,
                    vy = -Random.nextFloat() * 2.6f - 0.8f,
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = (Random.nextFloat() - 0.5f) * 3f,
                    size = Random.nextFloat() * 36f + 24f,
                    decay = Random.nextFloat() * 0.022f + 0.014f,
                    gravity = -0.04f,
                    bitmap = bmp
                )
            )
        }
    }

    fun spawnLotionSparkles(x: Float, y: Float, count: Int = 3) {
        if (lotionBmps.isEmpty()) return
        for (i in 0 until count) {
            if (particles.size >= 90) particles.removeAt(0)
            val bmp = lotionBmps.random()
            particles.add(
                Particle(
                    x = x + Random.nextFloat() * 36f - 18f,
                    y = y + Random.nextFloat() * 36f - 18f,
                    vx = (Random.nextFloat() - 0.5f) * 2.4f,
                    vy = (Random.nextFloat() - 0.5f) * 2.4f - 0.5f,
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = (Random.nextFloat() - 0.5f) * 7f,
                    size = Random.nextFloat() * 32f + 26f,
                    decay = Random.nextFloat() * 0.030f + 0.018f,
                    gravity = -0.02f,
                    bitmap = bmp
                )
            )
        }
    }

    fun spawnCompletionBurst(cx: Float, cy: Float) {
        val allBmps = listOfNotNull(sparkleBmp, shimmerBmp, serumBmp, flake2Bmp)
        if (allBmps.isEmpty()) return
        for (i in 0 until 28) {
            val angle = Random.nextFloat() * (Math.PI.toFloat() * 2f)
            val speed = Random.nextFloat() * 8f + 3f
            particles.add(
                Particle(
                    x = cx + (Random.nextFloat() - 0.5f) * 40f,
                    y = cy + (Random.nextFloat() - 0.5f) * 40f,
                    vx = kotlin.math.cos(angle) * speed,
                    vy = kotlin.math.sin(angle) * speed,
                    rotation = Random.nextFloat() * 360f,
                    rotationSpeed = (Random.nextFloat() - 0.5f) * 12f,
                    size = Random.nextFloat() * 38f + 28f,
                    decay = Random.nextFloat() * 0.020f + 0.012f,
                    gravity = 0.18f,
                    bitmap = allBmps.random()
                )
            )
        }
    }

    fun update() {
        val iter = particles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            if (!p.update()) {
                iter.remove()
            }
        }
    }

    fun draw(canvas: Canvas) {
        for (p in particles) {
            val bmp = p.bitmap ?: continue
            paint.alpha = (p.alpha * 255f).toInt().coerceIn(0, 255)
            transformMatrix.reset()
            val scale = p.size / bmp.width.toFloat()
            transformMatrix.postScale(scale, scale)
            transformMatrix.postRotate(p.rotation, (bmp.width * scale) * 0.5f, (bmp.height * scale) * 0.5f)
            transformMatrix.postTranslate(p.x - (bmp.width * scale) * 0.5f, p.y - (bmp.height * scale) * 0.5f)
            canvas.drawBitmap(bmp, transformMatrix, paint)
        }
    }

    fun clear() {
        particles.clear()
    }
}
