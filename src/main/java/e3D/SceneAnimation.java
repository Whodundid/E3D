package e3D;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A scene's request for recurring updates. Change this on the scene owner's
 * thread so a sleeping viewport can wake without polling the scene.
 */
public final class SceneAnimation {

    //========
    // Fields
    //========

    private boolean active;
    private List<Runnable> listeners;

    //==============
    // Constructors
    //==============

    public SceneAnimation() { this(false); }
    public SceneAnimation(boolean active) { this.active = active; }

    //=========
    // Methods
    //=========

    /**
     * Registers a wake-up callback. A viewport can stop its idle timer and still
     * hear when the scene needs recurring updates again.
     */
    public void addListener(Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        if (listeners == null) listeners = new ArrayList<>();
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        if (listeners != null) listeners.remove(listener);
    }

    //=========
    // Getters
    //=========

    public boolean isActive() { return active; }

    //=========
    // Setters
    //=========

    public void setActive(boolean active) {
        if (this.active == active) return;
        this.active = active;

        // a callback may replace the displayed scene and detach its listener
        if (listeners == null) return;
        for (Runnable listener : List.copyOf(listeners)) listener.run();
    }

}
