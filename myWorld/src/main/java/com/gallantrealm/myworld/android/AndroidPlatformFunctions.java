package com.gallantrealm.myworld.android;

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
import java.util.List;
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
import com.gallantrealm.android.HttpFileCache;
import com.gallantrealm.android.MessageDialog;
import com.gallantrealm.myworld.android.themes.DefaultTheme;
import com.gallantrealm.myworld.android.themes.Theme;
import com.gallantrealm.myworld.client.model.IPlatformFunctions;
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

public class AndroidPlatformFunctions implements IPlatformFunctions {

	static final String SKU_FULL_VERSION = "fullversion";

	private Activity context;
	private SharedPreferences sharedPreferences;
	private SharedPreferences.Editor sharedPreferencesEditor;

	private int nSongPlayers;
	private int songId;
	private MediaPlayer songPlayer;

	private String themeName = "com.gallantrealm.myworld.android.themes.DefaultTheme";
	private Theme theme = new DefaultTheme();
	private Typeface typeface;

	private BillingClient billingClient;
	private boolean billingClientConnected;

	@Override
	public void setContext(Object context) {
		this.context = (Activity) context;
	}

	@Override
	public Object getContext() {
		return context;
	}

	@Override
	public boolean isPauseAction(Object action) {
		return action instanceof PauseAction;
	}

	@Override
	public void beginReadPreferences(Object context) {
		sharedPreferences = PreferenceManager.getDefaultSharedPreferences((Context) context);
	}

	@Override
	public int getPreferenceInt(String key, int defaultValue) {
		return sharedPreferences.getInt(key, defaultValue);
	}

	@Override
	public long getPreferenceLong(String key, long defaultValue) {
		return sharedPreferences.getLong(key, defaultValue);
	}

	@Override
	public float getPreferenceFloat(String key, float defaultValue) {
		return sharedPreferences.getFloat(key, defaultValue);
	}

	@Override
	public boolean getPreferenceBoolean(String key, boolean defaultValue) {
		return sharedPreferences.getBoolean(key, defaultValue);
	}

	@Override
	public String getPreferenceString(String key, String defaultValue) {
		return sharedPreferences.getString(key, defaultValue);
	}

	@Override
	public void beginWritePreferences(Object context) {
		sharedPreferences = PreferenceManager.getDefaultSharedPreferences((Context) context);
		sharedPreferencesEditor = sharedPreferences.edit();
	}

	@Override
	public void putPreferenceInt(String key, int value) {
		sharedPreferencesEditor.putInt(key, value);
	}

	@Override
	public void putPreferenceLong(String key, long value) {
		sharedPreferencesEditor.putLong(key, value);
	}

	@Override
	public void putPreferenceFloat(String key, float value) {
		sharedPreferencesEditor.putFloat(key, value);
	}

	@Override
	public void putPreferenceBoolean(String key, boolean value) {
		sharedPreferencesEditor.putBoolean(key, value);
	}

	@Override
	public void putPreferenceString(String key, String value) {
		sharedPreferencesEditor.putString(key, value);
	}

	@Override
	public void commitPreferences() {
		sharedPreferencesEditor.commit();
		sharedPreferencesEditor = null;
	}

	@Override
	public String getDefaultAvatarName(Object context) {
		return ((Context) context).getString(R.string.defaultAvatarName);
	}

	@Override
	public String getDefaultWorldName(Object context) {
		return ((Context) context).getString(R.string.defaultWorldName);
	}

	@Override
	public String getDefaultWorldClassName(Object context) {
		return ((Context) context).getString(R.string.defaultWorldClassName);
	}

	@Override
	public boolean isDefaultFullVersion(Object context) {
		return "true".equals(((Context) context).getString(R.string.fullVersion));
	}

	@Override
	public String getDefaultLocalFolder() {
		return Environment.getExternalStorageDirectory().toString() + "/webworlds";
	}

