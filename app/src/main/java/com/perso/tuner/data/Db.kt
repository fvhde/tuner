package com.perso.tuner.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery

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
    /** How many days back the provider keeps this channel (catch-up); 0 when it doesn't say. */
    @ColumnInfo(defaultValue = "0") val archiveDays: Int = 0,
    /** An M3U playlist's own way to ask for this channel's past ("mode|source", see data/Catchup.kt); null for Xtream and for none. */
    val catchup: String? = null,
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

/**
 * A film from the provider's video-on-demand catalogue. Details (plot, cast…) are fetched when it is opened.
 *
 * The last three columns are worked out from the name when the film is stored (see [catalogueKeys]), so
 * that a folder of thousands is sorted, filtered and grouped by the database, not while browsing:
 * [sortTitle] is the title without tags, case or accents ("" until it has been worked out, for a film
 * stored by an older version); [lang] the language version ("VF", "MULTI"…, "" when the name gives none);
 * [groupKey] what the copies of one film share (null: the film stands alone).
 */
@Entity(tableName = "movie", indices = [Index("categoryKey"), Index("added"), Index("groupKey")])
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
    @ColumnInfo(defaultValue = "") val sortTitle: String = "",
    @ColumnInfo(defaultValue = "") val lang: String = "",
    val groupKey: String? = null,
)

/** A series. [sortTitle] and [lang] are as for a [Movie]; the versions of a series stay separate entries. */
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
    @ColumnInfo(defaultValue = "") val sortTitle: String = "",
    @ColumnInfo(defaultValue = "") val lang: String = "",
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

/**
 * What a poster grid needs, for movies and series alike. A film that exists in several copies is one
 * entry of a listing: [copies] says how many it stands for, [groupKey] is what they share.
 */
data class PosterItem(val id: Int, val name: String, val poster: String?, val rating: Float?, val year: String?, val copies: Int = 1, val groupKey: String? = null)

/** A folder's size: [n] entries as the provider lists them, [titles] once the copies of one film count as one. */
data class KeyCount(val key: String, val n: Int, val titles: Int)

/** A title that still waits for its sort title, language and grouping key. */
data class Unkeyed(val id: Int, val name: String, val year: String?)

/** The columns of a [PosterItem] for an entry that stands for itself. */
const val MOVIE_POSTER = "id, name, poster, rating, year, 1 AS copies, groupKey"
/**
 * Titles whose provider folder the viewer has not hidden (Settings › Folders): what "Recently added" and Search
 * list. A hidden folder's titles are only reached from the viewer's own folders and "Continue watching".
 */
const val IN_SHOWN_FOLDER = "categoryKey NOT IN (SELECT `key` FROM category WHERE hidden = 1)"

const val SERIES_POSTER = "id, name, poster, rating, year, 1 AS copies, NULL AS groupKey"

@Dao
interface TunerDao {
    /** A listing whose order, filter and grouping are chosen while browsing: see [listingSql] and its neighbours. */
    @RawQuery
    suspend fun posters(query: SupportSQLiteQuery): List<PosterItem>

    @Query("SELECT " + MOVIE_POSTER + " FROM movie WHERE id IN (:ids)")
    suspend fun moviesById(ids: List<Int>): List<PosterItem>

    @Query("SELECT " + MOVIE_POSTER + " FROM movie WHERE name LIKE :q AND " + IN_SHOWN_FOLDER + " ORDER BY name LIMIT :limit")
    suspend fun searchMovies(q: String, limit: Int): List<PosterItem>

    @Query("SELECT * FROM movie WHERE id = :id")
    suspend fun movie(id: Int): Movie?

    /** Every copy of one film, whatever folder it is in. */
    @Query("SELECT * FROM movie WHERE groupKey = :groupKey")
    suspend fun movieCopies(groupKey: String): List<Movie>

    /** The ids of a film's copies, its own included; nothing for a film that stands alone. */
    @Query("SELECT id FROM movie WHERE groupKey = (SELECT groupKey FROM movie WHERE id = :id)")
    suspend fun movieCopyIds(id: Int): List<Int>

    @Query("SELECT categoryKey AS `key`, COUNT(*) AS n, COUNT(DISTINCT " + FILM + ") AS titles FROM movie GROUP BY categoryKey")
    suspend fun movieCounts(): List<KeyCount>

    @Query("SELECT DISTINCT lang FROM movie WHERE categoryKey = :cat AND lang != ''")
    suspend fun movieLangs(cat: String): List<String>

    @Query("SELECT id, name, year FROM movie WHERE sortTitle = '' AND id > :after ORDER BY id LIMIT :limit")
    suspend fun unkeyedMovies(after: Int, limit: Int): List<Unkeyed>

    /** Only for a film still without its keys: one the provider's list has just replaced already has them. */
    @Query("UPDATE movie SET sortTitle = :sortTitle, lang = :lang, groupKey = :groupKey WHERE id = :id AND sortTitle = ''")
    suspend fun keyMovie(id: Int, sortTitle: String, lang: String, groupKey: String?)

