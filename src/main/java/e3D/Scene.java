package e3D;

import java.awt.Color;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;

import e3D.entity.Entity;
import e3D.rendering.camera.Camera;

/**
 * Ordered roots of entity trees. Attached entries are skipped at the top level.
 * The camera, list, layers and entities remain live so applications
 * can animate them between frames. Keep them stable during a render call.
 */
public record Scene(
    Camera camera,
    List<? extends Entity> entities,
    Color background,
    SceneAnimation animation
){

    /**
     * Creates a black scene with no animation request. Entity order matters when
     * background caching is enabled because only the first entity is considered.
     */
    public Scene(Camera camera, List<? extends Entity> entities) {
        this(camera, entities, Color.BLACK);
    }

    public Scene(Camera camera, List<? extends Entity> entities, Color background) {
        this(camera, entities, background, new SceneAnimation());
    }

    public Scene {
        Objects.requireNonNull(animation, "animation");
        Objects.requireNonNull(camera, "camera");
        Objects.requireNonNull(entities, "entities");
        Objects.requireNonNull(background, "background");
    }

    //=========
    // Methods
    //=========

    /** Advances each tree in root order. Keep tree structure stable during this pass. */
    public void update(float seconds) {
        for (Entity entity : entities) {
            if (entity.getParent() == null) entity.updateTree(seconds);
        }
    }

    /** Lists distinct explicitly assigned layers in tree order, including hidden ones. */
    public List<RenderLayer> layers() {
        Set<RenderLayer> layers = new LinkedHashSet<>();
        for (Entity root : entities) {
            if (root.getParent() == null) collectLayers(root, layers);
        }
        return List.copyOf(layers);
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static void collectLayers(Entity node, Set<RenderLayer> layers) {
        if (node.getLayer() != null) layers.add(node.getLayer());
        for (Entity child : node.getChildren()) collectLayers(child, layers);
    }

}
