package com.gallantrealm.myworld.model;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.util.Arrays;

/**
 * A {@link WWAnimation} subclass that plays glTF 2.0 keyframe animations loaded into a
 * {@link WWMesh}. Supports both rigid node-hierarchy animations (translation, rotation, scale)
 * and skeletal skinning animations across single-mesh and combined multi-mesh GLB scenes.
 */
public class WWMeshAnimation extends WWAnimation {
	private static final long serialVersionUID = 1L;

	private volatile String activeAnimationName;
	private volatile float speed = 1.0f;
	private volatile float range = 1.0f;
	private volatile boolean loop = true;
	private volatile boolean started;
	private volatile boolean resetTimePending;
	private volatile boolean needsRestPoseReset;

	// Per-instance transient playback & scratch buffers (zero per-frame heap allocations)
	private transient long lastTime;
	private transient long lastEvaluatedWorldTime = Long.MIN_VALUE;
	private transient float animationTime;
	private transient WWMeshAnimationData cachedData;
	private transient float[] localT;
	private transient float[] localR;
	private transient float[] localS;
	private transient boolean[] nodeAnimated;
	private transient float[] tempLocalMat;
	private transient float[] globalMatrices;
	private transient float[][] jointMatrices;
	private transient float[] deformedPositions;
	private transient float[] deformedNormals;
	private transient boolean hasDeformedPose;
	private transient float deformedScaleX = 1.0f;
	private transient float deformedScaleY = 1.0f;
	private transient float deformedScaleZ = 1.0f;
	private transient float[] tempDeltaA;
	private transient float[] tempDeltaB;
	private transient float[] tempModelCopy;
	private transient float[] sampleScratch;
	private transient int[] keyframeHints;

