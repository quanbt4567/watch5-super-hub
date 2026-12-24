package com.watch5.hub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.sin

/**
 * Interactive Watchface Wallpaper Canvas rendered inside the Watch Stage bezel.
 * Controlled directly by the 3 Media Controller buttons (<< / || / >>) from the physical
 * Redmi Watch or the app, and also supports direct tap-to-pet / laser interaction!
 */
class WatchfaceGameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onWatchfaceTap: (() -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgRect = RectF()
    private val tmpRect = RectF()
    private val stars = Array(22) { i ->
        floatArrayOf(
            ((i * 37 + 13) % 97) / 97f,
            ((i * 53 + 29) % 89) / 89f,
            1.2f + (i % 3) * 0.7f
        )
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (visibility == VISIBLE) {
                invalidate()
                postDelayed(this, 66L) // ~15fps smooth lightweight watchface animation
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE) startAnim()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        removeCallbacks(ticker)
        if (visibility == VISIBLE) startAnim()
    }

    private fun startAnim() {
        removeCallbacks(ticker)
        post(ticker)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            onWatchfaceTap?.invoke()
            performClick()
            invalidate()
            return true
        }
        return event.action == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.currentTimeMillis()
        val phase = (now % 4000L) / 4000f * (Math.PI.toFloat() * 2f)

        // Rounded cyber watchface sky background
        bgRect.set(0f, 0f, w, h)
        val topCol = if (WatchHubEngine.wfGameSubMode == "dodge") Color.rgb(7, 11, 26) else Color.rgb(9, 16, 28)
        val botCol = if (WatchHubEngine.wfGameSubMode == "dodge") Color.rgb(18, 12, 34) else Color.rgb(12, 24, 34)
        paint.shader = LinearGradient(0f, 0f, 0f, h, topCol, botCol, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(bgRect, 20f, 20f, paint)
        paint.shader = null

        // Subtle animated starfield
        for ((idx, st) in stars.withIndex()) {
            val sx = st[0] * w
            val sy = ((st[1] + (if (WatchHubEngine.wfDodgeRunning) (now % 2200L) / 2200f else 0f)) % 1f) * h
            val alpha = (95 + 75 * sin(phase + idx)).toInt().coerceIn(40, 200)
            paint.color = Color.argb(alpha, 180, 225, 255)
            canvas.drawCircle(sx, sy, st[2], paint)
        }

        if (WatchHubEngine.wfGameSubMode == "dodge") {
            drawDodgeArena(canvas, w, h, now)
        } else {
            drawPetWatchface(canvas, w, h, now, phase)
        }
    }

    private fun drawPetWatchface(canvas: Canvas, w: Float, h: Float, now: Long, phase: Float) {
        val stage = WatchHubEngine.getPetStage()
        val accent = when (stage) {
            0 -> Color.rgb(109, 228, 245)
            1 -> Color.rgb(186, 251, 102)
            2 -> Color.rgb(255, 140, 66)
            3 -> Color.rgb(184, 158, 255)
            else -> Color.rgb(251, 191, 36)
        }
        val animActive = (now - WatchHubEngine.wfPetActionAtMs) < 1600L
        val animType = if (animActive) WatchHubEngine.wfPetActionAnim else "idle"

        // Stage + LV pill at top
        paint.color = accent
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        paint.textSize = w * 0.064f
        canvas.drawText("LV${WatchHubEngine.wfPetLevel} ${WatchHubEngine.getPetStageName(stage).uppercase()}", w / 2f, h * 0.14f, paint)

        // Ground cyber horizon glow
        val cy = h * 0.50f + sin(phase).toFloat() * (if (animType == "play") 7f else 3f)
        val cx = w / 2f
        paint.color = Color.argb(42, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawCircle(cx, cy, w * 0.27f, paint)

        drawDragonSprite(
            canvas,
            cx,
            cy,
            w * 0.19f,
            stage,
            accent,
            animType == "sleep",
            if (animType == "play" || animType == "evolve") 1f else 0f
        )

        // Action particle overlay
        if (animActive) {
            paint.textSize = w * 0.075f
            paint.color = Color.WHITE
            val badge = when (animType) {
                "eat" -> "+DOI"
                "play" -> "FIRE!"
                "sleep" -> "Zzz"
                "pet" -> "<3"
                "evolve" -> "EVOLVE!"
                else -> ""
            }
            if (badge.isNotEmpty()) {
                val lift = ((now - WatchHubEngine.wfPetActionAtMs) / 1600f) * (h * 0.12f)
                canvas.drawText(badge, cx + w * 0.22f, cy - h * 0.14f - lift, paint)
            }
        }

        // Bottom compact 3-stat HUD
        val barTop = h * 0.80f
        val barH = h * 0.055f
        val pad = w * 0.06f
        val gap = w * 0.03f
        val segW = (w - pad * 2 - gap * 2) / 3f
        val stats = listOf(
            Triple("D", WatchHubEngine.wfPetHunger, Color.rgb(52, 211, 153)),
            Triple("V", WatchHubEngine.wfPetHappy, Color.rgb(109, 228, 245)),
            Triple("E", WatchHubEngine.wfPetEnergy, Color.rgb(255, 184, 77))
        )
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = w * 0.052f
        stats.forEachIndexed { idx, (k, v, col) ->
            val x0 = pad + idx * (segW + gap)
            paint.color = Color.rgb(189, 189, 198)
            canvas.drawText("$k:$v", x0, barTop - 4f, paint)
            paint.color = Color.rgb(34, 42, 58)
            tmpRect.set(x0, barTop, x0 + segW, barTop + barH)
            canvas.drawRoundRect(tmpRect, 6f, 6f, paint)
            paint.color = col
            tmpRect.set(x0, barTop, x0 + segW * (v.coerceIn(0, 100) / 100f), barTop + barH)
            canvas.drawRoundRect(tmpRect, 6f, 6f, paint)
        }

        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.rgb(133, 133, 142)
        paint.textSize = w * 0.048f
        canvas.drawText("<<An  ||Choi  >>Ngu", w / 2f, h * 0.96f, paint)
    }

    private fun drawDodgeArena(canvas: Canvas, w: Float, h: Float, now: Long) {
        val laneW = w / 3f

        // Lane dividers
        paint.color = Color.argb(65, 109, 228, 245)
        paint.strokeWidth = 2f
        canvas.drawLine(laneW, h * 0.14f, laneW, h * 0.88f, paint)
        canvas.drawLine(laneW * 2f, h * 0.14f, laneW * 2f, h * 0.88f, paint)

        // Score & Laser charges header
        paint.color = Color.rgb(186, 251, 102)
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        paint.textSize = w * 0.062f
        canvas.drawText("SCORE ${WatchHubEngine.wfDodgeScore}", w * 0.06f, h * 0.12f, paint)

        paint.color = Color.rgb(109, 228, 245)
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("ZAP:${WatchHubEngine.wfDodgeBlasts}", w * 0.94f, h * 0.12f, paint)

        val rowStart = h * 0.22f
        val rowStep = h * 0.19f

        // Laser beam flash
        val shipX = laneW * WatchHubEngine.wfDodgeLane + laneW / 2f
        val shipY = rowStart + rowStep * 3f
        if (now - WatchHubEngine.wfDodgeBlastAtMs < 350L) {
            paint.color = Color.argb(180, 109, 228, 245)
            tmpRect.set(shipX - 5f, h * 0.14f, shipX + 5f, shipY - 10f)
            canvas.drawRoundRect(tmpRect, 4f, 4f, paint)
        }

        // Falling meteors
        for (obs in WatchHubEngine.wfDodgeObstacles.toList()) {
            val ox = laneW * obs.lane.coerceIn(0, 2) + laneW / 2f
            val oy = rowStart + rowStep * obs.row.coerceIn(0, 3)
            paint.color = Color.rgb(255, 107, 122)
            canvas.drawCircle(ox, oy, w * 0.065f, paint)
            paint.color = Color.rgb(255, 200, 110)
            canvas.drawCircle(ox - 2f, oy - 2f, w * 0.032f, paint)
        }

        // Player CyberDragon ship
        val shipPath = Path().apply {
            moveTo(shipX, shipY - w * 0.085f)
            lineTo(shipX - w * 0.075f, shipY + w * 0.06f)
            lineTo(shipX, shipY + w * 0.025f)
            lineTo(shipX + w * 0.075f, shipY + w * 0.06f)
            close()
        }
        paint.color = if (WatchHubEngine.wfDodgeGameOver) Color.rgb(255, 107, 122) else Color.rgb(186, 251, 102)
        canvas.drawPath(shipPath, paint)

        // Overlay message when paused / game over
        if (!WatchHubEngine.wfDodgeRunning) {
            paint.color = Color.argb(175, 10, 12, 20)
            tmpRect.set(w * 0.08f, h * 0.36f, w * 0.92f, h * 0.64f)
            canvas.drawRoundRect(tmpRect, 14f, 14f, paint)
            paint.textAlign = Paint.Align.CENTER
            paint.color = if (WatchHubEngine.wfDodgeGameOver) Color.rgb(255, 107, 122) else Color.WHITE
            paint.textSize = w * 0.075f
            canvas.drawText(if (WatchHubEngine.wfDodgeGameOver) "GAME OVER" else "NE THIEN THACH", w / 2f, h * 0.49f, paint)
            paint.color = Color.rgb(186, 251, 102)
            paint.textSize = w * 0.055f
            canvas.drawText("Bam || de choi", w / 2f, h * 0.59f, paint)
        }

        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.rgb(133, 133, 142)
        paint.textSize = w * 0.048f
        canvas.drawText("<<Trai  ||Ban  >>Phai", w / 2f, h * 0.96f, paint)
    }

    companion object {
        /** Shared crisp vector CyberDragon drawer used by BOTH live WatchfaceGameView and .bin export! */
        fun drawDragonSprite(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            r: Float,
            stage: Int,
            accent: Int,
            sleeping: Boolean,
            fireBoost: Float
        ) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            if (stage == 0) {
                // Stage 0: Glowing Dragon Egg
                p.color = Color.rgb(30, 41, 59)
                canvas.drawOval(RectF(cx - r * 0.68f, cy - r * 0.85f, cx + r * 0.68f, cy + r * 0.85f), p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.08f
                p.color = accent
                canvas.drawOval(RectF(cx - r * 0.68f, cy - r * 0.85f, cx + r * 0.68f, cy + r * 0.85f), p)
                // Zigzag cyber crack
                val crack = Path().apply {
                    moveTo(cx - r * 0.4f, cy)
                    lineTo(cx - r * 0.12f, cy - r * 0.18f)
                    lineTo(cx + r * 0.12f, cy + r * 0.12f)
                    lineTo(cx + r * 0.4f, cy - r * 0.08f)
                }
                canvas.drawPath(crack, p)
                p.style = Paint.Style.FILL
                return
            }

            // Wings for Stage 2+
            if (stage >= 2) {
                val wingSpan = r * (0.95f + stage * 0.12f)
                p.color = Color.argb(185, Color.red(accent), Color.green(accent), Color.blue(accent))
                val leftWing = Path().apply {
                    moveTo(cx - r * 0.25f, cy)
                    lineTo(cx - wingSpan, cy - r * 0.55f)
                    lineTo(cx - wingSpan * 0.72f, cy + r * 0.25f)
                    close()
                }
                val rightWing = Path().apply {
                    moveTo(cx + r * 0.25f, cy)
                    lineTo(cx + wingSpan, cy - r * 0.55f)
                    lineTo(cx + wingSpan * 0.72f, cy + r * 0.25f)
                    close()
                }
                canvas.drawPath(leftWing, p)
                canvas.drawPath(rightWing, p)
            }

            // Crown horns for Stage 3+
            if (stage >= 3) {
                p.color = Color.rgb(251, 191, 36)
                val hL = Path().apply {
                    moveTo(cx - r * 0.35f, cy - r * 0.55f)
                    lineTo(cx - r * 0.55f, cy - r * 1.05f)
                    lineTo(cx - r * 0.12f, cy - r * 0.68f)
                    close()
                }
                val hR = Path().apply {
                    moveTo(cx + r * 0.35f, cy - r * 0.55f)
                    lineTo(cx + r * 0.55f, cy - r * 1.05f)
                    lineTo(cx + r * 0.12f, cy - r * 0.68f)
                    close()
                }
                canvas.drawPath(hL, p)
                canvas.drawPath(hR, p)
            }

            // Body + head
            p.color = accent
            canvas.drawCircle(cx, cy + r * 0.12f, r * 0.62f, p)
            p.color = Color.rgb(18, 26, 40)
            canvas.drawOval(RectF(cx - r * 0.36f, cy + r * 0.05f, cx + r * 0.36f, cy + r * 0.62f), p)

            // Eyes
            if (sleeping) {
                p.color = Color.rgb(10, 14, 22)
                p.strokeWidth = r * 0.09f
                p.style = Paint.Style.STROKE
                canvas.drawLine(cx - r * 0.34f, cy - r * 0.08f, cx - r * 0.14f, cy - r * 0.08f, p)
                canvas.drawLine(cx + r * 0.14f, cy - r * 0.08f, cx + r * 0.34f, cy - r * 0.08f, p)
                p.style = Paint.Style.FILL
            } else {
                p.color = Color.WHITE
                canvas.drawCircle(cx - r * 0.24f, cy - r * 0.1f, r * 0.15f, p)
                canvas.drawCircle(cx + r * 0.24f, cy - r * 0.1f, r * 0.15f, p)
                p.color = Color.rgb(10, 14, 24)
                canvas.drawCircle(cx - r * 0.22f, cy - r * 0.1f, r * 0.08f, p)
                canvas.drawCircle(cx + r * 0.26f, cy - r * 0.1f, r * 0.08f, p)
            }

            // Fire spark on play/evolve
            if (fireBoost > 0f) {
                p.color = Color.rgb(255, 160, 40)
                canvas.drawCircle(cx, cy - r * 0.72f, r * 0.22f, p)
                p.color = Color.rgb(255, 240, 140)
                canvas.drawCircle(cx, cy - r * 0.72f, r * 0.11f, p)
            }
        }
    }
}
