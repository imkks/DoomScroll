package com.evertrail.doomscroll.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.evertrail.doomscroll.core.data.db.dao.BlockingConfigDao
import com.evertrail.doomscroll.core.data.db.dao.DailySplitDao
import com.evertrail.doomscroll.core.data.db.dao.HourlySplitDao
import com.evertrail.doomscroll.core.data.db.dao.LockScheduleDao
import com.evertrail.doomscroll.core.data.db.dao.ReelsEventDao
import com.evertrail.doomscroll.core.data.db.dao.SealedGuessDao
import com.evertrail.doomscroll.core.data.db.entity.DailyReelsAppSplitEntity
import com.evertrail.doomscroll.core.data.db.entity.HourlyReelsSplitEntity
import com.evertrail.doomscroll.core.data.db.entity.LockScheduleEntity
import com.evertrail.doomscroll.core.data.db.entity.ReelsScrollEventEntity
import com.evertrail.doomscroll.core.data.db.entity.SealedGuessEntity
import com.evertrail.doomscroll.core.data.db.entity.UserBlockingConfigEntity

@Database(
    entities = [
        ReelsScrollEventEntity::class,
        DailyReelsAppSplitEntity::class,
        HourlyReelsSplitEntity::class,
        UserBlockingConfigEntity::class,
        LockScheduleEntity::class,
        SealedGuessEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AntiScrollDatabase : RoomDatabase() {
    abstract fun reelsEventDao(): ReelsEventDao
    abstract fun dailySplitDao(): DailySplitDao
    abstract fun hourlySplitDao(): HourlySplitDao
    abstract fun blockingConfigDao(): BlockingConfigDao
    abstract fun lockScheduleDao(): LockScheduleDao
    abstract fun sealedGuessDao(): SealedGuessDao

    companion object {
        const val DATABASE_NAME = "doomscroll.db"
    }
}
