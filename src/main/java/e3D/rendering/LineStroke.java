package e3D.rendering;

import e3D.rendering.models.Line3D;
import e3D.rendering.models.Line3D.Cap;
import e3D.rendering.models.Line3D.Join;

/** Screen-space stroke coverage with interpolated depth, path position and width. */
final class LineStroke {

    //========
    // Fields
    //========

    private final LineLayer lines;
    private final Line3D model;
    private final int width;
    private final int height;
    private final double scale;
    private final double focal;
    private final double outline;
    private final int border;
    private final int firstColor;
    private final int lastColor;
    private double previousX;
    private double previousY;
    private boolean connected;

    //==============
    // Constructors
    //==============

    LineStroke(LineLayer lines, Line3D model, int width, int height, double scale, double focal) {
        this.lines = lines;
        this.model = model;
        this.width = width;
        this.height = height;
        this.scale = scale;
        this.focal = focal;

        outline = (model.outlineColor == null) ? 0 : Math.max(0, model.outlineWidth * scale);
        border = (outline > 0) ? model.outlineColor.getRGB() : 0;
        firstColor = (model.color == null) ? -1 : model.color.getRGB();
        lastColor = (model.endColor == null) ? firstColor : model.endColor.getRGB();
    }

    //=========
    // Methods
    //=========

    void reset() { connected = false; }

    double margin(double[] first, double[] last) {
        double radius = Math.max(radius(first[3], first[4]), radius(last[3], last[4]));
        double limit = (model.join == Join.MITER) ? Math.max(2, model.miterLimit) : 2;
        return radius * limit + outline + 2;
    }

    void mark(double[] first, double[] last, boolean openStart, boolean openEnd) {
        double horizontal = last[0] - first[0];
        double vertical = last[1] - first[1];
        double length = Math.hypot(horizontal, vertical);
        if (!(length > 0)) return;

        double x = horizontal / length;
        double y = vertical / length;
        boolean join = openStart && connected;
        if (join) join(first, x, y);

        segment(first, last, length, x, y, join, openEnd);

        connected = openEnd;
        previousX = x;
        previousY = y;
    }

    void dot(double[] center) {
        double radius = radius(center[3], center[4]);
        double x = center[0];
        double y = center[1];
        if (!model.antiAlias && radius < .707107) {
            x = Math.round(x);
            y = Math.round(y);
        }

        double margin = radius + outline + 1;
        int color = color(center[3], center[4]);
        int right = Math.min(width - 1, (int) Math.ceil(x + margin));
        int bottom = Math.min(height - 1, (int) Math.ceil(y + margin));

        for (int row = Math.max(0, (int) (y - margin)); row <= bottom; row++) {
            for (int column = Math.max(0, (int) (x - margin)); column <= right; column++) {
                double inside = radius - Math.hypot(column - x, row - y);
                paint(column, row, center[2], inside, color);
            }
        }
    }

    void arrow(double[] tip, double[] other) {
        double horizontal = other[0] - tip[0];
        double vertical = other[1] - tip[1];
        double length = Math.hypot(horizontal, vertical);
        if (!(length > 0 && model.arrowLength > 0 && model.arrowWidth > 0)) return;

        double x = horizontal / length;
        double y = vertical / length;
        double half = model.arrowWidth * scale * .5;
        double baseX = tip[0] + x * model.arrowLength * scale;
        double baseY = tip[1] + y * model.arrowLength * scale;

        polygon(tip, false, new double[] {
            tip[0], tip[1],
            baseX - y * half, baseY + x * half,
            baseX + y * half, baseY - x * half
        });
    }

    //==================
    // Internal Methods
    //==================

