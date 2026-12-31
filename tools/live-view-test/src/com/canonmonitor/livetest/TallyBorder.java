package com.canonmonitor.livetest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** The red line around the screen while recording. Its inner edge follows the screen's rounded corners. */
final class TallyBorder extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final float thickness;
    private float topLeft, topRight, bottomRight, bottomLeft;

    TallyBorder(Context context, float thickness, int color) {
        super(context);
        this.thickness = thickness;
        paint.setColor(color);
    }

    /** Corner sizes of the screen itself, in pixels. */
    void setCorners(float topLeft, float topRight, float bottomRight, float bottomLeft) {
        this.topLeft = topLeft;
        this.topRight = topRight;
        this.bottomRight = bottomRight;
        this.bottomLeft = bottomLeft;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        // Everything outside the inner edge is filled, so the line has no gap even if the glass curves differently.
        float a = inner(topLeft), b = inner(topRight), c = inner(bottomRight), d = inner(bottomLeft);
        shape.reset();
        shape.setFillType(Path.FillType.EVEN_ODD);
        shape.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
        shape.addRoundRect(thickness, thickness, getWidth() - thickness, getHeight() - thickness,
                new float[] {a, a, b, b, c, c, d, d}, Path.Direction.CW);
        canvas.drawPath(shape, paint);
    }

    private float inner(float corner) { return Math.max(0, corner - thickness); }
}
