package e3D.rendering;

/** Opaque RGB mip levels and the filter selected for the current rasterized triangle. */
final class MipMap {

    //===============
    // Static Fields
    //===============

    // a streamed texel is opaque, so this value cannot be a decoded color
    static final int REQUEST = 1;
    private static final int RED_BLUE = 0x00ff00ff;
    private static final int GREEN = 0x0000ff00;

    //==============================
    // Static Classes/Enums/Records
    //==============================

    private record Level(int width, int height, int[] pixels, Grid grid) {

        Level(int width, int height, int[] pixels) { this(width, height, pixels, null); }

        Level reduce() {
            int w = (width + 1) / 2;
            int h = (height + 1) / 2;
            int[] smaller = new int[w * h];

            for (int y = 0; y < h; y++) {
                int top = 2 * y * width;
                int bottom = Math.min(2 * y + 1, height - 1) * width;

                for (int x = 0; x < w; x++) {
                    int left = 2 * x;
                    int right = Math.min(left + 1, width - 1);
                    int first = mix(pixels[top + left], pixels[top + right], 128);
                    int second = mix(pixels[bottom + left], pixels[bottom + right], 128);
                    smaller[y * w + x] = mix(first, second, 128);
                }
            }

            return new Level(w, h, smaller);
        }

        int sample(double u, double v, boolean filtered) {
            if (!filtered) {
                int x = Math.min(width - 1, (int) (u * width));
                int y = Math.max(0, Math.min(height - 1, (int) (v * height)));
                if (grid == null) return pixels[y * width + x];

                int[] tile = grid.get(x, y);
                if (tile == TileCache.REQUEST) return REQUEST;
                if (tile == null) return 0;
                return tile[(y & TiledTexture.MASK) * TiledTexture.STRIDE + (x & TiledTexture.MASK)];
            }

            // wrap across the horizontal seam and clamp the vertical edges
            double x = u * width - .5;
            double y = Math.max(0, Math.min(height - 1, v * height - .5));
            int left = (int) Math.floor(x);
            int row = (int) y;
            int horizontal = (int) ((x - left) * 256);
            int vertical = (int) ((y - row) * 256);

            if (left < 0) left = width - 1;

            if (grid != null) {
                int[] tile = grid.get(left, row);
                if (tile == TileCache.REQUEST) return REQUEST;
                if (tile == null) return 0;

                int start = (row & TiledTexture.MASK) * TiledTexture.STRIDE + (left & TiledTexture.MASK);
                int next = start + TiledTexture.STRIDE;
                int upper = mix(tile[start], tile[start + 1], horizontal);
                int lower = mix(tile[next], tile[next + 1], horizontal);
                return mix(upper, lower, vertical);
            }

            int right = (left + 1 == width) ? 0 : left + 1;
            int top = row * width;
            int bottom = Math.min(row + 1, height - 1) * width;
            int first = mix(pixels[top + left], pixels[top + right], horizontal);
            int second = mix(pixels[bottom + left], pixels[bottom + right], horizontal);
            return mix(first, second, vertical);
        }

    }

    private static final class Grid {

        //========
        // Fields
        //========

        private final TiledTexture.Source source;
        private final TileCache cache;
        private final int level;
        private final int columns;
        private final TileCache.Tile[] tiles;

        //==============
        // Constructors
        //==============

        Grid(TiledTexture.Source source, TileCache cache, int level, int width, int height) {
            this.source = source;
            this.cache = cache;
            this.level = level;
            columns = (width + TiledTexture.SIZE - 1) / TiledTexture.SIZE;
            int rows = (height + TiledTexture.SIZE - 1) / TiledTexture.SIZE;
            tiles = new TileCache.Tile[columns * rows];
        }

        //=========
        // Methods
        //=========

        int[] get(int x, int y) {
            // wrapped and clamped coordinates are nonnegative. the high bits select
            // a tile and the low bits locate the texel inside its padded rows.
            int column = x >>> TiledTexture.SIZE_BITS;
            int row = y >>> TiledTexture.SIZE_BITS;
            int index = row * columns + column;
            return cache.sample(tiles, index, source, level, column, row);
        }

    }

    //========
    // Fields
    //========

    private final Level[] levels;
    private int selected;
    private boolean filtered;
    private Level fine;
    private Level coarse;
    private int weight;

    //==============
    // Constructors
    //==============

    /** Shares texture levels but freezes one face's filter selection for queued sampling. */
    MipMap(MipMap selection) {
        levels = selection.levels;
        selected = selection.selected;
        filtered = selection.filtered;
        fine = selection.fine;
        coarse = selection.coarse;
        weight = selection.weight;
    }

