package com.gallantrealm.myworld.model.physics;

import java.util.ArrayList;
import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.model.WWBehavior;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;

/**
 * This thread performs updates to the world according to physical properties. This involves detecting collision and
 * forces between objects and adjusting the position, orientation, velocity and angular velocity to match.
 * <p>
 * Note that this thread does not actually handle moving or rotating objects due to their own velocity and angular
 * velocity. This is handled within the WWObject itself.
 * <p>
 * This is a simple version of physics.  It doesn't simulate changes to angular velocity.  Also, it applies thrust last,
 * which allows it to better handle walking-style of avatar movement.  Or any game where object thrust should
 * be consistent regardless of other forces.
 */
public class SimplePhysicsThread extends PhysicsThread {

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
	private final WWVector adjustVector = new WWVector();

	private final WWVector originalPosition = new WWVector();
	private final WWQuaternion originalRotation = new WWQuaternion();
	private final WWVector originalVelocity = new WWVector();
	private final WWVector originalAngularVelocity = new WWVector();

	private final WWVector localCom1 = new WWVector();
	private final WWVector comOffset1 = new WWVector();
	private final WWVector com1 = new WWVector();
	private final WWVector originalCom1 = new WWVector();

	private final WWVector leverArm = new WWVector();
	private final WWVector impactTorque = new WWVector();
	private final WWVector tempAngDelta = new WWVector();
	private final WWVector tempInertia = new WWVector();
	private final WWVector r1 = new WWVector();
	private final WWVector r2 = new WWVector();
	private final WWVector w1Rad = new WWVector();
	private final WWVector w2Rad = new WWVector();
	private final WWVector obj2SpinVel = new WWVector();
	private final WWVector v2Contact = new WWVector();
	private final WWVector tempCross = new WWVector();
	private final WWVector tempInvInertia = new WWVector();
	private final WWVector spinVel = new WWVector();
	private final WWVector surfaceVelocity = new WWVector();
	private final WWVector surfaceVelocity2 = new WWVector();
	private final WWVector relativeSurfaceVelocity = new WWVector();
	private final WWVector frictionForce = new WWVector();
	private final WWVector rollingTorque = new WWVector();
	private final WWVector normalForceComponent = new WWVector();
	private final WWVector tangentialForce = new WWVector();

	private final WWVector force = new WWVector();
	private final WWVector unitOverlapVector = new WWVector();
	private final WWVector mirrorVector = new WWVector();
	private final WWVector antiForceVector = new WWVector();
	private final WWVector rotatedForce = new WWVector();
	private final WWVector rotatedVelocity = new WWVector();
	private final WWVector rotatedThrust = new WWVector();
	private final WWVector rotatedThrustVelocity = new WWVector();

	public SimplePhysicsThread(WWWorld world, int iterationTime) {
		super(world, iterationTime);
	}

