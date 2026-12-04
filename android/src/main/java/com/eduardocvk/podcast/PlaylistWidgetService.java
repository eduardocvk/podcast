package com.eduardocvk.podcast;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlaylistWidgetService extends RemoteViewsService {
    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext());
    }
    private static final class Factory implements RemoteViewsFactory {
        private final Context context;
        private JSONArray entries = new JSONArray();
        private String listId = "", currentKey = "";
        private boolean playing;
        private long elapsed, duration;
        Factory(Context context) { this.context = context; }
        @Override public void onCreate() { }
        @Override public void onDataSetChanged() {
            JSONObject list = PlaylistWidget.selectedPlaylist(context);
            listId = list == null ? "" : list.optString("id");
            entries = list == null ? new JSONArray() : list.optJSONArray("entries");
            if (entries == null) entries = new JSONArray();
            currentKey = ""; playing = false;
            elapsed = duration = 0;
            try {
                JSONObject state = new JSONObject(PlaybackService.state), episode = state.optJSONObject("episode");
                if (episode != null) currentKey = episode.optString("key");
                playing = state.optBoolean("playing");
                elapsed = Math.round(state.optDouble("position", 0) * 1000);
                duration = Math.round(state.optDouble("duration", 0) * 1000);
            } catch (JSONException ignored) { }
        }
        @Override public void onDestroy() { entries = new JSONArray(); }
        @Override public int getCount() { return entries.length() > 0 && entries.optJSONObject(0) == null ? 0 : entries.length(); }
        @Override public RemoteViews getViewAt(int position) {
            JSONObject entry = entries.optJSONObject(position);
            if (entry == null) return null;
            RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.playlist_widget_row);
            String key = entry.optString("key");
            boolean active = !currentKey.isEmpty() && key.equals(currentKey);
            PlayerWidget.showProgress(view, elapsed, active ? duration : 0,
                    R.id.row_progress_group, R.id.row_progress, R.id.row_remaining);
            view.setTextViewText(R.id.row_title, entry.optString("title", "Episodio"));
            view.setTextViewText(R.id.row_podcast, entry.optString("podcast", "Podcast"));
            android.graphics.Bitmap image = WidgetArtwork.get(context, entry.optString("artwork"));
            if (image != null) view.setImageViewBitmap(R.id.row_artwork, image);
            view.setViewVisibility(R.id.row_play, active ? View.GONE : View.VISIBLE);
            view.setViewVisibility(R.id.row_transport, active ? View.VISIBLE : View.GONE);
            Intent fill = new Intent().putExtra("playlist_id", listId).putExtra("episode_key", key);
            view.setOnClickFillInIntent(R.id.row_root, fill);
            view.setOnClickFillInIntent(R.id.row_play, fill);
            if (active) {
                view.setImageViewResource(R.id.row_toggle, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
                view.setContentDescription(R.id.row_toggle, playing ? "Pausar episodio" : "Reproducir episodio");
                view.setOnClickFillInIntent(R.id.row_toggle, fill);
                view.setOnClickFillInIntent(R.id.row_back, new Intent(fill).putExtra("row_skip", -15));
                view.setOnClickFillInIntent(R.id.row_forward, new Intent(fill).putExtra("row_skip", 30));
            }
            return view;
        }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
    }
}

