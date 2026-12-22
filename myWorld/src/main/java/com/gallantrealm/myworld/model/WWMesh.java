package com.gallantrealm.myworld.model;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

import com.gallantrealm.myworld.client.model.ClientModel;
import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;

/**
 * Represents a 3D mesh shapes defined by a 1D arrays of vertex points forming triangles.
 * One WWMesh can have up to 14 of these arrays, stored as "sides" of the mesh (although
 * they may not actually map directly to the sides.
 * <p>
 * Supports loading geometry, UV texture coordinates, base color textures, scalar material
 * attributes, and rigid/skeletal keyframe animations from binary glTF 2.0 ({@code .glb})
 * and JSON glTF 2.0 ({@code .gltf}) files via {@link #loadMeshFromFile(String, String)}.
 * Remaining glTF limitations are documented on {@link #loadMeshFromFile(String, String)}.
 */
public class WWMesh extends WWObject {
	static final long serialVersionUID = 1L;

	private WWVector[] meshPoints;
	private WWVector[][] sideMeshPoints;
	private WWVector[] meshNormals;
	private WWVector[][] sideMeshNormals;
	private float[] meshTextureCoords;
	private float[][] sideTextureCoords;
	private WWMeshAnimationData animationData;
	private transient WWMeshAnimation meshAnimation;
	private float pointsSizeX = 1.0f;
	private float pointsSizeY = 1.0f;
	private float pointsSizeZ = 1.0f;
	private float baseSizeX = 1.0f;
	private float baseSizeY = 1.0f;
	private float baseSizeZ = 1.0f;
	private boolean hasSizeBaseline;

	public WWMesh() {
		super();
		initSizeBaseline();
	}

	public WWMesh(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
		initSizeBaseline();
	}

	private void initSizeBaseline() {
		if (size != null) {
			pointsSizeX = size.x;
			pointsSizeY = size.y;
			pointsSizeZ = size.z;
			baseSizeX = size.x;
			baseSizeY = size.y;
			baseSizeZ = size.z;
			hasSizeBaseline = true;
		}
	}

	private void recordPointsSize() {
		if (size != null) {
			pointsSizeX = size.x;
			pointsSizeY = size.y;
			pointsSizeZ = size.z;
			hasSizeBaseline = true;
		}
	}

	private static boolean isInvalidFloat(float value) {
		return Float.isNaN(value) || Float.isInfinite(value);
	}

