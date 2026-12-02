package com.eduardocvk.podcast;

import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class WidgetActions extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if ("toggle".equals(action)) PlaybackService.control(PlaybackService::toggle);
        else if ("back".equals(action)) PlaybackService.control(service -> service.skip(-15));
        else if ("forward".equals(action)) PlaybackService.control(service -> service.skip(30));
        else if ("next-list".equals(action)) PlaylistWidget.next(context, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID));
        else if ("play-row".equals(action) || "play-first".equals(action)) play(context, intent, "play-first".equals(action));
    }

    private void play(Context context, Intent intent, boolean first) {
        int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        JSONObject list = PlaylistWidget.selected(context, id);
        if (list == null || (!first && !list.optString("id").equals(intent.getStringExtra("playlist_id")))) return;
        JSONArray entries = list.optJSONArray("entries");
        if (entries == null || entries.length() == 0) { Toast.makeText(context, "La playlist está vacía.", Toast.LENGTH_SHORT).show(); return; }
        JSONObject firstEntry = entries.optJSONObject(0);
        if (firstEntry == null) { Toast.makeText(context, "Abre Total Podcast para actualizar el widget.", Toast.LENGTH_SHORT).show(); return; }
        String key = first ? firstEntry.optString("key") : intent.getStringExtra("episode_key");
        if (key == null || key.isEmpty()) return;
        try {
            JSONObject state = new JSONObject(PlaybackService.state), current = state.optJSONObject("episode");
            if (current != null && key.equals(current.optString("key"))) { PlaybackService.control(PlaybackService::toggle); return; }
            List<JSONObject> queue = new ArrayList<>();
            int position = -1;
            android.content.SharedPreferences journal = context.getSharedPreferences("podcast-playback-progress", Context.MODE_PRIVATE);
            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.optJSONObject(i);
                if (item == null) continue;
                JSONObject copy = new JSONObject(item.toString());
                String episodeKey = copy.optString("key");
                String saved = journal.getString(episodeKey, null);
                if (saved != null) {
                    JSONObject recent = new JSONObject(saved);
                    if (recent.optLong("updatedAt") > copy.optLong("resumeAt")) copy.put("resume", recent.optBoolean("complete") ? 0 : recent.optDouble("position", 0));
                }
                copy.put("download", EpisodeDownloads.sha256(episodeKey));
                if (key.equals(episodeKey)) position = queue.size();
                queue.add(copy);
            }
            if (position >= 0) {
                PlaybackService.load(context, queue, position, 1f);
                if (PlaybackService.state.contains("Abre Total Podcast para iniciar")) Toast.makeText(context, "Abre Total Podcast para iniciar la reproducción.", Toast.LENGTH_LONG).show();
            }
        } catch (Exception exception) { Toast.makeText(context, "No se pudo iniciar el episodio.", Toast.LENGTH_SHORT).show(); }
    }
}

