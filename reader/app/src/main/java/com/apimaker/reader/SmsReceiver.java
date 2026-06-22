package com.apimaker.reader;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.util.Log;

import java.io.IOException;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class SmsReceiver extends BroadcastReceiver {

    private static final String TAG = "SmsReceiver";

    public static final String PREFS_NAME = "SimInfoPrefs"; // Same as MainActivity
    public static final String KEY_SIM_PREFIX = "sim_number_for_subid_"; // Same as MainActivity

    @SuppressLint("MissingPermission") // Permissions should be checked/ensured before this receiver is active
    @Override
    public void onReceive(Context context, Intent intent) {
        Log.d(TAG, "onReceive triggered on thread: " + Thread.currentThread().getName() +
                ". Action: " + (intent != null ? intent.getAction() : "null intent"));

        if (intent != null && Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            final PendingResult pendingResult = goAsync(); // Keep receiver alive for background work

            new Thread(() -> { // Start a new background thread
                Log.d(TAG, "Executing SMS processing logic on thread: " + Thread.currentThread().getName());
                try {
                    Bundle bundle = intent.getExtras();
                    if (bundle != null) {
                        // Try getting subId from the Intent
                        int subIdFromIntent = bundle.getInt("subscription", SubscriptionManager.INVALID_SUBSCRIPTION_ID);
                        if (subIdFromIntent == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                            subIdFromIntent = bundle.getInt("android.telephony.extra.SUBSCRIPTION_INDEX", SubscriptionManager.INVALID_SUBSCRIPTION_ID);
                        }
                        Log.d(TAG, "Initial Sub ID from Intent: " + subIdFromIntent);

                        Object[] pdus = (Object[]) bundle.get("pdus");
                        String format = bundle.getString("format");

                        if (pdus != null) {
                            for (Object pdu : pdus) {
                                SmsMessage smsMessage;
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    smsMessage = SmsMessage.createFromPdu((byte[]) pdu, format);
                                } else {
                                    smsMessage = SmsMessage.createFromPdu((byte[]) pdu);
                                }

                                String senderNum = smsMessage.getDisplayOriginatingAddress();
                                String messageBody = smsMessage.getMessageBody();
                                int determinedSubId = subIdFromIntent; // Use a new variable for the potentially modified Sub ID

                                // --- Start of Sub ID Determination Logic ---
                                if (determinedSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                                    Log.d(TAG, "Sub ID from intent was invalid. Attempting fallback.");
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                                        SubscriptionManager sm = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                                        if (sm != null && context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                                            List<SubscriptionInfo> activeSubscriptions = sm.getActiveSubscriptionInfoList();
                                            if (activeSubscriptions != null && !activeSubscriptions.isEmpty()) {
                                                if (activeSubscriptions.size() == 1) {
                                                    determinedSubId = activeSubscriptions.get(0).getSubscriptionId();
                                                    Log.d(TAG, "Fallback: Found single active subscription. Using Sub ID: " + determinedSubId);
                                                } else {
                                                    Log.w(TAG, "Fallback: Multiple active SIMs. Ambiguous without specific subId in intent.");
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                                        int defaultSmsSubId = SubscriptionManager.getDefaultSmsSubscriptionId();
                                                        if (defaultSmsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                                                            Log.d(TAG, "Fallback: Trying default SMS Sub ID: " + defaultSmsSubId);
                                                            for (SubscriptionInfo activeSub : activeSubscriptions) {
                                                                if (activeSub.getSubscriptionId() == defaultSmsSubId) {
                                                                    determinedSubId = defaultSmsSubId;
                                                                    break;
                                                                }
                                                            }
                                                            if (determinedSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || determinedSubId != defaultSmsSubId) {
                                                                Log.w(TAG, "Default SMS Sub ID " + defaultSmsSubId + " not found among active or did not match. Still ambiguous.");
                                                                // Keep determinedSubId as INVALID if truly ambiguous after checking default
                                                                determinedSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
                                                            }
                                                        } else {
                                                            Log.w(TAG, "Fallback: Default SMS Sub ID is invalid.");
                                                            determinedSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
                                                        }
                                                    } else {
                                                        Log.w(TAG, "Fallback: Default SMS Sub ID not available before Android N for multi-SIM ambiguity.");
                                                        determinedSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
                                                    }
                                                }
                                            } else {
                                                Log.w(TAG, "Fallback: No active subscriptions found.");
                                                determinedSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
                                            }
                                        } else {
                                            Log.w(TAG, "Fallback: SubscriptionManager not available or READ_PHONE_STATE permission missing.");
                                            determinedSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
                                        }
                                    }
                                }
                                // --- End of Sub ID Determination Logic ---

                                String recipientPhoneNumber = "N/A";
                                if (determinedSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                                    if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                                        SubscriptionManager sm = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                                        if (sm != null) {
                                            SubscriptionInfo subInfoForNumber = null;
                                            List<SubscriptionInfo> activeSubscriptions = sm.getActiveSubscriptionInfoList();
                                            if (activeSubscriptions != null) {
                                                for (SubscriptionInfo info : activeSubscriptions) {
                                                    if (info.getSubscriptionId() == determinedSubId) {
                                                        subInfoForNumber = info;
                                                        break;
                                                    }
                                                }
                                            }
                                            if (subInfoForNumber != null) {
                                                CharSequence numberCs = subInfoForNumber.getNumber();
                                                if (numberCs != null && numberCs.length() > 0) {
                                                    recipientPhoneNumber = numberCs.toString();
                                                    Log.i(TAG, "Phone number for Sub ID " + determinedSubId + " (from SubscriptionInfo): " + recipientPhoneNumber);
                                                } else {
                                                    Log.w(TAG, "Phone number for Sub ID " + determinedSubId + " is null/empty from SubscriptionInfo. Trying Prefs.");
                                                    SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                                                    recipientPhoneNumber = prefs.getString(KEY_SIM_PREFIX + determinedSubId, "N/A");
                                                    if (!"N/A".equals(recipientPhoneNumber)) {
                                                        Log.i(TAG, "Phone number for Sub ID " + determinedSubId + " (from SharedPreferences): " + recipientPhoneNumber);
                                                    } else {
                                                        Log.w(TAG, "Phone number for Sub ID " + determinedSubId + " also not found in SharedPreferences.");
                                                    }
                                                }
                                            } else {
                                                Log.w(TAG, "Could not find active SubscriptionInfo for determined Sub ID: " + determinedSubId);
                                            }
                                        }
                                    } else {
                                        Log.w(TAG, "READ_PHONE_STATE permission not granted, cannot get phone number for Sub ID " + determinedSubId);
                                    }
                                } else if (determinedSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                                    Log.w(TAG, "Cannot get phone number because determined Sub ID is invalid.");
                                }

                                Log.d(TAG, "SMS Details: From: " + senderNum + ", Message: " + messageBody +
                                        ", Received on Sub ID: " + determinedSubId + ", Recipient SIM Phone: " + recipientPhoneNumber);

                                if (!"N/A".equals(recipientPhoneNumber) && !recipientPhoneNumber.isEmpty() && determinedSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                                    Otp otp = extractOtpAndPurpose(messageBody);
                                    if (otp != null && otp.getOtp() != null) {
                                        otp.setMobile(recipientPhoneNumber);
                                        otp.setReceivedOnSubId(determinedSubId);
                                        otp.setSender(senderNum);
                                        otp.setSmsBody(messageBody);
                                        otp.setTimestamp(System.currentTimeMillis());

                                        // IMPORTANT: If sendDataToServer makes a network call,
                                        // it MUST be handled appropriately for background execution.
                                        // A simple Thread like this is okay for quick operations,
                                        // but for reliable network calls when the app might be closed,
                                        // WorkManager is strongly recommended.
                                        sendDataToServer(context.getApplicationContext(), otp); // Pass application context if possible
                                    } else {
                                        Log.d(TAG, "OTP not extracted or invalid, not sending to server.");
                                        // Consider showing a Toast on the main thread if needed for debugging
                                        // Handler mainHandler = new Handler(context.getMainLooper());
                                        // mainHandler.post(() -> Toast.makeText(context, "Could not extract OTP.", Toast.LENGTH_SHORT).show());
                                    }
                                } else {
                                    Log.w(TAG, "Recipient phone number is N/A or Sub ID is invalid. Not sending data.");
                                }
                            } // End PDU loop
                        } // End pdus null check
                    } // End bundle null check
                } catch (Exception e) { // Catch any unexpected exceptions
                    Log.e(TAG, "Error processing SMS in background thread", e);
                } finally {
                    if (pendingResult != null) {
                        pendingResult.finish(); // CRITICAL: Always call finish()
                        Log.d(TAG, "PendingResult finished.");
                    }
                }
            }).start(); // Start the thread
        }
    }

    private Otp extractOtpAndPurpose(String messageBody){

        Otp otp = new Otp();
        Log.d(TAG, "Extracting OTP from message: " + messageBody);
        if (messageBody.toLowerCase().contains("ssmms") || messageBody.toLowerCase().contains("tsmdcl")) {
            if (messageBody.toLowerCase().contains("login")) {
                otp.setPurpose("l");
            } else if (messageBody.toLowerCase().contains("registration") || messageBody.toLowerCase().contains("register")) {
                otp.setPurpose("r");
            }else{
                otp.setPurpose("o");
            }
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\\b(\\d{4,8})\\b");
            java.util.regex.Matcher matcher = pattern.matcher(messageBody);

            if (matcher.find()) {
                otp.setOtp(matcher.group(1));
            } else {
                throw new RuntimeException("Could not find OTP in message");
            }
        } else {
            Log.d(TAG, "Message does not seem to be related to the target service.");
        }
        return otp;

    }
    private void sendDataToServer(Context context, Otp otp) {
        // IMPORTANT: Replace this with your actual networking code (Volley, Retrofit, OkHttp)
        Log.d(TAG, "Attempting to send data to server...");
        Log.d(TAG, "Server URL: " + AppPreferences.getCurrentServerUrl(context));
        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(AppPreferences.getCurrentServerUrl(context))
                .addConverterFactory(GsonConverterFactory.create())
                .build();

        ApiService apiService = retrofit.create(ApiService.class);

        // Ensure OtpRequest and ApiResponse are correctly defined data classes
        Call<ApiResponse> call = apiService.submitOtp(otp);
        call.enqueue(new Callback<ApiResponse>() {
            @Override
            public void onResponse(Call<ApiResponse> call, Response<ApiResponse> response) {
                if (response.isSuccessful() && response.body() != null && response.body().isSuccess()) {
                    Log.d(TAG, "OTP sent successfully to server.");
                } else {
                    String errorBodyString = "";
                    if (response.errorBody() != null) {
                        try {
                            errorBodyString = response.errorBody().string();
                        } catch (IOException e) {
                            Log.e(TAG, "Error reading error body", e);
                        }
                    }
                    Log.e(TAG, "Failed to send OTP to server. Code: " + response.code() +
                            " Message: " + response.message() + " ErrorBody: " + errorBodyString +
                            " For OTP: " + otp.getOtp() + ", Phone: " + otp.getMobile());
                }
            }

            @Override
            public void onFailure(Call<ApiResponse> call, Throwable t) {
            }
        });
    }

}

