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
import android.os.SystemClock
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
 * press, and Home still wakes the TV from the screensaver. As a fallback the service also hears when the TV's own home screen appears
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
    /** Safety net: a screensaver that ignored Back must not leave the TV asleep. */
    private val stillAsleep = Runnable { if (keys.dreaming) systemHome() }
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
        handler.removeCallbacks(stillAsleep)
        if (listening) unregisterReceiver(receiver)
        listening = false
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        if (!down || event.repeatCount == 0) handler.removeCallbacks(held)
        val action = if (down) keys.onDown(event.repeatCount, SystemClock.uptimeMillis()) else keys.onUp()
        when (action) {
            HomeKeyFilter.Action.PASS -> return false
            HomeKeyFilter.Action.SWALLOW -> Unit
            // Repeats are made up further down the line, so a held key has to be timed here.
            HomeKeyFilter.Action.WAIT -> handler.postDelayed(held, ViewConfiguration.getLongPressTimeout().toLong())
            HomeKeyFilter.Action.OPEN -> if (!openLauncher()) systemHome()
            HomeKeyFilter.Action.WAKE -> wakeToLauncher()
        }
        return true
    }

    /**
     * Home during the screensaver. Left to the system, it wakes the TV and shows the TV's own home
     * screen for a moment. So the launcher is opened underneath first, and then a Back press, which
     * screensavers end on, uncovers it.
     */
    private fun wakeToLauncher() {
        if (!openLauncher() || !performGlobalAction(GLOBAL_ACTION_BACK)) { systemHome(); return }
        handler.removeCallbacks(stillAsleep)
        handler.postDelayed(stillAsleep, WAKE_TIMEOUT_MS)
    }

    /** Hands Home to the system: it wakes the TV if needed and opens the default home screen. */
    private fun systemHome() {
        keys.passSystemPress(SystemClock.uptimeMillis())   // the press this makes may come back through here
        performGlobalAction(GLOBAL_ACTION_HOME)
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

    private companion object {
        /** "Screensaver stopped" arrives up to a second after a wake that worked. */
        const val WAKE_TIMEOUT_MS = 2500L
    }
}

/** Decides what happens to each part (down, repeats, up) of a Home press. */
class HomeKeyFilter {
    enum class Action { PASS, SWALLOW, WAIT, OPEN, WAKE }

    /** Set by the service while the screensaver runs. */
    @Volatile var dreaming = false

    /** Who a press belongs to, from its start to its release. Until one is seen whole: the system. */
    private enum class Press { SYSTEM, SHORT, HELD, WAKE }
    private var press = Press.SYSTEM
    private var passUntil = 0L

    fun onDown(repeat: Int, now: Long): Action {
        if (repeat == 0) press = when {
            now < passUntil -> Press.SYSTEM
            dreaming -> Press.WAKE
            else -> Press.SHORT
        }
        return when {
            press == Press.SYSTEM -> Action.PASS
            repeat > 0 -> Action.SWALLOW
            press == Press.WAKE -> Action.WAKE
            else -> Action.WAIT
        }
    }

    /** A short press opens the launcher on release, so that a long one can mean something else. */
    fun onUp(): Action {
        val action = when (press) {
            Press.SYSTEM -> Action.PASS
            Press.SHORT -> Action.OPEN
            Press.HELD, Press.WAKE -> Action.SWALLOW
        }
        press = Press.SYSTEM   // over; a stray release is not ours
        return action
    }

    /** The service is about to press Home itself: that press, within a second, is the system's. */
    fun passSystemPress(now: Long) { passUntil = now + 1000 }

    /** The key has been down for a while: true if this is a long press of ours. */
    fun onHeld(): Boolean {
        if (press == Press.SHORT) press = Press.HELD
        return press == Press.HELD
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
