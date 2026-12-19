package e3D.rendering;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Objects;

import e3D.Scene;
import e3D.math.Matrix4;

/** Immutable sky using a full longitude/latitude panorama or six square cube faces. */
public final class PanoramicSky implements Scene.Sky {

    //===============
    // Static Fields
    //===============

    private static final int STEPS = 2048;
    private static final double[] ANGLES = angles();

    //==============================
    // Static Classes/Enums/Records
    //==============================

    private record Image(int width, int height, int[] pixels) {

        //==============
        // Constructors
        //==============

        Image(BufferedImage source) {
            this(
                source.getWidth(),
                source.getHeight(),
                source.getRGB(0, 0, source.getWidth(), source.getHeight(), null, 0, source.getWidth())
            );
        }

        //=========
        // Methods
        //=========

        int sample(double u, double v, boolean wrap) {
            double x = u * width - .5;
            double y = Math.max(0, Math.min(height - 1, v * height - .5));
            if (!wrap) x = Math.max(0, Math.min(width - 1, x));

            int left = (int) Math.floor(x);
            int top = (int) y;
            int horizontal = (int) ((x - left) * 256);
            int vertical = (int) ((y - top) * 256);

            // longitude wraps at the back of the panorama, latitude stops at each pole
            if (left < 0) left = width - 1;
            int right = left + 1;
            if (right == width) right = (wrap) ? 0 : left;

            int first = top * width;
            int second = Math.min(top + 1, height - 1) * width;
            int upper = interpolate(pixels[first + left], pixels[first + right], horizontal);
            int lower = interpolate(pixels[second + left], pixels[second + right], horizontal);
            return interpolate(upper, lower, vertical);
        }

    }

    //========
    // Fields
    //========

    private final Image[] images;
    private final Matrix4 rotation;
    private final double brightness;
    private final double opacity;
    private final Color tint;

    //==============
    // Constructors
    //==============

    /** Copies the source once. The image center looks along negative Z, with positive Y up. */
    public PanoramicSky(BufferedImage panorama) {
        this(new Image[] { new Image(panorama) }, new Matrix4(), 1, 1, Color.WHITE);
    }

    private PanoramicSky(Image[] images, Matrix4 rotation, double brightness, double opacity, Color tint) {
        this.images = images;
        this.rotation = rotation;
        this.brightness = brightness;
        this.opacity = opacity;
        this.tint = tint;
    }

    //===========
    // Overrides
    //===========

    @Override
    public void paint(int[] pixels, int width, int height, Matrix4 view, Matrix4 projection) {
        double alpha = opacity * tint.getAlpha() / 255;
        if (alpha == 0) return;

        // transpose the rotational part to map camera rays into texture space.
        // ignoring translation keeps the sky at infinity.
        Matrix4 basis = view.multiply(rotation);
        double stepX = 2.0 / (projection.m00 * width);
        double stepY = 2.0 / (projection.m11 * height);
        boolean unchanged = tint.equals(Color.WHITE) && brightness == 1 && opacity == 1;
        double red = brightness * tint.getRed() / 255;
        double green = brightness * tint.getGreen() / 255;
        double blue = brightness * tint.getBlue() / 255;

        for (int row = 0; row < height; row++) {
            double up = (height * .5 - row - .5) * stepY;
            double startX = up * basis.m10 - basis.m20;
            double startY = up * basis.m11 - basis.m21;
            double startZ = up * basis.m12 - basis.m22;

            for (int column = 0; column < width; column++) {
                double right = (column + .5 - width * .5) * stepX;
                double x = startX + right * basis.m00;
                double y = startY + right * basis.m01;
                double z = startZ + right * basis.m02;
                int source = (images.length == 1) ? panorama(x, y, z) : cube(x, y, z);
                int index = row * width + column;

                if (unchanged && (source >>> 24) == 255) {
                    pixels[index] = source;
                    continue;
                }

                int amount = (int) Math.round((source >>> 24) * alpha);
                if (amount == 0) continue;

                int color = (amount << 24)
                    | (channel(source >>> 16, red) << 16)
                    | (channel(source >>> 8, green) << 8)
                    | channel(source, blue);
                pixels[index] = (amount == 255) ? color : PerspectiveRenderer.blend(color, pixels[index]);
            }
        }
    }

    //=========
    // Methods
    //=========

