package com.gallantrealm.myworld.model;

/**
 * Exact polyhedral slab clipper that computes the submerged volume and center of buoyancy
 * (centroid of the submerged region) for buoyancy physics.
 *
 * <h3>What is a &ldquo;Slab&rdquo;?</h3>
 * <p>In 3D geometry, a <b>slab</b> is the region bounded between two parallel planes:
 * {@code hMin <= dot(p, n) <= hMax}. A body of fluid spans vertically from its bottom
 * ({@code liquidBottom}) to its surface ({@code liquidTop}) along world {@code +Z}. When
 * transformed into an object's local coordinate frame ({@code n = localUp}), that fluid layer
 * forms a slab bounded by {@code hMin} and {@code hMax}. This class clips the object's 3D
 * polyhedral faces against both slab planes, discarding everything above the surface or below
 * the bottom so only the submerged slice contributes to volume and center of buoyancy.
 *
 * <h3>Role in Buoyancy Physics</h3>
 * <p>To model orientation-accurate buoyancy in {@code NeonPhysicsThread}, an object's submerged
 * geometry cannot be approximated by an axis-aligned bounding box:
 * <ul>
 *   <li><b>Submerged volume</b> determines the magnitude of Archimedes' upward buoyant force
 *       ({@code rho_fluid * V_sub * g}) and therefore the true floating draft for any object tilt.</li>
 *   <li><b>Center of buoyancy</b> (the geometric centroid of the submerged volume) is where the
 *       upward buoyant force acts. When a floating hull or plank tilts, the deeper side displaces
 *       more fluid, shifting the center of buoyancy away from the center of mass and creating the
 *       lever arm {@code (COB - COM) x F_buoyancy} that produces stabilizing righting torque
 *       (or capsizing torque for top-heavy/unstable geometries).</li>
 * </ul>
 * Shapes such as {@link WWObject}, {@link WWBox}, {@link WWSculpty}, and {@link WWTerrain} express
 * the horizontal fluid layer as a local-space slab {@code hMin <= dot(p, n) <= hMax} (where
 * {@code n} is world {@code +Z} transformed into the object's local frame) and feed their
 * boundary faces into this accumulator via {@link WWObject#getSubmergedProperties}.
 *
 * <h3>Algorithm &amp; Geometric Concepts</h3>
 * <ol>
 *   <li><b>Sutherland–Hodgman half-space clipping:</b> Each outward-wound boundary face
 *       ({@link #setTri} or {@link #setQuad}) is clipped by {@link #addClippedFace} against the
 *       fluid top plane {@code dot(v, n) <= hMax} and then against the fluid bottom plane
 *       {@code dot(v, n) >= hMin}.</li>
 *   <li><b>Implicit waterline/floor cap closure:</b> Whenever a face is sliced by {@code hMax} or
 *       {@code hMin}, the segment between its entry and exit intersection points is a boundary edge
 *       of the horizontal cut cap. Adding a triangle from the plane's reference point
 *       ({@code hMax * n} or {@code hMin * n}) to that entry–exit edge closes the clipped volume
 *       via the divergence theorem without needing to collect or sort cap polygon vertices.</li>
 *   <li><b>Signed tetrahedral integration:</b> Every surviving boundary triangle and cap triangle
 *       {@code (v0, v1, v2)} forms a signed tetrahedron with the local origin, accumulating
 *       {@code vol6 = sum sign * det(v0, v1, v2)} ({@code 6 * V}) and first moment
 *       {@code mom24 = sum v6 * (v0 + v1 + v2)} ({@code 24 * integral(v dV)}). Passing
 *       {@code sign = -1.0} subtracts hollow interior cavities cleanly, and {@link #finish}
 *       returns {@code vol6 / 6} and centroid {@code mom24 / (4 * vol6)}.</li>
 *   <li><b>Twisted quad handling:</b> In {@link #addHexahedronToSlab}, non-planar twisted side
 *       quads are subdivided as a symmetric 4-triangle fan around the quad centroid so first-order
 *       diagonal triangulation bias cancels out.</li>
 * </ol>
 */
public final class SlabAccumulator {
	double vol6 = 0.0;
	double mom24X = 0.0;
	double mom24Y = 0.0;
	double mom24Z = 0.0;
	final double[] ax = new double[8];
	final double[] ay = new double[8];
	final double[] az = new double[8];
	final double[] bx = new double[8];
	final double[] by = new double[8];
	final double[] bz = new double[8];
	final double[] cx = new double[8];
	final double[] cy = new double[8];
	final double[] cz = new double[8];

