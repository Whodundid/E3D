# Inside e3D

This guide follows the Java implementation from a change in the live scene to a pixel in a Swing window. For building an application, start with the [usage guide](README.md). For a small program to step through, open [EntityGallery.java](examples/e3D/EntityGallery.java).

**Start with three files.** [ScenePanel](src/main/java/e3D/swing/ScenePanel.java) decides what changes. [RenderPanel](src/main/java/e3D/swing/RenderPanel.java) decides when to take a snapshot and who may use each buffer. [PerspectiveRenderer](src/main/java/e3D/rendering/PerspectiveRenderer.java) turns a snapshot into pixels.

[Class relationships](#class-relationships) · [Frame flow](#frame-flow) · [Debugger walkthrough](#follow-the-spinning-cube) · [Rendering](#inside-the-renderer) · [Caches](#caches-and-streaming) · [Troubleshooting](#where-to-debug) · [Tests](#verification)

The diagrams use Mermaid. Each section also describes the path in text. Source links point to the current checkout. If line numbers move, search for the named method.

## Class relationships

Read the hollow triangles as inheritance, the diamonds as references to other objects, and the dashed arrows as dependencies. `RenderingPanel`, `GlobeScene`, `GlobeCamera`, `GlobeEntity` and `CountryBorders` belong to the globe example.

```mermaid
classDiagram
    JPanel <|-- RenderPanel
    RenderPanel <|-- ScenePanel
    RenderPanel <|-- RenderingPanel
    ScenePanel o-- Scene : live state
    RenderingPanel o-- GlobeScene : application state
    RenderingPanel ..> Scene : builds snapshot
    RenderPanel o-- PerspectiveRenderer
    RenderPanel o-- EntityHits
    PerspectiveRenderer ..> Scene : reads
    PerspectiveRenderer ..> EntityHits : writes
    PerspectiveRenderer ..> SurfaceOverlay
    SurfaceOverlay <|.. CountryBorders
    Scene o-- Camera
    Scene o-- SceneAnimation
    Scene o-- Entity : ordered list
    Camera <|-- GlobeCamera
    Entity <|-- GlobeEntity
    Entity o-- Entity : children
    Entity o-- RenderLayer : optional assignment
    Entity o-- Model
    Model o-- Model : childModels
    Model <|-- Triangle
    Model <|-- Cube
    Model <|-- Sphere
    Model <|-- Line3D
    Model <|-- Particles
    Particles <|-- Billboard
    Particles <|-- WorldLabel
```

- [Scene](src/main/java/e3D/Scene.java) is a record. Its camera, entity list and animation state remain mutable. The renderer also accepts a camera and list directly. Those overloads converge on the same `render(Scene, ...)` implementation.
- [Entity](src/main/java/e3D/entity/Entity.java) holds placement, visibility, properties and a model reference. [Model](src/main/java/e3D/rendering/models/Model.java) holds local geometry and appearance. Many entities can reference one model. Entity names have no built-in uniqueness constraint.
- `Model.childModels` groups geometry under one transform and one pick owner. `renderModel` visits children first and passes the same transform to each. A hidden parent model suppresses its children. Independent placement or picking needs separate entities.
- [ScenePanel](src/main/java/e3D/swing/ScenePanel.java#L59) implements free flight and entity updates. globe.RenderingPanel implements orbital navigation and builds a renderable list from bodies, markers, sensors and tracks. Both inherit the scheduling and buffer code. The library has no dependency on the globe.
- [SceneSettingsDialog](src/main/java/e3D/swing/SceneSettingsDialog.java) calls panel setters. GlobeSettingsDialog adds map controls. A display option that applies across applications belongs in the shared dialog and panel.

## Frame flow

The event dispatch thread (EDT) owns Swing and live state. Each attached panel creates one rendering worker. The arrows crossing between them are the two places to inspect for timing and ownership bugs.

```mermaid
flowchart TD
    subgraph EDT["Swing event dispatch thread"]
        A["Animation timer"] --> B["tick → advanceSimulation"]
        C["Keys, drag, wheel"] --> D["cameraTick → advanceCamera"]
        E["requestRender from any thread"] --> F["invokeLater → refreshTimers"]
        B --> G["renderLatest"]
        D --> G
        F --> G
        G --> H{"Worker busy?"}
        H -->|Yes| I["Set pending and return"]
        H -->|No| J["requestFrame → snapshotScene"]
    end
    subgraph Worker["Single render worker"]
        K["Apply captured frame settings"] --> L["PerspectiveRenderer.render"]
        L --> M["Completed image, hits, elapsed time, tile status"]
    end
    J -->|execute| K
    M -->|invokeLater| N{"EDT checks generation"}
    N -->|Matches| O["Publish image and hit map together"]
    N -->|Stale| P["Recycle unused buffer"]
    O --> Q["finishFrame"]
    P --> Q
    Q -->|Pending update or refinement| G
    Q --> R["repaint → paintComponent"]
```

### What wakes the panel?

| Trigger | Follow the code | Behavior |
| --- | --- | --- |
| Scene animation | [refreshTimers](src/main/java/e3D/swing/RenderPanel.java#L532) → `tick` → `advanceSimulation` | Continuous mode or an active [SceneAnimation](src/main/java/e3D/SceneAnimation.java) runs the animation timer. In `ScenePanel` each entity receives elapsed seconds. |
| Camera movement | [watchChanges](src/main/java/e3D/swing/RenderPanel.java#L332) → `requestCameraFrame` → [cameraTick](src/main/java/e3D/swing/RenderPanel.java#L582) | Mouse listeners apply rotation or wheel motion. A due frame queues directly behind the input dispatch. Future deadlines use the one-shot camera timer. The camera tick samples held keys and schedules another deadline while movement continues. |
| External change | [requestRender](src/main/java/e3D/swing/RenderPanel.java#L260) → `renderLatest` | Safe to request from another thread. Mutate ordinary scene objects on the EDT. A refresh alone does not step the simulation. |
| Hover or exposure | [paintComponent](src/main/java/e3D/swing/RenderPanel.java#L228) | Draws the last published image and Swing overlays. No new geometry pass is required. |
| More texture detail | [requestFrame](src/main/java/e3D/swing/RenderPanel.java#L664) → `finishFrame` | An accepted frame with pending tiles asks for another snapshot even if both timers are stopped. |

Camera and animation rates are separate. An animation tick can defer drawing to an already scheduled faster camera tick. A 60 FPS camera can therefore display the same 10 FPS simulation state several times. [addNotify and removeNotify](src/main/java/e3D/swing/RenderPanel.java#L169) manage worker and listener lifetime. A hidden panel stops its timers. Removing it invalidates in-flight work and allows the current worker job to finish.

### Three pieces of scheduling state

| Field | Question it answers |
| --- | --- |
| `queued` | Is there already a refresh waiting on Swing's event queue? The atomic flag collapses bursts from other threads. |
| `busy` and `pending` | Is a frame rendering, and should we sample the latest state once it finishes? Only one follow-up is needed. Intermediate updates may never appear individually. |
| `generation` | Does this result still belong to the current scene and settings? `invalidateFrame` advances the generation. A stale result cannot replace the visible frame. |

Use `requestRender()` for ordinary changes. A continuous feed that invalidates every in-flight frame could prevent any result from being published. Use `clearFrame()` when replacing the scene so old hit targets disappear immediately.

### What crosses the thread boundary?

[ScenePanel.snapshotScene](src/main/java/e3D/swing/ScenePanel.java#L80) creates a fresh camera pose and entity list. [Entity.snapshot](src/main/java/e3D/entity/Entity.java#L130) copies transform values and the property map. The model, textures and objects stored as property values are shared. Treat them as immutable while the worker uses them. Construct replacement geometry separately, assign it on the EDT, and request a frame.

A subclass that needs extra render state must preserve it in its snapshot. GlobeEntity calls `copyStateTo` and copies map flags. The gallery cube only needs its computed rotation copied. Its live animation angle stays on the EDT.

The worker writes to the spare image and hit map. On publication, the old front pair becomes spare and the completed pair becomes visible. This is why a hover lookup follows the displayed frame even when the live entity has moved. Never mutate a picked snapshot expecting the live model to move.

## Follow the spinning cube

Run `.\build-e3D.ps1` from e3D, then launch [EntityGallery](examples/e3D/EntityGallery.java) in your debugger with `.e3D-build/e3D.jar` on its classpath. Attach `src/main/java` as library source if needed. Select **Spin cube**. Prefer a thread-only breakpoint so stopping the render worker leaves Swing responsive.

1. Break in `EntityGallery.spinningCube` at `update(float seconds)`. Watch the angle advance by `45 * seconds`. [Entity.setRotationDegrees](src/main/java/e3D/entity/Entity.java) stores the result in radians.
2. Break in [ScenePanel.snapshotScene](src/main/java/e3D/swing/ScenePanel.java#L80). Compare the live cube with its copy. The position and rotation vectors are separate. Both point to the same [Cube](src/main/java/e3D/rendering/models/Cube.java).
3. On the worker, break in [renderModel](src/main/java/e3D/rendering/PerspectiveRenderer.java#L566) with the condition `owner != null && "Cube".equals(owner.name)`. Inspect `model.triangles` and `transform`. A triangle may be clipped or face away from the camera before it reaches the pixel loop.
4. Break in [requestFrame](src/main/java/e3D/swing/RenderPanel.java#L664) at `front = next`. Execution is back on the EDT. Compare `requestedGeneration` and `generation` and inspect the corresponding `nextHits`.
5. Pause the cube and hover over it. Follow `RenderPanel.pick` into [EntityHits.pick](src/main/java/e3D/interaction/EntityHits.java). The displayed speed comes from the copied properties. No animation tick is needed.

To isolate a geometry error, run the same gallery with a PNG output filename. That branch calls `PerspectiveRenderer.render(scene, frame)` synchronously. It bypasses Swing timers, snapshots and publication. The caller owns state stability, animation stepping and any tile refinement loop.

### Following a subtree

[Scene.update](src/main/java/e3D/Scene.java) calls `updateTree` on roots. It invokes the parent callback first, then descendants in insertion order. [Entity.copyStateTo](src/main/java/e3D/entity/Entity.java) calls each child's own `snapshot()` and attaches the result to the copied parent. This keeps subclass-specific state and avoids parent pointers into live Swing objects.

In [PerspectiveRenderer](src/main/java/e3D/rendering/PerspectiveRenderer.java), set a breakpoint in `renderTree` with `"Satellite".equals(node.name)` while running the gallery. The local matrix places the satellite 0.88 units along its parent's X axis. With column vectors, `world = parentWorld × local` first places the satellite in the cube's coordinate system, then rotates and translates the result with the cube. Keeping the full product preserves shear when rotation follows uneven scaling in a chain. The worker passes that matrix down once per node. Use `getWorldTransform()` for individual queries outside the traversal.

A hidden node skips its branch. An absent, invisible, culled or cached mesh still allows child entities to render. The background cache stores only the first root's mesh. Its children are visited on every frame, using the restored depth and their own pick identities. Frame diagnostics count snapshot roots. A model's own `childModels` continue to share that entity's transform and pick identity.

## Inside the renderer

Start in the [full render overload](src/main/java/e3D/rendering/PerspectiveRenderer.java#L294). It owns mutable scratch arrays, transforms, depth, caches and queues. Keep one renderer per rendering thread. The image supplies the actual raster dimensions. The viewport dimensions also let the renderer scale pixel-sized primitives when the image is smaller than the panel.

```mermaid
flowchart TD
    S["Scene snapshot"] --> F["Set up projection, view, buffers and tile budget"]
    F --> B["prepareBackground"]
    B -->|Cache hit| H["Restore color, depth and surface hits"]
    B -->|Miss or disabled| C["Clear color and depth"]
    H --> T["Visit visible trees for the current order"]
    C --> T
    T --> M["Compose parent and local transforms, then visit model parts"]
    M --> A["Triangles"]
    M --> P["Particles, billboards and labels"]
    M --> L["Line segments and vertex dots"]
    A -->|Opaque| R["drawTriangle → clip → rasterize"]
    P -->|Opaque| D["drawParticle"]
    A -->|Translucent| Q["DrawCall queue"]
    P -->|Soft or translucent| Q
    R --> Z["Opaque color, depth and owner buffers"]
    D --> Z
    L --> Y["LineLayer samples"]
    Q --> O["Composite back to front"]
    Y --> O
    Z --> O
    O --> N{"Another visible order?"}
    N -->|Yes| W["Carry line hits forward and clear depth"]
    W --> T
    N -->|No| E["Finish tile accounting and resolve supersampling"]
```

### From a vertex to a pixel

1. **Local → world.** [Matrix4.composeTRS](src/main/java/e3D/math/Matrix4.java) builds `T × Rz × Ry × Rx × S`. Column vectors encounter scale first, then X, Y and Z rotations, then translation. A singular transform, such as zero scale on one axis, causes `renderModel` to skip that model.
2. **World → view → clip.** [Camera](src/main/java/e3D/rendering/camera/Camera.java) stores a position and [quaternion](src/main/java/e3D/math/Quaternion.java) orientation. The default looks down −Z with +Y up. The renderer computes `projection × view × model`. [drawTriangle](src/main/java/e3D/rendering/PerspectiveRenderer.java#L667) tests facing and computes lighting. Supplied normals use the inverse transpose so nonuniform scale is handled.
3. **Clip → screen.** Clip coordinates satisfy `−w ≤ x,y,z ≤ w`. A shared outside plane rejects the face. Partial intersections produce a clipped polygon, triangulated as a fan. [project](src/main/java/e3D/rendering/PerspectiveRenderer.java#L818) divides by `w` and flips Y for image coordinates.
4. **Screen → samples.** [rasterize](src/main/java/e3D/rendering/PerspectiveRenderer.java#L835) tests pixel centers with edge functions and a top-left rule. Smaller depth wins. Surviving pixels reconstruct UV and lighting by dividing interpolated attributes by interpolated `1/w`. The selected texel, tint, lighting and opacity determine the final color.

The scratch arrays change meaning during projection. Inspect them at the right stage.

| Indices | Before `project` | After `project` |
| --- | --- | --- |
| 0–2 | Homogeneous clip X, Y, Z | Pixel X, pixel Y, normalized depth |
| 3 | W | 1/W |
| 4–5 | Texture U, V | U/W, V/W |
| 6 | Lighting | Lighting/W |

### Paths that bypass triangle filling

| Geometry | Entry point | What matters |
| --- | --- | --- |
| Dots, Gaussian clouds, billboards and labels | [renderParticles](src/main/java/e3D/rendering/PerspectiveRenderer.java#L1088) → `drawParticle` | Project each sample center, then cover a pixel-sized footprint. Clip its bounds while retaining the original texture coordinates. Fully transparent pixels leave no hit. |
| Polylines and vertex dots | [drawLineModel](src/main/java/e3D/rendering/PerspectiveRenderer.java#L1190) → `drawSegments` or `drawVertices` → [LineLayer](src/main/java/e3D/rendering/LineLayer.java) | Collect coverage and depth, then interleave line samples with the translucent draw order. [LineHits](src/main/java/e3D/interaction/LineHits.java) provides a line-specific snapshot. |
| Surface decorations | [SurfaceOverlay](src/main/java/e3D/rendering/SurfaceOverlay.java) → CountryBorders | The root model offers the surface. `project` receives the original clip positions before scratch reuse. `markSurface` records visible samples. `composite` finishes the layer after the mesh. |

**Transparency limitation.** Translucent triangles sort by center distance, particles by center depth. The renderer blends them back to front against opaque depth. Intersecting translucent faces can still have an incorrect order at individual pixels. Check sort keys before changing the depth test.

**Patterned lines.** [LinePattern.stroke](src/main/java/e3D/rendering/LinePattern.java#L65) advances by projected segment length after near and far clipping. Each new run entering the depth range starts at the configured offset. Side clipping skips whole repeats along the dominant screen axis while retaining the offscreen distance. Marks interpolate screen X, Y and projected depth into reusable endpoints. [drawSegments](src/main/java/e3D/rendering/PerspectiveRenderer.java#L1221) stores cumulative local distance as a fraction in clip slot 4. Interpolating that fraction divided by W alongside reciprocal W preserves perspective through clipping, dashes, gradients and tapers.

**Stroke coverage.** Plain round solids retain the original fast path. [LineStroke.mark](src/main/java/e3D/rendering/LineStroke.java#L58) distinguishes open cuts at continuing joins from actual dash caps. The rasterizer scans a band around the segment and tests signed distances to the sides and caps. Convex polygons supply bevels, limited miters and arrowheads. [LineStroke.paint](src/main/java/e3D/rendering/LineStroke.java#L281) combines border and fill coverage before [LineLayer](src/main/java/e3D/rendering/LineLayer.java#L130) merges overlapping samples. Empty gaps produce no hits. Vertex markers are a separate pass. Triangle wireframes and surface overlays use independent drawing paths.

**Pixel picking.** The hit map stores entity ownership. It cannot supply a triangle intersection or surface normal. [meshOwner](src/main/java/e3D/rendering/PerspectiveRenderer.java#L1439) suppresses mesh hits without properties. [EntityHits](src/main/java/e3D/interaction/EntityHits.java) scales panel coordinates into the actual buffer, checks the exact pixel, then searches within tolerance.

### Measuring and adapting a frame

The event thread measures snapshot creation. The worker records render duration, counters and tile state before publishing a FrameStats record alongside the matching image. A generation mismatch discards both. [AdaptiveResolution](src/main/java/e3D/swing/AdaptiveResolution.java) adjusts only the next interactive buffer dimensions. A one-shot Swing timer restores the configured size after input stops. Break in restoreResolution to investigate a view that stays coarse.

### Selecting geometry detail

[MeshLod.select](src/main/java/e3D/rendering/models/MeshLod.java#L54) uses a local box captured once from the base triangles. [MeshBounds.projectedSize](src/main/java/e3D/rendering/models/MeshBounds.java#L84) transforms all eight corners by view × world, including parent shear. Multiply camera X and Y by half the logical viewport height times the vertical projection scale, then divide by positive depth. Use the larger screen span before clipping. A corner at or behind the eye forces base detail. The box can overestimate the silhouette and excludes child models.

[Entity.selectModel](src/main/java/e3D/entity/Entity.java#L123) keeps selection local to the query. The background key captures the selected mesh, which can change even when raster dimensions stay fixed. Culling uses that mesh's own bounds. Swing retains the accepted viewport height and FOV for view picks. Stateless thresholds let a click reproduce the same choice without sharing mutable history between views. Camera jitter near a threshold can toggle levels. There is no crossfade or hysteresis.

### Testing visibility

[MeshBounds](src/main/java/e3D/rendering/models/MeshBounds.java) stores extrema in local coordinates. The right clip plane requires w minus x to be nonnegative. Subtracting the first row of the model-view-projection matrix from its last row gives that inequality directly in local coordinates. For each positive coefficient take the largest local coordinate, otherwise take the smallest. If even this corner fails, every vertex is outside. The other five planes work the same way. Passing all six tests leaves final visibility to the triangle clipper. This test runs after child traversal because parent bounds cover only their own faces.

### Following a spatial query

[MeshIndex.build](src/main/java/e3D/rendering/models/MeshIndex.java#L105) partitions a temporary array of face indices. The BVH uses the median centroid on the longest box axis. The octree subdivides a cube around the model into eight equal cells and retains occupied cells only. Every node encloses the full triangles assigned to it, including faces crossing cell boundaries. Leaves aim for 24 faces with a depth limit of 20.

[MeshIndex.visit](src/main/java/e3D/rendering/models/MeshIndex.java#L148) rejects a node with the same plane or slab tests used by a whole mesh. Surviving ranges set bits in a caller-owned scratch set. Iterating set bits in ascending order preserves face IDs, transparency ties, overlay correspondence and tile request ordering. Ray queries still apply distance limits at exact intersections. Run `RaycastTest` to compare both against an unindexed frame and inspect candidate counts.

### Following a layer through the pipeline

[RenderLayer](src/main/java/e3D/RenderLayer.java) groups entities by shared reference in the live scene. `Entity.copyStateTo` copies the assigned settings for each snapshot. The worker only needs the order and visibility, so changes on the event thread cannot change a frame already in flight.

1. `collectOrders` walks the hierarchy with the inherited assignment. Hidden nodes stop traversal. Invisible layers skip their own geometry while allowing explicit child assignments. Only visible orders with models enter the sorted set.
2. `prepareBackground` considers the first root only when it belongs to the lowest active order. A cached root never skips a separate pass for its children.
3. `renderTree` filters by order while preserving ancestor transforms. `compositePass` finishes the current order's lines and transparent primitives. Equal orders share depth, including the default order zero.
4. `LineLayer.nextPass` retains visible lower line samples. The renderer clears depth while retaining color and entity hits. Upper geometry then replaces covered pixels and owners. The last pass finishes before tile eviction and supersampling resolution.

To debug an unexpected overlay, inspect `orders` and the inherited layer in `renderTree`. To reproduce a visibility issue with a stationary camera, toggle the gallery groups while Spin cube is off. The settings dialog invalidates pending frames and requests a fresh snapshot.

### Following a world-space label

[WorldLabel](src/main/java/e3D/rendering/models/WorldLabel.java) lays out each line with Java2D, using font metrics for spacing and pixel bounds for overhanging glyphs. The result is an antialiased ARGB image. `withText` measures a replacement when the string changes. Camera frames reuse the image and avoid font layout on the render worker.

Follow the gallery's Waypoint 42 caption through `renderTree` and `renderParticles`. The parent places the child origin in world coordinates. Projection supplies the anchor and its depth. In `drawParticle`, placement and offsets adjust the screen rectangle after perspective division. A 14-pixel offset becomes seven framebuffer pixels at half resolution. The anchor depth stays fixed across that rectangle. Transparent texels never mark the pick buffer, and the ordinary particle depth test rejects covered text. An offscreen anchor can still leave part of the rectangle visible.

## Parallel rasterization

A `PerspectiveRenderer` still accepts one frame at a time. `RenderPanel` captures the thread limit with the other frame settings before submitting work. The render thread transforms, lights and clips faces. When parallel work is enabled, `rasterize` copies the projected vertices into reusable `RasterFace` slots before the next triangle overwrites the scratch arrays. A mip selection snapshot shares the resident pixel arrays while preserving this triangle's filter levels and weight.

`flushBatch` runs at 2,048 faces or at the end of a model. Each 32,768 candidate samples in the summed bounding rectangles permits another stripe up to the thread and height limits. Fewer than two stripes use the calling thread alone.

Each stripe visits faces in submission order. For N stripes, absolute row y belongs to stripe `y % N`, even when two triangles begin on different rows. `shadeRows` starts at the same left pixel as the serial path, preserving the sequence of floating-point edge steps. Color, depth and pick ownership at a pixel have one writer. Only the first touch of a resident tile in a frame needs synchronized cache bookkeeping.

The render thread takes stripe zero. Other stripes use a shared daemon pool with up to 15 workers across renderers. Joining all tasks before the next model makes their writes visible and allows the renderer to sum fragment counts and release texture references. Sorted transparency stays serial.

### Streaming and overlays

1. During a parallel pass [TileCache](src/main/java/e3D/rendering/TileCache.java) shares decoded pixels and keeps the tile grid stable. If a cold tile can be read within the frame budget, [MipMap](src/main/java/e3D/rendering/MipMap.java) returns a request marker. The stripe saves its current face, row and UV and returns. Once the budget runs out, missing samples use coarser levels.
2. After all workers join, `flushBatch` selects the earliest paused face and row. Only one stripe owns that row, and it stopped at the first missing column. The render thread repeats that UV lookup serially, including any second mip level. This preserves the serial tile order without making idle workers hold locks during disk reads.
3. Each paused stripe restarts at the left edge of its row. This keeps edge arithmetic identical. Already written opaque samples fail the equal-depth test, so they do not increment counters or mark the overlay twice. The next pass continues until completion or another cold request.
4. `SurfaceOverlay.Parallel` allows `project` to prepare coverage for a batch on the render thread before workers call `markSurface`. There is no concurrent projection. After the mesh finishes, `compositeSurface` partitions the color buffer into contiguous ranges. CountryBorders preserves the coverage flag when it projects later segments and samples immutable grid labels while marking. Plain `SurfaceOverlay` implementations retain the per-face callback order.

[RasterThreadTest](src/test/java/e3D/RasterThreadTest.java) checks exact color, picking and counter parity, including supersampling, depth ties, a tiny viewport and switching back to one thread. The build also generates a tiled texture on the test classpath and checks successive refinement frames and eviction. See the [benchmark instructions](README.md#multithreaded-rasterization).

## From a click to a triangle

1. `RenderPanel.requestFrame` publishes the scene snapshot, projection settings, framebuffer and hit map together. `mouseClicked` checks for registered listeners before doing any mesh work. A zero-tolerance pixel lookup supplies the screen owner independently of geometry.
2. [Ray.fromPixel](src/main/java/e3D/interaction/Ray.java) reverses the viewport map at the pixel center. Divide the normalized horizontal and vertical coordinates by the projection scales to get a point on the camera plane at Z = −1. Its length converts near and far depths to distances along the ray. The view basis rotates the direction into world space.
3. [Raycaster](src/main/java/e3D/interaction/Raycaster.java) composes entity transforms and inherited layers. Multiplying the ray by the inverse world transform puts it in mesh coordinates. Leave this local direction unnormalized so a distance of one still means one world unit, even under unequal scaling. Optional mesh bounds reject misses by intersecting the intervals inside each axis slab.
4. `intersect` solves `origin + t × direction = A + u × (B − A) + v × (C − A)`. A point lies inside when the three weights `(1 − u − v, u, v)` are nonnegative. They also interpolate texture coordinates. The inverse transpose carries the face normal back to world space, and a reflection reverses its sign.
5. `pick` considers facing and layer order. `cast` compares only distance. `castAll` retains every hit before sorting. The queries scan surviving faces synchronously. Keep shared mesh data stable while a frame is displayed and use the hit map for routine mouse movement.

## Panoramic backgrounds

[PanoramicSky.paint](src/main/java/e3D/rendering/PanoramicSky.java#L98) unprojects pixel centers using the two projection scales and a forward depth of one. The transposed rotation of view × sky orientation maps those rays into the texture's frame. Translation drops out. A longitude/latitude map uses interpolated arctangents and wraps horizontally. [Cubemaps](src/main/java/e3D/rendering/PanoramicSky.java#L206) divide the other two coordinates by the dominant component. No per-pixel vectors are allocated.

JarLauncher loads a subsampled panorama on a Swing worker. EarthAtmosphere paints the panorama first, then transmits its color through the same limb glow and altitude fade applied to distant opaque surfaces. At minimum clearance the solid sky can skip panorama sampling.

## Procedural backgrounds

[Scene.Sky.paint](src/main/java/e3D/Scene.java#L38) receives a cleared color buffer and copies of the view and projection matrices. The painter travels with the Swing snapshot and participates in the first mesh's cache key. The renderer restores sky and mesh colors together on a cache hit. JarLauncher's `EarthAtmosphere` projects the planet center into view space, estimates the closest approach of each forward pixel ray and blends the limb glow into a sky gradient as altitude falls. [Scene.Sky.composite](src/main/java/e3D/Scene.java#L45) runs after the first opaque pass, including on cache hits. The globe compares surface depth with the projected depth at closest approach. Distant opaque geometry transmits through the glow while nearer geometry remains clear. This approximates scattering at the limb. Translucent geometry and higher rendering orders draw afterward.

## Caches and streaming

| State | Lifetime and invalidation |
| --- | --- |
| Front and spare images, hit maps | Panel-owned. `requestFrame` sizes the spare using the pixel budget. The EDT swaps image and hit map together. `getRenderSize()` describes the published buffer. |
| Depth and clipping scratch | Renderer-owned. Depth clears to positive infinity on a fresh pass. Scratch arrays are overwritten repeatedly. Never retain the arrays passed to an overlay. |
| Background | [prepareBackground](src/main/java/e3D/rendering/PerspectiveRenderer.java#L456) considers only the first eligible mesh. The first matching repeat can populate the cache and a later repeat can restore it. [BackgroundKey](src/main/java/e3D/rendering/BackgroundKey.java) includes transforms, view projection, appearance, light and overlay key. Return an immutable overlay key that changes with visible settings. |
| Decoded texture | `PerspectiveRenderer.TextureData` caches sampled pixels per image. Triangle textures take precedence over model textures. Replace the image when editing pixels. [MipMap](src/main/java/e3D/rendering/MipMap.java) estimates texel coverage per projected triangle and blends adjacent levels for opaque textures. |
| Streamed detail | [TiledTexture](src/main/java/e3D/rendering/TiledTexture.java) provides a resident preview and classpath source. [TileCache](src/main/java/e3D/rendering/TileCache.java) records tiles sampled by the first mesh when caching its pixels. Cached frames skip sampling but retain these tiles until the view changes or foreground demand needs space. Other unused arrays are released at frame end. |

For a missing patch of detail, follow `TextureData.filter → MipMap.select → Level.sample → Grid.get → TileCache.fetch → TiledTexture.Source.read`. The rasterizer requests tiles after the depth test. A deferred lookup falls through to a coarser level. A missing resource marks the tile failed. A load budget can trigger refinement, while the capacity limit bounds memory and prevents endless retries. Disabling filtering still allows tiled mesh lookups.

The panel limits loads per frame. Tile reads run synchronously on its render worker. `hasPendingTiles()` drives another frame even in an idle scene. A background with pending detail must not be frozen into the cache. The [streaming guide](README.md#streaming-opaque-textures) explains the standalone API.

## Where to debug

| Symptom or change | First check | Next check |
| --- | --- | --- |
| Data changed but the view stayed still | Did the live object change on the EDT? Did `requestRender` run? | Check `isShowing`, `error`, `busy` and `generation` in `renderLatest` and the publication callback. |
| Motion stutters | Compare `cameraTick` deadlines and animation ticks with `renderMillis`. | [drawPerformance](src/main/java/e3D/swing/RenderPanel.java#L411) counts distinct painted frames. `getFramesPresented()` counts accepted publications. The two can differ when Swing combines paints. |
| Globe runs while continuous mode is off | Inspect `SceneAnimation.isActive()` and GlobeScene orbit state. | Check held keys and pending tiles. The overlay expiry repaint alone does not render geometry. |
| Image looks correct but hover is wrong | Check the owner and whether the mesh has properties. | Inspect the image and hit-map swap, then the scaling in `EntityHits.pick`. |
| Mesh is missing | Check `Entity.hidden`, `Model.visible`, scale and placement relative to the camera. | Inspect winding, `insideOut`, clip masks and the depth comparison in that order. |
| New model type | Prefer existing [Model](src/main/java/e3D/rendering/models/Model.java) triangles or child models. | A new raster path also needs explicit decisions about depth, blending, hit ownership, viewport scale and cache eligibility. |
| New render option | Start at the dialog and panel setter. | Capture it in `requestFrame`, apply it on the worker, invalidate affected caches and test a stationary view. |

## Verification

Run from e3D with JDK 17 or newer. The table maps changes to existing checks.

| Command | Evidence |
| --- | --- |
| `.\build-e3D.ps1` | Builds the library in isolation. [SceneTest](src/test/java/e3D/SceneTest.java) checks rendering, camera math, filtering and cached depth. [ScenePanelTest](src/test/java/e3D/ScenePanelTest.java) exercises real Swing scheduling, input and lifecycle headlessly. [RaycastTest](src/test/java/e3D/RaycastTest.java) compares analytic hits with rendered pixels. |
| `java -cp .e3D-build/e3D.jar examples/e3D/EntityGallery.java` | Interactive check for input, animation, hover and settings. Append `gallery.png` to exercise the synchronous image path. |

When changing frame scheduling, check both continuous and on-demand modes. For visual changes, compare the same camera pose and framebuffer size. For cache changes, compare the first frame, a warm frame and a frame after changing the relevant setting.
