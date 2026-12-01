package com.eduardocvk.podcast;

import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class WidgetActions extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if ("toggle".equals(action)) PlaybackService.control(PlaybackService::toggle);
        else if ("back".equals(action)) PlaybackService.control(service -> service.skip(-15));
        else if ("forward".equals(action)) PlaybackService.control(service -> service.skip(30));
        else if ("next-list".equals(action)) PlaylistWidget.next(context, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID));
    }
}

