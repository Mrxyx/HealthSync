package com.healthsync.strava

import android.util.Log
import com.healthsync.converter.GpxGenerator
import com.healthsync.data.model.ExerciseData
import com.healthsync.strava.api.StravaApi
import com.healthsync.strava.api.UploadStatusResponse
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Service for uploading activities to Strava
 */
@Singleton
class StravaUploadService @Inject constructor(
    private val stravaApi: StravaApi,
    private val stravaAuthManager: StravaAuthManager,
    private val gpxGenerator: GpxGenerator
) {
    private val tag = "StravaUploadService"

    companion object {
        private const val MAX_POLL_ATTEMPTS = 30
        private const val POLL_INTERVAL_MS = 2000L
    }

    /**
     * Upload an exercise to Strava
     * @return The Strava activity ID on success
     */
    suspend fun uploadExercise(exercise: ExerciseData): Result<Long> {
        // Get valid access token
        val tokenResult = stravaAuthManager.getValidAccessToken()
        val accessToken = tokenResult.getOrElse { error ->
            return Result.failure(StravaUploadException("Authentication failed: ${error.message}", error))
        }

        return try {
            // Generate GPX content
            val gpxContent = gpxGenerator.generate(exercise)
            Log.d(tag, "Generated GPX content (${gpxContent.length} chars)")

            // Create multipart file
            val fileRequestBody = gpxContent.toRequestBody("application/gpx+xml".toMediaType())
            val filePart = MultipartBody.Part.createFormData(
                "file",
                "${exercise.id}.gpx",
                fileRequestBody
            )

            // Upload to Strava
            Log.i(tag, "Uploading exercise ${exercise.id} to Strava")
            val uploadResponse = stravaApi.uploadActivity(
                authorization = "Bearer $accessToken",
                file = filePart,
                dataType = "gpx".toRequestBody("text/plain".toMediaType()),
                activityType = exercise.type.stravaType.toRequestBody("text/plain".toMediaType()),
                name = exercise.name.toRequestBody("text/plain".toMediaType()),
                externalId = exercise.id.toRequestBody("text/plain".toMediaType())
            )

            // Check for immediate error
            if (uploadResponse.error != null) {
                Log.e(tag, "Upload error: ${uploadResponse.error}")
                return Result.failure(StravaUploadException(uploadResponse.error))
            }

            // If activity ID is already available, return it
            if (uploadResponse.activityId != null) {
                Log.i(tag, "Upload complete, activity ID: ${uploadResponse.activityId}")
                return Result.success(uploadResponse.activityId)
            }

            // Poll for upload status
            Log.i(tag, "Polling for upload status, upload ID: ${uploadResponse.id}")
            pollUploadStatus(uploadResponse.id, accessToken)
        } catch (e: Exception) {
            Log.e(tag, "Failed to upload exercise", e)
            Result.failure(StravaUploadException("Upload failed: ${e.message}", e))
        }
    }

    /**
     * Poll Strava for upload completion status
     */
    private suspend fun pollUploadStatus(uploadId: Long, accessToken: String): Result<Long> {
        var attempts = 0

        while (attempts < MAX_POLL_ATTEMPTS) {
            delay(POLL_INTERVAL_MS)
            attempts++

            try {
                val status = stravaApi.getUploadStatus(
                    authorization = "Bearer $accessToken",
                    uploadId = uploadId
                )

                Log.d(tag, "Upload status (attempt $attempts): ${status.status}")

                // Check for error
                if (status.error != null) {
                    Log.e(tag, "Upload processing error: ${status.error}")
                    return Result.failure(StravaUploadException(status.error))
                }

                // Check if activity is ready
                if (status.activityId != null) {
                    Log.i(tag, "Upload complete, activity ID: ${status.activityId}")
                    return Result.success(status.activityId)
                }

            } catch (e: Exception) {
                Log.w(tag, "Error polling upload status (attempt $attempts)", e)
                // Continue polling on transient errors
            }
        }

        return Result.failure(StravaUploadException("Upload processing timeout after $MAX_POLL_ATTEMPTS attempts"))
    }
}

/**
 * Custom exception for Strava upload errors
 */
class StravaUploadException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)
