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
    static void refreshProgress(Context context) {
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

    private static void update(Context context, AppWidgetManager manager, int id) {
        JSONObject list = selectedPlaylist(context);
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.playlist_widget);
        Intent open = new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .setData(Uri.parse("podcast-widget://playlist/" + id));
        open.putExtra("widget_playlist", list == null ? "podcast-default-global" : list.optString("id"));
        PendingIntent target = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        view.setOnClickPendingIntent(R.id.list_title, target);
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

