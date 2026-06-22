// ApiService.java
package com.apimaker.reader;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.POST;
// No need for @Field or @FormUrlEncoded if sending JSON body

public interface ApiService {


    // Updated to use @Body
    @POST("/one/otp/store") // Your server endpoint
    Call<ApiResponse> submitOtp(@Body Otp otp);
}