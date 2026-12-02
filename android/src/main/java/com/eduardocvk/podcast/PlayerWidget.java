package com.eduardocvk.podcast;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import org.json.JSONException;
import org.json.JSONObject;

public final class PlayerWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) update(context, manager, id);
    }
    static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, PlayerWidget.class))) update(context, manager, id);
    }
    private static PendingIntent action(Context context, String command, int id) {
        Intent intent = new Intent(context, WidgetActions.class).setAction(command).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(context, id * 4 + ("toggle".equals(command) ? 1 : "back".equals(command) ? 2 : 3), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private static void update(Context context, AppWidgetManager manager, int id) {
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.player_widget);
        JSONObject episode = null;
        boolean playing = false;
        try { JSONObject state = new JSONObject(PlaybackService.state); episode = state.optJSONObject("episode"); playing = state.optBoolean("playing"); }
        catch (JSONException ignored) { }
        view.setTextViewText(R.id.player_title, episode == null ? "Abre Total Podcast" : episode.optString("title", "Podcast"));
        view.setTextViewText(R.id.player_subtitle, episode == null ? "Selecciona un episodio" : episode.optString("podcast", "Podcast"));
        if (episode != null) {
            android.graphics.Bitmap image = WidgetArtwork.get(context, episode.optString("artwork"));
            if (image != null) view.setImageViewBitmap(R.id.player_artwork, image);
        }
        view.setImageViewResource(R.id.player_toggle, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        view.setContentDescription(R.id.player_toggle, playing ? "Pausar" : "Reproducir");
        PendingIntent open = PendingIntent.getActivity(context, id, new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        view.setOnClickPendingIntent(R.id.player_open, open);
        view.setOnClickPendingIntent(R.id.player_toggle, episode == null ? open : action(context, "toggle", id));
        view.setOnClickPendingIntent(R.id.player_back, episode == null ? open : action(context, "back", id));
        view.setOnClickPendingIntent(R.id.player_forward, episode == null ? open : action(context, "forward", id));
        manager.updateAppWidget(id, view);
    }
}

