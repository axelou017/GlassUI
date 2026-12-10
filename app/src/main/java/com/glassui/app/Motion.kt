package com.glassui.app

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Damped spring normalised to t in 0..1 (settles at t = 1).
 * zeta < 1 overshoots (bouncy), zeta >= 1 is a smooth ease-out.
 */
class SpringInterpolator(private val zeta: Float) : Interpolator {
    private val w = 6.4f / zeta.coerceAtMost(1f)
    private val wd = w * sqrt((1f - zeta * zeta).coerceAtLeast(0.0001f))

    override fun getInterpolation(t: Float): Float {
        if (t >= 1f) return 1f
        if (zeta >= 0.999f) {
            val e = exp(-w * t)
            return 1f - e * (1f + w * t)
        }
        val e = exp(-zeta * w * t)
        return 1f - e * (cos(wd * t) + zeta * w / wd * sin(wd * t))
    }
}

/** Animation presets used everywhere (panels, island, banners, volume, tiles, lock screen). */
object Motion {
    class Preset(val name: String, val speed: Float, val zeta: Float, val press: Float)

    val presets = listOf(
        Preset("Fluide iOS", 1.00f, 0.78f, 0.93f),
        Preset("Rebond", 1.10f, 0.50f, 0.90f),
        Preset("Élastique", 1.35f, 0.32f, 0.88f),
        Preset("Rapide", 0.60f, 0.92f, 0.95f),
        Preset("Doux", 1.60f, 1.00f, 0.96f),
        Preset("Aucune", 0.01f, 1.00f, 1.00f)
    )

    /** Appearance effects for panels, banners and the volume slider. */
    val effects = listOf("Glissement", "Zoom", "Liquide", "Fondu", "Flou")
    const val FX_SLIDE = 0
    const val FX_ZOOM = 1
    const val FX_LIQUID = 2
    const val FX_FADE = 3
    const val FX_BLUR = 4

    fun preset(ctx: Context): Preset = presets[Prefs.int(ctx, Prefs.ANIM).coerceIn(0, presets.size - 1)]
    fun fx(ctx: Context): Int = Prefs.int(ctx, Prefs.FX).coerceIn(0, effects.size - 1)
    fun none(ctx: Context) = preset(ctx).speed < 0.05f
    fun cascade(ctx: Context) = Prefs.on(ctx, Prefs.CASCADE) && !none(ctx)

    fun dur(ctx: Context, base: Long): Long = (base * preset(ctx).speed).toLong().coerceAtLeast(1L)

    fun spring(ctx: Context): Interpolator {
        val p = preset(ctx)
        return if (p.speed < 0.05f) LinearInterpolator() else SpringInterpolator(p.zeta)
    }

    /** A spring that is never stiffer than [maxZeta] (the island always wobbles a little). */
    fun springAtMost(ctx: Context, maxZeta: Float): Interpolator {
        val p = preset(ctx)
        return if (p.speed < 0.05f) LinearInterpolator() else SpringInterpolator(minOf(p.zeta, maxZeta))
    }

    fun exit(ctx: Context): Interpolator =
        if (none(ctx)) LinearInterpolator() else PathInterpolator(0.4f, 0f, 0.2f, 1f)

    fun press(ctx: Context): Float = preset(ctx).press

    /**
     * Applies an appearance effect at progress [p] (0 hidden .. 1 shown, may overshoot with springs).
     * [dist] is the slide distance in px. [fromTop] anchors the liquid stretch at the top edge.
     */
    fun applyFx(v: View, p: Float, fx: Int, dist: Float, fromTop: Boolean = true) {
        val a = clamp01(p)
        when (fx) {
            FX_SLIDE -> {
                v.alpha = clamp01(p * 1.7f)
                v.translationY = -dist * (1f - p)
                val sc = 0.95f + 0.05f * p
                v.pivotX = v.width / 2f; v.pivotY = if (fromTop) 0f else v.height.toFloat()
                v.scaleX = sc; v.scaleY = sc
                clearBlur(v)
            }
            FX_ZOOM -> {
                v.alpha = clamp01(p * 1.5f)
                v.translationY = 0f
                val sc = 0.80f + 0.20f * p
                v.pivotX = v.width / 2f; v.pivotY = v.height * 0.35f
                v.scaleX = sc; v.scaleY = sc
                clearBlur(v)
            }
            FX_LIQUID -> {
                v.alpha = clamp01(p * 2.2f)
                v.translationY = -dist * 0.25f * (1f - p)
                v.pivotX = v.width / 2f; v.pivotY = if (fromTop) 0f else v.height.toFloat()
                // drips down from the top: tall stretch, slightly narrow, then settles with a wobble
                v.scaleY = 0.35f + 0.65f * p
                v.scaleX = 0.86f + 0.14f * p + 0.05f * sin((a * PI).toFloat())
                clearBlur(v)
            }
            FX_FADE -> {
                v.alpha = a
                v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f
                clearBlur(v)
            }
            FX_BLUR -> {
                v.alpha = clamp01(p * 1.4f)
                v.translationY = -dist * 0.15f * (1f - p)
                val sc = 1.06f - 0.06f * p
                v.pivotX = v.width / 2f; v.pivotY = v.height * 0.3f
                v.scaleX = sc; v.scaleY = sc
                val r = (1f - a) * v.resources.displayMetrics.density * 26f
                if (r > 0.6f) {
                    v.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL))
                    v.setTag(R_BLUR, true)
                } else clearBlur(v)
            }
        }
    }

    private const val R_BLUR = 0x7f0f00f1

    private fun clearBlur(v: View) {
        if (v.getTag(R_BLUR) == true) {
            v.setRenderEffect(null); v.setTag(R_BLUR, null)
        }
    }

    fun reset(v: View) {
        v.alpha = 1f; v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f; clearBlur(v)
    }

    /**
     * Progress-driven cascade: item i appears a little after item i-1. Works for drags and
     * animations, and plays backwards on close.
     */
    fun cascade(items: List<View>, p: Float, dist: Float) {
        val n = items.size
        if (n == 0) return
        val step = minOf(0.055f, 0.42f / n)
        for ((i, v) in items.withIndex()) {
            val d = i * step
            val local = if (p >= 1f) p else ((p - d) / (1f - d)).coerceAtLeast(0f)
            v.alpha = clamp01(local * 1.6f)
            v.translationY = dist * (1f - local)
            val sc = 0.9f + 0.1f * local
            v.scaleX = sc; v.scaleY = sc
        }
    }

    fun cascadeReset(items: List<View>) {
        for (v in items) {
            v.alpha = 1f; v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f
        }
    }
}
