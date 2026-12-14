package com.gallantrealm.myworld.model;

import java.io.IOException;
import java.io.Serializable;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;

/**
 * Represents a cylinder shape. Variants are cones, helixes.
 */
public class WWCylinder extends WWSimpleShape implements Serializable, Cloneable {
	static final long serialVersionUID = 1L;

	static final int NCIRCLE_VERTS = 16;

	public boolean noTopPenetration;
	public boolean noBottomPenetration;
	public boolean noInsidePenetration;
	public boolean noOutsidePenetration;

	public WWCylinder() {
		super();
	}

	public WWCylinder(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
	}

	@Override
	public void send(DataOutputStreamX os) throws IOException {
		os.writeBoolean(noTopPenetration);
		os.writeBoolean(noBottomPenetration);
		os.writeBoolean(noInsidePenetration);
		os.writeBoolean(noOutsidePenetration);
		super.send(os);
	}

	@Override
	public void receive(DataInputStreamX is) throws IOException {
		noTopPenetration = is.readBoolean();
		noBottomPenetration = is.readBoolean();
		noInsidePenetration = is.readBoolean();
		noOutsidePenetration = is.readBoolean();
		super.receive(is);
	}

	@Override
	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createCylinderRendering(this, worldTime);
	}

	@Override
	protected boolean isLocalEdgePointActive(WWVector localPoint) {
		if (hollow <= 0.0f && !hasCutout()) {
			return true;
		}
		if (hollow >= 1.0f || cutoutEnd <= cutoutStart
				|| size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return false;
		}
		float w = localPoint.z / size.z;
		float t = w + 0.5f;
		float fx = 1.0f - taperX * t;
		float fy = 1.0f - taperY * t;
		if (Math.abs(fx) < 1e-6f || Math.abs(fy) < 1e-6f) {
			return hollow <= 0.0f;
		}
		float u = (localPoint.x / size.x - shearX * t) / fx;
		float v = (localPoint.y / size.y - shearY * t) / fy;
		if (hollow > 0.0f && (u * u + v * v) < (0.25f * hollow * hollow - 1e-5f)) {
			return false;
		}
		if (hasCutout() && !isInCutoutUV(u, v)) {
			return false;
		}
		return true;
	}

	@Override
	protected boolean hasHollowInterior() {
		return hollow > 0.0f && size.x > 0.0f && size.y > 0.0f && size.z > 0.0f;
	}

	@Override
	protected boolean getHollowInnerWallDirection(WWVector localPoint, WWVector out) {
		if (hollow <= 0.0f || size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return false;
		}
		if (Math.abs(localPoint.x) > 0.5f * size.x
				|| Math.abs(localPoint.y) > 0.5f * size.y
				|| Math.abs(localPoint.z) > 0.5f * size.z) {
			return false;
		}
		out.set(localPoint.x / (size.x * size.x), localPoint.y / (size.y * size.y), 0.0f);
		return out.length() >= 1e-6f;
	}

	@Override
	public boolean getPreferredContactTangentAxis(WWVector localNormal, WWVector out) {
		if (Math.abs(localNormal.z) < 0.5f) {
			out.set(0.0f, 0.0f, 1.0f);
			return true;
		}
		return false;
	}

	@Override
	public float getRollingResistanceScale(WWVector localNormal, WWVector localRollDir) {
		float maxNormalZ = hasTaperOrShear() ? 0.85f : 0.5f;
		if (Math.abs(localNormal.z) < maxNormalZ && Math.abs(localRollDir.z) < 0.9f) {
			return 1.0f;
		}
		return 0.0f;
	}

	@Override
	public boolean getSupportPoint(WWVector localDir, WWVector out) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f
				|| localDir.isZero() || hollow >= 1.0f || cutoutEnd <= cutoutStart) {
			out.zero();
			return false;
		}
		if (!hasTaperOrShear() && !hasCutout() && twist == 0.0f) {
			float z = (localDir.z > 1e-6f) ? 0.5f * size.z : (localDir.z < -1e-6f ? -0.5f * size.z : 0.0f);
			float ax = localDir.x * size.x;
			float ay = localDir.y * size.y;
			float aLen = (float) Math.sqrt(ax * ax + ay * ay);
			if (aLen > 1e-6f) {
				out.set(0.5f * size.x * (ax / aLen), 0.5f * size.y * (ay / aLen), z);
			} else {
				float r = (hollow > 0.0f) ? 0.25f * (1.0f + hollow) : 0.0f;
				out.set(r * size.x, 0.0f, z);
			}
			return true;
		}

		int nSlices = (twist != 0.0f) ? 9 : 2;
		boolean hasCut = hasCutout();
		boolean hasHollow = hollow > 0.0f;
		float bestDot = -Float.MAX_VALUE;
		float bestX = 0.0f, bestY = 0.0f, bestZ = 0.0f;
		boolean found = false;
		float[] candU = new float[6];
		float[] candV = new float[6];

		for (int s = 0; s < nSlices; s++) {
			float t = (nSlices == 2) ? (float) s : ((float) s / (nSlices - 1));
			float z = (t - 0.5f) * size.z;
			float fx = 1.0f - taperX * t;
			float fy = 1.0f - taperY * t;
			float shx = shearX * t * size.x;
			float shy = shearY * t * size.y;
			boolean hasTw = twist != 0.0f;
			float twAngle = hasTw ? (twist * t * (float) (2.0 * Math.PI)) : 0.0f;
			float cTw = hasTw ? (float) Math.cos(twAngle) : 1.0f;
			float sTw = hasTw ? (float) Math.sin(twAngle) : 0.0f;
			float dxSlice = hasTw ? (cTw * localDir.x - sTw * localDir.y) : localDir.x;
			float dySlice = hasTw ? (sTw * localDir.x + cTw * localDir.y) : localDir.y;

			float ax = dxSlice * size.x * fx;
			float ay = dySlice * size.y * fy;
			float aLen = (float) Math.sqrt(ax * ax + ay * ay);

			int nCand = 0;
			if (aLen > 1e-6f) {
				float uOpt = 0.5f * (ax / aLen);
				float vOpt = 0.5f * (ay / aLen);
				if (!hasCut || isInCutoutUV(uOpt, vOpt)) {
					candU[nCand] = uOpt;
					candV[nCand++] = vOpt;
				}
			} else if (!hasCut) {
				float r = hasHollow ? 0.25f * (1.0f + hollow) : 0.0f;
				candU[nCand] = r;
				candV[nCand++] = 0.0f;
			}
			if (hasCut) {
				double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
				double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
				float uStart = -(float) Math.sin(phiStart);
				float vStart = (float) Math.cos(phiStart);
				float uEnd = -(float) Math.sin(phiEnd);
				float vEnd = (float) Math.cos(phiEnd);
				candU[nCand] = 0.5f * uStart; candV[nCand++] = 0.5f * vStart;
				candU[nCand] = 0.5f * uEnd; candV[nCand++] = 0.5f * vEnd;
				if (hasHollow) {
					candU[nCand] = 0.5f * hollow * uStart; candV[nCand++] = 0.5f * hollow * vStart;
					candU[nCand] = 0.5f * hollow * uEnd; candV[nCand++] = 0.5f * hollow * vEnd;
					if (aLen <= 1e-6f) {
						double phiMid = 0.5 * (phiStart + phiEnd);
						float rMid = 0.25f * (1.0f + hollow);
						candU[nCand] = -rMid * (float) Math.sin(phiMid);
						candV[nCand++] = rMid * (float) Math.cos(phiMid);
					}
				} else {
					candU[nCand] = 0.0f;
					candV[nCand++] = 0.0f;
				}
			}

			for (int k = 0; k < nCand; k++) {
				float x = size.x * fx * candU[k] + shx;
				float y = size.y * fy * candV[k] + shy;
				if (hasTw) {
					float rx = cTw * x + sTw * y;
					float ry = cTw * y - sTw * x;
					x = rx;
					y = ry;
				}
				float dot = x * localDir.x + y * localDir.y + z * localDir.z;
				if (!found || dot > bestDot) {
					bestDot = dot;
					bestX = x;
					bestY = y;
					bestZ = z;
					found = true;
				}
			}
		}

		if (found) {
			out.set(bestX, bestY, bestZ);
			return true;
		}
		out.zero();
		return false;
	}

	/**
	 * Creates the unmodified array of points describing the edges of the cylinder
	 */
	@Override
	protected WWVector[] createBaseEdgePoints() {
		float sx2 = size.x / 2.0f;
		float sy2 = size.y / 2.0f;
		float sz2 = size.z / 2.0f;
		float invSqrt2 = 0.70710678f; // 1 / sqrt(2)
		return new WWVector[] {
				// - six center side points, starting with base, then front (for speed)
				new WWVector(0, 0, -sz2), new WWVector(0, -sy2, 0), new WWVector(sx2, 0, 0), new WWVector(-sx2, 0, 0), new WWVector(0, sy2, 0), new WWVector(0, 0, sz2),
				// - eight corners
				new WWVector(invSqrt2 * sx2, invSqrt2 * sy2, sz2), new WWVector(-invSqrt2 * sx2, invSqrt2 * sy2, sz2), new WWVector(invSqrt2 * sx2, -invSqrt2 * sy2, sz2), new WWVector(-invSqrt2 * sx2, -invSqrt2 * sy2, sz2), new WWVector(invSqrt2 * sx2, invSqrt2 * sy2, -sz2), new WWVector(-invSqrt2 * sx2, invSqrt2 * sy2, -sz2), new WWVector(invSqrt2 * sx2, -invSqrt2 * sy2, -sz2), new WWVector(-invSqrt2 * sx2, -invSqrt2 * sy2, -sz2),
				// - twelve half edge points
				new WWVector(invSqrt2 * sx2, invSqrt2 * sy2, 0), new WWVector(-invSqrt2 * sx2, invSqrt2 * sy2, 0), new WWVector(invSqrt2 * sx2, -invSqrt2 * sy2, 0), new WWVector(-invSqrt2 * sx2, -invSqrt2 * sy2, 0), new WWVector(sx2, 0, sz2), new WWVector(-sx2, 0, sz2), new WWVector(sx2, 0, -sz2), new WWVector(-sx2, 0, -sz2), new WWVector(0, sy2, sz2), new WWVector(0, -sy2, sz2), new WWVector(0, sy2, -sz2), new WWVector(0, -sy2, -sz2) };
	}

	@Override
	protected WWVector[] createExtraOverlapPoints() {
		if ((hollow <= 0.0f && !hasCutout()) || hollow >= 1.0f || cutoutEnd <= cutoutStart
				|| size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return null;
		}
		java.util.ArrayList<WWVector> pts = new java.util.ArrayList<WWVector>();
		float sz2 = 0.5f * size.z;
		boolean hasHollow = hollow > 0.0f;
		boolean hasCut = hasCutout();
		float[] zs = { -sz2, sz2, 0.0f };
		float[] radii = hasHollow
				? new float[] { 0.5f, 0.25f * (1.0f + hollow), 0.5f * hollow }
				: new float[] { 0.5f };
		final int nAng = 32;
		for (int zIdx = 0; zIdx < zs.length; zIdx++) {
			float z = zs[zIdx];
			int step = (zIdx == 2) ? 2 : 1; // 16 angles at mid-height, 32 angles on top/bottom rims
			for (int i = 0; i < nAng; i += step) {
				if (zIdx < 2 && (i % 4 == 0)) {
					// Outer perimeter multiples of 45 deg are already in base edgePoints
					if (!hasHollow) {
						continue;
					}
				}
				double ang = i * (2.0 * Math.PI / nAng);
				float cosA = (float) Math.cos(ang);
				float sinA = (float) Math.sin(ang);
				if (hasCut && !isInCutoutUV(0.5f * cosA, 0.5f * sinA)) {
					continue;
				}
				for (int rIdx = 0; rIdx < radii.length; rIdx++) {
					if (zIdx < 2 && rIdx == 0 && (i % 4 == 0)) {
						continue;
					}
					if (zIdx == 2 && rIdx == 1) {
						continue;
					}
					float r = radii[rIdx];
					WWVector p = new WWVector(r * cosA * size.x, r * sinA * size.y, z);
					applyEdgePointModifiers(p);
					pts.add(p);
				}
			}
		}
		if (hasCut) {
			double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
			double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
			double[] phis = { phiStart, phiEnd };
			for (double phi : phis) {
				float uDir = -(float) Math.sin(phi);
				float vDir = (float) Math.cos(phi);
				for (float z : new float[] { -sz2, sz2 }) {
					for (float r : radii) {
						WWVector p = new WWVector(r * uDir * size.x, r * vDir * size.y, z);
						applyEdgePointModifiers(p);
						pts.add(p);
					}
				}
			}
		}
		return pts.isEmpty() ? null : pts.toArray(new WWVector[0]);
	}

	/**
	 * Returns a vector giving the amount of penetration of a point within the object, or null if the point does not
	 * penetrate.
	 */
	@Override
	public void getPenetration(WWVector point, WWVector position, WWQuaternion rotation, long worldTime, WWVector tempPoint, WWVector penetration) {

		// Anti-transform
		tempPoint.x = point.x;
		tempPoint.y = point.y;
		tempPoint.z = point.z;
		antiTransform(tempPoint, position, rotation, worldTime);

		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			penetration.zero();
			return;
		}

		if (hasTaperOrShear()) {
			float w = tempPoint.z / size.z;
			if (w >= 0.5f || w <= -0.5f) {
				penetration.zero();
				return;
			}
			float t = w + 0.5f;
			float fx = 1.0f - taperX * t;
			float fy = 1.0f - taperY * t;
			if (Math.abs(fx) < 1e-6f || Math.abs(fy) < 1e-6f) {
				penetration.zero();
				return;
			}
			float u = (tempPoint.x / size.x - shearX * t) / fx;
			float v = (tempPoint.y / size.y - shearY * t) / fy;
			float radiusDistanceSquared = u * u + v * v;
			if (radiusDistanceSquared >= 0.25f) {
				penetration.zero();
				return;
			}
			float radiusDistance = (float) Math.sqrt(radiusDistanceSquared);
			if (hollow > 0.0f && radiusDistance < hollow / 2.0f) {
				penetration.zero();
				return;
			}
			if (cutoutStart != 0.0f || cutoutEnd != 1.0f) {
				float theta = FastMath.atan2(u, v);
				float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
				if (cutPoint < cutoutStart || cutPoint > cutoutEnd) {
					penetration.zero();
					return;
				}
			}

			float bestD = Float.MAX_VALUE;
			float bestPx = 0.0f;
			float bestPy = 0.0f;
			float bestPz = 0.0f;

			// Top and bottom flat caps
			if (!noTopPenetration) {
				float dTop = (0.5f - w) * size.z;
				if (dTop < bestD) {
					bestD = dTop;
					bestPx = 0.0f;
					bestPy = 0.0f;
					bestPz = -dTop;
				}
			}
			if (!noBottomPenetration) {
				float dBottom = (w + 0.5f) * size.z;
				if (dBottom < bestD) {
					bestD = dBottom;
					bestPx = 0.0f;
					bestPy = 0.0f;
					bestPz = dBottom;
				}
			}

			float uDir, vDir;
			if (radiusDistance > 0.00001f) {
				uDir = u / radiusDistance;
				vDir = v / radiusDistance;
			} else if (size.x * Math.abs(fx) <= size.y * Math.abs(fy)) {
				uDir = 1.0f;
				vDir = 0.0f;
			} else {
				uDir = 0.0f;
				vDir = 1.0f;
			}

			// Outer tapered/sheared lateral surface
			if (!noOutsidePenetration) {
				float uBound = 0.5f * uDir;
				float vBound = 0.5f * vDir;
				float nx = uDir / (size.x * fx);
				float ny = vDir / (size.y * fy);
				float nz = uDir * (taperX * uBound - shearX) / (size.z * fx)
						+ vDir * (taperY * vBound - shearY) / (size.z * fy);
				float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
				float dOutside = (0.5f - radiusDistance) / nLen;
				if (dOutside < bestD) {
					bestD = dOutside;
					float scale = -dOutside / nLen;
					bestPx = nx * scale;
					bestPy = ny * scale;
					bestPz = nz * scale;
				}
			}

			// Inner hollow lateral surface
			if (!noInsidePenetration && hollow > 0.0f) {
				float rIn = 0.5f * hollow;
				float uIn = rIn * uDir;
				float vIn = rIn * vDir;
				float inx = -uDir / (size.x * fx);
				float iny = -vDir / (size.y * fy);
				float inz = -uDir * (taperX * uIn - shearX) / (size.z * fx)
						- vDir * (taperY * vIn - shearY) / (size.z * fy);
				float inLen = (float) Math.sqrt(inx * inx + iny * iny + inz * inz);
				float dInside = (radiusDistance - rIn) / inLen;
				if (dInside < bestD) {
					bestD = dInside;
					float scale = -dInside / inLen;
					bestPx = inx * scale;
					bestPy = iny * scale;
					bestPz = inz * scale;
				}
			}

			if (bestD < Float.MAX_VALUE) {
				penetration.set(bestPx, bestPy, bestPz);
				rotate(penetration, rotation);
			} else {
				penetration.zero();
			}
			return;
		}

		// Scale the point down to unit scale, just to make it easier
		float u = tempPoint.x / size.x;
		float v = tempPoint.y / size.y;
		float w = tempPoint.z / size.z;

		// Determine the radius distance. This is the distance to the center of the cylinder
		float radiusDistanceSquared = u * u + v * v;

		// Doesn't overlap if x,y is > 0.5 from center or z is > 0.5 from center
		if (radiusDistanceSquared >= 0.25f || w >= 0.5f || w <= -0.5f) {
			penetration.zero();
			return;
		}

		float radiusDistance = (float) Math.sqrt(radiusDistanceSquared);

		// Doesnt overlap if x,y is < hollow point
		if (radiusDistance < hollow / 2.0f) {
			penetration.zero();
			return;
		}

		// Doesnt overlap if x,y is in cutout area
		if (cutoutStart != 0 || cutoutEnd != 1) {
			float theta = FastMath.atan2(u, v);
			float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
			if (cutPoint < cutoutStart || cutPoint > cutoutEnd) {
				penetration.zero();
				return;
			}
		}

		float bestD = Float.MAX_VALUE;
		float bestPx = 0.0f;
		float bestPy = 0.0f;
		float bestPz = 0.0f;

		if (!noTopPenetration) {
			float dTop = (0.5f - w) * size.z;
			if (dTop < bestD) {
				bestD = dTop;
				bestPx = 0.0f;
				bestPy = 0.0f;
				bestPz = -dTop;
			}
		}
		if (!noBottomPenetration) {
			float dBottom = (w + 0.5f) * size.z;
			if (dBottom < bestD) {
				bestD = dBottom;
				bestPx = 0.0f;
				bestPy = 0.0f;
				bestPz = dBottom;
			}
		}

		float uDir, vDir;
		if (radiusDistance > 0.00001f) {
			uDir = u / radiusDistance;
			vDir = v / radiusDistance;
		} else if (size.x <= size.y) {
			uDir = 1.0f;
			vDir = 0.0f;
		} else {
			uDir = 0.0f;
			vDir = 1.0f;
		}

		float nx = uDir / size.x;
		float ny = vDir / size.y;
		float nLen = (float) Math.sqrt(nx * nx + ny * ny);

		if (!noOutsidePenetration) {
			float dOutside = (0.5f - radiusDistance) / nLen;
			if (dOutside < bestD) {
				bestD = dOutside;
				float scale = -dOutside / nLen;
				bestPx = nx * scale;
				bestPy = ny * scale;
				bestPz = 0.0f;
			}
		}
		if (!noInsidePenetration && hollow > 0.0f) {
			float dInside = (radiusDistance - 0.5f * hollow) / nLen;
			if (dInside < bestD) {
				bestD = dInside;
				float scale = dInside / nLen;
				bestPx = nx * scale;
				bestPy = ny * scale;
				bestPz = 0.0f;
			}
		}

		if (bestD < Float.MAX_VALUE) {
			penetration.set(bestPx, bestPy, bestPz);
			rotate(penetration, rotation);
		} else {
			penetration.zero();
		}
	}

	@Override
	public float getVolume() {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return 0.0f;
		}
		if (!hasShapeModifiers()) {
			return (float) (Math.PI * 0.25 * size.x * size.y * size.z);
		}
		ensureCylinderMassProperties();
		return cachedVolume;
	}

	@Override
	public void getCenterOfMass(WWVector centerOfMass) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f || !hasShapeModifiers()) {
			centerOfMass.zero();
			return;
		}
		ensureCylinderMassProperties();
		centerOfMass.set(cachedComX, cachedComY, cachedComZ);
	}

	@Override
	public void getUnitMomentOfInertia(WWVector unitMomentOfInertia) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			unitMomentOfInertia.zero();
			return;
		}
		if (!hasShapeModifiers()) {
			float sx2 = size.x * size.x;
			float sy2 = size.y * size.y;
			float sz2 = size.z * size.z;
			unitMomentOfInertia.set(sy2 / 16.0f + sz2 / 12.0f, sx2 / 16.0f + sz2 / 12.0f, (sx2 + sy2) / 16.0f);
			return;
		}
		ensureCylinderMassProperties();
		unitMomentOfInertia.set(cachedUnitIx, cachedUnitIy, cachedUnitIz);
	}

	private void ensureCylinderMassProperties() {
		if (isMassPropsCacheValid()) {
			return;
		}
		double h = Math.max(0.0, Math.min(hollow, 1.0));
		double cs = Math.max(0.0, Math.min(cutoutStart, 1.0));
		double ce = Math.max(0.0, Math.min(cutoutEnd, 1.0));
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f || h >= 1.0 || ce <= cs) {
			storeMassPropsCache(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
			return;
		}
		double h2 = h * h;
		double h3 = h2 * h;
		double h4 = h3 * h;
		double phi1 = 2.0 * Math.PI * cs;
		double phi2 = 2.0 * Math.PI * ce;
		double dPhi = phi2 - phi1;

		double m0 = 0.125 * (1.0 - h2) * dPhi;
		double mu = ((1.0 - h3) / 24.0) * (Math.cos(phi2) - Math.cos(phi1));
		double mv = ((1.0 - h3) / 24.0) * (Math.sin(phi2) - Math.sin(phi1));
		double sin2Diff = Math.sin(2.0 * phi2) - Math.sin(2.0 * phi1);
		double cos2Diff = Math.cos(2.0 * phi2) - Math.cos(2.0 * phi1);
		double muu = ((1.0 - h4) / 64.0) * (0.5 * dPhi - 0.25 * sin2Diff);
		double mvv = ((1.0 - h4) / 64.0) * (0.5 * dPhi + 0.25 * sin2Diff);
		double muv = ((1.0 - h4) / 64.0) * (0.25 * cos2Diff);

		integrateExtrudedCrossSection(m0, mu, mv, muu, mvv, muv);
	}

	@Override
	public float getProjectedArea(WWVector localDir) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f || localDir.isZero()
				|| hollow >= 1.0f || cutoutEnd <= cutoutStart) {
			return 0.0f;
		}
		float len = localDir.length();
		if (len <= 1e-6f) {
			return 0.0f;
		}
		float dx = localDir.x / len;
		float dy = localDir.y / len;
		float dz = Math.abs(localDir.z) / len;
		float a = 0.5f * size.x;
		float b = 0.5f * size.y;
		float h = Math.max(0.0f, Math.min(hollow, 1.0f));
		float cutSpan = Math.max(0.0f, Math.min(cutoutEnd, 1.0f) - Math.max(0.0f, cutoutStart));
		float fxMid = Math.max(0.1f, Math.abs(1.0f - 0.5f * taperX));
		float fyMid = Math.max(0.1f, Math.abs(1.0f - 0.5f * taperY));
		float endArea = (float) (Math.PI * a * b * (1.0f - h * h) * cutSpan * fxMid * fyMid);
		float sideArea = 2.0f * size.z * (float) Math.sqrt((a * fxMid * dy) * (a * fxMid * dy) + (b * fyMid * dx) * (b * fyMid * dx));
		if (cutSpan < 0.5f) {
			sideArea *= (0.5f + cutSpan);
		}
		return dz * endArea + sideArea;
	}

	@Override
	public float getSubmergedProperties(WWVector localUp, float hMin, float hMax, WWVector outCenterOfBuoyancy) {
		outCenterOfBuoyancy.zero();
		double sx = size.x;
		double sy = size.y;
		double sz = size.z;
		if (sx <= 0.0 || sy <= 0.0 || sz <= 0.0 || hMax <= hMin
				|| hollow >= 1.0f || cutoutEnd <= cutoutStart) {
			return 0.0f;
		}

		WWVector sup = new WWVector();
		float pMaxEst = Float.MAX_VALUE;
		float pMinEst = -Float.MAX_VALUE;
		if (getSupportPoint(localUp, sup)) {
			pMaxEst = sup.dot(localUp);
		}
		WWVector negUp = new WWVector(-localUp.x, -localUp.y, -localUp.z);
		if (getSupportPoint(negUp, sup)) {
			pMinEst = sup.dot(localUp);
		}
		float margin = (twist != 0.0f) ? Math.max(1e-3f, 0.01f * extent) : 1e-4f;
		if (pMinEst <= pMaxEst) {
			if (hMax <= pMinEst - margin || hMin >= pMaxEst + margin) {
				return 0.0f;
			}
			if (hMin <= pMinEst - margin && hMax >= pMaxEst + margin) {
				getCenterOfMass(outCenterOfBuoyancy);
				return getVolume();
			}
		}

		double nx = localUp.x;
		double ny = localUp.y;
		double nz = localUp.z;
		double h = Math.max(0.0, Math.min(hollow, 1.0));
		double totalV = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;

		if (!hasCutout() && twist == 0.0f) {
			if (!hasTaperOrShear()) {
				// Standard or hollow elliptical cylinder: exact sub-interval split along t in [0, 1]
				double a = 0.5 * sx;
				double b = 0.5 * sy;
				double rProj = Math.hypot(a * nx, b * ny);
				double[] breaks = new double[6];
				int nb = 0;
				breaks[nb++] = 0.0;
				breaks[nb++] = 1.0;
				if (Math.abs(nz * sz) > 1e-7) {
					double invNzSz = 1.0 / (nz * sz);
					double[] crit = {
							0.5 + (hMin - rProj) * invNzSz,
							0.5 + (hMin + rProj) * invNzSz,
							0.5 + (hMax - rProj) * invNzSz,
							0.5 + (hMax + rProj) * invNzSz
					};
					for (double c : crit) {
						if (c > 1e-7 && c < 1.0 - 1e-7) {
							breaks[nb++] = c;
						}
					}
				}
				java.util.Arrays.sort(breaks, 0, nb);

				double kx = (rProj > 1e-9) ? (a * nx / rProj) : 1.0;
				double ky = (rProj > 1e-9) ? (b * ny / rProj) : 0.0;

				for (int seg = 0; seg + 1 < nb; seg++) {
					double t0 = breaks[seg];
					double t1 = breaks[seg + 1];
					double dtSeg = t1 - t0;
					if (dtSeg <= 1e-8) {
						continue;
					}
					double tMid = 0.5 * (t0 + t1);
					double zMid = (tMid - 0.5) * sz;
					double d0Mid = zMid * nz;
					if (d0Mid + rProj <= hMin - 1e-7 || d0Mid - rProj >= hMax + 1e-7) {
						continue;
					}
					if (d0Mid - rProj >= hMin - 1e-7 && d0Mid + rProj <= hMax + 1e-7) {
						double dz = dtSeg * sz;
						double dV = Math.PI * a * b * (1.0 - h * h) * dz;
						totalV += dV;
						sumZ += dV * zMid;
						continue;
					}
					for (int i = 0; i < 8; i++) {
						double t = t0 + GL8_T[i] * dtSeg;
						double dz = GL8_W[i] * dtSeg * sz;
						double z = (t - 0.5) * sz;
						double d0 = z * nz;
						double areaNorm, momK;
						if (rProj <= 1e-9) {
							if (d0 >= hMin && d0 <= hMax) {
								areaNorm = Math.PI * (1.0 - h * h);
								momK = 0.0;
							} else {
								continue;
							}
						} else {
							double sMin = Math.max(-1.0, Math.min(1.0, (hMin - d0) / rProj));
							double sMax = Math.max(-1.0, Math.min(1.0, (hMax - d0) / rProj));
							if (sMax <= sMin) {
								continue;
							}
							areaNorm = (Math.acos(-sMax) + sMax * Math.sqrt(Math.max(0.0, 1.0 - sMax * sMax)))
									- (Math.acos(-sMin) + sMin * Math.sqrt(Math.max(0.0, 1.0 - sMin * sMin)));
							double omMax = Math.max(0.0, 1.0 - sMax * sMax);
							double omMin = Math.max(0.0, 1.0 - sMin * sMin);
							momK = -(2.0 / 3.0) * (omMax * Math.sqrt(omMax) - omMin * Math.sqrt(omMin));
							if (h > 0.0) {
								double sMinIn = Math.max(-1.0, Math.min(1.0, (hMin - d0) / (rProj * h)));
								double sMaxIn = Math.max(-1.0, Math.min(1.0, (hMax - d0) / (rProj * h)));
								if (sMaxIn > sMinIn) {
									double aIn = (Math.acos(-sMaxIn) + sMaxIn * Math.sqrt(Math.max(0.0, 1.0 - sMaxIn * sMaxIn)))
											- (Math.acos(-sMinIn) + sMinIn * Math.sqrt(Math.max(0.0, 1.0 - sMinIn * sMinIn)));
									double omMaxIn = Math.max(0.0, 1.0 - sMaxIn * sMaxIn);
									double omMinIn = Math.max(0.0, 1.0 - sMinIn * sMinIn);
									double mIn = -(2.0 / 3.0) * (omMaxIn * Math.sqrt(omMaxIn) - omMinIn * Math.sqrt(omMinIn));
									areaNorm -= h * h * aIn;
									momK -= h * h * h * mIn;
								}
							}
						}
						double dV = a * b * areaNorm * dz;
						totalV += dV;
						sumX += a * b * (a * kx * momK) * dz;
						sumY += a * b * (b * ky * momK) * dz;
						sumZ += dV * z;
					}
				}
			} else {
				// Tapered / sheared cylinder (cone, frustum): 3 segments of 8-pt GL along t with exact 2D ellipse clip
				int segments = 3;
				double dtSeg = 1.0 / segments;
				for (int seg = 0; seg < segments; seg++) {
					double t0 = seg * dtSeg;
					for (int i = 0; i < 8; i++) {
						double t = t0 + GL8_T[i] * dtSeg;
						double dz = GL8_W[i] * dtSeg * sz;
						double z = (t - 0.5) * sz;
						double fx = 1.0 - taperX * t;
						double fy = 1.0 - taperY * t;
						double absScale = Math.abs(fx * fy);
						if (absScale <= 1e-12) {
							continue;
						}
						double ax = 0.5 * sx * fx;
						double by = 0.5 * sy * fy;
						double cx = shearX * t * sx;
						double cy = shearY * t * sy;
						double d0 = cx * nx + cy * ny + z * nz;
						double rProj = Math.hypot(ax * nx, by * ny);
						double areaNorm, momK;
						double kx = (rProj > 1e-9) ? (ax * nx / rProj) : 1.0;
						double ky = (rProj > 1e-9) ? (by * ny / rProj) : 0.0;
						if (rProj <= 1e-9) {
							if (d0 >= hMin && d0 <= hMax) {
								areaNorm = Math.PI * (1.0 - h * h);
								momK = 0.0;
							} else {
								continue;
							}
						} else {
							double sMin = Math.max(-1.0, Math.min(1.0, (hMin - d0) / rProj));
							double sMax = Math.max(-1.0, Math.min(1.0, (hMax - d0) / rProj));
							if (sMax <= sMin) {
								continue;
							}
							areaNorm = (Math.acos(-sMax) + sMax * Math.sqrt(Math.max(0.0, 1.0 - sMax * sMax)))
									- (Math.acos(-sMin) + sMin * Math.sqrt(Math.max(0.0, 1.0 - sMin * sMin)));
							double omMax = Math.max(0.0, 1.0 - sMax * sMax);
							double omMin = Math.max(0.0, 1.0 - sMin * sMin);
							momK = -(2.0 / 3.0) * (omMax * Math.sqrt(omMax) - omMin * Math.sqrt(omMin));
							if (h > 0.0) {
								double sMinIn = Math.max(-1.0, Math.min(1.0, (hMin - d0) / (rProj * h)));
								double sMaxIn = Math.max(-1.0, Math.min(1.0, (hMax - d0) / (rProj * h)));
								if (sMaxIn > sMinIn) {
									double aIn = (Math.acos(-sMaxIn) + sMaxIn * Math.sqrt(Math.max(0.0, 1.0 - sMaxIn * sMaxIn)))
											- (Math.acos(-sMinIn) + sMinIn * Math.sqrt(Math.max(0.0, 1.0 - sMinIn * sMinIn)));
									double omMaxIn = Math.max(0.0, 1.0 - sMaxIn * sMaxIn);
									double omMinIn = Math.max(0.0, 1.0 - sMinIn * sMinIn);
									double mIn = -(2.0 / 3.0) * (omMaxIn * Math.sqrt(omMaxIn) - omMinIn * Math.sqrt(omMinIn));
									areaNorm -= h * h * aIn;
									momK -= h * h * h * mIn;
								}
							}
						}
						double ab = 0.25 * sx * sy * absScale;
						double dV = ab * areaNorm * dz;
						totalV += dV;
						sumX += ab * (cx * areaNorm + ax * kx * momK) * dz;
						sumY += ab * (cy * areaNorm + by * ky * momK) * dz;
						sumZ += dV * z;
					}
				}
			}
		} else {
			// Cutout and/or twisted cylinder: GL in (t, rho) + analytical phi arc
			double cs = Math.max(0.0, Math.min(cutoutStart, 1.0));
			double ce = Math.max(0.0, Math.min(cutoutEnd, 1.0));
			double phi1 = 2.0 * Math.PI * cs;
			double phi2 = 2.0 * Math.PI * ce;
			int segments = (twist == 0.0f) ? 2 : Math.max(2, Math.min(16, (int) Math.ceil(Math.abs(twist) * 2.0) + 1));
			double dtSeg = 1.0 / segments;
			double rhoSpan = 1.0 - h;
			double twoPiTwist = twist * 2.0 * Math.PI;
			boolean hasTwist = (twist != 0.0f);
			double[] phiRes = new double[3];

			for (int seg = 0; seg < segments; seg++) {
				double t0 = seg * dtSeg;
				for (int it = 0; it < 8; it++) {
					double t = t0 + GL8_T[it] * dtSeg;
					double dz = GL8_W[it] * dtSeg * sz;
					double z = (t - 0.5) * sz;
					double fx = 1.0 - taperX * t;
					double fy = 1.0 - taperY * t;
					double absScale = Math.abs(fx * fy);
					if (absScale <= 1e-12) {
						continue;
					}
					double shx = shearX * t * sx;
					double shy = shearY * t * sy;
					double twTheta = hasTwist ? (t * twoPiTwist) : 0.0;
					double cTw = hasTwist ? Math.cos(twTheta) : 1.0;
					double sTw = hasTwist ? Math.sin(twTheta) : 0.0;
					double nxEff = hasTwist ? (cTw * nx - sTw * ny) : nx;
					double nyEff = hasTwist ? (sTw * nx + cTw * ny) : ny;
					double c0 = shx * nxEff + shy * nyEff + z * nz;

					for (int ir = 0; ir < 8; ir++) {
						double rho = h + rhoSpan * GL8_T[ir];
						double rNorm = 0.5 * rho;
						double dRho = rhoSpan * GL8_W[ir];
						double cU = sx * fx * rNorm * nxEff;
						double cV = sy * fy * rNorm * nyEff;
						integratePhiArcSlab(c0, cV, -cU, hMin, hMax, phi1, phi2, phiRes);
						if (phiRes[0] <= 0.0) {
							continue;
						}
						double ringScale = 0.25 * sx * sy * absScale * rho * dRho * dz;
						double dV = ringScale * phiRes[0];
						double lx = shx * phiRes[0] + sx * fx * rNorm * phiRes[1];
						double ly = shy * phiRes[0] + sy * fy * rNorm * phiRes[2];
						double wx = hasTwist ? (cTw * lx + sTw * ly) : lx;
						double wy = hasTwist ? (cTw * ly - sTw * lx) : ly;
						totalV += dV;
						sumX += ringScale * wx;
						sumY += ringScale * wy;
						sumZ += dV * z;
					}
				}
			}
		}

		if (totalV <= 1e-12) {
			return 0.0f;
		}
		outCenterOfBuoyancy.set((float) (sumX / totalV), (float) (sumY / totalV), (float) (sumZ / totalV));
		return (float) totalV;
	}
}
