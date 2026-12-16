package com.gallantrealm.myworld.android.renderer;

import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.model.SideAttributes;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWParticleEmitter;

import android.opengl.GLES20;
import android.opengl.Matrix;

/**
 * Creates a primitive with a complex surface shape composed from a two dimensional array of rectangles. Three types of terrain are possible: flat, cylindrical, and spherical. A flat terrain can be used for land and other large flat surfaces.
 * Cylindrical is useful for "carved" objects such as statues and limbs of an avatar. Spherical terrain can simulate round objects like the head of an avatar or a model of a planet.
 */
public class GLParticleEmitter extends GLObject {

	WWParticleEmitter emitter;

	public GLParticleEmitter(IRenderer renderer, WWParticleEmitter emitter, long worldTime) {
		super(renderer, emitter, worldTime);
		this.emitter = emitter;
		buildRendering();
	}

	public void buildRendering() {

		// Create a simple box to use only for picking draws
		float sizeX = object.size.x;
		float sizeY = object.size.y;
		float sizeZ = object.size.z;
		Point2f[] polygon = new Point2f[] { new Point2f(-0.5f, -0.5f), new Point2f(0.5f, -0.5f), new Point2f(0.5f, 0.5f), new Point2f(-0.5f, 0.5f) };
		int nvertices = polygon.length;
		Point3f[] sweepPath = new Point3f[] { new Point3f(0.0f, 0.0f, -0.5f), new Point3f(0.0f, 0.0f, 0.5f) };
		Point2f[] sweepRadius = new Point2f[] { new Point2f(1.0f, 1.0f), new Point2f(1.0f, 1.0f) };
		int firstVertex = (int) (0* polygon.length);
		int lastVertex = (int) (1.0f * polygon.length - 0.0001);

		// --------------------------
		// Create the base.
		// --------------------------

		GLGridSurface baseGeometry;
		baseGeometry = new GLGridSurface(2, 2);
		baseGeometry.setVertex(0, 0,
				sweepPath[0].x + polygon[0].x * sweepRadius[0].x,
				sweepPath[0].y + polygon[0].y * sweepRadius[0].y,
				sweepPath[0].z);
		baseGeometry.setVertex(0, 1,
				sweepPath[0].x + polygon[1].x * sweepRadius[0].x,
				sweepPath[0].y + polygon[1].y * sweepRadius[0].y,
				sweepPath[0].z);
		baseGeometry.setVertex(1, 1,
				sweepPath[0].x + polygon[2].x * sweepRadius[0].x,
				sweepPath[0].y + polygon[2].y * sweepRadius[0].y,
				sweepPath[0].z);
		baseGeometry.setVertex(1, 0,
				sweepPath[0].x + polygon[3].x * sweepRadius[0].x,
				sweepPath[0].y + polygon[3].y * sweepRadius[0].y,
				sweepPath[0].z);
		adjustGeometry(baseGeometry, sizeX, sizeY, sizeZ, 0, 0, 0, 0, 0);
		adjustTextureCoords(baseGeometry, WWObject.SIDE_BOTTOM);
		baseGeometry.generateNormals();
		setSide(WWObject.SIDE_BOTTOM, baseGeometry);

		// --------------------------
		// Create the sides
		// --------------------------

		int nsweeps = sweepPath.length;
		// For flat sides, split the vertices up evenly for the number of sides
		// currently assuming 4 sides
		int nsides = 4;
		int verticesPerSide = nvertices / nsides;
		for (int side = 0; side < nsides; side++) {
			int startVertex = Math.max(firstVertex, side * verticesPerSide);
			int endVertex = Math.min(lastVertex, (side + 1) * verticesPerSide - 1);
			if (startVertex <= endVertex) {
				GLGridSurface sideGeometry = new GLGridSurface(endVertex - startVertex + 2, nsweeps);
				int vertex = 0;
				for (int v = startVertex; v <= endVertex + 1; v++) {
					for (int i = 0; i < nsweeps; i++) {
						if (v < polygon.length) {
							sideGeometry.setVertex(v - startVertex, i,
									sweepPath[i].x + polygon[v].x * sweepRadius[i].x,
									sweepPath[i].y + polygon[v].y * sweepRadius[i].y,
									sweepPath[i].z);
						} else {
							sideGeometry.setVertex(v - startVertex, i,
									sweepPath[i].x + polygon[0].x * sweepRadius[i].x,
									sweepPath[i].y + polygon[0].y * sweepRadius[i].y,
									sweepPath[i].z);
						}
					}
				}
				adjustGeometry(sideGeometry, sizeX, sizeY, sizeZ, 0, 0, 0, 0, 0);
				sideGeometry.generateNormals();
				adjustTextureCoords(sideGeometry, WWObject.SIDE_SIDE1 + side);
				setSide(WWObject.SIDE_SIDE1 + side, sideGeometry);
			}
		}

		// --------------------------
		// Create the top
		// --------------------------

		GLGridSurface topGeometry = new GLGridSurface(2, 2);
		topGeometry.setVertex(0, 0,
				sweepPath[nsweeps - 1].x + polygon[0].x * sweepRadius[nsweeps - 1].x,
				sweepPath[nsweeps - 1].y + polygon[0].y * sweepRadius[nsweeps - 1].y,
				sweepPath[nsweeps - 1].z);
		topGeometry.setVertex(1, 0,
				sweepPath[nsweeps - 1].x + polygon[1].x * sweepRadius[nsweeps - 1].x,
				sweepPath[nsweeps - 1].y + polygon[1].y * sweepRadius[nsweeps - 1].y,
				sweepPath[nsweeps - 1].z);
		topGeometry.setVertex(1, 1,
				sweepPath[nsweeps - 1].x + polygon[2].x * sweepRadius[nsweeps - 1].x,
				sweepPath[nsweeps - 1].y + polygon[2].y * sweepRadius[nsweeps - 1].y,
				sweepPath[nsweeps - 1].z);
		topGeometry.setVertex(0, 1,
				sweepPath[nsweeps - 1].x + polygon[3].x * sweepRadius[nsweeps - 1].x,
				sweepPath[nsweeps - 1].y + polygon[3].y * sweepRadius[nsweeps - 1].y,
				sweepPath[nsweeps - 1].z);
		adjustGeometry(topGeometry, sizeX, sizeY, sizeZ, 0, 0, 0, 0, 0);
		topGeometry.generateNormals();
		adjustTextureCoords(topGeometry, WWObject.SIDE_TOP);
		setSide(WWObject.SIDE_TOP, topGeometry);
	}

