# e3D software renderer

Run `.\build-e3D.ps1` with JDK 17+ and put `.e3D-build/e3D.jar` on your classpath. The renderer uses Java's CPU and image APIs. It runs headlessly and depends only on `java.base` and `java.desktop`.

## Maven and Eclipse

Import this directory as an existing Maven project in Eclipse. Run `mvn install` with JDK 17 or newer to publish the library to your local Maven cache. Add the dependency below to a consuming project.

```xml
<dependency>
    <groupId>whodundid</groupId>
    <artifactId>e3D</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

Run `.\build-e3D.ps1` for the standalone scene and Swing regression suites. They are executable Java programs, so Maven's default test discovery skips them.

## Start here

See the [e3D roadmap](ROADMAP.md) for feature status and next steps.

Working on the renderer? [Inside e3D](DEVELOPING.md) traces a frame through the classes, threads and caches and includes a debugger walkthrough.

[Run the gallery](#run-the-gallery) · [Create entities](#create-entities) · [World-space labels](#world-space-labels) · [Entity hierarchy](#entity-hierarchy) · [Rendering layers](#rendering-layers) · [Change a live scene](#change-a-live-scene) · [Embed in Swing](#embed-in-swing) · [Render a frame](#render-a-frame) · [Stream textures](#streaming-opaque-textures)

A **model** describes what to draw. An **entity** gives the model a position, orientation, scale, name and properties. A **scene** holds a camera, an ordered list of entities, a background color and an animation flag. A **ScenePanel** displays that scene in Swing. A **PerspectiveRenderer** can also draw it directly into a `BufferedImage`.

## Run the gallery

From the e3D directory in PowerShell, build the library and launch [EntityGallery.java](examples/e3D/EntityGallery.java). The example uses only the JDK and e3D. It generates its own textures.

```powershell
.\build-e3D.ps1
java -cp .e3D-build/e3D.jar examples/e3D/EntityGallery.java
```

Hover over the orange cube, the white diamond and its Waypoint 42 caption. Select **Spin cube** to watch the small white child cube orbit its orange parent. Hover over the child to see its own properties. Clear it to return to on-demand rendering. Click in the viewport before using WASD. **Settings → Layers** lets you toggle Solids, Route and waypoint, Particles, and Labels. Switch off Solids to hide the rotating cube, its satellite and the sphere together.

To reproduce this image without opening a window, pass an output filename.

```powershell
java '-Djava.awt.headless=true' -cp .e3D-build/e3D.jar examples/e3D/EntityGallery.java gallery.png
```

![An orange cube, three purple particles and a blue sphere above a line with a white diamond waypoint](examples/e3D/gallery.png)

## Create entities

The snippets below belong inside a method. Use the imports in [the gallery](examples/e3D/EntityGallery.java). To try the examples together, keep the same `entities` list throughout.

### Place a mesh

```java
Camera camera = new Camera();
camera.position.set(0, 0, 6);
List<Entity> entities = new ArrayList<>();
Scene scene = new Scene(camera, entities, new Color(16, 24, 42));

Cube box = new Cube(Color.ORANGE);
Entity cube = new Entity("Crate", box);
cube.setPosition(-2, 0, 0);
cube.setRotationDegrees(20, 32, 0);
cube.setScale(1.2f);
cube.property("ID", 17).property("Status", "Ready");
entities.add(cube);
```

The camera looks along −Z. From Z = 6 it can see the origin. Positive X moves right and positive Y moves up in this view. The cube starts two units left of center. `setRotationDegrees(x, y, z)` accepts degrees. Direct writes to `entity.rotation` use radians. A scale of 1 preserves the model's original dimensions.

Add metadata with `property` to make mesh surfaces pickable. The Swing hover display uses the entity name as its heading and lists properties in insertion order.

### Reuse geometry and change its appearance

```java
Entity second = new Entity("Another crate", box);
second.setPosition(2, 0, 0);
second.setScale(.7f, 1.2f, .7f);
second.property("ID", 18);
entities.add(second);

