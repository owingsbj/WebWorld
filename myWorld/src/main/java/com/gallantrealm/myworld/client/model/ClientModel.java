package com.gallantrealm.myworld.client.model;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import com.amazon.device.ads.AdRegistration;
import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.AcknowledgePurchaseResponseListener;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClient.BillingResponseCode;
import com.android.billingclient.api.BillingClient.SkuType;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.SkuDetails;
import com.android.billingclient.api.SkuDetailsParams;
import com.android.billingclient.api.SkuDetailsResponseListener;
import com.gallantrealm.android.MessageDialog;
import com.gallantrealm.myworld.FastMath;
import com.gallantrealm.myworld.android.AdDialog;
import com.gallantrealm.myworld.android.AndroidClientModel;
import com.gallantrealm.myworld.android.BuildConfig;
import com.gallantrealm.myworld.android.GallantActivity;
import com.gallantrealm.myworld.android.PauseAction;
import com.gallantrealm.myworld.android.R;
import com.gallantrealm.myworld.android.ShowWorldActivity;
import com.gallantrealm.myworld.android.TexturePickerDialog;
import com.gallantrealm.myworld.android.themes.DefaultTheme;
import com.gallantrealm.myworld.android.themes.Theme;
import com.gallantrealm.myworld.communication.ClientRequest;
import com.gallantrealm.myworld.communication.Communications;
import com.gallantrealm.myworld.communication.ConnectRequest;
import com.gallantrealm.myworld.communication.ConnectResponse;
import com.gallantrealm.myworld.communication.Connection;
import com.gallantrealm.myworld.communication.CreateObjectRequest;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;
import com.gallantrealm.myworld.communication.DeleteObjectRequest;
import com.gallantrealm.myworld.communication.MoveObjectRequest;
import com.gallantrealm.myworld.communication.PauseWorldRequest;
import com.gallantrealm.myworld.communication.ResumeWorldRequest;
import com.gallantrealm.myworld.communication.SendMessageRequest;
import com.gallantrealm.myworld.communication.TCPCommunications;
import com.gallantrealm.myworld.communication.ThrustObjectRequest;
import com.gallantrealm.myworld.communication.TouchObjectRequest;
import com.gallantrealm.myworld.communication.UpdateEntityRequest;
import com.gallantrealm.myworld.communication.UpdateObjectRequest;
import com.gallantrealm.myworld.communication.UpdateWorldPropertiesRequest;
import com.gallantrealm.myworld.model.WWEntity;
import com.gallantrealm.myworld.model.WWObject;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWUser;
import com.gallantrealm.myworld.model.WWVector;
import com.gallantrealm.myworld.model.WWWorld;
import com.gallantrealm.myworld.server.MyWorldServer;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Bitmap.CompressFormat;
import android.graphics.Bitmap.Config;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.media.MediaPlayer;
import android.os.Environment;
import android.os.PowerManager;
import android.os.Vibrator;
import android.preference.PreferenceManager;
import android.util.Log;
import android.view.InputDevice;
import uk.co.labbookpages.WavFile;

/**
 * This class maintains information shared within the client. Controls and actions in the client act upon the data in this model. Other views, control panels,
 * actions will listen on events from this model and update their state accordingly.
 * This provides a clean separation of model from view, implementing the Document-View design pattern.
 */
public abstract class ClientModel {

	public static AndroidClientModel getClientModel() {
		if (clientModel == null) {
			clientModel = new AndroidClientModel();
		}
		return clientModel;
	}

	public static AndroidClientModel clientModel;

	// General settings for camera perspectives
	public float initiallyFacingDistance = 6;
	public float behindDistance = 2;
	public float behindTilt = 5;
	public float birdsEyeHeight = 50;
	public float wayBehindDistance = 12;
	public float wayBehindTilt = 30;
	public float minCameraDistance = 0.5f;
	public float maxCameraDistance = 250f;

	public boolean limitCameraDistance = true;
	public static final int FULLVERSION = 0;
	public static final int GOOGLE = 1;
	public static final int AMAZON = 2;
	public static final int FREEVERSION = 3;
	public static final int market = GOOGLE;

	private static final int NSCORES = 24;
	private static final int NAVATARS = 24;
	static final String SKU_FULL_VERSION = "fullversion";
	public static final int MAX_LOG_LINES = 5;

	public Logger logger = Logger.getLogger("com.gallantrealm.myworld.client");
	public Preferences preferences;

	// Private data

	public final ArrayList<ClientModelChangedListener> listeners;
	public WWWorld world;
	public boolean localWorld;
	public String worldAddressField = "";
	public String locationField = "";
	public String userNameField = "";
	public String messageField = "";
	public final Communications communications;
	public Connection requestConnection;
	public UpdatesThread updatesThread;
	public String lastMessageReceived = "";
	public WWObject selectedObject;
	public WWVector selectedPoint;
	public boolean editing;
	public int userId;
	public RequestThread requestThread;
	public boolean addingMember;
	public int lastCreatedObjectId;
	public int viewpoint;
	public boolean stereoscopic;
	public boolean paused;

	// Preferences variables. These are kept in statics just in case they cannot be saved to preferences.
	// Static will allow them to be shared across all instances of client applets in the browser session
	public static boolean localPhysicsThread = true;
	public static float fieldOfView = 90;
	public static int frameRate = 30;
	public static int actualFrameRate;  // what is actually being experienced
	public static boolean displayActualFrameRate = false;
	public static boolean antialias = false;
	public static String[] logMessages = new String[MAX_LOG_LINES];

	// Camera position information
	public WWObject cameraObject;
	public float cameraPan = 0.0f;
	public float cameraTilt = 5.0f;
	public float cameraDistance = 1.0f;
	// TODO Have default distance, height, and tilt selectable by the user
	public float cameraPanVelocity = 0.0f;
	public float cameraTiltVelocity = 0.0f;
	public float cameraDistanceVelocity = 0.0f;
	public float cameraSlideX = 0.0f;
	public float cameraSlideY = 0.0f;
	public float cameraSlideZ = 0.0f;
	public float cameraSlideXVelocity = 0.0f;
	public float cameraSlideYVelocity = 0.0f;
	public float cameraSlideZVelocity = 0.0f;

	public float dampedCameraLocationX;
	public float dampedCameraLocationY;
	public float dampedCameraLocationZ;
	public float dampedCameraTilt;
	public float dampedCameraPan;

	public float cameraDampRate; // higher moves camera slower

	// Camera damp and tracking fields
	public float dampXCamera;
	public float dampYCamera;
	public float dampZCamera;
	public float dampCameraVelocityX;
	public float dampCameraVelocityY;
	public float dampCameraVelocityZ;
	public float dampCameraDistance;
	public float absoluteCameraPan; // including avatar tracking
	public float absoluteCameraTilt;

	public long lastCameraAdjustTime = 0;
	public float lastLimitedCameraDistance = cameraDistance;

	private final WWVector scratchCameraPoint = new WWVector();
	private final WWVector scratchPoint = new WWVector();
	private final WWVector scratchCameraLocation = new WWVector();
	private final WWVector scratchPosition = new WWVector();
	private final WWVector scratchTempPoint = new WWVector();
	private final WWVector scratchPenetrationVector = new WWVector();
	private final WWQuaternion scratchRotation = new WWQuaternion();
	private final WWQuaternion scratchCameraObjectRotation = new WWQuaternion();
	private final WWVector lastDeterminedCameraPosition = new WWVector();

	private AlertListener alertListener;

	static {
		for (int i = 0; i < MAX_LOG_LINES; i++) {
			logMessages[i] = "";
		}
	}

	// Constructor
	public ClientModel() {
		listeners = new ArrayList<ClientModelChangedListener>();
		try {
			preferences = Preferences.userNodeForPackage(this.getClass());
		} catch (SecurityException e) {
		}
		// world = new WWWorld();
		if (preferences != null) {
			initFromPreferences();
		}
		communications = new TCPCommunications();
	}

	public boolean isLocalWorld() {
		return localWorld;
	}

	public Communications getCommunications() {
		return communications;
	}

	protected void initFromPreferences() {
		String fieldOfViewString = preferences.get("FieldOfView", "90.0");
		setFieldOfView(Float.parseFloat(fieldOfViewString));
		String frameRateString;
		if (Runtime.getRuntime().availableProcessors() > 1) {
			frameRateString = preferences.get("FrameRate", "16"); // 60 fps
		} else {
			frameRateString = preferences.get("FrameRate", "33"); // 30 fps
		}
		setFrameRate(Integer.parseInt(frameRateString));
		String antialiasString = preferences.get("Antialias", "false");
		setAntialias(Boolean.parseBoolean(antialiasString));
		String localPhysicsThreadString = preferences.get("LocalPhysicsThread", "true");
		setLocalPhysicsThread(Boolean.parseBoolean(localPhysicsThreadString));
	}

	public void initializeCameraPosition() {
		cameraPan = 0.0f;
		cameraTilt = 5.0f;
		cameraDistance = 1.0f;
		cameraPanVelocity = 0.0f;
		cameraTiltVelocity = 0.0f;
		cameraDistanceVelocity = 0.0f;
		cameraSlideX = 0.0f;
		cameraSlideY = 0.0f;
		cameraSlideZ = 0.0f;
		cameraSlideXVelocity = 0.0f;
		cameraSlideYVelocity = 0.0f;
		cameraSlideZVelocity = 0.0f;

		initializeDampedCameraPosition();
	}

	public void initializeDampedCameraPosition() {
		dampXCamera = getCameraSlideX();
		dampYCamera = getCameraSlideY();
		dampZCamera = getCameraSlideZ();
		setDampedCameraLocation(dampXCamera, dampYCamera, dampZCamera);
		setDampedCameraPan(getCameraPan());
		setDampedCameraTilt(getCameraTilt());
		dampCameraDistance = getCameraDistance();
		lastCameraAdjustTime = 0;
		lastLimitedCameraDistance = getCameraDistance();
	}

