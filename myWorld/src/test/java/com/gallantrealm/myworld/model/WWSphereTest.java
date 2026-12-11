package com.gallantrealm.myworld.model;

import org.junit.Assert;
import org.junit.Test;

public class WWSphereTest {

    private static final float EPSILON = 1e-3f;

    @Test
    public void testSphereCreationAndPenetrationInside() {
        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
        Assert.assertEquals(2.0f, sphere.size.x, EPSILON);
        Assert.assertNotNull(sphere.getEdgePoints());

        WWVector point = new WWVector(0.1f, 0.1f, 0.1f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        sphere.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertFalse(penetration.isZero());
    }

    @Test
    public void testSpherePenetrationOutside() {
        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);

        WWVector point = new WWVector(3.0f, 3.0f, 3.0f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        sphere.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue(penetration.isZero());
    }

    @Test
    public void testEdgePointsLieOnEllipsoidSurface() {
        WWSphere sphere = new WWSphere(2.0f, 4.0f, 6.0f);
        WWVector[] edgePoints = sphere.getEdgePoints();
        Assert.assertEquals(60, edgePoints.length);

        float sx2 = sphere.size.x / 2.0f;
        float sy2 = sphere.size.y / 2.0f;
        float sz2 = sphere.size.z / 2.0f;
        for (WWVector p : edgePoints) {
            float normalizedRadiusSq = (p.x / sx2) * (p.x / sx2)
                    + (p.y / sy2) * (p.y / sy2)
                    + (p.z / sz2) * (p.z / sz2);
            Assert.assertEquals(1.0f, normalizedRadiusSq, EPSILON);
        }
    }

    @Test
    public void testEdgePointsFormTruncatedIcosahedron() {
        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
        WWVector[] edgePoints = sphere.getEdgePoints();
        Assert.assertEquals(60, edgePoints.length);

        double phi = (1.0 + Math.sqrt(5.0)) / 2.0;
        float expectedEdgeLength = (float) (2.0 / Math.sqrt(9.0 * phi + 10.0));

        int totalEdgesTimesTwo = 0;
        for (int i = 0; i < edgePoints.length; i++) {
            int degree = 0;
            for (int j = 0; j < edgePoints.length; j++) {
                if (i == j) continue;
                float dx = edgePoints[i].x - edgePoints[j].x;
                float dy = edgePoints[i].y - edgePoints[j].y;
                float dz = edgePoints[i].z - edgePoints[j].z;
                float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                Assert.assertTrue("Duplicate vertex at " + i + " and " + j, dist > 0.1f);
                if (Math.abs(dist - expectedEdgeLength) < EPSILON) {
                    degree++;
                }
            }
            Assert.assertEquals("Each vertex must have degree 3", 3, degree);
            totalEdgesTimesTwo += degree;
        }
        Assert.assertEquals(180, totalEdgesTimesTwo);
    }
}
