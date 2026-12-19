package e3D.interaction;

import java.util.Arrays;

import e3D.entity.Entity;

/** Reusable picking buffer. Keep this paired with its rendered image until both leave the display. */
public final class EntityHits {

    //========
    // Fields
    //========

    private int width;
    private int height;
    private Entity[] owners = new Entity[0];

    //=========
    // Methods
    //=========

    /**
     * Maps a viewport location into the displayed frame and looks for a nearby
     * owner. The sizes can differ when the render resolution is capped. A hit
     * belongs to the displayed snapshot, which may lag the live simulation.
     */
    public Entity pick(int x, int y, int viewportWidth, int viewportHeight, double tolerance) {
        boolean outside = x < 0 || y < 0 || x >= viewportWidth || y >= viewportHeight;

        // no displayed pixel exists before the first render or outside the panel
        if (outside || owners.length == 0 || !(tolerance >= 0)) return null;

        double scaleX = (double) width / viewportWidth;
        double scaleY = (double) height / viewportHeight;
        double centerX = (x + .5) * scaleX;
        double centerY = (y + .5) * scaleY;
        int column = (int) centerX;
        int row = (int) centerY;
        Entity direct = owners[row * width + column];

        // an exact hit always takes precedence over a nearby marker
        if (direct != null || tolerance == 0) return direct;

        int left = Math.max(0, (int) Math.floor(centerX - tolerance * scaleX));
        int right = Math.min(width - 1, (int) Math.floor(centerX + tolerance * scaleX));
        int top = Math.max(0, (int) Math.floor(centerY - tolerance * scaleY));
        int bottom = Math.min(height - 1, (int) Math.floor(centerY + tolerance * scaleY));

        double best = tolerance * tolerance;
        Entity nearest = null;
        for (int i = top; i <= bottom; i++) {
            for (int j = left; j <= right; j++) {
                Entity candidate = owners[i * width + j];
                if (candidate == null) continue;

                double dx = (j + .5 - centerX) / scaleX;
                double dy = (i + .5 - centerY) / scaleY;
                double distance = dx * dx + dy * dy;
                if (distance > best) continue;

                best = distance;
                nearest = candidate;
            }
        }

        return nearest;
    }

    //==================
    // Internal Methods
    //==================

    public void begin(int width, int height) {
        this.width = width;
        this.height = height;

        int size = width * height;
        if (owners.length != size) owners = new Entity[size];
        else Arrays.fill(owners, null);
    }

    public void mark(int index, Entity owner) { owners[index] = owner; }

    public void restoreSurface(float[] depth, Entity owner) {
        if (owner == null) return;

        for (int i = 0; i < owners.length; i++) {
            if (depth[i] < Float.POSITIVE_INFINITY) owners[i] = owner;
        }
    }

}
