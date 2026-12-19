package e3D.rendering;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.function.IntConsumer;

import e3D.entity.Entity;
import e3D.interaction.EntityHits;
import e3D.interaction.LineHits;
import e3D.interaction.Ray;
import e3D.interaction.Raycaster;
import e3D.interaction.RayHit;
import e3D.math.Matrix4;
import e3D.math.Vector3;
import e3D.math.Vertex;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Line3D;
import e3D.rendering.models.Model;
import e3D.rendering.models.Particles;
import e3D.rendering.models.Triangle;
import e3D.rendering.models.WorldLabel;
import e3D.RenderLayer;
import e3D.Scene;

/**
 * CPU triangle pipeline from local geometry through world, camera and clip
 * coordinates to depth-tested pixels. The camera looks along local negative Z.
 * Follow {@link Matrix4#composeTRS}, {@link Matrix4#lookAt} and {@link Matrix4#projection}
 * for the three transforms, then {@code drawTriangle}, {@code project} and {@code rasterize}.
 */
public class PerspectiveRenderer {
    
    //===============
    // Static Fields
    //===============

    public static final int MAX_RASTER_THREADS = 16;
    private static final int BATCH_LIMIT = 2048;
    private static final int SAMPLES_PER_THREAD = 32768;

    //==============================
    // Static Classes/Enums/Records
    //==============================
    
    private record DrawCall(
        Model model,
        Triangle triangle,
        Matrix4 transform,
        Matrix4 normalTransform,
        Matrix4 mvp,
        TextureData texture,
        double distance,
        Vector3 center,
        Entity owner
    ){}
    
    /** Shared daemon workers are initialized only on the first sufficiently large batch. */
    private static final class Workers {

        //===============
        // Static Fields
        //===============

        static final ForkJoinPool pool = new ForkJoinPool(MAX_RASTER_THREADS - 1);

    }

    /** A stripe pauses at its first missing texel so tile reads can follow submission order. */
    private static final class Stripe {

        //========
        // Fields
        //========

        int face;
        int row = -1;
        double u;
        double v;
        long drawn;

    }

    /** Reusable projected vertices. The clipping scratch arrays change on every face. */
    private static final class RasterFace {

        //========
        // Fields
        //========

        final double[] a = new double[7];
        final double[] b = new double[7];
        final double[] c = new double[7];
        int left;
        int right;
        int top;
        int bottom;
        double inverseArea;
        TextureData texture;
        MipMap filter;
        int color;
        float opacity;

    }

    private final class TextureData {
        
        //========
        // Fields
        //========
        
        final int width;
        final int height;
        final int[] pixels;
        final boolean alpha;
        private MipMap mipMap;
        private final TiledTexture.Source source;
        
        //==============
        // Constructors
        //==============
        
        TextureData(BufferedImage image) {
            source = (image instanceof TiledTexture tiled) ? tiled.source : null;
            width = image.getWidth();
            height = image.getHeight();
            pixels = image.getRGB(0, 0, width, height, null, 0, width);
            
            boolean found = false;
            
            for (int pixel : pixels) {
                if ((pixel >>> 24) != 255) {
                    found = true;
                    break;
                }
            }
            
            alpha = found;
        }
        
        //=========
        // Methods
        //=========
        
        MipMap filter(double[] a, double[] b, double[] c, double inverseArea) {
            // billboards and alpha masks keep exact texels for color and hit testing
            if (alpha) return null;
            if (mipMap == null) mipMap = new MipMap(width, height, pixels, source, tiles);

            mipMap.select(a, b, c, inverseArea, textureFilteringEnabled);
            return mipMap;
        }

        int sample(double u, double v) {
            u = u - Math.floor(u);
            
            int x = Math.min(width - 1, (int) (u * width)), y = Math.max(0, Math.min(height - 1, (int) (v * height)));
            
            return pixels[y * width + x];
        }
        
    }
    
    //========
    // Fields
    //========
    
    private int rasterThreads = 1;
    private int parallelBatches;
    private boolean batching;
    private final List<RasterFace> batch = new ArrayList<>();
    private int queued;
    private long samples;

    private final TileCache tiles = new TileCache();
    private int tileLoadLimit = Integer.MAX_VALUE;
    private final TreeSet<Integer> orders = new TreeSet<>();
    private final BitSet candidates = new BitSet();
    private final LineLayer lines = new LineLayer();
    private Entity owner;
    private EntityHits hits;
    private boolean cacheBackground;
    private BackgroundKey previousBackground;
    private int[] backgroundPixels;
    private float[] backgroundDepth;
    private boolean backgroundReady;
    private int width;
    private int height;
    private int[] pixels;
    private float[] depth;
    private final SurfaceOverlay surface;
    private int surfaceFace = -1;
    private float fov = 45;
    private float near = .005f;
    private float far = 1000;
    private boolean lightingEnabled = true;
    private boolean textureFilteringEnabled = true;
    private int clearColor;
    private Vector3 light = new Vector3(-.5f, .7f, 1).normalize();
    private Matrix4 projection = new Matrix4();
    private Matrix4 view = new Matrix4();
    private Matrix4 viewProjection;
    private final double[][] clipA = new double[16][7];
    private final double[][] clipB = new double[16][7];
    private final double[][] screen = new double[3][7];
    private final double[][] world = new double[3][3];
    private final List<DrawCall> translucent = new ArrayList<>();
    private final Map<BufferedImage, TextureData> textures = new WeakHashMap<>();
    private BufferedImage supersampled;
    private boolean blend;
    private double pixelScale;
    private double focalPixels;
    public long meshesCulled;
    public long trianglesDrawn;
    public long pixelsDrawn;
    
    //==============
    // Constructors
    //==============
    
    public PerspectiveRenderer(int width, int height) { this(width, height, null); }
    public PerspectiveRenderer(int width, int height, SurfaceOverlay surface) {
        this.surface = surface;
        onScreenResized(width, height);
    }
    
    //=========
    // Methods
    //=========
    
    /** Builds a world ray for a framebuffer pixel using the current projection settings. */
    public Ray rayAt(Camera camera, int x, int y, int width, int height) {
        return Ray.fromPixel(camera, x, y, width, height, fov, near, far);
    }

    /** Returns the highest-priority facing mesh hit at a framebuffer pixel, or null. */
    public RayHit raycast(Scene scene, int x, int y, int width, int height) {
        Ray ray = rayAt(scene.camera(), x, y, width, height);
        return Raycaster.pick(scene, ray, fov, height);
    }

    public void onScreenResized(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }
    
