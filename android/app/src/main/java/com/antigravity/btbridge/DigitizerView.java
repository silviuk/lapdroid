package com.antigravity.btbridge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

public class DigitizerView extends View {

    public interface StylusEventListener {
        void onStylusTelemetry(int pressure, int tiltDeg, boolean isBarrel, boolean isEraser, boolean isHover);
    }

    private Paint mBorderPaint;
    private Paint mActiveAreaPaint;
    private Paint mIndicatorPaint;
    private Paint mCrosshairPaint;
    private Paint mGridPaint;
    private Paint mTextPaint;

    private RectF mActiveRect = new RectF();
    private boolean mLockAspectRatio = true;
    private float mTargetAspect = 16f / 9f; // Standard PC display aspect ratio

    private float mLastX = -1;
    private float mLastY = -1;
    private float mLastPressure = 0f;
    private int mLastTiltDeg = 0;
    private boolean mIsContact = false;
    private int lastNormX, lastNormY;

    void sendPen(byte action, byte flags, int x, int y, int pressure, int tilt) {
        BluetoothBridgeService service = BluetoothBridgeService.getInstance();
        if (service != null) service.sendStylusEvent(action, flags, x, y, pressure, tilt, 0);
    }

    void releaseContact() {
        if (mIsContact) sendPen(Protocol.STYLUS_UP, (byte)0, lastNormX, lastNormY, 0, 0);
        mIsContact = mIsHover = false;
        mLastX = mLastY = -1;
        invalidate();
    }
    private boolean mIsHover = false;
    private boolean mIsBarrel = false;
    private boolean mIsEraser = false;

    private StylusEventListener mTelemetryListener;

    public DigitizerView(Context context) {
        super(context);
        init();
    }

    public DigitizerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DigitizerView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private int penColor, eraserColor, hoverColor;

    private void init() {
        penColor = getContext().getColor(R.color.m3_primary);
        eraserColor = getContext().getColor(R.color.m3_error);
        hoverColor = getContext().getColor(R.color.m3_secondary);
        setBackgroundColor(getContext().getColor(R.color.m3_surface_container_low));

        mBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mBorderPaint.setColor(penColor);
        mBorderPaint.setStyle(Paint.Style.STROKE);
        mBorderPaint.setStrokeWidth(3f);

        mActiveAreaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mActiveAreaPaint.setColor(getContext().getColor(R.color.m3_surface_container));
        mActiveAreaPaint.setStyle(Paint.Style.FILL);

        mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mGridPaint.setColor(getContext().getColor(R.color.m3_outline_variant));
        mGridPaint.setStyle(Paint.Style.STROKE);
        mGridPaint.setStrokeWidth(1f);
        mGridPaint.setPathEffect(new DashPathEffect(new float[]{6f, 6f}, 0));

        mIndicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mIndicatorPaint.setColor(penColor);
        mIndicatorPaint.setStyle(Paint.Style.FILL);

        mCrosshairPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mCrosshairPaint.setColor((penColor & 0x00FFFFFF) | 0x88000000);
        mCrosshairPaint.setStyle(Paint.Style.STROKE);
        mCrosshairPaint.setStrokeWidth(1.5f);

        mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mTextPaint.setColor(getContext().getColor(R.color.m3_success));
        mTextPaint.setTextSize(32f);
    }

    public void setTelemetryListener(StylusEventListener listener) {
        this.mTelemetryListener = listener;
    }

    public void setLockAspectRatio(boolean lock) {
        this.mLockAspectRatio = lock;
        updateActiveRect(getWidth(), getHeight());
        invalidate();
    }

    public boolean isLockAspectRatio() {
        return mLockAspectRatio;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateActiveRect(w, h);
    }

    private void updateActiveRect(int w, int h) {
        if (!mLockAspectRatio || w <= 0 || h <= 0) {
            mActiveRect.set(0, 0, w, h);
            return;
        }

        float currentAspect = (float) w / (float) h;
        if (currentAspect > mTargetAspect) {
            // Screen is wider than 16:9, fit to height
            float targetW = h * mTargetAspect;
            float padX = (w - targetW) / 2f;
            mActiveRect.set(padX, 0, padX + targetW, h);
        } else {
            // Screen is taller than 16:9, fit to width
            float targetH = w / mTargetAspect;
            float padY = (h - targetH) / 2f;
            mActiveRect.set(0, padY, w, padY + targetH);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return penEvent(event, 0, event.getActionMasked());
    }

    // Mixed-tool streams can place the stylus at any pointer index.
    final boolean penEvent(MotionEvent event, int index, int action) {
        int historySize = event.getHistorySize();

        if (action == MotionEvent.ACTION_MOVE) {
            // Send intermediate historical points to achieve ultra-smooth curves without packet saturation
            float prevX = -1, prevY = -1;
            for (int i = 0; i < historySize; i++) {
                float histX = event.getHistoricalX(index, i);
                float histY = event.getHistoricalY(index, i);
                float histPressure = event.getHistoricalPressure(index, i);
                if (prevX >= 0) {
                    float dx = histX - prevX;
                    float dy = histY - prevY;
                    if ((dx * dx + dy * dy) < 4f) { // Skip micro-subpixel duplicates
                        continue;
                    }
                }
                prevX = histX;
                prevY = histY;
                dispatchMotion(Protocol.STYLUS_MOVE, histX, histY, histPressure, event, index, false);
            }
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                mIsContact = true;
                mIsHover = false;
                dispatchMotion(Protocol.STYLUS_DOWN, event.getX(index), event.getY(index), event.getPressure(index), event, index, true);
                break;

            case MotionEvent.ACTION_MOVE:
                mIsContact = true;
                mIsHover = false;
                dispatchMotion(Protocol.STYLUS_MOVE, event.getX(index), event.getY(index), event.getPressure(index), event, index, true);
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mIsContact = false;
                dispatchMotion(Protocol.STYLUS_UP, event.getX(index), event.getY(index), 0f, event, index, true);
                break;
        }

        postInvalidateOnAnimation();
        return true;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        int index = 0;
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                mIsHover = true;
                mIsContact = false;
                dispatchMotion(Protocol.STYLUS_HOVER, event.getX(index), event.getY(index), 0f, event, index, true);
                postInvalidateOnAnimation();
                return true;

            case MotionEvent.ACTION_HOVER_EXIT:
                mIsHover = false;
                mLastX = -1;
                mLastY = -1;
                postInvalidateOnAnimation();
                return true;
        }

        return super.onGenericMotionEvent(event);
    }

