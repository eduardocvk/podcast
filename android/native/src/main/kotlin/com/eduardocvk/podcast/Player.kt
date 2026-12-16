package com.eduardocvk.podcast

import android.content.Context
import android.media.AudioAttributes

internal object PlayerFactory {
    @JvmStatic fun bridge(context: Context) = PlaybackBridge(context)
    @JvmStatic fun create(context: Context, attributes: AudioAttributes, listener: EpisodePlayer.Listener): EpisodePlayer =
        ExoEpisodePlayer(context, listener)
    @JvmStatic fun accepts(context: Context, player: EpisodePlayer) = player is ExoEpisodePlayer
}
