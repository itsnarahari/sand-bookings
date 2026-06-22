package com.apimaker.reader;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.View;
import android.webkit.URLUtil; // For URL validation
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.textfield.TextInputEditText; // For Material EditText

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSIONS_REQUEST_CODE = 101;
    private static final int FOREGROUND_SERVICE_PERMISSION_REQUEST_CODE = 102; // Consistent naming

    private TextView textViewSimInfo;
    private TextView textViewListenerStatus;
    private Button buttonRequestPermissions;

    // --- New UI Elements for Server URL ---
    private TextInputEditText editTextServerUrl;
    private Button buttonSaveServerUrl;
    private Button buttonResetToDefaultUrl;
    private TextView textViewCurrentEffectiveUrl;
    // --- End New UI Elements ---

    private static final String TAG = "MainActivity";
    private static final String SMS_READER_PREFS_NAME = "SmsReaderPrefs"; // Renamed for clarity if different from AppPreferences
    private static final String KEY_LISTENER_ACTIVE = "smsListenerActive";

    public static final String SIM_INFO_PREFS_NAME = "SimInfoPrefs"; // If you keep SIM info separate
    public static final String KEY_SIM_PREFIX = "sim_number_for_subid_";

    private SharedPreferences smsReaderSharedPreferences; // For listener active status

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        View rootLayout = findViewById(R.id.main_activity_root_layout);
        Log.d(TAG, "onCreate: findViewById(R.id.main_activity_root_layout) result: " + rootLayout);

        if (rootLayout != null) {
            final int originalPaddingLeft = rootLayout.getPaddingLeft();
            final int originalPaddingTop = rootLayout.getPaddingTop();
            final int originalPaddingRight = rootLayout.getPaddingRight();
            final int originalPaddingBottom = rootLayout.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, windowInsets) -> {
                // Using WindowInsetsCompat.Type.systemBars() is generally good.
                // The toPlatformInsets() call is fine.
                // This logic seems standard for handling edge-to-edge.
                Insets systemBarInsets = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    systemBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()).toPlatformInsets();
                }
                // The original code had toPlatformInsets() inside an SDK_INT check,
                // but getInsets(Type) itself gives you an Insets object compatible with androidx.core.graphics.Insets
                // Let's simplify slightly, assuming androidx.core.graphics.Insets is used.
                // If systemBarInsets directly provides left, top, right, bottom, that's preferred.
                // The original code was:
                // Insets systemBarInsets = null;
                // if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                //     systemBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()).toPlatformInsets();
                // }
                // if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && systemBarInsets != null) { // Added null check here
                // For simplicity and broader compatibility with androidx.core.graphics.Insets:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    v.setPadding(
                            originalPaddingLeft + systemBarInsets.left,
                            originalPaddingTop + systemBarInsets.top,
                            originalPaddingRight + systemBarInsets.right,
                            originalPaddingBottom + systemBarInsets.bottom
                    );
                }
                return WindowInsetsCompat.CONSUMED;
            });
            Log.d(TAG, "onCreate: setOnApplyWindowInsetsListener set");
        } else {
            Log.e(TAG, "onCreate: rootLayout (R.id.main_activity_root_layout) is NULL!");
            // If rootLayout is null, this is a major problem with your R.layout.activity_home
        }

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        smsReaderSharedPreferences = getSharedPreferences(SMS_READER_PREFS_NAME, Context.MODE_PRIVATE);

        textViewSimInfo = findViewById(R.id.textViewSimInfo);
        textViewListenerStatus = findViewById(R.id.textViewListenerStatus);
        buttonRequestPermissions = findViewById(R.id.buttonRequestPermissions);

        // --- Initialize New UI Elements ---
        editTextServerUrl = findViewById(R.id.editTextServerUrl);
        buttonSaveServerUrl = findViewById(R.id.buttonSaveServerUrl);
        buttonResetToDefaultUrl = findViewById(R.id.buttonResetToDefaultUrl);
        textViewCurrentEffectiveUrl = findViewById(R.id.textViewCurrentEffectiveUrl);
        // --- End Initialize New UI Elements ---


        buttonRequestPermissions.setOnClickListener(v -> checkAndRequestPermissions());

        // --- Setup Server URL Configuration Listeners ---
        setupServerUrlConfigListeners();
        loadAndDisplayCurrentServerUrl(); // Load URL when activity starts
        // --- End Setup Server URL ---

        // Initial Permission Check (Simplified for clarity - your existing logic is fine)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            // Requesting multiple permissions at once is better if they are all needed for core functionality
            checkAndRequestPermissions(); // Use your comprehensive check
        } else {
            // If SMS permission is granted, check for foreground service permission (Android 14+)
            requestForegroundServicePermission();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (checkPermissions()) {
            buttonRequestPermissions.setVisibility(View.GONE);
            loadSimInfo();
            setListenerActiveInPrefs(true); // Assuming active if permissions are granted
            updateListenerStatusText();
            startOtpService(); // Consider if this should always start or be user-initiated
            requestIgnoreBatteryOptimization(); // Request if not already ignoring
        } else {
            buttonRequestPermissions.setVisibility(View.VISIBLE);
            textViewSimInfo.setText("Permissions needed to display SIM info and listen for SMS.");
            setListenerActiveInPrefs(false);
            updateListenerStatusText();
        }
        loadAndDisplayCurrentServerUrl(); // Refresh URL display on resume
    }

    // --- Server URL Configuration Methods ---
    private void setupServerUrlConfigListeners() {
        buttonSaveServerUrl.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String newUrl = "";
                if (editTextServerUrl.getText() != null) {
                    newUrl = editTextServerUrl.getText().toString().trim();
                }

                if (newUrl.isEmpty()) { // User wants to reset to default
                    AppPreferences.setCustomServerUrl(MainActivity.this, null); // Pass null to clear
                    Toast.makeText(MainActivity.this, "Server URL reset to default.", Toast.LENGTH_SHORT).show();
                    Log.i(TAG, "Server URL reset to default by saving empty string.");
                } else if (isValidUrlFormat(newUrl)) {
                    AppPreferences.setCustomServerUrl(MainActivity.this, newUrl);
                    Toast.makeText(MainActivity.this, "Server URL saved!", Toast.LENGTH_SHORT).show();
                    Log.i(TAG, "Custom Server URL saved: " + newUrl);
                } else {
                    Toast.makeText(MainActivity.this, "Invalid URL format. Please include http:// or https://", Toast.LENGTH_LONG).show();
                    Log.w(TAG, "Invalid URL format entered: " + newUrl);
                }
                loadAndDisplayCurrentServerUrl(); // Update the displayed URL
            }
        });

        buttonResetToDefaultUrl.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AppPreferences.setCustomServerUrl(MainActivity.this, null); // Clear custom URL
                Toast.makeText(MainActivity.this, "Server URL reset to default.", Toast.LENGTH_SHORT).show();
                Log.i(TAG, "Server URL reset to default via Reset button.");
                loadAndDisplayCurrentServerUrl();
            }
        });
    }

    private void loadAndDisplayCurrentServerUrl() {
        // This line determines the URL that will actually be used (custom if valid, else default)
        String effectiveUrl = AppPreferences.getCurrentServerUrl(this);

        // Set BOTH the EditText and the TextView to show the URL that is currently in effect.
        editTextServerUrl.setText(effectiveUrl); // EditText now shows the effective URL
        textViewCurrentEffectiveUrl.setText(effectiveUrl);

        Log.d(TAG, "Loaded for display - Effective URL (shown in EditText & TextView): '" + effectiveUrl + "'");
    }


    private boolean isValidUrlFormat(String url) {
        if (url == null || url.trim().isEmpty()) {
            return false;
        }
        // URLUtil.isValidUrl is basic. For simple http/https needs:
        return URLUtil.isHttpUrl(url) || URLUtil.isHttpsUrl(url);
    }
    // --- End Server URL Configuration Methods ---


    private boolean isListenerActiveAccordingToPrefs() {
        return smsReaderSharedPreferences.getBoolean(KEY_LISTENER_ACTIVE, false);
    }

    private void setListenerActiveInPrefs(boolean isActive) {
        SharedPreferences.Editor editor = smsReaderSharedPreferences.edit();
        editor.putBoolean(KEY_LISTENER_ACTIVE, isActive);
        editor.apply();
    }

    private boolean checkPermissions() {
        int readSmsPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS);
        int receiveSmsPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS);
        int phoneStatePermission = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE);
        // On Android 14 (API 34) and above, also check FOREGROUND_SERVICE_REMOTE_MESSAGING for the service
        boolean foregroundServiceMessagingPermissionGranted = true; // Assume true for older versions
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { // API 34
            foregroundServiceMessagingPermissionGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING) == PackageManager.PERMISSION_GRANTED;
        }


        return readSmsPermission == PackageManager.PERMISSION_GRANTED &&
                receiveSmsPermission == PackageManager.PERMISSION_GRANTED &&
                phoneStatePermission == PackageManager.PERMISSION_GRANTED &&
                foregroundServiceMessagingPermissionGranted; // Include in overall check if targeting/running on API 34+
    }

    private void checkAndRequestPermissions() {
        List<String> listPermissionsNeeded = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            listPermissionsNeeded.add(Manifest.permission.READ_SMS);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            listPermissionsNeeded.add(Manifest.permission.RECEIVE_SMS);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            listPermissionsNeeded.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { // API 34
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING) != PackageManager.PERMISSION_GRANTED) {
                listPermissionsNeeded.add(Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING);
            }
        }


        if (!listPermissionsNeeded.isEmpty()) {
            ActivityCompat.requestPermissions(this, listPermissionsNeeded.toArray(new String[0]), PERMISSIONS_REQUEST_CODE);
        } else {
            // All permissions already granted, proceed with app logic
            if (!isListenerActiveAccordingToPrefs()) {
                setListenerActiveInPrefs(true);
            }
            updateListenerStatusText();
            loadSimInfo();
            startOtpService(); // Consider if this should be called here or after a specific user action
            requestIgnoreBatteryOptimization();
            buttonRequestPermissions.setVisibility(View.GONE);
            Log.d(TAG, "All necessary permissions already granted.");
        }
    }

    private void loadSimInfo() {
        // --- Make sure to use the correct SharedPreferences for SIM Info ---
        SharedPreferences simInfoPrefs = getSharedPreferences(SIM_INFO_PREFS_NAME, MODE_PRIVATE);
        // --- End SIM Info Prefs ---

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                SubscriptionManager sm = (SubscriptionManager) getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                if (sm == null) {
                    textViewSimInfo.setText("Could not get SubscriptionManager.");
                    Log.e(TAG, "SubscriptionManager is null.");
                    return;
                }
                List<SubscriptionInfo> subscriptionInfos = sm.getActiveSubscriptionInfoList();
                StringBuilder simDetails = new StringBuilder();
                SharedPreferences.Editor editor = simInfoPrefs.edit(); // Use simInfoPrefs
                // It's generally better to clear only what you intend to replace,
                // or ensure other parts of the app don't rely on other keys in these prefs.
                // editor.clear(); // BE CAREFUL with clear() if these prefs store other unrelated data.

                if (subscriptionInfos != null && !subscriptionInfos.isEmpty()) {
                    for (SubscriptionInfo subInfo : subscriptionInfos) {
                        int subId = subInfo.getSubscriptionId();
                        CharSequence numberCS = subInfo.getNumber(); // Renamed for clarity
                        String phoneNumber = (numberCS != null && numberCS.length() > 0) ? numberCS.toString() : "N/A";

                        simDetails.append("SIM Slot: ").append(subInfo.getSimSlotIndex() + 1) // User-friendly slot index
                                .append("\nSub ID: ").append(subId)
                                .append("\nNumber: ").append(phoneNumber)
                                .append("\nCarrier: ").append(subInfo.getCarrierName())
                                // .append("\nDisplay Name: ").append(subInfo.getDisplayName()) // Can be verbose
                                // .append("\nICC ID: ").append(subInfo.getIccId()) // Usually not needed for display
                                .append("\n\n");

                        if (!"N/A".equals(phoneNumber)) {
                            editor.putString(KEY_SIM_PREFIX + subId, phoneNumber);
                            Log.d(TAG, "Saving to SIM Prefs: Sub ID " + subId + " -> Number " + phoneNumber);
                        } else {
                            // If number is N/A, consider removing old entry if it exists
                            editor.remove(KEY_SIM_PREFIX + subId);
                        }
                    }
                    editor.apply();
                } else {
                    simDetails.append("No active SIMs found or permission denied.");
                }
                textViewSimInfo.setText(simDetails.toString().isEmpty() ? "No SIM info available." : simDetails.toString());
            } else {
                textViewSimInfo.setText("READ_PHONE_STATE permission not granted.");
            }
        } else {
            // Legacy SIM Info (less reliable)
            TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            String phoneNumber = "N/A";
            if (tm != null && ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                // READ_PHONE_STATE is still technically needed for getLine1Number on some older devices/APIs
                // though it's often restricted or returns inaccurate data.
                try {
                    phoneNumber = tm.getLine1Number();
                    if (phoneNumber == null || phoneNumber.isEmpty()) phoneNumber = "N/A (Legacy)";
                } catch (SecurityException e) {
                    Log.w(TAG, "SecurityException getting legacy line number: " + e.getMessage());
                    phoneNumber = "N/A (Permission Issue)";
                }
            }
            textViewSimInfo.setText("SIM Info (Legacy API):\nPhone Number: " + phoneNumber);
        }
    }


    private void updateListenerStatusText() {
        if (isListenerActiveAccordingToPrefs()) {
            textViewListenerStatus.setText("SMS Listener: Active");
        } else {
            textViewListenerStatus.setText("SMS Listener: Inactive (Grant Permissions or check settings)");
        }
    }

    private void requestForegroundServicePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { // API 34
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING)
                    != PackageManager.PERMISSION_GRANTED) {
                // Only request if not already granted.
                // You might bundle this with other permissions in checkAndRequestPermissions()
                // or handle it separately if it's optional.
                // For now, let's assume it's part of the main permission request flow.
                // ActivityCompat.requestPermissions(
                //         this,
                //         new String[]{Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING},
                //         FOREGROUND_SERVICE_PERMISSION_REQUEST_CODE
                // );
                Log.d(TAG, "FOREGROUND_SERVICE_REMOTE_MESSAGING not granted. Should be requested via checkAndRequestPermissions.");
            } else {
                Log.d(TAG, "FOREGROUND_SERVICE_REMOTE_MESSAGING already granted.");
                // Potentially start service if all other conditions met, but startOtpService() is called later
            }
        } else {
            // No specific foreground service permission needed for remote messaging before API 34 for this service type.
            // startOtpService(); // Called from onResume if permissions are okay
        }
    }


    private void requestIgnoreBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                try {
                    Intent intent = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    if (intent.resolveActivity(getPackageManager()) != null) {
                        startActivity(intent);
                    } else {
                        Log.w(TAG, "No activity found to handle ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS");
                        Toast.makeText(this, "Could not open battery optimization settings.", Toast.LENGTH_SHORT).show();
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error requesting ignore battery optimizations", e);
                    Toast.makeText(this, "Error opening battery optimization settings.", Toast.LENGTH_SHORT).show();
                }
            } else if (pm == null) {
                Log.e(TAG, "PowerManager is null, cannot check battery optimization status.");
            } else {
                Log.d(TAG, "App is already ignoring battery optimizations or PowerManager is null.");
            }
        }
    }


    private void startOtpService() {
        // This is your existing service.
        // If you are migrating to WorkManager for OTP sending,
        // this service's role might change or it might be removed eventually.
        // For now, it will be started as per your existing logic.
        Intent serviceIntent = new Intent(this, OtpForegroundService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
            Log.d(TAG, "OtpForegroundService started.");
        } catch (Exception e) {
            // Catch potential SecurityException on Android 12+ if app is in background
            // or IllegalStateException if app is targeting Android S and trying to start FGS from background
            Log.e(TAG, "Could not start OtpForegroundService: " + e.getMessage());
            // Consider informing the user or fallback behavior
            Toast.makeText(this, "Could not start OTP listening service.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            boolean allCorePermissionsGranted = true;
            if (grantResults.length > 0) {
                for (int i = 0; i < permissions.length; i++) {
                    // Check if it's one of the core permissions we absolutely need
                    // FOREGROUND_SERVICE_REMOTE_MESSAGING might be handled more gracefully if denied
                    if (!permissions[i].equals(Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING)) {
                        if (grantResults[i] != PackageManager.PERMISSION_GRANTED) {
                            allCorePermissionsGranted = false;
                        }
                    }
                    Log.d(TAG, "Permission: " + permissions[i] + " Granted: " + (grantResults[i] == PackageManager.PERMISSION_GRANTED));
                }
            } else {
                allCorePermissionsGranted = false; // No results means no grant
            }

            if (allCorePermissionsGranted) {
                // Check if FOREGROUND_SERVICE_REMOTE_MESSAGING was among them and if it was granted (for API 34+)
                boolean foregroundServicePermissionOk = true;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    foregroundServicePermissionOk = ContextCompat.checkSelfPermission(this, Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING) == PackageManager.PERMISSION_GRANTED;
                    if (!foregroundServicePermissionOk) {
                        Toast.makeText(this, "Foreground service for messaging permission denied. Service might not work correctly on Android 14+.", Toast.LENGTH_LONG).show();
                    }
                }


                if (foregroundServicePermissionOk || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Toast.makeText(this, "Core permissions granted!", Toast.LENGTH_SHORT).show();
                }

                // Proceed with setup even if FGS_REMOTE_MESSAGING was denied, as other parts might work
                buttonRequestPermissions.setVisibility(View.GONE);
                setListenerActiveInPrefs(true);
                loadSimInfo();
                startOtpService(); // Start the service now that permissions are granted
                requestIgnoreBatteryOptimization();
                Log.d(TAG, "SmsListener should be active. Permissions granted.");
            } else {
                Toast.makeText(this, "Some critical permissions were denied. App functionality will be limited.", Toast.LENGTH_LONG).show();
                buttonRequestPermissions.setVisibility(View.VISIBLE);
                setListenerActiveInPrefs(false);
            }
            updateListenerStatusText();
        }
        // You might have another if block here for FOREGROUND_SERVICE_PERMISSION_REQUEST_CODE if you request it separately
        // else if (requestCode == FOREGROUND_SERVICE_PERMISSION_REQUEST_CODE) { ... }
    }
}
