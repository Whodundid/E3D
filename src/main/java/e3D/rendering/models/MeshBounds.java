package e3D.rendering.models;

import java.util.List;

import e3D.math.Matrix4;
import e3D.math.Vector3;

/** Local axis-aligned box enclosing one model's triangles, excluding its children. */
final class MeshBounds {

    //========
    // Fields
    //========

    private double minX = Double.POSITIVE_INFINITY;
    private double minY = Double.POSITIVE_INFINITY;
    private double minZ = Double.POSITIVE_INFINITY;
    private double maxX = Double.NEGATIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;
    private double maxZ = Double.NEGATIVE_INFINITY;

    //==============
    // Constructors
    //==============

    MeshBounds(List<Triangle> triangles) {
        for (Triangle triangle : triangles) {
            include(triangle.v0.pos);
            include(triangle.v1.pos);
            include(triangle.v2.pos);
        }
    }

    MeshBounds(List<Triangle> triangles, Integer[] indices, int from, int to) {
        for (int i = from; i < to; i++) {
            Triangle triangle = triangles.get(indices[i]);
            include(triangle.v0.pos);
            include(triangle.v1.pos);
            include(triangle.v2.pos);
        }
    }

    //=========
    // Methods
    //=========

    /**
     * Each clip boundary is a linear inequality such as x + w >= 0.
     * Adding or subtracting a matrix row from the w row expresses that
     * inequality in local coordinates, including rotation and uneven scale.
     * Only reject a box if even its most favorable corner fails one test.
     */
    boolean outside(Matrix4 transform) {
        for (int axis = 0; axis < 3; axis++) {
            if (outsidePlane(transform, axis, 1)) return true;
            if (outsidePlane(transform, axis, -1)) return true;
        }

        return false;
    }

    double center(int axis) {
        return switch (axis) {
            case 0 -> (minX + maxX) * .5;
            case 1 -> (minY + maxY) * .5;
            default -> (minZ + maxZ) * .5;
        };
    }

    double extent() {
        return Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ));
    }

    int longestAxis() {
        double x = maxX - minX;
        double y = maxY - minY;
        double z = maxZ - minZ;
        if (z > x && z > y) return 2;

        return (x > y) ? 0 : 1;
    }

    /** Longest side of the unclipped screen rectangle around the eight box corners. */
    double projectedSize(Matrix4 matrix, double focalPixels) {
        double left = Double.POSITIVE_INFINITY;
        double right = Double.NEGATIVE_INFINITY;
        double bottom = Double.POSITIVE_INFINITY;
        double top = Double.NEGATIVE_INFINITY;

        for (int i = 0; i < 8; i++) {
            double x = ((i & 1) == 0) ? minX : maxX;
            double y = ((i & 2) == 0) ? minY : maxY;
            double z = ((i & 4) == 0) ? minZ : maxZ;

            // a box crossing the eye plane has no finite projected extent
            double depth = -(matrix.m20 * x + matrix.m21 * y + matrix.m22 * z + matrix.m23);
            if (!(depth > 0)) return Double.POSITIVE_INFINITY;

            double scale = focalPixels / depth;
            double column = (matrix.m00 * x + matrix.m01 * y + matrix.m02 * z + matrix.m03) * scale;
            double row = (matrix.m10 * x + matrix.m11 * y + matrix.m12 * z + matrix.m13) * scale;

            left = Math.min(left, column);
            right = Math.max(right, column);
            bottom = Math.min(bottom, row);
            top = Math.max(top, row);
        }

        return Math.max(right - left, top - bottom);
    }

    /** Intersect the ray intervals between each pair of parallel box faces. */
    boolean intersects(Vector3 origin, Vector3 direction) {
        double enter = 0;
        double exit = Double.POSITIVE_INFINITY;
        for (int axis = 0; axis < 3; axis++) {
            double start = switch (axis) { case 0 -> origin.x; case 1 -> origin.y; default -> origin.z; };
            double step = switch (axis) { case 0 -> direction.x; case 1 -> direction.y; default -> direction.z; };
            double low = switch (axis) { case 0 -> minX; case 1 -> minY; default -> minZ; };
            double high = switch (axis) { case 0 -> maxX; case 1 -> maxY; default -> maxZ; };

            // a parallel ray never enters this slab if it starts outside
            if (step == 0) {
                if (start < low || start > high) return false;
                continue;
            }

            double first = (low - start) / step;
            double last = (high - start) / step;
            enter = Math.max(enter, Math.min(first, last));
            exit = Math.min(exit, Math.max(first, last));
            if (enter > exit) return false;
        }

        return true;
    }

    //==================
    // Internal Methods
    //==================

    private void include(Vector3 point) {
        minX = Math.min(minX, point.x);
        minY = Math.min(minY, point.y);
        minZ = Math.min(minZ, point.z);

        maxX = Math.max(maxX, point.x);
        maxY = Math.max(maxY, point.y);
        maxZ = Math.max(maxZ, point.z);
    }

    private boolean outsidePlane(Matrix4 matrix, int axis, double sign) {
        double a = matrix.m30 + sign * matrix.get(axis, 0);
        double b = matrix.m31 + sign * matrix.get(axis, 1);
        double c = matrix.m32 + sign * matrix.get(axis, 2);
        double offset = matrix.m33 + sign * matrix.get(axis, 3);

        // each coordinate can independently maximize its contribution to the plane equation
        double x = a * ((a >= 0) ? maxX : minX);
        double y = b * ((b >= 0) ? maxY : minY);
        double z = c * ((c >= 0) ? maxZ : minZ);

        // leave borderline cases to the exact triangle clipper
        double magnitude = Math.abs(x) + Math.abs(y) + Math.abs(z) + Math.abs(offset);
        return x + y + z + offset < -1e-10 * (1 + magnitude);
    }

}
