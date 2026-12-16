package e3D.math;

import e3D.entity.Entity;
import e3D.rendering.models.Triangle;

/** Row-indexed fields, column vectors. A.multiply(B) applies B first, then A. */
public class Matrix4 {

    //========
    // Fields
    //========

    public float m00;
    public float m01;
    public float m02;
    public float m03;
    public float m10;
    public float m11;
    public float m12;
    public float m13;
    public float m20;
    public float m21;
    public float m22;
    public float m23;
    public float m30;
    public float m31;
    public float m32;
    public float m33;

    //==============
    // Constructors
    //==============

    public Matrix4() { identity(); }
    public Matrix4(Matrix4 m) { set(m); }

    //===========
    // Overrides
    //===========

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder();

        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                b.append(get(r, c)).append((c == 3) ? '\n' : ' ');
            }
        }

        return b.toString();
    }

    //=========
    // Methods
    //=========

    public Matrix4 identity() {
        m00 = m11 = m22 = m33 = 1;
        m01 = m02 = m03 = m10 = m12 = m13 = m20 = m21 = m23 = m30 = m31 = m32 = 0;

        return this;
    }

    public float get(int row, int col) {
        check(row, col);

        return switch (row * 4 + col) {
            case 0 -> m00;
            case 1 -> m01;
            case 2 -> m02;
            case 3 -> m03;
            case 4 -> m10;
            case 5 -> m11;
            case 6 -> m12;
            case 7 -> m13;
            case 8 -> m20;
            case 9 -> m21;
            case 10 -> m22;
            case 11 -> m23;
            case 12 -> m30;
            case 13 -> m31;
            case 14 -> m32;
            default -> m33;
        };
    }

    public Matrix4 set(int row, int col, float v) {
        check(row, col);
        switch (row * 4 + col) {
            case 0 -> m00 = v;
            case 1 -> m01 = v;
            case 2 -> m02 = v;
            case 3 -> m03 = v;
            case 4 -> m10 = v;
            case 5 -> m11 = v;
            case 6 -> m12 = v;
            case 7 -> m13 = v;
            case 8 -> m20 = v;
            case 9 -> m21 = v;
            case 10 -> m22 = v;
            case 11 -> m23 = v;
            case 12 -> m30 = v;
            case 13 -> m31 = v;
            case 14 -> m32 = v;
            case 15 -> m33 = v;
        }

        return this;
    }

    public Matrix4 set(Matrix4 m) {
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                set(r, c, m.get(r, c));
            }
        }

        return this;
    }

    /**
     * Returns this matrix times b. Each entry is a row of this matrix dotted with
     * a column of b. Combining transforms once saves applying each separately to
     * every vertex. Order matters because rotating a translated point moves it
     * around the origin, while translating a rotated point moves it along fixed axes.
     */
    public Matrix4 multiply(Matrix4 b) {
        Matrix4 out = new Matrix4();

        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                double sum = 0;

                for (int k = 0; k < 4; k++) {
                    sum += (double) get(r, k) * b.get(k, c);
                }

                out.set(r, c, (float) sum);
            }
        }

        return out;
    }

    /**
     * Applies all four rows, preserving the computed homogeneous coordinate w.
     * A position with w = 1 receives translation. A direction with w = 0 ignores it.
     * After projection the caller must clip before dividing XYZ by the new w.
     */
    public Vector3 multiply(Vector3 v) {
        return new Vector3(
            m00 * v.x + m01 * v.y + m02 * v.z + m03 * v.w,
            m10 * v.x + m11 * v.y + m12 * v.z + m13 * v.w,
            m20 * v.x + m21 * v.y + m22 * v.z + m23 * v.w,
            m30 * v.x + m31 * v.y + m32 * v.z + m33 * v.w
        );
    }

    public Triangle multiply(Triangle triangle) {
        Triangle out = triangle.copy();
        out.v0.pos = multiply(out.v0.pos);
        out.v1.pos = multiply(out.v1.pos);
        out.v2.pos = multiply(out.v2.pos);

        return out;
    }

    /** General inverse with partial pivoting, including nonuniform scaling and projection matrices. */
    public Matrix4 inverse() {
        // Gauss-Jordan elimination performs the same row operations on both halves.
        // reducing M to the identity turns the adjacent identity into the inverse.
        double[][] a = new double[4][8];

        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                a[r][c] = get(r, c);
            }

            a[r][r + 4] = 1;
        }

        for (int c = 0; c < 4; c++) {
            // choose the largest available pivot magnitude to limit rounding error
            int p = c;

            for (int r = c + 1; r < 4; r++) {
                if (Math.abs(a[r][c]) > Math.abs(a[p][c])) {
                    p = r;
                }
            }

            if (Math.abs(a[p][c]) < 1e-15) {
                throw new IllegalArgumentException("Singular matrix");
            }

            double[] swap = a[c];
            a[c] = a[p];
            a[p] = swap;

            double d = a[c][c];

            for (int j = 0; j < 8; j++) {
                a[c][j] /= d;
            }

            for (int r = 0; r < 4; r++) {
                if (r != c) {
                    double f = a[r][c];

                    for (int j = 0; j < 8; j++) {
                        a[r][j] -= f * a[c][j];
                    }
                }
            }
        }

        Matrix4 out = new Matrix4();

        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                out.set(r, c, (float) a[r][c + 4]);
            }
        }

        return out;
    }

    public Matrix4 scale(float s) { return scale(s, s, s); }
    public Matrix4 scale(Vector3 s) { return scale(s.x, s.y, s.z); }
    public Matrix4 scale(float x, float y, float z) { return set(multiply(makeScale(x, y, z))); }

    public Matrix4 translate(Vector3 p) { return translate(p.x, p.y, p.z); }
    public Matrix4 translate(float x, float y, float z) { return set(multiply(makeTranslation(x, y, z))); }

    public Matrix4 rotateX(float a) { return set(multiply(makeRotationX(a))); }
    public Matrix4 rotateY(float a) { return set(multiply(makeRotationY(a))); }
    public Matrix4 rotateZ(float a) { return set(multiply(makeRotationZ(a))); }

    public Matrix4 rotateXYZ(Vector3 v) { return rotateXYZ(v.x, v.y, v.z); }
    /**
     * Appends X, Y and Z rotations in radians to this matrix. Because each factor
     * is multiplied on the right, a column vector encounters Z first, then Y and X.
     * For the entity transform order see {@link #composeTRS}.
     */
    public Matrix4 rotateXYZ(float x, float y, float z) { return rotateX(x).rotateY(y).rotateZ(z); }
    
    public Matrix4 rotateXYZ_Degrees(Vector3 v) { return rotateXYZ_Degrees(v.x, v.y, v.z); }
    public Matrix4 rotateXYZ_Degrees(float x, float y, float z) {
        return rotateXYZ((float) Math.toRadians(x), (float) Math.toRadians(y), (float) Math.toRadians(z));
    }

    //================
    // Static Methods
    //================

    public static Matrix4 makeIndentity() { return new Matrix4(); }
    public static Matrix4 makeIdentity() { return new Matrix4(); }

    public static Matrix4 makeTranslation(Vector3 p) { return makeTranslation(p.x, p.y, p.z); }
    public static Matrix4 makeTranslation(float x, float y, float z) {
        Matrix4 m = new Matrix4();
        m.m03 = x;
        m.m13 = y;
        m.m23 = z;
        return m;
    }

    public static Matrix4 makeScale(float s) { return makeScale(s, s, s); }
    public static Matrix4 makeScale(float x, float y, float z) {
        Matrix4 m = new Matrix4();
        m.m00 = x;
        m.m11 = y;
        m.m22 = z;
        return m;
    }

    public static Matrix4 makeRotationX(float angle) {
        Matrix4 m = new Matrix4();
        m.m11 = m.m22 = (float) Math.cos(angle);
        m.m21 = (float) Math.sin(angle);
        m.m12 = -m.m21;
        return m;
    }

    public static Matrix4 makeRotationY(float angle) {
        Matrix4 m = new Matrix4();
        m.m00 = m.m22 = (float) Math.cos(angle);
        m.m02 = (float) Math.sin(angle);
        m.m20 = -m.m02;
        return m;
    }

    public static Matrix4 makeRotationZ(float angle) {
        Matrix4 m = new Matrix4();
        m.m00 = m.m11 = (float) Math.cos(angle);
        m.m10 = (float) Math.sin(angle);
        m.m01 = -m.m10;
        return m;
    }

    public static Matrix4 rotate(float degrees, Vector3 axis) {
        return rotate(degrees, axis.x, axis.y, axis.z);
    }

    public static Matrix4 rotate(float degrees, float x, float y, float z) {
        Quaternion q = Quaternion.fromAxisAngle(new Vector3(x, y, z), (float) Math.toRadians(degrees));
        Quaternion.Basis b = q.toBasis();
        Matrix4 m = new Matrix4();
        m.m00 = b.right.x;
        m.m10 = b.right.y;
        m.m20 = b.right.z;
        m.m01 = b.up.x;

        m.m11 = b.up.y;
        m.m21 = b.up.z;
        m.m02 = -b.forward.x;
        m.m12 = -b.forward.y;
        m.m22 = -b.forward.z;

        return m;
    }

    public static Matrix4 makeTransform(Entity e) { return composeTRS(e.position, e.rotation, e.scale); }
    public static Matrix4 makeTransform(Vector3 p, Vector3 r, Vector3 s) { return composeTRS(p, r, s); }

    /**
     * Maps local coordinates into the world. The rightmost matrix acts first, so
     * a vertex is scaled along local axes, rotated around X, Y and Z in that order
     * using radians, then translated to p. The local origin therefore lands at p.
     */
    public static Matrix4 composeTRS(Vector3 p, Vector3 r, Vector3 s) {
        return makeTranslation(p).multiply(makeRotationZ(r.z)).multiply(makeRotationY(r.y))
            .multiply(makeRotationX(r.x)).multiply(makeScale(s.x, s.y, s.z));
    }

    /**
     * Builds the world-to-camera transform. Imagine subtracting the eye from each
     * world point, then projecting that offset onto right, up and backward axes.
     * The dot products with the eye fold the subtraction into the last column.
     * The eye maps to the origin and the target lies on the negative Z axis.
     */
    public static Matrix4 lookAt(Vector3 eye, Vector3 target, Vector3 up) {
        Vector3 f = target.sub(eye).normalize();
        if (f.len() == 0) throw new IllegalArgumentException("Eye and target coincide");

        Vector3 right = f.cross(up).normalize();
        // looking straight along the suggested up axis leaves roll ambiguous.
        // choose a reference axis away from the viewing direction to rebuild right.
        if (right.len() < 1e-6f) {
            right = f.cross((Math.abs(f.y) < .9f) ? new Vector3(0, 1, 0) : new Vector3(1, 0, 0)).normalize();
        }

        Vector3 u = right.cross(f);
        Matrix4 m = new Matrix4();
        m.m00 = right.x;
        m.m01 = right.y;
        m.m02 = right.z;
        m.m03 = -right.dot(eye);
        m.m10 = u.x;

        m.m11 = u.y;
        m.m12 = u.z;
        m.m13 = -u.dot(eye);
        m.m20 = -f.x;
        m.m21 = -f.y;
        m.m22 = -f.z;
        m.m23 = f.dot(eye);

        return m;
    }

    /**
     * Constructs a perspective frustum, the truncated pyramid visible to the camera.
     * At forward distance d the top edge is {@code d * tan(fov / 2)} above center.
     * Scaling by the reciprocal tangent and dividing by {@code w = -z = d} maps
     * that edge to +1. The horizontal span grows with the aspect ratio.
     * @param fov vertical field of view in degrees, strictly between 0 and 180
     * @param aspect positive viewport width divided by height
     * @param near positive forward distance to the first visible plane
     * @param far forward distance to the last visible plane, greater than near
     * @return matrix taking camera coordinates to homogeneous clip coordinates
     */
    public static Matrix4 projection(float fov, float aspect, float near, float far) {
        if (!(fov > 0 && fov < 180 && aspect > 0 && near > 0 && far > near)) {
            throw new IllegalArgumentException("Invalid projection");
        }

        Matrix4 m = new Matrix4();
        float f = (float) (1 / Math.tan(Math.toRadians(fov) / 2));
        m.m00 = f / aspect;
        m.m11 = f;
        // solve A + B/d = -1 at near and +1 at far. this reciprocal depth gives
        // finer resolution close to the eye, so an unnecessarily tiny near wastes precision.
        m.m22 = -(far + near) / (far - near);
        m.m23 = -2 * far * near / (far - near);
        m.m32 = -1;
        m.m33 = 0;

        return m;
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static void check(int row, int col) {
        if (row < 0 || row > 3 || col < 0 || col > 3) throw new IndexOutOfBoundsException();
    }

}