    public void render(
        Camera camera,
        List<? extends Entity> entities,
        BufferedImage canvas,
        int screenWidth,
        int screenHeight,
        boolean enableBlend,
        boolean ssaa
    ){
        render(camera, entities, canvas, screenWidth, screenHeight, enableBlend, ssaa, null);
    }

    public void render(
        Camera camera,
        List<? extends Entity> entities,
        BufferedImage canvas,
        int screenWidth,
        int screenHeight,
        boolean enableBlend,
        boolean ssaa,
        EntityHits picking
    ){
        Scene scene = new Scene(camera, entities);
        render(scene, canvas, screenWidth, screenHeight, enableBlend, ssaa, picking);
    }

    /**
     * Draws a complete frame synchronously. The canvas supplies the output dimensions.
     * Use a packed INT_RGB or INT_ARGB image and keep the scene stable until this returns.
     * The renderer reuses scratch arrays, so only one thread may render with it at a time.
     */
    public void render(Scene scene, BufferedImage canvas) {
        render(scene, canvas, canvas.getWidth(), canvas.getHeight(), true, false, null);
    }

    public void render(
        Scene scene,
        BufferedImage canvas,
        int screenWidth,
        int screenHeight,
        boolean enableBlend,
        boolean ssaa,
        EntityHits picking
    ){
        Camera camera = scene.camera();
        List<? extends Entity> entities = scene.entities();
        clearColor = scene.background().getRGB();
        hits = picking;
        if (canvas == null || screenWidth <= 0 || screenHeight <= 0) {
            if (hits != null) hits.begin(0, 0);
            return;
        }
        
        BufferedImage target = canvas;
        
        if (ssaa) {
            int w = canvas.getWidth() * 2, h = canvas.getHeight() * 2;
            if (supersampled == null || supersampled.getWidth() != w || supersampled.getHeight() != h) {
                supersampled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            }
            
            target = supersampled;
        }
        
        if (target.getType() != BufferedImage.TYPE_INT_ARGB && target.getType() != BufferedImage.TYPE_INT_RGB) {
            throw new IllegalArgumentException("Use an INT_ARGB or INT_RGB framebuffer");
        }
        
        width = target.getWidth();
        height = target.getHeight();
        pixelScale = (double) height / screenHeight;
        pixels = ((DataBufferInt) target.getRaster().getDataBuffer()).getData();
        
        if (depth == null || depth.length != width * height) {
            depth = new float[width * height];
        }

        tiles.begin(tileLoadLimit);
        parallelBatches = 0;
        meshesCulled = trianglesDrawn = pixelsDrawn = 0;
        blend = enableBlend;
        projection = Matrix4.projection(fov, (float) width / height, near, far);
        view = camera.getViewMatrix();
        focalPixels = .5 * screenHeight * projection.m11;
        // column vectors read right to left. view moves the world into camera space,
        // then projection encodes distance in w. both matrices are shared by every entity.
        viewProjection = projection.multiply(view);
        
        translucent.clear();
        
        if (hits != null) hits.begin(width, height);
        lines.begin(width, height);
        orders.clear();
        for (Entity root : entities) {
            if (root.getParent() == null) collectOrders(root, null);
        }

        // even an empty scene must clear the previous frame and invalidate its cache
        int firstOrder = (orders.isEmpty()) ? 0 : orders.first();
        int start = prepareBackground(scene, entities, firstOrder);
        for (int order : orders) {
            if (order != firstOrder) {
                // keep color and pick owners where the upper layer has no coverage
                lines.nextPass(depth);
                Arrays.fill(depth, Float.POSITIVE_INFINITY);
            }

            for (int i = 0; i < entities.size(); i++) {
                Entity root = entities.get(i);
                if (root.getParent() != null) continue;

                boolean cached = order == firstOrder && i < start;
                if (cached && root.getChildren().isEmpty()) continue;

                renderTree(camera, root, null, null, order, cached);
            }

            // apply the sky to distant opaque surfaces after restoring any cached geometry
            if (order == firstOrder && scene.sky() != null) {
                scene.sky().composite(pixels, depth, width, height, new Matrix4(view), new Matrix4(projection));
            }
            compositePass(camera);
        }

        tiles.finish(backgroundReady);

        hits = null;

        if (ssaa) {
            Graphics2D g = canvas.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(target, 0, 0, canvas.getWidth(), canvas.getHeight(), null);
            g.dispose();
        }
    }

    //==================
    // Internal Methods
    //==================

    /** Discover only occupied orders so several visibility groups can share one depth pass. */
    private void collectOrders(Entity node, RenderLayer inherited) {
        if (node.hidden) return;

        RenderLayer layer = (node.getLayer() == null) ? inherited : node.getLayer();
        if (node.model != null && (layer == null || layer.isVisible())) {
            orders.add((layer == null) ? 0 : layer.getOrder());
        }

        List<Entity> children = node.getChildren();
        for (int i = 0; i < children.size(); i++) collectOrders(children.get(i), layer);
    }

    /** Finish blending before a higher order starts a fresh depth buffer. */
    private void compositePass(Camera camera) {
        owner = null;
        lines.sort();
        // blending depends on order. center depth is an approximation for triangles
        // that intersect or span a large range of distances.
        translucent.sort(Comparator.comparingDouble((DrawCall d) -> d.distance).reversed());
        
        for (DrawCall call : translucent) {
            // interleave individual line pixels with the existing back-to-front draw order
            // a point at view z = -distance has w = distance. divide its projected z by w
            // to compare the sort key with the depth already stored for each line sample.
            double limit = (call.distance > 0)
                ? -projection.m22 + projection.m23 / call.distance
                : Double.NEGATIVE_INFINITY
            ;
            pixelsDrawn += lines.compositeUntil(limit, pixels, depth, blend, hits);

            owner = call.owner;
            if (call.model instanceof Particles particles) {
                drawParticle(particles, call.center, call.texture);
            }
            else {
                drawTriangle(
                    camera,
                    call.model,
                    call.triangle,
                    call.transform,
                    call.normalTransform,
                    call.mvp,
                    call.texture
                );
            }
        }
        pixelsDrawn += lines.compositeUntil(Double.NEGATIVE_INFINITY, pixels, depth, blend, hits);
        translucent.clear();
        owner = null;
    }

