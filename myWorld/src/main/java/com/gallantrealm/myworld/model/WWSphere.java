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
	 * Returns an array of points on the surface of the sphere
	 * (This particular implementation maps a truncated icosahedron / soccer ball.)
	 */
	@Override
	protected WWVector[] getEdgePoints() {
		if (edgePoints == null) {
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

			edgePoints = new WWVector[60];
			int index = 0;
			int[] signs = { -1, 1 };

			// 12 vertices: even permutations of (0, +/-1, +/-3*phi)
			for (int s1 : signs) {
				for (int s2 : signs) {
					edgePoints[index++] = new WWVector(0, s1 * c1 * sy2, s2 * c3Phi * sz2);
					edgePoints[index++] = new WWVector(s1 * c1 * sx2, s2 * c3Phi * sy2, 0);
					edgePoints[index++] = new WWVector(s2 * c3Phi * sx2, 0, s1 * c1 * sz2);
				}
			}

			// 24 vertices: even permutations of (+/-1, +/-(2+phi), +/-2*phi)
			// 24 vertices: even permutations of (+/-phi, +/-2, +/-(2*phi+1))
			for (int s1 : signs) {
				for (int s2 : signs) {
					for (int s3 : signs) {
						edgePoints[index++] = new WWVector(s1 * c1 * sx2, s2 * c2PlusPhi * sy2, s3 * c2Phi * sz2);
						edgePoints[index++] = new WWVector(s2 * c2PlusPhi * sx2, s3 * c2Phi * sy2, s1 * c1 * sz2);
						edgePoints[index++] = new WWVector(s3 * c2Phi * sx2, s1 * c1 * sy2, s2 * c2PlusPhi * sz2);

						edgePoints[index++] = new WWVector(s1 * cPhi * sx2, s2 * c2 * sy2, s3 * c2PhiPlus1 * sz2);
						edgePoints[index++] = new WWVector(s2 * c2 * sx2, s3 * c2PhiPlus1 * sy2, s1 * cPhi * sz2);
						edgePoints[index++] = new WWVector(s3 * c2PhiPlus1 * sx2, s1 * cPhi * sy2, s2 * c2 * sz2);
					}
				}
			}
		}
		return edgePoints;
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

}
