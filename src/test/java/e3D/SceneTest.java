package e3D;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.List;

import javax.imageio.ImageIO;

import e3D.entity.Entity;
import e3D.entity.EntityHits;
import e3D.math.Vector3;
import e3D.rendering.PerspectiveRenderer;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Cube;

/** Headless example compiled and run with the standalone library. */
public final class SceneTest {

    //================
    // Static Methods
    //================

    public static void main(String[] args) throws Exception {
        Camera camera = new Camera();
        camera.setOrientationYawPitchRollDeg(35, -25, 15);
        Vector3 angles = camera.getEulerDegrees();
        require(angles.sub(new Vector3(-25, 35, 15)).len() < .001, "camera angles");
        camera.setOrientationYawPitchRollDeg(0, 0, 0);
        camera.moveWorld(0, 0, 500);
        camera.moveLocal(0, 0, 501);
        require(camera.position.z == -1, "unrestricted movement through the origin");

        Camera saved = camera.snapshot();
        camera.moveWorld(0, 0, 5);
        camera.lookAt(new Vector3());
        require(saved.position.z == -1, "independent camera snapshot");

        Entity back = new Entity("Back", new Cube(Color.BLUE)).property("depth", 0);
        Entity front = new Entity("Front", new Cube(Color.ORANGE)).property("depth", 1);
        front.setPosition(.32f, 0, 1);
        front.setRotationDegrees(10, 25, 0);

        Color background = new Color(23, 30, 45);
        Scene scene = new Scene(camera, List.of(back, front), background);
        BufferedImage image = new BufferedImage(320, 240, BufferedImage.TYPE_INT_ARGB);
        PerspectiveRenderer renderer = new PerspectiveRenderer(320, 240);
        renderer.setLightingEnabled(false);
        renderer.setBackgroundCaching(true);
        EntityHits hits = new EntityHits();

        // repeat the frame until the background is restored from cache
        for (int i = 0; i < 3; i++) {
            renderer.render(scene, image, 320, 240, true, false, hits);
            require(image.getRGB(0, 0) == background.getRGB(), "scene background");
            require(image.getRGB(160, 120) == Color.ORANGE.getRGB(), "foreground color");
            require(hits.pick(160, 120, 320, 240, 0) == front, "nearest visible mesh");
        }

        front.setPosition(0, 0, -2);
        renderer.render(scene, image, 320, 240, true, false, hits);

        require(image.getRGB(160, 120) == Color.BLUE.getRGB(), "restored depth");
        require(hits.pick(160, 120, 320, 240, 0) == back, "restored mesh owner");

        // isolate the cached mesh so clipping the second cube cannot affect the count
        front.hidden = true;
        renderer.render(scene, image);
        require(renderer.trianglesDrawn == 0, "cached cube");
        require(image.getRGB(160, 120) == Color.BLUE.getRGB(), "cached color");
        front.hidden = false;

        renderer.render(new Scene(camera, scene.entities(), Color.WHITE), image);
        require(image.getRGB(0, 0) == Color.WHITE.getRGB(), "background change");

        front.setPosition(.7f, 0, 1);
        renderer.setLightingEnabled(true);
        renderer.render(scene, image);
        ImageIO.write(image, "png", new File(args[0]));
        checkHierarchy();
        checkTreeRendering();
        checkMeshCulling();
        checkTextureMotion();
        System.out.println("PASS standalone e3D scene");
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static void checkHierarchy() {
        Entity root = new Entity("Root", null);
        root.setPosition(1, -2, -5);
        root.setRotationDegrees(0, 0, 90);
        root.setScale(2, 3, 1);

        Entity pivot = new Entity("Pivot", null);
        pivot.setPosition(1, 0, 0);
        pivot.setRotationDegrees(0, 0, 90);
        Entity child = new Entity("Child", new Cube(Color.RED)).property("id", 42);
        child.setPosition(0, -1, 0);
        root.addChild(pivot);
        pivot.addChild(child);
        pivot.addChild(child);
        require(pivot.getChildren().size() == 1, "duplicate attachment");

        // local (0,-1) rotates to (1,0), translates to (2,0), then scales and rotates to (0,4)
        Vector3 expected = new Vector3(1, 2, -5);
        require(child.getWorldPosition().sub(expected).len() < .0001, "nested local transforms");
        Entity snapshot = root.snapshot();
        Entity copied = snapshot.getChildren().get(0).getChildren().get(0);
        require(copied.getParent().getParent() == snapshot, "snapshot parent");
        require(copied.model == child.model && copied != child, "snapshot geometry sharing");

        boolean rejected = false;
        try {
            child.addChild(root);
        }
        catch (IllegalArgumentException cycle) {
            rejected = true;
        }
        require(rejected && root.getParent() == null, "reject ancestor cycle");

        root.addChild(child);
        require(pivot.getChildren().isEmpty() && child.position.y == -1, "reparent local pose");
        child.property("id", 99);
        root.setScale(1);
        require(copied.getWorldPosition().sub(expected).len() < .0001, "isolated snapshot transforms");
        require(copied.properties.get("id").equals(42), "isolated snapshot properties");
        require(root.removeChild(child) && child.getParent() == null, "detach child");
    }

    private static void checkTreeRendering() {
        Cube mesh = new Cube(Color.BLUE);
        mesh.rebuildMeshBounds();
        Entity parent = new Entity("Parent", mesh).property("id", 1);
        parent.setPosition(0, 0, -5);
        Entity child = new Entity("Child", new Cube(Color.GREEN)).property("id", 2);
        child.setPosition(0, 0, 2);
        parent.addChild(child);

        Scene scene = new Scene(new Camera(), List.of(parent));
        PerspectiveRenderer renderer = new PerspectiveRenderer(128, 128);
        renderer.setLightingEnabled(false);
        renderer.setBackgroundCaching(true);
        BufferedImage image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        EntityHits hits = new EntityHits();

        // moving children must never become part of the parent's cached pixels
        for (int i = 0; i < 3; i++) renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == child, "child pick on cached background");
        child.setPosition(0, 0, -2);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == parent, "cached parent occludes child");

