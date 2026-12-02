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
                            .put("title", title.substring(0, Math.min(300, title.length())))
                            .put("podcast", podcast.substring(0, Math.min(300, podcast.length())))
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

