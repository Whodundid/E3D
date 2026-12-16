package e3D.rendering.models;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import e3D.math.Vector2;
import e3D.math.Vector3;
import e3D.math.Vertex;

/** A triangle can also be rendered as a standalone Model. Vertices are owned, not aliased. */
public class Triangle extends Model {

    //========
    // Fields
    //========

    public Vertex v0;
    public Vertex v1;
    public Vertex v2;
    public float calculatedLighting = 1;
    /** Legacy flag: render both sides. */
    public boolean alwaysFaceCamera;

    //==============
    // Constructors
    //==============

    public Triangle() { this(new Vertex(), new Vertex(), new Vertex()); }
    public Triangle(Vertex a, Vertex b, Vertex c) { this(a, b, c, Color.WHITE); }
    public Triangle(Vertex a, Vertex b, Vertex c, Color color) {
        set(a, b, c, color);
        triangles.add(this);
    }

    public Triangle(Vertex a, Vertex b, Vertex c, BufferedImage image) {
        this(a, b, c);
        texture = image;
    }

    public Triangle(Vector3 a, Vector3 b, Vector3 c) { this(new Vertex(a), new Vertex(b), new Vertex(c)); }
    public Triangle(Vector3 a, Vector3 b, Vector3 c, Color color) {
        this(new Vertex(a), new Vertex(b), new Vertex(c), color);
    }

    public Triangle(Vector3 a, Vector3 b, Vector3 c, Vector2 u, Vector2 v, Vector2 w) {
        this(a, b, c, u, v, w, null);
    }

    public Triangle(Vector3 a, Vector3 b, Vector3 c, Vector2 u, Vector2 v, Vector2 w, BufferedImage image) {
        this(new Vertex(a, u), new Vertex(b, v), new Vertex(c, w), image);
    }

    public Triangle(
        float ax, float ay, float az,
        float bx, float by, float bz,
        float cx, float cy, float cz,
        float au, float av,
        float bu, float bv,
        float cu, float cv,
        BufferedImage image
    ){
        this(
            new Vertex(ax, ay, az, au, av),
            new Vertex(bx, by, bz, bu, bv),
            new Vertex(cx, cy, cz, cu, cv),
            image
        );
    }

    public Triangle(Triangle t) {
        this(t.v0, t.v1, t.v2, t.color);
        texture = t.texture;
        calculatedLighting = t.calculatedLighting;
        alwaysFaceCamera = t.alwaysFaceCamera;
        t.copySettingsTo(this);
    }

    //===========
    // Overrides
    //===========

    @Override
    public Triangle copy() { return new Triangle(this); }

    //=========
    // Methods
    //=========

    public void set(Vertex a, Vertex b, Vertex c, Color color) {
        clearMeshBounds();
        v0 = a.copy();
        v1 = b.copy();
        v2 = c.copy();
        this.color = color;
    }

    public void set(Vertex a, Vertex b, Vertex c, BufferedImage image) {
        set(a, b, c, Color.WHITE);
        texture = image;
    }

    public void set(Triangle t) {
        set(t.v0, t.v1, t.v2, t.color);
        texture = t.texture;
    }

    public Vector3 v0() { return v0.pos; }
    public Vector3 v1() { return v1.pos; }
    public Vector3 v2() { return v2.pos; }

    public Vector2 t0() { return v0.tex; }
    public Vector2 t1() { return v1.tex; }
    public Vector2 t2() { return v2.tex; }

    public Vector3 calculateNormal(Vector3 ignored) { return Vertex.faceNormal(v0, v1, v2); }
    public float cameraRay(Vector3 normal, Vector3 eye) { return normal.dot(v0.pos.sub(eye)); }

    public Triangle positionInWindow(Vector3 ignored, float width, float height) {
        for (Vertex v : List.of(v0, v1, v2)) {
            float w = v.pos.w;
            if (Math.abs(w) < 1e-12f) throw new IllegalArgumentException("Cannot project zero w");

            v.pos = new Vector3((v.pos.x / w + 1) * width / 2, (1 - v.pos.y / w) * height / 2, v.pos.z / w, 1);
        }

        return this;
    }

    /**
     * Cuts one face against a plane in the same space as its vertices. Keeping
     * one corner gives a smaller triangle. Keeping two gives a quadrilateral split
     * into two triangles. The renderer separately clips in four dimensions before
     * the perspective divide.
     */
    public Triangle[] clipAgainstPlane(Vector3 point, Vector3 normal) {
        List<Vertex> out = new ArrayList<>();
        Vertex previous = v2;
        double pd = normal.dot(previous.pos.sub(point));

        for (Vertex next : List.of(v0, v1, v2)) {
            double nd = normal.dot(next.pos.sub(point));
            if ((nd >= 0) != (pd >= 0)) out.add(interpolate(previous, next, pd / (pd - nd)));
            if (nd >= 0) out.add(next.copy());

            previous = next;
            pd = nd;
        }

        List<Triangle> result = new ArrayList<>();

        for (int i = 1; i + 1 < out.size(); i++) {
            Triangle t = new Triangle(out.get(0), out.get(i), out.get(i + 1), color);
            copySettingsTo(t);
            t.calculatedLighting = calculatedLighting;
            result.add(t);
        }

        return result.toArray(Triangle[]::new);
    }

    public List<Triangle> clipAgainstScreen(int width, int height) {
        List<Triangle> result = new ArrayList<>(List.of(this));
        Vector3[] points = { new Vector3(), new Vector3(width, 0, 0), new Vector3(),
                new Vector3(0, height, 0) };
        Vector3[] normals = { new Vector3(1, 0, 0), new Vector3(-1, 0, 0), new Vector3(0, 1, 0),
                new Vector3(0, -1, 0) };

        for (int i = 0; i < 4; i++) {
            List<Triangle> next = new ArrayList<>();

            for (Triangle t : result)
                next.addAll(List.of(t.clipAgainstPlane(points[i], normals[i])));

            result = next;
        }

        return result;
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static Vertex interpolate(Vertex a, Vertex b, double t) {
        Vertex v = new Vertex();
        v.pos = new Vector3(
            (float) (a.pos.x + (b.pos.x - a.pos.x) * t),
            (float) (a.pos.y + (b.pos.y - a.pos.y) * t),
            (float) (a.pos.z + (b.pos.z - a.pos.z) * t),
            (float) (a.pos.w + (b.pos.w - a.pos.w) * t)
        );
        v.tex = new Vector2(
            (float) (a.tex.x + (b.tex.x - a.tex.x) * t),
            (float) (a.tex.y + (b.tex.y - a.tex.y) * t),
            (float) (a.tex.w + (b.tex.w - a.tex.w) * t)
        );
        v.norm = a.norm.add(b.norm.sub(a.norm).mul((float) t));

        return v;
    }

}
