package com.healthsync.di

import android.content.Context
import androidx.room.Room
import com.healthsync.BuildConfig
import com.healthsync.data.local.HealthRecordDao
import com.healthsync.data.local.HealthRecordDatabase
import com.healthsync.data.local.HealthSyncDatabase
import com.healthsync.data.local.SyncedExerciseDao
import com.healthsync.strava.api.StravaApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    private const val STRAVA_BASE_URL = "https://www.strava.com/"

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BODY
            } else {
                HttpLoggingInterceptor.Level.BASIC
            }
        }

        return OkHttpClient.Builder()
            .addInterceptor(loggingInterceptor)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient): Retrofit {
        return Retrofit.Builder()
            .baseUrl(STRAVA_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    @Provides
    @Singleton
    fun provideStravaApi(retrofit: Retrofit): StravaApi {
        return retrofit.create(StravaApi::class.java)
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): HealthSyncDatabase {
        return Room.databaseBuilder(
            context,
            HealthSyncDatabase::class.java,
            "healthsync_database"
        ).build()
    }

    @Provides
    @Singleton
    fun provideSyncedExerciseDao(database: HealthSyncDatabase): SyncedExerciseDao {
        return database.syncedExerciseDao()
    }

    @Provides
    @Singleton
    fun provideHealthRecordDatabase(@ApplicationContext context: Context): HealthRecordDatabase {
        return Room.databaseBuilder(
            context,
            HealthRecordDatabase::class.java,
            HealthRecordDatabase.FILE_NAME
        ).build()
    }

    @Provides
    @Singleton
    fun provideHealthRecordDao(database: HealthRecordDatabase): HealthRecordDao {
        return database.healthRecordDao()
    }
}
