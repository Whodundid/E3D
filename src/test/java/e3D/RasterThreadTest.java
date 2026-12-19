package e3D;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import e3D.entity.Entity;
import e3D.interaction.EntityHits;
import e3D.math.Vector3;
import e3D.rendering.PerspectiveRenderer;
import e3D.rendering.TiledTexture;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Cube;
import e3D.rendering.models.Sphere;
import e3D.rendering.models.Model;
import e3D.rendering.models.Triangle;

/** Compares the parallel path to the reference rasterizer on identical geometry. */
public final class RasterThreadTest {

    //================
    // Static Methods
    //================

    public static void main(String[] args) throws IOException {
        Scene scene = createScene();
        if (args.length > 0 && args[0].equals("--benchmark")) {
            benchmark(scene);
            return;
        }

        compare(scene, 641, 403, false, true);
        compare(scene, 391, 257, true, false);
        compare(scene, 33, 21, false, true);
        compare(overlappingFaces(), 561, 355, false, true);
        if (args.length == 2 && args[0].equals("--tiles")) {
            compareStreaming(Path.of(args[1]));
        }
        System.out.println("PASS raster thread parity");
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static Scene createScene() {
        // different frequencies and colors expose accidental reuse of another face's mip level
        var image = new BufferedImage(997, 509, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, (x * 3769) ^ (y * 65537));
            }
        }

        var sphere = new Sphere(1, 64, 128, image);
        var earth = new Entity("Sphere", sphere).property("id", 1);
        earth.setPosition(.3f, 0, -2.3f);

        var box = new Entity("Cube", new Cube(Color.ORANGE)).property("id", 2);
        box.setPosition(-.7f, .2f, -2);
        var glass = new Entity("Glass", new Cube(new Color(25, 90, 180, 110)));
        glass.setPosition(.6f, -.2f, -1.5f);
        return new Scene(new Camera(), List.of(earth, box, glass));
    }

    private static Scene overlappingFaces() {
        var model = new Model();
        // different vertical bounds must still assign shared rows to the same worker.
        // the last triangle ties the second in depth, so submission order matters.
        model.triangles.add(new Triangle(
            new Vector3(-2, -1, -3),
            new Vector3(2, -1, -3),
            new Vector3(0, 1, -3),
            Color.RED
        ));
        model.triangles.add(new Triangle(
            new Vector3(-1, -.6f, -2),
            new Vector3(1, -.6f, -2),
            new Vector3(0, .75f, -2),
            Color.GREEN
        ));
        model.triangles.add(new Triangle(
            new Vector3(-1, -.7f, -2),
            new Vector3(1, -.7f, -2),
            new Vector3(0, .6f, -2),
            Color.BLUE
        ));
        return new Scene(new Camera(), List.of(new Entity(model).property("id", 1)));
    }

    private static void compare(Scene scene, int w, int h, boolean supersample, boolean filter) {
        var reference = new PerspectiveRenderer(w, h);
        var parallel = new PerspectiveRenderer(w, h);
        reference.setTextureFilteringEnabled(filter);
        parallel.setTextureFilteringEnabled(filter);
        var expected = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var actual = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var owners = new EntityHits();
        var picks = new EntityHits();
        reference.render(scene, expected, w, h, true, supersample, owners);
        require(reference.getParallelBatches() == 0, "default must be serial");

        for (int count : new int[] { 2, 3, 4, 16, 1 }) {
            parallel.setRasterThreads(count);
            parallel.render(scene, actual, w, h, true, supersample, picks);

            boolean active = count > 1 && w > 33;
            require((parallel.getParallelBatches() > 0) == active, "unexpected batch dispatch");
            require(reference.trianglesDrawn == parallel.trianglesDrawn, "triangle count");
            require(reference.pixelsDrawn == parallel.pixelsDrawn, "fragment count");
            require(Arrays.equals(pixels(expected), pixels(actual)), "color mismatch at " + count + " threads");

            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    require(owners.pick(x, y, w, h, 0) == picks.pick(x, y, w, h, 0), "pixel owner");
                }
            }
        }
    }

    private static void compareStreaming(Path testClasses) throws IOException {
        // use real tile files and an odd texture size to exercise padding and seam wrapping
        var image = new BufferedImage(1537, 769, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, (x * 4133) ^ (y * 739));
            }
        }
        TiledTexture.write(image, testClasses.resolve("raster-tiles"));
        var texture = TiledTexture.open(RasterThreadTest.class, "/raster-tiles");
        require(texture != null, "missing generated tile pyramid");

        var sphere = new Entity(new Sphere(1, 32, 64, texture));
        sphere.setPosition(0, 0, -1.55f);
        Scene scene = new Scene(new Camera(), List.of(sphere));
        var serial = new PerspectiveRenderer(431, 319);
        var parallel = new PerspectiveRenderer(431, 319);
        var expected = new BufferedImage(431, 319, BufferedImage.TYPE_INT_ARGB);
        var actual = new BufferedImage(431, 319, BufferedImage.TYPE_INT_ARGB);
        serial.setTileLoadLimit(2);
        parallel.setTileLoadLimit(2);
        parallel.setRasterThreads(4);
        int frame = 0;
        do {
            serial.render(scene, expected);
            parallel.render(scene, actual);
            require(parallel.getParallelBatches() > 0, "no streamed batch");
            require(Arrays.equals(pixels(expected), pixels(actual)), "streaming colors");
            require(serial.pixelsDrawn == parallel.pixelsDrawn, "replayed fragments");
            require(serial.hasPendingTiles() == parallel.hasPendingTiles(), "pending refinement");
            require(serial.getResidentTileCount() == parallel.getResidentTileCount(), "tile residency");
            require(++frame < 80, "streaming stalled");
        }
        while (serial.hasPendingTiles());

        require(frame > 1, "missing intermediate detail");
        sphere.setPosition(0, 0, -100);
        parallel.render(scene, actual);
        require(parallel.getResidentTileCount() == 0, "parallel tile release");
        System.out.println("PASS ordered tile refinement over " + frame + " frames");
    }

    private static int[] pixels(BufferedImage image) {
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    /** Optional timing run. Rotate the order of configurations to share warmup effects. */
    private static void benchmark(Scene scene) {
        int w = 1280;
        int h = 720;
        var target = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var renderer = new PerspectiveRenderer(w, h);
        renderer.setBackgroundCaching(false);
        int[] counts = { 1, 2, 4 };
        double[][] times = new double[counts.length][31];

        for (int frame = -20; frame < 31; frame++) {
            for (int i = 0; i < counts.length; i++) {
                int index = Math.floorMod(frame + i, counts.length);
                renderer.setRasterThreads(counts[index]);
                long start = System.nanoTime();
                renderer.render(scene, target);
                double elapsed = (System.nanoTime() - start) / 1e6;
                if (frame >= 0) times[index][frame] = elapsed;
            }
        }

        for (int i = 0; i < counts.length; i++) {
            Arrays.sort(times[i]);
            System.out.printf("%d threads, median %.2f ms%n", counts[i], times[i][15]);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

}
