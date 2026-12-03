package com.dashu.carpowermgr

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.VideoView

class SleepMediaActivity : Activity() {

    companion object {
        const val EXTRA_PREVIEW = "extra_preview"
        const val EXTRA_REASON = "extra_reason"
    }

    private var isPreview = false
    private var sleepReason = "sleep media"
    private var completedOrCancelled = false
    private var sleepTriggeredEarly = false

    private var videoView: VideoView? = null
    private var mediaPlayer: MediaPlayer? = null
    private var animView: CarSleepAnimView? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var timerRunnable: Runnable? = null

    private val cancelReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            cancelAndClose()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        isPreview = intent.getBooleanExtra(EXTRA_PREVIEW, false)
        sleepReason = intent.getStringExtra(EXTRA_REASON) ?: "sleep media"

        registerReceiver(cancelReceiver, IntentFilter(PowerController.ACTION_CANCEL_SLEEP_MEDIA))

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                cancelAndClose()
            }
        }
        setContentView(root)

        val mode = PowerPrefs.getSleepMediaMode(this)
        val uriStr = PowerPrefs.getSleepMediaUri(this)

        when (mode) {
            PowerPrefs.SLEEP_MEDIA_VIDEO -> startVideoMode(root, uriStr)
            PowerPrefs.SLEEP_MEDIA_AUDIO -> startAudioMode(root, uriStr)
            PowerPrefs.SLEEP_MEDIA_ANIMATION -> startAnimationMode(root)
            else -> finishAndSleep()
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(cancelReceiver)
        } catch (_: Throwable) {}
        releaseMedia()
        super.onDestroy()
    }

    override fun onBackPressed() {
        cancelAndClose()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    private fun startAnimationMode(root: FrameLayout) {
        val durationSec = PowerPrefs.getSleepAnimDurationSec(this).coerceIn(1, 60)
        val durationMs = durationSec * 1000L
        val view = CarSleepAnimView(this, "SLEEPING IN ${durationSec}s...", showProgress = true)
        animView = view
        root.addView(view)
        addHintOverlay(root, if (isPreview) "Preview • Tap to close" else "Tap screen to cancel sleep")

        val startMs = SystemClock.elapsedRealtime()
        val earlyTriggerMs = (durationMs - 2000L).coerceAtLeast(1000L)
        val runnable = object : Runnable {
            override fun run() {
                if (completedOrCancelled) return
                val elapsed = SystemClock.elapsedRealtime() - startMs
                val p = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val remSec = (((durationMs - elapsed) + 999L) / 1000L).coerceAtLeast(0L)
                view.label = if (remSec > 0) "SLEEPING IN ${remSec}s..." else "ENTERING DEEP SLEEP..."
                view.progress = p
                view.invalidate()
                if (!isPreview && !sleepTriggeredEarly && elapsed >= earlyTriggerMs) {
                    sleepTriggeredEarly = true
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    PowerController.performDeepSleepNow(applicationContext, sleepReason)
                }
                if (p >= 1f) {
                    finishAndSleep()
                } else {
                    uiHandler.postDelayed(this, 33L)
                }
            }
        }
        timerRunnable = runnable
        uiHandler.post(runnable)
    }

    private fun startVideoMode(root: FrameLayout, uriStr: String?) {
        if (uriStr.isNullOrEmpty()) {
            startAnimationMode(root)
            return
        }
        try {
            val vv = VideoView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
                setVideoURI(Uri.parse(uriStr))
                setOnPreparedListener { mp ->
                    mp.isLooping = false
                    start()
                }
                setOnCompletionListener {
                    finishAndSleep()
                }
                setOnErrorListener { _, _, _ ->
                    finishAndSleep()
                    true
                }
            }
            videoView = vv
            root.addView(vv)
            addHintOverlay(root, if (isPreview) "Preview • Tap to close" else "Tap screen to cancel sleep")
        } catch (_: Throwable) {
            finishAndSleep()
        }
    }

    private fun startAudioMode(root: FrameLayout, uriStr: String?) {
        if (uriStr.isNullOrEmpty()) {
            startAnimationMode(root)
            return
        }
        val view = CarSleepAnimView(this, "PLAYING SLEEP AUDIO...", showProgress = false)
        animView = view
        root.addView(view)
        addHintOverlay(root, if (isPreview) "Preview • Tap to close" else "Tap screen to cancel sleep")

        val startMs = SystemClock.elapsedRealtime()
        val runnable = object : Runnable {
            override fun run() {
                if (completedOrCancelled) return
                val elapsed = SystemClock.elapsedRealtime() - startMs
                view.progress = ((elapsed % 2500L).toFloat() / 2500f)
                view.invalidate()
                uiHandler.postDelayed(this, 33L)
            }
        }
        timerRunnable = runnable
        uiHandler.post(runnable)

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(this@SleepMediaActivity, Uri.parse(uriStr))
                setOnPreparedListener { start() }
                setOnCompletionListener { finishAndSleep() }
                setOnErrorListener { _, _, _ ->
                    finishAndSleep()
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        } catch (_: Throwable) {
            finishAndSleep()
        }
    }

    private fun addHintOverlay(root: FrameLayout, text: String) {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 12f
            setTextColor(Color.parseColor("#88CFE2F3"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 28)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }
        root.addView(tv)
    }

    private fun releaseMedia() {
        timerRunnable?.let { uiHandler.removeCallbacks(it) }
        timerRunnable = null
        try { videoView?.stopPlayback() } catch (_: Throwable) {}
        videoView = null
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Throwable) {}
        mediaPlayer = null
    }

    private fun cancelAndClose() {
        if (completedOrCancelled) return
        completedOrCancelled = true
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        releaseMedia()
        finish()
    }

    private fun finishAndSleep() {
        if (completedOrCancelled) return
        completedOrCancelled = true
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        releaseMedia()
        if (!isPreview && !sleepTriggeredEarly) {
            PowerController.performDeepSleepNow(applicationContext, sleepReason)
        }
        finish()
    }

    private class CarSleepAnimView(
        context: Context,
        var label: String,
        private val showProgress: Boolean
    ) : View(context) {

        var progress: Float = 0f

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val carPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        private val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 34f
        }
        private val barBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D334A")
        }
        private val barFgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f

            // Background fade toward deep black
            val dim = if (showProgress) (1f - progress * 0.65f) else 0.85f
            canvas.drawColor(Color.rgb((11 * dim).toInt(), (22 * dim).toInt(), (34 * dim).toInt()))

            // Pulsing halo ring
            val pulse = 0.5f + 0.5f * kotlin.math.sin(progress * Math.PI * 2.0).toFloat()
            val radius = (minOf(w, h) * 0.24f) + pulse * 18f
            glowPaint.color = Color.argb((120 * dim).toInt().coerceIn(20, 255), 0, 229, 255)
            canvas.drawCircle(cx, cy - 30f, radius, glowPaint)

            // Stylized car silhouette
            val carW = minOf(w, h) * 0.34f
            val carH = carW * 0.38f
            val left = cx - carW / 2f
            val top = cy - 10f
            carPaint.color = Color.rgb((40 * dim + 20).toInt(), (180 * dim + 30).toInt(), (220 * dim + 35).toInt())

            val body = Path().apply {
                moveTo(left + carW * 0.12f, top)
                lineTo(left + carW * 0.28f, top - carH * 0.55f)
                lineTo(left + carW * 0.72f, top - carH * 0.55f)
                lineTo(left + carW * 0.88f, top)
                lineTo(left + carW, top + carH * 0.2f)
                lineTo(left + carW, top + carH * 0.65f)
                lineTo(left, top + carH * 0.65f)
                lineTo(left, top + carH * 0.2f)
                close()
            }
            canvas.drawPath(body, carPaint)

            // Wheels
            bgPaint.color = Color.parseColor("#0B1622")
            val wheelR = carW * 0.10f
            canvas.drawCircle(left + carW * 0.24f, top + carH * 0.68f, wheelR, bgPaint)
            canvas.drawCircle(left + carW * 0.76f, top + carH * 0.68f, wheelR, bgPaint)

            // Crescent moon in top-right of halo
            val mx = cx + radius * 0.65f
            val my = (cy - 30f) - radius * 0.65f
            moonPaint.color = Color.parseColor("#FFD54F")
            canvas.drawCircle(mx, my, 22f, moonPaint)
            bgPaint.color = Color.rgb((11 * dim).toInt(), (22 * dim).toInt(), (34 * dim).toInt())
            canvas.drawCircle(mx + 9f, my - 6f, 19f, bgPaint)

            // Label
            textPaint.color = Color.argb((220 * dim).toInt().coerceIn(80, 255), 207, 226, 243)
            canvas.drawText(label, cx, cy + radius + 45f, textPaint)

            if (showProgress) {
                val barW = w * 0.5f
                val barLeft = cx - barW / 2f
                val barTop = cy + radius + 78f
                canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + barW, barTop + 12f), 6f, 6f, barBgPaint)
                canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + barW * progress, barTop + 12f), 6f, 6f, barFgPaint)
            }
        }
    }
}
