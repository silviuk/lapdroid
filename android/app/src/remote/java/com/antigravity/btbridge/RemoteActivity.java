package com.antigravity.btbridge;

import android.Manifest;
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

public final class RemoteActivity extends ThemedActivity {
    private final BluetoothBridgeService link = BluetoothBridgeService.getInstance();
    private final Runnable render = this::refresh;
    private final ArrayList<BluetoothDevice> paired = new ArrayList<>();
    private TextView status;
    private Spinner devices;
    private Switch filter;
    private Button connect, controls, tablet, pair, scan, direct;
    private final PeerSearch search = new PeerSearch();
    private boolean wasBusy;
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
        if (action != null) b.setOnClickListener(v -> action.run());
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
        filter = new Switch(this);
        filter.setText("Lapdroid only");
        filter.setTextColor(getColor(R.color.m3_on_surface));
        filter.setChecked(getPreferences(MODE_PRIVATE).getBoolean("lapdroidOnly", true));
        filter.setOnCheckedChangeListener((button, checked) -> {
            getPreferences(MODE_PRIVATE).edit().putBoolean("lapdroidOnly", checked).apply();
            populate();
        });
        root.addView(filter, MATCH_PARENT, dp(52));
        devices = new Spinner(this);
        root.addView(devices, MATCH_PARENT, dp(56));
        connect = button("Connect", this::connect);
        connect.setBackgroundResource(R.drawable.m3_btn_filled_primary);
        connect.setTextColor(getColor(R.color.m3_on_primary));
        scan = button("Refresh", this::populate);
        direct = button("Enter PC ID", () -> enterPcId(this::connectTo));
        pair = button("Bluetooth settings", () -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        label("Control your PC", 20);
        controls = button("Keyboard and mouse", () -> startActivity(new Intent(this, PcActivity.class)));
        tablet = button("Graphics tablet", () -> startActivity(new Intent(this, DigitizerActivity.class)));
        label("Choose the matching direction in Windows to unlock a control. This edition only sends input to your PC.", 14);
        bindTheme(button("Appearance", null));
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
            if (search.running()) { search.cancel(); refresh(); }
            else populate();
            return;
        }
        connectTo(paired.get(index));
    }

    private void connectTo(BluetoothDevice target) {
        if (link.busy()) return;
        getPreferences(MODE_PRIVATE).edit().putString("last", target.getAddress()).apply();
        search.cancel();
        link.connect(target, getSystemService(BatteryManager.class));
    }

    private void populate() {
        search.cancel();
        paired.clear();
        ArrayAdapter<String> names = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item);
        devices.setAdapter(names);
        if (permitted() && !link.busy()) {
            search.start(this, getPreferences(MODE_PRIVATE).getString("last", ""), filter.isChecked(), new PeerSearch.Listener() {
                public void result(BluetoothDevice device, String name) {
                    paired.add(device);
                    names.add(name);
                    refresh();
                }
                public void finished() { refresh(); }
            });
        }
        wasBusy = link.busy();
        refresh();
    }

    private void refresh() {
        boolean busy = link.busy();
        if (wasBusy && !busy) { populate(); return; }
        wasBusy = busy;
        filter.setVisibility(!busy && permitted() ? VISIBLE : GONE);
        scan.setVisibility(!busy && permitted() && !paired.isEmpty() ? VISIBLE : GONE);
        scan.setEnabled(!search.running());
        direct.setVisibility(!busy && permitted() ? VISIBLE : GONE);
        status.setText(busy ? link.status() : !permitted() ? "Allow Nearby devices to list paired PCs."
                : !paired.isEmpty() ? "Choose your PC running Lapdroid."
                : search.message(filter.isChecked()));
        devices.setVisibility(!busy && !paired.isEmpty() ? VISIBLE : GONE);
        pair.setVisibility(busy ? GONE : VISIBLE);
        connect.setText(busy ? link.isConnected() ? "Disconnect" : "Cancel"
                : !permitted() ? "Allow nearby devices" : paired.isEmpty() ? search.running() ? "Stop search" : "Refresh" : "Connect to PC");
        boolean combined = link.pcSession() != null && link.tabletAllowed();
        controls.setText(combined ? "Combined · Pen, mouse and keyboard" : "Keyboard and mouse");
        controls.setEnabled(link.pcSession() != null);
        tablet.setEnabled(link.tabletAllowed());
        for (Button button : new Button[]{controls, tablet}) {
            button.setBackgroundResource(button.isEnabled() ? R.drawable.m3_btn_tonal : R.drawable.m3_card_bg);
            button.setTextColor(getColor(button.isEnabled() ? R.color.m3_on_secondary_container : R.color.m3_on_surface_variant));
        }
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
        search.cancel();
        link.removeObserver(render);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (isFinishing()) link.disconnect();
        super.onDestroy();
    }
}
