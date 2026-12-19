package e3D.swing;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayDeque;
import java.util.Locale;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import e3D.entity.Entity;
import e3D.interaction.EntityHits;
import e3D.interaction.Ray;
import e3D.interaction.Raycaster;
import e3D.interaction.RayHit;
import e3D.interaction.SceneClick;
import e3D.rendering.models.Line3D;
import e3D.rendering.PerspectiveRenderer;
import e3D.Scene;
import e3D.SceneAnimation;

/** Swing owns simulation and presentation. A single worker rasterizes one snapshot at a time. */
@SuppressWarnings("serial")
public abstract class RenderPanel extends JPanel {

    //===============================
    // Static Classes/Enums/Records
    //===============================

    /** Measurements from the same frame as the displayed image and picking buffer. */
    public record FrameStats(
        double snapshotMillis,
        double renderMillis,
        int entities,
        long meshesCulled,
        long triangles,
        long fragments,
        int residentTiles,
        boolean pendingTiles,
        double resolutionMultiplier
    ) {}

    //========
    // Fields
    //========

    private final PerspectiveRenderer renderer;
    private final Timer animationTimer;
    private final Timer cameraTimer;
    private int animationFps = 60;
    private int cameraFps = 60;
    private long lastCameraTime;
    private long nextCameraTime;
    private boolean cameraQueued;
    private final AtomicBoolean queued = new AtomicBoolean();
    private final Runnable animationChanged = this::requestRender;
    private SceneAnimation animation;
    private boolean continuous = true;
    private boolean pending;
    private long renderPixelLimit = 960L * 640;
    private long framesPresented;
    private final ArrayDeque<Long> paintTimes = new ArrayDeque<>();
    private final Timer expireStats = new Timer(1000, event -> repaint());
    private boolean performanceVisible;
    private long lastPainted;
    private FrameStats stats;
    private boolean adaptiveResolution;
    private boolean reducedFrameRequested;
    private final AdaptiveResolution resolution = new AdaptiveResolution();
    private final Timer restoreQuality = new Timer(200, event -> restoreResolution());
    private final List<Consumer<SceneClick>> clickListeners = new ArrayList<>();
    private Scene displayedScene;
    private float displayedNear;
    private float displayedFar;
    private int displayedScale;
    private int displayedParallelBatches;
    private float displayedFov;
    private int displayedHeight;
    private float fieldOfView;
    private double scaleRemainder;
    private ExecutorService worker;
    private EntityHits visibleHits = new EntityHits();
    private EntityHits spareHits = new EntityHits();
    private Point pointer;
    private BufferedImage front;
    private BufferedImage spare;
    private boolean lightingEnabled = true;
    private int rasterThreads;
    private boolean textureFilteringEnabled = true;
    private boolean busy;
    private long previousTime;
    private long generation;
    private String error;

    //==============
    // Constructors
    //==============

    protected RenderPanel(int width, int height, PerspectiveRenderer renderer) {
        this.renderer = renderer;
        renderer.setTileLoadLimit(12);
        rasterThreads = renderer.getRasterThreads();
        fieldOfView = renderer.getFOV();
        restoreQuality.setRepeats(false);
        expireStats.setRepeats(false);
        setPreferredSize(new Dimension(width, height));
        setBackground(Color.BLACK);

        watchChanges();

        animationTimer = new Timer(delayMillis(animationFps), event -> tick());
        cameraTimer = new Timer(0, event -> cameraTick());
        cameraTimer.setRepeats(false);
    }

    //===========
    // Abstracts
    //===========

    /**
     * Advances live scene state on the event thread. The argument is elapsed time
     * in seconds. A camera-only redraw can skip this step.
     */
    protected abstract void advanceSimulation(double seconds);
    /**
     * Captures the render inputs on the event thread. Copy mutable placement and
     * camera state and keep any shared geometry stable while the worker reads it.
     */
    protected abstract Scene snapshotScene();
    protected abstract void clearInput();

    //=================
    // Default Methods
    //=================

    /** Override for controls that need additional ticks while held. */
    protected boolean hasMovementInput() { return false; }

    /** Apply held input independently of the scene's animation rate. */
    protected void advanceCamera(double seconds) {}

    //===========
    // Overrides
    //===========

