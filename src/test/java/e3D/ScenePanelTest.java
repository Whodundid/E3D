package e3D;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import e3D.interaction.SceneClick;

import javax.swing.SwingUtilities;

import e3D.entity.Entity;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Cube;
import e3D.swing.AdaptiveResolution;
import e3D.swing.ScenePanel;

/** Exercise the real Swing timer and rasterizer without opening a window. */
public final class ScenePanelTest {

    //========
    // Fields
    //========

    private ScenePanel panel;
    private int updates;

    //==================
    // Internal Methods
    //==================

    private void run() throws Exception {
        try {
            SwingUtilities.invokeAndWait(() -> {
                Entity cube = new Entity("red", new Cube(Color.RED)) {
                    @Override
                    public void update(float seconds) {
                        require(SwingUtilities.isEventDispatchThread(), "update thread");
                        updates++;
                    }
                };
                Entity group = new Entity("Group", null);
                group.setPosition(2, 0, -4);
                cube.setPosition(-2, 0, 0);
                group.setLayer(new RenderLayer("Objects"));
                group.addChild(cube);
                cube.property("id", 1);
                Scene scene = new Scene(new Camera(), List.of(group, cube));
                panel = new ScenePanel(scene);
                panel.setSize(160, 120);
                panel.setLightingEnabled(false);
                panel.addNotify();
            });

            await(() -> shows("red") && updates > 1, "initial frame");
            checkAdaptiveResolution();
            checkSceneAnimation();
            checkLayerToggle();
            checkIndependentRates();
            SwingUtilities.invokeAndWait(this::checkFrameAndPressKey);
            await(() -> panel.getCamera().position.z < 0, "keyboard movement");
            SwingUtilities.invokeAndWait(this::replaceScene);
            await(() -> shows("blue"), "replacement frame");

            SwingUtilities.invokeAndWait(() -> {
                panel.removeNotify();
                panel.setSize(300, 150);
                panel.setScene(new Scene(new Camera(), List.of()));
                panel.addNotify();
                panel.setScene(sceneWithCube("green", Color.GREEN));
            });
            await(() -> shows("green"), "reattached frame");
            checkOnDemand();
        }
        finally {
            SwingUtilities.invokeAndWait(() -> {
                if (panel != null && panel.isDisplayable()) panel.removeNotify();
            });
        }
    }

    private void checkAdaptiveResolution() throws Exception {
        AdaptiveResolution controller = new AdaptiveResolution();
        for (int i = 0; i < 3; i++) controller.sample(40, 60);
        require(controller.getScale() == 1, "isolated slow frames changed resolution");

        controller.sample(40, 60);
        require(controller.getScale() == .875, "sustained slow frames did not reduce resolution");
        for (int i = 0; i < 20; i++) controller.sample(40, 60);
        require(controller.getScale() == .5, "adaptive resolution floor");
        for (int i = 0; i < 8; i++) controller.sample(15, 60);
        require(controller.getScale() == .5, "near-budget frames changed resolution");
        for (int i = 0; i < 20; i++) controller.sample(5, 60);
        require(controller.getScale() == 1, "fast frames did not restore resolution");

        SwingUtilities.invokeAndWait(() -> {
            var stats = panel.getFrameStats();
            require(stats.entities() == 1 && stats.triangles() > 0, "missing geometry statistics");
            require(stats.fragments() > 0 && stats.renderMillis() > 0, "missing render statistics");
            require(!panel.isAdaptiveResolution(), "adaptive resolution must be opt-in");
        });
    }

