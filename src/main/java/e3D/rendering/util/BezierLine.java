package e3D.rendering.util;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

/** Arbitrary-degree Bezier curve evaluated with de Casteljau, using standard Java points. */
public class BezierLine {

    //========
    // Fields
    //========

    private final List<Point2D.Double> points = new ArrayList<>();
    private int startX;
    private int startY;
    private int stepDotSize = 2;
    private float lineWidth = 1;
    private Color stepDotColor;
    private boolean drawLine = true;
    private boolean drawControlPoints;
    private boolean drawControlPointCoordinates;
    private boolean drawStepDots;

    //==============
    // Constructors
    //==============

    public BezierLine(Point2D.Double... points) { this(0, 0, points); }
    public BezierLine(int x, int y) { this(x, y, new Point2D.Double[0]); }
    public BezierLine(int x, int y, Point2D.Double... points) {
        startX = x;
        startY = y;
        if (points != null) for (var p : points)
            addPoint(p);
    }

    //=========
    // Methods
    //=========

    public void addPoint(double x, double y) { points.add(new Point2D.Double(x, y)); }
    public void addPoint(Point2D.Double p) { addPoint(p.x, p.y); }

    public List<Point2D.Double> generateCurvePoints() { return generateCurvePoints(20); }
    /**
     * Evaluates the curve by repeatedly interpolating adjacent control points at
     * the same fraction t until one point remains. Equal steps in t generally
     * produce unequal distances along a curved path.
     */
    public List<Point2D.Double> generateCurvePoints(int steps) {
        if (steps < 1) throw new IllegalArgumentException("Positive step count required");

        List<Point2D.Double> result = new ArrayList<>();
        if (points.isEmpty()) return result;

        for (int i = 0; i <= steps; i++) {
            List<Point2D.Double> temp = getPoints();
            double t = (double) i / steps;

            for (int n = temp.size() - 1; n > 0; n--)
                for (int j = 0; j < n; j++) {
                    var a = temp.get(j);
                    var b = temp.get(j + 1);
                    a.setLocation(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t);
                }

            var p = temp.get(0);
            result.add(new Point2D.Double(p.x + startX, p.y + startY));
        }

        return result;
    }

    public void draw(Graphics2D g) { draw(g, 20); }
    public void draw(Graphics2D graphics, int steps) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setStroke(new BasicStroke(lineWidth));

        List<Point2D.Double> curve = generateCurvePoints(steps);

        if (drawLine && !curve.isEmpty()) {
            Path2D path = new Path2D.Double();
            path.moveTo(curve.get(0).x, curve.get(0).y);

            for (int i = 1; i < curve.size(); i++)
                path.lineTo(curve.get(i).x, curve.get(i).y);

            g.draw(path);
        }

        if (drawStepDots) {
            if (stepDotColor != null) g.setColor(stepDotColor);

            for (var p : curve)
                g.fillOval((int) p.x, (int) p.y, stepDotSize, stepDotSize);
        }

        for (var p : points) {
            if (drawControlPoints) g.fillOval((int) p.x + startX - 2, (int) p.y + startY - 2, 4, 4);
            if (drawControlPointCoordinates) g.drawString(p.toString(), (int) p.x + startX, (int) p.y + startY);
        }

        g.dispose();
    }

    public boolean areControlPointsDrawn() { return drawControlPoints; }
    public boolean areControlPointCoordinatesDrawn() { return drawControlPointCoordinates; }
    public boolean areStepDotsDrawn() { return drawStepDots; }

    //=========
    // Getters
    //=========

    public Point2D.Double getStartPos() { return new Point2D.Double(startX, startY); }

    public List<Point2D.Double> getPoints() {
        List<Point2D.Double> out = new ArrayList<>();

        for (var p : points)
            out.add(new Point2D.Double(p.x, p.y));

        return out;
    }

    public float getLineWidth() { return lineWidth; }
    public boolean isLineDrawn() { return drawLine; }
    public int getStepDotSize() { return stepDotSize; }
    public Color getStepDotColor() { return stepDotColor; }

    //=========
    // Setters
    //=========

    public void setDrawControlPoints(boolean v) { drawControlPoints = v; }
    public void setDrawControlPointCoordinates(boolean v) { drawControlPointCoordinates = v; }
    public void setDrawStepDots(boolean v) { drawStepDots = v; }

    public void setLineWidth(float width) {
        if (!(width > 0)) throw new IllegalArgumentException();

        lineWidth = width;
    }

    public void setLineDrawn(boolean v) { drawLine = v; }
    public void setStepDotSize(int size) { stepDotSize = Math.max(1, size); }
    public void setStepDotColor(Color color) { stepDotColor = color; }

}
