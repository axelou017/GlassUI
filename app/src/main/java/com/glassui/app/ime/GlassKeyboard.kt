package com.glassui.app.ime

import android.content.ClipboardManager
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import com.glassui.app.Prefs

/** GlassUI keyboard: iOS look, Gboard features, every colour adjustable. */
class GlassKeyboard : InputMethodService() {
    private var view: KeyboardView? = null
    private var clip: ClipboardManager? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { saveClip() }

    override fun onCreate() {
        super.onCreate()
        KbCfg.LAYOUT // registers defaults
        clip = getSystemService(ClipboardManager::class.java)
        try { clip?.addPrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        try { clip?.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this)
        view = v
        return v
    }

    private fun safe(where: String, b: () -> Unit) = com.glassui.app.guard("keyboard.$where", b)

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        safe("window") { setupWindow() }
        safe("start") { view?.start(info) }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        safe("window") { setupWindow() }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        safe("finish") { view?.finish() }
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        safe("selection") { view?.onSelection() }
    }

    /** Translucent IME window with a real background blur (Android 12+, if the phone allows it). */
    private fun setupWindow() {
        val w = window?.window ?: return
        w.setFormat(PixelFormat.TRANSLUCENT)
        w.setBackgroundDrawable(ColorDrawable(0))
        val lp = w.attributes
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        lp.gravity = Gravity.BOTTOM
        w.attributes = lp
        val blur = Prefs.int(this, KbCfg.BLUR)
        // blur only if the window really hugs the keyboard, never the whole screen
        val ok = w.attributes.height == ViewGroup.LayoutParams.WRAP_CONTENT &&
                try { getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled } catch (_: Exception) { false }
        try {
            w.setBackgroundBlurRadius(if (ok && blur > 0) (blur * resources.displayMetrics.density).toInt() else 0)
        } catch (_: Exception) {
        }
        view?.blurOk = ok && blur > 0
        view?.invalidate()
    }

    private fun saveClip() = safe("clip") { saveClip0() }

    private fun saveClip0() {
        if (!Prefs.on(this, KbCfg.CLIP)) return
        val t = try {
            clip?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (_: Exception) {
            null
        } ?: return
        if (t.isBlank() || t.length > 2000) return
        val l = clips().toMutableList()
        l.remove(t); l.add(0, t)
        Prefs.setStr(this, KbCfg.CLIPS, l.take(12).joinToString("\u0001"))
    }

    fun clips(): List<String> = Prefs.str(this, KbCfg.CLIPS).split('\u0001').filter { it.isNotBlank() }
    fun clearClips() = Prefs.setStr(this, KbCfg.CLIPS, "")

    fun isPassword(info: EditorInfo?): Boolean {
        val t = info?.inputType ?: return false
        val v = t and InputType.TYPE_MASK_VARIATION
        return (t and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
                (v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
    }
}
