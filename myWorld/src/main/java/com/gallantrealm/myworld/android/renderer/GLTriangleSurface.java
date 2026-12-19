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

	public GLTriangleSurface(int numTriangles) {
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
	}

	public GLTriangleSurface(WWVector[] triangles) {
		this(triangles, null);
	}

	public GLTriangleSurface(WWVector[] triangles, float[] texCoords) {
		this(triangles != null ? triangles.length / 3 : 0);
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
			generateNormals();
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
		if (baseVertex < 0 || triangles == null) return;
		int count = Math.min(nvertices, triangles.length);
		for (int i = 0; i < count; i++) {
			WWVector pt = triangles[i];
			if (pt != null) {
				setVertex(i, pt.x, pt.y, pt.z);
			}
		}
		generateNormals();
	}

	/**
	 * Updates vertex positions in-place from a packed unique-vertex position buffer
	 * ({@code [x0, y0, z0, ...]}) indexed by {@code vertexMap}, without allocating new VBO space,
	 * and regenerates normals.
	 */
	public void updateVertices(float[] positions, int[] vertexMap) {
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
		generateNormals();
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

			v1.x = p1.x - p0.x;
			v1.y = p1.y - p0.y;
			v1.z = p1.z - p0.z;

			v2.x = p2.x - p0.x;
			v2.y = p2.y - p0.y;
			v2.z = p2.z - p0.z;

			normal.x = v1.y * v2.z - v2.y * v1.z;
			normal.y = v1.z * v2.x - v2.z * v1.x;
			normal.z = v1.x * v2.y - v2.x * v1.y;

			normalize(v1);
			normalize(v2);
			normalize(normal);

			if (normal.x == 0.0f && normal.y == 0.0f && normal.z == 0.0f) {
				normal.z = 1.0f;
			}

			for (int j = 0; j < 3; j++) {
				setNormal(base + j, normal);
				setTangent(base + j, v1);
				setBitangent(base + j, v2);
			}
		}
	}

	private void normalize(Point3f v) {
		float mag = (float) Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
		if (mag > 0.00001f) {
			v.x = v.x / mag;
			v.y = v.y / mag;
			v.z = v.z / mag;
		}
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
