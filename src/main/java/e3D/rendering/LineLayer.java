package e3D.rendering;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import e3D.entity.Entity;
import e3D.interaction.EntityHits;
import e3D.interaction.LineHits;
import e3D.rendering.models.Line3D;

/** Screen-space coverage of clipped lines and their original vertices. Owned by one render worker. */
public final class LineLayer {

    //==============================
    // Static Classes/Enums/Records
    //==============================

    private record Sample(int index, float depth, int color, Entity owner, float coverage) {}

    //========
    // Fields
    //========

    private final List<Sample> samples = new ArrayList<>();
    private final List<Sample> lowerLines = new ArrayList<>();
    private int[] slots = new int[0];
    private int width;
    private int height;
    private int start;
    private int cursor;
    private int drawnSamples;
    private int color;
    private double opacity;
    private boolean smooth;
    private Entity owner;

    //=========
    // Methods
    //=========

    public void begin(int width, int height) {
        this.width = width;
        this.height = height;
        lowerLines.clear();
        samples.clear();
        cursor = 0;
        drawnSamples = 0;
    }

    /** Carry visible line hits forward before the renderer clears this order's depth. */
    public void nextPass(float[] depth) {
        discardCoveredLines(depth);
        for (int i = 0; i < drawnSamples; i++) {
            Sample sample = samples.get(i);
            if (sample.depth <= depth[sample.index]) lowerLines.add(sample);
        }

        samples.clear();
        cursor = 0;
        drawnSamples = 0;
    }

    public void beginStrip(Line3D model, Entity entity) {
        if (slots.length != width * height) slots = new int[width * height];

        owner = entity;
        color = (model.color == null) ? 0xffffffff : model.color.getRGB();
        opacity = (color >>> 24) * Math.max(0, Math.min(1, model.opacity));
        smooth = model.antiAlias;
        start = samples.size();
    }

    /**
     * Scans along the longer screen axis so that even a steep segment advances
     * at most one pixel across the other axis per step. For each nearby pixel,
     * the distance to the closest point on the segment determines coverage.
     */
    public void stroke(double[] first, double[] last, double diameter) {
        // scan across the shorter dimension at each step along the dominant axis
        boolean vertical = Math.abs(last[1] - first[1]) > Math.abs(last[0] - first[0]);
        int major = (vertical) ? 1 : 0;
        int minor = 1 - major;
        int length = (vertical) ? height : width;
        int breadth = (vertical) ? width : height;

        double radius = diameter * .5;
        double margin = radius + .5;
        double from = first[major];
        double to = last[major];
        double along = to - from;
        double across = last[minor] - first[minor];
        double squared = along * along + across * across;

        int low = Math.max(0, (int) Math.ceil(Math.min(from, to) - margin));
        int high = Math.min(length - 1, (int) Math.floor(Math.max(from, to) + margin));

        for (int i = low; i <= high; i++) {
            double offset = i - from;
            double progress = (along == 0) ? 0 : clamp(offset / along);
            double center = first[minor] + progress * across;
            int left = Math.max(0, (int) Math.ceil(center - margin * Math.sqrt(2)));
            int right = Math.min(breadth - 1, (int) Math.floor(center + margin * Math.sqrt(2)));

            for (int j = left; j <= right; j++) {
                double lateral = j - first[minor];
                // projecting the offset onto the segment gives a fraction of its length.
                // clamping to [0, 1] makes the nearest point an endpoint beyond either end.
                double dot = offset * along + lateral * across;
                double fraction = (squared == 0) ? 0 : clamp(dot / squared);
                double dx = offset - fraction * along;
                double dy = lateral - fraction * across;
                double distance = Math.sqrt(dx * dx + dy * dy);

                // a one-pixel ramp softens the boundary by scaling alpha with partial coverage
                double coverage = (smooth) ? clamp(margin - distance) : 1;
                if (!smooth && distance > radius) continue;

                int alpha = (int) Math.round(coverage * opacity);
                if (alpha <= 0) continue;

                int index = (vertical) ? i * width + j : j * width + i;
                float depth = (float) (first[2] + fraction * (last[2] - first[2]));
                int source = (alpha << 24) | (color & 0xffffff);
                recordSample(index, depth, source, (float) (2 * alpha / opacity));
            }
        }
    }

    void paint(int x, int y, double depth, int source, float coverage) {
        recordSample(y * width + x, (float) depth, source, coverage);
    }

    public void endStrip() {
        for (int i = start; i < samples.size(); i++) slots[samples.get(i).index] = 0;
        owner = null;
    }

    public void sort() {
        samples.sort(Comparator.comparingDouble(Sample::depth).reversed());
    }

    /**
     * Consumes sorted samples from far to near down to the supplied projected depth.
     * The cursor resumes after the next translucent primitive so a line can pass
     * partly in front of it and partly behind it.
     */
    public int compositeUntil(double limit, int[] pixels, float[] depth, boolean blend, EntityHits hits) {
        int drawn = 0;
        while (cursor < samples.size()) {
            Sample sample = samples.get(cursor);
            if (sample.depth < limit) break;

            cursor++;
            int index = sample.index;
            if (sample.depth >= depth[index]) continue;

            if (blend && (sample.color >>> 24) < 255) {
                pixels[index] = PerspectiveRenderer.blend(sample.color, pixels[index]);
            }
            else {
                pixels[index] = sample.color | 0xff000000;
                depth[index] = sample.depth;
            }

            // compact successful samples behind the cursor without allocating per-pixel hit records
            if (drawnSamples != cursor - 1) samples.set(drawnSamples, sample);
            drawnSamples++;
            if (hits != null) hits.mark(index, sample.owner);
            drawn++;
        }

        return drawn;
    }

    public LineHits snapshot(float[] depth) {
        List<LineHits.Hit> hits = new ArrayList<>();
        discardCoveredLines(depth);
        for (Sample sample : lowerLines) {
            int index = sample.index;
            hits.add(new LineHits.Hit(index % width, index / width, sample.depth, sample.owner));
        }

        for (int i = 0; i < drawnSamples; i++) {
            Sample sample = samples.get(i);
            int index = sample.index;
            if (sample.depth > depth[index]) continue;

            hits.add(new LineHits.Hit(index % width, index / width, sample.depth, sample.owner));
        }

        return new LineHits(width, height, hits);
    }

    //==================
    // Internal Methods
    //==================

    private void discardCoveredLines(float[] depth) {
        if (lowerLines.isEmpty()) return;

        // strips are complete. reuse their scratch slots to mark the top order's lines,
        // including blended strokes that leave the opaque depth buffer untouched.
        for (int i = 0; i < drawnSamples; i++) slots[samples.get(i).index] = 1;
        lowerLines.removeIf(sample -> slots[sample.index] != 0 || depth[sample.index] < Float.POSITIVE_INFINITY);
        for (int i = 0; i < drawnSamples; i++) slots[samples.get(i).index] = 0;
    }

    private void recordSample(int index, float depth, int source, float coverage) {
        int slot = slots[index] - 1;

        // merge overlapping caps and vertex dots so joins do not accumulate extra opacity
        if (slot >= 0) {
            Sample previous = samples.get(slot);
            if (previous.coverage > coverage) return;
            if (previous.coverage == coverage && previous.depth <= depth) return;

            samples.set(slot, new Sample(index, depth, source, owner, coverage));
            return;
        }

        samples.add(new Sample(index, depth, source, owner, coverage));
        slots[index] = samples.size();
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static double clamp(double value) { return Math.max(0, Math.min(1, value)); }

}
