package com.eduardocvk.podcast;

import android.content.Context;
import android.media.AudioAttributes;
import android.webkit.JavascriptInterface;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LabTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final PlayerFactory bridge = (PlayerFactory) PlayerFactory.bridge(context);
    private final EpisodePlayer.Listener listener = new EpisodePlayer.Listener() {
        public void prepared(EpisodePlayer source) { fail(); }
        public void sought(EpisodePlayer source) { fail(); }
        public void ended(EpisodePlayer source) { fail(); }
        public void failed(EpisodePlayer source, boolean retryable) { fail(); }
    };

    @Test public void overlayRequiresConsentAndCanBeMovedResizedAndClosed() {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        FloatingPlayer view = FloatingPlayer.create(context);
        assertFalse(view.show());
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        try {
            assertTrue(view.show());
            assertTrue(view.show());
            android.view.WindowManager.LayoutParams window = (android.view.WindowManager.LayoutParams) view.getLayoutParams();
            assertEquals(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, window.type);
            assertTrue((window.flags & android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
            int width = view.getMeasuredWidth();
            int height = view.getMeasuredHeight();
            view.layout(0, 0, width, height);
            view.playing(true);
            assertEquals("Pausar", view.getChildAt(2).getContentDescription());
            view.playing(false);
            assertEquals("Reproducir", view.getChildAt(2).getContentDescription());
            int[] taps = {0};
            view.getChildAt(2).setOnClickListener(v -> taps[0]++);
            for (int action : new int[]{0, 2, 1}) {
                android.view.MotionEvent event = android.view.MotionEvent.obtain(0, 10, action,
                        width / 2f, action == 0 ? height / 2f : -5000, 0);
                view.dispatchTouchEvent(event);
                event.recycle();
            }
            assertEquals(0, taps[0]);
            assertEquals(0, window.y);
            assertTrue(view.getChildAt(0).performLongClick());
            assertTrue(view.getMeasuredWidth() < width / 2);
            assertEquals(android.view.View.GONE, view.getChildAt(1).getVisibility());
            assertTrue(view.getChildAt(0).performLongClick());
            assertEquals(width, view.getMeasuredWidth());
            view.getChildAt(4).performClick();
            assertNull(view.getParent());
        } finally {
            view.dismiss();
            org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false);
        }
    }

    @Test public void switchDiscardsWrongPreloadAndKeepsBridge() throws Exception {
        assertTrue(bridge.useExo());
        assertTrue(bridge.getClass().getMethod("state").isAnnotationPresent(JavascriptInterface.class));
        AudioAttributes attributes = new AudioAttributes.Builder().build();
        EpisodePlayer exo = PlayerFactory.create(context, attributes, listener);
        assertTrue(PlayerFactory.accepts(context, exo));
        assertEquals(1.3f, exo.applyRate(1.3f), 0.01f);
        bridge.chooseExo(false);
        assertFalse(PlayerFactory.accepts(context, exo));
        exo.release();
        EpisodePlayer platform = PlayerFactory.create(context, attributes, listener);
        assertTrue(PlayerFactory.accepts(context, platform));
        assertFalse(((PlayerFactory) PlayerFactory.bridge(context)).useExo());
        bridge.chooseExo(true);
        assertFalse(PlayerFactory.accepts(context, platform));
        platform.release();
    }

    @Test public void failuresCountOnceAndCancelledStartsAreIgnored() throws Exception {
        EpisodePlayer player = PlayerFactory.create(context, new AudioAttributes.Builder().build(), listener);
        EpisodePlayer.Probe probe = (EpisodePlayer.Probe) player;
        probe.selected(100, false, false, false);
        probe.cancelMeasurement();
        probe.startupFailed();
        assertEquals("[]", bridge.trials());
        probe.selected(200, false, false, true);
        probe.startupFailed();
        probe.startupFailed();
        JSONArray results = new JSONArray(bridge.trials());
        assertEquals(1, results.length());
        assertEquals(-1, results.getJSONObject(0).getLong("ms"));
        assertTrue(results.getJSONObject(0).getBoolean("retry"));
        player.release();
    }

    @Test public void retainsOnlySixtyAnonymousMeasurements() throws Exception {
        for (int i = 0; i < 63; i++) PlayerFactory.record(context, true, "local", false, i);
        JSONArray results = new JSONArray(bridge.trials());
        assertEquals(60, results.length());
        assertEquals(3, results.getJSONObject(0).getLong("ms"));
        assertEquals(4, results.getJSONObject(0).length());
        bridge.clearTrials();
        assertEquals("[]", bridge.trials());
    }
}