	public void addTriangle(double x0, double y0, double z0,
	                        double x1, double y1, double z1,
	                        double x2, double y2, double z2, double sign) {
		double cpx = y1 * z2 - z1 * y2;
		double cpy = z1 * x2 - x1 * z2;
		double cpz = x1 * y2 - y1 * x2;
		double v6 = sign * (x0 * cpx + y0 * cpy + z0 * cpz);
		vol6 += v6;
		mom24X += v6 * (x0 + x1 + x2);
		mom24Y += v6 * (y0 + y1 + y2);
		mom24Z += v6 * (z0 + z1 + z2);
	}

	public void setQuad(double x0, double y0, double z0,
	                    double x1, double y1, double z1,
	                    double x2, double y2, double z2,
	                    double x3, double y3, double z3) {
		ax[0] = x0; ay[0] = y0; az[0] = z0;
		ax[1] = x1; ay[1] = y1; az[1] = z1;
		ax[2] = x2; ay[2] = y2; az[2] = z2;
		ax[3] = x3; ay[3] = y3; az[3] = z3;
	}

	public void setTri(double x0, double y0, double z0,
	                   double x1, double y1, double z1,
	                   double x2, double y2, double z2) {
		ax[0] = x0; ay[0] = y0; az[0] = z0;
		ax[1] = x1; ay[1] = y1; az[1] = z1;
		ax[2] = x2; ay[2] = y2; az[2] = z2;
	}

	public void addClippedFace(int nVerts, double nx, double ny, double nz, double hMin, double hMax, double sign) {
		int nb = 0;
		double enterMaxX = 0, enterMaxY = 0, enterMaxZ = 0;
		double exitMaxX = 0, exitMaxY = 0, exitMaxZ = 0;
		boolean hasEnterMax = false, hasExitMax = false;
		for (int i = 0; i < nVerts; i++) {
			int j = (i + 1 == nVerts) ? 0 : i + 1;
			double x0 = ax[i], y0 = ay[i], z0 = az[i];
			double x1 = ax[j], y1 = ay[j], z1 = az[j];
			double d0 = x0 * nx + y0 * ny + z0 * nz - hMax;
			double d1 = x1 * nx + y1 * ny + z1 * nz - hMax;
			if (d0 <= 0.0) {
				bx[nb] = x0; by[nb] = y0; bz[nb] = z0; nb++;
				if (d1 > 0.0) {
					double t = d0 / (d0 - d1);
					double ix = x0 + t * (x1 - x0);
					double iy = y0 + t * (y1 - y0);
					double iz = z0 + t * (z1 - z0);
					bx[nb] = ix; by[nb] = iy; bz[nb] = iz; nb++;
					exitMaxX = ix; exitMaxY = iy; exitMaxZ = iz;
					hasExitMax = true;
				}
			} else if (d1 <= 0.0) {
				double t = d0 / (d0 - d1);
				double ix = x0 + t * (x1 - x0);
				double iy = y0 + t * (y1 - y0);
				double iz = z0 + t * (z1 - z0);
				bx[nb] = ix; by[nb] = iy; bz[nb] = iz; nb++;
				enterMaxX = ix; enterMaxY = iy; enterMaxZ = iz;
				hasEnterMax = true;
			}
		}
		if (hasEnterMax && hasExitMax) {
			addTriangle(hMax * nx, hMax * ny, hMax * nz,
					enterMaxX, enterMaxY, enterMaxZ,
					exitMaxX, exitMaxY, exitMaxZ, sign);
		}
		if (nb < 3) {
			return;
		}

		int nc = 0;
		double enterMinX = 0, enterMinY = 0, enterMinZ = 0;
		double exitMinX = 0, exitMinY = 0, exitMinZ = 0;
		boolean hasEnterMin = false, hasExitMin = false;
		for (int i = 0; i < nb; i++) {
			int j = (i + 1 == nb) ? 0 : i + 1;
			double x0 = bx[i], y0 = by[i], z0 = bz[i];
			double x1 = bx[j], y1 = by[j], z1 = bz[j];
			double d0 = hMin - (x0 * nx + y0 * ny + z0 * nz);
			double d1 = hMin - (x1 * nx + y1 * ny + z1 * nz);
			if (d0 <= 0.0) {
				cx[nc] = x0; cy[nc] = y0; cz[nc] = z0; nc++;
				if (d1 > 0.0) {
					double t = d0 / (d0 - d1);
					double ix = x0 + t * (x1 - x0);
					double iy = y0 + t * (y1 - y0);
					double iz = z0 + t * (z1 - z0);
					cx[nc] = ix; cy[nc] = iy; cz[nc] = iz; nc++;
					exitMinX = ix; exitMinY = iy; exitMinZ = iz;
					hasExitMin = true;
				}
			} else if (d1 <= 0.0) {
				double t = d0 / (d0 - d1);
				double ix = x0 + t * (x1 - x0);
				double iy = y0 + t * (y1 - y0);
				double iz = z0 + t * (z1 - z0);
				cx[nc] = ix; cy[nc] = iy; cz[nc] = iz; nc++;
				enterMinX = ix; enterMinY = iy; enterMinZ = iz;
				hasEnterMin = true;
			}
		}
		if (hasEnterMin && hasExitMin) {
			addTriangle(hMin * nx, hMin * ny, hMin * nz,
					enterMinX, enterMinY, enterMinZ,
					exitMinX, exitMinY, exitMinZ, sign);
		}
		if (nc < 3) {
			return;
		}
		for (int i = 1; i + 1 < nc; i++) {
			addTriangle(cx[0], cy[0], cz[0],
					cx[i], cy[i], cz[i],
					cx[i + 1], cy[i + 1], cz[i + 1], sign);
		}
	}