Sphere shell = new Sphere(.8f, Color.CYAN);
shell.setOpacity(.45f);
shell.fullBright = true;
Entity sphere = new Entity("Volume", shell);
sphere.property("Radius", .8);
entities.add(sphere);
```

The two crates share a model but have independent transforms. Changing `box` affects both. To recolor only one during rendering, assign a fresh model to that entity, for example `second.model = new Cube(Color.GREEN)`. The sphere uses a radius in world units. Its apparent size changes with distance.

### Geometry LOD

The gallery's blue sphere switches mesh as you zoom. Prepare all levels once using the same local coordinates and appearance.

```java
Color blue = new Color(68, 178, 255);
Sphere sphere = new Sphere(.72f, blue);
Entity planet = new Entity("Sphere", sphere);
planet.lod = new MeshLod(
    sphere,
    new MeshLod.Level(160, new Sphere(.72f, 12, 24, blue)),
    new MeshLod.Level(60, new Sphere(.72f, 6, 12, blue))
);
```

Import `e3D.rendering.models.MeshLod`. The longest projected side of the base triangle bounding box determines detail in logical viewport pixels. At 160 pixels or more the sphere uses its original mesh. From 60 up to 160 it uses 12 stacks, and below 60 it uses 6. Thresholds must be positive and strictly descending. Adaptive resolution and supersampling preserve these units.

Each level supplies its own appearance, child models and optional culling bounds. Entity children stay independent. Use fixed geometry and rebuild the LOD configuration after editing base vertices. Replacing the base model bypasses the old levels. Set `planet.lod = null` to disable switching. Face-indexed surface overlays run only on the base mesh, so keep meshes requiring continuous overlays at fixed detail.

Swing clicks and `renderer.raycast` select view geometry. For a scaled offscreen frame, construct the ray using raster coordinates and call `Raycaster.pick(scene, ray, fovDegrees, viewportHeight)` with the logical height passed to render. The two-argument pick and physical casts use the base geometry.

### Draw a path and mark a point

```java
Line3D path = new Line3D(Color.CYAN);
path.addPoint(-2, -1, 0);
path.addPoint(0, -1.5f, 0);
path.addPoint(2, -1, 0);
path.lineWidth = 3;
path.antiAlias = true;
path.drawDots = true;
path.dotSize = 8;
entities.add(new Entity("Route", path).property("Stops", 3));

Particles dot = Particles.dot(Particles.Shape.DIAMOND, 20, Color.WHITE);
Entity stop = new Entity("Middle stop", dot);
stop.setPosition(0, -1.5f, .05f);
stop.property("Stop ID", 42);
entities.add(stop);
```

The vertices are local to the line entity. Moving it moves the whole path. The built-in dots share the route's identity. The white diamond is a separate entity with its own hover data. It sits slightly closer to the camera to avoid a depth tie. Move it separately if you move the route.

### Line styles and spacing

```java
path.style = Line3D.Style.DASHED;
path.lineWidth = 3;
path.dashLength = 12;
path.gapLength = 6;
path.patternOffset = 0;
path.antiAlias = true;
```

| Style | Repeating marks |
| --- | --- |
| `SOLID` | Continuous stroke (default) |
| `DOTTED` | Round dots with diameter `lineWidth` |
| `DASHED` | Round-ended dashes |
| `DASH_DOT` | One dash followed by one dot, with a gap on each side of the dot |
| `CUSTOM` | Repeating pairs of mark and gap lengths supplied by `setPattern` |

Pattern distances use viewport pixels. With the default round caps, a dash measures `dashLength` between cap centers plus one line width for both caps. The example gives 15 pixels of ink and 6 pixels of clear space per repeat. Dots repeat every 9 pixels with those settings. Defaults are 10 for dash length and 5 for gap. Dash length is clamped to at least 1 and gap to at least 0. Very small gaps can disappear at reduced resolution.

Positive `patternOffset` skips that much of the pattern at the start. Decrease it over time to move marks toward the last point. Keep `drawDots` off unless you also want to mark the actual vertices with `dotSize`. For live changes, replace the entity's model with an edited copy and request a frame.

### Stroke appearance

![Rendered caps, corners, arrows, taper, pattern and world width](examples/e3D/line-styles.png)

```java
Line3D route = new Line3D(Color.CYAN);
route.addPoint(-2, 0, -6);
route.addPoint(0, 1, -6);
route.addPoint(2, 0, -6);
route.antiAlias = true;
route.lineWidth = 6;
route.endWidth = 3;
route.endColor = Color.ORANGE;
route.cap = Line3D.Cap.BUTT;
route.join = Line3D.Join.MITER;
route.miterLimit = 4;
route.outlineColor = Color.BLACK;
route.outlineWidth = 2;
route.endArrow = true;
route.arrowLength = 20;
route.arrowWidth = 14;
```

- **Caps** apply to open ends and individual dashes. `ROUND` is the default. `BUTT` stops at the endpoint and `SQUARE` extends half a width.
- **Joins** apply where ink continues across a vertex. Choose `ROUND`, `BEVEL` or `MITER`. A miter falls back to bevel when its length divided by the half-width exceeds `miterLimit` (default 4).
- **Outline** adds a border on each side in viewport pixels. Zero disables it. Allow extra gap for wide borders.
- **Gradient and taper** follow cumulative local path length. `endColor = null` keeps the starting color. A negative `endWidth` keeps the starting width. Zero tapers to a point.
- **Arrowheads** use `startArrow` and `endArrow` independently. Each filled triangle follows its endpoint segment and uses the endpoint color and depth. Arrow dimensions are viewport pixels. Use distinct endpoints with enough space for the heads.
- **Custom patterns** use `route.setPattern(36, 10, 0, 10, 0, 10, 12, 16)`. This selects `CUSTOM`. Supply one or more mark/gap pairs. Zero-length marks are dots and gaps must be positive. Switch back with `route.style = Line3D.Style.SOLID`.
- **World width** uses `route.worldWidth = .05` to project a diameter of 0.05 world units at each depth. A positive value overrides `lineWidth` and changes `endWidth` to world units. Set `worldWidth = 0` to restore pixel widths. Pattern spacing still uses the nominal pixel `lineWidth` for cap clearance, so thick or tapered strokes may close gaps.

Run the [stroke gallery](examples/e3D/LineGallery.java) after building the library.

```powershell
java '-Djava.awt.headless=true' -cp .e3D-build/e3D.jar examples/e3D/LineGallery.java line-styles.png
```

### Draw a cloud or a camera-facing pane

```java
Particles samples = new Particles(
    Particles.Shape.GAUSSIAN, 60, 40, new Color(160, 110, 255, 190),
    new Vector3(-.2f, 0, 0), new Vector3(.2f, .1f, 0)
);
Entity cloud = new Entity("Samples", samples);
cloud.setPosition(0, 1.4f, 0);
entities.add(cloud);

