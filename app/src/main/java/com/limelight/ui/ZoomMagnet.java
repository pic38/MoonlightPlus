package com.limelight.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * MoonlightPlus: magnetic zoom levels of the pinch gesture.
 *
 * The zoom sticks to a level when it gets close to it or crosses it. The fingers must then move
 * further by the same amount to leave it, and the zoom resumes from the level without a jump.
 * Scales are in screen pixels per stream pixel. No Android dependency, so it can be unit-tested.
 */
public class ZoomMagnet {
    private static final double BAND = Math.log(1.06);
    private static final double SAME = Math.log(1.001);

    private final double[] levels; // sorted logarithms
    private final double[] bands;
    private final double min, max;
    private double value;
    private int stuck = -1;    // level holding the zoom
    private double pulled;     // finger travel since the zoom is held
    private int disarmed = -1; // level just left, ignored until out of its band (unless crossed)

    public ZoomMagnet(double scale, double minScale, double maxScale, double[] levelScales) {
        value = Math.log(scale);
        min = Math.log(minScale);
        max = Math.log(maxScale);

        double[] sorted = levelScales.clone();
        java.util.Arrays.sort(sorted);
        List<Double> kept = new ArrayList<>();
        for (double s : sorted) {
            double l = Math.log(s);
            if (l < min - 1e-6 || l > max + 1e-6) {
                continue;
            }
            if (!kept.isEmpty() && l - kept.get(kept.size() - 1) < Math.log(1.01)) {
                // Nearly the same level twice: keep the whole number, which is pixel-perfect
                if (Math.abs(s - Math.rint(s)) < 1e-9) {
                    kept.set(kept.size() - 1, l);
                }
                continue;
            }
            kept.add(l);
        }
        int n = kept.size();
        levels = new double[n];
        bands = new double[n];
        for (int i = 0; i < n; i++) {
            levels[i] = kept.get(i);
        }
        for (int i = 0; i < n; i++) {
            // Close levels must not steal the zoom from each other
            double b = BAND;
            if (i > 0) {
                b = Math.min(b, 0.4 * (levels[i] - levels[i - 1]));
            }
            if (i < n - 1) {
                b = Math.min(b, 0.4 * (levels[i + 1] - levels[i]));
            }
            bands[i] = b;
            if (Math.abs(value - levels[i]) < SAME) {
                stuck = i;
            }
        }
    }

    public boolean isStuck() {
        return stuck >= 0;
    }

    public double getScale() {
        return Math.exp(value);
    }

    /** @param ratio finger span relative to the previous event; returns true when a level was just caught. */
    public boolean pinch(double ratio) {
        double d = Math.log(ratio);

        if (stuck >= 0) {
            pulled += d;
            double excess = Math.abs(pulled) - bands[stuck];
            if (excess <= 0) {
                return false;
            }
            d = Math.copySign(excess, pulled);
            disarmed = stuck;
            stuck = -1;
            value = levels[disarmed];
        }

        double next = Math.max(min, Math.min(value + d, max));
        int start = value == next ? -1 : (next > value ? 0 : levels.length - 1);
        int step = next > value ? 1 : -1;
        // First level met in the direction of the movement
        for (int i = start; start >= 0 && i >= 0 && i < levels.length; i += step) {
            double ahead = (levels[i] - value) * step;   // > 0: the level is ahead
            double after = (levels[i] - next) * step;    // <= 0: reached or crossed
            boolean near = i == disarmed ? after <= 0 : after <= bands[i];
            if (ahead > 1e-9 && near) {
                value = levels[i];
                stuck = i;
                pulled = 0;
                disarmed = -1;
                return true;
            }
        }

        value = next;
        if (disarmed >= 0 && Math.abs(value - levels[disarmed]) > bands[disarmed]) {
            disarmed = -1;
        }
        return false;
    }
}
