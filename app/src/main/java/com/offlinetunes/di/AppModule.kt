package com.offlinetunes.di

import android.content.Context
import androidx.room.Room
import com.offlinetunes.data.db.AppDatabase
import com.offlinetunes.data.db.MIGRATION_1_2
import com.offlinetunes.data.db.MIGRATION_2_3
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun db(@ApplicationContext ctx: Context): AppDatabase =
        Room.databaseBuilder(ctx, AppDatabase::class.java, "offlinetunes.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()

    @Provides fun playlistDao(db: AppDatabase) = db.playlistDao()
    @Provides fun trackDao(db: AppDatabase) = db.trackDao()
    @Provides fun jobDao(db: AppDatabase) = db.downloadJobDao()
    @Provides fun deletedTrackDao(db: AppDatabase) = db.deletedTrackDao()
    @Provides fun localDao(db: AppDatabase) = db.localDao()
    @Provides fun userPlaylistDao(db: AppDatabase) = db.userPlaylistDao()
}
