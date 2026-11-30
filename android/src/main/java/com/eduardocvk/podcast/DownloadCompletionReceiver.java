package com.eduardocvk.podcast;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class DownloadCompletionReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
        long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
        if (id < 0) return;
        PendingResult result = goAsync();
        new Thread(() -> {
            try { EpisodeDownloads.get(context).complete(id); }
            finally { result.finish(); }
        }, "podcast-download-complete").start();
    }
}
