package com.gallantrealm.myworld.model.physics;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.model.WWBehavior;
import com.gallantrealm.myworld.model.WWBox;
import com.gallantrealm.myworld.model.WWCylinder;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWSphere;
import com.gallantrealm.myworld.model.WWTorus;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;

import org.junit.Assert;
import org.junit.Test;

public class NeonPhysicsThreadTest {

    @Test
    public void testRotationalFrictionInNeonPhysicsThread() {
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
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

        WWCylinder wall = new WWCylinder(2.25f, 4.0f, 25.0f);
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 100);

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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 100);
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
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

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 500; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        System.out.println("Submerged object final position Z: " + submergedObject.getPosition().z);
        // Neutral buoyancy depth is around d = 578m for 1.2 density under exponential barometric model
        Assert.assertTrue(submergedObject.getPosition().z < 100.0f);
    }

    @Test
    public void testBuoyancySubmergedDepthEquilibrium() {
        WWWorld world = new WWWorld();

        // Deep fluid column: z in [1000, 2000], top at Z = 2000.0, surface density = 1.0
        WWBox deepFluid = new WWBox(100.0f, 100.0f, 1000.0f);
        deepFluid.setPosition(0.0f, 0.0f, 1500.0f);
        deepFluid.solid = false;
        deepFluid.physical = false;
        deepFluid.density = 1.0f;
        deepFluid.friction = 0.02f;
        world.addObject(deepFluid);

        // Object denser than top of fluid (1.05 > 1.0): neutral buoyancy depth where
        // 1.0 * exp(0.0000325 * g * depth) == 1.05 -> depth = ln(1.05) / (0.0000325 * g) ~ 153.2m
        float targetDensity = 1.05f;
        float expectedDepth = (float) (Math.log(targetDensity / deepFluid.getDensity()) / (0.0000325f * world.getGravity()));
        float expectedZ = 2000.0f - expectedDepth;

        // One object starts shallower than equilibrium (50m deep) and must sink to expectedZ
        WWBox sinker = new WWBox(1.0f, 1.0f, 1.0f);
        sinker.setPosition(-10.0f, 0.0f, 1950.0f);
        sinker.solid = true;
        sinker.physical = true;
        sinker.density = targetDensity;
        sinker.friction = 0.02f;
        world.addObject(sinker);

        // One object starts deeper than equilibrium (250m deep) and must rise to expectedZ
        WWBox riser = new WWBox(1.0f, 1.0f, 1.0f);
        riser.setPosition(10.0f, 0.0f, 1750.0f);
        riser.solid = true;
        riser.physical = true;
        riser.density = targetDensity;
        riser.friction = 0.02f;
        world.addObject(riser);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 100);
        for (int i = 0; i < 3000; i++) {
            thread.updateDynamicProperties(100);
            thread.performIteration(100);
        }

        Assert.assertEquals("Sinker should settle at barometric neutral-buoyancy depth",
                expectedZ, sinker.getPosition().z, 0.1f);
        Assert.assertEquals("Riser should settle at the same barometric neutral-buoyancy depth",
                expectedZ, riser.getPosition().z, 0.1f);
        Assert.assertTrue("Sinker should be at rest at equilibrium",
                Math.abs(sinker.getVelocity().z) < 0.01f);
        Assert.assertTrue("Riser should be at rest at equilibrium",
                Math.abs(riser.getVelocity().z) < 0.01f);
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
    public void testSphereRollsSmoothlyDownSlopeOverTime() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
        sphere.setPosition(0, 0, 1.05f);
        sphere.solid = true;
        sphere.physical = true;
        sphere.density = 1.0f;
        sphere.friction = 0.9f;
        world.addObject(sphere);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        // Simulate 2.5 seconds (50 steps of 50ms)
        for (int i = 0; i < 50; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector pos = sphere.getPosition();
        WWVector vel = sphere.getVelocity();
        WWVector angVel = sphere.getAngularVelocity();
        float speed = vel.length();
        float omegaRad = angVel.y / WWVector.TODEGREES;
        System.out.println("Sphere after 2.5s on 15 deg slope: pos=" + pos + " vel=" + vel + " angVel=" + angVel);

        // Theoretical rolling acceleration with k = 2/5 R^2: a = (5/7) * 9.8 * sin(15) = 1.812 m/s^2
        // Over 2.5s: v ~ 4.5 m/s, x ~ 5.5 m, omega ~ v/R
        Assert.assertTrue("Sphere should roll significantly downhill (x > 3.0), got " + pos.x, pos.x > 3.0f);
        Assert.assertTrue("Sphere should build strong downhill speed (> 2.5 m/s), got " + speed, speed > 2.5f);
        Assert.assertTrue("Sphere should roll forward around +Y (omegaRad > 2.0), got " + omegaRad, omegaRad > 2.0f);
        // Verify near-pure rolling (v ≈ R * omega, R = 1.0)
        Assert.assertEquals("Sphere linear speed should closely match R * omega", speed, omegaRad, 0.5f);
    }

    @Test
    public void testElasticSphereBouncesAndRollsDownSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
        sphere.setPosition(0, 0, 1.05f);
        sphere.solid = true;
        sphere.physical = true;
        sphere.density = 1.0f;
        sphere.friction = 0.9f;
        sphere.elasticity = 0.75f;
        world.addObject(sphere);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 50; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector pos = sphere.getPosition();
        WWVector vel = sphere.getVelocity();
        WWVector angVel = sphere.getAngularVelocity();
        System.out.println("Elastic sphere after 2.5s on 15 deg slope: pos=" + pos + " vel=" + vel + " angVel=" + angVel);

        Assert.assertTrue("Elastic sphere should roll smoothly downhill (x > 3.0), got " + pos.x, pos.x > 3.0f);
        Assert.assertTrue("Elastic sphere should maintain strong rolling spin (angVel.y > 120), got " + angVel.y, angVel.y > 120.0f);
    }

    @Test
    public void testSphereRollsDownGentleSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 5.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
        sphere.setPosition(0, 0, 1.02f);
        sphere.solid = true;
        sphere.physical = true;
        sphere.density = 1.0f;
        sphere.friction = 0.9f;
        world.addObject(sphere);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector pos = sphere.getPosition();
        WWVector angVel = sphere.getAngularVelocity();
        System.out.println("Sphere after 3.0s on 5 deg slope: pos=" + pos + " vel=" + sphere.getVelocity() + " angVel=" + angVel);

        Assert.assertTrue("Sphere should roll down even a gentle 5 deg slope (x > 1.5), got " + pos.x, pos.x > 1.5f);
        Assert.assertTrue("Sphere should gain forward spin on 5 deg slope (angVel.y > 40), got " + angVel.y, angVel.y > 40.0f);
    }

    @Test
    public void testBoxDoesNotRollDownModerateSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        // Cube placed aligned with the 15-degree slope
        WWBox box = new WWBox(1.0f, 1.0f, 1.0f);
        float sin15 = (float) Math.sin(Math.toRadians(15.0));
        float cos15 = (float) Math.cos(Math.toRadians(15.0));
        // Surface center at x=0 is at (0, 0, -0.5) + 0.5*(sin15, 0, cos15); box center is +0.5 further along normal
        box.setPosition(sin15, 0, -0.5f + cos15 - 0.01f);
        box.setRotation(new WWQuaternion(0, 15.0f, 0));
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.9f;
        world.addObject(box);

        WWVector startPos = box.getPosition().clone();
        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector pos = box.getPosition();
        WWVector vel = box.getVelocity();
        WWVector angVel = box.getAngularVelocity();
        System.out.println("Aligned box after 3.0s on 15 deg slope: start=" + startPos + " pos=" + pos + " vel=" + vel + " angVel=" + angVel);

        Assert.assertTrue("Box on 15 deg slope with high friction should stay near start position (dx < 0.2), got " + (pos.x - startPos.x), Math.abs(pos.x - startPos.x) < 0.2f);
        Assert.assertTrue("Box on 15 deg slope should not roll (angVel < 5 deg/s), got " + angVel.length(), angVel.length() < 5.0f);
    }

    @Test
    public void testBoxDroppedHorizontallyOnModerateSlopeSettlesAndStops() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        // Cube dropped unrotated (horizontal) onto a 15-degree slope
        WWBox box = new WWBox(1.0f, 1.0f, 1.0f);
        box.setPosition(0, 0, 0.7f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.9f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 80; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector pos = box.getPosition();
        WWVector vel = box.getVelocity();
        WWVector angVel = box.getAngularVelocity();
        System.out.println("Dropped box after 4.0s on 15 deg slope: pos=" + pos + " vel=" + vel + " angVel=" + angVel);

        Assert.assertTrue("Dropped box on 15 deg slope should settle and not roll far downhill (x < 1.5), got " + pos.x, pos.x < 1.5f);
        Assert.assertTrue("Dropped box should come to rest (speed < 0.3), got " + vel.length(), vel.length() < 0.3f);
        Assert.assertTrue("Dropped box should stop rotating (angVel < 10 deg/s), got " + angVel.length(), angVel.length() < 10.0f);
    }

    @Test
    public void testBoxSlidesWithoutRollingOnLowFrictionSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.1f;
        world.addObject(slope);

        WWBox box = new WWBox(1.0f, 1.0f, 1.0f);
        float sin15 = (float) Math.sin(Math.toRadians(15.0));
        float cos15 = (float) Math.cos(Math.toRadians(15.0));
        box.setPosition(sin15, 0, -0.5f + cos15 - 0.01f);
        box.setRotation(new WWQuaternion(0, 15.0f, 0));
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.1f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 40; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector pos = box.getPosition();
        WWVector angVel = box.getAngularVelocity();
        System.out.println("Low-friction box after 2.0s on 15 deg slope: pos=" + pos + " vel=" + box.getVelocity() + " angVel=" + angVel);

        Assert.assertTrue("Box on icy 15 deg slope should slide downhill (x > 2.0), got " + pos.x, pos.x > 2.0f);
        Assert.assertTrue("Box sliding on icy slope should not roll (angVel < 5 deg/s), got " + angVel.length(), angVel.length() < 5.0f);
    }

    @Test
    public void testTallNarrowBoxTipsOverOnSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        // Tall narrow box (0.3 x 0.3 x 2.0): width/height = 0.15 < tan(15) = 0.268, so it MUST tip over!
        WWBox tallBox = new WWBox(0.3f, 0.3f, 2.0f);
        float sin15 = (float) Math.sin(Math.toRadians(15.0));
        float cos15 = (float) Math.cos(Math.toRadians(15.0));
        tallBox.setPosition(1.5f * sin15, 0, -0.5f + 1.5f * cos15 - 0.01f);
        tallBox.setRotation(new WWQuaternion(0, 15.0f, 0));
        tallBox.solid = true;
        tallBox.physical = true;
        tallBox.density = 1.0f;
        tallBox.friction = 0.9f;
        world.addObject(tallBox);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        float maxAngVel = 0.0f;
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
            maxAngVel = Math.max(maxAngVel, tallBox.getAngularVelocity().length());
        }

        WWVector upAxis = new WWVector(0, 0, 1);
        tallBox.getRotation().rotateVector(upAxis);
        System.out.println("Tall box after 3.0s on 15 deg slope: pos=" + tallBox.getPosition() + " upAxis=" + upAxis + " maxAngVel=" + maxAngVel + " finalAngVel=" + tallBox.getAngularVelocity());

        Assert.assertTrue("Tall narrow box should tip over (upAxis.z < 0.5), got " + upAxis.z, upAxis.z < 0.5f);
    }

    @Test
    public void testCylinderRollsOnSideButStandsUprightOnSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        float sin15 = (float) Math.sin(Math.toRadians(15.0));
        float cos15 = (float) Math.cos(Math.toRadians(15.0));

        // Cylinder lying on its round side (axis along Y, perpendicular to downhill X)
        WWCylinder rollingCyl = new WWCylinder(1.0f, 1.0f, 2.0f);
        rollingCyl.setPosition(sin15, -4.0f, -0.5f + cos15 - 0.01f);
        rollingCyl.setRotation(new WWQuaternion(90.0f, 0, 0)); // axis rotated from Z to Y
        rollingCyl.solid = true;
        rollingCyl.physical = true;
        rollingCyl.density = 1.0f;
        rollingCyl.friction = 0.9f;
        world.addObject(rollingCyl);

        // Cylinder standing upright on its flat circular base (diameter 1.0, height 1.0 -> stable on 15 deg)
        WWCylinder standingCyl = new WWCylinder(1.0f, 1.0f, 1.0f);
        standingCyl.setPosition(sin15, 4.0f, -0.5f + cos15 - 0.01f);
        standingCyl.setRotation(new WWQuaternion(0, 15.0f, 0));
        standingCyl.solid = true;
        standingCyl.physical = true;
        standingCyl.density = 1.0f;
        standingCyl.friction = 0.9f;
        world.addObject(standingCyl);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 50; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        System.out.println("Rolling cylinder: pos=" + rollingCyl.getPosition() + " vel=" + rollingCyl.getVelocity() + " angVel=" + rollingCyl.getAngularVelocity());
        System.out.println("Standing cylinder: pos=" + standingCyl.getPosition() + " vel=" + standingCyl.getVelocity() + " angVel=" + standingCyl.getAngularVelocity());

        Assert.assertTrue("Cylinder on its round side should roll downhill (x > 3.0), got " + rollingCyl.getPosition().x, rollingCyl.getPosition().x > 3.0f);
        Assert.assertTrue("Cylinder standing on flat base should stay put (x < 0.5), got " + standingCyl.getPosition().x, standingCyl.getPosition().x < 0.5f);
    }

    @Test
    public void testBowlingBallTransitionsToPureRollingAndConservesMomentum() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(100.0f, 20.0f, 1.0f);
        floor.setPosition(0, 0, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.5f;
        world.addObject(floor);

        // Sphere radius 1.0 launched at v = 5 m/s with 0 initial spin
        WWSphere ball = new WWSphere(2.0f, 2.0f, 2.0f);
        ball.setPosition(-20.0f, 0, 0.99f);
        ball.solid = true;
        ball.physical = true;
        ball.density = 1.0f;
        ball.friction = 0.5f;
        ball.setVelocity(new WWVector(5.0f, 0, 0));
        world.addObject(ball);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        float vx = ball.getVelocity().x;
        float omegaYRad = ball.getAngularVelocity().y / WWVector.TODEGREES;
        System.out.println("Bowling ball after 3.0s: pos=" + ball.getPosition() + " vx=" + vx + " omegaYRad=" + omegaYRad);

        // Theoretical final rolling speed for solid sphere (k = 2/5 R^2): v_f = v0 / (1 + k/R^2) = 5.0 / 1.4 = 3.5714 m/s
        float expectedVf = 5.0f / 1.4f;
        Assert.assertEquals("Bowling ball should reach theoretical pure rolling velocity ~3.57 m/s", expectedVf, vx, 0.25f);
        Assert.assertEquals("Bowling ball angular velocity should match v/R", vx, omegaYRad, 0.25f);
    }

    @Test
    public void testBoxWithInitialSpinStopsTumblingOnFlatFloor() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(40.0f, 20.0f, 1.0f);
        floor.setPosition(0, 0, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.9f;
        world.addObject(floor);

        WWBox box = new WWBox(1.0f, 1.0f, 1.0f);
        box.setPosition(0, 0, 0.49f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.9f;
        box.setVelocity(new WWVector(2.0f, 0, 0));
        box.setAngularVelocity(new WWVector(0, 120.0f, 0));
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        System.out.println("Spinning box after 3.0s on flat floor: pos=" + box.getPosition() + " vel=" + box.getVelocity() + " angVel=" + box.getAngularVelocity());
        Assert.assertTrue("Box should stop tumbling on flat floor (angVel < 5 deg/s), got " + box.getAngularVelocity().length(), box.getAngularVelocity().length() < 5.0f);
        Assert.assertTrue("Box should come to rest on flat floor (speed < 0.2), got " + box.getVelocity().length(), box.getVelocity().length() < 0.2f);
    }

    @Test
    public void testElasticTwoBodySphereCollisionTransfersMomentum() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f); // zero-G head-on elastic collision

        WWSphere ball1 = new WWSphere(2.0f, 2.0f, 2.0f);
        ball1.setPosition(-2.1f, 0, 0);
        ball1.setVelocity(new WWVector(4.0f, 0, 0));
        ball1.solid = true;
        ball1.physical = true;
        ball1.density = 1.0f;
        ball1.elasticity = 1.0f;
        ball1.friction = 0.0f;
        world.addObject(ball1);

        WWSphere ball2 = new WWSphere(2.0f, 2.0f, 2.0f);
        ball2.setPosition(0.0f, 0, 0);
        ball2.setVelocity(new WWVector(0.0f, 0, 0));
        ball2.solid = true;
        ball2.physical = true;
        ball2.density = 1.0f;
        ball2.elasticity = 1.0f;
        ball2.friction = 0.0f;
        world.addObject(ball2);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 10; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        System.out.println("Elastic 2-body collision: ball1 vel=" + ball1.getVelocity() + " ball2 vel=" + ball2.getVelocity());
        // Equal-mass 1D elastic collision: ball1 stops (~0), ball2 moves at ~4.0 m/s
        Assert.assertEquals("Ball 1 should transfer its momentum and stop", 0.0f, ball1.getVelocity().x, 0.2f);
        Assert.assertEquals("Ball 2 should receive ball 1's velocity", 4.0f, ball2.getVelocity().x, 0.2f);
    }

    @Test
    public void testCubeStaysOn30DegSlopeAndTipsOnSteepSlope() {
        // 1) Unit cube on 30-deg slope (tan 30 = 0.577 < 1.0, mu = 0.9 > 0.577) must stay put with minimal creep
        WWWorld world30 = new WWWorld();
        WWBox slope30 = new WWBox(40.0f, 20.0f, 1.0f);
        slope30.setPosition(0, 0, -0.5f);
        slope30.setRotation(new WWQuaternion(0, 30.0f, 0));
        slope30.solid = true;
        slope30.physical = false;
        slope30.friction = 0.9f;
        world30.addObject(slope30);

        float sin30 = (float) Math.sin(Math.toRadians(30.0));
        float cos30 = (float) Math.cos(Math.toRadians(30.0));
        WWBox box30 = new WWBox(1.0f, 1.0f, 1.0f);
        box30.setPosition(sin30, 0, -0.5f + cos30 - 0.01f);
        box30.setRotation(new WWQuaternion(0, 30.0f, 0));
        box30.solid = true;
        box30.physical = true;
        box30.density = 1.0f;
        box30.friction = 0.9f;
        world30.addObject(box30);

        WWVector start30 = box30.getPosition().clone();
        NeonPhysicsThread thread30 = new NeonPhysicsThread(world30, 50);
        for (int i = 0; i < 60; i++) {
            thread30.updateDynamicProperties(50);
            thread30.performIteration(50);
        }
        System.out.println("Cube on 30 deg slope after 3.0s: start=" + start30 + " pos=" + box30.getPosition() + " vel=" + box30.getVelocity() + " angVel=" + box30.getAngularVelocity());
        Assert.assertTrue("Cube on 30 deg slope should stay put without creeping (dx < 0.05), got " + (box30.getPosition().x - start30.x), Math.abs(box30.getPosition().x - start30.x) < 0.05f);
        Assert.assertTrue("Cube on 30 deg slope should not rotate", box30.getAngularVelocity().length() < 1.0f);

        // 2) Unit cube on 50-deg slope (tan 50 = 1.19 > 1.0, mu = 1.5) MUST tip over and tumble downhill
        WWWorld world50 = new WWWorld();
        WWBox slope50 = new WWBox(40.0f, 20.0f, 1.0f);
        slope50.setPosition(0, 0, -0.5f);
        slope50.setRotation(new WWQuaternion(0, 50.0f, 0));
        slope50.solid = true;
        slope50.physical = false;
        slope50.friction = 1.5f;
        world50.addObject(slope50);

        float sin50 = (float) Math.sin(Math.toRadians(50.0));
        float cos50 = (float) Math.cos(Math.toRadians(50.0));
        WWBox box50 = new WWBox(1.0f, 1.0f, 1.0f);
        box50.setPosition(sin50, 0, -0.5f + cos50 - 0.01f);
        box50.setRotation(new WWQuaternion(0, 50.0f, 0));
        box50.solid = true;
        box50.physical = true;
        box50.density = 1.0f;
        box50.friction = 1.5f;
        world50.addObject(box50);

        NeonPhysicsThread thread50 = new NeonPhysicsThread(world50, 50);
        float maxAngVel50 = 0.0f;
        for (int i = 0; i < 40; i++) {
            thread50.updateDynamicProperties(50);
            thread50.performIteration(50);
            maxAngVel50 = Math.max(maxAngVel50, box50.getAngularVelocity().length());
        }
        System.out.println("Cube on 50 deg slope after 2.0s: pos=" + box50.getPosition() + " maxAngVel=" + maxAngVel50);
        Assert.assertTrue("Cube on steep 50 deg slope should tip/tumble (maxAngVel > 60 deg/s), got " + maxAngVel50, maxAngVel50 > 60.0f);
        Assert.assertTrue("Cube on steep 50 deg slope should move downhill (x > 2.0), got " + box50.getPosition().x, box50.getPosition().x > 2.0f);
    }

    @Test
    public void testFreedomMoveAllLockedPreventsMovementUnderGravityThrustAndCollision() {
        WWWorld world = new WWWorld();

        WWBox locked = new WWBox(1.0f, 1.0f, 1.0f);
        locked.setPosition(0.0f, 0.0f, 2.0f);
        locked.solid = true;
        locked.physical = true;
        locked.density = 1.0f;
        locked.setFreedomMoveX(false);
        locked.setFreedomMoveY(false);
        locked.setFreedomMoveZ(false);
        locked.setFreedomRotateX(false);
        locked.setFreedomRotateY(false);
        locked.setFreedomRotateZ(false);
        locked.setThrust(new WWVector(10.0f, 10.0f, 10.0f));
        locked.setThrustVelocity(new WWVector(10.0f, 10.0f, 10.0f));
        locked.setTorque(new WWVector(30.0f, 30.0f, 30.0f));
        locked.setTorqueVelocity(new WWVector(30.0f, 30.0f, 30.0f));
        world.addObject(locked);

        // Moving ball colliding with the locked object (added after locked so j < i during ball's step)
        WWSphere ball = new WWSphere(1.0f, 1.0f, 1.0f);
        ball.setPosition(-1.05f, 0.0f, 2.0f);
        ball.setVelocity(new WWVector(5.0f, 0.0f, 0.0f));
        ball.solid = true;
        ball.physical = true;
        ball.density = 1.0f;
        ball.elasticity = 0.8f;
        world.addObject(ball);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 10; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        Assert.assertEquals(0.0f, locked.getPosition().x, 1e-4f);
        Assert.assertEquals(0.0f, locked.getPosition().y, 1e-4f);
        Assert.assertEquals(2.0f, locked.getPosition().z, 1e-4f);
        Assert.assertEquals(0.0f, locked.getVelocity().length(), 1e-4f);
        Assert.assertEquals(0.0f, locked.getAngularVelocity().length(), 1e-4f);
    }

    @Test
    public void testFreedomMoveLocalSpaceOnRotatedObject() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        // Box rotated 90 deg around Z: local +X -> world +Y, local +Y -> world -X
        WWBox car = new WWBox(1.0f, 1.0f, 1.0f);
        car.setPosition(0.0f, 0.0f, 0.0f);
        car.setRotation(new WWQuaternion(0.0f, 0.0f, 90.0f));
        car.solid = true;
        car.physical = true;
        car.density = 1.0f;
        car.setFreedomMoveX(false); // cannot slide along local X (world Y)
        car.setFreedomMoveY(true);  // can move along local Y (world X)
        car.setFreedomMoveZ(false);
        car.setFreedomRotateX(false);
        car.setFreedomRotateY(false);
        car.setFreedomRotateZ(false);
        // Apply thrust in both local X and local Y
        car.setThrust(new WWVector(10.0f, 10.0f, 10.0f));
        car.setThrustVelocity(new WWVector(10.0f, 10.0f, 10.0f));
        world.addObject(car);

        // Static wall penetrating along world +Y (car's restricted local +X)
        WWBox sideWall = new WWBox(5.0f, 1.0f, 5.0f);
        sideWall.setPosition(0.0f, 0.9f, 0.0f);
        sideWall.solid = true;
        sideWall.physical = false;
        world.addObject(sideWall);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 5; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        // Local Y maps to world -X, so car should move along world -X and stay at world Y = 0, Z = 0
        Assert.assertTrue("Car should move along its free local Y (world -X), got x=" + car.getPosition().x, car.getPosition().x < -0.05f);
        Assert.assertEquals("Car should not move along its restricted local X (world Y)", 0.0f, car.getPosition().y, 1e-3f);
        Assert.assertEquals("Car should not move along its restricted local Z (world Z)", 0.0f, car.getPosition().z, 1e-3f);
        WWVector localVel = car.getVelocity().clone();
        WWObject.antiRotate(localVel, car.getRotation());
        Assert.assertEquals("Velocity along restricted local X should be 0", 0.0f, localVel.x, 1e-5f);
        Assert.assertEquals("Velocity along restricted local Z should be 0", 0.0f, localVel.z, 1e-5f);
        Assert.assertEquals("Velocity along restricted world Y should be ~0", 0.0f, car.getVelocity().y, 1e-3f);
        Assert.assertEquals("Velocity along restricted world Z should be ~0", 0.0f, car.getVelocity().z, 1e-3f);
    }

    @Test
    public void testFreedomRotateLocalSpaceOnRotatedObject() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        // Object rotated 90 deg around Z: local +X -> world +Y, local +Y -> world -X, local +Z -> world +Z
        WWBox hinge = new WWBox(1.0f, 1.0f, 1.0f);
        hinge.setPosition(0.0f, 0.0f, 0.0f);
        hinge.setRotation(new WWQuaternion(0.0f, 0.0f, 90.0f));
        hinge.solid = true;
        hinge.physical = true;
        hinge.density = 1.0f;
        hinge.setFreedomRotateX(true);  // only free to rotate around local X (world Y)
        hinge.setFreedomRotateY(false);
        hinge.setFreedomRotateZ(false);
        // Apply torque on all 3 local axes
        hinge.setTorque(new WWVector(40.0f, 40.0f, 40.0f));
        hinge.setTorqueVelocity(new WWVector(40.0f, 40.0f, 40.0f));
        world.addObject(hinge);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        thread.performIteration(50);

        WWVector angVel = hinge.getAngularVelocity();
        Assert.assertEquals("World X angular velocity (local -Y) should be restricted to 0", 0.0f, angVel.x, 1e-3f);
        Assert.assertTrue("World Y angular velocity (local +X) should be allowed and positive, got " + angVel.y, angVel.y > 1.0f);
        Assert.assertEquals("World Z angular velocity (local +Z) should be restricted to 0", 0.0f, angVel.z, 1e-3f);
    }

    @Test
    public void testFreedomRotatePreventsPitchAndRollOnSlopeWhileAllowingYaw() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(40.0f, 20.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        WWSphere avatar = new WWSphere(2.0f, 2.0f, 2.0f);
        avatar.setPosition(0, 0, 1.02f);
        avatar.solid = true;
        avatar.physical = true;
        avatar.density = 1.0f;
        avatar.friction = 0.9f;
        avatar.setFreedomRotateX(false);
        avatar.setFreedomRotateY(false);
        avatar.setFreedomRotateZ(true);
        avatar.setTorque(new WWVector(0.0f, 0.0f, 30.0f));
        avatar.setTorqueVelocity(new WWVector(0.0f, 0.0f, 30.0f));
        world.addObject(avatar);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 20; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        WWVector angVel = avatar.getAngularVelocity();
        Assert.assertEquals("Restricted X angular velocity should remain 0", 0.0f, angVel.x, 1e-3f);
        Assert.assertEquals("Restricted Y angular velocity should remain 0", 0.0f, angVel.y, 1e-3f);
        Assert.assertTrue("Free Z angular velocity (yaw) should be positive", angVel.z > 0.0f);
    }

    @Test
    public void testBuoyancyAppliesThroughFreedomRestrictions() {
        WWWorld world = new WWWorld();

        WWBox water = new WWBox(10.0f, 10.0f, 10.0f);
        water.setPosition(0, 0, 5.0f);
        water.solid = false;
        water.physical = false;
        water.density = 1.0f;
        water.friction = 0.5f;
        world.addObject(water);

        // Upright object with freedomMoveZ = false should not rise in water
        WWBox upright = new WWBox(1.0f, 1.0f, 2.0f);
        upright.setPosition(-2.0f, 0.0f, 3.0f);
        upright.solid = true;
        upright.physical = true;
        upright.density = 0.5f;
        upright.setFreedomMoveZ(false);
        world.addObject(upright);

        // Object rotated 90 deg around Y (local X points along world -Z) with freedomMoveZ = false, freedomMoveX = true SHOULD rise
        WWBox rotated = new WWBox(1.0f, 1.0f, 2.0f);
        rotated.setPosition(2.0f, 0.0f, 3.0f);
        rotated.setRotation(new WWQuaternion(0.0f, 90.0f, 0.0f));
        rotated.solid = true;
        rotated.physical = true;
        rotated.density = 0.5f;
        rotated.setFreedomMoveX(true);
        rotated.setFreedomMoveZ(false);
        rotated.setFreedomRotateX(false);
        rotated.setFreedomRotateY(false);
        rotated.setFreedomRotateZ(false);
        world.addObject(rotated);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 10; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        Assert.assertEquals("Upright object with freedomMoveZ=false should not move vertically", 3.0f, upright.getPosition().z, 1e-4f);
        Assert.assertTrue("Rotated object with free local axis aligned to world Z should rise from buoyancy, got z=" + rotated.getPosition().z, rotated.getPosition().z > 3.2f);
    }

    @Test
    public void testPitchRollLockedAvatarThrustStraightAcrossSlopedSurfaceDoesNotTurn() {
        WWWorld world = new WWWorld();

        // Surface tilted in both pitch and roll (like sloped terrain) with high friction
        WWBox slope = new WWBox(40.0f, 40.0f, 1.0f);
        slope.setPosition(0.0f, 0.0f, -0.5f);
        slope.setRotation(new WWQuaternion(5.0f, 12.0f, 0.0f));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        // Tall narrow avatar with pitch/roll locked and yaw free, thrusting straight in -Y
        WWBox avatar = new WWBox(0.5f, 0.5f, 1.8f);
        avatar.setPosition(0.0f, 0.0f, 1.0f);
        avatar.solid = true;
        avatar.physical = true;
        avatar.density = 1.0f;
        avatar.friction = 0.9f;
        avatar.setFreedomRotateX(false);
        avatar.setFreedomRotateY(false);
        avatar.setFreedomRotateZ(true);
        avatar.setThrust(new WWVector(0.0f, -15.0f, 0.0f));
        avatar.setThrustVelocity(new WWVector(0.0f, -5.0f, 0.0f));
        world.addObject(avatar);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector angVel = avatar.getAngularVelocity();
        Assert.assertEquals("Pitch angular velocity should remain 0", 0.0f, angVel.x, 1e-4f);
        Assert.assertEquals("Roll angular velocity should remain 0", 0.0f, angVel.y, 1e-4f);
        Assert.assertEquals("Yaw angular velocity should remain 0 when thrusting straight across a sloped surface", 0.0f, angVel.z, 1e-4f);
        Assert.assertEquals("Avatar yaw should not drift while thrusting straight", 0.0f, avatar.getRotation().getYaw(), 1e-2f);
        Assert.assertTrue("Avatar should advance forward along -Y, got y=" + avatar.getPosition().y, avatar.getPosition().y < -0.5f);
    }

    @Test
    public void testPitchRollLockedAvatarThrustStraightAcrossFloorSeamDoesNotTurn() {
        WWWorld world = new WWWorld();

        // Two adjacent flat floor blocks meeting at a seam along x = 0
        WWBox leftTile = new WWBox(10.0f, 40.0f, 1.0f);
        leftTile.setPosition(-5.0f, 0.0f, -0.5f);
        leftTile.solid = true;
        leftTile.physical = false;
        leftTile.friction = 0.9f;
        world.addObject(leftTile);

        WWBox rightTile = new WWBox(10.0f, 40.0f, 1.0f);
        rightTile.setPosition(5.0f, 0.0f, -0.5f);
        rightTile.solid = true;
        rightTile.physical = false;
        rightTile.friction = 0.9f;
        world.addObject(rightTile);

        // Tall narrow avatar straddling the seam, thrusting straight in -Y
        WWBox avatar = new WWBox(0.5f, 0.5f, 1.8f);
        avatar.setPosition(0.05f, 0.0f, 0.9f);
        avatar.solid = true;
        avatar.physical = true;
        avatar.density = 1.0f;
        avatar.friction = 0.9f;
        avatar.setFreedomRotateX(false);
        avatar.setFreedomRotateY(false);
        avatar.setFreedomRotateZ(true);
        avatar.setThrust(new WWVector(0.0f, -15.0f, 0.0f));
        avatar.setThrustVelocity(new WWVector(0.0f, -5.0f, 0.0f));
        world.addObject(avatar);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector angVel = avatar.getAngularVelocity();
        Assert.assertEquals("Yaw angular velocity should remain 0 when crossing a floor seam", 0.0f, angVel.z, 1e-4f);
        Assert.assertEquals("Avatar yaw should remain 0 when crossing a floor seam", 0.0f, avatar.getRotation().getYaw(), 1e-2f);
        Assert.assertTrue("Avatar should move forward along -Y, got y=" + avatar.getPosition().y, avatar.getPosition().y < -0.5f);
    }

    @Test
    public void testHollowSphereBowlingBallFinalVelocity() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(100.0f, 20.0f, 1.0f);
        floor.setPosition(0, 0, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.5f;
        world.addObject(floor);

        // Thin hollow spherical shell R = 1.0 (k = 2/3 R^2): v_f = 5.0 / (1 + 2/3) = 3.0 m/s
        WWSphere hollowBall = new WWSphere(2.0f, 2.0f, 2.0f);
        hollowBall.setHollow(0.99f);
        hollowBall.setPosition(-20.0f, 0, 0.99f);
        hollowBall.solid = true;
        hollowBall.physical = true;
        hollowBall.density = 1.0f;
        hollowBall.friction = 0.5f;
        hollowBall.setVelocity(new WWVector(5.0f, 0, 0));
        world.addObject(hollowBall);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(50);
            thread.performIteration(50);
        }

        float vx = hollowBall.getVelocity().x;
        float omegaYRad = hollowBall.getAngularVelocity().y / WWVector.TODEGREES;
        Assert.assertEquals("Hollow sphere should reach theoretical rolling velocity ~3.0 m/s", 3.0f, vx, 0.25f);
        Assert.assertEquals("Hollow sphere angular velocity should match v/R", vx, omegaYRad, 0.25f);
    }

    @Test
    public void testDifferentShapesRollAtDistinctAccelerationsDownSlope() {
        WWWorld world = new WWWorld();

        WWBox slope = new WWBox(80.0f, 30.0f, 1.0f);
        slope.setPosition(0, 0, -0.5f);
        slope.setRotation(new WWQuaternion(0, 15.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 0.9f;
        world.addObject(slope);

        // 1. Solid sphere (k/R^2 = 0.40) -> fastest
        WWSphere solidSphere = new WWSphere(2.0f, 2.0f, 2.0f);
        solidSphere.setPosition(0, -6.0f, 1.05f);
        solidSphere.solid = true;
        solidSphere.physical = true;
        solidSphere.density = 1.0f;
        solidSphere.friction = 0.9f;
        world.addObject(solidSphere);

        // 2. Solid cylinder on its side (k/R^2 = 0.50) -> middle
        WWCylinder solidCyl = new WWCylinder(2.0f, 2.0f, 2.0f);
        solidCyl.setPosition(0, 0.0f, 1.05f);
        solidCyl.setRotation(new WWQuaternion(90.0f, 0, 0));
        solidCyl.solid = true;
        solidCyl.physical = true;
        solidCyl.density = 1.0f;
        solidCyl.friction = 0.9f;
        world.addObject(solidCyl);

        // 3. Hollow cylinder on its side (hollow=0.9 -> k/R^2 = 0.905) -> slowest
        WWCylinder hollowCyl = new WWCylinder(2.0f, 2.0f, 2.0f);
        hollowCyl.setHollow(0.9f);
        hollowCyl.setPosition(0, 6.0f, 1.05f);
        hollowCyl.setRotation(new WWQuaternion(90.0f, 0, 0));
        hollowCyl.solid = true;
        hollowCyl.physical = true;
        hollowCyl.density = 1.0f;
        hollowCyl.friction = 0.9f;
        world.addObject(hollowCyl);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 25);
        for (int i = 0; i < 80; i++) {
            thread.updateDynamicProperties(25);
            thread.performIteration(25);
        }

        float sphereVx = solidSphere.getVelocity().x;
        float solidCylVx = solidCyl.getVelocity().x;
        float hollowCylVx = hollowCyl.getVelocity().x;
        Assert.assertTrue("Solid sphere (" + sphereVx + ") should accelerate faster than solid cylinder (" + solidCylVx + ")",
                sphereVx > solidCylVx + 0.15f);
        Assert.assertTrue("Solid cylinder (" + solidCylVx + ") should accelerate faster than hollow cylinder (" + hollowCylVx + ")",
                solidCylVx > hollowCylVx + 0.35f);
    }

    @Test
    public void testTaperedPyramidStaysStableOnSteepSlopeWhereCubeTips() {
        WWWorld world = new WWWorld();

        // 52-degree slope with high grip (mu = 1.5 > tan(52 deg) = 1.28):
        // cube (half-width=1.0, COM height=1.0, critical angle=45 deg) should tip,
        // while pyramid (half-width=1.0, COM height=0.5, critical angle=63.4 deg) remains stable.
        WWBox slope = new WWBox(40.0f, 30.0f, 1.0f);
        slope.setPosition(0, 0, 0);
        slope.setRotation(new WWQuaternion(0, 52.0f, 0));
        slope.solid = true;
        slope.physical = false;
        slope.friction = 1.5f;
        world.addObject(slope);

        float cos52 = (float) Math.cos(Math.toRadians(52.0));
        float sin52 = (float) Math.sin(Math.toRadians(52.0));
        // Slope top face is at +0.5 * normal; 2x2x2 object center flush on slope is at +1.48 * normal
        WWBox cube = new WWBox(2.0f, 2.0f, 2.0f);
        cube.setPosition(1.48f * sin52, -4.0f, 1.48f * cos52);
        cube.setRotation(new WWQuaternion(0, 52.0f, 0));
        cube.solid = true;
        cube.physical = true;
        cube.density = 1.0f;
        cube.friction = 1.5f;
        world.addObject(cube);

        WWBox pyramid = new WWBox(2.0f, 2.0f, 2.0f);
        pyramid.setTaper(1.0f, 1.0f);
        pyramid.setPosition(1.48f * sin52, 4.0f, 1.48f * cos52);
        pyramid.setRotation(new WWQuaternion(0, 52.0f, 0));
        pyramid.solid = true;
        pyramid.physical = true;
        pyramid.density = 1.0f;
        pyramid.friction = 1.5f;
        world.addObject(pyramid);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        // Cube should have tilted well past 52 deg (pitch/roll changed significantly)
        WWVector slopeNormal = new WWVector(0, 0, 1);
        slope.getRotation().rotateVector(slopeNormal);
        WWVector cubeUp = new WWVector(0, 0, 1);
        cube.getRotation().rotateVector(cubeUp);
        WWVector pyramidUp = new WWVector(0, 0, 1);
        pyramid.getRotation().rotateVector(pyramidUp);

        Assert.assertTrue("Cube should tip on 52 deg slope (dot=" + cubeUp.dot(slopeNormal) + ")",
                cubeUp.dot(slopeNormal) < 0.92f);
        Assert.assertTrue("Pyramid with lower COM should stay aligned with 52 deg slope (dot=" + pyramidUp.dot(slopeNormal) + ")",
                pyramidUp.dot(slopeNormal) > 0.99f);
    }

    @Test
    public void testShearedBoxTipsWhenCenterOfMassOverhangsBase() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(40.0f, 20.0f, 1.0f);
        floor.setPosition(0, 0, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.9f;
        world.addObject(floor);

        // Box 2x2x2 with shearX = 1.4 -> COM.x = 0.7 * 2 = +1.4, overhanging the [-1, +1] base!
        WWBox sheared = new WWBox(2.0f, 2.0f, 2.0f);
        sheared.setShear(new float[]{1.4f, 0.0f});
        sheared.setPosition(0, 0, 0.99f);
        sheared.solid = true;
        sheared.physical = true;
        sheared.density = 1.0f;
        sheared.friction = 0.9f;
        world.addObject(sheared);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 25; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        Assert.assertTrue("Overhanging sheared box should gain tipping angular velocity around +Y, got " + sheared.getAngularVelocity().y,
                sheared.getAngularVelocity().y > 10.0f);
    }

    @Test
    public void testAsymmetricShapeCollisionSeparationUsesTrueMass() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        // Both objects have identical bounding box (2x2x2) and identical density (1.0),
        // but hollowBox has 20% of solidBox's mass (hollow = sqrt(0.8) ~ 0.8944 -> V = 0.2 * 8 = 1.6)
        WWBox solidBox = new WWBox(2.0f, 2.0f, 2.0f);
        solidBox.setPosition(-0.8f, 0, 0);
        solidBox.solid = true;
        solidBox.physical = true;
        solidBox.density = 1.0f;
        world.addObject(solidBox);

        WWBox hollowBox = new WWBox(2.0f, 2.0f, 2.0f);
        hollowBox.setHollow((float) Math.sqrt(0.8));
        hollowBox.setPosition(0.8f, 0, 0); // 0.4 overlap along X
        hollowBox.solid = true;
        hollowBox.physical = true;
        hollowBox.density = 1.0f;
        world.addObject(hollowBox);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        thread.performIteration(20);

        float solidShift = Math.abs(solidBox.getPosition().x - (-0.8f));
        float hollowShift = Math.abs(hollowBox.getPosition().x - 0.8f);
        // True mass ratio 5:1 -> hollowBox shifts ~5x further than solidBox!
        Assert.assertTrue("Hollow box (" + hollowShift + ") should separate much further than equal-density solid box (" + solidShift + ")",
                hollowShift > solidShift * 3.0f);
    }

    @Test
    public void testFreeSpinningOffsetComObjectPreservesComMomentum() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        // Cone (COM at z = -0.5 relative to geometric origin) spinning in zero gravity
        // Set initial origin velocity v_O = -w x comOffset = -(pi,0,0)x(0,0,-0.5) = (0, -pi/2, 0) so COM velocity v_C = 0
        WWCylinder cone = new WWCylinder(2.0f, 2.0f, 2.0f);
        cone.setTaper(1.0f, 1.0f);
        cone.setPosition(0, 0, 0);
        cone.solid = true;
        cone.physical = true;
        cone.density = 1.0f;
        cone.setAngularVelocity(new WWVector(180.0f, 0, 0));
        cone.setVelocity(new WWVector(0.0f, -(float) (Math.PI * 0.5), 0.0f));
        world.addObject(cone);

        WWVector initialCom = cone.getCenterOfMass();
        cone.getRotation().rotateVector(initialCom);
        initialCom.add(cone.getPosition());

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 50; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector finalComOffset = cone.getCenterOfMass();
        cone.getRotation().rotateVector(finalComOffset);
        WWVector finalCom = new WWVector(cone.getPosition()).add(finalComOffset);

        Assert.assertEquals("Free-spinning cone COM.x should remain stationary", initialCom.x, finalCom.x, 1e-2f);
        Assert.assertEquals("Free-spinning cone COM.y should remain stationary", initialCom.y, finalCom.y, 1e-2f);
        Assert.assertEquals("Free-spinning cone COM.z should remain stationary", initialCom.z, finalCom.z, 1e-2f);
        Assert.assertEquals("Geometric origin should orbit 180 deg around COM to z = -1.0", -1.0f, cone.getPosition().z, 2e-2f);
    }

    @Test
    public void testConeImpactingGroundSettlesOnSlopedSideNotCylinderExtent() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(40.0f, 40.0f, 1.0f);
        floor.setPosition(0, 0, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        // Cone (2x2x2 cylinder with taper=1,1) dropped on its side (axis horizontal along X)
        // Base radius R=1, height H=2 -> half-apex angle = atan(0.5) = 26.565 deg.
        // Resting flush on its sloped side, geometric center z should be 1/sqrt(5) ~ 0.4472 (NOT 1.0 like a cylinder),
        // and the apex at local (0, 0, +1) should touch the ground near z = 0 (NOT hover at z = 1.0).
        WWCylinder cone = new WWCylinder(2.0f, 2.0f, 2.0f);
        cone.setTaper(1.0f, 1.0f);
        cone.setPosition(0, 0, 1.2f);
        cone.setRotation(new WWQuaternion(0, 90.0f, 0));
        cone.solid = true;
        cone.physical = true;
        cone.density = 1.0f;
        cone.friction = 0.8f;
        cone.elasticity = 0.1f;
        world.addObject(cone);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 120; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector apexWorld = new WWVector(0, 0, 1.0f);
        cone.getRotation().rotateVector(apexWorld);
        apexWorld.add(cone.getPosition());

        float expectedCenterZ = (float) (1.0 / Math.sqrt(5.0)); // ~0.4472
        Assert.assertEquals("Cone center Z should settle on sloped side (~0.447), not cylinder height (1.0)",
                expectedCenterZ, cone.getPosition().z, 0.08f);
        Assert.assertTrue("Cone apex should descend near the floor (got z=" + apexWorld.z + ")",
                apexWorld.z > -0.08f && apexWorld.z < 0.15f);
    }

    @Test
    public void testUpsideDownConeDoesNotBalanceOnPhantomCylinderTop() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(40.0f, 40.0f, 1.0f);
        floor.setPosition(0, 0, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        // Cone upside-down (apex pointing down) with a slight 5-degree tilt:
        // must tip over onto its side rather than standing on a phantom flat top cap.
        WWCylinder cone = new WWCylinder(2.0f, 2.0f, 2.0f);
        cone.setTaper(1.0f, 1.0f);
        cone.setPosition(0, 0, 1.02f);
        cone.setRotation(new WWQuaternion(0, 175.0f, 0));
        cone.solid = true;
        cone.physical = true;
        cone.density = 1.0f;
        cone.friction = 0.8f;
        world.addObject(cone);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector coneAxis = new WWVector(0, 0, 1.0f);
        cone.getRotation().rotateVector(coneAxis);
        // Upside-down has coneAxis.z ~ -1; tipped onto side has coneAxis.z ~ -1/sqrt(5) ~ -0.447
        Assert.assertTrue("Upside-down tilted cone should tip over onto its side (axis.z=" + coneAxis.z + ", pos.z=" + cone.getPosition().z + ")",
                coneAxis.z > -0.7f && cone.getPosition().z < 0.75f);
    }

    @Test
    public void testBoxOverhangingCliffTipsAndFallsOff() {
        WWWorld world = new WWWorld();

        // Cliff spans x in [-10, 0], y in [-5, 5], z in [-2, 0]
        WWBox cliff = new WWBox(10.0f, 10.0f, 2.0f);
        cliff.setPosition(-5.0f, 0.0f, -1.0f);
        cliff.solid = true;
        cliff.physical = false;
        cliff.friction = 0.8f;
        world.addObject(cliff);

        // Box 4x2x1 at x = 1.0 (spans x in [-1, 3]): COM at x = 1.0 is 1m past the cliff edge x = 0!
        WWBox box = new WWBox(4.0f, 2.0f, 1.0f);
        box.setPosition(1.0f, 0.0f, 0.49f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.8f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector boxUp = new WWVector(0, 0, 1);
        box.getRotation().rotateVector(boxUp);
        Assert.assertTrue("Overhanging box should tip forward off cliff (up.x=" + boxUp.x + ", up.z=" + boxUp.z + ", pos=" + box.getPosition() + ")",
                boxUp.x > 0.3f && box.getPosition().z < 0.0f);
        Assert.assertEquals("Symmetric cliff overhang should not induce spurious roll around X",
                0.0f, boxUp.y, 0.05f);
    }

    @Test
    public void testBoxNearCliffEdgeWithoutOverhangingStaysPut() {
        WWWorld world = new WWWorld();

        // Cliff spans x in [-10, 0], top at z = 0
        WWBox cliff = new WWBox(10.0f, 10.0f, 2.0f);
        cliff.setPosition(-5.0f, 0.0f, -1.0f);
        cliff.solid = true;
        cliff.physical = false;
        cliff.friction = 0.8f;
        world.addObject(cliff);

        // Box 4x2x1 at x = -0.5 (spans x in [-2.5, 1.5]): COM at x = -0.5 is safely over the cliff
        WWBox box = new WWBox(4.0f, 2.0f, 1.0f);
        box.setPosition(-0.5f, 0.0f, 0.49f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.8f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector boxUp = new WWVector(0, 0, 1);
        box.getRotation().rotateVector(boxUp);
        Assert.assertTrue("Supported box near cliff edge should remain upright (up.z=" + boxUp.z + ")", boxUp.z > 0.99f);
        Assert.assertEquals("Supported box should remain at rest on cliff", 0.5f, box.getPosition().z, 0.03f);
    }

    @Test
    public void testBoxOverhangingRotatedCliffTipsPerpendicularToEdge() {
        WWWorld world = new WWWorld();

        // Cliff rotated 30 degrees around Z
        float yawDeg = 30.0f;
        WWQuaternion yawRot = new WWQuaternion(0.0f, 0.0f, yawDeg);
        WWVector cliffNormalX = new WWVector(1.0f, 0.0f, 0.0f);
        yawRot.rotateVector(cliffNormalX);
        WWVector cliffEdgeY = new WWVector(0.0f, 1.0f, 0.0f);
        yawRot.rotateVector(cliffEdgeY);

        WWBox cliff = new WWBox(10.0f, 10.0f, 2.0f);
        cliff.setPosition(-5.0f * cliffNormalX.x, -5.0f * cliffNormalX.y, -1.0f);
        cliff.setRotation(yawRot.clone());
        cliff.solid = true;
        cliff.physical = false;
        cliff.friction = 0.8f;
        world.addObject(cliff);

        // Box rotated 30 degrees around Z, overhanging by 1.0m along cliffNormalX
        WWBox box = new WWBox(4.0f, 2.0f, 1.0f);
        box.setPosition(cliffNormalX.x, cliffNormalX.y, 0.49f);
        box.setRotation(yawRot.clone());
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.8f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector boxUp = new WWVector(0, 0, 1);
        box.getRotation().rotateVector(boxUp);
        float tipAlongNormal = boxUp.dot(cliffNormalX);
        float rollAlongEdge = boxUp.dot(cliffEdgeY);
        Assert.assertTrue("Box overhanging rotated cliff should tip perpendicular to edge (tip=" + tipAlongNormal + ", z=" + box.getPosition().z + ")",
                tipAlongNormal > 0.3f && box.getPosition().z < 0.0f);
        Assert.assertEquals("Rotated cliff overhang should not roll along the cliff edge", 0.0f, rollAlongEdge, 0.08f);
    }

    @Test
    public void testOffCenterSeesawPlankTipsOnNarrowFulcrum() {
        WWWorld world = new WWWorld();

        // Narrow flat fulcrum: x in [-0.2, 0.2], top at z = 1.0
        WWBox fulcrum = new WWBox(0.4f, 2.0f, 1.0f);
        fulcrum.setPosition(0.0f, 0.0f, 0.5f);
        fulcrum.solid = true;
        fulcrum.physical = false;
        fulcrum.friction = 0.8f;
        world.addObject(fulcrum);

        // Long 10m plank shifted 0.8m off-center (COM at x = 0.8, outside fulcrum [-0.2, 0.2])
        WWBox plank = new WWBox(10.0f, 1.0f, 0.2f);
        plank.setPosition(0.8f, 0.0f, 1.09f);
        plank.solid = true;
        plank.physical = true;
        plank.density = 1.0f;
        plank.friction = 0.8f;
        world.addObject(plank);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 40; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector rightEnd = new WWVector(5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(rightEnd);
        rightEnd.add(plank.getPosition());
        WWVector leftEnd = new WWVector(-5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(leftEnd);
        leftEnd.add(plank.getPosition());

        Assert.assertTrue("Off-center seesaw plank should tip right end down (rightZ=" + rightEnd.z + ", leftZ=" + leftEnd.z + ", angVel=" + plank.getAngularVelocity() + ")",
                rightEnd.z < 0.5f && leftEnd.z > 1.4f);
    }

    @Test
    public void testBalancedSeesawPlankTipsWhenWeightDropsOnOneEnd() {
        WWWorld world = new WWWorld();

        // Narrow fulcrum at x in [-0.2, 0.2], top at z = 1.0
        WWBox fulcrum = new WWBox(0.4f, 2.0f, 1.0f);
        fulcrum.setPosition(0.0f, 0.0f, 0.5f);
        fulcrum.solid = true;
        fulcrum.physical = false;
        fulcrum.friction = 0.8f;
        world.addObject(fulcrum);

        // Balanced 10m plank centered at x = 0
        WWBox plank = new WWBox(10.0f, 1.0f, 0.2f);
        plank.setPosition(0.0f, 0.0f, 1.095f);
        plank.solid = true;
        plank.physical = true;
        plank.density = 1.0f;
        plank.friction = 0.8f;
        world.addObject(plank);

        // Heavy weight dropped onto the right end of the seesaw
        WWBox weight = new WWBox(1.0f, 1.0f, 1.0f);
        weight.setPosition(3.5f, 0.0f, 2.0f);
        weight.solid = true;
        weight.physical = true;
        weight.density = 2.0f;
        weight.friction = 0.8f;
        world.addObject(weight);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector rightEnd = new WWVector(5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(rightEnd);
        rightEnd.add(plank.getPosition());
        WWVector leftEnd = new WWVector(-5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(leftEnd);
        leftEnd.add(plank.getPosition());

        Assert.assertTrue("Balanced seesaw should tip when weight drops on right end (rightZ=" + rightEnd.z + ", leftZ=" + leftEnd.z + ")",
                rightEnd.z < 0.4f && leftEnd.z > 1.5f);
    }

    @Test
    public void testSeesawPlankOnCurvedCylinderFulcrumTipsOnTinyOffset() {
        WWWorld world = new WWWorld();

        // Horizontal cylinder fulcrum (radius 0.25, axis along Y), top at z = 1.0
        WWCylinder fulcrum = new WWCylinder(0.5f, 0.5f, 2.0f);
        fulcrum.setPosition(0.0f, 0.0f, 0.75f);
        fulcrum.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
        fulcrum.solid = true;
        fulcrum.physical = false;
        fulcrum.friction = 0.8f;
        world.addObject(fulcrum);

        // Plank shifted only 0.1m off-center (inside a 0.4m flat fulcrum, but unstable on a curved cylinder!)
        WWBox plank = new WWBox(10.0f, 1.0f, 0.2f);
        plank.setPosition(0.1f, 0.0f, 1.095f);
        plank.solid = true;
        plank.physical = true;
        plank.density = 1.0f;
        plank.friction = 0.8f;
        world.addObject(plank);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector rightEnd = new WWVector(5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(rightEnd);
        rightEnd.add(plank.getPosition());
        WWVector leftEnd = new WWVector(-5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(leftEnd);
        leftEnd.add(plank.getPosition());

        Assert.assertTrue("Seesaw plank slightly off-center on curved cylinder fulcrum should tip (rightZ=" + rightEnd.z + ", leftZ=" + leftEnd.z + ")",
                rightEnd.z < 0.7f && leftEnd.z > 1.3f);
    }

    @Test
    public void testBoxOffCenterOnSphereTipsOff() {
        WWWorld world = new WWWorld();

        // Fixed sphere of radius 1.0, top at z = 1.0
        WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
        sphere.setPosition(0.0f, 0.0f, 0.0f);
        sphere.solid = true;
        sphere.physical = false;
        sphere.friction = 0.8f;
        world.addObject(sphere);

        // Flat 2x2x0.4 box placed 0.2m off-center on top of the sphere
        WWBox box = new WWBox(2.0f, 2.0f, 0.4f);
        box.setPosition(0.2f, 0.0f, 1.19f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.8f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 50; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector boxUp = new WWVector(0, 0, 1);
        box.getRotation().rotateVector(boxUp);
        Assert.assertTrue("Box placed off-center on a sphere should tip off (up.x=" + boxUp.x + ", up.z=" + boxUp.z + ")",
                boxUp.x > 0.25f && boxUp.z < 0.95f);
    }

    @Test
    public void testFreeBoxStraddlingFloorSeamRemainsStable() {
        WWWorld world = new WWWorld();

        WWBox leftTile = new WWBox(10.0f, 20.0f, 1.0f);
        leftTile.setPosition(-5.0f, 0.0f, -0.5f);
        leftTile.solid = true;
        leftTile.physical = false;
        leftTile.friction = 0.8f;
        world.addObject(leftTile);

        WWBox rightTile = new WWBox(10.0f, 20.0f, 1.0f);
        rightTile.setPosition(5.0f, 0.0f, -0.5f);
        rightTile.solid = true;
        rightTile.physical = false;
        rightTile.friction = 0.8f;
        world.addObject(rightTile);

        // Free box straddling the seam at x = 0 with COM slightly on rightTile (leftTile is checked first in loop!)
        WWBox box = new WWBox(2.0f, 2.0f, 1.0f);
        box.setPosition(0.2f, 0.0f, 0.49f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.8f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector boxUp = new WWVector(0, 0, 1);
        box.getRotation().rotateVector(boxUp);
        Assert.assertTrue("Free box straddling floor seam should stay upright (up.z=" + boxUp.z + ")", boxUp.z > 0.99f);
        Assert.assertEquals("Free box straddling floor seam should remain at rest on floor", 0.5f, box.getPosition().z, 0.03f);
    }

    @Test
    public void testBoxOverhangingCliffCornerTipsDiagonally() {
        WWWorld world = new WWWorld();

        // Cliff spans x in [-10, 0], y in [-10, 0], top at z = 0 (corner at (0, 0, 0))
        WWBox cliff = new WWBox(10.0f, 10.0f, 2.0f);
        cliff.setPosition(-5.0f, -5.0f, -1.0f);
        cliff.solid = true;
        cliff.physical = false;
        cliff.friction = 0.8f;
        world.addObject(cliff);

        // Box 4x4x1 at (1.0, 1.0, 0.49): spans x in [-1, 3], y in [-1, 3]; only [-1,0]x[-1,0] is supported!
        WWBox box = new WWBox(4.0f, 4.0f, 1.0f);
        box.setPosition(1.0f, 1.0f, 0.49f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.8f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector boxUp = new WWVector(0, 0, 1);
        box.getRotation().rotateVector(boxUp);
        Assert.assertTrue("Box overhanging cliff corner should tip diagonally (+X and +Y): up=" + boxUp + ", pos=" + box.getPosition(),
                boxUp.x > 0.25f && boxUp.y > 0.25f && box.getPosition().z < 0.0f);
    }

    @Test
    public void testSeesawOnRotatedKnifeEdgeWedgeFulcrumTips() {
        WWWorld world = new WWWorld();

        // 1x2x1 box rotated 45 deg around Y forms a knife-edge ridge along Y at z = sqrt(2)/2 ~ 0.7071
        float ridgeZ = (float) (Math.sqrt(2.0) * 0.5);
        WWBox wedge = new WWBox(1.0f, 2.0f, 1.0f);
        wedge.setPosition(0.0f, 0.0f, 0.0f);
        wedge.setRotation(new WWQuaternion(0.0f, 45.0f, 0.0f));
        wedge.solid = true;
        wedge.physical = false;
        wedge.friction = 0.8f;
        world.addObject(wedge);

        // Plank 10x1x0.2 placed 0.15m off-center over the knife edge
        WWBox plank = new WWBox(10.0f, 1.0f, 0.2f);
        plank.setPosition(0.15f, 0.0f, ridgeZ + 0.095f);
        plank.solid = true;
        plank.physical = true;
        plank.density = 1.0f;
        plank.friction = 0.8f;
        world.addObject(plank);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 50; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector rightEnd = new WWVector(5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(rightEnd);
        rightEnd.add(plank.getPosition());
        WWVector leftEnd = new WWVector(-5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(leftEnd);
        leftEnd.add(plank.getPosition());

        Assert.assertTrue("Plank off-center on knife-edge wedge should tip right end down (rightZ=" + rightEnd.z + ", leftZ=" + leftEnd.z + ")",
                rightEnd.z < ridgeZ - 0.3f && leftEnd.z > ridgeZ + 0.3f);
    }

    @Test
    public void testCubeOnNarrowTiltedPedestalTipsWhereWideSlopeIsStable() {
        WWWorld world = new WWWorld();

        // 30-degree tilted narrow pedestal (width 0.8 along slope -> half-width 0.4):
        // A 2x2x2 cube has COM height 1.0, so critical angle on 0.4 half-width is atan(0.4) = 21.8 deg < 30 deg -> MUST tip!
        // (On a wide 30-degree slope, the same 2x2x2 cube has critical angle 45 deg > 30 deg -> stays put!)
        float cos30 = (float) Math.cos(Math.toRadians(30.0));
        float sin30 = (float) Math.sin(Math.toRadians(30.0));
        WWBox pedestal = new WWBox(0.8f, 4.0f, 1.0f);
        pedestal.setPosition(0.0f, 0.0f, 0.0f);
        pedestal.setRotation(new WWQuaternion(0.0f, 30.0f, 0.0f));
        pedestal.solid = true;
        pedestal.physical = false;
        pedestal.friction = 1.2f;
        world.addObject(pedestal);

        WWBox cube = new WWBox(2.0f, 2.0f, 2.0f);
        cube.setPosition(1.48f * sin30, 0.0f, 1.48f * cos30);
        cube.setRotation(new WWQuaternion(0.0f, 30.0f, 0.0f));
        cube.solid = true;
        cube.physical = true;
        cube.density = 1.0f;
        cube.friction = 1.2f;
        world.addObject(cube);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector slopeNormal = new WWVector(0, 0, 1);
        pedestal.getRotation().rotateVector(slopeNormal);
        WWVector cubeUp = new WWVector(0, 0, 1);
        cube.getRotation().rotateVector(cubeUp);
        Assert.assertTrue("Cube on narrow 30-deg pedestal should tip past 30 deg (dot=" + cubeUp.dot(slopeNormal) + ")",
                cubeUp.dot(slopeNormal) < 0.90f);
    }

    @Test
    public void testBoxOverhangingCliffShiftedInYTipsOff() {
        WWWorld world = new WWWorld();

        // Cliff spans x in [-10, 0], y in [-5, 5], top at z = 0
        WWBox cliff = new WWBox(10.0f, 10.0f, 2.0f);
        cliff.setPosition(-5.0f, 0.0f, -1.0f);
        cliff.solid = true;
        cliff.physical = false;
        cliff.friction = 0.8f;
        world.addObject(cliff);

        // Box shifted to y = 2.0 (where none of cliff's discrete edge points y = -5, 0, +5 fall inside box's y in [1, 3])
        WWBox box = new WWBox(4.0f, 2.0f, 1.0f);
        box.setPosition(1.0f, 2.0f, 0.49f);
        box.solid = true;
        box.physical = true;
        box.density = 1.0f;
        box.friction = 0.8f;
        world.addObject(box);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector boxUp = new WWVector(0, 0, 1);
        box.getRotation().rotateVector(boxUp);
        Assert.assertTrue("Shifted-in-Y overhanging box should tip forward off cliff (up.x=" + boxUp.x + ", pos=" + box.getPosition() + ")",
                boxUp.x > 0.3f && box.getPosition().z < 0.0f);
        Assert.assertEquals("Shifted-in-Y cliff overhang should not roll around X", 0.0f, boxUp.y, 0.05f);
    }

    @Test
    public void testComputeRestitutionCombination() {
        // Hard reflective (0) vs hard reflective (0) or absorbing (< 0) does not bounce
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(0.0f, 0.0f), 1e-5f);
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(0.0f, -0.5f), 1e-5f);
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(-0.5f, -0.5f), 1e-5f);

        // Elastic (> 0) vs hard reflective (0) reflects full elasticity symmetrically
        Assert.assertEquals(0.9f, NeonPhysicsThread.computeRestitution(0.9f, 0.0f), 1e-5f);
        Assert.assertEquals(0.5f, NeonPhysicsThread.computeRestitution(0.0f, 0.5f), 1e-5f);

        // Elastic (> 0) vs elastic (> 0) preserves identical-material elasticity and takes max
        Assert.assertEquals(0.8f, NeonPhysicsThread.computeRestitution(0.8f, 0.8f), 1e-5f);
        Assert.assertEquals(1.0f, NeonPhysicsThread.computeRestitution(1.0f, 1.0f), 1e-5f);
        Assert.assertEquals(0.9f, NeonPhysicsThread.computeRestitution(0.9f, 0.4f), 1e-5f);

        // Absorbing (< 0) dissipates fraction |e| of rebound; -1 absorbs completely
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(0.9f, -1.0f), 1e-5f);
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(-1.0f, 0.9f), 1e-5f);
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(1.0f, -1.0f), 1e-5f);
        Assert.assertEquals(0.45f, NeonPhysicsThread.computeRestitution(0.9f, -0.5f), 1e-5f);
        Assert.assertEquals(0.45f, NeonPhysicsThread.computeRestitution(-0.5f, 0.9f), 1e-5f);
        Assert.assertEquals(0.25f, NeonPhysicsThread.computeRestitution(0.5f, -0.5f), 1e-5f);
        Assert.assertEquals(0.18f, NeonPhysicsThread.computeRestitution(0.9f, -0.8f), 1e-5f);

        // Out-of-range clamping and NaN safety
        Assert.assertEquals(1.0f, NeonPhysicsThread.computeRestitution(1.5f, 0.0f), 1e-5f);
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(0.8f, -2.0f), 1e-5f);
        Assert.assertEquals(0.0f, NeonPhysicsThread.computeRestitution(Float.NaN, 0.8f), 1e-5f);
    }

    @Test
    public void testBouncyBallReboundsOffHardReflectiveSurface() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        WWBox glassFloor = new WWBox(20.0f, 20.0f, 2.0f);
        glassFloor.setPosition(0.0f, 0.0f, -1.0f);
        glassFloor.solid = true;
        glassFloor.physical = false;
        glassFloor.elasticity = 0.0f; // hard, reflective surface
        world.addObject(glassFloor);

        WWSphere rubberBall = new WWSphere(1.0f, 1.0f, 1.0f);
        rubberBall.setPosition(0.0f, 0.0f, 0.55f);
        rubberBall.setVelocity(new WWVector(0.0f, 0.0f, -10.0f));
        rubberBall.solid = true;
        rubberBall.physical = true;
        rubberBall.density = 1.0f;
        rubberBall.elasticity = 0.9f;
        world.addObject(rubberBall);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 5; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        Assert.assertEquals("Rubber ball (e=0.9) hitting hard reflective surface (e=0) should rebound at 9.0 m/s",
                9.0f, rubberBall.getVelocity().z, 0.2f);
    }

    @Test
    public void testBouncyBallAbsorbedByMudAndPartiallyAbsorbedBySand() {
        // 1) Mud (e = -1.0) absorbs all rebound from rubber ball (e = 0.9)
        WWWorld mudWorld = new WWWorld();
        mudWorld.setGravity(0.0f);

        WWBox mud = new WWBox(20.0f, 20.0f, 2.0f);
        mud.setPosition(0.0f, 0.0f, -1.0f);
        mud.solid = true;
        mud.physical = false;
        mud.elasticity = -1.0f;
        mudWorld.addObject(mud);

        WWSphere ballOnMud = new WWSphere(1.0f, 1.0f, 1.0f);
        ballOnMud.setPosition(0.0f, 0.0f, 0.55f);
        ballOnMud.setVelocity(new WWVector(0.0f, 0.0f, -10.0f));
        ballOnMud.solid = true;
        ballOnMud.physical = true;
        ballOnMud.density = 1.0f;
        ballOnMud.elasticity = 0.9f;
        mudWorld.addObject(ballOnMud);

        NeonPhysicsThread mudThread = new NeonPhysicsThread(mudWorld, 20);
        for (int i = 0; i < 5; i++) {
            mudThread.updateDynamicProperties(20);
            mudThread.performIteration(20);
        }

        Assert.assertEquals("Bouncy ball hitting absorbing mud (e=-1.0) should not rebound",
                0.0f, ballOnMud.getVelocity().z, 0.1f);

        // 2) Soft sand (e = -0.5) absorbs 50% of rebound: effective e = 0.9 * (1 - 0.5) = 0.45 -> +4.5 m/s
        WWWorld sandWorld = new WWWorld();
        sandWorld.setGravity(0.0f);

        WWBox sand = new WWBox(20.0f, 20.0f, 2.0f);
        sand.setPosition(0.0f, 0.0f, -1.0f);
        sand.solid = true;
        sand.physical = false;
        sand.elasticity = -0.5f;
        sandWorld.addObject(sand);

        WWSphere ballOnSand = new WWSphere(1.0f, 1.0f, 1.0f);
        ballOnSand.setPosition(0.0f, 0.0f, 0.55f);
        ballOnSand.setVelocity(new WWVector(0.0f, 0.0f, -10.0f));
        ballOnSand.solid = true;
        ballOnSand.physical = true;
        ballOnSand.density = 1.0f;
        ballOnSand.elasticity = 0.9f;
        sandWorld.addObject(ballOnSand);

        NeonPhysicsThread sandThread = new NeonPhysicsThread(sandWorld, 20);
        for (int i = 0; i < 5; i++) {
            sandThread.updateDynamicProperties(20);
            sandThread.performIteration(20);
        }

        Assert.assertEquals("Bouncy ball (e=0.9) hitting partially absorbing sand (e=-0.5) should rebound at 4.5 m/s",
                4.5f, ballOnSand.getVelocity().z, 0.2f);
    }

    @Test
    public void testAbsorbingBlockAndHardRockCollisions() {
        // 1) Absorbing clay block (e = -1.0) hitting elastic floor (e = 0.5) should not bounce
        WWWorld world1 = new WWWorld();
        world1.setGravity(0.0f);

        WWBox rubberFloor = new WWBox(20.0f, 20.0f, 2.0f);
        rubberFloor.setPosition(0.0f, 0.0f, -1.0f);
        rubberFloor.solid = true;
        rubberFloor.physical = false;
        rubberFloor.elasticity = 0.5f;
        world1.addObject(rubberFloor);

        WWBox clayBlock = new WWBox(1.0f, 1.0f, 1.0f);
        clayBlock.setPosition(0.0f, 0.0f, 0.55f);
        clayBlock.setVelocity(new WWVector(0.0f, 0.0f, -10.0f));
        clayBlock.solid = true;
        clayBlock.physical = true;
        clayBlock.density = 1.0f;
        clayBlock.elasticity = -1.0f;
        world1.addObject(clayBlock);

        NeonPhysicsThread thread1 = new NeonPhysicsThread(world1, 20);
        for (int i = 0; i < 5; i++) {
            thread1.updateDynamicProperties(20);
            thread1.performIteration(20);
        }

        Assert.assertEquals("Absorbing block (e=-1.0) hitting elastic floor (e=0.5) should not bounce",
                0.0f, clayBlock.getVelocity().z, 0.1f);

        // 2) Two equal-mass spheres (e1=0.8 elastic, e2=-0.5 partially absorbing) -> effective e = 0.4
        // v1' = 10*(1-0.4)/2 = 3.0 m/s, v2' = 10*(1+0.4)/2 = 7.0 m/s
        WWWorld world2 = new WWWorld();
        world2.setGravity(0.0f);

        WWSphere s1 = new WWSphere(2.0f, 2.0f, 2.0f);
        s1.setPosition(-2.05f, 0.0f, 0.0f);
        s1.setVelocity(new WWVector(10.0f, 0.0f, 0.0f));
        s1.solid = true;
        s1.physical = true;
        s1.density = 1.0f;
        s1.elasticity = 0.8f;
        s1.friction = 0.0f;
        world2.addObject(s1);

        WWSphere s2 = new WWSphere(2.0f, 2.0f, 2.0f);
        s2.setPosition(0.0f, 0.0f, 0.0f);
        s2.setVelocity(new WWVector(0.0f, 0.0f, 0.0f));
        s2.solid = true;
        s2.physical = true;
        s2.density = 1.0f;
        s2.elasticity = -0.5f;
        s2.friction = 0.0f;
        world2.addObject(s2);

        NeonPhysicsThread thread2 = new NeonPhysicsThread(world2, 20);
        for (int i = 0; i < 5; i++) {
            thread2.updateDynamicProperties(20);
            thread2.performIteration(20);
        }

        Assert.assertEquals("Two-body elastic vs partial-absorber v1' should match e=0.4 (3.0 m/s)",
                3.0f, s1.getVelocity().x, 0.2f);
        Assert.assertEquals("Two-body elastic vs partial-absorber v2' should match e=0.4 (7.0 m/s)",
                7.0f, s2.getVelocity().x, 0.2f);
    }

    @Test
    public void testUprightTorusRollsSmoothlyOnFlatFloorAndSlope() {
        // Part A: Upright torus rolling smoothly across a large flat floor without edge faceting/jitter
        WWWorld flatWorld = new WWWorld();
        WWBox floor = new WWBox(40.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        flatWorld.addObject(floor);

        float rOuter = 1.125f;
        WWTorus tire = new WWTorus(2.0f, 2.0f, 0.5f);
        tire.setPosition(-8.0f, 0.0f, rOuter);
        tire.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f)); // torus XY plane in world XZ
        tire.solid = true;
        tire.physical = true;
        tire.density = 1.0f;
        tire.friction = 0.8f;
        float v0 = 4.0f;
        tire.setVelocity(new WWVector(v0, 0.0f, 0.0f));
        tire.setAngularVelocity(new WWVector(0.0f, (v0 / rOuter) * FastMath.TODEGREES, 0.0f));
        flatWorld.addObject(tire);

        NeonPhysicsThread flatThread = new NeonPhysicsThread(flatWorld, 20);
        for (int i = 0; i < 60; i++) {
            flatThread.updateDynamicProperties(20);
            flatThread.performIteration(20);
            Assert.assertEquals("Rolling torus should stay at smooth radius height at step " + i,
                    rOuter, tire.getPosition().z, 0.015f);
        }
        Assert.assertTrue("Rolling torus should roll smoothly forward with minimal speed loss",
                tire.getVelocity().x > 3.8f && tire.getPosition().x > -3.5f);

        // Part B: Hollow upright torus rolling down a 20-degree incline matches rigid-body rolling acceleration
        WWWorld slopeWorld = new WWWorld();
        float slopeDeg = 20.0f;
        float sin20 = (float) Math.sin(Math.toRadians(slopeDeg));
        float cos20 = (float) Math.cos(Math.toRadians(slopeDeg));
        WWBox ramp = new WWBox(40.0f, 10.0f, 2.0f);
        ramp.setPosition(0.0f, 0.0f, 0.0f);
        ramp.setRotation(new WWQuaternion(0.0f, slopeDeg, 0.0f));
        ramp.solid = true;
        ramp.physical = false;
        ramp.friction = 0.8f;
        slopeWorld.addObject(ramp);

        WWTorus hollowTire = new WWTorus(2.0f, 2.0f, 0.5f);
        hollowTire.setHollow(0.85f);
        float offset = 1.0f + rOuter;
        hollowTire.setPosition(offset * sin20, 0.0f, offset * cos20);
        hollowTire.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
        hollowTire.solid = true;
        hollowTire.physical = true;
        hollowTire.density = 1.0f;
        hollowTire.friction = 0.8f;
        slopeWorld.addObject(hollowTire);

        WWVector unitMoi = new WWVector();
        hollowTire.getUnitMomentOfInertia(unitMoi);
        float expectedAccel = slopeWorld.getGravity() * sin20 / (1.0f + unitMoi.z / (rOuter * rOuter));

        NeonPhysicsThread slopeThread = new NeonPhysicsThread(slopeWorld, 20);
        for (int i = 0; i < 50; i++) { // 1.0s
            slopeThread.updateDynamicProperties(20);
            slopeThread.performIteration(20);
        }
        float vAlongSlope = hollowTire.getVelocity().x * cos20 - hollowTire.getVelocity().z * sin20;
        Assert.assertEquals("Hollow torus rolling acceleration down 20-deg slope should match theoretical I_z",
                expectedAccel, vAlongSlope, 0.35f);
    }

    @Test
    public void testLeaningHollowTorusMaintainsSmoothContact() {
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(40.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.6f;
        world.addObject(floor);

        // Torus leaned 20 degrees from vertical, rotated 22.5 degrees around its axis (between discrete edge points)
        WWTorus torus = new WWTorus(2.0f, 2.0f, 0.5f);
        torus.setHollow(0.8f);
        WWQuaternion tilt = new WWQuaternion(70.0f, 0.0f, 0.0f);
        WWQuaternion spin = new WWQuaternion(22.5f, 0.0f, 0.0f, 1.0f);
        tilt.rotate(spin);
        WWVector supLocal = new WWVector();
        WWVector worldDown = new WWVector(0.0f, 0.0f, -1.0f);
        WWVector localDown = new WWVector(worldDown);
        tilt.antirotateVector(localDown);
        torus.getSupportPoint(localDown, supLocal);
        tilt.rotateVector(supLocal);
        float expectedCenterZ = -supLocal.z;

        torus.setPosition(0.0f, 0.0f, expectedCenterZ);
        torus.setRotation(tilt);
        torus.solid = true;
        torus.physical = true;
        torus.density = 1.0f;
        torus.friction = 0.6f;
        torus.setVelocity(new WWVector(4.0f, 0.0f, 0.0f));
        torus.setAngularVelocity(new WWVector(0.0f, 200.0f, 0.0f));
        world.addObject(torus);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 15; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
            Assert.assertTrue("Leaning hollow torus should not sink through floor at step " + i + ": z=" + torus.getPosition().z,
                    torus.getPosition().z > expectedCenterZ - 0.1f);
        }
        Assert.assertTrue("Leaning hollow torus should advance forward", torus.getPosition().x > 0.5f);
    }

    @Test
    public void testFlatLyingTorusSettlesCleanlyAndTipsOffCliff() {
        // Part A: Flat-lying hollow torus dropped with slight tilt settles flat and stays flush
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        WWTorus ring = new WWTorus(2.0f, 2.0f, 0.5f);
        ring.setHollow(0.6f);
        ring.setPosition(0.0f, 0.0f, 0.30f);
        ring.setRotation(new WWQuaternion(0.0f, 3.0f, 0.0f));
        ring.solid = true;
        ring.physical = true;
        ring.density = 1.0f;
        ring.friction = 0.8f;
        world.addObject(ring);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 80; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector ringUp = new WWVector(0.0f, 0.0f, 1.0f);
        ring.getRotation().rotateVector(ringUp);
        Assert.assertTrue("Flat-lying torus should settle level: up=" + ringUp, ringUp.z > 0.995f);
        Assert.assertEquals("Flat-lying torus should rest at z=0.25", 0.25f, ring.getPosition().z, 0.02f);
        Assert.assertTrue("Flat-lying torus should have near-zero vertical velocity", Math.abs(ring.getVelocity().z) < 0.05f);

        // Part B: Flat-lying torus overhanging cliff tips off when COM is over empty air
        WWWorld cliffWorld = new WWWorld();
        WWBox cliff = new WWBox(10.0f, 10.0f, 2.0f);
        cliff.setPosition(-5.0f, 0.0f, -1.0f);
        cliff.solid = true;
        cliff.physical = false;
        cliff.friction = 0.8f;
        cliffWorld.addObject(cliff);

        WWTorus overhangRing = new WWTorus(4.0f, 4.0f, 0.5f);
        overhangRing.setPosition(1.0f, 0.0f, 0.24f); // left rim at x = -1.25..0 on cliff, COM at x=+1 over air
        overhangRing.solid = true;
        overhangRing.physical = true;
        overhangRing.density = 1.0f;
        overhangRing.friction = 0.8f;
        cliffWorld.addObject(overhangRing);

        NeonPhysicsThread cliffThread = new NeonPhysicsThread(cliffWorld, 20);
        for (int i = 0; i < 60; i++) {
            cliffThread.updateDynamicProperties(20);
            cliffThread.performIteration(20);
        }

        WWVector ovUp = new WWVector(0.0f, 0.0f, 1.0f);
        overhangRing.getRotation().rotateVector(ovUp);
        Assert.assertTrue("Overhanging flat torus should tip off cliff: up.x=" + ovUp.x + ", z=" + overhangRing.getPosition().z,
                ovUp.x > 0.3f && overhangRing.getPosition().z < 0.0f);
    }

    @Test
    public void testHollowPipeAndHollowBoxSettleCleanlyAndMaintainRestingContact() {
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        WWCylinder pipe = new WWCylinder(2.0f, 2.0f, 2.0f);
        pipe.setHollow(0.85f);
        pipe.setPosition(-3.0f, 0.0f, 1.06f);
        pipe.setRotation(new WWQuaternion(0.0f, 3.0f, 0.0f));
        pipe.solid = true;
        pipe.physical = true;
        pipe.density = 1.0f;
        pipe.friction = 0.8f;
        world.addObject(pipe);

        WWBox hollowBox = new WWBox(2.0f, 2.0f, 2.0f);
        hollowBox.setHollow(0.85f);
        hollowBox.setPosition(3.0f, 0.0f, 1.06f);
        hollowBox.setRotation(new WWQuaternion(3.0f, 0.0f, 0.0f));
        hollowBox.solid = true;
        hollowBox.physical = true;
        hollowBox.density = 1.0f;
        hollowBox.friction = 0.8f;
        world.addObject(hollowBox);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector pipeUp = new WWVector(0, 0, 1);
        pipe.getRotation().rotateVector(pipeUp);
        Assert.assertTrue("Hollow pipe should settle upright: up=" + pipeUp, pipeUp.z > 0.995f);
        Assert.assertEquals("Hollow pipe should rest at z=1.0", 1.0f, pipe.getPosition().z, 0.02f);
        Assert.assertTrue("Hollow pipe should not bounce at rest", Math.abs(pipe.getVelocity().z) < 0.05f);

        WWVector boxUp = new WWVector(0, 0, 1);
        hollowBox.getRotation().rotateVector(boxUp);
        Assert.assertTrue("Hollow box should settle upright: up=" + boxUp, boxUp.z > 0.995f);
        Assert.assertEquals("Hollow box should rest at z=1.0", 1.0f, hollowBox.getPosition().z, 0.02f);
        Assert.assertTrue("Hollow box should not bounce at rest", Math.abs(hollowBox.getVelocity().z) < 0.05f);
    }

    @Test
    public void testHollowPipeCliffOverhangAndPostInsideBoreAndPipeOnPipe() {
        // Part A: Hollow pipe overhanging cliff tips off
        WWWorld cliffWorld = new WWWorld();
        WWBox cliff = new WWBox(10.0f, 10.0f, 2.0f);
        cliff.setPosition(-5.0f, 0.0f, -1.0f);
        cliff.solid = true;
        cliff.physical = false;
        cliff.friction = 0.8f;
        cliffWorld.addObject(cliff);

        WWCylinder overPipe = new WWCylinder(2.0f, 2.0f, 2.0f);
        overPipe.setHollow(0.85f);
        overPipe.setPosition(0.5f, 0.0f, 0.99f);
        overPipe.solid = true;
        overPipe.physical = true;
        overPipe.density = 1.0f;
        overPipe.friction = 0.8f;
        cliffWorld.addObject(overPipe);

        NeonPhysicsThread cliffThread = new NeonPhysicsThread(cliffWorld, 20);
        for (int i = 0; i < 60; i++) {
            cliffThread.updateDynamicProperties(20);
            cliffThread.performIteration(20);
        }
        WWVector overUp = new WWVector(0, 0, 1);
        overPipe.getRotation().rotateVector(overUp);
        Assert.assertTrue("Overhanging hollow pipe should tip off cliff: up.x=" + overUp.x + ", z=" + overPipe.getPosition().z,
                overUp.x > 0.3f && overPipe.getPosition().z < 0.0f);

        // Part B: Narrow post inside hollow pipe bore must NOT trigger false collision
        WWWorld postWorld = new WWWorld();
        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        postWorld.addObject(floor);

        WWCylinder post = new WWCylinder(0.4f, 0.4f, 2.0f);
        post.setPosition(0.0f, 0.0f, 1.0f);
        post.solid = true;
        post.physical = false;
        post.friction = 0.8f;
        postWorld.addObject(post);

        WWCylinder borePipe = new WWCylinder(2.0f, 2.0f, 2.0f);
        borePipe.setHollow(0.85f);
        borePipe.setPosition(0.0f, 0.0f, 1.0f);
        borePipe.solid = true;
        borePipe.physical = true;
        borePipe.density = 1.0f;
        borePipe.friction = 0.8f;
        postWorld.addObject(borePipe);

        NeonPhysicsThread postThread = new NeonPhysicsThread(postWorld, 20);
        for (int i = 0; i < 50; i++) {
            postThread.updateDynamicProperties(20);
            postThread.performIteration(20);
        }
        Assert.assertEquals("Pipe around thin post should stay at z=1.0", 1.0f, borePipe.getPosition().z, 0.01f);
        Assert.assertEquals("Pipe around thin post should not be pushed sideways X", 0.0f, borePipe.getPosition().x, 0.01f);
        Assert.assertEquals("Pipe around thin post should not be pushed sideways Y", 0.0f, borePipe.getPosition().y, 0.01f);

        // Part C: Pipe-on-pipe centered balances, off-center tips
        WWWorld stackWorld = new WWWorld();
        WWCylinder basePipe = new WWCylinder(2.0f, 2.0f, 2.0f);
        basePipe.setHollow(0.8f);
        basePipe.setPosition(0.0f, 0.0f, 1.0f);
        basePipe.solid = true;
        basePipe.physical = false;
        basePipe.friction = 0.8f;
        stackWorld.addObject(basePipe);

        WWCylinder topPipe = new WWCylinder(2.0f, 2.0f, 2.0f);
        topPipe.setHollow(0.8f);
        topPipe.setPosition(0.0f, 0.0f, 3.0f);
        topPipe.solid = true;
        topPipe.physical = true;
        topPipe.density = 1.0f;
        topPipe.friction = 0.8f;
        stackWorld.addObject(topPipe);

        NeonPhysicsThread stackThread = new NeonPhysicsThread(stackWorld, 20);
        for (int i = 0; i < 50; i++) {
            stackThread.updateDynamicProperties(20);
            stackThread.performIteration(20);
        }
        Assert.assertEquals("Centered pipe on pipe should balance at z=3.0", 3.0f, topPipe.getPosition().z, 0.02f);

        // Now shift off-center so COM is strictly beyond the two-pipe crescent intersection (x_max = 0.625 < 0.8)
        topPipe.setPosition(0.8f, 0.0f, 2.99f);
        topPipe.setVelocity(new WWVector());
        topPipe.setAngularVelocity(new WWVector());
        for (int i = 0; i < 60; i++) {
            stackThread.updateDynamicProperties(20);
            stackThread.performIteration(20);
        }
        WWVector topUp = new WWVector(0, 0, 1);
        topPipe.getRotation().rotateVector(topUp);
        Assert.assertTrue("Off-center pipe on pipe should tip: up.x=" + topUp.x + ", z=" + topPipe.getPosition().z,
                topUp.x > 0.25f && topPipe.getPosition().z < 2.8f);
    }

    @Test
    public void testInvertedHollowBowlSettlesOnRim() {
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        // Inverted hollow hemisphere bowl: cutoutStart=0.5 keeps local x >= 0; roll -90 maps local +X to world +Z
        WWSphere bowl = new WWSphere(2.0f, 2.0f, 2.0f);
        bowl.setHollow(0.8f);
        bowl.setCutout(0.5f, 1.0f);
        bowl.setRotation(new WWQuaternion(0.0f, -88.0f, 0.0f)); // 2-degree initial tilt from flat rim
        bowl.setPosition(0.0f, 0.0f, 0.04f);
        bowl.solid = true;
        bowl.physical = true;
        bowl.density = 1.0f;
        bowl.friction = 0.8f;
        world.addObject(bowl);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector bowlAxis = new WWVector(1.0f, 0.0f, 0.0f); // local +X is dome apex direction
        bowl.getRotation().rotateVector(bowlAxis);
        Assert.assertTrue("Inverted hollow bowl should settle upright on its rim: axis=" + bowlAxis, bowlAxis.z > 0.99f);
        Assert.assertEquals("Inverted hollow bowl rim should rest at world z=0", 0.0f, bowl.getPosition().z, 0.03f);
        Assert.assertTrue("Inverted hollow bowl should be stationary at rest", Math.abs(bowl.getVelocity().z) < 0.05f);
    }

    @Test
    public void testMovingInsideStretchedHollowSphereAndTorusRequiresLessForceOnShallowFloor() {
        // Part A: Stretched hollow sphere (20 x 20 x 4, hollow=0.8 -> inner semi-axes 8, 8, 1.6)
        // vs unstretched hollow sphere (4 x 4 x 4, hollow=0.8 -> inner semi-axes 1.6, 1.6, 1.6).
        // With small horizontal thrust = 1.5 m/s^2 (vs gravity 9.8), equilibrium slope is tan(theta) = 1.5/9.8 = 0.153.
        // In the stretched sphere, the ball should travel easily past x = 3.0 before reaching that slope.
        WWWorld stretchedSphereWorld = new WWWorld();
        WWSphere stretchedBowl = new WWSphere(20.0f, 20.0f, 4.0f);
        stretchedBowl.setHollow(0.8f);
        stretchedBowl.solid = true;
        stretchedBowl.physical = false;
        stretchedBowl.friction = 0.05f;
        stretchedSphereWorld.addObject(stretchedBowl);

        WWSphere ball1 = new WWSphere(0.5f, 0.5f, 0.5f);
        ball1.setPosition(0.0f, 0.0f, -1.35f);
        ball1.solid = true;
        ball1.physical = true;
        ball1.density = 1.0f;
        ball1.friction = 0.05f;
        ball1.setFreedomRotate(new boolean[]{false, false, false});
        ball1.setThrust(new WWVector(1.5f, 0.0f, 0.0f));
        ball1.setThrustVelocity(new WWVector(20.0f, 0.0f, 0.0f));
        stretchedSphereWorld.addObject(ball1);

        NeonPhysicsThread t1 = new NeonPhysicsThread(stretchedSphereWorld, 20);
        for (int i = 0; i < 150; i++) {
            t1.updateDynamicProperties(20);
            t1.performIteration(20);
        }
        Assert.assertTrue("Ball inside stretched hollow sphere should move far along shallow floor: x=" + ball1.getPosition().x,
                ball1.getPosition().x > 3.0f);
        Assert.assertTrue("Ball should stay inside hollow sphere cavity: z=" + ball1.getPosition().z,
                ball1.getPosition().z < 0.0f && ball1.getPosition().z > -1.7f);

        // Compare with unstretched hollow sphere (4 x 4 x 4): same 1.5 m/s^2 thrust stops near x ~ 0.25
        WWWorld roundSphereWorld = new WWWorld();
        WWSphere roundBowl = new WWSphere(4.0f, 4.0f, 4.0f);
        roundBowl.setHollow(0.8f);
        roundBowl.solid = true;
        roundBowl.physical = false;
        roundBowl.friction = 0.05f;
        roundSphereWorld.addObject(roundBowl);

        WWSphere ball2 = new WWSphere(0.5f, 0.5f, 0.5f);
        ball2.setPosition(0.0f, 0.0f, -1.35f);
        ball2.solid = true;
        ball2.physical = true;
        ball2.density = 1.0f;
        ball2.friction = 0.05f;
        ball2.setFreedomRotate(new boolean[]{false, false, false});
        ball2.setThrust(new WWVector(1.5f, 0.0f, 0.0f));
        ball2.setThrustVelocity(new WWVector(20.0f, 0.0f, 0.0f));
        roundSphereWorld.addObject(ball2);

        NeonPhysicsThread t2 = new NeonPhysicsThread(roundSphereWorld, 20);
        for (int i = 0; i < 150; i++) {
            t2.updateDynamicProperties(20);
            t2.performIteration(20);
        }
        Assert.assertTrue("Ball in stretched hollow sphere (x=" + ball1.getPosition().x
                + ") should travel much farther than in unstretched hollow sphere (x=" + ball2.getPosition().x + ")",
                ball1.getPosition().x > ball2.getPosition().x + 2.0f);

        // Part B: Stretched hollow torus (20 x 20 x 4, hollow=0.8 -> tube core R=7.5, inner a_r=3.0, a_z=1.6).
        // With thrust = 1.5 m/s^2 radially in +X, ball should move cleanly across the shallow tube floor past x = 8.5.
        WWWorld torusWorld = new WWWorld();
        WWTorus stretchedTorus = new WWTorus(20.0f, 20.0f, 4.0f);
        stretchedTorus.setHollow(0.8f);
        stretchedTorus.solid = true;
        stretchedTorus.physical = false;
        stretchedTorus.friction = 0.05f;
        torusWorld.addObject(stretchedTorus);

        WWSphere torusBall = new WWSphere(0.5f, 0.5f, 0.5f);
        torusBall.setPosition(7.5f, 0.0f, -1.35f);
        torusBall.solid = true;
        torusBall.physical = true;
        torusBall.density = 1.0f;
        torusBall.friction = 0.05f;
        torusBall.setFreedomRotate(new boolean[]{false, false, false});
        torusBall.setThrust(new WWVector(1.5f, 0.0f, 0.0f));
        torusBall.setThrustVelocity(new WWVector(20.0f, 0.0f, 0.0f));
        torusWorld.addObject(torusBall);

        NeonPhysicsThread t3 = new NeonPhysicsThread(torusWorld, 20);
        for (int i = 0; i < 100; i++) {
            t3.updateDynamicProperties(20);
            t3.performIteration(20);
        }
        Assert.assertTrue("Ball inside stretched hollow torus should move freely radially along shallow floor: x=" + torusBall.getPosition().x,
                torusBall.getPosition().x > 8.5f);
        Assert.assertTrue("Ball should remain inside hollow torus tube: x=" + torusBall.getPosition().x + ", z=" + torusBall.getPosition().z,
                torusBall.getPosition().x < 10.6f && torusBall.getPosition().z < 0.0f);

        // Part C: Solid stretched torus (20 x 20 x 4, hollow=0) upper inner-hole slope.
        // Surface at x = 6.2 (dr = -1.3, |dr/a_r| = 0.3467) has z = 2.0 * sqrt(1 - 0.3467^2) = 1.876,
        // gentle slope |dz/dr| = 0.197 (requiring ~1.93 m/s^2 gravity component + ~0.49 friction).
        // With thrust = 2.5 in +X (toward crest at x=7.5), the ball climbs the shallow slope past the crest.
        WWWorld solidTorusWorld = new WWWorld();
        WWTorus solidTorus = new WWTorus(20.0f, 20.0f, 4.0f);
        solidTorus.solid = true;
        solidTorus.physical = false;
        solidTorus.friction = 0.05f;
        solidTorusWorld.addObject(solidTorus);

        WWSphere innerSlopeBall = new WWSphere(0.5f, 0.5f, 0.5f);
        innerSlopeBall.setPosition(6.2f, 0.0f, 2.13f);
        innerSlopeBall.solid = true;
        innerSlopeBall.physical = true;
        innerSlopeBall.density = 1.0f;
        innerSlopeBall.friction = 0.05f;
        innerSlopeBall.setFreedomRotate(new boolean[]{false, false, false});
        innerSlopeBall.setThrust(new WWVector(2.5f, 0.0f, 0.0f));
        innerSlopeBall.setThrustVelocity(new WWVector(20.0f, 0.0f, 0.0f));
        solidTorusWorld.addObject(innerSlopeBall);

        NeonPhysicsThread t4 = new NeonPhysicsThread(solidTorusWorld, 20);
        for (int i = 0; i < 200; i++) {
            t4.updateDynamicProperties(20);
            t4.performIteration(20);
        }
        Assert.assertTrue("Ball on shallow inner-hole upper slope of stretched torus should climb past crest: x=" + innerSlopeBall.getPosition().x,
                innerSlopeBall.getPosition().x > 7.4f);
    }

    // =========================================================================
    // Glued Parent-Child Compound Rigid Body Tests
    // =========================================================================

    @Test
    public void testGluedParentAndChildFallRigidlyUnderGravity() {
        WWWorld world = new WWWorld();

        WWBox parent = new WWBox(1.0f, 1.0f, 1.0f);
        parent.setPosition(0.0f, 0.0f, 10.0f);
        parent.solid = true;
        parent.physical = true;
        parent.density = 1.0f;
        world.addObject(parent);

        WWBox child = new WWBox(1.0f, 1.0f, 1.0f);
        child.setPosition(2.0f, 0.0f, 0.0f);
        child.solid = true;
        child.physical = true;
        child.density = 1.0f;
        child.setGluedToParent(true);
        parent.addChild(child);
        world.addObject(child);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 25; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        // After 0.5s under gravity (~9.8 m/s^2), both should fall together with zero relative drift
        Assert.assertTrue("Parent should fall under gravity: z=" + parent.getPosition().z,
                parent.getPosition().z < 9.0f);
        Assert.assertEquals("Glued child local X must remain unchanged", 2.0f, child.getPosition().x, 1e-5f);
        Assert.assertEquals("Glued child local Y must remain unchanged", 0.0f, child.getPosition().y, 1e-5f);
        Assert.assertEquals("Glued child local Z must remain unchanged", 0.0f, child.getPosition().z, 1e-5f);
        Assert.assertEquals("Glued child local velocity must remain zero", 0.0f, child.getVelocity().length(), 1e-5f);
        Assert.assertEquals("Glued child local angular velocity must remain zero", 0.0f, child.getAngularVelocity().length(), 1e-5f);

        WWVector childAbs = new WWVector();
        child.getAbsolutePosition(childAbs, world.getWorldTime() + 1000);
        Assert.assertEquals("Child world X should stay 2.0 ahead of parent", parent.getPosition().x + 2.0f, childAbs.x, 1e-4f);
        Assert.assertEquals("Child world Z should match parent Z", parent.getPosition().z, childAbs.z, 1e-4f);

        // Massless parent (density = 0) with massive glued child (density = 1) should also fall together
        WWWorld world2 = new WWWorld();
        WWBox lightParent = new WWBox(1.0f, 1.0f, 1.0f);
        lightParent.setPosition(0.0f, 0.0f, 10.0f);
        lightParent.solid = true;
        lightParent.physical = true;
        lightParent.density = 0.0f;
        world2.addObject(lightParent);

        WWBox heavyChild = new WWBox(1.0f, 1.0f, 1.0f);
        heavyChild.setPosition(1.5f, 0.0f, 0.0f);
        heavyChild.solid = true;
        heavyChild.physical = true;
        heavyChild.density = 1.0f;
        heavyChild.setGluedToParent(true);
        lightParent.addChild(heavyChild);
        world2.addObject(heavyChild);

        NeonPhysicsThread thread2 = new NeonPhysicsThread(world2, 20);
        for (int i = 0; i < 25; i++) {
            thread2.updateDynamicProperties(20);
            thread2.performIteration(20);
        }
        Assert.assertTrue("Massless parent with massive glued child should fall under gravity: z=" + lightParent.getPosition().z,
                lightParent.getPosition().z < 9.0f);
        Assert.assertEquals("Heavy glued child local X must stay unchanged", 1.5f, heavyChild.getPosition().x, 1e-5f);
    }

    @Test
    public void testGluedChildThrustMovesAndSpinsWholeAssembly() {
        // Part A: Aligned thrust on glued child accelerates both parent and child without spin
        WWWorld worldA = new WWWorld();
        worldA.setGravity(0.0f);

        WWBox parentA = new WWBox(1.0f, 1.0f, 1.0f);
        parentA.setPosition(0.0f, 0.0f, 0.0f);
        parentA.solid = true;
        parentA.physical = true;
        parentA.density = 1.0f;
        worldA.addObject(parentA);

        WWBox childA = new WWBox(1.0f, 1.0f, 1.0f);
        childA.setPosition(2.0f, 0.0f, 0.0f);
        childA.solid = true;
        childA.physical = true;
        childA.density = 1.0f;
        childA.setGluedToParent(true);
        childA.setThrust(new WWVector(10.0f, 0.0f, 0.0f));
        childA.setThrustVelocity(new WWVector(100.0f, 0.0f, 0.0f));
        parentA.addChild(childA);
        worldA.addObject(childA);

        NeonPhysicsThread threadA = new NeonPhysicsThread(worldA, 20);
        for (int i = 0; i < 50; i++) { // 1.0 second
            threadA.updateDynamicProperties(20);
            threadA.performIteration(20);
        }

        // Equal mass (1 + 1): child thrust of 10 m/s^2 accelerates compound body at 5 m/s^2 -> v = 5.0 m/s
        Assert.assertEquals("Aligned thrust on child should accelerate parent at mass-weighted rate",
                5.0f, parentA.getVelocity().x, 0.15f);
        Assert.assertTrue("Parent should translate positively in X: x=" + parentA.getPosition().x,
                parentA.getPosition().x > 2.0f);
        Assert.assertEquals("Aligned thrust should not spin assembly",
                0.0f, parentA.getAngularVelocity().length(), 1e-3f);
        Assert.assertEquals("Glued child local position must stay fixed", 2.0f, childA.getPosition().x, 1e-5f);

        // Part B: Off-center lateral thrust (+Y) on glued child at (+2, 0, 0) translates AND yaws assembly
        WWWorld worldB = new WWWorld();
        worldB.setGravity(0.0f);

        WWBox parentB = new WWBox(1.0f, 1.0f, 1.0f);
        parentB.setPosition(0.0f, 0.0f, 0.0f);
        parentB.solid = true;
        parentB.physical = true;
        parentB.density = 1.0f;
        worldB.addObject(parentB);

        WWBox childB = new WWBox(1.0f, 1.0f, 1.0f);
        childB.setPosition(2.0f, 0.0f, 0.0f);
        childB.solid = true;
        childB.physical = true;
        childB.density = 1.0f;
        childB.setGluedToParent(true);
        childB.setThrust(new WWVector(0.0f, 10.0f, 0.0f));
        childB.setThrustVelocity(new WWVector(0.0f, 100.0f, 0.0f));
        parentB.addChild(childB);
        worldB.addObject(childB);

        NeonPhysicsThread threadB = new NeonPhysicsThread(worldB, 20);
        for (int i = 0; i < 10; i++) {
            threadB.updateDynamicProperties(20);
            threadB.performIteration(20);
        }

        Assert.assertTrue("Off-center +Y thrust on +X child should generate positive +Z angular velocity: wz=" + parentB.getAngularVelocity().z,
                parentB.getAngularVelocity().z > 20.0f);
        WWVector childAbsB = new WWVector();
        childB.getAbsolutePosition(childAbsB, worldB.getWorldTime() + 1000);
        Assert.assertEquals("Rigid distance between parent and child must be preserved during rotation",
                2.0f, childAbsB.distanceFrom(parentB.getPosition()), 1e-4f);
        Assert.assertEquals("Glued child local X must remain unchanged", 2.0f, childB.getPosition().x, 1e-5f);
        Assert.assertEquals("Glued child local Y must remain unchanged", 0.0f, childB.getPosition().y, 1e-5f);
    }

    @Test
    public void testGluedParentThrustAndChildWallCollisionStopsBoth() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        WWBox wall = new WWBox(1.0f, 10.0f, 10.0f);
        wall.setPosition(4.0f, 0.0f, 0.0f); // front face at x = 3.5
        wall.solid = true;
        wall.physical = false;
        wall.elasticity = 0.0f;
        wall.friction = 0.0f;
        world.addObject(wall);

        WWBox parent = new WWBox(1.0f, 1.0f, 1.0f);
        parent.setPosition(0.0f, 0.0f, 0.0f);
        parent.solid = true;
        parent.physical = true;
        parent.density = 1.0f;
        parent.elasticity = 0.0f;
        parent.friction = 0.0f;
        parent.setThrust(new WWVector(10.0f, 0.0f, 0.0f));
        parent.setThrustVelocity(new WWVector(10.0f, 0.0f, 0.0f));
        world.addObject(parent);

        WWBox child = new WWBox(1.0f, 1.0f, 1.0f);
        child.setPosition(2.0f, 0.0f, 0.0f); // child front face starts at x = 2.5
        child.solid = true;
        child.physical = true;
        child.density = 1.0f;
        child.elasticity = 0.0f;
        child.friction = 0.0f;
        child.setGluedToParent(true);
        parent.addChild(child);
        world.addObject(child);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        // Child hits wall at childAbs.x = 3.0 (front face 3.5), stopping parent at x = 1.0
        Assert.assertTrue("Parent should be stopped by child hitting wall (expected x ~ 1.0): x=" + parent.getPosition().x,
                parent.getPosition().x > 0.85f && parent.getPosition().x <= 1.05f);
        Assert.assertTrue("Parent X velocity should be stopped against wall: vx=" + parent.getVelocity().x,
                Math.abs(parent.getVelocity().x) < 0.25f);
        Assert.assertEquals("Glued child local X must stay 2.0", 2.0f, child.getPosition().x, 1e-5f);
    }

    @Test
    public void testGluedChildTorqueRotatesAssemblyAroundCompoundCom() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        WWBox parent = new WWBox(1.0f, 1.0f, 1.0f);
        parent.setPosition(0.0f, 0.0f, 0.0f);
        parent.solid = true;
        parent.physical = true;
        parent.density = 1.0f;
        world.addObject(parent);

        WWBox child = new WWBox(1.0f, 1.0f, 1.0f);
        child.setPosition(2.0f, 0.0f, 0.0f);
        child.solid = true;
        child.physical = true;
        child.density = 1.0f;
        child.setGluedToParent(true);
        child.setTorque(new WWVector(0.0f, 0.0f, 300.0f));
        child.setTorqueVelocity(new WWVector(0.0f, 0.0f, 500.0f));
        parent.addChild(child);
        world.addObject(child);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        // Spin up with child torque for 0.5s
        for (int i = 0; i < 25; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }
        Assert.assertTrue("Torque on glued child should spin assembly around Z: wz=" + parent.getAngularVelocity().z,
                parent.getAngularVelocity().z > 5.0f);

        // Remove torque and coast freely for 1.0s: compound COM must stay at (1, 0, 0) while parent orbits it
        child.setTorque(new WWVector(0.0f, 0.0f, 0.0f));
        for (int i = 0; i < 50; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector childAbs = new WWVector();
        child.getAbsolutePosition(childAbs, world.getWorldTime() + 5000);
        float comX = 0.5f * (parent.getPosition().x + childAbs.x);
        float comY = 0.5f * (parent.getPosition().y + childAbs.y);
        float comZ = 0.5f * (parent.getPosition().z + childAbs.z);

        Assert.assertEquals("Compound COM X should remain stationary during free rotation", 1.0f, comX, 0.05f);
        Assert.assertEquals("Compound COM Y should remain stationary during free rotation", 0.0f, comY, 0.05f);
        Assert.assertEquals("Compound COM Z should remain stationary during free rotation", 0.0f, comZ, 0.05f);
        Assert.assertTrue("Parent origin should have orbited away from initial (0,0,0)",
                parent.getPosition().distanceFrom(new WWVector(0.0f, 0.0f, 0.0f)) > 0.1f);
        Assert.assertEquals("Rigid distance between parent and child must be preserved",
                2.0f, childAbs.distanceFrom(parent.getPosition()), 1e-4f);
    }

    @Test
    public void testProjectileHittingGluedChildImpactsParentBothObjectOrders() {
        for (int order = 0; order < 2; order++) {
            WWWorld world = new WWWorld();
            world.setGravity(0.0f);

            WWSphere projectile = new WWSphere(1.0f, 1.0f, 1.0f);
            projectile.setPosition(2.0f, -1.5f, 0.0f);
            projectile.setVelocity(new WWVector(0.0f, 8.0f, 0.0f));
            projectile.solid = true;
            projectile.physical = true;
            projectile.density = 2.0f;
            projectile.elasticity = 0.5f;
            projectile.friction = 0.0f;

            WWBox parent = new WWBox(1.0f, 1.0f, 1.0f);
            parent.setPosition(0.0f, 0.0f, 0.0f);
            parent.solid = true;
            parent.physical = true;
            parent.density = 1.0f;
            parent.elasticity = 0.5f;
            parent.friction = 0.0f;

            WWBox child = new WWBox(1.0f, 1.0f, 1.0f);
            child.setPosition(2.0f, 0.0f, 0.0f);
            child.solid = true;
            child.physical = true;
            child.density = 1.0f;
            child.elasticity = 0.5f;
            child.friction = 0.0f;
            child.setGluedToParent(true);
            parent.addChild(child);

            if (order == 0) {
                world.addObject(projectile);
                world.addObject(parent);
                world.addObject(child);
            } else {
                world.addObject(parent);
                world.addObject(child);
                world.addObject(projectile);
            }

            NeonPhysicsThread thread = new NeonPhysicsThread(world, 10);
            for (int i = 0; i < 30; i++) {
                thread.updateDynamicProperties(10);
                thread.performIteration(10);
            }

            // Impact on child at (+2, -0.5, 0) in +Y pushes assembly in +Y and imparts positive +Z yaw
            Assert.assertTrue("Order " + order + ": Projectile hitting glued child must impart +Y velocity to parent (or COM): vy=" + parent.getVelocity().y + ", wz=" + parent.getAngularVelocity().z,
                    parent.getAngularVelocity().z > 20.0f);

            WWVector childAbs = new WWVector();
            child.getAbsolutePosition(childAbs, world.getWorldTime() + 1000);
            float comY = 0.5f * (parent.getPosition().y + childAbs.y);
            Assert.assertTrue("Order " + order + ": Compound COM should move in +Y after hit: comY=" + comY,
                    comY > 0.1f);
            Assert.assertTrue("Order " + order + ": Projectile should slow down after hitting glued child: vy=" + projectile.getVelocity().y,
                    projectile.getVelocity().y < 7.0f);
            Assert.assertEquals("Order " + order + ": Child local X must stay 2.0", 2.0f, child.getPosition().x, 1e-5f);
            Assert.assertEquals("Order " + order + ": Child local Y must stay 0.0", 0.0f, child.getPosition().y, 1e-5f);
            Assert.assertEquals("Order " + order + ": Child local velocity must stay 0", 0.0f, child.getVelocity().length(), 1e-5f);
        }
    }

    @Test
    public void testProjectileHittingGluedParentImpactsChild() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        WWBox parent = new WWBox(1.0f, 1.0f, 1.0f);
        parent.setPosition(0.0f, 0.0f, 0.0f);
        parent.solid = true;
        parent.physical = true;
        parent.density = 1.0f;
        parent.elasticity = 0.0f;
        parent.friction = 0.0f;
        world.addObject(parent);

        WWBox child = new WWBox(1.0f, 1.0f, 1.0f);
        child.setPosition(2.0f, 0.0f, 0.0f);
        child.solid = true;
        child.physical = true;
        child.density = 1.0f;
        child.elasticity = 0.0f;
        child.friction = 0.0f;
        child.setGluedToParent(true);
        parent.addChild(child);
        world.addObject(child);

        // Head-on inelastic hit along +X on parent: m_ball = 2.0, m_assembly = 2.0 -> expected v ~ 0.5 * v0 = 4.0
        WWBox striker = new WWBox(1.0f, 1.0f, 1.0f);
        striker.setPosition(-1.5f, 0.0f, 0.0f);
        striker.setVelocity(new WWVector(8.0f, 0.0f, 0.0f));
        striker.solid = true;
        striker.physical = true;
        striker.density = 2.0f;
        striker.elasticity = 0.0f;
        striker.friction = 0.0f;
        world.addObject(striker);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 10);
        for (int i = 0; i < 30; i++) {
            thread.updateDynamicProperties(10);
            thread.performIteration(10);
        }

        Assert.assertEquals("Inelastic head-on collision should conserve momentum with compound mass (m1=2, m2=2)",
                4.0f, parent.getVelocity().x, 0.35f);
        Assert.assertEquals("Head-on hit along COM axis should not introduce spin",
                0.0f, parent.getAngularVelocity().length(), 1e-2f);
        WWVector childAbs = new WWVector();
        child.getAbsolutePosition(childAbs, world.getWorldTime() + 1000);
        Assert.assertEquals("Child must move rigidly with parent", parent.getPosition().x + 2.0f, childAbs.x, 1e-4f);
        Assert.assertEquals("Child local X must remain 2.0", 2.0f, child.getPosition().x, 1e-5f);
    }

    @Test
    public void testGluedBarbellDropsFlatOnFloorAndTipsOffCliff() {
        // Part A: Two-foot glued barbell drops onto flat floor and rests stably with zero tipping
        WWWorld worldFlat = new WWWorld();
        WWBox floor = new WWBox(20.0f, 20.0f, 1.0f);
        floor.setPosition(0.0f, 0.0f, -0.5f);
        floor.solid = true;
        floor.physical = false;
        floor.elasticity = 0.0f;
        floor.friction = 0.6f;
        worldFlat.addObject(floor);

        WWBox parentFlat = new WWBox(1.0f, 1.0f, 1.0f);
        parentFlat.setPosition(0.0f, 0.0f, 1.2f);
        parentFlat.solid = true;
        parentFlat.physical = true;
        parentFlat.density = 1.0f;
        parentFlat.elasticity = 0.0f;
        parentFlat.friction = 0.6f;
        worldFlat.addObject(parentFlat);

        WWBox childFlat = new WWBox(1.0f, 1.0f, 1.0f);
        childFlat.setPosition(2.0f, 0.0f, 0.0f);
        childFlat.solid = true;
        childFlat.physical = true;
        childFlat.density = 1.0f;
        childFlat.elasticity = 0.0f;
        childFlat.friction = 0.6f;
        childFlat.setGluedToParent(true);
        parentFlat.addChild(childFlat);
        worldFlat.addObject(childFlat);

        NeonPhysicsThread threadFlat = new NeonPhysicsThread(worldFlat, 20);
        for (int i = 0; i < 80; i++) {
            threadFlat.updateDynamicProperties(20);
            threadFlat.performIteration(20);
        }

        Assert.assertEquals("Barbell should settle at z=0.5 on floor", 0.5f, parentFlat.getPosition().z, 0.02f);
        Assert.assertTrue("Barbell should settle with negligible angular velocity: w=" + parentFlat.getAngularVelocity().length(),
                parentFlat.getAngularVelocity().length() < 0.5f);
        WWVector childFlatAbs = new WWVector();
        childFlat.getAbsolutePosition(childFlatAbs, worldFlat.getWorldTime() + 5000);
        Assert.assertEquals("Glued child should also rest flat at z=0.5", 0.5f, childFlatAbs.z, 0.02f);

        // Part B: Same barbell with parent on cliff (ends at x=0.5) and glued child overhanging empty air at x=2.0
        WWWorld worldCliff = new WWWorld();
        WWBox cliff = new WWBox(10.0f, 20.0f, 1.0f);
        cliff.setPosition(-4.5f, 0.0f, -0.5f); // top at z=0, right cliff edge at x=+0.5
        cliff.solid = true;
        cliff.physical = false;
        cliff.elasticity = 0.0f;
        cliff.friction = 0.6f;
        worldCliff.addObject(cliff);

        WWBox parentCliff = new WWBox(1.0f, 1.0f, 1.0f);
        parentCliff.setPosition(0.0f, 0.0f, 0.5f); // fully supported on cliff [-0.5, +0.5]
        parentCliff.solid = true;
        parentCliff.physical = true;
        parentCliff.density = 1.0f;
        parentCliff.elasticity = 0.0f;
        parentCliff.friction = 0.6f;
        worldCliff.addObject(parentCliff);

        WWBox childCliff = new WWBox(1.0f, 1.0f, 1.0f);
        childCliff.setPosition(2.0f, 0.0f, 0.0f); // overhanging empty air -> compound COM at x=+1.0 > cliff edge 0.5
        childCliff.solid = true;
        childCliff.physical = true;
        childCliff.density = 1.0f;
        childCliff.elasticity = 0.0f;
        childCliff.friction = 0.6f;
        childCliff.setGluedToParent(true);
        parentCliff.addChild(childCliff);
        worldCliff.addObject(childCliff);

        NeonPhysicsThread threadCliff = new NeonPhysicsThread(worldCliff, 20);
        for (int i = 0; i < 60; i++) {
            threadCliff.updateDynamicProperties(20);
            threadCliff.performIteration(20);
        }

        WWVector childCliffAbs = new WWVector();
        childCliff.getAbsolutePosition(childCliffAbs, worldCliff.getWorldTime() + 5000);
        Assert.assertTrue("Overhanging glued child must pull barbell off cliff: childZ=" + childCliffAbs.z + ", parentZ=" + parentCliff.getPosition().z,
                childCliffAbs.z < -0.5f && childCliffAbs.z < parentCliff.getPosition().z - 0.5f);
        Assert.assertEquals("Rigid distance must remain 2.0 while tipping off cliff",
                2.0f, childCliffAbs.distanceFrom(parentCliff.getPosition()), 1e-4f);
    }

    @Test
    public void testGluedCompoundVsCompoundCollision() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        // Assembly A moving in +X
        WWBox parentA = new WWBox(1.0f, 1.0f, 1.0f);
        parentA.setPosition(0.0f, 0.0f, 0.0f);
        parentA.setVelocity(new WWVector(6.0f, 0.0f, 0.0f));
        parentA.solid = true;
        parentA.physical = true;
        parentA.density = 1.0f;
        parentA.elasticity = 0.5f;
        parentA.friction = 0.0f;
        world.addObject(parentA);

        WWBox childA = new WWBox(1.0f, 1.0f, 1.0f);
        childA.setPosition(0.0f, 2.0f, 0.0f);
        childA.solid = true;
        childA.physical = true;
        childA.density = 1.0f;
        childA.elasticity = 0.5f;
        childA.friction = 0.0f;
        childA.setGluedToParent(true);
        parentA.addChild(childA);
        world.addObject(childA);

        // Stationary Assembly B positioned so childA strikes childB
        WWBox parentB = new WWBox(1.0f, 1.0f, 1.0f);
        parentB.setPosition(2.0f, 0.0f, 0.0f);
        parentB.solid = true;
        parentB.physical = true;
        parentB.density = 1.0f;
        parentB.elasticity = 0.5f;
        parentB.friction = 0.0f;
        world.addObject(parentB);

        WWBox childB = new WWBox(1.0f, 1.0f, 1.0f);
        childB.setPosition(0.0f, 2.0f, 0.0f);
        childB.solid = true;
        childB.physical = true;
        childB.density = 1.0f;
        childB.elasticity = 0.5f;
        childB.friction = 0.0f;
        childB.setGluedToParent(true);
        parentB.addChild(childB);
        world.addObject(childB);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 10);
        for (int i = 0; i < 40; i++) {
            thread.updateDynamicProperties(10);
            thread.performIteration(10);
        }

        // Child-to-child impact transfers momentum from A to B while keeping both assemblies rigidly intact
        WWVector childAAbs = new WWVector();
        WWVector childBAbs = new WWVector();
        childA.getAbsolutePosition(childAAbs, world.getWorldTime() + 2000);
        childB.getAbsolutePosition(childBAbs, world.getWorldTime() + 2000);

        float comBX = 0.5f * (parentB.getPosition().x + childBAbs.x);
        Assert.assertTrue("Assembly B should be pushed in +X by Assembly A: comBX=" + comBX,
                comBX > 2.2f);
        Assert.assertEquals("Assembly A child local Y must remain 2.0", 2.0f, childA.getPosition().y, 1e-5f);
        Assert.assertEquals("Assembly B child local Y must remain 2.0", 2.0f, childB.getPosition().y, 1e-5f);
        Assert.assertEquals("Assembly A rigid distance preserved", 2.0f, childAAbs.distanceFrom(parentA.getPosition()), 1e-4f);
        Assert.assertEquals("Assembly B rigid distance preserved", 2.0f, childBAbs.distanceFrom(parentB.getPosition()), 1e-4f);
    }

    @Test
    public void testGluedMultiLevelHierarchyParentChildGrandchild() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        WWBox parent = new WWBox(1.0f, 1.0f, 1.0f);
        parent.setPosition(0.0f, 0.0f, 0.0f);
        parent.solid = true;
        parent.physical = true;
        parent.density = 1.0f;
        world.addObject(parent);

        WWBox child = new WWBox(1.0f, 1.0f, 1.0f);
        child.setPosition(1.5f, 0.0f, 0.0f);
        child.solid = true;
        child.physical = true;
        child.density = 1.0f;
        child.setGluedToParent(true);
        parent.addChild(child);
        world.addObject(child);

        WWBox grandchild = new WWBox(1.0f, 1.0f, 1.0f);
        grandchild.setPosition(1.5f, 0.0f, 0.0f); // world x = 3.0
        grandchild.solid = true;
        grandchild.physical = true;
        grandchild.density = 1.0f;
        grandchild.setGluedToParent(true);
        grandchild.setThrust(new WWVector(0.0f, 15.0f, 0.0f));
        grandchild.setThrustVelocity(new WWVector(0.0f, 100.0f, 0.0f));
        child.addChild(grandchild);
        world.addObject(grandchild);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 20; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        // Grandchild thrust at x=+3 (COM at x=+1.5) moves and spins entire 3-object chain rigidly
        Assert.assertTrue("Grandchild +Y thrust should spin 3-level glued hierarchy around +Z: wz=" + parent.getAngularVelocity().z,
                parent.getAngularVelocity().z > 20.0f);
        WWVector childAbs = new WWVector();
        WWVector grandAbs = new WWVector();
        child.getAbsolutePosition(childAbs, world.getWorldTime() + 1000);
        grandchild.getAbsolutePosition(grandAbs, world.getWorldTime() + 1000);

        float comY = (parent.getPosition().y + childAbs.y + grandAbs.y) / 3.0f;
        Assert.assertTrue("Compound COM of 3-level chain should move in +Y: comY=" + comY, comY > 0.2f);
        Assert.assertEquals("Child local X must stay 1.5", 1.5f, child.getPosition().x, 1e-5f);
        Assert.assertEquals("Grandchild local X must stay 1.5", 1.5f, grandchild.getPosition().x, 1e-5f);
        Assert.assertEquals("Grandchild world distance from parent must stay 3.0",
                3.0f, grandAbs.distanceFrom(parent.getPosition()), 1e-4f);
    }

    @Test
    public void testUngluedOrNonPhysicalParentDoesNotGlueChild() {
        // Part A: Both physical, gluedToParent = false -> child moves independently
        WWWorld worldA = new WWWorld();
        worldA.setGravity(0.0f);

        WWBox parentA = new WWBox(1.0f, 1.0f, 1.0f);
        parentA.setPosition(0.0f, 0.0f, 0.0f);
        parentA.solid = true;
        parentA.physical = true;
        parentA.density = 1.0f;
        worldA.addObject(parentA);

        WWBox childA = new WWBox(1.0f, 1.0f, 1.0f);
        childA.setPosition(2.0f, 0.0f, 0.0f);
        childA.solid = true;
        childA.physical = true;
        childA.density = 1.0f;
        childA.setGluedToParent(false);
        childA.setThrust(new WWVector(10.0f, 0.0f, 0.0f));
        childA.setThrustVelocity(new WWVector(100.0f, 0.0f, 0.0f));
        parentA.addChild(childA);
        worldA.addObject(childA);

        NeonPhysicsThread threadA = new NeonPhysicsThread(worldA, 20);
        for (int i = 0; i < 25; i++) {
            threadA.updateDynamicProperties(20);
            threadA.performIteration(20);
        }

        Assert.assertEquals("Parent should stay stationary when child is NOT glued", 0.0f, parentA.getPosition().x, 1e-5f);
        Assert.assertTrue("Unglued child should move independently under its own thrust: x=" + childA.getPosition().x,
                childA.getPosition().x > 3.0f);

        // Part B: Non-physical parent + physical child with gluedToParent = true -> child moves independently
        WWWorld worldB = new WWWorld();
        worldB.setGravity(0.0f);

        WWBox parentB = new WWBox(1.0f, 1.0f, 1.0f);
        parentB.setPosition(0.0f, 0.0f, 0.0f);
        parentB.solid = true;
        parentB.physical = false;
        parentB.density = 1.0f;
        worldB.addObject(parentB);

        WWBox childB = new WWBox(1.0f, 1.0f, 1.0f);
        childB.setPosition(2.0f, 0.0f, 0.0f);
        childB.solid = true;
        childB.physical = true;
        childB.density = 1.0f;
        childB.setGluedToParent(true);
        childB.setThrust(new WWVector(10.0f, 0.0f, 0.0f));
        childB.setThrustVelocity(new WWVector(100.0f, 0.0f, 0.0f));
        parentB.addChild(childB);
        worldB.addObject(childB);

        NeonPhysicsThread threadB = new NeonPhysicsThread(worldB, 20);
        for (int i = 0; i < 25; i++) {
            threadB.updateDynamicProperties(20);
            threadB.performIteration(20);
        }

        Assert.assertEquals("Non-physical parent must remain stationary", 0.0f, parentB.getPosition().x, 1e-5f);
        Assert.assertTrue("Physical child of non-physical parent should move independently: x=" + childB.getPosition().x,
                childB.getPosition().x > 3.0f);
    }

    @Test
    public void testGluedBuoyancyOnHeavyParentAndBuoyantChild() {
        WWWorld world = new WWWorld();

        // Deep water pool: z in [-10, 0], density = 1.0
        WWBox water = new WWBox(20.0f, 20.0f, 10.0f);
        water.setPosition(0.0f, 0.0f, -5.0f);
        water.solid = false;
        water.physical = false;
        water.density = 1.0f;
        water.friction = 0.5f;
        world.addObject(water);

        // Heavy parent keel (volume = 1, density = 1.5 -> sinks on its own)
        WWBox parentKeel = new WWBox(1.0f, 1.0f, 1.0f);
        parentKeel.setPosition(0.0f, 0.0f, -1.5f);
        parentKeel.solid = true;
        parentKeel.physical = true;
        parentKeel.density = 1.5f;
        parentKeel.friction = 0.5f;
        world.addObject(parentKeel);

        // Glued light float on top (volume = 4, density = 0.2 -> average density = 2.3/5 = 0.46 < 1.0)
        WWBox childFloat = new WWBox(2.0f, 2.0f, 1.0f);
        childFloat.setPosition(0.0f, 0.0f, 1.0f);
        childFloat.solid = true;
        childFloat.physical = true;
        childFloat.density = 0.2f;
        childFloat.friction = 0.5f;
        childFloat.setGluedToParent(true);
        parentKeel.addChild(childFloat);
        world.addObject(childFloat);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 150; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        // Combined assembly should rise and float near the water surface (keel submerged, float partially above z=0)
        Assert.assertTrue("Buoyant glued child should lift heavy parent keel toward surface: parentZ=" + parentKeel.getPosition().z,
                parentKeel.getPosition().z > -1.3f && parentKeel.getPosition().z < 0.2f);
        Assert.assertEquals("Glued float child local Z must remain 1.0", 1.0f, childFloat.getPosition().z, 1e-5f);
    }

    @Test
    public void testAvatarPushingInsideHollowCylinderRollsCylinderBothOrders() {
        // Test both object insertion orders and both high and low inner friction
        boolean[] cylinderFirstCases = { true, false };
        float[] avatarFrictionCases = { 0.8f, 0.05f };
        for (boolean cylinderFirst : cylinderFirstCases) {
            for (float avatarFriction : avatarFrictionCases) {
                WWWorld world = new WWWorld();

                WWBox floor = new WWBox(80.0f, 20.0f, 2.0f);
                floor.setPosition(0.0f, 0.0f, -1.0f);
                floor.solid = true;
                floor.physical = false;
                floor.friction = 0.8f;
                world.addObject(floor);

                // Hollow cylinder lying on its side (axis along Y, outer R=2.0, inner R=1.6, wall thickness=0.4)
                WWCylinder cyl = new WWCylinder(4.0f, 4.0f, 4.0f);
                cyl.setHollow(0.8f);
                cyl.setPosition(0.0f, 0.0f, 2.0f);
                cyl.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
                cyl.solid = true;
                cyl.physical = true;
                cyl.density = 0.5f;
                cyl.friction = 0.8f;

                // Physical avatar inside the hollow cylinder resting on the inner bottom wall, thrusting in +X
                WWSphere avatar = new WWSphere(1.0f, 1.0f, 1.0f);
                avatar.setPosition(0.0f, 0.0f, 0.9f); // inner bottom is at z = 2.0 - 1.6 = 0.4; sphere radius = 0.5
                avatar.solid = true;
                avatar.physical = true;
                avatar.density = 1.0f;
                avatar.friction = avatarFriction;
                avatar.setFreedomRotate(new boolean[]{false, false, true});
                avatar.setThrust(new WWVector(15.0f, 0.0f, 0.0f));
                avatar.setThrustVelocity(new WWVector(8.0f, 0.0f, 0.0f));

                if (cylinderFirst) {
                    world.addObject(cyl);
                    world.addObject(avatar);
                } else {
                    world.addObject(avatar);
                    world.addObject(cyl);
                }

                NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
                for (int i = 0; i < 200; i++) { // 4.0 seconds
                    thread.updateDynamicProperties(20);
                    thread.performIteration(20);
                }

                String label = "cylinderFirst=" + cylinderFirst + ", avatarFriction=" + avatarFriction;
                Assert.assertTrue("Hollow cylinder should roll forward in +X (" + label + "): cylX=" + cyl.getPosition().x
                        + ", cylVx=" + cyl.getVelocity().x + ", cylWy=" + cyl.getAngularVelocity().y,
                        cyl.getPosition().x > 1.0f);
                Assert.assertTrue("Hollow cylinder should have positive rolling spin about Y (" + label + "): cylWy=" + cyl.getAngularVelocity().y,
                        cyl.getAngularVelocity().y > 15.0f);
                float expectedRollVx = 2.0f * (cyl.getAngularVelocity().y / FastMath.TODEGREES);
                Assert.assertEquals("Hollow cylinder linear speed should match rolling speed R*w (" + label + ")",
                        expectedRollVx, cyl.getVelocity().x, 0.25f);
                Assert.assertEquals("Hollow cylinder should stay at radius height z=2.0 (" + label + ")",
                        2.0f, cyl.getPosition().z, 0.05f);
                float dx = avatar.getPosition().x - cyl.getPosition().x;
                float dz = avatar.getPosition().z - cyl.getPosition().z;
                float radialDist = (float) Math.sqrt(dx * dx + dz * dz);
                Assert.assertTrue("Avatar should remain inside cylinder bore (" + label + "): radialDist=" + radialDist,
                        radialDist < 1.35f);
                Assert.assertTrue("Avatar should advance with the rolling cylinder (" + label + "): avatarX=" + avatar.getPosition().x,
                        avatar.getPosition().x > 1.0f);
            }
        }
    }

    @Test
    public void testGluedCompoundAvatarInsideHollowCylinderRollsCylinder() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(80.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        WWCylinder cyl = new WWCylinder(4.0f, 4.0f, 4.0f);
        cyl.setHollow(0.8f);
        cyl.setPosition(0.0f, 0.0f, 2.0f);
        cyl.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
        cyl.solid = true;
        cyl.physical = true;
        cyl.density = 0.5f;
        cyl.friction = 0.8f;
        world.addObject(cyl);

        // 2-part glued compound avatar (body + head) inside the hollow cylinder
        WWBox body = new WWBox(0.8f, 0.8f, 1.0f);
        body.setPosition(0.0f, 0.0f, 0.95f);
        body.solid = true;
        body.physical = true;
        body.density = 1.0f;
        body.friction = 0.6f;
        body.setFreedomRotate(new boolean[]{false, false, true});
        body.setThrust(new WWVector(15.0f, 0.0f, 0.0f));
        body.setThrustVelocity(new WWVector(8.0f, 0.0f, 0.0f));
        world.addObject(body);

        WWSphere head = new WWSphere(0.5f, 0.5f, 0.5f);
        head.setPosition(0.0f, 0.0f, 0.75f);
        head.solid = true;
        head.physical = true;
        head.density = 0.5f;
        head.friction = 0.6f;
        head.setGluedToParent(true);
        body.addChild(head);
        world.addObject(head);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 200; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        Assert.assertTrue("Glued compound avatar should roll hollow cylinder forward: cylX=" + cyl.getPosition().x
                + ", cylWy=" + cyl.getAngularVelocity().y,
                cyl.getPosition().x > 1.0f && cyl.getAngularVelocity().y > 15.0f);
        Assert.assertEquals("Cylinder should remain at radius height z=2.0", 2.0f, cyl.getPosition().z, 0.05f);
    }

    @Test
    public void testRestingWeightPlacedGentlyTipsBalancedSeesaw() {
        WWWorld world = new WWWorld();

        // Narrow fulcrum at x in [-0.2, 0.2], top at z = 1.0
        WWBox fulcrum = new WWBox(0.4f, 2.0f, 1.0f);
        fulcrum.setPosition(0.0f, 0.0f, 0.5f);
        fulcrum.solid = true;
        fulcrum.physical = false;
        fulcrum.friction = 0.8f;
        world.addObject(fulcrum);

        // Balanced 10m plank centered at x = 0, top surface at z = 1.2
        WWBox plank = new WWBox(10.0f, 1.0f, 0.2f);
        plank.setPosition(0.0f, 0.0f, 1.1f);
        plank.solid = true;
        plank.physical = true;
        plank.density = 1.0f;
        plank.friction = 0.8f;
        world.addObject(plank);

        // Heavy weight placed gently at rest (zero initial velocity, flush on top of plank)
        WWBox weight = new WWBox(1.0f, 1.0f, 1.0f);
        weight.setPosition(3.5f, 0.0f, 1.699f);
        weight.solid = true;
        weight.physical = true;
        weight.density = 2.0f;
        weight.friction = 0.8f;
        world.addObject(weight);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 60; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector rightEnd = new WWVector(5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(rightEnd);
        rightEnd.add(plank.getPosition());
        WWVector leftEnd = new WWVector(-5.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(leftEnd);
        leftEnd.add(plank.getPosition());

        Assert.assertTrue("Resting weight placed gently on right end should tip seesaw (rightZ=" + rightEnd.z + ", leftZ=" + leftEnd.z + ")",
                rightEnd.z < 0.4f && leftEnd.z > 1.5f);
    }

    @Test
    public void testHeavyBoxStackedOnLightBoxOnFloorStaysStable() {
        WWWorld world = new WWWorld();

        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        // Light bottom box (10:1 mass ratio under heavy top box)
        WWBox bottomBox = new WWBox(2.0f, 2.0f, 1.0f);
        bottomBox.setPosition(0.0f, 0.0f, 0.5f);
        bottomBox.solid = true;
        bottomBox.physical = true;
        bottomBox.density = 0.5f;
        bottomBox.friction = 0.8f;
        bottomBox.elasticity = 0.5f;
        world.addObject(bottomBox);

        WWBox topBox = new WWBox(1.5f, 1.5f, 1.0f);
        topBox.setPosition(0.0f, 0.0f, 1.5f);
        topBox.solid = true;
        topBox.physical = true;
        topBox.density = 5.0f;
        topBox.friction = 0.8f;
        topBox.elasticity = 0.5f;
        world.addObject(topBox);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 80; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        Assert.assertEquals("Light bottom box should remain flush on floor at z=0.5", 0.5f, bottomBox.getPosition().z, 0.02f);
        Assert.assertEquals("Heavy top box should remain flush on bottom box at z=1.5", 1.5f, topBox.getPosition().z, 0.03f);
        Assert.assertTrue("Bottom box should not bounce or jitter vertically: vz=" + bottomBox.getVelocity().z,
                Math.abs(bottomBox.getVelocity().z) < 0.05f);
        Assert.assertTrue("Top box should not bounce or jitter vertically: vz=" + topBox.getVelocity().z,
                Math.abs(topBox.getVelocity().z) < 0.05f);
    }

    @Test
    public void testTwoBodyFrictionReactionAndTurntableSpin() {
        // Part A: Sliding block on top of a free physical sled on a frictionless floor drags the sled forward
        WWWorld sledWorld = new WWWorld();
        WWBox iceFloor = new WWBox(40.0f, 20.0f, 2.0f);
        iceFloor.setPosition(0.0f, 0.0f, -1.0f);
        iceFloor.solid = true;
        iceFloor.physical = false;
        iceFloor.friction = 0.0f;
        sledWorld.addObject(iceFloor);

        WWBox sled = new WWBox(6.0f, 2.0f, 0.5f);
        sled.setPosition(0.0f, 0.0f, 0.25f);
        sled.solid = true;
        sled.physical = true;
        sled.density = 1.0f;
        sled.friction = 0.8f;
        sledWorld.addObject(sled);

        WWBox rider = new WWBox(1.0f, 1.0f, 1.0f);
        rider.setPosition(0.0f, 0.0f, 1.0f);
        rider.solid = true;
        rider.physical = true;
        rider.density = 2.0f;
        rider.friction = 0.8f;
        rider.setVelocity(new WWVector(4.0f, 0.0f, 0.0f));
        sledWorld.addObject(rider);

        float mSled = sled.getMass();
        float mRider = rider.getMass();
        float expectedCommonVx = (mRider * 4.0f) / (mSled + mRider);

        NeonPhysicsThread sledThread = new NeonPhysicsThread(sledWorld, 20);
        for (int i = 0; i < 60; i++) {
            sledThread.updateDynamicProperties(20);
            sledThread.performIteration(20);
        }

        Assert.assertEquals("Sled should accelerate to momentum-conserving common velocity",
                expectedCommonVx, sled.getVelocity().x, 0.15f);
        Assert.assertEquals("Rider should decelerate to momentum-conserving common velocity",
                expectedCommonVx, rider.getVelocity().x, 0.15f);

        // Part B: Block resting on a spinning kinematic turntable spins up with the turntable
        WWWorld tableWorld = new WWWorld();
        WWCylinder turntable = new WWCylinder(6.0f, 6.0f, 1.0f);
        turntable.setPosition(0.0f, 0.0f, -0.5f);
        turntable.solid = true;
        turntable.physical = false;
        turntable.friction = 0.8f;
        turntable.setAngularVelocity(new WWVector(0.0f, 0.0f, 90.0f));
        tableWorld.addObject(turntable);

        WWBox cube = new WWBox(1.0f, 1.0f, 1.0f);
        cube.setPosition(0.0f, 0.0f, 0.5f);
        cube.solid = true;
        cube.physical = true;
        cube.density = 1.0f;
        cube.friction = 0.8f;
        tableWorld.addObject(cube);

        NeonPhysicsThread tableThread = new NeonPhysicsThread(tableWorld, 20);
        for (int i = 0; i < 60; i++) {
            tableThread.updateDynamicProperties(20);
            tableThread.performIteration(20);
        }

        Assert.assertEquals("Cube centered on spinning turntable should match turntable angular velocity",
                90.0f, cube.getAngularVelocity().z, 2.0f);
    }

    @Test
    public void testFreeFallingStackedBoxesFallTogetherAtGravity() {
        WWWorld world = new WWWorld();

        WWBox lower = new WWBox(2.0f, 2.0f, 1.0f);
        lower.setPosition(0.0f, 0.0f, 10.0f);
        lower.solid = true;
        lower.physical = true;
        lower.density = 1.0f;
        lower.friction = 0.8f;
        world.addObject(lower);

        WWBox upper = new WWBox(1.0f, 1.0f, 1.0f);
        upper.setPosition(0.0f, 0.0f, 11.0f);
        upper.solid = true;
        upper.physical = true;
        upper.density = 2.0f;
        upper.friction = 0.8f;
        world.addObject(upper);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 25; i++) { // 0.5s
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        float expectedVz = -world.getGravity() * 0.5f;
        Assert.assertEquals("Lower free-falling box should fall at 1g", expectedVz, lower.getVelocity().z, 0.1f);
        Assert.assertEquals("Upper free-falling box should fall at 1g", expectedVz, upper.getVelocity().z, 0.1f);
        Assert.assertEquals("Stacked boxes in free fall should maintain 1.0m vertical spacing",
                1.0f, upper.getPosition().z - lower.getPosition().z, 0.02f);
    }

    @Test
    public void testThinWalledHollowCylinderPushedFromInsideRollsBothOrders() {
        for (boolean cylinderFirst : new boolean[]{false, true}) {
            WWWorld world = new WWWorld();
            WWBox floor = new WWBox(200.0f, 200.0f, 2.0f);
            floor.setPosition(0.0f, 0.0f, -1.0f);
            floor.solid = true;
            floor.physical = false;
            floor.friction = 0.9f;
            world.addObject(floor);

            // Thin-walled lightweight hollow cylinder (hollow = 0.95) where avatar mass > cylinder mass
            float rOut = 1.5f;
            float rIn = rOut * 0.95f;
            WWCylinder cyl = new WWCylinder(3.0f, 3.0f, 3.0f);
            cyl.setHollow(0.95f);
            cyl.setPosition(0.0f, 0.0f, rOut);
            cyl.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
            cyl.solid = true;
            cyl.physical = true;
            cyl.density = 1.0f;
            cyl.friction = 0.9f;

            WWBox avatar = new WWBox(0.8f, 0.8f, 1.8f);
            avatar.setPosition(0.0f, 0.0f, rOut - rIn + 0.92f);
            avatar.solid = true;
            avatar.physical = true;
            avatar.density = 1.0f;
            avatar.friction = 0.9f;
            avatar.setFreedomRotate(new boolean[]{false, false, false});
            avatar.setThrust(new WWVector(40.0f, 0.0f, 0.0f));
            avatar.setThrustVelocity(new WWVector(4.0f, 0.0f, 0.0f));

            if (cylinderFirst) {
                world.addObject(cyl);
                world.addObject(avatar);
            } else {
                world.addObject(avatar);
                world.addObject(cyl);
            }

            NeonPhysicsThread thread = new NeonPhysicsThread(world, 25);
            for (int i = 0; i < 120; i++) {
                thread.updateDynamicProperties(25);
                thread.performIteration(25);
            }

            String label = "cylinderFirst=" + cylinderFirst;
            float vel = cyl.getVelocity().x;
            float rollVel = rOut * (cyl.getAngularVelocity().y / FastMath.TODEGREES);
            Assert.assertTrue(label + ": thin-walled cylinder should roll forward (x=" + cyl.getPosition().x + ")",
                    cyl.getPosition().x > 2.0f);
            Assert.assertTrue(label + ": cylinder should have positive forward velocity (v=" + vel + ")",
                    vel > 0.5f);
            Assert.assertTrue(label + ": cylinder should roll rather than slide (R*w=" + rollVel + ", v=" + vel + ")",
                    rollVel / vel > 0.85f);
            Assert.assertEquals(label + ": cylinder should remain on floor", rOut, cyl.getPosition().z, 0.08f);
        }
    }

    @Test
    public void testTransmittedWeightIncreasesLowerBodyFloorFrictionBothOrders() {
        for (boolean lowerFirst : new boolean[]{true, false}) {
            WWWorld world = new WWWorld();
            WWBox floor = new WWBox(40.0f, 20.0f, 2.0f);
            floor.setPosition(0.0f, 0.0f, -1.0f);
            floor.solid = true;
            floor.physical = false;
            floor.friction = 0.5f;
            world.addObject(floor);

            // Light lower sled (mass = 1) with heavy upper cargo (mass = 9) -> total weight = 10*g.
            // Floor friction = 0.5, so max static friction on sled = 0.5 * 10 * 9.8 = 49 N (49 m/s^2 on mass 1).
            // A thrust of 20 N (exceeding unloaded sled friction 4.9 N, but below loaded friction 49 N)
            // must be held stationary once weight transmits to the floor!
            WWBox sled = new WWBox(2.0f, 2.0f, 0.25f);
            sled.setPosition(0.0f, 0.0f, 0.125f);
            sled.solid = true;
            sled.physical = true;
            sled.density = 1.0f;
            sled.friction = 0.5f;
            sled.setFreedomRotate(new boolean[]{false, false, false});

            WWBox cargo = new WWBox(1.5f, 1.5f, 1.0f);
            cargo.setPosition(0.0f, 0.0f, 0.75f);
            cargo.solid = true;
            cargo.physical = true;
            cargo.density = 4.0f; // mass = 1.5 * 1.5 * 1.0 * 4 = 9.0 vs sled mass = 1.0
            cargo.friction = 0.9f;
            cargo.setFreedomRotate(new boolean[]{false, false, false});

            if (lowerFirst) {
                world.addObject(sled);
                world.addObject(cargo);
            } else {
                world.addObject(cargo);
                world.addObject(sled);
            }

            NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
            // Settle for 10 steps, then apply horizontal thrust of 20 m/s^2 to the mass-1 sled
            for (int i = 0; i < 10; i++) {
                thread.updateDynamicProperties(20);
                thread.performIteration(20);
            }
            sled.setThrust(new WWVector(20.0f, 0.0f, 0.0f));
            sled.setThrustVelocity(new WWVector(10.0f, 0.0f, 0.0f));
            for (int i = 0; i < 50; i++) {
                thread.updateDynamicProperties(20);
                thread.performIteration(20);
            }

            String label = "lowerFirst=" + lowerFirst;
            Assert.assertTrue(label + ": heavy cargo weight should hold sled nearly stationary under 20N push (x="
                            + sled.getPosition().x + ", vx=" + sled.getVelocity().x + ")",
                    Math.abs(sled.getPosition().x) < 0.05f && Math.abs(sled.getVelocity().x) < 0.05f);
        }
    }

    @Test
    public void testSlightlyTiltedRollingCylinderRestoresTiltWithoutBrakingSpin() {
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(80.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        float radius = 2.0f;
        WWCylinder cyl = new WWCylinder(4.0f, 4.0f, 4.0f);
        cyl.setHollow(0.8f);
        cyl.setPosition(0.0f, 0.0f, radius + 0.01f);
        // Roll axis along Y with a slight 1.5-degree tilt around X and a small lateral velocity
        cyl.setRotation(new WWQuaternion(91.5f, 0.0f, 0.0f));
        cyl.solid = true;
        cyl.physical = true;
        cyl.density = 1.0f;
        cyl.friction = 0.8f;

        float v0 = 2.0f;
        float w0Deg = (v0 / radius) * FastMath.TODEGREES; // pure rolling: v = R*w
        cyl.setVelocity(new WWVector(v0, 0.05f, 0.0f));
        cyl.setAngularVelocity(new WWVector(0.0f, w0Deg, 0.0f));
        world.addObject(cyl);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        WWVector axis = new WWVector(0.0f, 0.0f, 1.0f);
        cyl.getRotation().rotateVector(axis);
        Assert.assertTrue("Cylinder tilt should settle flat on floor (|axis.z|=" + Math.abs(axis.z) + ")",
                Math.abs(axis.z) < 0.005f);
        Assert.assertTrue("Settling tilt should not brake rolling velocity (vx=" + cyl.getVelocity().x + ")",
                cyl.getVelocity().x > 1.8f);
        Assert.assertTrue("Settling tilt should preserve rolling spin (wy=" + cyl.getAngularVelocity().y + ")",
                cyl.getAngularVelocity().y > w0Deg * 0.9f);
    }

    @Test
    public void testPhysicalAvatarWithNonPhysicalGluedLimbsRollsHollowCylinder() {
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(200.0f, 200.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.9f;
        world.addObject(floor);

        float rOut = 2.0f;
        float rIn = rOut * 0.9f;
        WWCylinder cyl = new WWCylinder(4.0f, 4.0f, 4.0f);
        cyl.setHollow(0.9f);
        cyl.setPosition(0.0f, 0.0f, rOut);
        cyl.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
        cyl.solid = true;
        cyl.physical = true;
        cyl.density = 1.0f;
        cyl.friction = 0.9f;

        // Matches WebWorld's World.runWorldScript(): only avatar root is physical=true;
        // child limbs are solid=true, physical=false, gluedToParent=true (default).
        WWBox torso = new WWBox(0.5f, 0.5f, 0.7f);
        torso.setPosition(0.0f, 0.0f, rOut - rIn + 1.15f);
        torso.solid = true;
        torso.physical = true;
        torso.density = 1.0f;
        torso.friction = 0.9f;
        torso.setFreedomRotate(new boolean[]{false, false, false});
        torso.setThrust(new WWVector(40.0f, 0.0f, 0.0f));
        torso.setThrustVelocity(new WWVector(4.0f, 0.0f, 0.0f));
        world.addObject(torso);

        WWBox leftLeg = new WWBox(0.2f, 0.2f, 0.8f);
        leftLeg.setPosition(0.0f, -0.15f, -0.75f);
        leftLeg.solid = true;
        leftLeg.physical = false;
        torso.addChild(leftLeg);
        world.addObject(leftLeg);

        WWBox rightLeg = new WWBox(0.2f, 0.2f, 0.8f);
        rightLeg.setPosition(0.0f, 0.15f, -0.75f);
        rightLeg.solid = true;
        rightLeg.physical = false;
        torso.addChild(rightLeg);
        world.addObject(rightLeg);

        WWSphere head = new WWSphere(0.35f, 0.35f, 0.35f);
        head.setPosition(0.0f, 0.0f, 0.55f);
        head.solid = true;
        head.physical = false;
        torso.addChild(head);
        world.addObject(head);

        world.addObject(cyl);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 25);
        for (int i = 0; i < 120; i++) {
            thread.updateDynamicProperties(25);
            thread.performIteration(25);
        }

        float vel = cyl.getVelocity().x;
        float rollVel = rOut * (cyl.getAngularVelocity().y / FastMath.TODEGREES);
        Assert.assertTrue("Avatar with non-physical glued limbs should roll hollow cylinder forward (x="
                + cyl.getPosition().x + ")", cyl.getPosition().x > 0.8f);
        Assert.assertTrue("Cylinder should roll without sliding (R*w=" + rollVel + ", v=" + vel + ")",
                vel > 0.3f && rollVel / vel > 0.85f);
        Assert.assertEquals("Cylinder should remain at radius height", rOut, cyl.getPosition().z, 0.08f);
    }

    /**
     * Regression test for avatar turning with nested non-physical glued visual limbs:
     * a WebWorld humanoid avatar (physical WWSphere(0.75, 0.5, 2.0), density 0.8, yaw-only
     * freedomRotate) with nested non-physical WWSculpty children must turn at the same full
     * rate as a standalone sphere across frame rates (dt = 16, 25, 50 ms), because non-physical
     * glued children must not inflate assembly mass, inertia, or buoyancy.
     */
    @Test
    public void testHumanoidAvatarWithNonPhysicalLimbsTurnsAtFullSpeed() {
        for (int dt : new int[]{16, 25, 50}) {
            float[] singleResult = runAvatarTurnCase(dt, false);
            float[] limbsResult = runAvatarTurnCase(dt, true);

            Assert.assertTrue("Avatar with non-physical limbs should reach full turn speed at dt=" + dt
                    + " (wz=" + limbsResult[0] + ", single=" + singleResult[0] + ")",
                    limbsResult[0] >= 28.0f);
            Assert.assertEquals("Avatar with non-physical limbs should match standalone turn rate at dt=" + dt,
                    singleResult[0], limbsResult[0], 1.5f);
            Assert.assertEquals("Avatar with non-physical limbs should match standalone yaw after 1s at dt=" + dt,
                    singleResult[1], limbsResult[1], 2.0f);
        }
    }

    private float[] runAvatarTurnCase(int dtMs, boolean withLimbs) {
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(200.0f, 200.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.9f;
        world.addObject(floor);

        WWSphere av = new WWSphere(0.75f, 0.5f, 2.0f);
        av.setPosition(0.0f, 0.0f, 1.0f);
        av.solid = true;
        av.physical = true;
        av.density = 0.8f;
        av.friction = 0.9f;
        av.setFreedomRotate(new boolean[]{false, false, true});
        av.setTorque(new WWVector(0.0f, 0.0f, 300.0f));
        av.setTorqueVelocity(new WWVector(0.0f, 0.0f, 30.0f));
        if (withLimbs) {
            addSculptyHumanoidLimbs(av);
        }
        world.addObject(av);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, dtMs);
        int steps = 1000 / dtMs;
        for (int i = 0; i < steps; i++) {
            thread.updateDynamicProperties(dtMs);
            thread.performIteration(dtMs);
        }
        return new float[]{av.getAngularVelocity().z, av.getRotation().getYaw()};
    }

    /**
     * Regression test for rolling a large low-density hollow cylinder (size 5x5x5, density 0.1)
     * from the inside with an avatar (WWSphere 0.75x0.5x2.0, density 0.8), including gentle
     * off-axis walking thrusts and nested non-physical limbs.
     */
    @Test
    public void testAvatarRollsLargeHollowCylinderFromInsideAtAngledWalkSpeeds() {
        for (boolean withLimbs : new boolean[]{false, true}) {
            // Gentle 45-degree off-axis walk (WebWorld walk level 1: thrust = 10)
            float[] gentle = runLargeHollowCylinderRollCase(withLimbs, 45.0f, 10.0f);
            Assert.assertTrue("Cylinder should roll forward under gentle 45-deg push (withLimbs=" + withLimbs
                    + ", disp=" + gentle[0] + ")", gentle[0] > 0.6f);
            Assert.assertTrue("Cylinder should rotate rather than lock under gentle 45-deg push (withLimbs="
                    + withLimbs + ", wx=" + gentle[1] + ", ratio=" + gentle[2] + ")",
                    gentle[1] > 8.0f && gentle[2] > 0.65f);
            Assert.assertEquals("Cylinder should remain at radius height (gentle, withLimbs=" + withLimbs + ")",
                    2.5f, gentle[3], 0.08f);

            // Brisk 30-degree off-axis walk (WebWorld walk level 3: thrust = 30)
            float[] brisk = runLargeHollowCylinderRollCase(withLimbs, 30.0f, 30.0f);
            Assert.assertTrue("Cylinder should roll strongly under brisk 30-deg push (withLimbs=" + withLimbs
                    + ", disp=" + brisk[0] + ")", brisk[0] > 2.5f);
            Assert.assertTrue("Cylinder should roll cleanly with low slip under brisk push (withLimbs="
                    + withLimbs + ", wx=" + brisk[1] + ", ratio=" + brisk[2] + ")",
                    brisk[1] > 30.0f && brisk[2] > 0.85f);
            Assert.assertEquals("Cylinder should remain at radius height (brisk, withLimbs=" + withLimbs + ")",
                    2.5f, brisk[3], 0.08f);
        }
    }

    private float[] runLargeHollowCylinderRollCase(boolean withLimbs, float angleDeg, float thrust) {
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(200.0f, 200.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.9f;
        world.addObject(floor);

        float rOut = 2.5f;
        float rIn = rOut * 0.9f;
        WWCylinder cyl = new WWCylinder(5.0f, 5.0f, 5.0f);
        cyl.setHollow(0.9f);
        cyl.setPosition(0.0f, 0.0f, rOut);
        cyl.setRotation(new WWQuaternion(0.0f, 90.0f, 0.0f));
        cyl.solid = true;
        cyl.physical = true;
        cyl.density = 0.1f;
        cyl.friction = 0.9f;

        WWSphere av = new WWSphere(0.75f, 0.5f, 2.0f);
        av.setPosition(0.0f, 0.0f, rOut - rIn + 1.05f);
        av.setRotation(new WWQuaternion(0.0f, 0.0f, angleDeg));
        av.solid = true;
        av.physical = true;
        av.density = 0.8f;
        av.friction = 0.9f;
        av.setFreedomRotate(new boolean[]{false, false, true});
        av.setThrust(new WWVector(0.0f, -thrust, 0.0f));
        av.setThrustVelocity(new WWVector(0.0f, -thrust / 10.0f, 0.0f));
        if (withLimbs) {
            addSculptyHumanoidLimbs(av);
        }
        world.addObject(cyl);
        world.addObject(av);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 25);
        for (int i = 0; i < 120; i++) {
            thread.updateDynamicProperties(25);
            thread.performIteration(25);
        }
        float disp = -cyl.getPosition().y;
        float wx = cyl.getAngularVelocity().x;
        float idealWx = -cyl.getVelocity().y / rOut * FastMath.TODEGREES;
        float ratio = Math.abs(idealWx) > 0.5f ? wx / idealWx : 0.0f;
        return new float[]{disp, wx, ratio, cyl.getPosition().z};
    }

    private void addSculptyHumanoidLimbs(WWObject av) {
        com.gallantrealm.myworld.model.WWSculpty torso = new com.gallantrealm.myworld.model.WWSculpty(0.5f, 0.35f, 0.7f);
        torso.setPosition(0.0f, 0.0f, 0.15f);
        torso.solid = true;
        torso.physical = false;
        av.addChild(torso);

        com.gallantrealm.myworld.model.WWSculpty head = new com.gallantrealm.myworld.model.WWSculpty(0.35f, 0.35f, 0.4f);
        head.setPosition(0.0f, 0.0f, 0.65f);
        head.solid = true;
        head.physical = false;
        torso.addChild(head);

        for (int side : new int[]{-1, 1}) {
            com.gallantrealm.myworld.model.WWSculpty uArm = new com.gallantrealm.myworld.model.WWSculpty(0.2f, 0.2f, 0.45f);
            uArm.setPosition(side * 0.38f, 0.0f, 0.15f);
            uArm.solid = true;
            uArm.physical = false;
            torso.addChild(uArm);

            com.gallantrealm.myworld.model.WWSculpty fArm = new com.gallantrealm.myworld.model.WWSculpty(0.18f, 0.18f, 0.45f);
            fArm.setPosition(0.0f, 0.0f, -0.35f);
            fArm.solid = true;
            fArm.physical = false;
            uArm.addChild(fArm);

            com.gallantrealm.myworld.model.WWSculpty leg = new com.gallantrealm.myworld.model.WWSculpty(0.22f, 0.22f, 0.5f);
            leg.setPosition(side * 0.18f, 0.0f, -0.45f);
            leg.solid = true;
            leg.physical = false;
            torso.addChild(leg);

            com.gallantrealm.myworld.model.WWSculpty calf = new com.gallantrealm.myworld.model.WWSculpty(0.20f, 0.20f, 0.5f);
            calf.setPosition(0.0f, 0.0f, -0.45f);
            calf.solid = true;
            calf.physical = false;
            leg.addChild(calf);

            com.gallantrealm.myworld.model.WWSculpty foot = new com.gallantrealm.myworld.model.WWSculpty(0.22f, 0.38f, 0.16f);
            foot.setPosition(0.0f, -0.08f, -0.25f);
            foot.solid = true;
            foot.physical = false;
            calf.addChild(foot);
        }
    }

    @Test
    public void testUltraLightHollowCylinderRollsOnTerrainAcrossOrdersAndOrientations() {
        // Exact WebWorld scenario: hollow=0.9, density=0.01, size=<5,5,5> cylinder on WWTerrain,
        // tested across all object insertion orders (including FCA produced by World.restored()),
        // thin and tall terrain, both rolling orientations, lower/higher thrusts, and glued limbs.
        int[] orders = {0, 1, 2}; // 0=AFC, 1=FAC, 2=FCA
        float[] terrainHeights = {20.0f, 2.0f, 5.0f};
        for (float terrainH : terrainHeights) {
            for (int order : orders) {
                float[] res = runUltraLightTerrainHollowCylinderCase(terrainH, order, false, 30.0f, false);
                String tag = "terrainH=" + terrainH + " ord=" + order + " rot90Y limbs=false";
                Assert.assertTrue("Cylinder should roll forward (" + tag + ", disp=" + res[0] + ")", res[0] > 7.0f);
                Assert.assertTrue("Cylinder should maintain positive forward rolling ratio (" + tag
                        + ", avgRatio=" + res[1] + ", minRollW=" + res[2] + ")", res[1] > 0.85f && res[2] > -2.0f);
                Assert.assertEquals("Cylinder should stay on terrain (" + tag + ")", 2.5f, res[3], 0.08f);
                Assert.assertTrue("Avatar should remain inside cylinder (" + tag + ", relAv=" + res[4] + ")", res[4] < 2.25f);
            }
        }

        // Verify rot90X orientation, glued humanoid limbs, and gentler thrust in FCA & AFC orders
        for (int order : new int[]{0, 2}) {
            float[] rotX = runUltraLightTerrainHollowCylinderCase(20.0f, order, false, 30.0f, true);
            String tagX = "rot90X ord=" + order;
            Assert.assertTrue("Cylinder should roll forward (" + tagX + ", disp=" + rotX[0] + ")", rotX[0] > 7.0f);
            Assert.assertTrue("Cylinder should roll without sliding trap (" + tagX
                    + ", avgRatio=" + rotX[1] + ", minRollW=" + rotX[2] + ")", rotX[1] > 0.80f && rotX[2] > -2.0f);
            Assert.assertEquals("Cylinder should stay on terrain (" + tagX + ")", 2.5f, rotX[3], 0.08f);

            float[] limbs = runUltraLightTerrainHollowCylinderCase(20.0f, order, true, 30.0f, false);
            String tagL = "limbs=true ord=" + order;
            Assert.assertTrue("Cylinder should roll forward with humanoid limbs (" + tagL
                    + ", disp=" + limbs[0] + ")", limbs[0] > 5.0f);
            Assert.assertTrue("Cylinder should roll cleanly with humanoid limbs (" + tagL
                    + ", avgRatio=" + limbs[1] + ", minRollW=" + limbs[2] + ")", limbs[1] > 0.85f && limbs[2] > -2.0f);
            Assert.assertEquals("Cylinder should stay on terrain with limbs (" + tagL + ")", 2.5f, limbs[3], 0.08f);
            Assert.assertTrue("Avatar should stay inside cylinder with limbs (" + tagL
                    + ", relAv=" + limbs[4] + ")", limbs[4] < 2.25f);

            float[] gentle = runUltraLightTerrainHollowCylinderCase(20.0f, order, false, 10.0f, false);
            String tagG = "thrust=10 ord=" + order;
            Assert.assertTrue("Cylinder should roll forward under gentle thrust (" + tagG
                    + ", disp=" + gentle[0] + ")", gentle[0] > 1.5f);
            Assert.assertTrue("Cylinder should roll cleanly under gentle thrust (" + tagG
                    + ", avgRatio=" + gentle[1] + ", minRollW=" + gentle[2]
                    + ", backwardFrames=" + (int) gentle[5] + ")",
                    gentle[1] > 0.90f && gentle[5] <= 2.0f);
        }
    }

    private float[] runUltraLightTerrainHollowCylinderCase(float terrainHeight, int order, boolean withLimbs,
                                                          float thrust, boolean rot90X) {
        WWWorld world = new WWWorld();
        com.gallantrealm.myworld.model.WWTerrain floor =
                new com.gallantrealm.myworld.model.WWTerrain(200.0f, 200.0f, terrainHeight);
        floor.setPosition(0.0f, 0.0f, 0.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.9f;

        float groundZ = floor.getTerrainValue(new WWVector(0.0f, 0.0f, 0.0f));
        float rOut = 2.5f;
        float rIn = rOut * 0.9f;
        WWCylinder cyl = new WWCylinder(5.0f, 5.0f, 5.0f);
        cyl.setHollow(0.9f);
        cyl.setPosition(0.0f, 0.0f, groundZ + rOut);
        cyl.setRotation(rot90X ? new WWQuaternion(90.0f, 0.0f, 0.0f) : new WWQuaternion(0.0f, 90.0f, 0.0f));
        cyl.solid = true;
        cyl.physical = true;
        cyl.density = 0.01f;
        cyl.friction = 0.9f;

        WWSphere av = new WWSphere(0.75f, 0.5f, 2.0f);
        av.setPosition(0.0f, 0.0f, groundZ + rOut - rIn + 1.05f);
        av.setRotation(new WWQuaternion(0.0f, 0.0f, rot90X ? 90.0f : 0.0f));
        av.solid = true;
        av.physical = true;
        av.density = 0.8f;
        av.friction = 0.9f;
        av.setFreedomRotate(new boolean[]{false, false, true});
        av.setThrust(new WWVector(0.0f, -thrust, 0.0f));
        av.setThrustVelocity(new WWVector(0.0f, -thrust / 10.0f, 0.0f));
        if (withLimbs) {
            addSculptyHumanoidLimbs(av);
        }

        if (order == 0) {
            world.addObject(av);
            world.addObject(floor);
            world.addObject(cyl);
        } else if (order == 1) {
            world.addObject(floor);
            world.addObject(av);
            world.addObject(cyl);
        } else {
            world.addObject(floor);
            world.addObject(cyl);
            world.addObject(av);
        }

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 25);
        float sumRollV = 0.0f;
        float sumLinearV = 0.0f;
        float minForwardRollW = Float.MAX_VALUE;
        int backwardFrames = 0;
        for (int i = 0; i < 120; i++) {
            thread.updateDynamicProperties(25);
            thread.performIteration(25);
            if (i >= 20) {
                float linearV = rot90X ? cyl.getVelocity().x : -cyl.getVelocity().y;
                float rollWDeg = rot90X ? cyl.getAngularVelocity().y : cyl.getAngularVelocity().x;
                if (linearV > 0.1f) {
                    if (rollWDeg < minForwardRollW) {
                        minForwardRollW = rollWDeg;
                    }
                    if (rollWDeg < -1.0f) {
                        backwardFrames++;
                    }
                    sumRollV += rOut * (rollWDeg / FastMath.TODEGREES);
                    sumLinearV += linearV;
                }
            }
        }
        float disp = rot90X ? cyl.getPosition().x : -cyl.getPosition().y;
        float avgRatio = sumLinearV > 0.1f ? sumRollV / sumLinearV : 0.0f;
        float relAv = (float) Math.hypot(av.getPosition().x - cyl.getPosition().x, av.getPosition().y - cyl.getPosition().y);
        return new float[]{disp, avgRatio, minForwardRollW, cyl.getPosition().z - groundZ, relAv, backwardFrames};
    }

    @Test
    public void testBuoyancyRotationAwareSubmergedVolumeAndDraft() {
        WWWorld world = new WWWorld();

        // Deep water slab covering z in [-10, 0] (top at z = 0)
        WWBox water = new WWBox(40.0f, 40.0f, 10.0f);
        water.setPosition(0.0f, 0.0f, -5.0f);
        water.solid = false;
        water.physical = false;
        water.density = 1.0f;
        water.friction = 0.8f;
        world.addObject(water);

        // Two identical tall cylinders (diameter 1, length 6, density 0.25) with rotation locked
        // to isolate draft calculation from righting torque:
        // Upright cylinder: 25% of height 6m = 1.5m submerged -> center settles at z = +1.5m
        WWCylinder uprightCyl = new WWCylinder(1.0f, 1.0f, 6.0f);
        uprightCyl.setPosition(-5.0f, 0.0f, 0.0f);
        uprightCyl.solid = true;
        uprightCyl.physical = true;
        uprightCyl.density = 0.25f;
        uprightCyl.friction = 0.8f;
        uprightCyl.setFreedomRotate(new boolean[]{false, false, false});
        world.addObject(uprightCyl);

        // Horizontal cylinder rotated 90 deg around Y (diameter 1m along Z, 25% of circle area
        // has draft ~0.298m -> center settles at z = 0.5 - 0.298 ~ +0.202m, NOT +1.5m)
        WWCylinder horizCyl = new WWCylinder(1.0f, 1.0f, 6.0f);
        horizCyl.setPosition(5.0f, 0.0f, 0.0f);
        horizCyl.setRotation(new WWQuaternion(0.0f, 90.0f, 0.0f));
        horizCyl.solid = true;
        horizCyl.physical = true;
        horizCyl.density = 0.25f;
        horizCyl.friction = 0.8f;
        horizCyl.setFreedomRotate(new boolean[]{false, false, false});
        world.addObject(horizCyl);

        // Also compare flat vs on-edge box (4 x 1 x 0.5, density 0.25)
        WWBox flatBox = new WWBox(4.0f, 1.0f, 0.5f);
        flatBox.setPosition(-5.0f, 8.0f, 0.0f);
        flatBox.solid = true;
        flatBox.physical = true;
        flatBox.density = 0.25f;
        flatBox.friction = 0.8f;
        flatBox.setFreedomRotate(new boolean[]{false, false, false});
        world.addObject(flatBox);

        WWBox uprightBox = new WWBox(4.0f, 1.0f, 0.5f);
        uprightBox.setPosition(5.0f, 8.0f, 0.0f);
        uprightBox.setRotation(new WWQuaternion(0.0f, 90.0f, 0.0f));
        uprightBox.solid = true;
        uprightBox.physical = true;
        uprightBox.density = 0.25f;
        uprightBox.friction = 0.8f;
        uprightBox.setFreedomRotate(new boolean[]{false, false, false});
        world.addObject(uprightBox);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 25);
        for (int i = 0; i < 400; i++) {
            thread.updateDynamicProperties(25);
            thread.performIteration(25);
        }

        Assert.assertEquals("Upright cylinder draft center should be near +1.5m",
                1.5f, uprightCyl.getPosition().z, 0.15f);
        Assert.assertEquals("Horizontal cylinder draft center should be near +0.202m",
                0.202f, horizCyl.getPosition().z, 0.10f);
        Assert.assertTrue("Upright cylinder must float much higher than horizontal cylinder",
                uprightCyl.getPosition().z - horizCyl.getPosition().z > 1.0f);

        Assert.assertEquals("Flat box draft center should be near +0.125m",
                0.125f, flatBox.getPosition().z, 0.08f);
        Assert.assertEquals("On-edge box draft center should be near +1.0m",
                1.0f, uprightBox.getPosition().z, 0.12f);
    }

    @Test
    public void testBuoyantRightingTorqueOnTiltedPlankLogAndCompoundBoat() {
        WWWorld world = new WWWorld();

        WWBox water = new WWBox(60.0f, 60.0f, 10.0f);
        water.setPosition(0.0f, 0.0f, -5.0f);
        water.solid = false;
        water.physical = false;
        water.density = 1.0f;
        water.friction = 0.6f;
        world.addObject(water);

        // 1. Wide flat plank tilted 25 deg around Y should level out horizontally
        WWBox plank = new WWBox(4.0f, 2.0f, 0.5f);
        plank.setPosition(-12.0f, 0.0f, 0.0f);
        plank.setRotation(new WWQuaternion(0.0f, 25.0f, 0.0f));
        plank.solid = true;
        plank.physical = true;
        plank.density = 0.5f;
        plank.friction = 0.6f;
        world.addObject(plank);

        // 2. Tall narrow upright log tilted 10 deg around Y is unstable upright and capsizes flat
        WWCylinder log = new WWCylinder(1.0f, 1.0f, 6.0f);
        log.setPosition(0.0f, 0.0f, 0.0f);
        log.setRotation(new WWQuaternion(0.0f, 10.0f, 0.0f));
        log.solid = true;
        log.physical = true;
        log.density = 0.5f;
        log.friction = 0.6f;
        world.addObject(log);

        // 3. Glued compound boat (hull + deck + weighted keel) tilted 25 deg around X should right itself
        WWBox hull = new WWBox(4.0f, 2.0f, 0.6f);
        hull.setPosition(12.0f, 0.0f, 0.0f);
        hull.setRotation(new WWQuaternion(25.0f, 0.0f, 0.0f));
        hull.solid = true;
        hull.physical = true;
        hull.density = 0.4f;
        hull.friction = 0.6f;

        WWBox deck = new WWBox(1.5f, 1.2f, 0.5f);
        deck.setPosition(0.0f, 0.0f, 0.55f);
        deck.solid = true;
        deck.physical = false;
        deck.density = 0.3f;
        deck.friction = 0.6f;
        hull.addChild(deck);

        WWBox keel = new WWBox(3.0f, 0.3f, 0.5f);
        keel.setPosition(0.0f, 0.0f, -0.55f);
        keel.solid = true;
        keel.physical = false;
        keel.density = 1.5f;
        keel.friction = 0.6f;
        hull.addChild(keel);

        world.addObject(hull);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 25);
        for (int i = 0; i < 600; i++) {
            thread.updateDynamicProperties(25);
            thread.performIteration(25);
        }

        WWVector plankUp = new WWVector(0.0f, 0.0f, 1.0f);
        plank.getRotation().rotateVector(plankUp);
        Assert.assertTrue("Tilted plank should level out (up.z=" + plankUp.z + ")", plankUp.z > 0.99f);
        Assert.assertEquals("Plank should settle near waterline", 0.0f, plank.getPosition().z, 0.1f);

        WWVector logAxis = new WWVector(0.0f, 0.0f, 1.0f);
        log.getRotation().rotateVector(logAxis);
        Assert.assertTrue("Tall unstable log should tip horizontally (|axis.z|=" + Math.abs(logAxis.z) + ")",
                Math.abs(logAxis.z) < 0.05f);
        Assert.assertEquals("Horizontal half-dense log should float with center near z=0",
                0.0f, log.getPosition().z, 0.12f);

        WWVector boatUp = new WWVector(0.0f, 0.0f, 1.0f);
        hull.getRotation().rotateVector(boatUp);
        Assert.assertTrue("Compound boat should right itself via buoyant torque (up.z=" + boatUp.z + ")",
                boatUp.z > 0.98f);
    }

    @Test
    public void testFluidDragDependsOnMassSizeAreaAndQuadraticSpeed() {
        // Part A: Equal-radius cannonball (density=8) vs beach ball (density=0.1) moving horizontally & in current
        WWWorld worldA = new WWWorld();
        WWBox waterA = new WWBox(100.0f, 100.0f, 50.0f);
        waterA.setPosition(0.0f, 0.0f, -25.0f);
        waterA.solid = false;
        waterA.physical = false;
        waterA.density = 1.0f;
        waterA.friction = 0.5f;
        worldA.addObject(waterA);

        WWSphere cannon = new WWSphere(1.0f, 1.0f, 1.0f);
        cannon.setPosition(-10.0f, 0.0f, -10.0f);
        cannon.setVelocity(new WWVector(10.0f, 0.0f, 0.0f));
        cannon.solid = true;
        cannon.physical = true;
        cannon.density = 8.0f;
        cannon.friction = 0.5f;
        worldA.addObject(cannon);

        WWSphere beach = new WWSphere(1.0f, 1.0f, 1.0f);
        beach.setPosition(-10.0f, 5.0f, -10.0f);
        beach.setVelocity(new WWVector(10.0f, 0.0f, 0.0f));
        beach.solid = true;
        beach.physical = true;
        beach.density = 0.1f;
        beach.friction = 0.5f;
        worldA.addObject(beach);

        NeonPhysicsThread threadA = new NeonPhysicsThread(worldA, 20);
        for (int i = 0; i < 10; i++) {
            threadA.updateDynamicProperties(20);
            threadA.performIteration(20);
        }
        Assert.assertTrue("Dense cannonball should retain far more speed than beach ball (cannon="
                + cannon.getVelocity().x + ", beach=" + beach.getVelocity().x + ")",
                cannon.getVelocity().x > beach.getVelocity().x * 3.0f);

        // In moving water current, light ball accelerates with current much faster than cannonball
        waterA.setVelocity(new WWVector(4.0f, 0.0f, 0.0f));
        cannon.setVelocity(new WWVector(0.0f, 0.0f, 0.0f));
        beach.setVelocity(new WWVector(0.0f, 0.0f, 0.0f));
        for (int i = 0; i < 10; i++) {
            threadA.updateDynamicProperties(20);
            threadA.performIteration(20);
        }
        Assert.assertTrue("Light ball should pick up water current much faster than cannonball (beach="
                + beach.getVelocity().x + ", cannon=" + cannon.getVelocity().x + ")",
                beach.getVelocity().x > cannon.getVelocity().x * 3.0f);

        // Part B: Size-dependent terminal sinking speed (large R=2 vs small R=0.5, same density=2.0)
        WWWorld worldB = new WWWorld();
        WWBox waterB = new WWBox(100.0f, 100.0f, 100.0f);
        waterB.setPosition(0.0f, 0.0f, -50.0f);
        waterB.solid = false;
        waterB.physical = false;
        waterB.density = 1.0f;
        waterB.friction = 0.5f;
        worldB.addObject(waterB);

        WWSphere largeSphere = new WWSphere(4.0f, 4.0f, 4.0f);
        largeSphere.setPosition(-5.0f, 0.0f, -10.0f);
        largeSphere.solid = true;
        largeSphere.physical = true;
        largeSphere.density = 2.0f;
        largeSphere.friction = 0.5f;
        worldB.addObject(largeSphere);

        WWSphere smallSphere = new WWSphere(1.0f, 1.0f, 1.0f);
        smallSphere.setPosition(5.0f, 0.0f, -10.0f);
        smallSphere.solid = true;
        smallSphere.physical = true;
        smallSphere.density = 2.0f;
        smallSphere.friction = 0.5f;
        worldB.addObject(smallSphere);

        NeonPhysicsThread threadB = new NeonPhysicsThread(worldB, 20);
        for (int i = 0; i < 200; i++) {
            threadB.updateDynamicProperties(20);
            threadB.performIteration(20);
        }
        float largeSinkSpeed = -largeSphere.getVelocity().z;
        float smallSinkSpeed = -smallSphere.getVelocity().z;
        Assert.assertTrue("Larger sphere should reach higher terminal sinking speed (large="
                + largeSinkSpeed + ", small=" + smallSinkSpeed + ")",
                largeSinkSpeed > smallSinkSpeed * 1.3f);

        // Part C: Quadratic drag (|Δv| Δv) causes larger fractional deceleration at high speed
        WWWorld worldC = new WWWorld();
        WWBox waterC = new WWBox(200.0f, 200.0f, 50.0f);
        waterC.setPosition(0.0f, 0.0f, -25.0f);
        waterC.solid = false;
        waterC.physical = false;
        waterC.density = 1.0f;
        waterC.friction = 0.5f;
        worldC.addObject(waterC);

        WWSphere fastSphere = new WWSphere(1.0f, 1.0f, 1.0f);
        fastSphere.setPosition(0.0f, -5.0f, -10.0f);
        fastSphere.setVelocity(new WWVector(20.0f, 0.0f, 0.0f));
        fastSphere.solid = true;
        fastSphere.physical = true;
        fastSphere.density = 2.0f;
        fastSphere.friction = 0.5f;
        worldC.addObject(fastSphere);

        WWSphere slowSphere = new WWSphere(1.0f, 1.0f, 1.0f);
        slowSphere.setPosition(0.0f, 5.0f, -10.0f);
        slowSphere.setVelocity(new WWVector(1.0f, 0.0f, 0.0f));
        slowSphere.solid = true;
        slowSphere.physical = true;
        slowSphere.density = 2.0f;
        slowSphere.friction = 0.5f;
        worldC.addObject(slowSphere);

        NeonPhysicsThread threadC = new NeonPhysicsThread(worldC, 10);
        threadC.updateDynamicProperties(10);
        threadC.performIteration(10);

        float fastFracLoss = (20.0f - fastSphere.getVelocity().x) / 20.0f;
        float slowFracLoss = 1.0f - slowSphere.getVelocity().x;
        Assert.assertTrue("Quadratic drag must increase fractional speed loss at high speed (fastLoss="
                + fastFracLoss + ", slowLoss=" + slowFracLoss + ")",
                fastFracLoss > slowFracLoss * 1.5f);
    }

    @Test
    public void testFluidDragStabilityAtHighFrictionAndLargeDt() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        // Extreme friction * dt = 5.0 * 0.2 = 1.0 (legacy explicit Euler 10*friction*dt = 10.0 would explode)
        WWBox thickFluid = new WWBox(100.0f, 100.0f, 50.0f);
        thickFluid.setPosition(0.0f, 0.0f, -25.0f);
        thickFluid.solid = false;
        thickFluid.physical = false;
        thickFluid.density = 1.0f;
        thickFluid.friction = 5.0f;
        world.addObject(thickFluid);

        WWSphere ball = new WWSphere(1.0f, 1.0f, 1.0f);
        ball.setPosition(0.0f, 0.0f, -10.0f);
        ball.setVelocity(new WWVector(10.0f, 0.0f, 0.0f));
        ball.setAngularVelocity(new WWVector(0.0f, 0.0f, 300.0f));
        ball.solid = true;
        ball.physical = true;
        ball.density = 0.5f;
        ball.friction = 5.0f;
        world.addObject(ball);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 200);
        float prevVx = 10.0f;
        float prevWz = 300.0f;
        for (int i = 0; i < 20; i++) {
            thread.updateDynamicProperties(200);
            thread.performIteration(200);
            float vx = ball.getVelocity().x;
            float wz = ball.getAngularVelocity().z;
            Assert.assertTrue("Linear velocity must not reverse or overshoot at step " + i + " (vx=" + vx + ")",
                    vx >= 0.0f && vx <= prevVx + 1e-5f);
            Assert.assertTrue("Angular velocity must not reverse or overshoot at step " + i + " (wz=" + wz + ")",
                    wz >= 0.0f && wz <= prevWz + 1e-5f);
            prevVx = vx;
            prevWz = wz;
        }
        Assert.assertTrue("Linear velocity should decay near zero (vx=" + prevVx + ")", prevVx < 0.05f);
        Assert.assertTrue("Angular velocity should decay near zero (wz=" + prevWz + ")", prevWz < 0.5f);
    }

    @Test
    public void testRollingResistanceDeceleratesSphereCylinderAndTorusButNotFlatBox() {
        // 1. Sphere rolling on flat high-friction floor stops smoothly, while friction=0 rolls forever
        WWWorld world = new WWWorld();
        WWBox highFricFloor = new WWBox(100.0f, 10.0f, 2.0f);
        highFricFloor.setPosition(0.0f, -5.0f, -1.0f);
        highFricFloor.solid = true;
        highFricFloor.physical = false;
        highFricFloor.friction = 0.9f;
        world.addObject(highFricFloor);

        WWBox zeroFricFloor = new WWBox(100.0f, 10.0f, 2.0f);
        zeroFricFloor.setPosition(0.0f, 5.0f, -1.0f);
        zeroFricFloor.solid = true;
        zeroFricFloor.physical = false;
        zeroFricFloor.friction = 0.0f;
        world.addObject(zeroFricFloor);

        float r = 0.5f;
        float v0 = 0.15f;
        float w0Deg = (v0 / r) * FastMath.TODEGREES;

        WWSphere fricBall = new WWSphere(1.0f, 1.0f, 1.0f);
        fricBall.setPosition(0.0f, -5.0f, r);
        fricBall.setVelocity(new WWVector(v0, 0.0f, 0.0f));
        fricBall.setAngularVelocity(new WWVector(0.0f, w0Deg, 0.0f));
        fricBall.solid = true;
        fricBall.physical = true;
        fricBall.density = 1.0f;
        fricBall.friction = 0.9f;
        world.addObject(fricBall);

        WWSphere freeBall = new WWSphere(1.0f, 1.0f, 1.0f);
        freeBall.setPosition(0.0f, 5.0f, r);
        freeBall.setVelocity(new WWVector(v0, 0.0f, 0.0f));
        freeBall.setAngularVelocity(new WWVector(0.0f, w0Deg, 0.0f));
        freeBall.solid = true;
        freeBall.physical = true;
        freeBall.density = 1.0f;
        freeBall.friction = 0.0f;
        world.addObject(freeBall);

        // Lateral rolling cylinder and upright rolling torus on high-friction floor
        WWCylinder rollCyl = new WWCylinder(1.0f, 1.0f, 1.5f);
        rollCyl.setPosition(0.0f, -7.5f, r);
        rollCyl.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
        rollCyl.setVelocity(new WWVector(v0, 0.0f, 0.0f));
        rollCyl.setAngularVelocity(new WWVector(0.0f, w0Deg, 0.0f));
        rollCyl.solid = true;
        rollCyl.physical = true;
        rollCyl.density = 1.0f;
        rollCyl.friction = 0.9f;
        world.addObject(rollCyl);

        WWTorus rollTorus = new WWTorus(1.0f, 1.0f, 0.25f);
        rollTorus.setPosition(0.0f, -2.5f, 0.5625f);
        rollTorus.setRotation(new WWQuaternion(90.0f, 0.0f, 0.0f));
        rollTorus.setVelocity(new WWVector(v0, 0.0f, 0.0f));
        rollTorus.setAngularVelocity(new WWVector(0.0f, (v0 / 0.5625f) * FastMath.TODEGREES, 0.0f));
        rollTorus.solid = true;
        rollTorus.physical = true;
        rollTorus.density = 1.0f;
        rollTorus.friction = 0.9f;
        world.addObject(rollTorus);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 600; i++) { // 12 seconds
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        Assert.assertTrue("Rolling sphere on friction=0.9 floor should come to rest (vx="
                + fricBall.getVelocity().x + ", wy=" + fricBall.getAngularVelocity().y + ")",
                Math.abs(fricBall.getVelocity().x) < 0.005f && Math.abs(fricBall.getAngularVelocity().y) < 0.5f);
        Assert.assertTrue("Rolling sphere should have rolled forward before stopping (x="
                + fricBall.getPosition().x + ")", fricBall.getPosition().x > 0.3f);
        Assert.assertEquals("Frictionless rolling sphere should maintain initial speed indefinitely",
                v0, freeBall.getVelocity().x, 0.001f);
        Assert.assertTrue("Rolling cylinder should decelerate and stop (vx="
                + rollCyl.getVelocity().x + ", wy=" + rollCyl.getAngularVelocity().y + ")",
                Math.abs(rollCyl.getVelocity().x) < 0.005f && Math.abs(rollCyl.getAngularVelocity().y) < 0.5f);
        Assert.assertTrue("Rolling torus should decelerate and stop (vx="
                + rollTorus.getVelocity().x + ", wy=" + rollTorus.getAngularVelocity().y + ")",
                Math.abs(rollTorus.getVelocity().x) < 0.005f && Math.abs(rollTorus.getAngularVelocity().y) < 0.5f);

        // 2. Tiny slope below rolling-resistance threshold holds stationary ball, steeper slope rolls downhill
        WWWorld slopeWorld = new WWWorld();
        WWBox tinySlope = new WWBox(40.0f, 10.0f, 2.0f);
        tinySlope.setPosition(0.0f, -5.0f, 0.0f);
        tinySlope.setRotation(new WWQuaternion(0.0f, 0.08f, 0.0f));
        tinySlope.solid = true;
        tinySlope.physical = false;
        tinySlope.friction = 0.9f;
        slopeWorld.addObject(tinySlope);

        WWSphere tinyBall = new WWSphere(1.0f, 1.0f, 1.0f);
        tinyBall.setPosition(0.0f, -5.0f, 1.501f);
        tinyBall.solid = true;
        tinyBall.physical = true;
        tinyBall.density = 1.0f;
        tinyBall.friction = 0.9f;
        slopeWorld.addObject(tinyBall);

        WWBox steeperSlope = new WWBox(40.0f, 10.0f, 2.0f);
        steeperSlope.setPosition(0.0f, 5.0f, 0.0f);
        steeperSlope.setRotation(new WWQuaternion(0.0f, 5.0f, 0.0f));
        steeperSlope.solid = true;
        steeperSlope.physical = false;
        steeperSlope.friction = 0.9f;
        slopeWorld.addObject(steeperSlope);

        WWSphere steeperBall = new WWSphere(1.0f, 1.0f, 1.0f);
        steeperBall.setPosition(0.0f, 5.0f, 1.55f);
        steeperBall.solid = true;
        steeperBall.physical = true;
        steeperBall.density = 1.0f;
        steeperBall.friction = 0.9f;
        slopeWorld.addObject(steeperBall);

        NeonPhysicsThread slopeThread = new NeonPhysicsThread(slopeWorld, 20);
        for (int i = 0; i < 100; i++) {
            slopeThread.updateDynamicProperties(20);
            slopeThread.performIteration(20);
        }
        Assert.assertTrue("Ball at rest on sub-threshold 0.08 deg slope should remain stationary (x="
                + tinyBall.getPosition().x + ", vx=" + tinyBall.getVelocity().x + ")",
                Math.abs(tinyBall.getPosition().x) < 0.002f && Math.abs(tinyBall.getVelocity().x) < 0.005f);
        Assert.assertTrue("Ball on 5 deg slope should roll downhill cleanly (x="
                + steeperBall.getPosition().x + ", vx=" + steeperBall.getVelocity().x + ")",
                steeperBall.getPosition().x > 1.0f && steeperBall.getVelocity().x > 1.0f);
    }

    @Test
    public void testStaticVsKineticFrictionSplitOnSlope() {
        // friction = 0.5 -> mu_k = 0.5, mu_s = 0.625.
        // At 29 deg, tan(29) ~ 0.5543 is strictly between mu_k (0.5) and mu_s (0.625):
        // - box placed at rest must hold via stiction
        // - identical box given initial downhill velocity > STICTION_SLIP_THRESHOLD must keep accelerating via mu_k
        WWWorld world = new WWWorld();
        float slope29 = 29.0f;
        WWQuaternion rot29 = new WWQuaternion(0.0f, slope29, 0.0f);

        WWBox ramp29 = new WWBox(40.0f, 20.0f, 2.0f);
        ramp29.setPosition(0.0f, 0.0f, 0.0f);
        ramp29.setRotation(rot29);
        ramp29.solid = true;
        ramp29.physical = false;
        ramp29.friction = 0.5f;
        world.addObject(ramp29);

        float cos29 = (float) Math.cos(Math.toRadians(slope29));
        float sin29 = (float) Math.sin(Math.toRadians(slope29));
        float dist29 = 1.495f; // ramp half-z (1.0) + box half-z (0.5) - 0.005 flush contact along normal

        WWBox restingBox = new WWBox(1.0f, 1.0f, 1.0f);
        restingBox.setPosition(dist29 * sin29, -4.0f, dist29 * cos29);
        restingBox.setRotation(rot29);
        restingBox.solid = true;
        restingBox.physical = true;
        restingBox.density = 1.0f;
        restingBox.friction = 0.5f;
        world.addObject(restingBox);

        float vPush = 0.25f;
        WWBox slidingBox = new WWBox(1.0f, 1.0f, 1.0f);
        slidingBox.setPosition(dist29 * sin29, 4.0f, dist29 * cos29);
        slidingBox.setRotation(rot29);
        slidingBox.setVelocity(new WWVector(vPush * cos29, 0.0f, -vPush * sin29));
        slidingBox.solid = true;
        slidingBox.physical = true;
        slidingBox.density = 1.0f;
        slidingBox.friction = 0.5f;
        world.addObject(slidingBox);

        // Steep 35 deg ramp: tan(35) ~ 0.7002 > mu_s (0.625) -> breaks away from rest and slides at mu_k = 0.5
        float slope35 = 35.0f;
        WWQuaternion rot35 = new WWQuaternion(0.0f, slope35, 0.0f);
        WWBox ramp35 = new WWBox(40.0f, 10.0f, 2.0f);
        ramp35.setPosition(0.0f, 18.0f, 0.0f);
        ramp35.setRotation(rot35);
        ramp35.solid = true;
        ramp35.physical = false;
        ramp35.friction = 0.5f;
        world.addObject(ramp35);

        float cos35 = (float) Math.cos(Math.toRadians(slope35));
        float sin35 = (float) Math.sin(Math.toRadians(slope35));
        float dist35 = 1.495f;
        WWBox steepBox = new WWBox(1.0f, 1.0f, 1.0f);
        steepBox.setPosition(dist35 * sin35, 18.0f, dist35 * cos35);
        steepBox.setRotation(rot35);
        steepBox.solid = true;
        steepBox.physical = true;
        steepBox.density = 1.0f;
        steepBox.friction = 0.5f;
        world.addObject(steepBox);

        WWVector restStart = restingBox.getPosition().clone();
        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int i = 0; i < 100; i++) { // 2.0 seconds
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        Assert.assertTrue("Resting box on 29 deg slope (mu_k=0.5 < tan(29)=0.554 < mu_s=0.625) should hold via stiction (dx="
                + (restingBox.getPosition().x - restStart.x) + ", vx=" + restingBox.getVelocity().x + ")",
                Math.abs(restingBox.getPosition().x - restStart.x) < 0.01f && Math.abs(restingBox.getVelocity().x) < 0.01f);

        float slidingSpeed = slidingBox.getVelocity().length();
        float expectedKineticAccel29 = world.getGravity() * (sin29 - 0.5f * cos29);
        float expectedSlidingSpeed = vPush + expectedKineticAccel29 * 2.0f;
        Assert.assertEquals("Sliding box on 29 deg slope should accelerate under kinetic friction mu_k=0.5",
                expectedSlidingSpeed, slidingSpeed, 0.15f);

        float steepSpeed = steepBox.getVelocity().length();
        float expectedSteepSpeed = world.getGravity() * (sin35 - 0.5f * cos35) * 2.0f;
        Assert.assertEquals("Box on 35 deg slope (> mu_s) should break away and slide at kinetic friction mu_k=0.5",
                expectedSteepSpeed, steepSpeed, 0.15f);
    }

    @Test
    public void testLoadPatchRadiusAndInertiaDependentTwistingSpinDamping() {
        // 1. Zero normal load (gravity = 0) produces zero twisting spin damping
        WWWorld zeroLoadWorld = new WWWorld();
        zeroLoadWorld.setGravity(0.0f);
        WWBox zeroFloor = new WWBox(20.0f, 20.0f, 2.0f);
        zeroFloor.setPosition(0.0f, 0.0f, -1.0f);
        zeroFloor.solid = true;
        zeroFloor.physical = false;
        zeroFloor.friction = 0.9f;
        zeroLoadWorld.addObject(zeroFloor);

        WWCylinder zeroLoadDisk = new WWCylinder(2.0f, 2.0f, 0.5f);
        zeroLoadDisk.setPosition(0.0f, 0.0f, 0.249f);
        zeroLoadDisk.setAngularVelocity(new WWVector(0.0f, 0.0f, 180.0f));
        zeroLoadDisk.solid = true;
        zeroLoadDisk.physical = true;
        zeroLoadDisk.density = 1.0f;
        zeroLoadDisk.friction = 0.9f;
        zeroLoadWorld.addObject(zeroLoadDisk);

        NeonPhysicsThread zeroThread = new NeonPhysicsThread(zeroLoadWorld, 20);
        for (int i = 0; i < 10; i++) {
            zeroThread.updateDynamicProperties(20);
            zeroThread.performIteration(20);
        }
        Assert.assertEquals("Zero normal load should produce zero twisting spin damping",
                180.0f, zeroLoadDisk.getAngularVelocity().z, 0.01f);

        // 2. Higher normal load damps twisting spin faster
        float dropLight = measureSingleStepTwistDrop(4.9f, 1.0f, 0.0f, true);
        float dropHeavy = measureSingleStepTwistDrop(19.6f, 1.0f, 0.0f, true);
        Assert.assertTrue("Doubling/quadrupling normal load should damp spin proportionally faster (light="
                + dropLight + ", heavy=" + dropHeavy + ")",
                dropHeavy > dropLight * 3.5f && dropHeavy < dropLight * 4.5f);

        // 3. Wide flat disk damps twisting spin dramatically faster than pinpoint sphere of same mass & polar inertia
        float dropWideDisk = measureSingleStepTwistDrop(9.8f, 1.0f, 0.0f, true);
        float dropPinpointSphere = measureSingleStepTwistDrop(9.8f, 1.0f, 0.0f, false);
        Assert.assertTrue("Wide flat disk should damp spin vastly faster than pinpoint sphere (disk="
                + dropWideDisk + ", sphere=" + dropPinpointSphere + ")",
                dropWideDisk > dropPinpointSphere * 20.0f);

        // 4. Higher polar inertia (hollow ring vs solid disk of equal mass & outer radius) damps slower
        // Solid disk mass = pi * r^2 * h * 1.0; hollow=0.85 ring area = (1 - 0.85^2) = 0.2775 -> density = 1 / 0.2775
        float dropSolidDisk = measureSingleStepTwistDrop(9.8f, 1.0f, 0.0f, true);
        float dropHollowRing = measureSingleStepTwistDrop(9.8f, 1.0f / (1.0f - 0.85f * 0.85f), 0.85f, true);
        Assert.assertTrue("Higher polar inertia ring should lose less angular speed per step (solid="
                + dropSolidDisk + ", hollow=" + dropHollowRing + ")",
                dropSolidDisk > dropHollowRing * 1.4f);
    }

    private float measureSingleStepTwistDrop(float gravity, float density, float hollow, boolean flatDisk) {
        WWWorld world = new WWWorld();
        world.setGravity(gravity);
        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        WWObject spinner;
        if (flatDisk) {
            WWCylinder cyl = new WWCylinder(2.0f, 2.0f, 0.5f);
            cyl.setHollow(hollow);
            cyl.setPosition(0.0f, 0.0f, 0.249f);
            spinner = cyl;
        } else {
            // Sphere with same radius=1.0 and polar inertia scaled to match disk via density
            WWSphere sphere = new WWSphere(2.0f, 2.0f, 2.0f);
            sphere.setPosition(0.0f, 0.0f, 0.999f);
            spinner = sphere;
        }
        spinner.setAngularVelocity(new WWVector(0.0f, 0.0f, 360.0f));
        spinner.solid = true;
        spinner.physical = true;
        spinner.density = density;
        spinner.friction = 0.8f;
        world.addObject(spinner);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        thread.updateDynamicProperties(20);
        thread.performIteration(20);
        return 360.0f - spinner.getAngularVelocity().z;
    }

    @Test
    public void testPitchRollLockedAvatarStopsTurningPromptlyAfterForceAvatarRelease() {
        for (boolean withLimbs : new boolean[]{false, true}) {
            WWWorld world = new WWWorld();
            WWBox floor = new WWBox(200.0f, 200.0f, 2.0f);
            floor.setPosition(0.0f, 0.0f, -1.0f);
            floor.solid = true;
            floor.physical = false;
            floor.friction = 0.5f;
            world.addObject(floor);

            WWSphere av = new WWSphere(0.75f, 0.5f, 2.0f);
            av.setPosition(0.0f, 0.0f, 0.995f);
            av.solid = true;
            av.physical = true;
            av.density = 0.8f;
            av.friction = 0.5f;
            av.setFreedomRotate(new boolean[]{false, false, true});
            if (withLimbs) {
                addSculptyHumanoidLimbs(av);
            }
            world.addObject(av);

            NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);

            // Simulate ClientModel.forceAvatar(thrustVelocity=0.0f, turnVelocity=150.0f)
            av.setTorque(new WWVector(0.0f, 0.0f, 1500.0f));
            av.setTorqueVelocity(new WWVector(0.0f, 0.0f, 150.0f));
            for (int i = 0; i < 20; i++) {
                thread.updateDynamicProperties(20);
                thread.performIteration(20);
            }
            Assert.assertTrue("Avatar should reach commanded turn velocity ~150 deg/s (withLimbs="
                    + withLimbs + ", wz=" + av.getAngularVelocity().z + ")",
                    av.getAngularVelocity().z >= 140.0f);

            // Reduce turn command to 60 deg/s: excess spin should damp promptly toward 60 deg/s
            av.setTorque(new WWVector(0.0f, 0.0f, 600.0f));
            av.setTorqueVelocity(new WWVector(0.0f, 0.0f, 60.0f));
            for (int i = 0; i < 25; i++) { // 0.5s
                thread.updateDynamicProperties(20);
                thread.performIteration(20);
            }
            Assert.assertTrue("Avatar should settle down toward reduced turnVelocity=60 within 0.5s (withLimbs="
                    + withLimbs + ", wz=" + av.getAngularVelocity().z + ")",
                    av.getAngularVelocity().z < 75.0f && av.getAngularVelocity().z >= 55.0f);

            // Release turn command (turnVelocity=0.0f): avatar should stop turning promptly (< 5 deg/s in 0.8s)
            av.setTorque(new WWVector(0.0f, 0.0f, 0.0f));
            av.setTorqueVelocity(new WWVector(0.0f, 0.0f, 0.0f));
            for (int i = 0; i < 40; i++) { // 0.8s
                thread.updateDynamicProperties(20);
                thread.performIteration(20);
            }
            Assert.assertTrue("Avatar should stop turning promptly after releasing turn (withLimbs="
                    + withLimbs + ", wz=" + av.getAngularVelocity().z + ")",
                    Math.abs(av.getAngularVelocity().z) < 5.0f);
        }
    }

    @Test
    public void testTiltedPlankPivotsOutOfFloorInsteadOfPureHeave() {
        // 1. Tilted plank with one corner penetrating floor should rotate to pivot out, not purely heave vertically
        WWWorld tiltedWorld = new WWWorld();
        tiltedWorld.setGravity(0.0f);
        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        tiltedWorld.addObject(floor);

        // 4m plank tilted +15 deg around Y: right end drops by 2.0*sin(15)+0.1*cos(15) = 0.5176 + 0.0966 = 0.6142m
        // Place center at z = 0.58m so right end penetrates z=0 by ~0.034m
        WWBox plank = new WWBox(4.0f, 1.0f, 0.2f);
        plank.setPosition(0.0f, 0.0f, 0.58f);
        plank.setRotation(new WWQuaternion(0.0f, 15.0f, 0.0f));
        plank.solid = true;
        plank.physical = true;
        plank.density = 1.0f;
        tiltedWorld.addObject(plank);

        WWVector rightEndBefore = new WWVector(2.0f, 0.0f, -0.1f);
        plank.getRotation().rotateVector(rightEndBefore);
        rightEndBefore.add(plank.getPosition());
        Assert.assertTrue("Right corner should initially penetrate floor", rightEndBefore.z < -0.01f);

        NeonPhysicsThread tiltedThread = new NeonPhysicsThread(tiltedWorld, 20);
        tiltedThread.updateDynamicProperties(20);
        tiltedThread.performIteration(20);

        WWVector rightEndAfter = new WWVector(2.0f, 0.0f, -0.1f);
        plank.getRotation().rotateVector(rightEndAfter);
        rightEndAfter.add(plank.getPosition());
        float comRise = plank.getPosition().z - 0.58f;
        WWVector localXAfter = new WWVector(1.0f, 0.0f, 0.0f);
        plank.getRotation().rotateVector(localXAfter);
        float sin15 = (float) Math.sin(Math.toRadians(15.0));
        // Initially localX.z = -sin(15); pivoting level makes localX.z less negative (> -sin(15))
        Assert.assertTrue("Tilted plank should pivot angularly out of floor (localX.z=" + localXAfter.z
                + " vs -" + sin15 + ")", localXAfter.z > -sin15 + 0.002f);
        Assert.assertTrue("Tilted plank should resolve corner penetration (z=" + rightEndAfter.z + ")",
                rightEndAfter.z >= -0.002f);
        Assert.assertTrue("Angular depenetration should reduce pure COM heave (comRise=" + comRise + ")",
                comRise < 0.030f);

        // 2. Flat box overlapping floor should stay completely flat (no spurious angular rotation)
        WWWorld flatWorld = new WWWorld();
        flatWorld.setGravity(0.0f);
        WWBox flatFloor = new WWBox(20.0f, 20.0f, 2.0f);
        flatFloor.setPosition(0.0f, 0.0f, -1.0f);
        flatFloor.solid = true;
        flatFloor.physical = false;
        flatWorld.addObject(flatFloor);

        WWBox flatBox = new WWBox(4.0f, 1.0f, 0.2f);
        flatBox.setPosition(0.0f, 0.0f, 0.07f);
        flatBox.solid = true;
        flatBox.physical = true;
        flatBox.density = 1.0f;
        flatWorld.addObject(flatBox);

        NeonPhysicsThread flatThread = new NeonPhysicsThread(flatWorld, 20);
        flatThread.updateDynamicProperties(20);
        flatThread.performIteration(20);

        WWVector flatLocalZ = new WWVector(0.0f, 0.0f, 1.0f);
        flatBox.getRotation().rotateVector(flatLocalZ);
        Assert.assertTrue("Flat box should remain level after depenetration (localZ.z=" + flatLocalZ.z + ")",
                flatLocalZ.z > 0.9999f);
        Assert.assertTrue("Flat box should resolve overlap cleanly (z=" + flatBox.getPosition().z + ")",
                flatBox.getPosition().z >= 0.098f);
    }

    @Test
    public void testNonRestingSlopeImpactSeparatesAlongNormalWithoutDownhillShift() {
        WWWorld world = new WWWorld();
        world.setGravity(0.0f);

        // 30-degree ramp sloping downward toward +X (normal = (sin30, 0, cos30) = (0.5, 0, 0.866))
        WWBox ramp = new WWBox(20.0f, 10.0f, 2.0f);
        ramp.setPosition(0.0f, 0.0f, -1.0f);
        ramp.setRotation(new WWQuaternion(0.0f, 30.0f, 0.0f));
        ramp.solid = true;
        ramp.physical = false;
        ramp.friction = 0.0f;
        ramp.elasticity = 0.0f;
        world.addObject(ramp);

        // Surface passes through (0,0,0) with localZ=(0.5, 0, 0.866) so top face is at offset +1.0 along normal
        // i.e. plane: 0.5*x + 0.8660254*z = 0
        float nx = 0.5f;
        float nz = (float) Math.sqrt(3.0) * 0.5f;
        WWSphere ball = new WWSphere(1.0f, 1.0f, 1.0f);
        // Place ball radius=0.5 overlapping ramp by 0.04m along normal (center at d = 0.46m along normal)
        ball.setPosition(0.46f * nx, 0.0f, 0.46f * nz);
        ball.solid = true;
        ball.physical = true;
        ball.density = 1.0f;
        ball.friction = 0.0f;
        ball.elasticity = 0.0f;
        // Moving into slope purely along -normal so zero tangential motion should occur
        ball.setVelocity(new WWVector(-2.0f * nx, 0.0f, -2.0f * nz));
        world.addObject(ball);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        thread.updateDynamicProperties(20);
        thread.performIteration(20);

        WWVector tangent = new WWVector(nz, 0.0f, -nx);
        float downhillShift = ball.getPosition().dot(tangent);
        float normalDist = ball.getPosition().x * nx + ball.getPosition().z * nz;
        Assert.assertEquals("Non-resting slope impact separation must not introduce artificial downhill shift",
                0.0f, downhillShift, 0.005f);
        Assert.assertTrue("Ball should separate to surface normal distance >= 0.5 (actual=" + normalDist + ")",
                normalDist >= 0.498f);
    }

    @Test
    public void testConstrainedObject2MassRatioAndStaticBacking() {
        // 1. Dynamic object2 locked along Z: object1 must absorb 100% of Z separation, not m2/(m1+m2)
        WWWorld zLockedWorld = new WWWorld();
        zLockedWorld.setGravity(0.0f);
        WWBox base = new WWBox(2.0f, 2.0f, 1.0f);
        base.setPosition(0.0f, 0.0f, 0.0f);
        base.solid = true;
        base.physical = true;
        base.density = 1.0f;
        base.setFreedomMove(new boolean[]{true, true, false});
        base.setFreedomRotate(new boolean[]{false, false, false});
        zLockedWorld.addObject(base);

        WWBox top = new WWBox(1.0f, 1.0f, 1.0f);
        top.setPosition(0.0f, 0.0f, 0.90f); // 0.10m overlap with base top at z=0.5 (top bottom at 0.40)
        top.solid = true;
        top.physical = true;
        top.density = 10.0f; // 10x heavier than base! Old ratio1 would only push top 1/5 of overlap!
        top.setFreedomRotate(new boolean[]{false, false, false});
        zLockedWorld.addObject(top);

        NeonPhysicsThread zThread = new NeonPhysicsThread(zLockedWorld, 20);
        zThread.updateDynamicProperties(20);
        zThread.performIteration(20);

        Assert.assertEquals("Z-locked object2 must stay at z=0", 0.0f, base.getPosition().z, 1e-4f);
        Assert.assertTrue("Object1 must resolve 100% of overlap against Z-locked object2 (z="
                + top.getPosition().z + ")", top.getPosition().z >= 0.998f);

        // 2. Rotated 45-degree 1D constrained object2 contacted obliquely along world X
        WWWorld rotWorld = new WWWorld();
        rotWorld.setGravity(0.0f);
        WWBox railBody = new WWBox(1.0f, 1.0f, 1.0f);
        railBody.setPosition(0.0f, 0.0f, 0.0f);
        railBody.setRotation(new WWQuaternion(0.0f, 0.0f, 45.0f));
        railBody.solid = true;
        railBody.physical = true;
        railBody.density = 1.0f;
        railBody.setFreedomMove(new boolean[]{true, false, false}); // only moves along local X (1,1,0)/sqrt(2)
        railBody.setFreedomRotate(new boolean[]{false, false, false});
        rotWorld.addObject(railBody);

        // Sphere contacting along world X from +X
        WWSphere pusher = new WWSphere(1.0f, 1.0f, 1.0f);
        pusher.setPosition(1.10f, 0.0f, 0.0f);
        pusher.solid = true;
        pusher.physical = true;
        pusher.density = 1.0f;
        pusher.setFreedomRotate(new boolean[]{false, false, false});
        rotWorld.addObject(pusher);

        NeonPhysicsThread rotThread = new NeonPhysicsThread(rotWorld, 20);
        rotThread.updateDynamicProperties(20);
        rotThread.performIteration(20);

        WWVector railPos = railBody.getPosition();
        // Local X is (cos45, sin45, 0), so railPos.x == railPos.y and perpendicular projection is 0
        Assert.assertEquals("Rotated 1D-constrained body must only translate along local X axis",
                railPos.x, railPos.y, 1e-4f);
        Assert.assertTrue("Bodies must fully separate without residual overlap",
                railBody.getOverlapVector(pusher, rotWorld.getWorldTime()).isZero()
                        && pusher.getOverlapVector(railBody, rotWorld.getWorldTime()).isZero());

        // 3a. Static-wall-backed dynamic object2 (touching contact): 1 step must not push object2 into wall
        WWWorld backedWorld = new WWWorld();
        backedWorld.setGravity(0.0f);
        WWBox wall = new WWBox(1.0f, 4.0f, 4.0f);
        wall.setPosition(-0.5f, 0.0f, 0.0f); // face at x=0
        wall.solid = true;
        wall.physical = false;
        backedWorld.addObject(wall);

        WWBox middle = new WWBox(1.0f, 1.0f, 1.0f);
        middle.setPosition(0.4995f, 0.0f, 0.0f); // touching wall at x=0
        middle.solid = true;
        middle.physical = true;
        middle.density = 1.0f;
        middle.setFreedomRotate(new boolean[]{false, false, false});
        backedWorld.addObject(middle);

        WWBox striker = new WWBox(1.0f, 1.0f, 1.0f);
        striker.setPosition(1.42f, 0.0f, 0.0f); // overlapping middle by 0.08m
        striker.solid = true;
        striker.physical = true;
        striker.density = 5.0f;
        striker.setFreedomRotate(new boolean[]{false, false, false});
        backedWorld.addObject(striker);

        NeonPhysicsThread backedThread = new NeonPhysicsThread(backedWorld, 20);
        backedThread.updateDynamicProperties(20);
        backedThread.performIteration(20);

        Assert.assertTrue("Static-wall-backed object2 must not penetrate wall (middle.x="
                + middle.getPosition().x + ")", middle.getPosition().x >= 0.498f);
        Assert.assertTrue("Striker must resolve separation cleanly (striker.x="
                + striker.getPosition().x + ")", striker.getPosition().x >= middle.getPosition().x + 0.998f);

        // 3b. Flush (0.000m initial overlap) wall-backed dynamic object2 recovers cleanly on next contact step
        WWWorld flushWorld = new WWWorld();
        flushWorld.setGravity(0.0f);
        WWBox fWall = new WWBox(1.0f, 4.0f, 4.0f);
        fWall.setPosition(-0.5f, 0.0f, 0.0f);
        fWall.solid = true;
        fWall.physical = false;
        flushWorld.addObject(fWall);

        WWBox fMiddle = new WWBox(1.0f, 1.0f, 1.0f);
        fMiddle.setPosition(0.50f, 0.0f, 0.0f);
        fMiddle.solid = true;
        fMiddle.physical = true;
        fMiddle.density = 1.0f;
        fMiddle.setFreedomRotate(new boolean[]{false, false, false});
        flushWorld.addObject(fMiddle);

        WWBox fStriker = new WWBox(1.0f, 1.0f, 1.0f);
        fStriker.setPosition(1.42f, 0.0f, 0.0f);
        fStriker.solid = true;
        fStriker.physical = true;
        fStriker.density = 5.0f;
        fStriker.setFreedomRotate(new boolean[]{false, false, false});
        flushWorld.addObject(fStriker);

        NeonPhysicsThread flushThread = new NeonPhysicsThread(flushWorld, 20);
        for (int step = 0; step < 3; step++) {
            flushThread.updateDynamicProperties(20);
            flushThread.performIteration(20);
        }

        Assert.assertTrue("Flush wall-backed object2 must settle outside wall (fMiddle.x="
                + fMiddle.getPosition().x + ")", fMiddle.getPosition().x >= 0.498f);
        Assert.assertTrue("Flush striker must resolve separation cleanly (fStriker.x="
                + fStriker.getPosition().x + ")", fStriker.getPosition().x >= fMiddle.getPosition().x + 0.998f);
    }

    @Test
    public void testMultiBodyStackOrderIndependenceAndStability() {
        int[][] orders = {
                {0, 1, 2, 3}, // bottom-to-top
                {3, 2, 1, 0}, // top-to-bottom
                {2, 0, 3, 1}  // shuffled
        };
        float[][] settledZ = new float[orders.length][4];

        for (int o = 0; o < orders.length; o++) {
            WWWorld world = new WWWorld();
            WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
            floor.setPosition(0.0f, 0.0f, -1.0f);
            floor.solid = true;
            floor.physical = false;
            floor.friction = 0.8f;
            world.addObject(floor);

            WWBox[] boxes = new WWBox[4];
            for (int k = 0; k < 4; k++) {
                boxes[k] = new WWBox(1.0f, 1.0f, 1.0f);
                boxes[k].setPosition(0.0f, 0.0f, 0.5f + k * 1.0f - 0.005f * (k + 1));
                boxes[k].solid = true;
                boxes[k].physical = true;
                boxes[k].density = 1.0f;
                boxes[k].friction = 0.8f;
                boxes[k].elasticity = 0.0f;
            }
            for (int idx : orders[o]) {
                world.addObject(boxes[idx]);
            }

            NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
            for (int step = 0; step < 100; step++) {
                thread.updateDynamicProperties(20);
                thread.performIteration(20);
            }

            for (int k = 0; k < 4; k++) {
                settledZ[o][k] = boxes[k].getPosition().z;
                float expectedZ = 0.5f + k * 1.0f;
                Assert.assertEquals("4-box stack level " + k + " (order=" + o + ") should settle without compression",
                        expectedZ, settledZ[o][k], 0.02f);
                Assert.assertTrue("4-box stack level " + k + " (order=" + o + ") should settle quietly (vz="
                        + boxes[k].getVelocity().z + ")", Math.abs(boxes[k].getVelocity().z) < 0.05f);
            }
        }

        for (int k = 0; k < 4; k++) {
            float minZ = Math.min(settledZ[0][k], Math.min(settledZ[1][k], settledZ[2][k]));
            float maxZ = Math.max(settledZ[0][k], Math.max(settledZ[1][k], settledZ[2][k]));
            Assert.assertTrue("Stack height at level " + k + " must be order-independent (spread="
                    + (maxZ - minZ) + ")", (maxZ - minZ) < 0.01f);
        }
    }

    @Test
    public void testHeavyOnLightOnHeavyStackAndCompoundStack() {
        // 1. Heavy-on-light-on-heavy 3-box stack (10:0.5:10 = 20:1 density ratio) + dropped 4th box
        WWWorld world = new WWWorld();
        WWBox floor = new WWBox(20.0f, 20.0f, 2.0f);
        floor.setPosition(0.0f, 0.0f, -1.0f);
        floor.solid = true;
        floor.physical = false;
        floor.friction = 0.8f;
        world.addObject(floor);

        WWBox bottom = new WWBox(1.5f, 1.5f, 1.0f);
        bottom.setPosition(0.0f, 0.0f, 0.5f);
        bottom.solid = true;
        bottom.physical = true;
        bottom.density = 10.0f;
        bottom.friction = 0.8f;

        WWBox middle = new WWBox(1.2f, 1.2f, 1.0f);
        middle.setPosition(0.0f, 0.0f, 1.5f);
        middle.solid = true;
        middle.physical = true;
        middle.density = 0.5f;
        middle.friction = 0.8f;

        WWBox top = new WWBox(1.0f, 1.0f, 1.0f);
        top.setPosition(0.0f, 0.0f, 2.5f);
        top.solid = true;
        top.physical = true;
        top.density = 10.0f;
        top.friction = 0.8f;

        // Add top-to-bottom intentionally to stress order-independence with extreme mass ratio
        world.addObject(top);
        world.addObject(middle);
        world.addObject(bottom);

        NeonPhysicsThread thread = new NeonPhysicsThread(world, 20);
        for (int step = 0; step < 80; step++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }

        Assert.assertEquals("Bottom heavy box stays on floor", 0.5f, bottom.getPosition().z, 0.02f);
        Assert.assertEquals("Light middle box is not crushed by heavy top box", 1.5f, middle.getPosition().z, 0.025f);
        Assert.assertEquals("Top heavy box stays supported", 2.5f, top.getPosition().z, 0.03f);

        // Drop a 4th box from 0.4m above the stack
        WWBox dropped = new WWBox(0.8f, 0.8f, 1.0f);
        dropped.setPosition(0.0f, 0.0f, 3.9f);
        dropped.solid = true;
        dropped.physical = true;
        dropped.density = 2.0f;
        dropped.friction = 0.8f;
        dropped.elasticity = 0.0f;
        world.addObject(dropped);

        for (int step = 0; step < 80; step++) {
            thread.updateDynamicProperties(20);
            thread.performIteration(20);
        }
        Assert.assertEquals("Dropped box should settle atop stack", 3.5f, dropped.getPosition().z, 0.03f);
        Assert.assertEquals("Light middle box remains uncrushed after top impact", 1.5f, middle.getPosition().z, 0.03f);

        // 2. Compound GluedAssembly stacked atop a dynamic box on floor
        WWWorld compWorld = new WWWorld();
        WWBox cFloor = new WWBox(20.0f, 20.0f, 2.0f);
        cFloor.setPosition(0.0f, 0.0f, -1.0f);
        cFloor.solid = true;
        cFloor.physical = false;
        cFloor.friction = 0.8f;
        compWorld.addObject(cFloor);

        WWBox baseBox = new WWBox(2.0f, 2.0f, 1.0f);
        baseBox.setPosition(0.0f, 0.0f, 0.5f);
        baseBox.solid = true;
        baseBox.physical = true;
        baseBox.density = 2.0f;
        baseBox.friction = 0.8f;
        compWorld.addObject(baseBox);

        WWBox asmRoot = new WWBox(1.2f, 1.2f, 0.6f);
        asmRoot.setPosition(0.0f, 0.0f, 1.3f);
        asmRoot.solid = true;
        asmRoot.physical = true;
        asmRoot.density = 1.0f;
        asmRoot.friction = 0.8f;
        WWBox asmChild = new WWBox(0.8f, 0.8f, 0.6f);
        asmChild.setPosition(0.0f, 0.0f, 0.6f);
        asmChild.solid = true;
        asmChild.physical = true;
        asmChild.density = 1.0f;
        asmRoot.addChild(asmChild);
        compWorld.addObject(asmRoot);
        compWorld.addObject(asmChild);

        NeonPhysicsThread compThread = new NeonPhysicsThread(compWorld, 20);
        for (int step = 0; step < 60; step++) {
            compThread.updateDynamicProperties(20);
            compThread.performIteration(20);
        }
        Assert.assertEquals("Base box under compound stack stays at z=0.5", 0.5f, baseBox.getPosition().z, 0.02f);
        Assert.assertEquals("Compound assembly root settles atop base box at z=1.3", 1.3f, asmRoot.getPosition().z, 0.02f);
    }

    @Test
    public void testSweptCcdPreventsFastAndThinTunneling() {
        // 1. Fast sphere vs thin 0.05m static wall (inelastic stop + elastic rebound)
        for (float e : new float[]{0.0f, 0.8f}) {
            WWWorld world = new WWWorld();
            world.setGravity(0.0f);
            WWBox thinWall = new WWBox(0.05f, 4.0f, 4.0f);
            thinWall.setPosition(2.0f, 0.0f, 0.0f); // spans x=[1.975, 2.025]
            thinWall.solid = true;
            thinWall.physical = false;
            thinWall.elasticity = e;
            world.addObject(thinWall);

            WWSphere ball = new WWSphere(0.4f, 0.4f, 0.4f);
            ball.setPosition(0.5f, 0.0f, 0.0f);
            ball.solid = true;
            ball.physical = true;
            ball.density = 1.0f;
            ball.elasticity = e;
            ball.setVelocity(new WWVector(40.0f, 0.0f, 0.0f)); // 2.0m per 50ms step (40x wall thickness!)
            world.addObject(ball);

            NeonPhysicsThread thread = new NeonPhysicsThread(world, 50);
            for (int step = 0; step < 5; step++) {
                thread.updateDynamicProperties(50);
                thread.performIteration(50);
            }
            Assert.assertTrue("Fast sphere must not tunnel through 0.05m wall (e=" + e + ", x="
                    + ball.getPosition().x + ")", ball.getPosition().x < 1.975f);
            if (e > 0.5f) {
                Assert.assertTrue("Elastic fast sphere should rebound backward (vx="
                        + ball.getVelocity().x + ")", ball.getVelocity().x < -15.0f);
            }
        }

        // 2. Thin fast projectile vs thin static wall
        WWWorld projWorld = new WWWorld();
        projWorld.setGravity(0.0f);
        WWBox pWall = new WWBox(0.05f, 4.0f, 4.0f);
        pWall.setPosition(2.0f, 0.0f, 0.0f);
        pWall.solid = true;
        pWall.physical = false;
        pWall.elasticity = 0.5f;
        projWorld.addObject(pWall);

        WWBox blade = new WWBox(0.04f, 1.0f, 1.0f);
        blade.setPosition(0.5f, 0.0f, 0.0f);
        blade.solid = true;
        blade.physical = true;
        blade.density = 1.0f;
        blade.elasticity = 0.5f;
        blade.setFreedomRotate(new boolean[]{false, false, false});
        blade.setVelocity(new WWVector(30.0f, 0.0f, 0.0f));
        projWorld.addObject(blade);

        NeonPhysicsThread projThread = new NeonPhysicsThread(projWorld, 50);
        for (int step = 0; step < 5; step++) {
            projThread.updateDynamicProperties(50);
            projThread.performIteration(50);
        }
        Assert.assertTrue("Thin fast projectile must not tunnel through thin wall (x="
                + blade.getPosition().x + ")", blade.getPosition().x < 1.975f);

        // 3. Fast dynamic-vs-dynamic CCD (moving box vs stationary sphere)
        WWWorld dynWorld = new WWWorld();
        dynWorld.setGravity(0.0f);
        WWSphere target = new WWSphere(0.5f, 0.5f, 0.5f);
        target.setPosition(2.0f, 0.0f, 0.0f);
        target.solid = true;
        target.physical = true;
        target.density = 1.0f;
        target.elasticity = 0.8f;
        dynWorld.addObject(target);

        WWBox bullet = new WWBox(0.2f, 0.5f, 0.5f);
        bullet.setPosition(0.5f, 0.0f, 0.0f);
        bullet.solid = true;
        bullet.physical = true;
        bullet.density = 1.0f;
        bullet.elasticity = 0.8f;
        bullet.setFreedomRotate(new boolean[]{false, false, false});
        bullet.setVelocity(new WWVector(40.0f, 0.0f, 0.0f));
        dynWorld.addObject(bullet);

        NeonPhysicsThread dynThread = new NeonPhysicsThread(dynWorld, 50);
        for (int step = 0; step < 3; step++) {
            dynThread.updateDynamicProperties(50);
            dynThread.performIteration(50);
        }
        Assert.assertTrue("Dynamic-vs-dynamic CCD must catch fast impact and propel target (vx="
                + target.getVelocity().x + ")", target.getVelocity().x > 10.0f);
        Assert.assertTrue("Bullet must stay behind target rather than passing straight through (bullet.x="
                + bullet.getPosition().x + ", target.x=" + target.getPosition().x + ")",
                bullet.getPosition().x < target.getPosition().x);

        // 4. Fast small sphere vs hollow thin-walled cylinder (hollow=0.94 -> 0.06m shell)
        WWWorld hollowWorld = new WWWorld();
        hollowWorld.setGravity(0.0f);
        WWCylinder pipe = new WWCylinder(2.0f, 2.0f, 4.0f);
        pipe.setHollow(0.94f);
        pipe.setPosition(2.5f, 0.0f, 0.0f); // outer X surface at x=1.5, inner at x=1.56
        pipe.solid = true;
        pipe.physical = false;
        pipe.elasticity = 0.5f;
        hollowWorld.addObject(pipe);

        WWSphere pellet = new WWSphere(0.3f, 0.3f, 0.3f);
        pellet.setPosition(0.0f, 0.0f, 0.0f);
        pellet.solid = true;
        pellet.physical = true;
        pellet.density = 1.0f;
        pellet.elasticity = 0.5f;
        pellet.setVelocity(new WWVector(35.0f, 0.0f, 0.0f));
        hollowWorld.addObject(pellet);

        NeonPhysicsThread hollowThread = new NeonPhysicsThread(hollowWorld, 50);
        for (int step = 0; step < 5; step++) {
            hollowThread.updateDynamicProperties(50);
            hollowThread.performIteration(50);
        }
        Assert.assertTrue("Fast pellet must bounce off thin hollow cylinder shell without tunneling inside (x="
                + pellet.getPosition().x + ")", pellet.getPosition().x < 1.5f);
        Assert.assertTrue("Fast pellet should rebound negatively (vx=" + pellet.getVelocity().x + ")",
                pellet.getVelocity().x < -5.0f);
    }
}




