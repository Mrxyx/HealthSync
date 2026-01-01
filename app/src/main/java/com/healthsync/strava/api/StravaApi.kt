package com.healthsync.strava.api

import com.google.gson.annotations.SerializedName
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.*

/**
 * Strava API interface for authentication and activity uploads
 */
interface StravaApi {

    /**
     * Exchange authorization code for access token
     */
    @POST("oauth/token")
    @FormUrlEncoded
    suspend fun exchangeToken(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("code") code: String,
        @Field("grant_type") grantType: String = "authorization_code"
    ): TokenResponse

    /**
     * Refresh access token using refresh token
     */
    @POST("oauth/token")
    @FormUrlEncoded
    suspend fun refreshToken(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("refresh_token") refreshToken: String,
        @Field("grant_type") grantType: String = "refresh_token"
    ): TokenResponse

    /**
     * Revoke access token
     */
    @POST("oauth/deauthorize")
    @FormUrlEncoded
    suspend fun deauthorize(
        @Field("access_token") accessToken: String
    ): DeauthorizeResponse

    /**
     * Upload an activity file (GPX, TCX, or FIT)
     */
    @Multipart
    @POST("api/v3/uploads")
    suspend fun uploadActivity(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part,
        @Part("data_type") dataType: RequestBody,
        @Part("activity_type") activityType: RequestBody? = null,
        @Part("name") name: RequestBody? = null,
        @Part("description") description: RequestBody? = null,
        @Part("external_id") externalId: RequestBody? = null,
        @Part("trainer") trainer: RequestBody? = null,
        @Part("commute") commute: RequestBody? = null
    ): UploadResponse

    /**
     * Check upload status
     */
    @GET("api/v3/uploads/{uploadId}")
    suspend fun getUploadStatus(
        @Header("Authorization") authorization: String,
        @Path("uploadId") uploadId: Long
    ): UploadStatusResponse

    /**
     * Get authenticated athlete info
     */
    @GET("api/v3/athlete")
    suspend fun getAthlete(
        @Header("Authorization") authorization: String
    ): AthleteResponse
}

/**
 * Token response from OAuth endpoints
 */
data class TokenResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("expires_at") val expiresAt: Long,
    @SerializedName("expires_in") val expiresIn: Int,
    @SerializedName("token_type") val tokenType: String,
    @SerializedName("athlete") val athlete: AthleteResponse?
)

/**
 * Deauthorize response
 */
data class DeauthorizeResponse(
    @SerializedName("access_token") val accessToken: String
)

/**
 * Upload response
 */
data class UploadResponse(
    @SerializedName("id") val id: Long,
    @SerializedName("id_str") val idStr: String,
    @SerializedName("external_id") val externalId: String?,
    @SerializedName("error") val error: String?,
    @SerializedName("status") val status: String,
    @SerializedName("activity_id") val activityId: Long?
)

/**
 * Upload status response
 */
data class UploadStatusResponse(
    @SerializedName("id") val id: Long,
    @SerializedName("id_str") val idStr: String,
    @SerializedName("external_id") val externalId: String?,
    @SerializedName("error") val error: String?,
    @SerializedName("status") val status: String,
    @SerializedName("activity_id") val activityId: Long?
)

/**
 * Athlete info response
 */
data class AthleteResponse(
    @SerializedName("id") val id: Long,
    @SerializedName("username") val username: String?,
    @SerializedName("firstname") val firstName: String?,
    @SerializedName("lastname") val lastName: String?,
    @SerializedName("profile") val profileUrl: String?,
    @SerializedName("profile_medium") val profileMediumUrl: String?
)
