package com.gallantrealm.myworld.model;

import java.io.IOException;
import java.io.Serializable;
import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;
import com.gallantrealm.myworld.communication.Sendable;

/**
 * A simple shape is a primitive that forms the simpler shapes: box, cylinder, sphere, torus, and variants of these due to tapering, shearing, twist, cutout, and hollowing.
 */
public abstract class WWSimpleShape extends WWObject implements Serializable, Cloneable, Sendable {
	static final long serialVersionUID = 1L;

	public float taperX;
	public float taperY;
	public float shearX;
	public float shearY;
	public float hollow;
	public float cutoutStart;
	public float cutoutEnd = 1.0f;
	public float twist;
	public int circleVertices;
	private boolean roundedSides;
	private boolean roundedTop;
	private boolean roundedBottom;


	protected WWSimpleShape() {
	}

	protected WWSimpleShape(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
	}

	@Override
	public void send(DataOutputStreamX os) throws IOException {
		os.writeFloat(shearX);
		os.writeFloat(shearY);
		os.writeFloat(taperX);
		os.writeFloat(taperY);
		os.writeFloat(hollow);
		os.writeFloat(cutoutStart);
		os.writeFloat(cutoutEnd);
		os.writeFloat(twist);
		os.writeInt(circleVertices);
		os.writeBoolean(isRoundedSides());
		os.writeBoolean(isRoundedTop());
		os.writeBoolean(isRoundedBottom());
		super.send(os);
	}

	@Override
	public void receive(DataInputStreamX is) throws IOException {
		shearX = is.readFloat();
		shearY = is.readFloat();
		taperX = is.readFloat();
		taperY = is.readFloat();
		hollow = is.readFloat();
		cutoutStart = is.readFloat();
		cutoutEnd = is.readFloat();
		twist = is.readFloat();
		circleVertices = is.readInt();
		roundedSides = is.readBoolean();
		roundedTop = is.readBoolean();
		roundedBottom = is.readBoolean();
		invalidateEdgePoints();
		super.receive(is);
	}

	public final float getShearX() {
		return shearX;
	}

	public void setShearX(float shearX) {
		this.shearX = shearX;
		calculateExtents();
		invalidateEdgePoints();
		updateRendering();
	}

	public final float getShearY() {
		return shearY;
	}

	public void setShearY(float shearY) {
		this.shearY = shearY;
		calculateExtents();
		invalidateEdgePoints();
		updateRendering();
	}

	public final void setShear(float[] dims) {
		this.shearX = dims[0];
		this.shearY = dims[1];
		calculateExtents();
		invalidateEdgePoints();
		updateRendering();
	}

	public final float getTaperX() {
		return taperX;
	}

	public void setTaperX(float taperX) {
		this.taperX = taperX;
		calculateExtents();
		invalidateEdgePoints();
		updateRendering();
	}

	public final float getTaperY() {
		return taperY;
	}

	public void setTaperY(float taperY) {
		this.taperY = taperY;
		calculateExtents();
		invalidateEdgePoints();
		updateRendering();
	}

	public final void setTaper(float taperX, float taperY) {
		this.taperX = taperX;
		this.taperY = taperY;
		calculateExtents();
		invalidateEdgePoints();
		updateRendering();
	}

	public final void setTaper(float[] tapers) {
		if (tapers.length == 1) {
			setTaper(tapers[0], tapers[0]);
		} else {
			setTaper(tapers[0], tapers[1]);
		}
	}

	public final float getHollow() {
		return hollow;
	}

	public void setHollow(float hollow) {
		this.hollow = hollow;
		updateRendering();
	}

	@Override
	public float getMinCollisionThickness() {
		float base = Math.min(size.x, Math.min(size.y, size.z));
		if (hollow > 0.0f && hollow < 1.0f) {
			float wall = 0.5f * (1.0f - hollow) * Math.min(size.x, size.y);
			base = Math.min(base, wall);
		}
		return Math.max(0.001f, base);
	}

