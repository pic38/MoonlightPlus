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
    private static final float FOLLOW_MARGIN = 0.15f;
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
    private int containerW, containerH; // full container size
    private int imeHeight;              // height hidden by the soft keyboard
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

    public Mode getMode() {
        return mode;
    }

    public void setZoom(float zoom) {
        this.zoom = Math.max(1.0f, Math.min(zoom, 6.0f));
        relayout();
    }

    public float getZoom() {
        return zoom;
    }

    /** Displayed stream width in screen pixels (used to make cursor movement 1:1 with the finger). */
    public int getDisplayedWidth() {
        return viewW;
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

        if (w != containerW || h != containerH || ime != imeHeight) {
            containerW = w;
            containerH = h;
            imeHeight = ime;
            relayout();
        }
    }

    private void relayout() {
        int availW = containerW;
        int availH = containerH - imeHeight;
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
        int availH = containerH - imeHeight;
        if (viewW == 0 || availW <= 0 || availH <= 0) {
            return;
        }

        transX = followAxis(transX, nx * viewW, availW);
        transY = followAxis(transY, ny * viewH, availH);
        applyTranslation(availW, availH);
    }

    private static float followAxis(float t, float posInView, int availSize) {
        float margin = availSize * FOLLOW_MARGIN;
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