    public PanoramicSky withRotationDegrees(float pitch, float yaw, float roll) {
        if (!Float.isFinite(pitch) || !Float.isFinite(yaw) || !Float.isFinite(roll)) {
            throw new IllegalArgumentException("Expected finite angles");
        }

        Matrix4 orientation = new Matrix4().rotateXYZ_Degrees(pitch, yaw, roll);
        return new PanoramicSky(images, orientation, brightness, opacity, tint);
    }

    public PanoramicSky withBrightness(double value) {
        if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid brightness");

        return new PanoramicSky(images, rotation, value, opacity, tint);
    }

    public PanoramicSky withOpacity(double value) {
        if (!(value >= 0 && value <= 1)) throw new IllegalArgumentException("Expected opacity in [0, 1]");

        return new PanoramicSky(images, rotation, brightness, value, tint);
    }

    public PanoramicSky withTint(Color value) {
        return new PanoramicSky(images, rotation, brightness, opacity, Objects.requireNonNull(value));
    }

    //==================
    // Internal Methods
    //==================

    private int panorama(double x, double y, double z) {
        double u = .5 + angle(x, -z) / (2 * Math.PI);
        double v = .5 - angle(y, Math.sqrt(x * x + z * z)) / Math.PI;
        return images[0].sample(u, v, true);
    }

    private int cube(double x, double y, double z) {
        double horizontal = Math.abs(x);
        double vertical = Math.abs(y);
        double forward = Math.abs(z);

        // choose the face perpendicular to the dominant component
        if (horizontal >= vertical && horizontal >= forward) {
            Image face = (x > 0) ? images[0] : images[1];
            return face.sample(.5 + .5 * z / x, .5 - .5 * y / horizontal, false);
        }
        if (vertical >= forward) {
            Image face = (y > 0) ? images[2] : images[3];
            return face.sample(.5 + .5 * x / vertical, .5 - .5 * z / y, false);
        }

        Image face = (z > 0) ? images[4] : images[5];
        return face.sample(.5 - .5 * x / z, .5 - .5 * y / forward, false);
    }

    //================
    // Static Methods
    //================

    /** Faces look outward from the center. The top face has positive Z at its top edge. */
    public static PanoramicSky cubemap(
        BufferedImage right,
        BufferedImage left,
        BufferedImage top,
        BufferedImage bottom,
        BufferedImage back,
        BufferedImage front
    ){
        BufferedImage[] sources = { right, left, top, bottom, back, front };
        int size = right.getWidth();
        for (BufferedImage source : sources) {
            if (source.getWidth() != size || source.getHeight() != size) {
                throw new IllegalArgumentException("Expected six equal square faces");
            }
        }

        Image[] faces = new Image[6];
        for (int i = 0; i < faces.length; i++) faces[i] = new Image(sources[i]);

        return new PanoramicSky(faces, new Matrix4(), 1, 1, Color.WHITE);
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static double[] angles() {
        double[] values = new double[STEPS + 1];
        for (int i = 0; i <= STEPS; i++) values[i] = Math.atan((double) i / STEPS);

        return values;
    }

    private static double angle(double y, double x) {
        // reduce to the first octant and interpolate between neighboring arctangents
        double horizontal = Math.abs(x);
        double vertical = Math.abs(y);
        double major = Math.max(horizontal, vertical);
        if (major == 0) return 0;

        double position = Math.min(horizontal, vertical) * STEPS / major;
        int index = Math.min((int) position, STEPS - 1);
        double result = ANGLES[index] + (position - index) * (ANGLES[index + 1] - ANGLES[index]);
        if (vertical > horizontal) result = Math.PI * .5 - result;
        if (x < 0) result = Math.PI - result;

        return (y < 0) ? -result : result;
    }

    private static int channel(int value, double scale) {
        return (int) Math.min(255, (value & 255) * scale + .5);
    }

    private static int interpolate(int first, int last, int weight) {
        // process red/blue and alpha/green as two independent fixed-point pairs
        int mask = 0x00ff00ff;
        int inverse = 256 - weight;
        int colors = (first & mask) * inverse + (last & mask) * weight;
        int other = ((first >>> 8) & mask) * inverse + ((last >>> 8) & mask) * weight;
        return ((colors >>> 8) & mask) | (other & 0xff00ff00);
    }

}

