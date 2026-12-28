package com.healthsync.strava

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.healthsync.BuildConfig
import com.healthsync.strava.api.AthleteResponse
import com.healthsync.strava.api.StravaApi
import com.healthsync.strava.api.TokenResponse
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

private val Context.stravaDataStore: DataStore<Preferences> by preferencesDataStore(name = "strava_auth")

/**
 * Manages Strava OAuth2 authentication flow
 */
@Singleton
class StravaAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val stravaApi: StravaApi
) {
    private val tag = "StravaAuthManager"

    private object PreferencesKeys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val EXPIRES_AT = longPreferencesKey("expires_at")
        val ATHLETE_ID = longPreferencesKey("athlete_id")
        val ATHLETE_NAME = stringPreferencesKey("athlete_name")
        val ATHLETE_PROFILE = stringPreferencesKey("athlete_profile")
    }

    /**
     * Check if user is authenticated
     */
    val isAuthenticated: Flow<Boolean> = context.stravaDataStore.data.map { prefs ->
        val accessToken = prefs[PreferencesKeys.ACCESS_TOKEN]
        val expiresAt = prefs[PreferencesKeys.EXPIRES_AT] ?: 0L
        val now = Instant.now().epochSecond

        accessToken != null && expiresAt - 300 > now
    }

    /**
     * Get current athlete info
     */
    val currentAthlete: Flow<AthleteInfo?> = context.stravaDataStore.data.map { prefs ->
        val id = prefs[PreferencesKeys.ATHLETE_ID] ?: return@map null
        AthleteInfo(
            id = id,
            name = prefs[PreferencesKeys.ATHLETE_NAME] ?: "",
            profileUrl = prefs[PreferencesKeys.ATHLETE_PROFILE]
        )
    }

    /**
     * Build the OAuth authorization intent
     */
    fun buildAuthIntent(): Intent {
        val authUrl = Uri.parse("https://www.strava.com/oauth/mobile/authorize")
            .buildUpon()
            .appendQueryParameter("client_id", BuildConfig.STRAVA_CLIENT_ID)
            .appendQueryParameter("redirect_uri", BuildConfig.STRAVA_REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("approval_prompt", "auto")
            .appendQueryParameter("scope", "activity:write,activity:read")
            .build()

        return Intent(Intent.ACTION_VIEW, authUrl)
    }

    /**
     * Handle OAuth callback and exchange code for tokens
     */
    suspend fun handleAuthCallback(callbackUri: Uri): Result<TokenResponse> {
        return try {
            val code = callbackUri.getQueryParameter("code")
            val error = callbackUri.getQueryParameter("error")

            if (error != null) {
                Log.e(tag, "OAuth error: $error")
                return Result.failure(StravaAuthException("Authorization denied: $error"))
            }

            if (code == null) {
                Log.e(tag, "No authorization code in callback")
                return Result.failure(StravaAuthException("No authorization code received"))
            }

            Log.i(tag, "Exchanging authorization code for tokens")
            val tokenResponse = stravaApi.exchangeToken(
                clientId = BuildConfig.STRAVA_CLIENT_ID,
                clientSecret = BuildConfig.STRAVA_CLIENT_SECRET,
                code = code
            )

            saveTokens(tokenResponse)
            Log.i(tag, "Successfully authenticated with Strava")
            Result.success(tokenResponse)
        } catch (e: Exception) {
            Log.e(tag, "Failed to exchange token", e)
            Result.failure(StravaAuthException("Token exchange failed: ${e.message}", e))
        }
    }

    /**
     * Get a valid access token, refreshing if necessary
     */
    suspend fun getValidAccessToken(): Result<String> {
        val prefs = context.stravaDataStore.data.first()
        val accessToken = prefs[PreferencesKeys.ACCESS_TOKEN]
            ?: return Result.failure(StravaAuthException("Not authenticated"))
        val refreshToken = prefs[PreferencesKeys.REFRESH_TOKEN]
            ?: return Result.failure(StravaAuthException("No refresh token"))
        val expiresAt = prefs[PreferencesKeys.EXPIRES_AT] ?: 0L

        // Check if token is expired (with 5 minute buffer)
        val now = Instant.now().epochSecond
        if (expiresAt - 300 > now) {
            return Result.success(accessToken)
        }

        // Token is expired, refresh it
        return try {
            Log.i(tag, "Refreshing expired access token")
            val tokenResponse = stravaApi.refreshToken(
                clientId = BuildConfig.STRAVA_CLIENT_ID,
                clientSecret = BuildConfig.STRAVA_CLIENT_SECRET,
                refreshToken = refreshToken
            )
            saveTokens(tokenResponse)
            Result.success(tokenResponse.accessToken)
        } catch (e: Exception) {
            Log.e(tag, "Failed to refresh token", e)
            Result.failure(StravaAuthException("Token refresh failed: ${e.message}", e))
        }
    }

    /**
     * Logout and clear stored tokens
     */
    suspend fun logout(): Result<Unit> {
        return try {
            val prefs = context.stravaDataStore.data.first()
            val accessToken = prefs[PreferencesKeys.ACCESS_TOKEN]

            // Disconnect here first, so that a slow network does not hold it up
            context.stravaDataStore.edit { it.clear() }

            // Then revoke the token on Strava's side
            if (accessToken != null) {
                try {
                    stravaApi.deauthorize(accessToken)
                } catch (e: Exception) {
                    Log.w(tag, "Failed to deauthorize on Strava", e)
                }
            }
            Log.i(tag, "Logged out from Strava")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(tag, "Failed to logout", e)
            Result.failure(StravaAuthException("Logout failed: ${e.message}", e))
        }
    }

    /**
     * Save tokens to DataStore
     */
    private suspend fun saveTokens(tokenResponse: TokenResponse) {
        context.stravaDataStore.edit { prefs ->
            prefs[PreferencesKeys.ACCESS_TOKEN] = tokenResponse.accessToken
            prefs[PreferencesKeys.REFRESH_TOKEN] = tokenResponse.refreshToken
            prefs[PreferencesKeys.EXPIRES_AT] = tokenResponse.expiresAt

            tokenResponse.athlete?.let { athlete ->
                prefs[PreferencesKeys.ATHLETE_ID] = athlete.id
                prefs[PreferencesKeys.ATHLETE_NAME] = "${athlete.firstName ?: ""} ${athlete.lastName ?: ""}".trim()
                athlete.profileMediumUrl?.let { prefs[PreferencesKeys.ATHLETE_PROFILE] = it }
            }
        }
    }
}

/**
 * Basic athlete info
 */
data class AthleteInfo(
    val id: Long,
    val name: String,
    val profileUrl: String?
)

/**
 * Custom exception for Strava authentication errors
 */
class StravaAuthException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)