	@Override
	public void performIteration(long timeIncrement) {
		if (timeIncrement <= 0) {
			return;
		}
//		synchronized (world) {
		world.updateWorldTime(timeIncrement);

		long worldTime = world.getWorldTime();
		float deltaTime = timeIncrement / 1000.0f;

		ArrayList<ObjectCollision> tempCollidedObjects = previousPreviousCollidedObjects;
		collisionPool.recycle(tempCollidedObjects);
		tempCollidedObjects.clear();
		previousPreviousCollidedObjects = previousCollidedObjects;
		previousCollidedObjects = newCollidedObjects;
		newCollidedObjects = tempCollidedObjects;

		WWObject[] objects = world.getObjects();
		int lastObjectIndex = world.lastObjectIndex;
		for (int i = 0; i <= lastObjectIndex; i++) {
			WWObject object = objects[i];

			// For physical objects, determine forces upon the object.  This done by summing 
			// up all forces on the object, ignoring those where freedom is restricted.
			// Only examine physical objects that are also solid.  Non-solid (liquid, gas)
			// objects are not influenced by other objects (but do influence other objects
			// by being tested in the inner loop below).
			if (object != null && object.physical && object.solid && !object.deleted) {

//					synchronized (object) { // to keep it from being modified

				long originalLastMoveTime = object.lastMoveTime;

				// Get current orientation and momentum values.
				object.getAbsolutePosition(position, worldTime);
				object.getRotationPoint(rotationPoint);
				object.getAbsoluteRotation(rotation, worldTime);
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
				} else {
					comOffset1.zero();
					com1.set(position);
				}
				com1.copyInto(originalCom1);

				force.zero();

				// sum in gravitational force only if object has mass							
				if (object.getDensity() > 0.0) {
					force.z -= world.getGravity();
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

							// Determine if the objects overlap, and the vector of overlap.  This
							// vector points in the direction of the deepest overlap, and the length of the
							// vector indicates the amount of overlap
							object2.getAbsoluteRotation(rotation2, worldTime);

							// Test object1's points penetrating object2
							object.getOverlap(object2, position, rotation, rotationPoint, position2, rotation2, worldTime, tempPoint, tempPoint2, overlapPoint, overlapVector);

							// Test object2's points penetrating object1 (important for small objects vs large terrain)
							object2.getOverlap(object, position2, rotation2, object2.getRotationPoint(), position, rotation, worldTime, tempPoint, tempPoint2, overlapPoint2, overlapVector2);

							// Keep the deepest overlap
							if (overlapVector2.isLongerThan(overlapVector)) {
								overlapVector2.copyInto(overlapVector);
								overlapPoint2.copyInto(overlapPoint);
								overlapVector.scale(-1.0f);
							}

							if (!overlapVector.isZero()) {

								ObjectCollision collision = collisionPool.obtain(object, object2, overlapVector);
								newCollidedObjects.add(collision);

								// If the object2 is solid, apply solid-to-solid physics
								if (object2.solid) {

									// Adjust the position of the objects so that they are not overlapping
									adjustVector.set(overlapVector).scale(0.5f);
									if (!object.isFreedomMoveX() || !object.isFreedomMoveY() || !object.isFreedomMoveZ()) {
										WWObject.antiRotate(position, rotation);
										WWObject.antiRotate(adjustVector, rotation);
										if (object.isFreedomMoveX()) position.x -= adjustVector.x;
										if (object.isFreedomMoveY()) position.y -= adjustVector.y;
										if (object.isFreedomMoveZ()) position.z -= adjustVector.z;
										WWObject.rotate(position, rotation);
										WWObject.rotate(adjustVector, rotation);
									} else {
										position.subtract(adjustVector);
									}

									if (!object2.physical) {
										if (!object.isFreedomMoveX() || !object.isFreedomMoveY() || !object.isFreedomMoveZ()) {
											WWObject.antiRotate(position, rotation);
											WWObject.antiRotate(adjustVector, rotation);
											if (object.isFreedomMoveX()) position.x -= adjustVector.x;
											if (object.isFreedomMoveY()) position.y -= adjustVector.y;
											if (object.isFreedomMoveZ()) position.z -= adjustVector.z;
											WWObject.rotate(position, rotation);
											WWObject.rotate(adjustVector, rotation);
										} else {
											position.subtract(adjustVector);
										}
									}

									// If the object is moving toward object2, stop or repell it (according to elasticity)
									unitOverlapVector.set(overlapVector).normalize();
									if (object.getElasticity() > 0.0) { // bounce off the object  
										mirrorVector.set(unitOverlapVector).scale(-1.0f);
										velocity.reflect(mirrorVector).scale(object.getElasticity());
									} else { // slide on the object
										// 1. Cancel contact-point velocity (v_cm + w x r) into the surface
										// using single-point normal impulse so spinning/tilted corners are
										// braked and generate restoring torque even when elasticity == 0.
										r1.set(overlapPoint).subtract(originalCom1);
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

										antiForceVector.set(unitOverlapVector).scale(-force.length());
										force.add(antiForceVector);
										// TODO add velocity attuning (and do not stop in all dimensions)
										//velocity.scale(Math.min(1.0f, 1.0f + unitOverlapVector.x), Math.min(1.0f, 1.0f + unitOverlapVector.y), Math.min(1.0f, 1.0f + unitOverlapVector.z));
										velocity.scale(1.0f, 1.0f, 1.0f + unitOverlapVector.z);
									}

									// Adjust angular velocity due to the collision, using the object's center of mass
									// and shape-specific moment of inertia tensor.

									// 1. The lever arm (r): vector FROM the center of mass TO the overlap point.
									leverArm.set(overlapPoint).subtract(originalCom1);

									// 2. Compute angular acceleration from spring impact torque (I^-1 * (r x F)).
									float objectMass = object.getMass();
									float elasticity = Math.max(object.getElasticity(), object2.getElasticity());
									if (objectMass > 0.0001f) {
										impactTorque.set(leverArm).cross(overlapVector).scale(-elasticity * FastMath.TODEGREES);
										applyInverseInertia(impactTorque, object, originalRotation, tempAngDelta);
										tempAngDelta.scale(deltaTime);
										angularVelocity.add(tempAngDelta);
									}

								} // solid

								// If the object2 is non-solid, apply solid-to-liquid/gas physics
								else {

									// buoyancy (Archimedes' principle: buoyant force equals weight of displaced fluid)
									// fluid density increases exponentially with depth (barometric pressure law under gravity)
									if (object.isFreedomMoveZ() && object2.getDensity() > 0.0 && object.getDensity() > 0.0 && object.size.z > 0.0f) {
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
											force.z += buoyancyAccel;
										}
									}

								} // nonsolid

								// Depending on friction forces, slow the object movement
								float friction = FastMath.min(object.getFriction(), object2.getFriction());
								if (friction > 0.0) {
									if (object.solid && object2.solid) {
										// Solid-against-solid friction
											
										// Calculate the lever arm (radius) from the center of mass DOWN to the contact point
										r1.set(overlapPoint).subtract(originalCom1);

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
										force.add(frictionForce);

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
										boolean isRound = object instanceof com.gallantrealm.myworld.model.WWSphere || object instanceof com.gallantrealm.myworld.model.WWCylinder || object instanceof com.gallantrealm.myworld.model.WWTorus;
										if (!isRound) {
											rollingTorque.scale(0.25f);
										}
										applyInverseInertia(rollingTorque, object, originalRotation, tempAngDelta);
										tempAngDelta.scale(deltaTime);
										angularVelocity.add(tempAngDelta);

										// Simulate static friction: removing contribution to totalForce and forcing velocity to equal object2's velocity
										normalForceComponent.set(unitOverlapVector).scale(force.dot(unitOverlapVector));
										tangentialForce.set(force).subtract(normalForceComponent);
										if (relativeSurfaceVelocity.length() < 10 * friction && tangentialForce.length() < 10 * friction) {
											force.zero();
											velocity.subtract(relativeSurfaceVelocity);

											// Static friction at the contact point converts tangential force into rolling torque
											rollingTorque.set(r1).cross(tangentialForce).scale(-FastMath.TODEGREES);
											if (!isRound) {
												rollingTorque.scale(0.05f);
											}
											applyInverseInertia(rollingTorque, object, originalRotation, tempAngDelta);
											tempAngDelta.scale(deltaTime);
											angularVelocity.add(tempAngDelta);
										}
									} else {
										friction *= deltaTime * 10.0f;
										velocity.average(object2.getVelocity(), friction);
										angularVelocity.average(object2.getAngularVelocity(), friction);
										// degrade forces
										force.average(WWVector.ZERO_VECTOR, friction);
									}

								} // friction

							} // if overlapping
						} // if near each other

					} // if object != object2
				} // for object2

				// Cap force to avoid really bad behaviors
				float forceLen = force.length();
				if (forceLen > 10.0f) {
					force.scale(10.0f / forceLen);
				}

				// Apply forces to object's velocity
				rotatedForce.set(force);
				rotatedVelocity.set(velocity);
				WWObject.antiRotate(rotatedForce, rotation);
				WWObject.antiRotate(rotatedVelocity, rotation);
				if (!object.isFreedomMoveX()) {
					rotatedForce.x = 0.0f;
					rotatedVelocity.x = 0.0f;
				}
				if (!object.isFreedomMoveY()) {
					rotatedForce.y = 0.0f;
					rotatedVelocity.y = 0.0f;
				}
				if (!object.isFreedomMoveZ()) {
					rotatedForce.z = 0.0f;
					rotatedVelocity.z = 0.0f;
				}
				rotatedVelocity.x += rotatedForce.x * deltaTime;
				rotatedVelocity.y += rotatedForce.y * deltaTime;
				rotatedVelocity.z += rotatedForce.z * deltaTime;
				rotation.rotateVector(rotatedVelocity);
				velocity.set(rotatedVelocity);

				// Apply thrust to object.  Apply last to overcome any friction
				rotatedThrust.set(thrust);
				rotatedThrustVelocity.set(thrustVelocity);
				rotation.rotateVector(rotatedThrust);
				rotation.rotateVector(rotatedThrustVelocity);
				if (object.isFreedomMoveX() || object.isFreedomMoveY() || object.isFreedomMoveZ()) {
					if (rotatedThrustVelocity.x < -0.1 && rotatedThrustVelocity.x < velocity.x) {
						velocity.x = FastMath.max(rotatedThrustVelocity.x, velocity.x + rotatedThrust.x * 10.0f * deltaTime);
					} else if (rotatedThrustVelocity.x > 0.1 && rotatedThrustVelocity.x > velocity.x) {
						velocity.x = FastMath.min(rotatedThrustVelocity.x, velocity.x + rotatedThrust.x * 10.0f * deltaTime);
					}
					if (rotatedThrustVelocity.y < -0.1 && rotatedThrustVelocity.y < velocity.y) {
						velocity.y = FastMath.max(rotatedThrustVelocity.y, velocity.y + rotatedThrust.y * 10.0f * deltaTime);
					} else if (rotatedThrustVelocity.y > 0.1 && rotatedThrustVelocity.y > velocity.y) {
						velocity.y = FastMath.min(rotatedThrustVelocity.y, velocity.y + rotatedThrust.y * 10.0f * deltaTime);
					}
					if (rotatedThrustVelocity.z < -0.1 && rotatedThrustVelocity.z < velocity.z) {
						velocity.z = FastMath.max(rotatedThrustVelocity.z, velocity.z + rotatedThrust.z * 10.0f * deltaTime);
					} else if (rotatedThrustVelocity.z > 0.1 && rotatedThrustVelocity.z > velocity.z) {
						velocity.z = FastMath.min(rotatedThrustVelocity.z, velocity.z + rotatedThrust.z * 10.0f * deltaTime);
					}
				} else {
					// if the object has no freedom to move, use rotatedThrustVelocity so that it at least will move for user
					velocity.x = rotatedThrustVelocity.x;
					velocity.y = rotatedThrustVelocity.y;
					velocity.z = rotatedThrustVelocity.z;
				}

				// Apply torque to object. Torque and torqueVelocity are in local space.
				WWVector localAngularVelocity = new WWVector();
				localAngularVelocity.set(angularVelocity);
				WWObject.antiRotate(localAngularVelocity, rotation);

				if (object.isFreedomRotateX()) {
					if (torqueVelocity.x < 0.0 && torqueVelocity.x < localAngularVelocity.x) {
						localAngularVelocity.x = FastMath.max(torqueVelocity.x, localAngularVelocity.x + torque.x * 10.0f * deltaTime);
					} else if (torqueVelocity.x > 0.0 && torqueVelocity.x > localAngularVelocity.x) {
						localAngularVelocity.x = FastMath.min(torqueVelocity.x, localAngularVelocity.x + torque.x * 10.0f * deltaTime);
					} else if (torqueVelocity.x == 0.0 && torque.x > 0.0) {
						if (localAngularVelocity.x > 0.0) {
							localAngularVelocity.x = FastMath.max(0.0f, localAngularVelocity.x - torque.x * 10.0f * deltaTime);
						} else if (localAngularVelocity.x < 0.0) {
							localAngularVelocity.x = FastMath.min(0.0f, localAngularVelocity.x + torque.x * 10.0f * deltaTime);
						}
					}
				} else {
					localAngularVelocity.x = 0.0f;
				}
				if (object.isFreedomRotateY()) {
					if (torqueVelocity.y < 0.0 && torqueVelocity.y < localAngularVelocity.y) {
						localAngularVelocity.y = FastMath.max(torqueVelocity.y, localAngularVelocity.y + torque.y * 10.0f * deltaTime);
					} else if (torqueVelocity.y > 0.0 && torqueVelocity.y > localAngularVelocity.y) {
						localAngularVelocity.y = FastMath.min(torqueVelocity.y, localAngularVelocity.y + torque.y * 10.0f * deltaTime);
					} else if (torqueVelocity.y == 0.0 && torque.y > 0.0) {
						if (localAngularVelocity.y > 0.0) {
							localAngularVelocity.y = FastMath.max(0.0f, localAngularVelocity.y - torque.y * 10.0f * deltaTime);
						} else if (localAngularVelocity.y < 0.0) {
							localAngularVelocity.y = FastMath.min(0.0f, localAngularVelocity.y + torque.y * 10.0f * deltaTime);
						}
					}
				} else {
					localAngularVelocity.y = 0.0f;
				}
				if (object.isFreedomRotateZ()) {
					if (torqueVelocity.z < 0.0 && torqueVelocity.z < localAngularVelocity.z) {
						localAngularVelocity.z = FastMath.max(torqueVelocity.z, localAngularVelocity.z + torque.z * 10.0f * deltaTime);
					} else if (torqueVelocity.z > 0.0 && torqueVelocity.z > localAngularVelocity.z) {
						localAngularVelocity.z = FastMath.min(torqueVelocity.z, localAngularVelocity.z + torque.z * 10.0f * deltaTime);
					} else if (torqueVelocity.z == 0.0 && torque.z > 0.0) {
						if (localAngularVelocity.z > 0.0) {
							localAngularVelocity.z = FastMath.max(0.0f, localAngularVelocity.z - torque.z * 10.0f * deltaTime);
						} else if (localAngularVelocity.z < 0.0) {
							localAngularVelocity.z = FastMath.min(0.0f, localAngularVelocity.z + torque.z * 10.0f * deltaTime);
						}
					}
				} else {
					localAngularVelocity.z = 0.0f;
				}

				rotation.rotateVector(localAngularVelocity);
				angularVelocity.set(localAngularVelocity);

				// Update the position, rotation, velocity and angular velocity values on the object if any have changed due to
				// physical interaction with another object, but only if the object has not been moved by some other thread
				if (object.lastMoveTime == originalLastMoveTime && (!position.equals(originalPosition) || !rotation.equals(originalRotation) || !velocity.equals(originalVelocity) || !angularVelocity.equals(originalAngularVelocity))) {
					if (position.length() > 10000) {
						System.err.println("SimplePhysicsThread blew object out of range. Object: " + object.getName());
					} else {
						object.setOrientation(position, rotation, velocity, angularVelocity, worldTime);
					}
				}

//					} // synchronize object

			} // if physical

			// update timers and invoke timer events on object behaviors
			if (object != null && object.behaviors != null && !object.deleted) {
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

		} // for object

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

//		} // synchronize world

	}

	/**
	 * Applies the world-space inverse principal inertia tensor (per unit mass) of object to vec, writing to out.
	 * Uses the shape's true moment of inertia (falling back to unit inertia when mass is zero), rotated by
	 * its orientation, with zero inverse inertia along locked rotational freedom axes.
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
		out.x = object.isFreedomRotateX() ? (out.x / kx) : 0.0f;
		out.y = object.isFreedomRotateY() ? (out.y / ky) : 0.0f;
		
		// In SimplePhysics, if an object has X and Y locked (like an avatar), we ignore physics-induced 
		// yaw (Z rotation) to prevent them from randomly spinning on slopes or when hitting walls.
		// They will still be able to turn via user torque input.
		if (!object.isFreedomRotateX() && !object.isFreedomRotateY()) {
			out.z = 0.0f;
		} else {
			out.z = object.isFreedomRotateZ() ? (out.z / kz) : 0.0f;
		}
		
		rot.rotateVector(out);
	}

}
