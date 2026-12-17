package com.limelight.ui;

import android.graphics.Rect;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

/**
 * MoonlightPlus: places the StreamView inside its container.
 *
 * - FIT: whole PC screen visible, letterboxed (upstream Moonlight behaviour).
 * - FILL_HEIGHT: the PC screen takes the full available height; in portrait it is wider
 *   than the phone, and the view pans horizontally to follow the cursor.
 *
 * - CONSTANT: the size of a PC pixel never changes by itself (keyboard, rotation, key bar);
 *   only the user changes it. The view pans to keep the cursor visible.
 *
 * In the first two modes the available height excludes the soft keyboard, so the image shrinks
 * when it opens. Positions are whole pixels, so that integer scales are pixel-perfect.
 *
 * Panning is done with translationX/Y on a StreamView sized to the scaled stream. Touches are
 * received by the background view (stable coordinates), so panning never feeds back into
 * the touch deltas.
 */
public class StreamViewport {
    public enum Mode { FIT, FILL_HEIGHT, CONSTANT }

    // Fraction of the visible area kept as a margin before the view starts to follow the cursor
    // (0.15 = central zone of 70%; 0.5 = the cursor always stays at the center)
    private float followMargin = 0.15f;
    // Ignore "keyboard" heights smaller than this fraction of the screen (nav bar, gesture bar)
    private static final float MIN_IME_FRACTION = 0.15f;

    private final View container;
    private final View streamView; // the view sized/translated to the displayed stream
    private GeometryListener geometryListener;
    private final java.util.List<GeometryListener> extraListeners = new java.util.ArrayList<>();

    /** MoonlightPlus: notified of the displayed stream rectangle (container coordinates). */
    public interface GeometryListener {
        void onGeometryChanged(float x, float y, float width, float height);
    }
    private final double streamAspect; // width / height
    private final int streamW, streamH;
    private Mode mode;

    private double zoom = 1.0;          // relative to the base size (FIT, FILL_HEIGHT)
    private double pixelScale = DEFAULT_SCALE; // screen pixels per stream pixel (CONSTANT)
    private double baseScale;           // scale of zoom 1 (FIT, FILL_HEIGHT)
    private ZoomMagnet magnet;
    private ZoomListener zoomListener;
    // CONSTANT: view position before the keyboard opened, if nothing moved since
    private boolean restorable;
    private float restoreX, restoreY;
    private boolean placed;
    private double normalBaseW;         // displayed width at zoom 1 without the soft keyboard
    private int containerW, containerH; // full container size
    private int imeHeight;              // height hidden by the soft keyboard
    private View bottomBar;             // MoonlightPlus key bar, kept above the keyboard
    private int bottomBarHeight;
    private int viewW, viewH;           // current displayed stream size
    private float transX, transY;
    private float cursorNX = 0.5f, cursorNY = 0.5f; // last known cursor position, normalized

