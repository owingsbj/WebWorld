package com.gallantrealm.myworld.android.renderer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

import android.opengl.GLES20;
import android.opengl.Matrix;
import android.util.Half;

import com.gallantrealm.myworld.model.WWObject;

/**
 * Encapsulates the creation of 3D surface geometry, managing static vertex/index buffers
 * and providing common attributes and drawing routines for subclasses.
 */
public abstract class GLSurface {

	public static final int MAX_VERTICES = 1000000;
	public static final int MAX_POINT_VERTICES = 1000;
	protected static boolean buffersAllocated;
	protected static ShortBuffer vertices;
	protected static FloatBuffer pointVertices;
	protected static ByteBuffer normals;
	protected static ByteBuffer tangents;
	protected static ByteBuffer bitangents;
	protected static ShortBuffer textureCoords;
	protected static ShortBuffer extras;
	protected static IntBuffer indices;
	protected static int nextFreeVertex = 0;
	protected static int nextFreeIndex = 0;

	protected static int verticesBufferId;
	protected static int pointVerticesBufferId;
	protected static int extrasBufferId;
	protected static int normalsBufferId;
	protected static int tangentsBufferId;
	protected static int bitangentsBufferId;
	protected static int textureCoordsBufferId;
	protected static int indicesBufferId;

	public float[] firstVertex = new float[4];
	public float[] sortVec = new float[4];

	@Override
	public boolean equals(Object o) {
		return o instanceof GLSurface && this.sortVec[2] == ((GLSurface)o).sortVec[2];
	}

	@SuppressWarnings("HalfFloat")
	protected static float halfToFloat(short h) {
		return Half.toFloat(h);
	}

	protected static short floatToHalf(float f) {
		return (short)(Half.toHalf(f));
	}

	public static void initializeVertexBuffers() {
		System.out.println(">GLSurface.initializeVertexBuffers");

		if (!buffersAllocated) {
			ByteBuffer bb = ByteBuffer.allocateDirect(MAX_VERTICES * 2 * 3);
			bb.order(ByteOrder.nativeOrder());
			vertices = bb.asShortBuffer();

			bb = ByteBuffer.allocateDirect(MAX_POINT_VERTICES * 4 * 3);
			bb.order(ByteOrder.nativeOrder());
			pointVertices = bb.asFloatBuffer();

			bb = ByteBuffer.allocateDirect(MAX_VERTICES * 1 * 3);
			bb.order(ByteOrder.nativeOrder());
			normals = bb;

			bb = ByteBuffer.allocateDirect(MAX_VERTICES * 1 * 3);
			bb.order(ByteOrder.nativeOrder());
			tangents = bb;

			bb = ByteBuffer.allocateDirect(MAX_VERTICES * 1 * 3);
			bb.order(ByteOrder.nativeOrder());
			bitangents = bb;

			bb = ByteBuffer.allocateDirect(MAX_VERTICES * 2 * 2);
			bb.order(ByteOrder.nativeOrder());
			textureCoords = bb.asShortBuffer();

			bb = ByteBuffer.allocateDirect(MAX_POINT_VERTICES * 2 * 2);
			bb.order(ByteOrder.nativeOrder());
			extras = bb.asShortBuffer();

			bb = ByteBuffer.allocateDirect(MAX_VERTICES * 4 * 6 * 4);
			bb.order(ByteOrder.nativeOrder());
			indices = bb.asIntBuffer();

			int[] bufferIds = new int[8];
			GLES20.glGenBuffers(8, bufferIds, 0);
			verticesBufferId = bufferIds[0];
			normalsBufferId = bufferIds[1];
			tangentsBufferId = bufferIds[2];
			bitangentsBufferId = bufferIds[3];
			textureCoordsBufferId = bufferIds[4];
			indicesBufferId = bufferIds[5];
			pointVerticesBufferId = bufferIds[6];
			extrasBufferId = bufferIds[7];
			buffersAllocated = true;
		}

		vertices.clear();
		normals.clear();
		tangents.clear();
		bitangents.clear();
		textureCoords.clear();
		indices.clear();
		nextFreeVertex = 0;
		nextFreeIndex = 0;

		bindBuffers();

		System.out.println("<GLSurface.initializeVertexBuffers");
	}

