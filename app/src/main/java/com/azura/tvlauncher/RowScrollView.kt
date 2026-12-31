package com.azura.tvlauncher

import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.widget.HorizontalScrollView

/**
 * A row of cards on the home screen. A plain horizontal scroll view takes Left and Right for
 * itself and moves the highlight without a sound, so a row was silent while the app grid, which
 * leaves the move to the system, clicked. This one makes the system's own navigation sound when
 * its move really took the highlight to another card; it follows the TV's setting for system
 * sounds, like every other move.
 */
class RowScrollView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : HorizontalScrollView(context, attrs) {
    override fun executeKeyEvent(event: KeyEvent): Boolean {
        val right = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> false
            KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> return super.executeKeyEvent(event)
        }
        val before = findFocus()
        val handled = super.executeKeyEvent(event)
        if (handled && !NavSounds.muted && event.action == KeyEvent.ACTION_DOWN && before != null && findFocus() !== before) {
            playSoundEffect(effect(right, event.repeatCount > 0))
            if (BuildConfig.DEBUG) android.util.Log.d("Rows", "click ${if (right) "right" else "left"}")
        }
        return handled
    }

    companion object {
        /** The sound the system itself makes for this move; a held key has its own, quieter kind where the system has one. */
        fun effect(right: Boolean, held: Boolean): Int =
            if (held && Build.VERSION.SDK_INT >= 33) {
                if (right) SoundEffectConstants.NAVIGATION_REPEAT_RIGHT else SoundEffectConstants.NAVIGATION_REPEAT_LEFT
            } else {
                if (right) SoundEffectConstants.NAVIGATION_RIGHT else SoundEffectConstants.NAVIGATION_LEFT
            }
    }
}
