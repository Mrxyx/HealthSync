package com.healthsync.converter

import com.healthsync.data.model.ExerciseData
import com.healthsync.data.model.TrackPoint
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates TCX (Training Center Database) XML files from exercise data
 * TCX format is better for exercises with heart rate and power data
 */
@Singleton
class TcxGenerator @Inject constructor() {

    private val isoFormatter = DateTimeFormatter.ISO_INSTANT

    /**
     * Generate TCX XML content from exercise data
     */
    fun generate(exercise: ExerciseData): String {
        val trackpoints = if (exercise.trackPoints.isNotEmpty()) {
            exercise.trackPoints
        } else {
            listOf(
                TrackPoint(time = exercise.startTime),
                TrackPoint(time = exercise.endTime)
            )
        }

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<TrainingCenterDatabase
                |    xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
                |    xmlns:ns3="http://www.garmin.com/xmlschemas/ActivityExtension/v2"
                |    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                |    xsi:schemaLocation="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2 http://www.garmin.com/xmlschemas/TrainingCenterDatabasev2.xsd">""".trimMargin())
            
            appendLine("  <Activities>")
            appendLine("    <Activity Sport=\"${mapToTcxSport(exercise.type.stravaType)}\">")
            appendLine("      <Id>${formatTime(exercise.startTime)}</Id>")
            
            // Single lap for simplicity
            appendLine("      <Lap StartTime=\"${formatTime(exercise.startTime)}\">")
            appendLine("        <TotalTimeSeconds>${exercise.duration.seconds}</TotalTimeSeconds>")
            
            exercise.distance?.let {
                appendLine("        <DistanceMeters>$it</DistanceMeters>")
            }
            
            exercise.calories?.let {
                appendLine("        <Calories>${it.toInt()}</Calories>")
            }
            
            exercise.avgHeartRate?.let {
                appendLine("        <AverageHeartRateBpm><Value>$it</Value></AverageHeartRateBpm>")
            }
            
            exercise.maxHeartRate?.let {
                appendLine("        <MaximumHeartRateBpm><Value>$it</Value></MaximumHeartRateBpm>")
            }
            
            appendLine("        <Intensity>Active</Intensity>")
            appendLine("        <TriggerMethod>Manual</TriggerMethod>")
            
            // Track with trackpoints
            appendLine("        <Track>")
            for (point in trackpoints) {
                appendLine(generateTrackpoint(point))
            }
            appendLine("        </Track>")
            
            appendLine("      </Lap>")
            
            // Creator info
            appendLine("      <Creator xsi:type=\"Device_t\">")
            appendLine("        <Name>HealthSync with barometer</Name>")
            appendLine("      </Creator>")
            
            appendLine("    </Activity>")
            appendLine("  </Activities>")
            appendLine("</TrainingCenterDatabase>")
        }
    }

    /**
     * Generate a single trackpoint element
     */
    private fun generateTrackpoint(point: TrackPoint): String {
        return buildString {
            appendLine("          <Trackpoint>")
            appendLine("            <Time>${formatTime(point.time)}</Time>")
            
            // Position
            val hasLocation = point.latitude != null && point.longitude != null
            if (hasLocation) {
                appendLine("            <Position>")
                appendLine("              <LatitudeDegrees>${point.latitude}</LatitudeDegrees>")
                appendLine("              <LongitudeDegrees>${point.longitude}</LongitudeDegrees>")
                appendLine("            </Position>")
            }
            
            // Altitude
            point.elevation?.let {
                appendLine("            <AltitudeMeters>$it</AltitudeMeters>")
            }
            
            // Heart rate
            point.heartRate?.let {
                appendLine("            <HeartRateBpm><Value>$it</Value></HeartRateBpm>")
            }
            
            // Cadence
            point.cadence?.let {
                appendLine("            <Cadence>$it</Cadence>")
            }
            
            // Extensions for power and run cadence
            if (point.power != null || point.speed != null) {
                appendLine("            <Extensions>")
                appendLine("              <ns3:TPX>")
                point.speed?.let {
                    appendLine("                <ns3:Speed>$it</ns3:Speed>")
                }
                point.power?.let {
                    appendLine("                <ns3:Watts>$it</ns3:Watts>")
                }
                appendLine("              </ns3:TPX>")
                appendLine("            </Extensions>")
            }
            
            append("          </Trackpoint>")
        }
    }

    /**
     * Map Strava activity type to TCX Sport type
     */
    private fun mapToTcxSport(stravaType: String): String {
        return when (stravaType) {
            "run" -> "Running"
            "ride" -> "Biking"
            "swim" -> "Swimming"
            "hike", "walk" -> "Running" // TCX only supports Running, Biking, Other
            else -> "Other"
        }
    }

    /**
     * Format Instant to ISO 8601 string
     */
    private fun formatTime(instant: java.time.Instant): String {
        return isoFormatter.format(instant)
    }
}
