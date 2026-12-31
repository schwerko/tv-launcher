package com.azura.tvlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.widget.ImageView
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.TransitionDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.window.OnBackInvokedDispatcher
import android.widget.EditText
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : Activity() {

    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var adapter: AppAdapter

    private lateinit var grid: RecyclerView
    private lateinit var clockView: TextView
    private lateinit var dateView: TextView
    private lateinit var weatherTemp: TextView
    private lateinit var weatherDesc: TextView
    private lateinit var sunTimes: TextView
    private lateinit var newsScroll: View
    private lateinit var newsRow: LinearLayout
    private lateinit var releasesBlock: View
    private lateinit var releasesRow: LinearLayout
    private lateinit var releasesTitle: TextView
    private lateinit var footballBlock: View
    private lateinit var footballRow: LinearLayout
    private lateinit var footballTitle: TextView
    private var lastFootballAt = 0L
    private var footballBusy = false
    private var footballWeek: List<Football.Match> = emptyList()
    private lateinit var haScroll: View
    private lateinit var haRow: LinearLayout
    private lateinit var tonightCard: View
    private lateinit var agendaScroll: View
    private lateinit var agendaRow: LinearLayout
    private lateinit var agendaStatus: TextView
    private lateinit var settingsButton: TextView
    private lateinit var supportButton: TextView
    private lateinit var wallpaperCredit: TextView

    private var allApps: List<AppInfo> = emptyList()
    private var settingsPosition = 0
    private var homeLayout: List<Entry> = emptyList()
    private var lastWeatherAt = 0L
    private var weatherShown = false
    private var lastAgendaAt = 0L
    private var agendaEvents: List<CalendarService.Event>? = null
    private var agendaDay: LocalDate? = null
    private var lastNewsAt = 0L
    /** True between onStart and onStop: the home screen is what is on the TV. (Android pauses the screen briefly to hand it a new intent, so pause and resume would not do.) */
    private var inFront = false
    private var lastReleasesAt = 0L
    private var releasesBusy = false
    private var lastTonightAt = 0L
    private var tonightBusy = false

    private var ha: HomeAssistant? = null
    private var haEntities: List<HomeAssistant.Entity> = emptyList()
    private var lastHaAt = 0L
    private var haBusy = false
    private var haFailed = false
    private val haTick = object : Runnable {
        override fun run() {
            refreshHa(force = false)
            handler.postDelayed(this, HA_TICK_MS)
        }
    }
    private val haResync = Runnable { refreshHa(force = true) }

    private var assistant: Assistant? = null
    private var askDialog: AskDialog? = null

    private var cielo: CieloClient? = null

    // Mitsubishi Comfort (Kumo) units: when any are set up, the AC card controls them instead of Cielo.
    private var kumoUnits: List<KumoClient.Unit> = emptyList()
    private var kumoStatus: Map<String, KumoClient.Status> = emptyMap()
    private var kumoProfiles: Map<String, KumoClient.Profile> = emptyMap()
    private var kumoLastMode: MutableMap<String, String> = HashMap()
    private var kumoBusy = false
    private var kumoRelocating = false
    private var kumoCloud: KumoClient.Cloud? = null
    private var kumoCloudExpired = false

    /** Units without a local key are controlled through Mitsubishi's cloud. */
    private fun KumoClient.Unit.viaCloud() = password.isBlank() || cryptoSerial.isBlank()

    private fun cloud(): KumoClient.Cloud? =
        kumoCloud ?: prefs.kumoRefresh.takeIf { it.isNotBlank() }?.let { r ->
            KumoClient.Cloud(r) { prefs.kumoRefresh = it }.also { kumoCloud = it }
        }

    private suspend fun kumoStatusOf(u: KumoClient.Unit): KumoClient.Status? =
        if (!u.viaCloud()) KumoClient.status(u) else try {
            cloud()?.status(u.serial)
        } catch (e: KumoClient.AuthException) {
            kumoCloudExpired = true; null
        }

    private suspend fun kumoProfileOf(u: KumoClient.Unit): KumoClient.Profile? =
        if (!u.viaCloud()) KumoClient.profile(u) else runCatching { cloud()?.profile(u.serial) }.getOrNull()
    private val kumoActive: Boolean get() = kumoUnits.isNotEmpty()
    private val kumoUnit: KumoClient.Unit? get() = kumoUnits.firstOrNull { it.serial == prefs.kumoSelected } ?: kumoUnits.firstOrNull()
    private var acDevice: CieloClient.Device? = null
    private var acDevices: List<CieloClient.Device> = emptyList()
    private var lastAcAt = 0L
    private var acBusy = false

    private var wallpaperPhotos: List<WorldPhotos.Photo> = emptyList()
    private var wallpaperIndex = -1
    private var wallpaperListAt = 0L
    private var wallpaperSource = ""
    private var currentBackground: Drawable? = null

    private val acTick = object : Runnable {
        override fun run() {
            refreshAc(force = false)
            handler.postDelayed(this, AC_TICK_MS)
        }
    }
    private val acResync = Runnable { refreshAc(force = true) }

    private val wallpaperRetry = Runnable { refreshWallpaper(force = true) }

    private val slide = object : Runnable {
        override fun run() {
            advanceWallpaper()
            handler.postDelayed(this, SLIDE_INTERVAL_MS)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 1000)
        }
    }

    /** Keeps weather, calendar, news and Tonight current while the home screen stays open. */
    private val widgetTick = object : Runnable {
        override fun run() {
            refreshWidgets(force = false, background = true)
            handler.postDelayed(this, WIDGET_TICK_MS)
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = loadApps()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        // The theme has to be chosen before any view is created.
        if (isDark) setTheme(R.style.Theme_Launcher_Dark)
        // See-through cards are the same theme with thinner colours laid over it.
        when (prefs.cardStyle) {
            CARDS_GLASS -> theme.applyStyle(if (isDark) R.style.GlassMoreDark else R.style.GlassMore, true)
            CARDS_CLEAR -> theme.applyStyle(if (isDark) R.style.GlassClearDark else R.style.GlassClear, true)
        }
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        grid = findViewById(R.id.grid)
        clockView = findViewById(R.id.clock)
        dateView = findViewById(R.id.date)
        weatherTemp = findViewById(R.id.weatherTemp)
        weatherDesc = findViewById(R.id.weatherDesc)
        sunTimes = findViewById(R.id.sunTimes)
        newsScroll = findViewById(R.id.newsScroll)
        newsRow = findViewById(R.id.newsRow)
        releasesBlock = findViewById(R.id.releasesBlock)
        releasesRow = findViewById(R.id.releasesRow)
        releasesTitle = findViewById(R.id.releasesTitle)
        releasesTitle.setOnClickListener { chooseReleasesMode() }
        footballBlock = findViewById(R.id.footballBlock)
        footballRow = findViewById(R.id.footballRow)
        footballTitle = findViewById(R.id.footballTitle)
        footballTitle.setOnClickListener { chooseLeague() }
        haScroll = findViewById(R.id.haScroll)
        haRow = findViewById(R.id.haRow)
        tonightCard = findViewById(R.id.tonightCard)
        agendaScroll = findViewById(R.id.agendaScroll)
        agendaRow = findViewById(R.id.agendaRow)
        agendaStatus = findViewById(R.id.agendaStatus)
        settingsButton = findViewById(R.id.settingsButton)
        wallpaperCredit = findViewById(R.id.wallpaperCredit)
        if (isDark) {
            // The weather symbol is a colour emoji; draw it in greyscale to match the theme.
            val grey = android.graphics.Paint().apply {
                colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
            }
            weatherTemp.setLayerType(View.LAYER_TYPE_HARDWARE, grey)
        }

        adapter = AppAdapter(onClick = ::openTile, onLongClick = ::showTileOptions,
            restAlpha = when (prefs.cardStyle) { CARDS_GLASS -> TILE_GLASS; CARDS_CLEAR -> TILE_CLEAR; else -> 255 })
        grid.layoutManager = GridLayoutManager(this, spanCount())
        grid.adapter = adapter
        // The grid sits in the page's NestedScrollView and shows all its rows; the page scrolls instead.
        // (A plain ScrollView passes the remaining screen height to the grid, which then lays out
        // only the rows that fit and scrolls inside itself, drawing over the rows above.)
        grid.isNestedScrollingEnabled = false
        grid.itemAnimator = null

        // With "Support this app" on top, the list still opens on the first real setting.
        settingsButton.setOnClickListener { settingsPosition = if (supportOnTop()) 1 else 0; showSettings() }
        supportButton = findViewById(R.id.supportButton)
        supportButton.setOnClickListener { showSupport() }
        // Left from Ask stays put, instead of dropping into whichever tile lies below and to the left.
        findViewById<View>(R.id.askButton).nextFocusLeftId = R.id.askButton
        supportButton.setOnFocusChangeListener { v, focused ->
            val scale = if (focused) 1.08f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
        }
        // Shown until someone puts it away; people who paid for the app are never asked on the home screen.
        supportButton.visibility =
            if (Support.URL.isNotBlank() && !prefs.supportTucked && EarlyBuyer.markedBy(this) == null) View.VISIBLE else View.GONE
        fenceHeaderRight()
        findViewById<TextView>(R.id.askButton).apply {
            setOnClickListener { openAsk() }
            setOnFocusChangeListener { v, focused ->
                val scale = if (focused) 1.08f else 1f
                v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
            }
        }
        kumoUnits = prefs.kumoUnits
        setupAcCard()
        setupMediaCard()
        tonightCard.setOnClickListener { showTonightDetails() }
        tonightCard.setOnFocusChangeListener { v, focused ->
            val scale = if (focused) 1.02f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
        }
        settingsButton.setOnFocusChangeListener { v, focused ->
            val scale = if (focused) 1.08f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)

        // From Android 13 the system routes Back through this callback instead of onBackPressed()
        // once the app targets 33+ (and predictive back is on by default when targeting 36).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { onBack() }
        }

        NavSounds.muted = !prefs.navSounds
        NavSounds.attach(window, wrapKeys = false)

        // The header stays fixed; when focus returns to it, bring the rows back to the top.
        val page = findViewById<View>(R.id.page)
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, now ->
            var v: View? = now
            while (v != null && v !== page) v = v.parent as? View
            val scroller = page as androidx.core.widget.NestedScrollView
            if (now != null && v == null) scroller.smoothScrollTo(0, 0)
            // After the scroll view's own adjustment, which stops as soon as the item touches the edge.
            else if (now != null) scroller.post { settle(scroller, now); settleRow(now) }
        }

        loadApps()
        startUp()
        // A theme chosen in Settings restarts the screen: come back to the list where it was left.
        resumeSettingsAt?.let { position ->
            resumeSettingsAt = null
            settingsPosition = position
            showSettings()
        }
    }

    /** The welcome guide on the first launch, or picked up again where it was left. */
    private fun startUp() {
        val configured = prefs.icsUrl.isNotBlank() || prefs.geminiApiKey.isNotBlank() ||
            prefs.claudeApiKey.isNotBlank() || prefs.cieloApiKey.isNotBlank() || prefs.city.isNotBlank()
        val firstLaunch = !prefs.hintShown && !configured
        prefs.hintShown = true
        when {
            prefs.homeAwaiting -> Unit   // back from Android's settings: onResume carries on
            prefs.guideStep > 0 -> showGuide(prefs.guideStep)
            firstLaunch -> showGuide(GUIDE_WELCOME)
            // People who already used the app before this option existed hear about it once.
            !prefs.homeOffered && homeButtonUseful() && !HomeButton.isRunning(this) -> showHomeButtonOffer()
            // Once, for the people who paid for the app before it became free.
            !prefs.thanksShown && EarlyBuyer.markedBy(this) != null -> {
                prefs.thanksShown = true
                dialog().setTitle(R.string.thanks_title).setMessage(R.string.thanks_body)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
        refreshWidgets(force = false)
        handler.removeCallbacks(widgetTick)
        handler.postDelayed(widgetTick, WIDGET_TICK_MS)
        refreshWallpaper(force = false)
        handler.removeCallbacks(acTick)
        handler.post(acTick)
        handler.removeCallbacks(haTick)
        handler.post(haTick)
        startMediaWatch()
        if (prefs.homeAwaiting) homeButtonSettingsDone()
        handler.removeCallbacks(homeButtonCheck)
        handler.postDelayed(homeButtonCheck, HOME_CHECK_MS)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(widgetTick)
        handler.removeCallbacks(slide)
        handler.removeCallbacks(wallpaperRetry)
        handler.removeCallbacks(acTick)
        handler.removeCallbacks(acResync)
        handler.removeCallbacks(haTick)
        handler.removeCallbacks(haResync)
        handler.removeCallbacks(homeButtonCheck)
        // The setup page lives only while its screen is open; leaving the launcher closes both.
        setupDialog?.dismiss()
        setupServer?.stop()
        setupServer = null
        stopMediaWatch()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(packageReceiver)
        askDialog?.release()
        scope.cancel()
    }

    /** The launcher is home: Back should not close it (pre-33 path; see onCreate for 33+). */
    @Deprecated("Deprecated in Java")
    @Suppress("GestureBackNavigation")
    override fun onBackPressed() = onBack()

    /** Back puts down a tile that is being moved; otherwise it returns to the first tile. */
    private fun onBack() {
        if (movingKey != null) endMove() else toSectionStart()
    }

    /**
     * Back to the beginning of the section the highlight is in: from a card in a row to that
     * row's first card, from an app to the first app. From a row's first card, or from anywhere
     * else, it goes to the first app, which is where the screen starts.
     */
    private fun toSectionStart() {
        val focused = currentFocus
        var p = focused?.parent
        while (p != null && p !is android.widget.HorizontalScrollView) p = p.parent
        val row = p as? android.widget.HorizontalScrollView
        val strip = row?.getChildAt(0) as? android.view.ViewGroup
        val first = strip?.let { s -> (0 until s.childCount).map { s.getChildAt(it) }.firstOrNull { it.isFocusable && it.visibility == View.VISIBLE } }
        if (row != null && first != null && first !== focused) {
            row.smoothScrollTo(0, 0)
            first.requestFocus()
            return
        }
        // Leaving the rows for the apps: every row goes back to its beginning too.
        fun rewind(view: View, depth: Int) {
            if (view is android.widget.HorizontalScrollView) view.smoothScrollTo(0, 0)
            else if (view is android.view.ViewGroup && view !== grid && depth < 3) for (i in 0 until view.childCount) rewind(view.getChildAt(i), depth + 1)
        }
        rewind(findViewById(R.id.page), 0)
        focusFirstTile()
    }

    /**
     * Home pressed while the home screen is already showing (the Home button service, or Android
     * itself when this is the default home, starts the activity again): go back to the beginning
     * of the section the highlight is in, as Back does (see [toSectionStart]). Coming home from
     * another app is not this: then everything stays where it was left.
     */
    override fun onStart() {
        super.onStart()
        inFront = true
    }

    override fun onStop() {
        inFront = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!inFront) return
        // Home also leaves Settings and whatever menu is open under it, as someone reaching for Home expects.
        inSettings = false
        shownDialogs.toList().forEach { runCatching { it.dismiss() } }
        if (movingKey != null) endMove()
        toSectionStart()
    }

    private fun focusFirstTile() {
        grid.getChildAt(0)?.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            (currentFocus?.tag as? Tile)?.let { showTileOptions(it); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---- apps -----------------------------------------------------------------------------

    private fun spanCount(): Int {
        val dm = resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val tileDp = resources.getDimension(R.dimen.tile_width) / dm.density
        val paddingDp = 2 * resources.getDimension(R.dimen.screen_padding_h) / dm.density
        return ((widthDp - paddingDp) / tileDp).toInt().coerceAtLeast(3)
    }

    private fun loadApps() {
        scope.launch {
            allApps = withContext(Dispatchers.IO) { AppRepository.load(this@MainActivity) }
            applyFilter()
        }
    }

    /** The saved order, or before anything was rearranged: the apps once pinned, then the rest by name. */
    private fun savedLayout(): List<Entry> = prefs.layout.takeIf { it.isNotBlank() }?.let { HomeLayout.parse(it) }
        ?: allApps.filter { it.packageName in prefs.pinned }.map { Entry.App(it.packageName) }

    private fun shown(e: Entry): Boolean = when (e) {
        is Entry.App -> e.pkg !in prefs.hidden
        is Entry.Group -> e.folder.apps.any { it !in prefs.hidden }
    }

    /** Redraws the grid; [focusKey] names the tile that should have the highlight afterwards. */
    private fun applyFilter(focusKey: String? = null) {
        // An unfinished scan must not be taken for "everything was uninstalled".
        if (allApps.isEmpty()) return
        val byPackage = allApps.associateBy { it.packageName }
        val hidden = prefs.hidden
        homeLayout = HomeLayout.sync(savedLayout(), allApps.map { it.packageName })
        val tiles = homeLayout.filter(::shown).mapNotNull { e ->
            when (e) {
                is Entry.App -> byPackage[e.pkg]?.let { Tile.App(it) }
                is Entry.Group -> Tile.Group(e.folder.id, e.folder.name, e.folder.apps.filter { it !in hidden }.mapNotNull { byPackage[it] })
            }
        }
        val focusInGrid = currentFocus?.let { grid.findContainingItemView(it) != null } ?: false
        adapter.submitList(tiles) {
            grid.post {
                val wanted = focusKey?.let { key -> tiles.indexOfFirst { it.key == key } }?.takeIf { it >= 0 }
                when {
                    wanted != null -> grid.layoutManager?.findViewByPosition(wanted)?.requestFocus()
                    !focusInGrid -> (grid.getChildAt(0) ?: grid).requestFocus()
                }
            }
        }
    }

    private fun changeLayout(next: List<Entry>, focusKey: String? = null) {
        if (allApps.isEmpty()) return
        prefs.layout = HomeLayout.toJson(next)
        applyFilter(focusKey)
    }

    private fun entryOf(tile: Tile): Entry? = homeLayout.firstOrNull { e ->
        when (tile) {
            is Tile.App -> e is Entry.App && e.pkg == tile.app.packageName
            is Tile.Group -> e is Entry.Group && e.folder.id == tile.id
        }
    }

    private fun openTile(tile: Tile) = when (tile) {
        is Tile.App -> launchApp(tile.app)
        is Tile.Group -> showFolder(tile)
    }

    // ---- moving tiles ---------------------------------------------------------------------

    /** The tile being moved with the arrow keys, by its key; null when not moving. */
    private var movingKey: String? = null
    private var swallowKeyUp = 0

    private fun startMove(tile: Tile) {
        movingKey = tile.key
        val name = when (tile) { is Tile.App -> tile.app.label; is Tile.Group -> tile.name }
        findViewById<TextView>(R.id.appsHeader).apply {
            text = getString(R.string.move_hint, name)
            setTextColor(themeColor(R.attr.tlAccent))
        }
    }

    private fun endMove() {
        movingKey = null
        findViewById<TextView>(R.id.appsHeader).apply {
            setText(R.string.all_apps)
            setTextColor(themeColor(R.attr.tlTextSecondary))
        }
    }

    private fun moveBy(delta: Int) {
        val key = movingKey ?: return
        val tiles = adapter.currentList
        val from = tiles.indexOfFirst { it.key == key }
        if (from < 0) { endMove(); return }
        val to = (from + delta).coerceIn(0, tiles.size - 1)
        if (to != from) changeLayout(HomeLayout.move(homeLayout, ::shown, from, to), focusKey = key)
    }

    /** While a tile is being moved, the arrows move it and OK puts it down (Back too: see [onBack]). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowKeyUp) { swallowKeyUp = 0; return true }
        // Sounds off: an arrow nothing wanted is moved here, quietly, before Android moves it with a click.
        if (movingKey == null) return NavSounds.dispatch(window.decorView, event) { super.dispatchKeyEvent(it) }
        val span = (grid.layoutManager as GridLayoutManager).spanCount
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            KeyEvent.KEYCODE_DPAD_UP -> -span
            KeyEvent.KEYCODE_DPAD_DOWN -> span
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 0
            // Everything else, Back included, takes its usual course.
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (delta != 0) moveBy(delta)
            else if (event.repeatCount == 0) { endMove(); swallowKeyUp = event.keyCode }
        }
        return true
    }

    // ---- folders --------------------------------------------------------------------------

    private var folderDialog: AlertDialog? = null

    private fun showFolder(group: Tile.Group) {
        val list = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, FOLDER_COLUMNS)
            val pad = (12 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
            clipToPadding = false
            itemAnimator = null
        }
        val inside = AppAdapter(
            onClick = { tile -> folderDialog?.dismiss(); openTile(tile) },
            onLongClick = { tile -> (tile as? Tile.App)?.let { folderDialog?.dismiss(); showAppOptions(it.app, inFolder = true) } },
        )
        list.adapter = inside
        inside.submitList(group.apps.map { Tile.App(it) })
        folderDialog = dialog().setTitle(group.name).setView(list)
            .setNegativeButton(R.string.phone_setup_close, null)
            .setOnDismissListener { folderDialog = null }
            .show()
        list.post { list.getChildAt(0)?.requestFocus() }
    }

    private fun showFolderOptions(group: Tile.Group) {
        val entry = entryOf(group) ?: return
        val items = arrayOf(getString(R.string.move), getString(R.string.move_to_front),
            getString(R.string.folder_rename), getString(R.string.folder_remove))
        dialog().setTitle(group.name).setItems(items) { _, which ->
            when (which) {
                0 -> startMove(group)
                1 -> changeLayout(HomeLayout.toFront(homeLayout, entry), focusKey = group.key)
                2 -> promptName(getString(R.string.folder_rename), group.name) { name ->
                    changeLayout(HomeLayout.rename(homeLayout, group.id, name), focusKey = group.key)
                }
                3 -> changeLayout(HomeLayout.dissolve(homeLayout, group.id), focusKey = group.apps.firstOrNull()?.packageName)
            }
        }.show()
    }

    private fun chooseFolder(app: AppInfo) {
        val folders = homeLayout.filterIsInstance<Entry.Group>().map { it.folder }.filter { app.packageName !in it.apps }
        val items = folders.map { it.name } + getString(R.string.folder_new)
        dialog().setTitle(getString(R.string.folder_add_title, app.label)).setItems(items.toTypedArray()) { _, which ->
            val folder = folders.getOrNull(which)
            if (folder != null) {
                changeLayout(HomeLayout.addToFolder(homeLayout, app.packageName, folder.id), focusKey = "folder:${folder.id}")
            } else promptName(getString(R.string.folder_name_prompt), "") { name ->
                val id = HomeLayout.newId(homeLayout)
                changeLayout(HomeLayout.newFolder(homeLayout, app.packageName, id, name), focusKey = "folder:$id")
            }
        }.show()
    }

    /** A short name typed with the remote; an empty one is ignored. */
    private fun promptName(title: String, current: String, onDone: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(current)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSelection(text.length)
        }
        dialog().setTitle(title).setView(padded(input))
            .setPositiveButton(android.R.string.ok) { _, _ -> input.text.toString().trim().take(24).takeIf { it.isNotEmpty() }?.let(onDone) }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
            .show()
        input.requestFocus()
    }

    private fun launchApp(app: AppInfo) {
        val pm = packageManager
        val candidates = listOf(
            app.launchIntent,
            pm.getLeanbackLaunchIntentForPackage(app.packageName),
            pm.getLaunchIntentForPackage(app.packageName),
        )
        for (intent in candidates) {
            if (intent == null) continue
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(this, getString(R.string.cannot_open, app.label), Toast.LENGTH_SHORT).show()
    }

    private fun showTileOptions(tile: Tile) = when (tile) {
        is Tile.App -> showAppOptions(tile.app, inFolder = false)
        is Tile.Group -> showFolderOptions(tile)
    }

    private fun showAppOptions(app: AppInfo, inFolder: Boolean) {
        val pkg = app.packageName
        val items: List<Pair<String, () -> Unit>> = (if (inFolder) listOf<Pair<String, () -> Unit>>(
            getString(R.string.folder_take_out) to { changeLayout(HomeLayout.removeFromFolder(homeLayout, pkg), focusKey = pkg) },
            getString(R.string.folder_move_other) to { chooseFolder(app) },
        ) else listOf<Pair<String, () -> Unit>>(
            getString(R.string.move) to { startMove(Tile.App(app)) },
            getString(R.string.move_to_front) to { changeLayout(HomeLayout.toFront(homeLayout, Entry.App(pkg)), focusKey = pkg) },
            getString(R.string.folder_add) to { chooseFolder(app) },
        )) + listOf<Pair<String, () -> Unit>>(
            getString(R.string.hide_app) to {
                prefs.hidden = prefs.hidden + pkg
                applyFilter()
            },
            getString(R.string.app_info) to {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
            },
            getString(R.string.uninstall) to { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))) },
        )
        dialog().setTitle(app.label)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .show()
    }

    // ---- settings -------------------------------------------------------------------------

    private fun showSettings() {
        val city = prefs.city.ifBlank { getString(R.string.city_default, WeatherService.defaultCity()) }
        val unit = if (prefs.fahrenheit) "°F" else "°C"
        val background = when (prefs.wallpaper) {
            WallpaperService.NONE -> getString(R.string.background_none)
            WallpaperService.COMMONS -> getString(R.string.background_commons)
            WallpaperService.UNSPLASH -> getString(R.string.background_unsplash)
            else -> getString(R.string.background_custom)
        }
        // The tip page heads the list until it is put away; after that it sits near the bottom.
        val support: Pair<String, () -> Unit> = getString(R.string.setting_support) to { showSupport() }
        val items: List<Pair<String, () -> Unit>> = listOfNotNull(if (supportOnTop()) support else null) + listOf<Pair<String, () -> Unit>>(
            getString(R.string.setting_city, city) to {
                promptText(getString(R.string.city_prompt), prefs.city, getString(R.string.city_hint)) {
                    prefs.city = it
                    refreshWidgets(force = true)
                }
            },
            getString(R.string.setting_unit, unit) to {
                prefs.fahrenheit = !prefs.fahrenheit
                refreshWidgets(force = true)
            },
            getString(R.string.setting_ics, prefs.calendars.size.let {
                if (it == 0) getString(R.string.not_set) else resources.getQuantityString(R.plurals.cal_count, it, it)
            }) to { showCalendarSettings() },
            getString(R.string.setting_news, newsSummary()) to { showNewsChooser() },
        ) + listOfNotNull<Pair<String, () -> Unit>>(
            if (BuildConfig.SPORTS_TRIAL) getString(R.string.setting_football,
                getString(if (prefs.footballEnabled) R.string.releases_on else R.string.releases_off)) to {
                prefs.footballEnabled = !prefs.footballEnabled
                lastFootballAt = 0L
                refreshFootball(force = false)
            } else null,
            if (BuildConfig.TMDB_TRIAL) getString(R.string.setting_releases, getString(when {
                prefs.tmdbKey.isBlank() -> R.string.releases_needs_key
                prefs.releasesEnabled -> R.string.releases_on
                else -> R.string.releases_off
            })) to {
                if (prefs.tmdbKey.isBlank()) showPhoneSetup() else {
                    prefs.releasesEnabled = !prefs.releasesEnabled
                    refreshReleases(force = true)
                }
            } else null,
        ) + listOf<Pair<String, () -> Unit>>(
            getString(R.string.setting_ha, if (prefs.haUrl.isBlank()) getString(R.string.not_set) else prefs.haUrl.removePrefix("http://").removePrefix("https://")) to {
                showHaSettings()
            },
            getString(R.string.setting_tonight, getString(when {
                !prefs.tonightEnabled -> R.string.tonight_off
                prefs.geminiApiKey.isBlank() && prefs.claudeApiKey.isBlank() -> R.string.tonight_needs_key
                else -> R.string.tonight_on
            })) to {
                prefs.tonightEnabled = !prefs.tonightEnabled
                refreshTonight(force = false)
            },
            getString(R.string.setting_tonight_interests,
                prefs.tonightInterests.ifEmpty { listOf(getString(R.string.tonight_interests_any)) }.joinToString(", ").let {
                    if (it.length > 40) it.take(39) + "…" else it
                }) to { showTonightInterests() },
            getString(R.string.setting_theme, getString(if (isDark) R.string.theme_dark else R.string.theme_photo)) to { showThemeChooser() },
            getString(R.string.setting_cards, getString(when (prefs.cardStyle) {
                CARDS_GLASS -> R.string.cards_glass_short
                CARDS_CLEAR -> R.string.cards_clear_short
                else -> R.string.cards_standard_short
            })) to { showCardStyleChooser() },
            getString(R.string.setting_background, background) to { showBackgroundChooser() },
            getString(R.string.setting_sounds, getString(if (prefs.navSounds) R.string.sounds_on else R.string.sounds_off)) to {
                prefs.navSounds = !prefs.navSounds
                NavSounds.muted = !prefs.navSounds
                currentFocus?.let(NavSounds::apply)
            },
            getString(R.string.setting_assistant, if (prefs.assistant == "gemini") "Gemini (free)" else "Claude") to {
                val choices = arrayOf(getString(R.string.assistant_gemini), getString(R.string.assistant_claude))
                dialog().setTitle(R.string.setting_assistant_title).setItems(choices) { _, which ->
                    prefs.assistant = if (which == 0) "gemini" else "claude"
                    resetAssistant()
                }.show()
            },
            getString(R.string.setting_gemini, if (prefs.geminiApiKey.isBlank()) getString(R.string.not_set) else getString(R.string.configured)) to {
                promptText(getString(R.string.gemini_prompt), prefs.geminiApiKey, "") {
                    prefs.geminiApiKey = it
                    resetAssistant()
                }
            },
            getString(R.string.setting_claude, if (prefs.claudeApiKey.isBlank()) getString(R.string.not_set) else getString(R.string.configured)) to {
                promptText(getString(R.string.claude_prompt), prefs.claudeApiKey, "sk-ant-…") {
                    prefs.claudeApiKey = it
                    resetAssistant()
                }
            },
            getString(R.string.setting_cielo, if (prefs.cieloApiKey.isBlank()) getString(R.string.not_set) else getString(R.string.configured)) to {
                promptText(getString(R.string.cielo_prompt), prefs.cieloApiKey, "") {
                    if (it != prefs.cieloApiKey) {
                        prefs.cieloApiKey = it
                        prefs.cieloToken = ""
                        prefs.cieloDevice = ""
                        cielo = null
                        acDevice = null
                        acDevices = emptyList()
                        acCard.visibility = View.GONE
                        refreshAc(force = true)
                    }
                }
            },
            getString(R.string.setting_kumo, if (kumoUnits.isEmpty()) getString(R.string.not_set) else resources.getQuantityString(R.plurals.kumo_units, kumoUnits.size, kumoUnits.size)) to {
                showKumoSettings()
            },
            getString(R.string.setting_media, getString(if (mediaListenerEnabled()) R.string.media_on else R.string.media_needs_access)) to {
                showMediaAccessHelp()
            },
            getString(R.string.setting_choose_apps, allApps.size - prefs.hidden.count { h -> allApps.any { it.packageName == h } }, allApps.size) to {
                showAppChooser()
            },
            getString(R.string.setting_unhide, prefs.hidden.size) to {
                prefs.hidden = emptySet()
                applyFilter()
            },
            getString(R.string.setting_phone_setup) to { showPhoneSetup() },
            getString(R.string.setting_backup) to { showPhoneSetup() },
            getString(R.string.setting_android) to { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }; Unit },
        ) + listOfNotNull<Pair<String, () -> Unit>>(
            if (homeButtonUseful() || HomeButton.isRunning(this)) {
                val on = HomeButton.isRunning(this)
                getString(R.string.setting_home_button, getString(if (on) R.string.home_button_on else R.string.home_button_off)) to {
                    if (on) confirmHomeButtonOff() else showHomeButtonOffer()
                }
            } else null,
            getString(R.string.setting_default_home) to { chooseDefaultHome() },
            stockHome()?.let { stock ->
                getString(R.string.setting_stock_home, stock.loadLabel(packageManager)) to { showStockHomeHelp(stock) }
            },
            getString(R.string.setting_guide) to { showGuide(GUIDE_WELCOME) },
            if (Support.URL.isNotBlank() && !supportOnTop()) support else null,
            getString(R.string.setting_about) to {
                dialog().setTitle(getString(R.string.about_title, getString(R.string.app_name), BuildConfig.VERSION_NAME))
                    .setMessage(getString(R.string.about_credits) + (if (BuildConfig.TMDB_TRIAL) "\n" + Releases.NOTICE else "") + "\n\n" + getString(R.string.privacy_body))
                    .setPositiveButton(android.R.string.ok, null)
                    // The show is for everyone, tip or no tip, so it has a door of its own here.
                    .setNeutralButton(R.string.about_show) { _, _ -> celebrate() }
                    .show()
                Unit
            },
        )
        inSettings = true
        dialog().setTitle(R.string.settings)
            .setOnCancelListener { inSettings = false }
            .setItems(items.map { hearted(it.first) }.toTypedArray()) { _, which ->
                settingsPosition = which
                openFrom(::showSettings) { items[which].second() }
            }
            .show()
            // Coming back from a sub-menu, the list is where it was left.
            .listView?.let { list ->
                val position = settingsPosition.coerceIn(0, items.size - 1)
                list.setSelection(position)
                // Opened afresh with the tip page on top: highlight the first real setting, but keep the line above it in view.
                if (position == 1 && supportOnTop()) list.post {
                    list.setSelectionFromTop(1, list.getChildAt(0)?.height ?: 0)
                }
            }
    }

    /**
     * Android's launcher picker, preceded by the computer steps when Google TV's own home is on:
     * that one outranks any installed app, so the picker alone doesn't change the Home button.
     */
    private fun chooseDefaultHome() {
        val openPicker = {
            runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
                .onFailure { Toast.makeText(this, R.string.no_home_settings, Toast.LENGTH_LONG).show() }
        }
        val stock = stockHome()
        if (stock == null || !stock.enabled) { openPicker(); return }
        dialog().setTitle(R.string.setting_default_home)
            .setMessage(getString(R.string.make_default_body, stock.loadLabel(packageManager), stock.packageName))
            .apply {
                if (homeButtonUseful() && !HomeButton.isRunning(this@MainActivity)) {
                    setNeutralButton(R.string.make_default_no_computer) { _, _ -> showHomeButtonOffer() }
                }
            }
            .setPositiveButton(R.string.make_default_picker) { _, _ -> openPicker() }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
            .show()
    }

    /** The home screen the TV came with (Google TV, or Android TV on older boxes), switched off or not. */
    private fun stockHome(): ApplicationInfo? = HomeButton.STOCK_HOMES.firstNotNullOfOrNull {
        runCatching { packageManager.getApplicationInfo(it, 0) }.getOrNull()
    }

    /**
     * The way back to the TV's own home screen. An app can't switch another one on, so when it
     * was turned off this opens its system page, which has the Enable button.
     */
    private fun showStockHomeHelp(stock: ApplicationInfo) {
        val label = stock.loadLabel(packageManager)
        val b = dialog().setTitle(getString(R.string.setting_stock_home, label))
            .setNegativeButton(android.R.string.cancel, backOneLevel)
        if (stock.enabled) {
            val hooked = HomeButton.isRunning(this)
            b.setMessage(getString(if (hooked) R.string.stock_home_hooked else R.string.stock_home_on, label))
                .setPositiveButton(R.string.stock_home_open) { _, _ ->
                    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(stock.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    // The Home button service would bring this launcher straight back, so it goes first.
                    turnHomeButtonOff {
                        runCatching { startActivity(home) }
                            .onFailure { Toast.makeText(this, getString(R.string.cannot_open, label), Toast.LENGTH_SHORT).show() }
                    }
                }
        } else {
            b.setMessage(getString(R.string.stock_home_off, label))
                .setPositiveButton(R.string.stock_home_open_page) { _, _ ->
                    val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${stock.packageName}"))
                    runCatching { startActivity(page) }
                        .onFailure { Toast.makeText(this, getString(R.string.cannot_open, label), Toast.LENGTH_SHORT).show() }
                }
        }
        b.show()
    }

    // ---- Home button (HomeButtonService) ----------------------------------------------------

    /** Only on a TV where Home goes to the TV's own home screen: elsewhere it already works or can't be caught. */
    private fun homeButtonUseful(): Boolean {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) || stockHome()?.enabled != true) return false
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName != packageName
    }

    /**
     * Says what the accessibility permission is used for and asks for a clear yes, as Google Play
     * requires, before Android's own screen. Leaving with Back or "Not now" changes nothing.
     */
    private fun showHomeButtonOffer() {
        prefs.homeOffered = true
        homeButtonDisclosure(dialog()).setNegativeButton(R.string.home_button_not_now, null).show()
    }

    private fun homeButtonDisclosure(b: AlertDialog.Builder): AlertDialog.Builder =
        b.setTitle(R.string.home_button_title).setIcon(R.mipmap.ic_launcher)
            .setMessage(R.string.home_button_disclosure)
            .setPositiveButton(R.string.home_button_agree) { _, _ -> showHomeButtonSteps(R.string.home_button_steps_title) }

    private fun showHomeButtonSteps(title: Int) {
        dialog().setTitle(title)
            .setMessage(getString(R.string.home_button_steps, getString(R.string.home_button_service)))
            .setPositiveButton(R.string.media_access_open) { _, _ ->
                prefs.homeAwaiting = true
                runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.onFailure {
                    prefs.homeAwaiting = false
                    Toast.makeText(this, R.string.home_button_no_settings, Toast.LENGTH_LONG).show()
                    resumeGuide()
                }
            }
            .setNegativeButton(R.string.home_button_not_now) { _, _ -> resumeGuide() }
            .setOnCancelListener { resumeGuide() }
            .show()
    }

    /** Back from Android's settings: say whether it worked, then carry on with the guide if it was running. */
    private fun homeButtonSettingsDone() {
        prefs.homeAwaiting = false
        if (!HomeButton.isRunning(this)) { showHomeButtonSteps(R.string.home_button_still_off); return }
        prefs.homeWanted = true
        if (prefs.guideStep > 0) { Toast.makeText(this, R.string.home_button_works, Toast.LENGTH_LONG).show(); resumeGuide(); return }
        dialog().setTitle(R.string.home_button_title_on).setMessage(R.string.home_button_works)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    /** Waits a little after opening: after a restart or an update Android needs a moment to start the service. */
    private val homeButtonCheck = Runnable {
        if (HomeButton.isRunning(this)) prefs.homeWanted = true
        else if (prefs.homeWanted) {
            prefs.homeWanted = false   // ask once each time it goes missing
            if (homeButtonUseful()) dialog().setTitle(R.string.home_button_lost_title).setMessage(R.string.home_button_lost)
                .setPositiveButton(R.string.home_button_turn_on) { _, _ -> showHomeButtonOffer() }
                .setNegativeButton(R.string.home_button_leave_off, null)
                .show()
        }
    }

    private fun confirmHomeButtonOff() {
        dialog().setTitle(R.string.home_button_off_title).setMessage(R.string.home_button_off_body)
            .setPositiveButton(R.string.home_button_turn_off) { _, _ ->
                turnHomeButtonOff { Toast.makeText(this, R.string.home_button_is_off, Toast.LENGTH_SHORT).show() }
            }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
            .show()
    }

    /** Runs [then] once the service has stopped (at once when it wasn't running). */
    private fun turnHomeButtonOff(then: () -> Unit) {
        prefs.homeWanted = false
        if (!HomeButton.isRunning(this)) { then(); return }
        HomeButton.turnOff(this)
        scope.launch {
            repeat(20) { if (HomeButton.isRunning(this@MainActivity)) delay(HOME_OFF_POLL_MS) }
            if (HomeButton.isRunning(this@MainActivity)) {
                Toast.makeText(this@MainActivity, R.string.home_button_stuck, Toast.LENGTH_LONG).show()
            } else then()
        }
    }

    // ---- welcome guide --------------------------------------------------------------------

    private fun resumeGuide() {
        if (prefs.guideStep > 0) showGuide(GUIDE_DONE)
    }

    /** One short question per screen; each can be skipped, and Back returns to the one before. */
    private fun showGuide(step: Int) {
        val withHome = homeButtonUseful() && !HomeButton.isRunning(this)
        if (step == GUIDE_APPS && allApps.isEmpty() || step == GUIDE_HOME && !withHome) { showGuide(step + 1); return }
        prefs.guideStep = step
        val next = { showGuide(step + 1) }
        val b = dialog().setOnCancelListener {
            when (step) {
                GUIDE_WELCOME, GUIDE_DONE -> prefs.guideStep = 0
                else -> showGuide(step - 1)
            }
        }
        val questions = if (withHome) 5 else 4
        fun title(text: Int) = getString(R.string.guide_step, step - GUIDE_WELCOME, questions, getString(text))
        when (step) {
            GUIDE_WELCOME -> b.setTitle(R.string.guide_welcome).setMessage(R.string.guide_welcome_body)
                .setPositiveButton(R.string.guide_start) { _, _ -> next() }
                .setNegativeButton(R.string.home_button_not_now) { _, _ -> prefs.guideStep = 0 }
            GUIDE_CITY -> {
                val input = lineInput(prefs.city, getString(R.string.city_hint))
                b.setTitle(title(R.string.guide_city))
                    .setMessage(getString(R.string.guide_city_body, WeatherService.defaultCity()))
                    .setView(padded(input))
                    .setPositiveButton(R.string.guide_next) { _, _ ->
                        val city = input.text.toString().trim()
                        if (city != prefs.city) { prefs.city = city; refreshWidgets(force = true) }
                        next()
                    }
                    .setNegativeButton(R.string.guide_skip) { _, _ -> next() }
            }
            GUIDE_UNIT -> b.setTitle(title(R.string.guide_unit))
                .setSingleChoiceItems(arrayOf("°F", "°C"), if (prefs.fahrenheit) 0 else 1) { d, which ->
                    d.dismiss()
                    if (prefs.fahrenheit != (which == 0)) { prefs.fahrenheit = which == 0; refreshWidgets(force = true) }
                    next()
                }
                .setNegativeButton(R.string.guide_skip) { _, _ -> next() }
            GUIDE_BACKGROUND -> {
                val sources = listOf(WallpaperService.COMMONS, WallpaperService.NONE)
                b.setTitle(title(R.string.setting_background_title))
                    .setSingleChoiceItems(arrayOf(getString(R.string.background_commons), getString(R.string.background_none)),
                        sources.indexOf(prefs.wallpaper)) { d, which ->
                        d.dismiss()
                        if (prefs.wallpaper != sources[which]) { prefs.wallpaper = sources[which]; refreshWallpaper(force = true) }
                        next()
                    }
                    .setNegativeButton(R.string.guide_skip) { _, _ -> next() }
            }
            GUIDE_APPS -> b.setTitle(title(R.string.choose_apps_title))
                .setItems(arrayOf(getString(R.string.guide_apps_keep), getString(R.string.guide_apps_choose))) { _, which ->
                    if (which == 0) next()
                    else appChecklist(dialog(), R.string.guide_next, next).setTitle(R.string.choose_apps_title)
                        .setOnCancelListener { showGuide(step) }
                        .show()
                }
            GUIDE_HOME -> {
                prefs.homeOffered = true
                homeButtonDisclosure(b).setTitle(title(R.string.home_button_title))
                    .setNegativeButton(R.string.home_button_not_now) { _, _ -> next() }
            }
            else -> {
                prefs.guideStep = 0
                b.setTitle(R.string.guide_done).setMessage(R.string.guide_done_body)
                    .setPositiveButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.setting_phone_setup) { _, _ -> showPhoneSetup() }
            }
        }
        b.show()
    }

    /** The tip page as a QR code. A tip is voluntary and changes nothing in the app. */
    private fun showSupport() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_phone_setup, null)
        view.findViewById<ImageView>(R.id.setupQr).setImageBitmap(qrBitmap(Support.URL, 512))
        view.findViewById<TextView>(R.id.setupText).setText(R.string.support_text)
        view.findViewById<TextView>(R.id.setupAddress).text = Support.URL.removePrefix("https://")
        view.findViewById<TextView>(R.id.setupCode).visibility = View.GONE
        view.findViewById<TextView>(R.id.setupStatus).apply {
            if (EarlyBuyer.markedBy(this@MainActivity) != null) setText(R.string.support_bought) else visibility = View.GONE
        }
        val b = dialog().setTitle(R.string.support_title).setView(view)
            .setPositiveButton(R.string.phone_setup_close, null)
            .setNeutralButton(R.string.support_sent) { _, _ -> tuckSupport(); celebrate() }
        // Putting the button away is open to everyone, tip or no tip.
        if (!prefs.supportTucked) b.setNegativeButton(R.string.support_hide) { _, _ ->
            tuckSupport()
            Toast.makeText(this, R.string.support_hidden, Toast.LENGTH_LONG).show()
        }
        b.show()
    }

    /**
     * Brings the highlighted item fully into view with room to spare. Left to itself the page
     * scrolls only until the item touches the edge, which cuts off its outline (it grows a little
     * when highlighted) and its label at the bottom, and hides a row's heading at the top.
     */
    /** The same sideways, for a card in one of the rows: fully in view, with a slice of its neighbour showing. */
    private fun settleRow(focused: View) {
        var p = focused.parent
        while (p != null && p !is android.widget.HorizontalScrollView) p = p.parent
        val row = p as? android.widget.HorizontalScrollView ?: return
        val content = row.getChildAt(0) ?: return
        if (!focused.isAttachedToWindow || !focused.isFocused) return
        val r = android.graphics.Rect()
        focused.getDrawingRect(r)
        row.offsetDescendantRectToMyCoords(focused, r)
        val side = (SETTLE_SIDE_DP * resources.displayMetrics.density).toInt()
        val max = (content.right + row.paddingRight - row.width).coerceAtLeast(0)
        val target = when {
            r.width() + 2 * side > row.width -> r.left
            r.left - side < row.scrollX -> r.left - side
            r.right + side > row.scrollX + row.width -> r.right + side - row.width
            else -> return
        }.coerceIn(0, max)
        if (target != row.scrollX) row.smoothScrollTo(target, 0)
    }

    private fun settle(page: androidx.core.widget.NestedScrollView, focused: View) {
        val content = page.getChildAt(0) ?: return
        if (!focused.isAttachedToWindow || !focused.isFocused) return
        val r = android.graphics.Rect()
        focused.getDrawingRect(r)
        page.offsetDescendantRectToMyCoords(focused, r)
        val density = resources.displayMetrics.density
        val top = r.top - (SETTLE_ABOVE_DP * density).toInt()
        val bottom = r.bottom + (SETTLE_BELOW_DP * density).toInt()
        val max = (content.bottom + page.paddingBottom - page.height).coerceAtLeast(0)
        val target = when {
            bottom - top > page.height -> r.top
            top < page.scrollY -> top
            bottom > page.scrollY + page.height -> bottom - page.height
            else -> return
        }.coerceIn(0, max)
        if (target != page.scrollY) page.smoothScrollTo(0, target)
    }

    /** Right from the last header button stays put, instead of jumping to a card that is scrolled off the right of a row. */
    private fun fenceHeaderRight() {
        val shown = supportButton.visibility == View.VISIBLE
        settingsButton.nextFocusRightId = if (shown) R.id.supportButton else R.id.settingsButton
        supportButton.nextFocusRightId = R.id.supportButton
    }

    private fun supportOnTop() = Support.URL.isNotBlank() && !prefs.supportTucked

    /** A leading heart is drawn in red; the rest of the line keeps the list's own colour. */
    private fun hearted(label: String): CharSequence =
        if (!label.startsWith("\u2665")) label
        else android.text.SpannableString(label).apply {
            setSpan(android.text.style.ForegroundColorSpan(0xFFE5484D.toInt()), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    /** Moves the tip page out of the way for good: off the home screen and from the top of Settings to its end. */
    private fun tuckSupport() {
        prefs.supportTucked = true
        if (supportButton.visibility != View.VISIBLE) return
        if (supportButton.isFocused) settingsButton.requestFocus()
        supportButton.visibility = View.GONE
        fenceHeaderRight()
    }

    /**
     * The thank-you show, made from what is on this TV: its apps go up as fireworks, and the
     * words name its city and how long the launcher has lived here. Any button ends it early.
     */
    private fun celebrate() {
        val apps = adapter.currentList.flatMap { tile ->
            when (tile) { is Tile.App -> listOf(tile.app); is Tile.Group -> tile.apps }
        }
        val installed = runCatching { packageManager.getPackageInfo(packageName, 0).firstInstallTime }.getOrDefault(0L)
        val seed = installed xor apps.joinToString { it.packageName }.hashCode().toLong()
        val show = ThanksView(this, apps.map { it.banner ?: it.icon }, seed)
        val player = ThanksTune.Player(this)

        val city = weatherDesc.text.toString().substringAfter("·", "").trim()
        val days = if (installed > 0) ((System.currentTimeMillis() - installed) / 86_400_000L).toInt() else 0
        val together = if (days < 1) getString(R.string.celebrate_day_one) else resources.getQuantityString(R.plurals.celebrate_days, days, days)
        val lines = listOf(
            Triple(getString(R.string.celebrate_title), 54f, 0xFFFFFFFF.toInt()),
            Triple(if (city.isBlank()) getString(R.string.celebrate_from_tv) else getString(R.string.celebrate_from_city, city), 22f, 0xFFFFFFFF.toInt()),
            Triple(together + " · " + resources.getQuantityString(R.plurals.celebrate_apps, apps.size, apps.size), 18f, 0xFFD0D0D0.toInt()),
            Triple(getString(R.string.celebrate_body), 16f, 0xFFA8A8A8.toInt()),
        )
        val words = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.BOTTOM
            setPadding(0, 0, 0, resources.displayMetrics.heightPixels / 7)
            lines.forEachIndexed { i, (text, size, color) ->
                addView(TextView(this@MainActivity).apply {
                    this.text = text
                    textSize = size
                    setTextColor(color)
                    gravity = android.view.Gravity.CENTER
                    setPadding(0, if (i == 0) 0 else (6 * resources.displayMetrics.density).toInt(), 0, 0)
                    // One line after another, while the first rockets are on their way up.
                    alpha = 0f
                    animate().alpha(1f).setStartDelay(500L + i * 700L).setDuration(600).start()
                })
            }
        }
        val content = FrameLayout(this).apply {
            // Solid black: a see-through window would make the TV blend two full screens every frame.
            setBackgroundColor(0xFF000000.toInt())
            addView(show, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(words, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val celebration = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        celebration.setContentView(content)
        NavSounds.attach(celebration)
        celebration.setOnKeyListener { d, _, event -> if (event.action == KeyEvent.ACTION_UP) d.dismiss(); true }
        celebration.setOnDismissListener { player.stop(); dialogClosed() }
        dialogOpened()
        scope.launch {
            // Each app rings its own bell as it bursts; the tune is worked out before the curtain goes up.
            val notes = apps.take(ThanksView.MAX).map { ThanksTune.noteFor(it.packageName, seed) }.toIntArray()
            val tune = withContext(Dispatchers.Default) {
                ThanksTune.render(notes, key = Math.floorMod(seed, 5L).toInt() - 2, firstBurst = ThanksView.FIRST + ThanksView.RISE, beat = ThanksView.GAP)
            }
            if (isFinishing || isDestroyed) return@launch
            celebration.show()
            player.start(tune)
            handler.postDelayed({ if (celebration.isShowing && !isFinishing && !isDestroyed) celebration.dismiss() }, show.duration + 1500L)
        }
    }

    /** Checklist of every installed app; unticked ones are hidden from the grid. */
    private fun showAppChooser() {
        if (allApps.isEmpty()) return
        // No Cancel button: moving down out of the list lands on it, and the ticks would be lost. Back cancels.
        appChecklist(dialog(), android.R.string.ok) {}.setTitle(R.string.choose_apps_title).show()
    }

    private fun appChecklist(b: AlertDialog.Builder, saveLabel: Int, saved: () -> Unit): AlertDialog.Builder {
        val apps = allApps
        val hidden = prefs.hidden.toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].packageName !in hidden }
        return b.setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) hidden.remove(apps[which].packageName) else hidden.add(apps[which].packageName)
            }
            .setPositiveButton(saveLabel) { _, _ ->
                prefs.hidden = hidden
                applyFilter()
                saved()
            }
    }

    private fun showBackgroundChooser() {
        val choices = arrayOf(
            getString(R.string.background_none),
            getString(R.string.background_commons),
            getString(R.string.background_unsplash),
            getString(R.string.background_custom),
        )
        dialog().setTitle(R.string.setting_background_title).setOnCancelListener { showSettings() }.setItems(choices) { _, which ->
            backTarget = ::showBackgroundChooser   // for the two choices that ask for more
            when (which) {
                0 -> { prefs.wallpaper = WallpaperService.NONE; refreshWallpaper(force = true) }
                1 -> { prefs.wallpaper = WallpaperService.COMMONS; refreshWallpaper(force = true) }
                2 -> promptText(getString(R.string.unsplash_prompt), prefs.unsplashKey, "") {
                    prefs.unsplashKey = it
                    if (it.isBlank()) {
                        Toast.makeText(this, R.string.unsplash_key_needed, Toast.LENGTH_LONG).show()
                    } else {
                        prefs.wallpaper = WallpaperService.UNSPLASH
                        refreshWallpaper(force = true)
                    }
                }
                3 -> {
                    val current = prefs.wallpaper.takeUnless { it == WallpaperService.COMMONS || it == WallpaperService.UNSPLASH } ?: ""
                    promptText(getString(R.string.background_prompt), current, "https://example.com/photo.jpg") {
                        prefs.wallpaper = it
                        refreshWallpaper(force = true)
                    }
                }
            }
            backTarget = null
        }.show()
    }

    private fun promptText(title: String, current: String, hint: String, onDone: (String) -> Unit) {
        val input = lineInput(current, hint)
        dialog().setTitle(title).setView(padded(input))
            .setPositiveButton(android.R.string.ok) { _, _ -> onDone(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
            .show()
        input.requestFocus()
    }

    private fun lineInput(current: String, hint: String) = EditText(this).apply {
        setText(current)
        setHint(hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setSelection(text.length)
    }

    private fun padded(input: View): View {
        val pad = (20 * resources.displayMetrics.density).toInt()
        return FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
    }

    /** For a Cancel button: the same as pressing Back, so it leads to the menu the dialog was opened from. */
    private val backOneLevel = android.content.DialogInterface.OnClickListener { d, _ -> d.cancel() }

    /** Where Back should lead from the next dialog that is built; see [openFrom]. */
    private var backTarget: (() -> Unit)? = null

    private fun dialog(): AlertDialog.Builder {
        val builder = TrackedBuilder()
        backTarget?.let { parent ->
            backTarget = null
            builder.setOnCancelListener { parent() }
        }
        return builder
    }

    // ---- Staying in Settings ---------------------------------------------------------------
    //
    // Choosing something in Settings, or in a menu under it, leads back to the Settings list
    // rather than out to the home screen: only Back on the list itself leaves. Every dialog is
    // counted as it is made and as it goes; when the last one has gone and Settings was not left,
    // the list is shown again, with its lines brought up to date.

    /** True from the moment the Settings list is opened until Back is pressed on it. */
    private var inSettings = false
    private var openDialogs = 0
    /** The dialogs now open, so that Home can close them all. */
    private val shownDialogs = ArrayList<android.content.DialogInterface>()

    private fun dialogOpened() { openDialogs++ }

    private fun dialogClosed() {
        openDialogs = (openDialogs - 1).coerceAtLeast(0)
        // Posted: a choice opens the next dialog before this one is gone, and Back is told before the dialog goes.
        handler.post {
            if (inSettings && openDialogs == 0 && !isFinishing && !isDestroyed) showSettings()
        }
    }

    /** Restarts the screen (a new theme, restored settings) and comes back to Settings if that is where it was asked for. */
    private fun restart() {
        if (inSettings) resumeSettingsAt = settingsPosition
        inSettings = false
        recreate()
    }

    private inner class TrackedBuilder : AlertDialog.Builder(this@MainActivity, android.R.style.Theme_Material_Dialog_Alert) {
        private var onDismiss: android.content.DialogInterface.OnDismissListener? = null

        override fun setOnDismissListener(listener: android.content.DialogInterface.OnDismissListener?): AlertDialog.Builder {
            onDismiss = listener
            return this
        }

        override fun create(): AlertDialog {
            super.setOnDismissListener { d -> shownDialogs.remove(d); onDismiss?.onDismiss(d); dialogClosed() }
            dialogOpened()
            return super.create().also { shownDialogs += it; NavSounds.attach(it) }
        }
    }

    /**
     * Menus one level below Settings (calendars, background, Home Assistant, air conditioners) name
     * Settings as their own way back, so that it also holds when Back reopens them from an item.
     *
     * Runs a menu item so that Back in the dialog it opens returns to the menu it came from
     * ([parent] reopens that menu) instead of dropping all the way out to the home screen.
     */
    private fun openFrom(parent: () -> Unit, action: () -> Unit) {
        backTarget = parent
        try { action() } finally { backTarget = null }
    }

    // ---- Set up from your phone -----------------------------------------------------------

    private var setupServer: SetupServer? = null
    private var setupDialog: AlertDialog? = null

    /** Shows the QR code / address / code and runs the local setup page until the dialog closes. */
    private fun showPhoneSetup() {
        setupServer?.stop()
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_phone_setup, null)
        val status = view.findViewById<TextView>(R.id.setupStatus)
        val server = SetupServer(
            port = SETUP_PORT,
            current = {
                mapOf(
                    "city" to prefs.city,
                    "ics" to Calendars.toText(prefs.calendars),
                    "news" to newsUrls().joinToString("\n"),
                    "wallpaper_urls" to prefs.wallpaper.takeUnless { it == WallpaperService.COMMONS || it == WallpaperService.UNSPLASH }
                        .orEmpty().split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString("\n"),
                    "ha_url" to prefs.haUrl,
                    "kumo_email" to prefs.kumoEmail,
                )
            },
            secretsSet = {
                buildSet {
                    if (prefs.geminiApiKey.isNotBlank()) add("gemini_key")
                    if (prefs.claudeApiKey.isNotBlank()) add("claude_key")
                    if (prefs.cieloApiKey.isNotBlank()) add("cielo_key")
                    if (prefs.unsplashKey.isNotBlank()) add("unsplash_key")
                    if (prefs.tmdbKey.isNotBlank()) add("tmdb_key")
                    if (prefs.footballKey.isNotBlank()) add("football_key")
                    if (prefs.haToken.isNotBlank()) add("ha_token")
                }
            },
            onSave = { values -> runOnUiThread { applyPhoneSetup(values); status.text = getString(R.string.phone_setup_saved, clockText(LocalTime.now())) } },
            backup = { prefs.exportBackup(BuildConfig.VERSION_NAME) },
            tmdb = BuildConfig.TMDB_TRIAL,
            football = BuildConfig.SPORTS_TRIAL,
            onRestore = { text ->
                val values = Backup.read(text)
                if (values != null) runOnUiThread {
                    prefs.restoreBackup(values)
                    Toast.makeText(this, R.string.backup_restored, Toast.LENGTH_LONG).show()
                    // Order, theme and every card depend on what was restored: start afresh.
                    setupDialog?.dismiss()
                    restart()
                }
                values != null
            },
        )
        if (!server.start()) {
            dialog().setTitle(R.string.phone_setup_title).setMessage(R.string.phone_setup_no_network)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        setupServer = server
        view.findViewById<TextView>(R.id.setupText).setText(R.string.phone_setup_text)
        view.findViewById<TextView>(R.id.setupAddress).text = getString(R.string.phone_setup_address, server.address)
        view.findViewById<TextView>(R.id.setupCode).text = getString(R.string.phone_setup_code, server.code)
        status.setText(R.string.phone_setup_waiting)
        view.findViewById<ImageView>(R.id.setupQr).setImageBitmap(qrBitmap(server.address, 512))
        setupDialog = dialog().setTitle(R.string.phone_setup_title).setView(view)
            .setPositiveButton(R.string.phone_setup_close, null)
            .setOnDismissListener { server.stop(); if (setupServer === server) setupServer = null; setupDialog = null }
            .show()
    }

    /** Applies fields posted from the phone page; blank fields were already dropped for secrets. */
    private fun applyPhoneSetup(v: Map<String, String>) {
        var widgets = false; var news = false; var ha = false; var wallpaper = false; var ask = false
        v["city"]?.let { if (it != prefs.city) { prefs.city = it; widgets = true } }
        v["ics"]?.let { val next = Calendars.parse(it, prefs.calendars); if (next != prefs.calendars) { prefs.calendars = next; widgets = true } }
        v["news"]?.let { val joined = NewsService.normalise(it).joinToString(" "); if (joined != prefs.newsUrls) { prefs.newsUrls = joined; news = true } }
        v["wallpaper_urls"]?.let { val joined = it.split(Regex("\\s+")).filter { u -> u.isNotBlank() }.joinToString(" "); if (joined.isNotBlank()) { prefs.wallpaper = joined; wallpaper = true } }
        v["unsplash_key"]?.let { prefs.unsplashKey = it; prefs.wallpaper = WallpaperService.UNSPLASH; wallpaper = true }
        v["gemini_key"]?.let { prefs.geminiApiKey = it; ask = true }
        if (BuildConfig.SPORTS_TRIAL) v["football_key"]?.let { prefs.footballKey = it; lastFootballAt = 0L; refreshFootball(force = true) }
        if (BuildConfig.TMDB_TRIAL) v["tmdb_key"]?.let { prefs.tmdbKey = it; prefs.releasesEnabled = true; refreshReleases(force = true) }
        v["claude_key"]?.let { prefs.claudeApiKey = it; ask = true }
        v["cielo_key"]?.let {
            if (it != prefs.cieloApiKey) {
                prefs.cieloApiKey = it; prefs.cieloToken = ""; prefs.cieloDevice = ""
                cielo = null; acDevice = null; acDevices = emptyList(); acCard.visibility = View.GONE
                refreshAc(force = true)
            }
        }
        v["ha_url"]?.let { if (it != prefs.haUrl) { prefs.haUrl = it; ha = true } }
        v["ha_token"]?.let { prefs.haToken = it; ha = true }
        if (ha) { this.ha = null; haFailed = false; refreshHa(force = true) }
        val kumoPassword = v["kumo_password"].orEmpty()
        val kumoEmail = v["kumo_email"].orEmpty().ifBlank { prefs.kumoEmail }
        if (kumoPassword.isNotEmpty() && kumoEmail.isNotBlank()) setupKumo(kumoEmail, kumoPassword)
        else v["kumo_email"]?.let { prefs.kumoEmail = it }
        if (ask) resetAssistant()
        if (widgets) refreshWidgets(force = true)
        if (news) refreshNews(force = true)
        if (wallpaper) refreshWallpaper(force = true)
        Toast.makeText(this, R.string.phone_setup_title, Toast.LENGTH_SHORT).show()
    }

    private fun qrBitmap(text: String, size: Int): Bitmap {
        val hints = mapOf(com.google.zxing.EncodeHintType.MARGIN to 1)
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, hints)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (y in 0 until size) for (x in 0 until size) bmp.setPixel(x, y, if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        return bmp
    }

    // ---- widgets --------------------------------------------------------------------------

    private fun updateClock() {
        val now = LocalDateTime.now()
        val timePattern = if (android.text.format.DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
        // Setting a text redraws the screen even when it is the same, so only do it on a change.
        val time = now.format(DateTimeFormatter.ofPattern(timePattern, Locale.getDefault()))
        if (clockView.text.toString() != time) clockView.text = time
        val date = now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()))
        if (dateView.text.toString() != date) dateView.text = date
    }

    /**
     * Fetches whatever is due. [background] marks the once-a-minute call made while the home
     * screen just sits there: it leaves a row alone while the user is moving about in it.
     */
    private fun refreshWidgets(force: Boolean, background: Boolean = false) {
        val now = System.currentTimeMillis()
        if (force || now - lastWeatherAt > WEATHER_REFRESH_MS) {
            lastWeatherAt = now
            if (force) weatherShown = false   // the place or unit may have changed
            scope.launch {
                val w = WeatherService.fetch(prefs.city)
                if (w == null) {
                    // Try again soon; meanwhile the last reading beats an error.
                    lastWeatherAt = now - WEATHER_REFRESH_MS + FAILED_RETRY_MS
                    if (weatherShown) return@launch
                    weatherTemp.text = ""
                    weatherDesc.text = getString(R.string.weather_unavailable)
                    sunTimes.visibility = View.GONE
                } else {
                    weatherShown = true
                    weatherTemp.text = "${w.symbol} ${w.temperature(prefs.fahrenheit)}"
                    weatherDesc.text = if (w.place.isBlank()) w.description else "${w.description} · ${w.place}"
                    if (w.sunrise != null && w.sunset != null) {
                        sunTimes.text = getString(R.string.sun_times, clockText(w.sunrise), clockText(w.sunset))
                        sunTimes.visibility = View.VISIBLE
                    } else {
                        sunTimes.visibility = View.GONE
                    }
                }
            }
        }
        if (!(background && newsRow.hasFocus())) refreshNews(force)
        // Never forced from here: one fetch a day is enough, whatever else is being refreshed.
        if (!(background && releasesRow.hasFocus())) refreshReleases(force = false)
        if (!(background && footballRow.hasFocus())) refreshFootball(force = false)
        if (!(background && tonightCard.hasFocus())) refreshTonight(force)
        if (!(background && agendaRow.hasFocus())) refreshAgenda(force)
    }

    private fun refreshAgenda(force: Boolean) {
        val now = System.currentTimeMillis()
        // Past midnight the "Today" and "Tomorrow" labels are wrong, so don't wait for the interval.
        val newDay = agendaDay != null && agendaDay != LocalDate.now()
        if (newDay) agendaEvents?.takeIf { it.isNotEmpty() }?.let { renderAgenda(it) }
        if (!force && !newDay && now - lastAgendaAt <= AGENDA_REFRESH_MS) return
        lastAgendaAt = now
        if (force) agendaEvents = null
        agendaDay = LocalDate.now()
        val url = prefs.icsUrl
        if (url.isBlank()) {
            agendaScroll.visibility = View.GONE
            agendaStatus.visibility = View.GONE
            return
        }
        val urls = url.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }
        scope.launch {
            val agenda = CalendarService.upcoming(urls, max = MAX_EVENT_CARDS)
            if (url != prefs.icsUrl) return@launch   // changed meanwhile; its own fetch is under way
            if (agenda == null || !agenda.complete) lastAgendaAt = now - AGENDA_REFRESH_MS + FAILED_RETRY_MS
            when {
                // Keep showing what is known; an error card only helps when there is nothing else.
                agenda == null -> if (agendaEvents == null) showAgendaStatus(getString(R.string.agenda_error))
                agenda.events.isEmpty() -> { agendaEvents = agenda.events; showAgendaStatus(getString(R.string.agenda_empty)) }
                agenda.events != agendaEvents -> { agendaEvents = agenda.events; renderAgenda(agenda.events) }
            }
        }
    }

    private fun clockText(t: LocalTime): String {
        val pattern = if (android.text.format.DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
        return t.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    }

    /** Calendar and news cards: see-through at rest, nearly solid and slightly larger when focused. */
    private val glassCardFocus = View.OnFocusChangeListener { v, focused ->
        val scale = if (focused) 1.06f else 1f
        v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
        (v as? androidx.cardview.widget.CardView)?.setCardBackgroundColor(
            themeColor(if (focused) R.attr.tlCardGlassFocused else R.attr.tlCardGlass))
    }

    private val isDark: Boolean get() = prefs.theme == THEME_DARK

    private fun themeColor(attr: Int): Int {
        val tv = android.util.TypedValue()
        theme.resolveAttribute(attr, tv, true)
        return tv.data
    }

    private fun showThemeChooser() {
        val choices = arrayOf(getString(R.string.theme_photo), getString(R.string.theme_dark))
        val current = if (isDark) 1 else 0
        dialog().setTitle(R.string.theme_title)
            .setSingleChoiceItems(choices, current) { d, which ->
                d.dismiss()
                val next = if (which == 1) THEME_DARK else THEME_PHOTO
                if (next != prefs.theme) {
                    prefs.theme = next
                    // Views and drawables pick their colours up when created, so start afresh.
                    restart()
                }
            }
            .show()
    }

    private fun showCardStyleChooser() {
        val styles = listOf(CARDS_STANDARD, CARDS_GLASS, CARDS_CLEAR)
        val choices = arrayOf(getString(R.string.cards_standard), getString(R.string.cards_glass), getString(R.string.cards_clear))
        dialog().setTitle(R.string.cards_title)
            .setSingleChoiceItems(choices, styles.indexOf(prefs.cardStyle).coerceAtLeast(0)) { d, which ->
                d.dismiss()
                if (styles[which] != prefs.cardStyle) {
                    prefs.cardStyle = styles[which]
                    restart()   // cards and the photo's shading are made afresh
                }
            }
            .show()
    }

    private fun showAgendaStatus(text: String) {
        agendaScroll.visibility = View.GONE
        agendaStatus.text = text
        agendaStatus.visibility = View.VISIBLE
    }

    /** One card per event for the next 7 days; the row scrolls sideways and each card opens details. */
    private fun renderAgenda(events: List<CalendarService.Event>) {
        val inflater = LayoutInflater.from(this)
        val hadFocus = currentFocus?.let { agendaRow.indexOfChild(it) } ?: -1
        agendaRow.removeAllViews()
        val cals = prefs.calendars.associateBy { it.url }
        // One unnamed calendar needs no mark; names or several calendars do.
        val marked = cals.size > 1 || cals.values.any { it.name.isNotBlank() }
        for (e in events) {
            val card = inflater.inflate(R.layout.item_event, agendaRow, false)
            val cal = cals[e.source]
            card.findViewById<TextView>(R.id.eventDay).text =
                if (cal != null && cal.name.isNotBlank()) "${dayLabel(e)} · ${cal.name}" else dayLabel(e)
            if (marked && cal != null) card.findViewById<View>(R.id.eventDot).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(Calendars.colorOf(cal))
                }
                visibility = View.VISIBLE
            }
            card.findViewById<TextView>(R.id.eventTime).text = timeLabel(e)
            card.findViewById<TextView>(R.id.eventTitle).text = e.title
            card.setOnFocusChangeListener(glassCardFocus)
            card.setOnClickListener { showEventDetails(e) }
            agendaRow.addView(card)
        }
        // Last in the row: the way to the whole week.
        inflater.inflate(R.layout.item_event, agendaRow, false).also { card ->
            card.findViewById<TextView>(R.id.eventDay).setText(R.string.week_card_day)
            card.findViewById<TextView>(R.id.eventTime).setText(R.string.week_title)
            card.findViewById<TextView>(R.id.eventTitle).setText(R.string.week_card_hint)
            card.setOnFocusChangeListener(glassCardFocus)
            card.setOnClickListener { showWeek() }
            agendaRow.addView(card)
        }
        agendaStatus.visibility = View.GONE
        agendaScroll.visibility = View.VISIBLE
        if (hadFocus in 0 until agendaRow.childCount) agendaRow.getChildAt(hadFocus).requestFocus()
    }

    private fun showEventDetails(e: CalendarService.Event, fromWeek: Boolean = false) {
        val datePattern = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())
        val timePattern = DateTimeFormatter.ofPattern(
            if (android.text.format.DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a", Locale.getDefault())
        val whenLine = buildString {
            append(e.start.format(datePattern))
            if (e.allDay) {
                // An all-day event's end is the morning after its last day.
                val last = e.end?.minusDays(1)
                if (last != null && last.isAfter(e.start)) append(" – ").append(last.format(datePattern))
                append(" · ").append(getString(R.string.all_day))
            } else {
                append(" · ").append(e.start.format(timePattern))
                e.end?.let { end ->
                    if (end.isAfter(e.start)) {
                        append(" – ")
                        if (end.toLocalDate() != e.start.toLocalDate()) append(end.format(datePattern)).append(" · ")
                        append(end.format(timePattern))
                    }
                }
            }
        }
        val body = buildString {
            append(whenLine)
            prefs.calendars.firstOrNull { it.url == e.source }?.name?.takeIf { it.isNotBlank() }?.let { append("\n").append(it) }
            if (e.location.isNotBlank()) append("\n").append(e.location)
            if (e.description.isNotBlank()) append("\n\n").append(e.description.take(1500))
        }
        dialog().setTitle(e.title)
            .setMessage(body)
            .setPositiveButton(android.R.string.ok, null)
            .apply { if (!fromWeek) setNeutralButton(R.string.week_title) { _, _ -> showWeek() } }
            .show()
    }

    private var weekDialog: android.app.Dialog? = null

    /** Seven days from today, side by side. */
    private fun showWeek() {
        val events = agendaEvents ?: return
        val today = LocalDate.now()
        weekDialog?.dismiss()
        weekDialog = WeekDialog(
            this,
            WeekDialog.Colors(panel = themeColor(R.attr.tlCard) or 0xFF000000.toInt(), chip = themeColor(R.attr.tlButtonRest),
                primary = themeColor(R.attr.tlTextPrimary), secondary = themeColor(R.attr.tlTextSecondary), accent = themeColor(R.attr.tlAccent)),
            WeekDialog.Labels(
                title = getString(R.string.week_title),
                more = { n -> getString(R.string.week_more, n) },
                day = { d ->
                    when (d) {
                        today -> getString(R.string.today)
                        else -> d.format(DateTimeFormatter.ofPattern("EEE d", Locale.getDefault()))
                    }
                },
                time = { e, day ->
                    when {
                        e.allDay -> getString(R.string.all_day)
                        e.start.toLocalDate() == day -> clockText(e.start.toLocalTime())
                        e.end?.toLocalDate() == day -> getString(R.string.until_time, clockText(e.end.toLocalTime()))
                        else -> getString(R.string.all_day)
                    }
                },
            ),
            onEvent = { showEventDetails(it, fromWeek = true) },
            onMore = { day, list ->
                val pattern = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())
                dialog().setTitle(day.format(pattern))
                    .setItems(list.map { "${timeLabel(it)}  ${it.title}" }.toTypedArray()) { _, which -> showEventDetails(list[which], fromWeek = true) }
                    .show()
            },
        ).show(CalendarService.byDay(events, today, 7), today, prefs.calendars.associateBy { it.url })
    }

    // ---- calendars ------------------------------------------------------------------------

    private fun calLabel(cal: Cal): CharSequence {
        val host = runCatching { Uri.parse(cal.url).host }.getOrNull().orEmpty().ifBlank { cal.url.take(30) }
        val text = "\u25CF  " + if (cal.name.isBlank()) host else "${cal.name}  ·  $host"
        return android.text.SpannableString(text).apply {
            setSpan(android.text.style.ForegroundColorSpan(Calendars.colorOf(cal)), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun saveCalendars(next: List<Cal>) {
        prefs.calendars = next
        refreshWidgets(force = true)
    }

    /** The calendars with their names and colours; adding long links is easier from the phone page. */
    private fun showCalendarSettings() {
        val cals = prefs.calendars
        val items: List<Pair<CharSequence, () -> Unit>> = cals.map { cal -> calLabel(cal) to { showCalendarOptions(cal) } } +
            (getString(R.string.cal_add) to {
                promptText(getString(R.string.ics_prompt), "", "https://calendar.google.com/calendar/ical/.../basic.ics") { typed ->
                    val next = Calendars.parse(Calendars.toText(cals) + "\n" + typed, cals)
                    val added = next.firstOrNull { new -> cals.none { it.url == new.url } }
                    if (added == null) return@promptText
                    saveCalendars(next)
                    if (added.name.isBlank()) promptName(getString(R.string.cal_name_prompt), "") { name ->
                        saveCalendars(prefs.calendars.map { if (it.url == added.url) it.copy(name = name.take(16)) else it })
                    }
                }
            }) + (getString(R.string.setting_phone_setup) to { showPhoneSetup() })
        dialog().setTitle(R.string.cal_title).setOnCancelListener { showSettings() }
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> openFrom(::showCalendarSettings) { items[which].second() } }
            .show()
    }

    private fun showCalendarOptions(cal: Cal) {
        val items = arrayOf(getString(R.string.cal_rename), getString(R.string.cal_color), getString(R.string.cal_remove))
        val again = { showCalendarOptions(prefs.calendars.firstOrNull { it.url == cal.url } ?: cal) }
        dialog().setTitle(calLabel(cal)).setOnCancelListener { showCalendarSettings() }.setItems(items) { _, which ->
            when (which) {
                0 -> openFrom(again) {
                    promptName(getString(R.string.cal_name_prompt), cal.name) { name ->
                        saveCalendars(prefs.calendars.map { if (it.url == cal.url) it.copy(name = name.take(16)) else it })
                    }
                }
                1 -> {
                    saveCalendars(prefs.calendars.map { if (it.url == cal.url) it.copy(color = (it.color + 1) % Calendars.PALETTE.size) else it })
                    openFrom(::showCalendarSettings) { again() }
                }
                2 -> openFrom(again) {
                    dialog().setTitle(R.string.cal_remove).setMessage(R.string.cal_remove_body)
                        .setPositiveButton(R.string.cal_remove_yes) { _, _ -> saveCalendars(prefs.calendars.filter { it.url != cal.url }) }
                        .setNegativeButton(android.R.string.cancel, backOneLevel)
                        .show()
                }
            }
        }.show()
    }

    private fun dayLabel(e: CalendarService.Event): String {
        val today = LocalDate.now()
        // Something that began earlier and is still going on belongs to today.
        return when (maxOf(e.start.toLocalDate(), today.takeIf { e.end != null } ?: e.start.toLocalDate())) {
            today -> getString(R.string.today)
            today.plusDays(1) -> getString(R.string.tomorrow)
            else -> e.start.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
        }
    }

    private fun timeLabel(e: CalendarService.Event): String {
        if (e.allDay) return getString(R.string.all_day)
        val end = e.end
        if (end != null && e.start.toLocalDate() < LocalDate.now()) {
            return if (end.toLocalDate() == LocalDate.now()) getString(R.string.until_time, clockText(end.toLocalTime()))
            else getString(R.string.all_day)
        }
        val pattern = if (android.text.format.DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
        return e.start.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    }

    // ---- background slideshow -------------------------------------------------------------

    private fun refreshWallpaper(force: Boolean) {
        val source = prefs.wallpaper
        handler.removeCallbacks(slide)
        if (source.isBlank()) {
            wallpaperPhotos = emptyList()
            wallpaperSource = source
            currentBackground = null
            wallpaperCredit.visibility = View.GONE
            if (isDark) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
            else window.setBackgroundDrawableResource(R.drawable.bg_gradient)
            return
        }
        val now = System.currentTimeMillis()
        val listStale = now - wallpaperListAt > WALLPAPER_LIST_MAX_AGE_MS
        if (force || source != wallpaperSource || wallpaperPhotos.isEmpty() || listStale) {
            wallpaperSource = source
            wallpaperListAt = now
            scope.launch {
                val photos = WallpaperService.sources(this@MainActivity, source, prefs.unsplashKey)
                if (photos.isEmpty()) {
                    val msg = if (source == WallpaperService.UNSPLASH) R.string.background_failed_unsplash else R.string.background_failed
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    // Usually a network blip or a rate limit at start-up: try once more in a while.
                    handler.removeCallbacks(wallpaperRetry)
                    handler.postDelayed(wallpaperRetry, WALLPAPER_RETRY_MS)
                    return@launch
                }
                wallpaperPhotos = photos
                wallpaperIndex = -1
                withContext(Dispatchers.IO) { WallpaperService.prune(this@MainActivity, photos.map { it.url }) }
                advanceWallpaper()
                handler.removeCallbacks(slide)
                handler.postDelayed(slide, SLIDE_INTERVAL_MS)
            }
        } else {
            if (currentBackground == null) advanceWallpaper()
            handler.postDelayed(slide, SLIDE_INTERVAL_MS)
        }
    }

    private fun advanceWallpaper() {
        val photos = wallpaperPhotos
        if (photos.isEmpty()) return
        wallpaperIndex = (wallpaperIndex + 1) % photos.size
        val photo = photos[wallpaperIndex]
        val dm = resources.displayMetrics
        scope.launch {
            val bitmap = WallpaperService.load(this@MainActivity, photo, dm.widthPixels, dm.heightPixels)
            if (bitmap != null && prefs.wallpaper == wallpaperSource) {
                val dark = isDark
                showBackground(withContext(Dispatchers.Default) { bakeBackground(bitmap, dark) })
                // Free-licence and Unsplash photos must carry their credit wherever they are shown.
                wallpaperCredit.text = photo.credit
                wallpaperCredit.visibility = if (photo.credit.isBlank()) View.GONE else View.VISIBLE
            }
        }
    }

    /**
     * Flattens photo + theme tint + scrim into ONE opaque bitmap, off the UI thread. Drawing the
     * layers separately (and both pictures of a finished cross-fade) on every frame made the GPU
     * the bottleneck on TV boxes: ~110 ms a frame on a Google TV Streamer versus ~10 ms flattened.
     */
    private fun bakeBackground(photo: Bitmap, dark: Boolean): Bitmap {
        val out = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        // The Dark theme shows the same photos in black and white.
        if (dark) paint.colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
        canvas.drawBitmap(photo, 0f, 0f, paint)
        ContextCompat.getDrawable(this, R.drawable.scrim)!!.mutate().apply {
            setBounds(0, 0, out.width, out.height)
            // The shading keeps text readable; with see-through cards a little more photo is let through.
            alpha = when (prefs.cardStyle) { CARDS_GLASS -> 215; CARDS_CLEAR -> 180; else -> 255 }
            draw(canvas)
        }
        out.setHasAlpha(false)   // opaque: lets the window and the compositor skip blending
        photo.recycle()
        return out
    }

    private fun showBackground(baked: Bitmap) {
        val next = BitmapDrawable(resources, baked)
        val previous = currentBackground
        if (previous == null) {
            window.setBackgroundDrawable(next)
        } else {
            val transition = TransitionDrawable(arrayOf(previous, next)).apply { isCrossFadeEnabled = false }
            window.setBackgroundDrawable(transition)
            transition.startTransition(CROSSFADE_MS)
            // Once the fade is over, keep only the new picture so one bitmap is drawn per frame.
            handler.postDelayed({
                if (currentBackground === next) window.setBackgroundDrawable(next)
            }, CROSSFADE_MS + 200L)
        }
        currentBackground = next
    }

    // ---- Ask (Claude) ---------------------------------------------------------------------

    private fun openAsk() {
        val useGemini = prefs.assistant == "gemini"
        val key = if (useGemini) prefs.geminiApiKey else prefs.claudeApiKey
        if (key.isBlank()) {
            dialog().setTitle(R.string.ask)
                .setMessage(if (useGemini) R.string.ask_not_configured_gemini else R.string.ask_not_configured)
                .setPositiveButton(R.string.hint_open_settings) { _, _ -> showSettings() }
                .setNegativeButton(android.R.string.cancel, backOneLevel)
                .show()
            return
        }
        assistantAndPanel()?.second?.show()
    }

    private fun resetAssistant() {
        assistant = null
        askDialog?.release()
        askDialog = null
        prefs.tonightDate = ""
        refreshTonight(force = false)
    }

    /** The configured assistant and its panel (created but not shown), or null without a key. */
    private fun assistantAndPanel(): Pair<Assistant, AskDialog>? {
        val useGemini = prefs.assistant == "gemini"
        val key = if (useGemini) prefs.geminiApiKey else prefs.claudeApiKey
        if (key.isBlank()) return null
        val where = weatherDesc.text.toString().substringAfter("·", "").trim().ifBlank { WeatherService.defaultCity() }
        val client = assistant ?: (if (useGemini) GeminiClient(key, where) else ClaudeClient(key, where)).also { assistant = it }
        val dlg = askDialog ?: AskDialog(this, scope, client, ::startSpeech).also { askDialog = it }
        return client to dlg
    }

    private fun startSpeech() {
        val dlg = askDialog ?: return
        if (dlg.canListenLocally()) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                dlg.startListening()
            } else {
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), MIC_PERMISSION_REQUEST)
            }
            return
        }
        for (intent in AskDialog.speechIntents()) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, AskDialog.SPEECH_REQUEST)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(this, R.string.ask_no_voice, Toast.LENGTH_LONG).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MIC_PERMISSION_REQUEST) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) askDialog?.startListening()
            else askDialog?.showStatus(getString(R.string.ask_mic_permission))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == AskDialog.SPEECH_REQUEST) {
            val results = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
            android.util.Log.d("Ask", "speech result code=$resultCode results=$results extras=${data?.extras?.keySet()}")
            val spoken = results?.firstOrNull()
            if (resultCode == RESULT_OK && !spoken.isNullOrBlank()) askDialog?.askSpoken(spoken)
            else askDialog?.showStatus(getString(R.string.ask_no_speech))
        }
    }

    // ---- Now playing (media sessions) -----------------------------------------------------

    private val mediaCard: View get() = findViewById(R.id.mediaCard)
    private var mediaManager: MediaSessionManager? = null
    private var mediaController: MediaController? = null
    private val mediaComponent by lazy { ComponentName(this, MediaListener::class.java) }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = renderMedia()
        override fun onMetadataChanged(metadata: MediaMetadata?) = renderMedia()
        override fun onSessionDestroyed() = pickMediaSession(mediaManager?.let { safeSessions(it) })
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pickMediaSession(it) }

    /** True once the user (or adb) has granted notification access to MediaListener. */
    private fun mediaListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == packageName }
    }

    private fun safeSessions(mgr: MediaSessionManager): List<MediaController>? =
        runCatching { mgr.getActiveSessions(mediaComponent) }.getOrNull()

    private fun setupMediaCard() {
        val scaleOnFocus = View.OnFocusChangeListener { v, focused ->
            val scale = if (focused) 1.1f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
        }
        listOf(R.id.mediaTitle, R.id.mediaPrev, R.id.mediaPlayPause, R.id.mediaNext).forEach {
            findViewById<View>(it).onFocusChangeListener = scaleOnFocus
        }
        findViewById<View>(R.id.mediaPrev).setOnClickListener { mediaController?.transportControls?.skipToPrevious() }
        findViewById<View>(R.id.mediaNext).setOnClickListener { mediaController?.transportControls?.skipToNext() }
        findViewById<View>(R.id.mediaPlayPause).setOnClickListener {
            val c = mediaController ?: return@setOnClickListener
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
        }
        findViewById<View>(R.id.mediaTitle).setOnClickListener {
            val pkg = mediaController?.packageName ?: return@setOnClickListener
            val intent = packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) runCatching { startActivity(intent) }
        }
    }

    private fun startMediaWatch() {
        if (!mediaListenerEnabled()) {
            mediaCard.visibility = View.GONE
            return
        }
        val mgr = mediaManager ?: (getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager).also { mediaManager = it }
        runCatching { mgr.addOnActiveSessionsChangedListener(sessionsListener, mediaComponent) }
            .onFailure { android.util.Log.w("Media", "no session access", it) }
        pickMediaSession(safeSessions(mgr))
    }

    private fun stopMediaWatch() {
        runCatching { mediaManager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        mediaController?.unregisterCallback(mediaCallback)
        mediaController = null
    }

    /** Prefers a session that is playing, then one that is paused; otherwise hides the card. */
    private fun pickMediaSession(list: List<MediaController>?) {
        val sessions = list ?: emptyList()
        val best = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED }
        if (best?.sessionToken != mediaController?.sessionToken) {
            mediaController?.unregisterCallback(mediaCallback)
            mediaController = best
            best?.registerCallback(mediaCallback)
        }
        renderMedia()
    }

    private fun renderMedia() {
        val c = mediaController
        val state = c?.playbackState?.state
        if (c == null || state == null || state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) {
            mediaCard.visibility = View.GONE
            return
        }
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
            .ifBlank { md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty() }
        val appName = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrDefault(c.packageName)
        findViewById<TextView>(R.id.mediaTitle).text = title.ifBlank { appName }
        findViewById<TextView>(R.id.mediaArtist).text = if (artist.isBlank()) appName else "$artist · $appName"
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        findViewById<ImageView>(R.id.mediaArt).apply {
            if (art != null) setImageBitmap(art) else setImageDrawable(null)
        }
        findViewById<ImageView>(R.id.mediaPlayPause).setImageResource(
            if (state == PlaybackState.STATE_PLAYING) R.drawable.ic_pause else R.drawable.ic_play)
        mediaCard.visibility = View.VISIBLE
    }

    private fun showMediaAccessHelp() {
        val b = dialog().setTitle(R.string.media_access_title).setMessage(R.string.media_access_body)
            .setNegativeButton(android.R.string.cancel, backOneLevel)
        val settingsIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        if (settingsIntent.resolveActivity(packageManager) != null) {
            b.setPositiveButton(R.string.media_access_open) { _, _ -> runCatching { startActivity(settingsIntent) } }
        }
        b.show()
    }

    // ---- News headlines (RSS/Atom) ----------------------------------------------------------

    private fun newsUrls(): List<String> = prefs.newsUrls.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }

    private fun newsSummary(): String {
        val n = newsUrls().size
        return if (n == 0) getString(R.string.not_set) else getString(R.string.news_feeds_count, n)
    }

    private fun refreshNews(force: Boolean) {
        val urls = newsUrls()
        if (urls.isEmpty()) {
            newsScroll.visibility = View.GONE
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastNewsAt < NEWS_REFRESH_MS) return
        // The "couldn't load" message is for the first try, not for every quiet retry.
        val firstTry = lastNewsAt == 0L
        lastNewsAt = now
        scope.launch {
            val items = NewsService.fetch(this@MainActivity, urls, MAX_NEWS_CARDS)
            if (items == null) {
                lastNewsAt = now - NEWS_REFRESH_MS + FAILED_RETRY_MS
                if (newsRow.childCount == 0 && (force || firstTry)) Toast.makeText(this@MainActivity, R.string.news_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            renderNews(items)
        }
    }

    private fun renderNews(items: List<NewsService.Item>) {
        val inflater = LayoutInflater.from(this)
        val hadFocus = currentFocus?.let { newsRow.indexOfChild(it) } ?: -1
        newsRow.removeAllViews()
        val thumbW = resources.getDimensionPixelSize(R.dimen.news_card_width)
        val thumbH = resources.getDimensionPixelSize(R.dimen.news_thumb_height)
        for (item in items) {
            val card = inflater.inflate(R.layout.item_news, newsRow, false)
            card.findViewById<TextView>(R.id.newsSource).text = item.source
            card.findViewById<TextView>(R.id.newsTitle).text =
                if (item.channelOnly) getString(R.string.news_channel_latest) else item.title
            card.findViewById<TextView>(R.id.newsAge).text = ageLabel(item.published)
            val thumb = card.findViewById<ImageView>(R.id.newsThumb)
            thumb.setImageDrawable(null)
            thumb.visibility = if (item.thumbnailUrl.isBlank()) View.GONE else View.VISIBLE
            if (item.thumbnailUrl.isNotBlank()) {
                scope.launch {
                    val bmp = WallpaperService.load(this@MainActivity, WorldPhotos.Photo(item.thumbnailUrl, "", "", ""), thumbW, thumbH, "news")
                    if (bmp != null && card.parent === newsRow) thumb.setImageBitmap(bmp)
                }
            }
            card.setOnFocusChangeListener(glassCardFocus)
            card.setOnClickListener { openNews(item) }
            newsRow.addView(card)
        }
        newsScroll.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        if (hadFocus in 0 until newsRow.childCount) newsRow.getChildAt(hadFocus).requestFocus()
        scope.launch(Dispatchers.IO) { WallpaperService.prune(this@MainActivity, items.map { it.thumbnailUrl }, "news") }
    }

    /** Videos play in YouTube; a channel card opens the channel; anything else becomes a YouTube search. */
    private fun openNews(item: NewsService.Item) {
        val url = when {
            item.videoId.isNotBlank() -> "https://www.youtube.com/watch?v=${item.videoId}"
            item.channelOnly -> item.link
            // YouTube's TV app shows '+' literally, so spaces go as %20.
            else -> "https://www.youtube.com/results?search_query=" +
                java.net.URLEncoder.encode(item.title, "UTF-8").replace("+", "%20")
        }
        openInYouTube(url)
    }

    /** Opens a YouTube address in the YouTube app (the TV edition first), else in whatever takes it. */
    private fun openInYouTube(url: String) {
        val youtube = listOf("com.google.android.youtube.tv", "com.google.android.youtube")
            .firstOrNull { runCatching { packageManager.getPackageInfo(it, 0) }.isSuccess }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { if (youtube != null) setPackage(youtube) }
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                .onFailure { Toast.makeText(this, R.string.news_no_youtube, Toast.LENGTH_SHORT).show() }
        }
    }

    // ---- Football this week (a trial, compiled in but off unless built with -Psports=true) ------

    private fun footballLeague() = Football.league(prefs.footballLeague).let { chosen ->
        // A league that needed the key falls back to the first one once the key is gone.
        if (chosen in Football.available(prefs.footballKey.isNotBlank())) chosen else Football.LEAGUES.first()
    }

    /** Where-to-watch is a table for the United States, so it is shown only on a TV set to that country. */
    private fun footballWhere(league: Football.League): String =
        if (java.util.Locale.getDefault().country == "US") Football.usuallyOn(league) else ""

    private fun showFootballTitle(status: String = "") {
        footballTitle.text = footballLeague().name + " \u25BE" + if (status.isBlank()) "" else "  \u00B7  $status"
    }

    private fun chooseLeague() {
        val hasKey = prefs.footballKey.isNotBlank()
        val leagues = Football.available(hasKey)
        val labels = leagues.map { it.name } + if (hasKey) emptyList() else listOf(getString(R.string.football_more))
        dialog().setTitle(R.string.football_choose)
            .setSingleChoiceItems(labels.toTypedArray(), leagues.indexOf(footballLeague())) { d, which ->
                d.dismiss()
                if (which >= leagues.size) {
                    dialog().setTitle(R.string.football_more).setMessage(R.string.football_more_text)
                        .setPositiveButton(R.string.setting_phone_setup) { _, _ -> showPhoneSetup() }
                        .setNegativeButton(R.string.phone_setup_close, null).show()
                    return@setSingleChoiceItems
                }
                if (leagues[which].key == footballLeague().key) return@setSingleChoiceItems
                prefs.footballLeague = leagues[which].key
                footballRow.removeAllViews()
                lastFootballAt = 0L
                refreshFootball(force = false)
            }
            .show()
    }

    private fun refreshFootball(force: Boolean) {
        if (!BuildConfig.SPORTS_TRIAL || !prefs.footballEnabled) {
            footballBlock.visibility = View.GONE
            return
        }
        footballBlock.visibility = View.VISIBLE
        val today = LocalDate.now()
        val zone = java.time.ZoneId.systemDefault()
        val league = footballLeague()
        val key = prefs.footballKey
        // A stored week belongs to one day, one league and one source.
        val stamp = "$today ${league.key} ${if (key.isBlank()) "open" else "fd"} v2"
        val fresh = prefs.footballStamp(league.key) == stamp
        if (footballRow.childCount == 0 && fresh) renderFootball(Football.fromJson(prefs.footballCache(league.key)), league, key.isNotBlank() && league.fdCode != null)
        if (fresh && !force) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (footballBusy || (!force && lastFootballAt != 0L && now - lastFootballAt < FAILED_RETRY_MS)) return
        lastFootballAt = now
        footballBusy = true
        if (footballRow.childCount == 0) showFootballTitle(getString(R.string.releases_loading))
        val open = prefs.footballOpenOverride.takeIf { BuildConfig.DEBUG && it.isNotBlank() } ?: Football.OPEN
        val fd = prefs.footballFdOverride.takeIf { BuildConfig.DEBUG && it.isNotBlank() } ?: Football.FD
        scope.launch {
            var status = ""
            try {
                val (week, fromFd) = Football.fetch(league, key, today, zone, open, fd) { android.util.Log.w("Football", it) }
                android.util.Log.i("Football", "league=${league.key} source=${if (fromFd) "football-data" else "openfootball"} matches=${week.size} timed=${week.count { it.timed }} with score=${week.count { it.score.isNotBlank() }}")
                prefs.storeFootball(league.key, Football.toJson(week), stamp)
                if (league.key == footballLeague().key) renderFootball(week, league, fromFd)
            } catch (e: Football.Failure) {
                android.util.Log.w("Football", "league=${league.key}: ${e.message}")
                status = e.message ?: getString(R.string.releases_failed)
                if (force) Toast.makeText(this@MainActivity, "${league.name}: ${e.message}", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("Football", "failed: ${e.javaClass.simpleName}")
                status = getString(R.string.releases_failed)
            } finally {
                footballBusy = false
                if (league.key != footballLeague().key) { lastFootballAt = 0L; refreshFootball(force = false) }
                else if (status.isNotBlank()) showFootballTitle(status)
            }
        }
    }

    private fun matchDay(match: Football.Match, today: LocalDate): String {
        val day = java.time.Instant.ofEpochMilli(match.kickoff).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return when (day) {
            today -> getString(R.string.today)
            today.plusDays(1) -> getString(R.string.tomorrow)
            today.minusDays(1) -> getString(R.string.yesterday)
            else -> day.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
        }
    }

    private fun matchTime(match: Football.Match): String = when {
        match.score.isNotBlank() -> match.score
        Football.isOver(match, System.currentTimeMillis()) -> getString(R.string.football_played)
        !match.timed -> getString(R.string.football_tbc)
        else -> clockText(java.time.Instant.ofEpochMilli(match.kickoff).atZone(java.time.ZoneId.systemDefault()).toLocalTime())
    }

    private fun renderFootball(all: List<Football.Match>, league: Football.League, fromFd: Boolean) {
        val zone = java.time.ZoneId.systemDefault()
        // The week ahead (today included), then the last few days' results for their highlights.
        val week = Football.thisWeek(all, LocalDate.now(), zone)
        val results = Football.recent(all, LocalDate.now(), zone)
        footballWeek = week
        val inflater = LayoutInflater.from(this)
        val hadFocus = currentFocus?.let { footballRow.indexOfChild(it) } ?: -1
        footballRow.removeAllViews()
        val today = LocalDate.now()
        val where = footballWhere(league)
        if (week.isNotEmpty()) {
            // The whole week on one screen comes first: it is the quickest way to see what is on.
            val card = inflater.inflate(R.layout.item_match, footballRow, false)
            card.findViewById<TextView>(R.id.matchDay).text = league.name
            card.findViewById<TextView>(R.id.matchTime).setText(R.string.football_week)
            card.findViewById<TextView>(R.id.matchHome).text = resources.getQuantityString(R.plurals.football_matches, week.size, week.size)
            card.findViewById<View>(R.id.matchAway).visibility = View.GONE
            card.findViewById<View>(R.id.matchWhere).visibility = View.GONE
            card.setOnFocusChangeListener(glassCardFocus)
            card.setOnClickListener { showFootballWeek() }
            footballRow.addView(card)
        }
        val now = System.currentTimeMillis()
        for (match in week + results) {
            val over = Football.isOver(match, now)
            val card = inflater.inflate(R.layout.item_match, footballRow, false)
            card.findViewById<TextView>(R.id.matchDay).text = matchDay(match, today)
            card.findViewById<TextView>(R.id.matchTime).text = matchTime(match)
            card.findViewById<TextView>(R.id.matchHome).text = match.home
            card.findViewById<TextView>(R.id.matchAway).text = match.away
            card.findViewById<TextView>(R.id.matchWhere).apply {
                // Once a match is over, where it was shown gives way to where its highlights are.
                text = if (over) getString(R.string.football_highlights_short) else where
                visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
            }
            card.setOnFocusChangeListener(glassCardFocus)
            card.setOnClickListener { showMatch(match) }
            footballRow.addView(card)
        }
        findViewById<TextView>(R.id.footballSource).text = if (fromFd) Football.FD_CREDIT else Football.OPEN_CREDIT
        showFootballTitle(if (week.isEmpty()) getString(R.string.football_none) else "")
        if (week.isEmpty() && results.isEmpty()) footballRow.removeAllViews()
        if (hadFocus in 0 until footballRow.childCount) footballRow.getChildAt(hadFocus).requestFocus()
    }

    /** The app on this TV whose name matches, if there is one. */
    private fun appNamed(name: Regex): AppInfo? = allApps.firstOrNull { name.matches(it.label) }

    /** A match: when it is, and where it is usually shown, with a way into the apps for that which are on this TV. */
    private fun showMatch(match: Football.Match) {
        val league = Football.league(match.league)
        val day = java.time.Instant.ofEpochMilli(match.kickoff).atZone(java.time.ZoneId.systemDefault())
        val lines = ArrayList<String>()
        lines += listOfNotNull(league.name, match.round.takeIf { it.isNotBlank() }).joinToString(" · ")
        lines += day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())) + " · " +
            if (match.timed) clockText(day.toLocalTime()) else getString(R.string.football_tbc)
        if (match.score.isNotBlank()) lines += getString(R.string.football_final, match.score)
        val outlets = if (java.util.Locale.getDefault().country == "US") league.us.mapNotNull { Football.OUTLETS[it] } else emptyList()
        // Up to two ways in: the service's own app, and a live-TV app for a channel.
        val serviceApp = outlets.firstNotNullOfOrNull { o -> o.app?.let { appNamed(it) } }
        val channel = outlets.firstOrNull { it.app == null }
        val liveTv = if (channel != null) appNamed(Football.LIVE_TV) else null
        val over = Football.isOver(match, System.currentTimeMillis())
        if (outlets.isNotEmpty() && !over) {
            lines += getString(R.string.football_where, Football.usuallyOn(league))
            if (channel != null && liveTv != null) lines += getString(R.string.football_channel, channel.name, liveTv.label)
        }
        if (over) lines += getString(R.string.football_highlights_text)
        dialog().setTitle(getString(R.string.football_versus, match.home, match.away))
            .setMessage(lines.joinToString("\n\n"))
            .apply {
                if (over) {
                    // A played match: its highlights first, then the service's app, where a replay may be.
                    setPositiveButton(R.string.football_highlights) { _, _ ->
                        val query = "${match.home} ${match.away} ${league.name} highlights"
                        openInYouTube("https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20"))
                    }
                    if (serviceApp != null) setNeutralButton(getString(R.string.releases_open, serviceApp.label)) { _, _ -> openApp(serviceApp) }
                } else {
                    if (serviceApp != null) setPositiveButton(getString(R.string.releases_open, serviceApp.label)) { _, _ -> openApp(serviceApp) }
                    if (liveTv != null) setNeutralButton(getString(R.string.releases_open, liveTv.label)) { _, _ -> openApp(liveTv) }
                }
            }
            .setNegativeButton(R.string.phone_setup_close, null)
            .show()
    }

    private fun openApp(app: AppInfo) {
        runCatching { startActivity(app.launchIntent) }.onFailure {
            Toast.makeText(this, getString(R.string.cannot_open, app.label), Toast.LENGTH_SHORT).show()
        }
    }

    /** The week's matches as the calendar's seven-day grid: one column a day, a chip a match. */
    private fun showFootballWeek() {
        val week = footballWeek
        if (week.isEmpty()) return
        val league = footballLeague()
        val today = LocalDate.now()
        val zone = java.time.ZoneId.systemDefault()
        val events = week.map { m ->
            CalendarService.Event(java.time.Instant.ofEpochMilli(m.kickoff).atZone(zone), allDay = !m.timed,
                title = getString(R.string.football_versus, m.home, m.away), source = league.key)
        }
        val byEvent = events.zip(week).toMap()
        weekDialog?.dismiss()
        weekDialog = WeekDialog(
            this,
            WeekDialog.Colors(panel = themeColor(R.attr.tlCard) or 0xFF000000.toInt(), chip = themeColor(R.attr.tlButtonRest),
                primary = themeColor(R.attr.tlTextPrimary), secondary = themeColor(R.attr.tlTextSecondary), accent = themeColor(R.attr.tlAccent)),
            WeekDialog.Labels(
                title = league.name,
                more = { n -> getString(R.string.week_more, n) },
                day = { d -> if (d == today) getString(R.string.today) else d.format(DateTimeFormatter.ofPattern("EEE d", Locale.getDefault())) },
                time = { e, _ -> byEvent[e]?.let { matchTime(it) } ?: "" },
            ),
            onEvent = { e -> byEvent[e]?.let { showMatch(it) } },
            onMore = { day, list ->
                dialog().setTitle(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())))
                    .setItems(list.map { e -> "${byEvent[e]?.let { matchTime(it) }.orEmpty()}  ${e.title}" }.toTypedArray()) { _, which -> byEvent[list[which]]?.let { showMatch(it) } }
                    .show()
            },
        ).show(CalendarService.byDay(events, today, Football.DAYS), today, mapOf(league.key to Cal(league.key, "", 0)))
    }

    // ---- New and coming up (TMDB; a trial, compiled in but off unless built with -Ptmdb=true) ----

    private fun releasesMode() = Releases.Mode.of(prefs.releasesMode)

    private fun releasesGenre() = Releases.GENRES.firstOrNull { it.key == prefs.releasesGenre } ?: Releases.GENRES.first()

    private fun genreLabel(genre: Releases.Genre): String =
        resources.getStringArray(R.array.release_genres).getOrElse(Releases.GENRES.indexOf(genre)) { genre.key }

    private fun decadeLabel(decade: Int): String = when {
        decade <= 0 -> getString(R.string.releases_any_time)
        decade <= 1960 -> getString(R.string.releases_before_1970)
        else -> getString(R.string.releases_decade, decade)
    }

    private fun modeLabel(mode: Releases.Mode): String = when (mode) {
        Releases.Mode.NEW -> getString(R.string.releases_mode_new)
        Releases.Mode.TRENDING -> getString(R.string.releases_mode_trending)
        Releases.Mode.POPULAR -> getString(R.string.releases_mode_popular)
        Releases.Mode.TOP -> getString(R.string.releases_mode_top)
        // In the row's title the genre list goes by what was chosen: "Comedy · 1990s".
        Releases.Mode.GENRE -> genreLabel(releasesGenre()) + if (prefs.releasesDecade > 0) "  \u00B7  " + decadeLabel(prefs.releasesDecade) else ""
    }

    /** The row's title is a button; it names the list being shown and, in a few words, how the last fetch went. */
    private fun showReleasesTitle(status: String = "") {
        releasesTitle.text = modeLabel(releasesMode()) + " \u25BE" + if (status.isBlank()) "" else "  \u00B7  $status"
    }

    private fun chooseReleasesMode() {
        val modes = Releases.Mode.values()
        val labels = modes.map { if (it == Releases.Mode.GENRE) getString(R.string.releases_mode_genre) else modeLabel(it) }
        dialog().setTitle(R.string.releases_choose)
            .setSingleChoiceItems(labels.toTypedArray(), modes.indexOf(releasesMode())) { d, which ->
                d.dismiss()
                // The genre list asks which genre and decade each time, also when it is already showing.
                if (modes[which] == Releases.Mode.GENRE) { chooseGenre(); return@setSingleChoiceItems }
                if (modes[which] == releasesMode()) return@setSingleChoiceItems
                prefs.releasesMode = modes[which].key
                showOtherList()
            }
            .show()
    }

    private fun chooseGenre() {
        val names = resources.getStringArray(R.array.release_genres)
        dialog().setTitle(R.string.releases_choose_genre)
            .setSingleChoiceItems(names, Releases.GENRES.indexOf(releasesGenre())) { d, which ->
                d.dismiss()
                chooseDecade(Releases.GENRES[which])
            }
            .setOnCancelListener { chooseReleasesMode() }
            .show()
    }

    private fun chooseDecade(genre: Releases.Genre) {
        val decades = Releases.DECADES
        val current = if (genre.key == prefs.releasesGenre) decades.indexOf(prefs.releasesDecade).coerceAtLeast(0) else 0
        dialog().setTitle(getString(R.string.releases_choose_decade, genreLabel(genre)))
            .setSingleChoiceItems(decades.map { decadeLabel(it) }.toTypedArray(), current) { d, which ->
                d.dismiss()
                prefs.releasesGenre = genre.key
                prefs.releasesDecade = decades[which]
                prefs.releasesMode = Releases.Mode.GENRE.key
                showOtherList()
            }
            .setOnCancelListener { chooseGenre() }
            .show()
    }

    /** After another list was chosen: its cards replace the old ones, at once if it was fetched today. */
    private fun showOtherList() {
        releasesRow.removeAllViews()
        releasesPool = emptyList()
        releasesPage = 0
        releasesVisible = Releases.MAX_CARDS
        releasesMore = true
        lastReleasesAt = 0L
        refreshReleases(force = false)
    }

    /** Everything fetched so far for the list now showing, in row order; the row shows the first [releasesVisible] of it. */
    private var releasesPool: List<Releases.Title> = emptyList()
    /** The last page of the list fetched into the pool; 0 while only the stored first cards are known. */
    private var releasesPage = 0
    private var releasesVisible = Releases.MAX_CARDS
    /** False once a further page brought nothing new, so "Load more" has nothing to offer. */
    private var releasesMore = true
    private var releasesLoadingMore = false

    private suspend fun fetchReleases(mode: Releases.Mode, genre: Releases.Genre, decade: Int, page: Int): List<Releases.Title> {
        val installed = Releases.SERVICES.filter { svc -> svc.packages.any { runCatching { packageManager.getPackageInfo(it, 0) }.isSuccess } }
        val locale = java.util.Locale.getDefault()
        val api = prefs.tmdbApiOverride.takeIf { BuildConfig.DEBUG && it.isNotBlank() } ?: Releases.API
        val wikidata = if (BuildConfig.DEBUG && prefs.tmdbApiOverride.isNotBlank()) "$api/sparql" else Releases.WIKIDATA
        // Counts only: nothing logged here may name a title, an address or the key.
        val titles = Releases.fetch(prefs.tmdbKey, installed, locale.country.ifBlank { "US" }, locale.toLanguageTag(), LocalDate.now(), api, wikidata, mode, genre, decade, page) {
            android.util.Log.i("Releases", it)
        }
        android.util.Log.i("Releases", "list=${mode.key} page=$page services=${installed.size} titles=${titles.size} upcoming=${titles.count { it.upcoming }}")
        return titles
    }

    private fun refreshReleases(force: Boolean) {
        if (!BuildConfig.TMDB_TRIAL || !prefs.releasesEnabled || prefs.tmdbKey.isBlank()) {
            if (BuildConfig.TMDB_TRIAL && lastReleasesAt == 0L) {
                lastReleasesAt = 1L
                android.util.Log.i("Releases", "trial build; row ${if (prefs.tmdbKey.isBlank()) "waits for a key" else "is switched off"}")
            }
            releasesBlock.visibility = View.GONE
            return
        }
        // The block stays even when a list is empty: its title is how another list is chosen.
        releasesBlock.visibility = View.VISIBLE
        val today = LocalDate.now()
        val mode = releasesMode()
        val genre = releasesGenre()
        val decade = prefs.releasesDecade
        // One stored row per list; for the genre list it belongs to one genre and decade, which the stamp names.
        val stamp = currentStamp()
        val fresh = prefs.releasesStamp(mode.key) == stamp && prefs.releasesCache(mode.key).isNotBlank()
        val cached = prefs.releasesCache(mode.key).takeIf { mode != Releases.Mode.GENRE || fresh }.orEmpty()
        if (releasesRow.childCount == 0 && cached.isNotBlank()) {
            // Only the first cards are stored; "Load more" fetches the rest when it is asked for.
            releasesPool = Releases.fromJson(cached, today)
            releasesPage = 0
            releasesVisible = Releases.MAX_CARDS
            releasesMore = true
            renderReleases(releasesPool.take(releasesVisible), mode)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (fresh && !force) {
            showReleasesTitle(if (releasesRow.childCount == 0) getString(R.string.releases_nothing) else "")
            return
        }
        if (releasesBusy || (!force && lastReleasesAt != 0L && now - lastReleasesAt < FAILED_RETRY_MS)) return
        lastReleasesAt = now
        releasesBusy = true
        if (releasesRow.childCount == 0) showReleasesTitle(getString(R.string.releases_loading))
        scope.launch {
            var status = ""
            try {
                val titles = fetchReleases(mode, genre, decade, 1)
                prefs.storeReleases(mode.key, Releases.toJson(titles.take(Releases.MAX_CARDS)), stamp)
                if (titles.isEmpty()) status = getString(R.string.releases_nothing)
                if (stamp == currentStamp()) {
                    releasesPool = titles
                    releasesPage = 1
                    releasesVisible = Releases.MAX_CARDS
                    releasesMore = true
                    renderReleases(titles.take(releasesVisible), mode)
                }
            } catch (e: Releases.Failure) {
                android.util.Log.w("Releases", e.message ?: "failed")
                status = e.message ?: getString(R.string.releases_failed)
                if (force) Toast.makeText(this@MainActivity, getString(R.string.releases_error, e.message), Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("Releases", "failed: ${e.javaClass.simpleName}")
                status = getString(R.string.releases_failed)
            } finally {
                releasesBusy = false
                // Another list was chosen while this one was on its way: fetch that one now.
                if (stamp != currentStamp()) { lastReleasesAt = 0L; refreshReleases(force = false) }
                else showReleasesTitle(status)
            }
        }
    }

    /**
     * "Load more": the next cards of the list. What has been fetched and not yet shown comes
     * first; when that runs out the list's next page is asked for, and titles already in the row
     * are left out of it. A page that brings nothing new ends it.
     */
    private fun loadMoreReleases() {
        if (releasesLoadingMore) return
        val mode = releasesMode()
        if (releasesVisible < releasesPool.size) {
            releasesVisible += Releases.MAX_CARDS
            renderReleases(releasesPool.take(releasesVisible), mode)
            return
        }
        val genre = releasesGenre()
        val decade = prefs.releasesDecade
        val stamp = currentStamp()
        releasesLoadingMore = true
        (releasesRow.getChildAt(releasesRow.childCount - 1)?.findViewById<TextView>(R.id.releaseTitle))?.setText(R.string.releases_loading_more)
        scope.launch {
            try {
                var added = 0
                var tries = 0
                // A page can hold only titles the row already has; then the one after it is tried, once.
                while (added == 0 && tries < 2) {
                    val page = releasesPage + 1
                    val more = fetchReleases(mode, genre, decade, page)
                    tries++
                    if (stamp != currentStamp()) return@launch
                    releasesPage = page
                    if (more.isEmpty()) break
                    val have = releasesPool.map { it.tv to it.id }.toHashSet()
                    val unseen = more.filter { have.add(it.tv to it.id) }
                    releasesPool = releasesPool + unseen
                    added = unseen.size
                }
                android.util.Log.i("Releases", "load more: list=${mode.key} page=$releasesPage added=$added pool=${releasesPool.size}")
                if (added == 0) {
                    releasesMore = false
                    Toast.makeText(this@MainActivity, R.string.releases_no_more, Toast.LENGTH_SHORT).show()
                } else {
                    releasesVisible = (releasesVisible + Releases.MAX_CARDS).coerceAtMost(releasesPool.size)
                }
                renderReleases(releasesPool.take(releasesVisible), mode)
            } catch (e: Releases.Failure) {
                android.util.Log.w("Releases", "load more: ${e.message}")
                Toast.makeText(this@MainActivity, getString(R.string.releases_error, e.message), Toast.LENGTH_LONG).show()
                renderReleases(releasesPool.take(releasesVisible), mode)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("Releases", "load more failed: ${e.javaClass.simpleName}")
                renderReleases(releasesPool.take(releasesVisible), mode)
            } finally {
                releasesLoadingMore = false
            }
        }
    }

    /** Names the list now chosen, the day and the fetching logic: what a stored or arriving row must match to be shown. */
    private fun currentStamp(): String {
        val mode = releasesMode()
        return "${LocalDate.now()} v${Releases.VERSION}" + if (mode == Releases.Mode.GENRE) " ${releasesGenre().key}/${prefs.releasesDecade}" else ""
    }

    private fun renderReleases(titles: List<Releases.Title>, mode: Releases.Mode) {
        val inflater = LayoutInflater.from(this)
        val hadFocus = currentFocus?.let { releasesRow.indexOfChild(it) } ?: -1
        releasesRow.removeAllViews()
        val width = resources.getDimensionPixelSize(R.dimen.news_card_width)
        val height = resources.getDimensionPixelSize(R.dimen.news_thumb_height)
        val images = (prefs.tmdbImagesOverride.takeIf { BuildConfig.DEBUG && it.isNotBlank() } ?: Releases.IMAGES) + Releases.IMAGE_SIZE
        val day = java.time.format.DateTimeFormatter.ofPattern("d MMM")
        for (title in titles) {
            val card = inflater.inflate(R.layout.item_release, releasesRow, false)
            val kind = getString(if (title.tv) R.string.releases_series else R.string.releases_film)
            card.findViewById<TextView>(R.id.releaseService).text =
                getString(R.string.releases_service_and_kind, title.service.ifBlank { getString(R.string.releases_elsewhere) }, kind)
            card.findViewById<TextView>(R.id.releaseTitle).text = title.name
            card.findViewById<TextView>(R.id.releaseWhen).text = when {
                title.upcoming -> getString(R.string.releases_from, runCatching { LocalDate.parse(title.date).format(day) }.getOrDefault(title.date))
                mode == Releases.Mode.NEW -> getString(R.string.releases_new)
                // The other lists hold titles of any age: say how old, and how well liked.
                else -> listOfNotNull(
                    if (title.rating > 0) "\u2605 " + String.format(java.util.Locale.getDefault(), "%.1f", title.rating) else null,
                    title.date.take(4),
                ).joinToString("  \u00B7  ")
            }
            card.findViewById<View>(R.id.releaseDirect).visibility = if (opensDirectly(title)) View.VISIBLE else View.GONE
            val image = card.findViewById<ImageView>(R.id.releaseImage)
            scope.launch {
                val bmp = WallpaperService.load(this@MainActivity, WorldPhotos.Photo(images + title.image, "", "", ""), width, height, "releases")
                if (bmp != null && card.parent === releasesRow) image.setImageBitmap(bmp)
            }
            card.setOnFocusChangeListener(glassCardFocus)
            card.setOnClickListener { openRelease(title) }
            // Holding OK shows what the title is, with its trailer, also for a card that would open straight away.
            card.setOnLongClickListener { showRelease(title); true }
            releasesRow.addView(card)
        }
        if (titles.isNotEmpty() && (releasesMore || releasesVisible < releasesPool.size)) {
            // The last card asks for more of the same list. It takes the place the next title will have, so the highlight stays put.
            val card = inflater.inflate(R.layout.item_release, releasesRow, false)
            card.findViewById<TextView>(R.id.releaseService).text = modeLabel(mode)
            card.findViewById<TextView>(R.id.releaseTitle).setText(R.string.releases_load_more)
            card.findViewById<TextView>(R.id.releaseWhen).text = getString(R.string.releases_shown, titles.size)
            card.setOnFocusChangeListener(glassCardFocus)
            card.setOnClickListener { loadMoreReleases() }
            releasesRow.addView(card)
        }
        showReleasesTitle(if (titles.isEmpty()) getString(R.string.releases_nothing) else "")
        // The highlight stays where it was; if that card is gone (the last "Load more"), it goes to the last title.
        if (hadFocus >= 0 && releasesRow.childCount > 0) releasesRow.getChildAt(hadFocus.coerceAtMost(releasesRow.childCount - 1)).requestFocus()
        // Pictures of every list fetched today are kept, so going back to a list does not fetch them again.
        val today = LocalDate.now()
        val keep = Releases.Mode.values().flatMap { Releases.fromJson(prefs.releasesCache(it.key), today) }.map { images + it.image } + releasesPool.map { images + it.image }
        scope.launch(Dispatchers.IO) { WallpaperService.prune(this@MainActivity, keep, "releases") }
    }

    /**
     * A title that is out opens in its app: its own page where the link is known, else the app's
     * search for it where the app takes one. Otherwise (not out yet, or an app that would only
     * open at its front page) the card shows what it is, with a button into the app.
     */
    private fun openRelease(title: Releases.Title) {
        val svc = Releases.SERVICES.firstOrNull { it.label == title.service }
        if (svc != null && opensDirectly(title)) launchRelease(title, svc) else showRelease(title)
    }

    /**
     * What a title is: reached by pressing a card that cannot open directly, or by holding OK on
     * any card. While it is open the title is looked up once more for its trailer and, when none of
     * the installed apps has it, for where it can be watched instead.
     */
    private fun showRelease(title: Releases.Title) {
        val svc = Releases.SERVICES.firstOrNull { it.label == title.service }
        val day = runCatching { LocalDate.parse(title.date).format(DateTimeFormatter.ofPattern("d MMMM yyyy")) }.getOrDefault(title.date)
        val kind = getString(if (title.tv) R.string.releases_series else R.string.releases_film)
        val line = getString(R.string.releases_service_and_kind, svc?.label ?: getString(R.string.releases_elsewhere), kind) + " · " +
            (if (title.upcoming) getString(R.string.releases_from, day) else day)
        val about = listOf(line, title.overview.ifBlank { getString(R.string.releases_no_overview) })
        fun text(last: String) = (about + last).joinToString("\n\n")
        val closing = when {
            svc == null -> getString(R.string.releases_looking)
            title.upcoming -> getString(R.string.releases_not_out)
            opensDirectly(title) -> ""
            else -> getString(R.string.releases_front_page, svc.label)
        }
        var trailer = ""
        var actions: List<Pair<String, () -> Unit>> = emptyList()
        val shown = dialog().setTitle(title.name)
            .setMessage(if (closing.isBlank()) about.joinToString("\n\n") else text(closing))
            .apply {
                if (svc != null) setPositiveButton(getString(R.string.releases_open, svc.label)) { _, _ -> launchRelease(title, svc) }
                // With no app of the viewer's to open, the main button leads to what can be done instead.
                else setPositiveButton(R.string.releases_ways_button) { _, _ -> chooseWay(title, actions) }
            }
            .setNeutralButton(R.string.releases_trailer) { _, _ -> if (trailer.isNotBlank()) openInYouTube("https://www.youtube.com/watch?v=$trailer") }
            .setNegativeButton(R.string.phone_setup_close, null)
            .show()
        // The Trailer button appears only once a trailer is known to exist.
        val trailerButton = shown.getButton(AlertDialog.BUTTON_NEUTRAL)
        trailerButton?.visibility = View.GONE
        val waysButton = if (svc == null) shown.getButton(AlertDialog.BUTTON_POSITIVE) else null
        waysButton?.visibility = View.GONE
        val locale = java.util.Locale.getDefault()
        val region = locale.country.ifBlank { "US" }
        val api = prefs.tmdbApiOverride.takeIf { BuildConfig.DEBUG && it.isNotBlank() } ?: Releases.API
        scope.launch {
            val (ways, video) = Releases.details(prefs.tmdbKey, title, region, locale.toLanguageTag(), api)
            // Counts only, as everywhere in this row's log.
            android.util.Log.i("Releases", "details: ways=${ways?.let { "stream ${it.stream.size} free ${it.free.size} rent ${it.rent.size} buy ${it.buy.size}" } ?: "unknown"} trailer=${if (video.isBlank()) "no" else "yes"}")
            if (!shown.isShowing) return@launch
            if (video.isNotBlank()) { trailer = video; trailerButton?.visibility = View.VISIBLE }
            if (svc == null) {
                shown.findViewById<TextView>(android.R.id.message)?.text = text(waysText(ways))
                actions = if (ways == null) emptyList() else wayActions(title, ways)
                if (actions.isNotEmpty()) waysButton?.visibility = View.VISIBLE
            }
        }
    }

    private fun installedPackage(packages: List<String>): String? =
        packages.firstOrNull { runCatching { packageManager.getPackageInfo(it, 0) }.isSuccess }

    /**
     * What can actually be done from a TV about a title none of the installed streaming apps has:
     * open it where an installed app rents or sells it, fetch the app of a service that streams
     * it, or take the links to a phone. A TV has no browser, so a plain web link would lead nowhere.
     */
    private fun wayActions(title: Releases.Title, ways: Releases.Ways): List<Pair<String, () -> Unit>> {
        val out = ArrayList<Pair<String, () -> Unit>>()
        val shops = ways.rent + ways.buy
        val region = java.util.Locale.getDefault().country.ifBlank { "US" }
        fun service(label: String) = Releases.SERVICES.first { it.label == label }
        // Apple's and Amazon's shops are inside their streaming apps; Google's films are sold on YouTube.
        if (shops.any { it.startsWith("Apple TV") }) service("Apple TV").let { apple ->
            if (installedPackage(apple.packages) != null) out += getString(R.string.releases_way_shop, apple.label) to {
                scope.launch {
                    val api = prefs.tmdbApiOverride.takeIf { BuildConfig.DEBUG && it.isNotBlank() }
                    val page = Releases.ownPage(title, apple, region, if (api != null) "$api/sparql" else Releases.WIKIDATA)
                    launchRelease(title.copy(service = apple.label, link = page), apple)
                }
                Unit
            }
        }
        if (shops.any { it.startsWith("Amazon") }) service("Prime Video").let { prime ->
            if (installedPackage(prime.packages) != null) out += getString(R.string.releases_way_shop, prime.label) to {
                launchRelease(title.copy(service = prime.label, link = ""), prime)
            }
        }
        if (shops.any { it.contains("Google Play") || it.contains("YouTube") } &&
            installedPackage(listOf("com.google.android.youtube.tv", "com.google.android.youtube")) != null) {
            out += getString(R.string.releases_way_shop, "YouTube") to {
                openInYouTube("https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(title.name, "UTF-8").replace("+", "%20"))
            }
        }
        // A service that streams it and whose app is known, but is not on this TV.
        val offered = HashSet<String>()
        for (name in ways.stream + ways.free) {
            val svc = Releases.SERVICES.firstOrNull { it.names.matches(name) } ?: continue
            if (installedPackage(svc.packages) != null || !offered.add(svc.label)) continue
            out += getString(R.string.releases_way_get, svc.label) to {
                val pkg = svc.packages.first()
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))) }.onFailure {
                    Toast.makeText(this, getString(R.string.releases_no_app, "Google Play"), Toast.LENGTH_SHORT).show()
                }
                Unit
            }
        }
        if (ways.link.isNotBlank()) out += getString(R.string.releases_way_phone) to { showWatchCode(title, ways.link) }
        return out
    }

    private fun chooseWay(title: Releases.Title, actions: List<Pair<String, () -> Unit>>) {
        if (actions.isEmpty()) return
        dialog().setTitle(getString(R.string.releases_ways_title, title.name))
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .setOnCancelListener { showRelease(title) }
            .show()
    }

    /** The page with links to every place a title can be watched, as a QR code for a phone. */
    private fun showWatchCode(title: Releases.Title, link: String) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_phone_setup, null)
        view.findViewById<ImageView>(R.id.setupQr).setImageBitmap(qrBitmap(link, 512))
        view.findViewById<TextView>(R.id.setupText).setText(R.string.releases_phone_text)
        view.findViewById<TextView>(R.id.setupAddress).text = link.removePrefix("https://www.").substringBefore('?')
        view.findViewById<TextView>(R.id.setupCode).visibility = View.GONE
        view.findViewById<TextView>(R.id.setupStatus).visibility = View.GONE
        dialog().setTitle(title.name).setView(view)
            .setPositiveButton(R.string.phone_setup_close, null)
            .setOnCancelListener { showRelease(title) }
            .show()
    }

    /** Where else a title can be watched, one line per way; the names come from JustWatch by way of TMDB, and say so. */
    private fun waysText(ways: Releases.Ways?): String {
        if (ways == null) return getString(R.string.releases_not_on_apps)
        if (ways.none) return getString(R.string.releases_no_ways)
        return listOfNotNull(
            getString(R.string.releases_not_on_yours),
            ways.stream.takeIf { it.isNotEmpty() }?.let { getString(R.string.releases_stream, it.joinToString(", ")) },
            ways.free.takeIf { it.isNotEmpty() }?.let { getString(R.string.releases_free, it.joinToString(", ")) },
            ways.rent.takeIf { it.isNotEmpty() }?.let { getString(R.string.releases_rent, it.joinToString(", ")) },
            ways.buy.takeIf { it.isNotEmpty() }?.let { getString(R.string.releases_buy, it.joinToString(", ")) },
            getString(R.string.releases_ways_source),
        ).joinToString("\n")
    }

    /** True when pressing the card lands on the title: it is out, and its own page or a search for it can be opened. */
    private fun opensDirectly(title: Releases.Title): Boolean {
        val svc = Releases.SERVICES.firstOrNull { it.label == title.service } ?: return false
        return !title.upcoming && (title.link.isNotBlank() || (svc.search != null && svc.exact == null))
    }

    private fun launchRelease(title: Releases.Title, svc: Releases.Service) {
        val pkg = svc.packages.firstOrNull { runCatching { packageManager.getPackageInfo(it, 0) }.isSuccess }
        val search = svc.search?.invoke(java.net.URLEncoder.encode(title.name, "UTF-8").replace("+", "%20"))
        val opened = pkg != null && listOfNotNull(title.link.takeIf { it.isNotBlank() }, search).any { url ->
            runCatching { startActivity(AskDialog.titleIntent(url, pkg)) }.isSuccess
        } || pkg != null && runCatching {
            startActivity(packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: packageManager.getLaunchIntentForPackage(pkg)!!)
        }.isSuccess
        if (!opened) Toast.makeText(this, getString(R.string.releases_no_app, svc.label), Toast.LENGTH_SHORT).show()
    }

    private fun ageLabel(published: Long): String {
        if (published <= 0) return ""
        val minutes = ((System.currentTimeMillis() - published) / 60_000L).coerceAtLeast(0)
        return when {
            minutes < 2 -> getString(R.string.news_just_now)
            minutes < 60 -> getString(R.string.news_minutes_ago, minutes.toInt())
            minutes < 24 * 60 -> getString(R.string.news_hours_ago, (minutes / 60).toInt())
            else -> getString(R.string.news_days_ago, (minutes / (24 * 60)).toInt())
        }
    }

    /** Tick the well-known feeds, or type other URLs. */
    private fun showNewsChooser() {
        val current = newsUrls().toMutableList()
        val presets = NewsService.PRESETS
        val checked = BooleanArray(presets.size) { presets[it].url in current }
        dialog().setTitle(R.string.news_title)
            .setMultiChoiceItems(presets.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                val url = presets[which].url
                if (isChecked) { if (url !in current) current.add(url) } else current.remove(url)
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.newsUrls = current.joinToString(" ")
                refreshNews(force = true)
            }
            .setNeutralButton(R.string.news_custom) { _, _ ->
                val custom = current.filter { url -> presets.none { it.url == url } }.joinToString(" ")
                val shown = custom.split(' ').filter { it.isNotBlank() }
                    .joinToString(" ") { NewsService.channelIdOf(it) ?: it }
                promptText(getString(R.string.news_custom_prompt), shown, "https://example.com/feed.xml") { typed ->
                    val keep = current.filter { url -> presets.any { it.url == url } }
                    prefs.newsUrls = (keep + NewsService.normalise(typed)).joinToString(" ")
                    refreshNews(force = true)
                }
            }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
            .show()
    }

    // ---- What's on tonight (written by the Ask assistant once a day) -----------------------

    private fun refreshTonight(force: Boolean) {
        if (!prefs.tonightEnabled) {
            tonightCard.visibility = View.GONE
            return
        }
        val (client, _) = assistantAndPanel() ?: run { tonightCard.visibility = View.GONE; return }
        val today = LocalDate.now().toString()
        if (prefs.tonightDate == today && prefs.tonightText.isNotBlank()) {
            renderTonight(prefs.tonightText)
            return
        }
        val now = System.currentTimeMillis()
        if (tonightBusy || (!force && now - lastTonightAt < TONIGHT_RETRY_MS)) return
        lastTonightAt = now
        tonightBusy = true
        if (prefs.tonightText.isBlank()) renderTonight(getString(R.string.tonight_loading, client.name))
        val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.getDefault()))
        val interests = prefs.tonightInterests
        val taste = if (interests.isEmpty()) "" else
            " The viewer likes: ${interests.joinToString(", ")}. Choose picks that fit those interests" +
            (if ("Sports" in interests) "." else "; skip live sport unless it is a major event.")
        val question = "It is $date. What is worth watching tonight?$taste Answer with exactly three lines and nothing " +
            "else, each at most fourteen words, in this order: a live sport, game or TV event on tonight with its " +
            "channel or service and local start time; a new or much talked-about series or film on a streaming " +
            "service; a great film for a rewatch. If you cannot be sure of tonight's live schedule, or live events " +
            "don't fit the viewer's interests, make the first line another streaming pick instead of guessing. " +
            "Write each line as the title, a colon, then why. No numbering, no introduction."
        scope.launch {
            try {
                val a = client.ask(question)
                if (a.refused || a.text.isBlank()) throw IllegalStateException(getString(R.string.ask_empty))
                prefs.tonightText = a.text.lines().map { it.trim().trimStart('-', '•', '*', ' ') }
                    .filter { it.isNotBlank() }.take(3).joinToString("\n")
                prefs.tonightTitles = a.titles
                prefs.tonightDate = today
                renderTonight(prefs.tonightText)
            } catch (e: Exception) {
                android.util.Log.w("Tonight", "failed", e)
                if (prefs.tonightText.isBlank()) {
                    renderTonight(getString(R.string.tonight_failed, e.message ?: client.name))
                } else {
                    renderTonight(prefs.tonightText)
                }
            } finally {
                tonightBusy = false
            }
        }
    }

    private fun showTonightInterests() {
        val all = resources.getStringArray(R.array.tonight_interests)
        val chosen = prefs.tonightInterests.toMutableList()
        val checked = BooleanArray(all.size) { all[it] in chosen }
        dialog().setTitle(R.string.tonight_interests_title)
            .setMultiChoiceItems(all, checked) { _, which, isChecked ->
                if (isChecked) { if (all[which] !in chosen) chosen.add(all[which]) } else chosen.remove(all[which])
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val ordered = all.filter { it in chosen }
                if (ordered != prefs.tonightInterests) {
                    prefs.tonightInterests = ordered
                    prefs.tonightDate = ""
                    refreshTonight(force = true)
                }
            }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
            .show()
    }

    private fun renderTonight(text: String) {
        findViewById<TextView>(R.id.tonightText).apply { if (this.text.toString() != text) this.text = text }
        tonightCard.visibility = View.VISIBLE
    }

    private fun showTonightDetails() {
        val (client, panel) = assistantAndPanel() ?: return
        val text = prefs.tonightText.ifBlank { findViewById<TextView>(R.id.tonightText).text.toString() }
        val titles = prefs.tonightTitles
        val b = dialog().setTitle(R.string.tonight_heading)
            .setNeutralButton(R.string.tonight_refresh) { _, _ ->
                prefs.tonightDate = ""
                refreshTonight(force = true)
            }
            .setPositiveButton(R.string.tonight_more) { _, _ -> panel.show() }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
        if (titles.isEmpty()) {
            b.setMessage(text)
        } else {
            // The lines, then one row per title that can be opened in a streaming app.
            val items = (text.lines().map { it } + titles.map { getString(R.string.ask_open_title, it) }).toTypedArray()
            val lineCount = text.lines().size
            b.setItems(items) { _, which -> if (which >= lineCount) panel.openTitle(titles[which - lineCount]) }
        }
        b.show()
        android.util.Log.d("Tonight", "by ${client.name}")
    }

    // ---- Home Assistant -------------------------------------------------------------------

    private fun haClient(): HomeAssistant? {
        val url = prefs.haUrl
        val token = prefs.haToken
        if (url.isBlank() || token.isBlank()) return null
        return ha ?: HomeAssistant(url, token).also { ha = it }
    }

    private fun refreshHa(force: Boolean) {
        val client = haClient()
        val wanted = prefs.haEntities
        if (client == null || wanted.isEmpty()) {
            haScroll.visibility = View.GONE
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastHaAt < HA_REFRESH_MS) return
        lastHaAt = now
        scope.launch {
            try {
                val byId = client.states().associateBy { it.id }
                haEntities = wanted.mapNotNull { byId[it] }
                haFailed = false
                haScroll.alpha = 1f
                renderHa()
            } catch (e: HomeAssistant.AuthException) {
                if (!haFailed) Toast.makeText(this@MainActivity, R.string.ha_auth_failed, Toast.LENGTH_LONG).show()
                haFailed = true
                haScroll.visibility = View.GONE
            } catch (e: Exception) {
                android.util.Log.w("HA", "refresh failed", e)
                if (!haFailed && haEntities.isEmpty()) {
                    Toast.makeText(this@MainActivity, getString(R.string.ha_error, prefs.haUrl), Toast.LENGTH_SHORT).show()
                }
                haFailed = true
                // Keep the last known chips but dim them: the server is unreachable right now.
                haScroll.alpha = 0.5f
            }
        }
    }

    private fun renderHa() {
        val inflater = LayoutInflater.from(this)
        val hadFocus = currentFocus?.let { haRow.indexOfChild(it) } ?: -1
        haRow.removeAllViews()
        for (e in haEntities) {
            val chip = inflater.inflate(R.layout.item_ha, haRow, false)
            chip.findViewById<TextView>(R.id.haName).text = e.name
            chip.findViewById<TextView>(R.id.haState).text = e.stateLabel()
            chip.alpha = if (e.state == "unavailable") 0.5f else 1f
            chip.setOnFocusChangeListener { v, focused ->
                val scale = if (focused) 1.08f else 1f
                v.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
            }
            chip.setOnClickListener { pressHa(e) }
            haRow.addView(chip)
        }
        haScroll.visibility = if (haEntities.isEmpty()) View.GONE else View.VISIBLE
        if (hadFocus in 0 until haRow.childCount) haRow.getChildAt(hadFocus).requestFocus()
    }

    private fun pressHa(e: HomeAssistant.Entity) {
        val client = haClient() ?: return
        if (!e.actionable) {
            dialog().setTitle(e.name).setMessage("${e.id}\n${e.stateLabel()}").setPositiveButton(android.R.string.ok, null).show()
            return
        }
        if (haBusy) return
        haBusy = true
        scope.launch {
            try {
                client.act(e)
                // Optimistic flip for toggles; the real state arrives with the resync.
                if (e.domain in HomeAssistant.TOGGLE && (e.state == "on" || e.state == "off")) {
                    haEntities = haEntities.map { if (it.id == e.id) it.copy(state = if (e.state == "on") "off" else "on") else it }
                    renderHa()
                }
                handler.removeCallbacks(haResync)
                handler.postDelayed(haResync, HA_RESYNC_MS)
            } catch (ex: HomeAssistant.AuthException) {
                Toast.makeText(this@MainActivity, R.string.ha_auth_failed, Toast.LENGTH_LONG).show()
            } catch (ex: java.io.IOException) {
                // The server did not answer at all: say that, not that it turned the request down.
                android.util.Log.w("HA", "action could not reach the server: ${ex.javaClass.simpleName}")
                Toast.makeText(this@MainActivity, getString(R.string.ha_error, prefs.haUrl), Toast.LENGTH_LONG).show()
            } catch (ex: Exception) {
                android.util.Log.w("HA", "action failed", ex)
                Toast.makeText(this@MainActivity, getString(R.string.ha_action_failed, ex.message ?: ""), Toast.LENGTH_SHORT).show()
            } finally {
                haBusy = false
            }
        }
    }

    private fun showHaSettings() {
        val items: List<Pair<String, () -> Unit>> = listOf(
            getString(R.string.ha_url_item, prefs.haUrl.ifBlank { getString(R.string.not_set) }) to {
                promptText(getString(R.string.ha_url_prompt), prefs.haUrl, "http://homeassistant.local:8123") {
                    prefs.haUrl = it
                    ha = null
                    haFailed = false
                    refreshHa(force = true)
                }
            },
            getString(R.string.ha_token_item, if (prefs.haToken.isBlank()) getString(R.string.not_set) else getString(R.string.configured)) to {
                promptText(getString(R.string.ha_token_prompt), prefs.haToken, "") {
                    prefs.haToken = it
                    ha = null
                    haFailed = false
                    refreshHa(force = true)
                }
            },
            getString(R.string.ha_entities_item, prefs.haEntities.size) to { showHaEntityChooser() },
        )
        // (No setMessage here: an AlertDialog shows either a message or a list, not both.)
        dialog().setTitle(R.string.ha_title).setOnCancelListener { showSettings() }
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> openFrom(::showHaSettings) { items[which].second() } }
            .show()
    }

    /** Lists the server's lights, switches, scenes, scripts and sensors; ticked ones go on the row. */
    private fun showHaEntityChooser() {
        val client = haClient()
        if (client == null) {
            Toast.makeText(this, R.string.ha_help, Toast.LENGTH_LONG).show()
            return
        }
        scope.launch {
            val all = try {
                client.states().filter { it.supported }.sortedWith(compareBy({ it.domain }, { it.name.lowercase() }))
            } catch (e: HomeAssistant.AuthException) {
                Toast.makeText(this@MainActivity, R.string.ha_auth_failed, Toast.LENGTH_LONG).show(); return@launch
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, getString(R.string.ha_error, prefs.haUrl), Toast.LENGTH_LONG).show(); return@launch
            }
            if (all.isEmpty()) {
                Toast.makeText(this@MainActivity, R.string.ha_entities_none, Toast.LENGTH_LONG).show(); return@launch
            }
            val chosen = prefs.haEntities.toMutableList()
            val checked = BooleanArray(all.size) { all[it].id in chosen }
            val labels = all.map { "${it.name}  ·  ${it.domain.replace('_', ' ')}" }.toTypedArray()
            dialog().setTitle(R.string.ha_entities_title)
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    val id = all[which].id
                    if (isChecked) { if (id !in chosen) chosen.add(id) } else chosen.remove(id)
                }
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    // Keep the list's own order (by kind, then name) so the row is predictable.
                    prefs.haEntities = all.map { it.id }.filter { it in chosen }
                    refreshHa(force = true)
                }
                .setNegativeButton(android.R.string.cancel, backOneLevel)
                .show()
        }
    }

    // ---- Mitsubishi Comfort (Kumo) ---------------------------------------------------------

    private fun refreshKumo(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastAcAt < KUMO_REFRESH_MS) return
        lastAcAt = now
        val units = kumoUnits
        scope.launch {
            val statuses = HashMap(kumoStatus)
            var missing = false
            for (u in units) {
                val st = if (!u.viaCloud() && u.address.isBlank()) null else kumoStatusOf(u)
                if (st == null) { statuses.remove(u.serial); if (!u.viaCloud()) missing = true; continue }
                statuses[u.serial] = st
                if (st.power) kumoLastMode[u.serial] = KumoClient.baseMode(st.mode)
                if (u.serial !in kumoProfiles) kumoProfileOf(u)?.let { kumoProfiles = kumoProfiles + (u.serial to it) }
            }
            kumoStatus = statuses
            renderKumo()
            // An adapter that stopped answering has usually moved to a new address: look again.
            if (missing && !kumoRelocating) relocateKumo(units)
            if (kumoCloudExpired) {
                kumoCloudExpired = false
                Toast.makeText(this@MainActivity, R.string.kumo_signin_expired, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun relocateKumo(units: List<KumoClient.Unit>, onDone: (() -> Unit)? = null) {
        kumoRelocating = true
        scope.launch {
            try {
                val local = units.filterNot { it.viaCloud() }
                val found = KumoClient.locate(local, prefer = local.map { it.address }).associateBy { it.serial }
                val located = units.map { found[it.serial] ?: it }
                if (located != units) {
                    kumoUnits = located
                    prefs.kumoUnits = located
                }
            } finally {
                kumoRelocating = false
                onDone?.invoke()
            }
        }
    }

    private fun renderKumo() {
        val u = kumoUnit ?: run { acCard.visibility = View.GONE; return }
        val st = kumoStatus[u.serial]
        acCard.visibility = View.VISIBLE
        findViewById<TextView>(R.id.acName).text = if (kumoUnits.size > 1) "${u.label}  ▸" else u.label
        val temp = findViewById<TextView>(R.id.acTemp)
        temp.text = when {
            st == null -> getString(if (!u.viaCloud() && (u.address.isBlank() || kumoRelocating)) R.string.kumo_searching else R.string.cielo_offline)
            !st.power -> getString(R.string.cielo_off)
            else -> st.setPoint()?.let { kumoTempText(it) } ?: "—"
        }
        val mode = st?.mode?.takeIf { it != "off" } ?: kumoLastMode[u.serial] ?: "cool"
        findViewById<TextView>(R.id.acMode).text = KumoClient.modeLabel(mode)
        findViewById<TextView>(R.id.acFan).text = getString(R.string.cielo_fan, st?.fanSpeed?.let { KumoClient.fanLabel(it) } ?: "—")
        val room = buildString {
            st?.roomTemp?.let { append(getString(R.string.cielo_room, kumoTempText(it))) }
            st?.humidity?.let { if (isNotEmpty()) append(" · "); append("${it.toInt()}%") }
        }
        findViewById<TextView>(R.id.acRoom).text = room
        findViewById<TextView>(R.id.acRoom).visibility = if (room.isBlank()) View.GONE else View.VISIBLE
        val hasSetPoint = st?.power == true && st.setPoint() != null
        listOf(R.id.acMinus, R.id.acPlus).forEach { findViewById<View>(it).alpha = if (hasSetPoint) 1f else 0.4f }
    }

    private fun kumoTempText(celsius: Double): String =
        if (prefs.fahrenheit) "${KumoClient.cToF(celsius)}°"
        else if (celsius % 1.0 == 0.0) "${celsius.toInt()}°" else "%.1f°".format(Locale.getDefault(), celsius)

    private fun kumoNextUnit() {
        if (kumoUnits.size < 2) return
        val i = kumoUnits.indexOfFirst { it.serial == kumoUnit?.serial }
        prefs.kumoSelected = kumoUnits[(i + 1).mod(kumoUnits.size)].serial
        renderKumo()
    }

    /** Runs one command against the selected unit, then shows its real state a moment later. */
    private fun kumoCommand(optimistic: (KumoClient.Status) -> KumoClient.Status, local: suspend (KumoClient.Unit) -> Boolean, viaCloud: suspend (KumoClient.Cloud, String) -> Boolean) {
        val u = kumoUnit ?: return
        if (kumoBusy || (!u.viaCloud() && u.address.isBlank())) return
        kumoBusy = true
        kumoStatus[u.serial]?.let { kumoStatus = kumoStatus + (u.serial to optimistic(it)); renderKumo() }
        scope.launch {
            try {
                val ok = if (!u.viaCloud()) local(u) else {
                    val c = cloud()
                    if (c == null) false else try { viaCloud(c, u.serial) } catch (e: KumoClient.AuthException) {
                        Toast.makeText(this@MainActivity, R.string.kumo_signin_expired, Toast.LENGTH_LONG).show(); true
                    }
                }
                if (!ok) Toast.makeText(this@MainActivity, R.string.kumo_error, Toast.LENGTH_SHORT).show()
            } finally {
                kumoBusy = false
                handler.removeCallbacks(acResync)
                handler.postDelayed(acResync, KUMO_RESYNC_MS)
            }
        }
    }

    private fun kumoPower() {
        val u = kumoUnit ?: return
        val st = kumoStatus[u.serial] ?: return
        val next = if (st.power) "off" else (kumoLastMode[u.serial] ?: "cool")
        kumoCommand({ it.copy(mode = next) }, { KumoClient.setMode(it, next) }) { c, s -> c.setMode(s, next) }
    }

    private fun kumoNextMode() {
        val u = kumoUnit ?: return
        val current = kumoStatus[u.serial]?.mode?.takeIf { it != "off" }?.let { KumoClient.baseMode(it) } ?: kumoLastMode[u.serial] ?: "cool"
        val known = kumoProfiles[u.serial]?.modes ?: listOf("cool", "heat")
        // A unit running auto supports it even when its profile doesn't say so.
        val modes = if (current == "auto" && "auto" !in known) known + "auto" else known
        val next = modes[(modes.indexOf(current) + 1).mod(modes.size)]
        kumoLastMode[u.serial] = next
        kumoCommand({ it.copy(mode = next) }, { KumoClient.setMode(it, next) }) { c, s -> c.setMode(s, next) }
    }

    private fun kumoNextFan() {
        val u = kumoUnit ?: return
        val speeds = kumoProfiles[u.serial]?.fanSpeeds ?: listOf("superQuiet", "quiet", "low", "powerful", "superPowerful")
        val current = kumoStatus[u.serial]?.fanSpeed.orEmpty()
        val next = speeds[(speeds.indexOf(current) + 1).mod(speeds.size)]
        kumoCommand({ it.copy(fanSpeed = next) }, { KumoClient.setFan(it, next) }) { c, s -> c.setFan(s, next) }
    }

    private fun kumoNudge(delta: Int) {
        val u = kumoUnit ?: return
        val st = kumoStatus[u.serial] ?: return
        if (!st.power) return
        val current = st.setPoint() ?: return
        val p = kumoProfiles[u.serial]
        val (lo, hi) = if (st.heating) (p?.minHeat ?: 10.0) to (p?.maxHeat ?: 31.0) else (p?.minCool ?: 16.0) to (p?.maxCool ?: 31.0)
        val next = (if (prefs.fahrenheit) KumoClient.fToC((KumoClient.cToF(current) + delta).toDouble()) else current + delta * 0.5)
            .coerceIn(lo, hi)
        if (next == current) return
        kumoCommand({ if (st.heating) it.copy(spHeat = next) else it.copy(spCool = next) },
            { KumoClient.setSetPoint(it, st.mode, next) }) { c, s -> c.setSetPoint(s, st.mode, next) }
    }

    private fun showKumoSettings() {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items += getString(R.string.kumo_sign_in) to {
            promptText(getString(R.string.kumo_email_prompt), prefs.kumoEmail, "name@example.com") { email ->
                if (email.isBlank()) return@promptText
                promptSecret(getString(R.string.kumo_password_prompt)) { pw -> if (pw.isNotEmpty()) setupKumo(email, pw) }
            }
        }
        if (kumoUnits.isNotEmpty()) {
            items += getString(R.string.kumo_find_again) to {
                Toast.makeText(this, R.string.kumo_searching_long, Toast.LENGTH_LONG).show()
                relocateKumo(kumoUnits.map { it.copy(address = "") }) { refreshKumo(force = true); kumoReport() }
            }
            items += getString(R.string.kumo_forget) to {
                kumoUnits = emptyList(); prefs.kumoUnits = emptyList(); kumoStatus = emptyMap(); kumoProfiles = emptyMap()
                prefs.kumoRefresh = ""; kumoCloud = null
                acCard.visibility = View.GONE
                refreshAc(force = true)
            }
        }
        val title = if (kumoUnits.isEmpty()) getString(R.string.kumo_title)
        else getString(R.string.kumo_title_units, kumoUnits.joinToString(", ") { it.label })
        dialog().setTitle(title).setOnCancelListener { showSettings() }
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> openFrom(::showKumoSettings) { items[which].second() } }
            .show()
    }

    /** Signs in once, fetches each unit's local key, finds the units on the network, forgets the password. */
    private fun setupKumo(email: String, password: String) {
        prefs.kumoEmail = email
        // A dialog rather than a toast: setup takes up to a minute and its outcome must not be missed.
        val progress = dialog().setTitle(R.string.kumo_title).setMessage(R.string.kumo_signing_in).setCancelable(false).show()
        scope.launch {
            try {
                android.util.Log.i("Kumo", "setup: signing in")
                val account = KumoClient.fetchUnits(email, password)
                val fetched = account.units
                val localCount = fetched.count { !it.viaCloud() }
                android.util.Log.i("Kumo", "setup: ${fetched.size} unit(s) on the account, $localCount with local keys")
                if (localCount < fetched.size && account.refreshToken.isBlank()) {
                    dialog().setTitle(R.string.kumo_title).setMessage(R.string.kumo_no_keys)
                        .setPositiveButton(android.R.string.ok, null).show()
                    return@launch
                }
                prefs.kumoRefresh = account.refreshToken
                kumoCloud = null
                progress.setMessage(getString(R.string.kumo_searching_long))
                val found = KumoClient.locate(fetched.filterNot { it.viaCloud() }).associateBy { it.serial }
                val located = fetched.map { found[it.serial] ?: it }
                android.util.Log.i("Kumo", "setup: located ${located.count { it.address.isNotBlank() }}/${located.size}")
                kumoUnits = located
                prefs.kumoUnits = located
                if (located.none { it.serial == prefs.kumoSelected }) prefs.kumoSelected = located.first().serial
                kumoStatus = emptyMap(); kumoProfiles = emptyMap()
                refreshKumo(force = true)
                kumoReport()
            } catch (e: KumoClient.AuthException) {
                android.util.Log.w("Kumo", "setup: sign-in rejected")
                dialog().setTitle(R.string.kumo_title).setMessage(getString(R.string.kumo_rejected, email))
                    .setPositiveButton(android.R.string.ok, null).show()
            } catch (e: Exception) {
                android.util.Log.w("Kumo", "setup failed", e)
                dialog().setTitle(R.string.kumo_title).setMessage(getString(R.string.kumo_setup_failed, e.message ?: e.javaClass.simpleName))
                    .setPositiveButton(android.R.string.ok, null).show()
            } finally {
                runCatching { progress.dismiss() }
            }
        }
    }

    private fun kumoReport(skipped: Int = 0) {
        val lines = kumoUnits.joinToString("\n") { u ->
            "• ${u.label}: " + when {
                u.viaCloud() -> getString(R.string.kumo_via_cloud)
                u.address.isNotBlank() -> getString(R.string.kumo_found_at, u.address.substringBefore(':'))
                else -> getString(R.string.kumo_not_found)
            }
        }
        val extra = if (skipped > 0) "\n\n" + getString(R.string.kumo_skipped, skipped) else ""
        dialog().setTitle(R.string.kumo_title).setMessage(lines + extra).setPositiveButton(android.R.string.ok, null).show()
    }

    /** Like promptText, but the field hides what is typed and starts empty. */
    private fun promptSecret(title: String, onDone: (String) -> Unit) {
        val input = EditText(this).apply {
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        dialog().setTitle(title).setView(wrapper)
            .setPositiveButton(android.R.string.ok) { _, _ -> onDone(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel, backOneLevel)
            .show()
        input.requestFocus()
    }

    // ---- Cielo air conditioner ------------------------------------------------------------

    private val acCard: View get() = findViewById(R.id.acCard)

    private fun setupAcCard() {
        val scaleOnFocus = View.OnFocusChangeListener { v, focused ->
            val scale = if (focused) 1.1f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
        }
        listOf(R.id.acPower, R.id.acMinus, R.id.acPlus, R.id.acMode, R.id.acFan).forEach {
            findViewById<View>(it).onFocusChangeListener = scaleOnFocus
        }
        findViewById<View>(R.id.acName).setOnClickListener {
            if (kumoActive) { kumoNextUnit(); return@setOnClickListener }
            val list = acDevices
            if (list.size < 2) return@setOnClickListener
            val current = acDevice
            val next = list[(list.indexOfFirst { it.mac == current?.mac } + 1).mod(list.size)]
            acDevice = next
            prefs.cieloDevice = next.mac
            renderAc()
        }
        findViewById<View>(R.id.acPower).setOnClickListener {
            if (kumoActive) { kumoPower(); return@setOnClickListener }
            val d = acDevice ?: return@setOnClickListener
            sendAc("power", mapOf("power" to if (d.power) "off" else "on"))
        }
        findViewById<View>(R.id.acMinus).setOnClickListener { if (kumoActive) kumoNudge(-1) else nudgeTemp(-1) }
        findViewById<View>(R.id.acPlus).setOnClickListener { if (kumoActive) kumoNudge(+1) else nudgeTemp(+1) }
        findViewById<View>(R.id.acMode).setOnClickListener {
            if (kumoActive) { kumoNextMode(); return@setOnClickListener }
            val d = acDevice ?: return@setOnClickListener
            // Cielo's API silently ignores "auto" on these units, so the button is a cool/heat toggle.
            val next = if (d.mode.equals("cool", ignoreCase = true)) "heat" else "cool"
            val changes = HashMap<String, Any>()
            changes["mode"] = next
            changes["power"] = "on"
            changes["preset"] = 0
            // Snap the set point and fan speed to values the new mode accepts.
            val temps = d.temperaturesFor(next)
            val sp = d.setPoint
            if (temps.isNotEmpty() && (sp == null || sp !in temps)) {
                changes["set_point"] = asNumber(temps.minByOrNull { Math.abs(it - (sp ?: temps.first())) }!!)
            }
            val fans = d.fanLevelsFor(next)
            if (fans.isNotEmpty() && d.fan.lowercase() !in fans) changes["fan_speed"] = fans.first()
            sendAc("mode", changes)
        }
        findViewById<View>(R.id.acFan).setOnClickListener {
            if (kumoActive) { kumoNextFan(); return@setOnClickListener }
            val d = acDevice ?: return@setOnClickListener
            val order = d.fanLevelsFor(d.mode).ifEmpty { CieloClient.FAN_ORDER }
            val next = order[(order.indexOf(d.fan.lowercase()) + 1).mod(order.size)]
            sendAc("fan_speed", mapOf("fan_speed" to next, "preset" to 0))
        }
    }

    private fun nudgeTemp(delta: Int) {
        val d = acDevice ?: return
        if (!d.power) return
        val current = d.setPoint ?: return
        val allowed = d.temperaturesFor(d.mode)
        val next = if (allowed.isNotEmpty()) {
            val i = allowed.indexOfFirst { it >= current }.let { if (it < 0) allowed.size - 1 else it }
            allowed[(i + delta).coerceIn(0, allowed.size - 1)]
        } else {
            val (lo, hi) = if (d.unit == "C") 16.0 to 30.0 else 60.0 to 86.0
            (current + delta).coerceIn(lo, hi)
        }
        if (next == current) return
        sendAc("set_point", mapOf("set_point" to asNumber(next), "preset" to 0))
    }

    private fun asNumber(v: Double): Any = if (v == Math.floor(v)) v.toInt() else v

    private fun refreshAc(force: Boolean) {
        if (kumoActive) { refreshKumo(force); return }
        val key = prefs.cieloApiKey
        if (key.isBlank()) {
            acCard.visibility = View.GONE
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastAcAt < AC_REFRESH_MS) return
        lastAcAt = now
        val client = cielo ?: CieloClient(key, prefs.cieloToken) { prefs.cieloToken = it }.also { cielo = it }
        scope.launch {
            try {
                val devices = client.devices()
                if (devices.isEmpty()) {
                    Toast.makeText(this@MainActivity, R.string.cielo_no_devices, Toast.LENGTH_LONG).show()
                    acCard.visibility = View.GONE
                    return@launch
                }
                acDevices = devices
                val wanted = acDevice?.mac?.takeIf { m -> devices.any { it.mac == m } } ?: prefs.cieloDevice
                acDevice = devices.firstOrNull { it.mac == wanted } ?: devices.first()
                renderAc()
            } catch (e: CieloClient.AuthException) {
                Toast.makeText(this@MainActivity, getString(R.string.cielo_auth_failed) + ": " + e.message, Toast.LENGTH_LONG).show()
                acCard.visibility = View.GONE
            } catch (e: Exception) {
                android.util.Log.w("Cielo", "refresh failed", e)
                if (acDevice == null) Toast.makeText(this@MainActivity, R.string.cielo_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun sendAc(actionType: String, changes: Map<String, Any>) {
        val client = cielo ?: return
        val device = acDevice ?: return
        if (acBusy) return
        acBusy = true
        scope.launch {
            try {
                val newState = client.send(device, actionType, changes)
                val merged = JSONObject(device.state.toString())
                if (newState != null) newState.keys().forEach { merged.put(it, newState.opt(it)) }
                else changes.forEach { (k, v) -> merged.put(k, v) }
                acDevice = device.copy(state = merged)
                renderAc()
                // The device list lags a few seconds behind a command; re-sync once it has caught up.
                handler.removeCallbacks(acResync)
                handler.postDelayed(acResync, AC_RESYNC_MS)
            } catch (e: Exception) {
                android.util.Log.w("Cielo", "action failed", e)
                Toast.makeText(this@MainActivity, R.string.cielo_error, Toast.LENGTH_SHORT).show()
            } finally {
                acBusy = false
            }
        }
    }

    private fun renderAc() {
        val d = acDevice ?: return
        acCard.visibility = View.VISIBLE
        findViewById<TextView>(R.id.acName).text = if (acDevices.size > 1) "${d.name}  ▸" else d.name
        val temp = findViewById<TextView>(R.id.acTemp)
        temp.text = when {
            !d.online -> getString(R.string.cielo_offline)
            !d.power -> getString(R.string.cielo_off)
            d.setPoint != null -> "${d.setPoint!!.toInt()}°"
            else -> "—"
        }
        findViewById<TextView>(R.id.acMode).text = d.mode.replaceFirstChar { it.uppercase() }.ifBlank { "Mode" }
        findViewById<TextView>(R.id.acFan).text = getString(R.string.cielo_fan, d.fan.replaceFirstChar { it.uppercase() }.ifBlank { "—" })
        val room = buildString {
            d.roomTemp?.let { append(getString(R.string.cielo_room, "${it.toInt()}°")) }
            d.humidity?.let { if (isNotEmpty()) append(" · "); append("${it.toInt()}%") }
        }
        findViewById<TextView>(R.id.acRoom).text = room
        findViewById<TextView>(R.id.acRoom).visibility = if (room.isBlank()) View.GONE else View.VISIBLE
        val controlsEnabled = d.power
        listOf(R.id.acMinus, R.id.acPlus).forEach { findViewById<View>(it).alpha = if (controlsEnabled) 1f else 0.4f }
    }

    private companion object {
        const val MIC_PERMISSION_REQUEST = 4712
        const val AC_REFRESH_MS = 2 * 60_000L
        const val AC_TICK_MS = 30_000L
        const val AC_RESYNC_MS = 8_000L
        const val KUMO_REFRESH_MS = 30_000L
        const val KUMO_RESYNC_MS = 2_500L
        const val MAX_EVENT_CARDS = 40
        const val MAX_NEWS_CARDS = 30
        const val NEWS_REFRESH_MS = 30 * 60_000L
        const val WIDGET_TICK_MS = 60_000L
        const val WEATHER_REFRESH_MS = 30 * 60_000L
        const val AGENDA_REFRESH_MS = 15 * 60_000L
        const val FAILED_RETRY_MS = 2 * 60_000L
        const val TONIGHT_RETRY_MS = 30 * 60_000L
        const val HA_REFRESH_MS = 60_000L
        const val HA_TICK_MS = 30_000L
        const val HA_RESYNC_MS = 1_500L
        const val SLIDE_INTERVAL_MS = 10 * 60_000L
        const val WALLPAPER_LIST_MAX_AGE_MS = 6 * 60 * 60_000L
        const val WALLPAPER_RETRY_MS = 3 * 60_000L
        const val CROSSFADE_MS = 1500
        const val SETUP_PORT = 8765
        const val HOME_CHECK_MS = 10_000L
        const val HOME_OFF_POLL_MS = 100L
        const val FOLDER_COLUMNS = 3
        const val GUIDE_WELCOME = 1
        const val GUIDE_CITY = 2
        const val GUIDE_UNIT = 3
        const val GUIDE_BACKGROUND = 4
        const val GUIDE_APPS = 5
        const val GUIDE_HOME = 6
        const val GUIDE_DONE = 7
        const val THEME_PHOTO = "photo"
        /** Room kept above the highlighted item (enough for a row's heading) and below it, when the page scrolls to it. */
        const val SETTLE_ABOVE_DP = 46
        const val SETTLE_BELOW_DP = 16
        const val SETTLE_SIDE_DP = 44
        /** Set across a restart of the screen that Settings asked for; see [restart]. */
        private var resumeSettingsAt: Int? = null
        const val CARDS_STANDARD = "standard"
        const val CARDS_GLASS = "glass"
        const val CARDS_CLEAR = "clear"
        const val TILE_GLASS = 185
        const val TILE_CLEAR = 125
        const val THEME_DARK = "dark"
    }
}