        parent.setPosition(10, 0, -5);
        child.setPosition(-10, 0, 2);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(renderer.meshesCulled == 1, "parent outside viewport");
        require(image.getRGB(64, 64) == Color.GREEN.getRGB(), "visible child of culled parent");

        parent.hidden = true;
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == null, "hidden subtree");

        parent.hidden = false;
        parent.model = null;
        parent.setRotationDegrees(0, 0, 90);
        child.setPosition(0, 10, 0);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == child, "rotating transform-only group");
    }

    private static void checkMeshCulling() {
        Cube mesh = new Cube(Color.GREEN);
        Entity box = new Entity(mesh);
        Scene scene = new Scene(new Camera(), List.of(box));
        PerspectiveRenderer renderer = new PerspectiveRenderer(128, 128);
        BufferedImage image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        renderer.setLightingEnabled(false);

        // each position lies completely beyond a different frustum plane
        mesh.rebuildMeshBounds();
        List<Vector3> outside = List.of(
            new Vector3(-10, 0, -4),
            new Vector3(10, 0, -4),
            new Vector3(0, 10, -4),
            new Vector3(0, -10, -4),
            new Vector3(0, 0, 3),
            new Vector3(0, 0, -2000)
        );

        for (Vector3 position : outside) {
            box.position.set(position);
            renderer.render(scene, image);
            require(renderer.meshesCulled == 1, "mesh outside " + position);
            require(renderer.pixelsDrawn == 0, "no samples outside view");
        }

        // the origin is outside the right edge but part of the rotated box is visible
        mesh.clearMeshBounds();
        box.setPosition(2, 0, -4);
        box.setScale(3, .8f, 1);
        box.setRotationDegrees(10, 20, 30);
        renderer.render(scene, image);
        require(renderer.pixelsDrawn > 0, "edge reference must be visible");
        int[] reference = image.getRGB(0, 0, 128, 128, null, 0, 128);

        mesh.rebuildMeshBounds();
        renderer.render(scene, image);
        int[] actual = image.getRGB(0, 0, 128, 128, null, 0, 128);
        require(renderer.meshesCulled == 0, "partial mesh retained");
        require(Arrays.equals(reference, actual), "clipped pixels match unbounded reference");

        // a child shares placement but can extend far beyond the parent's own triangles
        box.setPosition(10, 0, -4);
        box.setScale(1);
        box.setRotationDegrees(0, 0, 0);
        Cube child = new Cube(Color.RED);
        for (var face : child.triangles) {
            face.v0().x -= 10;
            face.v1().x -= 10;
            face.v2().x -= 10;
        }

        mesh.childModels.add(child);
        renderer.render(scene, image);
        require(renderer.meshesCulled == 1, "only parent excluded");
        require(image.getRGB(64, 64) == Color.RED.getRGB(), "child remains visible");
    }

    private static void checkTextureMotion() {
        BufferedImage texture = new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 512; y++) {
            for (int x = 0; x < 512; x++) {
                texture.setRGB(x, y, ((x + y) % 2 == 0) ? 0xffffff : 0);
            }
        }

        Entity cube = new Entity(new Cube(texture, false));
        Scene scene = new Scene(new Camera(), List.of(cube));
        PerspectiveRenderer renderer = new PerspectiveRenderer(128, 128);
        renderer.setLightingEnabled(false);
        BufferedImage image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB);

        renderer.setBackgroundCaching(true);

        // each screen pixel covers many black and white checks at this distance
        for (int i = 0; i < 8; i++) {
            cube.setPosition(i * .003f, 0, -4);
            renderer.render(scene, image);
            for (int x = 55; x < 75; x++) {
                int sample = image.getRGB(x, 62) & 255;
                require(Math.abs(sample - 128) <= 1, "minified checkerboard shimmer");
            }
        }

        // warm the cache and check both transitions without moving the camera
        renderer.render(scene, image);
        renderer.render(scene, image);
        require(renderer.trianglesDrawn == 0, "expected a cached texture");

        renderer.setTextureFilteringEnabled(false);
        renderer.render(scene, image);
        int nearest = image.getRGB(64, 64) & 255;
        require(nearest == 0 || nearest == 255, "nearest filtering retained the cached mipmap");

        renderer.render(scene, image);
        renderer.render(scene, image);
        renderer.setTextureFilteringEnabled(true);
        renderer.render(scene, image);
        int filtered = image.getRGB(64, 64) & 255;
        require(Math.abs(filtered - 128) <= 1, "restoring filtering retained nearest pixels");
    }

    private static void require(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }

}
