package e3D.rendering;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Subsamples textures during decoding to bound their largest dimension. */
public final class TextureDecoder {

    //==============
    // Constructors
    //==============

    private TextureDecoder() {}

    //================
    // Static Methods
    //================

    /**
     * Requests a subsampled decode so a large source can supply a smaller image
     * without first allocating a full-resolution output raster.
     */
    public static BufferedImage read(InputStream source, int maximumDimension) throws IOException {
        if (maximumDimension < 1) throw new IllegalArgumentException("Positive image limit required");

        try (ImageInputStream stream = ImageIO.createImageInputStream(source)) {
            if (stream == null) throw new IOException("Cannot open image stream");

            var readers = ImageIO.getImageReaders(stream);

            if (!readers.hasNext()) {
                throw new IOException("Unsupported image format");
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);

                int largest = Math.max(reader.getWidth(0), reader.getHeight(0));
                int step = Math.max(1, (int) Math.ceil((double) largest / maximumDimension));
                var params = reader.getDefaultReadParam();
                params.setSourceSubsampling(step, step, 0, 0);

                return reader.read(0, params);
            }
            finally {
                reader.dispose();
            }
        }
    }

}