	public WWVector getAdjustedCameraPosition() {
		float x = dampXCamera + dampCameraDistance * (float) Math.sin(FastMath.TORADIAN * absoluteCameraPan) * (float) Math.cos(FastMath.TORADIAN * absoluteCameraTilt);
		float y = dampYCamera + dampCameraDistance * (float) Math.cos(FastMath.TORADIAN * absoluteCameraPan) * (float) Math.cos(FastMath.TORADIAN * absoluteCameraTilt);
		float z = dampZCamera + (float) Math.sin(FastMath.TORADIAN * absoluteCameraTilt) * dampCameraDistance;
		return new WWVector(x, y, z);
	}

	public WWVector getLastDeterminedCameraPosition() {
		return lastDeterminedCameraPosition;
	}

	public float getAbsoluteCameraPan() {
		return absoluteCameraPan;
	}

	public float getAbsoluteCameraTilt() {
		return absoluteCameraTilt;
	}

	/**
	 * Move the camera to the current camera position, pan, tilt and distance. This also dampens the camera movements, to make the shifting of the camera more obvious and natural.
	 */
	public final void positionCamera(long time) {
		if (world == null) {
			return;
		}
		scratchCameraPoint.set(0, 0, 0);
		float cameraPan = getCameraPan();
		float cameraPanVelocity = getCameraPanVelocity();
		float cameraTilt = getCameraTilt();
		float cameraTiltVelocity = getCameraTiltVelocity();
		float cameraDistance = getCameraDistance();
		float cameraDistanceVelocity = getCameraDistanceVelocity();
		WWObject cameraObject = getCameraObject();

		WWObject avatar = getAvatar();
		if (cameraObject == null) {
			cameraObject = avatar; // so the camera will look at something!
		}
		if (cameraObject != null) {
			cameraObject.getAbsoluteAnimatedRotation(scratchCameraObjectRotation, time);
		} else {
			scratchCameraObjectRotation.set(1.0f, 0, 0, 0);
		}
		float cameraSlideX = getCameraSlideX();
		float cameraSlideY = getCameraSlideY();
		float cameraSlideZ = getCameraSlideZ();
		float cameraSlideXVelocity = getCameraSlideXVelocity();
		float cameraSlideYVelocity = getCameraSlideYVelocity();
		float cameraSlideZVelocity = getCameraSlideZVelocity();

		// Apply camera velocities
		if (lastCameraAdjustTime > 0 && world != null) {
			float timeDelta = (time - lastCameraAdjustTime) / 1000.0f;
			cameraSlideX += cameraSlideXVelocity * timeDelta;
			cameraSlideY += cameraSlideYVelocity * timeDelta;
			cameraSlideZ += cameraSlideZVelocity * timeDelta;
			cameraPan += cameraPanVelocity * timeDelta;
			cameraTilt += cameraTiltVelocity * timeDelta;
			cameraTilt = FastMath.min(89, FastMath.max(-89, cameraTilt));
			cameraDistance += (cameraDistance * cameraDistanceVelocity) * timeDelta;
			setCameraSlide(cameraSlideX, cameraSlideY, cameraSlideZ);
			setCameraPan(cameraPan);
			setCameraTilt(cameraTilt);
			setCameraDistance(cameraDistance);
		}
		lastCameraAdjustTime = time;

		// Adjust camera position based on tracking object
		if (cameraObject != null) {
			cameraObject.getAbsoluteAnimatedPosition(scratchCameraPoint, time);
			if (avatar == cameraObject && cameraDistance < 10 && cameraDistance > 1) {
				scratchPoint.set(0, 0, 0.75f);
				cameraObject.rotate(scratchPoint, scratchCameraObjectRotation);
				scratchCameraPoint.add(scratchPoint); // so avatar is in lower part of screen
			}
		}

		// Adjust camera position based on camera slide
		float slideCameraPointX = scratchCameraPoint.x + (float) Math.cos(FastMath.TORADIAN * cameraPan) * cameraSlideX - (float) Math.sin(FastMath.TORADIAN * cameraPan) * (float) Math.sin(FastMath.TORADIAN * cameraTilt) * cameraSlideY
				- (float) Math.sin(FastMath.TORADIAN * cameraPan) * (float) Math.cos(FastMath.TORADIAN * cameraTilt) * cameraSlideZ;
		float slideCameraPointY = scratchCameraPoint.y - (float) Math.sin(FastMath.TORADIAN * cameraPan) * cameraSlideX - (float) Math.cos(FastMath.TORADIAN * cameraPan) * (float) Math.sin(FastMath.TORADIAN * cameraTilt) * cameraSlideY
				- (float) Math.cos(FastMath.TORADIAN * cameraPan) * (float) Math.cos(FastMath.TORADIAN * cameraTilt) * cameraSlideZ;
		float slideCameraPointZ = scratchCameraPoint.z + (float) Math.cos(FastMath.TORADIAN * cameraTilt) * cameraSlideY - (float) Math.sin(FastMath.TORADIAN * cameraTilt) * cameraSlideZ;

		// limit camera according to unpenetratable objects
		float limitedCameraDistance = cameraDistance;
		if (limitCameraDistance) {
			if (lastLimitedCameraDistance < cameraDistance) {
				limitedCameraDistance = Math.min(cameraDistance, lastLimitedCameraDistance / 0.5f);
			} else {
				limitedCameraDistance = cameraDistance;
			}
			WWObject[] objects = world.getObjects();
			int lastObjectIndex = world.lastObjectIndex;
			boolean penetrated = true;
			while (penetrated) {
				penetrated = false;
				for (int i = 0; i <= lastObjectIndex; i++) {
					WWObject object = objects[i];
					if (object != null && !object.deleted && !object.penetratable && object.solid && !object.phantom) {
						if (cameraObject != null && avatar != null && (cameraObject == avatar || cameraObject.isDescendantOf(avatar))) { // viewing the avatar or a component of it
							scratchCameraLocation.x = slideCameraPointX + limitedCameraDistance * (float) Math.sin(FastMath.TORADIAN * (cameraPan - scratchCameraObjectRotation.getYaw())) * (float) Math.cos(FastMath.TORADIAN * (cameraTilt + scratchCameraObjectRotation.getPitch()));
							if (cameraDistance < 10) {
								scratchCameraLocation.y = slideCameraPointY + limitedCameraDistance * (float) Math.cos(FastMath.TORADIAN * (cameraPan - scratchCameraObjectRotation.getYaw())) * (float) Math.cos(FastMath.TORADIAN * (cameraTilt + scratchCameraObjectRotation.getPitch()));
								scratchCameraLocation.z = slideCameraPointZ + (float) Math.sin(FastMath.TORADIAN * cameraTilt) * limitedCameraDistance;
							} else {
								scratchCameraLocation.y = slideCameraPointY + limitedCameraDistance * (float) Math.cos(FastMath.TORADIAN * cameraPan) * (float) Math.cos(FastMath.TORADIAN * cameraTilt);
								scratchCameraLocation.z = slideCameraPointZ + (float) Math.sin(FastMath.TORADIAN * cameraTilt) * limitedCameraDistance;
							}
						} else {
							scratchCameraLocation.x = slideCameraPointX + limitedCameraDistance * (float) Math.sin(FastMath.TORADIAN * cameraPan) * (float) Math.cos(FastMath.TORADIAN * cameraTilt);
							scratchCameraLocation.y = slideCameraPointY + limitedCameraDistance * (float) Math.cos(FastMath.TORADIAN * cameraPan) * (float) Math.cos(FastMath.TORADIAN * cameraTilt);
							scratchCameraLocation.z = slideCameraPointZ + (float) Math.sin(FastMath.TORADIAN * cameraTilt) * limitedCameraDistance;
						}
						scratchCameraLocation.z -= 0.25; // fudge factor to avoid camera showing under ground surface
						// First, see if the objects are "close". If they are, it is worth
						// determining if they actually overlap
						object.getPosition(scratchPosition);
						float extent = object.extent;
						if (object.parentId != 0 || (Math.abs(scratchPosition.x - scratchCameraLocation.x) < extent && Math.abs(scratchPosition.y - scratchCameraLocation.y) < extent && Math.abs(scratchPosition.z - scratchCameraLocation.z) < extent)) {
							object.getRotation(scratchRotation);
							object.getPenetration(scratchCameraLocation, scratchPosition, scratchRotation, time, scratchTempPoint, scratchPenetrationVector);
							if (scratchPenetrationVector != null && scratchPenetrationVector.length() > 0 && limitedCameraDistance > 0.25) {
								if (Math.abs(scratchPenetrationVector.z) > FastMath.max(Math.abs(scratchPenetrationVector.x), Math.abs(scratchPenetrationVector.y)) && cameraTilt < 45.0) {
									cameraTilt += 1.0;
									setCameraTilt(cameraTilt);
								} else {
									limitedCameraDistance = limitedCameraDistance * 0.5f;
								}
								penetrated = true;
								break;
							}
						}
					}
				}
			}
			lastDeterminedCameraPosition.set(scratchCameraLocation.x, scratchCameraLocation.y, scratchCameraLocation.z);
		} else {
			lastDeterminedCameraPosition.set(slideCameraPointX, slideCameraPointY, slideCameraPointZ);
		}
		lastLimitedCameraDistance = limitedCameraDistance;

		// Dampen camera, to give the user a better understanding of the position change
		if (cameraObject != null && cameraDampRate > 0) {
			if (world.dampenCamera()) {
				dampXCamera = (slideCameraPointX + cameraDampRate * dampXCamera) / (cameraDampRate + 1);
				dampYCamera = (slideCameraPointY + cameraDampRate * dampYCamera) / (cameraDampRate + 1);
				dampZCamera = (slideCameraPointZ + cameraDampRate * dampZCamera) / (cameraDampRate + 1);
			} else {
				WWVector cameraVelocity = cameraObject.getVelocity();

				dampCameraVelocityX = (cameraVelocity.x + cameraDampRate * dampCameraVelocityX) / (cameraDampRate + 1);
				dampCameraVelocityY = (cameraVelocity.y + cameraDampRate * dampCameraVelocityY) / (cameraDampRate + 1);
				dampCameraVelocityZ = (cameraVelocity.z + cameraDampRate * dampCameraVelocityZ) / (cameraDampRate + 1);

				dampXCamera = slideCameraPointX - 0.01f * dampCameraVelocityX;
				dampYCamera = slideCameraPointY - 0.01f * dampCameraVelocityY;
				dampZCamera = slideCameraPointZ - 0.01f * dampCameraVelocityZ;
			}

		} else {
			dampXCamera = slideCameraPointX;
			dampYCamera = slideCameraPointY;
			dampZCamera = slideCameraPointZ; // to avoid shaky's
		}

		float dampCameraPan = (cameraPan + cameraDampRate * getDampedCameraPan()) / (cameraDampRate + 1);
		float dampCameraTilt = (cameraTilt + cameraDampRate * getDampedCameraTilt()) / (cameraDampRate + 1);
		if (cameraObject != null && avatar != null && (avatar == cameraObject || cameraObject.isDescendantOf(avatar))) {
			if (cameraDistance < 10) {
				absoluteCameraPan = dampCameraPan - scratchCameraObjectRotation.getYaw();
			} else {
				absoluteCameraPan = dampCameraPan;
			}
			if (cameraDistance < 10) {
				if (avatar == cameraObject) {
					absoluteCameraTilt = dampCameraTilt - scratchCameraObjectRotation.getPitch();
				} else {
					absoluteCameraTilt = cameraTilt - scratchCameraObjectRotation.getPitch();
				}
			} else {
				absoluteCameraTilt = dampCameraTilt;
			}
		} else {
			absoluteCameraPan = dampCameraPan;
			absoluteCameraTilt = dampCameraTilt;
		}
		dampCameraDistance = (limitedCameraDistance + cameraDampRate * dampCameraDistance) / (cameraDampRate + 1);
		setDampedCameraLocation(dampXCamera, dampYCamera, dampZCamera);
		setDampedCameraTilt(dampCameraTilt);
		setDampedCameraPan(dampCameraPan);
	}

