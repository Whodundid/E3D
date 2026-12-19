# e3D roadmap

The [usage guide](README.md) covers shipped APIs. The [developer guide](DEVELOPING.md) follows a frame through the renderer. The remaining entries below describe proposed work.

| Priority | Feature | Status and scope |
| --- | --- | --- |
| 1 | Expanded performance diagnostics | Implemented for Swing frames, including CPU timing, geometry work and tile residency |
| 2 | Adaptive render resolution | Implemented for camera interaction, opt-in with idle restoration |
| 3 | Frustum culling and bounding volumes | Implemented for opt-in triangle mesh boxes, enabled for Earth and Moon |
| 4 | Scene graph and transformation hierarchy | Implemented. [Entity trees](README.md#entity-hierarchy) compose transforms and preserve independent picking |
| 5 | Rendering layers | Implemented. [Rendering layers](README.md#rendering-layers) group visibility, share depth by order and support overlays |
| 6 | World-space labels | Implemented. [WorldLabel](README.md#world-space-labels) supports multiline text, screen offsets, depth and picking |
| 7 | Raycasting and interaction API | Implemented. [Raycasting](README.md#raycasting-and-interaction) supports camera rays, mesh intersections and Swing clicks |
| 8 | Multithreaded rasterization | [Opt-in parallel rows](README.md#multithreaded-rasterization) for opaque meshes, streamed textures and compatible surface overlays |
| 9 | Geometry LOD | Implemented. [Geometry LOD](README.md#geometry-lod) selects prebuilt meshes by projected size |
| 10 | Orthographic projection | Next. Support parallel views with distance-independent scale |
| 11 | Materials system | Unify surface shading and texture controls |
| 12 | Scene serialization | Save and restore reusable scene state |

## Additional implemented features

- [Octrees and bounding volume hierarchies](README.md#triangle-spatial-indexes) for mesh frustum culling and ray queries.
- [Panoramic backgrounds](README.md#panoramic-backgrounds) from equirectangular images and six-face cubemaps.
- [Procedural skies](README.md#procedural-skies) for camera-dependent backgrounds such as the globe atmosphere.

## Additional candidates

- Import glTF and GLB alongside OBJ. Add keyframes, interpolation and animation timelines.
- Add directional, point and spot lights and distance fog.
- Explore section planes, multiple viewports and distance, angle and area tools.
- Build screenshot and video export on the [existing offscreen render path](README.md#render-a-frame).
- Evaluate scene-wide indexing of moving entities and custom render passes for application extensions.
