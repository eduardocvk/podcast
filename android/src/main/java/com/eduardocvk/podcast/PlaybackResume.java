package com.eduardocvk.podcast;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class PlaybackResume {
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("podcast-playback-session", Context.MODE_PRIVATE);
    }

    static void defaults(Context context, float rate, String rates) {
        prefs(context).edit().putFloat("defaultRate", rate).putString("feedRates", rates).apply();
    }

    static float defaultRate(Context context, JSONObject episode) {
        SharedPreferences saved = prefs(context);
        float fallback = saved.getFloat("defaultRate", saved.getFloat("speed", 1f));
        try {
            String feed = episode.optString("speedFeed");
            if (feed.isEmpty()) feed = new JSONArray(episode.getString("key")).optString(0);
            float rate = (float) new JSONObject(saved.getString("feedRates", "{}")).optDouble(feed, fallback);
            if (PlaybackService.validSpeed(rate)) return rate;
        } catch (JSONException ignored) { /* Local audio has no RSS identifier. */ }
        return PlaybackService.validSpeed(fallback) ? fallback : 1f;
    }

    static void queue(Context context, List<JSONObject> entries, int index, float speed) {
        long initial = Math.max(0, Math.round(entries.get(index).optDouble("resume", 0) * 1000));
        prefs(context).edit().putString("queue", new JSONArray(entries).toString())
                .putInt("index", index).putLong("position", initial).putBoolean("complete", false)
                .putFloat("speed", speed).apply();
    }

    static void position(Context context, int index, long millis, boolean complete) {
        prefs(context).edit().putInt("index", index).putLong("position", millis).putBoolean("complete", complete).apply();
    }

    static void speed(Context context, float rate) {
        prefs(context).edit().putFloat("speed", rate).apply();
    }

    static void start(Context context) {
        SharedPreferences saved = prefs(context);
        String previousQueue = saved.getString("queue", null);
        int start = 0;
        String playlistId = null;
        long position = 0;
        JSONArray items;
        try {
            if (previousQueue == null) {
                JSONObject global = PlaylistWidget.global(context);
                items = global == null ? null : global.optJSONArray("entries");
                if (global != null) playlistId = global.optString("id");
            } else {
                items = new JSONArray(previousQueue);
                boolean complete = saved.getBoolean("complete", false);
                start = saved.getInt("index", 0) + (complete ? 1 : 0);
                if (!complete) position = saved.getLong("position", 0);
            }
            if (items == null || start < 0 || start >= items.length()) return;
            List<JSONObject> queue = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                if (previousQueue == null) {
                    item.put("download", EpisodeDownloads.sha256(item.getString("key")));
                    item.put("playlistId", playlistId);
                }
                if (i == start && previousQueue != null && !saved.getBoolean("complete", false))
                    item.put("resume", Math.max(0, position) / 1000.0);
                queue.add(item);
            }
            float preferred = defaultRate(context, queue.get(start));
            float rate = previousQueue != null && !saved.getBoolean("complete", false)
                    ? saved.getFloat("speed", preferred) : preferred;
            PlaybackService.load(context, queue, start, PlaybackService.validSpeed(rate) ? rate : 1f);
        } catch (JSONException | NoSuchAlgorithmException ignored) {
            // An unreadable snapshot is ignored. The user can start an episode in the app.
        }
    }
}
