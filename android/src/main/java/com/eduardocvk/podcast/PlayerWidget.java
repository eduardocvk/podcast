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
        RemoteViews view = new RemoteViews(context.getPackageName(), WidgetBridge.dark(context) ? R.layout.player_widget_dark : R.layout.player_widget);
        showProgress(view, position, duration);
        manager.partiallyUpdateAppWidget(ids, view);
    }

    private static void showProgress(RemoteViews view, long position, long duration) {
        long seconds = Math.max(0, Math.min(position, duration)) / 1000;
        view.setTextViewText(R.id.player_elapsed, seconds == 0 ? "0:00" : PlaylistWidget.duration(seconds));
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

    static final String OPEN = "com.eduardocvk.podcast.OPEN_PLAYER";

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, android.os.Bundle options) {
        manager.updateAppWidget(id, layout(context, id, options, landscape(context)));
    }

    private static boolean landscape(Context context) {
        return context.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    private static PendingIntent action(Context context, String command, int id) {
        Intent intent = new Intent(context, WidgetActions.class).setAction(command).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent panel(Context context, int id, String action) {
        Intent intent = new Intent(context, WidgetPanelActivity.class).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private static void update(Context context, AppWidgetManager manager, int id) {
        manager.updateAppWidget(id, layout(context, id, manager.getAppWidgetOptions(id), landscape(context)));
    }

    static RemoteViews layout(Context context, int id, android.os.Bundle options, boolean landscape) {
        int width = options.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH : AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320);
        int height = options.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT : AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 70);
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            java.util.ArrayList<android.util.SizeF> sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (sizes != null && sizes.size() == 1) {
                width = Math.round(sizes.get(0).getWidth());
                height = Math.round(sizes.get(0).getHeight());
            }
        }
        boolean large = height >= 130;
        boolean narrow = width < 310;
        boolean tight = height < (large ? 173 : 78);
        int layout = WidgetBridge.dark(context)
                ? (large ? R.layout.player_widget_large_dark : R.layout.player_widget_dark)
                : (large ? R.layout.player_widget_large : R.layout.player_widget);
        RemoteViews view = new RemoteViews(context.getPackageName(), layout);
        JSONObject state = PlaylistWidget.playback();
        JSONObject episode = state.optJSONObject("episode");
        boolean playing = episode != null && state.optBoolean("playing");
        long position = Math.round(state.optDouble("position", 0) * 1000);
        long duration = Math.round(state.optDouble("duration", 0) * 1000);
        if (duration <= 0 && episode != null) duration = episode.optLong("duration") * 1000;
        showProgress(view, position, duration);
        view.setViewVisibility(R.id.player_elapsed, large ? View.VISIBLE : View.GONE);
        view.setTextViewText(R.id.player_title, episode == null ? "Total Podcast" : episode.optString("title", "Podcast"));
        view.setTextViewText(R.id.player_subtitle, episode == null ? "Elige un episodio" : episode.optString("podcast", "Podcast"));
        view.setViewVisibility(R.id.player_wave, playing && (large || !narrow) ? View.VISIBLE : View.GONE);
        view.setTextViewTextSize(R.id.player_title, android.util.TypedValue.COMPLEX_UNIT_SP, large ? (tight ? 15 : 17) : narrow ? 13 : 15);
        view.setTextViewTextSize(R.id.player_subtitle, android.util.TypedValue.COMPLEX_UNIT_SP, large ? 13 : 11.5f);
        view.setInt(R.id.player_title, "setMaxLines", tight ? 1 : 2);
        WidgetArtwork.bind(context, view, R.id.player_artwork, episode == null ? "" : episode.optString("artwork"));
        int inset = large ? (tight ? 6 : 9) : narrow && !tight ? 8 : 13;
        int vertical = large ? (tight ? 6 : 9) : Math.max(2, Math.min(11, (height - 67) / 2));
        pad(context, view, R.id.player_root, inset, vertical);
        pad(context, view, R.id.player_progress_row, large || !tight ? 0 : 5, 0);
        pad(context, view, R.id.player_copy, large ? 12 : narrow ? 5 : 8, 0);
        int toggle = large ? (tight ? 9 : 13) : (tight || narrow ? 5 : 9);
        int arrow = large ? (narrow ? 7 : 15) : (narrow ? 2 : 6);
        pad(context, view, R.id.player_back, arrow, 0);
        pad(context, view, R.id.player_forward, arrow, 0);
        pad(context, view, R.id.player_toggle, toggle, toggle);
        view.setImageViewResource(R.id.player_toggle, playing ? R.drawable.ic_floating_pause : R.drawable.playlist_play);
        view.setContentDescription(R.id.player_toggle, playing ? "Pausar" : "Reproducir");
        Intent intent = new Intent(context, MainActivity.class).setAction(OPEN)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent open = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE);
        view.setOnClickPendingIntent(R.id.player_open, open);
        view.setOnClickPendingIntent(R.id.player_toggle, episode == null ? open : action(context, "toggle", id));
        view.setOnClickPendingIntent(R.id.player_back, episode == null ? open : action(context, "back", id));
        view.setOnClickPendingIntent(R.id.player_forward, episode == null ? open : action(context, "forward", id));
        if (large) {
            pad(context, view, R.id.player_card, narrow ? 8 : 13, tight ? 5 : 11);
            view.setViewPadding(R.id.player_footer, 0, PlaylistWidget.dp(context, tight ? 5 : 10), 0, 0);
            view.setTextViewText(R.id.player_rate, speedLabel((float) state.optDouble("speed", 1)));
            view.setContentDescription(R.id.player_rate, "Velocidad " + speedLabel((float) state.optDouble("speed", 1)));
            view.setOnClickPendingIntent(R.id.player_rate, episode == null ? open : panel(context, id, WidgetPanelActivity.SPEED));
            view.setOnClickPendingIntent(R.id.player_queue, episode == null ? open : panel(context, id, WidgetPanelActivity.QUEUE));
        }
        return view;
    }

    private static void pad(Context context, RemoteViews view, int id, int horizontal, int vertical) {
        int x = PlaylistWidget.dp(context, horizontal), y = PlaylistWidget.dp(context, vertical);
        view.setViewPadding(id, x, y, x, y);
    }

    static String speedLabel(float speed) {
        return String.format(Locale.ROOT, "%.1f×", speed).replace('.', ',');
    }
}
