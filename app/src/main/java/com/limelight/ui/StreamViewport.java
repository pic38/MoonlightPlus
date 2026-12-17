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
 * The available height excludes the soft keyboard, so the image shrinks when it opens.
 * A zoom factor is kept for the upcoming pinch-to-zoom feature.
 *
 * Panning is done with translationX/Y on a StreamView sized to the scaled stream. Touches are
 * received by the background view (stable coordinates), so panning never feeds back into
 * the touch deltas.
 */
public class StreamViewport {
    public enum Mode { FIT, FILL_HEIGHT }

    // Fraction of the visible area kept as a margin before the view starts to follow the cursor
    // (0.15 = central zone of 70%; 0.5 = the cursor always stays at the center)
    private float followMargin = 0.15f;
    // Ignore "keyboard" heights smaller than this fraction of the screen (nav bar, gesture bar)
    private static final float MIN_IME_FRACTION = 0.15f;

    private final View container;
    private final View streamView; // the view sized/translated to the displayed stream
    private GeometryListener geometryListener;

    /** MoonlightPlus: notified of the displayed stream rectangle (container coordinates). */
    public interface GeometryListener {
        void onGeometryChanged(float x, float y, float width, float height);
    }
    private final double streamAspect; // width / height
    private final Mode mode;

    private float zoom = 1.0f;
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

    public static final float MAX_ZOOM = 6.0f;

    /** Zoom relative to the mode's base size. Below 1 zooms out, down to the whole PC screen. */
    public void setZoom(float zoom) {
        this.zoom = zoom;
        relayout();
    }

    public float getZoom() {
        return zoom;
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
            containerW = w;
            containerH = h;
            imeHeight = ime;
            bottomBarHeight = barH;
            if (bottomBar != null) {
                bottomBar.setTranslationY(-imeHeight);
            }
            relayout();
        }
    }

    private void relayout() {
        int availW = containerW;
        int availH = containerH - imeHeight - bottomBarHeight;
        if (availW <= 0 || availH <= 0) {
            return;
        }

        // Base size for zoom = 1
        double baseW, baseH;
        if (mode == Mode.FILL_HEIGHT) {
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
        if (mode == Mode.FILL_HEIGHT || availW > normalH * streamAspect) {
            normalBaseW = normalH * streamAspect;
        }
        else {
            normalBaseW = availW;
        }

        // Zoom out down to the whole PC screen, zoom in up to MAX_ZOOM
        float minZoom = (float) Math.min(1.0, Math.min(availW / baseW, availH / baseH));
        if (Math.abs(zoom - 1.0f) < 0.05f) {
            zoom = 1.0f; // snap to the default size
        }
        if (zoom < minZoom * 1.04f) {
            zoom = minZoom; // snap to "whole screen"
        }
        zoom = Math.min(zoom, MAX_ZOOM);

        int newW = (int) Math.round(baseW * zoom);
        int newH = (int) Math.round(baseH * zoom);

        if (newW != viewW || newH != viewH) {
            viewW = newW;
            viewH = newH;

            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) streamView.getLayoutParams();
            lp.width = viewW;
            lp.height = viewH;
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            streamView.setLayoutParams(lp);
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
        transX = clampAxis(transX, viewW, availW);
        transY = clampAxis(transY, viewH, availH);
        streamView.setTranslationX(transX);
        streamView.setTranslationY(transY);
        if (geometryListener != null) {
            geometryListener.onGeometryChanged(transX, transY, viewW, viewH);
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
