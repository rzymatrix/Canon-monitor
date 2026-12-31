package com.canonmonitor.livetest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A white ring with a red dot to start recording, or a red square to stop. */
final class RecordButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean recording;

    RecordButton(Context context) {
        super(context);
        show(false);
    }

    void show(boolean recording) {
        this.recording = recording;
        setContentDescription(recording ? "Stop recording" : "Start recording");
        invalidate();
    }

    @Override public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        setAlpha(pressed ? 0.6f : 1);
    }

    @Override protected void onDraw(Canvas canvas) {
        float middle = getWidth() / 2f, ring = getWidth() * 0.06f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66000000);
        canvas.drawCircle(middle, middle, middle, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ring);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(middle, middle, middle - ring, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFF3B30);
        if (recording) {
            float half = getWidth() * 0.19f, corner = getWidth() * 0.06f;
            canvas.drawRoundRect(middle - half, middle - half, middle + half, middle + half, corner, corner, paint);
        } else {
            canvas.drawCircle(middle, middle, getWidth() * 0.34f, paint);
        }
    }
}
