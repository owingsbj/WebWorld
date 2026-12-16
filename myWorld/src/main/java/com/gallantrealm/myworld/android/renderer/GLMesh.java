package com.gallantrealm.myworld.android.renderer;

import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.model.WWMesh;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWVector;

/**
 * Creates a mesh primitive composed of triangles.
 */
public class GLMesh extends GLObject {

	public GLMesh(IRenderer renderer, WWMesh mesh, long worldTime) {
		super(renderer, mesh, worldTime);
		buildRendering();
	}

	public void buildRendering() {
		WWMesh mesh = (WWMesh) this.object;
		WWVector[] points = mesh.getMeshPoints();

		GLSurface surface = new GLTriangleSurface(points);
		adjustTextureCoords(surface, WWObject.SIDE_SIDE1);
		setSide(WWObject.SIDE_SIDE1, surface);
	}

	@Override
	public void updateRendering() {
		buildRendering();
	}
}
