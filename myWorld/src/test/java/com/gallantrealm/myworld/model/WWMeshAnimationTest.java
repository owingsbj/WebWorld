package com.gallantrealm.myworld.model;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;
import org.junit.Assert;
import org.junit.Test;

public class WWMeshAnimationTest {

	@Test
	public void testRigidSingleMeshLinearTranslationRotationScaleAndParentHierarchy() throws IOException {
		// Parent node 0 ("Pivot", identity rest) -> Child node 1 ("Part", rest translation [2, 0, 0], mesh 0)
		// Triangle in glTF local space: (0,0,0), (2,0,0), (0,2,0)
		// Rest glTF world: (2,0,0), (4,0,0), (2,2,0) -> MyWorld (2,0,0), (4,0,0), (2,0,2)
		// Center in MyWorld: (3, 0, 1). Centered verts: (-1,0,-1), (1,0,-1), (-1,0,1).
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 0, 0,
				2, 0, 0,
				0, 2, 0
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int transOff = writeFloats(bin, new float[] {
				2, 0, 0,
				6, 4, -2
		});
		float s45 = (float) Math.sin(Math.PI / 4.0);
		float c45 = (float) Math.cos(Math.PI / 4.0);
		// +90 deg around glTF Y axis
		int rotOff = writeFloats(bin, new float[] {
				0, 0, 0, 1,
				0, s45, 0, c45
		});
		int scaleOff = writeFloats(bin, new float[] {
				1, 1, 1,
				3, 2, 4
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Pivot\", \"children\": [1]},\n" +
				"    {\"name\": \"Part\", \"translation\": [2, 0, 0], \"mesh\": 0}\n" +
				"  ],\n" +
				"  \"meshes\": [{\"name\": \"Tri\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]}],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"Translate\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 2, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 1, \"path\": \"translation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"RotateParent\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 3, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"rotation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"Scale\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 4, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 1, \"path\": \"scale\"}}]\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + transOff + ", \"byteLength\": 24},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + rotOff + ", \"byteLength\": 32},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + scaleOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		Assert.assertNotNull(mesh.getAnimationData());
		Assert.assertTrue(mesh.getAnimationData().canUseRigidMatrixFastPath);

		// 1) Translation at t = 0.5s: glTF delta (+2, +2, -1) -> MyWorld delta (+2, +1, +2)
		mesh.startAnimation("Translate", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.isAnimated());
		Assert.assertTrue(mesh.hasActiveMeshAnimation());

		// Verify WWMeshAnimation is installed as a WWAnimation behavior with owner set
		boolean foundMeshAnimBehavior = false;
		for (WWBehavior b : mesh.getBehaviors()) {
			if (b instanceof WWMeshAnimation) {
				foundMeshAnimBehavior = true;
				Assert.assertSame(mesh, b.getOwner());
			}
		}
		Assert.assertTrue(foundMeshAnimBehavior);

		WWMatrix m0 = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, m0, 1000L);
		WWVector v0AtStart = transformPoint(m0, mesh.getMeshPoint(0));
		assertVectorEquals(-1.0f, 0.0f, -1.0f, v0AtStart, 1e-3f);

		WWMatrix mHalf = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mHalf, 1500L);
		WWVector v0AtHalf = transformPoint(mHalf, mesh.getMeshPoint(0));
		assertVectorEquals(1.0f, 1.0f, 1.0f, v0AtHalf, 1e-3f);

		// 2) Parent rotation +90 deg around glTF Y at t = 1.0s:
		// local v0=(0,0,0) -> Part (2,0,0) -> Pivot R_y(+90)*(2,0,0) = (0,0,-2) glTF -> MyWorld (0,2,0) - (3,0,1) = (-3,2,-1)
		// local v1=(2,0,0) -> Part (4,0,0) -> Pivot R_y(+90)*(4,0,0) = (0,0,-4) glTF -> MyWorld (0,4,0) - (3,0,1) = (-3,4,-1)
		// local v2=(0,2,0) -> Part (2,2,0) -> Pivot R_y(+90)*(2,2,0) = (0,2,-2) glTF -> MyWorld (0,2,2) - (3,0,1) = (-3,2,1)
		mesh.startAnimation("RotateParent", 1.0f, 1.0f, false);
		mesh.preAnimateModelMatrix(mesh, new WWMatrix(), 2000L);
		WWMatrix mRot = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mRot, 3000L);
		assertVectorEquals(-3.0f, 2.0f, -1.0f, transformPoint(mRot, mesh.getMeshPoint(0)), 1e-3f);
		assertVectorEquals(-3.0f, 4.0f, -1.0f, transformPoint(mRot, mesh.getMeshPoint(1)), 1e-3f);
		assertVectorEquals(-3.0f, 2.0f, 1.0f, transformPoint(mRot, mesh.getMeshPoint(2)), 1e-3f);

