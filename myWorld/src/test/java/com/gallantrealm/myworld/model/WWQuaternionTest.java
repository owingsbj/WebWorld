package com.gallantrealm.myworld.model;

import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;
import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

public class WWQuaternionTest {

    private static final float EPSILON = 1e-3f;

    @Test
    public void testNormalizeUnitQuaternion() {
        WWQuaternion q = new WWQuaternion();
        q.set(1.0f, 0.0f, 0.0f, 0.0f);
        Assert.assertEquals(1.0f, q.getW(), EPSILON);
        Assert.assertEquals(0.0f, q.getX(), EPSILON);
        Assert.assertEquals(0.0f, q.getY(), EPSILON);
        Assert.assertEquals(0.0f, q.getZ(), EPSILON);
    }

    @Test
    public void testNormalizeNonUnitQuaternion() {
        WWQuaternion q = new WWQuaternion();
        q.set(2.0f, 0.0f, 0.0f, 0.0f); // w=2, x=0, y=0, z=0 before norm
        float length = (float) Math.sqrt(q.getW() * q.getW() + q.getX() * q.getX() + q.getY() * q.getY() + q.getZ() * q.getZ());
        Assert.assertEquals(1.0f, length, EPSILON);
    }

    @Test
    public void testNormalizeZeroQuaternion() {
        WWQuaternion q = new WWQuaternion();
        q.set(0.0f, 0.0f, 0.0f, 0.0f);
        Assert.assertFalse(Float.isNaN(q.getW()));
        Assert.assertFalse(Float.isInfinite(q.getW()));
        Assert.assertEquals(1.0f, q.getW(), EPSILON);
    }

    @Test
    public void testAngleAxisConstructorNegativeAngle() {
        WWQuaternion qNegative = new WWQuaternion(-90.0f, 0.0f, 1.0f, 0.0f);

        // A -90 degree rotation around Y should have y = sin(-45deg)
        float expectedW = (float) Math.cos(Math.toRadians(-45));
        float expectedY = (float) Math.sin(Math.toRadians(-45));
        Assert.assertEquals(expectedW, qNegative.getW(), EPSILON);
        Assert.assertEquals(expectedY, qNegative.getY(), EPSILON);
    }

    @Test
    public void testEulerAngleConversionRoundTrip() {
        float pitch = 30.0f;
        float roll = 45.0f;
        float yaw = 60.0f;

        WWQuaternion q = new WWQuaternion(pitch, roll, yaw);

        Assert.assertEquals(pitch, q.getPitch(), 1.0f);
        Assert.assertEquals(roll, q.getRoll(), 1.0f);
        Assert.assertEquals(yaw, q.getYaw(), 1.0f);
    }

    @Test
    public void testPitchRotationAroundWorldX() {
        // Pitch = 90 deg around World X axis
        WWQuaternion q = new WWQuaternion().spin(90.0f, 1, 0, 0);

        Assert.assertEquals(90.0f, q.getPitch(), 1.0f);
        Assert.assertEquals(0.0f, q.getRoll(), 1.0f);
        Assert.assertEquals(0.0f, q.getYaw(), 1.0f);

        // Rotating World Y (0,1,0) by 90deg pitch yields World Z (0,0,1)
        WWVector v = new WWVector(0.0f, 1.0f, 0.0f);
        v.rotate(q);
        Assert.assertEquals(0.0f, v.x, EPSILON);
        Assert.assertEquals(0.0f, v.y, EPSILON);
        Assert.assertEquals(1.0f, v.z, EPSILON);
    }

