package com.glassui.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.glassui.app.ime.GlassKeyboard
import com.glassui.app.ime.KbCfg
import com.glassui.app.wallpaper.GlassWallpaperService
import com.glassui.app.wallpaper.WallCfg
import com.glassui.app.wallpaper.WallSetup
import com.glassui.app.widgets.Widgets

class MainActivity : Activity() {
    private lateinit var host: FrameLayout
    private val stack = ArrayList<String>()
    private val ui by lazy { OneUi(this) }
    private var topInset = 0
    private var bottomInset = 0
    private var onResumePage: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        T.init(this)
        // make sure every feature registered its defaults
        DockCfg.ON; WallCfg.DEPTH; KbCfg.LAYOUT
        window.setDecorFitsSystemWindows(false)
        window.decorView.setBackgroundColor(T.bg)
        window.statusBarColor = 0; window.navigationBarColor = 0
        if (!T.dark) window.insetsController?.setSystemBarsAppearance(
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        )
        host = FrameLayout(this)
        setContentView(host)
        host.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
            if (b.top != topInset || b.bottom != bottomInset) {
                topInset = b.top; bottomInset = b.bottom
                if (stack.isNotEmpty()) show(stack.last(), anim = 0)
            }
            ins
        }
        push("home", anim = 0)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        i.getStringExtra("page")?.let { i.removeExtra("page"); if (stack.lastOrNull() != it) push(it) }
        if (i.getBooleanExtra("install_update", false)) {
            i.removeExtra("install_update")
            if (stack.lastOrNull() != "update") push("update")
            if (Updater.latest != null) Updater.install(this) else Updater.check(this) { if (it != null) Updater.install(this) }
        }
    }

    // ------------------------------------------------------------------ navigation

    private fun push(id: String, anim: Int = 1) {
        stack.add(id); show(id, anim)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (stack.size > 1) {
            stack.removeAt(stack.size - 1); show(stack.last(), anim = -1)
        } else super.onBackPressed()
    }

    private fun show(id: String, anim: Int) {
        val old = if (host.childCount > 0) host.getChildAt(host.childCount - 1) else null
        val v = try {
            page(id)
        } catch (e: Throwable) {
            App.report("page.$id", e)
            if (id == "home") throw e
            stack.remove(id); page(stack.lastOrNull() ?: "home")
        }
        host.addView(v, FrameLayout.LayoutParams(-1, -1))
        if (old != null) {
            if (anim == 0) host.removeView(old) else {
                val w = host.width.toFloat().coerceAtLeast(1f)
                v.translationX = w * 0.25f * anim; v.alpha = 0f
                v.animate().translationX(0f).alpha(1f).setDuration(320).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
                old.animate().translationX(-w * 0.12f * anim).alpha(0f).setDuration(260).withEndAction { host.removeView(old) }.start()
            }
        }
    }

    /** One UI page: big title that collapses into a small toolbar title while scrolling. */
    private fun scaffold(title: String, subtitle: String? = null, back: Boolean = true, build: (LinearLayout) -> Unit): View {
        val root = FrameLayout(this)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.setPadding(dpi(12f), 0, dpi(12f), bottomInset + dpi(30f))
        scroll.addView(col)
        val screenH = resources.displayMetrics.heightPixels
        val headH = (screenH * 0.33f).toInt()
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val big = text(34f, T.text, Fonts.regular, title).apply { gravity = Gravity.CENTER; setPadding(dpi(20f), 0, dpi(20f), 0) }
        head.addView(big)
        if (subtitle != null) head.addView(text(14.5f, T.sub, Fonts.regular, subtitle).apply { gravity = Gravity.CENTER; setPadding(dpi(24f), dpi(10f), dpi(24f), 0) })
        col.addView(head, LinearLayout.LayoutParams(-1, headH))
        build(col)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        // toolbar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(8f), topInset, dpi(16f), 0)
            setBackgroundColor(T.bg)
        }
        val small = text(20f, T.text, Fonts.semibold, title).apply { alpha = 0f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        if (back) {
            val b = text(26f, T.text, Fonts.regular, "‹").apply {
                gravity = Gravity.CENTER
                setOnClickListener { onBackPressed() }
            }
            bar.addView(b, LinearLayout.LayoutParams(dpi(48f), dpi(56f)))
        } else bar.addView(View(this), LinearLayout.LayoutParams(dpi(16f), 1))
        bar.addView(small, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bar, FrameLayout.LayoutParams(-1, topInset + dpi(56f)))
        bar.background.alpha = 0
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            val f = clamp01(y / (headH * 0.55f))
            big.alpha = 1f - f
            big.translationY = y * 0.35f
            small.alpha = clamp01((y - headH * 0.45f) / (headH * 0.2f))
            bar.background.alpha = (clamp01((y - headH * 0.6f) / (headH * 0.3f)) * 255).toInt()
        }
        return root
    }

    private fun page(id: String): View {
        onResumePage = null
        return when (id) {
            "wallpaper" -> wallpaperPage()
            "clock" -> clockPage()
            "dock" -> dockPage()
            "dock_apps" -> appsPicker("Apps du dock", DockCfg.APPS, 7) { DockCfg.apps(this) }
            "keyboard" -> keyboardPage()
            "volume" -> volumePage()
            "features" -> featuresPage()
            "sidebar_apps" -> appsPicker("Apps de la barre latérale", Prefs.SB_APPS, 10) { Prefs.list(this, Prefs.SB_APPS).mapNotNull { ComponentName.unflattenFromString(it) }.ifEmpty { Apps.defaults(this, 6) } }
            "goodlock" -> goodLockPage()
            "motion" -> motionPage()
            "perms" -> permsPage()
            "update" -> updatePage()
            "about" -> aboutPage()
            else -> homePage()
        }
    }

    // ------------------------------------------------------------------ home

    private fun homePage() = scaffold("GlassUI", "Version ${Updater.currentName(this)}", back = false) { col ->
        App.lastCrash(this)?.let { col.addView(crashCard(it)) }
        val news = whatsNewCard(); col.addView(news)
        col.addView(updateBanner())
        col.addView(ui.group(
            ui.row("Fond d'écran et profondeur", "Photo détourée, effet 3D en inclinant, parallaxe", Glyph.IMAGE, c(0xFFFF5E8A)) { push("wallpaper") },
            ui.row("Horloge et widgets", "Écran verrouillé, animation vers l'accueil", Glyph.CLOCK, c(0xFF8E6BFF)) { push("clock") }
        ))
        col.addView(ui.group(
            ui.row("Dock animé", if (Prefs.on(this, DockCfg.ON)) "Activé" else "Désactivé", Glyph.DOCK, c(0xFF3E91FF), accentSummary = Prefs.on(this, DockCfg.ON)) { push("dock") },
            ui.row("Clavier GlassUI", "Style iOS, fonctions Gboard, couleurs et flou", Glyph.KEYBOARD, c(0xFF5D6B84)) { push("keyboard") },
            ui.row("Curseur de volume", if (Prefs.on(this, Prefs.VOLUME)) "Activé" else "Désactivé", Glyph.VOLUME, c(0xFFFF9F0A), accentSummary = Prefs.on(this, Prefs.VOLUME)) { push("volume") }
        ))
        col.addView(ui.group(
            ui.row("Fonctions avancées", "Toucher le dos, barre latérale, retourner pour silence", Glyph.TAP, c(0xFF30C26A)) { push("features") },
            ui.row("Animations", Motion.presets[Prefs.int(this, Prefs.ANIM).coerceIn(0, Motion.presets.size - 1)].name, Glyph.MOTION, c(0xFF5856D6)) { push("motion") },
            ui.row("Good Lock", "Modules Samsung qui vont avec GlassUI", Glyph.GOODLOCK, c(0xFF17B8A6)) { push("goodlock") }
        ))
        col.addView(ui.group(
            ui.row("Autorisations", permSummary(), Glyph.SHIELD, c(0xFFFF453A), accentSummary = !allPerms()) { push("perms") },
            ui.row("Mise à jour de GlassUI", if (Updater.state == Updater.State.AVAILABLE) "${Updater.latest?.name} disponible" else "Depuis GitHub, sans réinstaller", Glyph.UPDATE, c(0xFF3E91FF),
                accentSummary = Updater.state == Updater.State.AVAILABLE) { push("update") },
            ui.row("À propos de GlassUI", "Version ${Updater.currentName(this)}", Glyph.INFO, c(0xFF8E8E93)) { push("about") }
        ))
        onResumePage = { Updater.whatsNew(this) { name, notes -> showWhatsNew(news, name, notes) } }
    }

    private fun crashCard(log: String): View {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(22f), dpi(18f), dpi(22f), dpi(18f)) }
        v.addView(text(12.5f, 0xFFFF453A.toInt(), Fonts.semibold, "GLASSUI A PLANTÉ"))
        v.addView(text(14.5f, T.sub, Fonts.regular, "Copie le rapport et envoie-le pour qu'on corrige.").apply { setPadding(0, dpi(6f), 0, dpi(8f)) })
        v.addView(text(11f, T.sub, android.graphics.Typeface.MONOSPACE, log.lines().take(8).joinToString("\n")).apply { maxLines = 8 })
        val card = ui.card(v)
        v.addView(ui.button("Copier le rapport", primary = true) {
            getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("GlassUI crash", log))
            android.widget.Toast.makeText(this, "Rapport copié", android.widget.Toast.LENGTH_SHORT).show()
        })
        v.addView(ui.button("Effacer") { App.clearCrash(this); card.visibility = View.GONE })
        return card
    }

    private fun updateBanner(): View {
        val v = ui.row("Mise à jour disponible", Updater.latest?.name ?: "", Glyph.UPDATE, c(0xFF3E91FF), accentSummary = true, end = ui.chevron()) { push("update") }
        val card = ui.card(v)
        card.visibility = if (Updater.state == Updater.State.AVAILABLE) View.VISIBLE else View.GONE
        return card
    }

    private fun whatsNewCard(): View {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(22f), dpi(18f), dpi(22f), dpi(18f)) }
        v.addView(text(12.5f, T.accent, Fonts.semibold, "NOUVEAUTÉS"))
        v.addView(text(19f, T.text, Fonts.semibold, "").apply { setPadding(0, dpi(4f), 0, 0); tag = "title" })
        v.addView(text(14.5f, T.sub, Fonts.regular, "").apply { setPadding(0, dpi(10f), 0, dpi(4f)); setLineSpacing(dp(3f), 1f); tag = "body" })
        val card = ui.card(v)
        v.addView(ui.button("OK") {
            card.animate().alpha(0f).translationY(-dp(12f)).setDuration(220).withEndAction { card.visibility = View.GONE }.start()
        }.apply { (layoutParams as LinearLayout.LayoutParams).apply { bottomMargin = 0; topMargin = dpi(6f) } })
        card.visibility = View.GONE
        return card
    }

    private fun showWhatsNew(card: View, name: String, notes: String) {
        if (isFinishing || isDestroyed) return
        card.findViewWithTag<TextView>("title")?.text = name
        card.findViewWithTag<TextView>("body")?.text = Updater.cleanNotes(notes)
        card.visibility = View.VISIBLE
        card.alpha = 0f; card.translationY = dp(16f)
        card.animate().alpha(1f).translationY(0f).setInterpolator(Motion.spring(this)).setDuration(Motion.dur(this, 560)).start()
    }

    // ------------------------------------------------------------------ wallpaper

    private val pickPhoto = 11
    private val pickFont = 12
    private var status: TextView? = null

    private fun wallpaperPage() = scaffold("Fond d'écran et profondeur", "Touche l'aperçu pour voir l'animation de déverrouillage. Incline le téléphone.") { col ->
        val pv = DepthPreview(this)
        col.addView(pv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(14f) })
        val st = text(14f, T.accent, Fonts.medium, "").apply { gravity = Gravity.CENTER; setPadding(dpi(20f), 0, dpi(20f), dpi(12f)); visibility = View.GONE }
        status = st
        col.addView(st)
        col.addView(ui.button("Choisir une photo", primary = true) {
            startActivityForResult(Intent(Intent.ACTION_PICK).setType("image/*"), pickPhoto)
        })
        col.addView(ui.group(
            ui.row("Détourer le sujet", if (WallCfg.fgFile(this).exists()) "Sujet détouré ✓ — touche pour recommencer" else "Personne, animal, objet… passe devant l'heure", accentSummary = WallCfg.fgFile(this).exists()) {
                WallSetup.recut(this, { setStatus(it) }) { ok, msg -> setStatus(msg, ok); if (ok) refresh() }
            },
            ui.row("Retirer le détourage") { WallSetup.removeCutout(this); refresh() },
            ui.row("Retirer la photo", "Revient au dégradé GlassUI") { WallSetup.removePhoto(this); refresh() }
        ))
        col.addView(ui.header("Effets"))
        col.addView(ui.group(
            ui.pref("Effet profondeur", WallCfg.DEPTH, "Le sujet passe devant l'heure (iOS)"),
            ui.pref("Scène spatiale (inclinaison 3D)", WallCfg.TILT, "Le fond bouge quand tu inclines le téléphone (iOS 26)"),
            ui.slider("Intensité de l'inclinaison", WallCfg.TILT_AMT, 0, 100, { "$it %" }),
            ui.pref("Relief du sujet", WallCfg.SPATIAL, "Le sujet bouge plus que le fond : vrai effet 3D"),
            ui.pref("Parallaxe entre les pages", WallCfg.SCROLL, "Le fond glisse quand tu changes de page d'accueil"),
            ui.pref("Zoom au déverrouillage", WallCfg.UNLOCK_ZOOM)
        ))
        col.addView(ui.header("Image"))
        col.addView(ui.group(
            ui.slider("Cadrage vertical", WallCfg.FOCUS_Y, 0, 100, { "$it %" }),
            ui.slider("Assombrir", WallCfg.DIM, 0, 70, { "$it %" }),
            ui.slider("Flou sur l'accueil", WallCfg.HOME_BLUR, 0, 30, { if (it == 0) "Aucun" else "$it" })
        ))
        col.addView(ui.button("Appliquer le fond d'écran", primary = true) { applyWallpaper() })
        col.addView(ui.note("Choisis « Écrans d'accueil et de verrouillage » quand Samsung le demande. Pour ne voir que l'horloge GlassUI, choisis l'horloge la plus discrète dans les réglages de l'écran verrouillé Samsung (ou dans LockStar)."))
    }

    private fun setStatus(msg: String, ok: Boolean = true) {
        status?.let {
            it.visibility = View.VISIBLE; it.text = msg; it.setTextColor(if (ok) T.accent else c(0xFFFF453A))
        }
    }

    private fun refresh() {
        if (stack.isNotEmpty()) show(stack.last(), anim = 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            pickPhoto -> WallSetup.importPhoto(this, uri, cutout = true, { setStatus(it) }) { ok, msg -> refresh(); later(350) { setStatus(msg, ok) } }
            pickFont -> {
                try {
                    contentResolver.openInputStream(uri)?.use { inp -> WallCfg.fontFile(this).outputStream().use { inp.copyTo(it) } }
                    android.graphics.Typeface.createFromFile(WallCfg.fontFile(this))
                    Prefs.setInt(this, WallCfg.FONT, WallCfg.fonts.size - 1)
                    Prefs.setInt(this, WallCfg.VER, Prefs.int(this, WallCfg.VER) + 1)
                    refresh()
                } catch (_: Exception) {
                    Toast.makeText(this, "Police illisible (TTF ou OTF)", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun applyWallpaper() {
        val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, GlassWallpaperService::class.java))
        if (!startSafe(this, i, Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))) startSafe(this, Intent(Intent.ACTION_SET_WALLPAPER))
    }

    private fun wallOn(): Boolean = try {
        WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName
    } catch (_: Exception) {
        false
    }

    // ------------------------------------------------------------------ clock & widgets

    private val textColors = listOf(0xFFFFFFFF, 0xFFFFF4D6, 0xFFFFD60A, 0xFFFF9F0A, 0xFFFF6B8B, 0xFFBF5AF2, 0xFF64D2FF, 0xFF30D158, 0xFF1C1C1E).map { it.toInt() }

    private fun clockPage() = scaffold("Horloge et widgets", "Touche l'aperçu : l'heure quitte l'écran verrouillé et se pose sur l'accueil.") { col ->
        val pv = DepthPreview(this)
        col.addView(pv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(14f) })
        col.addView(ui.mainSwitch(WallCfg.CLOCK))
        col.addView(ui.header("Style"))
        col.addView(ui.group(
            ui.chips("Police", WallCfg.fonts.map { it.first }, WallCfg.FONT) { if (it == WallCfg.fonts.size - 1 && !WallCfg.fontFile(this).exists()) importFont() },
            ui.row("Importer une police", "Fichier TTF / OTF") { importFont() },
            ui.slider("Graisse", WallCfg.WEIGHT, 100, 900, { "$it" }, step = 100),
            ui.slider("Taille", WallCfg.SIZE, 60, 170, { "$it %" }),
            ui.pref("Texte Liquid Glass", WallCfg.GLASS, "Chiffres en verre transparent"),
            ui.color("Couleur", WallCfg.COLOR, textColors)
        ))
        col.addView(ui.header("Écran verrouillé"))
        col.addView(ui.group(
            ui.slider("Hauteur de l'heure", WallCfg.LOCK_Y, 4, 45, { "$it %" }),
            ui.pref("Date", WallCfg.DATE),
            ui.pref("Widget batterie", WallCfg.W_BATTERY),
            ui.pref("Widget météo", WallCfg.W_WEATHER, "Autorise la position pour la météo") { if (it) askLocation() },
            ui.pref("Widget prochaine alarme", WallCfg.W_ALARM)
        ))
        col.addView(ui.header("Sur l'accueil après déverrouillage"))
        col.addView(ui.group(
            ui.chips("Emplacement", WallCfg.homePos, WallCfg.HOME),
            ui.slider("Hauteur", WallCfg.HOME_Y, 0, 70, { "$it %" }),
            ui.slider("Taille sur l'accueil", WallCfg.HOME_SIZE, 20, 100, { "$it %" }),
            ui.pref("Widgets sur l'accueil", WallCfg.HOME_WIDGETS),
            ui.chips("Animation", WallCfg.anims, WallCfg.ANIM),
            ui.slider("Durée", WallCfg.ANIM_MS, 250, 2000, { "$it ms" }, step = 50)
        ))
        col.addView(ui.button("Tester l'animation") { pv.toggle() })
        col.addView(ui.note("Laisse un emplacement libre sur ta page d'accueil Samsung là où l'horloge se pose. Le fond d'écran GlassUI doit être appliqué (page Fond d'écran)."))
    }

    private fun importFont() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), pickFont)
    }

    private fun askLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        else Widgets.fetchWeather(this) {}
    }

    // ------------------------------------------------------------------ dock

    private fun dockPage() = scaffold("Dock animé", "Fais glisser le doigt sur l'aperçu.") { col ->
        val pv = DockPreview(this)
        col.addView(ui.card(pv))
        val rebuild: (Any) -> Unit = { pv.rebuild() }
        col.addView(ui.mainSwitch(DockCfg.ON) { if (it && Hub.service == null) needService() })
        col.addView(ui.group(
            ui.row("Apps du dock", DockCfg.apps(this).joinToString(", ") { Apps.label(this, it) }, end = ui.chevron()) { push("dock_apps") }
        ))
        col.addView(ui.header("Style"))
        col.addView(ui.group(
            ui.block(ChipRow(this, DockCfg.styles.map { it.name }, -1) { i ->
                val s = DockCfg.styles[i]
                Prefs.sp(this).edit().putInt(DockCfg.COLOR, s.color).putInt(DockCfg.BLUR, s.blur).putBoolean(DockCfg.RIM, s.rim).putInt(DockCfg.RADIUS, s.radius).apply()
                refresh()
            }, title = "Préréglages"),
            ui.color("Couleur du verre", DockCfg.COLOR, listOf(0x26FFFFFF, 0x59101012, 0x66FFFFFF, 0x4D0A84FF, 0x4DFF2D95, 0x4D30D158, 0xE6000000.toInt())) { pv.rebuild() },
            ui.slider("Flou", DockCfg.BLUR, 0, 60, after = rebuild),
            ui.slider("Arrondi", DockCfg.RADIUS, 0, 40, { "$it dp" }, after = rebuild),
            ui.pref("Reflet sur les bords", DockCfg.RIM) { pv.rebuild() },
            ui.pref("Pleine largeur", DockCfg.FULL) { pv.rebuild() }
        ))
        col.addView(ui.header("Icônes"))
        col.addView(ui.group(
            ui.slider("Taille des icônes", DockCfg.ICON, 40, 72, { "$it dp" }, after = rebuild),
            ui.slider("Espacement", DockCfg.GAP, 0, 32, { "$it dp" }, after = rebuild),
            ui.slider("Marge intérieure", DockCfg.PAD, 4, 28, { "$it dp" }, after = rebuild),
            ui.chips("Forme", DockCfg.shapes, DockCfg.SHAPE) { pv.rebuild() },
            ui.pref("Noms des apps", DockCfg.LABELS) { pv.rebuild() }
        ))
        col.addView(ui.header("Animations"))
        col.addView(ui.group(
            ui.slider("Grossissement au survol", DockCfg.MAG, 0, 100, { if (it == 0) "Aucun" else "$it %" }, after = rebuild),
            ui.pref("Écarter les voisines", DockCfg.SPREAD) { pv.rebuild() },
            ui.chips("Ouverture d'une app", DockCfg.launchAnims, DockCfg.LAUNCH) { pv.rebuild() },
            ui.chips("Apparition du dock", Motion.effects, DockCfg.APPEAR),
            ui.pref("Flottement des icônes", DockCfg.FLOAT) { pv.rebuild() },
            ui.pref("Vibrations", DockCfg.HAPTIC) { pv.rebuild() },
            ui.slider("Distance du bas", DockCfg.BOTTOM, 0, 120, { "$it dp" })
        ))
        col.addView(ui.note("• Retire les icônes de ton dock Samsung (appui long › Supprimer de l'accueil) : le dock GlassUI prend sa place.\n• Glisse vers le haut sur le dock pour ouvrir le tiroir d'apps, vers le bas pour les notifications.\n• Appui long sur une icône : infos de l'app."))
    }

    private fun appsPicker(title: String, key: String, max: Int, current: () -> List<ComponentName>) = scaffold(title, "Jusqu'à $max apps, dans l'ordre où tu les coches.") { col ->
        val chosen = current().toMutableList()
        val countV = text(14f, T.accent, Fonts.semibold, "").apply { setPadding(dpi(24f), 0, 0, dpi(10f)) }
        fun count() { countV.text = "${chosen.size} / $max sélectionnées" }
        count()
        col.addView(countV)
        val rows = ArrayList<View>()
        for (a in Apps.all(this)) {
            val iv = ImageView(this).apply { setImageDrawable(Apps.icon(this@MainActivity, a.cn)) }
            val check = android.widget.CheckBox(this).apply { isChecked = a.cn in chosen; isClickable = false }
            val r = ui.row(a.label, end = check) {
                if (a.cn in chosen) chosen.remove(a.cn) else if (chosen.size < max) chosen.add(a.cn)
                check.isChecked = a.cn in chosen
                Prefs.setList(this, key, chosen.map { it.flattenToString() })
                count()
            }
            r.addView(iv, 0, LinearLayout.LayoutParams(dpi(40f), dpi(40f)).apply { rightMargin = dpi(14f) })
            rows.add(r)
        }
        col.addView(ui.group(rows))
    }

    // ------------------------------------------------------------------ keyboard

    private fun kbEnabled(): Boolean = getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == packageName }
    private fun kbDefault(): Boolean = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true

    private fun keyboardPage() = scaffold("Clavier GlassUI", "Le style iOS avec les fonctions de Gboard.") { col ->
        val en = kbEnabled()
        val def = kbDefault()
        col.addView(ui.group(
            ui.row("1. Activer le clavier", if (en) "Activé" else "Paramètres › Clavier GlassUI", accentSummary = !en, end = ui.status(en)) {
                startSafe(this, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            },
            ui.row("2. Le choisir par défaut", if (def) "Clavier GlassUI utilisé" else "Touche pour choisir", accentSummary = !def, end = ui.status(def, no = "Choisir")) {
                getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            }
        ))
        val test = EditText(this).apply {
            hint = "Essaie le clavier ici"; setTextColor(T.text); setHintTextColor(T.sub); textSize = 17f
            background = GradientDrawable().apply { cornerRadius = dp(26f); setColor(T.card) }
            setPadding(dpi(22f), dpi(16f), dpi(22f), dpi(16f))
        }
        col.addView(test, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(14f) })
        col.addView(ui.header("Apparence"))
        col.addView(ui.group(
            ui.chips("Thème", KbCfg.themes.map { it.name }, KbCfg.THEME) { KbCfg.applyTheme(this, it); refresh() },
            ui.chips("Disposition", KbCfg.layouts, KbCfg.LAYOUT),
            ui.color("Fond", KbCfg.BG, listOf(0x40181820, 0xF2202022.toInt(), 0xF2D1D3D9.toInt(), 0x80F2F2F7.toInt(), 0xE60A0A14.toInt(), 0xFF000000.toInt())),
            ui.color("Touches", KbCfg.KEY, listOf(0x40FFFFFF, 0xFF5B5B5F.toInt(), 0xFFFFFFFF.toInt(), 0x261E90FF, 0xFF1C1C1E.toInt())),
            ui.color("Touches spéciales", KbCfg.SPECIAL, listOf(0x1FFFFFFF, 0xFF3A3A3C.toInt(), 0xFFADB3BC.toInt(), 0x14FF2D95, 0xFF101012.toInt())),
            ui.color("Texte", KbCfg.TEXT, listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF7DF9FF.toInt(), 0xFFFFD60A.toInt())),
            ui.color("Accent (Entrée, Maj)", KbCfg.ACCENT, listOf(0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFFFF2D95.toInt(), 0xFFFF9F0A.toInt(), 0xFFBF5AF2.toInt())),
            ui.slider("Flou du fond", KbCfg.BLUR, 0, 80),
            ui.slider("Arrondi des touches", KbCfg.RADIUS, 0, 22, { "$it dp" }),
            ui.slider("Hauteur", KbCfg.HEIGHT, 80, 130, { "$it %" }),
            ui.slider("Espace entre touches", KbCfg.GAP, 2, 12, { "$it dp" }),
            ui.slider("Graisse des lettres", KbCfg.WEIGHT, 300, 700, step = 100),
            ui.pref("Reflet Liquid Glass", KbCfg.RIM),
            ui.pref("Ombre des touches (iOS)", KbCfg.SHADOW)
        ))
        col.addView(ui.header("Saisie"))
        col.addView(ui.group(
            ui.pref("Suggestions de mots", KbCfg.SUGGEST, "Apprend les mots que tu tapes"),
            ui.pref("Majuscule automatique", KbCfg.AUTOCAP),
            ui.pref("Double espace = point", KbCfg.DOUBLE_SPACE),
            ui.pref("Glisser sur espace = curseur", KbCfg.SPACE_CURSOR),
            ui.pref("Rangée de chiffres", KbCfg.NUMROW),
            ui.pref("Chiffres en appui long", KbCfg.HINTS),
            ui.pref("Touche emoji", KbCfg.EMOJI_ROW),
            ui.pref("Aperçu de la touche", KbCfg.POPUP),
            ui.pref("Historique du presse-papiers", KbCfg.CLIP),
            ui.pref("Vibration", KbCfg.HAPTIC),
            ui.pref("Son", KbCfg.SOUND)
        ))
        col.addView(ui.note("• Appui long sur une lettre : accents et chiffres.\n• Glisse vers la gauche depuis ⌫ pour effacer des mots entiers.\n• Appui long sur espace : changer de clavier.\n• Le flou du fond dépend de ton téléphone (Paramètres › Accessibilité : « Réduire la transparence » doit être désactivé)."))
        onResumePage = { if (en != kbEnabled() || def != kbDefault()) refresh() }
    }

    // ------------------------------------------------------------------ volume

    private fun volumePage() = scaffold("Curseur de volume", "Remplace la fenêtre de volume Samsung par un curseur Liquid Glass.") { col ->
        col.addView(ui.mainSwitch(Prefs.VOLUME) { if (it && Hub.service == null) needService() })
        col.addView(ui.group(
            ui.chips("Style", listOf("Capsule iOS", "Fin"), Prefs.V_STYLE),
            ui.chips("Côté", listOf("Droite", "Gauche"), Prefs.V_SIDE),
            ui.slider("Position verticale", Prefs.V_Y, 5, 70, { "$it %" }),
            ui.slider("Longueur", Prefs.V_LEN, 120, 300, { "$it dp" }),
            ui.slider("Largeur", Prefs.V_WIDTH, 30, 80, { "$it dp" }),
            ui.slider("Flou", Prefs.V_BLUR, 0, 60),
            ui.slider("Reste affiché", Prefs.V_TIMEOUT, 8, 60, { "%.1f s".format(it / 10f) }),
            ui.color("Couleur du niveau", Prefs.V_COLOR, listOf(0xF2FFFFFF.toInt(), 0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF2D95.toInt(), 0xFFBF5AF2.toInt())),
            ui.pref("Afficher le pourcentage", Prefs.V_PERCENT),
            ui.pref("Petites vibrations en glissant", Prefs.V_TICKS)
        ))
        col.addView(ui.note("Appuie sur les boutons de volume pour tester. En appel, le volume Samsung reprend la main. Pousser au-delà du maximum étire le curseur, comme sur iPhone."))
    }

    // ------------------------------------------------------------------ features

    private fun featuresPage() = scaffold("Fonctions avancées", "Inspirées d'iOS et de ColorOS.") { col ->
        col.addView(ui.header("Toucher le dos (iOS)"))
        col.addView(ui.group(
            ui.pref("Toucher le dos", Prefs.BACKTAP, "Tape 2 ou 3 fois au dos du téléphone") { if (it && Hub.service == null) needService() },
            ui.chips("Double toucher", Actions.names, Prefs.BT_DOUBLE),
            ui.chips("Triple toucher", Actions.names, Prefs.BT_TRIPLE),
            ui.slider("Sensibilité", Prefs.BT_SENS, 0, 100, { "$it %" })
        ))
        col.addView(ui.header("Barre latérale intelligente (ColorOS)"))
        col.addView(ui.group(
            ui.pref("Barre latérale", Prefs.SIDEBAR, "Glisse la petite poignée du bord vers l'intérieur") { if (it && Hub.service == null) needService() },
            ui.row("Apps de la barre", Prefs.list(this, Prefs.SB_APPS).size.let { if (it == 0) "Par défaut" else "$it apps" }, end = ui.chevron()) { push("sidebar_apps") },
            ui.chips("Côté", listOf("Droite", "Gauche"), Prefs.SB_SIDE),
            ui.slider("Position de la poignée", Prefs.SB_Y, 10, 85, { "$it %" })
        ))
        col.addView(ui.header("Gestes"))
        col.addView(ui.group(
            ui.pref("Retourner pour silence", Prefs.FLIP, "Écran contre la table = Ne pas déranger (accès aux notifications requis)") { if (it) ensureNotifAccess() },
            ui.pref("Secouer pour la lampe", Prefs.SHAKE_TORCH, "3 secousses rapides allument / éteignent la lampe")
        ))
    }

    private fun ensureNotifAccess() {
        if (!notifOn()) startSafe(this, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    // ------------------------------------------------------------------ good lock

    private class Module(val name: String, val pkg: String, val tip: String)

    private val modules = listOf(
        Module("Home Up", "com.samsung.android.app.homestar", "Accueil : grille, animations, masquer les noms… Laisse le dock Samsung vide pour le dock GlassUI."),
        Module("LockStar", "com.samsung.systemui.lockstar", "Écran verrouillé : choisis une horloge discrète ou masquée pour garder celle de GlassUI."),
        Module("QuickStar", "com.samsung.android.qstuner", "Barre d'état et panneau rapide : horloge à droite, icônes masquées, couleurs."),
        Module("Theme Park", "com.samsung.android.themedesigner", "Thèmes et icônes : couleurs claires et coins arrondis façon iOS."),
        Module("NavStar", "com.samsung.systemui.navillera", "Gestes de navigation : barre fine iOS, sensibilité."),
        Module("Keys Cafe", "com.samsung.android.keyscafe", "Pour le clavier Samsung uniquement (le clavier GlassUI se règle ici).")
    )

    private fun installed(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0); true
    } catch (_: Exception) {
        false
    }

    private fun goodLockPage() = scaffold("Good Lock", "GlassUI marche à côté de Good Lock : chaque module règle une partie de One UI.") { col ->
        val gl = installed("com.samsung.android.goodlock")
        col.addView(ui.group(
            ui.row("Good Lock", if (gl) "Installé — touche pour l'ouvrir" else "Non installé — touche pour l'installer", Glyph.GOODLOCK, c(0xFF17B8A6), accentSummary = !gl) {
                openOrStore("com.samsung.android.goodlock")
            }
        ))
        col.addView(ui.header("Modules conseillés"))
        col.addView(ui.group(modules.map { m ->
            val ok = installed(m.pkg)
            ui.row(m.name, m.tip, end = ui.status(ok, "Ouvrir", "Installer")) { openOrStore(m.pkg) }
        }))
        col.addView(ui.note("Ordre conseillé : 1) Home Up, vide le dock Samsung · 2) LockStar, horloge discrète · 3) GlassUI : fond d'écran profondeur + dock + clavier."))
    }

    private fun openOrStore(pkg: String) {
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null && startSafe(this, launch)) return
        if (!startSafe(this, Intent(Intent.ACTION_VIEW, Uri.parse("samsungapps://ProductDetail/$pkg"))))
            startSafe(this, Intent(Intent.ACTION_VIEW, Uri.parse("https://galaxystore.samsung.com/detail/$pkg")))
    }

    // ------------------------------------------------------------------ motion

    private fun motionPage() = scaffold("Animations", "Style des ressorts et des apparitions, partout dans GlassUI.") { col ->
        val demo = View(this).apply { background = GlassDrawable(dp(22f), if (T.dark) 0x40FFFFFF else 0x30387AFF, dp(1.1f)) }
        val demoBox = FrameLayout(this).apply { setPadding(dpi(20f), dpi(16f), dpi(20f), dpi(16f)) }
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
        demo.setOnClickListener { play() }
        col.addView(ui.group(
            demoBox,
            ui.chips("Style", Motion.presets.map { it.name }, Prefs.ANIM) { play() },
            ui.chips("Effet d'apparition", Motion.effects, Prefs.FX) { play() },
            ui.pref("Apparition en cascade", Prefs.CASCADE)
        ))
    }

    // ------------------------------------------------------------------ permissions

    private fun a11yOn(): Boolean {
        if (Hub.service != null) return true
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return list.contains(ComponentName(this, GlassService::class.java).flattenToString())
    }

    private fun notifOn(): Boolean =
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(this, NotifListener::class.java))

    private fun allPerms() = a11yOn() && notifOn()

    private fun permSummary() = if (allPerms()) "Tout est prêt" else "À configurer"

    private fun needService() {
        Toast.makeText(this, "Active le service GlassUI dans l'accessibilité", Toast.LENGTH_LONG).show()
        startSafe(this, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun permsPage() = scaffold("Autorisations", "Ce dont GlassUI a besoin, et pourquoi.") { col ->
        val loc = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val notifPost = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        col.addView(ui.group(
            ui.row("Service d'accessibilité", "Dock, volume, toucher le dos, barre latérale", end = ui.status(a11yOn())) { startSafe(this, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            ui.row("Accès aux notifications", "Retourner pour silence", end = ui.status(notifOn())) { startSafe(this, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            ui.row("Fond d'écran GlassUI", "Profondeur, horloge et widgets", end = ui.status(wallOn(), no = "Appliquer")) { applyWallpaper() },
            ui.row("Clavier GlassUI", "Activer le clavier", end = ui.status(kbEnabled())) { startSafe(this, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
            ui.row("Notifications", "Pour être prévenu des mises à jour", end = ui.status(notifPost)) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3) },
            ui.row("Position", "Météo (optionnel)", end = ui.status(loc)) { askLocation() },
            ui.row("Paramètres restreints", "À faire si l'accessibilité est grisée : ⋮ › Autoriser les paramètres restreints") {
                startSafe(this, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        ))
        onResumePage = { refresh() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) Widgets.fetchWeather(this) {}
        Widgets.updateAll(this)
        if (stack.lastOrNull() == "perms") refresh()
    }

    // ------------------------------------------------------------------ updates

    private var updRefresh: (() -> Unit)? = null
    private val updObs: () -> Unit = { updRefresh?.invoke() }

    private fun updatePage() = scaffold("Mise à jour de GlassUI", "Version actuelle : ${Updater.currentName(this)}") { col ->
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(22f), dpi(20f), dpi(22f), dpi(20f)) }
        val title = text(19f, T.text, Fonts.semibold, "")
        val sub = text(14f, T.sub, Fonts.regular, "").apply { setPadding(0, dpi(4f), 0, 0) }
        val track = FrameLayout(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3f); setColor(T.track) } }
        val bar = View(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3f); setColor(T.accent) } }
        track.addView(bar, FrameLayout.LayoutParams(0, -1))
        val notes = text(14.5f, T.sub, Fonts.regular, "").apply { setPadding(0, dpi(12f), 0, 0); setLineSpacing(dp(3f), 1f) }
        box.addView(title); box.addView(sub)
        box.addView(track, LinearLayout.LayoutParams(-1, dpi(6f)).apply { topMargin = dpi(14f) })
        box.addView(notes)
        col.addView(ui.card(box))
        val btn = ui.button("Rechercher les mises à jour", primary = true) {
            when (Updater.state) {
                Updater.State.AVAILABLE, Updater.State.ERROR -> if (Updater.latest != null) Updater.install(this) else Updater.check(this)
                Updater.State.DOWNLOADING, Updater.State.INSTALLING, Updater.State.CHECKING -> {}
                else -> Updater.check(this)
            }
        }
        col.addView(btn)
        col.addView(ui.group(ui.toggle("Rechercher automatiquement", "Une notification te prévient", Updater.autoOn(this)) {
            Prefs.sp(this).edit().putBoolean(Updater.AUTO, it).apply()
        }))
        updRefresh = {
            val st = Updater.state
            val rel = Updater.latest
            title.text = when (st) {
                Updater.State.AVAILABLE -> "${rel?.name ?: "Nouvelle version"} disponible ✨"
                Updater.State.DOWNLOADING, Updater.State.INSTALLING -> "Mise à jour en cours"
                Updater.State.UP_TO_DATE -> "GlassUI est à jour"
                else -> "GlassUI ${Updater.currentName(this)}"
            }
            sub.text = when (st) {
                Updater.State.IDLE -> "Mises à jour depuis GitHub, tes réglages sont gardés"
                Updater.State.AVAILABLE -> if (Updater.canInstall(this)) "Tes réglages sont gardés" else "Autorise GlassUI à installer des applis (1 fois)"
                else -> Updater.message
            }
            btn.text = when (st) {
                Updater.State.AVAILABLE -> "Télécharger et installer"
                Updater.State.CHECKING -> "Recherche…"
                Updater.State.DOWNLOADING -> "Téléchargement ${(Updater.progress * 100).toInt()} %"
                Updater.State.INSTALLING -> "Installation…"
                Updater.State.ERROR -> if (rel != null) "Réessayer" else "Rechercher les mises à jour"
                else -> "Rechercher les mises à jour"
            }
            val showBar = st == Updater.State.DOWNLOADING || st == Updater.State.INSTALLING
            track.visibility = if (showBar) View.VISIBLE else View.GONE
            track.post {
                bar.layoutParams = bar.layoutParams.apply { width = if (st == Updater.State.INSTALLING) track.width else (track.width * Updater.progress).toInt() }
                bar.requestLayout()
            }
            val n = rel?.notes?.trim().orEmpty()
            notes.visibility = if (st == Updater.State.AVAILABLE && n.isNotEmpty()) View.VISIBLE else View.GONE
            notes.text = Updater.cleanNotes(n)
        }
        updRefresh?.invoke()
    }

    // ------------------------------------------------------------------ about

    private fun aboutPage() = scaffold("À propos de GlassUI", null) { col ->
        val pi = packageManager.getPackageInfo(packageName, 0)
        col.addView(ui.group(
            ui.row("Version", "${Updater.currentName(this)} (build ${Updater.currentCode(this)})", accentSummary = true),
            ui.row("Installée le", android.text.format.DateFormat.getDateFormat(this).format(java.util.Date(pi.firstInstallTime))),
            ui.row("Dernière mise à jour", android.text.format.DateFormat.getDateFormat(this).format(java.util.Date(pi.lastUpdateTime))),
            ui.row("Android", "${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}")
        ))
        col.addView(ui.group(
            ui.row("Mise à jour de GlassUI", end = ui.chevron()) { push("update") },
            ui.row("Code source et versions", "github.com/${Updater.REPO}", end = ui.chevron()) { startSafe(this, Intent(Intent.ACTION_VIEW, Uri.parse(Updater.PAGE))) }
        ))
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onResume() {
        super.onResume()
        Updater.observe(updObs)
        Updater.restore(this)
        updRefresh?.invoke()
        if (Updater.pendingInstall && Updater.canInstall(this) && Updater.latest != null) {
            Updater.pendingInstall = false; Updater.install(this)
        } else if (Updater.state == Updater.State.IDLE && Updater.autoOn(this) &&
            System.currentTimeMillis() - Updater.lastCheck(this) > 30 * 60_000L
        ) Updater.check(this, silent = true) { if (it != null && stack.lastOrNull() == "home") refresh() }
        onResumePage?.invoke()
        Widgets.updateAll(this)
    }

    override fun onPause() {
        Updater.unobserve(updObs)
        super.onPause()
    }
}
