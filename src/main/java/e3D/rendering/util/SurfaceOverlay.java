package e3D.rendering.util;

import e3D.entity.Entity;
import e3D.rendering.camera.Camera;

/**
 * Optional renderer-owned layer for opaque surfaces. The renderer passes projected
 * triangles and depth-tested pixels, then composites the layer before the next model.
 */
public interface SurfaceOverlay {

    //===========
    // Abstracts
    //===========

    /** Return an immutable description of the layer settings used for background caching. */
    Object cacheKey(Entity entity);

    /** Return false to skip this entity. Focal length is measured in framebuffer pixels. */
    boolean begin(Entity entity, Camera camera, int width, int height, double focalLength, double near);

    /** Read the three homogeneous clip positions immediately. The renderer reuses the array. */
    void project(int face, double[][] vertices);

    /**
     * Associates a depth-tested framebuffer index with its perspective-correct UV.
     * Use the index to align overlay samples with the same surface pixels.
     */
    void markSurface(int index, double u, double v);

    /**
     * Combines the accumulated layer with the current packed color buffer before
     * the renderer proceeds to subsequent models.
     */
    void composite(int[] pixels);

}
