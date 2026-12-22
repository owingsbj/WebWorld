package com.gallantrealm.webworld.model;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;

import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.model.WWMesh;
import com.gallantrealm.myworld.model.WWMeshAnimationData;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;

/**
 * Drives glTF/GLB animations on a {@link WWMesh} (or descendant meshes of an avatar root)
 * in response to slide, collide, and timer events, mirroring {@link HumanMotionBehavior}.
 * <p>
 * Supports automatic matching of common animation clip names (such as Idle, Walk, Run,
 * Swim, Tread, Fall, Jump) as well as explicit per-state clip name overrides for custom
 * glTF/GLB naming conventions.
 */
public class MeshMotionBehavior extends Behavior {
	private static final long serialVersionUID = 1L;

	private static final int STATE_IDLE = 0;
	private static final int STATE_WALK = 1;
	private static final int STATE_WALK_BACK = 2;
	private static final int STATE_RUN = 3;
	private static final int STATE_TREAD = 4;
	private static final int STATE_SWIM = 5;
	private static final int STATE_FALL = 6;
	private static final int STATE_JUMP = 7;

	private static final String[] IDLE_ALIASES = {
			"idle", "standing", "stand", "breathing", "breathing idle", "breathing_idle", "rest"
	};
	private static final String[] WALK_ALIASES = {
			"walking", "walk", "walk_forward", "walkforward", "walk forward", "flying_idle"
	};
	private static final String[] WALK_BACK_ALIASES = {
			"walkback", "walk_back", "walk back", "walking_back", "walking back",
			"walkingbackwards", "walk_backward", "walkbackward", "walk backward",
			"backward", "backwards", "flying_idle"
	};
	private static final String[] RUN_ALIASES = {
			"running", "run", "sprint", "sprinting", "jog", "jogging", "run_forward", "runforward", "fast_flying"
	};
	private static final String[] TREAD_ALIASES = {
			"treading", "tread", "tread_water", "treadwater", "tread water",
			"float", "floating", "swim_idle", "swimidle", "swim idle"
	};
	private static final String[] SWIM_ALIASES = {
			"swimming", "swim", "swim_forward", "swimforward", "swim forward"
	};
	private static final String[] FALL_ALIASES = {
			"falling", "fall", "in_air", "inair", "in air", "air"
	};
	private static final String[] JUMP_ALIASES = {
			"jumping", "jump", "jump_up", "jumpup", "jump up"
	};

	// Explicit clip name overrides (null = auto-resolve; "" = disabled)
	private String idleAnimation;
	private String walkAnimation;
	private String walkBackAnimation;
	private String runAnimation;
	private String swimAnimation;
	private String treadAnimation;
	private String fallAnimation;
	private String jumpAnimation;

	// Optional explicit mesh target (null = drive owner if WWMesh, else animated WWMesh descendants)
	private WWMesh targetMesh;

	// Timing & motion thresholds
	private int timerInterval = 100;
	private long contactTimeoutMs = 500;
	private float walkThreshold = 0.05f;
	private float runThreshold = 2.0f;
	private float swimThreshold = 0.25f;
	private float jumpThreshold = 0.5f;

	// Playback speed scaling
	private float walkReferenceSpeed = 1.0f;
	private float runReferenceSpeed = 4.0f;
	private float swimReferenceSpeed = 1.0f;
	private float minPlaybackSpeed = 0.25f;
	private float maxPlaybackSpeed = 2.5f;
	private boolean reverseWalkForBackward = true;
	private float velocitySmoothing = 0.25f;

	// Behavior options
	private boolean climbSlopes = true;
	private boolean playSounds = true;
	private int stepsPerCycle = 2;
	private int strokesPerCycle = 1;
	private boolean jumpLoop = false;

