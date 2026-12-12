package com.gallantrealm.myworld.model;

import org.junit.Assert;
import org.junit.Test;

public class WWTorusTest {

    @Test
    public void testTorusCreationAndPenetration() {
        WWTorus torus = new WWTorus(2.0f, 2.0f, 2.0f);
        Assert.assertEquals(2.0f, torus.size.x, 1e-3f);
        Assert.assertNotNull(torus.getEdgePoints());

        WWVector point = new WWVector(0.375f, 0.0f, 0.0f);
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        torus.getPenetration(point, position, rotation, 0L, tempPoint, penetration);
        Assert.assertNotNull(penetration);
    }

    @Test
    public void testEdgePointsLieOnTorusSurface() {
        WWTorus torus = new WWTorus(2.0f, 4.0f, 6.0f);
        WWVector[] edgePoints = torus.getEdgePoints();
        Assert.assertEquals(64, edgePoints.length);

        for (WWVector p : edgePoints) {
            float nx = p.x / torus.size.x;
            float ny = p.y / torus.size.y;
            float nz = (p.z / torus.size.z) * (0.1875f / 0.5f);
            float radial = (float) Math.sqrt(nx * nx + ny * ny);
            float dx = nx - (nx / radial) * 0.375f;
            float dy = ny - (ny / radial) * 0.375f;
            float tubeDist = (float) Math.sqrt(dx * dx + dy * dy + nz * nz);
            Assert.assertEquals(0.1875f, tubeDist, 1e-4f);
        }
    }

    @Test
    public void testEdgePointsWithTaperAndShear() {
        WWTorus torus = new WWTorus(2.0f, 4.0f, 6.0f);
        torus.setTaper(0.4f, 0.2f);
        torus.setShear(new float[]{0.25f, -0.1f});
        WWVector[] edgePoints = torus.getEdgePoints();
        Assert.assertEquals(64, edgePoints.length);

        for (WWVector p : edgePoints) {
            float t = p.z / torus.size.z + 0.5f;
            float fx = 1.0f - torus.taperX * t;
            float fy = 1.0f - torus.taperY * t;
            float shx = torus.shearX * t;
            float shy = torus.shearY * t;
            float nx = (p.x / torus.size.x - shx) / fx;
            float ny = (p.y / torus.size.y - shy) / fy;
            float nz = (p.z / torus.size.z) * (0.1875f / 0.5f);
            float radial = (float) Math.sqrt(nx * nx + ny * ny);
            float dx = nx - (nx / radial) * 0.375f;
            float dy = ny - (ny / radial) * 0.375f;
            float tubeDist = (float) Math.sqrt(dx * dx + dy * dy + nz * nz);
            Assert.assertEquals(0.1875f, tubeDist, 1e-4f);
        }
    }

    @Test
    public void testPenetrationWithTaperAndShear() {
        WWVector position = new WWVector(0, 0, 0);
        WWQuaternion rotation = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();

        // Tapered torus: 2x2x2 with taper = (0.5, 0.5). At z = 0 (t = 0.5), outer rim is at x = 2 * 0.75 * 0.5625 = 0.84375
        // and dx/dz = -0.28125, so outward normal is proportional to (1, 0, +0.28125)
        WWTorus torus = new WWTorus(2.0f, 2.0f, 2.0f);
        torus.setTaper(0.5f, 0.5f);

        // Point at (0.95, 0, 0) was inside untapered torus (outer rim 1.125), now outside tapered torus (outer rim 0.84375)
        torus.getPenetration(new WWVector(0.95f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertTrue("Point outside tapered torus should have zero penetration", penetration.isZero());

        // Point just inside outer rim at (0.83375, 0, 0): horizontal gap = 0.01
        torus.getPenetration(new WWVector(0.83375f, 0.0f, 0.0f), position, rotation, 0L, tempPoint, penetration);
        Assert.assertFalse(penetration.isZero());
        float slope = 0.28125f;
        float expectedLen = (float) (0.01 / Math.sqrt(1.0 + slope * slope));
        Assert.assertEquals(expectedLen, penetration.length(), 1e-4f);
        Assert.assertEquals(slope, penetration.z / penetration.x, 1e-3f);
        Assert.assertTrue(penetration.x < 0.0f);
        Assert.assertTrue(penetration.z < 0.0f);
    }
}
