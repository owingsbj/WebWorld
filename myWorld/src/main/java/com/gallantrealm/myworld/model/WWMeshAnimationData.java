package com.gallantrealm.myworld.model;

import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable glTF 2.0 node hierarchy, skinning bind data, vertex index maps, and animation clips
 * loaded from a {@code .glb} file. Shared safely across clones of a {@link WWMesh}.
 */
public final class WWMeshAnimationData implements Serializable {
	private static final long serialVersionUID = 1L;

	public static final int PATH_TRANSLATION = 0;
	public static final int PATH_ROTATION = 1;
	public static final int PATH_SCALE = 2;

	public static final int INTERP_LINEAR = 0;
	public static final int INTERP_STEP = 1;
	public static final int INTERP_CUBICSPLINE = 2;

	public static final class NodeData implements Serializable {
		private static final long serialVersionUID = 1L;

		public final int parentIndex;
		public final float[] baseTranslation; // length 3
		public final float[] baseRotation;    // length 4 (x, y, z, w)
		public final float[] baseScale;       // length 3
		public final float[] baseMatrix;      // length 16 if node used raw "matrix", else null

		public NodeData(int parentIndex, float[] baseTranslation, float[] baseRotation,
						float[] baseScale, float[] baseMatrix) {
			this.parentIndex = parentIndex;
			this.baseTranslation = baseTranslation;
			this.baseRotation = baseRotation;
			this.baseScale = baseScale;
			this.baseMatrix = baseMatrix;
		}
	}

	public static final class SkinData implements Serializable {
		private static final long serialVersionUID = 1L;

		public final int[] jointNodeIndices;
		public final float[] inverseBindMatrices; // flat jointCount * 16 (column-major)

		public SkinData(int[] jointNodeIndices, float[] inverseBindMatrices) {
			this.jointNodeIndices = jointNodeIndices;
			this.inverseBindMatrices = inverseBindMatrices;
		}
	}

	public static final class PrimitiveBindData implements Serializable {
		private static final long serialVersionUID = 1L;

		public final int nodeIndex;       // glTF node index for rigid transform, or -1
		public final int skinDataIndex;   // index into skins[], or -1 if not skinned
		public final int vertexOffset;    // offset into flattened deformedPositions array
		public final int vertexCount;
		public final float[] bindPositions; // vertexCount * 3 in glTF local space
		public final float[] bindNormals;   // vertexCount * 3 in glTF local space, or null
		public final int[] jointIndices;    // vertexCount * 4, or null
		public final float[] jointWeights;  // vertexCount * 4, or null

		public PrimitiveBindData(int nodeIndex, int skinDataIndex, int vertexOffset, int vertexCount,
								 float[] bindPositions, float[] bindNormals,
								 int[] jointIndices, float[] jointWeights) {
			this.nodeIndex = nodeIndex;
			this.skinDataIndex = skinDataIndex;
			this.vertexOffset = vertexOffset;
			this.vertexCount = vertexCount;
			this.bindPositions = bindPositions;
			this.bindNormals = bindNormals;
			this.jointIndices = jointIndices;
			this.jointWeights = jointWeights;
		}
	}

	public static final class Channel implements Serializable {
		private static final long serialVersionUID = 1L;

		public final int targetNodeIndex;
		public final int path;
		public final int interpolation;
		public final float[] inputTimes;
		public final float[] outputValues;

		public Channel(int targetNodeIndex, int path, int interpolation,
					   float[] inputTimes, float[] outputValues) {
			this.targetNodeIndex = targetNodeIndex;
			this.path = path;
			this.interpolation = interpolation;
			this.inputTimes = inputTimes;
			this.outputValues = outputValues;
		}
	}

	public static final class AnimationClip implements Serializable {
		private static final long serialVersionUID = 1L;

		public final String name;
		public final float duration;
		public final Channel[] channels;

		public AnimationClip(String name, float duration, Channel[] channels) {
			this.name = name;
			this.duration = duration;
			this.channels = channels;
		}
	}

	public final NodeData[] nodes;
	public final int[] topoOrder;
	public final SkinData[] skins;
	public final PrimitiveBindData[] primitives;
	public final int totalUniqueVertices;
	public final boolean hasBindNormals;
	public final int[][] sideVertexMap;
	public final int[] meshVertexMap;
	public final boolean[][] sideNormalFlip;
	public final boolean[] meshNormalFlip;
	public final float centerX;
	public final float centerY;
	public final float centerZ;

