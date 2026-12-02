package com.eduardocvk.podcast;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlaylistWidget extends AppWidgetProvider {
    private static final String PREFS = "podcast-widgets";
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { for (int id : ids) update(context, manager, id); }
    @Override public void onDeleted(Context context, int[] ids) {
        for (int id : ids) context.getSharedPreferences(PREFS, 0).edit().remove("list-" + id).apply();
    }
    static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, PlaylistWidget.class))) {
            update(context, manager, id);
            manager.notifyAppWidgetViewDataChanged(id, R.id.list_items);
        }
    }
    static void next(Context context, int id) {
        JSONArray lists = lists(context);
        if (lists.length() == 0) return;
        JSONObject current = selected(context, id);
        int next = 0;
        for (int i = 0; i < lists.length(); i++) if (current != null && current.optString("id").equals(lists.optJSONObject(i).optString("id"))) { next = (i + 1) % lists.length(); break; }
        context.getSharedPreferences(PREFS, 0).edit().putString("list-" + id, lists.optJSONObject(next).optString("id")).apply();
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        update(context, manager, id);
        manager.notifyAppWidgetViewDataChanged(id, R.id.list_items);
    }
    static JSONArray lists(Context context) {
        try { return new JSONArray(context.getSharedPreferences(PREFS, 0).getString("lists", "[]")); }
        catch (JSONException ignored) { return new JSONArray(); }
    }
    static JSONObject selected(Context context, int id) {
        JSONArray lists = lists(context);
        String selection = context.getSharedPreferences(PREFS, 0).getString("list-" + id, "");
        JSONObject list = null;
        for (int i = 0; i < lists.length(); i++) {
            JSONObject item = lists.optJSONObject(i);
            if (item != null && item.optString("id").equals(selection)) { list = item; break; }
        }
        if (list == null && lists.length() > 0) {
            list = lists.optJSONObject(0);
            for (int i = 0; i < lists.length(); i++) if ("Global".equalsIgnoreCase(lists.optJSONObject(i).optString("name"))) { list = lists.optJSONObject(i); break; }
            context.getSharedPreferences(PREFS, 0).edit().putString("list-" + id, list.optString("id")).apply();
        }
        return list;
    }
    private static PendingIntent control(Context context, String command, int id) {
        Intent intent = new Intent(context, WidgetActions.class).setAction(command).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(context, id * 4 + ("toggle".equals(command) ? 1 : "back".equals(command) ? 2 : 3), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private static void update(Context context, AppWidgetManager manager, int id) {
        JSONObject list = selected(context, id);
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.playlist_widget);
        view.setTextViewText(R.id.list_title, list == null ? "Abre Total Podcast" : list.optString("name", "Playlist"));
        Intent open = new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .setData(Uri.parse("podcast-widget://playlist/" + id));
        if (list != null) open.putExtra("widget_playlist", list.optString("id"));
        PendingIntent target = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        view.setOnClickPendingIntent(R.id.list_title, target);
        Intent next = new Intent(context, WidgetActions.class).setAction("next-list").putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        view.setOnClickPendingIntent(R.id.list_next, PendingIntent.getBroadcast(context, id, next, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        boolean playing = false, active = false;
        try { JSONObject state = new JSONObject(PlaybackService.state); active = state.optJSONObject("episode") != null; playing = state.optBoolean("playing"); }
        catch (JSONException ignored) { }
        view.setImageViewResource(R.id.list_toggle, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        view.setContentDescription(R.id.list_toggle, playing ? "Pausar" : "Reproducir");
        view.setOnClickPendingIntent(R.id.list_toggle, active ? control(context, "toggle", id) : control(context, "play-first", id));
        view.setOnClickPendingIntent(R.id.list_back, active ? control(context, "back", id) : target);
        view.setOnClickPendingIntent(R.id.list_forward, active ? control(context, "forward", id) : target);
        Intent adapter = new Intent(context, PlaylistWidgetService.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .setData(Uri.parse("podcast-widget://collection/" + id));
        view.setRemoteAdapter(R.id.list_items, adapter);
        view.setEmptyView(R.id.list_items, R.id.list_empty);
        Intent row = new Intent(context, WidgetActions.class).setAction("play-row").putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .setData(Uri.parse("podcast-widget://row/" + id));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        view.setPendingIntentTemplate(R.id.list_items, PendingIntent.getBroadcast(context, id, row, flags));
        manager.updateAppWidget(id, view);
    }
}

