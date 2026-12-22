package com.azura.tvlauncher

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Screensaver: full-screen nature photos from around the world with a slow zoom and caption. */
class SlideshowDream : DreamService() {

    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var front: ImageView
    private lateinit var back: ImageView
    private lateinit var title: TextView
    private lateinit var place: TextView
    private lateinit var clock: TextView

    private var showingFront = true

    /** When each picture's zoom began (uptime millis). */
    private val zoomStart = HashMap<ImageView, Long>()

    private val tick = object : Runnable {
        override fun run() {
            val pattern = if (android.text.format.DateFormat.is24HourFormat(this@SlideshowDream)) "HH:mm" else "h:mm a"
            val text = LocalTime.now().format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
            if (clock.text.toString() != text) clock.text = text
            handler.postDelayed(this, 1000)
        }
    }

    /**
     * The zoom moves the picture's edge by under 4 pixels a second, so ten steps a second look the
     * same as sixty. An ordinary animator redraws the whole screen at 60 fps for as long as the
     * screensaver runs, which kept a quarter of a CPU core busy on a Google TV Streamer.
     */
    private val zoomStep = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            for ((view, start) in zoomStart) {
                if (view.visibility != View.VISIBLE) continue
                val t = ((now - start).toFloat() / (SLIDE_MS + FADE_MS)).coerceIn(0f, 1f)
                val scale = 1f + (ZOOM - 1f) * t
                view.scaleX = scale
                view.scaleY = scale
            }
            handler.postDelayed(this, ZOOM_STEP_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        setContentView(R.layout.dream)
        front = findViewById(R.id.imageFront)
        back = findViewById(R.id.imageBack)
        title = findViewById(R.id.captionTitle)
        place = findViewById(R.id.captionPlace)
        clock = findViewById(R.id.dreamClock)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        handler.post(tick)
        handler.post(zoomStep)
        scope.launch { runSlideshow() }
    }

    override fun onDreamingStopped() {
        scope.cancel()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(zoomStep)
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        scope.cancel()
        super.onDetachedFromWindow()
    }

    /** Shows one photo after another until cancelled; waits between tries when nothing loads. */
    private suspend fun runSlideshow() {
        val photos = loadPhotoList()
        withContext(Dispatchers.IO) { WallpaperService.prune(this@SlideshowDream, photos.map { it.url }, CACHE) }
        val dm = resources.displayMetrics
        var index = 0
        var failures = 0
        while (true) {
            val photo = photos[index]
            index = (index + 1) % photos.size
            val bitmap = WallpaperService.load(this, photo, dm.widthPixels, dm.heightPixels, CACHE)
            if (bitmap == null) {
                // Skip a bad photo quickly, but slow right down when every one fails (offline).
                failures++
                delay(if (failures < MAX_QUICK_FAILURES) QUICK_RETRY_MS else RETRY_MS)
                continue
            }
            failures = 0
            show(photo, bitmap)
            delay(SLIDE_MS)
        }
    }

    private suspend fun loadPhotoList(): List<WorldPhotos.Photo> {
        // Same source as the home background; a plain-dark home still gets Commons photos.
        val prefs = Prefs(this)
        val source = prefs.wallpaper.ifBlank { WallpaperService.COMMONS }
        while (true) {
            val photos = WorldPhotos.forSource(this, source, prefs.unsplashKey, MAX_PHOTOS)
            if (photos.isNotEmpty()) return photos
            place.text = getString(R.string.screensaver_offline)
            place.visibility = View.VISIBLE
            delay(RETRY_MS)
        }
    }

    private fun show(photo: WorldPhotos.Photo, bitmap: Bitmap) {
        val incoming = if (showingFront) back else front
        val outgoing = if (showingFront) front else back
        incoming.setImageBitmap(bitmap)
        incoming.scaleX = 1f
        incoming.scaleY = 1f
        incoming.alpha = 0f
        incoming.visibility = View.VISIBLE
        zoomStart[incoming] = SystemClock.uptimeMillis()
        incoming.animate().alpha(1f).setDuration(FADE_MS).start()
        outgoing.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
            outgoing.visibility = View.INVISIBLE
            outgoing.setImageDrawable(null)
        }.start()
        showingFront = !showingFront

        title.text = photo.title
        title.visibility = if (photo.title.isBlank()) View.GONE else View.VISIBLE
        val line = listOf(photo.place, photo.credit).filter { it.isNotBlank() }.joinToString(" · ")
        place.text = line
        place.visibility = if (line.isBlank()) View.GONE else View.VISIBLE
    }

    private companion object {
        const val CACHE = "screensaver"
        const val MAX_PHOTOS = 60
        const val SLIDE_MS = 20_000L
        const val FADE_MS = 1_500L
        const val ZOOM = 1.08f
        const val ZOOM_STEP_MS = 100L
        const val MAX_QUICK_FAILURES = 5
        const val QUICK_RETRY_MS = 1_000L
        const val RETRY_MS = 60_000L
    }
}