    MipMap(int width, int height, int[] pixels, TiledTexture.Source source, TileCache cache) {
        int start = (source == null) ? 0 : source.levels();
        int largest = Math.max(width, height);
        int count = 1 + Integer.SIZE - Integer.numberOfLeadingZeros(largest - 1);
        levels = new Level[start + count];
        if (source != null) {
            int w = source.width();
            int h = source.height();
            for (int i = 0; i < start; i++) {
                levels[i] = new Level(w, h, null, new Grid(source, cache, i, w, h));
                w = (w + 1) / 2;
                h = (h + 1) / 2;
            }
        }
        levels[start] = new Level(width, height, pixels);

        for (int i = start + 1; i < levels.length; i++) levels[i] = levels[i - 1].reduce();
    }

    //=========
    // Methods
    //=========

    /**
     * Chooses detail once per triangle. A texel is one texture pixel. When one
     * screen pixel spans many texels, sampling a single one can shimmer as the
     * camera moves. Each coarser level averages a region twice as wide and high.
     */
    void select(double[] a, double[] b, double[] c, double inverseArea, boolean filtered) {
        this.filtered = filtered;
        // the projected vertices store 1/w, u/w and v/w. Differentiate the
        // perspective divide at the centroid to estimate texels per screen pixel.
        double sum = a[3] + b[3] + c[3];
        double u = (a[4] + b[4] + c[4]) / sum;
        double v = (a[5] + b[5] + c[5]) / sum;
        double scale = 3 * inverseArea / sum;
        // write u = U / Q where U = u/w and Q = 1/w. the quotient rule gives
        // du = (dU - u * dQ) / Q. the centroid has Q = sum / 3. the inverse area
        // converts changes along triangle edges to changes along screen x and y.
        double ub = (b[4] - a[4] - u * (b[3] - a[3])) * levels[0].width;
        double uc = (c[4] - a[4] - u * (c[3] - a[3])) * levels[0].width;
        double vb = (b[5] - a[5] - v * (b[3] - a[3])) * levels[0].height;
        double vc = (c[5] - a[5] - v * (c[3] - a[3])) * levels[0].height;

        double duDx = (ub * (c[1] - a[1]) - uc * (b[1] - a[1])) * scale;
        double dvDx = (vb * (c[1] - a[1]) - vc * (b[1] - a[1])) * scale;
        double duDy = (uc * (b[0] - a[0]) - ub * (c[0] - a[0])) * scale;
        double dvDy = (vc * (b[0] - a[0]) - vb * (c[0] - a[0])) * scale;
        // use the longer of the two one-pixel steps in texture space. the lengths
        // are squared, so half the base-two logarithm gives the number of halvings.
        // a four-texel step has squared length 16 and selects level 2.
        double footprint = Math.max(duDx * duDx + dvDx * dvDx, duDy * duDy + dvDy * dvDy);

        double lod = (footprint > 1) ? .5 * Math.log(footprint) / Math.log(2) : 0; // level of detail
        int index = Math.min(levels.length - 1, (int) lod);
        selected = index;
        fine = levels[index];
        coarse = levels[Math.min(levels.length - 1, index + 1)];
        weight = (fine == coarse) ? 0 : (int) ((lod - index) * 256);
    }

    /**
     * Wraps horizontally and samples the selected level. Filtering interpolates
     * between neighboring texels and then between levels to smooth zoom transitions.
     * When a tile is unavailable, coarser levels provide a temporary color.
     */
    int sample(double u, double v) {
        if (u < 0 || u >= 1) u -= Math.floor(u);
        int color = fine.sample(u, v, filtered);
        if (color == REQUEST) return REQUEST;
        if (color == 0) {
            // zero signals a deferred tile. The resident preview always terminates the search.
            for (int i = selected + 1; i < levels.length; i++) {
                color = levels[i].sample(u, v, filtered);
                if (color != 0) break;
            }
            return color;
        }
        if (!filtered) return color;
        if (weight == 0) return color;

        int lower = coarse.sample(u, v, true);
        if (lower == REQUEST) return REQUEST;
        return (lower == 0) ? color : mix(color, lower, weight);
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static int mix(int first, int second, int weight) {
        // eight fractional bits leave room to interpolate red and blue in parallel
        // interpolate the difference so each pair needs one multiplication
        int pair = ((second & RED_BLUE) - (first & RED_BLUE)) * weight + 0x00800080;
        int green = ((second & GREEN) - (first & GREEN)) * weight + 0x00008000;
        pair += (first & RED_BLUE) << 8;
        green += (first & GREEN) << 8;
        return 0xff000000 | ((pair >>> 8) & RED_BLUE) | ((green >>> 8) & GREEN);
    }

}
