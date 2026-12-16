package com.pulso.tv.ui.pulso

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import com.pulso.tv.PulsoApp
import com.pulso.tv.model.PlaybackState
import com.pulso.tv.model.VideoPosition
import com.pulso.tv.model.VideoQuality
import com.pulso.tv.model.ui.Clip
import com.pulso.tv.model.ui.Stream
import com.pulso.tv.model.ui.Video
import com.pulso.tv.ui.chat.ChatViewModel
import com.pulso.tv.ui.chat.ChatViewModel.Companion.ChatViewModelFactory
import com.pulso.tv.ui.player.BasePlaybackService
import com.pulso.tv.ui.player.ExoPlayerService
import com.pulso.tv.ui.player.PlayerViewModel
import com.pulso.tv.ui.player.PlayerViewModel.Companion.PlayerViewModelFactory
import com.pulso.tv.util.C
import com.pulso.tv.util.TwitchApiHelper
import com.pulso.tv.util.prefs
import com.pulso.tv.util.tokenPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pulso's own player screen. The decoding engine is Pulso's ExoPlayerService
 * (stream token, usher playlist, qualities, low latency): this activity only
 * binds to it and draws the TV interface on top.
 */
class PulsoPlayerActivity : PulsoActivity() {

    private val viewModel: PlayerViewModel by viewModels { PlayerViewModelFactory }
    private val chatViewModel: ChatViewModel by viewModels { ChatViewModelFactory }

    private var service by mutableStateOf<ExoPlayerService?>(null)
    private var connection: ServiceConnection? = null
    private var playerListener: Player.Listener? = null

    // bumped whenever something the UI reads from the service changes
    private var tick by mutableIntStateOf(0)
    private var playing by mutableStateOf(false)
    private var buffering by mutableStateOf(true)
    private var chatStarted = false       // the chat was started once (emotes and recent messages are loaded)
    private var chatConnected = false     // the chat sockets are open right now
    private var inForeground = false
    private var everReady = false          // the player reached READY at least once (guards the resume point)
    private var resumeOnStart = false      // was playing when the activity stopped (Home button, standby)
    private var loadAttempt by mutableIntStateOf(0)  // bumped on retry to restart the loading timeout

    // bumped by any key, tap or mouse move so the chrome comes back and its timer restarts
    private var interaction by mutableIntStateOf(0)

    // null | "options" | "quality" | "aspect" | "timer" | "login"
    private var menu by mutableStateOf<String?>(null)
    private var aspect by mutableIntStateOf(0)         // 0 automatic 16:9 · 1 4:3 · 2 fill
    private var chatSize by mutableIntStateOf(1)       // width of the chat block: 3 minimum · 0 small · 1 medium · 2 large
    private var chatMode by mutableIntStateOf(0)       // 0 beside the video · 1 over it, left · 2 over it, right
    private var chatTime by mutableIntStateOf(5)       // seconds the chat over the video stays; 0 = always
    private var sleepMinutes by mutableIntStateOf(0)   // 0 = off
    private var sleepStart by mutableLongStateOf(0L)   // restarts the timer even when the same value is picked again
    private var isVod = false
    private var isClip = false
    private var muted by mutableStateOf(false)
    private var vod: Video? = null
    private var position by mutableLongStateOf(0L)
    private var duration by mutableLongStateOf(0L)
    private var playerError by mutableStateOf<String?>(null)
    private var ended by mutableStateOf(false)
    private var streamOffline by mutableStateOf(false) // live stream answered 404: the channel stopped broadcasting
    private var chatVisible by mutableStateOf(true)
    private var fullscreen by mutableStateOf(false)

    // phone only
    private var inPip by mutableStateOf(false)
    private var skipPip = false               // leaving for one of our own screens, not for another app
    private var left = false                  // leave() already ran

    // focus targets, so closing a dialog or overlay puts the focus back on the control that opened it
    private val playReq = FocusRequester()
    private val followReq = FocusRequester()
    private val optionsReq = FocusRequester()
    private val chatPillReq = FocusRequester()
    private var opener = "play"   // play | follow | options | chat
    private var loggedInAtLaunch = false