    private void segment(
        double[] first,
        double[] last,
        double length,
        double horizontal,
        double vertical,
        boolean joinStart,
        boolean joinEnd
    ){
        // hide the shaft inside each arrow so its corners cannot protrude through the tip
        boolean arrows = model.arrowWidth > 0 && model.arrowLength > 0;
        boolean head = arrows && model.startArrow && first[4] == 0;
        boolean tail = arrows && model.endArrow && last[4] == last[3];
        Cap start = (joinStart || head) ? Cap.BUTT : model.cap;
        Cap end = (joinEnd || tail) ? Cap.BUTT : model.cap;
        double inset = model.arrowLength * scale * .85;
        // adjoining strips share a pixel of coverage at their internal cut
        double overlap = (model.antiAlias) ? .5 : 0;
        double startInset = (joinStart) ? -overlap : 0;
        double endInset = (joinEnd) ? -overlap : 0;
        if (head) startInset = inset;
        if (tail) endInset = inset;

        // limit the scan to a narrow band along the dominant axis
        boolean upright = Math.abs(vertical) > Math.abs(horizontal);
        int major = (upright) ? 1 : 0;
        int minor = 1 - major;
        int rows = (upright) ? width : height;
        int columns = (upright) ? height : width;
        double along = last[major] - first[major];
        double across = last[minor] - first[minor];
        double largest = Math.max(radius(first[3], first[4]), radius(last[3], last[4]));
        double margin = (largest + outline + 1) * Math.sqrt(2);
        int low = Math.max(0, (int) (Math.min(first[major], last[major]) - margin));
        int high = Math.min(columns - 1, (int) Math.ceil(Math.max(first[major], last[major]) + margin));

        for (int i = low; i <= high; i++) {
            double center = first[minor] + across * clamp((i - first[major]) / along);
            int top = Math.max(0, (int) (center - margin));
            int bottom = Math.min(rows - 1, (int) Math.ceil(center + margin));

            for (int j = top; j <= bottom; j++) {
                int x = (upright) ? j : i;
                int y = (upright) ? i : j;
                double offsetX = x - first[0];
                double offsetY = y - first[1];
                double distance = offsetX * horizontal + offsetY * vertical;
                double lateral = Math.abs(offsetX * vertical - offsetY * horizontal);
                double fraction = clamp(distance / length);

                double inverse = mix(first[3], last[3], fraction);
                double position = mix(first[4], last[4], fraction);
                double radius = radius(inverse, position);
                double inside = radius - lateral;

                if (start != Cap.ROUND || distance < 0) {
                    inside = Math.min(inside, cap(start, distance - startInset, lateral, radius));
                }
                if (end != Cap.ROUND || distance > length) {
                    inside = Math.min(inside, cap(end, length - distance - endInset, lateral, radius));
                }

                if (inside < -outline - .5) continue;
                double depth = mix(first[2], last[2], fraction);
                paint(x, y, depth, inside, color(inverse, position));
            }
        }
    }

    private void join(double[] point, double x, double y) {
        if (model.join == Join.ROUND) {
            dot(point);
            return;
        }

        double turn = previousX * y - previousY * x;
        if (Math.abs(turn) < 1e-8) return;

        // the two exterior normals meet on the angle bisector
        double radius = radius(point[3], point[4]);
        double side = Math.copySign(radius, turn);
        double firstX = previousY * side;
        double firstY = -previousX * side;
        double lastX = y * side;
        double lastY = -x * side;
        double divisor = 1 + previousX * x + previousY * y;
        double centerX = point[0];
        double centerY = point[1];

        if (model.join == Join.MITER && divisor > 0 && Math.sqrt(2 / divisor) <= model.miterLimit) {
            polygon(point, true, new double[] {
                centerX, centerY,
                centerX + firstX, centerY + firstY,
                centerX + (firstX + lastX) / divisor, centerY + (firstY + lastY) / divisor,
                centerX + lastX, centerY + lastY
            });
            return;
        }

        polygon(point, true, new double[] {
            centerX, centerY,
            centerX + firstX, centerY + firstY,
            centerX + lastX, centerY + lastY
        });
    }

