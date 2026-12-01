package com.eduardocvk.podcast;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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
        for (int id : manager.getAppWidgetIds(new ComponentName(context, PlaylistWidget.class))) update(context, manager, id);
    }
    static void next(Context context, int id) {
        JSONArray lists = lists(context);
        if (lists.length() == 0) return;
        String current = context.getSharedPreferences(PREFS, 0).getString("list-" + id, "");
        int next = 0;
        for (int i = 0; i < lists.length(); i++) if (current.equals(lists.optJSONObject(i).optString("id"))) { next = (i + 1) % lists.length(); break; }
        context.getSharedPreferences(PREFS, 0).edit().putString("list-" + id, lists.optJSONObject(next).optString("id")).apply();
        update(context, AppWidgetManager.getInstance(context), id);
    }
    static JSONArray lists(Context context) {
        try { return new JSONArray(context.getSharedPreferences(PREFS, 0).getString("lists", "[]")); }
        catch (JSONException ignored) { return new JSONArray(); }
    }
    private static void update(Context context, AppWidgetManager manager, int id) {
        JSONArray lists = lists(context);
        String selected = context.getSharedPreferences(PREFS, 0).getString("list-" + id, "");
        JSONObject list = null;
        for (int i = 0; i < lists.length(); i++) {
            JSONObject item = lists.optJSONObject(i);
            if (item != null && item.optString("id").equals(selected)) { list = item; break; }
        }
        if (list == null && lists.length() > 0) {
            list = lists.optJSONObject(0);
            for (int i = 0; i < lists.length(); i++) if ("Global".equalsIgnoreCase(lists.optJSONObject(i).optString("name"))) { list = lists.optJSONObject(i); break; }
            context.getSharedPreferences(PREFS, 0).edit().putString("list-" + id, list.optString("id")).apply();
        }
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.playlist_widget);
        view.setTextViewText(R.id.list_title, list == null ? "Abre Podcast" : list.optString("name", "Playlist"));
        JSONArray entries = list == null ? new JSONArray() : list.optJSONArray("entries");
        if (entries == null) entries = new JSONArray();
        int[] rows = { R.id.list_item1, R.id.list_item2, R.id.list_item3 };
        for (int i = 0; i < rows.length; i++) view.setTextViewText(rows[i], i < entries.length() ? entries.optString(i) : (i == 0 ? "Sin episodios" : ""));
        Intent open = new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .setData(Uri.parse("podcast-widget://playlist/" + id));
        if (list != null) open.putExtra("widget_playlist", list.optString("id"));
        PendingIntent target = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        view.setOnClickPendingIntent(R.id.list_title, target);
        for (int row : rows) view.setOnClickPendingIntent(row, target);
        Intent next = new Intent(context, WidgetActions.class).setAction("next-list").putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        view.setOnClickPendingIntent(R.id.list_next, PendingIntent.getBroadcast(context, id, next, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        manager.updateAppWidget(id, view);
    }
}