    /**
     * Returns the first entity still to draw. A repeated key lets us save the first
     * mesh on a stationary frame and reuse it on later frames. Restoring its depth
     * keeps objects behind that mesh hidden even when they move.
     */
    private int prepareBackground(Scene scene, List<? extends Entity> entities, int order) {
        Camera camera = scene.camera();
        Scene.Sky sky = scene.sky();
        Entity first = (entities.isEmpty()) ? null : entities.get(0);
        BackgroundKey key = null;
        boolean eligible = cacheBackground && first != null && first.getParent() == null && !first.hidden;
        Model selected = null;
        if (eligible && inPass(first.getLayer(), order)) {
            selected = (first.lod == null)
                ? first.model
                : first.selectModel(view, first.getLocalTransform(), focalPixels)
            ;
        }

        if (canCache(selected)) {
            Object layer = (surface == null) ? null : surface.cacheKey(first);
            if (sky != null) layer = Arrays.asList(layer, sky);
            key = new BackgroundKey(
                first,
                selected,
                clearColor,
                viewProjection,
                width,
                height,
                lightingEnabled,
                light,
                layer
            );
        }

        // color and depth must be restored together so moving objects still pass the same depth tests
        boolean stationary = key != null && key.equals(previousBackground);
        if (stationary && backgroundReady) {
            System.arraycopy(backgroundPixels, 0, pixels, 0, width * height);
            System.arraycopy(backgroundDepth, 0, depth, 0, width * height);
            if (hits != null) hits.restoreSurface(depth, meshOwner(first));
            return 1;
        }

        Arrays.fill(pixels, clearColor);
        if (sky != null) sky.paint(pixels, width, height, new Matrix4(view), new Matrix4(projection));
        Arrays.fill(depth, Float.POSITIVE_INFINITY);
        previousBackground = key;
        backgroundReady = false;

        // avoid copying an entire framebuffer while the camera is moving
        if (!stationary) return 0;

        Matrix4 transform = Matrix4.composeTRS(first.position, first.rotation, first.scale);
        owner = first;
        renderModel(camera, selected, transform, first);

        // transparent geometry must be sorted with the rest of the scene on each frame
        if (!translucent.isEmpty() || tiles.isPending()) return 1;

        int size = width * height;
        if (backgroundPixels == null || backgroundPixels.length != size) {
            backgroundPixels = new int[size];
            backgroundDepth = new float[size];
        }

        System.arraycopy(pixels, 0, backgroundPixels, 0, size);
        System.arraycopy(depth, 0, backgroundDepth, 0, size);
        tiles.captureBackground();
        backgroundReady = true;
        return 1;
    }

    /**
     * Carries the world transform down the tree once per node. A child point
     * first moves into the parent's coordinates and then into the world.
     * Keeping the full product preserves shear from nonuniform parent scale.
     */
    private void renderTree(
        Camera camera,
        Entity node,
        Matrix4 parentWorld,
        RenderLayer inherited,
        int order,
        boolean skipMesh
    ){
        // hidden entities suppress the subtree, while an absent model is a transform group
        if (node.hidden) return;

        // a child with an explicit layer can still need a hidden layer's transform
        RenderLayer layer = (node.getLayer() == null) ? inherited : node.getLayer();
        boolean draw = !skipMesh && node.model != null && inPass(layer, order);
        if (!draw && node.getChildren().isEmpty()) return;

        Matrix4 local = node.getLocalTransform();
        Matrix4 world = (parentWorld == null) ? local : parentWorld.multiply(local);
        if (draw) {
            owner = node;
            Model selected = node.selectModel(view, world, focalPixels);
            renderModel(camera, selected, world, node);
        }

        // model bounds exclude child entities, which can extend into the view independently
        List<Entity> children = node.getChildren();
        for (int i = 0; i < children.size(); i++) {
            renderTree(camera, children.get(i), world, layer, order, false);
        }
    }

    /**
     * Traverses geometry under one entity transform. The model matrix places local
     * vertices in the world. The combined model-view-projection matrix (MVP) takes
     * the same vertices directly to clip space. Child models share the placement
     * and pick owner, so each child starts from the same model matrix.
     */
    private void renderModel(Camera camera, Model model, Matrix4 transform, Entity settings) {
        if (!model.visible) return;
        
        Matrix4 mvp = viewProjection.multiply(transform), inverse;
        try {
            // a collapsed axis (zero scale) has no inverse for transforming normals
            inverse = transform.inverse();
        }
        catch (IllegalArgumentException singular) {
            return;
        }
        
        for (Model child : model.childModels) {
            renderModel(camera, child, transform, null);
        }
        
        if (model instanceof Particles particles) renderParticles(particles, mvp);
        if (model instanceof Line3D line) drawLineModel(line, mvp);
        
        // children and pixel-sized markers have independent footprints
        if (model.isMeshOutside(mvp)) {
            meshesCulled++;
            return;
        }

        double focalLength = .5 * height * projection.m11;
        boolean overlay = surface != null && settings != null && model == settings.model
            && surface.begin(settings, camera, width, height, focalLength, near);

        BufferedImage previousImage = null;
        TextureData texture = null;
        var index = model.getMeshIndex();
        if (index != null) index.selectVisible(mvp, candidates);

        int start = (index == null) ? 0 : candidates.nextSetBit(0);
        int size = model.triangles.size();
        // legacy overlays can rely on project and markSurface alternating per face
        batching = rasterThreads > 1 && model.drawFilled && (!overlay || surface instanceof SurfaceOverlay.Parallel);
        try {
            // restore source order for depth ties, tile requests and face-indexed overlays
            for (int face = start; face >= 0 && face < size;) {
                Triangle triangle = model.triangles.get(face);
                if (overlay) surfaceFace = face;
                face = (index == null) ? face + 1 : candidates.nextSetBit(face + 1);
                BufferedImage image = (triangle.texture != null) ? triangle.texture : model.texture;
                // adjacent mesh triangles usually share the same texture
                if (image != previousImage) {
                    texture = (image == null) ? null : textures.computeIfAbsent(image, TextureData::new);
                    previousImage = image;
                }

                Color color = (triangle.color == null) ? Color.WHITE : triangle.color;
            
                if (model.opacity < 1 || color.getAlpha() < 255 || (texture != null && texture.alpha)) {
                    Vector3 c = transform.multiply(triangle.v0.pos.add(triangle.v1.pos).add(triangle.v2.pos).div(3));
                    double distance = -view.multiply(c).z;
                    translucent.add(new DrawCall(model, triangle, transform, inverse, mvp, texture, distance, null, owner));
                }
                else {
                    drawTriangle(camera, model, triangle, transform, inverse, mvp, texture);
                }
            }
            flushBatch();
        }
        finally {
            batching = false;
            if (queued != 0) clearBatch();
        }

        if (overlay) {
            surfaceFace = -1;
            compositeSurface();
        }
    }

    private void compositeSurface() {
        int size = width * height;
        int count = Math.min(rasterThreads, size / SAMPLES_PER_THREAD);
        if (!(surface instanceof SurfaceOverlay.Parallel overlay)) {
            surface.composite(pixels);
            return;
        }
        if (count < 2) {
            overlay.composite(pixels, 0, size);
            return;
        }

        // contiguous ranges keep the final color and coverage reads sequential
        runWorkers(count, index -> {
            int start = (int) ((long) index * size / count);
            int end = (int) ((long) (index + 1) * size / count);
            overlay.composite(pixels, start, end);
        });
    }

