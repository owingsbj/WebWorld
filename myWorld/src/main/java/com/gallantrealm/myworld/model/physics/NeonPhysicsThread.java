package com.gallantrealm.myworld.model.physics;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.model.WWBehavior;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Physics simulation thread that resolves collisions, contact constraints, external forces,
 * fluid interactions, and compound rigid-body dynamics across objects in a {@link WWWorld}.
 * <p>
 * Note that kinematic integration of linear and angular velocity over each tick is performed
 * inside {@code WWObject.updateDynamicProperties} (except for {@link GluedAssembly} roots,
 * whose COM-orbiting integration is handled by {@link #updateDynamicProperties}); this thread
 * computes forces, impulses, and positional/velocity constraints to match physical laws.
 * <p>
 * Compared to {@link NewPhysicsThread}, which resolves collisions sequentially in a single pass
 * using discrete end-of-step overlaps, linear-only mass-ratio separation, heuristic velocity-damping
 * friction, AABB-height buoyancy, and independent per-object stepping, {@code NeonPhysicsThread}
 * provides a global rigid-body pipeline with the following capabilities:
 * <ul>
 *   <li><b>Global Multi-Stage Pipeline &amp; Stacking Solver ({@link #performIteration}):</b>
 *       Replaces {@link NewPhysicsThread}'s order-dependent per-object loop with pooled
 *       {@link BodyState} and {@link ContactManifold} records processed across six coordinated
 *       stages: pre-step snapshots and swept CCD (Stage 0/0b), symmetric force and contact
 *       collection (Stage 1), BFS stacking-rank assignment and support-patch caching (Stage 2),
 *       multi-pass generalized (translational + rotational) Gauss-Seidel overlap separation with
 *       bottom-up shock propagation and {@link FlatBrace} anti-tipping checks (Stage 3),
 *       top-down contact impulse resolution with inter-body transmitted load propagation
 *       (Stage 4), and multi-pass post-integration velocity PGS relaxation plus velocity shock
 *       propagation (Stage 5).</li>
 *   <li><b>Swept Continuous Collision Detection ({@link #runSweptCcd}):</b>
 *       Whereas {@link NewPhysicsThread} only checks discrete end-of-step overlaps (allowing fast
 *       or thin objects to tunnel), {@code NeonPhysicsThread} snapshots pre-step poses in
 *       {@link #updateDynamicProperties}, performs 3D swept-slab broadphase checks and 10-step
 *       time-of-impact (TOI) bisection, rewinds impacting bodies to TOI, and safely advances any
 *       remaining post-TOI substep fraction via {@link #clampSecondaryAdvance}.</li>
 *   <li><b>Contact Refinement &amp; Resting Persistence ({@link #tryRefineOneSide},
 *       {@link #tryRestingProbeOneSide}):</b>
 *       Refines discrete overlaps via COM ray-casting and directional support queries, ignores
 *       sub-2-micron grazing noise, and probes across a small skin gap along the previous contact
 *       normal to maintain steady flush resting contacts—avoiding the contact flicker seen in
 *       {@link NewPhysicsThread}.</li>
 *   <li><b>Generic Richardson-Extrapolated Support Patches ({@link #findSurfaceDistance},
 *       {@link #measureFlatSupportExtent}, {@link #measureObject2FlatSupportExtentFromPoint}):</b>
 *       Measures flat contact extents on both convex and hollow/torus bodies strictly via
 *       {@code getPenetration} probes using two-depth Richardson extrapolation
 *       ({@code 2*w(d) - w(4*d)}) and intersects them. Curved surfaces and knife edges naturally
 *       yield zero flat support while flat faces, cliffs, and narrow fulcrums recover their true
 *       support polygon.</li>
 *   <li><b>Impulse-Based Restitution &amp; Two-Body Action-Reaction ({@link #computeRestitution},
 *       {@link #resolveSolidContact}):</b>
 *       Uses symmetric multi-point PGS normal impacts with full two-body mass and world-space
 *       principal inertia coupling (replacing {@link NewPhysicsThread}'s one-sided momentum
 *       reflection and ad-hoc spring overlap torque), and distinguishes hard reflective
 *       ({@code elasticity == 0}), absorbing ({@code < 0}), and elastic ({@code > 0}) materials.</li>
 *   <li><b>Coupled Coulomb Friction, ZMP Stability, Spin Damping &amp; Rolling Resistance:</b>
 *       Replaces {@link NewPhysicsThread}'s heuristic {@code -2.5 * friction} damping and
 *       {@code totalForce.zero()} stiction cutoff with coupled static/kinetic Coulomb friction,
 *       Zero Moment Point (ZMP) support-polygon bounds, a coupled 2&times;2 off-center
 *       pivot+normal solver, load/patch-aware twisting spin damping ({@link #applyTwistingSpinDamping}),
 *       coupled rolling resistance ({@link #applyRollingResistance}), critically-damped flat-face
 *       settling ({@link #clampFlatFaceSettling}), and sub-0.01&deg;/s angular noise snapping.</li>
 *   <li><b>Orientation-Aware Buoyancy &amp; Analytical Fluid Drag
 *       ({@link #applyFluidBuoyancyAndDrag}):</b>
 *       Where {@link NewPhysicsThread} approximates submerged fraction from axis-aligned
 *       {@code size.z} bounds with no righting torque and uniform linear drag,
 *       {@code NeonPhysicsThread} queries true submerged volume and center of buoyancy to generate
 *       buoyant righting torque, applies depth-compressed fluid density, and analytically integrates
 *       linear+quadratic translational and rotational drag from projected cross-sectional areas.</li>
 *   <li><b>Glued Parent-Child Compound Rigid Bodies ({@link #buildGluedAssemblies},
 *       {@link #computeAssemblyMassProperties}, {@link #resolveCompoundContactGroup}):</b>
 *       Unlike {@link NewPhysicsThread}, which steps each object independently,
 *       {@code NeonPhysicsThread} unifies glued hierarchies (including massless solid collider
 *       attachments such as avatar limbs) into single rigid bodies with combined mass, compound
 *       center of mass, exact 3&times;3 Parallel Axis Theorem inverse inertia tensors,
 *       COM-orbiting kinematics, child momentum absorption, and unified convex-hull contact
 *       manifolds.</li>
 * </ul>
 */
public class NeonPhysicsThread extends PhysicsThread {

	private static final boolean queueUpdates = false;
	private static final float STICTION_SLIP_THRESHOLD = 0.015f;
	private static final float ROLLING_RESISTANCE_ARM = 0.0015f;
	private static final float STANCE_TWIST_DAMP = 10.0f;

	private ArrayList<ObjectCollision> previousPreviousCollidedObjects = new ArrayList<ObjectCollision>();
	private ArrayList<ObjectCollision> previousCollidedObjects = new ArrayList<ObjectCollision>();
	private ArrayList<ObjectCollision> newCollidedObjects = new ArrayList<ObjectCollision>();
	private final ObjectCollisionPool collisionPool = new ObjectCollisionPool();

	private final WWVector position = new WWVector();
	private final WWQuaternion rotation = new WWQuaternion();
	private final WWVector rotationPoint = new WWVector();
	private final WWVector velocity = new WWVector();
	private final WWVector angularVelocity = new WWVector();
	private final WWVector position2 = new WWVector();
	private final WWQuaternion rotation2 = new WWQuaternion();
	private final WWVector tempPoint = new WWVector();
	private final WWVector tempPoint2 = new WWVector();
	private final WWVector overlapPoint = new WWVector();
	private final WWVector overlapVector = new WWVector();
	private final WWVector overlapPoint2 = new WWVector();
	private final WWVector overlapVector2 = new WWVector();

	private final WWVector originalPosition = new WWVector();
	private final WWQuaternion originalRotation = new WWQuaternion();
	private final WWVector originalVelocity = new WWVector();
	private final WWVector originalAngularVelocity = new WWVector();

	private final WWVector totalForce = new WWVector();
	private final WWVector totalTorque = new WWVector();

	private final WWVector unitOverlapVector = new WWVector();
	private final WWVector relativeVelocity = new WWVector();
	private final WWVector repelForce = new WWVector();

	private final WWVector r1 = new WWVector();
	private final WWVector r2 = new WWVector();
	private final WWVector spinVel = new WWVector();
	private final WWVector obj2SpinVel = new WWVector();
	private final WWVector surfaceVelocity = new WWVector();
	private final WWVector relativeSurfaceVelocity = new WWVector();
	private final WWVector normalForceComponent = new WWVector();
	private final WWVector tangentialForce = new WWVector();

	// Scratch vectors for contact support geometry and impulse resolution
	private final WWVector probePoint = new WWVector();
	private final WWVector probeTemp = new WWVector();
	private final WWVector probePen = new WWVector();
	private final WWVector prevNormal = new WWVector();
	private final WWVector faceNormal = new WWVector();
	private final WWVector settleNormal = new WWVector();
	private final WWVector t1 = new WWVector();
	private final WWVector t2 = new WWVector();
	private final WWVector faceT1 = new WWVector();
	private final WWVector faceT2 = new WWVector();
	private final WWVector rAnchor = new WWVector();
	private final WWVector rLead = new WWVector();
	private final WWVector rNormalOffset = new WWVector();
	private final WWVector w1Rad = new WWVector();
	private final WWVector w2Rad = new WWVector();
	private final WWVector vPred = new WWVector();
	private final WWVector wPredRad = new WWVector();
	private final WWVector v2Contact = new WWVector();
	private final WWVector vTangential = new WWVector();
	private final WWVector slipDir = new WWVector();
	private final WWVector rollAxis = new WWVector();
	private final WWVector tempCross = new WWVector();
	private final WWVector tempInvInertia = new WWVector();
	private final WWVector tempAngImpulse = new WWVector();
	private final WWVector tempAngDelta = new WWVector();
	private final WWVector obj2Velocity = new WWVector();
	private final WWVector obj2AngularVelocity = new WWVector();
	private final WWVector tempCross2 = new WWVector();
	private final WWVector tempInvInertia2 = new WWVector();
	private final WWVector restoreAxis = new WWVector();
	private final WWVector edgeProbeBase = new WWVector();
	private float[] pgsS1 = new float[16];
	private float[] pgsS2 = new float[16];
	private float[] pgsTarget = new float[16];
	private float[] pgsAcc = new float[16];
	private float[] hullX = new float[16];
	private float[] hullY = new float[16];
	private final WWVector tempInertia = new WWVector();
	private final WWVector localCom1 = new WWVector();
	private final WWVector comOffset1 = new WWVector();
	private final WWVector com1 = new WWVector();
	private final WWVector originalCom1 = new WWVector();
	private final WWVector localCom2 = new WWVector();
	private final WWVector comOffset2 = new WWVector();
	private final WWVector com2 = new WWVector();
	private final WWVector originalPosition2 = new WWVector();
	private final WWVector originalCom2 = new WWVector();
	private final WWVector obj2Anchor = new WWVector();
	private final WWVector edgeSearchDir = new WWVector();
	private final WWVector edgeNormalHint = new WWVector();
	private final WWVector spinTangentHint = new WWVector();
	private final WWVector suppLocalDir = new WWVector();
	private final WWVector suppLocalPt = new WWVector();
	private final WWVector restCand = new WWVector();
	private final WWVector bestRestPoint = new WWVector();
	private final WWVector bestRestPen = new WWVector();
	private final WWVector restAxis1 = new WWVector();
	private final WWVector restAxis2 = new WWVector();
	private final WWVector faceSampleBest = new WWVector();
	private final WWVector obj2BoundSample = new WWVector();

	// Glued parent-child compound rigid-body assembly state and scratch buffers
	private final ArrayList<GluedAssembly> activeAssemblies = new ArrayList<GluedAssembly>();
	private final ArrayList<GluedAssembly> assemblyPool = new ArrayList<GluedAssembly>();
	private int[] objectToAssemblyIndex = new int[0];
	private boolean hasGluedAssemblies;
	private final ArrayList<MemberContact> memberContacts = new ArrayList<MemberContact>();
	private final ArrayList<MemberContact> contactPool = new ArrayList<MemberContact>();
	private final ArrayList<MemberContact> groupContacts = new ArrayList<MemberContact>();
	private final WWVector memberPos = new WWVector();
	private final WWQuaternion memberRot = new WWQuaternion();
	private final WWVector memberCom = new WWVector();
	private final WWVector memForce = new WWVector();
	private final WWVector memTorque = new WWVector();
	private final WWVector memThrustVel = new WWVector();
	private final WWVector memTorqueVel = new WWVector();
	private final WWVector memVel = new WWVector();
	private final WWVector root2Pos = new WWVector();
	private final WWQuaternion root2Rot = new WWQuaternion();
	private final WWVector parentAbsPos = new WWVector();
	private final WWQuaternion parentAbsRot = new WWQuaternion();
	private final WWVector localSavePos = new WWVector();
	private final WWQuaternion localSaveRot = new WWQuaternion();
	private final WWVector savedVel = new WWVector();
	private final WWVector savedAngVel = new WWVector();
	private final WWVector compTempVecA = new WWVector();
	private final WWVector compTempVecB = new WWVector();
	private final WWVector compTempVecC = new WWVector();
	private final WWVector compE1 = new WWVector();
	private final WWVector compE2 = new WWVector();
	private final WWVector compE3 = new WWVector();
	private final WWVector memberFaceNormal = new WWVector();
	private final WWVector obj2WorldVel = new WWVector();
	private final WWVector memberWorldVel = new WWVector();
	private final float[] patchBounds = new float[4];
	private final WWVector supportNormTemp = new WWVector();
	private final WWVector freeDir1 = new WWVector();
	private final WWVector freeDir2 = new WWVector();
	private final WWVector obj2ExtAccel = new WWVector();
	private final WWVector obj2FreeAccel = new WWVector();
	private final WWVector obj2ThrustTmp = new WWVector();
	private final WWVector obj2ThrustVelTmp = new WWVector();
	private final WWVector localCob = new WWVector();
	private final WWVector cobWorld = new WWVector();
	private final WWVector rBuoy = new WWVector();
	private final WWVector dragForceAccum = new WWVector();
	private final WWVector dragTorqueAccum = new WWVector();
	private final WWVector flowLocalDir = new WWVector();
	private final WWVector curWRad = new WWVector();
	private final WWVector fluidAxis1 = new WWVector();
	private final WWVector fluidAxis2 = new WWVector();
	private final float[] fluidBoundsTemp = new float[2];
	// Per-body transmitted load (momentum units: mass * deltaV) blocked by static supports.
	// Double-buffered with bodyProcessedThisFrame so both object iteration orders propagate
	// normal/tangential loads to supporting contacts without double-counting.
	private float[] currTransLoadX = new float[64];
	private float[] currTransLoadY = new float[64];
	private float[] currTransLoadZ = new float[64];
	private float[] nextTransLoadX = new float[64];
	private float[] nextTransLoadY = new float[64];
	private float[] nextTransLoadZ = new float[64];
	private float[] staticRemLoadX = new float[64];
	private float[] staticRemLoadY = new float[64];
	private float[] staticRemLoadZ = new float[64];
	private boolean[] bodyProcessedThisFrame = new boolean[64];
	private int transLoadCount = 0;
	private boolean inStaticPostPass = false;
	private final ArrayList<WWObject> dirtyStaticSupportRoots = new ArrayList<WWObject>();
	private final WWVector remainingTransLoad = new WWVector();
	private final WWVector transBlockedTemp = new WWVector();
	private final WWVector blockedNormal1 = new WWVector();
	private final WWVector blockedNormal2 = new WWVector();
	private final WWVector combinedImpulse = new WWVector();
	private final WWVector combinedFree = new WWVector();
	private final WWVector pivotDir = new WWVector();
	private final WWVector pivotPerp = new WWVector();
	private final WWVector pivotAxis = new WWVector();
	private final WWVector perpAxis = new WWVector();
	private final WWVector jtVec = new WWVector();
	private final WWVector rollAxis2 = new WWVector();
	private final ArrayList<WWObject> spinDampedRoots = new ArrayList<WWObject>();
	private final WWVector vPreSlipVec = new WWVector();
	private final WWVector wRollVec = new WWVector();
	private final WWVector uRollVel = new WWVector();
	private final WWVector rollLocalNormal = new WWVector();
	private final WWVector rollLocalDir = new WWVector();

	// Multi-body global solver & swept CCD state
	private final ArrayList<BodyState> activeBodies = new ArrayList<BodyState>();
	private final ArrayList<BodyState> bodyPool = new ArrayList<BodyState>();
	private BodyState[] bodyByObjectId = new BodyState[64];
	private final ArrayList<ContactManifold> activeManifolds = new ArrayList<ContactManifold>();
	private final ArrayList<ContactManifold> manifoldPool = new ArrayList<ContactManifold>();
	private final ArrayList<ContactManifold> stage3ExtraManifolds = new ArrayList<ContactManifold>();
	private final ArrayList<FlatBrace> flatBracePool = new ArrayList<FlatBrace>();
	private final ArrayList<WWVector> vectorPool = new ArrayList<WWVector>();
	private boolean usingGlobalPipeline = false;

	private boolean hasPreStepFrame = false;
	private boolean[] preStepValid = new boolean[64];
	private float[] preStepPosX = new float[64];
	private float[] preStepPosY = new float[64];
	private float[] preStepPosZ = new float[64];
	private float[] preStepRotW = new float[64];
	private float[] preStepRotX = new float[64];
	private float[] preStepRotY = new float[64];
	private float[] preStepRotZ = new float[64];
	private long[] preStepLastMoveTime = new long[64];
	private int preStepCount = 0;
	private final WWVector preTmpPos = new WWVector();
	private final WWQuaternion preTmpRot = new WWQuaternion();
	private final WWVector ccdPosA = new WWVector();
	private final WWQuaternion ccdRotA = new WWQuaternion();
	private final WWVector ccdPosB = new WWVector();
	private final WWQuaternion ccdRotB = new WWQuaternion();
	private final WWVector ccdMemPos = new WWVector();
	private final WWQuaternion ccdMemRot = new WWQuaternion();
	private final WWVector ccdMemCom = new WWVector();
	private final WWVector ccdMemPos2 = new WWVector();
	private final WWQuaternion ccdMemRot2 = new WWQuaternion();
	private final WWVector ccdMemCom2 = new WWVector();
	private final WWVector ccdOvPt = new WWVector();
	private final WWVector ccdOvVec = new WWVector();
	private final WWVector ccdOvPt2 = new WWVector();
	private final WWVector ccdOvVec2 = new WWVector();
	private final WWVector ccdTmp1 = new WWVector();
	private final WWVector ccdTmp2 = new WWVector();
	private final WWVector ccdPreComB = new WWVector();
	private final WWVector ccdCurComB = new WWVector();
	private final WWVector ccdTargetPos = new WWVector();
	private final WWQuaternion ccdTargetRot = new WWQuaternion();
	private final WWQuaternion ccdPreRotB = new WWQuaternion();
	private final WWQuaternion ccdCurRotB = new WWQuaternion();
	private final WWVector sepPosA = new WWVector();
	private final WWVector sepPosB = new WWVector();
	private final WWVector sepPA = new WWVector();
	private final WWVector sepPB = new WWVector();
	private final WWVector sepRA = new WWVector();
	private final WWVector sepRB = new WWVector();
	private final WWVector sepDelta = new WWVector();
	private final WWVector sepSettleN = new WWVector();
	private final WWVector pgsVelB = new WWVector();
	private final WWVector pgsAngB = new WWVector();
	private final WWVector pgsV2Contact = new WWVector();
	private final WWVector pgsR2 = new WWVector();
	private final WWVector pgsFreeA = new WWVector();
	private final WWVector pgsFreeB = new WWVector();
	private final WWVector pgsTan1 = new WWVector();
	private final WWVector pgsTan2 = new WWVector();

	/**
	 * Cached flat-face support region recorded on a grounded {@link BodyState} during Stage 2
	 * manifold measurement.
	 * <p>
	 * Stores the original-pose support plane normal, anchor point, orthonormal tangent axes
	 * {@code (t1, t2)}, and rectangular extent bounds {@code [s1Min, s1Max] x [s2Min, s2Max]}.
	 * During Stage 3 positional separation, {@link #isPointInsideFlatBrace} transforms this region
	 * into the body's current pose to suppress spurious tipping rotation on the supporting body when
	 * an upper stacked body pushes inside the supporting body's own flat floor patch.
	 * <p>
	 * Pooled via {@link #flatBracePool} to avoid per-step heap allocations.
	 */
	private static final class FlatBrace {
		final WWVector normal = new WWVector();
		final WWVector anchor = new WWVector();
		final WWVector t1 = new WWVector();
		final WWVector t2 = new WWVector();
		float s1Min;
		float s1Max;
		float s2Min;
		float s2Max;
	}

	/**
	 * Per-frame working rigid-body state for an active standalone physical object or the root of a
	 * {@link GluedAssembly} in the global physics pipeline.
	 * <p>
	 * Tracks mass and inverse mass, center-of-mass offsets, pre-step poses for swept CCD
	 * ({@code prePos}/{@code preRot}/{@code preCom}) and TOI rewind remainder
	 * ({@code targetTRewind}, {@code ccdRemFrac}), Stage 0–6 working poses and COM-frame velocities
	 * ({@code pos}/{@code rot}/{@code com}/{@code vel}/{@code angVel}), accumulated external forces
	 * and torques, BFS stacking hierarchy rank ({@link #groundedLevel}), and owned/static
	 * {@link ContactManifold} lists.
	 * <p>
	 * Pooled via {@link #bodyPool} and reused across simulation ticks via {@link #reset()}.
	 */
	private static final class BodyState {
		WWObject root;
		GluedAssembly asm;
		int id;
		long originalLastMoveTime;
		float rawMass;
		float effMass;
		float invMass;
		boolean hasComOffset;
		final WWVector localCom = new WWVector();
		final WWVector comOffset = new WWVector();
		final WWVector origPos = new WWVector();
		final WWQuaternion origRot = new WWQuaternion();
		final WWVector origCom = new WWVector();
		final WWVector commitRefPos = new WWVector();
		final WWQuaternion commitRefRot = new WWQuaternion();
		final WWVector pos = new WWVector();
		final WWQuaternion rot = new WWQuaternion();
		final WWVector com = new WWVector();
		final WWVector origVel = new WWVector();
		final WWVector origAngVel = new WWVector();
		final WWVector vel = new WWVector();
		final WWVector angVel = new WWVector();
		final WWVector totalForce = new WWVector();
		final WWVector totalTorque = new WWVector();
		boolean hasPreStep;
		long preLastMoveTime;
		final WWVector prePos = new WWVector();
		final WWQuaternion preRot = new WWQuaternion();
		final WWVector preCom = new WWVector();
		float targetTRewind;
		float ccdRemFrac;
		float maxBoundingRadius;
		int groundedLevel;
		final ArrayList<WWVector> supportNormals = new ArrayList<WWVector>();
		final ArrayList<FlatBrace> flatBraces = new ArrayList<FlatBrace>();
		final ArrayList<ContactManifold> ownedManifolds = new ArrayList<ContactManifold>();
		final ArrayList<ContactManifold> staticManifolds = new ArrayList<ContactManifold>();
		final ArrayList<WWVector> extraStaticNormals = new ArrayList<WWVector>();

		/**
		 * Resets all per-frame dynamic state, flags, and manifold/normal lists so this
		 * {@link BodyState} instance can be reused from {@link #bodyPool}.
		 */
		void reset() {
			root = null;
			asm = null;
			id = -1;
			hasComOffset = false;
			hasPreStep = false;
			targetTRewind = 1.0f;
			ccdRemFrac = 0.0f;
			groundedLevel = -1;
			totalForce.zero();
			totalTorque.zero();
			ownedManifolds.clear();
			staticManifolds.clear();
			extraStaticNormals.clear();
		}
	}

	/**
	 * Unified contact manifold grouping one or more coplanar {@link MemberContact} pairs between an
	 * upper/supported body {@link #bA} and a lower/supporting body {@link #bB} (or {@code null} for
	 * static world geometry).
	 * <p>
	 * Caches the averaged unit contact normal (pointing from {@code bA} into {@code bB}), tangent
	 * basis {@code (t1, t2)}, resolved Zero Moment Point / convex-hull anchor {@link #rAnchor},
	 * support-patch bounds and PGS vertex coordinates {@code (pgsS1, pgsS2)}, material friction and
	 * restitution parameters, COM-local Stage 3 separation anchors ({@code rAComLocal},
	 * {@code rBComLocal}, {@code pBInit}), and warm-started Stage 5 velocity-PGS impulse
	 * accumulators ({@code pgsVelAcc}, {@code pgsTanAcc1}, {@code pgsTanAcc2}).
	 * <p>
	 * Pooled via {@link #manifoldPool} and cleared between ticks by {@link #reset()}.
	 */
	private static final class ContactManifold {
		BodyState bA;
		BodyState bB;
		final ArrayList<MemberContact> members = new ArrayList<MemberContact>();
		MemberContact primary;
		final WWVector unitNormal = new WWVector();
		final WWVector t1 = new WWVector();
		final WWVector t2 = new WWVector();
		final WWVector rAnchor = new WWVector();
		final WWVector r2 = new WWVector();
		final WWVector faceNormal = new WWVector();
		final WWVector settleNormal = new WWVector();
		final WWVector settleNormalLocal = new WWVector();
		final WWVector deepestOverlapPoint = new WWVector();
		float overlapLen;
		float dMax;
		float s1Min;
		float s1Max;
		float s2Min;
		float s2Max;
		float s1Zero;
		float s2Zero;
		float r2S1;
		float r2S2;
		boolean hasHullAnchor;
		boolean hasPhysPatch;
		float physS1Min;
		float physS1Max;
		float physS2Min;
		float physS2Max;
		float faceNormalDot;
		float settleNormalDot;
		boolean allowSettleClamp;
		boolean enteredCenteredFlatSupport;
		boolean internalContact;
		boolean pitchRollLocked;
		boolean hasFlatSupport;
		boolean restingContact;
		float kineticFriction;
		float staticFriction;
		float restitution;
		int numPts;
		float[] pgsS1 = new float[16];
		float[] pgsS2 = new float[16];
		float[] pgsVelAcc = new float[16];
		float pgsTanAcc1;
		float pgsTanAcc2;
		final WWVector rAComLocal = new WWVector();
		final WWVector rBComLocal = new WWVector();
		final WWVector pBInit = new WWVector();
		WWObject extraStaticObj;
		boolean multiMemberStage3;

		/**
		 * Clears contact references, accumulated PGS impulse state, and geometric/material flags
		 * so this {@link ContactManifold} instance can be reused from {@link #manifoldPool}.
		 */
		void reset() {
			bA = null;
			bB = null;
			members.clear();
			primary = null;
			extraStaticObj = null;
			numPts = 0;
			pgsTanAcc1 = 0.0f;
			pgsTanAcc2 = 0.0f;
			multiMemberStage3 = false;
			enteredCenteredFlatSupport = false;
			internalContact = false;
			pitchRollLocked = false;
			hasFlatSupport = false;
			restingContact = false;
			allowSettleClamp = false;
			hasHullAnchor = false;
			hasPhysPatch = false;
		}

		/**
		 * Ensures the manifold's per-contact-point PGS coordinate and accumulated impulse arrays
		 * can hold at least {@code needed} support vertices, growing them geometrically if required.
		 *
		 * @param needed minimum number of contact points required
		 */
		void ensurePointCapacity(int needed) {
			if (pgsS1.length >= needed) {
				return;
			}
			int cap = pgsS1.length;
			while (cap < needed) {
				cap *= 2;
			}
			pgsS1 = Arrays.copyOf(pgsS1, cap);
			pgsS2 = Arrays.copyOf(pgsS2, cap);
			pgsVelAcc = Arrays.copyOf(pgsVelAcc, cap);
		}
	}

	/**
	 * Descriptor for a glued parent-child hierarchy simulated as a single compound rigid body around
	 * its highest physical ancestor {@link #root}.
	 * <p>
	 * Holds all glued members (physical bodies as well as massless solid non-phantom collider
	 * attachments), each member's fixed relative position, rotation, and local center of mass in
	 * {@code root}'s local frame, the combined total mass and compound center of mass, and the
	 * 3x3 symmetric per-unit-mass inverse inertia tensor {@link #invInertiaLocal} computed via the
	 * Parallel Axis Theorem and constrained by {@code root}'s rotational freedoms.
	 * <p>
	 * Pooled via {@link #assemblyPool} and reinitialized per step by {@link #reset(WWObject)}.
	 */
	private static final class GluedAssembly {
		WWObject root;
		final ArrayList<WWObject> members = new ArrayList<WWObject>();
		final ArrayList<WWVector> relPositions = new ArrayList<WWVector>();
		final ArrayList<WWQuaternion> relRotations = new ArrayList<WWQuaternion>();
		final ArrayList<WWVector> memberLocalComs = new ArrayList<WWVector>();
		final WWVector compoundLocalCom = new WWVector();
		final float[] invInertiaLocal = new float[9];
		float totalMass;
		boolean hasAnyMass;

		/**
		 * Reinitializes this assembly around a new physical {@code root} object, resetting member
		 * lists, mass totals, center of mass, and the local inverse inertia tensor.
		 *
		 * @param root the highest physical ancestor acting as the rigid body root
		 */
		void reset(WWObject root) {
			this.root = root;
			members.clear();
			members.add(root);
			totalMass = 0.0f;
			hasAnyMass = false;
			compoundLocalCom.zero();
			Arrays.fill(invInertiaLocal, 0.0f);
		}

		/**
		 * Ensures the relative pose and member center-of-mass scratch lists contain at least
		 * {@code count} entries.
		 *
		 * @param count number of assembly members
		 */
		void ensureMemberBuffers(int count) {
			while (relPositions.size() < count) {
				relPositions.add(new WWVector());
				relRotations.add(new WWQuaternion());
				memberLocalComs.add(new WWVector());
			}
		}
	}

	/**
	 * Raw member-vs-member solid contact record emitted during Stage 1 contact detection before
	 * orientation and manifold grouping.
	 * <p>
	 * Captures the world-space poses and centers of mass of both contacting members
	 * ({@code member} on {@code bA} and {@code object2} on {@code bB} or static geometry), the
	 * deepest overlap point and penetration vector pointing from {@code member} into {@code object2},
	 * any precomputed COM-ray surface distance ({@link #cachedRayDepth}), and whether the contact was
	 * synthesized by resting-persistence probing ({@link #restingContact}).
	 * <p>
	 * Pooled via {@link #contactPool}.
	 */
	private static final class MemberContact {
		BodyState bA;
		BodyState bB;
		boolean isDynamicPair;
		WWObject member;
		final WWVector memberPos = new WWVector();
		final WWQuaternion memberRot = new WWQuaternion();
		final WWVector memberCom = new WWVector();
		WWObject object2;
		WWObject root2;
		GluedAssembly asm2;
		final WWVector position2 = new WWVector();
		final WWVector originalPosition2 = new WWVector();
		final WWQuaternion rotation2 = new WWQuaternion();
		final WWVector root2Pos = new WWVector();
		final WWQuaternion root2Rot = new WWQuaternion();
		final WWVector overlapPoint = new WWVector();
		final WWVector overlapVector = new WWVector();
		final WWVector unitNormal = new WWVector();
		float cachedRayDepth;
		boolean restingContact;
		boolean grouped;
	}

	/**
	 * Constructs a new {@code NeonPhysicsThread} bound to the given simulation world and tick interval.
	 *
	 * @param world         the world containing all simulated objects
	 * @param iterationTime fixed physics step interval in milliseconds
	 */
	public NeonPhysicsThread(WWWorld world, int iterationTime) {
		super(world, iterationTime);
	}

	/**
	 * Deferred orientation and velocity snapshot for a {@link WWObject} used when
	 * {@link #queueUpdates} is enabled so all physics pose updates can be committed atomically
	 * under the world lock at the end of {@link #performIteration}.
	 */
	static class QueuedUpdate {
		public WWObject object;
		public WWVector position;
		public WWQuaternion rotation;
		public WWVector velocity;
		public WWVector angularVelocity;
		public long worldTime;

		/**
		 * Creates a deferred orientation/velocity update snapshot to be applied atomically under the world lock.
		 *
		 * @param object          target object to update
		 * @param position        new world-space origin position
		 * @param rotation        new world-space orientation quaternion
		 * @param velocity        new world-space linear velocity (m/s)
		 * @param angularVelocity new world-space angular velocity (deg/s)
		 * @param worldTime       simulation timestamp in milliseconds
		 */
		public QueuedUpdate(WWObject object, WWVector position, WWQuaternion rotation, WWVector velocity, WWVector angularVelocity, long worldTime) {
			this.object = object;
			this.position = position;
			this.rotation = rotation;
			this.velocity = velocity;
			this.angularVelocity = angularVelocity;
			this.worldTime = worldTime;
		}
	}

	/**
	 * Ensures the per-object pre-step pose buffers (used by swept continuous collision detection)
	 * can accommodate at least {@code needed} object IDs.
	 *
	 * @param needed minimum array capacity covering {@code lastObjectIndex + 1}
	 */
	private void ensurePreStepCapacity(int needed) {
		if (preStepValid.length < needed) {
			int cap = Math.max(needed, preStepValid.length * 2);
			preStepValid = new boolean[cap];
			preStepPosX = new float[cap];
			preStepPosY = new float[cap];
			preStepPosZ = new float[cap];
			preStepRotW = new float[cap];
			preStepRotX = new float[cap];
			preStepRotY = new float[cap];
			preStepRotZ = new float[cap];
			preStepLastMoveTime = new long[cap];
		}
	}

	/**
	 * Advances kinematic/ballistic integration and dynamic properties (such as texture animations)
	 * for all non-fixed objects over {@code timeIncrement} milliseconds.
	 * <p>
	 * Before advancing poses, snapshots every active root's pre-step world position and orientation
	 * so {@link #runSweptCcd} can perform swept continuous collision detection during the subsequent
	 * {@link #performIteration} pass. For glued compound assemblies, child momentum is absorbed into
	 * the root and the root is integrated around the compound center of mass.
	 *
	 * @param timeIncrement step duration in milliseconds
	 */
	@Override
	public void updateDynamicProperties(long timeIncrement) {
		if (timeIncrement <= 0) {
			return;
		}
		buildGluedAssemblies();
		WWObject[] objects = world.objects;
		int lastObjectIndex = world.lastObjectIndex;
		float deltaTime = timeIncrement / 1000.0f;
		long currentWorldTime = world.getWorldTime();

		int needed = Math.max(0, lastObjectIndex + 1);
		ensurePreStepCapacity(needed);
		if (preStepCount > needed) {
			Arrays.fill(preStepValid, needed, preStepCount, false);
		}
		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject obj = objects[i];
			if (obj != null && !obj.deleted) {
				GluedAssembly asm = getAssemblyFor(obj);
				if (asm == null || asm.root == obj) {
					obj.getAbsolutePosition(preTmpPos, currentWorldTime);
					obj.getAbsoluteRotation(preTmpRot, currentWorldTime);
					preStepValid[i] = true;
					preStepPosX[i] = preTmpPos.x;
					preStepPosY[i] = preTmpPos.y;
					preStepPosZ[i] = preTmpPos.z;
					preStepRotW[i] = preTmpRot.w;
					preStepRotX[i] = preTmpRot.x;
					preStepRotY[i] = preTmpRot.y;
					preStepRotZ[i] = preTmpRot.z;
					preStepLastMoveTime[i] = obj.lastMoveTime;
				} else {
					preStepValid[i] = false;
				}
			} else {
				preStepValid[i] = false;
			}
		}
		preStepCount = needed;
		hasPreStepFrame = true;

		if (hasGluedAssemblies) {
			for (int a = 0; a < activeAssemblies.size(); a++) {
				absorbGluedChildrenVelocity(activeAssemblies.get(a), currentWorldTime);
			}
		}

		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject object = objects[i];
			if (object != null && !object.fixed && !object.deleted) {
				GluedAssembly asm = getAssemblyFor(object);
				if (asm != null) {
					if (object != asm.root) {
						if (object.physical) {
							// Glued physical child moves rigidly with its parent; keep local velocity/angularVelocity zero
							// and advance only texture animations.
							object.getVelocity().zero();
							object.getAngularVelocity().zero();
						}
						object.updateDynamicProperties(timeIncrement);
					} else {
						updateCompoundRootDynamicProperties(asm, timeIncrement, deltaTime);
					}
				} else {
					object.updateDynamicProperties(timeIncrement);
				}
			}
		}

		if (hasGluedAssemblies) {
			for (int a = 0; a < activeAssemblies.size(); a++) {
				invalidateAssemblyTransformCache(activeAssemblies.get(a));
			}
		}
	}

	/**
	 * Integrates a glued compound assembly root over {@code deltaTime} seconds while advancing
	 * non-kinematic dynamic properties (such as animated textures) on the root object.
	 * <p>
	 * When the root is physical with unconstrained translation and non-zero angular velocity about
	 * an offset compound center of mass, the root origin orbits the compound center of mass so that
	 * pure rotation exerts zero net linear impulse on the center of mass.
	 *
	 * @param asm           the glued compound assembly whose root is being integrated
	 * @param timeIncrement step duration in milliseconds
	 * @param deltaTime     step duration in seconds
	 */
	private void updateCompoundRootDynamicProperties(GluedAssembly asm, long timeIncrement, float deltaTime) {
		WWObject root = asm.root;
		WWVector rootPos = root.getPosition();
		WWQuaternion rootRot = root.getRotation();
		WWVector rootVel = root.getVelocity();
		WWVector rootAngVel = root.getAngularVelocity();

		// Advance textures (and any subclass dynamic properties) without moving/rotating root yet
		rootVel.copyInto(savedVel);
		rootAngVel.copyInto(savedAngVel);
		rootVel.zero();
		rootAngVel.zero();
		root.updateDynamicProperties(timeIncrement);
		savedVel.copyInto(rootVel);
		savedAngVel.copyInto(rootAngVel);

		// Integrate root position and rotation, orbiting around the compound center of mass when free
		if (root.physical && root.freedomMoveX && root.freedomMoveY && root.freedomMoveZ
				&& (rootAngVel.x != 0.0f || rootAngVel.y != 0.0f || rootAngVel.z != 0.0f)
				&& !asm.compoundLocalCom.isZero()) {
			comOffset1.set(asm.compoundLocalCom);
			rootRot.rotateVector(comOffset1);
			w1Rad.set(rootAngVel).scale(1.0f / FastMath.TODEGREES);
			tempCross.set(w1Rad).cross(comOffset1);
			float vcx = rootVel.x + tempCross.x;
			float vcy = rootVel.y + tempCross.y;
			float vcz = rootVel.z + tempCross.z;
			float angle = root.getAngularVelocityLength() * deltaTime;
			rootRot.prespin(angle, rootAngVel.x, rootAngVel.y, rootAngVel.z);
			compTempVecA.set(asm.compoundLocalCom);
			rootRot.rotateVector(compTempVecA);
			rootPos.x += comOffset1.x + vcx * deltaTime - compTempVecA.x;
			rootPos.y += comOffset1.y + vcy * deltaTime - compTempVecA.y;
			rootPos.z += comOffset1.z + vcz * deltaTime - compTempVecA.z;
			tempCross.set(w1Rad).cross(compTempVecA);
			rootVel.x = vcx - tempCross.x;
			rootVel.y = vcy - tempCross.y;
			rootVel.z = vcz - tempCross.z;
		} else {
			rootPos.x += rootVel.x * deltaTime;
			rootPos.y += rootVel.y * deltaTime;
			rootPos.z += rootVel.z * deltaTime;
			if (rootAngVel.x != 0.0f || rootAngVel.y != 0.0f || rootAngVel.z != 0.0f) {
				float angle = root.getAngularVelocityLength() * deltaTime;
				rootRot.prespin(angle, rootAngVel.x, rootAngVel.y, rootAngVel.z);
			}
		}
		if (!rootVel.isZero() || !rootAngVel.isZero()) {
			invalidateAssemblyTransformCache(asm);
		}
	}

	/**
	 * Executes one full rigid-body and fluid physics step over {@code timeIncrement} milliseconds.
	 * <p>
	 * The step runs a multi-stage global pipeline:
	 * <ol>
	 *   <li>Rebuild glued parent-child assemblies and absorb any externally set child velocities.</li>
	 *   <li>Build {@link BodyState} snapshots and run swept CCD/TOI rewind for fast or thin impacts.</li>
	 *   <li>Accumulate self-forces (thrust, torque, gravity), fluid buoyancy/drag, and solid contacts.</li>
	 *   <li>Construct the BFS support-level graph, orient contacts, and cache support-patch geometry.</li>
	 *   <li>Run generalized (translational + rotational) positional separation with shock propagation.</li>
	 *   <li>Resolve contact impulses top-down by support level and integrate forces/torques.</li>
	 *   <li>Run post-integration velocity PGS relaxation and bottom-up velocity shock propagation.</li>
	 *   <li>Enforce freedoms, advance any CCD-rewound post-TOI remainder, commit poses, and fire
	 *       collide/slide/stop-sliding events and behavior timers.</li>
	 * </ol>
	 *
	 * @param timeIncrement step duration in milliseconds
	 */
	@Override
	public void performIteration(long timeIncrement) {
		if (timeIncrement <= 0) {
			return;
		}
		long worldTime = world.getWorldTime() + timeIncrement;
		float deltaTime = timeIncrement / 1000.0f;

		ArrayList<QueuedUpdate> queuedUpdates = null;
		if (queueUpdates) {
			queuedUpdates = new ArrayList<QueuedUpdate>();
		}
		ArrayList<ObjectCollision> temp = previousPreviousCollidedObjects;
		collisionPool.recycle(temp);
		temp.clear();
		previousPreviousCollidedObjects = previousCollidedObjects;
		previousCollidedObjects = newCollidedObjects;
		newCollidedObjects = temp;

		buildGluedAssemblies();
		if (hasGluedAssemblies) {
			for (int a = 0; a < activeAssemblies.size(); a++) {
				absorbGluedChildrenVelocity(activeAssemblies.get(a), worldTime);
			}
		}

		WWObject[] objects = world.getObjects();
		int lastObjectIndex = world.lastObjectIndex;
		beginTransmittedLoadFrame(lastObjectIndex);
		usingGlobalPipeline = true;
		try {
			// Stage 0: Build active BodyState snapshots for all physical roots / standalone objects
			buildActiveBodies(objects, lastObjectIndex, worldTime);

			// Stage 0b: Swept continuous collision detection (CCD) & TOI rewind for fast/thin/fresh impacts
			if (hasPreStepFrame) {
				runSweptCcd(objects, lastObjectIndex, worldTime);
			}

			// Stage 1: Accumulate self-forces, fluid buoyancy/drag, and detect static & unordered dynamic contacts
			collectForcesAndContacts(objects, lastObjectIndex, worldTime, deltaTime);

			// Stage 2: Build groundedLevel support graph, orient dynamic contacts, group manifolds, & cache patches
			buildSupportGraphAndManifolds(worldTime);

			// Stage 3: Multi-pass generalized (rotational + translational) positional separation & shock propagation
			runGeneralizedPositionalSeparation(objects, lastObjectIndex, worldTime);

			// Stage 4: Top-down contact impulse resolution (groundedLevel descending) & force integration
			resolveManifoldsTopDown(worldTime, deltaTime, queuedUpdates);

			// Stage 5: Post-integration multi-pass velocity PGS relaxation & bottom-to-top velocity shock pass
			runPostIntegrationVelocityPgs();

			// Stage 6: Apply freedoms, advance post-TOI sub-steps cleanly, & commit final states
			commitBodiesAndAdvancePostToi(objects, lastObjectIndex, worldTime, deltaTime, queuedUpdates);
		} finally {
			usingGlobalPipeline = false;
			hasPreStepFrame = false;
			if (preStepCount > 0) {
				Arrays.fill(preStepValid, 0, preStepCount, false);
			}
			recycleActiveState();
		}

		world.updateWorldTime(timeIncrement);

		// performed queued updates. This done with world locked so that the updates are "instantaneous"
		if (queueUpdates) {
			synchronized (world) {
				int qsize = queuedUpdates.size();
				for (int i = 0; i < qsize; i++) {
					QueuedUpdate queuedUpdate = queuedUpdates.get(i);
					if (queuedUpdate.worldTime > queuedUpdate.object.lastMoveTime) { // don't update if changed externally
						queuedUpdate.object.setOrientation(queuedUpdate.position, queuedUpdate.rotation, queuedUpdate.velocity, queuedUpdate.angularVelocity, queuedUpdate.worldTime);
					}
				}
			}
		}

		// fire collide and slide events
		int ncosize = newCollidedObjects.size();
		int pcosize = previousCollidedObjects.size();
		int ppcosize = previousPreviousCollidedObjects.size();
		for (int i = 0; i < ncosize; i++) {
			ObjectCollision newCollision = newCollidedObjects.get(i);
			for (int j = 0; j < pcosize; j++) {
				ObjectCollision previousCollision = previousCollidedObjects.get(j);
				if (newCollision.equals(previousCollision)) {
					newCollision.firstSlidingStreamId = previousCollision.firstSlidingStreamId;
					newCollision.secondSlidingStreamId = previousCollision.secondSlidingStreamId;
					world.slideObject(newCollision, tempPoint, tempPoint2);
					newCollision.sliding = true;
					previousCollision.stillSliding = true;
				}
			}
			if (!newCollision.sliding) { // check previous previous
				for (int j = 0; j < ppcosize; j++) {
					ObjectCollision previousPreviousCollision = previousPreviousCollidedObjects.get(j);
					if (newCollision.equals(previousPreviousCollision)) {
						newCollision.firstSlidingStreamId = previousPreviousCollision.firstSlidingStreamId;
						newCollision.secondSlidingStreamId = previousPreviousCollision.secondSlidingStreamId;
						world.slideObject(newCollision, tempPoint, tempPoint2);
						newCollision.sliding = true;
						previousPreviousCollision.stillSliding = true;
					}
				}
			}
			if (!newCollision.sliding) {
				world.collideObject(newCollision, tempPoint, tempPoint2);
			}
		}
		for (int j = 0; j < ppcosize; j++) {
			ObjectCollision previousPreviousCollision = previousPreviousCollidedObjects.get(j);
			if (previousPreviousCollision.sliding && !previousPreviousCollision.stillSliding) {
				world.stopSlidingObject(previousPreviousCollision);
			}
		}

		// update timers and invoke timer events on object behaviors
		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject object = objects[i];
			if (object != null && !object.deleted && object.behaviors != null) {
				int behaviorCount = object.behaviors.length;
				for (int b = 0; b < behaviorCount; b++) {
					WWBehavior behavior = object.behaviors[b].behavior;
					if (behavior.timer > 0) {
						behavior.timer = (int) Math.max(0, behavior.timer - timeIncrement);
						if (behavior.timer == 0) {
							if (world.behaviorThread != null) {
								world.behaviorThread.queue("timer", object, null, null);
							} else {
								object.invokeBehavior("timer", null, null);
							}
						}
					}
				}
			}
		}
	}

	/**
	 * Looks up the active {@link BodyState} associated with {@code obj} (returning the compound
	 * root's state if {@code obj} is a glued member) during the global pipeline.
	 *
	 * @param obj world object to look up
	 * @return the owning {@link BodyState}, or {@code null} if {@code obj} is static or outside the pipeline
	 */
	private BodyState getBodyByObject(WWObject obj) {
		if (!usingGlobalPipeline || obj == null) {
			return null;
		}
		int id = obj.getId();
		if (id < 0 || id >= bodyByObjectId.length) {
			return null;
		}
		return bodyByObjectId[id];
	}

	/**
	 * Acquires a reset {@link BodyState} from {@link #bodyPool}, allocating a new one if the pool is empty.
	 *
	 * @return a clean {@link BodyState} ready for initialization
	 */
	private BodyState obtainBodyState() {
		BodyState b = bodyPool.isEmpty() ? new BodyState() : bodyPool.remove(bodyPool.size() - 1);
		b.reset();
		return b;
	}

	/**
	 * Acquires a reset {@link ContactManifold} from {@link #manifoldPool}, allocating a new one if empty.
	 *
	 * @return a clean {@link ContactManifold}
	 */
	private ContactManifold obtainManifold() {
		ContactManifold m = manifoldPool.isEmpty() ? new ContactManifold() : manifoldPool.remove(manifoldPool.size() - 1);
		m.reset();
		return m;
	}

	/**
	 * Acquires a {@link FlatBrace} from {@link #flatBracePool}, allocating a new one if empty.
	 *
	 * @return a {@link FlatBrace} instance
	 */
	private FlatBrace obtainFlatBrace() {
		return flatBracePool.isEmpty() ? new FlatBrace() : flatBracePool.remove(flatBracePool.size() - 1);
	}

	/**
	 * Acquires a zero-initialized {@link WWVector} from {@link #vectorPool}, allocating one if empty.
	 *
	 * @return a zeroed {@link WWVector}
	 */
	private WWVector obtainVector() {
		WWVector v = vectorPool.isEmpty() ? new WWVector() : vectorPool.remove(vectorPool.size() - 1);
		v.zero();
		return v;
	}

	/**
	 * Returns all active {@link BodyState}, {@link ContactManifold}, {@link FlatBrace}, {@link WWVector},
	 * and {@link MemberContact} objects back to their respective object pools at the end of a step.
	 */
	private void recycleActiveState() {
		for (int i = 0; i < activeManifolds.size(); i++) {
			ContactManifold m = activeManifolds.get(i);
			m.reset();
			manifoldPool.add(m);
		}
		activeManifolds.clear();
		for (int i = 0; i < activeBodies.size(); i++) {
			BodyState b = activeBodies.get(i);
			for (int k = 0; k < b.supportNormals.size(); k++) {
				vectorPool.add(b.supportNormals.get(k));
			}
			b.supportNormals.clear();
			for (int k = 0; k < b.extraStaticNormals.size(); k++) {
				vectorPool.add(b.extraStaticNormals.get(k));
			}
			b.extraStaticNormals.clear();
			flatBracePool.addAll(b.flatBraces);
			b.flatBraces.clear();
			b.reset();
			bodyPool.add(b);
		}
		activeBodies.clear();
		recycleMemberContacts();
	}

	/**
	 * Populates {@link #activeBodies} and {@link #bodyByObjectId} for every active physical root
	 * (or standalone physical object), computing effective mass, world-space center of mass,
	 * COM-frame linear velocity, pre-step CCD pose (when valid), and conservative bounding radius.
	 *
	 * @param objects         world object array
	 * @param lastObjectIndex highest valid index in {@code objects}
	 * @param worldTime       target simulation timestamp in milliseconds
	 */
	private void buildActiveBodies(WWObject[] objects, int lastObjectIndex, long worldTime) {
		int needed = Math.max(0, lastObjectIndex + 1);
		if (bodyByObjectId.length < needed) {
			bodyByObjectId = new BodyState[Math.max(needed, bodyByObjectId.length * 2)];
		}
		Arrays.fill(bodyByObjectId, 0, Math.min(bodyByObjectId.length, needed), null);

		float invDeg = 1.0f / FastMath.TODEGREES;
		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject object = objects[i];
			if (object == null || !object.physical || object.deleted) {
				continue;
			}
			GluedAssembly asm = getAssemblyFor(object);
			if (asm != null && asm.root != object) {
				object.getVelocity().zero();
				object.getAngularVelocity().zero();
				continue;
			}

			BodyState b = obtainBodyState();
			b.root = object;
			b.asm = asm;
			b.id = i;
			b.originalLastMoveTime = object.lastMoveTime;

			object.getAbsolutePosition(b.origPos, worldTime);
			object.getAbsoluteRotation(b.origRot, worldTime);
			b.origPos.copyInto(b.commitRefPos);
			b.origRot.copyInto(b.commitRefRot);
			object.getVelocity(b.origVel);
			object.getAngularVelocity(b.origAngVel);
			b.origVel.copyInto(b.vel);
			b.origAngVel.copyInto(b.angVel);

			if (asm != null) {
				b.rawMass = asm.totalMass;
				asm.compoundLocalCom.copyInto(b.localCom);
			} else {
				b.rawMass = object.getMass();
				object.getCenterOfMass(b.localCom);
			}
			b.effMass = Math.max(b.rawMass, 0.0001f);
			b.invMass = 1.0f / b.effMass;
			b.hasComOffset = !b.localCom.isZero();
			if (b.hasComOffset) {
				b.comOffset.set(b.localCom);
				b.origRot.rotateVector(b.comOffset);
				b.origCom.set(b.origPos).add(b.comOffset);
				w1Rad.set(b.angVel).scale(invDeg);
				tempCross.set(w1Rad).cross(b.comOffset);
				b.vel.add(tempCross);
			} else {
				b.comOffset.zero();
				b.origCom.set(b.origPos);
			}

			b.origPos.copyInto(b.pos);
			b.origRot.copyInto(b.rot);
			b.origCom.copyInto(b.com);

			if (hasPreStepFrame && i < preStepCount && preStepValid[i] && preStepLastMoveTime[i] == object.lastMoveTime) {
				b.hasPreStep = true;
				b.preLastMoveTime = preStepLastMoveTime[i];
				b.prePos.set(preStepPosX[i], preStepPosY[i], preStepPosZ[i]);
				b.preRot.set(preStepRotW[i], preStepRotX[i], preStepRotY[i], preStepRotZ[i]);
				if (b.hasComOffset) {
					compTempVecA.set(b.localCom);
					b.preRot.rotateVector(compTempVecA);
					b.preCom.set(b.prePos).add(compTempVecA);
				} else {
					b.prePos.copyInto(b.preCom);
				}
			}

			if (asm != null) {
				float maxR = 0.0f;
				int mCount = asm.members.size();
				for (int m = 0; m < mCount; m++) {
					WWObject mem = asm.members.get(m);
					float r = asm.relPositions.get(m).length() + mem.extent;
					if (r > maxR) {
						maxR = r;
					}
					int mid = mem.getId();
					if (mid >= 0 && mid < bodyByObjectId.length) {
						bodyByObjectId[mid] = b;
					}
				}
				b.maxBoundingRadius = maxR + b.localCom.length();
			} else {
				b.maxBoundingRadius = object.extent + b.localCom.length();
			}
			bodyByObjectId[i] = b;
			activeBodies.add(b);
		}
	}

	/**
	 * Performs shortest-arc spherical linear interpolation (SLERP) between unit quaternions
	 * {@code q0} and {@code q1} at parameter {@code t} in {@code [0, 1]}, falling back to normalized
	 * linear interpolation (NLERP) when the quaternions are nearly collinear.
	 *
	 * @param q0  starting orientation at {@code t = 0}
	 * @param q1  ending orientation at {@code t = 1}
	 * @param t   interpolation parameter in {@code [0, 1]}
	 * @param out destination quaternion receiving the interpolated orientation
	 */
	private static void slerpQuaternion(WWQuaternion q0, WWQuaternion q1, float t, WWQuaternion out) {
		if (t <= 0.0f) {
			q0.copyInto(out);
			return;
		}
		if (t >= 1.0f) {
			q1.copyInto(out);
			return;
		}
		float dot = q0.w * q1.w + q0.x * q1.x + q0.y * q1.y + q0.z * q1.z;
		float q1w = q1.w, q1x = q1.x, q1y = q1.y, q1z = q1.z;
		if (dot < 0.0f) {
			dot = -dot;
			q1w = -q1w;
			q1x = -q1x;
			q1y = -q1y;
			q1z = -q1z;
		}
		if (dot > 0.9995f) {
			out.set(
					q0.w + t * (q1w - q0.w),
					q0.x + t * (q1x - q0.x),
					q0.y + t * (q1y - q0.y),
					q0.z + t * (q1z - q0.z)
			);
			return;
		}
		double theta0 = Math.acos(Math.min(1.0, Math.max(-1.0, dot)));
		double sinTheta0 = Math.sin(theta0);
		double theta = theta0 * t;
		double s0 = Math.sin(theta0 - theta) / sinTheta0;
		double s1 = Math.sin(theta) / sinTheta0;
		out.set(
				(float) (s0 * q0.w + s1 * q1w),
				(float) (s0 * q0.x + s1 * q1x),
				(float) (s0 * q0.y + s1 * q1y),
				(float) (s0 * q0.z + s1 * q1z)
		);
	}

	/**
	 * Applies an exact exponential-map world-space rotation vector {@code (dRx, dRy, dRz)} (in radians)
	 * on the left of quaternion {@code q}: {@code q' = exp(0.5 * dR) * q}.
	 *
	 * @param q   quaternion to update in place
	 * @param dRx world X rotation increment in radians
	 * @param dRy world Y rotation increment in radians
	 * @param dRz world Z rotation increment in radians
	 */
	private static void applyExactWorldRotation(WWQuaternion q, float dRx, float dRy, float dRz) {
		float angle = (float) Math.sqrt(dRx * dRx + dRy * dRy + dRz * dRz);
		if (angle <= 1e-8f) {
			return;
		}
		float inv = 1.0f / angle;
		double half = 0.5 * angle;
		float s = (float) Math.sin(half) * inv;
		float dw = (float) Math.cos(half);
		float dx = dRx * s;
		float dy = dRy * s;
		float dz = dRz * s;
		float nw = dw * q.w - dx * q.x - dy * q.y - dz * q.z;
		float nx = dw * q.x + dx * q.w + dy * q.z - dz * q.y;
		float ny = dw * q.y - dx * q.z + dy * q.w + dz * q.x;
		float nz = dw * q.z + dx * q.y - dy * q.x + dz * q.w;
		q.set(nw, nx, ny, nz);
	}

	/**
	 * Computes the shortest geodesic angle in radians between two unit quaternions {@code q0} and {@code q1}.
	 *
	 * @param q0 first orientation quaternion
	 * @param q1 second orientation quaternion
	 * @return angular separation in radians in {@code [0, pi]}
	 */
	private static float quaternionAngleRad(WWQuaternion q0, WWQuaternion q1) {
		float dot = Math.abs(q0.w * q1.w + q0.x * q1.x + q0.y * q1.y + q0.z * q1.z);
		if (dot >= 0.999999f) {
			return 0.0f;
		}
		return (float) (2.0 * Math.acos(Math.min(1.0, dot)));
	}

	/**
	 * Returns the minimum solid collision thickness among {@code b} (or all solid non-phantom members
	 * if {@code b} is a glued compound assembly), used to size swept CCD step counts.
	 *
	 * @param b body state to inspect
	 * @return minimum collision thickness in meters
	 */
	private float getBodyMinThickness(BodyState b) {
		if (b.asm == null) {
			return b.root.getMinCollisionThickness();
		}
		float minT = Float.MAX_VALUE;
		int count = b.asm.members.size();
		for (int m = 0; m < count; m++) {
			WWObject mem = b.asm.members.get(m);
			if (mem.solid && !mem.phantom && !mem.deleted) {
				float t = mem.getMinCollisionThickness();
				if (t < minT) {
					minT = t;
				}
			}
		}
		return (minT < Float.MAX_VALUE) ? minT : b.root.getMinCollisionThickness();
	}

	/**
	 * Performs a 3D slab test between two linearly moving axis-aligned bounding boxes over
	 * {@code t in [0, 1]} in relative coordinates, writing the overlap time interval
	 * {@code [tEnter, tExit]} into {@code outTEnterExit}.
	 *
	 * @param p0x           box A start center X
	 * @param p0y           box A start center Y
	 * @param p0z           box A start center Z
	 * @param p1x           box A end center X
	 * @param p1y           box A end center Y
	 * @param p1z           box A end center Z
	 * @param q0x           box B start center X
	 * @param q0y           box B start center Y
	 * @param q0z           box B start center Z
	 * @param q1x           box B end center X
	 * @param q1y           box B end center Y
	 * @param q1z           box B end center Z
	 * @param sumEx         sum of half-extents along X
	 * @param sumEy         sum of half-extents along Y
	 * @param sumEz         sum of half-extents along Z
	 * @param outTEnterExit 2-element array receiving {@code [tEnter, tExit]} when overlapping
	 * @return {@code true} if the Minkowski sum slab intersects within {@code [0, 1]}
	 */
	private static boolean computeSweptSlab(float p0x, float p0y, float p0z,
	                                        float p1x, float p1y, float p1z,
	                                        float q0x, float q0y, float q0z,
	                                        float q1x, float q1y, float q1z,
	                                        float sumEx, float sumEy, float sumEz,
	                                        float[] outTEnterExit) {
		float rx0 = p0x - q0x;
		float ry0 = p0y - q0y;
		float rz0 = p0z - q0z;
		float dx = (p1x - q1x) - rx0;
		float dy = (p1y - q1y) - ry0;
		float dz = (p1z - q1z) - rz0;

		float tMin = 0.0f;
		float tMax = 1.0f;

		if (Math.abs(dx) < 1e-8f) {
			if (rx0 < -sumEx || rx0 > sumEx) {
				return false;
			}
		} else {
			float inv = 1.0f / dx;
			float ta = (-sumEx - rx0) * inv;
			float tb = (sumEx - rx0) * inv;
			if (ta > tb) {
				float tmp = ta; ta = tb; tb = tmp;
			}
			tMin = Math.max(tMin, ta);
			tMax = Math.min(tMax, tb);
			if (tMin > tMax) {
				return false;
			}
		}

		if (Math.abs(dy) < 1e-8f) {
			if (ry0 < -sumEy || ry0 > sumEy) {
				return false;
			}
		} else {
			float inv = 1.0f / dy;
			float ta = (-sumEy - ry0) * inv;
			float tb = (sumEy - ry0) * inv;
			if (ta > tb) {
				float tmp = ta; ta = tb; tb = tmp;
			}
			tMin = Math.max(tMin, ta);
			tMax = Math.min(tMax, tb);
			if (tMin > tMax) {
				return false;
			}
		}

		if (Math.abs(dz) < 1e-8f) {
			if (rz0 < -sumEz || rz0 > sumEz) {
				return false;
			}
		} else {
			float inv = 1.0f / dz;
			float ta = (-sumEz - rz0) * inv;
			float tb = (sumEz - rz0) * inv;
			if (ta > tb) {
				float tmp = ta; ta = tb; tb = tmp;
			}
			tMin = Math.max(tMin, ta);
			tMax = Math.min(tMax, tb);
			if (tMin > tMax) {
				return false;
			}
		}

		outTEnterExit[0] = tMin;
		outTEnterExit[1] = tMax;
		return true;
	}

	/**
	 * Checks whether {@code b} had an active solid (non-zero overlap) collision with {@code obj2}
	 * (or any member of {@code b2}) in the previous physics tick.
	 *
	 * @param b    first body state
	 * @param obj2 second object
	 * @param b2   optional body state of {@code obj2} if dynamic
	 * @return {@code true} if the pair was already in solid contact on the previous tick
	 */
	private boolean hasPreviousSolidCollision(BodyState b, WWObject obj2, BodyState b2) {
		int pSize = previousCollidedObjects.size();
		for (int k = 0; k < pSize; k++) {
			ObjectCollision c = previousCollidedObjects.get(k);
			if (c.overlapVector.isZero()) {
				continue;
			}
			boolean matchA = isBodyMember(c.firstObject, b.root, b.asm)
					&& (b2 != null ? isBodyMember(c.secondObject, b2.root, b2.asm) : c.secondObject == obj2);
			if (matchA) {
				return true;
			}
			boolean matchB = isBodyMember(c.secondObject, b.root, b.asm)
					&& (b2 != null ? isBodyMember(c.firstObject, b2.root, b2.asm) : c.firstObject == obj2);
			if (matchB) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Evaluates body {@code b}'s interpolated world origin position and orientation at normalized
	 * substep time {@code t in [0, 1]} by linearly interpolating its center of mass and SLERPing
	 * its quaternion between {@code prePos/preRot} and {@code origPos/origRot}.
	 *
	 * @param b      body state with valid pre-step pose
	 * @param t      normalized time fraction in {@code [0, 1]}
	 * @param outPos destination vector for the interpolated origin position
	 * @param outRot destination quaternion for the interpolated orientation
	 */
	private void evalBodyPoseAtT(BodyState b, float t, WWVector outPos, WWQuaternion outRot) {
		if (!b.hasPreStep || t >= 1.0f) {
			b.origPos.copyInto(outPos);
			b.origRot.copyInto(outRot);
			return;
		}
		if (t <= 0.0f) {
			b.prePos.copyInto(outPos);
			b.preRot.copyInto(outRot);
			return;
		}
		slerpQuaternion(b.preRot, b.origRot, t, outRot);
		if (b.hasComOffset) {
			outPos.set(
					b.preCom.x + t * (b.origCom.x - b.preCom.x),
					b.preCom.y + t * (b.origCom.y - b.preCom.y),
					b.preCom.z + t * (b.origCom.z - b.preCom.z)
			);
			ccdTmp1.set(b.localCom);
			outRot.rotateVector(ccdTmp1);
			outPos.subtract(ccdTmp1);
		} else {
			outPos.set(
					b.prePos.x + t * (b.origPos.x - b.prePos.x),
					b.prePos.y + t * (b.origPos.y - b.prePos.y),
					b.prePos.z + t * (b.origPos.z - b.prePos.z)
			);
		}
	}

	/**
	 * Computes the maximum bidirectional overlap depth between dynamic body {@code b} (including all
	 * solid glued members) at {@code (posA, rotA)} and a static object {@code obj2} at {@code (pos2, rot2)},
	 * ignoring sub-2-micron grazing noise.
	 *
	 * @param b         dynamic body state
	 * @param posA      candidate world origin of {@code b}
	 * @param rotA      candidate world orientation of {@code b}
	 * @param obj2      static object
	 * @param pos2      world position of {@code obj2}
	 * @param rot2      world orientation of {@code obj2}
	 * @param worldTime simulation timestamp in milliseconds
	 * @return maximum penetration depth in meters, or {@code 0} if separated
	 */
	private float testBodyVsStaticOverlap(BodyState b, WWVector posA, WWQuaternion rotA,
	                                      WWObject obj2, WWVector pos2, WWQuaternion rot2,
	                                      long worldTime) {
		float maxOv = 0.0f;
		if (b.asm == null) {
			b.root.getOverlap(obj2, posA, rotA, b.root.getRotationPoint(), pos2, rot2, worldTime, ccdTmp1, ccdTmp2, ccdOvPt, ccdOvVec);
			obj2.getOverlap(b.root, pos2, rot2, obj2.getRotationPoint(), posA, rotA, worldTime, ccdTmp1, ccdTmp2, ccdOvPt2, ccdOvVec2);
			float l1 = ccdOvVec.length();
			float l2 = ccdOvVec2.length();
			maxOv = Math.max(l1, l2);
		} else {
			int mCount = b.asm.members.size();
			for (int m = 0; m < mCount; m++) {
				WWObject mem = b.asm.members.get(m);
				if (!mem.solid || mem.phantom || mem.deleted) {
					continue;
				}
				computeMemberWorldPose(b.asm, m, posA, rotA, ccdMemPos, ccdMemRot, ccdMemCom);
				float px = Math.abs(pos2.x - ccdMemPos.x);
				float py = Math.abs(pos2.y - ccdMemPos.y);
				float pz = Math.abs(pos2.z - ccdMemPos.z);
				if (px > mem.extent + obj2.extentx || py > mem.extent + obj2.extenty || pz > mem.extent + obj2.extentz) {
					continue;
				}
				mem.getOverlap(obj2, ccdMemPos, ccdMemRot, mem.getRotationPoint(), pos2, rot2, worldTime, ccdTmp1, ccdTmp2, ccdOvPt, ccdOvVec);
				obj2.getOverlap(mem, pos2, rot2, obj2.getRotationPoint(), ccdMemPos, ccdMemRot, worldTime, ccdTmp1, ccdTmp2, ccdOvPt2, ccdOvVec2);
				float l = Math.max(ccdOvVec.length(), ccdOvVec2.length());
				if (l > maxOv) {
					maxOv = l;
				}
			}
		}
		return (maxOv > 0.000002f) ? maxOv : 0.0f;
	}

	/**
	 * Computes the maximum bidirectional overlap depth across all solid member pairs between two
	 * dynamic bodies {@code bA} and {@code bB} at candidate poses {@code (posA, rotA)} and {@code (posB, rotB)},
	 * ignoring sub-2-micron grazing noise.
	 *
	 * @param bA        first dynamic body
	 * @param posA      candidate world origin of {@code bA}
	 * @param rotA      candidate world orientation of {@code bA}
	 * @param bB        second dynamic body
	 * @param posB      candidate world origin of {@code bB}
	 * @param rotB      candidate world orientation of {@code bB}
	 * @param worldTime simulation timestamp in milliseconds
	 * @return maximum penetration depth in meters, or {@code 0} if separated
	 */
	private float testBodyVsBodyOverlap(BodyState bA, WWVector posA, WWQuaternion rotA,
	                                    BodyState bB, WWVector posB, WWQuaternion rotB,
	                                    long worldTime) {
		if (bA.asm == null && bB.asm == null) {
			return testBodyVsStaticOverlap(bA, posA, rotA, bB.root, posB, rotB, worldTime);
		}
		float maxOv = 0.0f;
		int countA = (bA.asm != null) ? bA.asm.members.size() : 1;
		int countB = (bB.asm != null) ? bB.asm.members.size() : 1;
		for (int ma = 0; ma < countA; ma++) {
			WWObject memA = (bA.asm != null) ? bA.asm.members.get(ma) : bA.root;
			if (!memA.solid || memA.phantom || memA.deleted) {
				continue;
			}
			if (bA.asm != null) {
				computeMemberWorldPose(bA.asm, ma, posA, rotA, ccdMemPos, ccdMemRot, ccdMemCom);
			} else {
				posA.copyInto(ccdMemPos);
				rotA.copyInto(ccdMemRot);
			}
			for (int mb = 0; mb < countB; mb++) {
				WWObject memB = (bB.asm != null) ? bB.asm.members.get(mb) : bB.root;
				if (!memB.solid || memB.phantom || memB.deleted) {
					continue;
				}
				if (bB.asm != null) {
					computeMemberWorldPose(bB.asm, mb, posB, rotB, ccdMemPos2, ccdMemRot2, ccdMemCom2);
				} else {
					posB.copyInto(ccdMemPos2);
					rotB.copyInto(ccdMemRot2);
				}
				float px = Math.abs(ccdMemPos2.x - ccdMemPos.x);
				float py = Math.abs(ccdMemPos2.y - ccdMemPos.y);
				float pz = Math.abs(ccdMemPos2.z - ccdMemPos.z);
				if (px > memA.extent + memB.extentx || py > memA.extent + memB.extenty || pz > memA.extent + memB.extentz) {
					continue;
				}
				memA.getOverlap(memB, ccdMemPos, ccdMemRot, memA.getRotationPoint(), ccdMemPos2, ccdMemRot2, worldTime, ccdTmp1, ccdTmp2, ccdOvPt, ccdOvVec);
				memB.getOverlap(memA, ccdMemPos2, ccdMemRot2, memB.getRotationPoint(), ccdMemPos, ccdMemRot, worldTime, ccdTmp1, ccdTmp2, ccdOvPt2, ccdOvVec2);
				float l = Math.max(ccdOvVec.length(), ccdOvVec2.length());
				if (l > maxOv) {
					maxOv = l;
				}
			}
		}
		return (maxOv > 0.000002f) ? maxOv : 0.0f;
	}

	/**
	 * Performs swept continuous collision detection (CCD) across dynamic-dynamic and dynamic-static
	 * pairs over the step interval {@code t in [0, 1]} to prevent tunneling on high-speed motion,
	 * thin obstacles, or fresh impacts.
	 * <p>
	 * Pairs passing the broadphase swept-slab test and initially separated at {@code t = 0} are
	 * march-sampled and refined via 10-step bisection to determine the earliest time of impact (TOI).
	 * Affected bodies are rewound to {@code TOI + skin} and store their remaining step fraction in
	 * {@link BodyState#ccdRemFrac} for post-impulse advancement in {@link #commitBodiesAndAdvancePostToi}.
	 *
	 * @param objects         world object array
	 * @param lastObjectIndex highest valid index in {@code objects}
	 * @param worldTime       target simulation timestamp in milliseconds
	 */
	private void runSweptCcd(WWObject[] objects, int lastObjectIndex, long worldTime) {
		int bodyCount = activeBodies.size();
		for (int i = 0; i < bodyCount; i++) {
			BodyState b = activeBodies.get(i);
			if (!b.hasPreStep || !b.root.solid || b.root.phantom) {
				continue;
			}
			float dThetaA = quaternionAngleRad(b.preRot, b.origRot);
			float dPosA = b.origPos.distanceFrom(b.prePos);
			float sweepA = dPosA + b.maxBoundingRadius * dThetaA;

			for (int j = 0; j <= lastObjectIndex; j++) {
				WWObject obj2 = objects[j];
				if (obj2 == null || !obj2.solid || obj2.phantom || obj2.deleted || obj2.isDescendantOf(b.root)) {
					continue;
				}
				BodyState b2 = getBodyByObject(obj2);
				if (b2 != null) {
					if (b2 == b || b2.root != obj2 || b.id >= b2.id) {
						continue;
					}
					float dThetaB = b2.hasPreStep ? quaternionAngleRad(b2.preRot, b2.origRot) : 0.0f;
					float dPosB = b2.hasPreStep ? b2.origPos.distanceFrom(b2.prePos) : 0.0f;
					if (sweepA < 0.0005f && (dPosB + b2.maxBoundingRadius * dThetaB) < 0.0005f) {
						continue;
					}
					WWVector b2PrePos = b2.hasPreStep ? b2.prePos : b2.origPos;
					WWQuaternion b2PreRot = b2.hasPreStep ? b2.preRot : b2.origRot;
					float sumE = b.maxBoundingRadius + b2.maxBoundingRadius;
					if (!computeSweptSlab(b.prePos.x, b.prePos.y, b.prePos.z,
							b.origPos.x, b.origPos.y, b.origPos.z,
							b2PrePos.x, b2PrePos.y, b2PrePos.z,
							b2.origPos.x, b2.origPos.y, b2.origPos.z,
							sumE, sumE, sumE, fluidBoundsTemp)) {
						continue;
					}
					float tEnter = fluidBoundsTemp[0];
					float tExit = fluidBoundsTemp[1];
					float rdx = (b.origPos.x - b.prePos.x) - (b2.origPos.x - b2PrePos.x);
					float rdy = (b.origPos.y - b.prePos.y) - (b2.origPos.y - b2PrePos.y);
					float rdz = (b.origPos.z - b.prePos.z) - (b2.origPos.z - b2PrePos.z);
					float relSweep = (float) Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz)
							+ b.maxBoundingRadius * dThetaA + b2.maxBoundingRadius * dThetaB;
					float minThick = Math.min(getBodyMinThickness(b), getBodyMinThickness(b2));
					boolean highSpeedOrThin = (relSweep > 0.75f * minThick);
					boolean freshImpact = (!hasPreviousSolidCollision(b, obj2, b2) && relSweep > 0.002f);
					if (!highSpeedOrThin && !freshImpact) {
						continue;
					}
					float ov0 = testBodyVsBodyOverlap(b, b.prePos, b.preRot, b2, b2PrePos, b2PreRot, worldTime);
					if (ov0 > 0.0005f) {
						continue;
					}
					if (!highSpeedOrThin) {
						float ov1 = testBodyVsBodyOverlap(b, b.origPos, b.origRot, b2, b2.origPos, b2.origRot, worldTime);
						if (ov1 <= 0.001f) {
							continue;
						}
					}
					float tSpan = Math.max(1e-5f, tExit - tEnter);
					int nSteps = (int) Math.ceil(tSpan / Math.max(tSpan / 256.0f, (0.4f * minThick) / Math.max(relSweep, 0.001f)));
					nSteps = Math.max(1, Math.min(256, nSteps));
					float tPrev = tEnter;
					float tHit = -1.0f;
					for (int s = 0; s <= nSteps; s++) {
						float ts = tEnter + (tSpan * s) / nSteps;
						evalBodyPoseAtT(b, ts, ccdPosA, ccdRotA);
						evalBodyPoseAtT(b2, ts, ccdPosB, ccdRotB);
						if (testBodyVsBodyOverlap(b, ccdPosA, ccdRotA, b2, ccdPosB, ccdRotB, worldTime) > 0.0f) {
							tHit = ts;
							break;
						}
						tPrev = ts;
					}
					if (tHit < 0.0f && tExit >= 1.0f - 1e-4f) {
						if (testBodyVsBodyOverlap(b, b.origPos, b.origRot, b2, b2.origPos, b2.origRot, worldTime) > 0.0f) {
							tHit = 1.0f;
						}
					}
					if (tHit >= 0.0f) {
						float lo = (tHit == tEnter) ? 0.0f : tPrev;
						float hi = tHit;
						for (int it = 0; it < 10; it++) {
							float mid = 0.5f * (lo + hi);
							evalBodyPoseAtT(b, mid, ccdPosA, ccdRotA);
							evalBodyPoseAtT(b2, mid, ccdPosB, ccdRotB);
							if (testBodyVsBodyOverlap(b, ccdPosA, ccdRotA, b2, ccdPosB, ccdRotB, worldTime) > 0.0001f) {
								hi = mid;
							} else {
								lo = mid;
							}
						}
						float tTOI = hi;
						float skinT = Math.min(1.0f - tTOI, 0.0004f / Math.max(relSweep, 0.001f));
						float tRewind = Math.min(1.0f, tTOI + skinT);
						if (tRewind < b.targetTRewind) {
							b.targetTRewind = tRewind;
						}
						if (tRewind < b2.targetTRewind) {
							b2.targetTRewind = tRewind;
						}
					}
				} else {
					if (getAssemblyFor(obj2) != null) {
						continue;
					}
					obj2.getAbsolutePosition(ccdPosB, worldTime);
					obj2.getAbsoluteRotation(ccdRotB, worldTime);
					boolean obj2PreValid = (j < preStepCount && preStepValid[j] && preStepLastMoveTime[j] == obj2.lastMoveTime);
					if (obj2PreValid) {
						ccdPreComB.set(preStepPosX[j], preStepPosY[j], preStepPosZ[j]);
						ccdPreRotB.set(preStepRotW[j], preStepRotX[j], preStepRotY[j], preStepRotZ[j]);
					} else {
						ccdPosB.copyInto(ccdPreComB);
						ccdRotB.copyInto(ccdPreRotB);
					}
					float dThetaB = obj2PreValid ? quaternionAngleRad(ccdPreRotB, ccdRotB) : 0.0f;
					float dPosB = obj2PreValid ? ccdPosB.distanceFrom(ccdPreComB) : 0.0f;
					if (sweepA < 0.0005f && (dPosB + obj2.extent * dThetaB) < 0.0005f) {
						continue;
					}
					float sumEx = b.maxBoundingRadius + obj2.extentx;
					float sumEy = b.maxBoundingRadius + obj2.extenty;
					float sumEz = b.maxBoundingRadius + obj2.extentz;
					if (!computeSweptSlab(b.prePos.x, b.prePos.y, b.prePos.z,
							b.origPos.x, b.origPos.y, b.origPos.z,
							ccdPreComB.x, ccdPreComB.y, ccdPreComB.z,
							ccdPosB.x, ccdPosB.y, ccdPosB.z,
							sumEx, sumEy, sumEz, fluidBoundsTemp)) {
						continue;
					}
					float tEnter = fluidBoundsTemp[0];
					float tExit = fluidBoundsTemp[1];
					float rdx = (b.origPos.x - b.prePos.x) - (ccdPosB.x - ccdPreComB.x);
					float rdy = (b.origPos.y - b.prePos.y) - (ccdPosB.y - ccdPreComB.y);
					float rdz = (b.origPos.z - b.prePos.z) - (ccdPosB.z - ccdPreComB.z);
					float relSweep = (float) Math.sqrt(rdx * rdx + rdy * rdy + rdz * rdz)
							+ b.maxBoundingRadius * dThetaA + obj2.extent * dThetaB;
					float minThick = Math.min(getBodyMinThickness(b), obj2.getMinCollisionThickness());
					boolean highSpeedOrThin = (relSweep > 0.75f * minThick);
					boolean freshImpact = (!hasPreviousSolidCollision(b, obj2, null) && relSweep > 0.002f);
					if (!highSpeedOrThin && !freshImpact) {
						continue;
					}
					float ov0 = testBodyVsStaticOverlap(b, b.prePos, b.preRot, obj2, ccdPreComB, ccdPreRotB, worldTime);
					if (ov0 > 0.0005f) {
						continue;
					}
					if (!highSpeedOrThin) {
						float ov1 = testBodyVsStaticOverlap(b, b.origPos, b.origRot, obj2, ccdPosB, ccdRotB, worldTime);
						if (ov1 <= 0.001f) {
							continue;
						}
					}
					float tSpan = Math.max(1e-5f, tExit - tEnter);
					int nSteps = (int) Math.ceil(tSpan / Math.max(tSpan / 256.0f, (0.4f * minThick) / Math.max(relSweep, 0.001f)));
					nSteps = Math.max(1, Math.min(256, nSteps));
					float tPrev = tEnter;
					float tHit = -1.0f;
					for (int s = 0; s <= nSteps; s++) {
						float ts = tEnter + (tSpan * s) / nSteps;
						evalBodyPoseAtT(b, ts, ccdPosA, ccdRotA);
						if (obj2PreValid) {
							ccdCurComB.set(
									ccdPreComB.x + ts * (ccdPosB.x - ccdPreComB.x),
									ccdPreComB.y + ts * (ccdPosB.y - ccdPreComB.y),
									ccdPreComB.z + ts * (ccdPosB.z - ccdPreComB.z)
							);
							slerpQuaternion(ccdPreRotB, ccdRotB, ts, ccdCurRotB);
						} else {
							ccdPosB.copyInto(ccdCurComB);
							ccdRotB.copyInto(ccdCurRotB);
						}
						if (testBodyVsStaticOverlap(b, ccdPosA, ccdRotA, obj2, ccdCurComB, ccdCurRotB, worldTime) > 0.0f) {
							tHit = ts;
							break;
						}
						tPrev = ts;
					}
					if (tHit < 0.0f && tExit >= 1.0f - 1e-4f) {
						if (testBodyVsStaticOverlap(b, b.origPos, b.origRot, obj2, ccdPosB, ccdRotB, worldTime) > 0.0f) {
							tHit = 1.0f;
						}
					}
					if (tHit >= 0.0f) {
						float lo = (tHit == tEnter) ? 0.0f : tPrev;
						float hi = tHit;
						for (int it = 0; it < 10; it++) {
							float mid = 0.5f * (lo + hi);
							evalBodyPoseAtT(b, mid, ccdPosA, ccdRotA);
							if (obj2PreValid) {
								ccdCurComB.set(
										ccdPreComB.x + mid * (ccdPosB.x - ccdPreComB.x),
										ccdPreComB.y + mid * (ccdPosB.y - ccdPreComB.y),
										ccdPreComB.z + mid * (ccdPosB.z - ccdPreComB.z)
								);
								slerpQuaternion(ccdPreRotB, ccdRotB, mid, ccdCurRotB);
							} else {
								ccdPosB.copyInto(ccdCurComB);
								ccdRotB.copyInto(ccdCurRotB);
							}
							if (testBodyVsStaticOverlap(b, ccdPosA, ccdRotA, obj2, ccdCurComB, ccdCurRotB, worldTime) > 0.0001f) {
								hi = mid;
							} else {
								lo = mid;
							}
						}
						float tTOI = hi;
						float skinT = Math.min(1.0f - tTOI, 0.0004f / Math.max(relSweep, 0.001f));
						float tRewind = Math.min(1.0f, tTOI + skinT);
						if (tRewind < b.targetTRewind) {
							b.targetTRewind = tRewind;
						}
					}
				}
			}
		}

		for (int i = 0; i < bodyCount; i++) {
			BodyState b = activeBodies.get(i);
			if (b.targetTRewind < 0.9999f) {
				evalBodyPoseAtT(b, b.targetTRewind, b.origPos, b.origRot);
				if (b.hasComOffset) {
					b.comOffset.set(b.localCom);
					b.origRot.rotateVector(b.comOffset);
					b.origCom.set(b.origPos).add(b.comOffset);
				} else {
					b.origPos.copyInto(b.origCom);
				}
				b.origPos.copyInto(b.pos);
				b.origRot.copyInto(b.rot);
				b.origCom.copyInto(b.com);
				b.ccdRemFrac = 1.0f - b.targetTRewind;
			}
		}
	}

	/**
	 * Accumulates world-space self-forces (velocity-clamped thrust, velocity-clamped angular torque,
	 * and gravity) for a standalone physical body {@code b} into {@link BodyState#totalForce} and
	 * {@link BodyState#totalTorque}.
	 *
	 * @param b standalone active body state
	 */
	private void accumulateSingleSelfForces(BodyState b) {
		WWObject object = b.root;
		WWVector thrust = object.getThrust();
		WWVector thrustVelocity = object.getThrustVelocity();
		WWVector torque = object.getTorque();
		WWVector torqueVelocity = object.getTorqueVelocity();

		b.totalForce.set(thrust);
		if (b.totalForce.length() > 0) {
			b.origRot.rotateVector(b.totalForce);
			tempPoint.set(thrustVelocity);
			b.origRot.rotateVector(tempPoint);
			if (tempPoint.x > 0 && b.vel.x > tempPoint.x) {
				b.totalForce.x = 0;
			} else if (tempPoint.x < 0 && b.vel.x < tempPoint.x) {
				b.totalForce.x = 0;
			}
			if (tempPoint.y > 0 && b.vel.y > tempPoint.y) {
				b.totalForce.y = 0;
			} else if (tempPoint.y < 0 && b.vel.y < tempPoint.y) {
				b.totalForce.y = 0;
			}
			if (tempPoint.z > 0 && b.vel.z > tempPoint.z) {
				b.totalForce.z = 0;
			} else if (tempPoint.z < 0 && b.vel.z < tempPoint.z) {
				b.totalForce.z = 0;
			}
		}
		b.totalTorque.set(torque);
		if (b.totalTorque.length() > 0) {
			b.origRot.rotateVector(b.totalTorque);
			tempPoint2.set(torqueVelocity);
			b.origRot.rotateVector(tempPoint2);
			if (tempPoint2.x > 0 && b.angVel.x > tempPoint2.x) {
				b.totalTorque.x = 0;
			} else if (tempPoint2.x < 0 && b.angVel.x < tempPoint2.x) {
				b.totalTorque.x = 0;
			}
			if (tempPoint2.y > 0 && b.angVel.y > tempPoint2.y) {
				b.totalTorque.y = 0;
			} else if (tempPoint2.y < 0 && b.angVel.y < tempPoint2.y) {
				b.totalTorque.y = 0;
			}
			if (tempPoint2.z > 0 && b.angVel.z > tempPoint2.z) {
				b.totalTorque.z = 0;
			} else if (tempPoint2.z < 0 && b.angVel.z < tempPoint2.z) {
				b.totalTorque.z = 0;
			}
		}
		if (object.getDensity() > 0.0f) {
			b.totalForce.z -= world.getGravity();
		}
	}

	/**
	 * Accumulates mass-weighted thrust, lever-arm torque about the compound center of mass,
	 * local torque, and gravity across all physical members of glued assembly {@code b},
	 * transforming net angular moments through the compound inverse inertia tensor.
	 *
	 * @param b compound active body state
	 */
	private void accumulateCompoundSelfForces(BodyState b) {
		GluedAssembly asm = b.asm;
		b.totalForce.zero();
		b.totalTorque.zero();
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(b.angVel).scale(invDeg);

		int memberCount = asm.members.size();
		for (int m = 0; m < memberCount; m++) {
			WWObject member = asm.members.get(m);
			if (!member.physical) {
				continue;
			}
			WWVector mThrust = member.getThrust();
			WWVector mTorque = member.getTorque();
			if (mThrust.isZero() && mTorque.isZero()) {
				continue;
			}
			computeMemberWorldPose(asm, m, b.origPos, b.origRot, memberPos, memberRot, memberCom);
			float mMass = member.getMass();

			if (!mThrust.isZero()) {
				compTempVecA.set(memberCom).subtract(b.origCom);
				tempCross.set(w1Rad).cross(compTempVecA);
				memVel.set(b.vel).add(tempCross);

				memForce.set(mThrust);
				memberRot.rotateVector(memForce);
				memThrustVel.set(member.getThrustVelocity());
				memberRot.rotateVector(memThrustVel);
				if (memThrustVel.x > 0 && memVel.x > memThrustVel.x) {
					memForce.x = 0;
				} else if (memThrustVel.x < 0 && memVel.x < memThrustVel.x) {
					memForce.x = 0;
				}
				if (memThrustVel.y > 0 && memVel.y > memThrustVel.y) {
					memForce.y = 0;
				} else if (memThrustVel.y < 0 && memVel.y < memThrustVel.y) {
					memForce.y = 0;
				}
				if (memThrustVel.z > 0 && memVel.z > memThrustVel.z) {
					memForce.z = 0;
				} else if (memThrustVel.z < 0 && memVel.z < memThrustVel.z) {
					memForce.z = 0;
				}

				if (!memForce.isZero()) {
					float weight = (asm.hasAnyMass && mMass > 0.0001f) ? (mMass / asm.totalMass) : 1.0f;
					memForce.scale(weight);
					b.totalForce.add(memForce);

					tempCross.set(compTempVecA).cross(memForce);
					if (!tempCross.isZero()) {
						applyAssemblyInverseInertia(tempCross, asm, b.origRot, tempAngDelta);
						b.totalTorque.x += tempAngDelta.x * FastMath.TODEGREES;
						b.totalTorque.y += tempAngDelta.y * FastMath.TODEGREES;
						b.totalTorque.z += tempAngDelta.z * FastMath.TODEGREES;
					}
				}
			}

			if (!mTorque.isZero()) {
				memTorque.set(mTorque);
				memberRot.rotateVector(memTorque);
				memTorqueVel.set(member.getTorqueVelocity());
				memberRot.rotateVector(memTorqueVel);
				if (memTorqueVel.x > 0 && b.angVel.x > memTorqueVel.x) {
					memTorque.x = 0;
				} else if (memTorqueVel.x < 0 && b.angVel.x < memTorqueVel.x) {
					memTorque.x = 0;
				}
				if (memTorqueVel.y > 0 && b.angVel.y > memTorqueVel.y) {
					memTorque.y = 0;
				} else if (memTorqueVel.y < 0 && b.angVel.y < memTorqueVel.y) {
					memTorque.y = 0;
				}
				if (memTorqueVel.z > 0 && b.angVel.z > memTorqueVel.z) {
					memTorque.z = 0;
				} else if (memTorqueVel.z < 0 && b.angVel.z < memTorqueVel.z) {
					memTorque.z = 0;
				}

				if (!memTorque.isZero()) {
					if (asm.hasAnyMass && mMass > 0.0001f) {
						compTempVecB.set(memTorque);
						memberRot.antirotateVector(compTempVecB);
						member.getMomentOfInertia(tempInertia);
						compTempVecB.x *= tempInertia.x;
						compTempVecB.y *= tempInertia.y;
						compTempVecB.z *= tempInertia.z;
						memberRot.rotateVector(compTempVecB);
						compTempVecB.scale(1.0f / asm.totalMass);
						applyAssemblyInverseInertia(compTempVecB, asm, b.origRot, tempAngDelta);
						b.totalTorque.add(tempAngDelta);
					} else {
						b.totalTorque.add(memTorque);
					}
				}
			}
		}

		boolean anyDensity = asm.hasAnyMass;
		if (!anyDensity) {
			for (int m = 0; m < memberCount; m++) {
				WWObject member = asm.members.get(m);
				if (member.physical && member.getDensity() > 0.0f) {
					anyDensity = true;
					break;
				}
			}
		}
		if (anyDensity) {
			b.totalForce.z -= world.getGravity();
		}
	}

	/**
	 * Searches {@link #previousCollidedObjects} and {@link #previousPreviousCollidedObjects} for
	 * an existing collision record between {@code a} and {@code b} regardless of argument order.
	 *
	 * @param a first object
	 * @param b second object
	 * @return matching {@link ObjectCollision}, or {@code null} if none exists
	 */
	private ObjectCollision findPreviousAnyOrder(WWObject a, WWObject b) {
		int psize = previousCollidedObjects.size();
		for (int k = 0; k < psize; k++) {
			ObjectCollision c = previousCollidedObjects.get(k);
			if ((c.firstObject == a && c.secondObject == b) || (c.firstObject == b && c.secondObject == a)) {
				return c;
			}
		}
		int ppsize = previousPreviousCollidedObjects.size();
		for (int k = 0; k < ppsize; k++) {
			ObjectCollision c = previousPreviousCollidedObjects.get(k);
			if ((c.firstObject == a && c.secondObject == b) || (c.firstObject == b && c.secondObject == a)) {
				return c;
			}
		}
		return null;
	}

	/**
	 * Records an {@link ObjectCollision} entry in {@link #newCollidedObjects} for the pair
	 * {@code (memA, memB)}, preserving the pair ordering from the previous frame when present
	 * so sliding/audio streams remain continuous, and storing the overlap point in the first
	 * object's local frame.
	 *
	 * @param memA     first colliding member
	 * @param posA     world position of {@code memA}
	 * @param rotA     world orientation of {@code memA}
	 * @param memB     second colliding member
	 * @param posB     world position of {@code memB}
	 * @param rotB     world orientation of {@code memB}
	 * @param ovPt     world-space contact/overlap point
	 * @param ovVecAtoB overlap vector pointing from {@code memA} into {@code memB}
	 */
	private void addObjectCollisionForPair(WWObject memA, WWVector posA, WWQuaternion rotA,
	                                       WWObject memB, WWVector posB, WWQuaternion rotB,
	                                       WWVector ovPt, WWVector ovVecAtoB) {
		ObjectCollision prev = findPreviousAnyOrder(memA, memB);
		if (prev != null && prev.firstObject == memB) {
			tempPoint.set(ovVecAtoB).negate();
			ObjectCollision c = collisionPool.obtain(memB, memA, tempPoint);
			c.localOverlapPoint.set(ovPt).subtract(posB);
			rotB.antirotateVector(c.localOverlapPoint);
			c.hasLocalOverlapPoint = true;
			newCollidedObjects.add(c);
		} else {
			ObjectCollision c = collisionPool.obtain(memA, memB, ovVecAtoB);
			c.localOverlapPoint.set(ovPt).subtract(posA);
			rotA.antirotateVector(c.localOverlapPoint);
			c.hasLocalOverlapPoint = true;
			newCollidedObjects.add(c);
		}
	}

	/**
	 * Refines a discrete overlap between {@code probeObj} and {@code targetObj} by ray-casting
	 * along {@code normalOut} from {@code probeObjCom} to {@code probeObj}'s outer surface (or
	 * querying its directional support point) and testing {@code targetObj.getPenetration} there,
	 * updating {@code outOvPt} and {@code outOvVec} if a deeper overlap is found.
	 *
	 * @param probeObj     object whose surface is probed
	 * @param probeObjPos  world origin of {@code probeObj}
	 * @param probeObjRot  world orientation of {@code probeObj}
	 * @param probeObjCom  world center of mass of {@code probeObj}
	 * @param comOffsetLen length of COM offset from {@code probeObjPos}
	 * @param targetObj    opposing object tested for penetration
	 * @param targetPos    world origin of {@code targetObj}
	 * @param targetRot    world orientation of {@code targetObj}
	 * @param normalOut    unit contact normal pointing from {@code probeObj} into {@code targetObj}
	 * @param worldTime    simulation timestamp in milliseconds
	 * @param outOvPt      in/out deepest overlap point in world space
	 * @param outOvVec     in/out overlap vector from {@code probeObj} into {@code targetObj}
	 * @return surface ray distance from {@code probeObjCom}, or {@code -1} if not ray-refinable
	 */
	private float tryRefineOneSide(WWObject probeObj, WWVector probeObjPos, WWQuaternion probeObjRot, WWVector probeObjCom, float comOffsetLen,
	                               WWObject targetObj, WWVector targetPos, WWQuaternion targetRot,
	                               WWVector normalOut, long worldTime, WWVector outOvPt, WWVector outOvVec) {
		float maxRayDist = probeObj.extent * 1.05f + comOffsetLen;
		float ovProj = (outOvPt.x - probeObjCom.x) * normalOut.x
				+ (outOvPt.y - probeObjCom.y) * normalOut.y
				+ (outOvPt.z - probeObjCom.z) * normalOut.z;
		if (ovProj < -0.0001f) {
			return -1.0f;
		}
		float rayD = findSurfaceDistance(probeObj, probeObjPos, probeObjCom, probeObjRot, worldTime, normalOut, maxRayDist);
		if (rayD > 0.0f) {
			probePoint.set(
					probeObjCom.x + normalOut.x * rayD,
					probeObjCom.y + normalOut.y * rayD,
					probeObjCom.z + normalOut.z * rayD
			);
			targetObj.getPenetration(probePoint, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
			if (tempPoint2.isLongerThan(outOvVec)) {
				tempPoint2.copyInto(outOvVec);
				probePoint.copyInto(outOvPt);
			}
			return rayD;
		}
		suppLocalDir.set(normalOut);
		probeObjRot.antirotateVector(suppLocalDir);
		if (probeObj.getSupportPoint(suppLocalDir, suppLocalPt)) {
			probeObjRot.rotateVector(suppLocalPt);
			suppLocalPt.add(probeObjPos);
			targetObj.getPenetration(suppLocalPt, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
			if (tempPoint2.isLongerThan(outOvVec)) {
				tempPoint2.copyInto(outOvVec);
				suppLocalPt.copyInto(outOvPt);
			}
		}
		return -1.0f;
	}

	/**
	 * Performs resting-contact persistence probing along {@code prevNormalDir} when discrete overlap
	 * detection reports zero overlap between two previously colliding bodies.
	 * <p>
	 * Checks the previous local contact point, the COM ray along {@code prevNormalDir}, and tilted
	 * support-point candidates. When the body is pressed toward the surface and not separating beyond
	 * tolerance, probes across a small skin gap to synthesize a flush resting contact ({@code outResting[0] = true}).
	 *
	 * @param probeObj      object being probed for persistent contact
	 * @param probeObjPos   world origin of {@code probeObj}
	 * @param probeObjRot   world orientation of {@code probeObj}
	 * @param probeObjCom   world center of mass of {@code probeObj}
	 * @param comOffsetLen  COM offset length
	 * @param probeBody     body state owning {@code probeObj}
	 * @param targetObj     supporting object
	 * @param targetPos     world origin of {@code targetObj}
	 * @param targetRot     world orientation of {@code targetObj}
	 * @param prevNormalDir unit contact normal from the previous frame
	 * @param prevSameOrder previous collision record in matching object order, if any
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param deltaTime     step duration in seconds
	 * @param outOvPt       destination for the detected/resting contact point
	 * @param outOvVec      destination for the overlap or synthetic resting normal vector
	 * @param outResting    single-element flag set to {@code true} if a flush resting contact was synthesized
	 * @return surface ray distance along {@code prevNormalDir}, or {@code -1} if unavailable
	 */
	private float tryRestingProbeOneSide(WWObject probeObj, WWVector probeObjPos, WWQuaternion probeObjRot, WWVector probeObjCom,
	                                     float comOffsetLen, BodyState probeBody,
	                                     WWObject targetObj, WWVector targetPos, WWQuaternion targetRot,
	                                     WWVector prevNormalDir, ObjectCollision prevSameOrder,
	                                     long worldTime, float deltaTime,
	                                     WWVector outOvPt, WWVector outOvVec, boolean[] outResting) {
		float maxRayDist = probeObj.extent * 1.05f + comOffsetLen;
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(probeBody.angVel).scale(invDeg);

		boolean prevInternal = false;
		if (prevSameOrder != null && prevSameOrder.hasLocalOverlapPoint) {
			restCand.set(prevSameOrder.localOverlapPoint);
			probeObjRot.rotateVector(restCand);
			float prevProj = (restCand.x - (probeObjCom.x - probeObjPos.x)) * prevNormalDir.x
					+ (restCand.y - (probeObjCom.y - probeObjPos.y)) * prevNormalDir.y
					+ (restCand.z - (probeObjCom.z - probeObjPos.z)) * prevNormalDir.z;
			prevInternal = (prevProj < -0.0001f);
		}
		if (prevInternal) {
			restCand.add(probeObjPos);
			targetObj.getPenetration(restCand, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
			if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
				tempPoint2.copyInto(outOvVec);
				restCand.copyInto(outOvPt);
				return -1.0f;
			}
			compTempVecA.set(restCand).subtract(probeBody.origCom);
			tempCross.set(w1Rad).cross(compTempVecA);
			memberWorldVel.set(probeBody.vel).add(tempCross);
			getWorldVelocityAt(targetObj, restCand, worldTime, obj2WorldVel);
			relativeVelocity.set(memberWorldVel).subtract(obj2WorldVel);
			float forceIntoPrev = probeBody.totalForce.dot(prevNormalDir);
			float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
			if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormalDir) >= -restAwayTol) {
				float skin = Math.min(0.005f, 0.02f * probeObj.extent);
				probeTemp.set(
						restCand.x + prevNormalDir.x * skin,
						restCand.y + prevNormalDir.y * skin,
						restCand.z + prevNormalDir.z * skin
				);
				targetObj.getPenetration(probeTemp, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
				if (!tempPoint2.isZero()) {
					outOvVec.set(tempPoint2).normalize().scale(0.0001f);
					restCand.copyInto(outOvPt);
					outResting[0] = true;
				}
			}
			return -1.0f;
		}

		float rayD = findSurfaceDistance(probeObj, probeObjPos, probeObjCom, probeObjRot, worldTime, prevNormalDir, maxRayDist);
		if (rayD > 0.0f) {
			probePoint.set(
					probeObjCom.x + prevNormalDir.x * rayD,
					probeObjCom.y + prevNormalDir.y * rayD,
					probeObjCom.z + prevNormalDir.z * rayD
			);
			targetObj.getPenetration(probePoint, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
			if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
				tempPoint2.copyInto(outOvVec);
				probePoint.copyInto(outOvPt);
			} else {
				compTempVecA.set(probePoint).subtract(probeBody.origCom);
				tempCross.set(w1Rad).cross(compTempVecA);
				memberWorldVel.set(probeBody.vel).add(tempCross);
				getWorldVelocityAt(targetObj, probePoint, worldTime, obj2WorldVel);
				relativeVelocity.set(memberWorldVel).subtract(obj2WorldVel);
				float forceIntoPrev = probeBody.totalForce.dot(prevNormalDir);
				float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
				if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormalDir) >= -restAwayTol) {
					float skin = Math.min(0.005f, 0.02f * probeObj.extent);
					probeTemp.set(
							probePoint.x + prevNormalDir.x * skin,
							probePoint.y + prevNormalDir.y * skin,
							probePoint.z + prevNormalDir.z * skin
					);
					targetObj.getPenetration(probeTemp, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
					if (!tempPoint2.isZero()) {
						outOvVec.set(tempPoint2).normalize().scale(0.0001f);
						probePoint.copyInto(outOvPt);
						outResting[0] = true;
					}
				}
			}
			return rayD;
		}

		buildTangentBasis(prevNormalDir, prevNormalDir, restAxis1, restAxis2);
		compTempVecA.set(probeObjCom).subtract(probeBody.origCom);
		tempCross.set(w1Rad).cross(compTempVecA);
		memberWorldVel.set(probeBody.vel).add(tempCross);
		getWorldVelocityAt(targetObj, targetPos, worldTime, obj2WorldVel);
		relativeVelocity.set(memberWorldVel).subtract(obj2WorldVel);
		float forceIntoPrev = probeBody.totalForce.dot(prevNormalDir);
		float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
		boolean allowRestSkin = (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormalDir) >= -restAwayTol);
		float skin = Math.min(0.005f, 0.02f * probeObj.extent);
		float bestRestProj = -Float.MAX_VALUE;
		boolean foundRest = false;

		for (int c = 0; c < 6; c++) {
			boolean validCand = false;
			if (c < 5) {
				if (c == 0) {
					suppLocalDir.set(prevNormalDir);
				} else if (c == 1) {
					suppLocalDir.set(prevNormalDir).add(restAxis1.x * 0.02f, restAxis1.y * 0.02f, restAxis1.z * 0.02f);
				} else if (c == 2) {
					suppLocalDir.set(prevNormalDir).subtract(restAxis1.x * 0.02f, restAxis1.y * 0.02f, restAxis1.z * 0.02f);
				} else if (c == 3) {
					suppLocalDir.set(prevNormalDir).add(restAxis2.x * 0.02f, restAxis2.y * 0.02f, restAxis2.z * 0.02f);
				} else {
					suppLocalDir.set(prevNormalDir).subtract(restAxis2.x * 0.02f, restAxis2.y * 0.02f, restAxis2.z * 0.02f);
				}
				probeObjRot.antirotateVector(suppLocalDir);
				if (probeObj.getSupportPoint(suppLocalDir, restCand)) {
					probeObjRot.rotateVector(restCand);
					restCand.add(probeObjPos);
					validCand = true;
				}
			} else if (prevSameOrder != null && prevSameOrder.hasLocalOverlapPoint) {
				restCand.set(prevSameOrder.localOverlapPoint);
				probeObjRot.rotateVector(restCand);
				restCand.add(probeObjPos);
				probePoint.set(
						restCand.x - prevNormalDir.x * 0.001f,
						restCand.y - prevNormalDir.y * 0.001f,
						restCand.z - prevNormalDir.z * 0.001f
				);
				probeObj.getPenetration(probePoint, probeObjPos, probeObjRot, worldTime, probeTemp, probePen);
				validCand = !probePen.isZero();
			}
			if (!validCand) {
				continue;
			}
			targetObj.getPenetration(restCand, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
			if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
				if (tempPoint2.isLongerThan(outOvVec)) {
					tempPoint2.copyInto(outOvVec);
					restCand.copyInto(outOvPt);
				}
			} else if (allowRestSkin && outOvVec.isZero()) {
				probeTemp.set(
						restCand.x + prevNormalDir.x * skin,
						restCand.y + prevNormalDir.y * skin,
						restCand.z + prevNormalDir.z * skin
				);
				targetObj.getPenetration(probeTemp, targetPos, targetRot, worldTime, tempPoint, tempPoint2);
				if (!tempPoint2.isZero()) {
					float proj = restCand.dot(prevNormalDir);
					if (!foundRest || proj > bestRestProj) {
						bestRestProj = proj;
						restCand.copyInto(bestRestPoint);
						tempPoint2.copyInto(bestRestPen);
						foundRest = true;
					}
				}
			}
		}
		if (outOvVec.isZero() && foundRest) {
			outOvVec.set(bestRestPen).normalize().scale(0.0001f);
			bestRestPoint.copyInto(outOvPt);
			outResting[0] = true;
		}
		return -1.0f;
	}

	private final boolean[] restingFlagOut = new boolean[1];

	/**
	 * Tests a single member pair {@code (memA, memB)} for solid or fluid interaction.
	 * <p>
	 * Fluid overlaps immediately accumulate buoyancy and hydrodynamic drag into the physical body's
	 * {@code totalForce}/{@code totalTorque}. Solid overlaps undergo bidirectional ray/support
	 * refinement (or resting-contact persistence probing when previously touching) and emit a
	 * {@link MemberContact} into {@link #memberContacts}.
	 *
	 * @param bA         body state of {@code memA}
	 * @param memA       first member object
	 * @param posA       world origin of {@code memA}
	 * @param rotA       world orientation of {@code memA}
	 * @param comA       world center of mass of {@code memA}
	 * @param comOffLenA COM offset length of {@code memA}
	 * @param bB         body state of {@code memB}, or {@code null} if {@code memB} is static
	 * @param memB       second member object
	 * @param posB       world origin of {@code memB}
	 * @param rotB       world orientation of {@code memB}
	 * @param comB       world center of mass of {@code memB}
	 * @param comOffLenB COM offset length of {@code memB}
	 * @param worldTime  simulation timestamp in milliseconds
	 * @param deltaTime  step duration in seconds
	 */
	private void detectMemberContactPair(BodyState bA, WWObject memA, WWVector posA, WWQuaternion rotA, WWVector comA, float comOffLenA,
	                                     BodyState bB, WWObject memB, WWVector posB, WWQuaternion rotB, WWVector comB, float comOffLenB,
	                                     long worldTime, float deltaTime) {
		if (memA.phantom || memB.phantom || memA.deleted || memB.deleted) {
			return;
		}
		float px = Math.abs(posB.x - posA.x);
		float py = Math.abs(posB.y - posA.y);
		float pz = Math.abs(posB.z - posA.z);
		if (px > memA.extent + memB.extentx || py > memA.extent + memB.extenty || pz > memA.extent + memB.extentz) {
			return;
		}

		memA.getOverlap(memB, posA, rotA, memA.getRotationPoint(), posB, rotB, worldTime, tempPoint, tempPoint2, overlapPoint, overlapVector);
		memB.getOverlap(memA, posB, rotB, memB.getRotationPoint(), posA, rotA, worldTime, tempPoint, tempPoint2, overlapPoint2, overlapVector2);
		if (overlapVector2.isLongerThan(overlapVector)) {
			overlapVector2.copyInto(overlapVector);
			overlapPoint2.copyInto(overlapPoint);
			overlapVector.scale(-1.0f);
		}
		if (!overlapVector.isZero() && overlapVector.length() <= 0.000002f) {
			overlapVector.zero();
		}

		// Fluid interactions (handled immediately into BodyState.totalForce/totalTorque)
		if (!memA.solid || !memB.solid) {
			if (!overlapVector.isZero()) {
				if (memA.solid && !memB.solid) {
					addObjectCollisionForPair(memA, posA, rotA, memB, posB, rotB, overlapPoint, overlapVector);
					if (bA.asm == null || memA.physical) {
						applyFluidBuoyancyAndDrag(memA, bA.root, bA.asm, posA, rotA,
								memB, posB, rotB, bA.rawMass, worldTime, deltaTime);
					}
				} else if (!memA.solid && memB.solid && bB != null) {
					tempPoint.set(overlapVector).negate();
					addObjectCollisionForPair(memB, posB, rotB, memA, posA, rotA, overlapPoint, tempPoint);
					if (bB.asm == null || memB.physical) {
						// Temporarily mirror bB's state into scratch for applyFluidBuoyancyAndDrag
						bB.com.copyInto(com1);
						bB.vel.copyInto(velocity);
						bB.angVel.copyInto(angularVelocity);
						bB.origRot.copyInto(rotation);
						totalForce.zero();
						totalTorque.zero();
						dragForceAccum.zero();
						dragTorqueAccum.zero();
						applyFluidBuoyancyAndDrag(memB, bB.root, bB.asm, posB, rotB,
								memA, posA, rotA, bB.rawMass, worldTime, deltaTime);
						bB.totalForce.add(totalForce);
						bB.totalTorque.add(totalTorque);
					}
				}
			}
			return;
		}

		// Solid-vs-Solid contact
		float cachedRayDepth = -1.0f;
		boolean restingContact = false;
		if (!overlapVector.isZero()) {
			unitOverlapVector.set(overlapVector).normalize();
			cachedRayDepth = tryRefineOneSide(memA, posA, rotA, comA, comOffLenA, memB, posB, rotB, unitOverlapVector, worldTime, overlapPoint, overlapVector);
			if (bB != null) {
				tempPoint.set(unitOverlapVector).negate();
				overlapPoint.copyInto(overlapPoint2);
				overlapVector.copyInto(overlapVector2);
				overlapVector2.negate();
				tryRefineOneSide(memB, posB, rotB, comB, comOffLenB, memA, posA, rotA, tempPoint, worldTime, overlapPoint2, overlapVector2);
				if (overlapVector2.isLongerThan(overlapVector)) {
					overlapVector2.copyInto(overlapVector);
					overlapVector.negate();
					overlapPoint2.copyInto(overlapPoint);
				}
			}
		} else {
			ObjectCollision prevDirect = findPreviousCollision(memA, memB);
			ObjectCollision prevReverse = findPreviousCollision(memB, memA);
			if (prevDirect != null && prevDirect.overlapVector.isZero()) prevDirect = null;
			if (prevReverse != null && prevReverse.overlapVector.isZero()) prevReverse = null;

			if (prevDirect != null || prevReverse != null) {
				if (prevDirect != null) {
					prevNormal.set(prevDirect.overlapVector).normalize();
				} else {
					prevNormal.set(prevReverse.overlapVector).normalize().negate();
				}
				restingFlagOut[0] = false;
				cachedRayDepth = tryRestingProbeOneSide(memA, posA, rotA, comA, comOffLenA, bA,
						memB, posB, rotB, prevNormal, prevDirect, worldTime, deltaTime,
						overlapPoint, overlapVector, restingFlagOut);
				restingContact = restingFlagOut[0];
				if (overlapVector.isZero() && bB != null) {
					prevNormal.negate();
					restingFlagOut[0] = false;
					tryRestingProbeOneSide(memB, posB, rotB, comB, comOffLenB, bB,
							memA, posA, rotA, prevNormal, prevReverse, worldTime, deltaTime,
							overlapPoint, overlapVector, restingFlagOut);
					if (!overlapVector.isZero()) {
						overlapVector.negate();
						restingContact = restingFlagOut[0];
						cachedRayDepth = -1.0f;
					}
				}
			}
		}

		if (overlapVector.isZero()) {
			return;
		}

		if (bB == null) {
			addObjectCollisionForPair(memA, posA, rotA, memB, posB, rotB, overlapPoint, overlapVector);
		}

		MemberContact mc = obtainMemberContact();
		mc.bA = bA;
		mc.bB = bB;
		mc.isDynamicPair = (bB != null);
		mc.member = memA;
		posA.copyInto(mc.memberPos);
		rotA.copyInto(mc.memberRot);
		comA.copyInto(mc.memberCom);
		mc.object2 = memB;
		mc.root2 = (bB != null) ? bB.root : memB;
		mc.asm2 = (bB != null) ? bB.asm : null;
		posB.copyInto(mc.position2);
		posB.copyInto(mc.originalPosition2);
		rotB.copyInto(mc.rotation2);
		if (bB != null) {
			bB.origPos.copyInto(mc.root2Pos);
			bB.origRot.copyInto(mc.root2Rot);
		} else {
			posB.copyInto(mc.root2Pos);
			rotB.copyInto(mc.root2Rot);
		}
		overlapPoint.copyInto(mc.overlapPoint);
		overlapVector.copyInto(mc.overlapVector);
		mc.unitNormal.set(overlapVector).normalize();
		mc.cachedRayDepth = cachedRayDepth;
		mc.restingContact = restingContact;
		mc.grouped = false;
		memberContacts.add(mc);
	}

	/**
	 * Stage 1 of the global pipeline: accumulates self-forces for every active body, evaluates
	 * fluid buoyancy/drag and static-solid contacts against non-physical world objects, and
	 * detects unordered dynamic-dynamic member contacts across all active body pairs.
	 *
	 * @param objects         world object array
	 * @param lastObjectIndex highest valid index in {@code objects}
	 * @param worldTime       simulation timestamp in milliseconds
	 * @param deltaTime       step duration in seconds
	 */
	private void collectForcesAndContacts(WWObject[] objects, int lastObjectIndex, long worldTime, float deltaTime) {
		int bodyCount = activeBodies.size();
		for (int i = 0; i < bodyCount; i++) {
			BodyState b = activeBodies.get(i);
			if (b.asm != null) {
				accumulateCompoundSelfForces(b);
			} else {
				accumulateSingleSelfForces(b);
			}
		}

		// Fluid & static-solid interactions for each active body against non-physical objects
		for (int i = 0; i < bodyCount; i++) {
			BodyState bA = activeBodies.get(i);
			bA.origCom.copyInto(com1);
			bA.vel.copyInto(velocity);
			bA.angVel.copyInto(angularVelocity);
			bA.origRot.copyInto(rotation);
			bA.totalForce.copyInto(totalForce);
			bA.totalTorque.copyInto(totalTorque);
			dragForceAccum.zero();
			dragTorqueAccum.zero();

			int countA = (bA.asm != null) ? bA.asm.members.size() : 1;
			for (int j = 0; j <= lastObjectIndex; j++) {
				WWObject obj2 = objects[j];
				if (obj2 == null || obj2.phantom || obj2.deleted || obj2.isDescendantOf(bA.root)) {
					continue;
				}
				BodyState b2 = getBodyByObject(obj2);
				if (b2 != null) {
					continue; // dynamic pairs handled symmetrically below
				}
				if (getAssemblyFor(obj2) != null) {
					continue;
				}
				obj2.getAbsolutePosition(position2, worldTime);
				obj2.getAbsoluteRotation(rotation2, worldTime);
				for (int ma = 0; ma < countA; ma++) {
					WWObject memA = (bA.asm != null) ? bA.asm.members.get(ma) : bA.root;
					if (memA.phantom || memA.deleted) {
						continue;
					}
					if (bA.asm != null) {
						computeMemberWorldPose(bA.asm, ma, bA.origPos, bA.origRot, memberPos, memberRot, memberCom);
					} else {
						bA.origPos.copyInto(memberPos);
						bA.origRot.copyInto(memberRot);
						bA.origCom.copyInto(memberCom);
					}
					float comOffLenA = (bA.asm != null) ? bA.asm.memberLocalComs.get(ma).length() : bA.comOffset.length();
					detectMemberContactPair(bA, memA, memberPos, memberRot, memberCom, comOffLenA,
							null, obj2, position2, rotation2, position2, 0.0f, worldTime, deltaTime);
				}
			}
			totalForce.copyInto(bA.totalForce);
			totalTorque.copyInto(bA.totalTorque);
		}

		// Unordered dynamic-dynamic pairs (i < k)
		for (int i = 0; i < bodyCount; i++) {
			BodyState bA = activeBodies.get(i);
			int countA = (bA.asm != null) ? bA.asm.members.size() : 1;
			for (int k = i + 1; k < bodyCount; k++) {
				BodyState bB = activeBodies.get(k);
				if (bB.root.isDescendantOf(bA.root) || bA.root.isDescendantOf(bB.root)) {
					continue;
				}
				float dx = Math.abs(bB.origPos.x - bA.origPos.x);
				float dy = Math.abs(bB.origPos.y - bA.origPos.y);
				float dz = Math.abs(bB.origPos.z - bA.origPos.z);
				float sumR = bA.maxBoundingRadius + bB.maxBoundingRadius;
				if (dx > sumR && dy > sumR && dz > sumR) {
					continue;
				}
				int countB = (bB.asm != null) ? bB.asm.members.size() : 1;
				for (int ma = 0; ma < countA; ma++) {
					WWObject memA = (bA.asm != null) ? bA.asm.members.get(ma) : bA.root;
					if (memA.phantom || memA.deleted) {
						continue;
					}
					if (bA.asm != null) {
						computeMemberWorldPose(bA.asm, ma, bA.origPos, bA.origRot, memberPos, memberRot, memberCom);
					} else {
						bA.origPos.copyInto(memberPos);
						bA.origRot.copyInto(memberRot);
						bA.origCom.copyInto(memberCom);
					}
					float comOffLenA = (bA.asm != null) ? bA.asm.memberLocalComs.get(ma).length() : bA.comOffset.length();
					for (int mb = 0; mb < countB; mb++) {
						WWObject memB = (bB.asm != null) ? bB.asm.members.get(mb) : bB.root;
						if (memB.phantom || memB.deleted) {
							continue;
						}
						if (bB.asm != null) {
							computeMemberWorldPose(bB.asm, mb, bB.origPos, bB.origRot, position2, rotation2, originalCom2);
						} else {
							bB.origPos.copyInto(position2);
							bB.origRot.copyInto(rotation2);
							bB.origCom.copyInto(originalCom2);
						}
						float comOffLenB = (bB.asm != null) ? bB.asm.memberLocalComs.get(mb).length() : bB.comOffset.length();
						detectMemberContactPair(bA, memA, memberPos, memberRot, memberCom, comOffLenA,
								bB, memB, position2, rotation2, originalCom2, comOffLenB, worldTime, deltaTime);
					}
				}
			}
		}
	}

	/**
	 * Appends unit normal {@code (nx, ny, nz)} to {@code b.supportNormals} if no nearly identical
	 * normal ({@code dot > 0.999}) is already present.
	 *
	 * @param b    body state receiving the support normal
	 * @param nx   unit normal X
	 * @param ny   unit normal Y
	 * @param nz   unit normal Z
	 * @param self {@link NeonPhysicsThread} instance used to borrow a pooled vector
	 */
	private static void addUniqueSupportNormal(BodyState b, float nx, float ny, float nz, NeonPhysicsThread self) {
		int count = b.supportNormals.size();
		for (int i = 0; i < count; i++) {
			WWVector s = b.supportNormals.get(i);
			if (s.x * nx + s.y * ny + s.z * nz > 0.999f) {
				return;
			}
		}
		WWVector v = self.obtainVector();
		v.set(nx, ny, nz);
		b.supportNormals.add(v);
	}

	/**
	 * Returns {@code true} if body {@code b} already has a support normal aligned within roughly
	 * 70 degrees ({@code dot > 0.35}) of {@code (nx, ny, nz)}, indicating transitive support capability.
	 *
	 * @param b  body state to inspect
	 * @param nx candidate normal X
	 * @param ny candidate normal Y
	 * @param nz candidate normal Z
	 * @return {@code true} if an aligned support normal exists
	 */
	private static boolean hasAlignedSupportNormal(BodyState b, float nx, float ny, float nz) {
		int count = b.supportNormals.size();
		for (int i = 0; i < count; i++) {
			WWVector s = b.supportNormals.get(i);
			if (s.x * nx + s.y * ny + s.z * nz > 0.35f) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Checks whether body {@code b} is completely constrained against both rotation and translation
	 * along contact normal {@code n}, allowing it to act as a level-1 grounded platform.
	 *
	 * @param b body state to test
	 * @param n contact normal direction
	 * @return {@code true} if {@code b} has no rotational freedom and zero free translation along {@code n}
	 */
	private boolean isFullyLockedAlongNormal(BodyState b, WWVector n) {
		if (b.root.freedomRotateX || b.root.freedomRotateY || b.root.freedomRotateZ) {
			return false;
		}
		supportNormTemp.set(n);
		applyMovementFreedom(supportNormTemp, b.root, b.origRot);
		return Math.abs(supportNormTemp.dot(n)) < 1e-3f;
	}

	/**
	 * Swaps {@code bA/member} and {@code bB/object2} inside {@code mc} and negates its overlap
	 * vector and unit normal so that the upper/supported body becomes {@code bA}.
	 *
	 * @param mc member contact to invert in place
	 */
	private void flipMemberContact(MemberContact mc) {
		BodyState tmpB = mc.bA;
		mc.bA = mc.bB;
		mc.bB = tmpB;

		WWObject tmpObj = mc.member;
		mc.member = mc.object2;
		mc.object2 = tmpObj;

		mc.root2 = mc.bB.root;
		mc.asm2 = mc.bB.asm;

		tempPoint.set(mc.memberPos);
		mc.position2.copyInto(mc.memberPos);
		tempPoint.copyInto(mc.position2);
		mc.position2.copyInto(mc.originalPosition2);

		localSaveRot.set(mc.memberRot.w, mc.memberRot.x, mc.memberRot.y, mc.memberRot.z);
		mc.rotation2.copyInto(mc.memberRot);
		localSaveRot.copyInto(mc.rotation2);

		mc.member.getCenterOfMass(localCom2);
		if (!localCom2.isZero()) {
			compTempVecA.set(localCom2);
			mc.memberRot.rotateVector(compTempVecA);
			mc.memberCom.set(mc.memberPos).add(compTempVecA);
		} else {
			mc.memberPos.copyInto(mc.memberCom);
		}

		mc.bB.origPos.copyInto(mc.root2Pos);
		mc.bB.origRot.copyInto(mc.root2Rot);

		mc.overlapVector.negate();
		mc.unitNormal.negate();
		mc.cachedRayDepth = -1.0f;
	}

	/**
	 * Maps {@link BodyState#groundedLevel} to a sortable rank where ungrounded bodies ({@code < 0})
	 * sort above all grounded levels ({@code Integer.MAX_VALUE}).
	 *
	 * @param level body grounded level ({@code 1} = on static ground, {@code -1} = airborne)
	 * @return rank value for contact orientation
	 */
	private static int levelRank(int level) {
		return (level < 0) ? Integer.MAX_VALUE : level;
	}

	/**
	 * Stage 2 of the global pipeline: seeds {@code groundedLevel = 1} from static and locked-platform
	 * contacts, runs BFS propagation up the stacking graph, orients dynamic {@link MemberContact}s so
	 * the higher-ranked body is {@code bA}, groups coplanar contacts on glued assemblies into
	 * {@link ContactManifold}s, and pre-measures and caches each manifold's support patch.
	 *
	 * @param worldTime simulation timestamp in milliseconds
	 */
	private void buildSupportGraphAndManifolds(long worldTime) {
		int contactCount = memberContacts.size();
		// 1. Seed groundedLevel = 1 from static solid contacts
		for (int c = 0; c < contactCount; c++) {
			MemberContact mc = memberContacts.get(c);
			if (mc.bB == null) {
				mc.bA.groundedLevel = 1;
				addUniqueSupportNormal(mc.bA, mc.unitNormal.x, mc.unitNormal.y, mc.unitNormal.z, this);
			}
		}

		// Also seed fully freedom-locked dynamic platforms when supporting another body
		for (int c = 0; c < contactCount; c++) {
			MemberContact mc = memberContacts.get(c);
			if (mc.bB != null) {
				if (isFullyLockedAlongNormal(mc.bB, mc.unitNormal)) {
					if (mc.bB.groundedLevel < 0) {
						mc.bB.groundedLevel = 1;
					}
					addUniqueSupportNormal(mc.bB, mc.unitNormal.x, mc.unitNormal.y, mc.unitNormal.z, this);
				}
				tempPoint.set(mc.unitNormal).negate();
				if (isFullyLockedAlongNormal(mc.bA, tempPoint)) {
					if (mc.bA.groundedLevel < 0) {
						mc.bA.groundedLevel = 1;
					}
					addUniqueSupportNormal(mc.bA, tempPoint.x, tempPoint.y, tempPoint.z, this);
				}
			}
		}

		// 2. Transitive BFS propagation of groundedLevel & supportNormals
		int maxPossibleLevel = activeBodies.size() + 1;
		for (int lvl = 1; lvl <= maxPossibleLevel; lvl++) {
			boolean changed = false;
			for (int c = 0; c < contactCount; c++) {
				MemberContact mc = memberContacts.get(c);
				if (mc.bB == null) {
					continue;
				}
				if (mc.bB.groundedLevel == lvl
						&& hasAlignedSupportNormal(mc.bB, mc.unitNormal.x, mc.unitNormal.y, mc.unitNormal.z)) {
					if (mc.bA.groundedLevel < 0 || mc.bA.groundedLevel > lvl + 1) {
						mc.bA.groundedLevel = lvl + 1;
						changed = true;
					}
					if (mc.bA.groundedLevel == lvl + 1) {
						addUniqueSupportNormal(mc.bA, mc.unitNormal.x, mc.unitNormal.y, mc.unitNormal.z, this);
					}
				}
				if (mc.bA.groundedLevel == lvl
						&& hasAlignedSupportNormal(mc.bA, -mc.unitNormal.x, -mc.unitNormal.y, -mc.unitNormal.z)) {
					if (mc.bB.groundedLevel < 0 || mc.bB.groundedLevel > lvl + 1) {
						mc.bB.groundedLevel = lvl + 1;
						changed = true;
					}
					if (mc.bB.groundedLevel == lvl + 1) {
						addUniqueSupportNormal(mc.bB, -mc.unitNormal.x, -mc.unitNormal.y, -mc.unitNormal.z, this);
					}
				}
			}
			if (!changed) {
				break;
			}
		}

		// 3. Orient dynamic contacts so higher rank (upper/ungrounded) is bA and lower rank is bB,
		// then add ObjectCollision for dynamic solid pairs (preserving previous collision ordering)
		for (int c = 0; c < contactCount; c++) {
			MemberContact mc = memberContacts.get(c);
			if (mc.bB != null) {
				int rA = levelRank(mc.bA.groundedLevel);
				int rB = levelRank(mc.bB.groundedLevel);
				boolean shouldFlip = (rA < rB) || (rA == rB && mc.bA.asm == null && mc.bB.asm != null);
				if (shouldFlip) {
					flipMemberContact(mc);
				}
				addObjectCollisionForPair(mc.member, mc.memberPos, mc.memberRot,
						mc.object2, mc.position2, mc.rotation2, mc.overlapPoint, mc.overlapVector);
			}
		}

		// 4. Group contacts per bA into ContactManifolds
		for (int c = 0; c < contactCount; c++) {
			MemberContact seed = memberContacts.get(c);
			if (seed.grouped) {
				continue;
			}
			ContactManifold m = obtainManifold();
			m.bA = seed.bA;
			m.bB = seed.bB;
			m.primary = seed;
			m.members.add(seed);
			seed.grouped = true;

			if (seed.bA.asm != null) {
				for (int c2 = c + 1; c2 < contactCount; c2++) {
					MemberContact other = memberContacts.get(c2);
					if (other.grouped || other.bA != seed.bA) {
						continue;
					}
					if (seed.unitNormal.dot(other.unitNormal) > 0.99f) {
						boolean sameSupport = (seed.root2 == other.root2);
						if (!sameSupport && !seed.root2.physical && !other.root2.physical) {
							WWVector v1 = seed.root2.getVelocity();
							WWVector v2 = other.root2.getVelocity();
							if (Math.abs(v1.x - v2.x) < 1e-3f && Math.abs(v1.y - v2.y) < 1e-3f && Math.abs(v1.z - v2.z) < 1e-3f) {
								sameSupport = true;
							}
						}
						if (sameSupport) {
							m.members.add(other);
							other.grouped = true;
						}
					}
				}
			}

			measureAndCacheManifoldPatch(m, worldTime);
			m.bA.ownedManifolds.add(m);
			if (m.bB == null) {
				m.bA.staticManifolds.add(m);
			}
			activeManifolds.add(m);
		}
	}

	/**
	 * Copies body {@code b}'s current Stage 3/4 pose, COM, velocity, angular velocity, and net
	 * forces into {@link NeonPhysicsThread}'s working scratch vectors.
	 *
	 * @param b source body state
	 */
	private void loadBodyToScratch(BodyState b) {
		b.pos.copyInto(position);
		b.rot.copyInto(rotation);
		b.origPos.copyInto(originalPosition);
		b.origRot.copyInto(originalRotation);
		b.origCom.copyInto(originalCom1);
		b.comOffset.copyInto(comOffset1);
		b.com.copyInto(com1);
		b.vel.copyInto(velocity);
		b.angVel.copyInto(angularVelocity);
		b.totalForce.copyInto(totalForce);
		b.totalTorque.copyInto(totalTorque);
	}

	/**
	 * Writes the working scratch velocity, angular velocity, total force, and total torque back
	 * into {@code b}.
	 *
	 * @param b destination body state
	 */
	private void storeScratchToBody(BodyState b) {
		velocity.copyInto(b.vel);
		angularVelocity.copyInto(b.angVel);
		totalForce.copyInto(b.totalForce);
		totalTorque.copyInto(b.totalTorque);
	}

	/**
	 * Probes and caches the contact geometry, tangent frame {@code (t1, t2)}, support-patch bounds
	 * (via two-depth Richardson extrapolation on both bodies), PGS vertex coordinates, material
	 * coefficients, Stage 3 local anchors, and {@link FlatBrace} records for {@code m}.
	 *
	 * @param m         contact manifold to measure and populate
	 * @param worldTime simulation timestamp in milliseconds
	 */
	private void measureAndCacheManifoldPatch(ContactManifold m, long worldTime) {
		BodyState bA = m.bA;
		loadBodyToScratch(bA);

		int gSize = m.members.size();
		if (gSize == 1 && bA.asm == null) {
			MemberContact mc = m.primary;
			WWObject object = mc.member;
			WWObject object2 = mc.object2;
			GluedAssembly asm2 = mc.asm2;
			WWObject root2 = mc.root2;

			mc.overlapPoint.copyInto(overlapPoint);
			mc.overlapVector.copyInto(overlapVector);
			mc.unitNormal.copyInto(unitOverlapVector);
			mc.position2.copyInto(position2);
			mc.originalPosition2.copyInto(originalPosition2);
			mc.rotation2.copyInto(rotation2);
			mc.root2Pos.copyInto(root2Pos);
			mc.root2Rot.copyInto(root2Rot);

			m.unitNormal.set(unitOverlapVector);
			m.overlapLen = overlapVector.length();
			m.deepestOverlapPoint.set(overlapPoint);
			m.restingContact = mc.restingContact;

			float rawForceIntoSurface = totalForce.dot(unitOverlapVector);
			normalForceComponent.set(unitOverlapVector).scale(rawForceIntoSurface);
			tangentialForce.set(totalForce).subtract(normalForceComponent);

			r1.set(overlapPoint).subtract(originalCom1);
			object2.getCenterOfMass(localCom2);
			if (!localCom2.isZero()) {
				compTempVecA.set(localCom2);
				rotation2.rotateVector(compTempVecA);
				originalCom2.set(originalPosition2).add(compTempVecA);
			} else {
				originalCom2.set(originalPosition2);
			}
			boolean hasComOffset2;
			if (asm2 != null) {
				hasComOffset2 = !asm2.compoundLocalCom.isZero();
				if (hasComOffset2) {
					comOffset2.set(asm2.compoundLocalCom);
					root2Rot.rotateVector(comOffset2);
					com2.set(root2Pos).add(comOffset2);
				} else {
					comOffset2.zero();
					com2.set(root2Pos);
				}
			} else {
				hasComOffset2 = !localCom2.isZero();
				if (hasComOffset2) {
					comOffset2.set(localCom2);
					rotation2.rotateVector(comOffset2);
					com2.set(position2).add(comOffset2);
				} else {
					comOffset2.zero();
					com2.set(position2);
				}
			}

			float dOv = r1.dot(unitOverlapVector);
			boolean internalContact = (dOv < -0.0001f);
			float dRay = internalContact ? -1.0f : mc.cachedRayDepth;
			float maxDist1 = object.extent * 1.05f + comOffset1.length();
			if (!internalContact && dRay < 0.0f) {
				dRay = findSurfaceDistance(object, originalPosition, originalCom1, originalRotation, worldTime, unitOverlapVector, maxDist1);
			}
			float dMax = internalContact ? dOv : Math.max(dOv, Math.max(dRay, 0.0f));
			float overlapLen = m.overlapLen;
			float dSurface = dOv - overlapLen;

			float faceNormalDot;
			if (internalContact) {
				faceNormal.set(unitOverlapVector);
				faceNormalDot = 1.0f;
			} else if (dRay > 0.0f) {
				float normalEps = Math.max(0.0015f, 0.002f * dRay);
				probePoint.set(
						originalCom1.x + unitOverlapVector.x * Math.max(0.0f, dRay - normalEps),
						originalCom1.y + unitOverlapVector.y * Math.max(0.0f, dRay - normalEps),
						originalCom1.z + unitOverlapVector.z * Math.max(0.0f, dRay - normalEps)
				);
				object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
				if (!probePen.isZero()) {
					faceNormal.set(probePen).normalize().negate();
				} else {
					faceNormal.set(unitOverlapVector);
				}
				faceNormalDot = faceNormal.dot(unitOverlapVector);
			} else {
				float refDepth = Math.max(dOv, 0.1f);
				float normalEps = Math.max(0.0015f, Math.min(0.005f, 0.004f * refDepth));
				float latX = r1.x - dOv * unitOverlapVector.x;
				float latY = r1.y - dOv * unitOverlapVector.y;
				float latZ = r1.z - dOv * unitOverlapVector.z;
				float[] fracs = {0.0f, 0.005f, 0.02f, -0.005f};
				float bestDot = -2.0f;
				boolean foundFace = false;
				for (int s = 0; s < 2 && !foundFace; s++) {
					float eps = normalEps * (s == 0 ? 1.0f : 2.5f);
					for (int f = 0; f < fracs.length; f++) {
						float frac = fracs[f];
						probePoint.set(
								overlapPoint.x - latX * frac - unitOverlapVector.x * eps,
								overlapPoint.y - latY * frac - unitOverlapVector.y * eps,
								overlapPoint.z - latZ * frac - unitOverlapVector.z * eps
						);
						object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							faceSampleBest.set(probePen).normalize().negate();
							float dot = faceSampleBest.dot(unitOverlapVector);
							if (!foundFace || dot > bestDot) {
								bestDot = dot;
								faceNormal.set(faceSampleBest);
								foundFace = true;
							}
							if (dot >= 0.95f) {
								break;
							}
						}
					}
				}
				if (foundFace) {
					faceNormalDot = bestDot;
				} else {
					faceNormal.set(unitOverlapVector);
					faceNormalDot = 0.0f;
				}
			}

			boolean centerRayNearContact;
			float centerCheckDepth;
			if (internalContact) {
				centerRayNearContact = false;
				centerCheckDepth = dOv;
			} else if (dRay > 0.0f) {
				centerRayNearContact = dRay >= dMax - 0.015f * Math.max(dMax, 0.01f) || dRay >= dSurface;
				centerCheckDepth = dRay;
			} else {
				float dFace = r1.dot(faceNormal);
				float dCenterAlongN = (faceNormalDot > 0.5f && dFace > 0.0f) ? (dFace / faceNormalDot) : -1.0f;
				centerRayNearContact = dCenterAlongN > 0.0f && (dCenterAlongN >= dMax - 0.015f * Math.max(dMax, 0.01f) || dCenterAlongN >= dSurface);
				centerCheckDepth = (dCenterAlongN > 0.0f) ? dCenterAlongN : dOv;
			}
			boolean centerRayHitsObj2 = false;
			if (centerRayNearContact) {
				float skin2 = mc.restingContact
						? Math.min(0.005f, 0.02f * object.extent)
						: Math.min(0.002f, 0.01f * Math.max(dMax, 0.01f));
				probePoint.set(
						originalCom1.x + unitOverlapVector.x * centerCheckDepth,
						originalCom1.y + unitOverlapVector.y * centerCheckDepth,
						originalCom1.z + unitOverlapVector.z * centerCheckDepth
				);
				object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
				if (!probePen.isZero()) {
					centerRayHitsObj2 = true;
				} else {
					probePoint.set(
							originalCom1.x + unitOverlapVector.x * (centerCheckDepth + skin2),
							originalCom1.y + unitOverlapVector.y * (centerCheckDepth + skin2),
							originalCom1.z + unitOverlapVector.z * (centerCheckDepth + skin2)
					);
					object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
					if (!probePen.isZero()) {
						centerRayHitsObj2 = true;
					}
				}
			}
			boolean centerRayInContact = centerRayNearContact && centerRayHitsObj2;

			boolean basisAlignedToPreferredAxis = false;
			if (!internalContact) {
				probeTemp.set(unitOverlapVector);
				originalRotation.antirotateVector(probeTemp);
				if (object.getPreferredContactTangentAxis(probeTemp, probePen)) {
					originalRotation.rotateVector(probePen);
					buildTangentBasis(unitOverlapVector, probePen, t1, t2);
					basisAlignedToPreferredAxis = true;
				}
			}
			if (!basisAlignedToPreferredAxis) {
				if (tangentialForce.length() > 0.0001f) {
					buildTangentBasis(unitOverlapVector, tangentialForce, t1, t2);
				} else {
					getWorldVelocityAt(object2, overlapPoint, worldTime, obj2WorldVel);
					relativeVelocity.set(velocity).subtract(obj2WorldVel);
					float relVelDot = relativeVelocity.dot(unitOverlapVector);
					vTangential.set(
							relativeVelocity.x - relVelDot * unitOverlapVector.x,
							relativeVelocity.y - relVelDot * unitOverlapVector.y,
							relativeVelocity.z - relVelDot * unitOverlapVector.z
					);
					if (vTangential.length() > 0.0001f) {
						buildTangentBasis(unitOverlapVector, vTangential, t1, t2);
					} else if (faceNormalDot > 0.5f && faceNormalDot < 0.999999f) {
						buildTangentBasis(unitOverlapVector, faceNormal, t1, t2);
					} else {
						spinTangentHint.set(angularVelocity).cross(unitOverlapVector);
						if (spinTangentHint.length() > 0.01f) {
							buildTangentBasis(unitOverlapVector, spinTangentHint, t1, t2);
						} else if (!centerRayInContact && faceNormalDot > 0.99f
								&& findObject2EdgeNormalHint(object2, originalPosition2, originalCom2, rotation2, worldTime,
										overlapPoint, originalCom1, unitOverlapVector, overlapLen, edgeNormalHint)) {
							buildTangentBasis(unitOverlapVector, edgeNormalHint, t1, t2);
						} else {
							buildTangentBasis(unitOverlapVector, r1, t1, t2);
						}
					}
				}
			}

			float s1Min = 0.0f, s1Max = 0.0f, s2Min = 0.0f, s2Max = 0.0f;
			boolean enteredCenteredFlatSupport = false;
			if (centerRayNearContact && faceNormalDot > 0.99f) {
				float faceDepth;
				if (dRay > 0.0f) {
					faceDepth = (faceNormalDot > 0.9999f)
							? dRay
							: findSurfaceDistance(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, maxDist1);
					if (faceDepth <= 0.0f) {
						faceDepth = dRay;
					}
				} else {
					faceDepth = r1.dot(faceNormal);
				}
				buildTangentBasis(faceNormal, t1, faceT1, faceT2);
				float maxTan1 = object.extent + comOffset1.length();
				float s1Pos, s1Neg, s2Pos, s2Neg;
				if (dRay > 0.0f) {
					s1Pos = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
					faceT1.negate();
					s1Neg = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
					s2Pos = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
					faceT2.negate();
					s2Neg = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
				} else {
					s1Pos = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
					faceT1.negate();
					s1Neg = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
					s2Pos = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
					faceT2.negate();
					s2Neg = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
				}

				obj2Anchor.set(
						originalCom1.x + unitOverlapVector.x * centerCheckDepth,
						originalCom1.y + unitOverlapVector.y * centerCheckDepth,
						originalCom1.z + unitOverlapVector.z * centerCheckDepth
				);
				if (centerRayHitsObj2) {
					float o2S1Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t1, s1Pos);
					faceT1.set(t1).negate();
					float o2S1Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT1, s1Neg);
					float o2S2Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t2, s2Pos);
					faceT2.set(t2).negate();
					float o2S2Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT2, s2Neg);

					s1Min = -Math.min(s1Neg, o2S1Neg);
					s1Max = Math.min(s1Pos, o2S1Pos);
					s2Min = -Math.min(s2Neg, o2S2Neg);
					s2Max = Math.min(s2Pos, o2S2Pos);
					if (dRay > 0.0f || (s1Min < -0.001f && s1Max > 0.001f && s2Min < -0.001f && s2Max > 0.001f)) {
						enteredCenteredFlatSupport = true;
					}
				} else if (s1Pos > 0.001f && s1Neg > 0.001f && s2Pos > 0.001f && s2Neg > 0.001f) {
					float o2S1Pos = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, mc.restingContact, t1, s1Pos);
					faceT1.set(t1).negate();
					float o2S1Neg = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, mc.restingContact, faceT1, s1Neg);
					float o2S2Pos = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, mc.restingContact, t2, s2Pos);
					faceT2.set(t2).negate();
					float o2S2Neg = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, mc.restingContact, faceT2, s2Neg);
					if (o2S1Pos > 0.001f && o2S1Neg > 0.001f && o2S2Pos > 0.001f && o2S2Neg > 0.001f
							&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, t1, Math.min(s1Pos, o2S1Pos))
							&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, faceT1.set(t1).negate(), Math.min(s1Neg, o2S1Neg))
							&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, t2, Math.min(s2Pos, o2S2Pos))
							&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, faceT2.set(t2).negate(), Math.min(s2Neg, o2S2Neg))) {
						s1Min = -Math.min(s1Neg, o2S1Neg);
						s1Max = Math.min(s1Pos, o2S1Pos);
						s2Min = -Math.min(s2Neg, o2S2Neg);
						s2Max = Math.min(s2Pos, o2S2Pos);
						enteredCenteredFlatSupport = true;
					}
				}
			}
			if (!enteredCenteredFlatSupport) {
				if (internalContact) {
					s1Min = r1.dot(t1);
					s1Max = s1Min;
					s2Min = r1.dot(t2);
					s2Max = s2Min;
				} else {
					if (overlapLen > 0.00005f) {
						float cx = originalCom2.x - originalCom1.x;
						float cy = originalCom2.y - originalCom1.y;
						float cz = originalCom2.z - originalCom1.z;
						float cDotN = cx * unitOverlapVector.x + cy * unitOverlapVector.y + cz * unitOverlapVector.z;
						faceT1.set(
								cx - cDotN * unitOverlapVector.x,
								cy - cDotN * unitOverlapVector.y,
								cz - cDotN * unitOverlapVector.z
						);
						if (faceT1.length() > 0.001f) {
							faceT1.normalize();
							faceT2.set(unitOverlapVector).cross(faceT1).normalize();
							float rPerpSym = r1.dot(faceT2);
							if (Math.abs(rPerpSym) > 0.01f) {
								float skinMirror = mc.restingContact ? Math.min(0.005f, 0.02f * object.extent) : 0.0f;
								float penThresh = mc.restingContact ? 0.00005f : 0.98f * overlapLen;
								probePoint.set(
										overlapPoint.x - 2.0f * rPerpSym * faceT2.x + unitOverlapVector.x * skinMirror,
										overlapPoint.y - 2.0f * rPerpSym * faceT2.y + unitOverlapVector.y * skinMirror,
										overlapPoint.z - 2.0f * rPerpSym * faceT2.z + unitOverlapVector.z * skinMirror
								);
								object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
								if (probePen.length() >= penThresh) {
									probePoint.set(
											overlapPoint.x - 2.0f * rPerpSym * faceT2.x - unitOverlapVector.x * 0.002f,
											overlapPoint.y - 2.0f * rPerpSym * faceT2.y - unitOverlapVector.y * 0.002f,
											overlapPoint.z - 2.0f * rPerpSym * faceT2.z - unitOverlapVector.z * 0.002f
									);
									object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
									if (!probePen.isZero()) {
										t1.set(faceT1);
										t2.set(faceT2);
									}
								}
							}
						}
					}

					float s1Ov = r1.dot(t1);
					float s2Ov = r1.dot(t2);
					float maxProbe = (object.extent + comOffset1.length()) * 2.0f;
					float e1Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, t1, maxProbe, true);
					faceT1.set(t1).negate();
					float e1Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, faceT1, maxProbe, true);
					float e2Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, t2, maxProbe, true);
					faceT2.set(t2).negate();
					float e2Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, faceT2, maxProbe, true);

					float o2E1Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, t1, e1Pos);
					faceT1.set(t1).negate();
					float o2E1Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, faceT1, e1Neg);
					float o2E2Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, t2, e2Pos);
					faceT2.set(t2).negate();
					float o2E2Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, faceT2, e2Neg);

					s1Min = s1Ov - Math.min(e1Neg, o2E1Neg);
					s1Max = s1Ov + Math.min(e1Pos, o2E1Pos);
					s2Min = s2Ov - Math.min(e2Neg, o2E2Neg);
					s2Max = s2Ov + Math.min(e2Pos, o2E2Pos);

					float s1Mid = 0.5f * (s1Min + s1Max);
					float s2Mid = 0.5f * (s2Min + s2Max);
					float ds1 = s1Mid - s1Ov;
					float ds2 = s2Mid - s2Ov;
					if (Math.abs(ds1) > 0.01f || Math.abs(ds2) > 0.01f) {
						obj2Anchor.set(
								overlapPoint.x + t1.x * ds1 + t2.x * ds2,
								overlapPoint.y + t1.y * ds1 + t2.y * ds2,
								overlapPoint.z + t1.z * ds1 + t2.z * ds2
						);
						float m1Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, t1, maxProbe, true);
						faceT1.set(t1).negate();
						float m1Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, faceT1, maxProbe, true);
						float m2Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, t2, maxProbe, true);
						faceT2.set(t2).negate();
						float m2Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, faceT2, maxProbe, true);

						float mo21Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t1, m1Pos);
						faceT1.set(t1).negate();
						float mo21Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT1, m1Neg);
						float mo22Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t2, m2Pos);
						faceT2.set(t2).negate();
						float mo22Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT2, m2Neg);

						s1Min = Math.min(s1Min, s1Mid - Math.min(m1Neg, mo21Neg));
						s1Max = Math.max(s1Max, s1Mid + Math.min(m1Pos, mo21Pos));
						s2Min = Math.min(s2Min, s2Mid - Math.min(m2Neg, mo22Neg));
						s2Max = Math.max(s2Max, s2Mid + Math.min(m2Pos, mo22Pos));
					}

					if (overlapLen > 0.00005f) {
						float skinMirror = mc.restingContact ? Math.min(0.005f, 0.02f * object.extent) : 0.0f;
						float penThresh = mc.restingContact ? 0.00005f : 0.98f * overlapLen;
						if (Math.abs(s2Ov) > 0.01f && (s2Min > 0.001f || s2Max < -0.001f)) {
							probePoint.set(
									overlapPoint.x - 2.0f * s2Ov * t2.x + unitOverlapVector.x * skinMirror,
									overlapPoint.y - 2.0f * s2Ov * t2.y + unitOverlapVector.y * skinMirror,
									overlapPoint.z - 2.0f * s2Ov * t2.z + unitOverlapVector.z * skinMirror
							);
							object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
							if (probePen.length() >= penThresh) {
								probePoint.set(
										overlapPoint.x - 2.0f * s2Ov * t2.x - unitOverlapVector.x * 0.002f,
										overlapPoint.y - 2.0f * s2Ov * t2.y - unitOverlapVector.y * 0.002f,
										overlapPoint.z - 2.0f * s2Ov * t2.z - unitOverlapVector.z * 0.002f
								);
								object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
								if (!probePen.isZero()) {
									s2Min = Math.min(s2Min, -s2Ov);
									s2Max = Math.max(s2Max, -s2Ov);
								}
							}
						}
						if (Math.abs(s1Ov) > 0.01f && (s1Min > 0.001f || s1Max < -0.001f)) {
							probePoint.set(
									overlapPoint.x - 2.0f * s1Ov * t1.x + unitOverlapVector.x * skinMirror,
									overlapPoint.y - 2.0f * s1Ov * t1.y + unitOverlapVector.y * skinMirror,
									overlapPoint.z - 2.0f * s1Ov * t1.z + unitOverlapVector.z * skinMirror
							);
							object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
							if (probePen.length() >= penThresh) {
								probePoint.set(
										overlapPoint.x - 2.0f * s1Ov * t1.x - unitOverlapVector.x * 0.002f,
										overlapPoint.y - 2.0f * s1Ov * t1.y - unitOverlapVector.y * 0.002f,
										overlapPoint.z - 2.0f * s1Ov * t1.z - unitOverlapVector.z * 0.002f
								);
								object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
								if (!probePen.isZero()) {
									s1Min = Math.min(s1Min, -s1Ov);
									s1Max = Math.max(s1Max, -s1Ov);
								}
							}
						}
					}
				}
			}

			float s1Zero = Math.max(s1Min, Math.min(s1Max, 0.0f));
			float s2Zero = Math.max(s2Min, Math.min(s2Max, 0.0f));
			rAnchor.set(
					unitOverlapVector.x * dMax + t1.x * s1Zero + t2.x * s2Zero,
					unitOverlapVector.y * dMax + t1.y * s1Zero + t2.y * s2Zero,
					unitOverlapVector.z * dMax + t1.z * s1Zero + t2.z * s2Zero
			);
			r2.set(originalCom1).add(rAnchor).subtract(com2);
			if (!object2.physical && asm2 != null && !root2.freedomRotateX && !root2.freedomRotateY) {
				float r2N = r2.dot(unitOverlapVector);
				r2.set(unitOverlapVector).scale(r2N);
			}

			boolean pitchRollLocked = !object.freedomRotateX && !object.freedomRotateY;
			boolean span1 = (s1Max - s1Min) > 0.001f;
			boolean span2 = (s2Max - s2Min) > 0.001f;
			boolean hasFlatSupport = span1 || span2;
			settleNormal.set(faceNormal);
			float settleNormalDot = faceNormalDot;
			boolean allowSettleClamp = !internalContact && (dRay > 0.0f || hasFlatSupport);
			if (!internalContact) {
				probeTemp.set(unitOverlapVector);
				originalRotation.antirotateVector(probeTemp);
				if (object.getRestingPlaneNormal(probeTemp, probePen)) {
					originalRotation.rotateVector(probePen);
					float planeDot = probePen.dot(unitOverlapVector);
					if (planeDot < 0.0f) {
						probePen.negate();
						planeDot = -planeDot;
					}
					if (planeDot > 0.99f) {
						settleNormal.set(probePen);
						settleNormalDot = planeDot;
						allowSettleClamp = true;
					}
				}
			}

			int numPts;
			m.ensurePointCapacity(4);
			if (pitchRollLocked) {
				numPts = 1;
				m.pgsS1[0] = 0.0f; m.pgsS2[0] = 0.0f;
			} else if (!span1 && !span2) {
				numPts = 1;
				m.pgsS1[0] = s1Zero; m.pgsS2[0] = s2Zero;
			} else if (span1 && !span2) {
				numPts = 2;
				m.pgsS1[0] = s1Min; m.pgsS2[0] = s2Zero;
				m.pgsS1[1] = s1Max; m.pgsS2[1] = s2Zero;
			} else if (!span1) {
				numPts = 2;
				m.pgsS1[0] = s1Zero; m.pgsS2[0] = s2Min;
				m.pgsS1[1] = s1Zero; m.pgsS2[1] = s2Max;
			} else {
				numPts = 4;
				m.pgsS1[0] = s1Min; m.pgsS2[0] = s2Min;
				m.pgsS1[1] = s1Max; m.pgsS2[1] = s2Min;
				m.pgsS1[2] = s1Min; m.pgsS2[2] = s2Max;
				m.pgsS1[3] = s1Max; m.pgsS2[3] = s2Max;
			}

			t1.copyInto(m.t1);
			t2.copyInto(m.t2);
			rAnchor.copyInto(m.rAnchor);
			r2.copyInto(m.r2);
			faceNormal.copyInto(m.faceNormal);
			settleNormal.copyInto(m.settleNormal);
			m.settleNormalLocal.set(settleNormal);
			originalRotation.antirotateVector(m.settleNormalLocal);
			m.dMax = dMax;
			m.s1Min = s1Min; m.s1Max = s1Max;
			m.s2Min = s2Min; m.s2Max = s2Max;
			m.s1Zero = s1Zero; m.s2Zero = s2Zero;
			m.faceNormalDot = faceNormalDot;
			m.settleNormalDot = settleNormalDot;
			m.allowSettleClamp = allowSettleClamp;
			m.enteredCenteredFlatSupport = enteredCenteredFlatSupport;
			m.internalContact = internalContact;
			m.pitchRollLocked = pitchRollLocked;
			m.hasFlatSupport = hasFlatSupport;
			m.numPts = numPts;
			m.kineticFriction = FastMath.min(object.getKineticFriction(), object2.getKineticFriction());
			m.staticFriction = FastMath.min(object.getStaticFriction(), object2.getStaticFriction());
			m.restitution = computeRestitution(object.elasticity, object2.elasticity);
			m.multiMemberStage3 = false;

			// Record Stage 3 anchor in COM-local frames
			m.rAComLocal.set(rAnchor);
			bA.origRot.antirotateVector(m.rAComLocal);
			sepPA.set(bA.origCom).add(rAnchor);
			m.pBInit.set(
					sepPA.x - m.overlapLen * m.unitNormal.x,
					sepPA.y - m.overlapLen * m.unitNormal.y,
					sepPA.z - m.overlapLen * m.unitNormal.z
			);
			if (m.bB != null) {
				m.rBComLocal.set(m.pBInit).subtract(m.bB.origCom);
				m.bB.origRot.antirotateVector(m.rBComLocal);
			}

			if (enteredCenteredFlatSupport && !internalContact
					&& (m.bB == null || (m.bB.groundedLevel >= 0 && m.bB.groundedLevel < bA.groundedLevel))
					&& hasAlignedSupportNormal(bA, m.unitNormal.x, m.unitNormal.y, m.unitNormal.z)) {
				FlatBrace fb = obtainFlatBrace();
				fb.normal.set(m.unitNormal);
				fb.anchor.set(bA.origCom).add(m.unitNormal.x * dMax, m.unitNormal.y * dMax, m.unitNormal.z * dMax);
				fb.t1.set(t1);
				fb.t2.set(t2);
				fb.s1Min = s1Min;
				fb.s1Max = s1Max;
				fb.s2Min = s2Min;
				fb.s2Max = s2Max;
				bA.flatBraces.add(fb);
			}
		} else {
			// Compound group (1 or more MemberContacts)
			WWObject root = bA.root;
			MemberContact primary = m.primary;
			WWObject root2 = primary.root2;
			GluedAssembly asm2 = primary.asm2;

			if (gSize == 1) {
				unitOverlapVector.set(primary.unitNormal);
			} else {
				unitOverlapVector.zero();
				for (int g = 0; g < gSize; g++) {
					unitOverlapVector.add(m.members.get(g).unitNormal);
				}
				unitOverlapVector.normalize();
			}
			m.unitNormal.set(unitOverlapVector);

			float rawForceIntoSurface = totalForce.dot(unitOverlapVector);
			normalForceComponent.set(unitOverlapVector).scale(rawForceIntoSurface);
			tangentialForce.set(totalForce).subtract(normalForceComponent);

			r1.set(primary.overlapPoint).subtract(originalCom1);
			if (tangentialForce.length() > 0.0001f) {
				buildTangentBasis(unitOverlapVector, tangentialForce, t1, t2);
			} else {
				getWorldVelocityAt(primary.object2, primary.overlapPoint, worldTime, obj2WorldVel);
				relativeVelocity.set(velocity).subtract(obj2WorldVel);
				float relVelDot = relativeVelocity.dot(unitOverlapVector);
				vTangential.set(
						relativeVelocity.x - relVelDot * unitOverlapVector.x,
						relativeVelocity.y - relVelDot * unitOverlapVector.y,
						relativeVelocity.z - relVelDot * unitOverlapVector.z
				);
				if (vTangential.length() > 0.0001f) {
					buildTangentBasis(unitOverlapVector, vTangential, t1, t2);
				} else {
					spinTangentHint.set(angularVelocity).cross(unitOverlapVector);
					if (spinTangentHint.length() > 0.01f) {
						buildTangentBasis(unitOverlapVector, spinTangentHint, t1, t2);
					} else {
						buildTangentBasis(unitOverlapVector, r1, t1, t2);
					}
				}
			}

			boolean pitchRollLocked = !root.freedomRotateX && !root.freedomRotateY;
			int numPts = 0;
			float dMaxSum = 0.0f;
			float kineticFrictionSum = 0.0f;
			float staticFrictionSum = 0.0f;
			float maxRestitution = 0.0f;
			float settleNormalDot = 0.0f;
			boolean allowSettleClamp = false;
			settleNormal.set(unitOverlapVector);
			float physS1Min = Float.MAX_VALUE;
			float physS1Max = -Float.MAX_VALUE;
			float physS2Min = Float.MAX_VALUE;
			float physS2Max = -Float.MAX_VALUE;
			boolean hasPhysPatch = false;
			float maxOv = 0.0f;
			float minNonRestOv = Float.MAX_VALUE;
			boolean allResting = true;

			for (int g = 0; g < gSize; g++) {
				MemberContact mc = m.members.get(g);
				float ovL = mc.overlapVector.length();
				if (!mc.restingContact) {
					allResting = false;
					if (ovL > maxOv) {
						maxOv = ovL;
						m.deepestOverlapPoint.set(mc.overlapPoint);
					}
					if (ovL < minNonRestOv) {
						minNonRestOv = ovL;
					}
				}
				float mFaceDot = measureMemberSupportPatch(mc, worldTime, patchBounds);
				float mS1Min = patchBounds[0];
				float mS1Max = patchBounds[1];
				float mS2Min = patchBounds[2];
				float mS2Max = patchBounds[3];

				compTempVecA.set(mc.overlapPoint).subtract(originalCom1);
				dMaxSum += compTempVecA.dot(unitOverlapVector);

				kineticFrictionSum += FastMath.min(mc.member.getKineticFriction(), mc.object2.getKineticFriction());
				staticFrictionSum += FastMath.min(mc.member.getStaticFriction(), mc.object2.getStaticFriction());
				float rest = computeRestitution(mc.member.elasticity, mc.object2.elasticity);
				if (rest > maxRestitution) {
					maxRestitution = rest;
				}
				if (mc.member.physical) {
					if (mS1Min < physS1Min) physS1Min = mS1Min;
					if (mS1Max > physS1Max) physS1Max = mS1Max;
					if (mS2Min < physS2Min) physS2Min = mS2Min;
					if (mS2Max > physS2Max) physS2Max = mS2Max;
					hasPhysPatch = true;
				}
				boolean mSpan1 = (mS1Max - mS1Min) > 0.001f;
				boolean mSpan2 = (mS2Max - mS2Min) > 0.001f;
				if ((mSpan1 || mSpan2) && mFaceDot > settleNormalDot) {
					settleNormalDot = mFaceDot;
					settleNormal.set(memberFaceNormal);
					allowSettleClamp = true;
				}
				if (!pitchRollLocked) {
					float mS1Mid = Math.max(mS1Min, Math.min(mS1Max, 0.0f));
					float mS2Mid = Math.max(mS2Min, Math.min(mS2Max, 0.0f));
					if (!mSpan1 && !mSpan2) {
						ensurePgsCapacity(numPts + 1);
						pgsS1[numPts] = mS1Mid; pgsS2[numPts] = mS2Mid; numPts++;
					} else if (mSpan1 && !mSpan2) {
						ensurePgsCapacity(numPts + 2);
						pgsS1[numPts] = mS1Min; pgsS2[numPts] = mS2Mid; numPts++;
						pgsS1[numPts] = mS1Max; pgsS2[numPts] = mS2Mid; numPts++;
					} else if (!mSpan1) {
						ensurePgsCapacity(numPts + 2);
						pgsS1[numPts] = mS1Mid; pgsS2[numPts] = mS2Min; numPts++;
						pgsS1[numPts] = mS1Mid; pgsS2[numPts] = mS2Max; numPts++;
					} else {
						ensurePgsCapacity(numPts + 4);
						pgsS1[numPts] = mS1Min; pgsS2[numPts] = mS2Min; numPts++;
						pgsS1[numPts] = mS1Max; pgsS2[numPts] = mS2Min; numPts++;
						pgsS1[numPts] = mS1Min; pgsS2[numPts] = mS2Max; numPts++;
						pgsS1[numPts] = mS1Max; pgsS2[numPts] = mS2Max; numPts++;
					}
				}
			}

			m.restingContact = allResting;
			m.overlapLen = allResting ? primary.overlapVector.length() : maxOv;
			if (allResting) {
				primary.overlapPoint.copyInto(m.deepestOverlapPoint);
			}

			float dMax = dMaxSum / gSize;
			m.dMax = dMax;
			m.kineticFriction = kineticFrictionSum / gSize;
			m.staticFriction = staticFrictionSum / gSize;
			m.restitution = maxRestitution;

			boolean hasHullAnchor = (numPts > 0);
			float r2S1 = 0.0f, r2S2 = 0.0f;
			if (hasHullAnchor) {
				closestPointOnConvexHullToOrigin(numPts, patchBounds);
				r2S1 = patchBounds[0];
				r2S2 = patchBounds[1];
			}
			if (pitchRollLocked || numPts == 0) {
				ensurePgsCapacity(1);
				numPts = 1;
				pgsS1[0] = 0.0f;
				pgsS2[0] = 0.0f;
			}
			m.ensurePointCapacity(numPts);
			for (int k = 0; k < numPts; k++) {
				m.pgsS1[k] = pgsS1[k];
				m.pgsS2[k] = pgsS2[k];
			}
			m.numPts = numPts;
			m.hasHullAnchor = hasHullAnchor;
			m.r2S1 = r2S1;
			m.r2S2 = r2S2;
			m.hasPhysPatch = hasPhysPatch;
			m.physS1Min = physS1Min;
			m.physS1Max = physS1Max;
			m.physS2Min = physS2Min;
			m.physS2Max = physS2Max;

			float s1Zero = (pitchRollLocked || !hasHullAnchor) ? 0.0f : r2S1;
			float s2Zero = (pitchRollLocked || !hasHullAnchor) ? 0.0f : r2S2;
			m.s1Zero = s1Zero;
			m.s2Zero = s2Zero;
			rAnchor.set(
					unitOverlapVector.x * dMax + t1.x * s1Zero + t2.x * s2Zero,
					unitOverlapVector.y * dMax + t1.y * s1Zero + t2.y * s2Zero,
					unitOverlapVector.z * dMax + t1.z * s1Zero + t2.z * s2Zero
			);

			boolean hasComOffset2;
			if (asm2 != null) {
				hasComOffset2 = !asm2.compoundLocalCom.isZero();
				if (hasComOffset2) {
					comOffset2.set(asm2.compoundLocalCom);
					primary.root2Rot.rotateVector(comOffset2);
					com2.set(primary.root2Pos).add(comOffset2);
				} else {
					comOffset2.zero();
					com2.set(primary.root2Pos);
				}
			} else {
				root2.getCenterOfMass(localCom2);
				hasComOffset2 = !localCom2.isZero();
				if (hasComOffset2) {
					comOffset2.set(localCom2);
					primary.root2Rot.rotateVector(comOffset2);
					com2.set(primary.root2Pos).add(comOffset2);
				} else {
					comOffset2.zero();
					com2.set(primary.root2Pos);
				}
			}
			if (hasHullAnchor) {
				r2.set(
						originalCom1.x + unitOverlapVector.x * dMax + t1.x * r2S1 + t2.x * r2S2 - com2.x,
						originalCom1.y + unitOverlapVector.y * dMax + t1.y * r2S1 + t2.y * r2S2 - com2.y,
						originalCom1.z + unitOverlapVector.z * dMax + t1.z * r2S1 + t2.z * r2S2 - com2.z
				);
			} else {
				float avgPtX = 0.0f, avgPtY = 0.0f, avgPtZ = 0.0f;
				for (int g = 0; g < gSize; g++) {
					WWVector op = m.members.get(g).overlapPoint;
					avgPtX += op.x; avgPtY += op.y; avgPtZ += op.z;
				}
				r2.set(avgPtX / gSize - com2.x, avgPtY / gSize - com2.y, avgPtZ / gSize - com2.z);
			}

			float hullS1Min = Float.MAX_VALUE, hullS1Max = -Float.MAX_VALUE;
			float hullS2Min = Float.MAX_VALUE, hullS2Max = -Float.MAX_VALUE;
			for (int k = 0; k < numPts; k++) {
				if (pgsS1[k] < hullS1Min) hullS1Min = pgsS1[k];
				if (pgsS1[k] > hullS1Max) hullS1Max = pgsS1[k];
				if (pgsS2[k] < hullS2Min) hullS2Min = pgsS2[k];
				if (pgsS2[k] > hullS2Max) hullS2Max = pgsS2[k];
			}
			m.s1Min = hullS1Min;
			m.s1Max = hullS1Max;
			m.s2Min = hullS2Min;
			m.s2Max = hullS2Max;
			boolean centeredHull = hasHullAnchor && Math.abs(r2S1) < 1e-4f && Math.abs(r2S2) < 1e-4f
					&& (hullS1Max - hullS1Min > 0.002f) && (hullS2Max - hullS2Min > 0.002f);

			t1.copyInto(m.t1);
			t2.copyInto(m.t2);
			rAnchor.copyInto(m.rAnchor);
			r2.copyInto(m.r2);
			settleNormal.copyInto(m.settleNormal);
			m.settleNormalLocal.set(settleNormal);
			originalRotation.antirotateVector(m.settleNormalLocal);
			m.settleNormalDot = settleNormalDot;
			m.allowSettleClamp = allowSettleClamp;
			m.enteredCenteredFlatSupport = centeredHull;
			m.internalContact = false;
			m.pitchRollLocked = pitchRollLocked;
			m.hasFlatSupport = (hullS1Max - hullS1Min > 0.001f) || (hullS2Max - hullS2Min > 0.001f);
			m.multiMemberStage3 = !allResting && gSize > 1 && (!centeredHull || (maxOv - minNonRestOv > 0.002f));

			m.rAComLocal.set(rAnchor);
			bA.origRot.antirotateVector(m.rAComLocal);
			sepPA.set(bA.origCom).add(rAnchor);
			m.pBInit.set(
					sepPA.x - m.overlapLen * m.unitNormal.x,
					sepPA.y - m.overlapLen * m.unitNormal.y,
					sepPA.z - m.overlapLen * m.unitNormal.z
			);
			if (m.bB != null) {
				m.rBComLocal.set(m.pBInit).subtract(m.bB.origCom);
				m.bB.origRot.antirotateVector(m.rBComLocal);
			}

			if (centeredHull
					&& (m.bB == null || (m.bB.groundedLevel >= 0 && m.bB.groundedLevel < bA.groundedLevel))
					&& hasAlignedSupportNormal(bA, m.unitNormal.x, m.unitNormal.y, m.unitNormal.z)) {
				FlatBrace fb = obtainFlatBrace();
				fb.normal.set(m.unitNormal);
				fb.anchor.set(bA.origCom).add(m.unitNormal.x * dMax, m.unitNormal.y * dMax, m.unitNormal.z * dMax);
				fb.t1.set(t1);
				fb.t2.set(t2);
				fb.s1Min = hullS1Min;
				fb.s1Max = hullS1Max;
				fb.s2Min = hullS2Min;
				fb.s2Max = hullS2Max;
				bA.flatBraces.add(fb);
			}
		}
	}

	/**
	 * Tests whether {@code worldPt} lies within any centered flat-support brace recorded on {@code bB}
	 * aligned with normal {@code n}, transforming each brace from {@code bB}'s original pose to its
	 * current Stage 3 pose. Used to suppress spurious tipping rotation of a supporting body when a
	 * stacked body pushes inside {@code bB}'s own flat floor-support patch.
	 *
	 * @param bB      supporting body state
	 * @param worldPt world-space contact point on {@code bB}
	 * @param n       contact normal pointing from {@code bA} into {@code bB}
	 * @return {@code true} if {@code worldPt} falls within an aligned flat brace on {@code bB}
	 */
	private boolean isPointInsideFlatBrace(BodyState bB, WWVector worldPt, WWVector n) {
		int count = bB.flatBraces.size();
		for (int i = 0; i < count; i++) {
			FlatBrace fb = bB.flatBraces.get(i);
			if (fb.normal.dot(n) <= 0.9f) {
				continue;
			}
			// Transform brace anchor & tangent axes by bB's current Stage 3 displacement/rotation
			sepDelta.set(fb.anchor).subtract(bB.origCom);
			bB.origRot.antirotateVector(sepDelta);
			bB.rot.rotateVector(sepDelta);
			sepDelta.add(bB.com);
			sepDelta.set(worldPt).subtract(sepDelta);

			faceT1.set(fb.t1);
			bB.origRot.antirotateVector(faceT1);
			bB.rot.rotateVector(faceT1);
			faceT2.set(fb.t2);
			bB.origRot.antirotateVector(faceT2);
			bB.rot.rotateVector(faceT2);

			float u = sepDelta.dot(faceT1);
			float v = sepDelta.dot(faceT2);
			if (u >= fb.s1Min - 0.005f && u <= fb.s1Max + 0.005f
					&& v >= fb.s2Min - 0.005f && v <= fb.s2Max + 0.005f) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Performs a single generalized (translational + rotational) Gauss-Seidel positional projection
	 * step for one contact anchor between {@code bA} and {@code bB} (or static world point {@code pBStatic}).
	 * <p>
	 * Computes generalized inverse effective masses {@code w = m^-1 * (transDot + (r x n)^T I^-1 (r x n))},
	 * applies proportional linear and exponential-map angular corrections (clamping flat-face settling
	 * tilts and capping per-step rotation at 0.15 rad), and absorbs any remaining linear penetration
	 * translationally so no overlap persists.
	 *
	 * @param bA               upper/supported body state
	 * @param bB               lower/supporting dynamic body state, or {@code null} for static contacts
	 * @param n                unit contact normal pointing from {@code bA} into {@code bB}
	 * @param rAComLoc         contact anchor on {@code bA} in {@code bA}'s COM-local frame
	 * @param rBComLoc         contact anchor on {@code bB} in {@code bB}'s COM-local frame
	 * @param pBStatic         world-space surface point on static {@code bB} when {@code bB == null}
	 * @param lockRotA         if {@code true}, suppresses angular correction on {@code bA}
	 * @param lockRotB         if {@code true}, suppresses angular correction on {@code bB}
	 * @param allowSettleClamp whether to cap tilting rotation toward {@code settleNLocal}
	 * @param settleDot        alignment {@code settleNormal . n} from manifold setup
	 * @param settleNLocal     {@code settleNormal} in {@code bA}'s local frame
	 * @param forceInfiniteB   if {@code true}, treats {@code bB} as having infinite mass (shock pass)
	 * @param penBias          allowed resting skin bias in meters subtracted from penetration depth
	 */
	private void resolveSingleStage3Contact(BodyState bA, BodyState bB, WWVector n,
	                                        WWVector rAComLoc, WWVector rBComLoc, WWVector pBStatic,
	                                        boolean lockRotA, boolean lockRotB,
	                                        boolean allowSettleClamp, float settleDot, WWVector settleNLocal,
	                                        boolean forceInfiniteB, float penBias) {
		sepPA.set(rAComLoc);
		bA.rot.rotateVector(sepPA);
		sepPA.add(bA.com);

		if (bB != null) {
			sepPB.set(rBComLoc);
			bB.rot.rotateVector(sepPB);
			sepPB.add(bB.com);
		} else {
			pBStatic.copyInto(sepPB);
		}

		float remPen = (sepPA.x - sepPB.x) * n.x + (sepPA.y - sepPB.y) * n.y + (sepPA.z - sepPB.z) * n.z - penBias;
		if (remPen <= 1e-6f) {
			return;
		}

		// Compute generalized inverse normal mass for A
		tempPoint.set(n).negate();
		computeFreeDirectionForBody(tempPoint, bA.root, bA.asm, bA.rot, freeDir1);
		float transDotA = -(freeDir1.dot(n));
		if (transDotA < 1e-3f) {
			transDotA = 0.0f;
			freeDir1.zero();
		}

		float rotTermA = 0.0f;
		if (!lockRotA) {
			sepRA.set(sepPA).subtract(bA.com);
			tempCross.set(sepRA).cross(n);
			applyBodyInverseInertia(tempCross, bA.root, bA.asm, bA.rot, tempInvInertia);
			rotTermA = Math.max(0.0f, tempCross.dot(tempInvInertia));
		}

		float invMassA = bA.invMass;
		float wA = invMassA * (transDotA + rotTermA);

		// Compute generalized inverse normal mass for B
		float transDotB = 0.0f;
		float rotTermB = 0.0f;
		float invMassB = 0.0f;
		float wB = 0.0f;
		if (bB != null && !forceInfiniteB) {
			invMassB = bB.invMass;
			computeFreeDirectionForBody(n, bB.root, bB.asm, bB.rot, freeDir2);
			transDotB = freeDir2.dot(n);
			if (transDotB < 1e-3f) {
				transDotB = 0.0f;
				freeDir2.zero();
			}
			if (!lockRotB && !isPointInsideFlatBrace(bB, sepPB, n)) {
				sepRB.set(sepPB).subtract(bB.com);
				tempCross2.set(sepRB).cross(n);
				applyBodyInverseInertia(tempCross2, bB.root, bB.asm, bB.rot, tempInvInertia2);
				rotTermB = Math.max(0.0f, tempCross2.dot(tempInvInertia2));
			}
			wB = invMassB * (transDotB + rotTermB);
		} else {
			freeDir2.zero();
			tempInvInertia2.zero();
		}

		float wTotal = wA + wB;
		if (wTotal <= 1e-8f) {
			return;
		}

		float lambda = remPen / wTotal;

		// Apply generalized linear + angular step for A
		if (transDotA > 0.0f) {
			float scaleA = lambda * invMassA;
			bA.com.x += scaleA * freeDir1.x;
			bA.com.y += scaleA * freeDir1.y;
			bA.com.z += scaleA * freeDir1.z;
		}
		if (rotTermA > 0.0f) {
			float scaleA = -lambda * invMassA;
			float dRx = scaleA * tempInvInertia.x;
			float dRy = scaleA * tempInvInertia.y;
			float dRz = scaleA * tempInvInertia.z;
			if (allowSettleClamp && settleDot > 0.99f) {
				sepSettleN.set(settleNLocal);
				bA.rot.rotateVector(sepSettleN);
				float curDot = sepSettleN.dot(n);
				if (curDot > 0.99f) {
					restoreAxis.set(sepSettleN).cross(n);
					float sinTilt = restoreAxis.length();
					if (sinTilt > 1e-4f) {
						restoreAxis.scale(1.0f / sinTilt);
						float thetaTilt = (float) Math.acos(Math.min(1.0f, curDot));
						float along = dRx * restoreAxis.x + dRy * restoreAxis.y + dRz * restoreAxis.z;
						float maxAlong = 0.5f * thetaTilt;
						if (along > maxAlong) {
							float excess = along - maxAlong;
							dRx -= excess * restoreAxis.x;
							dRy -= excess * restoreAxis.y;
							dRz -= excess * restoreAxis.z;
						}
					}
				}
			}
			float mag = (float) Math.sqrt(dRx * dRx + dRy * dRy + dRz * dRz);
			if (mag > 0.15f) {
				float c = 0.15f / mag;
				dRx *= c; dRy *= c; dRz *= c;
			}
			applyExactWorldRotation(bA.rot, dRx, dRy, dRz);
		}

		// Apply generalized linear + angular step for B
		if (bB != null && !forceInfiniteB) {
			if (transDotB > 0.0f) {
				float scaleB = lambda * invMassB;
				bB.com.x += scaleB * freeDir2.x;
				bB.com.y += scaleB * freeDir2.y;
				bB.com.z += scaleB * freeDir2.z;
			}
			if (rotTermB > 0.0f) {
				float scaleB = lambda * invMassB;
				float dRx = scaleB * tempInvInertia2.x;
				float dRy = scaleB * tempInvInertia2.y;
				float dRz = scaleB * tempInvInertia2.z;
				float mag = (float) Math.sqrt(dRx * dRx + dRy * dRy + dRz * dRz);
				if (mag > 0.15f) {
					float c = 0.15f / mag;
					dRx *= c; dRy *= c; dRz *= c;
				}
				applyExactWorldRotation(bB.rot, dRx, dRy, dRz);
			}
		}

		// If rotation clamping left any residual penetration, absorb it translationally so no overlap remains
		sepPA.set(rAComLoc);
		bA.rot.rotateVector(sepPA);
		sepPA.add(bA.com);
		if (bB != null) {
			sepPB.set(rBComLoc);
			bB.rot.rotateVector(sepPB);
			sepPB.add(bB.com);
		} else {
			pBStatic.copyInto(sepPB);
		}
		float remPenLin = (sepPA.x - sepPB.x) * n.x + (sepPA.y - sepPB.y) * n.y + (sepPA.z - sepPB.z) * n.z - penBias;
		if (remPenLin > 1e-6f) {
			float wLin = invMassA * transDotA + ((bB != null && !forceInfiniteB) ? invMassB * transDotB : 0.0f);
			if (wLin > 1e-8f) {
				float lambdaLin = remPenLin / wLin;
				if (transDotA > 0.0f) {
					float scaleA = lambdaLin * invMassA;
					bA.com.x += scaleA * freeDir1.x;
					bA.com.y += scaleA * freeDir1.y;
					bA.com.z += scaleA * freeDir1.z;
				}
				if (bB != null && !forceInfiniteB && transDotB > 0.0f) {
					float scaleB = lambdaLin * invMassB;
					bB.com.x += scaleB * freeDir2.x;
					bB.com.y += scaleB * freeDir2.y;
					bB.com.z += scaleB * freeDir2.z;
				}
			}
		}

		// Recompute body origin positions from updated COM + rotation
		if (bA.hasComOffset) {
			compTempVecA.set(bA.localCom);
			bA.rot.rotateVector(compTempVecA);
			bA.pos.set(bA.com).subtract(compTempVecA);
		} else {
			bA.com.copyInto(bA.pos);
		}
		if (bB != null && !forceInfiniteB) {
			if (bB.hasComOffset) {
				compTempVecA.set(bB.localCom);
				bB.rot.rotateVector(compTempVecA);
				bB.pos.set(bB.com).subtract(compTempVecA);
			} else {
				bB.com.copyInto(bB.pos);
			}
		}
	}

	/**
	 * Dispatches Stage 3 generalized positional separation for {@code m}, running either as a single
	 * manifold anchor (for standalone bodies or centered/uniform compound contacts) or iterating over
	 * individual member contacts when a multi-member compound body exhibits non-uniform overlap depths.
	 *
	 * @param m              contact manifold to project
	 * @param forceInfiniteB {@code true} during bottom-to-top shock propagation to treat {@code bB} as immovable
	 */
	private void runStage3Manifold(ContactManifold m, boolean forceInfiniteB) {
		float penBias = m.restingContact ? 0.00015f : 0.0f;
		if (!m.multiMemberStage3) {
			boolean lockRotA = m.pitchRollLocked || m.enteredCenteredFlatSupport;
			boolean lockRotB = (m.bB != null && !m.bB.root.freedomRotateX && !m.bB.root.freedomRotateY);
			resolveSingleStage3Contact(m.bA, m.bB, m.unitNormal, m.rAComLocal, m.rBComLocal, m.pBInit,
					lockRotA, lockRotB, m.allowSettleClamp, m.settleNormalDot, m.settleNormalLocal, forceInfiniteB, penBias);
		} else {
			int gSize = m.members.size();
			boolean lockRotA = m.pitchRollLocked;
			boolean lockRotB = (m.bB != null && !m.bB.root.freedomRotateX && !m.bB.root.freedomRotateY);
			for (int g = 0; g < gSize; g++) {
				MemberContact mc = m.members.get(g);
				float mcBias = mc.restingContact ? 0.00015f : 0.0f;
				float ovL = mc.overlapVector.length();
				if (ovL <= 1e-6f) {
					continue;
				}
				sepPosA.set(mc.overlapPoint).subtract(m.bA.origCom);
				m.bA.origRot.antirotateVector(sepPosA);
				sepPB.set(
						mc.overlapPoint.x - ovL * mc.unitNormal.x,
						mc.overlapPoint.y - ovL * mc.unitNormal.y,
						mc.overlapPoint.z - ovL * mc.unitNormal.z
				);
				if (m.bB != null) {
					sepPosB.set(sepPB).subtract(m.bB.origCom);
					m.bB.origRot.antirotateVector(sepPosB);
				}
				resolveSingleStage3Contact(m.bA, m.bB, mc.unitNormal, sepPosA, sepPosB, sepPB,
						lockRotA, lockRotB, m.allowSettleClamp, m.settleNormalDot, m.settleNormalLocal, forceInfiniteB, mcBias);
			}
		}
	}

	/**
	 * Checks whether body {@code b} already has a Stage 1 static manifold or a previously discovered
	 * Stage 3 extra static manifold with {@code obj2}.
	 *
	 * @param b               body state to inspect
	 * @param obj2            static world object
	 * @param extraCheckLimit number of entries in {@link #stage3ExtraManifolds} to scan
	 * @return {@code true} if a static manifold with {@code obj2} already exists
	 */
	private boolean hasStaticManifoldWith(BodyState b, WWObject obj2, int extraCheckLimit) {
		int sCount = b.staticManifolds.size();
		for (int i = 0; i < sCount; i++) {
			ContactManifold m = b.staticManifolds.get(i);
			for (int g = 0; g < m.members.size(); g++) {
				if (m.members.get(g).object2 == obj2) {
					return true;
				}
			}
		}
		for (int i = 0; i < extraCheckLimit; i++) {
			ContactManifold em = stage3ExtraManifolds.get(i);
			if (em.bA == b && em.extraStaticObj == obj2) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Records a newly discovered Stage 3 static blocking normal on {@code b.extraStaticNormals}
	 * if no nearly identical normal ({@code dot > 0.999}) is already present, ensuring subsequent
	 * {@link #computeFreeDirectionForBody} calls respect the newly contacted wall/floor.
	 *
	 * @param b body state to update
	 * @param n unit contact normal pointing into the static obstacle
	 */
	private void addUniqueExtraStaticNormal(BodyState b, WWVector n) {
		int count = b.extraStaticNormals.size();
		for (int i = 0; i < count; i++) {
			WWVector s = b.extraStaticNormals.get(i);
			if (s.x * n.x + s.y * n.y + s.z * n.z > 0.999f) {
				return;
			}
		}
		WWVector v = obtainVector();
		v.set(n);
		b.extraStaticNormals.add(v);
	}

	/**
	 * Stage 3 of the global pipeline: resolves positional overlaps across all active manifolds via
	 * 8 alternating Gauss-Seidel passes followed by a bottom-to-top shock propagation sweep.
	 * <p>
	 * Afterward, performs up to 2 outer re-detection passes to catch secondary static overlaps
	 * induced by Stage 3 displacement (for example, a wall-backed body pushed into the wall by
	 * another dynamic body) and re-projects until separated.
	 *
	 * @param objects         world object array
	 * @param lastObjectIndex highest valid index in {@code objects}
	 * @param worldTime       simulation timestamp in milliseconds
	 */
	private void runGeneralizedPositionalSeparation(WWObject[] objects, int lastObjectIndex, long worldTime) {
		int mCount = activeManifolds.size();
		if (mCount == 0) {
			return;
		}
		// 8 alternating Gauss-Seidel sweeps
		for (int pass = 0; pass < 8; pass++) {
			for (int idx = 0; idx < mCount; idx++) {
				int mIdx = ((pass & 1) == 0) ? idx : (mCount - 1 - idx);
				runStage3Manifold(activeManifolds.get(mIdx), false);
			}
		}

		// 1 bottom-to-top shock propagation sweep (treat lower-grounded bodies as infinite mass)
		int maxLevel = 0;
		for (int i = 0; i < activeBodies.size(); i++) {
			int lvl = activeBodies.get(i).groundedLevel;
			if (lvl > maxLevel) {
				maxLevel = lvl;
			}
		}
		for (int lvl = 0; lvl <= maxLevel; lvl++) {
			for (int mIdx = 0; mIdx < mCount; mIdx++) {
				ContactManifold m = activeManifolds.get(mIdx);
				int lowerLvl = (m.bB == null) ? 0 : m.bB.groundedLevel;
				if (lowerLvl == lvl) {
					boolean infiniteB = (m.bB == null) || (m.bB.groundedLevel >= 0 && (m.bA.groundedLevel < 0 || m.bB.groundedLevel < m.bA.groundedLevel));
					runStage3Manifold(m, infiniteB);
				}
			}
		}

		// Detect any newly-created static solid overlaps caused by Stage 3 displacement (e.g. a flush
		// wall-backed body pushed into the wall by another dynamic body) and re-solve with them.
		stage3ExtraManifolds.clear();
		for (int outer = 0; outer < 2; outer++) {
			boolean foundNewStatic = false;
			int bodyCount = activeBodies.size();
			for (int i = 0; i < bodyCount; i++) {
				BodyState b = activeBodies.get(i);
				if (!b.root.solid || b.root.phantom) {
					continue;
				}
				if (b.pos.distanceFrom(b.origPos) <= 1e-4f && quaternionAngleRad(b.rot, b.origRot) <= 1e-4f) {
					continue;
				}
				int prevExtraLimit = stage3ExtraManifolds.size();
				int countA = (b.asm != null) ? b.asm.members.size() : 1;
				for (int j = 0; j <= lastObjectIndex; j++) {
					WWObject obj2 = objects[j];
					if (obj2 == null || !obj2.solid || obj2.physical || obj2.phantom || obj2.deleted
							|| obj2.isDescendantOf(b.root) || getAssemblyFor(obj2) != null) {
						continue;
					}
					if (hasStaticManifoldWith(b, obj2, prevExtraLimit)) {
						continue;
					}
					obj2.getAbsolutePosition(position2, worldTime);
					if (Math.abs(position2.x - b.pos.x) > b.maxBoundingRadius + obj2.extentx
							|| Math.abs(position2.y - b.pos.y) > b.maxBoundingRadius + obj2.extenty
							|| Math.abs(position2.z - b.pos.z) > b.maxBoundingRadius + obj2.extentz) {
						continue;
					}
					obj2.getAbsoluteRotation(rotation2, worldTime);
					for (int ma = 0; ma < countA; ma++) {
						WWObject memA = (b.asm != null) ? b.asm.members.get(ma) : b.root;
						if (memA.phantom || memA.deleted) {
							continue;
						}
						if (b.asm != null) {
							computeMemberWorldPose(b.asm, ma, b.pos, b.rot, memberPos, memberRot, memberCom);
						} else {
							b.pos.copyInto(memberPos);
							b.rot.copyInto(memberRot);
							b.com.copyInto(memberCom);
						}
						float comOffLenA = (b.asm != null) ? b.asm.memberLocalComs.get(ma).length() : b.comOffset.length();
						memA.getOverlap(obj2, memberPos, memberRot, memA.getRotationPoint(), position2, rotation2, worldTime, tempPoint, tempPoint2, overlapPoint, overlapVector);
						obj2.getOverlap(memA, position2, rotation2, obj2.getRotationPoint(), memberPos, memberRot, worldTime, tempPoint, tempPoint2, overlapPoint2, overlapVector2);
						if (overlapVector2.isLongerThan(overlapVector)) {
							overlapVector2.copyInto(overlapVector);
							overlapPoint2.copyInto(overlapPoint);
							overlapVector.scale(-1.0f);
						}
						if (!overlapVector.isZero() && overlapVector.length() > 1e-4f) {
							unitOverlapVector.set(overlapVector).normalize();
							tryRefineOneSide(memA, memberPos, memberRot, memberCom, comOffLenA, obj2, position2, rotation2, unitOverlapVector, worldTime, overlapPoint, overlapVector);
							float ovLen = overlapVector.length();
							if (ovLen > 1e-4f) {
								unitOverlapVector.set(overlapVector).scale(1.0f / ovLen);
								addUniqueExtraStaticNormal(b, unitOverlapVector);
								ContactManifold em = obtainManifold();
								em.bA = b;
								em.bB = null;
								em.extraStaticObj = obj2;
								unitOverlapVector.copyInto(em.unitNormal);
								em.overlapLen = ovLen;
								em.pitchRollLocked = !b.root.freedomRotateX && !b.root.freedomRotateY;
								em.rAComLocal.set(overlapPoint).subtract(b.com);
								b.rot.antirotateVector(em.rAComLocal);
								em.pBInit.set(
										overlapPoint.x - overlapVector.x,
										overlapPoint.y - overlapVector.y,
										overlapPoint.z - overlapVector.z
								);
								stage3ExtraManifolds.add(em);
								foundNewStatic = true;
							}
						}
					}
				}
			}
			if (!foundNewStatic) {
				break;
			}
			int extraCount = stage3ExtraManifolds.size();
			int totalCount = mCount + extraCount;
			for (int pass = 0; pass < 4; pass++) {
				for (int idx = 0; idx < totalCount; idx++) {
					int mIdx = ((pass & 1) == 0) ? idx : (totalCount - 1 - idx);
					ContactManifold m = (mIdx < mCount) ? activeManifolds.get(mIdx) : stage3ExtraManifolds.get(mIdx - mCount);
					runStage3Manifold(m, false);
				}
			}
			for (int eIdx = 0; eIdx < extraCount; eIdx++) {
				runStage3Manifold(stage3ExtraManifolds.get(eIdx), true);
			}
			for (int lvl = 0; lvl <= maxLevel; lvl++) {
				for (int mIdx = 0; mIdx < mCount; mIdx++) {
					ContactManifold m = activeManifolds.get(mIdx);
					int lowerLvl = (m.bB == null) ? 0 : m.bB.groundedLevel;
					if (lowerLvl == lvl) {
						boolean infiniteB = (m.bB == null) || (m.bB.groundedLevel >= 0 && (m.bA.groundedLevel < 0 || m.bB.groundedLevel < m.bA.groundedLevel));
						runStage3Manifold(m, infiniteB);
					}
				}
			}
		}
		for (int i = 0; i < stage3ExtraManifolds.size(); i++) {
			ContactManifold em = stage3ExtraManifolds.get(i);
			em.reset();
			manifoldPool.add(em);
		}
		stage3ExtraManifolds.clear();
	}

	/**
	 * Stage 4 of the global pipeline: resolves all owned contact manifolds in descending order of
	 * {@link BodyState#groundedLevel} (top of stacks downward to ground) so upper bodies' transmitted
	 * normal loads propagate cleanly onto lower supporting bodies, then integrates each body's
	 * remaining net force and torque into velocity. Dynamic manifolds are solved before static
	 * manifolds on each body, and any dirty static supports are refined in {@link #runStaticSupportPostPass}.
	 *
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param deltaTime     step duration in seconds
	 * @param queuedUpdates optional deferred update queue when {@link #queueUpdates} is enabled
	 */
	private void resolveManifoldsTopDown(long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
		int bodyCount = activeBodies.size();
		int maxLevel = 0;
		for (int i = 0; i < bodyCount; i++) {
			int lvl = activeBodies.get(i).groundedLevel;
			if (lvl > maxLevel) {
				maxLevel = lvl;
			}
		}

		for (int lvl = maxLevel; lvl >= -1; lvl--) {
			if (lvl == 0) {
				continue;
			}
			for (int i = 0; i < bodyCount; i++) {
				BodyState b = activeBodies.get(i);
				if (b.groundedLevel != lvl) {
					continue;
				}
				loadBodyToScratch(b);
				loadRemainingTransmittedLoad(b.root);
				spinDampedRoots.clear();

				int ownedCount = b.ownedManifolds.size();
				for (int contactPass = 0; contactPass < 2; contactPass++) {
					boolean wantDynamic = (contactPass == 0);
					for (int k = 0; k < ownedCount; k++) {
						ContactManifold m = b.ownedManifolds.get(k);
						if ((m.bB != null) != wantDynamic) {
							continue;
						}
						if (b.asm == null) {
							MemberContact mc = m.primary;
							mc.overlapPoint.copyInto(overlapPoint);
							mc.overlapVector.copyInto(overlapVector);
							m.unitNormal.copyInto(unitOverlapVector);
							mc.position2.copyInto(position2);
							mc.originalPosition2.copyInto(originalPosition2);
							mc.rotation2.copyInto(rotation2);
							if (m.bB != null) {
								m.bB.pos.copyInto(root2Pos);
								m.bB.rot.copyInto(root2Rot);
							} else {
								mc.root2Pos.copyInto(root2Pos);
								mc.root2Rot.copyInto(root2Rot);
							}
							resolveSolidContact(mc.member, mc.object2, mc.asm2, worldTime, deltaTime, mc.cachedRayDepth, m.restingContact, m);
						} else {
							groupContacts.clear();
							for (int g = 0; g < m.members.size(); g++) {
								MemberContact mc = m.members.get(g);
								if (m.bB != null) {
									m.bB.pos.copyInto(mc.root2Pos);
									m.bB.rot.copyInto(mc.root2Rot);
								}
								groupContacts.add(mc);
							}
							resolveCompoundContactGroup(b.asm, groupContacts, worldTime, deltaTime, m);
						}
					}
				}

				velocity.x += totalForce.x * deltaTime;
				velocity.y += totalForce.y * deltaTime;
				velocity.z += totalForce.z * deltaTime;
				angularVelocity.x += totalTorque.x * deltaTime;
				angularVelocity.y += totalTorque.y * deltaTime;
				angularVelocity.z += totalTorque.z * deltaTime;

				storeScratchToBody(b);
			}
		}

		if (!dirtyStaticSupportRoots.isEmpty()) {
			runStaticSupportPostPass(worldTime, deltaTime, queuedUpdates);
		}
	}

	/**
	 * Applies a velocity-level PGS impulse increment {@code appliedJ1} (in velocity units for {@code bA})
	 * to {@code bA}'s linear and angular velocities, and optionally the equal-and-opposite mass-scaled
	 * reaction to {@code bB}.
	 *
	 * @param m            manifold being solved
	 * @param appliedJ1    scalar impulse divided by {@code bA}'s effective mass
	 * @param dirA         unit/projected linear direction on {@code bA}
	 * @param rotDeltaVecA {@code I_A^-1 (r_A x n)} angular velocity sensitivity vector on {@code bA}
	 * @param dirB         unit/projected linear direction on {@code bB}
	 * @param rotDeltaVecB {@code I_B^-1 (r_B x n)} angular velocity sensitivity vector on {@code bB}
	 * @param modifyB      {@code true} to apply the reaction impulse to {@code bB}
	 */
	private void applyPgsVelImpulse(ContactManifold m, float appliedJ1,
	                                WWVector dirA, WWVector rotDeltaVecA,
	                                WWVector dirB, WWVector rotDeltaVecB,
	                                boolean modifyB) {
		BodyState bA = m.bA;
		if (!dirA.isZero()) {
			bA.vel.x += appliedJ1 * dirA.x;
			bA.vel.y += appliedJ1 * dirA.y;
			bA.vel.z += appliedJ1 * dirA.z;
		}
		if (!rotDeltaVecA.isZero()) {
			bA.angVel.x -= appliedJ1 * rotDeltaVecA.x * FastMath.TODEGREES;
			bA.angVel.y -= appliedJ1 * rotDeltaVecA.y * FastMath.TODEGREES;
			bA.angVel.z -= appliedJ1 * rotDeltaVecA.z * FastMath.TODEGREES;
		}
		if (modifyB && m.bB != null) {
			float appliedJ2 = appliedJ1 * bA.effMass * m.bB.invMass;
			if (!dirB.isZero()) {
				m.bB.vel.x += appliedJ2 * dirB.x;
				m.bB.vel.y += appliedJ2 * dirB.y;
				m.bB.vel.z += appliedJ2 * dirB.z;
			}
			if (!rotDeltaVecB.isZero()) {
				m.bB.angVel.x += appliedJ2 * rotDeltaVecB.x * FastMath.TODEGREES;
				m.bB.angVel.y += appliedJ2 * rotDeltaVecB.y * FastMath.TODEGREES;
				m.bB.angVel.z += appliedJ2 * rotDeltaVecB.z * FastMath.TODEGREES;
			}
		}
	}

	/**
	 * Loads the opposing body {@code B}'s current COM velocity, angular velocity (in rad/s),
	 * lever arm {@link #pgsR2}, and resulting contact-point velocity {@link #pgsV2Contact} into
	 * PGS scratch fields for manifold {@code m}.
	 *
	 * @param m contact manifold whose B-side velocity is queried
	 */
	private void loadPgsBVelocity(ContactManifold m) {
		if (m.bB != null) {
			BodyState bB = m.bB;
			pgsVelB.set(bB.vel);
			pgsAngB.set(bB.angVel).scale(1.0f / FastMath.TODEGREES);
			pgsR2.set(m.bA.origCom).add(m.rAnchor).subtract(bB.origCom);
		} else {
			WWObject root2 = m.primary.root2;
			root2.getVelocity(pgsVelB);
			pgsAngB.set(root2.getAngularVelocity()).scale(1.0f / FastMath.TODEGREES);
			pgsR2.set(m.r2);
			root2.getCenterOfMass(localCom2);
			if (!localCom2.isZero()) {
				compTempVecA.set(localCom2);
				m.primary.root2Rot.rotateVector(compTempVecA);
				tempCross2.set(pgsAngB).cross(compTempVecA);
				pgsVelB.add(tempCross2);
			}
		}
		obj2SpinVel.set(pgsAngB).cross(pgsR2);
		pgsV2Contact.set(pgsVelB).add(obj2SpinVel);
	}

	/**
	 * Executes one Projected Gauss-Seidel (PGS) velocity-constraint pass over manifold {@code m}'s
	 * support points (plus optional Coulomb cone friction relaxation), clamping accumulated normal
	 * impulses to {@code >= 0} and tangential impulses within {@code mu_k * J_n}.
	 *
	 * @param m              contact manifold to relax
	 * @param forceInfiniteB {@code true} to treat {@code bB} as immovable (velocity shock pass)
	 * @param solveFriction  {@code true} to solve tangential Coulomb friction after normal points
	 * @param passIdx        pass parity index used to alternate forward/backward point sweep order
	 * @return maximum normal velocity violation magnitude encountered across the manifold points
	 */
	private float solvePgsManifoldPass(ContactManifold m, boolean forceInfiniteB, boolean solveFriction, int passIdx) {
		BodyState bA = m.bA;
		float invDeg = 1.0f / FastMath.TODEGREES;
		WWVector n = m.unitNormal;
		float maxDeltaV = 0.0f;

		boolean hasB = (m.bB != null) && !forceInfiniteB;
		tempPoint.set(n).negate();
		computeFreeDirectionForBody(tempPoint, bA.root, bA.asm, bA.rot, pgsFreeA);
		if (hasB) {
			computeFreeDirectionForBody(n, m.bB.root, m.bB.asm, m.bB.rot, pgsFreeB);
		} else {
			pgsFreeB.zero();
		}
		float transDotA = -(pgsFreeA.dot(n));
		if (transDotA < 1e-3f) {
			transDotA = 0.0f;
			pgsFreeA.zero();
		}
		float transDotB = hasB ? pgsFreeB.dot(n) : 0.0f;
		if (transDotB < 1e-3f) {
			transDotB = 0.0f;
			pgsFreeB.zero();
		}
		float invMassA = bA.invMass;
		float invMassB = hasB ? m.bB.invMass : 0.0f;

		loadPgsBVelocity(m);
		if (m.numPts > 1) {
			w1Rad.set(bA.angVel).scale(invDeg);
			float vCmN0 = (bA.vel.x - pgsV2Contact.x) * n.x
					+ (bA.vel.y - pgsV2Contact.y) * n.y
					+ (bA.vel.z - pgsV2Contact.z) * n.z;
			float c10 = -w1Rad.dot(m.t2);
			float c20 = w1Rad.dot(m.t1);
			float minV = Float.MAX_VALUE;
			float s1Avg = 0.0f;
			float s2Avg = 0.0f;
			for (int k = 0; k < m.numPts; k++) {
				float vk = vCmN0 + c10 * m.pgsS1[k] + c20 * m.pgsS2[k];
				if (vk < minV) {
					minV = vk;
				}
				s1Avg += m.pgsS1[k];
				s2Avg += m.pgsS2[k];
			}
			if (minV > 1e-5f) {
				s1Avg /= m.numPts;
				s2Avg /= m.numPts;
				float rotTermA = 0.0f;
				if (!m.pitchRollLocked) {
					rLead.set(
							n.x * m.dMax + m.t1.x * s1Avg + m.t2.x * s2Avg,
							n.y * m.dMax + m.t1.y * s1Avg + m.t2.y * s2Avg,
							n.z * m.dMax + m.t1.z * s1Avg + m.t2.z * s2Avg
					);
					tempCross.set(rLead).cross(n);
					applyBodyInverseInertia(tempCross, bA.root, bA.asm, bA.origRot, tempInvInertia);
					rotTermA = Math.max(0.0f, tempCross.dot(tempInvInertia));
				}
				if (rotTermA <= 0.0f) {
					tempInvInertia.zero();
				}
				float rotTermB = 0.0f;
				if (hasB) {
					tempCross2.set(pgsR2).cross(n);
					applyBodyInverseInertia(tempCross2, m.bB.root, m.bB.asm, m.bB.origRot, tempInvInertia2);
					rotTermB = Math.max(0.0f, tempCross2.dot(tempInvInertia2));
				}
				if (rotTermB <= 0.0f) {
					tempInvInertia2.zero();
				}
				float denom = invMassA * (transDotA + rotTermA) + invMassB * (transDotB + rotTermB);
				if (denom > 1e-5f) {
					float jSym = (minV / denom) * invMassA;
					float jEach = jSym / m.numPts;
					for (int k = 0; k < m.numPts; k++) {
						m.pgsVelAcc[k] += jEach;
					}
					maxDeltaV = minV;
					applyPgsVelImpulse(m, jSym, pgsFreeA, tempInvInertia, pgsFreeB, tempInvInertia2, hasB);
					if (hasB) {
						loadPgsBVelocity(m);
					}
				}
			}
		}
		for (int idx = 0; idx < m.numPts; idx++) {
			int k = ((passIdx & 1) == 0) ? idx : (m.numPts - 1 - idx);
			float sk1 = m.pgsS1[k];
			float sk2 = m.pgsS2[k];
			w1Rad.set(bA.angVel).scale(invDeg);
			float vCmN = (bA.vel.x - pgsV2Contact.x) * n.x
					+ (bA.vel.y - pgsV2Contact.y) * n.y
					+ (bA.vel.z - pgsV2Contact.z) * n.z;
			float vKn = vCmN + (-w1Rad.dot(m.t2)) * sk1 + (w1Rad.dot(m.t1)) * sk2;

			float rotTermA = 0.0f;
			if (!m.pitchRollLocked) {
				rLead.set(
						n.x * m.dMax + m.t1.x * sk1 + m.t2.x * sk2,
						n.y * m.dMax + m.t1.y * sk1 + m.t2.y * sk2,
						n.z * m.dMax + m.t1.z * sk1 + m.t2.z * sk2
				);
				tempCross.set(rLead).cross(n);
				applyBodyInverseInertia(tempCross, bA.root, bA.asm, bA.origRot, tempInvInertia);
				rotTermA = Math.max(0.0f, tempCross.dot(tempInvInertia));
			}
			if (rotTermA <= 0.0f) {
				tempInvInertia.zero();
			}

			float rotTermB = 0.0f;
			if (hasB) {
				tempCross2.set(pgsR2).cross(n);
				applyBodyInverseInertia(tempCross2, m.bB.root, m.bB.asm, m.bB.origRot, tempInvInertia2);
				rotTermB = Math.max(0.0f, tempCross2.dot(tempInvInertia2));
			}
			if (rotTermB <= 0.0f) {
				tempInvInertia2.zero();
			}

			float denom = invMassA * (transDotA + rotTermA) + invMassB * (transDotB + rotTermB);
			if (denom <= 1e-5f) {
				continue;
			}
			float dj1 = (vKn / denom) * invMassA;
			float oldJ = m.pgsVelAcc[k];
			float newJ = Math.max(0.0f, oldJ + dj1);
			float appliedJ1 = newJ - oldJ;
			if (Math.abs(appliedJ1) <= 1e-6f) {
				continue;
			}
			m.pgsVelAcc[k] = newJ;
			if (Math.abs(vKn) > maxDeltaV) {
				maxDeltaV = Math.abs(vKn);
			}
			applyPgsVelImpulse(m, appliedJ1, pgsFreeA, tempInvInertia, pgsFreeB, tempInvInertia2, hasB);
			if (hasB) {
				loadPgsBVelocity(m);
			}
		}

		if (solveFriction && m.kineticFriction > 0.0f) {
			float totalJn = 0.0f;
			for (int k = 0; k < m.numPts; k++) {
				totalJn += m.pgsVelAcc[k];
			}
			if (totalJn > 1e-6f) {
				w1Rad.set(bA.angVel).scale(invDeg);
				if (m.pitchRollLocked) {
					surfaceVelocity.set(bA.vel);
				} else {
					spinVel.set(w1Rad).cross(m.rAnchor);
					surfaceVelocity.set(bA.vel).add(spinVel);
				}
				relativeSurfaceVelocity.set(surfaceVelocity).subtract(pgsV2Contact);
				float v1 = relativeSurfaceVelocity.dot(m.t1);
				float v2 = relativeSurfaceVelocity.dot(m.t2);

				if (Math.abs(v1) > 1e-4f || Math.abs(v2) > 1e-4f) {
					float mobB1 = 0.0f, mobB2 = 0.0f;
					if (hasB) {
						computeFreeDirectionForBody(m.t1, m.bB.root, m.bB.asm, m.bB.rot, pgsTan1);
						tempCross2.set(pgsR2).cross(m.t1);
						applyBodyInverseInertia(tempCross2, m.bB.root, m.bB.asm, m.bB.origRot, tempInvInertia2);
						mobB1 = bA.effMass * invMassB * (Math.max(0.0f, pgsTan1.dot(m.t1)) + Math.max(0.0f, tempCross2.dot(tempInvInertia2)));

						computeFreeDirectionForBody(m.t2, m.bB.root, m.bB.asm, m.bB.rot, pgsTan2);
						tempCross2.set(pgsR2).cross(m.t2);
						applyBodyInverseInertia(tempCross2, m.bB.root, m.bB.asm, m.bB.origRot, tempInvInertia2);
						mobB2 = bA.effMass * invMassB * (Math.max(0.0f, pgsTan2.dot(m.t2)) + Math.max(0.0f, tempCross2.dot(tempInvInertia2)));
					}
					float dj1 = v1 / (1.0f + mobB1);
					float dj2 = v2 / (1.0f + mobB2);
					float cand1 = m.pgsTanAcc1 + dj1;
					float cand2 = m.pgsTanAcc2 + dj2;
					float maxF = m.kineticFriction * totalJn;
					float mag = (float) Math.hypot(cand1, cand2);
					if (mag > maxF && mag > 1e-6f) {
						float sc = maxF / mag;
						cand1 *= sc;
						cand2 *= sc;
					}
					float app1 = cand1 - m.pgsTanAcc1;
					float app2 = cand2 - m.pgsTanAcc2;
					m.pgsTanAcc1 = cand1;
					m.pgsTanAcc2 = cand2;
					if (Math.abs(app1) > 1e-6f || Math.abs(app2) > 1e-6f) {
						jtVec.set(
								app1 * m.t1.x + app2 * m.t2.x,
								app1 * m.t1.y + app2 * m.t2.y,
								app1 * m.t1.z + app2 * m.t2.z
						);
						if (hasB) {
							tempPoint.set(jtVec).negate();
							computeFreeDirectionForBody(tempPoint, bA.root, bA.asm, bA.rot, combinedFree);
							bA.vel.add(combinedFree);
							tempPoint.set(jtVec).scale(bA.effMass);
							computeFreeDirectionForBody(tempPoint, m.bB.root, m.bB.asm, m.bB.rot, combinedFree);
							m.bB.vel.x += combinedFree.x * invMassB;
							m.bB.vel.y += combinedFree.y * invMassB;
							m.bB.vel.z += combinedFree.z * invMassB;
						} else {
							bA.vel.subtract(jtVec);
						}
					}
				}
			}
		}
		return maxDeltaV;
	}

	/**
	 * Stage 5 of the global pipeline: checks whether any manifold still exhibits approaching
	 * post-integration normal velocity and, if so, runs up to 40 alternating PGS velocity-relaxation
	 * passes followed by 1 bottom-to-top velocity shock pass. Finally zeroes sub-noise angular velocity
	 * dust ({@code < 0.01 deg/s}) on torque-free bodies.
	 */
	private void runPostIntegrationVelocityPgs() {
		int mCount = activeManifolds.size();
		if (mCount > 0) {
			float invDeg = 1.0f / FastMath.TODEGREES;
			boolean anyViolated = false;
			for (int i = 0; i < mCount; i++) {
				ContactManifold m = activeManifolds.get(i);
				Arrays.fill(m.pgsVelAcc, 0, m.numPts, 0.0f);
				m.pgsTanAcc1 = 0.0f;
				m.pgsTanAcc2 = 0.0f;
				if (!anyViolated) {
					loadPgsBVelocity(m);
					w1Rad.set(m.bA.angVel).scale(invDeg);
					float vCmN = (m.bA.vel.x - pgsV2Contact.x) * m.unitNormal.x
							+ (m.bA.vel.y - pgsV2Contact.y) * m.unitNormal.y
							+ (m.bA.vel.z - pgsV2Contact.z) * m.unitNormal.z;
					float c1 = -w1Rad.dot(m.t2);
					float c2 = w1Rad.dot(m.t1);
					for (int k = 0; k < m.numPts; k++) {
						if (vCmN + c1 * m.pgsS1[k] + c2 * m.pgsS2[k] > 1e-4f) {
							anyViolated = true;
							break;
						}
					}
				}
			}

			if (anyViolated) {
				for (int pass = 0; pass < 40; pass++) {
					float maxDeltaV = 0.0f;
					for (int idx = 0; idx < mCount; idx++) {
						int mIdx = ((pass & 1) == 0) ? idx : (mCount - 1 - idx);
						float dV = solvePgsManifoldPass(activeManifolds.get(mIdx), false, true, pass);
						if (dV > maxDeltaV) {
							maxDeltaV = dV;
						}
					}
					if (maxDeltaV < 1e-5f) {
						break;
					}
				}

				// 1 bottom-to-top velocity shock pass
				int maxLevel = 0;
				for (int i = 0; i < activeBodies.size(); i++) {
					int lvl = activeBodies.get(i).groundedLevel;
					if (lvl > maxLevel) {
						maxLevel = lvl;
					}
				}
				for (int lvl = 1; lvl <= maxLevel; lvl++) {
					for (int mIdx = 0; mIdx < mCount; mIdx++) {
						ContactManifold m = activeManifolds.get(mIdx);
						if (m.bA.groundedLevel == lvl && (m.bB == null || (m.bB.groundedLevel >= 0 && m.bB.groundedLevel < lvl))) {
							solvePgsManifoldPass(m, true, false, 0);
						}
					}
				}
			}
		}

		// Snap sub-noise angular velocity dust after all Stage 4 + Stage 5 solves
		for (int i = 0; i < activeBodies.size(); i++) {
			BodyState b = activeBodies.get(i);
			if (b.totalTorque.isZero() && b.angVel.length() < 0.01f) {
				b.angVel.zero();
			}
		}
	}

	/**
	 * Swept-tests a secondary post-TOI motion from {@code (curPos, curRot)} to {@code (targetPos, targetRot)}
	 * against all solid world objects, returning the largest safe fraction {@code t in [0, 1]}
	 * before overlapping another obstacle so a CCD-rewound body does not tunnel during its remaining
	 * substep fraction.
	 *
	 * @param b               body advancing through its post-TOI remainder
	 * @param curPos          rewound pose origin at start of remainder
	 * @param curRot          rewound orientation at start of remainder
	 * @param targetPos       candidate end-of-step origin
	 * @param targetRot       candidate end-of-step orientation
	 * @param objects         world object array
	 * @param lastObjectIndex highest valid index in {@code objects}
	 * @param worldTime       simulation timestamp in milliseconds
	 * @return safe advance fraction in {@code [0, 1]}
	 */
	private float clampSecondaryAdvance(BodyState b, WWVector curPos, WWQuaternion curRot,
	                                    WWVector targetPos, WWQuaternion targetRot,
	                                    WWObject[] objects, int lastObjectIndex, long worldTime) {
		float dPos = curPos.distanceFrom(targetPos);
		float dTheta = quaternionAngleRad(curRot, targetRot);
		float sweep = dPos + b.maxBoundingRadius * dTheta;
		if (sweep <= 1e-4f) {
			return 1.0f;
		}
		float bestT = 1.0f;
		for (int j = 0; j <= lastObjectIndex; j++) {
			WWObject obj2 = objects[j];
			if (obj2 == null || !obj2.solid || obj2.phantom || obj2.deleted || obj2.isDescendantOf(b.root)) {
				continue;
			}
			BodyState b2 = getBodyByObject(obj2);
			if (b2 == b) {
				continue;
			}
			if (b2 == null && getAssemblyFor(obj2) != null) {
				continue;
			}
			WWVector p2 = (b2 != null) ? b2.pos : ccdPosB;
			WWQuaternion r2q = (b2 != null) ? b2.rot : ccdRotB;
			if (b2 == null) {
				obj2.getAbsolutePosition(p2, worldTime);
				obj2.getAbsoluteRotation(r2q, worldTime);
			}
			float sumE = b.maxBoundingRadius + ((b2 != null) ? b2.maxBoundingRadius : obj2.extent);
			if (!computeSweptSlab(curPos.x, curPos.y, curPos.z,
					targetPos.x, targetPos.y, targetPos.z,
					p2.x, p2.y, p2.z, p2.x, p2.y, p2.z,
					sumE, sumE, sumE, fluidBoundsTemp)) {
				continue;
			}
			float ov0 = (b2 != null)
					? testBodyVsBodyOverlap(b, curPos, curRot, b2, p2, r2q, worldTime)
					: testBodyVsStaticOverlap(b, curPos, curRot, obj2, p2, r2q, worldTime);
			if (ov0 > 0.0005f) {
				continue;
			}
			float minThick = Math.min(getBodyMinThickness(b), (b2 != null) ? getBodyMinThickness(b2) : obj2.getMinCollisionThickness());
			float tEnter = fluidBoundsTemp[0];
			float tExit = fluidBoundsTemp[1];
			float tSpan = Math.max(1e-5f, tExit - tEnter);
			int nSteps = (int) Math.ceil(tSpan / Math.max(tSpan / 64.0f, (0.4f * minThick) / Math.max(sweep, 0.001f)));
			nSteps = Math.max(1, Math.min(64, nSteps));
			float tPrev = tEnter;
			float tHit = -1.0f;
			for (int s = 0; s <= nSteps; s++) {
				float ts = tEnter + (tSpan * s) / nSteps;
				ccdPosA.set(curPos.x + ts * (targetPos.x - curPos.x),
						curPos.y + ts * (targetPos.y - curPos.y),
						curPos.z + ts * (targetPos.z - curPos.z));
				slerpQuaternion(curRot, targetRot, ts, ccdRotA);
				float ov = (b2 != null)
						? testBodyVsBodyOverlap(b, ccdPosA, ccdRotA, b2, p2, r2q, worldTime)
						: testBodyVsStaticOverlap(b, ccdPosA, ccdRotA, obj2, p2, r2q, worldTime);
				if (ov > 0.0005f) {
					tHit = ts;
					break;
				}
				tPrev = ts;
			}
			if (tHit >= 0.0f) {
				float lo = (tHit == tEnter) ? 0.0f : tPrev;
				float hi = tHit;
				for (int it = 0; it < 8; it++) {
					float mid = 0.5f * (lo + hi);
					ccdPosA.set(curPos.x + mid * (targetPos.x - curPos.x),
							curPos.y + mid * (targetPos.y - curPos.y),
							curPos.z + mid * (targetPos.z - curPos.z));
					slerpQuaternion(curRot, targetRot, mid, ccdRotA);
					float ov = (b2 != null)
							? testBodyVsBodyOverlap(b, ccdPosA, ccdRotA, b2, p2, r2q, worldTime)
							: testBodyVsStaticOverlap(b, ccdPosA, ccdRotA, obj2, p2, r2q, worldTime);
					if (ov > 0.0002f) {
						hi = mid;
					} else {
						lo = mid;
					}
				}
				if (lo < bestT) {
					bestT = lo;
				}
			}
		}
		return bestT;
	}

	/**
	 * Stage 6 of the global pipeline: applies rotational and translational movement freedoms to each
	 * active body, reconstructs origin velocity from COM velocity, integrates any remaining post-TOI
	 * substep fraction ({@link BodyState#ccdRemFrac}) safely via {@link #clampSecondaryAdvance}, and
	 * commits modified states back to the {@link WWObject}s (or queues them if {@link #queueUpdates} is true).
	 *
	 * @param objects         world object array
	 * @param lastObjectIndex highest valid index in {@code objects}
	 * @param worldTime       target simulation timestamp in milliseconds
	 * @param deltaTime       step duration in seconds
	 * @param queuedUpdates   deferred update list when {@link #queueUpdates} is true
	 */
	private void commitBodiesAndAdvancePostToi(WWObject[] objects, int lastObjectIndex,
	                                           long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
		float invDeg = 1.0f / FastMath.TODEGREES;
		int bodyCount = activeBodies.size();
		for (int i = 0; i < bodyCount; i++) {
			BodyState b = activeBodies.get(i);
			b.pos.copyInto(position);
			b.rot.copyInto(rotation);
			b.vel.copyInto(velocity);
			b.angVel.copyInto(angularVelocity);

			applyRotationFreedom(angularVelocity, b.root, rotation);
			if (b.hasComOffset) {
				comOffset1.set(b.localCom);
				rotation.rotateVector(comOffset1);
				b.com.set(position).add(comOffset1);
				w1Rad.set(angularVelocity).scale(invDeg);
				tempCross.set(w1Rad).cross(comOffset1);
				velocity.subtract(tempCross);
			} else {
				comOffset1.zero();
				b.com.set(position);
			}
			if (!b.root.freedomMoveX || !b.root.freedomMoveY || !b.root.freedomMoveZ) {
				tempPoint.set(position).subtract(b.origPos);
				applyMovementFreedom(tempPoint, b.root, rotation);
				position.set(b.origPos).add(tempPoint);
				applyMovementFreedom(velocity, b.root, rotation);
			}

			// Advance remaining post-TOI sub-step fraction if CCD rewound this body
			if (b.ccdRemFrac > 1e-4f && (!velocity.isZero() || !angularVelocity.isZero())) {
				float remDt = b.ccdRemFrac * deltaTime;
				position.copyInto(ccdTargetPos);
				rotation.copyInto(ccdTargetRot);
				if (b.hasComOffset && b.root.freedomMoveX && b.root.freedomMoveY && b.root.freedomMoveZ && !angularVelocity.isZero()) {
					w1Rad.set(angularVelocity).scale(invDeg);
					tempCross.set(w1Rad).cross(comOffset1);
					float vcx = velocity.x + tempCross.x;
					float vcy = velocity.y + tempCross.y;
					float vcz = velocity.z + tempCross.z;
					applyExactWorldRotation(ccdTargetRot, w1Rad.x * remDt, w1Rad.y * remDt, w1Rad.z * remDt);
					compTempVecA.set(b.localCom);
					ccdTargetRot.rotateVector(compTempVecA);
					ccdTargetPos.set(
							b.com.x + vcx * remDt - compTempVecA.x,
							b.com.y + vcy * remDt - compTempVecA.y,
							b.com.z + vcz * remDt - compTempVecA.z
					);
				} else {
					ccdTargetPos.x += velocity.x * remDt;
					ccdTargetPos.y += velocity.y * remDt;
					ccdTargetPos.z += velocity.z * remDt;
					if (!angularVelocity.isZero()) {
						w1Rad.set(angularVelocity).scale(invDeg);
						applyExactWorldRotation(ccdTargetRot, w1Rad.x * remDt, w1Rad.y * remDt, w1Rad.z * remDt);
					}
					if (!b.root.freedomMoveX || !b.root.freedomMoveY || !b.root.freedomMoveZ) {
						tempPoint.set(ccdTargetPos).subtract(position);
						applyMovementFreedom(tempPoint, b.root, rotation);
						ccdTargetPos.set(position).add(tempPoint);
					}
				}
				float advFrac = clampSecondaryAdvance(b, position, rotation, ccdTargetPos, ccdTargetRot, objects, lastObjectIndex, worldTime);
				if (advFrac > 0.0f) {
					if (advFrac >= 0.9999f) {
						ccdTargetPos.copyInto(position);
						ccdTargetRot.copyInto(rotation);
					} else {
						position.set(
								position.x + advFrac * (ccdTargetPos.x - position.x),
								position.y + advFrac * (ccdTargetPos.y - position.y),
								position.z + advFrac * (ccdTargetPos.z - position.z)
						);
						slerpQuaternion(rotation, ccdTargetRot, advFrac, rotation);
					}
					if (b.hasComOffset && b.root.freedomMoveX && b.root.freedomMoveY && b.root.freedomMoveZ && !angularVelocity.isZero()) {
						w1Rad.set(angularVelocity).scale(invDeg);
						tempCross.set(w1Rad).cross(comOffset1);
						float vcx = velocity.x + tempCross.x;
						float vcy = velocity.y + tempCross.y;
						float vcz = velocity.z + tempCross.z;
						compTempVecA.set(b.localCom);
						rotation.rotateVector(compTempVecA);
						tempCross.set(w1Rad).cross(compTempVecA);
						velocity.set(vcx - tempCross.x, vcy - tempCross.y, vcz - tempCross.z);
					}
				}
			}

			if (b.root.lastMoveTime == b.originalLastMoveTime
					&& (!position.equals(b.commitRefPos) || !rotation.equals(b.commitRefRot)
					|| !velocity.equals(b.origVel) || !angularVelocity.equals(b.origAngVel))) {
				if (position.length() > 10000) {
					System.err.println("NewPhysicsThread blew object out of range.  Object: " + b.root.getName());
				} else {
					if (queueUpdates) {
						queuedUpdates.add(new QueuedUpdate(b.root, position.clone(), rotation.clone(), velocity.clone(), angularVelocity.clone(), worldTime));
					} else {
						setObjectOrientationFromAbsolute(b.root, position, rotation, velocity, angularVelocity, worldTime, b.asm);
					}
				}
			}
		}
	}

	/**
	 * Looks up the directional collision record for {@code (object, object2)} from the previous
	 * simulation tick ({@link #previousCollidedObjects}).
	 *
	 * @param object  first object in the collision pair
	 * @param object2 second object in the collision pair
	 * @return matching {@link ObjectCollision}, or {@code null} if the pair did not collide last tick
	 */
	private ObjectCollision findPreviousCollision(WWObject object, WWObject object2) {
		int psize = previousCollidedObjects.size();
		for (int k = 0; k < psize; k++) {
			ObjectCollision c = previousCollidedObjects.get(k);
			if (c.firstObject == object && c.secondObject == object2) {
				return c;
			}
		}
		return null;
	}

	/**
	 * Restricts a world-space displacement or linear velocity vector {@code vec} in place according
	 * to {@code object}'s local translational freedoms ({@code freedomMoveX/Y/Z}).
	 *
	 * @param vec    world-space vector to clamp in place
	 * @param object object defining local movement freedoms
	 * @param rot    world orientation quaternion of {@code object}
	 */
	private void applyMovementFreedom(WWVector vec, WWObject object, WWQuaternion rot) {
		if (object.freedomMoveX && object.freedomMoveY && object.freedomMoveZ) {
			return;
		}
		if (!object.freedomMoveX && !object.freedomMoveY && !object.freedomMoveZ) {
			vec.zero();
			return;
		}
		if (vec.isZero()) {
			return;
		}
		WWObject.antiRotate(vec, rot);
		if (!object.freedomMoveX) {
			vec.x = 0.0f;
		}
		if (!object.freedomMoveY) {
			vec.y = 0.0f;
		}
		if (!object.freedomMoveZ) {
			vec.z = 0.0f;
		}
		WWObject.rotate(vec, rot);
	}

	/**
	 * Returns {@code true} if {@code obj} is either {@code root} itself or a member of compound
	 * assembly {@code asm}.
	 *
	 * @param obj  candidate object
	 * @param root body root object
	 * @param asm  compound assembly, or {@code null} for standalone bodies
	 * @return {@code true} if {@code obj} belongs to the body
	 */
	private boolean isBodyMember(WWObject obj, WWObject root, GluedAssembly asm) {
		if (obj == root) {
			return true;
		}
		return asm != null && getAssemblyFor(obj) == asm;
	}

	/**
	 * Scans a collision list for any active solid static support contact involving {@code root}
	 * (or any member of {@code asm}).
	 *
	 * @param list collision list to scan (e.g., {@link #newCollidedObjects} or {@link #previousCollidedObjects})
	 * @param root body root object
	 * @param asm  compound assembly, or {@code null} for standalone bodies
	 * @return {@code true} if the body is supported by at least one solid static object
	 */
	private boolean hasStaticSupportIn(ArrayList<ObjectCollision> list, WWObject root, GluedAssembly asm) {
		int size = list.size();
		for (int k = 0; k < size; k++) {
			ObjectCollision c = list.get(k);
			if (c.secondObject != null && !c.secondObject.physical && c.secondObject.solid
					&& !c.overlapVector.isZero() && isBodyMember(c.firstObject, root, asm)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Filters a world-space direction or displacement vector {@code dir} for physical body {@code root2}
	 * (and optional compound assembly {@code asm2}) into {@code outDir}, respecting {@code root2}'s
	 * movement freedoms and projecting out components that push into any solid static supports
	 * currently in contact with {@code root2} (using {@link BodyState#staticManifolds} and
	 * {@link BodyState#extraStaticNormals} in the global pipeline, or collision lists as fallback).
	 *
	 * @param dir      unconstrained world-space direction or impulse vector
	 * @param root2    target physical body root
	 * @param asm2     compound assembly owning {@code root2}, or {@code null} if standalone
	 * @param root2Rot world orientation quaternion of {@code root2}
	 * @param outDir   destination vector receiving the constrained free direction
	 */
	private void computeFreeDirectionForBody(WWVector dir, WWObject root2, GluedAssembly asm2, WWQuaternion root2Rot, WWVector outDir) {
		outDir.set(dir);
		if (outDir.isZero()) {
			return;
		}
		applyMovementFreedom(outDir, root2, root2Rot);
		if (outDir.isZero()) {
			return;
		}
		BodyState b = usingGlobalPipeline ? getBodyByObject(root2) : null;
		if (b != null) {
			int mSize = b.staticManifolds.size();
			int eSize = b.extraStaticNormals.size();
			if (mSize > 0 || eSize > 0) {
				for (int pass = 0; pass < 2; pass++) {
					boolean modified = false;
					for (int k = 0; k < mSize; k++) {
						WWVector norm = b.staticManifolds.get(k).unitNormal;
						float intoStatic = outDir.dot(norm);
						if (intoStatic > 0.0f) {
							outDir.x -= intoStatic * norm.x;
							outDir.y -= intoStatic * norm.y;
							outDir.z -= intoStatic * norm.z;
							modified = true;
						}
					}
					for (int k = 0; k < eSize; k++) {
						WWVector norm = b.extraStaticNormals.get(k);
						float intoStatic = outDir.dot(norm);
						if (intoStatic > 0.0f) {
							outDir.x -= intoStatic * norm.x;
							outDir.y -= intoStatic * norm.y;
							outDir.z -= intoStatic * norm.z;
							modified = true;
						}
					}
					if (!modified) {
						break;
					}
				}
				applyMovementFreedom(outDir, root2, root2Rot);
			}
			return;
		}
		ArrayList<ObjectCollision> list = hasStaticSupportIn(newCollidedObjects, root2, asm2)
				? newCollidedObjects
				: previousCollidedObjects;
		int size = list.size();
		for (int pass = 0; pass < 2; pass++) {
			boolean modified = false;
			for (int k = 0; k < size; k++) {
				ObjectCollision c = list.get(k);
				if (c.secondObject != null && !c.secondObject.physical && c.secondObject.solid
						&& !c.overlapVector.isZero() && isBodyMember(c.firstObject, root2, asm2)) {
					supportNormTemp.set(c.overlapVector).normalize();
					float intoStatic = outDir.dot(supportNormTemp);
					if (intoStatic > 0.0f) {
						outDir.x -= intoStatic * supportNormTemp.x;
						outDir.y -= intoStatic * supportNormTemp.y;
						outDir.z -= intoStatic * supportNormTemp.z;
						modified = true;
					}
				}
			}
			if (!modified) {
				break;
			}
		}
		applyMovementFreedom(outDir, root2, root2Rot);
	}

	/**
	 * Advances the double-buffered per-body transmitted-load arrays to a new physics frame,
	 * promoting {@code nextTransLoad*} into {@code currTransLoad*}, zeroing working accumulators,
	 * and clearing {@link #dirtyStaticSupportRoots}.
	 *
	 * @param lastObjectIndex highest valid object ID in the world
	 */
	private void beginTransmittedLoadFrame(int lastObjectIndex) {
		int needed = Math.max(0, lastObjectIndex + 1);
		if (currTransLoadX.length < needed) {
			int newCap = Math.max(needed, currTransLoadX.length * 2);
			currTransLoadX = new float[newCap];
			currTransLoadY = new float[newCap];
			currTransLoadZ = new float[newCap];
			nextTransLoadX = Arrays.copyOf(nextTransLoadX, newCap);
			nextTransLoadY = Arrays.copyOf(nextTransLoadY, newCap);
			nextTransLoadZ = Arrays.copyOf(nextTransLoadZ, newCap);
			staticRemLoadX = new float[newCap];
			staticRemLoadY = new float[newCap];
			staticRemLoadZ = new float[newCap];
			bodyProcessedThisFrame = new boolean[newCap];
		}
		float[] tmp;
		tmp = currTransLoadX; currTransLoadX = nextTransLoadX; nextTransLoadX = tmp;
		tmp = currTransLoadY; currTransLoadY = nextTransLoadY; nextTransLoadY = tmp;
		tmp = currTransLoadZ; currTransLoadZ = nextTransLoadZ; nextTransLoadZ = tmp;
		int clearLen = Math.max(transLoadCount, needed);
		if (clearLen > 0) {
			Arrays.fill(nextTransLoadX, 0, clearLen, 0.0f);
			Arrays.fill(nextTransLoadY, 0, clearLen, 0.0f);
			Arrays.fill(nextTransLoadZ, 0, clearLen, 0.0f);
			Arrays.fill(staticRemLoadX, 0, clearLen, 0.0f);
			Arrays.fill(staticRemLoadY, 0, clearLen, 0.0f);
			Arrays.fill(staticRemLoadZ, 0, clearLen, 0.0f);
			Arrays.fill(bodyProcessedThisFrame, 0, clearLen, false);
		}
		if (needed > transLoadCount) {
			Arrays.fill(currTransLoadX, transLoadCount, needed, 0.0f);
			Arrays.fill(currTransLoadY, transLoadCount, needed, 0.0f);
			Arrays.fill(currTransLoadZ, transLoadCount, needed, 0.0f);
		}
		dirtyStaticSupportRoots.clear();
		transLoadCount = needed;
	}

	/**
	 * Accumulates unconsumed normal load (in momentum units {@code mass * deltaV}) transmitted by
	 * {@code root} into static supports during the main pass, so a subsequent
	 * {@link #markDirtyStaticSupportRoot} post-pass can recompute friction and reaction loads.
	 *
	 * @param root        body root resting on static geometry
	 * @param normal      unit contact normal into the static support
	 * @param remMomentum residual normal impulse in momentum units
	 */
	private void addStaticRemainingLoad(WWObject root, WWVector normal, float remMomentum) {
		if (root == null || !root.physical || remMomentum <= 0.000001f) {
			return;
		}
		int id = root.getId();
		if (id < 0 || id >= transLoadCount) {
			return;
		}
		staticRemLoadX[id] += normal.x * remMomentum;
		staticRemLoadY[id] += normal.y * remMomentum;
		staticRemLoadZ[id] += normal.z * remMomentum;
	}

	/**
	 * Marks a lower supporting body {@code root2} as dirty if it was already processed earlier in the
	 * current frame and has static supports, scheduling it for {@link #runStaticSupportPostPass} so
	 * newly transmitted loads from upper bodies are properly reacted against the static floor.
	 *
	 * @param root2 supporting body root whose velocity/load changed
	 * @param asm2  compound assembly of {@code root2}, or {@code null}
	 */
	private void markDirtyStaticSupportRoot(WWObject root2, GluedAssembly asm2) {
		if (root2 == null || !root2.physical) {
			return;
		}
		int id = root2.getId();
		if (id < 0 || id >= transLoadCount || !bodyProcessedThisFrame[id]) {
			return;
		}
		BodyState b2 = usingGlobalPipeline ? getBodyByObject(root2) : null;
		boolean hasStatic = (b2 != null) ? !b2.staticManifolds.isEmpty() : hasStaticSupportIn(newCollidedObjects, root2, asm2);
		if (!dirtyStaticSupportRoots.contains(root2) && hasStatic) {
			dirtyStaticSupportRoots.add(root2);
		}
	}

	/**
	 * Re-projects static support contacts for every body in {@link #dirtyStaticSupportRoots} after
	 * upper bodies finish pushing on them, consuming any newly accumulated transmitted loads.
	 *
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param deltaTime     step duration in seconds
	 * @param queuedUpdates optional deferred update queue
	 */
	private void runStaticSupportPostPass(long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
		inStaticPostPass = true;
		try {
			int dirtyCount = dirtyStaticSupportRoots.size();
			for (int d = 0; d < dirtyCount; d++) {
				WWObject dirtyRoot = dirtyStaticSupportRoots.get(d);
				if (dirtyRoot == null || !dirtyRoot.physical || dirtyRoot.deleted) {
					continue;
				}
				GluedAssembly dirtyAsm = getAssemblyFor(dirtyRoot);
				if (dirtyAsm != null && dirtyAsm.root != dirtyRoot) {
					continue;
				}
				int id = dirtyRoot.getId();
				remainingTransLoad.zero();
				if (id >= 0 && id < transLoadCount) {
					remainingTransLoad.set(
							nextTransLoadX[id] + staticRemLoadX[id],
							nextTransLoadY[id] + staticRemLoadY[id],
							nextTransLoadZ[id] + staticRemLoadZ[id]
					);
					nextTransLoadX[id] = 0.0f;
					nextTransLoadY[id] = 0.0f;
					nextTransLoadZ[id] = 0.0f;
					staticRemLoadX[id] = 0.0f;
					staticRemLoadY[id] = 0.0f;
					staticRemLoadZ[id] = 0.0f;
				}
				if (dirtyAsm != null) {
					reprojectCompoundStaticSupports(dirtyAsm, worldTime, deltaTime, queuedUpdates);
				} else {
					reprojectSingleStaticSupports(dirtyRoot, worldTime, deltaTime, queuedUpdates);
				}
			}
		} finally {
			inStaticPostPass = false;
		}
	}

	/**
	 * Re-resolves all solid static support contacts for a standalone physical {@code object} during
	 * the static-support post-pass using its updated velocity and newly transmitted load.
	 *
	 * @param object        standalone physical body
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param deltaTime     step duration in seconds
	 * @param queuedUpdates optional deferred update queue
	 */
	private void reprojectSingleStaticSupports(WWObject object, long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
		BodyState b = usingGlobalPipeline ? getBodyByObject(object) : null;
		if (b != null) {
			loadBodyToScratch(b);
			totalForce.zero();
			totalTorque.zero();
			spinDampedRoots.clear();

			int mSize = b.staticManifolds.size();
			for (int k = 0; k < mSize; k++) {
				ContactManifold m = b.staticManifolds.get(k);
				MemberContact mc = m.primary;
				mc.overlapPoint.copyInto(overlapPoint);
				mc.overlapVector.copyInto(overlapVector);
				m.unitNormal.copyInto(unitOverlapVector);
				mc.position2.copyInto(position2);
				mc.originalPosition2.copyInto(originalPosition2);
				mc.rotation2.copyInto(rotation2);
				mc.root2Pos.copyInto(root2Pos);
				mc.root2Rot.copyInto(root2Rot);
				if (!spinDampedRoots.contains(mc.object2)) {
					spinDampedRoots.add(mc.object2);
				}
				resolveSolidContact(mc.member, mc.object2, mc.asm2, worldTime, deltaTime, mc.cachedRayDepth, true, m);
			}

			velocity.x += totalForce.x * deltaTime;
			velocity.y += totalForce.y * deltaTime;
			velocity.z += totalForce.z * deltaTime;
			angularVelocity.x += totalTorque.x * deltaTime;
			angularVelocity.y += totalTorque.y * deltaTime;
			angularVelocity.z += totalTorque.z * deltaTime;

			applyRotationFreedom(angularVelocity, object, rotation);
			if (b.hasComOffset) {
				w1Rad.set(angularVelocity).scale(1.0f / FastMath.TODEGREES);
				tempCross.set(w1Rad).cross(comOffset1);
				velocity.subtract(tempCross);
				if (!object.freedomMoveX || !object.freedomMoveY || !object.freedomMoveZ) {
					applyMovementFreedom(velocity, object, rotation);
				}
				velocity.add(tempCross);
			} else if (!object.freedomMoveX || !object.freedomMoveY || !object.freedomMoveZ) {
				applyMovementFreedom(velocity, object, rotation);
			}
			velocity.copyInto(b.vel);
			angularVelocity.copyInto(b.angVel);
			return;
		}

		long originalLastMoveTime = object.lastMoveTime;
		object.getAbsolutePosition(position, worldTime);
		object.getAbsoluteRotation(rotation, worldTime);
		object.getVelocity(velocity);
		object.getAngularVelocity(angularVelocity);

		position.copyInto(originalPosition);
		rotation.copyInto(originalRotation);
		velocity.copyInto(originalVelocity);
		angularVelocity.copyInto(originalAngularVelocity);

		object.getCenterOfMass(localCom1);
		boolean hasComOffset1 = !localCom1.isZero();
		if (hasComOffset1) {
			comOffset1.set(localCom1);
			rotation.rotateVector(comOffset1);
			com1.set(position).add(comOffset1);
			w1Rad.set(angularVelocity).scale(1.0f / FastMath.TODEGREES);
			tempCross.set(w1Rad).cross(comOffset1);
			velocity.add(tempCross);
		} else {
			comOffset1.zero();
			com1.set(position);
		}
		com1.copyInto(originalCom1);

		totalForce.zero();
		totalTorque.zero();
		spinDampedRoots.clear();

		int nsize = newCollidedObjects.size();
		for (int k = 0; k < nsize; k++) {
			ObjectCollision c = newCollidedObjects.get(k);
			if (c.firstObject == object && c.secondObject != null && !c.secondObject.physical
					&& c.secondObject.solid && !c.secondObject.deleted && !c.overlapVector.isZero()) {
				WWObject object2 = c.secondObject;
				object2.getAbsolutePosition(position2, worldTime);
				object2.getAbsoluteRotation(rotation2, worldTime);
				position2.copyInto(originalPosition2);
				position2.copyInto(root2Pos);
				rotation2.copyInto(root2Rot);

				if (c.hasLocalOverlapPoint) {
					overlapPoint.set(c.localOverlapPoint);
					rotation.rotateVector(overlapPoint);
					overlapPoint.add(position);
				} else {
					position.copyInto(overlapPoint);
				}
				unitOverlapVector.set(c.overlapVector).normalize();
				overlapVector.set(unitOverlapVector).scale(0.0001f);
				if (!spinDampedRoots.contains(object2)) {
					spinDampedRoots.add(object2);
				}
				resolveSolidContact(object, object2, null, worldTime, deltaTime, -1.0f, true, null);
			}
		}

		velocity.x += totalForce.x * deltaTime;
		velocity.y += totalForce.y * deltaTime;
		velocity.z += totalForce.z * deltaTime;
		angularVelocity.x += totalTorque.x * deltaTime;
		angularVelocity.y += totalTorque.y * deltaTime;
		angularVelocity.z += totalTorque.z * deltaTime;

		applyRotationFreedom(angularVelocity, object, rotation);
		if (hasComOffset1) {
			w1Rad.set(angularVelocity).scale(1.0f / FastMath.TODEGREES);
			tempCross.set(w1Rad).cross(comOffset1);
			velocity.subtract(tempCross);
		}
		if (!object.freedomMoveX || !object.freedomMoveY || !object.freedomMoveZ) {
			applyMovementFreedom(velocity, object, rotation);
		}

		if (object.lastMoveTime == originalLastMoveTime && (!velocity.equals(originalVelocity) || !angularVelocity.equals(originalAngularVelocity))) {
			if (queueUpdates) {
				queuedUpdates.add(new QueuedUpdate(object, originalPosition.clone(), originalRotation.clone(), velocity.clone(), angularVelocity.clone(), worldTime));
			} else {
				setObjectOrientationFromAbsolute(object, originalPosition, originalRotation, velocity, angularVelocity, worldTime, null);
			}
		}
	}

	/**
	 * Re-resolves all solid static support contact manifolds for a glued compound assembly {@code asm}
	 * during the static-support post-pass using its updated velocity and newly transmitted load.
	 *
	 * @param asm           glued compound assembly
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param deltaTime     step duration in seconds
	 * @param queuedUpdates optional deferred update queue
	 */
	private void reprojectCompoundStaticSupports(GluedAssembly asm, long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
		WWObject root = asm.root;
		BodyState b = usingGlobalPipeline ? getBodyByObject(root) : null;
		if (b != null) {
			loadBodyToScratch(b);
			totalForce.zero();
			totalTorque.zero();
			spinDampedRoots.clear();

			int mSize = b.staticManifolds.size();
			for (int k = 0; k < mSize; k++) {
				ContactManifold m = b.staticManifolds.get(k);
				groupContacts.clear();
				for (int g = 0; g < m.members.size(); g++) {
					groupContacts.add(m.members.get(g));
				}
				if (!spinDampedRoots.contains(m.primary.root2)) {
					spinDampedRoots.add(m.primary.root2);
				}
				resolveCompoundContactGroup(asm, groupContacts, worldTime, deltaTime, m);
			}

			velocity.x += totalForce.x * deltaTime;
			velocity.y += totalForce.y * deltaTime;
			velocity.z += totalForce.z * deltaTime;
			angularVelocity.x += totalTorque.x * deltaTime;
			angularVelocity.y += totalTorque.y * deltaTime;
			angularVelocity.z += totalTorque.z * deltaTime;

			float invDeg = 1.0f / FastMath.TODEGREES;
			applyRotationFreedom(angularVelocity, root, rotation);
			if (b.hasComOffset) {
				w1Rad.set(angularVelocity).scale(invDeg);
				tempCross.set(w1Rad).cross(comOffset1);
				velocity.subtract(tempCross);
				if (!root.freedomMoveX || !root.freedomMoveY || !root.freedomMoveZ) {
					applyMovementFreedom(velocity, root, rotation);
				}
				velocity.add(tempCross);
			} else if (!root.freedomMoveX || !root.freedomMoveY || !root.freedomMoveZ) {
				applyMovementFreedom(velocity, root, rotation);
			}
			velocity.copyInto(b.vel);
			angularVelocity.copyInto(b.angVel);
			return;
		}

		long originalLastMoveTime = root.lastMoveTime;
		root.getAbsolutePosition(position, worldTime);
		root.getAbsoluteRotation(rotation, worldTime);
		root.getVelocity(velocity);
		root.getAngularVelocity(angularVelocity);

		position.copyInto(originalPosition);
		rotation.copyInto(originalRotation);
		velocity.copyInto(originalVelocity);
		angularVelocity.copyInto(originalAngularVelocity);

		float invDeg = 1.0f / FastMath.TODEGREES;
		boolean hasComOffset1 = !asm.compoundLocalCom.isZero();
		if (hasComOffset1) {
			comOffset1.set(asm.compoundLocalCom);
			rotation.rotateVector(comOffset1);
			com1.set(position).add(comOffset1);
			w1Rad.set(angularVelocity).scale(invDeg);
			tempCross.set(w1Rad).cross(comOffset1);
			velocity.add(tempCross);
		} else {
			comOffset1.zero();
			com1.set(position);
		}
		com1.copyInto(originalCom1);

		totalForce.zero();
		totalTorque.zero();
		recycleMemberContacts();

		int memberCount = asm.members.size();
		int nsize = newCollidedObjects.size();
		for (int k = 0; k < nsize; k++) {
			ObjectCollision c = newCollidedObjects.get(k);
			if (c.secondObject != null && !c.secondObject.physical && c.secondObject.solid
					&& !c.secondObject.deleted && !c.overlapVector.isZero()
					&& isBodyMember(c.firstObject, root, asm)) {
				int mIdx = -1;
				for (int m = 0; m < memberCount; m++) {
					if (asm.members.get(m) == c.firstObject) {
						mIdx = m;
						break;
					}
				}
				if (mIdx < 0) {
					continue;
				}
				computeMemberWorldPose(asm, mIdx, position, rotation, memberPos, memberRot, memberCom);
				WWObject object2 = c.secondObject;
				object2.getAbsolutePosition(position2, worldTime);
				object2.getAbsoluteRotation(rotation2, worldTime);

				MemberContact mc = obtainMemberContact();
				mc.member = c.firstObject;
				memberPos.copyInto(mc.memberPos);
				memberRot.copyInto(mc.memberRot);
				memberCom.copyInto(mc.memberCom);
				mc.object2 = object2;
				mc.asm2 = null;
				mc.root2 = object2;
				position2.copyInto(mc.position2);
				position2.copyInto(mc.originalPosition2);
				rotation2.copyInto(mc.rotation2);
				position2.copyInto(mc.root2Pos);
				rotation2.copyInto(mc.root2Rot);
				if (c.hasLocalOverlapPoint) {
					mc.overlapPoint.set(c.localOverlapPoint);
					memberRot.rotateVector(mc.overlapPoint);
					mc.overlapPoint.add(memberPos);
				} else {
					memberPos.copyInto(mc.overlapPoint);
				}
				mc.unitNormal.set(c.overlapVector).normalize();
				mc.overlapVector.set(mc.unitNormal).scale(0.0001f);
				mc.cachedRayDepth = -1.0f;
				mc.restingContact = true;
				mc.grouped = false;
				memberContacts.add(mc);
			}
		}

		int contactCount = memberContacts.size();
		if (contactCount > 0) {
			spinDampedRoots.clear();
			for (int c = 0; c < contactCount; c++) {
				MemberContact seed = memberContacts.get(c);
				if (seed.grouped) {
					continue;
				}
				groupContacts.clear();
				groupContacts.add(seed);
				seed.grouped = true;
				if (!spinDampedRoots.contains(seed.root2)) {
					spinDampedRoots.add(seed.root2);
				}
				for (int c2 = c + 1; c2 < contactCount; c2++) {
					MemberContact other = memberContacts.get(c2);
					if (other.grouped) {
						continue;
					}
					if (seed.unitNormal.dot(other.unitNormal) > 0.99f) {
						boolean sameSupport = (seed.root2 == other.root2);
						if (!sameSupport) {
							WWVector v1 = seed.root2.getVelocity();
							WWVector v2 = other.root2.getVelocity();
							if (Math.abs(v1.x - v2.x) < 1e-3f && Math.abs(v1.y - v2.y) < 1e-3f && Math.abs(v1.z - v2.z) < 1e-3f) {
								sameSupport = true;
							}
						}
						if (sameSupport) {
							groupContacts.add(other);
							other.grouped = true;
						}
					}
				}
				resolveCompoundContactGroup(asm, groupContacts, worldTime, deltaTime, null);
			}
		}

		velocity.x += totalForce.x * deltaTime;
		velocity.y += totalForce.y * deltaTime;
		velocity.z += totalForce.z * deltaTime;
		angularVelocity.x += totalTorque.x * deltaTime;
		angularVelocity.y += totalTorque.y * deltaTime;
		angularVelocity.z += totalTorque.z * deltaTime;

		applyRotationFreedom(angularVelocity, root, rotation);
		if (hasComOffset1) {
			w1Rad.set(angularVelocity).scale(invDeg);
			tempCross.set(w1Rad).cross(comOffset1);
			velocity.subtract(tempCross);
		}
		if (!root.freedomMoveX || !root.freedomMoveY || !root.freedomMoveZ) {
			applyMovementFreedom(velocity, root, rotation);
		}

		if (root.lastMoveTime == originalLastMoveTime && (!velocity.equals(originalVelocity) || !angularVelocity.equals(originalAngularVelocity))) {
			if (queueUpdates) {
				queuedUpdates.add(new QueuedUpdate(root, originalPosition.clone(), originalRotation.clone(), velocity.clone(), angularVelocity.clone(), worldTime));
			} else {
				setObjectOrientationFromAbsolute(root, originalPosition, originalRotation, velocity, angularVelocity, worldTime, asm);
			}
		}
	}

	/**
	 * Marks {@code root} as processed for the current frame and loads its incoming transmitted
	 * load vector into {@link #remainingTransLoad}.
	 *
	 * @param root active body root object
	 */
	private void loadRemainingTransmittedLoad(WWObject root) {
		int id = (root != null) ? root.getId() : -1;
		if (id >= 0 && id < transLoadCount) {
			bodyProcessedThisFrame[id] = true;
			remainingTransLoad.set(currTransLoadX[id], currTransLoadY[id], currTransLoadZ[id]);
		} else {
			remainingTransLoad.zero();
		}
	}

	/**
	 * Projects and consumes the positive component of {@link #remainingTransLoad} along {@code normal},
	 * converting from momentum units to velocity-impulse units via {@code invMass1}.
	 *
	 * @param normal   unit contact normal pointing into the supporting surface
	 * @param invMass1 reciprocal effective mass of the supported body
	 * @return transmitted normal velocity impulse {@code deltaV_n >= 0}
	 */
	private float consumeTransmittedLoadAlong(WWVector normal, float invMass1) {
		float proj = remainingTransLoad.dot(normal);
		if (proj <= 0.000001f) {
			return 0.0f;
		}
		remainingTransLoad.x -= proj * normal.x;
		remainingTransLoad.y -= proj * normal.y;
		remainingTransLoad.z -= proj * normal.z;
		return proj * invMass1;
	}

	/**
	 * Records a momentum impulse blocked by static supports on {@code root2} into either
	 * {@code currTransLoad*} (if {@code root2} has not been processed yet this frame) or
	 * {@code nextTransLoad*} (for next frame / static post-pass).
	 *
	 * @param root2          receiving physical body root
	 * @param blockedImpulse blocked impulse vector in momentum units ({@code mass * deltaV})
	 */
	private void addTransmittedLoadVector(WWObject root2, WWVector blockedImpulse) {
		if (root2 == null || !root2.physical) {
			return;
		}
		int id = root2.getId();
		if (id < 0 || id >= transLoadCount) {
			return;
		}
		if (blockedImpulse.x * blockedImpulse.x + blockedImpulse.y * blockedImpulse.y + blockedImpulse.z * blockedImpulse.z <= 1e-10f) {
			return;
		}
		if (!bodyProcessedThisFrame[id]) {
			currTransLoadX[id] += blockedImpulse.x;
			currTransLoadY[id] += blockedImpulse.y;
			currTransLoadZ[id] += blockedImpulse.z;
		} else {
			nextTransLoadX[id] += blockedImpulse.x;
			nextTransLoadY[id] += blockedImpulse.y;
			nextTransLoadZ[id] += blockedImpulse.z;
		}
	}

	/**
	 * Computes the world-space external translational acceleration (gravity plus velocity-clamped
	 * thrust) acting on physical body {@code root2} (or mass-weighted across its compound assembly
	 * {@code asm2}).
	 *
	 * @param root2    physical body root
	 * @param asm2     compound assembly owning {@code root2}, or {@code null} if standalone
	 * @param root2Rot world orientation quaternion of {@code root2}
	 * @param vel2     current world-space linear velocity of {@code root2} (m/s)
	 * @param outAccel destination vector receiving net external acceleration (m/s^2)
	 */
	private void computeBodyExternalAccel(WWObject root2, GluedAssembly asm2, WWQuaternion root2Rot, WWVector vel2, WWVector outAccel) {
		outAccel.zero();
		if (asm2 == null) {
			WWVector thrust2 = root2.getThrust();
			if (!thrust2.isZero()) {
				obj2ThrustTmp.set(thrust2);
				root2Rot.rotateVector(obj2ThrustTmp);
				obj2ThrustVelTmp.set(root2.getThrustVelocity());
				root2Rot.rotateVector(obj2ThrustVelTmp);
				if (obj2ThrustVelTmp.x > 0 && vel2.x > obj2ThrustVelTmp.x) {
					obj2ThrustTmp.x = 0.0f;
				} else if (obj2ThrustVelTmp.x < 0 && vel2.x < obj2ThrustVelTmp.x) {
					obj2ThrustTmp.x = 0.0f;
				}
				if (obj2ThrustVelTmp.y > 0 && vel2.y > obj2ThrustVelTmp.y) {
					obj2ThrustTmp.y = 0.0f;
				} else if (obj2ThrustVelTmp.y < 0 && vel2.y < obj2ThrustVelTmp.y) {
					obj2ThrustTmp.y = 0.0f;
				}
				if (obj2ThrustVelTmp.z > 0 && vel2.z > obj2ThrustVelTmp.z) {
					obj2ThrustTmp.z = 0.0f;
				} else if (obj2ThrustVelTmp.z < 0 && vel2.z < obj2ThrustVelTmp.z) {
					obj2ThrustTmp.z = 0.0f;
				}
				outAccel.add(obj2ThrustTmp);
			}
			if (root2.getDensity() > 0.0f) {
				outAccel.z -= world.getGravity();
			}
		} else {
			int memberCount = asm2.members.size();
			boolean anyDensity = asm2.hasAnyMass;
			for (int m = 0; m < memberCount; m++) {
				WWObject member = asm2.members.get(m);
				if (!member.physical) {
					continue;
				}
				if (!anyDensity && member.getDensity() > 0.0f) {
					anyDensity = true;
				}
				WWVector mThrust = member.getThrust();
				if (!mThrust.isZero()) {
					WWQuaternion mRelRot = asm2.relRotations.get(m);
					obj2ThrustTmp.set(mThrust);
					mRelRot.rotateVector(obj2ThrustTmp);
					root2Rot.rotateVector(obj2ThrustTmp);
					obj2ThrustVelTmp.set(member.getThrustVelocity());
					mRelRot.rotateVector(obj2ThrustVelTmp);
					root2Rot.rotateVector(obj2ThrustVelTmp);
					if (obj2ThrustVelTmp.x > 0 && vel2.x > obj2ThrustVelTmp.x) {
						obj2ThrustTmp.x = 0.0f;
					} else if (obj2ThrustVelTmp.x < 0 && vel2.x < obj2ThrustVelTmp.x) {
						obj2ThrustTmp.x = 0.0f;
					}
					if (obj2ThrustVelTmp.y > 0 && vel2.y > obj2ThrustVelTmp.y) {
						obj2ThrustTmp.y = 0.0f;
					} else if (obj2ThrustVelTmp.y < 0 && vel2.y < obj2ThrustVelTmp.y) {
						obj2ThrustTmp.y = 0.0f;
					}
					if (obj2ThrustVelTmp.z > 0 && vel2.z > obj2ThrustVelTmp.z) {
						obj2ThrustTmp.z = 0.0f;
					} else if (obj2ThrustVelTmp.z < 0 && vel2.z < obj2ThrustVelTmp.z) {
						obj2ThrustTmp.z = 0.0f;
					}
					float mMass = member.getMass();
					float weight = (asm2.hasAnyMass && mMass > 0.0001f) ? (mMass / asm2.totalMass) : 1.0f;
					obj2ThrustTmp.scale(weight);
					outAccel.add(obj2ThrustTmp);
				}
			}
			if (anyDensity) {
				outAccel.z -= world.getGravity();
			}
		}
	}

	/**
	 * Computes the world-space minimum and maximum Z bounds of {@code obj} at pose {@code (pos, rot)}
	 * using directional support-point queries (falling back to {@code +/- 0.5 * size.z}).
	 *
	 * @param obj       object whose vertical extent is queried
	 * @param pos       world origin of {@code obj}
	 * @param rot       world orientation of {@code obj}
	 * @param outMinMax 2-element array receiving {@code [zMin, zMax]}
	 */
	private void getWorldZBounds(WWObject obj, WWVector pos, WWQuaternion rot, float[] outMinMax) {
		suppLocalDir.set(0.0f, 0.0f, 1.0f);
		rot.antirotateVector(suppLocalDir);
		if (obj.getSupportPoint(suppLocalDir, suppLocalPt)) {
			rot.rotateVector(suppLocalPt);
			outMinMax[1] = pos.z + suppLocalPt.z;
		} else {
			outMinMax[1] = pos.z + 0.5f * obj.size.z;
		}
		suppLocalDir.set(0.0f, 0.0f, -1.0f);
		rot.antirotateVector(suppLocalDir);
		if (obj.getSupportPoint(suppLocalDir, suppLocalPt)) {
			rot.rotateVector(suppLocalPt);
			outMinMax[0] = pos.z + suppLocalPt.z;
		} else {
			outMinMax[0] = pos.z - 0.5f * obj.size.z;
		}
	}

	/**
	 * Applies orientation-aware Archimedes buoyancy at the true submerged center of buoyancy
	 * (including depth-compressed fluid density and buoyant righting torque about {@code bodyRoot}'s
	 * center of mass), along with analytically integrated linear+quadratic translational and
	 * rotational fluid drag so high friction or large time steps remain unconditionally stable.
	 *
	 * @param shape     solid member immersed in {@code fluid}
	 * @param bodyRoot  physical body root receiving the resulting force and torque
	 * @param asm       compound assembly owning {@code bodyRoot}, or {@code null} if standalone
	 * @param shapePos  world origin position of {@code shape}
	 * @param shapeRot  world orientation quaternion of {@code shape}
	 * @param fluid     non-solid fluid object
	 * @param fluidPos  world origin position of {@code fluid}
	 * @param fluidRot  world orientation quaternion of {@code fluid}
	 * @param bodyMass  total mass of {@code bodyRoot}'s rigid body
	 * @param worldTime simulation timestamp in milliseconds
	 * @param deltaTime step duration in seconds
	 */
	private void applyFluidBuoyancyAndDrag(WWObject shape, WWObject bodyRoot, GluedAssembly asm,
	                                       WWVector shapePos, WWQuaternion shapeRot,
	                                       WWObject fluid, WWVector fluidPos, WWQuaternion fluidRot,
	                                       float bodyMass, long worldTime, float deltaTime) {
		float shapeVol = shape.getVolume();
		if (shapeVol <= 1e-7f) {
			return;
		}
		getWorldZBounds(fluid, fluidPos, fluidRot, fluidBoundsTemp);
		float liquidBottom = fluidBoundsTemp[0];
		float liquidTop = fluidBoundsTemp[1];
		if (liquidTop <= liquidBottom) {
			return;
		}

		// Express world +Z in shape's local frame and compute submerged volume and centroid
		suppLocalDir.set(0.0f, 0.0f, 1.0f);
		shapeRot.antirotateVector(suppLocalDir);
		float hMin = liquidBottom - shapePos.z;
		float hMax = liquidTop - shapePos.z;
		float submergedVolume = shape.getSubmergedProperties(suppLocalDir, hMin, hMax, localCob);
		if (submergedVolume <= 1e-7f) {
			return;
		}
		float submergedFraction = Math.min(1.0f, submergedVolume / shapeVol);

		cobWorld.set(localCob);
		shapeRot.rotateVector(cobWorld);
		cobWorld.add(shapePos);

		float depth = Math.max(0.0f, liquidTop - cobWorld.z);
		float exponent = (float) Math.min(20.0, 0.0000325f * world.getGravity() * depth);
		float effectiveLiquidDensity = (float) (fluid.getDensity() * Math.exp(exponent));
		if (effectiveLiquidDensity <= 0.0f) {
			return;
		}

		// 1. Archimedes buoyancy force and righting torque about body COM
		rBuoy.set(cobWorld).subtract(com1);
		if (bodyMass > 1e-6f) {
			float buoyancyAccel = world.getGravity() * (effectiveLiquidDensity * submergedVolume) / bodyMass;
			totalForce.z += buoyancyAccel;
			if (!rBuoy.isZero()) {
				tempCross.set(rBuoy.y * buoyancyAccel, -rBuoy.x * buoyancyAccel, 0.0f);
				if (!tempCross.isZero()) {
					applyBodyInverseInertia(tempCross, bodyRoot, asm, rotation, tempAngDelta);
					totalTorque.x += tempAngDelta.x * FastMath.TODEGREES;
					totalTorque.y += tempAngDelta.y * FastMath.TODEGREES;
					totalTorque.z += tempAngDelta.z * FastMath.TODEGREES;
				}
			}
		}

		// 2. Mass-, size-, and area-dependent linear + quadratic fluid drag (analytical Bernoulli integration)
		float friction = FastMath.min(shape.friction, fluid.friction);
		if (friction <= 0.0f) {
			return;
		}
		float effectiveMass = (bodyMass > 1e-6f) ? bodyMass : shapeVol;
		float sqrtRhoFluid = (float) Math.sqrt(effectiveLiquidDensity);

		float invDeg = 1.0f / FastMath.TODEGREES;
		curWRad.set(
				(angularVelocity.x + dragTorqueAccum.x * deltaTime) * invDeg,
				(angularVelocity.y + dragTorqueAccum.y * deltaTime) * invDeg,
				(angularVelocity.z + dragTorqueAccum.z * deltaTime) * invDeg
		);

		// Linear fluid drag evaluated at center of buoyancy
		tempCross.set(curWRad).cross(rBuoy);
		getWorldVelocityAt(fluid, cobWorld, worldTime, obj2WorldVel);
		relativeVelocity.set(
				obj2WorldVel.x - (velocity.x + dragForceAccum.x * deltaTime + tempCross.x),
				obj2WorldVel.y - (velocity.y + dragForceAccum.y * deltaTime + tempCross.y),
				obj2WorldVel.z - (velocity.z + dragForceAccum.z * deltaTime + tempCross.z)
		);
		float relSpeed = relativeVelocity.length();
		if (relSpeed > 1e-6f) {
			slipDir.set(relativeVelocity).scale(1.0f / relSpeed);
			flowLocalDir.set(slipDir);
			shapeRot.antirotateVector(flowLocalDir);
			float projArea = shape.getProjectedArea(flowLocalDir);
			float submergedArea = submergedFraction * projArea;
			if (submergedArea > 1e-7f) {
				float kLin = (6.0f * friction * sqrtRhoFluid * (float) Math.sqrt(submergedArea)) / effectiveMass;
				float kQuad = (effectiveLiquidDensity * friction * submergedArea) / effectiveMass;
				float effScale = 1.0f;
				if (!rBuoy.isZero()) {
					tempCross.set(rBuoy).cross(slipDir);
					applyBodyInverseInertia(tempCross, bodyRoot, asm, rotation, tempInvInertia);
					float kRot = Math.max(0.0f, tempCross.dot(tempInvInertia));
					effScale += kRot;
				}
				double x = (double) (kLin * effScale) * deltaTime;
				double expNegX = Math.exp(-x);
				double phi = (x > 1e-4) ? (-Math.expm1(-x) / x) : (1.0 - 0.5 * x + x * x / 6.0);
				double decay = expNegX / (1.0 + (double) (kQuad * effScale) * relSpeed * deltaTime * phi);
				float accelMag = (float) (((1.0 - decay) * relSpeed) / (effScale * deltaTime));
				float ax = slipDir.x * accelMag;
				float ay = slipDir.y * accelMag;
				float az = slipDir.z * accelMag;
				totalForce.add(ax, ay, az);
				dragForceAccum.add(ax, ay, az);

				if (!rBuoy.isZero()) {
					tempCross.set(rBuoy).cross(ax, ay, az);
					if (!tempCross.isZero()) {
						applyBodyInverseInertia(tempCross, bodyRoot, asm, rotation, tempAngDelta);
						float tx = tempAngDelta.x * FastMath.TODEGREES;
						float ty = tempAngDelta.y * FastMath.TODEGREES;
						float tz = tempAngDelta.z * FastMath.TODEGREES;
						totalTorque.add(tx, ty, tz);
						dragTorqueAccum.add(tx, ty, tz);
					}
				}
			}
		}

		// 3. Rotational fluid drag (damping spin in place, scaled by body inertia, size, and fluid density)
		curWRad.set(
				(angularVelocity.x + dragTorqueAccum.x * deltaTime) * invDeg,
				(angularVelocity.y + dragTorqueAccum.y * deltaTime) * invDeg,
				(angularVelocity.z + dragTorqueAccum.z * deltaTime) * invDeg
		);
		float wMagRad = curWRad.length();
		if (wMagRad > 1e-6f) {
			slipDir.set(curWRad).scale(1.0f / wMagRad);
			applyBodyInverseInertia(slipDir, bodyRoot, asm, rotation, tempInvInertia);
			float invInertiaProj = slipDir.dot(tempInvInertia);
			if (invInertiaProj > 1e-6f) {
				float rGyr = (float) (1.0 / Math.sqrt(invInertiaProj));
				buildTangentBasis(slipDir, slipDir, fluidAxis1, fluidAxis2);
				flowLocalDir.set(fluidAxis1);
				shapeRot.antirotateVector(flowLocalDir);
				float a1 = shape.getProjectedArea(flowLocalDir);
				flowLocalDir.set(fluidAxis2);
				shapeRot.antirotateVector(flowLocalDir);
				float a2 = shape.getProjectedArea(flowLocalDir);
				float sweepArea = 0.5f * (a1 + a2) * submergedFraction;
				if (sweepArea > 1e-7f) {
					float kAngLin = (6.0f * friction * sqrtRhoFluid * (float) Math.sqrt(sweepArea)) / effectiveMass;
					float kAngQuad = (effectiveLiquidDensity * friction * sweepArea * rGyr * 2.5f) / effectiveMass;
					double ax = (double) kAngLin * deltaTime;
					double aExpNegX = Math.exp(-ax);
					double aPhi = (ax > 1e-4) ? (-Math.expm1(-ax) / ax) : (1.0 - 0.5 * ax + ax * ax / 6.0);
					double angDecay = aExpNegX / (1.0 + (double) kAngQuad * wMagRad * deltaTime * aPhi);
					float decelScale = -(float) ((1.0 - angDecay) / deltaTime);
					float tx = curWRad.x * FastMath.TODEGREES * decelScale;
					float ty = curWRad.y * FastMath.TODEGREES * decelScale;
					float tz = curWRad.z * FastMath.TODEGREES * decelScale;
					totalTorque.add(tx, ty, tz);
					dragTorqueAccum.add(tx, ty, tz);
				}
			}
		}
	}

	/**
	 * Restricts a world-space angular velocity vector {@code angularVel} in place according to
	 * {@code object}'s local rotational freedoms ({@code freedomRotateX/Y/Z}).
	 *
	 * @param angularVel world-space angular velocity vector to clamp in place
	 * @param object     object defining local rotational freedoms
	 * @param rot        world orientation quaternion of {@code object}
	 */
	private void applyRotationFreedom(WWVector angularVel, WWObject object, WWQuaternion rot) {
		if (object.freedomRotateX && object.freedomRotateY && object.freedomRotateZ) {
			return;
		}
		if (!object.freedomRotateX && !object.freedomRotateY && !object.freedomRotateZ) {
			angularVel.zero();
			return;
		}
		if (angularVel.isZero()) {
			return;
		}
		WWObject.antiRotate(angularVel, rot);
		if (!object.freedomRotateX) {
			angularVel.x = 0.0f;
		}
		if (!object.freedomRotateY) {
			angularVel.y = 0.0f;
		}
		if (!object.freedomRotateZ) {
			angularVel.z = 0.0f;
		}
		WWObject.rotate(angularVel, rot);
	}

	/**
	 * Applies the world-space inverse principal inertia tensor (per unit mass) of {@code object}
	 * to angular impulse {@code vec}, writing {@code I^-1 * vec} into {@code out}. Uses the
	 * shape's true moment of inertia (falling back to unit inertia when mass is zero), rotated
	 * into world space and respecting rotational freedoms ({@code freedomRotateX/Y/Z}).
	 *
	 * @param vec    world-space angular impulse vector
	 * @param object standalone body object
	 * @param rot    world orientation quaternion of {@code object}
	 * @param out    destination vector receiving {@code I^-1 * vec}
	 */
	private void applyInverseInertia(WWVector vec, WWObject object, WWQuaternion rot, WWVector out) {
		out.set(vec);
		if (out.isZero()) {
			return;
		}
		rot.antirotateVector(out);
		float mass = object.getMass();
		if (mass > 0.0001f) {
			object.getMomentOfInertia(tempInertia);
			tempInertia.scale(1.0f / mass);
		} else {
			object.getUnitMomentOfInertia(tempInertia);
		}
		float kx = Math.max(tempInertia.x, 0.0001f);
		float ky = Math.max(tempInertia.y, 0.0001f);
		float kz = Math.max(tempInertia.z, 0.0001f);
		out.x = object.freedomRotateX ? (out.x / kx) : 0.0f;
		out.y = object.freedomRotateY ? (out.y / ky) : 0.0f;
		out.z = object.freedomRotateZ ? (out.z / kz) : 0.0f;
		rot.rotateVector(out);
	}

	/**
	 * Finds the distance from {@code rayOrigin} along {@code unitDir} to the outermost solid boundary
	 * of {@code object} (whose origin is {@code objPos}) using {@code getPenetration}.
	 * <p>
	 * When {@code rayOrigin} itself lies in free space (such as inside a hollow cavity or torus hole),
	 * probes near the directional support boundary, ellipsoid approximation, and uniformly spaced ray
	 * samples before running a 16-step bisection to locate the outer exit surface.
	 *
	 * @param object    target object to ray-probe
	 * @param objPos    world origin of {@code object}
	 * @param rayOrigin world-space starting point of the ray
	 * @param rot       world orientation quaternion of {@code object}
	 * @param worldTime simulation timestamp in milliseconds
	 * @param unitDir   normalized ray direction in world space
	 * @param maxDist   maximum search distance along {@code unitDir}
	 * @return distance along {@code unitDir} to the outermost surface, or {@code -1.0f} if no solid intersection is found
	 */
	private float findSurfaceDistance(WWObject object, WWVector objPos, WWVector rayOrigin, WWQuaternion rot, long worldTime, WWVector unitDir, float maxDist) {
		probePoint.set(rayOrigin);
		object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
		float lo = 0.0f;
		if (probePen.isZero()) {
			// rayOrigin may be inside a hollow cavity or torus hole; probe near the support-point boundary along the ray first
			boolean foundSolid = false;
			suppLocalDir.set(unitDir);
			rot.antirotateVector(suppLocalDir);
			if (object.getSupportPoint(suppLocalDir, suppLocalPt)) {
				rot.rotateVector(suppLocalPt);
				suppLocalPt.add(objPos);
				float sSup = (suppLocalPt.x - rayOrigin.x) * unitDir.x
						+ (suppLocalPt.y - rayOrigin.y) * unitDir.y
						+ (suppLocalPt.z - rayOrigin.z) * unitDir.z;
				float[] epsList = {0.0005f, 0.002f, 0.008f};
				for (int k = 0; k < epsList.length; k++) {
					float d = sSup - epsList[k];
					if (d > 0.0f && d < maxDist) {
						probePoint.set(
								rayOrigin.x + unitDir.x * d,
								rayOrigin.y + unitDir.y * d,
								rayOrigin.z + unitDir.z * d
						);
						object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							lo = d;
							foundSolid = true;
							break;
						}
					}
				}
			}
			if (!foundSolid && object.size.x > 0.0f && object.size.y > 0.0f && object.size.z > 0.0f) {
				probeTemp.set(unitDir);
				rot.antirotateVector(probeTemp);
				float hx = 0.5f * object.size.x;
				float hy = 0.5f * object.size.y;
				float hz = 0.5f * object.size.z;
				float ux = probeTemp.x / hx;
				float uy = probeTemp.y / hy;
				float uz = probeTemp.z / hz;
				float denomSq = ux * ux + uy * uy + uz * uz;
				if (denomSq > 1e-8f) {
					float rEllip = (float) (0.998 / Math.sqrt(denomSq));
					if (rEllip < maxDist) {
						probePoint.set(
								rayOrigin.x + unitDir.x * rEllip,
								rayOrigin.y + unitDir.y * rEllip,
								rayOrigin.z + unitDir.z * rEllip
						);
						object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							lo = rEllip;
							foundSolid = true;
						}
					}
				}
			}
			if (!foundSolid) {
				final int steps = 32;
				for (int s = steps - 1; s >= 1; s--) {
					float d = maxDist * ((float) s / steps);
					probePoint.set(
							rayOrigin.x + unitDir.x * d,
							rayOrigin.y + unitDir.y * d,
							rayOrigin.z + unitDir.z * d
					);
					object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
					if (!probePen.isZero()) {
						lo = d;
						foundSolid = true;
						break;
					}
				}
			}
			if (!foundSolid) {
				return -1.0f;
			}
		}
		float hi = maxDist;
		for (int iter = 0; iter < 16; iter++) {
			float mid = 0.5f * (lo + hi);
			probePoint.set(
					rayOrigin.x + unitDir.x * mid,
					rayOrigin.y + unitDir.y * mid,
					rayOrigin.z + unitDir.z * mid
			);
			object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		return lo;
	}

	/**
	 * Finds how far {@code object} (whose origin is {@code objPos}) extends from an interior base
	 * point {@code (baseX, baseY, baseZ)} along {@code tangentDir} using a 10-step binary search.
	 *
	 * @param object     target object to measure
	 * @param objPos     world origin of {@code object}
	 * @param rot        world orientation quaternion of {@code object}
	 * @param worldTime  simulation timestamp in milliseconds
	 * @param baseX      interior probe origin X
	 * @param baseY      interior probe origin Y
	 * @param baseZ      interior probe origin Z
	 * @param tangentDir normalized tangent direction to probe along
	 * @param maxExtent  upper distance bound for the binary search
	 * @return solid extent along {@code tangentDir}, or {@code 0.0f} if the base point is outside {@code object}
	 */
	private float findExtentFromPoint(WWObject object, WWVector objPos, WWQuaternion rot, long worldTime,
	                                  float baseX, float baseY, float baseZ, WWVector tangentDir, float maxExtent) {
		probePoint.set(baseX, baseY, baseZ);
		object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
		if (probePen.isZero()) {
			return 0.0f;
		}

		float lo = 0.0f;
		float hi = maxExtent;
		for (int iter = 0; iter < 10; iter++) {
			float mid = 0.5f * (lo + hi);
			probePoint.set(
					baseX + tangentDir.x * mid,
					baseY + tangentDir.y * mid,
					baseZ + tangentDir.z * mid
			);
			object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		return lo;
	}

	/**
	 * Measures the flat support extent of {@code object} (whose origin is {@code objPos}) along
	 * {@code tangentDir} starting from {@code anchorPoint}, shifted inward along {@code -normalDir}
	 * at two probe depths using Richardson extrapolation ({@code 2*w(d) - w(4*d)}).
	 * <p>
	 * Curved surfaces and pointed corners evaluate to {@code 0}; flat faces and straight edges
	 * evaluate to their true extent. When {@code pullInTangentPlane} is {@code true},
	 * {@code anchorPoint} is nudged slightly toward the {@code comCenter} ray purely in the tangent
	 * plane (and snapped outward to the boundary if strictly interior) so boundary corners start
	 * cleanly without skewing the 1:4 depth ratio.
	 *
	 * @param object             object whose support extent is measured
	 * @param objPos             world origin of {@code object}
	 * @param comCenter          world center of mass of {@code object}
	 * @param rot                world orientation quaternion of {@code object}
	 * @param worldTime          simulation timestamp in milliseconds
	 * @param anchorPoint        world-space starting anchor on or near the contact surface
	 * @param normalDir          unit outward contact normal pointing out of {@code object}
	 * @param refDepth           reference depth from {@code comCenter} to the contact plane
	 * @param tangentDir         normalized tangent direction along which extent is measured
	 * @param maxExtent          maximum extent search bound
	 * @param pullInTangentPlane whether to nudge {@code anchorPoint} slightly inward toward {@code comCenter} in the tangent plane
	 * @return measured flat support extent along {@code tangentDir}, or {@code 0.0f} for curved/point contacts
	 */
	private float measureFlatSupportExtentFromPoint(WWObject object, WWVector objPos, WWVector comCenter, WWQuaternion rot, long worldTime,
	                                                WWVector anchorPoint, WWVector normalDir, float refDepth,
	                                                WWVector tangentDir, float maxExtent, boolean pullInTangentPlane) {
		if (refDepth <= 0.0001f) {
			return 0.0f;
		}
		float delta1 = Math.max(0.002f, 0.005f * refDepth);
		float delta2 = 4.0f * delta1;
		if (delta2 >= refDepth * 0.5f) {
			delta1 = refDepth * 0.05f;
			delta2 = refDepth * 0.20f;
		}
		float ax = anchorPoint.x;
		float ay = anchorPoint.y;
		float az = anchorPoint.z;
		if (pullInTangentPlane) {
			float rx = anchorPoint.x - comCenter.x;
			float ry = anchorPoint.y - comCenter.y;
			float rz = anchorPoint.z - comCenter.z;
			float rDotN = rx * normalDir.x + ry * normalDir.y + rz * normalDir.z;
			float tx = rx - rDotN * normalDir.x;
			float ty = ry - rDotN * normalDir.y;
			float tz = rz - rDotN * normalDir.z;
			float shrink = 0.005f;
			ax -= tx * shrink;
			ay -= ty * shrink;
			az -= tz * shrink;
		}

		// If the anchor point is strictly interior to object along normalDir (for example, an interior discrete
		// edge point on a curved surface), advance it outward to the true surface boundary along normalDir so
		// Richardson extrapolation starts at w(0) = 0 and does not report a false flat base on curved surfaces.
		probePoint.set(ax, ay, az);
		object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
		if (!probePen.isZero()) {
			float outLo = 0.0f;
			float outHi = refDepth;
			probePoint.set(
					ax + normalDir.x * outHi,
					ay + normalDir.y * outHi,
					az + normalDir.z * outHi
			);
			object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
			if (probePen.isZero()) {
				for (int iter = 0; iter < 10; iter++) {
					float mid = 0.5f * (outLo + outHi);
					probePoint.set(
							ax + normalDir.x * mid,
							ay + normalDir.y * mid,
							az + normalDir.z * mid
					);
					object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
					if (!probePen.isZero()) {
						outLo = mid;
					} else {
						outHi = mid;
					}
				}
				ax += normalDir.x * outHi;
				ay += normalDir.y * outHi;
				az += normalDir.z * outHi;
			}
		}

		float w1 = findExtentFromPoint(object, objPos, rot, worldTime,
				ax - normalDir.x * delta1, ay - normalDir.y * delta1, az - normalDir.z * delta1,
				tangentDir, maxExtent);
		if (w1 <= 0.001f) {
			return 0.0f;
		}
		float w2 = findExtentFromPoint(object, objPos, rot, worldTime,
				ax - normalDir.x * delta2, ay - normalDir.y * delta2, az - normalDir.z * delta2,
				tangentDir, maxExtent);
		if (w2 <= 0.001f || w2 < 0.5f * w1) {
			return 0.0f;
		}
		float flatExtent = 2.0f * w1 - w2;
		if (flatExtent < 0.02f * refDepth) {
			return 0.0f;
		}
		return flatExtent;
	}

	/**
	 * Measures the flat support extent of {@code object} along {@code tangentDir} at
	 * {@code surfaceDepth} along {@code normalDir} from {@code comCenter}.
	 *
	 * @param object       object whose support extent is measured
	 * @param objPos       world origin of {@code object}
	 * @param comCenter    world center of mass of {@code object}
	 * @param rot          world orientation quaternion of {@code object}
	 * @param worldTime    simulation timestamp in milliseconds
	 * @param normalDir    unit outward normal pointing out of {@code object}
	 * @param surfaceDepth distance along {@code normalDir} from {@code comCenter} to the face
	 * @param tangentDir   normalized tangent direction along which extent is measured
	 * @param maxExtent    maximum extent search bound
	 * @return measured flat support extent along {@code tangentDir}, or {@code 0.0f} if non-flat
	 */
	private float measureFlatSupportExtent(WWObject object, WWVector objPos, WWVector comCenter, WWQuaternion rot, long worldTime,
	                                       WWVector normalDir, float surfaceDepth, WWVector tangentDir, float maxExtent) {
		edgeProbeBase.set(
				comCenter.x + normalDir.x * surfaceDepth,
				comCenter.y + normalDir.y * surfaceDepth,
				comCenter.z + normalDir.z * surfaceDepth
		);
		return measureFlatSupportExtentFromPoint(object, objPos, comCenter, rot, worldTime, edgeProbeBase, normalDir, surfaceDepth, tangentDir, maxExtent, false);
	}

	/**
	 * Finds the outermost solid extent of {@code shape} along {@code tangentDir} starting from
	 * {@code (baseX, baseY, baseZ)}, even when the base point itself lies inside a hollow cavity
	 * or torus hole.
	 *
	 * @param shape      target shape to measure
	 * @param shapePos   world origin of {@code shape}
	 * @param shapeRot   world orientation quaternion of {@code shape}
	 * @param worldTime  simulation timestamp in milliseconds
	 * @param baseX      probe origin X
	 * @param baseY      probe origin Y
	 * @param baseZ      probe origin Z
	 * @param tangentDir normalized tangent direction to scan along
	 * @param maxExtent  upper extent bound
	 * @return outermost solid distance along {@code tangentDir} within {@code [0, maxExtent]}
	 */
	private float findOutermostExtentFromHole(WWObject shape, WWVector shapePos, WWQuaternion shapeRot, long worldTime,
	                                          float baseX, float baseY, float baseZ, WWVector tangentDir, float maxExtent) {
		if (maxExtent <= 0.0f) {
			return 0.0f;
		}
		probePoint.set(baseX, baseY, baseZ);
		shape.getPenetration(probePoint, shapePos, shapeRot, worldTime, probeTemp, probePen);
		if (!probePen.isZero()) {
			return findExtentFromPointBounded(shape, shapePos, shapeRot, worldTime, baseX, baseY, baseZ, tangentDir, maxExtent);
		}

		float sHit = -1.0f;
		float scanLimit = maxExtent;
		suppLocalDir.set(tangentDir);
		shapeRot.antirotateVector(suppLocalDir);
		if (shape.getSupportPoint(suppLocalDir, suppLocalPt)) {
			shapeRot.rotateVector(suppLocalPt);
			suppLocalPt.add(shapePos);
			float sSup = (suppLocalPt.x - baseX) * tangentDir.x
					+ (suppLocalPt.y - baseY) * tangentDir.y
					+ (suppLocalPt.z - baseZ) * tangentDir.z;
			if (sSup > 0.0f && sSup + 0.01f < scanLimit) {
				scanLimit = sSup + 0.01f;
			}
			float[] offsets = {0.001f, 0.005f, 0.02f};
			for (int k = 0; k < offsets.length; k++) {
				float sTest = Math.min(maxExtent, sSup - offsets[k]);
				if (sTest > 0.0f) {
					probePoint.set(
							baseX + tangentDir.x * sTest,
							baseY + tangentDir.y * sTest,
							baseZ + tangentDir.z * sTest
					);
					shape.getPenetration(probePoint, shapePos, shapeRot, worldTime, probeTemp, probePen);
					if (!probePen.isZero()) {
						sHit = sTest;
						break;
					}
				}
			}
		}

		if (sHit < 0.0f) {
			final int steps = 24;
			for (int s = steps; s >= 1; s--) {
				float d = scanLimit * ((float) s / steps);
				probePoint.set(
						baseX + tangentDir.x * d,
						baseY + tangentDir.y * d,
						baseZ + tangentDir.z * d
				);
				shape.getPenetration(probePoint, shapePos, shapeRot, worldTime, probeTemp, probePen);
				if (!probePen.isZero()) {
					sHit = d;
					break;
				}
			}
		}

		if (sHit < 0.0f) {
			return 0.0f;
		}

		probePoint.set(
				baseX + tangentDir.x * maxExtent,
				baseY + tangentDir.y * maxExtent,
				baseZ + tangentDir.z * maxExtent
		);
		shape.getPenetration(probePoint, shapePos, shapeRot, worldTime, probeTemp, probePen);
		if (!probePen.isZero()) {
			float midCheck = 0.5f * (sHit + maxExtent);
			probePoint.set(
					baseX + tangentDir.x * midCheck,
					baseY + tangentDir.y * midCheck,
					baseZ + tangentDir.z * midCheck
			);
			shape.getPenetration(probePoint, shapePos, shapeRot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				return maxExtent;
			}
		}

		float lo = sHit;
		float hi = Math.min(maxExtent, Math.max(scanLimit, sHit + 0.05f));
		for (int iter = 0; iter < 12; iter++) {
			float mid = 0.5f * (lo + hi);
			probePoint.set(
					baseX + tangentDir.x * mid,
					baseY + tangentDir.y * mid,
					baseZ + tangentDir.z * mid
			);
			shape.getPenetration(probePoint, shapePos, shapeRot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		return lo;
	}

	/**
	 * Measures the flat support extent of a hollow or torus {@code object} along {@code tangentDir}
	 * at {@code faceDepth} along {@code normalDir} from {@code comCenter} via two-depth Richardson
	 * extrapolation.
	 *
	 * @param object     hollow or annular object to measure
	 * @param objPos     world origin of {@code object}
	 * @param comCenter  world center of mass of {@code object}
	 * @param rot        world orientation quaternion of {@code object}
	 * @param worldTime  simulation timestamp in milliseconds
	 * @param normalDir  unit outward contact normal pointing out of {@code object}
	 * @param faceDepth  distance from {@code comCenter} to the contact face plane along {@code normalDir}
	 * @param tangentDir normalized tangent direction along which extent is measured
	 * @param maxExtent  upper extent bound
	 * @return measured flat support extent along {@code tangentDir}, or {@code 0.0f} if curved/non-flat
	 */
	private float measureFlatSupportExtentHollow(WWObject object, WWVector objPos, WWVector comCenter, WWQuaternion rot, long worldTime,
	                                             WWVector normalDir, float faceDepth, WWVector tangentDir, float maxExtent) {
		if (faceDepth <= 0.0001f) {
			return 0.0f;
		}
		float delta1 = Math.max(0.002f, 0.005f * faceDepth);
		float delta2 = 4.0f * delta1;
		if (delta2 >= faceDepth * 0.5f) {
			delta1 = faceDepth * 0.05f;
			delta2 = faceDepth * 0.20f;
		}
		float d1 = faceDepth - delta1;
		float d2 = faceDepth - delta2;
		float w1 = findOutermostExtentFromHole(object, objPos, rot, worldTime,
				comCenter.x + normalDir.x * d1,
				comCenter.y + normalDir.y * d1,
				comCenter.z + normalDir.z * d1,
				tangentDir, maxExtent);
		if (w1 <= 0.001f) {
			return 0.0f;
		}
		float w2 = findOutermostExtentFromHole(object, objPos, rot, worldTime,
				comCenter.x + normalDir.x * d2,
				comCenter.y + normalDir.y * d2,
				comCenter.z + normalDir.z * d2,
				tangentDir, maxExtent);
		if (w2 <= 0.001f || w2 < 0.5f * w1) {
			return 0.0f;
		}
		float flatExtent = 2.0f * w1 - w2;
		if (flatExtent < 0.02f * faceDepth) {
			return 0.0f;
		}
		return flatExtent;
	}

	/**
	 * Measures the flat support extent of {@code object2} when the center ray lands over a hollow
	 * opening of {@code object2}. Snaps {@code obj2Anchor} onto {@code object2}'s boundary plane
	 * using {@code boundarySample} and runs two-depth Richardson extrapolation inward along
	 * {@code +contactNormal}.
	 *
	 * @param object2        supporting object being measured
	 * @param obj2Pos        world origin of {@code object2}
	 * @param rot2           world orientation quaternion of {@code object2}
	 * @param worldTime      simulation timestamp in milliseconds
	 * @param obj2Anchor     center-ray anchor point on the contact plane
	 * @param boundarySample solid contact sample on {@code object2} used to snap onto its boundary plane
	 * @param contactNormal  unit contact normal pointing inward into {@code object2}
	 * @param refDepth       reference depth of the primary body
	 * @param overlapLen     measured overlap depth in meters
	 * @param restingContact {@code true} if the contact was synthesized via resting persistence
	 * @param tangentDir     normalized tangent direction along which extent is measured
	 * @param maxNeeded      maximum extent required (clipped to the primary body's own flat extent)
	 * @return measured flat support extent of {@code object2} clipped to {@code [0, maxNeeded]}
	 */
	private float measureObject2FlatSupportExtentHollow(WWObject object2, WWVector obj2Pos, WWQuaternion rot2, long worldTime,
	                                                    WWVector obj2Anchor, WWVector boundarySample, WWVector contactNormal,
	                                                    float refDepth, float overlapLen, boolean restingContact,
	                                                    WWVector tangentDir, float maxNeeded) {
		if (maxNeeded <= 0.0001f || refDepth <= 0.0001f) {
			return 0.0f;
		}
		float minDim2 = Math.min(object2.size.x, Math.min(object2.size.y, object2.size.z));
		float effDepth = refDepth;
		if (minDim2 > 0.0001f) {
			effDepth = Math.min(effDepth, 0.5f * minDim2);
		}
		if (effDepth <= 0.0001f) {
			return 0.0f;
		}

		float delta1 = Math.max(0.001f, Math.min(0.005f * effDepth, 0.01f));
		float delta2 = 4.0f * delta1;
		if (delta2 >= effDepth * 0.5f) {
			delta1 = effDepth * 0.05f;
			delta2 = effDepth * 0.20f;
		}

		float shiftN = 0.0f;
		if (!restingContact) {
			obj2BoundSample.set(boundarySample);
			object2.getPenetration(obj2BoundSample, obj2Pos, rot2, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				float outLo = 0.0f;
				float outHi = Math.max(overlapLen * 1.5f + 0.005f, 0.02f);
				float maxOut = Math.max(object2.extent * 2.0f, outHi);
				boolean foundOut = false;
				for (int expand = 0; expand < 8; expand++) {
					probePoint.set(
							obj2BoundSample.x - contactNormal.x * outHi,
							obj2BoundSample.y - contactNormal.y * outHi,
							obj2BoundSample.z - contactNormal.z * outHi
					);
					object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
					if (probePen.isZero()) {
						foundOut = true;
						break;
					}
					if (outHi >= maxOut) {
						break;
					}
					outLo = outHi;
					outHi = Math.min(maxOut, outHi * 2.0f);
				}
				if (foundOut) {
					for (int iter = 0; iter < 12; iter++) {
						float mid = 0.5f * (outLo + outHi);
						probePoint.set(
								obj2BoundSample.x - contactNormal.x * mid,
								obj2BoundSample.y - contactNormal.y * mid,
								obj2BoundSample.z - contactNormal.z * mid
						);
						object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							outLo = mid;
						} else {
							outHi = mid;
						}
					}
					shiftN = -outHi;
				}
			}
		}

		float ax = obj2Anchor.x + contactNormal.x * shiftN;
		float ay = obj2Anchor.y + contactNormal.y * shiftN;
		float az = obj2Anchor.z + contactNormal.z * shiftN;

		float w1 = findOutermostExtentFromHole(object2, obj2Pos, rot2, worldTime,
				ax + contactNormal.x * delta1,
				ay + contactNormal.y * delta1,
				az + contactNormal.z * delta1,
				tangentDir, maxNeeded);
		if (w1 <= 0.0005f) {
			return 0.0f;
		}
		float maxSearch2 = Math.max(maxNeeded, 2.5f * w1 + 0.02f);
		float w2 = findOutermostExtentFromHole(object2, obj2Pos, rot2, worldTime,
				ax + contactNormal.x * delta2,
				ay + contactNormal.y * delta2,
				az + contactNormal.z * delta2,
				tangentDir, maxSearch2);
		if (w2 <= 0.0005f || w2 < 0.5f * w1) {
			return 0.0f;
		}
		float flatExtent = 2.0f * w1 - w2;
		if (flatExtent < 0.02f * effDepth) {
			return 0.0f;
		}
		return Math.max(0.0f, Math.min(maxNeeded, flatExtent));
	}

	/**
	 * Verifies that both {@code object} and {@code object2} are simultaneously solid at distance
	 * {@code sExt} along {@code tangentDir}, preventing an off-center pipe-on-pipe contact from
	 * masquerading as centered flat support.
	 *
	 * @param object        primary body object
	 * @param object2       supporting object
	 * @param objPos        world origin of {@code object}
	 * @param rot           world orientation quaternion of {@code object}
	 * @param com1          world center of mass of {@code object}
	 * @param obj2Pos       world origin of {@code object2}
	 * @param rot2          world orientation quaternion of {@code object2}
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param faceNormalDir unit outward face normal of {@code object}
	 * @param faceDepth     distance from {@code com1} to {@code object}'s contact face
	 * @param obj2Anchor    anchor point on {@code object2}'s surface plane
	 * @param contactNormal unit contact normal pointing into {@code object2}
	 * @param refDepth      reference depth used to scale the inward probe skin
	 * @param tangentDir    normalized tangent direction being verified
	 * @param sExt          measured support extent along {@code tangentDir}
	 * @return {@code true} if both bodies remain solid just inside {@code sExt}
	 */
	private boolean confirmSimultaneousSupport(WWObject object, WWObject object2,
	                                           WWVector objPos, WWQuaternion rot, WWVector com1,
	                                           WWVector obj2Pos, WWQuaternion rot2, long worldTime,
	                                           WWVector faceNormalDir, float faceDepth,
	                                           WWVector obj2Anchor, WWVector contactNormal,
	                                           float refDepth, WWVector tangentDir, float sExt) {
		if (sExt <= 0.001f) {
			return false;
		}
		float sTest = Math.max(0.0f, sExt - 0.002f);
		float d1 = faceDepth - Math.max(0.002f, 0.005f * Math.max(faceDepth, 0.1f));
		probePoint.set(
				com1.x + faceNormalDir.x * d1 + tangentDir.x * sTest,
				com1.y + faceNormalDir.y * d1 + tangentDir.y * sTest,
				com1.z + faceNormalDir.z * d1 + tangentDir.z * sTest
		);
		object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
		if (probePen.isZero()) {
			return false;
		}
		float in2 = Math.max(0.002f, 0.005f * Math.max(refDepth, 0.1f));
		probePoint.set(
				obj2Anchor.x + contactNormal.x * in2 + tangentDir.x * sTest,
				obj2Anchor.y + contactNormal.y * in2 + tangentDir.y * sTest,
				obj2Anchor.z + contactNormal.z * in2 + tangentDir.z * sTest
		);
		object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
		return !probePen.isZero();
	}

	/**
	 * Finds how far {@code object} extends from an interior base point {@code (baseX, baseY, baseZ)}
	 * along {@code tangentDir} up to {@code maxExtent}, with a fast path when {@code object} extends
	 * continuously past {@code maxExtent} and a 14-step binary search otherwise.
	 *
	 * @param object     object to measure
	 * @param objPos     world origin of {@code object}
	 * @param rot        world orientation quaternion of {@code object}
	 * @param worldTime  simulation timestamp in milliseconds
	 * @param baseX      interior probe origin X
	 * @param baseY      interior probe origin Y
	 * @param baseZ      interior probe origin Z
	 * @param tangentDir normalized tangent direction to probe along
	 * @param maxExtent  upper extent bound
	 * @return solid extent along {@code tangentDir} in {@code [0, maxExtent]}
	 */
	private float findExtentFromPointBounded(WWObject object, WWVector objPos, WWQuaternion rot, long worldTime,
	                                         float baseX, float baseY, float baseZ, WWVector tangentDir, float maxExtent) {
		if (maxExtent <= 0.0f) {
			return 0.0f;
		}
		probePoint.set(baseX, baseY, baseZ);
		object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
		if (probePen.isZero()) {
			return 0.0f;
		}

		// Fast path when the supporting object extends continuously past maxExtent
		probePoint.set(
				baseX + tangentDir.x * maxExtent,
				baseY + tangentDir.y * maxExtent,
				baseZ + tangentDir.z * maxExtent
		);
		object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
		if (!probePen.isZero()) {
			float half = 0.5f * maxExtent;
			probePoint.set(
					baseX + tangentDir.x * half,
					baseY + tangentDir.y * half,
					baseZ + tangentDir.z * half
			);
			object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				return maxExtent;
			}
		}

		float lo = 0.0f;
		float hi = maxExtent;
		for (int iter = 0; iter < 14; iter++) {
			float mid = 0.5f * (lo + hi);
			probePoint.set(
					baseX + tangentDir.x * mid,
					baseY + tangentDir.y * mid,
					baseZ + tangentDir.z * mid
			);
			object.getPenetration(probePoint, objPos, rot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		return lo;
	}

	/**
	 * Measures the flat support extent of {@code object2} (the supporting body) along {@code tangentDir}
	 * starting from {@code anchorPoint}, snapping onto {@code object2}'s true surface boundary and
	 * probing inward along {@code +contactNormal} at two depths via Richardson extrapolation
	 * ({@code 2*w(d) - w(4*d)}). Curved supporting surfaces (cylinders, spheres) and sharp edges
	 * evaluate to {@code 0}; flat faces evaluate to their true extent clipped to {@code maxNeeded}.
	 *
	 * @param object2       supporting object being measured
	 * @param obj2Pos       world origin of {@code object2}
	 * @param obj2Com       world center of mass of {@code object2}
	 * @param rot2          world orientation quaternion of {@code object2}
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param anchorPoint   world-space contact anchor on or near {@code object2}'s surface
	 * @param contactNormal unit contact normal pointing inward into {@code object2}
	 * @param refDepth      reference depth of the primary body
	 * @param overlapLen    measured overlap depth in meters
	 * @param tangentDir    normalized tangent direction along which extent is measured
	 * @param maxNeeded     upper extent cap (typically the primary body's flat extent)
	 * @return measured flat support extent of {@code object2} clipped to {@code [0, maxNeeded]}
	 */
	private float measureObject2FlatSupportExtentFromPoint(WWObject object2, WWVector obj2Pos, WWVector obj2Com,
	                                                       WWQuaternion rot2, long worldTime,
	                                                       WWVector anchorPoint, WWVector contactNormal,
	                                                       float refDepth, float overlapLen,
	                                                       WWVector tangentDir, float maxNeeded) {
		if (maxNeeded <= 0.0001f || refDepth <= 0.0001f) {
			return 0.0f;
		}
		float minDim2 = Math.min(object2.size.x, Math.min(object2.size.y, object2.size.z));
		float effDepth = refDepth;
		if (minDim2 > 0.0001f) {
			effDepth = Math.min(effDepth, 0.5f * minDim2);
		}
		if (effDepth <= 0.0001f) {
			return 0.0f;
		}

		float delta1 = Math.max(0.001f, Math.min(0.005f * effDepth, 0.01f));
		float delta2 = 4.0f * delta1;
		if (delta2 >= effDepth * 0.5f) {
			delta1 = effDepth * 0.05f;
			delta2 = effDepth * 0.20f;
		}

		float ax = anchorPoint.x;
		float ay = anchorPoint.y;
		float az = anchorPoint.z;
		float shiftAlongTan = 0.0f;

		// Ensure (ax, ay, az) is laterally inside object2 (if anchorPoint sits on a side edge/corner of object2,
		// nudge it slightly toward obj2Com in the tangent plane, compensating for the tiny shift in the result).
		float inProbe = Math.max(overlapLen + 0.005f, delta2);
		probePoint.set(
				ax + contactNormal.x * delta1,
				ay + contactNormal.y * delta1,
				az + contactNormal.z * delta1
		);
		object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
		if (probePen.isZero()) {
			probePoint.set(
					ax + contactNormal.x * inProbe,
					ay + contactNormal.y * inProbe,
					az + contactNormal.z * inProbe
			);
			object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
			if (probePen.isZero()) {
				float rx = anchorPoint.x - obj2Com.x;
				float ry = anchorPoint.y - obj2Com.y;
				float rz = anchorPoint.z - obj2Com.z;
				float rDotN = rx * contactNormal.x + ry * contactNormal.y + rz * contactNormal.z;
				float tx = rx - rDotN * contactNormal.x;
				float ty = ry - rDotN * contactNormal.y;
				float tz = rz - rDotN * contactNormal.z;
				float tLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
				if (tLen > 0.0001f) {
					float pull = Math.min(0.002f, 0.01f * tLen);
					float invTLen = pull / tLen;
					float dx = -tx * invTLen;
					float dy = -ty * invTLen;
					float dz = -tz * invTLen;
					ax += dx;
					ay += dy;
					az += dz;
					shiftAlongTan = dx * tangentDir.x + dy * tangentDir.y + dz * tangentDir.z;
				}
			}
		}

		// Snap (ax, ay, az) to object2's true surface boundary along contactNormal so w(0) = 0.
		// +contactNormal points inward into object2; -contactNormal points outward from object2.
		probePoint.set(ax, ay, az);
		object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
		if (!probePen.isZero()) {
			float outLo = 0.0f;
			float outHi = Math.max(overlapLen * 1.5f + 0.005f, 0.02f);
			float maxOut = Math.max(object2.extent * 2.0f, outHi);
			boolean foundOut = false;
			for (int expand = 0; expand < 8; expand++) {
				probePoint.set(
						ax - contactNormal.x * outHi,
						ay - contactNormal.y * outHi,
						az - contactNormal.z * outHi
				);
				object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
				if (probePen.isZero()) {
					foundOut = true;
					break;
				}
				if (outHi >= maxOut) {
					break;
				}
				outLo = outHi;
				outHi = Math.min(maxOut, outHi * 2.0f);
			}
			if (foundOut) {
				for (int iter = 0; iter < 12; iter++) {
					float mid = 0.5f * (outLo + outHi);
					probePoint.set(
							ax - contactNormal.x * mid,
							ay - contactNormal.y * mid,
							az - contactNormal.z * mid
					);
					object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
					if (!probePen.isZero()) {
						outLo = mid;
					} else {
						outHi = mid;
					}
				}
				ax -= contactNormal.x * outHi;
				ay -= contactNormal.y * outHi;
				az -= contactNormal.z * outHi;
			}
		} else {
			float inMax = Math.max(inProbe, 0.02f * Math.max(refDepth, 0.1f));
			probePoint.set(
					ax + contactNormal.x * inMax,
					ay + contactNormal.y * inMax,
					az + contactNormal.z * inMax
			);
			object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
			if (probePen.isZero()) {
				return 0.0f;
			}
			float inLo = 0.0f;
			float inHi = inMax;
			for (int iter = 0; iter < 12; iter++) {
				float mid = 0.5f * (inLo + inHi);
				probePoint.set(
						ax + contactNormal.x * mid,
						ay + contactNormal.y * mid,
						az + contactNormal.z * mid
				);
				object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
				if (probePen.isZero()) {
					inLo = mid;
				} else {
					inHi = mid;
				}
			}
			ax += contactNormal.x * inLo;
			ay += contactNormal.y * inLo;
			az += contactNormal.z * inLo;
		}

		// Two-depth Richardson extrapolation inward into object2 along +contactNormal
		float maxSearch1 = maxNeeded - shiftAlongTan;
		if (maxSearch1 <= 0.0001f) {
			return 0.0f;
		}
		float p1x = ax + contactNormal.x * delta1;
		float p1y = ay + contactNormal.y * delta1;
		float p1z = az + contactNormal.z * delta1;
		float w1 = findExtentFromPointBounded(object2, obj2Pos, rot2, worldTime, p1x, p1y, p1z, tangentDir, maxSearch1);
		if (w1 <= 0.0005f) {
			return 0.0f;
		}

		float p2x = ax + contactNormal.x * delta2;
		float p2y = ay + contactNormal.y * delta2;
		float p2z = az + contactNormal.z * delta2;
		if (w1 >= maxSearch1 * 0.995f) {
			probePoint.set(
					p2x + tangentDir.x * maxSearch1,
					p2y + tangentDir.y * maxSearch1,
					p2z + tangentDir.z * maxSearch1
			);
			object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				return maxNeeded;
			}
		}

		float maxSearch2 = Math.max(maxSearch1, 2.5f * w1 + 0.02f);
		float w2 = findExtentFromPointBounded(object2, obj2Pos, rot2, worldTime, p2x, p2y, p2z, tangentDir, maxSearch2);
		if (w2 <= 0.0005f || w2 < 0.5f * w1) {
			return 0.0f;
		}
		float flatExtent = 2.0f * w1 - w2;
		if (flatExtent < 0.02f * effDepth) {
			return 0.0f;
		}
		return Math.max(0.0f, Math.min(maxNeeded, flatExtent + shiftAlongTan));
	}

	/**
	 * When the center-of-mass ray misses {@code object2} (e.g., cliff overhang or off-center seesaw
	 * at rest), probes from {@code anchorPoint} toward the projected {@code comCenter} to locate
	 * {@code object2}'s supporting edge and writes its tangent-plane side normal into {@code outDir}
	 * so {@code (t1, t2)} align with the true tipping edge.
	 *
	 * @param object2       supporting object
	 * @param obj2Pos       world origin of {@code object2}
	 * @param obj2Com       world center of mass of {@code object2}
	 * @param rot2          world orientation quaternion of {@code object2}
	 * @param worldTime     simulation timestamp in milliseconds
	 * @param anchorPoint   world-space contact point on {@code object2}
	 * @param comCenter     world center of mass of the supported body
	 * @param contactNormal unit contact normal pointing inward into {@code object2}
	 * @param overlapLen    measured overlap depth in meters
	 * @param outDir        destination vector receiving the tangent-plane edge normal hint
	 * @return {@code true} if a valid supporting edge normal was found and written to {@code outDir}
	 */
	private boolean findObject2EdgeNormalHint(WWObject object2, WWVector obj2Pos, WWVector obj2Com,
	                                          WWQuaternion rot2, long worldTime,
	                                          WWVector anchorPoint, WWVector comCenter,
	                                          WWVector contactNormal, float overlapLen,
	                                          WWVector outDir) {
		float rx = comCenter.x - anchorPoint.x;
		float ry = comCenter.y - anchorPoint.y;
		float rz = comCenter.z - anchorPoint.z;
		float rDotN = rx * contactNormal.x + ry * contactNormal.y + rz * contactNormal.z;
		edgeSearchDir.set(
				rx - rDotN * contactNormal.x,
				ry - rDotN * contactNormal.y,
				rz - rDotN * contactNormal.z
		);
		float distToCom = edgeSearchDir.length();
		if (distToCom <= 0.001f) {
			return false;
		}
		edgeSearchDir.scale(1.0f / distToCom);

		float minDim2 = Math.min(object2.size.x, Math.min(object2.size.y, object2.size.z));
		float deepSide = (minDim2 > 0.0001f) ? Math.min(0.02f, 0.2f * minDim2) : 0.01f;
		float epsSide = 0.25f * deepSide;

		float bx = anchorPoint.x;
		float by = anchorPoint.y;
		float bz = anchorPoint.z;
		float inDepth = deepSide;
		probePoint.set(
				bx + contactNormal.x * inDepth,
				by + contactNormal.y * inDepth,
				bz + contactNormal.z * inDepth
		);
		object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
		if (probePen.isZero()) {
			inDepth = Math.max(overlapLen + 0.005f, deepSide);
			probePoint.set(
					bx + contactNormal.x * inDepth,
					by + contactNormal.y * inDepth,
					bz + contactNormal.z * inDepth
			);
			object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
			if (probePen.isZero()) {
				float ox = anchorPoint.x - obj2Com.x;
				float oy = anchorPoint.y - obj2Com.y;
				float oz = anchorPoint.z - obj2Com.z;
				float oDotN = ox * contactNormal.x + oy * contactNormal.y + oz * contactNormal.z;
				float tx = ox - oDotN * contactNormal.x;
				float ty = oy - oDotN * contactNormal.y;
				float tz = oz - oDotN * contactNormal.z;
				float tLen = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
				if (tLen > 0.0001f) {
					float pull = Math.min(0.002f, 0.01f * tLen);
					bx -= tx * (pull / tLen);
					by -= ty * (pull / tLen);
					bz -= tz * (pull / tLen);
				}
				inDepth = deepSide;
				probePoint.set(
						bx + contactNormal.x * inDepth,
						by + contactNormal.y * inDepth,
						bz + contactNormal.z * inDepth
				);
				object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
				if (probePen.isZero()) {
					inDepth = Math.max(overlapLen + 0.005f, deepSide);
					probePoint.set(
							bx + contactNormal.x * inDepth,
							by + contactNormal.y * inDepth,
							bz + contactNormal.z * inDepth
					);
					object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
					if (probePen.isZero()) {
						return false;
					}
				}
			}
		}

		// Binary search from base toward projected COM to locate object2's supporting edge
		float lo = 0.0f;
		float hi = distToCom;
		for (int iter = 0; iter < 12; iter++) {
			float mid = 0.5f * (lo + hi);
			probePoint.set(
					bx + edgeSearchDir.x * mid + contactNormal.x * inDepth,
					by + edgeSearchDir.y * mid + contactNormal.y * inDepth,
					bz + edgeSearchDir.z * mid + contactNormal.z * inDepth
			);
			object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				lo = mid;
			} else {
				hi = mid;
			}
		}

		// Probe just inside the found edge (epsSide < deepSide) so getPenetration returns the side face normal
		float probeAlong = Math.max(0.0f, lo - epsSide);
		probePoint.set(
				bx + edgeSearchDir.x * probeAlong + contactNormal.x * inDepth,
				by + edgeSearchDir.y * probeAlong + contactNormal.y * inDepth,
				bz + edgeSearchDir.z * probeAlong + contactNormal.z * inDepth
		);
		object2.getPenetration(probePoint, obj2Pos, rot2, worldTime, probeTemp, probePen);
		if (probePen.isZero()) {
			return false;
		}
		float pDotN = probePen.dot(contactNormal);
		outDir.set(
				probePen.x - pDotN * contactNormal.x,
				probePen.y - pDotN * contactNormal.y,
				probePen.z - pDotN * contactNormal.z
		);
		return outDir.length() > 0.0001f;
	}

	/**
	 * Builds a right-handed orthonormal tangent basis {@code (outT1, outT2)} perpendicular to
	 * {@code unitNormal}, aligning {@code outT1} with {@code preferredDir} when its tangent
	 * projection is non-zero.
	 *
	 * @param unitNormal   normalized surface normal vector
	 * @param preferredDir preferred world-space hint direction for {@code outT1}
	 * @param outT1        destination vector for the first unit tangent axis
	 * @param outT2        destination vector for the second unit tangent axis ({@code unitNormal x outT1})
	 */
	private void buildTangentBasis(WWVector unitNormal, WWVector preferredDir, WWVector outT1, WWVector outT2) {
		float dot = preferredDir.dot(unitNormal);
		outT1.set(
				preferredDir.x - dot * unitNormal.x,
				preferredDir.y - dot * unitNormal.y,
				preferredDir.z - dot * unitNormal.z
		);
		if (outT1.length() < 0.0001f) {
			if (Math.abs(unitNormal.x) < 0.9f) {
				outT1.set(1.0f, 0.0f, 0.0f).cross(unitNormal);
			} else {
				outT1.set(0.0f, 1.0f, 0.0f).cross(unitNormal);
			}
		}
		outT1.normalize();
		outT2.set(unitNormal).cross(outT1).normalize();
	}

	/**
	 * Applies a critically-damped settling clamp to {@code angDeltaRad} when a flat face is already
	 * nearly parallel to {@link #unitOverlapVector} ({@code settleNormalDot > 0.99}) and the
	 * angular update is rotating {@link #settleNormal} toward {@link #unitOverlapVector}, preventing
	 * overshoot across the flat resting pose.
	 *
	 * @param angDeltaRad     candidate world-space angular velocity increment (rad/s), clamped in place
	 * @param curOmegaRad     body's current world-space angular velocity (rad/s)
	 * @param settleNormalDot dot product between {@link #settleNormal} and {@link #unitOverlapVector}
	 * @param deltaTime       step duration in seconds
	 */
	private void clampFlatFaceSettling(WWVector angDeltaRad, WWVector curOmegaRad, float settleNormalDot, float deltaTime) {
		if (settleNormalDot <= 0.99f) {
			return;
		}
		restoreAxis.set(settleNormal).cross(unitOverlapVector);
		float sinTilt = restoreAxis.length();
		if (sinTilt > 0.0001f) {
			restoreAxis.scale(1.0f / sinTilt);
			float thetaTilt = (float) Math.acos(Math.min(1.0f, settleNormalDot));
			float maxSettleOmega = 0.5f * thetaTilt / deltaTime;
			float curAlong = curOmegaRad.dot(restoreAxis);
			float addAlong = angDeltaRad.dot(restoreAxis);
			if (addAlong > 0.0f && curAlong + addAlong > maxSettleOmega) {
				float clampedAdd = Math.max(0.0f, maxSettleOmega - curAlong);
				float excess = addAlong - clampedAdd;
				angDeltaRad.x -= excess * restoreAxis.x;
				angDeltaRad.y -= excess * restoreAxis.y;
				angDeltaRad.z -= excess * restoreAxis.z;
			}
		}
	}

	/**
	 * Combines the elasticity coefficients of two colliding bodies into an effective
	 * coefficient of restitution in {@code [0, 1]}.
	 * <ul>
	 *   <li>{@code elasticity == 0}: hard, reflective surface (like rock or glass) —
	 *       neither adds bounce on its own nor absorbs energy from an elastic body.</li>
	 *   <li>{@code elasticity < 0}: absorbing surface (like mud at {@code -1}) —
	 *       dissipates fraction {@code |e|} of an elastic body's rebound ({@code -1} absorbs completely).</li>
	 *   <li>{@code elasticity > 0}: elastic material (like rubber) —
	 *       rebounds against reflective or other elastic surfaces up to {@code max(e1, e2)}.</li>
	 * </ul>
	 *
	 * @param elasticity1 elasticity coefficient of the first body (clamped to {@code [-1, 1]})
	 * @param elasticity2 elasticity coefficient of the second body (clamped to {@code [-1, 1]})
	 * @return effective coefficient of restitution in {@code [0, 1]}
	 */
	static float computeRestitution(float elasticity1, float elasticity2) {
		if (Float.isNaN(elasticity1) || Float.isNaN(elasticity2)) {
			return 0.0f;
		}
		float e1 = Math.max(-1.0f, Math.min(1.0f, elasticity1));
		float e2 = Math.max(-1.0f, Math.min(1.0f, elasticity2));
		if (e1 <= 0.0f && e2 <= 0.0f) {
			return 0.0f;
		}
		if (e1 >= 0.0f && e2 >= 0.0f) {
			return Math.max(e1, e2);
		}
		float elastic = Math.max(e1, e2);
		float absorbing = Math.min(e1, e2); // in [-1, 0)
		return elastic * (1.0f + absorbing);
	}

	/**
	 * Computes an effective contact patch radius from measured support-patch bounds around anchor
	 * {@code (s1Zero, s2Zero)}. Point contacts return a small Hertzian micro-contact patch radius;
	 * 1D line contacts return the mean half-span; 2D flat patches return the mean radial arm of the
	 * bounding rectangle around the anchor.
	 *
	 * @param s1Min  minimum patch extent along {@code t1}
	 * @param s1Max  maximum patch extent along {@code t1}
	 * @param s2Min  minimum patch extent along {@code t2}
	 * @param s2Max  maximum patch extent along {@code t2}
	 * @param s1Zero contact anchor coordinate along {@code t1}
	 * @param s2Zero contact anchor coordinate along {@code t2}
	 * @param dMax   contact depth along {@code unitOverlapVector}
	 * @return effective patch lever-arm radius in meters for torsional friction
	 */
	private static float computeEffectivePatchRadius(float s1Min, float s1Max, float s2Min, float s2Max,
	                                                 float s1Zero, float s2Zero, float dMax) {
		float span1 = Math.max(0.0f, s1Max - s1Min);
		float span2 = Math.max(0.0f, s2Max - s2Min);
		boolean has1 = span1 > 0.001f;
		boolean has2 = span2 > 0.001f;
		if (!has1 && !has2) {
			return Math.min(0.004f, 0.04f * Math.max(dMax, 0.01f));
		}
		if (has1 && !has2) {
			float a = Math.max(0.0f, s1Max - s1Zero);
			float b = Math.max(0.0f, s1Zero - s1Min);
			return 0.5f * (a * a + b * b) / span1;
		}
		if (!has1) {
			float a = Math.max(0.0f, s2Max - s2Zero);
			float b = Math.max(0.0f, s2Zero - s2Min);
			return 0.5f * (a * a + b * b) / span2;
		}
		float d1Neg = Math.max(0.0f, s1Zero - s1Min);
		float d1Pos = Math.max(0.0f, s1Max - s1Zero);
		float d2Neg = Math.max(0.0f, s2Zero - s2Min);
		float d2Pos = Math.max(0.0f, s2Max - s2Zero);
		float c1 = (float) Math.hypot(d1Neg, d2Neg);
		float c2 = (float) Math.hypot(d1Pos, d2Neg);
		float c3 = (float) Math.hypot(d1Neg, d2Pos);
		float c4 = (float) Math.hypot(d1Pos, d2Pos);
		return 0.125f * (c1 + c2 + c3 + c4);
	}

	/**
	 * Applies load-, contact-patch-radius-, and polar-inertia-dependent twisting spin damping (with
	 * static twist stiction and upright stance-twist damping for pitch/roll-locked bodies) around
	 * {@link #unitOverlapVector}, with equal-and-opposite reaction on physical {@code root2}.
	 *
	 * @param body1           primary physical body root
	 * @param asm1            compound assembly owning {@code body1}, or {@code null} if standalone
	 * @param rot1            world orientation quaternion of {@code body1}
	 * @param root2           opposing body root
	 * @param asm2            compound assembly owning {@code root2}, or {@code null}
	 * @param rot2            world orientation quaternion of {@code root2}
	 * @param mass1           effective mass of {@code body1}
	 * @param invMass2        reciprocal effective mass of {@code root2} ({@code 0} if static)
	 * @param kineticFriction kinetic Coulomb friction coefficient
	 * @param staticFriction  static Coulomb friction coefficient
	 * @param jnTotal         total normal velocity impulse (per unit mass of {@code body1})
	 * @param rPatchEff       effective contact patch radius in meters
	 * @param deltaTime       step duration in seconds
	 * @return {@code true} if {@code root2}'s angular velocity was modified
	 */
	private boolean applyTwistingSpinDamping(WWObject body1, GluedAssembly asm1, WWQuaternion rot1,
	                                         WWObject root2, GluedAssembly asm2, WWQuaternion rot2,
	                                         float mass1, float invMass2,
	                                         float kineticFriction, float staticFriction,
	                                         float jnTotal, float rPatchEff, float deltaTime) {
		if (kineticFriction <= 0.0f || jnTotal <= 0.0f || rPatchEff <= 0.0f) {
			return false;
		}
		float invDeg = 1.0f / FastMath.TODEGREES;
		wPredRad.set(
				w1Rad.x + totalTorque.x * invDeg * deltaTime,
				w1Rad.y + totalTorque.y * invDeg * deltaTime,
				w1Rad.z + totalTorque.z * invDeg * deltaTime
		);
		float relNormalSpinRad = (wPredRad.x - w2Rad.x) * unitOverlapVector.x
				+ (wPredRad.y - w2Rad.y) * unitOverlapVector.y
				+ (wPredRad.z - w2Rad.z) * unitOverlapVector.z;
		float absRelSpinRad = Math.abs(relNormalSpinRad);
		if (absRelSpinRad <= 1e-6f) {
			return false;
		}
		applyBodyInverseInertia(unitOverlapVector, body1, asm1, rot1, tempInvInertia);
		float invK1n = unitOverlapVector.dot(tempInvInertia);
		float invK2n = 0.0f;
		if (root2.physical) {
			applyBodyInverseInertia(unitOverlapVector, root2, asm2, rot2, tempInvInertia2);
			invK2n = mass1 * invMass2 * unitOverlapVector.dot(tempInvInertia2);
		}
		float invKSum = invK1n + invK2n;
		if (invKSum <= 1e-6f) {
			return false;
		}
		float lStop = absRelSpinRad / invKSum;
		float twistRimSpeed = absRelSpinRad * rPatchEff;
		float lMaxStatic = staticFriction * jnTotal * rPatchEff;
		float lMaxKinetic = kineticFriction * jnTotal * rPatchEff;
		float lCoulomb = (twistRimSpeed <= STICTION_SLIP_THRESHOLD && lStop <= lMaxStatic)
				? lStop
				: Math.min(lStop, lMaxKinetic);
		float lApplied = lCoulomb;
		// Pitch/roll-locked bodies (e.g., upright avatars/characters) stand on an upright stance rather
		// than balancing freely on a 4mm point contact: damp twisting spin above the commanded
		// torqueVelocity (or down to ground spin when unpowered) proportionally to load & friction.
		if (!body1.freedomRotateX && !body1.freedomRotateY) {
			boolean hasCmdSpin = false;
			float cmdNormalSpinRad = 0.0f;
			if (!body1.getTorque().isZero()) {
				hasCmdSpin = true;
				memTorqueVel.set(body1.getTorqueVelocity());
				rot1.rotateVector(memTorqueVel);
				cmdNormalSpinRad = memTorqueVel.dot(unitOverlapVector) * invDeg;
			} else if (asm1 != null) {
				int mCount = asm1.members.size();
				for (int m = 1; m < mCount; m++) {
					WWObject mem = asm1.members.get(m);
					if (mem.physical && !mem.getTorque().isZero()) {
						memTorqueVel.set(mem.getTorqueVelocity());
						asm1.relRotations.get(m).rotateVector(memTorqueVel);
						rot1.rotateVector(memTorqueVel);
						float mCmd = memTorqueVel.dot(unitOverlapVector) * invDeg;
						if (!hasCmdSpin || Math.abs(mCmd) > Math.abs(cmdNormalSpinRad)) {
							cmdNormalSpinRad = mCmd;
							hasCmdSpin = true;
						}
					}
				}
			}
			float excessSpinRad;
			if (!hasCmdSpin) {
				excessSpinRad = absRelSpinRad;
			} else if (relNormalSpinRad * cmdNormalSpinRad > 0.0f) {
				excessSpinRad = Math.max(0.0f, absRelSpinRad - Math.abs(cmdNormalSpinRad));
			} else {
				excessSpinRad = absRelSpinRad;
			}
			if (excessSpinRad > 1e-6f) {
				float loadRatio = Math.min(3.0f, jnTotal / (9.8f * Math.max(deltaTime, 1e-4f)));
				double alpha = (double) (STANCE_TWIST_DAMP * kineticFriction * loadRatio) * deltaTime;
				float lStance = (float) ((excessSpinRad / invKSum) * (-Math.expm1(-alpha)));
				lApplied = Math.max(lCoulomb, Math.min(lStop, lStance));
			}
		}
		if (lApplied <= 1e-7f) {
			return false;
		}
		float signedL = (relNormalSpinRad >= 0.0f) ? lApplied : -lApplied;
		if (invK1n > 0.0f) {
			angularVelocity.x -= signedL * tempInvInertia.x * FastMath.TODEGREES;
			angularVelocity.y -= signedL * tempInvInertia.y * FastMath.TODEGREES;
			angularVelocity.z -= signedL * tempInvInertia.z * FastMath.TODEGREES;
			w1Rad.set(angularVelocity).scale(invDeg);
		}
		if (root2.physical && invK2n > 0.0f) {
			float scale2 = signedL * mass1 * invMass2;
			obj2AngularVelocity.x += scale2 * tempInvInertia2.x * FastMath.TODEGREES;
			obj2AngularVelocity.y += scale2 * tempInvInertia2.y * FastMath.TODEGREES;
			obj2AngularVelocity.z += scale2 * tempInvInertia2.z * FastMath.TODEGREES;
			w2Rad.set(obj2AngularVelocity).scale(invDeg);
			obj2SpinVel.set(w2Rad).cross(r2);
			v2Contact.set(obj2Velocity).add(obj2SpinVel);
			return true;
		}
		return false;
	}

	/**
	 * Computes the tangential rolling axis ({@link #rollAxis}) and contact-point velocity direction
	 * ({@link #uRollVel}) from post-slip predicted relative angular velocity.
	 *
	 * @param deltaTime step duration in seconds
	 * @return tangential rolling angular speed in rad/s, or {@code 0.0f} if negligible
	 */
	private float computeRollingDirection(float deltaTime) {
		float invDeg = 1.0f / FastMath.TODEGREES;
		wPredRad.set(
				w1Rad.x + totalTorque.x * invDeg * deltaTime,
				w1Rad.y + totalTorque.y * invDeg * deltaTime,
				w1Rad.z + totalTorque.z * invDeg * deltaTime
		);
		wRollVec.set(
				wPredRad.x - w2Rad.x,
				wPredRad.y - w2Rad.y,
				wPredRad.z - w2Rad.z
		);
		float wRollN = wRollVec.dot(unitOverlapVector);
		wRollVec.x -= wRollN * unitOverlapVector.x;
		wRollVec.y -= wRollN * unitOverlapVector.y;
		wRollVec.z -= wRollN * unitOverlapVector.z;
		float wRollSpeed = wRollVec.length();
		if (wRollSpeed <= 1e-6f) {
			return 0.0f;
		}
		rollAxis.set(wRollVec).scale(1.0f / wRollSpeed);
		float dAnchor = rAnchor.dot(unitOverlapVector);
		float sSign = (dAnchor >= 0.0f) ? 1.0f : -1.0f;
		uRollVel.set(rollAxis).cross(unitOverlapVector);
		float uLen = uRollVel.length();
		if (uLen <= 1e-6f) {
			return 0.0f;
		}
		uRollVel.scale(sSign / uLen);
		return wRollSpeed;
	}

	/**
	 * Applies coupled rolling-resistance torque and static rolling friction impulse after the slip/ZMP
	 * solver so spheres, cylinders, and toruses decelerate smoothly to rest on flat floors and hold
	 * on sub-threshold slopes.
	 *
	 * @param body1           primary physical body root
	 * @param asm1            compound assembly owning {@code body1}, or {@code null} if standalone
	 * @param rot1            world orientation quaternion of {@code body1}
	 * @param root2           opposing body root
	 * @param asm2            compound assembly owning {@code root2}, or {@code null}
	 * @param rot2            world orientation quaternion of {@code root2}
	 * @param mass1           effective mass of {@code body1}
	 * @param invMass2        reciprocal effective mass of {@code root2} ({@code 0} if static)
	 * @param kineticFriction kinetic Coulomb friction coefficient
	 * @param staticFriction  static Coulomb friction coefficient
	 * @param jnTotal         remaining normal impulse after slip resolution
	 * @param preSlipSpeed    pre-step tangential slip speed at the contact anchor (m/s)
	 * @param wRollSpeed      tangential rolling angular speed (rad/s)
	 * @param rollScale       shape rolling-resistance scale factor
	 * @param rRoll           effective rolling radius in meters
	 * @param deltaTime       step duration in seconds
	 * @return {@code true} if {@code root2}'s linear or angular velocity was modified
	 */
	private boolean applyRollingResistance(WWObject body1, GluedAssembly asm1, WWQuaternion rot1,
	                                       WWObject root2, GluedAssembly asm2, WWQuaternion rot2,
	                                       float mass1, float invMass2,
	                                       float kineticFriction, float staticFriction,
	                                       float jnTotal, float preSlipSpeed, float wRollSpeed,
	                                       float rollScale, float rRoll, float deltaTime) {
		if (rollScale <= 0.0f || kineticFriction <= 0.0f || jnTotal <= 0.0f || rRoll <= 0.0f || wRollSpeed <= 1e-6f) {
			return false;
		}
		applyBodyInverseInertia(rollAxis, body1, asm1, rot1, tempInvInertia);
		float invIRoll = rollAxis.dot(tempInvInertia);
		if (invIRoll <= 1e-6f) {
			return false;
		}

		float invDeg = 1.0f / FastMath.TODEGREES;
		float dAbs = Math.abs(rAnchor.dot(unitOverlapVector));

		vPred.set(
				velocity.x + totalForce.x * deltaTime,
				velocity.y + totalForce.y * deltaTime,
				velocity.z + totalForce.z * deltaTime
		);
		float vPostRelRoll = -((vPred.x - v2Contact.x) * uRollVel.x
				+ (vPred.y - v2Contact.y) * uRollVel.y
				+ (vPred.z - v2Contact.z) * uRollVel.z);

		float rArm = Math.min(ROLLING_RESISTANCE_ARM, 0.01f * rRoll);
		float lRrRaw = rArm * kineticFriction * rollScale * jnTotal;

		boolean coupledLinear = (dAbs > 1e-5f) && (preSlipSpeed <= STICTION_SLIP_THRESHOLD || vPostRelRoll > 0.0f);
		float lRr;
		float jtRr = 0.0f;
		float mob2LinAng = 0.0f;
		float c2Roll = 0.0f;
		float invI2RollScaled = 0.0f;
		float transDot2Roll = 0.0f;
		if (root2.physical) {
			computeFreeDirectionForBody(uRollVel, root2, asm2, rot2, freeDir2);
			transDot2Roll = freeDir2.dot(uRollVel);
			tempCross2.set(r2).cross(uRollVel);
			applyBodyInverseInertia(tempCross2, root2, asm2, rot2, tempInvInertia2);
			mob2LinAng = mass1 * invMass2 * (transDot2Roll + tempCross2.dot(tempInvInertia2));

			applyBodyInverseInertia(rollAxis, root2, asm2, rot2, tempInvInertia2);
			invI2RollScaled = mass1 * invMass2 * rollAxis.dot(tempInvInertia2);
			c2Roll = mass1 * invMass2 * tempCross2.dot(tempInvInertia2);
		}

		if (coupledLinear) {
			float denomRoll = 1.0f + dAbs * dAbs * invIRoll + mob2LinAng;
			float dWPerL = invIRoll + invI2RollScaled - ((dAbs * invIRoll + c2Roll) * (dAbs * invIRoll + c2Roll)) / denomRoll;
			float lStop = (dWPerL > 1e-6f) ? (wRollSpeed / dWPerL) : (wRollSpeed / invIRoll);
			lRr = Math.min(lRrRaw, lStop);
			float jtIdeal = lRr * (dAbs * invIRoll + c2Roll) / denomRoll;
			float maxF = staticFriction * jnTotal;
			jtRr = Math.max(-maxF, Math.min(maxF, jtIdeal));
			float maxStopJt = vPostRelRoll / (1.0f + mass1 * invMass2 * transDot2Roll);
			if (vPostRelRoll > 0.0f && jtRr > maxStopJt) {
				jtRr = maxStopJt;
			}
		} else {
			float invIRel = invIRoll + invI2RollScaled;
			lRr = Math.min(lRrRaw, wRollSpeed / invIRel);
		}

		if (lRr <= 1e-7f && Math.abs(jtRr) <= 1e-7f) {
			return false;
		}

		if (Math.abs(jtRr) > 1e-7f) {
			if (root2.physical) {
				combinedImpulse.set(uRollVel).scale(jtRr);
				computeFreeDirectionForBody(combinedImpulse, body1, asm1, rot1, combinedFree);
				velocity.add(combinedFree);
			} else {
				velocity.x += jtRr * uRollVel.x;
				velocity.y += jtRr * uRollVel.y;
				velocity.z += jtRr * uRollVel.z;
			}
		}

		float netAngScale = -lRr + dAbs * jtRr;
		if (Math.abs(netAngScale) > 1e-7f) {
			angularVelocity.x += netAngScale * tempInvInertia.x * FastMath.TODEGREES;
			angularVelocity.y += netAngScale * tempInvInertia.y * FastMath.TODEGREES;
			angularVelocity.z += netAngScale * tempInvInertia.z * FastMath.TODEGREES;
			w1Rad.set(angularVelocity).scale(invDeg);
		}

		if (root2.physical) {
			boolean modified2 = false;
			if (Math.abs(jtRr) > 1e-7f) {
				combinedImpulse.set(uRollVel).scale(-jtRr * mass1);
				computeFreeDirectionForBody(combinedImpulse, root2, asm2, rot2, combinedFree);
				if (!combinedFree.isZero()) {
					obj2Velocity.x += combinedFree.x * invMass2;
					obj2Velocity.y += combinedFree.y * invMass2;
					obj2Velocity.z += combinedFree.z * invMass2;
					modified2 = true;
				}
			}
			tempCross2.set(r2).cross(uRollVel).scale(-jtRr);
			tempCross2.x += lRr * rollAxis.x;
			tempCross2.y += lRr * rollAxis.y;
			tempCross2.z += lRr * rollAxis.z;
			applyBodyInverseInertia(tempCross2, root2, asm2, rot2, tempInvInertia2);
			if (!tempInvInertia2.isZero()) {
				float massRatio2 = mass1 * invMass2;
				obj2AngularVelocity.x += massRatio2 * tempInvInertia2.x * FastMath.TODEGREES;
				obj2AngularVelocity.y += massRatio2 * tempInvInertia2.y * FastMath.TODEGREES;
				obj2AngularVelocity.z += massRatio2 * tempInvInertia2.z * FastMath.TODEGREES;
				w2Rad.set(obj2AngularVelocity).scale(invDeg);
				obj2SpinVel.set(w2Rad).cross(r2);
				modified2 = true;
			}
			if (modified2) {
				v2Contact.set(obj2Velocity).add(obj2SpinVel);
				return true;
			}
		}
		return false;
	}

	/**
	 * Resolves solid-vs-solid normal reaction, restitution, restoring support torque, twisting spin
	 * damping, rolling resistance, and coupled Coulomb friction (static vs. kinetic) for a single
	 * contacting object pair {@code (object, object2)} in an impulse-based formulation.
	 * <p>
	 * Uses {@code cachedManifold} geometry when available (or measures support patches on the fly via
	 * two-depth Richardson extrapolation), solves multi-point PGS normal impact with a symmetric
	 * centroid pre-impulse, distributes sustained normal force via two-body action-reaction, and then
	 * solves either an off-center 2x2 pivot+normal system, a pitch/roll-locked translational slip, or
	 * a Zero Moment Point (ZMP) bounded friction/tipping system along orthogonal patch axes.
	 *
	 * @param object         primary physical object whose state is currently loaded in scratch fields
	 * @param object2        opposing contacting member (static or physical)
	 * @param asm2           compound assembly owning {@code object2}, or {@code null}
	 * @param worldTime      simulation timestamp in milliseconds
	 * @param deltaTime      step duration in seconds
	 * @param cachedRayDepth precomputed COM ray distance to {@code object}'s surface, or {@code < 0}
	 * @param restingContact {@code true} if contact was synthesized by resting-persistence probing
	 * @param cachedManifold pre-measured Stage 2 manifold, or {@code null} during fallback/legacy calls
	 */
	private void resolveSolidContact(WWObject object, WWObject object2, GluedAssembly asm2, long worldTime, float deltaTime, float cachedRayDepth, boolean restingContact, ContactManifold cachedManifold) {
		WWObject root2 = (asm2 != null) ? asm2.root : object2;
		BodyState b2 = (cachedManifold != null) ? cachedManifold.bB : getBodyByObject(root2);
		// 1a. Record external force component pushing into the surface (resolved with two-body action-reaction after Step 3)
		float rawForceIntoSurface = totalForce.dot(unitOverlapVector);
		float normalAccel = 0.0f;

		// Remaining tangential acceleration (e.g., gravity component down a slope + tangential thrust)
		normalForceComponent.set(unitOverlapVector).scale(rawForceIntoSurface);
		tangentialForce.set(totalForce).subtract(normalForceComponent);

		// 2. Measure generic contact support geometry (lever arm and flat support intervals intersected with object2)
		object2.getCenterOfMass(localCom2);
		if (!localCom2.isZero()) {
			compTempVecA.set(localCom2);
			rotation2.rotateVector(compTempVecA);
			originalCom2.set(originalPosition2).add(compTempVecA);
		} else {
			originalCom2.set(originalPosition2);
		}

		boolean hasComOffset2;
		float dMax;
		float overlapLen;
		float s1Min;
		float s1Max;
		float s2Min;
		float s2Max;
		float s1Zero;
		float s2Zero;
		boolean internalContact;
		boolean pitchRollLocked;
		boolean hasFlatSupport;
		float settleNormalDot;
		boolean allowSettleClamp;
		float restitution;
		float kineticFriction;
		float staticFriction;
		int numPts;

		if (cachedManifold != null) {
			cachedManifold.unitNormal.copyInto(unitOverlapVector);
			cachedManifold.t1.copyInto(t1);
			cachedManifold.t2.copyInto(t2);
			cachedManifold.rAnchor.copyInto(rAnchor);
			cachedManifold.faceNormal.copyInto(faceNormal);
			cachedManifold.settleNormal.copyInto(settleNormal);
			dMax = cachedManifold.dMax;
			overlapLen = cachedManifold.overlapLen;
			s1Min = cachedManifold.s1Min;
			s1Max = cachedManifold.s1Max;
			s2Min = cachedManifold.s2Min;
			s2Max = cachedManifold.s2Max;
			s1Zero = cachedManifold.s1Zero;
			s2Zero = cachedManifold.s2Zero;
			internalContact = cachedManifold.internalContact;
			pitchRollLocked = cachedManifold.pitchRollLocked;
			hasFlatSupport = cachedManifold.hasFlatSupport;
			settleNormalDot = cachedManifold.settleNormalDot;
			allowSettleClamp = cachedManifold.allowSettleClamp;
			restitution = cachedManifold.restitution;
			kineticFriction = cachedManifold.kineticFriction;
			staticFriction = cachedManifold.staticFriction;
			numPts = cachedManifold.numPts;
			ensurePgsCapacity(numPts);
			for (int k = 0; k < numPts; k++) {
				pgsS1[k] = cachedManifold.pgsS1[k];
				pgsS2[k] = cachedManifold.pgsS2[k];
			}

			if (b2 != null) {
				hasComOffset2 = b2.hasComOffset;
				if (hasComOffset2) {
					comOffset2.set(b2.localCom);
					root2Rot.rotateVector(comOffset2);
					com2.set(root2Pos).add(comOffset2);
				} else {
					comOffset2.zero();
					com2.set(root2Pos);
				}
				r2.set(originalCom1).add(rAnchor).subtract(com2);
			} else {
				if (asm2 != null) {
					hasComOffset2 = !asm2.compoundLocalCom.isZero();
					if (hasComOffset2) {
						comOffset2.set(asm2.compoundLocalCom);
						root2Rot.rotateVector(comOffset2);
						com2.set(root2Pos).add(comOffset2);
					} else {
						comOffset2.zero();
						com2.set(root2Pos);
					}
				} else {
					hasComOffset2 = !localCom2.isZero();
					if (hasComOffset2) {
						comOffset2.set(localCom2);
						rotation2.rotateVector(comOffset2);
						com2.set(position2).add(comOffset2);
					} else {
						comOffset2.zero();
						com2.set(position2);
					}
				}
				cachedManifold.r2.copyInto(r2);
			}
		} else {
		r1.set(overlapPoint).subtract(originalCom1);
		if (asm2 != null) {
			hasComOffset2 = !asm2.compoundLocalCom.isZero();
			if (hasComOffset2) {
				comOffset2.set(asm2.compoundLocalCom);
				root2Rot.rotateVector(comOffset2);
				com2.set(root2Pos).add(comOffset2);
			} else {
				comOffset2.zero();
				com2.set(root2Pos);
			}
		} else {
			hasComOffset2 = !localCom2.isZero();
			if (hasComOffset2) {
				comOffset2.set(localCom2);
				rotation2.rotateVector(comOffset2);
				com2.set(position2).add(comOffset2);
			} else {
				comOffset2.zero();
				com2.set(position2);
			}
		}
		r2.set(overlapPoint).subtract(com2);
		float dOv = r1.dot(unitOverlapVector);
		internalContact = (dOv < -0.0001f);
		float dRay = internalContact ? -1.0f : cachedRayDepth;
		float maxDist1 = object.extent * 1.05f + comOffset1.length();
		if (!internalContact && dRay < 0.0f) {
			dRay = findSurfaceDistance(object, originalPosition, originalCom1, originalRotation, worldTime, unitOverlapVector, maxDist1);
		}
		dMax = internalContact ? dOv : Math.max(dOv, Math.max(dRay, 0.0f));
		overlapLen = overlapVector.length();
		float dSurface = dOv - overlapLen;

		// Inspect object's outward surface normal along the center ray (or near overlapPoint when hollow/torus)
		float faceNormalDot;
		if (internalContact) {
			faceNormal.set(unitOverlapVector);
			faceNormalDot = 1.0f;
		} else if (dRay > 0.0f) {
			float normalEps = Math.max(0.0015f, 0.002f * dRay);
			probePoint.set(
					originalCom1.x + unitOverlapVector.x * Math.max(0.0f, dRay - normalEps),
					originalCom1.y + unitOverlapVector.y * Math.max(0.0f, dRay - normalEps),
					originalCom1.z + unitOverlapVector.z * Math.max(0.0f, dRay - normalEps)
			);
			object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				faceNormal.set(probePen).normalize().negate();
			} else {
				faceNormal.set(unitOverlapVector);
			}
			faceNormalDot = faceNormal.dot(unitOverlapVector);
		} else {
			float refDepth = Math.max(dOv, 0.1f);
			float normalEps = Math.max(0.0015f, Math.min(0.005f, 0.004f * refDepth));
			float latX = r1.x - dOv * unitOverlapVector.x;
			float latY = r1.y - dOv * unitOverlapVector.y;
			float latZ = r1.z - dOv * unitOverlapVector.z;
			float[] fracs = {0.0f, 0.005f, 0.02f, -0.005f};
			float bestDot = -2.0f;
			boolean foundFace = false;
			for (int s = 0; s < 2 && !foundFace; s++) {
				float eps = normalEps * (s == 0 ? 1.0f : 2.5f);
				for (int f = 0; f < fracs.length; f++) {
					float frac = fracs[f];
					probePoint.set(
							overlapPoint.x - latX * frac - unitOverlapVector.x * eps,
							overlapPoint.y - latY * frac - unitOverlapVector.y * eps,
							overlapPoint.z - latZ * frac - unitOverlapVector.z * eps
					);
					object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
					if (!probePen.isZero()) {
						faceSampleBest.set(probePen).normalize().negate();
						float dot = faceSampleBest.dot(unitOverlapVector);
						if (!foundFace || dot > bestDot) {
							bestDot = dot;
							faceNormal.set(faceSampleBest);
							foundFace = true;
						}
						if (dot >= 0.95f) {
							break;
						}
					}
				}
			}
			if (foundFace) {
				faceNormalDot = bestDot;
			} else {
				faceNormal.set(unitOverlapVector);
				faceNormalDot = 0.0f;
			}
		}

		// Verify that the center-of-mass ray (or face plane for hollow shapes) is at the contact depth and hits object2
		boolean centerRayNearContact;
		float centerCheckDepth;
		if (internalContact) {
			centerRayNearContact = false;
			centerCheckDepth = dOv;
		} else if (dRay > 0.0f) {
			centerRayNearContact = dRay >= dMax - 0.015f * Math.max(dMax, 0.01f) || dRay >= dSurface;
			centerCheckDepth = dRay;
		} else {
			float dFace = r1.dot(faceNormal);
			float dCenterAlongN = (faceNormalDot > 0.5f && dFace > 0.0f) ? (dFace / faceNormalDot) : -1.0f;
			centerRayNearContact = dCenterAlongN > 0.0f && (dCenterAlongN >= dMax - 0.015f * Math.max(dMax, 0.01f) || dCenterAlongN >= dSurface);
			centerCheckDepth = (dCenterAlongN > 0.0f) ? dCenterAlongN : dOv;
		}
		boolean centerRayHitsObj2 = false;
		if (centerRayNearContact) {
			float skin2 = restingContact
					? Math.min(0.005f, 0.02f * object.extent)
					: Math.min(0.002f, 0.01f * Math.max(dMax, 0.01f));
			probePoint.set(
					originalCom1.x + unitOverlapVector.x * centerCheckDepth,
					originalCom1.y + unitOverlapVector.y * centerCheckDepth,
					originalCom1.z + unitOverlapVector.z * centerCheckDepth
			);
			object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				centerRayHitsObj2 = true;
			} else {
				probePoint.set(
						originalCom1.x + unitOverlapVector.x * (centerCheckDepth + skin2),
						originalCom1.y + unitOverlapVector.y * (centerCheckDepth + skin2),
						originalCom1.z + unitOverlapVector.z * (centerCheckDepth + skin2)
				);
				object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
				if (!probePen.isZero()) {
					centerRayHitsObj2 = true;
				}
			}
		}
		boolean centerRayInContact = centerRayNearContact && centerRayHitsObj2;

		// Build orthonormal tangent basis (t1, t2). When the contacting object specifies a preferred
		// local tangent axis (e.g., a straight generator axis on a curved lateral surface), align t1
		// with it so the 1D line support and perpendicular rolling axis stay uncoupled even under angled
		// pushes or slight axial slip. Otherwise align with tangential force, relative velocity, face
		// tilt, tipping spin, supporting edge normal, or lever arm.
		boolean basisAlignedToPreferredAxis = false;
		if (!internalContact) {
			probeTemp.set(unitOverlapVector);
			originalRotation.antirotateVector(probeTemp);
			if (object.getPreferredContactTangentAxis(probeTemp, probePen)) {
				originalRotation.rotateVector(probePen);
				buildTangentBasis(unitOverlapVector, probePen, t1, t2);
				basisAlignedToPreferredAxis = true;
			}
		}
		if (basisAlignedToPreferredAxis) {
			// Already aligned to shape's preferred contact tangent axis (t1) and perpendicular axis (t2)
		} else if (tangentialForce.length() > 0.0001f) {
			buildTangentBasis(unitOverlapVector, tangentialForce, t1, t2);
		} else {
			getWorldVelocityAt(object2, overlapPoint, worldTime, obj2WorldVel);
			relativeVelocity.set(velocity).subtract(obj2WorldVel);
			float relVelDot = relativeVelocity.dot(unitOverlapVector);
			vTangential.set(
					relativeVelocity.x - relVelDot * unitOverlapVector.x,
					relativeVelocity.y - relVelDot * unitOverlapVector.y,
					relativeVelocity.z - relVelDot * unitOverlapVector.z
			);
			if (vTangential.length() > 0.0001f) {
				buildTangentBasis(unitOverlapVector, vTangential, t1, t2);
			} else if (faceNormalDot > 0.5f && faceNormalDot < 0.999999f) {
				buildTangentBasis(unitOverlapVector, faceNormal, t1, t2);
			} else {
				spinTangentHint.set(angularVelocity).cross(unitOverlapVector);
				if (spinTangentHint.length() > 0.01f) {
					buildTangentBasis(unitOverlapVector, spinTangentHint, t1, t2);
				} else if (!centerRayInContact && faceNormalDot > 0.99f
						&& findObject2EdgeNormalHint(object2, originalPosition2, originalCom2, rotation2, worldTime,
								overlapPoint, originalCom1, unitOverlapVector, overlapLen, edgeNormalHint)) {
					buildTangentBasis(unitOverlapVector, edgeNormalHint, t1, t2);
				} else {
					buildTangentBasis(unitOverlapVector, r1, t1, t2);
				}
			}
		}

		s1Min = 0.0f;
		s1Max = 0.0f;
		s2Min = 0.0f;
		s2Max = 0.0f;
		boolean enteredCenteredFlatSupport = false;

		if (centerRayNearContact && faceNormalDot > 0.99f) {
			float faceDepth;
			if (dRay > 0.0f) {
				faceDepth = (faceNormalDot > 0.9999f)
						? dRay
						: findSurfaceDistance(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, maxDist1);
				if (faceDepth <= 0.0f) {
					faceDepth = dRay;
				}
			} else {
				faceDepth = r1.dot(faceNormal);
			}
			// Project (t1, t2) onto the face plane for probing object's own face flatness
			buildTangentBasis(faceNormal, t1, faceT1, faceT2);
			float maxTan1 = object.extent + comOffset1.length();
			float s1Pos, s1Neg, s2Pos, s2Neg;
			if (dRay > 0.0f) {
				s1Pos = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
				faceT1.negate();
				s1Neg = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
				s2Pos = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
				faceT2.negate();
				s2Neg = measureFlatSupportExtent(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
			} else {
				s1Pos = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
				faceT1.negate();
				s1Neg = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT1, maxTan1);
				s2Pos = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
				faceT2.negate();
				s2Neg = measureFlatSupportExtentHollow(object, originalPosition, originalCom1, originalRotation, worldTime, faceNormal, faceDepth, faceT2, maxTan1);
			}

			obj2Anchor.set(
					originalCom1.x + unitOverlapVector.x * centerCheckDepth,
					originalCom1.y + unitOverlapVector.y * centerCheckDepth,
					originalCom1.z + unitOverlapVector.z * centerCheckDepth
			);
			if (centerRayHitsObj2) {
				float o2S1Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t1, s1Pos);
				faceT1.set(t1).negate();
				float o2S1Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT1, s1Neg);
				float o2S2Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t2, s2Pos);
				faceT2.set(t2).negate();
				float o2S2Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT2, s2Neg);

				s1Min = -Math.min(s1Neg, o2S1Neg);
				s1Max = Math.min(s1Pos, o2S1Pos);
				s2Min = -Math.min(s2Neg, o2S2Neg);
				s2Max = Math.min(s2Pos, o2S2Pos);
				if (dRay > 0.0f || (s1Min < -0.001f && s1Max > 0.001f && s2Min < -0.001f && s2Max > 0.001f)) {
					enteredCenteredFlatSupport = true;
				}
			} else if (s1Pos > 0.001f && s1Neg > 0.001f && s2Pos > 0.001f && s2Neg > 0.001f) {
				// object2 may itself be hollow under COM (e.g., box or pipe on a hollow pipe or flat ring)
				float o2S1Pos = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, restingContact, t1, s1Pos);
				faceT1.set(t1).negate();
				float o2S1Neg = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, restingContact, faceT1, s1Neg);
				float o2S2Pos = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, restingContact, t2, s2Pos);
				faceT2.set(t2).negate();
				float o2S2Neg = measureObject2FlatSupportExtentHollow(object2, originalPosition2, rotation2, worldTime, obj2Anchor, overlapPoint, unitOverlapVector, dMax, overlapLen, restingContact, faceT2, s2Neg);
				if (o2S1Pos > 0.001f && o2S1Neg > 0.001f && o2S2Pos > 0.001f && o2S2Neg > 0.001f
						&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, t1, Math.min(s1Pos, o2S1Pos))
						&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, faceT1.set(t1).negate(), Math.min(s1Neg, o2S1Neg))
						&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, t2, Math.min(s2Pos, o2S2Pos))
						&& confirmSimultaneousSupport(object, object2, originalPosition, originalRotation, originalCom1, originalPosition2, rotation2, worldTime, faceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMax, faceT2.set(t2).negate(), Math.min(s2Neg, o2S2Neg))) {
					s1Min = -Math.min(s1Neg, o2S1Neg);
					s1Max = Math.min(s1Pos, o2S1Pos);
					s2Min = -Math.min(s2Neg, o2S2Neg);
					s2Max = Math.min(s2Pos, o2S2Pos);
					enteredCenteredFlatSupport = true;
				}
			}
		}
		if (!enteredCenteredFlatSupport) {
			if (internalContact) {
				// Internal cavity contact (e.g., object inside a hollow cylinder/sphere/box):
				// keep the exact contact point lever arm without running convex outer-face extrapolation.
				s1Min = r1.dot(t1);
				s1Max = s1Min;
				s2Min = r1.dot(t2);
				s2Max = s2Min;
			} else {
			// If a symmetric twin contact exists across the (com2 - com1) plane (e.g., two crescents of shifted pipes),
			// align (t1, t2) with that symmetry axis so the axis-aligned patch does not wrap diagonally around COM.
			if (overlapLen > 0.00005f) {
				float cx = originalCom2.x - originalCom1.x;
				float cy = originalCom2.y - originalCom1.y;
				float cz = originalCom2.z - originalCom1.z;
				float cDotN = cx * unitOverlapVector.x + cy * unitOverlapVector.y + cz * unitOverlapVector.z;
				faceT1.set(
						cx - cDotN * unitOverlapVector.x,
						cy - cDotN * unitOverlapVector.y,
						cz - cDotN * unitOverlapVector.z
				);
				if (faceT1.length() > 0.001f) {
					faceT1.normalize();
					faceT2.set(unitOverlapVector).cross(faceT1).normalize();
					float rPerpSym = r1.dot(faceT2);
					if (Math.abs(rPerpSym) > 0.01f) {
						float skinMirror = restingContact ? Math.min(0.005f, 0.02f * object.extent) : 0.0f;
						float penThresh = restingContact ? 0.00005f : 0.98f * overlapLen;
						probePoint.set(
								overlapPoint.x - 2.0f * rPerpSym * faceT2.x + unitOverlapVector.x * skinMirror,
								overlapPoint.y - 2.0f * rPerpSym * faceT2.y + unitOverlapVector.y * skinMirror,
								overlapPoint.z - 2.0f * rPerpSym * faceT2.z + unitOverlapVector.z * skinMirror
						);
						object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
						if (probePen.length() >= penThresh) {
							probePoint.set(
									overlapPoint.x - 2.0f * rPerpSym * faceT2.x - unitOverlapVector.x * 0.002f,
									overlapPoint.y - 2.0f * rPerpSym * faceT2.y - unitOverlapVector.y * 0.002f,
									overlapPoint.z - 2.0f * rPerpSym * faceT2.z - unitOverlapVector.z * 0.002f
							);
							object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
							if (!probePen.isZero()) {
								t1.set(faceT1);
								t2.set(faceT2);
							}
						}
					}
				}
			}

			// Protruding edge/corner contact or overhang where COM misses object2:
			// probe both object and object2 from overlapPoint along +/-t1 and +/-t2 and intersect their support patches
			float s1Ov = r1.dot(t1);
			float s2Ov = r1.dot(t2);
			float maxProbe = (object.extent + comOffset1.length()) * 2.0f;
			float e1Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, t1, maxProbe, true);
			faceT1.set(t1).negate();
			float e1Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, faceT1, maxProbe, true);
			float e2Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, t2, maxProbe, true);
			faceT2.set(t2).negate();
			float e2Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, overlapPoint, unitOverlapVector, dMax, faceT2, maxProbe, true);

			float o2E1Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, t1, e1Pos);
			faceT1.set(t1).negate();
			float o2E1Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, faceT1, e1Neg);
			float o2E2Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, t2, e2Pos);
			faceT2.set(t2).negate();
			float o2E2Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, overlapPoint, unitOverlapVector, dMax, overlapLen, faceT2, e2Neg);

			s1Min = s1Ov - Math.min(e1Neg, o2E1Neg);
			s1Max = s1Ov + Math.min(e1Pos, o2E1Pos);
			s2Min = s2Ov - Math.min(e2Neg, o2E2Neg);
			s2Max = s2Ov + Math.min(e2Pos, o2E2Pos);

			// Re-center once to the discovered overlap patch midpoint so corner-anchored contacts
			// (e.g., rotated box or edge overhanging a cliff) measure the full interior span along both axes.
			float s1Mid = 0.5f * (s1Min + s1Max);
			float s2Mid = 0.5f * (s2Min + s2Max);
			float ds1 = s1Mid - s1Ov;
			float ds2 = s2Mid - s2Ov;
			if (Math.abs(ds1) > 0.01f || Math.abs(ds2) > 0.01f) {
				obj2Anchor.set(
						overlapPoint.x + t1.x * ds1 + t2.x * ds2,
						overlapPoint.y + t1.y * ds1 + t2.y * ds2,
						overlapPoint.z + t1.z * ds1 + t2.z * ds2
				);
				float m1Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, t1, maxProbe, true);
				faceT1.set(t1).negate();
				float m1Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, faceT1, maxProbe, true);
				float m2Pos = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, t2, maxProbe, true);
				faceT2.set(t2).negate();
				float m2Neg = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, faceT2, maxProbe, true);

				float mo21Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t1, m1Pos);
				faceT1.set(t1).negate();
				float mo21Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT1, m1Neg);
				float mo22Pos = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, t2, m2Pos);
				faceT2.set(t2).negate();
				float mo22Neg = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT2, m2Neg);

				s1Min = Math.min(s1Min, s1Mid - Math.min(m1Neg, mo21Neg));
				s1Max = Math.max(s1Max, s1Mid + Math.min(m1Pos, mo21Pos));
				s2Min = Math.min(s2Min, s2Mid - Math.min(m2Neg, mo22Neg));
				s2Max = Math.max(s2Max, s2Mid + Math.min(m2Pos, mo22Pos));
			}

			// Check mirror contact points across the center-ray plane along t1 and t2 so symmetric
			// contacts that picked an off-axis discrete vertex due to tie-breaking do not induce spurious twist.
			if (overlapLen > 0.00005f) {
				float skinMirror = restingContact ? Math.min(0.005f, 0.02f * object.extent) : 0.0f;
				float penThresh = restingContact ? 0.00005f : 0.98f * overlapLen;
				if (Math.abs(s2Ov) > 0.01f && (s2Min > 0.001f || s2Max < -0.001f)) {
					probePoint.set(
							overlapPoint.x - 2.0f * s2Ov * t2.x + unitOverlapVector.x * skinMirror,
							overlapPoint.y - 2.0f * s2Ov * t2.y + unitOverlapVector.y * skinMirror,
							overlapPoint.z - 2.0f * s2Ov * t2.z + unitOverlapVector.z * skinMirror
					);
					object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
					if (probePen.length() >= penThresh) {
						probePoint.set(
								overlapPoint.x - 2.0f * s2Ov * t2.x - unitOverlapVector.x * 0.002f,
								overlapPoint.y - 2.0f * s2Ov * t2.y - unitOverlapVector.y * 0.002f,
								overlapPoint.z - 2.0f * s2Ov * t2.z - unitOverlapVector.z * 0.002f
						);
						object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							s2Min = Math.min(s2Min, -s2Ov);
							s2Max = Math.max(s2Max, -s2Ov);
						}
					}
				}
				if (Math.abs(s1Ov) > 0.01f && (s1Min > 0.001f || s1Max < -0.001f)) {
					probePoint.set(
							overlapPoint.x - 2.0f * s1Ov * t1.x + unitOverlapVector.x * skinMirror,
							overlapPoint.y - 2.0f * s1Ov * t1.y + unitOverlapVector.y * skinMirror,
							overlapPoint.z - 2.0f * s1Ov * t1.z + unitOverlapVector.z * skinMirror
					);
					object2.getPenetration(probePoint, originalPosition2, rotation2, worldTime, probeTemp, probePen);
					if (probePen.length() >= penThresh) {
						probePoint.set(
								overlapPoint.x - 2.0f * s1Ov * t1.x - unitOverlapVector.x * 0.002f,
								overlapPoint.y - 2.0f * s1Ov * t1.y - unitOverlapVector.y * 0.002f,
								overlapPoint.z - 2.0f * s1Ov * t1.z - unitOverlapVector.z * 0.002f
						);
						object.getPenetration(probePoint, originalPosition, originalRotation, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							s1Min = Math.min(s1Min, -s1Ov);
							s1Max = Math.max(s1Max, -s1Ov);
						}
					}
				}
			}
			}
		}

		// Anchor point on the support patch closest to the center-of-mass projection
		s1Zero = Math.max(s1Min, Math.min(s1Max, 0.0f));
		s2Zero = Math.max(s2Min, Math.min(s2Max, 0.0f));
		rAnchor.set(
				unitOverlapVector.x * dMax + t1.x * s1Zero + t2.x * s2Zero,
				unitOverlapVector.y * dMax + t1.y * s1Zero + t2.y * s2Zero,
				unitOverlapVector.z * dMax + t1.z * s1Zero + t2.z * s2Zero
		);
		// Use the resolved contact anchor for root2's lever arm so flat centered contacts don't inherit
		// arbitrary corner tie-breaking torque from overlapPoint, while point/internal contacts stay exact.
		r2.set(originalCom1).add(rAnchor).subtract(com2);
		if (!object2.physical && asm2 != null && !root2.freedomRotateX && !root2.freedomRotateY) {
			float r2N = r2.dot(unitOverlapVector);
			r2.set(unitOverlapVector).scale(r2N);
		}

		pitchRollLocked = !object.freedomRotateX && !object.freedomRotateY;
		kineticFriction = FastMath.min(object.getKineticFriction(), object2.getKineticFriction());
		staticFriction = FastMath.min(object.getStaticFriction(), object2.getStaticFriction());
		restitution = computeRestitution(object.elasticity, object2.elasticity);

		// Build distinct support patch extreme points (1 for sphere/point, 2 for edge/cylinder, 4 for flat face).
		// When pitch and roll are locked, resolve normal impact at the centroid without tipping torque.
		boolean span1 = (s1Max - s1Min) > 0.001f;
		boolean span2 = (s2Max - s2Min) > 0.001f;
		hasFlatSupport = span1 || span2;
		settleNormal.set(faceNormal);
		settleNormalDot = faceNormalDot;
		allowSettleClamp = !internalContact && (dRay > 0.0f || hasFlatSupport);
		if (!internalContact) {
			probeTemp.set(unitOverlapVector);
			originalRotation.antirotateVector(probeTemp);
			if (object.getRestingPlaneNormal(probeTemp, probePen)) {
				originalRotation.rotateVector(probePen);
				float planeDot = probePen.dot(unitOverlapVector);
				if (planeDot < 0.0f) {
					probePen.negate();
					planeDot = -planeDot;
				}
				if (planeDot > 0.99f) {
					settleNormal.set(probePen);
					settleNormalDot = planeDot;
					allowSettleClamp = true;
				}
			}
		}
		if (pitchRollLocked) {
			numPts = 1;
			pgsS1[0] = 0.0f;
			pgsS2[0] = 0.0f;
		} else if (!span1 && !span2) {
			numPts = 1;
			pgsS1[0] = s1Zero;
			pgsS2[0] = s2Zero;
		} else if (span1 && !span2) {
			numPts = 2;
			pgsS1[0] = s1Min; pgsS2[0] = s2Zero;
			pgsS1[1] = s1Max; pgsS2[1] = s2Zero;
		} else if (!span1) {
			numPts = 2;
			pgsS1[0] = s1Zero; pgsS2[0] = s2Min;
			pgsS1[1] = s1Zero; pgsS2[1] = s2Max;
		} else {
			numPts = 4;
			pgsS1[0] = s1Min; pgsS2[0] = s2Min;
			pgsS1[1] = s1Max; pgsS2[1] = s2Min;
			pgsS1[2] = s1Min; pgsS2[2] = s2Max;
			pgsS1[3] = s1Max; pgsS2[3] = s2Max;
		}
		} // end else (cachedManifold == null)

		// 3. Multi-point Projected Gauss-Seidel normal impact / bounce solver over support patch extremes
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(angularVelocity).scale(invDeg);
		if (b2 != null) {
			b2.vel.copyInto(obj2Velocity);
			b2.angVel.copyInto(obj2AngularVelocity);
			w2Rad.set(obj2AngularVelocity).scale(invDeg);
		} else {
			obj2Velocity.set(root2.getVelocity());
			obj2AngularVelocity.set(root2.getAngularVelocity());
			w2Rad.set(obj2AngularVelocity).scale(invDeg);
			if (hasComOffset2) {
				tempCross2.set(w2Rad).cross(comOffset2);
				obj2Velocity.add(tempCross2);
			}
		}
		obj2SpinVel.set(w2Rad).cross(r2);
		v2Contact.set(obj2Velocity).add(obj2SpinVel);

		float mass1 = Math.max(object.getMass(), 0.0001f);
		float mass2 = (b2 != null) ? b2.effMass : (root2.physical ? Math.max((asm2 != null ? asm2.totalMass : object2.getMass()), 0.0001f) : 0.0f);
		float invMass1 = 1.0f / mass1;
		float invMass2 = (b2 != null) ? b2.invMass : (root2.physical ? (1.0f / mass2) : 0.0f);
		boolean obj2VelModified = false;

		float bounceThreshold = 1.5f * world.getGravity() * deltaTime;

		float vCmNInit = (velocity.x - v2Contact.x) * unitOverlapVector.x
				+ (velocity.y - v2Contact.y) * unitOverlapVector.y
				+ (velocity.z - v2Contact.z) * unitOverlapVector.z;
		float c1Init = -w1Rad.dot(t2);
		float c2Init = w1Rad.dot(t1);
		boolean anyApproaching = false;
		float minNeeded = Float.MAX_VALUE;
		for (int k = 0; k < numPts; k++) {
			float v0 = vCmNInit + c1Init * pgsS1[k] + c2Init * pgsS2[k];
			pgsTarget[k] = (v0 > bounceThreshold) ? (-restitution * v0) : 0.0f;
			pgsAcc[k] = 0.0f;
			float needed = v0 - pgsTarget[k];
			if (needed < minNeeded) {
				minNeeded = needed;
			}
			if (v0 > 0.0f) {
				anyApproaching = true;
			}
		}

		if (anyApproaching) {
			float transDot1N = 1.0f;
			float transDot2N = 0.0f;
			if (root2.physical) {
				tempPoint.set(unitOverlapVector).negate();
				computeFreeDirectionForBody(tempPoint, object, null, originalRotation, freeDir1);
				transDot1N = -(freeDir1.dot(unitOverlapVector));
				computeFreeDirectionForBody(unitOverlapVector, root2, asm2, root2Rot, freeDir2);
				transDot2N = freeDir2.dot(unitOverlapVector);
			} else {
				freeDir1.set(unitOverlapVector).negate();
			}

			// Symmetric centroid pre-impulse for multi-point contacts so symmetric flat impacts resolve
			// without Gauss-Seidel ordering asymmetry.
			if (numPts > 1 && minNeeded > 0.00001f) {
				float s1Avg = 0.0f;
				float s2Avg = 0.0f;
				for (int k = 0; k < numPts; k++) {
					s1Avg += pgsS1[k];
					s2Avg += pgsS2[k];
				}
				s1Avg /= numPts;
				s2Avg /= numPts;
				rLead.set(
						unitOverlapVector.x * dMax + t1.x * s1Avg + t2.x * s2Avg,
						unitOverlapVector.y * dMax + t1.y * s1Avg + t2.y * s2Avg,
						unitOverlapVector.z * dMax + t1.z * s1Avg + t2.z * s2Avg
				);
				tempCross.set(rLead).cross(unitOverlapVector);
				applyInverseInertia(tempCross, object, originalRotation, tempInvInertia);
				float rotTerm1 = tempCross.dot(tempInvInertia);

				float rotTerm2 = 0.0f;
				if (root2.physical) {
					tempCross2.set(r2).cross(unitOverlapVector);
					applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
					rotTerm2 = tempCross2.dot(tempInvInertia2);
				}

				float denom = invMass1 * (transDot1N + rotTerm1) + invMass2 * (transDot2N + rotTerm2);
				if (denom > 0.00001f) {
					float jSym = (minNeeded / denom) * invMass1;
					float jEach = jSym / numPts;
					for (int k = 0; k < numPts; k++) {
						pgsAcc[k] = jEach;
					}
					if (transDot1N > 0.0f) {
						velocity.x += jSym * freeDir1.x;
						velocity.y += jSym * freeDir1.y;
						velocity.z += jSym * freeDir1.z;
					}
					if (rotTerm1 > 0.0f) {
						angularVelocity.x -= jSym * tempInvInertia.x * FastMath.TODEGREES;
						angularVelocity.y -= jSym * tempInvInertia.y * FastMath.TODEGREES;
						angularVelocity.z -= jSym * tempInvInertia.z * FastMath.TODEGREES;
						w1Rad.set(angularVelocity).scale(invDeg);
					}
					if (root2.physical && (transDot2N > 0.0f || rotTerm2 > 0.0f)) {
						float jSym2 = jSym * mass1 * invMass2;
						if (transDot2N > 0.0f) {
							obj2Velocity.x += jSym2 * freeDir2.x;
							obj2Velocity.y += jSym2 * freeDir2.y;
							obj2Velocity.z += jSym2 * freeDir2.z;
						}
						if (rotTerm2 > 0.0f) {
							obj2AngularVelocity.x += jSym2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += jSym2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += jSym2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
						}
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
						obj2VelModified = true;
					}
				}
			}

			int passes = (numPts == 1) ? 1 : 8;
			for (int pass = 0; pass < passes; pass++) {
				for (int idx = 0; idx < numPts; idx++) {
					int k = ((pass & 1) == 0) ? idx : (numPts - 1 - idx);
					float sk1 = pgsS1[k];
					float sk2 = pgsS2[k];
					float vCmNNow = (velocity.x - v2Contact.x) * unitOverlapVector.x
							+ (velocity.y - v2Contact.y) * unitOverlapVector.y
							+ (velocity.z - v2Contact.z) * unitOverlapVector.z;
					float vKn = vCmNNow + (-w1Rad.dot(t2)) * sk1 + (w1Rad.dot(t1)) * sk2;

					float rotTerm1 = 0.0f;
					if (!pitchRollLocked) {
						rLead.set(
								unitOverlapVector.x * dMax + t1.x * sk1 + t2.x * sk2,
								unitOverlapVector.y * dMax + t1.y * sk1 + t2.y * sk2,
								unitOverlapVector.z * dMax + t1.z * sk1 + t2.z * sk2
						);
						tempCross.set(rLead).cross(unitOverlapVector);
						applyInverseInertia(tempCross, object, originalRotation, tempInvInertia);
						rotTerm1 = tempCross.dot(tempInvInertia);
					}

					float rotTerm2 = 0.0f;
					if (root2.physical) {
						tempCross2.set(r2).cross(unitOverlapVector);
						applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
						rotTerm2 = tempCross2.dot(tempInvInertia2);
					}

					float denom = invMass1 * (transDot1N + rotTerm1) + invMass2 * (transDot2N + rotTerm2);
					if (denom <= 0.00001f) {
						continue;
					}
					float dj1 = ((vKn - pgsTarget[k]) / denom) * invMass1;
					float oldJ = pgsAcc[k];
					float newJ = Math.max(0.0f, oldJ + dj1);
					float appliedJ1 = newJ - oldJ;
					if (Math.abs(appliedJ1) <= 0.000001f) {
						continue;
					}
					pgsAcc[k] = newJ;

					if (transDot1N > 0.0f) {
						velocity.x += appliedJ1 * freeDir1.x;
						velocity.y += appliedJ1 * freeDir1.y;
						velocity.z += appliedJ1 * freeDir1.z;
					}

					if (rotTerm1 > 0.0f) {
						angularVelocity.x -= appliedJ1 * tempInvInertia.x * FastMath.TODEGREES;
						angularVelocity.y -= appliedJ1 * tempInvInertia.y * FastMath.TODEGREES;
						angularVelocity.z -= appliedJ1 * tempInvInertia.z * FastMath.TODEGREES;
						w1Rad.set(angularVelocity).scale(invDeg);
					}

					if (root2.physical && (transDot2N > 0.0f || rotTerm2 > 0.0f)) {
						float appliedJ2 = appliedJ1 * mass1 * invMass2;
						if (transDot2N > 0.0f) {
							obj2Velocity.x += appliedJ2 * freeDir2.x;
							obj2Velocity.y += appliedJ2 * freeDir2.y;
							obj2Velocity.z += appliedJ2 * freeDir2.z;
						}
						if (rotTerm2 > 0.0f) {
							obj2AngularVelocity.x += appliedJ2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += appliedJ2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += appliedJ2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
						}
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
						obj2VelModified = true;
					}
				}
			}
		}

		float jnImpact = 0.0f;
		float mImpact1 = 0.0f;
		float mImpact2 = 0.0f;
		for (int k = 0; k < numPts; k++) {
			jnImpact += pgsAcc[k];
			mImpact1 += pgsS1[k] * pgsAcc[k];
			mImpact2 += pgsS2[k] * pgsAcc[k];
		}

		// 1b. Resolve sustained external normal force (weight + thrust) with two-body action-reaction on physical object2
		float jnForceMob2Ratio = 0.0f;
		if (rawForceIntoSurface > 0.0f) {
			if (!root2.physical) {
				normalAccel = rawForceIntoSurface;
				if (restingContact && jnImpact <= 0.000001f) {
					float vSep = -((velocity.x - v2Contact.x) * unitOverlapVector.x
							+ (velocity.y - v2Contact.y) * unitOverlapVector.y
							+ (velocity.z - v2Contact.z) * unitOverlapVector.z);
					if (vSep > 0.0f) {
						normalAccel = Math.max(0.0f, rawForceIntoSurface - vSep / deltaTime);
					}
				}
				repelForce.set(unitOverlapVector).scale(-normalAccel);
				totalForce.add(repelForce);
			} else {
				computeBodyExternalAccel(root2, asm2, root2Rot, obj2Velocity, obj2ExtAccel);
				computeFreeDirectionForBody(obj2ExtAccel, root2, asm2, root2Rot, obj2FreeAccel);
				float relForceIntoSurface = rawForceIntoSurface - obj2FreeAccel.dot(unitOverlapVector);
				if (relForceIntoSurface > 0.0f) {
					computeFreeDirectionForBody(unitOverlapVector, root2, asm2, root2Rot, freeDir2);
					float transDot2 = freeDir2.dot(unitOverlapVector);
					tempCross2.set(r2).cross(unitOverlapVector);
					applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
					float rotTerm2 = tempCross2.dot(tempInvInertia2);
					float mob2 = invMass2 * (transDot2 + rotTerm2);
					jnForceMob2Ratio = mass1 * mob2;
					float denomForce = invMass1 + mob2;
					float reactionFraction = (denomForce > 0.00001f) ? (invMass1 / denomForce) : 1.0f;
					normalAccel = relForceIntoSurface * reactionFraction;
					repelForce.set(unitOverlapVector).scale(-normalAccel);
					totalForce.add(repelForce);

					float jnForce2 = (normalAccel * deltaTime) * mass1 * invMass2;
					if (jnForce2 > 0.000001f && (transDot2 > 0.0f || rotTerm2 > 0.0f)) {
						if (transDot2 > 0.0f) {
							obj2Velocity.x += jnForce2 * freeDir2.x;
							obj2Velocity.y += jnForce2 * freeDir2.y;
							obj2Velocity.z += jnForce2 * freeDir2.z;
						}
						if (rotTerm2 > 0.0f) {
							obj2AngularVelocity.x += jnForce2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += jnForce2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += jnForce2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
						}
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
						obj2VelModified = true;
					}
				}
			}
		}

		// 4 & 5. Coupled Coulomb Friction (static vs. kinetic), Load/Patch-Aware Spin Damping,
		// Rolling Resistance, and Support-Patch Normal Torque (Zero Moment Point + 2x2 Pivot Solver)
		float jnForce = normalAccel * deltaTime;
		float jnTransmitted = consumeTransmittedLoadAlong(unitOverlapVector, invMass1);
		float jnTotal = jnImpact + jnForce + jnTransmitted;
		blockedNormal1.zero();
		blockedNormal2.zero();
		if (root2.physical) {
			float jnNormal1 = jnImpact + jnForce;
			if (jnNormal1 > 0.000001f) {
				tempPoint.set(unitOverlapVector).negate();
				computeFreeDirectionForBody(tempPoint, object, null, originalRotation, freeDir1);
				blockedNormal1.set(tempPoint);
				applyMovementFreedom(blockedNormal1, object, originalRotation);
				blockedNormal1.subtract(freeDir1).scale(jnNormal1);
			}
			if (jnTotal > 0.000001f) {
				computeFreeDirectionForBody(unitOverlapVector, root2, asm2, root2Rot, freeDir2);
				blockedNormal2.set(unitOverlapVector);
				applyMovementFreedom(blockedNormal2, root2, root2Rot);
				blockedNormal2.subtract(freeDir2).scale(jnTotal * mass1);
			}
		}
		boolean transmittedLoadRecorded = false;
		boolean selfTransmittedLoadRecorded = false;
		boolean appliedSlipAndNormal = false;
		float appliedDeltaJnOut = 0.0f;
		float activeFrictionOut = kineticFriction;

		if (kineticFriction > 0.0f && jnTotal > 0.0f) {
			// Dampen relative twisting spin around the contact normal based on normal load, patch radius,
			// and polar inertia (at most once per contacting body root per step).
			if (!spinDampedRoots.contains(root2)) {
				spinDampedRoots.add(root2);
				float rPatchEff = computeEffectivePatchRadius(s1Min, s1Max, s2Min, s2Max, s1Zero, s2Zero, dMax);
				if (applyTwistingSpinDamping(object, null, originalRotation, root2, asm2, root2Rot,
						mass1, invMass2, kineticFriction, staticFriction, jnTotal, rPatchEff, deltaTime)) {
					obj2VelModified = true;
				}
			}

			// Pre-force tangential slip speed at the contact anchor determines static vs. kinetic regime
			if (pitchRollLocked) {
				vPreSlipVec.set(velocity);
			} else {
				spinVel.set(w1Rad).cross(rAnchor);
				vPreSlipVec.set(velocity).add(spinVel);
			}
			vPreSlipVec.subtract(v2Contact);
			float preRelNormal = vPreSlipVec.dot(unitOverlapVector);
			vPreSlipVec.x -= preRelNormal * unitOverlapVector.x;
			vPreSlipVec.y -= preRelNormal * unitOverlapVector.y;
			vPreSlipVec.z -= preRelNormal * unitOverlapVector.z;
			float preSlipSpeed = vPreSlipVec.length();

			// Predicted post-force velocity at the contact anchor in the tangent plane
			vPred.set(
					velocity.x + totalForce.x * deltaTime,
					velocity.y + totalForce.y * deltaTime,
					velocity.z + totalForce.z * deltaTime
			);
			wPredRad.set(
					w1Rad.x + totalTorque.x * invDeg * deltaTime,
					w1Rad.y + totalTorque.y * invDeg * deltaTime,
					w1Rad.z + totalTorque.z * invDeg * deltaTime
			);
			if (pitchRollLocked) {
				surfaceVelocity.set(vPred);
			} else {
				spinVel.set(wPredRad).cross(rAnchor);
				surfaceVelocity.set(vPred).add(spinVel);
			}

			relativeSurfaceVelocity.set(surfaceVelocity).subtract(v2Contact);
			float relNormal = relativeSurfaceVelocity.dot(unitOverlapVector);
			vTangential.set(
					relativeSurfaceVelocity.x - relNormal * unitOverlapVector.x,
					relativeSurfaceVelocity.y - relNormal * unitOverlapVector.y,
					relativeSurfaceVelocity.z - relNormal * unitOverlapVector.z
			);

			float slipSpeed = vTangential.length();
			if (slipSpeed > 0.0001f) {
				appliedSlipAndNormal = true;
				float sPivot = (float) Math.hypot(s1Zero, s2Zero);
				boolean offCenterPivot = !pitchRollLocked && jnForce > 0.0f && sPivot > 0.0001f;
				float activeFriction = (preSlipSpeed <= STICTION_SLIP_THRESHOLD) ? staticFriction : kineticFriction;
				float appliedDeltaJn = 0.0f;

				for (int fPass = 0; fPass < 2; fPass++) {
					boolean frictionSaturated = false;
					appliedDeltaJn = 0.0f;

					if (offCenterPivot) {
						// 3D off-center pivot decomposition:
						// - pivotDir points from CM projection to closest support point (coupled 2x2 normal + pivot solve)
						// - pivotPerp is orthogonal in the tangent plane where support spans 0 (uncoupled rolling / ZMP solve)
						pivotDir.set(
								t1.x * s1Zero + t2.x * s2Zero,
								t1.y * s1Zero + t2.y * s2Zero,
								t1.z * s1Zero + t2.z * s2Zero
						).scale(1.0f / sPivot);
						pivotPerp.set(unitOverlapVector).cross(pivotDir).normalize();
						pivotAxis.set(pivotDir).cross(unitOverlapVector).normalize();
						perpAxis.set(pivotPerp).cross(unitOverlapVector).normalize();

						float mob2RatioN = 0.0f;
						float mob2RatioP = 0.0f;
						float mob2RatioQ = 0.0f;
						if (root2.physical) {
							mob2RatioN = jnForceMob2Ratio;

							computeFreeDirectionForBody(pivotDir, root2, asm2, root2Rot, freeDir2);
							float transDot2P = freeDir2.dot(pivotDir);
							tempCross2.set(r2).cross(pivotDir);
							applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
							mob2RatioP = mass1 * invMass2 * (transDot2P + tempCross2.dot(tempInvInertia2));

							computeFreeDirectionForBody(pivotPerp, root2, asm2, root2Rot, freeDir2);
							float transDot2Q = freeDir2.dot(pivotPerp);
							tempCross2.set(r2).cross(pivotPerp);
							applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
							mob2RatioQ = mass1 * invMass2 * (transDot2Q + tempCross2.dot(tempInvInertia2));
						}

						applyInverseInertia(pivotAxis, object, originalRotation, tempInvInertia);
						float invIP = pivotAxis.dot(tempInvInertia);
						applyInverseInertia(perpAxis, object, originalRotation, tempInvInertia);
						float invIQ = perpAxis.dot(tempInvInertia);

						float vP = vTangential.dot(pivotDir);
						float vQ = vTangential.dot(pivotPerp);
						float vPnFree = relNormal + jnForce * (1.0f + jnForceMob2Ratio);
						float jnBase = jnImpact + jnTransmitted;

						float aNN = 1.0f + sPivot * sPivot * invIP + mob2RatioN;
						float aTT = 1.0f + dMax * dMax * invIP + mob2RatioP;
						float aNT = sPivot * dMax * invIP;

						float jnEdge;
						float jtP;
						if (vPnFree <= 0.0f) {
							jnEdge = 0.0f;
							float maxF0 = activeFriction * jnBase;
							float jtPRaw = vP / aTT;
							if (Math.abs(jtPRaw) > maxF0) {
								frictionSaturated = true;
							}
							jtP = Math.max(-maxF0, Math.min(maxF0, jtPRaw));
						} else {
							float det = aNN * aTT - aNT * aNT;
							jnEdge = (aTT * vPnFree + aNT * vP) / det;
							jtP = (aNT * vPnFree + aNN * vP) / det;

							if (jnEdge < 0.0f) {
								jnEdge = 0.0f;
								float maxF0 = activeFriction * jnBase;
								float jtPRaw = vP / aTT;
								if (Math.abs(jtPRaw) > maxF0) {
									frictionSaturated = true;
								}
								jtP = Math.max(-maxF0, Math.min(maxF0, jtPRaw));
							} else {
								float maxF = activeFriction * (jnBase + jnEdge);
								if (jtP > maxF) {
									frictionSaturated = true;
									float slipDenom = aNN - activeFriction * aNT;
									if (slipDenom > 0.1f) {
										jnEdge = Math.max(0.0f, (vPnFree + activeFriction * aNT * jnBase) / slipDenom);
										jtP = activeFriction * (jnBase + jnEdge);
									} else {
										jnEdge = vPnFree / aNN;
										jtP = Math.min(Math.max(0.0f, vP) / (1.0f + mob2RatioP), activeFriction * (jnBase + jnEdge));
									}
								} else if (jtP < -maxF) {
									frictionSaturated = true;
									float slipDenom = aNN + activeFriction * aNT;
									if (slipDenom > 0.1f) {
										jnEdge = Math.max(0.0f, (vPnFree - activeFriction * aNT * jnBase) / slipDenom);
										jtP = -activeFriction * (jnBase + jnEdge);
									} else {
										jnEdge = vPnFree / aNN;
										jtP = -Math.min(Math.max(0.0f, -vP) / (1.0f + mob2RatioP), activeFriction * (jnBase + jnEdge));
									}
								}
							}
						}

						// If near-flat face settling clamps the pivot rotation, adjust jnEdge and jtP
						// so contact normal/tangential velocities stay consistent with the clamped rotation.
						boolean pivotSettleClamped = false;
						float clampedAngPX = 0.0f;
						float clampedAngPY = 0.0f;
						float clampedAngPZ = 0.0f;
						if (allowSettleClamp && settleNormalDot > 0.99f) {
							float netAngP0 = dMax * jtP - sPivot * jnEdge;
							if (Math.abs(netAngP0) > 0.00001f) {
								tempAngImpulse.set(pivotAxis).scale(netAngP0);
								applyInverseInertia(tempAngImpulse, object, originalRotation, tempAngDelta);
								float beforeX = tempAngDelta.x;
								float beforeY = tempAngDelta.y;
								float beforeZ = tempAngDelta.z;
								clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
								if (tempAngDelta.x != beforeX || tempAngDelta.y != beforeY || tempAngDelta.z != beforeZ) {
									pivotSettleClamped = true;
									clampedAngPX = tempAngDelta.x;
									clampedAngPY = tempAngDelta.y;
									clampedAngPZ = tempAngDelta.z;
									spinVel.set(tempAngDelta.x - beforeX, tempAngDelta.y - beforeY, tempAngDelta.z - beforeZ).cross(rAnchor);
									if (vPnFree > 0.0f) {
										jnEdge = Math.max(0.0f, Math.min(jnForce, jnEdge + spinVel.dot(unitOverlapVector)));
									}
									float maxFClamped = activeFriction * (jnBase + jnEdge);
									float jtPClampedRaw = jtP + spinVel.dot(pivotDir) / (1.0f + mob2RatioP);
									if (Math.abs(jtPClampedRaw) > maxFClamped) {
										frictionSaturated = true;
									}
									jtP = Math.max(-maxFClamped, Math.min(maxFClamped, jtPClampedRaw));
								}
							}
						}

						float jnTotalEff = jnBase + jnEdge;
						float maxFEff = activeFriction * jnTotalEff;

						// Uncoupled rolling / ZMP solve along pivotPerp (measure directly along +/-pivotPerp
						// when a flat support exists so skewed (t1, t2) axes cannot leak extent into a curved rolling axis).
						float q1 = pivotPerp.dot(t1);
						float q2 = pivotPerp.dot(t2);
						float qMin;
						float qMax;
						if (hasFlatSupport && !internalContact) {
							obj2Anchor.set(originalCom1).add(rAnchor);
							float maxProbeQ = (object.extent + comOffset1.length()) * 2.0f;
							float qPos1 = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, pivotPerp, maxProbeQ, true);
							faceT1.set(pivotPerp).negate();
							float qNeg1 = measureFlatSupportExtentFromPoint(object, originalPosition, originalCom1, originalRotation, worldTime, obj2Anchor, unitOverlapVector, dMax, faceT1, maxProbeQ, true);
							float qPos2 = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, pivotPerp, qPos1);
							float qNeg2 = measureObject2FlatSupportExtentFromPoint(object2, originalPosition2, originalCom2, rotation2, worldTime, obj2Anchor, unitOverlapVector, dMax, overlapLen, faceT1, qNeg1);
							qMin = -Math.min(qNeg1, qNeg2);
							qMax = Math.min(qPos1, qPos2);
						} else {
							qMin = Math.min(q1 * s1Min, q1 * s1Max) + Math.min(q2 * s2Min, q2 * s2Max);
							qMax = Math.max(q1 * s1Min, q1 * s1Max) + Math.max(q2 * s2Min, q2 * s2Max);
						}
						float mAlreadyQ = Math.max(qMin * jnImpact, Math.min(qMax * jnImpact, q1 * mImpact1 + q2 * mImpact2));
						float dMQMin = qMin * jnTotalEff - mAlreadyQ;
						float dMQMax = qMax * jnTotalEff - mAlreadyQ;

						float jtQTransRaw = vQ / (1.0f + mob2RatioQ);
						float jtQTrans = Math.max(-maxFEff, Math.min(maxFEff, jtQTransRaw));
						float dMQReq = dMax * jtQTrans;
						float jtQ;
						float dMQ;
						if (dMQReq >= dMQMin && dMQReq <= dMQMax) {
							if (Math.abs(jtQTransRaw) > maxFEff) {
								frictionSaturated = true;
							}
							jtQ = jtQTrans;
							dMQ = dMQReq;
						} else {
							dMQ = Math.max(dMQMin, Math.min(dMQMax, dMQReq));
							float wtQ = 1.0f + dMax * dMax * invIQ + mob2RatioQ;
							float jtQRoll = (vQ + dMax * invIQ * dMQ) / wtQ;
							if (vQ >= 0.0f) {
								if (jtQRoll > maxFEff) {
									frictionSaturated = true;
								}
								jtQ = Math.max(0.0f, Math.min(jtQRoll, maxFEff));
							} else {
								if (jtQRoll < -maxFEff) {
									frictionSaturated = true;
								}
								jtQ = Math.min(0.0f, Math.max(jtQRoll, -maxFEff));
							}
						}

						// Enforce isotropic Coulomb friction cone across (jtP, jtQ)
						float jtMag = (float) Math.hypot(jtP, jtQ);
						if (jtMag > maxFEff && jtMag > 0.000001f) {
							frictionSaturated = true;
							float coneScale = maxFEff / jtMag;
							jtP *= coneScale;
							jtQ *= coneScale;
							if (!pivotSettleClamped && vPnFree > 0.0f) {
								jnEdge = Math.max(0.0f, (vPnFree + aNT * jtP) / aNN);
								jnTotalEff = jnBase + jnEdge;
								dMQMin = qMin * jnTotalEff - mAlreadyQ;
								dMQMax = qMax * jnTotalEff - mAlreadyQ;
							}
							dMQ = Math.max(dMQMin, Math.min(dMQMax, dMax * jtQ));
						}

						if (fPass == 0 && frictionSaturated && activeFriction > kineticFriction) {
							activeFriction = kineticFriction;
							continue;
						}

						float deltaJn = jnEdge - jnForce;
						appliedDeltaJn = deltaJn;
						float netAngP = dMax * jtP - sPivot * jnEdge;
						float netAngQ = dMax * jtQ - dMQ;

						jtVec.set(
								jtP * pivotDir.x + jtQ * pivotPerp.x,
								jtP * pivotDir.y + jtQ * pivotPerp.y,
								jtP * pivotDir.z + jtQ * pivotPerp.z
						);

						if (root2.physical) {
							combinedImpulse.set(
									blockedNormal1.x - deltaJn * unitOverlapVector.x - jtVec.x,
									blockedNormal1.y - deltaJn * unitOverlapVector.y - jtVec.y,
									blockedNormal1.z - deltaJn * unitOverlapVector.z - jtVec.z
							);
							computeFreeDirectionForBody(combinedImpulse, object, null, originalRotation, combinedFree);
							velocity.add(combinedFree);
						} else {
							velocity.x -= deltaJn * unitOverlapVector.x + jtVec.x;
							velocity.y -= deltaJn * unitOverlapVector.y + jtVec.y;
							velocity.z -= deltaJn * unitOverlapVector.z + jtVec.z;
						}

						if (pivotSettleClamped) {
							tempAngDelta.zero();
							if (Math.abs(netAngQ) > 0.00001f) {
								tempAngImpulse.set(perpAxis).scale(netAngQ);
								applyInverseInertia(tempAngImpulse, object, originalRotation, tempAngDelta);
								clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
							}
							angularVelocity.x += (clampedAngPX + tempAngDelta.x) * FastMath.TODEGREES;
							angularVelocity.y += (clampedAngPY + tempAngDelta.y) * FastMath.TODEGREES;
							angularVelocity.z += (clampedAngPZ + tempAngDelta.z) * FastMath.TODEGREES;
							w1Rad.set(angularVelocity).scale(invDeg);
						} else {
							tempAngImpulse.set(
									netAngP * pivotAxis.x + netAngQ * perpAxis.x,
									netAngP * pivotAxis.y + netAngQ * perpAxis.y,
									netAngP * pivotAxis.z + netAngQ * perpAxis.z
							);
							if (tempAngImpulse.length() > 0.00001f) {
								applyInverseInertia(tempAngImpulse, object, originalRotation, tempAngDelta);
								if (allowSettleClamp) {
									clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
								}
								angularVelocity.x += tempAngDelta.x * FastMath.TODEGREES;
								angularVelocity.y += tempAngDelta.y * FastMath.TODEGREES;
								angularVelocity.z += tempAngDelta.z * FastMath.TODEGREES;
								w1Rad.set(angularVelocity).scale(invDeg);
							}
						}
					} else if (pitchRollLocked) {
						slipDir.set(vTangential).scale(1.0f / slipSpeed);

						float mob2RatioT = 0.0f;
						if (root2.physical) {
							computeFreeDirectionForBody(slipDir, root2, asm2, root2Rot, freeDir2);
							float transDot2T = freeDir2.dot(slipDir);
							tempCross2.set(r2).cross(slipDir);
							applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
							mob2RatioT = mass1 * invMass2 * (transDot2T + tempCross2.dot(tempInvInertia2));
						}

						float maxFrictionImpulse = activeFriction * jnTotal;
						float jtRaw = slipSpeed / (1.0f + mob2RatioT);
						if (jtRaw > maxFrictionImpulse) {
							frictionSaturated = true;
						}
						if (fPass == 0 && frictionSaturated && activeFriction > kineticFriction) {
							activeFriction = kineticFriction;
							continue;
						}
						float jtTrans = Math.min(jtRaw, maxFrictionImpulse);
						if (root2.physical) {
							combinedImpulse.set(
									blockedNormal1.x - jtTrans * slipDir.x,
									blockedNormal1.y - jtTrans * slipDir.y,
									blockedNormal1.z - jtTrans * slipDir.z
							);
							computeFreeDirectionForBody(combinedImpulse, object, null, originalRotation, combinedFree);
							velocity.add(combinedFree);
						} else {
							velocity.x -= jtTrans * slipDir.x;
							velocity.y -= jtTrans * slipDir.y;
							velocity.z -= jtTrans * slipDir.z;
						}
						jtVec.set(slipDir).scale(jtTrans);
					} else {
						// Decompose tangential friction and normal-reaction ZMP moment budgets independently
						// along the orthogonal support-patch axes (t1, t2) with circular Coulomb cone clamping.
						// This ensures a cylinder's long axial support cannot block rolling perpendicular to its axis.
						float maxFrictionImpulse = activeFriction * jnTotal;
						float v1 = vTangential.dot(t1);
						float v2 = vTangential.dot(t2);

						float mob2Ratio1 = 0.0f;
						float mob2Ratio2 = 0.0f;
						if (root2.physical) {
							faceT1.set(t1);
							if (v1 < 0.0f) {
								faceT1.negate();
							}
							computeFreeDirectionForBody(faceT1, root2, asm2, root2Rot, freeDir2);
							float transDot21 = freeDir2.dot(faceT1);
							tempCross2.set(r2).cross(faceT1);
							applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
							mob2Ratio1 = mass1 * invMass2 * (transDot21 + tempCross2.dot(tempInvInertia2));

							faceT2.set(t2);
							if (v2 < 0.0f) {
								faceT2.negate();
							}
							computeFreeDirectionForBody(faceT2, root2, asm2, root2Rot, freeDir2);
							float transDot22 = freeDir2.dot(faceT2);
							tempCross2.set(r2).cross(faceT2);
							applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
							mob2Ratio2 = mass1 * invMass2 * (transDot22 + tempCross2.dot(tempInvInertia2));
						}

						rollAxis.set(t1).cross(unitOverlapVector);
						float rollAxis1Len = rollAxis.length();
						float invI1 = 0.0f;
						if (rollAxis1Len > 0.0001f) {
							rollAxis.scale(1.0f / rollAxis1Len);
							applyInverseInertia(rollAxis, object, originalRotation, tempInvInertia);
							invI1 = rollAxis.dot(tempInvInertia);
						}

						rollAxis2.set(t2).cross(unitOverlapVector);
						float rollAxis2Len = rollAxis2.length();
						float invI2 = 0.0f;
						if (rollAxis2Len > 0.0001f) {
							rollAxis2.scale(1.0f / rollAxis2Len);
							applyInverseInertia(rollAxis2, object, originalRotation, tempInvInertia);
							invI2 = rollAxis2.dot(tempInvInertia);
						}

						float dM1Min = s1Min * jnTotal - mImpact1;
						float dM1Max = s1Max * jnTotal - mImpact1;
						float jt1TransRaw = v1 / (1.0f + mob2Ratio1);
						float jt1Trans = Math.max(-maxFrictionImpulse, Math.min(maxFrictionImpulse, jt1TransRaw));
						float dM1Req = dMax * jt1Trans;
						float jt1;
						float dM1;
						if (invI1 <= 0.0f || (dM1Req >= dM1Min && dM1Req <= dM1Max)) {
							if (Math.abs(jt1TransRaw) > maxFrictionImpulse) {
								frictionSaturated = true;
							}
							jt1 = jt1Trans;
							dM1 = dM1Req;
						} else {
							dM1 = Math.max(dM1Min, Math.min(dM1Max, dM1Req));
							float wt1 = 1.0f + dMax * dMax * invI1 + mob2Ratio1;
							float jt1Roll = (v1 + dMax * invI1 * dM1) / wt1;
							if (v1 >= 0.0f) {
								if (jt1Roll > maxFrictionImpulse) {
									frictionSaturated = true;
								}
								jt1 = Math.max(0.0f, Math.min(jt1Roll, maxFrictionImpulse));
							} else {
								if (jt1Roll < -maxFrictionImpulse) {
									frictionSaturated = true;
								}
								jt1 = Math.min(0.0f, Math.max(jt1Roll, -maxFrictionImpulse));
							}
						}

						float dM2Min = s2Min * jnTotal - mImpact2;
						float dM2Max = s2Max * jnTotal - mImpact2;
						float jt2TransRaw = v2 / (1.0f + mob2Ratio2);
						float jt2Trans = Math.max(-maxFrictionImpulse, Math.min(maxFrictionImpulse, jt2TransRaw));
						float dM2Req = dMax * jt2Trans;
						float jt2;
						float dM2;
						if (invI2 <= 0.0f || (dM2Req >= dM2Min && dM2Req <= dM2Max)) {
							if (Math.abs(jt2TransRaw) > maxFrictionImpulse) {
								frictionSaturated = true;
							}
							jt2 = jt2Trans;
							dM2 = dM2Req;
						} else {
							dM2 = Math.max(dM2Min, Math.min(dM2Max, dM2Req));
							float wt2 = 1.0f + dMax * dMax * invI2 + mob2Ratio2;
							float jt2Roll = (v2 + dMax * invI2 * dM2) / wt2;
							if (v2 >= 0.0f) {
								if (jt2Roll > maxFrictionImpulse) {
									frictionSaturated = true;
								}
								jt2 = Math.max(0.0f, Math.min(jt2Roll, maxFrictionImpulse));
							} else {
								if (jt2Roll < -maxFrictionImpulse) {
									frictionSaturated = true;
								}
								jt2 = Math.min(0.0f, Math.max(jt2Roll, -maxFrictionImpulse));
							}
						}

						float jtMag = (float) Math.hypot(jt1, jt2);
						if (jtMag > maxFrictionImpulse && jtMag > 0.000001f) {
							frictionSaturated = true;
							float coneScale = maxFrictionImpulse / jtMag;
							jt1 *= coneScale;
							jt2 *= coneScale;
							dM1 = Math.max(dM1Min, Math.min(dM1Max, dMax * jt1));
							dM2 = Math.max(dM2Min, Math.min(dM2Max, dMax * jt2));
						}

						if (fPass == 0 && frictionSaturated && activeFriction > kineticFriction) {
							activeFriction = kineticFriction;
							continue;
						}

						jtVec.set(
								jt1 * t1.x + jt2 * t2.x,
								jt1 * t1.y + jt2 * t2.y,
								jt1 * t1.z + jt2 * t2.z
						);

						if (root2.physical) {
							combinedImpulse.set(
									blockedNormal1.x - jtVec.x,
									blockedNormal1.y - jtVec.y,
									blockedNormal1.z - jtVec.z
							);
							computeFreeDirectionForBody(combinedImpulse, object, null, originalRotation, combinedFree);
							velocity.add(combinedFree);
						} else {
							velocity.x -= jtVec.x;
							velocity.y -= jtVec.y;
							velocity.z -= jtVec.z;
						}

						float netAng1 = (invI1 > 0.0f) ? (dMax * jt1 - dM1) : 0.0f;
						float netAng2 = (invI2 > 0.0f) ? (dMax * jt2 - dM2) : 0.0f;
						if (Math.abs(netAng1) > 0.00001f || Math.abs(netAng2) > 0.00001f) {
							tempAngImpulse.set(
									netAng1 * rollAxis.x + netAng2 * rollAxis2.x,
									netAng1 * rollAxis.y + netAng2 * rollAxis2.y,
									netAng1 * rollAxis.z + netAng2 * rollAxis2.z
							);
							if (tempAngImpulse.length() > 0.00001f) {
								applyInverseInertia(tempAngImpulse, object, originalRotation, tempAngDelta);
								if (allowSettleClamp) {
									clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
								}
								angularVelocity.x += tempAngDelta.x * FastMath.TODEGREES;
								angularVelocity.y += tempAngDelta.y * FastMath.TODEGREES;
								angularVelocity.z += tempAngDelta.z * FastMath.TODEGREES;
								w1Rad.set(angularVelocity).scale(invDeg);
							}
						}
					}
					break;
				}

				activeFrictionOut = activeFriction;

				// Apply equal-and-opposite tangential friction impulse and torque to physical object2.
				// Combine with blockedNormal2 before projecting against static supports so tangential
				// friction cannot falsely lift a body that is net-pressed into its floor support.
				appliedDeltaJnOut = appliedDeltaJn;
				if (root2.physical) {
					transBlockedTemp.set(
							blockedNormal1.x - appliedDeltaJn * unitOverlapVector.x - jtVec.x,
							blockedNormal1.y - appliedDeltaJn * unitOverlapVector.y - jtVec.y,
							blockedNormal1.z - appliedDeltaJn * unitOverlapVector.z - jtVec.z
					);
					computeFreeDirectionForBody(transBlockedTemp, object, null, originalRotation, combinedFree);
					applyMovementFreedom(transBlockedTemp, object, originalRotation);
					transBlockedTemp.subtract(combinedFree);
					remainingTransLoad.x += transBlockedTemp.x * mass1;
					remainingTransLoad.y += transBlockedTemp.y * mass1;
					remainingTransLoad.z += transBlockedTemp.z * mass1;
					selfTransmittedLoadRecorded = true;

					combinedImpulse.set(
							blockedNormal2.x + (jtVec.x + appliedDeltaJn * unitOverlapVector.x) * mass1,
							blockedNormal2.y + (jtVec.y + appliedDeltaJn * unitOverlapVector.y) * mass1,
							blockedNormal2.z + (jtVec.z + appliedDeltaJn * unitOverlapVector.z) * mass1
					);
					computeFreeDirectionForBody(combinedImpulse, root2, asm2, root2Rot, combinedFree);
					if (!combinedFree.isZero()) {
						obj2Velocity.x += combinedFree.x * invMass2;
						obj2Velocity.y += combinedFree.y * invMass2;
						obj2Velocity.z += combinedFree.z * invMass2;
						obj2VelModified = true;
					}
					transBlockedTemp.set(combinedImpulse);
					applyMovementFreedom(transBlockedTemp, root2, root2Rot);
					transBlockedTemp.subtract(combinedFree);
					addTransmittedLoadVector(root2, transBlockedTemp);
					transmittedLoadRecorded = true;

					if (jtVec.length() > 0.000001f || Math.abs(appliedDeltaJn) > 0.000001f) {
						tempPoint.set(
								jtVec.x + appliedDeltaJn * unitOverlapVector.x,
								jtVec.y + appliedDeltaJn * unitOverlapVector.y,
								jtVec.z + appliedDeltaJn * unitOverlapVector.z
						);
						tempCross2.set(r2).cross(tempPoint);
						applyBodyInverseInertia(tempCross2, root2, asm2, root2Rot, tempInvInertia2);
						if (!tempInvInertia2.isZero()) {
							float massRatio2 = mass1 * invMass2;
							obj2AngularVelocity.x += massRatio2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += massRatio2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += massRatio2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
							obj2VelModified = true;
						}
					}
					if (obj2VelModified) {
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
					}
				}
			}

			// Apply rolling resistance after slip/ZMP solver for curved rolling surfaces
			float jnAfterSlip = Math.max(0.0f, jnTotal + appliedDeltaJnOut);
			if (jnAfterSlip > 0.0f) {
				float wRollSpeed = computeRollingDirection(deltaTime);
				if (wRollSpeed > 1e-6f) {
					rollLocalNormal.set(unitOverlapVector);
					originalRotation.antirotateVector(rollLocalNormal);
					rollLocalDir.set(uRollVel);
					originalRotation.antirotateVector(rollLocalDir);
					float scale1 = object.getRollingResistanceScale(rollLocalNormal, rollLocalDir);

					rollLocalNormal.set(unitOverlapVector).negate();
					rotation2.antirotateVector(rollLocalNormal);
					rollLocalDir.set(uRollVel);
					rotation2.antirotateVector(rollLocalDir);
					float scale2 = object2.getRollingResistanceScale(rollLocalNormal, rollLocalDir);

					float rollScale = root2.physical ? Math.max(scale1, scale2) : scale1;
					if (rollScale > 0.0f) {
						float r1Norm = Math.abs(rAnchor.dot(unitOverlapVector));
						float r2Norm = Math.abs(r2.dot(unitOverlapVector));
						float rRoll = (scale1 > 0.0f && root2.physical && scale2 > 0.0f)
								? Math.min(r1Norm, r2Norm)
								: (scale1 > 0.0f ? r1Norm : r2Norm);
						if (applyRollingResistance(object, null, originalRotation, root2, asm2, root2Rot,
								mass1, invMass2, kineticFriction, staticFriction, jnAfterSlip,
								preSlipSpeed, wRollSpeed, rollScale, rRoll, deltaTime)) {
							obj2VelModified = true;
						}
					}
				}
			}
		}

		if (root2.physical) {
			if (!selfTransmittedLoadRecorded && !blockedNormal1.isZero()) {
				remainingTransLoad.x += blockedNormal1.x * mass1;
				remainingTransLoad.y += blockedNormal1.y * mass1;
				remainingTransLoad.z += blockedNormal1.z * mass1;
			}
			if (!transmittedLoadRecorded && !blockedNormal2.isZero()) {
				addTransmittedLoadVector(root2, blockedNormal2);
			}
		} else if (!inStaticPostPass && kineticFriction > 0.0f && jnTotal > 0.0f) {
			float jnFinal = jnTotal + appliedDeltaJnOut;
			float usedJt = appliedSlipAndNormal ? jtVec.length() : 0.0f;
			float remJn = Math.max(0.0f, jnFinal - usedJt / Math.max(activeFrictionOut, 1e-6f));
			if (remJn > 0.000001f) {
				addStaticRemainingLoad(object, unitOverlapVector, remJn * mass1);
			}
		}

		// If friction/slip path did not run, still apply off-center resting normal torque (e.g. tilted box on a frictionless floor)
		if (!pitchRollLocked && !appliedSlipAndNormal && jnForce > 0.0f && (Math.abs(s1Zero) > 0.0001f || Math.abs(s2Zero) > 0.0001f)) {
			rNormalOffset.set(
					t1.x * s1Zero + t2.x * s2Zero,
					t1.y * s1Zero + t2.y * s2Zero,
					t1.z * s1Zero + t2.z * s2Zero
			);
			tempCross.set(rNormalOffset).cross(unitOverlapVector);
			applyInverseInertia(tempCross, object, originalRotation, tempInvInertia);
			float rotTerm = tempCross.dot(tempInvInertia);
			float jnCorner = jnForce / (1.0f + rotTerm);
			tempAngDelta.set(tempInvInertia).scale(-jnCorner);
			if (allowSettleClamp) {
				float beforeX = tempAngDelta.x;
				float beforeY = tempAngDelta.y;
				float beforeZ = tempAngDelta.z;
				clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
				if (tempAngDelta.x != beforeX || tempAngDelta.y != beforeY || tempAngDelta.z != beforeZ) {
					spinVel.set(tempAngDelta.x - beforeX, tempAngDelta.y - beforeY, tempAngDelta.z - beforeZ).cross(rNormalOffset);
					jnCorner = Math.max(0.0f, Math.min(jnForce, jnCorner + spinVel.dot(unitOverlapVector)));
				}
			}
			float deltaJn = jnCorner - jnForce;
			velocity.x -= deltaJn * unitOverlapVector.x;
			velocity.y -= deltaJn * unitOverlapVector.y;
			velocity.z -= deltaJn * unitOverlapVector.z;
			angularVelocity.x += tempAngDelta.x * FastMath.TODEGREES;
			angularVelocity.y += tempAngDelta.y * FastMath.TODEGREES;
			angularVelocity.z += tempAngDelta.z * FastMath.TODEGREES;
		}

		// Snap sub-noise angular velocity dust to exact zero so WWQuaternion.prespin lookup quantization
		// cannot introduce phantom rotational drift on resting objects.
		if (totalTorque.isZero() && angularVelocity.length() < 0.01f) {
			angularVelocity.zero();
		}

		if (obj2VelModified) {
			applyRotationFreedom(obj2AngularVelocity, root2, root2Rot);
			if (b2 != null) {
				if (!root2.freedomMoveX || !root2.freedomMoveY || !root2.freedomMoveZ) {
					if (hasComOffset2) {
						w2Rad.set(obj2AngularVelocity).scale(invDeg);
						tempCross2.set(w2Rad).cross(comOffset2);
						obj2Velocity.subtract(tempCross2);
						applyMovementFreedom(obj2Velocity, root2, root2Rot);
						obj2Velocity.add(tempCross2);
					} else {
						applyMovementFreedom(obj2Velocity, root2, root2Rot);
					}
				}
				obj2Velocity.copyInto(b2.vel);
				obj2AngularVelocity.copyInto(b2.angVel);
				markDirtyStaticSupportRoot(root2, asm2);
			} else {
				if (hasComOffset2) {
					w2Rad.set(obj2AngularVelocity).scale(invDeg);
					tempCross2.set(w2Rad).cross(comOffset2);
					obj2Velocity.subtract(tempCross2);
				}
				applyMovementFreedom(obj2Velocity, root2, root2Rot);
				setObjectOrientationFromAbsolute(root2, root2Pos, root2Rot, obj2Velocity, obj2AngularVelocity, worldTime, asm2);
				markDirtyStaticSupportRoot(root2, asm2);
			}
		}
	}

	// =========================================================================
	// Glued Parent-Child Compound Rigid Body Assembly Support
	// =========================================================================

	/**
	 * Returns the highest physical ancestor to which {@code object} is rigidly glued.
	 * A child is glued to a physical ancestor if it is connected by an unbroken chain of
	 * {@code isGluedToParent() == true} links to a non-deleted physical ancestor.
	 * Non-physical solid, non-phantom children glued to a physical parent (such as humanoid
	 * avatar limbs) are included in the parent's compound rigid body so they collide and
	 * exchange forces as part of the physical assembly rather than acting as immovable static walls.
	 *
	 * @param object world object whose glued root ancestor is sought
	 * @return the highest physical glued ancestor, or {@code object} itself if standalone or invalid
	 */
	private WWObject getGluedRoot(WWObject object) {
		if (object == null || object.deleted) {
			return object;
		}
		if (!object.physical && (!object.solid || object.phantom)) {
			return object;
		}
		WWObject current = object;
		WWObject highestPhysical = object.physical ? object : null;
		WWObject[] objects = world.getObjects();
		int depth = 0;
		while (current.parentId != 0 && current.isGluedToParent() && depth < 64) {
			int pid = current.parentId;
			if (pid < 0 || pid >= objects.length) {
				break;
			}
			WWObject parent = objects[pid];
			if (parent == null || parent.deleted) {
				break;
			}
			if (parent.physical) {
				highestPhysical = parent;
			}
			current = parent;
			depth++;
		}
		return (highestPhysical != null) ? highestPhysical : object;
	}

	/**
	 * Discovers all active glued compound bodies (physical roots with at least one glued physical
	 * or solid non-phantom descendant) and computes their compound mass, center of mass, and 3x3
	 * inverse inertia tensor.
	 */
	private void buildGluedAssemblies() {
		assemblyPool.addAll(activeAssemblies);
		activeAssemblies.clear();

		WWObject[] objects = world.getObjects();
		int lastObjectIndex = world.lastObjectIndex;
		boolean foundGlued = false;
		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject obj = objects[i];
			if (obj != null && !obj.deleted && obj.parentId != 0 && obj.isGluedToParent()
					&& (obj.physical || (obj.solid && !obj.phantom))) {
				if (getGluedRoot(obj) != obj) {
					foundGlued = true;
					break;
				}
			}
		}
		hasGluedAssemblies = foundGlued;
		if (!foundGlued) {
			return;
		}

		if (objectToAssemblyIndex.length <= lastObjectIndex) {
			objectToAssemblyIndex = new int[Math.max(lastObjectIndex + 1, objects.length)];
		}
		for (int i = 0; i <= lastObjectIndex; i++) {
			objectToAssemblyIndex[i] = -1;
		}

		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject obj = objects[i];
			if (obj == null || obj.deleted || (!obj.physical && (!obj.solid || obj.phantom))) {
				continue;
			}
			WWObject root = getGluedRoot(obj);
			if (root != obj) {
				int rootIdx = root.getId();
				if (rootIdx < 0 || rootIdx >= objectToAssemblyIndex.length) {
					continue;
				}
				int asmIdx = objectToAssemblyIndex[rootIdx];
				GluedAssembly asm;
				if (asmIdx < 0) {
					asm = assemblyPool.isEmpty() ? new GluedAssembly() : assemblyPool.remove(assemblyPool.size() - 1);
					asm.reset(root);
					asmIdx = activeAssemblies.size();
					activeAssemblies.add(asm);
					objectToAssemblyIndex[rootIdx] = asmIdx;
				} else {
					asm = activeAssemblies.get(asmIdx);
				}
				int objIdx = obj.getId();
				if (objIdx >= 0 && objIdx < objectToAssemblyIndex.length && objectToAssemblyIndex[objIdx] < 0) {
					asm.members.add(obj);
					objectToAssemblyIndex[objIdx] = asmIdx;
				}
			}
		}

		for (int a = 0; a < activeAssemblies.size(); a++) {
			computeAssemblyMassProperties(activeAssemblies.get(a), objects);
		}
	}

	/**
	 * Returns the active {@link GluedAssembly} containing {@code object}, or {@code null} if
	 * {@code object} is standalone or no glued assemblies exist in the world.
	 *
	 * @param object world object to look up
	 * @return the owning {@link GluedAssembly}, or {@code null}
	 */
	private GluedAssembly getAssemblyFor(WWObject object) {
		if (!hasGluedAssemblies || object == null) {
			return null;
		}
		int id = object.getId();
		if (id < 0 || id >= objectToAssemblyIndex.length) {
			return null;
		}
		int asmIdx = objectToAssemblyIndex[id];
		return (asmIdx >= 0) ? activeAssemblies.get(asmIdx) : null;
	}

	/**
	 * Invalidates the cached world-space transform on every member of {@code asm} after the
	 * compound root moves or rotates.
	 *
	 * @param asm glued compound assembly
	 */
	private void invalidateAssemblyTransformCache(GluedAssembly asm) {
		int count = asm.members.size();
		for (int m = 0; m < count; m++) {
			asm.members.get(m).invalidateAbsoluteTransformCache();
		}
	}

	/**
	 * Computes each member's local transform relative to {@code asm.root}, the compound total mass,
	 * compound center of mass in {@code asm.root}'s local frame, and the 3x3 symmetric per-unit-mass
	 * inverse inertia tensor in {@code asm.root}'s local frame (via rotation + Parallel Axis Theorem,
	 * respecting {@code asm.root}'s rotational freedoms). Non-physical glued solid children act as
	 * massless rigid collider attachments so they do not alter mass, center of mass, or inertia; if
	 * total physical mass is negligible, falls back to {@code asm.root}'s unit inertia.
	 *
	 * @param asm     glued compound assembly to populate
	 * @param objects world object array used to walk intermediate parent links
	 */
	private void computeAssemblyMassProperties(GluedAssembly asm, WWObject[] objects) {
		WWObject root = asm.root;
		int count = asm.members.size();
		asm.ensureMemberBuffers(count);

		float totalMass = 0.0f;
		float comX = 0.0f;
		float comY = 0.0f;
		float comZ = 0.0f;

		for (int m = 0; m < count; m++) {
			WWObject member = asm.members.get(m);
			WWVector relPos = asm.relPositions.get(m);
			WWQuaternion relRot = asm.relRotations.get(m);
			WWVector mLocalCom = asm.memberLocalComs.get(m);
			member.getCenterOfMass(mLocalCom);

			if (member == root) {
				relPos.zero();
				relRot.set(1.0f, 0.0f, 0.0f, 0.0f);
			} else {
				member.getPosition(relPos);
				member.getRotation(relRot);
				WWObject cur = member;
				int depth = 0;
				while (cur.parentId != 0 && cur.parentId != root.getId() && depth < 64) {
					WWObject parent = objects[cur.parentId];
					if (parent == null) {
						break;
					}
					WWQuaternion pRot = parent.getRotation();
					pRot.rotateVector(relPos);
					relPos.add(parent.getPosition());
					relRot.prerotate(pRot);
					cur = parent;
					depth++;
				}
			}

			// Only physical members contribute mass, COM, and inertia; non-physical glued
			// solid children (e.g. avatar visual limbs) act as massless rigid collider attachments
			// so they never distort parent buoyancy, COM, or turning inertia.
			if (!member.physical) {
				continue;
			}
			float mass = member.getMass();
			if (mass > 0.0f) {
				compTempVecA.set(mLocalCom);
				relRot.rotateVector(compTempVecA);
				compTempVecA.add(relPos);
				totalMass += mass;
				comX += mass * compTempVecA.x;
				comY += mass * compTempVecA.y;
				comZ += mass * compTempVecA.z;
			}
		}

		asm.totalMass = totalMass;
		asm.hasAnyMass = totalMass > 0.0001f;
		if (asm.hasAnyMass) {
			float invTotal = 1.0f / totalMass;
			asm.compoundLocalCom.set(comX * invTotal, comY * invTotal, comZ * invTotal);
		} else {
			root.getCenterOfMass(asm.compoundLocalCom);
		}

		// Accumulate 3x3 symmetric inertia tensor about compoundLocalCom in root's local frame
		float ixx = 0.0f, iyy = 0.0f, izz = 0.0f;
		float ixy = 0.0f, ixz = 0.0f, iyz = 0.0f;

		if (asm.hasAnyMass) {
			for (int m = 0; m < count; m++) {
				WWObject member = asm.members.get(m);
				if (!member.physical) {
					continue;
				}
				float mass = member.getMass();
				if (mass <= 0.0f) {
					continue;
				}
				WWVector relPos = asm.relPositions.get(m);
				WWQuaternion relRot = asm.relRotations.get(m);
				WWVector mLocalCom = asm.memberLocalComs.get(m);

				// Member's own inertia rotated into root's local frame: Q * diag(Ix, Iy, Iz) * Q^T
				member.getMomentOfInertia(tempInertia);
				compE1.set(1.0f, 0.0f, 0.0f);
				compE2.set(0.0f, 1.0f, 0.0f);
				compE3.set(0.0f, 0.0f, 1.0f);
				relRot.rotateVector(compE1);
				relRot.rotateVector(compE2);
				relRot.rotateVector(compE3);

				float ix = tempInertia.x;
				float iy = tempInertia.y;
				float iz = tempInertia.z;
				ixx += ix * compE1.x * compE1.x + iy * compE2.x * compE2.x + iz * compE3.x * compE3.x;
				iyy += ix * compE1.y * compE1.y + iy * compE2.y * compE2.y + iz * compE3.y * compE3.y;
				izz += ix * compE1.z * compE1.z + iy * compE2.z * compE2.z + iz * compE3.z * compE3.z;
				ixy += ix * compE1.x * compE1.y + iy * compE2.x * compE2.y + iz * compE3.x * compE3.y;
				ixz += ix * compE1.x * compE1.z + iy * compE2.x * compE2.z + iz * compE3.x * compE3.z;
				iyz += ix * compE1.y * compE1.z + iy * compE2.y * compE2.z + iz * compE3.y * compE3.z;

				// Parallel Axis Theorem shift from member COM to compoundLocalCom
				compTempVecA.set(mLocalCom);
				relRot.rotateVector(compTempVecA);
				compTempVecA.add(relPos).subtract(asm.compoundLocalCom);
				float dx = compTempVecA.x;
				float dy = compTempVecA.y;
				float dz = compTempVecA.z;
				ixx += mass * (dy * dy + dz * dz);
				iyy += mass * (dx * dx + dz * dz);
				izz += mass * (dx * dx + dy * dy);
				ixy -= mass * dx * dy;
				ixz -= mass * dx * dz;
				iyz -= mass * dy * dz;
			}
			// Convert to per-unit-mass inertia tensor (K = I / totalMass)
			float invTotal = 1.0f / totalMass;
			ixx *= invTotal;
			iyy *= invTotal;
			izz *= invTotal;
			ixy *= invTotal;
			ixz *= invTotal;
			iyz *= invTotal;
		} else {
			root.getUnitMomentOfInertia(tempInertia);
			ixx = tempInertia.x;
			iyy = tempInertia.y;
			izz = tempInertia.z;
		}

		invertSymmetric3x3WithFreedoms(ixx, iyy, izz, ixy, ixz, iyz,
				root.freedomRotateX, root.freedomRotateY, root.freedomRotateZ,
				asm.invInertiaLocal);
	}

	/**
	 * Inverts a 3x3 symmetric per-unit-mass inertia tensor restricted to the free rotational axes
	 * ({@code fx}, {@code fy}, {@code fz}), falling back to diagonal reciprocals if a sub-block is
	 * nearly singular, and writes the 3x3 row-major result into {@code out}.
	 *
	 * @param ixx diagonal XX inertia component per unit mass
	 * @param iyy diagonal YY inertia component per unit mass
	 * @param izz diagonal ZZ inertia component per unit mass
	 * @param ixy off-diagonal XY product of inertia per unit mass
	 * @param ixz off-diagonal XZ product of inertia per unit mass
	 * @param iyz off-diagonal YZ product of inertia per unit mass
	 * @param fx  whether local X rotation is free
	 * @param fy  whether local Y rotation is free
	 * @param fz  whether local Z rotation is free
	 * @param out 9-element row-major array receiving the inverse inertia tensor
	 */
	private static void invertSymmetric3x3WithFreedoms(float ixx, float iyy, float izz,
	                                                   float ixy, float ixz, float iyz,
	                                                   boolean fx, boolean fy, boolean fz,
	                                                   float[] out) {
		Arrays.fill(out, 0.0f);
		if (!fx && !fy && !fz) {
			return;
		}
		float xx = Math.max(ixx, 0.0001f);
		float yy = Math.max(iyy, 0.0001f);
		float zz = Math.max(izz, 0.0001f);

		if (fx && fy && fz) {
			float c00 = yy * zz - iyz * iyz;
			float c01 = ixz * iyz - ixy * zz;
			float c02 = ixy * iyz - ixz * yy;
			float c11 = xx * zz - ixz * ixz;
			float c12 = ixy * ixz - xx * iyz;
			float c22 = xx * yy - ixy * ixy;
			float det = xx * c00 + ixy * c01 + ixz * c02;
			if (det > 1e-10f) {
				float invDet = 1.0f / det;
				out[0] = c00 * invDet; out[1] = c01 * invDet; out[2] = c02 * invDet;
				out[3] = c01 * invDet; out[4] = c11 * invDet; out[5] = c12 * invDet;
				out[6] = c02 * invDet; out[7] = c12 * invDet; out[8] = c22 * invDet;
			} else {
				out[0] = 1.0f / xx;
				out[4] = 1.0f / yy;
				out[8] = 1.0f / zz;
			}
		} else if (fx && fy) {
			float det = xx * yy - ixy * ixy;
			if (det > 1e-10f) {
				float invDet = 1.0f / det;
				out[0] = yy * invDet;
				out[1] = -ixy * invDet;
				out[3] = -ixy * invDet;
				out[4] = xx * invDet;
			} else {
				out[0] = 1.0f / xx;
				out[4] = 1.0f / yy;
			}
		} else if (fx && fz) {
			float det = xx * zz - ixz * ixz;
			if (det > 1e-10f) {
				float invDet = 1.0f / det;
				out[0] = zz * invDet;
				out[2] = -ixz * invDet;
				out[6] = -ixz * invDet;
				out[8] = xx * invDet;
			} else {
				out[0] = 1.0f / xx;
				out[8] = 1.0f / zz;
			}
		} else if (fy && fz) {
			float det = yy * zz - iyz * iyz;
			if (det > 1e-10f) {
				float invDet = 1.0f / det;
				out[4] = zz * invDet;
				out[5] = -iyz * invDet;
				out[7] = -iyz * invDet;
				out[8] = yy * invDet;
			} else {
				out[4] = 1.0f / yy;
				out[8] = 1.0f / zz;
			}
		} else if (fx) {
			out[0] = 1.0f / xx;
		} else if (fy) {
			out[4] = 1.0f / yy;
		} else {
			out[8] = 1.0f / zz;
		}
	}

	/**
	 * Applies the compound assembly's world-space inverse per-unit-mass inertia tensor to angular
	 * impulse {@code vec}, writing {@code I^-1 * vec} into {@code out}.
	 *
	 * @param vec     world-space angular impulse vector
	 * @param asm     compound assembly providing {@link GluedAssembly#invInertiaLocal}
	 * @param rootRot world orientation quaternion of {@code asm.root}
	 * @param out     destination vector receiving {@code I^-1 * vec}
	 */
	private void applyAssemblyInverseInertia(WWVector vec, GluedAssembly asm, WWQuaternion rootRot, WWVector out) {
		out.set(vec);
		if (out.isZero()) {
			return;
		}
		rootRot.antirotateVector(out);
		float x = out.x;
		float y = out.y;
		float z = out.z;
		float[] inv = asm.invInertiaLocal;
		out.x = inv[0] * x + inv[1] * y + inv[2] * z;
		out.y = inv[3] * x + inv[4] * y + inv[5] * z;
		out.z = inv[6] * x + inv[7] * y + inv[8] * z;
		rootRot.rotateVector(out);
	}

	/**
	 * Applies the world-space per-unit-mass inverse inertia tensor to angular impulse {@code vec}
	 * (writing {@code I^-1 * vec} into {@code out}), dispatching to {@link #applyAssemblyInverseInertia}
	 * for compound assemblies or {@link #applyInverseInertia} for standalone bodies.
	 *
	 * @param vec  world-space angular impulse vector
	 * @param body body root object
	 * @param asm  compound assembly, or {@code null} if standalone
	 * @param rot  world orientation quaternion of {@code body}
	 * @param out  destination vector for the resulting angular velocity delta (rad/s per unit mass)
	 */
	private void applyBodyInverseInertia(WWVector vec, WWObject body, GluedAssembly asm, WWQuaternion rot, WWVector out) {
		if (asm != null) {
			applyAssemblyInverseInertia(vec, asm, rot, out);
		} else {
			applyInverseInertia(vec, body, rot, out);
		}
	}

	/**
	 * Computes world origin position, world orientation, and world center of mass for member index
	 * {@code m} of {@code asm} given the compound root's world position and orientation.
	 *
	 * @param asm     glued compound assembly
	 * @param m       member index within {@code asm.members}
	 * @param rootPos world origin position of {@code asm.root}
	 * @param rootRot world orientation quaternion of {@code asm.root}
	 * @param outPos  destination vector for the member's world origin position
	 * @param outRot  destination quaternion for the member's world orientation
	 * @param outCom  destination vector for the member's world center of mass
	 */
	private void computeMemberWorldPose(GluedAssembly asm, int m, WWVector rootPos, WWQuaternion rootRot,
	                                    WWVector outPos, WWQuaternion outRot, WWVector outCom) {
		WWVector relPos = asm.relPositions.get(m);
		WWQuaternion relRot = asm.relRotations.get(m);
		WWVector mLocalCom = asm.memberLocalComs.get(m);

		if (m == 0) {
			rootPos.copyInto(outPos);
			rootRot.copyInto(outRot);
		} else {
			outPos.set(relPos);
			rootRot.rotateVector(outPos);
			outPos.add(rootPos);
			relRot.copyInto(outRot);
			outRot.prerotate(rootRot);
		}
		if (!mLocalCom.isZero()) {
			outCom.set(mLocalCom);
			outRot.rotateVector(outCom);
			outCom.add(outPos);
		} else {
			outPos.copyInto(outCom);
		}
	}

	/**
	 * Writes the world-space velocity of {@code obj} at {@code worldPoint} into {@code outVel}.
	 * Uses the active {@link BodyState} (COM velocity plus {@code omega x (worldPoint - com)}) when
	 * available in the global pipeline, otherwise derives rigid-body velocity from the glued root
	 * (or falls back to {@code obj.getVelocity(outVel)} for standalone non-pipeline objects).
	 *
	 * @param obj        target object
	 * @param worldPoint world-space point at which velocity is evaluated
	 * @param worldTime  simulation timestamp in milliseconds
	 * @param outVel     destination vector receiving the world-space velocity (m/s)
	 */
	private void getWorldVelocityAt(WWObject obj, WWVector worldPoint, long worldTime, WWVector outVel) {
		GluedAssembly asm = getAssemblyFor(obj);
		WWObject root = (asm != null) ? asm.root : obj;
		BodyState b = getBodyByObject(root);
		if (b != null) {
			b.vel.copyInto(outVel);
			if (!b.angVel.isZero()) {
				compTempVecB.set(worldPoint).subtract(b.com);
				compTempVecC.set(b.angVel).scale(1.0f / FastMath.TODEGREES);
				compTempVecC.cross(compTempVecB);
				outVel.add(compTempVecC);
			}
			return;
		}
		if (asm != null) {
			root.getVelocity(outVel);
			WWVector rootAngVel = root.getAngularVelocity();
			if (!rootAngVel.isZero()) {
				root.getAbsolutePosition(compTempVecA, worldTime);
				compTempVecB.set(worldPoint).subtract(compTempVecA);
				compTempVecC.set(rootAngVel).scale(1.0f / FastMath.TODEGREES);
				compTempVecC.cross(compTempVecB);
				outVel.add(compTempVecC);
			}
		} else {
			obj.getVelocity(outVel);
		}
	}

	/**
	 * Updates {@code obj}'s orientation from world-space {@code absPos} and {@code absRot}, converting
	 * back to parent-local coordinates if {@code obj.parentId != 0}, and invalidates cached
	 * absolute transforms on {@code asm} when non-null.
	 *
	 * @param obj       target object to update
	 * @param absPos    new world-space origin position
	 * @param absRot    new world-space orientation quaternion
	 * @param vel       new world-space linear velocity (m/s)
	 * @param angVel    new world-space angular velocity (deg/s)
	 * @param worldTime simulation timestamp in milliseconds
	 * @param asm       owning compound assembly whose member caches should be invalidated, or {@code null}
	 */
	private void setObjectOrientationFromAbsolute(WWObject obj, WWVector absPos, WWQuaternion absRot,
	                                              WWVector vel, WWVector angVel, long worldTime, GluedAssembly asm) {
		if (obj.parentId != 0) {
			WWObject[] objects = world.getObjects();
			WWObject parent = (obj.parentId >= 0 && obj.parentId < objects.length) ? objects[obj.parentId] : null;
			if (parent != null && !parent.deleted) {
				parent.getAbsolutePosition(parentAbsPos, worldTime);
				parent.getAbsoluteRotation(parentAbsRot, worldTime);
				localSavePos.set(absPos).subtract(parentAbsPos);
				parentAbsRot.antirotateVector(localSavePos);
				localSaveRot.set(parentAbsRot.w, -parentAbsRot.x, -parentAbsRot.y, -parentAbsRot.z);
				localSaveRot.rotate(absRot);
				obj.setOrientation(localSavePos, localSaveRot, vel, angVel, worldTime);
				if (asm != null) {
					invalidateAssemblyTransformCache(asm);
				}
				return;
			}
		}
		obj.setOrientation(absPos, absRot, vel, angVel, worldTime);
		if (asm != null) {
			invalidateAssemblyTransformCache(asm);
		}
	}

	/**
	 * Absorbs any externally set velocity or angular velocity on glued physical children into the
	 * compound root via conservation of linear and angular momentum (enforcing {@code asm.root}'s
	 * rotational and translational freedoms), then zeroes the children's local velocities so they
	 * remain rigidly attached to their parent.
	 *
	 * @param asm       glued compound assembly
	 * @param worldTime simulation timestamp in milliseconds
	 */
	private void absorbGluedChildrenVelocity(GluedAssembly asm, long worldTime) {
		int count = asm.members.size();
		boolean anyChildVel = false;
		for (int m = 1; m < count; m++) {
			WWObject child = asm.members.get(m);
			if (child.physical && (!child.getVelocity().isZero() || !child.getAngularVelocity().isZero())) {
				anyChildVel = true;
				break;
			}
		}
		if (!anyChildVel) {
			return;
		}

		WWObject root = asm.root;
		root.getAbsolutePosition(compTempVecA, worldTime);
		root.getAbsoluteRotation(memberRot, worldTime);
		WWVector rootVel = root.getVelocity();
		WWVector rootAngVel = root.getAngularVelocity();

		// Convert root origin velocity to compound COM velocity
		boolean hasCom = !asm.compoundLocalCom.isZero();
		if (hasCom) {
			comOffset1.set(asm.compoundLocalCom);
			memberRot.rotateVector(comOffset1);
			com1.set(compTempVecA).add(comOffset1);
			w1Rad.set(rootAngVel).scale(1.0f / FastMath.TODEGREES);
			tempCross.set(w1Rad).cross(comOffset1);
			memVel.set(rootVel).add(tempCross);
		} else {
			comOffset1.zero();
			com1.set(compTempVecA);
			memVel.set(rootVel);
		}

		for (int m = 1; m < count; m++) {
			WWObject child = asm.members.get(m);
			if (!child.physical) {
				continue;
			}
			WWVector cv = child.getVelocity();
			WWVector cw = child.getAngularVelocity();
			if (cv.isZero() && cw.isZero()) {
				continue;
			}
			float cMass = child.getMass();
			float weight = (asm.hasAnyMass && cMass > 0.0001f) ? (cMass / asm.totalMass) : 1.0f;
			computeMemberWorldPose(asm, m, compTempVecA, memberRot, memberPos, localSaveRot, memberCom);

			if (!cv.isZero()) {
				compTempVecB.set(cv).scale(weight);
				memVel.add(compTempVecB);
				compTempVecC.set(memberCom).subtract(com1);
				tempCross.set(compTempVecC).cross(compTempVecB);
				if (!tempCross.isZero()) {
					applyAssemblyInverseInertia(tempCross, asm, memberRot, tempAngDelta);
					rootAngVel.x += tempAngDelta.x * FastMath.TODEGREES;
					rootAngVel.y += tempAngDelta.y * FastMath.TODEGREES;
					rootAngVel.z += tempAngDelta.z * FastMath.TODEGREES;
				}
				cv.zero();
			}
			if (!cw.isZero()) {
				if (asm.hasAnyMass && cMass > 0.0001f) {
					compTempVecB.set(cw);
					localSaveRot.antirotateVector(compTempVecB);
					child.getMomentOfInertia(tempInertia);
					compTempVecB.x *= tempInertia.x;
					compTempVecB.y *= tempInertia.y;
					compTempVecB.z *= tempInertia.z;
					localSaveRot.rotateVector(compTempVecB);
					compTempVecB.scale(1.0f / asm.totalMass);
					applyAssemblyInverseInertia(compTempVecB, asm, memberRot, tempAngDelta);
					rootAngVel.add(tempAngDelta);
				} else {
					rootAngVel.add(cw);
				}
				cw.zero();
			}
		}

		applyRotationFreedom(rootAngVel, root, memberRot);
		if (hasCom) {
			w1Rad.set(rootAngVel).scale(1.0f / FastMath.TODEGREES);
			tempCross.set(w1Rad).cross(comOffset1);
			memVel.subtract(tempCross);
		}
		applyMovementFreedom(memVel, root, memberRot);
		memVel.copyInto(rootVel);
	}

	/**
	 * Ensures the scratch PGS vertex and convex-hull arrays ({@link #pgsS1}, {@link #pgsS2},
	 * {@link #pgsTarget}, {@link #pgsAcc}, {@link #hullX}, {@link #hullY}) can hold at least
	 * {@code needed} contact vertices.
	 *
	 * @param needed minimum required vertex capacity
	 */
	private void ensurePgsCapacity(int needed) {
		if (pgsS1.length >= needed) {
			return;
		}
		int cap = pgsS1.length;
		while (cap < needed) {
			cap *= 2;
		}
		float[] newS1 = new float[cap];
		float[] newS2 = new float[cap];
		System.arraycopy(pgsS1, 0, newS1, 0, pgsS1.length);
		System.arraycopy(pgsS2, 0, newS2, 0, pgsS2.length);
		pgsS1 = newS1;
		pgsS2 = newS2;
		pgsTarget = new float[cap];
		pgsAcc = new float[cap];
		hullX = new float[cap];
		hullY = new float[cap];
	}

	/**
	 * Acquires a {@link MemberContact} instance from {@link #contactPool}, allocating a new one if empty.
	 *
	 * @return a {@link MemberContact} instance
	 */
	private MemberContact obtainMemberContact() {
		return contactPool.isEmpty() ? new MemberContact() : contactPool.remove(contactPool.size() - 1);
	}

	/**
	 * Returns all active {@link MemberContact} entries in {@link #memberContacts} back to
	 * {@link #contactPool} and clears {@link #memberContacts}.
	 */
	private void recycleMemberContacts() {
		contactPool.addAll(memberContacts);
		memberContacts.clear();
	}

	/**
	 * Finds the point inside the 2D convex hull of {@code (pgsS1[0..numPts-1], pgsS2[0..numPts-1])}
	 * (built via Jarvis march) closest to the origin {@code (0, 0)}, writing {@code (s1Zero, s2Zero)}
	 * into {@code out[0..1]}.
	 *
	 * @param numPts number of active vertices in {@link #pgsS1} and {@link #pgsS2}
	 * @param out    2-element array receiving {@code [s1Zero, s2Zero]}
	 */
	private void closestPointOnConvexHullToOrigin(int numPts, float[] out) {
		if (numPts <= 0) {
			out[0] = 0.0f;
			out[1] = 0.0f;
			return;
		}
		if (numPts == 1) {
			out[0] = pgsS1[0];
			out[1] = pgsS2[0];
			return;
		}
		if (numPts == 2) {
			closestPointOnSegmentToOrigin(pgsS1[0], pgsS2[0], pgsS1[1], pgsS2[1], out);
			return;
		}

		// Jarvis march (gift wrapping) for 2D convex hull in CCW order
		int leftmost = 0;
		for (int i = 1; i < numPts; i++) {
			if (pgsS1[i] < pgsS1[leftmost] - 1e-6f
					|| (Math.abs(pgsS1[i] - pgsS1[leftmost]) <= 1e-6f && pgsS2[i] < pgsS2[leftmost])) {
				leftmost = i;
			}
		}

		int hullCount = 0;
		int p = leftmost;
		do {
			hullX[hullCount] = pgsS1[p];
			hullY[hullCount] = pgsS2[p];
			hullCount++;
			int q = (p + 1) % numPts;
			for (int r = 0; r < numPts; r++) {
				if (r == p || r == q) {
					continue;
				}
				float cross = (pgsS1[q] - pgsS1[p]) * (pgsS2[r] - pgsS2[p])
						- (pgsS2[q] - pgsS2[p]) * (pgsS1[r] - pgsS1[p]);
				if (cross < -1e-6f) {
					q = r;
				} else if (Math.abs(cross) <= 1e-6f) {
					float dq = (pgsS1[q] - pgsS1[p]) * (pgsS1[q] - pgsS1[p]) + (pgsS2[q] - pgsS2[p]) * (pgsS2[q] - pgsS2[p]);
					float dr = (pgsS1[r] - pgsS1[p]) * (pgsS1[r] - pgsS1[p]) + (pgsS2[r] - pgsS2[p]) * (pgsS2[r] - pgsS2[p]);
					if (dr > dq) {
						q = r;
					}
				}
			}
			p = q;
		} while (p != leftmost && hullCount < numPts);

		if (hullCount == 1) {
			out[0] = hullX[0];
			out[1] = hullY[0];
			return;
		}
		if (hullCount == 2) {
			closestPointOnSegmentToOrigin(hullX[0], hullY[0], hullX[1], hullY[1], out);
			return;
		}

		// Check if (0, 0) lies inside or on the boundary of the CCW convex hull
		boolean inside = true;
		for (int e = 0; e < hullCount; e++) {
			int next = (e + 1) % hullCount;
			float cross = hullX[e] * hullY[next] - hullY[e] * hullX[next];
			if (cross < -1e-5f) {
				inside = false;
				break;
			}
		}
		if (inside) {
			out[0] = 0.0f;
			out[1] = 0.0f;
			return;
		}

		// Outside hull: find closest point to (0, 0) over all hull edges
		float bestDistSq = Float.MAX_VALUE;
		float bestX = hullX[0];
		float bestY = hullY[0];
		for (int e = 0; e < hullCount; e++) {
			int next = (e + 1) % hullCount;
			closestPointOnSegmentToOrigin(hullX[e], hullY[e], hullX[next], hullY[next], out);
			float dSq = out[0] * out[0] + out[1] * out[1];
			if (dSq < bestDistSq) {
				bestDistSq = dSq;
				bestX = out[0];
				bestY = out[1];
			}
		}
		out[0] = bestX;
		out[1] = bestY;
	}

	/**
	 * Computes the closest point to the 2D origin {@code (0, 0)} on the line segment connecting
	 * {@code (ax, ay)} and {@code (bx, by)}, writing the coordinates into {@code out[0..1]}.
	 *
	 * @param ax  segment start X
	 * @param ay  segment start Y
	 * @param bx  segment end X
	 * @param by  segment end Y
	 * @param out 2-element array receiving {@code [x, y]}
	 */
	private static void closestPointOnSegmentToOrigin(float ax, float ay, float bx, float by, float[] out) {
		float dx = bx - ax;
		float dy = by - ay;
		float lenSq = dx * dx + dy * dy;
		float t = (lenSq > 1e-10f) ? Math.max(0.0f, Math.min(1.0f, -(ax * dx + ay * dy) / lenSq)) : 0.0f;
		out[0] = ax + t * dx;
		out[1] = ay + t * dy;
	}

	/**
	 * Measures the flat support patch of one contacting member {@code mc} intersected with
	 * {@code mc.object2}, expressed as {@code [s1Min, s1Max, s2Min, s2Max]} relative to
	 * {@link #originalCom1} along {@code (t1, t2)}. Also writes {@code mc.member}'s outward face
	 * normal into {@link #memberFaceNormal} and returns its dot product with {@link #unitOverlapVector}.
	 *
	 * @param mc        member contact to measure
	 * @param worldTime simulation timestamp in milliseconds
	 * @param outBounds 4-element array receiving {@code [mS1Min, mS1Max, mS2Min, mS2Max]}
	 * @return dot product between {@link #memberFaceNormal} and {@link #unitOverlapVector}
	 */
	private float measureMemberSupportPatch(MemberContact mc, long worldTime, float[] outBounds) {
		WWObject member = mc.member;
		WWObject object2 = mc.object2;
		WWVector mPos = mc.memberPos;
		WWQuaternion mRot = mc.memberRot;
		WWVector mCom = mc.memberCom;
		WWVector o2OrigPos = mc.originalPosition2;
		WWQuaternion o2Rot = mc.rotation2;
		WWVector ovPt = mc.overlapPoint;
		float overlapLen = mc.overlapVector.length();

		object2.getCenterOfMass(localCom2);
		if (!localCom2.isZero()) {
			compTempVecA.set(localCom2);
			o2Rot.rotateVector(compTempVecA);
			originalCom2.set(o2OrigPos).add(compTempVecA);
		} else {
			originalCom2.set(o2OrigPos);
		}

		// Vector from member's own COM to overlapPoint
		compTempVecB.set(ovPt).subtract(mCom);
		float dOvMem = compTempVecB.dot(unitOverlapVector);
		float dRay = mc.cachedRayDepth;
		float maxDistMem = member.extent * 1.05f + mPos.distanceFrom(mCom);
		if (dRay < 0.0f) {
			dRay = findSurfaceDistance(member, mPos, mCom, mRot, worldTime, unitOverlapVector, maxDistMem);
		}
		float dMaxMem = Math.max(dOvMem, Math.max(dRay, 0.0f));
		float dSurfaceMem = dOvMem - overlapLen;

		// Outward surface normal on member along member's center ray (or near ovPt if hollow/torus)
		float faceNormalDot;
		if (dRay > 0.0f) {
			float normalEps = Math.max(0.0015f, 0.002f * dRay);
			probePoint.set(
					mCom.x + unitOverlapVector.x * Math.max(0.0f, dRay - normalEps),
					mCom.y + unitOverlapVector.y * Math.max(0.0f, dRay - normalEps),
					mCom.z + unitOverlapVector.z * Math.max(0.0f, dRay - normalEps)
			);
			member.getPenetration(probePoint, mPos, mRot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				memberFaceNormal.set(probePen).normalize().negate();
			} else {
				memberFaceNormal.set(unitOverlapVector);
			}
			faceNormalDot = memberFaceNormal.dot(unitOverlapVector);
		} else {
			float refDepth = Math.max(dOvMem, 0.1f);
			float normalEps = Math.max(0.0015f, Math.min(0.005f, 0.004f * refDepth));
			float latX = compTempVecB.x - dOvMem * unitOverlapVector.x;
			float latY = compTempVecB.y - dOvMem * unitOverlapVector.y;
			float latZ = compTempVecB.z - dOvMem * unitOverlapVector.z;
			float[] fracs = {0.0f, 0.005f, 0.02f, -0.005f};
			float bestDot = -2.0f;
			boolean foundFace = false;
			for (int s = 0; s < 2 && !foundFace; s++) {
				float eps = normalEps * (s == 0 ? 1.0f : 2.5f);
				for (int f = 0; f < fracs.length; f++) {
					float frac = fracs[f];
					probePoint.set(
							ovPt.x - latX * frac - unitOverlapVector.x * eps,
							ovPt.y - latY * frac - unitOverlapVector.y * eps,
							ovPt.z - latZ * frac - unitOverlapVector.z * eps
					);
					member.getPenetration(probePoint, mPos, mRot, worldTime, probeTemp, probePen);
					if (!probePen.isZero()) {
						faceSampleBest.set(probePen).normalize().negate();
						float dot = faceSampleBest.dot(unitOverlapVector);
						if (!foundFace || dot > bestDot) {
							bestDot = dot;
							memberFaceNormal.set(faceSampleBest);
							foundFace = true;
						}
						if (dot >= 0.95f) {
							break;
						}
					}
				}
			}
			if (foundFace) {
				faceNormalDot = bestDot;
			} else {
				memberFaceNormal.set(unitOverlapVector);
				faceNormalDot = 0.0f;
			}
		}

		// Offset of member's own COM from compound originalCom1 along (t1, t2)
		compTempVecC.set(mCom).subtract(originalCom1);
		float s1Mem = compTempVecC.dot(t1);
		float s2Mem = compTempVecC.dot(t2);

		// Check if member's center ray is at contact depth and hits object2
		boolean centerRayNearContact;
		float centerCheckDepth;
		if (dRay > 0.0f) {
			centerRayNearContact = dRay >= dMaxMem - 0.015f * Math.max(dMaxMem, 0.01f) || dRay >= dSurfaceMem;
			centerCheckDepth = Math.max(dOvMem, dRay);
		} else {
			float dFace = compTempVecB.dot(memberFaceNormal);
			float dCenterAlongN = (faceNormalDot > 0.5f && dFace > 0.0f) ? (dFace / faceNormalDot) : -1.0f;
			centerRayNearContact = dCenterAlongN > 0.0f && (dCenterAlongN >= dMaxMem - 0.015f * Math.max(dMaxMem, 0.01f) || dCenterAlongN >= dSurfaceMem);
			centerCheckDepth = (dCenterAlongN > 0.0f) ? Math.max(dOvMem, dCenterAlongN) : dOvMem;
		}
		boolean centerRayHitsObj2 = false;
		if (centerRayNearContact) {
			float skin2 = mc.restingContact
					? Math.min(0.005f, 0.02f * member.extent)
					: Math.min(0.002f, 0.01f * Math.max(dMaxMem, 0.01f));
			probePoint.set(
					mCom.x + unitOverlapVector.x * centerCheckDepth,
					mCom.y + unitOverlapVector.y * centerCheckDepth,
					mCom.z + unitOverlapVector.z * centerCheckDepth
			);
			object2.getPenetration(probePoint, o2OrigPos, o2Rot, worldTime, probeTemp, probePen);
			if (!probePen.isZero()) {
				centerRayHitsObj2 = true;
			} else {
				probePoint.set(
						mCom.x + unitOverlapVector.x * (centerCheckDepth + skin2),
						mCom.y + unitOverlapVector.y * (centerCheckDepth + skin2),
						mCom.z + unitOverlapVector.z * (centerCheckDepth + skin2)
				);
				object2.getPenetration(probePoint, o2OrigPos, o2Rot, worldTime, probeTemp, probePen);
				if (!probePen.isZero()) {
					centerRayHitsObj2 = true;
				}
			}
		}

		float mS1Min = 0.0f;
		float mS1Max = 0.0f;
		float mS2Min = 0.0f;
		float mS2Max = 0.0f;
		boolean enteredCentered = false;

		if (centerRayNearContact && faceNormalDot > 0.99f) {
			float faceDepth;
			if (dRay > 0.0f) {
				faceDepth = (faceNormalDot > 0.9999f)
						? dRay
						: findSurfaceDistance(member, mPos, mCom, mRot, worldTime, memberFaceNormal, maxDistMem);
				if (faceDepth <= 0.0f) {
					faceDepth = dRay;
				}
			} else {
				faceDepth = compTempVecB.dot(memberFaceNormal);
			}
			buildTangentBasis(memberFaceNormal, t1, faceT1, faceT2);
			float maxTan = member.extent + mPos.distanceFrom(mCom);
			float s1Pos, s1Neg, s2Pos, s2Neg;
			if (dRay > 0.0f) {
				s1Pos = measureFlatSupportExtent(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT1, maxTan);
				faceT1.negate();
				s1Neg = measureFlatSupportExtent(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT1, maxTan);
				s2Pos = measureFlatSupportExtent(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT2, maxTan);
				faceT2.negate();
				s2Neg = measureFlatSupportExtent(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT2, maxTan);
			} else {
				s1Pos = measureFlatSupportExtentHollow(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT1, maxTan);
				faceT1.negate();
				s1Neg = measureFlatSupportExtentHollow(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT1, maxTan);
				s2Pos = measureFlatSupportExtentHollow(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT2, maxTan);
				faceT2.negate();
				s2Neg = measureFlatSupportExtentHollow(member, mPos, mCom, mRot, worldTime, memberFaceNormal, faceDepth, faceT2, maxTan);
			}

			obj2Anchor.set(
					mCom.x + unitOverlapVector.x * centerCheckDepth,
					mCom.y + unitOverlapVector.y * centerCheckDepth,
					mCom.z + unitOverlapVector.z * centerCheckDepth
			);
			if (centerRayHitsObj2) {
				float o2S1Pos = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, t1, s1Pos);
				faceT1.set(t1).negate();
				float o2S1Neg = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, faceT1, s1Neg);
				float o2S2Pos = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, t2, s2Pos);
				faceT2.set(t2).negate();
				float o2S2Neg = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, faceT2, s2Neg);

				mS1Min = s1Mem - Math.min(s1Neg, o2S1Neg);
				mS1Max = s1Mem + Math.min(s1Pos, o2S1Pos);
				mS2Min = s2Mem - Math.min(s2Neg, o2S2Neg);
				mS2Max = s2Mem + Math.min(s2Pos, o2S2Pos);
				if (dRay > 0.0f || (mS1Max - mS1Min > 0.002f && mS2Max - mS2Min > 0.002f)) {
					enteredCentered = true;
				}
			} else if (s1Pos > 0.001f && s1Neg > 0.001f && s2Pos > 0.001f && s2Neg > 0.001f) {
				float o2S1Pos = measureObject2FlatSupportExtentHollow(object2, o2OrigPos, o2Rot, worldTime, obj2Anchor, ovPt, unitOverlapVector, dMaxMem, overlapLen, mc.restingContact, t1, s1Pos);
				faceT1.set(t1).negate();
				float o2S1Neg = measureObject2FlatSupportExtentHollow(object2, o2OrigPos, o2Rot, worldTime, obj2Anchor, ovPt, unitOverlapVector, dMaxMem, overlapLen, mc.restingContact, faceT1, s1Neg);
				float o2S2Pos = measureObject2FlatSupportExtentHollow(object2, o2OrigPos, o2Rot, worldTime, obj2Anchor, ovPt, unitOverlapVector, dMaxMem, overlapLen, mc.restingContact, t2, s2Pos);
				faceT2.set(t2).negate();
				float o2S2Neg = measureObject2FlatSupportExtentHollow(object2, o2OrigPos, o2Rot, worldTime, obj2Anchor, ovPt, unitOverlapVector, dMaxMem, overlapLen, mc.restingContact, faceT2, s2Neg);
				if (o2S1Pos > 0.001f && o2S1Neg > 0.001f && o2S2Pos > 0.001f && o2S2Neg > 0.001f
						&& confirmSimultaneousSupport(member, object2, mPos, mRot, mCom, o2OrigPos, o2Rot, worldTime, memberFaceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMaxMem, t1, Math.min(s1Pos, o2S1Pos))
						&& confirmSimultaneousSupport(member, object2, mPos, mRot, mCom, o2OrigPos, o2Rot, worldTime, memberFaceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMaxMem, faceT1.set(t1).negate(), Math.min(s1Neg, o2S1Neg))
						&& confirmSimultaneousSupport(member, object2, mPos, mRot, mCom, o2OrigPos, o2Rot, worldTime, memberFaceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMaxMem, t2, Math.min(s2Pos, o2S2Pos))
						&& confirmSimultaneousSupport(member, object2, mPos, mRot, mCom, o2OrigPos, o2Rot, worldTime, memberFaceNormal, faceDepth, obj2Anchor, unitOverlapVector, dMaxMem, faceT2.set(t2).negate(), Math.min(s2Neg, o2S2Neg))) {
					mS1Min = s1Mem - Math.min(s1Neg, o2S1Neg);
					mS1Max = s1Mem + Math.min(s1Pos, o2S1Pos);
					mS2Min = s2Mem - Math.min(s2Neg, o2S2Neg);
					mS2Max = s2Mem + Math.min(s2Pos, o2S2Pos);
					enteredCentered = true;
				}
			}
		}

		if (!enteredCentered) {
			r1.set(ovPt).subtract(originalCom1);
			float s1Ov = r1.dot(t1);
			float s2Ov = r1.dot(t2);
			float maxProbe = (member.extent + mPos.distanceFrom(mCom)) * 2.0f;
			float e1Pos = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, ovPt, unitOverlapVector, dMaxMem, t1, maxProbe, true);
			faceT1.set(t1).negate();
			float e1Neg = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, ovPt, unitOverlapVector, dMaxMem, faceT1, maxProbe, true);
			float e2Pos = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, ovPt, unitOverlapVector, dMaxMem, t2, maxProbe, true);
			faceT2.set(t2).negate();
			float e2Neg = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, ovPt, unitOverlapVector, dMaxMem, faceT2, maxProbe, true);

			float o2E1Pos = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, ovPt, unitOverlapVector, dMaxMem, overlapLen, t1, e1Pos);
			faceT1.set(t1).negate();
			float o2E1Neg = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, ovPt, unitOverlapVector, dMaxMem, overlapLen, faceT1, e1Neg);
			float o2E2Pos = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, ovPt, unitOverlapVector, dMaxMem, overlapLen, t2, e2Pos);
			faceT2.set(t2).negate();
			float o2E2Neg = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, ovPt, unitOverlapVector, dMaxMem, overlapLen, faceT2, e2Neg);

			mS1Min = s1Ov - Math.min(e1Neg, o2E1Neg);
			mS1Max = s1Ov + Math.min(e1Pos, o2E1Pos);
			mS2Min = s2Ov - Math.min(e2Neg, o2E2Neg);
			mS2Max = s2Ov + Math.min(e2Pos, o2E2Pos);

			float s1Mid = 0.5f * (mS1Min + mS1Max);
			float s2Mid = 0.5f * (mS2Min + mS2Max);
			float ds1 = s1Mid - s1Ov;
			float ds2 = s2Mid - s2Ov;
			if (Math.abs(ds1) > 0.01f || Math.abs(ds2) > 0.01f) {
				obj2Anchor.set(
						ovPt.x + t1.x * ds1 + t2.x * ds2,
						ovPt.y + t1.y * ds1 + t2.y * ds2,
						ovPt.z + t1.z * ds1 + t2.z * ds2
				);
				float m1Pos = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, t1, maxProbe, true);
				faceT1.set(t1).negate();
				float m1Neg = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, faceT1, maxProbe, true);
				float m2Pos = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, t2, maxProbe, true);
				faceT2.set(t2).negate();
				float m2Neg = measureFlatSupportExtentFromPoint(member, mPos, mCom, mRot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, faceT2, maxProbe, true);

				float mo21Pos = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, t1, m1Pos);
				faceT1.set(t1).negate();
				float mo21Neg = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, faceT1, m1Neg);
				float mo22Pos = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, t2, m2Pos);
				faceT2.set(t2).negate();
				float mo22Neg = measureObject2FlatSupportExtentFromPoint(object2, o2OrigPos, originalCom2, o2Rot, worldTime, obj2Anchor, unitOverlapVector, dMaxMem, overlapLen, faceT2, m2Neg);

				mS1Min = Math.min(mS1Min, s1Mid - Math.min(m1Neg, mo21Neg));
				mS1Max = Math.max(mS1Max, s1Mid + Math.min(m1Pos, mo21Pos));
				mS2Min = Math.min(mS2Min, s2Mid - Math.min(m2Neg, mo22Neg));
				mS2Max = Math.max(mS2Max, s2Mid + Math.min(m2Pos, mo22Pos));
			}

			// Mirror contact check across member's own center-ray plane to avoid off-axis vertex tie-breaking twist
			if (overlapLen > 0.00005f) {
				float s1RelMem = s1Ov - s1Mem;
				float s2RelMem = s2Ov - s2Mem;
				float skinMirror = mc.restingContact ? Math.min(0.005f, 0.02f * member.extent) : 0.0f;
				float penThresh = mc.restingContact ? 0.00005f : 0.98f * overlapLen;
				if (Math.abs(s2RelMem) > 0.01f && (mS2Min - s2Mem > 0.001f || mS2Max - s2Mem < -0.001f)) {
					probePoint.set(
							ovPt.x - 2.0f * s2RelMem * t2.x + unitOverlapVector.x * skinMirror,
							ovPt.y - 2.0f * s2RelMem * t2.y + unitOverlapVector.y * skinMirror,
							ovPt.z - 2.0f * s2RelMem * t2.z + unitOverlapVector.z * skinMirror
					);
					object2.getPenetration(probePoint, o2OrigPos, o2Rot, worldTime, probeTemp, probePen);
					if (probePen.length() >= penThresh) {
						probePoint.set(
								ovPt.x - 2.0f * s2RelMem * t2.x - unitOverlapVector.x * 0.002f,
								ovPt.y - 2.0f * s2RelMem * t2.y - unitOverlapVector.y * 0.002f,
								ovPt.z - 2.0f * s2RelMem * t2.z - unitOverlapVector.z * 0.002f
						);
						member.getPenetration(probePoint, mPos, mRot, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							mS2Min = Math.min(mS2Min, s2Mem - s2RelMem);
							mS2Max = Math.max(mS2Max, s2Mem - s2RelMem);
						}
					}
				}
				if (Math.abs(s1RelMem) > 0.01f && (mS1Min - s1Mem > 0.001f || mS1Max - s1Mem < -0.001f)) {
					probePoint.set(
							ovPt.x - 2.0f * s1RelMem * t1.x + unitOverlapVector.x * skinMirror,
							ovPt.y - 2.0f * s1RelMem * t1.y + unitOverlapVector.y * skinMirror,
							ovPt.z - 2.0f * s1RelMem * t1.z + unitOverlapVector.z * skinMirror
					);
					object2.getPenetration(probePoint, o2OrigPos, o2Rot, worldTime, probeTemp, probePen);
					if (probePen.length() >= penThresh) {
						probePoint.set(
								ovPt.x - 2.0f * s1RelMem * t1.x - unitOverlapVector.x * 0.002f,
								ovPt.y - 2.0f * s1RelMem * t1.y - unitOverlapVector.y * 0.002f,
								ovPt.z - 2.0f * s1RelMem * t1.z - unitOverlapVector.z * 0.002f
						);
						member.getPenetration(probePoint, mPos, mRot, worldTime, probeTemp, probePen);
						if (!probePen.isZero()) {
							mS1Min = Math.min(mS1Min, s1Mem - s1RelMem);
							mS1Max = Math.max(mS1Max, s1Mem - s1RelMem);
						}
					}
				}
			}
		}

		outBounds[0] = mS1Min;
		outBounds[1] = mS1Max;
		outBounds[2] = mS2Min;
		outBounds[3] = mS2Max;
		return faceNormalDot;
	}

	/**
	 * Resolves a coplanar group of one or more member contacts on compound body {@code asm} as a single
	 * unified multi-point support manifold.
	 * <p>
	 * Aggregates member support patches into a 2D convex hull, finds the closest point on that hull
	 * to the compound center of mass projection as the reaction anchor, executes multi-point PGS
	 * normal impact/restitution using the compound 3x3 inverse inertia tensor, distributes sustained
	 * normal load with two-body action-reaction, and applies spin damping, coupled 2x2 pivot or
	 * convex-hull ZMP Coulomb friction, and rolling resistance.
	 *
	 * @param asm            glued compound assembly whose state is loaded in scratch fields
	 * @param group          coplanar member contacts belonging to this manifold
	 * @param worldTime      simulation timestamp in milliseconds
	 * @param deltaTime      step duration in seconds
	 * @param cachedManifold pre-measured Stage 2 manifold, or {@code null} during fallback passes
	 */
	private void resolveCompoundContactGroup(GluedAssembly asm, ArrayList<MemberContact> group, long worldTime, float deltaTime, ContactManifold cachedManifold) {
		WWObject root = asm.root;
		int gSize = group.size();
		MemberContact primary = group.get(0);
		WWObject root2 = primary.root2;
		GluedAssembly asm2 = primary.asm2;
		BodyState b2 = (cachedManifold != null) ? cachedManifold.bB : getBodyByObject(root2);

		// Average contact normal across coplanar group
		if (cachedManifold != null) {
			cachedManifold.unitNormal.copyInto(unitOverlapVector);
		} else if (gSize == 1) {
			unitOverlapVector.set(primary.unitNormal);
		} else {
			unitOverlapVector.zero();
			for (int g = 0; g < gSize; g++) {
				unitOverlapVector.add(group.get(g).unitNormal);
			}
			unitOverlapVector.normalize();
		}

		// 1a. Record external force component pushing into the surface (resolved with two-body action-reaction after Step 3)
		float rawForceIntoSurface = totalForce.dot(unitOverlapVector);
		float normalAccel = 0.0f;
		normalForceComponent.set(unitOverlapVector).scale(rawForceIntoSurface);
		tangentialForce.set(totalForce).subtract(normalForceComponent);

		boolean pitchRollLocked;
		int numPts;
		float dMax;
		float kineticFriction;
		float staticFriction;
		float restitution;
		float settleNormalDot;
		boolean allowSettleClamp;
		float physS1Min;
		float physS1Max;
		float physS2Min;
		float physS2Max;
		boolean hasPhysPatch;
		float s1Zero;
		float s2Zero;
		boolean hasComOffset2;

		if (cachedManifold != null) {
			cachedManifold.t1.copyInto(t1);
			cachedManifold.t2.copyInto(t2);
			cachedManifold.rAnchor.copyInto(rAnchor);
			cachedManifold.settleNormal.copyInto(settleNormal);
			pitchRollLocked = cachedManifold.pitchRollLocked;
			numPts = cachedManifold.numPts;
			ensurePgsCapacity(numPts);
			for (int k = 0; k < numPts; k++) {
				pgsS1[k] = cachedManifold.pgsS1[k];
				pgsS2[k] = cachedManifold.pgsS2[k];
			}
			dMax = cachedManifold.dMax;
			kineticFriction = cachedManifold.kineticFriction;
			staticFriction = cachedManifold.staticFriction;
			restitution = cachedManifold.restitution;
			settleNormalDot = cachedManifold.settleNormalDot;
			allowSettleClamp = cachedManifold.allowSettleClamp;
			physS1Min = cachedManifold.physS1Min;
			physS1Max = cachedManifold.physS1Max;
			physS2Min = cachedManifold.physS2Min;
			physS2Max = cachedManifold.physS2Max;
			hasPhysPatch = cachedManifold.hasPhysPatch;
			s1Zero = cachedManifold.s1Zero;
			s2Zero = cachedManifold.s2Zero;

			if (b2 != null) {
				hasComOffset2 = b2.hasComOffset;
				if (hasComOffset2) {
					comOffset2.set(b2.localCom);
					primary.root2Rot.rotateVector(comOffset2);
					com2.set(primary.root2Pos).add(comOffset2);
				} else {
					comOffset2.zero();
					com2.set(primary.root2Pos);
				}
				if (cachedManifold.hasHullAnchor) {
					r2.set(
							originalCom1.x + unitOverlapVector.x * dMax + t1.x * cachedManifold.r2S1 + t2.x * cachedManifold.r2S2 - com2.x,
							originalCom1.y + unitOverlapVector.y * dMax + t1.y * cachedManifold.r2S1 + t2.y * cachedManifold.r2S2 - com2.y,
							originalCom1.z + unitOverlapVector.z * dMax + t1.z * cachedManifold.r2S1 + t2.z * cachedManifold.r2S2 - com2.z
					);
				} else {
					float avgPtX = 0.0f, avgPtY = 0.0f, avgPtZ = 0.0f;
					for (int g = 0; g < gSize; g++) {
						WWVector op = group.get(g).overlapPoint;
						avgPtX += op.x; avgPtY += op.y; avgPtZ += op.z;
					}
					r2.set(avgPtX / gSize - com2.x, avgPtY / gSize - com2.y, avgPtZ / gSize - com2.z);
				}
			} else {
				if (asm2 != null) {
					hasComOffset2 = !asm2.compoundLocalCom.isZero();
					if (hasComOffset2) {
						comOffset2.set(asm2.compoundLocalCom);
						primary.root2Rot.rotateVector(comOffset2);
						com2.set(primary.root2Pos).add(comOffset2);
					} else {
						comOffset2.zero();
						com2.set(primary.root2Pos);
					}
				} else {
					root2.getCenterOfMass(localCom2);
					hasComOffset2 = !localCom2.isZero();
					if (hasComOffset2) {
						comOffset2.set(localCom2);
						primary.root2Rot.rotateVector(comOffset2);
						com2.set(primary.root2Pos).add(comOffset2);
					} else {
						comOffset2.zero();
						com2.set(primary.root2Pos);
					}
				}
				cachedManifold.r2.copyInto(r2);
			}
		} else {
		// Build orthonormal tangent basis (t1, t2) perpendicular to unitOverlapVector
		r1.set(primary.overlapPoint).subtract(originalCom1);
		if (tangentialForce.length() > 0.0001f) {
			buildTangentBasis(unitOverlapVector, tangentialForce, t1, t2);
		} else {
			getWorldVelocityAt(primary.object2, primary.overlapPoint, worldTime, obj2WorldVel);
			relativeVelocity.set(velocity).subtract(obj2WorldVel);
			float relVelDot = relativeVelocity.dot(unitOverlapVector);
			vTangential.set(
					relativeVelocity.x - relVelDot * unitOverlapVector.x,
					relativeVelocity.y - relVelDot * unitOverlapVector.y,
					relativeVelocity.z - relVelDot * unitOverlapVector.z
			);
			if (vTangential.length() > 0.0001f) {
				buildTangentBasis(unitOverlapVector, vTangential, t1, t2);
			} else {
				spinTangentHint.set(angularVelocity).cross(unitOverlapVector);
				if (spinTangentHint.length() > 0.01f) {
					buildTangentBasis(unitOverlapVector, spinTangentHint, t1, t2);
				} else {
					buildTangentBasis(unitOverlapVector, r1, t1, t2);
				}
			}
		}

		// 2. Measure support patches for every member contact in the group and collect PGS extreme points
		pitchRollLocked = !root.freedomRotateX && !root.freedomRotateY;
		numPts = 0;
		float dMaxSum = 0.0f;
		float kineticFrictionSum = 0.0f;
		float staticFrictionSum = 0.0f;
		float maxRestitution = 0.0f;
		settleNormalDot = 0.0f;
		allowSettleClamp = false;
		settleNormal.set(unitOverlapVector);
		physS1Min = Float.MAX_VALUE;
		physS1Max = -Float.MAX_VALUE;
		physS2Min = Float.MAX_VALUE;
		physS2Max = -Float.MAX_VALUE;
		hasPhysPatch = false;

		for (int g = 0; g < gSize; g++) {
			MemberContact mc = group.get(g);
			float mFaceDot = measureMemberSupportPatch(mc, worldTime, patchBounds);
			float mS1Min = patchBounds[0];
			float mS1Max = patchBounds[1];
			float mS2Min = patchBounds[2];
			float mS2Max = patchBounds[3];

			compTempVecA.set(mc.overlapPoint).subtract(originalCom1);
			float dOv = compTempVecA.dot(unitOverlapVector);
			dMaxSum += dOv;

			kineticFrictionSum += FastMath.min(mc.member.getKineticFriction(), mc.object2.getKineticFriction());
			staticFrictionSum += FastMath.min(mc.member.getStaticFriction(), mc.object2.getStaticFriction());
			float rest = computeRestitution(mc.member.elasticity, mc.object2.elasticity);
			if (rest > maxRestitution) {
				maxRestitution = rest;
			}

			if (mc.member.physical) {
				if (mS1Min < physS1Min) physS1Min = mS1Min;
				if (mS1Max > physS1Max) physS1Max = mS1Max;
				if (mS2Min < physS2Min) physS2Min = mS2Min;
				if (mS2Max > physS2Max) physS2Max = mS2Max;
				hasPhysPatch = true;
			}

			boolean mSpan1 = (mS1Max - mS1Min) > 0.001f;
			boolean mSpan2 = (mS2Max - mS2Min) > 0.001f;
			if ((mSpan1 || mSpan2) && mFaceDot > settleNormalDot) {
				settleNormalDot = mFaceDot;
				settleNormal.set(memberFaceNormal);
				allowSettleClamp = true;
			}

			if (!pitchRollLocked) {
				float mS1Mid = Math.max(mS1Min, Math.min(mS1Max, 0.0f));
				float mS2Mid = Math.max(mS2Min, Math.min(mS2Max, 0.0f));
				if (!mSpan1 && !mSpan2) {
					ensurePgsCapacity(numPts + 1);
					pgsS1[numPts] = mS1Mid;
					pgsS2[numPts] = mS2Mid;
					numPts++;
				} else if (mSpan1 && !mSpan2) {
					ensurePgsCapacity(numPts + 2);
					pgsS1[numPts] = mS1Min; pgsS2[numPts] = mS2Mid; numPts++;
					pgsS1[numPts] = mS1Max; pgsS2[numPts] = mS2Mid; numPts++;
				} else if (!mSpan1) {
					ensurePgsCapacity(numPts + 2);
					pgsS1[numPts] = mS1Mid; pgsS2[numPts] = mS2Min; numPts++;
					pgsS1[numPts] = mS1Mid; pgsS2[numPts] = mS2Max; numPts++;
				} else {
					ensurePgsCapacity(numPts + 4);
					pgsS1[numPts] = mS1Min; pgsS2[numPts] = mS2Min; numPts++;
					pgsS1[numPts] = mS1Max; pgsS2[numPts] = mS2Min; numPts++;
					pgsS1[numPts] = mS1Min; pgsS2[numPts] = mS2Max; numPts++;
					pgsS1[numPts] = mS1Max; pgsS2[numPts] = mS2Max; numPts++;
				}
			}
		}

		dMax = dMaxSum / gSize;
		kineticFriction = kineticFrictionSum / gSize;
		staticFriction = staticFrictionSum / gSize;
		restitution = maxRestitution;

		boolean hasHullAnchor = (numPts > 0);
		float r2S1 = 0.0f;
		float r2S2 = 0.0f;
		if (hasHullAnchor) {
			closestPointOnConvexHullToOrigin(numPts, patchBounds);
			r2S1 = patchBounds[0];
			r2S2 = patchBounds[1];
		}

		if (pitchRollLocked || numPts == 0) {
			ensurePgsCapacity(1);
			numPts = 1;
			pgsS1[0] = 0.0f;
			pgsS2[0] = 0.0f;
		}

		// Closest point on the 2D convex hull of all support vertices to compound COM projection (0, 0)
		if (pitchRollLocked || !hasHullAnchor) {
			s1Zero = 0.0f;
			s2Zero = 0.0f;
		} else {
			s1Zero = r2S1;
			s2Zero = r2S2;
		}
		rAnchor.set(
				unitOverlapVector.x * dMax + t1.x * s1Zero + t2.x * s2Zero,
				unitOverlapVector.y * dMax + t1.y * s1Zero + t2.y * s2Zero,
				unitOverlapVector.z * dMax + t1.z * s1Zero + t2.z * s2Zero
		);

		// Setup object2 / root2 rigid body state
		if (asm2 != null) {
			hasComOffset2 = !asm2.compoundLocalCom.isZero();
			if (hasComOffset2) {
				comOffset2.set(asm2.compoundLocalCom);
				primary.root2Rot.rotateVector(comOffset2);
				com2.set(primary.root2Pos).add(comOffset2);
			} else {
				comOffset2.zero();
				com2.set(primary.root2Pos);
			}
		} else {
			root2.getCenterOfMass(localCom2);
			hasComOffset2 = !localCom2.isZero();
			if (hasComOffset2) {
				comOffset2.set(localCom2);
				primary.root2Rot.rotateVector(comOffset2);
				com2.set(primary.root2Pos).add(comOffset2);
			} else {
				comOffset2.zero();
				com2.set(primary.root2Pos);
			}
		}

		// Use the resolved convex-hull contact anchor for root2's lever arm (falls back to average contact point)
		if (hasHullAnchor) {
			r2.set(
					originalCom1.x + unitOverlapVector.x * dMax + t1.x * r2S1 + t2.x * r2S2 - com2.x,
					originalCom1.y + unitOverlapVector.y * dMax + t1.y * r2S1 + t2.y * r2S2 - com2.y,
					originalCom1.z + unitOverlapVector.z * dMax + t1.z * r2S1 + t2.z * r2S2 - com2.z
			);
		} else {
			float avgPtX = 0.0f, avgPtY = 0.0f, avgPtZ = 0.0f;
			for (int g = 0; g < gSize; g++) {
				WWVector op = group.get(g).overlapPoint;
				avgPtX += op.x;
				avgPtY += op.y;
				avgPtZ += op.z;
			}
			r2.set(avgPtX / gSize - com2.x, avgPtY / gSize - com2.y, avgPtZ / gSize - com2.z);
		}
		} // end else (cachedManifold == null)

		// 3. Multi-point Projected Gauss-Seidel normal impact / bounce solver
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(angularVelocity).scale(invDeg);
		if (b2 != null) {
			b2.vel.copyInto(obj2Velocity);
			b2.angVel.copyInto(obj2AngularVelocity);
			w2Rad.set(obj2AngularVelocity).scale(invDeg);
		} else {
			obj2Velocity.set(root2.getVelocity());
			obj2AngularVelocity.set(root2.getAngularVelocity());
			w2Rad.set(obj2AngularVelocity).scale(invDeg);
			if (hasComOffset2) {
				tempCross2.set(w2Rad).cross(comOffset2);
				obj2Velocity.add(tempCross2);
			}
		}
		obj2SpinVel.set(w2Rad).cross(r2);
		v2Contact.set(obj2Velocity).add(obj2SpinVel);

		float mass1 = Math.max(asm.totalMass, 0.0001f);
		float mass2 = (b2 != null) ? b2.effMass : (root2.physical ? Math.max((asm2 != null ? asm2.totalMass : root2.getMass()), 0.0001f) : 0.0f);
		float invMass1 = 1.0f / mass1;
		float invMass2 = (b2 != null) ? b2.invMass : (root2.physical ? (1.0f / mass2) : 0.0f);
		boolean obj2VelModified = false;

		float bounceThreshold = 1.5f * world.getGravity() * deltaTime;

		float vCmNInit = (velocity.x - v2Contact.x) * unitOverlapVector.x
				+ (velocity.y - v2Contact.y) * unitOverlapVector.y
				+ (velocity.z - v2Contact.z) * unitOverlapVector.z;
		float c1Init = -w1Rad.dot(t2);
		float c2Init = w1Rad.dot(t1);
		boolean anyApproaching = false;
		float minNeeded = Float.MAX_VALUE;
		for (int k = 0; k < numPts; k++) {
			float v0 = vCmNInit + c1Init * pgsS1[k] + c2Init * pgsS2[k];
			pgsTarget[k] = (v0 > bounceThreshold) ? (-restitution * v0) : 0.0f;
			pgsAcc[k] = 0.0f;
			float needed = v0 - pgsTarget[k];
			if (needed < minNeeded) {
				minNeeded = needed;
			}
			if (v0 > 0.0f) {
				anyApproaching = true;
			}
		}

		if (anyApproaching) {
			float transDot1N = 1.0f;
			float transDot2N = 0.0f;
			if (root2.physical) {
				tempPoint.set(unitOverlapVector).negate();
				computeFreeDirectionForBody(tempPoint, asm.root, asm, originalRotation, freeDir1);
				transDot1N = -(freeDir1.dot(unitOverlapVector));
				computeFreeDirectionForBody(unitOverlapVector, root2, asm2, primary.root2Rot, freeDir2);
				transDot2N = freeDir2.dot(unitOverlapVector);
			} else {
				freeDir1.set(unitOverlapVector).negate();
			}

			if (numPts > 1 && minNeeded > 0.00001f) {
				float s1Avg = 0.0f;
				float s2Avg = 0.0f;
				for (int k = 0; k < numPts; k++) {
					s1Avg += pgsS1[k];
					s2Avg += pgsS2[k];
				}
				s1Avg /= numPts;
				s2Avg /= numPts;
				rLead.set(
						unitOverlapVector.x * dMax + t1.x * s1Avg + t2.x * s2Avg,
						unitOverlapVector.y * dMax + t1.y * s1Avg + t2.y * s2Avg,
						unitOverlapVector.z * dMax + t1.z * s1Avg + t2.z * s2Avg
				);
				tempCross.set(rLead).cross(unitOverlapVector);
				applyAssemblyInverseInertia(tempCross, asm, originalRotation, tempInvInertia);
				float rotTerm1 = tempCross.dot(tempInvInertia);

				float rotTerm2 = 0.0f;
				if (root2.physical) {
					tempCross2.set(r2).cross(unitOverlapVector);
					applyBodyInverseInertia(tempCross2, root2, asm2, primary.root2Rot, tempInvInertia2);
					rotTerm2 = tempCross2.dot(tempInvInertia2);
				}

				float denom = invMass1 * (transDot1N + rotTerm1) + invMass2 * (transDot2N + rotTerm2);
				if (denom > 0.00001f) {
					float jSym = (minNeeded / denom) * invMass1;
					float jEach = jSym / numPts;
					for (int k = 0; k < numPts; k++) {
						pgsAcc[k] = jEach;
					}
					if (transDot1N > 0.0f) {
						velocity.x += jSym * freeDir1.x;
						velocity.y += jSym * freeDir1.y;
						velocity.z += jSym * freeDir1.z;
					}
					if (rotTerm1 > 0.0f) {
						angularVelocity.x -= jSym * tempInvInertia.x * FastMath.TODEGREES;
						angularVelocity.y -= jSym * tempInvInertia.y * FastMath.TODEGREES;
						angularVelocity.z -= jSym * tempInvInertia.z * FastMath.TODEGREES;
						w1Rad.set(angularVelocity).scale(invDeg);
					}
					if (root2.physical && (transDot2N > 0.0f || rotTerm2 > 0.0f)) {
						float jSym2 = jSym * mass1 * invMass2;
						if (transDot2N > 0.0f) {
							obj2Velocity.x += jSym2 * freeDir2.x;
							obj2Velocity.y += jSym2 * freeDir2.y;
							obj2Velocity.z += jSym2 * freeDir2.z;
						}
						if (rotTerm2 > 0.0f) {
							obj2AngularVelocity.x += jSym2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += jSym2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += jSym2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
						}
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
						obj2VelModified = true;
					}
				}
			}

			int passes = (numPts == 1) ? 1 : ((numPts > 4) ? 12 : 8);
			for (int pass = 0; pass < passes; pass++) {
				for (int idx = 0; idx < numPts; idx++) {
					int k = ((pass & 1) == 0) ? idx : (numPts - 1 - idx);
					float sk1 = pgsS1[k];
					float sk2 = pgsS2[k];
					float vCmNNow = (velocity.x - v2Contact.x) * unitOverlapVector.x
							+ (velocity.y - v2Contact.y) * unitOverlapVector.y
							+ (velocity.z - v2Contact.z) * unitOverlapVector.z;
					float vKn = vCmNNow + (-w1Rad.dot(t2)) * sk1 + (w1Rad.dot(t1)) * sk2;

					float rotTerm1 = 0.0f;
					if (!pitchRollLocked) {
						rLead.set(
								unitOverlapVector.x * dMax + t1.x * sk1 + t2.x * sk2,
								unitOverlapVector.y * dMax + t1.y * sk1 + t2.y * sk2,
								unitOverlapVector.z * dMax + t1.z * sk1 + t2.z * sk2
						);
						tempCross.set(rLead).cross(unitOverlapVector);
						applyAssemblyInverseInertia(tempCross, asm, originalRotation, tempInvInertia);
						rotTerm1 = tempCross.dot(tempInvInertia);
					}

					float rotTerm2 = 0.0f;
					if (root2.physical) {
						tempCross2.set(r2).cross(unitOverlapVector);
						applyBodyInverseInertia(tempCross2, root2, asm2, primary.root2Rot, tempInvInertia2);
						rotTerm2 = tempCross2.dot(tempInvInertia2);
					}

					float denom = invMass1 * (transDot1N + rotTerm1) + invMass2 * (transDot2N + rotTerm2);
					if (denom <= 0.00001f) {
						continue;
					}
					float dj1 = ((vKn - pgsTarget[k]) / denom) * invMass1;
					float oldJ = pgsAcc[k];
					float newJ = Math.max(0.0f, oldJ + dj1);
					float appliedJ1 = newJ - oldJ;
					if (Math.abs(appliedJ1) <= 0.000001f) {
						continue;
					}
					pgsAcc[k] = newJ;

					if (transDot1N > 0.0f) {
						velocity.x += appliedJ1 * freeDir1.x;
						velocity.y += appliedJ1 * freeDir1.y;
						velocity.z += appliedJ1 * freeDir1.z;
					}

					if (rotTerm1 > 0.0f) {
						angularVelocity.x -= appliedJ1 * tempInvInertia.x * FastMath.TODEGREES;
						angularVelocity.y -= appliedJ1 * tempInvInertia.y * FastMath.TODEGREES;
						angularVelocity.z -= appliedJ1 * tempInvInertia.z * FastMath.TODEGREES;
						w1Rad.set(angularVelocity).scale(invDeg);
					}

					if (root2.physical && (transDot2N > 0.0f || rotTerm2 > 0.0f)) {
						float appliedJ2 = appliedJ1 * mass1 * invMass2;
						if (transDot2N > 0.0f) {
							obj2Velocity.x += appliedJ2 * freeDir2.x;
							obj2Velocity.y += appliedJ2 * freeDir2.y;
							obj2Velocity.z += appliedJ2 * freeDir2.z;
						}
						if (rotTerm2 > 0.0f) {
							obj2AngularVelocity.x += appliedJ2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += appliedJ2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += appliedJ2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
						}
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
						obj2VelModified = true;
					}
				}
			}
		}

		float jnImpact = 0.0f;
		float mImpact1 = 0.0f;
		float mImpact2 = 0.0f;
		for (int k = 0; k < numPts; k++) {
			jnImpact += pgsAcc[k];
			mImpact1 += pgsS1[k] * pgsAcc[k];
			mImpact2 += pgsS2[k] * pgsAcc[k];
		}

		// 1b. Resolve sustained external normal force (weight + thrust) with two-body action-reaction on physical root2
		float jnForceMob2Ratio = 0.0f;
		if (rawForceIntoSurface > 0.0f) {
			if (!root2.physical) {
				normalAccel = rawForceIntoSurface;
				if (primary.restingContact && jnImpact <= 0.000001f) {
					float vSep = -((velocity.x - v2Contact.x) * unitOverlapVector.x
							+ (velocity.y - v2Contact.y) * unitOverlapVector.y
							+ (velocity.z - v2Contact.z) * unitOverlapVector.z);
					if (vSep > 0.0f) {
						normalAccel = Math.max(0.0f, rawForceIntoSurface - vSep / deltaTime);
					}
				}
				repelForce.set(unitOverlapVector).scale(-normalAccel);
				totalForce.add(repelForce);
			} else {
				computeBodyExternalAccel(root2, asm2, primary.root2Rot, obj2Velocity, obj2ExtAccel);
				computeFreeDirectionForBody(obj2ExtAccel, root2, asm2, primary.root2Rot, obj2FreeAccel);
				float relForceIntoSurface = rawForceIntoSurface - obj2FreeAccel.dot(unitOverlapVector);
				if (relForceIntoSurface > 0.0f) {
					computeFreeDirectionForBody(unitOverlapVector, root2, asm2, primary.root2Rot, freeDir2);
					float transDot2 = freeDir2.dot(unitOverlapVector);
					tempCross2.set(r2).cross(unitOverlapVector);
					applyBodyInverseInertia(tempCross2, root2, asm2, primary.root2Rot, tempInvInertia2);
					float rotTerm2 = tempCross2.dot(tempInvInertia2);
					float mob2 = invMass2 * (transDot2 + rotTerm2);
					jnForceMob2Ratio = mass1 * mob2;
					float denomForce = invMass1 + mob2;
					float reactionFraction = (denomForce > 0.00001f) ? (invMass1 / denomForce) : 1.0f;
					normalAccel = relForceIntoSurface * reactionFraction;
					repelForce.set(unitOverlapVector).scale(-normalAccel);
					totalForce.add(repelForce);

					float jnForce2 = (normalAccel * deltaTime) * mass1 * invMass2;
					if (jnForce2 > 0.000001f && (transDot2 > 0.0f || rotTerm2 > 0.0f)) {
						if (transDot2 > 0.0f) {
							obj2Velocity.x += jnForce2 * freeDir2.x;
							obj2Velocity.y += jnForce2 * freeDir2.y;
							obj2Velocity.z += jnForce2 * freeDir2.z;
						}
						if (rotTerm2 > 0.0f) {
							obj2AngularVelocity.x += jnForce2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += jnForce2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += jnForce2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
						}
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
						obj2VelModified = true;
					}
				}
			}
		}

		// 4 & 5. Coupled Coulomb Friction (static vs. kinetic), Load/Patch-Aware Spin Damping,
		// Rolling Resistance, and Support-Polygon Normal Torque (ZMP + 2x2 Pivot Solver)
		float jnForce = normalAccel * deltaTime;
		float jnTransmitted = consumeTransmittedLoadAlong(unitOverlapVector, invMass1);
		float jnTotal = jnImpact + jnForce + jnTransmitted;
		blockedNormal1.zero();
		blockedNormal2.zero();
		if (root2.physical) {
			float jnNormal1 = jnImpact + jnForce;
			if (jnNormal1 > 0.000001f) {
				tempPoint.set(unitOverlapVector).negate();
				computeFreeDirectionForBody(tempPoint, asm.root, asm, originalRotation, freeDir1);
				blockedNormal1.set(tempPoint);
				applyMovementFreedom(blockedNormal1, asm.root, originalRotation);
				blockedNormal1.subtract(freeDir1).scale(jnNormal1);
			}
			if (jnTotal > 0.000001f) {
				computeFreeDirectionForBody(unitOverlapVector, root2, asm2, primary.root2Rot, freeDir2);
				blockedNormal2.set(unitOverlapVector);
				applyMovementFreedom(blockedNormal2, root2, primary.root2Rot);
				blockedNormal2.subtract(freeDir2).scale(jnTotal * mass1);
			}
		}
		boolean transmittedLoadRecorded = false;
		boolean selfTransmittedLoadRecorded = false;
		boolean appliedSlipAndNormal = false;
		float appliedDeltaJnOut = 0.0f;
		float activeFrictionOut = kineticFriction;

		if (kineticFriction > 0.0f && jnTotal > 0.0f) {
			if (!spinDampedRoots.contains(root2)) {
				spinDampedRoots.add(root2);
				float rPatchEff = hasPhysPatch
						? computeEffectivePatchRadius(physS1Min, physS1Max, physS2Min, physS2Max, s1Zero, s2Zero, dMax)
						: computeEffectivePatchRadius(0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, dMax);
				if (applyTwistingSpinDamping(asm.root, asm, originalRotation, root2, asm2, primary.root2Rot,
						mass1, invMass2, kineticFriction, staticFriction, jnTotal, rPatchEff, deltaTime)) {
					obj2VelModified = true;
				}
			}

			if (pitchRollLocked) {
				vPreSlipVec.set(velocity);
			} else {
				spinVel.set(w1Rad).cross(rAnchor);
				vPreSlipVec.set(velocity).add(spinVel);
			}
			vPreSlipVec.subtract(v2Contact);
			float preRelNormal = vPreSlipVec.dot(unitOverlapVector);
			vPreSlipVec.x -= preRelNormal * unitOverlapVector.x;
			vPreSlipVec.y -= preRelNormal * unitOverlapVector.y;
			vPreSlipVec.z -= preRelNormal * unitOverlapVector.z;
			float preSlipSpeed = vPreSlipVec.length();

			vPred.set(
					velocity.x + totalForce.x * deltaTime,
					velocity.y + totalForce.y * deltaTime,
					velocity.z + totalForce.z * deltaTime
			);
			wPredRad.set(
					w1Rad.x + totalTorque.x * invDeg * deltaTime,
					w1Rad.y + totalTorque.y * invDeg * deltaTime,
					w1Rad.z + totalTorque.z * invDeg * deltaTime
			);
			if (pitchRollLocked) {
				surfaceVelocity.set(vPred);
			} else {
				spinVel.set(wPredRad).cross(rAnchor);
				surfaceVelocity.set(vPred).add(spinVel);
			}

			relativeSurfaceVelocity.set(surfaceVelocity).subtract(v2Contact);
			float relNormal = relativeSurfaceVelocity.dot(unitOverlapVector);
			vTangential.set(
					relativeSurfaceVelocity.x - relNormal * unitOverlapVector.x,
					relativeSurfaceVelocity.y - relNormal * unitOverlapVector.y,
					relativeSurfaceVelocity.z - relNormal * unitOverlapVector.z
			);

			float slipSpeed = vTangential.length();
			if (slipSpeed > 0.0001f) {
				appliedSlipAndNormal = true;
				float sPivot = (float) Math.hypot(s1Zero, s2Zero);
				boolean offCenterPivot = !pitchRollLocked && jnForce > 0.0f && sPivot > 0.0001f;
				float activeFriction = (preSlipSpeed <= STICTION_SLIP_THRESHOLD) ? staticFriction : kineticFriction;
				float appliedDeltaJn = 0.0f;

				for (int fPass = 0; fPass < 2; fPass++) {
					boolean frictionSaturated = false;
					appliedDeltaJn = 0.0f;

					if (offCenterPivot) {
						pivotDir.set(
								t1.x * s1Zero + t2.x * s2Zero,
								t1.y * s1Zero + t2.y * s2Zero,
								t1.z * s1Zero + t2.z * s2Zero
						).scale(1.0f / sPivot);
						pivotPerp.set(unitOverlapVector).cross(pivotDir).normalize();
						pivotAxis.set(pivotDir).cross(unitOverlapVector).normalize();
						perpAxis.set(pivotPerp).cross(unitOverlapVector).normalize();

						float mob2RatioN = 0.0f;
						float mob2RatioP = 0.0f;
						float mob2RatioQ = 0.0f;
						if (root2.physical) {
							mob2RatioN = jnForceMob2Ratio;

							computeFreeDirectionForBody(pivotDir, root2, asm2, primary.root2Rot, freeDir2);
							float transDot2P = freeDir2.dot(pivotDir);
							tempCross2.set(r2).cross(pivotDir);
							applyBodyInverseInertia(tempCross2, root2, asm2, primary.root2Rot, tempInvInertia2);
							mob2RatioP = mass1 * invMass2 * (transDot2P + tempCross2.dot(tempInvInertia2));

							computeFreeDirectionForBody(pivotPerp, root2, asm2, primary.root2Rot, freeDir2);
							float transDot2Q = freeDir2.dot(pivotPerp);
							tempCross2.set(r2).cross(pivotPerp);
							applyBodyInverseInertia(tempCross2, root2, asm2, primary.root2Rot, tempInvInertia2);
							mob2RatioQ = mass1 * invMass2 * (transDot2Q + tempCross2.dot(tempInvInertia2));
						}

						applyAssemblyInverseInertia(pivotAxis, asm, originalRotation, tempInvInertia);
						float invIP = pivotAxis.dot(tempInvInertia);
						applyAssemblyInverseInertia(perpAxis, asm, originalRotation, tempInvInertia);
						float invIQ = perpAxis.dot(tempInvInertia);

						float vP = vTangential.dot(pivotDir);
						float vQ = vTangential.dot(pivotPerp);
						float vPnFree = relNormal + jnForce * (1.0f + jnForceMob2Ratio);
						float jnBase = jnImpact + jnTransmitted;

						float aNN = 1.0f + sPivot * sPivot * invIP + mob2RatioN;
						float aTT = 1.0f + dMax * dMax * invIP + mob2RatioP;
						float aNT = sPivot * dMax * invIP;

						float jnEdge;
						float jtP;
						if (vPnFree <= 0.0f) {
							jnEdge = 0.0f;
							float maxF0 = activeFriction * jnBase;
							float jtPRaw = vP / aTT;
							if (Math.abs(jtPRaw) > maxF0) {
								frictionSaturated = true;
							}
							jtP = Math.max(-maxF0, Math.min(maxF0, jtPRaw));
						} else {
							float det = aNN * aTT - aNT * aNT;
							jnEdge = (aTT * vPnFree + aNT * vP) / det;
							jtP = (aNT * vPnFree + aNN * vP) / det;

							if (jnEdge < 0.0f) {
								jnEdge = 0.0f;
								float maxF0 = activeFriction * jnBase;
								float jtPRaw = vP / aTT;
								if (Math.abs(jtPRaw) > maxF0) {
									frictionSaturated = true;
								}
								jtP = Math.max(-maxF0, Math.min(maxF0, jtPRaw));
							} else {
								float maxF = activeFriction * (jnBase + jnEdge);
								if (jtP > maxF) {
									frictionSaturated = true;
									float slipDenom = aNN - activeFriction * aNT;
									if (slipDenom > 0.1f) {
										jnEdge = Math.max(0.0f, (vPnFree + activeFriction * aNT * jnBase) / slipDenom);
										jtP = activeFriction * (jnBase + jnEdge);
									} else {
										jnEdge = vPnFree / aNN;
										jtP = Math.min(Math.max(0.0f, vP) / (1.0f + mob2RatioP), activeFriction * (jnBase + jnEdge));
									}
								} else if (jtP < -maxF) {
									frictionSaturated = true;
									float slipDenom = aNN + activeFriction * aNT;
									if (slipDenom > 0.1f) {
										jnEdge = Math.max(0.0f, (vPnFree - activeFriction * aNT * jnBase) / slipDenom);
										jtP = -activeFriction * (jnBase + jnEdge);
									} else {
										jnEdge = vPnFree / aNN;
										jtP = -Math.min(Math.max(0.0f, -vP) / (1.0f + mob2RatioP), activeFriction * (jnBase + jnEdge));
									}
								}
							}
						}

						boolean pivotSettleClamped = false;
						float clampedAngPX = 0.0f;
						float clampedAngPY = 0.0f;
						float clampedAngPZ = 0.0f;
						if (allowSettleClamp && settleNormalDot > 0.99f) {
							float netAngP0 = dMax * jtP - sPivot * jnEdge;
							if (Math.abs(netAngP0) > 0.00001f) {
								tempAngImpulse.set(pivotAxis).scale(netAngP0);
								applyAssemblyInverseInertia(tempAngImpulse, asm, originalRotation, tempAngDelta);
								float beforeX = tempAngDelta.x;
								float beforeY = tempAngDelta.y;
								float beforeZ = tempAngDelta.z;
								clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
								if (tempAngDelta.x != beforeX || tempAngDelta.y != beforeY || tempAngDelta.z != beforeZ) {
									pivotSettleClamped = true;
									clampedAngPX = tempAngDelta.x;
									clampedAngPY = tempAngDelta.y;
									clampedAngPZ = tempAngDelta.z;
									spinVel.set(tempAngDelta.x - beforeX, tempAngDelta.y - beforeY, tempAngDelta.z - beforeZ).cross(rAnchor);
									if (vPnFree > 0.0f) {
										jnEdge = Math.max(0.0f, Math.min(jnForce, jnEdge + spinVel.dot(unitOverlapVector)));
									}
									float maxFClamped = activeFriction * (jnBase + jnEdge);
									float jtPClampedRaw = jtP + spinVel.dot(pivotDir) / (1.0f + mob2RatioP);
									if (Math.abs(jtPClampedRaw) > maxFClamped) {
										frictionSaturated = true;
									}
									jtP = Math.max(-maxFClamped, Math.min(maxFClamped, jtPClampedRaw));
								}
							}
						}

						float jnTotalEff = jnBase + jnEdge;
						float maxFEff = activeFriction * jnTotalEff;

						float q1 = pivotPerp.dot(t1);
						float q2 = pivotPerp.dot(t2);
						float qMin = Float.MAX_VALUE;
						float qMax = -Float.MAX_VALUE;
						for (int k = 0; k < numPts; k++) {
							float pq = q1 * pgsS1[k] + q2 * pgsS2[k];
							if (pq < qMin) qMin = pq;
							if (pq > qMax) qMax = pq;
						}
						float mAlreadyQ = q1 * mImpact1 + q2 * mImpact2;
						float dMQMin = qMin * jnTotalEff - mAlreadyQ;
						float dMQMax = qMax * jnTotalEff - mAlreadyQ;

						float jtQTransRaw = vQ / (1.0f + mob2RatioQ);
						float jtQTrans = Math.max(-maxFEff, Math.min(maxFEff, jtQTransRaw));
						float dMQReq = dMax * jtQTrans;
						float jtQ;
						float dMQ;
						if (dMQReq >= dMQMin && dMQReq <= dMQMax) {
							if (Math.abs(jtQTransRaw) > maxFEff) {
								frictionSaturated = true;
							}
							jtQ = jtQTrans;
							dMQ = dMQReq;
						} else {
							dMQ = Math.max(dMQMin, Math.min(dMQMax, dMQReq));
							float wtQ = 1.0f + dMax * dMax * invIQ + mob2RatioQ;
							float jtQRoll = (vQ + dMax * invIQ * dMQ) / wtQ;
							if (vQ >= 0.0f) {
								if (jtQRoll > maxFEff) {
									frictionSaturated = true;
								}
								jtQ = Math.max(0.0f, Math.min(jtQRoll, maxFEff));
							} else {
								if (jtQRoll < -maxFEff) {
									frictionSaturated = true;
								}
								jtQ = Math.min(0.0f, Math.max(jtQRoll, -maxFEff));
							}
						}

						float jtMag = (float) Math.hypot(jtP, jtQ);
						if (jtMag > maxFEff && jtMag > 0.000001f) {
							frictionSaturated = true;
							float coneScale = maxFEff / jtMag;
							jtP *= coneScale;
							jtQ *= coneScale;
							if (!pivotSettleClamped && vPnFree > 0.0f) {
								jnEdge = Math.max(0.0f, (vPnFree + aNT * jtP) / aNN);
								jnTotalEff = jnBase + jnEdge;
								dMQMin = qMin * jnTotalEff - mAlreadyQ;
								dMQMax = qMax * jnTotalEff - mAlreadyQ;
							}
							dMQ = Math.max(dMQMin, Math.min(dMQMax, dMax * jtQ));
						}

						if (fPass == 0 && frictionSaturated && activeFriction > kineticFriction) {
							activeFriction = kineticFriction;
							continue;
						}

						float deltaJn = jnEdge - jnForce;
						appliedDeltaJn = deltaJn;
						float netAngP = dMax * jtP - sPivot * jnEdge;
						float netAngQ = dMax * jtQ - dMQ;

						jtVec.set(
								jtP * pivotDir.x + jtQ * pivotPerp.x,
								jtP * pivotDir.y + jtQ * pivotPerp.y,
								jtP * pivotDir.z + jtQ * pivotPerp.z
						);

						if (root2.physical) {
							combinedImpulse.set(
									blockedNormal1.x - deltaJn * unitOverlapVector.x - jtVec.x,
									blockedNormal1.y - deltaJn * unitOverlapVector.y - jtVec.y,
									blockedNormal1.z - deltaJn * unitOverlapVector.z - jtVec.z
							);
							computeFreeDirectionForBody(combinedImpulse, asm.root, asm, originalRotation, combinedFree);
							velocity.add(combinedFree);
						} else {
							velocity.x -= deltaJn * unitOverlapVector.x + jtVec.x;
							velocity.y -= deltaJn * unitOverlapVector.y + jtVec.y;
							velocity.z -= deltaJn * unitOverlapVector.z + jtVec.z;
						}

						if (pivotSettleClamped) {
							tempAngDelta.zero();
							if (Math.abs(netAngQ) > 0.00001f) {
								tempAngImpulse.set(perpAxis).scale(netAngQ);
								applyAssemblyInverseInertia(tempAngImpulse, asm, originalRotation, tempAngDelta);
								clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
							}
							angularVelocity.x += (clampedAngPX + tempAngDelta.x) * FastMath.TODEGREES;
							angularVelocity.y += (clampedAngPY + tempAngDelta.y) * FastMath.TODEGREES;
							angularVelocity.z += (clampedAngPZ + tempAngDelta.z) * FastMath.TODEGREES;
							w1Rad.set(angularVelocity).scale(invDeg);
						} else {
							tempAngImpulse.set(
									netAngP * pivotAxis.x + netAngQ * perpAxis.x,
									netAngP * pivotAxis.y + netAngQ * perpAxis.y,
									netAngP * pivotAxis.z + netAngQ * perpAxis.z
							);
							if (tempAngImpulse.length() > 0.00001f) {
								applyAssemblyInverseInertia(tempAngImpulse, asm, originalRotation, tempAngDelta);
								if (allowSettleClamp) {
									clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
								}
								angularVelocity.x += tempAngDelta.x * FastMath.TODEGREES;
								angularVelocity.y += tempAngDelta.y * FastMath.TODEGREES;
								angularVelocity.z += tempAngDelta.z * FastMath.TODEGREES;
								w1Rad.set(angularVelocity).scale(invDeg);
							}
						}
					} else {
						slipDir.set(vTangential).scale(1.0f / slipSpeed);

						float mob2RatioT = 0.0f;
						if (root2.physical) {
							computeFreeDirectionForBody(slipDir, root2, asm2, primary.root2Rot, freeDir2);
							float transDot2T = freeDir2.dot(slipDir);
							tempCross2.set(r2).cross(slipDir);
							applyBodyInverseInertia(tempCross2, root2, asm2, primary.root2Rot, tempInvInertia2);
							mob2RatioT = mass1 * invMass2 * (transDot2T + tempCross2.dot(tempInvInertia2));
						}

						// Project exact convex-hull support vertices onto slipDir
						float a1 = slipDir.dot(t1);
						float a2 = slipDir.dot(t2);
						float sSlipMin = Float.MAX_VALUE;
						float sSlipMax = -Float.MAX_VALUE;
						for (int k = 0; k < numPts; k++) {
							float ps = a1 * pgsS1[k] + a2 * pgsS2[k];
							if (ps < sSlipMin) sSlipMin = ps;
							if (ps > sSlipMax) sSlipMax = ps;
						}

						float mAlready = a1 * mImpact1 + a2 * mImpact2;
						float dMMin = sSlipMin * jnTotal - mAlready;
						float dMMax = sSlipMax * jnTotal - mAlready;

						float maxFrictionImpulse = activeFriction * jnTotal;
						float jtTransRaw = slipSpeed / (1.0f + mob2RatioT);
						float jtTrans = Math.min(jtTransRaw, maxFrictionImpulse);
						float dMReq = dMax * jtTrans;

						float appliedJt;
						float netAngImpulse = 0.0f;
						float invI = 0.0f;

						if (pitchRollLocked || (dMReq >= dMMin && dMReq <= dMMax)) {
							if (jtTransRaw > maxFrictionImpulse) {
								frictionSaturated = true;
							}
							appliedJt = jtTrans;
						} else {
							rollAxis.set(slipDir).cross(unitOverlapVector);
							float rollAxisLen = rollAxis.length();
							if (rollAxisLen > 0.0001f) {
								rollAxis.scale(1.0f / rollAxisLen);
								applyAssemblyInverseInertia(rollAxis, asm, originalRotation, tempInvInertia);
								invI = rollAxis.dot(tempInvInertia);

								float dM = Math.max(dMMin, Math.min(dMMax, dMReq));
								float wt = 1.0f + dMax * dMax * invI + mob2RatioT;
								float jtRoll = (slipSpeed + dMax * invI * dM) / wt;
								if (jtRoll > maxFrictionImpulse) {
									frictionSaturated = true;
								}
								float jt = Math.max(0.0f, Math.min(jtRoll, maxFrictionImpulse));
								netAngImpulse = dMax * jt - dM;
								appliedJt = jt;
							} else {
								if (jtTransRaw > maxFrictionImpulse) {
									frictionSaturated = true;
								}
								appliedJt = jtTrans;
							}
						}

						if (fPass == 0 && frictionSaturated && activeFriction > kineticFriction) {
							activeFriction = kineticFriction;
							continue;
						}

						if (root2.physical) {
							combinedImpulse.set(
									blockedNormal1.x - appliedJt * slipDir.x,
									blockedNormal1.y - appliedJt * slipDir.y,
									blockedNormal1.z - appliedJt * slipDir.z
							);
							computeFreeDirectionForBody(combinedImpulse, asm.root, asm, originalRotation, combinedFree);
							velocity.add(combinedFree);
						} else {
							velocity.x -= appliedJt * slipDir.x;
							velocity.y -= appliedJt * slipDir.y;
							velocity.z -= appliedJt * slipDir.z;
						}
						if (Math.abs(netAngImpulse) > 0.00001f && invI > 0.0f) {
							tempAngImpulse.set(rollAxis).scale(netAngImpulse);
							applyAssemblyInverseInertia(tempAngImpulse, asm, originalRotation, tempAngDelta);
							if (allowSettleClamp) {
								clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
							}
							angularVelocity.x += tempAngDelta.x * FastMath.TODEGREES;
							angularVelocity.y += tempAngDelta.y * FastMath.TODEGREES;
							angularVelocity.z += tempAngDelta.z * FastMath.TODEGREES;
							w1Rad.set(angularVelocity).scale(invDeg);
						}
						jtVec.set(slipDir).scale(appliedJt);
					}
					break;
				}

				activeFrictionOut = activeFriction;

				appliedDeltaJnOut = appliedDeltaJn;
				if (root2.physical) {
					transBlockedTemp.set(
							blockedNormal1.x - appliedDeltaJn * unitOverlapVector.x - jtVec.x,
							blockedNormal1.y - appliedDeltaJn * unitOverlapVector.y - jtVec.y,
							blockedNormal1.z - appliedDeltaJn * unitOverlapVector.z - jtVec.z
					);
					computeFreeDirectionForBody(transBlockedTemp, asm.root, asm, originalRotation, combinedFree);
					applyMovementFreedom(transBlockedTemp, asm.root, originalRotation);
					transBlockedTemp.subtract(combinedFree);
					remainingTransLoad.x += transBlockedTemp.x * mass1;
					remainingTransLoad.y += transBlockedTemp.y * mass1;
					remainingTransLoad.z += transBlockedTemp.z * mass1;
					selfTransmittedLoadRecorded = true;

					combinedImpulse.set(
							blockedNormal2.x + (jtVec.x + appliedDeltaJn * unitOverlapVector.x) * mass1,
							blockedNormal2.y + (jtVec.y + appliedDeltaJn * unitOverlapVector.y) * mass1,
							blockedNormal2.z + (jtVec.z + appliedDeltaJn * unitOverlapVector.z) * mass1
					);
					computeFreeDirectionForBody(combinedImpulse, root2, asm2, primary.root2Rot, combinedFree);
					if (!combinedFree.isZero()) {
						obj2Velocity.x += combinedFree.x * invMass2;
						obj2Velocity.y += combinedFree.y * invMass2;
						obj2Velocity.z += combinedFree.z * invMass2;
						obj2VelModified = true;
					}
					transBlockedTemp.set(combinedImpulse);
					applyMovementFreedom(transBlockedTemp, root2, primary.root2Rot);
					transBlockedTemp.subtract(combinedFree);
					addTransmittedLoadVector(root2, transBlockedTemp);
					transmittedLoadRecorded = true;

					if (jtVec.length() > 0.000001f || Math.abs(appliedDeltaJn) > 0.000001f) {
						tempPoint.set(
								jtVec.x + appliedDeltaJn * unitOverlapVector.x,
								jtVec.y + appliedDeltaJn * unitOverlapVector.y,
								jtVec.z + appliedDeltaJn * unitOverlapVector.z
						);
						tempCross2.set(r2).cross(tempPoint);
						applyBodyInverseInertia(tempCross2, root2, asm2, primary.root2Rot, tempInvInertia2);
						if (!tempInvInertia2.isZero()) {
							float massRatio2 = mass1 * invMass2;
							obj2AngularVelocity.x += massRatio2 * tempInvInertia2.x * FastMath.TODEGREES;
							obj2AngularVelocity.y += massRatio2 * tempInvInertia2.y * FastMath.TODEGREES;
							obj2AngularVelocity.z += massRatio2 * tempInvInertia2.z * FastMath.TODEGREES;
							w2Rad.set(obj2AngularVelocity).scale(invDeg);
							obj2SpinVel.set(w2Rad).cross(r2);
							obj2VelModified = true;
						}
					}
					if (obj2VelModified) {
						v2Contact.set(obj2Velocity).add(obj2SpinVel);
					}
				}
			}

			// Apply rolling resistance after slip/ZMP solver for curved rolling members/supports
			float jnAfterSlip = Math.max(0.0f, jnTotal + appliedDeltaJnOut);
			if (jnAfterSlip > 0.0f) {
				float wRollSpeed = computeRollingDirection(deltaTime);
				if (wRollSpeed > 1e-6f) {
					float scale1 = 0.0f;
					float scale2 = 0.0f;
					float memRRoll = 0.0f;
					for (int g = 0; g < gSize; g++) {
						MemberContact mc = group.get(g);
						if (mc.member.physical) {
							rollLocalNormal.set(unitOverlapVector);
							mc.memberRot.antirotateVector(rollLocalNormal);
							rollLocalDir.set(uRollVel);
							mc.memberRot.antirotateVector(rollLocalDir);
							float s1 = mc.member.getRollingResistanceScale(rollLocalNormal, rollLocalDir);
							if (s1 > scale1) {
								scale1 = s1;
								compTempVecA.set(mc.overlapPoint).subtract(mc.memberCom);
								memRRoll = Math.abs(compTempVecA.dot(unitOverlapVector));
							}
						}
						rollLocalNormal.set(unitOverlapVector).negate();
						mc.rotation2.antirotateVector(rollLocalNormal);
						rollLocalDir.set(uRollVel);
						mc.rotation2.antirotateVector(rollLocalDir);
						float s2 = mc.object2.getRollingResistanceScale(rollLocalNormal, rollLocalDir);
						if (s2 > scale2) {
							scale2 = s2;
						}
					}
					float rollScale = root2.physical ? Math.max(scale1, scale2) : scale1;
					if (rollScale > 0.0f) {
						float r1Norm = (memRRoll > 0.001f) ? memRRoll : Math.abs(rAnchor.dot(unitOverlapVector));
						float r2Norm = Math.abs(r2.dot(unitOverlapVector));
						float rRoll = (scale1 > 0.0f && root2.physical && scale2 > 0.0f)
								? Math.min(r1Norm, r2Norm)
								: (scale1 > 0.0f ? r1Norm : r2Norm);
						if (applyRollingResistance(asm.root, asm, originalRotation, root2, asm2, primary.root2Rot,
								mass1, invMass2, kineticFriction, staticFriction, jnAfterSlip,
								preSlipSpeed, wRollSpeed, rollScale, rRoll, deltaTime)) {
							obj2VelModified = true;
						}
					}
				}
			}
		}

		if (root2.physical) {
			if (!selfTransmittedLoadRecorded && !blockedNormal1.isZero()) {
				remainingTransLoad.x += blockedNormal1.x * mass1;
				remainingTransLoad.y += blockedNormal1.y * mass1;
				remainingTransLoad.z += blockedNormal1.z * mass1;
			}
			if (!transmittedLoadRecorded && !blockedNormal2.isZero()) {
				addTransmittedLoadVector(root2, blockedNormal2);
			}
		} else if (!inStaticPostPass && kineticFriction > 0.0f && jnTotal > 0.0f) {
			float jnFinal = jnTotal + appliedDeltaJnOut;
			float usedJt = appliedSlipAndNormal ? jtVec.length() : 0.0f;
			float remJn = Math.max(0.0f, jnFinal - usedJt / Math.max(activeFrictionOut, 1e-6f));
			if (remJn > 0.000001f) {
				addStaticRemainingLoad(root, unitOverlapVector, remJn * mass1);
			}
		}

		// Off-center resting normal torque when slip path did not run (e.g., frictionless floor or pure vertical overhang)
		if (!pitchRollLocked && !appliedSlipAndNormal && jnForce > 0.0f && (Math.abs(s1Zero) > 0.0001f || Math.abs(s2Zero) > 0.0001f)) {
			rNormalOffset.set(
					t1.x * s1Zero + t2.x * s2Zero,
					t1.y * s1Zero + t2.y * s2Zero,
					t1.z * s1Zero + t2.z * s2Zero
			);
			tempCross.set(rNormalOffset).cross(unitOverlapVector);
			applyAssemblyInverseInertia(tempCross, asm, originalRotation, tempInvInertia);
			float rotTerm = tempCross.dot(tempInvInertia);
			float jnCorner = jnForce / (1.0f + rotTerm);
			tempAngDelta.set(tempInvInertia).scale(-jnCorner);
			if (allowSettleClamp) {
				float beforeX = tempAngDelta.x;
				float beforeY = tempAngDelta.y;
				float beforeZ = tempAngDelta.z;
				clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
				if (tempAngDelta.x != beforeX || tempAngDelta.y != beforeY || tempAngDelta.z != beforeZ) {
					spinVel.set(tempAngDelta.x - beforeX, tempAngDelta.y - beforeY, tempAngDelta.z - beforeZ).cross(rNormalOffset);
					jnCorner = Math.max(0.0f, Math.min(jnForce, jnCorner + spinVel.dot(unitOverlapVector)));
				}
			}
			float deltaJn = jnCorner - jnForce;
			velocity.x -= deltaJn * unitOverlapVector.x;
			velocity.y -= deltaJn * unitOverlapVector.y;
			velocity.z -= deltaJn * unitOverlapVector.z;
			angularVelocity.x += tempAngDelta.x * FastMath.TODEGREES;
			angularVelocity.y += tempAngDelta.y * FastMath.TODEGREES;
			angularVelocity.z += tempAngDelta.z * FastMath.TODEGREES;
		}

		if (totalTorque.isZero() && angularVelocity.length() < 0.01f) {
			angularVelocity.zero();
		}

		if (obj2VelModified) {
			applyRotationFreedom(obj2AngularVelocity, root2, primary.root2Rot);
			if (b2 != null) {
				if (!root2.freedomMoveX || !root2.freedomMoveY || !root2.freedomMoveZ) {
					if (hasComOffset2) {
						w2Rad.set(obj2AngularVelocity).scale(invDeg);
						tempCross2.set(w2Rad).cross(comOffset2);
						obj2Velocity.subtract(tempCross2);
						applyMovementFreedom(obj2Velocity, root2, primary.root2Rot);
						obj2Velocity.add(tempCross2);
					} else {
						applyMovementFreedom(obj2Velocity, root2, primary.root2Rot);
					}
				}
				obj2Velocity.copyInto(b2.vel);
				obj2AngularVelocity.copyInto(b2.angVel);
				markDirtyStaticSupportRoot(root2, asm2);
			} else {
				if (hasComOffset2) {
					w2Rad.set(obj2AngularVelocity).scale(invDeg);
					tempCross2.set(w2Rad).cross(comOffset2);
					obj2Velocity.subtract(tempCross2);
				}
				applyMovementFreedom(obj2Velocity, root2, primary.root2Rot);
				setObjectOrientationFromAbsolute(root2, primary.root2Pos, primary.root2Rot, obj2Velocity, obj2AngularVelocity, worldTime, asm2);
				markDirtyStaticSupportRoot(root2, asm2);
			}
		}
	}
}
