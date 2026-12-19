package com.gallantrealm.myworld.android.renderer;

import android.opengl.GLES20;
import com.gallantrealm.myworld.model.WWObject;

/**
 * Encapsulates the creation of triangles for a grid surface and the normals and texture coordinates for it.
 */
public class GLGridSurface extends GLSurface {

	int width; // number of vertices wide
	int height; // number of vertices high

	public GLGridSurface(int width, int height) {
		super();
		this.width = width;
		this.height = height;
		this.nvertices = width * height;
		if (nextFreeVertex + nvertices >= MAX_VERTICES) {
			System.err.println("No more free vertices!!!");
			baseVertex = -1;
			return;
		}
		baseVertex = nextFreeVertex;
		nextFreeVertex += nvertices;

		generateTextureCoords(1, 1);
		generateIndices();
	}

	public int getWidth() {
		return width;
	}

	public int getHeight() {
		return height;
	}

	public void getVertex(int x, int y, Point3f point) {
		getVertex(y * width + x, point);
	}

	public float getVertexX(int x, int y) {
		if (baseVertex < 0) return 0;
		int vertex = baseVertex + (y * width + x);
		return halfToFloat(vertices.get(vertex * 3));
	}

	public float getVertexY(int x, int y) {
		if (baseVertex < 0) return 0;
		int vertex = baseVertex + (y * width + x);
		return halfToFloat(vertices.get(vertex * 3 + 1));
	}

	public float getVertexZ(int x, int y) {
		if (baseVertex < 0) return 0;
		int vertex = baseVertex + (y * width + x);
		return halfToFloat(vertices.get(vertex * 3 + 2));
	}

	public void setVertex(int x, int y, float px, float py, float pz) {
		setVertex(y * width + x, px, py, pz);
	}

	public void getNormal(int x, int y, Point3f normal) {
		getNormal(y * width + x, normal);
	}

	public void setNormal(int x, int y, Point3f normal) {
		setNormal(y * width + x, normal);
	}

	public void setTangent(int x, int y, Point3f tangent) {
		setTangent(y * width + x, tangent);
	}

	public void setBitangent(int x, int y, Point3f bitangent) {
		setBitangent(y * width + x, bitangent);
	}