	@Override
	public void playSong(int songId, boolean playMusic) {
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
			songPlayer = MediaPlayer.create(context, this.songId);
			if (songPlayer == null) {
				return;
			}
			songPlayer.setLooping(true);
			songPlayer.setVolume(1f, 1f);
		}
		nSongPlayers++;
		if (nSongPlayers == 1) {
			if (playMusic) {
				songPlayer.start();
			}
		}
	}

	@Override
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

	@Override
	public boolean isScreenOn() {
		PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
		return pm.isInteractive();
	}

	@Override
	public boolean canUseScreenControl() {
		if (context.getString(R.string.supportsScreenController).equals("true") && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
			return true;
		} else {
			return false;
		}
	}

	@Override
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

	@Override
	public boolean useGamepad(Object context) {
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

	@Override
	public void buyFullVersion(Object activityObj, final Runnable onPurchased) {
		final Activity activity = (Activity) activityObj;
		try {
			//		if (billingClient == null) {
			Log.d("ClientModel", "initializing billing client");
			billingClient = BillingClient.newBuilder(this.context).setListener(new PurchasesUpdatedListener() {
				public void onPurchasesUpdated(final BillingResult billingResult, final List<Purchase> purchases) {
					Log.d("ClientModel", ">> onPurchasesUpdated");
					if (billingResult.getResponseCode() == BillingResponseCode.OK && purchases != null && purchases.size() >= 1) {
						activity.runOnUiThread(new Runnable() {
							public void run() {
								onPurchased.run();
								Purchase purchase = purchases.get(0);
								AcknowledgePurchaseParams acknowledgePurchaseParams =
										AcknowledgePurchaseParams.newBuilder()
												.setPurchaseToken(purchase.getPurchaseToken())
												.build();
								billingClient.acknowledgePurchase(acknowledgePurchaseParams, new AcknowledgePurchaseResponseListener() {
									public void onAcknowledgePurchaseResponse(BillingResult billingResult) {
										Log.d("ClientModel", "Purchase acknowledged: " + billingResult.getResponseCode());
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
								onPurchased.run();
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

	@Override
	public boolean canShowAds(boolean isAmazon, boolean isGoogle) {
		if (isChromebook()) {
			return false;
		}
		return ((isAmazon || isGoogle) && !context.getString(R.string.amazonappkey).equals("")) //
				|| (isGoogle && !context.getString(R.string.admobid).equals(""));
	}

	@Override
	public void initAds() {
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

	@Override
	public boolean isChromebook() {
		return context.getPackageManager().hasSystemFeature("org.chromium.arc.device_management");
	}

	@Override
	public void showBannerAds() {
		if (context instanceof ShowWorldActivity && context.getString(R.string.showBannerAds).equals("true")) {
			((ShowWorldActivity) context).showBannerAd();
		}
	}

	@Override
	public void hideBannerAds() {
		if (context instanceof ShowWorldActivity) {
			((ShowWorldActivity) context).hideBannerAd();
		}
	}

	@Override
	public void showPopupAd() {
		if (context.getString(R.string.showPopupAds).equals("true")) {
			System.out.println("POPUP AD!!!!!");
			new AdDialog(context).show();
		}
	}

	@Override
	public void setThemeName(String themeName) {
		this.themeName = themeName;
		try {
			this.theme = (Theme) this.getClass().getClassLoader().loadClass(themeName).getDeclaredConstructor().newInstance();
			typeface = null;
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	@Override
	public String getThemeName() {
		return themeName;
	}

	@Override
	public Object getTheme() {
		return theme;
	}

	@Override
	public Object getTypeface(Object context) {
		if (typeface == null) {
			try {
				String font = theme.font;
				typeface = Typeface.createFromAsset(((Context) context).getAssets(), font);
			} catch (Throwable e) {
				System.err.println("Could not create typeface for app.");
			}
		}
		return typeface;
	}

	@Override
	public Object loadBitmap(String fileName) {
		Bitmap bitmap = null;
		try {
			File file = new File(context.getFilesDir(), fileName);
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

	@Override
	public void saveBitmap(Object bitmapObj, String fileName) {
		Bitmap bitmap = (Bitmap) bitmapObj;
		try {
			File file = new File(context.getFilesDir(), fileName);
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

	@Override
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
					file = new File(context.getExternalFilesDir(null), fileName);
				} catch (Exception e) {
					file = new File(context.getFilesDir(), fileName);
				}
			} else {
				file = new File(context.getFilesDir(), fileName);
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

	@Override
	public InputStream loadFile(String fileName, boolean external) {
		InputStream inStream = null;
		if (fileName.startsWith("http:") || fileName.startsWith("https:")) { // via web url
			try {
				File file = HttpFileCache.getFile(fileName, context);
				if (file != null) {
					inStream = new FileInputStream(file);
				}
			} catch (Exception e) {
				System.err.println("ClientModel.loadFile: " + e.getMessage());
			}
		} else if (fileName.startsWith("file:")) { // via an external url
			try {
				File file = new File(fileName.substring(7));
				inStream = new FileInputStream(file);
			} catch (Exception e) {
			}
		} else { // within the application
			if (external && context.getExternalFilesDir(null) != null) { // external file
				try {
					File file = new File(context.getExternalFilesDir(null), fileName);
					inStream = new FileInputStream(file);
				} catch (Exception e) {
				}
			}
			if (inStream == null) { // internal file
				try {
					File file = new File(context.getFilesDir(), fileName);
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

	@Override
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
			if (external && context.getExternalFilesDir(null) != null) { // external file
				try {
					File file = new File(context.getExternalFilesDir(null), fileName);
					ObjectInputStream inStream = new ObjectInputStream(new FileInputStream(file));
					object = inStream.readObject();
					inStream.close();
				} catch (Exception e) {
				}
			}
			if (object == null) { // internal file
				try {
					File file = new File(context.getFilesDir(), fileName);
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

	@Override
	public void deleteObject(String fileName, boolean external) {
		try {
			File file;
			if (fileName.startsWith("file:")) { // an external file
				file = new File(fileName.substring(7));
			} else { // within the application
				if (external && context.getExternalFilesDir(null) != null) {
					file = new File(context.getExternalFilesDir(null), fileName);
				} else {
					file = new File(context.getFilesDir(), fileName);
				}
			}
			file.delete();
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	@Override
	public void saveObject(Object object, String fileName, boolean external) {
		boolean saved = false;
		if (external && context.getExternalFilesDir(null) != null) {
			try {
				File file = new File(context.getExternalFilesDir(null), fileName);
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
				File file = new File(context.getFilesDir(), fileName);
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

	@Override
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

	@Override
	public boolean isWorldCustomizable(int worldNum) {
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

	@Override
	public void vibrate(int milliseconds) {
		Vibrator vibrator = (Vibrator) context.getSystemService(Activity.VIBRATOR_SERVICE);
		if (vibrator != null) {
			vibrator.vibrate(milliseconds);
		}
	}

	@Override
	public boolean hasTouchScreen() {
		PackageManager pm = context.getPackageManager();
		if (pm.hasSystemFeature(PackageManager.FEATURE_FAKETOUCH)) {
			return true;
		}
		return false;
	}

	private void querySkuDetails(final Activity activity) {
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

	private void launchPurchaseFlow(final Activity activity, SkuDetails skuDetails) {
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

	private String trimName(String sampleName) {
		if (sampleName.lastIndexOf("/") >= 0) {
			return sampleName.substring(sampleName.lastIndexOf("/") + 1);
		} else {
			return sampleName;
		}
	}

}
