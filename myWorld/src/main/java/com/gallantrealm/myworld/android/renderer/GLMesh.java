package com.gallantrealm.myworld.android.renderer;

import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.model.WWMesh;
import com.gallantrealm.myworld.model.WWMeshAnimationData;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWVector;

/**
 * Creates a mesh primitive composed of triangles.
 */
public class GLMesh extends GLObject {

	private volatile boolean needsRebuild;

	public GLMesh(IRenderer renderer, WWMesh mesh, long worldTime) {
		super(renderer, mesh, worldTime);
		buildRendering();
	}

	private void rebuildIfNeeded() {
		WWMesh mesh = (WWMesh) this.object;
		if (needsRebuild) {
			needsRebuild = false;
			mesh.syncMeshScale(false);
			buildRendering();
		} else if (mesh.syncMeshScale(false)) {
			updateVerticesInPlace();
		}
	}

	private void updateVerticesInPlace() {
		WWMesh mesh = (WWMesh) this.object;
		WWVector[][] sidePointsArr;
		WWVector[] meshPoints;
		synchronized (this.object) {
			sidePointsArr = mesh.getSideMeshPointsArray();
			meshPoints = mesh.getMeshPoints();
		}
		boolean hasSidePoints = false;
		if (sidePointsArr != null) {
			for (int s = 0; s < WWObject.NSIDES; s++) {
				WWVector[] sidePoints = (s < sidePointsArr.length) ? sidePointsArr[s] : null;
				if (sidePoints != null && sidePoints.length > 0) {
					hasSidePoints = true;
					GLSurface surface = getSide(s);
					if (surface instanceof GLTriangleSurface && surface.getVertexCount() == (sidePoints.length / 3) * 3) {
						((GLTriangleSurface) surface).updateVertices(sidePoints);
					} else {
						buildRendering();
						return;
					}
				}
			}
		}
		if (!hasSidePoints && meshPoints != null && meshPoints.length > 0) {
			GLSurface surface = getSide(WWObject.SIDE_SIDE1);
			if (surface instanceof GLTriangleSurface && surface.getVertexCount() == (meshPoints.length / 3) * 3) {
				((GLTriangleSurface) surface).updateVertices(meshPoints);
			} else {
				buildRendering();
			}
		}
	}

	public void buildRendering() {
		WWMesh mesh = (WWMesh) this.object;
		WWVector[][] sidePointsArr;
		float[][] sideTexCoordsArr;
		WWVector[] meshPoints;
		float[] meshTexCoords;
		synchronized (this.object) {
			sidePointsArr = mesh.getSideMeshPointsArray();
			sideTexCoordsArr = mesh.getSideTextureCoordsArray();
			meshPoints = mesh.getMeshPoints();
			meshTexCoords = mesh.getMeshTextureCoords();
		}
		boolean hasSidePoints = false;
		if (sidePointsArr != null) {
			for (int s = 0; s < WWObject.NSIDES; s++) {
				WWVector[] sidePoints = (s < sidePointsArr.length) ? sidePointsArr[s] : null;
				float[] sideTexCoords = (sideTexCoordsArr != null && s < sideTexCoordsArr.length) ? sideTexCoordsArr[s] : null;
				if (sidePoints != null && sidePoints.length > 0) {
					hasSidePoints = true;
					GLSurface surface = new GLTriangleSurface(sidePoints, sideTexCoords);
					adjustTextureCoords(surface, s);
					setSide(s, surface);
				} else {
					setSide(s, null);
				}
			}
		}
		if (!hasSidePoints) {
			for (int s = 0; s < WWObject.NSIDES; s++) {
				setSide(s, null);
			}
			if (meshPoints != null && meshPoints.length > 0) {
				GLSurface surface = new GLTriangleSurface(meshPoints, meshTexCoords);
				adjustTextureCoords(surface, WWObject.SIDE_SIDE1);
				setSide(WWObject.SIDE_SIDE1, surface);
			}
		}
	}

	@Override
	public void snap(long worldTime) {
		rebuildIfNeeded();
		super.snap(worldTime);
		updateAnimatedVertices(worldTime);
	}

	@Override
	public void draw(Shader shader, float[] viewMatrix, long worldTime, int drawType, boolean drawtrans, int lod) {
		rebuildIfNeeded();
		super.draw(shader, viewMatrix, worldTime, drawType, drawtrans, lod);
	}

	/**
	 * Evaluates mesh-geometry animations at {@code worldTime} and updates vertex positions in
	 * existing {@link GLTriangleSurface} buffers in-place without modifying {@link WWMesh}'s
	 * stored rest-pose vertex arrays or allocating new VBO vertex slots.
	 */
	private void updateAnimatedVertices(long worldTime) {
		WWMesh mesh = (WWMesh) this.object;
		if (!mesh.animateMesh(worldTime)) {
			return;
		}
		float[] deformedPositions = mesh.getAnimatedVertexPositions();
		WWMeshAnimationData animData = mesh.getAnimationData();

		boolean hasSidePoints = false;
		if (mesh.getSideMeshPointsArray() != null) {
			int[][] sideMap = (deformedPositions != null && animData != null) ? animData.sideVertexMap : null;
			for (int s = 0; s < WWObject.NSIDES; s++) {
				WWVector[] sidePoints = mesh.getSideMeshPoints(s);
				if (sidePoints != null && sidePoints.length > 0) {
					hasSidePoints = true;
					GLSurface surface = getSide(s);
					if (surface instanceof GLTriangleSurface && surface.getVertexCount() == (sidePoints.length / 3) * 3) {
						if (sideMap != null && s < sideMap.length && sideMap[s] != null) {
							((GLTriangleSurface) surface).updateVertices(deformedPositions, sideMap[s]);
						} else {
							((GLTriangleSurface) surface).updateVertices(sidePoints);
						}
					}
				}
			}
		}
		if (!hasSidePoints) {
			WWVector[] points = mesh.getMeshPoints();
			if (points != null && points.length > 0) {
				GLSurface surface = getSide(WWObject.SIDE_SIDE1);
				if (surface instanceof GLTriangleSurface && surface.getVertexCount() == (points.length / 3) * 3) {
					int[] meshMap = (deformedPositions != null && animData != null) ? animData.meshVertexMap : null;
					if (meshMap != null) {
						((GLTriangleSurface) surface).updateVertices(deformedPositions, meshMap);
					} else {
						((GLTriangleSurface) surface).updateVertices(points);
					}
				}
			}
		}
	}

	@Override
	public void updateRendering() {
		// Defer OpenGL buffer allocation and index uploads to the GL thread (in snap/draw).
		needsRebuild = true;
	}
}
