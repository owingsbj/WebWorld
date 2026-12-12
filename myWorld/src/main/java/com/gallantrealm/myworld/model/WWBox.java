package com.gallantrealm.myworld.model;

import java.io.IOException;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;

/**
 * Represents a box shape. Variants are pyramids, prism shapes.
 */
public class WWBox extends WWSimpleShape {
	static final long serialVersionUID = 1L;

	public boolean noXPenetration;
	public boolean noYPenetration;
	public boolean noZPenetration;

	public WWBox() {
		super();
	}

	public WWBox(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
	}

	@Override
	public void send(DataOutputStreamX os) throws IOException {
		os.writeBoolean(noXPenetration);
		os.writeBoolean(noYPenetration);
		os.writeBoolean(noZPenetration);
		super.send(os);
	}

	@Override
	public void receive(DataInputStreamX is) throws IOException {
		noXPenetration = is.readBoolean();
		noYPenetration = is.readBoolean();
		noZPenetration = is.readBoolean();
		super.receive(is);
	}

	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createBoxRendering(this, worldTime);
	}

	@Override
	public void getPenetration(WWVector point, WWVector position, WWQuaternion rotation, long worldTime, WWVector tempPoint, WWVector penetration) {
		getBoxPenetration(this, point, position, rotation, worldTime, tempPoint, penetration, noXPenetration, noYPenetration, noZPenetration);
	}

	static void getBoxPenetration(WWSimpleShape shape, WWVector point, WWVector position, WWQuaternion rotation, long worldTime,
	                              WWVector tempPoint, WWVector penetration,
	                              boolean noXPenetration, boolean noYPenetration, boolean noZPenetration) {

		// Anti-transform
		tempPoint.x = point.x;
		tempPoint.y = point.y;
		tempPoint.z = point.z;
		antiTransform(tempPoint, position, rotation, worldTime);

		if (shape.size.x <= 0.0f || shape.size.y <= 0.0f || shape.size.z <= 0.0f) {
			penetration.zero();
			return;
		}

		if (shape.hasTaperOrShear()) {
			float hz = shape.size.z / 2.0f;
			float dTop = hz - tempPoint.z;
			float dBottom = tempPoint.z + hz;
			if (dTop < 0.0f || dBottom < 0.0f) {
				penetration.zero();
				return;
			}

			float t = tempPoint.z / shape.size.z + 0.5f;
			float fx = 1.0f - shape.taperX * t;
			float fy = 1.0f - shape.taperY * t;
			float absFx = Math.abs(fx);
			float absFy = Math.abs(fy);
			if (absFx < 1e-6f || absFy < 1e-6f) {
				penetration.zero();
				return;
			}

			float cx = shape.shearX * t * shape.size.x;
			float cy = shape.shearY * t * shape.size.y;
			float hx = 0.5f * shape.size.x * absFx;
			float hy = 0.5f * shape.size.y * absFy;
			float dx = tempPoint.x - cx;
			float dy = tempPoint.y - cy;

			float rawPosX = hx - dx;
			float rawNegX = hx + dx;
			float rawPosY = hy - dy;
			float rawNegY = hy + dy;
			if (rawPosX < 0.0f || rawNegX < 0.0f || rawPosY < 0.0f || rawNegY < 0.0f) {
				penetration.zero();
				return;
			}

			float hollow = shape.hollow;
			if (hollow > 0.0f && Math.abs(dx) < hollow * hx && Math.abs(dy) < hollow * hy) {
				penetration.zero();
				return;
			}

			if (shape.cutoutStart != 0.0f || shape.cutoutEnd != 1.0f) {
				float u = dx / (shape.size.x * fx);
				float v = dy / (shape.size.y * fy);
				float theta = FastMath.atan2(u, v);
				float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
				if (cutPoint < shape.cutoutStart || cutPoint > shape.cutoutEnd) {
					penetration.zero();
					return;
				}
			}

			boolean ignoreX = (hollow == 0.0f && noXPenetration);
			boolean ignoreY = (hollow == 0.0f && !noXPenetration && noYPenetration);
			boolean ignoreZ = (hollow == 0.0f && !noXPenetration && !noYPenetration && noZPenetration);

			float sxSign = (fx >= 0.0f) ? 1.0f : -1.0f;
			float sySign = (fy >= 0.0f) ? 1.0f : -1.0f;
			float sxOverSz = shape.size.x / shape.size.z;
			float syOverSz = shape.size.y / shape.size.z;

			float bestD = Float.MAX_VALUE;
			float bestPx = 0.0f;
			float bestPy = 0.0f;
			float bestPz = 0.0f;

			// +X face
			if (!ignoreX) {
				float nz = (0.5f * sxSign * shape.taperX - shape.shearX) * sxOverSz;
				float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
				float d = rawPosX * invLen;
				if (d < bestD) {
					bestD = d;
					bestPx = -d * invLen;
					bestPy = 0.0f;
					bestPz = -d * nz * invLen;
				}
			}
			// -X face
			if (!ignoreX) {
				float nz = (0.5f * sxSign * shape.taperX + shape.shearX) * sxOverSz;
				float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
				float d = rawNegX * invLen;
				if (d < bestD) {
					bestD = d;
					bestPx = d * invLen;
					bestPy = 0.0f;
					bestPz = -d * nz * invLen;
				}
			}
			// +Y face
			if (!ignoreY) {
				float nz = (0.5f * sySign * shape.taperY - shape.shearY) * syOverSz;
				float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
				float d = rawPosY * invLen;
				if (d < bestD) {
					bestD = d;
					bestPx = 0.0f;
					bestPy = -d * invLen;
					bestPz = -d * nz * invLen;
				}
			}
			// -Y face
			if (!ignoreY) {
				float nz = (0.5f * sySign * shape.taperY + shape.shearY) * syOverSz;
				float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
				float d = rawNegY * invLen;
				if (d < bestD) {
					bestD = d;
					bestPx = 0.0f;
					bestPy = d * invLen;
					bestPz = -d * nz * invLen;
				}
			}
			// +Z face
			if (!ignoreZ && dTop < bestD) {
				bestD = dTop;
				bestPx = 0.0f;
				bestPy = 0.0f;
				bestPz = -dTop;
			}
			// -Z face
			if (!ignoreZ && dBottom < bestD) {
				bestD = dBottom;
				bestPx = 0.0f;
				bestPy = 0.0f;
				bestPz = dBottom;
			}

			// Inner hollow walls
			if (hollow > 0.0f) {
				float inHx = hollow * hx;
				float inHy = hollow * hy;
				if (Math.abs(dy) <= inHy && Math.abs(dx) >= inHx) {
					if (dx >= 0.0f) {
						float rawInX = dx - inHx;
						float nz = (shape.shearX - 0.5f * hollow * sxSign * shape.taperX) * sxOverSz;
						float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
						float d = rawInX * invLen;
						if (d < bestD) {
							bestD = d;
							bestPx = d * invLen;
							bestPy = 0.0f;
							bestPz = -d * nz * invLen;
						}
					} else {
						float rawInX = -dx - inHx;
						float nz = -(shape.shearX + 0.5f * hollow * sxSign * shape.taperX) * sxOverSz;
						float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
						float d = rawInX * invLen;
						if (d < bestD) {
							bestD = d;
							bestPx = -d * invLen;
							bestPy = 0.0f;
							bestPz = -d * nz * invLen;
						}
					}
				}
				if (Math.abs(dx) <= inHx && Math.abs(dy) >= inHy) {
					if (dy >= 0.0f) {
						float rawInY = dy - inHy;
						float nz = (shape.shearY - 0.5f * hollow * sySign * shape.taperY) * syOverSz;
						float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
						float d = rawInY * invLen;
						if (d < bestD) {
							bestD = d;
							bestPx = 0.0f;
							bestPy = d * invLen;
							bestPz = -d * nz * invLen;
						}
					} else {
						float rawInY = -dy - inHy;
						float nz = -(shape.shearY + 0.5f * hollow * sySign * shape.taperY) * syOverSz;
						float invLen = 1.0f / (float) Math.sqrt(1.0f + nz * nz);
						float d = rawInY * invLen;
						if (d < bestD) {
							bestD = d;
							bestPx = 0.0f;
							bestPy = -d * invLen;
							bestPz = -d * nz * invLen;
						}
					}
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

		// Get possible penetration in each dimension
		float penetrationX = shape.size.x / 2.0f - (tempPoint.x < 0 ? -tempPoint.x : tempPoint.x);
		float penetrationY = shape.size.y / 2.0f - (tempPoint.y < 0 ? -tempPoint.y : tempPoint.y);
		float penetrationZ = shape.size.z / 2.0f - (tempPoint.z < 0 ? -tempPoint.z : tempPoint.z);

		// If penetration is not occuring in all dimensions, then the point is not penetrating
		if (penetrationX < 0 || penetrationY < 0 || penetrationZ < 0) {
			penetration.zero();
			return;
		}

		// Doesnt overlap if x,y < hollow point
		if (shape.hollow > 0 && Math.abs(tempPoint.x) < shape.hollow * shape.size.x / 2.0f && Math.abs(tempPoint.y) < shape.hollow * shape.size.y / 2.0f) {
			penetration.zero();
			return;
		}

		// Doesnt overlap if x,y is in cutout area
		if (shape.cutoutStart != 0 || shape.cutoutEnd != 1) {
			float theta = FastMath.atan2(tempPoint.x, tempPoint.y);
			float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
			if (cutPoint < shape.cutoutStart || cutPoint > shape.cutoutEnd) {
				penetration.zero();
				return;
			}
		}

		if (shape.hollow == 0) {

			if (noXPenetration) {
				penetrationX = 100;
			} else if (noYPenetration) {
				penetrationY = 100;
			} else if (noZPenetration) {
				penetrationZ = 100;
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
				if (tempPoint.z > 0) {
					penetration.set(0, 0, -penetrationZ);
				} else {
					penetration.set(0, 0, penetrationZ);
				}
			}

		} else {

			// Get possible inner penetration in each dimension
			float innerPenetrationX = Math.abs(tempPoint.x) - shape.size.x / 2.0f * shape.hollow;
			float innerPenetrationY = Math.abs(tempPoint.y) - shape.size.y / 2.0f * shape.hollow;
			float validInnerX = (innerPenetrationY <= 0 && innerPenetrationX >= 0) ? innerPenetrationX : Float.MAX_VALUE;
			float validInnerY = (innerPenetrationX <= 0 && innerPenetrationY >= 0) ? innerPenetrationY : Float.MAX_VALUE;

			// Choose the dimension or inner dimension with the least penetration as the side that is penetrated
			if (validInnerX < penetrationX && validInnerX < penetrationY && validInnerX < penetrationZ) {
				if (tempPoint.x > 0) {
					penetration.set(innerPenetrationX, 0, 0);
				} else {
					penetration.set(-innerPenetrationX, 0, 0);
				}
			} else if (validInnerY < penetrationX && validInnerY < penetrationY && validInnerY < penetrationZ) {
				if (tempPoint.y > 0) {
					penetration.set(0, innerPenetrationY, 0);
				} else {
					penetration.set(0, -innerPenetrationY, 0);
				}
			} else if (penetrationX < penetrationY && penetrationX < penetrationZ) {
				if (tempPoint.x > 0) {
					penetration.set(-penetrationX, 0, 0);
				} else {
					penetration.set(penetrationX, 0, 0);
				}
			} else if (penetrationY < penetrationX && penetrationY < penetrationZ) {
				if (tempPoint.y > 0) {
					penetration.set(0, -penetrationY, 0);
				} else {
					penetration.set(0, penetrationY, 0);
				}
			} else { // z
				if (tempPoint.z > 0) {
					penetration.set(0, 0, -penetrationZ);
				} else {
					penetration.set(0, 0, penetrationZ);
				}
			}
		}

		rotate(penetration, rotation);
	}

	@Override
	public float getVolume() {
		if (!hasShapeModifiers()) {
			return super.getVolume();
		}
		ensureBoxMassProperties(this);
		return cachedVolume;
	}

	@Override
	public void getCenterOfMass(WWVector centerOfMass) {
		if (!hasShapeModifiers()) {
			centerOfMass.zero();
			return;
		}
		ensureBoxMassProperties(this);
		centerOfMass.set(cachedComX, cachedComY, cachedComZ);
	}

	@Override
	public void getUnitMomentOfInertia(WWVector unitMomentOfInertia) {
		if (!hasShapeModifiers()) {
			super.getUnitMomentOfInertia(unitMomentOfInertia);
			return;
		}
		ensureBoxMassProperties(this);
		unitMomentOfInertia.set(cachedUnitIx, cachedUnitIy, cachedUnitIz);
	}

	static void ensureBoxMassProperties(WWSimpleShape shape) {
		if (shape.isMassPropsCacheValid()) {
			return;
		}
		double h = Math.max(0.0, Math.min(shape.hollow, 1.0));
		double cs = Math.max(0.0, Math.min(shape.cutoutStart, 1.0));
		double ce = Math.max(0.0, Math.min(shape.cutoutEnd, 1.0));
		if (shape.size.x <= 0.0f || shape.size.y <= 0.0f || shape.size.z <= 0.0f || h >= 1.0 || ce <= cs) {
			shape.storeMassPropsCache(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
			return;
		}

		double m0, mu, mv, muu, mvv, muv;
		if (cs <= 0.0 && ce >= 1.0) {
			double h2 = h * h;
			double h4 = h2 * h2;
			m0 = 1.0 - h2;
			mu = 0.0;
			mv = 0.0;
			muu = (1.0 - h4) / 12.0;
			mvv = muu;
			muv = 0.0;
		} else {
			double h2 = h * h;
			double h3 = h2 * h;
			double h4 = h3 * h;
			double f0 = 1.0 - h2;
			double f1 = 1.0 - h3;
			double f2 = 1.0 - h4;
			m0 = 0.0;
			mu = 0.0;
			mv = 0.0;
			muu = 0.0;
			mvv = 0.0;
			muv = 0.0;

			double[] breaks = {0.125, 0.375, 0.625, 0.875, 1.0};
			double cur = cs;
			for (double b : breaks) {
				if (cur >= ce) {
					break;
				}
				double next = Math.min(ce, b);
				if (next > cur) {
					double phi1 = 2.0 * Math.PI * cur;
					double s1 = -Math.sin(phi1);
					double k1 = Math.cos(phi1);
					double m1 = Math.max(Math.abs(s1), Math.abs(k1));
					double u1 = 0.5 * s1 / m1;
					double v1 = 0.5 * k1 / m1;

					double phi2 = 2.0 * Math.PI * next;
					double s2 = -Math.sin(phi2);
					double k2 = Math.cos(phi2);
					double m2 = Math.max(Math.abs(s2), Math.abs(k2));
					double u2 = 0.5 * s2 / m2;
					double v2 = 0.5 * k2 / m2;

					double triArea = 0.5 * Math.abs(u1 * v2 - u2 * v1);
					m0 += triArea * f0;
					mu += triArea * ((u1 + u2) / 3.0) * f1;
					mv += triArea * ((v1 + v2) / 3.0) * f1;
					muu += triArea * ((u1 * u1 + u1 * u2 + u2 * u2) / 6.0) * f2;
					mvv += triArea * ((v1 * v1 + v1 * v2 + v2 * v2) / 6.0) * f2;
					muv += triArea * ((2.0 * u1 * v1 + u1 * v2 + u2 * v1 + 2.0 * u2 * v2) / 12.0) * f2;
				}
				cur = next;
			}
		}

		shape.integrateExtrudedCrossSection(m0, mu, mv, muu, mvv, muv);
	}
}
