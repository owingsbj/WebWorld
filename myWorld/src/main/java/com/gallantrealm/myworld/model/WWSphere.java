package com.gallantrealm.myworld.model;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.client.renderer.IRenderer;

/**
 * Represents a spherical shape. Variants allow for egg shapes, bowls, waterdrop shapes.
 */
public class WWSphere extends WWSimpleShape {
	static final long serialVersionUID = 1L;

	static final int NCIRCLE_VERTS = 16;

	public WWSphere() {
		super();
	}

	public WWSphere(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
	}

	@Override
	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createSphereRendering(this, worldTime);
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
		if (hollow > 0.0f && (u * u + v * v + w * w) < (0.25f * hollow * hollow - 1e-5f)) {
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
		out.set(
				localPoint.x / (size.x * size.x),
				localPoint.y / (size.y * size.y),
				localPoint.z / (size.z * size.z)
		);
		return out.length() >= 1e-6f;
	}

	@Override
	public boolean getRestingPlaneNormal(WWVector localNormal, WWVector out) {
		if (Math.abs((cutoutEnd - cutoutStart) - 0.5f) < 0.01f) {
			float cutAngle = (1.0f - cutoutStart) * 2.0f * (float) Math.PI;
			out.set(
					(float) Math.cos(cutAngle) / Math.max(size.x, 0.001f),
					-(float) Math.sin(cutAngle) / Math.max(size.y, 0.001f),
					0.0f
			).normalize();
			float cutDot = out.dot(localNormal);
			if (Math.abs(cutDot) > 0.99f) {
				if (cutDot < 0.0f) {
					out.negate();
				}
				return true;
			}
		}
		return false;
	}

	@Override
	public float getRollingResistanceScale(WWVector localNormal, WWVector localRollDir) {
		if (Math.abs((cutoutEnd - cutoutStart) - 0.5f) < 0.01f) {
			float cutAngle = (1.0f - cutoutStart) * 2.0f * (float) Math.PI;
			float nx = (float) Math.cos(cutAngle) / Math.max(size.x, 0.001f);
			float ny = -(float) Math.sin(cutAngle) / Math.max(size.y, 0.001f);
			float len = (float) Math.hypot(nx, ny);
			if (len > 1e-6f) {
				float cutDot = (nx * localNormal.x + ny * localNormal.y) / len;
				if (Math.abs(cutDot) > 0.99f) {
					return 0.0f;
				}
			}
		}
		return 1.0f;
	}

