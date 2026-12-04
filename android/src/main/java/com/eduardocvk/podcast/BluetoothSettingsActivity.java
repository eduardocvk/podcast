package com.eduardocvk.podcast;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.companion.AssociationRequest;
import android.companion.BluetoothDeviceFilter;
import android.companion.CompanionDeviceManager;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

public final class BluetoothSettingsActivity extends Activity {
    private static final int CONNECT_PERMISSION = 17, ASSOCIATE = 18;
    private final Set<String> connected = new HashSet<>();
    private LinearLayout items;
    private TextView status, feedback;
    private String pendingAddress;
    private BluetoothAdapter adapter;
    private boolean started;
    private int generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) pendingAddress = state.getString("pendingAddress");
        adapter = BluetoothPlayback.adapter(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root);
        setContentView(scroll);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            root.setPadding(dp(18) + insets.getSystemWindowInsetLeft(), dp(12) + insets.getSystemWindowInsetTop(),
                    dp(18) + insets.getSystemWindowInsetRight(), dp(16) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
        Button back = new Button(this);
        back.setText("Volver a Configuración");
        back.setOnClickListener(v -> finish());
        root.addView(back);
        TextView heading = new TextView(this);
        heading.setText("Reproducción por Bluetooth");
        heading.setTextSize(24);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        root.addView(heading);
        TextView help = new TextView(this);
        help.setText("Elige los equipos de audio que podrán iniciar Total Podcast al conectarse. Android puede pedir que confirmes cada equipo.");
        root.addView(help);
        status = new TextView(this);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(status);
        feedback = new TextView(this);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(feedback);
        items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        root.addView(items);
        Button refresh = new Button(this);
        refresh.setText("Actualizar dispositivos");
        refresh.setOnClickListener(v -> refreshDevices());
        root.addView(refresh);
        Button system = new Button(this);
        system.setText("Abrir los ajustes de Bluetooth");
        system.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        root.addView(system);
    }

    @Override protected void onResume() {
        super.onResume();
        started = true;
        refreshDevices();
    }

    @Override protected void onPause() {
        started = false;
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pendingAddress", pendingAddress);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void refreshDevices() {
        int current = ++generation;
        connected.clear();
        renderDevices();
        if (adapter == null || !BluetoothPlayback.permitted(this) || !adapter.isEnabled()) return;
        if (Build.VERSION.SDK_INT >= 28) {
            AudioManager audio = getSystemService(AudioManager.class);
            for (AudioDeviceInfo output : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (BluetoothPlayback.mediaOutput(output)) connected.add(output.getAddress());
            }
        }
        renderDevices();
        queryProfile(BluetoothProfile.A2DP, current);
        queryProfile(BluetoothProfile.HEADSET, current);
        if (Build.VERSION.SDK_INT >= 29) queryProfile(BluetoothProfile.HEARING_AID, current);
        if (Build.VERSION.SDK_INT >= 31) queryProfile(BluetoothProfile.LE_AUDIO, current);
    }

    private void queryProfile(int type, int current) {
        try {
            adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    try {
                        if (current != generation || !started || !BluetoothPlayback.permitted(BluetoothSettingsActivity.this)) return;
                        for (BluetoothDevice device : proxy.getConnectedDevices()) connected.add(device.getAddress());
                        renderDevices();
                    } catch (SecurityException ignored) {
                        status.setText("Android retiró el permiso para consultar Bluetooth.");
                    } finally { adapter.closeProfileProxy(profile, proxy); }
                }
                @Override public void onServiceDisconnected(int profile) { }
            }, type);
        } catch (SecurityException ignored) {
            status.setText("No se pudo consultar el perfil Bluetooth.");
        }
    }

    private void renderDevices() {
        items.removeAllViews();
        if (adapter == null) { status.setText("Este móvil no ofrece Bluetooth."); return; }
        if (!BluetoothPlayback.permitted(this)) {
            status.setText("Permite el acceso a dispositivos cercanos para consultar tus equipos emparejados.");
            Button grant = new Button(this);
            grant.setText("Permitir acceso a Bluetooth");
            grant.setOnClickListener(v -> requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, CONNECT_PERMISSION));
            items.addView(grant);
            return;
        }
        try {
            if (!adapter.isEnabled()) { status.setText("Activa Bluetooth en el móvil."); return; }
            ArrayList<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
            devices.sort(Comparator.comparing((BluetoothDevice device) -> !connected.contains(device.getAddress()))
                    .thenComparing(this::name, String.CASE_INSENSITIVE_ORDER));
            status.setText(devices.isEmpty() ? "Todavía no hay dispositivos emparejados." : "Dispositivos emparejados con el móvil");
            Set<String> selected = BluetoothPlayback.selected(this);
            for (BluetoothDevice device : devices) {
                String address = device.getAddress();
                Switch control = new Switch(this);
                control.setText(name(device) + (connected.contains(address) ? "\nConectado" : ""));
                control.setPadding(0, dp(8), 0, dp(8));
                control.setMinHeight(dp(52));
                control.setChecked(selected.contains(address));
                control.setEnabled(pendingAddress == null);
                control.setOnClickListener(v -> {
                    feedback.setText("");
                    if (control.isChecked()) enable(address);
                    else disable(address);
                    renderDevices();
                });
                items.addView(control);
            }
        } catch (SecurityException ignored) { status.setText("Android retiró el permiso para consultar Bluetooth."); }
    }

    private String name(BluetoothDevice device) {
        String label = device.getName();
        return label == null || label.trim().isEmpty() ? "Dispositivo Bluetooth" : label;
    }

    private void enable(String address) {
        if (Build.VERSION.SDK_INT < 31) {
            BluetoothPlayback.select(this, address, true);
            return;
        }
        CompanionDeviceManager manager = getSystemService(CompanionDeviceManager.class);
        if (manager == null || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
            feedback.setText("Este móvil no permite autorizar el inicio automático en segundo plano.");
            return;
        }
        if (manager.getAssociations().stream().anyMatch(address::equalsIgnoreCase)) {
            enableAssociated(address);
            return;
        }
        pendingAddress = address;
        AssociationRequest request = new AssociationRequest.Builder().setSingleDevice(true)
                .addDeviceFilter(new BluetoothDeviceFilter.Builder().setAddress(address).build()).build();
        try {
            manager.associate(request, new CompanionDeviceManager.Callback() {
                @Override public void onDeviceFound(IntentSender chooser) { openChooser(chooser); }
                @Override public void onAssociationPending(IntentSender chooser) { openChooser(chooser); }
                @Override public void onFailure(CharSequence error) { associationFailed(); }
            }, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException error) { associationFailed(); }
    }

    private void openChooser(IntentSender chooser) {
        if (pendingAddress == null || isFinishing() || isDestroyed()) return;
        try { startIntentSenderForResult(chooser, ASSOCIATE, null, 0, 0, 0); }
        catch (IntentSender.SendIntentException error) { associationFailed(); }
    }

    private void associationFailed() {
        pendingAddress = null;
        renderDevices();
        feedback.setText("No se pudo autorizar el dispositivo. Enciéndelo y vuelve a intentarlo.");
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != ASSOCIATE || pendingAddress == null) return;
        String address = pendingAddress;
        pendingAddress = null;
        if (result == RESULT_OK) enableAssociated(address);
        renderDevices();
        if (result != RESULT_OK) feedback.setText("La autorización se canceló.");
    }

    private void enableAssociated(String address) {
        CompanionDeviceManager manager = getSystemService(CompanionDeviceManager.class);
        try {
            if (manager == null || manager.getAssociations().stream().noneMatch(address::equalsIgnoreCase)) {
                associationFailed();
                return;
            }
            BluetoothPlayback.select(this, address, true);
            try { manager.startObservingDevicePresence(address); }
            catch (Exception ignored) { feedback.setText("Se usará el aviso de conexión del dispositivo de audio."); }
        } catch (RuntimeException error) { associationFailed(); }
    }

    private void disable(String address) {
        BluetoothPlayback.select(this, address, false);
        if (Build.VERSION.SDK_INT < 31) return;
        CompanionDeviceManager manager = getSystemService(CompanionDeviceManager.class);
        if (manager == null) return;
        try { manager.stopObservingDevicePresence(address); } catch (Exception ignored) { }
        try { manager.disassociate(address); } catch (RuntimeException ignored) { }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == CONNECT_PERMISSION) refreshDevices();
    }
}