Billboard pane = new Billboard(64, 24, Color.YELLOW);
Entity flag = new Entity("Flag", pane);
flag.setPosition(2, 1.4f, 0);
entities.add(flag);
```

Particle positions are local world coordinates. Widths, heights, dot diameters and line widths are viewport pixels. Choose `ELLIPSE`, `RECTANGLE`, `DIAMOND` or `GAUSSIAN`. A cloud shares one entity and one set of properties. Use individual dot entities when every sample needs its own identity.

A billboard faces the camera. Use `new Billboard(image)` for a `BufferedImage` at its original pixel size, or `new Billboard(128, 32, image)` to choose dimensions.

### World-space labels

Create an `e3D.rendering.models.WorldLabel` with a string to get white text on a transparent background. Attach its entity to the `stop` from the path example to follow the marker. The child origin is the anchor. Its text stays upright as the camera turns.

```java
Font font = new Font(Font.SANS_SERIF, Font.BOLD, 14);
Color plate = new Color(15, 30, 45, 210);
WorldLabel label = new WorldLabel("Stop 42\n90° E", font, Color.WHITE, plate, 4);
label.setPlacement(WorldLabel.Placement.ABOVE);
label.setOffset(0, -14);

Entity caption = new Entity("Stop caption", label);
caption.property("Stop ID", 42);
stop.addChild(caption);
```

- Choose `CENTER` (default), `ABOVE`, `BELOW`, `LEFT` or `RIGHT`. Offsets are in viewport pixels, positive right and down. The example places the bottom of the label 14 pixels above the marker center.
- To anchor a standalone label, set the caption's position and add it as a scene root. Font size stays constant as camera distance changes. Lowering render resolution can soften text.
- The label shares depth with other geometry at the same draw order. Each pixel uses the anchor's depth. Opaque objects can hide part or all of the label. Leave space around the marker to avoid an exact depth tie. For an overlay, assign the caption a [higher render order](#rendering-layers).
- A null plate leaves transparent pixels open to picking the objects underneath. A colored plate makes the whole rectangle pickable where its alpha is nonzero. The caption has its own entity properties.

To update text on a live Swing scene, replace the model on the event thread and request a frame. The replacement keeps styling, placement and offsets. Unchanged text reuses the existing model.

```java
SwingUtilities.invokeLater(() -> {
    WorldLabel current = (WorldLabel) caption.model;
    caption.model = current.withText("Stop 42\n91° E");
    panel.requestRender();
});
```

### Use your own mesh or texture

- For a local OBJ file, use `e3D.obj.ObjLoader.loadModelFromObjFile(new java.io.File("model.obj"))`. Wrap the returned model in an `Entity`, position it and add it to the list. Check the file's coordinate scale and origin if the object is outside the view.
- For a textured sphere, use `new Sphere(1, 64, 128, image)`. The arguments are radius, stacks, sectors and a `BufferedImage`. For large maps see [streaming opaque textures](#streaming-opaque-textures).
- For several pieces that always move together, add models to `group.childModels` on a new `e3D.rendering.models.Model`. The pieces share the owning entity's transform and picking identity. Use separate entities for independent movement.

## Entity hierarchy

Add only roots to the scene. Each entity can have one parent and an ordered list of children. A group with a null model can move several children together. Try this standalone scene with the gallery imports.

```java
Entity pivot = new Entity("Pivot", null);
pivot.setPosition(0, 0, -6);

Entity box = new Entity("Box", new Cube(Color.ORANGE));
box.setPosition(2, 0, 0);
box.property("Part", "Outer box");
pivot.addChild(box);

Entity marker = new Entity("Tip", new Cube(Color.WHITE));
marker.setPosition(.8f, 0, 0);
marker.setScale(.2f);
marker.property("Part", "Tip");
box.addChild(marker);

