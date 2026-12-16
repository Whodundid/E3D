package e3D.rendering.models;

import java.awt.Color;
import java.util.List;

import e3D.math.Vector3;

/**
 * An ordered strip of local points. Consecutive points form segments, while
 * vertex dots mark the original samples. Line width and dot size use viewport
 * pixels, so zoom changes projected spacing without scaling the stroke.
 */
public class Line3D extends Model {

    //========
    // Fields
    //========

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

