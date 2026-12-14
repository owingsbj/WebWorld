package com.gallantrealm.myworld.model;

import java.io.IOException;
import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;

/**
 * A mesh is a shape with an uneven surface which is formed using a grid of values. A mesh can be a box, where only the top is uneven,
 * a cylinder, where the sides are uneven, or a sphere, where the entire surface is uneven.
 */
public class WWMesh extends WWObject {
	static final long serialVersionUID = 1L;

	public static final int BASE_SHAPE_BOX = 0;
	public static final int BASE_SHAPE_CYLINDER = 1;
	public static final int BASE_SHAPE_SPHERE = 2;

	int baseShape;
	public int cellsX = 16;
	public int cellsY = 16;
	private short[][] mesh = new short[cellsX + 1][cellsY + 1];

	public WWMesh() {
		for (int cy = 0; cy <= cellsY; cy++) {
			for (int cx = 0; cx <= cellsX; cx++) {
				mesh[cx][cy] = 5000; // TODO derive from old mesh
			}
		}
	}

	public WWMesh(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
		for (int cy = 0; cy <= cellsY; cy++) {
			for (int cx = 0; cx <= cellsX; cx++) {
				mesh[cx][cy] = 5000; // TODO derive from old mesh
			}
		}
	}

	@Override
	public WWMesh clone() {
		WWMesh clone = (WWMesh) super.clone();
		clone.mesh = mesh.clone();
		clone.invalidateMeshMassProps();
		return clone;
	}

	public final int getBaseShape() {
		return baseShape;
	}

	public final void setBaseShape(int baseShape) {
		this.baseShape = baseShape;
		invalidateMeshMassProps();
		updateRendering();
	}

	public final int getCellsX() {
		return cellsX;
	}

	public final int getCellsY() {
		return cellsY;
	}

	public final void setMeshSize(int cellsX, int cellsY) {
		int oldCellsX = this.cellsX;
		int oldCellsY = this.cellsY;
		short[][] oldmesh = mesh;
		mesh = new short[cellsX + 1][cellsY + 1];
		for (int cy = 0; cy <= cellsY; cy++) {
			for (int cx = 0; cx <= cellsX; cx++) {
				mesh[cx][cy] = 5000; // TODO derive from old mesh
			}
		}
		this.cellsX = cellsX;
		this.cellsY = cellsY;
		invalidateMeshMassProps();
		updateRendering();
	}

	public final void setMeshSize(int[] cells) {
		setMeshSize(cells[0], cells[1]);
	}

	public final float getMeshPoint(int cx, int cy) {
		return mesh[cx][cy] / 10000.0f;
	}

	/**
	 * Set a point on the mesh.  The range is from 0.01 to 1.0.  Any value
	 * outside this range is constrained into the range.
	 */
	public final void setMeshPoint(int cx, int cy, float value) {
		if (value > 1.0f) {
			value = 1.0f;
		} else if (value < 0.01f) {
			value = 0.01f;
		}
		mesh[cx][cy] =  (short)(10000 * value);
		invalidateMeshMassProps();
		updateRendering();
	}

	public final void raiseMeshPoint(int cx, int cy, float value) {
		if (value > getMeshPoint(cx, cy)) {
			setMeshPoint(cx, cy, value);
		}
	}

	public final void lowerMeshPoint(int cx, int cy, float value) {
		if (value < getMeshPoint(cx, cy)) {
			setMeshPoint(cx, cy, value);
		}
	}