    @Test
    public void testRollRotationAroundWorldY() {
        // Roll = 45 deg around World Y axis
        WWQuaternion q = new WWQuaternion().spin(45.0f, 0, 1, 0);

        Assert.assertEquals(0.0f, q.getPitch(), 1.0f);
        Assert.assertEquals(45.0f, q.getRoll(), 1.0f);
        Assert.assertEquals(0.0f, q.getYaw(), 1.0f);

        // Rotating World Z (0,0,1) by 90deg roll yields World X (1,0,0)
        WWQuaternion q90 = new WWQuaternion().spin(90.0f, 0, 1, 0);
        WWVector v = new WWVector(0.0f, 0.0f, 1.0f);
        v.rotate(q90);
        Assert.assertEquals(1.0f, v.x, EPSILON);
        Assert.assertEquals(0.0f, v.y, EPSILON);
        Assert.assertEquals(0.0f, v.z, EPSILON);
    }

    @Test
    public void testYawRotationAroundWorldZ() {
        // Yaw = 90 deg around World Z axis
        WWQuaternion q = new WWQuaternion().spin(90.0f, 0, 0, 1);

        Assert.assertEquals(0.0f, q.getPitch(), 1.0f);
        Assert.assertEquals(0.0f, q.getRoll(), 1.0f);
        Assert.assertEquals(90.0f, q.getYaw(), 1.0f);

        // Rotating World X (1,0,0) by 90deg yaw yields World Y (0,1,0)
        WWVector v = new WWVector(1.0f, 0.0f, 0.0f);
        v.rotate(q);
        Assert.assertEquals(0.0f, v.x, EPSILON);
        Assert.assertEquals(1.0f, v.y, EPSILON);
        Assert.assertEquals(0.0f, v.z, EPSILON);
    }

    @Test
    public void testToMatrixIdentity() {
        WWQuaternion q = new WWQuaternion();
        float[] mat = new float[16];
        q.toMatrix(mat);

        Assert.assertEquals(1.0f, mat[0], EPSILON); // col 0, row 0
        Assert.assertEquals(1.0f, mat[5], EPSILON); // col 1, row 1
        Assert.assertEquals(1.0f, mat[10], EPSILON); // col 2, row 2
        Assert.assertEquals(1.0f, mat[15], EPSILON); // col 3, row 3
    }

    @Test
    public void testToMatrixRotation() {
        // 90 deg around Z
        WWQuaternion q = new WWQuaternion(90.0f, 0.0f, 0.0f, 1.0f);
        float[] mat = new float[16];
        q.toMatrix(mat);

        // Rotating 90 deg around Z turns X (1,0,0) into Y (0,1,0).
        // Col 0: mat[0]=0, mat[1]=1, mat[2]=0
        Assert.assertEquals(0.0f, mat[0], EPSILON);
        Assert.assertEquals(1.0f, mat[1], EPSILON);
        Assert.assertEquals(0.0f, mat[2], EPSILON);
    }

    @Test
    public void testSendAndReceive() throws IOException {
        WWQuaternion original = new WWQuaternion(30.0f, 45.0f, 60.0f);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStreamX dos = new DataOutputStreamX(baos);
        original.send(dos);
        dos.flush();

        ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
        DataInputStreamX dis = new DataInputStreamX(bais);
        WWQuaternion received = new WWQuaternion();
        received.receive(dis);

        Assert.assertEquals(original.getW(), received.getW(), EPSILON);
        Assert.assertEquals(original.getX(), received.getX(), EPSILON);
        Assert.assertEquals(original.getY(), received.getY(), EPSILON);
        Assert.assertEquals(original.getZ(), received.getZ(), EPSILON);
    }

    @Test
    public void testAntirotateVector() {
        WWQuaternion q = new WWQuaternion(30.0f, 45.0f, 60.0f);
        WWVector vOriginal = new WWVector(1.5f, -2.3f, 4.1f);
        WWVector v = new WWVector(vOriginal);

        // Rotate then anti-rotate
        q.rotateVector(v);
        q.antirotateVector(v);

        Assert.assertEquals(vOriginal.x, v.x, EPSILON);
        Assert.assertEquals(vOriginal.y, v.y, EPSILON);
        Assert.assertEquals(vOriginal.z, v.z, EPSILON);
    }

