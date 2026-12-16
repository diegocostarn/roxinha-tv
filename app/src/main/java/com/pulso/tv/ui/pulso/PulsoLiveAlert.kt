package com.pulso.tv.ui.pulso

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.paging.PagingSource
import com.pulso.tv.PulsoApp
import com.pulso.tv.R
import com.pulso.tv.model.ui.Stream
import com.pulso.tv.repository.datasource.FollowedStreamsDataSource
import com.pulso.tv.util.C
import com.pulso.tv.util.TwitchApiHelper
import com.pulso.tv.util.prefs
import com.pulso.tv.util.tokenPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/**
 * A small card at the top of the app's own screens when a channel the account follows goes live.
 * It is drawn inside the app (no system notification) and the list is checked once a minute, only
 * while one of the app's screens is on the screen. The first check after opening only learns who is
 * live already, so opening the app does not announce channels that were live before.
 */
@SuppressLint("StaticFieldLeak") // the card is dropped in onPause and the context is the application's
object PulsoLiveAlert {
    private const val POLL_MS = 60_000L
    private const val SHOW_MS = 6_000L
    private const val STALE_MS = 30 * 60 * 1000L // away longer than this: forget who was live

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var hideJob: Job? = null
    private var startedScreens = 0
    private var stoppedAt = 0L
    private var known: Set<String>? = null // keys of the channels that were live at the last check
    private val waiting = ArrayDeque<Stream>()
    private var host = WeakReference<PulsoActivity>(null)
    private var card: View? = null

    fun enabled(context: Context): Boolean =
        context.prefs().getBoolean(PulsoSettingsActivity.PREF_LIVE_ALERT, true)

    fun soundEnabled(context: Context): Boolean =
        context.prefs().getBoolean(PulsoSettingsActivity.PREF_LIVE_SOUND, true)

    /** The three sounds that come with the app, in the order the Settings row cycles through them. */
    val SOUNDS = listOf("Gota" to R.raw.pulso_live_1, "Sino" to R.raw.pulso_live_2, "Triplo" to R.raw.pulso_live_3)

    fun soundKind(context: Context): Int =
        context.prefs().getInt(PulsoSettingsActivity.PREF_LIVE_SOUND_KIND, 0).coerceIn(0, SOUNDS.lastIndex)

    /**
     * Plays one of the app's own sounds. It goes through the media volume, like the video, so it also
     * sounds on a TV, where the system has no notification sounds.
     */
    fun play(context: Context, kind: Int) {
        runCatching {
            val afd = context.applicationContext.resources.openRawResourceFd(SOUNDS[kind.coerceIn(0, SOUNDS.lastIndex)].second)
            val player = android.media.MediaPlayer()
            player.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            player.setVolume(0.8f, 0.8f)
            player.setOnCompletionListener { it.release() }
            player.setOnErrorListener { mp, _, _ -> mp.release(); true }
            player.setOnPreparedListener { it.start() }
            player.prepareAsync()
        }
    }

    private fun beep(context: Context) {
        if (soundEnabled(context)) play(context, soundKind(context))
    }

    fun onScreenStarted(context: Context) {
        startedScreens++
        if (startedScreens != 1) return
        if (stoppedAt != 0L && System.currentTimeMillis() - stoppedAt > STALE_MS) known = null
        job?.cancel()
        job = scope.launch {
            while (true) {
                if (enabled(context) && loggedIn(context)) check(context.applicationContext)
                delay(POLL_MS)
            }
        }
    }

    fun onScreenStopped() {
        startedScreens = (startedScreens - 1).coerceAtLeast(0)
        if (startedScreens == 0) {
            stoppedAt = System.currentTimeMillis()
            job?.cancel()
            job = null
        }
    }

    /** The screen in front, the player included: the card is mostly for whoever is watching another channel. */
    fun attach(activity: PulsoActivity) {
        host = WeakReference(activity)
        showNext()
    }

    /** Whether a touch lands on the card, so the player does not take it for a drag of the video. */
    fun isOver(event: MotionEvent): Boolean {
        val view = card ?: return false
        val r = android.graphics.Rect()
        return view.getGlobalVisibleRect(r) && r.contains(event.rawX.toInt(), event.rawY.toInt())
    }

    fun detach(activity: PulsoActivity) {
        if (host.get() === activity) {
            removeCard()
            host.clear()
        }
    }

    private fun loggedIn(context: Context) =
        !context.tokenPrefs().getString(C.USERNAME, null).isNullOrBlank()

    private fun key(s: Stream) = s.channelId ?: s.channelLogin ?: ""

