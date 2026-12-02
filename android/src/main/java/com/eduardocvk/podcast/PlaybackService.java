package com.eduardocvk.podcast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlaybackService extends Service {
    private static final String CHANNEL = "podcast-playback";
    private static final int NOTICE_ID = 350;
    private static final int PLAY = 1, BACK = 2, FORWARD = 3, CLOSE = 4;
    private static final long IDLE_MS = 10 * 60_000L;
    private static final AudioAttributes AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private static PlaybackService instance;
    private static Consumer<PlaybackService> pending;
    static volatile String state = "{}";

    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable expire = () -> stopSelf();
    private final Runnable bufferTimeout = () -> fail("No se pudo cargar el audio a tiempo.");
    private AudioManager audio;
    private AudioFocusRequest focus;
    private MediaSession session;
    private NotificationManager notices;
    private MediaPlayer player;
    private List<JSONObject> queue;
    private JSONObject episode;
    private int index;
    private int phase = PlaybackState.STATE_NONE;
    private float speed = 1;
    private boolean prepared, wantsPlay, seeking, resumeAfterFocus, offline, hasFocus;
    private boolean saveAfterSeek, finished, closing;
    private long position, duration, lastSaved, savedPosition;
    private String error = "";
    private String widgetSignature = "";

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

    static boolean validSpeed(float rate) { return rate >= 0.75f && rate <= 2; }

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

    static void control(Consumer<PlaybackService> action) {
        if (instance != null) action.accept(instance);
    }

    static void close(boolean save) {
        pending = null;
        control(service -> {
            if (save) service.remember(false);
            service.closing = true;
            service.clearPlayer();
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
        session.setSessionActivity(openApp());
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { close(true); }
            @Override public void onSeekTo(long millis) { seek(millis); }
            @Override public void onRewind() { skip(-15); }
            @Override public void onFastForward() { skip(30); }
            @Override public void onCustomAction(String action, android.os.Bundle extras) {
                if ("rewind".equals(action)) skip(-15);
                else if ("advance".equals(action)) skip(30);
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
                case BACK: skip(-15); break;
                case FORWARD: skip(30); break;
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
        prepareEpisode(queue.get(index), true);
    }

    private void prepareEpisode(JSONObject item, boolean resume) {
        clearPlayer();
        episode = item;
        position = resume ? Math.max(0, Math.round(item.optDouble("resume", 0) * 1000)) : 0;
        savedPosition = position;
        duration = 0;
        error = "";
        offline = false;
        finished = false;
        wantsPlay = true;
        File local = EpisodeDownloads.get(this).readyFile(item.optString("download"));
        String audioUrl = item.optString("audio");
        boolean localDocument = LocalAudio.isLocal(audioUrl);
        offline = local != null || localDocument;
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, item.optString("title"))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, item.optString("podcast")).build());
        setPhase(PlaybackState.STATE_BUFFERING);
        try {
            MediaPlayer candidate = new MediaPlayer();
            player = candidate;
            candidate.setAudioAttributes(AUDIO);
            candidate.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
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
                URI remote = URI.create(item.getString("audio"));
                if (!"https".equalsIgnoreCase(remote.getScheme()) || remote.getHost() == null || remote.getRawUserInfo() != null) {
                    fail("El editor debe ofrecer el audio por HTTPS.");
                    return;
                }
                candidate.setDataSource(remote.toString());
            }
            candidate.setOnPreparedListener(this::ready);
            candidate.setOnSeekCompleteListener(this::seekFinished);
            candidate.setOnCompletionListener(this::completed);
            candidate.setOnErrorListener((source, what, extra) -> {
                if (source == player) fail("No se pudo cargar el audio de este episodio.");
                return true;
            });
            candidate.prepareAsync();
            timer.postDelayed(bufferTimeout, 30_000);
        } catch (IOException | JSONException | RuntimeException exception) {
            fail(localDocument ? "No se pudo abrir el archivo. Comprueba que sigue disponible." : "No se pudo abrir el audio de este episodio.");
        }
    }

    private void ready(MediaPlayer source) {
        if (source != player) return;
        timer.removeCallbacks(bufferTimeout);
        prepared = true;
        duration = Math.max(0, source.getDuration());
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, episode.optString("title"))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, episode.optString("podcast"))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration).build());
        if (duration > 0 && position < duration - 1000 && position > 0) {
            seeking = true;
            source.seekTo(position, MediaPlayer.SEEK_CLOSEST);
        } else {
            position = 0;
            savedPosition = 0;
            if (wantsPlay) play();
            else setPhase(PlaybackState.STATE_PAUSED);
        }
    }

    private void seekFinished(MediaPlayer source) {
        if (source != player) return;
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
            prepareEpisode(episode, true);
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
            error = "";
            setPhase(PlaybackState.STATE_PLAYING);
        } catch (RuntimeException exception) {
            fail("No se pudo iniciar el audio.");
        }
    }

    private void pause() {
        pause(false);
    }

    private void pause(boolean temporary) {
        if (episode == null || finished || phase == PlaybackState.STATE_ERROR) return;
        resumeAfterFocus = temporary && (wantsPlay || resumeAfterFocus);
        wantsPlay = false;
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
        if (phase == PlaybackState.STATE_PLAYING) {
            try { player.setPlaybackParams(player.getPlaybackParams().setSpeed(rate)); }
            catch (RuntimeException exception) { fail("No se pudo cambiar la velocidad."); return; }
        }
        publish();
    }

    private void completed(MediaPlayer source) {
        if (source != player) return;
        remember(true);
        if (index + 1 < queue.size()) {
            prepareEpisode(queue.get(++index), true);
            return;
        }
        position = duration;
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
        PlaybackBridge.remember(this, episode, complete ? 0 : position, complete);
    }

    private void fail(String message) {
        clearPlayer();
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
        timer.removeCallbacks(expire);
        if (phase != PlaybackState.STATE_PLAYING) timer.postDelayed(expire, IDLE_MS);
    }

    private void publish() {
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE |
                PlaybackState.ACTION_STOP | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_FAST_FORWARD;
        if (duration > 0) actions |= PlaybackState.ACTION_SEEK_TO;
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
                .addCustomAction("rewind", "Retroceder 15 segundos", android.R.drawable.ic_media_rew)
                .addCustomAction("advance", "Avanzar 30 segundos", android.R.drawable.ic_media_ff)
                .setState(phase, position, phase == PlaybackState.STATE_PLAYING ? speed : 0).build());
        try {
            state = new JSONObject().put("episode", episode).put("position", position / 1000.0)
                    .put("duration", duration / 1000.0).put("playing", phase == PlaybackState.STATE_PLAYING || wantsPlay)
                    .put("loading", phase == PlaybackState.STATE_BUFFERING).put("offline", offline)
                    .put("speed", speed).put("error", error).toString();
        } catch (JSONException ignored) { }
        String signature = (episode == null ? "" : episode.optString("key") + episode.optString("title") + episode.optString("podcast")) + ":" + (phase == PlaybackState.STATE_PLAYING || wantsPlay);
        if (!signature.equals(widgetSignature)) { widgetSignature = signature; PlayerWidget.refresh(this); PlaylistWidget.refresh(this); }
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
                .addAction(action(android.R.drawable.ic_media_rew, "Retroceder 15 segundos", BACK))
                .addAction(action(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play, playing ? "Pausar" : "Reproducir", PLAY))
                .addAction(action(android.R.drawable.ic_media_ff, "Avanzar 30 segundos", FORWARD))
                .setDeleteIntent(PendingIntent.getService(this, CLOSE, new Intent(this, PlaybackService.class).putExtra("control", CLOSE), PendingIntent.FLAG_IMMUTABLE))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    @Override public void onDestroy() {
        remember(false);
        timer.removeCallbacksAndMessages(null);
        clearPlayer();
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

