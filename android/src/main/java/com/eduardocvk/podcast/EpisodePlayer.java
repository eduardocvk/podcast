package com.eduardocvk.podcast;

import android.net.Uri;
import java.io.IOException;

interface EpisodePlayer {
    interface Probe {
        void selected(long since, boolean local, boolean preloaded, boolean retry);
        void cancelMeasurement();
        void startupFailed();
    }

    interface Listener {
        void prepared(EpisodePlayer source);
        void sought(EpisodePlayer source);
        void ended(EpisodePlayer source);
        void failed(EpisodePlayer source, boolean retryable);
    }

    void prepare(Uri uri) throws IOException;
    void start();
    void pause();
    void release();
    void seekTo(long position);
    long getDuration();
    long getCurrentPosition();
    float applyRate(float rate);
}
