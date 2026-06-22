package com.apimaker.reader; // Or your app's package name

import android.content.Context;
import android.content.SharedPreferences;

public class AppPreferences {
    private static final String PREFS_NAME = "ReaderAppSettingsPrefs";
    private static final String KEY_CUSTOM_SERVER_URL = "custom_server_url";

    // This is your application's default.
    // It can be overridden by the user.
    public static final String COMPILE_TIME_DEFAULT_SERVER_URL = Constants.DEFAULT_SERVER_URL; // IMPORTANT: SET YOUR ACTUAL DEFAULT

    private static SharedPreferences getSharedPreferences(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void setCustomServerUrl(Context context, String url) {
        SharedPreferences.Editor editor = getSharedPreferences(context).edit();
        if (url == null || url.trim().isEmpty()) {
            editor.remove(KEY_CUSTOM_SERVER_URL); // Revert to compile-time default if cleared
        } else {
            editor.putString(KEY_CUSTOM_SERVER_URL, url.trim());
        }
        editor.apply();
    }

    // Private getter for the raw custom URL string
    public static String getStoredCustomServerUrl(Context context) {
        return getSharedPreferences(context).getString(KEY_CUSTOM_SERVER_URL, null);
    }

    /**
     * Gets the current server URL to be used by the application.
     * It prioritizes a user-defined URL, otherwise falls back to the
     * compile-time default.
     */
    public static String getCurrentServerUrl(Context context) {
        String customUrl = getStoredCustomServerUrl(context);
        return (customUrl != null && !customUrl.isEmpty()) ? customUrl : COMPILE_TIME_DEFAULT_SERVER_URL;
    }
}