	public final float getCutoutStart() {
		return cutoutStart;
	}

	public final float getCutoutEnd() {
		return cutoutEnd;
	}

	public void setCutoutStart(float cutoutStart) {
		this.cutoutStart = Math.round(FastMath.max(FastMath.min(cutoutStart, 1.0f), 0.0f) * 8.0) / 8.0f;
		updateRendering();
	}

	public void setCutoutEnd(float cutoutEnd) {
		this.cutoutEnd = Math.round(FastMath.max(FastMath.min(cutoutEnd, 1.0f), 0.0f) * 8.0) / 8.0f;
		updateRendering();
	}

	public final void setCutout(float start, float end) {
		setCutoutStart(start);
		setCutoutEnd(end);
		updateRendering();
	}

	public final void setCutout(float[] dims) {
		setCutout(dims[0], dims[1]);
		updateRendering();
	}

	public final float getTwist() {
		return twist;
	}

	public final void setTwist(float twist) {
		this.twist = twist;
		updateRendering();
	}

	public final int getCircleVertices() {
		return (circleVertices > 0) ? circleVertices : 16;
	}

	public final void setCircleVertices(int vertices) {
		circleVertices = vertices;
		updateRendering();
	}

	public final int getVertices() {
		return (circleVertices > 0) ? circleVertices : 16;
	}

	public final void setVertices(int vertices) {
		circleVertices = vertices;
		updateRendering();
	}

	public boolean isRoundedSides() {
		return roundedSides;
	}

	public void setRoundedSides(boolean roundedSides) {
		this.roundedSides = roundedSides;
	}

	public boolean isRoundedTop() {
		return roundedTop;
	}

	public void setRoundedTop(boolean roundedTop) {
		this.roundedTop = roundedTop;
	}

	public boolean isRoundedBottom() {
		return roundedBottom;
	}

	public void setRoundedBottom(boolean roundedBottom) {
		this.roundedBottom = roundedBottom;
	}

	// 8-point Gauss-Legendre nodes and weights mapped to [0, 1]
	protected static final double[] GL8_T = new double[8];
	protected static final double[] GL8_W = new double[8];

	static {
		double[] nodes = {
				-0.960289856497536231684, -0.796666477413626739592,
				-0.525532409916328985818, -0.183434642495649804939,
				0.183434642495649804939, 0.525532409916328985818,
				0.796666477413626739592, 0.960289856497536231684
		};
		double[] weights = {
				0.101228536290376259153, 0.222381034453374470544,
				0.313706645877887287338, 0.362683783378361982965,
				0.362683783378361982965, 0.313706645877887287338,
				0.222381034453374470544, 0.101228536290376259153
		};
		for (int i = 0; i < 8; i++) {
			GL8_T[i] = 0.5 * (1.0 + nodes[i]);
			GL8_W[i] = 0.5 * weights[i];
		}
	}

	private transient boolean massPropsCached;
	private transient float cacheSx, cacheSy, cacheSz;
	private transient float cacheTaperX, cacheTaperY, cacheShearX, cacheShearY;
	private transient float cacheHollow, cacheCutStart, cacheCutEnd, cacheTwist;
	protected transient float cachedVolume;
	protected transient float cachedComX, cachedComY, cachedComZ;
	protected transient float cachedUnitIx, cachedUnitIy, cachedUnitIz;

	private transient float cacheEdgeSx, cacheEdgeSy, cacheEdgeSz;
	private transient float cacheEdgeTaperX, cacheEdgeTaperY, cacheEdgeShearX, cacheEdgeShearY;

	private transient boolean extraOverlapCached;
	private transient WWVector[] cachedExtraOverlapPoints;
	private transient float cacheExtraSx, cacheExtraSy, cacheExtraSz;
	private transient float cacheExtraTaperX, cacheExtraTaperY, cacheExtraShearX, cacheExtraShearY;
	private transient float cacheExtraHollow, cacheExtraCutStart, cacheExtraCutEnd, cacheExtraTwist;

