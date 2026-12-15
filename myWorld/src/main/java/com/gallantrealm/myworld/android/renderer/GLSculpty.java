package com.gallantrealm.myworld.android.renderer;

import android.graphics.Bitmap;

import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.model.WWSculpty;

/**
 * Creates a primitive with a complex surface shape composed from a two dimensional array of rectangles.  The points
 * on the surface are derived from the RGB values on a texture (the sculptyTexture).
 */
public class GLSculpty extends GLObject {

	public GLSculpty(IRenderer renderer, WWSculpty sculpty, long worldTime) {
		super(renderer, sculpty, worldTime);
		buildRendering();
	}

	public void buildRendering() {
		WWSculpty sculpty = (WWSculpty) this.object;
		float sizeX = sculpty.size.x;
		float sizeY = sculpty.size.y;
		float sizeZ = sculpty.size.z;
		String sculptyImage = sculpty.getSculptyImage();

		Bitmap bitmap = (Bitmap) renderer.getTextureRenderer().getTextureBitmap(sculptyImage);

		if (bitmap != null) {
			int width = bitmap.getWidth();
			int height = bitmap.getHeight();
			GLSurface surface = new GLSurface(width, height);
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					int pixel = bitmap.getPixel(x, y);
					float px = (((pixel >> 16) & 0xFF) / 255.0f - 0.5f) * sizeX;
					float py = (((pixel >> 8) & 0xFF) / 255.0f - 0.5f) * sizeY;
					float pz = ((pixel & 0xFF) / 255.0f - 0.5f) * sizeZ;
					surface.setVertex(x, y, px, py, pz);
				}
			}
			surface.generateNormals(sculpty.closed, sculpty.closed);
			sides[1] = surface;
			bitmap.recycle();
		}
	}

	@Override
	public void updateRendering() {

	}
}
