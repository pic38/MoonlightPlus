package com.limelight.ui;

import com.limelight.nvstream.NvConnection;

/**
 * MoonlightPlus: client-side mouse cursor.
 *
 * In FILL_HEIGHT mode the client must know where the host cursor is to pan the view.
 * Relative moves can't give that (host pointer acceleration makes it drift), so we keep
 * our own cursor position and send absolute positions to the host.
 *
 * Movements are given in screen pixels and converted so that the cursor moves 1:1 with
 * the finger (or mouse) on the phone screen, whatever the zoom level.
 */
public class VirtualCursor {
    private final NvConnection conn;
    private final StreamViewport viewport;
    private final int streamW, streamH;

    private float x, y; // in stream pixels

    /** MoonlightPlus: notified of every client-side cursor move (normalized 0..1). */
    public interface PositionListener {
        void onCursorMoved(float nx, float ny);
    }
    private PositionListener positionListener;

    public void setPositionListener(PositionListener listener) {
        positionListener = listener;
        if (listener != null) {
            listener.onCursorMoved(x / streamW, y / streamH);
        }
    }

    public VirtualCursor(NvConnection conn, StreamViewport viewport, int streamW, int streamH) {
        this.conn = conn;
        this.viewport = viewport;
        this.streamW = streamW;
        this.streamH = streamH;
        this.x = streamW / 2.0f;
        this.y = streamH / 2.0f;
    }

    public void moveByScreenDelta(float dx, float dy) {
        int displayedW = viewport.getDisplayedWidth();
        int displayedH = viewport.getDisplayedHeight();
        if (displayedW <= 0 || displayedH <= 0) {
            return;
        }

        x += dx * streamW / displayedW;
        y += dy * streamH / displayedH;
        x = Math.max(0, Math.min(x, streamW - 1));
        y = Math.max(0, Math.min(y, streamH - 1));

        conn.sendMousePosition((short) x, (short) y, (short) streamW, (short) streamH);
        viewport.followCursor(x / streamW, y / streamH);
        if (positionListener != null) {
            positionListener.onCursorMoved(x / streamW, y / streamH);
        }
    }

    /** Absolute position update coming from elsewhere (absolute touch, stylus, hover mouse). */
    public void setNormalizedPosition(float nx, float ny) {
        x = nx * streamW;
        y = ny * streamH;
        viewport.followCursor(nx, ny);
        if (positionListener != null) {
            positionListener.onCursorMoved(nx, ny);
        }
    }
}
