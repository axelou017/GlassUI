package com.glassui.app

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.view.View

/** Launchable apps: list, icons, labels and launch with a scale-up animation. */
object Apps {
    class App(val cn: ComponentName, val label: String)

    private var cache: List<App>? = null
    private val icons = HashMap<ComponentName, Drawable?>()

    fun all(ctx: Context): List<App> {
        cache?.let { return it }
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val l = pm.queryIntentActivities(i, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .map { App(ComponentName(it.activityInfo.packageName, it.activityInfo.name), it.loadLabel(pm).toString()) }
            .sortedBy { it.label.lowercase() }
        cache = l
        return l
    }

    fun invalidate() {
        cache = null; icons.clear()
    }

    fun label(ctx: Context, cn: ComponentName): String = try {
        ctx.packageManager.getActivityInfo(cn, 0).loadLabel(ctx.packageManager).toString()
    } catch (_: Exception) {
        cn.packageName
    }

    fun icon(ctx: Context, cn: ComponentName): Drawable? = icons.getOrPut(cn) {
        try {
            ctx.packageManager.getActivityIcon(cn)
        } catch (_: Exception) {
            null
        }
    }

    /** Phone, messages, browser, camera... whatever is installed, as a first dock. */
    fun defaults(ctx: Context, n: Int): List<ComponentName> {
        val pm = ctx.packageManager
        val out = ArrayList<ComponentName>()
        fun add(i: Intent) {
            val r = pm.resolveActivity(i, 0)?.activityInfo ?: return
            if (r.packageName == "android") return
            val launch = pm.getLaunchIntentForPackage(r.packageName)?.component ?: return
            if (launch !in out) out.add(launch)
        }
        add(Intent(Intent.ACTION_DIAL))
        add(Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:")))
        add(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")))
        add(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        for (a in all(ctx)) {
            if (out.size >= n) break
            if (a.cn !in out) out.add(a.cn)
        }
        return out.take(n)
    }

    fun launch(ctx: Context, cn: ComponentName, from: View?) {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(cn)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = try {
            from?.let { ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle() }
        } catch (_: Exception) {
            null
        }
        try {
            ctx.startActivity(i, opts)
        } catch (_: Exception) {
            ctx.packageManager.getLaunchIntentForPackage(cn.packageName)?.let { startSafe(ctx, it) }
        }
    }
}
