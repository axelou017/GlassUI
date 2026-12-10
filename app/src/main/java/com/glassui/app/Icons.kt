package com.glassui.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class Ico {
    WIFI, BT, PLANE, CELL, FLASH, MOON, ROTLOCK, SUN, SPEAKER, SPEAKER_OFF, PLAY, PAUSE, NEXT, PREV,
    CAMERA, CALC, TIMER, SHOT, LOCK, LOCK_OPEN, GEAR, STANDBY, BELL, BELL_OFF, PHONE, BOLT, CLOSE, BATTERY, VIBRATE
}

/** Hand-drawn SF-Symbols-like icons, so nothing depends on icon fonts or libraries. */
object Icons {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()

    fun draw(c: Canvas, ico: Ico, cx: Float, cy: Float, s: Float, color: Int, level: Float = 1f) {
        p.color = color
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.shader = null
        fun fill() {
            p.style = Paint.Style.FILL
        }

        fun soft() {
            p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 0.07f * s
        }

        fun stroke(w: Float) {
            p.style = Paint.Style.STROKE; p.strokeWidth = w * s
        }

        fun x(v: Float) = cx + v * s
        fun y(v: Float) = cy + v * s
        fun poly(close: Boolean, vararg pts: Float) {
            path.reset()
            path.moveTo(x(pts[0]), y(pts[1]))
            var i = 2
            while (i < pts.size) {
                path.lineTo(x(pts[i]), y(pts[i + 1])); i += 2
            }
            if (close) path.close()
            c.drawPath(path, p)
        }

        fun rr(l: Float, t: Float, r: Float, b: Float, rad: Float) {
            oval.set(x(l), y(t), x(r), y(b)); c.drawRoundRect(oval, rad * s, rad * s, p)
        }

        fun circle(cx0: Float, cy0: Float, r: Float) = c.drawCircle(x(cx0), y(cy0), r * s, p)
        fun arc(cx0: Float, cy0: Float, r: Float, start: Float, sweep: Float) {
            oval.set(x(cx0 - r), y(cy0 - r), x(cx0 + r), y(cy0 + r)); c.drawArc(oval, start, sweep, false, p)
        }

        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x(x1), y(y1), x(x2), y(y2), p)

