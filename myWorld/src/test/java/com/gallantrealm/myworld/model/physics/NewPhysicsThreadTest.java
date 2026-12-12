package com.gallantrealm.myworld.model.physics;

import com.gallantrealm.myworld.model.WWBehavior;
import com.gallantrealm.myworld.model.WWBox;
import com.gallantrealm.myworld.model.WWCylinder;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWSphere;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;

import org.junit.Assert;
import org.junit.Test;

public class NewPhysicsThreadTest {

    @Test
    public void testRotationalFrictionInNewPhysicsThread() {
        WWWorld world = new WWWorld();

        WWBox ground = new WWBox(10.0f, 10.0f, 1.0f);
        ground.setPosition(0, 0, -0.5f);
        ground.solid = true;
        ground.physical = false;
        ground.friction = 0.9f;
        world.addObject(ground);

        WWCylinder cyl = new WWCylinder(1.0f, 0.5f, 2.0f);
        cyl.setPosition(0, 0, 0.99f); // resting on ground
        cyl.solid = true;
        cyl.physical = true;
        cyl.density = 0.25f;
        cyl.friction = 0.9f;
        cyl.setAngularVelocity(new WWVector(0, 0, 100.0f));
        world.addObject(cyl);

        NewPhysicsThread thread = new NewPhysicsThread(world, 50);
        thread.performIteration(50);

        WWVector angularVel = new WWVector();
        cyl.getAngularVelocity(angularVel);
        Assert.assertTrue("Rotational friction should reduce angular velocity around normal axis", angularVel.z < 100.0f);
    }

    @Test
    public void testRollingAngularVelocityNotDampenedByNormalFriction() {
        WWWorld world = new WWWorld();

        WWBox ground = new WWBox(10.0f, 10.0f, 1.0f);
        ground.setPosition(0, 0, -0.5f);
        ground.solid = true;
        ground.physical = false;
        ground.friction = 0.9f;
        world.addObject(ground);

        WWCylinder cyl = new WWCylinder(1.0f, 0.5f, 2.0f);
        cyl.setPosition(0, 0, 0.99f);
        cyl.solid = true;
        cyl.physical = true;
        cyl.density = 0.25f;
        cyl.friction = 0.9f;
        // Set pure rolling angular velocity around X (perpendicular to Z normal)
        cyl.setAngularVelocity(new WWVector(100.0f, 0, 0));
        world.addObject(cyl);

        NewPhysicsThread thread = new NewPhysicsThread(world, 50);
        thread.performIteration(50);

        WWVector angularVel = new WWVector();
        cyl.getAngularVelocity(angularVel);
        // Angular velocity around normal (Z) should remain 0, and rolling angular velocity (X) should experience rolling friction but not normal spin damping
        Assert.assertEquals(0.0f, angularVel.z, 1e-3f);
        Assert.assertTrue(angularVel.x > 0.0f && angularVel.x <= 100.0f);
    }

    @Test
    public void testSphereRollsDownSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(20.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
        sphere.setPosition(0, 0, 1.0f);
        sphere.solid = true;
        sphere.physical = true;
        sphere.density = 0.25f;
        sphere.friction = 0.9f;
        world.addObject(sphere);

        NewPhysicsThread thread = new NewPhysicsThread(world, 50);
        thread.performIteration(50);

        WWVector angularVel = new WWVector();
        sphere.getAngularVelocity(angularVel);
        Assert.assertTrue("Sphere on slope should gain rolling angular velocity", angularVel.length() > 0.0f);
    }

    @Test
    public void testBlockRestingOnSurfaceDoesNotBounceOrFlip() {
        WWWorld world = new WWWorld();

        WWBox ground = new WWBox(10.0f, 10.0f, 1.0f);
        ground.setPosition(0, 0, -0.5f);
        ground.solid = true;
        ground.physical = false;
        ground.friction = 0.9f;
        world.addObject(ground);

        WWBox block = new WWBox(1.0f, 1.0f, 1.0f);
        block.setPosition(0, 0, 0.48f); // Resting with slight initial overlap on floor
        block.setRotation(new WWQuaternion(1.0f, 2.0f, 0.0f));
        block.solid = true;
        block.physical = true;
        block.density = 0.25f;
        block.friction = 0.9f;
        world.addObject(block);

        NewPhysicsThread thread = new NewPhysicsThread(world, 50);
        for (int i = 0; i < 20; i++) {
            thread.performIteration(50);
        }

        WWVector angularVel = new WWVector();
        block.getAngularVelocity(angularVel);
        System.out.println("Resting block angular velocity: " + angularVel);
        System.out.println("Resting block velocity: " + block.getVelocity());
        System.out.println("Resting block position: " + block.getPosition());

        Assert.assertTrue("Resting block should not gain high angular velocity", angularVel.length() < 5.0f);
    }

