package com.glassui.app

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File

/** Records the last crash (any part of GlassUI) so it can be shown and copied from the app. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                val head = "GlassUI ${Updater.currentName(this)} (${Updater.currentCode(this)}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\nThread: ${t.name}\n\n"
                crashFile(this).writeText(head + sw.toString().take(12000))
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
        // Safety net: an error on the main thread is recorded and the loop goes on, so one broken
        // feature does not take the dock, keyboard and wallpaper down with it (same process).
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            var burst = 0
            var since = 0L
            while (true) {
                try {
                    android.os.Looper.loop()
                } catch (e: Throwable) {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - since > 3000) { since = now; burst = 0 }
                    if (++burst > 25) throw e // stuck in an error loop: let it crash for real
                    val top = e.stackTrace.firstOrNull { it.className.startsWith("com.glassui") }
                    report("main:" + (top?.let { "${it.fileName}:${it.lineNumber}" } ?: e.javaClass.simpleName), e)
                }
            }
        }
    }

    companion object {
        var instance: App? = null
        private val reported = HashSet<String>()

        /** A caught error: logged once per place, the feature keeps running. */
        fun report(where: String, e: Throwable) {
            android.util.Log.e("GlassUI", "error in $where", e)
            val ctx = instance ?: return
            synchronized(reported) { if (!reported.add(where)) return }
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                val head = "GlassUI ${Updater.currentName(ctx)} (${Updater.currentCode(ctx)}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\nErreur évitée dans : $where\n\n"
                crashFile(ctx).writeText(head + sw.toString().take(12000))
            } catch (_: Throwable) {
            }
        }

        fun crashFile(ctx: Context) = File(ctx.filesDir, "last_crash.txt")
        fun lastCrash(ctx: Context): String? = crashFile(ctx).takeIf { it.exists() }?.readText()
        fun clearCrash(ctx: Context) {
            crashFile(ctx).delete()
        }
    }
}

/** Runs [block]; an error is reported instead of crashing the whole app (dock, keyboard, wallpaper share one process). */
inline fun <T> guard(where: String, fallback: T, block: () -> T): T = try {
    block()
} catch (e: Throwable) {
    App.report(where, e); fallback
}

inline fun guard(where: String, block: () -> Unit) = guard(where, Unit, block)
