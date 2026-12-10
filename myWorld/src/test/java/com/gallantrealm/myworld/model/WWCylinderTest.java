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
}
