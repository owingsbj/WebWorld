package com.gallantrealm.webworld.model;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.gallantrealm.myworld.model.WWBehavior;
import com.gallantrealm.myworld.model.WWMeshAnimation;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;
import org.junit.Assert;
import org.junit.Test;

public class MeshMotionBehaviorTest {

	private static class TestWorld extends WWWorld {
		private static final long serialVersionUID = 1L;
		long fakeTime = 1000L;

		@Override
		public long getWorldTime() {
			return fakeTime;
		}
	}

	private static class RecordingMeshMotionBehavior extends MeshMotionBehavior {
		private static final long serialVersionUID = 1L;
		final List<String> playedSounds = new ArrayList<>();
		final List<Float> playedVolumes = new ArrayList<>();

		@Override
		protected void playMotionSound(WWObject object, String soundName, float volume) {
			playedSounds.add(soundName);
			playedVolumes.add(volume);
		}
	}

	private static WWMeshAnimation getMeshAnimation(Mesh mesh) {
		WWBehavior[] behaviors = mesh.getBehaviors();
		for (WWBehavior b : behaviors) {
			if (b instanceof WWMeshAnimation) {
				return (WWMeshAnimation) b;
			}
		}
		return null;
	}

	private static boolean hasStartedProceduralAnimation(Mesh mesh) {
		WWBehavior[] behaviors = mesh.getBehaviors();
		for (WWBehavior b : behaviors) {
			if (b instanceof AnimationBehavior) {
				// AnimationBehavior is only added lazily by Mesh when GLB animation fallback runs
				return true;
			}
		}
		return false;
	}

	private static String createTempGlbWithAnimations(String... clipNames) throws IOException {
		File glbFile = File.createTempFile("meshMotionTest", ".glb");
		glbFile.deleteOnExit();

		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		ByteBuffer posBuf = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
		posBuf.putFloat(0).putFloat(0).putFloat(0);
		posBuf.putFloat(1).putFloat(0).putFloat(0);
		posBuf.putFloat(0).putFloat(1).putFloat(0);
		bin.write(posBuf.array());

		int timeOff = bin.size();
		ByteBuffer timeBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
		timeBuf.putFloat(0.0f).putFloat(1.0f);
		bin.write(timeBuf.array());

		int transOff = bin.size();
		ByteBuffer transBuf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
		transBuf.putFloat(0).putFloat(0).putFloat(0);
		transBuf.putFloat(1).putFloat(0).putFloat(0);
		bin.write(transBuf.array());

		StringBuilder animsJson = new StringBuilder();
		for (int i = 0; i < clipNames.length; i++) {
			if (i > 0) {
				animsJson.append(",\n");
			}
			animsJson.append("    {\n")
					.append("      \"name\": \"").append(clipNames[i]).append("\",\n")
					.append("      \"samplers\": [{\"input\": 1, \"output\": 2, \"interpolation\": \"LINEAR\"}],\n")
					.append("      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n")
					.append("    }");
		}

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"name\": \"Root\", \"mesh\": 0}],\n" +
				"  \"meshes\": [{\"name\": \"Root\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]}],\n" +
				"  \"animations\": [\n" +
				animsJson + "\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + transOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		try (FileOutputStream fos = new FileOutputStream(glbFile)) {
			fos.write(packageGLB(json, bin.toByteArray()));
		}

