package com.azura.tvlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * The thank-you show: this TV's own apps go up as fireworks, each bursting in its own colour,
 * while a bear and a rabbit dance to the tune (see [ThanksTune]) in bow ties of two of those colours.
 * The order, heights and sparks come from [seed] (the day the launcher was installed and the
 * apps on it), so every TV has a show of its own, the same each time. Anyone can start it from
 * the "Support this app" screen: it is a thank-you, not something a tip buys (see [Support]).
 */
class ThanksView(context: Context, pictures: List<Drawable>, private val seed: Long) : View(context) {

    private class Rocket(val picture: Bitmap, val color: Int, val start: Float, val xFraction: Float, val apexFraction: Float, val tilt: Float, val sparks: FloatArray)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val shape = android.graphics.Path()
    private val rockets: List<Rocket>
    private var began = 0L

    /** How long the whole show takes, in milliseconds. */
    val duration: Long

    init {
        val random = Random(seed)
        val lanes = pictures.indices.shuffled(random)
        rockets = pictures.take(MAX).mapIndexed { i, drawable ->
            val picture = render(drawable)
            // Spread across the width in shuffled lanes, so neighbours don't go up side by side.
            val lane = (lanes[i] % MAX + 0.5f) / minOf(pictures.size, MAX)
            Rocket(
                picture = picture,
                color = vivid(picture, i),
                start = FIRST + i * GAP,
                xFraction = 0.08f + 0.84f * lane,
                apexFraction = 0.13f + random.nextFloat() * 0.25f,
                tilt = (random.nextFloat() - 0.5f) * 16f,
                sparks = FloatArray(SPARKS * 2) { k -> if (k % 2 == 0) random.nextFloat() * 0.5f else 0.55f + random.nextFloat() * 0.6f },
            )
        }
        duration = ((FIRST + rockets.size * GAP + RISE + BURST + 0.8f) * 1000).toLong()
    }

    override fun onDraw(canvas: Canvas) {
        if (began == 0L) began = SystemClock.uptimeMillis()
        val t = (SystemClock.uptimeMillis() - began) / 1000f
        val unit = height / 100f
        // The dancers keep time with the tune, whose first beat falls two beats before the first burst.
        val beats = (t - (FIRST + RISE - 2 * GAP)) / GAP
        val arrive = ((t - 0.1f) / 0.7f).coerceIn(0f, 1f).let { 1f - (1f - it).pow(3) }
        bear(canvas, width * 0.15f, height * 0.93f, unit, beats, arrive, rockets.getOrNull(0)?.color ?: FALLBACK[2])
        rabbit(canvas, width * 0.85f, height * 0.93f, unit, beats + 0.5f, arrive, rockets.getOrNull(1)?.color ?: FALLBACK[5])
        for (r in rockets) {
            val local = t - r.start
            if (local < 0f) continue
            val x = width * r.xFraction
            val apex = height * r.apexFraction
            val w = r.picture.width * unit / 9f
            val h = r.picture.height * unit / 9f
            if (local < RISE) {
                // Going up: fast at first, slowing into the top, with a short tail.
                val p = local / RISE
                val y = height + h - (height + h - apex) * (1f - (1f - p).pow(3))
                paint.style = Paint.Style.FILL
                paint.color = r.color
                for (k in 1..5) {
                    paint.alpha = (150 * (1f - k / 6f)).toInt()
                    canvas.drawCircle(x, y + h / 2 + k * 1.6f * unit, (1.1f - k * 0.15f) * unit, paint)
                }
                draw(canvas, r.picture, x, y, w, h, 0.7f + 0.3f * p, r.tilt * (1f - p), 255)
            } else {
                val b = local - RISE
                if (b < BURST) {
                    // The burst: sparks fly out in the app's own colour, sag and fade.
                    val fade = 1f - b / BURST
                    paint.style = Paint.Style.FILL
                    paint.color = r.color
                    // A flash that opens out and is gone in a third of a second.
                    if (b < FLASH) {
                        paint.alpha = (110 * (1f - b / FLASH)).toInt()
                        canvas.drawCircle(x, apex, 16f * unit * (b / FLASH), paint)
                    }
                    paint.alpha = (255 * fade * fade).toInt()
                    for (k in 0 until SPARKS) {
                        val angle = (2 * PI * (k + r.sparks[2 * k]) / SPARKS).toFloat()
                        val reach = r.sparks[2 * k + 1] * 22f * unit * (1f - (1f - (b / BURST).coerceAtMost(1f)).pow(2))
                        canvas.drawCircle(x + cos(angle) * reach, apex + sin(angle) * reach + 9f * unit * b * b, (0.45f + 0.75f * fade) * unit, paint)
                    }
                    // The app itself: a quick swell, a pause, then it drifts down and fades.
                    val swell = if (b < 0.25f) 1f + 0.25f * sin(b / 0.25f * PI.toFloat()) else 1f
                    val leaving = ((b - HOLD) / (BURST - HOLD)).coerceIn(0f, 1f)
                    draw(canvas, r.picture, x, apex + leaving * 6f * unit, w, h, swell, 0f, (255 * (1f - leaving)).toInt())
                }
            }
        }
        if (t * 1000 < duration) postInvalidateOnAnimation()
    }