    private suspend fun check(context: Context) {
        val live = withContext(Dispatchers.IO) {
            try {
                val module = (context as PulsoApp).pulsoModule
                val source = FollowedStreamsDataSource(
                    userId = context.tokenPrefs().getString(C.USER_ID, null),
                    localChannelFollowsRepository = module.localChannelFollowsRepository,
                    gqlHeaders = TwitchApiHelper.getGQLHeaders(context, true),
                    graphQLRepository = module.graphQLRepository,
                    helixHeaders = TwitchApiHelper.getHelixHeaders(context),
                    helixRepository = module.helixRepository,
                    enableIntegrity = context.prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                    networkLibrary = context.prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                )
                (source.load(PagingSource.LoadParams.Refresh(null, 100, false)) as? PagingSource.LoadResult.Page)?.data
            } catch (e: Exception) {
                null
            }
        } ?: return // a failed check changes nothing
        val now = live.map { key(it) }.filter { it.isNotEmpty() }.toSet()
        val before = known
        known = now
        if (before == null) return // first check: only learn who is live
        val fresh = live.filter { key(it).isNotEmpty() && key(it) !in before && !it.channelLogin.isNullOrBlank() }
        if (fresh.isEmpty()) return
        waiting.addAll(fresh)
        showNext()
    }

    private fun showNext() {
        val activity = host.get() ?: return
        if (card != null) return
        val stream = waiting.removeFirstOrNull() ?: return
        val dp = activity.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        // when several channels went live together, one card says so
        val more = waiting.size
        waiting.clear()

        val name = TextView(activity).apply {
            val who = stream.channelName ?: stream.channelLogin.orEmpty()
            text = who
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val line1 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(activity).apply {
                text = "●"
                setTextColor(0xFFFF4D5E.toInt())
                textSize = 10f
                setPadding(0, 0, px(6), 0)
            })
            addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(activity).apply {
                text = if (more > 0) tr("e mais") + " $more " + tr("ao vivo") else tr("está ao vivo")
                setTextColor(0xFFCBB8FF.toInt())
                textSize = 13f
                maxLines = 1
                setPadding(px(6), 0, 0, 0)
            })
        }
        val detail = listOfNotNull(stream.gameName, stream.title).filter { it.isNotBlank() }.joinToString(" · ")
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(9), px(14), px(9))
            addView(line1)
            if (detail.isNotEmpty()) addView(TextView(activity).apply {
                text = detail
                setTextColor(0xFFA99CC0.toInt())
                textSize = 12f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        val frame = SwipeUpCard(activity, { remove(animated = true) }) { open(activity, stream) }.apply {
            elevation = px(10).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = px(14).toFloat()
                setColor(0xF2140D22.toInt())
                setStroke(px(1), 0x66B794FF)
            }
            addView(body)
        }
        val width = minOf(activity.resources.displayMetrics.widthPixels - px(24), px(380))
        val top = if (PulsoForm.touch) px(8) else px(20)
        val params = FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        params.topMargin = top
        activity.findViewById<ViewGroup>(android.R.id.content).addView(frame, params)
        card = frame
        beep(activity)
        frame.alpha = 0f
        frame.translationY = -px(60).toFloat()
        frame.animate().alpha(1f).translationY(0f).setDuration(220).start()
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(SHOW_MS)
            remove(animated = true)
        }
    }

    private fun open(activity: PulsoActivity, stream: Stream) {
        removeCard()
        runCatching {
            activity.startActivity(Intent(activity, PulsoPlayerActivity::class.java).putExtra(PulsoPlayerActivity.EXTRA_STREAM, stream))
        }
    }

    private fun remove(animated: Boolean) {
        hideJob?.cancel()
        val view = card ?: return
        card = null
        if (!animated) {
            (view.parent as? ViewGroup)?.removeView(view)
            return
        }
        view.animate().alpha(0f).translationY(-view.height.toFloat()).setDuration(180).withEndAction {
            (view.parent as? ViewGroup)?.removeView(view)
            showNext() // the next one waiting, if any
        }.start()
    }

    private fun removeCard() = remove(animated = false)

    /** The card: a tap opens the channel, dragging it up throws it away. */
    private class SwipeUpCard(
        context: Context,
        private val onDismiss: () -> Unit,
        private val onOpen: () -> Unit,
    ) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downY = 0f

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = event.rawY
                MotionEvent.ACTION_MOVE -> translationY = (event.rawY - downY).coerceAtMost(0f)
                MotionEvent.ACTION_UP -> {
                    val dy = event.rawY - downY
                    when {
                        dy < -height / 3f -> onDismiss()
                        kotlin.math.abs(dy) < slop -> onOpen()
                        else -> animate().translationY(0f).setDuration(120).start()
                    }
                }
                MotionEvent.ACTION_CANCEL -> animate().translationY(0f).setDuration(120).start()
            }
            return true
        }
    }
}
