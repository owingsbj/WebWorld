package com.gallantrealm.myworld.client.model;

import java.io.File;
import java.io.InputStream;

public interface IPlatformFunctions {

	void setContext(Object context);

	Object getContext();

	boolean isPauseAction(Object action);

	void beginReadPreferences(Object context);

	int getPreferenceInt(String key, int defaultValue);

	long getPreferenceLong(String key, long defaultValue);

	float getPreferenceFloat(String key, float defaultValue);

	boolean getPreferenceBoolean(String key, boolean defaultValue);

	String getPreferenceString(String key, String defaultValue);

	void beginWritePreferences(Object context);

	void putPreferenceInt(String key, int value);

	void putPreferenceLong(String key, long value);

	void putPreferenceFloat(String key, float value);

	void putPreferenceBoolean(String key, boolean value);

	void putPreferenceString(String key, String value);

	void commitPreferences();

	String getDefaultAvatarName(Object context);

	String getDefaultWorldName(Object context);

	String getDefaultWorldClassName(Object context);

	boolean isDefaultFullVersion(Object context);

	String getDefaultLocalFolder();

	void playSong(int songId, boolean playMusic);

	void stopSong();

	boolean isScreenOn();

	boolean canUseScreenControl();

	boolean canUseSensors();

	boolean useGamepad(Object context);

	void buyFullVersion(Object activity, Runnable onPurchased);

	boolean canShowAds(boolean isAmazon, boolean isGoogle);

	void initAds();

	boolean isChromebook();

	void showBannerAds();

	void hideBannerAds();

	void showPopupAd();

	void setThemeName(String themeName);

	String getThemeName();

	Object getTheme();

	Object getTypeface(Object context);

	Object loadBitmap(String fileName);

	void saveBitmap(Object bitmap, String fileName);

	double[] loadWave(String fileName, boolean external) throws Exception;

	InputStream loadFile(String fileName, boolean external);

	Object loadObject(String fileName, boolean external);

	void deleteObject(String fileName, boolean external);

	void saveObject(Object object, String fileName, boolean external);

	File exportObject(Object object, String fileName);

	boolean isWorldCustomizable(int worldNum);

	void vibrate(int milliseconds);

	boolean hasTouchScreen();

}
