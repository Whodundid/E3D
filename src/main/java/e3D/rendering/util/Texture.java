package e3D.rendering.util;

import java.awt.image.BufferedImage;

/**
 * Associates an asset path with its decoded pixels. Material indices can
 * refer to a shared image instead of storing a copy for each triangle.
 */
public class Texture {

    //========
    // Fields
    //========

    public final String path;
    public final BufferedImage image;

    //==============
    // Constructors
    //==============

    public Texture(String path, BufferedImage image) {
        this.path = path;
        this.image = image;
    }

}
