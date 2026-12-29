package com.azura.tvlauncher

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import androidx.core.widget.NestedScrollView

/**
 * The home screen's scrolling area. A plain scroll view takes the arrow keys for itself: at the
 * first or last item it can reach it scrolls instead of moving on, so leaving the top row for the
 * header takes two presses. Here the arrows only ever move the highlight, as everywhere else on a
 * TV, and the page follows the highlighted item (see MainActivity.settle).
 */
class PageScrollView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : NestedScrollView(context, attrs) {
    override fun executeKeyEvent(event: KeyEvent): Boolean = false
}
