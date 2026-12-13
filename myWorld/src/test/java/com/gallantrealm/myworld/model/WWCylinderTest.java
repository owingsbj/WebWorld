package com.gallantrealm.myworld.model;

import org.junit.Assert;
import org.junit.Test;

public class WWCylinderTest {

    @Test
    public void testCylinderCreationAndPenetrationInside() {
        WWCylinder cyl = new WWCylinder(2.0f, 2.0f, 2.0f);
        Assert.assertEquals(2.0f, cyl.size.x, 1e-3f);
        Assert.assertNotNull(cyl.getEdgePoints());

        WWVector point = new WWVector(0.1f, 0.1f, 0.1f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        cyl.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertFalse(penetration.isZero());
    }

    @Test
    public void testCylinderPenetrationOutside() {
        WWCylinder cyl = new WWCylinder(2.0f, 2.0f, 2.0f);

        WWVector point = new WWVector(3.0f, 3.0f, 3.0f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        cyl.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue(penetration.isZero());
    }

    @Test
    public void testEdgePointsLieOnCylinderSurface() {
        WWCylinder cyl = new WWCylinder(2.0f, 4.0f, 6.0f);
        WWVector[] edgePoints = cyl.getEdgePoints();
        Assert.assertEquals(26, edgePoints.length);

        float sx2 = cyl.size.x / 2.0f;
        float sy2 = cyl.size.y / 2.0f;
        float sz2 = cyl.size.z / 2.0f;
        for (WWVector p : edgePoints) {
            float radialSq = (p.x / sx2) * (p.x / sx2) + (p.y / sy2) * (p.y / sy2);
            float absZNorm = Math.abs(p.z / sz2);
            boolean onSide = Math.abs(radialSq - 1.0f) < 1e-3f && absZNorm <= 1.0f + 1e-3f;
            boolean onCap = radialSq <= 1.0f + 1e-3f && Math.abs(absZNorm - 1.0f) < 1e-3f;
            Assert.assertTrue("Edge point not on cylinder surface: " + p, onSide || onCap);
        }
    }

    @Test
    public void testEdgePointsWithTaperAndShear() {
        WWCylinder cone = new WWCylinder(2.0f, 4.0f, 6.0f);
        cone.setTaper(1.0f, 1.0f);
        cone.setShear(new float[]{0.5f, -0.25f});
        WWVector[] edgePoints = cone.getEdgePoints();
        Assert.assertEquals(26, edgePoints.length);

        float sx2 = cone.size.x / 2.0f;
        float sy2 = cone.size.y / 2.0f;
        float sz2 = cone.size.z / 2.0f;
        for (WWVector p : edgePoints) {
            float t = p.z / cone.size.z + 0.5f;
            float fx = 1.0f - cone.taperX * t;
            float fy = 1.0f - cone.taperY * t;
            float cx = cone.shearX * t * cone.size.x;
            float cy = cone.shearY * t * cone.size.y;
            if (Math.abs(p.z - sz2) < 1e-3f) {
                // Cone apex shifted by shear
                Assert.assertEquals(cx, p.x, 1e-3f);
                Assert.assertEquals(cy, p.y, 1e-3f);
            } else {
                float radialSq = ((p.x - cx) / (sx2 * fx)) * ((p.x - cx) / (sx2 * fx))
                        + ((p.y - cy) / (sy2 * fy)) * ((p.y - cy) / (sy2 * fy));
                float absZNorm = Math.abs(p.z / sz2);
                boolean onSide = Math.abs(radialSq - 1.0f) < 1e-3f && absZNorm <= 1.0f + 1e-3f;
                boolean onCap = radialSq <= 1.0f + 1e-3f && Math.abs(absZNorm - 1.0f) < 1e-3f;
                Assert.assertTrue("Modified edge point not on tapered/sheared cylinder surface: " + p, onSide || onCap);
            }
        }
    }

    @Test
    public void testPenetrationWithTaperAndShear() {
        WWVector position = new WWVector(0, 0, 0);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        // Cone: base radius 1 at z = -1, apex (0, 0, +1). Lateral wall: r + 0.5*z = 0.5
        WWCylinder cone = new WWCylinder(2.0f, 2.0f, 2.0f);
        cone.setTaper(1.0f, 1.0f);

        // Point inside untapered cylinder (0.6, 0, 0) is outside cone (cone radius at z=0 is 0.5)
        cone.getPenetration(new WWVector(0.6f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue("Point outside cone should have zero penetration", penetration.isZero());

        // Point inside cone at (0.4, 0, 0): exact perpendicular penetration = (-0.08, 0, -0.04)
        cone.getPenetration(new WWVector(0.4f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(-0.08f, penetration.x, 1e-3f);
        Assert.assertEquals(0.0f, penetration.y, 1e-3f);
        Assert.assertEquals(-0.04f, penetration.z, 1e-3f);

        // Point near flat base at (0, 0, -0.9): penetration = (0, 0, +0.1)
        cone.getPenetration(new WWVector(0.0f, 0.0f, -0.9f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(0.0f, penetration.x, 1e-3f);
        Assert.assertEquals(0.0f, penetration.y, 1e-3f);
        Assert.assertEquals(0.1f, penetration.z, 1e-3f);

        // Sheared cylinder: 2x2x2 with shearX = 1.0 -> at z = +0.5 (t = 0.75), center x = 1.5, radius = 1.0
        WWCylinder sheared = new WWCylinder(2.0f, 2.0f, 2.0f);
        sheared.setShearX(1.0f);

        // Point at (0.2, 0, 0.5) is outside sheared cylinder (x_min = 0.5)
        sheared.getPenetration(new WWVector(0.2f, 0.0f, 0.5f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue("Point outside sheared cylinder should have zero penetration", penetration.isZero());

        // Point at (2.3, 0, 0.5) is 0.2 inside +X sheared wall (slope dx/dz = 1) -> pen = (-0.1, 0, +0.1)
        sheared.getPenetration(new WWVector(2.3f, 0.0f, 0.5f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(-0.1f, penetration.x, 1e-3f);
        Assert.assertEquals(0.0f, penetration.y, 1e-3f);
        Assert.assertEquals(0.1f, penetration.z, 1e-3f);
    }

    @Test
    public void testStretchedEllipticalCylinderPenetration() {
        WWCylinder cyl = new WWCylinder(10.0f, 2.0f, 2.0f);
        cyl.setHollow(0.5f);
        WWVector position = new WWVector(0, 0, 0);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        // Outer +X wall at x=4.95 (surface at 5.0): penetration = -0.05 in X
        cyl.getPenetration(new WWVector(4.95f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(-0.05f, penetration.x, 1e-4f);
        Assert.assertEquals(0.0f, penetration.y, 1e-4f);

        // Inner +X hollow wall at x=2.55 (surface at 2.5): penetration = +0.05 in X
        cyl.getPenetration(new WWVector(2.55f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(0.05f, penetration.x, 1e-4f);
        Assert.assertEquals(0.0f, penetration.y, 1e-4f);

        // Sloped elliptical wall point at (u=0.3, v=0.4) -> x=3.0, y=0.8 (r=0.5, just inside at 0.99*3, 0.99*0.8)
        cyl.getPenetration(new WWVector(2.97f, 0.792f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        float expectedRatio = (0.3f / 10.0f) / (0.4f / 2.0f);
        Assert.assertEquals(expectedRatio, penetration.x / penetration.y, 1e-3f);
    }
}
