package com.limelight.binding.input.touch;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.ui.StreamViewport;
import com.limelight.ui.VirtualCursor;

import java.util.ArrayList;
import java.util.List;

/**
 * MoonlightPlus: touchscreen-as-trackpad gestures, driven by a {@link GesturePreset}.
 *
 * Recognized gestures (see GesturePreset for their names):
 *  - 1 finger: move = cursor, tap, double tap held + drag, long press, long press + drag
 *  - 1 or 2 resting fingers + another finger: tap, drag, double tap held + drag
 *  - 2 or 3 fingers tapping together
 *  - 2 fingers moving together (scroll) or spreading (pinch)
 *
 * A finger is "resting" once it has stayed down for a tap duration; a finger that moves the
 * cursor keeps doing so while another finger taps.
 */
public class TrackpadGestures {
    public interface Host {
        void toggleKeyboard();
        /** A click or a drag finished (used to release one-shot modifiers of the key bar). */
        void onMouseActionDone();
    }

    private static final int TAP_MS = 250;
    private static final int LONG_PRESS_MS = 500;
    private static final int DOUBLE_TAP_MS = 300;
    private static final int SIMULTANEOUS_MS = 120;
    private static final int CLICK_UP_DELAY_MS = 60;

    private static final float SLOP_DP = 8;          // movement that cancels a tap
    private static final float DECIDE_DP = 24;       // movement needed to pick a multi-finger gesture
    private static final float DOUBLE_TAP_DIST_DP = 48;
    private static final float SCROLL_DP_PER_NOTCH = 15;
    private static final float PINCH_DP_PER_NOTCH = 20;

    private static final int MODE_NONE = 0, MODE_CURSOR = 1, MODE_DOUBLE_TAP = 2,
            MODE_DRAG = 3, MODE_SCROLL = 4, MODE_PINCH = 5, MODE_REST_DOUBLE_TAP = 6,
            MODE_LONG_PRESSED = 7;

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
    private float sensitivity;
    private float acceleration;     // 0..1: fast moves go further than slow ones
    private float zoomCompensation; // 0..1: 0 = cursor follows the finger on screen, 1 = same PC distance at any zoom
    private GesturePreset preset;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;

    private final List<Finger> fingers = new ArrayList<>();
    private int mode = MODE_NONE;
    private Finger driver;
    private byte dragButton;
    private boolean dragHasButton;

    // Per gesture (first finger down -> last finger up)
    private int maxFingers;
    private boolean gestureActed; // a click/drag/scroll/pinch happened: no "fingers tap together"
    private boolean allTaps;

    private boolean deferTaps = true;
    private int deferMs = DOUBLE_TAP_MS;
    private byte pendingButton; // deferred click, 0 if none
    private long lastTapUpTime;
    private float lastTapX, lastTapY;
    private long lastRestTapUpTime;
    private float lastRestTapX, lastRestTapY;

