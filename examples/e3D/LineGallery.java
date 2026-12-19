package e3D;

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import e3D.entity.Entity;
import e3D.rendering.PerspectiveRenderer;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Line3D;

/** Render the stroke examples into a PNG without opening a window. */
public final class LineGallery {

    //===============
    // Static Fields
    //===============

    private static final int WIDTH = 800;
    private static final int HEIGHT = 480;
    private static final Color BLUE = new Color(94, 205, 255);
    private static final Color GOLD = new Color(255, 191, 90);

    //================
    // Static Methods
    //================

    public static void main(String[] args) throws Exception {
        List<Entity> paths = new ArrayList<>();
        String[] labels = {
            "Round", "Butt", "Square", "Round join", "Bevel join", "Miter join",
            "Outline + arrows", "Gradient + taper", "Custom pattern", "World width"
        };

        for (int i = 0; i < labels.length; i++) {
            Line3D line = sample(i);
            paths.add(new Entity(labels[i], line));
        }

        var renderer = new PerspectiveRenderer(WIDTH, HEIGHT);
        renderer.setFOV(90);
        var scene = new Scene(new Camera(), paths);
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        renderer.render(scene, image, WIDTH, HEIGHT, true, true, null);

        var graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setFont(new Font("SansSerif", Font.BOLD, 16));
        graphics.setColor(Color.WHITE);
        for (int i = 0; i < labels.length; i++) {
            graphics.drawString(labels[i], 24, 30 + i * 48);
        }

        graphics.dispose();
        ImageIO.write(image, "png", new File(args[0]));
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static Line3D sample(int index) {
        var line = new Line3D(BLUE);
        line.antiAlias = true;
        line.lineWidth = 12;
        int y = 216 - index * 48;
        line.addPoint(-190, y, -240);

        if (index < 3) {
            line.cap = Line3D.Cap.values()[index];
            line.style = Line3D.Style.DASHED;
            line.dashLength = 44;
            line.gapLength = 20;
        }
        else if (index < 6) {
            line.join = Line3D.Join.values()[index - 3];
            line.addPoint(35, y, -240);
            line.addPoint(60, y + 14, -240);
            line.addPoint(80, y - 12, -240);
            line.addPoint(105, y, -240);
        }
        else if (index == 6) {
            line.lineWidth = 6;
            line.startArrow = true;
            line.endArrow = true;
            line.arrowWidth = 22;
            line.arrowLength = 32;
            line.outlineColor = GOLD;
            line.outlineWidth = 2;
        }
        else if (index == 7) {
            line.lineWidth = 22;
            line.endWidth = 1;
            line.endColor = GOLD;
        }
        else if (index == 8) {
            line.lineWidth = 7;
            line.setPattern(36, 10, 0, 10, 0, 10, 12, 16);
        }
        else {
            line.worldWidth = 20;
            line.addPoint(1800, y * 5, -1200);
            return line;
        }

        line.addPoint(360, y, -240);
        return line;
    }

}