		String absPath = glbFile.getAbsolutePath();
		return absPath.substring(0, absPath.length() - 4);
	}

	private static byte[] packageGLB(String json, byte[] binData) {
		byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
		int jsonPad = (4 - (jsonBytes.length % 4)) % 4;
		int jsonChunkLen = jsonBytes.length + jsonPad;
		int binPad = (4 - (binData.length % 4)) % 4;
		int binChunkLen = binData.length + binPad;
		int totalLen = 12 + 8 + jsonChunkLen + 8 + binChunkLen;
		ByteBuffer glb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
		glb.putInt(0x46546C67);
		glb.putInt(2);
		glb.putInt(totalLen);
		glb.putInt(jsonChunkLen);
		glb.putInt(0x4E4F534A);
		glb.put(jsonBytes);
		for (int i = 0; i < jsonPad; i++) {
			glb.put((byte) 0x20);
		}
		glb.putInt(binChunkLen);
		glb.putInt(0x004E4942);
		glb.put(binData);
		for (int i = 0; i < binPad; i++) {
			glb.put((byte) 0x00);
		}
		return glb.array();
	}

	@Test
	public void testSolidGroundIdleWalkRunTransitions() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Idle", "Walk", "Run"));
		MeshMotionBehavior motion = new MeshMotionBehavior();
		motion.setVelocitySmoothing(1.0f);
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		// On solid ground, stationary -> Idle
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0, 0));
		avatar.invokeBehavior("timer", null, null);

		WWMeshAnimation anim = getMeshAnimation(avatar);
		Assert.assertNotNull(anim);
		Assert.assertTrue(anim.isStarted());
		Assert.assertEquals("Idle", anim.getAnimationName());
		Assert.assertEquals("idle", motion.getMotionState());
		Assert.assertEquals(1.0f, anim.getRange(), 1e-4f);

		// Moving forward (local -Y) at walk speed -> Walk with positive playback speed
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.6f, 0));
		avatar.invokeBehavior("timer", null, null);

		Assert.assertEquals("Walk", anim.getAnimationName());
		Assert.assertEquals("walking", motion.getMotionState());
		Assert.assertEquals(0.6f, anim.getSpeed(), 1e-4f);
		Assert.assertEquals(1.0f, anim.getRange(), 1e-4f);
		Assert.assertTrue(anim.isLooping());

		// Moving forward at run speed -> Run with speed scaled by runReferenceSpeed (4.0)
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -4.0f, 0));
		avatar.invokeBehavior("timer", null, null);

		Assert.assertEquals("Run", anim.getAnimationName());
		Assert.assertEquals("running", motion.getMotionState());
		Assert.assertEquals(1.0f, anim.getSpeed(), 1e-4f);

		// Stop moving -> Idle again
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0, 0));
		avatar.invokeBehavior("timer", null, null);

		Assert.assertEquals("Idle", anim.getAnimationName());
		Assert.assertEquals("idle", motion.getMotionState());
		Assert.assertFalse(hasStartedProceduralAnimation(avatar));
	}

	@Test
	public void testStopAnimationWhenIdleMissingAndNoProceduralFallback() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Walk"));
		MeshMotionBehavior motion = new MeshMotionBehavior();
		motion.setVelocitySmoothing(1.0f);
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		// Moving forward -> Walk
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.8f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertTrue(avatar.hasActiveMeshAnimation());
		WWMeshAnimation anim = getMeshAnimation(avatar);
		Assert.assertNotNull(anim);
		Assert.assertEquals("Walk", anim.getAnimationName());

		// Running falls back to Walk when no Run clip exists
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -2.0f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Walk", anim.getAnimationName());
		Assert.assertEquals(2.0f, anim.getSpeed(), 1e-4f);

		// Stopping -> stops GLB animation without falling back to procedural AnimationBehavior
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertFalse(anim.isStarted());
		Assert.assertFalse(hasStartedProceduralAnimation(avatar));
	}

	@Test
	public void testBackwardMovementReversesWalkOrUsesWalkBackClip() throws IOException {
		TestWorld world = new TestWorld();
		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		// Case 1: Only "Walk" exists -> plays "Walk" in reverse (negative speed)
		Mesh avatar1 = new Mesh();
		avatar1.loadMeshFromFile(createTempGlbWithAnimations("Walk"));
		MeshMotionBehavior motion1 = new MeshMotionBehavior();
		motion1.setVelocitySmoothing(1.0f);
		avatar1.addBehavior(motion1);
		world.addObject(avatar1);

		avatar1.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar1.setVelocity(new WWVector(0, 0.7f, 0)); // +Y is backward
		avatar1.invokeBehavior("timer", null, null);

		WWMeshAnimation anim1 = getMeshAnimation(avatar1);
		Assert.assertEquals("Walk", anim1.getAnimationName());
		Assert.assertEquals("walking_back", motion1.getMotionState());
		Assert.assertEquals(-0.7f, anim1.getSpeed(), 1e-4f);

		// Disabling reverseWalkForBackward plays forward speed
		motion1.setReverseWalkForBackward(false);
		world.fakeTime += 100;
		avatar1.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar1.invokeBehavior("timer", null, null);
		Assert.assertEquals(0.7f, anim1.getSpeed(), 1e-4f);

		// Case 2: Dedicated "WalkBack" clip exists -> plays "WalkBack" with positive speed
		Mesh avatar2 = new Mesh();
		avatar2.loadMeshFromFile(createTempGlbWithAnimations("Walk", "WalkBack"));
		MeshMotionBehavior motion2 = new MeshMotionBehavior();
		motion2.setVelocitySmoothing(1.0f);
		avatar2.addBehavior(motion2);
		world.addObject(avatar2);

		avatar2.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar2.setVelocity(new WWVector(0, 0.7f, 0));
		avatar2.invokeBehavior("timer", null, null);

		WWMeshAnimation anim2 = getMeshAnimation(avatar2);
		Assert.assertEquals("WalkBack", anim2.getAnimationName());
		Assert.assertEquals(0.7f, anim2.getSpeed(), 1e-4f);
	}

	@Test
	public void testLiquidTreadAndSwimTransitions() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.setDensity(1.0f);
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Idle", "Tread", "Swim"));
		MeshMotionBehavior motion = new MeshMotionBehavior();
		motion.setVelocitySmoothing(1.0f);
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box water = new Box();
		water.setSolid(false);
		water.setDensity(10.0f);
		world.addObject(water);

		// Low speed in liquid -> Tread
		avatar.invokeBehavior("slide", water, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.1f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Tread", getMeshAnimation(avatar).getAnimationName());
		Assert.assertEquals("treading", motion.getMotionState());

		// Higher speed in liquid -> Swim
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", water, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -1.2f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Swim", getMeshAnimation(avatar).getAnimationName());
		Assert.assertEquals("swimming", motion.getMotionState());
		Assert.assertEquals(1.2f, getMeshAnimation(avatar).getSpeed(), 1e-4f);
	}

	@Test
	public void testAirborneFallAndJumpTransitions() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Idle", "Fall", "Jump"));
		MeshMotionBehavior motion = new MeshMotionBehavior();
		motion.setVelocitySmoothing(1.0f);
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		// Start on ground -> Idle
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.invokeBehavior("timer", null, null);
		WWMeshAnimation anim = getMeshAnimation(avatar);
		Assert.assertNotNull(anim);
		Assert.assertEquals("Idle", anim.getAnimationName());

		// Z thrust at or below threshold (1.0) on ground does NOT trigger Jump
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setThrust(new WWVector(0, 0, 1.0f));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Idle", anim.getAnimationName());
		Assert.assertEquals("idle", motion.getMotionState());

		// Positive Z thrust > 1.0 on ground triggers Jump (non-looping by default)
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setThrust(new WWVector(0, 0, 1.5f));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Jump", anim.getAnimationName());
		Assert.assertEquals("jumping", motion.getMotionState());
		Assert.assertFalse(anim.isLooping());

		// After contact timeout expires, rising vertically with no Z thrust -> Fall (NOT Jump)
		world.fakeTime += 600;
		avatar.setThrust(new WWVector(0, 0, 0.0f));
		avatar.setVelocity(new WWVector(0, 0, 2.0f));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Fall", anim.getAnimationName());
		Assert.assertEquals("falling", motion.getMotionState());
		Assert.assertTrue(anim.isLooping());

		// Airborne with positive Z thrust > 1.0 -> Jump
		world.fakeTime += 100;
		avatar.setThrust(new WWVector(0, 0, 5.0f));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Jump", anim.getAnimationName());
		Assert.assertEquals("jumping", motion.getMotionState());
		Assert.assertFalse(anim.isLooping());

		// Airborne with negative Z thrust and descending velocity -> Fall (looping)
		world.fakeTime += 100;
		avatar.setThrust(new WWVector(0, 0, -5.0f));
		avatar.setVelocity(new WWVector(0, 0, -2.0f));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Fall", anim.getAnimationName());
		Assert.assertEquals("falling", motion.getMotionState());
		Assert.assertTrue(anim.isLooping());
	}

	@Test
	public void testAutoResolutionExplicitOverridesAndReloadCacheInvalidation() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.setDensity(1.0f);
		// WWMesh.parseAnimations strips prefixes up to '|', while ':' and '/' remain on the clip name
		avatar.loadMeshFromFile(createTempGlbWithAnimations(
				"Armature|Idle",
				"Rig:Walk_Cycle",
				"Armature|WalkBackwards",
				"mixamo.com/Running",
				"Armature|SwimIdle",
				"Armature|SwimForward",
				"Armature|Fall_Loop",
				"CustomSpecialWalk"
		));
		MeshMotionBehavior motion = new MeshMotionBehavior();
		motion.setVelocitySmoothing(1.0f);
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		Box water = new Box();
		water.setSolid(false);
		water.setDensity(10.0f);
		world.addObject(water);

		// Auto-matched Idle (pipe prefix stripped by WWMesh)
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0, 0));
		avatar.invokeBehavior("timer", null, null);
		WWMeshAnimation anim = getMeshAnimation(avatar);
		Assert.assertNotNull(anim);
		Assert.assertEquals("Idle", anim.getAnimationName());

		// Auto-matched Walk with ':' prefix (not hijacked by WalkBackwards)
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.5f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Rig:Walk_Cycle", anim.getAnimationName());

		// Auto-matched WalkBack
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0.5f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("WalkBackwards", anim.getAnimationName());

		// Auto-matched Run with '/' prefix
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -3.0f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("mixamo.com/Running", anim.getAnimationName());

		// Auto-matched SwimIdle (treading) and SwimForward (swimming)
		world.fakeTime += 600;
		avatar.invokeBehavior("slide", water, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("SwimIdle", anim.getAnimationName());

		world.fakeTime += 100;
		avatar.invokeBehavior("slide", water, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -1.0f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("SwimForward", anim.getAnimationName());

		// Auto-matched Fall
		world.fakeTime += 600;
		avatar.setVelocity(new WWVector(0, 0, -1.0f));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Fall_Loop", anim.getAnimationName());

		// Explicit override takes precedence (even if user includes an Armature| prefix)
		motion.setWalkAnimation("Armature|CustomSpecialWalk");
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.5f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("CustomSpecialWalk", anim.getAnimationName());

		// Explicit empty string disables idle
		motion.setIdleAnimation("");
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertFalse(anim.isStarted());

		// Reloading a new GLB refreshes cached resolution automatically
		motion.setWalkAnimation(null);
		motion.setIdleAnimation(null);
		avatar.loadMeshFromFile(createTempGlbWithAnimations("FreshWalk"));
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.5f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("FreshWalk", anim.getAnimationName());
	}

	@Test
	public void testParentContainerDrivesChildMesh() throws IOException {
		TestWorld world = new TestWorld();
		Box colliderRoot = new Box();
		Mesh childMesh = new Mesh();
		childMesh.loadMeshFromFile(createTempGlbWithAnimations("Idle", "Walk"));
		world.addObject(colliderRoot);
		colliderRoot.addChild(childMesh);

		MeshMotionBehavior motion = new MeshMotionBehavior();
		motion.setVelocitySmoothing(1.0f);
		colliderRoot.addBehavior(motion);

		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		colliderRoot.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		colliderRoot.setVelocity(new WWVector(0, -0.8f, 0));
		colliderRoot.invokeBehavior("timer", null, null);

		WWMeshAnimation childAnim = getMeshAnimation(childMesh);
		Assert.assertNotNull(childAnim);
		Assert.assertTrue(childAnim.isStarted());
		Assert.assertEquals("Walk", childAnim.getAnimationName());
		Assert.assertEquals(0.8f, childAnim.getSpeed(), 1e-4f);
	}

	@Test
	public void testSlopeClimbAssistAndCollideDelegation() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Walk"));
		MeshMotionBehavior motion = new MeshMotionBehavior();
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box slope = new Box();
		slope.setSolid(true);
		world.addObject(slope);

		// Horizontal proximity normal -> cross with (0,0,1) has length 1.0 (> 0.5) -> Z velocity boosted
		avatar.setVelocity(new WWVector(0, -1.0f, 0));
		avatar.invokeBehavior("collide", slope, new WWVector(0, 1, 0));
		Assert.assertEquals(0.15f, avatar.getVelocity().z, 1e-4f);

		// When climbSlopes is false, no Z velocity boost
		motion.setClimbSlopes(false);
		avatar.setVelocity(new WWVector(0, -1.0f, 0));
		avatar.invokeBehavior("slide", slope, new WWVector(0, 1, 0));
		Assert.assertEquals(0.0f, avatar.getVelocity().z, 1e-4f);
	}

	@Test
	public void testCloneIsolatesRuntimeState() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Idle", "Walk", "Fall"));
		MeshMotionBehavior original = new MeshMotionBehavior();
		original.setVelocitySmoothing(1.0f);
		original.setWalkAnimation("Walk");
		avatar.addBehavior(original);
		world.addObject(avatar);

		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.8f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("walking", original.getMotionState());

		MeshMotionBehavior cloned = original.clone();
		Assert.assertEquals("Walk", cloned.getWalkAnimation());
		Assert.assertEquals("idle", cloned.getMotionState());

		// Cloned behavior has not received solid contact yet -> should be airborne/falling
		Mesh avatar2 = new Mesh();
		avatar2.loadMeshFromFile(createTempGlbWithAnimations("Idle", "Walk", "Fall"));
		avatar2.addBehavior(cloned);
		world.addObject(avatar2);
		avatar2.invokeBehavior("timer", null, null);
		Assert.assertEquals("falling", cloned.getMotionState());
		Assert.assertEquals("Fall", getMeshAnimation(avatar2).getAnimationName());
	}

	@Test
	public void testCycleSoundPlaybackAndSuppression() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Walk")); // 1.0s duration
		RecordingMeshMotionBehavior motion = new RecordingMeshMotionBehavior();
		motion.setVelocitySmoothing(1.0f);
		motion.setStepsPerCycle(2);
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box ground = new Box();
		ground.setSolid(true);
		ground.setImpactSound("footstep.ogg");
		world.addObject(ground);

		avatar.setVelocity(new WWVector(0, -1.0f, 0)); // playbackSpeed = 1.0 -> 2 steps per 1.0s

		// Initial tick starts phase tracking
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals(0, motion.playedSounds.size());

		// Advance 10 ticks of 100ms = 1.0s total -> should fire 2 footsteps (at 0.5s and 1.0s)
		for (int i = 0; i < 10; i++) {
			world.fakeTime += 100;
			avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
			avatar.invokeBehavior("timer", null, null);
		}
		Assert.assertEquals(2, motion.playedSounds.size());
		Assert.assertEquals("footstep.ogg", motion.playedSounds.get(0));
		Assert.assertEquals(0.05f, motion.playedVolumes.get(0), 1e-4f);

		// Disable sounds -> no further sounds fired
		motion.setPlaySounds(false);
		for (int i = 0; i < 10; i++) {
			world.fakeTime += 100;
			avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
			avatar.invokeBehavior("timer", null, null);
		}
		Assert.assertEquals(2, motion.playedSounds.size());
	}

	@Test
	public void testSpeedClampingAndVelocitySmoothing() throws IOException {
		TestWorld world = new TestWorld();
		Mesh avatar = new Mesh();
		avatar.loadMeshFromFile(createTempGlbWithAnimations("Idle", "Walk", "Run"));
		MeshMotionBehavior motion = new MeshMotionBehavior();
		motion.setMinPlaybackSpeed(0.3f);
		motion.setMaxPlaybackSpeed(2.0f);
		motion.setVelocitySmoothing(1.0f);
		avatar.addBehavior(motion);
		world.addObject(avatar);

		Box ground = new Box();
		ground.setSolid(true);
		world.addObject(ground);

		// Very slow walk speed -> clamped to minPlaybackSpeed (0.3)
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -0.1f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Walk", getMeshAnimation(avatar).getAnimationName());
		Assert.assertEquals(0.3f, getMeshAnimation(avatar).getSpeed(), 1e-4f);

		// Very fast run speed (20.0 / 4.0 = 5.0) -> clamped to maxPlaybackSpeed (2.0)
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, -20.0f, 0));
		avatar.invokeBehavior("timer", null, null);
		Assert.assertEquals("Run", getMeshAnimation(avatar).getAnimationName());
		Assert.assertEquals(2.0f, getMeshAnimation(avatar).getSpeed(), 1e-4f);

		// Velocity smoothing check (default alpha 0.25): abrupt stop takes multiple ticks to decay
		motion.setVelocitySmoothing(0.25f);
		world.fakeTime += 100;
		avatar.invokeBehavior("slide", ground, new WWVector(0, 0, -1));
		avatar.setVelocity(new WWVector(0, 0, 0));
		avatar.invokeBehavior("timer", null, null);
		// Smoothed velocity is 0.75 * 20 = 15.0 -> still running after 1 tick
		Assert.assertEquals("running", motion.getMotionState());
	}
}
