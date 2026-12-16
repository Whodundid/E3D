package e3D.swing;

/**
 * Estimates a linear size multiplier from camera frame costs. Feed one sample
 * per completed interactive frame and apply the result to both dimensions
 * after the normal resolution cap. A multiplier of 0.5 draws a quarter of
 * the pixels. This controller assumes pixel work dominates render time.
 */
public final class AdaptiveResolution {

    //========
    // Fields
    //========

    private double scale = 1;
    private double totalMillis;
    private int samples;

    //=========
    // Methods
    //=========

    /** Discards measurements from a previous gesture or frame budget. */
    public void reset() {
        scale = 1;
        samples = 0;
        totalMillis = 0;
    }

    /** Averages four frames before changing size to limit buffer reallocations. */
    public void sample(double millis, int targetFps) {
        if (!Double.isFinite(millis) || millis < 0 || targetFps < 1) {
            throw new IllegalArgumentException("Expected finite nonnegative time and positive FPS");
        }

        totalMillis += millis;
        if (++samples < 4) return;

        double average = totalMillis / samples;
        totalMillis = 0;
        samples = 0;

        // reserve time for presentation and avoid oscillation close to the target
        double budget = 1000.0 / targetFps;
        if (average > budget) scale = Math.max(.5, scale - .125);
        else if (average < budget * .65) scale = Math.min(1, scale + .125);
    }

    //=========
    // Getters
    //=========

    public double getScale() { return scale; }

}
