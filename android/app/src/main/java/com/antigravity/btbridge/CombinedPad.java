package com.antigravity.btbridge;

import android.view.MotionEvent;
import static android.view.MotionEvent.*;

final class CombinedPad extends DigitizerView {
    private final TouchRouter router = new TouchRouter();
    private final PcActivity pc;
    private final PcPad mouse;

    CombinedPad(PcActivity pc, PcPad mouse) {
        super(pc);
        this.pc = pc;
        this.mouse = mouse;
        setContentDescription("Pen drawing area and finger touchpad");
    }

    // Use the same grant as the keyboard, even during disconnect or a mode change.
    @Override void sendPen(byte action, byte flags, int x, int y, int pressure, int tilt) {
        pc.commands.pen(action, flags, x, y, pressure, tilt);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (router.drawing()) reset();
        super.onSizeChanged(w, h, oldW, oldH);
    }

    void reset() {
        router.reset();
        mouse.reset();
        releaseContact();
    }

    private static boolean pen(int tool) {
        return tool == TOOL_TYPE_STYLUS || tool == TOOL_TYPE_ERASER;
    }

    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        if (!pen(e.getToolType(0)) || router.drawing()) return false;
        int action = e.getActionMasked();
        if (action == ACTION_HOVER_MOVE || action == ACTION_HOVER_ENTER || action == ACTION_HOVER_EXIT) {
            router.hover(e.getEventTime(), action != ACTION_HOVER_EXIT);
            if (action != ACTION_HOVER_EXIT && pc.option("palm")) mouse.cancelGesture();
        }
        return super.onGenericMotionEvent(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == ACTION_CANCEL) {
            reset();
            return true;
        }
        if (action == ACTION_DOWN && router.drawing()) reset();
        boolean down = action == ACTION_DOWN || action == ACTION_POINTER_DOWN;
        boolean up = action == ACTION_UP || action == ACTION_POINTER_UP;
        int changed = e.getActionIndex();
        int tool = e.getToolType(changed);
        int fingers = 0;
        float x = 0, y = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (e.getToolType(i) != TOOL_TYPE_FINGER) continue;
            if (fingers++ == 0) x = e.getX(i);
            y += e.getY(i);
        }
        if (down && pen(tool) && router.startPen(e.getPointerId(changed))) {
            if (pc.option("palm")) mouse.cancelGesture();
            penEvent(e, changed, ACTION_DOWN);
        }
        boolean blocked = router.blockFingers(pc.option("palm"), e.getEventTime(), fingers);
        if (router.drawing()) {
            int index = e.findPointerIndex(router.penId());
            if (index < 0) {
                releaseContact();
                router.endPen();
            } else if (up && changed == index) {
                penEvent(e, index, ACTION_UP);
                router.endPen();
            } else if (action == ACTION_MOVE) {
                penEvent(e, index, ACTION_MOVE);
            }
        }
        if (fingers > 0) {
            if (blocked) {
                mouse.cancelGesture();
            } else if (action == ACTION_MOVE || tool == TOOL_TYPE_FINGER) {
                int gesture = ACTION_MOVE;
                if (down) gesture = fingers == 1 ? ACTION_DOWN : ACTION_POINTER_DOWN;
                if (up) gesture = fingers == 1 ? ACTION_UP : ACTION_POINTER_UP;
                if (up && (e.getFlags() & FLAG_CANCELED) != 0) gesture = ACTION_CANCEL;
                mouse.gesture(gesture, fingers, x, y / fingers);
            }
            if (up && tool == TOOL_TYPE_FINGER && fingers == 1)
                router.blockFingers(false, e.getEventTime(), 0);
        }
        return true;
    }
}
