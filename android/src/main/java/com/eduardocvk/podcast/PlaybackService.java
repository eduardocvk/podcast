package com.eduardocvk.podcast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.graphics.Bitmap;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlaybackService extends Service {
    private static final String CHANNEL = "podcast-playback";
    private static final int NOTICE_ID = 350;
    private static final long FIRST_LOAD_TIMEOUT = 12_000, RETRY_LOAD_TIMEOUT = 30_000;
    private static final int PLAY = 1, BACK = 2, FORWARD = 3, CLOSE = 4;
    private static final int SYSTEM_SKIP_SECONDS = 30;
    private static final String SYSTEM_REWIND = "rewind", SYSTEM_FORWARD = "advance";
    private static final AudioAttributes AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private static PlaybackService instance;
    private static Consumer<PlaybackService> pending;
    static volatile String state = "{}";

    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable bufferTimeout = () -> loadFailed("No se pudo cargar el audio a tiempo.", true);
    private final Runnable preloadNext = this::preloadNextEpisode;
    private final Runnable preloadTimeout = this::clearPreload;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private MediaSession session;
    private NotificationManager notices;
    private MediaPlayer player;
    private MediaPlayer preloadedPlayer;
    private JSONObject preloadedEpisode;
    private List<JSONObject> queue;
    private JSONObject episode;
    private int index;
    private int mediaQueueFrom, mediaQueueTo;
    private int phase = PlaybackState.STATE_NONE;
    private float speed = 1;
    private boolean prepared, wantsPlay, seeking, resumeAfterFocus, offline, hasFocus;
    private boolean saveAfterSeek, finished, closing;
    private boolean preloadReady, startedEpisode, retriedLoad;
    private long position, duration, lastSaved, savedPosition;
    private String error = "";
    private String widgetSignature = "";
    private long widgetPosition, widgetDuration;

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { pause(); }
    };

    private final Runnable pulse = new Runnable() {
        @Override public void run() {
            if (phase == PlaybackState.STATE_PLAYING && !seeking) {
                position = player.getCurrentPosition();
                if (SystemClock.elapsedRealtime() - lastSaved >= 5000) remember(false);
                publish();
            }
            timer.postDelayed(this, 1000);
        }
    };

    static boolean validSpeed(float rate) { return rate >= 0.5f && rate <= 2; }

    static void load(Context context, List<JSONObject> queue, int position, float speed) {
        Consumer<PlaybackService> request = service -> service.load(queue, position, speed);
        if (instance != null && !instance.closing) {
            request.accept(instance);
            return;
        }
        pending = request;
        try {
            context.startForegroundService(new Intent(context, PlaybackService.class));
        } catch (IllegalStateException | SecurityException exception) {
            pending = null;
            state = "{\"error\":\"Abre Total Podcast para iniciar la reproducción.\"}";
        }
    }

    static void resumeForBluetooth(Context context) {
        if (pending != null) return;
        PlaybackService service = instance;
        if (service != null && !service.closing && service.episode != null && !service.finished) {
            if (!service.wantsPlay) service.play();
            return;
        }
        PlaybackResume.start(context);
    }

    static void refreshArtwork(String address) {
        PlaybackService service = instance;
        if (service != null && service.episode != null && address.equals(service.episode.optString("artwork"))) {
            service.publishMetadata();
        }
    }

    static void control(Consumer<PlaybackService> action) {
        if (instance != null) action.accept(instance);
    }

    static void close(boolean save) {
        pending = null;
        control(service -> {
            if (save) service.remember(false);
            service.closing = true;
            service.clearPlayer();
            service.clearPreload();
            service.episode = null;
            state = "{}";
            service.stopSelf();
        });
        state = "{}";
    }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AUDIO).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(this::focusChanged, timer).build();
        notices = getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel(CHANNEL, "Reproducción", NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "Podcast");
        if (Build.VERSION.SDK_INT >= 31) {
            session.setMediaButtonBroadcastReceiver(new ComponentName(this, PlaybackButtonReceiver.class));
        } else {
            Intent button = new Intent(Intent.ACTION_MEDIA_BUTTON).setClass(this, PlaybackButtonReceiver.class);
            session.setMediaButtonReceiver(PendingIntent.getBroadcast(this, 0, button, PendingIntent.FLAG_UPDATE_CURRENT));
        }
        session.setSessionActivity(openApp());
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { close(true); }
            @Override public void onSeekTo(long millis) { seek(millis); }
            @Override public void onRewind() { skip(-15); }
            @Override public void onFastForward() { skip(30); }
            @Override public void onSkipToNext() { playQueueItem(index + 1); }
            @Override public void onSkipToPrevious() {
                if (index > 0) playQueueItem(index - 1);
                else seek(0);
            }
            @Override public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (key == null) return super.onMediaButtonEvent(intent);
                int code = key.getKeyCode();
                if (code != KeyEvent.KEYCODE_MEDIA_NEXT && code != KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                    return super.onMediaButtonEvent(intent);
                }
                // Handle hardware keys directly so the visible system slots can show time skips.
                if (key.getAction() == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0) {
                    if (code == KeyEvent.KEYCODE_MEDIA_NEXT) onSkipToNext();
                    else onSkipToPrevious();
                }
                return true;
            }
            @Override public void onSkipToQueueItem(long id) {
                if (id >= mediaQueueFrom && id < mediaQueueTo) playQueueItem((int) id);
            }
            @Override public void onCustomAction(String action, Bundle extras) {
                if (SYSTEM_REWIND.equals(action)) skip(-SYSTEM_SKIP_SECONDS);
                else if (SYSTEM_FORWARD.equals(action)) skip(SYSTEM_SKIP_SECONDS);
            }
        }, timer);
        session.setActive(true);
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(unplugged, filter);
        timer.post(pulse);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Consumer<PlaybackService> request = pending;
        pending = null;
        if (request != null) request.accept(this);
        else if (episode == null) {
            // Fulfill a foreground start that was cancelled before this callback ran.
            startForeground(NOTICE_ID, notification());
            stopSelf(startId);
        } else if (intent != null) {
            switch (intent.getIntExtra("control", 0)) {
                case PLAY: toggle(); break;
                case BACK: skip(-SYSTEM_SKIP_SECONDS); break;
                case FORWARD: skip(SYSTEM_SKIP_SECONDS); break;
                case CLOSE: close(true); break;
                default: break;
            }
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private void load(List<JSONObject> episodes, int start, float rate) {
        closing = false;
        remember(false);
        queue = episodes;
        index = start;
        speed = rate;
        mediaQueueFrom = mediaQueueTo = 0;
        PlaybackResume.queue(this, queue, index, speed);
        prepareEpisode(queue.get(index));
    }

    private void playQueueItem(int target) {
        if (queue == null || target < 0 || target >= queue.size()) return;
        if (target == index) { play(); return; }
        remember(false);
        index = target;
        prepareEpisode(queue.get(index));
    }

    private void publishQueue() {
        if (index >= mediaQueueFrom && index < mediaQueueTo) return;
        mediaQueueFrom = Math.max(0, index - 25);
        mediaQueueTo = Math.min(queue.size(), mediaQueueFrom + 100);
        List<MediaSession.QueueItem> items = new ArrayList<>();
        for (int i = mediaQueueFrom; i < mediaQueueTo; i++) {
            JSONObject item = queue.get(i);
            MediaDescription description = new MediaDescription.Builder().setMediaId(item.optString("key"))
                    .setTitle(item.optString("title")).setSubtitle(item.optString("podcast")).build();
            items.add(new MediaSession.QueueItem(description, i));
        }
        session.setQueueTitle("Cola de Total Podcast");
        session.setQueue(items);
    }

    private void publishMetadata() {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, episode.optString("key"))
                .putString(MediaMetadata.METADATA_KEY_TITLE, episode.optString("title"))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, episode.optString("podcast"))
                .putString(MediaMetadata.METADATA_KEY_ALBUM, episode.optString("podcast"))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
        Bitmap artwork = WidgetArtwork.get(this, episode.optString("artwork"));
        if (artwork != null) {
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ART, artwork)
                    .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork);
        }
        session.setMetadata(metadata.build());
    }

    private void prepareEpisode(JSONObject item) {
        clearPlayer();
        episode = item;
        position = Math.max(0, Math.round(item.optDouble("resume", 0) * 1000));
        savedPosition = position;
        duration = 0;
        error = "";
        finished = false;
        wantsPlay = true;
        startedEpisode = false;
        retriedLoad = false;
        File local = EpisodeDownloads.get(this).readyFile(item.optString("download"));
        offline = local != null || LocalAudio.isLocal(item.optString("audio"));
        boolean usePreload = !offline && preloadedEpisode != null
                && item.optString("key").equals(preloadedEpisode.optString("key"))
                && item.optString("audio").equals(preloadedEpisode.optString("audio"));
        MediaPlayer warmPlayer = usePreload ? preloadedPlayer : null;
        boolean warmReady = usePreload && preloadReady;
        if (usePreload) preloadedPlayer = null;
        clearPreload();
        PlaybackResume.position(this, index, position, false);
        setPhase(PlaybackState.STATE_BUFFERING);
        publishQueue();
        publishMetadata();
        if (warmPlayer == null) {
            openAudio(local);
        } else {
            player = warmPlayer;
            timer.postDelayed(bufferTimeout, FIRST_LOAD_TIMEOUT);
            if (warmReady) ready(warmPlayer);
        }
    }

    private static String httpsAudio(JSONObject item) {
        try {
            URI remote = URI.create(item.optString("audio"));
            if ("https".equalsIgnoreCase(remote.getScheme()) && remote.getHost() != null && remote.getRawUserInfo() == null) {
                return remote.toString();
            }
        } catch (IllegalArgumentException ignored) { }
        return null;
    }

    private void openAudio(File local) {
        String audioUrl = episode.optString("audio");
        boolean localDocument = LocalAudio.isLocal(audioUrl);
        String remote = offline ? null : httpsAudio(episode);
        if (!offline && remote == null) {
            fail("El editor debe ofrecer el audio por HTTPS.");
            return;
        }
        try {
            MediaPlayer candidate = new MediaPlayer();
            player = candidate;
            configurePlayer(candidate);
            if (localDocument) {
                android.net.Uri uri = LocalAudio.resolve(this, audioUrl);
                if (uri == null) {
                    fail("Vuelve a añadir el archivo desde la playlist.");
                    return;
                }
                candidate.setDataSource(this, uri);
            } else if (local != null) {
                try (FileInputStream input = new FileInputStream(local)) { candidate.setDataSource(input.getFD()); }
            } else {
                candidate.setDataSource(remote);
            }
            candidate.prepareAsync();
            timer.postDelayed(bufferTimeout, !offline && !retriedLoad ? FIRST_LOAD_TIMEOUT : RETRY_LOAD_TIMEOUT);
        } catch (IOException | RuntimeException exception) {
            loadFailed(localDocument ? "No se pudo abrir el archivo. Comprueba que sigue disponible."
                    : "No se pudo abrir el audio de este episodio.", true);
        }
    }

    private void configurePlayer(MediaPlayer candidate) {
        candidate.setAudioAttributes(AUDIO);
        candidate.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        candidate.setOnPreparedListener(source -> {
            if (source == preloadedPlayer) {
                preloadReady = true;
                timer.removeCallbacks(preloadTimeout);
            } else ready(source);
        });
        candidate.setOnSeekCompleteListener(this::seekFinished);
        candidate.setOnCompletionListener(this::completed);
        candidate.setOnErrorListener((source, what, extra) -> {
            if (source == preloadedPlayer) clearPreload();
            else if (source == player) loadFailed("No se pudo cargar el audio de este episodio.",
                    extra != MediaPlayer.MEDIA_ERROR_UNSUPPORTED && extra != MediaPlayer.MEDIA_ERROR_MALFORMED);
            return true;
        });
    }

    private void preloadNextEpisode() {
        if (phase != PlaybackState.STATE_PLAYING || preloadedPlayer != null || index + 1 >= queue.size()) return;
        JSONObject next = queue.get(index + 1);
        String remote = httpsAudio(next);
        if (remote == null || EpisodeDownloads.get(this).readyFile(next.optString("download")) != null) return;
        try {
            preloadedPlayer = new MediaPlayer();
            preloadedEpisode = next;
            configurePlayer(preloadedPlayer);
            preloadedPlayer.setDataSource(remote);
            preloadedPlayer.prepareAsync();
            timer.postDelayed(preloadTimeout, FIRST_LOAD_TIMEOUT);
        } catch (IOException | RuntimeException exception) {
            clearPreload();
        }
    }

    private void clearPreload() {
        timer.removeCallbacks(preloadNext);
        timer.removeCallbacks(preloadTimeout);
        if (preloadedPlayer != null) preloadedPlayer.release();
        preloadedPlayer = null;
        preloadedEpisode = null;
        preloadReady = false;
    }

    private void loadFailed(String message, boolean retryable) {
        if (retryable && !offline && !startedEpisode && !retriedLoad && wantsPlay) {
            retriedLoad = true;
            clearPlayer();
            if (phase != PlaybackState.STATE_BUFFERING) setPhase(PlaybackState.STATE_BUFFERING);
            openAudio(null);
        } else fail(message);
    }

    private void ready(MediaPlayer source) {
        if (source != player) return;
        prepared = true;
        duration = Math.max(0, source.getDuration());
        publishMetadata();
        if (duration > 0 && position < duration - 1000 && position > 0) {
            seeking = true;
            try { source.seekTo(position, MediaPlayer.SEEK_CLOSEST); }
            catch (RuntimeException exception) { loadFailed("No se pudo retomar el audio.", true); }
        } else {
            timer.removeCallbacks(bufferTimeout);
            position = 0;
            savedPosition = 0;
            PlaybackResume.position(this, index, 0, false);
            if (wantsPlay) play();
            else setPhase(PlaybackState.STATE_PAUSED);
        }
    }

    private void seekFinished(MediaPlayer source) {
        if (source != player) return;
        timer.removeCallbacks(bufferTimeout);
        seeking = false;
        position = source.getCurrentPosition();
        if (saveAfterSeek) remember(false);
        saveAfterSeek = false;
        if (wantsPlay && phase != PlaybackState.STATE_PLAYING) play();
        else publish();
    }

    void toggle() {
        if (phase == PlaybackState.STATE_PLAYING || wantsPlay) pause();
        else play();
    }

    private void play() {
        if (episode == null) return;
        if (finished || phase == PlaybackState.STATE_ERROR) {
            double retry = finished ? 0 : position / 1000.0;
            try { episode.put("resume", retry); } catch (JSONException ignored) { }
            prepareEpisode(episode);
            return;
        }
        wantsPlay = true;
        if (!prepared || seeking) {
            setPhase(PlaybackState.STATE_BUFFERING);
            return;
        }
        if (!hasFocus) hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!hasFocus) {
            error = "Otro audio está usando el dispositivo.";
            pause();
            return;
        }
        try {
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
            player.start();
            startedEpisode = true;
            error = "";
            setPhase(PlaybackState.STATE_PLAYING);
            timer.removeCallbacks(preloadNext);
            timer.postDelayed(preloadNext, 2_000);
        } catch (RuntimeException exception) {
            loadFailed("No se pudo iniciar el audio.", true);
        }
    }

    private void pause() {
        pause(false);
    }

    private void pause(boolean temporary) {
        if (episode == null || finished || phase == PlaybackState.STATE_ERROR) return;
        resumeAfterFocus = temporary && (wantsPlay || resumeAfterFocus);
        wantsPlay = false;
        clearPreload();
        if (prepared && phase == PlaybackState.STATE_PLAYING) player.pause();
        remember(false);
        if (!temporary) abandonFocus();
        setPhase(PlaybackState.STATE_PAUSED);
    }

    private void focusChanged(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN && resumeAfterFocus) {
            resumeAfterFocus = false;
            play();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) pause();
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) pause(true);
    }

    void skip(int seconds) { seek(position + seconds * 1000L); }

    void seek(long millis) {
        if (!prepared || duration <= 0) return;
        finished = false;
        position = Math.min(duration, Math.max(0, millis));
        seeking = true;
        saveAfterSeek = true;
        player.seekTo(position, MediaPlayer.SEEK_CLOSEST);
        publish();
    }

    void setSpeed(float rate) {
        speed = rate;
        PlaybackResume.speed(this, rate);
        if (phase == PlaybackState.STATE_PLAYING) {
            try { player.setPlaybackParams(player.getPlaybackParams().setSpeed(rate)); }
            catch (RuntimeException exception) { fail("No se pudo cambiar la velocidad."); return; }
        }
        publish();
    }

    private void completed(MediaPlayer source) {
        if (source != player) return;
        remember(true);
        String key = episode.optString("key");
        WidgetBridge.removeFinished(this, episode.optString("playlistId"), key);
        clearPlayer();
        EpisodeDownloads.get(this).removeFinishedEpisode(key);
        if (index + 1 < queue.size()) {
            prepareEpisode(queue.get(++index));
            return;
        }
        clearPreload();
        position = duration;
        offline = false;
        finished = true;
        wantsPlay = false;
        abandonFocus();
        setPhase(PlaybackState.STATE_STOPPED);
    }

    private void remember(boolean complete) {
        if (episode == null || !prepared || finished || (!complete && seeking)) return;
        position = player.getCurrentPosition();
        lastSaved = SystemClock.elapsedRealtime();
        if (!complete && position == savedPosition) return;
        savedPosition = position;
        try { episode.put("resume", complete ? 0 : position / 1000.0); } catch (JSONException ignored) { }
        PlaybackResume.position(this, index, position, complete);
        PlaybackBridge.remember(this, episode, complete ? 0 : position, complete);
    }

    private void fail(String message) {
        clearPlayer();
        clearPreload();
        abandonFocus();
        wantsPlay = false;
        error = message;
        setPhase(PlaybackState.STATE_ERROR);
    }

    private void clearPlayer() {
        timer.removeCallbacks(bufferTimeout);
        if (player != null) player.release();
        player = null;
        prepared = false;
        seeking = false;
        saveAfterSeek = false;
    }

    private void abandonFocus() {
        resumeAfterFocus = false;
        if (hasFocus) audio.abandonAudioFocusRequest(focus);
        hasFocus = false;
    }

    private void setPhase(int next) {
        phase = next;
        publish();
        startForeground(NOTICE_ID, notification());
    }

    private void publish() {
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE |
                PlaybackState.ACTION_STOP | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_FAST_FORWARD;
        if (duration > 0) actions |= PlaybackState.ACTION_SEEK_TO;
        if (queue != null && episode != null) actions |= PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM;
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
                .setActiveQueueItemId(episode == null ? MediaSession.QueueItem.UNKNOWN_ID : index)
                .addCustomAction(SYSTEM_REWIND, getString(R.string.system_rewind_30), R.drawable.ic_rewind_30)
                .addCustomAction(SYSTEM_FORWARD, getString(R.string.system_forward_30), R.drawable.ic_forward_30)
                .setState(phase, position, phase == PlaybackState.STATE_PLAYING ? speed : 0).build());
        try {
            state = new JSONObject().put("episode", episode).put("position", position / 1000.0)
                    .put("duration", duration / 1000.0).put("playing", phase == PlaybackState.STATE_PLAYING || wantsPlay)
                    .put("loading", phase == PlaybackState.STATE_BUFFERING).put("offline", offline)
                    .put("speed", speed).put("error", error).toString();
        } catch (JSONException ignored) { }
        String signature = (episode == null ? "" : episode.optString("key") + episode.optString("title") + episode.optString("podcast")) + ":" + (phase == PlaybackState.STATE_PLAYING || wantsPlay);
        if (!signature.equals(widgetSignature)) {
            widgetSignature = signature;
            PlayerWidget.refresh(this);
            PlaylistWidget.refresh(this);
        } else if (position != widgetPosition || duration != widgetDuration) {
            PlayerWidget.refreshProgress(this, position, duration);
            // Refresh the collection less often than the standalone player widget.
            if (duration != widgetDuration || seeking || position / 5000 != widgetPosition / 5000) {
                PlaylistWidget.refreshProgress(this);
            }
        }
        widgetPosition = position;
        widgetDuration = duration;
    }

    private PendingIntent openApp() {
        Intent intent = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action action(int icon, String label, int command) {
        Intent intent = new Intent(this, PlaybackService.class).putExtra("control", command);
        PendingIntent target = PendingIntent.getService(this, command, intent, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(icon, label, target).build();
    }

    private Notification notification() {
        boolean playing = phase == PlaybackState.STATE_PLAYING || wantsPlay;
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(episode == null ? "Podcast" : episode.optString("title"))
                .setContentText(episode == null ? "" : episode.optString("podcast"))
                .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(openApp()).setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(playing)
                .addAction(action(R.drawable.ic_rewind_30, getString(R.string.system_rewind_30), BACK))
                .addAction(action(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? "Pausar" : "Reproducir", PLAY))
                .addAction(action(R.drawable.ic_forward_30, getString(R.string.system_forward_30), FORWARD))
                .setDeleteIntent(PendingIntent.getService(this, CLOSE, new Intent(this, PlaybackService.class).putExtra("control", CLOSE), PendingIntent.FLAG_IMMUTABLE))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    @Override public void onDestroy() {
        remember(false);
        timer.removeCallbacksAndMessages(null);
        clearPlayer();
        clearPreload();
        abandonFocus();
        unregisterReceiver(unplugged);
        session.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        instance = null;
        state = "{}";
        PlayerWidget.refresh(this);
        PlaylistWidget.refresh(this);
        super.onDestroy();
    }
}

