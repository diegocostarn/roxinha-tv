package com.pulso.tv.ui.pulso

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.pulso.tv.model.ui.Video
import com.pulso.tv.ui.player.ExoPlayerService
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * Phone: the small player in the lower right corner of the app's own screens. Android does not let an app
 * choose where its picture-in-picture window goes, so inside the app the video is drawn by us: the player
 * screen closes, [ExoPlayerService] keeps playing and whichever screen is in front shows it.
 */
@SuppressLint("StaticFieldLeak") // the views are dropped in onPause and the context is the application's
object PulsoMini {
    const val EXTRA_RESUME = "pulso_resume"
    const val MARGIN_DP = 8
    const val BAR_GAP_DP = 64 // above the bottom navigation bar of the Home

    /** The extras that opened the player, to open it again. Null while there is no mini player. */
    var extras: Bundle? = null
        private set
    val active: Boolean get() = extras != null

    private var app: Context? = null
    private var service: ExoPlayerService? = null
    private var connection: ServiceConnection? = null
    private var host = WeakReference<PulsoActivity>(null)
    private var box: FrameLayout? = null
    private var surface: SurfaceView? = null
    private var startedScreens = 0
    private var resumeInForeground = false

    private val listener = object : ExoPlayerService.Listener {
        override fun started() {}
        override fun loaded() {}
        override fun changePlayerMode() {}
        override fun toast(resId: Int, duration: Int) {}
        override fun toast(text: CharSequence, duration: Int) {}
        override fun updateVideoInfo() {}

        // an ad being swapped away (or coming back) changes which player has the picture
        override fun setPlayerSurface(secondaryPlayer: Boolean) { box?.post { attachSurface() } }
    }

    /** Called by the player screen as it closes; the playback goes on. */
    fun start(context: Context, playerExtras: Bundle) {
        val application = context.applicationContext
        app = application
        extras = Bundle(playerExtras).apply { remove(EXTRA_RESUME) }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val svc = (binder as ExoPlayerService.ServiceBinder).getService()
                service = svc
                svc.serviceListener = listener
                svc.setStopServiceTimer(false)
                attachSurface()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        connection = conn
        application.bindService(Intent(application, ExoPlayerService::class.java), conn, Context.BIND_AUTO_CREATE)
    }

    fun onScreenStarted() {
        startedScreens++
        if (resumeInForeground) {
            resumeInForeground = false
            service?.let { it.player?.play(); it.secondaryPlayer?.play() }
        }
    }

    /** No screen of the app left: like the full player, don't keep playing in the background. */
    fun onScreenStopped() {
        startedScreens = (startedScreens - 1).coerceAtLeast(0)
        if (startedScreens == 0 && active) {
            resumeInForeground = (service?.secondaryPlayer ?: service?.player)?.playWhenReady == true
            service?.pause()
        }
    }