	// Listener methods

	public void addClientModelChangedListener(ClientModelChangedListener listener) {
		listeners.add(listener);
	}

	public void removeClientModelChangedListener(ClientModelChangedListener listener) {
		listeners.remove(listener);
	}

	public void fireClientModelChanged(final int changeType) {
		ClientModelChangedEvent event = new ClientModelChangedEvent(changeType);
		Iterator<ClientModelChangedListener> iterator = listeners.iterator();
		while (iterator.hasNext()) {
			ClientModelChangedListener listener = iterator.next();
			listener.clientModelChanged(event);
		}
		if (world != null) {
			world.clientModelChanged(event);
		}
	}

	// Property getters and setters

	public String getLocationField() {
		return locationField;
	}

	public void setLocationField(String locationField) {
		this.locationField = locationField;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_NAVIGATOR_FIELD_UPDATED);
	}

	public String getUserNameField() {
		return userNameField;
	}

	public void setUserNameField(String userNameField) {
		this.userNameField = userNameField;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_NAVIGATOR_FIELD_UPDATED);
	}

	public void setWorld(WWWorld world) {
		this.world = world;
		testedOpenGL = false; // need to retest if world is changed
		// initializeCameraPosition();
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_WWMODEL_UPDATED);
	}

	public String getWorldAddressField() {
		return worldAddressField;
	}

	public void setWorldAddressField(String worldAddressField) {
		this.worldAddressField = worldAddressField;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_NAVIGATOR_FIELD_UPDATED);
	}

	public final int getFrameRate() {
		return frameRate;
	}

	public void setFrameRate(int r) {
		frameRate = r;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_FRAME_RATE_CHANGED);
	}

	public final int getActualFrameRate() {
		return actualFrameRate;
	}

	public final void setActualFrameRate(int actualFrameRate) {
		this.actualFrameRate = actualFrameRate;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_ACTUAL_FRAME_RATE_CHANGED);
	}

	public final boolean isDisplayActualFrameRate() {
		return displayActualFrameRate;
	}

	public final void setDisplayActualFrameRate(boolean displayActualFrameRate) {
		this.displayActualFrameRate = displayActualFrameRate;
	}

	public boolean getAntialias() {
		return antialias;
	}

	public void setAntialias(boolean a) {
		antialias = a;
		if (preferences != null) {
			preferences.put("Antialias", String.valueOf(antialias));
		}
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_ANTIALIAS_CHANGED);
	}

	// Model action methods

	public void setLocalWorld(WWWorld world) {
		this.localWorld = true;
		setWorld(world);
	}

	public void connect() {
		try {

			// Disconnect from the old server first
			disconnect();

			// Attempt to connect to the new server
			Connection newConnection = communications.connect(getWorldAddressField(), 5000);
			DataOutputStreamX sendStream = newConnection.getSendStream(5000);
			sendStream.writeObject(new ConnectRequest(getUserNameField(), ""));
			newConnection.send(5000);
			DataInputStreamX receiveStream = newConnection.receive(5000);
			ConnectResponse connectResponse = (ConnectResponse) receiveStream.readObject();
			setUserId(connectResponse.getUserId());

			requestConnection = newConnection;
			requestThread = new RequestThread(this, requestConnection);
			requestThread.start();

			// Create the local (client) copy of the world
			setWorld(new WWWorld(localPhysicsThread, true, null, 25, true));
			world.setDeltaTime(-newConnection.getDeltaTime());

			// Start updates thread
			updatesThread = new UpdatesThread(this);
			updatesThread.start();

			showMessage("Connected to " + getWorldAddressField());
			fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_CONNECTED);

		} catch (Exception e) {
			e.printStackTrace();
			showMessage("Failed to connect: " + e.getMessage());
		}
	}

	public boolean isConnected() {
		if (world != null) {
			return true;
		}
		return requestConnection != null;
	}

	public void disconnect() {
		if (requestThread != null) {
			requestThread.interrupt();
			requestThread = null;
		}
		if (requestConnection != null) {
			try {
				requestConnection.disconnect();
			} catch (Exception e) {
				e.printStackTrace();
			}
			if (updatesThread != null) {
				updatesThread.interrupt();
				updatesThread = null;
			}
			requestConnection = null;
		}

		if (isLocalWorld() && world != null) {
			world.pause();
		}

		// world.clear();
		world = null;

		showMessage("disconnected");

		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_DISCONNECTED);
	}

	public String getMessageField() {
		return messageField;
	}

	public void setMessageField(String messageField) {
		this.messageField = messageField;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_MESSAGE_FIELD_UPDATED);
	}

	public void showMessage(String message) {
		logger.log(Level.FINER, message);
		lastMessageReceived = message;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_MESSAGE_RECEIVED);
	}

	/** Unlike other requests to the server, this will wait until the object is created. */
	public int createObject(WWObject object) {
		if (isLocalWorld()) {
			// TODO
		} else {
			lastCreatedObjectId = 0;
			ClientRequest request = new CreateObjectRequest(object);
			requestThread.queue(request);
			try {
				while (lastCreatedObjectId == 0) {
					Thread.sleep(100);
				}
			} catch (InterruptedException e) {
			}
		}
		return lastCreatedObjectId;
	}

	public void updateObject(int objectId, WWObject object) {
		if (isLocalWorld()) {
			// TODO
		} else {
			if (requestThread != null) {
				ClientRequest request = new UpdateObjectRequest(objectId, object);
				requestThread.queue(request);
			}
		}
	}

	public void updateEntity(int entityId, WWEntity entity) {
		if (isLocalWorld()) {
			// TODO
		} else {
			if (requestThread != null) {
				ClientRequest request = new UpdateEntityRequest(entityId, entity);
				requestThread.queue(request);
			}
		}
	}

	public void updateWorldProperties(WWWorld updatedWorld) {
		if (isLocalWorld()) {
			// TODO
		} else {
			if (requestThread != null) {
				updatedWorld.setLastModifyTime(world.getWorldTime());
				ClientRequest request = new UpdateWorldPropertiesRequest(updatedWorld);
				requestThread.queue(request);
			}
		}
	}

	public void moveObject(int objectId, WWObject object) {
		if (isLocalWorld()) {
			// TODO
		} else {
			if (requestThread != null) {
				object.setLastMoveTime(world.getWorldTime());
				ClientRequest request = new MoveObjectRequest(objectId, object);
				requestThread.queue(request);
			}
		}
	}

	public void thrustObject(int objectId, WWObject object) {
		if (isLocalWorld()) {
			world.thrustObject(objectId, object);
		} else {
			if (requestThread != null) {
				object.setLastMoveTime(world.getWorldTime());
				ClientRequest request = new ThrustObjectRequest(objectId, object);
				requestThread.queue(request);
				// Also thrust local object. This allows the client to appear more responsive. Note that the
				// server will correct any "error" in the client's positioning.
				// getWorld().thrustObject(objectId, object);
				// Note: deactivated because it causes "jerky" motion with latent connections
			}
		}
	}

	public void deleteObject(int objectId) {
		if (isLocalWorld()) {
			world.removeObject(objectId);
		} else {
			if (requestThread != null) {
				ClientRequest request = new DeleteObjectRequest(objectId);
				requestThread.queue(request);
			}
		}
	}

	public String getLastMessageReceived() {
		return lastMessageReceived;
	}

	public void setSelectedObject(WWObject object) {
		selectedObject = object;
		System.out.println("ClientModel.setSelectedObject " + object);
		setCameraObject(object);
		setCameraSlide(0, 0, 0);
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_OBJECT_SELECTED);
	}

	public WWObject getSelectedObject() {
		return selectedObject;
	}

	public void setSelectedPoint(WWVector point) {
		selectedPoint = point;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_POINT_SELECTED);
	}

	public WWVector getSelectedPoint() {
		return selectedPoint;
	}

	public boolean isEditing() {
		return editing;
	}

	public void setEditing(boolean editing) {
		this.editing = editing;
	}

	protected void setUserId(int userId) {
		this.userId = userId;
	}

	public int getUserId() {
		return userId;
	}

	public int getAvatarId() {
		if (world == null) {
			return 0;
		}
		WWUser user = world.getUser(userId);
		if (user == null) {
			return 0;
		}
		return user.getAvatarId();
	}

	public WWObject getAvatar() {
		if (world == null) {
			return null;
		}
		int id = getAvatarId();
		if (id < 0) {
			return null;
		}
		return world.objects[id];
	}

	protected float lastAvatarThrustVelocity = 0.0f;
	protected float lastAvatarTurnVelocity = 0.0f;
	protected float lastAvatarLiftVelocity = 0.0f;
	protected float lastAvatarTiltVelocity = 0.0f;
	protected float lastAvatarLeanVelocity = 0.0f;
	protected float lastAvatarSlideVelocity = 0.0f;

	public float getAvatarThrust() {
		return lastAvatarThrustVelocity;
	}

	public float getAvatarTurn() {
		return lastAvatarTurnVelocity;
	}

	public float getAvatarLift() {
		return lastAvatarLiftVelocity;
	}

	public float getAvatarTilt() {
		return lastAvatarTiltVelocity;
	}

	public float getAvatarLean() {
		return lastAvatarLeanVelocity;
	}

	public float getAvatarSlide() {
		return lastAvatarSlideVelocity;
	}

	/**
	 * This value is used to adjust the camera pan as the avatar is rotated. It is set when the avatar starts to turn, then again set on every camera update.
	 */
	protected float lastAvatarRotationZ = 0.0f;

	public float getLastAvatarRotationZ() {
		return lastAvatarRotationZ;
	}

	public void setLastAvatarRotationZ(float rotationZ) {
		lastAvatarRotationZ = rotationZ;
	}

	public void setViewpoint(int viewpoint) {
		this.viewpoint = viewpoint;
		cameraToViewpoint();
	}

	public int getViewpoint() {
		return viewpoint;
	}

	public void cameraToViewpoint() {
		if (world == null) {
			return;
		}
		if (world.getUser(userId) != null) {
			int avatarId = world.getUser(userId).getAvatarId();
			WWObject avatar = world.objects[avatarId];
			cameraToViewpoint(avatar);
		}
	}

	/**
	 * Make camera see from avatar's vantage
	 */
	public void cameraToViewpoint(WWObject avatar) {
		if (customizeMode) { // use viewpoint looking at avatar
			if (viewpoint == 0) {  // directly in front
				setCameraObject(avatar);
				setCameraDistance(behindDistance);
				setCameraTilt(behindTilt);
				setCameraPan(180.0f);
			} else if (viewpoint == 1) {  // focus on face
				setCameraObject(avatar);
				setCameraDistance(2);
				setCameraTilt(-30);
				setCameraPan(180.0f);
			} else if (viewpoint == 2) {  // look from side
				setCameraObject(avatar);
				setCameraDistance(3);
				setCameraTilt(0);
				setCameraPan(90.0f);
			} else if (viewpoint == 3) {  // look from top/rear
				setCameraObject(avatar);
				setCameraDistance(3);
				setCameraTilt(90);
				setCameraPan(0.0f);
			}
		} else {
			if (viewpoint == 0) { // behind avatar
				setCameraObject(avatar);
				setCameraDistance(behindDistance);
				setCameraTilt(behindTilt);
				setCameraPan(0.0f);
			} else if (viewpoint == 1) { // focus object or inside of avatar
				WWObject focus = avatar.getDescendant("focus");
				if (focus != null) {
					setCameraObject(focus);
				} else {
					setCameraObject(avatar);
				}
				cameraDistance = 0.001f;  // avoids minimum restriction
				setCameraTilt(0.0f);
				setCameraPan(0.0f);
			} else if (viewpoint == 2) { // birds eye
				setCameraObject(avatar);
				setCameraDistance(birdsEyeHeight);
				setCameraTilt(90.0f);
				setCameraPan(0.0f);
			} else if (viewpoint == 3) { // way behind avatar
				setCameraObject(avatar);
				setCameraDistance(wayBehindDistance);
				setCameraTilt(wayBehindTilt);
				setCameraPan(0.0f);
			} else { // behind as default
				setCameraObject(avatar);
				setCameraDistance(behindDistance);
				setCameraTilt(behindTilt);
				setCameraPan(0.0f);
				viewpoint = 0;
			}
		}
	}

	public void setCameraDampRate(float cameraDampRate) {
		this.cameraDampRate = cameraDampRate;
	}

	/**
	 * Moves an avatar using the thrust velocity and torque velocity specified.
	 */
	public void forceAvatar(float thrustVelocity, float turnVelocity, float liftVelocity, float tiltVelocity, float leanVelocity, float slideVelocity) {

		if ((thrustVelocity != 0 || turnVelocity != 0 || liftVelocity != 0 || tiltVelocity != 0 || leanVelocity != 0 || slideVelocity != 0) && selectedObject != getAvatar()) {
			setSelectedObject(getAvatar());
		}

		if (thrustVelocity == lastAvatarThrustVelocity && turnVelocity == lastAvatarTurnVelocity && liftVelocity == lastAvatarLiftVelocity && tiltVelocity == lastAvatarTiltVelocity && leanVelocity == lastAvatarLeanVelocity
				&& slideVelocity == lastAvatarSlideVelocity) {
			return;
		}
		if (world == null) {
			return;
		}
		if (world.getUser(userId) == null) {
			return;
		}

		int avatarId = world.getUser(userId).getAvatarId();
		WWObject avatar = world.objects[avatarId];
		if (avatarId != 0 && avatar != null) {

			// It is nice to move the avatar to face away from the camera so camera pan becomes a poor man's rotate
			if (FastMath.abs(cameraPan) > 5 && getAvatar() == getCameraObject() && world.isAutoTurnOnCameraPan()) {
				WWQuaternion avatarRotation = avatar.getRotation().clone();
				avatar.setRotation(avatarRotation.spin(cameraPan, 0, 0, 1));
				setCameraPanUndamped(0);
				// TODO the above won't work with remote worlds, but something should be done
			}

			// Now move the camera back onto the avatar if it was away
			cameraToViewpoint();

			System.out.println("ClientModel.forceAvatar: thrustVelocity="+thrustVelocity+" turnVelocity="+turnVelocity);

			// move and turn avatar
			if (isLocalWorld()) {
				avatar.setThrust(new WWVector(slideVelocity * 10, -thrustVelocity * 10, liftVelocity * 10));
				avatar.setThrustVelocity(new WWVector(slideVelocity, -thrustVelocity, liftVelocity));
				avatar.setTorque(new WWVector(tiltVelocity * 10, leanVelocity * 10, turnVelocity * 10));
				avatar.setTorqueVelocity(new WWVector(tiltVelocity, leanVelocity, turnVelocity));
			} else {
				WWObject updatedAvatar = (WWObject) avatar.cloneNoBehavior();
				updatedAvatar.setThrust(new WWVector(slideVelocity * 10, -thrustVelocity * 10, liftVelocity * 10));
				updatedAvatar.setThrustVelocity(new WWVector(slideVelocity, -thrustVelocity, liftVelocity));
				updatedAvatar.setTorque(new WWVector(tiltVelocity * 10, leanVelocity * 10, turnVelocity * 10));
				updatedAvatar.setTorqueVelocity(new WWVector(tiltVelocity, leanVelocity, turnVelocity));
				thrustObject(avatarId, updatedAvatar);
			}

			lastAvatarThrustVelocity = thrustVelocity;
			lastAvatarTurnVelocity = turnVelocity;
			lastAvatarLiftVelocity = liftVelocity;
			lastAvatarTiltVelocity = tiltVelocity;
			lastAvatarLeanVelocity = leanVelocity;
			lastAvatarSlideVelocity = slideVelocity;
		}
	}

	public boolean isAvatarMoving() {
		return (lastAvatarThrustVelocity != 0.0 || lastAvatarTurnVelocity != 0.0);
	}

	public void sendMessage(String message) {
		ClientRequest request = new SendMessageRequest(message);
		requestThread.queue(request);
	}

	public boolean isLocalPhysicsThread() {
		return localPhysicsThread;
	}

	public void setLocalPhysicsThread(boolean l) {
		localPhysicsThread = l;
		if (preferences != null) {
			preferences.put("LocalPhysicsThread", String.valueOf(localPhysicsThread));
		}
	}

	public float getCameraDistance() {
		return cameraDistance;
	}

	public void setCameraDistance(float cameraDistance) {
		// TODO consider making the min and max camera distance a parameter of the world.
		this.cameraDistance = FastMath.min(Math.max(cameraDistance, minCameraDistance), maxCameraDistance);
	}

	public WWObject getCameraObject() {
		return cameraObject;
	}

	public void setCameraObject(WWObject cameraObject) {
		this.cameraObject = cameraObject;
	}

	public float getCameraPan() {
		return cameraPan;
	}

	public void setCameraPan(float cameraPan) {
		this.cameraPan = cameraPan;
	}

	public void setCameraPanUndamped(float cameraPan) {
		this.cameraPan = cameraPan;
		this.dampedCameraPan = cameraPan;
	}

	public float getCameraTilt() {
		return cameraTilt;
	}

	public void setCameraTilt(float cameraTilt) {
		this.cameraTilt = cameraTilt;
	}

	public float getCameraDistanceVelocity() {
		return cameraDistanceVelocity;
	}

	public void setCameraDistanceVelocity(float cameraDistanceVelocity) {
		this.cameraDistanceVelocity = cameraDistanceVelocity;
	}

	public float getCameraPanVelocity() {
		return cameraPanVelocity;
	}

	public void setCameraPanVelocity(float cameraPanVelocity) {
		this.cameraPanVelocity = cameraPanVelocity;
	}

	public float getCameraTiltVelocity() {
		return cameraTiltVelocity;
	}

	public void setCameraTiltVelocity(float cameraTiltVelocity) {
		this.cameraTiltVelocity = cameraTiltVelocity;
	}

	public float getCameraSlideX() {
		return cameraSlideX;
	}

	public void setCameraSlideX(float cameraSlideX) {
		this.cameraSlideX = cameraSlideX;
	}

	public float getCameraSlideY() {
		return cameraSlideY;
	}

	public void setCameraSlideY(float cameraSlideY) {
		this.cameraSlideY = cameraSlideY;
	}

	public float getCameraSlideZ() {
		return cameraSlideZ;
	}

	public void setCameraSlideZ(float cameraSlideZ) {
		this.cameraSlideZ = cameraSlideZ;
	}

	public void setCameraSlide(float cameraSlideX, float cameraSlideY, float cameraSlideZ) {
		this.cameraSlideX = cameraSlideX;
		this.cameraSlideY = cameraSlideY;
		this.cameraSlideZ = cameraSlideZ;
	}

	public WWVector getDampedCameraLocation() {
		return new WWVector(dampedCameraLocationX, dampedCameraLocationY, dampedCameraLocationZ);
	}

	public void setDampedCameraLocation(float x, float y, float z) {
		dampedCameraLocationX = x;
		dampedCameraLocationY = y;
		dampedCameraLocationZ = z;
	}

	public void setDampedCameraTilt(float tilt) {
		dampedCameraTilt = tilt;
	}

	public float getDampedCameraTilt() {
		return dampedCameraTilt;
	}

	public void setDampedCameraPan(float pan) {
		dampedCameraPan = pan;
	}

	public float getDampedCameraPan() {
		return dampedCameraPan;
	}

	public float getCameraSlideXVelocity() {
		return cameraSlideXVelocity;
	}

	public void setCameraSlideXVelocity(float cameraSlideXVelocity) {
		this.cameraSlideXVelocity = cameraSlideXVelocity;
	}

	public float getCameraSlideYVelocity() {
		return cameraSlideYVelocity;
	}

	public void setCameraSlideYVelocity(float cameraSlideYVelocity) {
		this.cameraSlideYVelocity = cameraSlideYVelocity;
	}

	public float getCameraSlideZVelocity() {
		return cameraSlideZVelocity;
	}

	public void setCameraSlideZVelocity(float cameraSlideZVelocity) {
		this.cameraSlideZVelocity = cameraSlideZVelocity;
	}

	public float getFieldOfView() {
		return fieldOfView;
	}

	public void setFieldOfView(float f) {
		fieldOfView = f;
		if (preferences != null) {
			preferences.put("FieldOfView", String.valueOf(fieldOfView));
		}
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_FIELD_OF_VIEW_CHANGED);
	}

	public boolean isAddingMember() {
		return addingMember;
	}

	public void setAddingMember(boolean addingMember) {
		this.addingMember = addingMember;
	}

	public void setLastCreatedObjectId(int lastCreatedObjectId) {
		this.lastCreatedObjectId = lastCreatedObjectId;
	}

	public void touchObject(int objectId) {
		ClientRequest request = new TouchObjectRequest(objectId);
		requestThread.queue(request);
	}

	public void pauseWorld() {
		System.out.println(">ClientModel.pauseWorld");
		paused = true;
		if (isLocalWorld()) {
			world.pause();
		} else {
			ClientRequest request = new PauseWorldRequest();
			requestThread.queue(request);
		}
		System.out.println("<ClientModel.pauseWorld");
	}

	public void resumeWorld() {
		System.out.println(">ClientModel.resumeWorld");
		setViewpoint(getViewpoint());
		paused = false;
		if (isLocalWorld()) {
			world.run();
		} else {
			ClientRequest request = new ResumeWorldRequest();
			requestThread.queue(request);
		}
		System.out.println("<ClientModel.resumeWorld");
	}

	public String getAvatarActionLabel(int action) {
		if (world == null || world.getAvatarActions() == null || action >= world.getAvatarActions().length) {
			return null;
		} else if (world.getAvatarActions()[action] == null) {
			return null;
		}
		return world.getAvatarActions()[action].getName();
	}

	public void startAvatarAction(int actionId, float x, float y) {
		if (world == null || world.getAvatarActions() == null || actionId >= world.getAvatarActions().length) {
			return;
		}
		if (world.getAvatarActions()[actionId] instanceof PauseAction) {
			world.getAvatarActions()[actionId].start();
		} else {
			if (world.getAvatarActions()[actionId] == null) {
				return;
			}
			world.startAvatarAction(actionId, x, y);
			startRepeatAvatarAction(actionId, x, y);
		}
	}

	public void stopAvatarAction(int action) {
		stopRepeatAvatarAction();
		if (world == null || world.getAvatarActions() == null || action >= world.getAvatarActions().length) {
			return;
		} else if (world.getAvatarActions()[action] == null) {
			return;
		}
		world.stopAvatarAction(action);
	}

	private RepeatAvatarActionThread repeatAvatarActionThread;

	private void startRepeatAvatarAction(int action, float x, float y) {
		stopRepeatAvatarAction();
		if (repeatAvatarActionThread == null) {
			repeatAvatarActionThread = new RepeatAvatarActionThread(action, x, y);
			repeatAvatarActionThread.start();
		}
	}

	private void stopRepeatAvatarAction() {
		if (repeatAvatarActionThread != null) {
			synchronized (repeatAvatarActionThread) {
				if (repeatAvatarActionThread != null) {
					repeatAvatarActionThread.safeStop();
					try {
						repeatAvatarActionThread.join();
					} catch (InterruptedException e) {
					}
					repeatAvatarActionThread = null;
				}
			}
		}
	}

	private class RepeatAvatarActionThread extends Thread {
		int action;
		float x, y;
		boolean stop;

		public RepeatAvatarActionThread(int action, float x, float y) {
			setName("RepeatAvatarActionThread");
			this.action = action;
			this.x = x;
			this.y = y;
		}

		@Override
		public void run() {
			try {
				sleep(250);
				while (!stop) {
					if (world.getAvatarActions().length > action) {
						world.getAvatarActions()[action].repeat(x, y);
					}
					sleep(100);
				}
			} catch (Exception e) {
			}
		}

		public void safeStop() {
			stop = true;
		}
	}

	public String getWorldActionLabel(int action) {
		if (world == null || world.getWorldActions() == null || action >= world.getWorldActions().length) {
			return null;
		} else if (world.getWorldActions()[action] == null) {
			return null;
		}
		return world.getWorldActions()[action].getName();
	}

	public void startWorldAction(int action) {
		if (world != null && action < world.getWorldActions().length && world.getWorldActions()[action] instanceof PauseAction) {
			world.getWorldActions()[action].start();
		} else {
			if (world == null || action >= world.getWorldActions().length) {
				return;
			} else if (world.getWorldActions()[action] == null) {
				return;
			}
			// world.getWorldActions()[action].start();
			world.startWorldAction(action, 0, 0);
		}
	}

	public void stopWorldAction(int action) {
		if (world == null || world.getWorldActions() == null || action >= world.getWorldActions().length) {
			return;
		} else if (world.getWorldActions()[action] == null) {
			return;
		}
		// world.getWorldActions()[action].stop();
		world.stopWorldAction(action);
	}

	public int alert(String message, String[] options) {
		return alert(null, message, options, null);
	}

	public int alert(String title, String message, String[] options, String checkinMessage) {
		if (alertListener != null) {
			return alertListener.onAlert(title, message, options, checkinMessage);
		}
		return 0;
	}

	public int alert(String title, String message, String[] options, String leaderboardId, long score, String scoreMsg) {
		if (alertListener != null) {
			return alertListener.onAlert(title, message, options, leaderboardId, score, scoreMsg);
		}
		return 0;
	}

	private MyWorldServer localServer;
	private int nSongPlayers;
	private MediaPlayer dialogSong;
	private int nDialogSongPlayers;
	private String categoryName;
	private String worldName;
	private String worldClassName;
	private String worldParams;
	private String avatarName;
	private boolean playMusic;
	private boolean playSoundEffects;
	private boolean vibration;
	private boolean useSensors;
	private boolean useScreenControl;
	private boolean controlOnLeft;
	private float controlSensitivity = 1.0f;

	public void selectAlert(final String message, final Object[] availableItems, final String[] options, SelectResponseHandler handler) {
		if (alertListener != null) {
			alertListener.onSelectAlert(message, availableItems, options, handler);
		}
	}

	private final int[] scores = new int[NSCORES];
	private final int[] levels = new int[NSCORES];
	private final int[] times = new int[NSCORES];
	private final boolean[] unlocked = new boolean[NSCORES];

	public void inputAlert(final String title, final String message, String initialValue, final String[] options, InputResponseHandler handler) {
		if (alertListener != null) {
			alertListener.onInputAlert(title, message, initialValue, options, handler);
		}
	}

	private final String[] avatarDisplayNames = new String[NAVATARS];
	private String flashMessage;
	private boolean blink;
	private Activity context;
	private boolean alwaysStartAsNew;
	private boolean alwaysStartAsOld;
	private boolean simpleRendering;
	private boolean fullVersion;
	private boolean powerSaver;
	private int playCount;
	private long lastPlayTime;
	private boolean customizeMode;
	private int preferencesVersion;
	public boolean cameraInitiallyFacingAvatar;
	public boolean goggleDogPass;
	private String localFolder;
	private String sharedServer;
	private boolean showDebugLogging;
	boolean testedOpenGL;
	int songId;

	public void loadPreferences(Activity context) {
		this.context = context;

		SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
		preferencesVersion = preferences.getInt("preferencesVersion", 1);
		avatarName = preferences.getString("avatarName", context.getString(R.string.defaultAvatarName));
		worldName = preferences.getString("worldName", context.getString(R.string.defaultWorldName));
		worldClassName = preferences.getString("worldClassName", context.getString(R.string.defaultWorldClassName));
		if (worldClassName.equals("")) {
			worldClassName = worldName;
		}
		playMusic = preferences.getBoolean("playMusic", true);
		playSoundEffects = preferences.getBoolean("playSoundEffects", true);
		vibration = preferences.getBoolean("vibration", true);
		useSensors = preferences.getBoolean("useSensors", false);
		useScreenControl = preferences.getBoolean("showScreenControls", true);
		controlOnLeft = preferences.getBoolean("controlOnLeft", true);
		controlSensitivity = preferences.getFloat("controlSensitivity", 0.5f);
		stereoscopic = preferences.getBoolean("stereoscopic", false);
		if (preferencesVersion == 0) {
			simpleRendering = false;
		} else {
			simpleRendering = preferences.getBoolean("simpleRendering", false);
		}
		fullVersion = preferences.getBoolean("fullVersion", "true".equals(context.getString(R.string.fullVersion)));
		powerSaver = preferences.getBoolean("powerSaver", false);
		playCount = preferences.getInt("playCount", 0);
		lastPlayTime = preferences.getLong("lastPlayTime", 0);
		for (int i = 0; i < NSCORES; i++) {
			scores[i] = preferences.getInt("score" + i, 0);
			levels[i] = preferences.getInt("level" + i, 0);
			times[i] = preferences.getInt("time" + i, 0);
			unlocked[i] = preferences.getBoolean("unlocked" + i, false);
		}
		for (int i = 0; i < NAVATARS; i++) {
			avatarDisplayNames[i] = preferences.getString("avatarDisplayName" + i, null);
		}
		localFolder = preferences.getString("localFolder", Environment.getExternalStorageDirectory().toString() + "/webworlds");
		sharedServer = preferences.getString("sharedServer", "");
		if (sharedServer == null || sharedServer.length() == 0) {
			sharedServer = "https://owingsbj.github.io/webworlds";
		}
		showDebugLogging = preferences.getBoolean("showDebugLogging", false);
		frameRate = preferences.getInt("frameRate", 30);
		displayActualFrameRate = preferences.getBoolean("displayActualFrameRate", false);
	}

	public void setContext(Activity context) {
		this.context = context;
	}

	public Activity getContext() {
		return context;
	}

	public void savePreferences(Context context) {
		SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
		SharedPreferences.Editor editor = preferences.edit();
		editor.putInt("preferencesVersion", 1);
		editor.putString("avatarName", avatarName);
		editor.putString("worldName", worldName);
		editor.putString("worldClassName", worldClassName);
		editor.putBoolean("playMusic", playMusic);
		editor.putBoolean("playSoundEffects", playSoundEffects);
		editor.putBoolean("vibration", vibration);
		editor.putBoolean("useSensors", useSensors);
		editor.putBoolean("showScreenControls", useScreenControl);
		editor.putBoolean("controlOnLeft", controlOnLeft);
		editor.putFloat("controlSensitivity", controlSensitivity);
		editor.putBoolean("stereoscopic", stereoscopic);
		editor.putBoolean("simpleRendering", simpleRendering);
		if (fullVersion) {
			editor.putBoolean("fullVersion", fullVersion);
		}
		editor.putBoolean("powerSaver", powerSaver);
		editor.putInt("playCount", playCount);
		editor.putLong("lastPlayTime", lastPlayTime);
		for (int i = 0; i < NSCORES; i++) {
			editor.putInt("score" + i, scores[i]);
			editor.putInt("level" + i, levels[i]);
			editor.putInt("time" + i, times[i]);
			editor.putBoolean("unlocked" + i, unlocked[i]);
		}
		for (int i = 0; i < NAVATARS; i++) {
			editor.putString("avatarDisplayName" + i, avatarDisplayNames[i]);
		}
		editor.putString("localFolder", localFolder);
		editor.putString("sharedServer", sharedServer);
		editor.putBoolean("showDebugLogging", showDebugLogging);
		editor.putInt("frameRate", frameRate);
		editor.putBoolean("displayActualFrameRate",  displayActualFrameRate);
		editor.commit();
	}

	MediaPlayer songPlayer;

	public int getPlayCount() {
		return playCount;
	}

	public void updatePlayCount(Context context) {
		playCount = playCount + 1;
		savePreferences(context);
	}

	public long getLastPlayTime() {
		return lastPlayTime;
	}

	public void updateLastPlayTime(Context context) {
		lastPlayTime = System.currentTimeMillis();
		savePreferences(context);
	}

	public void playSong(int songId) {
		if (this.songId != songId) {
			if (songPlayer != null) {
				if (songPlayer.isPlaying()) {
					songPlayer.stop();
				}
				songPlayer.reset();
				songPlayer.release();
				songPlayer = null;
			}
			this.songId = songId;
		}
		if (songPlayer == null) {
			songPlayer = MediaPlayer.create(getContext(), this.songId);
			if (songPlayer == null) {
				return;
			}
			songPlayer.setLooping(true);
			songPlayer.setVolume(1f, 1f);
		}
		nSongPlayers++;
		if (nSongPlayers == 1) {
			if (isPlayMusic()) {
				songPlayer.start();
			}
		}
	}

	public synchronized void stopSong() {
		if (songPlayer != null) {
			nSongPlayers--;
			if (nSongPlayers == 0) {
				if (songPlayer.isPlaying()) {
					songPlayer.stop();
				}
				songPlayer.reset();
				songPlayer.release();
				songPlayer = null;
			}
		}
	}

	public MyWorldServer getLocalServer() {
		return localServer;
	}

	public void setLocalServer(MyWorldServer server) {
		localServer = server;
	}

	public String getCategoryName() {
		return this.categoryName;
	}

	public void setCategoryName(String categoryName) {
		this.categoryName = categoryName;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_SELECTED_CATEGORY_CHANGED);
	}

	public String getWorldName() {
		return this.worldName;
	}

	public void setWorldName(String worldName) {
		this.worldName = worldName;
		this.worldClassName = null;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_SELECTED_GAME_CHANGED);
	}

	public void setWorldName(String worldName, String worldClassName) {
		this.worldName = worldName;
		this.worldClassName = worldClassName;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_SELECTED_GAME_CHANGED);
	}

	public String getWorldClassName() {
		return this.worldClassName;
	}

	public String getWorldParams() {
		return this.worldParams;
	}

	public void setWorldParams(String params) {
		this.worldParams = params;
	}

	public void setAvatarName(String name) {
		avatarName = name;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_SELECTED_AVATAR_CHANGED);
	}

	public String getAvatarName() {
		return avatarName;
	}

	public boolean isPlayMusic() {
		return playMusic && isScreenOn();
	}

	public boolean isScreenOn() {
		PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
		return pm.isInteractive();
	}

	public void setPlayMusic(boolean playMusic) {
		this.playMusic = playMusic;
	}

	public boolean isPlaySoundEffects() {
		return playSoundEffects && isScreenOn();
	}

	public void setPlaySoundEffects(boolean playSoundEffects) {
		this.playSoundEffects = playSoundEffects;
	}

	public boolean isVibration() {
		return vibration && isScreenOn();
	}

	public void setVibration(boolean vibration) {
		this.vibration = vibration;
	}
	
	public boolean canUseScreenControl() {
		if (context.getString(R.string.supportsScreenController).equals("true") && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
			return true;
		} else {
			return false;
		}
	}

	public boolean canUseSensors() {
		SensorManager sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
		if (sensorManager == null) {
			return false;
		}
		List<Sensor> gameSensors = sensorManager.getSensorList(Sensor.TYPE_GAME_ROTATION_VECTOR);
		if (gameSensors != null && gameSensors.size() > 0) {
			return true;
		}
		return false;
	}

	public boolean useSensors() {
		return useSensors && canUseSensors() && !useGamepad(context);
	}

	public void setUseSensors(boolean useSensors) {
		this.useSensors = useSensors;
	}

	public boolean useGamepad(Context context) {
		int[] deviceIds = InputDevice.getDeviceIds();
		for (int deviceId : deviceIds) {
			InputDevice dev = InputDevice.getDevice(deviceId);
			int sources = dev.getSources();
			// Verify that the device has gamepad buttons, control sticks, or both.
			if (((sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) || ((sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)) {
				// This device is a game controller.
				return true;
			}
		}
		return false;
	}

	public void calibrateSensors() {
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_CALIBRATE_SENSORS);
	}

	public boolean useScreenControl() {
		return useScreenControl;
	}

	public void setUseScreenControl(boolean useScreenControl) {
		this.useScreenControl = useScreenControl;
	}

	public void setControlOnLeft(boolean controlOnLeft) {
		this.controlOnLeft = controlOnLeft;
	}

	public boolean isControlOnLeft() {
		return this.controlOnLeft;
	}

	public void setControlSensitivity(float sensitivity) {
		this.controlSensitivity = sensitivity;
	}

	public float getControlSensitivity() {
		return this.controlSensitivity;
	}

	public boolean useDPad() {
		return !useScreenControl() && !useSensors();
	}

	public void setAlertListener(AlertListener listener) {
		alertListener = listener;
	}

	public void selectColor(String title, int initialColor, SelectColorHandler handler) {
		if (alertListener != null) {
			alertListener.onSelectColor(title, initialColor, handler);
		}
	}

	public void setStereoscopic(boolean stereo) {
		this.stereoscopic = stereo;
	}

	public void setScore(int game, int score) {
		if (game >= 1 && game <= NSCORES) {
			this.scores[game - 1] = score;
		}
	}

	public int getScore(int game) {
		if (game >= 1 && game <= NSCORES) {
			return this.scores[game - 1];
		}
		return 0;
	}

	public void setLevel(int game, int level) {
		if (game >= 1 && game <= NSCORES) {
			this.levels[game - 1] = level;
		}
	}

	public int getLevel(int game) {
		if (game >= 1 && game <= NSCORES) {
			return this.levels[game - 1];
		}
		return 0;
	}

	public void setTime(int game, int time) {
		if (game >= 1 && game <= NSCORES) {
			this.times[game - 1] = time;
		}
	}

	public int getTime(int game) {
		if (game >= 1 && game <= NSCORES) {
			return this.times[game - 1];
		}
		return 0;
	}

	public void flashMessage(String message, boolean blink) {
		this.flashMessage = message;
		this.blink = blink;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_MESSAGE_FLASHED);
	}

	public String getFlashMessage() {
		return flashMessage;
	}

	public boolean isFlashMessageBlink() {
		return blink;
	}

	public void setAlwaysStartAsNew(boolean alwaysStartAsNew) {
		this.alwaysStartAsNew = alwaysStartAsNew;
	}

	public boolean getAlwaysStartAsNew() {
		return alwaysStartAsNew;
	}

	public void setAlwaysStartAsOld(boolean alwaysStartAsOld) {
		this.alwaysStartAsOld = alwaysStartAsOld;
	}

	public boolean getAlwaysStartAsOld() {
		return alwaysStartAsOld;
	}

	public void setSimpleRendering(boolean simpleRendering) {
		this.simpleRendering = simpleRendering;
	}

	public boolean isSimpleRendering() {
		return simpleRendering;
	}

	public boolean isFullVersion() {
		try {
			return fullVersion // actually marked a full version
					|| (!isGoogle() && !isAmazon()) // is not a market that supports in-app purchase
			;
		} catch (Exception e) { // a problem figuring out above
			return true; // free!
		}
	}

	private String themeName = "com.gallantrealm.myworld.android.themes.DefaultTheme";
	private Theme theme = new DefaultTheme();
	Typeface typeface;

	BillingClient billingClient;
	boolean billingClientConnected;

	public void buyFullVersion(Activity activity) {
		try {
			//		if (billingClient == null) {
			Log.d("ClientModel", "initializing billing client");
			billingClient = BillingClient.newBuilder(this.context).setListener(new PurchasesUpdatedListener() {
				public void onPurchasesUpdated(final BillingResult billingResult, final List<Purchase> purchases) {
					Log.d("ClientModel", ">> onPurchasesUpdated");
					if (billingResult.getResponseCode() == BillingResponseCode.OK  && purchases != null && purchases.size() >= 1) {
						activity.runOnUiThread(new Runnable() {
							public void run() {
								setFullVersion(true);
								savePreferences(activity.getBaseContext());
								Purchase purchase = purchases.get(0);
								AcknowledgePurchaseParams acknowledgePurchaseParams =
										AcknowledgePurchaseParams.newBuilder()
												.setPurchaseToken(purchase.getPurchaseToken())
												.build();
								billingClient.acknowledgePurchase(acknowledgePurchaseParams, new AcknowledgePurchaseResponseListener() {
									public void onAcknowledgePurchaseResponse(BillingResult billingResult) {
										Log.d("ClientModel", "Purchase acknowledged: "+billingResult.getResponseCode());
									}
								});
								if (context != null) {
									new MessageDialog(context, "Purchase Success", "Thanks for purchasing!  Restart the app to enable all features.", null).show();
								}
							}
						});
					} else if (billingResult.getResponseCode() == BillingResponseCode.ITEM_ALREADY_OWNED) {
						activity.runOnUiThread(new Runnable() {
							public void run() {
								setFullVersion(true);
								savePreferences(activity.getBaseContext());
								if (context != null) {
									new MessageDialog(context, "Purchase Success", "You already own the full version!  Restart the app to enable all features.", null).show();
								}
							}
						});
					} else if (billingResult.getResponseCode() == BillingResponseCode.USER_CANCELED) {
						// nothing to do.. user cancelled
					} else {
						Log.d("ClientModel", "Purchase Failed: " + billingResult.getResponseCode() + " " + billingResult.getDebugMessage());
//							// Note: No need to show an error as Google Play's error dialog is better.
					}
					Log.d("ClientModel", "<< onPurchasesUpdated");
				}
			}).enablePendingPurchases().build();
			//		}
//			if (!billingClientConnected) {
			Log.d("ClientModel", "connecting to google play billing");
			billingClient.startConnection(new BillingClientStateListener() {
				public void onBillingSetupFinished(BillingResult arg0) {
					billingClientConnected = true;
					querySkuDetails(activity);
				}
				public void onBillingServiceDisconnected() {
					billingClientConnected = false;
				}
			});
//			} else {
//				querySkuDetails();
//			}
		} catch (Exception e) {
			e.printStackTrace();
			if (context != null) {
				new MessageDialog(context, "Purchase Failed", "There was an error launching Google Play for purchasing.  Please make sure Google Play is installed and working.", null).show();
			}
		}
	}

	private void querySkuDetails(Activity activity) {
		Log.d("ClientModel", "querying sku details");
		List<String> skuList = new ArrayList<>();
		skuList.add(SKU_FULL_VERSION);
		SkuDetailsParams.Builder params = SkuDetailsParams.newBuilder();
		params.setSkusList(skuList).setType(SkuType.INAPP);
		billingClient.querySkuDetailsAsync(params.build(), new SkuDetailsResponseListener() {
			public void onSkuDetailsResponse(final BillingResult billingResult, List<SkuDetails> skuDetailsList) {
				if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
					SkuDetails skuDetails = skuDetailsList.get(0);
					Log.d("ClientModel", "sku details:");
					Log.d("ClientModel", "  Title: " + skuDetails.getTitle());
					Log.d("ClientModel", "  Description: " + skuDetails.getDescription());
					launchPurchaseFlow(activity, skuDetails);
				} else {
					Log.d("ClientModel", "Purchase Failed: " + billingResult.getDebugMessage());
					activity.runOnUiThread(new Runnable() {
						public void run() {
							if (context != null) {
								new MessageDialog(context, "Purchase Failed", billingResult.getDebugMessage(), null).show();
							}
						}
					});
				}
			}
		});
	}

	private void launchPurchaseFlow(Activity activity, SkuDetails skuDetails) {
		try {
			Log.d("ClientModel", "launching purchase flow");
			BillingFlowParams purchaseParams = BillingFlowParams.newBuilder().setSkuDetails(skuDetails).build();
			billingClient.launchBillingFlow(activity, purchaseParams);
		} catch (Exception e) {
			e.printStackTrace();
			activity.runOnUiThread(new Runnable() {
				public void run() {
					if (context != null) {
						new MessageDialog(context, "Purchase Failed", "There was an error launching Google Play for purchasing.  Please make sure Google Play is installed and working.", null).show();
					}
				}
			});
		}
	}


	public boolean isGoggleDogPass() {
		return goggleDogPass;
	}

	public void setGoggleDogPass(boolean pass) {
		goggleDogPass = pass;
	}

	public boolean canShowAds() {
		if (isChromebook()) {
			return false;
		}
		return ((isAmazon() || isGoogle()) && !context.getString(R.string.amazonappkey).equals("")) //
				|| (isGoogle() && !context.getString(R.string.admobid).equals(""));
	}

	public void initAds() {
		if (!isFullVersion()) {
			try {
				if (context.getString(R.string.amazonappkey).length() > 0) { // prepare for amazon ads
					System.out.println("Registering for Amazon ads.");
					if (BuildConfig.DEBUG) {
						AdRegistration.enableTesting(true);
						AdRegistration.enableLogging(true);
					}
					AdRegistration.setAppKey(context.getString(R.string.amazonappkey));
					AdRegistration.registerApp(context);
				}
			} catch (Throwable e) {
				e.printStackTrace();
			}
		}
	}

	public boolean isGoogle() {
		return market == GOOGLE;
	}

	public boolean isAmazon() {
		return market == AMAZON;
	}

	public boolean isFree() {
		return market == FREEVERSION;
	}

	public boolean isChromebook() {
		return context.getPackageManager().hasSystemFeature("org.chromium.arc.device_management");
	}

	public boolean isWorldUnlocked(int i) {
		if (isFullVersion()) {
			return true;
		}
		if (isGoggleDogPass()) {
			return true;
		}
		return unlocked[i - 1];
	}

	public void setWorldUnlocked(int i) {
		unlocked[i - 1] = true;
		savePreferences(context);
	}

	/**
	 * Sets only the indicated world unlocked and locks all others (that have zero scores).
	 * 
	 * @param i
	 */
	public void setOnlyWorldUnlocked(int i) {
		for (int j = 0; j < unlocked.length; j++) {
			if (getScore(j + 1) == 0) {
				unlocked[j] = false;
			}
		}
		unlocked[i - 1] = true;
		savePreferences(context);
	}

	public void setAllWorldsUnlocked() {
		for (int j = 0; j < unlocked.length; j++) {
			if (getScore(j + 1) == 0) {
				unlocked[j] = true;
			}
		}
		savePreferences(context);
	}

	public void setFullVersion(boolean fullVersion) {
		this.fullVersion = fullVersion;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_FULLVERSION_CHANGED);
	}

	public void showBannerAds() {
		if (context instanceof ShowWorldActivity && context.getString(R.string.showBannerAds).equals("true")) {
			((ShowWorldActivity) context).showBannerAd();
		}
	}

	public void hideBannerAds() {
		if (context instanceof ShowWorldActivity) {
			((ShowWorldActivity) context).hideBannerAd();
		}
	}

	public void showPopupAd() {
		if (context.getString(R.string.showPopupAds).equals("true") && !isFullVersion()) {
			System.out.println("POPUP AD!!!!!");
			new AdDialog(context).show();
		}
	}

	public TexturePickerDialog lastTexturePickerDialog;

	public boolean isStereoscopic() {
		return stereoscopic;
	}

	public void setThemeName(String themeName) {
		this.themeName = themeName;
		try {
			this.theme = (Theme) this.getClass().getClassLoader().loadClass(themeName).getDeclaredConstructor().newInstance();
			typeface = null;
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public String getThemeName() {
		return themeName;
	}

	public Theme getTheme() {
		return theme;
	}

	HashMap<String, Object> properties = new HashMap<String, Object>();

	public Typeface getTypeface(Context context) {
		if (typeface == null) {
			try {
				String font = getTheme().font;
				typeface = Typeface.createFromAsset(context.getAssets(), font);
			} catch (Throwable e) {
				System.err.println("Could not create typeface for app.");
			}
		}
		return typeface;
	}

	public Object getProperty(String propertyName) {
		return properties.get(propertyName);
	}

	/**
	 * Loads a bitmap for editing, such as in the eggworld decorator
	 * 
	 * @param fileName
	 * @return
	 */
	public Bitmap loadBitmap(String fileName) {
		Bitmap bitmap = null;
		try {
			File file = new File(getContext().getFilesDir(), fileName);
			if (!file.exists()) {
				// create a new bitmap, set to white
				bitmap = Bitmap.createBitmap(512, 512, Config.RGB_565);
				for (int i = 0; i < 512; i++) {
					for (int j = 0; j < 512; j++) {
						bitmap.setPixel(i, j, 0xFFFFFFFF);
					}
				}
				saveBitmap(bitmap, fileName);
			}
			InputStream inStream = new BufferedInputStream(new FileInputStream(file), 65536);
			Bitmap tbitmap = BitmapFactory.decodeStream(inStream);
			inStream.close();
			bitmap = tbitmap.copy(tbitmap.getConfig(), true);
			tbitmap.recycle();
			// bitmap = tbitmap;

		} catch (Exception e) {
			e.printStackTrace();
		}
		return bitmap;
	}

	/**
	 * Saves a bitmap to app-local files.
	 * 
	 * @param bitmap
	 * @param fileName
	 */
	public void saveBitmap(Bitmap bitmap, String fileName) {
		try {
			File file = new File(getContext().getFilesDir(), fileName);
			if (file.exists()) {
				file.delete();
			}
			OutputStream outStream = new BufferedOutputStream(new FileOutputStream(file), 65536);
			bitmap.compress(CompressFormat.PNG, 100, outStream);
			outStream.close();
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	/**
	 * Loads a RAW wave file into a wave table
	 * 
	 * @param fileName
	 * @return
	 */
	public double[] loadWave(String fileName, boolean external) throws Exception {
		System.out.println("Loading wav file: " + fileName);
		File file;
		if (fileName.startsWith("file:")) { // via an external url
			file = new File(fileName.substring(7));
		} else if (fileName.startsWith("/")) { // full path file
			file = new File(fileName);
		} else { // within the application
			if (external) {
				try {
					file = new File(getContext().getExternalFilesDir(null), fileName);
				} catch (Exception e) {
					file = new File(getContext().getFilesDir(), fileName);
				}
			} else {
				file = new File(getContext().getFilesDir(), fileName);
			}
		}
		InputStream is;
		long len;
		if (file.exists()) {
			is = new FileInputStream(file);
			len = file.length();
		} else {
			// if file not found, perhaps it has a built-in replacement, so try assets
			System.out.println("Looking for wav in assets");
			file = null;
			fileName = trimName(fileName);
			is = context.getAssets().open(fileName);
			len = context.getAssets().openFd(fileName).getLength();
		}
		WavFile wavFile = WavFile.openWavFile(is, len);
		int waveLength = Math.min((int) wavFile.getNumFrames(), 1000000);
		double[] wave = new double[waveLength];
		wavFile.readFramesMono(wave, waveLength);
		return wave;
	}

	private String trimName(String sampleName) {
		if (sampleName.lastIndexOf("/") >= 0) {
			return sampleName.substring(sampleName.lastIndexOf("/") + 1);
		} else {
			return sampleName;
		}
	}

	public Object loadObject(String fileName) {
		return loadObject(fileName, false);
	}

	public InputStream loadFile(String fileName, boolean external) {
		InputStream inStream = null;
		if (fileName.startsWith("file:")) { // via an external url
			try {
				File file = new File(fileName.substring(7));
				inStream = new FileInputStream(file);
			} catch (Exception e) {
			}
		} else { // within the application
			if (external && getContext().getExternalFilesDir(null) != null) { // external file
				try {
					File file = new File(getContext().getExternalFilesDir(null), fileName);
					inStream = new FileInputStream(file);
				} catch (Exception e) {
				}
			}
			if (inStream == null) { // internal file
				try {
					File file = new File(getContext().getFilesDir(), fileName);
					inStream = new FileInputStream(file);
				} catch (Exception e) {
				}
			}
			// if file not found, it is a built-in. so try asset
			if (inStream == null) {
				try {
					inStream = context.getAssets().open(fileName.trim());
				} catch (Exception e) {
				}
			}
		}
		return inStream;
	}

	/**
	 * Loads a serializable object from a file.
	 * 
	 * @param fileName
	 * @return
	 */
	public Object loadObject(String fileName, boolean external) {
		Object object = null;
		if (fileName.startsWith("file:")) { // via an external url
			try {
				File file = new File(fileName.substring(7));
				ObjectInputStream inStream = new ObjectInputStream(new FileInputStream(file));
				object = inStream.readObject();
				inStream.close();
			} catch (Exception e) {
			}
		} else { // within the application
			if (external && getContext().getExternalFilesDir(null) != null) { // external file
				try {
					File file = new File(getContext().getExternalFilesDir(null), fileName);
					ObjectInputStream inStream = new ObjectInputStream(new FileInputStream(file));
					object = inStream.readObject();
					inStream.close();
				} catch (Exception e) {
				}
			}
			if (object == null) { // internal file
				try {
					File file = new File(getContext().getFilesDir(), fileName);
					ObjectInputStream inStream = new ObjectInputStream(new FileInputStream(file));
					object = inStream.readObject();
					inStream.close();
				} catch (Exception e) {
				}
			}
			// if file not found, it is a built-in. so try asset
			if (object == null) {
				try {
					InputStream is = context.getAssets().open(fileName.trim());
					ObjectInputStream inStream = new ObjectInputStream(is);
					object = inStream.readObject();
					inStream.close();
				} catch (Exception e) {
				}
			}
		}
		return object;
	}

	public void deleteObject(String fileName) {
		deleteObject(fileName, false);
	}

	public void deleteObject(String fileName, boolean external) {
		try {
			File file;
			if (fileName.startsWith("file:")) { // an external file
				file = new File(fileName.substring(7));
			} else { // within the application
				if (external && getContext().getExternalFilesDir(null) != null) {
					file = new File(getContext().getExternalFilesDir(null), fileName);
				} else {
					file = new File(getContext().getFilesDir(), fileName);
				}
			}
			file.delete();
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public void saveObject(Object object, String fileName) {
		saveObject(object, fileName, false);
	}

	/**
	 * Saves an object to app-local files. The object needs to be serializable
	 */
	public void saveObject(Object object, String fileName, boolean external) {
		boolean saved = false;
		if (external && getContext().getExternalFilesDir(null) != null) {
			try {
				File file = new File(getContext().getExternalFilesDir(null), fileName);
				if (file.exists()) {
					file.delete();
				}
				ObjectOutputStream outStream = new ObjectOutputStream(new FileOutputStream(file));
				outStream.writeObject(object);
				outStream.close();
				saved = true;
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
		if (!saved) {
			try {
				File file = new File(getContext().getFilesDir(), fileName);
				if (file.exists()) {
					file.delete();
				}
				ObjectOutputStream outStream = new ObjectOutputStream(new FileOutputStream(file));
				outStream.writeObject(object);
				outStream.close();
				saved = true;
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
	}

	/**
	 * Exports an object to sdcard storage.
	 */
	public File exportObject(Object object, String fileName) {
		File file;
		try {
			File appDir = new File(Environment.getExternalStorageDirectory() + "/Android/data/" + context.getApplicationInfo().packageName);
			if (!appDir.exists()) {
				appDir.mkdir();
			}
			file = new File(appDir, fileName);
			if (file.exists()) {
				file.delete();
			}
			ObjectOutputStream outStream = new ObjectOutputStream(new FileOutputStream(file));
			outStream.writeObject(object);
			outStream.close();
		} catch (Exception e) {
			e.printStackTrace();
			return null;
		}
		return file;
	}

	public boolean isCustomizeMode() {
		return customizeMode;
	}

	public void setCustomizeMode(boolean mode) {
		customizeMode = mode;
	}

	public boolean isCustomizable(int worldNum) {
		if (!isWorldUnlocked(worldNum)) {
			return false;
		}
		int id = 0;
		if (worldNum == 1) {
			id = R.string.world1customizable;
		} else if (worldNum == 2) {
			id = R.string.world2customizable;
		} else if (worldNum == 3) {
			id = R.string.world3customizable;
		} else if (worldNum == 4) {
			id = R.string.world4customizable;
		} else if (worldNum == 5) {
			id = R.string.world5customizable;
		} else if (worldNum == 6) {
			id = R.string.world6customizable;
		} else if (worldNum == 7) {
			id = R.string.world7customizable;
		} else if (worldNum == 8) {
			id = R.string.world8customizable;
		} else if (worldNum == 9) {
			id = R.string.world9customizable;
		} else if (worldNum == 10) {
			id = R.string.world10customizable;
		} else if (worldNum == 11) {
			id = R.string.world11customizable;
		} else if (worldNum == 12) {
			id = R.string.world12customizable;
		} else if (worldNum == 13) {
			id = R.string.world13customizable;
		} else if (worldNum == 14) {
			id = R.string.world14customizable;
		} else if (worldNum == 15) {
			id = R.string.world15customizable;
		} else if (worldNum == 16) {
			id = R.string.world16customizable;
		} else if (worldNum == 17) {
			id = R.string.world17customizable;
		} else if (worldNum == 18) {
			id = R.string.world18customizable;
		} else if (worldNum == 19) {
			id = R.string.world19customizable;
		} else if (worldNum == 20) {
			id = R.string.world20customizable;
		} else if (worldNum == 21) {
			id = R.string.world21customizable;
		} else if (worldNum == 22) {
			id = R.string.world22customizable;
		} else if (worldNum == 23) {
			id = R.string.world23customizable;
		} else if (worldNum == 24) {
			id = R.string.world24customizable;
		} else {
			return false;
		}
		if (context == null) {
			return false;
		}
		return "true".equals(context.getString(id));
	}

	public String getAvatarDisplayName(int avatarNum, String name) {
		if (avatarDisplayNames[avatarNum - 1] != null) {
			return avatarDisplayNames[avatarNum - 1];
		}
		return name;
	}

	public void setAvatarDisplayName(int avatarNum, String displayName) {
		avatarDisplayNames[avatarNum - 1] = displayName;
	}

	public void vibrate(int milliseconds) {
		if (isVibration()) {
			Vibrator vibrator = (Vibrator) context.getSystemService(Activity.VIBRATOR_SERVICE);
			if (vibrator != null) {
				vibrator.vibrate(milliseconds);
			}
		}
	}

	public boolean hasTouchScreen() {
		PackageManager pm = context.getPackageManager();
		if (pm.hasSystemFeature(PackageManager.FEATURE_FAKETOUCH)) {
			return true;
		}
		return false;
	}

	public void setLocalFolder(String localFolder) {
		this.localFolder = localFolder;
		savePreferences(this.context);
	}

	public String getLocalFolder() {
		return localFolder;
	}

	public void setShowDebugLogging(boolean showDebugLogging) {
		this.showDebugLogging = showDebugLogging;
	}

	public boolean isShowDebugLogging() {
		return showDebugLogging;
	}

	public void setProperty(String propertyName, Object value) {
		properties.put(propertyName, value);
	}

	public void setSharedServer(String sharedServer) {
		this.sharedServer = sharedServer;
		savePreferences(this.context);
	}

	public String getSharedServer() {
		return sharedServer;
	}

	public void log(String message) {
		for (int i = 1; i < MAX_LOG_LINES; i++) {
			logMessages[i - 1] = logMessages[i];
		}
		logMessages[MAX_LOG_LINES - 1] = message;
		fireClientModelChanged(ClientModelChangedEvent.EVENT_TYPE_LOG_UPDATED);
	}

	public void clearLog() {
		for (int i = 0; i < MAX_LOG_LINES; i++) {
			logMessages[i] = "";
		}
	}

	// Private methods

}
