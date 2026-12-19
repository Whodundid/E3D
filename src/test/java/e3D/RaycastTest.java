package e3D;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Arrays;
import java.util.BitSet;

import e3D.entity.Entity;
import e3D.interaction.EntityHits;
import e3D.interaction.Ray;
import e3D.interaction.Raycaster;
import e3D.math.Vector2;
import e3D.math.Vector3;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.MeshLod;
import e3D.rendering.models.MeshIndex;
import e3D.rendering.models.Sphere;
import e3D.rendering.models.Model;
import e3D.rendering.models.Triangle;
import e3D.rendering.PerspectiveRenderer;

/** Analytic intersections with a triangle whose center has known texture coordinates. */
public final class RaycastTest {

    //================
    // Static Methods
    //================

    public static void main(String[] args) {
        var camera = new Camera();
        var renderer = new PerspectiveRenderer(101, 101);
        Ray ray = renderer.rayAt(camera, 50, 50, 101, 101);
        Ray edge = Ray.fromPixel(camera, 150, 50, 201, 101, 90, 1, 10);
        near(edge.direction().x / -edge.direction().z, 100.0 / 101);
        near(-edge.at(edge.maxDistance()).z, 10);

        var parent = new Entity("Group", null);
        parent.setScale(2, 3, 4);
        parent.setPosition(2, 0, 0);
        Entity child = triangle();
        child.setPosition(-1, 0, -1);
        parent.addChild(child);

        var scene = new Scene(camera, List.of(parent));
        var hit = renderer.raycast(scene, 50, 50, 101, 101);
        require(hit != null && hit.entity() == child, "transformed triangle");
        near(hit.distance(), 4);
        near(hit.position().z, -4);
        near(hit.normal().z, 1);
        near(hit.barycentric().x, .25);
        near(hit.barycentric().y, .25);
        near(hit.barycentric().z, .5);
        near(hit.uv().x, .5);
        near(hit.uv().y, .5);

        var limited = new Ray(new Vector3(), new Vector3(0, 0, -5), 0, 3);
        require(Raycaster.cast(scene, limited) == null, "distance limit");
        require(Raycaster.cast(scene, edge) == null, "off-axis miss");
        child.setScale(-1, 1, 1);
        require(Raycaster.pick(scene, ray) == null, "back face");
        near(Raycaster.cast(scene, ray).normal().z, -1);
        child.model.insideOut = true;
        require(Raycaster.pick(scene, ray) != null, "inside out");

        var overlay = new RenderLayer("Overlay", 1);
        parent.setLayer(overlay);
        Entity closer = triangle();
        closer.setPosition(0, 0, -2);
        scene = new Scene(camera, List.of(parent, closer));
        require(Raycaster.pick(scene, ray).entity() == child, "inherited layer priority");
        require(Raycaster.cast(scene, ray).entity() == closer, "physical distance");
        var hits = Raycaster.castAll(scene, ray);
        require(hits.size() == 2 && hits.get(1).entity() == child, "sorted intersections");

        overlay.setVisible(false);
        require(Raycaster.pick(scene, ray).entity() == closer, "hidden layer");
        closer.hidden = true;
        require(Raycaster.castAll(scene, ray).isEmpty(), "hidden geometry");
        checkRenderedPixels();
        checkIndexes();
        checkSky();
        checkMeshLod();
        System.out.println("PASS raycasting");
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static void checkIndexes() {
        var sphere = new Sphere(1, 64, 128);
        var entity = new Entity(sphere).property("sphere", true);
        entity.setScale(1.15f, .9f, 1);
        entity.setRotationDegrees(5, 19, 0);
        entity.setPosition(.1f, 0, -1.4f);

        var scene = new Scene(new Camera(), List.of(entity));
        var renderer = new PerspectiveRenderer(161, 121);
        var image = new BufferedImage(161, 121, BufferedImage.TYPE_INT_ARGB);
        renderer.render(scene, image);
        int[] expected = image.getRGB(0, 0, 161, 121, null, 0, 161);
        Ray ray = renderer.rayAt(scene.camera(), 72, 51, 161, 121);
        var hits = Raycaster.castAll(scene, ray);
        var pick = Raycaster.pick(scene, ray);
        require(hits.size() >= 2 && pick != null, "reference sphere intersections");

        var world = entity.getWorldTransform();
        var inverse = world.inverse();
        var projection = renderer.getProjectionMatrix();
        var transform = projection.multiply(renderer.getViewMatrix()).multiply(world);
        var candidates = new BitSet();

        for (var type : MeshIndex.Type.values()) {
            sphere.rebuildMeshIndex(type);
            var index = sphere.getMeshIndex();
            index.selectVisible(transform, candidates);
            int visible = candidates.cardinality();
            index.selectRay(inverse.multiply(ray.origin()), inverse.multiply(ray.direction()), candidates);
            int intersections = candidates.cardinality();
            int count = sphere.triangles.size();
            require(visible > 0 && visible < count, "frustum pruning");
            require(intersections > 0 && intersections < count, "ray pruning");

            renderer.render(scene, image);
            int[] actual = image.getRGB(0, 0, 161, 121, null, 0, 161);
            require(Arrays.equals(expected, actual), "indexed frame parity");
            require(Raycaster.pick(scene, ray).triangle() == pick.triangle(), "view pick parity");
            var indexed = Raycaster.castAll(scene, ray);
            require(indexed.size() == hits.size(), "all intersections retained");
            for (int i = 0; i < hits.size(); i++) {
                require(indexed.get(i).faceIndex() == hits.get(i).faceIndex(), "source face order");
                near(indexed.get(i).distance(), hits.get(i).distance());
            }

            System.out.printf("%s candidates from %d faces: %d view, %d ray%n", type, count, visible, intersections);
        }

        sphere.clearMeshBounds();
        require(sphere.getMeshIndex() == null, "clearing stale hierarchy");
    }

    private static void checkSky() {
        var target = triangle().property("id", 1);
        target.setPosition(0, 0, -5);
        var camera = new Camera();
        var renderer = new PerspectiveRenderer(100, 100);
        renderer.setBackgroundCaching(true);
        var image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
        var owners = new EntityHits();

        for (Color color : List.of(Color.BLUE, Color.CYAN)) {
            Scene.Sky sky = (pixels, w, h, view, projection) -> Arrays.fill(pixels, color.getRGB());
            var scene = new Scene(camera, List.of(target), Color.BLACK, new SceneAnimation(), sky);
            for (int i = 0; i < 3; i++) {
                renderer.render(scene, image, 100, 100, true, false, owners);
                require(image.getRGB(0, 0) == color.getRGB(), "sky cache invalidation");
                require(owners.pick(0, 0, 100, 100, 0) == null, "empty sky");
                require(owners.pick(50, 50, 100, 100, 0) == target, "foreground owner");
            }
        }
    }

    private static void checkMeshLod() {
        var renderer = new PerspectiveRenderer(101, 101);
        renderer.setFOV(90);
        renderer.setLightingEnabled(false);
        renderer.setBackgroundCaching(true);

        Entity target = triangle().property("id", 1);
        target.setPosition(0, 0, -4);
        Model base = target.model;
        Model medium = triangle().model;
        Model coarse = triangle().model;
        medium.triangles.get(0).color = Color.GREEN;
        coarse.triangles.get(0).color = Color.RED;
        target.lod = new MeshLod(base, new MeshLod.Level(50, medium), new MeshLod.Level(30, coarse));

        Entity copy = target.snapshot();
        target.lod = null;
        var scene = new Scene(new Camera(), List.of(copy));
        var image = new BufferedImage(101, 101, BufferedImage.TYPE_INT_ARGB);
        var owners = new EntityHits();

        // populate and restore a cached background at 25.25 logical pixels
        for (int i = 0; i < 3; i++) {
            renderer.render(scene, image, 101, 101, true, false, owners);
            require(image.getRGB(50, 50) == Color.RED.getRGB(), "coarse background");
            require(owners.pick(50, 50, 101, 101, 0) == copy, "LOD pixel owner");
        }

        Ray ray = renderer.rayAt(scene.camera(), 50, 50, 101, 101);
        require(renderer.raycast(scene, 50, 50, 101, 101).model() == coarse, "view geometry");
        require(Raycaster.cast(scene, ray).model() == base, "physical geometry");

        // the raster and camera stay fixed while logical size changes
        renderer.render(scene, image, 161, 161, true, false, owners);
        require(image.getRGB(50, 50) == Color.GREEN.getRGB(), "invalidate cached detail");
        renderer.render(scene, image, 161, 161, true, true, owners);
        require(image.getRGB(50, 50) == Color.GREEN.getRGB(), "supersampling preserves detail");

        copy.setPosition(0, 0, -2);
        require(renderer.raycast(scene, 50, 50, 101, 101).model() == base, "near geometry");
        copy.setPosition(0, 0, -4);
        var parent = new Entity("Group", null);
        parent.setScale(2, 1, 1);
        parent.addChild(copy);
        var tree = new Scene(scene.camera(), List.of(parent));
        require(renderer.raycast(tree, 50, 50, 101, 101).model() == base, "inherited scale");
    }

    private static void checkRenderedPixels() {
        Camera camera = new Camera();
        camera.position.set(2, 1, 4);
        camera.lookAt(new Vector3());
        Entity target = triangle().property("id", 3);
        target.setPosition(.5f, .25f, 0);

        var scene = new Scene(camera, List.of(target));
        var renderer = new PerspectiveRenderer(140, 90);
        var image = new BufferedImage(140, 90, BufferedImage.TYPE_INT_ARGB);
        var owners = new EntityHits();
        renderer.render(scene, image, 140, 90, true, false, owners);

        int matches = 0;
        for (int y = 1; y < 90; y += 5) {
            for (int x = 1; x < 140; x += 5) {
                var hit = renderer.raycast(scene, x, y, 140, 90);
                Entity expected = owners.pick(x, y, 140, 90, 0);
                require(((hit == null) ? null : hit.entity()) == expected, "pixel " + x + ", " + y);
                if (expected != null) matches++;
            }
        }
        require(matches > 10, "insufficient triangle coverage");
    }

    private static Entity triangle() {
        var model = new Model();
        model.triangles.add(new Triangle(
            new Vector3(-1, -1, 0),
            new Vector3(1, -1, 0),
            new Vector3(0, 1, 0),
            new Vector2(0, 0),
            new Vector2(1, 0),
            new Vector2(.5f, 1)
        ));
        model.rebuildMeshBounds();
        return new Entity(model);
    }

    private static void near(double actual, double expected) {
        require(Math.abs(actual - expected) < 1e-5, actual + " differs from " + expected);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

}