	// Transient runtime state
	private transient long lastSlidOnSolid = Long.MIN_VALUE;
	private transient long lastSlidThruLiquid = Long.MIN_VALUE;
	private transient WWObject lastSlidOnObject;
	private transient float smoothVelocityForward;
	private transient float smoothVelocityLateral;
	private transient long lastTimerWorldTime = Long.MIN_VALUE;
	private transient String activeSoundClip;
	private transient float soundCyclePhase;
	private transient int currentState = STATE_IDLE;
	private transient IdentityHashMap<WWMeshAnimationData, ResolvedClips> resolvedClipCache;

	private static final class ResolvedClips {
		String idle;
		String walk;
		String walkBack;
		String run;
		String tread;
		String swim;
		String fall;
		String jump;
	}

	public MeshMotionBehavior() {
		setTimer(timerInterval);
	}

	private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
		in.defaultReadObject();
		resetTransientState();
	}

	@Override
	public MeshMotionBehavior clone() {
		MeshMotionBehavior clone = (MeshMotionBehavior) super.clone();
		clone.resetTransientState();
		return clone;
	}

	private void resetTransientState() {
		lastSlidOnSolid = Long.MIN_VALUE;
		lastSlidThruLiquid = Long.MIN_VALUE;
		lastSlidOnObject = null;
		smoothVelocityForward = 0.0f;
		smoothVelocityLateral = 0.0f;
		lastTimerWorldTime = Long.MIN_VALUE;
		activeSoundClip = null;
		soundCyclePhase = 0.0f;
		currentState = STATE_IDLE;
		resolvedClipCache = null;
	}

	private void invalidateResolvedCache() {
		if (resolvedClipCache != null) {
			resolvedClipCache.clear();
		}
	}

	private long getCurrentWorldTime(WWObject object) {
		WWWorld activeWorld = (world != null) ? world : (object != null ? object.world : null);
		return activeWorld != null ? activeWorld.getWorldTime() : 0L;
	}

	@Override
	public boolean slideEvent(WWObject object, WWObject nearObject, WWVector proximity) {
		if (object == null || nearObject == null) {
			return false;
		}
		long now = getCurrentWorldTime(object);
		if (nearObject.solid) {
			lastSlidOnSolid = now;
			lastSlidOnObject = nearObject;

			// Allow climbing steep solid surfaces, matching HumanMotionBehavior
			if (climbSlopes && proximity != null && proximity.length() > 1e-6f) {
				float verticle = proximity.clone().normalize().cross(new WWVector(0, 0, 1)).length();
				if (verticle > 0.5f) {
					object.getVelocity().z += 0.15f * verticle;
				}
			}
		} else if (nearObject.density > object.density) {
			lastSlidThruLiquid = now;
			lastSlidOnObject = nearObject;
		}
		return false;
	}

	@Override
	public boolean collideEvent(WWObject object, WWObject nearObject, WWVector proximity) {
		slideEvent(object, nearObject, proximity);
		return false;
	}

	@Override
	public boolean timerEvent(WWObject object) {
		if (object == null) {
			setTimer(timerInterval);
			return false;
		}

		long now = getCurrentWorldTime(object);
		float dtSeconds = 0.0f;
		if (lastTimerWorldTime != Long.MIN_VALUE && now > lastTimerWorldTime) {
			dtSeconds = (now - lastTimerWorldTime) / 1000.0f;
		}
		lastTimerWorldTime = now;

		WWVector localVel = object.getVelocity().clone().antirotate(object.getRotation());
		// MyWorld avatar forward is local -Y (matching ClientModel and glTF +Z -> MyWorld -Y)
		float velocityForward = -localVel.y;
		float velocityLateral = localVel.x;
		float alpha = Math.max(0.01f, Math.min(1.0f, velocitySmoothing));
		smoothVelocityForward = alpha * velocityForward + (1.0f - alpha) * smoothVelocityForward;
		smoothVelocityLateral = alpha * velocityLateral + (1.0f - alpha) * smoothVelocityLateral;

		float horizontalSpeed = (float) Math.sqrt(
				smoothVelocityForward * smoothVelocityForward + smoothVelocityLateral * smoothVelocityLateral);
		boolean movingBackward = smoothVelocityForward < -walkThreshold
				&& FastMath.abs(smoothVelocityForward) >= FastMath.abs(smoothVelocityLateral);

		boolean onSolid = lastSlidOnSolid != Long.MIN_VALUE && (now - lastSlidOnSolid) < contactTimeoutMs;
		boolean inLiquid = !onSolid && lastSlidThruLiquid != Long.MIN_VALUE && (now - lastSlidThruLiquid) < contactTimeoutMs;

		WWVector thrust = object.getThrust();
		float thrustZ = (thrust != null) ? thrust.z : 0.0f;
		if (targetMesh != null && targetMesh != object) {
			WWVector targetThrust = targetMesh.getThrust();
			if (targetThrust != null && targetThrust.z > thrustZ) {
				thrustZ = targetThrust.z;
			}
		}

		int desiredState;
		if (thrustZ > jumpThreshold) {
			desiredState = STATE_JUMP;
		} else if (onSolid) {
			if (horizontalSpeed < walkThreshold) {
				desiredState = STATE_IDLE;
			} else if (movingBackward && horizontalSpeed <= runThreshold) {
				desiredState = STATE_WALK_BACK;
			} else if (horizontalSpeed <= runThreshold) {
				desiredState = STATE_WALK;
			} else {
				desiredState = STATE_RUN;
			}
		} else if (inLiquid) {
			if (horizontalSpeed < swimThreshold) {
				desiredState = STATE_TREAD;
			} else {
				desiredState = STATE_SWIM;
			}
		} else {
			desiredState = STATE_FALL;
		}
		currentState = desiredState;

		WWMesh primaryMesh = driveTargetMeshes(object, desiredState, horizontalSpeed, movingBackward);

		if (playSounds && primaryMesh != null && lastSlidOnObject != null
				&& lastSlidOnObject.getImpactSound() != null) {
			updateCycleSound(object, primaryMesh, desiredState, horizontalSpeed, movingBackward, dtSeconds);
		} else if (!onSolid && !inLiquid) {
			activeSoundClip = null;
			soundCyclePhase = 0.0f;
		}

		setTimer(timerInterval);
		return false;
	}

	private WWMesh driveTargetMeshes(WWObject object, int desiredState, float horizontalSpeed, boolean movingBackward) {
		if (targetMesh != null) {
			applyStateToMesh(targetMesh, desiredState, horizontalSpeed, movingBackward);
			return targetMesh;
		}
		if (object instanceof WWMesh) {
			WWMesh mesh = (WWMesh) object;
			applyStateToMesh(mesh, desiredState, horizontalSpeed, movingBackward);
			return mesh;
		}
		return driveDescendantMeshes(object, desiredState, horizontalSpeed, movingBackward);
	}

	private WWMesh driveDescendantMeshes(WWObject parent, int desiredState, float horizontalSpeed, boolean movingBackward) {
		WWObject[] children = parent.getChildren();
		if (children == null || children.length == 0) {
			return null;
		}
		WWMesh firstMesh = null;
		for (int i = 0; i < children.length; i++) {
			WWObject child = children[i];
			if (child == null) {
				continue;
			}
			if (child instanceof WWMesh && ((WWMesh) child).getAnimationData() != null) {
				WWMesh mesh = (WWMesh) child;
				applyStateToMesh(mesh, desiredState, horizontalSpeed, movingBackward);
				if (firstMesh == null) {
					firstMesh = mesh;
				}
			}
			WWMesh nested = driveDescendantMeshes(child, desiredState, horizontalSpeed, movingBackward);
			if (firstMesh == null && nested != null) {
				firstMesh = nested;
			}
		}
		return firstMesh;
	}

	private void applyStateToMesh(WWMesh mesh, int desiredState, float horizontalSpeed, boolean movingBackward) {
		WWMeshAnimationData data = mesh.getAnimationData();
		if (data == null) {
			return;
		}
		ResolvedClips clips = getResolvedClips(mesh, data);

		String clipToPlay = null;
		float playbackSpeed = 1.0f;
		boolean loop = true;

		switch (desiredState) {
			case STATE_IDLE:
				clipToPlay = clips.idle;
				playbackSpeed = 1.0f;
				break;

			case STATE_WALK:
				clipToPlay = clips.walk;
				playbackSpeed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
				break;

			case STATE_WALK_BACK:
				if (clips.walkBack != null) {
					clipToPlay = clips.walkBack;
					playbackSpeed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
				} else if (clips.walk != null) {
					clipToPlay = clips.walk;
					float speed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
					playbackSpeed = reverseWalkForBackward ? -speed : speed;
				}
				break;

			case STATE_RUN:
				if (movingBackward && clips.walkBack != null) {
					clipToPlay = clips.walkBack;
					playbackSpeed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
				} else if (clips.run != null) {
					clipToPlay = clips.run;
					float speed = scaleSpeed(horizontalSpeed, runReferenceSpeed);
					playbackSpeed = (movingBackward && reverseWalkForBackward) ? -speed : speed;
				} else if (clips.walk != null) {
					clipToPlay = clips.walk;
					float speed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
					playbackSpeed = (movingBackward && reverseWalkForBackward) ? -speed : speed;
				}
				break;

			case STATE_TREAD:
				if (clips.tread != null) {
					clipToPlay = clips.tread;
					playbackSpeed = 1.0f;
				} else if (clips.idle != null) {
					clipToPlay = clips.idle;
					playbackSpeed = 1.0f;
				} else if (clips.swim != null) {
					clipToPlay = clips.swim;
					playbackSpeed = Math.max(minPlaybackSpeed, 0.5f);
				}
				break;

			case STATE_SWIM:
				if (clips.swim != null) {
					clipToPlay = clips.swim;
					float speed = scaleSpeed(horizontalSpeed, swimReferenceSpeed);
					playbackSpeed = (movingBackward && reverseWalkForBackward) ? -speed : speed;
				} else if (clips.tread != null) {
					clipToPlay = clips.tread;
					playbackSpeed = 1.0f;
				} else if (clips.walk != null) {
					clipToPlay = clips.walk;
					float speed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
					playbackSpeed = (movingBackward && reverseWalkForBackward) ? -speed : speed;
				}
				break;

			case STATE_JUMP:
				if (clips.jump != null) {
					clipToPlay = clips.jump;
					playbackSpeed = 1.0f;
					loop = jumpLoop;
				} else if (clips.fall != null) {
					clipToPlay = clips.fall;
					playbackSpeed = 1.0f;
				} else if (clips.idle != null) {
					clipToPlay = clips.idle;
					playbackSpeed = 1.0f;
				}
				break;

			case STATE_FALL:
			default:
				if (clips.fall != null) {
					clipToPlay = clips.fall;
				} else if (clips.idle != null) {
					clipToPlay = clips.idle;
				}
				break;
		}

		if (clipToPlay != null && mesh.hasAnimation(clipToPlay)) {
			mesh.startAnimation(clipToPlay, playbackSpeed, 1.0f, loop);
		} else if (mesh.hasActiveMeshAnimation()) {
			mesh.stopAnimation();
		}
	}

	private void updateCycleSound(WWObject object, WWMesh mesh, int desiredState,
								  float horizontalSpeed, boolean movingBackward, float dtSeconds) {
		int eventsPerCycle;
		if (desiredState == STATE_WALK || desiredState == STATE_WALK_BACK || desiredState == STATE_RUN) {
			eventsPerCycle = stepsPerCycle;
		} else if (desiredState == STATE_SWIM) {
			eventsPerCycle = strokesPerCycle;
		} else {
			activeSoundClip = null;
			soundCyclePhase = 0.0f;
			return;
		}

		if (eventsPerCycle <= 0) {
			return;
		}

		WWMeshAnimationData data = mesh.getAnimationData();
		if (data == null) {
			return;
		}
		ResolvedClips clips = getResolvedClips(mesh, data);
		String clipName;
		float playbackSpeed;
		if (desiredState == STATE_SWIM) {
			clipName = clips.swim != null ? clips.swim : (clips.tread != null ? clips.tread : clips.walk);
			playbackSpeed = clips.swim != null
					? scaleSpeed(horizontalSpeed, swimReferenceSpeed)
					: (clips.tread != null ? 1.0f : scaleSpeed(horizontalSpeed, walkReferenceSpeed));
		} else if (desiredState == STATE_RUN) {
			if (movingBackward && clips.walkBack != null) {
				clipName = clips.walkBack;
				playbackSpeed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
			} else if (clips.run != null) {
				clipName = clips.run;
				playbackSpeed = scaleSpeed(horizontalSpeed, runReferenceSpeed);
			} else {
				clipName = clips.walk;
				playbackSpeed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
			}
		} else {
			clipName = (desiredState == STATE_WALK_BACK && clips.walkBack != null) ? clips.walkBack : clips.walk;
			playbackSpeed = scaleSpeed(horizontalSpeed, walkReferenceSpeed);
		}

		if (clipName == null) {
			activeSoundClip = null;
			soundCyclePhase = 0.0f;
			return;
		}

		float duration = mesh.getAnimationDuration(clipName);
		if (duration <= 0.0f) {
			return;
		}

		if (!clipName.equals(activeSoundClip)) {
			activeSoundClip = clipName;
			soundCyclePhase = 0.0f;
			return;
		}

		if (dtSeconds <= 0.0f) {
			return;
		}

		float prevScaled = soundCyclePhase * eventsPerCycle;
		float nextPhase = soundCyclePhase + (dtSeconds * FastMath.abs(playbackSpeed)) / duration;
		float nextScaled = nextPhase * eventsPerCycle;
		if ((int) Math.floor(nextScaled) > (int) Math.floor(prevScaled)) {
			playMotionSound(object, lastSlidOnObject.getImpactSound(), 0.05f * horizontalSpeed);
		}
		soundCyclePhase = nextPhase % 1.0f;
	}

	/**
	 * Plays a footstep or swim-stroke sound. Protected so subclasses or tests can observe or customize sound playback.
	 */
	protected void playMotionSound(WWObject object, String soundName, float volume) {
		object.playSound(soundName, volume);
	}

	private float scaleSpeed(float linearSpeed, float referenceSpeed) {
		float ref = referenceSpeed > 1e-4f ? referenceSpeed : 1.0f;
		float scaled = FastMath.abs(linearSpeed) / ref;
		return Math.max(minPlaybackSpeed, Math.min(maxPlaybackSpeed, scaled));
	}

	private ResolvedClips getResolvedClips(WWMesh mesh, WWMeshAnimationData data) {
		if (resolvedClipCache == null) {
			resolvedClipCache = new IdentityHashMap<>();
		}
		ResolvedClips cached = resolvedClipCache.get(data);
		if (cached != null) {
			return cached;
		}
		String[] names = mesh.getAnimationNames();
		ResolvedClips resolved = new ResolvedClips();
		resolved.idle = resolveClip(mesh, names, idleAnimation, IDLE_ALIASES, STATE_IDLE);
		resolved.walk = resolveClip(mesh, names, walkAnimation, WALK_ALIASES, STATE_WALK);
		resolved.walkBack = resolveClip(mesh, names, walkBackAnimation, WALK_BACK_ALIASES, STATE_WALK_BACK);
		resolved.run = resolveClip(mesh, names, runAnimation, RUN_ALIASES, STATE_RUN);
		resolved.tread = resolveClip(mesh, names, treadAnimation, TREAD_ALIASES, STATE_TREAD);
		resolved.swim = resolveClip(mesh, names, swimAnimation, SWIM_ALIASES, STATE_SWIM);
		resolved.fall = resolveClip(mesh, names, fallAnimation, FALL_ALIASES, STATE_FALL);
		resolved.jump = resolveClip(mesh, names, jumpAnimation, JUMP_ALIASES, STATE_JUMP);
		resolvedClipCache.put(data, resolved);
		return resolved;
	}

	private static String resolveClip(WWMesh mesh, String[] names, String explicitName, String[] aliases, int state) {
		if (names == null || names.length == 0) {
			return null;
		}
		if (explicitName != null) {
			if (explicitName.isEmpty()) {
				return null; // explicitly disabled
			}
			if (mesh.hasAnimation(explicitName)) {
				return explicitName;
			}
			for (int i = 0; i < names.length; i++) {
				if (names[i] != null && names[i].equalsIgnoreCase(explicitName)) {
					return names[i];
				}
			}
			String explicitLeaf = extractLeafName(explicitName);
			for (int i = 0; i < names.length; i++) {
				if (names[i] != null && extractLeafName(names[i]).equals(explicitLeaf)) {
					return names[i];
				}
			}
			return null;
		}

		// Pass 1: case-insensitive exact match on full clip name
		for (int a = 0; a < aliases.length; a++) {
			String alias = aliases[a];
			for (int i = 0; i < names.length; i++) {
				if (names[i] != null && names[i].trim().toLowerCase(Locale.ROOT).equals(alias)) {
					return names[i];
				}
			}
		}

		// Pass 2: case-insensitive exact match on leaf name after '|', '/', or ':'
		for (int a = 0; a < aliases.length; a++) {
			String alias = aliases[a];
			for (int i = 0; i < names.length; i++) {
				if (names[i] != null) {
					String leaf = extractLeafName(names[i]);
					if (leaf.equals(alias)) {
						return names[i];
					}
				}
			}
		}

		// Pass 3: token-based match on leaf name (preferring the shortest matching name)
		String bestMatch = null;
		for (int i = 0; i < names.length; i++) {
			String candidate = names[i];
			if (candidate == null) {
				continue;
			}
			List<String> tokens = tokenizeLeafName(candidate);
			if (matchesStateTokens(state, tokens)) {
				if (bestMatch == null || candidate.length() < bestMatch.length()) {
					bestMatch = candidate;
				}
			}
		}
		return bestMatch;
	}

	private static String extractLeafName(String clipName) {
		int sep = Math.max(clipName.lastIndexOf('|'), Math.max(clipName.lastIndexOf('/'), clipName.lastIndexOf(':')));
		String leaf = (sep >= 0 && sep + 1 < clipName.length()) ? clipName.substring(sep + 1) : clipName;
		return leaf.trim().toLowerCase(Locale.ROOT);
	}

	private static List<String> tokenizeLeafName(String clipName) {
		int sep = Math.max(clipName.lastIndexOf('|'), Math.max(clipName.lastIndexOf('/'), clipName.lastIndexOf(':')));
		String leaf = (sep >= 0 && sep + 1 < clipName.length()) ? clipName.substring(sep + 1) : clipName;
		List<String> tokens = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		for (int i = 0; i < leaf.length(); i++) {
			char c = leaf.charAt(i);
			if (Character.isLetterOrDigit(c)) {
				if (current.length() > 0 && Character.isUpperCase(c)
						&& Character.isLowerCase(leaf.charAt(i - 1))) {
					tokens.add(current.toString().toLowerCase(Locale.ROOT));
					current.setLength(0);
				}
				current.append(c);
			} else if (current.length() > 0) {
				tokens.add(current.toString().toLowerCase(Locale.ROOT));
				current.setLength(0);
			}
		}
		if (current.length() > 0) {
			tokens.add(current.toString().toLowerCase(Locale.ROOT));
		}
		return tokens;
	}

	private static boolean containsAny(List<String> tokens, String... values) {
		for (int i = 0; i < tokens.size(); i++) {
			String token = tokens.get(i);
			for (int j = 0; j < values.length; j++) {
				if (token.equals(values[j])) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean matchesStateTokens(int state, List<String> tokens) {
		if (tokens.isEmpty()) {
			return false;
		}
		switch (state) {
			case STATE_WALK_BACK:
				return containsAny(tokens, "walk", "walking")
						&& containsAny(tokens, "back", "backward", "backwards", "reverse");
			case STATE_WALK:
				return containsAny(tokens, "walk", "walking")
						&& !containsAny(tokens, "back", "backward", "backwards", "reverse", "left", "right", "strafe");
			case STATE_RUN:
				return containsAny(tokens, "run", "running", "sprint", "sprinting", "jog", "jogging")
						&& !containsAny(tokens, "back", "backward", "backwards", "left", "right", "strafe");
			case STATE_TREAD:
				return containsAny(tokens, "tread", "treading", "float", "floating")
						|| (containsAny(tokens, "swim", "swimming") && containsAny(tokens, "idle", "stand", "tread"));
			case STATE_SWIM:
				return containsAny(tokens, "swim", "swimming") && !containsAny(tokens, "idle");
			case STATE_IDLE:
				return containsAny(tokens, "idle", "stand", "standing")
						&& !containsAny(tokens, "swim", "swimming", "water");
			case STATE_FALL:
				return containsAny(tokens, "fall", "falling");
			case STATE_JUMP:
				return containsAny(tokens, "jump", "jumping");
			default:
				return false;
		}
	}

	// --- Clip Name Getters & Setters ---

	public String getIdleAnimation() {
		return idleAnimation;
	}

	public void setIdleAnimation(String idleAnimation) {
		this.idleAnimation = idleAnimation;
		invalidateResolvedCache();
	}

	public String getWalkAnimation() {
		return walkAnimation;
	}

	public void setWalkAnimation(String walkAnimation) {
		this.walkAnimation = walkAnimation;
		invalidateResolvedCache();
	}

	public String getWalkBackAnimation() {
		return walkBackAnimation;
	}

	public void setWalkBackAnimation(String walkBackAnimation) {
		this.walkBackAnimation = walkBackAnimation;
		invalidateResolvedCache();
	}

	public String getRunAnimation() {
		return runAnimation;
	}

	public void setRunAnimation(String runAnimation) {
		this.runAnimation = runAnimation;
		invalidateResolvedCache();
	}

	public String getSwimAnimation() {
		return swimAnimation;
	}

	public void setSwimAnimation(String swimAnimation) {
		this.swimAnimation = swimAnimation;
		invalidateResolvedCache();
	}

	public String getTreadAnimation() {
		return treadAnimation;
	}

	public void setTreadAnimation(String treadAnimation) {
		this.treadAnimation = treadAnimation;
		invalidateResolvedCache();
	}

	public String getFallAnimation() {
		return fallAnimation;
	}

	public void setFallAnimation(String fallAnimation) {
		this.fallAnimation = fallAnimation;
		invalidateResolvedCache();
	}

	public String getJumpAnimation() {
		return jumpAnimation;
	}

	public void setJumpAnimation(String jumpAnimation) {
		this.jumpAnimation = jumpAnimation;
		invalidateResolvedCache();
	}

	// --- Target & Tuning Getters / Setters ---

	public WWMesh getTargetMesh() {
		return targetMesh;
	}

	public void setTargetMesh(WWMesh targetMesh) {
		this.targetMesh = targetMesh;
	}

	public int getTimerInterval() {
		return timerInterval;
	}

	public void setTimerInterval(int timerInterval) {
		this.timerInterval = Math.max(10, timerInterval);
	}

	public long getContactTimeoutMs() {
		return contactTimeoutMs;
	}

	public void setContactTimeoutMs(long contactTimeoutMs) {
		this.contactTimeoutMs = Math.max(0L, contactTimeoutMs);
	}

	public float getWalkThreshold() {
		return walkThreshold;
	}

	public void setWalkThreshold(float walkThreshold) {
		this.walkThreshold = Math.max(0.0f, walkThreshold);
	}

	public float getRunThreshold() {
		return runThreshold;
	}

	public void setRunThreshold(float runThreshold) {
		this.runThreshold = Math.max(0.0f, runThreshold);
	}

	public float getSwimThreshold() {
		return swimThreshold;
	}

	public void setSwimThreshold(float swimThreshold) {
		this.swimThreshold = Math.max(0.0f, swimThreshold);
	}

	public float getJumpThreshold() {
		return jumpThreshold;
	}

	public void setJumpThreshold(float jumpThreshold) {
		this.jumpThreshold = Math.max(0.0f, jumpThreshold);
	}

	public float getWalkReferenceSpeed() {
		return walkReferenceSpeed;
	}

	public void setWalkReferenceSpeed(float walkReferenceSpeed) {
		this.walkReferenceSpeed = Math.max(0.01f, walkReferenceSpeed);
	}

	public float getRunReferenceSpeed() {
		return runReferenceSpeed;
	}

	public void setRunReferenceSpeed(float runReferenceSpeed) {
		this.runReferenceSpeed = Math.max(0.01f, runReferenceSpeed);
	}

	public float getSwimReferenceSpeed() {
		return swimReferenceSpeed;
	}

	public void setSwimReferenceSpeed(float swimReferenceSpeed) {
		this.swimReferenceSpeed = Math.max(0.01f, swimReferenceSpeed);
	}

	public float getMinPlaybackSpeed() {
		return minPlaybackSpeed;
	}

	public void setMinPlaybackSpeed(float minPlaybackSpeed) {
		this.minPlaybackSpeed = Math.max(0.01f, minPlaybackSpeed);
	}

	public float getMaxPlaybackSpeed() {
		return maxPlaybackSpeed;
	}

	public void setMaxPlaybackSpeed(float maxPlaybackSpeed) {
		this.maxPlaybackSpeed = Math.max(0.01f, maxPlaybackSpeed);
	}

	public boolean isReverseWalkForBackward() {
		return reverseWalkForBackward;
	}

	public void setReverseWalkForBackward(boolean reverseWalkForBackward) {
		this.reverseWalkForBackward = reverseWalkForBackward;
	}

	public float getVelocitySmoothing() {
		return velocitySmoothing;
	}

	public void setVelocitySmoothing(float velocitySmoothing) {
		this.velocitySmoothing = Math.max(0.01f, Math.min(1.0f, velocitySmoothing));
	}

	public boolean isClimbSlopes() {
		return climbSlopes;
	}

	public void setClimbSlopes(boolean climbSlopes) {
		this.climbSlopes = climbSlopes;
	}

	public boolean isPlaySounds() {
		return playSounds;
	}

	public void setPlaySounds(boolean playSounds) {
		this.playSounds = playSounds;
	}

	public int getStepsPerCycle() {
		return stepsPerCycle;
	}

	public void setStepsPerCycle(int stepsPerCycle) {
		this.stepsPerCycle = Math.max(0, stepsPerCycle);
	}

	public int getStrokesPerCycle() {
		return strokesPerCycle;
	}

	public void setStrokesPerCycle(int strokesPerCycle) {
		this.strokesPerCycle = Math.max(0, strokesPerCycle);
	}

	public boolean isJumpLoop() {
		return jumpLoop;
	}

	public void setJumpLoop(boolean jumpLoop) {
		this.jumpLoop = jumpLoop;
	}

	/**
	 * Returns the current motion state name ({@code "idle"}, {@code "walking"},
	 * {@code "walking_back"}, {@code "running"}, {@code "treading"}, {@code "swimming"},
	 * {@code "falling"}, or {@code "jumping"}).
	 */
	public String getMotionState() {
		switch (currentState) {
			case STATE_IDLE:
				return "idle";
			case STATE_WALK:
				return "walking";
			case STATE_WALK_BACK:
				return "walking_back";
			case STATE_RUN:
				return "running";
			case STATE_TREAD:
				return "treading";
			case STATE_SWIM:
				return "swimming";
			case STATE_JUMP:
				return "jumping";
			case STATE_FALL:
			default:
				return "falling";
		}
	}
}
