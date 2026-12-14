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
 * This thread performs updates to the world according to physical properties. This involves detecting collision and
 * forces between objects and adjusting the position, orientation, velocity and angular velocity to match.
 * <p>
 * Note that this thread does not actually handle moving or rotating objects due to their own velocity and angular
 * velocity. That is handled within WWObject itself.
 * <p>
 * This is the "Neon" version of physics. It mimics real world more precisely.  In particular:
 * <ul>
 *  <li>
 * Smooth contact refinement & resting persistence (performIteration): Refines discrete overlaps via ray-casting
 * with generic getPenetration queries, ignores sub-2-micron grazing residuals, and maintains flush resting contacts
 * along the previous contact normal when objects are not separating.
 * <li>
 * Generic contact support measurement (findSurfaceDistance, measureFlatSupportExtent, measureFlatSupportExtentFromPoint,
 * measureObject2FlatSupportExtentFromPoint): Uses two-depth Richardson extrapolation (2·w(d) − w(4·d)) starting from
 * the true surface boundary along the contact normal on both colliding bodies and intersects their flat support regions.
 * Curved surfaces and knife edges naturally measure 0 flat support, while flat faces, cliffs, and narrow fulcrums
 * measure their true intersected support patch—all strictly via generic getPenetration probes.
 * <li>
 * World-space principal inertia tensor (applyInverseInertia): Computes per-unit-mass principal inertia from the
 * object's shape via getMomentOfInertia / getUnitMomentOfInertia, rotated by the object's orientation and
 * respecting rotational freedoms (freedomRotateX/Y/Z).
 * <li>
 * Unified impulse contact solver (resolveSolidContact):
 * <ul>
 *     <li>
 * Multi-point symmetric PGS normal impact solver: Resolves normal impact and restitution across 1, 2, or 4
 * support-patch extremes with a symmetric centroid pre-impulse and alternating forward/backward sweeps
 * so symmetric flat impacts never introduce phantom twist.
 * 	<li>
 * Coupled Zero Moment Point + 2×2 pivot & rolling friction solver: Uses the remaining normal-moment budget
 * across the measured support interval to hold flat bodies steady (or let them slide cleanly without rolling) within
 * their stability angle, tip/pivot accurately via a coupled 2×2 normal+friction solve on off-center edges or steep slopes,
 * and transition curved surfaces cleanly into friction-conserving rolling while damping only twisting spin around
 * the contact normal.
 * 	<li>
 * Flat-face settling & noise floor (clampFlatFaceSettling): Critically damps micro-tilt settling on nearly parallel faces
 * and snaps sub-0.01°/s angular velocity dust to zero when no external torque is applied.
 * </ul>
 * <li>
 * Glued parent-child compound rigid bodies (buildGluedAssemblies, performCompoundIteration, resolveCompoundContactGroup):
 * When both a parent and a child (or multi-level chain) are physical and {@code child.isGluedToParent()} is true,
 * the hierarchy is simulated as a single rigid compound body with combined mass, compound center of mass, exact 3×3
 * parallel-axis inertia tensor, summed member thrust/torque/buoyancy, and unified multi-member convex-hull contact
 * resolution so forces and impacts on either parent or child affect the entire glued assembly without relative drift.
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
	private final WWVector adjustVector = new WWVector();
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
	private final WWVector accumPosDelta = new WWVector();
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

		void reset(WWObject root) {
			this.root = root;
			members.clear();
			members.add(root);
			totalMass = 0.0f;
			hasAnyMass = false;
			compoundLocalCom.zero();
			Arrays.fill(invInertiaLocal, 0.0f);
		}

		void ensureMemberBuffers(int count) {
			while (relPositions.size() < count) {
				relPositions.add(new WWVector());
				relRotations.add(new WWQuaternion());
				memberLocalComs.add(new WWVector());
			}
		}
	}

	private static final class MemberContact {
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

	public NeonPhysicsThread(WWWorld world, int iterationTime) {
		super(world, iterationTime);
	}

	static class QueuedUpdate {
		public WWObject object;
		public WWVector position;
		public WWQuaternion rotation;
		public WWVector velocity;
		public WWVector angularVelocity;
		public long worldTime;

		public QueuedUpdate(WWObject object, WWVector position, WWQuaternion rotation, WWVector velocity, WWVector angularVelocity, long worldTime) {
			this.object = object;
			this.position = position;
			this.rotation = rotation;
			this.velocity = velocity;
			this.angularVelocity = angularVelocity;
			this.worldTime = worldTime;
		}
	}

	@Override
	public void updateDynamicProperties(long timeIncrement) {
		if (timeIncrement <= 0) {
			return;
		}
		buildGluedAssemblies();
		WWObject[] objects = world.objects;
		int lastObjectIndex = world.lastObjectIndex;
		float deltaTime = timeIncrement / 1000.0f;

		if (hasGluedAssemblies) {
			long currentWorldTime = world.getWorldTime();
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
		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject object = objects[i];

			// For physical objects, determine forces upon the object by summing up all forces.
			// Freedom restrictions are applied after all forces have been applied, right before
			// updating the object's position, rotation, velocity, and angular velocity.
			// Only examine physical objects that are also solid. Non-solid (liquid, gas)
			// objects are not influenced by other objects (but do influence other objects
			// by being tested in the inner loop below).
			if (object != null && object.physical && !object.deleted) {
				GluedAssembly asm = getAssemblyFor(object);
				if (asm != null) {
					if (object != asm.root) {
						// Glued physical child: simulated rigidly as part of its glued root assembly.
						object.getVelocity().zero();
						object.getAngularVelocity().zero();
						continue;
					}
					loadRemainingTransmittedLoad(asm.root);
					performCompoundIteration(asm, objects, lastObjectIndex, worldTime, deltaTime, queuedUpdates);
					continue;
				}
				loadRemainingTransmittedLoad(object);

//				synchronized (object) { // to keep it from being modified

				long originalLastMoveTime = object.lastMoveTime;

				// Get current orientation and momentum values.
				object.getAbsolutePosition(position, worldTime);
				object.getAbsoluteRotation(rotation, worldTime);
				object.getRotationPoint(rotationPoint);
				object.getVelocity(velocity);
				object.getAngularVelocity(angularVelocity);
				WWVector thrust = object.getThrust();
				WWVector thrustVelocity = object.getThrustVelocity();
				WWVector torque = object.getTorque();
				WWVector torqueVelocity = object.getTorqueVelocity();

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

				// start with thrust and torque by the object itself
				// note that these are attenuated (by thrust and torque velocity) if the velocity
				// and torque are already high.
				totalForce.set(thrust);
				if (totalForce.length() > 0) {
					rotation.rotateVector(totalForce);
					tempPoint.set(thrustVelocity);
					rotation.rotateVector(tempPoint);
					if (tempPoint.x > 0 && velocity.x > tempPoint.x) {
						totalForce.x = 0;
					} else if (tempPoint.x < 0 && velocity.x < tempPoint.x) {
						totalForce.x = 0;
					}
					if (tempPoint.y > 0 && velocity.y > tempPoint.y) {
						totalForce.y = 0;
					} else if (tempPoint.y < 0 && velocity.y < tempPoint.y) {
						totalForce.y = 0;
					}
					if (tempPoint.z > 0 && velocity.z > tempPoint.z) {
						totalForce.z = 0;
					} else if (tempPoint.z < 0 && velocity.z < tempPoint.z) {
						totalForce.z = 0;
					}
				}
				totalTorque.set(torque);
				if (totalTorque.length() > 0) {
					rotation.rotateVector(totalTorque);
					tempPoint2.set(torqueVelocity);
					rotation.rotateVector(tempPoint2);
					if (tempPoint2.x > 0 && angularVelocity.x > tempPoint2.x) {
						totalTorque.x = 0;
					} else if (tempPoint2.x < 0 && angularVelocity.x < tempPoint2.x) {
						totalTorque.x = 0;
					}
					if (tempPoint2.y > 0 && angularVelocity.y > tempPoint2.y) {
						totalTorque.y = 0;
					} else if (tempPoint2.y < 0 && angularVelocity.y < tempPoint2.y) {
						totalTorque.y = 0;
					}
					if (tempPoint2.z > 0 && angularVelocity.z > tempPoint2.z) {
						totalTorque.z = 0;
					} else if (tempPoint2.z < 0 && angularVelocity.z < tempPoint2.z) {
						totalTorque.z = 0;
					}
				}

				// sum in gravitational force only if object has mass
				if (object.getDensity() > 0.0) {
					totalForce.z -= world.getGravity();
				}
				dragForceAccum.zero();
				dragTorqueAccum.zero();

				// - Next, apply interactions of other objects that overlap the physical object.
				// Resolve dynamic solid contacts (pass 0) before static solid/fluid contacts (pass 1)
				// so impulses and transmitted normal loads from pushing physical bodies are immediately
				// coupled with static floor/wall supports in the same step.
				spinDampedRoots.clear();
				float objectExtent = object.extent;
				for (int contactPass = 0; contactPass < 2; contactPass++) {
				for (int j = 0; j <= lastObjectIndex; j++) {
					WWObject object2 = objects[j];
					if (object2 != null && !object2.phantom && object2 != object && !object2.deleted && !object2.isDescendantOf(object)) {
						GluedAssembly asm2 = getAssemblyFor(object2);
						WWObject root2 = (asm2 != null) ? asm2.root : object2;
						boolean isDynamicSolid = root2.physical && object.solid && object2.solid;
						if ((contactPass == 0) != isDynamicSolid) {
							continue;
						}

						// First, see if the objects are close enough to possibly overlap.
						// If they are, it is worth determining if they actually do overlap
						float maxExtentx = objectExtent + object2.extentx;
						float maxExtenty = objectExtent + object2.extenty;
						float maxExtentz = objectExtent + object2.extentz;
						object2.getAbsolutePosition(position2, worldTime);
						float px = Math.abs(position2.x - position.x);
						float py = Math.abs(position2.y - position.y);
						float pz = Math.abs(position2.z - position.z);
						if (/* object2.parentId != 0 || */(px <= maxExtentx && py <= maxExtenty && pz <= maxExtentz)) {

							// Determine if the objects overlap, and the vector of overlap. This
							// vector points in the direction of the deepest overlap, and the length of the
							// vector indicates the amount of overlap
							object2.getAbsoluteRotation(rotation2, worldTime);
							
							// Test object1's points penetrating object2
							object.getOverlap(object2, position, rotation, rotationPoint, position2, rotation2, worldTime, tempPoint, tempPoint2, overlapPoint, overlapVector);
							
							// Test object2's points penetrating object1 (important for small objects vs large meshes)
							object2.getOverlap(object, position2, rotation2, object2.getRotationPoint(), position, rotation, worldTime, tempPoint, tempPoint2, overlapPoint2, overlapVector2);
							
							// Keep the deepest overlap
							if (overlapVector2.isLongerThan(overlapVector)) {
								overlapVector2.copyInto(overlapVector);
								overlapPoint2.copyInto(overlapPoint);
								overlapVector.scale(-1.0f); // Reverse the vector since it's from object2's perspective
							}

							// Refine smooth surface contact along the contact normal using generic penetration queries.
							// This prevents coarse edge-point sampling from missing or faceting smooth curved surfaces.
							float cachedRayDepth = -1.0f;
							boolean restingContact = false;
							if (object.solid && object2.solid) {
								float maxRayDist = objectExtent * 1.05f + comOffset1.length();
								// Ignore sub-2-micron grazing residuals that WWVector.normalize() would zero out,
								// allowing the previous-contact skin probe to supply the true surface normal.
								if (!overlapVector.isZero() && overlapVector.length() <= 0.000002f) {
									overlapVector.zero();
								}
								if (!overlapVector.isZero()) {
									unitOverlapVector.set(overlapVector).normalize();
									float ovProj = (overlapPoint.x - com1.x) * unitOverlapVector.x
											+ (overlapPoint.y - com1.y) * unitOverlapVector.y
											+ (overlapPoint.z - com1.z) * unitOverlapVector.z;
									if (ovProj >= -0.0001f) {
										cachedRayDepth = findSurfaceDistance(object, position, com1, rotation, worldTime, unitOverlapVector, maxRayDist);
										if (cachedRayDepth > 0.0f) {
											probePoint.set(
													com1.x + unitOverlapVector.x * cachedRayDepth,
													com1.y + unitOverlapVector.y * cachedRayDepth,
													com1.z + unitOverlapVector.z * cachedRayDepth
											);
											object2.getPenetration(probePoint, position2, rotation2, worldTime, tempPoint, tempPoint2);
											if (tempPoint2.isLongerThan(overlapVector)) {
												tempPoint2.copyInto(overlapVector);
												probePoint.copyInto(overlapPoint);
											}
										} else {
											// Center ray missed solid (hollow cavity, torus hole, or leaning tire): refine using support point along normal
											suppLocalDir.set(unitOverlapVector);
											rotation.antirotateVector(suppLocalDir);
											if (object.getSupportPoint(suppLocalDir, suppLocalPt)) {
												rotation.rotateVector(suppLocalPt);
												suppLocalPt.add(position);
												object2.getPenetration(suppLocalPt, position2, rotation2, worldTime, tempPoint, tempPoint2);
												if (tempPoint2.isLongerThan(overlapVector)) {
													tempPoint2.copyInto(overlapVector);
													suppLocalPt.copyInto(overlapPoint);
												}
											}
										}
									}
								} else {
									// If discrete edge points missed on this step, check along the previous (or reverse-order) contact normal
									ObjectCollision prevCollision = findPreviousCollision(object, object2);
									ObjectCollision revCollision = null;
									if (prevCollision == null || prevCollision.overlapVector.isZero()) {
										prevCollision = null;
										revCollision = findReverseCollision(object, object2);
									}
									if (prevCollision != null || revCollision != null) {
										if (prevCollision != null) {
											prevNormal.set(prevCollision.overlapVector).normalize();
										} else {
											prevNormal.set(revCollision.overlapVector).normalize().negate();
										}
										boolean prevInternal = false;
										if (prevCollision != null && prevCollision.hasLocalOverlapPoint) {
											restCand.set(prevCollision.localOverlapPoint);
											rotation.rotateVector(restCand);
											float prevProj = (restCand.x - comOffset1.x) * prevNormal.x
													+ (restCand.y - comOffset1.y) * prevNormal.y
													+ (restCand.z - comOffset1.z) * prevNormal.z;
											prevInternal = (prevProj < -0.0001f);
										}
										if (prevInternal) {
											restCand.add(position);
											object2.getPenetration(restCand, position2, rotation2, worldTime, tempPoint, tempPoint2);
											if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
												tempPoint2.copyInto(overlapVector);
												restCand.copyInto(overlapPoint);
											} else {
												getWorldVelocityAt(object2, restCand, worldTime, obj2WorldVel);
												relativeVelocity.set(velocity).subtract(obj2WorldVel);
												float forceIntoPrev = totalForce.dot(prevNormal);
												float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
												if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormal) >= -restAwayTol) {
													float skin = Math.min(0.005f, 0.02f * objectExtent);
													probeTemp.set(
															restCand.x + prevNormal.x * skin,
															restCand.y + prevNormal.y * skin,
															restCand.z + prevNormal.z * skin
													);
													object2.getPenetration(probeTemp, position2, rotation2, worldTime, tempPoint, tempPoint2);
													if (!tempPoint2.isZero()) {
														overlapVector.set(tempPoint2).normalize().scale(0.0001f);
														restCand.copyInto(overlapPoint);
														restingContact = true;
													}
												}
											}
										} else {
										cachedRayDepth = findSurfaceDistance(object, position, com1, rotation, worldTime, prevNormal, maxRayDist);
										if (cachedRayDepth > 0.0f) {
											probePoint.set(
													com1.x + prevNormal.x * cachedRayDepth,
													com1.y + prevNormal.y * cachedRayDepth,
													com1.z + prevNormal.z * cachedRayDepth
											);
											object2.getPenetration(probePoint, position2, rotation2, worldTime, tempPoint, tempPoint2);
											if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
												tempPoint2.copyInto(overlapVector);
												probePoint.copyInto(overlapPoint);
											} else {
												// Resting contact persistence: when previous separation left objects flush (gap ~ 0)
												// and they are not moving apart, probe a tiny skin depth so resting objects do not
												// free-fall on alternating frames or creep downhill on slopes.
												getWorldVelocityAt(object2, probePoint, worldTime, obj2WorldVel);
												relativeVelocity.set(velocity).subtract(obj2WorldVel);
												float forceIntoPrev = totalForce.dot(prevNormal);
												float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
												if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormal) >= -restAwayTol) {
													float skin = Math.min(0.005f, 0.02f * objectExtent);
													probeTemp.set(
															probePoint.x + prevNormal.x * skin,
															probePoint.y + prevNormal.y * skin,
															probePoint.z + prevNormal.z * skin
													);
													object2.getPenetration(probeTemp, position2, rotation2, worldTime, tempPoint, tempPoint2);
													if (!tempPoint2.isZero()) {
														overlapVector.set(tempPoint2).normalize().scale(0.0001f);
														probePoint.copyInto(overlapPoint);
														restingContact = true;
													}
												}
											}
										} else {
											// Hollow/torus fallback: probe guaranteed-solid support points along prevNormal, slightly tilted perimeter dirs, and previous localOverlapPoint
											buildTangentBasis(prevNormal, prevNormal, restAxis1, restAxis2);
											boolean allowRestSkin = false;
											getWorldVelocityAt(object2, position2, worldTime, obj2WorldVel);
											relativeVelocity.set(velocity).subtract(obj2WorldVel);
											float forceIntoPrev = totalForce.dot(prevNormal);
											float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
											if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormal) >= -restAwayTol) {
												allowRestSkin = true;
											}
											float skin = Math.min(0.005f, 0.02f * objectExtent);
											float bestRestProj = -Float.MAX_VALUE;
											boolean foundRest = false;

											for (int c = 0; c < 6; c++) {
												boolean validCand = false;
												if (c < 5) {
													if (c == 0) {
														suppLocalDir.set(prevNormal);
													} else if (c == 1) {
														suppLocalDir.set(prevNormal).add(restAxis1.x * 0.02f, restAxis1.y * 0.02f, restAxis1.z * 0.02f);
													} else if (c == 2) {
														suppLocalDir.set(prevNormal).subtract(restAxis1.x * 0.02f, restAxis1.y * 0.02f, restAxis1.z * 0.02f);
													} else if (c == 3) {
														suppLocalDir.set(prevNormal).add(restAxis2.x * 0.02f, restAxis2.y * 0.02f, restAxis2.z * 0.02f);
													} else {
														suppLocalDir.set(prevNormal).subtract(restAxis2.x * 0.02f, restAxis2.y * 0.02f, restAxis2.z * 0.02f);
													}
													rotation.antirotateVector(suppLocalDir);
													if (object.getSupportPoint(suppLocalDir, restCand)) {
														rotation.rotateVector(restCand);
														restCand.add(position);
														validCand = true;
													}
												} else if (prevCollision != null && prevCollision.hasLocalOverlapPoint) {
													restCand.set(prevCollision.localOverlapPoint);
													rotation.rotateVector(restCand);
													restCand.add(position);
													probePoint.set(
															restCand.x - prevNormal.x * 0.001f,
															restCand.y - prevNormal.y * 0.001f,
															restCand.z - prevNormal.z * 0.001f
													);
													object.getPenetration(probePoint, position, rotation, worldTime, probeTemp, probePen);
													validCand = !probePen.isZero();
												}
												if (!validCand) {
													continue;
												}
												object2.getPenetration(restCand, position2, rotation2, worldTime, tempPoint, tempPoint2);
												if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
													if (tempPoint2.isLongerThan(overlapVector)) {
														tempPoint2.copyInto(overlapVector);
														restCand.copyInto(overlapPoint);
													}
												} else if (allowRestSkin && overlapVector.isZero()) {
													probeTemp.set(
															restCand.x + prevNormal.x * skin,
															restCand.y + prevNormal.y * skin,
															restCand.z + prevNormal.z * skin
													);
													object2.getPenetration(probeTemp, position2, rotation2, worldTime, tempPoint, tempPoint2);
													if (!tempPoint2.isZero()) {
														float proj = restCand.dot(prevNormal);
														if (!foundRest || proj > bestRestProj) {
															bestRestProj = proj;
															restCand.copyInto(bestRestPoint);
															tempPoint2.copyInto(bestRestPen);
															foundRest = true;
														}
													}
												}
											}
											if (overlapVector.isZero() && foundRest) {
												overlapVector.set(bestRestPen).normalize().scale(0.0001f);
												bestRestPoint.copyInto(overlapPoint);
												restingContact = true;
											}
										}
										}
									}
								}
							}

							if (!overlapVector.isZero()) {

								ObjectCollision collision = collisionPool.obtain(object, object2, overlapVector);
								collision.localOverlapPoint.set(overlapPoint).subtract(position);
								rotation.antirotateVector(collision.localOverlapPoint);
								collision.hasLocalOverlapPoint = true;
								newCollidedObjects.add(collision);

								// Determine forces based on elasticity
								unitOverlapVector.set(overlapVector).normalize();
								position2.copyInto(originalPosition2);

								if (asm2 != null) {
									root2.getAbsolutePosition(root2Pos, worldTime);
									root2.getAbsoluteRotation(root2Rot, worldTime);
								} else {
									position2.copyInto(root2Pos);
									rotation2.copyInto(root2Rot);
								}

								// Adjust positions if solid vs solid (skip for flush resting contact)
								if (object.solid && object2.solid && !restingContact) {
									// move objects away from each other based on mass
									float mass1 = object.getMass();
									float mass2 = (asm2 != null) ? asm2.totalMass : object2.getMass();
									float totalMass = mass1 + mass2;
									float ratio2 = 0.5f;
									if (totalMass > 0.0001f) {
										ratio2 = mass1 / totalMass;
									}
									if (!root2.physical) {
										ratio2 = 0.0f;
									}

									// Adjust object1 and object2 (or glued root2) only along unblocked directions (freedoms & static supports)
									tempPoint.zero();
									if (root2.physical) {
										if (ratio2 > 0.0f) {
											computeFreeDirectionForBody(overlapVector, root2, asm2, root2Rot, tempPoint);
											tempPoint.scale(ratio2);
										}
										adjustVector.set(tempPoint).subtract(overlapVector); // rem1 = -(overlapVector - shift2)
										computeFreeDirectionForBody(adjustVector, object, null, rotation, freeDir1);
										// Redirect any separation blocked on object1 to root2 if root2 is free in that direction
										tempPoint2.set(freeDir1).subtract(adjustVector);
										if (!tempPoint2.isZero()) {
											computeFreeDirectionForBody(tempPoint2, root2, asm2, root2Rot, freeDir2);
											tempPoint.add(freeDir2);
										}
										if (!tempPoint.isZero()) {
											position2.add(tempPoint);
											root2Pos.add(tempPoint);
											setObjectOrientationFromAbsolute(root2, root2Pos, root2Rot, null, null, worldTime, asm2);
										}
										if (!freeDir1.isZero()) {
											position.add(freeDir1);
											com1.set(position).add(comOffset1);
										}
									} else {
										position.subtract(overlapVector);
										com1.set(position).add(comOffset1);
									}
								}

								// --- APPLY PHYSICS BASED ON SOLID STATE ---
								// 1. Solid vs Solid
								if (object.solid && object2.solid) {
									resolveSolidContact(object, object2, asm2, worldTime, deltaTime, cachedRayDepth, restingContact);
								}
								// 2. Object1 Solid vs Object2 Liquid/Gas
								else if (object.solid && !object2.solid) {
									applyFluidBuoyancyAndDrag(
											object, object, null,
											position, rotation,
											object2, position2, rotation2,
											object.getMass(), worldTime, deltaTime
									);
								}
								// 3. Object1 Liquid/Gas vs Object2 Solid
								else if (!object.solid && object2.solid) {
									// In full N^2 loop, this is handled when object2 is the outer loop (if it's physical)
								}
							} // if overlapping
						} // if near each other

					} // if object != object2
				} // for object2
				} // for contactPass

				// Apply forces to object's velocity and angular velocity
				velocity.x += totalForce.x * deltaTime;
				velocity.y += totalForce.y * deltaTime;
				velocity.z += totalForce.z * deltaTime;

				angularVelocity.x += totalTorque.x * deltaTime;
				angularVelocity.y += totalTorque.y * deltaTime;
				angularVelocity.z += totalTorque.z * deltaTime;

				// Apply movement and rotation freedom restrictions after all forces have been applied,
				// right before updating the object's position, rotation, velocity, and angular velocity.
				applyRotationFreedom(angularVelocity, object, rotation);
				if (hasComOffset1) {
					w1Rad.set(angularVelocity).scale(1.0f / FastMath.TODEGREES);
					tempCross.set(w1Rad).cross(comOffset1);
					velocity.subtract(tempCross);
				}
				if (!object.freedomMoveX || !object.freedomMoveY || !object.freedomMoveZ) {
					tempPoint.set(position).subtract(originalPosition);
					applyMovementFreedom(tempPoint, object, rotation);
					position.set(originalPosition).add(tempPoint);
					applyMovementFreedom(velocity, object, rotation);
				}

				// Update the position, rotation, velocity and angular velocity values on the object if any have changed due to
				// physical interaction with another object, but only if the object has not been moved by some other thread
				if (object.lastMoveTime == originalLastMoveTime && (!position.equals(originalPosition) || !rotation.equals(originalRotation) || !velocity.equals(originalVelocity) || !angularVelocity.equals(originalAngularVelocity))) {
					if (position.length() > 10000) {
						System.err.println("NewPhysicsThread blew object out of range.  Object: "+object.getName());
					} else {
						if (queueUpdates) {
							queuedUpdates.add(new QueuedUpdate(object, position.clone(), rotation.clone(), velocity.clone(), angularVelocity.clone(), worldTime));
						} else {
							setObjectOrientationFromAbsolute(object, position, rotation, velocity, angularVelocity, worldTime, null);
						}
					}
				}

