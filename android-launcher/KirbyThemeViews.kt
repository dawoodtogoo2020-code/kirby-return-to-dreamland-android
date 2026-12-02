// SPDX-License-Identifier: GPL-2.0-or-later
package org.dolphinemu.dolphinemu.activities

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.StateSet
import android.view.View
import org.dolphinemu.dolphinemu.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object KirbyColors {
    const val PINK = 0xFFFF5E9C.toInt()
    const val PINK_LIGHT = 0xFFFF8BC0.toInt()
    const val PINK_DARK = 0xFFD93878.toInt()
    const val GOLD = 0xFFFFD43B.toInt()
    const val GOLD_SOFT = 0xFFFFE57F.toInt()
    const val SKY = 0xFF4FB8FF.toInt()
    const val MINT = 0xFF34D399.toInt()
    const val SURFACE = 0xD4141B34.toInt()
    const val SURFACE_LIGHT = 0xE6212B50.toInt()
    const val SURFACE_DEEP = 0xEC0E1326.toInt()
    const val CHIP_BG = 0xB81E2749.toInt()
    const val STROKE_SUBTLE = 0x40FFFFFF.toInt()
    const val STROKE_PINK = 0xAAFF8BC0.toInt()
    const val TEXT_MAIN = 0xFFFFFFFF.toInt()
    const val TEXT_SUB = 0xFFD5DEF8.toInt()
    const val TEXT_MUTED = 0xFF99A9D4.toInt()
}

object KirbyDrawables {
    fun roundedCard(
        context: Context,
        fillColor: Int = KirbyColors.SURFACE,
        strokeColor: Int = KirbyColors.STROKE_SUBTLE,
        radiusDp: Float = 18f,
        strokeDp: Float = 1.2f
    ): GradientDrawable {
        val d = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * d
            setColor(fillColor)
            setStroke((strokeDp * d).toInt().coerceAtLeast(1), strokeColor)
        }
    }

    fun focusableCard(
        context: Context,
        normalFill: Int = KirbyColors.SURFACE,
        focusedFill: Int = KirbyColors.SURFACE_LIGHT,
        normalStroke: Int = KirbyColors.STROKE_SUBTLE,
        focusedStroke: Int = KirbyColors.GOLD,
        radiusDp: Float = 16f
    ): Drawable {
        val d = context.resources.displayMetrics.density
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * d
            setColor(normalFill)
            setStroke((1.2f * d).toInt().coerceAtLeast(1), normalStroke)
        }
        val focused = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * d
            setColor(focusedFill)
            setStroke((2.8f * d).toInt().coerceAtLeast(2), focusedStroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_selected), focused)
            addState(StateSet.WILD_CARD, normal)
        }
    }

    fun heroButton(context: Context, radiusDp: Float = 20f): Drawable {
        val d = context.resources.displayMetrics.density
        val normal = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(KirbyColors.PINK, KirbyColors.PINK_LIGHT)
        ).apply {
            cornerRadius = radiusDp * d
            setStroke((1.6f * d).toInt(), 0x88FFFFFF.toInt())
        }
        val focused = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(KirbyColors.PINK_DARK, KirbyColors.PINK, KirbyColors.PINK_LIGHT)
        ).apply {
            cornerRadius = radiusDp * d
            setStroke((3.2f * d).toInt(), KirbyColors.GOLD)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(StateSet.WILD_CARD, normal)
        }
    }

    fun pillChip(context: Context, selected: Boolean): Drawable {
        val d = context.resources.displayMetrics.density
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * d
            if (selected) {
                colors = intArrayOf(KirbyColors.PINK, KirbyColors.PINK_LIGHT)
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                setStroke((1.5f * d).toInt(), 0xAAFFFFFF.toInt())
            } else {
                setColor(KirbyColors.CHIP_BG)
                setStroke((1.2f * d).toInt(), KirbyColors.STROKE_SUBTLE)
            }
        }
        val focused = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * d
            if (selected) {
                colors = intArrayOf(KirbyColors.PINK_DARK, KirbyColors.PINK)
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
            } else {
                setColor(KirbyColors.SURFACE_LIGHT)
            }
            setStroke((2.8f * d).toInt(), KirbyColors.GOLD)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(StateSet.WILD_CARD, normal)
        }
    }

    fun badge(context: Context, color: Int, textColorStroke: Int = 0x55FFFFFF): Drawable {
        val d = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * d
            setColor(color)
            setStroke((1f * d).toInt().coerceAtLeast(1), textColorStroke)
        }
    }
}

