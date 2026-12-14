package com.eduardocvk.podcast;

import android.content.Context;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;

final class MeasuredPlayer implements EpisodePlayer, EpisodePlayer.Listener, EpisodePlayer.Probe {
    final boolean exo;
    private final Context context;
    private final EpisodePlayer audio;
    private final Listener listener;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private long since, initialPosition;
    private String mode;
    private boolean retry, started, released;

    MeasuredPlayer(Context context, AudioAttributes attributes, Listener listener, boolean exo) {
        this.context = context;
        this.listener = listener;
        this.exo = exo;
        audio = exo ? new ExoEpisodePlayer(context, this) : new PlatformPlayer(context, attributes, this);
    }

    public void selected(long since, boolean local, boolean preloaded, boolean retry) {
        this.since = since;
        this.mode = local ? "local" : preloaded ? "preload" : "stream";
        this.retry = retry;
    }
    public void prepare(Uri uri) throws IOException { audio.prepare(uri); }
    public void prepared(EpisodePlayer source) { if (!released) listener.prepared(this); }
    public void sought(EpisodePlayer source) { if (!released) listener.sought(this); }
    public void ended(EpisodePlayer source) { if (!released) listener.ended(this); }
    public void failed(EpisodePlayer source, boolean retryable) {
        if (!released) listener.failed(this, retryable);
    }

    public void start() {
        if (!started) initialPosition = audio.getCurrentPosition();
        audio.start();
        if (!started && since > 0) timer.postDelayed(this::measure, 25);
        started = true;
    }
    private void measure() {
        if (released || since == 0) return;
        long elapsed = SystemClock.elapsedRealtime() - since;
        if (audio.getCurrentPosition() > initialPosition) {
            PlayerFactory.record(context, exo, mode, retry, elapsed);
            since = 0;
        } else if (elapsed < 60000) timer.postDelayed(this::measure, 25);
        else cancelMeasurement();
    }
    public void cancelMeasurement() { since = 0; }
    public void startupFailed() {
        if (since > 0) PlayerFactory.record(context, exo, mode, retry, -1);
        since = 0;
    }
    public void pause() { cancelMeasurement(); audio.pause(); }
    public void release() {
        released = true;
        timer.removeCallbacksAndMessages(null);
        audio.release();
    }
    public void seekTo(long position) {
        if (started) since = 0;
        audio.seekTo(position);
    }
    public long getDuration() { return audio.getDuration(); }
    public long getCurrentPosition() { return audio.getCurrentPosition(); }
    public float applyRate(float rate) { return audio.applyRate(rate); }
}
