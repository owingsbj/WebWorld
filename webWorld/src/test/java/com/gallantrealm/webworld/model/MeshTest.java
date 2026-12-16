package com.gallantrealm.webworld.model;

import org.junit.Assert;
import org.junit.Test;

public class MeshTest {

	@Test
	public void testMeshCreation() {
		Mesh mesh = new Mesh();
		Assert.assertTrue(mesh.isPenetratable());
		Assert.assertEquals(16, mesh.getCellsX());
		Assert.assertEquals(16, mesh.getCellsY());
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
	}

	@Test
	public void testLoadMeshFromGLB() {
		Mesh mesh = new Mesh();
		mesh.loadMeshFromGLB("test.glb");
		mesh.loadMeshFromGLB("test.glb", "MyMesh");
	}
}
