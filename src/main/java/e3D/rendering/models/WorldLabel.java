package e3D.rendering.models;

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.util.Objects;

import e3D.math.Vector3;

/**
 * Camera-facing text anchored at the entity origin. The entity hierarchy places
 * the anchor in the world. Font size, padding and offsets use viewport pixels.
 * Layout happens once per text change, independent of camera movement.
 */
public final class WorldLabel extends Particles {

    //===============
    // Static Fields
    //===============

    private static final Font DEFAULT_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 16);
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);

    //==============================
    // Static Classes/Enums/Records
    //==============================

    /** The side of the projected anchor occupied by the label. */
    public enum Placement {
        CENTER,
        ABOVE,
        BELOW,
        LEFT,
        RIGHT

        ;

    }

    private record Style(Font font, Color foreground, Color background, int padding) {}

    //========
    // Fields
    //========

    private final String text;
    private Style style;
    private Placement placement = Placement.CENTER;
    private int offsetX;
    private int offsetY;

    //==============
    // Constructors
    //==============

    public WorldLabel(String text) { this(text, DEFAULT_FONT, Color.WHITE); }
    public WorldLabel(String text, Color foreground) { this(text, DEFAULT_FONT, foreground); }
    public WorldLabel(String text, Font font, Color foreground) { this(text, font, foreground, null, 2); }

    /** A null background leaves gaps between glyphs transparent and unpickable. */
    public WorldLabel(String text, Font font, Color foreground, Color background, int padding) {
        this(text, new Style(font, foreground, background, padding));
    }

    private WorldLabel(String text, Style style) {
        this(text, style, rasterize(text, style));
    }

    private WorldLabel(String text, Style style, BufferedImage image) {
        super(Shape.RECTANGLE, image.getWidth(), image.getHeight(), Color.WHITE, new Vector3());
        this.text = text;
        this.style = style;
        texture = image;
    }

    //===========
    // Overrides
    //===========

    @Override
    public WorldLabel copy() {
        WorldLabel copy = new WorldLabel(text, style, texture);
        copyLabelSettings(copy);
        return copy;
    }

    @Override
    public void setColor(Color foreground) {
        Style next = new Style(style.font, foreground, style.background, style.padding);
        texture = rasterize(text, next);
        style = next;
    }

    //=========
    // Methods
    //=========

    /**
     * Returns a replacement with a newly measured texture. Assign it to the
     * live entity so an in-flight frame can finish reading the previous model.
     */
    public WorldLabel withText(String value) {
        if (text.equals(value)) return this;

        WorldLabel replacement = new WorldLabel(value, style);
        copyLabelSettings(replacement);
        return replacement;
    }

    //==================
    // Internal Methods
    //==================

    private void copyLabelSettings(WorldLabel target) {
        // the base model copies its texture too. keep the new text's own raster
        BufferedImage image = target.texture;
        copySettingsTo(target);
        target.texture = image;
        target.placement = placement;
        target.offsetX = offsetX;
        target.offsetY = offsetY;
    }

    //=========
    // Getters
    //=========

    public String getText() { return text; }
    public Font getFont() { return style.font; }
    public Color getForeground() { return style.foreground; }
    public Color getBackground() { return style.background; }
    public int getPadding() { return style.padding; }
    public Placement getPlacement() { return placement; }
    public int getOffsetX() { return offsetX; }
    public int getOffsetY() { return offsetY; }

    //=========
    // Setters
    //=========

    public void setPlacement(Placement val) { placement = Objects.requireNonNull(val); }

    public void setOffset(int x, int y) {
        offsetX = x;
        offsetY = y;
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static BufferedImage rasterize(String text, Style style) {
        Objects.requireNonNull(style.font, "font");
        Objects.requireNonNull(style.foreground, "foreground");
        if (style.padding < 0) throw new IllegalArgumentException("Negative label padding");

        // keep blank lines and measure glyph overhangs, including italic bearings
        String[] lines = text.split("\\R", -1);
        TextLayout[] layouts = new TextLayout[lines.length];
        var metrics = style.font.getLineMetrics("Ag", CONTEXT);
        int step = (int) Math.ceil(metrics.getHeight());
        int left = 0;
        int right = 1;
        int top = -(int) Math.ceil(metrics.getAscent());
        int bottom = (int) Math.ceil(metrics.getDescent());

        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isEmpty()) continue;

            TextLayout layout = new TextLayout(lines[i], style.font, CONTEXT);
            layouts[i] = layout;
            var ink = layout.getPixelBounds(CONTEXT, 0, 0);
            left = Math.min(left, ink.x);
            right = Math.max(right, Math.max(ink.x + ink.width, (int) Math.ceil(layout.getAdvance())));
            top = Math.min(top, ink.y);
            bottom = Math.max(bottom, ink.y + ink.height);
        }

        int border = Math.multiplyExact(2, style.padding);
        int width = Math.addExact(right - left, border);
        int rows = Math.multiplyExact(lines.length - 1, step);
        int height = Math.addExact(Math.addExact(bottom - top, rows), border);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            if (style.background != null) {
                graphics.setColor(style.background);
                graphics.fillRect(0, 0, width, height);
            }

            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            graphics.setColor(style.foreground);
            int baseline = style.padding - top;
            for (int i = 0; i < layouts.length; i++) {
                if (layouts[i] != null) layouts[i].draw(graphics, style.padding - left, baseline + i * step);
            }
        }
        finally {
            graphics.dispose();
        }

        return image;
    }

}

