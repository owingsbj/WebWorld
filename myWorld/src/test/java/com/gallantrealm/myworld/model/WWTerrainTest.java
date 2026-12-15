package com.gallantrealm.myworld.model;

import org.junit.Assert;
import org.junit.Test;

public class WWTerrainTest {

    @Test
    public void testTerrainCreation() {
        WWTerrain terrain = new WWTerrain();
        Assert.assertNotNull(terrain);
    }

    @Test
    public void testTerrainEdgePointsAndSupportPointClampedToSurface() {
        // Default flat terrain has height values = 0.5 -> surface at local z = 0.0, NOT box top z = +1.0
        WWTerrain terrain = new WWTerrain(200.0f, 200.0f, 2.0f);
        terrain.setPosition(0.0f, 0.0f, 0.0f);

        WWVector[] edgePoints = terrain.createBaseEdgePoints();
        for (WWVector pt : edgePoints) {
            float surfaceZ = terrain.getTerrainValue(new WWVector(pt.x, pt.y, 0.0f));
            Assert.assertTrue("Terrain edge point z (" + pt.z + ") must not exceed surface z (" + surfaceZ + ")",
                    pt.z <= surfaceZ + 0.0001f);
        }

        WWVector support = new WWVector();
        Assert.assertTrue(terrain.getSupportPoint(new WWVector(0.0f, 0.0f, 1.0f), support));
        float supportSurfaceZ = terrain.getTerrainValue(new WWVector(support.x, support.y, 0.0f));
        Assert.assertTrue("Terrain upward support point z (" + support.z + ") must not exceed surface z (" + supportSurfaceZ + ")",
                support.z <= supportSurfaceZ + 0.0001f);

        // An avatar hovering above z=0 (bottom at z=0.3, well below box top z=1.0) must have zero overlap
        WWSphere avatar = new WWSphere(0.75f, 0.5f, 2.0f);
        avatar.setPosition(0.0f, 0.0f, 1.3f);
        WWVector temp1 = new WWVector();
        WWVector temp2 = new WWVector();
        WWVector overlapPoint = new WWVector();
        WWVector overlapVector = new WWVector();
        terrain.getOverlap(avatar, terrain.getPosition(), terrain.getRotation(), null,
                avatar.getPosition(), avatar.getRotation(), 0L, temp1, temp2, overlapPoint, overlapVector);
        Assert.assertTrue("Terrain must not report phantom box-top overlap with hovering avatar, got: " + overlapVector,
                overlapVector.isZero());
        avatar.getOverlap(terrain, avatar.getPosition(), avatar.getRotation(), null,
                terrain.getPosition(), terrain.getRotation(), 0L, temp1, temp2, overlapPoint, overlapVector);
        Assert.assertTrue("Hovering avatar must not report overlap with flat terrain surface, got: " + overlapVector,
                overlapVector.isZero());

        // Raising the center terrain vertex must invalidate cached edge points and raise the clamped support point
        terrain.setTerrainPoint(terrain.getCellsX() / 2, terrain.getCellsY() / 2, 0.9f);
        WWVector[] updatedEdgePoints = terrain.getEdgePoints();
        float maxCenterZ = Float.NEGATIVE_INFINITY;
        for (WWVector pt : updatedEdgePoints) {
            if (Math.abs(pt.x) < 0.01f && Math.abs(pt.y) < 0.01f && pt.z > maxCenterZ) {
                maxCenterZ = pt.z;
            }
        }
        Assert.assertTrue("Updating terrain height should update cached clamped edge points, maxCenterZ=" + maxCenterZ,
                maxCenterZ > 0.7f);
    }
}