    /** Draws the mini player on [activity]. [bottomGapDp] keeps it above that screen's bottom bar. */
    fun show(activity: PulsoActivity, bottomGapDp: Int) {
        if (!active) return
        removeViews()
        host = WeakReference(activity)
        val dp = activity.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val width = width(activity)

        val video = SurfaceView(activity)
        video.setZOrderMediaOverlay(true)
        // like the official app: expand, pause and close drawn over the video
        fun button(symbol: String, label: String, onClick: (TextView) -> Unit) = TextView(activity).apply {
            text = symbol
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }
            contentDescription = tr(label)
            setOnClickListener { onClick(this) }
        }
        val open = button("⤢", "Tela cheia") { expand() }
        val playing = (service?.secondaryPlayer ?: service?.player)?.playWhenReady != false
        val pause = button(if (playing) "❚❚" else "▶", "Pausar") { view ->
            val svc = service ?: return@button
            svc.togglePause()
            view.text = if ((svc.secondaryPlayer ?: svc.player)?.playWhenReady == true) "❚❚" else "▶"
        }
        val close = button("✕", "Fechar") { close() }
        val frame = SwipeFrame(activity) { PulsoMini.close() }.apply {
            elevation = px(8).toFloat()
            setBackgroundColor(Color.TRANSPARENT)
            addView(video, FrameLayout.LayoutParams(width, width * 9 / 16))
            addView(open, FrameLayout.LayoutParams(px(30), px(30), Gravity.TOP or Gravity.START).apply { setMargins(px(4), px(4), 0, 0) })
            addView(pause, FrameLayout.LayoutParams(px(34), px(34), Gravity.CENTER))
            addView(close, FrameLayout.LayoutParams(px(30), px(30), Gravity.TOP or Gravity.END).apply { setMargins(0, px(4), px(4), 0) })
            setOnClickListener { expand() }
        }
        val params = FrameLayout.LayoutParams(width, width * 9 / 16, Gravity.BOTTOM or Gravity.END)
        params.setMargins(0, 0, px(MARGIN_DP), px(bottomGapDp))
        activity.findViewById<ViewGroup>(android.R.id.content).addView(frame, params)
        box = frame
        surface = video
        attachSurface()
    }

    /** The mini player's frame: dragging it to either side throws it away, buttons and video included. */
    private class SwipeFrame(context: Context, private val onDismiss: () -> Unit) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false

        private fun sideways(event: MotionEvent): Boolean {
            val dx = abs(event.rawX - downX)
            return dx > slop && dx > abs(event.rawY - downY)
        }

        // takes the gesture away from a button under the finger once it is clearly a swipe
        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = event.rawX
                downY = event.rawY
                dragging = false
            } else if (event.actionMasked == MotionEvent.ACTION_MOVE && sideways(event)) dragging = true
            return dragging
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && sideways(event)) dragging = true
                    if (dragging) translationX = event.rawX - downX
                }
                MotionEvent.ACTION_UP -> {
                    val moved = event.rawX - downX
                    if (!dragging) performClick()
                    else if (abs(moved) > width * 0.35f) {
                        val away = if (moved > 0) width * 1.5f else -(rootView.width.toFloat())
                        animate().translationX(away).setDuration(160).withEndAction { onDismiss() }
                    } else animate().translationX(0f).setDuration(160)
                }
                MotionEvent.ACTION_CANCEL -> animate().translationX(0f).setDuration(160)
            }
            return true
        }
    }

    /** Width of the mini player in pixels: a bit under half of the narrow side of the screen. */
    fun width(context: Context): Int {
        val screen = context.resources.configuration
        return (minOf(screen.screenWidthDp, screen.screenHeightDp) * 0.45f * context.resources.displayMetrics.density).toInt()
    }

    fun hide(activity: PulsoActivity) {
        if (host.get() === activity) removeViews()
    }

    private fun attachSurface() {
        val svc = service ?: return
        val view = surface ?: return
        (svc.secondaryPlayer ?: svc.player)?.setVideoSurfaceView(view)
    }

    private fun removeViews() {
        val view = surface
        if (view != null) service?.let { (it.secondaryPlayer ?: it.player)?.clearVideoSurfaceView(view) }
        (box?.parent as? ViewGroup)?.removeView(box)
        box = null
        surface = null
        host.clear()
    }

    private fun expand() {
        val activity: Activity = host.get() ?: return
        val saved = extras ?: return
        activity.startActivity(
            Intent(activity, PulsoPlayerActivity::class.java).putExtras(saved).putExtra(EXTRA_RESUME, true)
        )
    }

    /** The player screen is taking the playback back: let go of it without stopping. */
    fun release() {
        removeViews()
        service?.serviceListener = null
        connection?.let { c -> runCatching { app?.unbindService(c) } }
        connection = null
        service = null
        extras = null
        resumeInForeground = false
    }

    /** Stops the playback for good. */
    @Suppress("DEPRECATION")
    fun close() {
        if (!active) return
        val context = app
        val svc = service
        // keep the resume point of a recorded video
        val vod: Video? = extras?.getParcelable(PulsoPlayerActivity.EXTRA_VIDEO)
        val player = svc?.player
        if (context != null && vod != null && player != null && player.duration > 0) {
            PulsoHistory.saveProgress(context, vod, player.currentPosition, player.duration)
        }
        svc?.pause()
        svc?.stop()
        release()
        svc?.stopSelf()
        context?.stopService(Intent(context, ExoPlayerService::class.java))
    }
}
