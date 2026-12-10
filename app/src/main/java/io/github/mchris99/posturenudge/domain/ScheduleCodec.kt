package io.github.mchris99.posturenudge.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * Schedules are stored as one small JSON string in DataStore. Built and read by hand
 * (no serialization plugin), so a corrupt or old entry is skipped instead of crashing the app.
 */
object ScheduleCodec {

    fun encode(schedules: List<Schedule>): String = buildJsonArray {
        schedules.forEach { s ->
            add(buildJsonObject {
                put("id", s.id)
                put("name", s.name)
                put("enabled", s.enabled)
                put("days", JsonArray(s.days.sorted().map { JsonPrimitive(it.value) }))
                put("start", s.start.toString())
                put("end", s.end.toString())
                put("interval", s.intervalMinutes)
                put("jitter", s.jitterMinutes)
                put("quiet", JsonArray(s.quietBlocks.map { q ->
                    buildJsonObject {
                        put("start", q.start.toString())
                        put("end", q.end.toString())
                    }
                }))
            })
        }
    }.toString()

    fun decode(text: String?): List<Schedule> {
        if (text.isNullOrBlank()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(text).jsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { element -> runCatching { decodeOne(element.jsonObject) }.getOrNull() }
    }

    private fun decodeOne(o: JsonObject): Schedule = Schedule(
        id = o.getValue("id").jsonPrimitive.content,
        name = o.getValue("name").jsonPrimitive.content,
        enabled = o["enabled"]?.jsonPrimitive?.boolean ?: true,
        days = o.getValue("days").jsonArray.map { DayOfWeek.of(it.jsonPrimitive.int) }.toSet(),
        start = LocalTime.parse(o.getValue("start").jsonPrimitive.content),
        end = LocalTime.parse(o.getValue("end").jsonPrimitive.content),
        intervalMinutes = o.getValue("interval").jsonPrimitive.int,
        quietBlocks = o["quiet"]?.jsonArray?.mapNotNull { q ->
            runCatching {
                TimeRange(
                    LocalTime.parse(q.jsonObject.getValue("start").jsonPrimitive.content),
                    LocalTime.parse(q.jsonObject.getValue("end").jsonPrimitive.content),
                )
            }.getOrNull()
        } ?: emptyList(),
        // Older saves have no offset; one that no longer fits the interval is trimmed, not dropped.
        jitterMinutes = (o["jitter"]?.jsonPrimitive?.int ?: 0)
            .coerceIn(0, Schedule.maxJitter(o.getValue("interval").jsonPrimitive.int).coerceAtLeast(0)),
    )
}
