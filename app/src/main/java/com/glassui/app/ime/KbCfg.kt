package com.glassui.app.ime

import android.content.Context
import com.glassui.app.Prefs

/** Keyboard settings and themes. */
object KbCfg {
    val LAYOUT = "k_layout"
    val THEME = "k_theme"
    val BG = "k_bg"
    val KEY = "k_key"
    val SPECIAL = "k_special"
    val TEXT = "k_text"
    val ACCENT = "k_accent"
    val BLUR = "k_blur"
    val RADIUS = "k_radius"
    val HEIGHT = "k_height"
    val GAP = "k_gap"
    val WEIGHT = "k_weight"
    val RIM = "k_rim"
    val SHADOW = "k_shadow"
    val NUMROW = "k_numrow"
    val HINTS = "k_hints"
    val HAPTIC = "k_haptic"
    val SOUND = "k_sound"
    val POPUP = "k_popup"
    val SPACE_CURSOR = "k_space_cursor"
    val SUGGEST = "k_suggest"
    val AUTOCAP = "k_autocap"
    val DOUBLE_SPACE = "k_double_space"
    val CLIP = "k_clip"
    val EMOJI_ROW = "k_emoji_key"
    val WORDS = "k_words"
    val CLIPS = "k_clips"
    val RECENT_EMOJI = "k_recent_emoji"

    init {
        Prefs.register(
            mapOf(
                LAYOUT to 0, THEME to 0, BG to 0x40181820, KEY to 0x40FFFFFF, SPECIAL to 0x1FFFFFFF, TEXT to 0xFFFFFFFF.toInt(),
                ACCENT to 0xFF0A84FF.toInt(), BLUR to 40, RADIUS to 9, HEIGHT to 100, GAP to 6, WEIGHT to 400,
                RIM to true, SHADOW to false, NUMROW to false, HINTS to true, HAPTIC to true, SOUND to false, POPUP to true,
                SPACE_CURSOR to true, SUGGEST to true, AUTOCAP to true, DOUBLE_SPACE to true, CLIP to true, EMOJI_ROW to true
            )
        )
    }

    val layouts = listOf("AZERTY", "QWERTY", "QWERTZ")

    class Theme(val name: String, val bg: Int, val key: Int, val special: Int, val text: Int, val accent: Int, val blur: Int, val rim: Boolean, val shadow: Boolean)

    val themes = listOf(
        Theme("Verre iOS 26", 0x40181820, 0x40FFFFFF, 0x1FFFFFFF, 0xFFFFFFFF.toInt(), 0xFF0A84FF.toInt(), 40, true, false),
        Theme("iOS sombre", 0xF2202022.toInt(), 0xFF5B5B5F.toInt(), 0xFF3A3A3C.toInt(), 0xFFFFFFFF.toInt(), 0xFF0A84FF.toInt(), 0, false, true),
        Theme("iOS clair", 0xF2D1D3D9.toInt(), 0xFFFFFFFF.toInt(), 0xFFADB3BC.toInt(), 0xFF000000.toInt(), 0xFF007AFF.toInt(), 0, false, true),
        Theme("Givré", 0x80F2F2F7.toInt(), 0x99FFFFFF.toInt(), 0x59FFFFFF, 0xFF111111.toInt(), 0xFF007AFF.toInt(), 50, true, false),
        Theme("Néon", 0xE60A0A14.toInt(), 0x261E90FF, 0x14FF2D95, 0xFF7DF9FF.toInt(), 0xFFFF2D95.toInt(), 20, true, false),
        Theme("OLED", 0xFF000000.toInt(), 0xFF1C1C1E.toInt(), 0xFF101012.toInt(), 0xFFFFFFFF.toInt(), 0xFF30D158.toInt(), 0, false, false)
    )

    fun applyTheme(ctx: Context, i: Int) {
        val t = themes[i]
        Prefs.sp(ctx).edit()
            .putInt(THEME, i).putInt(BG, t.bg).putInt(KEY, t.key).putInt(SPECIAL, t.special).putInt(TEXT, t.text)
            .putInt(ACCENT, t.accent).putInt(BLUR, t.blur).putBoolean(RIM, t.rim).putBoolean(SHADOW, t.shadow).apply()
    }
}
