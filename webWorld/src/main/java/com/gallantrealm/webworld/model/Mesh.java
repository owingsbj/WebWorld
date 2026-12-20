package com.gallantrealm.webworld.model;

import org.mozilla.javascript.Function;
import com.gallantrealm.myworld.model.WWMesh;

public class Mesh extends WWMesh {
	private static final long serialVersionUID = 1L;

	private EventBehavior eventBehavior;
	private AnimationBehavior animationBehavior;

	public Mesh() {
		penetratable = true;
	}

	private EventBehavior getEventBehavior() {
		if (eventBehavior == null) {
			eventBehavior = new EventBehavior();
			addBehavior(eventBehavior);
		}
		return eventBehavior;
	}

	private AnimationBehavior getAnimationBehavior() {
		if (animationBehavior == null) {
			animationBehavior = new AnimationBehavior();
			addBehavior(animationBehavior);
		}
		return animationBehavior;
	}

	public void setOnTouch(Function f) {
		getEventBehavior().onTouch = f;
	}

	public Function getOnTouch() {
		return getEventBehavior().onTouch;
	}

	public void setOnPress(Function f) {
		getEventBehavior().onPress = f;
	}

	public Function getOnPress() {
		return getEventBehavior().onPress;
	}

	public void setOnDrag(Function f) {
		getEventBehavior().onDrag = f;
	}

	public Function getOnDrag() {
		return getEventBehavior().onDrag;
	}

	public void setOnRelease(Function f) {
		getEventBehavior().onRelease = f;
	}

	public Function getOnRelease() {
		return getEventBehavior().onRelease;
	}

	public void setOnCollide(Function f) {
		getEventBehavior().onCollide = f;
	}

	public Function getOnCollide() {
		return getEventBehavior().onCollide;
	}

	public void setOnSlide(Function f) {
		getEventBehavior().onSlide = f;
	}

	public Function getOnSlide() {
		return getEventBehavior().onSlide;
	}

	public void setOnStopSlide(Function f) {
		getEventBehavior().onStopSlide = f;
	}

	public Function getOnStopSlide() {
		return getEventBehavior().onStopSlide;
	}

	public void setTimer(int millis) {
		getEventBehavior().setTimer(millis);
	}

	public int getTimer() {
		return getEventBehavior().getTimer();
	}

	public void setOnTimer(Function f) {
		getEventBehavior().onTimer = f;
	}

	public Function getOnTimer() {
		return getEventBehavior().onTimer;
	}

	@Override
	public void startAnimation(String type) {
		startAnimation(type, 1.0f, 1.0f);
	}

	@Override
	public void startAnimation(String type, float speed, float range) {
		System.out.println("Mesh.startAnimation "+type);
		if (type == null) {
			stopAnimation();
			return;
		}
		if (hasAnimation(type)) {
			System.out.println("Yep, running it");
			if (animationBehavior != null) {
				animationBehavior.stop();
			}
			super.startAnimation(type, speed, range);
		} else {
			System.out.println("Nope, no such animation");
			super.stopAnimation();
			getAnimationBehavior().start(type, speed, range);
		}
	}

	@Override
	public void startAnimation(String type, float speed, float range, boolean loop) {
		if (type == null) {
			stopAnimation();
			return;
		}
		if (hasAnimation(type)) {
			if (animationBehavior != null) {
				animationBehavior.stop();
			}
			super.startAnimation(type, speed, range, loop);
		} else {
			super.stopAnimation();
			getAnimationBehavior().start(type, speed, range);
		}
	}

	@Override
	public void stopAnimation() {
		super.stopAnimation();
		if (animationBehavior != null) {
			animationBehavior.stop();
		}
	}

	@Override
	public void loadMeshFromFile(String fileUrl, String meshName) {
		super.loadMeshFromFile(World.worldPrefixUrl(fileUrl), meshName);
	}

	@Override
	public void loadMeshFromFile(String fileUrl) {
		loadMeshFromFile(fileUrl, null);
	}

}
