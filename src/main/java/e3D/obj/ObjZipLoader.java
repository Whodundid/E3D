package e3D.obj;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import e3D.math.Vertex;
import e3D.rendering.models.Model;
import e3D.rendering.models.Triangle;

/**
 * Builds a model from an OBJ archive. Material names link faces to surface
 * definitions and relative paths locate their images. The flipV option bridges
 * texture conventions that place the vertical origin at opposite edges.
 */
public class ObjZipLoader {

    //================
    // Static Methods
    //================

    public static Model loadModelFromZip(String fileName) { return loadModelFromZip(fileName, null, true); }
    public static Model loadModelFromZip(String fileName, boolean flipV) {
        return loadModelFromZip(fileName, null, flipV);
    }

    public static Model loadModelFromZip(String fileName, String objFileName, boolean flipV) {
        String resource = (fileName.startsWith("/")) ? fileName : "/" + fileName;
        try (InputStream input = ObjZipLoader.class.getResourceAsStream(resource)) {
            if (input == null) throw new IOException("Missing ZIP resource: " + fileName);

            return loadEntries(ObjArchive.readZipToMemory(input), objFileName, flipV);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Model loadModelFromZip(File zipFile, String objPathOrNull, boolean flipV) {
        try {
            return loadEntries(ObjArchive.readZipToMemory(zipFile), objPathOrNull, flipV);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    //=======================
    // Static Helper Methods
    //=======================

    private static Model loadEntries(Map<String, byte[]> zipMap, String objPathOrNull, boolean flipV) {
        try {
            // select the requested mesh or the first OBJ entry
            String objKey = (objPathOrNull != null)
                ? ObjArchive.normalizePath(objPathOrNull)
                : ObjArchive.findFirstWithExtension(zipMap.keySet(), ".obj")
            ;
            
            if (objKey == null || !zipMap.containsKey(objKey)) {
                throw new IOException("Missing OBJ entry in ZIP: " + objKey);
            }

            // parse OBJ (positions, uvs, normals, faces, mtllib/usemtl)
            var objData = ObjParser.parseObj(new String(zipMap.get(objKey), StandardCharsets.UTF_8), flipV);

            Model model = new Model();

            // parse MTLs and load textures
            String objDir = ObjArchive.parentDir(objKey);
            Map<String, Material> mtlByName = new LinkedHashMap<>();

            for (String mtlRel : objData.mtlFiles) {
                String mtlKey = ObjArchive.resolveZipPath(objDir, mtlRel);

                byte[] mtlBytes = zipMap.get(mtlKey);
                if (mtlBytes == null) continue;

                var parsed = MtlParser.parseMtl(new String(mtlBytes, StandardCharsets.UTF_8));
                // register materials + their textures into model
                String mtlDir = ObjArchive.parentDir(mtlKey);

                for (var m : parsed.values()) {
                    int midx = model.ensureMaterial(m.name);
                    Material mm = model.materials.get(midx);

                    // copy scalars
                    mm.Ns = m.Ns;
                    mm.d = m.d;
                    mm.illum = m.illum;
                    mm.Ka_r = m.Ka[0];
                    mm.Ka_g = m.Ka[1];
                    mm.Ka_b = m.Ka[2];
                    mm.Kd_r = m.Kd[0];
                    mm.Kd_g = m.Kd[1];
                    mm.Kd_b = m.Kd[2];
                    mm.Ks_r = m.Ks[0];
                    mm.Ks_g = m.Ks[1];
                    mm.Ks_b = m.Ks[2];

                    // textures
                    mm.mapKdTexIndex = ObjArchive.ensureTextureFromMap(model, zipMap, mtlDir, m.map_Kd);
                    mm.mapKsTexIndex = ObjArchive.ensureTextureFromMap(model, zipMap, mtlDir, m.map_Ks);
                    mm.mapDTexIndex = ObjArchive.ensureTextureFromMap(model, zipMap, mtlDir, m.map_d);
                    mm.mapBumpTexIndex = ObjArchive.ensureTextureFromMap(model, zipMap, mtlDir, m.map_bump);

                    mtlByName.put(m.name, mm);
                }
            }

            // build triangles & tag materials
            for (var face : objData.faces) {
                int n = face.refs.size();
                if (n < 3) continue;

                int matIndex = (face.materialName != null) ? model.ensureMaterial(face.materialName) : -1;
                Material material = (matIndex >= 0) ? model.materials.get(matIndex) : null;

                Vertex v0 = ObjParser.makeVertex(objData, face.refs.get(0));

                for (int i = 1; i < n - 1; i++) {
                    Vertex v1 = ObjParser.makeVertex(objData, face.refs.get(i));
                    Vertex v2 = ObjParser.makeVertex(objData, face.refs.get(i + 1));
                    // after you?ve parsed materials and loaded textures from the MTL:
                    Triangle t = new Triangle(v0.copy(), v1.copy(), v2.copy(), Color.WHITE);

                    // attach diffuse texture if the active material has one
                    BufferedImage diffuse = null;

                    if (material != null && material.mapKdTexIndex >= 0 && material.mapKdTexIndex < model.textures.size()) {
                        diffuse = model.textures.get(material.mapKdTexIndex).image; // or however you store it
                    }

                    t.texture = diffuse;

                    // use Kd to modulate the texture color
                    if (material != null) {
                        int r = Math.round(Math.max(0, Math.min(1, material.Kd_r)) * 255f);
                        int g = Math.round(Math.max(0, Math.min(1, material.Kd_g)) * 255f);
                        int b = Math.round(Math.max(0, Math.min(1, material.Kd_b)) * 255f);
                        int a = Math.round(Math.max(0, Math.min(1, material.d)) * 255f); // opacity if you care; otherwise 255
                        t.color = new Color(r, g, b, a);
                    }
                    else {
                        t.color = Color.WHITE;
                    }

                    model.triangles.add(t);
                    // set tri material
                    model.triMaterial.add(matIndex);
                }
            }

            model.syncTriMaterial();

            return model;
        }
        catch (Exception ex) {
            throw new IllegalArgumentException("Cannot load ZIP model: " + ex.getMessage(), ex);
        }
    }

}
