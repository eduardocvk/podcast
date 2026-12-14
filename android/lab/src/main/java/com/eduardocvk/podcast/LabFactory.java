package com.eduardocvk.podcast;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.webkit.JavascriptInterface;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

// This source set replaces the standard PlayerFactory only for the Lab APK.
final class PlayerFactory extends PlaybackBridge {
    private final SharedPreferences preferences;

    private PlayerFactory(Context context) {
        super(context);
        preferences = prefs(context);
    }
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("audio-lab", Context.MODE_PRIVATE);
    }
    static PlaybackBridge bridge(Context context) { return new PlayerFactory(context); }
    static EpisodePlayer create(Context context, AudioAttributes attributes, EpisodePlayer.Listener listener) {
        return new MeasuredPlayer(context, attributes, listener, prefs(context).getBoolean("exo", true));
    }
    static boolean accepts(Context context, EpisodePlayer player) {
        return player instanceof MeasuredPlayer && ((MeasuredPlayer) player).exo == prefs(context).getBoolean("exo", true);
    }

    @JavascriptInterface public boolean useExo() { return preferences.getBoolean("exo", true); }
    @JavascriptInterface public void chooseExo(boolean value) {
        preferences.edit().putBoolean("exo", value).apply();
    }
    @JavascriptInterface public String trials() { return preferences.getString("results", "[]"); }
    @JavascriptInterface public void clearTrials() {
        synchronized (PlayerFactory.class) { preferences.edit().remove("results").apply(); }
    }

    static synchronized void record(Context context, boolean exo, String mode, boolean retry, long elapsed) {
        SharedPreferences store = prefs(context);
        try {
            JSONArray results = new JSONArray(store.getString("results", "[]"));
            results.put(new JSONObject().put("exo", exo).put("mode", mode).put("ms", elapsed).put("retry", retry));
            while (results.length() > 60) results.remove(0);
            store.edit().putString("results", results.toString()).apply();
        } catch (JSONException invalid) {
            store.edit().remove("results").apply();
        }
    }
}
