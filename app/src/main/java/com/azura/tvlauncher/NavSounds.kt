package com.azura.tvlauncher

import android.app.Dialog
import android.graphics.Rect
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.Window

/**
 * The setting "Navigation sounds". Android makes the click of a move itself, after an arrow key
 * has come back from the window unhandled and it has moved the highlight; an app cannot switch
 * that off for itself, only the whole TV can (System sounds). So when the sounds are off the
 * launcher makes those moves on its own, exactly as Android would and to the same place, and says
 * the key is dealt with: nothing is left for Android to click about. A view's own sounds (OK on
 * a button, a move inside a list or a row of cards) are switched off on whatever has the highlight.
 *
 * With the sounds on, which is how it starts, none of this does anything.
 */
object NavSounds {
    @Volatile var muted = false

    /** Applies to a window: the home screen's, or a dialog's once its content is in place. */
    fun attach(window: Window, wrapKeys: Boolean) {
        val decor = window.decorView
        decor.viewTreeObserver.addOnGlobalFocusChangeListener { _, now -> now?.let(::apply) }
        decor.findFocus()?.let(::apply)
        if (wrapKeys) window.callback = Keys(window, window.callback ?: return)
    }

    fun attach(dialog: Dialog) { dialog.window?.let { attach(it, wrapKeys = true) } }

    /** The highlighted view speaks or keeps quiet as the setting says; called again when the setting changes. */
    fun apply(focused: View) {
        if (focused.isSoundEffectsEnabled == muted) {
            focused.isSoundEffectsEnabled = !muted
            if (BuildConfig.DEBUG) android.util.Log.d("Rows", "own sounds ${if (muted) "off" else "on"}: ${focused.javaClass.simpleName}")
        }
    }

    /** A window's key, first to the window as always ([base]); an arrow nothing there took is then moved quietly. */
    inline fun dispatch(decor: View, event: KeyEvent, base: (KeyEvent) -> Boolean): Boolean {
        if (base(event)) {
            if (BuildConfig.DEBUG && muted && event.action == KeyEvent.ACTION_DOWN && event.keyCode in ARROWS) android.util.Log.d("Rows", "quiet view")
            return true
        }
        return move(decor, event)
    }

    val ARROWS = setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)

    /**
     * An arrow key nothing in the window wanted: the move Android would now make, made without a
     * sound. False when there is nowhere to go, which Android also meets in silence.
     */
    fun move(decor: View, event: KeyEvent): Boolean {
        if (!muted || event.action != KeyEvent.ACTION_DOWN || !event.hasNoModifiers()) return false
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            else -> return false
        }
        val focused = decor.findFocus()
        val next = focused?.focusSearch(direction)
        var moved = false
        if (focused != null && next != null && next !== focused) {
            // Where the highlight was, in the next view's own terms: a group uses it to pick the nearest child.
            val from = runCatching {
                Rect().also { r ->
                    focused.getFocusedRect(r)
                    (decor as ViewGroup).offsetDescendantRectToMyCoords(focused, r)
                    decor.offsetRectIntoDescendantCoords(next, r)
                }
            }.getOrNull()
            moved = next.requestFocus(direction, from)
        }
        if (BuildConfig.DEBUG) android.util.Log.d("Rows", if (moved) "quiet move" else "quiet edge")
        return moved
    }

    /** A dialog's keys: first to the dialog as always, then, if nothing took an arrow, the quiet move. */
    private class Keys(private val window: Window, private val base: Window.Callback) : Window.Callback by base {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            dispatch(window.decorView, event) { base.dispatchKeyEvent(it) }

        // Kotlin's "by" leaves the interface's own defaults in place of these two; hand them on as well.
        override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
            base.onProvideKeyboardShortcuts(data, menu, deviceId)
        override fun onPointerCaptureChanged(hasCapture: Boolean) = base.onPointerCaptureChanged(hasCapture)
    }
}