    /** Convex joins and arrowheads use inward edge distances in screen pixels. */
    private void polygon(double[] point, boolean join, double[] vertices) {
        double left = width;
        double right = 0;
        double top = height;
        double bottom = 0;
        double area = 0;
        double[] normals = new double[vertices.length];

        for (int i = 0; i < vertices.length; i += 2) {
            int next = (i + 2) % vertices.length;
            double x = vertices[i];
            double y = vertices[i + 1];
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);

            double horizontal = vertices[next] - x;
            double vertical = vertices[next + 1] - y;
            double length = Math.hypot(horizontal, vertical);
            if (!(length > 0)) return;

            normals[i] = -vertical / length;
            normals[i + 1] = horizontal / length;
            area += x * vertical - y * horizontal;
        }

        if (area == 0) return;

        double sign = Math.signum(area);
        double margin = outline + 1;
        int color = color(point[3], point[4]);
        int lastRow = Math.min(height - 1, (int) Math.ceil(bottom + margin));
        int lastColumn = Math.min(width - 1, (int) Math.ceil(right + margin));

        for (int y = Math.max(0, (int) (top - margin)); y <= lastRow; y++) {
            for (int x = Math.max(0, (int) (left - margin)); x <= lastColumn; x++) {
                double inside = Double.POSITIVE_INFINITY;
                for (int i = 0; i < vertices.length; i += 2) {
                    double horizontal = (x - vertices[i]) * normals[i];
                    double vertical = (y - vertices[i + 1]) * normals[i + 1];
                    // interior edges overlap the adjoining segments to avoid a translucent seam
                    double edge = sign * (horizontal + vertical);
                    boolean interior = join && (i == 0 || i == vertices.length - 2);
                    if (interior && model.antiAlias) edge += .75;
                    inside = Math.min(inside, edge);
                }

                paint(x, y, point[2], inside, color);
            }
        }
    }

    private void paint(int x, int y, double depth, double inside, int color) {
        double outer = coverage(inside + outline);
        if (outer <= 0) return;

        double fill = coverage(inside);
        int source = (fill == outer) ? color : blend(border, color, fill / outer);
        int alpha = (int) Math.round((source >>> 24) * outer * clamp(model.opacity));
        if (alpha <= 0) return;

        // prefer interior ink over overlapping outlines at a join
        int pixel = (alpha << 24) | (source & 0xffffff);
        lines.paint(x, y, depth, pixel, (float) (fill + outer));
    }

    //=========================
    // Internal Helper Methods
    //=========================

    private double coverage(double inside) {
        if (model.antiAlias) return clamp(inside + .5);

        return (inside >= 0) ? 1 : 0;
    }

    private double radius(double inverse, double position) {
        boolean world = model.worldWidth > 0;
        double start = (world) ? model.worldWidth : model.lineWidth;
        double end = (model.endWidth < 0) ? start : model.endWidth;
        double diameter = mix(start, end, clamp(position / inverse));
        double factor = (world) ? focal * inverse : scale;

        return .5 * diameter * factor;
    }

    private int color(double inverse, double position) {
        if (firstColor == lastColor) return firstColor;

        return blend(firstColor, lastColor, clamp(position / inverse));
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static double cap(Cap cap, double distance, double lateral, double radius) {
        return switch (cap) {
            case BUTT -> distance;
            case SQUARE -> distance + radius;
            case ROUND -> radius - Math.hypot(distance, lateral);
        };
    }

    private static int blend(int first, int last, double fraction) {
        int result = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int start = (first >>> shift) & 255;
            int end = (last >>> shift) & 255;
            result |= (int) Math.round(mix(start, end, fraction)) << shift;
        }

        return result;
    }

    private static double mix(double first, double last, double fraction) {
        return first + (last - first) * fraction;
    }

    private static double clamp(double value) { return Math.max(0, Math.min(1, value)); }

}