	public final boolean canUseRigidMatrixFastPath;
	public final int rigidNodeIndex;
	public final float[] rigidPreMatrix;  // B = T(-center) * C
	public final float[] rigidPostMatrix; // A = inv(M_rest) * C^-1 * T(+center)

	private final Map<String, AnimationClip> clipsByName;
	private final String[] animationNames;

	public WWMeshAnimationData(NodeData[] nodes, int[] topoOrder, SkinData[] skins,
							   PrimitiveBindData[] primitives, int totalUniqueVertices,
							   int[][] sideVertexMap, int[] meshVertexMap,
							   boolean[][] sideNormalFlip, boolean[] meshNormalFlip,
							   float centerX, float centerY, float centerZ,
							   boolean canUseRigidMatrixFastPath, int rigidNodeIndex,
							   float[] rigidRestWorldMatrix,
							   LinkedHashMap<String, AnimationClip> clipsByName) {
		this.nodes = nodes;
		this.topoOrder = topoOrder;
		this.skins = skins;
		this.primitives = primitives;
		this.totalUniqueVertices = totalUniqueVertices;
		boolean anyNormals = false;
		if (primitives != null) {
			for (PrimitiveBindData prim : primitives) {
				if (prim != null && prim.bindNormals != null) {
					anyNormals = true;
					break;
				}
			}
		}
		this.hasBindNormals = anyNormals;
		this.sideVertexMap = sideVertexMap;
		this.meshVertexMap = meshVertexMap;
		this.sideNormalFlip = sideNormalFlip;
		this.meshNormalFlip = meshNormalFlip;
		this.centerX = centerX;
		this.centerY = centerY;
		this.centerZ = centerZ;

		boolean fastPath = false;
		float[] preMat = null;
		float[] postMat = null;
		if (canUseRigidMatrixFastPath && rigidNodeIndex >= 0 && rigidNodeIndex < nodes.length
				&& rigidRestWorldMatrix != null && rigidRestWorldMatrix.length == 16) {
			float[] pre = new float[16];
			float[] post = new float[16];
			if (buildRigidFastPathMatrices(centerX, centerY, centerZ, rigidRestWorldMatrix, pre, post)) {
				fastPath = true;
				preMat = pre;
				postMat = post;
			}
		}
		this.canUseRigidMatrixFastPath = fastPath;
		this.rigidNodeIndex = fastPath ? rigidNodeIndex : -1;
		this.rigidPreMatrix = preMat;
		this.rigidPostMatrix = postMat;

		if (clipsByName != null && !clipsByName.isEmpty()) {
			this.clipsByName = Collections.unmodifiableMap(new LinkedHashMap<>(clipsByName));
			this.animationNames = clipsByName.keySet().toArray(new String[0]);
		} else {
			this.clipsByName = Collections.emptyMap();
			this.animationNames = new String[0];
		}
	}

	public boolean hasAnimation(String name) {
		return name != null && clipsByName.containsKey(name);
	}

	public AnimationClip getClip(String name) {
		return name != null ? clipsByName.get(name) : null;
	}

	public String[] getAnimationNames() {
		return animationNames.clone();
	}

	public float getAnimationDuration(String name) {
		AnimationClip clip = getClip(name);
		return clip != null ? clip.duration : 0.0f;
	}

	public int getAnimationCount() {
		return animationNames.length;
	}