    @Test
    public void testSlerp() {
        WWQuaternion q0 = new WWQuaternion(0, 0, 0, 1); // Identity
        WWQuaternion q1 = new WWQuaternion(90.0f, 0, 0, 1); // 90 deg around Z

        // slerp at t = 0 should be q0
        WWQuaternion result0 = q0.clone().slerp(q1, 0.0f);
        Assert.assertEquals(q0.getW(), result0.getW(), EPSILON);
        Assert.assertEquals(q0.getX(), result0.getX(), EPSILON);
        Assert.assertEquals(q0.getY(), result0.getY(), EPSILON);
        Assert.assertEquals(q0.getZ(), result0.getZ(), EPSILON);

        // slerp at t = 1 should be q1
        WWQuaternion result1 = q0.clone().slerp(q1, 1.0f);
        Assert.assertEquals(q1.getW(), result1.getW(), EPSILON);
        Assert.assertEquals(q1.getX(), result1.getX(), EPSILON);
        Assert.assertEquals(q1.getY(), result1.getY(), EPSILON);
        Assert.assertEquals(q1.getZ(), result1.getZ(), EPSILON);

        // slerp at t = 0.5 should be 45 deg around Z
        WWQuaternion resultHalf = q0.clone().slerp(q1, 0.5f);
        WWQuaternion expectedHalf = new WWQuaternion(45.0f, 0, 0, 1);
        Assert.assertEquals(expectedHalf.getW(), resultHalf.getW(), EPSILON);
        Assert.assertEquals(expectedHalf.getX(), resultHalf.getX(), EPSILON);
        Assert.assertEquals(expectedHalf.getY(), resultHalf.getY(), EPSILON);
        Assert.assertEquals(expectedHalf.getZ(), resultHalf.getZ(), EPSILON);
    }

    @Test
    public void testApplyExactWorldRotation() {
        WWQuaternion q = new WWQuaternion(); // Identity
        // Apply 90 deg around Z
        float dRz = (float) Math.toRadians(90.0);
        q.applyExactWorldRotation(0.0f, 0.0f, dRz);

        WWQuaternion expected = new WWQuaternion(90.0f, 0, 0, 1);
        Assert.assertEquals(expected.getW(), q.getW(), EPSILON);
        Assert.assertEquals(expected.getX(), q.getX(), EPSILON);
        Assert.assertEquals(expected.getY(), q.getY(), EPSILON);
        Assert.assertEquals(expected.getZ(), q.getZ(), EPSILON);
    }

    @Test
    public void testAngleRad() {
        WWQuaternion q0 = new WWQuaternion(); // Identity
        WWQuaternion q1 = new WWQuaternion(90.0f, 0, 0, 1);
        WWQuaternion q2 = new WWQuaternion(180.0f, 0, 0, 1);

        float angle01 = q0.angleRad(q1);
        Assert.assertEquals(Math.toRadians(90.0), angle01, EPSILON);

        float angle02 = q0.angleRad(q2);
        Assert.assertEquals(Math.toRadians(180.0), angle02, EPSILON);

        float angle11 = q1.angleRad(q1);
        Assert.assertEquals(0.0f, angle11, EPSILON);
    }

    @Test
    public void testCopyConstructor() {
        WWQuaternion q1 = new WWQuaternion(30.0f, 45.0f, 60.0f);
        WWQuaternion q2 = new WWQuaternion(q1);
        Assert.assertEquals(q1.getW(), q2.getW(), EPSILON);
        Assert.assertEquals(q1.getX(), q2.getX(), EPSILON);
        Assert.assertEquals(q1.getY(), q2.getY(), EPSILON);
        Assert.assertEquals(q1.getZ(), q2.getZ(), EPSILON);
    }

