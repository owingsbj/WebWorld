package com.gallantrealm.myworld.android.renderer;

import android.opengl.GLES20;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWVector;

/**
 * Encapsulates the creation of triangles for a triangle surface (an array of individual triangles)
 * and the normals and texture coordinates for it.
 */
public class GLTriangleSurface extends GLSurface {

	private final int numTriangles;
	private final Point3f normalP0 = new Point3f();
	private final Point3f normalP1 = new Point3f();
	private final Point3f normalP2 = new Point3f();
	private final Point3f normalV1 = new Point3f();
	private final Point3f normalV2 = new Point3f();
	private final Point3f normalOut = new Point3f();
	private final Point3f tangentOut = new Point3f();
	private final Point3f bitangentOut = new Point3f();

	public GLTriangleSurface(int numTriangles) {
		this(numTriangles, true);
	}

	private GLTriangleSurface(int numTriangles, boolean initDefaultNormals) {
		super();
		this.numTriangles = numTriangles;
		this.nvertices = numTriangles * 3;
		if (nextFreeVertex + nvertices >= MAX_VERTICES) {
			System.err.println("No more free vertices!!!");
			baseVertex = -1;
			return;
		}
		baseVertex = nextFreeVertex;
		nextFreeVertex += nvertices;

		generateIndices();
		generateTextureCoords(1.0f, 1.0f);
		if (initDefaultNormals) {
			fillDefaultNormals();
		}
	}

	public GLTriangleSurface(WWVector[] triangles) {
		this(triangles, null, null);
	}

	public GLTriangleSurface(WWVector[] triangles, float[] texCoords) {
		this(triangles, null, texCoords);
	}

	public GLTriangleSurface(WWVector[] triangles, WWVector[] vertexNormals, float[] texCoords) {
		this(triangles != null ? triangles.length / 3 : 0, false);
		if (triangles != null) {
			int count = Math.min(nvertices, triangles.length);
			for (int i = 0; i < count; i++) {
				if (triangles[i] != null) {
					setVertex(i, triangles[i].x, triangles[i].y, triangles[i].z);
				}
			}
			if (texCoords != null && texCoords.length >= count * 2) {
				for (int i = 0; i < count; i++) {
					setTextureCoordinate(i, texCoords[i * 2], texCoords[i * 2 + 1]);
				}
			}
			setNormals(vertexNormals);
		}
	}

	public int getTriangleCount() {
		return numTriangles;
	}

	public void setTriangle(int triangleIndex, WWVector v1, WWVector v2, WWVector v3) {
		if (triangleIndex < 0 || triangleIndex >= numTriangles) return;
		int base = triangleIndex * 3;
		if (v1 != null) setVertex(base, v1.x, v1.y, v1.z);
		if (v2 != null) setVertex(base + 1, v2.x, v2.y, v2.z);
		if (v3 != null) setVertex(base + 2, v3.x, v3.y, v3.z);
	}

	/**
	 * Updates vertex positions in-place without allocating new VBO space and regenerates normals.
	 */
	public void updateVertices(WWVector[] triangles) {
		updateVertices(triangles, null);
	}

	/**
	 * Updates vertex positions in-place without allocating new VBO space, applying the supplied
	 * per-vertex normals when present (falling back to generated flat face normals otherwise).
	 */
	public void updateVertices(WWVector[] triangles, WWVector[] vertexNormals) {
		if (baseVertex < 0 || triangles == null) return;
		int count = Math.min(nvertices, triangles.length);
		for (int i = 0; i < count; i++) {
			WWVector pt = triangles[i];
			if (pt != null) {
				setVertex(i, pt.x, pt.y, pt.z);
			}
		}
		setNormals(vertexNormals);
	}

	/**
	 * Updates vertex positions in-place from a packed unique-vertex position buffer
	 * ({@code [x0, y0, z0, ...]}) indexed by {@code vertexMap}, without allocating new VBO space,
	 * and regenerates flat face normals.
	 */
	public void updateVertices(float[] positions, int[] vertexMap) {
		updateVertices(positions, null, vertexMap, null);
	}

