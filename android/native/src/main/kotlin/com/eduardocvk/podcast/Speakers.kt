package com.eduardocvk.podcast

import android.content.Context
import android.net.Uri
import android.view.ContextThemeWrapper
import com.google.android.gms.cast.framework.media.CastMediaOptions
import androidx.annotation.Keep
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import androidx.mediarouter.media.MediaRouter
import androidx.mediarouter.media.MediaRouterParams
import android.os.Build
import com.google.android.gms.cast.*
import com.google.android.gms.cast.framework.*
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import org.json.JSONObject
import java.util.concurrent.Executors

@Keep
class PodcastCastOptions : OptionsProvider {
    override fun getCastOptions(context: Context) = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setCastMediaOptions(CastMediaOptions.Builder().setMediaSessionEnabled(false).build()) // PlaybackService owns the notification and media session.
        .setStopReceiverApplicationWhenEndingSession(false)
        .setSessionTransferEnabled(true)
        .build()
    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

@Composable
internal fun SpeakerButton(episode: Ep?, dark: Boolean) {
    if (!Speakers.ready || (Speakers.name == null && episode != null && (episode.local || !episode.audio.startsWith("https://")))) return
    key(dark) {
        var castButton by remember { mutableStateOf<MediaRouteButton?>(null) }
        GroupButton(castButton)
        AndroidView(factory = { context ->
            val theme = if (dark) androidx.appcompat.R.style.Theme_AppCompat
                else androidx.appcompat.R.style.Theme_AppCompat_Light
            object : MediaRouteButton(ContextThemeWrapper(context, theme)) {
                override fun showDialog(): Boolean {
                    if (Speakers.name == null) Speakers.monitorNext = episode == null
                    return super.showDialog()
                }
            }.apply {
                CastButtonFactory.setUpMediaRouteButton(context.applicationContext, this)
                castButton = this
                contentDescription = "Enviar a un altavoz o grupo de Google Home"
            }
        }, modifier = Modifier.size(48.dp))
    }
}

internal fun groupParams(previous: MediaRouterParams?, sdk: Int): MediaRouterParams {
    val builder = previous?.let { MediaRouterParams.Builder(it) } ?: MediaRouterParams.Builder()
    return builder.setMediaTransferReceiverEnabled(true)
        .setDialogType(MediaRouterParams.DIALOG_TYPE_DYNAMIC_GROUP)
        .setOutputSwitcherEnabled(sdk >= 33).build()
}

internal fun useRemoteControls(explicit: Boolean, resumed: Boolean, sender: String?, playing: Boolean, statusKnown: Boolean = true) =
    !statusKnown || explicit || resumed || sender == "total-podcast-web" || playing

// Keep the normal Cast button for the first connection and for disconnecting.
// The second button opens Android's output switcher or AndroidX's group dialog.
@Composable private fun GroupButton(button: MediaRouteButton?) {
    if (Speakers.name == null) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val u = ui
    Tool(androidx.compose.material.icons.Icons.Rounded.SpeakerGroup,"Añadir o quitar altavoces") {
        val router = MediaRouter.getInstance(context)
        val before = router.routerParams
        try {
            router.routerParams = groupParams(before, Build.VERSION.SDK_INT)
            if (button?.showDialog() != true) u.s.message = "Abre Cast para elegir un altavoz."
        } catch (_: IllegalStateException) {
            u.s.message = "No se pudo abrir la salida de audio."
        } finally {
            router.routerParams = before
        }
    }
}

// One listener for the process so screen rotation and leaving the player don't stop Cast.
internal object Speakers : SessionManagerListener<CastSession> {
    var name by mutableStateOf<String?>(null)
        private set
    var ready by mutableStateOf(false)
        private set
    private lateinit var appContext: Context
    private var starting = false
    private var session: CastSession? = null
    var monitorNext = false
    var monitoring by mutableStateOf(false)
        private set
    var remoteTitle by mutableStateOf("")
        private set
    var playing by mutableStateOf(false)
        private set
    private var manager: SessionManager? = null
    private val deviceListener = object : Cast.Listener() {
        override fun onDeviceNameChanged() { name = session?.castDevice?.friendlyName ?: "Google Cast" }
    }
    private val status = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val client = session?.remoteMediaClient ?: return
            playing = client.isPlaying
            remoteTitle = client.mediaInfo?.metadata?.getString(MediaMetadata.KEY_TITLE).orEmpty()
        }
    }
    fun toggleRemote() {
        val client = session?.remoteMediaClient ?: return
        if (client.isPlaying) client.pause() else client.play()
    }
    fun skipRemote(seconds: Int) {
        val client = session?.remoteMediaClient ?: return
        val at = (client.approximateStreamPosition + seconds * 1000L).coerceIn(0L,
            client.streamDuration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        client.seek(MediaSeekOptions.Builder().setPosition(at).build())
    }
    fun leave() { manager?.endCurrentSession(false) }
    private val executor = Executors.newSingleThreadExecutor()

    fun initialize(context: Context) {
        if (starting || ready) return
        appContext = context.applicationContext
        starting = true
        runCatching {
            CastContext.getSharedInstance(context, executor).addOnCompleteListener { result ->
                starting = false
                if (result.isSuccessful) {
                    val manager = result.result.sessionManager
                    this.manager = manager
                    manager.addSessionManagerListener(this, CastSession::class.java)
                    ready = true
                    manager.currentCastSession?.takeIf { it.isConnected }?.let { connect(it,true) }
                }
            }
        }.onFailure { starting = false }
    }

    private fun connect(value: CastSession, resumed: Boolean = false) {
        if (value === session) return
        val client = value.remoteMediaClient ?: return
        val monitor = monitorNext
        monitorNext = false
        session = value
        name = value.castDevice?.friendlyName ?: "Google Cast"
        value.addCastListener(deviceListener)
        client.registerCallback(status)
        // Check for a running Web Sender before issuing any LOAD command.
        client.requestStatus().setResultCallback { result ->
            if (session !== value) return@setResultCallback
            status.onStatusUpdated()
            monitoring = useRemoteControls(monitor,resumed,
                client.mediaInfo?.customData?.optString("sender"), client.isPlaying || client.isPaused || client.isBuffering, result.status.isSuccess)
            if (!result.status.isSuccess) Store.get(appContext).message = "No se pudo consultar el altavoz. Solo se ha activado el mando."
            if (!monitoring) PlaybackService.route { item, events -> SpeakerPlayer(client, item, events) }
        }
    }
    private fun disconnect(value: CastSession) {
        if (value !== session) return
        value.removeCastListener(deviceListener)
        value.remoteMediaClient?.unregisterCallback(status)
        session = null
        monitoring = false
        playing = false
        remoteTitle = ""
        name = null
        PlaybackService.route(null)
    }
    override fun onSessionStarted(s: CastSession, id: String) = connect(s)
    override fun onSessionResumed(s: CastSession, suspended: Boolean) = connect(s,true)
    override fun onSessionEnded(s: CastSession, error: Int) = disconnect(s)
    override fun onSessionResumeFailed(s: CastSession, error: Int) = disconnect(s)
    override fun onSessionStarting(s: CastSession) {}
    override fun onSessionEnding(s: CastSession) {}
    override fun onSessionStartFailed(s: CastSession, error: Int) { monitorNext = false }
    override fun onSessionResuming(s: CastSession, id: String) {}
    override fun onSessionSuspended(s: CastSession, reason: Int) {}
}