    @Test
    public void testGettersAndSetters() {
        WWQuaternion q = new WWQuaternion();
        q.setW(2.0f);
        q.setX(3.0f);
        q.setY(4.0f);
        q.setZ(5.0f);
        Assert.assertEquals(2.0f, q.getW(), EPSILON);
        Assert.assertEquals(3.0f, q.getX(), EPSILON);
        Assert.assertEquals(4.0f, q.getY(), EPSILON);
        Assert.assertEquals(5.0f, q.getZ(), EPSILON);
    }

    @Test
    public void testSetWXYZ() {
        WWQuaternion q = new WWQuaternion();
        q.set(2.0f, 0.0f, 2.0f, 0.0f); // Will be normalized
        float expectedNorm = (float) Math.sqrt(8.0f);
        Assert.assertEquals(2.0f / expectedNorm, q.getW(), EPSILON);
        Assert.assertEquals(0.0f, q.getX(), EPSILON);
        Assert.assertEquals(2.0f / expectedNorm, q.getY(), EPSILON);
        Assert.assertEquals(0.0f, q.getZ(), EPSILON);
    }

    @Test
    public void testSetPitchRollYaw() {
        WWQuaternion q1 = new WWQuaternion();
        q1.set(30.0f, 45.0f, 60.0f);
        WWQuaternion q2 = new WWQuaternion(30.0f, 45.0f, 60.0f);
        
        Assert.assertEquals(q2.getW(), q1.getW(), EPSILON);
        Assert.assertEquals(q2.getX(), q1.getX(), EPSILON);
        Assert.assertEquals(q2.getY(), q1.getY(), EPSILON);
        Assert.assertEquals(q2.getZ(), q1.getZ(), EPSILON);
    }

    @Test
    public void testEquals() {
        WWQuaternion q1 = new WWQuaternion(10.0f, 20.0f, 30.0f);
        WWQuaternion q2 = new WWQuaternion(10.0f, 20.0f, 30.0f);
        WWQuaternion q3 = new WWQuaternion(10.0f, 20.0f, 35.0f);
        Assert.assertTrue(q1.equals(q2));
        Assert.assertFalse(q1.equals(q3));
        Assert.assertFalse(q1.equals(null));
        Assert.assertFalse(q1.equals("NotAQuaternion"));
    }

    @Test
    public void testClone() {
        WWQuaternion q1 = new WWQuaternion(10.0f, 20.0f, 30.0f);
        WWQuaternion q2 = q1.clone();
        Assert.assertTrue(q1.equals(q2));
        Assert.assertNotSame(q1, q2);
    }

    @Test
    public void testCopyInto() {
        WWQuaternion q1 = new WWQuaternion(10.0f, 20.0f, 30.0f);
        WWQuaternion q2 = new WWQuaternion();
        q1.copyInto(q2);
        Assert.assertTrue(q1.equals(q2));
    }

    @Test
    public void testConjugate() {
        WWQuaternion q = new WWQuaternion();
        q.set(0.5f, 0.5f, 0.5f, 0.5f);
        q.conjugate();
        Assert.assertEquals(0.5f, q.getW(), EPSILON);
        Assert.assertEquals(-0.5f, q.getX(), EPSILON);
        Assert.assertEquals(-0.5f, q.getY(), EPSILON);
        Assert.assertEquals(-0.5f, q.getZ(), EPSILON);
    }

    @Test
    public void testInvert() {
        WWQuaternion q1 = new WWQuaternion(30.0f, 45.0f, 60.0f);
        WWQuaternion q2 = q1.clone().invert();
        
        // Multiplying q1 by its inverse should give identity
        q1.rotate(q2);
        Assert.assertEquals(1.0f, q1.getW(), EPSILON);
        Assert.assertEquals(0.0f, q1.getX(), EPSILON);
        Assert.assertEquals(0.0f, q1.getY(), EPSILON);
        Assert.assertEquals(0.0f, q1.getZ(), EPSILON);
    }