		// 3) Scale at t = 0.5s -> scale (2, 1.5, 2.5):
		// local v1=(2,0,0) -> scaled (4,0,0) + trans (2,0,0) = (6,0,0) glTF -> MyWorld (6,0,0) - (3,0,1) = (3,0,-1)
		// local v2=(0,2,0) -> scaled (0,3,0) + trans (2,0,0) = (2,3,0) glTF -> MyWorld (2,0,3) - (3,0,1) = (-1,0,2)
		mesh.startAnimation("Scale", 1.0f, 1.0f, false);
		mesh.preAnimateModelMatrix(mesh, new WWMatrix(), 4000L);
		WWMatrix mScale = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mScale, 4500L);
		assertVectorEquals(3.0f, 0.0f, -1.0f, transformPoint(mScale, mesh.getMeshPoint(1)), 1e-3f);
		assertVectorEquals(-1.0f, 0.0f, 2.0f, transformPoint(mScale, mesh.getMeshPoint(2)), 1e-3f);

		// 4) Stop animation -> modelMatrix remains identity, and next frame clears isAnimated()
		mesh.stopAnimation();
		WWMatrix mStopped = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mStopped, 5000L);
		assertVectorEquals(-1.0f, 0.0f, -1.0f, transformPoint(mStopped, mesh.getMeshPoint(0)), 1e-4f);
		Assert.assertFalse(mesh.animateMesh(5000L));
		Assert.assertFalse(mesh.isAnimated());
	}

	@Test
	public void testStepAndCubicSplineInterpolationAndNormalizedShortRotation() throws IOException {
		// Triangle at (0,0,0), (1,0,0), (0,1,0) -> MyWorld (0,0,0), (1,0,0), (0,0,1), center (0.5, 0, 0.5)
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 0, 0,
				1, 0, 0,
				0, 1, 0
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int stepOff = writeFloats(bin, new float[] {
				0, 0, 0,
				4, 0, 0
		});
		// CUBICSPLINE: [inTangent0, value0, outTangent0, inTangent1, value1, outTangent1]
		int cubicOff = writeFloats(bin, new float[] {
				0, 0, 0,  0, 0, 0,  6, 0, 0,
				0, 0, 0,  2, 0, 0,  0, 0, 0
		});
		// Signed SHORT normalized rotation: identity -> +90 deg Z ([0, 0, sin(45), cos(45)])
		int rotOff = bin.size();
		ByteBuffer shortBuf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
		shortBuf.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 32767);
		shortBuf.putShort((short) 0).putShort((short) 0).putShort((short) 23170).putShort((short) 23170);
		bin.write(shortBuf.array());

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"name\": \"Box\", \"mesh\": 0}],\n" +
				"  \"meshes\": [{\"name\": \"Tri\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]}],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"StepMove\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 2, \"interpolation\": \"STEP\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"CubicMove\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 3, \"interpolation\": \"CUBICSPLINE\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"ShortRot\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 4, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"rotation\"}}]\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 6, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5122, \"normalized\": true, \"count\": 2, \"type\": \"VEC4\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + stepOff + ", \"byteLength\": 24},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + cubicOff + ", \"byteLength\": 72},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + rotOff + ", \"byteLength\": 16}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		WWVector p0 = mesh.getMeshPoint(0); // (-0.5, 0, -0.5)
		WWVector p1 = mesh.getMeshPoint(1); // (0.5, 0, -0.5)

		// STEP: holds at 0 until t=1.0
		mesh.startAnimation("StepMove", 1.0f, 1.0f, false);
		mesh.preAnimateModelMatrix(mesh, new WWMatrix(), 0L);
		WWMatrix mStep99 = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mStep99, 990L);
		assertVectorEquals(-0.5f, 0.0f, -0.5f, transformPoint(mStep99, p0), 1e-3f);
		WWMatrix mStep100 = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mStep100, 1000L);
		assertVectorEquals(3.5f, 0.0f, -0.5f, transformPoint(mStep100, p0), 1e-3f);

		// CUBICSPLINE: at s=0.5, p(0.5) = 0.125*6 + 0.5*2 = 1.75
		mesh.startAnimation("CubicMove", 1.0f, 1.0f, false);
		mesh.preAnimateModelMatrix(mesh, new WWMatrix(), 2000L);
		WWMatrix mCubic = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mCubic, 2500L);
		assertVectorEquals(-0.5f + 1.75f, 0.0f, -0.5f, transformPoint(mCubic, p0), 1e-3f);

		// Normalized SHORT rotation (+90 deg around glTF Z):
		// local p1=(1,0,0) -> glTF (0,1,0) -> MyWorld (0,0,1) - center (0.5,0,0.5) = (-0.5, 0, 0.5)
		mesh.startAnimation("ShortRot", 1.0f, 1.0f, false);
		mesh.preAnimateModelMatrix(mesh, new WWMatrix(), 4000L);
		WWMatrix mShortRot = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mShortRot, 5000L);
		assertVectorEquals(-0.5f, 0.0f, 0.5f, transformPoint(mShortRot, p1), 1e-3f);
	}

	@Test
	public void testSkeletalSkinningAnimationDoubleSidedAndRestPoseReset() throws IOException {
		// 2-joint skeleton + doubleSided skinned mesh:
		// Joint 0 ("Root", node 0, identity, ibm = I)
		// Joint 1 ("Arm", node 1, child of 0, translation [0,1,0], ibm = T(0,-1,0))
		// Mesh node 2 ("Body", mesh 0, skin 0)
		// v0=(0,3,0) 100% joint 1; v1=(0,1,0) 100% joint 0; v2=(0,2,0) 50% joint 0 + 50% joint 1
		// Rest pose glTF: (0,3,0), (0,1,0), (0,2,0) -> MyWorld (0,0,3), (0,0,1), (0,0,2), center (0,0,2)
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 3, 0,
				0, 1, 0,
				0, 2, 0
		});
		int jntOff = bin.size();
		ByteBuffer jntBuf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
		jntBuf.putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 0);
		jntBuf.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
		jntBuf.putShort((short) 0).putShort((short) 1).putShort((short) 0).putShort((short) 0);
		bin.write(jntBuf.array());

		int wgtOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,
				1, 0, 0, 0,
				0.5f, 0.5f, 0, 0
		});
		int ibmOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, 0, 0, 1,
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, -1, 0, 1
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		float s45 = (float) Math.sin(Math.PI / 4.0);
		float c45 = (float) Math.cos(Math.PI / 4.0);
		// Rotate Arm by -90 deg around glTF Z
		int rotOff = writeFloats(bin, new float[] {
				0, 0, 0, 1,
				0, 0, -s45, c45
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0, 2]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Root\", \"children\": [1]},\n" +
				"    {\"name\": \"Arm\", \"translation\": [0, 1, 0]},\n" +
				"    {\"name\": \"Body\", \"mesh\": 0, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"materials\": [{\"doubleSided\": true}],\n" +
				"  \"skins\": [{\"joints\": [0, 1], \"inverseBindMatrices\": 3}],\n" +
				"  \"meshes\": [{\"name\": \"Body\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2}, \"material\": 0, \"mode\": 4}]}],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"Wave\",\n" +
				"      \"samplers\": [{\"input\": 4, \"output\": 5, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 1, \"path\": \"rotation\"}}]\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5123, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 2, \"type\": \"MAT4\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 5, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + jntOff + ", \"byteLength\": 24},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + wgtOff + ", \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + ibmOff + ", \"byteLength\": 128},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + rotOff + ", \"byteLength\": 32}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		Assert.assertNotNull(mesh.getAnimationData());
		Assert.assertFalse(mesh.getAnimationData().canUseRigidMatrixFastPath);

		// doubleSided produces 6 vertices (front 0,1,2 and back 0,2,1)
		WWVector[] side = mesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertEquals(6, side.length);
		assertVectorEquals(0.0f, 0.0f, 1.0f, side[0], 1e-3f);
		assertVectorEquals(0.0f, 0.0f, -1.0f, side[1], 1e-3f);
		assertVectorEquals(0.0f, 0.0f, 0.0f, side[2], 1e-3f);

		// Start Wave and advance to t = 1.0s
		mesh.startAnimation("Wave", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.animateMesh(1000L));
		Assert.assertTrue(mesh.animateMesh(2000L));
		Assert.assertNotNull(mesh.getAnimatedVertexPositions());

		// At -90 deg Z:
		// v0 -> glTF (2, 1, 0) -> MyWorld (2, 0, -1)
		// v1 -> glTF (0, 1, 0) -> MyWorld (0, 0, -1)
		// v2 -> 50% (0,2,0) + 50% (1,1,0) = (0.5, 1.5, 0) -> MyWorld (0.5, 0, -0.5)
		assertVectorEquals(2.0f, 0.0f, -1.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0), 1e-3f);
		assertVectorEquals(0.0f, 0.0f, -1.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 1), 1e-3f);
		assertVectorEquals(0.5f, 0.0f, -0.5f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 2), 1e-3f);
		// Back face (0, 2, 1) must also deform identically
		assertVectorEquals(2.0f, 0.0f, -1.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 3), 1e-3f);
		assertVectorEquals(0.5f, 0.0f, -0.5f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 4), 1e-3f);
		assertVectorEquals(0.0f, 0.0f, -1.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 5), 1e-3f);
		// Animated meshPoints must also match
		assertVectorEquals(2.0f, 0.0f, -1.0f, animatedMeshPoint(mesh, 0), 1e-3f);
		assertVectorEquals(0.5f, 0.0f, -0.5f, animatedMeshPoint(mesh, 2), 1e-3f);

		// Stored WWMesh rest-pose vertex arrays must remain completely unmodified during animation
		assertVectorEquals(0.0f, 0.0f, 1.0f, side[0], 1e-4f);
		assertVectorEquals(0.0f, 0.0f, -1.0f, side[1], 1e-4f);
		assertVectorEquals(0.0f, 0.0f, 0.0f, side[2], 1e-4f);
		assertVectorEquals(0.0f, 0.0f, 1.0f, mesh.getMeshPoint(0), 1e-4f);
		assertVectorEquals(0.0f, 0.0f, 0.0f, mesh.getMeshPoint(2), 1e-4f);

		// Mid-animation serialization (both Serializable and Sendable) must preserve pristine rest vertices
		ByteArrayOutputStream serBaos = new ByteArrayOutputStream();
		try (ObjectOutputStream oos = new ObjectOutputStream(serBaos)) {
			oos.writeObject(mesh);
		}
		WWMesh deserialized;
		try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(serBaos.toByteArray()))) {
			deserialized = (WWMesh) ois.readObject();
		} catch (ClassNotFoundException e) {
			throw new AssertionError(e);
		}
		Assert.assertNull(deserialized.getAnimatedVertexPositions());
		assertVectorEquals(0.0f, 0.0f, 1.0f, deserialized.getSideMeshPoints(WWConstant.SIDE_TOP)[0], 1e-4f);
		assertVectorEquals(0.0f, 0.0f, 0.0f, deserialized.getMeshPoint(2), 1e-4f);

		ByteArrayOutputStream sendBaos = new ByteArrayOutputStream();
		DataOutputStreamX dos = new DataOutputStreamX(sendBaos);
		mesh.send(dos);
		dos.flush();
		WWMesh received = new WWMesh();
		received.receive(new DataInputStreamX(new ByteArrayInputStream(sendBaos.toByteArray())));
		assertVectorEquals(0.0f, 0.0f, 1.0f, received.getSideMeshPoints(WWConstant.SIDE_TOP)[0], 1e-4f);
		assertVectorEquals(0.0f, 0.0f, 0.0f, received.getMeshPoint(2), 1e-4f);

		// Stop animation -> next animateMesh signals rest-pose restore once, subsequent call returns false
		mesh.stopAnimation();
		Assert.assertTrue(mesh.isAnimated()); // still true until rest pose reset runs
		Assert.assertNull(mesh.getAnimatedVertexPositions());
		Assert.assertTrue(mesh.animateMesh(3000L));
		Assert.assertNull(mesh.getAnimatedVertexPositions());
		assertVectorEquals(0.0f, 0.0f, 1.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0), 1e-3f);
		assertVectorEquals(0.0f, 0.0f, -1.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 1), 1e-3f);
		assertVectorEquals(0.0f, 0.0f, 0.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 2), 1e-3f);
		assertVectorEquals(0.0f, 0.0f, 1.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 3), 1e-3f);

		Assert.assertFalse(mesh.isAnimated());
		Assert.assertFalse(mesh.animateMesh(4000L));
	}

	@Test
	public void testCombinedMultiMeshSkinnedBodyAndRigidWeaponStayLockedDuringAnimation() throws IOException {
		// Skinned Body + rigid Weapon attached to animated UpperArm bone in a single combined WWMesh (meshName == null)
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int weaponPosOff = writeFloats(bin, new float[] {
				0, 0, 0,
				0.2f, 0, 0,
				0, 0.2f, 0
		});
		int bodyPosOff = writeFloats(bin, new float[] {
				0, 3, 0,
				0, 1, 0,
				0, 2, 0
		});
		int jntOff = bin.size();
		ByteBuffer jntBuf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
		jntBuf.putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 0);
		jntBuf.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
		jntBuf.putShort((short) 0).putShort((short) 1).putShort((short) 0).putShort((short) 0);
		bin.write(jntBuf.array());

		int wgtOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,
				1, 0, 0, 0,
				0.5f, 0.5f, 0, 0
		});
		int ibmOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, 0, 0, 1,
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, -1, 0, 1
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		float s45 = (float) Math.sin(Math.PI / 4.0);
		float c45 = (float) Math.cos(Math.PI / 4.0);
		int rotOff = writeFloats(bin, new float[] {
				0, 0, 0, 1,
				0, 0, -s45, c45
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Root\", \"children\": [1, 4]},\n" +
				"    {\"name\": \"Armature\", \"scale\": [2, 2, 2], \"children\": [2]},\n" +
				"    {\"name\": \"UpperArm\", \"translation\": [0, 1, 0], \"children\": [3]},\n" +
				"    {\"name\": \"Weapon\", \"translation\": [0, 2, 0], \"mesh\": 0},\n" +
				"    {\"name\": \"Body\", \"scale\": [2, 2, 2], \"mesh\": 1, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [1, 2], \"inverseBindMatrices\": 4}],\n" +
				"  \"meshes\": [\n" +
				"    {\"name\": \"Weapon\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]},\n" +
				"    {\"name\": \"Body\", \"primitives\": [{\"attributes\": {\"POSITION\": 1, \"JOINTS_0\": 2, \"WEIGHTS_0\": 3}, \"mode\": 4}]}\n" +
				"  ],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"Swing\",\n" +
				"      \"samplers\": [{\"input\": 5, \"output\": 6, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 2, \"path\": \"rotation\"}}]\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5123, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"MAT4\"},\n" +
				"    {\"bufferView\": 5, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 6, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + weaponPosOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + bodyPosOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + jntOff + ", \"byteLength\": 24},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + wgtOff + ", \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + ibmOff + ", \"byteLength\": 128},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + rotOff + ", \"byteLength\": 32}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		Assert.assertFalse(mesh.getAnimationData().canUseRigidMatrixFastPath);

		WWVector[] weaponSide = mesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertNotNull(weaponSide);

		mesh.startAnimation("Swing", 1.0f, 1.0f, false);
		float initialX = weaponSide[0].x;
		for (long t : new long[] { 0L, 500L, 1000L }) {
			Assert.assertTrue(mesh.animateMesh(t));
			// Weapon handle (rigid node 3) and skinned hand vertex (bodySide[0]) stay glued together
			WWVector animBody = animatedSidePoint(mesh, WWConstant.SIDE_BOTTOM, 0);
			WWVector animWeapon = animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0);
			assertVectorEquals(animBody.x, animBody.y, animBody.z, animWeapon, 1e-3f);
		}
		// At t=1.0s, arm swung out by +4 units along +X (scale 2 * length 2)
		Assert.assertEquals(initialX + 4.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);
		// Original rest-pose vertices remain untouched
		Assert.assertEquals(initialX, weaponSide[0].x, 1e-4f);
	}

	@Test
	public void testExactNameMatchingPlaybackControlsAndCloning() throws IOException {
		// Two meshes combined so animateMesh deforms vertices directly (easy to assert on clones too)
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int pos0Off = writeFloats(bin, new float[] { 0, 0, 0,  1, 0, 0,  0, 1, 0 });
		int pos1Off = writeFloats(bin, new float[] { 0, 0, 0,  1, 0, 0,  0, 0, 1 });
		int tWalkOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int vWalkOff = writeFloats(bin, new float[] { 0, 0, 0,  10, 0, 0 });
		int tIdleOff = writeFloats(bin, new float[] { 0.0f, 2.0f });
		int vIdleOff = writeFloats(bin, new float[] { 0, 0, 0,  0, 4, 0 });

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0, 1]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"PartA\", \"mesh\": 0},\n" +
				"    {\"name\": \"PartB\", \"mesh\": 1}\n" +
				"  ],\n" +
				"  \"meshes\": [\n" +
				"    {\"name\": \"MeshA\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]},\n" +
				"    {\"name\": \"MeshB\", \"primitives\": [{\"attributes\": {\"POSITION\": 1}, \"mode\": 4}]}\n" +
				"  ],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"Walk\",\n" +
				"      \"samplers\": [{\"input\": 2, \"output\": 3, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"Idle\",\n" +
				"      \"samplers\": [{\"input\": 4, \"output\": 5, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"samplers\": [{\"input\": 2, \"output\": 3, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 5, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + pos0Off + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + pos1Off + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + tWalkOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + vWalkOff + ", \"byteLength\": 24},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + tIdleOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + vIdleOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());

		// Unnamed animation must be excluded; exact-name matching only
		List<String> names = Arrays.asList(mesh.getAnimationNames());
		Assert.assertEquals(2, names.size());
		Assert.assertTrue(names.contains("Walk"));
		Assert.assertTrue(names.contains("Idle"));

		Assert.assertTrue(mesh.hasAnimation("Walk"));
		Assert.assertTrue(mesh.hasAnimation("Idle"));
		Assert.assertFalse(mesh.hasAnimation("walk"));
		Assert.assertFalse(mesh.hasAnimation("WALK"));
		Assert.assertFalse(mesh.hasAnimation("Walk "));
		Assert.assertFalse(mesh.hasAnimation(""));
		Assert.assertFalse(mesh.hasAnimation(null));

		Assert.assertEquals(1.0f, mesh.getAnimationDuration("Walk"), 1e-4f);
		Assert.assertEquals(2.0f, mesh.getAnimationDuration("Idle"), 1e-4f);
		Assert.assertEquals(0.0f, mesh.getAnimationDuration("walk"), 1e-4f);

		// Non-exact names must NOT start animation
		mesh.startAnimation("walk");
		Assert.assertFalse(mesh.hasActiveMeshAnimation());
		Assert.assertFalse(mesh.isAnimated());
		mesh.startAnimation(null);
		Assert.assertFalse(mesh.hasActiveMeshAnimation());

		float restX = mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[0].x;
		float restZ = mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[0].z;

		// Looping wrap-around (loop=true): t=1250ms wraps to 0.25s -> +2.5 X
		mesh.startAnimation("Walk", 1.0f, 1.0f, true);
		Assert.assertTrue(mesh.animateMesh(0L));
		Assert.assertTrue(mesh.animateMesh(1250L));
		Assert.assertEquals(restX + 2.5f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);
		Assert.assertEquals(restX, mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[0].x, 1e-4f);

		// Calling startAnimation again with the SAME clip preserves current animationTime (no reset)
		mesh.startAnimation("Walk", 2.0f, 1.0f, true);
		Assert.assertTrue(mesh.animateMesh(1350L)); // +0.1s * speed 2.0 = +0.2s -> 0.45s -> +4.5 X
		Assert.assertEquals(restX + 4.5f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);

		// Range = 0.5 blends halfway between rest pose and animated pose
		mesh.startAnimation("Walk", 1.0f, 0.5f, true);
		Assert.assertTrue(mesh.animateMesh(1350L)); // same worldTime, updated range -> 0.5 * 4.5 = 2.25 X
		Assert.assertEquals(restX + 2.25f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);

		// One-shot clamping (loop=false)
		mesh.stopAnimation();
		mesh.animateMesh(2000L); // restore rest
		mesh.startAnimation("Walk", 1.0f, 1.0f, false);
		mesh.animateMesh(3000L);
		mesh.animateMesh(5500L); // +2.5s clamped to 1.0s -> +10 X
		Assert.assertEquals(restX + 10.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);

		// Negative speed with loop=false starts at end (1.0s) and plays backward to 0.0s
		mesh.stopAnimation();
		mesh.animateMesh(6000L);
		mesh.startAnimation("Walk", -1.0f, 1.0f, false);
		mesh.animateMesh(7000L); // t=1.0s -> +10 X
		Assert.assertEquals(restX + 10.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);
		mesh.animateMesh(7250L); // t=0.75s -> +7.5 X
		Assert.assertEquals(restX + 7.5f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);
		mesh.animateMesh(9000L); // clamped to 0.0s -> restX
		Assert.assertEquals(restX, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);

		// Cloning mid-animation: clone inherits clean rest-pose vertices and animates independently
		mesh.startAnimation("Walk", 1.0f, 1.0f, false);
		mesh.animateMesh(10000L);
		mesh.animateMesh(10500L); // mesh is mid-animation at +5 X
		WWMesh clone = mesh.clone();
		Assert.assertSame("animationData shared", mesh.getAnimationData(), clone.getAnimationData());
		Assert.assertNotSame("behavior cloned", mesh.getBehaviors()[0], clone.getBehaviors()[0]);
		Assert.assertSame("mesh behavior owner", mesh, mesh.getBehaviors()[0].getOwner());
		Assert.assertSame("clone behavior owner", clone, clone.getBehaviors()[0].getOwner());
		Assert.assertNotSame("sideMeshPoints cloned", mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[0], clone.getSideMeshPoints(WWConstant.SIDE_TOP)[0]);
		Assert.assertEquals("clone rest vertex untouched", restX, clone.getSideMeshPoints(WWConstant.SIDE_TOP)[0].x, 1e-4f);

		clone.startAnimation("Idle", 1.0f, 1.0f, false);

		Assert.assertTrue("clone.animateMesh(0L) should return true", clone.animateMesh(0L));
		Assert.assertTrue("clone.animateMesh(1000L) should return true", clone.animateMesh(1000L)); // Idle at 1.0s (of 2.0s) -> +0 X, +2 Z (glTF Y -> MyWorld Z)

		Assert.assertEquals("mesh after clone anim", restX + 5.0f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).x, 1e-3f);
		Assert.assertEquals(restZ, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0).z, 1e-3f);

		Assert.assertEquals(restX, animatedSidePoint(clone, WWConstant.SIDE_TOP, 0).x, 1e-3f);
		Assert.assertEquals(restZ + 2.0f, animatedSidePoint(clone, WWConstant.SIDE_TOP, 0).z, 1e-3f);
	}

	@Test
	public void testAnimationNameStripsPipePrefixToSuffixOnly() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] { 0, 0, 0,  1, 0, 0,  0, 1, 0 });
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int transOff = writeFloats(bin, new float[] { 0, 0, 0,  4, 0, 0 });

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"name\": \"Part\", \"mesh\": 0}],\n" +
				"  \"meshes\": [{\"name\": \"Tri\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]}],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"CharacterArmature|Wave\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 2, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"Root|CharacterArmature|Run\",\n" +
				"      \"samplers\": [{\"input\": 1, \"output\": 2, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"CharacterArmature|\",\n" +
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
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + transOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());

		List<String> names = Arrays.asList(mesh.getAnimationNames());
		Assert.assertEquals(2, names.size());
		Assert.assertTrue(names.contains("Wave"));
		Assert.assertTrue(names.contains("Run"));

		Assert.assertTrue(mesh.hasAnimation("Wave"));
		Assert.assertTrue(mesh.hasAnimation("Run"));
		Assert.assertFalse(mesh.hasAnimation("CharacterArmature|Wave"));
		Assert.assertFalse(mesh.hasAnimation("Root|CharacterArmature|Run"));
		Assert.assertFalse(mesh.hasAnimation("wave"));

		mesh.startAnimation("CharacterArmature|Wave");
		Assert.assertFalse(mesh.hasActiveMeshAnimation());

		mesh.startAnimation("Wave");
		Assert.assertTrue(mesh.hasActiveMeshAnimation());
	}

	@Test
	public void testSizeScaleAppliesToRigidAnimation() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 0, 0,
				2, 0, 0,
				0, 2, 0
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int transOff = writeFloats(bin, new float[] {
				0, 0, 0,
				10, 0, 0
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"name\": \"Cube\", \"mesh\": 0}],\n" +
				"  \"meshes\": [{\"name\": \"Cube\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]}],\n" +
				"  \"animations\": [{\n" +
				"    \"name\": \"Slide\",\n" +
				"    \"samplers\": [{\"input\": 1, \"output\": 2, \"interpolation\": \"LINEAR\"}],\n" +
				"    \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"  }],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + transOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		mesh.size.scale(0.1f);
		mesh.startAnimation("Slide", 1.0f, 1.0f, false);

		WWMatrix m0 = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, m0, 0L);
		WWVector p0 = mesh.getMeshPoint(0);
		assertVectorEquals(-0.1f, 0.0f, -0.1f, p0, 1e-4f);
		assertVectorEquals(-0.1f, 0.0f, -0.1f, transformPoint(m0, p0), 1e-4f);

		WWMatrix mHalf = new WWMatrix();
		mesh.preAnimateModelMatrix(mesh, mHalf, 500L); // +5 unscaled -> +0.5 scaled
		assertVectorEquals(0.4f, 0.0f, -0.1f, transformPoint(mHalf, p0), 1e-3f);
	}

	@Test
	public void testSizeScaleAppliesToSkinnedAnimation() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 0, 0,
				2, 0, 0,
				0, 2, 0
		});
		int jointOff = bin.size();
		ByteBuffer jBuf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
		jBuf.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
		jBuf.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
		jBuf.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
		bin.write(jBuf.array());
		int weightOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,
				1, 0, 0, 0,
				1, 0, 0, 0
		});
		int ibmOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,
				0, 1, 0, 0,
				0, 0, 1, 0,
				0, 0, 0, 1
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int transOff = writeFloats(bin, new float[] {
				0, 0, 0,
				10, 0, 0
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"RootBone\"},\n" +
				"    {\"name\": \"SkinMesh\", \"mesh\": 0, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [0], \"inverseBindMatrices\": 3}],\n" +
				"  \"meshes\": [{\"name\": \"SkinMesh\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2}, \"mode\": 4}]}],\n" +
				"  \"animations\": [{\n" +
				"    \"name\": \"Shift\",\n" +
				"    \"samplers\": [{\"input\": 4, \"output\": 5, \"interpolation\": \"LINEAR\"}],\n" +
				"    \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"  }],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5121, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 1, \"type\": \"MAT4\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 5, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + jointOff + ", \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + weightOff + ", \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + ibmOff + ", \"byteLength\": 64},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + transOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		mesh.startAnimation("Shift", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.animateMesh(0L));
		Assert.assertTrue(mesh.animateMesh(500L)); // +5 X unscaled -> p0 moves from -1 to +4
		assertVectorEquals(4.0f, 0.0f, -1.0f, animatedMeshPoint(mesh, 0), 1e-3f);

		// Scaling right after animateMesh must immediately scale queried animated points
		mesh.size.scale(0.1f);
		assertVectorEquals(0.4f, 0.0f, -0.1f, animatedMeshPoint(mesh, 0), 1e-3f);
		assertVectorEquals(0.4f, 0.0f, -0.1f, animatedSidePoint(mesh, WWConstant.SIDE_TOP, 0), 1e-3f);

		// Subsequent animateMesh continues computing exact scaled deformed positions
		Assert.assertTrue(mesh.animateMesh(1000L)); // +10 X unscaled -> p0 moves from -1 to +9 -> scaled to +0.9
		assertVectorEquals(0.9f, 0.0f, -0.1f, animatedMeshPoint(mesh, 0), 1e-3f);
		assertVectorEquals(-0.1f, 0.0f, -0.1f, mesh.getMeshPoint(0), 1e-4f);
	}

	@Test
	public void testSkinnedAnimatedNormalsRotationBlendNonUniformScaleAndStop() throws IOException {
		// 2-joint skin with smooth normals:
		// v0: 100% joint 0, normal glTF (1/sqrt(2), 1/sqrt(2), 0)
		// v1: 100% joint 1, normal glTF (1, 0, 0)
		// v2: 50% joint 0 + 50% joint 1, normal glTF (0, 1, 0)
		float invSqrt2 = (float) (1.0 / Math.sqrt(2.0));
		float invSqrt3 = (float) (1.0 / Math.sqrt(3.0));
		float invSqrt5 = (float) (1.0 / Math.sqrt(5.0));
		float s45 = (float) Math.sin(Math.PI / 4.0);
		float c45 = (float) Math.cos(Math.PI / 4.0);

		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 0, 0,
				2, 0, 0,
				0, 2, 0
		});
		int normOff = writeFloats(bin, new float[] {
				invSqrt2, invSqrt2, 0,
				1, 0, 0,
				0, 1, 0
		});
		int jointOff = bin.size();
		bin.write(new byte[] {
				0, 0, 0, 0,
				1, 0, 0, 0,
				0, 1, 0, 0
		});
		int weightOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,
				1, 0, 0, 0,
				0.5f, 0.5f, 0, 0
		});
		int ibmOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, 0, 0, 1,
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, 0, 0, 1
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		// Joint 0: +90 deg around glTF X
		int rotXOff = writeFloats(bin, new float[] {
				0, 0, 0, 1,
				s45, 0, 0, c45
		});
		// Joint 1: +90 deg around glTF Z
		int rotZOff = writeFloats(bin, new float[] {
				0, 0, 0, 1,
				0, 0, s45, c45
		});
		// Joint 0: non-uniform scale (2, 1, 1)
		int scaleOff = writeFloats(bin, new float[] {
				1, 1, 1,
				2, 1, 1
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0, 1, 2]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Joint0\"},\n" +
				"    {\"name\": \"Joint1\"},\n" +
				"    {\"name\": \"SkinnedTri\", \"mesh\": 0, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [0, 1], \"inverseBindMatrices\": 4}],\n" +
				"  \"meshes\": [{\"name\": \"Tri\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"NORMAL\": 1, \"JOINTS_0\": 2, \"WEIGHTS_0\": 3}, \"mode\": 4}]}],\n" +
				"  \"animations\": [\n" +
				"    {\n" +
				"      \"name\": \"RotateBones\",\n" +
				"      \"samplers\": [\n" +
				"        {\"input\": 5, \"output\": 6, \"interpolation\": \"LINEAR\"},\n" +
				"        {\"input\": 5, \"output\": 7, \"interpolation\": \"LINEAR\"}\n" +
				"      ],\n" +
				"      \"channels\": [\n" +
				"        {\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"rotation\"}},\n" +
				"        {\"sampler\": 1, \"target\": {\"node\": 1, \"path\": \"rotation\"}}\n" +
				"      ]\n" +
				"    },\n" +
				"    {\n" +
				"      \"name\": \"NonUniformScale\",\n" +
				"      \"samplers\": [{\"input\": 5, \"output\": 8, \"interpolation\": \"LINEAR\"}],\n" +
				"      \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"scale\"}}]\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5121, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"MAT4\"},\n" +
				"    {\"bufferView\": 5, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 6, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 7, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 8, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + normOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + jointOff + ", \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + weightOff + ", \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + ibmOff + ", \"byteLength\": 128},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + rotXOff + ", \"byteLength\": 32},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + rotZOff + ", \"byteLength\": 32},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + scaleOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		Assert.assertNotNull(mesh.getAnimationData());
		Assert.assertTrue(mesh.getAnimationData().hasBindNormals);
		Assert.assertNull(mesh.getAnimatedVertexNormals());

		// Rest-pose normals before animation (glTF (x,y,z) -> MyWorld (x,-z,y))
		assertVectorEquals(invSqrt2, 0.0f, invSqrt2, mesh.getMeshNormal(0), 1e-4f);
		assertVectorEquals(1.0f, 0.0f, 0.0f, mesh.getMeshNormal(1), 1e-4f);
		assertVectorEquals(0.0f, 0.0f, 1.0f, mesh.getMeshNormal(2), 1e-4f);

		// 1) Bone rotation + 2-bone blend at t = 1.0s
		mesh.startAnimation("RotateBones", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.animateMesh(0L));
		Assert.assertTrue(mesh.animateMesh(1000L));
		Assert.assertNotNull(mesh.getAnimatedVertexNormals());

		// v0: R_x(+90) * (1/sqrt2, 1/sqrt2, 0) = (1/sqrt2, 0, 1/sqrt2) glTF -> (1/sqrt2, -1/sqrt2, 0) MyWorld
		assertVectorEquals(invSqrt2, -invSqrt2, 0.0f, animatedMeshNormal(mesh, 0), 1e-3f);
		assertVectorEquals(invSqrt2, -invSqrt2, 0.0f, animatedSideNormal(mesh, WWConstant.SIDE_TOP, 0), 1e-3f);
		// v1: R_z(+90) * (1, 0, 0) = (0, 1, 0) glTF -> (0, 0, 1) MyWorld
		assertVectorEquals(0.0f, 0.0f, 1.0f, animatedMeshNormal(mesh, 1), 1e-3f);
		// v2: cof(0.5*(R_x(+90) + R_z(+90))) * (0, 1, 0) = (-1/sqrt3, 1/sqrt3, 1/sqrt3) glTF -> (-1/sqrt3, -1/sqrt3, 1/sqrt3) MyWorld
		assertVectorEquals(-invSqrt3, -invSqrt3, invSqrt3, animatedMeshNormal(mesh, 2), 1e-3f);

		// Rest-pose normals must remain untouched during animation
		assertVectorEquals(invSqrt2, 0.0f, invSqrt2, mesh.getMeshNormal(0), 1e-4f);
		assertVectorEquals(1.0f, 0.0f, 0.0f, mesh.getMeshNormal(1), 1e-4f);

		// 2) Non-uniform bone scale (2, 1, 1) uses inverse-transpose (cofactor) on v0 normal
		mesh.startAnimation("NonUniformScale", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.animateMesh(2000L));
		Assert.assertTrue(mesh.animateMesh(3000L));
		// (1/sqrt2, 1/sqrt2, 0) -> (1/(2*sqrt2), 1/sqrt2, 0) normalized = (1/sqrt5, 2/sqrt5, 0) glTF -> (1/sqrt5, 0, 2/sqrt5) MyWorld
		assertVectorEquals(invSqrt5, 0.0f, 2.0f * invSqrt5, animatedMeshNormal(mesh, 0), 1e-3f);

		// 3) Stopping animation clears deformed normals and falls back to rest-pose normals
		mesh.stopAnimation();
		Assert.assertNull(mesh.getAnimatedVertexNormals());
		assertVectorEquals(invSqrt2, 0.0f, invSqrt2, animatedMeshNormal(mesh, 0), 1e-4f);
	}

	@Test
	public void testMultiMeshAnimatedNormalsDoubleSidedAndMixedPrimitives() throws IOException {
		// Node 0: doubleSided triangle with smooth normals, rotates +90 deg around glTF Y
		// Node 1: second triangle WITHOUT normals (mixed primitive fallback)
		float s45 = (float) Math.sin(Math.PI / 4.0);
		float c45 = (float) Math.cos(Math.PI / 4.0);

		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int pos0Off = writeFloats(bin, new float[] {
				0, 0, 0,
				1, 0, 0,
				0, 1, 0
		});
		int norm0Off = writeFloats(bin, new float[] {
				1, 0, 0,
				0, 0, 1,
				0, 1, 0
		});
		int pos1Off = writeFloats(bin, new float[] {
				2, 0, 0,
				3, 0, 0,
				2, 1, 0
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int rotYOff = writeFloats(bin, new float[] {
				0, 0, 0, 1,
				0, s45, 0, c45
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0, 1]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"DoubleSidedPart\", \"mesh\": 0},\n" +
				"    {\"name\": \"NoNormalsPart\", \"mesh\": 1}\n" +
				"  ],\n" +
				"  \"materials\": [\n" +
				"    {\"name\": \"DS\", \"doubleSided\": true},\n" +
				"    {\"name\": \"Plain\"}\n" +
				"  ],\n" +
				"  \"meshes\": [\n" +
				"    {\"name\": \"M0\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"NORMAL\": 1}, \"material\": 0, \"mode\": 4}]},\n" +
				"    {\"name\": \"M1\", \"primitives\": [{\"attributes\": {\"POSITION\": 2}, \"material\": 1, \"mode\": 4}]}\n" +
				"  ],\n" +
				"  \"animations\": [{\n" +
				"    \"name\": \"Spin\",\n" +
				"    \"samplers\": [{\"input\": 3, \"output\": 4, \"interpolation\": \"LINEAR\"}],\n" +
				"    \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"rotation\"}}]\n" +
				"  }],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC4\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + pos0Off + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + norm0Off + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + pos1Off + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + rotYOff + ", \"byteLength\": 32}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		WWMeshAnimationData data = mesh.getAnimationData();
		Assert.assertNotNull(data);
		Assert.assertFalse(data.canUseRigidMatrixFastPath);
		Assert.assertTrue(data.hasBindNormals);
		Assert.assertNotNull(data.meshNormalFlip);
		Assert.assertNotNull(data.sideNormalFlip);

		mesh.startAnimation("Spin", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.animateMesh(0L));
		Assert.assertTrue(mesh.animateMesh(1000L));

		// Node 0 front face: R_y(+90) maps glTF (1,0,0)->(0,0,-1) [MyWorld (0,1,0)],
		// (0,0,1)->(1,0,0) [MyWorld (1,0,0)], (0,1,0)->(0,1,0) [MyWorld (0,0,1)].
		assertVectorEquals(0.0f, 1.0f, 0.0f, animatedMeshNormal(mesh, 0), 1e-3f);
		assertVectorEquals(1.0f, 0.0f, 0.0f, animatedMeshNormal(mesh, 1), 1e-3f);
		assertVectorEquals(0.0f, 0.0f, 1.0f, animatedMeshNormal(mesh, 2), 1e-3f);

		// Node 0 back face (emitted as (i0, i2, i1) with negated normals)
		assertVectorEquals(0.0f, -1.0f, 0.0f, animatedMeshNormal(mesh, 3), 1e-3f);
		assertVectorEquals(0.0f, 0.0f, -1.0f, animatedMeshNormal(mesh, 4), 1e-3f);
		assertVectorEquals(-1.0f, 0.0f, 0.0f, animatedMeshNormal(mesh, 5), 1e-3f);
		assertVectorEquals(0.0f, -1.0f, 0.0f, animatedSideNormal(mesh, WWConstant.SIDE_TOP, 3), 1e-3f);

		// Node 1 (no normals) leaves (0,0,0) in deformedNormals so renderer falls back to flat face normals;
		// its per-side normals array is null while the combined meshNormals array has the flat face normal fallback.
		float[] deformedNormals = mesh.getAnimatedVertexNormals();
		Assert.assertNotNull(deformedNormals);
		for (int i = 6; i < 9; i++) {
			int vi = data.meshVertexMap[i];
			Assert.assertEquals(0.0f, deformedNormals[vi * 3], 1e-6f);
			Assert.assertEquals(0.0f, deformedNormals[vi * 3 + 1], 1e-6f);
			Assert.assertEquals(0.0f, deformedNormals[vi * 3 + 2], 1e-6f);
			assertVectorEquals(0.0f, -1.0f, 0.0f, animatedMeshNormal(mesh, i), 1e-4f);
		}
		Assert.assertFalse(mesh.getAnimatedSideMeshNormal(WWConstant.SIDE_BOTTOM, 0, new WWVector()));
	}

	@Test
	public void testAnimatedMeshWithoutNormalsLeavesDeformedNormalsNull() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 0, 0,
				2, 0, 0,
				0, 2, 0
		});
		int jointOff = bin.size();
		bin.write(new byte[] {
				0, 0, 0, 0,
				0, 0, 0, 0,
				0, 0, 0, 0
		});
		int weightOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,
				1, 0, 0, 0,
				1, 0, 0, 0
		});
		int ibmOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, 0, 0, 1
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int transOff = writeFloats(bin, new float[] {
				0, 0, 0,
				4, 0, 0
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Bone\"},\n" +
				"    {\"name\": \"Mesh\", \"mesh\": 0, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [0], \"inverseBindMatrices\": 3}],\n" +
				"  \"meshes\": [{\"name\": \"M\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2}, \"mode\": 4}]}],\n" +
				"  \"animations\": [{\n" +
				"    \"name\": \"Move\",\n" +
				"    \"samplers\": [{\"input\": 4, \"output\": 5, \"interpolation\": \"LINEAR\"}],\n" +
				"    \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"  }],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5121, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 1, \"type\": \"MAT4\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 5, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + jointOff + ", \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + weightOff + ", \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + ibmOff + ", \"byteLength\": 64},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + transOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		Assert.assertNotNull(mesh.getAnimationData());
		Assert.assertFalse(mesh.getAnimationData().hasBindNormals);

		mesh.startAnimation("Move", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.animateMesh(0L));
		Assert.assertTrue(mesh.animateMesh(500L));
		Assert.assertNull(mesh.getAnimatedVertexNormals());
		Assert.assertFalse(mesh.getAnimatedMeshNormal(0, new WWVector()));
	}

	@Test
	public void testAnimatedNormalsScaleInverselyWithNonUniformMeshSize() throws IOException {
		float invSqrt2 = (float) (1.0 / Math.sqrt(2.0));
		float invSqrt5 = (float) (1.0 / Math.sqrt(5.0));

		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeFloats(bin, new float[] {
				0, 0, 0,
				2, 0, 0,
				0, 2, 0
		});
		// glTF normal (0, 1/sqrt2, 1/sqrt2) -> MyWorld (0, -1/sqrt2, 1/sqrt2)
		int normOff = writeFloats(bin, new float[] {
				0, invSqrt2, invSqrt2,
				0, invSqrt2, invSqrt2,
				0, invSqrt2, invSqrt2
		});
		int jointOff = bin.size();
		bin.write(new byte[] {
				0, 0, 0, 0,
				0, 0, 0, 0,
				0, 0, 0, 0
		});
		int weightOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,
				1, 0, 0, 0,
				1, 0, 0, 0
		});
		int ibmOff = writeFloats(bin, new float[] {
				1, 0, 0, 0,  0, 1, 0, 0,  0, 0, 1, 0,  0, 0, 0, 1
		});
		int timeOff = writeFloats(bin, new float[] { 0.0f, 1.0f });
		int transOff = writeFloats(bin, new float[] {
				0, 0, 0,
				4, 0, 0
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Bone\"},\n" +
				"    {\"name\": \"Mesh\", \"mesh\": 0, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [0], \"inverseBindMatrices\": 4}],\n" +
				"  \"meshes\": [{\"name\": \"M\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"NORMAL\": 1, \"JOINTS_0\": 2, \"WEIGHTS_0\": 3}, \"mode\": 4}]}],\n" +
				"  \"animations\": [{\n" +
				"    \"name\": \"Shift\",\n" +
				"    \"samplers\": [{\"input\": 5, \"output\": 6, \"interpolation\": \"LINEAR\"}],\n" +
				"    \"channels\": [{\"sampler\": 0, \"target\": {\"node\": 0, \"path\": \"translation\"}}]\n" +
				"  }],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5121, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 4, \"componentType\": 5126, \"count\": 1, \"type\": \"MAT4\"},\n" +
				"    {\"bufferView\": 5, \"componentType\": 5126, \"count\": 2, \"type\": \"SCALAR\"},\n" +
				"    {\"bufferView\": 6, \"componentType\": 5126, \"count\": 2, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + normOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + jointOff + ", \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + weightOff + ", \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + ibmOff + ", \"byteLength\": 64},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + timeOff + ", \"byteLength\": 8},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + transOff + ", \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGlbIntoMesh(json, bin.toByteArray());
		mesh.startAnimation("Shift", 1.0f, 1.0f, false);
		Assert.assertTrue(mesh.animateMesh(0L));
		assertVectorEquals(0.0f, -invSqrt2, invSqrt2, animatedMeshNormal(mesh, 0), 1e-3f);

		// Stretch Z by 2x -> inverse-transpose scales normal Z by 0.5x -> (0, -2/sqrt5, 1/sqrt5)
		mesh.size.z *= 2.0f;
		assertVectorEquals(0.0f, -2.0f * invSqrt5, invSqrt5, animatedMeshNormal(mesh, 0), 1e-3f);

		// Subsequent animateMesh bakes the inverse scale directly into deformedNormals
		Assert.assertTrue(mesh.animateMesh(500L));
		assertVectorEquals(0.0f, -2.0f * invSqrt5, invSqrt5, animatedMeshNormal(mesh, 0), 1e-3f);
		float[] deformedNormals = mesh.getAnimatedVertexNormals();
		Assert.assertNotNull(deformedNormals);
		Assert.assertEquals(0.0f, deformedNormals[0], 1e-3f);
		Assert.assertEquals(-2.0f * invSqrt5, deformedNormals[1], 1e-3f);
		Assert.assertEquals(invSqrt5, deformedNormals[2], 1e-3f);
	}

	private static WWMesh loadGlbIntoMesh(String json, byte[] binData) throws IOException {
		File tempFile = File.createTempFile("meshAnimTest", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, binData));
		}
		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath());
		return mesh;
	}

	private static int writeFloats(ByteArrayOutputStream out, float[] values) throws IOException {
		int offset = out.size();
		ByteBuffer buf = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (float v : values) {
			buf.putFloat(v);
		}
		out.write(buf.array());
		return offset;
	}

	private static byte[] packageGLB(String json, byte[] binData) throws IOException {
		byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
		int jsonPad = (4 - (jsonBytes.length % 4)) % 4;
		int jsonChunkLen = jsonBytes.length + jsonPad;

		int binPad = (4 - (binData.length % 4)) % 4;
		int binChunkLen = binData.length + binPad;

		int totalLen = 12 + 8 + jsonChunkLen + 8 + binChunkLen;
		ByteBuffer glb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN);
		glb.putInt(0x46546C67); // "glTF"
		glb.putInt(2);
		glb.putInt(totalLen);

		glb.putInt(jsonChunkLen);
		glb.putInt(0x4E4F534A); // "JSON"
		glb.put(jsonBytes);
		for (int i = 0; i < jsonPad; i++) {
			glb.put((byte) 0x20);
		}

		glb.putInt(binChunkLen);
		glb.putInt(0x004E4942); // "BIN\0"
		glb.put(binData);
		for (int i = 0; i < binPad; i++) {
			glb.put((byte) 0x00);
		}
		return glb.array();
	}

	private static WWVector transformPoint(WWMatrix mat, WWVector p) {
		float[] m = mat.m;
		float x = m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12];
		float y = m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13];
		float z = m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14];
		return new WWVector(x, y, z);
	}

	private static WWVector animatedSidePoint(WWMesh mesh, int side, int index) {
		WWVector out = new WWVector();
		Assert.assertTrue(mesh.getAnimatedSideMeshPoint(side, index, out));
		return out;
	}

	private static WWVector animatedMeshPoint(WWMesh mesh, int index) {
		WWVector out = new WWVector();
		Assert.assertTrue(mesh.getAnimatedMeshPoint(index, out));
		return out;
	}

	private static WWVector animatedSideNormal(WWMesh mesh, int side, int index) {
		WWVector out = new WWVector();
		Assert.assertTrue(mesh.getAnimatedSideMeshNormal(side, index, out));
		return out;
	}

	private static WWVector animatedMeshNormal(WWMesh mesh, int index) {
		WWVector out = new WWVector();
		Assert.assertTrue(mesh.getAnimatedMeshNormal(index, out));
		return out;
	}

	private static void assertVectorEquals(float ex, float ey, float ez, WWVector actual, float tol) {
		Assert.assertNotNull(actual);
		Assert.assertEquals("x mismatch", ex, actual.x, tol);
		Assert.assertEquals("y mismatch", ey, actual.y, tol);
		Assert.assertEquals("z mismatch", ez, actual.z, tol);
	}
}
