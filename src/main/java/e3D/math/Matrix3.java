package e3D.math;

/**
 * A linear map stored as three consecutive rows. Each output component is the
 * dot product of a row with the input XYZ coordinates. This can rotate or scale
 * a vector. Translation requires an extra coordinate as in {@link Matrix4}.
 */
public class Matrix3 {

    //========
    // Fields
    //========

    public double[] values;

    //==============
    // Constructors
    //==============

    public Matrix3(double[] values) {
        if (values.length != 9) throw new IllegalArgumentException("Nine elements required");

        this.values = values.clone();
    }

    //=========
    // Methods
    //=========

    public Matrix3 multiply(Matrix3 other) {
        double[] result = new double[9];

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                for (int i = 0; i < 3; i++) {
                    result[row * 3 + col] += this.values[row * 3 + i] * other.values[i * 3 + col];
                }
            }
        }

        return new Matrix3(result);
    }

    public Vector3 transform(Vector3 in) {
        float x = (float) (in.x * values[0] + in.y * values[1] + in.z * values[2]);
        float y = (float) (in.x * values[3] + in.y * values[4] + in.z * values[5]);
        float z = (float) (in.x * values[6] + in.y * values[7] + in.z * values[8]);

        return new Vector3(x, y, z);
    }

}
