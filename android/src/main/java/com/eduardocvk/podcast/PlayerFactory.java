package com.eduardocvk.podcast;

import android.content.Context;
import android.media.AudioAttributes;

final class PlayerFactory {
    static PlaybackBridge bridge(Context context) { return new PlaybackBridge(context); }
    static EpisodePlayer create(Context context, AudioAttributes attributes, EpisodePlayer.Listener listener) {
        return new PlatformPlayer(context, attributes, listener);
    }
    static boolean accepts(Context context, EpisodePlayer player) { return player instanceof PlatformPlayer; }
}
