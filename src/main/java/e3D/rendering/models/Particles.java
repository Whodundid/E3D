package e3D.rendering.models;

import java.awt.Color;
import java.util.Objects;

import e3D.math.Vector3;

/** One camera-facing marker per local sample. Sizes are full diameters in viewport pixels. */
public sealed class Particles extends Model permits Billboard, WorldLabel {

    //==============================
    // Static Classes/Enums/Records
    //==============================

    public enum Shape {
        ELLIPSE,
        RECTANGLE,
        DIAMOND,
        GAUSSIAN

        ;

    }

    //========
    // Fields
    //========

    public final Shape shape;
    public final int width;
    public final int height;

    //==============
    // Constructors
    //==============

    public Particles(Shape shape, int width, int height, Color color, Vector3... samples) {
        // zero-sized markers have no footprint
        if (width < 1 || height < 1)
            throw new IllegalArgumentException("Positive particle dimensions required");

        this.shape = Objects.requireNonNull(shape);
        this.width = width;
        this.height = height;
        this.color = Objects.requireNonNull(color);

        for (Vector3 sample : samples)
            points.add(new Vector3(sample));
    }

    //===========
    // Overrides
    //===========

    @Override
    public Particles copy() {
        Vector3[] samples = points.toArray(Vector3[]::new);
        Particles copy = new Particles(shape, width, height, color, samples);
        copySettingsTo(copy);

        return copy;
    }

    //=========
    // Methods
    //=========

    /**
     * Returns an opacity multiplier within the marker rectangle. Coordinates run
     * from -1 to +1 independently on each axis, so a unit circle becomes an ellipse
     * when the pixel dimensions differ. The Gaussian uses three standard deviations
     * per radius, giving {@code exp(-(3r)^2 / 2)} before truncation at the rim.
     */
    public double coverage(double x, double y) {
        double radiusSquared = x * x + y * y;

        return switch (shape) {
            case RECTANGLE -> 1;
            case DIAMOND -> (Math.abs(x) + Math.abs(y) <= 1) ? 1 : 0;
            case ELLIPSE -> (radiusSquared <= 1) ? 1 : 0;
            case GAUSSIAN -> (radiusSquared <= 1) ? Math.exp(-4.5 * radiusSquared) : 0;
        };
    }

    //================
    // Static Methods
    //================

    public static Particles dot(Shape shape, int size, Color color) {
        return new Particles(shape, size, size, color, new Vector3());
    }

}
