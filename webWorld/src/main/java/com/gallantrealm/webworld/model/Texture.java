package com.gallantrealm.webworld.model;

import static com.gallantrealm.webworld.model.World.worldPrefixUrl;

import com.gallantrealm.myworld.android.AndroidClientModel;
import com.gallantrealm.myworld.model.WWTexture;

public class Texture extends WWTexture {
	private static final long serialVersionUID = 1L;

	public Texture() {
	}

	public Texture(String url) {
		super(worldPrefixUrl(url));
	}

	public Texture(String url, float scaleX, float scaleY) {
		super(worldPrefixUrl(url), scaleX, scaleY);
	}

	public Texture(String url, float scaleX, float scaleY, float rotation) {
		super(worldPrefixUrl(url), scaleX, scaleY, rotation);
	}

	public Texture(String url, float scaleX, float scaleY, float rotation, float offsetX, float offsetY) {
		super(worldPrefixUrl(url), scaleX, scaleY, rotation, offsetX, offsetY);
	}

	public Texture(String url, float scaleX, float scaleY, float rotation, float offsetX, float offsetY, boolean pixelate) {
		super(worldPrefixUrl(url), scaleX, scaleY, rotation, offsetX, offsetY, pixelate);
	}

	@Override
	public void setName(String name) {
		super.setName(worldPrefixUrl(name));
	}

}
