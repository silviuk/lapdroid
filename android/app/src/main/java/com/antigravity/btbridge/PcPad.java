package com.antigravity.btbridge;

import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.TextView;
import android.view.Gravity;

final class PcPad extends TextView {
    private final PcActivity pc;
    private final int slop;
    private float x, y, startX, startY, rx, ry;
    private boolean tap, scrolling, dragging, active;
    private final Runnable hold = this::startDrag;

    private void startDrag() {
        if (tap && pc.option("drag")) {
            tap = false;
            dragging = true;
            if (pc.option("haptics")) performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            pc.commands.button(Protocol.BTN_LEFT, true);
            setText("Dragging · lift to release");
        }
    }

    PcPad(PcActivity context) {
        super(context);
        pc = context;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setGravity(Gravity.CENTER);
        setTextColor(context.getColor(R.color.m3_on_surface_variant));
        setBackgroundResource(R.drawable.m3_card_bg);
        setClickable(true);
        reset();
    }

    void cancelGesture() {
        if (active) reset();
    }

    void reset() {
        removeCallbacks(hold);
        if (dragging) pc.commands.button(Protocol.BTN_LEFT, false);
        active = dragging = scrolling = tap = false;
        setText("Slide to point  ·  Two fingers to scroll" +
                (pc.option("drag") ? "\nHold and move to drag" : ""));
    }

    @Override public boolean performClick() {
        super.performClick();
        if (pc.option("tap")) { pc.vibrateKey(this); pc.click(Protocol.BTN_LEFT); }
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int count = e.getPointerCount();
        return gesture(e.getActionMasked(), count, e.getX(),
                count == 2 ? (e.getY(0) + e.getY(1)) / 2 : e.getY());
    }

    boolean gesture(int action, int count, float px, float py) {
        if (!active && action != MotionEvent.ACTION_DOWN) return true;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                reset();
                active = tap = true;
                x = startX = px;
                y = startY = py;
                rx = ry = 0;
                postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                reset();
                if (count == 2) {
                    active = scrolling = true;
                    y = py;
                    ry = 0;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (scrolling) {
                    float next = py;
                    ry += (y - next) * (pc.option("reverse") ? -1 : 1)
                            * pc.speed("scroll") / pc.dp(32);
                    int ticks = (int)ry;
                    ry -= ticks;
                    pc.commands.pair(Protocol.MSG_MOUSE_WHEEL, ticks * 120, 0);
                    y = next;
                } else {
                    if (tap && Math.hypot(px-startX, py-startY) <= slop) break;
                    tap = false;
                    float gain = pc.speed("pointer");
                    rx += (px-x) * gain;
                    ry += (py-y) * gain;
                    pc.commands.pair(Protocol.MSG_MOUSE_MOVE, (int)rx, (int)ry);
                    rx -= (int)rx;
                    ry -= (int)ry;
                    x = px;
                    y = py;
                }
                break;
            case MotionEvent.ACTION_UP:
                if (tap) performClick();
                reset();
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_UP:
                reset();
                break;
        }
        return true;
    }
}
