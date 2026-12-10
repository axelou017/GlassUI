package com.glassui.app.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Matrix
import android.graphics.RectF
import com.glassui.app.LockConfig
import com.glassui.app.LockFonts
import com.glassui.app.LockPainter
import com.glassui.app.LockPhoto
import com.glassui.app.Prefs
import com.glassui.app.TextEl
import kotlin.math.max

data class Palette(val name: String, val base: Int, val a: Int, val b: Int, val c: Int, val d: Int)

object Palettes {
    val all = listOf(
        Palette("Violet", 0xFF06020D.toInt(), 0xFF8B6BE0.toInt(), 0xFF6A45C2.toInt(), 0xFFB9A2F7.toInt(), 0xFF3A1F7A.toInt()),
        Palette("Bleu", 0xFF07123A.toInt(), 0xFF2F6BFF.toInt(), 0xFF7A3CFF.toInt(), 0xFF00C2FF.toInt(), 0xFFFF5FA2.toInt()),
        Palette("Coucher", 0xFF22061F.toInt(), 0xFFFF6A3D.toInt(), 0xFFFF2E7E.toInt(), 0xFFFFB347.toInt(), 0xFF7A2CFF.toInt()),
        Palette("Océan", 0xFF001820.toInt(), 0xFF00B3A6.toInt(), 0xFF0077FF.toInt(), 0xFF39E5C5.toInt(), 0xFF0A3D91.toInt()),
        Palette("Aurore", 0xFF03120D.toInt(), 0xFF2BFF88.toInt(), 0xFF00D1FF.toInt(), 0xFF7B61FF.toInt(), 0xFF0F5F3F.toInt()),
        Palette("Graphite", 0xFF0A0A0D.toInt(), 0xFF6B6B7C.toInt(), 0xFF3A3A48.toInt(), 0xFF9A9AAE.toInt(), 0xFF24242E.toInt()),
        Palette("Rose", 0xFF1A0612.toInt(), 0xFFFF7EB6.toInt(), 0xFFB16CFF.toInt(), 0xFFFFC2D9.toInt(), 0xFF6B2CFF.toInt()),
        Palette("Rouge", 0xFF120204.toInt(), 0xFFE0303C.toInt(), 0xFF9E1A2E.toInt(), 0xFFFF7A6B.toInt(), 0xFF4A0A18.toInt()),
        Palette("Or", 0xFF0F0A02.toInt(), 0xFFE0A93A.toInt(), 0xFFB07020.toInt(), 0xFFFFE1A0.toInt(), 0xFF4A3008.toInt())
    )
}

/**
 * AGSL wallpaper. Two animated scenes ("Sphères": lit spheres drifting slowly, Apple style;
 * "Liquide": colour blobs), an optional photo for the lock screen, a refractive liquid-glass
 * clock (or frosted / solid / gradient), a liquid depth layer and ripples.
 */