    public StreamViewport(View streamView, int streamWidth, int streamHeight, Mode mode) {
        this.streamView = streamView;
        this.container = (View) streamView.getParent();
        this.streamAspect = (double) streamWidth / streamHeight;
        this.streamW = streamWidth;
        this.streamH = streamHeight;
        this.mode = mode;

        container.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                onContainerMaybeChanged();
            }
        });

        container.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                onContainerMaybeChanged();
                return v.onApplyWindowInsets(insets);
            }
        });

        // Fallback for keyboards/ROMs that don't report IME insets: watch the visible frame
        container.getViewTreeObserver().addOnGlobalLayoutListener(this::onContainerMaybeChanged);
    }

    public void setGeometryListener(GeometryListener listener) {
        this.geometryListener = listener;
        if (listener != null && viewW > 0) {
            listener.onGeometryChanged(transX, transY, viewW, viewH);
        }
    }

    /** Additional geometry observer (e.g. the local cursor overlay). */
    public void addGeometryListener(GeometryListener listener) {
        extraListeners.add(listener);
        if (viewW > 0) {
            listener.onGeometryChanged(transX, transY, viewW, viewH);
        }
    }

    /** Point to keep centered when zooming if no cursor position is known (normalized). */
    public void setFocus(float nx, float ny) {
        cursorNX = nx;
        cursorNY = ny;
    }

    /** A bar shown at the bottom of the container: the stream is kept above it, and it is kept above the keyboard. */
    public void setBottomBar(View bar) {
        this.bottomBar = bar;
        onContainerMaybeChanged();
    }

    /** Size of the central zone in which the cursor moves without panning (0 = always centered). */
    public void setCentralZone(float fraction) {
        fraction = Math.max(0f, Math.min(fraction, 0.95f));
        followMargin = (1.0f - fraction) / 2.0f;
    }

    public Mode getMode() {
        return mode;
    }

    public static final float MAX_ZOOM = 6.0f;   // relative to the base size
    public static final float MAX_SCALE = 8.0f;  // CONSTANT mode, screen pixels per stream pixel
    public static final float DEFAULT_SCALE = 2.0f;

    private void setScale(double scale) {
        if (mode == Mode.CONSTANT) {
            pixelScale = scale;
        }
        else {
            zoom = scale / baseScale;
        }
        restorable = false;
        relayout(true);
    }

    /** Scale of the CONSTANT mode, before the first layout. */
    public void setInitialScale(float scale) {
        pixelScale = scale;
    }

    /** Displayed size of a stream pixel, in screen pixels. */
    public double getScale() {
        return mode == Mode.CONSTANT ? pixelScale : zoom * baseScale;
    }

    /** Switch between FILL_HEIGHT and CONSTANT. CONSTANT keeps the displayed size. */
    public void setMode(Mode newMode) {
        if (newMode == mode) {
            return;
        }
        if (newMode == Mode.CONSTANT && viewW > 0) {
            pixelScale = getScale();
        }
        mode = newMode;
        zoom = 1.0;
        restorable = false;
        relayout(true);
        notifyZoom(true, false);
    }

    private int availW() {
        return containerW;
    }

    private int availH() {
        return containerH - imeHeight - bottomBarHeight;
    }

    /** Scale showing the whole PC screen in the currently visible area. */
    private double wholeScale() {
        return Math.min((double) availW() / streamW, (double) availH() / streamH);
    }

    private double fillScale() {
        return (double) availH() / streamH;
    }

    public void beginPinch() {
        if (availW() <= 0 || availH() <= 0 || viewW == 0) {
            magnet = null;
            return;
        }
        double scale = getScale();
        // Never forces a size by itself: the current one is always within the limits
        double min = Math.min(scale, Math.min(1.0, wholeScale()));
        double max = Math.max(scale, mode == Mode.CONSTANT ? MAX_SCALE : MAX_ZOOM * baseScale);
        int integers = (int) max;
        double[] levels = new double[integers + 2];
        for (int i = 0; i < integers; i++) {
            levels[i] = i + 1;
        }
        levels[integers] = wholeScale();
        levels[integers + 1] = fillScale();
        magnet = new ZoomMagnet(scale, min, max, levels);
    }

    /** @param ratio finger span relative to the previous call */
    public void pinch(float ratio) {
        if (magnet == null || !(ratio > 0) || Float.isInfinite(ratio)) {
            return;
        }
        boolean caught = magnet.pinch(ratio);
        setScale(magnet.getScale());
        notifyZoom(true, caught);
    }

    public void showWholeScreen() {
        if (availW() > 0 && availH() > 0) {
            setScale(wholeScale());
            notifyZoom(true, false);
        }
    }

    /** Whole screen -> full height -> x1 -> x2 -> whole screen. From any other zoom: x2. */
    public void cycleZoom() {
        if (availW() <= 0 || availH() <= 0) {
            return;
        }
        double[] cycle = { wholeScale(), fillScale(), 1, 2 };
        double current = getScale();
        int at = -1;
        for (int i = 0; i < cycle.length; i++) {
            if (same(current, cycle[i])) {
                at = i;
            }
        }
        double target = 2;
        // Skip the levels that are identical on this screen
        for (int k = 1; at >= 0 && k <= cycle.length; k++) {
            double candidate = cycle[(at + k) % cycle.length];
            if (!same(candidate, current)) {
                target = candidate;
                break;
            }
        }
        setScale(target);
        notifyZoom(true, false);
    }

    private static boolean same(double a, double b) {
        return Math.abs(a / b - 1) < 0.001;
    }

    public interface ZoomListener {
        /**
         * @param byUser false when the layout changed (keyboard, rotation...)
         * @param caught a magnetic level was just reached
         */
        void onZoomChanged(double scale, boolean whole, boolean fill, boolean byUser, boolean caught);
    }

    public void setZoomListener(ZoomListener listener) {
        zoomListener = listener;
        notifyZoom(false, false);
    }

    private void notifyZoom(boolean byUser, boolean caught) {
        if (zoomListener != null && viewW > 0 && availH() > 0) {
            double scale = getScale();
            zoomListener.onZoomChanged(scale, same(scale, wholeScale()), same(scale, fillScale()), byUser, caught);
        }
    }

    /** Displayed stream width in screen pixels (used to make cursor movement 1:1 with the finger). */
    public int getDisplayedWidth() {
        return viewW;
    }

    /**
     * Displayed size relative to the normal size (zoom 1, keyboard closed):
     * > 1 when zoomed in, < 1 when zoomed out or when the keyboard shrinks the image.
     */
    public float getDisplayScale() {
        if (mode == Mode.CONSTANT) {
            // Fixed reference: same zoom = same cursor speed, whatever the orientation
            return (float) (pixelScale / DEFAULT_SCALE);
        }
        if (normalBaseW <= 0 || viewW <= 0) {
            return 1.0f;
        }
        return (float) (viewW / normalBaseW);
    }

    public int getDisplayedHeight() {
        return viewH;
    }

    private int computeImeHeight() {
        int ime = 0;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsets insets = container.getRootWindowInsets();
            if (insets != null) {
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                // The IME inset is measured from the window bottom; the container may end above it
                // (navigation bar visible when full screen is off)
                int[] l = new int[2];
                container.getLocationInWindow(l);
                int gap = container.getRootView().getHeight() - (l[1] + container.getHeight());
                ime = Math.max(0, ime - Math.max(0, gap));
            }
        }

        // Fallback: the part of the window not visible to the user (covered by the IME)
        Rect visible = new Rect();
        container.getWindowVisibleDisplayFrame(visible);
        int[] loc = new int[2];
        container.getLocationOnScreen(loc);
        int containerBottom = loc[1] + container.getHeight();
        int hidden = containerBottom - visible.bottom;
        if (hidden > ime) {
            ime = hidden;
        }

        // Navigation/gesture bars are not a keyboard
        if (ime < container.getHeight() * MIN_IME_FRACTION) {
            ime = 0;
        }

        return ime;
    }

    private void onContainerMaybeChanged() {
        int w = container.getWidth();
        int h = container.getHeight();
        int ime = computeImeHeight();
        int barH = (bottomBar != null && bottomBar.getVisibility() == View.VISIBLE) ? bottomBar.getHeight() : 0;

        if (w != containerW || h != containerH || ime != imeHeight || barH != bottomBarHeight) {
            boolean resized = w != containerW || h != containerH;
            boolean opening = imeHeight == 0 && ime > 0;
            boolean closing = imeHeight > 0 && ime == 0;
            containerW = w;
            containerH = h;
            imeHeight = ime;
            bottomBarHeight = barH;
            if (bottomBar != null) {
                bottomBar.setTranslationY(-imeHeight);
            }
            if (resized) {
                restorable = false;
            }
            else if (opening && placed) {
                restorable = true;
                restoreX = transX;
                restoreY = transY;
            }
            relayout(resized);
            if (closing) {
                if (restorable && mode == Mode.CONSTANT) {
                    transX = restoreX;
                    transY = restoreY;
                    applyTranslation(availW(), availH());
                }
                restorable = false;
            }
            notifyZoom(false, false);
        }
    }

    private void relayout() {
        relayout(true);
    }

    private void relayout(boolean recenter) {
        int availW = containerW;
        int availH = containerH - imeHeight - bottomBarHeight;
        if (availW <= 0 || availH <= 0) {
            return;
        }

        // Base size for zoom = 1
        double baseW, baseH;
        if (mode != Mode.FIT) {
            baseH = availH;
            baseW = baseH * streamAspect;
            // A very wide screen in landscape: fill the height and the width will be letterboxed
        }
        else {
            if (availW > availH * streamAspect) {
                baseH = availH;
                baseW = baseH * streamAspect;
            }
            else {
                baseW = availW;
                baseH = baseW / streamAspect;
            }
        }

        // Reference size: zoom 1, keyboard closed (for the zoom compensation of the cursor speed)
        int normalH = containerH - bottomBarHeight;
        if (mode != Mode.FIT || availW > normalH * streamAspect) {
            normalBaseW = normalH * streamAspect;
        }
        else {
            normalBaseW = availW;
        }

        baseScale = baseH / streamH;
        if (mode != Mode.CONSTANT) {
            // Zoom out down to the whole PC screen (or x1), zoom in up to MAX_ZOOM.
            double minZoom = Math.min(1.0, Math.min(wholeScale(), 1.0) / baseScale);
            zoom = Math.max(minZoom, Math.min(zoom, Math.max(MAX_ZOOM, 2 / baseScale)));
        }

        int newW = (int) Math.round(streamW * getScale());
        int newH = (int) Math.round(streamH * getScale());
        boolean first = !placed;
        placed = true;

        if (newW != viewW || newH != viewH) {
            viewW = newW;
            viewH = newH;

            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) streamView.getLayoutParams();
            lp.width = viewW;
            lp.height = viewH;
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            streamView.setLayoutParams(lp);
        }

        if (mode == Mode.CONSTANT && !recenter && !first) {
            // Same size: only move what is needed to keep the cursor visible
            transX = followAxis(transX, cursorNX * viewW, availW);
            transY = followAxis(transY, cursorNY * viewH, availH);
            applyTranslation(availW, availH);
            return;
        }

        // Re-center on the cursor after any size change
        transX = centerOn(cursorNX * viewW, viewW, availW);
        transY = centerOn(cursorNY * viewH, viewH, availH);
        applyTranslation(availW, availH);
    }

    private static float centerOn(float pos, int viewSize, int availSize) {
        return availSize / 2.0f - pos;
    }

    private void applyTranslation(int availW, int availH) {
        // Whole pixels only, for sharp integer scales
        transX = Math.round(clampAxis(transX, viewW, availW));
        transY = Math.round(clampAxis(transY, viewH, availH));
        streamView.setTranslationX(transX);
        streamView.setTranslationY(transY);
        if (geometryListener != null) {
            geometryListener.onGeometryChanged(transX, transY, viewW, viewH);
        }
        for (GeometryListener l : extraListeners) {
            l.onGeometryChanged(transX, transY, viewW, viewH);
        }
    }

    private static float clampAxis(float t, int viewSize, int availSize) {
        if (viewSize <= availSize) {
            // Smaller than the visible area: center it
            return (availSize - viewSize) / 2.0f;
        }
        // Larger: never show past the edges of the PC screen
        return Math.max(availSize - viewSize, Math.min(0, t));
    }

    /**
     * Called whenever the cursor moves (normalized 0..1 in stream coordinates).
     * The view only moves when the cursor gets close to the edges of the visible area.
     */
    public void followCursor(float nx, float ny) {
        if (nx != cursorNX || ny != cursorNY) {
            restorable = false;
        }
        cursorNX = nx;
        cursorNY = ny;

        int availW = containerW;
        int availH = containerH - imeHeight - bottomBarHeight;
        if (viewW == 0 || availW <= 0 || availH <= 0) {
            return;
        }

        transX = followAxis(transX, nx * viewW, availW);
        transY = followAxis(transY, ny * viewH, availH);
        applyTranslation(availW, availH);
    }

    private float followAxis(float t, float posInView, int availSize) {
        float margin = availSize * followMargin;
        float onScreen = t + posInView;
        if (onScreen < margin) {
            t += margin - onScreen;
        }
        else if (onScreen > availSize - margin) {
            t -= onScreen - (availSize - margin);
        }
        return t;
    }
}
