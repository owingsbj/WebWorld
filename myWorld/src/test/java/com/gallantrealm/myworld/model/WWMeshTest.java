package com.gallantrealm.myworld.model;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "TestMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "NonExistentMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "TestMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "TestMesh");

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
		// mode is 1 (LINES), which is not a triangle primitive
		byte[] glbData = createSampleGLB("TestMesh", verts, 1, null);
		File tempFile = File.createTempFile("testMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "TestMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "TestMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "Goldfish_01_Cube.058_1");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "MatMesh");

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
	public void testLoadMeshFromGLBConvertsLinearBaseColorToSrgb() throws IOException {
		float[][] p0Verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		short[] p0Indices = new short[] { 0, 1, 2 };

		float[][] p1Verts = new float[][] { { 2, 0, 0 }, { 3, 0, 0 }, { 2, 1, 0 } };
		short[] p1Indices = new short[] { 0, 1, 2 };

		float[][] colors = new float[][] {
				{ 0.15678811f, 0.07128383f, 0.02562251f, 1.0f }, // Linear brown -> sRGB ~(0.431, 0.294, 0.173)
				{ 0.002f, -0.5f, 1.5f, 1.0f }                    // Linear toe segment + clamped out-of-range
		};

		byte[] glbData = createMultiPrimitiveGLB("LinearColorMesh",
				new float[][][] { p0Verts, p1Verts },
				new short[][] { p0Indices, p1Indices },
				colors);

		File tempFile = File.createTempFile("linearColorMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "LinearColorMesh");

		WWColor brown = mesh.getColor(WWConstant.SIDE_TOP);
		Assert.assertNotNull(brown);
		Assert.assertEquals(110 / 255.0f, brown.getRed(), 1e-3f);
		Assert.assertEquals(75 / 255.0f, brown.getGreen(), 1e-3f);
		Assert.assertEquals(44 / 255.0f, brown.getBlue(), 1e-3f);

		WWColor edgeCases = mesh.getColor(WWConstant.SIDE_BOTTOM);
		Assert.assertNotNull(edgeCases);
		Assert.assertEquals(6 / 255.0f, edgeCases.getRed(), 1e-3f);
		Assert.assertEquals(0.0f, edgeCases.getGreen(), 1e-3f);
		Assert.assertEquals(1.0f, edgeCases.getBlue(), 1e-3f);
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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "ExtMatMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "NodeMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "SciNodeMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "HierarchyMesh");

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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "MatrixMesh");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(2.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(3.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(4.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBTriangleStripAndFan() throws IOException {
		float[][] verts = new float[][] {
				{ 0.0f, 0.0f, 0.0f }, // 0
				{ 1.0f, 0.0f, 0.0f }, // 1
				{ 0.0f, 1.0f, 0.0f }, // 2
				{ 1.0f, 1.0f, 0.0f }  // 3
		};
		short[] stripIndices = new short[] { 0, 1, 2, 3 };
		byte[] stripGlb = createSampleGLB("StripMesh", verts, 5, stripIndices);
		File stripFile = File.createTempFile("stripMesh", ".glb");
		stripFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(stripFile)) {
			fos.write(stripGlb);
		}
		WWMesh stripMesh = new WWMesh();
		stripMesh.loadMeshFromFile(stripFile.getAbsolutePath(), "StripMesh");
		WWVector[] stripPts = stripMesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertNotNull(stripPts);
		Assert.assertEquals(6, stripPts.length);
		// Both triangles should have normal pointing in MyWorld -Y (same as glTF +Z)
		for (int t = 0; t < 2; t++) {
			WWVector p0 = stripPts[t * 3];
			WWVector p1 = stripPts[t * 3 + 1];
			WWVector p2 = stripPts[t * 3 + 2];
			float ny = (p1.z - p0.z) * (p2.x - p0.x) - (p1.x - p0.x) * (p2.z - p0.z);
			Assert.assertTrue("Strip triangle " + t + " should face -Y, got ny=" + ny, ny < 0.0f);
		}

		short[] fanIndices = new short[] { 0, 1, 3, 2 };
		byte[] fanGlb = createSampleGLB("FanMesh", verts, 6, fanIndices);
		File fanFile = File.createTempFile("fanMesh", ".glb");
		fanFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(fanFile)) {
			fos.write(fanGlb);
		}
		WWMesh fanMesh = new WWMesh();
		fanMesh.loadMeshFromFile(fanFile.getAbsolutePath(), "FanMesh");
		WWVector[] fanPts = fanMesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertNotNull(fanPts);
		Assert.assertEquals(6, fanPts.length);
		for (int t = 0; t < 2; t++) {
			WWVector p0 = fanPts[t * 3];
			WWVector p1 = fanPts[t * 3 + 1];
			WWVector p2 = fanPts[t * 3 + 2];
			float ny = (p1.z - p0.z) * (p2.x - p0.x) - (p1.x - p0.x) * (p2.z - p0.z);
			Assert.assertTrue("Fan triangle " + t + " should face -Y, got ny=" + ny, ny < 0.0f);
		}
	}

	@Test
	public void testLoadMeshFromGLBNegativeScaleReversesWinding() throws IOException {
		float[][] p0Verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		short[] p0Indices = new short[] { 0, 1, 2 };

		String nodesJson = "  \"nodes\": [\n" +
				"    {\"name\": \"MirroredNode\", \"mesh\": 0, \"scale\": [-1.0, 1.0, 1.0]}\n" +
				"  ],\n";

		byte[] glbData = createCustomGLBWithNodes("MirroredMesh", new float[][][] { p0Verts }, new short[][] { p0Indices }, nodesJson);
		File tempFile = File.createTempFile("mirroredMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "MirroredMesh");

		WWVector[] pts = mesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertNotNull(pts);
		Assert.assertEquals(3, pts.length);
		WWVector p0 = pts[0], p1 = pts[1], p2 = pts[2];
		float ny = (p1.z - p0.z) * (p2.x - p0.x) - (p1.x - p0.x) * (p2.z - p0.z);
		Assert.assertTrue("Negative scale should reverse winding to keep -Y front face, ny=" + ny, ny < 0.0f);
	}

	@Test
	public void testLoadMeshFromGLBDoubleSidedMaterial() throws IOException {
		float[][] p0Verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		short[] p0Indices = new short[] { 0, 1, 2 };

		String materialsJson = "  \"materials\": [\n" +
				"    {\n" +
				"      \"name\": \"DoubleSidedMat\",\n" +
				"      \"doubleSided\": true,\n" +
				"      \"pbrMetallicRoughness\": { \"baseColorFactor\": [1, 1, 1, 1] }\n" +
				"    }\n" +
				"  ],\n";

		byte[] glbData = createCustomGLB("DoubleSidedMesh", new float[][][] { p0Verts }, new short[][] { p0Indices }, materialsJson);
		File tempFile = File.createTempFile("doubleSidedMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "DoubleSidedMesh");

		WWVector[] pts = mesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertNotNull(pts);
		Assert.assertEquals(6, pts.length);
		// Front face normal (-Y) and back face normal (+Y)
		float nyFront = (pts[1].z - pts[0].z) * (pts[2].x - pts[0].x) - (pts[1].x - pts[0].x) * (pts[2].z - pts[0].z);
		float nyBack = (pts[4].z - pts[3].z) * (pts[5].x - pts[3].x) - (pts[4].x - pts[3].x) * (pts[5].z - pts[3].z);
		Assert.assertTrue(nyFront < 0.0f);
		Assert.assertTrue(nyBack > 0.0f);
	}

	@Test
	public void testLoadMeshFromGLBPreservesWindingRegardlessOfNormals() throws IOException {
		// Triangle vertices (0,0,0), (0,1,0), (1,0,0) are wound CW for +Z glTF normal
		float[][] verts = new float[][] {
				{ 0, 0, 0 },
				{ 0, 1, 0 },
				{ 1, 0, 0 }
		};
		float[][] normals = new float[][] {
				{ 0, 0, 1 },
				{ 0, 0, 1 },
				{ 0, 0, 1 }
		};
		short[] indices = new short[] { 0, 1, 2 };

		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		ByteBuffer posBuf = ByteBuffer.allocate(verts.length * 12).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : verts) { posBuf.putFloat(v[0]); posBuf.putFloat(v[1]); posBuf.putFloat(v[2]); }
		baosBin.write(posBuf.array());

		ByteBuffer normBuf = ByteBuffer.allocate(normals.length * 12).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] n : normals) { normBuf.putFloat(n[0]); normBuf.putFloat(n[1]); normBuf.putFloat(n[2]); }
		baosBin.write(normBuf.array());

		ByteBuffer indBuf = ByteBuffer.allocate(indices.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (short idx : indices) { indBuf.putShort(idx); }
		baosBin.write(indBuf.array());

		byte[] binData = baosBin.toByteArray();
		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"meshes\": [{\"name\": \"NormalWindingMesh\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"NORMAL\": 1}, \"indices\": 2, \"mode\": 4}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"byteOffset\": 0, \"componentType\": 5123, \"count\": 3, \"type\": \"SCALAR\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 36, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 72, \"byteLength\": 6}\n" +
				"  ]\n" +
				"}";

		byte[] jsonRaw = json.getBytes(StandardCharsets.UTF_8);
		int jsonPadding = (4 - (jsonRaw.length % 4)) % 4;
		int jsonChunkLen = jsonRaw.length + jsonPadding;
		int binPadding = (4 - (binData.length % 4)) % 4;
		int binChunkLen = binData.length + binPadding;
		int totalLength = 12 + 8 + jsonChunkLen + 8 + binChunkLen;
		ByteBuffer glb = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN);
		glb.putInt(0x46546C67); glb.putInt(2); glb.putInt(totalLength);
		glb.putInt(jsonChunkLen); glb.putInt(0x4E4F534A); glb.put(jsonRaw);
		for (int i = 0; i < jsonPadding; i++) glb.put((byte) 0x20);
		glb.putInt(binChunkLen); glb.putInt(0x004E4942); glb.put(binData);
		for (int i = 0; i < binPadding; i++) glb.put((byte) 0x00);

		File tempFile = File.createTempFile("normalWindingMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glb.array());
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "NormalWindingMesh");

		WWVector[] pts = mesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		Assert.assertNotNull(pts);
		Assert.assertEquals(3, pts.length);
		// Strict glTF winding should preserve CW winding (+Y in MyWorld) regardless of +Z glTF NORMAL (-Y in MyWorld)
		float ny = (pts[1].z - pts[0].z) * (pts[2].x - pts[0].x) - (pts[1].x - pts[0].x) * (pts[2].z - pts[0].z);
		Assert.assertTrue("Strict glTF winding should not be flipped by NORMAL, ny=" + ny, ny > 0.0f);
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
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "16PrimMesh");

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

	@Test
	public void testLoadMeshFromGLBBaseColorTextureAndTexCoords() throws IOException {
		float[][] verts = new float[][] {
				{ 0, 0, 0 },
				{ 1, 0, 0 },
				{ 1, 1, 0 },
				{ 0, 1, 0 }
		};
		float[][] uvs = new float[][] {
				{ 0.1f, 0.2f },
				{ 0.9f, 0.2f },
				{ 0.9f, 0.8f },
				{ 0.1f, 0.8f }
		};
		short[] indices = new short[] { 0, 1, 2, 0, 2, 3 };
		byte[] fakePng = new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4 };

		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		ByteBuffer posBuf = ByteBuffer.allocate(verts.length * 12).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : verts) { posBuf.putFloat(v[0]); posBuf.putFloat(v[1]); posBuf.putFloat(v[2]); }
		baosBin.write(posBuf.array());

		ByteBuffer uvBuf = ByteBuffer.allocate(uvs.length * 8).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] uv : uvs) { uvBuf.putFloat(uv[0]); uvBuf.putFloat(uv[1]); }
		baosBin.write(uvBuf.array());

		ByteBuffer indBuf = ByteBuffer.allocate(indices.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (short idx : indices) { indBuf.putShort(idx); }
		baosBin.write(indBuf.array());

		int imgOffset = baosBin.size();
		baosBin.write(fakePng);

		byte[] binData = baosBin.toByteArray();
		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"images\": [{\"name\": \"Lion_BaseColor\", \"mimeType\": \"image/png\", \"bufferView\": 3}],\n" +
				"  \"samplers\": [{\"magFilter\": 9729, \"minFilter\": 9986, \"wrapS\": 10497, \"wrapT\": 10497}],\n" +
				"  \"textures\": [{\"name\": \"Lion_BaseColor\", \"sampler\": 0, \"source\": 0}],\n" +
				"  \"materials\": [{\n" +
				"    \"pbrMetallicRoughness\": {\n" +
				"      \"baseColorTexture\": {\"index\": 0},\n" +
				"      \"baseColorFactor\": [1, 1, 1, 1]\n" +
				"    }\n" +
				"  }],\n" +
				"  \"meshes\": [{\"name\": \"LionMesh\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"TEXCOORD_0\": 1}, \"indices\": 2, \"material\": 0, \"mode\": 4}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 4, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 4, \"type\": \"VEC2\"},\n" +
				"    {\"bufferView\": 2, \"byteOffset\": 0, \"componentType\": 5123, \"count\": 6, \"type\": \"SCALAR\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 48, \"byteLength\": 32},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 80, \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + imgOffset + ", \"byteLength\": " + fakePng.length + "}\n" +
				"  ]\n" +
				"}";

		byte[] glbData = packageGLB(json, binData);
		File tempFile = File.createTempFile("texturedLion", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "LionMesh");

		Assert.assertFalse(mesh.monolithic);
		WWTexture tex = mesh.getTextureTop();
		Assert.assertNotNull(tex);
		Assert.assertNotNull(tex.getName());
		Assert.assertTrue(tex.getName().endsWith(".png"));
		Assert.assertEquals(-0.5f, tex.getOffsetX(), 1e-4f);
		Assert.assertEquals(-0.5f, tex.getOffsetY(), 1e-4f);
		Assert.assertEquals(1.0f, tex.getScaleX(), 1e-4f);
		Assert.assertEquals(1.0f, tex.getScaleY(), 1e-4f);
		Assert.assertFalse(tex.isAutoTile());
		Assert.assertFalse(tex.isPixelated());

		File extractedFile = new File(tex.getName());
		extractedFile.deleteOnExit();
		Assert.assertTrue(extractedFile.exists());
		Assert.assertEquals(fakePng.length, extractedFile.length());

		float[] sideUVs = mesh.getSideTextureCoords(WWConstant.SIDE_TOP);
		Assert.assertNotNull(sideUVs);
		Assert.assertEquals(12, sideUVs.length);
		// Triangle 0: 0, 1, 2; Triangle 1: 0, 2, 3
		float[] expectedUVs = new float[] {
				0.1f, 0.2f, 0.9f, 0.2f, 0.9f, 0.8f,
				0.1f, 0.2f, 0.9f, 0.8f, 0.1f, 0.8f
		};
		for (int i = 0; i < expectedUVs.length; i++) {
			Assert.assertEquals(expectedUVs[i], sideUVs[i], 1e-4f);
		}
		Assert.assertArrayEquals(sideUVs, mesh.getMeshTextureCoords(), 1e-4f);
	}

	@Test
	public void testLoadMeshFromGLBNearestSamplerAndNormalizedTexCoords() throws IOException {
		float[][] verts = new float[][] {
				{ 0, 0, 0 },
				{ 1, 0, 0 },
				{ 0, 1, 0 }
		};
		byte[] fakePng = new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 5, 6, 7, 8 };

		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		ByteBuffer posBuf = ByteBuffer.allocate(verts.length * 12).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : verts) { posBuf.putFloat(v[0]); posBuf.putFloat(v[1]); posBuf.putFloat(v[2]); }
		baosBin.write(posBuf.array());

		// UNSIGNED_SHORT normalized UVs: (0, 65535), (65535, 0), (32767, 65535)
		ByteBuffer uvBuf = ByteBuffer.allocate(3 * 4).order(ByteOrder.LITTLE_ENDIAN);
		uvBuf.putShort((short) 0); uvBuf.putShort((short) 65535);
		uvBuf.putShort((short) 65535); uvBuf.putShort((short) 0);
		uvBuf.putShort((short) 32767); uvBuf.putShort((short) 65535);
		baosBin.write(uvBuf.array());

		int imgOffset = baosBin.size();
		baosBin.write(fakePng);

		byte[] binData = baosBin.toByteArray();
		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"images\": [{\"mimeType\": \"image/png\", \"bufferView\": 2}],\n" +
				"  \"samplers\": [{\"magFilter\": 9728}],\n" +
				"  \"textures\": [{\"sampler\": 0, \"source\": 0}],\n" +
				"  \"materials\": [{\"pbrMetallicRoughness\": {\"baseColorTexture\": {\"index\": 0}}}],\n" +
				"  \"meshes\": [{\"name\": \"PixelMesh\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"TEXCOORD_0\": 1}, \"material\": 0, \"mode\": 4}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"byteOffset\": 0, \"componentType\": 5123, \"normalized\": true, \"count\": 3, \"type\": \"VEC2\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 36, \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + imgOffset + ", \"byteLength\": " + fakePng.length + "}\n" +
				"  ]\n" +
				"}";

		File tempFile = File.createTempFile("pixelMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, binData));
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "PixelMesh");

		WWTexture tex = mesh.getTextureTop();
		Assert.assertNotNull(tex);
		Assert.assertTrue(tex.isPixelated());
		new File(tex.getName()).deleteOnExit();

		float[] uvs = mesh.getSideTextureCoords(WWConstant.SIDE_TOP);
		Assert.assertNotNull(uvs);
		Assert.assertEquals(6, uvs.length);
		Assert.assertEquals(0.0f, uvs[0], 1e-4f);
		Assert.assertEquals(1.0f, uvs[1], 1e-4f);
		Assert.assertEquals(1.0f, uvs[2], 1e-4f);
		Assert.assertEquals(0.0f, uvs[3], 1e-4f);
		Assert.assertEquals(32767.0f / 65535.0f, uvs[4], 1e-4f);
		Assert.assertEquals(1.0f, uvs[5], 1e-4f);
	}

	@Test
	public void testLoadMeshFromGLBTexCoordsDoubleSidedAndNegativeScale() throws IOException {
		float[][] verts = new float[][] {
				{ 0, 0, 0 },
				{ 1, 0, 0 },
				{ 0, 1, 0 }
		};
		float[][] uvs = new float[][] {
				{ 0.0f, 0.0f },
				{ 1.0f, 0.25f },
				{ 0.5f, 1.0f }
		};
		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		ByteBuffer posBuf = ByteBuffer.allocate(verts.length * 12).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : verts) { posBuf.putFloat(v[0]); posBuf.putFloat(v[1]); posBuf.putFloat(v[2]); }
		baosBin.write(posBuf.array());
		ByteBuffer uvBuf = ByteBuffer.allocate(uvs.length * 8).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] uv : uvs) { uvBuf.putFloat(uv[0]); uvBuf.putFloat(uv[1]); }
		baosBin.write(uvBuf.array());

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"mesh\": 0, \"scale\": [-1, 1, 1]}],\n" +
				"  \"materials\": [{\"doubleSided\": true}],\n" +
				"  \"meshes\": [{\"name\": \"DoubleUVMesh\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"TEXCOORD_0\": 1}, \"material\": 0, \"mode\": 4}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC2\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 36, \"byteLength\": 24}\n" +
				"  ]\n" +
				"}";

		File tempFile = File.createTempFile("doubleUvMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, baosBin.toByteArray()));
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "DoubleUVMesh");

		float[] sideUVs = mesh.getSideTextureCoords(WWConstant.SIDE_TOP);
		Assert.assertNotNull(sideUVs);
		Assert.assertEquals(12, sideUVs.length);
		// Negative determinant flips front tri to (0, 2, 1), and doubleSided adds back tri (0, 1, 2)
		float[] expected = new float[] {
				0.0f, 0.0f, 0.5f, 1.0f, 1.0f, 0.25f,
				0.0f, 0.0f, 1.0f, 0.25f, 0.5f, 1.0f
		};
		Assert.assertArrayEquals(expected, sideUVs, 1e-4f);
	}

	@Test
	public void testTexCoordsCloneAndSerialization() throws IOException {
		WWMesh mesh = new WWMesh(1.0f, 1.0f, 1.0f);
		mesh.setMeshPoints(new WWVector[] {
				new WWVector(0, 0, 0),
				new WWVector(1, 0, 0),
				new WWVector(0, 1, 0)
		});
		mesh.setMeshTextureCoords(new float[] { 0.0f, 0.0f, 1.0f, 0.0f, 0.5f, 1.0f });
		mesh.setSideMeshPoints(WWConstant.SIDE_TOP, new WWVector[] {
				new WWVector(0, 0, 0),
				new WWVector(1, 0, 0),
				new WWVector(0, 1, 0)
		});
		mesh.setSideTextureCoords(WWConstant.SIDE_TOP, new float[] { 0.2f, 0.3f, 0.8f, 0.3f, 0.5f, 0.9f });

		WWMesh cloned = mesh.clone();
		Assert.assertArrayEquals(mesh.getMeshTextureCoords(), cloned.getMeshTextureCoords(), 1e-4f);
		Assert.assertArrayEquals(mesh.getSideTextureCoords(WWConstant.SIDE_TOP), cloned.getSideTextureCoords(WWConstant.SIDE_TOP), 1e-4f);
		cloned.getMeshTextureCoords()[0] = 0.99f;
		Assert.assertEquals(0.0f, mesh.getMeshTextureCoords()[0], 1e-4f);

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		DataOutputStreamX os = new DataOutputStreamX(baos);
		mesh.send(os);
		os.flush();

		WWMesh restored = new WWMesh();
		restored.receive(new DataInputStreamX(new ByteArrayInputStream(baos.toByteArray())));
		Assert.assertArrayEquals(mesh.getMeshTextureCoords(), restored.getMeshTextureCoords(), 1e-4f);
		Assert.assertArrayEquals(mesh.getSideTextureCoords(WWConstant.SIDE_TOP), restored.getSideTextureCoords(WWConstant.SIDE_TOP), 1e-4f);
	}

	@Test
	public void testLoadMeshFromGLBCombinesAllMeshesWhenNull() throws IOException {
		// Mesh 0: two primitives (prim 0 = red, prim 1 = green)
		// Mesh 1: one primitive (prim 2 = blue), placed at translation [10, 0, 0] via parent/child nodes
		float[][] tri0 = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		float[][] tri1 = new float[][] { { 0, 0, 0 }, { 0, 1, 0 }, { 0, 0, 1 } };
		float[][] tri2 = new float[][] { { 0, 0, 0 }, { 2, 0, 0 }, { 0, 2, 0 } };

		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		for (float[][] tri : new float[][][] { tri0, tri1, tri2 }) {
			ByteBuffer buf = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
			for (float[] v : tri) {
				buf.putFloat(v[0]); buf.putFloat(v[1]); buf.putFloat(v[2]);
			}
			baosBin.write(buf.array());
		}

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"RootNode\", \"children\": [1, 2]},\n" +
				"    {\"name\": \"PartA\", \"mesh\": 0},\n" +
				"    {\"name\": \"Pivot\", \"translation\": [4, 0, 0], \"children\": [3]},\n" +
				"    {\"name\": \"PartB\", \"translation\": [6, 0, 0], \"mesh\": 1}\n" +
				"  ],\n" +
				"  \"materials\": [\n" +
				"    {\"pbrMetallicRoughness\": {\"baseColorFactor\": [1, 0, 0, 1]}},\n" +
				"    {\"pbrMetallicRoughness\": {\"baseColorFactor\": [0, 1, 0, 1]}},\n" +
				"    {\"pbrMetallicRoughness\": {\"baseColorFactor\": [0, 0, 1, 1]}}\n" +
				"  ],\n" +
				"  \"meshes\": [\n" +
				"    {\"name\": \"MeshA\", \"primitives\": [\n" +
				"      {\"attributes\": {\"POSITION\": 0}, \"material\": 0, \"mode\": 4},\n" +
				"      {\"attributes\": {\"POSITION\": 1}, \"material\": 1, \"mode\": 4}\n" +
				"    ]},\n" +
				"    {\"name\": \"MeshB\", \"primitives\": [\n" +
				"      {\"attributes\": {\"POSITION\": 2}, \"material\": 2, \"mode\": 4}\n" +
				"    ]}\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 36, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 72, \"byteLength\": 36}\n" +
				"  ]\n" +
				"}";

		File tempFile = File.createTempFile("combinedMeshes", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, baosBin.toByteArray()));
		}

		// Passing null combines all meshes across the scene and preserves per-primitive sides
		WWMesh combined = new WWMesh();
		combined.loadMeshFromFile(tempFile.getAbsolutePath());

		Assert.assertNotNull(combined.getMeshPoints());
		Assert.assertEquals(9, combined.getMeshPoints().length);

		// Primitives from both meshes map to distinct consecutive sides with their own materials
		Assert.assertNotNull(combined.getSideMeshPoints(WWConstant.SIDE_TOP));
		Assert.assertEquals(3, combined.getSideMeshPoints(WWConstant.SIDE_TOP).length);
		Assert.assertEquals(1.0f, combined.getColor(WWConstant.SIDE_TOP).getRed(), 1e-3f);
		Assert.assertEquals(0.0f, combined.getColor(WWConstant.SIDE_TOP).getGreen(), 1e-3f);

		Assert.assertNotNull(combined.getSideMeshPoints(WWConstant.SIDE_BOTTOM));
		Assert.assertEquals(3, combined.getSideMeshPoints(WWConstant.SIDE_BOTTOM).length);
		Assert.assertEquals(0.0f, combined.getColor(WWConstant.SIDE_BOTTOM).getRed(), 1e-3f);
		Assert.assertEquals(1.0f, combined.getColor(WWConstant.SIDE_BOTTOM).getGreen(), 1e-3f);

		Assert.assertNotNull(combined.getSideMeshPoints(WWConstant.SIDE_SIDE1));
		Assert.assertEquals(3, combined.getSideMeshPoints(WWConstant.SIDE_SIDE1).length);
		Assert.assertEquals(0.0f, combined.getColor(WWConstant.SIDE_SIDE1).getRed(), 1e-3f);
		Assert.assertEquals(1.0f, combined.getColor(WWConstant.SIDE_SIDE1).getBlue(), 1e-3f);

		// Combined X span: [0..12] (PartA [0..1], PartB [10..12]) -> size.x = 12, centered around 6
		Assert.assertEquals(12.0f, combined.size.x, 1e-3f);
		Assert.assertEquals(1.0f, combined.size.y, 1e-3f);
		Assert.assertEquals(2.0f, combined.size.z, 1e-3f);
		Assert.assertEquals(-6.0f, combined.getSideMeshPoints(WWConstant.SIDE_TOP)[0].x, 1e-3f);
		Assert.assertEquals(4.0f, combined.getSideMeshPoints(WWConstant.SIDE_SIDE1)[0].x, 1e-3f);

		// Passing a specific name still loads only that single mesh
		WWMesh single = new WWMesh();
		single.loadMeshFromFile(tempFile.getAbsolutePath(), "MeshB");
		Assert.assertEquals(3, single.getMeshPoints().length);
		Assert.assertNotNull(single.getSideMeshPoints(WWConstant.SIDE_TOP));
		Assert.assertNull(single.getSideMeshPoints(WWConstant.SIDE_BOTTOM));
		Assert.assertEquals(2.0f, single.size.x, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBCombinesAllMeshesWithoutNodesAndCapsAt14Sides() throws IOException {
		// 2 meshes with 8 primitives each (16 total) and no nodes array
		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		StringBuilder accessorsJson = new StringBuilder();
		StringBuilder bufferViewsJson = new StringBuilder();
		StringBuilder primsA = new StringBuilder();
		StringBuilder primsB = new StringBuilder();

		for (int i = 0; i < 16; i++) {
			ByteBuffer buf = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
			buf.putFloat(i); buf.putFloat(0); buf.putFloat(0);
			buf.putFloat(i + 0.5f); buf.putFloat(0); buf.putFloat(0);
			buf.putFloat(i); buf.putFloat(1); buf.putFloat(0);
			baosBin.write(buf.array());

			if (i > 0) {
				accessorsJson.append(",");
				bufferViewsJson.append(",");
			}
			accessorsJson.append("{\"bufferView\":").append(i)
					.append(",\"byteOffset\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"}");
			bufferViewsJson.append("{\"buffer\":0,\"byteOffset\":").append(i * 36).append(",\"byteLength\":36}");

			String prim = "{\"attributes\":{\"POSITION\":" + i + "},\"mode\":4}";
			if (i < 8) {
				if (primsA.length() > 0) primsA.append(",");
				primsA.append(prim);
			} else {
				if (primsB.length() > 0) primsB.append(",");
				primsB.append(prim);
			}
		}

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"meshes\": [\n" +
				"    {\"name\": \"Mesh1\", \"primitives\": [" + primsA + "]},\n" +
				"    {\"name\": \"Mesh2\", \"primitives\": [" + primsB + "]}\n" +
				"  ],\n" +
				"  \"accessors\": [" + accessorsJson + "],\n" +
				"  \"bufferViews\": [" + bufferViewsJson + "]\n" +
				"}";

		File tempFile = File.createTempFile("combined16Prims", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, baosBin.toByteArray()));
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), null);

		Assert.assertEquals(48, mesh.getMeshPoints().length);
		for (int side = WWConstant.SIDE_TOP; side < WWConstant.SIDE_CUTOUT2; side++) {
			Assert.assertEquals(3, mesh.getSideMeshPoints(side).length);
		}
		// Prims 13, 14, 15 merge into SIDE_CUTOUT2 (3 * 3 = 9 vertices)
		Assert.assertEquals(9, mesh.getSideMeshPoints(WWConstant.SIDE_CUTOUT2).length);
	}

	@Test
	public void testLoadMeshFromGLBWithSkinningAndAttachedMesh() throws IOException {
		// Reproduces a skinned body (in T-pose) + a rigid weapon attached to a posed arm bone:
		// nodes[0]: RootNode -> [1 (Armature, scale 10), 4 (Body, scale 10, skin 0)]
		// nodes[2]: UpperArm (translation [0,1,0], rotation -90 deg Z)
		// nodes[3]: Weapon (translation [0,2,0], mesh 0) -> vertex (0,0,0) lands at glTF world (20, 10, 0)
		// Body vertex 0 at (0,3,0) bound 100% to UpperArm (joint 1, ibm = T(0,-1,0)) -> also lands at glTF world (20, 10, 0)!
		// Body vertex 1 at (0,1,0) bound 100% to Armature (joint 0, ibm = I) -> lands at glTF world (0, 10, 0)
		// Body vertex 2 at (0,2,0) bound 50% joint 0 + 50% joint 1:
		//   joint 0 * (0,2,0) = (0, 20, 0)
		//   joint 1 * (0,2,0) = 10 * (R(-90Z)*(0,1,0) + (0,1,0)) = (10, 10, 0)
		//   50/50 blend = (5, 15, 0)
		float[][] weaponVerts = new float[][] { { 0, 0, 0 }, { 0.2f, 0, 0 }, { 0, 0.2f, 0 } };
		float[][] bodyVerts = new float[][] { { 0, 3, 0 }, { 0, 1, 0 }, { 0, 2, 0 } };
		short[][] bodyJoints = new short[][] { { 1, 0, 0, 0 }, { 0, 0, 0, 0 }, { 0, 1, 0, 0 } };
		float[][] bodyWeights = new float[][] { { 1, 0, 0, 0 }, { 1, 0, 0, 0 }, { 0.5f, 0.5f, 0, 0 } };

		float[] ibm0 = new float[] {
				1, 0, 0, 0,
				0, 1, 0, 0,
				0, 0, 1, 0,
				0, 0, 0, 1
		};
		float[] ibm1 = new float[] {
				1, 0, 0, 0,
				0, 1, 0, 0,
				0, 0, 1, 0,
				0, -1, 0, 1
		};

		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		int bv0Off = baosBin.size();
		ByteBuffer wPosBuf = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : weaponVerts) { wPosBuf.putFloat(v[0]); wPosBuf.putFloat(v[1]); wPosBuf.putFloat(v[2]); }
		baosBin.write(wPosBuf.array());

		int bv1Off = baosBin.size();
		ByteBuffer bPosBuf = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : bodyVerts) { bPosBuf.putFloat(v[0]); bPosBuf.putFloat(v[1]); bPosBuf.putFloat(v[2]); }
		baosBin.write(bPosBuf.array());

		int bv2Off = baosBin.size();
		ByteBuffer bJntBuf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
		for (short[] j : bodyJoints) { bJntBuf.putShort(j[0]); bJntBuf.putShort(j[1]); bJntBuf.putShort(j[2]); bJntBuf.putShort(j[3]); }
		baosBin.write(bJntBuf.array());

		int bv3Off = baosBin.size();
		ByteBuffer bWgtBuf = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] w : bodyWeights) { bWgtBuf.putFloat(w[0]); bWgtBuf.putFloat(w[1]); bWgtBuf.putFloat(w[2]); bWgtBuf.putFloat(w[3]); }
		baosBin.write(bWgtBuf.array());

		int bv4Off = baosBin.size();
		ByteBuffer ibmBuf = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
		for (float m : ibm0) ibmBuf.putFloat(m);
		for (float m : ibm1) ibmBuf.putFloat(m);
		baosBin.write(ibmBuf.array());

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"scene\": 0,\n" +
				"  \"scenes\": [{\"nodes\": [0]}],\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"RootNode\", \"children\": [1, 4]},\n" +
				"    {\"name\": \"Armature\", \"scale\": [10, 10, 10], \"children\": [2]},\n" +
				"    {\"name\": \"UpperArm\", \"translation\": [0, 1, 0], \"rotation\": [0, 0, -0.7071068, 0.7071068], \"children\": [3]},\n" +
				"    {\"name\": \"Weapon\", \"translation\": [0, 2, 0], \"mesh\": 0},\n" +
				"    {\"name\": \"Body\", \"scale\": [10, 10, 10], \"mesh\": 1, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [1, 2], \"inverseBindMatrices\": 4}],\n" +
				"  \"meshes\": [\n" +
				"    {\"name\": \"Weapon\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"mode\": 4}]},\n" +
				"    {\"name\": \"Body\", \"primitives\": [{\"attributes\": {\"POSITION\": 1, \"JOINTS_0\": 2, \"WEIGHTS_0\": 3}, \"mode\": 4}]}\n" +
				"  ],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"byteOffset\": 0, \"componentType\": 5123, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 4, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 2, \"type\": \"MAT4\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + bv0Off + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + bv1Off + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + bv2Off + ", \"byteLength\": 24},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + bv3Off + ", \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + bv4Off + ", \"byteLength\": 128}\n" +
				"  ]\n" +
				"}";

		File tempFile = File.createTempFile("skinnedAvatar", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, baosBin.toByteArray()));
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath());

		WWVector[] weaponSide = mesh.getSideMeshPoints(WWConstant.SIDE_TOP);
		WWVector[] bodySide = mesh.getSideMeshPoints(WWConstant.SIDE_BOTTOM);
		Assert.assertNotNull(weaponSide);
		Assert.assertNotNull(bodySide);
		Assert.assertEquals(3, weaponSide.length);
		Assert.assertEquals(3, bodySide.length);

		// Skinned hand vertex (bodySide[0]) and attached weapon handle (weaponSide[0]) must meet at the exact same point
		Assert.assertEquals(weaponSide[0].x, bodySide[0].x, 1e-3f);
		Assert.assertEquals(weaponSide[0].y, bodySide[0].y, 1e-3f);
		Assert.assertEquals(weaponSide[0].z, bodySide[0].z, 1e-3f);

		// Check blended vertex bodySide[2] relative to bodySide[1]:
		// glTF (5, 15, 0) - (0, 10, 0) = (5, 5, 0) -> MyWorld delta (5, 0, 5)
		Assert.assertEquals(5.0f, bodySide[2].x - bodySide[1].x, 1e-3f);
		Assert.assertEquals(0.0f, bodySide[2].y - bodySide[1].y, 1e-3f);
		Assert.assertEquals(5.0f, bodySide[2].z - bodySide[1].z, 1e-3f);
	}

	@Test
	public void testLoadMeshFromGLBWithNormalizedByteSkinAttributes() throws IOException {
		// Tests UNSIGNED_BYTE JOINTS_0, normalized UNSIGNED_BYTE WEIGHTS_0, omitted inverseBindMatrices, and named mesh load
		float[][] verts = new float[][] { { 1, 0, 0 }, { 0, 1, 0 }, { 0, 0, 1 } };
		byte[][] joints = new byte[][] { { 0, 0, 0, 0 }, { 0, 0, 0, 0 }, { 0, 0, 0, 0 } };
		byte[][] weights = new byte[][] { { (byte) 255, 0, 0, 0 }, { (byte) 128, 0, 0, 0 }, { 0, 0, 0, 0 } };

		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		ByteBuffer posBuf = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : verts) { posBuf.putFloat(v[0]); posBuf.putFloat(v[1]); posBuf.putFloat(v[2]); }
		baosBin.write(posBuf.array());
		for (byte[] j : joints) baosBin.write(j);
		for (byte[] w : weights) baosBin.write(w);

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Joint0\", \"translation\": [0, 10, 0]},\n" +
				"    {\"name\": \"SkinnedByteMesh\", \"translation\": [0, 10, 0], \"mesh\": 0, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [0]}],\n" +
				"  \"meshes\": [{\"name\": \"SkinnedByteMesh\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"JOINTS_0\": 1, \"WEIGHTS_0\": 2}, \"mode\": 4}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"byteOffset\": 0, \"componentType\": 5121, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 2, \"byteOffset\": 0, \"componentType\": 5121, \"count\": 3, \"type\": \"VEC4\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 36, \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": 48, \"byteLength\": 12}\n" +
				"  ]\n" +
				"}";

		File tempFile = File.createTempFile("byteSkinMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, baosBin.toByteArray()));
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath(), "SkinnedByteMesh");
		Assert.assertEquals(3, mesh.getMeshPoints().length);
		// Vertex 0: glTF (1, 10, 0) -> MyWorld (1, 0, 10)
		// Vertex 1: normalized weight 128/255 -> 1.0 -> glTF (0, 11, 0) -> MyWorld (0, 0, 11)
		// Vertex 2: totalW == 0 -> falls back to nodeWorldMatrix -> glTF (0, 10, 1) -> MyWorld (0, -1, 10)
		Assert.assertEquals(1.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(1.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(1.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testLoadMeshFromFileGltfEmbeddedDataUriWithBom() throws IOException {
		float[][] verts = new float[][] {
				{ 0, 0, 0 },
				{ 2, 0, 0 },
				{ 2, 3, 0 },
				{ 0, 3, 0 }
		};
		short[] indices = new short[] { 0, 1, 2, 0, 2, 3 };
		byte[] fakePng = new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 5, 6, 7, 8 };

		ByteArrayOutputStream baosBin = new ByteArrayOutputStream();
		ByteBuffer posBuf = ByteBuffer.allocate(verts.length * 12).order(ByteOrder.LITTLE_ENDIAN);
		for (float[] v : verts) {
			posBuf.putFloat(v[0]);
			posBuf.putFloat(v[1]);
			posBuf.putFloat(v[2]);
		}
		baosBin.write(posBuf.array());
		int indOffset = baosBin.size();
		ByteBuffer indBuf = ByteBuffer.allocate(indices.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (short idx : indices) {
			indBuf.putShort(idx);
		}
		baosBin.write(indBuf.array());

		String binB64 = Base64.getEncoder().encodeToString(baosBin.toByteArray());
		String pngB64 = Base64.getEncoder().encodeToString(fakePng);

		String json = "\uFEFF{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"buffers\": [{\"byteLength\": " + baosBin.size() + ", \"uri\": \"data:application/octet-stream;base64," + binB64 + "\"}],\n" +
				"  \"images\": [{\"mimeType\": \"image/png\", \"uri\": \"data:image/png;base64," + pngB64 + "\"}],\n" +
				"  \"textures\": [{\"source\": 0}],\n" +
				"  \"materials\": [{\"pbrMetallicRoughness\": {\"baseColorTexture\": {\"index\": 0}}}],\n" +
				"  \"meshes\": [{\"name\": \"EmbeddedGltf\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 1, \"material\": 0, \"mode\": 4}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 4, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5123, \"count\": 6, \"type\": \"SCALAR\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 48},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + indOffset + ", \"byteLength\": 12}\n" +
				"  ]\n" +
				"}";

		File tempFile = File.createTempFile("embeddedMesh", ".gltf");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(json.getBytes(StandardCharsets.UTF_8));
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath());

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(6, mesh.getMeshPoints().length);
		Assert.assertEquals(2.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(0.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(3.0f, mesh.size.z, 1e-3f);
		WWTexture tex = mesh.getTextureTop();
		Assert.assertNotNull(tex);
		Assert.assertTrue(tex.getName().endsWith(".png"));
		File extracted = new File(tex.getName());
		extracted.deleteOnExit();
		Assert.assertTrue(extracted.exists());
		Assert.assertEquals(fakePng.length, extracted.length());
	}

	@Test
	public void testLoadMeshFromFileGltfExternalBinAndTexture() throws IOException {
		File tempDir = createTempDirectory("gltfExtTest");
		File texDir = new File(tempDir, "textures");
		Assert.assertTrue(texDir.mkdirs());
		File binFile = new File(tempDir, "mesh data.bin");
		File texFile = new File(texDir, "my albedo.png");
		File gltfFile = new File(tempDir, "model.gltf");
		texFile.deleteOnExit();
		binFile.deleteOnExit();
		gltfFile.deleteOnExit();
		texDir.deleteOnExit();
		tempDir.deleteOnExit();

		ByteBuffer posBuf = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
		posBuf.putFloat(0).putFloat(0).putFloat(0);
		posBuf.putFloat(4).putFloat(0).putFloat(0);
		posBuf.putFloat(0).putFloat(5).putFloat(0);
		try (FileOutputStream fos = new FileOutputStream(binFile)) {
			fos.write(posBuf.array());
		}
		try (FileOutputStream fos = new FileOutputStream(texFile)) {
			fos.write(new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47 });
		}

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"buffers\": [{\"byteLength\": 36, \"uri\": \"mesh%20data.bin\"}],\n" +
				"  \"images\": [{\"uri\": \"textures/my%20albedo.png\"}],\n" +
				"  \"textures\": [{\"source\": 0}],\n" +
				"  \"materials\": [{\"pbrMetallicRoughness\": {\"baseColorTexture\": {\"index\": 0}}}],\n" +
				"  \"meshes\": [{\"name\": \"ExternalGltf\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"material\": 0, \"mode\": 4}]}],\n" +
				"  \"accessors\": [{\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"}],\n" +
				"  \"bufferViews\": [{\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 36}]\n" +
				"}";
		try (FileOutputStream fos = new FileOutputStream(gltfFile)) {
			fos.write(json.getBytes(StandardCharsets.UTF_8));
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(gltfFile.getAbsolutePath(), "ExternalGltf");

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(3, mesh.getMeshPoints().length);
		Assert.assertEquals(4.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(5.0f, mesh.size.z, 1e-3f);
		WWTexture tex = mesh.getTextureTop();
		Assert.assertNotNull(tex);
		Assert.assertEquals(texFile.getAbsolutePath(), tex.getName());
	}

	@Test
	public void testLoadMeshFromFileGltfMultipleBuffersAndFallbackExt() throws IOException {
		File tempDir = createTempDirectory("gltfMultiBufTest");
		File subDir = new File(tempDir, "models");
		Assert.assertTrue(subDir.mkdirs());
		File posFile = new File(tempDir, "positions.bin");
		File idxFile = new File(subDir, "indices.bin");
		File gltfFile = new File(subDir, "multi.gltf");
		posFile.deleteOnExit();
		idxFile.deleteOnExit();
		gltfFile.deleteOnExit();
		subDir.deleteOnExit();
		tempDir.deleteOnExit();

		ByteBuffer posBuf = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
		posBuf.putFloat(0).putFloat(0).putFloat(0);
		posBuf.putFloat(6).putFloat(0).putFloat(0);
		posBuf.putFloat(6).putFloat(0).putFloat(2);
		posBuf.putFloat(0).putFloat(0).putFloat(2);
		try (FileOutputStream fos = new FileOutputStream(posFile)) {
			fos.write(posBuf.array());
		}

		ByteBuffer idxBuf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
		idxBuf.putShort((short) 0).putShort((short) 1).putShort((short) 2);
		idxBuf.putShort((short) 0).putShort((short) 2).putShort((short) 3);
		try (FileOutputStream fos = new FileOutputStream(idxFile)) {
			fos.write(idxBuf.array());
		}

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"buffers\": [\n" +
				"    {\"byteLength\": 48, \"uri\": \"../positions.bin\"},\n" +
				"    {\"byteLength\": 12, \"uri\": \"./indices.bin\"}\n" +
				"  ],\n" +
				"  \"meshes\": [{\"name\": \"MultiBuf\", \"primitives\": [{\"attributes\": {\"POSITION\": 0}, \"indices\": 1, \"mode\": 4}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 4, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5123, \"count\": 6, \"type\": \"SCALAR\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": 0, \"byteLength\": 48},\n" +
				"    {\"buffer\": 1, \"byteOffset\": 0, \"byteLength\": 12}\n" +
				"  ]\n" +
				"}";
		try (FileOutputStream fos = new FileOutputStream(gltfFile)) {
			fos.write(json.getBytes(StandardCharsets.UTF_8));
		}

		String absPath = gltfFile.getAbsolutePath();
		String pathWithoutExt = absPath.substring(0, absPath.length() - 5);

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(pathWithoutExt);

		Assert.assertNotNull(mesh.getMeshPoints());
		Assert.assertEquals(6, mesh.getMeshPoints().length);
		Assert.assertEquals(6.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(2.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(0.0f, mesh.size.z, 1e-3f);
	}

	@Test
	public void testReloadMeshFromFileUpdatesAtomicallyOnce() throws IOException {
		File firstFile = File.createTempFile("reload_first_", ".glb");
		File secondFile = File.createTempFile("reload_second_", ".glb");
		firstFile.deleteOnExit();
		secondFile.deleteOnExit();

		// First mesh: single triangle spanning x=[0, 2], y=[0, 2]
		float[] firstVerts = {0f, 0f, 0f, 2f, 0f, 0f, 0f, 2f, 0f};
		short[] firstIndices = {0, 1, 2};
		ByteBuffer firstBin = ByteBuffer.allocate(firstVerts.length * 4 + firstIndices.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (float v : firstVerts) firstBin.putFloat(v);
		for (short idx : firstIndices) firstBin.putShort(idx);
		String firstJson = "{" +
				"\"asset\":{\"version\":\"2.0\"}," +
				"\"meshes\":[{\"name\":\"First\",\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1}]}]," +
				"\"buffers\":[{\"byteLength\":" + firstBin.capacity() + "}]," +
				"\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":36},{\"buffer\":0,\"byteOffset\":36,\"byteLength\":6}]," +
				"\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},{\"bufferView\":1,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"}]" +
				"}";
		try (FileOutputStream fos = new FileOutputStream(firstFile)) {
			fos.write(packageGLB(firstJson, firstBin.array()));
		}

		// Second mesh: two triangles spanning x=[0, 6], y=[0, 4]
		float[] secondVerts = {0f, 0f, 0f, 6f, 0f, 0f, 6f, 4f, 0f, 0f, 4f, 0f};
		short[] secondIndices = {0, 1, 2, 0, 2, 3};
		ByteBuffer secondBin = ByteBuffer.allocate(secondVerts.length * 4 + secondIndices.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (float v : secondVerts) secondBin.putFloat(v);
		for (short idx : secondIndices) secondBin.putShort(idx);
		String secondJson = "{" +
				"\"asset\":{\"version\":\"2.0\"}," +
				"\"meshes\":[{\"name\":\"Second\",\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1}]}]," +
				"\"buffers\":[{\"byteLength\":" + secondBin.capacity() + "}]," +
				"\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":48},{\"buffer\":0,\"byteOffset\":48,\"byteLength\":12}]," +
				"\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\"},{\"bufferView\":1,\"componentType\":5123,\"count\":6,\"type\":\"SCALAR\"}]" +
				"}";
		try (FileOutputStream fos = new FileOutputStream(secondFile)) {
			fos.write(packageGLB(secondJson, secondBin.array()));
		}

		final int[] updateCount = {0};
		final int[] seenPointCount = {-1};
		final int[] seenSidePointCount = {-1};
		final float[] seenSizeX = {-1f};
		WWMesh mesh = new WWMesh() {
			@Override
			public void updateRendering() {
				updateCount[0]++;
				WWVector[] pts = getMeshPoints();
				WWVector[] sidePts = getSideMeshPoints(SIDE_TOP);
				seenPointCount[0] = pts != null ? pts.length : -1;
				seenSidePointCount[0] = sidePts != null ? sidePts.length : -1;
				seenSizeX[0] = size.x;
			}
		};

		mesh.loadMeshFromFile(firstFile.getAbsolutePath());
		Assert.assertEquals(1, updateCount[0]);
		Assert.assertEquals(3, seenPointCount[0]);
		Assert.assertEquals(3, seenSidePointCount[0]);
		Assert.assertEquals(2.0f, seenSizeX[0], 1e-3f);

		mesh.loadMeshFromFile(secondFile.getAbsolutePath());
		Assert.assertEquals(2, updateCount[0]);
		Assert.assertEquals(6, seenPointCount[0]);
		Assert.assertEquals(6, seenSidePointCount[0]);
		Assert.assertEquals(6.0f, seenSizeX[0], 1e-3f);
		Assert.assertEquals(4.0f, mesh.size.z, 1e-3f);

		// Missing mesh name should leave the second mesh intact and not trigger a rebuild
		mesh.loadMeshFromFile(secondFile.getAbsolutePath(), "DoesNotExist");
		Assert.assertEquals(2, updateCount[0]);
		Assert.assertEquals(6, mesh.getMeshPoints().length);
	}

	@Test
	public void testSizeScaleResizesMeshAndSidePointsOnce() {
		WWVector shared = new WWVector(1.0f, 2.0f, 3.0f);
		WWVector p1 = new WWVector(-2.0f, 4.0f, -6.0f);
		WWMesh mesh = new WWMesh(2.0f, 4.0f, 6.0f);
		mesh.setMeshPoints(new WWVector[] { shared, p1, shared });
		mesh.setSideMeshPoints(WWConstant.SIDE_TOP, new WWVector[] { shared, p1, shared });

		float initialExtent = mesh.extent;
		mesh.size.scale(0.1f);

		Assert.assertEquals(0.1f, mesh.getMeshPoint(0).x, 1e-4f);
		Assert.assertEquals(0.2f, mesh.getMeshPoint(0).y, 1e-4f);
		Assert.assertEquals(0.3f, mesh.getMeshPoint(0).z, 1e-4f);
		Assert.assertEquals(-0.2f, mesh.getMeshPoint(1).x, 1e-4f);
		Assert.assertEquals(0.4f, mesh.getMeshPoint(1).y, 1e-4f);
		Assert.assertEquals(-0.6f, mesh.getMeshPoint(1).z, 1e-4f);
		Assert.assertSame(mesh.getMeshPoint(0), mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[0]);
		Assert.assertEquals(initialExtent * 0.1f, mesh.extent, 1e-4f);

		// Calling getters again without changing size must not rescale again
		Assert.assertEquals(0.1f, mesh.getMeshPoint(0).x, 1e-4f);

		// Non-uniform direct field edit
		mesh.size.x = 0.4f; // 2x current size.x (0.2)
		mesh.size.y = 0.2f; // 0.5x current size.y (0.4)
		Assert.assertEquals(0.2f, mesh.getMeshPoint(0).x, 1e-4f);
		Assert.assertEquals(0.1f, mesh.getMeshPoint(0).y, 1e-4f);
		Assert.assertEquals(0.3f, mesh.getMeshPoint(0).z, 1e-4f);

		// setSize also rescales points
		mesh.setSize(2.0f, 4.0f, 6.0f);
		Assert.assertEquals(1.0f, mesh.getMeshPoint(0).x, 1e-4f);
		Assert.assertEquals(2.0f, mesh.getMeshPoint(0).y, 1e-4f);
		Assert.assertEquals(3.0f, mesh.getMeshPoint(0).z, 1e-4f);
	}

	@Test
	public void testSizeScaleOnLoadedFlatGlbCloneAndSend() throws IOException {
		// Flat quad in glTF XY plane (MyWorld XZ plane: size.y == 0)
		float[][] verts = new float[][] {
				{ -2.0f, -1.0f, 0.0f },
				{  2.0f, -1.0f, 0.0f },
				{ -2.0f,  1.0f, 0.0f },
				{  2.0f,  1.0f, 0.0f }
		};
		byte[] glbData = createSampleGLB("FlatMesh", verts);
		File tempFile = File.createTempFile("flatScaleMesh", ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(glbData);
		}

		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath());
		Assert.assertEquals(4.0f, mesh.size.x, 1e-3f);
		Assert.assertEquals(0.0f, mesh.size.y, 1e-3f);
		Assert.assertEquals(2.0f, mesh.size.z, 1e-3f);

		WWMesh clone = mesh.clone();
		mesh.size.scale(0.1f);

		// Original is scaled to 1/10th, flat Y axis remains 0 (no NaN/Infinity)
		Assert.assertEquals(-0.2f, mesh.getMeshPoint(0).x, 1e-4f);
		Assert.assertEquals(0.0f, mesh.getMeshPoint(0).y, 1e-4f);
		Assert.assertEquals(-0.1f, mesh.getMeshPoint(0).z, 1e-4f);
		Assert.assertEquals(0.2f, mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[3].x, 1e-4f);
		Assert.assertEquals(0.1f, mesh.getSideMeshPoints(WWConstant.SIDE_TOP)[3].z, 1e-4f);

		// Clone is unaffected by resizing the original
		Assert.assertEquals(4.0f, clone.size.x, 1e-3f);
		Assert.assertEquals(-2.0f, clone.getMeshPoint(0).x, 1e-4f);
		Assert.assertEquals(-1.0f, clone.getMeshPoint(0).z, 1e-4f);

		// Scaling a mesh and sending without reading points first sends scaled points
		clone.size.scale(0.25f);
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		DataOutputStreamX os = new DataOutputStreamX(baos);
		clone.send(os);
		os.flush();

		WWMesh received = new WWMesh();
		received.receive(new DataInputStreamX(new ByteArrayInputStream(baos.toByteArray())));
		Assert.assertEquals(1.0f, received.size.x, 1e-4f);
		Assert.assertEquals(0.5f, received.size.z, 1e-4f);
		Assert.assertEquals(-0.5f, received.getMeshPoint(0).x, 1e-4f);
		Assert.assertEquals(-0.25f, received.getMeshPoint(0).z, 1e-4f);
	}

	@Test
	public void testLoadMeshFromGLBWithNormalsAndConversion() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeTestFloats(bin, new float[] {
				0, 0, 0,
				1, 0, 0,
				0, 1, 0
		});
		// glTF normals (unnormalized on vertex 2 to verify normalization)
		int normOff = writeTestFloats(bin, new float[] {
				0, 1, 0,
				0, 0, 1,
				2, 0, 0
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"meshes\": [{\"name\": \"NormTri\", \"primitives\": [{\n" +
				"    \"attributes\": {\"POSITION\": 0, \"NORMAL\": 1}\n" +
				"  }]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + normOff + ", \"byteLength\": 36}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGLBTemp(json, bin.toByteArray(), "normTri");
		WWVector[] normals = mesh.getMeshNormals();
		Assert.assertNotNull(normals);
		Assert.assertEquals(3, normals.length);
		// glTF (x, y, z) -> MyWorld (x, -z, y)
		assertVec(0.0f, 0.0f, 1.0f, normals[0]);
		assertVec(0.0f, -1.0f, 0.0f, normals[1]);
		assertVec(1.0f, 0.0f, 0.0f, normals[2]);

		WWVector[] sideNormals = mesh.getSideMeshNormals(WWConstant.SIDE_TOP);
		Assert.assertNotNull(sideNormals);
		Assert.assertEquals(3, sideNormals.length);
		assertVec(0.0f, 0.0f, 1.0f, sideNormals[0]);
		assertVec(0.0f, -1.0f, 0.0f, sideNormals[1]);
		assertVec(1.0f, 0.0f, 0.0f, sideNormals[2]);
	}

	@Test
	public void testLoadMeshFromGLBNormalsNonUniformScaleAndNegativeDet() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeTestFloats(bin, new float[] {
				0, 0, 0,
				1, 0, 0,
				0, 1, 0
		});
		float invSqrt2 = (float) (1.0 / Math.sqrt(2.0));
		int normOff = writeTestFloats(bin, new float[] {
				invSqrt2, invSqrt2, 0,
				0, 0, 1,
				0, 0, 1
		});

		// Node 0: non-uniform scale (2, 1, 1) -> inv^T = (0.5, 1, 1)
		// (invSqrt2*0.5, invSqrt2*1, 0) normalized = (1/sqrt(5), 2/sqrt(5), 0)
		// In MyWorld: (1/sqrt(5), 0, 2/sqrt(5))
		String jsonNonUniform = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"mesh\": 0, \"scale\": [2, 1, 1]}],\n" +
				"  \"meshes\": [{\"name\": \"Scaled\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"NORMAL\": 1}}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + normOff + ", \"byteLength\": 36}\n" +
				"  ]\n" +
				"}";

		WWMesh scaledMesh = loadGLBTemp(jsonNonUniform, bin.toByteArray(), "scaledNorms");
		float invSqrt5 = (float) (1.0 / Math.sqrt(5.0));
		assertVec(invSqrt5, 0.0f, 2.0f * invSqrt5, scaledMesh.getMeshNormal(0));
		assertVec(0.0f, -1.0f, 0.0f, scaledMesh.getMeshNormal(1));

		// Node 0: negative determinant reflection (-1, 1, 1) -> winding flipped (i1 <-> i2)
		// Normal (0, 0, 1) reflected across X stays (0, 0, 1) in glTF -> (0, -1, 0) in MyWorld
		// Normal (invSqrt2, invSqrt2, 0) reflected across X becomes (-invSqrt2, invSqrt2, 0) -> (-invSqrt2, 0, invSqrt2) in MyWorld
		String jsonNegDet = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [{\"mesh\": 0, \"scale\": [-1, 1, 1]}],\n" +
				"  \"meshes\": [{\"name\": \"Mirrored\", \"primitives\": [{\"attributes\": {\"POSITION\": 0, \"NORMAL\": 1}}]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + normOff + ", \"byteLength\": 36}\n" +
				"  ]\n" +
				"}";

		WWMesh mirroredMesh = loadGLBTemp(jsonNegDet, bin.toByteArray(), "mirroredNorms");
		assertVec(-invSqrt2, 0.0f, invSqrt2, mirroredMesh.getMeshNormal(0));
		// Indices 1 and 2 swapped due to negative determinant
		assertVec(0.0f, -1.0f, 0.0f, mirroredMesh.getMeshNormal(1));
		assertVec(0.0f, -1.0f, 0.0f, mirroredMesh.getMeshNormal(2));
	}

	@Test
	public void testLoadMeshFromGLBDoubleSidedNegatesBackFaceNormals() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeTestFloats(bin, new float[] {
				0, 0, 0,
				1, 0, 0,
				0, 1, 0
		});
		int normOff = writeTestFloats(bin, new float[] {
				0, 0, 1,
				1, 0, 0,
				0, 1, 0
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"materials\": [{\"doubleSided\": true}],\n" +
				"  \"meshes\": [{\"name\": \"DoubleSided\", \"primitives\": [{\n" +
				"    \"attributes\": {\"POSITION\": 0, \"NORMAL\": 1},\n" +
				"    \"material\": 0\n" +
				"  }]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + normOff + ", \"byteLength\": 36}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGLBTemp(json, bin.toByteArray(), "doubleSidedNorms");
		WWVector[] normals = mesh.getMeshNormals();
		Assert.assertNotNull(normals);
		Assert.assertEquals(6, normals.length);
		// Front face: (n0, n1, n2)
		assertVec(0.0f, -1.0f, 0.0f, normals[0]);
		assertVec(1.0f, 0.0f, 0.0f, normals[1]);
		assertVec(0.0f, 0.0f, 1.0f, normals[2]);
		// Back face: (-n0, -n2, -n1)
		assertVec(0.0f, 1.0f, 0.0f, normals[3]);
		assertVec(0.0f, 0.0f, -1.0f, normals[4]);
		assertVec(-1.0f, 0.0f, 0.0f, normals[5]);
	}

	@Test
	public void testLoadMeshFromGLBMixedAndInterleavedNormals() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		// Interleaved bufferView for prim 0: [pos(3 floats), normal(3 floats)] per vertex (stride = 24)
		int interleavedOff = writeTestFloats(bin, new float[] {
				0, 0, 0,  0, 1, 0,
				1, 0, 0,  0, 1, 0,
				0, 0, 1,  0, 1, 0
		});
		// Prim 1: positions only (no NORMAL attribute)
		int prim1PosOff = writeTestFloats(bin, new float[] {
				0, 0, 0,
				1, 0, 0,
				0, 1, 0
		});

		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"meshes\": [{\"name\": \"Mixed\", \"primitives\": [\n" +
				"    {\"attributes\": {\"POSITION\": 0, \"NORMAL\": 1}},\n" +
				"    {\"attributes\": {\"POSITION\": 2}}\n" +
				"  ]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 0, \"byteOffset\": 12, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + interleavedOff + ", \"byteLength\": 72, \"byteStride\": 24},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + prim1PosOff + ", \"byteLength\": 36}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGLBTemp(json, bin.toByteArray(), "mixedNorms");
		// Prim 0 (SIDE_TOP) has loaded normals: glTF (0,1,0) -> MyWorld (0,0,1)
		WWVector[] topNormals = mesh.getSideMeshNormals(WWConstant.SIDE_TOP);
		Assert.assertNotNull(topNormals);
		Assert.assertEquals(3, topNormals.length);
		assertVec(0.0f, 0.0f, 1.0f, topNormals[0]);
		// Prim 1 (SIDE_SIDE1) has no file normals -> null (renderer generates flat face normals)
		Assert.assertNull(mesh.getSideMeshNormals(WWConstant.SIDE_SIDE1));
		// Combined meshNormals has valid normals for all 6 vertices (prim 1 fallback face normal: (0,-1,0))
		WWVector[] allNormals = mesh.getMeshNormals();
		Assert.assertNotNull(allNormals);
		Assert.assertEquals(6, allNormals.length);
		assertVec(0.0f, 0.0f, 1.0f, allNormals[0]);
		assertVec(0.0f, -1.0f, 0.0f, allNormals[3]);
	}

	@Test
	public void testNormalsWithoutFileRemainNullAndCloneSendScale() throws IOException {
		// Mesh loaded without NORMAL leaves normals null so renderer computes flat face normals
		float[][] verts = new float[][] { { 0, 0, 0 }, { 1, 0, 0 }, { 0, 1, 0 } };
		File noNormFile = File.createTempFile("noNormMesh", ".glb");
		noNormFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(noNormFile)) {
			fos.write(createSampleGLB("NoNorm", verts));
		}
		WWMesh noNormMesh = new WWMesh();
		noNormMesh.loadMeshFromFile(noNormFile.getAbsolutePath());
		Assert.assertNull(noNormMesh.getMeshNormals());
		Assert.assertNull(noNormMesh.getSideMeshNormalsArray());

		// Clone, send/receive, and non-uniform syncMeshScale preserve/update normals
		float invSqrt2 = (float) (1.0 / Math.sqrt(2.0));
		WWMesh mesh = new WWMesh(2.0f, 2.0f, 2.0f);
		mesh.setMeshPoints(new WWVector[] {
				new WWVector(-1, -1, 0),
				new WWVector(1, -1, 0),
				new WWVector(0, 1, 0)
		});
		mesh.setMeshNormals(new WWVector[] {
				new WWVector(invSqrt2, invSqrt2, 0),
				new WWVector(0, 0, 1),
				new WWVector(0, 1, 0)
		});
		mesh.setSideMeshPoints(WWConstant.SIDE_TOP, new WWVector[] {
				new WWVector(-1, -1, 0),
				new WWVector(1, -1, 0),
				new WWVector(0, 1, 0)
		});
		mesh.setSideMeshNormals(WWConstant.SIDE_TOP, new WWVector[] {
				new WWVector(0, 0, 1),
				new WWVector(1, 0, 0),
				new WWVector(0, 1, 0)
		});

		WWMesh clone = mesh.clone();
		WWVector cloneN0 = clone.getMeshNormal(0);
		Assert.assertNotNull(cloneN0);
		cloneN0.set(0, 0, -1);
		assertVec(invSqrt2, invSqrt2, 0.0f, mesh.getMeshNormal(0));

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		DataOutputStreamX os = new DataOutputStreamX(baos);
		mesh.send(os);
		os.flush();

		WWMesh restored = new WWMesh();
		restored.receive(new DataInputStreamX(new ByteArrayInputStream(baos.toByteArray())));
		assertVec(invSqrt2, invSqrt2, 0.0f, restored.getMeshNormal(0));
		WWVector[] restoredTopNormals = restored.getSideMeshNormals(WWConstant.SIDE_TOP);
		Assert.assertNotNull(restoredTopNormals);
		assertVec(0.0f, 0.0f, 1.0f, restoredTopNormals[0]);

		// Non-uniform scale size.x *= 2 -> normal (1,1,0)/sqrt2 transforms via (1/2, 1, 1) -> (1/sqrt5, 2/sqrt5, 0)
		mesh.size.x = 4.0f;
		float invSqrt5 = (float) (1.0 / Math.sqrt(5.0));
		assertVec(invSqrt5, 2.0f * invSqrt5, 0.0f, mesh.getMeshNormal(0));
		assertVec(0.0f, 0.0f, 1.0f, mesh.getMeshNormal(1));
	}

	@Test
	public void testLoadMeshFromGLBSkinnedNormals() throws IOException {
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		int posOff = writeTestFloats(bin, new float[] {
				0, 0, 0,
				1, 0, 0,
				0, 1, 0
		});
		int normOff = writeTestFloats(bin, new float[] {
				1, 0, 0,
				1, 0, 0,
				1, 0, 0
		});
		int jointOff = bin.size();
		bin.write(new byte[] {
				0, 0, 0, 0,
				0, 0, 0, 0,
				0, 0, 0, 0
		});
		int weightOff = writeTestFloats(bin, new float[] {
				1, 0, 0, 0,
				1, 0, 0, 0,
				1, 0, 0, 0
		});
		// Bone rotates +90 degrees around glTF Y axis: (1, 0, 0) -> (0, 0, -1) in glTF -> (0, 1, 0) in MyWorld
		float s45 = (float) Math.sin(Math.PI / 4.0);
		float c45 = (float) Math.cos(Math.PI / 4.0);
		String json = "{\n" +
				"  \"asset\": {\"version\": \"2.0\"},\n" +
				"  \"nodes\": [\n" +
				"    {\"name\": \"Bone0\", \"rotation\": [0, " + s45 + ", 0, " + c45 + "]},\n" +
				"    {\"name\": \"Skinned\", \"mesh\": 0, \"skin\": 0}\n" +
				"  ],\n" +
				"  \"skins\": [{\"joints\": [0]}],\n" +
				"  \"meshes\": [{\"name\": \"SkinnedTri\", \"primitives\": [{\n" +
				"    \"attributes\": {\"POSITION\": 0, \"NORMAL\": 1, \"JOINTS_0\": 2, \"WEIGHTS_0\": 3}\n" +
				"  }]}],\n" +
				"  \"accessors\": [\n" +
				"    {\"bufferView\": 0, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 1, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC3\"},\n" +
				"    {\"bufferView\": 2, \"componentType\": 5121, \"count\": 3, \"type\": \"VEC4\"},\n" +
				"    {\"bufferView\": 3, \"componentType\": 5126, \"count\": 3, \"type\": \"VEC4\"}\n" +
				"  ],\n" +
				"  \"bufferViews\": [\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + posOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + normOff + ", \"byteLength\": 36},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + jointOff + ", \"byteLength\": 12},\n" +
				"    {\"buffer\": 0, \"byteOffset\": " + weightOff + ", \"byteLength\": 48}\n" +
				"  ]\n" +
				"}";

		WWMesh mesh = loadGLBTemp(json, bin.toByteArray(), "skinnedNorms");
		Assert.assertNotNull(mesh.getMeshNormals());
		assertVec(0.0f, 1.0f, 0.0f, mesh.getMeshNormal(0));
		assertVec(0.0f, 1.0f, 0.0f, mesh.getMeshNormal(1));
		assertVec(0.0f, 1.0f, 0.0f, mesh.getMeshNormal(2));
	}

	private WWMesh loadGLBTemp(String json, byte[] binData, String prefix) throws IOException {
		File tempFile = File.createTempFile(prefix, ".glb");
		tempFile.deleteOnExit();
		try (FileOutputStream fos = new FileOutputStream(tempFile)) {
			fos.write(packageGLB(json, binData));
		}
		WWMesh mesh = new WWMesh();
		mesh.loadMeshFromFile(tempFile.getAbsolutePath());
		return mesh;
	}

	private static int writeTestFloats(ByteArrayOutputStream out, float[] values) throws IOException {
		int offset = out.size();
		ByteBuffer buf = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (float v : values) {
			buf.putFloat(v);
		}
		out.write(buf.array());
		return offset;
	}

	private static void assertVec(float ex, float ey, float ez, WWVector actual) {
		Assert.assertNotNull(actual);
		Assert.assertEquals("x", ex, actual.x, 1e-4f);
		Assert.assertEquals("y", ey, actual.y, 1e-4f);
		Assert.assertEquals("z", ez, actual.z, 1e-4f);
	}

	private static File createTempDirectory(String prefix) throws IOException {
		File temp = File.createTempFile(prefix, "");
		if (!temp.delete() || !temp.mkdirs()) {
			throw new IOException("Failed to create temp directory: " + temp);
		}
		return temp;
	}

	private byte[] packageGLB(String json, byte[] binData) {
		byte[] jsonRaw = json.getBytes(StandardCharsets.UTF_8);
		int jsonPadding = (4 - (jsonRaw.length % 4)) % 4;
		int jsonChunkLen = jsonRaw.length + jsonPadding;
		int binPadding = (4 - (binData.length % 4)) % 4;
		int binChunkLen = binData.length + binPadding;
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
}
