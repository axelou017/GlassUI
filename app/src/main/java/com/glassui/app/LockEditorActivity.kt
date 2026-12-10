package com.glassui.app

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.glassui.app.wallpaper.Palettes

/**
 * Full lock-screen editor, iOS style: live preview on top (drag the texts to move them),
 * a glass sheet below with one tab per element plus Background and Effects.
 */
class LockEditorActivity : Activity() {
    private lateinit var preview: PreviewView
    private lateinit var sheet: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var tabs: ChipRow
    private lateinit var scroll: ScrollView
    private var sheetShown = true
    private var tab = 0
    private val tabIds = listOf(LockConfig.CLOCK, LockConfig.DATE, LockConfig.TEXT, LockConfig.INFO, "bg", "fx")

    private val swatches = listOf(
        0xFFFFFFFF, 0xFFE5E5EA, 0xFFB9A2F7, 0xFF8B6BE0, 0xFFBF5AF2, 0xFF5E5CE6, 0xFF0A84FF, 0xFF64D2FF,
        0xFF30D158, 0xFFA8E05F, 0xFFFFD60A, 0xFFFF9F0A, 0xFFFF6A3D, 0xFFFF453A, 0xFFFF5FA2, 0xFFFFC2D9, 0xFF1C1C1E
    ).map { it.toInt() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        LockWatch.init(this)
        val root = FrameLayout(this)
        preview = PreviewView(this).apply {
            fade = false; editable = true
            onSelect = { id -> selectTab(tabIds.indexOf(id)); showSheet(true) }
            onEmptyTap = { showSheet(!sheetShown) }
        }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        // top bar
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val mode = ChipRow(this, listOf("Verrouillé", "Accueil"), 0) { preview.locked = it == 0 }
        top.addView(mode, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Ui.pill(this, "OK") { finish() }.apply {
            background = GradientDrawable().apply { cornerRadius = dp(20f); setColor(c(0xFF0A84FF)) }
        })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val hint = text(12.5f, c(0xB3FFFFFF), Fonts.medium, "Glisse les textes pour les déplacer · touche le fond pour masquer le panneau")
        hint.gravity = Gravity.CENTER
        hint.setShadowLayer(dp(6f), 0f, 0f, 0x88000000.toInt())
        root.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        hint.animate().alpha(0f).setStartDelay(4500).setDuration(600).start()

        // bottom glass sheet
        sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sheet.background = GlassDrawable(dp(30f), 0xE0141418.toInt(), dp(1.1f), rimStrength = 0.7f)
        sheet.setPadding(dpi(14f), dpi(8f), dpi(14f), 0)
        val grab = View(this).apply { background = GradientDrawable().apply { cornerRadius = dp(3f); setColor(c(0x66FFFFFF)) } }
        grab.setOnClickListener { showSheet(!sheetShown) }
        sheet.addView(grab, LinearLayout.LayoutParams(dpi(40f), dpi(5f)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dpi(10f) })
        tabs = ChipRow(this, listOf("Heure", "Date", "Texte", "Infos", "Fond", "Effets"), 0) { selectTab(it) }
        sheet.addView(tabs)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = false }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dpi(6f) })
        val sheetH = (resources.displayMetrics.heightPixels * 0.46f).toInt()
        root.addView(sheet, FrameLayout.LayoutParams(-1, sheetH, Gravity.BOTTOM))

        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(WindowInsets.Type.systemBars())
            (top.layoutParams as FrameLayout.LayoutParams).topMargin = bars.top + dpi(6f)
            top.setPadding(dpi(12f), 0, dpi(12f), 0)
            (hint.layoutParams as FrameLayout.LayoutParams).topMargin = bars.top + dpi(56f)
            body.setPadding(0, 0, 0, bars.bottom + dpi(24f))
            top.requestLayout(); hint.requestLayout()
            ins
        }
        selectTab(0)
    }

    override fun onResume() {
        super.onResume(); preview.start()
    }

    override fun onPause() {
        preview.stop(); super.onPause()
    }

    private fun showSheet(show: Boolean) {
        sheetShown = show
        sheet.animate().translationY(if (show) 0f else sheet.height - dp(34f))
            .setDuration(Motion.dur(this, 480)).setInterpolator(Motion.spring(this)).start()
    }

    private fun selectTab(i: Int) {
        if (i < 0) return
        tab = i
        tabs.select(i)
        preview.selected = tabIds[i].takeIf { it.length == 3 }
        body.removeAllViews()
        when (val id = tabIds[i]) {
            "bg" -> buildBackground()
            "fx" -> buildEffects()
            else -> buildElement(id)
        }
        scroll.scrollTo(0, 0)
        // little entrance for the new content
        for (k in 0 until body.childCount) {
            val v = body.getChildAt(k)
            v.alpha = 0f; v.translationY = dp(14f)
            v.animate().alpha(1f).translationY(0f).setStartDelay(k * 18L).setDuration(Motion.dur(this, 360)).setInterpolator(Motion.spring(this)).start()
        }
    }

    // ------------------------------------------------------------------ element tabs

    private fun k(id: String, f: String) = "${id}_$f"

    private fun buildElement(id: String) {
        val b = body
        val el = LockConfig.el(this, id)
        if (id == LockConfig.CLOCK) {
            b.addView(Ui.label(this, "Styles prêts (tout reste modifiable)"))
            b.addView(ChipRow(this, LockConfig.presets, -1) { LockConfig.applyPreset(this, it); preview.postDelayed({ selectTab(tab) }, 60) })
        }
        b.addView(Ui.toggle(this, "Afficher « ${LockConfig.label(id)} »", el.visible) { LockConfig.setBool(this, k(id, "vis"), it) })

        if (id == LockConfig.TEXT) {
            b.addView(Ui.label(this, "Ton texte (plusieurs lignes possibles)"))
            val et = EditText(this).apply {
                setText(LockConfig.customText(this@LockEditorActivity))
                setTextColor(c(0xFFFFFFFF)); setHintTextColor(c(0x66FFFFFF)); hint = "Écris ce que tu veux…"
                textSize = 16f; typeface = Fonts.regular
                background = GradientDrawable().apply { cornerRadius = dp(14f); setColor(c(0x22FFFFFF)) }
                setPadding(dpi(14f), dpi(10f), dpi(14f), dpi(10f))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        LockConfig.setStr(this@LockEditorActivity, "txt_text", s?.toString() ?: "")
                        if (!LockConfig.bool(this@LockEditorActivity, "txt_vis")) LockConfig.setBool(this@LockEditorActivity, "txt_vis", true)
                    }
                })
            }
            b.addView(et, LinearLayout.LayoutParams(-1, -2))
        }

        // font
        b.addView(Ui.label(this, "Police"))
        val fonts = LockFonts.all(this)
        val faces = fonts.map { LockFonts.typeface(this, it.first, 600) }
        val sel = fonts.indexOfFirst { it.first == el.font }.coerceAtLeast(0)
        val fr = ChipRow(this, fonts.map { it.second }, sel, faces) { LockConfig.setInt(this, k(id, "font"), fonts[it].first) }
        fr.add(Ui.pill(this, "＋ Importer") { pickFont() })
        b.addView(fr)

        b.addView(GSlider(this, "Graisse", 100, 900, el.weight, { weightName(it) }, step = 100) { LockConfig.setInt(this, k(id, "weight"), it) })
        b.addView(GSlider(this, "Taille", 30, 250, el.size, { "$it %" }) { LockConfig.setInt(this, k(id, "size"), it) })
        b.addView(GSlider(this, "Hauteur (étirement vertical)", 50, 400, LockConfig.int(this, k(id, "stretch")), { "$it %" }, step = 5) { LockConfig.setInt(this, k(id, "stretch"), it) })
        b.addView(GSlider(this, "Espacement des lettres", -15, 50, el.spacing, { if (it > 0) "+$it" else "$it" }) { LockConfig.setInt(this, k(id, "spacing"), it) })

        // look
        b.addView(Ui.label(this, "Style"))
        val looks = if (id == LockConfig.CLOCK) LockConfig.clockLooks else LockConfig.textLooks
        b.addView(ChipRow(this, looks, el.look.coerceIn(0, looks.size - 1)) { LockConfig.setInt(this, k(id, "look"), it); if ((id == LockConfig.CLOCK && it == 3) || (id != LockConfig.CLOCK && it == 4)) selectTab(tab) })

        // colour
        b.addView(Ui.label(this, "Couleur"))
        lateinit var editor: ColorEditor
        val rgb = el.color and 0x00FFFFFF
        b.addView(ColorRow(this, swatches, swatches.indexOfFirst { (it and 0x00FFFFFF) == rgb }) { col ->
            val nc = (col and 0x00FFFFFF) or (LockConfig.int(this, k(id, "color")) and 0xFF000000.toInt())
            LockConfig.setInt(this, k(id, "color"), nc); editor.setColor(nc)
        })
        editor = ColorEditor(this, el.color) { LockConfig.setInt(this, k(id, "color"), it) }
        b.addView(editor)
        val gradientLook = (id == LockConfig.CLOCK && el.look == 3) || (id != LockConfig.CLOCK && el.look == 4)
        if (gradientLook) {
            b.addView(Ui.label(this, "Deuxième couleur du dégradé"))
            lateinit var ed2: ColorEditor
            b.addView(ColorRow(this, swatches, -1) { col -> LockConfig.setInt(this, k(id, "color2"), col); ed2.setColor(col) })
            ed2 = ColorEditor(this, el.color2) { LockConfig.setInt(this, k(id, "color2"), it) }
            b.addView(ed2)
        }
        b.addView(GSlider(this, if (id == LockConfig.CLOCK) "Ombre portée (styles texte)" else "Ombre / lueur", 0, 100, el.shadow, { "$it %" }) { LockConfig.setInt(this, k(id, "shadow"), it) })

        // element specific
        when (id) {
            LockConfig.CLOCK -> {
                b.addView(Ui.toggle(this, "Heure empilée (iOS 17)", LockConfig.bool(this, "clk_stack")) { LockConfig.setBool(this, "clk_stack", it) })
                b.addView(Ui.label(this, "Format"))
                b.addView(ChipRow(this, listOf("Auto", "24 h", "12 h"), LockConfig.int(this, "clk_fmt")) { LockConfig.setInt(this, "clk_fmt", it) })
                b.addView(Ui.toggle(this, "Zéro devant l'heure (09:41)", LockConfig.bool(this, "clk_zero")) { LockConfig.setBool(this, "clk_zero", it) })
                b.addView(Ui.label(this, "Séparateur"))
                b.addView(ChipRow(this, listOf("09:41", "09.41", "09h41", "09 41", "0941"), LockConfig.int(this, "clk_sep")) { LockConfig.setInt(this, "clk_sep", it) })
            }
            LockConfig.DATE -> {
                b.addView(Ui.label(this, "Format de la date"))
                val now = java.util.Date()
                val ex = LockConfig.dateFormats.map { android.text.format.DateFormat.format(it, now).toString() }
                b.addView(ChipRow(this, ex, LockConfig.int(this, "dat_fmt")) { LockConfig.setInt(this, "dat_fmt", it) })
                b.addView(Ui.toggle(this, "Tout en majuscules", LockConfig.bool(this, "dat_upper")) { LockConfig.setBool(this, "dat_upper", it) })
            }
            LockConfig.INFO -> {
                b.addView(Ui.toggle(this, "Batterie", LockConfig.bool(this, "inf_bat")) { LockConfig.setBool(this, "inf_bat", it) })
                b.addView(Ui.toggle(this, "Météo (widget Météo : autorise la position)", LockConfig.bool(this, "inf_wea")) { LockConfig.setBool(this, "inf_wea", it) })
            }
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dpi(14f), 0, 0) }
        row.addView(Ui.pill(this, "Centrer") { LockConfig.setInt(this, k(id, "x"), 500) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dpi(8f) })
        row.addView(Ui.pill(this, "Position d'origine") { LockConfig.resetPosition(this, id) }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dpi(8f) })
        row.addView(Ui.pill(this, "Tout réinitialiser") {
            LockConfig.resetAll(this); selectTab(tab)
        })
        b.addView(row)
    }

    private fun weightName(w: Int) = when (w) {
        100 -> "Ultra fine"
        200 -> "Très fine"
        300 -> "Fine"
        400 -> "Normale"
        500 -> "Moyenne"
        600 -> "Demi-gras"
        700 -> "Gras"
        800 -> "Très gras"
        else -> "Noire"
    }

    // ------------------------------------------------------------------ background

    private fun buildBackground() {
        val b = body
        b.addView(Ui.label(this, "Fond animé (accueil)"))
        b.addView(ChipRow(this, LockConfig.scenes, LockConfig.int(this, LockConfig.SCENE)) { LockConfig.setInt(this, LockConfig.SCENE, it) })
        b.addView(Ui.label(this, "Couleurs"))
        val chips = ChipRow(this, Palettes.all.map { it.name }, Prefs.style(this)) { Prefs.setStyle(this, it) }
        b.addView(chips)
        b.addView(GSlider(this, "Vitesse de l'animation", 0, 250, Prefs.int(this, Prefs.WALL_SPEED), { if (it == 0) "Figé" else "$it %" }, step = 5) { Prefs.setInt(this, Prefs.WALL_SPEED, it) })

        b.addView(Ui.label(this, "Ma photo"))
        b.addView(Ui.pill(this, if (LockPhoto.file(this).exists()) "Changer de photo" else "Choisir une photo") { pickPhoto() })
        b.addView(Ui.toggle(this, "Photo sur l'écran verrouillé", LockConfig.bool(this, LockConfig.PHOTO_ON)) {
            if (it && !LockPhoto.file(this).exists()) pickPhoto() else LockConfig.setBool(this, LockConfig.PHOTO_ON, it)
        })
        b.addView(Ui.toggle(this, "Photo aussi sur l'accueil (sinon fond animé)", LockConfig.bool(this, LockConfig.PHOTO_HOME)) { LockConfig.setBool(this, LockConfig.PHOTO_HOME, it) })
        b.addView(GSlider(this, "Assombrir la photo", 0, 70, LockConfig.int(this, LockConfig.PHOTO_DIM), { "$it %" }) { LockConfig.setInt(this, LockConfig.PHOTO_DIM, it) })
        b.addView(Ui.label(this, "Flou de la photo"))
        b.addView(ChipRow(this, listOf("Aucun", "Léger", "Moyen", "Fort"), LockConfig.int(this, LockConfig.PHOTO_BLUR)) { LockConfig.setInt(this, LockConfig.PHOTO_BLUR, it) })

        b.addView(Ui.label(this, "Écran verrouillé"))
        b.addView(Ui.prefToggle(this, "Textes de l'écran verrouillé", Prefs.WALL_CLOCK))
        b.addView(Ui.prefToggle(this, "Effet profondeur (liquide devant l'heure)", Prefs.WALL_DEPTH))
        b.addView(Ui.prefToggle(this, "Ondulation au toucher (accueil)", Prefs.WALL_TOUCH))
    }

    // ------------------------------------------------------------------ effects

    private fun buildEffects() {
        val b = body
        b.addView(Ui.label(this, "Animation de déverrouillage"))
        b.addView(ChipRow(this, LockConfig.unlockFx, Prefs.int(this, Prefs.UNLOCK_FX)) { Prefs.setInt(this, Prefs.UNLOCK_FX, it); preview.locked = true; preview.playUnlock() })
        b.addView(Ui.pill(this, "▶︎  Tester le déverrouillage") { preview.locked = true; preview.playUnlock() })
        b.addView(Ui.label(this, "Style d'animation (partout)"))
        b.addView(ChipRow(this, Motion.presets.map { it.name }, Prefs.int(this, Prefs.ANIM)) { Prefs.setInt(this, Prefs.ANIM, it); bounceSheet() })
        b.addView(Ui.label(this, "Effet d'apparition (panneaux, bannières, volume)"))
        b.addView(ChipRow(this, Motion.effects, Prefs.int(this, Prefs.FX)) { Prefs.setInt(this, Prefs.FX, it); bounceSheet() })
        b.addView(Ui.prefToggle(this, "Apparition en cascade des tuiles et notifs", Prefs.CASCADE))
    }

    private fun bounceSheet() {
        sheet.translationY = dp(60f)
        sheet.animate().translationY(0f).setDuration(Motion.dur(this, 600)).setInterpolator(Motion.spring(this)).start()
    }

    // ------------------------------------------------------------------ pickers

    private fun pickPhoto() {
        val i = Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        try {
            startActivityForResult(i, 10)
        } catch (_: Exception) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 10)
        }
    }

    private fun pickFont() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("font/ttf", "font/otf", "font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "application/vnd.ms-opentype"))
        try {
            startActivityForResult(i, 11)
        } catch (_: Exception) {
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            10 -> Thread {
                val ok = LockPhoto.import(this, uri)
                runOnUiThread {
                    Toast.makeText(this, if (ok) "Photo appliquée ✨" else "Impossible de lire cette image", Toast.LENGTH_SHORT).show()
                    if (tabIds[tab] == "bg") selectTab(tab)
                }
            }.start()
            11 -> {
                val idx = LockFonts.import(this, uri)
                if (idx < 0) {
                    Toast.makeText(this, "Police non reconnue (.ttf ou .otf)", Toast.LENGTH_SHORT).show()
                } else {
                    val id = tabIds[tab].takeIf { it.length == 3 } ?: LockConfig.CLOCK
                    LockConfig.setInt(this, "${id}_font", idx)
                    Toast.makeText(this, "Police ajoutée ✨", Toast.LENGTH_SHORT).show()
                    selectTab(tab)
                }
            }
        }
    }
}
