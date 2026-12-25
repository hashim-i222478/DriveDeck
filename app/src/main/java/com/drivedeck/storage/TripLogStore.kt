package com.drivedeck.storage

import android.content.Context
import com.drivedeck.sources.SavedTripRecord
import java.io.File

/**
 * Persists completed trip summaries in one tiny flat TSV file (zero SQLite/Room overhead).
 * Capped at [MAX_STORED_TRIPS] most recent entries so storage stays a few kilobytes.
 */
class TripLogStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, FILE_NAME)

    @Synchronized
    fun append(record: SavedTripRecord) {
        val existing = readAll().toMutableList()
        existing.add(0, record)
        val trimmed = existing.take(MAX_STORED_TRIPS)
        val content = buildString {
            for (item in trimmed) {
                append(item.startedAtEpochMs).append('\t')
                append(item.endedAtEpochMs).append('\t')
                append(item.distanceKm).append('\t')
                append(item.movingTimeMs).append('\t')
                append(item.averageSpeedKmh).append('\t')
                append(item.maxSpeedKmh).append('\n')
            }
        }
        runCatching { file.writeText(content) }
    }

    @Synchronized
    fun readAll(): List<SavedTripRecord> {
        if (!file.exists()) return emptyList()
        val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
        val records = ArrayList<SavedTripRecord>(lines.size)
        for (line in lines) {
            val parts = line.split('\t')
            if (parts.size < 6) continue
            val started = parts[0].toLongOrNull() ?: continue
            val ended = parts[1].toLongOrNull() ?: continue
            val distKm = parts[2].toDoubleOrNull() ?: continue
            val movingMs = parts[3].toLongOrNull() ?: continue
            val avg = parts[4].toIntOrNull() ?: continue
            val max = parts[5].toIntOrNull() ?: continue
            records.add(
                SavedTripRecord(
                    startedAtEpochMs = started,
                    endedAtEpochMs = ended,
                    distanceKm = distKm,
                    movingTimeMs = movingMs,
                    averageSpeedKmh = avg,
                    maxSpeedKmh = max
                )
            )
        }
        return records
    }

    @Synchronized
    fun clear() {
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "drivedeck_trips.tsv"
        private const val MAX_STORED_TRIPS = 100
    }
}
