package com.archnemesis007.tapelens;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/**
 * The centre reticle. Two taps on the glass is two taps too many — measuring happens
 * with this fixed ring plus the ＋ button, so a finger never occludes the hit test.
 */
final class ReticleView extends View {

    static final int STATE_OFF = 0;
    static final int STATE_READY = 1;
    static final int STATE_WARN = 2;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int state = STATE_OFF;
    private float offsetX;
    private float offsetY;

    ReticleView(Context context) {
        super(context);
        setWillNotDraw(false);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(2f));
        dotPaint.setStyle(Paint.Style.FILL);
        tickPaint.setStrokeWidth(dp(1.5f));
    }

    void setState(int newState) {
        if (state != newState) {
            state = newState;
            invalidate();
        }
    }

    int state() {
        return state;
    }

    /** Nudge the ring off-centre so the aim can be fine-tuned without moving the phone. */
    void setOffset(float dx, float dy) {
        if (Math.abs(dx - offsetX) > 0.4f || Math.abs(dy - offsetY) > 0.4f) {
            offsetX = dx;
            offsetY = dy;
            invalidate();
        }
    }

    float offsetX() {
        return offsetX;
    }

    float offsetY() {
        return offsetY;
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f + offsetX;
        float cy = getHeight() / 2f + offsetY;
        float radius = dp(26f);

        int color;
        switch (state) {
            case STATE_READY:
                color = Color.rgb(124, 255, 178);
                break;
            case STATE_WARN:
                color = Color.rgb(255, 200, 97);
                break;
            default:
                color = Color.argb(120, 234, 246, 255);
                break;
        }

        ringPaint.setColor(color);
        canvas.drawCircle(cx, cy, radius, ringPaint);

        tickPaint.setColor(color);
        canvas.drawLine(cx, cy - radius - dp(9f), cx, cy - radius, tickPaint);
        canvas.drawLine(cx, cy + radius, cx, cy + radius + dp(9f), tickPaint);

        dotPaint.setColor(color);
        canvas.drawCircle(cx, cy, dp(2.5f), dotPaint);
    }
}