	float[] particleBuffer;
	private float[] particleVerticesScratch;
	private short[] particleExtrasScratch;
	private final float[] modelMatrixScratch = new float[16];

	@Override
	public void draw(Shader shader, float[] viewMatrix, long worldTime, int drawType, boolean drawtrans, int lod) {
		if (drawType == DRAW_TYPE_SHADOW || shader instanceof DepthShader) {
			return;
		}
		if (drawType == DRAW_TYPE_PICKING) {
			float[] modelMatrix = getAnimatedModelMatrix(worldTime);
			shader.setModelMatrix(modelMatrix);
			Matrix.setIdentityM(textureMatrix, 0);
			int id = object.getId();
			float red = (((id & 0xF00) >> 8) + 0.5f) / 16.0f;
			float green = (((id & 0x00F0) >> 4) + 0.5f) / 16.0f;
			float blue = ((id & 0x00F) + 0.5f) / 16.0f;
			float alpha = 1.0f;
			int textureId = renderer.getTextureRenderer().getTexture("white", true);
			if (textureId != lastTextureId) {
				GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
				GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
				lastTextureId = textureId;
			}
			int bumpTextureId = renderer.getTextureRenderer().getNormalTexture("white", true);
			if (bumpTextureId != lastBumpTextureId) {
				GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
				GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bumpTextureId);
				lastBumpTextureId = bumpTextureId;
			}
			for (int i = 0; i < sides.length; i++) {
				if (sides[i] != null) {
					sides[i].draw(shader, drawType, textureMatrix, red, green, blue, alpha, 0.0f, true, false, lod);
				}
			}
			return;
		}
		if (emitter.particles == null || !emitter.animating) { // no particles yet
			return;
		}
		SideAttributes sideAttributes = object.sideAttributes[WWObject.SIDE_ALL];
		float trans = sideAttributes.transparency;
		if (trans == 1.0 || trans > 0.0 && !drawtrans) {
			return;
		}
		float red = sideAttributes.color.getRed();
		float green = sideAttributes.color.getGreen();
		float blue = sideAttributes.color.getBlue();
		float shininess = sideAttributes.shininess;
		if (drawType == DRAW_TYPE_LEFT_EYE) { // red side
			red = (red * 3 + green + blue) / 5.0f;
			green = 0;
			blue = 0;
		} else if (drawType == DRAW_TYPE_RIGHT_EYE) { // cyan side
			red = 0;
			green = (green * 3 + red) / 4.0f;
			blue = (blue * 3 + red) / 4.0f;
		}
		float alpha = 1.0f - trans;