object WallSkSL {
    const val SRC = """
uniform float2 iRes;
uniform float iTime;
uniform float3 cBase;
uniform float3 cA;
uniform float3 cB;
uniform float3 cC;
uniform float3 cD;
uniform float uClock;
uniform float uUnlock;
uniform float3 uTouch;
uniform float uDepth;
uniform float uPar;
uniform float4 uRect;
uniform float uHasMask;
uniform float uScene;
uniform float uLook;
uniform float3 uTint;
uniform float3 uTint2;
uniform float uTintA;
uniform float uFx;
uniform float uPhoto;
uniform float uDim;
uniform shader mask;
uniform shader photo;

float hash12(float2 p) {
    float3 p3 = fract(float3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float3 blobs(float2 fc) {
    float2 uv = (fc + float2(uPar, 0.0)) / iRes.y;
    float ax = iRes.x / iRes.y;
    float t = iTime * 0.11;
    uv += 0.035 * float2(sin(uv.y * 5.0 + t * 1.3), cos(uv.x * 4.0 - t * 1.1));
    float3 col = cBase;
    float2 p1 = float2(ax * (0.30 + 0.25 * sin(t * 0.9)), 0.26 + 0.12 * cos(t * 0.7));
    float2 p2 = float2(ax * (0.78 + 0.20 * cos(t * 0.6 + 1.0)), 0.46 + 0.15 * sin(t * 0.8 + 2.0));
    float2 p3 = float2(ax * (0.38 + 0.28 * sin(t * 0.5 + 4.0)), 0.74 + 0.10 * cos(t * 0.9 + 1.5));
    float2 p4 = float2(ax * (0.85 + 0.15 * sin(t * 0.7 + 3.0)), 0.92 + 0.08 * sin(t * 1.1));
    float2 d1 = uv - p1; float2 d2 = uv - p2; float2 d3 = uv - p3; float2 d4 = uv - p4;
    col = mix(col, cA, exp(-dot(d1, d1) * 8.0));
    col = mix(col, cB, exp(-dot(d2, d2) * 6.5));
    col = mix(col, cC, exp(-dot(d3, d3) * 7.5) * 0.95);
    col = mix(col, cD, exp(-dot(d4, d4) * 9.0) * 0.85);
    col *= 1.0 - 0.28 * smoothstep(0.55, 1.05, uv.y);
    return col;
}

// one lit sphere composited over col (crescent light, thin bright rim, soft contact shadow)
float3 sph(float3 col, float2 uv, float2 c, float r, float3 hi, float2 ld, float lz, float gain) {
    float2 d = (uv - c) / r;
    float dd = dot(d, d);
    float dist = sqrt(dd);
    float sh = exp(-max(dist - 1.0, 0.0) * 9.0) * 0.65;
    col *= 1.0 - sh * smoothstep(0.98, 1.0, dist);
    float aa = 1.6 / (r * iRes.y);
    float m = 1.0 - smoothstep(1.0 - aa, 1.0, dist);
    if (m <= 0.0) return col;
    float z = sqrt(max(1.0 - dd, 0.0));
    float g = clamp(dot(d, normalize(ld)) * 0.5 + 0.5, 0.0, 1.0);
    float diff = pow(g, lz) * (0.82 + 0.18 * z);
    float3 lo = cBase * 0.45;
    float3 s = mix(lo, hi * gain, diff) * (0.85 + 0.3 * diff);
    float fres = pow(1.0 - z, 6.0);
    float side = clamp(dot(d / (dist + 0.0001), normalize(ld)), 0.0, 1.0);
    s += hi * fres * (0.15 + 0.85 * side) * 0.9 * gain;
    return mix(col, s, m);
}

float3 spheres(float2 fc) {
    float2 uv = (fc + float2(uPar * 0.6, 0.0)) / iRes.y;
    float ax = iRes.x / iRes.y;
    float k = ax / 0.5625;
    float t = iTime * 0.12;
    float3 col = cBase;
    col += cD * 0.22 * exp(-dot(uv - float2(ax * 0.75, 0.45), uv - float2(ax * 0.75, 0.45)) * 5.0);
    float2 rot = float2(cos(t * 0.7), sin(t * 0.7)) * 0.18;
    col = sph(col, uv, float2(ax * 0.86 + 0.03 * sin(t * 0.8), 0.52 + 0.03 * cos(t * 0.6)), 0.42 * k + 0.006 * sin(t * 1.3), cB, float2(-0.92, 0.30) + rot, 4.0, 0.95);
    col = sph(col, uv, float2(ax * 0.56 + 0.03 * sin(t * 0.6 + 5.0), 0.20 + 0.03 * cos(t * 0.5)), 0.30 * k, cC, float2(-0.60, 0.80) - rot, 1.8, 0.85);
    col = sph(col, uv, float2(ax * -0.05 + 0.025 * cos(t * 0.7 + 1.0), -0.04 + 0.03 * sin(t * 0.9)), 0.53 * k, cA, float2(0.62, 0.80) - rot, 5.5, 0.95);
    col = sph(col, uv, float2(ax * 1.00 + 0.03 * cos(t * 0.5 + 2.0), 1.02 + 0.02 * sin(t * 0.8 + 1.0)), 0.30 * k, cB, float2(-0.85, -0.10) + rot, 3.0, 0.75);
    col = sph(col, uv, float2(ax * 0.64 + 0.03 * sin(t * 0.6 + 3.0), 0.84 + 0.025 * cos(t * 0.7 + 2.0)), 0.24 * k, cC, float2(-0.90, 0.25) - rot, 1.0, 1.05);
    col = sph(col, uv, float2(ax * 0.16 + 0.03 * cos(t * 0.9 + 4.0), 1.05 + 0.02 * sin(t * 0.6)), 0.46 * k + 0.006 * sin(t * 1.1 + 1.0), cA, float2(-0.40, 0.60) + rot, 0.45, 1.55);
    return col;
}

float3 photoAt(float2 fc) {
    return float3(photo.eval(fc).rgb) * (1.0 - uDim);
}

float3 bgAt(float2 fc) {
    if (uPhoto > 0.999) return photoAt(fc);
    float3 c;
    if (uScene < 0.5) { c = spheres(fc); } else { c = blobs(fc); }
    if (uPhoto > 0.001) c = mix(c, photoAt(fc), uPhoto);
    return c;
}

float waveY(float x) {
    float base = uRect.y + uRect.w * 0.76;
    float t = iTime * 0.55;
    float k = 6.2831 / iRes.x;
    return base + iRes.y * 0.016 * sin(x * k + t) + iRes.y * 0.009 * sin(x * k * 2.3 - t * 1.4) + iRes.y * 0.004 * sin(x * k * 5.1 + t * 2.0);
}

float2 ripple(float2 fc, float2 o, float r, float amp) {
    float2 d = fc - o;
    float L = length(d) + 0.001;
    float x = L - r;
    float s = iRes.y * 0.05;
    float w = sin(x * 0.06) * exp(-(x * x) / (2.0 * s * s));
    return d / L * w * amp;
}

half4 main(float2 fc) {
    float2 off = float2(0.0);
    float2 p0 = fc;
    bool anim = uUnlock > 0.0 && uUnlock < 1.0;
    if (anim && uFx < 0.5) {
        off += ripple(fc, float2(iRes.x * 0.5, iRes.y * 1.05), uUnlock * iRes.y * 1.35, iRes.y * 0.035 * (1.0 - uUnlock));
    } else if (anim && uFx < 1.5) {
        float2 ctr = iRes * 0.5;
        p0 = ctr + (fc - ctr) * (1.0 - 0.085 * sin(3.14159 * uUnlock));
    }
    if (uTouch.z < 2.5) {
        off += ripple(fc, uTouch.xy, uTouch.z * iRes.y * 0.55, iRes.y * 0.035 * exp(-uTouch.z * 1.6));
    }
    float2 p = p0 + off;
    float3 col = bgAt(p);

    // ---- glass clock
    float vis = uClock * (1.0 - smoothstep(0.0, 0.65, uUnlock)) * uTintA;
    if (vis > 0.002 && uHasMask > 0.5) {
        float2 m = p - uRect.xy;
        if (uFx < 0.5) {
            m.y += uUnlock * uRect.w * 0.55 * (0.7 + 0.3 * sin(m.x * 0.025 + iTime * 2.5));
        } else if (uFx < 1.5) {
            m.y += uUnlock * uRect.w * 0.9;
        } else {
            float2 hc = uRect.zw * 0.5;
            m = (m - hc) / (1.0 + 0.35 * uUnlock) + hc;
        }
        if (m.x > -8.0 && m.y > -8.0 && m.x < uRect.z + 8.0 && m.y < uRect.w + 8.0) {
            float a = mask.eval(m).r;
            float e = 2.0;
            float hx = mask.eval(m + float2(e, 0.0)).g - mask.eval(m - float2(e, 0.0)).g;
            float hy = mask.eval(m + float2(0.0, e)).g - mask.eval(m - float2(0.0, e)).g;
            float2 n = float2(hx, hy);
            float sh = mask.eval(m - float2(0.0, uRect.w * 0.035)).g;
            col *= 1.0 - 0.28 * sh * (1.0 - a) * vis;
            if (a > 0.001) {
                float3 g;
                float shine = 1.0;
                if (uLook < 0.5) {
                    g = bgAt(p - n * uRect.w * 1.1);
                    g = (g * 1.10 + 0.13) * mix(float3(1.0), uTint, 0.6);
                } else if (uLook < 1.5) {
                    g = bgAt(p - n * uRect.w * 0.5);
                    g = mix(g, float3(1.0), 0.50) * mix(float3(1.0), uTint, 0.7);
                } else if (uLook < 2.5) {
                    g = uTint; shine = 0.35;
                } else {
                    g = mix(uTint, uTint2, clamp(m.y / max(uRect.w, 1.0), 0.0, 1.0) * 0.8 + clamp(m.x / max(uRect.z, 1.0), 0.0, 1.0) * 0.2);
                    shine = 0.35;
                }
                float2 L = normalize(float2(-0.55, -0.85));
                float spec = clamp(dot(n * 7.0, L), 0.0, 1.0);
                float rim = clamp(length(n) * 5.0, 0.0, 1.0);
                g += (spec * spec * 0.9 + rim * 0.22) * shine;
                col = mix(col, g, a * vis);
            }
        }
    }

    // ---- liquid layer in front of the clock (depth effect)
    if (uDepth > 0.5) {
        float wy = waveY(p.x);
        float dw = p.y - wy;
        float px = iRes.y * 0.0012 + 0.6;
        if (dw > -px * 3.0) {
            float inside = smoothstep(-px, px, dw);
            float slope = (waveY(p.x + 3.0) - waveY(p.x - 3.0)) / 6.0;
            float edge = exp(-max(dw, 0.0) / (iRes.y * 0.03));
            float2 n = float2(-slope, -1.0) * edge;
            float3 refr = bgAt(p + n * iRes.y * 0.045 + float2(0.0, iRes.y * 0.025));
            float3 liquid = refr * 0.90 + 0.05;
            liquid += exp(-(dw * dw) / (2.0 * px * px * 4.0)) * (0.22 + 0.33 * uClock);
            liquid += edge * 0.10;
            col = mix(col, liquid, inside);
        }
    }

    col += (hash12(fc + fract(iTime) * 100.0) - 0.5) / 255.0 * 2.5;
    return half4(half3(col), 1.0);
}
"""
}

