package com.apimaker.reader;

// RegistrationResponse.java (adjust based on your server's JSON response)
public class ApiResponse {
    private boolean success;
    private String message;

    // Getters and setters
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
