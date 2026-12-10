package com.gallantrealm.myworld.model.physics;

import java.util.ArrayList;
import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.model.WWBehavior;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;

/**
 * This thread performs updates to the world according to physical properties. This involves detecting collision and forces between objects and adjusting the position, orientation, velocity and angular velocity to match.
 * <p>
 * Note that this thread does not actually handle moving or rotating objects due to their own velocity and angular velocity. That is handled within WWObject itself.
 * <p>
 * This is the "New" version of physics. It mimics real world more precisely. In particular, it applies thrust and torque first, before other forces are determined. This causes the thrust and torque to be limited by other forces, such as
 * what occurs in the real world.
 */
public class NewPhysicsThread extends PhysicsThread {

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
	private final WWVector forceVector = new WWVector();
	private final WWVector force2Vector = new WWVector();
	private final WWVector mirrorVector = new WWVector();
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
	private final WWVector antiForceVector = new WWVector();
	private final WWVector unitVelocity = new WWVector();
	private final WWVector combinedVector = new WWVector();
	private final WWVector repelForce = new WWVector();
	private final WWVector leverArm = new WWVector();
	private final WWVector impactForce = new WWVector();
	private final WWVector impactTorque = new WWVector();

	private final WWVector r1 = new WWVector();
	private final WWVector r2 = new WWVector();
	private final WWVector spinVel = new WWVector();
	private final WWVector obj2SpinVel = new WWVector();
	private final WWVector surfaceVelocity = new WWVector();
	private final WWVector surfaceVelocity2 = new WWVector();
	private final WWVector relativeSurfaceVelocity = new WWVector();
	private final WWVector frictionForce = new WWVector();
	private final WWVector rollingTorque = new WWVector();
	private final WWVector normalForceComponent = new WWVector();
	private final WWVector tangentialForce = new WWVector();
	private final WWVector frictionVForce = new WWVector();
	private final WWVector frictionAForce = new WWVector();
	private final WWVector w1Rad = new WWVector();
	private final WWVector w2Rad = new WWVector();
	private final WWVector v2Contact = new WWVector();
	private final WWVector tempCross = new WWVector();
	private final WWVector tempInvInertia = new WWVector();

	int slideStyle;

