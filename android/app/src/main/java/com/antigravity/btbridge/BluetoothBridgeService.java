package com.antigravity.btbridge;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class BluetoothBridgeService extends Service {
    private static final String CHANNEL_ID = "lapdroid_bridge_service_channel";
    private static final int NOTIFICATION_ID = 1001;

    private final IBinder mBinder = new LocalBinder();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private BluetoothAdapter mBluetoothAdapter;
    private AcceptThread mAcceptThread;
    private volatile ConnectedThread mConnectedThread;
    private volatile CursorOverlayView mCursorOverlay;

    private volatile boolean mIsConnected = false;
    private boolean mIsRunning = false;
    private String mConnectedDeviceName = null;
    private boolean mIsServerMode;
    boolean connecting() { return pendingConnection; }
    private volatile boolean pendingConnection;
    private volatile String statusText = "Ready";
    private BluetoothSocket pending;
    private int attempt;

    boolean phoneAllowed() {
        ConnectedThread ct = mConnectedThread;
        return mIsConnected && ct != null && ct.access.is(InputAccess.PHONE);
    }

    boolean tabletAllowed() {
        ConnectedThread ct = mConnectedThread;
        return mIsConnected && ct != null && ct.access.allows(InputAccess.TABLET);
    }

    private void endPhoneControl() {
        CursorOverlayView cursor = mCursorOverlay;
        mCursorOverlay = null;
        if (cursor != null) cursor.hide();
        InputAccessibilityService service = InputAccessibilityService.getInstance();
        if (service != null) service.setControlActive(false);
    }

    void allowPhone(boolean allow) {
        ConnectedThread ct = mConnectedThread;
        if (!mIsConnected || ct == null) return;
        if (allow) {
            InputAccessibilityService service = InputAccessibilityService.getInstance();
            if (service == null || phoneAllowed()) return;
            CursorOverlayView cursor = new CursorOverlayView(service);
            if (!cursor.show()) {
                android.widget.Toast.makeText(this, "Pointer unavailable. Reopen Lapdroid Accessibility settings.", android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            mCursorOverlay = cursor;
            service.setControlActive(true);
        }
        if (ct != mConnectedThread || !ct.access.confirmPhone(allow)) {
            if (allow) endPhoneControl();
            return;
        }
        if (!allow) endPhoneControl();
        ct.enqueue(Protocol.packet(Protocol.MSG_DEVICE_INFO, (byte)(allow ? 1 : 0)));
        publish();
    }

    private final java.util.Set<Runnable> observers = new java.util.HashSet<>();

    void observe(Runnable listener) { observers.add(listener); }
    void removeObserver(Runnable listener) { observers.remove(listener); }

    private void publish() {
        mMainHandler.post(() -> {
            if (mIsExiting) return;
            if (!phoneAllowed()) endPhoneControl();
            String label = phoneAllowed() ? statusText + " · Phone control allowed" : statusText;
            if (mStatusListener != null) mStatusListener.onStatusChanged(label, mIsConnected);
            updateNotification(label);
            for (Runnable listener : observers) listener.run();
        });
    }

    private void cancelAttempt() {
        pendingConnection = false;
        attempt++;
        if (pending != null) {
            try { pending.close(); } catch (Exception ignored) {}
            pending = null;
        }
    }
    private volatile StatusListener mStatusListener;
    private volatile boolean mIsExiting = false;

    private static volatile BluetoothBridgeService sInstance;

    public static BluetoothBridgeService getInstance() {
        return sInstance;
    }

    public boolean isConnected() {
        return mIsConnected;
    }

    public boolean isRunning() {
        return mIsRunning;
    }

    public String getConnectedDeviceName() {
        return mConnectedDeviceName;
    }

    // Bind queued input to one grant on one socket, even across rapid reconnects.
    interface PcSession {
        boolean send(byte[] packet);
    }

    PcSession pcSession() {
        ConnectedThread thread = mConnectedThread;
        return mIsConnected && thread != null ? thread.session : null;
    }

    public boolean sendStylusEvent(byte action, byte flags, int normX, int normY, int pressure, int tiltX, int tiltY) {
        ConnectedThread ct = mConnectedThread;
        if (ct == null || !mIsConnected) return false;
        int epoch = ct.access.generation();
        if (ct.access.allows(InputAccess.TABLET)) {
            byte[] packet = Protocol.createStylusPacket(action, flags, normX, normY, pressure, tiltX, tiltY);
            return ct.enqueue(packet, epoch);
        }
        return false;
    }

    public boolean isServerMode() {
        return mIsServerMode;
    }

    public void setServerMode(boolean serverMode) {
        if (mIsServerMode == serverMode || mIsConnected) return;
        mIsServerMode = serverMode;
        restartBridge();
    }

    public interface StatusListener {
        void onStatusChanged(String status, boolean isConnected);
        void onKeyInputReceived(int androidKeycode, char unicodeChar, byte modifiers);
    }

    public class LocalBinder extends Binder {
        public BluetoothBridgeService getService() {
            return BluetoothBridgeService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        mBluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        createNotificationChannel();

        mIsRunning = true;
        try {
            Notification notification = buildNotification("Ready to connect");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        mIsServerMode = getSharedPreferences("link", MODE_PRIVATE).getBoolean("server", false);
        resumeBridge();
    }

    public static final String ACTION_START = "com.antigravity.btbridge.ACTION_START";
    public static final String ACTION_STOP = "com.antigravity.btbridge.ACTION_STOP";
    public static final String ACTION_RESTART = "com.antigravity.btbridge.ACTION_RESTART";
    public static final String ACTION_EXIT = "com.antigravity.btbridge.ACTION_EXIT";
    public static final String ACTION_EXIT_APP = "com.antigravity.btbridge.ACTION_EXIT_APP";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (mIsExiting) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if (ACTION_STOP.equals(action)) {
                pauseBridge();
                return START_NOT_STICKY;
            } else if (ACTION_RESTART.equals(action)) {
                restartBridge();
                return START_NOT_STICKY;
            } else if (ACTION_START.equals(action)) {
                resumeBridge();
                return START_NOT_STICKY;
            } else if (ACTION_EXIT.equals(action)) {
                exitApplication();
                return START_NOT_STICKY;
            }
        }
        return START_NOT_STICKY;
    }

    public synchronized void disconnect() {
        cancelAttempt();
        if (mConnectedThread != null) {
            mConnectedThread.cancel();
            mConnectedThread = null;
        }
        mConnectedDeviceName = null;
        mIsConnected = false;
        notifyStatus("Disconnected", false);
        AppLogger.i("BT-Bridge", "Disconnected from remote device");
    }

    public synchronized void pauseBridge() {
        AppLogger.i("BT-Bridge", "Pausing bridge (not running)");
        disconnect();
        if (mAcceptThread != null) {
            mAcceptThread.cancel();
            mAcceptThread = null;
        }
        endPhoneControl();
        mIsRunning = false;
        notifyStatus("Stopped", false);
    }

    public synchronized void resumeBridge() {
        AppLogger.i("BT-Bridge", "Resuming bridge");
        mIsRunning = true;
        if (mIsServerMode) {
            startServer();
        } else {
            notifyStatus("Ready to connect", false);
        }
    }

    public synchronized void restartBridge() {
        AppLogger.i("BT-Bridge", "Restarting bridge");
        pauseBridge();
        resumeBridge();
    }

    public synchronized void exitApplication() {
        if (mIsExiting) return;
        mIsExiting = true;
        cancelAttempt();
        AppLogger.i("BT-Bridge", "Exiting application completely");

        mMainHandler.removeCallbacksAndMessages(null);

        mIsRunning = false;
        mIsConnected = false;
        mConnectedDeviceName = null;

        if (mConnectedThread != null) {
            mConnectedThread.cancel();
            mConnectedThread = null;
        }
        if (mAcceptThread != null) {
            mAcceptThread.cancel();
            mAcceptThread = null;
        }
        endPhoneControl();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NOTIFICATION_ID);
            nm.cancelAll();
        }

        stopSelf();

        try {
            sendBroadcast(new Intent(ACTION_EXIT_APP).setPackage(getPackageName()));
        } catch (Exception ignored) {}


    }

    public synchronized void stopServiceInternal() {
        exitApplication();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return mBinder;
    }

    Object connectionToken() { return mConnectedThread; }

    void removeListener(StatusListener listener) {
        if (mStatusListener == listener) mStatusListener = null;
    }

    public void setStatusListener(StatusListener listener) {
        mStatusListener = listener;
        if (listener != null) publish();
    }

    private void notifyStatus(String status, boolean connected) {
        if (mIsExiting) return;
        statusText = status;
        mIsConnected = connected;
        publish();
    }

    public synchronized void startServer() {
        cancelAttempt();
        mIsRunning = true;
        if (mConnectedThread != null) {
            mConnectedThread.cancel();
            mConnectedThread = null;
        }
        if (mAcceptThread != null) {
            mAcceptThread.cancel();
            mAcceptThread = null;
        }

        // Defensive check: verify Bluetooth permissions before opening RFCOMM socket
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                AppLogger.w("BT-Bridge", "Cannot start server: BLUETOOTH_CONNECT permission not granted");
                notifyStatus("Waiting for Bluetooth permission...", false);
                return;
            }
        }

        if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
            AppLogger.w("BT-Bridge", "Cannot start server: Bluetooth adapter disabled or null");
            notifyStatus("Bluetooth is disabled", false);
            return;
        }

        try {
            AppLogger.i("BT-Bridge", "Starting RFCOMM server listening on " + Protocol.SERVICE_NAME + " (UUID: " + Protocol.SPP_UUID + ")");
            mAcceptThread = new AcceptThread();
            if (mAcceptThread.mmServerSocket == null) {
                notifyStatus("Could not listen. Check Bluetooth and retry.", false);
                return;
            }
            mAcceptThread.start();
            notifyStatus("Listening for Windows PC...", false);
        } catch (Exception e) {
            AppLogger.e("BT-Bridge", "Failed to start RFCOMM server", e);
            notifyStatus("Bluetooth error: " + e.getMessage(), false);
        }

    }

    public synchronized void connectToDevice(BluetoothDevice device) {
        if (device == null) {
            AppLogger.w("BT-Bridge", "connectToDevice called with null device");
            return;
        }

        mIsRunning = true;
        if (mConnectedThread != null) {
            mConnectedThread.cancel();
            mConnectedThread = null;
        }
        if (mAcceptThread != null) {
            mAcceptThread.cancel();
            mAcceptThread = null;
        }

        cancelAttempt();
        int id = attempt;
        String devName = "Device";
        String devAddr = device.getAddress();
        try {
            devName = device.getName();
            if (devName == null || devName.isEmpty()) devName = devAddr;
        } catch (SecurityException ignored) {}

        final String finalDevName = devName;
        AppLogger.i("BT-Bridge", "Connecting to remote PC: " + finalDevName + " [" + devAddr + "]");
        pendingConnection = true;
        notifyStatus("Connecting to " + finalDevName + "...", false);

        new Thread(() -> {
            BluetoothSocket socket = null;
            try {
                socket = device.createRfcommSocketToServiceRecord(Protocol.SPP_UUID);
                synchronized (this) {
                    if (attempt != id) { socket.close(); return; }
                    pending = socket;
                }
                socket.connect();
                synchronized (this) {
                    if (attempt != id) { socket.close(); return; }
                    pendingConnection = false;
                    pending = null;
                    manageConnectedSocket(socket);
                }
            } catch (Exception e) {
                try { if (socket != null) socket.close(); } catch (Exception ignored) {}
                synchronized (this) {
                    if (attempt != id) return;
                    pending = null;
                    pendingConnection = false;
                    notifyStatus("Could not connect. Choose Connect in Windows first.", false);
                }
            }
        }).start();
    }

    private synchronized void manageConnectedSocket(BluetoothSocket socket) {
        if (mConnectedThread != null) {
            mConnectedThread.cancel();
        }
        AppLogger.i("BT-Bridge", "Managing active socket connection, starting ConnectedThread");
        mConnectedThread = new ConnectedThread(socket);
        mIsRunning = true;

        String pcName = "Windows PC";
        BluetoothDevice dev = socket.getRemoteDevice();
        if (dev != null) {
            try {
                String n = dev.getName();
                if (n != null && !n.trim().isEmpty()) {
                    pcName = n.trim() + " (" + dev.getAddress() + ")";
                } else {
                    pcName = dev.getAddress();
                }
            } catch (SecurityException ignored) {}
        }
        mConnectedDeviceName = pcName;
        notifyStatus("Connected to " + mConnectedDeviceName, true);
        mConnectedThread.start();
    }

    private class AcceptThread extends Thread {
        private BluetoothServerSocket mmServerSocket;

        public AcceptThread() {
            try {
                mmServerSocket = mBluetoothAdapter.listenUsingRfcommWithServiceRecord(
                        Protocol.SERVICE_NAME, Protocol.SPP_UUID);
                AppLogger.i("BT-Bridge", "BluetoothServerSocket listening on " + Protocol.SERVICE_NAME);
            } catch (Exception e) {
                AppLogger.e("BT-Bridge", "listenUsingRfcommWithServiceRecord failed", e);
                mmServerSocket = null;
            }
        }

        @Override
        public void run() {
            if (mmServerSocket == null) return;

            BluetoothSocket socket = null;
            while (!Thread.interrupted()) {
                try {
                    socket = mmServerSocket.accept();
                } catch (Exception e) {
                    AppLogger.i("BT-Bridge", "AcceptThread terminated: " + e.getMessage());
                    break;
                }

                if (socket != null) {
                    AppLogger.i("BT-Bridge", "Accepted incoming Bluetooth client connection from " + socket.getRemoteDevice().getAddress());
                    synchronized (BluetoothBridgeService.this) {
                        if (this != mAcceptThread || !mIsRunning) {
                            try { socket.close(); } catch (Exception ignored) {}
                            return;
                        }
                        manageConnectedSocket(socket);
                    }
                    try {
                        mmServerSocket.close();
                    } catch (Exception ignored) {}
                    break;
                }
            }
        }

        public void cancel() {
            try {
                if (mmServerSocket != null) {
                    mmServerSocket.close();
                }
            } catch (Exception ignored) {}
        }
    }

    private class ConnectedThread extends Thread {
        private final BluetoothSocket mmSocket;
        private volatile PcSession session;
        final InputAccess access = new InputAccess();
        private final class Outbound {
            final int epoch;
            final byte[] packet;
            Outbound(byte[] packet, int epoch) { this.packet = packet; this.epoch = epoch; }
        }
        private final java.util.concurrent.ArrayBlockingQueue<Outbound> queue =
                new java.util.concurrent.ArrayBlockingQueue<>(256);
        private final Thread writer = new Thread(this::drain, "Lapdroid output");
        private void drain() {
            try {
                while (mmRunning) {
                    Outbound next = queue.take();
                    if (next.epoch == -1 || next.epoch == access.generation())
                        mmOutStream.write(next.packet);
                }
            } catch (Exception e) {
                try { mmSocket.close(); } catch (Exception ignored) {}
            }
        }

        boolean enqueue(byte[] packet) { return enqueue(packet, -1); }

        boolean enqueue(byte[] packet, int epoch) {
            if (!mmRunning) return false;
            if (queue.offer(new Outbound(packet, epoch))) return true;
            // Do not silently drop key-up or pen-up events on a stalled link.
            try { mmSocket.close(); } catch (Exception ignored) {}
            return false;
        }

        private void receive(byte type, byte[] bytes, int start, int count) {
            if (!mmRunning || this != mConnectedThread) return;
            if (type == Protocol.MSG_PING && count == 8) {
                byte[] reply = java.util.Arrays.copyOfRange(bytes, start, start + 9);
                reply[8] = (byte)getSystemService(android.os.BatteryManager.class)
                        .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
                enqueue(Protocol.packet(Protocol.MSG_PONG, reply));
            } else if (type == Protocol.MSG_PC_ENABLED && count == 1) {
                if (access.fromWindows(bytes[start]))
                    enqueue(Protocol.packet(Protocol.MSG_DEVICE_INFO, (byte)0));
                int epoch = access.generation();
                session = access.allows(InputAccess.PC) ? new PcSession() {
                    public boolean send(byte[] packet) {
                        return this == pcSession() && enqueue(packet, epoch);
                    }
                } : null;
                publish();
            } else if (access.is(InputAccess.PHONE)) {
                handlePacket(type, bytes, start, count);
            }
        }
        private final InputStream mmInStream;
        private final OutputStream mmOutStream;
        private volatile boolean mmRunning = true;

        public ConnectedThread(BluetoothSocket socket) {
            mmSocket = socket;
            InputStream tmpIn = null;
            OutputStream tmpOut = null;
            try {
                tmpIn = socket.getInputStream();
                tmpOut = socket.getOutputStream();
            } catch (Exception ignored) {}
            mmInStream = tmpIn;
            mmOutStream = tmpOut;
        }

        @Override
        public void run() {
            writer.start();
            byte[] buffer = new byte[1024];
            int bufferLen = 0;

            while (mmRunning) {
                try {
                    int bytesRead = mmInStream.read(buffer, bufferLen, buffer.length - bufferLen);
                    if (bytesRead <= 0) break;
                    bufferLen += bytesRead;

                    // Parse packets
                    int offset = 0;
                    while (offset + 4 <= bufferLen) {
                        if (buffer[offset] != Protocol.MAGIC_0 || buffer[offset + 1] != Protocol.MAGIC_1) {
                            offset++;
                            continue;
                        }

                        byte type = buffer[offset + 2];
                        int payloadLen = buffer[offset + 3] & 0xFF;
                        int totalPacketLen = 4 + payloadLen + 1; // Header(4) + Payload + Checksum(1)

                        if (offset + totalPacketLen > bufferLen) {
                            // Incomplete packet, wait for more bytes
                            break;
                        }

                        byte checksum = buffer[offset + totalPacketLen - 1];
                        byte calculated = Protocol.calcChecksum(type, (byte) payloadLen, buffer, offset + 4, payloadLen);

                        if (checksum == calculated) {
                            receive(type, buffer, offset + 4, payloadLen);
                        }

                        offset += totalPacketLen;
                    }

                    // Shift remaining bytes
                    if (offset > 0) {
                        int remaining = bufferLen - offset;
                        System.arraycopy(buffer, offset, buffer, 0, remaining);
                        bufferLen = remaining;
                    }
                } catch (Exception e) {
                    break;
                }
            }

            synchronized (BluetoothBridgeService.this) {
                cancel();
                if (mConnectedThread != this) return;
                mConnectedThread = null;
                notifyStatus("Windows PC disconnected", false);
                if (mIsServerMode && mIsRunning) startServer();
            }
        }


        public void cancel() {
            mmRunning = false;
            writer.interrupt();
            try {
                mmSocket.close();
            } catch (Exception ignored) {}
        }
    }

    private void handlePacket(byte type, byte[] payload, int offset, int length) {
        CursorOverlayView cursor = mCursorOverlay;
        if (cursor == null || !phoneAllowed()) return;
        ByteBuffer bb = ByteBuffer.wrap(payload, offset, length);
        bb.order(ByteOrder.LITTLE_ENDIAN);

        switch (type) {
            case Protocol.MSG_MOUSE_MOVE: {
                if (length >= 4) {
                    short dx = bb.getShort();
                    short dy = bb.getShort();
                    cursor.moveDelta(dx, dy);
                }
                break;
            }

            case Protocol.MSG_MOUSE_BUTTON: {
                if (length >= 2) {
                    byte button = bb.get();
                    byte state = bb.get();

                    float cx = cursor.getCursorX();
                    float cy = cursor.getCursorY();
                    InputAccessibilityService accessService = InputAccessibilityService.getInstance();

                    AppLogger.d("BT-Bridge", "Mouse button: btn=" + button + " state=" + state + " at (" + cx + "," + cy + ")");

                    if (state == Protocol.STATE_DOWN) {
                        if (accessService != null && accessService.isAltTabActive()) {
                            accessService.cancelAltTab();
                        }
                        if (button == Protocol.BTN_LEFT) {
                            if (accessService != null) {
                                accessService.dispatchClick(cx, cy);
                            } else {
                                AppLogger.w("BT-Bridge", "Mouse click received but InputAccessibilityService is not connected");
                            }
                        } else if (button == Protocol.BTN_RIGHT) {
                            if (accessService != null) {
                                accessService.performAction(Protocol.ACT_BACK);
                            }
                        } else if (button == Protocol.BTN_MIDDLE) {
                            if (accessService != null) {
                                accessService.performAction(Protocol.ACT_HOME);
                            }
                        }
                    }
                }
                break;
            }

            case Protocol.MSG_MOUSE_WHEEL: {
                if (length >= 4) {
                    short deltaY = bb.getShort();
                    float cx = cursor.getCursorX();
                    float cy = cursor.getCursorY();
                    InputAccessibilityService accessService = InputAccessibilityService.getInstance();
                    if (accessService != null) {
                        accessService.dispatchScroll(cx, cy, deltaY);
                    }
                }
                break;
            }

            case Protocol.MSG_KEY_EVENT: {
                if (length >= 8) {
                    int winVk = bb.getShort() & 0xFFFF;
                    int androidKc = bb.getShort() & 0xFFFF;
                    byte state = bb.get();
                    byte modifiers = bb.get();
                    char unicodeChar = (char) (bb.getShort() & 0xFFFF);

                    InputAccessibilityService accessService = InputAccessibilityService.getInstance();
                    BridgeSettings settings = BridgeSettings.getInstance(this);

                    // Track Alt state for Alt+Tab task switcher
                    boolean isAltKey = (androidKc == 57 || androidKc == 58 || winVk == 18);
                    if (isAltKey) {
                        if (accessService != null) {
                            accessService.onAltStateChanged(state == Protocol.STATE_DOWN);
                        }
                    } else if (state == Protocol.STATE_UP && (modifiers & Protocol.MOD_ALT) == 0) {
                        if (accessService != null && accessService.isAltTabActive()) {
                            accessService.onAltStateChanged(false);
                        }
                    }

                    if (state == Protocol.STATE_DOWN) {
                        // Alt+Tab interactive navigation while carousel is open
                        if (accessService != null && accessService.isAltTabActive()) {
                            // Arrow Right: cycle forward
                            if (androidKc == 22 || winVk == 39) {
                                accessService.handleAltTabNav(true);
                                return;
                            }
                            // Arrow Left: cycle backward
                            if (androidKc == 21 || winVk == 37) {
                                accessService.handleAltTabNav(false);
                                return;
                            }
                            // Enter or Space: commit selection immediately
                            if (androidKc == 66 || androidKc == 62 || winVk == 13 || winVk == 32) {
                                accessService.commitAltTab();
                                return;
                            }
                            // Escape: dismiss Alt+Tab and go Back
                            if (androidKc == 111 || winVk == 27) {
                                accessService.cancelAltTab();
                                accessService.performAction(Protocol.ACT_BACK);
                                return;
                            }
                        }

                        // 1. Alt + Tab (Multi-app cycling switcher)
                        if (settings.isAltTabEnabled() && (modifiers & Protocol.MOD_ALT) != 0 && (androidKc == 61 || winVk == 9)) {
                            if (accessService != null) {
                                boolean isShift = (modifiers & Protocol.MOD_SHIFT) != 0;
                                accessService.handleAltTab(isShift);
                            }
                            return;
                        }

                        // 2. Enter handling (Ctrl+Enter, Shift+Enter, and Enter modes)
                        boolean isEnter = (androidKc == 66 || winVk == 13);
                        if (isEnter) {
                            boolean isCtrl = (modifiers & Protocol.MOD_CTRL) != 0;
                            boolean isShift = (modifiers & Protocol.MOD_SHIFT) != 0;

                            // Ctrl + Enter: ALWAYS trigger send
                            if (isCtrl) {
                                LapdroidInputMethodService ime = LapdroidInputMethodService.getInstance();
                                if (ime != null && ime.forwardKey(androidKc, unicodeChar, modifiers)) {
                                    AppLogger.i("BT-Bridge", "Executed Ctrl+Enter -> Send via IME");
                                    return;
                                }
                                if (accessService != null && accessService.triggerSendAction()) {
                                    AppLogger.i("BT-Bridge", "Executed Ctrl+Enter -> Send via Accessibility");
                                    return;
                                }
                            }

                            // Shift + Enter:
                            if (isShift) {
                                if (settings.getEnterMode() == BridgeSettings.ENTER_MODE_ACTION) {
                                    // In "Always submit" mode, Shift+Enter inputs a new line!
                                    LapdroidInputMethodService ime = LapdroidInputMethodService.getInstance();
                                    if (ime != null && ime.forwardKey(androidKc, '\n', (byte) 0)) {
                                        AppLogger.i("BT-Bridge", "Executed Shift+Enter -> Newline via IME (Always submit mode)");
                                        return;
                                    }
                                    if (accessService != null) {
                                        accessService.insertNewline();
                                        AppLogger.i("BT-Bridge", "Executed Shift+Enter -> Newline via Accessibility (Always submit mode)");
                                        return;
                                    }
                                } else {
                                    // In Newline / Smart mode, Shift+Enter sends the message!
                                    LapdroidInputMethodService ime = LapdroidInputMethodService.getInstance();
                                    if (ime != null && ime.forwardKey(androidKc, unicodeChar, modifiers)) {
                                        AppLogger.i("BT-Bridge", "Executed Shift+Enter -> Send via IME");
                                        return;
                                    }
                                    if (accessService != null && accessService.triggerSendAction()) {
                                        AppLogger.i("BT-Bridge", "Executed Shift+Enter -> Send via Accessibility");
                                        return;
                                    }
                                }
                            }

                            // Plain Enter without Ctrl or Shift:
                            if (!isCtrl && !isShift && settings.getEnterMode() == BridgeSettings.ENTER_MODE_ACTION) {
                                if (accessService != null && accessService.triggerSendAction()) {
                                    AppLogger.i("BT-Bridge", "Executed Enter -> Send via Accessibility (Always submit mode)");
                                    return;
                                }
                            }
                        }

                        // Pure modifier key press (Alt, Ctrl, Shift, Meta) - do not type into text boxes
                        boolean isModifierOnly = (androidKc == 57 || androidKc == 58 || androidKc == 113 ||
                                                  androidKc == 114 || androidKc == 59 || androidKc == 60 ||
                                                  androidKc == 117 || androidKc == 118 || winVk == 16 ||
                                                  winVk == 17 || winVk == 18 || winVk == 91 || winVk == 92);
                        if (isModifierOnly) {
                            return;
                        }

                        // 3. Windows / Meta Key (System Navigation: Home, Notifications, or Recents)
                        boolean isWinKey = (winVk == 91 || winVk == 92 || androidKc == 3 || androidKc == 117 || androidKc == 118);
                        if (isWinKey) {
                            int winAction = settings.getWinAction();
                            if (accessService != null) {
                                if (winAction == BridgeSettings.WIN_ACTION_NOTIF) {
                                    accessService.performAction(Protocol.ACT_NOTIFICATIONS);
                                } else if (winAction == BridgeSettings.WIN_ACTION_RECENTS) {
                                    accessService.performAction(Protocol.ACT_RECENTS);
                                } else {
                                    accessService.performAction(Protocol.ACT_HOME);
                                }
                                AppLogger.i("BT-Bridge", "Executed Windows key action: " + winAction);
                            } else {
                                AppLogger.w("BT-Bridge", "Windows key received but AccessibilityService not connected");
                            }
                            return;
                        }

                        // 4. Esc / Back Navigation Key
                        if (androidKc == 111 || androidKc == 4 || winVk == 27) {
                            if (accessService != null) {
                                accessService.performAction(Protocol.ACT_BACK);
                            }
                            return;
                        }

                        // 5. PrintScreen (Screenshot)
                        if (androidKc == 120 || winVk == 44) {
                            if (accessService != null) {
                                accessService.performAction(Protocol.ACT_SCREENSHOT);
                            }
                            return;
                        }

                        // 6. Volume & Media Controls
                        if (androidKc == 24) {
                            if (accessService != null) accessService.performAction(Protocol.ACT_VOLUME_UP);
                            return;
                        } else if (androidKc == 25) {
                            if (accessService != null) accessService.performAction(Protocol.ACT_VOLUME_DOWN);
                            return;
                        } else if (androidKc == 164) {
                            if (accessService != null) accessService.performAction(Protocol.ACT_VOLUME_MUTE);
                            return;
                        } else if (androidKc == 85) {
                            if (accessService != null) accessService.performAction(Protocol.ACT_MEDIA_PLAY_PAUSE);
                            return;
                        } else if (androidKc == 87) {
                            if (accessService != null) accessService.performAction(Protocol.ACT_MEDIA_NEXT);
                            return;
                        } else if (androidKc == 88) {
                            if (accessService != null) accessService.performAction(Protocol.ACT_MEDIA_PREV);
                            return;
                        } else if (androidKc == 187) { // Recents
                            if (accessService != null) accessService.performAction(Protocol.ACT_RECENTS);
                            return;
                        }

                        // 7. Direct Input IME Check (for text typing, chatting, Termux, etc.)
                        LapdroidInputMethodService ime = LapdroidInputMethodService.getInstance();
                        if (ime != null && ime.forwardKey(androidKc, unicodeChar, modifiers)) {
                            // Never record individual keystrokes.
                            return;
                        }

                        // 8. General Accessibility Text & Key Injection
                        if (accessService != null) {
                            accessService.injectTextOrKey(androidKc, unicodeChar, modifiers);
                        }

                        if (mStatusListener != null) {
                            final int finalKc = androidKc;
                            final char finalCh = unicodeChar;
                            final byte finalMod = modifiers;
                            mMainHandler.post(() -> {
                                if (mStatusListener != null && phoneAllowed() && cursor == mCursorOverlay)
                                    mStatusListener.onKeyInputReceived(finalKc, finalCh, finalMod);
                            });
                        }
                    }
                }
                break;
            }

            case Protocol.MSG_SYSTEM_ACTION: {
                if (length >= 1) {
                    byte action = bb.get();
                    InputAccessibilityService accessService = InputAccessibilityService.getInstance();
                    if (accessService != null) {
                        accessService.performAction(action);
                    }
                }
                break;
            }
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Lapdroid Bridge Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Background Bluetooth RFCOMM listener for Windows keyboard and mouse");
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, openIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent startIntent = new Intent(this, BluetoothBridgeService.class);
        startIntent.setAction(ACTION_START);
        PendingIntent startPi = PendingIntent.getService(this, 2, startIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent stopIntent = new Intent(this, BluetoothBridgeService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 3, stopIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent restartIntent = new Intent(this, BluetoothBridgeService.class);
        restartIntent.setAction(ACTION_RESTART);
        PendingIntent restartPi = PendingIntent.getService(this, 4, restartIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent exitIntent = new Intent(this, BluetoothBridgeService.class);
        exitIntent.setAction(ACTION_EXIT);
        PendingIntent exitPi = PendingIntent.getService(this, 5, exitIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        String title;
        if (mIsConnected && mConnectedDeviceName != null && !mConnectedDeviceName.isEmpty()) {
            title = "Connected to " + mConnectedDeviceName;
        } else if (mIsRunning) {
            title = mIsServerMode ? "Lapdroid · Listening for PC" : "Lapdroid · Bluetooth";
        } else {
            title = "Lapdroid (Stopped)";
        }

        builder.setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(openPi)
                .setOngoing(mIsRunning);

        Icon actionIcon = Icon.createWithResource(this, R.drawable.ic_launcher);

        if (mIsRunning) {
            // When running: Stop button, Restart button, Exit button
            builder.addAction(new Notification.Action.Builder(actionIcon, "Stop", stopPi).build());
            builder.addAction(new Notification.Action.Builder(actionIcon, "Restart", restartPi).build());
            builder.addAction(new Notification.Action.Builder(actionIcon, "Exit", exitPi).build());
        } else {
            // When not running: Start button and Exit button
            builder.addAction(new Notification.Action.Builder(actionIcon, "Start", startPi).build());
            builder.addAction(new Notification.Action.Builder(actionIcon, "Exit", exitPi).build());
        }

        return builder.build();
    }

    private void updateNotification(String text) {
        if (mIsExiting) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.notify(NOTIFICATION_ID, buildNotification(text));
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onDestroy() {
        mIsExiting = true;
        cancelAttempt();
        mMainHandler.removeCallbacksAndMessages(null);
        mIsConnected = false;
        if (sInstance == this) sInstance = null;
        for (Runnable listener : observers) listener.run();
        observers.clear();
        if (mAcceptThread != null) mAcceptThread.cancel();
        if (mConnectedThread != null) mConnectedThread.cancel();
        endPhoneControl();
        super.onDestroy();
    }
}