	public float finish(WWVector outCenterOfBuoyancy) {
		if (vol6 <= 1e-12) {
			outCenterOfBuoyancy.zero();
			return 0.0f;
		}
		double vol = vol6 / 6.0;
		double inv24V = 1.0 / (4.0 * vol6);
		outCenterOfBuoyancy.set(
				(float) (mom24X * inv24V),
				(float) (mom24Y * inv24V),
				(float) (mom24Z * inv24V)
		);
		return (float) vol;
	}

	public static void addBoxToSlab(SlabAccumulator acc,
	                                double x0, double x1, double y0, double y1, double z0, double z1,
	                                double nx, double ny, double nz, double hMin, double hMax, double sign) {
		acc.setQuad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
		acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
		acc.setQuad(x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1);
		acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
		acc.setQuad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
		acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
		acc.setQuad(x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
		acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
		acc.setQuad(x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0);
		acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
		acc.setQuad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
		acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
	}

	public static void addHexahedronToSlab(SlabAccumulator acc,
	                                       double[] vx, double[] vy, double[] vz,
	                                       double nx, double ny, double nz, double hMin, double hMax,
	                                       double sign, boolean triangulateSides) {
		// Bottom face (0,3,2,1), Top face (4,5,6,7), Sides (0,1,5,4), (1,2,6,5), (2,3,7,6), (3,0,4,7)
		// Assumes bottom (0,1,2,3) is CCW when viewed from +Z, top (4,5,6,7) is CCW when viewed from +Z.
		if (triangulateSides) {
			acc.setTri(vx[0], vy[0], vz[0], vx[3], vy[3], vz[3], vx[2], vy[2], vz[2]);
			acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
			acc.setTri(vx[0], vy[0], vz[0], vx[2], vy[2], vz[2], vx[1], vy[1], vz[1]);
			acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
			acc.setTri(vx[4], vy[4], vz[4], vx[5], vy[5], vz[5], vx[6], vy[6], vz[6]);
			acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
			acc.setTri(vx[4], vy[4], vz[4], vx[6], vy[6], vz[6], vx[7], vy[7], vz[7]);
			acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
			for (int e = 0; e < 4; e++) {
				int eNext = (e + 1) & 3;
				int b0 = e, b1 = eNext, t0 = 4 + e, t1 = 4 + eNext;
				double mx = 0.25 * (vx[b0] + vx[b1] + vx[t1] + vx[t0]);
				double my = 0.25 * (vy[b0] + vy[b1] + vy[t1] + vy[t0]);
				double mz = 0.25 * (vz[b0] + vz[b1] + vz[t1] + vz[t0]);
				acc.setTri(vx[b0], vy[b0], vz[b0], vx[b1], vy[b1], vz[b1], mx, my, mz);
				acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
				acc.setTri(vx[b1], vy[b1], vz[b1], vx[t1], vy[t1], vz[t1], mx, my, mz);
				acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
				acc.setTri(vx[t1], vy[t1], vz[t1], vx[t0], vy[t0], vz[t0], mx, my, mz);
				acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
				acc.setTri(vx[t0], vy[t0], vz[t0], vx[b0], vy[b0], vz[b0], mx, my, mz);
				acc.addClippedFace(3, nx, ny, nz, hMin, hMax, sign);
			}
		} else {
			acc.setQuad(vx[0], vy[0], vz[0], vx[3], vy[3], vz[3], vx[2], vy[2], vz[2], vx[1], vy[1], vz[1]);
			acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
			acc.setQuad(vx[4], vy[4], vz[4], vx[5], vy[5], vz[5], vx[6], vy[6], vz[6], vx[7], vy[7], vz[7]);
			acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
			for (int e = 0; e < 4; e++) {
				int eNext = (e + 1) & 3;
				int b0 = e, b1 = eNext, t0 = 4 + e, t1 = 4 + eNext;
				acc.setQuad(vx[b0], vy[b0], vz[b0], vx[b1], vy[b1], vz[b1], vx[t1], vy[t1], vz[t1], vx[t0], vy[t0], vz[t0]);
				acc.addClippedFace(4, nx, ny, nz, hMin, hMax, sign);
			}
		}
	}
}
