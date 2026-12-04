package com.eduardocvk.podcast;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.os.Build;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class BluetoothPlayback {
    private static final String PREFS = "podcast-bluetooth";
    private static final String SELECTED = "selected";
    private static final Map<String, Long> RECENT = new HashMap<>();

    static boolean permitted(Context context) {
        return Build.VERSION.SDK_INT < 31 ||
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    static Set<String> selected(Context context) {
        return new HashSet<>(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(SELECTED, new HashSet<>()));
    }

    static void select(Context context, String address, boolean enabled) {
        String key = address.toUpperCase(Locale.ROOT);
        Set<String> addresses = selected(context);
        if (enabled) {
            addresses.add(key);
            RECENT.put(key, SystemClock.elapsedRealtime());
        } else {
            addresses.remove(key);
            RECENT.remove(key);
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(SELECTED, addresses).apply();
    }

    static BluetoothAdapter adapter(Context context) {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    static boolean mediaOutput(AudioDeviceInfo output) {
        int type = output.getType();
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_HEARING_AID ||
                type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                type == AudioDeviceInfo.TYPE_BLE_SPEAKER;
    }

    static void connected(Context context, String address) {
        if (address == null || !BluetoothAdapter.checkBluetoothAddress(address.toUpperCase(Locale.ROOT)) || !permitted(context)) return;
        String key = address.toUpperCase(Locale.ROOT);
        if (!selected(context).contains(key)) return;
        long now = SystemClock.elapsedRealtime();
        Long recent = RECENT.get(key);
        if (recent != null && now - recent < 8000) return;
        RECENT.put(key, now);
        PlaybackService.resumeForBluetooth(context);
    }

    static void disconnected(String address) {
        if (address != null) RECENT.remove(address.toUpperCase(Locale.ROOT));
    }

    static void routesAdded(Context context, AudioDeviceInfo[] outputs) {
        if (Build.VERSION.SDK_INT < 28) return;
        for (AudioDeviceInfo output : outputs) if (mediaOutput(output)) connected(context, output.getAddress());
    }
}
