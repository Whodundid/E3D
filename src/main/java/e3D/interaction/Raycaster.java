package e3D.interaction;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

import e3D.RenderLayer;
import e3D.Scene;
import e3D.entity.Entity;
import e3D.math.Matrix4;
import e3D.math.Vector2;
import e3D.math.Vector3;
import e3D.rendering.models.Model;
import e3D.rendering.models.Triangle;

/**
 * On-demand queries against visible mesh geometry. Physical casts consider both
 * sides of a face. View picks follow winding and layer priority. Neither samples
 * textures or screen-space primitives. Use the frame's hit map for pixel picking.
 */
public final class Raycaster {

    //==============================
    // Static Classes/Enums/Records
    //==============================

    private enum Mode {
        NEAREST,
        ALL,
        VIEW

        ;

    }

    //========
    // Fields
    //========

    private final BitSet candidates = new BitSet();
    private final Ray ray;
    private final Matrix4 view;
    private final double focalPixels;
    private final Mode mode;
    private final List<RayHit> hits;
    private RayHit best;

    //==============
    // Constructors
    //==============

    private Raycaster(Scene scene, Ray ray, Mode mode) {
        this(scene, ray, mode, null, 0);
    }

    private Raycaster(Scene scene, Ray ray, Mode mode, Matrix4 view, double focalPixels) {
        this.view = view;
        this.focalPixels = focalPixels;
        this.ray = ray;
        this.mode = mode;
        hits = (mode == Mode.ALL) ? new ArrayList<>() : null;

        for (Entity root : scene.entities()) {
            if (root.getParent() == null) visit(root, null, null);
        }
    }

    //==================
    // Internal Methods
    //==================

    private void visit(Entity node, Matrix4 parent, RenderLayer inherited) {
        if (node.hidden) return;

        RenderLayer layer = (node.getLayer() == null) ? inherited : node.getLayer();
        boolean visible = layer == null || layer.isVisible();
        boolean mesh = node.model != null && node.model.visible && visible;
        if (!mesh && node.getChildren().isEmpty()) return;

        Matrix4 local = node.getLocalTransform();
        Matrix4 world = (parent == null) ? local : parent.multiply(local);
        int order = (layer == null) ? 0 : layer.getOrder();
        boolean behind = mode == Mode.VIEW && best != null && order < best.layerOrder();
        if (mesh && !behind) visitMesh(node, world, order);

        // an explicit child layer may still be visible when its parent's layer is hidden
        for (Entity child : node.getChildren()) visit(child, world, layer);
    }

    private void visitMesh(Entity owner, Matrix4 world, int order) {
        Model model = owner.selectModel(view, world, focalPixels);
        if (model.triangles.isEmpty() && model.childModels.isEmpty()) return;

        Matrix4 inverse;
        try {
            inverse = world.inverse();
        }
        catch (IllegalArgumentException singular) {
            // a collapsed model has no local frame and is skipped by the renderer
            return;
        }

        // transform the ray once instead of transforming three vertices per face.
        // leave the local direction unnormalized so t still measures world distance.
        Vector3 origin = inverse.multiply(ray.origin());
        Vector3 direction = inverse.multiply(ray.direction());
        boolean mirrored = determinant(world) < 0;
        visitModel(owner, model, order, origin, direction, inverse, mirrored);
    }

    private void visitModel(
        Entity owner,
        Model model,
        int order,
        Vector3 origin,
        Vector3 direction,
        Matrix4 inverse,
        boolean mirrored
    ){
        if (!model.visible) return;

        for (Model child : model.childModels) {
            visitModel(owner, child, order, origin, direction, inverse, mirrored);
        }

        // child models have independent geometry outside the parent's local bounds
        if (model.opacity <= 0 || !model.intersectsMeshBounds(origin, direction)) return;

        var index = model.getMeshIndex();
        if (index != null) index.selectRay(origin, direction, candidates);

        int start = (index == null) ? 0 : candidates.nextSetBit(0);
        int size = model.triangles.size();
        for (int i = start; i >= 0 && i < size; i = (index == null) ? i + 1 : candidates.nextSetBit(i + 1)) {
            intersect(owner, model, i, order, origin, direction, inverse, mirrored);
        }
    }

