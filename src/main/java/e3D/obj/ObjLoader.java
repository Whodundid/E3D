package e3D.obj;

import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import e3D.rendering.models.Model;
import e3D.rendering.models.Triangle;

/**
 * Loads plain OBJ geometry with white faces. See {@link ObjZipLoader} for
 * archives that also contain material definitions and texture images.
 */
public final class ObjLoader {

    //==============
    // Constructors
    //==============

    private ObjLoader() {}

    //================
    // Static Methods
    //================

    public static Model loadModelFromObjFile(String resource) {
        String path = (resource.startsWith("/")) ? resource : "/" + resource;
        try (InputStream input = ObjLoader.class.getResourceAsStream(path)) {
            if (input == null) throw new IOException("Missing OBJ resource: " + resource);
            return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Model loadModelFromObjFile(File file) {
        try {
            return parse(Files.readString(file.toPath()));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Triangulates each polygon as a fan around its first corner. Convex faces
     * work directly. Triangulate concave faces before import if a fan would cross
     * outside the polygon.
     */
    public static Model parse(String text) throws IOException {
        var data = ObjParser.parseObj(text, true);
        Model model = new Model();

        for (var face : data.faces) {
            for (int i = 1; i + 1 < face.refs.size(); i++) {
                model.triangles.add(
                    new Triangle(
                        ObjParser.makeVertex(data, face.refs.get(0)),
                        ObjParser.makeVertex(data, face.refs.get(i)),
                        ObjParser.makeVertex(data, face.refs.get(i + 1)),
                        Color.WHITE
                    )
                );
            }
        }

        return model;
    }

}
