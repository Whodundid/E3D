import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import e3D.RenderLayer;
import e3D.Scene;
import e3D.entity.Entity;
import e3D.math.Vector3;
import e3D.rendering.PerspectiveRenderer;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Cube;
import e3D.rendering.models.MeshLod;
import e3D.rendering.models.Line3D;
import e3D.rendering.models.Particles;
import e3D.rendering.models.Sphere;
import e3D.rendering.models.WorldLabel;
import e3D.swing.ScenePanel;
import e3D.swing.SceneSettingsDialog;

/** Run with no arguments for Swing or supply a PNG output path for a headless render. */
public final class EntityGallery {

    //===============
    // Static Fields
    //===============

    private static final int WIDTH = 840;
    private static final int HEIGHT = 480;

    //================
    // Static Methods
    //================

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            SwingUtilities.invokeLater(EntityGallery::showWindow);
            return;
        }

        Scene scene = createScene();
        BufferedImage frame = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        PerspectiveRenderer renderer = new PerspectiveRenderer(WIDTH, HEIGHT);
        renderer.render(scene, frame);
        ImageIO.write(frame, "png", new File(args[0]));
    }

    public static Scene createScene() {
        Camera camera = new Camera();
        camera.position.set(0, 0, 6);

        List<Entity> entities = new ArrayList<>();
        RenderLayer objects = new RenderLayer("Solids");
        RenderLayer navigation = new RenderLayer("Route and waypoint");
        RenderLayer particles = new RenderLayer("Particles");
        RenderLayer labels = new RenderLayer("Labels");

        Entity cube = spinningCube();
        cube.setLayer(objects);
        entities.add(cube);

        Color blue = new Color(68, 178, 255);
        Sphere sphere = new Sphere(.72f, blue);
        Entity planet = new Entity("Sphere", sphere);
        planet.lod = new MeshLod(
            sphere,
            new MeshLod.Level(160, new Sphere(.72f, 12, 24, blue)),
            new MeshLod.Level(60, new Sphere(.72f, 6, 12, blue))
        );
        planet.setPosition(2.6f, .6f, 0);
        planet.property("Radius", .72);
        planet.setLayer(objects);
        entities.add(planet);

        Line3D route = new Line3D(new Color(90, 225, 198));
        route.addPoint(-3.5f, -.95f, 0);
        route.addPoint(-1.8f, -1.45f, 0);
        route.addPoint(0, -.7f, 0);
        route.addPoint(1.8f, -1.45f, 0);
        route.addPoint(3.5f, -.95f, 0);
        route.lineWidth = 3;
        route.antiAlias = true;
        route.drawDots = true;
        route.dotSize = 9;
        Entity path = new Entity("Route", route).property("Stops", route.points.size());
        path.setLayer(navigation);
        entities.add(path);

        // the diamond is a separate entity so it has its own hover properties
        Particles marker = Particles.dot(Particles.Shape.DIAMOND, 23, Color.WHITE);
        Entity waypoint = new Entity("Waypoint", marker);
        waypoint.setPosition(0, -.7f, .05f);
        waypoint.property("ID", 42);
        waypoint.setLayer(navigation);
        entities.add(waypoint);

        // keep the caption a fixed distance below the moving marker as the camera zooms
        Font captionFont = new Font(Font.SANS_SERIF, Font.BOLD, 13);
        Color captionColor = new Color(144, 239, 222);
        Color plate = new Color(26, 46, 63, 220);
        var caption = new WorldLabel("Waypoint 42", captionFont, captionColor, plate, 5);
        caption.setPlacement(WorldLabel.Placement.BELOW);
        caption.setOffset(0, 18);
        Entity captionEntity = new Entity("Waypoint label", caption);
        captionEntity.setLayer(labels);
        captionEntity.property("ID", 42);
        waypoint.addChild(captionEntity);

        Vector3[] samples = {
            new Vector3(-.35f, 0, 0),
            new Vector3(.2f, .2f, 0),
            new Vector3(.3f, -.2f, 0)
        };
        Particles cloud = new Particles(
            Particles.Shape.GAUSSIAN,
            115,
            90,
            new Color(182, 131, 255, 215),
            samples
        );
        Entity cluster = new Entity("Cloud", cloud);
        cluster.setPosition(0, .6f, 0);
        cluster.property("Samples", samples.length);
        cluster.setLayer(particles);
        entities.add(cluster);

        entities.add(label("Cube", -2.6f, labels));
        entities.add(label("Particles", 0, labels));
        entities.add(label("Sphere", 2.6f, labels));

        return new Scene(camera, entities, new Color(16, 24, 42));
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static Entity spinningCube() {
        Cube model = new Cube(new Color(255, 162, 65));
        Entity cube = new Entity("Cube", model) {
            private float angle = 32;

            @Override
            public void update(float seconds) {
                angle = (angle + 45 * seconds) % 360;
                setRotationDegrees(20, angle, 0);
            }

        };
        cube.setPosition(-2.6f, .6f, 0);
        cube.setRotationDegrees(20, 32, 0);
        cube.property("Speed", "45 degrees per second");

        // the small cube follows the spinning parent but keeps its own hover identity
        Entity satellite = new Entity("Satellite", new Cube(Color.WHITE));
        satellite.setPosition(.88f, 0, 0);
        satellite.setScale(.18f);
        satellite.property("Parent", cube.name);
        cube.addChild(satellite);
        return cube;
    }

    private static Entity label(String text, float x, RenderLayer layer) {
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, 17);
        Entity label = new Entity(text, new WorldLabel(text, font, Color.WHITE));
        label.setPosition(x, 1.82f, 0);
        label.setLayer(layer);
        return label;
    }

    private static void showWindow() {
        Scene scene = createScene();
        ScenePanel viewport = new ScenePanel(WIDTH, HEIGHT, scene);
        viewport.setContinuousRendering(false);

        JCheckBox spin = new JCheckBox("Spin cube");
        spin.addActionListener(event -> scene.animation().setActive(spin.isSelected()));
        JButton settings = new JButton("Settings");
        settings.addActionListener(event -> new SceneSettingsDialog(viewport).setVisible(true));

        JPanel toolbar = new JPanel();
        toolbar.add(spin);
        toolbar.add(settings);

        JFrame window = new JFrame("e3D entity gallery");
        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.add(toolbar, BorderLayout.NORTH);
        window.add(viewport, BorderLayout.CENTER);

        JLabel selection = new JLabel("Click an object to inspect its pixel and mesh hit");
        viewport.addSceneClickListener(click -> {
            String pixel = (click.picked() == null) ? "none" : click.picked().name;
            var hit = click.hit();
            String mesh = (hit == null) ? "none" : hit.entity().name + " at " + hit.position();
            selection.setText("Pixel " + pixel + "    Mesh " + mesh);
        });
        window.add(selection, BorderLayout.SOUTH);
        window.pack();
        window.setLocationRelativeTo(null);
        window.setVisible(true);
    }

}
