package e3D.entity;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Map;

import e3D.RenderLayer;
import e3D.math.Matrix4;
import e3D.math.Vector3;
import e3D.rendering.models.MeshLod;
import e3D.rendering.models.Model;

/**
 * Places an optional model relative to its parent. The scale and rotation (in radians) act on local
 * geometry before position translates it. A null model groups children. Several entities can share a model
 * while keeping their own transforms and hover properties.
 */
public class Entity {

    //========
    // Fields
    //========

    /** A null layer inherits the parent assignment. Unassigned roots draw at order zero. */
    private RenderLayer layer;
    private Entity parent;
    private List<Entity> children;
    private List<Entity> childView = List.of();

    public String name;
    public Model model;
    public MeshLod lod;
    public BufferedImage texture;
    public Vector3 position = new Vector3();
    public Vector3 rotation = new Vector3();
    public Vector3 scale = new Vector3(1, 1, 1);
    public float movementSpeed;
    public float rotationSpeed;
    public boolean hidden;
    /** Displayed in insertion order when hovering over this entity. */
    public Map<String, Object> properties = new LinkedHashMap<>();

    //==============
    // Constructors
    //==============

    public Entity(Model model) { this(null, model); }
    public Entity(String name, Model model) {
        this.name = name;
        this.model = model;
    }

    //=========
    // Methods
    //=========

    /**
     * Called by ScenePanel on the Swing event thread for a simulation tick.
     * Multiply a rate per second by dt to get the change for this tick. Rendering
     * a snapshot directly does not advance the simulation.
     * @param dt elapsed simulation step in seconds
     */
    public void update(float dt) {}

    /**
     * Attaches a subtree in insertion order. Reparenting preserves local coordinates,
     * so world placement may change. Edit the hierarchy between update passes.
     */
    public final void addChild(Entity child) {
        Objects.requireNonNull(child, "child");
        if (child.parent == this) return;

        // validate before detaching so a rejected edit leaves both trees intact
        for (Entity ancestor = this; ancestor != null; ancestor = ancestor.parent) {
            if (ancestor == child) throw new IllegalArgumentException("Entity hierarchy cycle");
        }

        if (children == null) {
            children = new ArrayList<>();
            childView = Collections.unmodifiableList(children);
        }

        child.detach();
        children.add(child);
        child.parent = this;
    }

    /** Removes a direct child by identity, retaining its local transform and descendants. */
    public final boolean removeChild(Entity child) {
        if (child == null || child.parent != this) return false;

        // entity subclasses may define value equality for otherwise distinct nodes
        for (int i = 0; i < children.size(); i++) {
            if (children.get(i) != child) continue;

            children.remove(i);
            child.parent = null;
            return true;
        }

        return false;
    }

    public final void detach() {
        if (parent != null) parent.removeChild(this);
    }

    /** Advances the parent before its descendants, including hidden nodes. */
    public final void updateTree(float seconds) {
        update(seconds);
        for (int i = 0; i < childView.size(); i++) childView.get(i).updateTree(seconds);
    }

    public Entity property(String key, Object value) {
        properties.put(key, value);
        return this;
    }

    public final Model selectModel(Matrix4 view, Matrix4 world, double focalPixels) {
        if (lod == null || view == null) return model;

        return lod.select(model, view, world, focalPixels);
    }

    /** Copies the subtree as a detached root, sharing models and textures with the worker. */
    public Entity snapshot() {
        Entity copy = new Entity(name, model);
        copyStateTo(copy);
        return copy;
    }

    //==================
    // Internal Methods
    //==================

    protected final void copyStateTo(Entity copy) {
        copy.position.set(position);
        copy.rotation.set(rotation);
        copy.scale.set(scale);
        copy.hidden = hidden;
        copy.lod = lod;
        copy.layer = (layer == null) ? null : layer.snapshot();
        copy.texture = texture;
        copy.movementSpeed = movementSpeed;
        copy.rotationSpeed = rotationSpeed;

        if (properties != null) copy.properties.putAll(properties);

        // each snapshot links only to its own descendants, never back to live parents
        for (int i = 0; i < childView.size(); i++) {
            Entity child = childView.get(i);
            copy.addChild(child.snapshot());
        }
    }

    //=========
    // Getters
    //=========

    public final RenderLayer getLayer() { return layer; }
    public final Entity getParent() { return parent; }
    public final List<Entity> getChildren() { return childView; }
    public final Matrix4 getLocalTransform() { return Matrix4.makeTransform(this); }

    public final Matrix4 getWorldTransform() {
        Matrix4 local = getLocalTransform();
        return (parent == null) ? local : parent.getWorldTransform().multiply(local);
    }

    public final Vector3 getWorldPosition() {
        Matrix4 world = getWorldTransform();
        return new Vector3(world.m03, world.m13, world.m23);
    }

    public String getName() { return name; }
    public Model getModel() { return model; }

    //=========
    // Setters
    //=========

    public final void setLayer(RenderLayer val) { layer = val; }
    public void setPosition(float x, float y, float z) { position.set(x, y, z); }
    public void setScale(float x, float y, float z) { scale.set(x, y, z); }
    public void setScale(float s) { scale.set(s, s, s); }
    
    public void setRotationDegrees(float x, float y, float z) {
        rotation.set((float) Math.toRadians(x), (float) Math.toRadians(y), (float) Math.toRadians(z));
    }

}
