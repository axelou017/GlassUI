package com.glassui.app.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import com.glassui.app.Prefs
import com.glassui.app.Screen
import com.glassui.app.mainHandler
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.FileOutputStream
import kotlin.concurrent.thread

/** Imports a photo and cuts out its subject on the device (ML Kit, through Google Play services). */
object WallSetup {
    fun importPhoto(ctx: Context, uri: Uri, cutout: Boolean, progress: (String) -> Unit, done: (Boolean, String) -> Unit) {
        val app = ctx.applicationContext
        progress("Lecture de la photo…")
        thread {
            val bmp = try {
                val size = Screen.size(app)
                val target = maxOf(size.x, size.y) * 1.35f
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    d.isMutableRequired = true
                    val m = maxOf(info.size.width, info.size.height)
                    if (m > target) {
                        val k = target / m
                        d.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
                    }
                }
            } catch (e: Throwable) {
                null
            }
            if (bmp == null) {
                mainHandler.post { done(false, "Impossible de lire cette image") }
                return@thread
            }
            save(bmp, WallCfg.bgFile(app), Bitmap.CompressFormat.JPEG)
            WallCfg.fgFile(app).delete(); WallCfg.fillFile(app).delete()
            bump(app)
            mainHandler.post {
                if (cutout) cut(app, bmp, progress, done) else done(true, "Photo appliquée")
            }
        }
    }

    /** Runs the subject cut-out on the current photo. */
    fun cut(ctx: Context, bmp: Bitmap, progress: (String) -> Unit, done: (Boolean, String) -> Unit) {
        val app = ctx.applicationContext
        val seg = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
        progress("Préparation du détourage (1re fois : téléchargement par Google)…")
        val mi = ModuleInstall.getClient(app)
        mi.installModules(ModuleInstallRequest.newBuilder().addApi(seg).build())
            .addOnSuccessListener {
                progress("Détourage du sujet…")
                seg.process(InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener { res ->
                        val fg = res.foregroundBitmap
                        if (fg == null) {
                            done(false, "Aucun sujet trouvé sur cette photo"); return@addOnSuccessListener
                        }
                        thread {
                            save(fg, WallCfg.fgFile(app), Bitmap.CompressFormat.PNG)
                            save(fill(bmp, fg), WallCfg.fillFile(app), Bitmap.CompressFormat.JPEG)
                            bump(app)
                            mainHandler.post { done(true, "Sujet détouré ✨") }
                        }
                    }
                    .addOnFailureListener { done(false, "Détourage impossible : ${it.message ?: "erreur"}") }
            }
            .addOnFailureListener { done(false, "Google Play services indisponible pour le détourage") }
    }

    fun recut(ctx: Context, progress: (String) -> Unit, done: (Boolean, String) -> Unit) {
        val f = WallCfg.bgFile(ctx)
        if (!f.exists()) {
            done(false, "Choisis d'abord une photo"); return
        }
        val b = android.graphics.BitmapFactory.decodeFile(f.path) ?: return done(false, "Photo illisible")
        cut(ctx, b, progress, done)
    }

    fun removeCutout(ctx: Context) {
        WallCfg.fgFile(ctx).delete(); WallCfg.fillFile(ctx).delete(); bump(ctx)
    }

    fun removePhoto(ctx: Context) {
        WallCfg.bgFile(ctx).delete(); removeCutout(ctx)
    }

    private fun bump(ctx: Context) = Prefs.setInt(ctx, WallCfg.VER, Prefs.int(ctx, WallCfg.VER) + 1)

    private fun save(b: Bitmap, f: java.io.File, fmt: Bitmap.CompressFormat) {
        try {
            val tmp = java.io.File(f.path + ".tmp")
            FileOutputStream(tmp).use { b.compress(fmt, if (fmt == Bitmap.CompressFormat.PNG) 100 else 92, it) }
            tmp.renameTo(f)
        } catch (_: Exception) {
        }
    }

    /**
     * Cheap inpainting: where the subject was, paint a heavily blurred copy of the photo, so the
     * subject can move a little more than the background (spatial effect) without a ghost.
     */
    private fun fill(bg: Bitmap, fg: Bitmap): Bitmap {
        val w = bg.width
        val h = bg.height
        // blurred background: tiny then back up, twice
        var small = Bitmap.createScaledBitmap(bg, (w / 24).coerceAtLeast(2), (h / 24).coerceAtLeast(2), true)
        small = Bitmap.createScaledBitmap(small, (w / 8).coerceAtLeast(2), (h / 8).coerceAtLeast(2), true)
        val blurred = Bitmap.createScaledBitmap(small, w, h, true)
        // dilated mask from the subject alpha
        val ms = Bitmap.createScaledBitmap(fg, (w / 16).coerceAtLeast(2), (h / 16).coerceAtLeast(2), true)
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mc = Canvas(mask)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        for (dx in -2..2) for (dy in -2..2) {
            mc.save(); mc.translate(dx * w / 70f, dy * h / 140f)
            mc.drawBitmap(ms, null, android.graphics.Rect(0, 0, w, h), p)
            mc.restore()
        }
        val out = bg.copy(Bitmap.Config.ARGB_8888, true)
        val layer = blurred.copy(Bitmap.Config.ARGB_8888, true)
        val lc = Canvas(layer)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        lc.drawBitmap(mask, 0f, 0f, p)
        p.xfermode = null
        Canvas(out).drawBitmap(layer, 0f, 0f, p)
        return out
    }
}
