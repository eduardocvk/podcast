package com.eduardocvk.podcast;

import static org.junit.Assert.*;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Robolectric;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=34, qualifiers="mdpi")
public class PlayerWidgetTest {
    private String previous;

    @Before public void setup() throws Exception {
        previous = PlaybackService.state;
        PlaybackService.state = new JSONObject().put("episode", new JSONObject().put("title", "El arte de correr sin prisa")
                .put("podcast", "Kilómetros de más").put("key", "e1")).put("speed", 1.2)
                .put("position", 2016).put("duration", 3120).put("playing", true).toString();
    }

    @After public void cleanup() { PlaybackService.state = previous; }

    private View render(int width, int height) {
        Context context = RuntimeEnvironment.getApplication();
        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
        View v = PlayerWidget.layout(context, 42, options, false).apply(context, new FrameLayout(context));
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, width, height);
        return v;
    }

    private void check(int width, int height, boolean large) {
        View v = render(width, height);
        for (int id : new int[]{R.id.player_open, R.id.player_toggle, R.id.player_back, R.id.player_forward}) {
            View button = v.findViewById(id);
            assertTrue(button.hasOnClickListeners());
            assertTrue(button.getWidth() > 0 && button.getHeight() > 0);
        }
        assertEquals("Pausar", v.findViewById(R.id.player_toggle).getContentDescription());
        assertEquals("−18:24", ((TextView)v.findViewById(R.id.player_remaining)).getText().toString());
        assertEquals(646, ((ProgressBar)v.findViewById(R.id.player_progress)).getProgress());
        assertEquals(large, v.findViewById(R.id.player_footer) != null);
        assertEquals(large ? View.VISIBLE : View.GONE, v.findViewById(R.id.player_elapsed).getVisibility());
        if (large) {
            assertEquals("33:36", ((TextView)v.findViewById(R.id.player_elapsed)).getText().toString());
            assertEquals("1,2×", ((TextView)v.findViewById(R.id.player_rate)).getText().toString());
            assertTrue(v.findViewById(R.id.player_rate).hasOnClickListeners());
            assertTrue(v.findViewById(R.id.player_queue).hasOnClickListeners());
        }
    }

    @Test public void resize() {
        check(380, 93, false);
        check(380, 195, true);
        check(280, 130, true);
        check(220, 58, false);
    }

    @Test public void panelsUseCurrentSession() throws Exception {
        PlaybackService service = Robolectric.buildService(PlaybackService.class).get();
        JSONObject first = new JSONObject().put("title", "Uno");
        JSONObject second = new JSONObject().put("title", "Dos");
        ReflectionHelpers.setField(service, "episode", second);
        ReflectionHelpers.setField(service, "queue", java.util.Arrays.asList(first, second));
        ReflectionHelpers.setField(service, "index", 1);
        ReflectionHelpers.setField(service, "speed", 1.2f);
        ReflectionHelpers.setStaticField(PlaybackService.class, "instance", service);
        try {
            for (String action : new String[]{WidgetPanelActivity.SPEED, WidgetPanelActivity.QUEUE}) {
                android.content.Intent intent = new android.content.Intent(RuntimeEnvironment.getApplication(),
                        WidgetPanelActivity.class).setAction(action);
                try (org.robolectric.android.controller.ActivityController<WidgetPanelActivity> controller =
                             Robolectric.buildActivity(WidgetPanelActivity.class, intent).setup()) {
                    WidgetPanelActivity activity = controller.get();
                    assertFalse(activity.isFinishing());
                    if (action.equals(WidgetPanelActivity.SPEED)) {
                        TextView rate = ReflectionHelpers.getField(activity, "value");
                        assertEquals("1,2×", rate.getText().toString());
                    } else {
                        android.widget.ListView list = ReflectionHelpers.getField(activity, "list");
                        assertEquals(2, list.getCount());
                        assertSame(second, list.getItemAtPosition(1));
                    }
                }
            }
        } finally {
            ReflectionHelpers.setStaticField(PlaybackService.class, "instance", null);
        }
    }

    @Test public void speedStepsAndLimits() {
        assertEquals(0.5f, WidgetPanelActivity.nextSpeed(0.5f, -1), 0);
        assertEquals(1.3f, WidgetPanelActivity.nextSpeed(1.2f, 1), 0);
        assertEquals(2f, WidgetPanelActivity.nextSpeed(2f, 1), 0);
    }

    @Test public void empty() {
        PlaybackService.state = "{}";
        View v = render(380, 93);
        assertEquals(View.GONE, v.findViewById(R.id.player_progress_row).getVisibility());
        assertEquals("Reproducir", v.findViewById(R.id.player_toggle).getContentDescription());
    }

    @Test @Config(qualifiers="night-mdpi") public void nightMode() {
        check(380, 93, false);
        check(380, 195, true);
    }

    @Test public void orientationAndExactSize() {
        Context context = RuntimeEnvironment.getApplication();
        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 175);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 90);
        assertEquals(R.layout.player_widget, PlayerWidget.layout(context, 42, options, true).getLayoutId());
        assertEquals(R.layout.player_widget_large, PlayerWidget.layout(context, 42, options, false).getLayoutId());
        java.util.ArrayList<android.util.SizeF> sizes = new java.util.ArrayList<>();
        sizes.add(new android.util.SizeF(360, 92));
        options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes);
        assertEquals(R.layout.player_widget, PlayerWidget.layout(context, 42, options, false).getLayoutId());
    }
}
