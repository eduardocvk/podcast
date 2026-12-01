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
        if (payload == null || payload.length() > 100000) return;
        try {
            JSONArray input = new JSONArray(payload), safe = new JSONArray();
            for (int i = 0; i < Math.min(input.length(), 150); i++) {
                JSONObject list = input.getJSONObject(i);
                String id = list.getString("id"), name = list.getString("name");
                if (id.length() > 100 || name.length() > 80) continue;
                JSONArray titles = list.getJSONArray("entries"), output = new JSONArray();
                for (int j = 0; j < Math.min(titles.length(), 3); j++) output.put(titles.getString(j).substring(0, Math.min(300, titles.getString(j).length())));
                safe.put(new JSONObject().put("id", id).put("name", name).put("entries", output));
            }
            context.getSharedPreferences("podcast-widgets", 0).edit().putString("lists", safe.toString()).apply();
            main.post(() -> PlaylistWidget.refresh(context));
        } catch (JSONException ignored) { }
    }
}