	/**
	 * Updates vertex positions in-place from a packed unique-vertex position buffer
	 * ({@code [x0, y0, z0, ...]}) and optional packed unique-vertex normal buffer
	 * ({@code [nx0, ny0, nz0, ...]}) indexed by {@code vertexMap}, without allocating new VBO
	 * space. Falls back to generated flat face normals whenever {@code vertexNormals} is
	 * {@code null} or an individual vertex normal is missing/zero.
	 */
	public void updateVertices(float[] positions, float[] vertexNormals, int[] vertexMap, boolean[] flipNormal) {
		if (baseVertex < 0 || positions == null || vertexMap == null) return;
		int count = Math.min(nvertices, vertexMap.length);
		for (int i = 0; i < count; i++) {
			int vi = vertexMap[i];
			if (vi >= 0) {
				int off = vi * 3;
				if (off + 2 < positions.length) {
					setVertex(i, positions[off], positions[off + 1], positions[off + 2]);
				}
			}
		}
		if (vertexNormals == null) {
			generateNormals();
			return;
		}
		applyIndexedNormals(positions, vertexNormals, vertexMap, flipNormal);
	}

	private void applyIndexedNormals(float[] positions, float[] vertexNormals, int[] vertexMap, boolean[] flipNormal) {
		Point3f p0 = normalP0;
		Point3f p1 = normalP1;
		Point3f p2 = normalP2;
		Point3f faceNormal = normalOut;
		Point3f vNormal = tangentOut;
		Point3f tangent = normalV1;
		Point3f bitangent = bitangentOut;

		int mapLen = vertexMap.length;
		int posLen = positions.length;
		int normLen = vertexNormals.length;
		int flipLen = (flipNormal != null) ? flipNormal.length : 0;

		for (int i = 0; i < numTriangles; i++) {
			int base = i * 3;
			int vi0 = (base < mapLen) ? vertexMap[base] : -1;
			int vi1 = (base + 1 < mapLen) ? vertexMap[base + 1] : -1;
			int vi2 = (base + 2 < mapLen) ? vertexMap[base + 2] : -1;

			float p0x, p0y, p0z;
			if (vi0 >= 0 && vi0 * 3 + 2 < posLen) {
				int off = vi0 * 3;
				p0x = positions[off]; p0y = positions[off + 1]; p0z = positions[off + 2];
			} else {
				getVertex(base, p0);
				p0x = p0.x; p0y = p0.y; p0z = p0.z;
			}
			float p1x, p1y, p1z;
			if (vi1 >= 0 && vi1 * 3 + 2 < posLen) {
				int off = vi1 * 3;
				p1x = positions[off]; p1y = positions[off + 1]; p1z = positions[off + 2];
			} else {
				getVertex(base + 1, p1);
				p1x = p1.x; p1y = p1.y; p1z = p1.z;
			}
			float e1x = p1x - p0x;
			float e1y = p1y - p0y;
			float e1z = p1z - p0z;

			float n0x = 0.0f, n0y = 0.0f, n0z = 0.0f;
			boolean hasN0 = false;
			if (vi0 >= 0 && vi0 * 3 + 2 < normLen) {
				int off = vi0 * 3;
				n0x = vertexNormals[off]; n0y = vertexNormals[off + 1]; n0z = vertexNormals[off + 2];
				if (base < flipLen && flipNormal[base]) { n0x = -n0x; n0y = -n0y; n0z = -n0z; }
				hasN0 = (n0x * n0x + n0y * n0y + n0z * n0z) > 1e-10f;
			}

			float n1x = 0.0f, n1y = 0.0f, n1z = 0.0f;
			boolean hasN1 = false;
			if (vi1 >= 0 && vi1 * 3 + 2 < normLen) {
				int off = vi1 * 3;
				n1x = vertexNormals[off]; n1y = vertexNormals[off + 1]; n1z = vertexNormals[off + 2];
				if (base + 1 < flipLen && flipNormal[base + 1]) { n1x = -n1x; n1y = -n1y; n1z = -n1z; }
				hasN1 = (n1x * n1x + n1y * n1y + n1z * n1z) > 1e-10f;
			}

			float n2x = 0.0f, n2y = 0.0f, n2z = 0.0f;
			boolean hasN2 = false;
			if (vi2 >= 0 && vi2 * 3 + 2 < normLen) {
				int off = vi2 * 3;
				n2x = vertexNormals[off]; n2y = vertexNormals[off + 1]; n2z = vertexNormals[off + 2];
				if (base + 2 < flipLen && flipNormal[base + 2]) { n2x = -n2x; n2y = -n2y; n2z = -n2z; }
				hasN2 = (n2x * n2x + n2y * n2y + n2z * n2z) > 1e-10f;
			}

			if (!hasN0 || !hasN1 || !hasN2) {
				float p2x, p2y, p2z;
				if (vi2 >= 0 && vi2 * 3 + 2 < posLen) {
					int off = vi2 * 3;
					p2x = positions[off]; p2y = positions[off + 1]; p2z = positions[off + 2];
				} else {
					getVertex(base + 2, p2);
					p2x = p2.x; p2y = p2.y; p2z = p2.z;
				}
				float e2x = p2x - p0x;
				float e2y = p2y - p0y;
				float e2z = p2z - p0z;
				faceNormal.x = e1y * e2z - e2y * e1z;
				faceNormal.y = e1z * e2x - e2z * e1x;
				faceNormal.z = e1x * e2y - e2x * e1y;
				if (!normalizeSafe(faceNormal)) {
					faceNormal.x = 0.0f;
					faceNormal.y = 0.0f;
					faceNormal.z = 1.0f;
				}
				if (!hasN0) { n0x = faceNormal.x; n0y = faceNormal.y; n0z = faceNormal.z; }
				if (!hasN1) { n1x = faceNormal.x; n1y = faceNormal.y; n1z = faceNormal.z; }
				if (!hasN2) { n2x = faceNormal.x; n2y = faceNormal.y; n2z = faceNormal.z; }
			}

			// Fast path for flat-shaded triangles (identical normals on all 3 corners)
			if (n0x == n1x && n0y == n1y && n0z == n1z && n0x == n2x && n0y == n2y && n0z == n2z) {
				vNormal.x = n0x; vNormal.y = n0y; vNormal.z = n0z;
				if (!normalizeSafe(vNormal)) {
					vNormal.x = 0.0f; vNormal.y = 0.0f; vNormal.z = 1.0f;
				}
				computeOrthonormalBasis(vNormal, e1x, e1y, e1z, tangent, bitangent);
				for (int j = 0; j < 3; j++) {
					setNormal(base + j, vNormal);
					setTangent(base + j, tangent);
					setBitangent(base + j, bitangent);
				}
			} else {
				vNormal.x = n0x; vNormal.y = n0y; vNormal.z = n0z;
				if (!normalizeSafe(vNormal)) { vNormal.x = 0.0f; vNormal.y = 0.0f; vNormal.z = 1.0f; }
				setNormal(base, vNormal);
				computeOrthonormalBasis(vNormal, e1x, e1y, e1z, tangent, bitangent);
				setTangent(base, tangent);
				setBitangent(base, bitangent);

				vNormal.x = n1x; vNormal.y = n1y; vNormal.z = n1z;
				if (!normalizeSafe(vNormal)) { vNormal.x = 0.0f; vNormal.y = 0.0f; vNormal.z = 1.0f; }
				setNormal(base + 1, vNormal);
				computeOrthonormalBasis(vNormal, e1x, e1y, e1z, tangent, bitangent);
				setTangent(base + 1, tangent);
				setBitangent(base + 1, bitangent);

				vNormal.x = n2x; vNormal.y = n2y; vNormal.z = n2z;
				if (!normalizeSafe(vNormal)) { vNormal.x = 0.0f; vNormal.y = 0.0f; vNormal.z = 1.0f; }
				setNormal(base + 2, vNormal);
				computeOrthonormalBasis(vNormal, e1x, e1y, e1z, tangent, bitangent);
				setTangent(base + 2, tangent);
				setBitangent(base + 2, bitangent);
			}
		}
	}