	@Override
	public boolean getSupportPoint(WWVector localDir, WWVector out) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f
				|| localDir.isZero() || hollow >= 1.0f || cutoutEnd <= cutoutStart) {
			out.zero();
			return false;
		}
		if (!hasTaperOrShear() && !hasCutout() && twist == 0.0f) {
			float ax = localDir.x * size.x;
			float ay = localDir.y * size.y;
			float az = localDir.z * size.z;
			float len = (float) Math.sqrt(ax * ax + ay * ay + az * az);
			if (len < 1e-7f) {
				out.zero();
				return false;
			}
			out.set(0.5f * size.x * (ax / len), 0.5f * size.y * (ay / len), 0.5f * size.z * (az / len));
			return true;
		}

		if (!hasTaperOrShear() && twist == 0.0f) {
			float ax = localDir.x * size.x;
			float ay = localDir.y * size.y;
			float az = localDir.z * size.z;
			double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
			double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
			float uStart = -(float) Math.sin(phiStart);
			float vStart = (float) Math.cos(phiStart);
			float uEnd = -(float) Math.sin(phiEnd);
			float vEnd = (float) Math.cos(phiEnd);

			float bestUVDot = -Float.MAX_VALUE;
			float bestU = uStart, bestV = vStart;
			float aRad = (float) Math.sqrt(ax * ax + ay * ay);
			if (aRad > 1e-6f) {
				float uDir = ax / aRad;
				float vDir = ay / aRad;
				if (isInCutoutUV(uDir, vDir)) {
					bestU = uDir;
					bestV = vDir;
					bestUVDot = aRad;
				}
			}
			float dotStart = ax * uStart + ay * vStart;
			if (dotStart > bestUVDot) {
				bestUVDot = dotStart;
				bestU = uStart;
				bestV = vStart;
			}
			float dotEnd = ax * uEnd + ay * vEnd;
			if (dotEnd > bestUVDot) {
				bestUVDot = dotEnd;
				bestU = uEnd;
				bestV = vEnd;
			}

			if (bestUVDot > 1e-6f) {
				float len = (float) Math.sqrt(bestUVDot * bestUVDot + az * az);
				float rXY = 0.5f * (bestUVDot / len);
				float w = 0.5f * (az / len);
				out.set(rXY * bestU * size.x, rXY * bestV * size.y, w * size.z);
				return true;
			}
			if (hollow <= 0.0f) {
				float w = (az > 1e-6f) ? 0.5f : (az < -1e-6f ? -0.5f : 0.0f);
				out.set(0.0f, 0.0f, w * size.z);
				return true;
			}
			// Pointing into a hollow cutout opening (e.g., inverted hollow bowl rim)
			if (Math.abs(az) > 1e-6f) {
				float w = (az > 0.0f) ? 0.5f : -0.5f;
				out.set(1e-4f * bestU * size.x, 1e-4f * bestV * size.y, w * size.z);
			} else {
				float rMid = 0.25f * (1.0f + hollow);
				out.set(rMid * bestU * size.x, rMid * bestV * size.y, 0.0f);
			}
			return true;
		}

		boolean hasCut = hasCutout();
		boolean hasHollow = hollow > 0.0f;
		float bestDot = -Float.MAX_VALUE;
		float bestX = 0.0f, bestY = 0.0f, bestZ = 0.0f;
		boolean found = false;
		double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
		double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
		float uStart = -(float) Math.sin(phiStart);
		float vStart = (float) Math.cos(phiStart);
		float uEnd = -(float) Math.sin(phiEnd);
		float vEnd = (float) Math.cos(phiEnd);

		final int steps = 16;
		for (int i = 0; i <= steps; i++) {
			float w = -0.5f + (float) i / steps;
			float rXY = 0.5f * (float) Math.sqrt(Math.max(0.0f, 1.0f - 4.0f * w * w));
			float z = w * size.z;
			float t = w + 0.5f;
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
			float aRad = (float) Math.sqrt(ax * ax + ay * ay);

			float[] candU = new float[4];
			float[] candV = new float[4];
			int nCand = 0;
			if (!hasCut) {
				if (aRad > 1e-6f && rXY > 0.0f) {
					candU[nCand] = rXY * (ax / aRad);
					candV[nCand++] = rXY * (ay / aRad);
				} else {
					candU[nCand] = rXY;
					candV[nCand++] = 0.0f;
				}
			} else {
				if (aRad > 1e-6f && rXY > 0.0f) {
					float uOpt = ax / aRad;
					float vOpt = ay / aRad;
					if (isInCutoutUV(uOpt, vOpt)) {
						candU[nCand] = rXY * uOpt;
						candV[nCand++] = rXY * vOpt;
					}
				}
				candU[nCand] = rXY * uStart; candV[nCand++] = rXY * vStart;
				candU[nCand] = rXY * uEnd; candV[nCand++] = rXY * vEnd;
				if (!hasHollow) {
					candU[nCand] = 0.0f; candV[nCand++] = 0.0f;
				} else {
					float rInSq = 0.25f * hollow * hollow - w * w;
					float rIn = (rInSq > 0.0f) ? (float) Math.sqrt(rInSq) : 0.0f;
					candU[nCand] = rIn * uStart; candV[nCand++] = rIn * vStart;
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

	@Override
	protected WWVector[] createExtraOverlapPoints() {
		if ((hollow <= 0.0f && !hasCutout()) || hollow >= 1.0f || cutoutEnd <= cutoutStart
				|| size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return null;
		}
		java.util.ArrayList<WWVector> pts = new java.util.ArrayList<WWVector>();
		if (hasCutout()) {
			double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
			double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
			double[] phis = { phiStart, phiEnd };
			final int nElev = 16;
			for (double phi : phis) {
				float uDir = -(float) Math.sin(phi);
				float vDir = (float) Math.cos(phi);
				for (int i = 0; i <= nElev; i++) {
					double lat = -0.5 * Math.PI + i * (Math.PI / nElev);
					float rXY = 0.5f * (float) Math.cos(lat);
					float w = 0.5f * (float) Math.sin(lat);
					WWVector pOut = new WWVector(rXY * uDir * size.x, rXY * vDir * size.y, w * size.z);
					applyEdgePointModifiers(pOut);
					pts.add(pOut);
					if (hollow > 0.0f) {
						float rMid = 0.5f * (1.0f + hollow);
						WWVector pMid = new WWVector(rMid * rXY * uDir * size.x, rMid * rXY * vDir * size.y, rMid * w * size.z);
						applyEdgePointModifiers(pMid);
						pts.add(pMid);
						WWVector pIn = new WWVector(hollow * rXY * uDir * size.x, hollow * rXY * vDir * size.y, hollow * w * size.z);
						applyEdgePointModifiers(pIn);
						pts.add(pIn);
					}
				}
			}
		}
		return pts.isEmpty() ? null : pts.toArray(new WWVector[0]);
	}

	/**
	 * Creates the unmodified array of points on the surface of the sphere
	 * (This particular implementation maps a truncated icosahedron / soccer ball.)
	 */
	@Override
	protected WWVector[] createBaseEdgePoints() {
		float sx2 = size.x / 2.0f;
		float sy2 = size.y / 2.0f;
		float sz2 = size.z / 2.0f;
		double phi = (1.0 + Math.sqrt(5.0)) / 2.0;
		double norm = 1.0 / Math.sqrt(9.0 * phi + 10.0);
		float c1 = (float) norm;
		float c2 = (float) (2.0 * norm);
		float cPhi = (float) (phi * norm);
		float c2Phi = (float) (2.0 * phi * norm);
		float c2PlusPhi = (float) ((2.0 + phi) * norm);
		float c2PhiPlus1 = (float) ((2.0 * phi + 1.0) * norm);
		float c3Phi = (float) (3.0 * phi * norm);

		WWVector[] points = new WWVector[60];
		int index = 0;
		int[] signs = { -1, 1 };

		// 12 vertices: even permutations of (0, +/-1, +/-3*phi)
		for (int s1 : signs) {
			for (int s2 : signs) {
				points[index++] = new WWVector(0, s1 * c1 * sy2, s2 * c3Phi * sz2);
				points[index++] = new WWVector(s1 * c1 * sx2, s2 * c3Phi * sy2, 0);
				points[index++] = new WWVector(s2 * c3Phi * sx2, 0, s1 * c1 * sz2);
			}
		}

		// 24 vertices: even permutations of (+/-1, +/-(2+phi), +/-2*phi)
		// 24 vertices: even permutations of (+/-phi, +/-2, +/-(2*phi+1))
		for (int s1 : signs) {
			for (int s2 : signs) {
				for (int s3 : signs) {
					points[index++] = new WWVector(s1 * c1 * sx2, s2 * c2PlusPhi * sy2, s3 * c2Phi * sz2);
					points[index++] = new WWVector(s2 * c2PlusPhi * sx2, s3 * c2Phi * sy2, s1 * c1 * sz2);
					points[index++] = new WWVector(s3 * c2Phi * sx2, s1 * c1 * sy2, s2 * c2PlusPhi * sz2);

					points[index++] = new WWVector(s1 * cPhi * sx2, s2 * c2 * sy2, s3 * c2PhiPlus1 * sz2);
					points[index++] = new WWVector(s2 * c2 * sx2, s3 * c2PhiPlus1 * sy2, s1 * cPhi * sz2);
					points[index++] = new WWVector(s3 * c2PhiPlus1 * sx2, s1 * cPhi * sy2, s2 * c2 * sz2);
				}
			}
		}
		return points;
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
			if (w > 0.5f || w < -0.5f) {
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
			float rSq = u * u + v * v + w * w;
			if (rSq > 0.25f) {
				penetration.zero();
				return;
			}
			float r = (float) Math.sqrt(rSq);
			if (hollow > 0.0f && r < 0.5f * hollow) {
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

			float uDir, vDir, wDir;
			if (r > 0.00001f) {
				uDir = u / r;
				vDir = v / r;
				wDir = w / r;
			} else {
				uDir = 0.0f;
				vDir = 0.0f;
				wDir = 1.0f;
			}

			float uBound = 0.5f * uDir;
			float vBound = 0.5f * vDir;
			float nx = uDir / (size.x * fx);
			float ny = vDir / (size.y * fy);
			float nz = uDir * (taperX * uBound - shearX) / (size.z * fx)
					+ vDir * (taperY * vBound - shearY) / (size.z * fy)
					+ wDir / size.z;
			float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			float dOutside = (0.5f - r) / nLen;

			if (hollow == 0.0f) {
				float scale = -dOutside / nLen;
				penetration.set(nx * scale, ny * scale, nz * scale);
			} else {
				float rIn = 0.5f * hollow;
				float uIn = rIn * uDir;
				float vIn = rIn * vDir;
				float inx = -uDir / (size.x * fx);
				float iny = -vDir / (size.y * fy);
				float inz = -uDir * (taperX * uIn - shearX) / (size.z * fx)
						- vDir * (taperY * vIn - shearY) / (size.z * fy)
						- wDir / size.z;
				float inLen = (float) Math.sqrt(inx * inx + iny * iny + inz * inz);
				float dInside = (r - rIn) / inLen;
				if (dInside < dOutside) {
					float scale = -dInside / inLen;
					penetration.set(inx * scale, iny * scale, inz * scale);
				} else {
					float scale = -dOutside / nLen;
					penetration.set(nx * scale, ny * scale, nz * scale);
				}
			}
			rotate(penetration, rotation);
			return;
		}

		// Scale the point down to unit scale, just to make it easier
		float u = tempPoint.x / size.x;
		float v = tempPoint.y / size.y;
		float w = tempPoint.z / size.z;

		// Doesnt overlap if normalized point is > 0.5 from center of sphere
		float rSq = u * u + v * v + w * w;
		if (rSq > 0.25f) {
			penetration.zero();
			return;
		}
		float r = (float) Math.sqrt(rSq);

		// Doesn't overlap if normalized point is < 0.5*hollow (if hollowed)
		if (hollow > 0.0f && r < 0.5f * hollow) {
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

		float uDir, vDir, wDir;
		if (r > 0.00001f) {
			uDir = u / r;
			vDir = v / r;
			wDir = w / r;
		} else if (size.z <= size.x && size.z <= size.y) {
			uDir = 0.0f;
			vDir = 0.0f;
			wDir = 1.0f;
		} else if (size.y <= size.x) {
			uDir = 0.0f;
			vDir = 1.0f;
			wDir = 0.0f;
		} else {
			uDir = 1.0f;
			vDir = 0.0f;
			wDir = 0.0f;
		}

		float nx = uDir / size.x;
		float ny = vDir / size.y;
		float nz = wDir / size.z;
		float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		float dOutside = (0.5f - r) / nLen;

		if (hollow == 0.0f) {
			float scale = -dOutside / nLen;
			penetration.set(nx * scale, ny * scale, nz * scale);
		} else {
			float dInside = (r - 0.5f * hollow) / nLen;
			if (dInside < dOutside) {
				float scale = dInside / nLen;
				penetration.set(nx * scale, ny * scale, nz * scale);
			} else {
				float scale = -dOutside / nLen;
				penetration.set(nx * scale, ny * scale, nz * scale);
			}
		}
		rotate(penetration, rotation);

	}

	@Override
	public float getVolume() {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return 0.0f;
		}
		if (!hasShapeModifiers()) {
			return (float) ((Math.PI / 6.0) * size.x * size.y * size.z);
		}
		ensureSphereMassProperties();
		return cachedVolume;
	}

	@Override
	public void getCenterOfMass(WWVector centerOfMass) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f || !hasShapeModifiers()) {
			centerOfMass.zero();
			return;
		}
		ensureSphereMassProperties();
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
			unitMomentOfInertia.set((sy2 + sz2) / 20.0f, (sx2 + sz2) / 20.0f, (sx2 + sy2) / 20.0f);
			return;
		}
		ensureSphereMassProperties();
		unitMomentOfInertia.set(cachedUnitIx, cachedUnitIy, cachedUnitIz);
	}

	private void ensureSphereMassProperties() {
		if (isMassPropsCacheValid()) {
			return;
		}
		double sx = size.x;
		double sy = size.y;
		double sz = size.z;
		double h = Math.max(0.0, Math.min(hollow, 1.0));
		double cs = Math.max(0.0, Math.min(cutoutStart, 1.0));
		double ce = Math.max(0.0, Math.min(cutoutEnd, 1.0));
		if (sx <= 0.0 || sy <= 0.0 || sz <= 0.0 || h >= 1.0 || ce <= cs) {
			storeMassPropsCache(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
			return;
		}

		double phi1 = 2.0 * Math.PI * cs;
		double phi2 = 2.0 * Math.PI * ce;
		double dPhi = phi2 - phi1;

		if (taperX == 0.0f && taperY == 0.0f && shearX == 0.0f && shearY == 0.0f && twist == 0.0f) {
			double h3 = h * h * h;
			double h4 = h3 * h;
			double h5 = h4 * h;
			double f0 = 1.0 - h3;
			double volume = (1.0 / 12.0) * sx * sy * sz * f0 * dPhi;
			double comScale = (3.0 * Math.PI / 32.0) * ((1.0 - h4) / f0) / dPhi;
			double comX = sx * comScale * (Math.cos(phi2) - Math.cos(phi1));
			double comY = sy * comScale * (Math.sin(phi2) - Math.sin(phi1));
			double ratio = (1.0 - h5) / f0;
			double sinDiff = (Math.sin(2.0 * phi2) - Math.sin(2.0 * phi1)) / (2.0 * dPhi);
			double meanX2 = Math.max(0.0, ratio * (sx * sx / 20.0) * (1.0 - sinDiff) - comX * comX);
			double meanY2 = Math.max(0.0, ratio * (sy * sy / 20.0) * (1.0 + sinDiff) - comY * comY);
			double meanZ2 = Math.max(0.0, ratio * (sz * sz / 20.0));
			storeMassPropsCache(volume, comX, comY, 0.0, meanY2 + meanZ2, meanX2 + meanZ2, meanX2 + meanY2);
			return;
		}

		// Unit-disk (radius 0.5) cutout 2D moments
		double diskM0 = 0.125 * dPhi;
		double diskMu = (1.0 / 24.0) * (Math.cos(phi2) - Math.cos(phi1));
		double diskMv = (1.0 / 24.0) * (Math.sin(phi2) - Math.sin(phi1));
		double sin2Diff = Math.sin(2.0 * phi2) - Math.sin(2.0 * phi1);
		double cos2Diff = Math.cos(2.0 * phi2) - Math.cos(2.0 * phi1);
		double diskMuu = (1.0 / 64.0) * (0.5 * dPhi - 0.25 * sin2Diff);
		double diskMvv = (1.0 / 64.0) * (0.5 * dPhi + 0.25 * sin2Diff);
		double diskMuv = (1.0 / 64.0) * (0.25 * cos2Diff);

		int segments = (twist == 0.0f) ? 2 : Math.max(2, Math.min(16, (int) Math.ceil(Math.abs(twist) * 2.0)));
		double duSeg = 1.0 / segments;
		double twoPiTwist = twist * 2.0 * Math.PI;

		double totalV = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;
		double sumX2 = 0.0, sumY2 = 0.0, sumZ2 = 0.0;

		for (int shell = 0; shell < 2; shell++) {
			if (shell == 1 && h <= 0.0) {
				break;
			}
			double rScale = (shell == 0) ? 1.0 : h;
			double sign = (shell == 0) ? 1.0 : -1.0;

			for (int seg = 0; seg < segments; seg++) {
				double u0 = seg * duSeg;
				for (int i = 0; i < 8; i++) {
					double uTheta = u0 + GL8_T[i] * duSeg;
					double w = GL8_W[i] * duSeg;
					double thetaAngle = Math.PI * uTheta;
					double sinT = Math.sin(thetaAngle);
					double cosT = Math.cos(thetaAngle);

					double sliceScale = rScale * sinT;
					double sliceScale2 = sliceScale * sliceScale;
					double sliceScale3 = sliceScale2 * sliceScale;
					double sliceScale4 = sliceScale2 * sliceScale2;
					double m0 = sliceScale2 * diskM0;
					double mu = sliceScale3 * diskMu;
					double mv = sliceScale3 * diskMv;
					double muu = sliceScale4 * diskMuu;
					double mvv = sliceScale4 * diskMvv;
					double muv = sliceScale4 * diskMuv;

					double zNorm = -0.5 * rScale * cosT;
					double t = zNorm + 0.5;
					double dt = sign * w * 0.5 * rScale * sinT * Math.PI;
					double dz = sz * dt;

					double fx = 1.0 - taperX * t;
					double fy = 1.0 - taperY * t;
					double absScale = Math.abs(fx * fy);
					if (absScale <= 0.0) {
						continue;
					}
					double z = zNorm * sz;
					double areaScale = sx * sy * absScale;
					double sliceArea = areaScale * m0;

					double shx = shearX * t;
					double shy = shearY * t;
					double ix1 = areaScale * sx * (fx * mu + shx * m0);
					double iy1 = areaScale * sy * (fy * mv + shy * m0);
					double ixx = areaScale * sx * sx * (fx * fx * muu + 2.0 * fx * shx * mu + shx * shx * m0);
					double iyy = areaScale * sy * sy * (fy * fy * mvv + 2.0 * fy * shy * mv + shy * shy * m0);
					double ixy = areaScale * sx * sy * (fx * fy * muv + fx * shy * mu + fy * shx * mv + shx * shy * m0);

					if (twist != 0.0f) {
						double twistTheta = t * twoPiTwist;
						double c = Math.cos(twistTheta);
						double s = Math.sin(twistTheta);
						double rx1 = c * ix1 + s * iy1;
						double ry1 = c * iy1 - s * ix1;
						double rxx = c * c * ixx + 2.0 * c * s * ixy + s * s * iyy;
						double ryy = s * s * ixx - 2.0 * c * s * ixy + c * c * iyy;
						ix1 = rx1;
						iy1 = ry1;
						ixx = rxx;
						iyy = ryy;
					}

					totalV += sliceArea * dz;
					sumX += ix1 * dz;
					sumY += iy1 * dz;
					sumZ += sliceArea * z * dz;
					sumX2 += ixx * dz;
					sumY2 += iyy * dz;
					sumZ2 += sliceArea * z * z * dz;
				}
			}
		}

		if (totalV <= 0.0) {
			storeMassPropsCache(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
			return;
		}
		double comX = sumX / totalV;
		double comY = sumY / totalV;
		double comZ = sumZ / totalV;
		double meanX2 = Math.max(0.0, sumX2 / totalV - comX * comX);
		double meanY2 = Math.max(0.0, sumY2 / totalV - comY * comY);
		double meanZ2 = Math.max(0.0, sumZ2 / totalV - comZ * comZ);
		storeMassPropsCache(totalV, comX, comY, comZ, meanY2 + meanZ2, meanX2 + meanZ2, meanX2 + meanY2);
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
		float dz = localDir.z / len;
		float fxMid = Math.max(0.1f, Math.abs(1.0f - 0.5f * taperX));
		float fyMid = Math.max(0.1f, Math.abs(1.0f - 0.5f * taperY));
		float a = 0.5f * size.x * fxMid;
		float b = 0.5f * size.y * fyMid;
		float c = 0.5f * size.z;
		float cutSpan = Math.max(0.0f, Math.min(cutoutEnd, 1.0f) - Math.max(0.0f, cutoutStart));
		float area = (float) (Math.PI * Math.sqrt((b * c * dx) * (b * c * dx) + (a * c * dy) * (a * c * dy) + (a * b * dz) * (a * b * dz)));
		if (cutSpan < 1.0f) {
			area *= (0.35f + 0.65f * cutSpan);
		}
		return area;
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

		double nx = localUp.x;
		double ny = localUp.y;
		double nz = localUp.z;
		double h = Math.max(0.0, Math.min(hollow, 1.0));

		if (!hasTaperOrShear() && !hasCutout() && twist == 0.0f) {
			double a = 0.5 * sx;
			double b = 0.5 * sy;
			double c = 0.5 * sz;
			double m = Math.sqrt(a * a * nx * nx + b * b * ny * ny + c * c * nz * nz);
			if (m <= 1e-12 || hMax <= -m || hMin >= m) {
				return 0.0f;
			}
			if (hMin <= -m && hMax >= m) {
				getCenterOfMass(outCenterOfBuoyancy);
				return getVolume();
			}
			double kx = a * nx / m;
			double ky = b * ny / m;
			double kz = c * nz / m;

			double sMin = Math.max(-1.0, Math.min(1.0, hMin / m));
			double sMax = Math.max(-1.0, Math.min(1.0, hMax / m));
			double vOut = (Math.PI / 3.0) * ((2.0 + 3.0 * sMax - sMax * sMax * sMax) - (2.0 + 3.0 * sMin - sMin * sMin * sMin));
			double omMax = 1.0 - sMax * sMax;
			double omMin = 1.0 - sMin * sMin;
			double mKOut = -(Math.PI / 4.0) * (omMax * omMax - omMin * omMin);

			double vIn = 0.0;
			double mKIn = 0.0;
			if (h > 0.0) {
				double sMinIn = Math.max(-1.0, Math.min(1.0, (hMin / m) / h));
				double sMaxIn = Math.max(-1.0, Math.min(1.0, (hMax / m) / h));
				if (sMaxIn > sMinIn) {
					double h3 = h * h * h;
					double h4 = h3 * h;
					vIn = h3 * (Math.PI / 3.0) * ((2.0 + 3.0 * sMaxIn - sMaxIn * sMaxIn * sMaxIn)
							- (2.0 + 3.0 * sMinIn - sMinIn * sMinIn * sMinIn));
					double omMaxIn = 1.0 - sMaxIn * sMaxIn;
					double omMinIn = 1.0 - sMinIn * sMinIn;
					mKIn = h4 * (-(Math.PI / 4.0) * (omMaxIn * omMaxIn - omMinIn * omMinIn));
				}
			}

			double vNet = vOut - vIn;
			if (vNet <= 1e-12) {
				return 0.0f;
			}
			double q = (mKOut - mKIn) / vNet;
			outCenterOfBuoyancy.set((float) (a * q * kx), (float) (b * q * ky), (float) (c * q * kz));
			return (float) (a * b * c * vNet);
		}

		// Modified sphere (cutout / taper / shear / twist): check support bounds first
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
		float margin = Math.max(1e-3f, 0.01f * extent);
		if (pMinEst <= pMaxEst) {
			if (hMax <= pMinEst - margin || hMin >= pMaxEst + margin) {
				return 0.0f;
			}
			if (hMin <= pMinEst - margin && hMax >= pMaxEst + margin) {
				getCenterOfMass(outCenterOfBuoyancy);
				return getVolume();
			}
		}

		double cs = Math.max(0.0, Math.min(cutoutStart, 1.0));
		double ce = Math.max(0.0, Math.min(cutoutEnd, 1.0));
		double phi1 = 2.0 * Math.PI * cs;
		double phi2 = 2.0 * Math.PI * ce;
		int segments = (twist == 0.0f) ? 2 : Math.max(2, Math.min(16, (int) Math.ceil(Math.abs(twist) * 2.0) + 1));
		double duSeg = 1.0 / segments;
		double twoPiTwist = twist * 2.0 * Math.PI;
		boolean hasTwist = (twist != 0.0f);
		double[] phiRes = new double[3];

		double totalV = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;

		for (int seg = 0; seg < segments; seg++) {
			double u0 = seg * duSeg;
			for (int it = 0; it < 8; it++) {
				double uTheta = u0 + GL8_T[it] * duSeg;
				double wTheta = GL8_W[it] * duSeg;
				double theta = Math.PI * uTheta;
				double sinT = Math.sin(theta);
				double cosT = Math.cos(theta);
				double zNorm = -0.5 * cosT;
				double rOut = 0.5 * sinT;
				double rInSq = 0.25 * h * h - zNorm * zNorm;
				double rIn = (h > 0.0 && rInSq > 0.0) ? Math.sqrt(rInSq) : 0.0;
				double rSpan = rOut - rIn;
				if (rSpan <= 1e-12) {
					continue;
				}
				double dz = sz * wTheta * 0.5 * sinT * Math.PI;
				double z = zNorm * sz;
				double t = zNorm + 0.5;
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
					double r = rIn + rSpan * GL8_T[ir];
					double dr = rSpan * GL8_W[ir];
					double cU = sx * fx * r * nxEff;
					double cV = sy * fy * r * nyEff;
					integratePhiArcSlab(c0, cV, -cU, hMin, hMax, phi1, phi2, phiRes);
					if (phiRes[0] <= 0.0) {
						continue;
					}
					double ringScale = sx * sy * absScale * r * dr * dz;
					double dV = ringScale * phiRes[0];
					double lx = shx * phiRes[0] + sx * fx * r * phiRes[1];
					double ly = shy * phiRes[0] + sy * fy * r * phiRes[2];
					double wx = hasTwist ? (cTw * lx + sTw * ly) : lx;
					double wy = hasTwist ? (cTw * ly - sTw * lx) : ly;
					totalV += dV;
					sumX += ringScale * wx;
					sumY += ringScale * wy;
					sumZ += dV * z;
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
