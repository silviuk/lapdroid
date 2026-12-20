package com.antigravity.btbridge;

// One instance per socket. A remote message can revoke permission to control
// Android, but only a local confirmation can grant it.
final class InputAccess {
    static final int NONE = 0, PC = 1, TABLET = 2, PHONE = 3;
    private volatile int mode;
    private volatile int generation;

    boolean is(int target) { return mode == target; }
    int generation() { return generation; }

    synchronized boolean confirmPhone(boolean allow) {
        if (mode == PC || mode == TABLET) return false;
        generation++;
        mode = allow ? PHONE : NONE;
        return true;
    }

    synchronized boolean fromWindows(int value) {
        boolean phone = mode == PHONE;
        if (phone && value == NONE) return false; // Release PC input before starting capture.
        generation++;
        mode = (value == PC || value == TABLET) ? value : NONE;
        return phone;
    }
}
