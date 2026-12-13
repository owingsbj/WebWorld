package com.gallantrealm.myworld.model.physics;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.model.WWBehavior;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWTorus;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;

import java.util.ArrayList;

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
 */
public class NeonPhysicsThread extends PhysicsThread {

	private static final boolean queueUpdates = false;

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
	private final WWVector frictionVForce = new WWVector();
	private final WWVector frictionAForce = new WWVector();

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
	private final WWVector slipPerp = new WWVector();
	private final WWVector edgeProbeBase = new WWVector();
	private final float[] pgsS1 = new float[4];
	private final float[] pgsS2 = new float[4];
	private final float[] pgsTarget = new float[4];
	private final float[] pgsAcc = new float[4];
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

		WWObject[] objects = world.getObjects();
		int lastObjectIndex = world.lastObjectIndex;
		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject object = objects[i];

			// For physical objects, determine forces upon the object by summing up all forces.
			// Freedom restrictions are applied after all forces have been applied, right before
			// updating the object's position, rotation, velocity, and angular velocity.
			// Only examine physical objects that are also solid. Non-solid (liquid, gas)
			// objects are not influenced by other objects (but do influence other objects
			// by being tested in the inner loop below).
			if (object != null && object.physical && !object.deleted) {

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

				// - Next, apply interactions of other objects that overlap the physical object
				float objectExtent = object.extent;
				for (int j = 0; j <= lastObjectIndex; j++) {
					WWObject object2 = objects[j];
					if (object2 != null && !object2.phantom && object2 != object && !object2.deleted && !object2.isDescendantOf(object)) {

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
								} else {
									// If discrete edge points missed on this step, check along the previous step's contact normal
									ObjectCollision prevCollision = findPreviousCollision(object, object2);
									if (prevCollision != null && !prevCollision.overlapVector.isZero()) {
										prevNormal.set(prevCollision.overlapVector).normalize();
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
												relativeVelocity.set(velocity).subtract(object2.getVelocity());
												if (relativeVelocity.dot(prevNormal) >= -0.01f && totalForce.dot(prevNormal) > 0.0f) {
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
											relativeVelocity.set(velocity).subtract(object2.getVelocity());
											if (relativeVelocity.dot(prevNormal) >= -0.01f && totalForce.dot(prevNormal) > 0.0f) {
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
												} else if (prevCollision.hasLocalOverlapPoint) {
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

							if (!overlapVector.isZero()) {

								ObjectCollision collision = collisionPool.obtain(object, object2, overlapVector);
								collision.localOverlapPoint.set(overlapPoint).subtract(position);
								rotation.antirotateVector(collision.localOverlapPoint);
								collision.hasLocalOverlapPoint = true;
								newCollidedObjects.add(collision);

								// Determine forces based on elasticity
								unitOverlapVector.set(overlapVector).normalize();
								position2.copyInto(originalPosition2);

								// Adjust positions if solid vs solid (skip for flush resting contact)
								if (object.solid && object2.solid && !restingContact) {
									// move objects away from each other based on mass
									float mass1 = object.getMass();
									float mass2 = object2.getMass();
									float totalMass = mass1 + mass2;
									float ratio1 = 0.5f;
									float ratio2 = 0.5f;
									if (totalMass > 0.0001f) {
										ratio1 = mass2 / totalMass;
										ratio2 = mass1 / totalMass;
									}
									if (!object2.physical) {
										ratio1 = 1.0f;
										ratio2 = 0.0f;
									}
									
									adjustVector.set(overlapVector).scale(ratio1);
									
									// Adjust object1
									position.subtract(adjustVector);
									com1.set(position).add(comOffset1);

									// Adjust object2 immediately so they fully separate
									if (object2.physical && ratio2 > 0) {
										tempPoint.set(overlapVector).scale(ratio2);
										applyMovementFreedom(tempPoint, object2, rotation2);
										if (!tempPoint.isZero()) {
											position2.add(tempPoint);
											object2.setOrientation(position2, rotation2, null, null, worldTime);
										}
									}
								}

								// --- APPLY PHYSICS BASED ON SOLID STATE ---
								// 1. Solid vs Solid
								if (object.solid && object2.solid) {
									resolveSolidContact(object, object2, worldTime, deltaTime, cachedRayDepth, restingContact);
								}
								// 2. Object1 Solid vs Object2 Liquid/Gas
								else if (object.solid && !object2.solid) {
									// buoyancy on object1 (Archimedes' principle: buoyant force equals weight of displaced fluid)
									// fluid density increases exponentially with depth (barometric pressure law under gravity)
									if (object2.getDensity() > 0.0 && object.getDensity() > 0.0 && object.size.z > 0.0f) {
										float objTop = position.z + object.size.z / 2.0f;
										float objBottom = position.z - object.size.z / 2.0f;
										float liquidTop = position2.z + object2.size.z / 2.0f;
										float liquidBottom = position2.z - object2.size.z / 2.0f;

										float subTop = Math.min(objTop, liquidTop);
										float subBottom = Math.max(objBottom, liquidBottom);
										float submergedHeight = Math.max(0.0f, subTop - subBottom);

										if (submergedHeight > 0.0f) {
											float subMid = (subTop + subBottom) / 2.0f;
											float depth = Math.max(0.0f, liquidTop - subMid);
											float exponent = (float) Math.min(20.0, 0.0000325f * world.getGravity() * depth);
											float effectiveLiquidDensity = (float) (object2.getDensity() * Math.exp(exponent));

											float submergedFraction = Math.min(1.0f, submergedHeight / object.size.z);
											float buoyancyAccel = world.getGravity() * (effectiveLiquidDensity / object.getDensity()) * submergedFraction;
											totalForce.z += buoyancyAccel;
										}
									}

									// solid-in-liquid/gas friction
									float friction = FastMath.min(object.friction, object2.friction);
									if (friction > 0) {
										frictionVForce.set(object2.getVelocity()).subtract(velocity).scale(10 * friction);
										totalForce.add(frictionVForce);

										frictionAForce.zero().subtract(angularVelocity).scale(10 * friction);
										totalTorque.add(frictionAForce);
									}
								}
								// 3. Object1 Liquid/Gas vs Object2 Solid
								else if (!object.solid && object2.solid) {
									// In full N^2 loop, this is handled when object2 is the outer loop (if it's physical)
								}
							} // if overlapping
						} // if near each other

					} // if object != object2
				} // for object2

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
							object.setOrientation(position, rotation, velocity, angularVelocity, worldTime);
						}
					}
				}

//				} // synchronize object

			} // if physical

		} // for object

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
	 * Resolves solid-vs-solid normal reaction, restitution, restoring support torque, and Coulomb friction
	 * (both static and kinetic) in a coupled impulse-based formulation.
	 */
	private void resolveSolidContact(WWObject object, WWObject object2, long worldTime, float deltaTime, float cachedRayDepth, boolean restingContact) {
		// 1. Cancel external force component pushing into the surface and record normal reaction acceleration
		float forceIntoSurface = totalForce.dot(unitOverlapVector);
		float normalAccel = 0.0f;
		if (forceIntoSurface > 0.0f) {
			normalAccel = forceIntoSurface;
			repelForce.set(unitOverlapVector).scale(-forceIntoSurface);
			totalForce.add(repelForce);
		}

		// Remaining tangential acceleration (e.g., gravity component down a slope + tangential thrust)
		normalForceComponent.set(unitOverlapVector).scale(totalForce.dot(unitOverlapVector));
		tangentialForce.set(totalForce).subtract(normalForceComponent);

		// 2. Measure generic contact support geometry (lever arm and flat support intervals intersected with object2)
		r1.set(overlapPoint).subtract(originalCom1);
		object2.getCenterOfMass(localCom2);
		boolean hasComOffset2 = !localCom2.isZero();
		if (hasComOffset2) {
			comOffset2.set(localCom2);
			rotation2.rotateVector(comOffset2);
			com2.set(position2).add(comOffset2);
			originalCom2.set(originalPosition2).add(comOffset2);
		} else {
			comOffset2.zero();
			com2.set(position2);
			originalCom2.set(originalPosition2);
		}
		r2.set(overlapPoint).subtract(com2);
		float dOv = r1.dot(unitOverlapVector);
		float dRay = cachedRayDepth;
		float maxDist1 = object.extent * 1.05f + comOffset1.length();
		if (dRay < 0.0f) {
			dRay = findSurfaceDistance(object, originalPosition, originalCom1, originalRotation, worldTime, unitOverlapVector, maxDist1);
		}
		float dMax = Math.max(dOv, Math.max(dRay, 0.0f));
		float overlapLen = overlapVector.length();
		float dSurface = dOv - overlapLen;

		// Inspect object's outward surface normal along the center ray (or near overlapPoint when hollow/torus)
		float faceNormalDot;
		if (dRay > 0.0f) {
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
		if (dRay > 0.0f) {
			centerRayNearContact = dRay >= dMax - 0.015f * Math.max(dMax, 0.01f) || dRay >= dSurface;
			centerCheckDepth = Math.max(dOv, dRay);
		} else {
			float dFace = r1.dot(faceNormal);
			float dCenterAlongN = (faceNormalDot > 0.5f && dFace > 0.0f) ? (dFace / faceNormalDot) : -1.0f;
			centerRayNearContact = dCenterAlongN > 0.0f && (dCenterAlongN >= dMax - 0.015f * Math.max(dMax, 0.01f) || dCenterAlongN >= dSurface);
			centerCheckDepth = (dCenterAlongN > 0.0f) ? Math.max(dOv, dCenterAlongN) : dOv;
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

		// Build orthonormal tangent basis (t1, t2) aligned with tangential force, relative velocity, face tilt,
		// tipping spin, supporting edge normal (for overhangs/fulcrums), or lever arm
		if (tangentialForce.length() > 0.0001f) {
			buildTangentBasis(unitOverlapVector, tangentialForce, t1, t2);
		} else {
			relativeVelocity.set(velocity).subtract(object2.getVelocity());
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

		// Anchor point on the support patch closest to the center-of-mass projection
		float s1Zero = Math.max(s1Min, Math.min(s1Max, 0.0f));
		float s2Zero = Math.max(s2Min, Math.min(s2Max, 0.0f));
		rAnchor.set(
				unitOverlapVector.x * dMax + t1.x * s1Zero + t2.x * s2Zero,
				unitOverlapVector.y * dMax + t1.y * s1Zero + t2.y * s2Zero,
				unitOverlapVector.z * dMax + t1.z * s1Zero + t2.z * s2Zero
		);

		// 3. Multi-point Projected Gauss-Seidel normal impact / bounce solver over support patch extremes
		float invDeg = 1.0f / FastMath.TODEGREES;
		w1Rad.set(angularVelocity).scale(invDeg);
		obj2Velocity.set(object2.getVelocity());
		obj2AngularVelocity.set(object2.getAngularVelocity());
		w2Rad.set(obj2AngularVelocity).scale(invDeg);
		if (hasComOffset2) {
			tempCross2.set(w2Rad).cross(comOffset2);
			obj2Velocity.add(tempCross2);
		}
		obj2SpinVel.set(w2Rad).cross(r2);
		v2Contact.set(obj2Velocity).add(obj2SpinVel);

		float mass1 = Math.max(object.getMass(), 0.0001f);
		float mass2 = object2.physical ? Math.max(object2.getMass(), 0.0001f) : 0.0f;
		float invMass1 = 1.0f / mass1;
		float invMass2 = object2.physical ? (1.0f / mass2) : 0.0f;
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
		boolean allowSettleClamp = (dRay > 0.0f || hasFlatSupport);
		if (object instanceof WWTorus) {
			probeTemp.set(0.0f, 0.0f, 1.0f);
			originalRotation.rotateVector(probeTemp);
			float zDot = probeTemp.dot(unitOverlapVector);
			if (Math.abs(zDot) > 0.99f) {
				if (zDot < 0.0f) {
					probeTemp.negate();
					zDot = -zDot;
				}
				settleNormal.set(probeTemp);
				settleNormalDot = zDot;
				allowSettleClamp = true;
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
				if (object2.physical) {
					tempCross2.set(r2).cross(unitOverlapVector);
					applyInverseInertia(tempCross2, object2, rotation2, tempInvInertia2);
					rotTerm2 = tempCross2.dot(tempInvInertia2);
				}

				float denom = invMass1 * (1.0f + rotTerm1) + invMass2 * (1.0f + rotTerm2);
				if (denom > 0.00001f) {
					float jSym = (minNeeded / denom) * invMass1;
					float jEach = jSym / numPts;
					for (int k = 0; k < numPts; k++) {
						pgsAcc[k] = jEach;
					}
					velocity.x -= jSym * unitOverlapVector.x;
					velocity.y -= jSym * unitOverlapVector.y;
					velocity.z -= jSym * unitOverlapVector.z;
					if (rotTerm1 > 0.0f) {
						angularVelocity.x -= jSym * tempInvInertia.x * FastMath.TODEGREES;
						angularVelocity.y -= jSym * tempInvInertia.y * FastMath.TODEGREES;
						angularVelocity.z -= jSym * tempInvInertia.z * FastMath.TODEGREES;
						w1Rad.set(angularVelocity).scale(invDeg);
					}
					if (object2.physical) {
						float jSym2 = jSym * mass1 * invMass2;
						obj2Velocity.x += jSym2 * unitOverlapVector.x;
						obj2Velocity.y += jSym2 * unitOverlapVector.y;
						obj2Velocity.z += jSym2 * unitOverlapVector.z;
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
					if (object2.physical) {
						tempCross2.set(r2).cross(unitOverlapVector);
						applyInverseInertia(tempCross2, object2, rotation2, tempInvInertia2);
						rotTerm2 = tempCross2.dot(tempInvInertia2);
					}

					float denom = invMass1 * (1.0f + rotTerm1) + invMass2 * (1.0f + rotTerm2);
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

					velocity.x -= appliedJ1 * unitOverlapVector.x;
					velocity.y -= appliedJ1 * unitOverlapVector.y;
					velocity.z -= appliedJ1 * unitOverlapVector.z;

					if (rotTerm1 > 0.0f) {
						angularVelocity.x -= appliedJ1 * tempInvInertia.x * FastMath.TODEGREES;
						angularVelocity.y -= appliedJ1 * tempInvInertia.y * FastMath.TODEGREES;
						angularVelocity.z -= appliedJ1 * tempInvInertia.z * FastMath.TODEGREES;
						w1Rad.set(angularVelocity).scale(invDeg);
					}

					if (object2.physical) {
						float appliedJ2 = appliedJ1 * mass1 * invMass2;
						obj2Velocity.x += appliedJ2 * unitOverlapVector.x;
						obj2Velocity.y += appliedJ2 * unitOverlapVector.y;
						obj2Velocity.z += appliedJ2 * unitOverlapVector.z;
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

		// 4 & 5. Coupled Coulomb Friction and Support-Patch Normal Torque (Zero Moment Point + 2x2 Pivot Solver)
		float friction = FastMath.min(object.friction, object2.friction);
		float jnForce = normalAccel * deltaTime;
		float jnTotal = jnImpact + jnForce;
		boolean appliedSlipAndNormal = false;

		if (friction > 0.0f) {
			// Dampen twisting spin around the contact normal without affecting rolling spin
			float normalSpin = angularVelocity.dot(unitOverlapVector);
			float spinScale = Math.max(0.0f, 1.0f - 10.0f * friction * deltaTime);
			float spinReduction = (1.0f - spinScale) * normalSpin;
			angularVelocity.x -= spinReduction * unitOverlapVector.x;
			angularVelocity.y -= spinReduction * unitOverlapVector.y;
			angularVelocity.z -= spinReduction * unitOverlapVector.z;
			w1Rad.set(angularVelocity).scale(invDeg);

			if (jnTotal > 0.0f) {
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
					slipDir.set(vTangential).scale(1.0f / slipSpeed);
					slipPerp.set(unitOverlapVector).cross(slipDir).normalize();

					// Project support rectangle [s1Min, s1Max] x [s2Min, s2Max] onto slipDir and slipPerp
					float a1 = slipDir.dot(t1);
					float a2 = slipDir.dot(t2);
					float sSlipMax = Math.max(a1 * s1Min, a1 * s1Max) + Math.max(a2 * s2Min, a2 * s2Max);
					float sSlipMin = Math.min(a1 * s1Min, a1 * s1Max) + Math.min(a2 * s2Min, a2 * s2Max);

					float b1 = slipPerp.dot(t1);
					float b2 = slipPerp.dot(t2);
					float sPerpMax = Math.max(b1 * s1Min, b1 * s1Max) + Math.max(b2 * s2Min, b2 * s2Max);
					float sPerpMin = Math.min(b1 * s1Min, b1 * s1Max) + Math.min(b2 * s2Min, b2 * s2Max);

					// Exact remaining normal-reaction moment budget along slipDir after Step 3
					float mAlready = a1 * mImpact1 + a2 * mImpact2;
					float dMMin = sSlipMin * jnTotal - mAlready;
					float dMMax = sSlipMax * jnTotal - mAlready;

					float maxFrictionImpulse = friction * jnTotal;
					float jtTrans = Math.min(slipSpeed, maxFrictionImpulse);
					float dMReq = dMax * jtTrans;

					boolean offCenterPivot = (sSlipMin > 0.0001f || sSlipMax < -0.0001f);

					if (pitchRollLocked || (!offCenterPivot && dMReq >= dMMin && dMReq <= dMMax)) {
						// Pitch/roll locked or flat support base balances friction's tipping torque: pure static hold or non-rolling slide
						velocity.x -= jtTrans * slipDir.x;
						velocity.y -= jtTrans * slipDir.y;
						velocity.z -= jtTrans * slipDir.z;
					} else {
						rollAxis.set(slipDir).cross(unitOverlapVector);
						float rollAxisLen = rollAxis.length();
						if (rollAxisLen > 0.0001f) {
							rollAxis.scale(1.0f / rollAxisLen);
							applyInverseInertia(rollAxis, object, originalRotation, tempInvInertia);
							float invI = rollAxis.dot(tempInvInertia);

							float deltaJn = 0.0f;
							float jt;
							float netAngImpulse;

							if (offCenterPivot) {
								// Exact coupled 2x2 normal + friction pivot solver at off-center edge/corner sEff
								float sEff = (sSlipMin > 0.0001f) ? sSlipMin : sSlipMax;
								float vPnFree = relNormal + jnForce;
								float jnEdge;
								if (vPnFree <= 0.0f) {
									jnEdge = 0.0f;
									float maxF0 = friction * jnImpact;
									float wt0 = 1.0f + dMax * dMax * invI;
									jt = Math.max(-maxF0, Math.min(maxF0, slipSpeed / wt0));
								} else {
									float aNN = 1.0f + sEff * sEff * invI;
									float aTT = 1.0f + dMax * dMax * invI;
									float aNT = sEff * dMax * invI;
									float det = 1.0f + (sEff * sEff + dMax * dMax) * invI;
									jnEdge = (aTT * vPnFree + aNT * slipSpeed) / det;
									jt = (aNT * vPnFree + aNN * slipSpeed) / det;

									if (jnEdge < 0.0f) {
										jnEdge = 0.0f;
										float maxF0 = friction * jnImpact;
										jt = Math.max(-maxF0, Math.min(maxF0, slipSpeed / aTT));
									} else {
										float maxF = friction * (jnImpact + jnEdge);
										if (jt > maxF) {
											float slipDenom = aNN - friction * aNT;
											if (slipDenom > 0.1f) {
												jnEdge = Math.max(0.0f, (vPnFree + friction * aNT * jnImpact) / slipDenom);
												jt = friction * (jnImpact + jnEdge);
											} else {
												jnEdge = vPnFree / aNN;
												jt = Math.min(slipSpeed, friction * (jnImpact + jnEdge));
											}
										} else if (jt < -maxF) {
											float slipDenom = aNN + friction * aNT;
											if (slipDenom > 0.1f) {
												jnEdge = Math.max(0.0f, (vPnFree - friction * aNT * jnImpact) / slipDenom);
												jt = -friction * (jnImpact + jnEdge);
											} else {
												jnEdge = vPnFree / aNN;
												jt = -Math.min(Math.abs(slipSpeed), friction * (jnImpact + jnEdge));
											}
										}
									}
								}
								// Adjust normal velocity relative to Step 1's pre-cancelled jnForce
								deltaJn = jnEdge - jnForce;
								netAngImpulse = dMax * jt - sEff * jnEdge;
							} else {
								// Rolling curved surface (dM = 0) or flat base exceeding tipping limit (dM = dMMax)
								float dM = Math.max(dMMin, Math.min(dMMax, dMReq));
								float wt = 1.0f + dMax * dMax * invI;
								float jtRoll = (slipSpeed + dMax * invI * dM) / wt;
								jt = Math.max(0.0f, Math.min(jtRoll, maxFrictionImpulse));
								netAngImpulse = dMax * jt - dM;
							}

							velocity.x -= deltaJn * unitOverlapVector.x + jt * slipDir.x;
							velocity.y -= deltaJn * unitOverlapVector.y + jt * slipDir.y;
							velocity.z -= deltaJn * unitOverlapVector.z + jt * slipDir.z;

							if (Math.abs(netAngImpulse) > 0.00001f && invI > 0.0f) {
								tempAngImpulse.set(rollAxis).scale(netAngImpulse);
								applyInverseInertia(tempAngImpulse, object, originalRotation, tempAngDelta);
								if (allowSettleClamp) {
									clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
								}
								angularVelocity.x += tempAngDelta.x * FastMath.TODEGREES;
								angularVelocity.y += tempAngDelta.y * FastMath.TODEGREES;
								angularVelocity.z += tempAngDelta.z * FastMath.TODEGREES;
								w1Rad.set(angularVelocity).scale(invDeg);
							}
						} else {
							velocity.x -= jtTrans * slipDir.x;
							velocity.y -= jtTrans * slipDir.y;
							velocity.z -= jtTrans * slipDir.z;
						}
					}

					// Apply orthogonal off-center resting normal torque along slipPerp if CM lies outside [sPerpMin, sPerpMax]
					if (!pitchRollLocked) {
						float sPerpZero = Math.max(sPerpMin, Math.min(sPerpMax, 0.0f));
						if (jnForce > 0.0f && Math.abs(sPerpZero) > 0.0001f) {
							rNormalOffset.set(slipPerp).scale(sPerpZero);
							tempCross.set(rNormalOffset).cross(unitOverlapVector);
							applyInverseInertia(tempCross, object, originalRotation, tempInvInertia);
							float rotTerm = tempCross.dot(tempInvInertia);
							float jnCorner = jnForce / (1.0f + rotTerm);
							tempAngDelta.set(tempInvInertia).scale(-jnCorner);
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
			float deltaJn = jnCorner - jnForce;
			velocity.x -= deltaJn * unitOverlapVector.x;
			velocity.y -= deltaJn * unitOverlapVector.y;
			velocity.z -= deltaJn * unitOverlapVector.z;
			tempAngDelta.set(tempInvInertia).scale(-jnCorner);
			if (allowSettleClamp) {
				clampFlatFaceSettling(tempAngDelta, w1Rad, settleNormalDot, deltaTime);
			}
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
			applyRotationFreedom(obj2AngularVelocity, object2, rotation2);
			if (hasComOffset2) {
				w2Rad.set(obj2AngularVelocity).scale(invDeg);
				tempCross2.set(w2Rad).cross(comOffset2);
				obj2Velocity.subtract(tempCross2);
			}
			applyMovementFreedom(obj2Velocity, object2, rotation2);
			object2.setOrientation(position2, rotation2, obj2Velocity, obj2AngularVelocity, worldTime);
		}
	}
}
