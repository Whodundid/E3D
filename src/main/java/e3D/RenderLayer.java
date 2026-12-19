package e3D;

import java.util.Objects;

/**
 * A shared visibility switch and compositing order for entities. Layers at
 * the same order share depth. Higher orders draw over the completed lower
 * orders, with independent depth testing within each order.
 */
public final class RenderLayer {

    //========
    // Fields
    //========

    private final String name;
    private int order;
    private boolean visible = true;

    //==============
    // Constructors
    //==============

    public RenderLayer(String name) { this(name, 0); }
    public RenderLayer(String name, int order) {
        this.name = Objects.requireNonNull(name, "name");
        this.order = order;
    }

    //=========
    // Methods
    //=========

    /** Capture settings on the scene thread before the worker begins rendering. */
    public RenderLayer snapshot() {
        RenderLayer copy = new RenderLayer(name, order);
        copy.visible = visible;
        return copy;
    }

    //=========
    // Getters
    //=========

    public String getName() { return name; }
    public int getOrder() { return order; }
    public boolean isVisible() { return visible; }

    //=========
    // Setters
    //=========

    public void setOrder(int val) { order = val; }
    public void setVisible(boolean val) { visible = val; }

}