/**
 * Dream Land animated sky backdrop with soft Kirby fanart blend,
 * gentle drifting clouds, and twinkling golden Warp Stars.
 */
class DreamLandBackdropView(context: Context) : View(context) {
    private val bitmap: Bitmap? = runCatching {
        BitmapFactory.decodeResource(resources, R.drawable.kirby_backdrop)
    }.getOrNull()
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 105 }
    private val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPath = Path()
    private val dstRect = RectF()
    private var phase = 0f
    private var animating = false

    private data class Star(val x: Float, val y: Float, val r: Float, val speed: Float, val offset: Float)
    private val stars = listOf(
        Star(0.08f, 0.14f, 9f, 1.3f, 0.0f),
        Star(0.22f, 0.08f, 6f, 1.7f, 1.1f),
        Star(0.41f, 0.16f, 7f, 1.1f, 2.4f),
        Star(0.67f, 0.11f, 10f, 1.5f, 0.7f),
        Star(0.86f, 0.19f, 8f, 1.4f, 3.2f),
        Star(0.93f, 0.42f, 6f, 1.9f, 1.9f),
        Star(0.12f, 0.62f, 7f, 1.2f, 4.1f),
        Star(0.79f, 0.78f, 9f, 1.6f, 2.8f),
        Star(0.32f, 0.86f, 6f, 1.4f, 0.5f)
    )

    private val ticker = object : Runnable {
        override fun run() {
            if (!animating) return
            phase += 0.035f
            invalidate()
            postDelayed(this, 33L)
        }
    }

    fun setAnimating(active: Boolean) {
        if (animating == active) return
        animating = active
        removeCallbacks(ticker)
        if (active) post(ticker)
    }

    override fun onDetachedFromWindow() {
        setAnimating(false)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        gradPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xE8131B3A.toInt(), 0xCC241942.toInt(), 0xD83A1845.toInt(), 0xEE111830.toInt()),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawColor(0xFF121830.toInt())

        // Draw blurred-feel Dream Land fanart center-cropped
        bitmap?.let { bmp ->
            val scale = maxOf(w / bmp.width, h / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            dstRect.set((w - dw) * 0.5f, (h - dh) * 0.5f, (w + dw) * 0.5f, (h + dh) * 0.5f)
            canvas.drawBitmap(bmp, null, dstRect, bmpPaint)
        }

        // Rich Dream Land gradient scrim for effortless OLED legibility
        canvas.drawRect(0f, 0f, w, h, gradPaint)

        // Soft drifting pastel clouds
        val d = resources.displayMetrics.density
        cloudPaint.color = 0x16FF99C8.toInt()
        val drift1 = ((phase * 14f) % (w + 260f * d)) - 130f * d
        canvas.drawOval(drift1, h * 0.70f, drift1 + 220f * d, h * 0.70f + 74f * d, cloudPaint)
        cloudPaint.color = 0x1480D4FF.toInt()
        val drift2 = w - ((phase * 10f) % (w + 260f * d)) + 80f * d
        canvas.drawOval(drift2, h * 0.14f, drift2 + 240f * d, h * 0.14f + 68f * d, cloudPaint)

        // Twinkling Warp Stars
        for (s in stars) {
            val twinkle = 0.45f + 0.55f * ((sin(phase * s.speed + s.offset) + 1f) * 0.5f)
            val cx = s.x * w
            val cy = s.y * h + sin(phase * 0.8f + s.offset) * 3f * d
            val radius = s.r * d * (0.85f + 0.25f * twinkle)
            starPaint.color = KirbyColors.GOLD
            starPaint.alpha = (70 + (165 * twinkle).toInt()).coerceIn(0, 255)
            drawStar(canvas, cx, cy, radius, starPaint)
        }
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, r: Float, paint: Paint) {
        starPath.reset()
        val inner = r * 0.45f
        for (i in 0 until 10) {
            val angle = -PI / 2.0 + i * PI / 5.0
            val rad = if (i % 2 == 0) r else inner
            val px = cx + (cos(angle) * rad).toFloat()
            val py = cy + (sin(angle) * rad).toFloat()
            if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
        }
        starPath.close()
        canvas.drawPath(starPath, paint)
    }
}

/**
 * Interactive miniature Dream Land framing preview for the Display screen.
 * Shows live aspect ratio framing, pillar/letterbox bars, HUD proportions, and active badges.
 */