	private void generateIndices() {
		if (baseVertex < 0) return;
		baseIndex = nextFreeIndex;
		for (int i = 0; i < nvertices; i++) {
			indices.put(nextFreeIndex++, baseVertex + i);
		}
		nindices = nextFreeIndex - baseIndex;
		baseIndexMini = baseIndex;
		nindicesMini = nindices;
		baseIndexMicro = baseIndex;
		nindicesMicro = nindices;
		baseIndexNano = baseIndex;
		nindicesNano = nindices;

		GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indicesBufferId);
		indices.position(baseIndex);
		GLES20.glBufferSubData(GLES20.GL_ELEMENT_ARRAY_BUFFER, baseIndex * 4, nindices * 4, indices);
		AndroidRenderer.checkGlError();
	}

	public void generateTextureCoords(float xScale, float yScale) {
		if (baseVertex < 0) return;
		for (int i = 0; i < numTriangles; i++) {
			int idx = baseVertex + i * 3;
			textureCoords.put(idx * 2, floatToHalf(0.0f * xScale));
			textureCoords.put(idx * 2 + 1, floatToHalf(0.0f * yScale));

			textureCoords.put((idx + 1) * 2, floatToHalf(1.0f * xScale));
			textureCoords.put((idx + 1) * 2 + 1, floatToHalf(0.0f * yScale));

			textureCoords.put((idx + 2) * 2, floatToHalf(0.5f * xScale));
			textureCoords.put((idx + 2) * 2 + 1, floatToHalf(1.0f * yScale));
		}
		texCoordsNeedUpdating = true;
		needsBufferUpdating = true;
	}

	private void fillDefaultNormals() {
		if (baseVertex < 0) return;
		Point3f defaultNormal = normalOut;
		Point3f defaultTangent = tangentOut;
		Point3f defaultBitangent = bitangentOut;
		defaultNormal.x = 0.0f;
		defaultNormal.y = 0.0f;
		defaultNormal.z = 1.0f;
		defaultTangent.x = 1.0f;
		defaultTangent.y = 0.0f;
		defaultTangent.z = 0.0f;
		defaultBitangent.x = 0.0f;
		defaultBitangent.y = 1.0f;
		defaultBitangent.z = 0.0f;
		for (int i = 0; i < nvertices; i++) {
			setNormal(i, defaultNormal);
			setTangent(i, defaultTangent);
			setBitangent(i, defaultBitangent);
		}
	}

	/**
	 * Applies per-vertex normals (with orthonormal tangents and bitangents) when provided.
	 * If {@code vertexNormals} is {@code null}/empty, or for any individual vertex whose normal
	 * is missing, zero-length, or non-finite, falls back to the triangle's flat face normal.
	 */
	public void setNormals(WWVector[] vertexNormals) {
		if (baseVertex < 0) return;
		if (vertexNormals == null || vertexNormals.length == 0) {
			generateNormals();
			return;
		}
		Point3f p0 = normalP0;
		Point3f p1 = normalP1;
		Point3f p2 = normalP2;
		Point3f v1 = normalV1;
		Point3f faceNormal = normalOut;
		Point3f vertexNormal = tangentOut;
		Point3f bitangent = bitangentOut;

		for (int i = 0; i < numTriangles; i++) {
			int base = i * 3;
			getVertex(base, p0);
			getVertex(base + 1, p1);
			getVertex(base + 2, p2);

			float e1x = p1.x - p0.x;
			float e1y = p1.y - p0.y;
			float e1z = p1.z - p0.z;

			float e2x = p2.x - p0.x;
			float e2y = p2.y - p0.y;
			float e2z = p2.z - p0.z;

			faceNormal.x = e1y * e2z - e2y * e1z;
			faceNormal.y = e1z * e2x - e2z * e1x;
			faceNormal.z = e1x * e2y - e2x * e1y;
			if (!normalizeSafe(faceNormal)) {
				faceNormal.x = 0.0f;
				faceNormal.y = 0.0f;
				faceNormal.z = 1.0f;
			}

			for (int j = 0; j < 3; j++) {
				int idx = base + j;
				WWVector wn = (idx < vertexNormals.length) ? vertexNormals[idx] : null;
				if (wn != null) {
					vertexNormal.x = wn.x;
					vertexNormal.y = wn.y;
					vertexNormal.z = wn.z;
					if (!normalizeSafe(vertexNormal)) {
						vertexNormal.x = faceNormal.x;
						vertexNormal.y = faceNormal.y;
						vertexNormal.z = faceNormal.z;
					}
				} else {
					vertexNormal.x = faceNormal.x;
					vertexNormal.y = faceNormal.y;
					vertexNormal.z = faceNormal.z;
				}

				setNormal(idx, vertexNormal);
				computeOrthonormalBasis(vertexNormal, e1x, e1y, e1z, v1, bitangent);
				setTangent(idx, v1);
				setBitangent(idx, bitangent);
			}
		}
	}

	@Override
	public void generateNormals() {
		if (baseVertex < 0) return;
		Point3f p0 = normalP0;
		Point3f p1 = normalP1;
		Point3f p2 = normalP2;
		Point3f v1 = normalV1;
		Point3f v2 = normalV2;
		Point3f normal = normalOut;

		for (int i = 0; i < numTriangles; i++) {
			int base = i * 3;
			getVertex(base, p0);
			getVertex(base + 1, p1);
			getVertex(base + 2, p2);

			float e1x = p1.x - p0.x;
			float e1y = p1.y - p0.y;
			float e1z = p1.z - p0.z;

			float e2x = p2.x - p0.x;
			float e2y = p2.y - p0.y;
			float e2z = p2.z - p0.z;

			normal.x = e1y * e2z - e2y * e1z;
			normal.y = e1z * e2x - e2z * e1x;
			normal.z = e1x * e2y - e2x * e1y;

			if (!normalizeSafe(normal)) {
				normal.x = 0.0f;
				normal.y = 0.0f;
				normal.z = 1.0f;
			}

			computeOrthonormalBasis(normal, e1x, e1y, e1z, v1, v2);

			for (int j = 0; j < 3; j++) {
				setNormal(base + j, normal);
				setTangent(base + j, v1);
				setBitangent(base + j, v2);
			}
		}
	}

	private void computeOrthonormalBasis(Point3f normal, float refX, float refY, float refZ,
										 Point3f outTangent, Point3f outBitangent) {
		float dot = refX * normal.x + refY * normal.y + refZ * normal.z;
		outTangent.x = refX - normal.x * dot;
		outTangent.y = refY - normal.y * dot;
		outTangent.z = refZ - normal.z * dot;
		if (!normalizeSafe(outTangent)) {
			float ax, ay, az;
			if (Math.abs(normal.z) < 0.9f) {
				ax = 0.0f; ay = 0.0f; az = 1.0f;
			} else {
				ax = 1.0f; ay = 0.0f; az = 0.0f;
			}
			outTangent.x = ay * normal.z - az * normal.y;
			outTangent.y = az * normal.x - ax * normal.z;
			outTangent.z = ax * normal.y - ay * normal.x;
			if (!normalizeSafe(outTangent)) {
				outTangent.x = 1.0f;
				outTangent.y = 0.0f;
				outTangent.z = 0.0f;
			}
		}
		outBitangent.x = normal.y * outTangent.z - normal.z * outTangent.y;
		outBitangent.y = normal.z * outTangent.x - normal.x * outTangent.z;
		outBitangent.z = normal.x * outTangent.y - normal.y * outTangent.x;
		if (!normalizeSafe(outBitangent)) {
			outBitangent.x = 0.0f;
			outBitangent.y = 1.0f;
			outBitangent.z = 0.0f;
		}
	}

	private boolean normalizeSafe(Point3f v) {
		float mag = (float) Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
		if (mag > 0.00001f && !Float.isInfinite(mag)) {
			v.x = v.x / mag;
			v.y = v.y / mag;
			v.z = v.z / mag;
			return true;
		}
		return false;
	}

	@Override
	public void draw(Shader shader, int drawType, float[] textureMatrix, float r, float g, float b, float a, float shininess, boolean fullBright, boolean alphaTest, int lod) {
		if (baseVertex < 0) return;
		if (needsBufferUpdating) {
			updateBuffers();
		}

		if (lod == WWObject.RENDER_LOD_FULL) {
			shader.drawTriangles(nindices, baseIndex, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		} else if (lod == WWObject.RENDER_LOD_MINI) {
			shader.drawTriangles(nindicesMini, baseIndexMini, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		} else if (lod == WWObject.RENDER_LOD_MICRO) {
			shader.drawTriangles(nindicesMicro, baseIndexMicro, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		} else if (lod == WWObject.RENDER_LOD_NANO) {
			shader.drawTriangles(nindicesNano, baseIndexNano, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		}
	}
}
