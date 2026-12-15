package com.gallantrealm.myworld.model;

import org.junit.Assert;
import org.junit.Test;

public class ShapeMassPropertiesTest {

	private static final float EPS = 1e-4f;
	private static final float NUM_EPS = 1e-2f;

	@Test
	public void testBoxVolumeComAndInertia() {
		WWBox box = new WWBox(2.0f, 3.0f, 4.0f);
		box.setDensity(2.5f);

		Assert.assertEquals(24.0f, box.getVolume(), EPS);
		Assert.assertEquals(60.0f, box.getMass(), EPS);

		WWVector com = box.getCenterOfMass();
		Assert.assertEquals(0.0f, com.x, EPS);
		Assert.assertEquals(0.0f, com.y, EPS);
		Assert.assertEquals(0.0f, com.z, EPS);

		WWVector moi = box.getMomentOfInertia();
		// Ix = m*(sy^2+sz^2)/12 = 60*(9+16)/12 = 125
		// Iy = m*(sx^2+sz^2)/12 = 60*(4+16)/12 = 100
		// Iz = m*(sx^2+sy^2)/12 = 60*(4+9)/12 = 65
		Assert.assertEquals(125.0f, moi.x, EPS);
		Assert.assertEquals(100.0f, moi.y, EPS);
		Assert.assertEquals(65.0f, moi.z, EPS);

		WWVector unitMoi = new WWVector();
		box.getUnitMomentOfInertia(unitMoi);
		Assert.assertEquals(25.0f / 12.0f, unitMoi.x, EPS);
		Assert.assertEquals(20.0f / 12.0f, unitMoi.y, EPS);
		Assert.assertEquals(13.0f / 12.0f, unitMoi.z, EPS);
	}

	@Test
	public void testZeroDensityAndZeroSizeFallback() {
		WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
		sphere.setDensity(0.0f);
		Assert.assertEquals(0.0f, sphere.getMass(), EPS);
		WWVector moi = sphere.getMomentOfInertia();
		Assert.assertEquals(0.0f, moi.x, EPS);
		Assert.assertEquals(0.0f, moi.y, EPS);
		Assert.assertEquals(0.0f, moi.z, EPS);

		WWVector unitMoi = new WWVector();
		sphere.getUnitMomentOfInertia(unitMoi);
		// Solid sphere R=1: I/m = 2/5 R^2 = 0.4
		Assert.assertEquals(0.4f, unitMoi.x, EPS);
		Assert.assertEquals(0.4f, unitMoi.y, EPS);
		Assert.assertEquals(0.4f, unitMoi.z, EPS);

		WWBox empty = new WWBox(0.0f, 2.0f, 2.0f);
		Assert.assertEquals(0.0f, empty.getVolume(), EPS);
		empty.getUnitMomentOfInertia(unitMoi);
		Assert.assertEquals(0.0f, unitMoi.x, EPS);
	}

	@Test
	public void testBoxHollowAndPyramidTaper() {
		// Hollow box
		WWBox hollowBox = new WWBox(2.0f, 2.0f, 2.0f);
		hollowBox.setDensity(1.0f);
		hollowBox.setHollow(0.5f);
		// Volume = (1 - 0.25) * 8 = 6
		Assert.assertEquals(6.0f, hollowBox.getVolume(), EPS);
		Assert.assertEquals(0.0f, hollowBox.getCenterOfMass().z, EPS);
		// Iz/m = (1 - h^4)/(1 - h^2) * (sx^2 + sy^2)/12 = (1 - 1/16)/(1 - 1/4) * 8/12 = (15/16)/(3/4) * 2/3 = 5/6
		WWVector hollowUnit = new WWVector();
		hollowBox.getUnitMomentOfInertia(hollowUnit);
		Assert.assertEquals(5.0f / 6.0f, hollowUnit.z, EPS);

		// Square pyramid: taperX = 1, taperY = 1 -> V = (1/3)*sx*sy*sz, COM.z = -sz/4
		WWBox pyramid = new WWBox(2.0f, 4.0f, 6.0f);
		pyramid.setDensity(1.5f);
		pyramid.setTaper(1.0f, 1.0f);
		float expectedVol = (2.0f * 4.0f * 6.0f) / 3.0f;
		Assert.assertEquals(expectedVol, pyramid.getVolume(), EPS);
		Assert.assertEquals(expectedVol * 1.5f, pyramid.getMass(), EPS);

		WWVector com = pyramid.getCenterOfMass();
		Assert.assertEquals(0.0f, com.x, EPS);
		Assert.assertEquals(0.0f, com.y, EPS);
		Assert.assertEquals(-1.5f, com.z, EPS); // -sz / 4

		// Exact Iz/m for square pyramid of width sx, sy: (sx^2 + sy^2) / 20
		WWVector pUnit = new WWVector();
		pyramid.getUnitMomentOfInertia(pUnit);
		Assert.assertEquals((4.0f + 16.0f) / 20.0f, pUnit.z, EPS);
		// Ix/m = sy^2/20 + 3*sz^2/80
		Assert.assertEquals(16.0f / 20.0f + 3.0f * 36.0f / 80.0f, pUnit.x, EPS);
		Assert.assertEquals(4.0f / 20.0f + 3.0f * 36.0f / 80.0f, pUnit.y, EPS);
	}

