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
	 * Returns an array of points describing the edges of the sphere
	 */
	@Override
	protected WWVector[] getEdgePoints() {
		if (edgePoints == null) {
			float sx2 = size.x / 2.0f;
			float sy2 = size.y / 2.0f;
			float sz2 = size.z / 2.0f;
			float invSqrt3 = 0.57735027f; // 1 / sqrt(3)
			float invSqrt2 = 0.70710678f; // 1 / sqrt(2)
			edgePoints = new WWVector[] {
					// - six center side points, starting with base, then front (for speed)
					new WWVector(0, 0, -sz2), new WWVector(0, -sy2, 0), new WWVector(sx2, 0, 0), new WWVector(-sx2, 0, 0), new WWVector(0, sy2, 0), new WWVector(0, 0, sz2),
					// - eight corners
					new WWVector(invSqrt3 * sx2, invSqrt3 * sy2, invSqrt3 * sz2), new WWVector(-invSqrt3 * sx2, invSqrt3 * sy2, invSqrt3 * sz2), new WWVector(invSqrt3 * sx2, -invSqrt3 * sy2, invSqrt3 * sz2), new WWVector(-invSqrt3 * sx2, -invSqrt3 * sy2, invSqrt3 * sz2), new WWVector(invSqrt3 * sx2, invSqrt3 * sy2, -invSqrt3 * sz2), new WWVector(-invSqrt3 * sx2, invSqrt3 * sy2, -invSqrt3 * sz2), new WWVector(invSqrt3 * sx2, -invSqrt3 * sy2, -invSqrt3 * sz2), new WWVector(-invSqrt3 * sx2, -invSqrt3 * sy2, -invSqrt3 * sz2),
					// - twelve half edge points
					new WWVector(invSqrt2 * sx2, invSqrt2 * sy2, 0), new WWVector(-invSqrt2 * sx2, invSqrt2 * sy2, 0), new WWVector(invSqrt2 * sx2, -invSqrt2 * sy2, 0), new WWVector(-invSqrt2 * sx2, -invSqrt2 * sy2, 0), new WWVector(invSqrt2 * sx2, 0, invSqrt2 * sz2), new WWVector(-invSqrt2 * sx2, 0, invSqrt2 * sz2), new WWVector(invSqrt2 * sx2, 0, -invSqrt2 * sz2), new WWVector(-invSqrt2 * sx2, 0, -invSqrt2 * sz2), new WWVector(0, invSqrt2 * sy2, invSqrt2 * sz2), new WWVector(0, -invSqrt2 * sy2, invSqrt2 * sz2), new WWVector(0, invSqrt2 * sy2, -invSqrt2 * sz2), new WWVector(0, -invSqrt2 * sy2, -invSqrt2 * sz2) };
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
