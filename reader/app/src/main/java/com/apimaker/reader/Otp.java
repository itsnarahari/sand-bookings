package com.apimaker.reader;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Otp {

    private String purpose; // Consider making this an Enum or String if purposes are predefined
    private String otp;
    private String mobile; // This will store the 10-digit number
    private String sender;
    private String smsBody;
    private int receivedOnSubId;
    private long timestamp;

    public Otp() {
        // Default constructor
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public String getOtp() {
        return otp;
    }

    public void setOtp(String otp) {
        this.otp = otp;
    }

    public String getMobile() {
        return mobile;
    }

    /**
     * Sets the phone number.
     * The number will be processed to store only the last 10 digits,
     * removing common prefixes like "+91" or "91".
     *
     * @param rawNumber The raw phone number string, which might include prefixes.
     */
    public void setMobile(String rawNumber) {
        if (rawNumber == null || rawNumber.trim().isEmpty()) {
            this.mobile = null; // Or an empty string, depending on how you want to handle invalid input
            return;
        }

        // Regex to capture the last 10 digits of a number,
        // potentially after prefixes like "+91", "91", "0", etc.
        // This regex is more robust for various formats.
        Pattern pattern = Pattern.compile("(\\d{10})$");
        Matcher matcher = pattern.matcher(rawNumber.replaceAll("[^0-9]", "")); // Remove all non-digits first

        if (matcher.find()) {
            this.mobile = matcher.group(1);
        } else {
            // If the number, after stripping non-digits, isn't at least 10 digits long
            // or doesn't fit the expected pattern, store it as is or handle error.
            // For simplicity here, we'll store the cleaned version if it's shorter
            // or the original if cleaning results in empty.
            String cleanedNumber = rawNumber.replaceAll("[^0-9]", "");
            if (!cleanedNumber.isEmpty()) {
                this.mobile = cleanedNumber; // Could be less than 10 digits if input was short
            } else {
                this.mobile = rawNumber; // Fallback to raw if all else fails (e.g. "Unknown")
            }
        }
    }

    public String getSender() {
        return sender;
    }

    /**
     * Sets the sender's phone number.
     * The number will be processed to store only the last 10 digits,
     * removing common prefixes like "+91" or "91".
     *
     * @param rawSender The raw sender number string, which might include prefixes.
     */
    public void setSender(String rawSender) {
        if (rawSender == null || rawSender.trim().isEmpty()) {
            this.sender = null;
            return;
        }
        // Using a simpler approach if we primarily expect "+91" or "91" followed by 10 digits
        // or just 10 digits.
        String tempSender = rawSender.trim();
        if (tempSender.startsWith("+91")) {
            tempSender = tempSender.substring(3);
        } else if (tempSender.startsWith("91") && tempSender.length() == 12) { // "91" followed by 10 digits
            tempSender = tempSender.substring(2);
        }
        // Ensure it's effectively 10 digits after potential stripping
        if (tempSender.matches("\\d{10}")) {
            this.sender = tempSender;
        } else {
            // Fallback: If it's not a clear 10-digit number after stripping common prefixes,
            // you might want to store the original or a cleaned version.
            // For now, let's keep it simple and store what we have after basic prefix removal.
            // Or, you could use the more robust regex from setNumber.
            this.sender = rawSender; // Fallback to original if formatting is uncertain
            // This is to avoid incorrectly stripping parts of international numbers
            // not following the +91 pattern.
        }
    }


    public String getSmsBody() {
        return smsBody;
    }

    public void setSmsBody(String smsBody) {
        this.smsBody = smsBody;
    }

    public int getReceivedOnSubId() {
        return receivedOnSubId;
    }

    public void setReceivedOnSubId(int receivedOnSubId) {
        this.receivedOnSubId = receivedOnSubId;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }
}
