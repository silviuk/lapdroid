package com.antigravity.btbridge;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.ArrayBlockingQueue;
import static com.antigravity.btbridge.Protocol.*;

// Remote source set. This is a foreground UI connection, not an Android service.
// Only grant changes and link probes are understood on the incoming stream.
final class BluetoothBridgeService {
    private static final BluetoothBridgeService INSTANCE = new BluetoothBridgeService();
    static BluetoothBridgeService getInstance() { return INSTANCE; }
    interface PcSession { boolean send(byte[] packet); }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HashSet<Runnable> observers = new HashSet<>();
    private volatile Link active;
    private String status = "Choose Connect on Windows, then select your paired PC.";
    void observe(Runnable listener) { observers.add(listener); }
    void removeObserver(Runnable listener) { observers.remove(listener); }
    String status() { return status; }
    boolean busy() { return active != null; }
    boolean isConnected() { Link l = active; return l != null && l.connected; }
    String getConnectedDeviceName() { Link l = active; return l == null ? "" : l.name; }
    PcSession pcSession() { Link l = active; return l == null ? null : l.session; }
    boolean tabletAllowed() { Link l = active; return l != null && l.access.allows(InputAccess.TABLET); }

    private void update(String message) {
        status = message;
        for (Runnable listener : observers) listener.run();
    }

    void connect(BluetoothDevice pc, BatteryManager battery) {
        if (busy()) return;
        try {
            Link link = new Link(pc, battery);
            active = link;
            update("Connecting to " + link.name + "…");
            new Thread(link, "Remote Bluetooth").start();
        } catch (IOException | SecurityException ex) {
            update("Check Bluetooth and Nearby devices access.");
        }
    }

    void disconnect() {
        Link link = active;
        active = null;
        if (link != null) link.close();
        update("Disconnected");
    }

    boolean sendStylusEvent(byte action, byte flags, int x, int y, int pressure, int tx, int ty) {
        Link l = active;
        return l != null && l.access.allows(InputAccess.TABLET) && l.offer(createStylusPacket(action, flags, x, y, pressure, tx, ty));
    }

    private final class Link implements Runnable {
        final BluetoothSocket socket;
        final BatteryManager battery;
        final String name;
        final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(256);
        final Thread writer = new Thread(this::drain, "Remote output");
        volatile PcSession session;
        volatile boolean connected, closed;
        final InputAccess access = new InputAccess();

        Link(BluetoothDevice pc, BatteryManager battery) throws IOException {
            this.battery = battery;
            String label = pc.getName();
            name = label == null ? pc.getAddress() : label;
            socket = pc.createRfcommSocketToServiceRecord(SPP_UUID);
        }

        void close() {
            closed = true;
            writer.interrupt();
            try { socket.close(); } catch (IOException ignored) {}
        }

        boolean offer(byte[] bytes) {
            if (closed || active != this) return false;
            if (queue.offer(bytes)) return true;
            close();
            return false;
        }

        void drain() {
            try {
                OutputStream out = socket.getOutputStream();
                while (!closed) out.write(queue.take());
            } catch (IOException | InterruptedException ex) {
                close();
            }
        }

        void announce(String hint) {
            ui.post(() -> {
                if (active == this) update(name + " · " + hint);
            });
        }

        public void run() {
            try {
                socket.connect();
                if (active != this) return;
                connected = true;
                writer.start();
                announce("Choose Control PC, Graphics tablet or Combined in Windows.");
                DataInputStream input = new DataInputStream(socket.getInputStream());
                byte[] data = new byte[255];
                while (!closed) {
                    if (input.readByte() != MAGIC_0 || input.readByte() != MAGIC_1) continue;
                    byte type = input.readByte();
                    int count = input.readUnsignedByte();
                    input.readFully(data, 0, count);
                    if (input.readByte() != calcChecksum(type, (byte)count, data, 0, count)) continue;
                    if (type == MSG_PING && count == 8) {
                        byte[] reply = Arrays.copyOf(data, 9);
                        int level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                        reply[8] = (byte)(level >= 0 && level <= 100 ? level : 255);
                        offer(packet(MSG_PONG, reply));
                    } else if (type == MSG_PC_ENABLED && count == 1) {
                        session = null;
                        access.fromWindows(data[0]);
                        queue.clear();
                        if (access.allows(InputAccess.PC)) {
                            session = new PcSession() {
                                public boolean send(byte[] bytes) {
                                    return session == this && offer(bytes);
                                }
                            };
                            announce(access.is(InputAccess.COMBINED) ? "Combined controls ready" : "Keyboard and mouse ready");
                        } else if (access.is(InputAccess.TABLET)) {
                            announce("Graphics tablet ready");
                        } else announce("Control stopped. Choose a direction in Windows.");
                    }
                }
            } catch (IOException | SecurityException ignored) {
                // The UI reports loss and failed connection separately below.
            } finally {
                close();
                ui.post(() -> {
                    if (active != this) return;
                    active = null;
                    update(connected ? "Connection lost" : "Choose Connect in the matching Windows preview and retry.");
                });
            }
        }
    }
}
