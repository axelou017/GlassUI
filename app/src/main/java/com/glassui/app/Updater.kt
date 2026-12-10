package com.glassui.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update from the public GitHub repository: reads the latest release, downloads its APK
 * and installs it over the current app (same signature, so every setting is kept).
 * Release tags are "v<versionCode>", e.g. v3 = GlassUI 2.1.
 */
object Updater {
    const val REPO = "axelou017/GlassUI"
    const val PAGE = "https://github.com/$REPO/releases"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    const val AUTO = "upd_auto"
    private const val LAST_CHECK = "upd_last"
    private const val SKIPPED = "upd_skip"
    private const val SEEN_CODE = "upd_seen_code"
    private const val CACHE = "upd_cache"
    private const val SEEN_APP = "upd_seen_app"
    private const val NEW_CODE = "upd_new_code"
    private const val NEW_NAME = "upd_new_name"
    private const val NEW_NOTES = "upd_new_notes"

    class Release(val code: Long, val name: String, val notes: String, val url: String, val size: Long)

    enum class State { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, INSTALLING, ERROR }

    @Volatile
    var state = State.IDLE
        private set
    @Volatile
    var latest: Release? = null
        private set
    @Volatile
    var progress = 0f
        private set
    @Volatile
    var message = ""
        private set
    private val observers = LinkedHashSet<() -> Unit>()

    fun observe(f: () -> Unit) = observers.add(f)
    fun unobserve(f: () -> Unit) = observers.remove(f)

    private fun set(s: State, msg: String = message) {
        state = s; message = msg
        mainHandler.post { observers.toList().forEach { it() } }
    }