    /**
     * Prepares one face for rasterization. Positions in world space let us compare
     * the face to the camera and light. Each clip-space row then carries seven values
     * {@code [x, y, z, w, u, v, brightness]}. Keep these together when cutting edges
     * so a new vertex samples the same part of the image as the edge it replaces.
     */
    private void drawTriangle(Camera camera, Model model, Triangle triangle, Matrix4 transform, Matrix4 inverse,
        Matrix4 mvp, TextureData texture) {
        for (int i = 0; i < 3; i++) {
            Vector3 p = ((i == 0) ? triangle.v0 : (i == 1) ? triangle.v1 : triangle.v2).pos;
            world[i][0] = transform.m00 * p.x + transform.m01 * p.y + transform.m02 * p.z + transform.m03;
            world[i][1] = transform.m10 * p.x + transform.m11 * p.y + transform.m12 * p.z + transform.m13;
            world[i][2] = transform.m20 * p.x + transform.m21 * p.y + transform.m22 * p.z + transform.m23;
        }
        
        // two edges span the face. their cross product is perpendicular to both and
        // its length is twice the area. collinear vertices cannot cover a triangle.
        double ax = world[1][0] - world[0][0], ay = world[1][1] - world[0][1], az = world[1][2] - world[0][2];
        double bx = world[2][0] - world[0][0], by = world[2][1] - world[0][1], bz = world[2][2] - world[0][2];
        double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1e-15) return;
        
        // the dot product is positive when the normal points toward the viewer.
        // swapping two corners reverses the normal and therefore the visible side.
        double facing = nx * (camera.position.x - world[0][0]) + ny * (camera.position.y - world[0][1]) + nz * (camera.position.z - world[0][2]);
        if (!triangle.alwaysFaceCamera && ((model.insideOut) ? facing >= 0 : facing <= 0)) return;
        
        nx /= length;
        ny /= length;
        nz /= length;
        
        for (int i = 0; i < 3; i++) {
            Vertex v = (i == 0) ? triangle.v0 : (i == 1) ? triangle.v1 : triangle.v2;
            Vector3 p = v.pos;
            double[] out = clipA[i];
            out[0] = mvp.m00 * p.x + mvp.m01 * p.y + mvp.m02 * p.z + mvp.m03;
            out[1] = mvp.m10 * p.x + mvp.m11 * p.y + mvp.m12 * p.z + mvp.m13;
            out[2] = mvp.m20 * p.x + mvp.m21 * p.y + mvp.m22 * p.z + mvp.m23;
            out[3] = mvp.m30 * p.x + mvp.m31 * p.y + mvp.m32 * p.z + mvp.m33;
            out[4] = v.tex.x;
            out[5] = v.tex.y;
            
            // preserve texture and material colors without applying directional shading
            if (!lightingEnabled || model.fullBright) {
                out[6] = 1;
                continue;
            }

            double vx = nx, vy = ny, vz = nz;
            
            if (v.hasNormal()) {
                // a normal must stay perpendicular to transformed edges, even after uneven scaling.
                // for edge e and normal n, (M^-T n) dot (M e) = n dot e = 0. reading columns
                // of the inverse applies its transpose. translation has no effect on directions.
                Vector3 n = v.norm;
                vx = inverse.m00 * n.x + inverse.m10 * n.y + inverse.m20 * n.z;
                vy = inverse.m01 * n.x + inverse.m11 * n.y + inverse.m21 * n.z;
                vz = inverse.m02 * n.x + inverse.m12 * n.y + inverse.m22 * n.z;
                
                double l = Math.sqrt(vx * vx + vy * vy + vz * vz);
                
                if (l > 1e-15) {
                    vx /= l;
                    vy /= l;
                    vz /= l;
                }
            }
            
            // for unit vectors the dot product is the cosine of the angle to the light.
            // clamp away light from behind, then add a quarter-strength ambient floor.
            double diffuse = vx * light.x + vy * light.y + vz * light.z;
            if (model.insideOut) diffuse = -diffuse;
            
            out[6] = Math.max(model.minimumBrightness, Math.min(1, .25 + .75 * Math.max(0, diffuse)));
        }
        
        // a shared outside plane excludes the entire face, including all of its overlay segments
        int first = clipMask(clipA[0]);
        int second = clipMask(clipA[1]);
        int third = clipMask(clipA[2]);
        if ((first & second & third) != 0) return;

        // the clipper reuses the original three vertices as scratch space
        if (surfaceFace >= 0) surface.project(surfaceFace, clipA);

        double[][] input = clipA, output = clipB;
        int count = 3;
        
        // clip the convex polygon against one boundary at a time (Sutherland-Hodgman).
        // only planes violated by at least one original vertex can cut the triangle.
        int planes = first | second | third;
        while (planes != 0 && count > 0) {
            int plane = Integer.numberOfTrailingZeros(planes);
            planes &= planes - 1;

            int written = 0;
            double[] previous = input[count - 1];
            double pd = planeDistance(previous, plane);
            
            for (int i = 0; i < count; i++) {
                double[] next = input[i];
                double nd = planeDistance(next, plane);
                
                if ((nd >= 0) != (pd >= 0)) {
                    // solve (1 - t) * pd + t * nd = 0 for the point on the boundary.
                    // before division by w the same fraction works for all seven components.
                    double t = pd / (pd - nd);
                    double[] hit = output[written++];
                    
                    for (int k = 0; k < 7; k++) {
                        hit[k] = previous[k] + (next[k] - previous[k]) * t;
                    }
                }
                
                if (nd >= 0) {
                    System.arraycopy(next, 0, output[written++], 0, 7);
                }
                
                previous = next;
                pd = nd;
            }
            
            count = written;
            
            double[][] swap = input;
            input = output;
            output = swap;
        }
        
        if (count < 3) {
            return;
        }
        
        int color = ((triangle.color == null) ? Color.WHITE : triangle.color).getRGB();
        