	private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
		in.defaultReadObject();
		lastTime = 0;
		lastEvaluatedWorldTime = Long.MIN_VALUE;
		animationTime = 0.0f;
		hasDeformedPose = false;
		if (started) {
			resetTimePending = true;
		}
	}

	@Override
	public WWMeshAnimation clone() {
		WWMeshAnimation clone = (WWMeshAnimation) super.clone();
		clone.lastTime = 0;
		clone.lastEvaluatedWorldTime = Long.MIN_VALUE;
		clone.animationTime = 0.0f;
		clone.cachedData = null;
		clone.localT = null;
		clone.localR = null;
		clone.localS = null;
		clone.nodeAnimated = null;
		clone.tempLocalMat = null;
		clone.globalMatrices = null;
		clone.jointMatrices = null;
		clone.deformedPositions = null;
		clone.deformedNormals = null;
		clone.hasDeformedPose = false;
		clone.deformedScaleX = 1.0f;
		clone.deformedScaleY = 1.0f;
		clone.deformedScaleZ = 1.0f;
		clone.tempDeltaA = null;
		clone.tempDeltaB = null;
		clone.tempModelCopy = null;
		clone.sampleScratch = null;
		clone.keyframeHints = null;
		if (clone.started) {
			clone.resetTimePending = true;
		}
		return clone;
	}

	/**
	 * Starts playing a named glTF animation clip if {@code name} exactly matches an animation
	 * loaded on {@code mesh}. If no exact match exists, stops any running GLB animation and
	 * returns {@code false}.
	 */
	public synchronized boolean start(WWMesh mesh, String name, float speed, float range, boolean loop) {
		if (mesh == null || name == null || !mesh.hasAnimation(name)) {
			stop();
			return false;
		}
		boolean sameClipAlreadyPlaying = started && name.equals(activeAnimationName);
		this.activeAnimationName = name;
		this.speed = speed;
		this.range = Math.max(0.0f, Math.min(1.0f, Math.abs(range)));
		this.loop = loop;
		this.started = true;
		this.needsRestPoseReset = false;
		if (!sameClipAlreadyPlaying) {
			this.resetTimePending = true;
			this.lastEvaluatedWorldTime = Long.MIN_VALUE;
			this.keyframeHints = null;
		}
		return true;
	}

	public synchronized void stop() {
		if (started) {
			started = false;
			needsRestPoseReset = true;
		}
		activeAnimationName = null;
		resetTimePending = false;
		hasDeformedPose = false;
		lastTime = 0;
		lastEvaluatedWorldTime = Long.MIN_VALUE;
		animationTime = 0.0f;
		keyframeHints = null;
	}

	/**
	 * Returns the transient packed unique-vertex position buffer ({@code [x0, y0, z0, ...]})
	 * produced by the latest {@link #animateMesh(WWMesh, long)} evaluation, or {@code null}
	 * when the mesh is at rest pose (or animated rigidly via the model matrix).
	 */
	public float[] getDeformedPositions() {
		return hasDeformedPose ? deformedPositions : null;
	}

	/**
	 * Returns the transient packed unique-vertex normal buffer ({@code [nx0, ny0, nz0, ...]})
	 * produced by the latest {@link #animateMesh(WWMesh, long)} evaluation, or {@code null}
	 * when the mesh is at rest pose, animated rigidly, or had no file normals.
	 */
	public float[] getDeformedNormals() {
		return hasDeformedPose ? deformedNormals : null;
	}

	float getDeformedScaleRatioX(float currentScaleX) {
		return (deformedScaleX != 0.0f) ? (currentScaleX / deformedScaleX) : 1.0f;
	}

	float getDeformedScaleRatioY(float currentScaleY) {
		return (deformedScaleY != 0.0f) ? (currentScaleY / deformedScaleY) : 1.0f;
	}

	float getDeformedScaleRatioZ(float currentScaleZ) {
		return (deformedScaleZ != 0.0f) ? (currentScaleZ / deformedScaleZ) : 1.0f;
	}

	public boolean isStarted() {
		return started;
	}

	public boolean isActiveOrPendingReset() {
		return started || needsRestPoseReset;
	}

	public String getAnimationName() {
		return activeAnimationName;
	}

	public float getSpeed() {
		return speed;
	}

	public float getRange() {
		return range;
	}

	public boolean isLooping() {
		return loop;
	}

	@Override
	public void getAnimatedPosition(WWObject object, WWVector position, long time) {
		// GLB animations drive either modelMatrix (rigid fast path) or mesh vertices (deforming path).
	}

	@Override
	public void getAnimatedRotation(WWObject object, WWQuaternion rotation, long time) {
		// GLB animations drive either modelMatrix (rigid fast path) or mesh vertices (deforming path).
	}

	@Override
	public void preAnimateModelMatrix(WWObject object, WWMatrix modelMatrix, long time) {
		if (!(object instanceof WWMesh) || modelMatrix == null || modelMatrix.m == null) {
			return;
		}
		if (owner != null && object != owner) {
			return;
		}
		WWMesh mesh = (WWMesh) object;
		WWMeshAnimationData data = mesh.getAnimationData();
		if (data == null || !data.canUseRigidMatrixFastPath) {
			return;
		}
		WWMeshAnimationData.AnimationClip clip;
		float sampleTime;
		float blendRange;
		synchronized (this) {
			if (!started || activeAnimationName == null) {
				return;
			}
			clip = data.getClip(activeAnimationName);
			if (clip == null) {
				return;
			}
			sampleTime = advanceAndResolveSampleTime(clip.duration, time);
			blendRange = this.range;
		}

		ensureScratchBuffers(data, clip.channels.length);
		evaluateNodeHierarchy(data, clip, sampleTime, blendRange);

		// delta = B * M_node(t) * A
		int nodeMatOffset = data.rigidNodeIndex * 16;
		WWMeshAnimationData.multiplyMatrix(data.rigidPreMatrix, 0, globalMatrices, nodeMatOffset, tempDeltaA, 0);
		WWMeshAnimationData.multiplyMatrix(tempDeltaA, 0, data.rigidPostMatrix, 0, tempDeltaB, 0);

		float sx = mesh.getAnimationScaleX();
		float sy = mesh.getAnimationScaleY();
		float sz = mesh.getAnimationScaleZ();
		if (sx != 1.0f || sy != 1.0f || sz != 1.0f) {
			conjugateScaleMatrix(tempDeltaB, sx, sy, sz);
		}

		System.arraycopy(modelMatrix.m, 0, tempModelCopy, 0, 16);
		WWMeshAnimationData.multiplyMatrix(tempModelCopy, 0, tempDeltaB, 0, modelMatrix.m, 0);
	}

	/**
	 * Conjugates a column-major 4x4 affine matrix in-place by {@code S = diag(sx, sy, sz)},
	 * computing {@code S * M * S^-1}, so a rigid animation delta computed in the mesh's original
	 * rest-pose units matches vertices scaled by {@code (sx, sy, sz)}.
	 */
	private static void conjugateScaleMatrix(float[] m, float sx, float sy, float sz) {
		float invSx = (sx != 0.0f) ? (1.0f / sx) : 0.0f;
		float invSy = (sy != 0.0f) ? (1.0f / sy) : 0.0f;
		float invSz = (sz != 0.0f) ? (1.0f / sz) : 0.0f;

		if (sx == 0.0f) {
			m[0] = 0.0f;
		}
		m[1] *= sy * invSx;
		m[2] *= sz * invSx;

		m[4] *= sx * invSy;
		if (sy == 0.0f) {
			m[5] = 0.0f;
		}
		m[6] *= sz * invSy;

		m[8] *= sx * invSz;
		m[9] *= sy * invSz;
		if (sz == 0.0f) {
			m[10] = 0.0f;
		}

		m[12] *= sx;
		m[13] *= sy;
		m[14] *= sz;
	}

	/**
	 * Evaluates skeletal skinning or multi-mesh GLB deformation for {@code mesh} at {@code time}
	 * into this animation's transient {@code deformedPositions} buffer without mutating {@code mesh}'s
	 * stored rest-pose vertex arrays. Returns {@code true} if the renderer's vertex buffers need
	 * updating (either a new deformed pose was computed, or rest pose should be restored after stop).
	 */
	public boolean animateMesh(WWMesh mesh, long time) {
		if (mesh == null) {
			return false;
		}
		if (owner != null && mesh != owner) {
			return false;
		}
		WWMeshAnimationData data = mesh.getAnimationData();
		if (data == null) {
			return false;
		}
		if (data.canUseRigidMatrixFastPath) {
			needsRestPoseReset = false;
			hasDeformedPose = false;
			return false;
		}

		WWMeshAnimationData.AnimationClip clip;
		float sampleTime;
		float blendRange;

		synchronized (this) {
			if (!started) {
				if (!needsRestPoseReset) {
					return false;
				}
				needsRestPoseReset = false;
				hasDeformedPose = false;
				return true;
			}
			if (activeAnimationName == null) {
				return false;
			}
			clip = data.getClip(activeAnimationName);
			if (clip == null) {
				return false;
			}
			sampleTime = advanceAndResolveSampleTime(clip.duration, time);
			blendRange = this.range;
		}

		ensureScratchBuffers(data, clip.channels.length);
		evaluateNodeHierarchy(data, clip, sampleTime, blendRange);
		float sx = mesh.getAnimationScaleX();
		float sy = mesh.getAnimationScaleY();
		float sz = mesh.getAnimationScaleZ();
		deformAllPrimitives(data, sx, sy, sz);
		deformedScaleX = sx;
		deformedScaleY = sy;
		deformedScaleZ = sz;
		hasDeformedPose = true;
		return true;
	}

	private float advanceAndResolveSampleTime(float duration, long worldTime) {
		if (resetTimePending) {
			lastTime = worldTime;
			lastEvaluatedWorldTime = worldTime;
			animationTime = (!loop && speed < 0.0f && duration > 0.0f) ? duration : 0.0f;
			resetTimePending = false;
		} else if (worldTime != lastEvaluatedWorldTime) {
			float dtSeconds = (worldTime - lastTime) / 1000.0f;
			animationTime += dtSeconds * speed;
			lastTime = worldTime;
			lastEvaluatedWorldTime = worldTime;
		}

		if (duration <= 0.0f) {
			return 0.0f;
		}
		if (loop) {
			float t = animationTime % duration;
			if (t < 0.0f) {
				t += duration;
			}
			return t;
		}
		if (animationTime < 0.0f) {
			return 0.0f;
		}
		if (animationTime > duration) {
			return duration;
		}
		return animationTime;
	}

	private void ensureScratchBuffers(WWMeshAnimationData data, int channelCount) {
		if (cachedData != data) {
			cachedData = data;
			int nodeCount = data.nodes.length;
			localT = new float[nodeCount * 3];
			localR = new float[nodeCount * 4];
			localS = new float[nodeCount * 3];
			nodeAnimated = new boolean[nodeCount];
			tempLocalMat = new float[16];
			globalMatrices = new float[nodeCount * 16];
			tempDeltaA = new float[16];
			tempDeltaB = new float[16];
			tempModelCopy = new float[16];
			sampleScratch = new float[4];

			int skinCount = data.skins != null ? data.skins.length : 0;
			jointMatrices = new float[skinCount][];
			for (int s = 0; s < skinCount; s++) {
				WWMeshAnimationData.SkinData skin = data.skins[s];
				if (skin != null) {
					jointMatrices[s] = new float[skin.jointNodeIndices.length * 16];
				}
			}

			deformedPositions = new float[data.totalUniqueVertices * 3];
			deformedNormals = data.hasBindNormals ? new float[data.totalUniqueVertices * 3] : null;
			keyframeHints = null;
		}
		if (channelCount > 0 && (keyframeHints == null || keyframeHints.length != channelCount)) {
			keyframeHints = new int[channelCount];
		}
	}

	private void evaluateNodeHierarchy(WWMeshAnimationData data, WWMeshAnimationData.AnimationClip clip,
									   float sampleTime, float blendRange) {
		WWMeshAnimationData.NodeData[] nodes = data.nodes;
		int nodeCount = nodes.length;
		Arrays.fill(nodeAnimated, false);

		for (int i = 0; i < nodeCount; i++) {
			WWMeshAnimationData.NodeData node = nodes[i];
			int tOff = i * 3;
			int rOff = i * 4;
			localT[tOff]     = node.baseTranslation[0];
			localT[tOff + 1] = node.baseTranslation[1];
			localT[tOff + 2] = node.baseTranslation[2];
			localR[rOff]     = node.baseRotation[0];
			localR[rOff + 1] = node.baseRotation[1];
			localR[rOff + 2] = node.baseRotation[2];
			localR[rOff + 3] = node.baseRotation[3];
			localS[tOff]     = node.baseScale[0];
			localS[tOff + 1] = node.baseScale[1];
			localS[tOff + 2] = node.baseScale[2];
		}

		WWMeshAnimationData.Channel[] channels = clip.channels;
		for (int c = 0; c < channels.length; c++) {
			WWMeshAnimationData.Channel ch = channels[c];
			int nodeIdx = ch.targetNodeIndex;
			if (nodeIdx < 0 || nodeIdx >= nodeCount) {
				continue;
			}
			nodeAnimated[nodeIdx] = true;
			if (ch.path == WWMeshAnimationData.PATH_TRANSLATION) {
				sampleVec3(ch, c, sampleTime, sampleScratch);
				int off = nodeIdx * 3;
				if (blendRange < 1.0f) {
					float inv = 1.0f - blendRange;
					localT[off]     = localT[off]     * inv + sampleScratch[0] * blendRange;
					localT[off + 1] = localT[off + 1] * inv + sampleScratch[1] * blendRange;
					localT[off + 2] = localT[off + 2] * inv + sampleScratch[2] * blendRange;
				} else {
					localT[off]     = sampleScratch[0];
					localT[off + 1] = sampleScratch[1];
					localT[off + 2] = sampleScratch[2];
				}
			} else if (ch.path == WWMeshAnimationData.PATH_SCALE) {
				sampleVec3(ch, c, sampleTime, sampleScratch);
				int off = nodeIdx * 3;
				if (blendRange < 1.0f) {
					float inv = 1.0f - blendRange;
					localS[off]     = localS[off]     * inv + sampleScratch[0] * blendRange;
					localS[off + 1] = localS[off + 1] * inv + sampleScratch[1] * blendRange;
					localS[off + 2] = localS[off + 2] * inv + sampleScratch[2] * blendRange;
				} else {
					localS[off]     = sampleScratch[0];
					localS[off + 1] = sampleScratch[1];
					localS[off + 2] = sampleScratch[2];
				}
			} else if (ch.path == WWMeshAnimationData.PATH_ROTATION) {
				sampleQuat(ch, c, sampleTime, sampleScratch);
				int off = nodeIdx * 4;
				if (blendRange < 1.0f) {
					slerp(localR[off], localR[off + 1], localR[off + 2], localR[off + 3],
							sampleScratch[0], sampleScratch[1], sampleScratch[2], sampleScratch[3],
							blendRange, localR, off);
				} else {
					localR[off]     = sampleScratch[0];
					localR[off + 1] = sampleScratch[1];
					localR[off + 2] = sampleScratch[2];
					localR[off + 3] = sampleScratch[3];
				}
			}
		}

		int[] topoOrder = data.topoOrder;
		for (int t = 0; t < topoOrder.length; t++) {
			int nodeIdx = topoOrder[t];
			WWMeshAnimationData.NodeData node = nodes[nodeIdx];
			if (!nodeAnimated[nodeIdx] && node.baseMatrix != null) {
				System.arraycopy(node.baseMatrix, 0, tempLocalMat, 0, 16);
			} else {
				int tOff = nodeIdx * 3;
				int rOff = nodeIdx * 4;
				WWMeshAnimationData.buildTrsMatrix(
						localT[tOff], localT[tOff + 1], localT[tOff + 2],
						localR[rOff], localR[rOff + 1], localR[rOff + 2], localR[rOff + 3],
						localS[tOff], localS[tOff + 1], localS[tOff + 2],
						tempLocalMat, 0);
			}
			int parentIdx = node.parentIndex;
			if (parentIdx >= 0 && parentIdx < nodeCount) {
				WWMeshAnimationData.multiplyMatrix(globalMatrices, parentIdx * 16, tempLocalMat, 0, globalMatrices, nodeIdx * 16);
			} else {
				System.arraycopy(tempLocalMat, 0, globalMatrices, nodeIdx * 16, 16);
			}
		}
	}

	private void deformAllPrimitives(WWMeshAnimationData data, float scaleX, float scaleY, float scaleZ) {
		// Compute jointWorldMatrices = globalMatrix[jointNode] * inverseBindMatrix for each skin
		if (data.skins != null) {
			for (int s = 0; s < data.skins.length; s++) {
				WWMeshAnimationData.SkinData skin = data.skins[s];
				if (skin == null) {
					continue;
				}
				float[] skinJointMats = jointMatrices[s];
				int[] jointNodes = skin.jointNodeIndices;
				float[] ibms = skin.inverseBindMatrices;
				for (int j = 0; j < jointNodes.length; j++) {
					int jNode = jointNodes[j];
					int jOff = j * 16;
					if (jNode >= 0 && jNode < data.nodes.length) {
						WWMeshAnimationData.multiplyMatrix(globalMatrices, jNode * 16, ibms, jOff, skinJointMats, jOff);
					} else {
						System.arraycopy(ibms, jOff, skinJointMats, jOff, 16);
					}
				}
			}
		}

		float cx = data.centerX;
		float cy = data.centerY;
		float cz = data.centerZ;
		int nodeCount = data.nodes.length;
		boolean nonUniformScale = (scaleX != scaleY || scaleY != scaleZ);
		float invScaleX = (scaleX != 0.0f) ? (1.0f / scaleX) : 1.0f;
		float invScaleY = (scaleY != 0.0f) ? (1.0f / scaleY) : 1.0f;
		float invScaleZ = (scaleZ != 0.0f) ? (1.0f / scaleZ) : 1.0f;

		WWMeshAnimationData.PrimitiveBindData[] primitives = data.primitives;
		for (int p = 0; p < primitives.length; p++) {
			WWMeshAnimationData.PrimitiveBindData prim = primitives[p];
			float[] bindPos = prim.bindPositions;
			float[] bindNorm = (deformedNormals != null) ? prim.bindNormals : null;
			int vertCount = prim.vertexCount;
			int outBaseOffset = prim.vertexOffset * 3;

			if (deformedNormals != null && bindNorm == null) {
				Arrays.fill(deformedNormals, outBaseOffset, outBaseOffset + vertCount * 3, 0.0f);
			}

			boolean useSkinning = prim.skinDataIndex >= 0
					&& prim.skinDataIndex < jointMatrices.length
					&& jointMatrices[prim.skinDataIndex] != null
					&& prim.jointIndices != null
					&& prim.jointWeights != null;

			int nodeMatOff = (prim.nodeIndex >= 0 && prim.nodeIndex < nodeCount) ? (prim.nodeIndex * 16) : -1;

			if (useSkinning) {
				float[] skinJointMats = jointMatrices[prim.skinDataIndex];
				int jointCount = skinJointMats.length / 16;
				int[] jIndices = prim.jointIndices;
				float[] jWeights = prim.jointWeights;

				for (int i = 0; i < vertCount; i++) {
					int pOff = i * 3;
					float vx = bindPos[pOff];
					float vy = bindPos[pOff + 1];
					float vz = bindPos[pOff + 2];

					float sx = 0.0f, sy = 0.0f, sz = 0.0f, totalW = 0.0f;
					float b00 = 0.0f, b10 = 0.0f, b20 = 0.0f;
					float b01 = 0.0f, b11 = 0.0f, b21 = 0.0f;
					float b02 = 0.0f, b12 = 0.0f, b22 = 0.0f;
					int jBase = i * 4;
					for (int k = 0; k < 4; k++) {
						float w = jWeights[jBase + k];
						int jIdx = jIndices[jBase + k];
						if (w > 0.0f && jIdx >= 0 && jIdx < jointCount) {
							int jmOff = jIdx * 16;
							float jm0 = skinJointMats[jmOff],     jm4 = skinJointMats[jmOff + 4], jm8  = skinJointMats[jmOff + 8];
							float jm1 = skinJointMats[jmOff + 1], jm5 = skinJointMats[jmOff + 5], jm9  = skinJointMats[jmOff + 9];
							float jm2 = skinJointMats[jmOff + 2], jm6 = skinJointMats[jmOff + 6], jm10 = skinJointMats[jmOff + 10];
							float jx = jm0 * vx + jm4 * vy + jm8  * vz + skinJointMats[jmOff + 12];
							float jy = jm1 * vx + jm5 * vy + jm9  * vz + skinJointMats[jmOff + 13];
							float jz = jm2 * vx + jm6 * vy + jm10 * vz + skinJointMats[jmOff + 14];
							float jw = skinJointMats[jmOff + 3] * vx + skinJointMats[jmOff + 7] * vy + skinJointMats[jmOff + 11] * vz + skinJointMats[jmOff + 15];
							if (jw != 1.0f && jw != 0.0f) {
								jx /= jw;
								jy /= jw;
								jz /= jw;
							}
							sx += w * jx;
							sy += w * jy;
							sz += w * jz;
							totalW += w;
							if (bindNorm != null) {
								b00 += w * jm0; b10 += w * jm1; b20 += w * jm2;
								b01 += w * jm4; b11 += w * jm5; b21 += w * jm6;
								b02 += w * jm8; b12 += w * jm9; b22 += w * jm10;
							}
						}
					}

					float gx, gy, gz;
					if (totalW > 0.0f) {
						gx = sx / totalW;
						gy = sy / totalW;
						gz = sz / totalW;
					} else if (nodeMatOff >= 0) {
						gx = globalMatrices[nodeMatOff]     * vx + globalMatrices[nodeMatOff + 4] * vy + globalMatrices[nodeMatOff + 8]  * vz + globalMatrices[nodeMatOff + 12];
						gy = globalMatrices[nodeMatOff + 1] * vx + globalMatrices[nodeMatOff + 5] * vy + globalMatrices[nodeMatOff + 9]  * vz + globalMatrices[nodeMatOff + 13];
						gz = globalMatrices[nodeMatOff + 2] * vx + globalMatrices[nodeMatOff + 6] * vy + globalMatrices[nodeMatOff + 10] * vz + globalMatrices[nodeMatOff + 14];
						float gw = globalMatrices[nodeMatOff + 3] * vx + globalMatrices[nodeMatOff + 7] * vy + globalMatrices[nodeMatOff + 11] * vz + globalMatrices[nodeMatOff + 15];
						if (gw != 1.0f && gw != 0.0f) {
							gx /= gw;
							gy /= gw;
							gz /= gw;
						}
					} else {
						gx = vx;
						gy = vy;
						gz = vz;
					}

					// glTF -> MyWorld (+X right, +Y away, +Z up) minus centering offset, then mesh size scale
					int outOff = outBaseOffset + pOff;
					deformedPositions[outOff]     = (gx - cx) * scaleX;
					deformedPositions[outOff + 1] = (-gz - cy) * scaleY;
					deformedPositions[outOff + 2] = (gy - cz) * scaleZ;

					if (bindNorm != null) {
						float nx = bindNorm[pOff];
						float ny = bindNorm[pOff + 1];
						float nz = bindNorm[pOff + 2];
						if (totalW > 0.0f) {
							transformNormalAndStore(
									b00, b01, b02, b10, b11, b12, b20, b21, b22,
									nx, ny, nz, nonUniformScale, invScaleX, invScaleY, invScaleZ,
									deformedNormals, outOff);
						} else if (nodeMatOff >= 0) {
							transformNormalAndStore(
									globalMatrices[nodeMatOff],     globalMatrices[nodeMatOff + 4], globalMatrices[nodeMatOff + 8],
									globalMatrices[nodeMatOff + 1], globalMatrices[nodeMatOff + 5], globalMatrices[nodeMatOff + 9],
									globalMatrices[nodeMatOff + 2], globalMatrices[nodeMatOff + 6], globalMatrices[nodeMatOff + 10],
									nx, ny, nz, nonUniformScale, invScaleX, invScaleY, invScaleZ,
									deformedNormals, outOff);
						} else {
							storeConvertedNormal(nx, ny, nz, nonUniformScale, invScaleX, invScaleY, invScaleZ, deformedNormals, outOff);
						}
					}
				}
			} else if (nodeMatOff >= 0) {
				float m0 = globalMatrices[nodeMatOff],      m1 = globalMatrices[nodeMatOff + 1],  m2 = globalMatrices[nodeMatOff + 2],  m3 = globalMatrices[nodeMatOff + 3];
				float m4 = globalMatrices[nodeMatOff + 4],  m5 = globalMatrices[nodeMatOff + 5],  m6 = globalMatrices[nodeMatOff + 6],  m7 = globalMatrices[nodeMatOff + 7];
				float m8 = globalMatrices[nodeMatOff + 8],  m9 = globalMatrices[nodeMatOff + 9],  m10 = globalMatrices[nodeMatOff + 10], m11 = globalMatrices[nodeMatOff + 11];
				float m12 = globalMatrices[nodeMatOff + 12], m13 = globalMatrices[nodeMatOff + 13], m14 = globalMatrices[nodeMatOff + 14], m15 = globalMatrices[nodeMatOff + 15];

				// Precompute 3x3 sign-preserving cofactor normal matrix once per rigid primitive
				float nm00 = 0.0f, nm01 = 0.0f, nm02 = 0.0f;
				float nm10 = 0.0f, nm11 = 0.0f, nm12 = 0.0f;
				float nm20 = 0.0f, nm21 = 0.0f, nm22 = 0.0f;
				if (bindNorm != null) {
					float c00 = m5 * m10 - m9 * m6;
					float c01 = m9 * m2  - m1 * m10;
					float c02 = m1 * m6  - m5 * m2;
					float c10 = m8 * m6  - m4 * m10;
					float c11 = m0 * m10 - m8 * m2;
					float c12 = m4 * m2  - m0 * m6;
					float c20 = m4 * m9  - m8 * m5;
					float c21 = m8 * m1  - m0 * m9;
					float c22 = m0 * m5  - m4 * m1;
					float det = m0 * c00 + m4 * c01 + m8 * c02;
					if (det != 0.0f && !Float.isNaN(det) && !Float.isInfinite(det)) {
						float sign = (det < 0.0f) ? -1.0f : 1.0f;
						nm00 = c00 * sign; nm01 = c01 * sign; nm02 = c02 * sign;
						nm10 = c10 * sign; nm11 = c11 * sign; nm12 = c12 * sign;
						nm20 = c20 * sign; nm21 = c21 * sign; nm22 = c22 * sign;
					} else {
						nm00 = m0; nm01 = m4; nm02 = m8;
						nm10 = m1; nm11 = m5; nm12 = m9;
						nm20 = m2; nm21 = m6; nm22 = m10;
					}
				}

				for (int i = 0; i < vertCount; i++) {
					int pOff = i * 3;
					float vx = bindPos[pOff];
					float vy = bindPos[pOff + 1];
					float vz = bindPos[pOff + 2];

					float gx = m0 * vx + m4 * vy + m8  * vz + m12;
					float gy = m1 * vx + m5 * vy + m9  * vz + m13;
					float gz = m2 * vx + m6 * vy + m10 * vz + m14;
					float gw = m3 * vx + m7 * vy + m11 * vz + m15;
					if (gw != 1.0f && gw != 0.0f) {
						gx /= gw;
						gy /= gw;
						gz /= gw;
					}

					int outOff = outBaseOffset + pOff;
					deformedPositions[outOff]     = (gx - cx) * scaleX;
					deformedPositions[outOff + 1] = (-gz - cy) * scaleY;
					deformedPositions[outOff + 2] = (gy - cz) * scaleZ;

					if (bindNorm != null) {
						float nx = bindNorm[pOff];
						float ny = bindNorm[pOff + 1];
						float nz = bindNorm[pOff + 2];
						float gnx = nm00 * nx + nm01 * ny + nm02 * nz;
						float gny = nm10 * nx + nm11 * ny + nm12 * nz;
						float gnz = nm20 * nx + nm21 * ny + nm22 * nz;
						storeConvertedNormal(gnx, gny, gnz, nonUniformScale, invScaleX, invScaleY, invScaleZ, deformedNormals, outOff);
					}
				}
			} else {
				for (int i = 0; i < vertCount; i++) {
					int pOff = i * 3;
					float vx = bindPos[pOff];
					float vy = bindPos[pOff + 1];
					float vz = bindPos[pOff + 2];

					int outOff = outBaseOffset + pOff;
					deformedPositions[outOff]     = (vx - cx) * scaleX;
					deformedPositions[outOff + 1] = (-vz - cy) * scaleY;
					deformedPositions[outOff + 2] = (vy - cz) * scaleZ;

					if (bindNorm != null) {
						storeConvertedNormal(
								bindNorm[pOff], bindNorm[pOff + 1], bindNorm[pOff + 2],
								nonUniformScale, invScaleX, invScaleY, invScaleZ,
								deformedNormals, outOff);
					}
				}
			}
		}
	}

	private static void transformNormalAndStore(float a, float b, float c,
												float d, float e, float f,
												float g, float h, float i,
												float nx, float ny, float nz,
												boolean nonUniformScale, float invScaleX, float invScaleY, float invScaleZ,
												float[] out, int outOff) {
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
		float gnx, gny, gnz;
		if (det != 0.0f && !Float.isNaN(det) && !Float.isInfinite(det)) {
			float sign = (det < 0.0f) ? -1.0f : 1.0f;
			gnx = (c00 * nx + c01 * ny + c02 * nz) * sign;
			gny = (c10 * nx + c11 * ny + c12 * nz) * sign;
			gnz = (c20 * nx + c21 * ny + c22 * nz) * sign;
		} else {
			gnx = a * nx + b * ny + c * nz;
			gny = d * nx + e * ny + f * nz;
			gnz = g * nx + h * ny + i * nz;
		}
		storeConvertedNormal(gnx, gny, gnz, nonUniformScale, invScaleX, invScaleY, invScaleZ, out, outOff);
	}

	private static void storeConvertedNormal(float gnx, float gny, float gnz,
											 boolean nonUniformScale, float invScaleX, float invScaleY, float invScaleZ,
											 float[] out, int outOff) {
		float wnx = gnx;
		float wny = -gnz;
		float wnz = gny;
		if (nonUniformScale) {
			wnx *= invScaleX;
			wny *= invScaleY;
			wnz *= invScaleZ;
		}
		float len = (float) Math.sqrt(wnx * wnx + wny * wny + wnz * wnz);
		if (len > 1e-6f && !Float.isInfinite(len)) {
			float inv = 1.0f / len;
			out[outOff]     = wnx * inv;
			out[outOff + 1] = wny * inv;
			out[outOff + 2] = wnz * inv;
		} else {
			out[outOff]     = 0.0f;
			out[outOff + 1] = 0.0f;
			out[outOff + 2] = 0.0f;
		}
	}

	private int findKeyframeIndex(float[] times, int channelIdx, float t) {
		int n = times.length;
		int hint = (keyframeHints != null && channelIdx < keyframeHints.length) ? keyframeHints[channelIdx] : 0;
		if (hint >= 0 && hint < n - 1 && times[hint] <= t && t <= times[hint + 1]) {
			return hint;
		}
		if (hint + 1 < n - 1 && times[hint + 1] <= t && t <= times[hint + 2]) {
			int k = hint + 1;
			if (keyframeHints != null && channelIdx < keyframeHints.length) {
				keyframeHints[channelIdx] = k;
			}
			return k;
		}
		int lo = 0;
		int hi = n - 2;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			if (t < times[mid]) {
				hi = mid - 1;
			} else if (t > times[mid + 1]) {
				lo = mid + 1;
			} else {
				if (keyframeHints != null && channelIdx < keyframeHints.length) {
					keyframeHints[channelIdx] = mid;
				}
				return mid;
			}
		}
		int k = Math.max(0, Math.min(n - 2, lo));
		if (keyframeHints != null && channelIdx < keyframeHints.length) {
			keyframeHints[channelIdx] = k;
		}
		return k;
	}

	private void sampleVec3(WWMeshAnimationData.Channel ch, int channelIdx, float t, float[] out) {
		float[] times = ch.inputTimes;
		float[] vals = ch.outputValues;
		int n = times.length;
		boolean cubic = (ch.interpolation == WWMeshAnimationData.INTERP_CUBICSPLINE);
		int stride = cubic ? 9 : 3;
		int valueOffset = cubic ? 3 : 0;

		if (n <= 1 || t <= times[0]) {
			out[0] = vals[valueOffset];
			out[1] = vals[valueOffset + 1];
			out[2] = vals[valueOffset + 2];
			return;
		}
		if (t >= times[n - 1]) {
			int base = (n - 1) * stride + valueOffset;
			out[0] = vals[base];
			out[1] = vals[base + 1];
			out[2] = vals[base + 2];
			return;
		}

		int k = findKeyframeIndex(times, channelIdx, t);
		if (ch.interpolation == WWMeshAnimationData.INTERP_STEP) {
			int base = k * 3;
			out[0] = vals[base];
			out[1] = vals[base + 1];
			out[2] = vals[base + 2];
			return;
		}

		float dt = times[k + 1] - times[k];
		float s = (dt > 0.0f) ? (t - times[k]) / dt : 0.0f;

		if (cubic) {
			float s2 = s * s;
			float s3 = s2 * s;
			float h00 = 2.0f * s3 - 3.0f * s2 + 1.0f;
			float h10 = s3 - 2.0f * s2 + s;
			float h01 = -2.0f * s3 + 3.0f * s2;
			float h11 = s3 - s2;

			int kBase = k * 9;
			int nBase = (k + 1) * 9;
			for (int c = 0; c < 3; c++) {
				float vk = vals[kBase + 3 + c];
				float bk = vals[kBase + 6 + c];
				float vn = vals[nBase + 3 + c];
				float an = vals[nBase + c];
				out[c] = h00 * vk + h10 * dt * bk + h01 * vn + h11 * dt * an;
			}
		} else {
			int kBase = k * 3;
			int nBase = (k + 1) * 3;
			float inv = 1.0f - s;
			out[0] = vals[kBase]     * inv + vals[nBase]     * s;
			out[1] = vals[kBase + 1] * inv + vals[nBase + 1] * s;
			out[2] = vals[kBase + 2] * inv + vals[nBase + 2] * s;
		}
	}

	private void sampleQuat(WWMeshAnimationData.Channel ch, int channelIdx, float t, float[] out) {
		float[] times = ch.inputTimes;
		float[] vals = ch.outputValues;
		int n = times.length;
		boolean cubic = (ch.interpolation == WWMeshAnimationData.INTERP_CUBICSPLINE);
		int stride = cubic ? 12 : 4;
		int valueOffset = cubic ? 4 : 0;

		if (n <= 1 || t <= times[0]) {
			normalizeQuat(vals[valueOffset], vals[valueOffset + 1], vals[valueOffset + 2], vals[valueOffset + 3], out, 0);
			return;
		}
		if (t >= times[n - 1]) {
			int base = (n - 1) * stride + valueOffset;
			normalizeQuat(vals[base], vals[base + 1], vals[base + 2], vals[base + 3], out, 0);
			return;
		}

		int k = findKeyframeIndex(times, channelIdx, t);
		if (ch.interpolation == WWMeshAnimationData.INTERP_STEP) {
			int base = k * 4;
			normalizeQuat(vals[base], vals[base + 1], vals[base + 2], vals[base + 3], out, 0);
			return;
		}

		float dt = times[k + 1] - times[k];
		float s = (dt > 0.0f) ? (t - times[k]) / dt : 0.0f;

		if (cubic) {
			float s2 = s * s;
			float s3 = s2 * s;
			float h00 = 2.0f * s3 - 3.0f * s2 + 1.0f;
			float h10 = s3 - 2.0f * s2 + s;
			float h01 = -2.0f * s3 + 3.0f * s2;
			float h11 = s3 - s2;

			int kBase = k * 12;
			int nBase = (k + 1) * 12;
			float qx = h00 * vals[kBase + 4] + h10 * dt * vals[kBase + 8]  + h01 * vals[nBase + 4] + h11 * dt * vals[nBase];
			float qy = h00 * vals[kBase + 5] + h10 * dt * vals[kBase + 9]  + h01 * vals[nBase + 5] + h11 * dt * vals[nBase + 1];
			float qz = h00 * vals[kBase + 6] + h10 * dt * vals[kBase + 10] + h01 * vals[nBase + 6] + h11 * dt * vals[nBase + 2];
			float qw = h00 * vals[kBase + 7] + h10 * dt * vals[kBase + 11] + h01 * vals[nBase + 7] + h11 * dt * vals[nBase + 3];
			normalizeQuat(qx, qy, qz, qw, out, 0);
		} else {
			int kBase = k * 4;
			int nBase = (k + 1) * 4;
			slerp(vals[kBase], vals[kBase + 1], vals[kBase + 2], vals[kBase + 3],
					vals[nBase], vals[nBase + 1], vals[nBase + 2], vals[nBase + 3],
					s, out, 0);
		}
	}

	private static void slerp(float ax, float ay, float az, float aw,
							  float bx, float by, float bz, float bw,
							  float t, float[] out, int outOff) {
		float dot = ax * bx + ay * by + az * bz + aw * bw;
		if (dot < 0.0f) {
			bx = -bx;
			by = -by;
			bz = -bz;
			bw = -bw;
			dot = -dot;
		}
		float w0, w1;
		if (dot > 0.9995f) {
			w0 = 1.0f - t;
			w1 = t;
		} else {
			float clamped = Math.min(1.0f, Math.max(-1.0f, dot));
			double theta = Math.acos(clamped);
			double sinTheta = Math.sin(theta);
			if (sinTheta < 1e-6) {
				w0 = 1.0f - t;
				w1 = t;
			} else {
				w0 = (float) (Math.sin((1.0 - t) * theta) / sinTheta);
				w1 = (float) (Math.sin(t * theta) / sinTheta);
			}
		}
		normalizeQuat(w0 * ax + w1 * bx, w0 * ay + w1 * by, w0 * az + w1 * bz, w0 * aw + w1 * bw, out, outOff);
	}

	private static void normalizeQuat(float x, float y, float z, float w, float[] out, int outOff) {
		float len = (float) Math.sqrt(x * x + y * y + z * z + w * w);
		if (len > 1e-6f) {
			float inv = 1.0f / len;
			out[outOff]     = x * inv;
			out[outOff + 1] = y * inv;
			out[outOff + 2] = z * inv;
			out[outOff + 3] = w * inv;
		} else {
			out[outOff]     = 0.0f;
			out[outOff + 1] = 0.0f;
			out[outOff + 2] = 0.0f;
			out[outOff + 3] = 1.0f;
		}
	}
}