class AspectPreviewView(context: Context) : View(context) {
    var aspectIndex: Int = 4
        set(value) { field = value; invalidate() }
    var hudFixEnabled: Boolean = true
        set(value) { field = value; invalidate() }
    var resolutionLabel: String = "1× Wii"
        set(value) { field = value; invalidate() }
    var rateLabel: String = "60 FPS"
        set(value) { field = value; invalidate() }
    var shaderLabel: String = "No Shader"
        set(value) { field = value; invalidate() }
    var isCrtShader: Boolean = false
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezel = RectF()
    private val screen = RectF()
    private val game = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density

        // Outer card
        bezel.set(0f, 0f, w, h)
        paint.color = KirbyColors.SURFACE_DEEP
        canvas.drawRoundRect(bezel, 16f * d, 16f * d, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.3f * d
        paint.color = KirbyColors.STROKE_SUBTLE
        canvas.drawRoundRect(bezel, 16f * d, 16f * d, paint)
        paint.style = Paint.Style.FILL

        // Miniature Retroid/handheld screen box on the left (aspect 31:27 = 1.148)
        val pad = 14f * d
        val maxH = h - pad * 2f
        val screenH = maxH
        val screenW = min(screenH * (31f / 27f), w * 0.44f)
        screen.set(pad, (h - screenH) * 0.5f, pad + screenW, (h + screenH) * 0.5f)

        paint.color = 0xFF070912.toInt()
        canvas.drawRoundRect(screen, 10f * d, 10f * d, paint)

        // Compute game draw rect inside miniature 31:27 panel
        val targetAr = when (aspectIndex) {
            0 -> 16f / 9f      // Original (Wii 16:9)
            1 -> 16f / 9f      // 16:9
            2 -> 4f / 3f       // 4:3
            3 -> screenW / screenH // Stretch
            4 -> 31f / 27f     // Retroid Classic native
            5 -> 21f / 9f      // Ultrawide
            6 -> 32f / 9f      // Super ultrawide
            else -> 16f / 9f
        }
        val panelAr = screenW / screenH
        val gw: Float
        val gh: Float
        if (targetAr >= panelAr) {
            gw = screenW - 4f * d
            gh = gw / targetAr
        } else {
            gh = screenH - 4f * d
            gw = gh * targetAr
        }
        game.set(
            screen.centerX() - gw * 0.5f,
            screen.centerY() - gh * 0.5f,
            screen.centerX() + gw * 0.5f,
            screen.centerY() + gh * 0.5f
        )

        // Clip & draw miniature Dream Land scene inside game rect
        canvas.save()
        canvas.clipRect(game)
        // Sky gradient
        paint.shader = LinearGradient(
            game.left, game.top, game.left, game.bottom,
            intArrayOf(0xFF4BA8FF.toInt(), 0xFFAEE2FF.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(game, paint)
        paint.shader = null

        // Pop Star moon
        paint.color = 0x557CC8FF.toInt()
        canvas.drawCircle(game.left + gw * 0.34f, game.top + gh * 0.28f, min(gw, gh) * 0.22f, paint)

        // Green grass + cookie dirt
        val grassTop = game.top + gh * 0.62f
        paint.color = 0xFF4AD657.toInt()
        canvas.drawRect(game.left, grassTop, game.right, grassTop + gh * 0.14f, paint)
        paint.color = 0xFFD9A760.toInt()
        canvas.drawRect(game.left, grassTop + gh * 0.14f, game.right, game.bottom, paint)

        // Kirby character in center (stretched only if Stretch mode!)
        val kx = game.centerX()
        val ky = grassTop - gh * 0.09f
        val kr = min(gw, gh) * 0.115f
        val stretchX = if (aspectIndex == 3) 0.72f else 1f
        paint.color = 0xFFD81B60.toInt()
        canvas.drawOval(kx - kr * 0.95f * stretchX, ky + kr * 0.55f, kx + kr * 0.95f * stretchX, ky + kr * 1.15f, paint)
        paint.color = 0xFFFF88B8.toInt()
        canvas.drawOval(kx - kr * stretchX, ky - kr, kx + kr * stretchX, ky + kr, paint)
        // Kirby cute eyes & cheeks
        paint.color = 0xFF1A237E.toInt()
        canvas.drawOval(kx - kr * 0.36f * stretchX, ky - kr * 0.42f, kx - kr * 0.14f * stretchX, ky + kr * 0.04f, paint)
        canvas.drawOval(kx + kr * 0.14f * stretchX, ky - kr * 0.42f, kx + kr * 0.36f * stretchX, ky + kr * 0.04f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(kx - kr * 0.25f * stretchX, ky - kr * 0.28f, kr * 0.07f, paint)
        canvas.drawCircle(kx + kr * 0.25f * stretchX, ky - kr * 0.28f, kr * 0.07f, paint)
        paint.color = 0xFFFF4D8D.toInt()
        canvas.drawOval(kx - kr * 0.62f * stretchX, ky + kr * 0.04f, kx - kr * 0.34f * stretchX, ky + kr * 0.22f, paint)
        canvas.drawOval(kx + kr * 0.34f * stretchX, ky + kr * 0.04f, kx + kr * 0.62f * stretchX, ky + kr * 0.22f, paint)

        // Top-left HUD circles & bottom-left HP pill (shows HUD aspect fix live!)
        val hudStretchY = if (aspectIndex == 4 && !hudFixEnabled) 1.48f else 1f
        val hr = min(gw, gh) * 0.045f
        paint.color = 0xFFEFF6FF.toInt()
        for (i in 0..2) {
            val hx = game.left + gw * 0.10f + i * hr * 2.4f
            val hy = game.top + gh * 0.11f
            canvas.drawOval(hx - hr, hy - hr * hudStretchY, hx + hr, hy + hr * hudStretchY, paint)
        }
        paint.color = 0xFFFF6BA9.toInt()
        canvas.drawOval(
            game.left + gw * 0.07f,
            game.bottom - gh * 0.16f - hr * hudStretchY,
            game.left + gw * 0.07f + hr * 2.3f,
            game.bottom - gh * 0.16f + hr * hudStretchY,
            paint
        )
        paint.color = 0xFF2CE6E6.toInt()
        canvas.drawRoundRect(
            game.left + gw * 0.15f,
            game.bottom - gh * 0.17f,
            game.left + gw * 0.34f,
            game.bottom - gh * 0.11f,
            3f * d, 3f * d, paint
        )
        // Subtle CRT scanline overlay in preview when a CRT shader is active
        if (isCrtShader) {
            paint.color = 0x36000000
            var sy = game.top
            val step = (3.5f * d).coerceAtLeast(3f)
            while (sy < game.bottom) {
                canvas.drawRect(game.left, sy, game.right, sy + step * 0.42f, paint)
                sy += step
            }
        }
        canvas.restore()

        // Screen bezel outline
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * d
        paint.color = KirbyColors.GOLD
        canvas.drawRoundRect(screen, 10f * d, 10f * d, paint)
        paint.style = Paint.Style.FILL

        // Right-side summary text
        val tx = screen.right + 16f * d
        val title = when (aspectIndex) {
            0 -> "Original (Wii Auto)"
            1 -> "16:9 Widescreen"
            2 -> "4:3 Classic"
            3 -> "Stretch to Screen"
            4 -> "Retroid Classic · 1240×1080"
            5 -> "Ultrawide · 21:9"
            6 -> "Super Ultrawide · 32:9"
            else -> "Custom"
        }
        val desc1 = when (aspectIndex) {
            4 -> "Fills 100% of the OLED panel"
            5, 6 -> "Expanded Hor+ panoramic view"
            3 -> "Fills screen by stretching 16:9"
            2 -> "Classic 4:3 proportions"
            else -> "Standard 16:9 Wii framing"
        }
        val desc2 = when (aspectIndex) {
            4 -> "Zero gray sky · Intact dialogue & Pause UI"
            5, 6 -> if (hudFixEnabled) "Uniform 16:9 UI safe zone · Zero tearing" else "UI stretches across full width"
            else -> "Exact native Wii projection"
        }

        textPaint.color = KirbyColors.GOLD
        textPaint.textSize = 11.5f * d
        textPaint.isFakeBoldText = true
        canvas.drawText("LIVE FRAMING PREVIEW", tx, screen.top + 18f * d, textPaint)

        textPaint.color = KirbyColors.TEXT_MAIN
        textPaint.textSize = 16.5f * d
        textPaint.isFakeBoldText = true
        canvas.drawText(title, tx, screen.top + 42f * d, textPaint)

        textPaint.color = KirbyColors.TEXT_SUB
        textPaint.textSize = 12.5f * d
        textPaint.isFakeBoldText = false
        canvas.drawText(desc1, tx, screen.top + 66f * d, textPaint)
        canvas.drawText(desc2, tx, screen.top + 85f * d, textPaint)

        // Bottom info pill
        textPaint.color = KirbyColors.MINT
        textPaint.textSize = 11.5f * d
        textPaint.isFakeBoldText = true
        canvas.drawText("★  $resolutionLabel · $rateLabel · $shaderLabel", tx, screen.bottom - 10f * d, textPaint)
    }
}
