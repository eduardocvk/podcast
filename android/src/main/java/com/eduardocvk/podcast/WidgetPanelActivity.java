package com.eduardocvk.podcast;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import org.json.JSONObject;

/** Small, independent panels above the launcher. Playback remains owned by the service. */
public final class WidgetPanelActivity extends Activity {
    static final String SPEED = "widget-speed", QUEUE = "widget-queue";
    private LinearLayout panel;
    private TextView value, minus, plus;
    private ListView list;
    private QueueAdapter adapter;
    private int selected = -1;
    private boolean playing;

    private int dp(int size) { return PlaylistWidget.dp(this, size); }

    private int widgetColor(int attr) {
        android.util.TypedValue value = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, value, true);
        return value.data;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(widgetColor(color));
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private TextView button(String text, String description, View.OnClickListener click) {
        TextView view = label(text, 23, R.attr.playlist_mint);
        view.setContentDescription(description);
        view.setGravity(Gravity.CENTER);
        view.setBackgroundResource(R.drawable.playlist_button);
        view.setOnClickListener(click);
        view.setFocusable(true);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        return view;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getTheme().applyStyle(WidgetBridge.dark(this) ? R.style.WidgetDark : R.style.WidgetLight, true);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        boolean speed = SPEED.equals(getIntent().getAction());
        if (!speed && !QUEUE.equals(getIntent().getAction())) { finish(); return; }
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.playlist_panel);
        panel.setPadding(dp(16), dp(15), dp(16), dp(16));
        LinearLayout header = new LinearLayout(this);
        TextView title = label(speed ? "Velocidad de reproducción" : "Cola de reproducción", 17, R.attr.playlist_ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(false);
        title.setMaxLines(2);
        header.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        header.addView(button("×", "Cerrar", v -> finish()));
        panel.addView(header);
        if (speed) {
            LinearLayout step = new LinearLayout(this);
            step.setGravity(Gravity.CENTER);
            step.setPadding(0, dp(18), 0, dp(12));
            minus = button("−", "Bajar velocidad", v -> adjust(-1));
            plus = button("+", "Subir velocidad", v -> adjust(1));
            value = label("", 24, R.attr.playlist_mint);
            value.setGravity(Gravity.CENTER);
            value.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            step.addView(minus);
            step.addView(value, dp(96), dp(48));
            step.addView(plus);
            panel.addView(step);
        } else {
            list = new ListView(this);
            list.setDivider(new ColorDrawable(widgetColor(R.attr.playlist_line)));
            list.setDividerHeight(dp(1));
            list.setPadding(0, dp(8), 0, 0);
            adapter = new QueueAdapter();
            list.setAdapter(adapter);
            list.setOnItemClickListener((parent, view, position, id) -> {
                JSONObject expected = (JSONObject) view.getTag();
                PlaybackService.control(service -> service.selectFromWidget(position, expected));
                finish();
            });
            panel.addView(list, new LinearLayout.LayoutParams(-1, -2));
        }
        setContentView(panel);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        getWindow().setLayout(Math.min(dp(380), getResources().getDisplayMetrics().widthPixels - dp(24)), -2);
        setFinishOnTouchOutside(true);
    }

    static float nextSpeed(float rate, int direction) {
        return Math.max(5, Math.min(20, Math.round(rate * 10) + direction)) / 10f;
    }

    private void adjust(int direction) {
        PlaybackService service = PlaybackService.widgetSession();
        if (service == null) { finish(); return; }
        service.setSpeed(nextSpeed(service.currentSpeed(), direction));
        displaySpeed(service.currentSpeed());
    }

    private void displaySpeed(float rate) {
        String text = PlayerWidget.speedLabel(rate);
        if (text.contentEquals(value.getText())) return;
        value.setText(text);
        minus.setEnabled(rate > 0.5f);
        plus.setEnabled(rate < 2f);
        minus.setAlpha(minus.isEnabled() ? 1f : .35f);
        plus.setAlpha(plus.isEnabled() ? 1f : .35f);
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            PlaybackService service = PlaybackService.widgetSession();
            if (service == null) {
                Toast.makeText(WidgetPanelActivity.this, "Abre primero un episodio.", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            if (list == null) displaySpeed(service.currentSpeed());
            else {
                List<JSONObject> queue = service.widgetQueue();
                boolean changed = adapter.items == null || adapter.items.size() != queue.size()
                        || adapter.items.get(selected) != queue.get(service.queueIndex());
                boolean scroll = selected != service.queueIndex() || changed;
                boolean update = scroll || playing != service.isPlaying();
                selected = service.queueIndex();
                playing = service.isPlaying();
                adapter.items = queue;
                if (update) adapter.notifyDataSetChanged();
                if (scroll) list.setSelection(selected);
                for (int i = 0; i < list.getChildCount(); i++) {
                    View row = list.getChildAt(i);
                    if (row instanceof QueueRow) ((QueueRow) row).loadArt();
                }
            }
            panel.postDelayed(this, 1000);
        }
    };

    @Override protected void onResume() {
        super.onResume();
        if (panel != null) refresh.run();
    }

    @Override protected void onPause() {
        if (panel != null) panel.removeCallbacks(refresh);
        super.onPause();
    }

    private final class QueueAdapter extends BaseAdapter {
        List<JSONObject> items;
        public int getCount() { return items == null ? 0 : items.size(); }
        public JSONObject getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View convert, ViewGroup parent) {
            QueueRow row = convert instanceof QueueRow ? (QueueRow) convert : new QueueRow();
            row.bind(getItem(i), i == selected);
            return row;
        }
    }

    private final class QueueRow extends LinearLayout {
        final ImageView cover = new ImageView(getContext());
        final ImageView action = new ImageView(getContext());
        final TextView title = label("", 14, R.attr.playlist_ink);
        boolean loaded;

        QueueRow() {
            super(WidgetPanelActivity.this);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(0, dp(8), 0, dp(8));
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundResource(R.drawable.playlist_cover);
            cover.setClipToOutline(true);
            addView(cover, dp(40), dp(40));
            title.setPadding(dp(10), 0, dp(8), 0);
            addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            action.setColorFilter(widgetColor(R.attr.playlist_mint));
            addView(action, dp(22), dp(22));
        }

        void bind(JSONObject episode, boolean current) {
            setTag(episode);
            title.setText(episode.optString("title"));
            title.setTextColor(widgetColor(current ? R.attr.playlist_mint : R.attr.playlist_ink));
            action.setImageResource(current && playing ? R.drawable.ic_floating_pause : R.drawable.playlist_play);
            setContentDescription((current && playing ? "Pausar " : "Reproducir ") + title.getText());
            loaded = false;
            cover.setImageResource(R.drawable.podcast_icon);
            loadArt();
        }

        void loadArt() {
            if (loaded) return;
            String address = ((JSONObject) getTag()).optString("artwork");
            android.graphics.Bitmap image = WidgetArtwork.get(getContext(), address);
            if (image != null) cover.setImageBitmap(image);
            loaded = image != null || address.isEmpty();
        }
    }
}
