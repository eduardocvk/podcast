package com.eduardocvk.podcast;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceService;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

public final class BluetoothPresenceService extends CompanionDeviceService {
    private AudioManager audio;
    private final AudioDeviceCallback routes = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) {
            BluetoothPlayback.routesAdded(BluetoothPresenceService.this, devices);
        }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) {
            for (AudioDeviceInfo device : devices) {
                if (BluetoothPlayback.mediaOutput(device)) BluetoothPlayback.disconnected(device.getAddress());
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        audio.registerAudioDeviceCallback(routes, new Handler(Looper.getMainLooper()));
    }

    @Override public void onDeviceAppeared(String address) { routeReady(); }
    @Override public void onDeviceDisappeared(String address) { BluetoothPlayback.disconnected(address); }

    @Override public void onDeviceAppeared(AssociationInfo association) { routeReady(); }
    @Override public void onDeviceDisappeared(AssociationInfo association) {
        if (association.getDeviceMacAddress() != null) BluetoothPlayback.disconnected(association.getDeviceMacAddress().toString());
    }

    private void routeReady() {
        BluetoothPlayback.routesAdded(this, audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS));
    }

    @Override public void onDestroy() {
        audio.unregisterAudioDeviceCallback(routes);
        super.onDestroy();
    }
}
