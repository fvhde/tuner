package com.perso.tuner.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/** A provider folder ("category" in Xtream, `group-title` in M3U). The key survives a playlist update. */
@Entity(tableName = "category")
data class Category(
    @PrimaryKey val key: String,
    val kind: String,
    val name: String,
    val sort: Int,
    val hidden: Boolean = false,
)

/**
 * A live channel. `key` is stable across playlist updates ("x:<stream id>" or "m:<url hash>"),
 * so favourites and the last watched channel keep pointing at the same channel.
 */
@Entity(tableName = "channel", indices = [Index("categoryKey")])
data class Channel(
    @PrimaryKey val key: String,
    val num: Int,
    val name: String,
    val logo: String?,
    val epgId: String?,
    val categoryKey: String,
    val streamId: Int?,
    val url: String?,
    val sort: Int,
    val archive: Boolean = false,
)

@Entity(tableName = "programme", indices = [Index(value = ["channelKey", "start"])])
data class Programme(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelKey: String,
    val start: Long,
    val end: Long,
    val title: String,
    val desc: String?,
)

/**
 * When the guide of a channel was last fetched (0 = never): "short" is now/next, "deep" the full schedule.
 * With this the app knows after a restart which stored guides are still good, and which channels
 * simply have none, instead of asking the provider again for everything on screen.
 */
@Entity(tableName = "epg_state")
data class EpgState(
    @PrimaryKey val channelKey: String,
    val shortAt: Long,
    val deepAt: Long,
)

/** A folder made by the user. Items are keyed "c:<channel key>" (later "m:…" / "s:…" for movies and series). */
@Entity(tableName = "folder")
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sort: Int,
)

@Entity(tableName = "folder_item", primaryKeys = ["folderId", "itemKey"])
data class FolderItem(
    val folderId: Long,
    val itemKey: String,
    val sort: Long,
)

/** A film from the provider's video-on-demand catalogue. Details (plot, cast…) are fetched when it is opened. */
@Entity(tableName = "movie", indices = [Index("categoryKey"), Index("added")])
data class Movie(
    @PrimaryKey val id: Int,
    val name: String,
    val poster: String?,
    val categoryKey: String,
    val rating: Float?,
    val year: String?,
    val ext: String,
    val added: Long,
    val sort: Int,
)

@Entity(tableName = "series", indices = [Index("categoryKey"), Index("added")])
data class Series(
    @PrimaryKey val id: Int,
    val name: String,
    val poster: String?,
    val categoryKey: String,
    val rating: Float?,
    val year: String?,
    val plot: String?,
    val genre: String?,
    val added: Long,
    val sort: Int,
)

/**
 * Where the user stopped in a movie ("m:<id>") or an episode ("e:<episode id>").
 * Carries enough to draw a "Continue watching" card without asking the provider again.
 */
@Entity(tableName = "progress", indices = [Index("updatedAt")])
data class Progress(
    @PrimaryKey val key: String,
    val kind: String,
    val position: Long,
    val duration: Long,
    val updatedAt: Long,
    val title: String,
    val subtitle: String,
    val poster: String?,
    val parentId: Int,
    val season: Int = 0,
    val episode: Int = 0,
    val ext: String = "",
) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val finished: Boolean get() = duration > 0 && position >= duration * 0.94
}

/** What a poster grid needs, for movies and series alike. */
data class PosterItem(val id: Int, val name: String, val poster: String?, val rating: Float?, val year: String?)

data class KeyCount(val key: String, val n: Int)

@Dao
interface TunerDao {
    @Query("SELECT id, name, poster, rating, year FROM movie WHERE categoryKey = :cat ORDER BY sort")
    suspend fun moviesIn(cat: String): List<PosterItem>

    @Query("SELECT id, name, poster, rating, year FROM movie ORDER BY added DESC, sort LIMIT :limit")
    suspend fun recentMovies(limit: Int): List<PosterItem>

    @Query("SELECT id, name, poster, rating, year FROM movie WHERE id IN (:ids)")
    suspend fun moviesById(ids: List<Int>): List<PosterItem>

    @Query("SELECT id, name, poster, rating, year FROM movie WHERE name LIKE :q ORDER BY name LIMIT :limit")
    suspend fun searchMovies(q: String, limit: Int): List<PosterItem>

    @Query("SELECT * FROM movie WHERE id = :id")
    suspend fun movie(id: Int): Movie?

    @Query("SELECT categoryKey AS `key`, COUNT(*) AS n FROM movie GROUP BY categoryKey")
    suspend fun movieCounts(): List<KeyCount>

