package com.antigravity.btbridge;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import java.util.ArrayList;
import static android.view.View.*;
import static android.view.ViewGroup.LayoutParams.*;

public final class RemoteActivity extends Activity {
    private final BluetoothBridgeService link = BluetoothBridgeService.getInstance();
    private final Runnable render = this::refresh;
    private final ArrayList<BluetoothDevice> paired = new ArrayList<>();
    private TextView status;
    private Spinner devices;
    private Button connect, controls, tablet, pair;
    private LinearLayout root;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(getColor(R.color.m3_on_surface));
        view.setPadding(0, dp(18), 0, dp(10));
        root.addView(view);
        return view;
    }

    private Button button(String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setBackgroundResource(R.drawable.m3_btn_tonal);
        b.setTextColor(getColor(R.color.m3_on_secondary_container));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        p.topMargin = dp(10);
        b.setMinHeight(dp(52));
        root.addView(b, p);
        return b;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(18), dp(22), dp(32));
        scroll.addView(root);
        setContentView(scroll);
        label("Lapdroid Remote", 28);
        status = label("", 16);
        devices = new Spinner(this);
        root.addView(devices, MATCH_PARENT, dp(56));
        connect = button("Connect", this::connect);
        connect.setBackgroundResource(R.drawable.m3_btn_filled_primary);
        connect.setTextColor(getColor(R.color.m3_on_primary));
        pair = button("Bluetooth settings", () -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        label("Control your PC", 20);
        controls = button("Keyboard and mouse", () -> startActivity(new Intent(this, PcActivity.class)));
        tablet = button("Graphics tablet", () -> startActivity(new Intent(this, DigitizerActivity.class)));
        label("Choose the matching direction in Windows to unlock a control. This edition only sends input to your PC.", 14);
    }

    private boolean permitted() {
        return Build.VERSION.SDK_INT < 31 ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void connect() {
        if (link.busy()) { link.disconnect(); return; }
        if (!permitted()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
            return;
        }
        int index = devices.getSelectedItemPosition();
        if (index < 0 || index >= paired.size()) {
            pair.performClick();
            return;
        }
        BluetoothDevice target = paired.get(index);
        getPreferences(MODE_PRIVATE).edit().putString("last", target.getAddress()).apply();
        link.connect(target, getSystemService(BatteryManager.class));
    }

    private void populate() {
        paired.clear();
        ArrayList<String> names = new ArrayList<>();
        int index = 0;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        String last = getPreferences(MODE_PRIVATE).getString("last", "");
        if (permitted() && adapter != null && adapter.isEnabled()) {
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                if (last.equals(device.getAddress())) index = paired.size();
                paired.add(device);
                names.add(device.getName() + " · " + device.getAddress());
            }
        }
        devices.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        if (!paired.isEmpty()) devices.setSelection(index);
        refresh();
    }

    private void refresh() {
        boolean busy = link.busy();
        status.setText(busy ? link.status() : !permitted() ? "Allow Nearby devices to list paired PCs."
                : paired.isEmpty() ? "Turn on Bluetooth and pair with your PC." : link.status());
        devices.setVisibility(!busy && !paired.isEmpty() ? VISIBLE : GONE);
        pair.setVisibility(busy ? GONE : VISIBLE);
        connect.setText(busy ? link.isConnected() ? "Disconnect" : "Cancel"
                : !permitted() ? "Allow nearby devices" : paired.isEmpty() ? "Pair a PC" : "Connect to PC");
        controls.setEnabled(link.pcSession() != null);
        tablet.setEnabled(link.tabletAllowed());
        controls.setAlpha(controls.isEnabled() ? 1f : .45f);
        tablet.setAlpha(tablet.isEnabled() ? 1f : .45f);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        populate();
    }

    @Override protected void onResume() {
        super.onResume();
        link.observe(render);
        populate();
    }

    @Override protected void onPause() {
        link.removeObserver(render);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (isFinishing()) link.disconnect();
        super.onDestroy();
    }
}