        // clipping can leave more than three corners. a fan from corner zero
        // covers the convex result with count - 2 triangles.
        for (int i = 1; i + 1 < count; i++) {
            if (model.drawFilled) {
                rasterize(input[0], input[i], input[i + 1], texture, color, model.opacity);
            }
            else {
                line(input[0], input[i], color, 1);
                line(input[i], input[i + 1], color, 1);
                line(input[i + 1], input[0], color, 1);
            }
            
            trianglesDrawn++;
        }
    }
    
    /**
     * Converts a clipped vertex to {@code [pixelX, pixelY, z/w, 1/w, u/w, v/w, light/w]}.
     * Dividing by forward distance w makes a distant object appear smaller. Coordinates
     * from -1 to +1 span the viewport. Screen rows grow downward, so Y flips here.
     * For example, clip coordinates (1, 0, z, 2) land three quarters of the way across.
     */
    private void project(double[] clip, double[] out) {
        double inv = 1 / clip[3];
        out[0] = (clip[0] * inv * 0.5 + 0.5) * width;
        out[1] = (0.5 - clip[1] * inv * 0.5) * height;
        out[2] = clip[2] * inv;
        out[3] = inv;
        out[4] = clip[4] * inv;
        out[5] = clip[5] * inv;
        out[6] = clip[6] * inv;
    }
    
    /**
     * Finds pixels covered by a projected triangle and shades each visible sample.
     * The three signed subtriangle areas divided by the full area are barycentric
     * weights. They sum to one and describe how much each corner contributes.
     * At corner A the weights are (1, 0, 0). At the centroid each is one third.
     */
    private void rasterize(double[] ca, double[] cb, double[] cc, TextureData texture, int color, float opacity) {
        if (ca[3] <= 0 || cb[3] <= 0 || cc[3] <= 0) return;
        
        project(ca, screen[0]);
        project(cb, screen[1]);
        project(cc, screen[2]);
        
        double[] a = screen[0], b = screen[1], c = screen[2];
        double area = edge(a, b, c[0], c[1]);
        
        if (Math.abs(area) < 1e-12 || !Double.isFinite(area)) {
            return;
        }
        
        // choose one winding so all three edge tests use the same sign
        if (area < 0) {
            double[] swap = b;
            b = c;
            c = swap;
            area = -area;
        }
        
        // samples lie at pixel centers (x + 0.5, y + 0.5). bound the integer indices
        // whose centers can fall inside the triangle.
        int minX = Math.max(0, (int) Math.ceil(Math.min(a[0], Math.min(b[0], c[0])) - 0.5));
        int maxX = Math.min(width - 1, (int) Math.floor(Math.max(a[0], Math.max(b[0], c[0])) - 0.5));
        int minY = Math.max(0, (int) Math.ceil(Math.min(a[1], Math.min(b[1], c[1])) - 0.5));
        int maxY = Math.min(height - 1, (int) Math.floor(Math.max(a[1], Math.max(b[1], c[1])) - 0.5));
        if (minX > maxX || minY > maxY) return;

        double inverseArea = 1 / area;
        MipMap filter = null;
        if (texture != null && (textureFilteringEnabled || texture.source != null)) {
            filter = texture.filter(a, b, c, inverseArea);
        }

        if (batching) {
            if (queued == batch.size()) batch.add(new RasterFace());
            RasterFace face = batch.get(queued++);
            System.arraycopy(a, 0, face.a, 0, 7);
            System.arraycopy(b, 0, face.b, 0, 7);
            System.arraycopy(c, 0, face.c, 0, 7);

            face.left = minX;
            face.right = maxX;
            face.top = minY;
            face.bottom = maxY;
            face.inverseArea = inverseArea;
            face.texture = texture;
            face.filter = (filter == null) ? null : new MipMap(filter);
            face.color = color;
            face.opacity = opacity;

            samples += (long) (maxX - minX + 1) * (maxY - minY + 1);
            if (queued == BATCH_LIMIT) flushBatch();
            return;
        }

        pixelsDrawn += shadeRows(
            a, b, c, minX, maxX, minY, maxY, 1, inverseArea, texture, filter, color, opacity, null
        );
    }

    private void flushBatch() {
        if (queued == 0) return;

        // estimate the pixel loop cost from the clipped bounding rectangles
        int count = (int) Math.min(rasterThreads, Math.min(height, samples / SAMPLES_PER_THREAD));
        if (count < 2) {
            Stripe stripe = new Stripe();
            drawStripe(stripe, 0, 1);
            pixelsDrawn += stripe.drawn;
            clearBatch();
            return;
        }

        parallelBatches++;
        Stripe[] stripes = new Stripe[count];
        for (int i = 0; i < count; i++) stripes[i] = new Stripe();

        // all stripes stop at their first unavailable sample. the earliest
        // face and absolute row must receive the next read, independent of CPU timing.
        while (true) {
            runStripes(stripes);
            Stripe first = null;
            for (Stripe stripe : stripes) {
                if (stripe.row < 0) continue;
                if (first == null || stripe.face < first.face ||
                    (stripe.face == first.face && stripe.row < first.row)) {
                    first = stripe;
                }
            }
            if (first == null) break;

            // repeat just the texture lookup in serial mode. this also resolves
            // trilinear and fallback requests in the same order as a serial pixel.
            batch.get(first.face).filter.sample(first.u, first.v);
        }

        for (Stripe stripe : stripes) pixelsDrawn += stripe.drawn;
        clearBatch();
    }

    private void runStripes(Stripe[] stripes) {
        tiles.setParallelSampling(true);
        try {
            runWorkers(stripes.length, index -> drawStripe(stripes[index], index, stripes.length));
        }
        finally {
            tiles.setParallelSampling(false);
        }
    }

    private void runWorkers(int count, IntConsumer work) {
        var jobs = new CompletableFuture<?>[count - 1];
        int submitted = 0;
        try {
            for (int i = 1; i < count; i++) {
                int index = i;
                jobs[submitted] = CompletableFuture.runAsync(() -> work.accept(index), Workers.pool);
                submitted++;
            }
            work.accept(0);
        }
        finally {
            // a submission failure must not leave writers using a recycled frame
            if (submitted < jobs.length) jobs = Arrays.copyOf(jobs, submitted);
            CompletableFuture.allOf(jobs).join();
        }
    }

    private void clearBatch() {
        for (int i = 0; i < queued; i++) {
            RasterFace face = batch.get(i);
            face.texture = null;
            face.filter = null;
        }
        queued = 0;
        samples = 0;
    }

    private void drawStripe(Stripe stripe, int index, int count) {
        for (; stripe.face < queued; stripe.face++) {
            RasterFace face = batch.get(stripe.face);

            // assign absolute row y to worker y % count for every overlapping face.
            // this preserves depth ties, pixel ownership and the original x arithmetic.
            int offset = (index + count - face.top % count) % count;
            int first = (stripe.row < 0) ? face.top + offset : stripe.row;
            stripe.row = -1;
            if (first > face.bottom) continue;

            stripe.drawn += shadeRows(
                face.a, face.b, face.c,
                face.left, face.right, first, face.bottom, count,
                face.inverseArea, face.texture, face.filter, face.color, face.opacity, stripe
            );
            if (stripe.row >= 0) return;
        }
    }

    private long shadeRows(
        double[] a,
        double[] b,
        double[] c,
        int minX,
        int maxX,
        int minY,
        int maxY,
        int stride,
        double inverseArea,
        TextureData texture,
        MipMap filter,
        int color,
        float opacity,
        Stripe stripe
    ){
        // on a shared edge exactly one adjacent triangle owns the sample. this
        // avoids cracks and prevents blending a transparent boundary twice.
        boolean ab = topLeft(a, b), bc = topLeft(b, c), caEdge = topLeft(c, a);
        Entity pickedMesh = (hits == null) ? null : meshOwner(owner);
        boolean opaqueTexture = texture != null && !texture.alpha && color == 0xffffffff && opacity == 1;
        
        long drawn = 0;
        for (int y = minY; y <= maxY; y += stride) {
            // each edge function is linear in x. moving one pixel right subtracts
            // the edge's change in y, so only the first column needs full evaluations.
            double e0 = edge(b, c, minX + 0.5, y + 0.5), e1 = edge(c, a, minX + 0.5, y + 0.5), e2 = edge(a, b, minX + 0.5, y + 0.5);
            
            for (int x = minX; x <= maxX; x++, e0 -= c[1] - b[1], e1 -= a[1] - c[1], e2 -= b[1] - a[1]) {
                if (!(e0 > 0 || e0 == 0 && bc) || !(e1 > 0 || e1 == 0 && caEdge) || !(e2 > 0 || e2 == 0 && ab)) {
                    continue;
                }
                
                double wa = e0 * inverseArea, wb = e1 * inverseArea, wc = e2 * inverseArea;
                // projected depth z/w is already linear across the screen triangle.
                // near maps to -1 and far to +1. reject hidden pixels before sampling textures.
                float z = (float) (wa * a[2] + wb * b[2] + wc * c[2]);
                int index = y * width + x;
                if (z >= depth[index]) continue;
                
                // perspective correction: interpolate u/w and 1/w separately, then divide.
                // halfway across an edge with (u,w) = (0,1) and (1,2), u is 0.25 / 0.75
                // = 1/3. using 1/2 would stretch the texture. v and brightness follow the same rule.
                // exact division keeps full brightness at 1 even at the edge of a face
                double inverseW = wa * a[3] + wb * b[3] + wc * c[3];
                double lighting = (wa * a[6] + wb * b[6] + wc * c[6]) / inverseW;
                double u = (wa * a[4] + wb * b[4] + wc * c[4]) / inverseW; // texture horizontal coordinate
                double v = (wa * a[5] + wb * b[5] + wc * c[5]) / inverseW; // texture vertical coordinate
                int texel = 0xffffffff;
                if (filter != null) {
                    texel = filter.sample(u, v);
                    if (texel == MipMap.REQUEST) {
                        // restart at the row's original left edge for identical rounding.
                        // earlier opaque writes on this row fail the equal-depth test.
                        stripe.row = y;
                        stripe.u = u;
                        stripe.v = v;
                        return drawn;
                    }
                }
                else if (texture != null) texel = texture.sample(u, v);

                // opaque terrain needs neither material tinting nor alpha compositing
                if (opaqueTexture && lighting >= 0 && lighting <= 1) {
                    if (surfaceFace >= 0) surface.markSurface(index, u, v);
                    int red = (int) (((texel >>> 16) & 255) * lighting);
                    int green = (int) (((texel >>> 8) & 255) * lighting);
                    int blue = (int) ((texel & 255) * lighting);
                    pixels[index] = 0xff000000 | (red << 16) | (green << 8) | blue;
                    depth[index] = z;
                    if (hits != null) hits.mark(index, pickedMesh);
                    drawn++;
                    continue;
                }

                int alpha = (int) ((color >>> 24) * (texel >>> 24) / 255.0 * Math.max(0, Math.min(1, opacity)));
                if (alpha <= 0) continue;
                if (surfaceFace >= 0) surface.markSurface(index, u, v);
                
                int r = channel(color, texel, 16, lighting), g = channel(color, texel, 8, lighting), bl = channel(color, texel, 0, lighting);
                int shaded = (alpha << 24) | (r << 16) | (g << 8) | bl;
                pixels[index] = (blend && alpha < 255) ? blend(shaded, pixels[index]) : shaded | 0xff000000;
                // blended pixels transmit some background, so only solid samples seal the depth buffer
                if (alpha == 255 || !blend) depth[index] = z;
                if (hits != null && (pickedMesh != null || alpha == 255 || !blend)) hits.mark(index, pickedMesh);
                
                drawn++;
            }
        }
        return drawn;
    }

    private void renderParticles(Particles particles, Matrix4 projection) {
        boolean soft = particles.shape == Particles.Shape.GAUSSIAN;
        TextureData texture = (particles.texture == null) ? null: textures.computeIfAbsent(particles.texture, TextureData::new);
        boolean transparent = soft || particles.isTransparent() || (texture != null && texture.alpha);
        
        for (Vector3 point : particles.points) {
            Vector3 center = projection.multiply(point);
            
            // allow partially visible footprints across the viewport edges
            if (!(center.w > 0 && Math.abs(center.z) <= center.w)) {
                continue;
            }
            
            if (!transparent) {
                drawParticle(particles, center, texture);
                continue;
            }
            
            // perspective clip w equals forward depth, matching the translucent triangle sort
            double distance = center.w;
            DrawCall call = new DrawCall(particles, null, null, null, null, texture, distance, center, owner);
            translucent.add(call);
        }
    }
    
    /**
     * Projects the center once and expands a rectangle in screen pixels. Each sample
     * uses the same center depth. Mapping the rectangle to [-1, 1] on both axes lets
     * one coverage function describe circles, stretched ellipses and soft markers.
     */
    private void drawParticle(Particles particles, Vector3 center, TextureData texture) {
        double x = (0.5 + 0.5 * center.x / center.w) * width;
        double y = (0.5 - 0.5 * center.y / center.w) * height;
        float depthValue = center.z / center.w;
        int w = Math.max(1, (int) Math.round(particles.width * pixelScale));
        int h = Math.max(1, (int) Math.round(particles.height * pixelScale));
        
        // place the rectangle after projection so zoom and parent scale only move the anchor.
        // compensate for integer centering on odd dimensions at the top and left edges.
        if (particles instanceof WorldLabel label) {
            x += label.getOffsetX() * pixelScale;
            y += label.getOffsetY() * pixelScale;
            switch (label.getPlacement()) {
                case ABOVE -> y -= h - h / 2;
                case BELOW -> y += h / 2;
                case LEFT -> x -= w - w / 2;
                case RIGHT -> x += w / 2;
                case CENTER -> {}
            }
        }

        // snap to a pixel grid so a one-pixel marker never disappears between samples
        if (x < -w || y < -h || x > width + w || y > height + h) return;
        
        int left = (int) Math.floor(x) - w / 2;
        int top = (int) Math.floor(y) - h / 2;
        int right = Math.min(width, left + w);
        int bottom = Math.min(height, top + h);
        int color = particles.color.getRGB();
        double opacity = particles.opacity * particles.color.getAlpha();
        
        for (int row = Math.max(0, top); row < bottom; row++) {
            double vertical = 2.0 * (row - top + 0.5) / h - 1;
            
            for (int column = Math.max(0, left); column < right; column++) {
                int index = row * width + column;
                
                // test each pixel independently where the footprint crosses an opaque edge
                if (depthValue >= depth[index]) continue;
                
                double horizontal = 2.0 * (column - left + 0.5) / w - 1;
                double coverage = particles.coverage(horizontal, vertical);
                int texel = color;
                double alphaScale = opacity;

                // use the unclipped pane dimensions so viewport edges do not stretch the image
                if (texture != null) {
                    double u = (column - left + .5) / w; // horizontal texture coordinate
                    double v = (row - top + .5) / h; // vertical texture coordinate
                    texel = texture.sample(u, v);
                    alphaScale *= (texel >>> 24) / 255.0;
                }

                int alpha = (int) Math.round(alphaScale * coverage);
                if (alpha == 0) continue;
                
                if (hits != null) hits.mark(index, owner);
                int source = (alpha << 24) | (texel & 0xffffff);
                
                if (blend && alpha < 255) {
                    pixels[index] = blend(source, pixels[index]);
                }
                else {
                    pixels[index] = source | 0xff000000;
                    depth[index] = depthValue;
                }
                
                pixelsDrawn++;
            }
        }
    }
    
    private void drawLineModel(Line3D model, Matrix4 mvp) {
        if (model.points.isEmpty() || (!model.drawLine && !model.drawDots)) return;

        lines.beginStrip(model, owner);
        if (model.drawLine && (model.lineWidth > 0 || model.worldWidth > 0)) drawSegments(model, mvp);
        if (model.drawDots && model.dotSize > 0) drawVertices(model, mvp);
        lines.endStrip();
    }

    private void drawVertices(Line3D model, Matrix4 transform) {
        double size = Math.max(1, model.dotSize * pixelScale);
        double[] center = screen[0];

        for (Vector3 point : model.points) {
            Vector3 clip = transform.multiply(point);

            // draw only original vertices, never intersections created by clipping the line
            if (clip.w <= 0 || Math.abs(clip.z) > clip.w) continue;

            center[0] = (.5 + .5 * clip.x / clip.w) * width;
            center[1] = (.5 - .5 * clip.y / clip.w) * height;
            center[2] = clip.z / clip.w;
            lines.stroke(center, center, size);
        }
    }

    /**
     * Clips each segment before dividing by w. Two outside endpoints on the same
     * side reject the segment. For a crossing, replace only the outside endpoint
     * so a line passing behind the eye cannot wrap across the screen.
     */
    private void drawSegments(Line3D model, Matrix4 mvp) {
        double thickness = Math.max(1, model.lineWidth * pixelScale);
        boolean styled = model.style != Line3D.Style.SOLID || model.cap != Line3D.Cap.ROUND
            || model.join != Line3D.Join.ROUND || model.outlineWidth > 0 || model.endColor != null
            || model.endWidth >= 0 || model.worldWidth > 0 || model.startArrow || model.endArrow;
        double focal = .5 * height * projection.m11;
        LineStroke stroke = (styled) ? new LineStroke(lines, model, width, height, pixelScale, focal) : null;
        LinePattern pattern = (styled) ? new LinePattern(stroke, model, pixelScale) : null;

        // measure the original path before clipping so hidden portions retain their share of the gradient
        double total = 0;
        if (styled) {
            for (int i = 1; i < model.points.size(); i++) {
                total += segmentLength(model, i);
            }
        }

        double distance = 0;
        int firstPlane = (styled) ? 4 : 0;
        
        for (int i = 1; i < model.points.size(); i++) {
            Vector3 a = mvp.multiply(model.points.get(i - 1));
            Vector3 b = mvp.multiply(model.points.get(i));
            double[] first = { a.x, a.y, a.z, a.w, 0, 0, 1 };
            double[] last = { b.x, b.y, b.z, b.w, 0, 0, 1 };
            boolean visible = true;

            if (total > 0) {
                first[4] = distance / total;
                distance += segmentLength(model, i);
                last[4] = distance / total;
            }

            // a new visible run starts where the path reenters the depth range
            if (pattern != null && Math.abs(a.z) > a.w) pattern.reset();

            for (int p = firstPlane; p < 6; p++) {
                double d0 = planeDistance(first, p), d1 = planeDistance(last, p);
                
                if (d0 < 0 && d1 < 0) {
                    visible = false;
                    break;
                }
                
                if ((d0 >= 0) != (d1 >= 0)) {
                    double t = d0 / (d0 - d1);
                    double[] endpoint = (d0 < 0) ? first : last;
                    double[] hit = new double[7];
                    
                    for (int k = 0; k < 7; k++) {
                        hit[k] = first[k] + (last[k] - first[k]) * t;
                    }
                    
                    System.arraycopy(hit, 0, endpoint, 0, 7);
                }
            }
            
            if (visible) {
                if (first[3] <= 0 || last[3] <= 0) continue;

                project(first, screen[0]);
                project(last, screen[1]);
                if (pattern == null) lines.stroke(screen[0], screen[1], thickness);
                else {
                    pattern.stroke(screen[0], screen[1], width, height);
                    if (model.startArrow && i == 1 && Math.abs(a.z) <= a.w) {
                        stroke.arrow(screen[0], screen[1]);
                    }
                    if (model.endArrow && i == model.points.size() - 1 && Math.abs(b.z) <= b.w) {
                        stroke.arrow(screen[1], screen[0]);
                    }
                }
            }
            else if (pattern != null) {
                pattern.reset();
            }
        }
    }
    
    private void line(double[] start, double[] end, int color, int thickness) {
        if (start[3] <= 0 || end[3] <= 0) return;
        
        project(start, screen[0]);
        project(end, screen[1]);
        
        double[] a = screen[0], b = screen[1];
        int steps = (int) Math.ceil(Math.max(Math.abs(b[0] - a[0]), Math.abs(b[1] - a[1])));
        
        for (int i = 0; i <= steps; i++) {
            double t = (steps == 0) ? 0 : (double) i / steps;
            int x = (int) Math.round(a[0] + (b[0] - a[0]) * t), y = (int) Math.round(a[1] + (b[1] - a[1]) * t);
            float z = (float) (a[2] + (b[2] - a[2]) * t);
            
            for (int dy = -(thickness / 2); dy <= (thickness - 1) / 2; dy++)
                for (int dx = -(thickness / 2); dx <= (thickness - 1) / 2; dx++) {
                    int px = x + dx, py = y + dy;
                    
                    if (px >= 0 && py >= 0 && px < width && py < height && z < depth[py * width + px]) {
                        pixels[py * width + px] = color;
                        depth[py * width + px] = z;
                        if (hits != null) hits.mark(py * width + px, owner);
                    }
                }
        }
    }
    
    //=========
    // Getters
    //=========
    
    public LineHits getLineHits() { return lines.snapshot(depth); }

    public int getResidentTileCount() { return tiles.size(); }
    public boolean hasPendingTiles() { return tiles.isPending(); }
    public int getRasterThreads() { return rasterThreads; }
    public int getParallelBatches() { return parallelBatches; }
    public float getFOV() { return fov; }
    public float getNearPlaneDist() { return near; }
    public float getFarPlaneDist() { return far; }
    public Matrix4 getProjectionMatrix() { return new Matrix4(projection); }
    public Matrix4 getViewMatrix() { return new Matrix4(view); }
    public Vector3 getLightDirection() { return new Vector3(light); }
    
    //=========
    // Setters
    //=========
    
    public void setTileLoadLimit(int limit) {
        if (limit <= 0) throw new IllegalArgumentException("Positive tile limit required");
        tileLoadLimit = limit;
    }

    public void setRasterThreads(int count) {
        if (count < 1 || count > MAX_RASTER_THREADS) {
            throw new IllegalArgumentException("Invalid raster thread count");
        }
        rasterThreads = count;
    }

    public void setFOV(float value) {
        if (!(value > 0 && value < 180)) {
            throw new IllegalArgumentException("Invalid FOV");
        }
        
        fov = value;
    }
    
    public void setNearPlaneDist(float value) {
        if (!(value > 0 && value < far)) {
            throw new IllegalArgumentException("Invalid near plane");
        }
        
        near = value;
    }
    
    public void setFarPlaneDist(float value) {
        if (!(value > near)) {
            throw new IllegalArgumentException("Invalid far plane");
        }
        
        far = value;
    }
    
    public void setBackgroundCaching(boolean enabled) {
        cacheBackground = enabled;
        previousBackground = null;
        backgroundReady = false;
    }

    public void setTextureFilteringEnabled(boolean enabled) {
        if (textureFilteringEnabled == enabled) return;

        // cached color and depth belong to the previous sampling mode
        textureFilteringEnabled = enabled;
        previousBackground = null;
        backgroundReady = false;
    }

    public void setLightingEnabled(boolean enabled) { lightingEnabled = enabled; }

    public void setLightDirection(Vector3 value) { light = value.normalize(); }
    
    //================
    // Static Methods
    //================
    
    /**
     * Composites straight-alpha source RGB over an opaque destination. Each channel
     * is {@code source * alpha + destination * (1 - alpha)}. Integer weights sum
     * to 255 and adding 127 rounds to the nearest channel value. The result is opaque.
     */
    public static int blend(int source, int destination) {
        int alpha = source >>> 24, inv = 255 - alpha;
        int r = (((source >> 16) & 255) * alpha + ((destination >> 16) & 255) * inv + 127) / 255;
        int g = (((source >> 8) & 255) * alpha + ((destination >> 8) & 255) * inv + 127) / 255;
        int b = ((source & 255) * alpha + (destination & 255) * inv + 127) / 255;
        
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }
    
    //=======================
    // Static Helper Methods
    //=======================
    
    private static boolean inPass(RenderLayer layer, int order) {
        if (layer == null) return order == 0;

        return layer.isVisible() && layer.getOrder() == order;
    }

    private static boolean canCache(Model model) {
        // lines and particles need their own per-frame sorting and picking data
        if (model == null || model instanceof Line3D || model instanceof Particles) return false;

        boolean singleMesh = model.childModels.isEmpty() && !model.triangles.isEmpty();
        return singleMesh && model.visible && model.drawFilled && model.opacity == 1;
    }

    private static Entity meshOwner(Entity entity) {
        // large surfaces should stay quiet until given descriptive properties
        if (entity == null || entity.properties == null || entity.properties.isEmpty()) return null;

        return entity;
    }

    /**
     * Packs the six outside tests into bits. A shared bit excludes a whole face.
     * A zero union means all vertices are inside {@code -w <= x,y,z <= w}.
     */
    private static int clipMask(double[] vertex) {
        double w = vertex[3]; // homogeneous coordinate
        int mask = 0;
        if (vertex[0] < -w) mask |= 1;
        if (vertex[0] > w) mask |= 2;
        if (vertex[1] < -w) mask |= 4;
        if (vertex[1] > w) mask |= 8;
        if (vertex[2] < -w) mask |= 16;
        if (vertex[2] > w) mask |= 32;
        return mask;
    }

    private static double segmentLength(Line3D model, int index) {
        Vector3 first = model.points.get(index - 1);
        Vector3 last = model.points.get(index);
        double horizontal = last.x - first.x;
        double vertical = last.y - first.y;
        double depth = last.z - first.z;

        return Math.sqrt(horizontal * horizontal + vertical * vertical + depth * depth);
    }

    /**
     * Evaluates a signed plane equation. Nonnegative means inside. Only the sign
     * and ratios matter for clipping, so these values need no length normalization.
     */
    private static double planeDistance(double[] v, int plane) {
        return switch (plane) {
        case 0 -> v[3] + v[0];
        case 1 -> v[3] - v[0];
        case 2 -> v[3] + v[1];
        case 3 -> v[3] - v[1];
        case 4 -> v[3] + v[2];
        default -> v[3] - v[2];
        };
    }
    
    /**
     * Signed double area of triangle (a, b, sample), the 2D cross product of
     * the edge and the offset from a. Zero puts the sample on the supporting line.
     */
    private static double edge(double[] a, double[] b, double x, double y) {
        return (b[0] - a[0]) * (y - a[1]) - (b[1] - a[1]) * (x - a[0]);
    }
    
    private static boolean topLeft(double[] a, double[] b) {
        return b[1] < a[1] || b[1] == a[1] && b[0] > a[0];
    }
    
    private static int channel(int color, int texel, int shift, double light) {
        return Math.max(0, Math.min(255, (int) (((color >> shift) & 255) * ((texel >> shift) & 255) / 255.0 * light)));
    }
    
}
