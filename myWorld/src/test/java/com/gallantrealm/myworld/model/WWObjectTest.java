package com.gallantrealm.myworld.model;

import org.junit.Assert;
import org.junit.Test;

public class WWObjectTest {

    private static final float EPSILON = 1e-2f;

    @Test
    public void testObjectCreation() {
        WWObject obj = new WWBox();
        obj.setName("Object1");
        Assert.assertEquals("Object1", obj.getName());
        Assert.assertNotNull(obj.getPosition());
        Assert.assertNotNull(obj.getRotation());
        Assert.assertNotNull(obj.getSize());
    }

    @Test
    public void testTransformAndAntiTransform() {
        WWVector position = new WWVector(10.0f, 20.0f, 30.0f);
        WWQuaternion rotation = new WWQuaternion().spin(90.0f, 0, 0, 1); // 90 deg around Z

        WWVector point = new WWVector(1.0f, 0.0f, 5.0f); // 1 right, 0 forward, 5 up
        WWVector pointCopy = point.clone();

        // Transform: 90 deg around Z turns (1,0,5) to (0,1,5), then + (10,20,30) = (10, 21, 35)
        WWObject.transform(point, position, rotation, null);
        Assert.assertEquals(10.0f, point.x, EPSILON);
        Assert.assertEquals(21.0f, point.y, EPSILON);
        Assert.assertEquals(35.0f, point.z, EPSILON);

        // Anti-transform restores original point
        WWObject.antiTransform(point, position, rotation, 0);
        Assert.assertEquals(pointCopy.x, point.x, EPSILON);
        Assert.assertEquals(pointCopy.y, point.y, EPSILON);
        Assert.assertEquals(pointCopy.z, point.z, EPSILON);
    }

    @Test
    public void testBoxPenetrationZUp() {
        WWBox box = new WWBox(2.0f, 4.0f, 6.0f); // Size: X=2 (width), Y=4 (depth), Z=6 (height)
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();

        // Point penetrating slightly from top (+Z = +2.8, inside top face at +3.0)
        WWVector pointTop = new WWVector(0.0f, 0.0f, 2.8f);
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();
        box.getPenetration(pointTop, position, rotation, 0, tempPoint, penetration);

        // Minimal penetration pushes inward/outward along -Z direction (magnitude -0.2)
        Assert.assertEquals(0.0f, penetration.x, EPSILON);
        Assert.assertEquals(0.0f, penetration.y, EPSILON);
        Assert.assertEquals(-0.2f, penetration.z, EPSILON);
    }

    @Test
    public void testCylinderPenetrationZUp() {
        WWCylinder cylinder = new WWCylinder(2.0f, 2.0f, 4.0f); // Radius=1 in XY, Height=4 along Z
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();

        // Point penetrating from top (+Z = 1.8, inside top face at +2.0)
        WWVector pointTop = new WWVector(0.0f, 0.0f, 1.8f);
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();
        cylinder.getPenetration(pointTop, position, rotation, 0, tempPoint, penetration);

        // Penetration pushes along -Z by -0.2
        Assert.assertEquals(0.0f, penetration.x, EPSILON);
        Assert.assertEquals(0.0f, penetration.y, EPSILON);
        Assert.assertEquals(-0.2f, penetration.z, EPSILON);
    }

    @Test
    public void testSpherePenetrationZUp() {
        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f); // Radius=1
        WWVector position = new WWVector(0.0f, 0.0f, 0.0f);
        WWQuaternion rotation = new WWQuaternion();

        // Point inside top of sphere (+Z = 0.8)
        WWVector pointTop = new WWVector(0.0f, 0.0f, 0.8f);
        WWVector tempPoint = new WWVector();
        WWVector penetration = new WWVector();
        sphere.getPenetration(pointTop, position, rotation, 0, tempPoint, penetration);