	@Override
	protected void calculateExtents() {
		float maxHalfX = 0.5f * size.x;
		float maxHalfY = 0.5f * size.y;
		if (taperX != 0.0f || shearX != 0.0f) {
			float topHalfX = (0.5f * Math.abs(1.0f - taperX) + Math.abs(shearX)) * size.x;
			if (topHalfX > maxHalfX) {
				maxHalfX = topHalfX;
			}
		}
		if (taperY != 0.0f || shearY != 0.0f) {
			float topHalfY = (0.5f * Math.abs(1.0f - taperY) + Math.abs(shearY)) * size.y;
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
	protected WWVector[] getEdgePoints() {
		if (edgePoints == null
				|| cacheEdgeSx != size.x || cacheEdgeSy != size.y || cacheEdgeSz != size.z
				|| cacheEdgeTaperX != taperX || cacheEdgeTaperY != taperY
				|| cacheEdgeShearX != shearX || cacheEdgeShearY != shearY) {
			WWVector[] points = createBaseEdgePoints();
			if (taperX != 0.0f || taperY != 0.0f || shearX != 0.0f || shearY != 0.0f) {
				for (WWVector point : points) {
					applyEdgePointModifiers(point);
				}
			}
			edgePoints = points;
			cacheEdgeSx = size.x;
			cacheEdgeSy = size.y;
			cacheEdgeSz = size.z;
			cacheEdgeTaperX = taperX;
			cacheEdgeTaperY = taperY;
			cacheEdgeShearX = shearX;
			cacheEdgeShearY = shearY;
		}
		return edgePoints;
	}

	@Override
	protected WWVector[] getExtraOverlapPoints() {
		if (!extraOverlapCached
				|| cacheExtraSx != size.x || cacheExtraSy != size.y || cacheExtraSz != size.z
				|| cacheExtraTaperX != taperX || cacheExtraTaperY != taperY
				|| cacheExtraShearX != shearX || cacheExtraShearY != shearY
				|| cacheExtraHollow != hollow || cacheExtraCutStart != cutoutStart
				|| cacheExtraCutEnd != cutoutEnd || cacheExtraTwist != twist) {
			cachedExtraOverlapPoints = createExtraOverlapPoints();
			cacheExtraSx = size.x;
			cacheExtraSy = size.y;
			cacheExtraSz = size.z;
			cacheExtraTaperX = taperX;
			cacheExtraTaperY = taperY;
			cacheExtraShearX = shearX;
			cacheExtraShearY = shearY;
			cacheExtraHollow = hollow;
			cacheExtraCutStart = cutoutStart;
			cacheExtraCutEnd = cutoutEnd;
			cacheExtraTwist = twist;
			extraOverlapCached = true;
		}
		return cachedExtraOverlapPoints;
	}

	protected WWVector[] createExtraOverlapPoints() {
		return null;
	}

	@Override
	protected final void applyEdgePointModifiers(WWVector point) {
		if (taperX != 0.0f || taperY != 0.0f || shearX != 0.0f || shearY != 0.0f) {
			float zoffset = (size.z != 0.0f) ? (point.z / size.z + 0.5f) : 0.5f;
			if (taperX != 0.0f) {
				point.x *= (1.0f - taperX * zoffset);
			}
			if (taperY != 0.0f) {
				point.y *= (1.0f - taperY * zoffset);
			}
			if (shearX != 0.0f) {
				point.x += shearX * zoffset * size.x;
			}
			if (shearY != 0.0f) {
				point.y += shearY * zoffset * size.y;
			}
		}
	}

	protected final boolean hasTaperOrShear() {
		return taperX != 0.0f || taperY != 0.0f || shearX != 0.0f || shearY != 0.0f;
	}

	@Override
	protected void getLocalOverlapHalfExtents(WWVector out) {
		float hx = 0.5f * size.x;
		float hy = 0.5f * size.y;
		float hz = 0.5f * size.z;
		if (hasTaperOrShear()) {
			float maxMod = 1.0f + Math.max(Math.abs(taperX), Math.abs(taperY))
					+ Math.max(Math.abs(shearX), Math.abs(shearY)) * 2.0f;
			hx *= maxMod;
			hy *= maxMod;
		}
		out.set(hx, hy, hz);
	}

	protected final boolean hasCutout() {
		return cutoutStart > 0.0f || cutoutEnd < 1.0f;
	}

	protected final boolean isInCutoutUV(float u, float v) {
		if (!hasCutout()) {
			return true;
		}
		if (Math.abs(u) < 1e-6f && Math.abs(v) < 1e-6f) {
			return true;
		}
		float theta = FastMath.atan2(u, v);
		float cutPoint = (1.0f - TODEGREES * theta / 360.0f) % 1.0f;
		return cutPoint >= cutoutStart && cutPoint <= cutoutEnd;
	}

	protected final boolean hasShapeModifiers() {
		return hasTaperOrShear()
				|| hollow != 0.0f || cutoutStart != 0.0f || cutoutEnd != 1.0f || twist != 0.0f;
	}

	protected final boolean isMassPropsCacheValid() {
		return massPropsCached
				&& cacheSx == size.x && cacheSy == size.y && cacheSz == size.z
				&& cacheTaperX == taperX && cacheTaperY == taperY
				&& cacheShearX == shearX && cacheShearY == shearY
				&& cacheHollow == hollow && cacheCutStart == cutoutStart
				&& cacheCutEnd == cutoutEnd && cacheTwist == twist;
	}

	protected final void storeMassPropsCache(double volume, double comX, double comY, double comZ,
	                                         double unitIx, double unitIy, double unitIz) {
		cachedVolume = (float) Math.max(0.0, volume);
		cachedComX = (float) comX;
		cachedComY = (float) comY;
		cachedComZ = (float) comZ;
		cachedUnitIx = (float) Math.max(0.0, unitIx);
		cachedUnitIy = (float) Math.max(0.0, unitIy);
		cachedUnitIz = (float) Math.max(0.0, unitIz);
		cacheSx = size.x;
		cacheSy = size.y;
		cacheSz = size.z;
		cacheTaperX = taperX;
		cacheTaperY = taperY;
		cacheShearX = shearX;
		cacheShearY = shearY;
		cacheHollow = hollow;
		cacheCutStart = cutoutStart;
		cacheCutEnd = cutoutEnd;
		cacheTwist = twist;
		massPropsCached = true;
	}

	/**
	 * Integrates volume, center of mass, and unit-mass principal moments of inertia along z
	 * for an extruded shape whose un-tapered, un-sheared, un-twisted normalized cross-section
	 * in {@code [-0.5, 0.5]^2} has constant 2D moments {@code (m0, mu, mv, muu, mvv, muv)}.
	 */
	protected final void integrateExtrudedCrossSection(double m0, double mu, double mv,
	                                                   double muu, double mvv, double muv) {
		double sx = size.x;
		double sy = size.y;
		double sz = size.z;
		if (sx <= 0.0 || sy <= 0.0 || sz <= 0.0 || m0 <= 0.0) {
			storeMassPropsCache(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
			return;
		}
		int segments = (twist == 0.0f) ? 1 : Math.max(1, Math.min(16, (int) Math.ceil(Math.abs(twist) * 2.0)));
		double dtSeg = 1.0 / segments;
		double totalV = 0.0;
		double sumX = 0.0, sumY = 0.0, sumZ = 0.0;
		double sumX2 = 0.0, sumY2 = 0.0, sumZ2 = 0.0;
		double twoPiTwist = twist * 2.0 * Math.PI;

		for (int seg = 0; seg < segments; seg++) {
			double t0 = seg * dtSeg;
			for (int i = 0; i < 8; i++) {
				double t = t0 + GL8_T[i] * dtSeg;
				double w = GL8_W[i] * dtSeg;

				double fx = 1.0 - taperX * t;
				double fy = 1.0 - taperY * t;
				double absScale = Math.abs(fx * fy);
				if (absScale <= 0.0) {
					continue;
				}
				double z = (t - 0.5) * sz;
				double dz = w * sz;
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
					double theta = t * twoPiTwist;
					double c = Math.cos(theta);
					double s = Math.sin(theta);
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

	/**
	 * Analytically integrates {@code (1, -sin(phi), cos(phi))} over the subset of
	 * {@code phi in [phiStart, phiEnd]} satisfying {@code hMin <= c0 + c1*cos(phi) + c2*sin(phi) <= hMax}.
	 * Writes {@code [int_1, int_(-sin phi), int_(cos phi)]} into {@code out3}.
	 */
	protected static void integratePhiArcSlab(double c0, double c1, double c2,
	                                          double hMin, double hMax,
	                                          double phiStart, double phiEnd,
	                                          double[] out3) {
		out3[0] = 0.0;
		out3[1] = 0.0;
		out3[2] = 0.0;
		if (phiEnd <= phiStart || hMax <= hMin) {
			return;
		}
		double amp = Math.hypot(c1, c2);
		if (amp <= 1e-9) {
			if (c0 >= hMin && c0 <= hMax) {
				out3[0] = phiEnd - phiStart;
				out3[1] = Math.cos(phiEnd) - Math.cos(phiStart);
				out3[2] = Math.sin(phiEnd) - Math.sin(phiStart);
			}
			return;
		}
		double qMin = (hMin - c0) / amp;
		double qMax = (hMax - c0) / amp;
		if (qMax <= -1.0 || qMin >= 1.0) {
			return;
		}
		if (qMin <= -1.0 && qMax >= 1.0) {
			out3[0] = phiEnd - phiStart;
			out3[1] = Math.cos(phiEnd) - Math.cos(phiStart);
			out3[2] = Math.sin(phiEnd) - Math.sin(phiStart);
			return;
		}

		double psiMax = (qMax >= 1.0) ? 0.0 : Math.acos(Math.max(-1.0, qMax));
		double psiMin = (qMin <= -1.0) ? Math.PI : Math.acos(Math.min(1.0, qMin));
		if (psiMax >= psiMin) {
			return;
		}
		double phi0 = Math.atan2(c2, c1);
		double twoPi = 2.0 * Math.PI;
		double s0 = 0.0, su = 0.0, sv = 0.0;

		if (psiMax <= 1e-12) {
			double a = phi0 - psiMin;
			double b = phi0 + psiMin;
			for (int k = -1; k <= 2; k++) {
				double p0 = Math.max(phiStart, a + k * twoPi);
				double p1 = Math.min(phiEnd, b + k * twoPi);
				if (p1 > p0) {
					s0 += p1 - p0;
					su += Math.cos(p1) - Math.cos(p0);
					sv += Math.sin(p1) - Math.sin(p0);
				}
			}
		} else {
			double a1 = phi0 - psiMin, b1 = phi0 - psiMax;
			double a2 = phi0 + psiMax, b2 = phi0 + psiMin;
			for (int k = -1; k <= 2; k++) {
				double shift = k * twoPi;
				double p0 = Math.max(phiStart, a1 + shift);
				double p1 = Math.min(phiEnd, b1 + shift);
				if (p1 > p0) {
					s0 += p1 - p0;
					su += Math.cos(p1) - Math.cos(p0);
					sv += Math.sin(p1) - Math.sin(p0);
				}
				p0 = Math.max(phiStart, a2 + shift);
				p1 = Math.min(phiEnd, b2 + shift);
				if (p1 > p0) {
					s0 += p1 - p0;
					su += Math.cos(p1) - Math.cos(p0);
					sv += Math.sin(p1) - Math.sin(p0);
				}
			}
		}
		out3[0] = s0;
		out3[1] = su;
		out3[2] = sv;
	}
}
