package com.perso.tuner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.sql.Connection

class CatalogueTest {
    // ------------------------------------------------------------------ what is stored beside a title

    @Test
    fun `a title is sorted without its tags, case or accents`() {
        assertEquals("orgueil et prejuges", catalogueKeys("Orgueil et Préjugés (2025) (MULTI) FHD", "2025").sortTitle)
        assertEquals("spider man no way home", foldTitle("Spider-Man: No Way Home"))
        assertEquals("l age de glace 4", foldTitle("  L'Âge de glace 4  "))
        assertEquals("wall e", foldTitle("WALL·E"))
        assertEquals("1917", catalogueKeys("1917", null).sortTitle)
    }

    @Test
    fun `a title always gets a sort title, which is how one that waits for its keys is known`() {
        assertEquals("???", catalogueKeys(" ??? ", null).sortTitle)
        assertEquals("#", catalogueKeys("", null).sortTitle)
        assertEquals("#", catalogueKeys("   ", "2020").sortTitle)
    }

    @Test
    fun `the copies of one film share a key`() {
        val uhd = catalogueKeys("Dune (MULTI) 4K 2021", "2021")
        val fhd = catalogueKeys("DUNE (VF) FHD 2021", "2021")
        assertEquals("dune|2021", uhd.groupKey)
        assertEquals(uhd.groupKey, fhd.groupKey)
        // The year may come from the provider's own field instead of the name.
        assertEquals(uhd.groupKey, catalogueKeys("Dune [4K]", "2021").groupKey)
        assertEquals(uhd.groupKey, catalogueKeys("Dune - 2021 [DOLBY VISION]", null).groupKey)
    }

    @Test
    fun `two films are not taken for copies of one`() {
        assertNotEquals(catalogueKeys("Dune 2021", "2021").groupKey, catalogueKeys("Dune 1984", "1984").groupKey)
        assertNotEquals(catalogueKeys("Dune 2021", "2021").groupKey, catalogueKeys("Dune : Deuxième partie 2021", "2021").groupKey)
        // Without a year nothing says a remake from its original: the film stands alone.
        assertNull(catalogueKeys("Dune (MULTI) FHD", null).groupKey)
        assertNull(catalogueKeys("…", "2021").groupKey)
        // A year that is the title stays the title.
        assertEquals("blade runner 2049|2017", catalogueKeys("Blade Runner 2049 (MULTI) FHD 2017", "2017").groupKey)
    }

    @Test
    fun `the language version is read from the tags`() {
        assertEquals("MULTI", catalogueKeys("The Gallerist (MULTI) FHD 2026", "2026").lang)
        assertEquals("VOSTFR", catalogueKeys("Some Show (VOSTFR)", null).lang)
        assertEquals("VOSTFR", catalogueKeys("Some Show [VOSTFR] 4K", null).lang)
        assertEquals("", catalogueKeys("Young Sherlock (4K) HDR10 PLUS", null).lang)
        assertEquals("", catalogueKeys("Plain Title", null).lang)
        // A language written as a plain word may be part of the title.
        assertEquals("", catalogueKeys("Made in FR", null).lang)
    }

    @Test
    fun `one language version written several ways is one choice of the filter`() {
        for (tag in listOf("VF", "VFF", "FR", "FRENCH", "TRUEFRENCH", "VFI")) assertEquals(tag, "VF", languageOf(listOf("FHD", tag)))
        assertEquals("VOSTFR", languageOf(listOf("VOST")))
        assertEquals("VFQ", languageOf(listOf("VFQ")))
        assertEquals("", languageOf(listOf("4K", "HDR10+", "DOLBY VISION")))
        assertEquals(listOf("VF", "VOSTFR", "MULTI", "EN", "ES"), orderLanguages(listOf("ES", "MULTI", "", "VOSTFR", "EN", "VF", "MULTI")))
    }

    // ------------------------------------------------------------------ the versions of one film

    private fun copy(id: Int, name: String, folder: String = "FILMS", sort: Int = id) = parseTitle(name).tags.let { FilmCopy(id, it, languageOf(it), folder, sort) }

