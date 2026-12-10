package com.perso.tuner.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/*
 * A real SQLite, in memory, laid out as Room lays the app's database out: from the files Room writes
 * to app/schemas at each build, one per version of the database.
 */

private val SCHEMAS = File("schemas/com.perso.tuner.data.TunerDb")

/** The versions of the database Room has written a layout for. */
fun schemaVersions(): List<Int> = SCHEMAS.listFiles().orEmpty().mapNotNull { it.nameWithoutExtension.toIntOrNull() }.sorted()

/** An empty database as [version] of the app creates it. */
fun openDb(version: Int): Connection {
    val db = DriverManager.getConnection("jdbc:sqlite::memory:")
    val entities = Json.parseToJsonElement(File(SCHEMAS, "$version.json").readText()).jsonObject.getValue("database").jsonObject.getValue("entities").jsonArray
    db.createStatement().use { st ->
        for (e in entities.map { it.jsonObject }) {
            val table = e.getValue("tableName").jsonPrimitive.content
            st.execute(e.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            for (index in e.getValue("indices").jsonArray) st.execute(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
        }
    }
    return db
}

fun Connection.run(sql: String, vararg args: Any?) {
    prepareStatement(sql).use { st -> args.forEachIndexed { i, a -> st.setObject(i + 1, a) }; st.execute() }
}

/** The rows a query gives, each as its values in order. */
fun Connection.rows(sql: String, vararg args: Any?): List<List<Any?>> = prepareStatement(sql).use { st ->
    args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
    st.executeQuery().use { rs ->
        val out = ArrayList<List<Any?>>()
        while (rs.next()) out += (1..rs.metaData.columnCount).map { rs.getObject(it) }
        out
    }
}

/** The rows of a query as maps from column name to value: what Room reads a [PosterItem] from. */
fun Connection.maps(query: Sql): List<Map<String, Any?>> = prepareStatement(query.text).use { st ->
    query.args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
    st.executeQuery().use { rs ->
        val out = ArrayList<Map<String, Any?>>()
        while (rs.next()) out += (1..rs.metaData.columnCount).associate { rs.metaData.getColumnLabel(it) to rs.getObject(it) }
        out
    }
}