    @Test
    public void testRotateAndPrerotate() {
        WWQuaternion q1 = new WWQuaternion().spin(90.0f, 1.0f, 0.0f, 0.0f); // 90 deg around X
        WWQuaternion q2 = new WWQuaternion().spin(90.0f, 0.0f, 1.0f, 0.0f); // 90 deg around Y

        WWQuaternion qRotate = q1.clone().rotate(q2);
        WWQuaternion qPrerotate = q1.clone().prerotate(q2);

        WWVector v1 = new WWVector(0.0f, 0.0f, 1.0f);
        WWVector v2 = new WWVector(0.0f, 0.0f, 1.0f);

        // q1.rotate(q2) computes q1 * q2.
        // When rotating a vector v by q1*q2, it is evaluated as (q1*q2)*v*(q1*q2)^-1 = q1*(q2*v*q2^-1)*q1^-1
        // This means q2 is applied FIRST, then q1.
        qRotate.rotateVector(v1);

        WWVector vExpected1 = new WWVector(0.0f, 0.0f, 1.0f);
        q2.rotateVector(vExpected1);
        q1.rotateVector(vExpected1);

        Assert.assertEquals(vExpected1.x, v1.x, EPSILON);
        Assert.assertEquals(vExpected1.y, v1.y, EPSILON);
        Assert.assertEquals(vExpected1.z, v1.z, EPSILON);

        // q1.prerotate(q2) computes q2 * q1.
        // When rotating a vector v by q2*q1, q1 is applied FIRST, then q2.
        qPrerotate.rotateVector(v2);

        WWVector vExpected2 = new WWVector(0.0f, 0.0f, 1.0f);
        q1.rotateVector(vExpected2);
        q2.rotateVector(vExpected2);

        Assert.assertEquals(vExpected2.x, v2.x, EPSILON);
        Assert.assertEquals(vExpected2.y, v2.y, EPSILON);
        Assert.assertEquals(vExpected2.z, v2.z, EPSILON);
    }

    @Test
    public void testAntirotate() {
        WWQuaternion q1 = new WWQuaternion(30.0f, 45.0f, 60.0f);
        WWQuaternion q2 = new WWQuaternion(10.0f, -20.0f, 5.0f);
        
        WWQuaternion result1 = q1.clone().antirotate(q2);
        WWQuaternion result2 = q1.clone().rotate(q2.clone().invert());
        
        Assert.assertTrue(result1.equals(result2));
    }

    @Test
    public void testPrespin() {
        WWQuaternion q1 = new WWQuaternion(30.0f, 45.0f, 60.0f);
        WWQuaternion q2 = q1.clone().prespin(90.0f, 1.0f, 0.0f, 0.0f);
        WWQuaternion expected = q1.clone().prerotate(new WWQuaternion(90.0f, 1.0f, 0.0f, 0.0f));
        
        Assert.assertTrue(q2.equals(expected));
    }

    @Test
    public void testNlerp() {
        WWQuaternion q1 = new WWQuaternion();
        q1.set(1.0f, 0.0f, 0.0f, 0.0f); // Identity
        WWQuaternion q2 = new WWQuaternion();
        q2.set(0.0f, 1.0f, 0.0f, 0.0f); // 180 deg around X
        
        WWQuaternion q3 = q1.clone();
        q3.nlerp(q2, 0.5f);
        
        // Expected is normalized (0.5, 0.5, 0, 0)
        float expectedVal = (float) (1.0 / Math.sqrt(2.0));
        Assert.assertEquals(expectedVal, q3.getW(), EPSILON);
        Assert.assertEquals(expectedVal, q3.getX(), EPSILON);
        Assert.assertEquals(0.0f, q3.getY(), EPSILON);
        Assert.assertEquals(0.0f, q3.getZ(), EPSILON);
    }

    @Test
    public void testToString() {
        WWQuaternion q = new WWQuaternion();
        q.set(1.0f, 0.0f, 0.0f, 0.0f);
        String s = q.toString();
        Assert.assertTrue(s.startsWith("<"));
        Assert.assertTrue(s.contains(","));
        Assert.assertTrue(s.endsWith(">"));
    }
}
