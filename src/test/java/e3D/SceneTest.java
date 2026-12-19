package e3D;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.List;

import javax.imageio.ImageIO;

import e3D.entity.Entity;
import e3D.interaction.EntityHits;
import e3D.math.Vector3;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Cube;
import e3D.rendering.models.Line3D;
import e3D.rendering.models.Particles;
import e3D.rendering.models.WorldLabel;
import e3D.rendering.PanoramicSky;
import e3D.rendering.PerspectiveRenderer;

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
        checkWorldLabels();
        checkLabelDepth();
        checkLabelEdges();
        checkLayers();
        checkLayerPicking();
        checkLinePatterns();
        checkPanoramicSky();
        checkStrokeGeometry();
        checkHierarchy();
        checkTreeRendering();
        checkMeshCulling();
        checkTextureMotion();
        System.out.println("PASS standalone e3D scene");
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static void checkWorldLabels() {
        var font = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
        var label = new WorldLabel("A", font, Color.WHITE, Color.BLUE, 4);
        label.setPlacement(WorldLabel.Placement.RIGHT);
        label.setOffset(6, -2);
        Entity caption = new Entity("Caption", label);
        Entity parent = new Entity("Parent", null);
        parent.addChild(caption);
        parent.setPosition(0, 0, -3);
        parent.setScale(2);
        parent.setRotationDegrees(0, 0, 90);

        var renderer = new PerspectiveRenderer(160, 120);
        var image = new BufferedImage(160, 120, BufferedImage.TYPE_INT_ARGB);
        var hits = new EntityHits();
        var scene = new Scene(new Camera(), List.of(parent));
        BufferedImage original = label.texture;

        // a rotation and scale on the parent move the anchor but leave the caption upright
        for (int distance : new int[] { 3, 9 }) {
            parent.setPosition(0, 0, -distance);
            renderer.render(scene, image, 160, 120, true, false, hits);
            require(hits.pick(85, 58, 160, 120, 0) == null, "label gap");
            require(hits.pick(86, 58, 160, 120, 0) == caption, "right placement");
            require(hits.pick(86 + label.width, 58, 160, 120, 0) == null, "constant width");
            require(label.texture == original, "stable label texture");
        }

        // rotating the child's local x axis into world y moves the caption upward
        caption.setPosition(.5f, 0, 0);
        renderer.render(scene, image, 160, 120, true, false, hits);
        require(hits.pick(86, 42, 160, 120, 0) == caption, "parent transform applied");
        caption.setPosition(0, 0, 0);

        // half-resolution rendering preserves the same offset in panel coordinates
        var reduced = new BufferedImage(80, 60, BufferedImage.TYPE_INT_ARGB);
        renderer.render(scene, reduced, 160, 120, true, false, hits);
        require(hits.pick(86, 58, 160, 120, 0) == caption, "scaled label hit");
        require(hits.pick(84, 58, 160, 120, 0) == null, "scaled label gap");

        WorldLabel updated = label.withText("Track 42\n90° E");
        require(updated.width > label.width && updated.height > label.height, "multiline bounds");
        require(updated.getPlacement() == label.getPlacement() && updated.getOffsetX() == 6, "text update placement");
        require(label.texture == original && updated.texture != original, "independent text update");
        require(label.withText("A") == label && label.copy().texture == original, "reuse unchanged text");
        caption.model = updated;
        renderer.render(scene, image, 160, 120, true, false, hits);
        require(hits.pick(86 + label.width, 58, 160, 120, 0) == caption, "updated width");

        parent.setPosition(0, 0, 2);
        renderer.render(scene, image);
        require(renderer.pixelsDrawn == 0, "label behind camera");
    }

    private static void checkLabelEdges() {
        var renderer = new PerspectiveRenderer(128, 128);
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        var hits = new EntityHits();
        var marker = Particles.dot(Particles.Shape.RECTANGLE, 8, Color.BLUE);
        var foreground = new Entity(marker);
        foreground.setPosition(0, 0, -2);

        var font = new Font(Font.SANS_SERIF, Font.BOLD, 16);
        var label = new WorldLabel("Label", font, Color.WHITE, Color.RED, 4);
        var caption = new Entity(label);
        caption.setPosition(0, 0, -4);
        var scene = new Scene(new Camera(), List.of(caption, foreground));

        // an object covering the anchor should obscure only overlapping pixels
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == foreground, "anchor occluded");
        require(hits.pick(76, 64, 128, 128, 0) == caption, "label edge still visible");

        label.setPlacement(WorldLabel.Placement.ABOVE);
        label.setOffset(0, -5);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 58, 128, 128, 0) == caption, "above lower edge");
        require(hits.pick(64, 59, 128, 128, 0) == null, "above gap");

        label.setPlacement(WorldLabel.Placement.BELOW);
        label.setOffset(0, 5);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 69, 128, 128, 0) == caption, "below upper edge");
        require(hits.pick(64, 68, 128, 128, 0) == null, "below gap");

        // the right edge of a left-placed label is eight pixels into the viewport
        label.setPlacement(WorldLabel.Placement.LEFT);
        label.setOffset(-56, 0);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(0, 64, 128, 128, 0) == caption, "clipped left edge");
        require(hits.pick(8, 64, 128, 128, 0) == null, "left gap");
    }

    private static void checkLabelDepth() {
        var renderer = new PerspectiveRenderer(128, 128);
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        var hits = new EntityHits();
        var box = new Entity("Box", new Cube(Color.BLUE)).property("id", 1);
        var label = new WorldLabel("XYZ", new Font(Font.SANS_SERIF, Font.BOLD, 14), Color.WHITE);
        var caption = new Entity("Caption", label);
        var scene = new Scene(new Camera(), List.of(caption, box));
        box.setPosition(0, 0, -2);
        caption.setPosition(0, 0, -4);
        renderer.setLightingEnabled(false);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == box, "occluded label");

        // find the actual ink so the test is independent of the installed fonts
        for (int y = 0; y < label.height; y++) {
            for (int x = 0; x < label.width; x++) {
                if ((label.texture.getRGB(x, y) >>> 24) == 0) continue;

                int column = 64 - label.width / 2 + x;
                int row = 64 - label.height / 2 + y;
                require(hits.pick(column, row, 128, 128, 0) == box, "hidden glyph not pickable");
                caption.setLayer(new RenderLayer("Labels", 1));
                renderer.render(scene, image, 128, 128, true, false, hits);
                require(hits.pick(column, row, 128, 128, 0) == caption, "overlay glyph hit");
                int left = 64 - label.width / 2;
                require(hits.pick(left, row, 128, 128, 0) == box, "transparent padding passes through");
                return;
            }
        }
        throw new AssertionError("No visible glyphs");
    }

    private static void checkLayers() {
        RenderLayer world = new RenderLayer("World");
        RenderLayer markers = new RenderLayer("Markers");
        Entity box = new Entity("Box", new Cube(Color.BLUE)).property("id", 1);
        box.setPosition(0, 0, -4);
        box.setLayer(world);

        Entity group = new Entity("Group", null);
        group.setPosition(0, 0, -5);
        group.setLayer(markers);
        Entity dot = new Entity(Particles.dot(Particles.Shape.RECTANGLE, 12, Color.RED));
        dot.setPosition(0, 0, -1);
        group.addChild(dot);
        Scene scene = new Scene(new Camera(), List.of(box, group));

        var renderer = new PerspectiveRenderer(128, 128);
        renderer.setLightingEnabled(false);
        renderer.setBackgroundCaching(true);
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        EntityHits hits = new EntityHits();

        // distinct groups share depth unless the caller explicitly separates their orders
        for (int i = 0; i < 3; i++) renderer.render(scene, image);
        require(renderer.trianglesDrawn == 0, "layered background cache");
        require(image.getRGB(64, 64) == Color.BLUE.getRGB(), "shared depth across layers");

        markers.setOrder(2);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(image.getRGB(64, 64) == Color.RED.getRGB(), "overlay over cached background");
        require(hits.pick(64, 64, 128, 128, 0) == dot, "inherited overlay picking");
        require(hits.pick(52, 64, 128, 128, 0) == box, "uncovered lower pick retained");

        Entity frozen = group.snapshot();
        markers.setOrder(-2);
        renderer.render(scene, image);
        require(image.getRGB(64, 64) == Color.BLUE.getRGB(), "negative order before first root");

        markers.setVisible(false);
        world.setVisible(false);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(image.getRGB(64, 64) == Color.BLACK.getRGB(), "hidden layers clear cache");
        require(hits.pick(64, 64, 128, 128, 0) == null, "hidden layers clear hits");
        require(frozen.getLayer().isVisible() && frozen.getLayer().getOrder() == 2, "snapshot layer");

        world.setVisible(true);
        box.hidden = true;
        dot.setLayer(world);
        require(scene.layers().equals(List.of(world, markers)), "distinct layer discovery");
        renderer.render(scene, image);
        require(image.getRGB(64, 64) == Color.RED.getRGB(), "explicit child layer overrides parent");
        group.hidden = true;
        renderer.render(scene, image);
        require(image.getRGB(64, 64) == Color.BLACK.getRGB(), "hidden subtree overrides layer");
    }

    private static void checkPanoramicSky() {
        var source = new BufferedImage(4, 2, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 2; y++) {
            source.setRGB(0, y, Color.RED.getRGB());
            source.setRGB(1, y, Color.GREEN.getRGB());
            source.setRGB(2, y, Color.GREEN.getRGB());
            source.setRGB(3, y, Color.BLUE.getRGB());
        }

        var sky = new PanoramicSky(source);
        source.setRGB(1, 0, 0);
        var camera = new Camera();
        var renderer = new PerspectiveRenderer(9, 9);
        var image = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB);
        var animation = new SceneAnimation();
        var scene = new Scene(camera, List.of(), Color.BLACK, animation, sky);
        renderer.render(scene, image);
        require(image.getRGB(4, 4) == Color.GREEN.getRGB(), "copied panorama center");
        int[] first = image.getRGB(0, 0, 9, 9, null, 0, 9);
        camera.position.set(4, 5, 6);
        renderer.render(scene, image);
        require(Arrays.equals(first, image.getRGB(0, 0, 9, 9, null, 0, 9)), "sky translation");

        var rotated = sky.withRotationDegrees(0, 180, 0);
        renderer.render(new Scene(camera, List.of(), Color.BLACK, animation, rotated), image);
        Color seam = new Color(image.getRGB(4, 4));
        require(Math.abs(seam.getRed() - seam.getBlue()) <= 2 && seam.getRed() > 120, "longitude seam");

        var tinted = sky.withBrightness(.5).withTint(new Color(255, 128, 255)).withOpacity(.5);
        renderer.render(new Scene(camera, List.of(), Color.BLACK, animation, tinted), image);
        require(image.getRGB(4, 4) == new Color(0, 32, 0).getRGB(), "sky appearance");

        Color[] colors = { Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW, Color.CYAN, Color.WHITE };
        var faces = new BufferedImage[6];
        for (int i = 0; i < faces.length; i++) {
            faces[i] = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
            faces[i].setRGB(0, 0, colors[i].getRGB());
        }

        var cube = PanoramicSky.cubemap(faces[0], faces[1], faces[2], faces[3], faces[4], faces[5]);
        var directions = new Vector3[] {
            new Vector3(1, 0, 0), new Vector3(-1, 0, 0),
            new Vector3(0, 1, 0), new Vector3(0, -1, 0),
            new Vector3(0, 0, 1), new Vector3(0, 0, -1)
        };
        for (int i = 0; i < directions.length; i++) {
            Vector3 up = (directions[i].y == 0) ? new Vector3(0, 1, 0) : new Vector3(0, 0, 1);
            camera.setOrientationLook(directions[i], up, 0);
            renderer.render(new Scene(camera, List.of(), Color.BLACK, animation, cube), image);
            require(image.getRGB(4, 4) == colors[i].getRGB(), "cube direction " + i);
        }
    }

    private static void checkLinePatterns() {
        var path = new Line3D(Color.GREEN);
        path.style = Line3D.Style.DASHED;
        path.lineWidth = 3;
        path.dashLength = 10;
        path.gapLength = 7;

        // the first point projects to column -64 and the middle vertex falls in a gap
        path.addPoint(-8, 0, -4);
        path.addPoint(-3.3125f, 0, -4);
        path.addPoint(4, 0, -4);
        var line = new Entity("Pattern", path);
        var scene = new Scene(new Camera(), List.of(line));
        var renderer = new PerspectiveRenderer(128, 128);
        renderer.setFOV(90);
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        var hits = new EntityHits();

        renderer.render(scene, image, 128, 128, true, false, hits);
        require(image.getRGB(4, 64) == Color.GREEN.getRGB(), "visible dash");
        require(image.getRGB(11, 64) == Color.BLACK.getRGB(), "gap across vertex");
        require(hits.pick(11, 64, 128, 128, 0) == null, "gap has no entity hit");
        var lines = renderer.getLineHits();
        require(lines.pick(11, 64, 128, 128, 0) == null, "gap has no line hit");
        require(lines.pick(16, 64, 128, 128, 0) == line, "next dash after clipping");

        path.style = Line3D.Style.DOTTED;
        renderer.render(scene, image);
        require(image.getRGB(6, 64) == Color.GREEN.getRGB(), "regular dot");
        require(image.getRGB(11, 64) == Color.BLACK.getRGB(), "dots independent of vertices");

        path.style = Line3D.Style.DASH_DOT;
        path.patternOffset = -4;
        line.model = path.copy();
        renderer.render(scene, image);
        require(image.getRGB(5, 64) == Color.GREEN.getRGB(), "copied dash");
        require(image.getRGB(15, 64) == Color.BLACK.getRGB(), "copied gap");
        require(image.getRGB(20, 64) == Color.GREEN.getRGB(), "copied dot");

        var reduced = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        renderer.render(scene, reduced, 128, 128, true, false, hits);
        require(reduced.getRGB(10, 32) == Color.GREEN.getRGB(), "scaled dot");
        require(reduced.getRGB(7, 32) == Color.BLACK.getRGB(), "scaled gap");
    }

    private static void checkStrokeGeometry() {
        var renderer = new PerspectiveRenderer(128, 128);
        renderer.setFOV(90);
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        var path = new Line3D(Color.RED);
        path.lineWidth = 12;
        path.addPoint(-2, 0, -4);
        path.addPoint(2, 0, -4);
        var line = new Entity(path);
        var scene = new Scene(new Camera(), List.of(line));
        int black = Color.BLACK.getRGB();
        int red = Color.RED.getRGB();

        // the stroke starts at column 32 with radius six
        path.cap = Line3D.Cap.BUTT;
        renderer.render(scene, image);
        require(image.getRGB(29, 64) == black, "butt stops at endpoint");
        path.cap = Line3D.Cap.SQUARE;
        renderer.render(scene, image);
        require(image.getRGB(27, 69) == red, "square cap corner");
        path.cap = Line3D.Cap.ROUND;
        renderer.render(scene, image);
        require(image.getRGB(27, 69) == black, "round cap corner");

        path.endColor = Color.BLUE;
        path.endWidth = 2;
        path.outlineColor = Color.GREEN;
        path.outlineWidth = 2;
        renderer.render(scene, image);
        require(image.getRGB(64, 64) == new Color(128, 0, 128).getRGB(), "gradient midpoint");
        require(image.getRGB(64, 69) == Color.GREEN.getRGB(), "outline around taper");
        require(image.getRGB(90, 69) == black, "narrow end");
        require(renderer.getLineHits().pick(64, 69, 128, 128, 0) == line, "outline owner");

        path.endColor = null;
        path.endWidth = -1;
        path.outlineWidth = 0;
        path.lineWidth = 2;
        path.startArrow = true;
        path.endArrow = true;
        path.arrowWidth = 20;
        line.model = path.copy();
        renderer.render(scene, image);
        require(image.getRGB(45, 71) == red && image.getRGB(83, 71) == red, "both arrowheads");

        path.startArrow = false;
        path.endArrow = false;
        path.cap = Line3D.Cap.BUTT;
        path.setPattern(8, 6, 3, 10);
        line.model = path.copy();
        renderer.render(scene, image);
        require(image.getRGB(42, 64) == black && image.getRGB(47, 64) == red, "custom spacing");
        require(image.getRGB(52, 64) == black && image.getRGB(60, 64) == red, "custom repeat");

        line.model = path;
        path.style = Line3D.Style.SOLID;
        path.worldWidth = 1;
        renderer.render(scene, image);
        require(image.getRGB(64, 70) == red, "near world width");
        line.setPosition(0, 0, -4);
        renderer.render(scene, image);
        require(image.getRGB(64, 70) == black, "far world width");

        // a right angle leaves the outer corner in the lower right quadrant
        line.setPosition(0, 0, 0);
        path.points.get(1).set(0, 0, -4);
        path.addPoint(0, 2, -4);
        path.join = Line3D.Join.BEVEL;
        renderer.render(scene, image);
        require(image.getRGB(69, 69) == black && image.getRGB(67, 67) == red, "bevel cut");
        path.join = Line3D.Join.ROUND;
        renderer.render(scene, image);
        require(image.getRGB(69, 69) == red && image.getRGB(71, 71) == black, "round join");
        path.join = Line3D.Join.MITER;
        renderer.render(scene, image);
        require(image.getRGB(71, 71) == red, "miter corner");
        path.miterLimit = 1;
        renderer.render(scene, image);
        require(image.getRGB(71, 71) == black, "miter limit");
    }

    private static void checkLayerPicking() {
        Line3D path = new Line3D(Color.GREEN);
        path.lineWidth = 5;
        path.addPoint(-1, 0, -3);
        path.addPoint(1, 0, -3);
        Entity line = new Entity("Path", path);

        RenderLayer overlay = new RenderLayer("Overlay", 1);
        Color tint = new Color(255, 0, 0, 128);
        Entity marker = new Entity(Particles.dot(Particles.Shape.RECTANGLE, 12, tint));
        marker.setLayer(overlay);
        marker.setPosition(0, 0, -5);

        var scene = new Scene(new Camera(), List.of(marker, line));
        var renderer = new PerspectiveRenderer(128, 128);
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        var hits = new EntityHits();
        renderer.render(scene, image, 128, 128, true, false, hits);
        int mixed = PerspectiveRenderer.blend(tint.getRGB(), Color.GREEN.getRGB());
        require(image.getRGB(64, 64) == mixed, "upper alpha blends over lower line");
        require(hits.pick(64, 64, 128, 128, 0) == marker, "translucent overlay owner");

        marker.model = Particles.dot(Particles.Shape.RECTANGLE, 12, Color.WHITE);
        renderer.render(scene, image);
        var lines = renderer.getLineHits();
        require(lines.pick(64, 64, 128, 128, 0) == null, "covered lower line hidden");
        require(lines.pick(44, 64, 128, 128, 0) == line, "exposed lower line retained");

        overlay.setVisible(false);
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == line, "line revealed by layer toggle");

        // a transparent stroke on a higher order wins picking even at a greater world depth
        var stroke = new Line3D(tint);
        stroke.lineWidth = 3;
        stroke.addPoint(0, -1, -7);
        stroke.addPoint(0, 1, -7);
        Entity upper = new Entity("Upper", stroke);
        upper.setLayer(new RenderLayer("Stroke", 3));
        overlay.setVisible(true);
        marker.setPosition(1, 0, -5);

        scene = new Scene(new Camera(), List.of(upper, line, marker));
        renderer.render(scene, image, 128, 128, true, false, hits);
        require(hits.pick(64, 64, 128, 128, 0) == upper, "top stroke owner");
        require(renderer.getLineHits().pick(64, 64, 128, 128, 0) == upper, "top stroke hit");
        require(renderer.getLineHits().pick(44, 64, 128, 128, 0) == line, "three-pass line hit");
    }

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