Scene grouped = new Scene(new Camera(), List.of(pivot));
pivot.setRotationDegrees(0, 0, 90);
Vector3 tip = marker.getWorldPosition();
```

The tip is now approximately **(0, 2.8, -6)**. Its local position remains **(.8, 0, 0)**. The pivot rotates both offsets from +X toward +Y. Scaling a parent also scales its children's offsets. Use `getLocalTransform()` or `getWorldTransform()` for a fresh matrix including rotation and scale.

- `pivot.addChild(marker)` moves the tip from the box to the pivot. It keeps the local offset, so its world position becomes approximately (0, .8, -6). Repeating the attachment has no effect. Cycles throw `IllegalArgumentException`.
- `marker.detach()` or `pivot.removeChild(marker)` removes that link. To draw a detached node independently, include it in the scene's root list. Attached entries already in that list are skipped as roots. Use a mutable list if you plan to add roots.
- `getChildren()` provides a read-only view. Set `hidden` on a parent to hide the entire branch. Set `model.visible` to false to hide just that model and its model parts. Model visibility affects every entity sharing that model.
- Each entity owns its hover properties. Give a mesh at least one property to make it pickable. A Swing pick returns the displayed snapshot. Its parent links stay within that snapshot.
- Change links between updates on the Swing event thread. Call `panel.requestRender()` after edits in on-demand mode. For offscreen animation, call `grouped.update(seconds)` before each render. Updates visit parents before children and include hidden nodes.

## Rendering layers

Share an `e3D.RenderLayer` between entities to toggle their visibility together. Layer names are display labels. Two instances with the same name have independent controls. A layer is visible by default and its draw order defaults to zero.

```java
RenderLayer terrain = new RenderLayer("Terrain");
RenderLayer tracks = new RenderLayer("Tracks");

Entity surface = new Entity("Surface", new Sphere(1, Color.BLUE));
surface.setPosition(0, 0, -4);
surface.setLayer(terrain);

Particles dot = Particles.dot(Particles.Shape.DIAMOND, 16, Color.WHITE);
Entity track = new Entity("Track", dot);
track.setPosition(0, 0, -6);
track.setLayer(tracks);

