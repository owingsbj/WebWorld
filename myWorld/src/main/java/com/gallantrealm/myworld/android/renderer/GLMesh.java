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
		boolean hasSidePoints = false;
		if (mesh.getSideMeshPointsArray() != null) {
			for (int s = 0; s < WWObject.NSIDES; s++) {
				WWVector[] sidePoints = mesh.getSideMeshPoints(s);
				if (sidePoints != null && sidePoints.length > 0) {
					hasSidePoints = true;
					GLSurface surface = new GLTriangleSurface(sidePoints, mesh.getSideTextureCoords(s));
					adjustTextureCoords(surface, s);
					setSide(s, surface);
				} else {
					setSide(s, null);
				}
			}
		}
		if (!hasSidePoints) {
			WWVector[] points = mesh.getMeshPoints();
			if (points != null && points.length > 0) {
				GLSurface surface = new GLTriangleSurface(points, mesh.getMeshTextureCoords());
				adjustTextureCoords(surface, WWObject.SIDE_SIDE1);
				setSide(WWObject.SIDE_SIDE1, surface);
			}
		}
	}

	@Override
	public void updateRendering() {
		buildRendering();
	}
}
