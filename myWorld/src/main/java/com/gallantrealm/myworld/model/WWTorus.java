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

		// Scale the point down to unit scale, just to make it easier
		tempPoint.scale(1.0f / size.x, 1.0f / size.y, 1.0f / size.z);

		tempPoint.scale(1.0f, 1.0f, 0.1875f / 0.5f); // adjust for z ring thickness difference

		// Doesnt overlap if x,y is in cutout area
		if (cutoutStart != 0 || cutoutEnd != 1) {
			float theta = FastMath.atan2(tempPoint.x, tempPoint.y);
			float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
			if (cutPoint < cutoutStart || cutPoint > cutoutEnd) {
				penetration.zero();
				return;
			}
		}

		// Determine the radius distance. This is the distance to the center of the torus
		float radiusDistance = (float)Math.sqrt(tempPoint.x * tempPoint.x + tempPoint.y * tempPoint.y);

		// Determine the nearest point on the inner 'ring' of the torus.
		WWVector ringPoint;
		if (radiusDistance > 0.00001f) {
			ringPoint = new WWVector(tempPoint.x / radiusDistance * 0.375f, tempPoint.y / radiusDistance * 0.375f, 0.0f);
		} else {
			ringPoint = new WWVector(0.375f, 0.0f, 0.0f);
		}

		// Determine the penetration vector by determining the difference between a vector that is 0.25 length and the vector
		// that connects the ring core point to the transformed point.
		WWVector ringCoreDistance = new WWVector(tempPoint.x - ringPoint.x, tempPoint.y - ringPoint.y, tempPoint.z - ringPoint.z);
		WWVector ringCoreThicknessVector = ringCoreDistance.clone();
		if (ringCoreDistance.length() > 0.00001f) {
			ringCoreThicknessVector.normalize();
			ringCoreThicknessVector.scale(0.1875f); // ring thickness (unadjusted in z dimension)
		} else {
			ringCoreThicknessVector.set(0, 0, 0.1875f);
		}
		if (ringCoreDistance.length() >= ringCoreThicknessVector.length()) {
			penetration.zero();
			return;
		}
		ringCoreDistance.copyInto(penetration);
		penetration.subtract(ringCoreThicknessVector);

		penetration.scale(Math.min(Math.min(size.x, size.y), size.z)); // alternate scaling that doesn't distort penetration 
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
}
