package com.healthsync.converter

import com.healthsync.data.model.ExerciseData
import com.healthsync.data.model.TrackPoint
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates GPX XML files from exercise data for upload to Strava
 */
@Singleton
class GpxGenerator @Inject constructor() {

    private val isoFormatter = DateTimeFormatter.ISO_INSTANT

    /**
     * Generate GPX XML content from exercise data
     */
    fun generate(exercise: ExerciseData): String {
        val trackpoints = if (exercise.trackPoints.isNotEmpty()) {
            exercise.trackPoints
        } else {
            // Create minimal trackpoints for exercises without GPS data
            listOf(
                TrackPoint(time = exercise.startTime),
                TrackPoint(time = exercise.endTime)
            )
        }

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<gpx version="1.1" creator="HealthSync with barometer"
                |     xmlns="http://www.topografix.com/GPX/1/1"
                |     xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1"
                |     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                |     xsi:schemaLocation="http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd">""".trimMargin())
            
            // Metadata
            appendLine("  <metadata>")
            appendLine("    <name>${escapeXml(exercise.name)}</name>")
            appendLine("    <time>${formatTime(exercise.startTime)}</time>")
            appendLine("  </metadata>")
            
            // Track
            appendLine("  <trk>")
            appendLine("    <name>${escapeXml(exercise.name)}</name>")
            appendLine("    <type>${exercise.type.stravaType}</type>")
            appendLine("    <trkseg>")
            
            // Track points
            for (point in trackpoints) {
                appendLine(generateTrackpoint(point))
            }
            
            appendLine("    </trkseg>")
            appendLine("  </trk>")
            appendLine("</gpx>")
        }
    }

    /**
     * Generate a single trackpoint element
     */
    private fun generateTrackpoint(point: TrackPoint): String {
        return buildString {
            val hasLocation = point.latitude != null && point.longitude != null
            
            if (hasLocation) {
                append("      <trkpt lat=\"${point.latitude}\" lon=\"${point.longitude}\">")
            } else {
                // Strava requires lat/lon, use 0,0 as placeholder for indoor exercises
                append("      <trkpt lat=\"0\" lon=\"0\">")
            }
            appendLine()
            
            // Elevation
            point.elevation?.let {
                appendLine("        <ele>$it</ele>")
            }
            
            // Time (required)
            appendLine("        <time>${formatTime(point.time)}</time>")
            
            // Extensions for heart rate, cadence, power
            if (point.heartRate != null || point.cadence != null || point.power != null) {
                appendLine("        <extensions>")
                appendLine("          <gpxtpx:TrackPointExtension>")
                
                point.heartRate?.let {
                    appendLine("            <gpxtpx:hr>$it</gpxtpx:hr>")
                }
                point.cadence?.let {
                    appendLine("            <gpxtpx:cad>$it</gpxtpx:cad>")
                }
                
                appendLine("          </gpxtpx:TrackPointExtension>")
                
                // Power is not part of gpxtpx, add separately
                point.power?.let {
                    appendLine("          <power>$it</power>")
                }
                
                appendLine("        </extensions>")
            }
            
            append("      </trkpt>")
        }
    }

    /**
     * Format Instant to ISO 8601 string
     */
    private fun formatTime(instant: java.time.Instant): String {
        return isoFormatter.format(instant)
    }

    /**
     * Escape special XML characters
     */
    private fun escapeXml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