    private float startSpan, startCx, startCy, lastSpan, lastCx, lastCy;
    private float relAccX, relAccY, scrollAccX, scrollAccY, wheelAcc;
    private long lastMoveTime;
    private float smoothedSpeed; // dp per ms

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (mode == MODE_CURSOR && fingers.size() == 1 && driver != null && !driver.everMoved) {
                mode = MODE_LONG_PRESSED;
                geomView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
        }
    };

    public TrackpadGestures(Context context, NvConnection conn, VirtualCursor virtualCursor,
                            StreamViewport viewport, View geomView,
                            int referenceWidth, int referenceHeight,
                            float sensitivity, GesturePreset preset, Host host) {
        this.conn = conn;
        this.virtualCursor = virtualCursor;
        this.viewport = viewport;
        this.geomView = geomView;
        this.referenceWidth = referenceWidth;
        this.referenceHeight = referenceHeight;
        this.sensitivity = sensitivity;
        this.preset = preset;
        this.host = host;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    // ---- live settings ----

    public void setSensitivity(float sensitivity) {
        this.sensitivity = sensitivity;
    }

    public void setAcceleration(float acceleration) {
        this.acceleration = Math.max(0f, Math.min(acceleration, 1f));
    }

    public void setZoomCompensation(float zoomCompensation) {
        this.zoomCompensation = Math.max(0f, Math.min(zoomCompensation, 1f));
    }

    /**
     * Deferred taps: the click of a tap waits for a possible second tap, so that "double tap and
     * drag" sends a plain drag instead of a click followed by a press (seen as a double click).
     */
    public void setDeferredTaps(boolean enabled, int delayMs) {
        flushPendingClick();
        deferTaps = enabled;
        deferMs = Math.max(100, Math.min(delayMs, 1000));
    }

    private int doubleTapWindow() {
        return deferTaps ? deferMs : DOUBLE_TAP_MS;
    }

    /** Click of a tap, sent now or later (see setDeferredTaps). */
    private boolean tapClick(String gesture, String dragGesture) {
        byte button = buttonOf(preset.get(gesture));
        if (!deferTaps || button == 0 || !hasAction(dragGesture)) {
            return doTapAction(gesture);
        }
        flushPendingClick();
        pendingButton = button;
        handler.postDelayed(pendingClickRunnable, deferMs);
        return true;
    }

    private final Runnable pendingClickRunnable = new Runnable() {
        @Override
        public void run() {
            flushPendingClick();
        }
    };

    /** Sends the deferred click, if any. Returns the delay before another click can follow. */
    private int flushPendingClick() {
        handler.removeCallbacks(pendingClickRunnable);
        if (pendingButton == 0) {
            return 0;
        }
        final byte button = pendingButton;
        pendingButton = 0;
        conn.sendMouseButtonDown(button);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                conn.sendMouseButtonUp(button);
                host.onMouseActionDone();
            }
        }, CLICK_UP_DELAY_MS);
        return 2 * CLICK_UP_DELAY_MS;
    }

    /** The second tap turned into a drag: the first click must not be sent. */
    private void dropPendingClick() {
        handler.removeCallbacks(pendingClickRunnable);
        pendingButton = 0;
    }

    /** Second tap of a double tap: deferred first click, then this one. */
    private boolean secondTapClick(final String gesture) {
        int wait = flushPendingClick();
        if (wait == 0) {
            return doTapAction(gesture);
        }
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                doTapAction(gesture);
            }
        }, wait);
        return true;
    }

    public void setPreset(GesturePreset preset) {
        cancel();
        this.preset = preset;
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

    // ---- actions ----

    private static byte buttonOf(String action) {
        switch (action) {
            case GesturePreset.LEFT: return MouseButtonPacket.BUTTON_LEFT;
            case GesturePreset.RIGHT: return MouseButtonPacket.BUTTON_RIGHT;
            case GesturePreset.MIDDLE: return MouseButtonPacket.BUTTON_MIDDLE;
            case GesturePreset.BACK: return MouseButtonPacket.BUTTON_X1;
            case GesturePreset.FORWARD: return MouseButtonPacket.BUTTON_X2;
            default: return 0;
        }
    }

    /** Performs a tap-type action. Returns true if something was done. */
    private boolean doTapAction(String gesture) {
        String action = preset.get(gesture);
        if (GesturePreset.KEYBOARD.equals(action)) {
            host.toggleKeyboard();
            return true;
        }
        final byte button = buttonOf(action);
        if (button == 0) {
            return false;
        }
        conn.sendMouseButtonDown(button);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                conn.sendMouseButtonUp(button);
                host.onMouseActionDone();
            }
        }, CLICK_UP_DELAY_MS);
        return true;
    }

    private boolean hasAction(String gesture) {
        return !GesturePreset.NONE.equals(preset.get(gesture));
    }

    /** Starts a drag-type gesture. With action "none", the mover just moves the cursor. */
    private void startDrag(Finger mover, String gesture) {
        if (GesturePreset.TAP_HOLD_DRAG1.equals(gesture) || GesturePreset.REST1_TAP_HOLD_DRAG.equals(gesture)) {
            dropPendingClick();
        }
        else {
            flushPendingClick();
        }
        mode = MODE_DRAG;
        driver = mover;
        gestureActed = true;
        dragButton = buttonOf(preset.get(gesture));
        dragHasButton = dragButton != 0;
        if (dragHasButton) {
            conn.sendMouseButtonDown(dragButton);
        }
    }

    private void endDrag() {
        if (dragHasButton) {
            conn.sendMouseButtonUp(dragButton);
            host.onMouseActionDone();
        }
        dragHasButton = false;
        mode = MODE_NONE;
        driver = null;
    }

    /** Speed-dependent gain: 1 when moving slowly, up to 1 + 3 x acceleration when moving fast. */
    private float accelerationGain() {
        if (acceleration <= 0) {
            return 1.0f;
        }
        float t = Math.max(0f, Math.min((smoothedSpeed - 0.1f) / 1.2f, 1.5f));
        return 1.0f + 2.0f * acceleration * t;
    }

    private void moveCursor(float dx, float dy) {
        float gain = sensitivity * accelerationGain();
        if (viewport != null && zoomCompensation > 0) {
            // Zoomed in: move further; image shrunk by the keyboard: move less
            gain *= (float) Math.pow(viewport.getDisplayScale(), zoomCompensation);
        }
        dx *= gain;
        dy *= gain;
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

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                handler.removeCallbacks(longPressRunnable);
                fingers.clear();
                Finger f = addFinger(event, event.getActionIndex(), now);
                maxFingers = 1;
                gestureActed = false;
                allTaps = true;
                driver = f;
                if (hasAction(GesturePreset.TAP_HOLD_DRAG1) &&
                        now - lastTapUpTime < doubleTapWindow() &&
                        dist(f.x, f.y, lastTapX, lastTapY) < DOUBLE_TAP_DIST_DP * density) {
                    mode = MODE_DOUBLE_TAP;
                    // Second tap started: the deferred click waits for its outcome
                    handler.removeCallbacks(pendingClickRunnable);
                }
                else {
                    // Anything else than the second tap: the deferred click goes first
                    flushPendingClick();
                    mode = MODE_CURSOR;
                    if (hasAction(GesturePreset.LONG_PRESS) || hasAction(GesturePreset.LONG_PRESS_DRAG)) {
                        handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
                    }
                }
                break;
            }

            case MotionEvent.ACTION_POINTER_DOWN: {
                handler.removeCallbacks(longPressRunnable);
                Finger f = addFinger(event, event.getActionIndex(), now);
                maxFingers = Math.max(maxFingers, fingers.size());
                if (mode == MODE_DRAG) {
                    // Extra fingers during a drag are ignored
                    break;
                }
                boolean restDoubleTap = fingers.size() == 2 && hasAction(GesturePreset.REST1_TAP_HOLD_DRAG) &&
                        now - lastRestTapUpTime < doubleTapWindow() &&
                        dist(f.x, f.y, lastRestTapX, lastRestTapY) < DOUBLE_TAP_DIST_DP * density;
                if (!restDoubleTap) {
                    flushPendingClick();
                }
                rebasePhase();
                // Resting finger + double tap with the other finger
                if (restDoubleTap) {
                    mode = MODE_REST_DOUBLE_TAP;
                    handler.removeCallbacks(pendingClickRunnable);
                    driver = f;
                }
                else {
                    mode = MODE_NONE;
                }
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

    private void updateSpeed(float dx, float dy, long now) {
        long dt = now - lastMoveTime;
        lastMoveTime = now;
        if (dt <= 0 || dt > 100) {
            smoothedSpeed = 0;
            return;
        }
        float speed = (float) Math.hypot(dx, dy) / density / dt;
        smoothedSpeed = smoothedSpeed * 0.6f + speed * 0.4f;
    }

    private void onMove(MotionEvent event, long now) {
        float slop = SLOP_DP * density;
        float driverDx = 0, driverDy = 0;
        Finger lastMover = null;
        float lastMoverDx = 0, lastMoverDy = 0;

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
                lastMover = f;
                lastMoverDx = dx;
                lastMoverDy = dy;
            }
        }

        // Finger speed for the acceleration (driver if any, otherwise the last moving finger)
        if (driver != null) {
            updateSpeed(driverDx, driverDy, now);
        }
        else {
            updateSpeed(lastMoverDx, lastMoverDy, now);
        }

        switch (mode) {
            case MODE_CURSOR:
                if (driver != null && driver.everMoved) {
                    handler.removeCallbacks(longPressRunnable);
                    moveCursor(driverDx, driverDy);
                }
                break;

            case MODE_LONG_PRESSED:
                if (driver != null && driver.everMoved) {
                    // Long press then move: drag with the long-press-drag action
                    startDrag(driver, GesturePreset.LONG_PRESS_DRAG);
                    moveCursor(driverDx, driverDy);
                }
                break;

            case MODE_DOUBLE_TAP:
                if (driver != null && driver.everMoved) {
                    startDrag(driver, GesturePreset.TAP_HOLD_DRAG1);
                    moveCursor(driverDx, driverDy);
                }
                break;

            case MODE_REST_DOUBLE_TAP:
                if (driver != null && driver.everMoved) {
                    startDrag(driver, GesturePreset.REST1_TAP_HOLD_DRAG);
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
                if (GesturePreset.WHEEL.equals(preset.get(GesturePreset.PINCH))) {
                    wheelAcc += (span - lastSpan) / (PINCH_DP_PER_NOTCH * density) * 120;
                    int iw = (int) wheelAcc;
                    if (iw != 0) {
                        wheelAcc -= iw;
                        conn.sendMouseHighResScroll((short) iw);
                    }
                }
                else if (viewport != null && lastSpan > 0) {
                    viewport.pinch(span / lastSpan);
                }
                lastSpan = span;
                break;
            }

            case MODE_NONE:
                decideMultiFinger(now, lastMover, lastMoverDx, lastMoverDy);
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
            String pinch = preset.get(GesturePreset.PINCH);
            boolean pinchEnabled = GesturePreset.WHEEL.equals(pinch) ||
                    (GesturePreset.ZOOM_VIEW.equals(pinch) && viewport != null);

            if (pinchEnabled && Math.abs(span - startSpan) > decide) {
                mode = MODE_PINCH;
                gestureActed = true;
                lastSpan = span;
                startSpan = span;
                wheelAcc = 0;
                if (viewport != null) {
                    if (virtualCursor == null && geomView.getWidth() > 0 && geomView.getHeight() > 0) {
                        viewport.setFocus((cx - geomView.getX()) / geomView.getWidth(),
                                (cy - geomView.getY()) / geomView.getHeight());
                    }
                    viewport.beginPinch();
                }
            }
            else if (hasAction(GesturePreset.TWO_MOVE) && dist(startCx, startCy, cx, cy) > decide) {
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
                    startDrag(m, resting == 1 ? GesturePreset.REST1_DRAG : GesturePreset.REST2_DRAG);
                }
            }
            else if (m == mover) {
                // An older finger keeps moving the cursor while a new finger may be tapping
                moveCursor(dx, dy);
            }
        }
    }

    private void onFingerUp(int pointerId, long now) {
        handler.removeCallbacks(longPressRunnable);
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
                endDrag();
                break;

            case MODE_LONG_PRESSED:
                // Long press released without moving
                if (!f.everMoved && doTapAction(GesturePreset.LONG_PRESS)) {
                    gestureActed = true;
                }
                mode = MODE_NONE;
                break;

            case MODE_DOUBLE_TAP:
                if (!isTap) {
                    // Held without moving: only the first tap was a click
                    flushPendingClick();
                }
                else if (secondTapClick(GesturePreset.TAP1)) {
                    // Second tap: double click
                    gestureActed = true;
                }
                lastTapUpTime = 0;
                mode = MODE_NONE;
                break;

            case MODE_CURSOR:
                if (isTap && maxFingers == 1 && tapClick(GesturePreset.TAP1, GesturePreset.TAP_HOLD_DRAG1)) {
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

            case MODE_REST_DOUBLE_TAP:
                if (f == driver) {
                    if (!isTap) {
                        flushPendingClick();
                    }
                    else if (secondTapClick(GesturePreset.REST1_TAP)) {
                        gestureActed = true;
                    }
                    lastRestTapUpTime = 0;
                }
                mode = MODE_NONE;
                break;

            case MODE_NONE:
                if (isTap && !fingers.isEmpty()) {
                    long newestOther = 0;
                    for (Finger o : fingers) {
                        newestOther = Math.max(newestOther, o.downTime);
                    }
                    if (f.downTime > newestOther + SIMULTANEOUS_MS) {
                        // Tap while other fingers rest
                        boolean single = fingers.size() == 1;
                        String gesture = single ? GesturePreset.REST1_TAP : GesturePreset.REST2_TAP;
                        if (single ? tapClick(gesture, GesturePreset.REST1_TAP_HOLD_DRAG) : doTapAction(gesture)) {
                            gestureActed = true;
                        }
                        if (fingers.size() == 1) {
                            lastRestTapUpTime = now;
                            lastRestTapX = f.downX;
                            lastRestTapY = f.downY;
                        }
                    }
                    // Otherwise the fingers tapped together: handled when all are up
                }
                break;
        }

        if (fingers.isEmpty()) {
            if (!gestureActed && allTaps && maxFingers >= 2) {
                if (maxFingers == 2) {
                    doTapAction(GesturePreset.TAP2);
                }
                else if (maxFingers == 3) {
                    doTapAction(GesturePreset.TAP3);
                }
            }
            mode = MODE_NONE;
            driver = null;
        }
        else if (mode != MODE_DRAG) {
            rebasePhase();
            if (fingers.size() == 1) {
                // The remaining finger moves the cursor (it may become a resting finger again)
                mode = MODE_CURSOR;
                driver = fingers.get(0);
            }
            else {
                mode = MODE_NONE;
            }
        }
    }

    public void cancel() {
        handler.removeCallbacks(longPressRunnable);
        flushPendingClick();
        if (mode == MODE_DRAG) {
            endDrag();
        }
        fingers.clear();
        mode = MODE_NONE;
        driver = null;
        lastTapUpTime = 0;
        lastRestTapUpTime = 0;
    }
}