//				} // synchronize object

			} // if physical

		} // for object

		// Post-pass: if any already-processed physical body on a static support was pushed by a later
		// physical body in the outer loop, re-project its velocity/spin against its static supports
		// using its remaining static-support friction budget plus the newly transmitted load.
		if (!dirtyStaticSupportRoots.isEmpty()) {
			runStaticSupportPostPass(worldTime, deltaTime, queuedUpdates);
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
	 * Looks up the collision record between object and object2 from the previous iteration.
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
	 * Looks up a reverse-order collision record (object2 -> object) from the current or previous iteration,
	 * so that when object2 separates from object earlier in the loop, object can still detect flush resting contact.
	 */
	private ObjectCollision findReverseCollision(WWObject object, WWObject object2) {
		int nsize = newCollidedObjects.size();
		for (int k = 0; k < nsize; k++) {
			ObjectCollision c = newCollidedObjects.get(k);
			if (c.firstObject == object2 && c.secondObject == object && !c.overlapVector.isZero()) {
				return c;
			}
		}
		int psize = previousCollidedObjects.size();
		for (int k = 0; k < psize; k++) {
			ObjectCollision c = previousCollidedObjects.get(k);
			if (c.firstObject == object2 && c.secondObject == object && !c.overlapVector.isZero()) {
				return c;
			}
		}
		return null;
	}

	/**
	 * Restricts a world-space displacement or linear velocity vector according to the object's local movement freedoms.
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

	private boolean isBodyMember(WWObject obj, WWObject root, GluedAssembly asm) {
		if (obj == root) {
			return true;
		}
		return asm != null && getAssemblyFor(obj) == asm;
	}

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
	 * currently in contact with {@code root2}.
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

	private void markDirtyStaticSupportRoot(WWObject root2, GluedAssembly asm2) {
		if (root2 == null || !root2.physical) {
			return;
		}
		int id = root2.getId();
		if (id < 0 || id >= transLoadCount || !bodyProcessedThisFrame[id]) {
			return;
		}
		if (!dirtyStaticSupportRoots.contains(root2) && hasStaticSupportIn(newCollidedObjects, root2, asm2)) {
			dirtyStaticSupportRoots.add(root2);
		}
	}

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

	private void reprojectSingleStaticSupports(WWObject object, long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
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
				resolveSolidContact(object, object2, null, worldTime, deltaTime, -1.0f, true);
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

	private void reprojectCompoundStaticSupports(GluedAssembly asm, long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
		WWObject root = asm.root;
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
				resolveCompoundContactGroup(asm, groupContacts, worldTime, deltaTime);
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

	private void loadRemainingTransmittedLoad(WWObject root) {
		int id = (root != null) ? root.getId() : -1;
		if (id >= 0 && id < transLoadCount) {
			bodyProcessedThisFrame[id] = true;
			remainingTransLoad.set(currTransLoadX[id], currTransLoadY[id], currTransLoadZ[id]);
		} else {
			remainingTransLoad.zero();
		}
	}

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
	 * Computes the world-space external translational acceleration (gravity + velocity-clamped thrust)
	 * acting on physical body {@code root2} (or its compound assembly {@code asm2}).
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
	 * Applies orientation-aware Archimedes buoyancy at the true center of buoyancy (producing
	 * buoyant righting torque) and mass-, size-, and area-dependent linear+quadratic fluid drag
	 * integrated analytically so high friction or large time steps never overshoot or oscillate.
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
	 * Restricts a world-space angular velocity vector according to the object's local rotational freedoms.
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
	 * Applies the world-space inverse principal inertia tensor (per unit mass) of object to vec, writing to out.
	 * Uses the shape's true moment of inertia (falling back to unit inertia when mass is zero), rotated by
	 * its orientation and respecting rotational freedoms (freedomRotateX/Y/Z).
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
	 * Finds the distance from rayOrigin along unitDir to the outermost boundary of object (whose origin is objPos)
	 * using getPenetration. Returns -1 if rayOrigin itself is not inside the solid volume.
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
		for (int iter = 0; iter < 12; iter++) {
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
		return 0.5f * (lo + hi);
	}

	/**
	 * Finds how far object (whose origin is objPos) extends from an arbitrary interior base point along tangentDir.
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
	 * Measures the flat support extent of object (whose origin is objPos) along tangentDir starting from anchorPoint,
	 * shifted inward along -normalDir by two probe depths using Richardson extrapolation (2*w(d) - w(4*d)).
	 * Curved surfaces and pointed corners evaluate to 0; flat faces and straight edges evaluate to their exact extent.
	 * When pullInTangentPlane is true, anchorPoint is nudged slightly toward the comCenter ray purely in the
	 * tangent plane (never along normalDir) so boundary corners start strictly inside without skewing the 1:4 depth ratio.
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
	 * Measures the flat support extent of object along tangentDir at surfaceDepth along normalDir from comCenter.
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
	 * Finds the outermost solid extent of {@code shape} along {@code tangentDir} starting from {@code (baseX, baseY, baseZ)},
	 * even when the base point itself lies inside a hollow cavity or torus hole.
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
	 * Measures the flat support extent of a hollow or torus {@code object} along {@code tangentDir} at {@code faceDepth}
	 * along {@code normalDir} from {@code comCenter} via two-depth Richardson extrapolation.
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
	 * Measures the flat support extent of {@code object2} when the center ray lands over a hollow opening of {@code object2}.
	 * Snaps {@code obj2Anchor} onto {@code object2}'s boundary plane using {@code boundarySample} and runs Richardson
	 * extrapolation inward along {@code +contactNormal}.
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
	 * Verifies that both {@code object} and {@code object2} are simultaneously solid at {@code sExt} along
	 * {@code tangentDir}, preventing an off-center pipe-on-pipe contact from masquerading as centered support.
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
	 * Finds how far object extends from an interior base point along tangentDir up to maxExtent,
	 * with a fast path when the object extends continuously past maxExtent and 14-step binary search otherwise.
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
	 * Measures the flat support extent of object2 (the supporting body) along tangentDir starting from anchorPoint,
	 * probing inward into object2 along +contactNormal at two depths via Richardson extrapolation (2*w(d) - w(4*d)).
	 * Curved supporting surfaces (cylinders, spheres) and sharp edges/wedges evaluate to 0; flat faces evaluate to
	 * their true extent clipped to maxNeeded.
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
	 * When the center-of-mass ray misses object2 (e.g., cliff overhang or off-center seesaw at rest),
	 * probes from anchorPoint toward the projected COM to locate object2's supporting edge and writes
	 * its tangent-plane side normal into outDir so (t1, t2) align with the true tipping edge.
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
	 * Builds an orthonormal tangent basis (outT1, outT2) perpendicular to unitNormal, aligning outT1
	 * with preferredDir when available.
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
	 * Applies a critically-damped settling clamp to tempAngDelta when a flat face is already nearly parallel
	 * to unitOverlapVector and tempAngDelta is rotating faceNormal toward unitOverlapVector.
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
	 * coefficient of restitution in [0, 1].
	 * <ul>
	 *   <li>{@code elasticity == 0}: hard, reflective surface (like rock or glass) —
	 *       neither adds bounce on its own nor absorbs energy from an elastic body.</li>
	 *   <li>{@code elasticity < 0}: absorbing surface (like mud at {@code -1}) —
	 *       dissipates fraction {@code |e|} of an elastic body's rebound ({@code -1} absorbs completely).</li>
	 *   <li>{@code elasticity > 0}: elastic material (like rubber) —
	 *       rebounds against reflective or other elastic surfaces up to {@code max(e1, e2)}.</li>
	 * </ul>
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
	 * Computes an effective contact patch radius from measured support-patch bounds around anchor {@code (s1Zero, s2Zero)}.
	 * Point contacts return a small Hertzian micro-contact patch radius; 1D line contacts return mean half-span;
	 * 2D flat patches return the mean radial arm of the bounding rectangle around the anchor.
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
	 * Applies load-, contact-patch-radius-, and polar-inertia-dependent twisting spin damping (with static twist stiction)
	 * around {@code unitOverlapVector}, with equal-and-opposite reaction on physical {@code root2}.
	 *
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
	 * Computes tangential rolling axis ({@code rollAxis}) and contact-point velocity direction ({@code uRollVel})
	 * from post-slip predicted angular velocity. Returns the rolling angular speed in rad/s, or {@code 0} if negligible.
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
	 * Applies coupled rolling-resistance torque and static rolling friction impulse after the slip/ZMP solver
	 * so spheres, cylinders, and toruses decelerate smoothly to rest on flat floors and hold on sub-threshold slopes.
	 *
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
	 * Resolves solid-vs-solid normal reaction, restitution, restoring support torque, and Coulomb friction
	 * (both static and kinetic) in a coupled impulse-based formulation.
	 */
	private void resolveSolidContact(WWObject object, WWObject object2, GluedAssembly asm2, long worldTime, float deltaTime, float cachedRayDepth, boolean restingContact) {
		WWObject root2 = (asm2 != null) ? asm2.root : object2;
		// 1a. Record external force component pushing into the surface (resolved with two-body action-reaction after Step 3)
		float rawForceIntoSurface = totalForce.dot(unitOverlapVector);
		float normalAccel = 0.0f;

		// Remaining tangential acceleration (e.g., gravity component down a slope + tangential thrust)
		normalForceComponent.set(unitOverlapVector).scale(rawForceIntoSurface);
		tangentialForce.set(totalForce).subtract(normalForceComponent);

		// 2. Measure generic contact support geometry (lever arm and flat support intervals intersected with object2)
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
		r2.set(overlapPoint).subtract(com2);
		float dOv = r1.dot(unitOverlapVector);
		boolean internalContact = (dOv < -0.0001f);
		float dRay = internalContact ? -1.0f : cachedRayDepth;
		float maxDist1 = object.extent * 1.05f + comOffset1.length();
		if (!internalContact && dRay < 0.0f) {
			dRay = findSurfaceDistance(object, originalPosition, originalCom1, originalRotation, worldTime, unitOverlapVector, maxDist1);
		}
		float dMax = internalContact ? dOv : Math.max(dOv, Math.max(dRay, 0.0f));
		float overlapLen = overlapVector.length();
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

		float s1Min = 0.0f;
		float s1Max = 0.0f;
		float s2Min = 0.0f;
		float s2Max = 0.0f;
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
		float s1Zero = Math.max(s1Min, Math.min(s1Max, 0.0f));
		float s2Zero = Math.max(s2Min, Math.min(s2Max, 0.0f));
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

		// 3. Multi-point Projected Gauss-Seidel normal impact / bounce solver over support patch extremes
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(angularVelocity).scale(invDeg);
		obj2Velocity.set(root2.getVelocity());
		obj2AngularVelocity.set(root2.getAngularVelocity());
		w2Rad.set(obj2AngularVelocity).scale(invDeg);
		if (hasComOffset2) {
			tempCross2.set(w2Rad).cross(comOffset2);
			obj2Velocity.add(tempCross2);
		}
		obj2SpinVel.set(w2Rad).cross(r2);
		v2Contact.set(obj2Velocity).add(obj2SpinVel);

		float mass1 = Math.max(object.getMass(), 0.0001f);
		float mass2 = root2.physical ? Math.max((asm2 != null ? asm2.totalMass : object2.getMass()), 0.0001f) : 0.0f;
		float invMass1 = 1.0f / mass1;
		float invMass2 = root2.physical ? (1.0f / mass2) : 0.0f;
		boolean obj2VelModified = false;

		float restitution = computeRestitution(object.elasticity, object2.elasticity);
		float bounceThreshold = 1.5f * world.getGravity() * deltaTime;

		boolean pitchRollLocked = !object.freedomRotateX && !object.freedomRotateY;

		// Build distinct support patch extreme points (1 for sphere/point, 2 for edge/cylinder, 4 for flat face).
		// When pitch and roll are locked, resolve normal impact at the centroid without tipping torque.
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
		float kineticFriction = FastMath.min(object.getKineticFriction(), object2.getKineticFriction());
		float staticFriction = FastMath.min(object.getStaticFriction(), object2.getStaticFriction());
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

	private void invalidateAssemblyTransformCache(GluedAssembly asm) {
		int count = asm.members.size();
		for (int m = 0; m < count; m++) {
			asm.members.get(m).invalidateAbsoluteTransformCache();
		}
	}

	/**
	 * Computes each member's local transform relative to {@code asm.root}, the compound total mass,
	 * compound center of mass in root's local frame, and the 3x3 symmetric per-unit-mass inverse inertia
	 * tensor in root's local frame (via rotation + Parallel Axis Theorem, respecting root's rotational freedoms).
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
	 * Inverts a 3x3 symmetric per-unit-mass inertia tensor restricted to the free rotational axes.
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
	 * Applies the compound assembly's world-space inverse per-unit-mass inertia tensor to {@code vec}, writing to {@code out}.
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

	private void applyBodyInverseInertia(WWVector vec, WWObject body, GluedAssembly asm, WWQuaternion rot, WWVector out) {
		if (asm != null) {
			applyAssemblyInverseInertia(vec, asm, rot, out);
		} else {
			applyInverseInertia(vec, body, rot, out);
		}
	}

	/**
	 * Computes world position, rotation, and shape COM for member {@code m} of {@code asm}
	 * given the root's world position and rotation.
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
	 * For a glued child, this derives the rigid-body velocity from its glued root.
	 */
	private void getWorldVelocityAt(WWObject obj, WWVector worldPoint, long worldTime, WWVector outVel) {
		GluedAssembly asm = getAssemblyFor(obj);
		if (asm != null) {
			WWObject root = asm.root;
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
	 * Updates {@code obj}'s orientation from world-space {@code absPos} and {@code absRot}, converting back
	 * to parent-local coordinates if {@code obj.parentId != 0}, and invalidates cached absolute transforms.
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
	 * Absorbs any externally set velocity or angular velocity on glued children into the compound root
	 * via conservation of linear and angular momentum, then zeroes the children's local velocities so
	 * they remain rigidly attached to their parent.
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

	private MemberContact obtainMemberContact() {
		return contactPool.isEmpty() ? new MemberContact() : contactPool.remove(contactPool.size() - 1);
	}

	private void recycleMemberContacts() {
		contactPool.addAll(memberContacts);
		memberContacts.clear();
	}

	/**
	 * Finds the point inside the 2D convex hull of {@code (pgsS1[0..numPts-1], pgsS2[0..numPts-1])}
	 * closest to the origin {@code (0, 0)}, writing {@code (s1Zero, s2Zero)} into {@code out[0..1]}.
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

	private static void closestPointOnSegmentToOrigin(float ax, float ay, float bx, float by, float[] out) {
		float dx = bx - ax;
		float dy = by - ay;
		float lenSq = dx * dx + dy * dy;
		float t = (lenSq > 1e-10f) ? Math.max(0.0f, Math.min(1.0f, -(ax * dx + ay * dy) / lenSq)) : 0.0f;
		out[0] = ax + t * dx;
		out[1] = ay + t * dy;
	}

	/**
	 * Performs one physics iteration for a glued compound rigid body rooted at {@code asm.root}.
	 */
	private void performCompoundIteration(GluedAssembly asm, WWObject[] objects, int lastObjectIndex,
	                                      long worldTime, float deltaTime, ArrayList<QueuedUpdate> queuedUpdates) {
		WWObject root = asm.root;
		long originalLastMoveTime = root.lastMoveTime;

		root.getAbsolutePosition(position, worldTime);
		root.getAbsoluteRotation(rotation, worldTime);
		root.getVelocity(velocity);
		root.getAngularVelocity(angularVelocity);

		position.copyInto(originalPosition);
		rotation.copyInto(originalRotation);
		velocity.copyInto(originalVelocity);
		angularVelocity.copyInto(originalAngularVelocity);

		boolean hasComOffset1 = !asm.compoundLocalCom.isZero();
		if (hasComOffset1) {
			comOffset1.set(asm.compoundLocalCom);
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

		// 1. Sum thrust and torque from root and all glued physical descendants
		totalForce.zero();
		totalTorque.zero();
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(angularVelocity).scale(invDeg);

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
			computeMemberWorldPose(asm, m, position, rotation, memberPos, memberRot, memberCom);
			float mMass = member.getMass();

			if (!mThrust.isZero()) {
				// World velocity at member's COM for thrustVelocity clamping
				compTempVecA.set(memberCom).subtract(com1);
				tempCross.set(w1Rad).cross(compTempVecA);
				memVel.set(velocity).add(tempCross);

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
					totalForce.add(memForce);

					// Off-center thrust generates torque (memberCom - com1) x F about compound COM
					tempCross.set(compTempVecA).cross(memForce);
					if (!tempCross.isZero()) {
						applyAssemblyInverseInertia(tempCross, asm, rotation, tempAngDelta);
						totalTorque.x += tempAngDelta.x * FastMath.TODEGREES;
						totalTorque.y += tempAngDelta.y * FastMath.TODEGREES;
						totalTorque.z += tempAngDelta.z * FastMath.TODEGREES;
					}
				}
			}

			if (!mTorque.isZero()) {
				memTorque.set(mTorque);
				memberRot.rotateVector(memTorque);
				memTorqueVel.set(member.getTorqueVelocity());
				memberRot.rotateVector(memTorqueVel);
				if (memTorqueVel.x > 0 && angularVelocity.x > memTorqueVel.x) {
					memTorque.x = 0;
				} else if (memTorqueVel.x < 0 && angularVelocity.x < memTorqueVel.x) {
					memTorque.x = 0;
				}
				if (memTorqueVel.y > 0 && angularVelocity.y > memTorqueVel.y) {
					memTorque.y = 0;
				} else if (memTorqueVel.y < 0 && angularVelocity.y < memTorqueVel.y) {
					memTorque.y = 0;
				}
				if (memTorqueVel.z > 0 && angularVelocity.z > memTorqueVel.z) {
					memTorque.z = 0;
				} else if (memTorqueVel.z < 0 && angularVelocity.z < memTorqueVel.z) {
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
						applyAssemblyInverseInertia(compTempVecB, asm, rotation, tempAngDelta);
						totalTorque.add(tempAngDelta);
					} else {
						totalTorque.add(memTorque);
					}
				}
			}
		}

		// 2. Gravity (acts at compound COM, zero net gravitational torque about compound COM)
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
			totalForce.z -= world.getGravity();
		}

		// 3. Detect interactions for all solid non-phantom members against all external objects
		dragForceAccum.zero();
		dragTorqueAccum.zero();
		recycleMemberContacts();

		for (int j = 0; j <= lastObjectIndex; j++) {
			WWObject object2 = objects[j];
			if (object2 == null || object2.phantom || object2.deleted) {
				continue;
			}
			GluedAssembly asm2 = getAssemblyFor(object2);
			if (asm2 == asm || object2.isDescendantOf(root)) {
				continue;
			}

			object2.getAbsolutePosition(position2, worldTime);
			boolean loadedRot2 = false;

			for (int m = 0; m < memberCount; m++) {
				WWObject member = asm.members.get(m);
				if (member.phantom || member.deleted) {
					continue;
				}
				computeMemberWorldPose(asm, m, position, rotation, memberPos, memberRot, memberCom);
				float memberExtent = member.extent;
				float maxExtentx = memberExtent + object2.extentx;
				float maxExtenty = memberExtent + object2.extenty;
				float maxExtentz = memberExtent + object2.extentz;
				float px = Math.abs(position2.x - memberPos.x);
				float py = Math.abs(position2.y - memberPos.y);
				float pz = Math.abs(position2.z - memberPos.z);
				if (px > maxExtentx || py > maxExtenty || pz > maxExtentz) {
					continue;
				}
				if (!loadedRot2) {
					object2.getAbsoluteRotation(rotation2, worldTime);
					loadedRot2 = true;
				}

				member.getOverlap(object2, memberPos, memberRot, member.getRotationPoint(), position2, rotation2, worldTime, tempPoint, tempPoint2, overlapPoint, overlapVector);
				object2.getOverlap(member, position2, rotation2, object2.getRotationPoint(), memberPos, memberRot, worldTime, tempPoint, tempPoint2, overlapPoint2, overlapVector2);
				if (overlapVector2.isLongerThan(overlapVector)) {
					overlapVector2.copyInto(overlapVector);
					overlapPoint2.copyInto(overlapPoint);
					overlapVector.scale(-1.0f);
				}

				float cachedRayDepth = -1.0f;
				boolean restingContact = false;
				if (member.solid && object2.solid) {
					WWVector mLocalCom = asm.memberLocalComs.get(m);
					float maxRayDist = memberExtent * 1.05f + mLocalCom.length();
					if (!overlapVector.isZero() && overlapVector.length() <= 0.000002f) {
						overlapVector.zero();
					}
					if (!overlapVector.isZero()) {
						unitOverlapVector.set(overlapVector).normalize();
						float ovProj = (overlapPoint.x - memberCom.x) * unitOverlapVector.x
								+ (overlapPoint.y - memberCom.y) * unitOverlapVector.y
								+ (overlapPoint.z - memberCom.z) * unitOverlapVector.z;
						if (ovProj >= -0.0001f) {
							cachedRayDepth = findSurfaceDistance(member, memberPos, memberCom, memberRot, worldTime, unitOverlapVector, maxRayDist);
							if (cachedRayDepth > 0.0f) {
								probePoint.set(
										memberCom.x + unitOverlapVector.x * cachedRayDepth,
										memberCom.y + unitOverlapVector.y * cachedRayDepth,
										memberCom.z + unitOverlapVector.z * cachedRayDepth
								);
								object2.getPenetration(probePoint, position2, rotation2, worldTime, tempPoint, tempPoint2);
								if (tempPoint2.isLongerThan(overlapVector)) {
									tempPoint2.copyInto(overlapVector);
									probePoint.copyInto(overlapPoint);
								}
							} else {
								suppLocalDir.set(unitOverlapVector);
								memberRot.antirotateVector(suppLocalDir);
								if (member.getSupportPoint(suppLocalDir, suppLocalPt)) {
									memberRot.rotateVector(suppLocalPt);
									suppLocalPt.add(memberPos);
									object2.getPenetration(suppLocalPt, position2, rotation2, worldTime, tempPoint, tempPoint2);
									if (tempPoint2.isLongerThan(overlapVector)) {
										tempPoint2.copyInto(overlapVector);
										suppLocalPt.copyInto(overlapPoint);
									}
								}
							}
						}
					} else {
						ObjectCollision prevCollision = findPreviousCollision(member, object2);
						ObjectCollision revCollision = null;
						if (prevCollision == null || prevCollision.overlapVector.isZero()) {
							prevCollision = null;
							revCollision = findReverseCollision(member, object2);
						}
						if (prevCollision != null || revCollision != null) {
							if (prevCollision != null) {
								prevNormal.set(prevCollision.overlapVector).normalize();
							} else {
								prevNormal.set(revCollision.overlapVector).normalize().negate();
							}
							// Member velocity at memberCom for resting contact check
							compTempVecA.set(memberCom).subtract(com1);
							tempCross.set(w1Rad).cross(compTempVecA);
							memberWorldVel.set(velocity).add(tempCross);
							boolean prevInternal = false;
							if (prevCollision != null && prevCollision.hasLocalOverlapPoint) {
								restCand.set(prevCollision.localOverlapPoint);
								memberRot.rotateVector(restCand);
								restCand.add(memberPos);
								float prevProj = (restCand.x - memberCom.x) * prevNormal.x
										+ (restCand.y - memberCom.y) * prevNormal.y
										+ (restCand.z - memberCom.z) * prevNormal.z;
								prevInternal = (prevProj < -0.0001f);
							}
							if (prevInternal) {
								object2.getPenetration(restCand, position2, rotation2, worldTime, tempPoint, tempPoint2);
								if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
									tempPoint2.copyInto(overlapVector);
									restCand.copyInto(overlapPoint);
								} else {
									getWorldVelocityAt(object2, restCand, worldTime, obj2WorldVel);
									relativeVelocity.set(memberWorldVel).subtract(obj2WorldVel);
									float forceIntoPrev = totalForce.dot(prevNormal);
									float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
									if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormal) >= -restAwayTol) {
										float skin = Math.min(0.005f, 0.02f * memberExtent);
										probeTemp.set(
												restCand.x + prevNormal.x * skin,
												restCand.y + prevNormal.y * skin,
												restCand.z + prevNormal.z * skin
										);
										object2.getPenetration(probeTemp, position2, rotation2, worldTime, tempPoint, tempPoint2);
										if (!tempPoint2.isZero()) {
											overlapVector.set(tempPoint2).normalize().scale(0.0001f);
											restCand.copyInto(overlapPoint);
											restingContact = true;
										}
									}
								}
							} else {
							cachedRayDepth = findSurfaceDistance(member, memberPos, memberCom, memberRot, worldTime, prevNormal, maxRayDist);
							if (cachedRayDepth > 0.0f) {
								probePoint.set(
										memberCom.x + prevNormal.x * cachedRayDepth,
										memberCom.y + prevNormal.y * cachedRayDepth,
										memberCom.z + prevNormal.z * cachedRayDepth
								);
								object2.getPenetration(probePoint, position2, rotation2, worldTime, tempPoint, tempPoint2);
								if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
									tempPoint2.copyInto(overlapVector);
									probePoint.copyInto(overlapPoint);
								} else {
									getWorldVelocityAt(object2, probePoint, worldTime, obj2WorldVel);
									relativeVelocity.set(memberWorldVel).subtract(obj2WorldVel);
									float forceIntoPrev = totalForce.dot(prevNormal);
									float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
									if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormal) >= -restAwayTol) {
										float skin = Math.min(0.005f, 0.02f * memberExtent);
										probeTemp.set(
												probePoint.x + prevNormal.x * skin,
												probePoint.y + prevNormal.y * skin,
												probePoint.z + prevNormal.z * skin
										);
										object2.getPenetration(probeTemp, position2, rotation2, worldTime, tempPoint, tempPoint2);
										if (!tempPoint2.isZero()) {
											overlapVector.set(tempPoint2).normalize().scale(0.0001f);
											probePoint.copyInto(overlapPoint);
											restingContact = true;
										}
									}
								}
							} else {
								buildTangentBasis(prevNormal, prevNormal, restAxis1, restAxis2);
								boolean allowRestSkin = false;
								getWorldVelocityAt(object2, position2, worldTime, obj2WorldVel);
								relativeVelocity.set(memberWorldVel).subtract(obj2WorldVel);
								float forceIntoPrev = totalForce.dot(prevNormal);
								float restAwayTol = Math.max(0.01f, 0.25f * forceIntoPrev * deltaTime);
								if (forceIntoPrev > 0.0f && relativeVelocity.dot(prevNormal) >= -restAwayTol) {
									allowRestSkin = true;
								}
								float skin = Math.min(0.005f, 0.02f * memberExtent);
								float bestRestProj = -Float.MAX_VALUE;
								boolean foundRest = false;

								for (int c = 0; c < 6; c++) {
									boolean validCand = false;
									if (c < 5) {
										if (c == 0) {
											suppLocalDir.set(prevNormal);
										} else if (c == 1) {
											suppLocalDir.set(prevNormal).add(restAxis1.x * 0.02f, restAxis1.y * 0.02f, restAxis1.z * 0.02f);
										} else if (c == 2) {
											suppLocalDir.set(prevNormal).subtract(restAxis1.x * 0.02f, restAxis1.y * 0.02f, restAxis1.z * 0.02f);
										} else if (c == 3) {
											suppLocalDir.set(prevNormal).add(restAxis2.x * 0.02f, restAxis2.y * 0.02f, restAxis2.z * 0.02f);
										} else {
											suppLocalDir.set(prevNormal).subtract(restAxis2.x * 0.02f, restAxis2.y * 0.02f, restAxis2.z * 0.02f);
										}
										memberRot.antirotateVector(suppLocalDir);
										if (member.getSupportPoint(suppLocalDir, restCand)) {
											memberRot.rotateVector(restCand);
											restCand.add(memberPos);
											validCand = true;
										}
									} else if (prevCollision != null && prevCollision.hasLocalOverlapPoint) {
										restCand.set(prevCollision.localOverlapPoint);
										memberRot.rotateVector(restCand);
										restCand.add(memberPos);
										probePoint.set(
												restCand.x - prevNormal.x * 0.001f,
												restCand.y - prevNormal.y * 0.001f,
												restCand.z - prevNormal.z * 0.001f
										);
										member.getPenetration(probePoint, memberPos, memberRot, worldTime, probeTemp, probePen);
										validCand = !probePen.isZero();
									}
									if (!validCand) {
										continue;
									}
									object2.getPenetration(restCand, position2, rotation2, worldTime, tempPoint, tempPoint2);
									if (!tempPoint2.isZero() && tempPoint2.length() > 0.000002f) {
										if (tempPoint2.isLongerThan(overlapVector)) {
											tempPoint2.copyInto(overlapVector);
											restCand.copyInto(overlapPoint);
										}
									} else if (allowRestSkin && overlapVector.isZero()) {
										probeTemp.set(
												restCand.x + prevNormal.x * skin,
												restCand.y + prevNormal.y * skin,
												restCand.z + prevNormal.z * skin
										);
										object2.getPenetration(probeTemp, position2, rotation2, worldTime, tempPoint, tempPoint2);
										if (!tempPoint2.isZero()) {
											float proj = restCand.dot(prevNormal);
											if (!foundRest || proj > bestRestProj) {
												bestRestProj = proj;
												restCand.copyInto(bestRestPoint);
												tempPoint2.copyInto(bestRestPen);
												foundRest = true;
											}
										}
									}
								}
								if (overlapVector.isZero() && foundRest) {
									overlapVector.set(bestRestPen).normalize().scale(0.0001f);
									bestRestPoint.copyInto(overlapPoint);
									restingContact = true;
								}
							}
							}
						}
					}
				}

				if (!overlapVector.isZero()) {
					ObjectCollision collision = collisionPool.obtain(member, object2, overlapVector);
					collision.localOverlapPoint.set(overlapPoint).subtract(memberPos);
					memberRot.antirotateVector(collision.localOverlapPoint);
					collision.hasLocalOverlapPoint = true;
					newCollidedObjects.add(collision);

					if (member.solid && object2.solid) {
						MemberContact mc = obtainMemberContact();
						mc.member = member;
						memberPos.copyInto(mc.memberPos);
						memberRot.copyInto(mc.memberRot);
						memberCom.copyInto(mc.memberCom);
						mc.object2 = object2;
						mc.asm2 = asm2;
						mc.root2 = (asm2 != null) ? asm2.root : object2;
						position2.copyInto(mc.position2);
						position2.copyInto(mc.originalPosition2);
						rotation2.copyInto(mc.rotation2);
						if (asm2 != null) {
							mc.root2.getAbsolutePosition(mc.root2Pos, worldTime);
							mc.root2.getAbsoluteRotation(mc.root2Rot, worldTime);
						} else {
							position2.copyInto(mc.root2Pos);
							rotation2.copyInto(mc.root2Rot);
						}
						overlapPoint.copyInto(mc.overlapPoint);
						overlapVector.copyInto(mc.overlapVector);
						mc.unitNormal.set(overlapVector).normalize();
						mc.cachedRayDepth = cachedRayDepth;
						mc.restingContact = restingContact;
						mc.grouped = false;
						memberContacts.add(mc);
					} else if (member.solid && member.physical) {
						applyFluidBuoyancyAndDrag(
								member, asm.root, asm,
								memberPos, memberRot,
								object2, position2, rotation2,
								asm.hasAnyMass ? asm.totalMass : 0.0f,
								worldTime, deltaTime
						);
					}
				}
			}
		}

		// 4. Non-duplicating depenetration across all collected solid contacts
		int contactCount = memberContacts.size();
		if (contactCount > 0) {
			accumPosDelta.zero();
			for (int c = 0; c < contactCount; c++) {
				MemberContact mc = memberContacts.get(c);
				if (mc.restingContact) {
					continue;
				}
				float mass1 = asm.totalMass;
				float mass2 = (mc.asm2 != null) ? mc.asm2.totalMass : mc.object2.getMass();
				float totalMass = mass1 + mass2;
				float ratio2 = 0.5f;
				if (totalMass > 0.0001f) {
					ratio2 = mass1 / totalMass;
				}
				if (!mc.root2.physical) {
					ratio2 = 0.0f;
				}

				float overlapLen = mc.overlapVector.length();
				tempPoint.zero();
				if (mc.root2.physical) {
					if (ratio2 > 0.0f) {
						computeFreeDirectionForBody(mc.overlapVector, mc.root2, mc.asm2, mc.root2Rot, tempPoint);
						tempPoint.scale(ratio2);
					}
					float shift2AlongN = tempPoint.dot(mc.unitNormal);
					float desiredShift1 = Math.max(0.0f, overlapLen - shift2AlongN);
					float alreadyShifted = -(accumPosDelta.dot(mc.unitNormal));
					float remainingShift1 = Math.max(0.0f, desiredShift1 - alreadyShifted);
					if (remainingShift1 > 0.0f) {
						adjustVector.set(mc.unitNormal).scale(-remainingShift1);
						computeFreeDirectionForBody(adjustVector, asm.root, asm, rotation, freeDir1);
						tempPoint2.set(freeDir1).subtract(adjustVector);
						if (!tempPoint2.isZero()) {
							computeFreeDirectionForBody(tempPoint2, mc.root2, mc.asm2, mc.root2Rot, freeDir2);
							tempPoint.add(freeDir2);
						}
						if (!freeDir1.isZero()) {
							position.add(freeDir1);
							accumPosDelta.add(freeDir1);
							com1.set(position).add(comOffset1);
						}
					}
					if (!tempPoint.isZero()) {
						mc.position2.add(tempPoint);
						mc.root2Pos.add(tempPoint);
						setObjectOrientationFromAbsolute(mc.root2, mc.root2Pos, mc.root2Rot, null, null, worldTime, mc.asm2);
					}
				} else {
					float alreadyShifted = -(accumPosDelta.dot(mc.unitNormal));
					float remainingShift1 = Math.max(0.0f, overlapLen - alreadyShifted);
					if (remainingShift1 > 0.0f) {
						adjustVector.set(mc.unitNormal).scale(remainingShift1);
						position.subtract(adjustVector);
						accumPosDelta.subtract(adjustVector);
						com1.set(position).add(comOffset1);
					}
				}
			}

			// 5. Group coplanar contacts (matching normal and same root2 or both static with matching velocity)
			// and solve each contact group as a unified multi-point contact manifold on the compound body.
			// Resolve dynamic contact groups (pass 0) before static groups (pass 1) so pushed bodies
			// immediately couple dynamic loads with static supports.
			spinDampedRoots.clear();
			for (int groupPass = 0; groupPass < 2; groupPass++) {
				boolean wantDynamic = (groupPass == 0);
				for (int c = 0; c < contactCount; c++) {
					MemberContact seed = memberContacts.get(c);
					if (seed.grouped || seed.root2.physical != wantDynamic) {
						continue;
					}
					groupContacts.clear();
					groupContacts.add(seed);
					seed.grouped = true;
					for (int c2 = c + 1; c2 < contactCount; c2++) {
						MemberContact other = memberContacts.get(c2);
						if (other.grouped) {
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
								groupContacts.add(other);
								other.grouped = true;
							}
						}
					}
					resolveCompoundContactGroup(asm, groupContacts, worldTime, deltaTime);
				}
			}
		}

		// 6. Integrate linear and angular forces and apply root movement/rotation freedoms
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
			tempPoint.set(position).subtract(originalPosition);
			applyMovementFreedom(tempPoint, root, rotation);
			position.set(originalPosition).add(tempPoint);
			applyMovementFreedom(velocity, root, rotation);
		}

		if (root.lastMoveTime == originalLastMoveTime && (!position.equals(originalPosition) || !rotation.equals(originalRotation) || !velocity.equals(originalVelocity) || !angularVelocity.equals(originalAngularVelocity))) {
			if (position.length() > 10000) {
				System.err.println("NewPhysicsThread blew object out of range.  Object: " + root.getName());
			} else {
				if (queueUpdates) {
					queuedUpdates.add(new QueuedUpdate(root, position.clone(), rotation.clone(), velocity.clone(), angularVelocity.clone(), worldTime));
				} else {
					setObjectOrientationFromAbsolute(root, position, rotation, velocity, angularVelocity, worldTime, asm);
				}
			}
		}
	}

	/**
	 * Measures the flat support patch of one contacting member {@code mc} intersected with {@code mc.object2},
	 * expressed as {@code [s1Min, s1Max, s2Min, s2Max]} relative to {@code originalCom1} along {@code (t1, t2)}.
	 * Also writes {@code mc.member}'s outward face normal into {@code memberFaceNormal} and returns its dot product
	 * with {@code unitOverlapVector}.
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
	 * unified multi-point support manifold (PGS normal impact/restitution + coupled ZMP/2x2 friction solver).
	 */
	private void resolveCompoundContactGroup(GluedAssembly asm, ArrayList<MemberContact> group, long worldTime, float deltaTime) {
		WWObject root = asm.root;
		int gSize = group.size();
		MemberContact primary = group.get(0);
		WWObject root2 = primary.root2;
		GluedAssembly asm2 = primary.asm2;

		// Average contact normal across coplanar group
		if (gSize == 1) {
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

		float dMax = dMaxSum / gSize;
		float kineticFriction = kineticFrictionSum / gSize;
		float staticFriction = staticFrictionSum / gSize;
		float restitution = maxRestitution;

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
		float s1Zero;
		float s2Zero;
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

		// 3. Multi-point Projected Gauss-Seidel normal impact / bounce solver
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(angularVelocity).scale(invDeg);
		obj2Velocity.set(root2.getVelocity());
		obj2AngularVelocity.set(root2.getAngularVelocity());
		w2Rad.set(obj2AngularVelocity).scale(invDeg);
		if (hasComOffset2) {
			tempCross2.set(w2Rad).cross(comOffset2);
			obj2Velocity.add(tempCross2);
		}
		obj2SpinVel.set(w2Rad).cross(r2);
		v2Contact.set(obj2Velocity).add(obj2SpinVel);

		float mass1 = Math.max(asm.totalMass, 0.0001f);
		float mass2 = root2.physical ? Math.max((asm2 != null ? asm2.totalMass : root2.getMass()), 0.0001f) : 0.0f;
		float invMass1 = 1.0f / mass1;
		float invMass2 = root2.physical ? (1.0f / mass2) : 0.0f;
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
