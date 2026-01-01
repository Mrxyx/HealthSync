package com.healthsync.data.model

import java.time.Duration
import java.time.Instant

/**
 * Represents an exercise activity read from Samsung Health
 */
data class ExerciseData(
    val id: String,
    val type: ExerciseType,
    val name: String,
    val startTime: Instant,
    val endTime: Instant,
    val duration: Duration,
    val distance: Float? = null,
    val calories: Float? = null,
    val avgHeartRate: Int? = null,
    val maxHeartRate: Int? = null,
    val trackPoints: List<TrackPoint> = emptyList(),
    val syncStatus: SyncStatus = SyncStatus.PENDING,
    val stravaActivityId: Long? = null,
    val errorMessage: String? = null
)

/**
 * Represents a single GPS/sensor data point during an exercise
 */
data class TrackPoint(
    val time: Instant,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val elevation: Float? = null,
    val heartRate: Int? = null,
    val cadence: Int? = null,
    val speed: Float? = null,
    val power: Int? = null
)

/**
 * Supported exercise types that can be synced to Strava
 */
enum class ExerciseType(val samsungCode: Int, val stravaType: String, val displayName: String) {
    RUNNING(1001, "run", "跑步"),
    WALKING(1002, "walk", "步行"),
    CYCLING(11007, "ride", "骑行"),
    MOUNTAIN_BIKING(11008, "ride", "山地骑行"),
    INDOOR_CYCLING(11009, "ride", "室内骑行"),
    HIKING(13001, "hike", "徒步"),
    SWIMMING(14001, "swim", "游泳"),
    POOL_SWIMMING(14002, "swim", "泳池游泳"),
    OPEN_WATER_SWIMMING(14003, "swim", "开放水域游泳"),
    ELLIPTICAL(15002, "elliptical", "椭圆机"),
    ROWING(15004, "rowing", "划船机"),
    STAIR_CLIMBING(15005, "stairstepper", "爬楼梯"),
    TREADMILL(15006, "run", "跑步机"),
    STRENGTH_TRAINING(10001, "weighttraining", "力量训练"),
    YOGA(10004, "yoga", "瑜伽"),
    PILATES(10005, "workout", "普拉提"),
    CROSS_COUNTRY_SKIING(17001, "nordicski", "越野滑雪"),
    DOWNHILL_SKIING(17002, "alpineski", "高山滑雪"),
    SNOWBOARDING(17003, "snowboard", "单板滑雪"),
    KAYAKING(18001, "kayaking", "皮划艇"),
    STAND_UP_PADDLING(18002, "standuppaddling", "桨板"),
    OTHER(0, "workout", "其他运动");

    companion object {
        fun fromSamsungCode(code: Int): ExerciseType {
            return entries.find { it.samsungCode == code } ?: OTHER
        }
    }
}

/**
 * Sync status for an exercise
 */
enum class SyncStatus {
    PENDING,    // Waiting to be synced
    SYNCING,    // Currently being uploaded
    SYNCED,     // Successfully synced to Strava
    ERROR       // Failed to sync
}