		int fullBright = 1;
		Matrix.setIdentityM(textureMatrix, 0);
		if (!object.fixed) { // for fixed the texture matrix is baked into the texture coords
			Matrix.scaleM(textureMatrix, 0, 1.0f / sideAttributes.texture.scaleX, 1.0f / sideAttributes.texture.scaleY, 1.0f);
			Matrix.translateM(textureMatrix, 0, sideAttributes.texture.offsetX + 0.5f, sideAttributes.texture.offsetY + 0.5f, 0.0f);
			float textureRotation = sideAttributes.texture.rotation;
			if (textureRotation != 0.0f) {
				Matrix.rotateM(textureMatrix, 0, textureRotation, 0.0f, 0.0f, 1.0f);
			}
		}
		String textureUrl = sideAttributes.texture.name;
		int textureId = renderer.getTextureRenderer().getTexture(textureUrl, sideAttributes.texture.pixelated);
		if (textureId != lastTextureId) {
			GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
			GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
			lastTextureId = textureId;
		}
		int bumpTextureId = renderer.getTextureRenderer().getNormalTexture(textureUrl, sideAttributes.texture.pixelated);
		if (bumpTextureId != lastBumpTextureId) {
			GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
			GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bumpTextureId);
			lastBumpTextureId = bumpTextureId;
		}

		// fill in vertices
		int particleCount = emitter.particleCount;
		if (particleVerticesScratch == null || particleVerticesScratch.length < 3 * particleCount) {
			particleVerticesScratch = new float[3 * particleCount];
		}
		if (particleExtrasScratch == null || particleExtrasScratch.length < 2 * particleCount) {
			particleExtrasScratch = new short[2 * particleCount];
		}
		for (int i = 0; i < particleCount; i++) {
			particleVerticesScratch[3 * i] = emitter.particles[i].position.x;
			particleVerticesScratch[3 * i + 1] = emitter.particles[i].position.y;
			particleVerticesScratch[3 * i + 2] = emitter.particles[i].position.z;
			// TODO include velocity and time since last move to smoothen animation
			particleExtrasScratch[2 * i] = (short) (emitter.particles[i].size * 100);
			particleExtrasScratch[2 * i + 1] = (short) (emitter.particles[i].alpha * 100);
			// TODO possibly include size and alpha velocities as well?
		}
		Matrix.setIdentityM(modelMatrixScratch, 0);
		shader.setModelMatrix(modelMatrixScratch);
		// draw points
		shader.drawPoints(particleCount, particleVerticesScratch, particleExtrasScratch, textureMatrix, red, green, blue, alpha, shininess, fullBright, true);
	}

	@Override
	public void updateRendering() {
		buildRendering(); // rebuild it for now
	}

}
