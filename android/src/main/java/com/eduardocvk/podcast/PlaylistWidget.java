package com.eduardocvk.podcast;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.widget.RemoteViews;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlaylistWidget extends AppWidgetProvider {
    private static final String PREFS = "podcast-widgets";
    private static final String SELECTION = "playlist-id";
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { for (int id : ids) update(context, manager, id); }
    static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, PlaylistWidget.class))) {
            update(context, manager, id);
            manager.notifyAppWidgetViewDataChanged(id, R.id.list_items);
        }
    }
    static void refreshRows(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, PlaylistWidget.class));
        if (ids.length > 0) manager.notifyAppWidgetViewDataChanged(ids, R.id.list_items);
    }

    static JSONArray lists(Context context) {
        try { return new JSONArray(context.getSharedPreferences(PREFS, 0).getString("lists", "[]")); }
        catch (JSONException ignored) { return new JSONArray(); }
    }
    static JSONObject global(Context context) {
        return global(lists(context));
    }

    private static JSONObject global(JSONArray lists) {
        for (int i = 0; i < lists.length(); i++) {
            JSONObject item = lists.optJSONObject(i);
            if (item != null && "Global".equalsIgnoreCase(item.optString("name").trim())) return item;
        }
        return null;
    }

    static JSONObject selectedPlaylist(Context context) {
        JSONArray lists = lists(context);
        String id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SELECTION, "");
        JSONObject selected = findPlaylist(lists, id);
        return selected == null ? global(lists) : selected;
    }

    private static JSONObject findPlaylist(JSONArray lists, String id) {
        if (id == null || id.isEmpty()) return null;
        for (int i = 0; i < lists.length(); i++) {
            JSONObject item = lists.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) return item;
        }
        return null;
    }

    static boolean selectPlaylist(Context context, String id) {
        if (findPlaylist(lists(context), id) == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(SELECTION, id).apply();
        return true;
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, android.os.Bundle options) {
        update(context, manager, id);
        manager.notifyAppWidgetViewDataChanged(id, R.id.list_items);
    }

    static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    static boolean compact(Context context, int id) {
        android.os.Bundle options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id);
        boolean landscape = context.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int height = options.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT : AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 320);
        return height < 300;
    }

    static JSONObject playback() {
        try { return new JSONObject(PlaybackService.state); }
        catch (JSONException invalid) { return new JSONObject(); }
    }

    static String duration(long seconds) {
        if (seconds <= 0) return "—";
        return seconds >= 3600
                ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    static String summary(JSONArray entries, boolean narrow) {
        int count = entries == null ? 0 : entries.length();
        String label = count + (narrow ? " ep." : count == 1 ? " episodio" : " episodios");
        long seconds = 0;
        for (int i = 0; i < count; i++) {
            JSONObject item = entries.optJSONObject(i);
            long length = item == null ? 0 : item.optLong("duration");
            if (length <= 0) return label;
            seconds += length;
        }
        if (seconds == 0) return label;
        if (narrow) return label + " · " + duration(seconds);
        return label + " · " + (seconds >= 3600
                ? String.format(java.util.Locale.ROOT, "%d h %02d min", seconds / 3600, seconds / 60 % 60)
                : seconds >= 60 ? seconds / 60 + " min" : seconds + " s");
    }

    private static PendingIntent open(Context context, int id, String listId, String key) {
        Intent intent = new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .setData(Uri.parse("podcast-widget://" + (key == null ? "playlist/" : "episode/") + id))
                .putExtra("widget_playlist", listId);
        if (key != null) intent.putExtra("widget_episode", key);
        return PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent action(Context context, int id, String command) {
        Intent intent = new Intent(context, WidgetActions.class).setAction(command)
                .setData(Uri.parse("podcast-widget://controls/" + id));
        return PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    static void refreshProgress(Context context, long position, long duration) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, PlaylistWidget.class));
        if (ids.length == 0 || duration <= 0) return;
        RemoteViews view = new RemoteViews(context.getPackageName(), WidgetBridge.dark(context) ? R.layout.playlist_widget_dark : R.layout.playlist_widget);
        PlayerWidget.showProgress(view, position, duration, R.id.list_progress_row, R.id.list_progress, R.id.list_remaining);
        manager.partiallyUpdateAppWidget(ids, view);
    }

    static void refreshHeader(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, PlaylistWidget.class));
        if (ids.length == 0) return;
        JSONObject episode = playback().optJSONObject("episode");
        if (episode == null) return;
        RemoteViews view = new RemoteViews(context.getPackageName(), WidgetBridge.dark(context) ? R.layout.playlist_widget_dark : R.layout.playlist_widget);
        String address = episode.optString("artwork");
        if (address.isEmpty()) {
            JSONObject list = selectedPlaylist(context);
            JSONArray entries = list == null ? null : list.optJSONArray("entries");
            JSONObject current = findEpisode(entries, episode.optString("key"));
            if (current == null) return;
            address = current.optString("artwork");
        }
        WidgetArtwork.bind(context, view, R.id.list_art, address);
        manager.partiallyUpdateAppWidget(ids, view);
    }

    private static JSONObject findEpisode(JSONArray entries, String key) {
        if (entries == null || key.isEmpty()) return null;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry != null && key.equals(entry.optString("key"))) return entry;
        }
        return null;
    }

    static RemoteViews layout(Context context, int id, boolean small, boolean narrow) {
        JSONObject list = selectedPlaylist(context);
        String listId = list == null ? "podcast-default-global" : list.optString("id");
        JSONArray entries = list == null ? null : list.optJSONArray("entries");
        RemoteViews view = new RemoteViews(context.getPackageName(), WidgetBridge.dark(context) ? R.layout.playlist_widget_dark : R.layout.playlist_widget);
        int padding = dp(context, small ? 8 : 12);
        view.setViewPadding(R.id.list_header, dp(context, 8), padding, dp(context, 8), padding);
        view.setTextViewText(R.id.list_summary, summary(entries, narrow));
        view.setOnClickPendingIntent(R.id.list_header, open(context, id, listId, null));
        view.setTextViewText(R.id.list_empty, entries == null || entries.length() == 0
                ? "No hay episodios en esta playlist" : "No quedan más episodios");
        JSONObject state = playback();
        JSONObject episode = state.optJSONObject("episode");
        view.setViewVisibility(R.id.list_now, episode == null ? View.GONE : View.VISIBLE);
        if (episode != null) {
            String key = episode.optString("key");
            String show = episode.optString("podcast");
            String artwork = episode.optString("artwork");
            long seconds = Math.round(state.optDouble("duration", 0));
            JSONObject entry = findEpisode(entries, key);
            if (entry != null) {
                if (show.isEmpty()) show = entry.optString("podcast");
                if (artwork.isEmpty()) artwork = entry.optString("artwork");
                if (seconds <= 0) seconds = entry.optLong("duration");
            }
            boolean playing = state.optBoolean("playing");
            int side = dp(context, narrow ? 6 : 11);
            view.setViewPadding(R.id.list_now, side, padding, side, dp(context, small ? 6 : 9));
            int inset = dp(context, narrow ? 4 : 9);
            view.setViewPadding(R.id.list_toggle, inset, inset, inset, inset);
            view.setTextViewText(R.id.list_episode, episode.optString("title"));
            view.setTextViewTextSize(R.id.list_episode, android.util.TypedValue.COMPLEX_UNIT_SP, narrow ? 13 : 15);
            view.setTextViewText(R.id.list_show, show);
            view.setViewVisibility(R.id.list_wave, narrow || !playing ? View.GONE : View.VISIBLE);
            WidgetArtwork.bind(context, view, R.id.list_art, artwork);
            PendingIntent detail = open(context, id, listId, key);
            view.setOnClickPendingIntent(R.id.list_art, detail);
            view.setOnClickPendingIntent(R.id.list_copy, detail);
            view.setImageViewResource(R.id.list_toggle, playing ? R.drawable.ic_floating_pause : R.drawable.playlist_play);
            view.setContentDescription(R.id.list_toggle, playing ? "Pausar" : "Reproducir");
            view.setOnClickPendingIntent(R.id.list_back, action(context, id, "playlist-back"));
            view.setOnClickPendingIntent(R.id.list_toggle, action(context, id, "toggle"));
            view.setOnClickPendingIntent(R.id.list_forward, action(context, id, "forward"));
            PlayerWidget.showProgress(view, Math.round(state.optDouble("position", 0) * 1000), seconds * 1000,
                    R.id.list_progress_row, R.id.list_progress, R.id.list_remaining);
        }
        return view;
    }

    private static void update(Context context, AppWidgetManager manager, int id) {
        boolean narrow = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 360) < 315;
        RemoteViews view = layout(context, id, compact(context, id), narrow);
        Intent adapter = new Intent(context, PlaylistWidgetService.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .setData(Uri.parse("podcast-widget://collection/" + id));
        view.setRemoteAdapter(R.id.list_items, adapter);
        view.setEmptyView(R.id.list_items, R.id.list_empty);
        Intent row = new Intent(context, WidgetActions.class).setAction("play-row").putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .setData(Uri.parse("podcast-widget://row/" + id));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        if ("com.eduardocvk.podcast.nativeapp".equals(context.getPackageName())) {
            row.setClassName(context, "com.eduardocvk.podcast.WidgetRowActivity");
            view.setPendingIntentTemplate(R.id.list_items, PendingIntent.getActivity(context, id, row, flags));
        } else {
            view.setPendingIntentTemplate(R.id.list_items, PendingIntent.getBroadcast(context, id, row, flags));
        }
        manager.updateAppWidget(id, view);
    }
}