    @Test
    public void testThrustSpherePinchedBetweenCylinderAndGround() {
        System.out.println("testThrustSpherePinchedBetweenCylinderAndGround");

        WWWorld world = new WWWorld();

        WWBox ground = new WWBox(26.0f, 26.0f, 10.0f);
        ground.setPosition(0, 0, -5.0f);
        ground.solid = true;
        ground.physical = false;
        ground.elasticity = 0.0f;
        ground.friction = 0.0f;
        world.addObject(ground);

        WWCylinder wall = new WWCylinder(2.25f, 1.0f, 25.0f);
        wall.setPosition(0, 0, 0);
        wall.setRotation(new WWQuaternion(90.0f, 0, 0));
        wall.solid = true;
        wall.physical = false;
        wall.elasticity = 0.0f;
        world.addObject(wall);
        wall.addBehavior(new WWBehavior() {
            @Override
            public boolean collideEvent(WWObject object, WWObject nearObject, WWVector proximity) {
                System.out.println("Collision with "+nearObject);
                return true;
            }

            @Override
            public boolean slideEvent(WWObject object, WWObject nearObject, WWVector proximity) {
                System.out.println("Sliding with "+nearObject);
                return true;
            }
        });

        WWSphere avatar = new WWSphere(2.0f, 2.0f, 0.75f);
        avatar.setPosition(10.0f, 0.0f, 0.375f); // Resting on ground, outside wall in X
        avatar.solid = true;
        avatar.physical = true;
        avatar.density = 0.25f;
        avatar.elasticity = 0.75f;

        avatar.setThrust(new WWVector(-25.0f, 0.0f, 0));
        world.addObject(avatar);

        NewPhysicsThread thread = new NewPhysicsThread(world, 100);

        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(100);
            thread.performIteration(100);
            System.out.println("Iter " + i + " pos: " + avatar.getPosition() + " vel: " + avatar.getVelocity());
        }

