package com.eduardocvk.podcast;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

class PlaybackBridge {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());

    PlaybackBridge(Context context) {
        this.context = context.getApplicationContext();
    }

    @JavascriptInterface public boolean load(String payload, int index, float speed) {
        try {
            JSONArray input = new JSONArray(payload);
            List<JSONObject> episodes = new ArrayList<>();
            for (int i = 0; i < input.length(); i++) {
                JSONObject entry = input.getJSONObject(i);
                if (entry.getString("key").isEmpty() || entry.getString("audio").isEmpty()) return false;
                episodes.add(entry);
            }
            if (index < 0 || index >= episodes.size() || !PlaybackService.validSpeed(speed)) return false;
            main.post(() -> PlaybackService.load(context, episodes, index, speed));
            return true;
        } catch (JSONException exception) {
            return false;
        }
    }

    @JavascriptInterface public void defaults(float rate, String rates) {
        if (PlaybackService.validSpeed(rate) && rates != null && rates.length() <= 1000000) {
            PlaybackResume.defaults(context, rate, rates);
        }
    }

    @JavascriptInterface public String statistics() { return ListeningLog.get(context).read(); }
    @JavascriptInterface public String state() { return PlaybackService.state; }
    @JavascriptInterface public void playNext(String key) {
        main.post(() -> PlaybackService.control(service -> service.playNextIfCurrent(key)));
    }
    @JavascriptInterface public void toggle() { main.post(() -> PlaybackService.control(PlaybackService::toggle)); }
    @JavascriptInterface public void close(boolean save) { main.post(() -> PlaybackService.close(save)); }
    @JavascriptInterface public void skip(int seconds) { main.post(() -> PlaybackService.control(service -> service.skip(seconds))); }
    @JavascriptInterface public void seek(double seconds) {
        if (Double.isFinite(seconds)) main.post(() -> PlaybackService.control(service -> service.seek(Math.round(seconds * 1000))));
    }
    @JavascriptInterface public void speed(float rate) {
        if (PlaybackService.validSpeed(rate)) main.post(() -> PlaybackService.control(service -> service.setSpeed(rate)));
    }

    @JavascriptInterface public String progress() {
        JSONArray out = new JSONArray();
        synchronized (PlaybackBridge.class) {
            for (Object value : journal(context).getAll().values()) {
                try { out.put(new JSONObject((String) value)); }
                catch (JSONException ignored) { }
            }
        }
        return out.toString();
    }

    @JavascriptInterface public void acknowledge(String payload) {
        synchronized (PlaybackBridge.class) {
            SharedPreferences journal = journal(context);
            try {
                JSONObject versions = new JSONObject(payload);
                SharedPreferences.Editor edit = journal.edit();
                for (String key : journal.getAll().keySet()) {
                    if (!versions.has(key)) continue;
                    JSONObject entry = new JSONObject(journal.getString(key, "{}"));
                    if (versions.getLong(key) == entry.optLong("updatedAt")) edit.remove(key);
                }
                edit.apply();
            } catch (JSONException ignored) { }
        }
    }

    static synchronized void remember(Context context, JSONObject episode, long position, boolean complete) {
        SharedPreferences journal = journal(context);
        try {
            JSONObject item = new JSONObject(episode.toString());
            String key = item.getString("key");
            item.remove("resume");
            item.remove("download");
            if (!complete) item.remove("playlistId");
            JSONObject previous = new JSONObject(journal.getString(key, "{}"));
            item.put("position", position / 1000.0).put("complete", complete)
                    .put("updatedAt", Math.max(System.currentTimeMillis(), previous.optLong("updatedAt") + 1));
            Map<String, ?> records = journal.getAll();
            SharedPreferences.Editor edit = journal.edit().putString(key, item.toString());
            if (records.size() >= 250 && !records.containsKey(key)) {
                String oldest = null;
                long timestamp = Long.MAX_VALUE;
                for (Map.Entry<String, ?> entry : records.entrySet()) {
                    long updated = new JSONObject((String) entry.getValue()).optLong("updatedAt");
                    if (updated < timestamp) {
                        oldest = entry.getKey();
                        timestamp = updated;
                    }
                }
                if (oldest != null) edit.remove(oldest);
            }
            edit.apply();
        } catch (JSONException ignored) { }
    }

    private static SharedPreferences journal(Context context) {
        return context.getSharedPreferences("podcast-playback-progress", Context.MODE_PRIVATE);
    }
}
