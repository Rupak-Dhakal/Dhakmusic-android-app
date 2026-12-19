package com.offlinetunes.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistEntity::class, TrackEntity::class, DownloadJobEntity::class,
        LocalTrackEntity::class, LocalSourceEntity::class, DeletedTrackEntity::class,
        UserPlaylistEntity::class, UserPlaylistItemEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun trackDao(): TrackDao
    abstract fun downloadJobDao(): DownloadJobDao
    abstract fun deletedTrackDao(): DeletedTrackDao
    abstract fun localDao(): LocalDao
    abstract fun userPlaylistDao(): UserPlaylistDao
}

/** v1 -> v2: adds local files, folders and user playlists. Existing data is untouched. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_tracks` (`uri` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT, `durationMs` INTEGER NOT NULL, `artUri` TEXT, `sourceUri` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`uri`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `local_sources` (`treeUri` TEXT NOT NULL, `name` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`treeUri`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `user_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `user_playlist_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `trackKey` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT, `durationMs` INTEGER NOT NULL, `artworkUrl` TEXT, `uri` TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_playlist_items_playlistId` ON `user_playlist_items` (`playlistId`)")
    }
}

/** v2 -> v3: remembers deleted songs so syncs don't resurrect them. Existing data is untouched. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `deleted_tracks` (`trackId` TEXT NOT NULL, `playlistId` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`trackId`, `playlistId`))")
    }
}