Scene scene = new Scene(new Camera(), List.of(surface, track));
ScenePanel panel = new ScenePanel(scene);
panel.setContinuousRendering(false);
```

At order zero the sphere hides the track behind it. Call `tracks.setOrder(1)` and `panel.requestRender()` to show the marker through the sphere. Use `tracks.setVisible(false)` to hide the group, then request another frame. Make Swing changes on the event thread. The standalone renderer reads the current settings on the next render call.

- **Shared depth.** All groups with the same integer order share one depth buffer, including independent layers at zero and ordinary unassigned entities. Use this for objects that should occlude each other.
- **Overlays.** Higher orders draw over lower orders regardless of distance. Negative orders draw before zero. Transparent samples blend over prior colors. Each additional occupied order clears depth and visits the scene again, so use the same order for groups that only need separate switches.
- **Inheritance.** A child inherits its parent's layer until assigned its own. `setLayer(null)` resumes inheritance. An explicitly assigned child can remain visible on a different layer when the parent's layer is off. An entity's `hidden` flag always hides its entire subtree. Layer visibility leaves animation updates running.
- **Controls.** `scene.layers()` lists distinct assigned layers, including hidden ones, in first encounter order. The `ScenePanel` settings dialog builds its controls when opened. Reopen it after adding groups or replacing the scene. The checkboxes and order spinners request a new frame automatically.

## Raycasting and interaction

Register a listener on the Swing event thread. The [gallery](examples/e3D/EntityGallery.java) shows both results in its status bar.

```java
panel.addSceneClickListener(click -> {
    if (click.picked() != null) System.out.println(click.picked().name);

    var hit = click.hit();
    if (hit == null) return;

    System.out.println(hit.entity().name + " at " + hit.position());
    System.out.println("World distance " + hit.distance() + ", normal " + hit.normal());
});
```

- `click.event()` contains the button and modifiers. `click.picked()` is the exact hit-map owner, including selectable dots, lines and labels. Mesh pixels require entity properties to register. `panel.pick(x, y)` also searches within four panel pixels for hover.
- `click.hit()` and `panel.raycast(x, y)` return the closest facing triangle in the highest intersected layer order. They work without properties. A label can be the pixel owner while the mesh behind it supplies the intersection. Texture holes and wireframe interiors count as solid geometry.
- `panel.rayAt(x, y)` uses the displayed camera and render resolution. It returns null outside the panel or before a frame is available. Clicks on empty space still deliver a ray. `ScenePanel` returns snapshot entities. Store a stable ID in properties to look up live objects.
- Keep the listener reference to call `panel.removeSceneClickListener(listener)`. A click runs one synchronous mesh query for all listeners. For frequent hover checks use the cached `pick` method.

For offscreen work, import `e3D.interaction.*`. Use framebuffer coordinates starting at the upper left and the same projection settings as the rendered image.

```java
Ray ray = renderer.rayAt(scene.camera(), x, y, image.getWidth(), image.getHeight());
RayHit surface = Raycaster.pick(scene, ray);
RayHit nearest = Raycaster.cast(scene, ray);
List<RayHit> crossings = Raycaster.castAll(scene, ray);
```

`renderer.raycast(scene, x, y, width, height)` combines the first two calls. For a custom segment use `new Ray(origin, direction, 0, length)`. Directions are normalized. `cast` and `castAll` test both sides of visible meshes regardless of layer order. Single-hit queries return null on a miss. `castAll` returns faces ordered by distance, so a shared edge can produce two results. [RayHit](src/main/java/e3D/interaction/RayHit.java) includes the model, triangle, face index, vertex weights and interpolated UV coordinates.

## Change a live scene

`Scene` retains the list passed to its constructor. Keep the original `ArrayList<Entity>` if you plan to add and remove objects. `List.of(...)` works for a fixed membership. Its entities can still move.

After creating `ScenePanel viewport = new ScenePanel(scene)`, run these operations on Swing's event thread, for example in a button listener.

```java
cube.setPosition(-1, .5f, 0);
cube.property("Status", "Moved");
second.hidden = true;
entities.remove(stop);
viewport.requestRender();
```

Use `hidden = false` to show an entity again. Removing the entity takes it out of the scene entirely. One refresh after a batch of changes is enough. For feed updates, keep your own references or a map keyed by application ID. `viewport.pick(x, y)` returns a displayed snapshot, so use its ID to find the live entity before editing it.

For time-based motion, override `Entity.update(float seconds)` and multiply the desired speed by elapsed seconds. See `spinningCube()` in the gallery. The headless renderer only draws the supplied state. Advance your entities explicitly between offscreen frames.

### If the view looks empty

1. Start with the camera above and an orange cube at the origin. Check `entity.hidden`, `model.visible` and nonzero scale.
2. Confirm the entity was added to the list used by the displayed scene. In on-demand mode call `requestRender()` after edits.
3. If geometry is visible but hover is empty, give the mesh a property and check for closer objects covering it.

## Performance overlay and wheel controls

Enable **Show FPS, render time and diagnostics** in scene settings or call `panel.setPerformanceVisible(true)`. The top left shows distinct frames painted during the last second, the latest software render duration in milliseconds, framebuffer dimensions and vertical FOV. Timing excludes snapshot preparation, queuing and Swing painting. Idle FPS falls to zero while the last render duration stays visible.

- **Settings → Render scale (Q)** accepts 1–120. Press Enter to apply. The spinner and wheel share the same budget. Q reports the selected scale even when the panel is smaller. Use the displayed pixel dimensions to check the actual buffer size.
- **Ctrl + wheel** or **Alt + wheel** changes the resolution budget. Scroll up for higher quality. Each step uses a pixel budget of (16 × scale) × (9 × scale), with scale from 1 to 120. The buffer preserves the panel aspect ratio and stops growing at panel size.
- **Ctrl + Alt + wheel** changes vertical FOV by 0.1° per notch, between 0.1° and 120°.
- Plain scrolling keeps the usual camera controls. These shortcuts preserve the live scene.

### Reading frame diagnostics

Read `panel.getFrameStats()` on the Swing event thread. It returns `null` until a frame is available. The panel publishes the measurements with the image, so the numbers describe the same camera pose as the pixels. Snapshot time measures scene copying separately from worker render time.

- **Entities** counts top-level entries in the snapshot, including hidden entries. **Meshes culled** counts bounded triangle lists rejected before face processing.
- **Triangles** counts output triangles after clipping. **Fragments** counts pixel writes from shaded faces, particles and line samples. Several writes can land on the same pixel. A cached background can appear with no new triangle work.
- **Tiles** counts resident streamed tiles. Loading indicates that a refinement frame is pending.

### Adaptive resolution during camera movement

Enable this checkbox in Settings or call `panel.setAdaptiveResolution(true)`. It starts off. The panel compares four-frame averages of snapshot plus render time with the camera FPS budget. It skips frames awaiting tile refinement. A slow group drops each dimension by 12.5 percentage points. A group below 65% of budget raises it by the same amount. The range is 50–100% of the capped dimensions. At 50% the renderer shades a quarter of the pixels.

The overlay keeps Q at the selected value and shows **Auto** when reduced. After 200 ms without camera input, a reduced view returns to its configured resolution. This works in on-demand mode without a permanent refresh loop. Animation alone uses the selected quality. Lower resolution helps most when pixel shading dominates. It cannot guarantee a target FPS when scene copying or geometry dominates.

## Embed in Swing

Add a `ScenePanel` on Swing's event dispatch thread. The panel starts rendering when shown and releases its worker when removed. No separate timer or framebuffer is required.

```java
import e3D.swing.ScenePanel;

