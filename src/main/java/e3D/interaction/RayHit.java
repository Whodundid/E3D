package e3D.interaction;

import e3D.entity.Entity;
import e3D.math.Vector2;
import e3D.math.Vector3;
import e3D.rendering.models.Model;
import e3D.rendering.models.Triangle;

/**
 * A triangle intersection. Position and unit face normal are in world coordinates.
 * The weights correspond to vertices 0, 1 and 2. UV is interpolated before texture
 * wrapping. The entity owns the hit even when the face belongs to a child model.
 */
public record RayHit(
    Entity entity,
    Model model,
    Triangle triangle,
    int faceIndex,
    int layerOrder,
    double distance,
    Vector3 position,
    Vector3 normal,
    Vector3 barycentric,
    Vector2 uv
) {}