    private void dispatchMotion(byte stylusAction, float x, float y, float rawPressure, MotionEvent event, int index, boolean updateVisuals) {
        // Clamp coordinates within active drawing rectangle
        float clampedX = Math.max(mActiveRect.left, Math.min(x, mActiveRect.right));
        float clampedY = Math.max(mActiveRect.top, Math.min(y, mActiveRect.bottom));

        float normXFloat = (mActiveRect.width() > 0) ? (clampedX - mActiveRect.left) / mActiveRect.width() : 0f;
        float normYFloat = (mActiveRect.height() > 0) ? (clampedY - mActiveRect.top) / mActiveRect.height() : 0f;

        int normX = (int) Math.max(0, Math.min(65535, normXFloat * 65535f));
        int normY = (int) Math.max(0, Math.min(65535, normYFloat * 65535f));

        // Pressure mapping with device calibration
        float maxPressure = 1.0f;
        try {
            android.view.InputDevice dev = event.getDevice();
            if (dev != null) {
                android.view.InputDevice.MotionRange range = dev.getMotionRange(MotionEvent.AXIS_PRESSURE, event.getSource());
                if (range != null && range.getMax() > 0) {
                    maxPressure = range.getMax();
                }
            }
        } catch (Exception ignored) {}

        float normPressure = Math.max(0f, Math.min(1f, rawPressure / maxPressure));
        int pressureInt = (int) (normPressure * 1024f);

        // When in contact (DOWN or MOVE), ensure pressure is non-zero so Windows Ink detects the stroke
        if ((stylusAction == Protocol.STYLUS_DOWN || stylusAction == Protocol.STYLUS_MOVE) && pressureInt < 32) {
            pressureInt = 32;
        }

        // Tilt angle
        float tiltRad = event.getAxisValue(MotionEvent.AXIS_TILT, index);
        int tiltDeg = (int) Math.toDegrees(tiltRad);

        // Tool type and button flags
        int toolType = event.getToolType(index);
        int buttonState = event.getButtonState();

        boolean isBarrel = (buttonState & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
                           (buttonState & MotionEvent.BUTTON_SECONDARY) != 0;
        boolean isEraser = (toolType == MotionEvent.TOOL_TYPE_ERASER);

        byte flags = Protocol.STYLUS_FLAG_IN_RANGE;
        if (stylusAction == Protocol.STYLUS_DOWN || stylusAction == Protocol.STYLUS_MOVE) {
            flags |= Protocol.STYLUS_FLAG_TIP;
        }
        if (isBarrel) {
            flags |= Protocol.STYLUS_FLAG_BARREL;
        }
        if (isEraser) {
            flags |= Protocol.STYLUS_FLAG_ERASER;
        }

        lastNormX = normX;
        lastNormY = normY;
        sendPen(stylusAction, flags, normX, normY, pressureInt, tiltDeg);

        if (updateVisuals) {
            mLastX = x;
            mLastY = y;
            mLastPressure = normPressure;
            mLastTiltDeg = tiltDeg;
            mIsBarrel = isBarrel;
            mIsEraser = isEraser;

            if (mTelemetryListener != null) {
                mTelemetryListener.onStylusTelemetry(pressureInt, tiltDeg, isBarrel, isEraser, mIsHover);
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        // 1. Draw active drawing area
        canvas.drawRect(mActiveRect, mActiveAreaPaint);
        canvas.drawRect(mActiveRect, mBorderPaint);

        // 2. Draw subtle guide cross in the center
        float cx = mActiveRect.centerX();
        float cy = mActiveRect.centerY();
        canvas.drawLine(mActiveRect.left, cy, mActiveRect.right, cy, mGridPaint);
        canvas.drawLine(cx, mActiveRect.top, cx, mActiveRect.bottom, mGridPaint);

        // 3. Draw stylus cursor / feedback circle
        if (mLastX >= 0 && mLastY >= 0) {
            float radius = 10f;
            if (mIsContact) {
                radius = 8f + (mLastPressure * 36f); // Scales dynamically with pressure
                mIndicatorPaint.setColor(mIsEraser ? eraserColor : penColor);
                mIndicatorPaint.setAlpha(220);
                canvas.drawCircle(mLastX, mLastY, radius, mIndicatorPaint);
            } else if (mIsHover) {
                mIndicatorPaint.setColor(hoverColor);
                mIndicatorPaint.setStyle(Paint.Style.STROKE);
                mIndicatorPaint.setStrokeWidth(2.5f);
                canvas.drawCircle(mLastX, mLastY, 14f, mIndicatorPaint);
                mIndicatorPaint.setStyle(Paint.Style.FILL);
            }

            // Crosshair lines
            canvas.drawLine(mLastX - 25, mLastY, mLastX + 25, mLastY, mCrosshairPaint);
            canvas.drawLine(mLastX, mLastY - 25, mLastX, mLastY + 25, mCrosshairPaint);
        }
    }
}
