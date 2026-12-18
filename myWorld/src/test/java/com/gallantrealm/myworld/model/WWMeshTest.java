package com.gallantrealm.myworld.model;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;
import org.junit.Assert;
import org.junit.Test;

public class WWMeshTest {

	@Test
	public void testMeshCreation() {
		WWMesh mesh = new WWMesh(2.0f, 4.0f, 1.0f);
		Assert.assertEquals(2.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(4.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(1.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testSetMeshPoints() {
		WWMesh mesh = new WWMesh(2.0f, 2.0f, 2.0f);
		WWVector[] points = new WWVector[] {
				new WWVector(0.0f, 0.0f, 0.0f),
				new WWVector(1.0f, 0.0f, 0.0f),
				new WWVector(0.0f, 1.0f, 1.0f)
		};
		mesh.setMeshPoints(points);
		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(3, mesh.getMeshPoints().length);

		WWVector pt = mesh.getMeshPoint(2);
		Assert.assertNotNull(pt);
		Assert.assertEquals(0.0f, pt.x, 1e-3f);
		Assert.assertEquals(1.0f, pt.y, 1e-3f);
		Assert.assertEquals(1.0f, pt.z, 1e-3f);
	}

	@Test
	public void testClone() {
		WWMesh mesh = new WWMesh(2.0f, 2.0f, 2.0f);
		WWVector[] points = new WWVector[] {
				new WWVector(1.0f, 2.0f, 3.0f)
		};
		mesh.setMeshPoints(points);

		WWMesh clone = mesh.clone();
		WWVector clonePt = clone.getMeshPoint(0);
		Assert.assertNotNull(clonePt);
		Assert.assertEquals(1.0f, clonePt.x, 1e-3f);
		Assert.assertEquals(2.0f, clonePt.y, 1e-3f);
		Assert.assertEquals(3.0f, clonePt.z, 1e-3f);
	}

	@Test
	public void testSerialization() throws IOException {
		WWMesh mesh = new WWMesh(2.0f, 2.0f, 2.0f);
		WWVector[] points = new WWVector[] {
				new WWVector(0.1f, 0.2f, 0.3f)
		};
		mesh.setMeshPoints(points);

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		DataOutputStreamX os = new DataOutputStreamX(baos);
		mesh.send(os);
		os.flush();

		ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
		DataInputStreamX is = new DataInputStreamX(bais);
		WWMesh restored = new WWMesh();
		restored.receive(is);

		WWVector restoredPt = restored.getMeshPoint(0);
		Assert.assertNotNull(restoredPt);
		Assert.assertEquals(0.1f, restoredPt.x, 1e-3f);
		Assert.assertEquals(0.2f, restoredPt.y, 1e-3f);
		Assert.assertEquals(0.3f, restoredPt.z, 1e-3f);
	}

	@Test
	public void testPenetration() {
		WWMesh mesh = new WWMesh(2.0f, 2.0f, 2.0f);
		WWVector point = new WWVector(0.0f, 0.0f, 0.0f);
		WWVector pos = new WWVector(0.0f, 0.0f, 0.0f);
		WWQuaternion rot = new WWQuaternion();
		WWVector temp = new WWVector();
		WWVector pen = new WWVector();
		mesh.getPenetration(point, pos, rot, 0L, temp, pen);
		Assert.assertFalse(pen.x == 0.0f && pen.y == 0.0f && pen.z == 0.0f);
	}

	@Test
	public void testLoadMeshFromGLBSuccess() throws IOException {
		float[][] verts = new float[][] {
				{ -1.0f, -1.0f, 0.0f },
				{  1.0f, -1.0f, 0.0f },
				{ -1.0f,  1.0f, 0.5f },
				{  1.0f,  1.0f, 0.5f }
		};
		byte[] glbData = createSampleGLB("TestMesh", verts);
		File tempFile = File.createTempFile("testMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "TestMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(4, mesh.getMeshPoints().length);
		WWVector p0 = mesh.getMeshPoint(0);
		Assert.assertNotNull(p0);
		Assert.assertEquals(-1.0f, p0.x, 1e-3f);
		Assert.assertEquals(0.25f, p0.y, 1e-3f);
		Assert.assertEquals(-1.0f, p0.z, 1e-3f);

		WWVector p3 = mesh.getMeshPoint(3);
		Assert.assertNotNull(p3);
		Assert.assertEquals(1.0f, p3.x, 1e-3f);
		Assert.assertEquals(-0.25f, p3.y, 1e-3f);
		Assert.assertEquals(1.0f, p3.z, 1e-3f);
		Assert.assertEquals(2.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(0.5f, mesh.size.y, 1e-3f);
		Assert.assertEquals(2.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBNonExistentMesh() throws IOException {
		float[][] verts = new float[][] {
				{ -1.0f, -1.0f, 0.0f },
				{  1.0f, -1.0f, 0.0f },
				{ -1.0f,  1.0f, 0.5f },
				{  1.0f,  1.0f, 0.5f }
		};
		byte[] glbData = createSampleGLB("TestMesh", verts);
		File tempFile = File.createTempFile("testMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "NonExistentMesh");

		Assert.assertNull(mesh.getMeshPoints());
	}

	@Test
	public void testLoadMeshFromGLBModeDefault() throws IOException {
		float[][] verts = new float[][] {
				{ -1.0f, -1.0f, 0.0f },
				{  1.0f, -1.0f, 0.0f },
				{ -1.0f,  1.0f, 0.5f }
		};
		// mode is omitted, so defaults to 4 (GL_TRIANGLES)
		byte[] glbData = createSampleGLB("TestMesh", verts, null, null);
		File tempFile = File.createTempFile("testMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "TestMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(3, mesh.getMeshPoints().length);
	}

	@Test
	public void testLoadMeshFromGLBModeTriangles() throws IOException {
		float[][] verts = new float[][] {
				{ -1.0f, -1.0f, 0.0f },
				{  1.0f, -1.0f, 0.0f },
				{ -1.0f,  1.0f, 0.5f }
		};
		// mode is explicitly 4 (GL_TRIANGLES)
		byte[] glbData = createSampleGLB("TestMesh", verts, 4, null);
		File tempFile = File.createTempFile("testMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "TestMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(3, mesh.getMeshPoints().length);
	}

	@Test
	public void testLoadMeshFromGLBModeNonTriangles() throws IOException {
		float[][] verts = new float[][] {
				{ -1.0f, -1.0f, 0.0f },
				{  1.0f, -1.0f, 0.0f },
				{ -1.0f,  1.0f, 0.5f }
		};
		// mode is 5 (TRIANGLE_STRIP), which is not mode 4
		byte[] glbData = createSampleGLB("TestMesh", verts, 5, null);
		File tempFile = File.createTempFile("testMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "TestMesh");

		Assert.assertNull(mesh.getMeshPoints());
	}

	@Test
	public void testLoadMeshFromGLBWithIndices() throws IOException {
		float[][] verts = new float[][] {
				{ 0.0f, 0.0f, 0.0f }, // v0
				{ 1.0f, 0.0f, 0.0f }, // v1
				{ 0.0f, 1.0f, 0.0f }, // v2
				{ 1.0f, 1.0f, 0.0f }  // v3
		};
		// Indexed triangles: (v0, v2, v1) and (v1, v2, v3)
		short[] indices = new short[] { 0, 2, 1, 1, 2, 3 };
		byte[] glbData = createSampleGLB("TestMesh", verts, 4, indices);
		File tempFile = File.createTempFile("testMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "TestMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(6, mesh.getMeshPoints().length);
		// Triangle 1: v0, v2, v1
		Assert.assertEquals(-0.5f, mesh.getMeshPoint(0).x, 1e-3f); // v0
		Assert.assertEquals(-0.5f, mesh.getMeshPoint(1).x, 1e-3f); // v2
		Assert.assertEquals(0.5f, mesh.getMeshPoint(1).z, 1e-3f);  // v2.z (was Y=1 in glTF, now Z=0.5 in MyWorld)
		Assert.assertEquals(0.5f, mesh.getMeshPoint(2).x, 1e-3f);  // v1
		// Triangle 2: v1, v2, v3
		Assert.assertEquals(0.5f, mesh.getMeshPoint(3).x, 1e-3f);  // v1
		Assert.assertEquals(-0.5f, mesh.getMeshPoint(4).x, 1e-3f); // v2
		Assert.assertEquals(0.5f, mesh.getMeshPoint(5).x, 1e-3f);  // v3
		Assert.assertEquals(0.5f, mesh.getMeshPoint(5).z, 1e-3f);  // v3.z
	}

	@Test
	public void testLoadMeshFromGLBMultiplePrimitives() throws IOException {
		float[][] p0Verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		short[] p0Indices = new short[] { 0, 1, 2 };

		float[][] p1Verts = new float[][] { { 2, 0, 0 }, { 3, 0, 0 }, { 2, 1, 0 } };
		short[] p1Indices = new short[] { 0, 1, 2 };

		float[][] p2Verts = new float[][] { { 4, 0, 0 }, { 5, 0, 0 }, { 4, 1, 0 } };
		short[] p2Indices = new short[] { 0, 1, 2 };

		byte[] glbData = createMultiPrimitiveGLB("Goldfish_01_Cube.058_1",
				new float[][][] { p0Verts, p1Verts, p2Verts },
				new short[][] { p0Indices, p1Indices, p2Indices });

		File tempFile = File.createTempFile("multiPrimMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "Goldfish_01_Cube.058_1");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(9, mesh.getMeshPoints().length);
		// Prim 0
		Assert.assertEquals(-2.5f, mesh.getMeshPoint(0).x, 1e-3f);
		// Prim 1
		Assert.assertEquals(-0.5f, mesh.getMeshPoint(3).x, 1e-3f);
		// Prim 2
		Assert.assertEquals(1.5f, mesh.getMeshPoint(6).x, 1e-3f);

		// Test separate side mesh points
		Assert.assertNotNull(mesh.getSideMeshPoints(WWConstant.SIDE_TOP));
		Assert.assertEquals(3, mesh.getSideMeshPoints(WWConstant.SIDE_TOP).length);
		Assert.assertEquals(-2.5f, mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[0].x, 1e-3f);

		Assert.assertNotNull(mesh.getSideMeshPoints(WWConstant.SIDE_BOTTOM));
		Assert.assertEquals(3, mesh.getSideMeshPoints(WWConstant.SIDE_BOTTOM).length);
		Assert.assertEquals(-0.5f, mesh.getSideMeshPoints(WWConstant.SIDE_BOTTOM)[0].x, 1e-3f);

		Assert.assertNotNull(mesh.getSideMeshPoints(WWConstant.SIDE_SIDE1));
		Assert.assertEquals(3, mesh.getSideMeshPoints(WWConstant.SIDE_SIDE1).length);
		Assert.assertEquals(1.5f, mesh.getSideMeshPoints(WWConstant.SIDE_SIDE1)[0].x, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBWithMaterials() throws IOException {
		float[][] p0Verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		short[] p0Indices = new short[] { 0, 1, 2 };

		float[][] p1Verts = new float[][] { { 2, 0, 0 }, { 3, 0, 0 }, { 2, 1, 0 } };
		short[] p1Indices = new short[] { 0, 1, 2 };

		float[][] colors = new float[][] {
				{ 1.0f, 0.0f, 0.0f, 1.0f }, // Red
				{ 0.0f, 1.0f, 0.0f, 1.0f }  // Green
		};

		byte[] glbData = createMultiPrimitiveGLB("MatMesh",
				new float[][][] { p0Verts, p1Verts },
				new short[][] { p0Indices, p1Indices },
				colors);

		File tempFile = File.createTempFile("matMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "MatMesh");

		WWColor colorTop = mesh.getColor(WWConstant.SIDE_TOP);
		Assert.assertNotNull(colorTop);
		Assert.assertEquals(1.0f, colorTop.getRed(), 1e-3f);
		Assert.assertEquals(0.0f, colorTop.getGreen(), 1e-3f);
		Assert.assertEquals(0.0f, colorTop.getBlue(), 1e-3f);

		WWColor colorBottom = mesh.getColor(WWConstant.SIDE_BOTTOM);
		Assert.assertNotNull(colorBottom);
		Assert.assertEquals(0.0f, colorBottom.getRed(), 1e-3f);
		Assert.assertEquals(1.0f, colorBottom.getGreen(), 1e-3f);
		Assert.assertEquals(0.0f, colorBottom.getBlue(), 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBWithExtendedMaterialAttributes() throws IOException {
		float[][] p0Verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		short[] p0Indices = new short[] { 0, 1, 2 };

		String materialsJson = "  \"materials\": [\n" +
				"    {\n" +
				"      \"name\": \"ShinyEmissive\",\n" +
				"      \"pbrMetallicRoughness\": {\n" +
				"        \"baseColorFactor\": [1, 0.5, 0.2, 0.4],\n" +
				"        \"roughnessFactor\": 0.1\n" +
				"      },\n" +
				"      \"emissiveFactor\": [0.5, 0.5, 0.0],\n" +
				"      \"alphaMode\": \"BLEND\"\n" +
				"    }\n" +
				"  ],\n";

		byte[] glbData = createCustomGLB("ExtMatMesh", new float[][][] { p0Verts }, new short[][] { p0Indices }, materialsJson);

		File tempFile = File.createTempFile("extMatMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "ExtMatMesh");

		Assert.assertEquals(0.9f, mesh.getShininess(WWConstant.SIDE_TOP), 1e-3f);
		Assert.assertTrue(mesh.isFullBright(WWConstant.SIDE_TOP));
		Assert.assertEquals(0.6f, mesh.getTransparency(WWConstant.SIDE_TOP), 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBWithNodeTransform() throws IOException {
		float[][] p0Verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		short[] p0Indices = new short[] { 0, 1, 2 };

		String nodesJson = "  \"nodes\": [\n" +
				"    {\"name\": \"RootNode\", \"children\": [1]},\n" +
				"    {\"name\": \"TransformedMeshNode\", \"mesh\": 0, \"translation\": [10.0, 0.0, 0.0], \"scale\": [2.0, 2.0, 2.0]}\n" +
				"  ],\n";

		byte[] glbData = createCustomGLBWithNodes("NodeMesh", new float[][][] { p0Verts }, new short[][] { p0Indices }, nodesJson);

		File tempFile = File.createTempFile("nodeMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "NodeMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(3, mesh.getMeshPoints().length);
		// Vertices after TRS scale 2.0 & translate 10.0 on X:
		// Raw: v0=(0,0,0), v1=(1,0,0), v2=(0,1,0)
		// Transformed glTF: v0=(10,0,0), v1=(12,0,0), v2=(10,2,0)
		// MyWorld: v0=(10,0,0), v1=(12,0,0), v2=(10,0,2)
		// Centered around center=(11,0,1):
		// v0=(-1,0,-1), v1=(1,0,-1), v2=(-1,0,1)
		Assert.assertEquals(-1.0f, mesh.getMeshPoint(0).x, 1e-3f);
		Assert.assertEquals(0.0f, mesh.getMeshPoint(0).y, 1e-3f);
		Assert.assertEquals(-1.0f, mesh.getMeshPoint(0).z, 1e-3f);

		Assert.assertEquals(1.0f, mesh.getMeshPoint(1).x, 1e-3f);

		Assert.assertEquals(-1.0f, mesh.getMeshPoint(2).x, 1e-3f);
		Assert.assertEquals(1.0f, mesh.getMeshPoint(2).z, 1e-3f);

		Assert.assertEquals(2.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(0.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(2.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBWithNodeRotationAndScientificNotation() throws IOException {
		float[][] p0Verts = new float[][] {
				{ 0, 0, 0 }, { 100, 0, 0 }, { 0, 200, 0 },
				{ 0, 0, 0 }, { 0, 200, 0 }, { 0, 0, 300 }
		};
		short[] p0Indices = new short[] { 0, 1, 2, 3, 4, 5 };

		String nodesJson = "  \"nodes\": [\n" +
				"    {\"name\": \"RootNode\", \"children\": [1], \"rotation\": [-0.7071067811865475, 6.123233995736766e-17, -6.123233995736766e-17, 0.7071067811865476], \"scale\": [1.0e-2, 1.0e-2, 1.0e-2]},\n" +
				"    {\"name\": \"ChildMeshNode\", \"mesh\": 0, \"translation\": [1.5e-4, -2.5e-4, 3.5e-4]}\n" +
				"  ],\n";

		byte[] glbData = createCustomGLBWithNodes("SciNodeMesh", new float[][][] { p0Verts }, new short[][] { p0Indices }, nodesJson);

		File tempFile = File.createTempFile("sciNodeMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "SciNodeMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(6, mesh.getMeshPoints().length);
		Assert.assertEquals(1.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(2.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(3.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBWithParentNonUniformScaleAndChildRotation() throws IOException {
		float[][] p0Verts = new float[][] {
				{ 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 },
				{ 0, 0, 0 }, { 0, 1, 0 }, { 0, 0, 1 }
		};
		short[] p0Indices = new short[] { 0, 1, 2, 3, 4, 5 };

		String nodesJson = "  \"nodes\": [\n" +
				"    {\"name\": \"ParentScale\", \"children\": [1], \"scale\": [2.0, 3.0, 4.0]},\n" +
				"    {\"name\": \"ChildRotate\", \"mesh\": 0, \"rotation\": [0, 0, 0.7071068, 0.7071068]}\n" +
				"  ],\n";

		byte[] glbData = createCustomGLBWithNodes("HierarchyMesh", new float[][][] { p0Verts }, new short[][] { p0Indices }, nodesJson);

		File tempFile = File.createTempFile("hierarchyMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "HierarchyMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(2.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(4.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(3.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBWithNodeMatrix() throws IOException {
		float[][] p0Verts = new float[][] {
				{ 0, 0, 0 }, { 2, 0, 0 }, { 0, 3, 0 },
				{ 0, 0, 0 }, { 0, 3, 0 }, { 0, 0, 4 }
		};
		short[] p0Indices = new short[] { 0, 1, 2, 3, 4, 5 };

		String nodesJson = "  \"nodes\": [\n" +
				"    {\"name\": \"MatrixNode\", \"mesh\": 0, \"matrix\": [1, 0, 0, 0, 0, 6.123234e-17, -1, 0, 0, 1, 6.123234e-17, 0, 5, 6, 7, 1]}\n" +
				"  ],\n";

		byte[] glbData = createCustomGLBWithNodes("MatrixMesh", new float[][][] { p0Verts }, new short[][] { p0Indices }, nodesJson);

		File tempFile = File.createTempFile("matrixMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "MatrixMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(2.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(3.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(4.0f, mesh.size.z, 1e-3f);
	}

	private byte[] createCustomGLBWithNodes(String meshName, float[][][] primVerts, short[][] primIndices, String customNodesJson) {
		int numPrims = primVerts.length;
		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();

		StringBuilder primsJson = new StringBuilder("[");
		StringBuilder accessorsJson = new StringBuilder();
		StringBuilder bufferViewsJson = new StringBuilder();

		int accessorIndex = 0;
		int bufferViewIndex = 0;
		int byteOffset = 0;

		for (int p = 0; p < numPrims; p++) {
			float[][] verts = primVerts[p];
			short[] indices = primIndices[p];

			int posBinLen = verts.length * 3 * 4;
			ByteBuffer posBuf = ByteBuffer.allocate(posBinLen).order(ByteOrder.LITTLE_ENDIAN);
			for (float[] v : verts) {
				posBuf.putFloat(v[0]);
				posBuf.putFloat(v[1]);
				posBuf.putFloat(v[2]);
			}
			try { baosBin.write(posBuf.array()); } catch (IOException e) {}

			if (bufferViewIndex > 0) bufferViewsJson.append(",\n");
			bufferViewsJson.append("    {\"buffer\": 0, \"byteOffset\": ").append(byteOffset).append(", \"byteLength\": ").append(posBinLen).append("}");
			int posBufViewIndex = bufferViewIndex++;
			byteOffset += posBinLen;

			if (accessorIndex > 0) accessorsJson.append(",\n");
			accessorsJson.append("    {\"bufferView\": ").append(posBufViewIndex).append(", \"byteOffset\": 0, \"componentType\": 5126, \"count\": ").append(verts.length).append(", \"type\": \"VEC3\"}");
			int posAccessorIndex = accessorIndex++;

			int indBinLen = indices.length * 2;
			ByteBuffer indBuf = ByteBuffer.allocate(indBinLen).order(ByteOrder.LITTLE_ENDIAN);
			for (short idx : indices) {
				indBuf.putShort(idx);
			}
			try { baosBin.write(indBuf.array()); } catch (IOException e) {}

			bufferViewsJson.append(",\n");
			bufferViewsJson.append("    {\"buffer\": 0, \"byteOffset\": ").append(byteOffset).append(", \"byteLength\": ").append(indBinLen).append("}");
			int indBufViewIndex = bufferViewIndex++;
			byteOffset += indBinLen;

			accessorsJson.append(",\n");
			accessorsJson.append("    {\"bufferView\": ").append(indBufViewIndex).append(", \"byteOffset\": 0, \"componentType\": 5123, \"count\": ").append(indices.length).append(", \"type\": \"SCALAR\"}");
			int indAccessorIndex = accessorIndex++;

			if (p > 0) primsJson.append(",\n");
			primsJson.append("        {\n")
					.append("          \"attributes\": {\"POSITION\": ").append(posAccessorIndex).append("},\n")
					.append("          \"indices\": ").append(indAccessorIndex).append(", \"material\": ").append(p).append(",\n")
					.append("          \"mode\": 4\n")
					.append("        }");
		}
		primsJson.append("]");

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				(customNodesJson != null ? customNodesJson : "") +
				"  \"meshes\": [\n" +
				"    {\n" +
				"      \"name\": \"" + meshName + "\",\n" +
				"      \"primitives\": " + primsJson + "\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				accessorsJson + "\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				bufferViewsJson + "\n" +
				"  ]\n" +
				"}";

		byte[] jsonRaw = json.getBytes(StandardCharsets.UTF_8);
		byte[] binData = baosBin.toByteArray();

		int jsonLen = jsonRaw.length;
		int jsonPadding = (4 - (jsonLen % 4)) % 4;
		int jsonChunkLen = jsonLen + jsonPadding;

		int binLen = binData.length;
		int binPadding = (4 - (binLen % 4)) % 4;
		int binChunkLen = binLen + binPadding;

		int totalLength = 12 + 8 + jsonChunkLen + 8 + binChunkLen;

		ByteBuffer glb = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN);
		glb.putInt(0x46546C67);
		glb.putInt(2);
		glb.putInt(totalLength);

		glb.putInt(jsonChunkLen);
		glb.putInt(0x4E4F534A);
		glb.put(jsonRaw);
		for (int i = 0; i < jsonPadding; i++) {
			glb.put((byte) 0x20);
		}

		glb.putInt(binChunkLen);
		glb.putInt(0x004E4942);
		glb.put(binData);
		for (int i = 0; i < binPadding; i++) {
			glb.put((byte) 0x00);
		}

		return glb.array();
	}

	private byte[] createCustomGLB(String meshName, float[][][] primVerts, short[][] primIndices, String customMaterialsJson) {
		int numPrims = primVerts.length;
		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();

		StringBuilder primsJson = new StringBuilder("[");
		StringBuilder accessorsJson = new StringBuilder();
		StringBuilder bufferViewsJson = new StringBuilder();

		int accessorIndex = 0;
		int bufferViewIndex = 0;
		int byteOffset = 0;

		for (int p = 0; p < numPrims; p++) {
			float[][] verts = primVerts[p];
			short[] indices = primIndices[p];

			int posBinLen = verts.length * 3 * 4;
			ByteBuffer posBuf = ByteBuffer.allocate(posBinLen).order(ByteOrder.LITTLE_ENDIAN);
			for (float[] v : verts) {
				posBuf.putFloat(v[0]);
				posBuf.putFloat(v[1]);
				posBuf.putFloat(v[2]);
			}
			try { baosBin.write(posBuf.array()); } catch (IOException e) {}

			if (bufferViewIndex > 0) bufferViewsJson.append(",\n");
			bufferViewsJson.append("    {\"buffer\": 0, \"byteOffset\": ").append(byteOffset).append(", \"byteLength\": ").append(posBinLen).append("}");
			int posBufViewIndex = bufferViewIndex++;
			byteOffset += posBinLen;

			if (accessorIndex > 0) accessorsJson.append(",\n");
			accessorsJson.append("    {\"bufferView\": ").append(posBufViewIndex).append(", \"byteOffset\": 0, \"componentType\": 5126, \"count\": ").append(verts.length).append(", \"type\": \"VEC3\"}");
			int posAccessorIndex = accessorIndex++;

			int indBinLen = indices.length * 2;
			ByteBuffer indBuf = ByteBuffer.allocate(indBinLen).order(ByteOrder.LITTLE_ENDIAN);
			for (short idx : indices) {
				indBuf.putShort(idx);
			}
			try { baosBin.write(indBuf.array()); } catch (IOException e) {}

			bufferViewsJson.append(",\n");
			bufferViewsJson.append("    {\"buffer\": 0, \"byteOffset\": ").append(byteOffset).append(", \"byteLength\": ").append(indBinLen).append("}");
			int indBufViewIndex = bufferViewIndex++;
			byteOffset += indBinLen;

			accessorsJson.append(",\n");
			accessorsJson.append("    {\"bufferView\": ").append(indBufViewIndex).append(", \"byteOffset\": 0, \"componentType\": 5123, \"count\": ").append(indices.length).append(", \"type\": \"SCALAR\"}");
			int indAccessorIndex = accessorIndex++;

			if (p > 0) primsJson.append(",\n");
			primsJson.append("        {\n")
					.append("          \"attributes\": {\"POSITION\": ").append(posAccessorIndex).append("},\n")
					.append("          \"indices\": ").append(indAccessorIndex).append(", \"material\": ").append(p).append(",\n")
					.append("          \"mode\": 4\n")
					.append("        }");
		}
		primsJson.append("]");

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				(customMaterialsJson != null ? customMaterialsJson : "") +
				"  \"meshes\": [\n" +
				"    {\n" +
				"      \"name\": \"" + meshName + "\",\n" +
				"      \"primitives\": " + primsJson + "\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				accessorsJson + "\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				bufferViewsJson + "\n" +
				"  ]\n" +
				"}";

		byte[] binData = baosBin.toByteArray();
		byte[] jsonRaw = json.getBytes(StandardCharsets.UTF_8);
		int jsonPadding = (4 - (jsonRaw.length % 4)) % 4;
		int jsonChunkLen = jsonRaw.length + jsonPadding;

		int binPadding = (4 - (binData.length % 4)) % 4;
		int binChunkLen = binData.length + binPadding;

		int totalLength = 12 + (8 + jsonChunkLen) + (8 + binChunkLen);

		ByteBuffer glb = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN);
		glb.putInt(0x46546C67);
		glb.putInt(2);
		glb.putInt(totalLength);

		glb.putInt(jsonChunkLen);
		glb.putInt(0x4E4F534A);
		glb.put(jsonRaw);
		for (int i = 0; i < jsonPadding; i++) {
			glb.put((byte) 0x20);
		}

		glb.putInt(binChunkLen);
		glb.putInt(0x004E4942);
		glb.put(binData);
		for (int i = 0; i < binPadding; i++) {
			glb.put((byte) 0x00);
		}

		return glb.array();
	}

	@Test
	public void testLoadMeshFromGLBMax14Primitives() throws IOException {
		int numPrims = 16;
		float[][][] primVerts = new float[numPrims][][];
		short[][] primIndices = new short[numPrims][];

		for (int i = 0; i < numPrims; i++) {
			primVerts[i] = new float[][] { { i, 0, 0 }, { i + 0.5f, 0, 0 }, { i, 1, 0 } };
			primIndices[i] = new short[] { 0, 1, 2 };
		}

		byte[] glbData = createMultiPrimitiveGLB("16PrimMesh", primVerts, primIndices);

		File tempFile = File.createTempFile("max14Mesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromGLB(tempFile.getAbsolutePath(), "16PrimMesh");

		for (int side = WWConstant.SIDE_TOP; side <= WWConstant.SIDE_CUTOUT2; side++) {
			Assert.assertNotNull("Side " + side + " should be populated", mesh.getSideMeshPoints(side));
		}
	}

	private byte[] createMultiPrimitiveGLB(String meshName, float[][][] primVerts, short[][] primIndices) {
		return createMultiPrimitiveGLB(meshName, primVerts, primIndices, null);
	}

	private byte[] createMultiPrimitiveGLB(String meshName, float[][][] primVerts, short[][] primIndices, float[][] colors) {
		int numPrims = primVerts.length;
		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();

		StringBuilder primsJson = new StringBuilder("[");
		StringBuilder accessorsJson = new StringBuilder();
		StringBuilder bufferViewsJson = new StringBuilder();
		StringBuilder materialsJson = new StringBuilder();

		if (colors != null && colors.length > 0) {
			materialsJson.append("  \"materials\": [\n");
			for (int i = 0; i < colors.length; i++) {
				if (i > 0) materialsJson.append(",\n");
				float[] c = colors[i];
				materialsJson.append("    {\n")
						.append("      \"pbrMetallicRoughness\": {\n")
						.append("        \"baseColorFactor\": [").append(c[0]).append(", ").append(c[1]).append(", ").append(c[2]).append(", ").append(c[3]).append("]\n")
						.append("      }\n")
						.append("    }");
			}
			materialsJson.append("\n  ],\n");
		}

		int accessorIndex = 0;
		int bufferViewIndex = 0;
		int byteOffset = 0;

		for (int p = 0; p < numPrims; p++) {
			float[][] verts = primVerts[p];
			short[] indices = primIndices[p];

			// POSITION bufferView & accessor
			int posBinLen = verts.length * 3 * 4;
			ByteBuffer posBuf = ByteBuffer.allocate(posBinLen).order(ByteOrder.LITTLE_ENDIAN);
			for (float[] v : verts) {
				posBuf.putFloat(v[0]);
				posBuf.putFloat(v[1]);
				posBuf.putFloat(v[2]);
			}
			try { baosBin.write(posBuf.array()); } catch (IOException e) {}

			if (bufferViewIndex > 0) bufferViewsJson.append(",\n");
			bufferViewsJson.append("    {\"buffer\": 0, \"byteOffset\": ").append(byteOffset).append(", \"byteLength\": ").append(posBinLen).append("}");
			int posBufViewIndex = bufferViewIndex++;
			byteOffset += posBinLen;

			if (accessorIndex > 0) accessorsJson.append(",\n");
			accessorsJson.append("    {\"bufferView\": ").append(posBufViewIndex).append(", \"byteOffset\": 0, \"componentType\": 5126, \"count\": ").append(verts.length).append(", \"type\": \"VEC3\"}");
			int posAccessorIndex = accessorIndex++;

			// INDICES bufferView & accessor
			int indBinLen = indices.length * 2;
			ByteBuffer indBuf = ByteBuffer.allocate(indBinLen).order(ByteOrder.LITTLE_ENDIAN);
			for (short idx : indices) {
				indBuf.putShort(idx);
			}
			try { baosBin.write(indBuf.array()); } catch (IOException e) {}

			bufferViewsJson.append(",\n");
			bufferViewsJson.append("    {\"buffer\": 0, \"byteOffset\": ").append(byteOffset).append(", \"byteLength\": ").append(indBinLen).append("}");
			int indBufViewIndex = bufferViewIndex++;
			byteOffset += indBinLen;

			accessorsJson.append(",\n");
			accessorsJson.append("    {\"bufferView\": ").append(indBufViewIndex).append(", \"byteOffset\": 0, \"componentType\": 5123, \"count\": ").append(indices.length).append(", \"type\": \"SCALAR\"}");
			int indAccessorIndex = accessorIndex++;

			String matJson = (colors != null && p < colors.length) ? ", \"material\": " + p : "";

			if (p > 0) primsJson.append(",\n");
			primsJson.append("        {\n")
					.append("          \"attributes\": {\"POSITION\": ").append(posAccessorIndex).append("},\n")
					.append("          \"indices\": ").append(indAccessorIndex).append(matJson).append(",\n")
					.append("          \"mode\": 4\n")
					.append("        }");
		}
		primsJson.append("]");

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				materialsJson +
				"  \"meshes\": [\n" +
				"    {\n" +
				"      \"name\": \"" + meshName + "\",\n" +
				"      \"primitives\": " + primsJson + "\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				accessorsJson + "\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				bufferViewsJson + "\n" +
				"  ]\n" +
				"}";

		byte[] binData = baosBin.toByteArray();
		byte[] jsonRaw = json.getBytes(StandardCharsets.UTF_8);
		int jsonPadding = (4 - (jsonRaw.length % 4)) % 4;
		int jsonChunkLen = jsonRaw.length + jsonPadding;

		int binPadding = (4 - (binData.length % 4)) % 4;
		int binChunkLen = binData.length + binPadding;

		int totalLength = 12 + (8 + jsonChunkLen) + (8 + binChunkLen);

		ByteBuffer glb = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN);
		glb.putInt(0x46546C67); // "glTF"
		glb.putInt(2);          // version
		glb.putInt(totalLength);

		// JSON Chunk
		glb.putInt(jsonChunkLen);
		glb.putInt(0x4E4F534A); // "JSON"
		glb.put(jsonRaw);
		for (int i = 0; i < jsonPadding; i++) {
			glb.put((byte) 0x20); // space padding
		}

		// BIN Chunk
		glb.putInt(binChunkLen);
		glb.putInt(0x004E4942); // "BIN\0"
		glb.put(binData);
		for (int i = 0; i < binPadding; i++) {
			glb.put((byte) 0x00);
		}

		return glb.array();
	}

	private byte[] createSampleGLB(String meshName, float[][] verts) throws IOException {
		return createSampleGLB(meshName, verts, null, null);
	}

	private byte[] createSampleGLB(String meshName, float[][] verts, Integer mode, short[] indices) throws IOException {
		int posCount = verts.length;
		int posBinSize = posCount * 3 * 4;
		int indicesCount = (indices != null) ? indices.length : 0;
		int indicesBinSize = indicesCount * 2;
		int binSize = posBinSize + indicesBinSize;

		ByteBuffer binBuf = ByteBuffer.allocate(binSize).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : verts) {
			binBuf.putFloat(v[0]);
			binBuf.putFloat(v[1]);
			binBuf.putFloat(v[2]);
		}
		if (indices != null) {
			for (short idx : indices) {
				binBuf.putShort(idx);
			}
		}
		byte[] binData = binBuf.array();

		String modeJson = (mode != null) ? ",\n          \"mode\": " + mode : "";
		String indicesJson = (indices != null) ? ",\n          \"indices\": 1" : "";

		String accessorsJson = "    {\n" +
				"      \"bufferView\": 0,\n" +
				"      \"byteOffset\": 0,\n" +
				"      \"componentType\": 5126,\n" +
				"      \"count\": " + posCount + ",\n" +
				"      \"type\": \"VEC3\"\n" +
				"    }";
		if (indices != null) {
			accessorsJson += ",\n    {\n" +
					"      \"bufferView\": 1,\n" +
					"      \"byteOffset\": 0,\n" +
					"      \"componentType\": 5123,\n" +
					"      \"count\": " + indicesCount + ",\n" +
					"      \"type\": \"SCALAR\"\n" +
					"    }";
		}

		String bufferViewsJson = "    {\n" +
				"      \"buffer\": 0,\n" +
				"      \"byteOffset\": 0,\n" +
				"      \"byteLength\": " + posBinSize + "\n" +
				"    }";
		if (indices != null) {
			bufferViewsJson += ",\n    {\n" +
					"      \"buffer\": 0,\n" +
					"      \"byteOffset\": " + posBinSize + ",\n" +
					"      \"byteLength\": " + indicesBinSize + "\n" +
					"    }";
		}

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"meshes\": [\n" +
				"    {\n" +
				"      \"name\": \"" + meshName + "\",\n" +
				"      \"primitives\": [\n" +
				"        {\n" +
				"          \"attributes\": {\n" +
				"            \"POSITION\": 0\n" +
				"          }" + indicesJson + modeJson + "\n" +
				"        }\n" +
				"      ]\n" +
				"    }\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				accessorsJson + "\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				bufferViewsJson + "\n" +
				"  ]\n" +
				"}";

		byte[] jsonRaw = json.getBytes(StandardCharsets.UTF_8);
		int jsonPadding = (4 - (jsonRaw.length % 4)) % 4;
		int jsonChunkLen = jsonRaw.length + jsonPadding;

		int binPadding = (4 - (binData.length % 4)) % 4;
		int binChunkLen = binData.length + binPadding;

		int totalLength = 12 + (8 + jsonChunkLen) + (8 + binChunkLen);

		ByteBuffer glb = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN);
		glb.putInt(0x46546C67); // "glTF"
		glb.putInt(2);          // version
		glb.putInt(totalLength);

		// JSON Chunk
		glb.putInt(jsonChunkLen);
		glb.putInt(0x4E4F534A); // "JSON"
		glb.put(jsonRaw);
		for (int i = 0; i < jsonPadding; i++) {
			glb.put((byte) 0x20); // space padding
		}

		// BIN Chunk
		glb.putInt(binChunkLen);
		glb.putInt(0x004E4942); // "BIN\0"
		glb.put(binData);
		for (int i = 0; i < binPadding; i++) {
			glb.put((byte) 0x00);
		}

		return glb.array();
	}
}
