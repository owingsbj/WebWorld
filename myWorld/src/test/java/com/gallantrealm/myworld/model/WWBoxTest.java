package com.gallantrealm.myworld.model;

import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;
import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

public class WWBoxTest {

    private static final float EPSILON = 1e-3f;

    @Test
    public void testBoxCreationAndPenetrationCenter() {
        WWBox box = new WWBox(2.0f, 2.0f, 2.0f);
        Assert.assertEquals(2.0f, box.size.x, EPSILON);

        WWVector point = new WWVector(0.0f, 0.0f, 0.0f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        box.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertFalse(penetration.isZero());
    }

    @Test
    public void testBoxPenetrationOutside() {
        WWBox box = new WWBox(2.0f, 2.0f, 2.0f);

        WWVector point = new WWVector(5.0f, 5.0f, 5.0f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        box.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue(penetration.isZero());
    }

    @Test
    public void testBoxPenetrationFaces() {
        WWBox box = new WWBox(2.0f, 2.0f, 2.0f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        box.getPenetration(new WWVector(0.8f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(-0.2f, penetration.x, EPSILON);
        Assert.assertEquals(0.0f, penetration.y, EPSILON);
        Assert.assertEquals(0.0f, penetration.z, EPSILON);
    }

    @Test
    public void testBoxHollowAndCutout() {
        WWBox box = new WWBox(2.0f, 2.0f, 2.0f);
        box.setHollow(0.5f);
        box.setCutout(0.25f, 0.75f);

        WWVector point = new WWVector(0.0f, 0.0f, 0.0f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        box.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue(penetration.isZero());
    }

    @Test
    public void testBoxTranslationAndRotation() {
        WWBox box = new WWBox(2.0f, 2.0f, 2.0f);
        WWVector position = new WWVector(10.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        box.getPenetration(new WWVector(10.0f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertFalse(penetration.isZero());

        box.getPenetration(new WWVector(0.0f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue(penetration.isZero());
    }

    @Test
    public void testSendAndReceive() throws IOException {
        WWBox original = new WWBox(2.0f, 3.0f, 4.0f);
        original.noXPenetration = true;
        original.setHollow(0.2f);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStreamX dos = new DataOutputStreamX(baos);
        original.send(dos);
        dos.flush();

        ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
        DataInputStreamX dis = new DataInputStreamX(bais);
        WWBox received = new WWBox();
        received.receive(dis);

        Assert.assertTrue(received.noXPenetration);
        Assert.assertEquals(0.2f, received.getHollow(), EPSILON);
        Assert.assertEquals(2.0f, received.size.x, EPSILON);
    }

    @Test
    public void testEdgePointsWithTaperAndShear() {
        // Pyramid: taper = (1, 1), shear = (0, 0)
        WWBox pyramid = new WWBox(2.0f, 4.0f, 6.0f);
        pyramid.setTaper(1.0f, 1.0f);
        WWVector[] pts = pyramid.getEdgePoints();
        Assert.assertEquals(26, pts.length);

        for (WWVector p : pts) {
            if (Math.abs(p.z - 3.0f) < EPSILON) {
                // All top face/corner/edge points collapse to apex (0, 0, +3)
                Assert.assertEquals(0.0f, p.x, EPSILON);
                Assert.assertEquals(0.0f, p.y, EPSILON);
            } else if (Math.abs(p.z) < EPSILON) {
                // Midplane points are scaled by 0.5
                Assert.assertTrue(Math.abs(p.x) <= 0.5f + EPSILON);
                Assert.assertTrue(Math.abs(p.y) <= 1.0f + EPSILON);
            } else if (Math.abs(p.z + 3.0f) < EPSILON) {
                // Bottom face is unchanged
                Assert.assertTrue(Math.abs(p.x) <= 1.0f + EPSILON);
                Assert.assertTrue(Math.abs(p.y) <= 2.0f + EPSILON);
            }
        }
        // Check a specific top corner (index 6 was (+1, +2, +3)) and mid corner (index 14 was (+1, +2, 0))
        Assert.assertEquals(0.0f, pts[6].x, EPSILON);
        Assert.assertEquals(0.0f, pts[6].y, EPSILON);
        Assert.assertEquals(3.0f, pts[6].z, EPSILON);
        Assert.assertEquals(0.5f, pts[14].x, EPSILON);
        Assert.assertEquals(1.0f, pts[14].y, EPSILON);
        Assert.assertEquals(0.0f, pts[14].z, EPSILON);

        // Combined taper and shear: taper applied first, then shear * zoffset * size
        WWBox box = new WWBox(2.0f, 4.0f, 6.0f);
        box.setTaper(0.5f, 0.25f);
        box.setShear(new float[]{0.3f, -0.2f});
        WWVector[] modPts = box.getEdgePoints();

        // Bottom corner (+1, +2, -3) at zoffset = 0 -> unchanged
        Assert.assertEquals(1.0f, modPts[10].x, EPSILON);
        Assert.assertEquals(2.0f, modPts[10].y, EPSILON);
        Assert.assertEquals(-3.0f, modPts[10].z, EPSILON);

        // Top corner (+1, +2, +3) at zoffset = 1 -> x = 1*(1-0.5) + 0.3*1*2 = 1.1, y = 2*(1-0.25) - 0.2*1*4 = 0.7
        Assert.assertEquals(1.1f, modPts[6].x, EPSILON);
        Assert.assertEquals(0.7f, modPts[6].y, EPSILON);
        Assert.assertEquals(3.0f, modPts[6].z, EPSILON);

        // Midpoint (+1, +2, 0) at zoffset = 0.5 -> x = 1*(1-0.25) + 0.3*0.5*2 = 1.05, y = 2*(1-0.125) - 0.2*0.5*4 = 1.35
        Assert.assertEquals(1.05f, modPts[14].x, EPSILON);
        Assert.assertEquals(1.35f, modPts[14].y, EPSILON);
        Assert.assertEquals(0.0f, modPts[14].z, EPSILON);
    }

    @Test
    public void testPenetrationWithTaperAndShear() {
        WWVector position = new WWVector(0, 0, 0);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        // Square pyramid: base 2x2 at z = -1, apex (0, 0, +1), +X face: 2x + z - 1 = 0
        WWBox pyramid = new WWBox(2.0f, 2.0f, 2.0f);
        pyramid.setTaper(1.0f, 1.0f);

        // Point inside untapered box (0.8, 0, 0.5) is outside the pyramid (half-width at z=0.5 is 0.25)
        pyramid.getPenetration(new WWVector(0.8f, 0.0f, 0.5f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue("Point outside pyramid should have zero penetration", penetration.isZero());

        // Point inside pyramid near +X sloped face: (0.4, 0, 0) -> exact distance = 0.2/sqrt(5), pen = (-0.08, 0, -0.04)
        pyramid.getPenetration(new WWVector(0.4f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(-0.08f, penetration.x, EPSILON);
        Assert.assertEquals(0.0f, penetration.y, EPSILON);
        Assert.assertEquals(-0.04f, penetration.z, EPSILON);

        // Point near flat bottom base (0, 0, -0.9) -> pen = (0, 0, +0.1)
        pyramid.getPenetration(new WWVector(0.0f, 0.0f, -0.9f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(0.0f, penetration.x, EPSILON);
        Assert.assertEquals(0.0f, penetration.y, EPSILON);
        Assert.assertEquals(0.1f, penetration.z, EPSILON);

        // Sheared box: 2x2x2 with shearX = 1.0 -> at z = +0.5 (t = 0.75), center x = 1.5, x in [0.5, 2.5]
        // +X face equation: x - (z + 1) - 1 = 0 -> x - z - 2 = 0, outward normal (1, 0, -1)/sqrt(2)
        WWBox sheared = new WWBox(2.0f, 2.0f, 2.0f);
        sheared.setShearX(1.0f);

        // Point at (-0.5, 0, 0.5) was inside unsheared box, now outside sheared box
        sheared.getPenetration(new WWVector(-0.5f, 0.0f, 0.5f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue("Point outside sheared box should have zero penetration", penetration.isZero());

        // Point at (2.3, 0, 0.5) is 0.2 inside +X face horizontally -> perpendicular dist = 0.2/sqrt(2), pen = (-0.1, 0, +0.1)
        sheared.getPenetration(new WWVector(2.3f, 0.0f, 0.5f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(-0.1f, penetration.x, EPSILON);
        Assert.assertEquals(0.0f, penetration.y, EPSILON);
        Assert.assertEquals(0.1f, penetration.z, EPSILON);
    }
}
