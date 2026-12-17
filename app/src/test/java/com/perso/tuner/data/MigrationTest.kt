package com.perso.tuner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection

/**
 * The database holds what the viewer made: their folders, where they stopped in a film, the playlist.
 * An update must leave all of it in place, and Room refuses to open a database whose layout is not
 * exactly the one the entities describe. Both are checked here on a real SQLite: a database as the
 * previous version left it is filled, migrated with the app's own statements, and compared with one
 * the new version creates.
 */
class MigrationTest {
    /** What Room compares after a migration: each table's columns, and its indices. */
    private fun layout(db: Connection): Map<String, Any> {
        val tables = db.rows("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").map { it[0] as String }
        return tables.associateWith { table ->
            // name, type, not null, default, place in the primary key
            val columns = db.rows("PRAGMA table_info(`$table`)").map { listOf(it[1], it[2], it[3], it[4], it[5]) }.sortedBy { it[0] as String }
            // name, unique, columns in order
            val indices = db.rows("PRAGMA index_list(`$table`)").filter { !(it[1] as String).startsWith("sqlite_") }
                .map { index -> listOf(index[1], index[2], db.rows("PRAGMA index_info(`${index[1]}`)").map { it[2] }) }.sortedBy { it[0] as String }
            listOf(columns, indices)
        }
    }

    private fun fillVersion3(db: Connection) {
        db.run("INSERT INTO category VALUES ('live:1', 'live', 'FRANCE', 0, 0), ('vod:7', 'vod', 'FILMS 4K', 0, 1), ('series:3', 'series', 'SERIES VF', 0, 0)")
        db.run("INSERT INTO channel VALUES ('x:11', 1, 'TF1 FHD', 'http://logo/tf1.png', 'tf1.fr', 'live:1', 11, NULL, 0, 1), ('m:ab12', 2, 'Arte', NULL, NULL, 'live:1', NULL, 'http://stream/arte.ts', 1, 0)")
        db.run("INSERT INTO programme (channelKey, start, `end`, title, `desc`) VALUES ('x:11', 1000, 2000, 'Journal', 'Les titres'), ('x:11', 2000, 3000, 'Film', NULL)")
        db.run("INSERT INTO epg_state VALUES ('x:11', 1500, 1600)")
        db.run("INSERT INTO folder (id, name, sort) VALUES (1, 'Mes chaînes', 0), (2, 'À voir', 1)")
        db.run("INSERT INTO folder_item VALUES (1, 'c:x:11', 100), (2, 'm:501', 200), (2, 's:900', 300)")
        db.run("INSERT INTO movie VALUES (501, 'Dune (MULTI) 4K 2021', 'http://poster/dune.jpg', 'vod:7', 8.1, '2021', 'mkv', 1700000000, 0), (502, 'Sans affiche', NULL, 'vod:7', NULL, NULL, 'mp4', 0, 1)")
        db.run("INSERT INTO series VALUES (900, 'Le Bureau (VF)', 'http://poster/bureau.jpg', 'series:3', 8.7, '2015', 'Des espions.', 'Drame', 1700000001, 0), (901, 'Sans rien', NULL, 'series:3', NULL, NULL, NULL, NULL, 0, 1)")
        db.run("INSERT INTO progress VALUES ('m:501', 'movie', 1800000, 9300000, 1700000500, 'Dune', '2021', 'http://poster/dune.jpg', 501, 0, 0, 'mkv'), ('e:7001', 'episode', 600000, 3100000, 1700000600, 'Le Bureau', 'S1 · E2', NULL, 900, 0, 1, 'mp4')")
    }

    private val tables = listOf("category", "channel", "programme", "epg_state", "folder", "folder_item", "movie", "series", "progress")

    /** Every row of [table], with the columns it had before the migration. */
    private fun rowsOf(db: Connection, table: String, columns: List<String>) = db.rows("SELECT ${columns.joinToString { "`$it`" }} FROM `$table` ORDER BY 1, 2")

    @Test
    fun `version 3 to 4 keeps every row and leaves the layout Room expects`() {
        val old = openDb(3)
        fillVersion3(old)
        val columns = tables.associateWith { t -> old.rows("PRAGMA table_info(`$t`)").map { it[1] as String } }
        val before = tables.associateWith { rowsOf(old, it, columns.getValue(it)) }
        assertTrue("the test fills every table", before.values.all { it.size >= 1 })

        old.createStatement().use { st -> MIGRATION_3_4_SQL.forEach(st::execute) }

        assertEquals(before, tables.associateWith { rowsOf(old, it, columns.getValue(it)) })
        assertEquals(layout(openDb(4)), layout(old))
        // The titles already stored wait for their keys: no language, and each film on its own.
        assertEquals(listOf(listOf<Any?>("", "", null), listOf<Any?>("", "", null)), old.rows("SELECT sortTitle, lang, groupKey FROM movie"))
        assertEquals(listOf(listOf<Any?>("", ""), listOf<Any?>("", "")), old.rows("SELECT sortTitle, lang FROM series"))
    }

    @Test
    fun `the migrated catalogue is listed before its keys are worked out`() {
        val db = openDb(3)
        fillVersion3(db)
        db.createStatement().use { st -> MIGRATION_3_4_SQL.forEach(st::execute) }
        for (sort in CatalogueSort.entries) {
            assertEquals("films, $sort", setOf(501, 502), db.maps(listingSql(true, "vod:7", sort)).map { it["id"] }.toSet())
            assertEquals("series, $sort", setOf(900, 901), db.maps(listingSql(false, "series:3", sort)).map { it["id"] }.toSet())
        }
        assertEquals(listOf(listOf<Any?>("vod:7", 2, 2)), db.rows("SELECT categoryKey, COUNT(*), COUNT(DISTINCT $FILM) FROM movie GROUP BY categoryKey"))
    }

    @Test
    fun `version 4 to 5 keeps every row and leaves the layout Room expects`() {
        val old = openDb(3)
        fillVersion3(old)
        old.createStatement().use { st -> MIGRATION_3_4_SQL.forEach(st::execute) }
        val columns = tables.associateWith { t -> old.rows("PRAGMA table_info(`$t`)").map { it[1] as String } }
        val before = tables.associateWith { rowsOf(old, it, columns.getValue(it)) }

        old.createStatement().use { st -> MIGRATION_4_5_SQL.forEach(st::execute) }

        assertEquals(before, tables.associateWith { rowsOf(old, it, columns.getValue(it)) })
        assertEquals(layout(openDb(5)), layout(old))
        // The channels wait for the next playlist update to say how far back they are kept.
        assertEquals(listOf(listOf<Any?>("m:ab12", 0, 0, null), listOf<Any?>("x:11", 1, 0, null)), old.rows("SELECT `key`, archive, archiveDays, catchup FROM channel ORDER BY `key`"))
    }

    @Test
    fun `a new version of the database comes with a migration tested here`() {
        // Raising TunerDb's version writes a new file to app/schemas: this fails until its migration is added above.
        assertEquals(listOf(3, 4, 5), schemaVersions())
    }
}
