package com.gallantrealm.myworld.model;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;
import com.gallantrealm.myworld.communication.Sendable;

import java.io.IOException;
import java.io.Serializable;

/**
 * Used for representing rotation. A quaternion has four values that allow the rotation of an object to be represented
 * in a fashion suitable for arithmetic with other rotations, avoiding the 'gimbal lock' problem.
 * <p>
 *  Note on world axis definition.  WWWorld coordinates are Z up, right hand rule.
 * </p>
 */
public class WWQuaternion implements Cloneable, Serializable, Sendable {
    private static final long serialVersionUID = 1L;

    public float w = 1.0f;
    public float x;
    public float y;
    public float z;

    public WWQuaternion() {
    }

    public WWQuaternion(WWQuaternion q) {
        w = q.w;
        x = q.x;
        y = q.y;
        z = q.z;
    }

    /**
     * Constructor taking euler values (in degrees). The values
     * are applied pitch first, then roll, then yaw.
     */
    public WWQuaternion(float pitch, float roll, float yaw) {
        set(pitch, roll, yaw);
    }

    public final WWQuaternion set(float w, float x, float y, float z) {
        this.w = w;
        this.x = x;
        this.y = y;
        this.z = z;
        normalize();
        return this;
    }

    public final WWQuaternion set(float pitch, float roll, float yaw) {
        pitch = FastMath.toRadians(pitch);
        roll = FastMath.toRadians(roll);
        yaw = FastMath.toRadians(yaw);

        float angle;
        angle = pitch * 0.5f;
        float sinX = FastMath.sin(angle);
        float cosX = FastMath.cos(angle);
        angle = roll * 0.5f;
        float sinY = FastMath.sin(angle);
        float cosY = FastMath.cos(angle);
        angle = yaw * 0.5f;
        float sinZ = FastMath.sin(angle);
        float cosZ = FastMath.cos(angle);

        float sinXcosYcosZ = sinX * cosY * cosZ;
        float sinXsinYsinZ = sinX * sinY * sinZ;
        float sinXcosYsinZ = sinX * cosY * sinZ;
        float sinXsinYcosZ = sinX * sinY * cosZ;
        float cosXcosYcosZ = cosX * cosY * cosZ;
        float cosXsinYsinZ = cosX * sinY * sinZ;
        float cosXcosYsinZ = cosX * cosY * sinZ;
        float cosXsinYcosZ = cosX * sinY * cosZ;

        w = cosXcosYcosZ - sinXsinYsinZ;
        x = sinXcosYcosZ + cosXsinYsinZ;
        y = cosXsinYcosZ - sinXcosYsinZ;
        z = cosXcosYsinZ + sinXsinYcosZ;

        normalize();
        return this;
    }

    /**
     * Constructor taking an angle (in degrees) and x, y, z coordinates
     * of a vector that the angle is rotated around (using the right-hand-rule).
     */
    public WWQuaternion(float angle, float x, float y, float z) {
        angle = FastMath.toRadians(angle);
        float mag = (float)Math.sqrt(x * x + y * y + z * z);
        if (mag < 1e-6f) {
            this.w = 1.0f;
            this.x = 0.0f;
            this.y = 0.0f;
            this.z = 0.0f;
            return;
        }
        x /= mag;
        y /= mag;
        z /= mag;
        float halfAngle = 0.5f * angle;
        float sin = FastMath.sin(halfAngle);
        this.w = FastMath.cos(halfAngle);
        this.x = sin * x;
        this.y = sin * y;
        this.z = sin * z;
    }

    public final float getW() {
        return w;
    }

    public final float getX() {
        return x;
    }

    public final float getY() {
        return y;
    }

    public final float getZ() {
        return z;
    }

    public final void setW(float w) {
        this.w = w;
    }

    public final void setX(float x) {
        this.x = x;
    }

    public final void setY(float y) {
        this.y = y;
    }

