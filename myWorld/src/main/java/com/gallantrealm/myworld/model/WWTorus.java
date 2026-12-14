package com.gallantrealm.myworld.model;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.client.renderer.IRenderer;

/**
 * Represents a torus (tire) shape. Variants allow for pipes and other ring shapes.
 */
public class WWTorus extends WWSimpleShape {
	static final long serialVersionUID = 1L;

	public WWTorus() {
		super();
	}

	public WWTorus(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
	}

	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createTorusRendering(this, worldTime);
	}

	@Override
	protected void calculateExtents() {
		float maxHalfX = 0.5625f * size.x;
		float maxHalfY = 0.5625f * size.y;
		if (taperX != 0.0f || shearX != 0.0f) {
			float topHalfX = (0.5625f * Math.abs(1.0f - taperX) + Math.abs(shearX)) * size.x;
			if (topHalfX > maxHalfX) {
				maxHalfX = topHalfX;
			}
		}
		if (taperY != 0.0f || shearY != 0.0f) {
			float topHalfY = (0.5625f * Math.abs(1.0f - taperY) + Math.abs(shearY)) * size.y;
			if (topHalfY > maxHalfY) {
				maxHalfY = topHalfY;
			}
		}
		float halfZ = 0.5f * size.z;
		extent = (float) Math.sqrt(maxHalfX * maxHalfX + maxHalfY * maxHalfY + halfZ * halfZ);
		extentx = extent;
		extenty = extent;
		extentz = extent;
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
			return false;
		}
		float u = (localPoint.x / size.x - shearX * t) / fx;
		float v = (localPoint.y / size.y - shearY * t) / fy;
		if (hasCutout() && !isInCutoutUV(u, v)) {
			return false;
		}
		if (hollow > 0.0f) {
			float rad = (float) Math.sqrt(u * u + v * v);
			float duR = (rad - 0.375f) / 0.1875f;
			float dw = w / 0.5f;
			if (duR * duR + dw * dw < hollow * hollow - 1e-4f) {
				return false;
			}
		}
		return true;
	}

	@Override
	protected void getLocalOverlapHalfExtents(WWVector out) {
		super.getLocalOverlapHalfExtents(out);
		out.x *= 1.125f;
		out.y *= 1.125f;
	}

	@Override
	public boolean getRestingPlaneNormal(WWVector localNormal, WWVector out) {
		if (Math.abs(localNormal.z) > 0.99f) {
			out.set(0.0f, 0.0f, localNormal.z >= 0.0f ? 1.0f : -1.0f);
			return true;
		}
		return false;
	}

	@Override
	public float getRollingResistanceScale(WWVector localNormal, WWVector localRollDir) {
		if (Math.abs(localNormal.z) <= 0.99f) {
			return 1.0f;
		}
		return 0.0f;
	}

	@Override
	public float getMinCollisionThickness() {
		float tube = Math.min(0.375f * Math.min(size.x, size.y), size.z);
		if (hollow > 0.0f && hollow < 1.0f) {
			tube *= 0.5f * (1.0f - hollow);
		}
		return Math.max(0.001f, tube);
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
			float aPhi = (float) Math.sqrt(ax * ax + ay * ay);
			float cosPhi = (aPhi > 1e-6f) ? (ax / aPhi) : 1.0f;
			float sinPhi = (aPhi > 1e-6f) ? (ay / aPhi) : 0.0f;
			float dR = 0.1875f * aPhi;
			float dZ = 0.5f * az;
			float denom = (float) Math.sqrt(dR * dR + dZ * dZ);
			float cosA = (denom > 1e-7f) ? (dR / denom) : 1.0f;
			float sinA = (denom > 1e-7f) ? (dZ / denom) : 0.0f;
			float ring = 0.375f + 0.1875f * cosA;
			out.set(ring * cosPhi * size.x, ring * sinPhi * size.y, 0.5f * sinA * size.z);
			return true;
		}

		if (!hasTaperOrShear() && twist == 0.0f) {
			float ax = localDir.x * size.x;
			float ay = localDir.y * size.y;
			float az = localDir.z * size.z;
			double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
			double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
			float[] candCos = new float[3];
			float[] candSin = new float[3];
			int nPhi = 0;
			float aPhi = (float) Math.sqrt(ax * ax + ay * ay);
			if (aPhi > 1e-6f) {
				float cOpt = ax / aPhi;
				float sOpt = ay / aPhi;
				if (isInCutoutUV(cOpt, sOpt)) {
					candCos[nPhi] = cOpt;
					candSin[nPhi++] = sOpt;
				}
			}
			candCos[nPhi] = -(float) Math.sin(phiStart);
			candSin[nPhi++] = (float) Math.cos(phiStart);
			candCos[nPhi] = -(float) Math.sin(phiEnd);
			candSin[nPhi++] = (float) Math.cos(phiEnd);

			float bestDot = -Float.MAX_VALUE;
			float bestX = 0.0f, bestY = 0.0f, bestZ = 0.0f;
			for (int k = 0; k < nPhi; k++) {
				float aRay = ax * candCos[k] + ay * candSin[k];
				float dR = 0.1875f * aRay;
				float dZ = 0.5f * az;
				float denom = (float) Math.sqrt(dR * dR + dZ * dZ);
				float cosA = (denom > 1e-7f) ? (dR / denom) : 0.0f;
				float sinA = (denom > 1e-7f) ? (dZ / denom) : (az >= 0.0f ? 1.0f : -1.0f);
				float ring = 0.375f + 0.1875f * cosA;
				float x = ring * candCos[k] * size.x;
				float y = ring * candSin[k] * size.y;
				float z = 0.5f * sinA * size.z;
				float dot = x * localDir.x + y * localDir.y + z * localDir.z;
				if (dot > bestDot) {
					bestDot = dot;
					bestX = x;
					bestY = y;
					bestZ = z;
				}
			}
			out.set(bestX, bestY, bestZ);
			return true;
		}

		boolean hasCut = hasCutout();
		double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
		double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
		float uStart = -(float) Math.sin(phiStart);
		float vStart = (float) Math.cos(phiStart);
		float uEnd = -(float) Math.sin(phiEnd);
		float vEnd = (float) Math.cos(phiEnd);

		float bestDot = -Float.MAX_VALUE;
		float bestX = 0.0f, bestY = 0.0f, bestZ = 0.0f;
		boolean found = false;
		final int alphaSteps = 16;
		for (int i = 0; i < alphaSteps; i++) {
			double alpha = i * (2.0 * Math.PI / alphaSteps);
			float cosA = (float) Math.cos(alpha);
			float sinA = (float) Math.sin(alpha);
			float ring = 0.375f + 0.1875f * cosA;
			float w = 0.5f * sinA;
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
			float aPhi = (float) Math.sqrt(ax * ax + ay * ay);
			float[] candCos = new float[3];
			float[] candSin = new float[3];
			int nPhi = 0;
			if (aPhi > 1e-6f) {
				float cOpt = ax / aPhi;
				float sOpt = ay / aPhi;
				if (!hasCut || isInCutoutUV(cOpt, sOpt)) {
					candCos[nPhi] = cOpt;
					candSin[nPhi++] = sOpt;
				}
			} else if (!hasCut) {
				candCos[nPhi] = 1.0f;
				candSin[nPhi++] = 0.0f;
			}
			if (hasCut) {
				candCos[nPhi] = uStart; candSin[nPhi++] = vStart;
				candCos[nPhi] = uEnd; candSin[nPhi++] = vEnd;
			}
			for (int k = 0; k < nPhi; k++) {
				float x = size.x * fx * (ring * candCos[k]) + shx;
				float y = size.y * fy * (ring * candSin[k]) + shy;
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
	 * Creates the unmodified array of points describing the edges of the torus
	 */
	@Override
	protected WWVector[] createBaseEdgePoints() {
		float sx2 = size.x / 2.0f;
		float sy2 = size.y / 2.0f;
		float sz2 = size.z / 2.0f;
		WWVector[] points = new WWVector[64];
		for (int i = 0; i < 8; i++) {
			double theta = i * (2.0 * Math.PI / 8.0);
			float cosTheta = (float) Math.cos(theta);
			float sinTheta = (float) Math.sin(theta);
			for (int j = 0; j < 8; j++) {
				double phi = j * (2.0 * Math.PI / 8.0);
				float ringRadius = 0.75f + 0.375f * (float) Math.cos(phi);
				float x = sx2 * ringRadius * cosTheta;
				float y = sy2 * ringRadius * sinTheta;
				float z = sz2 * (float) Math.sin(phi);
				points[i * 8 + j] = new WWVector(x, y, z);
			}
		}
		return points;
	}

	@Override
	protected WWVector[] createExtraOverlapPoints() {
		if (hollow >= 1.0f || cutoutEnd <= cutoutStart
				|| size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			return null;
		}
		java.util.ArrayList<WWVector> pts = new java.util.ArrayList<WWVector>();
		float sx2 = 0.5f * size.x;
		float sy2 = 0.5f * size.y;
		float sz2 = 0.5f * size.z;
		boolean hasCut = hasCutout();
		final int nTheta = 24;
		for (int i = 0; i < nTheta; i++) {
			if (i % 3 == 0) {
				continue; // multiples of 45 deg are already covered by createBaseEdgePoints()
			}
			double theta = i * (2.0 * Math.PI / nTheta);
			float cosTheta = (float) Math.cos(theta);
			float sinTheta = (float) Math.sin(theta);
			if (hasCut && !isInCutoutUV(0.375f * cosTheta, 0.375f * sinTheta)) {
				continue;
			}
			for (int j = 0; j < 4; j++) {
				double phi = j * (0.5 * Math.PI);
				float ringRadius = 0.75f + 0.375f * (float) Math.cos(phi);
				WWVector p = new WWVector(sx2 * ringRadius * cosTheta, sy2 * ringRadius * sinTheta, sz2 * (float) Math.sin(phi));
				applyEdgePointModifiers(p);
				pts.add(p);
			}
		}
		if (hasCut) {
			double phiStart = 2.0 * Math.PI * cutoutStart + 1e-4;
			double phiEnd = 2.0 * Math.PI * cutoutEnd - 1e-4;
			double[] thetas = { phiStart, phiEnd };
			for (double theta : thetas) {
				float uDir = -(float) Math.sin(theta);
				float vDir = (float) Math.cos(theta);
				for (int j = 0; j < 4; j++) {
					double phi = j * (0.5 * Math.PI);
					float ringRadius = 0.75f + 0.375f * (float) Math.cos(phi);
					WWVector p = new WWVector(sx2 * ringRadius * uDir, sy2 * ringRadius * vDir, sz2 * (float) Math.sin(phi));
					applyEdgePointModifiers(p);
					pts.add(p);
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

			if (cutoutStart != 0.0f || cutoutEnd != 1.0f) {
				float theta = FastMath.atan2(u, v);
				float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
				if (cutPoint < cutoutStart || cutPoint > cutoutEnd) {
					penetration.zero();
					return;
				}
			}

			float rad = (float) Math.sqrt(u * u + v * v);
			float cosPhi = (rad > 0.00001f) ? (u / rad) : 1.0f;
			float sinPhi = (rad > 0.00001f) ? (v / rad) : 0.0f;
			float duR = (rad - 0.375f) / 0.1875f;
			float dw = w / 0.5f;
			float rhoSq = duR * duR + dw * dw;
			if (rhoSq >= 1.0f) {
				penetration.zero();
				return;
			}
			float rho = (float) Math.sqrt(rhoSq);
			if (hollow > 0.0f && rho < hollow) {
				penetration.zero();
				return;
			}

			float alphaR, alphaW;
			if (rho > 0.00001f) {
				alphaR = duR / rho;
				alphaW = dw / rho;
			} else if (0.1875f * Math.min(size.x * Math.abs(fx), size.y * Math.abs(fy)) <= 0.5f * size.z) {
				alphaR = 1.0f;
				alphaW = 0.0f;
			} else {
				alphaR = 0.0f;
				alphaW = 1.0f;
			}

			float gU = (alphaR / 0.1875f) * cosPhi;
			float gV = (alphaR / 0.1875f) * sinPhi;
			float gW = alphaW / 0.5f;
			float ringB = 0.375f + 0.1875f * alphaR;
			float uBound = ringB * cosPhi;
			float vBound = ringB * sinPhi;
			float nx = gU / (size.x * fx);
			float ny = gV / (size.y * fy);
			float nz = gU * (taperX * uBound - shearX) / (size.z * fx)
					+ gV * (taperY * vBound - shearY) / (size.z * fy)
					+ gW / size.z;
			float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			float dOutside = (1.0f - rho) / nLen;

			if (hollow == 0.0f) {
				float scale = -dOutside / nLen;
				penetration.set(nx * scale, ny * scale, nz * scale);
			} else {
				float ringIn = 0.375f + 0.1875f * hollow * alphaR;
				float uIn = ringIn * cosPhi;
				float vIn = ringIn * sinPhi;
				float inx = -gU / (size.x * fx);
				float iny = -gV / (size.y * fy);
				float inz = -gU * (taperX * uIn - shearX) / (size.z * fx)
						- gV * (taperY * vIn - shearY) / (size.z * fy)
						- gW / size.z;
				float inLen = (float) Math.sqrt(inx * inx + iny * iny + inz * inz);
				float dInside = (rho - hollow) / inLen;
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

		float u = tempPoint.x / size.x;
		float v = tempPoint.y / size.y;
		float w = tempPoint.z / size.z;

		// Doesnt overlap if x,y is in cutout area
		if (cutoutStart != 0 || cutoutEnd != 1) {
			float theta = FastMath.atan2(u, v);
			float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
			if (cutPoint < cutoutStart || cutPoint > cutoutEnd) {
				penetration.zero();
				return;
			}
		}

		float rad = (float) Math.sqrt(u * u + v * v);
		float cosPhi = (rad > 0.00001f) ? (u / rad) : 1.0f;
		float sinPhi = (rad > 0.00001f) ? (v / rad) : 0.0f;
		float duR = (rad - 0.375f) / 0.1875f;
		float dw = w / 0.5f;
		float rhoSq = duR * duR + dw * dw;
		if (rhoSq >= 1.0f) {
			penetration.zero();
			return;
		}
		float rho = (float) Math.sqrt(rhoSq);
		if (hollow > 0.0f && rho < hollow) {
			penetration.zero();
			return;
		}

		float alphaR, alphaW;
		if (rho > 0.00001f) {
			alphaR = duR / rho;
			alphaW = dw / rho;
		} else {
			float rInvX = cosPhi / (0.1875f * size.x);
			float rInvY = sinPhi / (0.1875f * size.y);
			float rInv = (float) Math.sqrt(rInvX * rInvX + rInvY * rInvY);
			if (rInv >= 1.0f / (0.5f * size.z)) {
				alphaR = 1.0f;
				alphaW = 0.0f;
			} else {
				alphaR = 0.0f;
				alphaW = 1.0f;
			}
		}

		float gU = (alphaR / 0.1875f) * cosPhi;
		float gV = (alphaR / 0.1875f) * sinPhi;
		float gW = alphaW / 0.5f;
		float nx = gU / size.x;
		float ny = gV / size.y;
		float nz = gW / size.z;
		float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		float dOutside = (1.0f - rho) / nLen;

		if (hollow == 0.0f) {
			float scale = -dOutside / nLen;
			penetration.set(nx * scale, ny * scale, nz * scale);
		} else {
			float dInside = (rho - hollow) / nLen;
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
		ensureTorusMassProperties();
		return cachedVolume;
	}

	@Override
	public void getCenterOfMass(WWVector centerOfMass) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			centerOfMass.zero();
			return;
		}
		ensureTorusMassProperties();
		centerOfMass.set(cachedComX, cachedComY, cachedComZ);
	}

	@Override
	public void getUnitMomentOfInertia(WWVector unitMomentOfInertia) {
		if (size.x <= 0.0f || size.y <= 0.0f || size.z <= 0.0f) {
			unitMomentOfInertia.zero();
			return;
		}
		ensureTorusMassProperties();
		unitMomentOfInertia.set(cachedUnitIx, cachedUnitIy, cachedUnitIz);
	}

	private void ensureTorusMassProperties() {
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

		if (taperX == 0.0f && taperY == 0.0f && shearX == 0.0f && shearY == 0.0f
				&& twist == 0.0f && cs <= 0.0 && ce >= 1.0) {
			double rx = 0.375 * sx;
			double ry = 0.375 * sy;
			double ax = 0.1875 * sx;
			double ay = 0.1875 * sy;
			double bz = 0.5 * sz;
			double h2 = h * h;
			double cross = ax * ry + ay * rx;
			double volume = Math.PI * Math.PI * bz * (1.0 - h2) * cross;
			double phiTermX = 0.75 * ax * ry + 0.25 * ay * rx;
			double phiTermY = 0.75 * ay * rx + 0.25 * ax * ry;
			double meanX2 = (rx * rx * phiTermX + 0.25 * (1.0 + h2) * ax * ax * (phiTermX + 2.0 * rx * ay)) / cross;
			double meanY2 = (ry * ry * phiTermY + 0.25 * (1.0 + h2) * ay * ay * (phiTermY + 2.0 * ry * ax)) / cross;
			double meanZ2 = 0.25 * (1.0 + h2) * bz * bz;
			storeMassPropsCache(volume, 0.0, 0.0, 0.0, meanY2 + meanZ2, meanX2 + meanZ2, meanX2 + meanY2);
			return;
		}

		// 3D Gauss-Legendre integration over (rho in [h, 1], alpha in [0, 2pi], phi in [phi1, phi2])
		double phi1 = 2.0 * Math.PI * cs;
		double phiSpan = 2.0 * Math.PI * (ce - cs);
		double rhoSpan = 1.0 - h;
		double alphaSpan = 2.0 * Math.PI;
		double twoPiTwist = twist * 2.0 * Math.PI;
		boolean hasTwist = (twist != 0.0f);
		double paramScale = rhoSpan * alphaSpan * phiSpan * sx * sy * sz * 0.5 * 0.1875;

		double totalV = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;
		double sumX2 = 0.0, sumY2 = 0.0, sumZ2 = 0.0;

		// Precompute phi sin/cos arrays (2 segments of 8 GL points = 16 points)
		int phiSegs = 2;
		int nPhi = phiSegs * 8;
		double[] sinPhi = new double[nPhi];
		double[] cosPhi = new double[nPhi];
		double[] wPhi = new double[nPhi];
		for (int seg = 0; seg < phiSegs; seg++) {
			for (int k = 0; k < 8; k++) {
				int idx = seg * 8 + k;
				double uPhi = (seg + GL8_T[k]) / phiSegs;
				double phi = phi1 + phiSpan * uPhi;
				sinPhi[idx] = Math.sin(phi);
				cosPhi[idx] = Math.cos(phi);
				wPhi[idx] = GL8_W[k] / phiSegs;
			}
		}

		// Alpha: 2 segments of 8 GL points = 16 points
		int alphaSegs = 2;
		for (int aSeg = 0; aSeg < alphaSegs; aSeg++) {
			for (int ja = 0; ja < 8; ja++) {
				double uAlpha = (aSeg + GL8_T[ja]) / alphaSegs;
				double alpha = alphaSpan * uAlpha;
				double cosA = Math.cos(alpha);
				double sinA = Math.sin(alpha);
				double wAlpha = GL8_W[ja] / alphaSegs;

				for (int ir = 0; ir < 8; ir++) {
					double rho = h + rhoSpan * GL8_T[ir];
					double wRho = GL8_W[ir];

					double ringNorm = 0.375 + rho * 0.1875 * cosA;
					double zNorm = 0.5 * rho * sinA;
					double t = zNorm + 0.5;
					double fx = 1.0 - taperX * t;
					double fy = 1.0 - taperY * t;
					double absScale = Math.abs(fx * fy);
					if (absScale <= 0.0) {
						continue;
					}

					double shx = shearX * t;
					double shy = shearY * t;
					double z = zNorm * sz;
					double dVRhoAlpha = paramScale * wRho * wAlpha * rho * ringNorm * absScale;
					double twistTheta = hasTwist ? (t * twoPiTwist) : 0.0;
					double cTw = hasTwist ? Math.cos(twistTheta) : 1.0;
					double sTw = hasTwist ? Math.sin(twistTheta) : 0.0;

					for (int ip = 0; ip < nPhi; ip++) {
						double dV = dVRhoAlpha * wPhi[ip];
						double uRaw = -ringNorm * sinPhi[ip];
						double vRaw = ringNorm * cosPhi[ip];
						double x = sx * (fx * uRaw + shx);
						double y = sy * (fy * vRaw + shy);
						if (hasTwist) {
							double xt = x * cTw + y * sTw;
							double yt = y * cTw - x * sTw;
							x = xt;
							y = yt;
						}
						totalV += dV;
						sumX += x * dV;
						sumY += y * dV;
						sumZ += z * dV;
						sumX2 += x * x * dV;
						sumY2 += y * y * dV;
						sumZ2 += z * z * dV;
					}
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
		float dz = Math.abs(localDir.z) / len;
		float fxMid = Math.max(0.1f, Math.abs(1.0f - 0.5f * taperX));
		float fyMid = Math.max(0.1f, Math.abs(1.0f - 0.5f * taperY));
		float cutSpan = Math.max(0.0f, Math.min(cutoutEnd, 1.0f) - Math.max(0.0f, cutoutStart));
		float endArea = (float) (0.28125 * Math.PI * size.x * size.y * fxMid * fyMid * cutSpan);
		float sPerp = (float) Math.hypot(size.x * fxMid * dy, size.y * fyMid * dx);
		float sideArea = (float) ((0.75 + 0.1875 * Math.PI * 0.5) * size.z * sPerp);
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

		double nx = localUp.x;
		double ny = localUp.y;
		double nz = localUp.z;
		double h = Math.max(0.0, Math.min(hollow, 1.0));
		double cs = Math.max(0.0, Math.min(cutoutStart, 1.0));
		double ce = Math.max(0.0, Math.min(cutoutEnd, 1.0));
		double phi1 = 2.0 * Math.PI * cs;
		double phi2 = 2.0 * Math.PI * ce;
		double rhoSpan = 1.0 - h;
		double alphaSpan = 2.0 * Math.PI;
		double twoPiTwist = twist * 2.0 * Math.PI;
		boolean hasTwist = (twist != 0.0f);
		double paramScale = rhoSpan * alphaSpan * sx * sy * sz * 0.5 * 0.1875;
		double[] phiRes = new double[3];

		double totalV = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;

		int alphaSegs = 2;
		for (int aSeg = 0; aSeg < alphaSegs; aSeg++) {
			for (int ja = 0; ja < 8; ja++) {
				double uAlpha = (aSeg + GL8_T[ja]) / alphaSegs;
				double alpha = alphaSpan * uAlpha;
				double cosA = Math.cos(alpha);
				double sinA = Math.sin(alpha);
				double wAlpha = GL8_W[ja] / alphaSegs;

				for (int ir = 0; ir < 8; ir++) {
					double rho = h + rhoSpan * GL8_T[ir];
					double wRho = GL8_W[ir];

					double ringNorm = 0.375 + rho * 0.1875 * cosA;
					double zNorm = 0.5 * rho * sinA;
					double t = zNorm + 0.5;
					double fx = 1.0 - taperX * t;
					double fy = 1.0 - taperY * t;
					double absScale = Math.abs(fx * fy);
					if (absScale <= 1e-12) {
						continue;
					}

					double shx = shearX * t;
					double shy = shearY * t;
					double z = zNorm * sz;
					double twTheta = hasTwist ? (t * twoPiTwist) : 0.0;
					double cTw = hasTwist ? Math.cos(twTheta) : 1.0;
					double sTw = hasTwist ? Math.sin(twTheta) : 0.0;
					double nxEff = hasTwist ? (cTw * nx - sTw * ny) : nx;
					double nyEff = hasTwist ? (sTw * nx + cTw * ny) : ny;

					double c0 = sx * shx * nxEff + sy * shy * nyEff + z * nz;
					double cU = sx * fx * ringNorm * nxEff;
					double cV = sy * fy * ringNorm * nyEff;
					integratePhiArcSlab(c0, cV, -cU, hMin, hMax, phi1, phi2, phiRes);
					if (phiRes[0] <= 0.0) {
						continue;
					}

					double dVScale = paramScale * wRho * wAlpha * rho * ringNorm * absScale;
					double dV = dVScale * phiRes[0];
					double lx = sx * (shx * phiRes[0] + fx * ringNorm * phiRes[1]);
					double ly = sy * (shy * phiRes[0] + fy * ringNorm * phiRes[2]);
					double wx = hasTwist ? (cTw * lx + sTw * ly) : lx;
					double wy = hasTwist ? (cTw * ly - sTw * lx) : ly;
					totalV += dV;
					sumX += dVScale * wx;
					sumY += dVScale * wy;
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
