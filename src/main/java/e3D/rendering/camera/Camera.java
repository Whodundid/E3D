package e3D.rendering.camera;

import e3D.math.Matrix4;
import e3D.math.Quaternion;
import e3D.math.Vector3;

/** Unrestricted right-handed camera at the origin, looking down local -Z with +Y up. */
public class Camera {

    //========
    // Fields
    //========

    public final Vector3 position = new Vector3();
    protected Quaternion orientation = Quaternion.identity();

    //=========
    // Methods
    //=========

    /** Captures the pose for a frame so further input can move the live camera independently. */
    public Camera snapshot() {
        Camera copy = new Camera();
        copy.position.set(position);
        copy.orientation = getOrientation();

        return copy;
    }

    public void move(Vector3 delta) { position.set(position.add(delta)); }

    public void moveWorld(float dx, float dy, float dz) { move(new Vector3(dx, dy, dz)); }

    /** Positive forward distance moves along the viewing direction. */
    public void moveLocal(float right, float up, float forward) {
        Vector3 horizontal = getRight().mul(right);
        Vector3 vertical = getUp().mul(up);
        Vector3 depth = getForward().mul(forward);

        move(horizontal.add(vertical).add(depth));
    }

    /** Turn around local up, then around the resulting right axis. Angles are in radians. */
    public void turn(float yawRadians, float pitchRadians) {
        Quaternion.Basis basis = orientation.toBasis();
        Quaternion yaw = Quaternion.fromAxisAngle(basis.up, yawRadians);
        Vector3 right = yaw.rotate(basis.right);
        Quaternion pitch = Quaternion.fromAxisAngle(right, pitchRadians);

        orientation = pitch.mul(yaw).mul(orientation).normalize();
    }

    /**
     * Aims the local forward axis at a world point. The view matrix then performs
     * the inverse change of frame, expressing the world relative to this camera.
     */
    public void lookAt(Vector3 target) {
        Vector3 direction = target.sub(position);
        setOrientationLook(direction, new Vector3(0, 1, 0), 0);
    }

    public void slerpTo(Quaternion target, float t) { orientation = Quaternion.slerp(orientation, target, t); }

    //=========
    // Getters
    //=========

    public Vector3 getForward() { return orientation.toBasis().forward; }

    public Vector3 getRight() { return orientation.toBasis().right; }

    public Vector3 getUp() { return orientation.toBasis().up; }

    public Matrix4 getViewMatrix() { return Matrix4.lookAt(position, position.add(getForward()), getUp()); }

    public Vector3 getEulerDegrees() {
        Quaternion.Basis basis = orientation.toBasis();
        Vector3 forward = basis.forward;
        double horizontal = Math.hypot(forward.x, forward.z);
        double pitch = Math.atan2(forward.y, horizontal);
        double yaw = Math.atan2(-forward.x, -forward.z);
        double roll = Math.atan2(-basis.right.y, basis.up.y);

        // looking straight up or down couples yaw and roll. Keep the combined turn in yaw.
        if (horizontal < 1e-6) {
            yaw = Math.atan2(-basis.right.z, basis.right.x);
            roll = 0;
        }

        return new Vector3(
            (float) Math.toDegrees(pitch),
            (float) Math.toDegrees(yaw),
            (float) Math.toDegrees(roll)
        );
    }

    public Quaternion getOrientation() {
        return new Quaternion(orientation.x, orientation.y, orientation.z, orientation.w);
    }

    //=========
    // Setters
    //=========

    public void setOrientation(Quaternion q) { orientation = new Quaternion(q.x, q.y, q.z, q.w).normalize(); }

    public void setOrientationLook(Vector3 forward, Vector3 upHint, float roll) {
        Vector3 f = forward.normalize();
        if (f.len() == 0) throw new IllegalArgumentException("Zero look direction");

        Vector3 r = f.cross(upHint).normalize();
        if (r.len() < 1e-6f)
            r = f.cross((Math.abs(f.y) < .9) ? new Vector3(0, 1, 0) : new Vector3(1, 0, 0)).normalize();

        orientation = Quaternion.fromBasis(r, r.cross(f).normalize(), f);
        if (roll != 0) {
            Quaternion rotation = Quaternion.fromAxisAngle(f, (float) Math.toRadians(roll));
            orientation = rotation.mul(orientation).normalize();
        }
    }

    public void setOrientationYawPitchRollDeg(float yaw, float pitch, float roll) {
        Quaternion q = Quaternion.fromAxisAngle(new Vector3(0, 1, 0), (float) Math.toRadians(yaw));
        q = Quaternion.fromAxisAngle(q.toBasis().right, (float) Math.toRadians(pitch)).mul(q);
        setOrientation(Quaternion.fromAxisAngle(q.toBasis().forward, (float) Math.toRadians(roll)).mul(q));
    }

    public void setEulerDegrees(Vector3 e) { setOrientationYawPitchRollDeg(e.y, e.x, e.z); }

}
