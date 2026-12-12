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
		tempPoint.scale(1.0f / size.x, 1.0f / size.y, 1.0f / size.z);

		// Determine the radius distance. This is the distance to the center of the cylinder
		float radiusDistanceSquared = tempPoint.x * tempPoint.x + tempPoint.y * tempPoint.y;

		// Doesn't overlap if x,y is > 0.5 from center or z is > 0.5 from center
		if (radiusDistanceSquared >= 0.25 || tempPoint.z >= 0.5 || tempPoint.z <= -0.5) {
			penetration.zero();
			return;
		}

		float radiusDistance = (float) Math.sqrt(radiusDistanceSquared);

		// Doesnt overlap if x,y is < hollow point
		if (radiusDistance < hollow / 2) {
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

		// Choose either the z (top/bottom) or x,y (sides) as the closest side.
		float insidePenetration = (noInsidePenetration || hollow == 0) ? 100 : radiusDistance - hollow / 2;
		float outsidePenetration = noOutsidePenetration ? 100 : 0.5f - radiusDistance;
		float topPenetration = noTopPenetration ? 100 : 0.5f - tempPoint.z;
		float bottomPenetration = noBottomPenetration ? 100 : tempPoint.z + 0.5f;
		if (FastMath.min(insidePenetration, outsidePenetration) * FastMath.min(size.x, size.y) < FastMath.min(topPenetration, bottomPenetration) * size.z) { // side

			// Choose inside or outside
			if (insidePenetration < outsidePenetration) { // inside
				if (radiusDistance > 0.00001f) {
					penetration.set(tempPoint.x / radiusDistance, tempPoint.y / radiusDistance, 0);
				} else {
					penetration.set(1, 0, 0);
				}
				penetration.scale(insidePenetration);
				penetration.scale(FastMath.min(size.x, size.y)); // alternate scaling that doesn't distort penetration
			} else { // outside
//			penetration.set(-tempPoint.x * (0.5 - tempPoint.length()), -tempPoint.y * (0.5 - tempPoint.length()), 0);
				if (radiusDistance > 0.00001f) {
					penetration.set(tempPoint.x / radiusDistance, tempPoint.y / radiusDistance, 0);
				} else {
					penetration.set(1, 0, 0);
				}
				penetration.scale(-outsidePenetration);
				penetration.scale(FastMath.min(size.x, size.y)); // alternate scaling that doesn't distort penetration
			}
		} else { // top/bottom
			if (topPenetration < bottomPenetration) { // top
				penetration.set(0.0f, 0.0f, -topPenetration);
			} else { // bottom
				penetration.set(0.0f, 0.0f, bottomPenetration);
			}
			penetration.scale(size.z); // alternate scaling that doesn't distort penetration
		}
//		penetration.scale(getsize.x(), getSizeY(), getSizeZ());   // the original scaling, distorted penetration vector
		rotate(penetration, rotation);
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
}