	/**
	 * Create a cone.  This slopes flatly to a peak.
	 */
	public final void createCone(float x, float y, float height, float baseSize) {
		for (int cx = Math.round(x - baseSize); cx < x + baseSize; cx++) {
			for (int cy = Math.round(y - baseSize); cy < y + baseSize; cy++) {
				if (cx >= 0 && cx <= cellsX && cy >= 0 && cy <= cellsY) {
					double d = Math.sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y));
					if (d < baseSize) {
						double z =  (baseSize - d)  / baseSize;
						setMeshPoint(cx, cy, (float) (getMeshPoint(cx, cy) + z * height));
					}
				}
			}
		}
	}

	/**
	 * Create a plateau.  This is a flat area with cliffs all around.  With a negative height
	 * it creates a ravine.
	 */
	public final void createPlateau(float x, float y, float height, float baseSize) {
		for (int cx = Math.round(x - baseSize); cx < x + baseSize; cx++) {
			for (int cy = Math.round(y - baseSize); cy < y + baseSize; cy++) {
				if (cx >= 0 && cx <= cellsX && cy >= 0 && cy <= cellsY) {
					double d = Math.sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y));
					if (d < baseSize) {
						setMeshPoint(cx, cy, (float) (getMeshPoint(cx, cy) + height));
					}
				}
			}
		}
	}

	/**
	 * Create a mound.  This is a semispherical bump that quickly ramps up, curves then down.  With
	 * a negative height it creates a bowl.
	 */
	public final void createMound(float x, float y, float height, float baseSize) {
		for (int cx = Math.round(x - baseSize); cx < x + baseSize; cx++) {
			for (int cy = Math.round(y - baseSize); cy < y + baseSize; cy++) {
				if (cx >= 0 && cx <= cellsX && cy >= 0 && cy <= cellsY) {
					double d = Math.sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y));
					if (d < baseSize) {
						double z =  Math.cos(d / baseSize * Math.PI / 2.0);
						setMeshPoint(cx, cy, (float) (getMeshPoint(cx, cy) + z * height));
					}
				}
			}
		}
	}

	/**
	 * Create a hill.  This is a shape that slowly rolls up then slowly rolls down, with no
	 * sharp peak.
	 */
	public final void createHill(float x, float y, float height, float baseSize) {
		for (int cx = Math.round(x - baseSize); cx < x + baseSize; cx++) {
			for (int cy = Math.round(y - baseSize); cy < y + baseSize; cy++) {
				if (cx >= 0 && cx <= cellsX && cy >= 0 && cy <= cellsY) {
					double d = Math.sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y));
					if (d < baseSize) {
						double z =  (Math.cos(d / baseSize * Math.PI) + 1.0) / 0.5;
						setMeshPoint(cx, cy, (float) (getMeshPoint(cx, cy) + z * height));
					}
				}
			}
		}
	}

	/**
	 * Create a peak. This is a shape similar to a mountain top. The sides slope up gradually and a sharp peak is formed at the top.
	 */
	public final void createPeak(float x, float y, float height, float baseSize) {
		for (int cx = Math.round(x - baseSize); cx < x + baseSize; cx++) {
			for (int cy = Math.round(y - baseSize); cy < y + baseSize; cy++) {
				if (cx >= 0 && cx <= cellsX && cy >= 0 && cy <= cellsY) {
					double d = Math.sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y));
					if (d < baseSize) {
						double z =  (baseSize - d) * (baseSize - d)  / baseSize / baseSize;
						setMeshPoint(cx, cy, (float) (getMeshPoint(cx, cy) + z * height));
					}
				}
			}
		}
	}

	@Override
	public void send(DataOutputStreamX os) throws IOException {
		os.writeInt(baseShape);
		os.writeInt(cellsX);
		os.writeInt(cellsY);
		for (int cy = 0; cy <= cellsY; cy++) {
			for (int cx = 0; cx <= cellsX; cx++) {
				os.writeShort(mesh[cx][cy]);
			}
		}
		super.send(os);
	}

	@Override
	public void receive(DataInputStreamX is) throws IOException {
		baseShape = is.readInt();
		cellsX = is.readInt();
		cellsY = is.readInt();
		mesh = new short[cellsX + 1][cellsY + 1];
		for (int cy = 0; cy <= cellsY; cy++) {
			for (int cx = 0; cx <= cellsX; cx++) {
				mesh[cx][cy] = is.readShort();
			}
		}
		super.receive(is);
		invalidateMeshMassProps();
	}

	@Override
	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createMeshRendering(this, worldTime);
	}

	@Override
	public void getPenetration(WWVector point, WWVector position, WWQuaternion rotation, long worldTime, WWVector tempPoint, WWVector penetration) {

		// Anti-transform
		tempPoint.x = point.x;
		tempPoint.y = point.y;
		tempPoint.z = point.z;
		antiTransform(tempPoint, position, rotation, worldTime);

		float absTempPointX = tempPoint.x > 0 ? tempPoint.x : -tempPoint.x;
		float absTempPointY = tempPoint.y > 0 ? tempPoint.y : -tempPoint.y;
		float absTempPointZ = tempPoint.z > 0 ? tempPoint.z : -tempPoint.z;

		// Get possible penetration in each dimension
		float penetrationX = size.x / 2.0f - absTempPointX;
		float penetrationY = size.y / 2.0f - absTempPointY;
		float penetrationZ;
		if (tempPoint.z > -size.z / 2.1f) { // very close to the bottom, so mesh can be very low
			getMeshPenetration(tempPoint, penetration);
			penetrationZ = penetration.z;
		} else {
			penetrationZ = size.z / 2.0f - absTempPointZ;
		}

		// If penetration is not occuring in all dimensions, then the point is not penetrating
		if (penetrationX < 0 || penetrationY < 0 || penetrationZ < 0) {
			penetration.zero();
			return;
		}

		// Choose the dimension with the least penetration as the side that is penetrated
		if (penetrationX < penetrationY && penetrationX < penetrationZ) { // x
			if (tempPoint.x > 0) {
				penetration.set(-penetrationX, 0, 0);
			} else {
				penetration.set(penetrationX, 0, 0);
			}
		} else if (penetrationY < penetrationX && penetrationY < penetrationZ) { // y
			if (tempPoint.y > 0) {
				penetration.set(0, -penetrationY, 0);
			} else {
				penetration.set(0, penetrationY, 0);
			}
		} else { // z
			if (tempPoint.z > -size.z / 2.1f) { // to be very low so mesh points can be near 0
				penetration.scale(-1);
			} else {
				penetration.set(0, 0, penetrationZ);
			}
		}

		rotate(penetration, rotation);
	}

	/**
	 * Determines the penetration of a point into the mesh. This assumes the point is already antitransformed.
	 */
	private final void getMeshPenetration(WWVector point, WWVector penetration) {
		float px = point.x;
		float py = point.y;
		float pz = point.z;

		// Transform the point to the left, back, lower
		px += size.x / 2;
		py += size.y / 2;
		pz += size.z / 2;

		// Scale the point down by the object size to make the calculations easier
		px *= 1 / size.x;
		py *= 1 / size.y;
		pz *= 1 / size.z;

		// Determine the cell that the point is within
		int cellX = (int) (px * cellsX);
		int cellY = (int) (py * cellsY);

		// If not within any cell, then return (zero penetration)
		if (cellX < 0 || cellY < 0 || cellX >= cellsX || cellY >= cellsY) {
			penetration.zero();
			return;
		}

		// Determine the offset within the cell
		float offsetX = px * cellsX - cellX;
		float offsetY = py * cellsY - cellY;

		// Using the four edges of the cell, calculate the penetration
		// See http://mathinsight.org/distance_point_plane
		// Note: Take into account the fact that rendering is using triangle strips. The quads in the mesh
		// are actually specifying triangles.
		float p1 = getMeshPoint(cellX, cellY);
		float p2 = getMeshPoint(cellX + 1, cellY);
		float p3 = getMeshPoint(cellX, cellY + 1);
		float p4 = getMeshPoint(cellX + 1, cellY + 1);

		// 1 - determine the normal (penetration == normal after this)
		if (offsetX + offsetY < 1) {
			penetration.set(size.x / cellsX, 0, size.z * (p2 - p1));
			penetration.cross(0, -size.y / cellsY, size.z * (p3 - p1));
		} else {
			penetration.set(size.x / cellsX, 0, size.z * (p4 - p3));
			penetration.cross(0, -size.y / cellsY, size.z * (p4 - p2));
		}
		penetration.normalize();
		penetration.y *= -1;
		float A = penetration.x;
		float B = penetration.y;
		float C = penetration.z;

		// 2 - determine "D" using p2
		float D = -A * size.x * (cellX + 1) / cellsX - B * size.y * cellY / cellsY - C * size.z * p2;

		// 3 - determine the distance (note that we wanted it to be signed so no abs)
		float distance = (A * size.x * px + B * size.y * py + C * size.z * pz + D) / (float) Math.sqrt(A * A + B * B + C * C);

		penetration.scale(-distance);

		// Note: no need to scale the point back up since sizes were multipled above (so as not to distort penetration vector)
	}

	/**
	 * Determines the value of the mesh at a particular point. This can be used to position objects so they reside on top of the mesh.
	 * 
	 * @param point
	 * @return
	 */
	public final float getMeshValue(WWVector point) {
		// Anti-transform
		WWVector tempPoint = point.clone();
		antiTransform(tempPoint, getPosition(), getRotation(), getWorldTime());
		tempPoint.z = 0;

		float px = tempPoint.x;
		float py = tempPoint.y;
		float pz = tempPoint.z;

		// Transform the point to the left, back, lower
		px += size.x / 2;
		py += size.y / 2;
		pz += size.z / 2;

		// Scale the point down by the object size to make the calculations easier
		px *= 1 / size.x;
		py *= 1 / size.y;
		pz *= 1 / size.z;

		// Determine the cell that the point is within
		int cellX = (int) (px * cellsX);
		int cellY = (int) (py * cellsY);

		// If not within any cell, then return zero
		if (cellX < 0 || cellY < 0 || cellX >= cellsX || cellY >= cellsY) {
			return 0;
		}

		// Determine the offset within the cell
		float offsetX = px * cellsX - cellX;
		float offsetY = py * cellsY - cellY;

		// Using the four edges of the cell, calculate the penetration
		// See http://mathinsight.org/distance_point_plane
		// Note: Take into account the fact that rendering is using triangle strips. The quads in the mesh
		// are actually specifying triangles.
		float p1 = getMeshPoint(cellX, cellY);
		float p2 = getMeshPoint(cellX + 1, cellY);
		float p3 = getMeshPoint(cellX, cellY + 1);
		float p4 = getMeshPoint(cellX + 1, cellY + 1);

		float value;
		if (offsetX + offsetY < 1) { // the triangle using p3, p2, p1
			float zx = p1 * (1.0f - offsetX) + p2 * offsetX;
			value = zx * (1.0f - offsetY) + p3 * offsetY;
		} else { // the triangle using p4, p3, p2
			float zx = p3 * (1.0f - offsetX) + p4 * offsetX;
			value = p2 * (1.0f - offsetY) + zx * offsetY;
		}

		value = (value - 0.5f) * size.z;

		return value;
	}

	/**
	 * Determines the cell (returned in x and y of the vector) at a particular point.
	 * 
	 * @param point
	 * @return
	 */
	public final WWVector getMeshCell(WWVector point) {
		float px = point.x;
		float py = point.y;
		float pz = point.z;

		// Transform the point to the left, back, lower
		px += size.x / 2;
		py += size.y / 2;
		pz += size.z / 2;

		// Scale the point down by the object size to make the calculations easier
		px *= 1 / size.x;
		py *= 1 / size.y;
		pz *= 1 / size.z;

		// Determine the cell that the point is within
		int cellX = (int) (px * cellsX);
		int cellY = (int) (py * cellsY);

		return new WWVector(cellX, cellY, 0);
	}

	private transient boolean normMassPropsValid;
	private transient double normVolume;
	private transient double normComX, normComY, normComZ;
	private transient double normVarX, normVarY, normVarZ;

	private void invalidateMeshMassProps() {
		normMassPropsValid = false;
		invalidateEdgePoints();
	}

	/**
	 * Returns the local-space Z height of the mesh top surface at local coordinates {@code (localX, localY)}.
	 */
	private float getLocalMeshHeight(float localX, float localY) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f || cellsX <= 0 || cellsY <= 0) {
			return 0.0f;
		}
		float px = Math.max(0.0f, Math.min(1.0f, (localX + size.x * 0.5f) / size.x));
		float py = Math.max(0.0f, Math.min(1.0f, (localY + size.y * 0.5f) / size.y));
		int cellX = Math.min(cellsX - 1, Math.max(0, (int) (px * cellsX)));
		int cellY = Math.min(cellsY - 1, Math.max(0, (int) (py * cellsY)));
		float offsetX = Math.max(0.0f, Math.min(1.0f, px * cellsX - cellX));
		float offsetY = Math.max(0.0f, Math.min(1.0f, py * cellsY - cellY));

		float p1 = getMeshPoint(cellX, cellY);
		float p2 = getMeshPoint(cellX + 1, cellY);
		float p3 = getMeshPoint(cellX, cellY + 1);
		float p4 = getMeshPoint(cellX + 1, cellY + 1);

		float value;
		if (offsetX + offsetY < 1.0f) {
			float zx = p1 * (1.0f - offsetX) + p2 * offsetX;
			value = zx * (1.0f - offsetY) + p3 * offsetY;
		} else {
			float zx = p3 * (1.0f - offsetX) + p4 * offsetX;
			value = p2 * (1.0f - offsetY) + zx * offsetY;
		}
		return (value - 0.5f) * size.z;
	}

	@Override
	protected WWVector[] createBaseEdgePoints() {
		WWVector[] pts = super.createBaseEdgePoints();
		if (size.x > 0.0f && size.y > 0.0f && size.z > 0.0f && cellsX > 0 && cellsY > 0) {
			for (WWVector pt : pts) {
				float maxZ = getLocalMeshHeight(pt.x, pt.y);
				if (pt.z > maxZ) {
					pt.z = maxZ;
				}
			}
		}
		return pts;
	}

	@Override
	public boolean getSupportPoint(WWVector localDir, WWVector out) {
		if (!super.getSupportPoint(localDir, out)) {
			return false;
		}
		if (cellsX > 0 && cellsY > 0) {
			float maxZ = getLocalMeshHeight(out.x, out.y);
			if (out.z > maxZ) {
				out.z = maxZ;
			}
		}
		return true;
	}

	private void ensureMeshMassProps() {
		if (normMassPropsValid) {
			return;
		}
		if (cellsX <= 0 || cellsY <= 0) {
			normVolume = 0.0;
			normComX = 0.0;
			normComY = 0.0;
			normComZ = 0.0;
			normVarX = 0.0;
			normVarY = 0.0;
			normVarZ = 0.0;
			normMassPropsValid = true;
			return;
		}

		double dx = 1.0 / cellsX;
		double dy = 1.0 / cellsY;
		double triArea = 0.5 * dx * dy;
		double zBot = -0.5;

		double totalV = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;
		double sumX2 = 0.0, sumY2 = 0.0, sumZ2 = 0.0;

		for (int cy = 0; cy < cellsY; cy++) {
			double y0 = cy * dy - 0.5;
			double y1 = y0 + dy;
			for (int cx = 0; cx < cellsX; cx++) {
				double x0 = cx * dx - 0.5;
				double x1 = x0 + dx;

				double h1 = getMeshPoint(cx, cy);
				double h2 = getMeshPoint(cx + 1, cy);
				double h3 = getMeshPoint(cx, cy + 1);
				double h4 = getMeshPoint(cx + 1, cy + 1);

				// Triangle 1: (x0, y0, h1), (x0 + dx, y0, h2), (x0, y0 + dy, h3)
				{
					double intH = triArea * (h1 + h2 + h3) / 3.0;
					double intUH = triArea * (h1 + 2.0 * h2 + h3) / 12.0;
					double intVH = triArea * (h1 + h2 + 2.0 * h3) / 12.0;
					double intU2H = triArea * (h1 + 3.0 * h2 + h3) / 30.0;
					double intV2H = triArea * (h1 + h2 + 3.0 * h3) / 30.0;
					double intH2 = triArea * (h1 * h1 + h2 * h2 + h3 * h3 + h1 * h2 + h2 * h3 + h3 * h1) / 6.0;
					double intH3 = triArea * (h1 * h1 * h1 + h2 * h2 * h2 + h3 * h3 * h3
							+ h1 * h1 * h2 + h1 * h2 * h2
							+ h2 * h2 * h3 + h2 * h3 * h3
							+ h3 * h3 * h1 + h3 * h1 * h1
							+ h1 * h2 * h3) / 10.0;

					totalV += intH;
					sumX += x0 * intH + dx * intUH;
					sumY += y0 * intH + dy * intVH;
					sumZ += zBot * intH + 0.5 * intH2;
					sumX2 += x0 * x0 * intH + 2.0 * x0 * dx * intUH + dx * dx * intU2H;
					sumY2 += y0 * y0 * intH + 2.0 * y0 * dy * intVH + dy * dy * intV2H;
					sumZ2 += zBot * zBot * intH + zBot * intH2 + intH3 / 3.0;
				}

				// Triangle 2: (x1, y1, h4), (x0, y1, h3), (x1, y0, h2)
				{
					double intH = triArea * (h4 + h3 + h2) / 3.0;
					double intUH = triArea * (h4 + 2.0 * h3 + h2) / 12.0;
					double intVH = triArea * (h4 + h3 + 2.0 * h2) / 12.0;
					double intU2H = triArea * (h4 + 3.0 * h3 + h2) / 30.0;
					double intV2H = triArea * (h4 + h3 + 3.0 * h2) / 30.0;
					double intH2 = triArea * (h4 * h4 + h3 * h3 + h2 * h2 + h4 * h3 + h3 * h2 + h2 * h4) / 6.0;
					double intH3 = triArea * (h4 * h4 * h4 + h3 * h3 * h3 + h2 * h2 * h2
							+ h4 * h4 * h3 + h4 * h3 * h3
							+ h3 * h3 * h2 + h3 * h2 * h2
							+ h2 * h2 * h4 + h2 * h4 * h4
							+ h4 * h3 * h2) / 10.0;

					totalV += intH;
					sumX += x1 * intH - dx * intUH;
					sumY += y1 * intH - dy * intVH;
					sumZ += zBot * intH + 0.5 * intH2;
					sumX2 += x1 * x1 * intH - 2.0 * x1 * dx * intUH + dx * dx * intU2H;
					sumY2 += y1 * y1 * intH - 2.0 * y1 * dy * intVH + dy * dy * intV2H;
					sumZ2 += zBot * zBot * intH + zBot * intH2 + intH3 / 3.0;
				}
			}
		}

		if (totalV <= 0.0) {
			normVolume = 0.0;
			normComX = 0.0;
			normComY = 0.0;
			normComZ = 0.0;
			normVarX = 0.0;
			normVarY = 0.0;
			normVarZ = 0.0;
		} else {
			normVolume = totalV;
			normComX = sumX / totalV;
			normComY = sumY / totalV;
			normComZ = sumZ / totalV;
			normVarX = Math.max(0.0, sumX2 / totalV - normComX * normComX);
			normVarY = Math.max(0.0, sumY2 / totalV - normComY * normComY);
			normVarZ = Math.max(0.0, sumZ2 / totalV - normComZ * normComZ);
		}
		normMassPropsValid = true;
	}

	@Override
	public float getVolume() {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return 0.0f;
		}
		ensureMeshMassProps();
		return (float) (normVolume * size.x * size.y * size.z);
	}

	@Override
	public void getCenterOfMass(WWVector centerOfMass) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			centerOfMass.zero();
			return;
		}
		ensureMeshMassProps();
		centerOfMass.set((float) (normComX * size.x), (float) (normComY * size.y), (float) (normComZ * size.z));
	}

	@Override
	public void getUnitMomentOfInertia(WWVector unitMomentOfInertia) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			unitMomentOfInertia.zero();
			return;
		}
		ensureMeshMassProps();
		double sx2 = (double) size.x * size.x;
		double sy2 = (double) size.y * size.y;
		double sz2 = (double) size.z * size.z;
		double vx = normVarX * sx2;
		double vy = normVarY * sy2;
		double vz = normVarZ * sz2;
		unitMomentOfInertia.set((float) (vy + vz), (float) (vx + vz), (float) (vx + vy));
	}

}
