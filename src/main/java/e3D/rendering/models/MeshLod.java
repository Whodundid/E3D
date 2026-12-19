package e3D.rendering.models;

import java.util.Objects;

import e3D.math.Matrix4;

/** Shared detail levels for a fixed base mesh. Thresholds descend in viewport pixels. */
public final class MeshLod {

    //==============================
    // Static Classes/Enums/Records
    //==============================

    public record Level(double belowPixels, Model model) {}

    //========
    // Fields
    //========

    private final Model base;
    private final MeshBounds bounds;
    private final Level[] levels;

    //==============
    // Constructors
    //==============

    public MeshLod(Model base, Level... levels) {
        if (base.triangles.isEmpty() || levels.length == 0) {
            throw new IllegalArgumentException("Expected base triangles and at least one detail level");
        }

        this.base = base;
        this.levels = levels.clone();
        double previous = Double.POSITIVE_INFINITY;

        for (Level level : this.levels) {
            Objects.requireNonNull(level.model());
            double limit = level.belowPixels();
            if (!(limit > 0 && limit < previous)) {
                throw new IllegalArgumentException("Pixel thresholds must be finite, positive and descending");
            }

            previous = limit;
        }

        bounds = new MeshBounds(base.triangles);
    }

    //=========
    // Methods
    //=========

    public Model select(Model current, Matrix4 view, Matrix4 world, double focalPixels) {
        // replacing an entity's base mesh also retires its old alternatives
        if (current != base || !base.visible) return current;

        Matrix4 localToView = view.multiply(world);
        double size = bounds.projectedSize(localToView, focalPixels);
        Model selected = base;

        for (Level level : levels) {
            if (size >= level.belowPixels()) break;
            selected = level.model();
        }

        return selected;
    }

}

