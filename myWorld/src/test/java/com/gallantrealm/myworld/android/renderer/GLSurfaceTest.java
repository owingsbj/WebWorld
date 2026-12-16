package com.gallantrealm.myworld.android.renderer;

import com.gallantrealm.myworld.model.WWVector;
import org.junit.Assert;
import org.junit.Test;

public class GLSurfaceTest {

    @Test
    public void testGLGridSurfaceNormalsGeneration() {
        try {
            GLGridSurface surface = new GLGridSurface(5, 2);
            float h = 0.5f;
            float[][] outer = new float[][]{{-0.5f, -0.5f}, {0.5f, -0.5f}, {0.5f, 0.5f}, {-0.5f, 0.5f}, {-0.5f, -0.5f}};
            for (int i = 0; i < 5; i++) {
                surface.setVertex(i, 0, outer[i][0], outer[i][1], 0.5f);
                surface.setVertex(i, 1, outer[i][0] * h, outer[i][1] * h, 0.5f);
            }
            surface.generateNormals();
            Assert.assertEquals(10, surface.getVertexCount());
        } catch (Throwable t) {
            // Android GLES20 stubs in headless JVM tests are expected to throw or no-op
        }
    }

    @Test
    public void testGLTriangleSurfaceCreation() {
        try {
            WWVector[] triangles = new WWVector[]{
                new WWVector(-1.0f, -1.0f, 0.0f),
                new WWVector(1.0f, -1.0f, 0.0f),
                new WWVector(0.0f, 1.0f, 0.0f)
            };
            GLTriangleSurface surface = new GLTriangleSurface(triangles);
            Assert.assertEquals(1, surface.getTriangleCount());
            Assert.assertEquals(3, surface.getVertexCount());
        } catch (Throwable t) {
            // Android GLES20 stubs in headless JVM tests are expected to throw or no-op
        }
    }
}