// inside your Swing window setup
ScenePanel viewport = new ScenePanel(scene);
frame.add(viewport);
frame.pack();
frame.setVisible(true);
```

Use `new ScenePanel(width, height, scene)` for a preferred size or `new ScenePanel()` followed by `setScene(scene)`. The supplied camera keeps its initial pose. Place objects in front of it, for example at (0, 0, −4) with the default camera.

| Control | Action |
| --- | --- |
| Left click and drag | Focus the panel and turn the camera |
| W / S, A / D, Q / E | Move forward / back, left / right, down / up |
| Shift | Move four times faster |
| Mouse wheel | Move along the viewing direction |

`setMovementSpeed(3)` sets the default speed of three scene units per second. Use `setControlsEnabled(false)` for an application-controlled camera. `setLightingEnabled(false)` renders full brightness. Hover to see metadata or call `pick(x, y)` to inspect a displayed entity snapshot.

Change the live scene on Swing's event thread. The panel calls `Entity.update(float seconds)` on each visible animation tick. Keep updates short and avoid structural list edits during iteration. A worker renders a snapshot of the camera, transforms and property maps. Models, texture images and property values are shared, so replace them when changing their contents. When overriding `Entity.snapshot()` for additional state, call `copyStateTo(copy)` once on the fresh copy to include descendants.

### Scene settings dialog

Open the modeless dialog from a Swing action listener with `new e3D.swing.SceneSettingsDialog(viewport).setVisible(true)`. Its lighting, texture filtering, rendering mode, pixel budget and frame rates apply to the entire viewport. Other panels retain their own settings.

Texture filtering starts enabled. Call `viewport.setTextureFilteringEnabled(false)` to use nearest sampling for opaque meshes and `true` to restore mipmaps. The same method is available on `PerspectiveRenderer` for rendering without Swing. Changing the mode invalidates the background cache and requests a new panel frame even when idle.

### Resolution and idle CPU use

Both Swing panels default to continuous rendering with a 614,400 pixel budget. These settings are independent. For example, use full Swing panel resolution and let scene activity drive the timer.

```java
viewport.setRenderPixelLimit(0);
viewport.setContinuousRendering(false);
```

For a smaller buffer use `viewport.setRenderPixelLimit(640L * 360)`. This limits total pixels while preserving aspect ratio. Small panels stay at their own size. Zero uses the component's current width and height in Swing coordinates. `getRenderSize()` reports the latest presented buffer. Picking accounts for scaling.

In on-demand mode the timer stops whenever the scene is idle and no movement keys are held. Held movement keys run the timer until released. Dragging, scrolling, resizing, replacing the scene and changing panel settings request fresh frames. Hover uses the last frame's hit map. Call `setContinuousRendering(true)` to keep the timer running whenever the panel is visible.

### Independent frame rates

```java
viewport.setAnimationFps(10);
viewport.setCameraFps(60);
```

Animation FPS controls recurring scene updates, including `Entity.update`. Camera FPS controls held keys, dragging and wheel input. The first gesture after idle schedules an immediate frame. Further input shares the remaining time to the next frame deadline. The generic panel defaults to 60 for both. Higher camera rates reuse the most recent scene state, so moving the camera does not speed up an orbit. In on-demand mode the camera timer runs only during input and the animation timer runs only for active scenes. Manual `requestRender()` calls still request a fresh frame immediately.

Rates are targets from 1 to 1000 FPS. Swing schedules in whole milliseconds and slow renders share one pending frame. Use `getFramesPresented()` to measure actual throughput.

### Scene-controlled animation

A scene can request recurring frames while the panel stays in on-demand mode. On Swing's event thread, enable animation when the first animated object starts moving and disable it when the last one stops.

```java
viewport.setContinuousRendering(false);
scene.animation().setActive(true);  // wake the timer and run Entity.update on each tick

// when the animation finishes
scene.animation().setActive(false);
```

Scenes start with animation inactive by default. The panel listens to the current scene while attached. Changing the flag wakes an idle panel without polling or a separate timer. The panel's continuous setting stays unchanged. A held movement key can still drive the camera when animation is inactive.

Call `requestRender()` after changing scene data or setting the camera pose from code. Swing's `repaint()` displays the existing buffer. For example, after receiving a position from a network thread, apply the change to an ordinary entity on the Swing event thread.

```java
SwingUtilities.invokeLater(() -> {
    entity.setPosition(x, y, z);
    viewport.requestRender();
});
```

The request itself is thread-safe. Bursts share a queued refresh, and changes received during rasterization produce a follow-up snapshot. Use `getFramesPresented()` on the event thread to measure actual frame activity.

For custom simulation or input, extend [RenderPanel](src/main/java/e3D/swing/RenderPanel.java).

## Render a frame

```java
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;

import e3D.Scene;
import e3D.entity.Entity;
import e3D.rendering.PerspectiveRenderer;
import e3D.rendering.camera.Camera;
import e3D.rendering.models.Cube;

// inside a method
Camera camera = new Camera();
Entity cube = new Entity("Cube", new Cube(Color.ORANGE));
cube.setPosition(0, 0, -4);
cube.setRotationDegrees(15, 30, 0);

