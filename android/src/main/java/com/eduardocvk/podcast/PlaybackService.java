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
import android.net.Uri;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.io.File;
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
    private static final int SYSTEM_SKIP_SECONDS = TransportPress.SKIP_SECONDS;
    private static final String SYSTEM_REWIND = "rewind", SYSTEM_FORWARD = "advance";
    private static final AudioAttributes AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private static PlaybackService instance;
    // Installed by Native only. A speaker group is one remote output.
    interface Output {
        EpisodePlayer create(JSONObject item, EpisodePlayer.Listener listener);
    }
    private static Output output;

    static void route(Output next) {
        if (output == next) return;
        output = next;
        PlaybackService s = widgetSession();
        if (s == null || s.finished) return;
        boolean resume = next != null && s.wantsPlay;
        s.remember(false);
        s.clearPreload();
        s.clearPlayer();
        s.abandonFocus();
        s.wantsPlay = resume;
        s.retriedLoad = false;
        s.startedEpisode = false;
        s.error = "";
        Uri local = next == null ? s.downloadedAudio(s.episode) : null;
        s.offline = local != null || LocalAudio.isLocal(s.episode.optString("audio"));
        s.setPhase(PlaybackState.STATE_BUFFERING);
        s.openAudio(local);
    }

    static void remoteState(EpisodePlayer source, boolean playing) {
        PlaybackService s = widgetSession();
        if (s == null || s.player != source || !s.prepared || s.seeking || s.wantsPlay == playing) return;
        s.wantsPlay = playing;
        s.remember(false);
        s.setPhase(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
    }
    private static Consumer<PlaybackService> pending;
    static volatile String state = "{}";

    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable bufferTimeout = () -> loadFailed("No se pudo cargar el audio a tiempo.", true);
    private final Runnable preloadNext = this::preloadNextEpisode;
    private final Runnable preloadTimeout = this::clearPreload;
    private final TransportPress transport = new TransportPress();
    private final Runnable missingKeyUp = () -> handleTransport(transport.timeout());
    private AudioManager audio;
    private AudioFocusRequest focus;
    private MediaSession session;
    private FloatingPlayer floating;
    private NotificationManager notices;
    private long loadStarted;
    private EpisodePlayer player;
    private EpisodePlayer preloadedPlayer;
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
    private long sampleAt, samplePosition, playedMillis, audioMillis;

    private void beginSample() {
        sampleAt = SystemClock.elapsedRealtime();
        samplePosition = position;
    }

    private void sample(long current, boolean flush, boolean complete) {
        long now = SystemClock.elapsedRealtime();
        if (sampleAt != 0 && !seeking && phase == PlaybackState.STATE_PLAYING) {
            long delta = Math.max(0, current - samplePosition);
            long elapsed = now - sampleAt;
            // Do not count buffering, pauses or discontinuities as listening.
            if (delta <= elapsed * speed + 500) {
                playedMillis += Math.min(elapsed, Math.round(delta / speed));
                audioMillis += delta;
            }
        }
        sampleAt = now;
        samplePosition = current;
        if (flush || playedMillis >= 15000 || complete) {
            ListeningLog.get(this).add(episode, playedMillis, audioMillis, complete);
            playedMillis = audioMillis = 0;
        }
    }

    private long position, duration, lastSaved, savedPosition;
    private String error = "";
    private String widgetSignature = "";
    private float widgetSpeed;
    private long widgetPosition, widgetDuration;

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { pause(); }
    };

    private final Runnable pulse = new Runnable() {
        @Override public void run() {
            if (phase == PlaybackState.STATE_PLAYING && !seeking) {
                position = player.getCurrentPosition();
                sample(position, false, false);
                if (SystemClock.elapsedRealtime() - lastSaved >= 5000) remember(false);
                publish();
            }
            if (phase == PlaybackState.STATE_PLAYING) timer.postDelayed(this, 1000);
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

    static void showFloating(Context context) {
        PlaybackService service = instance;
        if (service == null || service.closing || service.episode == null) {
            android.widget.Toast.makeText(context, "Abre primero un episodio.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (service.floating == null) service.floating = FloatingPlayer.create(service);
        if (service.floating.show()) {
            service.publishMetadata();
            service.floating.playing(service.phase == PlaybackState.STATE_PLAYING || service.wantsPlay);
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
            @Override public void onRewind() { skip(-SYSTEM_SKIP_SECONDS); }
            @Override public void onFastForward() { skip(SYSTEM_SKIP_SECONDS); }
            @Override public void onSkipToNext() { onFastForward(); }
            @Override public void onSkipToPrevious() { onRewind(); }
            @Override public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (key == null) return super.onMediaButtonEvent(intent);
                int code = key.getKeyCode();
                boolean ahead = code == KeyEvent.KEYCODE_MEDIA_NEXT || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
                if (!ahead && code != KeyEvent.KEYCODE_MEDIA_PREVIOUS && code != KeyEvent.KEYCODE_MEDIA_REWIND) {
                    return super.onMediaButtonEvent(intent);
                }
                if (key.getAction() == KeyEvent.ACTION_DOWN) {
                    handleTransport(transport.down(code, ahead, key.getEventTime(),
                            key.getRepeatCount() > 0, key.isLongPress()));
                } else if (key.getAction() == KeyEvent.ACTION_UP) {
                    handleTransport(transport.up(code, key.getEventTime(), key.isCanceled()));
                }
                // A missing UP is not evidence that the user held the button.
                timer.removeCallbacks(missingKeyUp);
                if (transport.pending()) timer.postDelayed(missingKeyUp, 2500);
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
        prepareEpisode(queue.get(index), rate);
    }

    private void handleTransport(TransportPress.Action action) {
        switch (action) {
            case BACK: skip(-SYSTEM_SKIP_SECONDS); break;
            case FORWARD: skip(SYSTEM_SKIP_SECONDS); break;
            case PREVIOUS: playQueueItem(index - 1); break;
            case NEXT: playQueueItem(index + 1); break;
            default: break;
        }
    }

    // Widget panels run on the same main looper as the session.
    static PlaybackService widgetSession() {
        return instance != null && instance.episode != null && !instance.closing ? instance : null;
    }

    // Native can edit the playlist while the current player keeps its buffer and position.
    void reviseQueue(List<JSONObject> entries, int current) {
        if (episode == null || finished || current < 0 || current >= entries.size()) return;
        JSONObject replacement = entries.get(current);
        if (!episode.optString("key").equals(replacement.optString("key"))) return;
        clearPreload();
        queue = new ArrayList<>(entries);
        index = current;
        episode = replacement;
        try { episode.put("resume", position / 1000.0); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        PlaybackResume.queue(this, queue, index, speed);
        mediaQueueFrom = mediaQueueTo = 0;
        publishQueue();
        publish();
        if (phase == PlaybackState.STATE_PLAYING) timer.postDelayed(preloadNext, 250);
    }

    int queueIndex() { return index; }
    List<JSONObject> widgetQueue() { return java.util.Collections.unmodifiableList(queue); }
    float currentSpeed() { return speed; }
    boolean isPlaying() { return phase == PlaybackState.STATE_PLAYING || wantsPlay; }

    void selectFromWidget(int target, JSONObject expected) {
        if (queue == null || target < 0 || target >= queue.size() || queue.get(target) != expected) return;
        if (target == index) toggle();
        else playQueueItem(target);
    }

    private JSONObject nextEpisode() {
        return episode != null && queue != null && index + 1 < queue.size() ? queue.get(index + 1) : null;
    }

    void playNextIfCurrent(String key) {
        JSONObject next = nextEpisode();
        if (next != null && next.optString("key").equals(key)) playQueueItem(index + 1);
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
        if (floating != null) floating.artwork(artwork, episode.optString("title"));
        if (artwork != null) {
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ART, artwork)
                    .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork);
        }
        session.setMetadata(metadata.build());
    }

    private void prepareEpisode(JSONObject item) {
        prepareEpisode(item, PlaybackResume.defaultRate(this, item));
    }

    private void prepareEpisode(JSONObject item, float rate) {
        loadStarted = SystemClock.elapsedRealtime();
        speed = rate;
        PlaybackResume.speed(this, speed);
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
        Uri local = output == null ? downloadedAudio(item) : null;
        offline = local != null || LocalAudio.isLocal(item.optString("audio"));
        boolean usePreload = !offline && preloadedEpisode != null && PlayerFactory.accepts(this, preloadedPlayer)
                && item.optString("key").equals(preloadedEpisode.optString("key"))
                && item.optString("audio").equals(preloadedEpisode.optString("audio"));
        EpisodePlayer warmPlayer = usePreload ? preloadedPlayer : null;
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
            if (player instanceof EpisodePlayer.Probe) ((EpisodePlayer.Probe) player).selected(loadStarted, false, true, false);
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

    private Uri downloadedAudio(JSONObject item) {
        String id = item.optString("download");
        File local = EpisodeDownloads.get(this).readyFile(id);
        return local == null ? SharedEpisodes.available(this, id) : Uri.fromFile(local);
    }

    private void openAudio(Uri local) {
        if (output != null) {
            String url = httpsAudio(episode);
            if (url == null || LocalAudio.isLocal(url)) {
                fail("Este archivo solo se puede escuchar en el móvil. Desconecta Cast.");
                return;
            }
            try {
                player = output.create(episode, events);
                timer.postDelayed(bufferTimeout, RETRY_LOAD_TIMEOUT);
                player.prepare(Uri.parse(url));
            } catch (IOException | RuntimeException error) {
                fail("No se pudo enviar el episodio al altavoz.");
            }
            return;
        }
        String audioUrl = episode.optString("audio");
        boolean localDocument = LocalAudio.isLocal(audioUrl);
        String remote = offline ? null : httpsAudio(episode);
        if (!offline && remote == null) {
            fail("El editor debe ofrecer el audio por HTTPS.");
            return;
        }
        try {
            Uri uri = localDocument ? LocalAudio.resolve(this, audioUrl)
                    : local != null ? local : Uri.parse(remote);
            if (uri == null) {
                fail("Vuelve a añadir el archivo desde la playlist.");
                return;
            }
            player = PlayerFactory.create(this, AUDIO, events);
            if (player instanceof EpisodePlayer.Probe) ((EpisodePlayer.Probe) player).selected(loadStarted, offline, false, retriedLoad);
            player.prepare(uri);
            timer.postDelayed(bufferTimeout, !offline && !retriedLoad ? FIRST_LOAD_TIMEOUT : RETRY_LOAD_TIMEOUT);
        } catch (IOException | RuntimeException exception) {
            loadFailed(localDocument ? "No se pudo abrir el archivo. Comprueba que sigue disponible."
                    : "No se pudo abrir el audio de este episodio.", true);
        }
    }

    private final EpisodePlayer.Listener events = new EpisodePlayer.Listener() {
        public void prepared(EpisodePlayer source) {
            if (source == preloadedPlayer) {
                preloadReady = true;
                timer.removeCallbacks(preloadTimeout);
            } else ready(source);
        }
        public void sought(EpisodePlayer source) { seekFinished(source); }
        public void ended(EpisodePlayer source) { completed(source); }
        public void failed(EpisodePlayer source, boolean retryable) {
            if (source == preloadedPlayer) clearPreload();
            else if (source == player) loadFailed("No se pudo cargar el audio de este episodio.", retryable);
        }
    };

    private void preloadNextEpisode() {
        if (output != null) return;
        if (phase != PlaybackState.STATE_PLAYING || preloadedPlayer != null || index + 1 >= queue.size()) return;
        JSONObject next = queue.get(index + 1);
        String remote = httpsAudio(next);
        if (remote == null || downloadedAudio(next) != null) return;
        try {
            preloadedPlayer = PlayerFactory.create(this, AUDIO, events);
            preloadedEpisode = next;
            preloadedPlayer.prepare(Uri.parse(remote));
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

    private void ready(EpisodePlayer source) {
        if (source != player) return;
        prepared = true;
        duration = Math.max(0, source.getDuration());
        publishMetadata();
        if (position > 0 && (position < duration - 1000 || (output != null && duration == 0))) {
            seeking = true;
            try { source.seekTo(position); }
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

    private void seekFinished(EpisodePlayer source) {
        if (source != player) return;
        timer.removeCallbacks(bufferTimeout);
        seeking = false;
        position = source.getCurrentPosition();
        beginSample();
        if (saveAfterSeek) remember(false);
        else savedPosition = position;
        saveAfterSeek = false;
        if (wantsPlay && phase != PlaybackState.STATE_PLAYING) play();
        else if (!wantsPlay && phase == PlaybackState.STATE_BUFFERING) setPhase(PlaybackState.STATE_PAUSED);
        else {
            if (phase == PlaybackState.STATE_PLAYING) {
                timer.removeCallbacks(confirmRate);
                timer.postDelayed(confirmRate, 400);
            }
            publish();
        }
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
            prepareEpisode(episode, speed);
            return;
        }
        wantsPlay = true;
        if (!prepared || seeking) {
            setPhase(PlaybackState.STATE_BUFFERING);
            return;
        }
        if (output == null && !hasFocus) hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (output == null && !hasFocus) {
            error = "Otro audio está usando el dispositivo.";
            pause();
            return;
        }
        try {
            player.start();
            applyRate(speed);
            timer.removeCallbacks(confirmRate);
            timer.postDelayed(confirmRate, 400);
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
        if (player instanceof EpisodePlayer.Probe) ((EpisodePlayer.Probe) player).cancelMeasurement();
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

    void skip(int seconds) {
        if (!prepared || duration <= 0) return;
        // Accumulate rapid taps from the requested position until seek completes.
        long base = seeking ? position : player.getCurrentPosition();
        long target = TransportPress.target(base, duration, seconds);
        if (target != base) seek(target);
    }

    // Only the paused session may follow a newer position from another device.
    void followProgress(String key, long millis, long updated) {
        if (episode == null || !key.equals(episode.optString("key")) || !prepared || finished ||
                wantsPlay || seeking || phase != PlaybackState.STATE_PAUSED || duration <= 0 ||
                millis < 0 || millis >= duration || position == millis) return;
        try {
            String pending = PlaybackBridge.journal(this).getString(key, null);
            if (pending != null && new JSONObject(pending).optLong("updatedAt") >= updated) return;
            episode.put("resume", millis / 1000.0);
        } catch (JSONException invalid) { return; }
        PlaybackResume.position(this, index, millis, false);
        seek(millis, false);
    }

    void seek(long millis) { seek(millis, true); }

    private void seek(long millis, boolean local) {
        if (!prepared || duration <= 0) return;
        sample(player.getCurrentPosition(), true, false);
        finished = false;
        position = Math.min(duration, Math.max(0, millis));
        seeking = true;
        saveAfterSeek = local;
        try {
            player.seekTo(position);
            publish();
        } catch (IllegalStateException exception) {
            fail("No se pudo cambiar la posición del audio.");
        }
    }

    // Some audio paths reset the playback parameters while starting the decoder.
    private final Runnable confirmRate = () -> {
        if (phase != PlaybackState.STATE_PLAYING || !prepared || seeking) return;
        try {
            applyRate(speed);
        } catch (RuntimeException exception) {
            fail("No se pudo mantener la velocidad de reproducción.");
        }
    };

    private void applyRate(float rate) {
        float applied = player.applyRate(rate);
        if (Math.abs(applied - rate) > 0.01f) throw new IllegalStateException("Unsupported playback rate");
    }

    void setSpeed(float rate) {
        if (prepared && !seeking) sample(player.getCurrentPosition(), true, false);
        speed = rate;
        PlaybackResume.speed(this, rate);
        if (phase == PlaybackState.STATE_PLAYING) {
            try { applyRate(rate); }
            catch (RuntimeException exception) { fail("No se pudo cambiar la velocidad."); return; }
        }
        publish();
    }

    private void completed(EpisodePlayer source) {
        if (source != player) return;
        sample(duration > 0 ? duration : position, true, true);
        sampleAt = 0;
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
        if (player instanceof EpisodePlayer.Probe) ((EpisodePlayer.Probe) player).startupFailed();
        clearPlayer();
        clearPreload();
        abandonFocus();
        wantsPlay = false;
        error = message;
        setPhase(PlaybackState.STATE_ERROR);
    }

    private void clearPlayer() {
        timer.removeCallbacks(confirmRate);
        if (sampleAt != 0) sample(position, true, false);
        sampleAt = 0;
        timer.removeCallbacks(pulse);
        transport.reset();
        timer.removeCallbacks(missingKeyUp);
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
        timer.removeCallbacks(pulse);
        if (next == PlaybackState.STATE_PLAYING) timer.postDelayed(pulse, 1000);
        if (phase == PlaybackState.STATE_PLAYING && next != phase) sample(position, true, false);
        if (next == PlaybackState.STATE_PLAYING && phase != next) beginSample();
        phase = next;
        publish();
        startForeground(NOTICE_ID, notification());
    }

    private void publish() {
        if (floating != null) floating.playing(phase == PlaybackState.STATE_PLAYING || wantsPlay);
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
            JSONObject next = nextEpisode();
            JSONObject preview = next == null ? null : new JSONObject(next,
                    new String[]{"key", "title", "podcast", "duration", "artwork", "showArtwork", "audio"});
            state = new JSONObject().put("next", preview).put("episode", episode).put("position", position / 1000.0)
                    .put("duration", duration / 1000.0).put("playing", phase == PlaybackState.STATE_PLAYING || wantsPlay)
                    .put("loading", phase == PlaybackState.STATE_BUFFERING).put("offline", offline)
                    .put("speed", speed).put("error", error).toString();
        } catch (JSONException ignored) { }
        String signature = (episode == null ? "" : episode.optString("key") + episode.optString("title") + episode.optString("podcast")) + ":" + (phase == PlaybackState.STATE_PLAYING || wantsPlay);
        boolean playerChanged = !signature.equals(widgetSignature) || speed != widgetSpeed;
        if (playerChanged) {
            PlayerWidget.refresh(this);
            widgetSpeed = speed;
        }
        if (!signature.equals(widgetSignature)) {
            widgetSignature = signature;
            PlaylistWidget.refresh(this);
        } else if (position != widgetPosition || duration != widgetDuration) {
            if (!playerChanged) PlayerWidget.refreshProgress(this, position, duration);
            if (duration != widgetDuration) PlaylistWidget.refresh(this);
            else PlaylistWidget.refreshProgress(this, position, duration);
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
        if (floating != null) floating.dismiss();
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

