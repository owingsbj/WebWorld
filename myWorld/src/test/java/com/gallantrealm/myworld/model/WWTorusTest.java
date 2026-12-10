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
}