	public NewPhysicsThread(WWWorld world, int iterationTime, int slideStyle) {
		super(world, iterationTime);
		this.slideStyle = slideStyle;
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

							if (!overlapVector.isZero()) {

								ObjectCollision collision = collisionPool.obtain(object, object2, overlapVector);
								newCollidedObjects.add(collision);

								// Determine forces based on elasticity
								unitOverlapVector.set(overlapVector).normalize();

								// Adjust positions if solid vs solid
								if (object.solid && object2.solid) {
									// move objects away from each other based on mass
									float mass1 = object.density * object.size.x * object.size.y * object.size.z;
									float mass2 = object2.density * object2.size.x * object2.size.y * object2.size.z;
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
									
									if (FastMath.avg(object.elasticity, object2.elasticity) > 0.0) { 
										// bounce both objects off of each other
										if (object2.physical) {
											float objectMass = object.density * object.size.x * object.size.y * object.size.z;
											float object2Mass = object2.density * object2.size.x * object2.size.y * object2.size.z;
											
											forceVector.set(velocity).scale(objectMass);
											force2Vector.set(object2.getVelocity()).scale(object2Mass);
											WWVector totalForceVector = forceVector.add(force2Vector);
											
											mirrorVector.set(unitOverlapVector);
											mirrorVector.scale(-1.0f);
											WWVector mirrorForceVector = totalForceVector.reflect(mirrorVector);
											float elasticity = FastMath.avg(object.elasticity, object2.elasticity);
											
											// Apply to object1
											velocity.x = mirrorForceVector.x * elasticity;
											velocity.y = mirrorForceVector.y * elasticity;
											velocity.z = mirrorForceVector.z * elasticity;
											angularVelocity.scale(elasticity);
											
										} else { // simple bounce-back from a non-physical object (e.g. a wall or a moving bat)
											float elasticity = Math.max(object.elasticity, object2.elasticity);
											
											// Start with the physical object's velocity relative to the non-physical object
											relativeVelocity.set(velocity).subtract(object2.getVelocity());
											
											// Reflect that relative velocity off the surface
											mirrorVector.set(unitOverlapVector).scale(-1.0f);
											relativeVelocity.reflect(mirrorVector).scale(elasticity);
											
											// Add the non-physical object's velocity back to impart energy (the "bat" hitting the "ball")
											velocity.set(relativeVelocity).add(object2.getVelocity());
											angularVelocity.scale(elasticity);
										}
									} else { 
										// slide on the object
										if (slideStyle == 0) { // used in rtr
											antiForceVector.set(unitOverlapVector).scale(0.99f).scale(-totalForce.length());
											totalForce.add(antiForceVector);
											velocity.scale(1.0f, 1.0f, 1.0f - Math.abs(unitOverlapVector.z));

										} else if (slideStyle == 1) { // used in bonkers
											unitVelocity.set(velocity).normalize();
											combinedVector.set(unitVelocity).add(unitOverlapVector);
											float repelMag = 1.0f - combinedVector.length();
											repelForce.set(unitOverlapVector).scale(velocity.length() / deltaTime * repelMag);
											totalForce.add(repelForce);

										} else if (slideStyle == 2) { // most recent (best?)

											// 1. Cancel contact-point velocity (v_cm + w x r) into the surface
											// using single-point normal impulse so spinning/tilted corners are
											// braked and generate restoring torque even when elasticity == 0.
											r1.set(overlapPoint).subtract(originalPosition);
											r2.set(overlapPoint).subtract(position2);
											float invDeg = 1.0f / FastMath.TODEGREES;
											w1Rad.set(angularVelocity).scale(invDeg);
											w2Rad.set(object2.getAngularVelocity()).scale(invDeg);
											obj2SpinVel.set(w2Rad).cross(r2);
											v2Contact.set(object2.getVelocity()).add(obj2SpinVel);
											float vCmN = (velocity.x - v2Contact.x) * unitOverlapVector.x
													+ (velocity.y - v2Contact.y) * unitOverlapVector.y
													+ (velocity.z - v2Contact.z) * unitOverlapVector.z;
											tempCross.set(r1).cross(unitOverlapVector);
											float vContactN = vCmN + w1Rad.dot(tempCross);
											if (vContactN > 0.0f) {
												applyInverseInertia(tempCross, object, originalRotation, tempInvInertia);
												float rotTerm = tempCross.dot(tempInvInertia);
												float dj = vContactN / (1.0f + rotTerm);
												velocity.x -= dj * unitOverlapVector.x;
												velocity.y -= dj * unitOverlapVector.y;
												velocity.z -= dj * unitOverlapVector.z;
												if (rotTerm > 0.0f) {
													angularVelocity.x -= dj * tempInvInertia.x * FastMath.TODEGREES;
													angularVelocity.y -= dj * tempInvInertia.y * FastMath.TODEGREES;
													angularVelocity.z -= dj * tempInvInertia.z * FastMath.TODEGREES;
												}
											}

											// 2. Cancel force (gravity, thrust) into the surface (Normal Force)
											float forceIntoSurface = totalForce.dot(unitOverlapVector);
											if (forceIntoSurface > 0) {
												repelForce.set(unitOverlapVector).scale(-forceIntoSurface);
												totalForce.add(repelForce);
											}
											
										}
									}

									// Adjust angular velocity due to the collision.  This logic assumes the center of mass of the object
									// is in the middle of the object.  It then tries to determine how much angular force is applied to the
									// object due to the amount of impact (which is relative to the size of the overlap vector) torquing the overlap
									// point around that center of mass.

									// 1. The lever arm (r): vector FROM the center of mass TO the overlap point.
									leverArm.set(overlapPoint).subtract(originalPosition);

									// 2. The impact force (F): spring force proportional to object mass and overlap penetration.
									float objectMass = object.density * object.size.x * object.size.y * object.size.z;
									impactForce.set(overlapVector).scale(-objectMass);

									// 3. Torque = r x F
									impactTorque.set(leverArm).cross(impactForce).scale(FastMath.TODEGREES);

									// 4. Convert Torque (r x F) to Angular Acceleration by dividing by Moment of Inertia (I = mass * 0.5 * extentSq)
									float extentSq = object.extent * object.extent;
									float elasticity = Math.max(object.elasticity, object2.elasticity);
									if (objectMass > 0.0001f && extentSq > 0.0001f) {
										float momentOfInertia = objectMass * 0.5f * extentSq;
										impactTorque.scale(elasticity / momentOfInertia);
										totalTorque.add(impactTorque);
									}

									// TODO implement physics of tops for object2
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
								}
								// 3. Object1 Liquid/Gas vs Object2 Solid
								else if (!object.solid && object2.solid) {
									// In full N^2 loop, this is handled when object2 is the outer loop (if it's physical)
								}

								// Friction
								float friction = FastMath.min(object.friction, object2.friction);
								if (friction > 0) {
									if (object.solid && object2.solid) {
										// Solid-against-solid friction
											
										// Calculate the lever arm (radius) from the center of mass DOWN to the contact point
										r1.set(overlapPoint).subtract(originalPosition);

										// Calculate the relative linear velocity of the surfaces in contact
										// The surface velocity is the linear velocity PLUS the velocity contributed by the spin: v + (w x r)
										// We must convert the engine's degrees/sec angular velocity back to radians/sec for the math
										spinVel.set(angularVelocity).scale(1.0f / FastMath.TODEGREES).cross(r1);
										surfaceVelocity.set(velocity).add(spinVel);

										// We compare this against the other object's surface velocity
										r2.set(overlapPoint).subtract(position2);
										obj2SpinVel.set(object2.getAngularVelocity()).scale(1.0f / FastMath.TODEGREES).cross(r2);
										surfaceVelocity2.set(object2.getVelocity()).add(obj2SpinVel);

										relativeSurfaceVelocity.set(surfaceVelocity).subtract(surfaceVelocity2);

										// The friction force pushes back against the slipping surface!
										// If the block is spinning, but not moving (like a car tire burning out),
										// relativeSurfaceVelocity is high. The friction force will push forward,
										// which ACCELERATES the block linearly!
										frictionForce.set(relativeSurfaceVelocity).scale(-2.5f * friction);
										totalForce.add(frictionForce);

										// Apply friction only to angular velocity inline with the penetration (normal/twisting), without slowing rolling rotation
										float normalSpin = angularVelocity.dot(unitOverlapVector);
										float spinScale = Math.max(0.0f, 1.0f - 10.0f * friction * deltaTime);
										float spinReduction = (1.0f - spinScale) * normalSpin;
										angularVelocity.x -= spinReduction * unitOverlapVector.x;
										angularVelocity.y -= spinReduction * unitOverlapVector.y;
										angularVelocity.z -= spinReduction * unitOverlapVector.z;

										// Calculate the resulting Rolling Torque (from the friction force pushing on the bottom of the block)
										// Torque is the cross product of the lever arm and the force (T = r x F)
										rollingTorque.set(r1).cross(frictionForce).scale(FastMath.TODEGREES);
										float extentSq = object.extent * object.extent;
										if (extentSq > 0.0001f) {
											rollingTorque.scale(1.0f / (0.5f * extentSq));
										}
										totalTorque.add(rollingTorque);

										// Simulate static friction: removing contribution to totalForce and forcing velocity to equal object2's velocity
										normalForceComponent.set(unitOverlapVector).scale(totalForce.dot(unitOverlapVector));
										tangentialForce.set(totalForce).subtract(normalForceComponent);
										if (relativeSurfaceVelocity.length() < 10 * friction && tangentialForce.length() < 10 * friction) {
											totalForce.zero();
											velocity.subtract(relativeSurfaceVelocity);

											// Static friction at the contact point converts tangential force into rolling torque
											rollingTorque.set(r1).cross(tangentialForce).scale(-FastMath.TODEGREES);
											if (extentSq > 0.0001f) {
												rollingTorque.scale(1.0f / (0.5f * extentSq));
											}
											totalTorque.add(rollingTorque);
										}

									} else if (object.solid && !object2.solid) {
										// solid-in-liquid/gas friction
										frictionVForce.set(object2.getVelocity()).subtract(velocity).scale(10 * friction);
										totalForce.add(frictionVForce);

										frictionAForce.zero().subtract(angularVelocity).scale(10 * friction);
										totalTorque.add(frictionAForce);
									} else if (!object.solid && object2.solid && object2.physical) {
										// Handled in outer loop when object2 is processed
									}

								}	// if friction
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
				if (!object.freedomMoveX || !object.freedomMoveY || !object.freedomMoveZ) {
					tempPoint.set(position).subtract(originalPosition);
					applyMovementFreedom(tempPoint, object, rotation);
					position.set(originalPosition).add(tempPoint);
					applyMovementFreedom(velocity, object, rotation);
				}
				applyRotationFreedom(angularVelocity, object, rotation);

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
	 * Uses the generic bounding dimensions of the object rotated by its orientation, with zero inverse inertia
	 * along locked rotational freedom axes.
	 */
	private void applyInverseInertia(WWVector vec, WWObject object, WWQuaternion rot, WWVector out) {
		out.set(vec);
		if (out.isZero()) {
			return;
		}
		rot.antirotateVector(out);
		float sx2 = object.size.x * object.size.x;
		float sy2 = object.size.y * object.size.y;
		float sz2 = object.size.z * object.size.z;
		float kx = Math.max((sy2 + sz2) / 12.0f, 0.0001f);
		float ky = Math.max((sx2 + sz2) / 12.0f, 0.0001f);
		float kz = Math.max((sx2 + sy2) / 12.0f, 0.0001f);
		out.x = object.freedomRotateX ? (out.x / kx) : 0.0f;
		out.y = object.freedomRotateY ? (out.y / ky) : 0.0f;
		out.z = object.freedomRotateZ ? (out.z / kz) : 0.0f;
		rot.rotateVector(out);
	}
}