    @Override
    public void addNotify() {
        super.addNotify();
        if (animation != null) animation.addListener(animationChanged);
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "e3D-software-renderer");
            t.setDaemon(true);
            return t;
        });
        requestRender();
    }

    @Override
    public void removeNotify() {
        if (animation != null) animation.removeListener(animationChanged);
        stopTimers();
        pending = false;
        clearInput();
        pointer = null;
        generation++;

        // let the one pending frame finish so reattaching cannot race the renderer
        if (worker != null) worker.shutdown();

        expireStats.stop();
        paintTimes.clear();
        super.removeNotify();
    }

    @Override
    protected void processMouseWheelEvent(MouseWheelEvent event) {
        boolean control = event.isControlDown();
        boolean alt = event.isAltDown();
        if (!control && !alt) {
            super.processMouseWheelEvent(event);
            return;
        }

        event.consume();
        requestFocusInWindow();
        double rotation = event.getPreciseWheelRotation();
        if (control && alt) {
            double degrees = fieldOfView + rotation * .1;
            fieldOfView = (float) Math.max(.1, Math.min(120, degrees));
            invalidateFrame();
            return;
        }

        // accumulate fractional trackpad rotations before changing a quality step
        scaleRemainder -= rotation;
        int steps = (int) scaleRemainder;
        if (steps == 0) return;
        scaleRemainder -= steps;

        int current = getRenderScale();
        int scale = Math.max(1, Math.min(120, current + steps));
        setRenderScale(scale);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);

        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (front != null) g.drawImage(front, 0, 0, getWidth(), getHeight(), null);

        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        if (performanceVisible && front != null) drawPerformance(g);

        if (error != null) {
            g.setColor(Color.RED);
            g.drawString(error, 28, 115);
        }

        if (pointer != null) {
            Entity hovered = pick(pointer.x, pointer.y);
            if (hovered != null) drawEntityInfo(g, hovered);
        }

        g.dispose();
    }

    //=========
    // Methods
    //=========

    /**
     * Request a fresh snapshot from any thread. Bursts share one event queue
     * entry and at most one follow-up frame while the worker is busy.
     */
    public final void requestRender() {
        if (!queued.compareAndSet(false, true)) return;

        SwingUtilities.invokeLater(() -> {
            queued.set(false);
            refreshTimers();
            renderLatest();
        });
    }

    /** Reject a pending frame when its scene or render settings change. */
    protected final void invalidateFrame() {
        generation++;
        error = null;
        requestRender();
        repaint();
    }

    protected final void clearFrame() {
        invalidateFrame();
        front = null;
        stats = null;
        displayedScene = null;
        visibleHits.begin(0, 0);
        pointer = null;
    }

    /**
     * Looks up the owner at a panel coordinate in the last displayed frame.
     * Consulting its paired hit map keeps hover aligned while another frame renders.
     */
    public Entity pick(int x, int y) {
        return visibleHits.pick(x, y, getWidth(), getHeight(), 4);
    }

    /** Returns a ray through the displayed pixel, or null outside an available frame. */
    public Ray rayAt(int x, int y) {
        int w = getWidth();
        int h = getHeight();
        if (front == null || displayedScene == null || x < 0 || y < 0 || x >= w || y >= h) return null;

        // match the actual framebuffer even during adaptive resolution changes
        int width = front.getWidth();
        int height = front.getHeight();
        int column = (int) ((x + .5) * ((double) width / w));
        int row = (int) ((y + .5) * ((double) height / h));
        var camera = displayedScene.camera();

        return Ray.fromPixel(camera, column, row, width, height, displayedFov, displayedNear, displayedFar);
    }

    /** Picks mesh geometry at a panel coordinate on the Swing event thread. */
    public RayHit raycast(int x, int y) {
        Ray ray = rayAt(x, y);
        if (ray == null) return null;

        return Raycaster.pick(displayedScene, ray, displayedFov, displayedHeight);
    }

    /** Registers a callback for clicks on a displayed frame, including misses. */
    public void addSceneClickListener(Consumer<SceneClick> listener) {
        clickListeners.add(Objects.requireNonNull(listener));
    }

    public void removeSceneClickListener(Consumer<SceneClick> listener) {
        clickListeners.remove(listener);
    }

    //==================
    // Internal Methods
    //==================

    private void watchChanges() {
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) { requestRender(); }
        });

        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;

            if (!isShowing()) {
                stopTimers();
                clearInput();
                return;
            }

            requestRender();
        });

        // defer sampling until the panel's input listeners have applied the event
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) { requestCameraFrame(); }

            @Override
            public void keyReleased(KeyEvent event) { requestCameraFrame(); }
        });

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                // leave ordinary mouse handling free of geometry queries
                if (clickListeners.isEmpty()) return;

                int x = event.getX();
                int y = event.getY();
                Ray ray = rayAt(x, y);
                if (ray == null) return;

                Entity picked = visibleHits.pick(x, y, getWidth(), getHeight(), 0);
                RayHit hit = Raycaster.pick(displayedScene, ray, displayedFov, displayedHeight);
                var click = new SceneClick(event, picked, ray, hit);
                for (var listener : List.copyOf(clickListeners)) listener.accept(click);
            }

            @Override
            public void mouseMoved(MouseEvent event) {
                Entity previous = (pointer == null) ? null : pick(pointer.x, pointer.y);
                pointer = event.getPoint();

                // hovering only changes the Swing overlay
                if (previous != null || pick(pointer.x, pointer.y) != null) repaint();
            }

            @Override
            public void mousePressed(MouseEvent event) {
                hideHover();
                if (SwingUtilities.isMiddleMouseButton(event)) requestRender();
            }

            @Override
            public void mouseExited(MouseEvent event) { hideHover(); }

            @Override
            public void mouseDragged(MouseEvent event) { requestCameraFrame(); }
        };

        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(event -> requestCameraFrame());
    }

    private void hideHover() {
        if (pointer == null) return;

        boolean visible = pick(pointer.x, pointer.y) != null;
        pointer = null;
        if (visible) repaint();
    }

    private void drawPerformance(Graphics2D graphics) {
        long now = System.nanoTime();

        // hover, exposure and overlay repaints reuse the same frame
        if (lastPainted != framesPresented) {
            lastPainted = framesPresented;
            paintTimes.addLast(now);
            expireStats.restart();
        }

        while (!paintTimes.isEmpty() && now - paintTimes.getFirst() >= 1_000_000_000L) {
            paintTimes.removeFirst();
        }

        String timing = String.format(Locale.ROOT, "%d FPS   %.2f ms", paintTimes.size(), stats.renderMillis());
        if (rasterThreads > 1) timing += "   " + displayedParallelBatches + " parallel batches";
        String size = front.getWidth() + " × " + front.getHeight();
        String view = String.format(Locale.ROOT, "%s   Q %d   %.1f° FOV", size, displayedScale, displayedFov);
        var position = displayedScene.camera().position;
        var angles = displayedScene.camera().getEulerDegrees();
        String location = String.format(
            Locale.ROOT,
            "Pos XYZ  %.2f  %.2f  %.2f",
            position.x,
            position.y,
            position.z
        );
        String rotation = String.format(
            Locale.ROOT,
            "Rot Yaw %.1f°  Pitch %.1f°  Roll %.1f°",
            angles.y,
            angles.x,
            angles.z
        );

        String work = stats.entities() + " entities   " + stats.meshesCulled() + " meshes culled";
        String geometry = stats.triangles() + " triangles   " + stats.fragments() + " fragments";
        String tiles = stats.residentTiles() + " tiles" + ((stats.pendingTiles()) ? " (loading)" : "");
        String details = String.format(Locale.ROOT, "%.2f ms snapshot   %s", stats.snapshotMillis(), tiles);
        if (stats.resolutionMultiplier() < 1) {
            view += String.format(Locale.ROOT, "   Auto %.1f%%", stats.resolutionMultiplier() * 100);
        }

        String[] rows = { timing, view, work, geometry, details, location, rotation };
        graphics.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        var metrics = graphics.getFontMetrics();
        int width = 0;
        for (String row : rows) width = Math.max(width, metrics.stringWidth(row));

        int spacing = metrics.getHeight() + 2;
        graphics.setColor(new Color(0, 0, 0, 190));
        graphics.fillRoundRect(8, 8, width + 16, spacing * rows.length + 10, 8, 8);
        graphics.setColor(Color.WHITE);
        int baseline = 13 + metrics.getAscent();
        for (String row : rows) {
            graphics.drawString(row, 16, baseline);
            baseline += spacing;
        }
    }

    private int renderScale(long area) {
        long budget = (renderPixelLimit == 0) ? area : renderPixelLimit;
        int scale = (int) Math.round(Math.sqrt(budget / 144.0));
        return Math.max(1, Math.min(120, scale));
    }

    private void drawEntityInfo(Graphics2D graphics, Entity entity) {
        List<String> rows = new ArrayList<>();
        boolean named = entity.name != null && !entity.name.isBlank();
        String fallback = (entity.model instanceof Line3D) ? "Line" : "Entity";
        rows.add((named) ? entity.name : fallback);

        if (entity.properties != null) {
            entity.properties.forEach((key, value) -> rows.add(key + "  " + value));
        }

        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        var metrics = graphics.getFontMetrics();
        int rowHeight = metrics.getHeight();
        int widest = rows.stream().mapToInt(metrics::stringWidth).max().orElse(0);
        int w = Math.min(getWidth(), widest + 24);
        int h = Math.min(getHeight(), rows.size() * rowHeight + 16);

        int x = pointer.x + 15;
        int y = pointer.y + 18;
        if (x + w > getWidth()) x = Math.max(0, pointer.x - w - 12);
        if (y + h > getHeight()) y = Math.max(0, pointer.y - h - 12);

        graphics.setColor(new Color(12, 20, 32, 235));
        graphics.fillRoundRect(x, y, w, h, 12, 12);
        graphics.clipRect(x, y, w, h);

        int baseline = y + 8 + metrics.getAscent();
        graphics.setColor(new Color(121, 218, 255));
        for (String row : rows) {
            graphics.drawString(row, x + 12, baseline);
            graphics.setColor(Color.WHITE);
            baseline += rowHeight;
        }
    }

    private void restoreResolution() {
        // a held key can have a longer tick interval than the idle timeout
        if (hasMovementInput() && cameraTimer.isRunning()) {
            restoreQuality.restart();
            return;
        }

        resolution.reset();
        if (reducedFrameRequested && isShowing() && error == null) renderLatest();
    }

    private void stopTimers() {
        restoreQuality.stop();
        resolution.reset();
        animationTimer.stop();
        cameraTimer.stop();
        cameraQueued = false;
        nextCameraTime = 0;
    }

    private void refreshTimers() {
        if (!isShowing() || error != null) {
            stopTimers();
            return;
        }

        if (!isAnimationEnabled()) {
            animationTimer.stop();
        }
        else if (!animationTimer.isRunning()) {
            previousTime = System.nanoTime();
            animationTimer.start();
        }

        if (hasMovementInput()) requestCameraFrame();
    }

    private void requestCameraFrame() {
        if (cameraQueued || cameraTimer.isRunning() || !isShowing() || error != null) return;

        // the first event after idle is due immediately. Later events share the
        // time remaining until the next deadline, even if they arrive in bursts.
        lastCameraTime = System.nanoTime();
        if (nextCameraTime != 0 && nextCameraTime > lastCameraTime) {
            scheduleCameraTick();
            return;
        }

        // a due frame needs only the current input dispatch to finish. bypass
        // the timer thread and coalesce any other input already in the queue.
        cameraQueued = true;
        SwingUtilities.invokeLater(() -> {
            if (!cameraQueued) return;

            cameraQueued = false;
            cameraTick();
        });
    }

    private void scheduleCameraTick() {
        long remaining = (nextCameraTime == 0) ? 0 : Math.max(0, nextCameraTime - System.nanoTime());
        int delay = (int) ((remaining + 999_999L) / 1_000_000L);
        cameraTimer.setInitialDelay(delay);
        cameraTimer.restart();
    }

    /**
     * Advances held input on its own clock. Changing the animation rate therefore
     * does not determine how often movement is integrated.
     */
    private void cameraTick() {
        if (!isShowing() || error != null) return;

        long now = System.nanoTime();
        long period = 1_000_000_000L / cameraFps;
        double seconds = (now - lastCameraTime) / 1e9;
        lastCameraTime = now;

        // compensate for Swing timer rounding but never replay missed frames
        if (nextCameraTime == 0 || now - nextCameraTime >= period) nextCameraTime = now;
        nextCameraTime += period;

        try {
            advanceCamera(seconds);
            if (adaptiveResolution) restoreQuality.restart();
            if (hasMovementInput()) scheduleCameraTick();
            renderLatest();
        }
        catch (RuntimeException failure) {
            reportFailure(failure);
        }
    }

    private void tick() {
        refreshTimers();
        if (!animationTimer.isRunning()) return;

        long now = System.nanoTime();
        double seconds = (now - previousTime) / 1e9;
        previousTime = now;

        try {
            advanceSimulation(seconds);

            // a faster camera tick will include the latest scene in its snapshot
            if ((!cameraQueued && !cameraTimer.isRunning()) || cameraFps < animationFps) renderLatest();
        }
        catch (RuntimeException failure) {
            reportFailure(failure);
        }
    }

    /**
     * Coalesces requests while the worker is busy. One pending flag represents
     * all changes since the last snapshot. On completion the next snapshot uses
     * the latest state instead of replaying stale frames.
     */
    private void renderLatest() {
        if (!isShowing() || error != null || getWidth() <= 0 || getHeight() <= 0) return;

        // sample live state only when the renderer is ready to use it
        if (busy) {
            pending = true;
            return;
        }

        pending = false;
        try {
            requestFrame();
        }
        catch (RuntimeException failure) {
            reportFailure(failure);
        }
    }

    private void finishFrame() {
        busy = false;
        if (pending) renderLatest();
    }

    private void reportFailure(RuntimeException failure) {
        stopTimers();
        failure.printStackTrace();
        error = "Render failed: " + failure.getMessage();
        repaint();
    }

    /**
     * Captures the scene and render settings together on the event thread. The
     * worker draws into a spare image while Swing displays the front image. Only
     * the event thread publishes the result and makes the old front reusable.
     */
    private void requestFrame() {
        int viewportWidth = getWidth();
        int viewportHeight = getHeight();
        double area = (double) viewportWidth * viewportHeight;
        double scale = 1;
        if (renderPixelLimit > 0 && area > renderPixelLimit) {
            // scaling both dimensions by s multiplies the area by s squared.
            // a quarter of the pixel budget therefore halves each dimension.
            scale = Math.sqrt(renderPixelLimit / area);
        }

        boolean interactive = adaptiveResolution && restoreQuality.isRunning();
        double multiplier = (interactive) ? resolution.getScale() : 1;
        reducedFrameRequested = multiplier < 1;
        scale *= multiplier;
        int width = Math.max(1, (int) (viewportWidth * scale));
        int height = Math.max(1, (int) (viewportHeight * scale));

        BufferedImage target = spare;
        if (target == null || target.getWidth() != width || target.getHeight() != height) {
            target = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        }

        long snapshotStart = System.nanoTime();
        Scene frame = snapshotScene();
        double snapshotMillis = (System.nanoTime() - snapshotStart) / 1e6;
        final BufferedImage next = target;

        long requestedGeneration = generation;
        int frameScale = renderScale((long) viewportWidth * viewportHeight);
        float frameFov = fieldOfView;
        boolean frameLighting = lightingEnabled;
        int frameThreads = rasterThreads;
        boolean frameFiltering = textureFilteringEnabled;
        EntityHits nextHits = spareHits;

        spare = null;
        busy = true;
        worker.execute(() -> {
            try {
                renderer.setRasterThreads(frameThreads);
                renderer.setFOV(frameFov);
                renderer.setLightingEnabled(frameLighting);
                renderer.setTextureFilteringEnabled(frameFiltering);
                long start = System.nanoTime();
                renderer.render(frame, next, viewportWidth, viewportHeight, true, false, nextHits);
                double elapsed = (System.nanoTime() - start) / 1e6;
                boolean refine = renderer.hasPendingTiles();
                int frameBatches = renderer.getParallelBatches();
                float frameNear = renderer.getNearPlaneDist();
                float frameFar = renderer.getFarPlaneDist();
                FrameStats measured = new FrameStats(
                    snapshotMillis,
                    elapsed,
                    frame.entities().size(),
                    renderer.meshesCulled,
                    renderer.trianglesDrawn,
                    renderer.pixelsDrawn,
                    renderer.getResidentTileCount(),
                    refine,
                    multiplier
                );

                SwingUtilities.invokeLater(() -> {
                    // a scene or settings change may have invalidated this frame in flight.
                    // recycle a stale result without replacing the displayed image.
                    if (requestedGeneration == generation) {
                        spare = front;
                        front = next;
                        framesPresented++;
                        stats = measured;
                        if (interactive && restoreQuality.isRunning() && !refine) {
                            resolution.sample(elapsed + snapshotMillis, cameraFps);
                        }
                        if (refine) pending = true;
                        displayedScene = frame;
                        displayedNear = frameNear;
                        displayedFar = frameFar;
                        displayedScale = frameScale;
                        displayedParallelBatches = frameBatches;
                        displayedFov = frameFov;
                        displayedHeight = viewportHeight;
                        // publish the image and its hit map together on the event thread
                        spareHits = visibleHits;
                        visibleHits = nextHits;
                    }
                    else spare = next;

                    finishFrame();
                    repaint();
                });
            }
            catch (RuntimeException failure) {
                SwingUtilities.invokeLater(() -> {
                    if (requestedGeneration == generation) reportFailure(failure);
                    finishFrame();
                    repaint();
                });
            }
        });
    }

    //=========
    // Getters
    //=========

    public final boolean isAnimationEnabled() {
        return continuous || (animation != null && animation.isActive());
    }

    public int getAnimationFps() { return animationFps; }
    public int getCameraFps() { return cameraFps; }
    public boolean isContinuousRendering() { return continuous; }
    public int getRenderScale() { return renderScale((long) getWidth() * getHeight()); }
    public long getRenderPixelLimit() { return renderPixelLimit; }
    public long getFramesPresented() { return framesPresented; }

    public Dimension getRenderSize() {
        if (front == null) return new Dimension();
        return new Dimension(front.getWidth(), front.getHeight());
    }

    public int getParallelBatches() { return (front == null) ? 0 : displayedParallelBatches; }
    public int getRasterThreads() { return rasterThreads; }
    public boolean isTextureFilteringEnabled() { return textureFilteringEnabled; }
    public boolean isLightingEnabled() { return lightingEnabled; }
    public final float getFieldOfView() { return fieldOfView; }
    public boolean isPerformanceVisible() { return performanceVisible; }
    public double getRenderMillis() { return (stats == null) ? 0 : stats.renderMillis(); }
    public FrameStats getFrameStats() { return stats; }
    public boolean isAdaptiveResolution() { return adaptiveResolution; }

    //=========
    // Setters
    //=========

    protected final void setSceneAnimation(SceneAnimation next) {
        if (animation == next) return;

        // only displayable panels should be retained by a long-lived scene
        if (isDisplayable() && animation != null) animation.removeListener(animationChanged);
        animation = next;
        if (isDisplayable() && animation != null) animation.addListener(animationChanged);

        requestRender();
    }

    public void setAnimationFps(int fps) {
        configureRate(animationTimer, fps);
        animationFps = fps;
    }

    public void setAdaptiveResolution(boolean enabled) {
        if (adaptiveResolution == enabled) return;

        adaptiveResolution = enabled;
        restoreQuality.stop();
        resolution.reset();
        invalidateFrame();
    }

    public void setCameraFps(int fps) {
        validateRate(fps);
        cameraFps = fps;
        resolution.reset();
        nextCameraTime = 0;
        if (cameraTimer.isRunning()) scheduleCameraTick();
    }

    public void setContinuousRendering(boolean enabled) {
        if (continuous == enabled) return;

        continuous = enabled;
        refreshTimers();
        requestRender();
    }

    public void setRenderScale(int scale) {
        if (scale < 1 || scale > 120) throw new IllegalArgumentException("Render scale must be 1 to 120");

        setRenderPixelLimit(144L * scale * scale);
    }

    public void setRenderPixelLimit(long pixels) {
        if (pixels < 0) throw new IllegalArgumentException("Pixel limit must be nonnegative");
        if (renderPixelLimit == pixels) return;

        long previous = renderPixelLimit;
        renderPixelLimit = pixels;
        resolution.reset();
        firePropertyChange("renderPixelLimit", previous, pixels);
        invalidateFrame();
    }

    public void setPerformanceVisible(boolean visible) {
        if (performanceVisible == visible) return;

        performanceVisible = visible;
        expireStats.stop();
        paintTimes.clear();
        lastPainted = framesPresented;
        repaint();
    }

    public void setRasterThreads(int count) {
        if (count < 1 || count > PerspectiveRenderer.MAX_RASTER_THREADS) {
            throw new IllegalArgumentException("Invalid raster thread count");
        }
        if (count == rasterThreads) return;

        rasterThreads = count;
        invalidateFrame();
    }

    public void setTextureFilteringEnabled(boolean enabled) {
        if (textureFilteringEnabled == enabled) return;

        textureFilteringEnabled = enabled;
        invalidateFrame();
    }

    public void setLightingEnabled(boolean enabled) {
        if (lightingEnabled == enabled) return;

        // discard any frame still rendering with the previous lighting setting
        lightingEnabled = enabled;
        invalidateFrame();
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static void configureRate(Timer timer, int fps) {
        int delay = delayMillis(fps);
        timer.setDelay(delay);
        timer.setInitialDelay(delay);

        if (timer.isRunning()) timer.restart();
    }

    private static void validateRate(int fps) {
        if (fps < 1 || fps > 1000) throw new IllegalArgumentException("FPS must be between 1 and 1000");
    }

    private static int delayMillis(int fps) {
        validateRate(fps);
        return Math.round(1000f / fps);
    }

}
