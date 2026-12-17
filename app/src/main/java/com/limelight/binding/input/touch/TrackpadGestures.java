package com.limelight.binding.input.touch;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.ui.StreamViewport;
import com.limelight.ui.VirtualCursor;

import java.util.ArrayList;
import java.util.List;

/**
 * MoonlightPlus: touchscreen-as-trackpad gestures. "Resting fingers choose the button":
 *
 * TAP
 *   1 finger taps ................ left click (double tap = double click)
 *   1 resting + 1 taps ........... right click
 *   2 resting + 1 taps ........... middle click
 *   2 fingers tap together ....... right click
 *   3 fingers tap together ....... toggle soft keyboard
 * DRAG (button held)
 *   double tap, keep 2nd down .... left
 *   1 resting + 1 moves .......... right
 *   2 resting + 1 moves .......... middle
 * OTHER
 *   1 finger moves ............... cursor
 *   2 fingers move together ...... scroll (vertical and horizontal)
 *   2 fingers spread/pinch ....... zoom the stream view, or mouse wheel (setting)
 *
 * A finger that moves the cursor keeps doing so while another finger taps, so
 * "move with one finger, tap with another" gives a right click at the cursor.
 */
public class TrackpadGestures {
    public interface Host {
        void toggleKeyboard();
        /** A click or a drag finished (used to release one-shot modifiers of the key bar). */
        void onMouseActionDone();
    }

    private static final int TAP_MS = 250;
    private static final int DOUBLE_TAP_MS = 300;
    private static final int SIMULTANEOUS_MS = 120;
    private static final int CLICK_UP_DELAY_MS = 60;

    private static final float SLOP_DP = 8;          // movement that cancels a tap
    private static final float DECIDE_DP = 24;       // movement needed to pick a 2-finger gesture
    private static final float DOUBLE_TAP_DIST_DP = 48;
    private static final float SCROLL_DP_PER_NOTCH = 15;
    private static final float PINCH_DP_PER_NOTCH = 20;

    private static final int MODE_NONE = 0, MODE_CURSOR = 1, MODE_DOUBLE_TAP = 2,
            MODE_DRAG = 3, MODE_SCROLL = 4, MODE_PINCH = 5;

    private static class Finger {
        int id;
        float x, y;            // last position
        float downX, downY;    // for tap detection
        float phaseX, phaseY;  // reference since the last change of finger count
        long downTime;
        boolean everMoved;     // moved beyond the slop since down: not a tap
        boolean phaseMoved;    // moved beyond the slop since the last finger change
    }

    private final NvConnection conn;
    private final VirtualCursor virtualCursor; // may be null: relative mouse moves then
    private final StreamViewport viewport;     // may be null: no view zoom then
    private final View geomView;
    private final int referenceWidth, referenceHeight;
    private final float sensitivity;
    private final boolean pinchSendsWheel;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;

    private final List<Finger> fingers = new ArrayList<>();
    private int mode = MODE_NONE;
    private Finger driver;
    private byte dragButton;

    // Per gesture (first finger down -> last finger up)
    private int maxFingers;
    private boolean gestureActed; // a click/drag/scroll/pinch happened: no "fingers tap together"
    private boolean allTaps;

    private long lastTapUpTime;
    private float lastTapX, lastTapY;

    private float startSpan, startCx, startCy, lastSpan, lastCx, lastCy, startZoom;
    private float relAccX, relAccY, scrollAccX, scrollAccY, wheelAcc;

