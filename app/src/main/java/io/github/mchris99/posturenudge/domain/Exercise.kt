package io.github.mchris99.posturenudge.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class BodyTarget(val label: String) {
    NECK("Neck and head"),
    UPPER_BACK("Upper back and shoulders"),
    CHEST("Chest opening"),
    CORE_HIPS("Core and hips"),
    DESK("Desk-friendly"),
}

data class Exercise(
    val id: String,
    val name: String,
    val target: BodyTarget,
    val summary: String,
    val steps: List<String>,
    /** e.g. "Hold 5 s, repeat 10 times". */
    val dose: String,
    val seconds: Int,
    val deskFriendly: Boolean,
)

data class Routine(val id: String, val name: String, val exerciseIds: List<String>)

data class Catalog(val exercises: List<Exercise>, val routines: List<Routine>) {
    fun byId(id: String) = exercises.firstOrNull { it.id == id }
    fun routineExercises(routine: Routine) = routine.exerciseIds.mapNotNull(::byId)
    fun routineSeconds(routine: Routine) = routineExercises(routine).sumOf { it.seconds }
}

/** Reads assets/exercises.json. Malformed entries are skipped. */
object CatalogParser {
    fun parse(text: String): Catalog {
        val root = Json.parseToJsonElement(text).jsonObject
        val exercises = root["exercises"]?.jsonArray?.mapNotNull { e ->
            runCatching { exercise(e.jsonObject) }.getOrNull()
        } ?: emptyList()
        val ids = exercises.map { it.id }.toSet()
        val routines = root["routines"]?.jsonArray?.mapNotNull { r ->
            runCatching {
                val o = r.jsonObject
                Routine(
                    id = o.getValue("id").jsonPrimitive.content,
                    name = o.getValue("name").jsonPrimitive.content,
                    exerciseIds = o.getValue("exercises").jsonArray.map { it.jsonPrimitive.content }.filter { it in ids },
                )
            }.getOrNull()
        } ?: emptyList()
        return Catalog(exercises, routines)
    }

    private fun exercise(o: JsonObject) = Exercise(
        id = o.getValue("id").jsonPrimitive.content,
        name = o.getValue("name").jsonPrimitive.content,
        target = BodyTarget.valueOf(o.getValue("target").jsonPrimitive.content),
        summary = o.getValue("summary").jsonPrimitive.content,
        steps = o.getValue("steps").jsonArray.map { it.jsonPrimitive.content },
        dose = o.getValue("dose").jsonPrimitive.content,
        seconds = o.getValue("seconds").jsonPrimitive.int,
        deskFriendly = o["desk"]?.jsonPrimitive?.content == "true",
    )
}