	@Test
	public void testBoxHalfCutoutShearAndTwistAgainstGridIntegration() {
		WWBox halfBox = new WWBox(2.0f, 2.0f, 2.0f);
		halfBox.setCutout(0.0f, 0.5f);
		// Cutout 0..0.5 keeps x <= 0 half: volume = 4, COM = (-0.5, 0, 0)
		Assert.assertEquals(4.0f, halfBox.getVolume(), EPS);
		WWVector hCom = halfBox.getCenterOfMass();
		Assert.assertEquals(-0.5f, hCom.x, EPS);
		Assert.assertEquals(0.0f, hCom.y, EPS);
		Assert.assertEquals(0.0f, hCom.z, EPS);

		// Complex modified box: hollow + cutout + taper + shear + twist
		WWBox complexBox = new WWBox(2.0f, 3.0f, 4.0f);
		complexBox.setHollow(0.4f);
		complexBox.setCutout(0.125f, 0.75f);
		complexBox.setTaper(0.5f, 0.25f);
		complexBox.setShear(new float[]{0.3f, -0.2f});
		complexBox.setTwist(0.25f);

		verifyShapeByGridIntegration(complexBox, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double ax = Math.abs(u);
				double ay = Math.abs(v);
				if (ax > 0.5 || ay > 0.5) return false;
				if (ax < 0.4 * 0.5 && ay < 0.4 * 0.5) return false;
				double c = (1.0 - Math.atan2(u, v) / (2.0 * Math.PI)) % 1.0;
				return c >= 0.125 && c <= 0.75;
			}
		});
	}

	@Test
	public void testCylinderVolumeComAndInertia() {
		WWCylinder cyl = new WWCylinder(2.0f, 2.0f, 4.0f); // R = 1, H = 4
		cyl.setDensity(2.0f);
		float expectedVol = (float) (Math.PI * 1.0 * 1.0 * 4.0);
		Assert.assertEquals(expectedVol, cyl.getVolume(), 1e-3f);
		Assert.assertEquals(expectedVol * 2.0f, cyl.getMass(), 1e-3f);

		WWVector com = cyl.getCenterOfMass();
		Assert.assertEquals(0.0f, com.x, EPS);
		Assert.assertEquals(0.0f, com.y, EPS);
		Assert.assertEquals(0.0f, com.z, EPS);

		WWVector unit = new WWVector();
		cyl.getUnitMomentOfInertia(unit);
		// Iz/m = R^2 / 2 = 0.5
		// Ix/m = R^2 / 4 + H^2 / 12 = 0.25 + 16/12 = 1.583333
		Assert.assertEquals(0.5f, unit.z, EPS);
		Assert.assertEquals(0.25f + 16.0f / 12.0f, unit.x, EPS);
		Assert.assertEquals(0.25f + 16.0f / 12.0f, unit.y, EPS);

		// Hollow cylinder h = 0.5 -> V = pi * (1 - 0.25) * 4 = 3*pi, Iz/m = 0.5 * (1 + 0.25) = 0.625
		WWCylinder hollowCyl = new WWCylinder(2.0f, 2.0f, 4.0f);
		hollowCyl.setHollow(0.5f);
		Assert.assertEquals((float) (3.0 * Math.PI), hollowCyl.getVolume(), 1e-3f);
		hollowCyl.getUnitMomentOfInertia(unit);
		Assert.assertEquals(0.625f, unit.z, EPS);

		// Cone: taperX = 1, taperY = 1 -> V = (1/3)*pi*R^2*H, COM.z = -H/4, Iz/m = 3/10 R^2
		WWCylinder cone = new WWCylinder(2.0f, 2.0f, 4.0f);
		cone.setTaper(1.0f, 1.0f);
		Assert.assertEquals((float) (Math.PI * 4.0 / 3.0), cone.getVolume(), 1e-3f);
		Assert.assertEquals(-1.0f, cone.getCenterOfMass().z, EPS);
		cone.getUnitMomentOfInertia(unit);
		Assert.assertEquals(0.3f, unit.z, EPS);
		// Ix/m = 3/20 R^2 + 3/80 H^2 = 0.15 + 0.60 = 0.75
		Assert.assertEquals(0.75f, unit.x, EPS);

		// Half cylinder cutout 0..0.5 -> COM.x = -4R / (3*pi)
		WWCylinder halfCyl = new WWCylinder(2.0f, 2.0f, 4.0f);
		halfCyl.setCutout(0.0f, 0.5f);
		Assert.assertEquals(expectedVol * 0.5f, halfCyl.getVolume(), 1e-3f);
		Assert.assertEquals((float) (-4.0 / (3.0 * Math.PI)), halfCyl.getCenterOfMass().x, EPS);
	}

	@Test
	public void testSphereAndEllipsoidVolumeComAndInertia() {
		WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f); // R = 1
		sphere.setDensity(3.0f);
		float expectedVol = (float) (4.0 * Math.PI / 3.0);
		Assert.assertEquals(expectedVol, sphere.getVolume(), 1e-3f);
		Assert.assertEquals(expectedVol * 3.0f, sphere.getMass(), 1e-3f);

		WWVector unit = new WWVector();
		sphere.getUnitMomentOfInertia(unit);
		// 2/5 R^2 = 0.4
		Assert.assertEquals(0.4f, unit.x, EPS);
		Assert.assertEquals(0.4f, unit.y, EPS);
		Assert.assertEquals(0.4f, unit.z, EPS);

		// Ellipsoid 2 x 4 x 6 (semi-axes a=1, b=2, c=3): Ix/m = (b^2+c^2)/5 = 13/5 = 2.6
		WWSphere ellipsoid = new WWSphere(2.0f, 4.0f, 6.0f);
		Assert.assertEquals((float) (4.0 * Math.PI * 1.0 * 2.0 * 3.0 / 3.0), ellipsoid.getVolume(), 1e-3f);
		ellipsoid.getUnitMomentOfInertia(unit);
		Assert.assertEquals((4.0f + 9.0f) / 5.0f, unit.x, EPS);
		Assert.assertEquals((1.0f + 9.0f) / 5.0f, unit.y, EPS);
		Assert.assertEquals((1.0f + 4.0f) / 5.0f, unit.z, EPS);

		// Hollow sphere h = 0.5: V = 4/3 pi (1 - 1/8) = 7/6 pi; I/m = 2/5 (1 - 1/32)/(1 - 1/8) = 2/5 * 31/28 = 31/70
		WWSphere hollowSphere = new WWSphere(2.0f, 2.0f, 2.0f);
		hollowSphere.setHollow(0.5f);
		Assert.assertEquals((float) (7.0 * Math.PI / 6.0), hollowSphere.getVolume(), 1e-3f);
		hollowSphere.getUnitMomentOfInertia(unit);
		Assert.assertEquals(31.0f / 70.0f, unit.x, EPS);

		// Hemisphere cutout 0..0.5 -> COM.x = -3/8 R = -0.375
		WWSphere hemi = new WWSphere(2.0f, 2.0f, 2.0f);
		hemi.setCutout(0.0f, 0.5f);
		Assert.assertEquals(expectedVol * 0.5f, hemi.getVolume(), 1e-3f);
		WWVector hemiCom = hemi.getCenterOfMass();
		Assert.assertEquals(-0.375f, hemiCom.x, EPS);
		Assert.assertEquals(0.0f, hemiCom.y, EPS);
		Assert.assertEquals(0.0f, hemiCom.z, EPS);

		// Tapered + sheared + twisted hollow sphere cross-checked against 3D grid integration
		WWSphere modSphere = new WWSphere(2.0f, 3.0f, 4.0f);
		modSphere.setHollow(0.4f);
		modSphere.setCutout(0.125f, 0.875f);
		modSphere.setTaper(0.5f, 0.3f);
		modSphere.setShear(new float[]{0.25f, -0.15f});
		modSphere.setTwist(0.25f);

		verifyShapeByGridIntegration(modSphere, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double r2 = u * u + v * v + w * w;
				if (r2 > 0.25 || r2 < 0.4 * 0.4 * 0.25) return false;
				double c = (1.0 - Math.atan2(u, v) / (2.0 * Math.PI)) % 1.0;
				return c >= 0.125 && c <= 0.875;
			}
		});
	}

	@Test
	public void testTorusVolumeComAndInertia() {
		WWTorus torus = new WWTorus(2.0f, 2.0f, 2.0f);
		// R = 0.375 * 2 = 0.75, a = 0.1875 * 2 = 0.375, b = 0.5 * 2 = 1.0
		// V = 2 * pi^2 * R * a * b = 2 * pi^2 * 0.75 * 0.375 * 1.0
		float expectedVol = (float) (2.0 * Math.PI * Math.PI * 0.75 * 0.375 * 1.0);
		Assert.assertEquals(expectedVol, torus.getVolume(), 1e-3f);

		WWVector com = torus.getCenterOfMass();
		Assert.assertEquals(0.0f, com.x, EPS);
		Assert.assertEquals(0.0f, com.y, EPS);
		Assert.assertEquals(0.0f, com.z, EPS);

		// Iz/m = R^2 + 3/4 a^2 (circular/elliptical in XY); Ix/m = 1/2 R^2 + 3/8 a^2 + 1/4 b^2
		WWVector unit = new WWVector();
		torus.getUnitMomentOfInertia(unit);
		float expectedIz = 0.75f * 0.75f + 0.75f * 0.375f * 0.375f;
		float expectedIx = 0.5f * 0.75f * 0.75f + 0.375f * 0.375f * 0.375f + 0.25f * 1.0f * 1.0f;
		Assert.assertEquals(expectedIz, unit.z, 1e-3f);
		Assert.assertEquals(expectedIx, unit.x, 1e-3f);
		Assert.assertEquals(expectedIx, unit.y, 1e-3f);

		// Modified torus (hollow + cutout + taper + shear + twist) vs 3D grid integration
		WWTorus modTorus = new WWTorus(2.0f, 3.0f, 2.0f);
		modTorus.setHollow(0.5f);
		modTorus.setCutout(0.125f, 0.625f);
		modTorus.setTaper(0.4f, 0.2f);
		modTorus.setShear(new float[]{0.2f, 0.1f});
		modTorus.setTwist(0.25f);

		verifyShapeByGridIntegration(modTorus, 56, 56, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double radial = Math.hypot(u, v);
				double dr = radial - 0.375;
				double q = (dr * dr) / (0.1875 * 0.1875) + (w * w) / 0.25;
				if (q > 1.0 || q < 0.25) return false;
				double c = (1.0 - Math.atan2(u, v) / (2.0 * Math.PI)) % 1.0;
				return c >= 0.125 && c <= 0.625;
			}
		});
	}

	@Test
	public void testSculptyUsesBoxMassProperties() {
		WWSculpty sculpty = new WWSculpty(2.0f, 3.0f, 4.0f);
		sculpty.setHollow(0.5f);
		sculpty.setTaper(0.5f, 0.5f);

		WWBox box = new WWBox(2.0f, 3.0f, 4.0f);
		box.setHollow(0.5f);
		box.setTaper(0.5f, 0.5f);

		Assert.assertEquals(box.getVolume(), sculpty.getVolume(), EPS);
		Assert.assertEquals(box.getCenterOfMass().z, sculpty.getCenterOfMass().z, EPS);
		Assert.assertEquals(box.getMomentOfInertia().x, sculpty.getMomentOfInertia().x, EPS);
	}

	@Test
	public void testTerrainMassPropertiesAndCacheInvalidation() {
		WWTerrain terrain = new WWTerrain(4.0f, 4.0f, 2.0f);
		// Default terrain has all points at 0.5 -> occupies bottom half z in [-1, 0]
		Assert.assertEquals(4.0f * 4.0f * 1.0f, terrain.getVolume(), EPS);
		WWVector com = terrain.getCenterOfMass();
		Assert.assertEquals(0.0f, com.x, EPS);
		Assert.assertEquals(0.0f, com.y, EPS);
		Assert.assertEquals(-0.5f, com.z, EPS);

		WWVector moi = terrain.getMomentOfInertia();
		// Same as a 4x4x1 box with density 1 (mass = 16): Ix = 16*(16+1)/12, Iz = 16*(16+16)/12
		Assert.assertEquals(16.0f * 17.0f / 12.0f, moi.x, EPS);
		Assert.assertEquals(16.0f * 17.0f / 12.0f, moi.y, EPS);
		Assert.assertEquals(16.0f * 32.0f / 12.0f, moi.z, EPS);

		// Raise one corner plateau -> cache must invalidate and COM must shift toward (+X, +Y, +Z)
		terrain.setTerrainPoint(terrain.cellsX, terrain.cellsY, 1.0f);
		Assert.assertTrue(terrain.getVolume() > 16.0f);
		WWVector raisedCom = terrain.getCenterOfMass();
		Assert.assertTrue(raisedCom.x > 0.0f);
		Assert.assertTrue(raisedCom.y > 0.0f);
		Assert.assertTrue(raisedCom.z > -0.5f);

		// Resize terrain -> resets points to 0.5 and invalidates cache
		terrain.setTerrainSize(8, 8);
		Assert.assertEquals(16.0f, terrain.getVolume(), EPS);
		Assert.assertEquals(-0.5f, terrain.getCenterOfMass().z, EPS);
	}

	private interface ShapeInsideTest {
		boolean isInsideBase(double u, double v, double w);
	}

	/**
	 * Cross-checks analytical / quadrature mass properties against an independent 3D midpoint voxel grid
	 * over the normalized pre-modifier domain by inverting twist, shear, and taper at each world sample.
	 */
	private void verifyShapeByGridIntegration(WWSimpleShape shape, int nx, int ny, int nz, ShapeInsideTest test) {
		double sx = shape.size.x;
		double sy = shape.size.y;
		double sz = shape.size.z;

		double maxAbsShearX = Math.abs(shape.shearX);
		double maxAbsShearY = Math.abs(shape.shearY);
		double maxTaperScaleX = Math.max(1.0, Math.abs(1.0 - shape.taperX));
		double maxTaperScaleY = Math.max(1.0, Math.abs(1.0 - shape.taperY));
		double boundR = Math.hypot(0.5 * maxTaperScaleX, 0.5 * maxTaperScaleY) + Math.hypot(maxAbsShearX, maxAbsShearY) + 0.05;

		double xMin = -boundR * sx;
		double xMax = boundR * sx;
		double yMin = -boundR * sy;
		double yMax = boundR * sy;
		double zMin = -0.5 * sz;
		double zMax = 0.5 * sz;

		double dx = (xMax - xMin) / nx;
		double dy = (yMax - yMin) / ny;
		double dz = (zMax - zMin) / nz;
		double dV = dx * dy * dz;

		double vol = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;
		double sumX2 = 0.0, sumY2 = 0.0, sumZ2 = 0.0;

		for (int iz = 0; iz < nz; iz++) {
			double z = zMin + (iz + 0.5) * dz;
			double w = z / sz;
			double t = w + 0.5;
			double fx = 1.0 - shape.taperX * t;
			double fy = 1.0 - shape.taperY * t;
			if (Math.abs(fx) < 1e-6 || Math.abs(fy) < 1e-6) {
				continue;
			}
			double shx = shape.shearX * t;
			double shy = shape.shearY * t;
			double ang = t * shape.twist * 2.0 * Math.PI;
			double c = Math.cos(ang);
			double s = Math.sin(ang);

			for (int iy = 0; iy < ny; iy++) {
				double y = yMin + (iy + 0.5) * dy;
				for (int ix = 0; ix < nx; ix++) {
					double x = xMin + (ix + 0.5) * dx;

					// Invert twist (in world XY, after scaling by size)
					double px = x * c - y * s;
					double py = x * s + y * c;
					// Invert size scaling
					double nxCoord = px / sx;
					double nyCoord = py / sy;
					// Invert shear
					double tx = nxCoord - shx;
					double ty = nyCoord - shy;
					// Invert taper
					double u = tx / fx;
					double v = ty / fy;

					if (test.isInsideBase(u, v, w)) {
						vol += dV;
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

		double comX = sumX / vol;
		double comY = sumY / vol;
		double comZ = sumZ / vol;
		double unitIx = (sumY2 + sumZ2) / vol - (comY * comY + comZ * comZ);
		double unitIy = (sumX2 + sumZ2) / vol - (comX * comX + comZ * comZ);
		double unitIz = (sumX2 + sumY2) / vol - (comX * comX + comY * comY);

		float actualVol = shape.getVolume();
		WWVector actualCom = shape.getCenterOfMass();
		WWVector actualUnit = new WWVector();
		shape.getUnitMomentOfInertia(actualUnit);

		Assert.assertEquals("Volume mismatch vs 3D integration", vol, actualVol, vol * NUM_EPS);
		Assert.assertEquals("COM.x mismatch vs 3D integration", comX, actualCom.x, 0.03);
		Assert.assertEquals("COM.y mismatch vs 3D integration", comY, actualCom.y, 0.03);
		Assert.assertEquals("COM.z mismatch vs 3D integration", comZ, actualCom.z, 0.03);
		Assert.assertEquals("Unit Ix mismatch vs 3D integration", unitIx, actualUnit.x, Math.max(0.05, unitIx * 0.03));
		Assert.assertEquals("Unit Iy mismatch vs 3D integration", unitIy, actualUnit.y, Math.max(0.05, unitIy * 0.03));
		Assert.assertEquals("Unit Iz mismatch vs 3D integration", unitIz, actualUnit.z, Math.max(0.05, unitIz * 0.03));
	}

	@Test
	public void testProjectedAreaAcrossShapes() {
		// Unit cube: projected area along face normal = 1, along body diagonal (1,1,1) = sqrt(3)
		WWBox cube = new WWBox(1.0f, 1.0f, 1.0f);
		Assert.assertEquals(1.0f, cube.getProjectedArea(new WWVector(1, 0, 0)), EPS);
		Assert.assertEquals((float) Math.sqrt(3.0), cube.getProjectedArea(new WWVector(1, 1, 1)), EPS);

		// Hollow box face along Z loses inner hole area
		WWBox hollowBox = new WWBox(2.0f, 2.0f, 2.0f);
		hollowBox.setHollow(0.5f);
		Assert.assertEquals(3.0f, hollowBox.getProjectedArea(new WWVector(0, 0, 1)), EPS);

		// Sphere radius 1.5 -> projected area = pi * R^2 in any direction
		WWSphere sphere = new WWSphere(3.0f, 3.0f, 3.0f);
		float sphereArea = (float) (Math.PI * 1.5 * 1.5);
		Assert.assertEquals(sphereArea, sphere.getProjectedArea(new WWVector(0, 0, 1)), 1e-3f);
		Assert.assertEquals(sphereArea, sphere.getProjectedArea(new WWVector(1, 2, -3)), 1e-3f);

		// Cylinder diameter 2 (R=1), length 4: end = pi*R^2, side = 2*R*H = 8
		WWCylinder cyl = new WWCylinder(2.0f, 2.0f, 4.0f);
		Assert.assertEquals((float) Math.PI, cyl.getProjectedArea(new WWVector(0, 0, 1)), 1e-3f);
		Assert.assertEquals(8.0f, cyl.getProjectedArea(new WWVector(1, 0, 0)), 1e-3f);

		// Torus, terrain, sculpty, translucency return positive direction-sensitive areas
		WWTorus torus = new WWTorus(4.0f, 4.0f, 1.0f);
		Assert.assertTrue(torus.getProjectedArea(new WWVector(0, 0, 1)) > torus.getProjectedArea(new WWVector(1, 0, 0)));

		WWTerrain terrain = new WWTerrain(4.0f, 4.0f, 2.0f);
		Assert.assertEquals(16.0f, terrain.getProjectedArea(new WWVector(0, 0, 1)), EPS);
		Assert.assertEquals(4.0f, terrain.getProjectedArea(new WWVector(1, 0, 0)), EPS);

		WWSculpty sculpty = new WWSculpty(2.0f, 3.0f, 4.0f);
		Assert.assertEquals(6.0f, sculpty.getProjectedArea(new WWVector(0, 0, 1)), EPS);

		WWTranslucency water = new WWTranslucency();
		water.setSize(5.0f, 6.0f, 2.0f);
		Assert.assertEquals(30.0f, water.getProjectedArea(new WWVector(0, 0, 1)), EPS);
	}

	@Test
	public void testSubmergedPropertiesAcrossShapesAndOrientations() {
		WWVector obb = new WWVector(1.0f, 2.0f, -1.5f).normalize();
		WWVector horX = new WWVector(1.0f, 0.0f, 0.0f);
		WWVector tilt = new WWVector(0.3f, -0.5f, 0.8f).normalize();

		// 1. Standard box rotated obliquely & sliced by partial slab
		WWBox box = new WWBox(2.0f, 3.0f, 4.0f);
		verifySimpleShapeSubmergedByGrid(box, obb, -1.2f, 0.7f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				return Math.abs(u) <= 0.5 && Math.abs(v) <= 0.5 && Math.abs(w) <= 0.5;
			}
		});

		// 2. Hollow box sliced obliquely
		WWBox hollowBox = new WWBox(2.0f, 2.0f, 3.0f);
		hollowBox.setHollow(0.5f);
		verifySimpleShapeSubmergedByGrid(hollowBox, tilt, -1.0f, 0.4f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				return Math.abs(u) <= 0.5 && Math.abs(v) <= 0.5 && Math.abs(w) <= 0.5
						&& !(Math.abs(u) < 0.25 && Math.abs(v) < 0.25);
			}
		});

		// 3. Tapered + sheared + cutout + twisted box
		WWBox modBox = new WWBox(2.0f, 2.5f, 3.0f);
		modBox.setHollow(0.4f);
		modBox.setCutout(0.125f, 0.75f);
		modBox.setTaper(0.5f, 0.25f);
		modBox.setShear(new float[]{0.2f, -0.15f});
		modBox.setTwist(0.25f);
		verifySimpleShapeSubmergedByGrid(modBox, tilt, -1.2f, 0.6f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double ax = Math.abs(u), ay = Math.abs(v);
				if (ax > 0.5 || ay > 0.5) return false;
				if (ax < 0.2 && ay < 0.2) return false;
				double c = (1.0 - Math.atan2(u, v) / (2.0 * Math.PI)) % 1.0;
				return c >= 0.125 && c <= 0.75;
			}
		});

		// 4. Horizontal & tilted solid & hollow cylinder + cone
		WWCylinder cyl = new WWCylinder(2.0f, 2.0f, 4.0f);
		verifySimpleShapeSubmergedByGrid(cyl, horX, -1.0f, 0.0f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				return u * u + v * v <= 0.25;
			}
		});
		WWCylinder hollowCyl = new WWCylinder(2.0f, 3.0f, 4.0f);
		hollowCyl.setHollow(0.5f);
		verifySimpleShapeSubmergedByGrid(hollowCyl, tilt, -1.3f, 0.5f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double r2 = u * u + v * v;
				return r2 <= 0.25 && r2 >= 0.25 * 0.25;
			}
		});
		WWCylinder cone = new WWCylinder(2.0f, 2.0f, 4.0f);
		cone.setTaper(1.0f, 1.0f);
		verifySimpleShapeSubmergedByGrid(cone, obb, -1.5f, 0.4f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				return u * u + v * v <= 0.25;
			}
		});

		// 5. Ellipsoid & hollow modified sphere
		WWSphere ellipsoid = new WWSphere(2.0f, 3.0f, 4.0f);
		ellipsoid.setHollow(0.4f);
		verifySimpleShapeSubmergedByGrid(ellipsoid, tilt, -1.2f, 0.3f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double r2 = u * u + v * v + w * w;
				return r2 <= 0.25 && r2 >= 0.16 * 0.25;
			}
		});
		WWSphere modSphere = new WWSphere(2.0f, 2.5f, 3.0f);
		modSphere.setHollow(0.3f);
		modSphere.setCutout(0.125f, 0.875f);
		modSphere.setTaper(0.4f, 0.2f);
		verifySimpleShapeSubmergedByGrid(modSphere, obb, -1.0f, 0.5f, 48, 48, 48, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double r2 = u * u + v * v + w * w;
				if (r2 > 0.25 || r2 < 0.09 * 0.25) return false;
				double c = (1.0 - Math.atan2(u, v) / (2.0 * Math.PI)) % 1.0;
				return c >= 0.125 && c <= 0.875;
			}
		});

		// 6. Upright & hollow cutout torus
		WWTorus torus = new WWTorus(2.0f, 2.0f, 1.0f);
		torus.setHollow(0.5f);
		verifySimpleShapeSubmergedByGrid(torus, horX, -1.0f, 0.2f, 52, 52, 40, new ShapeInsideTest() {
			@Override
			public boolean isInsideBase(double u, double v, double w) {
				double radial = Math.hypot(u, v);
				double dr = radial - 0.375;
				double q = (dr * dr) / (0.1875 * 0.1875) + (w * w) / 0.25;
				return q <= 1.0 && q >= 0.25;
			}
		});

		// 7. Terrain with raised plateau
		WWTerrain terrain = new WWTerrain(4.0f, 4.0f, 2.0f);
		terrain.setTerrainPoint(terrain.cellsX, terrain.cellsY, 1.0f);
		WWVector terrainCob = new WWVector();
		float fullTerrainVol = terrain.getSubmergedProperties(tilt, -10.0f, 10.0f, terrainCob);
		Assert.assertEquals(terrain.getVolume(), fullTerrainVol, 1e-3f);
		Assert.assertEquals(terrain.getCenterOfMass().x, terrainCob.x, 1e-3f);
		Assert.assertEquals(terrain.getCenterOfMass().y, terrainCob.y, 1e-3f);
		Assert.assertEquals(terrain.getCenterOfMass().z, terrainCob.z, 1e-3f);
		float halfTerrainVol = terrain.getSubmergedProperties(new WWVector(0, 0, 1), -1.0f, -0.5f, terrainCob);
		Assert.assertEquals(8.0f, halfTerrainVol, 1e-2f);
		Assert.assertEquals(-0.75f, terrainCob.z, 1e-2f);

		// 8. Sculpty and Translucency delegation
		WWSculpty sculpty = new WWSculpty(2.0f, 3.0f, 4.0f);
		WWVector sCob = new WWVector();
		WWVector bCob = new WWVector();
		Assert.assertEquals(box.getSubmergedProperties(obb, -1.2f, 0.7f, bCob),
				sculpty.getSubmergedProperties(obb, -1.2f, 0.7f, sCob), EPS);
		Assert.assertEquals(bCob.x, sCob.x, EPS);
		Assert.assertEquals(bCob.y, sCob.y, EPS);
		Assert.assertEquals(bCob.z, sCob.z, EPS);

		WWTranslucency trans = new WWTranslucency();
		trans.setSize(2.0f, 4.0f, 2.0f);
		WWVector tCob = new WWVector();
		float tVol = trans.getSubmergedProperties(new WWVector(0, 0, 1), -1.0f, 0.0f, tCob);
		Assert.assertEquals(8.0f, tVol, EPS);
		Assert.assertEquals(-0.5f, tCob.z, EPS);
	}

	private void verifySimpleShapeSubmergedByGrid(WWSimpleShape shape, WWVector localUp, float hMin, float hMax,
	                                             int nx, int ny, int nz, ShapeInsideTest test) {
		double sx = shape.size.x;
		double sy = shape.size.y;
		double sz = shape.size.z;
		double maxAbsShearX = Math.abs(shape.shearX);
		double maxAbsShearY = Math.abs(shape.shearY);
		double maxTaperScaleX = Math.max(1.0, Math.abs(1.0 - shape.taperX));
		double maxTaperScaleY = Math.max(1.0, Math.abs(1.0 - shape.taperY));
		double boundR = Math.hypot(0.5 * maxTaperScaleX, 0.5 * maxTaperScaleY) + Math.hypot(maxAbsShearX, maxAbsShearY) + 0.05;

		double xMin = -boundR * sx, xMax = boundR * sx;
		double yMin = -boundR * sy, yMax = boundR * sy;
		double zMin = -0.5 * sz, zMax = 0.5 * sz;
		double dx = (xMax - xMin) / nx, dy = (yMax - yMin) / ny, dz = (zMax - zMin) / nz;
		double dV = dx * dy * dz;

		double vol = 0.0, sumX = 0.0, sumY = 0.0, sumZ = 0.0;
		for (int iz = 0; iz < nz; iz++) {
			double z = zMin + (iz + 0.5) * dz;
			double w = z / sz;
			double t = w + 0.5;
			double fx = 1.0 - shape.taperX * t;
			double fy = 1.0 - shape.taperY * t;
			if (Math.abs(fx) < 1e-6 || Math.abs(fy) < 1e-6) continue;
			double shx = shape.shearX * t, shy = shape.shearY * t;
			double ang = t * shape.twist * 2.0 * Math.PI;
			double c = Math.cos(ang), s = Math.sin(ang);

			for (int iy = 0; iy < ny; iy++) {
				double y = yMin + (iy + 0.5) * dy;
				for (int ix = 0; ix < nx; ix++) {
					double x = xMin + (ix + 0.5) * dx;
					double h = x * localUp.x + y * localUp.y + z * localUp.z;
					if (h < hMin || h > hMax) continue;
					double px = x * c - y * s, py = x * s + y * c;
					double u = (px / sx - shx) / fx, v = (py / sy - shy) / fy;
					if (test.isInsideBase(u, v, w)) {
						vol += dV;
						sumX += x * dV;
						sumY += y * dV;
						sumZ += z * dV;
					}
				}
			}
		}

		WWVector actualCob = new WWVector();
		float actualVol = shape.getSubmergedProperties(localUp, hMin, hMax, actualCob);
		Assert.assertTrue("Grid submerged volume should be positive", vol > 0.05);
		Assert.assertEquals("Submerged volume mismatch vs 3D integration for " + shape.getClass().getSimpleName(),
				vol, actualVol, Math.max(0.05, vol * 0.03));
		Assert.assertEquals("COB.x mismatch for " + shape.getClass().getSimpleName(), sumX / vol, actualCob.x, 0.05);
		Assert.assertEquals("COB.y mismatch for " + shape.getClass().getSimpleName(), sumY / vol, actualCob.y, 0.05);
		Assert.assertEquals("COB.z mismatch for " + shape.getClass().getSimpleName(), sumZ / vol, actualCob.z, 0.05);
	}
}