        when (ico) {
            Ico.WIFI -> {
                stroke(0.1f); arc(0f, 0.3f, 0.62f, -135f, 90f); arc(0f, 0.3f, 0.41f, -135f, 90f)
                fill(); circle(0f, 0.25f, 0.09f)
            }
            Ico.BT -> {
                stroke(0.09f); poly(false, -0.24f, -0.2f, 0.22f, 0.2f, 0f, 0.42f, 0f, -0.42f, 0.22f, -0.2f, -0.24f, 0.2f)
            }
            Ico.PLANE -> {
                c.save(); c.rotate(45f, cx, cy); fill()
                rr(-0.07f, -0.46f, 0.07f, 0.36f, 0.07f)
                poly(true, -0.46f, 0.06f, 0f, -0.16f, 0.46f, 0.06f, 0.46f, 0.15f, 0f, 0.02f, -0.46f, 0.15f)
                poly(true, -0.2f, 0.44f, 0f, 0.3f, 0.2f, 0.44f, 0.2f, 0.5f, 0f, 0.42f, -0.2f, 0.5f)
                c.restore()
            }
            Ico.CELL -> {
                fill()
                for (i in 0..3) {
                    val h = 0.2f + 0.2f * i
                    val l = -0.4f + i * 0.22f
                    rr(l, 0.4f - h, l + 0.14f, 0.4f, 0.04f)
                }
            }
            Ico.FLASH -> {
                soft()
                poly(true, -0.22f, -0.44f, 0.22f, -0.44f, 0.22f, -0.26f, 0.11f, -0.08f, 0.11f, 0.44f, -0.11f, 0.44f, -0.11f, -0.08f, -0.22f, -0.26f)
            }
            Ico.MOON -> {
                fill()
                val a = Path(); a.addCircle(x(0f), y(0f), 0.4f * s, Path.Direction.CW)
                val b = Path(); b.addCircle(x(0.24f), y(-0.2f), 0.34f * s, Path.Direction.CW)
                a.op(b, Path.Op.DIFFERENCE); c.drawPath(a, p)
            }
            Ico.ROTLOCK -> {
                stroke(0.08f); arc(0f, 0f, 0.42f, -60f, 300f)
                fill(); rr(-0.14f, -0.02f, 0.14f, 0.2f, 0.04f)
                stroke(0.06f); arc(0f, -0.04f, 0.09f, 180f, 180f)
                line(-0.09f, -0.04f, -0.09f, 0f); line(0.09f, -0.04f, 0.09f, 0f)
            }
            Ico.SUN -> {
                fill(); circle(0f, 0f, 0.17f)
                stroke(0.08f)
                for (k in 0..7) {
                    val a = Math.toRadians(k * 45.0)
                    line((cos(a) * 0.29).toFloat(), (sin(a) * 0.29).toFloat(), (cos(a) * 0.41).toFloat(), (sin(a) * 0.41).toFloat())
                }
            }
            Ico.SPEAKER, Ico.SPEAKER_OFF -> {
                soft(); poly(true, -0.42f, -0.13f, -0.22f, -0.13f, 0f, -0.34f, 0f, 0.34f, -0.22f, 0.13f, -0.42f, 0.13f)
                stroke(0.08f)
                if (ico == Ico.SPEAKER_OFF) {
                    line(0.14f, -0.12f, 0.38f, 0.12f); line(0.14f, 0.12f, 0.38f, -0.12f)
                } else {
                    if (level > 0.01f) arc(0f, 0f, 0.2f, -45f, 90f)
                    if (level > 0.5f) arc(0f, 0f, 0.36f, -45f, 90f)
                }
            }
            Ico.PLAY -> {
                soft(); poly(true, -0.24f, -0.34f, 0.36f, 0f, -0.24f, 0.34f)
            }
            Ico.PAUSE -> {
                fill(); rr(-0.26f, -0.32f, -0.08f, 0.32f, 0.05f); rr(0.08f, -0.32f, 0.26f, 0.32f, 0.05f)
            }
            Ico.NEXT -> {
                soft(); poly(true, -0.42f, -0.26f, 0f, 0f, -0.42f, 0.26f); poly(true, 0f, -0.26f, 0.42f, 0f, 0f, 0.26f)
            }
            Ico.PREV -> {
                soft(); poly(true, 0.42f, -0.26f, 0f, 0f, 0.42f, 0.26f); poly(true, 0f, -0.26f, -0.42f, 0f, 0f, 0.26f)
            }
            Ico.CAMERA -> {
                fill()
                val a = Path()
                a.addRoundRect(RectF(x(-0.44f), y(-0.24f), x(0.44f), y(0.34f)), 0.1f * s, 0.1f * s, Path.Direction.CW)
                a.addRoundRect(RectF(x(-0.16f), y(-0.36f), x(0.16f), y(-0.18f)), 0.05f * s, 0.05f * s, Path.Direction.CW)
                val hole = Path(); hole.addCircle(x(0f), y(0.05f), 0.16f * s, Path.Direction.CW)
                a.op(hole, Path.Op.DIFFERENCE)
                c.drawPath(a, p)
                circle(0f, 0.05f, 0.08f)
            }
            Ico.CALC -> {
                stroke(0.07f); rr(-0.3f, -0.42f, 0.3f, 0.42f, 0.08f)
                fill(); rr(-0.18f, -0.3f, 0.18f, -0.14f, 0.03f)
                for (i in 0..2) for (j in 0..2) circle(-0.15f + 0.15f * i, 0.0f + 0.13f * j, 0.045f)
            }
            Ico.TIMER -> {
                stroke(0.08f); c.drawCircle(x(0f), y(0.06f), 0.36f * s, p)
                line(0f, 0.06f, 0f, -0.14f)
                fill(); rr(-0.09f, -0.48f, 0.09f, -0.39f, 0.03f)
            }
            Ico.SHOT -> {
                stroke(0.08f)
                poly(false, -0.4f, -0.12f, -0.4f, -0.32f, -0.2f, -0.32f)
                poly(false, 0.2f, -0.32f, 0.4f, -0.32f, 0.4f, -0.12f)
                poly(false, 0.4f, 0.12f, 0.4f, 0.32f, 0.2f, 0.32f)
                poly(false, -0.2f, 0.32f, -0.4f, 0.32f, -0.4f, 0.12f)
            }
            Ico.LOCK, Ico.LOCK_OPEN -> {
                val lift = if (ico == Ico.LOCK_OPEN) 0.16f * level else 0f
                fill(); rr(-0.3f, -0.04f, 0.3f, 0.42f, 0.08f)
                stroke(0.09f); arc(0f, -0.14f - lift, 0.18f, 180f, 180f)
                line(-0.18f, -0.14f - lift, -0.18f, if (lift > 0.02f) -0.12f - lift * 0.4f else -0.04f)
                line(0.18f, -0.14f - lift, 0.18f, -0.04f)
            }
            Ico.GEAR -> {
                stroke(0.1f); c.drawCircle(x(0f), y(0f), 0.24f * s, p)
                p.strokeCap = Paint.Cap.BUTT; stroke(0.13f)
                for (k in 0..7) {
                    val a = Math.toRadians(k * 45.0 + 22.5)
                    line((cos(a) * 0.28).toFloat(), (sin(a) * 0.28).toFloat(), (cos(a) * 0.42).toFloat(), (sin(a) * 0.42).toFloat())
                }
            }
            Ico.STANDBY -> {
                stroke(0.07f); rr(-0.44f, -0.28f, 0.44f, 0.28f, 0.08f)
                stroke(0.06f); c.drawCircle(x(-0.18f), y(0f), 0.13f * s, p)
                fill(); rr(0.06f, -0.1f, 0.3f, -0.04f, 0.02f); rr(0.06f, 0.04f, 0.24f, 0.1f, 0.02f)
            }
            Ico.BELL, Ico.BELL_OFF -> {
                fill()
                path.reset()
                path.moveTo(x(-0.34f), y(0.2f)); path.lineTo(x(-0.26f), y(0.08f)); path.lineTo(x(-0.26f), y(-0.08f))
                path.cubicTo(x(-0.26f), y(-0.42f), x(0.26f), y(-0.42f), x(0.26f), y(-0.08f))
                path.lineTo(x(0.26f), y(0.08f)); path.lineTo(x(0.34f), y(0.2f)); path.close()
                c.drawPath(path, p)
                circle(0f, 0.3f, 0.08f)
                if (ico == Ico.BELL_OFF) {
                    stroke(0.08f); line(-0.4f, -0.4f, 0.4f, 0.4f)
                }
            }
            Ico.VIBRATE -> {
                stroke(0.07f); rr(-0.16f, -0.36f, 0.16f, 0.36f, 0.06f)
                poly(false, -0.28f, -0.2f, -0.36f, -0.1f, -0.28f, 0f, -0.36f, 0.1f, -0.28f, 0.2f)
                poly(false, 0.28f, -0.2f, 0.36f, -0.1f, 0.28f, 0f, 0.36f, 0.1f, 0.28f, 0.2f)
            }
            Ico.PHONE -> {
                c.save(); c.rotate(-40f, cx, cy)
                fill(); rr(-0.13f, -0.44f, 0.11f, -0.2f, 0.08f); rr(-0.13f, 0.2f, 0.11f, 0.44f, 0.08f)
                stroke(0.15f)
                path.reset(); path.moveTo(x(-0.04f), y(-0.3f)); path.quadTo(x(-0.34f), y(0f), x(-0.04f), y(0.3f))
                c.drawPath(path, p)
                c.restore()
            }
            Ico.BOLT -> {
                soft(); poly(true, 0.1f, -0.46f, -0.28f, 0.06f, -0.02f, 0.06f, -0.1f, 0.46f, 0.28f, -0.08f, 0.02f, -0.08f)
            }
            Ico.CLOSE -> {
                stroke(0.1f); line(-0.25f, -0.25f, 0.25f, 0.25f); line(-0.25f, 0.25f, 0.25f, -0.25f)
            }
            Ico.BATTERY -> {
                stroke(0.06f); rr(-0.44f, -0.2f, 0.32f, 0.2f, 0.07f)
                fill(); rr(0.36f, -0.08f, 0.42f, 0.08f, 0.03f)
                val l = level.coerceIn(0.04f, 1f)
                rr(-0.38f, -0.14f, -0.38f + 0.64f * l, 0.14f, 0.04f)
            }
        }
    }
}

class IconView(ctx: Context, var ico: Ico, var color: Int = 0xFFFFFFFF.toInt(), var scale: Float = 0.5f) : View(ctx) {
    var level = 1f
        set(v) {
            field = v; invalidate()
        }

    override fun onDraw(canvas: Canvas) = guard("Icons.draw") { drawSafe(canvas) }
    private fun drawSafe(canvas: Canvas) {
        val s = min(width, height) * scale
        Icons.draw(canvas, ico, width / 2f, height / 2f, s, color, level)
    }

    fun set(i: Ico, col: Int = color) {
        ico = i; color = col; invalidate()
    }
}