    fun currentCode(ctx: Context): Long = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
    } catch (_: Exception) {
        0L
    }

    fun currentName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    fun autoOn(ctx: Context) = Prefs.sp(ctx).getBoolean(AUTO, true)

    /** The process can die between a check and the user's tap: keep the found release on disk. */
    fun restore(ctx: Context) {
        if (state != State.IDLE || latest != null) return
        val raw = Prefs.sp(ctx).getString(CACHE, null) ?: return
        try {
            val j = JSONObject(raw)
            val rel = Release(j.getLong("code"), j.getString("name"), j.optString("notes"), j.getString("url"), j.optLong("size"))
            if (rel.code > currentCode(ctx)) {
                latest = rel; state = State.AVAILABLE; message = "${rel.name} disponible"
            } else Prefs.sp(ctx).edit().remove(CACHE).apply()
        } catch (_: Exception) {
            Prefs.sp(ctx).edit().remove(CACHE).apply()
        }
    }

    private fun cache(ctx: Context, rel: Release?) {
        val e = Prefs.sp(ctx).edit()
        if (rel == null) e.remove(CACHE) else e.putString(
            CACHE, JSONObject().put("code", rel.code).put("name", rel.name).put("notes", rel.notes)
                .put("url", rel.url).put("size", rel.size).toString()
        )
        e.apply()
    }

    /** Background check. [silent] = no "checking" state shown (auto checks). */
    fun check(ctx: Context, silent: Boolean = false, done: ((Release?) -> Unit)? = null) {
        if (state == State.CHECKING || state == State.DOWNLOADING || state == State.INSTALLING) return
        val app = ctx.applicationContext
        if (!silent) set(State.CHECKING, "Recherche…")
        Thread {
            var found: Release? = null
            try {
                val con = URL(API).openConnection() as HttpURLConnection
                con.connectTimeout = 8000; con.readTimeout = 8000
                con.setRequestProperty("Accept", "application/vnd.github+json")
                con.setRequestProperty("User-Agent", "GlassUI-Updater")
                val code = con.responseCode
                if (code == 404) {
                    Prefs.sp(app).edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
                    if (!silent || state == State.AVAILABLE) set(State.UP_TO_DATE, "Aucune version en ligne pour l'instant")
                    mainHandler.post { done?.invoke(null) }
                    return@Thread
                }
                if (code !in 200..299) throw IllegalStateException("GitHub $code")
                val j = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
                val tag = j.optString("tag_name")
                val rc = Regex("\\d+").findAll(tag).lastOrNull()?.value?.toLongOrNull() ?: 0L
                val assets = j.optJSONArray("assets")
                var url = ""
                var size = 0L
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        url = a.optString("browser_download_url"); size = a.optLong("size"); break
                    }
                }
                val rel = Release(rc, j.optString("name").ifBlank { tag }, j.optString("body"), url, size)
                Prefs.sp(app).edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
                if (rc > currentCode(app) && url.isNotEmpty()) {
                    found = rel; latest = rel; cache(app, rel)
                    set(State.AVAILABLE, "${rel.name} disponible")
                } else {
                    latest = null; cache(app, null)
                    if (!silent || state != State.IDLE) set(State.UP_TO_DATE, "GlassUI est à jour")
                }
            } catch (e: Exception) {
                if (!silent) set(State.ERROR, "Pas de connexion à GitHub")
            }
            val f = found
            mainHandler.post { done?.invoke(f) }
        }.start()
    }

    /** Auto check at most every 6 h; posts a notification when an update is out. */
    fun autoCheck(s: Context) {
        if (!autoOn(s)) return
        val last = Prefs.sp(s).getLong(LAST_CHECK, 0L)
        if (System.currentTimeMillis() - last < 6 * 3600_000L) return
        check(s, silent = true) { rel ->
            if (rel == null) return@check
            if (Prefs.sp(s).getLong(SKIPPED, 0L) == rel.code) return@check
            Prefs.sp(s).edit().putLong(SKIPPED, rel.code).apply() // one notification per version
            notify(s, "Mise à jour ${rel.name} ✨", "Touche pour l'installer, tes réglages sont gardés.", install = true)
        }
    }

    /** After an update: one notification per new version. */
    fun announceIfUpdated(s: Context) {
        val now = currentCode(s)
        val seen = Prefs.sp(s).getLong(SEEN_CODE, 0L)
        Prefs.sp(s).edit().putLong(SEEN_CODE, now).apply()
        if (seen in 1 until now) notify(s, "Mis à jour en ${currentName(s)} ✅", "Tout est prêt, rien à réactiver.", install = false)
    }

    private fun notify(ctx: Context, title: String, text: String, install: Boolean) {
        try {
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            nm.createNotificationChannel(android.app.NotificationChannel("updates", "Mises à jour", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val i = Intent(ctx, MainActivity::class.java).putExtra("install_update", install).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(ctx, if (install) 41 else 42, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = android.app.Notification.Builder(ctx, "updates")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title).setContentText(text)
                .setContentIntent(pi).setAutoCancel(true).build()
            nm.notify(7, n)
        } catch (_: Exception) {
        }
    }

    /**
     * Once per version, after an update (not after a fresh install): the release name and notes.
     * Notes come from the install-time copy, else from GitHub (updates started by an older build).
     */
    fun whatsNew(ctx: Context, done: (name: String, notes: String) -> Unit) {
        val app = ctx.applicationContext
        val sp = Prefs.sp(app)
        val code = currentCode(app)
        if (sp.getLong(SEEN_APP, 0L) >= code) return
        val updated = try {
            val pi = app.packageManager.getPackageInfo(app.packageName, 0)
            pi.lastUpdateTime > pi.firstInstallTime + 1000
        } catch (_: Exception) {
            false
        }
        sp.edit().putLong(SEEN_APP, code).apply()
        if (!updated) return
        val name = "GlassUI ${currentName(app)}"
        if (sp.getLong(NEW_CODE, 0L) == code) {
            val notes = sp.getString(NEW_NOTES, "").orEmpty()
            sp.edit().remove(NEW_CODE).remove(NEW_NAME).remove(NEW_NOTES).apply()
            if (notes.isNotBlank()) done(name, notes)
            return
        }
        Thread {
            try {
                val con = URL("https://api.github.com/repos/$REPO/releases/tags/v$code").openConnection() as HttpURLConnection
                con.connectTimeout = 8000; con.readTimeout = 8000
                con.setRequestProperty("Accept", "application/vnd.github+json")
                con.setRequestProperty("User-Agent", "GlassUI-Updater")
                if (con.responseCode in 200..299) {
                    val notes = JSONObject(con.inputStream.bufferedReader().use { it.readText() }).optString("body")
                    if (notes.isNotBlank()) mainHandler.post { done(name, notes) }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    fun cleanNotes(notes: String) = notes.replace("\r", "").replace(Regex("^#+\\s*", RegexOption.MULTILINE), "").trim().take(700)

    fun openApp(ctx: Context, install: Boolean) {
        startSafe(ctx, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("install_update", install))
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    /** Set when we sent the user to the "install unknown apps" screen: resume on return. */
    @Volatile
    var pendingInstall = false

    fun lastCheck(ctx: Context) = Prefs.sp(ctx).getLong(LAST_CHECK, 0L)

    fun askInstallPermission(ctx: Context) {
        pendingInstall = true
        startSafe(ctx, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Downloads the latest APK straight into an install session, then commits it. */
    fun install(ctx: Context) {
        val rel = latest ?: return
        if (state == State.DOWNLOADING || state == State.INSTALLING) return
        val app = ctx.applicationContext
        if (!canInstall(app)) {
            askInstallPermission(ctx); return
        }
        progress = 0f
        // remembered for the "what's new" card shown after the update
        Prefs.sp(app).edit().putLong(NEW_CODE, rel.code).putString(NEW_NAME, rel.name).putString(NEW_NOTES, rel.notes).apply()
        set(State.DOWNLOADING, "Téléchargement…")
        Thread {
            val pi = app.packageManager.packageInstaller
            var sessionId = -1
            try {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                if (rel.size > 0) params.setSize(rel.size)
                sessionId = pi.createSession(params)
                pi.openSession(sessionId).use { session ->
                    val con = URL(rel.url).openConnection() as HttpURLConnection
                    con.instanceFollowRedirects = true
                    con.connectTimeout = 10000; con.readTimeout = 20000
                    con.setRequestProperty("User-Agent", "GlassUI-Updater")
                    val total = if (con.contentLengthLong > 0) con.contentLengthLong else rel.size
                    con.inputStream.use { input ->
                        session.openWrite("base.apk", 0, if (total > 0) total else -1).use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastPush = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    progress = (done.toFloat() / total).coerceIn(0f, 1f)
                                    val now = System.currentTimeMillis()
                                    if (now - lastPush > 120) {
                                        lastPush = now; set(State.DOWNLOADING, "Téléchargement… ${(progress * 100).toInt()} %")
                                    }
                                }
                            }
                            session.fsync(out)
                        }
                    }
                    set(State.INSTALLING, "Installation…")
                    val cb = Intent(app, UpdateReceiver::class.java).setAction("com.glassui.app.UPDATE_STATUS")
                    val sender = PendingIntent.getBroadcast(app, 77, cb, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    session.commit(sender.intentSender)
                }
            } catch (e: Exception) {
                if (sessionId >= 0) try {
                    pi.abandonSession(sessionId)
                } catch (_: Exception) {
                }
                set(State.ERROR, "Échec du téléchargement, réessaie")
            }
        }.start()
    }

    internal fun onStatus(ctx: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    set(State.INSTALLING, "Confirme l'installation")
                    startSafe(ctx, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> set(State.UP_TO_DATE, "Installé ✅")
            PackageInstaller.STATUS_FAILURE_ABORTED -> set(State.AVAILABLE, "Installation annulée")
            else -> {
                val m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                set(State.ERROR, if (m.contains("signature", true) || m.contains("INCOMPATIBLE", true))
                    "Signature différente : réinstalle l'APK à la main une fois" else "Installation impossible ($m)")
            }
        }
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.onStatus(context, intent)
}
