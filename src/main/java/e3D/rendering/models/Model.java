package e3D.rendering.models;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

import e3D.math.Matrix4;
import e3D.math.Vector3;
import e3D.obj.Material;
import e3D.obj.ObjLoader;
import e3D.rendering.Texture;

/** Geometry remains in object space. Renderers must never mutate it. */
public class Model {

    //========
    // Fields
    //========

    private MeshBounds meshBounds;
    private MeshIndex meshIndex;
    public Color color = Color.WHITE;
    public BufferedImage texture;
    public final List<Vector3> points = new ArrayList<>();
    public final List<Triangle> triangles = new ArrayList<>();
    public final List<Model> childModels = new ArrayList<>();
    public final List<Material> materials = new ArrayList<>();
    public final List<Texture> textures = new ArrayList<>();
    public final List<Integer> triMaterial = new ArrayList<>();
    public final Map<String, Integer> materialIndex = new HashMap<>();
    public final Map<String, Integer> textureIndexByPath = new HashMap<>();
    public boolean drawFilled = true;
    public boolean insideOut;
    public boolean fullBright;
    public boolean visible = true;
    public float opacity = 1;
    public float minimumBrightness = .2f;

    //=========
    // Methods
    //=========

    /**
     * Enables frustum culling for this triangle list. Rebuild after changing
     * local vertices or faces. Moving an entity never changes these bounds.
     */
    public void rebuildMeshBounds() {
        if (meshIndex != null) {
            rebuildMeshIndex(meshIndex.getType());
            return;
        }

        meshBounds = (triangles.isEmpty()) ? null : new MeshBounds(triangles);
    }

    /** Build an opt-in hierarchy for stable triangle geometry. */
    public void rebuildMeshIndex(MeshIndex.Type type) {
        Objects.requireNonNull(type);
        meshBounds = (triangles.isEmpty()) ? null : new MeshBounds(triangles);
        meshIndex = (meshBounds == null) ? null : new MeshIndex(triangles, type, meshBounds);
    }

    /** Disables mesh culling before editing geometry or animating vertices. */
    public void clearMeshBounds() {
        meshBounds = null;
        meshIndex = null;
    }

    /** Returns true only when a single clip plane excludes the entire bounded mesh. */
    public boolean isMeshOutside(Matrix4 transform) {
        return meshBounds != null && meshBounds.outside(transform);
    }

    /** Tests a local ray against optional cached bounds before visiting individual faces. */
    public boolean intersectsMeshBounds(Vector3 origin, Vector3 direction) {
        return meshBounds == null || meshBounds.intersects(origin, direction);
    }

    public Model copy() {
        Model out = new Model();

        for (Vector3 point : points)
            out.points.add(new Vector3(point));

        for (Triangle triangle : triangles)
            out.triangles.add(triangle.copy());

        for (Model child : childModels)
            out.childModels.add(child.copy());

        copySettingsTo(out);

        return out;
    }

    protected void copySettingsTo(Model out) {
        out.color = color;
        out.texture = texture;
        out.opacity = opacity;
        out.minimumBrightness = minimumBrightness;
        out.drawFilled = drawFilled;
        out.insideOut = insideOut;
        out.fullBright = fullBright;

        out.visible = visible;

        for (Material m : materials)
            out.materials.add(m.copy());

        out.textures.addAll(textures);
        out.triMaterial.addAll(triMaterial);
        out.materialIndex.putAll(materialIndex);
        out.textureIndexByPath.putAll(textureIndexByPath);
    }

    public void syncTriMaterial() {
        while (triMaterial.size() < triangles.size())
            triMaterial.add(-1);
        while (triMaterial.size() > triangles.size())
            triMaterial.remove(triMaterial.size() - 1);
    }

    public int ensureMaterial(String name) {
        if (name == null) return -1;

        return materialIndex.computeIfAbsent(name, k -> {
            materials.add(new Material(k));

            return materials.size() - 1;
        });
    }

    public int ensureTexture(String path, BufferedImage image) {
        if (path == null) return -1;

        return textureIndexByPath.computeIfAbsent(path, k -> {
            textures.add(new Texture(k, image));

            return textures.size() - 1;
        });
    }

    /**
     * Groups triangles by material index and resolves each diffuse texture.
     * These groups reference the original faces. The software renderer itself
     * walks the triangle list directly, so calling this is optional.
     */
    public List<DrawBatch> buildBatches() {
        Map<Integer, List<Triangle>> groups = new LinkedHashMap<>();

        for (int i = 0; i < triangles.size(); i++)
            groups.computeIfAbsent((i < triMaterial.size()) ? triMaterial.get(i) : -1, k -> new ArrayList<>())
                .add(triangles.get(i));

        List<DrawBatch> out = new ArrayList<>();
        groups.forEach((index, tris) -> {
            Material m = (index >= 0 && index < materials.size()) ? materials.get(index) : null;
            Texture t = (m != null && m.mapKdTexIndex >= 0 && m.mapKdTexIndex < textures.size())
                ? textures.get(m.mapKdTexIndex)
                : null
            ;
            out.add(new DrawBatch(m, t, tris));
        });

        return out;
    }

    //=========
    // Getters
    //=========

    public MeshIndex getMeshIndex() { return meshIndex; }
    public boolean isTransparent() { return opacity < 1 || (color != null && color.getAlpha() < 255); }

    //=========
    // Setters
    //=========

    public void setTexture(BufferedImage image) {
        texture = image;

        for (Triangle t : triangles)
            t.texture = image;
    }

    public void setColor(Color c) {
        color = c;
        texture = null;

        for (Triangle t : triangles) {
            t.color = c;
            t.texture = null;
        }
    }

    public void setOpacity(float value) {
        opacity = (Float.isFinite(value)) ? Math.max(0, Math.min(1, value)) : 0;
    }

    //================
    // Static Methods
    //================

    public static Model loadModelFromObjFile(String name) { return ObjLoader.loadModelFromObjFile(name); }

    public static Model loadModelFromObjFile(File file) { return ObjLoader.loadModelFromObjFile(file); }

}

