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
	protected boolean isLocalEdgePointActive(WWVector localPoint) {
		return isBoxEdgePointActive(this, localPoint);
	}

	@Override
	public boolean getSupportPoint(WWVector localDir, WWVector out) {
		return getBoxSupportPoint(this, localDir, out);
	}

	@Override
	protected boolean hasHollowInterior() {
		return hollow > 0.0f && size.x > 0.0f && size.y > 0.0f && size.z > 0.0f;
	}

	@Override
	protected boolean getHollowInnerWallDirection(WWVector localPoint, WWVector out) {
		return getBoxHollowInnerWallDirection(this, localPoint, out);
	}

	static boolean getBoxHollowInnerWallDirection(WWSimpleShape shape, WWVector localPoint, WWVector out) {
		if (shape.hollow <= 0.0f || shape.size.x <= 0.0f || shape.size.y <= 0.0f || shape.size.z <= 0.0f) {
			return false;
		}
		if (Math.abs(localPoint.x) > 0.5f * shape.size.x
				|| Math.abs(localPoint.y) > 0.5f * shape.size.y
				|| Math.abs(localPoint.z) > 0.5f * shape.size.z) {
			return false;
		}
		float ax = Math.abs(localPoint.x) / shape.size.x;
		float ay = Math.abs(localPoint.y) / shape.size.y;
		float az = Math.abs(localPoint.z) / shape.size.z;
		if (ax >= ay && ax >= az) {
			out.set(localPoint.x >= 0.0f ? 1.0f : -1.0f, 0.0f, 0.0f);
		} else if (ay >= az) {
			out.set(0.0f, localPoint.y >= 0.0f ? 1.0f : -1.0f, 0.0f);
		} else {
			out.set(0.0f, 0.0f, localPoint.z >= 0.0f ? 1.0f : -1.0f);
		}
		return true;
	}

	@Override
	protected WWVector[] createExtraOverlapPoints() {
		return createBoxExtraOverlapPoints(this);
	}

	static WWVector[] createBoxExtraOverlapPoints(WWSimpleShape shape) {
		if ((shape.hollow <= 0.0f && !shape.hasCutout()) || shape.hollow >= 1.0f || shape.cutoutEnd <= shape.cutoutStart
				|| shape.size.x <= 0.0f || shape.size.y <= 0.0f || shape.size.z <= 0.0f) {
			return null;
		}
		java.util.ArrayList<WWVector> pts = new java.util.ArrayList<WWVector>();
		float sx2 = 0.5f * shape.size.x;
		float sy2 = 0.5f * shape.size.y;
		float sz2 = 0.5f * shape.size.z;
		if (shape.hollow > 0.0f) {
			float hx2 = 0.5f * shape.hollow * shape.size.x;
			float hy2 = 0.5f * shape.hollow * shape.size.y;
			float mx2 = 0.25f * (1.0f + shape.hollow) * shape.size.x;
			float my2 = 0.25f * (1.0f + shape.hollow) * shape.size.y;
			WWVector[] candidates = {
					// 8 inner bore corners
					new WWVector(hx2, hy2, sz2), new WWVector(-hx2, hy2, sz2), new WWVector(hx2, -hy2, sz2), new WWVector(-hx2, -hy2, sz2),
					new WWVector(hx2, hy2, -sz2), new WWVector(-hx2, hy2, -sz2), new WWVector(hx2, -hy2, -sz2), new WWVector(-hx2, -hy2, -sz2),
					// 12 inner bore edge midpoints
					new WWVector(hx2, hy2, 0), new WWVector(-hx2, hy2, 0), new WWVector(hx2, -hy2, 0), new WWVector(-hx2, -hy2, 0),
					new WWVector(hx2, 0, sz2), new WWVector(-hx2, 0, sz2), new WWVector(hx2, 0, -sz2), new WWVector(-hx2, 0, -sz2),
					new WWVector(0, hy2, sz2), new WWVector(0, -hy2, sz2), new WWVector(0, hy2, -sz2), new WWVector(0, -hy2, -sz2),
					// 4 inner wall centers and 8 mid-wall cap centers
					new WWVector(hx2, 0, 0), new WWVector(-hx2, 0, 0), new WWVector(0, hy2, 0), new WWVector(0, -hy2, 0),
					new WWVector(mx2, 0, sz2), new WWVector(-mx2, 0, sz2), new WWVector(0, my2, sz2), new WWVector(0, -my2, sz2),
					new WWVector(mx2, 0, -sz2), new WWVector(-mx2, 0, -sz2), new WWVector(0, my2, -sz2), new WWVector(0, -my2, -sz2)
			};
			for (WWVector p : candidates) {
				shape.applyEdgePointModifiers(p);
				if (isBoxEdgePointActive(shape, p)) {
					pts.add(p);
				}
			}
		}
		if (shape.hasCutout()) {
			double phiStart = 2.0 * Math.PI * shape.cutoutStart + 1e-4;
			double phiEnd = 2.0 * Math.PI * shape.cutoutEnd - 1e-4;
			double[] phis = { phiStart, phiEnd };
			for (double phi : phis) {
				float su = -(float) Math.sin(phi);
				float sv = (float) Math.cos(phi);
				float m = Math.max(Math.abs(su), Math.abs(sv));
				if (m > 1e-6f) {
					float uOut = 0.5f * su / m;
					float vOut = 0.5f * sv / m;
					for (float z : new float[] { -sz2, sz2 }) {
						WWVector pOut = new WWVector(uOut * shape.size.x, vOut * shape.size.y, z);
						shape.applyEdgePointModifiers(pOut);
						pts.add(pOut);
						if (shape.hollow > 0.0f) {
							WWVector pIn = new WWVector(shape.hollow * uOut * shape.size.x, shape.hollow * vOut * shape.size.y, z);
							shape.applyEdgePointModifiers(pIn);
							pts.add(pIn);
						}
					}
				}
			}
			// Include outer mid-cap wall points at sx2/sy2 if not already in pts
			WWVector[] midCaps = {
					new WWVector(sx2, 0, sz2), new WWVector(-sx2, 0, sz2), new WWVector(0, sy2, sz2), new WWVector(0, -sy2, sz2),
					new WWVector(sx2, 0, -sz2), new WWVector(-sx2, 0, -sz2), new WWVector(0, sy2, -sz2), new WWVector(0, -sy2, -sz2)
			};
			for (WWVector p : midCaps) {
				shape.applyEdgePointModifiers(p);
				if (isBoxEdgePointActive(shape, p)) {
					pts.add(p);
				}
			}
		}
		return pts.isEmpty() ? null : pts.toArray(new WWVector[0]);
	}

	static boolean isBoxEdgePointActive(WWSimpleShape shape, WWVector localPoint) {
		if (shape.hollow <= 0.0f && !shape.hasCutout()) {
			return true;
		}
		if (shape.hollow >= 1.0f || shape.cutoutEnd <= shape.cutoutStart
				|| shape.size.x <= 0.0f || shape.size.y <= 0.0f || shape.size.z <= 0.0f) {
			return false;
		}
		float w = localPoint.z / shape.size.z;
		float t = w + 0.5f;
		float fx = 1.0f - shape.taperX * t;
		float fy = 1.0f - shape.taperY * t;
		if (Math.abs(fx) < 1e-6f || Math.abs(fy) < 1e-6f) {
			return shape.hollow <= 0.0f;
		}
		float u = (localPoint.x / shape.size.x - shape.shearX * t) / fx;
		float v = (localPoint.y / shape.size.y - shape.shearY * t) / fy;
		if (shape.hollow > 0.0f && Math.abs(u) < 0.5f * shape.hollow - 1e-5f && Math.abs(v) < 0.5f * shape.hollow - 1e-5f) {
			return false;
		}
		if (shape.hasCutout() && !shape.isInCutoutUV(u, v)) {
			return false;
		}
		return true;
	}

	static boolean getBoxSupportPoint(WWSimpleShape shape, WWVector localDir, WWVector out) {
		if (shape.size.x <= 0.0f || shape.size.y <= 0.0f || shape.size.z <= 0.0f
				|| localDir.isZero() || shape.hollow >= 1.0f || shape.cutoutEnd <= shape.cutoutStart) {
			out.zero();
			return false;
		}
		if (!shape.hasTaperOrShear() && !shape.hasCutout() && shape.twist == 0.0f) {
			float x = (localDir.x > 1e-6f) ? 0.5f * shape.size.x : (localDir.x < -1e-6f ? -0.5f * shape.size.x : 0.0f);
			float y = (localDir.y > 1e-6f) ? 0.5f * shape.size.y : (localDir.y < -1e-6f ? -0.5f * shape.size.y : 0.0f);
			float z = (localDir.z > 1e-6f) ? 0.5f * shape.size.z : (localDir.z < -1e-6f ? -0.5f * shape.size.z : 0.0f);
			if (shape.hollow > 0.0f && x == 0.0f && y == 0.0f) {
				x = 0.25f * (1.0f + shape.hollow) * shape.size.x;
			}
			out.set(x, y, z);
			return true;
		}

		int nSlices = (shape.twist != 0.0f) ? 9 : 2;
		boolean hasCut = shape.hasCutout();
		boolean hasHollow = shape.hollow > 0.0f;
		float bestDot = -Float.MAX_VALUE;
		float bestX = 0.0f, bestY = 0.0f, bestZ = 0.0f;
		boolean found = false;

		float[] candU = new float[13];
		float[] candV = new float[13];

		for (int s = 0; s < nSlices; s++) {
			float t = (nSlices == 2) ? (float) s : ((float) s / (nSlices - 1));
			float z = (t - 0.5f) * shape.size.z;
			float fx = 1.0f - shape.taperX * t;
			float fy = 1.0f - shape.taperY * t;
			float shx = shape.shearX * t * shape.size.x;
			float shy = shape.shearY * t * shape.size.y;
			boolean hasTw = shape.twist != 0.0f;
			float twAngle = hasTw ? (shape.twist * t * (float) (2.0 * Math.PI)) : 0.0f;
			float cTw = hasTw ? (float) Math.cos(twAngle) : 1.0f;
			float sTw = hasTw ? (float) Math.sin(twAngle) : 0.0f;

			int nCand = 0;
			if (!hasCut) {
				float u = (localDir.x * fx > 1e-6f) ? 0.5f : (localDir.x * fx < -1e-6f ? -0.5f : 0.0f);
				float v = (localDir.y * fy > 1e-6f) ? 0.5f : (localDir.y * fy < -1e-6f ? -0.5f : 0.0f);
				if (hasHollow && u == 0.0f && v == 0.0f) {
					u = 0.25f * (1.0f + shape.hollow);
				}
				candU[nCand] = u;
				candV[nCand++] = v;
				if (hasTw) {
					candU[nCand] = 0.5f; candV[nCand++] = 0.5f;
					candU[nCand] = -0.5f; candV[nCand++] = 0.5f;
					candU[nCand] = 0.5f; candV[nCand++] = -0.5f;
					candU[nCand] = -0.5f; candV[nCand++] = -0.5f;
				}
			} else {
				float[][] corners = {{0.5f, 0.5f}, {-0.5f, 0.5f}, {0.5f, -0.5f}, {-0.5f, -0.5f}};
				for (float[] c : corners) {
					if (shape.isInCutoutUV(c[0], c[1])) {
						candU[nCand] = c[0];
						candV[nCand++] = c[1];
					}
				}
				double phiStart = 2.0 * Math.PI * shape.cutoutStart + 1e-4;
				double phiEnd = 2.0 * Math.PI * shape.cutoutEnd - 1e-4;
				double[] phis = {phiStart, phiEnd};
				for (double phi : phis) {
					float su = -(float) Math.sin(phi);
					float sv = (float) Math.cos(phi);
					float m = Math.max(Math.abs(su), Math.abs(sv));
					if (m > 1e-6f) {
						candU[nCand] = 0.5f * su / m;
						candV[nCand++] = 0.5f * sv / m;
						if (hasHollow) {
							candU[nCand] = 0.5f * shape.hollow * su / m;
							candV[nCand++] = 0.5f * shape.hollow * sv / m;
						}
					}
				}
				if (!hasHollow) {
					candU[nCand] = 0.0f;
					candV[nCand++] = 0.0f;
				} else {
					for (float[] c : corners) {
						float iu = shape.hollow * c[0];
						float iv = shape.hollow * c[1];
						if (shape.isInCutoutUV(iu, iv)) {
							candU[nCand] = iu;
							candV[nCand++] = iv;
						}
					}
				}
			}

			for (int k = 0; k < nCand; k++) {
				float x = shape.size.x * fx * candU[k] + shx;
				float y = shape.size.y * fy * candV[k] + shy;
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
			if (penetrationX <= penetrationY && penetrationX <= penetrationZ) { // x
				if (tempPoint.x > 0) {
					penetration.set(-penetrationX, 0, 0);
				} else {
					penetration.set(penetrationX, 0, 0);
				}
			} else if (penetrationY <= penetrationX && penetrationY <= penetrationZ) { // y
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
			if (validInnerX <= penetrationX && validInnerX <= penetrationY && validInnerX <= penetrationZ) {
				if (tempPoint.x > 0) {
					penetration.set(innerPenetrationX, 0, 0);
				} else {
					penetration.set(-innerPenetrationX, 0, 0);
				}
			} else if (validInnerY <= penetrationX && validInnerY <= penetrationY && validInnerY <= penetrationZ) {
				if (tempPoint.y > 0) {
					penetration.set(0, innerPenetrationY, 0);
				} else {
					penetration.set(0, -innerPenetrationY, 0);
				}
			} else if (penetrationX <= penetrationY && penetrationX <= penetrationZ) {
				if (tempPoint.x > 0) {
					penetration.set(-penetrationX, 0, 0);
				} else {
					penetration.set(penetrationX, 0, 0);
				}
			} else if (penetrationY <= penetrationX && penetrationY <= penetrationZ) {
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

	@Override
	public float getProjectedArea(WWVector localDir) {
		return getBoxProjectedArea(this, localDir);
	}

	static float getBoxProjectedArea(WWSimpleShape shape, WWVector localDir) {
		if (shape.size.x <= 0.0f || shape.size.y <= 0.0f || shape.size.z <= 0.0f || localDir.isZero()) {
			return 0.0f;
		}
		float len = localDir.length();
		if (len <= 1e-6f) {
			return 0.0f;
		}
		float dx = Math.abs(localDir.x) / len;
		float dy = Math.abs(localDir.y) / len;
		float dz = Math.abs(localDir.z) / len;
		float h = Math.max(0.0f, Math.min(shape.hollow, 1.0f));
		float cutSpan = Math.max(0.0f, Math.min(shape.cutoutEnd, 1.0f) - Math.max(0.0f, shape.cutoutStart));
		float fxMid = 1.0f - 0.5f * shape.taperX;
		float fyMid = 1.0f - 0.5f * shape.taperY;
		float ax = shape.size.y * shape.size.z * Math.max(0.1f, Math.abs(fyMid));
		float ay = shape.size.x * shape.size.z * Math.max(0.1f, Math.abs(fxMid));
		float az = shape.size.x * shape.size.y * (1.0f - h * h) * cutSpan * Math.max(0.1f, Math.abs(fxMid * fyMid));
		return dx * ax + dy * ay + dz * az;
	}

	@Override
	public float getSubmergedProperties(WWVector localUp, float hMin, float hMax, WWVector outCenterOfBuoyancy) {
		return getBoxSubmergedProperties(this, localUp, hMin, hMax, outCenterOfBuoyancy);
	}

	static float getBoxSubmergedProperties(WWSimpleShape shape, WWVector localUp, float hMin, float hMax, WWVector outCenterOfBuoyancy) {
		outCenterOfBuoyancy.zero();
		float sx = shape.size.x;
		float sy = shape.size.y;
		float sz = shape.size.z;
		if (sx <= 0.0f || sy <= 0.0f || sz <= 0.0f || hMax <= hMin
				|| shape.hollow >= 1.0f || shape.cutoutEnd <= shape.cutoutStart) {
			return 0.0f;
		}

		double nx = localUp.x;
		double ny = localUp.y;
		double nz = localUp.z;
		double h = Math.max(0.0, Math.min(shape.hollow, 1.0));

		if (!shape.hasTaperOrShear() && !shape.hasCutout() && shape.twist == 0.0f) {
			double hx = 0.5 * sx;
			double hy = 0.5 * sy;
			double hz = 0.5 * sz;
			double pMax = Math.abs(nx) * hx + Math.abs(ny) * hy + Math.abs(nz) * hz;
			if (hMax <= -pMax || hMin >= pMax) {
				return 0.0f;
			}
			if (hMin <= -pMax && hMax >= pMax) {
				shape.getCenterOfMass(outCenterOfBuoyancy);
				return shape.getVolume();
			}
			SlabAccumulator acc = new SlabAccumulator();
			SlabAccumulator.addBoxToSlab(acc, -hx, hx, -hy, hy, -hz, hz, nx, ny, nz, hMin, hMax, 1.0);
			if (h > 0.0) {
				SlabAccumulator.addBoxToSlab(acc, -hx * h, hx * h, -hy * h, hy * h, -hz, hz, nx, ny, nz, hMin, hMax, -1.0);
			}
			return acc.finish(outCenterOfBuoyancy);
		}

		if (!shape.hasCutout() && shape.twist == 0.0f && shape.taperX <= 1.0f && shape.taperY <= 1.0f) {
			double hx = 0.5 * sx;
			double hy = 0.5 * sy;
			double hz = 0.5 * sz;
			double fxTop = 1.0 - shape.taperX;
			double fyTop = 1.0 - shape.taperY;
			double shxTop = shape.shearX * sx;
			double shyTop = shape.shearY * sy;

			double[] vx = { -hx, hx, hx, -hx, -hx * fxTop + shxTop, hx * fxTop + shxTop, hx * fxTop + shxTop, -hx * fxTop + shxTop };
			double[] vy = { -hy, -hy, hy, hy, -hy * fyTop + shyTop, -hy * fyTop + shyTop, hy * fyTop + shyTop, hy * fyTop + shyTop };
			double[] vz = { -hz, -hz, -hz, -hz, hz, hz, hz, hz };

			double pMin = Double.MAX_VALUE;
			double pMax = -Double.MAX_VALUE;
			for (int i = 0; i < 8; i++) {
				double p = vx[i] * nx + vy[i] * ny + vz[i] * nz;
				if (p < pMin) pMin = p;
				if (p > pMax) pMax = p;
			}
			if (hMax <= pMin || hMin >= pMax) {
				return 0.0f;
			}
			if (hMin <= pMin && hMax >= pMax) {
				shape.getCenterOfMass(outCenterOfBuoyancy);
				return shape.getVolume();
			}
			SlabAccumulator acc = new SlabAccumulator();
			SlabAccumulator.addHexahedronToSlab(acc, vx, vy, vz, nx, ny, nz, hMin, hMax, 1.0, false);
			if (h > 0.0) {
				double[] ivx = { -hx * h, hx * h, hx * h, -hx * h,
						-hx * h * fxTop + shxTop, hx * h * fxTop + shxTop, hx * h * fxTop + shxTop, -hx * h * fxTop + shxTop };
				double[] ivy = { -hy * h, -hy * h, hy * h, hy * h,
						-hy * h * fyTop + shyTop, -hy * h * fyTop + shyTop, hy * h * fyTop + shyTop, hy * h * fyTop + shyTop };
				SlabAccumulator.addHexahedronToSlab(acc, ivx, ivy, vz, nx, ny, nz, hMin, hMax, -1.0, false);
			}
			return acc.finish(outCenterOfBuoyancy);
		}

		// General modified box (cutout / twist / extreme taper): check support bounds first
		WWVector sup = new WWVector();
		float pMaxEst = Float.MAX_VALUE;
		float pMinEst = -Float.MAX_VALUE;
		if (getBoxSupportPoint(shape, localUp, sup)) {
			pMaxEst = sup.dot(localUp);
		}
		WWVector negUp = new WWVector(-localUp.x, -localUp.y, -localUp.z);
		if (getBoxSupportPoint(shape, negUp, sup)) {
			pMinEst = sup.dot(localUp);
		}
		if (pMinEst <= pMaxEst) {
			float margin = (shape.twist != 0.0f) ? Math.max(1e-3f, 0.01f * shape.extent) : 1e-4f;
			if (hMax <= pMinEst - margin || hMin >= pMaxEst + margin) {
				return 0.0f;
			}
			if (hMin <= pMinEst - margin && hMax >= pMaxEst + margin) {
				shape.getCenterOfMass(outCenterOfBuoyancy);
				return shape.getVolume();
			}
		}

		double cs = Math.max(0.0, Math.min(shape.cutoutStart, 1.0));
		double ce = Math.max(0.0, Math.min(shape.cutoutEnd, 1.0));
		int nSlices = (shape.twist == 0.0f) ? 1 : Math.max(8, Math.min(24, (int) Math.ceil(Math.abs(shape.twist) * 16.0)));
		double[] breaks = {0.125, 0.375, 0.625, 0.875, 1.0};
		double twoPiTwist = shape.twist * 2.0 * Math.PI;
		boolean hasTwist = (shape.twist != 0.0f);
		SlabAccumulator acc = new SlabAccumulator();
		double[] vx = new double[8];
		double[] vy = new double[8];
		double[] vz = new double[8];

		for (int s = 0; s < nSlices; s++) {
			double t0 = (double) s / nSlices;
			double t1 = (double) (s + 1) / nSlices;
			double z0 = (t0 - 0.5) * sz;
			double z1 = (t1 - 0.5) * sz;
			double fx0 = 1.0 - shape.taperX * t0;
			double fy0 = 1.0 - shape.taperY * t0;
			double fx1 = 1.0 - shape.taperX * t1;
			double fy1 = 1.0 - shape.taperY * t1;
			double shx0 = shape.shearX * t0 * sx;
			double shy0 = shape.shearY * t0 * sy;
			double shx1 = shape.shearX * t1 * sx;
			double shy1 = shape.shearY * t1 * sy;
			double c0 = hasTwist ? Math.cos(t0 * twoPiTwist) : 1.0;
			double s0 = hasTwist ? Math.sin(t0 * twoPiTwist) : 0.0;
			double c1 = hasTwist ? Math.cos(t1 * twoPiTwist) : 1.0;
			double s1 = hasTwist ? Math.sin(t1 * twoPiTwist) : 0.0;

			double cur = cs;
			for (double b : breaks) {
				if (cur >= ce) {
					break;
				}
				double next = Math.min(ce, b);
				if (next > cur + 1e-9) {
					double phi1 = 2.0 * Math.PI * cur;
					double su1 = -Math.sin(phi1), sv1 = Math.cos(phi1);
					double m1 = Math.max(Math.abs(su1), Math.abs(sv1));
					double u1 = 0.5 * su1 / m1, v1 = 0.5 * sv1 / m1;

					double phi2 = 2.0 * Math.PI * next;
					double su2 = -Math.sin(phi2), sv2 = Math.cos(phi2);
					double m2 = Math.max(Math.abs(su2), Math.abs(sv2));
					double u2 = 0.5 * su2 / m2, v2 = 0.5 * sv2 / m2;

					double[] uPts = { h * u1, u1, u2, h * u2 };
					double[] vPts = { h * v1, v1, v2, h * v2 };
					for (int k = 0; k < 4; k++) {
						double xb = sx * fx0 * uPts[k] + shx0;
						double yb = sy * fy0 * vPts[k] + shy0;
						vx[k] = hasTwist ? (c0 * xb + s0 * yb) : xb;
						vy[k] = hasTwist ? (c0 * yb - s0 * xb) : yb;
						vz[k] = z0;

						double xt = sx * fx1 * uPts[k] + shx1;
						double yt = sy * fy1 * vPts[k] + shy1;
						vx[4 + k] = hasTwist ? (c1 * xt + s1 * yt) : xt;
						vy[4 + k] = hasTwist ? (c1 * yt - s1 * xt) : yt;
						vz[4 + k] = z1;
					}
					SlabAccumulator.addHexahedronToSlab(acc, vx, vy, vz, nx, ny, nz, hMin, hMax, 1.0, hasTwist);
				}
				cur = next;
			}
		}
		return acc.finish(outCenterOfBuoyancy);
	}
}