	public static void destroyVertexBuffers() {
		System.out.println(">GLSurface.destroyVertexBuffers");

		if (buffersAllocated) {
			GLES20.glDeleteBuffers(8, new int[] { verticesBufferId, normalsBufferId, tangentsBufferId, bitangentsBufferId, textureCoordsBufferId, indicesBufferId, pointVerticesBufferId, extrasBufferId }, 0);

			vertices = null;
			pointVertices = null;
			normals = null;
			tangents = null;
			bitangents = null;
			textureCoords = null;
			extras = null;
			indices = null;

			buffersAllocated = false;
		}

		System.out.println("<GLSurface.destroyVertexBuffers");
	}

	protected static void bindBuffers() {
		System.out.println("GLSurface.bindBuffers");
		AndroidRenderer.ignoreGlError();

		vertices.position(0);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, verticesBufferId);
		GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices.capacity() * 2, vertices, GLES20.GL_DYNAMIC_DRAW);
		AndroidRenderer.checkGlError();

		normals.position(0);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, normalsBufferId);
		GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, normals.capacity(), normals, GLES20.GL_DYNAMIC_DRAW);
		AndroidRenderer.checkGlError();

		tangents.position(0);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, tangentsBufferId);
		GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, tangents.capacity(), tangents, GLES20.GL_DYNAMIC_DRAW);
		AndroidRenderer.checkGlError();

		bitangents.position(0);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bitangentsBufferId);
		GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bitangents.capacity(), bitangents, GLES20.GL_DYNAMIC_DRAW);
		AndroidRenderer.checkGlError();

		textureCoords.position(0);
		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, textureCoordsBufferId);
		GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, textureCoords.capacity() * 2, textureCoords, GLES20.GL_DYNAMIC_DRAW);
		AndroidRenderer.checkGlError();

		indices.position(0);
		GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indicesBufferId);
		GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.capacity() * 4, indices, GLES20.GL_DYNAMIC_DRAW);
		AndroidRenderer.checkGlError();

		Shader.setBuffers(verticesBufferId, normalsBufferId, tangentsBufferId, bitangentsBufferId, textureCoordsBufferId, indicesBufferId, pointVerticesBufferId, pointVertices, extrasBufferId, extras);
	}

	protected int baseVertex;
	protected int nvertices;
	protected int baseIndex;
	protected int nindices;
	protected int baseIndexMini;
	protected int nindicesMini;
	protected int baseIndexMicro;
	protected int nindicesMicro;
	protected int baseIndexNano;
	protected int nindicesNano;
	protected boolean needsBufferUpdating;
	protected boolean texCoordsNeedUpdating = true;

	public GLSurface() {
		if (!buffersAllocated) {
			initializeVertexBuffers();
		}
	}

	public int getVertexCount() {
		return nvertices;
	}

	public void getVertex(int vertex, Point3f point) {
		if (baseVertex < 0) return;
		int idx = baseVertex + vertex;
		point.x = halfToFloat(vertices.get(idx * 3));
		point.y = halfToFloat(vertices.get(idx * 3 + 1));
		point.z = halfToFloat(vertices.get(idx * 3 + 2));
	}

	public void setVertex(int vertex, float px, float py, float pz) {
		if (baseVertex < 0) return;
		int idx = baseVertex + vertex;
		vertices.put(idx * 3, floatToHalf(px));
		vertices.put(idx * 3 + 1, floatToHalf(py));
		vertices.put(idx * 3 + 2, floatToHalf(pz));
		if (vertex == 0) {
			firstVertex[0] = px;
			firstVertex[1] = py;
			firstVertex[2] = pz;
		}
		needsBufferUpdating = true;
	}

	public void setVertex(int vertex, Point3f point) {
		if (point != null) {
			setVertex(vertex, point.x, point.y, point.z);
		}
	}

	public void getNormal(int vertex, Point3f normal) {
		if (baseVertex < 0) return;
		int idx = baseVertex + vertex;
		normal.x = normals.get(idx * 3) / 127.0f;
		normal.y = normals.get(idx * 3 + 1) / 127.0f;
		normal.z = normals.get(idx * 3 + 2) / 127.0f;
	}

	public void setNormal(int vertex, Point3f normal) {
		if (baseVertex < 0) return;
		int idx = baseVertex + vertex;
		normals.put(idx * 3, (byte) (normal.x * 127));
		normals.put(idx * 3 + 1, (byte) (normal.y * 127));
		normals.put(idx * 3 + 2, (byte) (normal.z * 127));
		needsBufferUpdating = true;
	}

	public void setTangent(int vertex, Point3f tangent) {
		if (baseVertex < 0) return;
		int idx = baseVertex + vertex;
		tangents.put(idx * 3, (byte) (tangent.x * 127));
		tangents.put(idx * 3 + 1, (byte) (tangent.y * 127));
		tangents.put(idx * 3 + 2, (byte) (tangent.z * 127));
		needsBufferUpdating = true;
	}

	public void setBitangent(int vertex, Point3f bitangent) {
		if (baseVertex < 0) return;
		int idx = baseVertex + vertex;
		bitangents.put(idx * 3, (byte) (bitangent.x * 127));
		bitangents.put(idx * 3 + 1, (byte) (bitangent.y * 127));
		bitangents.put(idx * 3 + 2, (byte) (bitangent.z * 127));
		needsBufferUpdating = true;
	}

	public void setTextureCoordinate(int vertex, float px, float py) {
		if (baseVertex < 0) return;
		int idx = baseVertex + vertex;
		textureCoords.put(idx * 2, floatToHalf(px));
		textureCoords.put(idx * 2 + 1, floatToHalf(py));
		texCoordsNeedUpdating = true;
		needsBufferUpdating = true;
	}

	public abstract void generateNormals();

	public void adjustTextureCoords(float[] textureMatrix) {
		if (baseVertex < 0) return;
		int index = baseVertex;
		float[] rhsVec = new float[] { 0, 0, 1, 1 };
		float[] resultVec = new float[4];

		for (int i = 0; i < nvertices; i++) {
			rhsVec[0] = halfToFloat(textureCoords.get(index * 2));
			rhsVec[1] = halfToFloat(textureCoords.get(index * 2 + 1));

			Matrix.multiplyMV(resultVec, 0, textureMatrix, 0, rhsVec, 0);

			textureCoords.put(index * 2, floatToHalf(resultVec[0]));
			textureCoords.put(index * 2 + 1, floatToHalf(resultVec[1]));
			index++;
		}
		texCoordsNeedUpdating = true;
		needsBufferUpdating = true;
	}

	protected void updateBuffers() {
		AndroidRenderer.ignoreGlError();

		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, verticesBufferId);
		vertices.position(baseVertex * 3);
		GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, baseVertex * 2 * 3, nvertices * 2 * 3, vertices);
		AndroidRenderer.checkGlError();

		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, normalsBufferId);
		normals.position(baseVertex * 3);
		GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, baseVertex * 1 * 3, nvertices * 1 * 3, normals);
		AndroidRenderer.checkGlError();

		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, tangentsBufferId);
		tangents.position(baseVertex * 3);
		GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, baseVertex * 1 * 3, nvertices * 1 * 3, tangents);
		AndroidRenderer.checkGlError();

		GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, bitangentsBufferId);
		bitangents.position(baseVertex * 3);
		GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, baseVertex * 1 * 3, nvertices * 1 * 3, bitangents);
		AndroidRenderer.checkGlError();

		if (texCoordsNeedUpdating) {
			GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, textureCoordsBufferId);
			textureCoords.position(baseVertex * 2);
			GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, baseVertex * 2 * 2, nvertices * 2 * 2, textureCoords);
			AndroidRenderer.checkGlError();
			textureCoords.position(0);
			texCoordsNeedUpdating = false;
		}

		vertices.position(0);
		normals.position(0);
		tangents.position(0);
		bitangents.position(0);

		needsBufferUpdating = false;
	}

	public abstract void draw(Shader shader, int drawType, float[] textureMatrix, float r, float g, float b, float a, float shininess, boolean fullBright, boolean alphaTest, int lod);
}