Scene scene = new Scene(camera, List.of(cube), new Color(23, 30, 45));
BufferedImage frame = new BufferedImage(640, 480, BufferedImage.TYPE_INT_ARGB);
PerspectiveRenderer renderer = new PerspectiveRenderer(640, 480);
renderer.render(scene, frame);
```

The camera starts at the origin looking down −Z with +Y up. Choose your own world units. Positive forward movement in `moveLocal` follows the viewing direction. Use `lookAt` for a world-space target. The renderer owns the field of view, clipping planes and directional light. Use `setLightDirection` to choose the light vector.

A scene holds live references to its camera, entity list and geometry. Update them between calls and reuse the framebuffer and renderer. Give each render thread its own renderer. The [cube example](src/test/java/e3D/SceneTest.java) demonstrates picking, depth and camera snapshots. Meshes need a property to participate in hover picking.

## Streaming opaque textures

Use `e3D.rendering.TiledTexture` to build a pyramid once on a machine with enough memory to decode the source. Package the generated folder as a classpath resource.

```java
TiledTexture.write(image, Path.of("resources", "terrain"));
```

At runtime, pass the returned texture directly to a mesh.

```java
TiledTexture terrain = TiledTexture.open(MyApp.class, "/terrain");
if (terrain == null) throw new IOException("Missing terrain pyramid");
Sphere sphere = new Sphere(10, 64, 128, terrain);
```

The BufferedImage represents the resident preview, at most 512 pixels across. Keep the original TiledTexture object on the mesh. Copying it as an ordinary image copies only that preview. Tiles use 128 × 128 RGB pixels plus a border for filtering. Horizontal coordinates wrap, vertical coordinates clamp. The software rasterizer reads individual resources after depth testing. A cached background retains its visible tiles within the existing memory budget for the next camera movement. Other unused tiles are released at frame end. Foreground requests can displace retained tiles when space runs out. Missing tiles fall back to coarser detail.

Standalone renderers load requested tiles within their cache budget in one pass when possible. To bound work, use `renderer.setTileLoadLimit(12)` and render again while `renderer.hasPendingTiles()` is true. Swing handles this automatically, including on-demand mode. Inspect `renderer.getResidentTileCount()` for the current decoded tile count.

## Texture filtering

Opaque meshes use trilinear filtering. A cached pyramid of reduced images averages fine details, then the renderer blends levels using the estimated texture footprint at each projected triangle's center. Horizontal coordinates wrap and vertical coordinates clamp. The reduced images add about one third to the decoded pixel storage of a typical large texture. Transparent textures and sprite billboards retain exact samples for alpha and picking.

## Multithreaded rasterization

Open **Scene Settings → Raster threads** or configure a panel on the Swing event thread. Offscreen renderers support the same limit.

```java
panel.setRasterThreads(2);

// for an independent offscreen renderer
renderer.setRasterThreads(4);
renderer.render(scene, image);
System.out.println(renderer.getParallelBatches());
```

The limit is 1–16 including the calling render thread. The default is 1. Try 2 first on a slower machine. With a higher limit, the performance overlay shows the number of parallel batches dispatched for the displayed frame. `panel.getParallelBatches()` gives the same count. Zero means no work was split.

Large batches of opaque filled triangles can use multiple threads with solid colors, in-memory textures or streamed `TiledTexture` maps. Tile reads follow draw order so `setTileLoadLimit` gives the same intermediate detail at each thread count. A cached background may skip rasterization entirely. Transparent faces, lines, particles and world labels stay serial.

Existing `SurfaceOverlay` implementations retain serial callbacks. Implement [SurfaceOverlay.Parallel](src/main/java/e3D/rendering/SurfaceOverlay.java) to enable parallel marking and blending. In `markSurface`, write only the supplied pixel index and read immutable inputs. Store projected data independently of the most recent face. Implement `composite(int[] pixels, int start, int end)` to blend only the half-open range `[start, end)`. JarLauncher's country borders and geographic grid use this contract.

Compare the same moving view at a fixed resolution with adaptive resolution off. For a repeatable 1280 × 720 offscreen comparison on Windows, run these commands from the project root with a JDK on PATH.

```powershell
.\build-e3D.ps1
java "-Djava.awt.headless=true" -cp ".e3D-build/e3D.jar;.e3D-build/test-classes" e3D.RasterThreadTest --benchmark
```

The benchmark rotates between one, two and four threads, warms up each configuration for 20 frames and reports the median of 31 timed frames. It uses an in-memory textured sphere and overlapping cubes with background caching off.

## Rendering options

- Use the longer `render` overload for viewport scaling, blending, supersampling and an optional `EntityHits` buffer.
- For an immutable first mesh, `setBackgroundCaching(true)` reuses color and depth once the view settles. Use a single opaque mesh without children. Moving other entities still depth-test against it. Replace the mesh or reset caching after editing vertices in place. Replace texture images when pixels change.
- Pass a `SurfaceOverlay` to the renderer constructor for application-defined drawing on opaque surfaces.

### Skip offscreen meshes

For a stable triangle mesh, build a box once in model coordinates before publishing it to the scene.

```java
Sphere model = new Sphere(1, 64, 128, Color.BLUE);
model.rebuildMeshBounds();
Entity planet = new Entity("Planet", model);
planet.setPosition(0, 0, -5);
```

The renderer tests the box against all six view boundaries on each draw. Movement, rotation and scaling need no rebuild. Children, particles and lines remain independent. Call `model.clearMeshBounds()` before editing a mesh and `model.rebuildMeshBounds()` when done. Direct list or vertex edits cannot automatically invalidate cached bounds. Rebuild bounds on copies separately. Unbounded meshes use normal triangle clipping. Standalone callers can inspect `renderer.meshesCulled` after each render.

### Triangle spatial indexes

Build an index once per stable mesh, including each LOD alternative that needs one.

```java
import e3D.rendering.models.MeshIndex;

