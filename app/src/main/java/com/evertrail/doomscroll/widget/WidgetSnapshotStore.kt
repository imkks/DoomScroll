package com.evertrail.doomscroll.widget

import android.content.Context
import com.evertrail.doomscroll.core.config.BlockingDefaults
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class WidgetSnapshot(
    val statsDate: String = "",
    val todayCount: Int = 0,
    val todayWatchMinutes: Int = 0,
    val isBlockEnabled: Boolean = false,
    val allowedLimit: Int = BlockingDefaults.DEFAULT_ALLOWED_REELS,
    val updatedAtMs: Long = 0L
)

@Singleton
class WidgetSnapshotStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(snapshot: WidgetSnapshot) {
        prefs.edit()
            .putString(KEY_DATE, snapshot.statsDate)
            .putInt(KEY_COUNT, snapshot.todayCount)
            .putInt(KEY_WATCH_MIN, snapshot.todayWatchMinutes)
            .putBoolean(KEY_BLOCK_ENABLED, snapshot.isBlockEnabled)
            .putInt(KEY_ALLOWED_LIMIT, snapshot.allowedLimit)
            .putLong(KEY_UPDATED_AT, snapshot.updatedAtMs)
            .apply()
    }

    fun read(): WidgetSnapshot = WidgetSnapshot(
        statsDate = prefs.getString(KEY_DATE, "").orEmpty(),
        todayCount = prefs.getInt(KEY_COUNT, 0),
        todayWatchMinutes = prefs.getInt(KEY_WATCH_MIN, 0),
        isBlockEnabled = prefs.getBoolean(KEY_BLOCK_ENABLED, false),
        allowedLimit = prefs.getInt(KEY_ALLOWED_LIMIT, BlockingDefaults.DEFAULT_ALLOWED_REELS),
        updatedAtMs = prefs.getLong(KEY_UPDATED_AT, 0L)
    )

    companion object {
        private const val PREFS_NAME = "doomscroll_widget_snapshot"
        private const val KEY_DATE = "stats_date"
        private const val KEY_COUNT = "today_count"
        private const val KEY_WATCH_MIN = "today_watch_min"
        private const val KEY_BLOCK_ENABLED = "is_block_enabled"
        private const val KEY_ALLOWED_LIMIT = "allowed_limit"
        private const val KEY_UPDATED_AT = "updated_at_ms"
    }
}
