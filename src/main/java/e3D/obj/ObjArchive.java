package e3D.obj;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import e3D.rendering.models.Model;

/**
 * Resolves asset paths within an in-memory ZIP. The OBJ file and its referenced
 * material library can occupy different directories inside the archive.
 */
public class ObjArchive {

    //================
    // Static Methods
    //================

    static Map<String, byte[]> readZipToMemory(File f) throws IOException {
        try (InputStream input = new FileInputStream(f)) {
            return readZipToMemory(input);
        }
    }

    static Map<String, byte[]> readZipToMemory(InputStream input) throws IOException {
        Map<String, byte[]> map = new LinkedHashMap<>();
        long total = 0;
        
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(input))) {
            ZipEntry e;
            byte[] buf = new byte[64 * 1024];
            
            while ((e = zis.getNextEntry()) != null) {
                if (e.isDirectory()) continue;

                var baos = new ByteArrayOutputStream();
                int r;
                while ((r = zis.read(buf)) >= 0) {
                    total += r;
                    if (baos.size() + (long) r > 256L * 1024 * 1024 || total > 512L * 1024 * 1024) {
                        throw new IOException("ZIP model exceeds memory budget");
                    }

                    baos.write(buf, 0, r);
                }
                map.put(normalizePath(e.getName()), baos.toByteArray());
            }
        }

        return map;
    }

    static String findFirstWithExtension(Set<String> keys, String extLower) {
        for (String k : keys) {
            if (k.endsWith(extLower)) return k;
        }

        return null;
    }

    static String parentDir(String p) {
        int i = p.lastIndexOf('/');
        return (i >= 0) ? p.substring(0, i + 1) : "";
    }

    static String resolveZipPath(String baseDir, String rel) {
        String r = rel.replace('\\', '/').replaceAll("/+", "/");
        if (r.startsWith("/")) r = r.substring(1);
        return normalizePath(Path.of(baseDir).resolve(r).normalize().toString());
    }

    static int ensureTextureFromMap(Model model, Map<String, byte[]> zip, String baseDir, String pathRel) {
        if (pathRel == null) return -1;

        String key = resolveZipPath(baseDir, pathRel);
        byte[] data = zip.get(key);
        if (data == null) return -1;

        try (var bais = new ByteArrayInputStream(data)) {
            var img = ImageIO.read(bais);
            if (img == null) return -1;

            return model.ensureTexture(key, img);
        }
        catch (IOException ignored) {
            return -1;
        }
    }

    public static String normalizePath(String p) {
        return p.replace('\\', '/').replaceAll("/+", "/").toLowerCase(Locale.ROOT);
    }

}