    /** Blocking on purpose: called from inside the streaming download, one short write per batch. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMovies(list: List<Movie>)

    @Query("DELETE FROM movie")
    suspend fun deleteMovies()

    @Query("SELECT id FROM movie")
    suspend fun movieIds(): List<Int>

    @Query("DELETE FROM movie WHERE id IN (:ids)")
    suspend fun deleteMoviesById(ids: List<Int>)

    @Query("SELECT id, name, poster, rating, year FROM series WHERE categoryKey = :cat ORDER BY sort")
    suspend fun seriesIn(cat: String): List<PosterItem>

    @Query("SELECT id, name, poster, rating, year FROM series ORDER BY added DESC, sort LIMIT :limit")
    suspend fun recentSeries(limit: Int): List<PosterItem>

    @Query("SELECT id, name, poster, rating, year FROM series WHERE id IN (:ids)")
    suspend fun seriesById(ids: List<Int>): List<PosterItem>

    @Query("SELECT id, name, poster, rating, year FROM series WHERE name LIKE :q ORDER BY name LIMIT :limit")
    suspend fun searchSeries(q: String, limit: Int): List<PosterItem>

    @Query("SELECT * FROM series WHERE id = :id")
    suspend fun series(id: Int): Series?

    @Query("SELECT categoryKey AS `key`, COUNT(*) AS n FROM series GROUP BY categoryKey")
    suspend fun seriesCounts(): List<KeyCount>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSeries(list: List<Series>)

    @Query("DELETE FROM series")
    suspend fun deleteSeries()

    @Query("SELECT id FROM series")
    suspend fun seriesIds(): List<Int>

    @Query("DELETE FROM series WHERE id IN (:ids)")
    suspend fun deleteSeriesById(ids: List<Int>)

    @Query("SELECT * FROM progress ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun recentProgress(limit: Int): List<Progress>

    @Query("SELECT * FROM progress WHERE `key` = :key")
    suspend fun progress(key: String): Progress?

    @Query("SELECT * FROM progress WHERE kind = 'episode' AND parentId = :seriesId")
    suspend fun episodeProgress(seriesId: Int): List<Progress>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProgress(p: Progress)

    @Query("DELETE FROM progress WHERE `key` = :key")
    suspend fun deleteProgress(key: String)

    @Query("SELECT * FROM category WHERE kind = :kind ORDER BY sort")
    suspend fun categories(kind: String): List<Category>

    @Query("SELECT `key` FROM category WHERE hidden = 1")
    suspend fun hiddenCategoryKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(list: List<Category>)

    @Query("DELETE FROM category WHERE kind = :kind")
    suspend fun deleteCategories(kind: String)

    @Query("UPDATE category SET hidden = :hidden WHERE `key` = :key")
    suspend fun setCategoryHidden(key: String, hidden: Boolean)

    @Query("UPDATE category SET hidden = :hidden WHERE kind = :kind")
    suspend fun setAllCategoriesHidden(kind: String, hidden: Boolean)

    @Query("SELECT * FROM channel ORDER BY sort")
    suspend fun channels(): List<Channel>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(list: List<Channel>)

    @Query("DELETE FROM channel")
    suspend fun deleteChannels()

    @Query("SELECT * FROM programme WHERE channelKey IN (:keys) AND `end` > :from ORDER BY start")
    suspend fun programmes(keys: List<String>, from: Long): List<Programme>

    @Insert
    suspend fun insertProgrammes(list: List<Programme>)

    @Query("DELETE FROM programme WHERE channelKey = :key")
    suspend fun deleteProgrammes(key: String)

    @Query("DELETE FROM programme WHERE `end` < :before")
    suspend fun purgeProgrammes(before: Long)

    @Query("DELETE FROM programme")
    suspend fun deleteAllProgrammes()

    @Query("SELECT * FROM epg_state WHERE channelKey IN (:keys)")
    suspend fun epgStates(keys: List<String>): List<EpgState>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveEpgState(state: EpgState)

    @Query("DELETE FROM epg_state")
    suspend fun deleteEpgStates()

    @Query("SELECT * FROM folder ORDER BY sort, id")
    suspend fun folders(): List<Folder>

    @Insert
    suspend fun insertFolder(folder: Folder): Long

    @Query("DELETE FROM folder WHERE id = :id")
    suspend fun deleteFolder(id: Long)

    @Query("SELECT * FROM folder_item ORDER BY sort")
    suspend fun folderItems(): List<FolderItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolderItem(item: FolderItem)

    @Query("DELETE FROM folder_item WHERE folderId = :folderId AND itemKey = :itemKey")
    suspend fun deleteFolderItem(folderId: Long, itemKey: String)

    @Query("DELETE FROM folder_item WHERE folderId = :folderId")
    suspend fun deleteFolderItems(folderId: Long)
}

@Database(
    entities = [Category::class, Channel::class, Programme::class, Folder::class, FolderItem::class, Movie::class, Series::class, Progress::class, EpgState::class],
    version = 3,
    exportSchema = false,
)
abstract class TunerDb : RoomDatabase() {
    abstract fun dao(): TunerDao

    companion object {
        /** Adds the guide bookkeeping table without touching channels, folders or watch progress. */
        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `epg_state` (`channelKey` TEXT NOT NULL, `shortAt` INTEGER NOT NULL, `deepAt` INTEGER NOT NULL, PRIMARY KEY(`channelKey`))")
            }
        }

        fun open(context: Context): TunerDb =
            Room.databaseBuilder(context, TunerDb::class.java, "tuner.db")
                .addMigrations(MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .build()
    }
}