        // Radial penetration pointing along -Z (-0.2)
        Assert.assertEquals(0.0f, penetration.x, EPSILON);
        Assert.assertEquals(0.0f, penetration.y, EPSILON);
        Assert.assertEquals(-0.2f, penetration.z, EPSILON);
    }

    @Test
    public void testTerrainHeightValueZUp() {
        WWTerrain terrain = new WWTerrain(10.0f, 10.0f, 2.0f); // 10x10 ground terrain, height 2 along Z
        terrain.setPosition(new WWVector(0.0f, 0.0f, 0.0f));

        // Point at center (0,0)
        WWVector centerPoint = new WWVector(0.0f, 0.0f, 0.0f);
        float terrainVal = terrain.getTerrainValue(centerPoint);

        // Default terrain point value is 5000 / 10000 = 0.5 -> (0.5 - 0.5) * 2 = 0.0 along Z
        Assert.assertEquals(0.0f, terrainVal, EPSILON);
    }

    @Test
    public void testGetOverlapAfterSetSize() {
        WWBox box1 = new WWBox(1.0f, 1.0f, 1.0f);
        WWBox box2 = new WWBox(1.0f, 1.0f, 1.0f);
        WWVector position1 = new WWVector(0, 0, 0);
        WWQuaternion rotation1 = new WWQuaternion();
        WWVector rotationPoint1 = new WWVector();
        WWVector position2 = new WWVector(0.5f, 0, 0);
        WWQuaternion rotation2 = new WWQuaternion();
        WWVector tempPoint = new WWVector();
        WWVector tempPoint2 = new WWVector();
        WWVector overlapPoint = new WWVector();
        WWVector overlapVector = new WWVector();

        // First overlap call populates lastTransformedEdgePoints
        box1.getOverlap(box2, position1, rotation1, rotationPoint1, position2, rotation2, 0, tempPoint, tempPoint2, overlapPoint, overlapVector);

        // Resize box1, which invalidates edgePoints (sets edgePoints = null)
        box1.setSize(2.0f, 2.0f, 2.0f);

        // Second overlap call should execute without NullPointerException
        box1.getOverlap(box2, position1, rotation1, rotationPoint1, position2, rotation2, 0, tempPoint, tempPoint2, overlapPoint, overlapVector);
    }

    @Test
    public void testPreferredContactTangentAxis() {
        WWVector out = new WWVector();

        WWCylinder cylinder = new WWCylinder(2.0f, 2.0f, 4.0f);
        // Lateral contact (normal in XY plane) should align with cylinder generator axis (0, 0, 1)
        Assert.assertTrue(cylinder.getPreferredContactTangentAxis(new WWVector(1.0f, 0.0f, 0.0f), out));
        Assert.assertEquals(0.0f, out.x, EPSILON);
        Assert.assertEquals(0.0f, out.y, EPSILON);
        Assert.assertEquals(1.0f, out.z, EPSILON);
        // End-cap contact (normal along Z) should not impose a preferred tangent axis
        Assert.assertFalse(cylinder.getPreferredContactTangentAxis(new WWVector(0.0f, 0.0f, -1.0f), out));

        // Non-cylindrical shapes have no preferred 1D line-contact tangent axis
        Assert.assertFalse(new WWBox(2.0f, 2.0f, 2.0f).getPreferredContactTangentAxis(new WWVector(1.0f, 0.0f, 0.0f), out));
        Assert.assertFalse(new WWSphere(2.0f, 2.0f, 2.0f).getPreferredContactTangentAxis(new WWVector(1.0f, 0.0f, 0.0f), out));
        Assert.assertFalse(new WWTorus(2.0f, 2.0f, 1.0f).getPreferredContactTangentAxis(new WWVector(1.0f, 0.0f, 0.0f), out));
    }

    @Test
    public void testRestingPlaneNormal() {
        WWVector out = new WWVector();

        // Torus resting flat along +/-Z returns aligned ring-plane normal; on edge returns false
        WWTorus torus = new WWTorus(4.0f, 4.0f, 1.0f);
        Assert.assertTrue(torus.getRestingPlaneNormal(new WWVector(0.02f, 0.0f, -0.9998f), out));
        Assert.assertEquals(0.0f, out.x, EPSILON);
        Assert.assertEquals(0.0f, out.y, EPSILON);
        Assert.assertEquals(-1.0f, out.z, EPSILON);
        Assert.assertFalse(torus.getRestingPlaneNormal(new WWVector(1.0f, 0.0f, 0.0f), out));

        // Full sphere has no analytic resting plane; hemisphere does along its cut plane
        WWSphere fullSphere = new WWSphere(2.0f, 2.0f, 2.0f);
        Assert.assertFalse(fullSphere.getRestingPlaneNormal(new WWVector(1.0f, 0.0f, 0.0f), out));

        WWSphere hemisphere = new WWSphere(2.0f, 2.0f, 2.0f);
        hemisphere.setCutoutStart(0.0f);
        hemisphere.setCutoutEnd(0.5f);
        Assert.assertTrue(hemisphere.getRestingPlaneNormal(new WWVector(0.999f, 0.01f, 0.0f), out));
        Assert.assertEquals(1.0f, out.x, EPSILON);
        Assert.assertEquals(0.0f, out.y, EPSILON);
        Assert.assertEquals(0.0f, out.z, EPSILON);
        Assert.assertFalse(hemisphere.getRestingPlaneNormal(new WWVector(0.0f, 0.0f, -1.0f), out));
    }

    @Test
    public void testOverlapHalfExtentsAndHollowInnerWallDirection() {
        WWVector out = new WWVector();

        WWTorus torus = new WWTorus(4.0f, 2.0f, 1.0f);
        torus.getLocalOverlapHalfExtents(out);
        Assert.assertEquals(4.0f * 0.5625f, out.x, EPSILON);
        Assert.assertEquals(2.0f * 0.5625f, out.y, EPSILON);
        Assert.assertEquals(0.5f, out.z, EPSILON);

        WWCylinder hollowCyl = new WWCylinder(5.0f, 5.0f, 5.0f);
        Assert.assertFalse(hollowCyl.hasHollowInterior());
        hollowCyl.setHollow(0.9f);
        Assert.assertTrue(hollowCyl.hasHollowInterior());
        Assert.assertTrue(hollowCyl.getHollowInnerWallDirection(new WWVector(1.0f, -0.5f, 1.0f), out));
        Assert.assertTrue(out.x > 0.0f && out.y < 0.0f);
        Assert.assertEquals(0.0f, out.z, EPSILON);

        WWSphere hollowSphere = new WWSphere(4.0f, 4.0f, 4.0f);
        hollowSphere.setHollow(0.8f);
        Assert.assertTrue(hollowSphere.hasHollowInterior());
        Assert.assertTrue(hollowSphere.getHollowInnerWallDirection(new WWVector(0.5f, 0.0f, -1.0f), out));
        Assert.assertTrue(out.x > 0.0f && out.z < 0.0f);

        WWBox hollowBox = new WWBox(4.0f, 4.0f, 4.0f);
        hollowBox.setHollow(0.8f);
        Assert.assertTrue(hollowBox.hasHollowInterior());
        Assert.assertTrue(hollowBox.getHollowInnerWallDirection(new WWVector(0.2f, -1.2f, 0.1f), out));
        Assert.assertEquals(0.0f, out.x, EPSILON);
        Assert.assertEquals(-1.0f, out.y, EPSILON);
        Assert.assertEquals(0.0f, out.z, EPSILON);
    }
}