	private void generateIndices() {
		if (baseVertex < 0) return;

		// full set of vertices
		baseIndex = nextFreeIndex;
		boolean newLine = false;
		for (int y = 0; y < height - 1; y++) {
			if (newLine) { // add degenerate triangle
				indices.put(nextFreeIndex, indices.get(nextFreeIndex - 1));
				nextFreeIndex++;
			}
			for (int x = 0; x < width; x++) {
				int vertex = baseVertex + (y * width + x);
				if (newLine) { // add degenerate triangle
					indices.put(nextFreeIndex++, vertex + width);
					newLine = false;
				}
				indices.put(nextFreeIndex++, vertex + width);
				indices.put(nextFreeIndex++, vertex);
			}
			newLine = true;
		}
		nindices = nextFreeIndex - baseIndex;

		// mini set of vertices
		baseIndexMini = nextFreeIndex;
		int xInc = Math.max(width / 16, 1);
		int yInc = Math.max(height / 8, 1);
		newLine = false;
		for (int y = 0; y < height - yInc; y += yInc) {
			if (newLine) {
				indices.put(nextFreeIndex, indices.get(nextFreeIndex - 1));
				nextFreeIndex++;
			}
			for (int x = 0; x < width; x += xInc) {
				int vertex = baseVertex + (y * width + x);
				if (newLine) {
					indices.put(nextFreeIndex++, vertex + yInc * width);
					newLine = false;
				}
				indices.put(nextFreeIndex++, vertex + yInc * width);
				indices.put(nextFreeIndex++, vertex);
			}
			newLine = true;
		}
		nindicesMini = nextFreeIndex - baseIndexMini;

		// micro set of vertices
		baseIndexMicro = nextFreeIndex;
		xInc = Math.max(width / 8, 1);
		yInc = Math.max(height / 4, 1);
		newLine = false;
		for (int y = 0; y < height - yInc; y += yInc) {
			if (newLine) {
				indices.put(nextFreeIndex, indices.get(nextFreeIndex - 1));
				nextFreeIndex++;
			}
			for (int x = 0; x < width; x += xInc) {
				int vertex = baseVertex + (y * width + x);
				if (newLine) {
					indices.put(nextFreeIndex++, vertex + yInc * width);
					newLine = false;
				}
				indices.put(nextFreeIndex++, vertex + yInc * width);
				indices.put(nextFreeIndex++, vertex);
			}
			newLine = true;
		}
		nindicesMicro = nextFreeIndex - baseIndexMicro;

		// nano set of vertices
		baseIndexNano = nextFreeIndex;
		xInc = Math.max(width / 4, 1);
		yInc = Math.max(height / 2, 1);
		newLine = false;
		for (int y = 0; y < height - yInc; y += yInc) {
			if (newLine) {
				indices.put(nextFreeIndex, indices.get(nextFreeIndex - 1));
				nextFreeIndex++;
			}
			for (int x = 0; x < width; x += xInc) {
				int vertex = baseVertex + (y * width + x);
				if (newLine) {
					indices.put(nextFreeIndex++, vertex + yInc * width);
					newLine = false;
				}
				indices.put(nextFreeIndex++, vertex + yInc * width);
				indices.put(nextFreeIndex++, vertex);
			}
			newLine = true;
		}
		nindicesNano = nextFreeIndex - baseIndexNano;

		GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indicesBufferId);
		indices.position(baseIndex);
		GLES20.glBufferSubData(GLES20.GL_ELEMENT_ARRAY_BUFFER, baseIndex * 4, (nextFreeIndex - baseIndex) * 4, indices);
		AndroidRenderer.checkGlError();
	}

	public void generateTextureCoords(float xScale, float yScale) {
		if (baseVertex < 0) return;
		if (width >= 2 && height >= 2) {
			int index = baseVertex;
			for (int y = 0; y < height; y++) {
				float ycoord = 1.0f / (height - 1) * (height - y - 1) - 0.5f;
				for (int x = 0; x < width; x++) {
					float xcoord = 0.5f - 1.0f / (width - 1) * x;
					textureCoords.put(index * 2, floatToHalf(xScale * xcoord));
					textureCoords.put(index * 2 + 1, floatToHalf(yScale * ycoord));
					index++;
				}
			}
		}
		texCoordsNeedUpdating = true;
		needsBufferUpdating = true;
	}

	public void generateTextureCoordsXY(float xScale, float yScale) {
		if (baseVertex < 0) return;
		int index = baseVertex;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				textureCoords.put(index * 2, floatToHalf(xScale * getVertexX(x, y)));
				textureCoords.put(index * 2 + 1, floatToHalf(yScale * getVertexY(x, y)));
				index++;
			}
		}
		texCoordsNeedUpdating = true;
		needsBufferUpdating = true;
	}

	public void generateTextureCoordsXZ(float xScale, float zScale) {
		if (baseVertex < 0) return;
		int index = baseVertex;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				textureCoords.put(index * 2, floatToHalf(xScale * getVertexX(x, y)));
				textureCoords.put(index * 2 + 1, floatToHalf(zScale * getVertexZ(x, y)));
				index++;
			}
		}
		texCoordsNeedUpdating = true;
		needsBufferUpdating = true;
	}

	public void generateTextureCoordsYZ(float yScale, float zScale) {
		if (baseVertex < 0) return;
		int index = baseVertex;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				textureCoords.put(index * 2, floatToHalf(yScale * getVertexY(x, y)));
				textureCoords.put(index * 2 + 1, floatToHalf(zScale * getVertexZ(x, y)));
				index++;
			}
		}
		texCoordsNeedUpdating = true;
		needsBufferUpdating = true;
	}

	public void setTextureCoordinate(int x, int y, float px, float py) {
		setTextureCoordinate(y * width + x, px, py);
	}

	@Override
	public void generateNormals() {
		generateNormals(false, false);
	}

	public void generateNormals(boolean stitchx, boolean stitchy) {
		if (baseVertex < 0) return;
		Point3f p1 = new Point3f();
		Point3f p2 = new Point3f();
		Point3f p3 = new Point3f();
		Point3f p4 = new Point3f();
		Point3f v1 = new Point3f();
		Point3f v2 = new Point3f();
		Point3f normal = new Point3f();

		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				getSafeVertex(x - 1, y, p1, stitchx, stitchy);
				getSafeVertex(x + 1, y, p2, stitchx, stitchy);
				getSafeVertex(x, y - 1, p3, stitchx, stitchy);
				getSafeVertex(x, y + 1, p4, stitchx, stitchy);
				calculateVector(p1, p2, v1);
				calculateVector(p3, p4, v2);

				if (v1.x * v1.x + v1.y * v1.y + v1.z * v1.z < 1e-8f && height > 1) {
					int yOther = (y == 0) ? 1 : (y == height - 1 ? height - 2 : y - 1);
					getSafeVertex(x - 1, yOther, p1, stitchx, stitchy);
					getSafeVertex(x + 1, yOther, p2, stitchx, stitchy);
					calculateVector(p1, p2, v1);
				}

				if (v2.x * v2.x + v2.y * v2.y + v2.z * v2.z < 1e-8f && width > 1) {
					int xOther = (x == 0) ? 1 : (x == width - 1 ? width - 2 : x - 1);
					getSafeVertex(xOther, y - 1, p3, stitchx, stitchy);
					getSafeVertex(xOther, y + 1, p4, stitchx, stitchy);
					calculateVector(p3, p4, v2);
				}

				normalize(v1);
				normalize(v2);
				calculateCrossProduct(v1, v2, normal);
				normalize(normal);

				if (normal.x == 0.0f && normal.y == 0.0f && normal.z == 0.0f) {
					if (y > 0) {
						getNormal(x, y - 1, normal);
					}
					if ((normal.x == 0.0f && normal.y == 0.0f && normal.z == 0.0f) && x > 0) {
						getNormal(x - 1, y, normal);
					}
					if (normal.x == 0.0f && normal.y == 0.0f && normal.z == 0.0f) {
						normal.z = 1.0f;
					}
				}
				setNormal(x, y, normal);
				setTangent(x, y, v1);
				setBitangent(x, y, v2);
			}
		}
	}

	private void getSafeVertex(int x, int y, Point3f p, boolean stitchx, boolean stitchy) {
		if (x < 0) {
			x = stitchx ? Math.max(0, width - 2) : 0;
		} else if (x >= width) {
			x = stitchx ? 1 : width - 1;
		}
		if (y < 0) {
			y = stitchy ? Math.max(0, height - 2) : 0;
		} else if (y >= height) {
			y = stitchy ? 1 : height - 1;
		}
		getVertex(x, y, p);
	}

	private void calculateVector(Point3f p1, Point3f p2, Point3f v) {
		v.x = p2.x - p1.x;
		v.y = p2.y - p1.y;
		v.z = p2.z - p1.z;
	}

	private void calculateCrossProduct(Point3f v1, Point3f v2, Point3f v3) {
		v3.x = v1.y * v2.z - v2.y * v1.z;
		v3.y = v1.z * v2.x - v2.z * v1.x;
		v3.z = v1.x * v2.y - v2.x * v1.y;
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
			shader.drawTriangleStrip(nindices, baseIndex, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		} else if (lod == WWObject.RENDER_LOD_MINI) {
			shader.drawTriangleStrip(nindicesMini, baseIndexMini, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		} else if (lod == WWObject.RENDER_LOD_MICRO) {
			shader.drawTriangleStrip(nindicesMicro, baseIndexMicro, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		} else if (lod == WWObject.RENDER_LOD_NANO) {
			shader.drawTriangleStrip(nindicesNano, baseIndexNano, textureMatrix, r, g, b, a, shininess, fullBright ? 1 : 0);
		}
	}
}
