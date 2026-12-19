package e3D.interaction;

import e3D.math.Matrix4;
import e3D.math.Vector3;
import e3D.rendering.camera.Camera;

/**
 * A world-space half-line with an inclusive interval of distances in scene units.
 * Copies its inputs because the camera and the library's vectors are mutable.
 */
public record Ray(Vector3 origin, Vector3 direction, double minDistance, double maxDistance) {

    //==============
    // Constructors
    //==============

    public Ray(Vector3 origin, Vector3 direction) {
        this(origin, direction, 0, Double.POSITIVE_INFINITY);
    }

    public Ray {
        boolean finite = Float.isFinite(origin.x) && Float.isFinite(origin.y) && Float.isFinite(origin.z);
        if (!finite) throw new IllegalArgumentException("Finite ray origin required");
        if (!Double.isFinite(minDistance) || minDistance < 0 || !(maxDistance >= minDistance)) {
            throw new IllegalArgumentException("Invalid ray interval");
        }

        // positions receive translation from a matrix, directions only its linear part
        origin = new Vector3(origin.x, origin.y, origin.z);
        direction = new Vector3(direction.x, direction.y, direction.z, 0).normalize();
        if (direction.len() == 0) throw new IllegalArgumentException("Finite nonzero direction required");
    }

    //=========
    // Methods
    //=========

    /** Evaluates the line at a distance from the origin, without clipping to the interval. */
    public Vector3 at(double distance) {
        return new Vector3(
            (float) (origin.x + direction.x * distance),
            (float) (origin.y + direction.y * distance),
            (float) (origin.z + direction.z * distance)
        );
    }

    //=========
    // Getters
    //=========

    public Vector3 origin() { return new Vector3(origin); }
    public Vector3 direction() { return new Vector3(direction); }

    //================
    // Static Methods
    //================

    /**
     * Reverses perspective projection at the center of a framebuffer pixel.
     * Coordinates start at the upper left and the vertical field of view uses degrees.
     * The near and far planes bound forward depth, so oblique rays travel farther.
     */
    public static Ray fromPixel(
        Camera camera,
        int x,
        int y,
        int width,
        int height,
        float fov,
        float near,
        float far
    ){
        if (x < 0 || y < 0 || x >= width || y >= height) {
            throw new IllegalArgumentException("Pixel outside viewport");
        }

        // undo the viewport map, then find the corresponding point on camera z = -1
        Matrix4 projection = Matrix4.projection(fov, (float) width / height, near, far);
        double horizontal = (2 * (x + .5) / width - 1) / projection.m00;
        double vertical = (1 - 2 * (y + .5) / height) / projection.m11;

        // rows of the rigid view matrix are world-space right, up and backward
        Matrix4 view = camera.getViewMatrix();
        Vector3 direction = new Vector3(
            (float) (horizontal * view.m00 + vertical * view.m10 - view.m20),
            (float) (horizontal * view.m01 + vertical * view.m11 - view.m21),
            (float) (horizontal * view.m02 + vertical * view.m12 - view.m22)
        );
        double perDepth = Math.sqrt(1 + horizontal * horizontal + vertical * vertical);
        return new Ray(camera.position, direction, near * perDepth, far * perDepth);
    }

}