internal fun castMime(item: JSONObject): String {
    val type = item.str("mime").substringBefore(';').trim().lowercase()
    if (type.startsWith("audio/")) return type
    return when (Uri.parse(item.str("audio")).lastPathSegment?.substringAfterLast('.')?.lowercase()) {
        "m4a", "mp4" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        else -> "audio/mpeg"
    }
}

private class SpeakerPlayer(
    val client: RemoteMediaClient, val item: JSONObject, val events: EpisodePlayer.Listener
) : RemoteMediaClient.Callback(), EpisodePlayer {
    private var released = false
    private var loaded = false
    private var last = 0L
    private var seekId = 0
    private var pending: Boolean? = null
    private var rate = 1f
    private fun matches() = client.mediaInfo?.contentId == item.str("audio")
    override fun prepare(uri: Uri) {
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(MediaMetadata.KEY_TITLE, item.str("title"))
            putString(MediaMetadata.KEY_ARTIST, item.str("podcast"))
            val art = item.str("artwork")
            if (http(art) && art.startsWith("https://")) addImage(WebImage(Uri.parse(art)))
        }
        val media = MediaInfo.Builder(uri.toString()).setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(castMime(item)).setMetadata(meta)
        val duration = item.optLong("duration")
        if (duration > 0) media.setStreamDuration(duration * 1000)
        client.registerCallback(this)
        // The service seeks to the saved position before allowing audio to start.
        val request = MediaLoadRequestData.Builder().setMediaInfo(media.build()).setAutoplay(false).build()
        client.load(request).setResultCallback { result ->
            if (!released) {
                if (result.status.isSuccess) {
                    loaded = true
                    events.prepared(this)
                } else events.failed(this, false)
            }
        }
    }
    override fun onStatusUpdated() {
        if (!loaded || released) return
        val status = client.mediaStatus ?: return
        if (!matches()) {
            if (status.mediaInfo != null) events.failed(this, false)
            return
        }
        when (status.playerState) {
            MediaStatus.PLAYER_STATE_IDLE -> when (status.idleReason) {
                MediaStatus.IDLE_REASON_FINISHED -> events.ended(this)
                MediaStatus.IDLE_REASON_ERROR, MediaStatus.IDLE_REASON_CANCELED,
                MediaStatus.IDLE_REASON_INTERRUPTED -> events.failed(this, false)
            }
            MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.PLAYER_STATE_PAUSED -> {
                val playing = status.playerState == MediaStatus.PLAYER_STATE_PLAYING
                if (pending != null && pending != playing) return
                pending = null
                PlaybackService.remoteState(this, playing)
            }
        }
    }
    private fun transport(play: Boolean) {
        pending = play
        val command = if (play) client.play() else client.pause()
        command.setResultCallback { result ->
            if (!released && pending == play) {
                pending = null
                if (!result.status.isSuccess) events.failed(this, false)
            }
        }
    }
    override fun start() = transport(true)
    override fun pause() = transport(false)
    override fun seekTo(position: Long) {
        val id = ++seekId
        client.seek(MediaSeekOptions.Builder().setPosition(position).build()).setResultCallback { result ->
            if (!released && id == seekId) {
                if (result.status.isSuccess) {
                    last = position
                    events.sought(this)
                } else events.failed(this, false)
            }
        }
    }
    override fun getCurrentPosition(): Long {
        if (matches() && client.playerState != MediaStatus.PLAYER_STATE_IDLE) {
            client.approximateStreamPosition.takeIf { it >= 0 }?.let { last = it }
        }
        return last
    }
    override fun getDuration() = client.streamDuration.takeIf { it > 0 } ?: (item.optLong("duration") * 1000)
    override fun applyRate(value: Float): Float {
        if (rate != value) {
            rate = value
            client.setPlaybackRate(value.toDouble())
        }
        return rate
    }
    override fun release() {
        released = true
        client.unregisterCallback(this)
        // The framework may already have torn down the channel when the session ends.
        if (matches() && client.playerState != MediaStatus.PLAYER_STATE_IDLE) runCatching { client.stop() }
    }
}
