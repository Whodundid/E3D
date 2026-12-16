package e3D.rendering.models;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Objects;

import e3D.math.Vector3;

/** An upright rectangular pane anchored at the entity origin, sized in viewport pixels. */
public final class Billboard extends Particles {

    //==============
    // Constructors
    //==============

    public Billboard(int width, int height, Color color) {
        super(Shape.RECTANGLE, width, height, color, new Vector3());
    }

    public Billboard(int width, int height, BufferedImage image) {
        this(width, height, Color.WHITE);
        setTexture(Objects.requireNonNull(image));
    }

    /**
     * Uses the image dimensions as viewport pixels. Only the anchor moves through
     * the camera transform. The rectangle stays aligned with the screen as the camera turns.
     */
    public Billboard(BufferedImage image) {
        this(image.getWidth(), image.getHeight(), image);
    }

    //===========
    // Overrides
    //===========

    @Override
    public Billboard copy() {
        Billboard copy = new Billboard(width, height, color);
        copySettingsTo(copy);
        return copy;
    }

}
