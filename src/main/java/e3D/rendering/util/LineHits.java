package e3D.rendering.util;

import java.util.List;

import e3D.entity.Entity;

/** Visible line pixels belonging to one completed frame. */
public record LineHits(int width, int height, List<Hit> hits) {

    public record Hit(int x, int y, float depth, Entity entity) {}

    public LineHits {
        hits = List.copyOf(hits);
    }

    /**
     * Searches visible line samples using the viewport dimensions to account for
     * the scale between the rendered image and the mouse coordinate system.
     */
    public Entity pick(int x, int y, int viewportWidth, int viewportHeight, double tolerance) {
        // screen coordinates refer to the scaled Swing image
        if (viewportWidth <= 0 || viewportHeight <= 0 || tolerance < 0) return null;

        double scaleX = (double) viewportWidth / width;
        double scaleY = (double) viewportHeight / height;
        double best = tolerance * tolerance;
        float depth = Float.POSITIVE_INFINITY;
        Entity result = null;

        for (Hit hit : hits) {
            double dx = (hit.x + .5) * scaleX - (x + .5);
            double dy = (hit.y + .5) * scaleY - (y + .5);
            double distance = dx * dx + dy * dy;
            if (distance > best || (distance == best && hit.depth >= depth)) continue;

            best = distance;
            depth = hit.depth;
            result = hit.entity;
        }

        return result;
    }

}
