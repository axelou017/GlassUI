package com.glassui.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.glassui.app.wallpaper.GlassWallpaperService
import com.glassui.app.wallpaper.Palettes
import com.glassui.app.wallpaper.WallpaperRenderer
import com.glassui.app.widgets.Widgets

class MainActivity : Activity() {
    private lateinit var steps: LinearLayout
    private lateinit var preview: PreviewView
    private val styleDots = ArrayList<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)

        val root = FrameLayout(this)
        preview = PreviewView(this)
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars())
            col.setPadding(dpi(16f), bars.top + dpi(12f), dpi(16f), bars.bottom + dpi(28f))
            ins
        }

        // ---- header over the live preview
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        // no title here: it collided with the lock screen date drawn by the live preview
        header.addView(View(this), LinearLayout.LayoutParams(1, (resources.displayMetrics.heightPixels * 0.36f).toInt() + dpi(22f)))
        col.addView(header, LinearLayout.LayoutParams(-1, -2))

        // ---- what's new (after an update)
        newsCard = whatsNewCard().also { it.visibility = View.GONE }
        col.addView(newsCard)

        // ---- lock screen editor (hero card)
        val hero = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val htx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        htx.addView(text(18f, c(0xFFFFFFFF), Fonts.bold, "Personnaliser l'écran verrouillé"))
        htx.addView(text(13f, c(0xB3FFFFFF), Fonts.regular, "Ta photo, polices (+ import), graisse, couleurs, styles verre, position au doigt…").apply { setPadding(0, dpi(4f), 0, 0) })
        hero.addView(htx, LinearLayout.LayoutParams(0, -2, 1f))
        hero.addView(text(26f, c(0xFF0A84FF), Fonts.semibold, "›"))
        val heroCard = card(hero)
        heroCard.setOnClickListener { startActivity(Intent(this, LockEditorActivity::class.java)) }
        col.addView(heroCard)

        // ---- updates
        col.addView(updateCard())

        // ---- setup
        col.addView(section("Configuration"))
        steps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(card(steps))

        // ---- wallpaper
        col.addView(section("Fond d'écran Liquid"))
        val wall = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dpi(4f), 0, dpi(10f)) }
        for ((i, p) in Palettes.all.withIndex()) {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val dot = View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(p.a, p.b, p.d)).apply { shape = GradientDrawable.OVAL }
                setOnClickListener {
                    Prefs.setStyle(this@MainActivity, i); refreshStyle()
                }
            }
            styleDots.add(dot)
            box.addView(dot, LinearLayout.LayoutParams(dpi(46f), dpi(46f)))
            box.addView(text(11.5f, c(0xCCFFFFFF), Fonts.medium, p.name).apply { setPadding(0, dpi(5f), 0, 0) })
            chips.addView(box, LinearLayout.LayoutParams(dpi(64f), -2))
        }
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
        wall.addView(hs)
        wall.addView(ChipRow(this, LockConfig.scenes.map { "Fond : $it" }, LockConfig.int(this, LockConfig.SCENE)) { LockConfig.setInt(this, LockConfig.SCENE, it) })
        wall.addView(toggle("Textes de l'écran verrouillé (heure Liquid Glass…)", Prefs.WALL_CLOCK))
        wall.addView(toggle("Effet profondeur (liquide devant l'heure)", Prefs.WALL_DEPTH))
        wall.addView(toggle("Ondulation au toucher", Prefs.WALL_TOUCH))
        wall.addView(button("Appliquer le fond d'écran") { applyWallpaper() })
        col.addView(card(wall))

        // ---- animations
        col.addView(section("Animations"))
        val an = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val demo = View(this).apply { background = GlassDrawable(dp(22f), 0x40FFFFFF, dp(1.1f)) }
        val demoBox = FrameLayout(this).apply { setPadding(0, dpi(8f), 0, dpi(8f)) }
        demoBox.addView(demo, FrameLayout.LayoutParams(-1, dpi(64f)))
        val play = {
            val fx = Motion.fx(this)
            android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Motion.dur(this@MainActivity, 640); interpolator = Motion.spring(this@MainActivity)
                addUpdateListener { Motion.applyFx(demo, it.animatedValue as Float, fx, dp(40f)) }
                start()
            }
            Unit
        }
        an.addView(Ui.label(this, "Style (partout : panneaux, Island, bannières, volume, tuiles)"))
        an.addView(ChipRow(this, Motion.presets.map { it.name }, Prefs.int(this, Prefs.ANIM)) { Prefs.setInt(this, Prefs.ANIM, it); play() })
        an.addView(Ui.label(this, "Effet d'apparition"))
        an.addView(ChipRow(this, Motion.effects, Prefs.int(this, Prefs.FX)) { Prefs.setInt(this, Prefs.FX, it); play() })
        an.addView(demoBox)
        an.addView(toggle("Apparition en cascade (tuiles, notifications)", Prefs.CASCADE))
        an.addView(Ui.label(this, "Déverrouillage"))
        an.addView(ChipRow(this, LockConfig.unlockFx, Prefs.int(this, Prefs.UNLOCK_FX)) { Prefs.setInt(this, Prefs.UNLOCK_FX, it) })
        demo.setOnClickListener { play() }
        col.addView(card(an))

        // ---- dynamic island
        col.addView(section("Dynamic Island"))
        val isl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        isl.addView(toggle("Dynamic Island", Prefs.ISLAND))
        isl.addView(toggle("Toujours visible", Prefs.ISLAND_ALWAYS))
        isl.addView(toggle("Notifications dans l'Island (au lieu des bannières)", Prefs.ISLAND_NOTIF))
        isl.addView(toggle("Couleur assortie à la pochette", Prefs.ISLAND_TINT))
        isl.addView(GSlider(this, "Hauteur (négatif = plus haut)", -10, 10, Prefs.int(this, Prefs.ISLAND_Y), { if (it > 0) "+$it dp" else "$it dp" }) { Prefs.setInt(this, Prefs.ISLAND_Y, it) })
        isl.addView(text(12.5f, c(0x99FFFFFF), Fonts.regular, "Glisse l'Island vers le bas pour l'ouvrir, vers le haut pour la fermer. Musique : glisse à gauche/droite pour changer de titre, fais glisser la barre de progression.").apply { setPadding(0, dpi(4f), 0, dpi(8f)); setLineSpacing(dp(2f), 1f) })
        isl.addView(button("Tester (recharge)") { Hub.service?.island?.flashCharging() ?: needService() })
        isl.addView(button("Tester une notif dans l'Island") { Hub.service?.showDemoIslandNotif() ?: needService() })
        col.addView(card(isl))

        // ---- features
        col.addView(section("Interface iOS"))
        val feats = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        feats.addView(toggle("Control Center (glisser en haut à droite)", Prefs.CC))
        feats.addView(toggle("Centre de notifications (en haut à gauche)", Prefs.NC))
        feats.addView(toggle("Bannières de notification en verre", Prefs.BANNERS))
        feats.addView(toggle("Curseur de volume iOS", Prefs.VOLUME))
        feats.addView(toggle("StandBy auto (en charge + paysage)", Prefs.STANDBY))
        feats.addView(toggle("Textes perso par-dessus l'écran verrouillé Samsung (si tu gardes le fond Samsung en verrouillage)", Prefs.LOCK_CLOCK))
        col.addView(card(feats))

        // ---- tests
        col.addView(section("Essayer"))
        val tests = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tests.addView(button("Tester une bannière") { Hub.service?.showDemoBanner() ?: needService() })
        tests.addView(button("Ouvrir le Control Center") { Hub.service?.panels?.open(PanelController.Kind.CC) ?: needService() })
        tests.addView(button("Lancer StandBy") { StandbyActivity.launch(this) })
        col.addView(card(tests))

        // ---- tips
        col.addView(section("Pour un rendu 100 % iOS"))
        col.addView(card(text(14f, c(0xE6FFFFFF), Fonts.regular,
            "• Pop-ups Samsung : Paramètres › Notifications › Style des notifications contextuelles › « Bref » ou désactivé, sinon tu auras deux bannières.\n\n" +
                    "• Horloge Samsung : dans LockStar, choisis un style d'horloge vide (ou le plus discret) pour ne garder que l'horloge Liquid Glass.\n\n" +
                    "• Si Android affiche « Paramètre restreint » en activant l'accessibilité : Infos sur l'appli GlassUI › ⋮ en haut à droite › « Autoriser les paramètres restreints », puis réessaie.\n\n" +
                    "• Wi-Fi / Bluetooth / Données / Avion du Control Center appuient sur les vraies tuiles du panneau One UI : garde-les sur la première page du panneau Samsung.\n\n" +
                    "• Volume : le curseur iOS règle le son des médias. En appel, le volume Samsung reprend la main."
        ).apply { setLineSpacing(dp(2f), 1f) }))

        refreshStyle()
        handleUpdateIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUpdateIntent(intent)
    }

    private fun handleUpdateIntent(i: Intent?) {
        if (i?.getBooleanExtra("install_update", false) != true) return
        i.removeExtra("install_update")
        if (Updater.latest != null) Updater.install(this) else Updater.check(this) { if (it != null) Updater.install(this) }
    }

    // ------------------------------------------------------------------ updates

    private lateinit var updTitle: TextView
    private lateinit var updSub: TextView
    private lateinit var updBtn: TextView
    private lateinit var updBar: View
    private lateinit var updNotes: TextView
    private val updObs: () -> Unit = { renderUpdate() }

    private fun updateCard(): View {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        updTitle = text(16f, c(0xFFFFFFFF), Fonts.semibold, "")
        updSub = text(13f, c(0xB3FFFFFF), Fonts.regular, "").apply { setPadding(0, dpi(3f), 0, 0) }
        txt.addView(updTitle); txt.addView(updSub)
        row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        updBtn = Ui.pill(this, "Vérifier") { onUpdateButton() }
        row.addView(updBtn)
        v.addView(row)
        val track = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(3f); setColor(c(0x26FFFFFF)) }
        }
        updBar = View(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3f); setColor(c(0xFF0A84FF)) } }
        track.addView(updBar, FrameLayout.LayoutParams(0, -1))
        v.addView(track, LinearLayout.LayoutParams(-1, dpi(5f)).apply { topMargin = dpi(10f) })
        updNotes = text(13f, c(0xCCFFFFFF), Fonts.regular, "").apply { setPadding(0, dpi(8f), 0, 0); setLineSpacing(dp(2f), 1f) }
        v.addView(updNotes)
        v.addView(Ui.toggle(this, "Vérifier les mises à jour automatiquement", Updater.autoOn(this)) {
            Prefs.sp(this).edit().putBoolean(Updater.AUTO, it).apply()
        })
        return card(v)
    }

    private lateinit var newsCard: View
    private lateinit var newsTitle: TextView
    private lateinit var newsBody: TextView

    private fun whatsNewCard(): View {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        txt.addView(text(12f, c(0xFF0A84FF), Fonts.semibold, "NOUVEAUTÉS"))
        newsTitle = text(18f, c(0xFFFFFFFF), Fonts.bold, "").apply { setPadding(0, dpi(2f), 0, 0) }
        txt.addView(newsTitle)
        row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Ui.pill(this, "OK") {
            newsCard.animate().alpha(0f).translationY(-dp(12f)).setDuration(220).withEndAction { newsCard.visibility = View.GONE }.start()
        })
        v.addView(row)
        newsBody = text(14f, c(0xD9FFFFFF), Fonts.regular, "").apply { setPadding(0, dpi(10f), 0, 0); setLineSpacing(dp(3f), 1f) }
        v.addView(newsBody)
        return card(v)
    }

    private fun showWhatsNew(name: String, notes: String) {
        if (isFinishing || isDestroyed) return
        newsTitle.text = name
        newsBody.text = Updater.cleanNotes(notes)
        newsCard.visibility = View.VISIBLE
        newsCard.alpha = 0f; newsCard.translationY = dp(16f)
        newsCard.animate().alpha(1f).translationY(0f).setInterpolator(Motion.spring(this)).setDuration(Motion.dur(this, 560)).start()
    }

    private fun onUpdateButton() {
        when (Updater.state) {
            Updater.State.AVAILABLE, Updater.State.ERROR -> if (Updater.latest != null) {
                Updater.install(this)
            } else Updater.check(this)
            Updater.State.DOWNLOADING, Updater.State.INSTALLING, Updater.State.CHECKING -> {}
            else -> Updater.check(this)
        }
    }

    private fun renderUpdate() {
        if (!::updTitle.isInitialized) return
        val st = Updater.state
        val rel = Updater.latest
        updTitle.text = when (st) {
            Updater.State.AVAILABLE -> "${rel?.name ?: "Nouvelle version"} disponible ✨"
            Updater.State.DOWNLOADING, Updater.State.INSTALLING -> "Mise à jour en cours"
            else -> "GlassUI ${Updater.currentName(this)}"
        }
        updSub.text = when (st) {
            Updater.State.IDLE -> "Mises à jour depuis GitHub, sans réinstaller"
            Updater.State.AVAILABLE -> if (Updater.canInstall(this)) "Tes réglages sont gardés" else "Autorise GlassUI à installer des applis (1 fois)"
            else -> Updater.message
        }
        updBtn.text = when (st) {
            Updater.State.AVAILABLE -> "Installer"
            Updater.State.CHECKING -> "…"
            Updater.State.DOWNLOADING -> "${(Updater.progress * 100).toInt()} %"
            Updater.State.INSTALLING -> "…"
            Updater.State.ERROR -> if (rel != null) "Réessayer" else "Vérifier"
            else -> "Vérifier"
        }
        (updBtn.background as? GradientDrawable)?.setColor(c(if (st == Updater.State.AVAILABLE) 0xFF0A84FF else 0x33FFFFFF))
        val showBar = st == Updater.State.DOWNLOADING || st == Updater.State.INSTALLING
        (updBar.parent as View).visibility = if (showBar) View.VISIBLE else View.GONE
        val tw = (updBar.parent as View).width
        updBar.layoutParams = updBar.layoutParams.apply { width = if (st == Updater.State.INSTALLING) tw else (tw * Updater.progress).toInt() }
        updBar.requestLayout()
        val notes = rel?.notes?.trim().orEmpty()
        updNotes.visibility = if (st == Updater.State.AVAILABLE && notes.isNotEmpty()) View.VISIBLE else View.GONE
        updNotes.text = Updater.cleanNotes(notes)
    }

    override fun onResume() {
        super.onResume()
        LockWatch.init(this)
        Updater.observe(updObs)
        Updater.restore(this)
        renderUpdate()
        Updater.whatsNew(this) { name, notes -> showWhatsNew(name, notes) }
        // came back from the "install unknown apps" screen: continue the update
        if (Updater.pendingInstall && Updater.canInstall(this) && Updater.latest != null) {
            Updater.pendingInstall = false; Updater.install(this)
        } else if (Updater.state == Updater.State.IDLE && Updater.autoOn(this) &&
            System.currentTimeMillis() - Updater.lastCheck(this) > 30 * 60_000L
        ) Updater.check(this, silent = true)
        refreshSteps()
        preview.start()
        Widgets.updateAll(this)
    }

    override fun onPause() {
        Updater.unobserve(updObs)
        preview.stop()
        super.onPause()
    }

    private fun needService() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun refreshStyle() {
        val s = Prefs.style(this)
        for ((i, d) in styleDots.withIndex()) {
            d.foreground = if (i == s) GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setStroke(dpi(3f), c(0xFFFFFFFF))
            } else null
        }
        preview.setStyle(s)
    }

    private fun applyWallpaper() {
        val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, GlassWallpaperService::class.java))
        if (!startSafe(this, i, Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))) {
            startSafe(this, Intent(Intent.ACTION_SET_WALLPAPER))
        }
    }

    private fun a11yOn(): Boolean {
        if (Hub.service != null) return true
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return list.contains(ComponentName(this, GlassService::class.java).flattenToString())
    }

    private fun notifOn(): Boolean =
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(this, NotifListener::class.java))

    private fun wallOn(): Boolean = try {
        WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName
    } catch (_: Exception) {
        false
    }

    private fun wallLockOn(): Boolean = try {
        WallpaperManager.getInstance(this).getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.packageName == packageName
    } catch (_: Exception) {
        false
    }

    private fun refreshSteps() {
        steps.removeAllViews()
        steps.addView(step("Service d'accessibilité", "Control Center, Island, bannières, volume", a11yOn()) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        steps.addView(step("Accès aux notifications", "Notifications, musique, Ne pas déranger", notifOn()) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        steps.addView(step("Modifier les paramètres système", "Luminosité et verrouillage de rotation", Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        })
        val wl = wallOn()
        steps.addView(step("Fond d'écran Liquid", if (wl && !wallLockOn()) "Actif sur l'accueil (choisis aussi l'écran verrouillé)" else "Horloge verre + effet au déverrouillage", wl) { applyWallpaper() })
        val loc = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        steps.addView(step("Position (widget Météo)", "Optionnel", loc) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        })
        val cal = checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        steps.addView(step("Agenda (widget Calendrier)", "Optionnel", cal) {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 2)
        })
        steps.addView(step("Paramètres restreints", "À faire si l'accessibilité est grisée", a11yOn()) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshSteps()
        if (requestCode == 1) Widgets.fetchWeather(this) {}
        Widgets.updateAll(this)
    }

    // ------------------------------------------------------------------ small UI kit

    private fun section(t: String) = text(13f, c(0x99FFFFFF), Fonts.semibold, t.uppercase()).apply {
        setPadding(dpi(14f), dpi(22f), 0, dpi(8f))
        letterSpacing = 0.04f
    }

    private fun card(v: View): View {
        val f = FrameLayout(this)
        f.background = GlassDrawable(dp(26f), 0x33000000 or 0x1A202020, dp(1.1f), rimStrength = 0.8f)
        f.setPadding(dpi(16f), dpi(12f), dpi(16f), dpi(12f))
        f.addView(v, FrameLayout.LayoutParams(-1, -2))
        return f
    }

    private fun toggle(label: String, key: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(8f), 0, dpi(8f))
        }
        row.addView(text(15f, c(0xFFFFFFFF), Fonts.regular, label).apply { setLineSpacing(dp(1f), 1f) }, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this)
        sw.isChecked = Prefs.on(this, key)
        sw.setOnCheckedChangeListener { _, b -> Prefs.set(this, key, b) }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        return row
    }

    private fun button(label: String, f: () -> Unit): View {
        val t = text(15.5f, c(0xFF0A84FF), Fonts.semibold, label)
        t.setPadding(0, dpi(12f), 0, dpi(12f))
        t.setOnClickListener { f() }
        return t
    }

    private fun step(title: String, sub: String, ok: Boolean, f: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(9f), 0, dpi(9f))
        }
        val dot = TextView(this).apply {
            text = if (ok) "✓" else ""
            gravity = Gravity.CENTER
            setTextColor(c(0xFFFFFFFF)); textSize = 13f; typeface = Fonts.bold
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (ok) setColor(c(0xFF30D158)) else setStroke(dpi(2f), c(0x80FFFFFF))
            }
        }
        row.addView(dot, LinearLayout.LayoutParams(dpi(24f), dpi(24f)).apply { rightMargin = dpi(12f) })
        val colv = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        colv.addView(text(15f, c(0xFFFFFFFF), Fonts.medium, title))
        colv.addView(text(12.5f, c(0x99FFFFFF), Fonts.regular, sub).apply {
            setPadding(0, dpi(2f), 0, 0); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(colv, LinearLayout.LayoutParams(0, -2, 1f))
        if (!ok) row.addView(text(14f, c(0xFF0A84FF), Fonts.semibold, "Activer"))
        row.setOnClickListener { f() }
        return row
    }
}

@Suppress("unused")
private fun ViewGroup.unused() = Unit