    private val loginLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            tick++
            // logging in from the player: the follow state and the chat (which can now write) are stale
            if (isLoggedIn() && !loggedInAtLaunch) {
                loadFollowState()
                val svc = service
                val login = svc?.channelLogin
                if (!isVod && chatConnected && svc != null && !login.isNullOrBlank()) {
                    chatViewModel.startLiveChat(svc.channelId, login)
                }
            }
        }

    private val listener = object : ExoPlayerService.Listener {
        override fun started() { runOnUiThread { tick++; startChatIfReady() } }
        override fun loaded() { runOnUiThread { tick++; applyMute() } }
        override fun changePlayerMode() {}
        override fun toast(resId: Int, duration: Int) {
            runOnUiThread { Toast.makeText(this@PulsoPlayerActivity, resId, duration).show() }
        }
        override fun toast(text: CharSequence, duration: Int) {
            runOnUiThread { Toast.makeText(this@PulsoPlayerActivity, text, duration).show() }
        }
        override fun updateVideoInfo() { runOnUiThread { tick++ } }
        override fun setPlayerSurface(secondaryPlayer: Boolean) { runOnUiThread { attachSurface() } }
    }

    private var surfaceView: SurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val stream: Stream? = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_STREAM, Stream::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_STREAM)
        }
        val video: Video? = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_VIDEO, Video::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_VIDEO)
        }
        val clip: Clip? = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_CLIP, Clip::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_CLIP)
        }
        if (stream == null && video == null && clip == null) {
            // opened from the playback notification while only the mini player is around
            val mini = PulsoMini.extras
            if (mini != null) {
                startActivity(Intent(this, PulsoPlayerActivity::class.java).putExtras(mini).putExtra(PulsoMini.EXTRA_RESUME, true))
            }
            finish()
            return
        }
        // a floating window still playing gives way to the new stream (both would use the same service)
        current?.get()?.takeIf { it !== this && !it.isFinishing && !it.isDestroyed }?.leave()
        current = java.lang.ref.WeakReference(this)
        val resumeMini = PulsoMini.active && intent.getBooleanExtra(PulsoMini.EXTRA_RESUME, false)
        if (!resumeMini) PulsoMini.close()
        isVod = video != null || clip != null
        isClip = clip != null
        vod = video
        // chat replay is not part of Pulso yet; for live, Settings decides whether the chat opens with the player
        chatVisible = !isVod && prefs().getBoolean(PulsoSettingsActivity.PREF_CHAT_ON_OPEN, true)
        chatSize = prefs().getInt(PulsoSettingsActivity.PREF_CHAT_BLOCK, 1).coerceIn(0, 3)
        chatMode = prefs().getInt(PulsoSettingsActivity.PREF_CHAT_MODE, 0).coerceIn(0, 2)
        chatTime = prefs().getInt(PulsoSettingsActivity.PREF_CHAT_TIME, 5)
        muted = intent.getBooleanExtra(EXTRA_MUTED, false) // as it was left in the mini player

        // the screen header reads a Stream; a recorded video or clip is shown through one too
        val header = stream ?: video?.let {
            Stream(
                channelId = it.channelId,
                channelLogin = it.channelLogin,
                channelName = it.channelName,
                title = it.title,
                viewerCount = it.viewCount,
            )
        } ?: Stream(
            channelId = clip!!.channelId,
            channelLogin = clip.channelLogin,
            channelName = clip.channelName,
            title = clip.title,
            viewerCount = clip.viewCount,
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })

        setContent {
            CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = PulsoFont)) {
                PulsoPlayerScreen(header)
            }
        }
        if (resumeMini) {
            // already playing: only take it back from the mini player
            PulsoMini.release()
            bindToService()
        } else startPlayback(stream, video, clip)
    }

    private fun startPlayback(stream: Stream?, video: Video?, clip: Clip?) {
        val repo = (application as PulsoApp).pulsoModule.playerRepository
        val state = if (clip != null) {
            PlaybackState(
                type = BasePlaybackService.CLIP,
                clipId = clip.id,
                channelId = clip.channelId,
                channelLogin = clip.channelLogin,
                channelName = clip.channelName,
                channelImage = clip.channelImage,
                gameId = clip.gameId,
                gameSlug = clip.gameSlug,
                gameName = clip.gameName,
                title = clip.title,
                thumbnail = clip.thumbnail,
                createdAt = clip.createdAt,
                durationSeconds = clip.durationSeconds,
            )
        } else if (video != null) {
            PlaybackState(
                type = BasePlaybackService.VIDEO,
                videoId = video.id,
                channelId = video.channelId,
                channelLogin = video.channelLogin,
                channelName = video.channelName,
                channelImage = video.channelImage,
                gameId = video.gameId,
                gameSlug = video.gameSlug,
                gameName = video.gameName,
                title = video.title,
                thumbnail = video.thumbnail,
                createdAt = video.createdAt,
                durationSeconds = video.durationSeconds,
                videoType = video.type,
                position = PulsoHistory.position(this, video.id), // resume where it stopped
            )
        } else {
            PlaybackState(
                type = BasePlaybackService.STREAM,
                streamId = stream!!.id,
                channelId = stream.channelId,
                channelLogin = stream.channelLogin,
                channelName = stream.channelName,
                channelImage = stream.channelImage,
                gameId = stream.gameId,
                gameSlug = stream.gameSlug,
                gameName = stream.gameName,
                title = stream.title,
                thumbnail = stream.thumbnail,
                createdAt = stream.createdAt,
                viewerCount = stream.viewerCount,
            )
        }
        lifecycleScope.launch {
            repo.savePlaybackStates(listOf(state))
            // The engine prefers its own saved position over the one in the state: a finished video would
            // reopen at the end. PulsoHistory is the source of truth (0 when finished or barely started).
            video?.id?.toLongOrNull()?.let {
                repo.saveVideoPosition(VideoPosition(it, PulsoHistory.position(this@PulsoPlayerActivity, video?.id)))
            }
            bindToService()
        }
    }

    private fun bindToService() {
        if (isFinishing) {
            stopService(Intent(this, ExoPlayerService::class.java))
            return
        }
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val svc = (binder as ExoPlayerService.ServiceBinder).getService()
                svc.serviceListener = listener
                svc.setStopServiceTimer(false)
                service = svc
                val player = svc.secondaryPlayer ?: svc.player
                val l = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        buffering = playbackState == Player.STATE_BUFFERING
                        playing = player?.isPlaying == true
                        ended = playbackState == Player.STATE_ENDED
                        if (playbackState == Player.STATE_READY) {
                            everReady = true
                            playerError = null
                            streamOffline = false
                            applyMute() // the engine reapplies its own volume when it loads
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        if (!isVod && httpCode(error) == 404) streamOffline = true
                        else playerError = friendlyError(error)
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        playing = playWhenReady && player?.playbackState == Player.STATE_READY
                    }
                }
                player?.addListener(l)
                playerListener = l
                // a recreated activity attaches to a player that is already running: sync instead of waiting for an event
                player?.let {
                    buffering = it.playbackState != Player.STATE_READY && it.playbackState != Player.STATE_ENDED
                    playing = it.isPlaying
                    ended = it.playbackState == Player.STATE_ENDED
                    if (it.playbackState == Player.STATE_READY) everReady = true
                }
                attachSurface()
                if (svc.started) startChatIfReady()
                tick++
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        val intent = Intent(this, ExoPlayerService::class.java).apply {
            action = ExoPlayerService.INTENT_START
        }
        startService(intent)
        bindService(intent, conn, Context.BIND_AUTO_CREATE)
        connection = conn
    }

    private fun attachSurface() {
        val svc = service ?: return
        val sv = surfaceView ?: return
        (svc.secondaryPlayer ?: svc.player)?.setVideoSurfaceView(sv)
    }

    /**
     * The chat connection follows what is on screen: it only exists while the chat is visible (not hidden,
     * not full screen, activity in front). Hiding it really disconnects the sockets (they cost bandwidth and
     * CPU while the stream plays); showing it again reconnects and keeps the messages already received.
     */
    private fun startChatIfReady() {
        val svc = service ?: return
        val login = svc.channelLogin
        if (isVod || login.isNullOrBlank()) return
        val want = chatShown() && inForeground && !inPip
        if (want && !chatConnected) {
            chatConnected = true
            if (!chatStarted) {
                chatStarted = true
                chatViewModel.startLive(
                    prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                    prefs().getString(C.CHAT_RECENT_MESSAGES_URL, "https://recent-messages.robotty.de/api/v2/recent-messages/\$channel"),
                    svc.channelId,
                    svc.channelLogin,
                    svc.channelName,
                    svc.streamId,
                )
            } else {
                chatViewModel.startLiveChat(svc.channelId, login)
            }
        } else if (!want && chatConnected) {
            chatConnected = false
            chatViewModel.stopLiveChat()
        }
    }

    private fun toggleMute() {
        val svc = service ?: return
        muted = !muted
        val v = if (muted) 0f else prefs().getInt(C.PLAYER_VOLUME, 100) / 100f
        svc.player?.volume = v
        svc.secondaryPlayer?.volume = v
    }

    /** The engine resets the volume when it (re)loads; keep the mute on top of that. */
    private fun applyMute() {
        if (!muted) return
        val svc = service ?: return
        svc.player?.volume = 0f
        svc.secondaryPlayer?.volume = 0f
    }

    /** Chat over the video: always available on TV, only sideways on the phone. */
    private fun overlayChat(): Boolean = chatMode != 0 && !isVod && (!PulsoForm.touch ||
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)

    /** TV: full screen hides the side chat (not the one over the video). Phone: upright always shows it, sideways it is the viewer's choice. */
    private fun chatShown(): Boolean = if (PulsoForm.touch) {
        chatVisible || resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    } else chatVisible && (!fullscreen || overlayChat())

    private var uprightWatcher: android.view.OrientationEventListener? = null

    /**
     * Phone: turns the screen for the full screen button. Going back to portrait holds it there only until
     * the phone is physically upright, then rotation is free again.
     */
    private fun setLandscape(on: Boolean) {
        fullscreen = on
        uprightWatcher?.disable()
        uprightWatcher = null
        if (on) {
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            return
        }
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        uprightWatcher = object : android.view.OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation in 0..20 || orientation in 340..359) {
                    requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    disable()
                }
            }
        }.also { it.enable() }
    }

    private fun toggleChat() {
        // on the phone the chat never changes the screen rotation
        if (PulsoForm.touch) {
            chatVisible = !chatVisible
            return
        }
        // in full screen the chat is hidden anyway: the first press must bring it back, not just flip the flag
        if (fullscreen && !overlayChat()) { fullscreen = false; chatVisible = true } else chatVisible = !chatVisible
    }

    private var chatToast: Toast? = null

    /** The chat button: no chat → beside the video → over it on the left → on the right → no chat. */
    private fun cycleChat() {
        if (!chatShown()) {
            chatVisible = true
            chatMode = 0
            if (!PulsoForm.touch) fullscreen = false // on TV, full screen would keep hiding the side chat
        } else if (chatMode < 2) chatMode++
        else chatVisible = false
        prefs().edit().putInt(PulsoSettingsActivity.PREF_CHAT_MODE, chatMode).apply()
        chatToast?.cancel()
        chatToast = Toast.makeText(this, tr(chatStateLabel()), Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun chatStateLabel() = when {
        !chatShown() -> "Sem chat"
        chatMode == 1 -> "Chat sobre o vídeo (esquerda)"
        chatMode == 2 -> "Chat sobre o vídeo (direita)"
        else -> "Chat ao lado"
    }

    private fun chatTimeLabel(seconds: Int) = if (seconds == 0) "Sempre à mostra" else "$seconds s"

    private fun httpCode(error: PlaybackException): Int =
        generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode ?: 0

    /** Plain Portuguese instead of the engine's technical English message. */
    private fun friendlyError(error: PlaybackException): String {
        val code = httpCode(error)
        return when {
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Sem conexão com a internet."
            code == 403 -> "Acesso negado a este conteúdo."
            code == 404 -> "Conteúdo não encontrado."
            code >= 400 -> "O servidor recusou a conexão."
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "Não foi possível decodificar o vídeo."
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                "O vídeo recebido é inválido."
            else -> "Erro de reprodução."
        }
    }

    /** Restarts the load from scratch (new token and playlist for a live stream) and re-arms the timeout. */
    private fun retryLoad() {
        playerError = null
        streamOffline = false
        everReady = false
        buffering = true
        loadAttempt++
        val svc = service ?: return
        if (isVod) svc.retry(if (isClip) "refreshClip" else "refreshVideo") else svc.restartPlayer()
    }

    /** "Ir para o canal": opens the channel screen and closes the player. */
    private fun openChannelPage() {
        val svc = service ?: return
        val login = svc.channelLogin ?: return
        if (PulsoForm.touch) {
            // keep watching in the mini player while the channel page is open
            skipPip = true // opening our own screen is not leaving the app
            startActivity(
                Intent(this, PulsoChannelActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(PulsoChannelActivity.EXTRA_LOGIN, login)
                    .putExtra(PulsoChannelActivity.EXTRA_ID, svc.channelId)
                    .putExtra(PulsoChannelActivity.EXTRA_NAME, svc.channelName)
                    .putExtra(PulsoChannelActivity.EXTRA_IMAGE, svc.channelImage)
            )
            if (!minimize()) leave()
            return
        }
        startActivity(
            Intent(this, PulsoChannelActivity::class.java)
                // reuse the channel screen that opened this player instead of stacking a second one
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(PulsoChannelActivity.EXTRA_LOGIN, login)
                .putExtra(PulsoChannelActivity.EXTRA_ID, svc.channelId)
                .putExtra(PulsoChannelActivity.EXTRA_NAME, svc.channelName)
                .putExtra(PulsoChannelActivity.EXTRA_IMAGE, svc.channelImage)
        )
        leave()
    }

    /** Voltar: closes a submenu, then the panel, then leaves the player. */
    private fun handleBack() {
        // a transient error over an open panel is dismissed first, so one Back doesn't skip two levels
        if (playerError != null && menu != null) { playerError = null; return }
        when (menu) {
            null -> when {
                PulsoForm.touch && fullscreen -> setLandscape(false)
                PulsoForm.touch && playing && slideToMini() -> {}
                else -> leave()
            }
            "quality", "aspect", "timer", "chatsize", "chattime" -> menu = "options"
            else -> menu = null // closing the panel shows the controls again, focus back on the opener
        }
    }

    private fun saveVodProgress() {
        val v = vod ?: return
        // before the first READY the position is 0 and the duration unknown: saving would erase the resume point
        if (!everReady || duration <= 0) return
        PulsoHistory.saveProgress(this, v, position, duration)
    }

    private fun leave() {
        left = true
        saveVodProgress()
        val svc = service
        svc?.pause()
        svc?.stop()
        playerListener?.let { (svc?.secondaryPlayer ?: svc?.player)?.removeListener(it) }
        playerListener = null
        svc?.serviceListener = null
        connection?.let { runCatching { unbindService(it) } }
        connection = null
        svc?.stopSelf()
        // even if the service never connected, it was started and would keep playing with no UI
        stopService(Intent(this, ExoPlayerService::class.java))
        service = null
        finish()
    }

    override fun onStart() {
        super.onStart()
        inForeground = true
        startChatIfReady()
        if (resumeOnStart) {
            resumeOnStart = false
            service?.let { it.player?.play(); it.secondaryPlayer?.play() }
        }
    }

    override fun onStop() {
        // Home button / TV standby: don't keep playing (and talking) in the background
        val svc = service
        resumeOnStart = (svc?.secondaryPlayer ?: svc?.player)?.playWhenReady == true
        saveVodProgress()
        svc?.pause()
        inForeground = false
        startChatIfReady() // disconnects the chat while the screen is in the background
        super.onStop()
    }

    override fun onDestroy() {
        if (connection != null) {
            val svc = service
            playerListener?.let { (svc?.secondaryPlayer ?: svc?.player)?.removeListener(it) }
            svc?.serviceListener = null
            connection?.let { runCatching { unbindService(it) } }
            connection = null
            if (isFinishing) svc?.stopSelf()
        }
        // after leave() a new player may already own the service: don't stop it again
        if (isFinishing && !left) stopService(Intent(this, ExoPlayerService::class.java))
        super.onDestroy()
    }

    // ---- mini player and floating window (phone) -------------------------

    private fun canMinimize() = PulsoForm.touch && !ended && !streamOffline && playerError == null && service != null

    /** Leaves this screen with the video playing on in the lower right corner of the app. */
    private fun minimize(): Boolean {
        val playerExtras = intent.extras
        if (!canMinimize() || left || playerExtras == null) return false
        left = true
        saveVodProgress()
        val svc = service
        playerListener?.let { (svc?.secondaryPlayer ?: svc?.player)?.removeListener(it) }
        playerListener = null
        surfaceView?.let { (svc?.secondaryPlayer ?: svc?.player)?.clearVideoSurfaceView(it) }
        svc?.serviceListener = null
        playerExtras.putBoolean(EXTRA_MUTED, muted)
        PulsoMini.start(this, playerExtras)
        connection?.let { runCatching { unbindService(it) } }
        connection = null
        service = null // onStop must not pause what keeps playing
        // nothing of the app underneath (it came back from the floating window): bring the app forward
        if (isTaskRoot) packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0) // the video already made the trip to the corner
        return true
    }

    // ---- dragging the video down -----------------------------------------
    // Done on the whole window with screen coordinates: the content moves under the finger, so
    // coordinates measured inside it would not do.

    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragArmed = false
    private var dragging = false

    private fun content() = findViewById<android.view.View>(android.R.id.content)

    /** Width of the video on screen, without the side chat. */
    private fun videoWidth(inner: Int): Float {
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (!landscape || isVod || !chatVisible || overlayChat()) return inner.toFloat()
        return inner - minOf(chatWidth() * resources.displayMetrics.density, inner * 0.4f)
    }

    private fun videoHeight(inner: Int, innerHeight: Int): Float =
        if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT) inner * 9f / 16f
        else innerHeight.toFloat()

    /** 0 = full player · 1 = the video is where the mini player will be. */
    private fun applyMiniProgress(t: Float) {
        val view = content()
        val innerWidth = view.width - view.paddingLeft - view.paddingRight
        val innerHeight = view.height - view.paddingTop - view.paddingBottom
        val videoW = videoWidth(innerWidth)
        val videoH = videoHeight(innerWidth, innerHeight)
        if (videoW <= 0f) return
        val dp = resources.displayMetrics.density
        val scale = PulsoMini.width(this) / videoW
        // the pivot is the top right corner of the video
        view.pivotX = view.paddingLeft + videoW
        view.pivotY = view.paddingTop.toFloat()
        val endX = view.width - view.paddingRight - PulsoMini.MARGIN_DP * dp
        val endY = view.height - view.paddingBottom - PulsoMini.BAR_GAP_DP * dp - videoH * scale
        view.scaleX = 1f - t * (1f - scale)
        view.scaleY = view.scaleX
        view.translationX = t * (endX - view.pivotX)
        view.translationY = t * (endY - view.pivotY)
    }

    /** Lets the screen behind show while the video moves (Android 11+; black before that). */
    private fun seeThrough(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(
            if (on) android.graphics.Color.TRANSPARENT else android.graphics.Color.BLACK
        ))
        setTranslucent(on)
    }

    private fun animateMini(from: Float, to: Float, end: () -> Unit) {
        android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = 220
            addUpdateListener { applyMiniProgress(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = end()
            })
        }.start()
    }

    /** Back and the ⧉ button: the same movement as dragging. False when there is nothing to minimize. */
    private fun slideToMini(from: Float = 0f): Boolean {
        if (!canMinimize() || left) return false
        if (from == 0f) seeThrough(true)
        animateMini(from, 1f) {
            if (!minimize()) {
                applyMiniProgress(0f)
                seeThrough(false)
            }
        }
        return true
    }

    private fun dragProgress(y: Float) = ((y - dragStartY) / (content().height * 0.6f)).coerceIn(0f, 1f)

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (!PulsoForm.touch || inPip) return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                dragStartX = event.x
                dragStartY = event.y
                dragging = false
                // only a drag that starts on the video: the chat below (or beside) it scrolls
                val view = content()
                val innerWidth = view.width - view.paddingLeft - view.paddingRight
                val innerHeight = view.height - view.paddingTop - view.paddingBottom
                dragArmed = menu == null && canMinimize() && !PulsoLiveAlert.isOver(event) &&
                    event.x - view.paddingLeft < videoWidth(innerWidth) &&
                    event.y - view.paddingTop in 0f..videoHeight(innerWidth, innerHeight)
            }
            android.view.MotionEvent.ACTION_MOVE -> if (dragArmed) {
                val dx = event.x - dragStartX
                val dy = event.y - dragStartY
                if (!dragging && dy > android.view.ViewConfiguration.get(this).scaledTouchSlop && dy > kotlin.math.abs(dx)) {
                    dragging = true
                    // whatever was under the finger must not take this as a tap
                    val cancel = android.view.MotionEvent.obtain(event)
                    cancel.action = android.view.MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    seeThrough(true)
                }
                if (dragging) {
                    applyMiniProgress(dragProgress(event.y))
                    return true
                }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                dragArmed = false
                if (dragging) {
                    dragging = false
                    val t = dragProgress(event.y)
                    if (event.actionMasked != android.view.MotionEvent.ACTION_UP || t < 0.2f || !slideToMini(t)) {
                        animateMini(t, 0f) { seeThrough(false) }
                    }
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    /** Home button: the system's floating window, over the other apps. False when the phone refuses. */
    private fun enterFloatingWindow(): Boolean {
        if (!canMinimize() || !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return runCatching {
            enterPictureInPictureMode(
                android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(16, 9))
                    .build()
            )
        }.getOrDefault(false)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Home button: keep playing in the floating window
        if (!left && !skipPip && !inPip && playing && menu == null) enterFloatingWindow()
    }

    override fun onResume() {
        super.onResume()
        skipPip = false
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            menu = null
        } else if (lifecycle.currentState == androidx.lifecycle.Lifecycle.State.CREATED) {
            leave() // the floating window was closed
            return
        }
        startChatIfReady()
    }

    override fun immersive(): Boolean = inPip || fullscreen ||
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    // ---- follow --------------------------------------------------------

    private fun isLoggedIn() = !tokenPrefs().getString(C.USERNAME, null).isNullOrBlank()

    private fun followSetting() = prefs().getString(C.UI_FOLLOW_BUTTON, "0")?.toIntOrNull() ?: 0

    private fun loadFollowState() {
        val s = service ?: return
        if (s.channelId.isNullOrBlank()) return
        viewModel.isFollowingChannel(
            tokenPrefs().getString(C.USER_ID, null),
            s.channelId,
            s.channelLogin,
            followSetting(),
            prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
            TwitchApiHelper.getGQLHeaders(this, true),
            TwitchApiHelper.getHelixHeaders(this),
        )
    }

    private fun toggleFollow(following: Boolean) {
        val svc = service ?: return
        if (following) {
            viewModel.deleteFollowChannel(
                tokenPrefs().getString(C.USER_ID, null),
                svc.channelId,
                followSetting(),
                prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                TwitchApiHelper.getGQLHeaders(this, true),
                prefs().getBoolean(C.ENABLE_INTEGRITY, false),
            )
        } else {
            viewModel.saveFollowChannel(
                tokenPrefs().getString(C.USER_ID, null),
                svc.channelId,
                svc.channelLogin,
                svc.channelName,
                followSetting(),
                prefs().getBoolean(C.LIVE_NOTIFICATIONS_ENABLED, false),
                !prefs().getBoolean(C.UI_ACTIVATE_NOTIFICATIONS_WHEN_FOLLOWING, true),
                svc.createdAt,
                prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                TwitchApiHelper.getGQLHeaders(this, true),
                prefs().getBoolean(C.ENABLE_INTEGRITY, false),
            )
        }
    }

    // ---- UI ------------------------------------------------------------

    @Composable
    private fun PulsoPlayerScreen(stream: Stream) {
        var chromeVisible by remember { mutableStateOf(true) }
        val following by viewModel.isFollowing.collectAsState()
        val followEvent by viewModel.follow.collectAsState()
        val svc = service
        @Suppress("UNUSED_EXPRESSION") tick

        // while a panel, dialog or status screen is up, the controls behind the scrim must not take focus
        val overlayUp = ended || streamOffline || playerError != null
        val blocked = menu != null || overlayUp

        // load follow state once the channel is known
        LaunchedEffect(svc?.channelId) { loadFollowState() }

        // a panel, dialog or status screen closed: show the controls and put the focus back where it came from
        var wasBlocked by remember { mutableStateOf(false) }
        LaunchedEffect(blocked) {
            if (!blocked && wasBlocked) {
                interaction++
                delay(50)
                runCatching {
                    when (opener) {
                        "follow" -> followReq
                        "options" -> optionsReq
                        "chat" -> chatPillReq
                        else -> playReq
                    }.requestFocus()
                }
                opener = "play"
            }
            wasBlocked = blocked
        }

        // nothing ready after 15 s (loader returned nothing, dead network): say so instead of "Carregando…" forever
        LaunchedEffect(buffering, loadAttempt) {
            if (!buffering && everReady) return@LaunchedEffect
            delay(15_000)
            if (playerError == null && !ended && !streamOffline && (buffering || !everReady)) {
                playerError = "Demorou demais para carregar."
            }
        }
        LaunchedEffect(followEvent) {
            followEvent?.let { (isNowFollowing, error) ->
                Toast.makeText(
                    this@PulsoPlayerActivity,
                    error ?: tr(if (isNowFollowing) "Você segue ${svc?.channelName ?: ""}" else "Deixou de seguir"),
                    Toast.LENGTH_SHORT
                ).show()
                viewModel.follow.value = null
            }
        }

        // chrome hides by itself after a few seconds without input
        LaunchedEffect(interaction, menu) {
            chromeVisible = true
            if (menu == null) {
                delay(5000)
                chromeVisible = false
            }
        }

        // sleep timer: leave the player when it runs out
        LaunchedEffect(sleepMinutes, sleepStart) {
            if (sleepMinutes > 0) {
                delay(sleepMinutes * 60_000L)
                leave()
            }
        }

        // progress of the video (and the saved resume point for recorded ones)
        LaunchedEffect(svc) {
            val s = svc ?: return@LaunchedEffect
            var n = 0
            while (true) {
                val p = s.secondaryPlayer ?: s.player
                if (p != null) {
                    position = p.currentPosition.coerceAtLeast(0L)
                    duration = p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: 0L
                }
                if (isVod && ++n % 20 == 0) saveVodProgress()
                delay(500)
            }
        }

        androidx.compose.ui.platform.LocalConfiguration.current.orientation // rotating changes what is shown
        val showChat = chatShown()
        // hiding the chat (or full screen) closes its connection; showing it opens it again
        LaunchedEffect(showChat) { startChatIfReady() }
        if (PulsoForm.touch) {
            PhoneLayout(stream, svc, chromeVisible, following == true)
            return
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier
                .fillMaxSize()
                // only ever set false: a parent's canFocus = true would override children's own canFocus = false
                .then(if (blocked) Modifier.focusProperties { canFocus = false } else Modifier)
                .pointerInput(Unit) {
                    detectTapGestures { interaction++ }
                }
        ) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AndroidView(
                    // 16:9 with black bars; full screen still fills everything
                    modifier = Modifier.align(Alignment.Center).then(
                        when (aspect) {
                            1 -> Modifier.aspectRatio(4f / 3f)
                            2 -> Modifier.fillMaxSize()
                            else -> Modifier.aspectRatio(16f / 9f)
                        }
                    ),
                    factory = { ctx ->
                        SurfaceView(ctx).also {
                            surfaceView = it
                            attachSurface()
                        }
                    }
                )
                if (buffering) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Carregando…", color = Pulso.TextSecondary, fontSize = 16.sp)
                    }
                }
                if (showChat && overlayChat()) PulsoChatOverlay(
                    chatViewModel, chatTime,
                    Modifier.align(if (chatMode == 2) Alignment.BottomEnd else Alignment.BottomStart)
                        .padding(start = 32.dp, end = 32.dp, bottom = if (chromeVisible) 140.dp else 28.dp)
                        .width(chatWidth().dp),
                )
                // The SurfaceView swallows pointer events, so this transparent layer
                // listens for taps and mouse movement to bring the chrome back.
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent()
                                interaction++
                            }
                        }
                    }
                )
                if (chromeVisible || menu != null) {
                    PlayerChrome(
                        title = svc?.title ?: stream.title.orEmpty(),
                        channel = svc?.channelName ?: stream.channelName.orEmpty(),
                        viewers = (svc?.viewerCount ?: stream.viewerCount)?.let { formatViewers(it) }.orEmpty(),
                        playing = playing,
                        following = following == true,
                        chatVisible = chatShown(),
                        onWrite = if (showChat && overlayChat()) {
                            { interaction++; opener = "chat"; loggedInAtLaunch = false; menu = if (isLoggedIn()) "compose" else "login" }
                        } else null,
                        fullscreen = fullscreen,
                        onInteract = { interaction++ },
                        onBack = { leave() },
                        onPlayPause = { service?.togglePause() },
                        onFollow = {
                            if (!isLoggedIn()) {
                                opener = "follow"
                                loggedInAtLaunch = false
                                menu = "login"
                            } else toggleFollow(following == true)
                        },
                        onChat = { cycleChat() },
                        chatLabel = chatStateLabel(),
                        onChannel = { openChannelPage() },
                        onOptions = { opener = "options"; menu = "options" },
                        onMute = { toggleMute() },
                        onFullscreen = { fullscreen = !fullscreen },
                        menuOpen = menu != null,
                    )
                }
            }
            if (showChat && !overlayChat()) {
                Column(Modifier.width(chatWidth().dp).fillMaxHeight().background(Pulso.Surface)) {
                    PulsoChat(chatViewModel, Modifier.weight(1f).fillMaxWidth())
                    Box(Modifier.fillMaxWidth().padding(10.dp)) {
                        PulsoPill(
                            "Escrever no chat", height = 36.dp, modifier = Modifier.fillMaxWidth(),
                            requester = chatPillReq,
                        ) {
                            interaction++
                            opener = "chat"
                            loggedInAtLaunch = false
                            menu = if (isLoggedIn()) "compose" else "login"
                        }
                    }
                }
            }
        }
        OptionsMenus(svc)
        StatusOverlay(svc)
        }
    }

    // ---- phone layout ----------------------------------------------------

    /**
     * Upright: video on top, channel and chat below. Sideways: video and chat side by side.
     * The video is always the same node, so rotating does not recreate its surface.
     */
    @Composable
    private fun PhoneLayout(stream: Stream, svc: ExoPlayerService?, chromeVisible: Boolean, following: Boolean) {
        @Suppress("UNUSED_EXPRESSION") tick // the service fields below are plain vars
        val portrait = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_PORTRAIT
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val videoHeight = maxWidth * 9f / 16f
            val sideChat = !portrait && !inPip && !isVod && chatVisible && !overlayChat()
            val sideWidth = minOf(chatWidth().dp, maxWidth * 0.4f)
            val videoModifier = when {
                inPip -> Modifier.fillMaxSize()
                portrait -> Modifier.fillMaxWidth().height(videoHeight)
                sideChat -> Modifier.fillMaxHeight().width(maxWidth - sideWidth)
                else -> Modifier.fillMaxSize()
            }
            Box(videoModifier.background(Color.Black)) {
                AndroidView(
                    modifier = Modifier.align(Alignment.Center).then(
                        when (aspect) {
                            1 -> Modifier.aspectRatio(4f / 3f)
                            2 -> Modifier.fillMaxSize()
                            else -> Modifier.aspectRatio(16f / 9f)
                        }
                    ),
                    factory = { ctx ->
                        SurfaceView(ctx).also {
                            surfaceView = it
                            attachSurface()
                        }
                    }
                )
                if (buffering) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Carregando…", color = Pulso.TextSecondary, fontSize = 14.sp)
                    }
                }
                if (!inPip && chatVisible && overlayChat()) PulsoChatOverlay(
                    chatViewModel, chatTime,
                    Modifier.align(if (chatMode == 2) Alignment.BottomEnd else Alignment.BottomStart)
                        .padding(start = 24.dp, end = 24.dp, bottom = if (chromeVisible) 64.dp else 12.dp)
                        .width(minOf(chatWidth().dp, this@BoxWithConstraints.maxWidth * 0.4f)),
                )
                // tap shows the controls; dragging down is handled in dispatchTouchEvent
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { interaction++ } })
                if (chromeVisible && !inPip) PhoneChrome(svc, portrait, following)
            }
            if (!inPip && portrait) {
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().height(maxHeight - videoHeight)
                        .background(Pulso.Surface)
                ) {
                    PhoneChannelInfo(stream, svc, following)
                    if (!isVod) PhoneChat(Modifier.weight(1f).fillMaxWidth())
                }
            }
            if (sideChat) {
                Column(Modifier.align(Alignment.CenterEnd).width(sideWidth).fillMaxHeight().background(Pulso.Surface)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("CHAT", color = Pulso.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, translate = false)
                        Box(Modifier.weight(1f))
                        ChromeButton("✕", false, { toggleChat() }, {}, round = true)
                    }
                    PhoneChat(Modifier.weight(1f).fillMaxWidth())
                }
            }
            if (!inPip) {
                OptionsMenus(svc)
                StatusOverlay(svc)
            }
        }
    }

    private fun followOrLogin(following: Boolean) {
        if (!isLoggedIn()) {
            opener = "follow"
            loggedInAtLaunch = false
            menu = "login"
        } else toggleFollow(following)
    }

    @Composable
    private fun PhoneChannelInfo(stream: Stream, svc: ExoPlayerService?, following: Boolean) {
        @Suppress("UNUSED_EXPRESSION") tick // the service fields below are plain vars
        val channel = svc?.channelName ?: stream.channelName.orEmpty()
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(Pulso.Cobalt)
                    .pointerInput(Unit) { detectTapGestures { openChannelPage() } },
                contentAlignment = Alignment.Center,
            ) {
                Text(channel.take(1).uppercase(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, translate = false)
                val image = svc?.channelImage ?: stream.channelImage
                if (!image.isNullOrBlank()) {
                    coil3.compose.AsyncImage(
                        model = image, contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(
                Modifier.weight(1f).padding(horizontal = 10.dp)
                    .pointerInput(Unit) { detectTapGestures { openChannelPage() } }
            ) {
                Text(channel, color = Pulso.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, translate = false)
                Text(
                    svc?.title ?: stream.title.orEmpty(), color = Pulso.TextPrimary, fontSize = 13.sp,
                    maxLines = 2, translate = false,
                )
                val game = svc?.gameName ?: stream.gameName
                if (!game.isNullOrBlank()) Text(game, color = Pulso.TextSecondary, fontSize = 12.sp, maxLines = 1, translate = false)
            }
            ChromeButton(
                if (following) "Deixar de seguir" else "Seguir", following, { followOrLogin(following) }, {},
                round = true, icon = { HeartIcon(filled = following, color = it) },
            )
        }
    }

    @Composable
    private fun PhoneChat(modifier: Modifier) {
        Column(modifier) {
            PulsoChat(chatViewModel, Modifier.weight(1f).fillMaxWidth())
            Box(Modifier.fillMaxWidth().padding(8.dp)) {
                PulsoPill("Enviar mensagem", height = 44.dp, modifier = Modifier.fillMaxWidth()) {
                    interaction++
                    opener = "chat"
                    loggedInAtLaunch = false
                    menu = if (isLoggedIn()) "compose" else "login"
                }
            }
        }
    }

    /** "01:51:05" since the stream started; empty when unknown. */
    private fun uptime(createdAt: String?): String {
        val start = runCatching { java.time.Instant.parse(createdAt).toEpochMilli() }.getOrNull() ?: return ""
        val s = ((System.currentTimeMillis() - start) / 1000).coerceAtLeast(0)
        return "%02d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60)
    }

    @Composable
    private fun PhoneChrome(svc: ExoPlayerService?, portrait: Boolean, following: Boolean) {
        @Suppress("UNUSED_EXPRESSION") tick // the service fields below are plain vars
        Box(Modifier.fillMaxSize().background(Color(0x55000000))) {
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChromeButton("Voltar", false, { handleBack() }, { interaction++ }, round = true, icon = { BackIcon(it) })
                Box(Modifier.weight(1f))
                if (canMinimize()) ChromeButton("⧉", false, { slideToMini() }, { interaction++ }, round = true)
                if (!portrait) ChromeButton(
                    if (following) "Deixar de seguir" else "Seguir", following, { followOrLogin(following) }, { interaction++ },
                    round = true, icon = { HeartIcon(filled = following, color = it) },
                )
                ChromeButton("Ir para o canal", false, { openChannelPage() }, { interaction++ }, round = true, icon = { ChannelIcon(it) })
                ChromeButton("Opções", false, { opener = "options"; menu = "options" }, { interaction++ }, round = true, icon = { MoreIcon(it) })
                ChromeButton("✕", false, { leave() }, { interaction++ }, round = true)
            }
            Box(Modifier.align(Alignment.Center)) {
                ChromeButton(
                    if (playing) "Pausar" else "Continuar", false, { service?.togglePause() }, { interaction++ },
                    round = true, icon = { if (playing) PauseIcon(it) else PlayIcon(it) },
                )
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(8.dp)) {
                if (isVod && duration > 0) VodBar { interaction++ }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isVod) {
                        val viewers = svc?.viewerCount?.let { formatViewers(it) }.orEmpty()
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Pulso.Live))
                        Text(uptime(svc?.createdAt), color = Color.White, fontSize = 12.sp, translate = false)
                        if (viewers.isNotEmpty()) Text("$viewers espectadores", color = Color.White, fontSize = 12.sp)
                    }
                    Box(Modifier.weight(1f))
                    if (chatVisible && !portrait && overlayChat()) PulsoPill("Enviar mensagem", height = 36.dp) {
                        interaction++
                        opener = "chat"
                        loggedInAtLaunch = false
                        menu = if (isLoggedIn()) "compose" else "login"
                    }
                    ChromeButton(
                        if (muted) "Ativar som" else "Mutar", false, { toggleMute() }, { interaction++ },
                        round = true, icon = { VolumeIcon(muted = muted, color = it) },
                    )
                    if (!isVod && !portrait) ChromeButton(
                        "Chat", false, { cycleChat() }, { interaction++ },
                        round = true, icon = { ChatIcon(visible = chatVisible, color = it) },
                    )
                    ChromeButton(
                        if (portrait) "Tela cheia" else "Sair da tela cheia", false, { setLandscape(portrait) }, { interaction++ },
                        round = true, icon = { FullscreenIcon(expand = portrait, color = it) },
                    )
                }
            }
        }
    }

    /** Shown instead of a silent black screen: stream ended, video ended, or a playback error. */
    @Composable
    private fun StatusOverlay(svc: ExoPlayerService?) {
        val err = playerError
        val over = ended || streamOffline
        if (!over && err == null) return
        val first = remember { FocusRequester() }
        LaunchedEffect(over, err) { runCatching { first.requestFocus() } }
        val (title, body) = when {
            over && !isVod -> "Transmissão encerrada" to "${svc?.channelName ?: "O canal"} parou de transmitir."
            over -> "Fim do vídeo" to "Você chegou ao final."
            isVod -> "Não foi possível carregar o vídeo" to (err ?: "")
            else -> "Não foi possível carregar a transmissão" to (err ?: "")
        }
        Box(Modifier.fillMaxSize().background(Color(0xE6000000)).focusGroup(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, color = Pulso.TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                if (body.isNotBlank()) {
                    Text(body, color = Pulso.TextSecondary, fontSize = 14.sp, maxLines = 2, modifier = Modifier.width(420.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
                    when {
                        over && !isVod -> PulsoPill("Ir para o canal", primary = true, height = 38.dp, requester = first) { openChannelPage() }
                        over -> PulsoPill("Ver de novo", primary = true, height = 38.dp, requester = first) {
                            svc?.seekTo(0L)
                            svc?.player?.play()
                            ended = false
                        }
                        else -> PulsoPill("Tentar de novo", primary = true, height = 38.dp, requester = first) { retryLoad() }
                    }
                    PulsoPill("Voltar", height = 38.dp) { leave() }
                }
            }
        }
    }

    /** Progress bar of a recorded video: ← → seek 10 s, tap/click jumps. */
    @Composable
    private fun VodBar(onInteract: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        var widthPx by remember { mutableIntStateOf(1) }
        val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        fun seekBy(delta: Long) {
            // the 500 ms polled position is stale when keys repeat quickly: ask the player at keypress time
            val p = service?.let { it.secondaryPlayer ?: it.player }
            val now = p?.currentPosition?.takeIf { it >= 0 } ?: position
            val total = p?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: duration
            service?.seekTo((now + delta).coerceIn(0L, total.coerceAtLeast(0L)))
            onInteract()
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(durationText((position / 1000).toInt()), color = Pulso.TextPrimary, fontSize = 12.sp)
            Box(Modifier.width(10.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(if (focused) 10.dp else 6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Pulso.SurfaceRaised)
                    .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onInteract() }
                    .focusable()
                    .onKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { seekBy(-10_000L); true }
                        else if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { seekBy(10_000L); true }
                        else false
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { off ->
                            if (duration > 0) service?.seekTo((off.x / widthPx * duration).toLong())
                            onInteract()
                        }
                    }
            ) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(if (focused) Pulso.TextPrimary else Pulso.Yellow))
            }
            Box(Modifier.width(10.dp))
            Text(durationText((duration / 1000).toInt()), color = Pulso.TextSecondary, fontSize = 12.sp)
        }
    }

    // ---- options panel (design 04) ---------------------------------------

    private class MenuRow(
        val label: String,
        val value: String? = null,
        val enabled: Boolean = true,
        val selected: Boolean = false,
        val onClick: () -> Unit = {},
    )

    private fun chatWidth() = when (chatSize) { 3 -> 160; 0 -> 220; 2 -> 360; else -> 280 }

    private fun chatSizeLabel() = when (chatSize) { 3 -> "Mínimo"; 0 -> "Pequeno"; 2 -> "Grande"; else -> "Médio" }

    /** "Anúncios neste canal": lets the ads of one streamer play, to support them. */
    private fun adRow(svc: ExoPlayerService?): MenuRow {
        val login = svc?.channelLogin
        val general = PulsoAds.blockingEnabled(this)
        val value = when {
            isVod || login.isNullOrBlank() -> "Indisponível"
            !general -> "Liberados em Configurações"
            PulsoAds.isAllowed(this, login) -> "Liberados"
            else -> "Bloqueados"
        }
        return MenuRow("Anúncios neste canal", value, enabled = !isVod && !login.isNullOrBlank() && general) {
            if (!login.isNullOrBlank()) {
                val allow = !PulsoAds.isAllowed(this, login)
                PulsoAds.setAllowed(this, login, allow)
                service?.applyAdChoice()
                Toast.makeText(
                    this,
                    tr(if (allow) "Anúncios liberados para apoiar este canal" else "Anúncios bloqueados neste canal"),
                    Toast.LENGTH_SHORT,
                ).show()
                menu = null
            }
        }
    }

    private fun aspectLabel() = when (aspect) { 1 -> "4:3"; 2 -> "Preencher"; else -> "Automático" }

    private fun timerLabel() = when (sleepMinutes) {
        0 -> "Desligado"
        60 -> "1 hora"
        120 -> "2 horas"
        else -> "$sleepMinutes min"
    }

    @Composable
    private fun OptionsMenus(svc: ExoPlayerService?) {
        val qualities = svc?.qualities.orEmpty().filter {
            // Automático has no url of its own (it plays the master playlist), so it must not be filtered by it
            (it.name == VideoQuality.AUTO_QUALITY || !it.url.isNullOrBlank()) &&
                it.name != VideoQuality.AUDIO_ONLY_QUALITY && it.name != VideoQuality.CHAT_ONLY_QUALITY
        }
        when (menu) {
            "options" -> MenuPanel(
                title = "Opções",
                hint = "Escolher",
                rows = listOf(
                    MenuRow("Qualidade", svc?.quality?.let { qualityLabel(it) } ?: "—") { menu = "quality" },
                    MenuRow("Proporção", aspectLabel()) { menu = "aspect" },
                    MenuRow("Chat", if (isVod) "Indisponível" else if (chatShown()) "Ocultar" else "Mostrar", enabled = !isVod) {
                        toggleChat()
                    },
                    MenuRow("Tamanho do chat", if (isVod) "Indisponível" else chatSizeLabel(), enabled = !isVod) { menu = "chatsize" },
                    MenuRow("Tempo do chat na tela", if (isVod) "Indisponível" else chatTimeLabel(chatTime), enabled = !isVod) { menu = "chattime" },
                    adRow(svc),
                    MenuRow("Legendas", "Indisponível", enabled = false),
                    MenuRow("Temporizador", timerLabel()) { menu = "timer" },
                ),
            )
            "quality" -> MenuPanel(
                title = "Qualidade",
                hint = "Escolher qualidade",
                rows = if (qualities.isEmpty()) listOf(MenuRow("Carregando qualidades…", enabled = false)) else qualities.map { q ->
                    MenuRow(qualityLabel(q), selected = q.name == svc?.quality?.name && q.url == svc?.quality?.url) {
                        playerError = null // an error from before the change must not cover the panel
                        service?.changeQuality(q)
                        menu = "options"
                    }
                },
            )
            "aspect" -> MenuPanel(
                title = "Proporção",
                hint = "Escolher proporção",
                rows = listOf("Automático", "4:3", "Preencher").mapIndexed { i, name ->
                    MenuRow(name, selected = aspect == i) { aspect = i; menu = "options" }
                },
            )
            "chatsize" -> MenuPanel(
                title = "Tamanho do chat",
                hint = "Escolher tamanho",
                // the stored numbers stay as they were; "Mínimo" got the next free one
                rows = listOf(3 to "Mínimo", 0 to "Pequeno", 1 to "Médio", 2 to "Grande").map { (i, name) ->
                    MenuRow(name, selected = chatSize == i) {
                        chatSize = i
                        prefs().edit().putInt(PulsoSettingsActivity.PREF_CHAT_BLOCK, i).apply()
                        menu = "options"
                    }
                },
            )
            "chattime" -> MenuPanel(
                title = "Tempo do chat na tela",
                hint = "Escolher tempo",
                rows = listOf(3, 5, 7, 10, 0).map { seconds ->
                    MenuRow(chatTimeLabel(seconds), selected = chatTime == seconds) {
                        chatTime = seconds
                        prefs().edit().putInt(PulsoSettingsActivity.PREF_CHAT_TIME, seconds).apply()
                        menu = "options"
                    }
                },
            )
            "timer" -> MenuPanel(
                title = "Temporizador",
                hint = "Definir temporizador",
                rows = listOf(0, 15, 30, 60, 120).map { m ->
                    MenuRow(
                        when (m) { 0 -> "Desligado"; 60 -> "1 hora"; 120 -> "2 horas"; else -> "$m min" },
                        selected = sleepMinutes == m,
                    ) { sleepMinutes = m; sleepStart = System.currentTimeMillis(); menu = "options" }
                },
            )
            "compose" -> ComposeDialog(
                onSend = { text ->
                    // empty text keeps the dialog open; the result of the send shows up in the chat itself
                    if (sendChat(text)) menu = null
                },
            )
            "login" -> LoginDialog(
                onLogin = {
                    loggedInAtLaunch = isLoggedIn()
                    menu = null
                    skipPip = true
                    loginLauncher.launch(Intent(this@PulsoPlayerActivity, PulsoLoginActivity::class.java))
                },
                onCancel = { menu = null },
            )
        }
    }

    /** Right-hand panel over a scrim: 760 px in the 1920 design = 380 dp. */
    @Composable
    private fun MenuPanel(title: String, hint: String, rows: List<MenuRow>) {
        val firstEnabled = rows.indexOfFirst { it.enabled }.coerceAtLeast(0)
        val first = remember(title) { FocusRequester() }
        // also when the first enabled row only shows up later (qualities still loading when the panel opened)
        LaunchedEffect(title, rows.size, rows.getOrNull(firstEnabled)?.enabled) { runCatching { first.requestFocus() } }
        Box(
            Modifier.fillMaxSize().background(Color(0xB3000000)).focusGroup()
                .pointerInput(Unit) { detectTapGestures { handleBack() } }
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(380.dp)
                    .fillMaxHeight()
                    .background(Pulso.Surface)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 24.dp, vertical = 27.dp),
            ) {
                Text(title, color = Pulso.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.height(16.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    rows.forEachIndexed { i, row ->
                        MenuRowView(row, if (i == firstEnabled) first else null)
                    }
                }
                if (!PulsoForm.touch) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    HintChip("OK", hint)
                    HintChip("Voltar", "Fechar o menu")
                }
            }
        }
    }

    @Composable
    private fun MenuRowView(row: MenuRow, requester: FocusRequester?) {
        var focused by remember { mutableStateOf(false) }
        val latestClick by rememberUpdatedState(row.onClick)
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .alpha(if (row.enabled) 1f else 0.4f)
                .then(if (row.enabled && requester != null) Modifier.focusRequester(requester) else Modifier)
                .then(
                    if (row.enabled) {
                        Modifier
                            .onFocusChanged { focused = it.isFocused }
                            .focusable()
                            .onKeyEvent { e ->
                                if (e.type == KeyEventType.KeyUp && (e.key == Key.DirectionCenter || e.key == Key.Enter)) {
                                    latestClick(); true
                                } else false
                            }
                            .pointerInput(Unit) { detectTapGestures { latestClick() } }
                    } else Modifier
                )
                .then(if (focused) Modifier.border(Pulso.Dp.ringWidth, Pulso.FocusRing, shape) else Modifier)
                .background(if (focused) Pulso.TextPrimary else Pulso.SurfaceRaised, shape)
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (focused) Pulso.Background else Pulso.TextPrimary
            val sub = if (focused) Pulso.Background else Pulso.TextSecondary
            Text(
                (if (row.selected) "✓  " else "") + tr(row.label), // the check prefix would defeat the translation lookup
                color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f), maxLines = 1,
            )
            if (row.value != null) Text(row.value, color = sub, fontSize = 13.sp, maxLines = 1)
        }
    }

    @Composable
    private fun HintChip(key: String, text: String) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Pulso.SurfaceRaised)
                .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.height(22.dp).clip(RoundedCornerShape(50)).background(Pulso.TextPrimary).padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(key, color = Pulso.Background, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold) }
            Box(Modifier.width(7.dp))
            Text(text, color = Pulso.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }

    @Composable
    private fun PlayerChrome(
        title: String,
        channel: String,
        viewers: String,
        playing: Boolean,
        following: Boolean,
        chatVisible: Boolean,
        fullscreen: Boolean,
        onInteract: () -> Unit,
        onBack: () -> Unit,
        onPlayPause: () -> Unit,
        onFollow: () -> Unit,
        onChat: () -> Unit,
        onChannel: () -> Unit,
        onOptions: () -> Unit,
        onMute: () -> Unit,
        onFullscreen: () -> Unit,
        menuOpen: Boolean,
        onWrite: (() -> Unit)?,
        chatLabel: String,
    ) {
        // (re)appearing controls start on play/pause; closing a panel or dialog is handled in the screen
        LaunchedEffect(Unit) { runCatching { playReq.requestFocus() } }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxWidth().height(120.dp).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
            )
            Row(
                Modifier.padding(start = 32.dp, top = 24.dp).align(Alignment.TopStart),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChromeButton("Voltar", false, onBack, onInteract, round = true, icon = { BackIcon(it) })
                Box(Modifier.width(16.dp))
                Column {
                    Text(title, color = Pulso.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(channel, color = Pulso.TextPrimary, fontSize = 14.sp)
                        Box(Modifier.width(8.dp))
                        if (!isVod) {
                            Box(
                                Modifier.clip(RoundedCornerShape(3.dp)).background(Pulso.Live)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) { Text("AO VIVO", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                            Box(Modifier.width(8.dp))
                        }
                        Text(viewers, color = Pulso.TextSecondary, fontSize = 14.sp, translate = false)
                    }
                }
            }
            Box(
                Modifier.fillMaxWidth().height(150.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
            )
            var hint by remember { mutableStateOf("") }
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 32.dp, end = 32.dp, bottom = 20.dp),
            ) {
                if (isVod && duration > 0) VodBar(onInteract)
                // the name of the focused button, since the buttons themselves are icons
                Text(
                    hint, color = Pulso.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp).height(16.dp),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChromeButton(
                        if (playing) "Pausar" else "Continuar", false, onPlayPause, onInteract, playReq,
                        round = true, onHint = { hint = it },
                        icon = { if (playing) PauseIcon(it) else PlayIcon(it) },
                    )
                    ChromeButton(
                        if (following) "Deixar de seguir" else "Seguir", following, onFollow, onInteract, followReq,
                        round = true, onHint = { hint = it }, icon = { HeartIcon(filled = following, color = it) },
                    )
                    if (!isVod) ChromeButton(
                        chatLabel, false, onChat, onInteract,
                        round = true, onHint = { hint = it }, icon = { ChatIcon(visible = chatVisible, color = it) },
                    )
                    // the side column has its own button; with the chat over the video it lives here
                    if (onWrite != null) PulsoPill("Escrever no chat", height = 36.dp, requester = chatPillReq) { onWrite() }
                    ChromeButton(
                        "Ir para o canal", false, onChannel, onInteract,
                        round = true, onHint = { hint = it }, icon = { ChannelIcon(it) },
                    )
                    ChromeButton(
                        "Opções", false, onOptions, onInteract, optionsReq,
                        round = true, onHint = { hint = it }, icon = { MoreIcon(it) },
                    )
                    Box(Modifier.weight(1f))
                    ChromeButton(
                        if (muted) "Ativar som" else "Mutar", false, onMute, onInteract,
                        round = true, onHint = { hint = it }, icon = { VolumeIcon(muted = muted, color = it) },
                    )
                    ChromeButton(
                        if (fullscreen) "Sair da tela cheia" else "Tela cheia", false, onFullscreen, onInteract,
                        round = true, onHint = { hint = it },
                        icon = { FullscreenIcon(expand = !fullscreen, color = it) },
                    )
                }
            }
        }
    }

    @Composable
    private fun ChromeButton(
        label: String,
        accent: Boolean,
        onClick: () -> Unit,
        onInteract: () -> Unit,
        requester: FocusRequester? = null,
        round: Boolean = false,
        onHint: (String) -> Unit = {},
        icon: (@Composable (Color) -> Unit)? = null,
    ) {
        var focused by remember { mutableStateOf(false) }
        val latestClick by rememberUpdatedState(onClick)
        val latestInteract by rememberUpdatedState(onInteract)
        val latestHint by rememberUpdatedState(onHint)
        val shape = RoundedCornerShape(50)
        Box(
            Modifier
                .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) { onInteract(); latestHint(label) }
                }
                .focusable()
                .onKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && (e.key == Key.DirectionCenter || e.key == Key.Enter)) {
                        onClick(); true
                    } else false
                }
                .pointerInput(Unit) { detectTapGestures { latestInteract(); latestClick() } }
                .height(34.dp)
                .then(if (round) Modifier.width(34.dp) else Modifier)
                .then(if (focused) Modifier.border(Pulso.Dp.ringWidth, Pulso.FocusRing, shape) else Modifier)
                .background(
                    when {
                        focused -> Pulso.TextPrimary
                        accent -> Pulso.Yellow
                        else -> Pulso.SurfaceRaised
                    },
                    shape
                )
                .padding(horizontal = if (round) 0.dp else 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            val fg = if (focused || accent) Pulso.Background else Pulso.TextPrimary
            if (icon != null) {
                icon(fg)
            } else {
                Text(label, color = fg, fontSize = if (round) 20.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }

    @Composable
    private fun QualityMenu(
        qualities: List<VideoQuality>,
        current: VideoQuality?,
        onPick: (VideoQuality) -> Unit,
        onClose: () -> Unit,
    ) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .onKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && e.key == Key.Back) { onClose(); true } else false
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.width(320.dp).clip(RoundedCornerShape(16.dp)).background(Pulso.Surface)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Qualidade", color = Pulso.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                qualities.forEachIndexed { i, q ->
                    val selected = q.name == current?.name && q.url == current?.url
                    ChromeButton(
                        label = (if (selected) "✓ " else "") + qualityLabel(q),
                        accent = selected,
                        onClick = { onPick(q) },
                        onInteract = {},
                        requester = if (i == 0) first else null,
                    )
                }
                if (qualities.isEmpty()) {
                    Text("Carregando qualidades…", color = Pulso.TextSecondary, fontSize = 14.sp)
                }
            }
        }
    }

    /** Returns false when nothing was sent (empty text, engine not connected). */
    private fun sendChat(text: String): Boolean {
        val msg = text.trim()
        val svc = service ?: return false
        if (msg.isEmpty()) return false
        chatViewModel.send(
            message = msg,
            replyId = null,
            networkLibrary = prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
            gqlHeaders = TwitchApiHelper.getGQLHeaders(this, true),
            helixHeaders = TwitchApiHelper.getHelixHeaders(this),
            accountId = tokenPrefs().getString(C.USER_ID, null),
            channelId = svc.channelId,
            channelLogin = svc.channelLogin,
            useApiCommands = prefs().getBoolean(C.DEBUG_API_COMMANDS, true),
            useApiChatMessages = prefs().getBoolean(C.DEBUG_API_CHAT_MESSAGES, true),
            enableIntegrity = prefs().getBoolean(C.ENABLE_INTEGRITY, false),
        )
        return true
    }

    /** Message box over the player: the system keyboard opens, OK/Enter sends, Voltar cancels. */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Composable
    private fun ComposeDialog(onSend: (String) -> Unit) {
        var text by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000)).focusGroup()
                .pointerInput(Unit) { detectTapGestures { menu = null } },
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.padding(top = 60.dp).width(520.dp).clip(RoundedCornerShape(16.dp))
                    .background(Pulso.Surface)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Enviar mensagem", color = Pulso.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                androidx.compose.foundation.text.BasicTextField(
                    value = text,
                    onValueChange = { if (it.length <= 500) text = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Pulso.TextPrimary, fontSize = 16.sp, fontFamily = PulsoFont),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Pulso.Yellow),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Send,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { onSend(text) }),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(Pulso.SurfaceRaised).padding(14.dp)
                        .focusRequester(focus),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChromeButton("Enviar", true, { onSend(text) }, {})
                    ChromeButton("Cancelar", false, { menu = null }, {})
                }
            }
        }
    }

    @Composable
    private fun LoginDialog(onLogin: () -> Unit, onCancel: () -> Unit) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000)).focusGroup()
                .pointerInput(Unit) { detectTapGestures { onCancel() } }
                .onKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && e.key == Key.Back) { onCancel(); true } else false
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.width(420.dp).clip(RoundedCornerShape(16.dp)).background(Pulso.Surface)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "É necessário fazer login para seguir este canal. Deseja fazer login?",
                    color = Pulso.TextPrimary, fontSize = 16.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChromeButton("Login", true, onLogin, {}, first)
                    ChromeButton("Cancelar", false, onCancel, {})
                }
            }
        }
    }

    private fun qualityLabel(q: VideoQuality): String = when (q.name) {
        VideoQuality.AUTO_QUALITY -> "Automático"
        // "Fonte" is translated on its own; the resolution after it is not text to translate
        VideoQuality.SOURCE_QUALITY -> tr("Fonte") + (q.resolution?.let { " ($it)" } ?: "")
        else -> q.name.orEmpty()
    }

    private fun formatViewers(n: Int): String = PulsoLang.compact(n)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) interaction++
        // Escape / Backspace also leave the player (remotes and keyboards)
        if (event.action == KeyEvent.ACTION_UP &&
            (event.keyCode == KeyEvent.KEYCODE_ESCAPE || (event.keyCode == KeyEvent.KEYCODE_DEL && menu != "compose"))
        ) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private var current: java.lang.ref.WeakReference<PulsoPlayerActivity>? = null
        const val EXTRA_STREAM = "pulso_stream"
        const val EXTRA_VIDEO = "pulso_video"
        private const val EXTRA_MUTED = "pulso_muted"
        const val EXTRA_CLIP = "pulso_clip"
    }
}
