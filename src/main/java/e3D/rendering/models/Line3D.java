package e3D.rendering.models;

import java.awt.Color;
import java.util.List;

import e3D.math.Vector3;

/**
 * An ordered strip of local points. Consecutive points form segments, while
 * vertex dots mark the original samples. Dimensions use viewport pixels unless
 * a world width is supplied.
 */
public class Line3D extends Model {

    //==============================
    // Static Classes/Enums/Records
    //==============================

    public enum Style {
        SOLID,
        DOTTED,
        DASHED,
        DASH_DOT,
        CUSTOM

        ;

    }

    public enum Cap {
        ROUND,
        BUTT,
        SQUARE

        ;

    }

    public enum Join {
        ROUND,
        BEVEL,
        MITER

        ;

    }

    //========
    // Fields
    //========

    public Cap cap = Cap.ROUND;
    public Join join = Join.ROUND;
    public double miterLimit = 4;
    public Color outlineColor = Color.BLACK;
    public double outlineWidth;
    public Color endColor;
    /** Positive values replace lineWidth with a diameter in world units. */
    public double worldWidth;
    /** Uses the same units as the start width. Negative values keep the width constant. */
    public double endWidth = -1;
    public boolean startArrow;
    public boolean endArrow;
    public double arrowLength = 16;
    public double arrowWidth = 12;
    private double[] pattern = { 10, 5 };

    public Style style = Style.SOLID;
    /** Distance between the centers of a dash's round caps in viewport pixels. */
    public int dashLength = 10;
    /** Clear space between adjacent marks in viewport pixels. */
    public int gapLength = 5;
    /** Positive values advance into the repeating pattern at the first point. */
    public double patternOffset;
    public int lineWidth = 1;
    public boolean antiAlias;
    public boolean drawDots;
    public int dotSize = 5;
    public boolean drawLine = true;

    //==============
    // Constructors
    //==============

    public Line3D() { this(Color.WHITE); }

    public Line3D(Color color) { this.color = color; }

    public Line3D(Vector3... points) { this(Color.WHITE, points); }

    public Line3D(Color color, Vector3... points) {
        this(color);
        addPoints(points);
    }

    //===========
    // Overrides
    //===========

    @Override
    public Line3D copy() {
        Line3D out = new Line3D(color);

        for (Vector3 p : points)
            out.addPoint(p);

        copySettingsTo(out);
        out.cap = cap;
        out.join = join;
        out.miterLimit = miterLimit;
        out.outlineColor = outlineColor;
        out.outlineWidth = outlineWidth;
        out.endColor = endColor;
        out.worldWidth = worldWidth;
        out.endWidth = endWidth;
        out.startArrow = startArrow;
        out.endArrow = endArrow;
        out.arrowLength = arrowLength;
        out.arrowWidth = arrowWidth;
        out.pattern = pattern.clone();
        out.style = style;
        out.dashLength = dashLength;
        out.gapLength = gapLength;
        out.patternOffset = patternOffset;
        out.lineWidth = lineWidth;
        out.antiAlias = antiAlias;
        out.drawDots = drawDots;
        out.dotSize = dotSize;
        out.drawLine = drawLine;

        return out;
    }

    //=========
    // Methods
    //=========

    public void addPoint(Vector3 p) { points.add(new Vector3(p)); }

    public void addPoint(float x, float y, float z) { addPoint(new Vector3(x, y, z)); }

    public void addPoints(Vector3... values) {
        for (Vector3 p : values)
            addPoint(p);
    }

    //=========
    // Getters
    //=========

    public double[] getPattern() { return pattern.clone(); }

    //=========
    // Setters
    //=========

    public void setPattern(double... lengths) {
        if (lengths == null || lengths.length == 0 || lengths.length % 2 != 0) {
            throw new IllegalArgumentException("Expected alternating mark and gap lengths");
        }

        for (int i = 0; i < lengths.length; i++) {
            double value = lengths[i];
            boolean invalidGap = i % 2 == 1 && value <= 0;
            if (!Double.isFinite(value) || value < 0 || invalidGap) {
                throw new IllegalArgumentException("Use finite nonnegative marks and positive gaps");
            }
        }

        pattern = lengths.clone();
        style = Style.CUSTOM;
    }

    //================
    // Static Methods
    //================

    public static List<Vector3> clipLineAgainstPlane(Vector3 point, Vector3 normal, Vector3 a, Vector3 b) {
        float da = normal.dot(a.sub(point)), db = normal.dot(b.sub(point));
        if (da < 0 && db < 0) return List.of();
        if (da >= 0 && db >= 0) return List.of(new Vector3(a), new Vector3(b));

        Vector3 hit = a.add(b.sub(a).mul(da / (da - db)));

        return (da >= 0) ? List.of(new Vector3(a), hit) : List.of(hit, new Vector3(b));
    }

}