    @Test
    fun `Full HD is offered first, then 4K`() {
        fun rank(name: String, folder: String = "") = versionRank(parseTitle(name).tags, folder)
        assertEquals(0, rank("Dune (MULTI) FHD 2021"))
        assertEquals(1, rank("Dune (MULTI) 4K 2021"))
        assertEquals(1, rank("Dune 2021 [DOLBY VISION]"))
        assertEquals(1, rank("Dune (4K) HDR10 PLUS"))
        assertEquals(2, rank("Dune (MULTI) HD 2021"))
        assertEquals(3, rank("Dune (MULTI) 2021"))
        assertEquals(4, rank("Dune SD 2021"))
        assertEquals(9, rank("Dune 4K 3D 2021"))
        // A title that says nothing is judged by its folder; one that does is not.
        assertEquals(1, rank("Dune (MULTI) 2021", "FILMS | 4K UHD"))
        assertEquals(0, rank("Dune (MULTI) 2021", "Films FHD récents"))
        assertEquals(0, rank("Dune (MULTI) FHD 2021", "FILMS 4K"))

        val ordered = orderCopies(listOf(copy(1, "Dune (VF) HD 2021"), copy(2, "Dune (MULTI) 4K 2021"), copy(3, "Dune (VF) FHD 2021"), copy(4, "Dune (MULTI) FHD 2021"), copy(5, "Dune 2021")))
        assertEquals(listOf(4, 3, 2, 1, 5), ordered.map { it.id })
        assertEquals(4, ordered[pickCopy(ordered)].id)
        // No Full HD copy: the 4K one.
        assertEquals(2, orderCopies(listOf(copy(1, "Dune (VF) HD 2021"), copy(2, "Dune (MULTI) 4K 2021"))).let { it[pickCopy(it)] }.id)
    }

    @Test
    fun `a film's page opens on the copy being watched, then the one asked for, then the listing's language`() {
        val ordered = orderCopies(listOf(copy(1, "Dune (MULTI) FHD 2021"), copy(2, "Dune (MULTI) 4K 2021"), copy(3, "Dune (VOSTFR) FHD 2021"), copy(4, "Dune (VOSTFR) 4K 2021")))
        assertEquals(1, ordered[pickCopy(ordered)].id)
        assertEquals(2, ordered[pickCopy(ordered, resumed = 2)].id)
        assertEquals(2, ordered[pickCopy(ordered, resumed = 2, exact = 4, lang = "VOSTFR")].id)
        assertEquals(4, ordered[pickCopy(ordered, exact = 4, lang = "MULTI")].id)
        assertEquals(3, ordered[pickCopy(ordered, lang = "VOSTFR")].id)
        // A copy the provider no longer lists, a language this film doesn't have: the preferred copy.
        assertEquals(1, ordered[pickCopy(ordered, resumed = 99, exact = 98, lang = "VFQ")].id)
    }

    @Test
    fun `each version has a name of its own`() {
        assertEquals(listOf("FHD · MULTI", "4K · HDR10+ · MULTI"), versionLabels(listOf(copy(1, "Dune (MULTI) FHD 2021"), copy(2, "Dune (MULTI) (4K) HDR10 PLUS"))))
        // The same tags in two folders: the folder tells them apart.
        assertEquals(listOf("FHD · MULTI · FILMS RÉCENTS", "FHD · MULTI · SCIENCE-FICTION"), versionLabels(listOf(copy(1, "Dune (MULTI) FHD 2021", "FILMS RÉCENTS"), copy(2, "Dune (MULTI) FHD 2021", "SCIENCE-FICTION"))))
        // No tag at all: the folder alone.
        assertEquals(listOf("FILMS 4K", "FHD"), versionLabels(listOf(copy(1, "Dune 2021", "FILMS 4K"), copy(2, "Dune FHD 2021", "FILMS"))))
        // Nothing tells them apart: a number.
        assertEquals(listOf("FHD (1)", "FHD (2)"), versionLabels(listOf(copy(1, "Dune FHD 2021"), copy(2, "Dune FHD 2021"))))
        assertEquals(listOf("1", "2"), versionLabels(listOf(copy(1, "Dune 2021", ""), copy(2, "Dune 2021", ""))))
        assertEquals(listOf("FHD"), versionLabels(listOf(copy(1, "Dune FHD 2021"))))
    }

    // ------------------------------------------------------------------ the listings, on a real SQLite

    /** A film as the app stores it: with the keys worked out from its name. */
    private fun Connection.movie(id: Int, name: String, cat: String = "vod:1", rating: Double? = null, added: Long = 0, sort: Int = id, year: String? = parseTitle(name).year) {
        val k = catalogueKeys(name, year)
        run("INSERT INTO movie VALUES (?, ?, ?, ?, ?, ?, 'mkv', ?, ?, ?, ?, ?)", id, name, "poster$id", cat, rating, year, added, sort, k.sortTitle, k.lang, k.groupKey)
    }

