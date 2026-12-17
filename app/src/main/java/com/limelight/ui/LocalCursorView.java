package com.limelight.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.View;

/**
 * MoonlightPlus: local cursor overlay.
 *
 * Draws an arrow at the client-side cursor position ({@link VirtualCursor}) as soon as it
 * moves, without waiting for the host cursor to come back in the video. With latency the host
 * cursor follows behind; this one is always under the finger. It doesn't take touches.
 */
public class LocalCursorView extends View implements VirtualCursor.PositionListener, StreamViewport.GeometryListener {
    private final Path arrow = new Path();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean dot;
    private final float dotRadius;
    private float nx = 0.5f, ny = 0.5f;           // cursor, normalized in the stream
    private float geomX, geomY, geomW, geomH;     // displayed stream rectangle (container coordinates)

    public LocalCursorView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        float u = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, getResources().getDisplayMetrics());
        // Classic arrow, tip at (0,0), about 20 dp high
        dotRadius = 3.5f * u;
        arrow.moveTo(0, 0);
        arrow.lineTo(0, 18 * u);
        arrow.lineTo(4.5f * u, 13.8f * u);
        arrow.lineTo(7.6f * u, 20.5f * u);
        arrow.lineTo(10.4f * u, 19.2f * u);
        arrow.lineTo(7.4f * u, 12.7f * u);
        arrow.lineTo(13 * u, 12.7f * u);
        arrow.close();

        fill.setColor(0xFFFFFFFF);
        fill.setStyle(Paint.Style.FILL);
        stroke.setColor(0xFF000000);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.4f * u);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    /** true: small white dot circled with black, centered on the position; false: arrow. */
    public void setDot(boolean dot) {
        this.dot = dot;
        invalidate();
    }

    @Override
    public void onCursorMoved(float nx, float ny) {
        this.nx = nx;
        this.ny = ny;
        invalidate();
    }

    @Override
    public void onGeometryChanged(float x, float y, float width, float height) {
        geomX = x;
        geomY = y;
        geomW = width;
        geomH = height;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (geomW <= 0 || geomH <= 0) {
            return;
        }
        canvas.save();
        canvas.translate(geomX + nx * geomW, geomY + ny * geomH);
        if (dot) {
            canvas.drawCircle(0, 0, dotRadius, fill);
            canvas.drawCircle(0, 0, dotRadius, stroke);
        }
        else {
            canvas.drawPath(arrow, fill);
            canvas.drawPath(arrow, stroke);
        }
        canvas.restore();
    }
}
