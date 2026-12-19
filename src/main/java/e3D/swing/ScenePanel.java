package e3D.swing;

import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.swing.SwingUtilities;

import e3D.Scene;
import e3D.SceneAnimation;
import e3D.entity.Entity;
import e3D.rendering.PerspectiveRenderer;
import e3D.rendering.camera.Camera;
import e3D.rendering.input.KeyInput;

/**
 * Drop-in software viewport. Construct and edit the live scene on Swing's event thread.
 * Click to focus, drag to look, scroll to move, and use WASD, Q/E and Shift to fly.
 */
@SuppressWarnings("serial")
public class ScenePanel extends RenderPanel {

    //========
    // Fields
    //========

    private final KeyInput keys = new KeyInput();
    private Scene scene;
    private boolean controlsEnabled = true;
    private float movementSpeed = 3;
    private boolean dragging;
    private int lastX;
    private int lastY;

    //==============
    // Constructors
    //==============

    public ScenePanel() { this(new Scene(new Camera(), List.of())); }
    public ScenePanel(Scene scene) { this(960, 640, scene); }
    public ScenePanel(int width, int height, Scene scene) {
        super(width, height, new PerspectiveRenderer(width, height));
        keys.attachTo(this);
        attachMouseControls();
        setScene(scene);
    }

    //===========
    // Overrides
    //===========

    @Override
    protected void advanceCamera(double seconds) {
        keys.tick();
        if (controlsEnabled) fly(seconds);
    }

    @Override
    protected void advanceSimulation(double seconds) {
        // animation updates finish on the event thread before a frame is copied
        scene.update((float) seconds);
    }

    @Override
    protected boolean hasMovementInput() {
        if (!controlsEnabled || movementSpeed == 0) return false;

        return axis(KeyEvent.VK_W, KeyEvent.VK_S) != 0
            || axis(KeyEvent.VK_D, KeyEvent.VK_A) != 0
            || axis(KeyEvent.VK_E, KeyEvent.VK_Q) != 0;
    }

    @Override
    protected Scene snapshotScene() {
        List<Entity> copies = new ArrayList<>(scene.entities().size());
        for (Entity entity : scene.entities()) {
            if (entity.getParent() == null) copies.add(entity.snapshot());
        }

        Camera camera = scene.camera().snapshot();
        return new Scene(camera, copies, scene.background(), new SceneAnimation(), scene.sky());
    }

    @Override
    protected void clearInput() {
        keys.clear();
        dragging = false;
    }

    //==================
    // Internal Methods
    //==================

    private void attachMouseControls() {
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent event) { clearInput(); }
        });

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                if (!controlsEnabled || !SwingUtilities.isLeftMouseButton(event)) return;

                requestFocusInWindow();
                dragging = true;
                lastX = event.getX();
                lastY = event.getY();
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) dragging = false;
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (!dragging) return;

                int x = event.getX();
                int y = event.getY();
                float yaw = (lastX - x) * .003f;
                float pitch = (lastY - y) * .003f;
                scene.camera().turn(yaw, pitch);
                lastX = x;
                lastY = y;
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent event) {
                if (!controlsEnabled) return;

                float distance = (float) (-event.getPreciseWheelRotation() * movementSpeed / 6);
                scene.camera().moveLocal(0, 0, distance);
            }
        };

        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    /**
     * Combines held keys into a local direction. Two perpendicular unit steps
     * have length sqrt(2), so divide by the combined length to keep diagonal
     * speed equal to straight-line speed. The camera rotates that step into the world.
     */
    private void fly(double seconds) {
        int forward = axis(KeyEvent.VK_W, KeyEvent.VK_S);
        int right = axis(KeyEvent.VK_D, KeyEvent.VK_A);
        int rise = axis(KeyEvent.VK_E, KeyEvent.VK_Q);
        double length = Math.sqrt(forward * forward + right * right + rise * rise);

        // normalize diagonals and cap movement after a stalled event thread
        if (length == 0) return;

        float speed = (keys.isDown(KeyEvent.VK_SHIFT)) ? movementSpeed * 4 : movementSpeed;
        float step = (float) (speed * Math.min(seconds, .05) / length);
        scene.camera().moveLocal(right * step, rise * step, forward * step);
    }

    private int axis(int positive, int negative) {
        int plus = (keys.isDown(positive)) ? 1 : 0;
        int minus = (keys.isDown(negative)) ? 1 : 0;
        return plus - minus;
    }

    //=========
    // Getters
    //=========

    public Scene getScene() { return scene; }
    public Camera getCamera() { return scene.camera(); }
    public boolean isControlsEnabled() { return controlsEnabled; }
    public float getMovementSpeed() { return movementSpeed; }

    //=========
    // Setters
    //=========

    public final void setScene(Scene scene) {
        this.scene = Objects.requireNonNull(scene, "scene");
        setSceneAnimation(scene.animation());
        setBackground(scene.background());
        clearInput();
        clearFrame();
    }

    public void setControlsEnabled(boolean enabled) {
        controlsEnabled = enabled;
        clearInput();
    }

    public void setMovementSpeed(float speed) {
        if (!Float.isFinite(speed) || speed < 0) throw new IllegalArgumentException("Invalid speed");

        movementSpeed = speed;
    }

}