	/**
	 * Builds B = T(-center) * C and A = inv(M_rest) * C^-1 * T(+center) for the rigid matrix fast path.
	 * Coordinate conversion C maps glTF (x, y, z) to MyWorld (x, -z, y).
	 */
	static boolean buildRigidFastPathMatrices(float cx, float cy, float cz,
											  float[] restWorld, float[] outPre, float[] outPost) {
		float[] invRest = new float[16];
		if (!invertMatrix4x4(restWorld, invRest)) {
			return false;
		}
		// B = T(-center) * C (column-major):
		// C = [ 1  0  0  0 ]
		//     [ 0  0 -1  0 ]
		//     [ 0  1  0  0 ]
		//     [ 0  0  0  1 ]
		// T(-c) * C applies C then adds (-cx, -cy, -cz)
		outPre[0] = 1.0f;  outPre[1] = 0.0f;  outPre[2] = 0.0f;  outPre[3] = 0.0f;
		outPre[4] = 0.0f;  outPre[5] = 0.0f;  outPre[6] = 1.0f;  outPre[7] = 0.0f;
		outPre[8] = 0.0f;  outPre[9] = -1.0f; outPre[10] = 0.0f; outPre[11] = 0.0f;
		outPre[12] = -cx;  outPre[13] = -cy;  outPre[14] = -cz;  outPre[15] = 1.0f;

		// C^-1 * T(+center):
		// C^-1 maps MyWorld (wx, wy, wz) -> glTF (wx, wz, -wy)
		// Applied to (p + center): (px + cx, pz + cz, -(py + cy))
		float[] cInvT = new float[16];
		cInvT[0] = 1.0f;  cInvT[1] = 0.0f;  cInvT[2] = 0.0f;   cInvT[3] = 0.0f;
		cInvT[4] = 0.0f;  cInvT[5] = 0.0f;  cInvT[6] = -1.0f;  cInvT[7] = 0.0f;
		cInvT[8] = 0.0f;  cInvT[9] = 1.0f;  cInvT[10] = 0.0f;  cInvT[11] = 0.0f;
		cInvT[12] = cx;   cInvT[13] = cz;   cInvT[14] = -cy;   cInvT[15] = 1.0f;

		multiplyMatrix(invRest, 0, cInvT, 0, outPost, 0);
		return true;
	}

	/**
	 * Builds column-major glTF TRS matrix M = T * R * S directly into {@code out[outOffset..outOffset+15]}.
	 */
	static void buildTrsMatrix(float tx, float ty, float tz,
							   float qx, float qy, float qz, float qw,
							   float sx, float sy, float sz,
							   float[] out, int outOffset) {
		float r00 = 1.0f - 2.0f * (qy * qy + qz * qz);
		float r01 = 2.0f * (qx * qy - qz * qw);
		float r02 = 2.0f * (qx * qz + qy * qw);

		float r10 = 2.0f * (qx * qy + qz * qw);
		float r11 = 1.0f - 2.0f * (qx * qx + qz * qz);
		float r12 = 2.0f * (qy * qz - qx * qw);

		float r20 = 2.0f * (qx * qz - qy * qw);
		float r21 = 2.0f * (qy * qz + qx * qw);
		float r22 = 1.0f - 2.0f * (qx * qx + qy * qy);

		out[outOffset]      = r00 * sx;
		out[outOffset + 1]  = r10 * sx;
		out[outOffset + 2]  = r20 * sx;
		out[outOffset + 3]  = 0.0f;

		out[outOffset + 4]  = r01 * sy;
		out[outOffset + 5]  = r11 * sy;
		out[outOffset + 6]  = r21 * sy;
		out[outOffset + 7]  = 0.0f;

		out[outOffset + 8]  = r02 * sz;
		out[outOffset + 9]  = r12 * sz;
		out[outOffset + 10] = r22 * sz;
		out[outOffset + 11] = 0.0f;

		out[outOffset + 12] = tx;
		out[outOffset + 13] = ty;
		out[outOffset + 14] = tz;
		out[outOffset + 15] = 1.0f;
	}

