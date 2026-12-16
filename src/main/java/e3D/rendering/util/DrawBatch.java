package e3D.rendering.util;

import java.util.List;

import e3D.obj.Material;
import e3D.rendering.models.Triangle;

/**
 * A group of faces sharing a material assignment. Missing material and diffuse
 * texture references are allowed for geometry with no imported appearance.
 */
public class DrawBatch {

    //========
    // Fields
    //========

    public final Material material; // may be null
    public final Texture diffuseTexture; // may be null
    public final List<Triangle> triangles; // triangles in this batch

    //==============
    // Constructors
    //==============

    public DrawBatch(Material m, Texture t, List<Triangle> tris) {
        material = m;
        diffuseTexture = t;
        triangles = tris;
    }

}
