package com.eduardocvk.podcast;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Toast;

final class FloatingPlayer extends LinearLayout {
    private static final int TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
    private static final int MINT = 0xff99ebd6, INK = 0xff102528;
    private final WindowManager manager;
    private final WindowManager.LayoutParams window;
    private final SharedPreferences prefs;
    private final ImageButton cover, back, toggle, forward, close;
    private final int slop;
    private boolean shown, compact, dragging;
    private Boolean active;
    private float downX, downY;
    private int startX, startY, limitX, limitY;

    static FloatingPlayer create(Context context) {
        if (Build.VERSION.SDK_INT >= 30) {
            Display display = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if (display != null) context = context.createDisplayContext(display).createWindowContext(TYPE, null);
        }
        return new FloatingPlayer(context);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private GradientDrawable pill(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(28));
        return shape;
    }

    FloatingPlayer(Context context) {
        super(context);
        manager = context.getSystemService(WindowManager.class);
        prefs = context.getSharedPreferences("floating-player", Context.MODE_PRIVATE);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        window = new WindowManager.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                TYPE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        window.gravity = Gravity.TOP | Gravity.LEFT;
        window.setTitle("Total Podcast");
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable surface = pill(INK);
        surface.setStroke(dp(1), 0xff466463);
        setBackground(surface);
        cover = button(R.drawable.podcast_icon, "Abrir Total Podcast", 40, 0, v -> {
            Intent intent = new Intent(getContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            getContext().startActivity(intent);
            dismiss();
        });
        cover.setClipToOutline(true);
        cover.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        cover.setOnLongClickListener(v -> {
            setCompact(!compact);
            prefs.edit().putBoolean("compact", compact).apply();
            place();
            return true;
        });
        back = button(R.drawable.ic_floating_rewind, "Retroceder 30 segundos", 44, 9,
                v -> PlaybackService.control(service -> service.skip(-30)));
        toggle = button(android.R.drawable.ic_media_play, "Reproducir", 40, 6,
                v -> PlaybackService.control(PlaybackService::toggle));
        toggle.setColorFilter(INK);
        toggle.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000), pill(MINT), null));
        forward = button(R.drawable.ic_floating_forward, "Avanzar 30 segundos", 44, 9,
                v -> PlaybackService.control(service -> service.skip(30)));
        close = button(android.R.drawable.ic_menu_close_clear_cancel, "Cerrar barra sin parar el audio", 36, 8,
                v -> dismiss());
        close.setColorFilter(0xffc2d7d4);
        setCompact(prefs.getBoolean("compact", false));
    }

    private ImageButton button(int icon, String label, int width, int pad, OnClickListener action) {
        ImageButton button = new ImageButton(getContext());
        button.setContentDescription(label);
        button.setImageResource(icon);
        button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        button.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), pill(INK), null));
        button.setOnClickListener(action);
        addView(button, new LayoutParams(dp(width), dp(40)));
        return button;
    }

    private void setCompact(boolean small) {
        compact = small;
        int visibility = small ? GONE : VISIBLE;
        back.setVisibility(visibility);
        forward.setVisibility(visibility);
        close.setVisibility(visibility);
        cover.setContentDescription(small ? "Abrir Total Podcast. Mantén para ampliar." : "Abrir Total Podcast. Mantén para reducir.");
    }

    void artwork(Bitmap image, String title) {
        if (image == null) cover.setImageResource(R.drawable.podcast_icon);
        else cover.setImageBitmap(image);
        cover.setContentDescription("Abrir Total Podcast · " + title + ". Mantén pulsado para cambiar el tamaño.");
    }

    void playing(boolean playing) {
        if (active != null && active == playing) return;
        active = playing;
        toggle.setContentDescription(playing ? "Pausar" : "Reproducir");
        toggle.setImageResource(playing ? R.drawable.ic_floating_pause : android.R.drawable.ic_media_play);
    }

    boolean show() {
        if (!Settings.canDrawOverlays(getContext())) return unavailable();
        if (shown) return true;
        place();
        try {
            manager.addView(this, window);
            shown = true;
            return true;
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException denied) {
            return unavailable();
        }
    }

    private boolean unavailable() {
        Toast.makeText(getContext(), "No se puede mostrar la barra. Usa los controles de la notificación.", Toast.LENGTH_LONG).show();
        return false;
    }

    void dismiss() {
        if (!shown) return;
        shown = false;
        manager.removeViewImmediate(this);
    }

    private void place() {
        Point screen = new Point();
        manager.getDefaultDisplay().getSize(screen);
        measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        limitX = Math.max(0, screen.x - getMeasuredWidth());
        limitY = Math.max(0, screen.y - getMeasuredHeight());
        move(Math.round(limitX * prefs.getFloat("x", 0.06f)), Math.round(limitY * prefs.getFloat("y", 0.64f)));
    }

    private void move(int x, int y) {
        window.x = Math.min(limitX, Math.max(0, x));
        window.y = Math.min(limitY, Math.max(0, y));
        if (shown) manager.updateViewLayout(this, window);
    }

    @Override protected void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (shown) post(this::place);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
            startX = window.x;
            startY = window.y;
            dragging = false;
        }
        float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
        if (action == MotionEvent.ACTION_MOVE) {
            if (!dragging && dx * dx + dy * dy > slop * slop) {
                dragging = true;
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
            }
            if (dragging) move(startX + Math.round(dx), startY + Math.round(dy));
        }
        if (dragging) {
            if (action == MotionEvent.ACTION_UP) {
                prefs.edit().putFloat("x", (float) window.x / Math.max(1, limitX))
                        .putFloat("y", (float) window.y / Math.max(1, limitY)).apply();
            }
            return true;
        }
        return super.dispatchTouchEvent(event) || action == MotionEvent.ACTION_DOWN;
    }
}
