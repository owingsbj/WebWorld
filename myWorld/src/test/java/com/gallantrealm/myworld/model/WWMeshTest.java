package com.gallantrealm.myworld.model;

import org.junit.Assert;
import org.junit.Test;

public class WWMeshTest {

    @Test
    public void testMeshCreation() {
        WWMesh mesh = new WWMesh();
        Assert.assertNotNull(mesh);
    }

    @Test
    public void testMeshEdgePointsAndSupportPointClampedToSurface() {
        // Default flat mesh has height values = 0.5 -> surface at local z = 0.0, NOT box top z = +1.0
        WWMesh mesh = new WWMesh(200.0f, 200.0f, 2.0f);
        mesh.setPosition(0.0f, 0.0f, 0.0f);

        WWVector[] edgePoints = mesh.createBaseEdgePoints();
        for (WWVector pt : edgePoints) {
            float surfaceZ = mesh.getMeshValue(new WWVector(pt.x, pt.y, 0.0f));
            Assert.assertTrue("Mesh edge point z (" + pt.z + ") must not exceed surface z (" + surfaceZ + ")",
                    pt.z <= surfaceZ + 0.0001f);
        }

        WWVector support = new WWVector();
        Assert.assertTrue(mesh.getSupportPoint(new WWVector(0.0f, 0.0f, 1.0f), support));
        float supportSurfaceZ = mesh.getMeshValue(new WWVector(support.x, support.y, 0.0f));
        Assert.assertTrue("Mesh upward support point z (" + support.z + ") must not exceed surface z (" + supportSurfaceZ + ")",
                support.z <= supportSurfaceZ + 0.0001f);

        // An avatar hovering above z=0 (bottom at z=0.3, well below box top z=1.0) must have zero overlap
        WWSphere avatar = new WWSphere(0.75f, 0.5f, 2.0f);
        avatar.setPosition(0.0f, 0.0f, 1.3f);
        WWVector temp1 = new WWVector();
        WWVector temp2 = new WWVector();
        WWVector overlapPoint = new WWVector();
        WWVector overlapVector = new WWVector();
        mesh.getOverlap(avatar, mesh.getPosition(), mesh.getRotation(), null,
                avatar.getPosition(), avatar.getRotation(), 0L, temp1, temp2, overlapPoint, overlapVector);
        Assert.assertTrue("Mesh must not report phantom box-top overlap with hovering avatar, got: " + overlapVector,
                overlapVector.isZero());
        avatar.getOverlap(mesh, avatar.getPosition(), avatar.getRotation(), null,
                mesh.getPosition(), mesh.getRotation(), 0L, temp1, temp2, overlapPoint, overlapVector);
        Assert.assertTrue("Hovering avatar must not report overlap with flat mesh surface, got: " + overlapVector,
                overlapVector.isZero());

        // Raising the center mesh vertex must invalidate cached edge points and raise the clamped support point
        mesh.setMeshPoint(mesh.getCellsX() / 2, mesh.getCellsY() / 2, 0.9f);
        WWVector[] updatedEdgePoints = mesh.getEdgePoints();
        float maxCenterZ = Float.NEGATIVE_INFINITY;
        for (WWVector pt : updatedEdgePoints) {
            if (Math.abs(pt.x) < 0.01f && Math.abs(pt.y) < 0.01f && pt.z > maxCenterZ) {
                maxCenterZ = pt.z;
            }
        }
        Assert.assertTrue("Updating mesh height should update cached clamped edge points, maxCenterZ=" + maxCenterZ,
                maxCenterZ > 0.7f);
    }
}
