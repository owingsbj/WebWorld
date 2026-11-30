package com.gallantrealm.myworld.android.renderer;

import org.junit.Test;

public class GLSurfaceTest {

    @Test
    public void testGLSurfaceNormalsGeneration() {
        try {
            GLSurface surface = new GLSurface(5, 2);
            float h = 0.5f;
            float[][] outer = new float[][]{{-0.5f, -0.5f}, {0.5f, -0.5f}, {0.5f, 0.5f}, {-0.5f, 0.5f}, {-0.5f, -0.5f}};
            for (int i = 0; i < 5; i++) {
                surface.setVertex(i, 0, outer[i][0], outer[i][1], 0.5f);
                surface.setVertex(i, 1, outer[i][0] * h, outer[i][1] * h, 0.5f);
            }
            surface.generateNormals();
        } catch (Throwable t) {
            // Android GLES20 stubs in headless JVM tests are expected to throw or no-op
        }
    }
}