	/**
	 * Multiplies two column-major 4x4 matrices: {@code out = a * b}.
	 * {@code out} must not alias {@code a} or {@code b}.
	 */
	static void multiplyMatrix(float[] a, int aOff, float[] b, int bOff, float[] out, int outOff) {
		float a00 = a[aOff],      a10 = a[aOff + 1],  a20 = a[aOff + 2],  a30 = a[aOff + 3];
		float a01 = a[aOff + 4],  a11 = a[aOff + 5],  a21 = a[aOff + 6],  a31 = a[aOff + 7];
		float a02 = a[aOff + 8],  a12 = a[aOff + 9],  a22 = a[aOff + 10], a32 = a[aOff + 11];
		float a03 = a[aOff + 12], a13 = a[aOff + 13], a23 = a[aOff + 14], a33 = a[aOff + 15];

		float b00 = b[bOff],      b10 = b[bOff + 1],  b20 = b[bOff + 2],  b30 = b[bOff + 3];
		float b01 = b[bOff + 4],  b11 = b[bOff + 5],  b21 = b[bOff + 6],  b31 = b[bOff + 7];
		float b02 = b[bOff + 8],  b12 = b[bOff + 9],  b22 = b[bOff + 10], b32 = b[bOff + 11];
		float b03 = b[bOff + 12], b13 = b[bOff + 13], b23 = b[bOff + 14], b33 = b[bOff + 15];

		out[outOff]      = a00 * b00 + a01 * b10 + a02 * b20 + a03 * b30;
		out[outOff + 1]  = a10 * b00 + a11 * b10 + a12 * b20 + a13 * b30;
		out[outOff + 2]  = a20 * b00 + a21 * b10 + a22 * b20 + a23 * b30;
		out[outOff + 3]  = a30 * b00 + a31 * b10 + a32 * b20 + a33 * b30;

		out[outOff + 4]  = a00 * b01 + a01 * b11 + a02 * b21 + a03 * b31;
		out[outOff + 5]  = a10 * b01 + a11 * b11 + a12 * b21 + a13 * b31;
		out[outOff + 6]  = a20 * b01 + a21 * b11 + a22 * b21 + a23 * b31;
		out[outOff + 7]  = a30 * b01 + a31 * b11 + a32 * b21 + a33 * b31;

		out[outOff + 8]  = a00 * b02 + a01 * b12 + a02 * b22 + a03 * b32;
		out[outOff + 9]  = a10 * b02 + a11 * b12 + a12 * b22 + a13 * b32;
		out[outOff + 10] = a20 * b02 + a21 * b12 + a22 * b22 + a23 * b32;
		out[outOff + 11] = a30 * b02 + a31 * b12 + a32 * b22 + a33 * b32;

		out[outOff + 12] = a00 * b03 + a01 * b13 + a02 * b23 + a03 * b33;
		out[outOff + 13] = a10 * b03 + a11 * b13 + a12 * b23 + a13 * b33;
		out[outOff + 14] = a20 * b03 + a21 * b13 + a22 * b23 + a23 * b33;
		out[outOff + 15] = a30 * b03 + a31 * b13 + a32 * b23 + a33 * b33;
	}

	/**
	 * Inverts a column-major 4x4 matrix. Returns false if singular.
	 */
	static boolean invertMatrix4x4(float[] m, float[] out) {
		float m00 = m[0],  m01 = m[4],  m02 = m[8],  m03 = m[12];
		float m10 = m[1],  m11 = m[5],  m12 = m[9],  m13 = m[13];
		float m20 = m[2],  m21 = m[6],  m22 = m[10], m23 = m[14];
		float m30 = m[3],  m31 = m[7],  m32 = m[11], m33 = m[15];

		float b00 = m00 * m11 - m01 * m10;
		float b01 = m00 * m12 - m02 * m10;
		float b02 = m00 * m13 - m03 * m10;
		float b03 = m01 * m12 - m02 * m11;
		float b04 = m01 * m13 - m03 * m11;
		float b05 = m02 * m13 - m03 * m12;
		float b06 = m20 * m31 - m21 * m30;
		float b07 = m20 * m32 - m22 * m30;
		float b08 = m20 * m33 - m23 * m30;
		float b09 = m21 * m32 - m22 * m31;
		float b10 = m21 * m33 - m23 * m31;
		float b11 = m22 * m33 - m23 * m32;

		float det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06;
		if (Math.abs(det) < 1e-8f) {
			return false;
		}
		float invDet = 1.0f / det;

		out[0]  = ( m11 * b11 - m12 * b10 + m13 * b09) * invDet;
		out[4]  = (-m01 * b11 + m02 * b10 - m03 * b09) * invDet;
		out[8]  = ( m31 * b05 - m32 * b04 + m33 * b03) * invDet;
		out[12] = (-m21 * b05 + m22 * b04 - m23 * b03) * invDet;

		out[1]  = (-m10 * b11 + m12 * b08 - m13 * b07) * invDet;
		out[5]  = ( m00 * b11 - m02 * b08 + m03 * b07) * invDet;
		out[9]  = (-m30 * b05 + m32 * b02 - m33 * b01) * invDet;
		out[13] = ( m20 * b05 - m22 * b02 + m23 * b01) * invDet;

		out[2]  = ( m10 * b10 - m11 * b08 + m13 * b06) * invDet;
		out[6]  = (-m00 * b10 + m01 * b08 - m03 * b06) * invDet;
		out[10] = ( m30 * b04 - m31 * b02 + m33 * b00) * invDet;
		out[14] = (-m20 * b04 + m21 * b02 - m23 * b00) * invDet;

		out[3]  = (-m10 * b09 + m11 * b07 - m12 * b06) * invDet;
		out[7]  = ( m00 * b09 - m01 * b07 + m02 * b06) * invDet;
		out[11] = (-m30 * b03 + m31 * b01 - m32 * b00) * invDet;
		out[15] = ( m20 * b03 - m21 * b01 + m22 * b00) * invDet;

		return true;
	}