    private void checkLayerToggle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            panel.setContinuousRendering(false);
            panel.getScene().layers().get(0).setVisible(false);
            panel.requestRender();
        });
        await(() -> panel.pick(80, 60) == null, "hidden layer on demand");

        SwingUtilities.invokeAndWait(() -> {
            panel.getScene().layers().get(0).setVisible(true);
            panel.requestRender();
        });
        await(() -> shows("red"), "restored layer on demand");
        SwingUtilities.invokeAndWait(() -> panel.setContinuousRendering(true));
    }

    private void checkIndependentRates() throws Exception {
        FutureTask<Long> frames = new FutureTask<>(panel::getFramesPresented);
        SwingUtilities.invokeAndWait(frames);
        long presented = frames.get();
        FutureTask<Integer> begin = new FutureTask<>(() -> {
            panel.setAnimationFps(10);
            panel.setCameraFps(60);
            sendMovementKey(true);
            return updates;
        });
        SwingUtilities.invokeAndWait(begin);
        int initial = begin.get();

        // sample across several animation ticks to allow for Swing scheduling jitter
        Thread.sleep(650);
        SwingUtilities.invokeAndWait(() -> {
            sendMovementKey(false);
            int ticks = updates - initial;
            long rendered = panel.getFramesPresented() - presented;
            require(ticks >= 3 && ticks <= 9, "animation did not stay at the lower rate");
            require(rendered > ticks * 2, "camera frames waited for animation");
            require(panel.getCamera().position.z < -1, "held movement was limited by animation ticks");
            panel.getCamera().position.set(0, 0, 0);
            panel.setAnimationFps(60);
        });
    }

    private void checkSceneAnimation() throws Exception {
        SwingUtilities.invokeAndWait(() -> panel.setContinuousRendering(false));
        long start = checkIdle();

        FutureTask<Integer> enable = new FutureTask<>(() -> {
            panel.getScene().animation().setActive(true);
            require(!panel.isContinuousRendering(), "scene changed the panel preference");
            return updates;
        });
        SwingUtilities.invokeAndWait(enable);
        int before = enable.get();
        await(() -> updates >= before + 3 && panel.getFramesPresented() >= start + 3, "scene wake");

        SwingUtilities.invokeAndWait(() -> panel.getScene().animation().setActive(false));
        checkIdle();

        SwingUtilities.invokeAndWait(() -> panel.setContinuousRendering(true));
        await(() -> updates >= before + 7, "panel override");
    }

    private void checkRayClicks() {
        int x = panel.getWidth() / 2;
        int y = panel.getHeight() / 2;
        require(panel.rayAt(-1, y) == null, "outside frame");

        // the live camera can move before its next frame reaches the screen
        var position = panel.getCamera().position;
        float saved = position.x;
        position.x += 100;
        var hit = panel.raycast(x, y);
        position.x = saved;
        require(hit != null && "green".equals(hit.entity().name), "displayed camera");

        List<SceneClick> clicks = new java.util.ArrayList<>();
        Consumer<SceneClick> listener = clicks::add;
        var event = new MouseEvent(panel, MouseEvent.MOUSE_CLICKED, 1L, 0, x, y, x, y, 1, false, MouseEvent.BUTTON1);
        panel.addSceneClickListener(listener);
        panel.dispatchEvent(event);
        panel.removeSceneClickListener(listener);
        panel.dispatchEvent(event);

        require(clicks.size() == 1, "click subscription");
        SceneClick click = clicks.get(0);
        require(click.picked() == hit.entity() && click.hit().entity() == click.picked(), "scaled click");
    }

    private void checkOnDemand() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            panel.setControlsEnabled(true);
            panel.setContinuousRendering(false);
            panel.setRenderPixelLimit(150L * 75);
        });
        Dimension capped = new Dimension(150, 75);
        await(() -> panel.getRenderSize().equals(capped) && shows("green"), "scaled pick");
        SwingUtilities.invokeAndWait(this::checkRayClicks);
        long idle = checkIdle();

        // block the event queue until the entire feed burst has been submitted
        SwingUtilities.invokeAndWait(() -> {
            panel.getScene().entities().get(0).name = "changed";
            Thread feed = new Thread(() -> {
                for (int i = 0; i < 100; i++) panel.requestRender();
            });
            feed.start();
            try {
                feed.join(2000);
                require(!feed.isAlive(), "refresh blocked the feed");
            }
            catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        await(() -> shows("changed"), "manual update");
        require(checkIdle() == idle + 1, "refresh burst was not coalesced");

        SwingUtilities.invokeAndWait(() -> {
            panel.setRenderPixelLimit(0);
            panel.setSize(1100, 700);
        });
        await(() -> panel.getRenderSize().equals(panel.getSize()), "panel resolution");

        SwingUtilities.invokeAndWait(() -> {
            panel.setPerformanceVisible(true);
            require(panel.getRenderMillis() > 0, "missing frame timing");
            int control = MouseEvent.CTRL_DOWN_MASK;
            int alt = MouseEvent.ALT_DOWN_MASK;
            float position = panel.getCamera().position.z;
            float fov = panel.getFieldOfView();

            wheel(control, 1);
            long limit = panel.getRenderPixelLimit();
            require(limit > 0 && limit < 1100 * 700, "control wheel resolution");
            wheel(alt, 1);
            require(panel.getRenderPixelLimit() < limit, "alt wheel resolution");
            wheel(control | alt, 1);
            require(Math.abs(panel.getFieldOfView() - fov - .1) < .001, "fine field of view");
            require(panel.getCamera().position.z == position, "modifier wheel moved camera");
        });
        await(() -> panel.getRenderSize().width < 1100, "wheel resize");

        SwingUtilities.invokeAndWait(() -> panel.setAdaptiveResolution(true));
        long start = checkIdle();
        SwingUtilities.invokeAndWait(() -> sendMovementKey(true));
        await(() -> panel.getFramesPresented() >= start + 4 && panel.getCamera().position.z < -.05, "held key");
        SwingUtilities.invokeAndWait(() -> sendMovementKey(false));
        Thread.sleep(300);
        checkIdle();
        SwingUtilities.invokeAndWait(() -> {
            require(panel.getFrameStats().resolutionMultiplier() == 1, "resolution after camera idle");
            panel.setAdaptiveResolution(false);
        });
        long beforeThreads = checkIdle();
        SwingUtilities.invokeAndWait(() -> panel.setRasterThreads(3));
        await(() -> panel.getFramesPresented() > beforeThreads, "on-demand raster thread refresh");
        SwingUtilities.invokeAndWait(() -> require(panel.getRasterThreads() == 3, "thread setting"));
        long beforeDrag = checkIdle();

        // the first gesture after idle should never wait for a full camera period
        SwingUtilities.invokeAndWait(() -> {
            panel.setCameraFps(1);
            drag();
        });
        long startTime = System.nanoTime();
        await(() -> panel.getFramesPresented() > beforeDrag && panel.getCamera().getForward().x > 0, "drag");
        require(System.nanoTime() - startTime < 800_000_000L, "first drag waited a full frame period");
        long dragged = checkIdle();

        SwingUtilities.invokeAndWait(() -> {
            panel.setCameraFps(60);
            panel.setTextureFilteringEnabled(false);
        });
        await(() -> panel.getFramesPresented() > dragged, "on-demand filtering refresh");

        SwingUtilities.invokeAndWait(() -> panel.setContinuousRendering(true));
        await(() -> panel.getFramesPresented() >= dragged + 4, "resumed loop");
    }

    private void wheel(int modifiers, int rotation) {
        MouseWheelEvent event = new MouseWheelEvent(
            panel, MouseEvent.MOUSE_WHEEL, 1L, modifiers,
            50, 50, 50, 50, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, rotation
        );
        panel.dispatchEvent(event);
    }

    private void sendMovementKey(boolean pressed) {
        int type = (pressed) ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED;
        KeyEvent event = new KeyEvent(panel, type, 1, 0, KeyEvent.VK_W, 'w');
        for (var listener : panel.getKeyListeners()) {
            if (pressed) listener.keyPressed(event);
            else listener.keyReleased(event);
        }
    }

    private long checkIdle() throws Exception {
        // allow a frame that was already rendering to reach the event thread
        Thread.sleep(150);
        FutureTask<Long> count = new FutureTask<>(panel::getFramesPresented);
        SwingUtilities.invokeAndWait(count);
        long idle = count.get();

        Thread.sleep(180);
        SwingUtilities.invokeAndWait(() -> require(panel.getFramesPresented() == idle, "rendered while idle"));
        return idle;
    }

    private void checkFrameAndPressKey() {
        BufferedImage image = new BufferedImage(160, 120, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        panel.paint(graphics);
        graphics.dispose();
        require(image.getRGB(80, 60) == Color.RED.getRGB(), "painted frame");

        sendMovementKey(true);
    }

    private void replaceScene() {
        drag();
        require(panel.getCamera().getForward().x > 0, "mouse look");

        panel.setScene(sceneWithCube("blue", Color.BLUE));
        require(panel.pick(80, 60) == null, "stale picks");
        require(panel.rayAt(80, 60) == null, "stale camera");
        panel.setControlsEnabled(false);
        drag();
        require(panel.getCamera().getForward().x == 0, "disabled controls");
    }

    private void drag() {
        long time = System.currentTimeMillis();
        int left = MouseEvent.BUTTON1;
        panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_PRESSED, time, 0, 5, 5, 5, 5, 1, false, left));
        panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_DRAGGED, time, 0, 30, 5, 30, 5, 0, false, 0));
    }

    private boolean shows(String name) {
        Entity hit = panel.pick(panel.getWidth() / 2, panel.getHeight() / 2);
        return hit != null && name.equals(hit.name);
    }

    //================
    // Static Methods
    //================

    public static void main(String[] args) throws Exception {
        new ScenePanelTest().run();
        System.out.println("PASS Swing scene panel");
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static Scene sceneWithCube(String name, Color color) {
        Entity cube = new Entity(name, new Cube(color)).property("id", name);
        cube.setPosition(0, 0, -4);
        return new Scene(new Camera(), List.of(cube));
    }

    private static void await(BooleanSupplier condition, String message) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            FutureTask<Boolean> check = new FutureTask<>(condition::getAsBoolean);
            SwingUtilities.invokeAndWait(check);
            if (check.get()) return;
            Thread.sleep(10);
        }

        throw new AssertionError(message);
    }

    private static void require(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }

}
