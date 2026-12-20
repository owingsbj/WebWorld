package com.gallantrealm.webworld.model;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import com.gallantrealm.myworld.model.WWConstant;
import com.gallantrealm.myworld.model.WWMatrix;
import com.gallantrealm.myworld.model.WWVector;
import org.junit.Assert;
import org.junit.Test;

public class MeshTest {

	@Test
	public void testMeshCreation() {
		Mesh mesh = new Mesh();
		Assert.assertTrue(mesh.isPenetratable());
	}

	@Test
	public void testEventBehaviorDelegates() {
		Mesh mesh = new Mesh();
		mesh.setTimer(100);
		Assert.assertEquals(100, mesh.getTimer());

		Assert.assertNull(mesh.getOnTouch());
		Assert.assertNull(mesh.getOnPress());
		Assert.assertNull(mesh.getOnDrag());
		Assert.assertNull(mesh.getOnRelease());
		Assert.assertNull(mesh.getOnCollide());
		Assert.assertNull(mesh.getOnSlide());
		Assert.assertNull(mesh.getOnStopSlide());
		Assert.assertNull(mesh.getOnTimer());
	}

	@Test
	public void testAnimationDelegates() {
		Mesh mesh = new Mesh();
		mesh.startAnimation("spin");
		mesh.stopAnimation();
		mesh.startAnimation(null);
	}

	@Test
	public void testLoadMeshFromFile() {
		Mesh mesh = new Mesh();
		mesh.loadMeshFromFile("test.glb");
		mesh.loadMeshFromFile("test.glb", "MyMesh");
	}

	@Test
	public void testGlbAnimationExactNameMatchAndFallback() throws IOException {
		File glbFile = File.createTempFile("webworldMeshAnim", ".glb");
		glbFile.deleteOnExit();

		// Single rigid mesh with named animation "Jump" (translates +4 along glTF X over 1.0s)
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
		transBuf.putFloat(4).putFloat(0).putFloat(0);
		bin.write(transBuf.array());

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"name\": \"Cube\", \"mesh\": 0}],\n" +
				"  \"meshes\": [{\"name\": \"Cube\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]}],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"Jump\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 2, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    }\n" +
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

		// Strip ".glb" so World.worldPrefixUrl passes the absolute path through untouched;
		// WWMesh.loadMeshFromFile appends ".glb" (or ".gltf") when loading from disk.
		String absPath = glbFile.getAbsolutePath();
		String pathWithoutExt = absPath.substring(0, absPath.length() - 4);

		Mesh mesh = new Mesh();
		mesh.loadMeshFromFile(pathWithoutExt);

		Assert.assertTrue(mesh.hasAnimation("Jump"));
		Assert.assertFalse(mesh.hasAnimation("jump"));

		// Non-exact match ("jump") must NOT start the GLB animation
		mesh.startAnimation("jump");
		Assert.assertFalse(mesh.hasActiveMeshAnimation());

		// Exact match ("Jump") starts the GLB animation and animates modelMatrix
		mesh.startAnimation("Jump", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.hasActiveMeshAnimation());
		Assert.assertTrue(mesh.isAnimated());

		WWVector[] topSide = mesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertNotNull(topSide);
		WWVector p0 = topSide[0];
		WWMatrix mat0 = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mat0, 0L);
		WWMatrix matHalf = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, matHalf, 500L);
		float xAtHalf = matHalf.m[0] * p0.x + matHalf.m[4] * p0.y + matHalf.m[8] * p0.z + matHalf.m[12];
		Assert.assertEquals(p0.x + 2.0f, xAtHalf, 1e-3f);

		// Calling startAnimation with a non-matching procedural name stops GLB animation
		mesh.startAnimation("walking");
		Assert.assertFalse(mesh.animateMesh(1000L));
		Assert.assertFalse(mesh.hasActiveMeshAnimation());

		// Passing null stops all animations safely without NPE
		mesh.startAnimation("Jump");
		Assert.assertTrue(mesh.hasActiveMeshAnimation());
		mesh.startAnimation(null);
		Assert.assertFalse(mesh.animateMesh(1500L));
		Assert.assertFalse(mesh.hasActiveMeshAnimation());
		Assert.assertFalse(mesh.isAnimated());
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
}