	/**
	 * Decomposes a column-major affine 4x4 matrix into TRS (translation, xyzw quaternion, scale).
	 */
	static void decomposeMatrixToTrs(float[] m, float[] outT, float[] outR, float[] outS) {
		outT[0] = m[12];
		outT[1] = m[13];
		outT[2] = m[14];

		float sx = (float) Math.sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]);
		float sy = (float) Math.sqrt(m[4] * m[4] + m[5] * m[5] + m[6] * m[6]);
		float sz = (float) Math.sqrt(m[8] * m[8] + m[9] * m[9] + m[10] * m[10]);

		float det3 = m[0] * (m[5] * m[10] - m[9] * m[6])
				- m[4] * (m[1] * m[10] - m[9] * m[2])
				+ m[8] * (m[1] * m[6] - m[5] * m[2]);
		if (det3 < 0.0f) {
			sx = -sx;
		}

		outS[0] = sx;
		outS[1] = sy;
		outS[2] = sz;

		float r00 = (sx != 0.0f) ? m[0] / sx : 1.0f;
		float r10 = (sx != 0.0f) ? m[1] / sx : 0.0f;
		float r20 = (sx != 0.0f) ? m[2] / sx : 0.0f;

		float r01 = (sy != 0.0f) ? m[4] / sy : 0.0f;
		float r11 = (sy != 0.0f) ? m[5] / sy : 1.0f;
		float r21 = (sy != 0.0f) ? m[6] / sy : 0.0f;

		float r02 = (sz != 0.0f) ? m[8] / sz : 0.0f;
		float r12 = (sz != 0.0f) ? m[9] / sz : 0.0f;
		float r22 = (sz != 0.0f) ? m[10] / sz : 1.0f;

		float trace = r00 + r11 + r22;
		float qx, qy, qz, qw;
		if (trace > 0.0f) {
			float s = (float) Math.sqrt(trace + 1.0f) * 2.0f;
			qw = 0.25f * s;
			qx = (r21 - r12) / s;
			qy = (r02 - r20) / s;
			qz = (r10 - r01) / s;
		} else if (r00 > r11 && r00 > r22) {
			float s = (float) Math.sqrt(1.0f + r00 - r11 - r22) * 2.0f;
			qw = (r21 - r12) / s;
			qx = 0.25f * s;
			qy = (r01 + r10) / s;
			qz = (r02 + r20) / s;
		} else if (r11 > r22) {
			float s = (float) Math.sqrt(1.0f + r11 - r00 - r22) * 2.0f;
			qw = (r02 - r20) / s;
			qx = (r01 + r10) / s;
			qy = 0.25f * s;
			qz = (r12 + r21) / s;
		} else {
			float s = (float) Math.sqrt(1.0f + r22 - r00 - r11) * 2.0f;
			qw = (r10 - r01) / s;
			qx = (r02 + r20) / s;
			qy = (r12 + r21) / s;
			qz = 0.25f * s;
		}
		float qLen = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
		if (qLen > 1e-6f) {
			outR[0] = qx / qLen;
			outR[1] = qy / qLen;
			outR[2] = qz / qLen;
			outR[3] = qw / qLen;
		} else {
			outR[0] = 0.0f;
			outR[1] = 0.0f;
			outR[2] = 0.0f;
			outR[3] = 1.0f;
		}
	}
}
