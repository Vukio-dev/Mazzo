package dev.vukio.mazzo

import kotlin.time.Instant

/** The day of [milliseconds] since 1970 where the phone is, as written in [language], such as `en`. */
expect fun dateText(milliseconds: Long, language: String): String

/** [number] with its thousands separated as written in [language]. */
expect fun numberText(number: Long, language: String): String

/** A [day] such as `2026-12-20` in milliseconds since 1970, at noon so that it is the same day almost everywhere. */
fun dayTime(day: String) = Instant.parse("${day}T12:00:00Z").toEpochMilliseconds()
