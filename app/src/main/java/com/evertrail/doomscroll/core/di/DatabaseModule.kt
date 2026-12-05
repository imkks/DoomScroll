package com.evertrail.doomscroll.core.di

import android.content.Context
import androidx.room.Room
import com.evertrail.doomscroll.core.data.db.AntiScrollDatabase
import com.evertrail.doomscroll.core.data.db.dao.BlockingConfigDao
import com.evertrail.doomscroll.core.data.db.dao.DailySplitDao
import com.evertrail.doomscroll.core.data.db.dao.HourlySplitDao
import com.evertrail.doomscroll.core.data.db.dao.LockScheduleDao
import com.evertrail.doomscroll.core.data.db.dao.ReelsEventDao
import com.evertrail.doomscroll.core.data.db.dao.SealedGuessDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AntiScrollDatabase =
        Room.databaseBuilder(
            context,
            AntiScrollDatabase::class.java,
            AntiScrollDatabase.DATABASE_NAME
        ).build()

    @Provides
    fun provideReelsEventDao(db: AntiScrollDatabase): ReelsEventDao = db.reelsEventDao()

    @Provides
    fun provideDailySplitDao(db: AntiScrollDatabase): DailySplitDao = db.dailySplitDao()

    @Provides
    fun provideHourlySplitDao(db: AntiScrollDatabase): HourlySplitDao = db.hourlySplitDao()

    @Provides
    fun provideBlockingConfigDao(db: AntiScrollDatabase): BlockingConfigDao = db.blockingConfigDao()

    @Provides
    fun provideLockScheduleDao(db: AntiScrollDatabase): LockScheduleDao = db.lockScheduleDao()

    @Provides
    fun provideSealedGuessDao(db: AntiScrollDatabase): SealedGuessDao = db.sealedGuessDao()
}
