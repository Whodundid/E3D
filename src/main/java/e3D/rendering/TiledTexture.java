package e3D.rendering;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

/** An opaque texture with a resident preview and independent classpath tiles. */
public final class TiledTexture extends BufferedImage {

    //===============
    // Static Fields
    //===============

    static final int SIZE_BITS = 7;
    static final int SIZE = 1 << SIZE_BITS;
    static final int MASK = SIZE - 1;
    static final int STRIDE = SIZE + 1;

    //==============================
    // Static Classes/Enums/Records
    //==============================

    record Source(Class<?> anchor, String root, int width, int height, int levels, int skip) {

        int[] read(int level, int column, int row) throws IOException {
            String path = root + "/" + filename(level + skip, column, row);
            var input = anchor.getResourceAsStream(path);
            if (input == null) throw new IOException("Missing texture tile " + path);

            byte[] data = new byte[STRIDE * STRIDE * 3];
            try (var stream = new DataInputStream(input)) {
                stream.readFully(data);
            }

            int[] pixels = new int[STRIDE * STRIDE];
            for (int i = 0; i < pixels.length; i++) {
                int offset = 3 * i;
                int red = data[offset] & 255;
                int green = data[offset + 1] & 255;
                int blue = data[offset + 2] & 255;
                pixels[i] = 0xff000000 | red << 16 | green << 8 | blue;
            }
            return pixels;
        }

    }

    //========
    // Fields
    //========

    final Source source;

    //==============
    // Constructors
    //==============

    private TiledTexture(BufferedImage preview, Source source) {
        super(preview.getColorModel(), preview.getRaster(), false, null);
        this.source = source;
    }

    //================
    // Static Methods
    //================

    /** Return null when this application has no packaged pyramid. */
    public static TiledTexture open(Class<?> anchor, String root) throws IOException {
        return open(anchor, root, Integer.MAX_VALUE);
    }

    public static TiledTexture open(Class<?> anchor, String root, int maximumDimension) throws IOException {
        if (maximumDimension < 1) throw new IllegalArgumentException("Positive dimension required");

        var input = anchor.getResourceAsStream(root + "/index");
        if (input == null) return null;

        try (var stream = new DataInputStream(input)) {
            int width = stream.readInt();
            int height = stream.readInt();
            int levels = stream.readInt();
            BufferedImage preview = ImageIO.read(stream);
            if (preview == null || levels < 0 || levels > 20) throw new IOException("Invalid texture index");

            int skip = 0;
            while (skip < levels && Math.max(width, height) > maximumDimension) {
                width = (width + 1) / 2;
                height = (height + 1) / 2;
                skip++;
            }

            Source source = new Source(anchor, root, width, height, levels - skip, skip);
            return new TiledTexture(preview, source);
        }
    }

    /** Build once, then package the output directory as a classpath resource. */
    public static void write(BufferedImage image, Path directory) throws IOException {
        Files.createDirectories(directory);
        int width = image.getWidth();
        int height = image.getHeight();
        int level = 0;

        while (Math.max(image.getWidth(), image.getHeight()) > 512) {
            writeLevel(image, directory, level++);
            int w = (image.getWidth() + 1) / 2;
            int h = (image.getHeight() + 1) / 2;
            BufferedImage smaller = new BufferedImage(w, h, TYPE_INT_RGB);
            var graphics = smaller.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, w, h, null);
            graphics.dispose();
            image = smaller;
        }

        try (var output = new DataOutputStream(Files.newOutputStream(directory.resolve("index")))) {
            output.writeInt(width);
            output.writeInt(height);
            output.writeInt(level);
            ImageIO.write(image, "png", output);
        }
    }

    //=======================
    // Static Helper Methods
    //=======================

    /**
     * Writes a strip of RGB tiles at a time. The extra column wraps around the
     * image horizontally and the extra row clamps at the bottom, matching how
     * the sampler finds four neighboring texels across a tile boundary.
     */
    private static void writeLevel(BufferedImage image, Path directory, int level) throws IOException {
        int width = image.getWidth();
        int height = image.getHeight();
        int[] line = new int[width];

        for (int y = 0; y < height; y += SIZE) {
            int columns = (width + SIZE - 1) / SIZE;
            byte[][] strip = new byte[columns][STRIDE * STRIDE * 3];
            for (int row = 0; row < STRIDE; row++) {
                int sourceY = Math.min(y + row, height - 1);
                image.getRGB(0, sourceY, width, 1, line, 0, width);

                // duplicate the next column and row so bilinear taps never need another tile
                for (int column = 0; column < columns; column++) {
                    byte[] data = strip[column];
                    for (int x = 0; x < STRIDE; x++) {
                        int color = line[(column * SIZE + x) % width];
                        int offset = 3 * (row * STRIDE + x);
                        data[offset] = (byte) (color >> 16);
                        data[offset + 1] = (byte) (color >> 8);
                        data[offset + 2] = (byte) color;
                    }
                }
            }

            for (int column = 0; column < columns; column++) {
                Path tile = directory.resolve(filename(level, column, y / SIZE));
                Files.write(tile, strip[column]);
            }
        }
    }

    private static String filename(int level, int column, int row) {
        return level + "-" + column + "-" + row + ".rgb";
    }

}