    /**
     * Möller-Trumbore intersection. Solve origin + t * direction = A + u * AB + v * AC.
     * The weights (1 - u - v, u, v) must all be nonnegative to lie within the face.
     * Misses use scalar arithmetic so large meshes allocate no vectors per face.
     */
    private void intersect(
        Entity owner,
        Model model,
        int index,
        int order,
        Vector3 origin,
        Vector3 direction,
        Matrix4 inverse,
        boolean mirrored
    ){
        Triangle face = model.triangles.get(index);
        if (face.color != null && face.color.getAlpha() == 0) return;

        Vector3 a = face.v0.pos;
        Vector3 b = face.v1.pos;
        Vector3 c = face.v2.pos;

        double bx = (double) b.x - a.x;
        double by = (double) b.y - a.y;
        double bz = (double) b.z - a.z;
        double cx = (double) c.x - a.x;
        double cy = (double) c.y - a.y;
        double cz = (double) c.z - a.z;

        // the determinant vanishes for parallel rays and zero-area faces
        double px = direction.y * cz - direction.z * cy;
        double py = direction.z * cx - direction.x * cz;
        double pz = direction.x * cy - direction.y * cx;
        double determinant = bx * px + by * py + bz * pz;
        if (determinant == 0) return;

        boolean front = (determinant > 0) != mirrored;
        if (mode == Mode.VIEW && !face.alwaysFaceCamera && front == model.insideOut) return;

        double dx = (double) origin.x - a.x;
        double dy = (double) origin.y - a.y;
        double dz = (double) origin.z - a.z;
        double u = (dx * px + dy * py + dz * pz) / determinant;
        if (u < 0 || u > 1) return;

        double qx = dy * bz - dz * by;
        double qy = dz * bx - dx * bz;
        double qz = dx * by - dy * bx;
        double v = (direction.x * qx + direction.y * qy + direction.z * qz) / determinant;
        if (v < 0 || u + v > 1) return;

        double distance = (cx * qx + cy * qy + cz * qz) / determinant;
        if (!Double.isFinite(distance) || distance < ray.minDistance() || distance > ray.maxDistance()) return;
        if (!accept(order, distance)) return;

        // the inverse transpose preserves perpendicularity under unequal scale.
        // a reflection also reverses the winding of the transformed corners.
        double nx = by * cz - bz * cy;
        double ny = bz * cx - bx * cz;
        double nz = bx * cy - by * cx;
        double sign = (mirrored) ? -1 : 1;
        Vector3 normal = new Vector3(
            (float) (sign * (inverse.m00 * nx + inverse.m10 * ny + inverse.m20 * nz)),
            (float) (sign * (inverse.m01 * nx + inverse.m11 * ny + inverse.m21 * nz)),
            (float) (sign * (inverse.m02 * nx + inverse.m12 * ny + inverse.m22 * nz)),
            0
        ).normalize();

        double w = 1 - u - v;
        Vector3 weights = new Vector3((float) w, (float) u, (float) v);
        Vector2 uv = new Vector2(
            (float) (w * face.v0.tex.x + u * face.v1.tex.x + v * face.v2.tex.x),
            (float) (w * face.v0.tex.y + u * face.v1.tex.y + v * face.v2.tex.y)
        );

        Vector3 point = ray.at(distance);
        var hit = new RayHit(owner, model, face, index, order, distance, point, normal, weights, uv);
        if (mode == Mode.ALL) hits.add(hit);
        else best = hit;
    }

    private boolean accept(int order, double distance) {
        if (best == null) return true;
        if (mode == Mode.VIEW && order != best.layerOrder()) return order > best.layerOrder();

        return distance < best.distance();
    }

    //================
    // Static Methods
    //================

    /** Returns the closest geometric hit regardless of layer order, or null on a miss. */
    public static RayHit cast(Scene scene, Ray ray) {
        return new Raycaster(scene, ray, Mode.NEAREST).best;
    }

    /** Returns every intersected face by distance. Adjacent faces may share an edge hit. */
    public static List<RayHit> castAll(Scene scene, Ray ray) {
        Raycaster query = new Raycaster(scene, ray, Mode.ALL);
        query.hits.sort(Comparator.comparingDouble(RayHit::distance));
        return List.copyOf(query.hits);
    }

    /** Returns the closest facing triangle in the highest intersected order, or null on a miss. */
    public static RayHit pick(Scene scene, Ray ray) {
        return new Raycaster(scene, ray, Mode.VIEW).best;
    }

    /** Match a perspective frame using its vertical field of view in degrees and logical height. */
    public static RayHit pick(Scene scene, Ray ray, float fov, int viewportHeight) {
        if (!(fov > 0 && fov < 180 && viewportHeight > 0)) {
            throw new IllegalArgumentException("Invalid perspective viewport");
        }

        Matrix4 view = scene.camera().getViewMatrix();
        float scale = (float) (1 / Math.tan(Math.toRadians(fov) / 2));
        double focalPixels = .5 * viewportHeight * scale;
        return new Raycaster(scene, ray, Mode.VIEW, view, focalPixels).best;
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static double determinant(Matrix4 m) {
        double x = (double) m.m11 * m.m22 - (double) m.m12 * m.m21;
        double y = (double) m.m10 * m.m22 - (double) m.m12 * m.m20;
        double z = (double) m.m10 * m.m21 - (double) m.m11 * m.m20;
        return m.m00 * x - m.m01 * y + m.m02 * z;
    }

}

