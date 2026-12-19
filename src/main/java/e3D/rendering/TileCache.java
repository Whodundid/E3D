package e3D.rendering;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Workers share decoded pixels. Only the render thread loads or evicts tiles. */
final class TileCache {

    //===============
    // Static Fields
    //===============

    /** Distinguishes an ordered read request from a budget-limited fallback. */
    static final int[] REQUEST = new int[0];

    //==============================
    // Static Classes/Enums/Records
    //==============================

    static final class Tile {

        //========
        // Fields
        //========

        int[] pixels;
        volatile boolean used;
        boolean background;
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
    private volatile boolean pending;
    private boolean sampling;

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

    // the render thread changes this flag only outside fork/join intervals
    void setParallelSampling(boolean enabled) { sampling = enabled; }

    /**
     * The grid itself stays read-only during a parallel pass. First use of an
     * already decoded tile registers it for retention. A cold tile pauses the
     * stripe only if this frame can still load it.
     */
    int[] sample(Tile[] grid, int index, TiledTexture.Source source, int level, int column, int row) {
        Tile tile = grid[index];
        if (tile != null && tile.used) return tile.pixels;

        if (sampling) {
            if (tile != null && tile.failed) return null;
            if (tile != null && tile.pixels != null) return retain(tile);
            if (remaining > 0 && resident.size() < capacity) return REQUEST;

            // no remaining reads can change this result before the frame ends
            if (!pending) pending = true;
            return null;
        }

        if (tile == null) {
            tile = new Tile();
            grid[index] = tile;
        }
        return fetch(tile, source, level, column, row);
    }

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
    private int[] fetch(Tile tile, TiledTexture.Source source, int level, int column, int row) {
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

    private synchronized int[] retain(Tile tile) {
        // different rows can reach the same tile for the first time concurrently
        if (!tile.used) {
            touched.add(tile);
            needed++;
            tile.used = true;
        }
        return tile.pixels;
    }

    /** Record only tiles sampled by the first mesh, before any foreground requests. */
    void captureBackground() {
        for (Tile tile : resident) tile.background = tile.used;
    }

    /**
     * Drops pixels untouched by this frame. At capacity, another identical frame
     * cannot improve coverage, so stop requesting refinements.
     */
    void finish(boolean backgroundReady) {
        // cached pixels skip sampling. keep their tiles warm for the next pan,
        // but release them if foreground requests need room in the bounded cache.
        boolean keepBackground = backgroundReady && !(pending && resident.size() >= capacity);
        resident.removeIf(tile -> {
            if (tile.used || (keepBackground && tile.background)) return false;
            tile.background = false;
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
