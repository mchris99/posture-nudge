package io.github.mchris99.posturenudge.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogParserTest {

    private fun bundled(): String {
        // Unit tests run with the module directory (app/) as the working directory.
        val candidates = listOf("src/main/assets/exercises.json", "app/src/main/assets/exercises.json")
        return candidates.map(::File).first { it.exists() }.readText()
    }

    @Test
    fun bundledCatalogParsesCompletely() {
        val catalog = CatalogParser.parse(bundled())
        assertEquals(18, catalog.exercises.size)
        assertEquals(catalog.exercises.size, catalog.exercises.map { it.id }.toSet().size)
        assertTrue(catalog.exercises.all { it.steps.isNotEmpty() && it.seconds in 15..180 })
        BodyTarget.entries.forEach { t -> assertTrue("no exercises for $t", catalog.exercises.any { it.target == t }) }
    }

    @Test
    fun routinesResolveAndMatchTheirNamedLength() {
        val catalog = CatalogParser.parse(bundled())
        assertEquals(3, catalog.routines.size)
        catalog.routines.forEach { r ->
            val parsedIds = catalog.routineExercises(r).map { it.id }
            assertEquals(r.exerciseIds, parsedIds)
            val namedMinutes = r.name.substringBefore('-').toInt()
            val actual = catalog.routineSeconds(r) / 60.0
            assertTrue("${r.name} is really $actual min", kotlin.math.abs(actual - namedMinutes) <= 1.0)
        }
    }

    @Test
    fun malformedExerciseIsSkipped() {
        val text = """{"exercises":[
            {"id":"a","name":"A","target":"NECK","summary":"s","steps":["x"],"dose":"d","seconds":30},
            {"id":"b","name":"B","target":"NOT_A_TARGET","summary":"s","steps":["x"],"dose":"d","seconds":30}
          ],"routines":[{"id":"r","name":"R","exercises":["a","b"]}]}"""
        val c = CatalogParser.parse(text)
        assertEquals(listOf("a"), c.exercises.map { it.id })
        assertEquals(listOf("a"), c.routines.single().exerciseIds)
    }

    @Test
    fun everyExerciseHasAnAnimation() {
        val dir = listOf("src/main/assets/anim", "app/src/main/assets/anim").map(::File).first { it.isDirectory }
        val missing = CatalogParser.parse(bundled()).exercises.map { it.id }.filter { !File(dir, "$it.gif").exists() }
        org.junit.Assert.assertTrue("No animation for $missing", missing.isEmpty())
    }
}