    // ---- the dancers: drawn from plain shapes, feet at (0, 0), "up" is negative y, sizes in units ----

    private fun oval(canvas: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, color: Int, alpha: Int = 255) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = alpha
        box.set(cx - rx, cy - ry, cx + rx, cy + ry)
        canvas.drawOval(box, paint)
    }

    /** An arm from the shoulder: [raise] 0 hangs down, 1 waves overhead; [side] is -1 left, +1 right. */
    private fun arm(canvas: Canvas, sx: Float, sy: Float, side: Float, raise: Float, length: Float, thick: Float, color: Int) {
        val angle = Math.toRadians(35.0 + 115.0 * raise)
        val hx = sx + side * length * sin(angle).toFloat()
        val hy = sy + length * cos(angle).toFloat()
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = thick
        paint.color = color
        paint.alpha = 255
        canvas.drawLine(sx, sy, hx, hy, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(hx, hy, thick * 0.62f, paint)
    }

    private fun bowTie(canvas: Canvas, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = 255
        shape.rewind()
        shape.moveTo(0f, y); shape.lineTo(-size * 1.7f, y - size); shape.lineTo(-size * 1.7f, y + size); shape.close()
        shape.moveTo(0f, y); shape.lineTo(size * 1.7f, y - size); shape.lineTo(size * 1.7f, y + size); shape.close()
        canvas.drawPath(shape, paint)
        canvas.drawCircle(0f, y, size * 0.45f, paint)
    }

    private fun smile(canvas: Canvas, cy: Float, halfWidth: Float, depth: Float, thick: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = thick
        paint.color = INK
        paint.alpha = 255
        box.set(-halfWidth, cy - depth, halfWidth, cy + depth)
        canvas.drawArc(box, 20f, 140f, false, paint)
        paint.style = Paint.Style.FILL
    }

    /** Sets the stage for one dancer: a shadow, then a hop on every beat and a lean from side to side. */
    private inline fun dancer(canvas: Canvas, cx: Float, ground: Float, u: Float, beats: Float, arrive: Float, hopHeight: Float, body: (swing: Float) -> Unit) {
        val swing = sin(PI * beats).toFloat()
        val hop = kotlin.math.abs(swing)
        val below = (1f - arrive) * 45f * u
        oval(canvas, cx, ground + below, (6.5f - 1.5f * hop) * u, 1.1f * u, 0xFF1C1C1C.toInt())
        canvas.save()
        canvas.translate(cx, ground + below - hopHeight * u * hop)
        canvas.rotate(swing * 5f)
        canvas.scale(u, u)
        body(swing)
        canvas.restore()
    }

    private fun bear(canvas: Canvas, cx: Float, ground: Float, u: Float, beats: Float, arrive: Float, tie: Int) =
        dancer(canvas, cx, ground, u, beats, arrive, hopHeight = 1.8f) { swing ->
            val left = (swing + 1f) / 2f
            // Feet tap in turn.
            oval(canvas, -3.3f, -1.2f - 1.6f * swing.coerceAtLeast(0f), 2.3f, 1.5f, BEAR_DARK)
            oval(canvas, 3.3f, -1.2f - 1.6f * (-swing).coerceAtLeast(0f), 2.3f, 1.5f, BEAR_DARK)
            arm(canvas, -4.8f, -12.2f, -1f, left, 6.2f, 3.0f, BEAR)
            arm(canvas, 4.8f, -12.2f, 1f, 1f - left, 6.2f, 3.0f, BEAR)
            oval(canvas, 0f, -8.4f, 6.1f, 6.9f, BEAR)
            oval(canvas, 0f, -7.4f, 3.9f, 4.5f, BEAR_LIGHT)
            canvas.save()
            canvas.rotate(swing * 5f, 0f, -14f)   // the head nods along
            oval(canvas, -4.7f, -24.4f, 2.4f, 2.4f, BEAR)
            oval(canvas, 4.7f, -24.4f, 2.4f, 2.4f, BEAR)
            oval(canvas, -4.7f, -24.4f, 1.3f, 1.3f, BEAR_LIGHT)
            oval(canvas, 4.7f, -24.4f, 1.3f, 1.3f, BEAR_LIGHT)
            oval(canvas, 0f, -19.6f, 6.3f, 6.0f, BEAR)
            oval(canvas, 0f, -17.8f, 3.1f, 2.4f, BEAR_LIGHT)
            oval(canvas, -3.9f, -18.2f, 1.1f, 0.9f, BLUSH, 150)
            oval(canvas, 3.9f, -18.2f, 1.1f, 0.9f, BLUSH, 150)
            oval(canvas, -2.4f, -20.7f, 0.75f, 0.85f, INK)
            oval(canvas, 2.4f, -20.7f, 0.75f, 0.85f, INK)
            oval(canvas, 0f, -18.8f, 1.1f, 0.8f, INK)
            smile(canvas, -17.9f, 1.4f, 1.0f, 0.38f)
            canvas.restore()
            bowTie(canvas, -14.0f, 1.25f, tie)
        }

    private fun rabbit(canvas: Canvas, cx: Float, ground: Float, u: Float, beats: Float, arrive: Float, tie: Int) =
        dancer(canvas, cx, ground, u, beats, arrive, hopHeight = 3.4f) { swing ->
            val left = (swing + 1f) / 2f
            oval(canvas, 4.6f, -4.2f, 1.7f, 1.7f, 0xFFFFFFFF.toInt())   // the tail
            oval(canvas, -3.0f, -1.0f, 2.6f, 1.4f, RABBIT_SHADE)
            oval(canvas, 3.0f, -1.0f, 2.6f, 1.4f, RABBIT_SHADE)
            arm(canvas, -4.0f, -11.6f, -1f, 1f - left, 5.4f, 2.5f, RABBIT)
            arm(canvas, 4.0f, -11.6f, 1f, left, 5.4f, 2.5f, RABBIT)
            oval(canvas, 0f, -7.8f, 5.0f, 6.5f, RABBIT)
            canvas.save()
            canvas.rotate(swing * 6f, 0f, -13f)
            // Long ears that flop the other way a moment after the head moves.
            for (side in intArrayOf(-1, 1)) {
                canvas.save()
                canvas.rotate(side * 9f - swing * 16f, side * 2.1f, -22.0f)
                oval(canvas, side * 2.1f, -27.0f, 1.5f, 5.2f, RABBIT)
                oval(canvas, side * 2.1f, -26.8f, 0.7f, 3.9f, BLUSH)
                canvas.restore()
            }
            oval(canvas, 0f, -18.0f, 5.5f, 5.2f, RABBIT)
            oval(canvas, -3.5f, -16.8f, 1.1f, 0.9f, BLUSH, 170)
            oval(canvas, 3.5f, -16.8f, 1.1f, 0.9f, BLUSH, 170)
            oval(canvas, -2.1f, -18.9f, 0.7f, 0.85f, INK)
            oval(canvas, 2.1f, -18.9f, 0.7f, 0.85f, INK)
            oval(canvas, 0f, -17.3f, 0.7f, 0.5f, BLUSH)
            smile(canvas, -16.9f, 1.2f, 0.8f, 0.34f)
            box.set(-0.55f, -16.2f, 0.55f, -15.1f)
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawRoundRect(box, 0.2f, 0.2f, paint)               // two front teeth, as one
            canvas.restore()
            bowTie(canvas, -13.2f, 1.1f, tie)
        }

    private fun draw(canvas: Canvas, picture: Bitmap, x: Float, y: Float, w: Float, h: Float, scale: Float, tilt: Float, alpha: Int) {
        paint.style = Paint.Style.FILL
        paint.alpha = alpha
        box.set(x - w * scale / 2, y - h * scale / 2, x + w * scale / 2, y + h * scale / 2)
        canvas.save()
        canvas.rotate(tilt, x, y)
        canvas.drawBitmap(picture, null, box, paint)
        canvas.restore()
    }

    /** The app's banner or icon as a small bitmap; a copy is drawn so its tile is left alone. */
    private fun render(drawable: Drawable): Bitmap {
        val wide = drawable.intrinsicWidth > drawable.intrinsicHeight * 1.3f
        val bitmap = Bitmap.createBitmap(if (wide) 192 else 108, 108, Bitmap.Config.ARGB_8888)
        val copy = drawable.constantState?.newDrawable(resources)?.mutate() ?: return bitmap
        copy.setBounds(0, 0, bitmap.width, bitmap.height)
        copy.draw(Canvas(bitmap))
        return bitmap
    }

    /** The picture's own colour, made bright enough to glow on black; grey ones borrow a colour. */
    private fun vivid(picture: Bitmap, index: Int): Int {
        val small = Bitmap.createScaledBitmap(picture, 12, 12, true)
        var r = 0L; var g = 0L; var b = 0L; var weight = 0L
        val hsv = FloatArray(3)
        for (px in 0 until 12) for (py in 0 until 12) {
            val c = small.getPixel(px, py)
            if (Color.alpha(c) < 128) continue
            Color.colorToHSV(c, hsv)
            // Colourful pixels count for more than black, white and grey ones.
            val wgt = (1 + hsv[1] * hsv[2] * 20).toLong()
            r += Color.red(c) * wgt; g += Color.green(c) * wgt; b += Color.blue(c) * wgt; weight += wgt
        }
        if (weight == 0L) return FALLBACK[index % FALLBACK.size]
        Color.colorToHSV(Color.rgb((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt()), hsv)
        if (hsv[1] < 0.18f) return FALLBACK[index % FALLBACK.size]
        hsv[1] = hsv[1].coerceAtLeast(0.6f)
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    companion object {
        const val MAX = 12
        const val FIRST = 0.3f    // seconds before the first launch
        private const val SPARKS = 36
        private const val FLASH = 0.35f
        const val GAP = 0.42f     // seconds between launches
        const val RISE = 1.0f
        private const val HOLD = 1.3f     // how long an app stays lit at the top
        private const val BURST = 2.4f
        private const val BEAR = 0xFF9A6A43.toInt()
        private const val BEAR_DARK = 0xFF7A5132.toInt()
        private const val BEAR_LIGHT = 0xFFE3C29B.toInt()
        private const val RABBIT = 0xFFF1EDE6.toInt()
        private const val RABBIT_SHADE = 0xFFD8D1C6.toInt()
        private const val BLUSH = 0xFFF29BB2.toInt()
        private const val INK = 0xFF2A211C.toInt()
        private val FALLBACK = intArrayOf(0xFF8F87E8.toInt(), 0xFF2DB58A.toInt(), 0xFFE0693F.toInt(), 0xFFDC6690.toInt(), 0xFFE8A53A.toInt(), 0xFF4D9BE6.toInt())
    }
}
