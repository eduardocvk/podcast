package com.eduardocvk.podcast;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class PlaylistWidgetService extends RemoteViewsService {
    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext(), intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1));
    }

    static final class Factory implements RemoteViewsFactory {
        private final Context context;
        private final int id;
        private final List<JSONObject> entries = new ArrayList<>();
        private String listId;
        private boolean compact;

        Factory(Context context, int id) { this.context = context; this.id = id; }
        @Override public void onCreate() { }
        @Override public void onDataSetChanged() {
            entries.clear();
            compact = PlaylistWidget.compact(context, id);
            JSONObject list = PlaylistWidget.selectedPlaylist(context);
            if (list == null) return;
            listId = list.optString("id");
            JSONArray items = list.optJSONArray("entries");
            JSONObject current = PlaylistWidget.playback().optJSONObject("episode");
            String key = current == null ? "" : current.optString("key");
            if (items == null) return;
            for (int i = 0; i < items.length(); i++) {
                JSONObject entry = items.optJSONObject(i);
                if (entry != null && !key.equals(entry.optString("key"))) entries.add(entry);
            }
        }
        @Override public void onDestroy() { entries.clear(); }
        @Override public int getCount() { return entries.size(); }
        @Override public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= entries.size()) return null;
            JSONObject entry = entries.get(position);
            RemoteViews view = new RemoteViews(context.getPackageName(), WidgetBridge.dark(context) ? R.layout.playlist_widget_row_dark : R.layout.playlist_widget_row);
            String key = entry.optString("key");
            int gap = PlaylistWidget.dp(context, compact ? 7 : 11);
            view.setViewPadding(R.id.row_content, 0, gap, 0, gap);
            view.setViewVisibility(R.id.row_divider, position == 0 ? View.GONE : View.VISIBLE);
            view.setTextViewText(R.id.row_title, entry.optString("title", "Episodio"));
            view.setTextViewText(R.id.row_podcast, entry.optString("podcast", "Podcast"));
            view.setTextViewText(R.id.row_duration, PlaylistWidget.duration(entry.optLong("duration")));
            boolean downloaded = EpisodeDownloads.get(context).downloaded(key);
            view.setViewVisibility(R.id.row_download, downloaded ? View.VISIBLE : View.GONE);
            WidgetArtwork.bind(context, view, R.id.row_artwork, entry.optString("artwork"));
            Intent fill = new Intent().putExtra("playlist_id", listId).putExtra("episode_key", key);
            view.setOnClickFillInIntent(R.id.row_root, fill);
            view.setOnClickFillInIntent(R.id.row_play, new Intent(fill).putExtra("play_only", true));
            return view;
        }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
    }
}
