package com.eduardocvk.podcast;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothLeAudio;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BluetoothAudioReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if ((!BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action) &&
                !BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED.equals(action)) ||
                !BluetoothPlayback.permitted(context) || BluetoothPlayback.selected(context).isEmpty()) return;
        BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (device == null) return;
        try {
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) return;
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            if (state == BluetoothProfile.STATE_CONNECTED) BluetoothPlayback.connected(context, device.getAddress());
            else if (state == BluetoothProfile.STATE_DISCONNECTED) BluetoothPlayback.disconnected(device.getAddress());
        } catch (SecurityException ignored) {
            // The permission may have been withdrawn after delivery of the broadcast.
        }
    }
}