    public TrackpadGestures(Context context, NvConnection conn, VirtualCursor virtualCursor,
                            StreamViewport viewport, View geomView,
                            int referenceWidth, int referenceHeight,
                            float sensitivity, boolean pinchSendsWheel, Host host) {
        this.conn = conn;
        this.virtualCursor = virtualCursor;
        this.viewport = viewport;
        this.geomView = geomView;
        this.referenceWidth = referenceWidth;
        this.referenceHeight = referenceHeight;
        this.sensitivity = sensitivity;
        this.pinchSendsWheel = pinchSendsWheel || viewport == null;
        this.host = host;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    private Finger find(int id) {
        for (Finger f : fingers) {
            if (f.id == id) {
                return f;
            }
        }
        return null;
    }

    private static float dist(float x0, float y0, float x1, float y1) {
        return (float) Math.hypot(x1 - x0, y1 - y0);
    }

    private void rebasePhase() {
        for (Finger f : fingers) {
            f.phaseX = f.x;
            f.phaseY = f.y;
            f.phaseMoved = false;
        }
        if (fingers.size() >= 2) {
            Finger a = fingers.get(0), b = fingers.get(1);
            startSpan = lastSpan = dist(a.x, a.y, b.x, b.y);
            startCx = lastCx = (a.x + b.x) / 2;
            startCy = lastCy = (a.y + b.y) / 2;
        }
    }

    // ---- output helpers ----

    private void moveCursor(float dx, float dy) {
        dx *= sensitivity;
        dy *= sensitivity;
        if (virtualCursor != null) {
            virtualCursor.moveByScreenDelta(dx, dy);
            return;
        }
        int w = geomView.getWidth(), h = geomView.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        relAccX += dx * referenceWidth / w;
        relAccY += dy * referenceHeight / h;
        int ix = (int) relAccX, iy = (int) relAccY;
        if (ix != 0 || iy != 0) {
            relAccX -= ix;
            relAccY -= iy;
            conn.sendMouseMove((short) ix, (short) iy);
        }
    }

    private void click(final byte button) {
        conn.sendMouseButtonDown(button);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                conn.sendMouseButtonUp(button);
                host.onMouseActionDone();
            }
        }, CLICK_UP_DELAY_MS);
    }

    private void startDrag(Finger mover, byte button) {
        mode = MODE_DRAG;
        driver = mover;
        dragButton = button;
        gestureActed = true;
        conn.sendMouseButtonDown(button);
    }

    private void endDrag() {
        conn.sendMouseButtonUp(dragButton);
        host.onMouseActionDone();
        mode = MODE_NONE;
        driver = null;
    }

    private void scroll(float dx, float dy) {
        float perNotch = SCROLL_DP_PER_NOTCH * density;
        // Content follows the finger
        scrollAccY += dy / perNotch * 120;
        scrollAccX += -dx / perNotch * 120;
        int iy = (int) scrollAccY, ix = (int) scrollAccX;
        if (iy != 0) {
            scrollAccY -= iy;
            conn.sendMouseHighResScroll((short) iy);
        }
        if (ix != 0) {
            scrollAccX -= ix;
            conn.sendMouseHighResHScroll((short) ix);
        }
    }

    // ---- event handling ----

    public void onTouchEvent(MotionEvent event) {
        long now = event.getEventTime();
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                fingers.clear();
                Finger f = addFinger(event, event.getActionIndex(), now);
                maxFingers = 1;
                gestureActed = false;
                allTaps = true;
                driver = f;
                if (now - lastTapUpTime < DOUBLE_TAP_MS &&
                        dist(f.x, f.y, lastTapX, lastTapY) < DOUBLE_TAP_DIST_DP * density) {
                    mode = MODE_DOUBLE_TAP;
                }
                else {
                    mode = MODE_CURSOR;
                }
                break;
            }

            case MotionEvent.ACTION_POINTER_DOWN: {
                addFinger(event, event.getActionIndex(), now);
                maxFingers = Math.max(maxFingers, fingers.size());
                if (mode == MODE_DRAG) {
                    // Extra fingers during a drag are ignored
                    break;
                }
                mode = MODE_NONE;
                rebasePhase();
                break;
            }

            case MotionEvent.ACTION_MOVE:
                onMove(event, now);
                break;

            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP: {
                boolean canceled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0;
                if (canceled) {
                    cancel();
                    break;
                }
                onFingerUp(event.getPointerId(event.getActionIndex()), now);
                break;
            }

            case MotionEvent.ACTION_CANCEL:
                cancel();
                break;
        }
    }

    private Finger addFinger(MotionEvent event, int index, long now) {
        Finger f = new Finger();
        f.id = event.getPointerId(index);
        f.x = f.downX = f.phaseX = event.getX(index);
        f.y = f.downY = f.phaseY = event.getY(index);
        f.downTime = now;
        fingers.add(f);
        return f;
    }

    private void onMove(MotionEvent event, long now) {
        float slop = SLOP_DP * density;
        float driverDx = 0, driverDy = 0;
        Finger moved1 = null;
        float moved1Dx = 0, moved1Dy = 0;

        for (int i = 0; i < event.getPointerCount(); i++) {
            Finger f = find(event.getPointerId(i));
            if (f == null) {
                continue;
            }
            float x = event.getX(i), y = event.getY(i);
            float dx = x - f.x, dy = y - f.y;
            f.x = x;
            f.y = y;
            if (!f.everMoved && dist(f.downX, f.downY, x, y) > slop) {
                f.everMoved = true;
            }
            if (!f.phaseMoved && dist(f.phaseX, f.phaseY, x, y) > slop) {
                f.phaseMoved = true;
            }
            if (f == driver) {
                driverDx = dx;
                driverDy = dy;
            }
            if (f.phaseMoved && (dx != 0 || dy != 0)) {
                moved1 = f;
                moved1Dx = dx;
                moved1Dy = dy;
            }
        }

        switch (mode) {
            case MODE_CURSOR:
                if (driver != null && driver.everMoved) {
                    moveCursor(driverDx, driverDy);
                }
                break;

            case MODE_DOUBLE_TAP:
                if (driver != null && driver.everMoved) {
                    // Double tap and drag: left button held
                    startDrag(driver, MouseButtonPacket.BUTTON_LEFT);
                    moveCursor(driverDx, driverDy);
                }
                break;

            case MODE_DRAG:
                moveCursor(driverDx, driverDy);
                break;

            case MODE_SCROLL: {
                Finger a = fingers.get(0), b = fingers.get(1);
                float cx = (a.x + b.x) / 2, cy = (a.y + b.y) / 2;
                scroll(cx - lastCx, cy - lastCy);
                lastCx = cx;
                lastCy = cy;
                break;
            }

            case MODE_PINCH: {
                Finger a = fingers.get(0), b = fingers.get(1);
                float span = dist(a.x, a.y, b.x, b.y);
                if (pinchSendsWheel) {
                    wheelAcc += (span - lastSpan) / (PINCH_DP_PER_NOTCH * density) * 120;
                    int iw = (int) wheelAcc;
                    if (iw != 0) {
                        wheelAcc -= iw;
                        conn.sendMouseHighResScroll((short) iw);
                    }
                }
                else if (startSpan > 0) {
                    viewport.setZoom(startZoom * span / startSpan);
                }
                lastSpan = span;
                break;
            }

            case MODE_NONE:
                decideMultiFinger(now, moved1, moved1Dx, moved1Dy);
                break;
        }
    }

    private void decideMultiFinger(long now, Finger mover, float dx, float dy) {
        if (fingers.size() < 2) {
            return;
        }

        float decide = DECIDE_DP * density;
        List<Finger> moving = new ArrayList<>();
        for (Finger f : fingers) {
            if (f.phaseMoved) {
                moving.add(f);
            }
        }

        if (fingers.size() == 2 && moving.size() == 2) {
            Finger a = fingers.get(0), b = fingers.get(1);
            float span = dist(a.x, a.y, b.x, b.y);
            float cx = (a.x + b.x) / 2, cy = (a.y + b.y) / 2;
            if (Math.abs(span - startSpan) > decide) {
                mode = MODE_PINCH;
                gestureActed = true;
                lastSpan = span;
                startSpan = span;
                wheelAcc = 0;
                if (!pinchSendsWheel) {
                    startZoom = viewport.getZoom();
                    if (virtualCursor == null && geomView.getWidth() > 0 && geomView.getHeight() > 0) {
                        viewport.setFocus((cx - geomView.getX()) / geomView.getWidth(),
                                (cy - geomView.getY()) / geomView.getHeight());
                    }
                }
            }
            else if (dist(startCx, startCy, cx, cy) > decide) {
                mode = MODE_SCROLL;
                gestureActed = true;
                lastCx = cx;
                lastCy = cy;
                scrollAccX = scrollAccY = 0;
            }
            return;
        }

        if (moving.size() == 1) {
            Finger m = moving.get(0);
            long newestOther = 0;
            boolean othersResting = true;
            for (Finger f : fingers) {
                if (f == m) {
                    continue;
                }
                newestOther = Math.max(newestOther, f.downTime);
                if (now - f.downTime <= TAP_MS) {
                    othersResting = false;
                }
            }
            boolean moverIsNewest = m.downTime >= newestOther;

            if (moverIsNewest || othersResting) {
                // Wait for a clear move so a 2-finger scroll that starts unevenly isn't taken for a drag
                if (dist(m.phaseX, m.phaseY, m.x, m.y) > decide) {
                    int resting = fingers.size() - 1;
                    startDrag(m, resting == 1 ? MouseButtonPacket.BUTTON_RIGHT : MouseButtonPacket.BUTTON_MIDDLE);
                }
            }
            else if (m == mover) {
                // An older finger keeps moving the cursor while a new finger may be tapping
                moveCursor(dx, dy);
            }
        }
    }

    private void onFingerUp(int pointerId, long now) {
        Finger f = find(pointerId);
        if (f == null) {
            return;
        }

        boolean isTap = !f.everMoved && (now - f.downTime) <= TAP_MS;
        if (!isTap) {
            allTaps = false;
        }

        fingers.remove(f);

        switch (mode) {
            case MODE_DRAG:
                if (f == driver || fingers.size() < 1 || isRestingFinger(f)) {
                    endDrag();
                }
                break;

            case MODE_DOUBLE_TAP:
                if (isTap) {
                    // Second tap: double click
                    click(MouseButtonPacket.BUTTON_LEFT);
                    gestureActed = true;
                }
                lastTapUpTime = 0;
                mode = MODE_NONE;
                break;

            case MODE_CURSOR:
                if (isTap && maxFingers == 1) {
                    click(MouseButtonPacket.BUTTON_LEFT);
                    gestureActed = true;
                    lastTapUpTime = now;
                    lastTapX = f.downX;
                    lastTapY = f.downY;
                }
                mode = MODE_NONE;
                break;

            case MODE_SCROLL:
            case MODE_PINCH:
                mode = MODE_NONE;
                break;

            case MODE_NONE:
                if (isTap && !fingers.isEmpty()) {
                    long newestOther = 0;
                    for (Finger o : fingers) {
                        newestOther = Math.max(newestOther, o.downTime);
                    }
                    if (f.downTime > newestOther + SIMULTANEOUS_MS) {
                        // Tap while other fingers rest: the number of resting fingers picks the button
                        click(fingers.size() == 1 ? MouseButtonPacket.BUTTON_RIGHT : MouseButtonPacket.BUTTON_MIDDLE);
                        gestureActed = true;
                    }
                    // Otherwise the fingers tapped together: handled when all are up
                }
                break;
        }

        if (fingers.isEmpty()) {
            if (!gestureActed && allTaps && maxFingers >= 2) {
                if (maxFingers == 2) {
                    click(MouseButtonPacket.BUTTON_RIGHT);
                }
                else if (maxFingers == 3) {
                    host.toggleKeyboard();
                }
            }
            mode = MODE_NONE;
            driver = null;
        }
        else if (mode != MODE_DRAG) {
            rebasePhase();
            if (fingers.size() == 1) {
                // The remaining finger moves the cursor
                mode = MODE_CURSOR;
                driver = fingers.get(0);
            }
            else {
                mode = MODE_NONE;
            }
        }
    }

    private boolean isRestingFinger(Finger f) {
        // During a drag every finger except the driver and late extra fingers is resting.
        // Simplification: any finger lifting other than an extra finger ends the drag.
        return f != driver;
    }

    public void cancel() {
        if (mode == MODE_DRAG) {
            endDrag();
        }
        fingers.clear();
        mode = MODE_NONE;
        driver = null;
        lastTapUpTime = 0;
    }
}
