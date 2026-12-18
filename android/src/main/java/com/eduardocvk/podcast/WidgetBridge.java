package com.eduardocvk.podcast;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class WidgetBridge {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    WidgetBridge(Context context) { this.context = context.getApplicationContext(); }

    static boolean dark(Context context) {
        return context.getSharedPreferences("podcast-widgets", Context.MODE_PRIVATE).getBoolean("dark", false);
    }

    @JavascriptInterface public void setTheme(String theme) {
        if (!"light".equals(theme) && !"dark".equals(theme)) return;
        boolean dark = "dark".equals(theme);
        android.content.SharedPreferences prefs = context.getSharedPreferences("podcast-widgets", Context.MODE_PRIVATE);
        if (prefs.contains("dark") && dark(context) == dark) return;
        prefs.edit().putBoolean("dark", dark).apply();
        main.post(() -> {
            PlayerWidget.refresh(context);
            PlaylistWidget.refresh(context);
        });
    }

    @JavascriptInterface public String selectedPlaylist() {
        JSONObject list = PlaylistWidget.selectedPlaylist(context);
        return list == null ? "" : list.optString("id");
    }

    @JavascriptInterface public boolean selectPlaylist(String id) {
        if (!PlaylistWidget.selectPlaylist(context, id)) return false;
        main.post(() -> PlaylistWidget.refresh(context));
        return true;
    }

    static void removeFinished(Context context, String listId, String key) {
        if (key.isEmpty()) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("podcast-widgets", Context.MODE_PRIVATE);
        try {
            JSONArray lists = new JSONArray(prefs.getString("lists", "[]"));
            for (int i = 0; i < lists.length(); i++) {
                JSONObject list = lists.getJSONObject(i);
                if (!listId.equals(list.optString("id")) && !"Global".equalsIgnoreCase(list.optString("name").trim())) continue;
                JSONArray entries = list.getJSONArray("entries");
                for (int row = entries.length() - 1; row >= 0; row--) {
                    if (key.equals(entries.getJSONObject(row).optString("key"))) entries.remove(row);
                }
            }
            prefs.edit().putString("lists", lists.toString()).apply();
            PlaylistWidget.refresh(context);
        } catch (JSONException ignored) { }
    }

    @JavascriptInterface public void savePlaylists(String payload) {
        if (payload == null || payload.length() > 16000000) return;
        try {
            JSONArray input = new JSONArray(payload), safe = new JSONArray();
            for (int i = 0; i < Math.min(input.length(), 150); i++) {
                JSONObject list = input.getJSONObject(i);
                String id = list.getString("id"), name = list.getString("name");
                if (id.length() > 100 || name.length() > 80) continue;
                JSONArray titles = list.getJSONArray("entries"), output = new JSONArray();
                for (int j = 0; j < Math.min(titles.length(), 1000); j++) {
                    JSONObject item = titles.getJSONObject(j);
                    String key = item.getString("key"), audio = item.getString("audio");
                    if (key.isEmpty() || key.length() > 12000 || audio.isEmpty() || audio.length() > 4000) continue;
                    String title = item.optString("title", "Episodio"), podcast = item.optString("podcast", "Podcast");
                    output.put(new JSONObject().put("key", key).put("audio", audio)
                            .put("id", item.optString("id"))
                            .put("title", title.substring(0, Math.min(300, title.length())))
                            .put("podcast", podcast.substring(0, Math.min(300, podcast.length())))
                            .put("duration", Math.max(0, Math.min(2000000, item.optLong("duration", 0))))
                            .put("speedFeed", item.optString("speedFeed", ""))
                            .put("artwork", item.optString("artwork", ""))
                            .put("resume", Math.max(0, item.optDouble("resume", 0)))
                            .put("resumeAt", item.optLong("resumeAt", 0)));
                }
                safe.put(new JSONObject().put("id", id).put("name", name).put("entries", output));
            }
            context.getSharedPreferences("podcast-widgets", 0).edit().putString("lists", safe.toString()).apply();
            main.post(() -> PlaylistWidget.refresh(context));
        } catch (JSONException ignored) { }
    }
}

