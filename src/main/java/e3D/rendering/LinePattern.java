package e3D.rendering;

import e3D.rendering.models.Line3D;

/** Tracks projected distance along one depth-clipped run of a strip. */
final class LinePattern {

    //========
    // Fields
    //========

    private final LineStroke stroke;
    private final double[] lengths;
    private final double period;
    private final double initial;
    private final double[] start = new double[5];
    private final double[] end = new double[5];
    private double phase;

    //==============
    // Constructors
    //==============

    LinePattern(LineStroke stroke, Line3D model, double scale) {
        this.stroke = stroke;
        double dash = Math.max(1, model.dashLength);
        double gap = Math.max(0, model.gapLength);
        lengths = switch (model.style) {
            case DOTTED -> new double[] { 0, gap };
            case DASHED -> new double[] { dash, gap };
            case DASH_DOT -> new double[] { dash, gap, 0, gap };
            case CUSTOM -> model.getPattern();
            case SOLID -> new double[0];
        };

        // reserve room for cap extensions using the nominal screen width
        double total = 0;
        for (int i = 0; i < lengths.length; i += 2) {
            double before = extension(model, lengths[i]);
            double after = extension(model, lengths[(i + 2) % lengths.length]);
            lengths[i] *= scale;
            lengths[i + 1] = Math.max(1, (lengths[i + 1] + before + after) * scale);
            total += lengths[i] + lengths[i + 1];
        }

        if (!Double.isFinite(total)) {
            throw new IllegalArgumentException("Pattern is too large to project");
        }

        period = total;
        double offset = model.patternOffset * scale;
        initial = (Double.isFinite(offset) && period > 0) ? offset % period : 0;
        reset();
    }

    //=========
    // Methods
    //=========

    void reset() {
        stroke.reset();
        phase = (initial < 0) ? initial + period : initial;
    }

    void stroke(double[] first, double[] last, int width, int height) {
        double horizontal = last[0] - first[0];
        double vertical = last[1] - first[1];
        double length = Math.hypot(horizontal, vertical);

        // coincident points consume no projected distance
        if (!(length > 0) || !Double.isFinite(length)) return;

        if (lengths.length == 0) {
            stroke.mark(first, last, first[4] > 0, last[4] < last[3]);
            return;
        }

        double offset = phase;
        phase = (phase + length) % period;

        // skip whole repetitions outside the viewport without losing their phase
        boolean upright = Math.abs(vertical) > Math.abs(horizontal);
        double origin = (upright) ? first[1] : first[0];
        double extent = (upright) ? height : width;
        double direction = ((upright) ? vertical : horizontal) / length;
        double margin = stroke.margin(first, last);
        double nearEdge = (-margin - origin) / direction;
        double farEdge = (extent + margin - origin) / direction;
        double low = Math.max(0, Math.min(nearEdge, farEdge));
        double high = Math.min(length, Math.max(nearEdge, farEdge));
        if (low > high) return;

        double remainder = (low + offset) % period;
        double span = high - low;
        for (double cycle = -remainder; cycle <= span; cycle += period) {
            double mark = cycle;
            for (int i = 0; i < lengths.length; i += 2) {
                double stop = mark + lengths[i];
                if (stop >= 0 && mark <= span) {
                    double from = low + Math.max(0, mark);
                    double to = low + Math.min(span, stop);
                    interpolate(first, last, from / length, start);

                    if (lengths[i] == 0) {
                        stroke.dot(start);
                    }
                    else if (to > from) {
                        interpolate(first, last, to / length, end);
                        boolean openStart = mark < 0 && low == 0 && first[4] > 0;
                        boolean openEnd = stop > span && high == length && last[4] < last[3];
                        stroke.mark(start, end, openStart, openEnd);
                    }
                }

                mark = stop + lengths[i + 1];
            }
        }
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static double extension(Line3D model, double length) {
        if (length > 0 && model.cap == Line3D.Cap.BUTT) return 0;

        return model.lineWidth * .5;
    }

    private static void interpolate(double[] first, double[] last, double fraction, double[] out) {
        for (int i = 0; i < out.length; i++) {
            out[i] = first[i] + fraction * (last[i] - first[i]);
        }
    }

}