	private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
		in.defaultReadObject();
		if (!hasSizeBaseline && size != null) {
			initSizeBaseline();
		}
	}

	/**
	 * Scales stored mesh vertices in-place whenever {@link #size} has changed since the vertices
	 * were last synchronized (for example, after {@code mesh.size.scale(0.1f)} or direct field edits).
	 *
	 * @param notifyRenderer if {@code true}, calls {@link #updateRendering()} when vertices are rescaled
	 * @return {@code true} if the mesh scale changed and points/extents were updated
	 */
	public boolean syncMeshScale(boolean notifyRenderer) {
		synchronized (this) {
			if (size == null) {
				return false;
			}
			if (!hasSizeBaseline) {
				initSizeBaseline();
				return false;
			}
			float newX = size.x;
			float newY = size.y;
			float newZ = size.z;
			if (newX == pointsSizeX && newY == pointsSizeY && newZ == pointsSizeZ) {
				return false;
			}
			if (isInvalidFloat(newX) || isInvalidFloat(newY) || isInvalidFloat(newZ)) {
				return false;
			}
			float sx = (pointsSizeX != 0.0f) ? (newX / pointsSizeX) : 1.0f;
			float sy = (pointsSizeY != 0.0f) ? (newY / pointsSizeY) : 1.0f;
			float sz = (pointsSizeZ != 0.0f) ? (newZ / pointsSizeZ) : 1.0f;
			if (isInvalidFloat(sx) || isInvalidFloat(sy) || isInvalidFloat(sz)) {
				return false;
			}

			if (sx != 1.0f || sy != 1.0f || sz != 1.0f) {
				Set<WWVector> uniquePoints = Collections.newSetFromMap(new IdentityHashMap<>());
				if (meshPoints != null) {
					for (int i = 0; i < meshPoints.length; i++) {
						WWVector pt = meshPoints[i];
						if (pt != null && uniquePoints.add(pt)) {
							pt.x *= sx;
							pt.y *= sy;
							pt.z *= sz;
						}
					}
				}
				if (sideMeshPoints != null) {
					for (int s = 0; s < sideMeshPoints.length; s++) {
						WWVector[] spts = sideMeshPoints[s];
						if (spts != null) {
							for (int i = 0; i < spts.length; i++) {
								WWVector pt = spts[i];
								if (pt != null && uniquePoints.add(pt)) {
									pt.x *= sx;
									pt.y *= sy;
									pt.z *= sz;
								}
							}
						}
					}
				}
				if (sx != sy || sy != sz) {
					float invSx = (sx != 0.0f) ? (1.0f / sx) : 1.0f;
					float invSy = (sy != 0.0f) ? (1.0f / sy) : 1.0f;
					float invSz = (sz != 0.0f) ? (1.0f / sz) : 1.0f;
					Set<WWVector> uniqueNormals = Collections.newSetFromMap(new IdentityHashMap<>());
					scaleNormals(meshNormals, invSx, invSy, invSz, uniqueNormals);
					if (sideMeshNormals != null) {
						for (int s = 0; s < sideMeshNormals.length; s++) {
							scaleNormals(sideMeshNormals[s], invSx, invSy, invSz, uniqueNormals);
						}
					}
				}
			}

			pointsSizeX = newX;
			pointsSizeY = newY;
			pointsSizeZ = newZ;
			calculateExtents();
			invalidateEdgePoints();
		}
		if (notifyRenderer) {
			updateRendering();
		}
		return true;
	}

	final float getAnimationScaleX() {
		if (!hasSizeBaseline || size == null || baseSizeX == 0.0f) {
			return 1.0f;
		}
		float s = size.x / baseSizeX;
		return isInvalidFloat(s) ? 1.0f : s;
	}

	final float getAnimationScaleY() {
		if (!hasSizeBaseline || size == null || baseSizeY == 0.0f) {
			return 1.0f;
		}
		float s = size.y / baseSizeY;
		return isInvalidFloat(s) ? 1.0f : s;
	}

	final float getAnimationScaleZ() {
		if (!hasSizeBaseline || size == null || baseSizeZ == 0.0f) {
			return 1.0f;
		}
		float s = size.z / baseSizeZ;
		return isInvalidFloat(s) ? 1.0f : s;
	}

	@Override
	public WWMesh clone() {
		syncMeshScale(false);
		WWMesh clone = (WWMesh) super.clone();
		if (size != null) {
			clone.size = size.clone();
		}
		clone.pointsSizeX = pointsSizeX;
		clone.pointsSizeY = pointsSizeY;
		clone.pointsSizeZ = pointsSizeZ;
		clone.baseSizeX = baseSizeX;
		clone.baseSizeY = baseSizeY;
		clone.baseSizeZ = baseSizeZ;
		clone.hasSizeBaseline = hasSizeBaseline;
		if (meshPoints != null) {
			clone.meshPoints = new WWVector[meshPoints.length];
			for (int i = 0; i < meshPoints.length; i++) {
				if (meshPoints[i] != null) {
					clone.meshPoints[i] = meshPoints[i].clone();
				}
			}
		}
		if (sideMeshPoints != null) {
			clone.sideMeshPoints = new WWVector[sideMeshPoints.length][];
			for (int s = 0; s < sideMeshPoints.length; s++) {
				if (sideMeshPoints[s] != null) {
					clone.sideMeshPoints[s] = new WWVector[sideMeshPoints[s].length];
					for (int i = 0; i < sideMeshPoints[s].length; i++) {
						if (sideMeshPoints[s][i] != null) {
							clone.sideMeshPoints[s][i] = sideMeshPoints[s][i].clone();
						}
					}
				}
			}
		}
		if (meshNormals != null) {
			clone.meshNormals = new WWVector[meshNormals.length];
			for (int i = 0; i < meshNormals.length; i++) {
				if (meshNormals[i] != null) {
					clone.meshNormals[i] = meshNormals[i].clone();
				}
			}
		}
		if (sideMeshNormals != null) {
			clone.sideMeshNormals = new WWVector[sideMeshNormals.length][];
			for (int s = 0; s < sideMeshNormals.length; s++) {
				if (sideMeshNormals[s] != null) {
					clone.sideMeshNormals[s] = new WWVector[sideMeshNormals[s].length];
					for (int i = 0; i < sideMeshNormals[s].length; i++) {
						if (sideMeshNormals[s][i] != null) {
							clone.sideMeshNormals[s][i] = sideMeshNormals[s][i].clone();
						}
					}
				}
			}
		}
		if (meshTextureCoords != null) {
			clone.meshTextureCoords = meshTextureCoords.clone();
		}
		if (sideTextureCoords != null) {
			clone.sideTextureCoords = new float[sideTextureCoords.length][];
			for (int s = 0; s < sideTextureCoords.length; s++) {
				if (sideTextureCoords[s] != null) {
					clone.sideTextureCoords[s] = sideTextureCoords[s].clone();
				}
			}
		}
		clone.animationData = this.animationData;
		clone.meshAnimation = null;
		if (clone.behaviors != null) {
			for (int i = 0; i < clone.behaviors.length; i++) {
				if (clone.behaviors[i] != null && clone.behaviors[i].behavior instanceof WWMeshAnimation) {
					clone.meshAnimation = (WWMeshAnimation) clone.behaviors[i].behavior;
					break;
				}
			}
		}
		return clone;
	}

	public final WWVector[] getMeshPoints() {
		syncMeshScale(true);
		return meshPoints;
	}

	public final void setMeshPoints(WWVector[] meshPoints) {
		synchronized (this) {
			this.meshPoints = meshPoints;
			recordPointsSize();
		}
		updateRendering();
	}

	public final WWVector[][] getSideMeshPointsArray() {
		syncMeshScale(true);
		return sideMeshPoints;
	}

	public final void setSideMeshPointsArray(WWVector[][] sideMeshPoints) {
		synchronized (this) {
			this.sideMeshPoints = sideMeshPoints;
			recordPointsSize();
		}
		updateRendering();
	}

	public final WWVector[] getSideMeshPoints(int side) {
		syncMeshScale(true);
		if (sideMeshPoints != null && side >= 0 && side < sideMeshPoints.length) {
			return sideMeshPoints[side];
		}
		return null;
	}

	public final void setSideMeshPoints(int side, WWVector[] points) {
		boolean updated = false;
		synchronized (this) {
			if (sideMeshPoints == null) {
				sideMeshPoints = new WWVector[NSIDES][];
			}
			if (side >= 0 && side < sideMeshPoints.length) {
				sideMeshPoints[side] = points;
				recordPointsSize();
				updated = true;
			}
		}
		if (updated) {
			updateRendering();
		}
	}

	public final WWVector[] getMeshNormals() {
		syncMeshScale(true);
		return meshNormals;
	}

	public final void setMeshNormals(WWVector[] meshNormals) {
		synchronized (this) {
			this.meshNormals = meshNormals;
		}
		updateRendering();
	}

	public final WWVector[][] getSideMeshNormalsArray() {
		syncMeshScale(true);
		return sideMeshNormals;
	}

	public final void setSideMeshNormalsArray(WWVector[][] sideMeshNormals) {
		synchronized (this) {
			this.sideMeshNormals = sideMeshNormals;
		}
		updateRendering();
	}

	public final WWVector[] getSideMeshNormals(int side) {
		syncMeshScale(true);
		if (sideMeshNormals != null && side >= 0 && side < sideMeshNormals.length) {
			return sideMeshNormals[side];
		}
		return null;
	}

	public final void setSideMeshNormals(int side, WWVector[] normals) {
		boolean updated = false;
		synchronized (this) {
			if (sideMeshNormals == null) {
				sideMeshNormals = new WWVector[NSIDES][];
			}
			if (side >= 0 && side < sideMeshNormals.length) {
				sideMeshNormals[side] = normals;
				updated = true;
			}
		}
		if (updated) {
			updateRendering();
		}
	}

	public final WWVector getMeshNormal(int index) {
		syncMeshScale(true);
		if (meshNormals != null && index >= 0 && index < meshNormals.length) {
			return meshNormals[index];
		}
		return null;
	}

	public final void setMeshNormal(int index, float nx, float ny, float nz) {
		boolean updated = false;
		synchronized (this) {
			if (meshNormals != null && index >= 0 && index < meshNormals.length) {
				if (meshNormals[index] == null) {
					meshNormals[index] = new WWVector(nx, ny, nz);
				} else {
					meshNormals[index].set(nx, ny, nz);
				}
				updated = true;
			}
		}
		if (updated) {
			updateRendering();
		}
	}

	public final void setMeshNormal(int index, WWVector normal) {
		if (normal != null) {
			setMeshNormal(index, normal.x, normal.y, normal.z);
		}
	}

	public final float[] getMeshTextureCoords() {
		return meshTextureCoords;
	}

	public final void setMeshTextureCoords(float[] meshTextureCoords) {
		this.meshTextureCoords = meshTextureCoords;
		updateRendering();
	}

	public final float[][] getSideTextureCoordsArray() {
		return sideTextureCoords;
	}

	public final void setSideTextureCoordsArray(float[][] sideTextureCoords) {
		this.sideTextureCoords = sideTextureCoords;
		updateRendering();
	}

	public final float[] getSideTextureCoords(int side) {
		if (sideTextureCoords != null && side >= 0 && side < sideTextureCoords.length) {
			return sideTextureCoords[side];
		}
		return null;
	}

	public final void setSideTextureCoords(int side, float[] texCoords) {
		if (sideTextureCoords == null) {
			sideTextureCoords = new float[NSIDES][];
		}
		if (side >= 0 && side < sideTextureCoords.length) {
			sideTextureCoords[side] = texCoords;
			updateRendering();
		}
	}

	public final WWVector getMeshPoint(int index) {
		syncMeshScale(true);
		if (meshPoints != null && index >= 0 && index < meshPoints.length) {
			return meshPoints[index];
		}
		return null;
	}

	public final void setMeshPoint(int index, float x, float y, float z) {
		boolean rescaled = syncMeshScale(false);
		boolean updated = false;
		synchronized (this) {
			if (meshPoints != null && index >= 0 && index < meshPoints.length) {
				if (meshPoints[index] == null) {
					meshPoints[index] = new WWVector(x, y, z);
				} else {
					meshPoints[index].set(x, y, z);
				}
				updated = true;
			}
		}
		if (rescaled || updated) {
			updateRendering();
		}
	}

	public final void setMeshPoint(int index, WWVector point) {
		if (point != null) {
			setMeshPoint(index, point.x, point.y, point.z);
		}
	}

	public final WWMeshAnimationData getAnimationData() {
		return animationData;
	}

	public final String[] getAnimationNames() {
		return animationData != null ? animationData.getAnimationNames() : new String[0];
	}

	/**
	 * Returns {@code true} if the loaded GLB file contains an animation whose name exactly matches {@code name}.
	 */
	public final boolean hasAnimation(String name) {
		return animationData != null && animationData.hasAnimation(name);
	}

	public final float getAnimationDuration(String name) {
		return animationData != null ? animationData.getAnimationDuration(name) : 0.0f;
	}

	private WWMeshAnimation getOrCreateMeshAnimation() {
		if (meshAnimation == null) {
			if (behaviors != null) {
				for (int i = 0; i < behaviors.length; i++) {
					if (behaviors[i] != null && behaviors[i].behavior instanceof WWMeshAnimation) {
						meshAnimation = (WWMeshAnimation) behaviors[i].behavior;
						break;
					}
				}
			}
			if (meshAnimation == null) {
				meshAnimation = new WWMeshAnimation();
				addBehavior(meshAnimation);
			}
		}
		return meshAnimation;
	}

	/**
	 * Starts a GLB animation on this mesh if {@code name} exactly matches an animation name
	 * loaded from the GLB file.
	 */
	public void startAnimation(String name) {
		startAnimation(name, 1.0f, 1.0f, true);
	}

	public void startAnimation(String name, float speed, float range) {
		startAnimation(name, speed, range, true);
	}

	public void startAnimation(String name, float speed, float range, boolean loop) {
		if (!hasAnimation(name)) {
			stopAnimation();
			return;
		}
		getOrCreateMeshAnimation().start(this, name, speed, range, loop);
	}

	public void stopAnimation() {
		if (meshAnimation != null) {
			meshAnimation.stop();
		} else if (behaviors != null) {
			for (int i = 0; i < behaviors.length; i++) {
				if (behaviors[i] != null && behaviors[i].behavior instanceof WWMeshAnimation) {
					((WWMeshAnimation) behaviors[i].behavior).stop();
				}
			}
		}
	}

	public final boolean hasActiveMeshAnimation() {
		if (meshAnimation != null && meshAnimation.isActiveOrPendingReset()) {
			return true;
		}
		if (behaviors != null) {
			for (int i = 0; i < behaviors.length; i++) {
				if (behaviors[i] != null && behaviors[i].behavior instanceof WWMeshAnimation
						&& ((WWMeshAnimation) behaviors[i].behavior).isActiveOrPendingReset()) {
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public boolean isAnimated() {
		return hasActiveMeshAnimation();
	}

	/**
	 * Evaluates per-frame mesh-geometry animations (such as skeletal skinning and multi-part GLB
	 * animations) into transient animation buffers without modifying this mesh's stored rest-pose
	 * vertex arrays. Returns {@code true} if the renderer's vertex buffers need updating.
	 */
	public final boolean animateMesh(long worldTime) {
		syncMeshScale(false);
		boolean modified = false;
		if (behaviors != null) {
			for (int i = 0; i < behaviors.length; i++) {
				WWBehavior behavior = behaviors[i].behavior;
				if (behavior instanceof WWMeshAnimation) {
					if (((WWMeshAnimation) behavior).animateMesh(this, worldTime)) {
						modified = true;
					}
				}
			}
		}
		return modified;
	}

	/**
	 * Returns the packed transient deformed unique-vertex positions ({@code [x0, y0, z0, ...]})
	 * from the active {@link WWMeshAnimation}, or {@code null} if this mesh is currently at its
	 * rest pose (or animated rigidly via the model matrix).
	 */
	public final float[] getAnimatedVertexPositions() {
		if (meshAnimation != null) {
			float[] deformed = meshAnimation.getDeformedPositions();
			if (deformed != null) {
				return deformed;
			}
		}
		if (behaviors != null) {
			for (int i = 0; i < behaviors.length; i++) {
				if (behaviors[i] != null && behaviors[i].behavior instanceof WWMeshAnimation) {
					float[] deformed = ((WWMeshAnimation) behaviors[i].behavior).getDeformedPositions();
					if (deformed != null) {
						return deformed;
					}
				}
			}
		}
		return null;
	}

	/**
	 * Returns the packed transient deformed unique-vertex normals ({@code [nx0, ny0, nz0, ...]})
	 * from the active {@link WWMeshAnimation}, or {@code null} if this mesh is currently at its
	 * rest pose, animated rigidly via the model matrix, or has no file normals.
	 */
	public final float[] getAnimatedVertexNormals() {
		if (meshAnimation != null) {
			float[] deformed = meshAnimation.getDeformedNormals();
			if (deformed != null) {
				return deformed;
			}
		}
		if (behaviors != null) {
			for (int i = 0; i < behaviors.length; i++) {
				if (behaviors[i] != null && behaviors[i].behavior instanceof WWMeshAnimation) {
					float[] deformed = ((WWMeshAnimation) behaviors[i].behavior).getDeformedNormals();
					if (deformed != null) {
						return deformed;
					}
				}
			}
		}
		return null;
	}

	private WWMeshAnimation findActiveDeformedAnimation() {
		if (meshAnimation != null && meshAnimation.getDeformedPositions() != null) {
			return meshAnimation;
		}
		if (behaviors != null) {
			for (int i = 0; i < behaviors.length; i++) {
				if (behaviors[i] != null && behaviors[i].behavior instanceof WWMeshAnimation) {
					WWMeshAnimation anim = (WWMeshAnimation) behaviors[i].behavior;
					if (anim.getDeformedPositions() != null) {
						return anim;
					}
				}
			}
		}
		return null;
	}

	/**
	 * Writes the current rendered position of vertex {@code index} on {@code side} into {@code out},
	 * reflecting any active vertex deformation without modifying {@link #getSideMeshPoints(int)}.
	 */
	public final boolean getAnimatedSideMeshPoint(int side, int index, WWVector out) {
		if (out == null) {
			return false;
		}
		syncMeshScale(true);
		WWMeshAnimation anim = findActiveDeformedAnimation();
		if (anim != null && animationData != null && animationData.sideVertexMap != null
				&& side >= 0 && side < animationData.sideVertexMap.length) {
			float[] deformed = anim.getDeformedPositions();
			int[] map = animationData.sideVertexMap[side];
			if (deformed != null && map != null && index >= 0 && index < map.length) {
				int vi = map[index];
				int off = vi * 3;
				if (vi >= 0 && off + 2 < deformed.length) {
					out.set(
							deformed[off] * anim.getDeformedScaleRatioX(getAnimationScaleX()),
							deformed[off + 1] * anim.getDeformedScaleRatioY(getAnimationScaleY()),
							deformed[off + 2] * anim.getDeformedScaleRatioZ(getAnimationScaleZ()));
					return true;
				}
			}
		}
		WWVector[] sidePts = getSideMeshPoints(side);
		if (sidePts != null && index >= 0 && index < sidePts.length && sidePts[index] != null) {
			WWVector pt = sidePts[index];
			out.set(pt.x, pt.y, pt.z);
			return true;
		}
		return false;
	}

	/**
	 * Writes the current rendered position of vertex {@code index} in {@link #getMeshPoints()}
	 * into {@code out}, reflecting any active vertex deformation without modifying {@link #getMeshPoints()}.
	 */
	public final boolean getAnimatedMeshPoint(int index, WWVector out) {
		if (out == null) {
			return false;
		}
		syncMeshScale(true);
		WWMeshAnimation anim = findActiveDeformedAnimation();
		if (anim != null && animationData != null && animationData.meshVertexMap != null
				&& index >= 0 && index < animationData.meshVertexMap.length) {
			float[] deformed = anim.getDeformedPositions();
			int vi = animationData.meshVertexMap[index];
			int off = vi * 3;
			if (deformed != null && vi >= 0 && off + 2 < deformed.length) {
				out.set(
						deformed[off] * anim.getDeformedScaleRatioX(getAnimationScaleX()),
						deformed[off + 1] * anim.getDeformedScaleRatioY(getAnimationScaleY()),
						deformed[off + 2] * anim.getDeformedScaleRatioZ(getAnimationScaleZ()));
				return true;
			}
		}
		WWVector pt = getMeshPoint(index);
		if (pt != null) {
			out.set(pt.x, pt.y, pt.z);
			return true;
		}
		return false;
	}

	/**
	 * Writes the current rendered normal of vertex {@code index} on {@code side} into {@code out},
	 * reflecting any active vertex deformation without modifying {@link #getSideMeshNormals(int)}.
	 */
	public final boolean getAnimatedSideMeshNormal(int side, int index, WWVector out) {
		if (out == null) {
			return false;
		}
		syncMeshScale(true);
		WWMeshAnimation anim = findActiveDeformedAnimation();
		if (anim != null && animationData != null && animationData.sideVertexMap != null
				&& side >= 0 && side < animationData.sideVertexMap.length) {
			float[] deformedNorms = anim.getDeformedNormals();
			int[] map = animationData.sideVertexMap[side];
			if (deformedNorms != null && map != null && index >= 0 && index < map.length) {
				int vi = map[index];
				int off = vi * 3;
				if (vi >= 0 && off + 2 < deformedNorms.length) {
					boolean flip = animationData.sideNormalFlip != null
							&& side < animationData.sideNormalFlip.length
							&& animationData.sideNormalFlip[side] != null
							&& index < animationData.sideNormalFlip[side].length
							&& animationData.sideNormalFlip[side][index];
					if (writeScaledAnimatedNormal(anim, deformedNorms, off, flip, out)) {
						return true;
					}
				}
			}
		}
		WWVector[] sideNorms = getSideMeshNormals(side);
		if (sideNorms != null && index >= 0 && index < sideNorms.length && sideNorms[index] != null) {
			WWVector n = sideNorms[index];
			out.set(n.x, n.y, n.z);
			return true;
		}
		return false;
	}

	/**
	 * Writes the current rendered normal of vertex {@code index} in {@link #getMeshNormals()}
	 * into {@code out}, reflecting any active vertex deformation without modifying {@link #getMeshNormals()}.
	 */
	public final boolean getAnimatedMeshNormal(int index, WWVector out) {
		if (out == null) {
			return false;
		}
		syncMeshScale(true);
		WWMeshAnimation anim = findActiveDeformedAnimation();
		if (anim != null && animationData != null && animationData.meshVertexMap != null
				&& index >= 0 && index < animationData.meshVertexMap.length) {
			float[] deformedNorms = anim.getDeformedNormals();
			int vi = animationData.meshVertexMap[index];
			int off = vi * 3;
			if (deformedNorms != null && vi >= 0 && off + 2 < deformedNorms.length) {
				boolean flip = animationData.meshNormalFlip != null
						&& index < animationData.meshNormalFlip.length
						&& animationData.meshNormalFlip[index];
				if (writeScaledAnimatedNormal(anim, deformedNorms, off, flip, out)) {
					return true;
				}
			}
		}
		WWVector n = getMeshNormal(index);
		if (n != null) {
			out.set(n.x, n.y, n.z);
			return true;
		}
		return false;
	}

	private boolean writeScaledAnimatedNormal(WWMeshAnimation anim, float[] deformedNorms, int off, boolean flip, WWVector out) {
		float nx = deformedNorms[off];
		float ny = deformedNorms[off + 1];
		float nz = deformedNorms[off + 2];
		if (flip) {
			nx = -nx;
			ny = -ny;
			nz = -nz;
		}
		float rx = anim.getDeformedScaleRatioX(getAnimationScaleX());
		float ry = anim.getDeformedScaleRatioY(getAnimationScaleY());
		float rz = anim.getDeformedScaleRatioZ(getAnimationScaleZ());
		if (rx != ry || ry != rz) {
			if (rx != 0.0f) nx /= rx;
			if (ry != 0.0f) ny /= ry;
			if (rz != 0.0f) nz /= rz;
		}
		float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (len > 1e-6f && !isInvalidFloat(len)) {
			out.set(nx / len, ny / len, nz / len);
			return true;
		}
		return false;
	}

	/**
	 * Loads and combines all meshes from a glTF 2.0 ({@code .glb} or {@code .gltf}) file.
	 *
	 * @param fileUrl path or URL to the {@code .glb} or {@code .gltf} file
	 * @see #loadMeshFromFile(String, String, boolean, boolean)
	 */
	public void loadMeshFromFile(String fileUrl) {
		loadMeshFromFile(fileUrl, null, false, false);
	}

	/**
	 * Loads a mesh from a glTF 2.0 ({@code .glb} or {@code .gltf}) file.
	 *
	 * @param fileUrl path or URL to the {@code .glb} or {@code .gltf} file
	 * @param meshName the name of the mesh to load
	 * @see #loadMeshFromFile(String, String, boolean, boolean)
	 */
	public void loadMeshFromFile(String fileUrl, String meshName) {
		loadMeshFromFile(fileUrl, meshName, false, false);
	}

	/**
	 * Loads a named mesh (or combines all meshes in the scene if {@code meshName} is
	 * {@code null} or blank) from a glTF 2.0 ({@code .glb} or {@code .gltf}) file, converting
	 * coordinates from glTF space to MyWorld space, centering the geometry, and mapping up to
	 * 14 primitives onto object sides.
	 * <p>
	 * <b>Currently supported:</b>
	 * <ul>
	 *   <li>GLB 2.0 container with embedded {@code JSON} and {@code BIN} chunks</li>
	 *   <li>glTF 2.0 JSON ({@code .gltf}) with {@code data:} URI buffers and/or external
	 *       {@code .bin} buffer URIs (including multiple buffers)</li>
	 *   <li>Single target mesh lookup by {@code name}, or combining all meshes in the active
	 *       scene (including instanced nodes) when {@code meshName} is {@code null} or blank</li>
	 *   <li>Node hierarchy world transform ({@code matrix} or {@code translation}/{@code rotation}/{@code scale})
	 *       for each mesh node, with negative-determinant winding flip</li>
	 *   <li>Skeletal skinning via {@code skins} ({@code joints}, {@code inverseBindMatrices})
	 *       and vertex {@code JOINTS_0}/{@code WEIGHTS_0} attributes</li>
	 *   <li>Keyframe {@code animations} ({@code translation}, {@code rotation}, {@code scale}
	 *       channels with {@code LINEAR}, {@code STEP}, and {@code CUBICSPLINE} interpolation)
	 *       for both rigid node hierarchies and skinned skeletons via {@link WWMeshAnimation}</li>
	 *   <li>Triangle primitives ({@code mode} 4 = {@code TRIANGLES}, 5 = {@code TRIANGLE_STRIP},
	 *       6 = {@code TRIANGLE_FAN})</li>
	 *   <li>{@code POSITION}, {@code NORMAL} (with inverse-transpose matrix transformation,
	 *       skinning support, and negation for {@code doubleSided} back faces),
	 *       {@code TEXCOORD_0} (and {@code TEXCOORD_n} referenced by
	 *       {@code baseColorTexture.texCoord}), and optional {@code indices} accessors</li>
	 *   <li>Material textures via {@code pbrMetallicRoughness.baseColorTexture} &rarr;
	 *       {@code textures} &rarr; {@code images} (embedded {@code bufferView}, {@code data:} URI,
	 *       or image URI resolved relative to the glTF file), plus {@code samplers.magFilter}
	 *       nearest-neighbor detection</li>
	 *   <li>Scalar material properties per primitive: {@code pbrMetallicRoughness.baseColorFactor},
	 *       {@code roughnessFactor} (mapped to shininess), {@code emissiveFactor} (mapped to
	 *       {@code fullBright}), {@code alphaMode} ({@code BLEND}/{@code OPAQUE}), and
	 *       {@code doubleSided}</li>
	 * </ul>
	 * <p>
	 * <b>Missing / unsupported glTF 2.0 features:</b>
	 * <ul>
	 *   <li><b>Additional texture maps &amp; sampler wrap modes:</b> {@code metallicRoughnessTexture},
	 *       {@code normalTexture}, {@code occlusionTexture}, and {@code emissiveTexture} are
	 *       ignored, and sampler {@code wrapS}/{@code wrapT} modes default to repeat.</li>
	 *   <li><b>Other vertex attributes:</b> {@code TANGENT} and {@code COLOR_0} (vertex colors)
	 *       are ignored; {@code normalized} integer scaling is not applied to {@code POSITION}.
	 *       When {@code NORMAL} is omitted, the renderer computes flat face normals.</li>
	 *   <li><b>Additional material properties:</b> {@code pbrMetallicRoughness.metallicFactor},
	 *       {@code alphaMode = "MASK"} ({@code alphaCutoff}), and {@code KHR_materials_*}
	 *       extensions are ignored.</li>
	 *   <li><b>Named mesh instancing:</b> When a specific {@code meshName} is passed and multiple
	 *       nodes reference that mesh, only the first node's transform is applied.</li>
	 *   <li><b>Morph targets:</b> Primitive {@code targets}/{@code weights} and {@code weights}
	 *       animation channels are not supported.</li>
	 *   <li><b>Non-triangle primitives &amp; extensions:</b> {@code POINTS}, {@code LINES},
	 *       {@code LINE_LOOP}, {@code LINE_STRIP}, and mesh compression
	 *       ({@code KHR_draco_mesh_compression}, {@code EXT_meshopt_compression}) are not supported.</li>
	 *   <li><b>Side limit:</b> Primitives beyond the first 14 are merged into
	 *       {@code SIDE_CUTOUT2} and do not receive separate per-primitive materials.</li>
	 * </ul>
	 *
	 * @param fileUrl path or URL to the {@code .glb} or {@code .gltf} file
	 * @param meshName name of the mesh to load, or {@code null} to combine all meshes
	 */
	public void loadMeshFromFile(String fileUrl, String meshName, boolean forceSingleSided, boolean forceTriangles) {
		System.out.println(">WWMesh.loadMeshFromFile " + fileUrl + " " + meshName + " " + forceSingleSided + " " + forceTriangles);
		if (fileUrl == null || fileUrl.trim().isEmpty()) {
			return;
		}
		String resolvedFileUrl = fileUrl;
		InputStream is;
		if (!hasFileExtension(fileUrl)) {
			resolvedFileUrl = fileUrl + ".glb";
			is = openResourceStream(resolvedFileUrl);
			if (is == null) {
				resolvedFileUrl = fileUrl + ".gltf";
				is = openResourceStream(resolvedFileUrl);
			}
		} else {
			is = openResourceStream(fileUrl);
		}
		if (is == null) {
			System.out.println("<WWMesh.loadMeshFromFile: Failed to load " + fileUrl);
			return;
		}
		System.out.println("  Loaded " + resolvedFileUrl + ".  Now parsing..");

		try {
			byte[] fileData = readAllBytes(is);
			String jsonString;
			byte[] binBytes = null;

			boolean isGlb = false;
			if (fileData.length >= 12) {
				ByteBuffer header = ByteBuffer.wrap(fileData, 0, 12).order(ByteOrder.LITTLE_ENDIAN);
				int magic = header.getInt();
				if (magic == 0x46546C67) { // "glTF"
					isGlb = true;
				}
			}

			if (isGlb) {
				ByteBuffer bb = ByteBuffer.wrap(fileData).order(ByteOrder.LITTLE_ENDIAN);
				bb.getInt(); // magic
				bb.getInt(); // version
				bb.getInt(); // length

				byte[] jsonBytes = null;
				while (bb.hasRemaining() && bb.remaining() >= 8) {
					int chunkLength = bb.getInt();
					int chunkType = bb.getInt();
					if (chunkLength < 0 || chunkLength > bb.remaining()) {
						break;
					}
					byte[] chunkData = new byte[chunkLength];
					bb.get(chunkData);

					if (chunkType == 0x4E4F534A) { // "JSON"
						jsonBytes = chunkData;
					} else if (chunkType == 0x004E4942) { // "BIN\0"
						binBytes = chunkData;
					}
				}

				if (jsonBytes == null) {
					System.out.println("<WWMesh.loadMeshFromFile: No jsonBytes");
					return;
				}
				jsonString = new String(jsonBytes, StandardCharsets.UTF_8);
			} else {
				String text = new String(fileData, StandardCharsets.UTF_8);
				if (text.startsWith("\uFEFF")) {
					text = text.substring(1);
				}
				boolean isGltfExt = resolvedFileUrl.toLowerCase(Locale.ROOT).endsWith(".gltf");
				if (!isGltfExt && !text.trim().startsWith("{")) {
					System.out.println("<WWMesh.loadMeshFromFile: Magic not found and content is not glTF JSON");
					return;
				}
				jsonString = text;
			}

			System.out.println(jsonString.replace("\n", ""));
			Object parsedJson = new SimpleJson(jsonString).parse();
			if (!(parsedJson instanceof Map)) {
				System.out.println("<WWMesh.loadMeshFromFile: JSON parsing failed");
				return;
			}

			@SuppressWarnings("unchecked")
			Map<String, Object> jsonRoot = (Map<String, Object>) parsedJson;

			List<Map<String, Object>> meshes = getList(jsonRoot, "meshes");
			if (meshes == null || meshes.isEmpty()) {
				System.out.println("<WWMesh.loadMeshFromFile: No meshes found");
				return;
			}

			List<Map<String, Object>> nodes = getList(jsonRoot, "nodes");
			float[][] nodeWorldMatrices = computeAllNodeWorldMatrices(nodes);

			List<MeshInstance> meshInstances = new ArrayList<>();
			if (meshName != null && !meshName.trim().isEmpty()) {
				Map<String, Object> targetMesh = null;
				int targetMeshIndex = -1;
				for (int i = 0; i < meshes.size(); i++) {
					Map<String, Object> m = meshes.get(i);
					if (m != null && meshName.equals(getString(m, "name", null))) {
						targetMesh = m;
						targetMeshIndex = i;
						System.out.println("  Found the mesh named " + meshName + " in the file");
						break;
					}
				}
				if (targetMesh == null) {
					System.out.println("<WWMesh.loadMeshFromFile: Named mesh does not exist in file");
					return;
				}
				float[] worldMat = createIdentityMatrix();
				int skinIndex = -1;
				int targetNodeIndex = -1;
				if (nodes != null) {
					for (int i = 0; i < nodes.size(); i++) {
						Map<String, Object> node = nodes.get(i);
						if (node != null && getInt(node, "mesh", -1) == targetMeshIndex) {
							worldMat = nodeWorldMatrices[i];
							skinIndex = getInt(node, "skin", -1);
							targetNodeIndex = i;
							break;
						}
					}
				}
				meshInstances.add(new MeshInstance(targetMesh, worldMat, skinIndex, targetNodeIndex));
			} else {
				System.out.println("  Combining " + meshInstances.size() + " mesh instance(s) in the glb file");
				collectAllMeshInstances(jsonRoot, meshes, meshInstances);
			}

			boolean hasAnyPrimitives = false;
			for (MeshInstance instance : meshInstances) {
				List<Map<String, Object>> prims = getList(instance.mesh, "primitives");
				if (prims != null && !prims.isEmpty()) {
					hasAnyPrimitives = true;
					break;
				}
			}
			if (!hasAnyPrimitives) {
				System.out.println("<WWMesh.loadMeshFromFile: Mesh has no primitives");
				return;
			}

			List<Map<String, Object>> accessors = getList(jsonRoot, "accessors");
			List<Map<String, Object>> bufferViews = getList(jsonRoot, "bufferViews");
			List<Map<String, Object>> materials = getList(jsonRoot, "materials");
			List<Map<String, Object>> textures = getList(jsonRoot, "textures");
			List<Map<String, Object>> images = getList(jsonRoot, "images");
			List<Map<String, Object>> samplers = getList(jsonRoot, "samplers");
			List<Map<String, Object>> skins = getList(jsonRoot, "skins");
			List<Map<String, Object>> animations = getList(jsonRoot, "animations");

			if (accessors == null || bufferViews == null) {
				System.out.println("<WWMesh.loadMeshFromFile: json doesnt have any accessors or bufferViews");
				return;
			}

			if (binBytes == null) {
				binBytes = loadGltfBuffers(resolvedFileUrl, jsonRoot, bufferViews);
			}
			if (binBytes == null) {
				System.out.println("<WWMesh.loadMeshFromFile: No binBytes");
				return;
			}

			ByteBuffer binBuffer = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN);

			LinkedHashMap<String, WWMeshAnimationData.AnimationClip> parsedClips =
					parseAnimations(animations, nodes != null ? nodes.size() : 0, accessors, bufferViews, binBuffer, binBytes.length);
			boolean hasGlbAnimations = !parsedClips.isEmpty() && nodes != null && !nodes.isEmpty();

			List<WWVector> allMeshPoints = new ArrayList<>();
			List<WWVector> allMeshNormals = new ArrayList<>();
			boolean anyMeshNormals = false;
			List<Float> allMeshUVs = new ArrayList<>();
			boolean anyMeshUVs = false;

			List<WWMeshAnimationData.SkinData> skinDataList = hasGlbAnimations ? new ArrayList<>() : null;
			Map<Integer, Integer> skinIndexMap = hasGlbAnimations ? new HashMap<>() : null;
			List<WWMeshAnimationData.PrimitiveBindData> primBindDataList = hasGlbAnimations ? new ArrayList<>() : null;
			@SuppressWarnings("unchecked")
			List<Integer>[] sideVertIndexLists = hasGlbAnimations ? new List[NSIDES] : null;
			List<Integer> allMeshVertIndices = hasGlbAnimations ? new ArrayList<>() : null;
			@SuppressWarnings("unchecked")
			List<Boolean>[] sideNormalFlipLists = hasGlbAnimations ? new List[NSIDES] : null;
			List<Boolean> allMeshNormalFlips = hasGlbAnimations ? new ArrayList<>() : null;
			boolean anyDoubleSidedAnimated = false;
			int totalUniqueVertices = 0;
			boolean anySkinnedPrimitive = false;

			float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
			float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
			float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;

			WWVector[][] newSideMeshPoints = new WWVector[NSIDES][];
			WWVector[][] newSideMeshNormals = new WWVector[NSIDES][];
			float[][] newSideTextureCoords = new float[NSIDES][];
			int validPrimCount = 0;

			for (MeshInstance instance : meshInstances) {
				float[] nodeWorldMatrix = instance.worldMatrix;
				float nodeDet = getDeterminant3x3(nodeWorldMatrix);
				boolean flipWindingFromDet = nodeDet < 0.0f;
				float[] nodeNormalMatrix = computeNormalMatrix3x3(nodeWorldMatrix);

				float[][] jointWorldMatrices = null;
				int skinDataIndex = -1;
				if (instance.skinIndex >= 0 && skins != null && instance.skinIndex < skins.size()) {
					Map<String, Object> skinMap = skins.get(instance.skinIndex);
					jointWorldMatrices = buildSkinJointWorldMatrices(skinMap, nodeWorldMatrices, accessors, bufferViews, binBuffer, binBytes.length);
					if (hasGlbAnimations && jointWorldMatrices != null) {
						Integer mappedIdx = skinIndexMap.get(instance.skinIndex);
						if (mappedIdx == null) {
							WWMeshAnimationData.SkinData skinData = buildSkinData(skinMap, accessors, bufferViews, binBuffer, binBytes.length);
							if (skinData != null) {
								skinDataIndex = skinDataList.size();
								skinDataList.add(skinData);
								skinIndexMap.put(instance.skinIndex, skinDataIndex);
							}
						} else {
							skinDataIndex = mappedIdx;
						}
					}
				}

				List<Map<String, Object>> primitives = getList(instance.mesh, "primitives");
				if (primitives == null || primitives.isEmpty()) {
					continue;
				}

				for (int primindex = 0; primindex < primitives.size(); primindex++) {
					Map<String, Object> primitive = primitives.get(primindex);
					System.out.println("Looking at primitive "+primindex + " of mesh "+instance.mesh.get("name")+":");
				if (primitive == null) {
					continue;
				}

				int mode = getInt(primitive, "mode", 4);
				if (mode != 4 && mode != 5 && mode != 6) {
					System.out.println("  mode " + mode + " is not a triangle primitive.  Skipping.");
					continue;
				}

				Map<String, Object> attributes = getMap(primitive, "attributes");
				if (attributes == null || !attributes.containsKey("POSITION")) {
					System.out.println("  attributes not have POSITION attribute.  Skipping.");
					continue;
				}

				int positionAccessorIndex = getInt(attributes, "POSITION", -1);
				if (positionAccessorIndex < 0 || positionAccessorIndex >= accessors.size()) {
					System.out.println("  invalid POSITION accessor index.  Skipping.");
					continue;
				}

				Map<String, Object> accessor = accessors.get(positionAccessorIndex);
				int bufferViewIndex = getInt(accessor, "bufferView", 0);
				int accessorByteOffset = getInt(accessor, "byteOffset", 0);
				int componentType = getInt(accessor, "componentType", 5126); // 5126 = FLOAT
				int count = getInt(accessor, "count", 0);
				String type = getString(accessor, "type", "VEC3");

				if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.size() || count <= 0) {
					System.out.println("  invalid bufferViewIndex or vertex count <= 0.  Skipping.");
					continue;
				}

				Map<String, Object> bufferView = bufferViews.get(bufferViewIndex);
				int bufferViewByteOffset = getInt(bufferView, "byteOffset", 0);
				int byteStride = getInt(bufferView, "byteStride", 0);

				int numComponents = "VEC2".equals(type) ? 2 : ("VEC4".equals(type) ? 4 : 3);
				int componentSize = (componentType == 5120 || componentType == 5121) ? 1 : ((componentType == 5122 || componentType == 5123) ? 2 : 4);
				int elementByteSize = numComponents * componentSize;
				int stride = (byteStride > 0) ? byteStride : elementByteSize;
				int startOffset = bufferViewByteOffset + accessorByteOffset;

				System.out.println("  vertex count = " + count);

				int[] jointIndices = null;
				float[] jointWeights = null;
				if (jointWorldMatrices != null && jointWorldMatrices.length > 0
						&& attributes.containsKey("JOINTS_0") && attributes.containsKey("WEIGHTS_0")) {
					jointIndices = readJointIndices(attributes, count, accessors, bufferViews, binBuffer, binBytes.length);
					jointWeights = readJointWeights(attributes, count, accessors, bufferViews, binBuffer, binBytes.length);
				}
				boolean useSkinning = jointWorldMatrices != null && jointIndices != null && jointWeights != null;
				if (useSkinning) {
					anySkinnedPrimitive = true;
				}

				float[] rawNormals = readNormals(attributes, count, accessors, bufferViews, binBuffer, binBytes.length);
				WWVector[] vertexNormals = (rawNormals != null) ? new WWVector[count] : null;
				if (forceTriangles) {
					vertexNormals = null;
				}
				WWVector[] vertices = new WWVector[count];
				float[] bindPositions = hasGlbAnimations ? new float[count * 3] : null;
				int primVertexOffset = totalUniqueVertices;
				float[] blendedSkinMat3 = (useSkinning && rawNormals != null) ? new float[9] : null;
				float[] normalOut3 = (rawNormals != null) ? new float[3] : null;

				for (int i = 0; i < count; i++) {
					int pos = startOffset + i * stride;
					if (pos < 0 || pos + elementByteSize > binBytes.length) {
						break;
					}
					binBuffer.position(pos);
					float vx = 0, vy = 0, vz = 0;
					if (componentType == 5126) { // FLOAT
						vx = binBuffer.getFloat();
						vy = binBuffer.getFloat();
						if (numComponents >= 3) {
							vz = binBuffer.getFloat();
						}
					} else if (componentType == 5122) { // SHORT
						vx = binBuffer.getShort();
						vy = binBuffer.getShort();
						if (numComponents >= 3) {
							vz = binBuffer.getShort();
						}
					} else if (componentType == 5123) { // UNSIGNED_SHORT
						vx = binBuffer.getShort() & 0xFFFF;
						vy = binBuffer.getShort() & 0xFFFF;
						if (numComponents >= 3) {
							vz = binBuffer.getShort() & 0xFFFF;
						}
					} else if (componentType == 5120) { // BYTE
						vx = binBuffer.get();
						vy = binBuffer.get();
						if (numComponents >= 3) {
							vz = binBuffer.get();
						}
					} else if (componentType == 5121) { // UNSIGNED_BYTE
						vx = binBuffer.get() & 0xFF;
						vy = binBuffer.get() & 0xFF;
						if (numComponents >= 3) {
							vz = binBuffer.get() & 0xFF;
						}
					}
					if (bindPositions != null) {
						bindPositions[i * 3] = vx;
						bindPositions[i * 3 + 1] = vy;
						bindPositions[i * 3 + 2] = vz;
					}

					// Transform by skin joints (if skinned) or node world matrix in glTF space,
					// then convert to MyWorld space (+X right, +Y away, +Z up)
					float gx, gy, gz;
					boolean usedSkinForVertex = false;
					if (useSkinning) {
						float sx = 0.0f, sy = 0.0f, sz = 0.0f, totalW = 0.0f;
						if (blendedSkinMat3 != null) {
							for (int m = 0; m < 9; m++) {
								blendedSkinMat3[m] = 0.0f;
							}
						}
						int base = i * 4;
						for (int k = 0; k < 4; k++) {
							float w = jointWeights[base + k];
							int jIdx = jointIndices[base + k];
							if (w > 0.0f && jIdx >= 0 && jIdx < jointWorldMatrices.length) {
								float[] jm = jointWorldMatrices[jIdx];
								float jx = jm[0] * vx + jm[4] * vy + jm[8] * vz + jm[12];
								float jy = jm[1] * vx + jm[5] * vy + jm[9] * vz + jm[13];
								float jz = jm[2] * vx + jm[6] * vy + jm[10] * vz + jm[14];
								float jw = jm[3] * vx + jm[7] * vy + jm[11] * vz + jm[15];
								if (jw != 1.0f && jw != 0.0f) {
									jx /= jw;
									jy /= jw;
									jz /= jw;
								}
								sx += w * jx;
								sy += w * jy;
								sz += w * jz;
								totalW += w;
								if (blendedSkinMat3 != null) {
									blendedSkinMat3[0] += w * jm[0];
									blendedSkinMat3[1] += w * jm[1];
									blendedSkinMat3[2] += w * jm[2];
									blendedSkinMat3[3] += w * jm[4];
									blendedSkinMat3[4] += w * jm[5];
									blendedSkinMat3[5] += w * jm[6];
									blendedSkinMat3[6] += w * jm[8];
									blendedSkinMat3[7] += w * jm[9];
									blendedSkinMat3[8] += w * jm[10];
								}
							}
						}
						if (totalW > 0.0f) {
							gx = sx / totalW;
							gy = sy / totalW;
							gz = sz / totalW;
							usedSkinForVertex = true;
						} else {
							float[] tv = transformPoint(nodeWorldMatrix, vx, vy, vz);
							gx = tv[0];
							gy = tv[1];
							gz = tv[2];
						}
					} else {
						float[] tv = transformPoint(nodeWorldMatrix, vx, vy, vz);
						gx = tv[0];
						gy = tv[1];
						gz = tv[2];
					}
					float wx = gx;
					float wy = -gz;
					float wz = gy;

					vertices[i] = new WWVector(wx, wy, wz);

					if (vertexNormals != null) {
						int nBase = i * 3;
						float nx = rawNormals[nBase];
						float ny = rawNormals[nBase + 1];
						float nz = rawNormals[nBase + 2];
						if (usedSkinForVertex && blendedSkinMat3 != null) {
							transformNormalByLinear3x3(blendedSkinMat3, nx, ny, nz, normalOut3);
						} else if (nodeNormalMatrix != null) {
							transformNormalByMatrix3x3(nodeNormalMatrix, nx, ny, nz, normalOut3);
						} else {
							normalOut3[0] = nodeWorldMatrix[0] * nx + nodeWorldMatrix[4] * ny + nodeWorldMatrix[8] * nz;
							normalOut3[1] = nodeWorldMatrix[1] * nx + nodeWorldMatrix[5] * ny + nodeWorldMatrix[9] * nz;
							normalOut3[2] = nodeWorldMatrix[2] * nx + nodeWorldMatrix[6] * ny + nodeWorldMatrix[10] * nz;
						}
						float wnx = normalOut3[0];
						float wny = -normalOut3[2];
						float wnz = normalOut3[1];
						float nLen = (float) Math.sqrt(wnx * wnx + wny * wny + wnz * wnz);
						if (nLen > 1e-6f && !isInvalidFloat(nLen)) {
							vertexNormals[i] = new WWVector(wnx / nLen, wny / nLen, wnz / nLen);
						} else {
							vertexNormals[i] = new WWVector(0.0f, 0.0f, 0.0f);
						}
					}

					if (wx < minX) minX = wx;
					if (wx > maxX) maxX = wx;
					if (wy < minY) minY = wy;
					if (wy > maxY) maxY = wy;
					if (wz < minZ) minZ = wz;
					if (wz > maxZ) maxZ = wz;
				}

				int materialIndex = getInt(primitive, "material", -1);
				Map<String, Object> material = (materials != null && materialIndex >= 0 && materialIndex < materials.size()) ? materials.get(materialIndex) : null;
				boolean doubleSided = material != null && Boolean.TRUE.equals(material.get("doubleSided"));
				if (forceSingleSided) {
					doubleSided = false;
				}
				Map<String, Object> pbr = (material != null) ? getMap(material, "pbrMetallicRoughness") : null;
				Map<String, Object> baseColorTextureInfo = (pbr != null) ? getMap(pbr, "baseColorTexture") : null;
				int texCoordSet = (baseColorTextureInfo != null) ? getInt(baseColorTextureInfo, "texCoord", 0) : 0;

				float[] texCoords = readTexCoords(attributes, texCoordSet, count, accessors, bufferViews, binBuffer, binBytes.length);

				int[] rawIndices;
				int indicesAccessorIndex = getInt(primitive, "indices", -1);
				if (indicesAccessorIndex >= 0 && indicesAccessorIndex < accessors.size()) {
					Map<String, Object> indicesAccessor = accessors.get(indicesAccessorIndex);
					int indicesBufferViewIndex = getInt(indicesAccessor, "bufferView", 0);
					int indicesAccessorByteOffset = getInt(indicesAccessor, "byteOffset", 0);
					int indicesComponentType = getInt(indicesAccessor, "componentType", 5123); // 5123 = UNSIGNED_SHORT default
					int indicesCount = getInt(indicesAccessor, "count", 0);

					if (indicesBufferViewIndex >= 0 && indicesBufferViewIndex < bufferViews.size() && indicesCount > 0) {
						Map<String, Object> indicesBufferView = bufferViews.get(indicesBufferViewIndex);
						int indicesBufferViewByteOffset = getInt(indicesBufferView, "byteOffset", 0);
						int indicesByteStride = getInt(indicesBufferView, "byteStride", 0);

						int indicesComponentSize = (indicesComponentType == 5121) ? 1 : ((indicesComponentType == 5125) ? 4 : 2);
						int indicesStride = (indicesByteStride > 0) ? indicesByteStride : indicesComponentSize;
						int indicesStartOffset = indicesBufferViewByteOffset + indicesAccessorByteOffset;

						int maxRead = 0;
						int[] tempIndices = new int[indicesCount];
						for (int i = 0; i < indicesCount; i++) {
							int pos = indicesStartOffset + i * indicesStride;
							if (pos < 0 || pos + indicesComponentSize > binBytes.length) {
								break;
							}
							binBuffer.position(pos);
							int indexVal;
							if (indicesComponentType == 5121) { // UNSIGNED_BYTE
								indexVal = binBuffer.get() & 0xFF;
							} else if (indicesComponentType == 5125) { // UNSIGNED_INT
								indexVal = binBuffer.getInt();
							} else { // 5122 or 5123 (SHORT or UNSIGNED_SHORT)
								indexVal = binBuffer.getShort() & 0xFFFF;
							}
							tempIndices[maxRead++] = indexVal;
						}
						if (maxRead == indicesCount) {
							rawIndices = tempIndices;
						} else {
							rawIndices = new int[maxRead];
							System.arraycopy(tempIndices, 0, rawIndices, 0, maxRead);
						}
					} else {
						rawIndices = sequentialIndices(vertices.length);
					}
				} else {
					rawIndices = sequentialIndices(vertices.length);
				}

				List<WWVector> singleSidedTris = new ArrayList<>();
				List<WWVector> singleSidedNormals = (vertexNormals != null) ? new ArrayList<>() : null;
				List<Float> singleSidedUVs = (texCoords != null) ? new ArrayList<>() : null;
				List<Integer> singleSidedVertIndices = hasGlbAnimations ? new ArrayList<>() : null;
				int trailingIndexStart = rawIndices.length;
				if (mode == 4) { // TRIANGLES
					int i = 0;
					for (; i + 2 < rawIndices.length; i += 3) {
						addTriangle(singleSidedTris, vertices, singleSidedNormals, vertexNormals, singleSidedUVs, texCoords, singleSidedVertIndices, primVertexOffset, rawIndices[i], rawIndices[i + 1], rawIndices[i + 2], flipWindingFromDet);
					}
					trailingIndexStart = i;
				} else if (mode == 5) { // TRIANGLE_STRIP
					for (int i = 0; i + 2 < rawIndices.length; i++) {
						int a = rawIndices[i];
						int b = rawIndices[i + 1];
						int c = rawIndices[i + 2];
						if (a == b || b == c || a == c) {
							continue;
						}
						if ((i & 1) == 0) {
							addTriangle(singleSidedTris, vertices, singleSidedNormals, vertexNormals, singleSidedUVs, texCoords, singleSidedVertIndices, primVertexOffset, a, b, c, flipWindingFromDet);
						} else {
							addTriangle(singleSidedTris, vertices, singleSidedNormals, vertexNormals, singleSidedUVs, texCoords, singleSidedVertIndices, primVertexOffset, b, a, c, flipWindingFromDet);
						}
					}
				} else { // mode == 6, TRIANGLE_FAN
					if (rawIndices.length >= 3) {
						int root = rawIndices[0];
						for (int i = 1; i + 1 < rawIndices.length; i++) {
							int b = rawIndices[i];
							int c = rawIndices[i + 1];
							if (root == b || b == c || root == c) {
								continue;
							}
							addTriangle(singleSidedTris, vertices, singleSidedNormals, vertexNormals, singleSidedUVs, texCoords, singleSidedVertIndices, primVertexOffset, root, b, c, flipWindingFromDet);
						}
					}
				}

				List<WWVector> primMeshPoints;
				List<WWVector> primNormals = null;
				List<Float> primUVs = null;
				List<Integer> primVertIndices = null;
				List<Boolean> primNormalFlips = null;
				if (doubleSided) {
					primMeshPoints = new ArrayList<>(singleSidedTris.size() * 2 + 2);
					if (singleSidedNormals != null) {
						primNormals = new ArrayList<>(singleSidedNormals.size() * 2 + 2);
					}
					if (singleSidedUVs != null) {
						primUVs = new ArrayList<>(singleSidedUVs.size() * 2 + 4);
					}
					if (singleSidedVertIndices != null) {
						primVertIndices = new ArrayList<>(singleSidedVertIndices.size() * 2 + 2);
						primNormalFlips = new ArrayList<>(singleSidedVertIndices.size() * 2 + 2);
						anyDoubleSidedAnimated = true;
					}
					for (int t = 0; t + 2 < singleSidedTris.size(); t += 3) {
						WWVector p0 = singleSidedTris.get(t);
						WWVector p1 = singleSidedTris.get(t + 1);
						WWVector p2 = singleSidedTris.get(t + 2);
						primMeshPoints.add(p0);
						primMeshPoints.add(p1);
						primMeshPoints.add(p2);
						primMeshPoints.add(p0);
						primMeshPoints.add(p2);
						primMeshPoints.add(p1);
						if (primNormals != null) {
							WWVector n0 = singleSidedNormals.get(t);
							WWVector n1 = singleSidedNormals.get(t + 1);
							WWVector n2 = singleSidedNormals.get(t + 2);
							primNormals.add(n0);
							primNormals.add(n1);
							primNormals.add(n2);
							primNormals.add(negateNormal(n0));
							primNormals.add(negateNormal(n2));
							primNormals.add(negateNormal(n1));
						}
						if (primVertIndices != null) {
							int vi0 = singleSidedVertIndices.get(t);
							int vi1 = singleSidedVertIndices.get(t + 1);
							int vi2 = singleSidedVertIndices.get(t + 2);
							primVertIndices.add(vi0);
							primVertIndices.add(vi1);
							primVertIndices.add(vi2);
							primVertIndices.add(vi0);
							primVertIndices.add(vi2);
							primVertIndices.add(vi1);
							primNormalFlips.add(Boolean.FALSE);
							primNormalFlips.add(Boolean.FALSE);
							primNormalFlips.add(Boolean.FALSE);
							primNormalFlips.add(Boolean.TRUE);
							primNormalFlips.add(Boolean.TRUE);
							primNormalFlips.add(Boolean.TRUE);
						}
						if (primUVs != null) {
							int uvBase = t * 2;
							float u0 = singleSidedUVs.get(uvBase);
							float v0 = singleSidedUVs.get(uvBase + 1);
							float u1 = singleSidedUVs.get(uvBase + 2);
							float v1 = singleSidedUVs.get(uvBase + 3);
							float u2 = singleSidedUVs.get(uvBase + 4);
							float v2 = singleSidedUVs.get(uvBase + 5);
							primUVs.add(u0); primUVs.add(v0);
							primUVs.add(u1); primUVs.add(v1);
							primUVs.add(u2); primUVs.add(v2);
							primUVs.add(u0); primUVs.add(v0);
							primUVs.add(u2); primUVs.add(v2);
							primUVs.add(u1); primUVs.add(v1);
						}
					}
				} else {
					primMeshPoints = singleSidedTris;
					primNormals = singleSidedNormals;
					primUVs = singleSidedUVs;
					primVertIndices = singleSidedVertIndices;
					if (singleSidedVertIndices != null) {
						primNormalFlips = new ArrayList<>(singleSidedVertIndices.size());
						for (int k = 0; k < singleSidedVertIndices.size(); k++) {
							primNormalFlips.add(Boolean.FALSE);
						}
					}
				}
				if (mode == 4) {
					for (int i = trailingIndexStart; i < rawIndices.length; i++) {
						int idx = rawIndices[i];
						if (idx >= 0 && idx < vertices.length && vertices[idx] != null) {
							primMeshPoints.add(vertices[idx]);
							if (primVertIndices != null) {
								primVertIndices.add(primVertexOffset + idx);
								primNormalFlips.add(Boolean.FALSE);
							}
						} else {
							primMeshPoints.add(new WWVector());
							if (primVertIndices != null) {
								primVertIndices.add(-1);
								primNormalFlips.add(Boolean.FALSE);
							}
						}
						if (primNormals != null) {
							addNormal(primNormals, vertexNormals, idx);
						}
						if (primUVs != null) {
							if (idx >= 0 && idx * 2 + 1 < texCoords.length) {
								primUVs.add(texCoords[idx * 2]);
								primUVs.add(texCoords[idx * 2 + 1]);
							} else {
								primUVs.add(0.0f);
								primUVs.add(0.0f);
							}
						}
					}
				}

				if (hasGlbAnimations) {
					primBindDataList.add(new WWMeshAnimationData.PrimitiveBindData(
							instance.nodeIndex,
							useSkinning ? skinDataIndex : -1,
							primVertexOffset,
							count,
							bindPositions,
							rawNormals,
							useSkinning ? jointIndices : null,
							useSkinning ? jointWeights : null));
					totalUniqueVertices += count;
				}

				int side = (validPrimCount < 14) ? (SIDE_TOP + validPrimCount) : SIDE_CUTOUT2;
				int prevSidePointCount = (newSideMeshPoints[side] != null) ? newSideMeshPoints[side].length : 0;
				if (validPrimCount < 14) {
					newSideMeshPoints[side] = primMeshPoints.toArray(new WWVector[0]);
				} else {
					WWVector[] existing = newSideMeshPoints[side];
					if (existing != null && existing.length > 0) {
						WWVector[] merged = new WWVector[existing.length + primMeshPoints.size()];
						System.arraycopy(existing, 0, merged, 0, existing.length);
						for (int k = 0; k < primMeshPoints.size(); k++) {
							merged[existing.length + k] = primMeshPoints.get(k);
						}
						newSideMeshPoints[side] = merged;
					} else {
						newSideMeshPoints[side] = primMeshPoints.toArray(new WWVector[0]);
					}
				}
				allMeshPoints.addAll(primMeshPoints);

				if (primNormals != null) {
					anyMeshNormals = true;
					WWVector[] primNormalArray = primNormals.toArray(new WWVector[0]);
					if (validPrimCount < 14) {
						newSideMeshNormals[side] = primNormalArray;
					} else {
						WWVector[] existingNormals = newSideMeshNormals[side];
						if (existingNormals != null || prevSidePointCount > 0) {
							int prefixLen = (existingNormals != null) ? existingNormals.length : prevSidePointCount;
							WWVector[] mergedNormals = new WWVector[prefixLen + primNormalArray.length];
							if (existingNormals != null) {
								System.arraycopy(existingNormals, 0, mergedNormals, 0, existingNormals.length);
							}
							System.arraycopy(primNormalArray, 0, mergedNormals, prefixLen, primNormalArray.length);
							newSideMeshNormals[side] = mergedNormals;
						} else {
							newSideMeshNormals[side] = primNormalArray;
						}
					}
					allMeshNormals.addAll(primNormals);
				} else {
					if (validPrimCount >= 14 && newSideMeshNormals[side] != null) {
						WWVector[] existingNormals = newSideMeshNormals[side];
						WWVector[] extended = new WWVector[existingNormals.length + primMeshPoints.size()];
						System.arraycopy(existingNormals, 0, extended, 0, existingNormals.length);
						newSideMeshNormals[side] = extended;
					}
					addFaceNormalsFallback(allMeshNormals, primMeshPoints);
				}

				if (hasGlbAnimations && primVertIndices != null) {
					if (validPrimCount < 14 || sideVertIndexLists[side] == null) {
						sideVertIndexLists[side] = new ArrayList<>(primVertIndices);
						sideNormalFlipLists[side] = new ArrayList<>(primNormalFlips);
					} else {
						sideVertIndexLists[side].addAll(primVertIndices);
						sideNormalFlipLists[side].addAll(primNormalFlips);
					}
					allMeshVertIndices.addAll(primVertIndices);
					allMeshNormalFlips.addAll(primNormalFlips);
				}

				if (primUVs != null) {
					anyMeshUVs = true;
					float[] primUVArray = toFloatArray(primUVs);
					if (validPrimCount < 14) {
						newSideTextureCoords[side] = primUVArray;
					} else {
						float[] existingUVs = newSideTextureCoords[side];
						int expectedPrevLen = prevSidePointCount * 2;
						if (existingUVs != null || prevSidePointCount > 0) {
							int prefixLen = (existingUVs != null) ? existingUVs.length : expectedPrevLen;
							float[] mergedUVs = new float[prefixLen + primUVArray.length];
							if (existingUVs != null) {
								System.arraycopy(existingUVs, 0, mergedUVs, 0, existingUVs.length);
							}
							System.arraycopy(primUVArray, 0, mergedUVs, prefixLen, primUVArray.length);
							newSideTextureCoords[side] = mergedUVs;
						} else {
							newSideTextureCoords[side] = primUVArray;
						}
					}
					allMeshUVs.addAll(primUVs);
				} else {
					if (validPrimCount >= 14 && newSideTextureCoords[side] != null) {
						float[] existingUVs = newSideTextureCoords[side];
						newSideTextureCoords[side] = new float[existingUVs.length + primMeshPoints.size() * 2];
						System.arraycopy(existingUVs, 0, newSideTextureCoords[side], 0, existingUVs.length);
					}
					for (int k = 0; k < primMeshPoints.size() * 2; k++) {
						allMeshUVs.add(0.0f);
					}
				}

				if (validPrimCount < 14 && material != null) {
					List<Object> baseColorFactor = null;
					if (pbr != null) {
						baseColorFactor = getObjectList(pbr, "baseColorFactor");
					}
					if (baseColorFactor == null) {
						baseColorFactor = getObjectList(material, "baseColorFactor");
					}
					if (baseColorFactor != null && baseColorFactor.size() >= 3) {
						float r = linearToSrgb(((Number) baseColorFactor.get(0)).floatValue());
						float g = linearToSrgb(((Number) baseColorFactor.get(1)).floatValue());
						float b = linearToSrgb(((Number) baseColorFactor.get(2)).floatValue());
						setColor(side, new WWColor(r, g, b));
						String alphaMode = getString(material, "alphaMode", null);
						if ("BLEND".equalsIgnoreCase(alphaMode) && baseColorFactor.size() >= 4) {
							float alpha = ((Number) baseColorFactor.get(3)).floatValue();
							setTransparency(side, 1.0f - alpha);
						} else {
							setTransparency(side, 0.0f);
						}
					} else {
						String alphaMode = getString(material, "alphaMode", null);
						if ("OPAQUE".equalsIgnoreCase(alphaMode)) {
							setTransparency(side, 0.0f);
						}
					}

					if (baseColorTextureInfo != null) {
						int textureIndex = getInt(baseColorTextureInfo, "index", -1);
						WWTexture glbTexture = extractGLBTexture(resolvedFileUrl, textureIndex, textures, images, samplers, bufferViews, binBytes);
						if (glbTexture != null) {
							setTexture(side, glbTexture);
						}
					}

					Object roughnessObj = null;
					if (pbr != null) {
						roughnessObj = pbr.get("roughnessFactor");
					}
					if (roughnessObj == null) {
						roughnessObj = material.get("roughnessFactor");
					}
					if (roughnessObj instanceof Number) {
						float roughness = ((Number) roughnessObj).floatValue();
						setShininess(side, 1.0f - roughness);
					}

					List<Object> emissiveFactor = getObjectList(material, "emissiveFactor");
					if (emissiveFactor != null && emissiveFactor.size() >= 3) {
						float er = ((Number) emissiveFactor.get(0)).floatValue();
						float eg = ((Number) emissiveFactor.get(1)).floatValue();
						float eb = ((Number) emissiveFactor.get(2)).floatValue();
						if (er > 0.0f || eg > 0.0f || eb > 0.0f) {
							setFullBright(side, true);
						}
					}
				}

					validPrimCount++;
				}
			}

			// Center all mesh points and then set the size of the WWMesh to extend around all points.
			if (!allMeshPoints.isEmpty()) {
				float centerX = (minX + maxX) / 2.0f;
				float centerY = (minY + maxY) / 2.0f;
				float centerZ = (minZ + maxZ) / 2.0f;

				Set<WWVector> uniquePoints = Collections.newSetFromMap(new IdentityHashMap<>());
				uniquePoints.addAll(allMeshPoints);

				for (WWVector pt : uniquePoints) {
					if (pt != null) {
						pt.x -= centerX;
						pt.y -= centerY;
						pt.z -= centerZ;
					}
				}

				WWMeshAnimationData newAnimationData = null;
				if (hasGlbAnimations) {
					WWMeshAnimationData.NodeData[] nodeDataArray = buildNodeDataArray(nodes);
					int[] topoOrder = buildTopoOrder(nodeDataArray);
					WWMeshAnimationData.SkinData[] skinDataArray = skinDataList.toArray(new WWMeshAnimationData.SkinData[0]);
					WWMeshAnimationData.PrimitiveBindData[] primDataArray = primBindDataList.toArray(new WWMeshAnimationData.PrimitiveBindData[0]);
					int[][] sideVertexMap = new int[NSIDES][];
					for (int s = 0; s < NSIDES; s++) {
						if (sideVertIndexLists[s] != null) {
							sideVertexMap[s] = toIntArray(sideVertIndexLists[s]);
						}
					}
					int[] meshVertexMap = toIntArray(allMeshVertIndices);

					boolean[][] sideNormalFlip = null;
					boolean[] meshNormalFlip = null;
					if (anyDoubleSidedAnimated) {
						sideNormalFlip = new boolean[NSIDES][];
						for (int s = 0; s < NSIDES; s++) {
							List<Boolean> flips = sideNormalFlipLists[s];
							if (flips != null && flips.contains(Boolean.TRUE)) {
								sideNormalFlip[s] = toBooleanArray(flips);
							}
						}
						meshNormalFlip = toBooleanArray(allMeshNormalFlips);
					}

					boolean canUseRigidFastPath = meshInstances.size() == 1
							&& !anySkinnedPrimitive
							&& meshInstances.get(0).nodeIndex >= 0
							&& meshInstances.get(0).nodeIndex < nodeWorldMatrices.length;
					int rigidNodeIndex = canUseRigidFastPath ? meshInstances.get(0).nodeIndex : -1;
					float[] rigidRestWorld = canUseRigidFastPath ? nodeWorldMatrices[rigidNodeIndex] : null;

					newAnimationData = new WWMeshAnimationData(
							nodeDataArray, topoOrder, skinDataArray, primDataArray, totalUniqueVertices,
							sideVertexMap, meshVertexMap,
							sideNormalFlip, meshNormalFlip,
							centerX, centerY, centerZ,
							canUseRigidFastPath, rigidNodeIndex, rigidRestWorld,
							parsedClips);
				}

				WWVector[] newMeshPoints = allMeshPoints.toArray(new WWVector[0]);
				WWVector[] newMeshNormals = anyMeshNormals ? allMeshNormals.toArray(new WWVector[0]) : null;
				float[] newMeshTextureCoords = anyMeshUVs ? toFloatArray(allMeshUVs) : null;

				stopAnimation();
				synchronized (this) {
					this.animationData = newAnimationData;
					this.sideMeshPoints = newSideMeshPoints;
					this.sideMeshNormals = anyMeshNormals ? newSideMeshNormals : null;
					this.sideTextureCoords = newSideTextureCoords;
					this.meshTextureCoords = newMeshTextureCoords;
					this.meshNormals = newMeshNormals;
					this.meshPoints = newMeshPoints;
					if (maxX >= minX && maxY >= minY && maxZ >= minZ) {
						size.x = maxX - minX;
						size.y = maxY - minY;
						size.z = maxZ - minZ;
						calculateExtents();
						invalidateEdgePoints();
					}
					initSizeBaseline();
				}
				updateRendering();
			}

		} catch (Exception e) {
			e.printStackTrace();
		}
		System.out.println("<WWMesh.loadMeshFromFile");
	}

	private static boolean hasFileExtension(String path) {
		if (path == null) {
			return false;
		}
		String clean = path;
		int queryIdx = clean.indexOf('?');
		if (queryIdx >= 0) {
			clean = clean.substring(0, queryIdx);
		}
		int hashIdx = clean.indexOf('#');
		if (hashIdx >= 0) {
			clean = clean.substring(0, hashIdx);
		}
		int lastSep = Math.max(clean.lastIndexOf('/'), clean.lastIndexOf('\\'));
		return clean.lastIndexOf('.') > lastSep;
	}

	private static InputStream openResourceStream(String path) {
		if (path == null || path.trim().isEmpty()) {
			return null;
		}
		InputStream is = null;
		try {
			if (ClientModel.getClientModel() != null) {
				is = ClientModel.getClientModel().loadFile(path, false);
			}
			if (is == null) {
				File file = new File(path);
				if (file.exists()) {
					is = new FileInputStream(file);
				}
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		return is;
	}

	private static byte[] readAllBytes(InputStream is) throws IOException {
		try (InputStream in = is; ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
			byte[] buffer = new byte[8192];
			int bytesRead;
			while ((bytesRead = in.read(buffer)) != -1) {
				baos.write(buffer, 0, bytesRead);
			}
			return baos.toByteArray();
		}
	}

	private static String decodeUriPath(String uri) {
		if (uri == null || uri.indexOf('%') < 0) {
			return uri;
		}
		try {
			return URLDecoder.decode(uri.replace("+", "%2B"), StandardCharsets.UTF_8.name());
		} catch (Exception e) {
			return uri;
		}
	}

	private static String resolveRelativeUri(String baseUrl, String uri) {
		if (uri == null || uri.isEmpty()) {
			return uri;
		}
		String lowerUri = uri.toLowerCase(Locale.ROOT);
		if (lowerUri.startsWith("data:") || lowerUri.startsWith("http://") || lowerUri.startsWith("https://")
				|| lowerUri.startsWith("file://") || uri.startsWith("/") || uri.startsWith("\\")
				|| (uri.length() >= 3 && Character.isLetter(uri.charAt(0)) && uri.charAt(1) == ':'
				&& (uri.charAt(2) == '/' || uri.charAt(2) == '\\'))) {
			return uri;
		}
		if (baseUrl == null || baseUrl.isEmpty()) {
			return decodeUriPath(uri);
		}
		String lowerBase = baseUrl.toLowerCase(Locale.ROOT);
		if (lowerBase.startsWith("http://") || lowerBase.startsWith("https://")) {
			try {
				return URI.create(baseUrl).resolve(uri).toString();
			} catch (Exception e) {
				// Fall through to simple parent-prefix resolution
			}
		}

		boolean hasFilePrefix = lowerBase.startsWith("file://");
		String cleanBase = hasFilePrefix ? baseUrl.substring(7) : baseUrl;
		int queryIdx = cleanBase.indexOf('?');
		if (queryIdx >= 0) {
			cleanBase = cleanBase.substring(0, queryIdx);
		}
		int hashIdx = cleanBase.indexOf('#');
		if (hashIdx >= 0) {
			cleanBase = cleanBase.substring(0, hashIdx);
		}
		int lastSep = Math.max(cleanBase.lastIndexOf('/'), cleanBase.lastIndexOf('\\'));
		String sep = (lastSep >= 0) ? String.valueOf(cleanBase.charAt(lastSep)) : "/";
		String parent = (lastSep >= 0) ? cleanBase.substring(0, lastSep + 1) : "";
		String combined = parent + decodeUriPath(uri);

		if (lowerBase.startsWith("http://") || lowerBase.startsWith("https://")) {
			return combined;
		}

		// Normalize "." and ".." segments without touching filesystem/assets
		boolean absolute = combined.startsWith("/") || combined.startsWith("\\");
		String normalizedSlashes = combined.replace('\\', '/');
		String[] parts = normalizedSlashes.split("/");
		List<String> resolved = new ArrayList<>();
		for (String part : parts) {
			if (part.isEmpty() || ".".equals(part)) {
				continue;
			}
			if ("..".equals(part)) {
				if (!resolved.isEmpty() && !"..".equals(resolved.get(resolved.size() - 1))) {
					resolved.remove(resolved.size() - 1);
				} else if (!absolute) {
					resolved.add(part);
				}
			} else {
				resolved.add(part);
			}
		}
		StringBuilder sb = new StringBuilder();
		if (hasFilePrefix) {
			sb.append("file://");
		}
		if (absolute) {
			sb.append(sep);
		}
		for (int i = 0; i < resolved.size(); i++) {
			if (i > 0) {
				sb.append(sep);
			}
			sb.append(resolved.get(i));
		}
		return sb.toString();
	}

	private static byte[] decodeDataUri(String uri) {
		if (uri == null || !uri.startsWith("data:")) {
			return null;
		}
		int commaIdx = uri.indexOf(',');
		if (commaIdx <= 0) {
			return null;
		}
		String meta = uri.substring(5, commaIdx);
		if (meta.contains(";base64")) {
			return Base64.getMimeDecoder().decode(uri.substring(commaIdx + 1));
		}
		return null;
	}

	private static byte[] loadGltfBuffers(String fileUrl, Map<String, Object> jsonRoot,
										  List<Map<String, Object>> bufferViews) {
		List<Map<String, Object>> buffers = getList(jsonRoot, "buffers");
		if (buffers == null || buffers.isEmpty()) {
			return null;
		}
		List<byte[]> loadedBuffers = new ArrayList<>(buffers.size());
		int totalLength = 0;
		for (int i = 0; i < buffers.size(); i++) {
			Map<String, Object> bufObj = buffers.get(i);
			String uri = (bufObj != null) ? getString(bufObj, "uri", null) : null;
			if (uri == null || uri.isEmpty()) {
				System.out.println("  buffer[" + i + "] has no URI");
				return null;
			}
			byte[] data;
			if (uri.startsWith("data:")) {
				try {
					data = decodeDataUri(uri);
				} catch (IllegalArgumentException e) {
					System.out.println("  buffer[" + i + "] invalid base64 data URI: " + e.getMessage());
					return null;
				}
			} else {
				String resolvedUri = resolveRelativeUri(fileUrl, uri);
				InputStream bufIs = openResourceStream(resolvedUri);
				if (bufIs != null) {
					try {
						data = readAllBytes(bufIs);
					} catch (IOException e) {
						e.printStackTrace();
						return null;
					}
				} else {
					System.out.println("  buffer[" + i + "] failed to load: " + resolvedUri);
					return null;
				}
			}
			if (data == null) {
				System.out.println("  buffer[" + i + "] could not be decoded");
				return null;
			}
			loadedBuffers.add(data);
			totalLength += data.length;
		}

		if (loadedBuffers.size() == 1) {
			return loadedBuffers.get(0);
		}

		byte[] combined = new byte[totalLength];
		int[] bufferOffsets = new int[loadedBuffers.size()];
		int offset = 0;
		for (int i = 0; i < loadedBuffers.size(); i++) {
			byte[] data = loadedBuffers.get(i);
			bufferOffsets[i] = offset;
			System.arraycopy(data, 0, combined, offset, data.length);
			offset += data.length;
		}

		for (Map<String, Object> bv : bufferViews) {
			if (bv == null) {
				continue;
			}
			int bufferIndex = getInt(bv, "buffer", 0);
			if (bufferIndex >= 0 && bufferIndex < bufferOffsets.length) {
				int existingOffset = getInt(bv, "byteOffset", 0);
				bv.put("byteOffset", existingOffset + bufferOffsets[bufferIndex]);
			}
		}
		return combined;
	}

	private static float linearToSrgb(float c) {
		if (c <= 0.0f) {
			return 0.0f;
		}
		if (c >= 1.0f) {
			return 1.0f;
		}
		if (c <= 0.0031308f) {
			return c * 12.92f;
		}
		return (float) (1.055 * Math.pow(c, 1.0 / 2.4) - 0.055);
	}

	private static float[] createIdentityMatrix() {
		float[] m = new float[16];
		m[0] = 1.0f; m[5] = 1.0f; m[10] = 1.0f; m[15] = 1.0f;
		return m;
	}

	private static float[] multiplyMatrix(float[] a, float[] b) {
		float[] result = new float[16];
		for (int col = 0; col < 4; col++) {
			for (int row = 0; row < 4; row++) {
				float sum = 0.0f;
				for (int k = 0; k < 4; k++) {
					sum += a[k * 4 + row] * b[col * 4 + k];
				}
				result[col * 4 + row] = sum;
			}
		}
		return result;
	}

	private static float[] transformPoint(float[] m, float vx, float vy, float vz) {
		float x = m[0] * vx + m[4] * vy + m[8] * vz + m[12];
		float y = m[1] * vx + m[5] * vy + m[9] * vz + m[13];
		float z = m[2] * vx + m[6] * vy + m[10] * vz + m[14];
		float w = m[3] * vx + m[7] * vy + m[11] * vz + m[15];
		if (w != 1.0f && w != 0.0f) {
			x /= w;
			y /= w;
			z /= w;
		}
		return new float[] { x, y, z };
	}

	private static float getDeterminant3x3(float[] m) {
		return m[0] * (m[5] * m[10] - m[9] * m[6])
				- m[4] * (m[1] * m[10] - m[9] * m[2])
				+ m[8] * (m[1] * m[6] - m[5] * m[2]);
	}

	private static int[] sequentialIndices(int count) {
		int[] indices = new int[count];
		for (int i = 0; i < count; i++) {
			indices[i] = i;
		}
		return indices;
	}

	private static void scaleNormals(WWVector[] normals, float invSx, float invSy, float invSz, Set<WWVector> uniqueNormals) {
		if (normals == null) {
			return;
		}
		for (int i = 0; i < normals.length; i++) {
			WWVector n = normals[i];
			if (n != null && uniqueNormals.add(n)) {
				float nx = n.x * invSx;
				float ny = n.y * invSy;
				float nz = n.z * invSz;
				float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
				if (len > 1e-6f && !isInvalidFloat(len)) {
					n.x = nx / len;
					n.y = ny / len;
					n.z = nz / len;
				}
			}
		}
	}

	private static float[] computeNormalMatrix3x3(float[] m) {
		if (m == null || m.length < 16) {
			return null;
		}
		float a = m[0], b = m[4], c = m[8];
		float d = m[1], e = m[5], f = m[9];
		float g = m[2], h = m[6], i = m[10];

		float c00 = e * i - f * h;
		float c01 = f * g - d * i;
		float c02 = d * h - e * g;
		float c10 = c * h - b * i;
		float c11 = a * i - c * g;
		float c12 = b * g - a * h;
		float c20 = b * f - c * e;
		float c21 = c * d - a * f;
		float c22 = a * e - b * d;

		float det = a * c00 + b * c01 + c * c02;
		if (det == 0.0f || isInvalidFloat(det)) {
			return null;
		}
		float sign = (det < 0.0f) ? -1.0f : 1.0f;
		return new float[] {
				c00 * sign, c01 * sign, c02 * sign,
				c10 * sign, c11 * sign, c12 * sign,
				c20 * sign, c21 * sign, c22 * sign
		};
	}

	private static void transformNormalByMatrix3x3(float[] nm, float nx, float ny, float nz, float[] out) {
		out[0] = nm[0] * nx + nm[1] * ny + nm[2] * nz;
		out[1] = nm[3] * nx + nm[4] * ny + nm[5] * nz;
		out[2] = nm[6] * nx + nm[7] * ny + nm[8] * nz;
	}

	private static void transformNormalByLinear3x3(float[] m3, float nx, float ny, float nz, float[] out) {
		float a = m3[0], b = m3[3], c = m3[6];
		float d = m3[1], e = m3[4], f = m3[7];
		float g = m3[2], h = m3[5], i = m3[8];

		float c00 = e * i - f * h;
		float c01 = f * g - d * i;
		float c02 = d * h - e * g;
		float c10 = c * h - b * i;
		float c11 = a * i - c * g;
		float c12 = b * g - a * h;
		float c20 = b * f - c * e;
		float c21 = c * d - a * f;
		float c22 = a * e - b * d;

		float det = a * c00 + b * c01 + c * c02;
		if (det == 0.0f || isInvalidFloat(det)) {
			out[0] = a * nx + b * ny + c * nz;
			out[1] = d * nx + e * ny + f * nz;
			out[2] = g * nx + h * ny + i * nz;
			return;
		}
		float sign = (det < 0.0f) ? -1.0f : 1.0f;
		out[0] = (c00 * nx + c01 * ny + c02 * nz) * sign;
		out[1] = (c10 * nx + c11 * ny + c12 * nz) * sign;
		out[2] = (c20 * nx + c21 * ny + c22 * nz) * sign;
	}

	private static WWVector negateNormal(WWVector n) {
		if (n == null) {
			return null;
		}
		return new WWVector(-n.x, -n.y, -n.z);
	}

	private static void addFaceNormalsFallback(List<WWVector> outNormals, List<WWVector> triPoints) {
		int size = triPoints.size();
		int t = 0;
		for (; t + 2 < size; t += 3) {
			WWVector p0 = triPoints.get(t);
			WWVector p1 = triPoints.get(t + 1);
			WWVector p2 = triPoints.get(t + 2);
			WWVector fn;
			if (p0 != null && p1 != null && p2 != null) {
				float v1x = p1.x - p0.x, v1y = p1.y - p0.y, v1z = p1.z - p0.z;
				float v2x = p2.x - p0.x, v2y = p2.y - p0.y, v2z = p2.z - p0.z;
				float nx = v1y * v2z - v2y * v1z;
				float ny = v1z * v2x - v2z * v1x;
				float nz = v1x * v2y - v2x * v1y;
				float mag = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
				if (mag > 1e-6f && !isInvalidFloat(mag)) {
					fn = new WWVector(nx / mag, ny / mag, nz / mag);
				} else {
					fn = new WWVector(0.0f, 0.0f, 1.0f);
				}
			} else {
				fn = new WWVector(0.0f, 0.0f, 1.0f);
			}
			outNormals.add(fn);
			outNormals.add(fn.clone());
			outNormals.add(fn.clone());
		}
		for (; t < size; t++) {
			outNormals.add(new WWVector(0.0f, 0.0f, 1.0f));
		}
	}

	private static void addTriangle(List<WWVector> primMeshPoints, WWVector[] vertices,
									List<WWVector> primNormals, WWVector[] vertexNormals,
									List<Float> primUVs, float[] texCoords,
									List<Integer> primVertIndices, int vertexOffset,
									int i0, int i1, int i2, boolean flipWindingFromDet) {
		if (flipWindingFromDet) {
			int tmp = i1;
			i1 = i2;
			i2 = tmp;
		}

		boolean valid0 = i0 >= 0 && i0 < vertices.length && vertices[i0] != null;
		boolean valid1 = i1 >= 0 && i1 < vertices.length && vertices[i1] != null;
		boolean valid2 = i2 >= 0 && i2 < vertices.length && vertices[i2] != null;

		primMeshPoints.add(valid0 ? vertices[i0] : new WWVector());
		primMeshPoints.add(valid1 ? vertices[i1] : new WWVector());
		primMeshPoints.add(valid2 ? vertices[i2] : new WWVector());

		if (primNormals != null && vertexNormals != null) {
			addNormal(primNormals, vertexNormals, i0);
			addNormal(primNormals, vertexNormals, i1);
			addNormal(primNormals, vertexNormals, i2);
		}

		if (primVertIndices != null) {
			primVertIndices.add(valid0 ? (vertexOffset + i0) : -1);
			primVertIndices.add(valid1 ? (vertexOffset + i1) : -1);
			primVertIndices.add(valid2 ? (vertexOffset + i2) : -1);
		}

		if (primUVs != null && texCoords != null) {
			addUV(primUVs, texCoords, i0);
			addUV(primUVs, texCoords, i1);
			addUV(primUVs, texCoords, i2);
		}
	}

	private static void addNormal(List<WWVector> primNormals, WWVector[] vertexNormals, int index) {
		if (vertexNormals != null && index >= 0 && index < vertexNormals.length && vertexNormals[index] != null) {
			primNormals.add(vertexNormals[index]);
		} else {
			primNormals.add(new WWVector(0.0f, 0.0f, 0.0f));
		}
	}

	private static void addUV(List<Float> primUVs, float[] texCoords, int index) {
		if (index >= 0 && index * 2 + 1 < texCoords.length) {
			primUVs.add(texCoords[index * 2]);
			primUVs.add(texCoords[index * 2 + 1]);
		} else {
			primUVs.add(0.0f);
			primUVs.add(0.0f);
		}
	}

	private static float[] toFloatArray(List<Float> list) {
		float[] arr = new float[list.size()];
		for (int i = 0; i < list.size(); i++) {
			arr[i] = list.get(i);
		}
		return arr;
	}

	private static int[] toIntArray(List<Integer> list) {
		int[] arr = new int[list.size()];
		for (int i = 0; i < list.size(); i++) {
			arr[i] = list.get(i);
		}
		return arr;
	}

	private static boolean[] toBooleanArray(List<Boolean> list) {
		boolean[] arr = new boolean[list.size()];
		for (int i = 0; i < list.size(); i++) {
			arr[i] = Boolean.TRUE.equals(list.get(i));
		}
		return arr;
	}

	private static float[] readNormals(Map<String, Object> attributes, int vertexCount,
									   List<Map<String, Object>> accessors, List<Map<String, Object>> bufferViews,
									   ByteBuffer binBuffer, int binLength) {
		if (attributes == null || vertexCount <= 0) {
			return null;
		}
		int accessorIndex = getInt(attributes, "NORMAL", -1);
		if (accessorIndex < 0 || accessorIndex >= accessors.size()) {
			return null;
		}
		Map<String, Object> accessor = accessors.get(accessorIndex);
		int bufferViewIndex = getInt(accessor, "bufferView", -1);
		int accessorByteOffset = getInt(accessor, "byteOffset", 0);
		int componentType = getInt(accessor, "componentType", 5126);
		int count = Math.min(vertexCount, getInt(accessor, "count", 0));
		String type = getString(accessor, "type", "VEC3");
		if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.size() || count <= 0 || !"VEC3".equals(type)) {
			return null;
		}
		Map<String, Object> bufferView = bufferViews.get(bufferViewIndex);
		int bufferViewByteOffset = getInt(bufferView, "byteOffset", 0);
		int byteStride = getInt(bufferView, "byteStride", 0);

		int componentSize = (componentType == 5120 || componentType == 5121) ? 1 : ((componentType == 5122 || componentType == 5123) ? 2 : 4);
		int elementByteSize = 3 * componentSize;
		int stride = (byteStride > 0) ? byteStride : elementByteSize;
		int startOffset = bufferViewByteOffset + accessorByteOffset;

		float[] normalsOut = new float[vertexCount * 3];
		for (int i = 0; i < count; i++) {
			int pos = startOffset + i * stride;
			if (pos < 0 || pos + elementByteSize > binLength) {
				break;
			}
			binBuffer.position(pos);
			float nx, ny, nz;
			if (componentType == 5126) { // FLOAT
				nx = binBuffer.getFloat();
				ny = binBuffer.getFloat();
				nz = binBuffer.getFloat();
			} else if (componentType == 5120) { // BYTE normalized
				nx = Math.max(binBuffer.get() / 127.0f, -1.0f);
				ny = Math.max(binBuffer.get() / 127.0f, -1.0f);
				nz = Math.max(binBuffer.get() / 127.0f, -1.0f);
			} else if (componentType == 5122) { // SHORT normalized
				nx = Math.max(binBuffer.getShort() / 32767.0f, -1.0f);
				ny = Math.max(binBuffer.getShort() / 32767.0f, -1.0f);
				nz = Math.max(binBuffer.getShort() / 32767.0f, -1.0f);
			} else if (componentType == 5121) { // UNSIGNED_BYTE normalized
				nx = (binBuffer.get() & 0xFF) / 255.0f;
				ny = (binBuffer.get() & 0xFF) / 255.0f;
				nz = (binBuffer.get() & 0xFF) / 255.0f;
			} else if (componentType == 5123) { // UNSIGNED_SHORT normalized
				nx = (binBuffer.getShort() & 0xFFFF) / 65535.0f;
				ny = (binBuffer.getShort() & 0xFFFF) / 65535.0f;
				nz = (binBuffer.getShort() & 0xFFFF) / 65535.0f;
			} else {
				return null;
			}
			int base = i * 3;
			normalsOut[base] = nx;
			normalsOut[base + 1] = ny;
			normalsOut[base + 2] = nz;
		}
		return normalsOut;
	}

	private static float[] readTexCoords(Map<String, Object> attributes, int texCoordSet, int vertexCount,
										 List<Map<String, Object>> accessors, List<Map<String, Object>> bufferViews,
										 ByteBuffer binBuffer, int binLength) {
		if (attributes == null || vertexCount <= 0) {
			return null;
		}
		String attrName = "TEXCOORD_" + texCoordSet;
		int accessorIndex = getInt(attributes, attrName, -1);
		if (accessorIndex < 0 && texCoordSet != 0) {
			accessorIndex = getInt(attributes, "TEXCOORD_0", -1);
		}
		if (accessorIndex < 0 || accessorIndex >= accessors.size()) {
			return null;
		}
		Map<String, Object> accessor = accessors.get(accessorIndex);
		int bufferViewIndex = getInt(accessor, "bufferView", -1);
		int accessorByteOffset = getInt(accessor, "byteOffset", 0);
		int componentType = getInt(accessor, "componentType", 5126);
		int count = Math.min(vertexCount, getInt(accessor, "count", 0));
		if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.size() || count <= 0) {
			return null;
		}
		Map<String, Object> bufferView = bufferViews.get(bufferViewIndex);
		int bufferViewByteOffset = getInt(bufferView, "byteOffset", 0);
		int byteStride = getInt(bufferView, "byteStride", 0);

		int componentSize = (componentType == 5120 || componentType == 5121) ? 1 : ((componentType == 5122 || componentType == 5123) ? 2 : 4);
		int elementByteSize = 2 * componentSize;
		int stride = (byteStride > 0) ? byteStride : elementByteSize;
		int startOffset = bufferViewByteOffset + accessorByteOffset;

		float[] uvs = new float[vertexCount * 2];
		for (int i = 0; i < count; i++) {
			int pos = startOffset + i * stride;
			if (pos < 0 || pos + elementByteSize > binLength) {
				break;
			}
			binBuffer.position(pos);
			float u = 0.0f;
			float v = 0.0f;
			if (componentType == 5126) { // FLOAT
				u = binBuffer.getFloat();
				v = binBuffer.getFloat();
			} else if (componentType == 5121) { // UNSIGNED_BYTE normalized
				u = (binBuffer.get() & 0xFF) / 255.0f;
				v = (binBuffer.get() & 0xFF) / 255.0f;
			} else if (componentType == 5123) { // UNSIGNED_SHORT normalized
				u = (binBuffer.getShort() & 0xFFFF) / 65535.0f;
				v = (binBuffer.getShort() & 0xFFFF) / 65535.0f;
			} else if (componentType == 5120) { // BYTE normalized
				u = Math.max(binBuffer.get() / 127.0f, -1.0f);
				v = Math.max(binBuffer.get() / 127.0f, -1.0f);
			} else if (componentType == 5122) { // SHORT normalized
				u = Math.max(binBuffer.getShort() / 32767.0f, -1.0f);
				v = Math.max(binBuffer.getShort() / 32767.0f, -1.0f);
			}
			uvs[i * 2] = u;
			uvs[i * 2 + 1] = v;
		}
		return uvs;
	}

	private static WWTexture extractGLBTexture(String fileUrl, int textureIndex,
											   List<Map<String, Object>> textures,
											   List<Map<String, Object>> images,
											   List<Map<String, Object>> samplers,
											   List<Map<String, Object>> bufferViews,
											   byte[] binBytes) {
		if (textures == null || images == null || textureIndex < 0 || textureIndex >= textures.size()) {
			return null;
		}
		Map<String, Object> texObj = textures.get(textureIndex);
		if (texObj == null) {
			return null;
		}
		int imageIndex = getInt(texObj, "source", -1);
		if (imageIndex < 0 || imageIndex >= images.size()) {
			return null;
		}
		Map<String, Object> imgObj = images.get(imageIndex);
		if (imgObj == null) {
			return null;
		}

		boolean pixelated = false;
		int samplerIndex = getInt(texObj, "sampler", -1);
		if (samplers != null && samplerIndex >= 0 && samplerIndex < samplers.size()) {
			Map<String, Object> samplerObj = samplers.get(samplerIndex);
			if (getInt(samplerObj, "magFilter", -1) == 9728) {
				pixelated = true;
			}
		}

		String mimeType = getString(imgObj, "mimeType", null);
		byte[] imgBytes = null;
		int imgBufferViewIndex = getInt(imgObj, "bufferView", -1);
		if (imgBufferViewIndex >= 0 && bufferViews != null && imgBufferViewIndex < bufferViews.size()) {
			Map<String, Object> bv = bufferViews.get(imgBufferViewIndex);
			int byteOffset = getInt(bv, "byteOffset", 0);
			int byteLength = getInt(bv, "byteLength", 0);
			if (byteOffset >= 0 && byteLength > 0 && byteOffset + byteLength <= binBytes.length) {
				imgBytes = new byte[byteLength];
				System.arraycopy(binBytes, byteOffset, imgBytes, 0, byteLength);
			}
		} else {
			String uri = getString(imgObj, "uri", null);
			if (uri != null && uri.startsWith("data:")) {
				int commaIdx = uri.indexOf(',');
				if (commaIdx > 0) {
					String meta = uri.substring(5, commaIdx);
					if (mimeType == null) {
						int semiIdx = meta.indexOf(';');
						mimeType = (semiIdx >= 0) ? meta.substring(0, semiIdx) : meta;
					}
					imgBytes = decodeDataUri(uri);
				}
			} else if (uri != null && !uri.isEmpty()) {
				String resolvedUri = resolveRelativeUri(fileUrl, uri);
				WWTexture texture = new WWTexture(resolvedUri);
				texture.setOffsetX(-0.5f);
				texture.setOffsetY(-0.5f);
				texture.setScaleX(1.0f);
				texture.setScaleY(1.0f);
				texture.setAutoTile(false);
				texture.setPixelated(pixelated);
				return texture;
			}
		}

		if (imgBytes == null || imgBytes.length == 0) {
			return null;
		}

		String ext = ".png";
		if ("image/jpeg".equalsIgnoreCase(mimeType) || "image/jpg".equalsIgnoreCase(mimeType)) {
			ext = ".jpg";
		} else if ("image/webp".equalsIgnoreCase(mimeType)) {
			ext = ".webp";
		}

		File cacheDir = null;
		if (ClientModel.getClientModel() != null && ClientModel.getClientModel().getContext() != null) {
			cacheDir = ClientModel.getClientModel().getContext().getCacheDir();
		}
		if (cacheDir == null) {
			cacheDir = new File(System.getProperty("java.io.tmpdir"));
		}
		if (!cacheDir.exists()) {
			cacheDir.mkdirs();
		}

		CRC32 urlCrc = new CRC32();
		if (fileUrl != null) {
			urlCrc.update(fileUrl.getBytes(StandardCharsets.UTF_8));
		}
		CRC32 dataCrc = new CRC32();
		dataCrc.update(imgBytes);
		String cacheName = "glb_tex_" + Long.toHexString(urlCrc.getValue()) + "_" + imageIndex + "_" + Long.toHexString(dataCrc.getValue()) + ext;
		File cacheFile = new File(cacheDir, cacheName);
		if (!cacheFile.exists() || cacheFile.length() != imgBytes.length) {
			try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
				fos.write(imgBytes);
			} catch (IOException e) {
				e.printStackTrace();
				return null;
			}
		}

		WWTexture texture = new WWTexture(cacheFile.getAbsolutePath());
		texture.setOffsetX(-0.5f);
		texture.setOffsetY(-0.5f);
		texture.setScaleX(1.0f);
		texture.setScaleY(1.0f);
		texture.setAutoTile(false);
		texture.setPixelated(pixelated);
		return texture;
	}

	private static float getFloat(List<Object> list, int index, float defaultValue) {
		if (list != null && index >= 0 && index < list.size()) {
			Object val = list.get(index);
			if (val instanceof Number) {
				return ((Number) val).floatValue();
			}
		}
		return defaultValue;
	}

	private static float[] getNodeLocalMatrix(Map<String, Object> node) {
		if (node == null) {
			return createIdentityMatrix();
		}
		List<Object> matrixList = getObjectList(node, "matrix");
		if (matrixList != null && matrixList.size() >= 16) {
			float[] m = new float[16];
			for (int i = 0; i < 16; i++) {
				m[i] = getFloat(matrixList, i, (i % 5 == 0) ? 1.0f : 0.0f);
			}
			return m;
		}

		float tx = 0, ty = 0, tz = 0;
		List<Object> tList = getObjectList(node, "translation");
		if (tList != null && tList.size() >= 3) {
			tx = getFloat(tList, 0, 0.0f);
			ty = getFloat(tList, 1, 0.0f);
			tz = getFloat(tList, 2, 0.0f);
		}

		float qx = 0, qy = 0, qz = 0, qw = 1;
		List<Object> rList = getObjectList(node, "rotation");
		if (rList != null && rList.size() >= 4) {
			qx = getFloat(rList, 0, 0.0f);
			qy = getFloat(rList, 1, 0.0f);
			qz = getFloat(rList, 2, 0.0f);
			qw = getFloat(rList, 3, 1.0f);
			float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
			if (qLen > 0.0f) {
				qx /= qLen;
				qy /= qLen;
				qz /= qLen;
				qw /= qLen;
			}
		}

		float sx = 1, sy = 1, sz = 1;
		List<Object> sList = getObjectList(node, "scale");
		if (sList != null && sList.size() >= 3) {
			sx = getFloat(sList, 0, 1.0f);
			sy = getFloat(sList, 1, 1.0f);
			sz = getFloat(sList, 2, 1.0f);
		}

		float r00 = 1.0f - 2.0f * (qy * qy + qz * qz);
		float r01 = 2.0f * (qx * qy - qz * qw);
		float r02 = 2.0f * (qx * qz + qy * qw);

		float r10 = 2.0f * (qx * qy + qz * qw);
		float r11 = 1.0f - 2.0f * (qx * qx + qz * qz);
		float r12 = 2.0f * (qy * qz - qx * qw);

		float r20 = 2.0f * (qx * qz - qy * qw);
		float r21 = 2.0f * (qy * qz + qx * qw);
		float r22 = 1.0f - 2.0f * (qx * qx + qy * qy);

		// glTF local matrix M = T * R * S (column-major)
		float[] m = new float[16];
		m[0] = r00 * sx;
		m[1] = r10 * sx;
		m[2] = r20 * sx;
		m[3] = 0.0f;

		m[4] = r01 * sy;
		m[5] = r11 * sy;
		m[6] = r21 * sy;
		m[7] = 0.0f;

		m[8] = r02 * sz;
		m[9] = r12 * sz;
		m[10] = r22 * sz;
		m[11] = 0.0f;

		m[12] = tx;
		m[13] = ty;
		m[14] = tz;
		m[15] = 1.0f;

		return m;
	}

	private static float[][] computeAllNodeWorldMatrices(List<Map<String, Object>> nodes) {
		if (nodes == null || nodes.isEmpty()) {
			return new float[0][];
		}
		int nodeCount = nodes.size();
		int[] parentIndices = new int[nodeCount];
		for (int i = 0; i < nodeCount; i++) {
			parentIndices[i] = -1;
		}
		for (int i = 0; i < nodeCount; i++) {
			Map<String, Object> node = nodes.get(i);
			List<Object> children = getObjectList(node, "children");
			if (children != null) {
				for (Object childObj : children) {
					if (childObj instanceof Number) {
						int childIdx = ((Number) childObj).intValue();
						if (childIdx >= 0 && childIdx < nodeCount) {
							parentIndices[childIdx] = i;
						}
					}
				}
			}
		}

		float[][] worldMatrices = new float[nodeCount][];
		boolean[] visiting = new boolean[nodeCount];
		for (int i = 0; i < nodeCount; i++) {
			computeNodeWorldMatrixMemoized(i, nodes, parentIndices, worldMatrices, visiting);
		}
		return worldMatrices;
	}

	private static float[] computeNodeWorldMatrixMemoized(int nodeIdx, List<Map<String, Object>> nodes,
														  int[] parentIndices, float[][] worldMatrices,
														  boolean[] visiting) {
		if (worldMatrices[nodeIdx] != null) {
			return worldMatrices[nodeIdx];
		}
		if (visiting[nodeIdx]) {
			return createIdentityMatrix();
		}
		visiting[nodeIdx] = true;
		float[] localMat = getNodeLocalMatrix(nodes.get(nodeIdx));
		int parentIdx = parentIndices[nodeIdx];
		float[] worldMat;
		if (parentIdx >= 0 && parentIdx < nodes.size()) {
			float[] parentWorld = computeNodeWorldMatrixMemoized(parentIdx, nodes, parentIndices, worldMatrices, visiting);
			worldMat = multiplyMatrix(parentWorld, localMat);
		} else {
			worldMat = localMat;
		}
		visiting[nodeIdx] = false;
		worldMatrices[nodeIdx] = worldMat;
		return worldMat;
	}

	private static float[][] buildSkinJointWorldMatrices(Map<String, Object> skin, float[][] nodeWorldMatrices,
														 List<Map<String, Object>> accessors, List<Map<String, Object>> bufferViews,
														 ByteBuffer binBuffer, int binLength) {
		if (skin == null) {
			return null;
		}
		List<Object> jointObjs = getObjectList(skin, "joints");
		if (jointObjs == null || jointObjs.isEmpty()) {
			return null;
		}
		int jointCount = jointObjs.size();

		float[][] inverseBindMatrices = new float[jointCount][];
		int ibmAccessorIdx = getInt(skin, "inverseBindMatrices", -1);
		if (ibmAccessorIdx >= 0 && ibmAccessorIdx < accessors.size()) {
			Map<String, Object> ibmAccessor = accessors.get(ibmAccessorIdx);
			int bufferViewIdx = getInt(ibmAccessor, "bufferView", -1);
			int accessorByteOffset = getInt(ibmAccessor, "byteOffset", 0);
			int componentType = getInt(ibmAccessor, "componentType", 5126);
			int count = Math.min(jointCount, getInt(ibmAccessor, "count", 0));
			if (componentType == 5126 && bufferViewIdx >= 0 && bufferViewIdx < bufferViews.size() && count > 0) {
				Map<String, Object> bv = bufferViews.get(bufferViewIdx);
				int bvByteOffset = getInt(bv, "byteOffset", 0);
				int byteStride = getInt(bv, "byteStride", 0);
				int stride = (byteStride > 0) ? byteStride : 64;
				int startOffset = bvByteOffset + accessorByteOffset;
				for (int j = 0; j < count; j++) {
					int pos = startOffset + j * stride;
					if (pos < 0 || pos + 64 > binLength) {
						break;
					}
					binBuffer.position(pos);
					float[] ibm = new float[16];
					for (int m = 0; m < 16; m++) {
						ibm[m] = binBuffer.getFloat();
					}
					inverseBindMatrices[j] = ibm;
				}
			}
		}

		float[][] jointWorldMatrices = new float[jointCount][];
		for (int j = 0; j < jointCount; j++) {
			int jointNodeIdx = (jointObjs.get(j) instanceof Number) ? ((Number) jointObjs.get(j)).intValue() : -1;
			float[] jointWorld = (nodeWorldMatrices != null && jointNodeIdx >= 0 && jointNodeIdx < nodeWorldMatrices.length)
					? nodeWorldMatrices[jointNodeIdx]
					: createIdentityMatrix();
			float[] ibm = (inverseBindMatrices[j] != null) ? inverseBindMatrices[j] : createIdentityMatrix();
			jointWorldMatrices[j] = multiplyMatrix(jointWorld, ibm);
		}
		return jointWorldMatrices;
	}

	private static int[] readJointIndices(Map<String, Object> attributes, int vertexCount,
										  List<Map<String, Object>> accessors, List<Map<String, Object>> bufferViews,
										  ByteBuffer binBuffer, int binLength) {
		if (attributes == null || vertexCount <= 0) {
			return null;
		}
		int accessorIndex = getInt(attributes, "JOINTS_0", -1);
		if (accessorIndex < 0 || accessorIndex >= accessors.size()) {
			return null;
		}
		Map<String, Object> accessor = accessors.get(accessorIndex);
		int bufferViewIndex = getInt(accessor, "bufferView", -1);
		int accessorByteOffset = getInt(accessor, "byteOffset", 0);
		int componentType = getInt(accessor, "componentType", 5121);
		int count = Math.min(vertexCount, getInt(accessor, "count", 0));
		if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.size() || count <= 0) {
			return null;
		}
		Map<String, Object> bufferView = bufferViews.get(bufferViewIndex);
		int bufferViewByteOffset = getInt(bufferView, "byteOffset", 0);
		int byteStride = getInt(bufferView, "byteStride", 0);

		int componentSize = (componentType == 5120 || componentType == 5121) ? 1 : ((componentType == 5122 || componentType == 5123) ? 2 : 4);
		int elementByteSize = 4 * componentSize;
		int stride = (byteStride > 0) ? byteStride : elementByteSize;
		int startOffset = bufferViewByteOffset + accessorByteOffset;

		int[] joints = new int[vertexCount * 4];
		for (int i = 0; i < count; i++) {
			int pos = startOffset + i * stride;
			if (pos < 0 || pos + elementByteSize > binLength) {
				break;
			}
			binBuffer.position(pos);
			for (int k = 0; k < 4; k++) {
				int val = 0;
				if (componentType == 5121) { // UNSIGNED_BYTE
					val = binBuffer.get() & 0xFF;
				} else if (componentType == 5123) { // UNSIGNED_SHORT
					val = binBuffer.getShort() & 0xFFFF;
				} else if (componentType == 5120) { // BYTE
					val = binBuffer.get();
				} else if (componentType == 5122) { // SHORT
					val = binBuffer.getShort();
				} else if (componentType == 5125) { // UNSIGNED_INT
					val = binBuffer.getInt();
				} else if (componentType == 5126) { // FLOAT
					val = (int) binBuffer.getFloat();
				}
				joints[i * 4 + k] = val;
			}
		}
		return joints;
	}

	private static float[] readJointWeights(Map<String, Object> attributes, int vertexCount,
											List<Map<String, Object>> accessors, List<Map<String, Object>> bufferViews,
											ByteBuffer binBuffer, int binLength) {
		if (attributes == null || vertexCount <= 0) {
			return null;
		}
		int accessorIndex = getInt(attributes, "WEIGHTS_0", -1);
		if (accessorIndex < 0 || accessorIndex >= accessors.size()) {
			return null;
		}
		Map<String, Object> accessor = accessors.get(accessorIndex);
		int bufferViewIndex = getInt(accessor, "bufferView", -1);
		int accessorByteOffset = getInt(accessor, "byteOffset", 0);
		int componentType = getInt(accessor, "componentType", 5126);
		int count = Math.min(vertexCount, getInt(accessor, "count", 0));
		if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.size() || count <= 0) {
			return null;
		}
		Map<String, Object> bufferView = bufferViews.get(bufferViewIndex);
		int bufferViewByteOffset = getInt(bufferView, "byteOffset", 0);
		int byteStride = getInt(bufferView, "byteStride", 0);

		int componentSize = (componentType == 5120 || componentType == 5121) ? 1 : ((componentType == 5122 || componentType == 5123) ? 2 : 4);
		int elementByteSize = 4 * componentSize;
		int stride = (byteStride > 0) ? byteStride : elementByteSize;
		int startOffset = bufferViewByteOffset + accessorByteOffset;

		float[] weights = new float[vertexCount * 4];
		for (int i = 0; i < count; i++) {
			int pos = startOffset + i * stride;
			if (pos < 0 || pos + elementByteSize > binLength) {
				break;
			}
			binBuffer.position(pos);
			for (int k = 0; k < 4; k++) {
				float w = 0.0f;
				if (componentType == 5126) { // FLOAT
					w = binBuffer.getFloat();
				} else if (componentType == 5121) { // UNSIGNED_BYTE normalized
					w = (binBuffer.get() & 0xFF) / 255.0f;
				} else if (componentType == 5123) { // UNSIGNED_SHORT normalized
					w = (binBuffer.getShort() & 0xFFFF) / 65535.0f;
				} else if (componentType == 5120) { // BYTE normalized
					w = Math.max(binBuffer.get() / 127.0f, 0.0f);
				} else if (componentType == 5122) { // SHORT normalized
					w = Math.max(binBuffer.getShort() / 32767.0f, 0.0f);
				}
				weights[i * 4 + k] = w;
			}
		}
		return weights;
	}

	private static final class MeshInstance {
		final Map<String, Object> mesh;
		final float[] worldMatrix;
		final int skinIndex;
		final int nodeIndex;

		MeshInstance(Map<String, Object> mesh, float[] worldMatrix, int skinIndex, int nodeIndex) {
			this.mesh = mesh;
			this.worldMatrix = worldMatrix;
			this.skinIndex = skinIndex;
			this.nodeIndex = nodeIndex;
		}
	}

	private static void collectAllMeshInstances(Map<String, Object> jsonRoot, List<Map<String, Object>> meshes,
												List<MeshInstance> outInstances) {
		List<Map<String, Object>> nodes = getList(jsonRoot, "nodes");
		if (nodes != null && !nodes.isEmpty()) {
			int nodeCount = nodes.size();
			Set<Integer> visiting = new HashSet<>();
			boolean traversedScene = false;

			List<Map<String, Object>> scenes = getList(jsonRoot, "scenes");
			if (scenes != null && !scenes.isEmpty()) {
				int sceneIndex = getInt(jsonRoot, "scene", 0);
				if (sceneIndex >= 0 && sceneIndex < scenes.size()) {
					List<Object> rootNodes = getObjectList(scenes.get(sceneIndex), "nodes");
					if (rootNodes != null && !rootNodes.isEmpty()) {
						traversedScene = true;
						float[] identity = createIdentityMatrix();
						for (Object rootObj : rootNodes) {
							if (rootObj instanceof Number) {
								collectNodeMeshInstances(((Number) rootObj).intValue(), nodes, meshes, identity, visiting, outInstances);
							}
						}
					}
				}
			}

			if (!traversedScene) {
				boolean[] hasParent = new boolean[nodeCount];
				for (int i = 0; i < nodeCount; i++) {
					Map<String, Object> node = nodes.get(i);
					List<Object> children = getObjectList(node, "children");
					if (children != null) {
						for (Object childObj : children) {
							if (childObj instanceof Number) {
								int childIdx = ((Number) childObj).intValue();
								if (childIdx >= 0 && childIdx < nodeCount) {
									hasParent[childIdx] = true;
								}
							}
						}
					}
				}
				float[] identity = createIdentityMatrix();
				for (int i = 0; i < nodeCount; i++) {
					if (!hasParent[i]) {
						collectNodeMeshInstances(i, nodes, meshes, identity, visiting, outInstances);
					}
				}
			}
		}

		if (outInstances.isEmpty()) {
			for (Map<String, Object> m : meshes) {
				if (m != null) {
					System.out.println("    " + m.get("name"));
					outInstances.add(new MeshInstance(m, createIdentityMatrix(), -1, -1));
				}
			}
		}
	}

	private static void collectNodeMeshInstances(int nodeIdx, List<Map<String, Object>> nodes,
												 List<Map<String, Object>> meshes, float[] parentWorldMatrix,
												 Set<Integer> visiting, List<MeshInstance> outInstances) {
		if (nodeIdx < 0 || nodeIdx >= nodes.size() || !visiting.add(nodeIdx)) {
			return;
		}
		Map<String, Object> node = nodes.get(nodeIdx);
		if (node != null) {
			float[] localMat = getNodeLocalMatrix(node);
			float[] worldMat = multiplyMatrix(parentWorldMatrix, localMat);
			int meshIndex = getInt(node, "mesh", -1);
			if (meshIndex >= 0 && meshIndex < meshes.size()) {
				Map<String, Object> mesh = meshes.get(meshIndex);
				if (mesh != null) {
					int skinIndex = getInt(node, "skin", -1);
					outInstances.add(new MeshInstance(mesh, worldMat, skinIndex, nodeIdx));
				}
			}
			List<Object> children = getObjectList(node, "children");
			if (children != null) {
				for (Object childObj : children) {
					if (childObj instanceof Number) {
						collectNodeMeshInstances(((Number) childObj).intValue(), nodes, meshes, worldMat, visiting, outInstances);
					}
				}
			}
		}
		visiting.remove(nodeIdx);
	}

	private static WWMeshAnimationData.NodeData[] buildNodeDataArray(List<Map<String, Object>> nodes) {
		int nodeCount = nodes.size();
		int[] parentIndices = new int[nodeCount];
		for (int i = 0; i < nodeCount; i++) {
			parentIndices[i] = -1;
		}
		for (int i = 0; i < nodeCount; i++) {
			Map<String, Object> node = nodes.get(i);
			List<Object> children = getObjectList(node, "children");
			if (children != null) {
				for (Object childObj : children) {
					if (childObj instanceof Number) {
						int childIdx = ((Number) childObj).intValue();
						if (childIdx >= 0 && childIdx < nodeCount) {
							parentIndices[childIdx] = i;
						}
					}
				}
			}
		}

		WWMeshAnimationData.NodeData[] result = new WWMeshAnimationData.NodeData[nodeCount];
		for (int i = 0; i < nodeCount; i++) {
			Map<String, Object> node = nodes.get(i);
			float[] baseT = new float[] { 0.0f, 0.0f, 0.0f };
			float[] baseR = new float[] { 0.0f, 0.0f, 0.0f, 1.0f };
			float[] baseS = new float[] { 1.0f, 1.0f, 1.0f };
			float[] baseMat = null;

			List<Object> matrixList = getObjectList(node, "matrix");
			if (matrixList != null && matrixList.size() >= 16) {
				baseMat = new float[16];
				for (int m = 0; m < 16; m++) {
					baseMat[m] = getFloat(matrixList, m, (m % 5 == 0) ? 1.0f : 0.0f);
				}
				WWMeshAnimationData.decomposeMatrixToTrs(baseMat, baseT, baseR, baseS);
			} else if (node != null) {
				List<Object> tList = getObjectList(node, "translation");
				if (tList != null && tList.size() >= 3) {
					baseT[0] = getFloat(tList, 0, 0.0f);
					baseT[1] = getFloat(tList, 1, 0.0f);
					baseT[2] = getFloat(tList, 2, 0.0f);
				}
				List<Object> rList = getObjectList(node, "rotation");
				if (rList != null && rList.size() >= 4) {
					float qx = getFloat(rList, 0, 0.0f);
					float qy = getFloat(rList, 1, 0.0f);
					float qz = getFloat(rList, 2, 0.0f);
					float qw = getFloat(rList, 3, 1.0f);
					float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
					if (qLen > 1e-6f) {
						baseR[0] = qx / qLen;
						baseR[1] = qy / qLen;
						baseR[2] = qz / qLen;
						baseR[3] = qw / qLen;
					}
				}
				List<Object> sList = getObjectList(node, "scale");
				if (sList != null && sList.size() >= 3) {
					baseS[0] = getFloat(sList, 0, 1.0f);
					baseS[1] = getFloat(sList, 1, 1.0f);
					baseS[2] = getFloat(sList, 2, 1.0f);
				}
			}
			result[i] = new WWMeshAnimationData.NodeData(parentIndices[i], baseT, baseR, baseS, baseMat);
		}
		return result;
	}

	private static int[] buildTopoOrder(WWMeshAnimationData.NodeData[] nodes) {
		int n = nodes.length;
		int[] order = new int[n];
		int[] state = new int[n]; // 0 = unvisited, 1 = visiting, 2 = emitted
		int[] outPos = new int[] { 0 };
		for (int i = 0; i < n; i++) {
			if (state[i] == 0) {
				emitNodeTopoOrder(i, nodes, state, order, outPos);
			}
		}
		return order;
	}

	private static void emitNodeTopoOrder(int idx, WWMeshAnimationData.NodeData[] nodes,
										  int[] state, int[] order, int[] outPos) {
		if (state[idx] != 0) {
			return;
		}
		state[idx] = 1;
		int parent = nodes[idx].parentIndex;
		if (parent >= 0 && parent < nodes.length && state[parent] == 0) {
			emitNodeTopoOrder(parent, nodes, state, order, outPos);
		}
		state[idx] = 2;
		order[outPos[0]++] = idx;
	}

	private static WWMeshAnimationData.SkinData buildSkinData(Map<String, Object> skin,
															  List<Map<String, Object>> accessors,
															  List<Map<String, Object>> bufferViews,
															  ByteBuffer binBuffer, int binLength) {
		if (skin == null) {
			return null;
		}
		List<Object> jointObjs = getObjectList(skin, "joints");
		if (jointObjs == null || jointObjs.isEmpty()) {
			return null;
		}
		int jointCount = jointObjs.size();
		int[] jointNodeIndices = new int[jointCount];
		for (int j = 0; j < jointCount; j++) {
			jointNodeIndices[j] = (jointObjs.get(j) instanceof Number) ? ((Number) jointObjs.get(j)).intValue() : -1;
		}

		float[] ibms = new float[jointCount * 16];
		for (int j = 0; j < jointCount; j++) {
			int off = j * 16;
			ibms[off] = 1.0f;
			ibms[off + 5] = 1.0f;
			ibms[off + 10] = 1.0f;
			ibms[off + 15] = 1.0f;
		}

		int ibmAccessorIdx = getInt(skin, "inverseBindMatrices", -1);
		if (ibmAccessorIdx >= 0 && ibmAccessorIdx < accessors.size()) {
			Map<String, Object> ibmAccessor = accessors.get(ibmAccessorIdx);
			int bufferViewIdx = getInt(ibmAccessor, "bufferView", -1);
			int accessorByteOffset = getInt(ibmAccessor, "byteOffset", 0);
			int componentType = getInt(ibmAccessor, "componentType", 5126);
			int count = Math.min(jointCount, getInt(ibmAccessor, "count", 0));
			if (componentType == 5126 && bufferViewIdx >= 0 && bufferViewIdx < bufferViews.size() && count > 0) {
				Map<String, Object> bv = bufferViews.get(bufferViewIdx);
				int bvByteOffset = getInt(bv, "byteOffset", 0);
				int byteStride = getInt(bv, "byteStride", 0);
				int stride = (byteStride > 0) ? byteStride : 64;
				int startOffset = bvByteOffset + accessorByteOffset;
				for (int j = 0; j < count; j++) {
					int pos = startOffset + j * stride;
					if (pos < 0 || pos + 64 > binLength) {
						break;
					}
					binBuffer.position(pos);
					int off = j * 16;
					for (int m = 0; m < 16; m++) {
						ibms[off + m] = binBuffer.getFloat();
					}
				}
			}
		}

		return new WWMeshAnimationData.SkinData(jointNodeIndices, ibms);
	}

	private static LinkedHashMap<String, WWMeshAnimationData.AnimationClip> parseAnimations(
			List<Map<String, Object>> animations, int nodeCount,
			List<Map<String, Object>> accessors, List<Map<String, Object>> bufferViews,
			ByteBuffer binBuffer, int binLength) {
		System.out.println(">WWMesh.parseAnimations");
		LinkedHashMap<String, WWMeshAnimationData.AnimationClip> clips = new LinkedHashMap<>();
		if (animations == null || animations.isEmpty() || nodeCount <= 0) {
			System.out.println("<WWMesh.parseAnimations (no animations)");
			return clips;
		}

		for (Map<String, Object> animObj : animations) {
			if (animObj == null) {
				continue;
			}
			String name = getString(animObj, "name", null);
			if (name != null) {
				int pipeIndex = name.lastIndexOf('|');
				if (pipeIndex >= 0) {
					name = name.substring(pipeIndex + 1);
				}
			}
			System.out.println("  animation: "+name);
			if (name == null || name.isEmpty() || clips.containsKey(name)) {
				continue;
			}
			List<Map<String, Object>> samplers = getList(animObj, "samplers");
			List<Map<String, Object>> channels = getList(animObj, "channels");
			if (samplers == null || samplers.isEmpty() || channels == null || channels.isEmpty()) {
				continue;
			}

			List<WWMeshAnimationData.Channel> parsedChannels = new ArrayList<>();
			float maxDuration = 0.0f;

			for (Map<String, Object> chObj : channels) {
				if (chObj == null) {
					continue;
				}
				int samplerIdx = getInt(chObj, "sampler", -1);
				if (samplerIdx < 0 || samplerIdx >= samplers.size()) {
					continue;
				}
				Map<String, Object> target = getMap(chObj, "target");
				if (target == null) {
					continue;
				}
				int targetNode = getInt(target, "node", -1);
				if (targetNode < 0 || targetNode >= nodeCount) {
					continue;
				}
				String pathStr = getString(target, "path", null);
				int path;
				int numComponents;
				if ("translation".equals(pathStr)) {
					path = WWMeshAnimationData.PATH_TRANSLATION;
					numComponents = 3;
				} else if ("rotation".equals(pathStr)) {
					path = WWMeshAnimationData.PATH_ROTATION;
					numComponents = 4;
				} else if ("scale".equals(pathStr)) {
					path = WWMeshAnimationData.PATH_SCALE;
					numComponents = 3;
				} else {
					continue;
				}

				Map<String, Object> sampler = samplers.get(samplerIdx);
				if (sampler == null) {
					continue;
				}
				String interpStr = getString(sampler, "interpolation", "LINEAR");
				int interpolation;
				if ("STEP".equals(interpStr)) {
					interpolation = WWMeshAnimationData.INTERP_STEP;
				} else if ("CUBICSPLINE".equals(interpStr)) {
					interpolation = WWMeshAnimationData.INTERP_CUBICSPLINE;
				} else {
					interpolation = WWMeshAnimationData.INTERP_LINEAR;
				}

				int inputAccessorIdx = getInt(sampler, "input", -1);
				int outputAccessorIdx = getInt(sampler, "output", -1);
				float[] inputTimes = readAnimationAccessorFloats(inputAccessorIdx, 1, false, accessors, bufferViews, binBuffer, binLength);
				float[] outputValues = readAnimationAccessorFloats(outputAccessorIdx, numComponents, path == WWMeshAnimationData.PATH_ROTATION, accessors, bufferViews, binBuffer, binLength);
				if (inputTimes == null || inputTimes.length == 0 || outputValues == null) {
					continue;
				}
				int expectedFloats = inputTimes.length * numComponents * (interpolation == WWMeshAnimationData.INTERP_CUBICSPLINE ? 3 : 1);
				if (outputValues.length < expectedFloats) {
					continue;
				}

				float chEnd = inputTimes[inputTimes.length - 1];
				if (chEnd > maxDuration) {
					maxDuration = chEnd;
				}
				parsedChannels.add(new WWMeshAnimationData.Channel(targetNode, path, interpolation, inputTimes, outputValues));
			}

			if (!parsedChannels.isEmpty()) {
				clips.put(name, new WWMeshAnimationData.AnimationClip(
						name, maxDuration, parsedChannels.toArray(new WWMeshAnimationData.Channel[0])));
			}
		}

		System.out.println("<WWMesh.parseAnimations");
		return clips;
	}

	private static float[] readAnimationAccessorFloats(int accessorIndex, int expectedComponents,
													   boolean allowNormalizedInt,
													   List<Map<String, Object>> accessors,
													   List<Map<String, Object>> bufferViews,
													   ByteBuffer binBuffer, int binLength) {
		if (accessorIndex < 0 || accessorIndex >= accessors.size()) {
			return null;
		}
		Map<String, Object> accessor = accessors.get(accessorIndex);
		if (accessor == null) {
			return null;
		}
		int bufferViewIndex = getInt(accessor, "bufferView", -1);
		int accessorByteOffset = getInt(accessor, "byteOffset", 0);
		int componentType = getInt(accessor, "componentType", 5126);
		int count = getInt(accessor, "count", 0);
		if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.size() || count <= 0) {
			return null;
		}
		if (componentType != 5126 && !allowNormalizedInt) {
			return null;
		}
		Map<String, Object> bufferView = bufferViews.get(bufferViewIndex);
		int bufferViewByteOffset = getInt(bufferView, "byteOffset", 0);
		int byteStride = getInt(bufferView, "byteStride", 0);

		int componentSize = (componentType == 5120 || componentType == 5121) ? 1 : ((componentType == 5122 || componentType == 5123) ? 2 : 4);
		int elementByteSize = expectedComponents * componentSize;
		int stride = (byteStride > 0) ? byteStride : elementByteSize;
		int startOffset = bufferViewByteOffset + accessorByteOffset;

		float[] out = new float[count * expectedComponents];
		for (int i = 0; i < count; i++) {
			int pos = startOffset + i * stride;
			if (pos < 0 || pos + elementByteSize > binLength) {
				return null;
			}
			binBuffer.position(pos);
			int base = i * expectedComponents;
			for (int c = 0; c < expectedComponents; c++) {
				float v;
				if (componentType == 5126) { // FLOAT
					v = binBuffer.getFloat();
				} else if (componentType == 5120) { // BYTE normalized
					v = Math.max(binBuffer.get() / 127.0f, -1.0f);
				} else if (componentType == 5121) { // UNSIGNED_BYTE normalized
					v = (binBuffer.get() & 0xFF) / 255.0f;
				} else if (componentType == 5122) { // SHORT normalized
					v = Math.max(binBuffer.getShort() / 32767.0f, -1.0f);
				} else if (componentType == 5123) { // UNSIGNED_SHORT normalized
					v = (binBuffer.getShort() & 0xFFFF) / 65535.0f;
				} else {
					return null;
				}
				out[base + c] = v;
			}
		}
		return out;
	}

	@SuppressWarnings("unchecked")
	private static List<Object> getObjectList(Map<String, Object> map, String key) {
		if (map == null) return null;
		Object val = map.get(key);
		if (val instanceof List) return (List<Object>) val;
		return null;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> getList(Map<String, Object> map, String key) {
		if (map == null) return null;
		Object val = map.get(key);
		if (val instanceof List) return (List<Map<String, Object>>) val;
		return null;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> getMap(Map<String, Object> map, String key) {
		if (map == null) return null;
		Object val = map.get(key);
		if (val instanceof Map) return (Map<String, Object>) val;
		return null;
	}

	private static int getInt(Map<String, Object> map, String key, int defaultValue) {
		if (map == null) return defaultValue;
		Object val = map.get(key);
		if (val instanceof Number) return ((Number) val).intValue();
		return defaultValue;
	}

	private static String getString(Map<String, Object> map, String key, String defaultValue) {
		if (map == null) return defaultValue;
		Object val = map.get(key);
		if (val instanceof String) return (String) val;
		return defaultValue;
	}

	private static class SimpleJson {
		private final String src;
		private int pos;

		SimpleJson(String src) {
			this.src = src;
			this.pos = 0;
		}

		Object parse() {
			skipWhitespace();
			if (pos >= src.length()) return null;
			char c = src.charAt(pos);
			if (c == '{') return parseObject();
			if (c == '[') return parseArray();
			if (c == '"') return parseString();
			if (c == 't' || c == 'f') return parseBoolean();
			if (c == 'n') { pos += 4; return null; }
			return parseNumber();
		}

		private Map<String, Object> parseObject() {
			Map<String, Object> map = new HashMap<>();
			pos++; // skip '{'
			skipWhitespace();
			if (pos < src.length() && src.charAt(pos) == '}') { pos++; return map; }
			while (pos < src.length()) {
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == '}') { pos++; break; }
				int prevPos = pos;
				String key = parseString();
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == ':') pos++;
				Object value = parse();
				map.put(key, value);
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == ',') { pos++; continue; }
				if (pos < src.length() && src.charAt(pos) == '}') { pos++; break; }
				if (pos == prevPos) { pos++; }
			}
			return map;
		}

		private List<Object> parseArray() {
			List<Object> list = new ArrayList<>();
			pos++; // skip '['
			skipWhitespace();
			if (pos < src.length() && src.charAt(pos) == ']') { pos++; return list; }
			while (pos < src.length()) {
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == ']') { pos++; break; }
				int prevPos = pos;
				Object item = parse();
				list.add(item);
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == ',') { pos++; continue; }
				if (pos < src.length() && src.charAt(pos) == ']') { pos++; break; }
				if (pos == prevPos) { pos++; }
			}
			return list;
		}

		private String parseString() {
			if (pos < src.length() && src.charAt(pos) == '"') pos++; // skip opening '"'
			StringBuilder sb = new StringBuilder();
			while (pos < src.length()) {
				char c = src.charAt(pos++);
				if (c == '"') break;
				if (c == '\\' && pos < src.length()) {
					c = src.charAt(pos++);
					if (c == 'n') sb.append('\n');
					else if (c == 't') sb.append('\t');
					else if (c == 'r') sb.append('\r');
					else if (c == 'b') sb.append('\b');
					else if (c == 'f') sb.append('\f');
					else if (c == 'u' && pos + 4 <= src.length()) {
						String hex = src.substring(pos, pos + 4);
						try {
							sb.append((char) Integer.parseInt(hex, 16));
							pos += 4;
						} catch (NumberFormatException e) {
							sb.append(c);
						}
					} else sb.append(c);
				} else {
					sb.append(c);
				}
			}
			return sb.toString();
		}

		private Boolean parseBoolean() {
			if (src.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
			if (src.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
			return Boolean.FALSE;
		}

		private Number parseNumber() {
			int start = pos;
			if (pos < src.length() && (src.charAt(pos) == '-' || src.charAt(pos) == '+')) {
				pos++;
			}
			while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
				pos++;
			}
			if (pos < src.length() && src.charAt(pos) == '.') {
				pos++;
				while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
					pos++;
				}
			}
			if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
				pos++;
				if (pos < src.length() && (src.charAt(pos) == '-' || src.charAt(pos) == '+')) {
					pos++;
				}
				while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
					pos++;
				}
			}
			String numStr = src.substring(start, pos);
			if (numStr.isEmpty()) {
				return 0;
			}
			try {
				if (numStr.contains(".") || numStr.contains("e") || numStr.contains("E")) {
					return Double.parseDouble(numStr);
				}
				return Long.parseLong(numStr);
			} catch (NumberFormatException e) {
				try {
					return Double.parseDouble(numStr);
				} catch (NumberFormatException e2) {
					return 0;
				}
			}
		}

		private void skipWhitespace() {
			while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) pos++;
		}
	}

	@Override
	public void send(DataOutputStreamX os) throws IOException {
		syncMeshScale(false);
		super.send(os);
		if (meshPoints != null) {
			os.writeInt(meshPoints.length);
			for (int i = 0; i < meshPoints.length; i++) {
				WWVector pt = meshPoints[i];
				if (pt != null) {
					os.writeFloat(pt.x);
					os.writeFloat(pt.y);
					os.writeFloat(pt.z);
				} else {
					os.writeFloat(0.0f);
					os.writeFloat(0.0f);
					os.writeFloat(0.0f);
				}
			}
		} else {
			os.writeInt(0);
		}
		if (sideMeshPoints != null) {
			os.writeInt(sideMeshPoints.length);
			for (int s = 0; s < sideMeshPoints.length; s++) {
				WWVector[] spts = sideMeshPoints[s];
				if (spts != null) {
					os.writeInt(spts.length);
					for (int i = 0; i < spts.length; i++) {
						WWVector pt = spts[i];
						if (pt != null) {
							os.writeFloat(pt.x);
							os.writeFloat(pt.y);
							os.writeFloat(pt.z);
						} else {
							os.writeFloat(0.0f);
							os.writeFloat(0.0f);
							os.writeFloat(0.0f);
						}
					}
				} else {
					os.writeInt(0);
				}
			}
		} else {
			os.writeInt(0);
		}
		if (meshTextureCoords != null) {
			os.writeInt(meshTextureCoords.length);
			for (int i = 0; i < meshTextureCoords.length; i++) {
				os.writeFloat(meshTextureCoords[i]);
			}
		} else {
			os.writeInt(0);
		}
		if (sideTextureCoords != null) {
			os.writeInt(sideTextureCoords.length);
			for (int s = 0; s < sideTextureCoords.length; s++) {
				float[] suvs = sideTextureCoords[s];
				if (suvs != null) {
					os.writeInt(suvs.length);
					for (int i = 0; i < suvs.length; i++) {
						os.writeFloat(suvs[i]);
					}
				} else {
					os.writeInt(0);
				}
			}
		} else {
			os.writeInt(0);
		}
		if (meshNormals != null) {
			os.writeInt(meshNormals.length);
			for (int i = 0; i < meshNormals.length; i++) {
				WWVector n = meshNormals[i];
				if (n != null) {
					os.writeFloat(n.x);
					os.writeFloat(n.y);
					os.writeFloat(n.z);
				} else {
					os.writeFloat(0.0f);
					os.writeFloat(0.0f);
					os.writeFloat(0.0f);
				}
			}
		} else {
			os.writeInt(0);
		}
		if (sideMeshNormals != null) {
			os.writeInt(sideMeshNormals.length);
			for (int s = 0; s < sideMeshNormals.length; s++) {
				WWVector[] sn = sideMeshNormals[s];
				if (sn != null) {
					os.writeInt(sn.length);
					for (int i = 0; i < sn.length; i++) {
						WWVector n = sn[i];
						if (n != null) {
							os.writeFloat(n.x);
							os.writeFloat(n.y);
							os.writeFloat(n.z);
						} else {
							os.writeFloat(0.0f);
							os.writeFloat(0.0f);
							os.writeFloat(0.0f);
						}
					}
				} else {
					os.writeInt(0);
				}
			}
		} else {
			os.writeInt(0);
		}
	}

	@Override
	public void receive(DataInputStreamX is) throws IOException {
		super.receive(is);
		int length = is.readInt();
		meshPoints = new WWVector[length];
		for (int i = 0; i < length; i++) {
			float px = is.readFloat();
			float py = is.readFloat();
			float pz = is.readFloat();
			meshPoints[i] = new WWVector(px, py, pz);
		}
		int sideLen = is.readInt();
		if (sideLen > 0) {
			sideMeshPoints = new WWVector[sideLen][];
			for (int s = 0; s < sideLen; s++) {
				int slen = is.readInt();
				if (slen > 0) {
					sideMeshPoints[s] = new WWVector[slen];
					for (int i = 0; i < slen; i++) {
						float px = is.readFloat();
						float py = is.readFloat();
						float pz = is.readFloat();
						sideMeshPoints[s][i] = new WWVector(px, py, pz);
					}
				}
			}
		}
		int uvLength = is.readInt();
		if (uvLength > 0) {
			meshTextureCoords = new float[uvLength];
			for (int i = 0; i < uvLength; i++) {
				meshTextureCoords[i] = is.readFloat();
			}
		} else {
			meshTextureCoords = null;
		}
		int sideUvLen = is.readInt();
		if (sideUvLen > 0) {
			sideTextureCoords = new float[sideUvLen][];
			for (int s = 0; s < sideUvLen; s++) {
				int slen = is.readInt();
				if (slen > 0) {
					sideTextureCoords[s] = new float[slen];
					for (int i = 0; i < slen; i++) {
						sideTextureCoords[s][i] = is.readFloat();
					}
				}
			}
		} else {
			sideTextureCoords = null;
		}
		int normLength = is.readInt();
		if (normLength > 0) {
			meshNormals = new WWVector[normLength];
			for (int i = 0; i < normLength; i++) {
				float nx = is.readFloat();
				float ny = is.readFloat();
				float nz = is.readFloat();
				meshNormals[i] = new WWVector(nx, ny, nz);
			}
		} else {
			meshNormals = null;
		}
		int sideNormLen = is.readInt();
		if (sideNormLen > 0) {
			sideMeshNormals = new WWVector[sideNormLen][];
			for (int s = 0; s < sideNormLen; s++) {
				int slen = is.readInt();
				if (slen > 0) {
					sideMeshNormals[s] = new WWVector[slen];
					for (int i = 0; i < slen; i++) {
						float nx = is.readFloat();
						float ny = is.readFloat();
						float nz = is.readFloat();
						sideMeshNormals[s][i] = new WWVector(nx, ny, nz);
					}
				}
			}
		} else {
			sideMeshNormals = null;
		}
		initSizeBaseline();
	}

	@Override
	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createMeshRendering(this, worldTime);
	}

	@Override
	public void getPenetration(WWVector point, WWVector position, WWQuaternion rotation, long worldTime, WWVector tempPoint, WWVector penetrationVector) {
		// Anti-transform
		tempPoint.x = point.x;
		tempPoint.y = point.y;
		tempPoint.z = point.z;
		antiTransform(tempPoint, position, rotation, worldTime);

		// Get possible penetration in each dimension
		float penetrationX = size.x / 2.0f - Math.abs(tempPoint.x);
		float penetrationY = size.y / 2.0f - Math.abs(tempPoint.y);
		float penetrationZ = size.z / 2.0f - Math.abs(tempPoint.z);

		if (penetrationX < 0 || penetrationY < 0 || penetrationZ < 0) {
			penetrationVector.zero();
			return;
		}

		if (penetrationX < penetrationY && penetrationX < penetrationZ) {
			if (tempPoint.x > 0) {
				penetrationVector.set(-penetrationX, 0, 0);
			} else {
				penetrationVector.set(penetrationX, 0, 0);
			}
		} else if (penetrationY < penetrationX && penetrationY < penetrationZ) {
			if (tempPoint.y > 0) {
				penetrationVector.set(0, -penetrationY, 0);
			} else {
				penetrationVector.set(0, penetrationY, 0);
			}
		} else {
			if (tempPoint.z > 0) {
				penetrationVector.set(0, 0, -penetrationZ);
			} else {
				penetrationVector.set(0, 0, penetrationZ);
			}
		}

		rotate(penetrationVector, rotation);
	}
}