    private fun Connection.series(id: Int, name: String, cat: String = "series:1", rating: Double? = null, added: Long = 0, sort: Int = id, year: String? = null) {
        val k = catalogueKeys(name, year)
        run("INSERT INTO series VALUES (?, ?, NULL, ?, ?, ?, NULL, NULL, ?, ?, ?, ?)", id, name, cat, rating, year, added, sort, k.sortTitle, k.lang)
    }

    private fun films(): Connection = openDb(4).apply {
        movie(1, "Zorro (MULTI) FHD 1998", rating = 6.8, added = 50)
        movie(2, "Dune (MULTI) 4K 2021", rating = 8.0, added = 300)
        movie(3, "Dune (VF) FHD 2021", rating = 8.1, added = 100)
        movie(4, "Éternité (VOSTFR) FHD 2016", rating = null, added = 200)
        movie(5, "alien (VF) FHD 1979", rating = 8.5, added = 10)
        movie(6, "Sans année (VF) FHD", rating = 5.0, added = 20)
        movie(7, "Sans année (VF) FHD", rating = 5.0, added = 30)
        // The same film once more, in another folder.
        movie(8, "Dune (VOSTFR) FHD 2021", cat = "vod:2", rating = 7.9, added = 400)
        movie(9, "Autre dossier FHD 2020", cat = "vod:2")
    }

    private fun Connection.ids(q: Sql) = maps(q).map { it["id"] }

    @Test
    fun `a folder lists the copies of one film as a single entry, in each order`() {
        val db = films()
        // The provider's order: a film sits where its first copy is, and is drawn from that copy.
        assertEquals(listOf(1, 2, 4, 5, 6, 7), db.ids(listingSql(true, "vod:1", CatalogueSort.Provider)))
        assertEquals(listOf(1, 2, 1, 1, 1, 1), db.maps(listingSql(true, "vod:1", CatalogueSort.Provider)).map { it["copies"] })
        // Newest first: by its latest copy.
        assertEquals(listOf(2, 4, 1, 7, 6, 5), db.ids(listingSql(true, "vod:1", CatalogueSort.Added)))
        // Best rated: by its best copy, the ones without a rating last.
        assertEquals(listOf(5, 3, 1, 6, 7, 4), db.ids(listingSql(true, "vod:1", CatalogueSort.Rating)))
        assertEquals(8.1, db.maps(listingSql(true, "vod:1", CatalogueSort.Rating))[1]["rating"] as Double, .001)
        // Year, newest first, the ones without a year last; A–Z whatever the case and the accents.
        assertEquals(listOf(2, 4, 1, 5, 6, 7), db.ids(listingSql(true, "vod:1", CatalogueSort.Year)))
        assertEquals(listOf(5, 2, 4, 6, 7, 1), db.ids(listingSql(true, "vod:1", CatalogueSort.Title)))
        assertEquals(listOf(8, 9), db.ids(listingSql(true, "vod:2", CatalogueSort.Provider)))
    }

    @Test
    fun `a folder held to a language version lists the films that have it`() {
        val db = films()
        assertEquals(listOf(3, 5, 6, 7), db.ids(listingSql(true, "vod:1", CatalogueSort.Provider, "VF")))
        assertEquals(listOf(1, 2), db.ids(listingSql(true, "vod:1", CatalogueSort.Provider, "MULTI")))
        assertEquals(listOf(4), db.ids(listingSql(true, "vod:1", CatalogueSort.Title, "VOSTFR")))
        assertEquals(emptyList<Any?>(), db.ids(listingSql(true, "vod:1", CatalogueSort.Provider, "VFQ")))
        assertEquals(listOf("MULTI", "VF", "VOSTFR"), db.rows("SELECT DISTINCT lang FROM movie WHERE categoryKey = 'vod:1' AND lang != ''").map { it[0] as String }.sorted())
    }