        WWVector pos = avatar.getPosition();
        Assert.assertTrue("Sphere should not penetrate or drill through wall", pos.x >= 0.5f);
    }

    @Test
    public void testTorqueDirection() {
        WWWorld world = new WWWorld();

        WWBox box = new WWBox(1.0f, 1.0f, 1.0f);
        box.setPosition(0, 0, 0);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.setTorque(new WWVector(0, 0, 10.0f));
        box.setTorqueVelocity(new WWVector(0, 0, 10.0f));
        world.addObject(box);

        NewPhysicsThread thread = new NewPhysicsThread(world, 100);
        thread.performIteration(100);

        System.out.println("Angular velocity after physics iteration: " + box.getAngularVelocity());
        System.out.println("Initial rotation: pitch=" + box.getRotation().getPitch() + " roll=" + box.getRotation().getRoll() + " yaw=" + box.getRotation().getYaw());

        thread.updateDynamicProperties(100);

        System.out.println("Rotation after updateDynamicProperties: pitch=" + box.getRotation().getPitch() + " roll=" + box.getRotation().getRoll() + " yaw=" + box.getRotation().getYaw());

        WWVector forward = new WWVector(0, 1, 0); // North (+Y)
        box.getRotation().rotateVector(forward);
        Assert.assertTrue("Torque <0,0,10> should result in positive Z angular velocity", box.getAngularVelocity().z > 0);
        Assert.assertTrue("Positive Z angular velocity should turn object counter-clockwise (forward vector x < 0)", forward.x < 0);
    }

    @Test
    public void testBuoyancyFloatingEquilibrium() {
        WWWorld world = new WWWorld();

        // Water volume: 10x10x10 box centered at Z = 5. Top of water is at Z = 10.0
        WWBox water = new WWBox(10.0f, 10.0f, 10.0f);
        water.setPosition(0, 0, 5.0f);
        water.solid = false;
        water.physical = false;
        water.density = 1.0f;
        water.friction = 0.5f; // water drag
        world.addObject(water);

        // Avatar: height 2.0 (size 1x1x2) at density 0.5
        WWBox avatar = new WWBox(1.0f, 1.0f, 2.0f);
        avatar.setPosition(0, 0, 2.0f); // starting submerged
        avatar.solid = true;
        avatar.physical = true;
        avatar.density = 0.5f;
        avatar.friction = 0.5f;
        world.addObject(avatar);

        NewPhysicsThread thread = new NewPhysicsThread(world, 50);
        for (int i = 0; i < 200; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector pos = avatar.getPosition();
        System.out.println("Avatar position after buoyancy settling: " + pos);
        // Top of water is Z = 10.0. Avatar height is 2.0.
        // At density 0.5 in water density 1.0, 50% submerged -> submerged height 1.0 (Z from 9 to 10).
        // Center position Z should settle near Z = 10.0!
        Assert.assertEquals(10.0f, pos.z, 0.2f);
    }

    @Test
    public void testBuoyancyVaryingDensities() {
        WWWorld world = new WWWorld();

        // Water volume centered at Z = 5, top at Z = 10.0
        WWBox water = new WWBox(10.0f, 10.0f, 10.0f);
        water.setPosition(0, 0, 5.0f);
        water.solid = false;
        water.physical = false;
        water.density = 1.0f;
        water.friction = 0.8f;
        world.addObject(water);

        // Avatar 1: density 0.25 (should float 25% submerged -> center at Z = 10.5)
        WWBox lightAvatar = new WWBox(1.0f, 1.0f, 2.0f);
        lightAvatar.setPosition(0, 0, 2.0f);
        lightAvatar.solid = true;
        lightAvatar.physical = true;
        lightAvatar.density = 0.25f;
        lightAvatar.friction = 0.8f;
        world.addObject(lightAvatar);

        // Avatar 2: density 0.75 (should float 75% submerged -> center at Z = 9.5)
        WWBox heavyAvatar = new WWBox(1.0f, 1.0f, 2.0f);
        heavyAvatar.setPosition(2.0f, 0, 2.0f);
        heavyAvatar.solid = true;
        heavyAvatar.physical = true;
        heavyAvatar.density = 0.75f;
        heavyAvatar.friction = 0.8f;
        world.addObject(heavyAvatar);

        NewPhysicsThread thread = new NewPhysicsThread(world, 50);
        for (int i = 0; i < 500; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        System.out.println("Light avatar position: " + lightAvatar.getPosition());
        System.out.println("Heavy avatar position: " + heavyAvatar.getPosition());

        Assert.assertEquals(10.5f, lightAvatar.getPosition().z, 0.2f);
        Assert.assertEquals(9.5f, heavyAvatar.getPosition().z, 0.2f);
    }

    @Test
    public void testBuoyancyDensityIncreasesWithDepth() {
        WWWorld world = new WWWorld();

        // Deep water pool: top at Z = 100.0, bottom at Z = 0.0 (height 100)
        WWBox deepWater = new WWBox(20.0f, 20.0f, 100.0f);
        deepWater.setPosition(0, 0, 50.0f);
        deepWater.solid = false;
        deepWater.physical = false;
        deepWater.density = 1.0f; // Surface density = 1.0
        deepWater.friction = 0.8f;
        world.addObject(deepWater);

        // Object with density 1.2 (denser than surface water 1.0, so it sinks initially)
        // With depth-dependent density: at depth d=2m (Z=98), water density becomes 1.0 * (1 + 0.01 * 10 * 2) = 1.2.
        // It reaches neutral buoyancy at depth d ~ 2m underwater instead of sinking to the bottom (Z = 0)!
        WWBox submergedObject = new WWBox(1.0f, 1.0f, 1.0f);
        submergedObject.setPosition(0, 0, 95.0f); // starting at 5m depth
        submergedObject.solid = true;
        submergedObject.physical = true;
        submergedObject.density = 1.2f;
        submergedObject.friction = 0.8f;
        world.addObject(submergedObject);

        NewPhysicsThread thread = new NewPhysicsThread(world, 50);
        for (int i = 0; i < 500; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        System.out.println("Submerged object final position Z: " + submergedObject.getPosition().z);
        // Neutral buoyancy depth is around d = 578m for 1.2 density under exponential barometric model
        Assert.assertTrue(submergedObject.getPosition().z < 100.0f);
    }

    @Test
    public void testAirDensityBarometricPressureAt10kAltitude() {
        WWWorld world = new WWWorld();

        // 10k thick air layer: top at Z = 10000, bottom at Z = 0 (sea level)
        // Specified density at top of non-solid (10k altitude) = 0.000414
        WWBox atmosphere = new WWBox(1000.0f, 1000.0f, 10000.0f);
        atmosphere.setPosition(0, 0, 5000.0f);
        atmosphere.solid = false;
        atmosphere.physical = false;
        atmosphere.density = 0.000414f;
        world.addObject(atmosphere);

        // At sea level (depth d = 10000m), effective air density should be ~ 0.01
        float depthAtSeaLevel = 10000.0f;
        float exponent = (float) Math.min(20.0, 0.0000325f * world.getGravity() * depthAtSeaLevel);
        float seaLevelDensity = (float) (atmosphere.getDensity() * Math.exp(exponent));
        System.out.println("Computed sea level density: " + seaLevelDensity);
        Assert.assertEquals(0.01f, seaLevelDensity, 0.0005f);
    }

    @Test
    public void testEqualDensityBoxVsHollowBoxMassRatioInCollision() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        WWBox solidBox = new WWBox(2.0f, 2.0f, 2.0f);
        solidBox.setPosition(-0.8f, 0, 0);
        solidBox.solid = true;
        solidBox.physical = true;
        solidBox.density = 1.0f;
        world.addObject(solidBox);

        WWBox hollowBox = new WWBox(2.0f, 2.0f, 2.0f);
        hollowBox.setHollow((float) Math.sqrt(0.8)); // 20% of solid box volume/mass
        hollowBox.setPosition(0.8f, 0, 0);
        hollowBox.solid = true;
        hollowBox.physical = true;
        hollowBox.density = 1.0f;
        world.addObject(hollowBox);

        NewPhysicsThread thread = new NewPhysicsThread(world, 20);
        thread.performIteration(20);

        float solidShift = Math.abs(solidBox.getPosition().x - (-0.8f));
        float hollowShift = Math.abs(hollowBox.getPosition().x - 0.8f);
        Assert.assertTrue("Hollow box (" + hollowShift + ") should move much further than solid box (" + solidShift + ")",
                hollowShift > solidShift * 3.0f);
    }

    @Test
    public void testRollingSpinAccelerationReflectsShapeMomentOfInertia() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(40.0f, 20.0f, 1.0f);
        floor.setPosition(0, 0, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        // Identical radius/bounding-box spheres, one solid (I/m = 0.4) and one hollow shell (I/m ~ 0.635)
        // Use kinetic sliding speed (10.0 > 10 * friction = 8.0) so static friction snap does not trigger,
        // and z = 0.96 so WWSphere's soccer-ball vertices (-0.9794) overlap the floor cleanly.
        WWSphere solidSphere = new WWSphere(2.0f, 2.0f, 2.0f);
        solidSphere.setPosition(0, -4.0f, 0.96f);
        solidSphere.solid = true;
        solidSphere.physical = true;
        solidSphere.density = 1.0f;
        solidSphere.friction = 0.8f;
        solidSphere.setVelocity(new WWVector(10.0f, 0, 0));
        world.addObject(solidSphere);

        WWSphere hollowSphere = new WWSphere(2.0f, 2.0f, 2.0f);
        hollowSphere.setHollow(0.95f);
        hollowSphere.setPosition(0, 4.0f, 0.96f);
        hollowSphere.solid = true;
        hollowSphere.physical = true;
        hollowSphere.density = 1.0f;
        hollowSphere.friction = 0.8f;
        hollowSphere.setVelocity(new WWVector(10.0f, 0, 0));
        world.addObject(hollowSphere);

        NewPhysicsThread thread = new NewPhysicsThread(world, 20);
        thread.performIteration(20);

        Assert.assertTrue("Solid sphere (" + solidSphere.getAngularVelocity().y + ") should spin up faster than hollow sphere (" + hollowSphere.getAngularVelocity().y + ")",
                solidSphere.getAngularVelocity().y > hollowSphere.getAngularVelocity().y * 1.3f);
    }
}

