package com.eduardocvk.podcast;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlaylistWidgetService extends RemoteViewsService {
    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext(), intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID));
    }
    private static final class Factory implements RemoteViewsFactory {
        private final Context context;
        private final int widgetId;
        private JSONArray entries = new JSONArray();
        private String listId = "", currentKey = "";
        private boolean playing;
        Factory(Context context, int widgetId) { this.context = context; this.widgetId = widgetId; }
        @Override public void onCreate() { }
        @Override public void onDataSetChanged() {
            JSONObject list = PlaylistWidget.selected(context, widgetId);
            listId = list == null ? "" : list.optString("id");
            entries = list == null ? new JSONArray() : list.optJSONArray("entries");
            if (entries == null) entries = new JSONArray();
            currentKey = ""; playing = false;
            try {
                JSONObject state = new JSONObject(PlaybackService.state), episode = state.optJSONObject("episode");
                if (episode != null) currentKey = episode.optString("key");
                playing = state.optBoolean("playing");
            } catch (JSONException ignored) { }
        }
        @Override public void onDestroy() { entries = new JSONArray(); }
        @Override public int getCount() { return entries.length() > 0 && entries.optJSONObject(0) == null ? 0 : entries.length(); }
        @Override public RemoteViews getViewAt(int position) {
            JSONObject entry = entries.optJSONObject(position);
            if (entry == null) return null;
            RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.playlist_widget_row);
            String key = entry.optString("key");
            boolean isPlaying = playing && key.equals(currentKey);
            view.setTextViewText(R.id.row_title, entry.optString("title", "Episodio"));
            view.setTextViewText(R.id.row_podcast, entry.optString("podcast", "Podcast"));
            android.graphics.Bitmap image = WidgetArtwork.get(context, entry.optString("artwork"));
            if (image != null) view.setImageViewBitmap(R.id.row_artwork, image);
            view.setImageViewResource(R.id.row_play, isPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
            view.setContentDescription(R.id.row_play, isPlaying ? "Pausar episodio" : "Reproducir episodio");
            Intent fill = new Intent().putExtra("playlist_id", listId).putExtra("episode_key", key);
            view.setOnClickFillInIntent(R.id.row_root, fill);
            view.setOnClickFillInIntent(R.id.row_play, fill);
            return view;
        }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
    }
}

