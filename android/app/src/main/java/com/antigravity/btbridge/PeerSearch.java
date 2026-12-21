package com.antigravity.btbridge;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Parcelable;
import android.os.ParcelUuid;
import android.os.Looper;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class PeerSearch {
    private static final UUID SERVICE = UUID.fromString("d4435851-a666-45cd-a5fc-21c07d23ee51");
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static final ScheduledThreadPoolExecutor timers = new ScheduledThreadPoolExecutor(2);
    private static final java.util.concurrent.ExecutorService workers = Executors.newFixedThreadPool(3);
    static { timers.setRemoveOnCancelPolicy(true); }

    interface Listener {
        void result(BluetoothDevice device, String name);
        void finished();
    }

    // Paired-device enumeration must never queue behind blocked RFCOMM probes.
    private static final java.util.concurrent.ExecutorService lists = Executors.newSingleThreadExecutor();
    private volatile Scan active;
    private volatile String issue = "";
    String message(boolean filtered) {
        if (!issue.isEmpty()) return issue;
        if (!filtered) return running() ? "Reading paired devices…" : "Pair your PC in Bluetooth settings, then refresh.";
        return running() ? "Looking for Lapdroid… Turn off Lapdroid only to select a paired PC."
                : "No Lapdroid reply. Start listening on Windows or turn off Lapdroid only to select a paired PC.";
    }
    boolean running() { return active != null; }

    void cancel() {
        Scan scan = active;
        active = null;
        if (scan == null) return;
        ui.removeCallbacks(scan);
        if (scan.registered) scan.context.unregisterReceiver(scan.receiver);
        for (BluetoothSocket socket : scan.open) timers.execute(() -> close(socket));
    }

    private static void close(BluetoothSocket socket) {
        try { socket.close(); } catch (IOException ignored) {}
    }

    void start(Context context, String preferred, boolean filtered, Listener callback) {
        cancel();
        issue = "";
        Scan scan = new Scan(context.getApplicationContext(), filtered, callback);
        active = scan;
        // Bound the entire search even if the Bluetooth stack blocks on connect or close.
        ui.postDelayed(scan, 12000);
        lists.execute(() -> scan.find(preferred));
    }

    private final class Scan implements Runnable {
        final Listener callback;
        final Set<BluetoothSocket> open = ConcurrentHashMap.newKeySet();
        final AtomicInteger pending = new AtomicInteger(1);
        final Context context;
        final boolean filtered;
        final Set<BluetoothDevice> awaiting = new java.util.HashSet<>();
        boolean registered;
        Scan(Context context, boolean filtered, Listener callback) {
            this.context = context;
            this.filtered = filtered;
            this.callback = callback;
        }

        void report(BluetoothDevice device) {
            try {
                String name = device.getName();
                String label = name == null ? device.getAddress() : name + " · " + device.getAddress();
                ui.post(() -> { if (active == this) callback.result(device, label); });
            } catch (SecurityException ignored) {}
        }

        // Some Windows versions only publish the main bridge. Request a fresh
        // SDP result, never open the input channel as a discovery probe.
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                if (active != Scan.this || !BluetoothDevice.ACTION_UUID.equals(intent.getAction())) return;
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (!awaiting.remove(device)) return;
                try {
                    Parcelable[] ids = intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID);
                    if (ids != null) for (Parcelable id : ids) {
                        if (id instanceof ParcelUuid && Protocol.SPP_UUID.equals(((ParcelUuid)id).getUuid())) {
                            report(device);
                            break;
                        }
                    }
                } finally { complete(); }
            }
        };

        void fallback(BluetoothDevice device) {
            pending.incrementAndGet();
            ui.post(() -> {
                if (active != this) return;
                try {
                    if (!registered) {
                        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_UUID);
                        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
                        else context.registerReceiver(receiver, filter);
                        registered = true;
                    }
                    awaiting.add(device);
                    if (device.fetchUuidsWithSdp()) {
                        ui.postDelayed(() -> { if (awaiting.remove(device)) complete(); }, 4000);
                        return;
                    }
                } catch (SecurityException ignored) {}
                awaiting.remove(device);
                complete();
            });
        }

        @Override public void run() {
            if (active != this) return;
            cancel();
            callback.finished();
        }

        void complete() {
            if (pending.decrementAndGet() == 0) ui.post(this);
        }

        void find(String preferred) {
            try {
                BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (active != this) return;
                if (adapter == null || !adapter.isEnabled()) {
                    ui.post(() -> { if (active == this) issue = "Turn on Bluetooth, then refresh."; });
                    return;
                }
                ArrayList<BluetoothDevice> paired = new ArrayList<>(adapter.getBondedDevices());
                if (paired.isEmpty()) ui.post(() -> { if (active == this) issue = "Pair your PC in Bluetooth settings, then refresh."; });
                paired.sort(java.util.Comparator.comparingInt(d -> {
                    if (preferred.equals(d.getAddress())) return 0;
                    BluetoothClass type = d.getBluetoothClass();
                    return type != null && type.getMajorDeviceClass() == BluetoothClass.Device.Major.COMPUTER ? 1 : 2;
                }));
                for (BluetoothDevice device : paired) {
                    if (active != this) break;
                    if (!filtered) { report(device); continue; }
                    if (device.getType() == BluetoothDevice.DEVICE_TYPE_LE) continue;
                    pending.incrementAndGet();
                    workers.execute(() -> probe(device));
                }
            } catch (SecurityException ignored) {
                // Permission may be revoked while the activity is open.
            } finally { complete(); }
        }

        void probe(BluetoothDevice device) {
            boolean verified = false;
            try {
                if (active != this) return;
                try (BluetoothSocket socket = device.createRfcommSocketToServiceRecord(SERVICE)) {
                    open.add(socket);
                    java.util.concurrent.Future<?> deadline = timers.schedule(() -> close(socket), 5, TimeUnit.SECONDS);
                    try {
                        if (active != this) return;
                        socket.connect();
                        byte[] reply = new byte[10];
                        new DataInputStream(socket.getInputStream()).readFully(reply);
                        if (!Arrays.equals(reply, "LAPDROID/1".getBytes(StandardCharsets.US_ASCII))) return;
                        verified = true;
                        report(device);
                        try { socket.getOutputStream().write(6); } catch (IOException ignored) {}
                    } finally {
                        deadline.cancel(false);
                        open.remove(socket);
                    }
                }
            } catch (IOException ignored) {
                if (!verified && active == this) fallback(device);
            } catch (SecurityException ignored) {
                // Permission revoked during search.
            } finally { complete(); }
        }
    }
}