    @Test
    fun `a folder of series is sorted and filtered, each version an entry of its own`() {
        val db = openDb(4).apply {
            series(1, "Zoo (VF)", rating = 6.0, added = 10, year = "2015")
            series(2, "Le Bureau (VF)", rating = 8.7, added = 30, year = "2015")
            series(3, "Le Bureau (VOSTFR)", rating = 8.7, added = 20, year = "2015")
            series(4, "École (MULTI)", rating = null, added = 40, year = null)
            series(5, "Ailleurs", cat = "series:2")
        }
        assertEquals(listOf(1, 2, 3, 4), db.ids(listingSql(false, "series:1", CatalogueSort.Provider)))
        assertEquals(listOf(4, 2, 3, 1), db.ids(listingSql(false, "series:1", CatalogueSort.Added)))
        assertEquals(listOf(2, 3, 1, 4), db.ids(listingSql(false, "series:1", CatalogueSort.Rating)))
        assertEquals(listOf(2, 3, 1, 4), db.ids(listingSql(false, "series:1", CatalogueSort.Year)))
        assertEquals(listOf(4, 2, 3, 1), db.ids(listingSql(false, "series:1", CatalogueSort.Title)))
        assertEquals(listOf(1, 2), db.ids(listingSql(false, "series:1", CatalogueSort.Provider, "VF")))
        assertEquals(setOf("id", "name", "poster", "rating", "year", "copies", "groupKey"), db.maps(listingSql(false, "series:1", CatalogueSort.Provider)).first().keys)
        assertEquals(1, db.maps(listingSql(false, "series:1", CatalogueSort.Provider)).first()["copies"])
    }

    @Test
    fun `the films added last are one entry per film`() {
        val db = films()
        // Dune's three copies are one entry, placed by the latest of them and drawn from it.
        assertEquals(listOf(8, 4, 1, 7, 6, 5, 9), db.ids(recentMoviesSql(120)))
        assertEquals(3, db.maps(recentMoviesSql(120)).first()["copies"])
        assertEquals(listOf(8, 4), db.ids(recentMoviesSql(2)))
    }

    @Test
    fun `a folder the viewer hid keeps its titles out of Recently added and Search`() {
        val db = films().apply {
            run("INSERT INTO category VALUES ('vod:1', 'vod', 'FILMS', 0, 0), ('vod:2', 'vod', 'FILMS VOSTFR', 1, 1)")
            series(1, "Le Bureau (VF)", cat = "series:1", added = 10)
            series(2, "Cachée (VF)", cat = "series:2", added = 20)
            run("INSERT INTO category VALUES ('series:1', 'series', 'SERIES', 0, 0), ('series:2', 'series', 'SERIES CACHEES', 1, 1)")
        }
        // Dune's copy in the hidden folder (8) goes: the film is placed by, and drawn from, its latest copy still shown.
        assertEquals(listOf(2, 4, 1, 7, 6, 5), db.ids(recentMoviesSql(120)))
        assertEquals(listOf(listOf<Any?>(1)), db.rows("SELECT id FROM series WHERE $IN_SHOWN_FOLDER ORDER BY added DESC"))
        assertEquals(listOf(listOf<Any?>(2), listOf<Any?>(3)), db.rows("SELECT id FROM movie WHERE name LIKE '%Dune%' AND $IN_SHOWN_FOLDER ORDER BY id"))
    }

    @Test
    fun `the films beside one in its folder never include its other copies`() {
        val db = films()
        // From Dune's first copy: what follows it, then what opens the folder.
        assertEquals(listOf(4, 5, 6, 7), db.ids(neighbourMoviesSql("vod:1", "dune|2021", 2, after = true, limit = 4)))
        assertEquals(listOf(1), db.ids(neighbourMoviesSql("vod:1", "dune|2021", 2, after = false, limit = 4)))
        // A film without a key is left out by its own number.
        assertEquals(listOf(7), db.ids(neighbourMoviesSql("vod:1", "#6", 5, after = true, limit = 4)))
    }

    @Test
    fun `a folder's size counts the copies of one film once`() {
        val db = films()
        assertEquals(listOf(listOf<Any?>("vod:1", 7, 6), listOf<Any?>("vod:2", 2, 2)), db.rows("SELECT categoryKey, COUNT(*), COUNT(DISTINCT $FILM) FROM movie GROUP BY categoryKey ORDER BY categoryKey"))
        assertEquals(listOf(listOf<Any?>(2), listOf<Any?>(3), listOf<Any?>(8)), db.rows("SELECT id FROM movie WHERE groupKey = (SELECT groupKey FROM movie WHERE id = 3) ORDER BY id"))
        assertEquals(emptyList<Any?>(), db.rows("SELECT id FROM movie WHERE groupKey = (SELECT groupKey FROM movie WHERE id = 6)"))
    }
}
