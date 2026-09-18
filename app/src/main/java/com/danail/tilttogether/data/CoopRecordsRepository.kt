package com.danail.tilttogether.data

import com.danail.tilttogether.coop.COOP_LEVELS
import com.danail.tilttogether.coop.CoopRecord
import com.danail.tilttogether.coop.CoopResult
import com.danail.tilttogether.coop.updateCoopRecord

import android.content.Context

/** Local co-op records are independent of solo progress and of the current partner. */
class CoopRecordsRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("coop_records_v1", Context.MODE_PRIVATE)
    fun load(index: Int): CoopRecord? {
        if (index !in COOP_LEVELS.indices || !preferences.contains("${index}_score")) return null
        return CoopRecord(preferences.getInt("${index}_score", 0), preferences.getInt("${index}_stars", 1),
            preferences.getInt("${index}_time", 0), preferences.getInt("${index}_hits", 0))
    }
    fun save(index: Int, result: CoopResult) {
        if (index !in COOP_LEVELS.indices) return
        val record = updateCoopRecord(load(index), result)
        preferences.edit().putInt("${index}_score", record.bestScore)
            .putInt("${index}_stars", record.bestStars).putInt("${index}_time", record.fastestSeconds)
            .putInt("${index}_hits", record.fewestHits).apply()
    }
}
