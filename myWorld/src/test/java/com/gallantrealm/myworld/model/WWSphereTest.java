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

    @Test
    public void testEdgePointsWithTaperAndShear() {
        WWSphere sphere = new WWSphere(2.0f, 4.0f, 6.0f);
        sphere.setTaper(0.4f, 0.2f);
        sphere.setShear(new float[]{0.3f, -0.15f});
        WWVector[] edgePoints = sphere.getEdgePoints();
        Assert.assertEquals(60, edgePoints.length);

        float sx2 = sphere.size.x / 2.0f;
        float sy2 = sphere.size.y / 2.0f;
        float sz2 = sphere.size.z / 2.0f;
        for (WWVector p : edgePoints) {
            float t = p.z / sphere.size.z + 0.5f;
            float fx = 1.0f - sphere.taperX * t;
            float fy = 1.0f - sphere.taperY * t;
            float cx = sphere.shearX * t * sphere.size.x;
            float cy = sphere.shearY * t * sphere.size.y;
            float ux = (p.x - cx) / (sx2 * fx);
            float uy = (p.y - cy) / (sy2 * fy);
            float uz = p.z / sz2;
            float normalizedRadiusSq = ux * ux + uy * uy + uz * uz;
            Assert.assertEquals(1.0f, normalizedRadiusSq, EPSILON);
        }
    }

    @Test
    public void testPenetrationWithTaperAndShear() {
        WWVector position = new WWVector(0, 0, 0);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        // Tapered sphere (egg): 2x2x2 with taper = (0.5, 0.5). At z = 0 (t = 0.5), radius is 0.75 and dx/dz = -0.25
        WWSphere egg = new WWSphere(2.0f, 2.0f, 2.0f);
        egg.setTaper(0.5f, 0.5f);

        // Point at (0.85, 0, 0) was inside untapered sphere (r=1.0), now outside egg (r=0.75)
        egg.getPenetration(new WWVector(0.85f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue("Point outside tapered sphere should have zero penetration", penetration.isZero());

        // Point just inside equator at (0.74, 0, 0): horizontal gap = 0.01, outward normal proportional to (1, 0, +0.25)
        egg.getPenetration(new WWVector(0.74f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertFalse(penetration.isZero());
        float expectedLen = (float) (0.01 / Math.sqrt(1.0 + 0.0625));
        Assert.assertEquals(expectedLen, penetration.length(), 1e-4f);
        Assert.assertEquals(0.25f, penetration.z / penetration.x, 1e-3f);
        Assert.assertTrue(penetration.x < 0.0f);
        Assert.assertTrue(penetration.z < 0.0f);
    }

    @Test
    public void testStretchedHollowSpherePenetrationNormalAndDepth() {
        WWVector position = new WWVector(0, 0, 0);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        // Stretched hollow ellipsoid: semi-axes outer = (10, 10, 2), inner = (8, 8, 1.6)
        WWSphere bowl = new WWSphere(20.0f, 20.0f, 4.0f);
        bowl.setHollow(0.8f);

        // Equator inside inner wall at (8.05, 0, 0): true penetration is +0.05 along +X
        bowl.getPenetration(new WWVector(8.05f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(0.05f, penetration.x, 1e-4f);
        Assert.assertEquals(0.0f, penetration.y, 1e-4f);
        Assert.assertEquals(0.0f, penetration.z, 1e-4f);

        // Near bottom of inner hollow cavity at x = 2.0, z = -1.56 (just below inner surface z = -1.5492):
        // True normal ratio nx/nz = (u/20)/(w/4) = (0.1/20)/(-0.39/4) = -0.05128 (gentle ~2.9 deg slope)
        bowl.getPenetration(new WWVector(2.0f, 0.0f, -1.56f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertFalse(penetration.isZero());
        Assert.assertTrue("Inner wall penetration should push +X and -Z", penetration.x > 0.0f && penetration.z < 0.0f);
        float expectedRatio = (0.1f / 20.0f) / (-0.39f / 4.0f);
        Assert.assertEquals("Normal slope must account for stretched X/Y vs Z",
                expectedRatio, penetration.x / penetration.z, 1e-3f);
        // True vertical gap at x=2 is |-1.56 - (-1.54919)| = 0.01081, normal distance ~ 0.01080
        Assert.assertEquals(0.0108f, penetration.length(), 1e-3f);

        // Outer top pole at (0, 0, 1.95): penetration is -0.05 along Z
        bowl.getPenetration(new WWVector(0.0f, 0.0f, 1.95f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertEquals(0.0f, penetration.x, 1e-4f);
        Assert.assertEquals(0.0f, penetration.y, 1e-4f);
        Assert.assertEquals(-0.05f, penetration.z, 1e-4f);
    }
}
