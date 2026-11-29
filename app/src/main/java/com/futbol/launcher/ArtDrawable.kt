package com.futbol.launcher

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Fondo "de autor" dibujado por codigo para cada competicion. Sin imagenes = casi nada de RAM. */
class ArtDrawable(private val lg: String?, private val radius: Float, private val rich: Boolean) : Drawable() {
    var phase: Float = 0f
        set(value) { field = value; invalidateSelf() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val clip = Path()
    private val rect = RectF()
    private var base: Shader? = null
    private var glow: Shader? = null
    private var shade: Shader? = null
    private var w = 0f
    private var h = 0f
    private var u = 1f
    private val twoPi = (2.0 * PI).toFloat()

    // [fondo arriba, fondo abajo, acento 1, acento 2]
    private val pal: IntArray = when (lg) {
        "champions" -> intArrayOf(0xFF0E2A78.toInt(), 0xFF040A26.toInt(), 0xFF6FA8FF.toInt(), 0xFFFFFFFF.toInt())
        "premier" -> intArrayOf(0xFF5A1496.toInt(), 0xFF1A0233.toInt(), 0xFF00FF85.toInt(), 0xFFFF2D87.toInt())
        "laliga" -> intArrayOf(0xFFE02A3C.toInt(), 0xFF2A0610.toInt(), 0xFFFFB020.toInt(), 0xFFFFFFFF.toInt())
        "ligamx" -> intArrayOf(0xFF0B8F4D.toInt(), 0xFF031F14.toInt(), 0xFFFFFFFF.toInt(), 0xFFE0334A.toInt())
        "libertadores" -> intArrayOf(0xFF3A2A06.toInt(), 0xFF050403.toInt(), 0xFFFFC83D.toInt(), 0xFFFFF1B8.toInt())
        "concacaf" -> intArrayOf(0xFF0A4BD1.toInt(), 0xFF020B2E.toInt(), 0xFF35C2FF.toInt(), 0xFFFF3B4A.toInt())
        else -> intArrayOf(0xFF1B2547.toInt(), 0xFF080C1C.toInt(), 0xFF4C5C99.toInt(), 0xFFFFFFFF.toInt())
    }

    override fun onBoundsChange(b: Rect) {
        w = b.width().toFloat()
        h = b.height().toFloat()
        u = h / 200f
        base = LinearGradient(0f, 0f, w * 0.35f, h, pal[0], pal[1], Shader.TileMode.CLAMP)
        glow = RadialGradient(w * 0.78f, h * 0.35f, maxOf(w, h) * 0.7f, (pal[2] and 0x00FFFFFF) or 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
        shade = LinearGradient(0f, h * 0.35f, 0f, h, 0x00000000, 0xCC000000.toInt(), Shader.TileMode.CLAMP)
        clip.reset()
        clip.addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
    }

    private fun al(col: Int, a: Float): Int = (((a.coerceIn(0f, 1f) * 255f).toInt()) shl 24) or (col and 0x00FFFFFF)
    private fun fill(col: Int, a: Float) { p.style = Paint.Style.FILL; p.color = al(col, a) }
    private fun line(col: Int, a: Float, wd: Float) { p.style = Paint.Style.STROKE; p.color = al(col, a); p.strokeWidth = wd * u }

    private fun star5(c: Canvas, x: Float, y: Float, r: Float, rot: Float) {
        path.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * 0.42f
            val a = rot + i * (twoPi / 10f) - (twoPi / 4f)
            val px = x + rr * cos(a)
            val py = y + rr * sin(a)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.drawPath(path, p)
    }

    private fun sparkle(c: Canvas, x: Float, y: Float, r: Float) {
        path.reset()
        path.moveTo(x, y - r); path.quadTo(x, y, x + r, y)
        path.quadTo(x, y, x, y + r); path.quadTo(x, y, x - r, y)
        path.quadTo(x, y, x, y - r); path.close()
        c.drawPath(path, p)
    }

    // Noche europea: anillos, estrellas girando y destellos
    private fun champions(c: Canvas) {
        val cx = w * 0.80f
        val cy = h * 0.5f
        for (i in 1..4) { line(pal[2], 0.22f - i * 0.04f, 1.5f); c.drawCircle(cx, cy, h * 0.26f * i, p) }
        fill(pal[3], 0.55f)
        val rot = phase * twoPi / 8f
        for (k in 0 until 8) {
            val a = rot + k * twoPi / 8f
            star5(c, cx + h * 0.52f * cos(a), cy + h * 0.52f * sin(a), h * 0.07f, a)
        }
        val rnd = Random(7)
        for (i in 0 until 22) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val s = (0.4f + rnd.nextFloat()) * h * 0.035f
            val tw = 0.5f + 0.5f * sin(twoPi * (phase * (1 + i % 3) + i * 0.37f))
            fill(pal[3], 0.15f + 0.6f * tw)
            sparkle(c, x, y, s * (0.7f + tw))
        }
    }

    // Franjas diagonales que se desplazan, morado y neon
    private fun premier(c: Canvas) {
        val sp = w * 0.16f
        val bw = sp * 0.42f
        val sk = h * 0.9f
        for (i in -4..10) {
            val x0 = i * sp + phase * sp * 3f
            path.reset()
            path.moveTo(x0, h); path.lineTo(x0 + bw, h); path.lineTo(x0 + bw + sk, 0f); path.lineTo(x0 + sk, 0f)
            path.close()
            val hi = i % 3 == 0
            fill(if (hi) pal[3] else pal[2], if (hi) 0.16f else 0.09f)
            c.drawPath(path, p)
        }
        line(pal[3], 0.35f, 2f); c.drawCircle(w * 0.12f, h * 1.05f, h * 0.7f, p)
        line(pal[2], 0.25f, 1.5f); c.drawCircle(w * 0.12f, h * 1.05f, h * 0.85f, p)
    }

    // Rayos que nacen de la esquina, rojo y ambar
    private fun laliga(c: Canvas) {
        val ox = w * 0.84f
        val oy = h * 1.1f
        val n = 28
        val stp = twoPi / n
        val len = w * 1.2f
        val shift = phase * stp * 2f
        fill(pal[3], 0.10f)
        for (i in 0 until n step 2) {
            val a1 = i * stp + shift
            val a2 = a1 + stp
            path.reset()
            path.moveTo(ox, oy)
            path.lineTo(ox + len * cos(a1), oy + len * sin(a1))
            path.lineTo(ox + len * cos(a2), oy + len * sin(a2))
            path.close()
            c.drawPath(path, p)
        }
        line(pal[2], 0.35f, 3f)
        c.drawLine(-w * 0.05f, h * 0.9f, w * 0.55f, -h * 0.1f, p)
    }

    // Cintas verde-blanco-rojo y una greca escalonada que corre por abajo
    private fun ligamx(c: Canvas) {
        val bw = w * 0.07f
        val sk = h * 0.8f
        val cols = intArrayOf(0xFF39D98A.toInt(), pal[2], pal[3])
        for (i in 0 until 3) {
            val x0 = w * 0.60f + i * bw * 1.15f
            path.reset()
            path.moveTo(x0, h); path.lineTo(x0 + bw, h); path.lineTo(x0 + bw + sk, 0f); path.lineTo(x0 + sk, 0f)
            path.close()
            fill(cols[i], 0.16f)
            c.drawPath(path, p)
        }
        val un = h * 0.045f
        val per = un * 6f
        val y = h - un * 1.2f
        var x = -per + phase * per
        p.style = Paint.Style.STROKE
        p.color = al(pal[2], 0.22f)
        p.strokeWidth = un * 0.6f
        path.reset()
        path.moveTo(x, y)
        while (x < w + per) {
            path.lineTo(x, y - un); path.lineTo(x + un, y - un)
            path.lineTo(x + un, y - 2 * un); path.lineTo(x + 2 * un, y - 2 * un)
            path.lineTo(x + 2 * un, y - 3 * un); path.lineTo(x + 4 * un, y - 3 * un)
            path.lineTo(x + 4 * un, y - 2 * un); path.lineTo(x + 5 * un, y - 2 * un)
            path.lineTo(x + 5 * un, y - un); path.lineTo(x + 6 * un, y - un)
            path.lineTo(x + 6 * un, y)
            x += per
        }
        c.drawPath(path, p)
    }

    // Oro: halos concentricos y brasas que suben
    private fun libertadores(c: Canvas) {
        val cx = w * 0.78f
        val cy = h * 0.5f
        for (i in 1..5) { line(pal[2], 0.30f - i * 0.045f, 1.5f); c.drawCircle(cx, cy, h * 0.2f * i, p) }
        val rnd = Random(11)
        for (i in 0 until 34) {
            val x = rnd.nextFloat() * w
            val y0 = rnd.nextFloat()
            val sp = 1 + i % 3
            val r = (0.5f + rnd.nextFloat()) * h * 0.012f
            val yy = ((y0 - phase * sp) % 1f + 1f) % 1f
            fill(if (i % 4 == 0) pal[3] else pal[2], 0.15f + 0.6f * yy)
            c.drawCircle(x, yy * h, r, p)
        }
    }

    // Globo de meridianos que gira
    private fun concacaf(c: Canvas) {
        val cx = w * 0.80f
        val cy = h * 0.52f
        val r = h * 0.62f
        line(pal[2], 0.30f, 2f); c.drawCircle(cx, cy, r, p)
        line(pal[2], 0.16f, 1.5f)
        for (lat in floatArrayOf(-0.55f, 0f, 0.55f)) {
            val rx = r * sqrt(1f - lat * lat)
            val ry = rx * 0.16f
            val y = cy + r * lat
            rect.set(cx - rx, y - ry, cx + rx, y + ry)
            c.drawOval(rect, p)
        }
        val q = PI.toFloat() / 4f
        for (k in 0 until 4) {
            val rx = abs(r * cos(k * q + phase * q))
            rect.set(cx - rx, cy - r, cx + rx, cy + r)
            c.drawOval(rect, p)
        }
        line(pal[3], 0.28f, 3f)
        c.drawLine(w * 0.45f, h * 1.1f, w * 0.75f, -h * 0.1f, p)
    }

    // Neutro: lineas de cancha
    private fun pitch(c: Canvas) {
        line(pal[3], 0.10f, 2f)
        val cx = w * 0.72f
        val cy = h * 0.5f
        c.drawCircle(cx, cy, h * 0.3f, p)
        c.drawLine(cx, h * 0.08f, cx, h * 0.92f, p)
        rect.set(w * 0.06f, h * 0.08f, w * 0.94f, h * 0.92f)
        c.drawRoundRect(rect, 6 * u, 6 * u, p)
        rect.set(w * 0.94f - h * 0.5f, h * 0.28f, w * 0.94f, h * 0.72f)
        c.drawRect(rect, p)
    }

    override fun draw(c: Canvas) {
        if (w <= 0f) return
        val sv = c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        if (radius > 0f) c.clipPath(clip)
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.FILL
        p.shader = base
        c.drawRect(0f, 0f, w, h, p)
        p.shader = glow
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        when (lg) {
            "champions" -> champions(c)
            "premier" -> premier(c)
            "laliga" -> laliga(c)
            "ligamx" -> ligamx(c)
            "libertadores" -> libertadores(c)
            "concacaf" -> concacaf(c)
            else -> pitch(c)
        }
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        p.shader = shade
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        if (!rich) {
            p.color = 0x40000000
            c.drawRect(0f, 0f, w, h, p)
        }
        c.restoreToCount(sv)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Pestana tipo "editorial": texto con subrayado de color en vez de boton. */
class TabDrawable(private val dens: Float) : Drawable() {
    var color: Int = Color.WHITE
    var selected = false
    var focused = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(c: Canvas) {
        val b = bounds
        if (focused) {
            p.color = 0x33FFFFFF
            c.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), 10 * dens, 10 * dens, p)
        }
        if (selected) {
            p.color = color
            c.drawRoundRect(b.left + 12 * dens, b.bottom - 4 * dens, b.right - 12 * dens, b.bottom - 1 * dens, 2 * dens, 2 * dens, p)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
