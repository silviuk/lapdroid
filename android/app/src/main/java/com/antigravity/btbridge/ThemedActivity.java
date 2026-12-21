package com.antigravity.btbridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.widget.Button;

abstract class ThemedActivity extends Activity {
    private static final String[] OPTIONS = {"System", "Light", "Dark"};
    private int choice;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        choice = base.getSharedPreferences("appearance", MODE_PRIVATE).getInt("theme", 0);
        if (choice == 1 || choice == 2) {
            Configuration override = new Configuration();
            override.uiMode = choice == 2 ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
            applyOverrideConfiguration(override);
        } else choice = 0;
    }

    // The PC ID selects an existing bond. Pairing and the encrypted Lapdroid
    // service are still required, and no input permission is granted here.
    final void enterPcId(java.util.function.Consumer<android.bluetooth.BluetoothDevice> connect) {
        android.widget.EditText field = new android.widget.EditText(this);
        field.setHint("Six characters, e.g. A12B34");
        field.setSingleLine();
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS |
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Enter PC ID")
                .setMessage("Pair the PC in Bluetooth settings, then choose Connect in Lapdroid on Windows to see its ID.")
                .setView(field).setNegativeButton("Cancel", null).setPositiveButton("Connect", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String id = field.getText().toString().trim().toUpperCase(java.util.Locale.ROOT);
            if (!id.matches("[0-9A-F]{6}")) {
                field.setError("Enter six digits or letters A to F");
                return;
            }
            try {
                android.bluetooth.BluetoothAdapter adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
                if (adapter == null || !adapter.isEnabled()) { field.setError("Turn on Bluetooth first"); return; }
                android.bluetooth.BluetoothDevice match = null;
                for (android.bluetooth.BluetoothDevice d : adapter.getBondedDevices()) {
                    if (!d.getAddress().replace(":", "").endsWith(id)) continue;
                    if (match != null) { field.setError("Multiple matches. Use Refresh instead."); return; }
                    match = d;
                }
                if (match == null) { field.setError("No matching paired PC. Check the ID and pairing."); return; }
                dialog.dismiss();
                connect.accept(match);
            } catch (SecurityException ex) { field.setError("Allow Nearby devices first"); }
        });
    }

    @Override protected void onPostCreate(android.os.Bundle state) {
        super.onPostCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 35 && getApplicationInfo().targetSdkVersion >= 35) {
            android.view.View content = findViewById(android.R.id.content);
            content.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets edges = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
            content.requestApplyInsets();
        }
    }

    final void bindTheme(Button button) {
        button.setText("Appearance · " + OPTIONS[choice]);
        button.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Appearance")
                .setSingleChoiceItems(OPTIONS, choice, (dialog, selected) -> {
                    dialog.dismiss();
                    if (choice == selected) return;
                    getSharedPreferences("appearance", MODE_PRIVATE).edit().putInt("theme", selected).apply();
                    recreate();
                })
                .setNegativeButton("Cancel", null).show());
    }
}