    public final void setZ(float z) {
        this.z = z;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof WWQuaternion)) {
            return false;
        }
        WWQuaternion q = (WWQuaternion) obj;
        return w == q.w && x == q.x && y == q.y && z == q.z;
    }

    /**
     * Adjusts the rotation by angle with the center of rotation according to axis.
     */
    public WWQuaternion spin(float angle, float x, float y, float z) {
        WWQuaternion temp = new WWQuaternion(angle, x, y, z);
        rotate(temp);
        return this;
    }

    /**
     * Adjusts the rotation by angle with the center of rotation according to axis in global space.
     */
    public WWQuaternion prespin(float angle, float x, float y, float z) {
        WWQuaternion temp = new WWQuaternion(angle, x, y, z);
        prerotate(temp);
        return this;
    }

    /**
     * Returns rotation along the x axis
     */
    public final float getPitch() {
        float sqw = w * w;
        float sqx = x * x;
        float sqy = y * y;
        float sqz = z * z;
        float pitch = FastMath.atan2(2 * x * w - 2 * z * y, -sqx + sqz - sqy + sqw);
        return FastMath.toDegrees(pitch);
    }

    /**
     * Returns rotation along the y axis
     */
    public final float getRoll() {
        float sqw = w * w;
        float sqx = x * x;
        float sqy = y * y;
        float sqz = z * z;
        float val = 2 * (x * z + y * w) / (sqx + sqz + sqy + sqw);
        val = Math.max(-1.0f, Math.min(1.0f, val));
        float roll = (float)Math.asin(val);
        return FastMath.toDegrees(roll);
    }

    /**
     * Returns rotation along the z axis
     */
    public final float getYaw() {
        float sqw = w * w;
        float sqx = x * x;
        float sqy = y * y;
        float sqz = z * z;
        float yaw = FastMath.atan2(2 * z * w - 2 * x * y, sqx - sqz - sqy + sqw);
        return FastMath.toDegrees(yaw);
    }

    private final void normalize() {
        float norm = (float) Math.sqrt(w * w + x * x + y * y + z * z);
        if (norm < 1e-6f) {
            w = 1.0f;
            x = 0.0f;
            y = 0.0f;
            z = 0.0f;
            return;
        }
        float n = 1.0f / norm;
        w *= n;
        x *= n;
        y *= n;
        z *= n;
    }

    @Override
    public final WWQuaternion clone() {
        WWQuaternion q = new WWQuaternion();
        q.w = w;
        q.x = x;
        q.y = y;
        q.z = z;
        return q;
    }

    public final void copyInto(WWQuaternion q) {
        q.w = w;
        q.x = x;
        q.y = y;
        q.z = z;
    }

    // return the quaternion conjugate
    public final WWQuaternion conjugate() {
        x = -x;
        y = -y;
        z = -z;
        return this;
    }

    /**
     * Adds the rotation effects of quaternion q to this quaternion
     * in such a way that it is as if this quaternion had initially
     * been turned by q.
     * (This is the same as quaternion multiplication where
     * the parameter q is the left-hand-side.)
     */
    public final WWQuaternion prerotate(WWQuaternion q) {
        float tw = q.w * this.w - q.x * this.x - q.y * this.y - q.z * this.z;
        float tx = q.w * this.x + q.x * this.w + q.y * this.z - q.z * this.y;
        float ty = q.w * this.y - q.x * this.z + q.y * this.w + q.z * this.x;
        float tz = q.w * this.z + q.x * this.y - q.y * this.x + q.z * this.w;
        w = tw;
        x = tx;
        y = ty;
        z = tz;
        return this;
    }

    /**
     * Adds the rotation effects of quaternion q to this quaternion.
     * (This is the same as quaternion multiplication where
     * the parameter q is the right-hand-side.)
     */
    public final WWQuaternion rotate(WWQuaternion q) {
        WWQuaternion r = this;
        float tw = r.w * q.w - r.x * q.x - r.y * q.y - r.z * q.z;
        float tx = r.w * q.x + r.x * q.w + r.y * q.z - r.z * q.y;
        float ty = r.w * q.y - r.x * q.z + r.y * q.w + r.z * q.x;
        float tz = r.w * q.z + r.x * q.y - r.y * q.x + r.z * q.w;
        w = tw;
        x = tx;
        y = ty;
        z = tz;
        return this;
    }

    /**
     * Converts the rotation into an identical rotation
     * in the opposing direction.
     */
    public final WWQuaternion invert() {
        float normSq = w * w + x * x + y * y + z * z;
        if (normSq < 1e-6f) {
            w = 1.0f;
            x = 0.0f;
            y = 0.0f;
            z = 0.0f;
            return this;
        }
        w = w / normSq;
        x = -x / normSq;
        y = -y / normSq;
        z = -z / normSq;
        return this;
    }

    /**
     * A rotation using the inverse of q. This undoes
     * the rotation performed by rotate(q).
     */
    public final WWQuaternion antirotate(WWQuaternion q) {
        WWQuaternion qi = q.clone().invert();
        rotate(qi);
        return this;
    }

    /**
     * Modifies the vector, rotating it by the rotation in this quaternion.
     */
    public final void rotateVector(WWVector v) {
        if (v.isZero()) {
            return;
        }
        // Standard 3D vector rotation by quaternion v' = v + w*t + q_v x t, where t = 2 * (q_v x v)
        float tx = 2.0f * (y * v.z - z * v.y);
        float ty = 2.0f * (z * v.x - x * v.z);
        float tz = 2.0f * (x * v.y - y * v.x);

        v.x += w * tx + (y * tz - z * ty);
        v.y += w * ty + (z * tx - x * tz);
        v.z += w * tz + (x * ty - y * tx);
    }

    public final void antirotateVector(WWVector v) {
        if (v.isZero()) {
            return;
        }
        float normSq = w * w + x * x + y * y + z * z;
        if (normSq < 1e-6f) {
            return;
        }
        float iw = w / normSq;
        float ix = -x / normSq;
        float iy = -y / normSq;
        float iz = -z / normSq;

        float tx = 2.0f * (iy * v.z - iz * v.y);
        float ty = 2.0f * (iz * v.x - ix * v.z);
        float tz = 2.0f * (ix * v.y - iy * v.x);

        v.x += iw * tx + (iy * tz - iz * ty);
        v.y += iw * ty + (iz * tx - ix * tz);
        v.z += iw * tz + (ix * ty - iy * tx);
    }

    /**
     * Interpolates quickly between the current instance and q using
     * nlerp, and stores the result in the current instance.
     *
     * @param q the desired value when blend=1 (not null, unaffected)
     * @param blend the fractional change amount
     */
    public final void nlerp(WWQuaternion q, float blend) {
        float dot = w * q.w + x * q.x + y * q.y + z * q.z;
        float blendI = 1.0f - blend;
        if (dot < 0.0f) {
            x = blendI * x - blend * q.x;
            y = blendI * y - blend * q.y;
            z = blendI * z - blend * q.z;
            w = blendI * w - blend * q.w;
        } else {
            x = blendI * x + blend * q.x;
            y = blendI * y + blend * q.y;
            z = blendI * z + blend * q.z;
            w = blendI * w + blend * q.w;
        }
        normalize();
    }

    /**
     * Performs shortest-arc spherical linear interpolation (SLERP) between this and unit quaternion
     * q1 at parameter t in [0, 1], falling back to normalized
     * linear interpolation (NLERP) when the quaternions are nearly collinear.
     *
     * @param q1 ending orientation at t = 1
     * @param t  interpolation parameter in [0, 1]
     */
    public final WWQuaternion slerp(WWQuaternion q1, float t) {
        if (t <= 0.0f) {
            return this;
        }
        if (t >= 1.0f) {
            q1.copyInto(this);
            return this;
        }
        float dot = w * q1.w + x * q1.x + y * q1.y + z * q1.z;
        float q1w = q1.w, q1x = q1.x, q1y = q1.y, q1z = q1.z;
        if (dot < 0.0f) {
            dot = -dot;
            q1w = -q1w;
            q1x = -q1x;
            q1y = -q1y;
            q1z = -q1z;
        }
        if (dot > 0.9995f) {
            set(
                    w + t * (q1w - w),
                    x + t * (q1x - x),
                    y + t * (q1y - y),
                    z + t * (q1z - z)
            );
            return this;
        }
        double theta0 = Math.acos(Math.min(1.0, Math.max(-1.0, dot)));
        double sinTheta0 = Math.sin(theta0);
        double theta = theta0 * t;
        double s0 = Math.sin(theta0 - theta) / sinTheta0;
        double s1 = Math.sin(theta) / sinTheta0;
        set(
                (float) (s0 * w + s1 * q1w),
                (float) (s0 * x + s1 * q1x),
                (float) (s0 * y + s1 * q1y),
                (float) (s0 * z + s1 * q1z)
        );
        return this;
    }

    /**
     * Applies an exact exponential-map world-space rotation vector (dRx, dRy, dRz) (in radians)
     * on the left of this quaternion: q' = exp(0.5 * dR) * q.
     *
     * @param dRx world X rotation increment in radians
     * @param dRy world Y rotation increment in radians
     * @param dRz world Z rotation increment in radians
     */
    public final WWQuaternion applyExactWorldRotation(float dRx, float dRy, float dRz) {
        float angle = (float) Math.sqrt(dRx * dRx + dRy * dRy + dRz * dRz);
        if (angle <= 1e-8f) {
            return this;
        }
        float inv = 1.0f / angle;
        double half = 0.5 * angle;
        float s = (float) Math.sin(half) * inv;
        float dw = (float) Math.cos(half);
        float dx = dRx * s;
        float dy = dRy * s;
        float dz = dRz * s;
        float nw = dw * w - dx * x - dy * y - dz * z;
        float nx = dw * x + dx * w + dy * z - dz * y;
        float ny = dw * y - dx * z + dy * w + dz * x;
        float nz = dw * z + dx * y - dy * x + dz * w;
        set(nw, nx, ny, nz);
        return this;
    }

    /**
     * Computes the shortest geodesic angle in radians between this unit quaternion and q1.
     *
     * @param q1 second orientation quaternion
     * @return angular separation in radians in [0, pi]
     */
    public final float angleRad(WWQuaternion q1) {
        float dot = Math.abs(w * q1.w + x * q1.x + y * q1.y + z * q1.z);
        if (dot >= 0.999999f) {
            return 0.0f;
        }
        return (float) (2.0 * Math.acos(Math.min(1.0, dot)));
    }

    public String toString() {
        return "<" + w + ", " + x + ", " + y + ", " + z + ">";
    }

    @Override
    public void send(DataOutputStreamX os) throws IOException {
        os.writeFloat(w);
        os.writeFloat(x);
        os.writeFloat(y);
        os.writeFloat(z);
    }

    @Override
    public void receive(DataInputStreamX is) throws IOException {
        w = is.readFloat();
        x = is.readFloat();
        y = is.readFloat();
        z = is.readFloat();
    }

    /**
     * Convert the quaternion into a column-major matrix
     */
    public final void toMatrix(float[] mat) {
        float xx = x * x;
        float xy = x * y;
        float xz = x * z;
        float yy = y * y;
        float yz = y * z;
        float zz = z * z;
        float wx = w * x;
        float wy = w * y;
        float wz = w * z;

        // Column 0 (X axis)
        mat[0] = 1.0f - 2.0f * (yy + zz);
        mat[1] = 2.0f * (xy + wz);
        mat[2] = 2.0f * (xz - wy);
        mat[3] = 0.0f;

        // Column 1 (Y axis)
        mat[4] = 2.0f * (xy - wz);
        mat[5] = 1.0f - 2.0f * (xx + zz);
        mat[6] = 2.0f * (yz + wx);
        mat[7] = 0.0f;

        // Column 2 (Z axis)
        mat[8] = 2.0f * (xz + wy);
        mat[9] = 2.0f * (yz - wx);
        mat[10] = 1.0f - 2.0f * (xx + yy);
        mat[11] = 0.0f;

        // Column 3 (Translation)
        mat[12] = 0.0f;
        mat[13] = 0.0f;
        mat[14] = 0.0f;
        mat[15] = 1.0f;
    }

}
