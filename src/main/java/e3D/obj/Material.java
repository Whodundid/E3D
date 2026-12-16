package e3D.obj;

/**
 * Wavefront surface data. Ka, Kd and Ks describe ambient, diffuse and specular
 * colors. The diffuse texture index refers to the owning model's texture list.
 * The CPU triangle shader uses face color, texture and vertex brightness.
 */
public class Material {

    //========
    // Fields
    //========

    public String name;
    public float Ns = 0f; // spec exponent
    public float d = 1f; // opacity (or 1 - Tr)
    public int illum = 2;
    public float Ka_r = 0;
    public float Ka_g = 0;
    public float Ka_b = 0; // ambient
    public float Kd_r = 1;
    public float Kd_g = 1;
    public float Kd_b = 1; // diffuse
    public float Ks_r = 0;
    public float Ks_g = 0;
    public float Ks_b = 0; // specular
    // indices into Model.textures (or -1 if none)
    public int mapKdTexIndex = -1; // diffuse/albedo
    public int mapKsTexIndex = -1; // specular
    public int mapDTexIndex = -1; // opacity
    public int mapBumpTexIndex = -1; // normal/bump

    //==============
    // Constructors
    //==============

    public Material() {}
    public Material(String name) { this.name = name; }

    //=========
    // Methods
    //=========

    public Material copy() {
        Material m = new Material(name);
        m.Ns = Ns;
        m.d = d;
        m.illum = illum;
        m.Ka_r = Ka_r;
        m.Ka_g = Ka_g;
        m.Ka_b = Ka_b;
        m.Kd_r = Kd_r;
        m.Kd_g = Kd_g;
        m.Kd_b = Kd_b;
        m.Ks_r = Ks_r;
        m.Ks_g = Ks_g;
        m.Ks_b = Ks_b;
        m.mapKdTexIndex = mapKdTexIndex;
        m.mapKsTexIndex = mapKsTexIndex;
        m.mapDTexIndex = mapDTexIndex;
        m.mapBumpTexIndex = mapBumpTexIndex;
        return m;
    }

}
