package com.eduardocvk.podcast;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.PowerManager;
import java.io.FileInputStream;
import java.io.IOException;

final class PlatformPlayer implements EpisodePlayer {
    private final MediaPlayer audio = new MediaPlayer();
    private final Context context;

    PlatformPlayer(Context context, AudioAttributes attributes, Listener listener) {
        this.context = context;
        audio.setAudioAttributes(attributes);
        audio.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK);
        audio.setOnPreparedListener(p -> listener.prepared(this));
        audio.setOnSeekCompleteListener(p -> listener.sought(this));
        audio.setOnCompletionListener(p -> listener.ended(this));
        audio.setOnErrorListener((p, what, extra) -> {
            listener.failed(this, extra != MediaPlayer.MEDIA_ERROR_UNSUPPORTED && extra != MediaPlayer.MEDIA_ERROR_MALFORMED);
            return true;
        });
    }

    public void prepare(Uri uri) throws IOException {
        if ("file".equals(uri.getScheme())) {
            try (FileInputStream input = new FileInputStream(uri.getPath())) { audio.setDataSource(input.getFD()); }
        } else if ("https".equalsIgnoreCase(uri.getScheme())) audio.setDataSource(uri.toString());
        else audio.setDataSource(context, uri);
        audio.prepareAsync();
    }

    public void start() { audio.start(); }
    public void pause() { audio.pause(); }
    public void release() { audio.release(); }
    public void seekTo(long position) { audio.seekTo(position, MediaPlayer.SEEK_CLOSEST); }
    public long getDuration() { return audio.getDuration(); }
    public long getCurrentPosition() { return audio.getCurrentPosition(); }
    public float applyRate(float rate) {
        audio.setPlaybackParams(audio.getPlaybackParams().setSpeed(rate));
        return audio.getPlaybackParams().getSpeed();
    }
}
