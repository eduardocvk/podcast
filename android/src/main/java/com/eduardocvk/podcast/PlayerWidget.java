package com.eduardocvk.podcast;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlayerWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) update(context, manager, id);
    }
    static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, PlayerWidget.class))) update(context, manager, id);
    }
    static void refreshProgress(Context context, long position, long duration) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, PlayerWidget.class));
        if (ids.length == 0) return;
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.player_widget);
        showProgress(view, position, duration);
        manager.partiallyUpdateAppWidget(ids, view);
    }

    private static void showProgress(RemoteViews view, long position, long duration) {
        showProgress(view, position, duration, R.id.player_progress_row, R.id.player_progress, R.id.player_remaining);
    }

    static void showProgress(RemoteViews view, long position, long duration, int row, int bar, int label) {
        view.setViewVisibility(row, duration > 0 ? View.VISIBLE : View.GONE);
        if (duration <= 0) return;
        long elapsed = Math.max(0, Math.min(position, duration));
        int progress = (int) Math.round(elapsed * 1000.0 / duration);
        long seconds = (duration - elapsed + 999) / 1000;
        String remaining = seconds >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        view.setProgressBar(bar, 1000, progress, false);
        view.setTextViewText(label, "−" + remaining);
        view.setContentDescription(label, "Tiempo restante: " + remaining);
    }

    private static PendingIntent action(Context context, String command, int id) {
        Intent intent = new Intent(context, WidgetActions.class).setAction(command).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(context, id * 4 + ("toggle".equals(command) ? 1 : "back".equals(command) ? 2 : 3), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private static void update(Context context, AppWidgetManager manager, int id) {
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.player_widget);
        JSONObject episode = null;
        boolean playing = false;
        long position = 0, duration = 0;
        try {
            JSONObject state = new JSONObject(PlaybackService.state);
            episode = state.optJSONObject("episode");
            playing = state.optBoolean("playing");
            position = Math.round(state.optDouble("position", 0) * 1000);
            duration = Math.round(state.optDouble("duration", 0) * 1000);
        } catch (JSONException ignored) { }
        showProgress(view, position, duration);
        view.setTextViewText(R.id.player_title, episode == null ? "Abre Total Podcast" : episode.optString("title", "Podcast"));
        view.setTextViewText(R.id.player_subtitle, episode == null ? "Selecciona un episodio" : episode.optString("podcast", "Podcast"));
        if (episode != null) {
            android.graphics.Bitmap image = WidgetArtwork.get(context, episode.optString("artwork"));
            if (image != null) view.setImageViewBitmap(R.id.player_artwork, image);
        }
        view.setImageViewResource(R.id.player_toggle, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        view.setContentDescription(R.id.player_toggle, playing ? "Pausar" : "Reproducir");
        PendingIntent open = PendingIntent.getActivity(context, id, new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        view.setOnClickPendingIntent(R.id.player_open, open);
        view.setOnClickPendingIntent(R.id.player_toggle, episode == null ? open : action(context, "toggle", id));
        view.setOnClickPendingIntent(R.id.player_back, episode == null ? open : action(context, "back", id));
        view.setOnClickPendingIntent(R.id.player_forward, episode == null ? open : action(context, "forward", id));
        manager.updateAppWidget(id, view);
    }
}

