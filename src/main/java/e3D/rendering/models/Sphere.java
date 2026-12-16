package e3D.rendering.models;

import java.awt.Color;
import java.awt.image.BufferedImage;

import e3D.math.Vector3;
import e3D.math.Vertex;

/** Y-up UV sphere. Longitude zero faces +Z; texture origin is the image's top-left. */
public class Sphere extends Model {

    //========
    // Fields
    //========

    public float radius;
    public int stackCount;
    public int sectorCount;
    public Color secondaryColor;

    //==============
    // Constructors
    //==============

    public Sphere() { this(1); }
    public Sphere(float radius) { this(radius, 32, 64, Color.WHITE, Color.WHITE); }
    public Sphere(float radius, int stacks, int sectors) {
        this(radius, stacks, sectors, Color.WHITE, Color.WHITE);
    }

    public Sphere(Color color) { this(1, 32, 64, color, color); }
    public Sphere(Color a, Color b) { this(1, 32, 64, a, b); }
    public Sphere(float radius, Color color) { this(radius, 32, 64, color, color); }
    public Sphere(float radius, Color a, Color b) { this(radius, 32, 64, a, b); }
    public Sphere(float radius, int stacks, int sectors, Color color) {
        this(radius, stacks, sectors, color, color);
    }

    public Sphere(float radius, int stacks, int sectors, Color color, Color secondary) {
        this.radius = radius;
        stackCount = stacks;
        sectorCount = sectors;
        this.color = color;
        secondaryColor = secondary;
        setup();
    }

    public Sphere(BufferedImage image) { this(1, image); }
    public Sphere(float radius, BufferedImage image) { this(radius, 64, 128, image); }
    public Sphere(float radius, int stacks, int sectors, BufferedImage image) {
        this.radius = radius;
        stackCount = stacks;
        sectorCount = sectors;
        texture = image;
        setup();
    }

    //===========
    // Overrides
    //===========

    @Override
    public Sphere copy() {
        Sphere s = new Sphere(radius, stackCount, sectorCount, color, secondaryColor);
        s.setTexture(texture);
        copySettingsTo(s);

        return s;
    }

    @Override
    public void setColor(Color c) {
        secondaryColor = c;
        super.setColor(c);
    }

    //=========
    // Methods
    //=========

    /**
     * Rebuilds the latitude rows and longitude columns. At latitude a on a unit
     * sphere the height is sin(a) and the horizontal ring radius is cos(a).
     * Longitude splits that radius into X and Z. This unit position is also the
     * outward normal. Scaling by the sphere radius gives the actual position.
     */
    public final void setup() {
        if (!(radius > 0) || !Float.isFinite(radius) || stackCount < 2 || sectorCount < 3)
            throw new IllegalArgumentException("Invalid sphere bounds");

        clearMeshBounds();
        triangles.clear();
        triMaterial.clear();

        Vertex[][] grid = new Vertex[stackCount + 1][sectorCount + 1];

        for (int row = 0; row <= stackCount; row++) {
            double lat = Math.PI / 2 - Math.PI * row / stackCount;

            for (int col = 0; col <= sectorCount; col++) {
                double lon = 2 * Math.PI * col / sectorCount - Math.PI;
                Vector3 normal = new Vector3(
                    (float) (Math.cos(lat) * Math.sin(lon)),
                    (float) Math.sin(lat),
                    (float) (Math.cos(lat) * Math.cos(lon))
                );
                grid[row][col] = new Vertex(normal.mul(radius));
                grid[row][col].setTex((float) col / sectorCount, (float) row / stackCount).setNormal(normal);
            }
        }

        for (int row = 0; row < stackCount; row++)
            for (int col = 0; col < sectorCount; col++) {
                if (row > 0) add(grid[row][col], grid[row + 1][col], grid[row][col + 1], color);
                if (
                    row < stackCount - 1
                ) add(
                    grid[row][col + 1],
                    grid[row + 1][col],
                    grid[row + 1][col + 1],
                    (secondaryColor != null) ? secondaryColor : color
                );
            }
    }

    //==================
    // Internal Methods
    //==================

    private void add(Vertex a, Vertex b, Vertex c, Color color) {
        Triangle t = new Triangle(a, b, c, (color != null) ? color : Color.WHITE);
        t.texture = texture;
        triangles.add(t);
    }

    //=========
    // Setters
    //=========

    public void setColor(Color a, Color b) {
        color = a;
        secondaryColor = b;
        texture = null;
        setup();
    }

    public void setRadius(float value) {
        radius = value;
        setup();
    }

    public void setSectorCount(int value) {
        sectorCount = value;
        setup();
    }

    public void setStackCount(int value) {
        stackCount = value;
        setup();
    }

}