    /** Blocking on purpose: called from inside the streaming download, one short write per batch. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMovies(list: List<Movie>)

    @Query("DELETE FROM movie")
    suspend fun deleteMovies()

    @Query("SELECT id FROM movie")
    suspend fun movieIds(): List<Int>

    @Query("DELETE FROM movie WHERE id IN (:ids)")
    suspend fun deleteMoviesById(ids: List<Int>)

    @Query("SELECT " + SERIES_POSTER + " FROM series WHERE " + IN_SHOWN_FOLDER + " ORDER BY added DESC, sort LIMIT :limit")
    suspend fun recentSeries(limit: Int): List<PosterItem>

    @Query("SELECT " + SERIES_POSTER + " FROM series WHERE id IN (:ids)")
    suspend fun seriesById(ids: List<Int>): List<PosterItem>

    @Query("SELECT " + SERIES_POSTER + " FROM series WHERE name LIKE :q AND " + IN_SHOWN_FOLDER + " ORDER BY name LIMIT :limit")
    suspend fun searchSeries(q: String, limit: Int): List<PosterItem>

    @Query("SELECT * FROM series WHERE id = :id")
    suspend fun series(id: Int): Series?

    @Query("SELECT categoryKey AS `key`, COUNT(*) AS n, COUNT(*) AS titles FROM series GROUP BY categoryKey")
    suspend fun seriesCounts(): List<KeyCount>

    @Query("SELECT DISTINCT lang FROM series WHERE categoryKey = :cat AND lang != ''")
    suspend fun seriesLangs(cat: String): List<String>

    @Query("SELECT id, name, year FROM series WHERE sortTitle = '' AND id > :after ORDER BY id LIMIT :limit")
    suspend fun unkeyedSeries(after: Int, limit: Int): List<Unkeyed>

    @Query("UPDATE series SET sortTitle = :sortTitle, lang = :lang WHERE id = :id AND sortTitle = ''")
    suspend fun keySeries(id: Int, sortTitle: String, lang: String)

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

    @Query("SELECT * FROM progress WHERE `key` IN (:keys)")
    suspend fun progressOf(keys: List<String>): List<Progress>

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

    @Query("UPDATE folder SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: Long, name: String)

    @Query("UPDATE folder SET sort = :sort WHERE id = :id")
    suspend fun setFolderSort(id: Long, sort: Int)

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
    version = 5,
    exportSchema = true,
)
abstract class TunerDb : RoomDatabase() {
    abstract fun dao(): TunerDao

    companion object {
        /** Adds the guide bookkeeping table without touching channels, folders or watch progress. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `epg_state` (`channelKey` TEXT NOT NULL, `shortAt` INTEGER NOT NULL, `deepAt` INTEGER NOT NULL, PRIMARY KEY(`channelKey`))")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) = MIGRATION_3_4_SQL.forEach(db::execSQL)
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) = MIGRATION_4_5_SQL.forEach(db::execSQL)
        }

        fun open(context: Context): TunerDb =
            Room.databaseBuilder(context, TunerDb::class.java, "tuner.db")
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .fallbackToDestructiveMigration()
                .build()
    }
}

/**
 * Version 3 to 4: the columns the film and series listings are sorted, filtered and grouped by.
 *
 * It only adds columns and an index, so every row of every table stays as it is, and it takes no
 * time: nothing is rewritten. The new columns start empty; `Repo.keyCatalogue` fills them in the
 * background after launch for the titles already stored (working them out needs [parseTitle], which
 * SQL can't do), and the listings treat a title that still waits as one without a language that
 * stands alone.
 *
 * Kept as plain statements so that a test can run them on a real SQLite file (MigrationTest): Room
 * refuses to open a database whose layout isn't exactly the one the entities describe.
 */
internal val MIGRATION_3_4_SQL = listOf(
    "ALTER TABLE `movie` ADD COLUMN `sortTitle` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `movie` ADD COLUMN `lang` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `movie` ADD COLUMN `groupKey` TEXT",
    "CREATE INDEX IF NOT EXISTS `index_movie_groupKey` ON `movie` (`groupKey`)",
    "ALTER TABLE `series` ADD COLUMN `sortTitle` TEXT NOT NULL DEFAULT ''",
    "ALTER TABLE `series` ADD COLUMN `lang` TEXT NOT NULL DEFAULT ''",
)

/**
 * Version 4 to 5: how far back each channel's archive reaches, and an M3U playlist's own way to ask for it
 * (catch-up). Columns added, nothing rewritten; the next playlist update fills them in. Meanwhile a channel
 * known to keep an archive is taken to keep a day of it.
 */
internal val MIGRATION_4_5_SQL = listOf(
    "ALTER TABLE `channel` ADD COLUMN `archiveDays` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `channel` ADD COLUMN `catchup` TEXT",
)
