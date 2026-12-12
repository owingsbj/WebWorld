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
		tempPoint.scale(1.0f / size.x, 1.0f / size.y, 1.0f / size.z);

		// Doesnt overlap if normalized point is > 0.5 from center of sphere
		float tempPointLength = tempPoint.length();
		if (tempPointLength > 0.5) {
			penetration.zero();
			return;
		}

		// Doesn't overlap if normalized point is < 0.5*hollow (if hollowed)
		if (tempPointLength < 0.5 * hollow) {
			penetration.zero();
			return;
		}

		// Doesnt overlap if x,y is in cutout area
		if (cutoutStart != 0 || cutoutEnd != 1) {
			float theta = FastMath.atan2(tempPoint.x, tempPoint.y);
			float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
			if (cutPoint < cutoutStart || cutPoint > cutoutEnd) {
				penetration.zero();
				return;
			}
		}

		if (hollow == 0) {
			// The penetration is the difference in the length from 1.0, pointing away from the sphere center,
			// and readjusted for the sphere's size
			if (tempPointLength > 0.00001f) {
				penetration.set(tempPoint.x / tempPointLength, tempPoint.y / tempPointLength, tempPoint.z / tempPointLength);
			} else {
				penetration.set(0, 0, 1);
			}
			penetration.scale(tempPointLength - 0.5f);
			penetration.scale(Math.min(Math.min(size.x, size.y), size.z)); // alternate scaling that doesn't distort penetration 
			rotate(penetration, rotation);
		} else {
			float insidePenetrationLength = tempPointLength - 0.5f * hollow;
			float outsidePenetrationLength = 0.5f - tempPointLength;
			if (tempPointLength > 0.00001f) {
				penetration.set(tempPoint.x / tempPointLength, tempPoint.y / tempPointLength, tempPoint.z / tempPointLength);
			} else {
				penetration.set(0, 0, 1);
			}
			if (insidePenetrationLength < outsidePenetrationLength) {
				// The penetration is the difference in the length from 1.0, pointing away from the sphere center,
				// and readjusted for the sphere's size
				penetration.scale(insidePenetrationLength);
				penetration.scale(Math.min(Math.min(size.x, size.y), size.z)); // alternate scaling that doesn't distort penetration 
				rotate(penetration, rotation);
			} else {
				// The penetration is the difference in the length from 1.0, pointing away from the sphere center,
				// and readjusted for the sphere's size
				penetration.scale(-outsidePenetrationLength);
				penetration.scale(Math.min(Math.min(size.x, size.y), size.z)); // alternate scaling that doesn't distort penetration 
				rotate(penetration, rotation);
			}
		}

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

}
