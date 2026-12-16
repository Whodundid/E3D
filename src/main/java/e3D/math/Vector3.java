package e3D.math;

import java.text.DecimalFormat;

/**
 * Three spatial coordinates plus a homogeneous coordinate for {@link Matrix4}.
 * The three-argument constructor sets w to 1. Vector addition and subtraction
 * also produce w = 1, so explicitly use w = 0 when transforming a direction
 * through a matrix that includes translation.
 */
public class Vector3 {

    //========
    // Fields
    //========

    public float x;
    public float y;
    public float z;
    public float w;

    //==============
    // Constructors
    //==============

    public Vector3() { this(0.0f, 0.0f, 0.0f, 1.0f); }
    public Vector3(Vector3 v) { this(v.x, v.y, v.z, v.w); }

    public Vector3(float x, float y, float z) { this(x, y, z, 1.0f); }
    public Vector3(float x, float y, float z, float w) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.w = w;
    }

    //===========
    // Overrides
    //===========

    @Override
    public String toString() {
        var df = new DecimalFormat("#.#####");
        return "<" + df.format(x) + ", " + df.format(y) + ", " + df.format(z) + ">";
    }

    //=========
    // Methods
    //=========

    public Vector3 addT(float x, float y, float z) {
        this.x += x;
        this.y += y;
        this.z += z;
        return this;
    }

    public Vector3 addT(Vector3 v) {
        x += v.x;
        y += v.y;
        z += v.z;
        return this;
    }

    public Vector3 subT(float x, float y, float z) {
        this.x -= x;
        this.y -= y;
        this.z -= z;
        return this;
    }

    public Vector3 subT(Vector3 v) {
        x -= v.x;
        y -= v.y;
        z -= v.z;
        return this;
    }

    public Vector3 add(float x, float y, float z) { return new Vector3(this.x + x, this.y + y, this.z + z); }
    public Vector3 add(Vector3 v) { return new Vector3(x + v.x, y + v.y, z + v.z); }

    public Vector3 sub(float x, float y, float z) { return new Vector3(this.x - x, this.y - y, this.z - z); }
    public Vector3 sub(Vector3 v) { return new Vector3(x - v.x, y - v.y, z - v.z); }

    public Vector3 mul(float s) { return new Vector3(x * s, y * s, z * s, w); }

    public Vector3 div(float s) {
        if (s == 0) throw new ArithmeticException("Division by zero");

        return new Vector3(x / s, y / s, z / s, w);
    }

    /**
     * Returns a unit-length XYZ direction while preserving w. Zero or nonfinite
     * length yields zero XYZ because there is no usable direction.
     */
    public Vector3 normalize() {
        double l = Math.sqrt((double) x * x + (double) y * y + (double) z * z);

        return (l > 0 && Double.isFinite(l))
            ? new Vector3((float) (x / l), (float) (y / l), (float) (z / l), w)
            : new Vector3(0, 0, 0, w)
        ;
    }

    /**
     * Returns a perpendicular vector following the right-hand rule. Crossing two
     * edges in opposite orders flips the result, which is why triangle winding matters.
     */
    public Vector3 cross(Vector3 v) {
        return new Vector3(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x);
    }

    /**
     * Measures alignment in XYZ. For unit vectors this equals the cosine of their
     * angle, from -1 for opposite directions through 0 for perpendicular to +1 for parallel.
     */
    public float dot(Vector3 v) { return x * v.x + y * v.y + z * v.z; }
    public float len() { return (float) Math.sqrt(dot(this)); }

    public void set(Vector3 v) {
        set(v.x, v.y, v.z);
        w = v.w;
    }

    public void set(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    //================
    // Static Methods
    //================

    /**
     * Solves for t in {@code start + t * (end - start)} by requiring the offset
     * from the plane point to be perpendicular to its normal. Values outside [0, 1]
     * locate intersections on the extended line beyond the segment.
     * @throws IllegalArgumentException if the projected change is too small to divide safely
     */
    public static float calculateIntersectionPoint(
        Vector3 plane,
        Vector3 normal,
        Vector3 lineStart,
        Vector3 lineEnd
    ){
        normal = normal.normalize();

        float d = -normal.dot(plane);
        float ad = lineStart.dot(normal);
        float bd = lineEnd.dot(normal);
        if (Math.abs(bd - ad) < 1e-12f) throw new IllegalArgumentException("Line parallel to plane");

        return (-d - ad) / (bd - ad);
    }

    public static Vector3 intersectPlane(Vector3 plane, Vector3 normal, Vector3 lineStart, Vector3 lineEnd) {
        float t = calculateIntersectionPoint(plane, normal, lineStart, lineEnd);

        return intersectPlane(lineStart, lineEnd, t);
    }

    public static Vector3 intersectPlane(Vector3 lineStart, Vector3 lineEnd, float intersectionPoint) {
        Vector3 lineStartToEnd = lineEnd.sub(lineStart);
        Vector3 lineToIntersect = lineStartToEnd.mul(intersectionPoint);

        return lineStart.add(lineToIntersect);
    }

}
