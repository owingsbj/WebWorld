package com.gallantrealm.myworld.model;

import com.gallantrealm.myworld.client.renderer.IRenderer;
import org.junit.Assert;
import org.junit.Test;

public class WWSimpleShapeTest {

    @Test
    public void testSimpleShapeCreation() {
        WWSimpleShape shape = new WWSimpleShape(1.0f, 2.0f, 3.0f) {
            @Override
            public void getPenetration(WWVector point, WWVector position, WWQuaternion rotation, long worldTime, WWVector tempPoint, WWVector penetration) {
            }

            @Override
            public void createRendering(IRenderer renderer, long worldTime) {
            }
        };
        Assert.assertEquals(1.0f, shape.size.x, 1e-3f);
        Assert.assertEquals(2.0f, shape.size.y, 1e-3f);
        Assert.assertEquals(3.0f, shape.size.z, 1e-3f);
    }

    @Test
    public void testEdgePointsAndOverlapInvalidateOnTaperAndShearChanges() {
        WWBox shearedBox = new WWBox(2.0f, 2.0f, 2.0f);
        WWBox probeBox = new WWBox(2.0f, 2.0f, 2.0f);

        // Initially at x=0 and x=3.5: gap is 1.5, no overlap
        WWVector pos1 = new WWVector(0, 0, 0);
        WWQuaternion rot1 = new WWQuaternion();
        WWVector rotPt1 = new WWVector();
        WWVector pos2 = new WWVector(3.5f, 0, 0);
        WWQuaternion rot2 = new WWQuaternion();
        WWVector tp1 = new WWVector();
        WWVector tp2 = new WWVector();
        WWVector overlapPt = new WWVector();
        WWVector overlapVec = new WWVector();

        shearedBox.getOverlap(probeBox, pos1, rot1, rotPt1, pos2, rot2, 0, tp1, tp2, overlapPt, overlapVec);
        Assert.assertTrue("Untapered/unsheared box should not overlap probeBox at x=3.5", overlapVec.isZero());

        // Shear +1.5 along X -> top face shifts by +3.0 (top corners at x = 2.0..4.0), overlapping probeBox [2.5..4.5]
        shearedBox.setShearX(1.5f);
        shearedBox.getOverlap(probeBox, pos1, rot1, rotPt1, pos2, rot2, 0, tp1, tp2, overlapPt, overlapVec);
        Assert.assertFalse("Sheared box should overlap probeBox after setShearX", overlapVec.isZero());
        Assert.assertTrue("Extent should expand to cover sheared corners", shearedBox.extent > 4.0f);

        // Direct field mutation of taper should also invalidate getEdgePoints()
        shearedBox.taperX = 1.0f;
        WWVector[] pts = shearedBox.getEdgePoints();
        // Top corner (index 6) at z = +1 (t=1): x = 1*(1 - 1) + 1.5*1*2 = 3.0
        Assert.assertEquals(3.0f, pts[6].x, 1e-3f);

        // Sculpty inherits WWSimpleShape edge point modifiers too
        WWSculpty sculpty = new WWSculpty(2.0f, 2.0f, 2.0f);
        sculpty.setTaper(0.5f, 0.5f);
        sculpty.setShear(new float[]{0.25f, 0.0f});
        WWVector[] sculptyPts = sculpty.getEdgePoints();
        // Top corner (index 6): x = 1*(1 - 0.5) + 0.25*1*2 = 1.0, y = 1*(1 - 0.5) = 0.5
        Assert.assertEquals(1.0f, sculptyPts[6].x, 1e-3f);
        Assert.assertEquals(0.5f, sculptyPts[6].y, 1e-3f);
    }
}
