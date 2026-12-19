package e3D.rendering;

import java.util.Arrays;

import e3D.entity.Entity;
import e3D.math.Matrix4;
import e3D.math.Vector3;
import e3D.rendering.models.Model;

/** Snapshot of the viewer inputs for an immutable model mesh and texture. */
public final class BackgroundKey {

    //========
    // Fields
    //========

    private final Model mesh;
    private final Object[] appearance;
    private final float[] transforms;

    //==============
    // Constructors
    //==============

    /**
     * Captures inputs that change the projected background. Treat the mesh and
     * texture as immutable while cached. Editing pixels in place can leave the
     * same image identity associated with different content.
     */
    public BackgroundKey(
        Entity entity,
        int clearColor,
        Matrix4 projection,
        int width,
        int height,
        boolean lighting,
        Vector3 light,
        Object overlay
    ){
        this(entity, entity.model, clearColor, projection, width, height, lighting, light, overlay);
    }

    BackgroundKey(
        Entity entity,
        Model selected,
        int clearColor,
        Matrix4 projection,
        int width,
        int height,
        boolean lighting,
        Vector3 light,
        Object overlay
    ){
        mesh = selected;
        appearance = new Object[] {
            width, height, clearColor, lighting, mesh.texture, mesh.color,
            mesh.fullBright, mesh.minimumBrightness, mesh.insideOut,
            mesh.triangles.size(), mesh.triangles.get(0),
            overlay
        };

        Vector3 position = entity.position;
        Vector3 rotation = entity.rotation;
        Vector3 scale = entity.scale;
        transforms = new float[] {
            position.x, position.y, position.z,
            rotation.x, rotation.y, rotation.z,
            scale.x, scale.y, scale.z,
            light.x, light.y, light.z,
            projection.m00, projection.m01, projection.m02, projection.m03,
            projection.m10, projection.m11, projection.m12, projection.m13,
            projection.m20, projection.m21, projection.m22, projection.m23,
            projection.m30, projection.m31, projection.m32, projection.m33
        };
    }

    //===========
    // Overrides
    //===========

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof BackgroundKey key) || mesh != key.mesh) return false;
        return Arrays.equals(transforms, key.transforms) && Arrays.equals(appearance, key.appearance);
    }

    @Override
    public int hashCode() {
        int hash = 31 * System.identityHashCode(mesh) + Arrays.hashCode(transforms);
        return 31 * hash + Arrays.hashCode(appearance);
    }

}
