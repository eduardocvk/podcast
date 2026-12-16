package com.eduardocvk.podcast;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.RemoteViews;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "mdpi")
public class PlaylistWidgetTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final JSONArray entries = new JSONArray();
    private final PlaylistWidgetService.Factory rows = new PlaylistWidgetService.Factory(context, 1);

    @Before public void init() throws Exception {
        for (int i = 0; i < 3; i++) entries.put(new JSONObject().put("key", "e" + i).put("title", "Episodio " + i)
                .put("audio", "https://example.test/" + i).put("podcast", "Programa").put("duration", 1500));
        JSONObject list = new JSONObject().put("id", "global").put("name", "Global").put("entries", entries);
        new WidgetBridge(context).savePlaylists(new JSONArray().put(list).toString());
        setCurrent(1, true);
    }

    private void setCurrent(int index, boolean playing) throws Exception {
        PlaybackService.state = new JSONObject().put("episode", entries.getJSONObject(index)).put("playing", playing)
                .put("position", 600).put("duration", 1500).toString();
    }

    @After public void cleanup() { PlaybackService.state = "{}"; }

    private View inflate(RemoteViews remote, int width, int height) {
        View view = remote.apply(context, new FrameLayout(context));
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        return view;
    }

    private String text(View view, int id) { return ((TextView) view.findViewById(id)).getText().toString(); }

    @Test public void fixedPlayerAndQueue() throws Exception {
        View view = inflate(PlaylistWidget.layout(context, 1, false, false), 380, 348);
        assertEquals("3 episodios · 1 h 15 min", text(view, R.id.list_summary));
        assertEquals("Episodio 1", text(view, R.id.list_episode));
        assertTrue(view.findViewById(R.id.list_items).getHeight() >= 3 * 62);
        assertEquals("−15:00", text(view, R.id.list_remaining));
        assertEquals(400, ((ProgressBar) view.findViewById(R.id.list_progress)).getProgress());
        for (int id : new int[]{R.id.list_header, R.id.list_art, R.id.list_toggle, R.id.list_back, R.id.list_forward}) {
            assertTrue(view.findViewById(id).hasOnClickListeners());
        }
        assertEquals("Pausar", view.findViewById(R.id.list_toggle).getContentDescription());
        assertTrue(view.findViewById(R.id.list_items).getTop() >= view.findViewById(R.id.list_now).getBottom());
        rows.onDataSetChanged();
        assertEquals(2, rows.getCount());
        assertEquals("Episodio 0", text(inflate(rows.getViewAt(0), 360, 62), R.id.row_title));
        View last = inflate(rows.getViewAt(1), 360, 62);
        assertEquals("Episodio 2", text(last, R.id.row_title));
        assertEquals("25:00", text(last, R.id.row_duration));
        setCurrent(2, false);
        rows.onDataSetChanged();
        assertEquals("Episodio 1", text(inflate(rows.getViewAt(1), 360, 62), R.id.row_title));
        assertEquals("Reproducir", inflate(PlaylistWidget.layout(context, 1, false, false), 360, 320)
                .findViewById(R.id.list_toggle).getContentDescription());
    }

    @Test @Config(qualifiers="night-mdpi") public void compactControlsFitAndIdleShowsAll() {
        for (int width : new int[]{220, 280, 320, 390}) {
            View view = inflate(PlaylistWidget.layout(context, 1, true, width < 315), width, 210);
            for (int control : new int[]{R.id.list_back, R.id.list_toggle, R.id.list_forward, R.id.list_episode}) {
                assertTrue(view.findViewById(control).getWidth() >= 12);
            }
            assertTrue(view.findViewById(R.id.list_items).getHeight() >= 54);
        }
        PlaybackService.state = "{}";
        rows.onDataSetChanged();
        assertEquals(3, rows.getCount());
        assertEquals(View.GONE, inflate(PlaylistWidget.layout(context, 1, false, false), 360, 320)
                .findViewById(R.id.list_now).getVisibility());
    }

    @Test public void appThemeOnLightSystem() { verifyTheme(); }

    @Test @Config(qualifiers="night-mdpi") public void appThemeOnDarkSystem() { verifyTheme(); }

    private void verifyTheme() {
        WidgetBridge bridge = new WidgetBridge(context);
        rows.onDataSetChanged();
        for (boolean dark : new boolean[]{false, true, false}) {
            bridge.setTheme(dark ? "dark" : "light");
            int ink = context.getColor(dark ? R.color.playlist_ink_dark : R.color.playlist_ink);
            View list = inflate(PlaylistWidget.layout(context, 1, false, false), 360, 320);
            assertEquals(ink, ((TextView) list.findViewById(R.id.list_title)).getCurrentTextColor());
            View row = inflate(rows.getViewAt(0), 360, 62);
            assertEquals(ink, ((TextView) row.findViewById(R.id.row_title)).getCurrentTextColor());
            for (int height : new int[]{90, 195}) {
                android.os.Bundle options = new android.os.Bundle();
                options.putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
                View view = inflate(PlayerWidget.layout(context, 1, options, false), 360, height);
                assertEquals(ink, ((TextView) view.findViewById(R.id.player_title)).getCurrentTextColor());
            }
        }
    }

    @Test public void downloadBadgeAndUnknownDurations() throws Exception {
        entries.getJSONObject(1).remove("duration");
        assertEquals("3 episodios", PlaylistWidget.summary(entries, false));
        assertEquals("—", PlaylistWidget.duration(0));
        rows.onDataSetChanged();
        File file = new File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_PODCASTS),
                EpisodeDownloads.sha256("e0") + ".audio");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) { out.write(1); }
        View row = inflate(rows.getViewAt(0), 360, 62);
        assertEquals(View.VISIBLE, row.findViewById(R.id.row_download).getVisibility());
        rows.getViewAt(1).reapply(context, row);
        assertEquals(View.GONE, row.findViewById(R.id.row_download).getVisibility());
    }
}
