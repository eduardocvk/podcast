package com.eduardocvk.podcast;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;

final class ExoEpisodePlayer implements EpisodePlayer, Player.Listener {
    private final ExoPlayer audio;
    private final EpisodePlayer.Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean prepared, seeking, released;

    ExoEpisodePlayer(Context context, EpisodePlayer.Listener listener) {
        this.listener = listener;
        audio = new ExoPlayer.Builder(context)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), false)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setLoadControl(new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(15000, 45000, 700, 2500).build())
                .build();
        audio.setSeekParameters(SeekParameters.EXACT);
        audio.addListener(this);
    }

    public void prepare(Uri uri) {
        audio.setMediaItem(MediaItem.fromUri(uri));
        audio.prepare();
    }

    public void onPlaybackStateChanged(int state) {
        if (released) return;
        if (state == Player.STATE_READY) notifyReady();
        else if (state == Player.STATE_ENDED) listener.ended(this);
    }

    private void notifyReady() {
        if (released || audio.getPlaybackState() != Player.STATE_READY) return;
        if (!prepared) {
            prepared = true;
            listener.prepared(this);
        } else if (seeking) {
            seeking = false;
            listener.sought(this);
        }
    }

    public void onPlayerError(PlaybackException error) {
        if (released) return;
        int code = error.errorCode;
        boolean retry = code == PlaybackException.ERROR_CODE_TIMEOUT
                || (code >= 2000 && code < 3000 && code != PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
                    && code != PlaybackException.ERROR_CODE_IO_NO_PERMISSION);
        // Release/retry only after the current event batch has been dispatched.
        main.post(() -> { if (!released) listener.failed(this, retry); });
    }

    public void seekTo(long position) {
        seeking = true;
        audio.seekTo(position);
        // An in-buffer or same-position seek may stay READY throughout.
        main.post(this::notifyReady);
    }
    public void start() { audio.play(); }
    public void pause() { audio.pause(); }
    public void release() {
        released = true;
        main.removeCallbacksAndMessages(null);
        audio.removeListener(this);
        audio.release();
    }
    public long getDuration() { return Math.max(0, audio.getDuration()); }
    public long getCurrentPosition() { return audio.getCurrentPosition(); }
    public float applyRate(float rate) {
        audio.setPlaybackSpeed(rate);
        return audio.getPlaybackParameters().speed;
    }
}
