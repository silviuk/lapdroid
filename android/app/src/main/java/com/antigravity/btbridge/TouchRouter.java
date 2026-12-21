package com.antigravity.btbridge;

// Maintain independent lifetimes for the pen and the touchpad. Pointer indices
// can change when a finger lifts, but the ID of an active stylus stays stable.
final class TouchRouter {
    static final int NONE = -1;
    private int penId = NONE;
    private boolean suppress;
    private long hoverUntil;

    int penId() { return penId; }
    boolean drawing() { return penId != NONE; }

    void reset() {
        penId = NONE;
        suppress = false;
        hoverUntil = 0;
    }

    void hover(long time, boolean nearby) {
        // Some devices omit HOVER_EXIT when a stylus leaves the screen.
        hoverUntil = nearby ? time + 350 : 0;
    }

    boolean startPen(int id) {
        if (drawing()) return false;
        penId = id;
        return true;
    }

    void endPen() {
        penId = NONE;
        hoverUntil = 0;
    }

    boolean blockFingers(boolean reject, long time, int count) {
        if (count == 0) suppress = false;
        else if (reject && (drawing() || time < hoverUntil)) suppress = true;
        // Never reinterpret a resting palm as a new tap after a pen lift.
        return suppress;
    }
}