// choose one hierarchy per mesh
earth.rebuildMeshIndex(MeshIndex.Type.OCTREE);
moon.rebuildMeshIndex(MeshIndex.Type.BVH);
```

The octree places face centers in spatial octants. The bounding volume hierarchy (BVH) splits faces into groups of similar size. Both reject whole groups outside the view or missed by a ray. Exact triangle tests and the original face order still determine the result. Both work in model space, so moving the entity is inexpensive. They index individual triangle lists. Entity trees, lines, particles and model children keep their own traversal.

Use `model.rebuildMeshBounds()` to refresh an active hierarchy after geometry edits. `model.clearMeshBounds()` drops both bounds and index. After clearing, call `rebuildMeshIndex` to opt back in. Build before sharing a mesh with the render worker. Small meshes or views showing the entire mesh may be faster with only a box.

### Panoramic backgrounds

Use a 2:1 equirectangular `BufferedImage` spanning 360° horizontally and 180° vertically. The center faces −Z, the right quarter faces +X and the top is +Y. The seam wraps behind the default camera.

```java
import e3D.rendering.PanoramicSky;

PanoramicSky sky = new PanoramicSky(starTexture)
    .withRotationDegrees(0, -45, 24)
    .withBrightness(.85)
    .withTint(Color.WHITE)
    .withOpacity(1);

Scene scene = new Scene(camera, entities, Color.BLACK, new SceneAnimation(), sky);
```

For six equal square images use `PanoramicSky.cubemap(right, left, top, bottom, back, front)` in +X, −X, +Y, −Y, +Z, −Z order. Supply outward views from the cube center. Side faces have +Y at the top. The top and bottom faces have +Z and −Z at their top edges respectively. Bilinear filtering clamps within each face.

Both forms copy the supplied pixels once. Reuse the sky across frames. Each `with` method returns a new sky sharing the pixel data. Rotation takes pitch, yaw and roll in degrees around X, Y and Z. Brightness multiplies RGB, tint multiplies color and alpha, and opacity ranges from 0 to 1. The camera can turn and zoom without translating the sky. Sky pixels never own picks or write depth.

### Procedural skies

Pass an immutable `Scene.Sky` as the fifth scene argument. Existing constructors keep the flat background. The renderer clears to the background color and calls the sky before geometry on a cache miss. Write packed ARGB into the supplied raster. Leave pixels untouched to retain the clear color. Sky pixels never set depth or pick ownership. Override `Sky.composite` to tint distant opaque geometry after the first depth pass. Its read-only depth array contains projected values from −1 to +1 and positive infinity for uncovered pixels.

```java
Scene.Sky sky = (pixels, width, height, view, projection) -> {
    for (int y = 0; y < height; y++) {
        int blue = 90 + 150 * y / height;
        java.util.Arrays.fill(pixels, y * width, (y + 1) * width, 0xff204000 | blue);
    }
};
Scene scene = new Scene(camera, entities, Color.BLACK, new SceneAnimation(), sky);
```

The view and projection matrices describe the current frame. Dimensions include adaptive scaling and supersampling. Keep the painter immutable and replace it when its inputs change. Equal painters share the same background cache entry.

## Package guide

| Package | Contents |
| --- | --- |
| `e3D` | Scene, RenderLayer and SceneAnimation |
| `e3D.entity` | Entity transforms, parent-child relationships and metadata |
| `e3D.interaction` | EntityHits, LineHits, rays, triangle intersections and click events |
| `e3D.math` | Matrices, vectors, vertices, quaternions and Bézier curves |
| `e3D.obj` | Wavefront OBJ loading, material parsing and ZIP archives |
| `e3D.rendering` | PerspectiveRenderer, SurfaceOverlay, textures, filtering and rasterization |
| `e3D.rendering.camera` | Camera pose and movement |
| `e3D.rendering.input` | Keyboard polling |
| `e3D.rendering.models` | Meshes, draw batches, shapes, particles, lines, billboards and labels |
| `e3D.swing` | ScenePanel, render scheduling, adaptive resolution and settings |

### Updating imports after the package reorganization

Recompile clients after changing imports. Scene construction, rendering and raycasting calls stay the same.

| Previous location | New location |
| --- | --- |
| `e3D.entity.EntityHits` and `e3D.rendering.util.LineHits` | `e3D.interaction` |
| `e3D.rendering.util.BezierLine` | `e3D.math` |
| `e3D.rendering.util.DrawBatch` | `e3D.rendering.models` |
| `BackgroundKey`, `LineLayer`, `SurfaceOverlay` and `Texture` in `e3D.rendering.util` | `e3D.rendering` |
| `e3D.obj.TextureDecoder` | `e3D.rendering.TextureDecoder` |
| `ObjStuff`, `MtlStuff` and `ZipStuff` in `e3D.obj` | `ObjParser`, `MtlParser` and `ObjArchive` in the same package |