class WallpaperRenderer(private val ctx: Context) {
    private val shader = RuntimeShader(WallSkSL.SRC)
    private val paint = Paint().apply { shader = this@WallpaperRenderer.shader }
    private val painter = LockPainter(ctx)
    private val dummy = BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private var maskShader: BitmapShader? = null
    private var maskKey = ""
    private var photoShader: BitmapShader? = null
    private var photoRef: Bitmap? = null
    private var photoMatKey = ""
    private var rx = 0f
    private var ry = 0f
    private var rw = 0f
    private var rh = 0f
    private var lastReal = -1f
    private var acc = 0f

    var palette: Palette = Palettes.all[0]

    /** Hit boxes of the lock-screen elements (canvas px), for the editor. */
    val bounds = HashMap<String, RectF>().apply { for (id in LockConfig.ids) put(id, RectF()) }

    private fun rgb(c: Int) = floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)

    private fun ensureMask(w: Int, h: Int, el: TextEl, text: String) {
        val size = painter.sizeFor(el, text, w, h)
        val st = el.st
        val key = "$w:$h:$text:${el.font}:${el.weight}:${el.spacing}:${size.toInt()}:${el.stretch}"
        if (key != maskKey) {
            maskKey = key
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = LockFonts.typeface(ctx, el.font, el.weight); textAlign = Paint.Align.CENTER
                textSize = size; letterSpacing = el.spacing / 100f
            }
            val lines = text.split('\n')
            val fm = p.fontMetrics
            val lineH = (fm.descent - fm.ascent) * (if (lines.size > 1) 0.80f else 1f)
            val pad = size * 0.16f
            val tw = lines.maxOf { p.measureText(it) }
            rw = (tw + pad * 2).coerceAtMost(w * 1.2f)
            rh = pad * 2 + ((fm.descent - fm.ascent) * 0.9f + (lines.size - 1) * lineH) * st
            val bw = max(1, rw.toInt())
            val bh = max(1, rh.toInt())
            val alpha = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
            val cv = Canvas(alpha)
            var base = pad / st - fm.ascent * 0.95f
            cv.scale(1f, st)
            for (ln in lines) {
                cv.drawText(ln, bw / 2f, base, p); base += lineH
            }
            val n = bw * bh
            val bytes = java.nio.ByteBuffer.allocate(n)
            alpha.copyPixelsToBuffer(bytes)
            val sharp = FloatArray(n)
            val arr = bytes.array()
            for (i in 0 until n) sharp[i] = (arr[i].toInt() and 255) / 255f
            val blur = boxBlur(sharp, bw, bh, max(2, (size * 0.075f).toInt()))
            val px = IntArray(n)
            for (i in 0 until n) {
                val r = (sharp[i] * 255).toInt().coerceIn(0, 255)
                val g = (blur[i] * 255).toInt().coerceIn(0, 255)
                px[i] = (255 shl 24) or (r shl 16) or (g shl 8)
            }
            val bmp = Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888)
            alpha.recycle()
            maskShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        rx = el.cx * w - rw / 2f
        ry = el.top * h
    }

    private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val a = src.copyOf()
        val b = FloatArray(a.size)
        repeat(3) {
            for (y in 0 until h) {
                var acc = 0f
                val row = y * w
                for (x in -r..r) acc += a[row + x.coerceIn(0, w - 1)]
                for (x in 0 until w) {
                    b[row + x] = acc / (2 * r + 1)
                    acc += a[row + (x + r + 1).coerceAtMost(w - 1)] - a[row + (x - r).coerceAtLeast(0)]
                }
            }
            for (x in 0 until w) {
                var acc = 0f
                for (y in -r..r) acc += b[y.coerceIn(0, h - 1) * w + x]
                for (y in 0 until h) {
                    a[y * w + x] = acc / (2 * r + 1)
                    acc += b[(y + r + 1).coerceAtMost(h - 1) * w + x] - b[(y - r).coerceAtLeast(0) * w + x]
                }
            }
        }
        return a
    }

    private fun photo(w: Int, h: Int): BitmapShader? {
        val b = LockPhoto.get(ctx, h) ?: return null
        if (b !== photoRef) {
            photoRef = b
            photoShader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); photoMatKey = ""
        }
        val k = "$w:$h"
        if (k != photoMatKey) {
            photoMatKey = k
            val sc = max(w / b.width.toFloat(), h / b.height.toFloat())
            val m = Matrix()
            m.setScale(sc, sc)
            m.postTranslate((w - b.width * sc) / 2f, (h - b.height * sc) / 2f)
            photoShader?.setLocalMatrix(m)
        }
        return photoShader
    }

    /**
     * Draws one frame. All coordinates are in canvas pixels.
     * [clock] is 1 on the lock screen, 0 on the home screen. [time] is real seconds.
     */
    fun render(
        canvas: Canvas, w: Int, h: Int, time: Float,
        clock: Float, unlock: Float,
        touchX: Float, touchY: Float, touchT: Float,
        parallax: Float, depth: Boolean, showClock: Boolean
    ) {
        // animation speed setting, without jumps when it changes
        val speed = Prefs.int(ctx, Prefs.WALL_SPEED) / 100f
        if (lastReal < 0f || time < lastReal) lastReal = time
        acc += (time - lastReal) * speed
        lastReal = time

        val fx = Prefs.int(ctx, Prefs.UNLOCK_FX).toFloat()
        val clk = LockConfig.el(ctx, LockConfig.CLOCK)
        val clkText = LockConfig.timeText(ctx)
        val drawClock = showClock && clk.visible
        if (drawClock) ensureMask(w, h, clk, clkText) else bounds[LockConfig.CLOCK]?.setEmpty()

        val lockVis = clock * (1f - (unlock / 0.75f).coerceIn(0f, 1f))
        val photoOn = LockConfig.bool(ctx, LockConfig.PHOTO_ON)
        val photoHome = LockConfig.bool(ctx, LockConfig.PHOTO_HOME)
        val ph = if (photoOn || photoHome) photo(w, h) else null
        val photoMix = when {
            ph == null -> 0f
            photoHome -> 1f
            else -> lockVis
        }

        val pal = palette
        shader.setFloatUniform("iRes", w.toFloat(), h.toFloat())
        shader.setFloatUniform("iTime", acc)
        shader.setFloatUniform("cBase", rgb(pal.base))
        shader.setFloatUniform("cA", rgb(pal.a))
        shader.setFloatUniform("cB", rgb(pal.b))
        shader.setFloatUniform("cC", rgb(pal.c))
        shader.setFloatUniform("cD", rgb(pal.d))
        shader.setFloatUniform("uClock", if (drawClock) clock else 0f)
        shader.setFloatUniform("uUnlock", unlock)
        shader.setFloatUniform("uTouch", touchX, touchY, touchT)
        shader.setFloatUniform("uDepth", if (depth && drawClock && photoMix < 0.5f) 1f else 0f)
        shader.setFloatUniform("uPar", parallax)
        shader.setFloatUniform("uRect", rx, ry, rw, rh)
        val ms = maskShader
        shader.setFloatUniform("uHasMask", if (ms != null && drawClock) 1f else 0f)
        shader.setFloatUniform("uScene", LockConfig.int(ctx, LockConfig.SCENE).toFloat())
        shader.setFloatUniform("uLook", clk.look.toFloat())
        shader.setFloatUniform("uTint", rgb(clk.color))
        shader.setFloatUniform("uTint2", rgb(clk.color2))
        shader.setFloatUniform("uTintA", ((clk.color ushr 24) and 255) / 255f)
        shader.setFloatUniform("uFx", fx)
        shader.setFloatUniform("uPhoto", photoMix)
        shader.setFloatUniform("uDim", LockConfig.int(ctx, LockConfig.PHOTO_DIM) / 100f)
        shader.setInputShader("mask", ms ?: dummy)
        shader.setInputShader("photo", ph ?: dummy)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        if (drawClock) bounds[LockConfig.CLOCK]?.set(rx, ry, rx + rw, ry + rh)

        // canvas text elements: date, custom text, info line
        val vis = if (showClock) lockVis else 0f
        val dy = when (fx.toInt()) {
            0 -> -unlock * h * 0.05f
            1 -> -unlock * h * 0.09f
            else -> 0f
        }
        for (id in listOf(LockConfig.DATE, LockConfig.TEXT, LockConfig.INFO)) {
            val r = bounds[id]!!
            val el = LockConfig.el(ctx, id)
            if (!showClock || !el.visible) {
                r.setEmpty(); continue
            }
            val text = LockConfig.textFor(ctx, id)
            painter.draw(canvas, el, text, el.look, painter.sizeFor(el, text, w, h), w, h, vis, dy, r)
        }
    }

    /** Which element is under (x, y), for drag-to-move in the editor. */
    fun hit(x: Float, y: Float, slop: Float): String? {
        for (id in listOf(LockConfig.INFO, LockConfig.TEXT, LockConfig.DATE, LockConfig.CLOCK)) {
            val r = bounds[id] ?: continue
            if (r.isEmpty) continue
            if (x > r.left - slop && x < r.right + slop && y > r.top - slop && y < r.bottom + slop) return id
        }
        return null
    }
}
