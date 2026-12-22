package com.azura.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat

/**
 * Optional: makes the remote's Home button open this launcher on TVs whose own home screen
 * outranks every installed one (Google TV), without a computer.
 *
 * Android hands the service each key press before anything else sees it. Only Home is acted on;
 * every other key is passed on untouched, and nothing is logged, stored or sent. Holding Home still
 * opens the TV's quick panel, which has to be done here because the system no longer sees the
 * press. As a fallback the service also hears when the TV's own home screen appears
 * (home_button_service.xml limits window events to those packages); it cannot read the screen.
 *
 * Runs in its own process, so a busy launcher can never hold up the remote in other apps.
 */
class HomeButtonService : AccessibilityService() {

    private val keys = HomeKeyFilter()
    private val handler = Handler(Looper.getMainLooper())
    private val held = Runnable {
        // On TVs the "notifications" action is what opens the quick panel, as a held Home normally does.
        if (keys.onHeld()) performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    }
    private var listening = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_DREAMING_STARTED -> keys.dreaming = true
                Intent.ACTION_DREAMING_STOPPED -> keys.dreaming = false
                HomeButton.ACTION_TURN_OFF -> disableSelf()
            }
        }
    }

    override fun onServiceConnected() {
        if (listening) return
        listening = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DREAMING_STARTED)
            addAction(Intent.ACTION_DREAMING_STOPPED)
            addAction(HomeButton.ACTION_TURN_OFF)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy() {
        handler.removeCallbacks(held)
        if (listening) unregisterReceiver(receiver)
        listening = false
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        if (!down || event.repeatCount == 0) handler.removeCallbacks(held)
        val action = if (down) keys.onDown(event.repeatCount) else keys.onUp()
        when (action) {
            HomeKeyFilter.Action.PASS -> return false
            HomeKeyFilter.Action.SWALLOW -> Unit
            // Repeats are made up further down the line, so a held key has to be timed here.
            HomeKeyFilter.Action.WAIT -> handler.postDelayed(held, ViewConfiguration.getLongPressTimeout().toLong())
            HomeKeyFilter.Action.OPEN -> if (!openLauncher()) performGlobalAction(GLOBAL_ACTION_HOME)
        }
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            HomeButton.isStockHomeScreen(event.packageName, event.className)) openLauncher()
    }

    override fun onInterrupt() = Unit

    private fun openLauncher(): Boolean = runCatching {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }.onFailure { Log.w("HomeButton", "couldn't open the launcher", it) }.isSuccess
}

/** Decides what happens to each part (down, repeats, up) of a Home press. */
class HomeKeyFilter {
    enum class Action { PASS, SWALLOW, WAIT, OPEN }

    /** While the screensaver runs, Home must reach the system: that is what wakes the TV. */
    @Volatile var dreaming = false

    /** A press belongs wholly to the system or to us. True until a press is seen from its start. */
    private var passing = true

    private var held = false

    fun onDown(repeat: Int): Action {
        if (repeat == 0) { passing = dreaming; held = false }
        return if (passing) Action.PASS else if (repeat == 0) Action.WAIT else Action.SWALLOW
    }

    /** A short press opens the launcher on release, so that a long one can mean something else. */
    fun onUp(): Action {
        val action = if (passing) Action.PASS else if (held) Action.SWALLOW else Action.OPEN
        passing = true   // over; a stray release is not ours
        return action
    }

    /** The key has been down for a while: true if this is a long press of ours. */
    fun onHeld(): Boolean {
        held = !passing
        return held
    }
}

/** The launcher's side of [HomeButtonService]. */
object HomeButton {
    const val ACTION_TURN_OFF = "com.azura.tvlauncher.HOME_BUTTON_OFF"

    /** The home screens TVs come with: Google TV, and Android TV on older boxes. */
    val STOCK_HOMES = listOf("com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher")

    /** Their other screens (settings panels, profile picker) must stay usable. */
    fun isStockHomeScreen(packageName: CharSequence?, className: CharSequence?): Boolean {
        val screen = when (packageName?.toString()) {
            STOCK_HOMES[0] -> "HomeActivity"
            STOCK_HOMES[1] -> "MainActivity"
            else -> return false
        }
        return className?.endsWith(screen) == true
    }

    /** True when Android is actually running the service, not just when its switch is on. */
    fun isRunning(context: Context): Boolean {
        val me = ComponentName(context, HomeButtonService::class.java)
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { ComponentName.unflattenFromString(it.id.orEmpty()) == me }
    }

    fun turnOff(context: Context) =
        context.sendBroadcast(Intent(ACTION_TURN_OFF).setPackage(context.packageName)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND))   // someone is waiting for it
}
