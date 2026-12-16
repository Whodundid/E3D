package e3D.rendering;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Per-renderer cache. Only the rasterizer thread touches the tile arrays. */
final class TileCache {

    //==============================
    // Static Classes/Enums/Records
    //==============================

    static final class Tile {

        //========
        // Fields
        //========

        int[] pixels;
        boolean used;
        boolean failed;

    }

    //========
    // Fields
    //========

    private final List<Tile> resident = new ArrayList<>();
    private final List<Tile> touched = new ArrayList<>();
    private final int capacity;
    private int remaining;
    private int needed;
    private boolean pending;

    //==============
    // Constructors
    //==============

    TileCache() {
        long budget = Math.min(32L << 20, Runtime.getRuntime().maxMemory() / 12);
        capacity = (int) Math.max(1, budget / (4 * TiledTexture.STRIDE * TiledTexture.STRIDE));
    }

    //=========
    // Methods
    //=========

    void begin(int loadLimit) {
        remaining = loadLimit;
        needed = 0;
        pending = false;
        for (Tile tile : touched) tile.used = false;
        touched.clear();
    }

    /**
     * Touches a tile at most once per frame. The load budget bounds new reads and
     * the capacity bounds resident storage. A null result tells the sampler to
     * try a coarser level. Pending work can trigger another frame without input.
     */
    int[] fetch(Tile tile, TiledTexture.Source source, int level, int column, int row) {
        if (tile.used || tile.failed) return tile.pixels;
        tile.used = true;
        touched.add(tile);

        if (tile.pixels != null) {
            needed++;
            return tile.pixels;
        }

        // leave excess coverage at a coarser resolution without endless refreshes
        if (needed >= capacity) return null;
        if (remaining == 0 || resident.size() >= capacity) {
            pending = true;
            return null;
        }

        remaining--;
        try {
            tile.pixels = source.read(level, column, row);
            resident.add(tile);
            needed++;
        }
        catch (IOException failure) {
            tile.failed = true;
            System.err.println(failure.getMessage());
        }
        return tile.pixels;
    }

    /**
     * Drops pixels untouched by this frame. At capacity, another identical frame
     * cannot improve coverage, so stop requesting refinements.
     */
    void finish() {
        resident.removeIf(tile -> {
            if (tile.used) return false;
            tile.pixels = null;
            return true;
        });
        if (needed >= capacity) pending = false;
    }

    //=========
    // Getters
    //=========

    int size() { return resident.size(); }
    boolean isPending() { return pending; }

}
